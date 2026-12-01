"""在容器里探测各下载源的可达性与速度，用来决定 Dockerfile 走哪条路。"""
import time
import urllib.request

TARGETS = [
    ("apt 阿里云", "https://mirrors.aliyun.com/debian/dists/bookworm/InRelease"),
    ("apt 清华", "https://mirrors.tuna.tsinghua.edu.cn/debian/dists/bookworm/InRelease"),
    ("apt 中科大", "https://mirrors.ustc.edu.cn/debian/dists/bookworm/InRelease"),
    ("ghproxy.net", "https://ghproxy.net/https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/ffmpeg-master-latest-linux64-gpl.tar.xz"),
    ("ghfast.top", "https://ghfast.top/https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/ffmpeg-master-latest-linux64-gpl.tar.xz"),
    ("gh-proxy.com", "https://gh-proxy.com/https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/ffmpeg-master-latest-linux64-gpl.tar.xz"),
    ("hf-mirror", "https://hf-mirror.com"),
    ("debian 官方", "https://deb.debian.org/debian/dists/bookworm/InRelease"),
]

for label, url in TARGETS:
    start = time.time()
    try:
        req = urllib.request.Request(url, method="HEAD")
        with urllib.request.urlopen(req, timeout=12) as resp:
            elapsed = time.time() - start
            size = resp.headers.get("content-length") or "?"
            print(f"OK    {label:12} {resp.status}  {elapsed:5.2f}s  len={size}")
    except Exception as exc:  # noqa: BLE001
        elapsed = time.time() - start
        print(f"FAIL  {label:12} {elapsed:5.2f}s  {type(exc).__name__}: {str(exc)[:60]}")
