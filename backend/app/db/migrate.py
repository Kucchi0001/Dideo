from __future__ import annotations

import logging
from datetime import datetime, timezone
from pathlib import Path

from app.config import get_settings
from app.db.connection import connect

log = logging.getLogger(__name__)

SCHEMA_SQL = Path(__file__).with_name("schema.sql")
LATEST_VERSION = 1


def utcnow() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="seconds").replace("+00:00", "Z")


def _read_version(conn) -> int | None:
    try:
        row = conn.execute(
            "SELECT value FROM schema_meta WHERE key = 'version'"
        ).fetchone()
    except Exception:
        return None
    if row is None:
        return None
    try:
        return int(row["value"])
    except (TypeError, ValueError):
        return None


def migrate() -> int:
    """
    新库：整份执行 schema.sql，写入 LATEST_VERSION。
    老库：版本落后则拒绝——本项目只发布过 v1，没有可推进的迁移。
    版本超前（用户降级镜像）：拒绝启动，绝不自动回退。
    """
    settings = get_settings()
    settings.ensure_dirs()

    conn = connect()
    try:
        current = _read_version(conn)

        if current is None:
            conn.executescript(SCHEMA_SQL.read_text(encoding="utf-8"))
            conn.execute(
                "INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('version', ?)",
                (str(LATEST_VERSION),),
            )
            log.info("数据库已初始化（version=%s）", LATEST_VERSION)
            return LATEST_VERSION

        if current < LATEST_VERSION:
            raise SystemExit(
                f"数据库版本 {current} 低于代码要求的 {LATEST_VERSION}，"
                "但本项目还没有对应的迁移脚本。请备份后重建。"
            )

        if current > LATEST_VERSION:
            raise SystemExit(
                f"数据库版本 {current} 高于代码要求的 {LATEST_VERSION}："
                "你可能回退到了旧镜像。拒绝启动以免损坏数据。"
            )

        log.info("数据库版本 %s，无需迁移", current)
        return current
    finally:
        conn.close()


def ensure_roots() -> list[int]:
    """
    把 PVS_VIDEO_ROOTS 里的**每一个**目录都注册进 scan_roots。

    - 已存在的目录保留原 id 与 enabled 状态，不覆盖用户的启停选择
    - 返回本轮可见的所有 root id

    多个目录的挂载方式见 .env.example / docker-compose.yml。
    """
    settings = get_settings()
    status = settings.root_status()

    if not status:
        log.error("PVS_VIDEO_ROOTS 为空 —— 没有配置任何视频目录")
        return []

    # 逐个说明每一项目录的状态，别让用户去猜"为什么没有根目录"
    for raw, _resolved, state in status:
        if state == "missing":
            log.error(
                "视频目录 %s 不存在。通常是启动时漏了挂载，补上："
                "-v /宿主机上的视频目录:%s:ro",
                raw,
                raw,
            )
        elif state == "not_dir":
            log.error("视频目录 %s 存在，但它不是一个目录", raw)

    roots = settings.roots
    if not roots:
        log.error(
            "没有任何可用的视频目录 —— 索引与播放都无法进行。"
            "Web 界面仍可打开，挂好目录后在设置页点「全部扫描」。"
        )
        return []

    now = utcnow()
    ids: list[int] = []
    conn = connect()
    try:
        conn.execute("BEGIN IMMEDIATE")
        for root in roots:
            row = conn.execute(
                "SELECT id FROM scan_roots WHERE path = ?", (str(root),)
            ).fetchone()
            if row is not None:
                ids.append(int(row["id"]))
                continue
            cur = conn.execute(
                "INSERT INTO scan_roots(path, label, recursive, enabled, created_at)"
                " VALUES (?, ?, 1, 1, ?)",
                (str(root), root.name or "主库", now),
            )
            ids.append(int(cur.lastrowid))
            log.info("注册视频目录 %s（root_id=%s）", root, cur.lastrowid)
        conn.execute("COMMIT")
    except Exception:
        conn.execute("ROLLBACK")
        raise
    finally:
        conn.close()
    return ids


# 兼容旧调用点
def ensure_default_root() -> int | None:
    ids = ensure_roots()
    return ids[0] if ids else None


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO, format="%(levelname)s %(message)s")
    migrate()
    ensure_roots()
