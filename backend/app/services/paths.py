from __future__ import annotations

from pathlib import Path

from app.config import get_settings

VIDEO_EXTS = {
    ".mp4",
    ".mkv",
    ".mov",
    ".webm",
    ".avi",
    ".m4v",
    ".wmv",
    ".flv",
    ".mpg",
    ".mpeg",
    ".ts",
}


class PathError(Exception):
    def __init__(self, message: str, code: str = "PATH_FORBIDDEN") -> None:
        super().__init__(message)
        self.code = code


def is_video_file(path: Path) -> bool:
    return path.suffix.lower() in VIDEO_EXTS


def within_roots(candidate: Path, roots: list[Path] | None = None) -> Path:
    """
    唯一允许的路径校验入口。返回 realpath，并断言它仍在白名单根内。

    任何由外部字符串拼出的文件路径都必须过这里——包括扫描、封面、
    转码产物、删除。禁止在别处用 os.path.join 直接拼再交给 open()。
    """
    allowed = roots if roots is not None else get_settings().roots
    if not allowed:
        raise PathError("没有配置任何视频根目录", "NO_ROOTS")

    try:
        resolved = Path(candidate).resolve(strict=False)
    except (OSError, RuntimeError) as exc:  # 符号链接环等
        raise PathError(f"无法解析路径: {exc}") from exc

    for root in allowed:
        root_resolved = root.resolve(strict=False)
        if resolved == root_resolved or root_resolved in resolved.parents:
            return resolved

    raise PathError("路径不在任何已挂载的视频根内")


def cover_path(key: str) -> Path:
    """封面路径只允许 16 位十六进制 key，杜绝任意文件名。"""
    if len(key) != 16 or any(c not in "0123456789abcdef" for c in key):
        raise PathError("封面 key 格式非法", "INVALID_KEY")
    settings = get_settings()
    return settings.covers_dir / key[:2] / f"{key}.webp"


def ensure_cover_dir(key: str) -> Path:
    target = cover_path(key)
    target.parent.mkdir(parents=True, exist_ok=True)
    return target
