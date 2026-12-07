"""Push notifications through the self-hosted ntfy server."""
from __future__ import annotations

import sys

import requests

from .config import settings

PRIORITY = {"min": 1, "low": 2, "default": 3, "high": 4, "urgent": 5}


def send(title: str, message: str, priority: str = "default", tags: list[str] | None = None,
         actions: list[dict] | None = None) -> bool:
    """Publish via ntfy's JSON API (UTF-8 safe for Arabic titles). Never raises."""
    s = settings()
    headers = {"Authorization": f"Bearer {s.ntfy_token}"} if s.ntfy_token else {}
    body = {
        "topic": s.ntfy_topic,
        "title": title,
        "message": message[:3900],
        "priority": PRIORITY.get(priority, 3),
        "tags": [*(tags or []), "jarvis-bot"],  # marks Jarvis's own messages for the listener
    }
    if actions:
        body["actions"] = actions
    try:
        r = requests.post(s.ntfy_url, json=body, headers=headers, timeout=10)
        r.raise_for_status()
        return True
    except requests.RequestException as exc:
        print(f"ntfy: failed to send '{title}': {exc}", file=sys.stderr)
        return False
