from __future__ import annotations

import json
import shutil
import subprocess
from dataclasses import dataclass
from pathlib import Path

FFPROBE = shutil.which("ffprobe") or "ffprobe"

# 判定表写死在这里，附依据。不做运行时探测式猜测——服务端要给出稳定结论。
CONTAINERS_OK = ("mp4", "mov", "webm", "m4v")
VCODECS_OK = ("h264", "vp8", "vp9", "av1")

PLAYABLE_UNKNOWN = 0
PLAYABLE_YES = 1
PLAYABLE_NO_BROWSER = 2
PLAYABLE_TRANSCODED = 3


@dataclass(slots=True)
class ProbeResult:
    ok: bool
    duration: float | None = None
    width: int | None = None
    height: int | None = None
    fps: float | None = None
    bitrate: int | None = None
    container: str | None = None
    vcodec: str | None = None
    acodec: str | None = None
    playable: int = PLAYABLE_UNKNOWN
    error: str | None = None
    timed_out: bool = False


def _pick_video_stream(streams: list[dict]) -> dict | None:
    for s in streams:
        if s.get("codec_type") == "video":
            # 跳过封面图之类的 attached_pic
            if (s.get("disposition") or {}).get("attached_pic") == 1:
                continue
            return s
    return None


def _pick_audio_stream(streams: list[dict]) -> dict | None:
    for s in streams:
        if s.get("codec_type") == "audio":
            return s
    return None


def _rotation(video: dict) -> int:
    """
    iPhone 竖拍的 MP4 常带 rotate=90，原始 width×height 是横向的。
    不归一化的话，前端拿到的是错的 aspectRatio。
    """
    for side in video.get("side_data_list") or []:
        if "rotation" in side:
            try:
                return int(float(side["rotation"]))
            except (TypeError, ValueError):
                continue
    tags = video.get("tags") or {}
    if "rotate" in tags:
        try:
            return int(float(tags["rotate"]))
        except (TypeError, ValueError):
            pass
    return 0


def _parse_fps(raw: str | None) -> float | None:
    if not raw or "/" not in raw:
        return None
    num, _, den = raw.partition("/")
    try:
        n, d = float(num), float(den)
    except ValueError:
        return None
    if d == 0:
        return None
    value = n / d
    return round(value, 3) if 0 < value < 1000 else None


def _classify(container: str | None, vcodec: str | None) -> int:
    if not container or not vcodec:
        return PLAYABLE_UNKNOWN
    c = container.lower()
    v = vcodec.lower()

    if c in CONTAINERS_OK and v in VCODECS_OK:
        return PLAYABLE_YES

    if c in ("mp4", "mov") and v == "hevc":
        # Safari 能播，Chrome 多数不行 —— 按保守判定打「需转换」
        return PLAYABLE_NO_BROWSER

    return PLAYABLE_NO_BROWSER


def probe(path: Path, timeout: float = 15.0) -> ProbeResult:
    cmd = [
        FFPROBE,
        "-v",
        "error",
        "-print_format",
        "json",
        "-show_format",
        "-show_streams",
        # 默认各 5MB：4K 文件与网络存储要读几十 MB 才出结论。
        # 降到 2MB 足够判定容器、编码、时长、分辨率。
        "-analyzeduration",
        "2000000",
        "-probesize",
        "2000000",
        "--",
        str(path),
    ]
    try:
        proc = subprocess.run(cmd, capture_output=True, timeout=timeout, check=False)
    except subprocess.TimeoutExpired:
        return ProbeResult(ok=False, error="timeout", timed_out=True)
    except OSError as exc:
        return ProbeResult(ok=False, error=f"spawn failed: {exc}")

    if proc.returncode != 0:
        detail = (proc.stderr or b"").decode("utf-8", "replace").strip().splitlines()
        return ProbeResult(ok=False, error=detail[0][:200] if detail else f"exit {proc.returncode}")

    try:
        info = json.loads(proc.stdout.decode("utf-8", "replace") or "{}")
    except json.JSONDecodeError:
        return ProbeResult(ok=False, error="ffprobe output is not JSON")

    fmt = info.get("format") or {}
    streams = info.get("streams") or []
    video = _pick_video_stream(streams)
    audio = _pick_audio_stream(streams)

    raw_container = (fmt.get("format_name") or "").lower()
    if "mp4" in raw_container or "mov" in raw_container:
        container = "mp4" if "mp4" in raw_container else "mov"
    elif "webm" in raw_container:
        container = "webm"
    elif "matroska" in raw_container:
        container = "mkv"
    elif "avi" in raw_container:
        container = "avi"
    else:
        container = raw_container.split(",")[0] if raw_container else None

    duration: float | None = None
    for candidate in (fmt.get("duration"), (video or {}).get("duration")):
        try:
            value = float(candidate)
        except (TypeError, ValueError):
            continue
        if value > 0:
            duration = round(value, 3)
            break

    width = height = None
    if video is not None:
        try:
            width = int(video.get("width") or 0) or None
            height = int(video.get("height") or 0) or None
        except (TypeError, ValueError):
            width = height = None
        if width and height and abs(_rotation(video)) % 180 == 90:
            width, height = height, width

    bitrate: int | None = None
    try:
        bitrate = int(fmt.get("bit_rate")) if fmt.get("bit_rate") else None
    except (TypeError, ValueError):
        bitrate = None

    vcodec = (video or {}).get("codec_name")
    acodec = (audio or {}).get("codec_name")

    return ProbeResult(
        ok=True,
        duration=duration,
        width=width,
        height=height,
        fps=_parse_fps((video or {}).get("avg_frame_rate")),
        bitrate=bitrate,
        container=container,
        vcodec=vcodec,
        acodec=acodec,
        playable=_classify(container, vcodec),
    )
