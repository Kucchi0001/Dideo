from __future__ import annotations

import sqlite3
from pathlib import Path

from fastapi import APIRouter, Depends, Query
from pydantic import BaseModel, Field

from app.config import get_settings
from app.db.connection import get_db
from app.db.migrate import utcnow
from app.schemas.video import video_to_dict
from app.services.paths import PathError, cover_path, within_roots
from app.services.runtime import ApiError
from app.workers.media_queue import PRIO_VISIBLE, media_queue

router = APIRouter(prefix="/api", tags=["videos"])

SORT_SQL = {
    "indexedAt": "v.indexed_at DESC, v.id DESC",
    "title": "v.title COLLATE NOCASE ASC, v.id ASC",
    "size": "v.size_bytes DESC, v.id DESC",
    "duration": "v.duration DESC, v.id DESC",
    "mtime": "v.mtime_ns DESC, v.id DESC",
    "played": "v.played_count DESC, v.id DESC",
}


def _like_escape(raw: str) -> str:
    return raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")


def _search_clause(conn: sqlite3.Connection, q: str) -> tuple[str, list]:
    """
    FTS5 优先；语法错误或未命中的中文子串回退到 LIKE。
    unicode61 对中文按字切分，短词组合时常漏，所以给一条兜底路径。
    """
    cleaned = q.strip()
    if not cleaned:
        return "", []

    try:
        tokens = [t for t in cleaned.replace('"', " ").split() if t]
        if tokens:
            match = " ".join(f'"{t}"*' for t in tokens)
            rows = conn.execute(
                "SELECT rowid FROM videos_fts WHERE videos_fts MATCH ? LIMIT 1", (match,)
            ).fetchall()
            if rows:
                return (
                    " AND v.id IN (SELECT rowid FROM videos_fts WHERE videos_fts MATCH ?)",
                    [match],
                )
    except sqlite3.OperationalError:
        pass

    pattern = f"%{_like_escape(cleaned)}%"
    return (
        " AND (v.title LIKE ? ESCAPE '\\' OR v.filename LIKE ? ESCAPE '\\')",
        [pattern, pattern],
    )


@router.get("/videos")
def list_videos(
    conn: sqlite3.Connection = Depends(get_db),
    q: str = "",
    status: str = "ok",
    playable_only: bool = Query(False, alias="playable"),
    root_id: int | None = Query(None, alias="rootId"),
    sort: str = "indexedAt",
    order: str = "desc",
    offset: int = 0,
    limit: int = Query(40, ge=1, le=200),
) -> dict:
    where = ["1=1"]
    args: list = []

    if status == "all":
        where.append("v.status IN ('ok','missing','error')")
    else:
        where.append("v.status = ?")
        args.append(status)

    if playable_only:
        where.append("v.playable IN (1,3)")

    if root_id is not None:
        where.append("v.root_id = ?")
        args.append(root_id)

    search_where, search_args = _search_clause(conn, q)
    if search_where:
        where.append(search_where.lstrip(" AND "))
        args.extend(search_args)

    clause = " AND ".join(where)
    order_sql = SORT_SQL.get(sort, SORT_SQL["indexedAt"])
    if order == "asc" and sort == "indexedAt":
        order_sql = "v.indexed_at ASC, v.id ASC"

    total_row = conn.execute(f"SELECT COUNT(*) AS n FROM videos v WHERE {clause}", args).fetchone()
    total = int(total_row["n"]) if total_row else 0

    rows = conn.execute(
        f"SELECT v.* FROM videos v WHERE {clause} ORDER BY {order_sql} LIMIT ? OFFSET ?",
        (*args, limit, max(0, offset)),
    ).fetchall()

    return {
        "items": [video_to_dict(r) for r in rows],
        "total": total,
        "nextCursor": None,
    }


@router.get("/videos/{video_id}")
def get_video(video_id: int, conn: sqlite3.Connection = Depends(get_db)) -> dict:
    row = conn.execute("SELECT * FROM videos WHERE id = ?", (video_id,)).fetchone()
    if row is None:
        raise ApiError(404, "VIDEO_NOT_FOUND", "视频不存在或已被移除")
    return video_to_dict(row)


