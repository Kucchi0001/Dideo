# 08 · 媒体流水线与规模

> 本文档对应已确认前提：**视频 1000–5000 条，按 10000 条设计上限；素材 3:4 / 16:9 / 4:3 混合；部署环境涵盖家用 NAS 与低配 VPS。**

---

## 1. 规模前提与最坏情况

| 项 | 设计值 | 说明 |
|---|---|---|
| 索引视频数 | 10,000 | 上限。5000 是预期中位 |
| 总时长 | 10,000 × 3 分钟 ≈ 500 小时 | 短视频为主 |
| 单文件大小 | 10–500 MB | 4K 素材可能 > 1GB |
| CPU | 1–4 核 | 小 VPS 1 核，NAS 2–4 核 |
| 内存 | 1–8 GB | 容器限制内 |

### 首次全量处理的真实耗时（必须提前告知用户）

| 阶段 | 单条耗时 | 10,000 条 | 瓶颈 |
|---|---|---|---|
| 目录遍历（本地盘） | — | 15–60 s | 无 |
| 目录遍历（SMB/NFS 挂载） | — | **2–10 分钟** | 网络 IO |
| ffprobe（带 §3 优化参数） | 0.12–0.30 s | 20–50 分钟 | 单文件 seek |
| 封面截帧 × 1 张（v4：单产物） | 0.25–0.55 s | **42–92 分钟** | WebP 编码 |
| **合计（1 核，单 worker）** | | **≈ 1.2–2.5 小时** | |

**这就是两阶段扫描存在的唯一理由。** 如果按"扫描完才可用"来做，用户第一次打开应用会面对一块空白 1–2.5 小时，直接判定项目失败。

---

## 2. 两阶段扫描

### 阶段 A · 索引（同步，秒到分钟级）

```
walk(roots) → 生成 (rel_path, size, mtime_ns) 集合
            → 与 DB 现有行做内存 diff
            → 单事务批量 INSERT / UPDATE / 标记 missing
            → media_state = 'pending'（新行）或保留
```

**这一阶段绝不调用 ffprobe。**

| 结果 | 用户可见状态 |
|---|---|
| 10,000 条索引完成（本地盘） | 30 秒内 |
| SMB 挂载 | 2–10 分钟，期间仓库页实时显示已发现数量 |
| 完成后 | **视频列表可用、可以滑动、可以直接播放** |

没跑 ffprobe 时：

- `duration / width / height` 为 `NULL`
- `playable = 0 (unknown)`
- `cover_key` 为 `NULL`
- 播放页：无 cover → `<video>` 自己渲染首帧；`playable=unknown` → 前端**乐观尝试播放**，失败再走错误卡片
- 仓库页：占位卡片（纯色块 + 文件名 + 「处理中」徽标）

### 阶段 B · 媒体处理（异步，小时级）

```
媒体队列（优先级队列，见 §5）
  → ffprobe 取元信息 + 判定 playable
  → 生成 cover（原始比例，长边 720，永不裁切）
  → media_state = 'ready'
```

| `media_state` | 含义 | 前端表现 |
|---|---|---|
| `pending` | 待处理 | 占位卡片 + 徽标「处理中」；播放页乐观播放 |
| `probed` | 元信息已有，图未出 | 显示时长/分辨率，缩略图仍占位 |
| `ready` | 全部就绪 | 正常 |
| `failed` | ffprobe 或截图失败 | 占位 + 徽标「无法解析」，`probe_error` 记录原因 |

**关键 UX 时刻**：阶段 A 完成时立刻弹一次 Toast ——「已索引 4,213 条，现在可以开始浏览。缩略图会在后台陆续生成。」这一句把"等待"变成"已可用"，是整个首次体验的分水岭。

---

## 3. ffprobe 调用规范

```bash
ffprobe -v error -print_format json -show_format -show_streams \
        -analyzeduration 2000000 -probesize 2000000 \
        -select_streams v:0 \
        -- "FILE"
```

