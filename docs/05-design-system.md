# 05 · 设计系统（影院暗黑）

## 1. 六条设计原则

这六条不是形容词，是**评审时可以直接否决实现的判据**。

1. **光只有一个来源：视频。** UI 必须比视频暗。所有面板亮度低于 `#141418`，任何一块 UI 的明度不得接近或超过视频画面的平均明度。
2. **一个强调色，面积不超过 3%。** 琥珀 `#E8A33D` 只出现在「当前状态」和「可交互焦点」上。不许做装饰、不许做渐变背景、不许做插画。
3. **不用纯黑，不用纯白。** 底 `#08080A`（暖偏冷的墨），字 `#F2F0EC`（暖白）。纯 `#000`/`#FFF` 是廉价感的头号来源。
4. **深度靠层级色差，不靠阴影。** 4 级背景色差（`#050506 → #08080A → #0E0E11 → #141418`）+ 一条 1px 的 `rgba(255,255,255,.06)` 边框，比任何 `box-shadow` 都高级。
5. **动效只出现在状态变化处。** 禁止入场动画、禁止循环装饰动画、禁止视差。唯一持续的动画是加载指示器。
6. **文字压在视频上时用 scrim 渐变，不用半透明矩形。** 矩形块会把画面切成一块脏区。

---

## 2. 颜色 Token

```css
:root {
  /* ── 背景 4 级 ───────────────────────────── */
  --bg-void:     #050506;   /* 播放舞台底、最深处 */
  --bg-base:     #08080A;   /* 应用主背景 */
  --bg-raised:   #0E0E11;   /* 面板、侧栏 */
  --bg-overlay:  #141418;   /* 弹层、Dialog */
  --bg-float:    #1A1A1F;   /* Toast、Menu 悬浮 */
  --bg-inset:    #0B0B0E;   /* 输入框、凹槽 */
  --bg-hover:    rgba(255,255,255,0.045);
  --bg-active:   rgba(255,255,255,0.075);
  --bg-selected: rgba(232,163,61,0.10);

  /* ── 边框 3 级 ───────────────────────────── */
  --line-subtle:  rgba(255,255,255,0.055);
  --line-default: rgba(255,255,255,0.095);
  --line-strong:  rgba(255,255,255,0.16);
  --line-focus:   rgba(232,163,61,0.55);

  /* ── 文本 4 级 ───────────────────────────── */
  --text-primary:   #F2F0EC;
  --text-secondary: #A8A5A0;
  --text-tertiary:  #6E6B67;
  --text-disabled:  #46443F;
  --text-inverse:   #08080A;   /* 强调色按钮上的字 */

  /* ── 强调 ────────────────────────────────── */
  --accent:        #E8A33D;
  --accent-hover:  #F2B455;
  --accent-press:  #D6902C;
  --accent-soft:   rgba(232,163,61,0.14);   /* 选中底色 */
  --accent-ring:   rgba(232,163,61,0.28);   /* focus ring */

  /* ── 状态 ────────────────────────────────── */
  --state-success: #5FBF8A;
  --state-warn:    #E8A33D;    /* 与 accent 同色，避免第四种色相 */
  --state-danger:  #E2585B;
  --state-info:    #6E9BE8;
  --success-soft:  rgba(95,191,138,0.12);
  --warn-soft:     rgba(232,163,61,0.12);
  --danger-soft:   rgba(226,88,91,0.12);
  --info-soft:     rgba(110,155,232,0.12);

  /* ── 遮罩 ────────────────────────────────── */
  --scrim-strong: rgba(8,8,10,0.86);    /* 视频底部文字区 */
  --scrim-top:    rgba(8,8,10,0.55);    /* 顶部导航压暗 */
  --overlay:      rgba(0,0,0,0.62);     /* Dialog 背后 */
}
```

**为什么 `warn` 与 `accent` 同色**：琥珀在影院暗黑里本身就是"注意"的语义。多一种黄色会让画面出现两个视觉焦点，直接违反原则 2。

