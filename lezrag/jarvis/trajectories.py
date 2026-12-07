"""Training data for a local model: every agent run saved whole, with how it turned out.

A run is one answer from Lezrag: the messages the model saw (system prompt, earlier turns, the
owner's message) and everything it did on the way (tool calls, tool results, the answer). The
tool definitions it was offered are stored once per distinct set, in `tool_specs`.

How a run turned out comes from:
  rating     the owner's 👍 (+1) / 👎 (-1) in the app, or `jarvis rate`
  approvals  the approval requests the run created; their status (done, denied, ...) is read at export
  status     done | max_steps | error | abandoned
  nudged     the model claimed it sent an approval request without calling a tool, and was corrected

Content is redacted when saved, and again when exported. Nothing leaves the server except through
`jarvis dataset export`.
"""
from __future__ import annotations

import hashlib
import json
import sys
import time
from typing import IO

from . import db
from .redact import redact

SCHEMA = """
CREATE TABLE IF NOT EXISTS trajectories (
    id         TEXT PRIMARY KEY,   -- the run id (agent.run)
    ts         REAL NOT NULL,
    source     TEXT NOT NULL,      -- api | diagnose | ntfy | agent (cli)
    conv       TEXT NOT NULL,      -- conversation id, '' outside a saved conversation
    models     TEXT NOT NULL,      -- JSON list: the model that answered each step
    tier       TEXT NOT NULL,      -- highest permission the run had
    start      INTEGER NOT NULL,   -- index in `messages` of this run's user message (before it: context)
    messages   TEXT NOT NULL,      -- JSON, OpenAI chat format, tool calls included
    specs      TEXT NOT NULL,      -- tool_specs.hash
    approvals  TEXT NOT NULL,      -- JSON list of approval ids this run created
    status     TEXT NOT NULL,
    nudged     INTEGER NOT NULL,
    steps      INTEGER NOT NULL,
    ms         INTEGER NOT NULL,
    rating     INTEGER,            -- +1 / -1 from the owner, NULL = not rated
    note       TEXT NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS trajectories_ts ON trajectories(ts);
CREATE TABLE IF NOT EXISTS tool_specs (
    hash   TEXT PRIMARY KEY,
    specs  TEXT NOT NULL
);
"""

# Every 10th run (by a stable hash of its id) is kept out of training, to test each new model on.
TEST_EVERY = 10


def _ensure(conn) -> None:
    conn.executescript(SCHEMA)


def _redact_messages(messages: list[dict]) -> list[dict]:
    out = []
    for m in messages:
        m = dict(m)
        if isinstance(m.get("content"), str):
            m["content"] = redact(m["content"])
        if m.get("tool_calls"):
            m["tool_calls"] = [{**c, "function": {**c["function"], "arguments": redact(c["function"].get("arguments") or "{}")}}
                               for c in m["tool_calls"]]
        out.append(m)
    return out


def save(*, run_id: str, source: str, conv: str, models: list[str], tier: str, start: int,
         messages: list[dict], specs: list[dict], approvals: list[str], status: str,
         nudged: bool, steps: int, ms: int) -> None:
    """Store one run. Never raises: losing a training example must not break an answer."""
    try:
        spec_json = json.dumps(specs, ensure_ascii=False, sort_keys=True)
        spec_hash = hashlib.sha256(spec_json.encode()).hexdigest()[:16]
        with db.connect() as conn:
            _ensure(conn)
            conn.execute("INSERT OR IGNORE INTO tool_specs (hash, specs) VALUES (?, ?)", (spec_hash, spec_json))
            conn.execute(
                "INSERT OR REPLACE INTO trajectories (id, ts, source, conv, models, tier, start, messages, specs, "
                "approvals, status, nudged, steps, ms) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                (run_id, time.time(), source, conv or "", json.dumps(models), tier, start,
                 json.dumps(_redact_messages(messages), ensure_ascii=False), spec_hash,
                 json.dumps(approvals), status, int(nudged), steps, ms),
            )
    except Exception as exc:  # noqa: BLE001
        print(f"trajectories: could not save run {run_id}: {type(exc).__name__}: {exc}", file=sys.stderr)