**为什么必须加 `-analyzeduration` / `-probesize`**：默认各 5MB，对 4K 大文件和网络存储意味着要读几十 MB 才能出结果，单条可能超过 10 秒。降到 2MB 足以判定容器、视频编码、时长、分辨率——这四项就是我们需要的全部。

| 参数 | 值 | 说明 |
|---|---|---|
| 超时 | 15 s（`subprocess.timeout`） | 网络存储挂起时必须能放弃 |
| 并发 | 由 `PVS_MEDIA_WORKERS` 控制（默认 1） | 与封面生成共用配额 |
| 失败重试 | 1 次（换 30s 超时） | 只重试超时，不重试"不支持的格式" |
| 输出解析 | 只取 `format.format_name / duration / size` 与首个视频流的 `codec_name / width / height / avg_frame_rate` | 其余丢弃，不入库 |

### `playable` 判定白名单

```
container ∈ {mp4, mov, webm, m4v} 且 vcodec ∈ {h264, vp8, vp9, av1}
    → playable = yes
container ∈ {mp4, mov} 且 vcodec = hevc
    → playable = no_browser        （Safari 可播，Chrome 多数不可；按保守判定）
其它（mkv / avi / wmv / flv / 未知）
    → playable = no_browser
acodec ∈ {opus, flac, pcm_*} 且 container = mp4
    → 追加风险标记（Chrome 对 mp4+opus 支持不稳定），playable 仍 = yes
```

判定表写死在 `services/probe.py` 的常量里，附注释说明每个判定的依据。**不做运行时探测式判定**（用浏览器特性检测去猜），因为服务端要给出稳定结论供 UI 打标。

---

## 4. 单一封面产物（v4）

### 4.1 决定：只生成一张，原始比例，永不裁切

早先版本计划生成两张：3:4 裁剪版给网格、原始比例版给背景。**v4 取消裁剪版，理由是它从一开始就不该存在。**

裁切是"先填满再缩"，`contain` 是"先缩到放得下"。项目原则是**内容兼容性优先**，任何缩略图都不该吃掉画面。

而一旦网格改用 `contain`，裁剪版就失去了唯一用途，只剩原始比例一张：

| 产物 | 用途 | 比例 | 尺寸 |
|---|---|---|---|
| `cover` | 仓库卡片、播放页 `poster`、舞台背景层、全视口背景、队列条 | **原始比例** | 长边 720 |

一张图服务全部场景，收益：

- **流水线时间减半**（10,000 条从 70–150 分钟 → 42–92 分钟）
- **存储减 45%**（5,000 条从 630 MB → 350 MB）
- 少一套命名、少一个失败点、少一个字段

### 4.2 卡片如何做到"不裁也不空"

3:4 的卡片里放 16:9 的画面，`contain` 之后上下会留 185px。看起来会碎。

**解法：每张卡片都是一个微型舞台。**

```css
.video-card {
  aspect-ratio: 3 / 4;
  position: relative;
  overflow: hidden;
  background: var(--cover-image) center / cover no-repeat;   /* 背景铺满 */
}
.video-card::before {           /* 同图模糊，压暗，填住留白 */
  content: "";
  position: absolute; inset: -10%;
  background: inherit;
  filter: blur(18px) brightness(0.42) saturate(1.2);
  transform: scale(1.1);
}
.video-card > img {
  position: relative; z-index: 1;
  width: 100%; height: 100%;
  object-fit: contain;          /* 前景完整可见 */
}
```

以 3:4 卡片在 2× 屏上的渲染尺寸 480×640 为例：

| 素材 | 卡片内画面 | 观感 |
|---|---|---|
| 9:16 | 360 × 640 | 几乎填满 |
| 3:4 | 480 × 640 | 完全填满 |
| 4:3 | 480 × 360 | 居中横带，上下是同场景模糊 |
| 16:9 | 480 × 270 | 居中横带，上下是同场景模糊 |

- 卡片**永远不空**（背景铺满）
- 画面**永远完整**（前景 contain）
- 与播放页舞台是**完全同一套设计语言**（模糊背景 + contain 前景），视觉系统自洽
- 背景与前景用**同一个 URL**，浏览器只下载一次