---

## 3. 排版

```css
:root {
  /* ── 字体栈 ──────────────────────────────── */
  --font-sans: "Inter var", "Inter", -apple-system, "Segoe UI Variable Text",
               "Segoe UI", "PingFang SC", "Hiragino Sans GB",
               "Microsoft YaHei UI", "Noto Sans SC", sans-serif;
  --font-mono: "JetBrains Mono", ui-monospace, "SF Mono", Consolas, monospace;
  --font-display: "Instrument Serif", "Songti SC", "Source Han Serif SC", serif;

  /* ── 字号 / 行高 / 字重 / 字距 ───────────── */
  --fs-display: 40px;  --lh-display: 1.12; --fw-display: 500; --ls-display: -0.022em;
  --fs-h1:      28px;  --lh-h1:      1.22; --fw-h1:      500; --ls-h1:      -0.018em;
  --fs-h2:      21px;  --lh-h2:      1.32; --fw-h2:      500; --ls-h2:      -0.012em;
  --fs-h3:      17px;  --lh-h3:      1.42; --fw-h3:      500; --ls-h3:      -0.006em;
  --fs-body:    15px;  --lh-body:    1.60; --fw-body:    400; --ls-body:     0;
  --fs-sm:      13.5px;--lh-sm:      1.55; --fw-sm:      400; --ls-sm:       0.002em;
  --fs-xs:      12px;  --lh-xs:      1.50; --fw-xs:      500; --ls-xs:       0.008em;
  --fs-micro:   11px;  --lh-micro:   1.38; --fw-micro:   500; --ls-micro:    0.032em;
  --fs-mono:    12.5px;--lh-mono:    1.50; --ls-mono:    0.004em;
}
```

### 使用规则

| Token | 唯一允许的用途 |
|---|---|
| `--fs-display` | 空状态大标题、设置页大分节标题。**全站不超过 6 处** |
| `--fs-h1` | 页面主标题（如「视频仓库」） |
| `--fs-h2` | 面板标题、设置分组标题 |
| `--fs-h3` | 卡片标题、Dialog 标题 |
| `--fs-body` | 正文、表单值、按钮（大） |
| `--fs-sm` | 次要文本、说明、列表副行 |
| `--fs-xs` | 徽标、标签、控件内文字 |
| `--fs-micro` | 全大写元数据标签（`RESOLUTION` `DURATION`），配 `text-transform: uppercase` |
| `--fs-mono` | **所有数值**：时长、大小、分辨率、帧率、路径、错误码。必须 `font-variant-numeric: tabular-nums` |

**中文排版细则**

- 不用 `text-align: justify`（中文两端对齐会出现畸形字距）。
- 中文标题字重最高 `500`；`600+` 在中文里会糊成一坨，且系统字体的 600 往往是合成粗体，边缘发毛。
- 中文正文行高不低于 `1.6`；英文可 `1.55`。
- 数字与中文混排时，数字用 mono，前后各留一个 `0.15em` 的间距（用 `word-spacing` 或空格 node，不靠 padding）。

**Display 衬线字体的使用纪律**：`Instrument Serif` 是中英混排场景下唯一安全的"高级感"来源，但它与 Inter 的调性差异极大。允许出现在：空状态标题、设置页分节标题、登录页品牌名。**其它任何地方出现都算错**。

---

## 4. 间距

4px 基数，只允许下列值：

```css
:root {
  --sp-0: 0;      --sp-px: 1px;   --sp-0-5: 2px;  --sp-1: 4px;
  --sp-1-5: 6px;  --sp-2: 8px;    --sp-3: 12px;   --sp-4: 16px;
  --sp-5: 20px;   --sp-6: 24px;   --sp-8: 32px;   --sp-10: 40px;
  --sp-12: 48px;  --sp-16: 64px;  --sp-20: 80px;  --sp-24: 96px;
}
```

