"""比较两张截图的差异，判断「有没有换视频」。

暂停播放后截图，取屏幕中间区域做像素差。
阈值 5 以上认为换了内容（视频渐变/纯色片也不会自己变，暂停后是静止的）。
"""
import sys
from pathlib import Path
from PIL import Image


def center_region(path: Path):
    im = Image.open(path).convert("RGB")
    w, h = im.size
    left = int(w * 0.30)
    right = int(w * 0.70)
    top = int(h * 0.25)
    bottom = int(h * 0.75)
    return im.crop((left, top, right, bottom)).resize((48, 48))


def mean_abs_diff(a: Path, b: Path) -> float:
    ra, rb = center_region(a), center_region(b)
    pa, pb = list(ra.getdata()), list(rb.getdata())
    total = 0
    for (r1, g1, b1), (r2, g2, b2) in zip(pa, pb):
        total += abs(r1 - r2) + abs(g1 - g2) + abs(b1 - b2)
    return total / (len(pa) * 3)


def brightness(path: Path) -> int:
    im = Image.open(path).convert("RGB")
    w, h = im.size
    pts = [(int(w * 0.5), int(h * q)) for q in (0.25, 0.45, 0.65)]
    return sum(sum(im.getpixel(p)) for p in pts)


if __name__ == "__main__":
    cmd = sys.argv[1]
    if cmd in ("diff", "d"):
        print(f"{mean_abs_diff(Path(sys.argv[2]), Path(sys.argv[3])):.2f}")
    elif cmd == "bright":
        print(brightness(Path(sys.argv[2])))
