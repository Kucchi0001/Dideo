"""
把品牌图标铺到 Android 的 drawable 各密度。

和 make-icons.py 的区别：那个是生成 launcher icon（要方形铺满、还要留自适应
图标的安全边距）；这个是界面上直接显示的 logo，只需要一组清晰的小图。

源图用 icon-512.png 而不是 icon-64.png —— 缩放是从大往小做质量更好。
"""
from pathlib import Path
import sys

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT.parent / "frontend" / "public" / "brand" / "icon-512.png"
RES = ROOT / "app" / "src" / "main" / "res"

# 侧栏里按 40dp 显示
BASE_DP = 40
DENSITIES = {
    "mdpi": 1.0,
    "hdpi": 1.5,
    "xhdpi": 2.0,
    "xxhdpi": 3.0,
    "xxxhdpi": 4.0,
}


def main() -> None:
    if not SRC.exists():
        sys.exit(f"找不到源图：{SRC}")

    src = Image.open(SRC).convert("RGBA")
    for name, scale in DENSITIES.items():
        out_dir = RES / f"drawable-{name}"
        out_dir.mkdir(parents=True, exist_ok=True)
        px = int(BASE_DP * scale)
        icon = src.resize((px, px), Image.LANCZOS)
        icon.save(out_dir / "ic_brand.png", optimize=True)
        print(f"  {name:9} {px}px")

    # 连接页用的稍大一号（56dp）
    for name, scale in DENSITIES.items():
        out_dir = RES / f"drawable-{name}"
        px = int(56 * scale)
        icon = src.resize((px, px), Image.LANCZOS)
        icon.save(out_dir / "ic_brand_large.png", optimize=True)
    print("  已生成 ic_brand / ic_brand_large")


if __name__ == "__main__":
    main()
