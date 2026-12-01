from __future__ import annotations

import json
import sqlite3
import time
from typing import Any

from app.db.connection import connect

SETTINGS_KEY = "app"

# 全部默认值集中在这里。api_settings 负责读写，其它模块通过 prefs() 消费。
DEFAULTS: dict[str, dict[str, Any]] = {
    "media": {
        "scanOnStart": True,
        "coverTimeStrategy": "percentage",
        "coverTimePercent": 0.12,
        "coverTimeFixed": 3.0,
        "coverLongEdge": 720,
        "coverQuality": 75,
    },
    "playback": {
        "autoplay": True,
        "mutedByDefault": True,
        "volume": 0.8,
        "preloadCount": 1,
        "loop": False,
        "advanceOnEnd": True,
        "doubleTapSeekSeconds": 10,
        "keyboardEnabled": True,
        "wheelEnabled": True,
    },
    "library": {
        "defaultSort": "indexedAt",
        "cardRatio": "portrait",
        "showFilename": True,
    },
    "history": {"enabled": True, "keep": 5000},
    "transcode": {"maxCacheMb": 2048, "preset": "veryfast", "crf": 23},
}

# 进程内缓存：封面生成时每条都会读一次，不能每次都查库。
# 写入设置时调用 invalidate() 立刻失效。
_TTL_SECONDS = 3.0
_cache: dict[str, Any] = {"value": None, "at": 0.0}


def deep_merge(base: dict, patch: dict) -> dict:
    out = dict(base)
    for key, value in patch.items():
        if isinstance(value, dict) and isinstance(out.get(key), dict):
            out[key] = deep_merge(out[key], value)
        else:
            out[key] = value
    return out


def load_prefs(conn: sqlite3.Connection | None = None) -> dict:
    own = conn is None
    if conn is None:
        conn = connect()
    try:
        row = conn.execute(
            "SELECT value FROM settings WHERE key = ?", (SETTINGS_KEY,)
        ).fetchone()
        stored: dict = {}
        if row is not None:
            try:
                stored = json.loads(row["value"])
            except (json.JSONDecodeError, TypeError):
                stored = {}
        return deep_merge(DEFAULTS, stored)
    finally:
        if own:
            conn.close()


def prefs() -> dict:
    """带 TTL 的读入口。后台 worker 与请求处理都用这个。"""
    now = time.monotonic()
    cached = _cache["value"]
    if cached is not None and now - _cache["at"] < _TTL_SECONDS:
        return cached
    value = load_prefs()
    _cache["value"] = value
    _cache["at"] = now
    return value


def invalidate() -> None:
    _cache["value"] = None
    _cache["at"] = 0.0


def media_prefs() -> dict:
    return prefs()["media"]


def playback_prefs() -> dict:
    return prefs()["playback"]