**语义间距（组件内部必须用这套，不用裸数字）**

| 语义 | 值 | 场景 |
|---|---|---|
| `--gap-inline` | 8px | 图标与文字、按钮组内相邻 |
| `--gap-tight` | 4px | 徽标与标题 |
| `--pad-control` | `0 14px` | 按钮横向 |
| `--pad-panel` | 20px | 面板内边距（移动 16px） |
| `--pad-page` | 32px | 页面左右（桌面 40px，移动 16px） |
| `--stack-section` | 32px | 设置页分组之间 |
| `--stack-item` | 12px | 列表项之间 |

---

## 5. 圆角 · 阴影 · 边框 · 模糊

```css
:root {
  --radius-xs:   4px;    /* 徽标、内联标签 */
  --radius-sm:   8px;    /* 输入框、按钮 */
  --radius-md:   12px;   /* 缩略图卡片 */
  --radius-lg:   16px;   /* 面板 */
  --radius-xl:   22px;   /* Dialog、大面板 */
  --radius-2xl:  28px;   /* 桌面舞台容器 */
  --radius-full: 9999px;

  --shadow-1: 0 1px 2px rgba(0,0,0,0.40);
  --shadow-2: 0 4px 16px -2px rgba(0,0,0,0.50);
  --shadow-3: 0 16px 48px -12px rgba(0,0,0,0.70);
  --shadow-stage: 0 28px 90px -28px rgba(0,0,0,0.92),
                  0 0 0 1px rgba(255,255,255,0.045);
  --glow-focus: 0 0 0 3px var(--accent-ring);

  --blur-scrim:  8px;
  --blur-panel:  20px;
  --blur-stage:  56px;   /* 舞台内留白区的背景模糊半径（06 §4.1） */
  --blur-bg:     90px;   /* 全视口背景层（仅 T3–T5 启用，06 §4.2） */

  --border-hair: 1px solid var(--line-subtle);
}
```

**同屏圆角上限**：一个视图内最多出现 **3 种** 圆角值。超过即视为设计失控。

**阴影纪律**：只有 Dialog（`--shadow-3`）和舞台容器（`--shadow-stage`）使用阴影。卡片、面板、按钮一律**无阴影**，靠边框和背景色差分层。

---

## 6. 背景层（这是"高级感"的主要来源）

### 舞台延伸背景

```css
.stage-backdrop {
  position: absolute;
  inset: -10%;
  z-index: 0;
  background: var(--backdrop-image) center / cover no-repeat;
  filter: blur(var(--blur-stage)) saturate(1.35) brightness(0.34);
  transform: scale(1.12);
  transition: background-image 600ms var(--ease-inout);
  will-change: filter, transform;
}
.stage-backdrop::after {          /* 暗角，把边缘压回页面底色 */
  content: "";
  position: absolute; inset: 0;
  background: radial-gradient(130% 95% at 50% 42%,
              transparent 26%, rgba(8,8,10,0.9) 100%);
}
```

- 图片来源：当前视频的 `coverUrl`（原始比例长边 720，见 08 §4），**不额外请求**。
- **不存在裁剪图**：v4 起唯一产物就是原始比例的 `cover`，背景与前景永远同构图。
- `coverUrl === null`（媒体尚未处理完）→ 退化为纯色渐变，首帧绘制完成后 200ms 淡出。
- 切换视频时 `600ms` 交叉淡入——慢，是故意的。快速切换背景会像闪光灯。
- `prefers-reduced-motion` 时直接替换，无过渡。

### 视频上的文字保护

```css
.scrim-bottom {
  background: linear-gradient(to top,
              rgba(8,8,10,0.92) 0%,
              rgba(8,8,10,0.72) 22%,
              rgba(8,8,10,0.28) 48%,
              transparent 100%);
}
```

**禁止**用 `rgba(0,0,0,.4)` 的方块盖住画面——那是模板感最强的做法。

---

## 7. 动效