**这段 CSS 是唯一正确的写法。** 如果某天有人把它改成 `object-fit: cover` 让"卡片更饱满"，那就是退回了裁切，必须否决。

### 4.3 命令

```bash
ffmpeg -ss {T} -i "FILE" -frames:v 1 -an \
  -vf "scale='if(gt(iw,ih),720,-2)':'if(gt(iw,ih),-2,720)'" \
  -c:v libwebp -quality 75 -compression_level 4 \
  -threads {N} -y "OUT/cover.webp"
```

`scale` 表达式：宽大于高时把宽固定到 720、高用 `-2`（保持比例且为偶数）；否则反之。**结果永远是原始比例，没有任何 crop。**

**`-ss` 必须在 `-i` 之前**（input seeking，关键帧定位，毫秒级）。放在 `-i` 之后是精确 seek，对大文件可能几秒。这是整条流水线最大的性能杠杆。

`-an`：不需要音频，省一次解码。

### 4.4 取帧时间

```
T = clamp(duration × 0.12, 1.0, 30.0)
```

避开 0 秒的黑场（片头黑屏、渐变淡入是最常见的封面全黑原因）。

**全黑兜底**：生成后若文件 < 4 KB（纯黑 WebP 约 2–3 KB），用 `T = duration × 0.35` 重生成一次；仍 < 4 KB 则接受结果并记 `cover_status='ok'` 但附警告日志（不再重试，避免无限循环）。

### 4.5 存储键与路径

```
cover_key = sha1(f"{rel_path}|{size}|{mtime_ns}")[:16]
```

文件路径：`/data/covers/{key[:2]}/{key}.webp`（两级分片，避免单目录 2 万个文件拖慢 ext4 / btrfs 目录遍历）。

文件未变则键不变 → **永不重生成**。这是把 1–2.5 小时的全量处理变成"只有新增才处理"的关键。

---

## 5. 优先级队列

这是让"封面还在生成"这件事对用户**不可见**的机制。

### 5.1 优先级

| 优先级 | 来源 | 延迟目标 |
|---|---|---|
| 0 | `POST /api/covers/warmup` —— 用户视口内可见的卡片 | 2 s 内出图 |
| 1 | 当前正在播放的视频的 cover | 立即 |
| 2 | 当前视频轨迹里接下来 3 条的 cover | 播放前完成 |
| 3 | 扫描发现的新行（普通排队） | 按序 |

### 5.2 实现

```
PriorityQueue<(priority, video_id)>
inflight: set[video_id]        # 去重，同一视频不排两次
done:     set[video_id]        # 完成后不再入队（除非文件变更）

worker_loop:
    while True:
        _, vid = pq.get(timeout=1)
        if vid in done: continue
        process(vid)
        done.add(vid)
        # 每处理 50 条 flush 一次进度到 scan_jobs
```

- 队列是**内存结构**，进程重启后丢失。恢复方式：查 `media_state IN ('pending','probed')` 的行重新入队（优先级 3）。
- 前端 warmup 调用 debounce 500 ms，一次最多 40 个 id。
- `warmup` 只提升**尚未处理**的 id；已 `ready` 的直接忽略（零成本）。

### 5.3 前端接入点

| 页面 | 触发 | 上报内容 |
|---|---|---|
| LibraryPage | 网格滚动停止 500ms | 当前视口内 ±1 屏的 `visible` 卡片 id |
| StreamPage | 轨迹变化 | 当前 + 后 3 条的 id |
| 详情/预览 | 打开时 | 单个 id |

---

## 6. 存储预算

| 项 | 单条 | 1,000 | 5,000 | 10,000 |
|---|---|---|---|---|
| cover 长边 720 q75 | ≈ 70 KB | 70 MB | 350 MB | 700 MB |
| SQLite + FTS5 | ≈ 800 B | 0.8 MB | 4 MB | 8 MB |
| WAL 峰值 | — | 2 MB | 6 MB | 12 MB |
| **固定开销合计** | **≈ 71 KB** | **71 MB** | **354 MB** | **708 MB** |

