"""SQLite store: alert state, an event log, and an audit row for every tool call."""
from __future__ import annotations

import json
import sqlite3
import time
from contextlib import contextmanager
from typing import Iterator

from .config import settings

SCHEMA = """
CREATE TABLE IF NOT EXISTS alerts (
    key        TEXT PRIMARY KEY,
    firing     INTEGER NOT NULL,
    severity   TEXT NOT NULL,
    message    TEXT NOT NULL,
    since      REAL NOT NULL,
    last_sent  REAL NOT NULL
);
CREATE TABLE IF NOT EXISTS events (
    id       INTEGER PRIMARY KEY,
    ts       REAL NOT NULL,
    kind     TEXT NOT NULL,
    key      TEXT,
    message  TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS audit (
    id       INTEGER PRIMARY KEY,
    ts       REAL NOT NULL,
    source   TEXT NOT NULL,
    tool     TEXT NOT NULL,
    tier     TEXT NOT NULL,
    args     TEXT NOT NULL,
    ok       INTEGER NOT NULL,
    result   TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS kv (
    key    TEXT PRIMARY KEY,
    value  TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS facts (
    id    INTEGER PRIMARY KEY,
    ts    REAL NOT NULL,
    fact  TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS approvals (
    id          TEXT PRIMARY KEY,
    token_hash  TEXT NOT NULL,
    created     REAL NOT NULL,
    expires     REAL NOT NULL,
    source      TEXT NOT NULL,
    tool        TEXT NOT NULL,
    args        TEXT NOT NULL,
    plan        TEXT NOT NULL,
    status      TEXT NOT NULL,      -- pending | running | done | failed | denied | expired
    snapshot    TEXT,
    result      TEXT
);
CREATE TABLE IF NOT EXISTS conversations (
    id       TEXT PRIMARY KEY,
    title    TEXT NOT NULL,
    created  REAL NOT NULL,
    updated  REAL NOT NULL,
    source   TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS messages (
    id         INTEGER PRIMARY KEY,
    conv       TEXT NOT NULL,
    ts         REAL NOT NULL,
    role       TEXT NOT NULL,
    text       TEXT NOT NULL,
    approvals  TEXT NOT NULL DEFAULT '[]'
);
CREATE INDEX IF NOT EXISTS messages_conv ON messages(conv, id);
CREATE INDEX IF NOT EXISTS events_ts ON events(ts);
"""


@contextmanager
def connect() -> Iterator[sqlite3.Connection]:
    path = settings().db_path
    path.parent.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(path, timeout=10)
    conn.row_factory = sqlite3.Row
    conn.executescript(SCHEMA)
    try:
        yield conn
        conn.commit()
    finally:
        conn.close()


def event(conn: sqlite3.Connection, kind: str, message: str, key: str | None = None) -> None:
    conn.execute(
        "INSERT INTO events (ts, kind, key, message) VALUES (?, ?, ?, ?)",
        (time.time(), kind, key, message),
    )


def audit(source: str, tool: str, tier: str, args: dict, ok: bool, result: str) -> None:
    with connect() as conn:
        conn.execute(
            "INSERT INTO audit (ts, source, tool, tier, args, ok, result) VALUES (?, ?, ?, ?, ?, ?, ?)",
            (time.time(), source, tool, tier, json.dumps(args, ensure_ascii=False), int(ok), result[:2000]),
        )


def kv_get(conn: sqlite3.Connection, key: str) -> str | None:
    row = conn.execute("SELECT value FROM kv WHERE key = ?", (key,)).fetchone()
    return row["value"] if row else None


def kv_set(conn: sqlite3.Connection, key: str, value: str) -> None:
    conn.execute(
        "INSERT INTO kv (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value",
        (key, value),
    )
