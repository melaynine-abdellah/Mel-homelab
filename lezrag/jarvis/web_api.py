"""Endpoints only the web page needs (behind Bearer JARVIS_API_TOKEN like the rest).

The browser has no fingerprint, so its terminal is opened with a PIN the owner sets on the
server (`jarvis set-pin`). A right PIN gives a short-lived unlock key; every command must carry it.

  GET  /api/web/terminal         {"pin_set": bool}
  POST /api/web/unlock           {"pin"} -> {"unlock", "expires"}   5 wrong PINs lock it for 10 minutes
  POST /api/web/lock             forget the unlock key
  POST /api/web/exec             like /api/app/exec, plus header X-Unlock
  POST /api/web/approvals/{id}/approve   needs X-Unlock too (deny does not: /api/app/approvals/{id}/deny)
  POST /api/web/chat/approval    the in-chat decision, X-Unlock for approve (defined in api.py)
  GET|PUT /api/web/quick         quick command buttons, shared with the app
"""
from __future__ import annotations

import hashlib
import json
import hmac
import secrets
import threading
import time

from fastapi import APIRouter, Header, HTTPException, Request
from pydantic import BaseModel

from . import approvals, db
from .app_api import ExecIn, owner_exec

router = APIRouter(prefix="/api/web")
PIN_KEY = "web_terminal_pin"
UNLOCK_TTL = 15 * 60
MAX_FAILS, LOCKOUT = 5, 10 * 60

_lock = threading.Lock()
_unlocks: dict[str, float] = {}
_fails: list[float] = []


def hash_pin(pin: str, salt: bytes | None = None) -> str:
    salt = salt or secrets.token_bytes(16)
    digest = hashlib.pbkdf2_hmac("sha256", pin.encode(), salt, 300_000)
    return f"{salt.hex()}${digest.hex()}"


def set_pin(pin: str) -> None:
    with db.connect() as conn:
        db.kv_set(conn, PIN_KEY, hash_pin(pin))
    with _lock:
        _unlocks.clear()


def _stored() -> str | None:
    with db.connect() as conn:
        return db.kv_get(conn, PIN_KEY)


def _check(pin: str) -> bool:
    stored = _stored()
    if not stored:
        return False
    salt, _ = stored.split("$", 1)
    return hmac.compare_digest(hash_pin(pin, bytes.fromhex(salt)), stored)


@router.get("/terminal")
def terminal_state():
    return {"pin_set": bool(_stored())}


class PinIn(BaseModel):
    pin: str


@router.post("/unlock")
def unlock(body: PinIn):
    now = time.time()
    with _lock:
        _fails[:] = [t for t in _fails if now - t < LOCKOUT]
        if len(_fails) >= MAX_FAILS:
            raise HTTPException(429, "too many wrong PINs; try again in 10 minutes")
    if not _stored():
        raise HTTPException(409, "no PIN set: run `jarvis set-pin` in container 202")
    if not _check(body.pin[:64]):
        with _lock:
            _fails.append(now)
        db.audit("web-terminal", "unlock", "owner", {}, False, "wrong PIN")
        raise HTTPException(403, "wrong PIN")
    key = secrets.token_urlsafe(24)
    with _lock:
        _fails.clear()
        for k in [k for k, exp in _unlocks.items() if exp < now]:
            del _unlocks[k]
        _unlocks[key] = now + UNLOCK_TTL
    db.audit("web-terminal", "unlock", "owner", {}, True, "unlocked")
    return {"unlock": key, "expires": now + UNLOCK_TTL}


@router.post("/lock")
def lock(x_unlock: str = Header(default="")):
    with _lock:
        _unlocks.pop(x_unlock, None)
    return {"ok": True}


def require_unlock(key: str) -> None:
    """423 unless `key` is a live unlock key; using it keeps it open."""
    with _lock:
        exp = _unlocks.get(key)
        if not exp or exp < time.time():
            _unlocks.pop(key, None)
            raise HTTPException(423, "locked: enter the PIN")
        _unlocks[key] = time.time() + UNLOCK_TTL


@router.post("/exec")
def web_exec(body: ExecIn, request: Request, x_unlock: str = Header(default="")):
    require_unlock(x_unlock)
    return owner_exec(body, request, "web-terminal")


@router.post("/approvals/{rid}/approve")
def web_approve(rid: str, x_unlock: str = Header(default="")):
    """Approving from the browser needs the PIN too (the phone uses the fingerprint)."""
    require_unlock(x_unlock)
    try:
        return approvals.approve(rid, None)
    except approvals.ApprovalError as exc:
        raise HTTPException(exc.status, str(exc))


# --- quick commands: shared by the app's and the web page's terminal ---------------------

QUICK_KEY = "quick_commands"
DEFAULT_QUICK = [{"label": "Disk", "command": "df -h"}, {"label": "Memory", "command": "free -h"},
                 {"label": "Failed services", "command": "systemctl --failed --no-pager"},
                 {"label": "Recent errors", "command": "journalctl -p err -n 30 --no-pager"}]


class QuickCmd(BaseModel):
    label: str
    command: str


@router.get("/quick")
def quick_get():
    with db.connect() as conn:
        raw = db.kv_get(conn, QUICK_KEY)
    return json.loads(raw) if raw else DEFAULT_QUICK


@router.put("/quick")
def quick_put(body: list[QuickCmd]):
    items = [{"label": q.label.strip()[:40], "command": q.command.strip()[:2000]}
             for q in body[:40] if q.label.strip() and q.command.strip()]
    with db.connect() as conn:
        db.kv_set(conn, QUICK_KEY, json.dumps(items, ensure_ascii=False))
    return items