可回收部分：

| 项 | 上限 | 清理方式 |
|---|---|---|
| 转码缓存 `/data/cache/transcodes` | `PVS_MAX_TRANSCODE_CACHE_MB`（默认 2048） | LRU，设置页可一键清空 |
| 日志 | 单文件 10 MB × 3 备份 | 自动轮转 |
| 迁移备份 | 3 份 | 自动淘汰 |

设置页必须显示实际占用（`GET /api/system` 的 `storage` 段），让用户知道"这应用吃了我 350MB"是正常的。

**对比 v3 的双产物方案**：5,000 条从 637 MB 降到 **354 MB**，全量处理时间从 2–3.5 小时降到 **1.2–2.5 小时**。省下的这部分完全来自"卡片不再裁切"这一个决定。

---

## 7. 混合比例的处理细则

### 7.1 数据库存什么

`width` 与 `height` 存**原始分辨率**，`aspect_ratio` 由 API 层计算并随 `Video` 返回（`width / height`，保留 4 位小数）。不存派生字段，避免元信息更新时不一致。

### 7.2 前端拿比例做什么

| 消费点 | 用法 |
|---|---|
| `LibraryPage` 原比例视图 | 卡片 `aspect-ratio: var(--video-ratio)` |
| 信息栏 | 显示「3840 × 2160 · 16:9」标注 |
| 全屏 | 判断是否需要 letterbox 提示 |
| ~~舞台尺寸~~ | **不消费**。舞台容器与视频比例彻底无关（[06 §2](06-layout.md)），这是 v3 的硬约束 |

### 7.3 比例异常兜底

| 情况 | 处理 |
|---|---|
| `width/height` 为 null（未 probe） | `ratio = 0.5625`（9:16）+ 元数据区显示「解析中」 |
| `ratio < 0.2`（如全景拼接） | 按 0.5625 显示，视频 `object-fit: contain`，两侧 letterbox |
| `ratio > 4.0`（如超宽屏素材） | 按 1.777 显示 |
| 旋转元数据（手机竖拍但存为横向 + rotate tag） | **ffprobe 读 `side_data_list` 的 rotation**，宽高互换后再入库。这条不做会导致所有手机竖拍视频在播放页方向错误 |

最后一条是必须的：iPhone 竖拍的 MP4 常带 `rotate=90` 元数据，原始 `width×height` 是横向的。不处理会让 `--video-ratio` 全是错的。

---

## 8. 失败与重试

| 失败点 | 重试 | 最终状态 | 用户可见 |
|---|---|---|---|
| ffprobe 超时（15s） | 1 次（30s 超时） | `media_state='failed'`, `probe_error='timeout'` | 徽标「无法解析」+ 仍可尝试播放 |
| ffprobe 返回错误（损坏文件） | 不重试 | `failed`, `probe_error=<stderr 首行>` | 徽标「文件损坏」 |
| 截图失败 | 1 次（换 T） | `cover_status='failed'` | 占位卡片，可手动「重试」 |
| 截图全黑 | 1 次（T 换 35%） | 接受结果 | 正常显示（黑图） |
| 磁盘满 | 暂停队列，写告警日志 | 保留 `pending` | 设置页红色告警条 |
| 文件在处理中被删除 | 标记 `status='missing'` | `failed` | 徽标「文件已丢失」 |

**重试上限硬编码为 2 次总尝试**。超过即放弃，只保留手动重试入口。这防止"一个坏文件把队列卡住 3 小时"——这是所有媒体扫描器的经典事故。

---

## 9. 资源自适应

### 9.1 环境探测

```python
workers = int(os.getenv("PVS_MEDIA_WORKERS", "1"))     # 默认 1，覆盖最大人群
workers = min(workers, 2)                               # 硬上限 2，防止 32 核机器起 32 个 ffmpeg
```

