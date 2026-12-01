# 03 · API 契约

## 1. 通用约定

| 项 | 约定 |
|---|---|
| 基址 | `/api`（媒体走 `/media`、`/covers`，不进 `/api`） |
| 编码 | 请求/响应一律 `application/json; charset=utf-8`，除 `/media`、`/covers` |
| 时间 | ISO 8601，UTC，带 `Z`。前端负责本地化 |
| 命名 | JSON 字段 `camelCase`（DB 用 `snake_case`，在 `schemas/` 转换） |
| 分页 | 游标式：`?cursor=<opaque>&limit=N`，响应含 `nextCursor: string \| null`。**不用 offset** |
| 上限 | `limit` 默认 40，最大 200 |
| 幂等 | 全部 `GET` 幂等；`POST /api/scan` 在已有 running Job 时返回该 Job 而非报错 |
| 版本 | `/api/system` 返回 `apiVersion`，破坏性变更时升主版本 |

### 错误响应（统一）

```json
{
  "error": {
    "code": "VIDEO_NOT_FOUND",
    "message": "视频不存在或已被移除",
    "detail": null,
    "requestId": "01J8Z..."
  }
}
```

| HTTP | code 示例 | 触发场景 |
|---|---|---|
| 400 | `INVALID_CURSOR` / `INVALID_PATH` | 游标损坏、路径不在白名单根内 |
| 401 | `AUTH_REQUIRED` | 未登录且已配置口令 |
| 403 | `CONFIRM_REQUIRED` / `PATH_FORBIDDEN` | 删物理文件缺 `confirmName`；路径越界 |
| 404 | `VIDEO_NOT_FOUND` / `COVER_NOT_FOUND` | — |
| 409 | `SCAN_RUNNING` / `TRANSCODE_RUNNING` | 状态冲突 |
| 413 | `FILE_TOO_LARGE` | 上传超限（M6 可选功能） |
| 422 | `VALIDATION_ERROR` | Pydantic 校验失败，`detail` 带字段级信息 |
| 429 | `RATE_LIMITED` | 登录尝试超限 |
| 500 | `INTERNAL` | 兜底，`requestId` 用于对日志 |
| 503 | `MEDIA_UNAVAILABLE` | 文件 missing / 转码未完成 |

---

## 2. 核心数据契约

```ts
// docs 类型，前端 lib/api/types.ts 的权威来源

type PlayableState = 'yes' | 'no_browser' | 'transcoded' | 'unknown'
type VideoStatus   = 'ok' | 'missing' | 'error'
type MediaState    = 'pending' | 'probed' | 'ready' | 'failed'

interface Video {
  id: number
  title: string
  filename: string
  relPath: string
  rootId: number
  ext: string
  sizeBytes: number
  duration: number | null        // 秒
  width: number | null
  height: number | null
  aspectRatio: number | null     // width/height，已按 rotation 元数据归一化
  fps: number | null
  container: string | null
  vcodec: string | null
  acodec: string | null
  playable: PlayableState
  status: VideoStatus
  mediaState: MediaState         // 两阶段扫描进度，见 08 §2
  coverUrl: string | null        // '/covers/<key>.webp'  原始比例长边 720，全部场景共用
  coverUrl: string | null       // '/covers/<key>.webp' 原始比例长边 720，卡片/海报/背景共用
  streamUrl: string              // '/media/<id>'
  mtime: string
  indexedAt: string
  playedCount: number
  lastPlayedAt: string | null
}

interface ScanStatus {
  running: boolean
  jobId: number | null
  phase: 'walking' | 'comparing' | 'probing' | 'covering' | 'finalizing' | null
  totalFiles: number
  processed: number
  added: number
  updated: number
  missing: number
  failed: number
  message: string | null
  startedAt: string | null
}
```

**为什么 `aspectRatio` 由后端算**：它服务于三处——仓库页「原始比例」视图的卡片比例、信息栏的 `3840 × 2160 · 16:9` 标注、全屏时的 letterbox 判断。前端不该在渲染路径上做除法并处理 `null` 分支。

