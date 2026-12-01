# 04 · 流引擎（核心）

本文件是整个项目最关键的设计。**M2 全部依据本文件实现，M3 后端只按 §4 的协议供数。**

---

## 1. Trail 轨迹模型

### 1.1 为什么不用「队列 + 指针只增」，也不用「纯前向随机」

原始需求 6.1 写的是「向上滑动不默认返回上一条，向下滑动也不按原始目录顺序播放」。项目所有者将该交互覆盖为 TikTok 式双向（ADR-003）。**覆盖的是手感，不是约束。** 二者可以用一个数据结构同时满足：

| 需求 | 原文档要求 | Trail 模型如何满足 |
|---|---|---|
| 上下滑都是随机 | 6.1 | `advance()` 只在轨迹末端拉新随机条目；轨迹本身由随机序列构成 |
| 不按文件名顺序 | 6.1 | 后端从不按 `filename` 排序，池内 `ORDER BY RANDOM()` |
| 不按数据库 ID 顺序 | 6.1 | 同上 |
| 不按原始目录顺序 | 6.1 | 池子跨 `root_id` 混合，无序 |
| 避免短时重复 | 6.1 | 去重窗口 + `exclude` 传轨迹尾部 |
| 上下滑与随机规则不冲突 | 6.2 | `retreat()` 退回的是**轨迹**，轨迹是随机的；不是退回文件系统顺序 |
| 历史不改变滑动规则 | 6.2 | 历史表与轨迹完全解耦，只写不读（除非用户点「历史」入口） |
| 队列与播放器不失步 | 6.1 | 单一 `index` 是唯一真相，`<video>` 元素是它的投影 |

**一句话**：向下滑回到的是「你刚才随机走过来的那一步」，而不是「目录里的上一个文件」。6.1 想防的是后者。

### 1.2 数据结构

```ts
interface Entry {
  seq: number          // 轨迹内自增，用于「同一视频在轨迹内出现两次」的去重上报
  video: Video
  reported: boolean    // 是否已上报历史
  startedAt: number    // 进入该条的时间戳（ms）
}

interface TrailState {
  entries: Entry[]     // 已走出的路径
  index: number        // 0 <= index < entries.length
  fetching: boolean
  exhausted: boolean   // 后端返回空且 total=0
}
```

**不变式**

1. `index` 是**唯一**的「当前位置」真相。任何 `<video>` 的 `src`、任何 UI 高亮，都从 `entries[index]` 派生。
2. `entries` 恒定非空（除非 `exhausted`）。
3. 长度上限 `MAX_TRAIL = 300`；超出时从头部裁掉 `len - 300` 条并同步 `index -= n`。裁剪时若 `index < 0` 说明用户在往回滑 300 步以上——此时禁止裁剪（宁可内存涨），因为裁剪会破坏回退深度。

### 1.3 三个操作

```
advance():                       # 上滑 / ↓ / PageDown / 滚轮下
  if index < entries.length - 1:
      index += 1                 # ★ 重走（redo），不消耗网络
  else:
      ensure(1)                  # 必要时拉新（见 §2）
      index += 1                 # 新条目已在 ensure 中 push

retreat():                       # 下滑 / ↑ / PageUp / 滚轮上
  if index > 0:
      index -= 1
  else:
      signal('trail-start')      # UI 回弹，不报错、不弹 Toast

jumpTo(target: Entry):           # 队列条点击 / 历史入口
  if entries 内含同 seq: index = 该位置
  else: entries.splice(index+1, 0, target)   # 插入当前位置之后
```

`advance()` 的「重走」分支是 Trail 模型与「只增队列」的本质区别:用户下滑 3 步再上滑回来,看到的是**同一个视频**,而不是 3 个新视频。这是肌肉记忆正确的唯一方式。

### 1.4 轨迹补充（预取）

