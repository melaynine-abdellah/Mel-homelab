"""Server memory: monitor alerts and incident history, facts, runbooks, service checks."""
from __future__ import annotations

import difflib
import json
import re
import time

from . import db
from .config import settings
from .proxmox import tcp_check
from .registry import Tier, obj, tool

_RUNBOOK_RE = re.compile(r"^[a-z0-9][a-z0-9_-]{0,60}$")


def _t(ts: float) -> str:
    return time.strftime("%Y-%m-%d %H:%M", time.localtime(ts))


@tool("check_services", "TCP check of the configured web services (Coolify, MinIO, FileBrowser, ...).",
      domain="memory")
def check_services() -> list[dict]:
    out = []
    for name, host, port in settings().services:
        ok, ms = tcp_check(host, port)
        out.append({"service": name, "address": f"{host}:{port}", "up": ok, "latency_ms": ms})
    return out


@tool("active_alerts", "Alerts the monitor currently considers firing.", domain="memory")
def active_alerts() -> list[dict]:
    with db.connect() as conn:
        rows = conn.execute("SELECT key, severity, message, since FROM alerts WHERE firing = 1 ORDER BY since").fetchall()
    return [{"key": r["key"], "severity": r["severity"], "message": r["message"], "since": _t(r["since"])}
            for r in rows]


@tool("alert_history", "Past monitor events (alerts, recoveries, reboots, failed tasks, diagnoses), newest first. "
      "Filter by key prefix, e.g. 'ct.100' or 'svc.minio'.",
      obj({"key": {"type": "string", "description": "Optional key prefix"},
           "limit": {"type": "integer", "description": "1-100, default 20"}}), domain="memory")
def alert_history(key: str = "", limit: int = 20) -> list[dict]:
    limit = max(1, min(int(limit), 100))
    with db.connect() as conn:
        rows = conn.execute("SELECT ts, kind, key, message FROM events WHERE COALESCE(key, '') LIKE ? "
                            "ORDER BY ts DESC LIMIT ?", (f"{key}%", limit)).fetchall()
    return [{"time": _t(r["ts"]), "kind": r["kind"], "key": r["key"], "message": r["message"]} for r in rows]


@tool("server_memory", "What Jarvis remembers about the server: inventory (containers, IPs, services), "
      "how often each thing failed, and saved facts.", domain="memory")
def server_memory() -> dict:
    with db.connect() as conn:
        inv = db.kv_get(conn, "inventory")
        stats = conn.execute("SELECT key, COUNT(*) n, MAX(ts) last FROM events WHERE kind = 'alert' "
                             "GROUP BY key ORDER BY n DESC LIMIT 30").fetchall()
        facts = conn.execute("SELECT id, ts, fact FROM facts ORDER BY id").fetchall()
    return {
        "inventory": json.loads(inv) if inv else "not collected yet",
        "failure_counts": [{"key": r["key"], "alerts": r["n"], "last": _t(r["last"])} for r in stats],
        "facts": [{"id": r["id"], "saved": _t(r["ts"]), "fact": r["fact"]} for r in facts],
    }


@tool("remember_fact", "Save a lasting fact about the server (a fix, a quirk, an owner decision).",
      obj({"fact": {"type": "string"}}, ["fact"]), tier=Tier.REVERSIBLE, domain="memory")
def remember_fact(fact: str) -> dict:
    fact = fact.strip()[:1000]
    with db.connect() as conn:
        cur = conn.execute("INSERT INTO facts (ts, fact) VALUES (?, ?)", (time.time(), fact))
    return {"id": cur.lastrowid, "fact": fact}


@tool("forget_fact", "Delete a saved fact by id.", obj({"id": {"type": "integer"}}, ["id"]),
      tier=Tier.REVERSIBLE, domain="memory")
def forget_fact(id: int) -> dict:
    with db.connect() as conn:
        row = conn.execute("SELECT fact FROM facts WHERE id = ?", (int(id),)).fetchone()
        conn.execute("DELETE FROM facts WHERE id = ?", (int(id),))
    return {"deleted": int(id), "fact": row["fact"] if row else None}


# --- runbooks: written by the owner; Jarvis may only propose changes ------------

def _runbook_path(name: str):
    if not _RUNBOOK_RE.match(name or ""):
        raise ValueError("runbook name: lowercase letters, digits, _ or -")
    return settings().runbooks_dir / f"{name}.md"


@tool("list_runbooks", "Runbooks (owner-written procedures) available to follow.", domain="memory")
def list_runbooks() -> list[dict]:
    d = settings().runbooks_dir
    if not d.is_dir():
        return []
    return [{"name": p.stem, "title": (p.read_text(encoding="utf-8").splitlines() or [""])[0].lstrip("# ")}
            for p in sorted(d.glob("*.md"))]


@tool("read_runbook", "Read one runbook.", obj({"name": {"type": "string"}}, ["name"]), domain="memory")
def read_runbook(name: str) -> str:
    p = _runbook_path(name)
    if not p.is_file():
        raise ValueError(f"no runbook '{name}'")
    return p.read_text(encoding="utf-8")


def runbook_diff(name: str, content: str) -> str:
    p = _runbook_path(name)
    old = p.read_text(encoding="utf-8").splitlines() if p.is_file() else []
    return "\n".join(difflib.unified_diff(old, content.splitlines(), f"{name}.md", f"{name}.md (proposed)",
                                          lineterm="", n=1))


@tool("propose_runbook_change", "Propose a new runbook or a change to one. The owner sees the diff on the phone "
      "and the file is written only if approved.",
      obj({"name": {"type": "string"}, "content": {"type": "string", "description": "Full new Markdown content"},
           "reason": {"type": "string"}}, ["name", "content"]), tier=Tier.DESTRUCTIVE, domain="memory")
def propose_runbook_change(name: str, content: str, reason: str = "") -> dict:
    p = _runbook_path(name)
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(content.rstrip() + "\n", encoding="utf-8")
    return {"written": str(p)}