```css
:root {
  --dur-instant: 80ms;    /* hover 颜色 */
  --dur-fast:    140ms;   /* 按钮按下、图标切换 */
  --dur-base:    220ms;   /* 面板展开、回弹 */
  --dur-slow:    340ms;   /* 抽屉、Dialog 进出 */
  --dur-stage:   420ms;   /* 视频切换轨道 */
  --dur-backdrop:700ms;   /* 背景交叉淡入 */

  --ease-out:    cubic-bezier(0.22, 1, 0.36, 1);
  --ease-in:     cubic-bezier(0.40, 0, 1, 1);
  --ease-inout:  cubic-bezier(0.65, 0, 0.35, 1);
  --ease-spring: cubic-bezier(0.34, 1.36, 0.64, 1);
}
```

### 场景 → 参数对照表

| 场景 | 属性 | 时长 | 缓动 |
|---|---|---|---|
| 视频轨道切换 | `transform: translate3d` | `--dur-stage` | `--ease-out` |
| 滑动未达阈值回弹 | `transform` | `--dur-base` | `--ease-spring` |
| 背景交叉淡入 | `background-image`, `opacity` | `--dur-backdrop` | `--ease-inout` |
| 控制条淡入/淡出 | `opacity` | `--dur-base` | `--ease-out` |
| Dialog 进入 | `opacity` + `transform: translateY(8px) scale(.98)` | `--dur-slow` | `--ease-out` |
| Dialog 退出 | 同上反向 | `--dur-fast` | `--ease-in` |
| Toast 进出 | `opacity` + `translateX(8px)` | `--dur-base` | `--ease-out` |
| 按钮 hover 背景 | `background-color` | `--dur-instant` | `--ease-out` |
| 背景交叉淡入 | `background-image` | `--dur-backdrop` | `--ease-inout` |
| 骨架 shimmer | `background-position` | 1.6s | `linear`（循环） |
| 全屏切换 | 无手动动画 | — | 用 Fullscreen API 原生 |

**全局规则**

```css
@media (prefers-reduced-motion: reduce) {
  *, *::before, *::after {
    animation-duration: 0.01ms !important;
    animation-iteration-count: 1 !important;
    transition-duration: 0.01ms !important;
  }
  /* 骨架屏保留，改为静态占位 */
  .skeleton { animation: none; background: var(--bg-inset); }
}
```

---

## 8. 图标

- 唯一图标源：**Lucide**。
- 尺寸档：`14`（内联文字旁） / `18`（默认，按钮内） / `20`（导航） / `28`（空状态）。
- 描边恒定 `stroke-width: 1.75`。**不允许**在同一视图混用 1.5 和 2。
- 颜色只继承 `currentColor`，禁止给图标单独上色（除状态图标用对应 state 色）。
- **禁止 emoji 当图标**、禁止混入其它图标库、禁止用 `<img src="*.svg">` 绕过描边一致性。

---

## 9. 组件规范

### Button

| 变体 | 背景 | 文字 | 边框 | hover |
|---|---|---|---|---|
| `primary` | `--accent` | `--text-inverse` | 无 | `--accent-hover` |
| `secondary` | `rgba(255,255,255,.055)` | `--text-primary` | `1px --line-default` | 背景 → `.09` |
| `ghost` | 透明 | `--text-secondary` | 无 | 背景 → `.05`，文字 → primary |
| `danger` | `--danger-soft` | `--state-danger` | `1px rgba(226,88,91,.25)` | 背景 → `rgba(226,88,91,.18)` |

尺寸：`sm` h30 / `md` h36 / `lg` h44。横向 padding 14px（sm 10px，lg 18px）。圆角 `--radius-sm`。字重 500，字号 `--fs-sm`（lg 用 `--fs-body`）。

按下态统一 `transform: scale(0.985)` + `--dur-fast`。

禁用：`opacity: .38`，`pointer-events: none`。

### IconButton

