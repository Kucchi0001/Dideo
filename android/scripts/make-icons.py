"""
从 Web 版的品牌图生成 Android 各密度的启动图标。

源图：frontend/public/brand/icon-512.png（透明背景的 D 形 + 播放三角）

生成两类：
  mipmap-*dpi/ic_launcher.png        传统方形图标（给 API < 26 和部分启动器）
  drawable-*dpi/ic_launcher_foreground.png  自适应图标的前景层

自适应图标的前景层要留安全边距：系统会把整张图缩到 72dp 的可见区，
外层 108dp 里有 18dp 会被裁掉。所以前景内容必须落在中间 2/3。
"""
from pathlib import Path
import sys

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT.parent / "frontend" / "public" / "brand" / "icon-512.png"
RES = ROOT / "app" / "src" / "main" / "res"

DENSITIES = {
    "mdpi": 1.0,
    "hdpi": 1.5,
    "xhdpi": 2.0,
    "xxhdpi": 3.0,
    "xxxhdpi": 4.0,
}

# 传统图标基准 48dp
LEGACY_BASE = 48
# 自适应图标前景/背景都是 108dp
ADAPTIVE_BASE = 108


def main() -> None:
    if not SRC.exists():
        sys.exit(f"找不到源图：{SRC}")

    src = Image.open(SRC).convert("RGBA")
    print(f"源图 {src.size[0]}×{src.size[1]}")

    for name, scale in DENSITIES.items():
        # ── 传统图标：整张图铺满 48dp ──
        legacy_dir = RES / f"mipmap-{name}"
        legacy_dir.mkdir(parents=True, exist_ok=True)
        size = int(LEGACY_BASE * scale)
        legacy = src.resize((size, size), Image.LANCZOS)
        legacy.save(legacy_dir / "ic_launcher.png", optimize=True)
        legacy.save(legacy_dir / "ic_launcher_round.png", optimize=True)

        # ── 自适应前景：内容缩到中间 66%，四周留透明边 ──
        fg_dir = RES / f"drawable-{name}"
        fg_dir.mkdir(parents=True, exist_ok=True)
        canvas_size = int(ADAPTIVE_BASE * scale)
        canvas = Image.new("RGBA", (canvas_size, canvas_size), (0, 0, 0, 0))
        inner = int(canvas_size * 0.62)
        inner_img = src.resize((inner, inner), Image.LANCZOS)
        offset = (canvas_size - inner) // 2
        canvas.paste(inner_img, (offset, offset), inner_img)
        canvas.save(fg_dir / "ic_launcher_foreground.png", optimize=True)

        print(f"  {name:9} legacy={size}px  foreground={canvas_size}px")

    # 自适应图标的配置指向 PNG 前景而不是之前的 vector
    anydpi = RES / "mipmap-anydpi-v26"
    anydpi.mkdir(parents=True, exist_ok=True)
    xml = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
"""
    (anydpi / "ic_launcher.xml").write_text(xml, encoding="utf-8")
    (anydpi / "ic_launcher_round.xml").write_text(xml, encoding="utf-8")
    print("  已更新 adaptive-icon 配置")


if __name__ == "__main__":
    main()
