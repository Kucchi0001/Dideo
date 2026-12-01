from __future__ import annotations

import sqlite3

from fastapi import APIRouter, Depends, Query
from pydantic import BaseModel

from app.db.connection import get_db
from app.services.runtime import ApiError, scan_runner

router = APIRouter(prefix="/api/scan", tags=["scan"])


class StartBody(BaseModel):
    rootId: int | None = None
    scope: str = "all"


@router.post("")
def start(body: StartBody | None = None) -> dict:
    root_id = body.rootId if body else None
    job_id = scan_runner.start(root_id)
    return {"jobId": job_id, "state": "queued" if not scan_runner.status()["running"] else "running"}


@router.get("/status")
def status() -> dict:
    return scan_runner.status()


@router.post("/cancel")
def cancel() -> dict:
    scan_runner.cancel.set()
    return {"cancelled": True}


@router.get("/roots")
def roots(conn: sqlite3.Connection = Depends(get_db)) -> dict:
    rows = conn.execute(
        """
        SELECT r.*, (SELECT COUNT(*) FROM videos v WHERE v.root_id = r.id) AS video_count
        FROM scan_roots r ORDER BY r.id
        """
    ).fetchall()
    return {
        "items": [
            {
                "id": r["id"],
                "path": r["path"],
                "label": r["label"],
                "recursive": bool(r["recursive"]),
                "enabled": bool(r["enabled"]),
                "videoCount": int(r["video_count"] or 0),
                "lastScanAt": r["last_scan_at"],
            }
            for r in rows
        ]
    }


class RootBody(BaseModel):
    path: str
    label: str | None = None


@router.post("/roots")
def add_root(body: RootBody, conn: sqlite3.Connection = Depends(get_db)) -> dict:
    from pathlib import Path

    from app.db.migrate import utcnow
    from app.services.paths import PathError, within_roots

    try:
        resolved = within_roots(Path(body.path))
    except PathError as exc:
        raise ApiError(400, "INVALID_PATH", str(exc)) from exc

    if not resolved.is_dir():
        raise ApiError(400, "INVALID_PATH", "目录不存在")

    # 只拒绝完全相同的路径。
    #
    # 父子目录是允许的：PVS_VIDEO_ROOTS 是挂载白名单，用户想加的多半就是
    # 白名单根下面的子目录；如果连父子也拒绝，这个功能就完全没有可用路径。
    # 同一文件被两个根覆盖时的重复由 scanner 按 abs_path 去重。
    for existing in conn.execute("SELECT path FROM scan_roots").fetchall():
        try:
            other = Path(existing["path"]).resolve()
        except OSError:
            continue
        if resolved == other:
            raise ApiError(409, "ROOT_OVERLAP", f"该目录已在扫描列表中：{other}")

    with conn:
        conn.execute("BEGIN IMMEDIATE")
        try:
            cur = conn.execute(
                "INSERT INTO scan_roots(path, label, recursive, enabled, created_at)"
                " VALUES (?,?,1,1,?)",
                (str(resolved), body.label or resolved.name, utcnow()),
            )
        except sqlite3.IntegrityError as exc:
            conn.execute("ROLLBACK")
            raise ApiError(409, "ROOT_EXISTS", "该目录已在扫描列表中") from exc
        conn.execute("COMMIT")
    return {"id": int(cur.lastrowid)}


class RootPatch(BaseModel):
    enabled: bool | None = None
    label: str | None = None


@router.patch("/roots/{root_id}")
def patch_root(
    root_id: int, body: RootPatch, conn: sqlite3.Connection = Depends(get_db)
) -> dict:
    """启用 / 停用一个扫描目录。停用后不参与「扫描全部」。"""
    row = conn.execute("SELECT id FROM scan_roots WHERE id=?", (root_id,)).fetchone()
    if row is None:
        raise ApiError(404, "ROOT_NOT_FOUND", "扫描根不存在")

    sets: list[str] = []
    args: list = []
    if body.enabled is not None:
        sets.append("enabled=?")
        args.append(1 if body.enabled else 0)
    if body.label is not None:
        sets.append("label=?")
        args.append(body.label.strip()[:80] or None)
    if not sets:
        return {"id": root_id}

    with conn:
        conn.execute("BEGIN IMMEDIATE")
        conn.execute(
            f"UPDATE scan_roots SET {', '.join(sets)} WHERE id=?", (*args, root_id)
        )
        conn.execute("COMMIT")
    return {"id": root_id}


@router.delete("/roots/{root_id}")
def delete_root(
    root_id: int,
    confirm: bool = False,
    conn: sqlite3.Connection = Depends(get_db),
) -> dict:
    row = conn.execute("SELECT id FROM scan_roots WHERE id=?", (root_id,)).fetchone()
    if row is None:
        raise ApiError(404, "ROOT_NOT_FOUND", "扫描根不存在")
    if not confirm:
        raise ApiError(
            400,
            "CONFIRM_REQUIRED",
            "移除目录会一并删掉其下所有索引记录（不会删除原始视频文件），需要 confirm=true",
        )
    with conn:
        conn.execute("BEGIN IMMEDIATE")
        count = conn.execute(
            "SELECT COUNT(*) AS n FROM videos WHERE root_id=?", (root_id,)
        ).fetchone()["n"]
        conn.execute("DELETE FROM scan_roots WHERE id=?", (root_id,))
        conn.execute("COMMIT")
    return {"removed": int(count)}


@router.get("/jobs")
def jobs(limit: int = Query(20, ge=1, le=100), conn: sqlite3.Connection = Depends(get_db)) -> dict:
    rows = conn.execute(
        "SELECT * FROM scan_jobs ORDER BY started_at DESC LIMIT ?", (limit,)
    ).fetchall()
    return {
        "items": [
            {
                "id": r["id"],
                "state": r["state"],
                "phase": r["phase"],
                "totalFiles": r["total_files"],
                "added": r["added"],
                "updated": r["updated"],
                "missing": r["missing"],
                "failed": r["failed"],
                "error": r["error"],
                "startedAt": r["started_at"],
                "finishedAt": r["finished_at"],
            }
            for r in rows
        ]
    }
