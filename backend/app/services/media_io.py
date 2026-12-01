from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path
from typing import Literal

RangeParse = "Literal['invalid']"


@dataclass(slots=True)
class ByteRange:
    start: int
    end: int  # 含端点

    @property
    def length(self) -> int:
        return self.end - self.start + 1

    def content_range(self, size: int) -> str:
        return f"bytes {self.start}-{self.end}/{size}"


def parse_range(
    header: str | None, size: int
) -> ByteRange | None | Literal["invalid", "unsatisfiable"]:
    """
    见 docs/03-api.md §6。

    None           → 无 Range，回 200
    ByteRange      → 回 206
    "invalid"      → 语法坏了，忽略 Range 回 200（比 416 更不容易让播放器卡死）
    "unsatisfiable"→ start >= size，回 416
    """
    if not header:
        return None

    header = header.strip()
    if not header.lower().startswith("bytes="):
        return "invalid"

    payload = header[6:].strip()
    if not payload:
        return "invalid"

    # 多段只满足第一段：浏览器实际上从不使用多段 Range
    first = payload.split(",")[0].strip()
    if "-" not in first:
        return "invalid"

    raw_start, _, raw_end = first.partition("-")
    raw_start, raw_end = raw_start.strip(), raw_end.strip()

    # bytes=-65536 → 最后 64KB。Safari 用它探测 moov，必须支持。
    if raw_start == "":
        if raw_end == "":
            return "invalid"
        try:
            suffix = int(raw_end)
        except ValueError:
            return "invalid"
        if suffix <= 0 or size == 0:
            return "invalid"
        start = max(0, size - suffix)
        return ByteRange(start, size - 1)

    try:
        start = int(raw_start)
    except ValueError:
        return "invalid"

    if start < 0:
        return "invalid"
    if start >= size:
        return "unsatisfiable"

    if raw_end == "":
        return ByteRange(start, size - 1)

    try:
        end = int(raw_end)
    except ValueError:
        return "invalid"

    if end < start:
        return "invalid"

    return ByteRange(start, min(end, size - 1))


MIME_BY_EXT = {
    ".mp4": "video/mp4",
    ".m4v": "video/mp4",
    ".mov": "video/quicktime",
    ".webm": "video/webm",
    ".mkv": "video/x-matroska",
    ".avi": "video/x-msvideo",
    ".wmv": "video/x-ms-wmv",
    ".flv": "video/x-flv",
    ".ts": "video/mp2t",
    ".webp": "image/webp",
}


def mime_for(path: Path) -> str:
    return MIME_BY_EXT.get(path.suffix.lower(), "application/octet-stream")
