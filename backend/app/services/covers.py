from __future__ import annotations

import hashlib
import os
import shutil
import subprocess
from pathlib import Path

from app.services.prefs import media_prefs

FFMPEG = shutil.which("ffmpeg") or "ffmpeg"


def cover_key(rel_path: str, size: int, mtime_ns: int) -> str:
    """文件未变则键不变 → 永不重生成。单产物，无 thumb/poster 之分。"""
    raw = f"{rel_path}|{size}|{mtime_ns}".encode("utf-8")
    return hashlib.sha1(raw).hexdigest()[:16]


def cover_time(duration: float | None, percent: float, cap: float) -> float:
    """避开 0 秒的黑场——片头黑屏是封面全黑最常见的原因。"""
    if not duration or duration <= 1.0:
        return 0.0
    return min(max(duration * percent, 1.0), cap)


def _ffmpeg_scale(long_edge: int) -> str:
    # 宽大于高时把宽固定，否则把高固定；-2 保证偶数且保持原始比例。
    # 注意：这里永远不含 crop —— 封面是原始比例，永不裁切。
    return (
        f"scale='if(gt(iw,ih),{long_edge},-2)':'if(gt(iw,ih),-2,{long_edge})'"
    )


def _run(src: Path, dest: Path, at: float, long_edge: int, quality: int, threads: int) -> bool:
    dest.parent.mkdir(parents=True, exist_ok=True)
    tmp = dest.with_suffix(".part.webp")
    cmd = [
        FFMPEG,
        "-loglevel",
        "error",
        "-ss",
        f"{at:.3f}",  # ★ 必须在 -i 之前：input seeking 走关键帧，毫秒级
        "-i",
        str(src),
        "-frames:v",
        "1",
        "-an",
        "-vf",
        _ffmpeg_scale(long_edge),
        "-c:v",
        "libwebp",
        "-quality",
        str(quality),
        "-compression_level",
        "4",
        "-threads",
        str(max(1, threads)),
        "-y",
        str(tmp),
    ]
    try:
        proc = subprocess.run(cmd, capture_output=True, timeout=60, check=False)
    except (subprocess.TimeoutExpired, OSError):
        tmp.unlink(missing_ok=True)
        return False

    if proc.returncode != 0 or not tmp.exists() or tmp.stat().st_size == 0:
        tmp.unlink(missing_ok=True)
        return False

    os.replace(tmp, dest)
    return True


def make_cover(
    src: Path,
    dest: Path,
    duration: float | None,
    threads: int = 1,
) -> tuple[bool, str | None]:
    """
    生成唯一产物：原始比例、长边 720 的 WebP。
    返回 (成功, 错误信息)。
    """
    media = media_prefs()
    long_edge = int(media.get("coverLongEdge") or 720)
    quality = int(media.get("coverQuality") or 75)

    at = cover_time(
        duration,
        float(media.get("coverTimePercent") or 0.12),
        float(media.get("coverTimeFixed") or 30.0) if media.get("coverTimeStrategy") == "fixed" else 30.0,
    )
    if _run(src, dest, at, long_edge, quality, threads):
        # 纯黑封面通常只有 800–1100 字节；低于 1.2 KB 判定为可疑，换到 35% 处再取一次
        if dest.stat().st_size < 1200 and duration and duration > 2:
            retry = _run(
                src, dest, min(duration * 0.35, duration - 0.2), long_edge, quality, threads
            )
            if not retry:
                return True, "low_entropy_frame"
        return True, None

    # 0 秒处失败时，退到 1 秒再试一次
    if at > 0.01 and _run(src, dest, 0.0, long_edge, quality, threads):
        return True, "fallback_at_zero"

    return False, "ffmpeg failed"
