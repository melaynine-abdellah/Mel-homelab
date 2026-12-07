"""Turn public tool-use datasets and Lezrag's own runs into one training format.

Every converter returns a list of examples, or None to skip a row it can't convert cleanly:

    {"messages": [...], "tools": [...], "source": "..."}

- tools: OpenAI format, [{"type": "function", "function": {"name", "description", "parameters"}}], which is
  what Lezrag sends at run time (and what llama-server passes to the chat template).
- messages: system? / user / assistant (content, optional tool_calls) / tool (content: str).
- tool_calls: [{"type": "function", "function": {"name": str, "arguments": dict}}]. Qwen3.5's template
  needs the arguments as a mapping (it loops over them), so they're dicts here, not JSON strings.

Reasoning text is dropped everywhere: the local model runs without thinking (faster on the CPU).
Only the standard library is used, so this file runs in Colab and in local tests alike.
"""
from __future__ import annotations

import ast
import json
import re

_NAME_BAD = re.compile(r"[^A-Za-z0-9_-]")


# --- shared helpers --------------------------------------------------------------------------------

def tool_name(name: str) -> str:
    """Tool names as most APIs accept them: letters, digits, _ and - (ToolACE has names with spaces)."""
    return _NAME_BAD.sub("_", str(name).strip())[:64] or "tool"


_TYPE_FIX = {"dict": "object", "float": "number", "int": "integer", "str": "string", "bool": "boolean",
             "list": "array", "tuple": "array", "any": "string"}


def _fix_schema(node):
    """ToolACE uses Python type names ("dict", "float") inside JSON schemas: map them to JSON schema types."""
    if isinstance(node, dict):
        out = {}
        for k, v in node.items():
            if k == "type" and isinstance(v, str):
                out[k] = _TYPE_FIX.get(v.lower(), v)
            elif k == "required" and v is None:
                continue
            else:
                out[k] = _fix_schema(v)
        return out
    if isinstance(node, list):
        return [_fix_schema(x) for x in node]
    return node


def openai_tool(t: dict) -> dict | None:
    """{"name", "description", "parameters"} (or already {"type": "function", "function": {...}}) -> OpenAI tool."""
    if not isinstance(t, dict):
        return None
    f = t.get("function") if isinstance(t.get("function"), dict) else t
    if not f.get("name"):
        return None
    params = _fix_schema(f.get("parameters") or {"type": "object", "properties": {}})
    if not isinstance(params, dict):
        params = {"type": "object", "properties": {}}
    params.setdefault("type", "object")
    params.setdefault("properties", {})
    return {"type": "function", "function": {"name": tool_name(f["name"]),
                                             "description": str(f.get("description") or ""),
                                             "parameters": params}}


def call(name: str, arguments) -> dict:
    if isinstance(arguments, str):
        arguments = json.loads(arguments or "{}")
    if not isinstance(arguments, dict):
        raise ValueError("arguments must be an object")
    return {"type": "function", "function": {"name": tool_name(name), "arguments": arguments}}


def _json_after(text: str, marker: str):
    """The first JSON array that starts after `marker` in `text`."""
    i = text.find(marker)
    if i < 0:
        return None, -1
    j = text.find("[", i + len(marker))
    if j < 0:
        return None, -1
    value, end = json.JSONDecoder().raw_decode(text, j)
    return value, end


def _as_str(x) -> str:
    return x if isinstance(x, str) else json.dumps(x, ensure_ascii=False)


def valid(ex: dict) -> bool:
    """At least one user message, and something for the model to learn (an assistant turn)."""
    roles = [m["role"] for m in ex["messages"]]
    return "user" in roles and "assistant" in roles


# --- ToolACE (Team-ACE/ToolACE, Apache-2.0) ---------------------------------------------------------

def _split_top(s: str, sep: str = ",") -> list[str]:
    """Split on `sep` outside brackets and quotes."""
    parts, depth, quote, cur, i = [], 0, "", [], 0
    while i < len(s):
        ch = s[i]
        if quote:
            cur.append(ch)
            if ch == "\\" and i + 1 < len(s):
                cur.append(s[i + 1])
                i += 1
            elif ch == quote:
                quote = ""
        elif ch in "'\"":
            quote = ch
            cur.append(ch)
        elif ch in "([{":
            depth += 1
            cur.append(ch)
        elif ch in ")]}":
            depth -= 1
            cur.append(ch)
        elif ch == sep and depth == 0:
            parts.append("".join(cur))
            cur = []
        else:
            cur.append(ch)
        i += 1
    if "".join(cur).strip():
        parts.append("".join(cur))
    return [p.strip() for p in parts]