h/w `36px`，圆角 `--radius-sm`，hover `--bg-hover`，active `--bg-active`。图标 18px。

### Input / Select

h38，`--bg-inset`，`1px --line-default`，圆角 `--radius-sm`，padding `0 12px`，字号 `--fs-sm`。

聚焦：`border-color: var(--line-focus)` + `box-shadow: var(--glow-focus)`。

placeholder：`--text-tertiary`。

**不用** 浮动 label——用上方 12px 的 `--fs-micro` 标签 + 4px 间距。

### Panel

`--bg-raised`，`1px --line-subtle`，`--radius-lg`，padding `--pad-panel`。**无阴影。**

### Dialog

最大宽 480（表单）/ 640（信息），`--bg-overlay`，`--radius-xl`，`--shadow-3`，padding 24。遮罩 `--overlay` + `backdrop-filter: blur(8px)`。

进入：`translateY(8px) scale(.98)` → 归位，`--dur-slow` / `--ease-out`。

### Menu（轻量弹出）

宽 200–260，`--bg-float`，`--radius-md`，`--shadow-2`，padding 4。项高 34，padding `0 10px`，圆角 `--radius-xs`，hover `--bg-hover`。危险项文字用 `--state-danger`。分隔线 `1px --line-subtle`，上下 4px margin。

### Toast

`--bg-float`，`--radius-md`，`--shadow-2`，`1px --line-subtle`，padding `12px 14px`，最大宽 380。左侧 16px 状态图标 + 文字。最多同时 3 条，4s 自动消失，hover 暂停计时。

位置：桌面右下（距边 24px，距底 72px 避开 Dock）；移动顶部（距顶 12px，避开状态栏）。

### Badge

h20，padding `0 7px`，`--radius-xs`，字号 `--fs-micro`，字重 500，`text-transform: uppercase`。

变体：`neutral`（`--bg-hover` + `--text-secondary`）、`accent`（`--accent-soft` + `--accent`）、`success`、`warn`、`danger`、`muted`。

**播放状态徽标**：`可播放` → success；`需转换` → warn；`文件丢失` → danger；`生成中` → muted + 3px 转圈。

### Skeleton

`background: linear-gradient(100deg, #0E0E11 30%, #151519 50%, #0E0E11 70%)`，`background-size: 220% 100%`，1.6s linear 循环。**对比度极低**——亮的扫光是廉价感的标志。

### EmptyState

居中，最大宽 420。图标 28px（`--text-tertiary`）+ `--sp-4` + `--fs-display`（衬线）标题 + `--sp-2` + `--fs-sm` 说明（`--text-tertiary`，最多两行）+ `--sp-6` + 主操作按钮。

### ErrorState

同上结构，但图标容器为 `--danger-soft` 底 + 40px 圆，图标 `--state-danger`。说明区必须包含：**发生了什么** + **可以怎么做**。禁止只写「出错了」。

### Slider（进度条 / 音量）

轨道 3px，`rgba(255,255,255,.16)`；已播放段 `--accent`；thumb 12px 圆形 `--text-primary`，hover 增至 14px，active 加 `--glow-focus`。

拖动时轨道高度增至 5px（`--dur-fast`）。

### Progress（扫描进度）

3px，圆角 `--radius-full`，`--accent`。**必须**同时显示文字百分比（等宽字体），因为细条无法精确读数。

### VideoCard（微型舞台）

仓库页的核心视觉元素。**它不是一张"裁切过的图"，而是一个缩小版的播放页舞台。**

```css
.video-card {
  aspect-ratio: 3 / 4;
  position: relative;
  overflow: hidden;
  border-radius: var(--radius-md);           /* 12px */
  background: var(--cover) center / cover no-repeat;
}
.video-card::before {                        /* 背景：同图模糊，压暗，铺满留白 */
  content: "";
  position: absolute; inset: -10%;
  background: inherit;
  filter: blur(18px) brightness(0.42) saturate(1.2);
  transform: scale(1.1);
}
.video-card > img {                          /* 前景：完整可见 */
  position: relative; z-index: 1;
  width: 100%; height: 100%;
  object-fit: contain;
}
```

