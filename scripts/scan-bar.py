"""扫描截图中「水平方向的琥珀色长条」，量出进度条所在的 y。

进度条的颜色是 Dideo 的强调色 #E8A33D = (232, 163, 61)。
视频内容也可能偏橙，但那是一片弥漫的色块；进度条是**一条横贯屏幕的细线**，
特征是「同一 y 上连续琥珀色像素很长」。

输出：每一行里最长的连续琥珀色段长度，以及该段的终点 x。
"""
import sys
from pathlib import Path
from PIL import Image

TARGET = (232, 163, 61)
TOL = 40


def is_accent(px):
    r, g, b = px[:3]
    return abs(r - TARGET[0]) < TOL and abs(g - TARGET[1]) < TOL and abs(b - TARGET[2]) < TOL


def scan(path: Path, y_from=0.70, y_to=0.95):
    im = Image.open(path).convert("RGB")
    w, h = im.size
    rows = []
    for y in range(int(h * y_from), int(h * y_to)):
        px = im.load()
        best_len = 0
        best_end = 0
        cur = 0
        start = 0
        for x in range(w):
            if is_accent(px[x, y]):
                if cur == 0:
                    start = x
                cur += 1
                if cur > best_len:
                    best_len = cur
                    best_end = x
            else:
                cur = 0
        if best_len >= w * 0.10:      # 至少占屏宽 10% 才算「条」
            rows.append((y, best_len, best_end, start))
    return im.size, rows


if __name__ == "__main__":
    size, rows = scan(Path(sys.argv[1]))
    print(f"  图像 {size[0]}x{size[1]}")
    if not rows:
        print("  未找到琥珀色长条")
    for y, ln, end, start in rows:
        ratio = end / size[0]
        print(f"  y={y}  长度={ln}px  x=[{start},{end}]  终点比例={ratio:.4f}")
