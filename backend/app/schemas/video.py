from __future__ import annotations

import sqlite3
from typing import Any

PLAYABLE_MAP = {0: "unknown", 1: "yes", 2: "no_browser", 3: "transcoded"}
MEDIA_STATE_ORDER = ("pending", "probed", "ready", "failed")


def video_to_dict(row: sqlite3.Row) -> dict[str, Any]:
    width = row["width"]
    height = row["height"]
    aspect: float | None = None
    if width and height:
        aspect = round(float(width) / float(height), 4)

    key = row["cover_key"]
    media_state = row["media_state"]
    if media_state not in MEDIA_STATE_ORDER:
        media_state = "pending"

    return {
        "id": row["id"],
        "title": row["title"],
        "filename": row["filename"],
        "relPath": row["rel_path"],
        "rootId": row["root_id"],
        "ext": row["ext"],
        "sizeBytes": row["size_bytes"],
        "duration": row["duration"],
        "width": width,
        "height": height,
        "aspectRatio": aspect,
        "fps": row["fps"],
        "container": row["container"],
        "vcodec": row["vcodec"],
        "acodec": row["acodec"],
        "playable": PLAYABLE_MAP.get(row["playable"], "unknown"),
        "status": row["status"],
        "mediaState": media_state,
        "coverUrl": f"/covers/{key}.webp" if key and row["cover_status"] == "ok" else None,
        "streamUrl": f"/media/{row['id']}",
        "mtime": row["mtime_ns"] and _iso_from_ns(row["mtime_ns"]),
        "indexedAt": row["indexed_at"],
        "playedCount": row["played_count"],
        "lastPlayedAt": row["last_played_at"],
    }


def _iso_from_ns(ns: int) -> str:
    from datetime import datetime, timezone

    seconds = ns / 1_000_000_000
    return (
        datetime.fromtimestamp(seconds, tz=timezone.utc)
        .isoformat(timespec="seconds")
        .replace("+00:00", "Z")
    )
