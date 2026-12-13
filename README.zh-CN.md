# Dideo

<p align="center"><img src="frontend/public/brand/logo-full.png" width="280" alt="Dideo" /></p>

<p align="center"><a href="https://github.com/Kucchi0001/Dideo/releases/latest"><img src="https://img.shields.io/github/v/release/Kucchi0001/Dideo?style=flat&labelColor=3D444D&color=007EC6" alt="Release"></a> <a href="https://github.com/Kucchi0001/Dideo/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/Kucchi0001/Dideo/ci.yml?style=flat&labelColor=3D444D&color=44CC11" alt="CI"></a> <a href="https://github.com/Kucchi0001/Dideo/actions/workflows/android.yml"><img src="https://img.shields.io/github/actions/workflow/status/Kucchi0001/Dideo/android.yml?style=flat&labelColor=3D444D&color=44CC11&logo=android&logoColor=white" alt="Android"></a> <a href="LICENSE"><img src="https://img.shields.io/github/license/Kucchi0001/Dideo?style=flat&labelColor=3D444D&color=9F9F9F" alt="License"></a> <a href="https://github.com/Kucchi0001/Dideo/releases"><img src="https://img.shields.io/github/downloads/Kucchi0001/Dideo/total?style=flat&labelColor=3D444D&color=007EC6" alt="Downloads"></a></p>

<p align="center"><sub>Docker · Android 12+ · 单用户自托管 · 190 MB / linux-amd64</sub></p>

<p align="center"><b>简体中文</b> · <a href="README.md">English</a></p>

个人自部署视频仓库 + 沉浸式随机视频流。单用户、单机、单容器。

- 规划与决策：[docs/](docs/README.md) —— 8 份设计文档 + ADR-001 ~ ADR-010
- **当前状态：M1–M6 全部落地，可用。**

```
浏览器 ──► FastAPI（单进程）──► SQLite（WAL）
              │                    └─ /data/db/pvs.sqlite3
              ├─ /media/{id}      视频流（HTTP Range / 206）
              ├─ /covers/{key}    封面 WebP（immutable 缓存）
              └─ /api/*           视频、随机流、扫描、设置、系统
                                   │
                        ffmpeg / ffprobe 子进程（限流 1–2 并发）
```

---

## 客户端

- **Web** —— 直接访问部署好的服务，无需额外安装
- **Android** —— 原生客户端，手机与平板通用，见 [android/README.md](android/README.md)

## 快速开始（Docker）

**用预构建镜像（推荐）**

```bash
cp .env.example .env
# 编辑 .env：VIDEO_DIR 指向你的视频目录；公网部署务必设置 PVS_APP_PASSWORD
docker compose up -d
```

镜像两处都有，内容完全相同：

| 注册表 | 地址 | 说明 |
|---|---|---|
| GHCR | `ghcr.io/kucchi0001/dideo:0.1.4` | 默认，`docker-compose.yml` 用这个 |
| Docker Hub | `kucchi0001/dideo:0.1.4` | 在 Docker Hub 能直接搜到 |

```bash
docker pull ghcr.io/kucchi0001/dideo:0.1.4      # 或
docker pull kucchi0001/dideo:0.1.4
```

`docker-compose.yml` 默认拉 GHCR。想用 Docker Hub 就设环境变量
`DIDEO_IMAGE=kucchi0001/dideo:0.1.4`；从源码构建则跑
`DIDEO_IMAGE=dideo:0.1.4 docker compose build` 再 `up`。

打开 **http://localhost:2400** —— 端口取 24fps（电影帧率），好记又不和 8080/3000 那堆常用端口撞车。
要换：改 `.env` 里的 `PVS_PORT`，然后 `docker compose up -d`。

### 最简 compose（可直接复制）

无需预先导入 tar。面板（1Panel / 群晖 / Portainer）里新建编排时粘这一份：

```yaml
services:
  dideo:
    image: ghcr.io/kucchi0001/dideo:0.1.4
    container_name: dideo
    init: true
    restart: unless-stopped
    ports:
      - "2400:8000"
    environment:
      PVS_VIDEO_ROOTS: /videos
      PVS_APP_PASSWORD: ""
      PVS_MEDIA_WORKERS: "1"
      TZ: Asia/Shanghai
    volumes:
      - /path/to/your/videos:/videos:ro
      - /path/to/dideo-data:/data
```

要改的三处：

