# 02 · 数据模型

## 1. 连接与 PRAGMA

每次开连接（`db/connection.py`）：

```sql
PRAGMA journal_mode = WAL;        -- 读写并发，扫描时不阻塞页面
PRAGMA synchronous = NORMAL;      -- 断电最多丢最后一个事务，个人库可接受
PRAGMA foreign_keys = ON;
PRAGMA busy_timeout = 5000;       -- 而非立刻 SQLITE_BUSY
PRAGMA temp_store = MEMORY;
PRAGMA cache_size = -16000;       -- 16MB
```

**写事务规则**：一律 `BEGIN IMMEDIATE`（拿到写锁再做读，避免 WAL 下的升级死锁）；单事务不超过 500 行；不跨 `await`。

---

## 2. 全量 DDL（`db/schema.sql`，等于最新版本）

```sql
-- ───────────────────────── 元信息 ─────────────────────────
CREATE TABLE IF NOT EXISTS schema_meta (
  key   TEXT PRIMARY KEY,
  value TEXT NOT NULL
);
-- 约定：key='version'，value 为整数串

-- ───────────────────────── 扫描根 ─────────────────────────
CREATE TABLE IF NOT EXISTS scan_roots (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  path        TEXT    NOT NULL UNIQUE,     -- 容器内绝对路径，realpath 规范化后写入
  label       TEXT,                        -- 展示名，空则取 basename
  recursive   INTEGER NOT NULL DEFAULT 1,
  enabled     INTEGER NOT NULL DEFAULT 1,
  created_at  TEXT    NOT NULL,
  last_scan_at TEXT
);

-- ───────────────────────── 视频索引 ─────────────────────────
CREATE TABLE IF NOT EXISTS videos (
  id             INTEGER PRIMARY KEY AUTOINCREMENT,
  root_id        INTEGER NOT NULL REFERENCES scan_roots(id) ON DELETE CASCADE,

  rel_path       TEXT    NOT NULL,        -- 相对 root 的路径，统一 '/'
  abs_path       TEXT    NOT NULL,        -- realpath 绝对路径
  filename       TEXT    NOT NULL,        -- 含扩展名
  ext            TEXT    NOT NULL,        -- 小写，不含点
  title          TEXT    NOT NULL,        -- 默认去扩展名的文件名，可被用户改

  size_bytes     INTEGER NOT NULL,
  mtime_ns       INTEGER NOT NULL,        -- 纳秒，增量扫描的判定依据
  inode          INTEGER,                 -- 可选，硬链接识别

  duration       REAL,                    -- 秒
  width          INTEGER,
  height         INTEGER,
  fps            REAL,
  bitrate        INTEGER,
  container      TEXT,                    -- ffprobe format_name，如 'mov,mp4,m4a'
  vcodec         TEXT,                    -- 'h264' / 'hevc' / 'av1'
  acodec         TEXT,                    -- 'aac' / 'opus' / null

  -- 浏览器可播放性判定（probe 阶段写入）
  -- 0=unknown 1=yes 2=no_browser 3=transcoded
  playable       INTEGER NOT NULL DEFAULT 0,

  -- 媒体处理状态机（两阶段扫描，见 08 §2）
  -- pending = 仅有文件索引 | probed = 元信息齐 | ready = 图也齐 | failed = 解析失败
  media_state    TEXT    NOT NULL DEFAULT 'pending',
  media_attempts INTEGER NOT NULL DEFAULT 0,   -- 硬上限 2，防单个坏文件卡住队列

  -- 唯一图片产物（v4）：原始比例、长边 720、永不裁切，服务卡片/海报/背景全部场景
  cover_key      TEXT,                    -- sha1(rel_path|size|mtime_ns)[:16]
  cover_status   TEXT    NOT NULL DEFAULT 'pending',
                 -- pending | ok | failed | skipped
  cover_error    TEXT,

  status         TEXT    NOT NULL DEFAULT 'ok',
                 -- ok | missing | error   （扫描只改状态，绝不删文件）
  probe_error    TEXT,

  played_count   INTEGER NOT NULL DEFAULT 0,
  last_played_at TEXT,

  indexed_at     TEXT    NOT NULL,        -- ISO8601 UTC
  updated_at     TEXT    NOT NULL
);

-- 唯一性：同一 root 内相对路径唯一（不做全局 abs_path 唯一，以支持软链接多根）
CREATE UNIQUE INDEX IF NOT EXISTS ux_videos_root_rel ON videos(root_id, rel_path);
-- 列表默认按 indexed_at DESC, id DESC 分页 → 复合索引承载游标
CREATE INDEX IF NOT EXISTS ix_videos_paging   ON videos(indexed_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS ix_videos_status   ON videos(status, id);
CREATE INDEX IF NOT EXISTS ix_videos_root     ON videos(root_id, status);
CREATE INDEX IF NOT EXISTS ix_videos_cover    ON videos(cover_status) WHERE cover_status <> 'ok';
-- 媒体处理待办队列的恢复依据（进程重启后重入队），部分索引体积极小
CREATE INDEX IF NOT EXISTS ix_videos_media    ON videos(media_state)
  WHERE media_state IN ('pending','probed');
CREATE INDEX IF NOT EXISTS ix_videos_playable ON videos(playable)     WHERE playable <> 1;
CREATE INDEX IF NOT EXISTS ix_videos_mtime    ON videos(mtime_ns);
CREATE INDEX IF NOT EXISTS ix_videos_size     ON videos(size_bytes DESC);
CREATE INDEX IF NOT EXISTS ix_videos_duration ON videos(duration DESC);
-- 随机池专用：只覆盖"可播且正常"的 id，让池查询走覆盖索引
CREATE INDEX IF NOT EXISTS ix_videos_pool     ON videos(id) WHERE status='ok';

-- ───────────────────────── 全文搜索 ─────────────────────────
CREATE VIRTUAL TABLE IF NOT EXISTS videos_fts USING fts5(
  title,
  filename,
  content      = 'videos',
  content_rowid = 'id',
  tokenize     = 'unicode61 remove_diacritics 2'
);
-- unicode61 对中文按字切分，天然支持"旅行"命中"旅行随拍"，无需分词插件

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

-- ───────────────────────── 扫描任务 ─────────────────────────
CREATE TABLE IF NOT EXISTS scan_jobs (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  root_id     INTEGER REFERENCES scan_roots(id) ON DELETE SET NULL,
  scope       TEXT    NOT NULL DEFAULT 'all',   -- all | root
  state       TEXT    NOT NULL,                 -- queued|running|done|failed|cancelled|interrupted
  phase       TEXT,                             -- walking|comparing|probing|covering|finalizing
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

-- ───────────────────────── 播放事件 ─────────────────────────
-- 双重用途：近 N 条用于随机去重窗口；按 video 聚合用于历史回看
CREATE TABLE IF NOT EXISTS play_events (
  id        INTEGER PRIMARY KEY AUTOINCREMENT,
  video_id  INTEGER NOT NULL REFERENCES videos(id) ON DELETE CASCADE,
  played_at TEXT    NOT NULL,
  position  REAL,        -- 秒，播放到哪
  watched   REAL         -- 秒，实际观看时长（>=3s 才入库）
);
CREATE INDEX IF NOT EXISTS ix_events_time  ON play_events(played_at DESC);
CREATE INDEX IF NOT EXISTS ix_events_video ON play_events(video_id, played_at DESC);

-- ───────────────────────── 设置 ─────────────────────────
CREATE TABLE IF NOT EXISTS settings (
  key        TEXT PRIMARY KEY,
  value      TEXT NOT NULL,        -- JSON 编码
  updated_at TEXT NOT NULL
);

-- ───────────────────────── 转码任务（M6 启用）─────────────────────────
CREATE TABLE IF NOT EXISTS transcode_jobs (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  video_id    INTEGER NOT NULL REFERENCES videos(id) ON DELETE CASCADE,
  state       TEXT    NOT NULL,    -- queued|running|done|failed
  progress    REAL    NOT NULL DEFAULT 0,   -- 0..1
  out_rel     TEXT,                -- 相对 /data/cache/transcodes
  out_bytes   INTEGER,
  error       TEXT,
  started_at  TEXT,
  finished_at TEXT
);
CREATE UNIQUE INDEX IF NOT EXISTS ux_transcode_video ON transcode_jobs(video_id)
  WHERE state IN ('queued','running');
```

