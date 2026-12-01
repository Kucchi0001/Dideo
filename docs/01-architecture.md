# 01 · 架构

## 1. 一句话架构

**一个 uvicorn 进程，托管一份 React 静态产物，读一个 SQLite 文件，调一个 ffmpeg。** 没有第二种可能，任何超出这个形状的设计都是过度工程。

---

## 2. 拓扑

```
                     ┌─────────────────────────────────────────┐
  浏览器             │  容器 pvs (python:3.12-slim + ffmpeg)     │
  ┌──────────┐       │                                         │
  │ React    │──HTTP─┼─→ FastAPI (uvicorn, 1 worker)          │
  │ SPA      │       │    ├─ /api/*        JSON 路由            │
  │          │←──────┼──  ├─ /media/*      Range 文件流         │
  └──────────┘       │    ├─ /covers/*     缩略图               │
       │             │    └─ /*            SPA fallback         │
       │             │                                         │
       │             │   后台：ThreadPoolExecutor(max=2)         │
       │             │    ├─ scanner   (遍历 + 增量比对)         │
       │             │    ├─ prober    (ffprobe 子进程)         │
       │             │    └─ coverer (ffmpeg 子进程)        │
       │             │                                         │
       │             │   存储：                                 │
       │             └── /data/db/pvs.sqlite3  (WAL)            │
       │                 /data/covers/*.webp                   │
       │                 /data/cache/transcodes/*.mp4          │
       │                 /data/logs/pvs.log                    │
       │                 /videos/**  (只读挂载)                 │
       │                                                       │
       │           ┌─ 可选：Caddy / Nginx（用户自备，做 TLS）     │
       └───────────┘
```

**关键约束**

- `uvicorn` **单 worker**。SQLite 写并发 + 后台扫描任务的互斥锁都是进程内的，多 worker 会直接导致状态双写。个人应用没有横向扩展需求。
- 后台任务不用 Celery/Redis，用 `ThreadPoolExecutor(max_workers=2)` + 进程内的 `threading.Lock`。扫描任务全局唯一（同一时刻只允许一个扫描 Job）。
- ffmpeg / ffprobe 一律 `subprocess.run` 带**超时**与**进程数配额**，避免扫描大目录时把机器打满。

---

## 3. 技术选型

| 层 | 选型 | 理由 | 备选与否决原因 |
|---|---|---|---|
| Web 框架 | FastAPI | 文档指定；自带 OpenAPI，前端可生成类型 | Flask 无异步与校验；Django 过重 |
| ASGI | uvicorn | 单进程足够 | gunicorn+uvicorn 多 worker 会破坏锁 |
| 数据库 | SQLite (WAL) | 文档指定；零运维，单文件可备份 | Postgres 需额外容器，违背"一条命令启动" |
| DB 访问 | 原生 `sqlite3` + 薄封装 | 5 张表，SQL 直写最透明；避免 ORM 隐式 N+1 | SQLAlchemy 对这个体量是负资产 |
| 校验 | Pydantic v2 | FastAPI 原生 | — |
| 迁移 | 手写有序 SQL + `schema_meta.version` | 可控、可审计、无框架负担 | Alembic autogenerate 对 SQLite 的 ALTER 支持差 |
| 媒体 | FFmpeg / FFprobe | 文档指定 | PyAV 增加构建复杂度 |
| 前端 | React 19 + TS + Vite | 文档指定 | — |
| 样式 | Tailwind v4（CSS-first 配置）+ CSS 变量 token | Token 单一来源在 `tokens.css`，Tailwind 只做工具类 | 纯 CSS Modules 重复度高；styled-components 运行时开销 |
| 组件基座 | Radix Primitives（无样式） | 无障碍与焦点管理免费获得，视觉 100% 自控 | shadcn 默认长相即"AI 模板感"来源；MUI/AntD 定制成本高于自建 |
| 图标 | Lucide | 文档推荐；线性、1.5px 描边、风格统一 | — |
| 状态 | Zustand（播放器/队列） + TanStack Query（服务端数据） | 两类状态生命周期完全不同，混放必乱 | Redux 样板过多；Context 会导致播放器重渲染 |
| 播放器 | **自研** | 需要在滑动切换、预加载、内存回收上完全控制 | video.js/Plyr 在自定义手势层与多 video 调度上处处掣肘 |
| 路由 | React Router v7（declarative） | 3 个页面 + 详情，无需 data router | — |
| 虚拟滚动 | 自研 IntersectionObserver 分页 | 仓库页网格用 CSS Grid，无需 DOM 虚拟化 | react-virtuoso 对 Grid 支持弱 |
| 测试 | pytest + httpx；前端 vitest + Playwright 冒烟 | M5 阶段补 | — |
| 部署 | Dockerfile（多阶段）+ docker-compose | 前端构建产物打包进镜像，运行时单进程 | 双容器（前端 nginx + 后端）增加一次跨容器配置 |