def rate(run_id: str, rating: int, note: str = "") -> bool:
    """The owner's verdict on an answer: 1 good, -1 bad, 0 clears it. False if the run is unknown."""
    value = None if rating == 0 else (1 if rating > 0 else -1)
    with db.connect() as conn:
        _ensure(conn)
        return conn.execute("UPDATE trajectories SET rating = ?, note = ? WHERE id = ?",
                            (value, note.strip()[:500], run_id)).rowcount > 0


def _approval_status(conn, ids: list[str]) -> dict[str, str]:
    if not ids:
        return {}
    marks = ",".join("?" * len(ids))
    return {r["id"]: r["status"] for r in conn.execute(f"SELECT id, status FROM approvals WHERE id IN ({marks})", ids)}


def _label(row, approvals: dict[str, str]) -> str:
    """good | bad | unrated. The owner's rating wins; otherwise a run that failed, was corrected,
    or had a request denied is bad, and the rest is unrated (usable, but not confirmed)."""
    if row["rating"] is not None:
        return "good" if row["rating"] > 0 else "bad"
    if row["status"] != "done" or row["nudged"] or "denied" in approvals.values() or "failed" in approvals.values():
        return "bad"
    if approvals and all(s == "done" for s in approvals.values()):
        return "good"   # the owner approved every action it asked for, and they ran
    return "unrated"


def split_of(run_id: str) -> str:
    return "test" if int(hashlib.sha256(run_id.encode()).hexdigest(), 16) % TEST_EVERY == 0 else "train"


def export(out: IO[str], *, labels: set[str] | None = None, since: float = 0) -> int:
    """Write runs as JSON lines: {"messages", "tools", "start", "meta"}. Redacted again on the way out.
    `labels` keeps only those labels (good / bad / unrated); None keeps everything."""
    n = 0
    with db.connect() as conn:
        _ensure(conn)
        specs = {r["hash"]: json.loads(r["specs"]) for r in conn.execute("SELECT hash, specs FROM tool_specs")}
        rows = conn.execute("SELECT * FROM trajectories WHERE ts >= ? ORDER BY ts", (since,)).fetchall()
        for row in rows:
            approvals = _approval_status(conn, json.loads(row["approvals"]))
            label = _label(row, approvals)
            if labels and label not in labels:
                continue
            record = {
                "messages": _redact_messages(json.loads(row["messages"])),
                "tools": specs.get(row["specs"], []),
                "start": row["start"],
                "meta": {
                    "id": row["id"], "ts": row["ts"], "source": row["source"], "models": json.loads(row["models"]),
                    "tier": row["tier"], "status": row["status"], "nudged": bool(row["nudged"]),
                    "steps": row["steps"], "ms": row["ms"], "rating": row["rating"], "note": redact(row["note"]),
                    "approvals": approvals, "label": label, "split": split_of(row["id"]),
                },
            }
            out.write(json.dumps(record, ensure_ascii=False) + "\n")
            n += 1
    return n


def stats() -> dict:
    with db.connect() as conn:
        _ensure(conn)
        rows = conn.execute("SELECT * FROM trajectories").fetchall()
        labels: dict[str, int] = {}
        sources: dict[str, int] = {}
        models: dict[str, int] = {}
        steps = 0
        for row in rows:
            label = _label(row, _approval_status(conn, json.loads(row["approvals"])))
            labels[label] = labels.get(label, 0) + 1
            sources[row["source"]] = sources.get(row["source"], 0) + 1
            for m in set(json.loads(row["models"])):
                models[m] = models.get(m, 0) + 1
            steps += row["steps"]
        first = min((r["ts"] for r in rows), default=None)
        return {"runs": len(rows), "tool_calls": steps, "labels": labels, "sources": sources, "models": models,
                "rated": sum(1 for r in rows if r["rating"] is not None),
                "test_runs": sum(1 for r in rows if split_of(r["id"]) == "test"),
                "since": time.strftime("%Y-%m-%d %H:%M", time.localtime(first)) if first else None}