**但它不参与舞台容器尺寸计算**。容器与视频比例无关（[06 §2](06-layout.md)），这是 v3 的硬约束——把 `aspectRatio` 塞进容器公式是本项目已被否决两次的做法。

---

## 3. 认证

个人应用，无用户表。仅一个共享口令 → 签名 Cookie。

### `POST /api/auth/login`

```jsonc
// req
{ "password": "..." }
// 200
{ "ok": true, "expiresAt": "2026-12-30T00:00:00Z" }
// Set-Cookie: pvs_session=<signed>; HttpOnly; SameSite=Lax; Path=/; Max-Age=2592000
```

- 签名用 `itsdangerous.URLSafeTimedSerializer`，密钥存 `/data/config/secret.key`（首次自动生成 32 字节）。
- 有效期 30 天，滑动续期（剩余 < 7 天时重发 Cookie）。
- 失败按来源 IP 限速：5 次/5 分钟 → 429 并 `Retry-After`。

### `POST /api/auth/logout` → 清除 Cookie

### `GET /api/auth/state`

```json
{ "required": true, "authed": true }
```

前端启动先调这个。`required=false`（未配置口令）时直接进入应用，但 UI 顶部常驻一条提示条。

### 中间件规则

- 放行：`/api/auth/*`、`/covers/*`、静态资源、`/health`
- 保护：`/api/**`、`/media/**`（媒体也要保护，否则知道 id 就能看）
- 未登录访问 `/` → 返回 200 + 登录页（SPA 内部路由处理），不 302

---

## 4. 随机视频流

### `GET /api/stream/next`

按 Trail 模型（见 04）向前取一批。

| 参数 | 类型 | 说明 |
|---|---|---|
| `limit` | int, 1–30，默认 8 | 本批返回条数 |
| `exclude` | string | 逗号分隔 id，通常传当前 Trail 尾部的 12 个 id |
| `rootId` | int? | 限定某个扫描根（可选筛选） |

```jsonc
// 200
{
  "items": [ /* Video[] */ ],
  "pool": {
    "total": 4213,        // 可播且正常的视频总数
    "eligible": 3108,     // 应用去重窗口后的候选数
    "window": 210,        // 本次使用的去重窗口大小
    "degraded": "none"    // none | relaxedExclude | relaxedRecent | allowRepeat
  }
}
```

`degraded` 字段是运维可见性的关键：前端在「视频很少」时可据此提示「视频库较小，将出现重复」，而不是让用户以为是 bug。

**永不返回空 `items` 且 `total > 0`**。降级链保证有货；`total === 0` 时才返回空数组（前端进空状态页）。

### 去重窗口算法（服务端）

```
total = COUNT(*) WHERE status='ok' AND playable IN (1,3)

window = clamp(ceil(total * 0.35), 20, 500)          if total > 50
window = ceil(total * 0.5)                            if 10 <= total <= 50
window = 0                                            if total < 10

recent = SELECT video_id FROM play_events ORDER BY played_at DESC LIMIT window
pool   = SELECT * FROM videos
         WHERE status='ok' AND playable IN (1,3)
           AND id NOT IN recent
           AND id NOT IN :exclude
ORDER BY RANDOM() LIMIT :limit

if len(pool) < limit:
    # 降级 1：放弃 exclude，仍尊重 recent
    degraded = 'relaxedExclude'
    # 降级 2：recent 只取前一半
    degraded = 'relaxedRecent'
    # 降级 3：完全放弃去重（仅 total < 10 或 exclude 覆盖过大时）
    degraded = 'allowRepeat'
```

`ORDER BY RANDOM()` 只在候选池上执行，且池子已被 `NOT IN` 收缩——这就是文档 6.1「不使用低效的全量随机查询作为唯一方案」的落实方式。

---

## 5. 视频管理

### `GET /api/videos`

