# Dideo for Android

Dideo 的原生 Android 客户端。手机与平板通用，连接你自己部署的 [Dideo](../README.md) 后端。

**不读取手机相册，不做预下载。** 它只是一个更好的观看入口。

---

## 需要的环境

| 项 | 要求 |
|---|---|
| Android | **12.0 (API 31)** 及以上 |
| 后端 | Dideo 0.1.2+（`/api/auth/login` 与 `_dideo._tcp` 广播） |
| 构建 | JDK 17、Android SDK 34、Gradle 8.7（wrapper 已自带） |

---

## 构建

```bash
cd android
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

首次构建会下载依赖，几分钟。`local.properties` 由 Android Studio 自动生成；
命令行构建时用环境变量：

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew assembleDebug
```

### 签名

仓库里**不含任何密钥**。`app/build.gradle.kts` 从 `android/keystore.properties` 读取：

```properties
storeFile=C:/my/dideo-release.jks
storePassword=****
keyAlias=dideo
keyPassword=****
```

文件不存在时 release 会退化为 debug 签名——clone 下来就能直接跑，但**不能用于分发**。

当前项目使用的签名指纹：

```
SHA-256  2A:00:B4:5B:6A:FF:79:77:F5:F4:CC:60:4A:CE:0A:74
         5B:EE:B5:1B:61:73:DC:F8:5F:4D:A7:66:DE:85:AE:2B
主题     CN=Dideo, O=Kucchi0001, C=CN
```

验证发布包：

```bash
apksigner verify --print-certs app-release.apk
```

**这个 keystore 一旦用于对外分发就不能更换** —— 签名不同的新版本在已装设备上会被系统拒绝。
密钥文件与密码必须离线备份，丢失后已安装的用户将永远无法更新。

### 测试

```bash
sh ./gradlew testDebugUnitTest
```

21 个单元测试，覆盖两个容易静默出错的纯函数：

**`normalizeServerUrl`** —— 地址归一化。这层不联网、不碰 Android，却决定了用户要打几个字。
写测试时抓到两个真 bug：

- `http://` 会被 `trimEnd("/")` 变成 `http:`，scheme 识别失效，最后拼出 `http://http:2400`
- IPv6 地址 `fe80::1` 被拼成 `http://fe80::1:2400:2400`，完全无法解析 ——
  mDNS 返回的地址经常是 IPv6，这条不是理论问题

**`formatTime` / `formatRatio` / `formatSize`** —— 直接出现在界面上的格式化。
抓到 KB 用 `%.0f` 丢精度（1.5 KB 显示成 2 KB）、以及比例容差过宽
（2.35 被吞成 21:9）。

---

## 连接服务器

开屏有两种方式：

**自动搜索**：走 mDNS（`_dideo._tcp`）。后端在启动时会广播。

> **Docker 默认 bridge 网络不转发组播**，所以用 Docker 部署时搜索通常搜不到。
> 这不是 bug，是 Docker 的网络模型决定的（实测：容器内发 6 次通告，宿主机收到 0 条）。
> 裸机部署或 `network_mode: host` 时可用。

**手动输入**：`192.168.1.10:2400`、`nas.local:2400`、`http://192.168.1.10:2400` 都能识别，
端口缺省 2400。连上后记住，下次启动直接进。

服务器配置了 `PVS_APP_PASSWORD` 时，会先一步要求输入口令。口令用 Cookie 会话，
只存在内存里，App 退出即失效。

---

## 界面

### 布局分档

| 档 | 依据 | 导航形态 | 紧凑档 |
|---|---|---|---|
| 手机竖屏 | 宽 < 840dp，高 ≥ 560dp | 顶部胶囊标签（浮层） | 否 |
| 手机横屏 | 宽 ≥ 840dp，高 < 560dp | 左侧悬浮岛 | **是** |
| 平板竖屏 | 宽 < 840dp，高 ≥ 560dp | 顶部胶囊标签（浮层） | 否 |
| 平板横屏 | 宽 ≥ 840dp，高 ≥ 560dp | 左侧悬浮岛 | 否 |

**两个判据是独立的，不能合并成一个开关**：

- `sideNav = 宽 ≥ 840dp` —— 够宽就放侧栏，把纵向空间全留给内容
- `compact = 高 < 560dp` —— 高不够就压缩页头与叠层，否则竖向元素会吃掉半屏

手机横屏（914×411dp）正好两个都为 true，不是巧合：**侧栏省的是宽度（对横屏看视频有利），compact 省的是高度**，各治各的病。

#### 竖屏：顶部胶囊标签

```
        ╭──────────────────────╮
        │ ▶ 播放   ▣ 仓库   ⚙ 设置 │   ← 距顶 12dp，半透明
        ╰──────────────────────╯
```

**浮层而非占位**。竖屏看 9:16 视频时上下本来就有黑边，标签落在黑边里不遮画面；如果让它参与布局，视频区会直接少 60dp。

半透明用的是**深底 + 中等透明度**（`Void` @ 0.66），不是「岛色 + 高透明度」——后者在亮色视频上会透出灰调，显脏。

#### 横屏：左侧悬浮岛

离左边缘 12dp、垂直居中偏上 24dp、不透明。侧栏宽度 68dp + 边距共占 92dp（屏宽 7.2%）。

