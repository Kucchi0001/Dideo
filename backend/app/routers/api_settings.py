from __future__ import annotations

import json
import sqlite3

from fastapi import APIRouter, Depends
from pydantic import BaseModel

from app.config import get_settings
from app.db.connection import get_db
from app.db.migrate import utcnow
from app.services import prefs as prefs_service

router = APIRouter(prefix="/api", tags=["settings"])

DEFAULTS = prefs_service.DEFAULTS
SETTINGS_KEY = prefs_service.SETTINGS_KEY


def read_settings(conn: sqlite3.Connection) -> dict:
    merged = prefs_service.load_prefs(conn)
    merged["media"]["roots"] = [str(p) for p in get_settings().roots]
    return merged


@router.get("/settings")
def get_settings_api(conn: sqlite3.Connection = Depends(get_db)) -> dict:
    return read_settings(conn)


class SettingsPatch(BaseModel):
    media: dict | None = None
    playback: dict | None = None
    library: dict | None = None
    history: dict | None = None
    transcode: dict | None = None


@router.put("/settings")
def put_settings(body: SettingsPatch, conn: sqlite3.Connection = Depends(get_db)) -> dict:
    current = read_settings(conn)
    patch = {k: v for k, v in body.model_dump().items() if v is not None}

    # 只允许改白名单内的键，挡住 roots 之类的只读项
    cleaned: dict = {}
    for section, values in patch.items():
        if section not in DEFAULTS or not isinstance(values, dict):
            continue
        allowed = set(DEFAULTS[section].keys())
        cleaned[section] = {k: v for k, v in values.items() if k in allowed}

    merged = prefs_service.deep_merge(current, cleaned)
    merged["media"].pop("roots", None)

    with conn:
        conn.execute("BEGIN IMMEDIATE")
        conn.execute(
            "INSERT INTO settings(key, value, updated_at) VALUES (?,?,?)"
            " ON CONFLICT(key) DO UPDATE SET value=excluded.value, updated_at=excluded.updated_at",
            (SETTINGS_KEY, json.dumps(merged, ensure_ascii=False), utcnow()),
        )
        conn.execute("COMMIT")

    # 立刻让后台 worker 看到新值（否则要等 TTL 过期）
    prefs_service.invalidate()
    return read_settings(conn)