| 参数 | 说明 |
|---|---|
| `cursor` | 不透明游标（base64 of `indexedAt|id`） |
| `limit` | 默认 40 |
| `q` | 搜索词，走 FTS5 |
| `sort` | `indexedAt`(默认) \| `title` \| `size` \| `duration` \| `mtime` \| `played` |
| `order` | `desc`(默认) \| `asc` |
| `status` | `ok` \| `missing` \| `error` \| `all`(默认 `ok`) |
| `playable` | `true` 仅可播 |
| `rootId` | 限定扫描根 |

```jsonc
// 200
{
  "items": [ /* Video[] */ ],
  "nextCursor": "eyJ0IjoiMjAyNi0xMS0zMFQxMDozMDowMFoiLCJpIjo0MjF9",
  "total": 4213
}
```

`total` 为同条件下总数（走覆盖索引 count，可接受）；仅在 `cursor` 为空时计算，翻页请求返回 `null` 省一次扫描。

### `GET /api/videos/{id}` → `Video`

### `PATCH /api/videos/{id}`

```jsonc
{ "title": "新的标题" }   // 1–200 字符，trim 后非空
```

### `DELETE /api/videos/{id}`

| 参数 | 说明 |
|---|---|
| `mode` | `record`（默认） \| `file` |

```jsonc
// mode=file 时请求体必须带确认
{ "confirmName": "VID_20260112_143022.mp4" }   // 必须精确等于 filename
```

```jsonc
// 200
{ "deleted": 1, "mode": "file", "fileRemoved": true }
// 403 缺确认
{ "error": { "code": "CONFIRM_REQUIRED", "message": "删除物理文件需精确确认文件名" } }
```

### `POST /api/videos/batch-delete`

```jsonc
{ "ids": [12, 45, 78], "mode": "record", "confirmName": null }
// 200
{ "deleted": 3, "skipped": [], "mode": "record" }
```

`mode=file` 时逐条校验 `confirmName` 与该条 filename 匹配，不匹配的进 `skipped`，其余照删。

### `POST /api/videos/{id}/cover`

强制重生成缩略图与海报（`cover_status` / `cover_status` 重置为 `pending`、`media_attempts` 清零，以优先级 0 入队）。用于「之前失败想再试一次」。

### `POST /api/covers/warmup`

把用户**当前视口内可见**的视频提到媒体处理队列的最前面（见 08 §5）。这是"缩略图还在后台生成时，滚动到哪就几秒内出图"的实现手段。

```jsonc
// req —— 前端 debounce 500ms 后上报，单次最多 40 个
{ "ids": [421, 398, 377, 356] }
// 200
{ "accepted": 4, "alreadyReady": 1, "ignored": 0 }
```

- 幂等：已 `ready` 的 id 直接计入 `alreadyReady`，零成本返回。
- 只提升尚未处理的；不改变已 `failed` 的状态（避免坏文件被反复触发）。
- 不存在的 id 计入 `ignored`，不报错。

---

## 6. 媒体传输

### `GET /media/{id}`

视频文件流。**核心要求：HTML5 `<video>` 可直接播放、seek、拖动。**

响应头（200 与 206 均需）：

```
Accept-Ranges: bytes
Content-Type: video/mp4            # 按 container 映射，未知用 application/octet-stream
Cache-Control: private, max-age=0, must-revalidate
ETag: "<size>-<mtime_ns>"
Last-Modified: <mtime, HTTP-date>
X-Content-Type-Options: nosniff
```

206 响应额外：

```
Content-Range: bytes 0-1048575/104857600
Content-Length: 1048576
```

**Range 解析规则（`services/media_io.py`）**

| 情况 | 行为 |
|---|---|
| 无 `Range` | 200，`Content-Length = size` |
| `bytes=0-` | 206，全量 |
| `bytes=100-` | 206，`100..size-1` |
| `bytes=0-99` | 206，`0..99` |
| `bytes=-65536` | 206，最后 64KB（**必须支持**，Safari 用它探测 moov） |
| 多段 `bytes=0-99,200-299` | 只满足第一段（浏览器不会真用多段） |
| `start >= size` | 416 + `Content-Range: bytes */<size>` |
| 语法非法 | 忽略 Range，回 200（宽容策略，比 416 更不容易让播放器卡死） |

