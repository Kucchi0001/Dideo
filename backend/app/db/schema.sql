-- Personal Video Stream · 全量 schema（等于最新版本）
-- 迁移规则见 app/db/migrate.py：新库直接执行本文件，老库按版本推进。

PRAGMA journal_mode = WAL;
PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS schema_meta (
  key   TEXT PRIMARY KEY,
  value TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS scan_roots (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
  path         TEXT    NOT NULL UNIQUE,
  label        TEXT,
  recursive    INTEGER NOT NULL DEFAULT 1,
  enabled      INTEGER NOT NULL DEFAULT 1,
  created_at   TEXT    NOT NULL,
  last_scan_at TEXT
);

CREATE TABLE IF NOT EXISTS videos (
  id             INTEGER PRIMARY KEY AUTOINCREMENT,
  root_id        INTEGER NOT NULL REFERENCES scan_roots(id) ON DELETE CASCADE,

  rel_path       TEXT    NOT NULL,
  abs_path       TEXT    NOT NULL,
  filename       TEXT    NOT NULL,
  ext            TEXT    NOT NULL,
  title          TEXT    NOT NULL,

  size_bytes     INTEGER NOT NULL,
  mtime_ns       INTEGER NOT NULL,
  inode          INTEGER,

  duration       REAL,
  width          INTEGER,
  height         INTEGER,
  fps            REAL,
  bitrate        INTEGER,
  container      TEXT,
  vcodec         TEXT,
  acodec         TEXT,

  -- 0=unknown 1=yes 2=no_browser 3=transcoded
  playable       INTEGER NOT NULL DEFAULT 0,

  -- pending | probed | ready | failed
  media_state    TEXT    NOT NULL DEFAULT 'pending',
  media_attempts INTEGER NOT NULL DEFAULT 0,

  -- 唯一图片产物：原始比例、永不裁切
  cover_key      TEXT,
  cover_status   TEXT    NOT NULL DEFAULT 'pending',
  cover_error    TEXT,

  status         TEXT    NOT NULL DEFAULT 'ok',
  probe_error    TEXT,

  played_count   INTEGER NOT NULL DEFAULT 0,
  last_played_at TEXT,

  indexed_at     TEXT    NOT NULL,
  updated_at     TEXT    NOT NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_videos_root_rel ON videos(root_id, rel_path);
CREATE INDEX IF NOT EXISTS ix_videos_paging   ON videos(indexed_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS ix_videos_status   ON videos(status, id);
CREATE INDEX IF NOT EXISTS ix_videos_root     ON videos(root_id, status);
CREATE INDEX IF NOT EXISTS ix_videos_cover    ON videos(cover_status) WHERE cover_status <> 'ok';
CREATE INDEX IF NOT EXISTS ix_videos_media    ON videos(media_state)  WHERE media_state IN ('pending','probed');
CREATE INDEX IF NOT EXISTS ix_videos_playable ON videos(playable)     WHERE playable <> 1;
CREATE INDEX IF NOT EXISTS ix_videos_mtime    ON videos(mtime_ns);
CREATE INDEX IF NOT EXISTS ix_videos_size     ON videos(size_bytes DESC);
CREATE INDEX IF NOT EXISTS ix_videos_duration ON videos(duration DESC);
CREATE INDEX IF NOT EXISTS ix_videos_pool     ON videos(id) WHERE status='ok';

CREATE VIRTUAL TABLE IF NOT EXISTS videos_fts USING fts5(
  title,
  filename,
  content       = 'videos',
  content_rowid = 'id',
  tokenize      = 'unicode61 remove_diacritics 2'
);

CREATE TRIGGER IF NOT EXISTS trg_videos_ai AFTER INSERT ON videos BEGIN
  INSERT INTO videos_fts(rowid, title, filename) VALUES (new.id, new.title, new.filename);
END;
CREATE TRIGGER IF NOT EXISTS trg_videos_ad AFTER DELETE ON videos BEGIN
  INSERT INTO videos_fts(videos_fts, rowid, title, filename) VALUES ('delete', old.id, old.title, old.filename);
END;
CREATE TRIGGER IF NOT EXISTS trg_videos_au AFTER UPDATE OF title, filename ON videos BEGIN
  INSERT INTO videos_fts(videos_fts, rowid, title, filename) VALUES ('delete', old.id, old.title, old.filename);
  INSERT INTO videos_fts(rowid, title, filename) VALUES (new.id, new.title, new.filename);
END;

CREATE TABLE IF NOT EXISTS scan_jobs (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  root_id     INTEGER REFERENCES scan_roots(id) ON DELETE SET NULL,
  scope       TEXT    NOT NULL DEFAULT 'all',
  state       TEXT    NOT NULL,
  phase       TEXT,
  total_files INTEGER NOT NULL DEFAULT 0,
  processed   INTEGER NOT NULL DEFAULT 0,
  added       INTEGER NOT NULL DEFAULT 0,
  updated     INTEGER NOT NULL DEFAULT 0,
  missing     INTEGER NOT NULL DEFAULT 0,
  failed      INTEGER NOT NULL DEFAULT 0,
  message     TEXT,
  error       TEXT,
  started_at  TEXT,
  finished_at TEXT
);
CREATE INDEX IF NOT EXISTS ix_scan_jobs_started ON scan_jobs(started_at DESC);

CREATE TABLE IF NOT EXISTS play_events (
  id        INTEGER PRIMARY KEY AUTOINCREMENT,
  video_id  INTEGER NOT NULL REFERENCES videos(id) ON DELETE CASCADE,
  played_at TEXT    NOT NULL,
  position  REAL,
  watched   REAL
);
CREATE INDEX IF NOT EXISTS ix_events_time  ON play_events(played_at DESC);
CREATE INDEX IF NOT EXISTS ix_events_video ON play_events(video_id, played_at DESC);

CREATE TABLE IF NOT EXISTS settings (
  key        TEXT PRIMARY KEY,
  value      TEXT NOT NULL,
  updated_at TEXT NOT NULL
);
