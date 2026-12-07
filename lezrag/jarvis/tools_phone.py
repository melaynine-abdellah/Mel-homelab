"""Lezrag calling the owner's phone: now, or later ("call me in 20 minutes").

A call is an ntfy message tagged "telephone_receiver"; the Android app rings for it like a phone call,
whatever its call setting, because the owner asked for it. Later calls are kept in the database and
placed by the monitor, which runs every minute, so they survive restarts.
"""
from __future__ import annotations

import json
import time

from . import db, notify
from .i18n import t
from .registry import Tier, obj, tool

KEY = "scheduled_calls"
MAX_DELAY_MIN = 7 * 24 * 60
_last = {"at": 0.0}


def _load(conn) -> list[dict]:
    try:
        return json.loads(db.kv_get(conn, KEY) or "[]")
    except ValueError:
        return []


def _ring(message: str) -> bool:
    return notify.send(t("📞 Lezrag is calling", "📞 لزرگ يتصل"), message.strip()[:600] or t("You asked me to call.", "طلبت مني أن أتصل."),
                       "high", tags=["telephone_receiver"])


@tool("call_owner",
      "Ring the owner's phone with a real incoming call from you, now or after a delay. Use it whenever the owner "
      "asks you to call them (\"call me\", \"call me in 10 minutes\", \"call me at 9 if X\" -> pick the delay), or to "
      "reach them about something they asked you to watch. `message` is what you will say first when they answer.",
      obj({"message": {"type": "string", "description": "what to tell the owner when they pick up"},
           "delay_minutes": {"type": "number", "description": "0 = now; otherwise minutes from now (max 10080)"}},
          ["message"]),
      tier=Tier.READ, domain="phone")
def call_owner(message: str, delay_minutes: float = 0) -> dict:
    delay = max(0.0, min(float(delay_minutes or 0), MAX_DELAY_MIN))
    if delay < 0.5:
        if time.time() - _last["at"] < 60:      # the model sometimes calls twice in one answer: ring once
            return {"calling": True, "note": "the phone is already ringing; do not call again"}
        ok = _ring(message)
        if ok:
            _last["at"] = time.time()
        return {"calling": ok, "note": "the phone is ringing now" if ok else "could not reach the phone (ntfy)"}
    at = time.time() + delay * 60
    with db.connect() as conn:
        calls = _load(conn)
        calls.append({"at": at, "message": message.strip()[:600]})
        db.kv_set(conn, KEY, json.dumps(calls, ensure_ascii=False))
    return {"scheduled": True, "at": time.strftime("%Y-%m-%d %H:%M", time.localtime(at)),
            "note": "the monitor places the call within a minute of that time"}


@tool("scheduled_calls", "Calls to the owner you have scheduled and not placed yet.", domain="phone")
def scheduled_calls() -> list[dict]:
    with db.connect() as conn:
        return [{"index": i, "at": time.strftime("%Y-%m-%d %H:%M", time.localtime(c["at"])), "message": c["message"]}
                for i, c in enumerate(sorted(_load(conn), key=lambda c: c["at"]))]


@tool("cancel_scheduled_call", "Cancel a scheduled call by its index from scheduled_calls, or all with index -1.",
      obj({"index": {"type": "integer"}}, ["index"]), tier=Tier.READ, domain="phone")
def cancel_scheduled_call(index: int) -> dict:
    with db.connect() as conn:
        calls = sorted(_load(conn), key=lambda c: c["at"])
        if int(index) == -1:
            removed, calls = calls, []
        elif 0 <= int(index) < len(calls):
            removed = [calls.pop(int(index))]
        else:
            return {"error": "no such scheduled call"}
        db.kv_set(conn, KEY, json.dumps(calls, ensure_ascii=False))
    return {"cancelled": len(removed)}


def place_due_calls() -> int:
    """Called by the monitor every minute: ring for every scheduled call whose time has come."""
    now = time.time()
    with db.connect() as conn:
        calls = _load(conn)
        due = [c for c in calls if c["at"] <= now]
        if not due:
            return 0
        db.kv_set(conn, KEY, json.dumps([c for c in calls if c["at"] > now], ensure_ascii=False))
    for c in due[:3]:                  # never a burst of rings
        _ring(c["message"])
    return len(due)
