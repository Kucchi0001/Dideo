from __future__ import annotations

import time
from collections import defaultdict

from fastapi import APIRouter, Request, Response
from itsdangerous import BadSignature, SignatureExpired, URLSafeTimedSerializer
from pydantic import BaseModel

from app.config import get_settings
from app.services.runtime import ApiError, secret_key

COOKIE_NAME = "pvs_session"
MAX_AGE = 30 * 86_400
_attempts: dict[str, list[float]] = defaultdict(list)


def _serializer() -> URLSafeTimedSerializer:
    return URLSafeTimedSerializer(secret_key(), salt="pvs-session")


def is_authed(request: Request) -> bool:
    settings = get_settings()
    if not settings.app_password:
        return True
    token = request.cookies.get(COOKIE_NAME)
    if not token:
        return False
    try:
        _serializer().loads(token, max_age=MAX_AGE)
        return True
    except (BadSignature, SignatureExpired):
        return False


def _rate_limited(ip: str) -> bool:
    now = time.time()
    bucket = [t for t in _attempts[ip] if now - t < 300]
    _attempts[ip] = bucket
    return len(bucket) >= 5


def _note_failure(ip: str) -> None:
    _attempts[ip].append(time.time())


router = APIRouter(prefix="/api/auth", tags=["auth"])


class LoginBody(BaseModel):
    password: str = ""


@router.get("/state")
def state(request: Request) -> dict:
    settings = get_settings()
    return {"required": bool(settings.app_password), "authed": is_authed(request)}


@router.post("/login")
def login(body: LoginBody, request: Request, response: Response) -> dict:
    settings = get_settings()
    if not settings.app_password:
        return {"ok": True, "expiresAt": None}

    ip = request.client.host if request.client else "unknown"
    if _rate_limited(ip):
        raise ApiError(429, "RATE_LIMITED", "尝试过于频繁，请 5 分钟后再试")

    if body.password != settings.app_password:
        _note_failure(ip)
        raise ApiError(401, "AUTH_REQUIRED", "口令不正确")

    token = _serializer().dumps({"v": 1})
    response.set_cookie(
        COOKIE_NAME,
        token,
        max_age=MAX_AGE,
        httponly=True,
        samesite="lax",
        path="/",
    )
    return {"ok": True, "expiresAt": None}


@router.post("/logout")
def logout(response: Response) -> dict:
    response.delete_cookie(COOKIE_NAME, path="/")
    return {"ok": True}