**不自动按 CPU 核数放大**。理由：NAS 与 VPS 的 CPU 通常是共享的（邻居噪声），起 4 个 ffmpeg 会让整个设备卡到无法使用，用户会以为是我们把机器搞挂了。默认 1，文档教用户自己在 `.env` 调。

### 9.2 各环境建议

| 环境 | CPU / 内存 | `PVS_MEDIA_WORKERS` | 备注 |
|---|---|---|---|
| 小 VPS（1C1G） | 1 / 1 GB | 1 | 全量处理约 3.5 h |
| 中端 NAS（2C2G） | 2 / 2 GB | 1 | 全量约 2.5 h |
| 高端 NAS（4C8G） | 4 / 8 GB | 2 | 全量约 1.5 h |
| 闲置 PC / 服务器 | 8+ / 16 GB+ | 2 | 不值得再高 |

### 9.3 运行时保护

- ffmpeg 子进程一律 `nice -n 10`（Linux），让 Web 服务保持响应。
- `-threads {workers}` 传给 ffmpeg，避免单个 ffmpeg 吃满所有核。
- 队列空闲 1 秒即让出（`queue.get(timeout=1)`），不忙轮询。
- 单条处理超过 60 s 强制 kill 并记 `failed`。

---

## 10. 镜像与多架构

NAS 与 VPS 同时覆盖，镜像必须双架构：

```bash
docker buildx build \
  --platform linux/amd64,linux/arm64 \
  -t pvs:0.1.3 --push .
```

| 层 | amd64 | arm64 |
|---|---|---|
| `python:3.12-slim` | ✓ | ✓ |
| `apt-get install ffmpeg`（Debian bookworm） | ✓ | ✓ |
| 前端构建产物 | 架构无关 | 架构无关 |

**不在 ARM 上转码 HEVC**：多数 NAS 的 ARM CPU 没有硬件编码，`libx264` 软编 4K 会跑到个位数 fps。转码功能在 ARM 上仅对 ≤1080p 素材提供，且 UI 上标注预估耗时。

镜像大小目标：**< 600 MB**（python-slim ≈ 150 MB + ffmpeg ≈ 90 MB + 依赖 ≈ 120 MB + 前端产物 ≈ 2 MB）。

### 构建缓存顺序（保证改前端不重装 ffmpeg）

```
FROM python:3.12-slim AS py
  apt-get install ffmpeg          ← 最慢，最先，最稳定
  pip install -r requirements.txt ← 次慢
  COPY backend/                   ← 快变

FROM node:22-slim AS fe
  pnpm install                    ← 次慢
  COPY frontend/                  ← 快变
  pnpm build

FROM py AS runtime
  COPY --from=fe /app/dist /app/static
```

---

## 11. 媒体流水线验收（并入 M3）

- [ ] 指向 5,000 个真实文件的目录，**阶段 A 在 60 秒内完成**（本地盘），完成瞬间列表可翻页。
- [ ] 阶段 A 完成时前端弹「已索引 N 条，可以开始浏览」提示。
- [ ] 阶段 B 运行期间，播放页能正常播放未处理的视频（`playable=unknown` 走乐观路径）。
- [ ] 仓库页滚动到任意位置，**可见卡片在 2 秒内出图**（warmup 生效）。
- [ ] 强杀容器后重启，队列从 `media_state IN ('pending','probed')` 正确恢复，不重复处理已 `ready` 的行。
- [ ] 5,000 张 cover 总占用落在 300–420 MB 区间（对照 §6 预算）。
- [ ] 含 `rotate=90` 的手机竖拍 MP4，入库后 `width < height`（旋转已归一化）。
- [ ] 含 1 个损坏文件、1 个 0 字节文件、1 个 4 小时长视频的目录，扫描完整跑完不卡住，坏文件最终 `failed` 且不重试。
- [ ] 一条 SMB 挂载路径上，ffprobe 超时保护生效（模拟挂起），单条 15 s 后放弃并继续。
- [ ] `PVS_MEDIA_WORKERS=1` 时，处理期间 `top` 中 ffmpeg 进程数恒为 1。
- [ ] amd64 与 arm64 镜像均可启动并通过 `/health`。
