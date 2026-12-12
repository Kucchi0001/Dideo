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

        import time

        def cover_width(video_id: int) -> int:
            """读当前封面的 WebP 宽度，没有封面返回 0。"""
            meta = call(f"/api/videos/{video_id}")
            url = meta.get("coverUrl")
            if not url:
                return 0
            req = urllib.request.Request(BASE + url)
            with urllib.request.urlopen(req, timeout=10) as resp:
                blob = resp.read()
            if blob[:4] != b"RIFF" or blob[12:16] != b"VP8 ":
                return 0
            return int.from_bytes(blob[26:28], "little") & 0x3FFF

        # 先量一下旧封面，作为"有没有换过"的基线。
        #
        # 踩过的坑：原来只等 `coverUrl` 非空就继续，但扫描阶段可能已经
        # 生成过封面，于是循环第一次就 break，量到的是**上一版设置**的产物
        # （默认 coverLongEdge=720 → 竖屏视频宽度 406px），断言 <=400 就挂。
        # 表现是 CI 时好时坏 —— 取决于扫描那次有没有顺手把封面生成出来。
        width_before = cover_width(vid["id"])

        call("/api/settings", "PUT", {"media": {"coverLongEdge": 320}})
        call(f"/api/videos/{vid['id']}/cover", "POST")

        # 生成是异步的（POST 只返回 {"queued": true}）。轮询到宽度真的变了为止；
        # 万一新产物恰好和旧的一样宽，就靠超时兜底，那种情况断言本来也该失败。
        width = width_before
        for _ in range(40):
            time.sleep(0.5)
            current = cover_width(vid["id"])
            if current and current != width_before:
                width = current
                break
        else:
            width = cover_width(vid["id"])

        results.append(
            show(
                "coverLongEdge 真的改变产物宽度",
                0 < width <= 400,
                f"webp width={width}px (原 {width_before}px)",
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
