"""Strip secrets from text before it leaves the server (to an LLM provider)."""
from __future__ import annotations

import re

_PATTERNS: list[tuple[re.Pattern[str], str]] = [
    (re.compile(r"-----BEGIN [A-Z ]*PRIVATE KEY-----.*?-----END [A-Z ]*PRIVATE KEY-----", re.S), "[REDACTED PRIVATE KEY]"),
    (re.compile(r"PVEAPIToken=\S+"), "PVEAPIToken=[REDACTED]"),
    (re.compile(r"(?i)\b(bearer|basic)\s+[A-Za-z0-9._~+/=-]{8,}"), r"\1 [REDACTED]"),
    # key=value / "key": "value" where the key looks secret
    (re.compile(r"(?i)([\"']?[\w.-]*(?:pass(?:word|wd)?|secret|token|api[_-]?key|private[_-]?key|auth)[\w.-]*[\"']?\s*[:=]\s*)([\"']?)[^\s\"',}]{4,}\2"),
     r"\1\2[REDACTED]\2"),
    # well-known key formats
    (re.compile(r"\b(?:gsk|sk|sk-or|sk-ant|ghp|gho|ghs|xox[bpa])[-_][A-Za-z0-9_-]{16,}"), "[REDACTED KEY]"),
    (re.compile(r"\bAIza[0-9A-Za-z_-]{30,}"), "[REDACTED KEY]"),
    (re.compile(r"\bAQ\.[A-Za-z0-9_-]{20,}"), "[REDACTED KEY]"),
    (re.compile(r"\btk_[A-Za-z0-9]{20,}"), "[REDACTED KEY]"),
    # UUID-shaped secrets (Proxmox token secrets)
    (re.compile(r"\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b"), "[REDACTED UUID]"),
]


def redact(text: str) -> str:
    for pattern, repl in _PATTERNS:
        text = pattern.sub(repl, text)
    return text