def _py_value(node):
    try:
        return ast.literal_eval(node)
    except ValueError:
        if isinstance(node, ast.Name) and node.id in ("true", "false", "null"):   # JSON literals
            return {"true": True, "false": False, "null": None}[node.id]
        raise


def parse_py_calls(text: str) -> list[dict] | None:
    """'[Market Trends API(trend_type="GAINERS"), Other(x=1)]' -> calls; None if it isn't only calls."""
    s = text.strip()
    if not (s.startswith("[") and s.endswith("]")):
        return None
    out = []
    for part in _split_top(s[1:-1]):
        k = part.find("(")
        if k <= 0 or not part.endswith(")"):
            return None
        name, args = part[:k].strip(), part[k + 1:-1]
        try:
            node = ast.parse(f"f({args})", mode="eval").body
        except SyntaxError:
            return None
        if node.args:            # positional arguments: we can't name them
            return None
        try:
            kwargs = {kw.arg: _py_value(kw.value) for kw in node.keywords}
        except (ValueError, SyntaxError):
            return None
        out.append(call(name, kwargs))
    return out or None


def toolace(row: dict) -> dict | None:
    tools_raw, _ = _json_after(row["system"], "invoke:")
    if not isinstance(tools_raw, list):
        return None
    tools = [t for t in (openai_tool(x) for x in tools_raw) if t]
    msgs: list[dict] = []
    pending: list[dict] = []          # calls of the last assistant turn, waiting for their results
    for turn in row["conversations"]:
        who, text = turn["from"], turn["value"]
        if who == "user":
            msgs.append({"role": "user", "content": text})
        elif who == "assistant":
            calls = parse_py_calls(text)
            if calls:
                msgs.append({"role": "assistant", "content": "", "tool_calls": calls})
                pending = calls
            elif text.strip().startswith("[") and "(" in text:
                return None           # looks like calls but didn't parse: skip the row
            else:
                msgs.append({"role": "assistant", "content": text})
        elif who == "tool":
            if not pending:
                return None
            try:
                results = json.loads(text)
            except json.JSONDecodeError:
                results = None
            if isinstance(results, list) and len(results) == len(pending):
                for r in results:
                    msgs.append({"role": "tool", "content": _as_str(r.get("results", r) if isinstance(r, dict) else r)})
            else:
                msgs.append({"role": "tool", "content": text})
            pending = []
        else:
            return None
    ex = {"messages": msgs, "tools": tools, "source": "toolace"}
    return ex if valid(ex) else None


# --- Hermes function calling v1 (NousResearch, Apache-2.0) -------------------------------------------

_TC = re.compile(r"<tool_call>\s*(.*?)\s*</tool_call>", re.S)
_TR = re.compile(r"<tool_response>\s*(.*?)\s*</tool_response>", re.S)


def hermes(row: dict) -> dict | None:
    tools_raw = json.loads(row["tools"]) if isinstance(row["tools"], str) else row["tools"]
    tools = [t for t in (openai_tool(x) for x in tools_raw or []) if t]
    if not tools:
        return None
    msgs: list[dict] = []
    for turn in row["conversations"]:
        who, text = turn["from"], turn["value"]
        if who == "system":
            continue                  # Hermes' prompt describes its own call format: the template does that now
        if who == "human":
            msgs.append({"role": "user", "content": text})
        elif who == "gpt":
            blocks = _TC.findall(text)
            if blocks:
                try:
                    calls = [call(b["name"], b.get("arguments", {})) for b in (json.loads(x) for x in blocks)]
                except (json.JSONDecodeError, KeyError, ValueError, TypeError):
                    return None
                content = _TC.sub("", text).strip()
                msgs.append({"role": "assistant", "content": content, "tool_calls": calls})
            else:
                msgs.append({"role": "assistant", "content": text})
        elif who == "tool":
            blocks = _TR.findall(text) or [text]
            for b in blocks:
                try:
                    obj = json.loads(b)
                    b = _as_str(obj.get("content", obj)) if isinstance(obj, dict) else b
                except json.JSONDecodeError:
                    pass
                msgs.append({"role": "tool", "content": b})
        else:
            return None
    ex = {"messages": msgs, "tools": tools, "source": "hermes"}
    return ex if valid(ex) else None