---

## 3. 索引设计说明

| 索引 | 服务的查询 | 为什么必须 |
|---|---|---|
| `ux_videos_root_rel` | 扫描时 upsert 定位、去重 | 无它则每次扫描都 `SELECT` 全表比对 |
| `ix_videos_paging` | 仓库页游标分页 | `OFFSET` 在万级数据上线性退化，游标必须走复合索引 |
| `ix_videos_pool` | 随机池 `SELECT id FROM videos WHERE status='ok'` | 部分索引，只覆盖正常行，池子大时比全表扫快一个量级 |
| `ix_videos_cover` | 「待生成缩略图」队列 | 部分索引，绝大多数行已 ok，索引体积极小 |
| `ix_videos_media` | 进程重启后重建媒体处理队列 | 部分索引，只覆盖待处理行；无它则每次启动全表扫 |
| `ix_videos_playable` | 前端筛选「仅可播放」 | 同上 |
| `ix_events_time` | 取最近 N 条做去重窗口 | 每次拉队列都查，必须走索引 |
| `ix_events_video` | 历史页按视频聚合最新一条 | `GROUP BY video_id HAVING max(played_at)` |

**刻意不建的索引**：`title` 普通索引（由 FTS5 承担模糊搜索，前缀搜索用 FTS 前缀语法）、`abs_path`（仅调试用）。

