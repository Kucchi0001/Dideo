# 第三方组件与许可证

Dideo 自身以 [MIT](LICENSE) 发布。它依赖下列第三方组件。

**本文档随镜像分发**（容器内路径 `/app/THIRD-PARTY-NOTICES.md`）。

---

## 一、随镜像分发的二进制

### FFmpeg — LGPL-3.0-or-later

这是本项目中**唯一**的 copyleft 依赖，需要特别注意。

| 项 | 值 |
|---|---|
| 构建来源 | [BtbN/FFmpeg-Builds](https://github.com/BtbN/FFmpeg-Builds) |
| 包名 | `ffmpeg-master-latest-linux64-lgpl.tar.xz`（arm64 对应 `linuxarm64-lgpl`） |
| 配置标志 | `--enable-version3`（**无** `--enable-gpl`） |
| 许可证 | **LGPL v3 or later** |
| 镜像内路径 | `/usr/local/bin/ffmpeg`、`/usr/local/bin/ffprobe` |
| 调用方式 | 子进程命令行（`subprocess`），**未链接**任何 FFmpeg 库 |

**为什么是 LGPL 而不是 GPL**

Dideo 只用 FFmpeg 做两件事：`ffprobe` 读元信息、`ffmpeg` 抽一帧转 WebP 封面。两者都不需要 x264 / x265 / libxvid 等 GPL 编码器。镜像早期版本用过 BtbN 的 `-gpl` 构建，那会把 GPLv3 的二进制打进分发包，牵连整个镜像的许可；换成 `-lgpl` 后：

- 许可风险消失（LGPL 允许与 MIT 代码共存）
- 镜像从 745 MB 降到 659 MB
- 所需能力全部保留（libwebp 编码、h264 解码均验证过）

**LGPL 合规义务（分发含 FFmpeg 的镜像时）**

1. 附上 LGPL 许可证全文 —— 见下方「许可证全文位置」
2. 提供对应源代码的获取方式 —— BtbN 的构建可从
   <https://github.com/BtbN/FFmpeg-Builds> 获取构建脚本，
   FFmpeg 源码见 <https://ffmpeg.org/download.html>
   对应的精确版本号可用 `ffmpeg -version` 查看（首行含 `N-xxxxx-g<hash>`）
3. 允许用户替换该库 —— 本项目中 FFmpeg 是**独立可执行文件**而非链接库，
   用户可直接替换 `/usr/local/bin/ffmpeg` 为任意自编译版本，符合 LGPL 的替换要求

**许可证全文**：<https://www.gnu.org/licenses/lgpl-3.0.html>

### Python 3.12 运行时 — PSF-2.0

来自官方 `python:3.12-slim` 镜像。许可证全文见
<https://docs.python.org/3/license.html>。

### Debian slim 基础镜像

`python:3.12-slim` 基于 Debian，包含若干系统库（glibc、libstdc++ 等），
各自遵循其原有许可证（LGPL-2.1+、GPL-3.0-with-GCC-exception 等）。
详见 <https://www.debian.org/legal/licenses/>。

---

## 二、后端 Python 依赖

| 包 | 版本 | 许可证 | 项目地址 |
|---|---|---|---|
| fastapi | 0.165.0 | MIT | https://github.com/fastapi/fastapi |
| uvicorn | 0.55.0 | BSD-3-Clause | https://github.com/encode/uvicorn |
| pydantic-settings | 2.7.0 | MIT | https://github.com/pydantic/pydantic-settings |
| itsdangerous | 2.2.0 | BSD-3-Clause | https://github.com/pallets/itsdangerous |
| python-multipart | 0.0.20 | Apache-2.0 | https://github.com/Kludex/python-multipart |

传递依赖（由上述包引入，未在 requirements.txt 中固定）同样为其上游许可证，
主要是 MIT / BSD / Apache-2.0 系。

---

## 三、前端依赖

### 进入构建产物的（`dependencies`）

| 包 | 版本 | 许可证 | 项目地址 |
|---|---|---|---|
| react | 19.3.1 | MIT | https://github.com/facebook/react |
| react-dom | 19.3.1 | MIT | https://github.com/facebook/react |
| react-router-dom | 7.18.7 | MIT | https://github.com/remix-run/react-router |
| @tanstack/react-query | 5.108.4 | MIT | https://github.com/TanStack/query |
| clsx | 2.1.1 | MIT | https://github.com/lukeed/clsx |
| lucide-react | 0.468.0 | **ISC** | https://github.com/lucide-icons/lucide |
| tailwind-merge | 2.6.2 | MIT | https://github.com/dcastil/tailwind-merge |
| zustand | 5.1.0 | MIT | https://github.com/pmndrs/zustand |

### 仅用于构建 / 测试的（`devDependencies`）

| 包 | 版本 | 许可证 |
|---|---|---|
| vite | 6.4.6 | MIT |
| typescript | 5.9.3 | Apache-2.0 |
| tailwindcss | 4.3.5 | MIT |
| @tailwindcss/vite | 4.3.5 | MIT |
| @vitejs/plugin-react | 4.7.0 | MIT |
| puppeteer-core | 25.19.0 | Apache-2.0 |
| @types/node、@types/react、@types/react-dom | — | MIT |

`devDependencies` 不进入最终镜像，此处列出仅为源码仓库的完整性。

---

## 四、Android 客户端

Android 端是独立构建的 APK，不随镜像分发，但同样是本项目的组成部分，依赖清单在此声明。

### 进入 APK 的运行时依赖

| 包 | 版本 | 许可证 | 项目地址 |
|---|---|---|---|
| androidX core-ktx | 1.13.1 | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| androidX activity-compose | 1.9.2 | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| androidX lifecycle (runtime-ktx / viewmodel-compose / runtime-compose) | 2.8.6 | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| androidX navigation-compose | 2.8.2 | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| androidX datastore-preferences | 1.1.1 | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| **androidX Media3**（exoplayer / datasource-okhttp / ui） | 1.4.1 | **Apache-2.0** | https://github.com/androidx/media |
| Jetpack Compose（BOM 2024.09.03：ui / ui-graphics / material3 / material-icons-extended） | 1.7.x | Apache-2.0 | https://developer.android.com/jetpack/compose |
| Kotlin Standard Library | 2.0.21 | Apache-2.0 | https://github.com/JetBrains/kotlin |
| kotlinx-coroutines-android | 1.9.0 | Apache-2.0 | https://github.com/Kotlin/kotlinx.coroutines |
| kotlinx-serialization-json | 1.7.3 | Apache-2.0 | https://github.com/Kotlin/kotlinx.serialization |
| OkHttp（okhttp / logging-interceptor） | 4.12.0 | Apache-2.0 | https://github.com/square/okhttp |
| **Coil**（coil-compose） | 2.7.0 | **Apache-2.0** | https://github.com/coil-kt/coil |

### 仅构建期使用

| 包 | 版本 | 许可证 |
|---|---|---|
| Android Gradle Plugin | 8.6.1 | Apache-2.0 |
| Kotlin Compose Compiler Plugin | 2.0.21 | Apache-2.0 |
| JUnit | 4.13.2 | EPL-1.0 |

### 关于 Media3 / ExoPlayer

Media3 是 AndroidX 的媒体播放库，Apache-2.0 许可，随 APK 以**库**的形式链接（不是独立可执行文件）。这与后端使用 LGPL 构建的 FFmpeg（独立二进制、子进程调用）是两种不同的分发形态，两者互不影响。

Android 端**不包含** FFmpeg —— 视频解码全部交给设备自带的系统解码器（MediaCodec），因此 APK 只有约 65 MB（debug）/ 更小的 release 体积。

### 图标字体

Material Icons（`material-icons-extended`）以矢量资源形式随 Compose 一起打包，Apache-2.0。
---

## 五、字体

**没有内嵌任何字体。** 界面使用操作系统自带的系统字体栈
（`-apple-system`、`Segoe UI`、`Noto Sans CJK` 等），
字体文件不随本项目分发，因此不涉及字体授权。

等宽字体同理，使用系统 `ui-monospace` 栈。

---

## 六、图标与品牌资产

- **界面图标**：lucide-react（ISC）。图标本身与代码同为 ISC。
- **项目 Logo**：`frontend/public/brand/` 下的 Dideo 图标为本项目自有资产，
  随本项目以 MIT 发布。

---

## 七、如何重新生成这份清单

前端依赖的许可证字段直接从 `node_modules/*/package.json` 读取：

```bash
cd frontend
node -e "
const names = Object.keys(require('./package.json').dependencies);
for (const n of names) {
  const p = require('./node_modules/' + n + '/package.json');
  console.log(n.padEnd(28), (p.license || '?').padEnd(16), p.version);
}
"
```

后端：

```bash
pip install pip-licenses
pip-licenses --format=markdown --with-urls
```

FFmpeg 的实际构建标志：

```bash
docker run --rm --entrypoint ffmpeg dideo:0.1.3 -hide_banner -buildconf
```

---

## 八、如果发现遗漏

本项目以合规为先。若你发现上述清单有遗漏或描述有误，请提交 issue。