```
ensure(n = 1):
  if fetching: return
  while (entries.length - 1 - index) < PREFETCH_AHEAD:      # 默认 3
      batch = await GET /api/stream/next
                     ?limit=8
                     &exclude=<轨迹最近 24 个 video.id>
      if batch.items.length === 0:
          exhausted = true; break
      for v of batch.items:
          entries.push({ seq: nextSeq++, video: v, reported: false, startedAt: 0 })
      if entries.length > MAX_TRAIL: trimHead()
```

`PREFETCH_AHEAD = 3`：任何时候当前条目之后至少还有 3 条已就绪，连滑 3 次不等待网络。

**`exclude` 取谁**：`entries[max(0, index-23) .. index]` 的 `video.id`。含当前位置，避免「刚滑走的视频立刻又出现」。

---

## 2. 播放状态机

```
                    ┌──────┐
        init ──────→│ idle │
                    └──┬───┘
           setSource   │
                    ┌──▼──────┐
                    │ loading │◄────────────┐
                    └──┬───┬──┘             │ retry
             canplay   │   │ error          │
                    ┌──▼───┴──────┐         │
                    │    ready    │─────────┘
                    └──┬───────┬──┘
              play()   │       │ autoplay
                    ┌──▼───────┴──┐
                    │   playing   │
                    └──┬───┬───┬──┘
              waiting  │   │   │ pause()
                    ┌──▼┐  │   │
                    │buf│  │   └────→ ready
                    └─┬─┘  │ ended
                      │    └──────→ ended ──(advanceOnEnd)──→ advance()
                    playing
```

状态只影响 UI（骨架屏 / 播放按钮 / 缓冲指示），**不影响 `index`**。`index` 先动，播放器跟随——这样快速连滑时 UI 永远跟手，不会因为视频没加载完而卡住。

### 状态与 UI 映射

| 状态 | 舞台表现 | 控制条 |
|---|---|---|
| `idle` | 上一帧海报 + 骨架 | 禁用 |
| `loading` | 海报 + 中心细环进度 | 仅显示进度 |
| `ready` | 首帧 + 中央大播放键（3s 后淡出） | 完整 |
| `playing` | 视频 | 完整，1.6s 无操作后淡出至 0.0 |
| `buffering` | 视频冻结 + 中心细环 | 完整（不淡出） |
| `ended` | 末帧 | 显示重播 + 下一条 |
| `error` | **错误卡片**（见 §7） | 显示「继续」 |

---

## 3. 视频元素池（`pool.ts`）

### 3.1 槽位

| 槽位 | 角色 | 内容 |
|---|---|---|
| `A` | `current` | `entries[index]` |
| `B` | `ahead` | `entries[index+1]`（不存在则空源） |
| `C` | `behind` | `entries[index-1]`（不存在则空源） |

**槽位数量按能力降级**

```
const slots = saveData || deviceMemory < 4 ? 2 : 3;   // 2 槽时无 C，retreat 退化为切源
```

### 3.2 DOM 与轨道

```html
<div class="stage-viewport">                <!-- overflow: hidden; position: relative -->
  <div class="stage-track"                  <!-- transform: translate3d(0, var(--ty), 0) -->
       style="--ty: -100%">
    <div class="stage-page" data-slot="C">  <!-- 上一条 -->
    <div class="stage-page" data-slot="A">  <!-- 当前 -->
    <div class="stage-page" data-slot="B">  <!-- 下一条 -->
  </div>
</div>
```

**稳定态永远是 `--ty: -100%`**（A 居中）。滑动过程 `--ty` 在 `0%`（C 居中）到 `-200%`（B 居中）之间移动；过渡结束后立即把 `--ty` 无动画重置为 `-100%`，并把三个槽的视频内容按新 `index` 重新分配。

这样 DOM 里始终只有 3 个 `<video>`，不随滑动数量增长——这是内存不爆的唯一办法。

### 3.3 源分配与回收

