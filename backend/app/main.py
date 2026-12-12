from __future__ import annotations

import asyncio
import logging
from contextlib import asynccontextmanager
from pathlib import Path

from fastapi import FastAPI, Request
from fastapi.responses import FileResponse, JSONResponse
from fastapi.staticfiles import StaticFiles
from starlette.exceptions import HTTPException as StarletteHTTPException

from app.config import get_settings
from app.db.migrate import ensure_roots, migrate
from app.services.prefs import media_prefs
from app.routers import api_settings, auth, media, scan, stream, system, videos
from app.services.runtime import generated_password
from app.workers.media_queue import media_queue

log = logging.getLogger("pvs")

# 登录端点本身必须在白名单里，否则「需要口令」时会陷入死锁：
# 想登录 -> 被要求先登录 -> 永远登不上。
# 实际路径是 /api/auth/login（router prefix 是 /api/auth）。
PUBLIC_PREFIXES = ("/api/auth", "/covers", "/health", "/assets", "/favicon")


@asynccontextmanager
async def lifespan(app: FastAPI):
    settings = get_settings()
    settings.ensure_dirs()
    migrate()
    root_ids = ensure_roots()

    if not settings.app_password:
        log.warning(
            "未配置 PVS_APP_PASSWORD —— 任何人都能访问。生成的一次性口令: %s",
            generated_password(),
        )

    media_queue.recover()
    media_queue.start()

    # 局域网发现：失败也不影响服务（Docker bridge 下必然失败）。
    # zeroconf 是同步库，直接调会阻塞事件循环 —— 实测会让 /health
    # 在启动后 20 秒还没响应。丢进线程池，失败也不管。
    from app.services.mdns import advertiser

    await asyncio.to_thread(advertiser.start, settings.advertise_port)

    # 没有任何可用目录时不要触发扫描：那只会打出一段 traceback，
    # 真正的信息（哪个路径没挂上）已经在 ensure_roots 里说过了。
    if media_prefs().get("scanOnStart", True):
        if root_ids:
            from app.services.runtime import scan_runner

            scan_runner.start(None)
        else:
            log.warning(
                "跳过启动扫描：PVS_VIDEO_ROOTS=%r 里没有一个可用的目录。"
                "Web 界面仍可访问，挂好目录后在设置页点「全部扫描」即可。",
                settings.video_roots,
            )

    yield

    await asyncio.to_thread(advertiser.stop)
    media_queue.stop()


def create_app() -> FastAPI:
    logging.basicConfig(
        level=logging.INFO,
        format="%(asctime)s %(levelname)-7s %(name)s: %(message)s",
    )

    app = FastAPI(title="Dideo", version="0.1.3", lifespan=lifespan)

    @app.middleware("http")
    async def auth_guard(request: Request, call_next):
        path = request.url.path
        settings = get_settings()

        if settings.app_password and not path.startswith(PUBLIC_PREFIXES):
            if path.startswith(("/api", "/media")):
                if not auth.is_authed(request):
                    return JSONResponse(
                        {
                            "error": {
                                "code": "AUTH_REQUIRED",
                                "message": "需要先输入访问口令",
                                "detail": None,
                            }
                        },
                        status_code=401,
                    )

        response = await call_next(request)
        response.headers.setdefault("X-Content-Type-Options", "nosniff")
        response.headers.setdefault("Referrer-Policy", "no-referrer")
        return response

    for module in (auth, videos, stream, media, scan, api_settings, system):
        app.include_router(module.router)

    # ── 统一错误体 ──────────────────────────────────────────
    # FastAPI 默认把 HTTPException.detail 包一层变成 {"detail": ...}，
    # 而 ApiError 的 detail 本身就是 {"error": {...}}，前端读的是 payload.error。
    # 不展开的话，所有业务错误码和中文提示在前端都会丢成 HTTP_4xx。
    @app.exception_handler(StarletteHTTPException)
    async def _http_error(request: Request, exc: StarletteHTTPException):
        detail = exc.detail
        if isinstance(detail, dict) and isinstance(detail.get("error"), dict):
            return JSONResponse(detail, status_code=exc.status_code)
        return JSONResponse(
            {
                "error": {
                    "code": f"HTTP_{exc.status_code}",
                    "message": str(detail) if detail else "请求失败",
                    "detail": None,
                }
            },
            status_code=exc.status_code,
        )

    # ── 生产：托管前端产物 ──────────────────────────────────
    settings = get_settings()
    static_dir = Path(settings.static_dir) if settings.static_dir else None
    if static_dir and static_dir.is_dir():
        assets = static_dir / "assets"
        if assets.is_dir():
            app.mount("/assets", StaticFiles(directory=assets), name="assets")

        @app.get("/{full_path:path}", include_in_schema=False)
        async def spa(full_path: str):
            candidate = (static_dir / full_path).resolve()
            try:
                inside = candidate.is_relative_to(static_dir.resolve())
            except AttributeError:
                inside = str(candidate).startswith(str(static_dir.resolve()))
            if full_path and inside and candidate.is_file():
                return FileResponse(candidate)
            return FileResponse(static_dir / "index.html")

    return app


app = create_app()