| 位置 | 改成 |
|---|---|
| `PVS_APP_PASSWORD` | 你的访问口令。**留空=任何人可访问**，只有内网自用才这样 |
| `/path/to/your/videos` | 宿主机上的视频目录（**保留 `:ro`**，只读挂载防止误删原片） |
| `/path/to/dideo-data` | 宿主机上存数据库与封面的目录 |

`ports` 左边是宿主机端口，右边 `8000` 是容器内部端口，别写反。

### 从源码构建

```bash
git clone https://github.com/Kucchi0001/Dideo.git
cd Dideo
cp .env.example .env
docker compose build
docker compose up -d
```

首次启动会自动扫描：**阶段 A 只建索引（秒级到分钟级），此时列表已可用**；阶段 B 在后台用 ffprobe + ffmpeg 生成元信息与封面，滚动仓库页时可见的卡片会被优先处理。

常用命令：

```bash
docker compose logs -f          # 看日志
docker compose down             # 停止（数据在 pvs-data 卷里，不会丢）
docker compose up -d --build    # 更新重建
```

## 本地开发

```bash
# 后端（终端 1）
cd backend
pip install -r requirements.txt
PVS_VIDEO_ROOTS=../videos PVS_DATA_DIR=../data uvicorn app.main:app --port 8787

# 前端（终端 2）
cd frontend
pnpm install
pnpm dev                        # http://127.0.0.1:5273，已代理 /api /media /covers 到 8787
```

`videos/` 里可以放自己的素材，也可以先跑 `pwsh -File frontend/scripts/make-samples.ps1` 生成 25 个覆盖五种比例的测试视频。

---

## 已经做出来的东西

### 播放页：舞台独占

导航之外的所有空间都给舞台，**没有任何侧栏**。信息只留底部一行：序号、标题、`时长 · 比例 · 大小 · 格式`、进度条、控制条。

九宫格式 16:9、竖屏 9:16、4:3、1:1 都在**同一个固定容器**里以 `object-fit: contain` 完整呈现，留白由当前视频帧的模糊背景填充。切换任何素材，容器尺寸零变化。

### 三槽 `<video>` 池

按 `index % 3` 轮转：前进一条时只有"新的 ahead"那个槽换 `src`，当前槽与 behind 槽保持不动 —— 这是切换不闪黑的唯一办法。元素在生命周期内只创建一次，释放走 `pause → removeAttribute('src') → load()` 三步。

`playExclusive()` 是全项目唯一调用 `video.play()` 的地方，保证任何时刻只有一个槽在播。

### Trail 轨迹模型

`index` 是唯一真相。上滑走到轨迹末端才拉新批次，所以**下滑回到的是你自己随机走过的那一步**，而不是文件系统顺序 —— 这是 TikTok 手感与"不按目录顺序回退"两条约束的公共解。

后端 `/api/stream/next` 带去重窗口与三级降级（`relaxedExclude` → `relaxedRecent` → `allowRepeat`），池子小于 10 条时自动放开。降级状态会以一行小字提示"视频库较小，会较快出现重复"。

### 六档响应式

| 档 | 条件 | 导航 |
|---|---|---|
| T0 | < 640 竖屏 | 底部 Tab |
| T1 | 横屏且高 < 560 | 左上浮层图标 |
| T2 | 640–1023 | 顶部栏 |
| T3 | 1024–1439 | 图标轨（悬浮卡片，实宽 84px） |
| T4 | 1440–1919 | 侧栏（悬浮卡片，实宽 184px） |
| T5 | ≥ 1920 | 侧栏（悬浮卡片，实宽 204px） |

`useLayoutTier` 与 `layout.css` 使用**同一组媒体查询字符串**，CSS 与 JS 不可能对档位产生分歧。13 个断点全部验证 `scrollWidth === innerWidth`（无横向溢出）。

### 两阶段扫描与单一封面产物

- 阶段 A：遍历 + 索引，**绝不调用 ffprobe**，列表在秒级可用
- 阶段 B：优先级队列（可见卡片的 id 由前端 `warmup` 上报）生成元信息与封面
- 封面是**唯一产物**：原始比例、长边 720、WebP、**永不裁切**。切换 `--video-ratio` 相关逻辑为零

仓库卡片是"微型舞台"：3:4 容器里画面 `contain` 完整可见，留白由同一张封面的模糊版铺满。**禁止 `object-fit: cover`**（已在设计系统里列为第 15 条禁令）。

### 安全边界