---

## 4. 进程模型与并发

```
主线程 ── uvicorn event loop ── 处理 HTTP
              │
              ├─ 同步阻塞操作（SQLite 写、路径校验）直接执行（本地盘，微秒级）
              ├─ 文件流（/media）→ FileResponse / 手写流式生成器
              └─ 长任务 → 提交给扫描线程池
                             │
ThreadPoolExecutor(2) ─────────┘
   ├─ 线程 A：当前扫描 Job（全局唯一，Lock 保护）
   └─ 线程 B：缩略图/转码队列（有界 Queue，maxsize=64）
```

**并发红线**

1. SQLite 写必须显式事务，短事务，不跨 await。
2. 扫描与缩略图生成共享一个 `asyncio.Semaphore`/`threading.Semaphore` 限制子进程数（默认 2），防止 4 万文件把 CPU 打满。
3. `/media` 流式响应**不得**持有 DB 连接。
4. 扫描 Job 状态存内存 + 定期落 DB（`scan_jobs` 表），进程重启后标记为 `interrupted`。

---

## 5. 目录结构（最终形态）

```
personal-video-stream/
├─ backend/
│  ├─ app/
│  │  ├─ main.py                    # 装配：中间件 → 路由 → SPA 托管
│  │  ├─ config.py                  # 环境变量 → Settings（pydantic-settings）
│  │  ├─ deps.py                    # db / auth / settings 依赖
│  │  ├─ errors.py                  # 统一错误模型 + 异常处理器
│  │  ├─ db/
│  │  │  ├─ connection.py           # 连接工厂、WAL、PRAGMA、事务上下文
│  │  │  ├─ schema.sql              # 当前全量 DDL（新库直接建最新版）
│  │  │  ├─ migrations/             # 001_init.sql, 002_*.sql ...
│  │  │  └─ migrate.py              # 读 schema_meta.version 顺序推进
│  │  ├─ models/                    # 行 → 领域对象（dataclass）
│  │  ├─ schemas/                   # Pydantic 请求/响应 DTO
│  │  ├─ routers/
│  │  │  ├─ stream.py               # /api/stream/*   随机队列
│  │  │  ├─ videos.py               # /api/videos/*   列表/详情/搜索/删除
│  │  │  ├─ media.py                # /media, /covers/*  Range 与静态
│  │  │  ├─ scan.py                 # /api/scan/*
│  │  │  ├─ history.py              # /api/history/*
│  │  │  ├─ settings.py             # /api/settings
│  │  │  ├─ system.py               # /api/system
│  │  │  └─ auth.py                 # /api/auth/login|logout
│  │  ├─ services/
│  │  │  ├─ paths.py                # ★ 路径白名单校验（唯一入口）
│  │  │  ├─ scanner.py              # 遍历 + 增量 diff
│  │  │  ├─ probe.py                # ffprobe → 元信息 + playable 判定
│  │  │  ├─ covers.py               # ffmpeg 截帧 → WebP（单产物）
│  │  │  ├─ transcode.py            # 按需转码（M6）
│  │  │  ├─ randomizer.py           # 候选池构建 + 三档降级
│  │  │  ├─ media_io.py             # Range 解析 / 206 响应
│  │  │  └─ search.py               # FTS5 查询构造
│  │  ├─ workers/
│  │  │  ├─ job_runner.py           # 扫描 Job 生命周期 + 进度
│  │  │  └─ queues.py               # 封面/转码有界队列
│  │  └─ security/
│  │     ├─ session.py              # itsdangerous 签名 Cookie
│  │     └─ headers.py              # 安全响应头
│  ├─ tests/
│  └─ pyproject.toml
│
├─ frontend/
│  ├─ src/
│  │  ├─ main.tsx
│  │  ├─ app/
│  │  │  ├─ router.tsx
│  │  │  ├─ providers.tsx           # QueryClient / Toast / ErrorBoundary
│  │  │  └─ shell/                  # AppShell, NavRail, TopBar, MobileTabBar
│  │  ├─ pages/
│  │  │  ├─ StreamPage/
│  │  │  │  ├─ StreamPage.tsx       # 只做编排，不做逻辑
│  │  │  │  ├─ Stage/               # VideoStage, StageBackground, StagePlaceholder
│  │  │  │  ├─ GestureLayer.tsx
│  │  │  │  ├─ PlayerChrome.tsx     # 播放/暂停/音量/进度/全屏
│  │  │  │  ├─ InfoPanel.tsx        # 标题、路径、时长、分辨率、转码入口
│  │  │  │  └─ TrailRail.tsx        # 右栏"接下来"队列缩略条
│  │  │  ├─ LibraryPage/
│  │  │  │  ├─ LibraryPage.tsx
│  │  │  │  ├─ Toolbar.tsx          # 搜索/筛选/排序/选择模式
│  │  │  │  ├─ VideoGrid.tsx
│  │  │  │  ├─ VideoCard.tsx
│  │  │  │  └─ SelectionBar.tsx
│  │  │  └─ SettingsPage/
│  │  │     ├─ SettingsPage.tsx
│  │  │     ├─ sections/            # Media, Playback, Data, System
│  │  │     └─ ScanStatusCard.tsx
│  │  ├─ player/                    # ★ 内核，与页面完全解耦、无 JSX
│  │  │  ├─ trail.ts                # 轨迹模型（纯函数 + 类）
│  │  │  ├─ machine.ts              # 播放状态机
│  │  │  ├─ engine.ts               # 引擎：串起 trail + 请求 + 状态机
│  │  │  ├─ pool.ts                 # 2–3 个 <video> 元素调度与回收
│  │  │  ├─ useStreamEngine.ts
│  │  │  ├─ useVideoPool.ts
│  │  │  ├─ useGestures.ts          # touch / wheel / keyboard 归一化
│  │  │  ├─ useAudioUnlock.ts
│  │  │  └─ usePreloader.ts
│  │  ├─ lib/
│  │  │  ├─ api/                    # client.ts, videos.ts, stream.ts, scan.ts...
│  │  │  ├─ query/                  # useVideos, useSettings, useScanStatus
│  │  │  ├─ format.ts               # 时长 / 字节 / 分辨率 / 相对时间
│  │  │  └─ cn.ts
│  │  ├─ ui/                        # ★ 设计系统唯一出口，页面上禁止写裸样式组件
│  │  │  ├─ Button.tsx  IconButton.tsx  Input.tsx  Select.tsx  Switch.tsx
│  │  │  ├─ Panel.tsx   Dialog.tsx      Menu.tsx   Tooltip.tsx
│  │  │  ├─ Toast.tsx   Skeleton.tsx    EmptyState.tsx  ErrorState.tsx
│  │  │  ├─ Badge.tsx   Progress.tsx    Slider.tsx
│  │  │  └─ index.ts
│  │  └─ styles/
│  │     ├─ tokens.css              # ★ Design Token 唯一来源
│  │     ├─ base.css                # reset、滚动条、选中态
│  │     └─ motion.css              # keyframes、reduced-motion
│  ├─ index.html
│  ├─ vite.config.ts
│  ├─ tailwind.config.ts
│  └─ package.json
│
├─ docker/
│  ├─ Dockerfile                    # stage: fe-builder → py-base → runtime
│  └─ entrypoint.sh                 # 建目录、跑迁移、启 uvicorn
├─ docker-compose.yml
├─ .env.example
├─ docs/
└─ data/   videos/                  # gitignore
```

