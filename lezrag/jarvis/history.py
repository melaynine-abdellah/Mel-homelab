"""Saved conversations with Jarvis, shared by the app and the web page.

A conversation is created by its first message. Roles:
  user       what the owner wrote (or said, transcribed)
  assistant  Jarvis's answer; `approvals` lists the approval cards it created
  note       a system note fed to Jarvis (e.g. "the owner approved X"): kept for context, hidden in the UI
"""
from __future__ import annotations

import json
import time

from . import db
from .i18n import t

CONTEXT_MESSAGES = 40      # how much of an old conversation Jarvis re-reads when it is reopened


def add(conv: str, role: str, text: str, approvals: list[str] | None = None, source: str = "app") -> None:
    with db.connect() as conn:
        now = time.time()
        if not conn.execute("SELECT 1 FROM conversations WHERE id = ?", (conv,)).fetchone():
            title = " ".join(text.split())[:60] if role == "user" else t("Conversation", "محادثة")
            conn.execute("INSERT INTO conversations (id, title, created, updated, source) VALUES (?, ?, ?, ?, ?)",
                         (conv, title or t("Conversation", "محادثة"), now, now, source))
        conn.execute("INSERT INTO messages (conv, ts, role, text, approvals) VALUES (?, ?, ?, ?, ?)",
                     (conv, now, role, text, json.dumps(approvals or [])))
        conn.execute("UPDATE conversations SET updated = ? WHERE id = ?", (now, conv))


def listing(q: str = "", limit: int = 100) -> list[dict]:
    with db.connect() as conn:
        sql = ("SELECT c.id, c.title, c.created, c.updated, c.source, "
               "(SELECT COUNT(*) FROM messages m WHERE m.conv = c.id AND m.role != 'note') AS count, "
               "(SELECT text FROM messages m WHERE m.conv = c.id AND m.role = 'assistant' ORDER BY m.id DESC LIMIT 1) AS last "
               "FROM conversations c")
        args: list = []
        if q:
            sql += " WHERE c.title LIKE ? OR c.id IN (SELECT conv FROM messages WHERE text LIKE ?)"
            args += [f"%{q}%", f"%{q}%"]
        sql += " ORDER BY c.updated DESC LIMIT ?"
        rows = conn.execute(sql, (*args, max(1, min(limit, 500)))).fetchall()
        return [{**dict(r), "last": (r["last"] or "")[:140]} for r in rows]


def get(conv: str, notes: bool = False) -> dict | None:
    with db.connect() as conn:
        c = conn.execute("SELECT id, title, created, updated, source FROM conversations WHERE id = ?", (conv,)).fetchone()
        if not c:
            return None
        rows = conn.execute("SELECT ts, role, text, approvals FROM messages WHERE conv = ? ORDER BY id", (conv,)).fetchall()
        msgs = [{"ts": r["ts"], "role": r["role"], "text": r["text"], "approvals": json.loads(r["approvals"] or "[]")}
                for r in rows if notes or r["role"] != "note"]
        return {**dict(c), "messages": msgs}


def rename(conv: str, title: str) -> bool:
    with db.connect() as conn:
        return conn.execute("UPDATE conversations SET title = ? WHERE id = ?", (title.strip()[:80], conv)).rowcount > 0


def delete(conv: str) -> bool:
    with db.connect() as conn:
        conn.execute("DELETE FROM messages WHERE conv = ?", (conv,))
        return conn.execute("DELETE FROM conversations WHERE id = ?", (conv,)).rowcount > 0


def context(conv: str) -> list[dict]:
    """Earlier turns as chat messages, so a reopened conversation continues where it stopped."""
    c = get(conv, notes=True)
    if not c:
        return []
    out = []
    for m in c["messages"][-CONTEXT_MESSAGES:]:
        text = m["text"]
        if m["role"] == "assistant" and m["approvals"]:
            text += "\n[approval requests you created: " + ", ".join(m["approvals"]) + "]"
        out.append({"role": "assistant" if m["role"] == "assistant" else "user", "content": text})
    return out
