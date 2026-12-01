"""
设置项是否真的生效——逐条对着运行中的实例验证。

用法（后端与前端都在跑时）：
    python backend/tests/verify_settings.py http://127.0.0.1:2400
"""
from __future__ import annotations

import json
import sys
import urllib.request

try:
    sys.stdout.reconfigure(encoding="utf-8")  # Windows 控制台默认 GBK，中文会乱码
except Exception:
    pass

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:2400"


def call(path: str, method: str = "GET", body: dict | None = None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(
        BASE + path,
        data=data,
        method=method,
        headers={"Content-Type": "application/json"} if data else {},
    )
    with urllib.request.urlopen(req, timeout=20) as resp:
        raw = resp.read()
        return json.loads(raw) if raw else None


def show(label: str, ok: bool, detail: str = "") -> bool:
    print(f"{'PASS' if ok else 'FAIL'}  {label}" + (f"  ({detail})" if detail else ""))
    return ok


def main() -> int:
    results: list[bool] = []

    original = call("/api/settings")
    print("起始设置:", json.dumps(
        {
            "playback": original["playback"],
            "library": original["library"],
            "media": {k: v for k, v in original["media"].items() if k != "roots"},
        },
        ensure_ascii=False,
    ))
    print()

    try:
        # ── 1. 写进去能读回来 ──────────────────────────────
        call(
            "/api/settings",
            "PUT",
            {
                "playback": {"mutedByDefault": False, "advanceOnEnd": False, "preloadCount": 2},
                "library": {"showFilename": False, "cardRatio": "original", "defaultSort": "size"},
                "media": {"coverQuality": 60},
            },
        )
        after = call("/api/settings")
        results.append(
            show(
                "写入后能读回",
                after["playback"]["mutedByDefault"] is False
                and after["library"]["cardRatio"] == "original"
                and after["media"]["coverQuality"] == 60,
            )
        )

        # ── 2. 白名单：不允许改只读项 ──────────────────────
        call("/api/settings", "PUT", {"media": {"roots": ["/etc"]}})
        guarded = call("/api/settings")
        results.append(
            show(
                "roots 不可被改写",
                "/etc" not in guarded["media"]["roots"],
                f"roots={guarded['media']['roots']}",
            )
        )

        # ── 3. 未知键被丢弃 ────────────────────────────────
        call("/api/settings", "PUT", {"playback": {"evilKey": True}})
        cleaned = call("/api/settings")
        results.append(show("未知键被丢弃", "evilKey" not in cleaned["playback"]))

        # ── 4. 封面长边影响产物尺寸 ────────────────────────
        vids = call("/api/videos?limit=1")["items"]
        vid = vids[0]
        call("/api/settings", "PUT", {"media": {"coverLongEdge": 320}})
        call(f"/api/videos/{vid['id']}/cover", "POST")

        import time

        for _ in range(40):
            time.sleep(0.5)
            fresh = call(f"/api/videos/{vid['id']}")
            if fresh["coverUrl"]:
                break

        req = urllib.request.Request(BASE + fresh["coverUrl"])
        with urllib.request.urlopen(req, timeout=10) as resp:
            blob = resp.read()
        width = int.from_bytes(blob[26:28], "little") if blob[:4] == b"RIFF" else 0
        results.append(
            show(
                "coverLongEdge 真的改变产物宽度",
                0 < width <= 400,
                f"webp width={width}px bytes={len(blob)}",
            )
        )

    finally:
        call(
            "/api/settings",
            "PUT",
            {
                "playback": original["playback"],
                "library": original["library"],
                "media": {k: v for k, v in original["media"].items() if k != "roots"},
            },
        )
        print("\n已恢复原始设置")

    print(f"\n{sum(results)}/{len(results)} 通过")
    return 0 if all(results) else 1


if __name__ == "__main__":
    raise SystemExit(main())
