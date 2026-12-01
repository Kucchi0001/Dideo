# syntax=docker/dockerfile:1
# ─────────────────────────────────────────────────────────────
# Personal Video Stream
#
# 体积实测记录（同一份代码，只换 ffmpeg 的获取方式）：
#   Debian 包 ffmpeg              → 865 MB   （拖进 200+ 个 codec 共享库）
#   BtbN 静态 ffmpeg (GPL)        → 744 MB
#   BtbN 静态 ffmpeg (LGPL)       → 采用（许可清洁，且本项目的用法不需要 GPL 组件）
#   静态 + strip                  → 744 MB   （本身就没有调试符号）
#   BtbN shared 构建              → 1.12 GB  （lib 目录 670MB，更糟）
#
# 结论：静态二进制把 codec 内联，虽然每个 172MB，但两个加起来仍比
# Debian 的库集合小，也比 shared 构建干净。
#
# 网络适配：
#   - 下载走多源回退：先国内 GitHub 代理，失败再直连
#   - 运行阶段完全不装 apt 包，信号转发交给 compose 的 init: true
#   - pip 源可用 --build-arg PIP_INDEX_URL 覆盖
#
# 例：
#   docker build --build-arg PIP_INDEX_URL=https://pypi.tuna.tsinghua.edu.cn/simple .
# ─────────────────────────────────────────────────────────────

ARG PIP_INDEX_URL=https://pypi.org/simple


# ── 阶段 1：前端构建 ──────────────────────────────────────────
FROM node:22-bookworm-slim AS fe

WORKDIR /fe

# 用 npm 而不是 pnpm：构建环境里 pnpm 会把「被忽略的 build scripts」
# （esbuild）当成硬错误 ERR_PNPM_IGNORED_BUILDS 直接退出。
COPY frontend/package.json ./
RUN npm install --no-audit --no-fund

COPY frontend/ ./
RUN npm run build


# ── 阶段 2：取静态 ffmpeg ────────────────────────────────────
# 不用 apt 装 ffmpeg，也不依赖 apt 源可达。
FROM python:3.12-slim AS ffmpeg-bin

ARG TARGETARCH=amd64
ARG FFMPEG_PROXY=https://gh-proxy.com/

RUN TARGETARCH="${TARGETARCH}" FFMPEG_PROXY="${FFMPEG_PROXY}" python - <<'PY'
import os, shutil, sys, tarfile, urllib.request

arch = os.environ.get("TARGETARCH", "amd64")
# 用 LGPL 构建而非 GPL：本项目只用 ffmpeg 抽封面（libwebp）和 ffprobe 读元信息，
# 不需要 x264/x265 等 GPL 编码器。分发 GPL 二进制会牵扯整个镜像的许可，
# LGPL 则可以和 MIT 的应用代码共存。详见 THIRD-PARTY-NOTICES.md。
pkg = {
    "amd64": "ffmpeg-master-latest-linux64-lgpl.tar.xz",
    "arm64": "ffmpeg-master-latest-linuxarm64-lgpl.tar.xz",
}.get(arch)
if pkg is None:
    sys.exit(f"unsupported arch: {arch}")

github = "https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/" + pkg
proxy = os.environ.get("FFMPEG_PROXY", "").rstrip("/")

# 顺序：先代理（受限网络下唯一可达），再直连（境外环境更快）
candidates = ([f"{proxy}/{github}"] if proxy else []) + [github]

last_error = None
for url in candidates:
    try:
        print(f"[ffmpeg] trying {url}", flush=True)
        urllib.request.urlretrieve(url, "/tmp/ff.tar.xz")
        size = os.path.getsize("/tmp/ff.tar.xz")
        if size < 10 * 1024 * 1024:
            raise RuntimeError(f"suspiciously small download: {size} bytes")
        print(f"[ffmpeg] got {size / 1048576:.1f} MB", flush=True)
        break
    except Exception as exc:  # noqa: BLE001
        last_error = exc
        print(f"[ffmpeg] failed: {type(exc).__name__}: {exc}", flush=True)
        try:
            os.remove("/tmp/ff.tar.xz")
        except OSError:
            pass
else:
    sys.exit(f"所有下载源都失败，最后一个错误: {last_error}")

with tarfile.open("/tmp/ff.tar.xz") as tar:
    tar.extractall("/tmp/extract")
os.remove("/tmp/ff.tar.xz")

os.makedirs("/ff", exist_ok=True)
found = 0
for root, _dirs, files in os.walk("/tmp/extract"):
    if os.path.basename(root) == "bin" and "ffmpeg" in files and "ffprobe" in files:
        for name in ("ffmpeg", "ffprobe"):
            dest = os.path.join("/ff", name)
            shutil.copy2(os.path.join(root, name), dest)
            os.chmod(dest, 0o755)
            found += 1
        break
if found != 2:
    sys.exit("压缩包里没找到 ffmpeg / ffprobe")
print("[ffmpeg] extracted:", sorted(os.listdir("/ff")), flush=True)
PY

RUN set -eux; \
    /ff/ffmpeg -version | head -1; \
    /ff/ffprobe -version | head -1; \
    ls -lh /ff


# ── 阶段 3：运行时 ──────────────────────────────────────────
FROM python:3.12-slim AS runtime

ARG PIP_INDEX_URL

ENV PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1 \
    PIP_NO_CACHE_DIR=1 \
    PVS_DATA_DIR=/data \
    PVS_VIDEO_ROOTS=/videos \
    PVS_STATIC_DIR=/app/static

# 静态二进制不依赖任何系统库，直接落到 PATH 上
COPY --from=ffmpeg-bin /ff/ffmpeg /usr/local/bin/ffmpeg
COPY --from=ffmpeg-bin /ff/ffprobe /usr/local/bin/ffprobe

WORKDIR /app

COPY backend/requirements.txt ./
RUN pip install --index-url "${PIP_INDEX_URL}" -r requirements.txt

COPY backend/app ./app
COPY --from=fe /fe/dist ./static
# 随镜像分发第三方许可证声明（LGPL 的 FFmpeg 是硬性要求）
COPY LICENSE THIRD-PARTY-NOTICES.md ./

RUN mkdir -p /data/db /data/covers /data/cache/transcodes /data/config /data/logs

EXPOSE 8000

CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000", "--no-server-header"]