```
assign(slot, entry):
  if slot.key === entry.video.id && slot.srcSet: return    # 幂等
  slot.key = entry.video.id
  el.src = entry.video.streamUrl
  el.load()                                                 # 触发新的资源选择

release(slot):
  el.pause()
  el.removeAttribute('src')
  el.load()                    # ★ 必须调用，否则旧 buffer 不释放
  slot.key = null
```

**唯一播放强制**：任何 `assign` 之后，`pool.current.el.play()` 之前先对 A/B/C 全部 `pause()`（除目标外）。用一个 `playExclusive(el)` 函数封装，全项目只此一处调用 `play()`。

### 3.4 预加载策略

| 槽位 | 桌面 | 移动 |
|---|---|---|
| A (`current`) | `preload="auto"` | `preload="auto"` |
| B (`ahead`) | `preload="auto"` | `preload="metadata"` |
| C (`behind`) | `preload="metadata"` | `preload="none"` + cover 图 |

且 `settings.playback.preloadCount` 可把 B 降为 `metadata` / `none`。**用户在设置里关掉预加载，就真的不发那些请求**——这条要写测试。

---

## 4. 与后端的协议（供 M3 实现）

```
GET /api/stream/next?limit=8&exclude=421,398,377,...
→ { items: Video[], pool: { total, eligible, window, degraded } }
```

前端只依赖三件事：

1. `items` 非空当且仅当库里有可播视频（保证 `total > 0` 时必有返回）。
2. `items` 之间**不重复**（同一次响应内）。
3. `exclude` 里的 id **尽量**不出现，但允许在降级时出现。

前端对 3 做兜底：收到的 `items` 若与当前轨迹已有 id 冲突，**不过滤**（过滤会让 `exclude` 失效时崩溃），而是通过 `degraded` 字段在 UI 上标注「视频库较小，会出现重复」。

---

## 5. 输入映射

| 输入 | 手势 | 动作 |
|---|---|---|
| 触摸 | 上滑 | `advance()` |
| 触摸 | 下滑 | `retreat()` |
| 触摸 | 单击画面 | 切换 `playing/paused` |
| 触摸 | 双击左/右 1/4 | `seek(-N / +N)`，N 来自 `doubleTapSeekSeconds` |
| 触摸 | 长按 | 2× 倍速（松手恢复） |
| 鼠标 | 滚轮下 | `advance()`（节流，见下） |
| 鼠标 | 滚轮上 | `retreat()` |
| 鼠标 | 单击画面 | 切换播放 |
| 键盘 | `↓` `PageDown` `j` | `advance()` |
| 键盘 | `↑` `PageUp` `k` | `retreat()` |
| 键盘 | `Space` | 播放/暂停 |
| 键盘 | `←` `→` | `-5s` / `+5s` |
| 键盘 | `m` | 静音切换 |
| 键盘 | `f` | 全屏 |
| 键盘 | `Esc` | 退出全屏 / 关闭弹层 |

### 手势判定参数

```
SWIPE_COMMIT_DISTANCE = clamp(viewportHeight * 0.12, 48, 120)   // px
SWIPE_COMMIT_VELOCITY = 0.45                                     // px/ms
SWIPE_AXIS_LOCK       = 8                                        // 首帧位移超过此值锁定主轴
TAP_MAX_DURATION      = 220                                      // ms
TAP_MAX_MOVEMENT      = 8                                        // px
DOUBLE_TAP_WINDOW     = 280                                      // ms
LONG_PRESS_DELAY      = 400                                      // ms
```

**滑动提交条件**：`|dy| > SWIPE_COMMIT_DISTANCE` **或** `|vy| > SWIPE_COMMIT_VELOCITY`。未达阈值 → 回弹动画（`--dur-base`，`--ease-out`），`index` 不变。

**事件冲突处理**（这是最容易出 bug 的地方）

1. 手势层挂 `touchstart/move/end` 且 `passive: false`，仅在**垂直主轴明确**且 `|dy| > |dx| * 1.4` 时 `preventDefault()`。
2. 控制条的 `pointerdown` 必须 `stopPropagation`，否则拖动进度条会触发切视频。
3. 进度条拖动期间 `setIsScrubbing(true)`，手势层整段忽略。
4. 弹出菜单/Dialog 打开时手势层 `pointer-events: none`。

