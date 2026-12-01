from __future__ import annotations

import sqlite3
from collections.abc import Iterator
from contextlib import contextmanager
from pathlib import Path

from app.config import get_settings

PRAGMAS = (
    "PRAGMA journal_mode = WAL",
    "PRAGMA synchronous = NORMAL",
    "PRAGMA foreign_keys = ON",
    "PRAGMA busy_timeout = 5000",
    "PRAGMA temp_store = MEMORY",
    "PRAGMA cache_size = -16000",
)


def connect(path: Path | None = None) -> sqlite3.Connection:
    settings = get_settings()
    settings.ensure_dirs()
    target = path or settings.db_path
    # check_same_thread=False：FastAPI 会把同步依赖与同步端点分派到线程池里
    # 不同的工作线程。每个请求持有独立连接、事务短、WAL 保证并发，因此跨线程
    # 使用同一连接在本项目里是安全的；连接本身从不跨请求共享。
    conn = sqlite3.connect(target, timeout=5.0, isolation_level=None, check_same_thread=False)
    conn.row_factory = sqlite3.Row
    for pragma in PRAGMAS:
        conn.execute(pragma)
    return conn


@contextmanager
def readonly() -> Iterator[sqlite3.Connection]:
    """只读查询：不写库，不持有写锁。"""
    conn = connect()
    conn.execute("PRAGMA query_only = ON")
    try:
        yield conn
    finally:
        conn.close()


@contextmanager
def write_tx() -> Iterator[sqlite3.Connection]:
    """写事务：BEGIN IMMEDIATE，拿到写锁再做读，避免 WAL 下的升级冲突。"""
    conn = connect()
    try:
        conn.execute("BEGIN IMMEDIATE")
        yield conn
        conn.execute("COMMIT")
    except Exception:
        conn.execute("ROLLBACK")
        raise
    finally:
        conn.close()


def get_db() -> Iterator[sqlite3.Connection]:
    """FastAPI 依赖：每个请求一个连接。"""
    conn = connect()
    try:
        yield conn
    finally:
        conn.close()
