"""Talk to Jarvis from the ntfy app: messages you send to the `jarvis` topic
are answered in the same topic.

Runs as a thread in the API service. It follows the topic's JSON stream; a
message is treated as yours when it lacks the `jarvis-bot` tag that every
message Jarvis publishes carries (see notify.py). Sending to the topic needs
an ntfy account with write access, so only you can command Jarvis.
"""
from __future__ import annotations

import json
import sys
import time

import requests

from . import db, notify
from .config import settings
from .i18n import t

BOT_TAG = "jarvis-bot"
SESSION_IDLE = 3600  # start a fresh conversation after an hour of silence


def _handle(agent_box: dict, text: str) -> None:
    from .agent import Agent
    from .llm import NoProvider

    now = time.time()
    if agent_box.get("agent") is None or now - agent_box.get("last", 0) > SESSION_IDLE or text.strip() in {"/new", "جديد"}:
        agent_box["agent"] = Agent(source="ntfy", extra_system=(
            "The owner is talking to you from phone notifications: write short plain text, no Markdown or tables."))
        if text.strip() in {"/new", "جديد"}:
            notify.send(t("🤖 Lezrag", "🤖 لزرگ"), t("Started a new conversation.", "بدأت محادثة جديدة."), "low")
            return
    agent_box["last"] = now
    try:
        answer = agent_box["agent"].ask(text[:4000])
    except NoProvider as exc:
        answer = t(f"Could not reach the model: {exc}", f"تعذّر الوصول إلى النموذج: {exc}")
    except Exception as exc:
        answer = t(f"Error: {type(exc).__name__}: {exc}", f"حدث خطأ: {type(exc).__name__}: {exc}")
    notify.send(t("🤖 Lezrag", "🤖 لزرگ"), _plain(answer) or t("(no reply)", "(بلا رد)"), "default")


def _plain(text: str) -> str:
    """ntfy shows Markdown as raw text: drop emphasis/code markers and table rules."""
    import re

    text = re.sub(r"(\*\*|__|`)", "", text or "")
    text = re.sub(r"^\s*\|?\s*:?-{3,}.*$", "", text, flags=re.M)        # table separator rows
    text = re.sub(r"^\s*\|(.*)\|\s*$", lambda m: " · ".join(c.strip() for c in m.group(1).split("|")),
                  text, flags=re.M)                                        # table rows -> "a · b · c"
    text = re.sub(r"^#{1,6}\s*", "", text, flags=re.M)
    return re.sub(r"\n{3,}", "\n\n", text).strip()


def run_forever() -> None:
    s = settings()
    headers = {"Authorization": f"Bearer {s.ntfy_token}"} if s.ntfy_token else {}
    url = f"{s.ntfy_url}/{s.ntfy_topic}/json"
    agent_box: dict = {}
    with db.connect() as conn:
        since = db.kv_get(conn, "listener.since") or str(int(time.time()))
    while True:
        try:
            with requests.get(url, params={"since": since}, headers=headers, stream=True, timeout=(10, 90)) as r:
                r.raise_for_status()
                for line in r.iter_lines():
                    if not line:
                        continue
                    msg = json.loads(line)
                    if msg.get("event") != "message":
                        continue
                    since = msg["id"]
                    with db.connect() as conn:
                        db.kv_set(conn, "listener.since", since)
                    if BOT_TAG in (msg.get("tags") or []) or not (msg.get("message") or "").strip():
                        continue
                    _handle(agent_box, msg["message"])
        except requests.RequestException as exc:
            # 90s read timeout without keepalive, ntfy restart, network blip: reconnect
            if not isinstance(exc, (requests.ReadTimeout, requests.ConnectionError)):
                print(f"listener: {exc}", file=sys.stderr)
            time.sleep(3)
        except Exception as exc:
            print(f"listener: {type(exc).__name__}: {exc}", file=sys.stderr)
            time.sleep(5)
