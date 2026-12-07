"""Language of everything the owner reads or hears: English by default, Arabic on request.

One setting for the whole server (kv "lang"), switched from the app or the web page. Notifications,
Lezrag's answers and the web page follow it. t(en, ar) picks the text for the current language.
"""
from __future__ import annotations

import time

from . import db

LANGS = ("en", "ar")
_cache = {"lang": None, "at": 0.0}


def lang() -> str:
    if _cache["lang"] and time.time() - _cache["at"] < 5:
        return _cache["lang"]
    try:
        with db.connect() as conn:
            value = db.kv_get(conn, "lang") or "en"
    except Exception:
        value = _cache["lang"] or "en"
    _cache.update(lang=value if value in LANGS else "en", at=time.time())
    return _cache["lang"]


def set_lang(value: str) -> str:
    if value not in LANGS:
        raise ValueError(f"lang must be one of {LANGS}")
    with db.connect() as conn:
        db.kv_set(conn, "lang", value)
    _cache.update(lang=value, at=time.time())
    return value


def t(en: str, ar: str) -> str:
    return ar if lang() == "ar" else en