**结构红线**

- `player/` 内**不出现 JSX**。播放器是纯 TS 逻辑，React 只是消费者。这条直接对应文档 9.2「不得全部堆积在单一组件中」与 16.13。
- 页面上**不得**直接写 `<button className="...">`；只能引 `ui/` 组件。
- 颜色/字号/间距**不得**在组件内出现字面量，只能用 `var(--*)` 或对应 Tailwind token。

---

## 6. 部署拓扑

### 挂载点契约

| 容器内路径 | 类型 | 必需 | 说明 |
|---|---|---|---|
| `/videos` | bind，建议 `:ro` | 是 | 视频源。**只读挂载**，从物理上防止代码 bug 删库 |
| `/data/db` | named volume | 是 | `pvs.sqlite3` + WAL 文件 |
| `/data/covers` | named volume | 是 | `cover` 原始比例 WebP，按 key 前两位分片。可重建，5,000 条约需 1 小时 |
| `/data/cache` | named volume | 是 | 转码产物，可清空 |
| `/data/logs` | bind 或 volume | 否 | 运行日志 |
| `/data/config` | named volume | 是 | `secret.key`（Cookie 签名密钥） |

**为什么不把视频目录也做成 volume**：用户需要直接往宿主机目录丢文件，bind mount 是唯一符合"个人视频仓库"心智的方式。

