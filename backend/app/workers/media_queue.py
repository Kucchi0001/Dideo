from __future__ import annotations

import logging
import queue
import sqlite3
import threading
from dataclasses import dataclass
from pathlib import Path

from app.config import get_settings
from app.db.connection import write_tx
from app.db.migrate import utcnow
from app.services.covers import make_cover
from app.services.paths import cover_path, ensure_cover_dir
from app.services.probe import probe

log = logging.getLogger(__name__)

PRIO_VISIBLE = 0
PRIO_CURRENT = 1
PRIO_AHEAD = 2
PRIO_NORMAL = 3
PRIO_RETRY = 4


@dataclass(slots=True)
class QueueState:
    processed: int = 0
    failed: int = 0
    running: bool = False


class MediaQueue:
    """
    优先级队列：用户看得到的先做。
    进程内结构，重启后从 media_state IN ('pending','probed') 恢复。
    """

    def __init__(self) -> None:
        self._q: queue.PriorityQueue[tuple[int, int, int]] = queue.PriorityQueue()
        self._queued: set[int] = set()
        self._lock = threading.Lock()
        self._threads: list[threading.Thread] = []
        self._stop = threading.Event()
        self.state = QueueState()
        self._seq = 0

    # ── 入队 ────────────────────────────────────────────────
    def push(self, video_id: int, priority: int = PRIO_NORMAL, *, force: bool = False) -> bool:
        with self._lock:
            if video_id in self._queued and not force:
                return False
            if force:
                self._queued.discard(video_id)
            self._queued.add(video_id)
            self._seq += 1
            self._q.put((priority, self._seq, video_id))
            return True

    def recover(self) -> int:
        with sqlite3.connect(get_settings().db_path) as conn:
            conn.row_factory = sqlite3.Row
            rows = conn.execute(
                "SELECT id FROM videos WHERE media_state IN ('pending','probed')"
                " ORDER BY id LIMIT 50000"
            ).fetchall()
        for row in rows:
            self.push(int(row["id"]), PRIO_NORMAL)
        if rows:
            log.info("媒体队列恢复 %s 条待处理", len(rows))
        return len(rows)

    # ── 生命周期 ────────────────────────────────────────────
    def start(self) -> None:
        if self._threads:
            return
        settings = get_settings()
        workers = max(1, min(int(settings.media_workers), 2))
        self.state.running = True
        for i in range(workers):
            t = threading.Thread(target=self._loop, name=f"media-{i}", daemon=True)
            t.start()
            self._threads.append(t)
        log.info("媒体队列已启动，worker 数 = %s", workers)

    def stop(self) -> None:
        self._stop.set()
        self.state.running = False

    def _loop(self) -> None:
        while not self._stop.is_set():
            try:
                priority, _, video_id = self._q.get(timeout=1.0)
            except queue.Empty:
                continue
            try:
                self._process(video_id)
                self.state.processed += 1
            except Exception as exc:  # 单个坏文件绝不能卡死队列
                self.state.failed += 1
                log.warning("处理视频 %s 失败: %s", video_id, exc)
            finally:
                with self._lock:
                    self._queued.discard(video_id)
                self._q.task_done()

    # ── 单条处理 ────────────────────────────────────────────
    def _process(self, video_id: int) -> None:
        settings = get_settings()
        with sqlite3.connect(settings.db_path, timeout=5.0) as conn:
            conn.row_factory = sqlite3.Row
            row = conn.execute(
                "SELECT id, abs_path, duration, media_state, media_attempts, cover_key,"
                " cover_status, status FROM videos WHERE id = ?",
                (video_id,),
            ).fetchone()

        if row is None or row["status"] == "missing":
            return

        path = Path(row["abs_path"])
        if not path.is_file():
            with write_tx() as tx:
                tx.execute(
                    "UPDATE videos SET status='missing', updated_at=? WHERE id=?",
                    (utcnow(), video_id),
                )
            return

        state = row["media_state"]
        duration = row["duration"]

        # 1) 元信息
        if state in ("pending", None) or duration is None:
            result = probe(path)
            if not result.ok:
                attempts = int(row["media_attempts"] or 0) + 1
                with write_tx() as tx:
                    tx.execute(
                        "UPDATE videos SET media_state=?, media_attempts=?,"
                        " probe_error=?, updated_at=? WHERE id=?",
                        (
                            "failed" if attempts >= 2 else "pending",
                            attempts,
                            (result.error or "")[:200],
                            utcnow(),
                            video_id,
                        ),
                    )
                return

            with write_tx() as tx:
                tx.execute(
                    """
                    UPDATE videos SET
                      duration=?, width=?, height=?, fps=?, bitrate=?,
                      container=?, vcodec=?, acodec=?, playable=?,
                      media_state='probed', probe_error=NULL, updated_at=?
                    WHERE id=?
                    """,
                    (
                        result.duration,
                        result.width,
                        result.height,
                        result.fps,
                        result.bitrate,
                        result.container,
                        result.vcodec,
                        result.acodec,
                        result.playable,
                        utcnow(),
                        video_id,
                    ),
                )
            duration = result.duration

        # 2) 封面
        key = row["cover_key"]
        if not key:
            return
        dest = cover_path(key)
        if dest.exists() and row["cover_status"] == "ok":
            with write_tx() as tx:
                tx.execute(
                    "UPDATE videos SET media_state='ready', updated_at=? WHERE id=?",
                    (utcnow(), video_id),
                )
            return

        ensure_cover_dir(key)
        ok, err = make_cover(path, dest, duration, threads=settings.media_workers)
        with write_tx() as tx:
            if ok:
                tx.execute(
                    "UPDATE videos SET cover_status='ok', cover_error=?,"
                    " media_state='ready', updated_at=? WHERE id=?",
                    (err, utcnow(), video_id),
                )
            else:
                tx.execute(
                    "UPDATE videos SET cover_status='failed', cover_error=?,"
                    " updated_at=? WHERE id=?",
                    (err, utcnow(), video_id),
                )


media_queue = MediaQueue()