| 元素 | 规范 |
|---|---|
| 标签（标题） | `--fs-h3`(17px) 在 T0/T1，`--fs-sm`(13.5px) 在 T2+；最多两行，`-webkit-line-clamp: 2` |
| 元数据行 | `--fs-micro` + mono，`--text-tertiary` |
| 时长角标 | 右下角，8px 内距，mono，叠一层 `--scrim-strong` 圆角 4px |
| 状态徽标 | 左上角，仅在 `missing` / `failed` / `no_browser` 时出现 |
| hover | `transform: scale(1.02)` + 缩略图内部 `scale(1.03)`，320ms。**不做遮罩变暗** |
| 选中态 | `--accent` 2px outline + `--accent-soft` 覆盖层，`outline-offset: -2px` |

**细节来源见 [06 §7.2](06-layout.md)。** 那份 CSS 与本节必须保持一致；本节管视觉 token，06 管布局尺寸。

---

### NavShell（悬浮侧边导航）

侧边导航**不是**贴边的不透明条，而是一张浮在页面上的卡片：四周留白、圆角、柔和阴影。

```css
/* 外层只负责占位与留白 */
.nav-rail {
  flex: 0 0 var(--nav-w);
  padding: var(--nav-pad) 0 var(--nav-pad) var(--nav-pad);
  background: transparent;
  border: none;
}

/* 视觉全在内层 */
.nav-shell {
  position: sticky;
  top: var(--nav-pad);
  height: calc(100svh - var(--nav-pad) * 2);
  border-radius: var(--radius-xl);
  border: 1px solid rgb(255 255 255 / 0.07);
  background: rgb(16 16 19 / 0.58);
  backdrop-filter: blur(28px) saturate(1.15);
  box-shadow:
    0 24px 56px -28px rgb(0 0 0 / 0.92),   /* 远投影：把卡片从背景上托起来 */
    0 6px 18px -8px rgb(0 0 0 / 0.55),     /* 近投影：贴地的接触感 */
    inset 0 1px 0 rgb(255 255 255 / 0.05); /* 顶部高光：玻璃的上边缘 */
}
```

**三层阴影缺一不可**：只有远投影会飘、只有近投影会闷、没有内高光就不像玻璃。

**高度由内容决定，不撑满视口。** 撑满 + 三项菜单 = 空卡片，这是"模板感"最直接的来源。
`max-height: calc(100svh - var(--nav-pad) * 2)` 只在内容过长时生效（此时卡片内部滚动）。

卡片里必须装**真实数据**，不是装饰：

| 区域 | 内容 | 数据来源 |
|---|---|---|
| 品牌区 | 名称 + 一行副标题 | 静态 |
| 分组「浏览」 | 播放 / 仓库 / 设置，仓库右侧带视频总数 | `GET /api/system` → `db.videoCount` |
| 分组「最近播放」 | 最多 5 条：封面缩略图 26px + 标题 + 时长 | `GET /api/history?limit=5` |
| 底部状态 | 连接指示点 + 视频总数 + 处理中数量 + 封面占用 | `GET /api/system`、`GET /api/scan/status` |

刷新节奏：常规 30 秒；扫描进行中时状态改为 1.5 秒轮询，并把状态行换成「扫描中 · 已发现 N」。

**空的侧栏靠装饰填不满，只能靠数据。** 如果某个区域没有真实数据可用，宁可不要它。

| 档位 | `--nav-pad` | `--nav-gap` | `--nav-w` | 说明 |
|---|---|---|---|---|
| T3 | 12px | 12px | 84px | 图标轨，卡片实宽 60px |
| T4 | 20px | 14px | 236px | 卡片实宽 216px |
| T5 | 24px | 16px | 272px | 卡片实宽 248px |

