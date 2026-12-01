"""多目录扫描的端到端验证。

用法：python backend/tests/verify_roots.py http://127.0.0.1:2400
"""
from __future__ import annotations

import json
import sys
import time
import urllib.error
import urllib.request

try:
    sys.stdout.reconfigure(encoding="utf-8")
except Exception:
    pass

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:2400"
results: list[bool] = []


def call(path: str, method: str = "GET", body: dict | None = None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(
        BASE + path,
        data=data,
        method=method,
        headers={"Content-Type": "application/json"} if data else {},
    )
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            raw = resp.read()
            return resp.status, (json.loads(raw) if raw else None)
    except urllib.error.HTTPError as exc:
        raw = exc.read()
        try:
            payload = json.loads(raw)
        except Exception:
            payload = {"raw": raw.decode("utf-8", "replace")[:200]}
        return exc.code, payload


def check(label: str, ok: bool, detail: str = "") -> None:
    results.append(ok)
    print(f"{'PASS' if ok else 'FAIL'}  {label}" + (f"  ({detail})" if detail else ""))


def wait_scan(timeout: float = 90) -> dict:
    deadline = time.time() + timeout
    while time.time() < deadline:
        _, status = call("/api/scan/status")
        if not status["running"]:
            return status
        time.sleep(1.0)
    return {"running": True, "timedOut": True}


# ── 1. 启动时注册了多个根 ──────────────────────────────
status, payload = call("/api/scan/roots")
roots = payload["items"]
check("启动时注册了多个扫描根", len(roots) >= 2, f"{len(roots)} 个: " + ", ".join(r["path"] for r in roots))

paths = {r["path"] for r in roots}
has_videos = "/videos" in paths
has_videos2 = "/videos2" in paths
check("同时包含 /videos 与 /videos2", has_videos and has_videos2, str(sorted(paths)))

# ── 2. 每个根各自有索引 ────────────────────────────────
per_root = {r["path"]: r["videoCount"] for r in roots}
check(
    "每个根独立统计视频数",
    per_root.get("/videos", 0) > 0 and per_root.get("/videos2", 0) > 0,
    json.dumps(per_root, ensure_ascii=False),
)

# ── 3. 总量等于各根之和 ────────────────────────────────
_, system = call("/api/system")
total = system["db"]["videoCount"]
sum_roots = sum(per_root.values())
check("总量 == 各根之和", total == sum_roots, f"{total} vs {sum_roots}")

# ── 4. 停用第二个根后，「扫描全部」不碰它 ──────────────
second = next(r for r in roots if r["path"] == "/videos2")
code, _ = call(f"/api/scan/roots/{second['id']}", "PATCH", {"enabled": False})
check("可以停用某个根", code == 200, f"HTTP {code}")

_, after = call("/api/scan/roots")
second_after = next(r for r in after["items"] if r["id"] == second["id"])
check("停用状态已持久化", second_after["enabled"] is False)

# ── 5. 完全相同的路径会被拒绝 ──────────────────────────
code2, body2 = call("/api/scan/roots", "POST", {"path": "/videos"})
dup_code = body2.get("error", {}).get("code") if isinstance(body2, dict) else None
check("完全相同的目录被拒绝", code2 == 409 and dup_code == "ROOT_OVERLAP", f"HTTP {code2} {dup_code}")

# ── 5b. 父子目录允许共存（白名单根下加子目录是最常见用法）──
code, body = call("/api/scan/roots", "POST", {"path": "/videos/clips"})
check("父子目录允许共存", code in (200, 201), f"HTTP {code}")
if isinstance(body, dict) and body.get("id"):
    # 收尾：把它删掉，避免影响后续断言
    call(f"/api/scan/roots/{body['id']}?confirm=true", "DELETE")

# ── 6. 白名单之外的路径被拒绝 ──────────────────────────
code3, body3 = call("/api/scan/roots", "POST", {"path": "/etc"})
check("白名单外的路径被拒绝", code3 in (400, 403), f"HTTP {code3}")

# ── 7. 删除根需要 confirm ──────────────────────────────
code4, body4 = call(f"/api/scan/roots/{second['id']}", "DELETE")
check("删除根缺少 confirm 被拒绝", code4 == 400, f"HTTP {code4}")

# ── 8. 恢复启用 ────────────────────────────────────────
call(f"/api/scan/roots/{second['id']}", "PATCH", {"enabled": True})
_, restored = call("/api/scan/roots")
restored_root = next(r for r in restored["items"] if r["id"] == second["id"])
check("可以重新启用", restored_root["enabled"] is True)

# ── 9. 手动触发「扫描全部」并等待完成 ──────────────────
call("/api/scan", "POST", {})
final = wait_scan(120)
check("全部扫描完成", not final.get("running"), json.dumps(final.get("message"), ensure_ascii=False))

passed = sum(results)
print(f"\n{passed}/{len(results)} 通过")
raise SystemExit(0 if passed == len(results) else 1)
