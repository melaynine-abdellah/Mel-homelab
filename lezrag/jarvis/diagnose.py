"""Diagnosis before action: when the monitor raises an alert, the API service's
worker reads logs, history and runbooks with READ-only tools, and sends a
suggested fix to the phone. It never executes anything.
"""
from __future__ import annotations

import sys
import time

from . import db, notify
from .registry import Tier
from .i18n import t

PROMPT = """Alert from the monitor:
Key: {key}
Message: {message}

Diagnose the cause using read-only tools only: the container's state, its logs (container_logs, container_failed_units),
Docker containers inside it if needed, past failures of the same key (alert_history), what you remember (server_memory), and the runbooks.
Then write a short reply in this shape (headings translated to the answer language):
Likely cause: ...
Evidence: ... (one or two lines from the logs or the history)
Suggested fix: numbered steps, naming the tool if Lezrag has one
Do not run anything."""

MIN_INTERVAL = 3600  # one diagnosis per alert key per hour


def queue(conn, key: str, message: str) -> None:
    """Called by the monitor (inside its DB transaction) when an alert starts firing."""
    last = float(db.kv_get(conn, f"diag.last.{key}") or 0)
    if time.time() - last >= MIN_INTERVAL:
        db.kv_set(conn, f"diag.last.{key}", str(time.time()))
        db.event(conn, "diag_request", message, key)


def run(key: str, message: str) -> str:
    from .agent import Agent

    agent = Agent(complex=True, max_tier=Tier.READ, source="diagnose")
    answer = agent.ask(PROMPT.format(key=key, message=message))
    with db.connect() as conn:
        db.event(conn, "diagnosis", answer[:3000], key)
    notify.send(t(f"🩺 Lezrag: diagnosis «{key}»", f"🩺 لزرگ: تشخيص «{key}»"), answer, "default", ["stethoscope"])
    return answer


def work_once() -> int:
    """Process queued diagnosis requests; returns how many ran."""
    with db.connect() as conn:
        last_id = int(db.kv_get(conn, "diag.last_id") or 0)
        rows = conn.execute("SELECT id, key, message FROM events WHERE kind = 'diag_request' AND id > ? "
                            "ORDER BY id", (last_id,)).fetchall()
        if rows:
            db.kv_set(conn, "diag.last_id", str(rows[-1]["id"]))
    for r in rows:
        try:
            run(r["key"], r["message"])
        except Exception as exc:
            print(f"diagnose {r['key']} failed: {exc}", file=sys.stderr)
    return len(rows)
