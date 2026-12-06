from __future__ import annotations

import base64
import json
import logging
import secrets
import threading
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from fastapi import HTTPException

from app.config import get_settings
from app.db.connection import connect, write_tx
from app.db.migrate import ensure_default_root, utcnow
from app.services.scanner import scan_root


class ApiError(HTTPException):
    def __init__(self, status: int, code: str, message: str, detail: Any = None) -> None:
        super().__init__(
            status_code=status,
            detail={"error": {"code": code, "message": message, "detail": detail}},
        )


# ─────────────────────────── 游标 ───────────────────────────────


def encode_cursor(indexed_at: str, video_id: int) -> str:
    raw = json.dumps({"t": indexed_at, "i": video_id}, separators=(",", ":")).encode()
    return base64.urlsafe_b64encode(raw).decode().rstrip("=")


def decode_cursor(cursor: str) -> tuple[str, int]:
    try:
        padded = cursor + "=" * (-len(cursor) % 4)
        payload = json.loads(base64.urlsafe_b64decode(padded.encode()).decode())
        return str(payload["t"]), int(payload["i"])
    except Exception as exc:  # noqa: BLE001
        raise ApiError(400, "INVALID_CURSOR", "分页游标无效") from exc


# ─────────────────────────── 扫描 ───────────────────────────────


class ScanRunner:
    """同一时刻只允许一个扫描任务。状态存内存，另外落一行 scan_jobs。"""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._thread: threading.Thread | None = None
        self.job_id: int | None = None
        self.cancel = threading.Event()
        self.state: dict[str, Any] = {
            "running": False,
            "jobId": None,
            "phase": None,
            "totalFiles": 0,
            "processed": 0,
            "added": 0,
            "updated": 0,
            "missing": 0,
            "failed": 0,
            "message": None,
            "startedAt": None,
        }

    def status(self) -> dict[str, Any]:
        return dict(self.state)

    def _set(self, **kw: Any) -> None:
        self.state.update(kw)

    def start(self, root_id: int | None = None) -> int:
        with self._lock:
            if self.state["running"] and self.job_id:
                return int(self.job_id)

            conn = connect()
            try:
                cur = conn.execute(
                    "INSERT INTO scan_jobs(root_id, scope, state, phase, started_at)"
                    " VALUES (?,?,?,?,?)",
                    (root_id, "root" if root_id else "all", "running", "walking", utcnow()),
                )
                job_id = int(cur.lastrowid)
            finally:
                conn.close()

            self.job_id = job_id
            self.cancel.clear()
            self._set(
                running=True,
                jobId=job_id,
                phase="walking",
                totalFiles=0,
                processed=0,
                added=0,
                updated=0,
                missing=0,
                failed=0,
                message=None,
                startedAt=utcnow(),
            )
            self._thread = threading.Thread(target=self._run, args=(root_id,), daemon=True)
            self._thread.start()
            return job_id

    def _run(self, root_id: int | None) -> None:
        log = logging.getLogger(__name__)
        stats_added = stats_updated = stats_missing = 0

        def on_progress(stats) -> None:
            self._set(phase="comparing", totalFiles=stats.total, processed=stats.total)
            if self.job_id:
                with write_tx() as tx:
                    tx.execute(
                        "UPDATE scan_jobs SET total_files=?, processed=? WHERE id=?",
                        (stats.total, stats.total, self.job_id),
                    )

        try:
            conn = connect()
            try:
                # root_id 为 None 表示扫全部已启用的根——支持多目录挂载
                if root_id is None:
                    rows = conn.execute(
                        "SELECT id, path FROM scan_roots WHERE enabled=1 ORDER BY id"
                    ).fetchall()
                else:
                    rows = conn.execute(
                        "SELECT id, path FROM scan_roots WHERE id=?", (root_id,)
                    ).fetchall()

                if not rows:
                    # 不抛异常：用户漏挂目录是常见操作失误，
                    # 抛出去只会得到一段看不懂的堆栈。
                    self._set(
                        running=False,
                        phase=None,
                        message="没有可用的视频目录，请先在设置页添加或检查挂载",
                    )
                    if self.job_id:
                        with write_tx() as tx:
                            tx.execute(
                                "UPDATE scan_jobs SET state='failed', error=?, finished_at=?"
                                " WHERE id=?",
                                ("没有可用的视频目录", utcnow(), self.job_id),
                            )
                    return

                for row in rows:
                    if self.cancel.is_set():
                        self._set(running=False, phase=None, message="扫描已取消")
                        if self.job_id:
                            with write_tx() as tx:
                                tx.execute(
                                    "UPDATE scan_jobs SET state='cancelled',"
                                    " finished_at=? WHERE id=?",
                                    (utcnow(), self.job_id),
                                )
                        return

                    rid, rpath = int(row["id"]), Path(row["path"])
                    self._set(
                        phase="walking",
                        totalFiles=0,
                        processed=0,
                        message=f"正在扫描 {rpath.name or rpath}",
                    )
                    stats = scan_root(conn, rid, rpath, on_progress=on_progress)
                    stats_added += stats.added
                    stats_updated += stats.updated
                    stats_missing += stats.missing
                    self._set(
                        added=stats_added,
                        updated=stats_updated,
                        missing=stats_missing,
                    )
            finally:
                conn.close()

            # 阶段 B 交给媒体队列
            from app.workers.media_queue import media_queue

            self._set(
                phase="thumbnailing",
                totalFiles=stats_added + stats_updated,
                added=stats_added,
                updated=stats_updated,
                missing=stats_missing,
            )
            media_queue.recover()

            changed = stats_added + stats_updated
            removed = stats_missing
            if changed and removed:
                summary = f"已索引 {changed} 条，{removed} 条因文件不存在已移除。"
            elif changed:
                summary = f"已索引 {changed} 条，可以开始浏览。封面会在后台陆续生成。"
            elif removed:
                summary = f"{removed} 条记录的文件已不在磁盘上，已从库中移除。"
            else:
                summary = "没有变化。"
            self._set(running=False, phase="finalizing", message=summary)
            if self.job_id:
                with write_tx() as tx:
                    tx.execute(
                        "UPDATE scan_jobs SET state='done', phase='done',"
                        " added=?, updated=?, missing=?, finished_at=?, message=? WHERE id=?",
                        (
                            stats_added,
                            stats_updated,
                            stats_missing,
                            utcnow(),
                            "ok",
                            self.job_id,
                        ),
                    )
        except Exception as exc:  # noqa: BLE001
            log.exception("扫描失败")
            self._set(running=False, phase=None, message=f"扫描失败: {exc}")
            if self.job_id:
                with write_tx() as tx:
                    tx.execute(
                        "UPDATE scan_jobs SET state='failed', error=?, finished_at=? WHERE id=?",
                        (str(exc)[:500], utcnow(), self.job_id),
                    )


scan_runner = ScanRunner()


# ─────────────────────────── 密钥 ───────────────────────────────


def secret_key() -> bytes:
    settings = get_settings()
    settings.ensure_dirs()
    path = settings.secret_key_path
    if path.exists():
        return path.read_bytes()
    key = secrets.token_bytes(32)
    path.write_bytes(key)
    try:
        path.chmod(0o600)
    except OSError:
        pass
    return key


def generated_password() -> str:
    return secrets.token_urlsafe(12)


__all__ = [
    "ApiError",
    "ScanRunner",
    "decode_cursor",
    "encode_cursor",
    "ensure_default_root",
    "generated_password",
    "scan_runner",
    "secret_key",
    "utcnow",
]