偏上 24dp 的原因：严格居中时岛的底边圆角正好压住左下角「01 / 8」那一行，上移后让出这一行，整体观感仍是居中。

视频**全屏居中**，不被侧栏挤；叠层文字从 `navReserve`（92dp）之后开始。

### 长按拖动切换

顶部标签和侧栏都支持：**长按任意标签后左右（上下）拖动，拖动过程中不切换，只认松手时的落点**。

同一手势内可以反复来回调整——拖到「仓库」觉得不对，拖回「播放」再拖到「设置」，全程不松手。

| 状态 | 表现 |
|---|---|
| 长按成立（500ms） | 一次触觉反馈 |
| 拖动中 | 幽灵方块跟手；原激活项淡出；落点项提前变琥珀色 |
| 松手 | 落到 hoverIndex 并切换 |
| 取消 | 复位，不切换 |

实现用 `detectDragGesturesAfterLongPress`，它只在长按成立后夺取手势，**短按仍然穿给各标签的 clickable**，所以点击切换和拖动选择互不干扰。

### 播放页

竖向滑播。**UI 默认隐藏**，只剩画面：

| 时机 | UI |
|---|---|
| 播放中 | 隐藏 |
| 单击画面 | 暂停 + 显示 |
| 暂停中 | 常驻显示 |
| 恢复播放 | 2 秒后隐去 |
| 滑动切条 | 立即隐藏 |

三槽 ExoPlayer 池（`index % 3`），只换「超前」那一槽的媒体，切换不闪黑。

进度条支持拖动：拖动时暂停并实时 seek，显示精确到百分之一秒的时间提示；
松手后按拖动前的状态决定是否续播。ExoPlayer 的 `seekTo` 本身就是帧级定位。

### 仓库页

`GridCells.Adaptive(168.dp)`——手机 2 列、平板 4–5 列，宽度变了自动重排。
封面用 `ContentScale.Fit`，**永不裁切**，和 Web 版 `object-fit: contain` 一致。

---

## 与 Web 版的差异

| 能力 | Web | Android |
|---|---|---|
| 滑播 / 仓库 / 设置 | ✓ | ✓ |
| 多目录管理与扫描 | ✓ | ✗（留在 Web 端） |
| 服务器管理 | ✓ | ✗（App 只管连接） |
| 局域网自动发现 | ✗ | ✓（mDNS） |
| 长按拖动切换标签 | ✗ | ✓ |
| 后台播放 / 通知栏 | ✗ | 未实现 |

手机上不该管服务器的目录与扫描，所以那部分刻意不做。

---

## 项目结构

```
android/
├─ app/src/main/java/io/github/kucchi0001/dideo/
│  ├─ DideoApp.kt              手动持有依赖 + Coil ImageLoader 配置 + onTrimMemory
│  ├─ MainActivity.kt          edge-to-edge 全屏
│  ├─ data/
│  │  ├─ ServerStore.kt        记住服务器（DataStore）
│  │  ├─ PrefsStore.kt         播放偏好（DataStore）
│  │  ├─ discovery/            mDNS 发现（NsdManager）
│  │  └─ remote/               OkHttp + kotlinx.serialization
│  ├─ player/
│  │  ├─ PlayerPool.kt         三槽 ExoPlayer 池 + trimTo 预加载策略
│  │  └─ VideoSurface.kt       PlayerView 的 Compose 包装
│  └─ ui/
│     ├─ theme/                复刻 tokens.css 的颜色与圆角
│     ├─ StreamShell.kt        导航壳：顶部标签 / 左侧栏 + 长按拖动
│     ├─ connect/              连接页与口令
│     ├─ stream/               播放页
│     ├─ library/              仓库页
│     ├─ settings/             设置页
│     └─ widget/
│        ├─ Island.kt          悬浮岛的统一外观（阴影/内高光/半透明）
│        ├─ PageHeader.kt      页面尺寸常量 + 统一页头
│        └─ PlaybackBar.kt     自绘进度条
├─ app/src/test/java/…/        29 个单元测试
└─ scripts/
   ├─ make-icons.py            从品牌图生成 launcher 图标
   ├─ make-brand.py            生成界面用的品牌图（各密度）
   └─ android-verify-flash.ps1 切条闪现检测（抓图人工判断）
```

### 设计 token 同步

`ui/theme/Color.kt` 里的颜色、圆角、动效时长，绝大部分对应
`frontend/src/styles/tokens.css`。**改一处要记得改另一处**，两个端应该是同一个产品。

有一处是 Android 独有的：`DideoColors.Island`（`#1B1B23`）。Web 的悬浮导航靠
`--nav-gap` 的留白建立层次，Android 侧栏是不透明的，需要一个比页面亮一档的
专用底色，暗色主题下投影几乎不可见（黑上叠黑），层次只能靠亮度差。

---

## 已知限制

- 只支持 Android 12+，ARM 与 x86 均可（纯 Kotlin，无 native 依赖）
- Docker bridge 网络下局域网搜索不可用，需要手动输入
- 未实现后台播放与通知栏控制
- 竖屏的胶囊标签在 411dp（Pixel 8 一类）下未实测，只在 800dp 平板上验证过
- `keystore.properties` 与 `.jks` 不在仓库里，clone 后需要自行配置才能构建签名版
  （不配置也能构建，只是退回 debug 签名）

---

## 许可证

MIT，与主项目一致。图标资产来自 `frontend/public/brand/`。
