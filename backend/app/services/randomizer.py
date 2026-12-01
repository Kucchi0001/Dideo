from __future__ import annotations

import sqlite3
from typing import Literal

from app.config import get_settings

DEDUPE_NONE = "none"
DEDUPE_RELAXED_EXCLUDE = "relaxedExclude"
DEDUPE_RELAXED_RECENT = "relaxedRecent"
DEDUPE_REPEAT = "allowRepeat"

PLAYABLE_OK_SQL = "playable IN (1, 3)"


def _pool_count(conn: sqlite3.Connection, root_id: int | None) -> int:
    sql = f"SELECT COUNT(*) AS n FROM videos WHERE status='ok' AND {PLAYABLE_OK_SQL}"
    args: tuple = ()
    if root_id is not None:
        sql += " AND root_id = ?"
        args = (root_id,)
    return int(conn.execute(sql, args).fetchone()["n"])


def dedupe_window(total: int) -> int:
    """
    池子越小，窗口相对越大；小到 10 条以下时放弃去重。
    见 docs/08 / docs/03 §4。
    """
    settings = get_settings()
    if total < 10:
        return 0
    if total <= 50:
        return max(1, int(total * 0.5))
    return int(
        min(max(int(total * settings.dedupe_ratio), settings.dedupe_min), settings.dedupe_max)
    )


def stream_batch(
    conn: sqlite3.Connection,
    limit: int = 8,
    exclude: list[int] | None = None,
    root_id: int | None = None,
) -> dict:
    """
    返回一批随机视频，带降级链。
    保证：total > 0 时 items 非空。
    """
    total = _pool_count(conn, root_id)
    if total == 0:
        return {"items": [], "pool": {"total": 0, "eligible": 0, "window": 0, "degraded": DEDUPE_NONE}}

    window = dedupe_window(total)
    recent: list[int] = []
    if window > 0:
        recent = [
            int(r["video_id"])
            for r in conn.execute(
                "SELECT video_id FROM play_events ORDER BY played_at DESC LIMIT ?",
                (window,),
            )
        ]
    exclude = [int(x) for x in (exclude or [])]

    def fetch(extra_where: str, extra_args: tuple) -> list[sqlite3.Row]:
        sql = (
            "SELECT * FROM videos WHERE status='ok' AND " + PLAYABLE_OK_SQL
        )
        args: list = []
        if root_id is not None:
            sql += " AND root_id = ?"
            args.append(root_id)
        sql += extra_where
        args.extend(extra_args)
        sql += " ORDER BY RANDOM() LIMIT ?"
        args.append(limit)
        return list(conn.execute(sql, tuple(args)))

    degraded = DEDUPE_NONE
    rows: list[sqlite3.Row] = []

    if exclude or recent:
        where = ""
        args: list = []
        if exclude:
            where += f" AND id NOT IN ({','.join('?' * len(exclude))})"
            args.extend(exclude)
        if recent:
            where += f" AND id NOT IN ({','.join('?' * len(recent))})"
            args.extend(recent)
        rows = fetch(where, tuple(args))

    if len(rows) < limit and exclude:
        # 降级 1：放弃 exclude，仍尊重 recent
        where = ""
        args = []
        if recent:
            where += f" AND id NOT IN ({','.join('?' * len(recent))})"
            args.extend(recent)
        rows = fetch(where, tuple(args))
        if rows:
            degraded = DEDUPE_RELAXED_EXCLUDE

    if len(rows) < limit and recent:
        # 降级 2：recent 只取前一半
        half = recent[: max(1, len(recent) // 2)]
        where = f" AND id NOT IN ({','.join('?' * len(half))})"
        rows = fetch(where, tuple(half))
        if rows:
            degraded = DEDUPE_RELAXED_RECENT

    if not rows:
        # 降级 3：完全放弃去重
        rows = fetch("", ())
        degraded = DEDUPE_REPEAT

    eligible = max(0, total - len(recent))
    return {
        "items": rows,
        "pool": {
            "total": total,
            "eligible": eligible,
            "window": window,
            "degraded": degraded,
        },
    }


def record_play(conn: sqlite3.Connection, video_id: int, position: float | None, watched: float | None) -> None:
    from app.db.migrate import utcnow

    now = utcnow()
    conn.execute("BEGIN IMMEDIATE")
    try:
        conn.execute(
            "INSERT INTO play_events(video_id, played_at, position, watched) VALUES (?,?,?,?)",
            (video_id, now, position, watched),
        )
        conn.execute(
            "UPDATE videos SET played_count = played_count + 1, last_played_at = ? WHERE id = ?",
            (now, video_id),
        )
        conn.execute("COMMIT")
    except Exception:
        conn.execute("ROLLBACK")
        raise
