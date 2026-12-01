"""列出所有已注册路由，用于确认 include_router 没漏。"""
import os
import sys

os.environ.setdefault("PVS_VIDEO_ROOTS", "../videos")
os.environ.setdefault("PVS_DATA_DIR", "../data")

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from app.main import app  # noqa: E402

rows = []
for route in app.routes:
    path = getattr(route, "path", None)
    if not path:
        continue
    methods = getattr(route, "methods", None) or {"-"}
    method = ",".join(sorted(methods - {"HEAD", "OPTIONS"})) or "-"
    rows.append(f"{method:7} {path}")

for row in sorted(rows):
    print(row)

print(f"\ntotal {len(rows)} routes")