---

## 4. 搜索策略

三级降级，全部走同一条 SQL 构造器（`services/search.py`）：

```
q 为空            → 不加条件
q 长度 >= 1 且含 CJK → FTS5 MATCH '"旅行"*' + 额外 LIKE 回退（子串命中，FTS 对中文单字切分有时漏配）
q 纯 ASCII        → FTS5 MATCH 'q*'（前缀）
FTS 报语法错       → 静默降级为 LIKE '%q%'（用户输入含特殊符号时兜底）
```

分页始终叠加 `ix_videos_paging` 的游标条件，保证搜索页也能无限滚动。

---

## 5. 迁移机制

```
db/migrations/001_init.sql
db/migrations/002_add_inode.sql
...
```

`db/migrate.py` 逻辑：

1. `schema_meta` 不存在 → 新库：整份执行 `schema.sql`，写 `version = LATEST`。
2. 存在 → 读 `version`；若 `< LATEST`，按序号依次执行缺失脚本，**每个脚本一个事务**，成功后更新 version。
3. 若 `version > LATEST`（用户降级镜像）→ 拒绝启动并打印明确错误，绝不尝试自动回退。

**规则**

- 已发布的迁移脚本永不修改，只能追加新文件。
- SQLite 的 `ALTER TABLE` 支持有限：加列可以，删/改列一律「建新表 → 拷数据 → 改名 → 重建索引」。
- 每次启动先执行迁移，再起 uvicorn（`entrypoint.sh` 里 `python -m app.db.migrate`）。
- 迁移前自动 `VACUUM INTO '/data/db/backup-<version>-<ts>.sqlite3'` 保留上一版快照（保留最近 3 份）。

---

## 6. 数据生命周期（两阶段）

**阶段 A · 索引（同步，10,000 条约 30 s–10 min）** —— 不调用 ffprobe。

```
 磁盘文件 ──→ scanner 遍历 ──→ Map(rel_path → (size, mtime_ns))
                                    │
                     与 DB 现有行 diff（按 rel_path 建内存 map）
      ┌────────────┼────────────────┬─────────────────┐
      ↓            ↓                ↓                 ↓
   新文件      尺寸/时间变化      磁盘消失          完全一致
      ↓            ↓                ↓                 ↓
  INSERT 行    UPDATE 元信息     status='missing'   跳过（不写库）
  media_state   cover_key
   ='pending'    重算，media_state 重置为 'pending'
                  ↓
        ★ 此时列表已可翻页、视频已可播放 ★

**阶段 B · 媒体处理（异步，优先级队列，见 08 §5）**

  ffprobe(+rotation 归一化) → 元信息 + playable → media_state='probed'
        ↓
  ffmpeg 截帧 → cover（原始比例，长边 720，永不裁切）→ media_state='ready''
        ↓
  失败 ≥2 次 → media_state='failed'，永不自动重试
```

**状态机**

```
pending ──probe成功──→ probed ──图完成──→ ready
   │                     │
   └──── 任一环节失败 ◄──┘──→ failed（attempts>=2，仅手动可复活）
```

**永不做的事**

- 阶段 A 不调用 `ffprobe`（这是首次 3 小时空白的唯一成因）。
- 不因 `status='missing'` 而删除行。恢复规则：同 `rel_path` 再次出现且 `size+mtime` 一致 → `status='ok'`，`media_state` 保持不变（图还在）。
- 不在扫描中 `unlink` 任何文件。
- 不对 `failed` 行无限重试：`media_attempts >= 2` 即停止，仅设置页的「重试」按钮可清零。

**删除语义（两级）**

| 模式 | 行为 | 可恢复性 |
|---|---|---|
| `record` | 删 `videos` 行（FTS 与 events 级联删除），**文件保留** | 重新扫描即回来 |
| `file` | 删行 + `os.unlink(abs_path)` + 删缩略图 + 删转码产物 | 不可恢复，需 `confirm_name` 二次校验 |

**历史记录生命周期**

- 前端播放满 **3 秒** 或 **视频时长 20%**（取小）→ `POST /api/history`。
- `play_events` 保留最近 **5000** 条；超出时按 `played_at` 删最旧（每次写入后概率性触发，1/50）。
- `GET /api/history` 按 `video_id` 聚合取最新一条，倒序返回，游标分页。
