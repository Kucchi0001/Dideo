from __future__ import annotations

import platform
import shutil
import sqlite3
import subprocess
import time
from pathlib import Path

from fastapi import APIRouter, Depends

from app.config import get_settings
from app.db.connection import get_db
from app.services.runtime import ApiError

router = APIRouter(tags=["system"])

VERSION = "0.1.1"
API_VERSION = 1
STARTED_AT = time.time()


def _tool_version(binary: str) -> str | None:
    path = shutil.which(binary)
    if not path:
        return None
    try:
        out = subprocess.run(
            [path, "-version"], capture_output=True, timeout=5, check=False
        ).stdout.decode("utf-8", "replace")
        return out.splitlines()[0].split(" version ")[-1].split()[0] if out else None
    except (OSError, subprocess.SubprocessError):
        return None


def _dir_size(path: Path) -> int:
    total = 0
    if not path.exists():
        return 0
    for item in path.rglob("*"):
        try:
            if item.is_file():
                total += item.stat().st_size
        except OSError:
            continue
    return total


@router.get("/health")
def health() -> dict:
    return {"ok": True}


@router.get("/api/system")
def system(conn: sqlite3.Connection = Depends(get_db)) -> dict:
    settings = get_settings()

    counts = conn.execute(
        "SELECT COUNT(*) AS n,"
        " SUM(CASE WHEN status='missing' THEN 1 ELSE 0 END) AS missing,"
        " SUM(CASE WHEN media_state='ready' THEN 1 ELSE 0 END) AS ready,"
        " SUM(CASE WHEN media_state IN ('pending','probed') THEN 1 ELSE 0 END) AS pending"
        " FROM videos"
    ).fetchone()

    try:
        db_size = settings.db_path.stat().st_size
    except OSError:
        db_size = 0

    wal = settings.db_path.with_name(settings.db_path.name + "-wal")
    try:
        wal_size = wal.stat().st_size
    except OSError:
        wal_size = 0

    events = conn.execute("SELECT COUNT(*) AS n FROM play_events").fetchone()["n"]

    usage = shutil.disk_usage(settings.data_dir)

    return {
        "version": VERSION,
        "apiVersion": API_VERSION,
        "uptimeSeconds": int(time.time() - STARTED_AT),
        "db": {
            "sizeBytes": db_size,
            "walSizeBytes": wal_size,
            "videoCount": int(counts["n"] or 0),
            "missingCount": int(counts["missing"] or 0),
            "readyCount": int(counts["ready"] or 0),
            "pendingCount": int(counts["pending"] or 0),
            "eventCount": int(events or 0),
        },
        "storage": {
            "coversBytes": _dir_size(settings.covers_dir),
            "transcodeBytes": _dir_size(settings.cache_dir / "transcodes"),
            "diskTotalBytes": usage.total,
            "diskFreeBytes": usage.free,
        },
        "tools": {"ffmpeg": _tool_version("ffmpeg"), "ffprobe": _tool_version("ffprobe")},
        "runtime": {"python": platform.python_version(), "platform": platform.platform()},
        "config": {
            "videoRoots": [str(p) for p in settings.roots],
            "mediaWorkers": settings.media_workers,
            "scanOnStart": settings.scan_on_start,
            "authRequired": bool(settings.app_password),
        },
        "paths": {
            "db": str(settings.db_dir),
            "covers": str(settings.covers_dir),
            "cache": str(settings.cache_dir),
            "logs": str(settings.logs_dir),
        },
    }


@router.post("/api/system/cleanup")
def cleanup(
    target: str = "transcodeCache", conn: sqlite3.Connection = Depends(get_db)
) -> dict:
    settings = get_settings()
    removed = 0
    freed = 0

    if target == "transcodeCache":
        folder = settings.cache_dir / "transcodes"
        for item in folder.glob("*.mp4"):
            try:
                size = item.stat().st_size
                item.unlink()
                removed += 1
                freed += size
            except OSError:
                continue
    elif target == "missingRecords":
        with conn:
            conn.execute("BEGIN IMMEDIATE")
            cur = conn.execute("DELETE FROM videos WHERE status='missing'")
            removed = cur.rowcount or 0
            conn.execute("COMMIT")
    elif target == "history":
        with conn:
            conn.execute("BEGIN IMMEDIATE")
            cur = conn.execute("DELETE FROM play_events")
            removed = cur.rowcount or 0
            conn.execute("COMMIT")
    else:
        raise ApiError(400, "INVALID_TARGET", f"未知的清理目标: {target}")

    return {"removed": removed, "freedBytes": freed}