- 所有由外部字符串拼出的路径过 `services/paths.py::within_roots()`，realpath 后必须仍在白名单根内
- 视频目录在 compose 里以 `:ro` 挂载，从物理上防止任何代码路径误删原片
- 删除物理文件需要精确输入文件名
- 未配置口令时任何人可访问（启动日志会用中文提醒）；配置后全站 Cookie 拦截，登录按 IP 限速
- Range 解析支持 `bytes=-N`（Safari 探测 moov 必需）、多段只取首段、越界返回 416、语法非法回 200

---

## 多个视频目录

容器里的**每个** `PVS_VIDEO_ROOTS` 条目都会被注册成一个独立的扫描根：

```yaml
# docker-compose.yml
volumes:
  - /srv/videos:/videos:ro
  - /mnt/archive:/archive:ro
environment:
  PVS_VIDEO_ROOTS: /videos,/archive
```

每个根在设置页里独立管理：**启用 / 停用 / 单独扫描 / 移除**。「全部扫描」只扫已启用的根。

**三条设计约束**（都是踩过的坑）：

1. **完全相同的路径会被拒绝**（409 `ROOT_OVERLAP`）。父子目录则允许共存 —— 白名单根下面加子目录是最常见的用法，禁止父子会让这个功能完全没有可用路径。同一物理文件落在两个根下时，`scanner` 按 `abs_path` 去重，播放流不会出现重复条目（该子目录会显示 0 条，属正常现象）。
2. **停用 ≠ 删除。** 停用后不再参与扫描，但已索引的记录和封面都保留，重新启用即可恢复。
3. **移除目录会连带删除其下所有索引记录**（需要 `confirm=true`），但**不碰原始视频文件** —— 视频目录始终是 `:ro` 挂载。

添加目录时只能选择已挂载根之下的路径：路径必须落在 `PVS_VIDEO_ROOTS` 的子树内，这是唯一允许写文件的入口 `services/paths.py::within_roots()` 在把关。

## 文件管理

仓库页的每张卡片 hover 时右上角出现移除按钮：

- **第一次点击**进入确认态（按钮变红显示「确认?」，4 秒后自动还原）
- **第二次点击**执行移除，只删数据库记录，原始视频文件不动
- 想连文件一起删，走 `DELETE /api/videos/{id}?mode=file`，需要精确传 `filename` 作为确认

## 设置项怎么生效



设置不是"存起来给人看"的。每个开关都有明确的消费方：

| 设置项 | 谁在读 | 怎么验 |
|---|---|---|
| `media.scanOnStart` | `backend/app/main.py` lifespan | 关掉后重启容器，不再自动扫描 |
| `media.coverLongEdge` | `backend/app/services/covers.py` | `backend/tests/verify_settings.py` 读回 WebP 头的宽度 |
| `media.coverQuality` | 同上 | 同上 |
| `playback.mutedByDefault` | `StreamPage` → `pool.setMuted()` | `frontend/scripts/verify-prefs.mjs` 检查 `<video>.muted` |
| `playback.autoplay` | `StreamPage` 初始化 | 关掉后进入页面不自动开始 |
| `playback.volume` | `StreamPage` → `pool.setVolume()` | — |
| `playback.preloadCount` | `VideoStage` 的 `preload` 属性 | 设 0 时只有当前条有 src |
| `playback.advanceOnEnd` | `StreamPage` 的 `handleEnded` | 关掉后播完停在末帧 |
| `playback.keyboardEnabled` | `StreamPage` 键盘 effect | 关掉后方向键无效 |
| `playback.wheelEnabled` | `StreamPage` 滚轮 effect | 关掉后滚轮无效 |
| `library.defaultSort` | `LibraryPage` 初始排序 | 改后刷新仓库页，顺序变 |
| `library.cardRatio` | `LibraryPage` 网格类名 + 卡片 `aspect-ratio` | 设 original 后变瀑布流 |
| `library.showFilename` | `VideoCard` | 关掉后卡片副行消失 |

两条通路：

- **前端**：`lib/prefsStore.ts`（zustand）。App 启动时 `load()` 一次，三个页面共用同一份，改完立即反映到所有页面
- **后端**：`services/prefs.py`。带 3 秒 TTL 缓存，`PUT /api/settings` 后 `invalidate()` 立刻失效，后台 worker 下一条就按新值跑

写入有白名单：只有 `DEFAULTS` 里声明过的键能被改，`media.roots` 这类只读项会被丢弃。

### 还没被消费的项

这几项在 `DEFAULTS` 里存在，但功能本身还没实现，所以设置页**没有暴露**（不给出无效开关）：

- `playback.loop`（单条循环）
- `playback.doubleTapSeekSeconds`（双击左右跳转）
- `history.enabled` / `history.keep`（历史上报目前始终开启）
- `transcode.*`（按需转码整体未做）

