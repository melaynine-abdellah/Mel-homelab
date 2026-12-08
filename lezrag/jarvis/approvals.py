"""Approval flow for destructive tools.

request(): store the request with a random one-time token (only its hash is
kept), and send an ntfy notification with Approve / Deny buttons that POST to
the Jarvis API. decide(): verify the token and expiry, then on approval take
an automatic snapshot (if the tool names a container), run the tool, and
report the result.
"""
from __future__ import annotations

import hashlib
import hmac
import json
import secrets
import time

from . import db, notify
from .config import settings
from .registry import REGISTRY, Tool
from .i18n import t, t as tr


def _hash(token: str) -> str:
    return hashlib.sha256(token.encode()).hexdigest()


def _plan(t: Tool, args: dict) -> str:
    if t.name == "run_command":
        where = tr("the server itself (host)", "السيرفر نفسه (host)") if str(args.get("target")) == "host" else tr(f"container {args.get('target')}", f"الحاوية {args.get('target')}")
        return "\n".join([tr("Tool: run_command", "الأداة: run_command"), tr(f"Where: {where}", f"أين: {where}"),
                          tr(f"Why: {args.get('reason', '')}", f"لماذا: {args.get('reason', '')}"),
                          tr("Command:", "الأمر:"), str(args.get("command", ""))])
    lines = [tr(f"Tool: {t.name}", f"الأداة: {t.name}"), tr(f"Description: {t.description}", f"الوصف: {t.description}")]
    lines += [f"{k}: {v}" for k, v in args.items() if k != "content"]
    if t.snapshot_vmid:
        lines.append(tr(f"Before running: automatic snapshot of container {t.snapshot_vmid(args)}", f"قبل التنفيذ: لقطة تلقائية للحاوية {t.snapshot_vmid(args)}"))
    if t.name == "propose_runbook_change":
        from .tools_memory import runbook_diff
        lines.append(tr("Change:\n", "التغيير:\n") + (runbook_diff(args["name"], args["content"])[:2500] or tr("(no change)", "(بلا تغيير)")))
    return "\n".join(lines)


# direct.SOURCE: a command the owner typed in the chat. They are looking at its card already, so its phone
# notices come without sound (still sent: they are the owner's record of what ran).
TYPED = "chat-cmd"


def request(t: Tool, args: dict, source: str) -> dict:
    s = settings()
    rid = secrets.token_hex(4)
    token = secrets.token_urlsafe(24)
    now = time.time()
    plan = _plan(t, args)
    with db.connect() as conn:
        conn.execute(
            "INSERT INTO approvals (id, token_hash, created, expires, source, tool, args, plan, status) "
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'pending')",
            (rid, _hash(token), now, now + s.approval_ttl_min * 60, source, t.name,
             json.dumps(args, ensure_ascii=False), plan),
        )
        db.event(conn, "approval", tr(f"Approval request {rid}: {t.name}", f"طلب موافقة {rid}: {t.name}"), f"approval.{rid}")
    base = f"{s.api_public_url}/approvals/{rid}"
    notify.send(
        tr(f"🔐 Lezrag needs your approval ({rid})", f"🔐 لزرگ يطلب موافقتك ({rid})"),
        f"{plan}\n\n" + tr(f"The request expires in {s.approval_ttl_min} minutes.", f"تنتهي صلاحية الطلب بعد {s.approval_ttl_min} دقائق."),
        "low" if source == TYPED else "high", ["lock"],
        # No secret in the message: the app reads only the id from these addresses and decides through the API,
        # after the fingerprint. (They used to carry ?t=<token>, which let any ntfy reader approve.)
        actions=[
            {"action": "http", "label": tr("✅ Approve", "✅ موافقة"), "url": f"{base}/approve", "method": "POST",
             "clear": True},
            {"action": "http", "label": tr("❌ Deny", "❌ رفض"), "url": f"{base}/deny", "method": "POST", "clear": True},
        ],
    )
    return {"pending_approval": rid, "status": "sent to the owner's phone for approval",
            "expires_in_min": s.approval_ttl_min}


class ApprovalError(Exception):
    def __init__(self, status: int, message: str):
        super().__init__(message)
        self.status = status