**实现方式**：手写 `StreamingResponse`，`chunk = 256KB`，`await asyncio.to_thread(f.read, chunk)`，退出前 `f.close()`。不用 `FileResponse`——Starlette 各版本对 Range 的支持不一致，自己写 40 行更可控。

**前置校验**：`videos.status != 'ok'` → 503 `MEDIA_UNAVAILABLE`；`playable = no_browser` 且无转码产物 → 仍返回文件（让播放器自己失败），但前端会先看 `playable` 拒绝播放并展示转码入口。若存在转码产物，`/media/{id}` 自动改指向转码文件。

### `GET /covers/{key}.webp`

3:4 居中裁剪版缩略图（480×640），仓库网格用。

- `Cache-Control: public, max-age=31536000, immutable`（key 含内容哈希，永不失效）
- 不存在 → 404，前端显示占位图（不重试，避免 5000 个 404 风暴）
- 路径校验：`key` 必须匹配 `^[0-9a-f]{16}$`，否则 400

### `GET /covers/{key}.webp`

原始比例、长边 720、**永不裁切**。仓库卡片、播放页 `<video poster>`、舞台背景、全视口背景、队列条共用这一张。

同上缓存与校验规则。**不存在"回退到另一种尺寸"的逻辑**（v4 只有一种产物）。前端在 `coverUrl === null` 时使用纯色过渡背景。

### `GET /media/{id}/meta`

轻量端点，只返回 `{id, status, playable, duration, width, height, transcoded: boolean}`。播放器切源前先探一次，避免整段拉流后才发现不可播。

---

## 7. 扫描

### `POST /api/scan`

```jsonc
{ "rootId": null, "scope": "all" }     // rootId 非空则 scope 自动为 'root'
// 202
{ "jobId": 17, "state": "queued" }
// 已有运行中的 Job → 200 且返回同一个 jobId（幂等）
```

### `GET /api/scan/status` → `ScanStatus`

前端每 1s 轮询（仅在有 Job 运行时）。

### `POST /api/scan/cancel` → `{ "cancelled": true }`

只对当前 Job 有效；取消后已处理的进度保留（不回滚）。

### `GET /api/scan/roots`

```jsonc
{ "items": [{ "id": 1, "path": "/videos", "label": "主库", "recursive": true,
              "enabled": true, "videoCount": 4213, "lastScanAt": "..." }] }
```

### `POST /api/scan/roots` / `DELETE /api/scan/roots/{id}`

新增根必须位于**已挂载白名单**内（`PVS_VIDEO_ROOTS` 的子树，或 `/videos` 下）。删除根会级联删除其下所有 `videos` 行（不删文件），需 `?confirm=true`。

### `GET /api/scan/jobs?limit=20`

最近任务历史，用于设置页展示「上次扫描：新增 12 / 失效 3 / 失败 1」。

---

## 8. 历史

### `POST /api/history`

```jsonc
{ "videoId": 421, "position": 12.4, "watched": 11.8 }
// 204
```

前端在满足「≥3s 且 ≥20% 时长」时调用。同时后端把该视频的 `last_played_at` / `played_count` 更新（同一事务）。

### `GET /api/history?limit=50&cursor=`

按 `videoId` 聚合，取每个视频最新一条，倒序。

```jsonc
{ "items": [{ "video": { /* Video */ }, "playedAt": "...", "position": 12.4 }],
  "nextCursor": null }
```

### `DELETE /api/history` → `{ "cleared": 4213 }`

---

## 9. 设置

### `GET /api/settings`