# --- ToolMind, cleaned (AmanPriyanshu/...ToolMind-data-cleaned-rectified, Apache-2.0) ---------------
# Only its "synthetic" split: the other splits are re-packaged datasets, one of them non-commercial.

def _strip_tag(text: str, tag: str) -> str:
    m = re.search(rf"<{tag}>\s*(.*?)\s*</{tag}>", text, re.S)
    return m.group(1) if m else text.strip()


def toolmind(row: dict) -> dict | None:
    msgs_in = json.loads(row["messages"]) if isinstance(row["messages"], str) else row["messages"]
    if not msgs_in or msgs_in[0]["role"] != "system":
        return None
    system = msgs_in[0]["content"]
    try:
        tools_raw, end = _json_after(system, "Available tools:")
    except json.JSONDecodeError:
        return None
    if not isinstance(tools_raw, list):
        return None
    tools = [t for t in (openai_tool(x) for x in tools_raw) if t]
    # whatever follows the tool list, minus the protocol's "Transitions:" line, is the domain's own instructions
    rest = "\n".join(l for l in system[end:].splitlines() if l.strip() and not l.startswith("Transitions:")).strip()
    msgs: list[dict] = [{"role": "system", "content": rest}] if rest else []
    for m in msgs_in[1:]:
        role, text = m["role"], m["content"]
        if role == "user":
            msgs.append({"role": "user", "content": text})
        elif role == "reasoning":
            continue
        elif role == "tool_call":
            try:
                obj = json.loads(_strip_tag(text, "tool_call"))
                c = call(obj["name"], obj.get("arguments", {}))
            except (json.JSONDecodeError, KeyError, ValueError, TypeError):
                return None
            msgs.append({"role": "assistant", "content": "", "tool_calls": [c]})
        elif role == "tool_output":
            msgs.append({"role": "tool", "content": _strip_tag(text, "tool_response")})
        elif role == "answer":
            msgs.append({"role": "assistant", "content": _strip_tag(text, "answer")})
        else:
            return None
    ex = {"messages": msgs, "tools": tools, "source": "toolmind"}
    return ex if valid(ex) else None


# --- LiteCoder-Terminal-SFT (Lite-Coder, MIT) -------------------------------------------------------
# Terminus-2 style: the model answers with JSON {"analysis", "plan", "commands": [{"keystrokes", "duration"}],
# "task_complete"} and the next human turn is the terminal output. Here each answer becomes one call to a
# `run_terminal` tool, which is how Lezrag works (tools, not JSON in the text).

TERMINAL_TOOL = {"type": "function", "function": {
    "name": "run_terminal",
    "description": "Send keystrokes to a Linux terminal (bash) and return the screen afterwards. End a command "
                   "with \\n to run it. Use an empty string to wait for a running command.",
    "parameters": {"type": "object", "properties": {
        "keystrokes": {"type": "string", "description": "Exact keystrokes, e.g. \"ls -la\\n\"; tmux-style C-c for Ctrl+C"},
        "wait_seconds": {"type": "number", "description": "How long to wait before reading the screen (0.1 to 60)"},
    }, "required": ["keystrokes"]}}}

TERMINAL_SYSTEM = ("You solve tasks in a Linux terminal with the run_terminal tool. Look before you act, run one "
                   "step at a time, and check the output. When the task is done, say briefly what you did.")


def _screen(text: str) -> str:
    """Terminal output without the trailing blank lines Terminus pads the screen with."""
    lines = [l.rstrip() for l in text.splitlines()]
    while lines and not lines[-1]:
        lines.pop()
    out, blank = [], 0
    for l in lines:                       # collapse runs of empty lines
        blank = blank + 1 if not l else 0
        if blank <= 1:
            out.append(l)
    return "\n".join(out)