**对齐规则**：`--stage-gutter-y` 必须等于 `--nav-pad`，否则舞台顶边和导航卡片顶边会错开几个像素，一眼能看出来。

---

## 10. 禁止清单（评审直接否决项）

| # | 禁止 | 为什么 |
|---|---|---|
| 1 | 纯 `#FFF` 文字 / 纯 `#000` 背景 | 廉价感第一来源 |
| 2 | 第二个强调色 | 破坏焦点唯一性 |
| 3 | 卡片上加渐变边框 / 彩色发光 | AI 模板标志性外观 |
| 4 | `box-shadow` 用在卡片、按钮、面板上 | 深度应来自色差 |
| 5 | 同屏 >3 种圆角 | 设计失控的外显 |
| 6 | 半透明矩形压住视频画面 | 用 scrim 渐变替代 |
| 7 | emoji 当图标 / 混用图标库 | 描边不统一 |
| 8 | 无限循环的装饰动画 | 抢注意力且耗电 |
| 9 | hover 只有 `scale(1.05)` | 必须有颜色/边框变化 |
| 10 | 中文标题用 `700/800` 字重 | 会糊 |
| 11 | `text-align: justify` | 中文字距畸形 |
| 12 | 页面级横向滚动条 | 对应文档 14 章硬性验收项 |
| 13 | 玻璃质感用在超过 2 个层级 | 本文档明令"禁止滥用" |
| 14 | 数值不用等宽字体 | 时长/大小跳动对齐错乱 |
| 15 | **卡片/缩略图用 `object-fit: cover` 裁切** | 内容兼容性优先：画面必须完整可见，留白由同帧模糊铺底（06 §7.2） |

---

## 11. Tailwind 接入

```css
/* src/styles/tokens.css —— 唯一来源，先于 tailwind 引入 */
@import "tailwindcss";

@theme {
  --color-void:      #050506;
  --color-base:      #08080A;
  --color-raised:    #0E0E11;
  --color-overlay:   #141418;
  --color-float:     #1A1A1F;
  --color-inset:     #0B0B0E;

  --color-fg:        #F2F0EC;
  --color-fg-dim:    #A8A5A0;
  --color-fg-mute:   #6E6B67;
  --color-fg-off:    #46443F;

  --color-line:      rgba(255,255,255,0.095);
  --color-line-soft: rgba(255,255,255,0.055);
  --color-line-hard: rgba(255,255,255,0.16);

  --color-accent:    #E8A33D;
  --color-accent-hi: #F2B455;
  --color-accent-lo: #D6902C;

  --color-ok:        #5FBF8A;
  --color-warn:      #E8A33D;
  --color-danger:    #E2585B;
  --color-info:      #6E9BE8;

  --radius-xs: 4px;
  --radius-sm: 8px;
  --radius-md: 12px;
  --radius-lg: 16px;
  --radius-xl: 22px;
  --radius-2xl: 28px;

  --font-sans: "Inter var", "Inter", -apple-system, "PingFang SC",
               "Microsoft YaHei UI", "Noto Sans SC", sans-serif;
  --font-mono: "JetBrains Mono", ui-monospace, Consolas, monospace;
  --font-display: "Instrument Serif", "Songti SC", serif;
}
```

**接入纪律**

- `tokens.css` 是唯一颜色/圆角/字体来源。组件里**禁止**出现十六进制字面量。
- Tailwind 只管布局工具类（flex/grid/gap/padding/position）；**颜色、圆角、字号一律走 token 变量**或语义 class。
- 禁止使用 Tailwind 的 `shadow-*`、`text-*`（颜色）、`bg-gradient-*` 默认值——它们的默认调色板与本设计系统不兼容。
- 自定义语义 class 集中在 `styles/semantic.css`（如 `.panel`、`.control`、`.scrim-bottom`、`.stage-backdrop`），由 `ui/` 组件消费，页面层不直接写。