```jsonc
{
  "media": {
    "roots": ["/videos"],
    "scanOnStart": true,
    "coverTimeStrategy": "percentage",   // percentage | fixed | keyframe
    "coverTimePercent": 0.12,
    "coverTimeFixed": 3.0,
    "coverLongEdge": 720
  },
  "playback": {
    "autoplay": true,
    "mutedByDefault": true,
    "volume": 0.8,
    "preloadCount": 1,                  // 0 | 1 | 2
    "loop": false,
    "advanceOnEnd": true,
    "doubleTapSeekSeconds": 10,
    "keyboardEnabled": true,
    "wheelEnabled": true
  },
  "library": {
    "defaultSort": "indexedAt",
    "cardRatio": "portrait",            // portrait(3/4) | original
    "showFilename": true
  },
  "history": { "enabled": true, "keep": 5000 },
  "transcode": { "maxCacheMb": 2048, "preset": "veryfast", "crf": 23 }
}
```

### `PUT /api/settings`

局部更新（只传要改的子树，服务端深合并）。返回完整对象。

**注意**：`playback.*` 与 `library.*` 是**浏览器偏好**，前端也应写 `localStorage` 做双写，后端值作为跨设备默认值。理由：改音量不该走一次网络往返。

---

## 10. 系统信息

### `GET /api/system`

```jsonc
{
  "version": "0.1.0",
  "apiVersion": 1,
  "apiVersionMin": 1,
  "uptimeSeconds": 86400,
  "db": { "sizeBytes": 18432000, "videoCount": 4213, "missingCount": 3,
          "eventCount": 4821, "walSizeBytes": 122880 },
  "storage": {
    "coversBytes": 314572800,
    "transcodeBytes": 1073741824,
    "diskTotalBytes": 500107862016,
    "diskFreeBytes": 210445488128,
    "videoRootsBytes": 19431255040
  },
  "tools": { "ffmpeg": "6.1.1", "ffprobe": "6.1.1" },
  "runtime": { "python": "3.12.8", "platform": "Linux-6.1.0-x86_64" },
  "config": { "videoRoots": ["/videos"], "mediaWorkers": 1,
              "scanOnStart": true, "authRequired": true },
  "paths": { "db": "/data/db", "covers": "/data/covers",
             "cache": "/data/cache", "logs": "/data/logs" }
}
```

对应文档第 5.3 与 12 章「不暴露不必要的系统信息」：这里只暴露路径与容量，**不返回**环境变量、进程列表、主机名、内网 IP。

### `GET /health` → `{ "ok": true }`（无认证，供容器健康检查）

### `POST /api/system/cleanup`

```jsonc
{ "target": "transcodeCache" | "covers" | "missingRecords" | "history" }
// 200
{ "removed": 42, "freedBytes": 1073741824 }
```

对应文档 5.3「清理操作」。

---

## 11. 转码（M6）

### `POST /api/videos/{id}/transcode`

```jsonc
{ "preset": "veryfast", "crf": 23 }
// 202
{ "jobId": 8, "state": "queued" }
// 已有任务 → 409 TRANSCODE_RUNNING
```

### `GET /api/videos/{id}/transcode`

```jsonc
{ "state": "done", "progress": 1.0, "outBytes": 52428800,
  "transcodedUrl": "/media/421?source=transcoded" }
```

### `DELETE /api/videos/{id}/transcode` → 删除产物，`playable` 退回判定值

**转码参数（固定，不给用户调）**

```
ffmpeg -i IN -c:v libx264 -preset veryfast -crf 23
       -pix_fmt yuv420p -profile:v high -level 4.1
       -c:a aac -b:a 128k -ac 2 -movflags +faststart
       OUT.mp4
```

`+faststart` 是必须的——否则 moov 在文件尾，浏览器要下完整个文件才能播。

---

## 12. 前端调用矩阵

| 页面 | 端点 | 缓存策略 |
|---|---|---|
| StreamPage | `stream/next`、`history`(POST)、`videos/{id}`、`system`(轻) | 队列本地持有，不缓存请求 |
| LibraryPage | `videos`、`scan/status`、`videos/{id}`(PATCH/DELETE) | Query staleTime 30s，删除后 invalidate |
| SettingsPage | `settings`、`scan/roots`、`scan/jobs`、`system` | Query staleTime 0，保存后乐观更新 |
| 全局 | `auth/state` | 启动一次 |