class PatchBody(BaseModel):
    title: str = Field(min_length=1, max_length=200)


@router.patch("/videos/{video_id}")
def patch_video(
    video_id: int, body: PatchBody, conn: sqlite3.Connection = Depends(get_db)
) -> dict:
    title = body.title.strip()
    if not title:
        raise ApiError(422, "VALIDATION_ERROR", "标题不能为空")
    with conn:
        conn.execute("BEGIN IMMEDIATE")
        cur = conn.execute(
            "UPDATE videos SET title = ?, updated_at = ? WHERE id = ?",
            (title, utcnow(), video_id),
        )
        conn.execute("COMMIT")
    if cur.rowcount == 0:
        raise ApiError(404, "VIDEO_NOT_FOUND", "视频不存在")
    row = conn.execute("SELECT * FROM videos WHERE id = ?", (video_id,)).fetchone()
    return video_to_dict(row)


class DeleteBody(BaseModel):
    confirmName: str | None = None


@router.delete("/videos/{video_id}")
def delete_video(
    video_id: int,
    mode: str = "record",
    body: DeleteBody | None = None,
    conn: sqlite3.Connection = Depends(get_db),
) -> dict:
    row = conn.execute("SELECT * FROM videos WHERE id = ?", (video_id,)).fetchone()
    if row is None:
        raise ApiError(404, "VIDEO_NOT_FOUND", "视频不存在")

    file_removed = False
    if mode == "file":
        confirm = (body.confirmName or "").strip() if body else ""
        if confirm != row["filename"]:
            raise ApiError(403, "CONFIRM_REQUIRED", "删除物理文件需精确确认文件名")
        try:
            target = within_roots(Path(row["abs_path"]))
        except PathError as exc:
            raise ApiError(403, "PATH_FORBIDDEN", str(exc)) from exc
        try:
            target.unlink(missing_ok=True)
            file_removed = True
        except OSError as exc:
            raise ApiError(500, "DELETE_FAILED", f"删除文件失败: {exc}") from exc

    key = row["cover_key"]
    if key:
        try:
            cover_path(key).unlink(missing_ok=True)
        except (PathError, OSError):
            pass

    with conn:
        conn.execute("BEGIN IMMEDIATE")
        conn.execute("DELETE FROM videos WHERE id = ?", (video_id,))
        conn.execute("COMMIT")

    return {"deleted": 1, "mode": mode, "fileRemoved": file_removed}


@router.post("/videos/{video_id}/cover")
def regenerate_cover(video_id: int, conn: sqlite3.Connection = Depends(get_db)) -> dict:
    row = conn.execute("SELECT id FROM videos WHERE id = ?", (video_id,)).fetchone()
    if row is None:
        raise ApiError(404, "VIDEO_NOT_FOUND", "视频不存在")
    with conn:
        conn.execute("BEGIN IMMEDIATE")
        conn.execute(
            "UPDATE videos SET cover_status='pending', cover_error=NULL,"
            " media_state='probed', media_attempts=0, updated_at=? WHERE id=?",
            (utcnow(), video_id),
        )
        conn.execute("COMMIT")
    media_queue.push(video_id, PRIO_VISIBLE, force=True)
    return {"queued": True}


class WarmupBody(BaseModel):
    ids: list[int] = Field(default_factory=list)


@router.post("/covers/warmup")
def warmup(body: WarmupBody, conn: sqlite3.Connection = Depends(get_db)) -> dict:
    ids = [int(i) for i in body.ids][:40]
    if not ids:
        return {"accepted": 0, "alreadyReady": 0, "ignored": 0}

    placeholders = ",".join("?" * len(ids))
    rows = conn.execute(
        f"SELECT id, media_state FROM videos WHERE id IN ({placeholders})", ids
    ).fetchall()
    known = {int(r["id"]): r["media_state"] for r in rows}

    accepted = already = ignored = 0
    for vid in ids:
        state = known.get(vid)
        if state is None:
            ignored += 1
        elif state == "ready":
            already += 1
        elif state == "failed":
            ignored += 1
        elif media_queue.push(vid, PRIO_VISIBLE):
            accepted += 1

    return {"accepted": accepted, "alreadyReady": already, "ignored": ignored}
