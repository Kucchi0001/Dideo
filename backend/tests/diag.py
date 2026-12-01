import os
import sys

os.environ.setdefault("PVS_VIDEO_ROOTS", "../videos")
os.environ.setdefault("PVS_DATA_DIR", "../data")
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import app.main as main_mod  # noqa: E402

print("app.routes len =", len(main_mod.app.routes))
for route in main_mod.app.routes:
    print(f"  {type(route).__name__:20} path={getattr(route, 'path', None)!r}")
