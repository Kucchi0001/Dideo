import sys
from PIL import Image
p = sys.argv[1]
im = Image.open(p).convert("RGB")
w, h = im.size
# 迷你条在距底 24dp，32dp 热区中心 —— 用 y=0.878*h 附近扫一条线
best = None
for yy in range(int(h*0.85), int(h*0.92)):
    row = [im.getpixel((x, yy)) for x in range(w)]
    # 找琥珀色 (232,163,61) 且亮度足够的段
    acc = 0
    for x in range(w):
        r,g,b = row[x]
        if r > 150 and 90 < g < 200 and b < 110:
            acc = x
    dark = sum(1 for x in range(w) if sum(row[x]) > 120)
    if dark > w*0.5 and acc > 0:
        best = acc / w
        break
print(f"{best:.4f}" if best else "0")