### 滚轮节流（触控板惯性是主要敌人）

```
onwheel(e):
  if cooldown > 0: return
  if |e.deltaY| < 12: return                     # 过滤微抖
  accumulate += e.deltaY
  if |accumulate| < 60: return
  accumulate > 0 ? advance() : retreat()
  accumulate = 0
  cooldown = 420ms                               # 一次"手势"只切一条
```

不用 `scroll` 事件、不用 `IntersectionObserver` 做切换——滚轮只做指令触发。

---

## 6. 音频与自动播放

浏览器策略决定了这是**硬约束**，必须设计，不能绕过。

```
初始：muted = true, volume = 0
      → 允许 autoplay，进入即播（无声音）

首次任意用户手势（pointerdown / keydown / wheel）：
      → muted = false, volume = settings.volume
      → 移除监听
      → 若此时 video.paused 因策略被拒，则再次 playExclusive() 并带声音

若 play() 仍 reject（NotAllowedError）：
      → 显示「点击开始播放」遮罩层，占据舞台中央，一次点击解决
      → 遮罩层消失后此会话不再出现（记 sessionStorage）
```

**UI 表达**：静音时音量图标带一条斜线，且舞台右上角有一个小角标提示「点按开启声音」。**不弹 Toast**——噪音。

对应文档 6.3「如果浏览器阻止自动播放，应提示用户」。

---

## 7. 错误处理

**铁律：任何单条视频的错误都不能阻塞滑动。**

| 情况 | 检测点 | UI | 后续 |
|---|---|---|---|
| `status='missing'` | `Video.status` | 卡片：「文件已不在磁盘上」+ 显示 `relPath` | 可继续滑；提供「重新扫描」快捷入口 |
| `playable='no_browser'` | `Video.playable` | 卡片：「此编码浏览器无法直接播放」（显示 `vcodec`/`container`）+ 主按钮「转换后可播放」 | 转码完成后原地替换 src |
| `<video>` error 事件 | `MediaError.code` | 卡片：按 code 映射文案（见下） | 继续滑 |
| `/media` 503 | fetch 状态 | 同上 | 继续滑 |
| 网络离线 | `navigator.onLine` | 卡片：「网络已断开」+「重试」 | 停留在该条 |
| 解码中途失败 | `error` 在 playing 后 | 卡片：「播放中断」+「重试」 | 重试 3 次后跳过 |

`MediaError.code` 文案映射：

| code | 文案 |
|---|---|
| 1 | 播放被中止 |
| 2 | 读取文件时发生网络错误 |
| 3 | 视频解码失败（文件可能已损坏） |
| 4 | 不支持的格式或编码 |

**错误卡片必须占据舞台的合理区域（不遮满），并保留右上角轨迹指示与「下一条」按钮**，让用户立刻知道可以继续。

---

## 8. 竞态与内存：12 条硬性规则

每一条都对应文档 9.3 的一个禁止项。

