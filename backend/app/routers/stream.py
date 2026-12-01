from __future__ import annotations

import sqlite3

from fastapi import APIRouter, Depends, Query
from pydantic import BaseModel

from app.db.connection import get_db
from app.schemas.video import video_to_dict
from app.services.randomizer import record_play, stream_batch
from app.services.runtime import ApiError

router = APIRouter(prefix="/api", tags=["stream"])


@router.get("/stream/next")
def next_batch(
    limit: int = Query(8, ge=1, le=30),
    exclude: str = "",
    root_id: int | None = Query(None, alias="rootId"),
    conn: sqlite3.Connection = Depends(get_db),
) -> dict:
    ids: list[int] = []
    for part in exclude.split(","):
        part = part.strip()
        if not part:
            continue
        try:
            ids.append(int(part))
        except ValueError:
            continue

    result = stream_batch(conn, limit=limit, exclude=ids, root_id=root_id)
    return {
        "items": [video_to_dict(r) for r in result["items"]],
        "pool": result["pool"],
    }


class HistoryBody(BaseModel):
    videoId: int
    position: float | None = None
    watched: float | None = None


@router.post("/history", status_code=204)
def add_history(body: HistoryBody, conn: sqlite3.Connection = Depends(get_db)) -> None:
    row = conn.execute("SELECT id FROM videos WHERE id = ?", (body.videoId,)).fetchone()
    if row is None:
        raise ApiError(404, "VIDEO_NOT_FOUND", "视频不存在")
    record_play(conn, body.videoId, body.position, body.watched)


@router.get("/history")
def list_history(
    limit: int = Query(50, ge=1, le=200),
    conn: sqlite3.Connection = Depends(get_db),
) -> dict:
    rows = conn.execute(
        """
        SELECT v.*, e.played_at AS e_played_at, e.position AS e_position
        FROM play_events e
        JOIN videos v ON v.id = e.video_id
        WHERE e.id IN (
          SELECT MAX(id) FROM play_events GROUP BY video_id
        )
        ORDER BY e.played_at DESC
        LIMIT ?
        """,
        (limit,),
    ).fetchall()
    return {
        "items": [
            {
                "video": video_to_dict(r),
                "playedAt": r["e_played_at"],
                "position": r["e_position"],
            }
            for r in rows
        ],
        "nextCursor": None,
    }


@router.delete("/history")
def clear_history(conn: sqlite3.Connection = Depends(get_db)) -> dict:
    with conn:
        conn.execute("BEGIN IMMEDIATE")
        count = conn.execute("SELECT COUNT(*) AS n FROM play_events").fetchone()["n"]
        conn.execute("DELETE FROM play_events")
        conn.execute("COMMIT")
    return {"cleared": int(count)}
