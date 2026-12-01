from __future__ import annotations

import sqlite3
from collections.abc import Iterator
from pathlib import Path

from fastapi import APIRouter, Depends, Request
from fastapi.responses import FileResponse, Response, StreamingResponse

from app.db.connection import get_db
from app.services.media_io import mime_for, parse_range
from app.services.paths import PathError, cover_path
from app.services.runtime import ApiError

router = APIRouter(tags=["media"])

CHUNK = 256 * 1024


@router.get("/media/{video_id}")
def stream_media(
    video_id: int, request: Request, conn: sqlite3.Connection = Depends(get_db)
):
    row = conn.execute(
        "SELECT id, abs_path, ext, status, playable FROM videos WHERE id = ?", (video_id,)
    ).fetchone()
    if row is None:
        raise ApiError(404, "VIDEO_NOT_FOUND", "视频不存在")
    if row["status"] != "ok":
        raise ApiError(503, "MEDIA_UNAVAILABLE", "文件已不在磁盘上")

    path = Path(row["abs_path"])
    try:
        size = path.stat().st_size
    except OSError as exc:
        raise ApiError(503, "MEDIA_UNAVAILABLE", "无法读取文件") from exc

    etag = f'"{size}-{int(path.stat().st_mtime)}"'
    last_modified = _http_date(path.stat().st_mtime)
    mime = mime_for(path)

    base_headers = {
        "Accept-Ranges": "bytes",
        "Content-Type": mime,
        "Cache-Control": "private, max-age=0, must-revalidate",
        "ETag": etag,
        "Last-Modified": last_modified,
        "X-Content-Type-Options": "nosniff",
    }

    if request.headers.get("if-none-match") == etag:
        return Response(status_code=304, headers=base_headers)

    parsed = parse_range(request.headers.get("range"), size)

    if parsed == "unsatisfiable":
        return Response(
            status_code=416,
            headers={**base_headers, "Content-Range": f"bytes */{size}"},
        )

    if parsed == "invalid" or parsed is None:
        headers = {**base_headers, "Content-Length": str(size)}
        return StreamingResponse(
            _iter_file(path, 0, size - 1), status_code=200, headers=headers, media_type=mime
        )

    headers = {
        **base_headers,
        "Content-Range": parsed.content_range(size),
        "Content-Length": str(parsed.length),
    }
    return StreamingResponse(
        _iter_file(path, parsed.start, parsed.end),
        status_code=206,
        headers=headers,
        media_type=mime,
    )


def _iter_file(path: Path, start: int, end: int) -> Iterator[bytes]:
    remaining = end - start + 1
    try:
        with path.open("rb") as fh:
            fh.seek(start)
            while remaining > 0:
                chunk = fh.read(min(CHUNK, remaining))
                if not chunk:
                    break
                remaining -= len(chunk)
                yield chunk
    except OSError:
        return


def _http_date(ts: float) -> str:
    from email.utils import formatdate

    return formatdate(ts, usegmt=True)


@router.get("/media/{video_id}/meta")
def media_meta(video_id: int, conn: sqlite3.Connection = Depends(get_db)) -> dict:
    row = conn.execute(
        "SELECT id, status, playable, duration, width, height, cover_key, cover_status"
        " FROM videos WHERE id = ?",
        (video_id,),
    ).fetchone()
    if row is None:
        raise ApiError(404, "VIDEO_NOT_FOUND", "视频不存在")
    return {
        "id": row["id"],
        "status": row["status"],
        "playable": {0: "unknown", 1: "yes", 2: "no_browser", 3: "transcoded"}.get(
            row["playable"], "unknown"
        ),
        "duration": row["duration"],
        "width": row["width"],
        "height": row["height"],
        "transcoded": False,
        "coverUrl": (
            f"/covers/{row['cover_key']}.webp"
            if row["cover_key"] and row["cover_status"] == "ok"
            else None
        ),
    }


@router.get("/covers/{key}.webp")
def get_cover(key: str):
    try:
        path = cover_path(key)
    except PathError as exc:
        raise ApiError(400, exc.code, str(exc)) from exc

    if not path.is_file():
        raise ApiError(404, "COVER_NOT_FOUND", "封面尚未生成")

    return FileResponse(
        path,
        media_type="image/webp",
        headers={"Cache-Control": "public, max-age=31536000, immutable"},
    )
