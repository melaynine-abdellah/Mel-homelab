"""The web and a task list, after opencode's webfetch, websearch and todowrite.

- web_fetch: a page as plain text (or the raw HTML), at most 5 MB downloaded and 30,000 characters returned.
- web_search: DuckDuckGo's HTML results page, so no key is needed.
- todo_write / todo_read: Lezrag's own list of steps for a long job, kept next to its database.
All three only read or touch Lezrag's own notes, so they run at once.
"""
from __future__ import annotations

import html
import json
import re
from urllib.parse import parse_qs, unquote, urlparse

import requests

from .config import settings
from .registry import ToolRefused, obj, tool

UA = "Mozilla/5.0 (X11; Linux x86_64) Lezrag/1.0"
MAX_BYTES = 5 * 1024 * 1024
MAX_CHARS = 30000
STATES = ("pending", "in_progress", "completed", "cancelled")


def html_to_text(page: str) -> str:
    """Readable text from HTML: drop scripts and styles, keep line breaks at block ends, links as 'text (url)'."""
    s = re.sub(r"(?is)<(script|style|noscript|svg|head)\b.*?</\1>", " ", page)
    s = re.sub(r"(?is)<!--.*?-->", " ", s)
    s = re.sub(r'(?is)<a\b[^>]*href="(https?://[^"]+)"[^>]*>(.*?)</a>', lambda m: f"{m.group(2)} ({m.group(1)})", s)
    s = re.sub(r"(?i)<(br|/p|/div|/li|/h[1-6]|/tr|/pre|/section|/article)\b[^>]*>", "\n", s)
    s = re.sub(r"(?i)<li\b[^>]*>", "\n- ", s)
    s = re.sub(r"(?i)<h([1-6])\b[^>]*>", lambda m: "\n" + "#" * int(m.group(1)) + " ", s)
    s = re.sub(r"<[^>]+>", " ", s)
    s = html.unescape(s)
    s = re.sub(r"[ \t\r\f\v]+", " ", s)
    s = re.sub(r" *\n *", "\n", s)
    return re.sub(r"\n{3,}", "\n\n", s).strip()


def ddg_results(page: str, limit: int = 8) -> list[dict]:
    out = []
    for m in re.finditer(r'(?is)<a[^>]+class="result__a"[^>]+href="([^"]+)"[^>]*>(.*?)</a>(.*?)(?=<a[^>]+class="result__a"|$)',
                         page):
        href = html.unescape(m.group(1))
        if "uddg=" in href:                               # DuckDuckGo's redirect link -> the real address
            href = unquote(parse_qs(urlparse(href).query).get("uddg", [href])[0])
        snip = re.search(r'(?is)class="result__snippet"[^>]*>(.*?)</a>', m.group(3))
        out.append({"title": html_to_text(m.group(2)), "url": href,
                    "snippet": html_to_text(snip.group(1)) if snip else ""})
        if len(out) >= limit:
            break
    return out


@tool("web_fetch", "Fetch a web page or API address and return it as text (or raw), up to 30,000 characters.",
      obj({"url": {"type": "string", "description": "http(s) address"},
           "format": {"type": "string", "description": "'text' (default) or 'raw'"}}, ["url"]),
      domain="memory")
def web_fetch(url: str, format: str = "text") -> dict:
    u = (url or "").strip()
    if urlparse(u).scheme not in ("http", "https"):
        raise ToolRefused("give an http(s) address")
    try:
        r = requests.get(u, headers={"User-Agent": UA}, timeout=25, stream=True)
        body = r.raw.read(MAX_BYTES, decode_content=True)
    except requests.RequestException as exc:
        raise RuntimeError(f"cannot fetch {u}: {exc}") from exc
    text = body.decode(r.encoding or "utf-8", errors="replace")
    ctype = r.headers.get("content-type", "")
    if format != "raw" and "html" in ctype:
        text = html_to_text(text)
    return {"url": r.url, "status": r.status_code, "content_type": ctype,
            "truncated": len(text) > MAX_CHARS, "content": text[:MAX_CHARS]}


@tool("web_search", "Search the web (DuckDuckGo) for up-to-date information: titles, addresses and snippets.",
      obj({"query": {"type": "string"}, "limit": {"type": "integer", "description": "1-10, default 8"}}, ["query"]),
      domain="memory")
def web_search(query: str, limit: int = 8) -> dict:
    if not (query or "").strip():
        raise ToolRefused("give a query")
    try:
        r = requests.post("https://html.duckduckgo.com/html/", data={"q": query}, headers={"User-Agent": UA}, timeout=20)
        r.raise_for_status()
    except requests.RequestException as exc:
        raise RuntimeError(f"search failed: {exc}") from exc
    return {"query": query, "results": ddg_results(r.text, max(1, min(int(limit or 8), 10)))}


def _todo_file():
    return settings().db_path.with_name("todo.json")


@tool("todo_write",
      "Keep a list of steps for a long job (several tool calls): send the whole list each time, with each step's "
      "status: pending, in_progress, completed or cancelled. Only one step in_progress at a time.",
      obj({"todos": {"type": "array", "items": {"type": "object", "properties": {
          "content": {"type": "string"}, "status": {"type": "string", "enum": list(STATES)}},
          "required": ["content", "status"]}}}, ["todos"]),
      domain="memory")
def todo_write(todos: list) -> dict:
    items = []
    for t in todos or []:
        st = (t.get("status") or "pending").strip()
        if st not in STATES:
            raise ToolRefused(f"status must be one of {', '.join(STATES)}")
        if (t.get("content") or "").strip():
            items.append({"content": t["content"].strip()[:300], "status": st})
    if sum(i["status"] == "in_progress" for i in items) > 1:
        raise ToolRefused("only one step can be in_progress")
    _todo_file().write_text(json.dumps(items, ensure_ascii=False))
    return {"todos": items, "left": sum(i["status"] in ("pending", "in_progress") for i in items)}


@tool("todo_read", "Lezrag's current list of steps (from todo_write).", domain="memory")
def todo_read() -> dict:
    f = _todo_file()
    return {"todos": json.loads(f.read_text()) if f.exists() else []}