1. **`generation` 计数器**：每次 `index` 变化 `gen++`；所有异步回调（`canplay`、`POST /history`、转码轮询）先比对 `gen`，过期直接 return。
2. **`AbortController`**：所有 fetch 随切条 `abort()`；`ensure()` 的请求不 abort（它是队列预取，与当前条无关）。
3. **事件监听用 ref 存函数引用**，`useEffect` cleanup 里 `removeEventListener` 同一引用；禁止内联箭头。
4. **`<video>` 元素不随 `index` 重建**。3 个槽的 DOM 由 `useVideoPool` 一次性创建（`document.createElement('video')` 或稳定 key 的 JSX），只换 `src`。
5. **`release()` 必须三步**：`pause()` → `removeAttribute('src')` → `load()`。少一步就漏内存（尤其 Safari）。
6. **Zustand 用 selector 订阅**：`useEngine(s => s.index)`，不订阅整个 store。播放器高频状态（`currentTime`）**不进 store**，走 `requestAnimationFrame` + 局部 state，否则整页每秒重渲染 60 次。
7. **`currentTime` 更新用 rAF 节流到 ~10Hz**，只驱动进度条，不驱动 React 之外任何东西。
8. **`ensure()` 单飞**：`fetching` 旗标 + Promise 缓存，防抖 250ms。
9. **音量/静音写 `localStorage`**，不每次 `PUT /settings`（避免网络抖动导致音量跳）。
10. **全屏变化监听 `fullscreenchange`**，不自己维护状态。
11. **页面 `visibilitychange`**：隐藏时 `pause()`，恢复时按 `settings.autoplay` 决定是否续播——不然后台一直吃 CPU/流量。
12. **`beforeunload` 不做异步上报**：改用 `navigator.sendBeacon('/api/history', ...)` 兜底最后一条。

---

## 9. 「快速滑动保护」

用户连续猛滑时，不能每一条都触发 `load()`——那会瞬间发几十个请求把连接池打满，且看起来像卡死。

```
滑动手势触发 → index 立即改变（UI 立刻跟手）
            → 启动 debounce(120ms)
            → 120ms 内无新滑动 → 才执行 assign + play
            → 期间舞台显示目标条的海报/骨架
```

效果：连滑 10 条只加载最后一条。中间条目只播放「海报 + 标题」，视觉上完全跟手。

`assign` 时若 `abort` 掉上一个未完成的 `load`，必须确保 `release` 正确——用 slot 级 `token` 而非全局计数器。

---

## 10. 舞台尺寸与视频比例（v3 定论）

**舞台容器尺寸与视频比例完全无关。**

```
stageSize = 由档位与窗口决定（固定，不随视频变化，见 06 §2）
videoRect = contain(video.aspectRatio, stageSize)   // 交给浏览器排版引擎，不用 JS 算
```

| 素材比例 | 舞台内的表现 |
|---|---|
| 9:16 / 3:4 | 高度撑满，左右留白（由模糊背景填） |
| 1:1 | 近方形，接近填满 |
| 4:3 / 16:9 | 宽度撑满，上下留白 |

**切换任何比例的视频，容器尺寸零变化。** 因此项目里**不存在"舞台宽高过渡动画"**——那段代码不需要，也不应存在。切换时只有两件事在变：画面内容、背景图交叉淡入。

`video.aspectRatio` 的用途仅限三处：

1. 仓库页「原始比例」视图的卡片 `aspect-ratio`
2. 信息栏显示比例标注（`3840 × 2160 · 16:9`）
3. 全屏时判断是否需要提示 letterbox

**绝不用于计算容器尺寸。** 这是 v1/v2 的错误做法，v3 已废弃（见 06 开头的修订说明）。

**兜底**：`aspectRatio === null`（媒体尚未 probe）→ 容器不变，视频自然渲染，信息栏显示「解析中」。**不允许因为缺元信息而让舞台尺寸变化或塌陷。**

---

## 11. 验收：M2 必须通过的 9 个场景

1. 连滑 100 条，无重复播放、无音频残留、无内存持续增长（DevTools Memory 前后差 < 30MB）。
2. 下滑 5 步再上滑 5 步，回到完全相同的 5 个视频。
3. 在轨迹起点下滑 → 回弹，无报错。
4. 视频播完自动进入下一条；`advanceOnEnd=false` 时停在末帧并显示重播。
5. 包含 1 条 `missing`、1 条 `no_browser`、1 条损坏文件的库里连续滑动 20 次，每次都能继续。
6. 触控板惯性滚动只切 1 条（不是 5 条）。
7. 拖动进度条时不触发切视频。
8. 指纹：整个流程中 `document.querySelectorAll('video')` 恒为 3（桌面）或 2（移动）。
9. 切换设备方向（手机横竖屏）时，舞台重新计算且当前视频不中断。
