"""
把用户给的品牌图拆成可用的资源。

源图是一张正方形 PNG：上半部分是彩色渐变的 D 形图标（内含黑色播放三角），
下半部分是白色 "Dideo" 字标。

要解决的问题：
1. 只取图标部分（字标用 CSS 文字渲染，方便跟随主题）
2. 把图标外的黑色背景变成透明 —— 但图标**内部**的黑色播放三角必须保留
   （简单地把所有近黑像素透明化会让三角也穿透）
3. 输出多档尺寸供导航栏 / favicon / 触摸图标使用
"""
from __future__ import annotations

import sys
from collections import deque
from pathlib import Path

import numpy as np
from PIL import Image

SRC = Path(sys.argv[1])
OUT_DIR = Path(sys.argv[2])
OUT_DIR.mkdir(parents=True, exist_ok=True)

img = Image.open(SRC).convert("RGBA")
w, h = img.size
print(f"源图 {w}×{h}")

arr = np.array(img)
rgb = arr[:, :, :3].astype(np.int32)
lum = rgb.sum(axis=2)  # 0..765

# ── 1. 拆出上半部分（图标）与下半部分（字标） ────────────────
row_ink = (lum > 90).sum(axis=1)  # 每行有多少"非黑"像素
threshold = max(3, int(w * 0.004))

bands: list[tuple[int, int]] = []
inside = False
start = 0
for y in range(h):
    filled = row_ink[y] > threshold
    if filled and not inside:
        inside, start = True, y
    elif not filled and inside:
        inside = False
        if y - start > h * 0.05:
            bands.append((start, y))

if inside:
    bands.append((start, h))

print("横向色带:", bands)
if not bands:
    raise SystemExit("没有找到任何内容")

# 最高的那一段是图标，第二段是字标
bands.sort(key=lambda b: b[1] - b[0], reverse=True)
icon_top, icon_bottom = bands[0]

# 图标区域内的水平范围
sub_lum = lum[icon_top:icon_bottom, :]
col_ink = (sub_lum > 90).sum(axis=0)
cols = np.where(col_ink > 2)[0]
icon_left, icon_right = int(cols.min()), int(cols.max()) + 1

# 留一点点内边距，避免裁到抗锯齿边缘
pad = max(2, int(min(icon_right - icon_left, icon_bottom - icon_top) * 0.01))
icon_left = max(0, icon_left - pad)
icon_right = min(w, icon_right + pad)
icon_top = max(0, icon_top - pad)
icon_bottom = min(h, icon_bottom + pad)

icon = img.crop((icon_left, icon_top, icon_right, icon_bottom))
print(f"图标区域 {icon.size[0]}×{icon.size[1]}  @ ({icon_left},{icon_top})")

# ── 2. 只把"外部"的黑色变透明 ───────────────────────────────
a = np.array(icon)
ih, iw = a.shape[:2]
sub = a[:, :, :3].astype(np.int32)
dark = sub.sum(axis=2) < 90

visited = np.zeros((ih, iw), dtype=bool)
queue: deque[tuple[int, int]] = deque()

for x in range(iw):
    for y in (0, ih - 1):
        if dark[y, x] and not visited[y, x]:
            visited[y, x] = True
            queue.append((y, x))
for y in range(ih):
    for x in (0, iw - 1):
        if dark[y, x] and not visited[y, x]:
            visited[y, x] = True
            queue.append((y, x))

while queue:
    y, x = queue.popleft()
    for dy, dx in ((1, 0), (-1, 0), (0, 1), (0, -1)):
        ny, nx = y + dy, x + dx
        if 0 <= ny < ih and 0 <= nx < iw and not visited[ny, nx] and dark[ny, nx]:
            visited[ny, nx] = True
            queue.append((ny, nx))

a[:, :, 3] = np.where(visited, 0, a[:, :, 3])
transparent = Image.fromarray(a)

# ── 3. 裁到真正的不透明边界，让图标在方框里居中 ─────────────
bbox = transparent.getbbox()
if bbox:
    transparent = transparent.crop(bbox)
print(f"去背景后 {transparent.size[0]}×{transparent.size[1]}")

# 补成正方形（居中），否则不同尺寸缩放会变形
side = max(transparent.size)
square = Image.new("RGBA", (side, side), (0, 0, 0, 0))
square.paste(
    transparent,
    ((side - transparent.size[0]) // 2, (side - transparent.size[1]) // 2),
)

# ── 4. 输出多档 ─────────────────────────────────────────────
for size in (512, 256, 180, 128, 64, 32):
    out = square.resize((size, size), Image.LANCZOS)
    path = OUT_DIR / f"icon-{size}.png"
    out.save(path, optimize=True)
    print(f"  {path.name:14} {path.stat().st_size / 1024:6.1f} KB")

# 顺带把完整 logo（图标 + 字标）也留一份，供 README / OG 使用
full = img.copy()
full_a = np.array(full)
full_lum = full_a[:, :, :3].astype(np.int32).sum(axis=2)
fh, fw = full_a.shape[:2]
dark_full = full_lum < 90
vis = np.zeros((fh, fw), dtype=bool)
q2: deque[tuple[int, int]] = deque()
for x in range(fw):
    for y in (0, fh - 1):
        if dark_full[y, x]:
            vis[y, x] = True
            q2.append((y, x))
for y in range(fh):
    for x in (0, fw - 1):
        if dark_full[y, x] and not vis[y, x]:
            vis[y, x] = True
            q2.append((y, x))
while q2:
    y, x = q2.popleft()
    for dy, dx in ((1, 0), (-1, 0), (0, 1), (0, -1)):
        ny, nx = y + dy, x + dx
        if 0 <= ny < fh and 0 <= nx < fw and not vis[ny, nx] and dark_full[ny, nx]:
            vis[ny, nx] = True
            q2.append((ny, nx))
full_a[:, :, 3] = np.where(vis, 0, full_a[:, :, 3])
logo = Image.fromarray(full_a)
bb = logo.getbbox()
if bb:
    logo = logo.crop(bb)
logo.save(OUT_DIR / "logo-full.png", optimize=True)
print(f"  logo-full.png  {logo.size[0]}×{logo.size[1]}")
