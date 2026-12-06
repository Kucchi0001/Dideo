from __future__ import annotations

import logging
import os
import sqlite3
from collections.abc import Iterator
from dataclasses import dataclass, field
from pathlib import Path

from app.db.migrate import utcnow
from app.services.covers import cover_key
from app.services.paths import cover_path, is_video_file

log = logging.getLogger(__name__)


@dataclass(slots=True)
class WalkEntry:
    rel_path: str
    abs_path: str
    filename: str
    ext: str
    size: int
    mtime_ns: int
    inode: int | None


@dataclass(slots=True)
class ScanStats:
    total: int = 0
    added: int = 0
    updated: int = 0
    missing: int = 0
    failed: int = 0
    restored: int = 0
    # 已被其他扫描目录收录、本次跳过不重复插入的文件数
    external: int = 0
    # 文件已从磁盘消失、记录被删除的条数
    removed: int = 0
    errors: list[str] = field(default_factory=list)


def walk_videos(root: Path) -> Iterator[WalkEntry]:
    """递归遍历，只产出视频文件。不用 rglob——大目录下 os.scandir 快得多。"""
    stack: list[Path] = [root]
    while stack:
        current = stack.pop()
        try:
            entries = list(os.scandir(current))
        except OSError as exc:
            log.warning("无法读取目录 %s: %s", current, exc)
            continue

        for entry in entries:
            try:
                if entry.is_dir(follow_symlinks=False):
                    stack.append(Path(entry.path))
                    continue
                if not entry.is_file(follow_symlinks=False):
                    continue
                path = Path(entry.path)
                if not is_video_file(path):
                    continue
                stat = entry.stat(follow_symlinks=False)
                yield WalkEntry(
                    rel_path=path.relative_to(root).as_posix(),
                    abs_path=str(path),
                    filename=path.name,
                    ext=path.suffix.lower().lstrip("."),
                    size=stat.st_size,
                    mtime_ns=stat.st_mtime_ns,
                    inode=getattr(stat, "st_ino", None),
                )
            except OSError:
                continue


def title_for(filename: str) -> str:
    stem = Path(filename).stem
    return stem.strip() or filename


def scan_root(
    conn: sqlite3.Connection,
    root_id: int,
    root_path: Path,
    on_progress=None,
) -> ScanStats:
    """
    阶段 A：只做索引，绝不调用 ffprobe。
    新行与变更行置 media_state='pending'，由媒体队列在后台补齐。
    """
    stats = ScanStats()
    now = utcnow()

    existing: dict[str, sqlite3.Row] = {
        row["rel_path"]: row
        for row in conn.execute(
            "SELECT id, rel_path, size_bytes, mtime_ns, status FROM videos WHERE root_id = ?",
            (root_id,),
        )
    }

    # 父子目录共存时，同一个物理文件可能落在两个根下。
    # 这里按绝对路径记录已被**别的根**索引的文件，避免播放流里出现重复条目。
    claimed: set[str] = {
        row["abs_path"]
        for row in conn.execute(
            "SELECT abs_path FROM videos WHERE root_id <> ? AND status = 'ok'", (root_id,)
        )
    }

    seen: set[str] = set()
    batch: list[WalkEntry] = []

    def flush() -> None:
        nonlocal batch
        if not batch:
            return
        conn.execute("BEGIN IMMEDIATE")
        try:
            for entry in batch:
                seen.add(entry.rel_path)
                row = existing.get(entry.rel_path)
                if row is None and entry.abs_path in claimed:
                    # 已被其他扫描目录收录，不再重复插入
                    stats.external += 1
                    continue
                if row is None:
                    conn.execute(
                        """
                        INSERT INTO videos(
                          root_id, rel_path, abs_path, filename, ext, title,
                          size_bytes, mtime_ns, inode,
                          media_state, cover_key, cover_status,
                          status, indexed_at, updated_at
                        ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                        """,
                        (
                            root_id,
                            entry.rel_path,
                            entry.abs_path,
                            entry.filename,
                            entry.ext,
                            title_for(entry.filename),
                            entry.size,
                            entry.mtime_ns,
                            entry.inode,
                            "pending",
                            cover_key(entry.rel_path, entry.size, entry.mtime_ns),
                            "pending",
                            "ok",
                            now,
                            now,
                        ),
                    )
                    stats.added += 1
                    continue

                if row["size_bytes"] == entry.size and row["mtime_ns"] == entry.mtime_ns:
                    if row["status"] == "missing":
                        conn.execute(
                            "UPDATE videos SET status='ok', updated_at=? WHERE id=?",
                            (now, row["id"]),
                        )
                        stats.restored += 1
                    continue

                conn.execute(
                    """
                    UPDATE videos SET
                      abs_path=?, filename=?, ext=?, title=?,
                      size_bytes=?, mtime_ns=?, inode=?,
                      media_state='pending', media_attempts=0,
                      cover_key=?, cover_status='pending', cover_error=NULL,
                      status='ok', probe_error=NULL,
                      duration=NULL, width=NULL, height=NULL, fps=NULL,
                      bitrate=NULL, container=NULL, vcodec=NULL, acodec=NULL,
                      playable=0, updated_at=?
                    WHERE id=?
                    """,
                    (
                        entry.abs_path,
                        entry.filename,
                        entry.ext,
                        title_for(entry.filename),
                        entry.size,
                        entry.mtime_ns,
                        entry.inode,
                        cover_key(entry.rel_path, entry.size, entry.mtime_ns),
                        now,
                        row["id"],
                    ),
                )
                stats.updated += 1
            conn.execute("COMMIT")
        except Exception:
            conn.execute("ROLLBACK")
            raise
        batch = []

    for entry in walk_videos(root_path):
        batch.append(entry)
        stats.total += 1
        if len(batch) >= 200:
            flush()
            if on_progress is not None:
                on_progress(stats)
    flush()

    # 文件已经不在磁盘上的记录：直接删除，不留「已失效」的占位。
    # 索引的意义是反映磁盘现状，留着一堆点不开的占位格只会干扰浏览；
    # 封面文件一并清掉，否则 data/covers 会无限增长。
    stale = [rel for rel in existing if rel not in seen]
    if stale:
        purged_keys: list[str] = []
        conn.execute("BEGIN IMMEDIATE")
        try:
            for i in range(0, len(stale), 400):
                chunk = stale[i : i + 400]
                placeholders = ",".join("?" * len(chunk))
                rows = conn.execute(
                    f"SELECT cover_key FROM videos WHERE root_id=? AND rel_path IN ({placeholders})",
                    (root_id, *chunk),
                ).fetchall()
                purged_keys.extend(r["cover_key"] for r in rows if r["cover_key"])
                conn.execute(
                    f"DELETE FROM videos WHERE root_id=? AND rel_path IN ({placeholders})",
                    (root_id, *chunk),
                )
            conn.execute("COMMIT")
        except Exception:
            conn.execute("ROLLBACK")
            raise

        # 封面文件在事务外删：删文件不可回滚，放在事务里没有意义
        for key in purged_keys:
            try:
                cover_path(key).unlink(missing_ok=True)
            except Exception:
                log.warning("封面删除失败：%s", key)

        stats.removed = len(stale)
        stats.missing = len(stale)  # 保留旧字段语义，供调用方统计"消失的文件数"

    conn.execute(
        "UPDATE scan_roots SET last_scan_at=? WHERE id=?", (now, root_id)
    )
    return stats