def litecoder(row: dict, max_steps: int = 6, max_chars: int | None = None) -> dict | None:
    """Sessions average 27 turns and often write whole files, so keep only the start: at most `max_steps`
    answers, and stop before the text passes `max_chars` (about 3 characters per token)."""
    conv = row.get("conversations") or []
    if len(conv) < 3 or conv[0]["from"] != "human":
        return None
    first = conv[0]["value"]
    k = first.find("Task Description:")
    if k < 0:
        return None
    task = _screen(first[k + len("Task Description:"):])
    msgs: list[dict] = [{"role": "system", "content": TERMINAL_SYSTEM}, {"role": "user", "content": task}]
    called = False
    for turn in conv[1:]:
        answers = sum(m["role"] == "assistant" for m in msgs)
        if answers >= max_steps:
            break
        if max_chars and answers and sum(len(m.get("content") or "") + len(json.dumps(m.get("tool_calls") or ""))
                                         for m in msgs) + len(turn["value"]) > max_chars:
            break
        if turn["from"] == "gpt":
            try:
                obj = json.loads(turn["value"].strip().removeprefix("```json").removesuffix("```").strip())
            except json.JSONDecodeError:
                return None
            note = " ".join(str(obj.get(k_, "")).strip() for k_ in ("analysis", "plan")).strip()
            cmds = obj.get("commands") or []
            if cmds:
                keys = "".join(str(c.get("keystrokes", "")) for c in cmds if isinstance(c, dict))
                wait = max((float(c.get("duration", 1.0) or 1.0) for c in cmds if isinstance(c, dict)), default=1.0)
                msgs.append({"role": "assistant", "content": note,
                             "tool_calls": [call("run_terminal", {"keystrokes": keys, "wait_seconds": min(wait, 60.0)})]})
                called = True
            else:
                msgs.append({"role": "assistant", "content": note or "Done."})
                called = False
        elif turn["from"] == "human":
            text = _screen(turn["value"].removeprefix("New Terminal Output:").strip())
            if called:
                msgs.append({"role": "tool", "content": text})
            else:
                msgs.append({"role": "user", "content": text})
            called = False
        else:
            return None
    while msgs and msgs[-1]["role"] != "assistant":
        msgs.pop()                        # end on the model's turn
    ex = {"messages": msgs, "tools": [TERMINAL_TOOL], "source": "litecoder"}
    return ex if valid(ex) else None


# --- xLAM function calling 60k (Salesforce, CC-BY-4.0, gated) ----------------------------------------
# Single turn, calls only (no results). Its parameters aren't JSON schema: {"param": {"type", "description",
# "default"}} with Python-ish types ("str", "List[int]", "int, optional").

def _xlam_type(t: str) -> str:
    t = (t or "string").lower().replace(", optional", "").strip()
    if t.startswith(("list", "tuple", "set")):
        return "array"
    if t.startswith("dict"):
        return "object"
    return {"str": "string", "int": "integer", "float": "number", "bool": "boolean"}.get(t, "string")


def xlam(row: dict) -> dict | None:
    try:
        tools_raw = json.loads(row["tools"]) if isinstance(row["tools"], str) else row["tools"]
        answers = json.loads(row["answers"]) if isinstance(row["answers"], str) else row["answers"]
    except json.JSONDecodeError:
        return None
    tools = []
    for t in tools_raw:
        props, required = {}, []
        for p, spec in (t.get("parameters") or {}).items():
            spec = spec if isinstance(spec, dict) else {}
            props[p] = {"type": _xlam_type(str(spec.get("type", ""))), "description": str(spec.get("description", ""))}
            if "optional" not in str(spec.get("type", "")).lower() and "default" not in spec:
                required.append(p)
        tools.append(openai_tool({"name": t["name"], "description": t.get("description", ""),
                                  "parameters": {"type": "object", "properties": props, "required": required}}))
    try:
        calls = [call(a["name"], a.get("arguments", {})) for a in answers]
    except (KeyError, ValueError, TypeError):
        return None
    ex = {"messages": [{"role": "user", "content": row["query"]},
                       {"role": "assistant", "content": "", "tool_calls": calls}],
          "tools": [t for t in tools if t], "source": "xlam"}
    return ex if calls and valid(ex) else None


# --- Lezrag's own runs (`jarvis dataset export`) -----------------------------------------------------

def lezrag(record: dict) -> dict | None:
    """One line of the export. Bad runs are skipped; test-split runs are kept apart by the caller."""
    meta = record.get("meta", {})
    if meta.get("label") == "bad":
        return None
    msgs = []
    for m in record["messages"]:
        m = {k: v for k, v in m.items() if k in ("role", "content", "tool_calls")}
        if m["role"] == "user" and str(m.get("content", "")).startswith("[System note, not shown to the owner"):
            return None               # a nudged run: its first answer was wrong
        if m.get("tool_calls"):
            try:
                m["tool_calls"] = [call(c["function"]["name"], c["function"].get("arguments") or "{}")
                                   for c in m["tool_calls"]]
            except (json.JSONDecodeError, KeyError, ValueError):
                return None
        m["content"] = m.get("content") or ""
        msgs.append(m)
    ex = {"messages": msgs, "tools": record.get("tools") or [], "source": "lezrag",
          "split": meta.get("split", "train")}
    return ex if valid(ex) else None