### 环境变量

| 变量 | 默认 | 说明 |
|---|---|---|
| `PVS_VIDEO_ROOTS` | `/videos` | 逗号分隔的多个扫描根，容器内路径 |
| `PVS_APP_PASSWORD` | 空 | 空则首次启动生成随机口令并打印 |
| `PVS_SECRET_KEY_FILE` | `/data/config/secret.key` | 不存在则自动生成 |
| `PVS_MEDIA_WORKERS` | `1` | 并发 ffmpeg 数，**硬上限 2**。NAS / 小 VPS 保持 1 |
| `PVS_SCAN_ON_START` | `true` | 启动后自动扫描一次 |
| `PVS_LOG_LEVEL` | `info` | — |
| `PVS_TZ` | `Asia/Shanghai` | 影响日志时间戳 |
| `PVS_MAX_TRANSCODE_CACHE_MB` | `2048` | 超限时 LRU 清理转码缓存 |

### compose 骨架（M6 落地）

```yaml
services:
  pvs:
    build: .
    ports: ["2400:8000"]
    environment:
      PVS_VIDEO_ROOTS: /videos
      PVS_APP_PASSWORD: ${PVS_APP_PASSWORD:-}
    volumes:
      - /srv/videos:/videos:ro
      - pvs-db:/data/db
      - pvs-covers:/data/covers
      - pvs-cache:/data/cache
      - ./data/config:/data/config
      - ./data/logs:/data/logs
    restart: unless-stopped
volumes:
  pvs-db: {}
  pvs-covers: {}
  pvs-cache: {}
```

更新方式即 `docker compose pull && docker compose up -d`；因所有可写路径都在 volume 上，重建容器不丢数据（对应文档 8.2 与 11.1）。

---

## 7. 关键工程约束（防止后期失控）

1. **路径安全唯一入口**：任何由外部字符串拼出的文件路径，必须过 `services/paths.py::resolve_within_roots()`，返回 `pathlib.Path` realpath 并校验仍在白名单根内。禁止在其它模块用 `os.path.join` 直接拼。
2. **删除分两级**：`DELETE /api/videos/{id}?mode=record`（只删记录）与 `mode=file`（删物理文件，需请求体带 `confirm_name` 精确匹配文件名首 32 字符）。对应文档 7.4。
3. **扫描永不删文件**：scanner 对缺失文件只写 `status='missing'`，绝不 `unlink`。对应文档 7.2 末条。
4. **封面键**：`cover_key = sha1(rel_path|size|mtime_ns)[:16]`，唯一产物（原始比例、长边 720、**永不裁切**）。文件未变则键不变、永不重生成。这是把"首次 1–2.5 小时全量处理"压缩成"只有新增才处理"的唯一机制。
5. **两阶段扫描**：阶段 A（遍历 + 索引，绝不调 ffprobe）必须让列表在分钟内可用；阶段 B（probe + 双图）走优先级队列后台跑。详见 [08-media-pipeline.md](08-media-pipeline.md)。
6. **单视频只有一个 `<video>` 在播放**：由 `pool.ts` 强制，任何时刻仅一个元素的 `paused === false`；切换时对旧元素 `pause(); removeAttribute('src'); load()` 三步回收。
7. **错误必须可呈现**：后端统一 `{code, message, detail}`；前端 `ErrorState` 组件兜底。禁止静默 catch。