def _claim(rid: str, token: str | None, new_status: str) -> dict:
    """Atomically move a pending, unexpired request with a valid token to new_status.

    token=None means the caller already proved it is the owner (the app's API
    token, behind a fingerprint check on the phone)."""
    with db.connect() as conn:
        row = conn.execute("SELECT * FROM approvals WHERE id = ?", (rid,)).fetchone()
        if row is None:
            raise ApprovalError(404, "unknown request")
        if token is not None and not hmac.compare_digest(row["token_hash"], _hash(token or "")):
            raise ApprovalError(403, "unknown request or bad token")
        if row["status"] != "pending":
            raise ApprovalError(409, f"request already {row['status']}")
        if time.time() > row["expires"]:
            conn.execute("UPDATE approvals SET status = 'expired' WHERE id = ?", (rid,))
            raise ApprovalError(410, "request expired")
        cur = conn.execute("UPDATE approvals SET status = ? WHERE id = ? AND status = 'pending'", (new_status, rid))
        if cur.rowcount != 1:
            raise ApprovalError(409, "request already handled")
        return dict(row)


def deny(rid: str, token: str | None) -> dict:
    row = _claim(rid, token, "denied")
    with db.connect() as conn:
        db.event(conn, "approval", tr(f"Request {rid} denied: {row['tool']}", f"رُفض الطلب {rid}: {row['tool']}"), f"approval.{rid}")
    db.audit("approval", row["tool"], "destructive", json.loads(row["args"]), False, "denied by owner")
    notify.send(tr(f"🚫 Lezrag: denied ({rid})", f"🚫 لزرگ: رُفض ({rid})"), tr(f"{row['tool']} will not run.", f"لن يُنفَّذ {row['tool']}."), "low", ["no_entry"])
    return {"id": rid, "status": "denied"}


def approve(rid: str, token: str | None) -> dict:
    from . import tools
    from .tools_proxmox import auto_snapshot

    row = _claim(rid, token, "running")
    t = REGISTRY[row["tool"]]
    args = json.loads(row["args"])
    snap = None
    try:
        if t.snapshot_vmid:
            snap = auto_snapshot(t.snapshot_vmid(args), t.name)
        result = tools.execute(t.name, args, source=f"approval:{rid}", approved=True, quiet=row["source"] == TYPED)
        status, text = "done", json.dumps(result, ensure_ascii=False, default=str)
    except Exception as exc:
        status, text = "failed", f"{type(exc).__name__}: {exc}"
    with db.connect() as conn:
        conn.execute("UPDATE approvals SET status = ?, snapshot = ?, result = ? WHERE id = ?",
                     (status, snap, text[:4000], rid))
        db.event(conn, "approval", tr(f"Request {rid} ({t.name}): {status}", f"الطلب {rid} ({t.name}): {status}"), f"approval.{rid}")
    icon = "✅" if status == "done" else "❌"
    extra = tr(f"\nSnapshot before running: {snap}", f"\nاللقطة قبل التنفيذ: {snap}") if snap else ""
    notify.send(tr(f"{icon} Lezrag: {t.name} ({rid})", f"{icon} لزرگ: {t.name} ({rid})"), f"{text[:600]}{extra}",
                "low" if row["source"] == TYPED else "default", [])
    return {"id": rid, "status": status, "snapshot": snap, "result": text[:2000]}


def pending() -> list[dict]:
    with db.connect() as conn:
        conn.execute("UPDATE approvals SET status = 'expired' WHERE status = 'pending' AND expires < ?",
                     (time.time(),))
        rows = conn.execute("SELECT id, created, tool, args, status FROM approvals "
                            "ORDER BY created DESC LIMIT 20").fetchall()
    return [dict(r) for r in rows]


def details(rid: str) -> dict:
    """Everything the app's approval screen shows."""
    with db.connect() as conn:
        row = conn.execute("SELECT id, created, expires, source, tool, args, plan, status, snapshot, result "
                           "FROM approvals WHERE id = ?", (rid,)).fetchone()
    if row is None:
        raise ApprovalError(404, "unknown request")
    out = dict(row)
    out["args"] = json.loads(out["args"])
    out["now"] = time.time()
    if out["status"] == "pending" and time.time() > out["expires"]:
        out["status"] = "expired"
    t = REGISTRY.get(out["tool"])
    out["description"] = t.description if t else ""
    if out["tool"] == "propose_runbook_change":
        from .tools_memory import runbook_diff
        try:
            out["diff"] = runbook_diff(out["args"]["name"], out["args"]["content"])
        except Exception as exc:
            out["diff"] = f"(diff unavailable: {exc})"
    return out