## 验证记录



| 项目 | 结果 |
|---|---|
| 28 个真实测试视频扫描 | 28/28 索引，全部 probe + 封面完成 |
| `playable` 判定 | avi → `no_browser`，mkv → `no_browser`，hevc/mov → `no_browser`，h264/mp4 → `yes` |
| Range 语义 | 206 / `bytes=-65536` / 416 / 200 四种全部正确 |
| 路径穿越 | `/covers/../../etc/passwd` → 404，非法 key → 400 |
| 三槽播放 | `readyState=4`、`currentTime` 递增、单一槽激活 |
| 13 个断点 | 全部 `tier` 正确、零横向溢出 |
| 设置生效（后端） | `verify_settings.py` 4/4：写读一致、roots 不可改写、未知键丢弃、coverLongEdge 真的改变 WebP 宽度 |
| 设置生效（前端） | `verify-prefs.mjs` 8/8：showFilename / cardRatio / mutedByDefault 三个开关的双向切换都被 DOM 与 `<video>` 证实 |
| 交互可点（前端） | `verify-interactions.mjs` 9/9：锚点导航滚动+高亮跟随、卡片跳转带 `?v=`、播放/暂停与「下一条」都改变实际状态 |
| 多目录（后端） | `verify_roots.py` 12/12：多根注册、独立计数、停用持久化、重叠拒绝、白名单、confirm 保护 |
| 多目录 + 移除（前端） | `verify-roots-ui.mjs` 10/10：目录列表、停用按钮生效、重叠错误可见、卡片二次确认后记录消失 |
| 添加目录可用性 | `verify-add-root.mjs` 10/10：有挂载时可输入并成功添加子目录；无挂载时输入框仍可编辑、提交返回明确原因 |
| 单击播放/暂停 | `verify-interactions.mjs` 覆盖：点击舞台暂停、再点恢复 |
| 前端生产构建 | 390 KB / gzip 124 KB |
| Docker 镜像 | **659 MB**（LGPL 版 FFmpeg）；容器内 28/28 扫描 + 封面完成，Range 206、封面 200、SPA 深链接 200 |

回归脚本：

```bash
node frontend/scripts/shoot.mjs               # 13 断点截图 + 尺寸断言
node frontend/scripts/diag-video.mjs          # 打印 <video> 的 readyState / error.code
node frontend/scripts/verify-prefs.mjs        # 设置项是否真的影响行为（8 项）
node frontend/scripts/verify-interactions.mjs # 可见控件点下去是否真有反应（9 项）
node frontend/scripts/verify-roots-ui.mjs      # 多目录与文件移除（10 项）
python backend/tests/verify_roots.py          # 多目录后端行为（12 项）
python backend/tests/verify_settings.py       # 后端设置持久化与白名单（4 项）
```

---

## 目录

```
personal-video-stream/
├─ docs/             设计文档与 ADR
├─ frontend/         React 19 + TS + Vite + Tailwind v4
│  ├─ src/styles/    tokens / base / layout / components / overlay
│  ├─ src/lib/       api, useLayoutTier, format, backdropStore
│  ├─ src/ui/        设计系统组件
│  └─ scripts/       shoot.mjs（断点回归）、diag-video.mjs、make-samples.ps1
├─ backend/
│  └─ app/
│     ├─ db/         schema.sql, connection, migrate
│     ├─ routers/    auth, videos, stream, media, scan, api_settings, system
│     ├─ services/   paths, scanner, probe, covers, randomizer, media_io, runtime
│     └─ workers/    media_queue（优先级队列）
├─ Dockerfile        多阶段，amd64 + arm64
├─ docker-compose.yml
└─ .env.example
```

## 还没做

- 按需转码（`playable === 'no_browser'` 现在只标记，不转换）
- 手动上传
- 视频标题编辑的 UI 入口（API 已有 `PATCH /api/videos/{id}`）
- 历史回看页面（`GET /api/history` 已有）
- Android 端的后台播放与通知栏控制

## 许可证

本项目以 **MIT** 发布，见 [LICENSE](LICENSE)。

随镜像分发的第三方组件及其许可证见 [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md)（容器内 `/app/THIRD-PARTY-NOTICES.md`）。

需要特别说明的是 **FFmpeg**：镜像使用其 **LGPL v3** 构建（无 `--enable-gpl`），
只用于抽封面与读元信息。FFmpeg 以独立可执行文件形式分发、通过子进程调用，
不与本项目代码链接，用户可自行替换为任意自编译版本。