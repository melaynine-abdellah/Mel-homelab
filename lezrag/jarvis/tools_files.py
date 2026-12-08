"""Files anywhere on the server, after opencode's tools (read, glob, grep, write, edit, multiedit, patch).

Every tool takes a `target`: "host" (the Proxmox host) or a container id, and runs through the same root exec key
as run_command (`tools_host.run_shell`).

- Reading (fs_read, fs_glob, fs_grep) runs at once. Arguments are quoted, never pasted into a command as code, and the
  places that hold secrets (private keys, /etc/shadow, Proxmox's priv folder, Lezrag's secrets.env, the credentials
  file) are refused; the output still goes through redact.py before a model sees it.
- Changing (fs_write, fs_edit, fs_multiedit, fs_patch) waits for the owner's approval, like run_command: the owner
  sees the exact change first. Before a file changes, its old copy goes to /var/backups/lezrag-edits/ on the target.
- The exec script takes at most 20,000 characters per command, so a big file is sent in pieces.
"""
from __future__ import annotations

import base64
import fnmatch
import re
import shlex
import time

from .registry import Tier, ToolRefused, obj, tool
from .tools_host import run_shell

TARGET = {"type": "string", "description": "'host' or a container id like '100'"}
PATH = {"type": "string", "description": "absolute path, e.g. /etc/nginx/nginx.conf"}
REASON = {"type": "string", "description": "short explanation in Arabic for the owner"}
BACKUPS = "/var/backups/lezrag-edits"
CHUNK = 15000                      # base64 characters per command, under the exec script's 20,000
READ_PIECE = 12000                 # bytes per read (16,000 base64 characters, under run_shell's 20,000 output)
MAX_EDIT = 2 * 1024 * 1024
MAX_OUT = 18000                    # characters fs_read returns at most (run_shell keeps 20,000)         # files bigger than this are not edited through these tools
MAX_READ = 2000                    # lines per fs_read, like opencode
SKIP_DIRS = ("proc", "sys", "dev", "run", "node_modules", ".git", "__pycache__")

# Reading runs without approval and a page or a log line can steer the model, so anything that holds a secret is
# refused. Paths are compared after links are resolved on the target (_real), so /proc/1/root/etc/shadow or a link
# to a key is caught too.
_SECRET = [
    # system accounts and keys
    "/etc/shadow", "/etc/gshadow", "/etc/shadow-", "/etc/gshadow-", "/etc/pve/priv/*", "/etc/pve/priv",
    "/etc/pve/nodes/*/priv/*", "*/.ssh/id_*", "/etc/ssh/ssh_host_*_key", "*.key", "*.pem", "*.p12", "*.pfx",
    "*.jks", "*.kdbx", "*/private/*", "/etc/wireguard/*", "/var/lib/tailscale/*",
    # Lezrag's own and the owner's secrets
    "/etc/jarvis/secrets.env", "/var/lib/jarvis/.ssh/*", "/root/credentials.txt", "/var/lib/ntfy/*",
    # apps and services: env files, cloud and tool logins
    "*.env", "*/.env", "*/.env.*", "/data/coolify/source/.env", "/data/coolify/ssh/*",
    "/var/lib/docker/containers/*/config.v2.json", "/etc/cloudflared/*.json", "/root/.cloudflared/*",
    "*/.git-credentials", "*/.netrc", "*/.pgpass", "*/.my.cnf", "*/.npmrc", "*/.pypirc", "*/.docker/config.json",
    "*/.aws/*", "*/.kube/config", "*/.config/rclone/*", "*/.config/gh/*",
    # shell histories and other processes' memory and environment
    "*/.*_history", "*/.histfile", "/proc/*/environ", "/proc/*/cmdline", "/proc/*/mem", "/proc/kcore",
    # names that say it
    "*secret*", "*credential*", "*password*",
]


# ---------- checks and small helpers (tested in tests/test_files.py) ----------

def check_target(target) -> str:
    t = str(target).strip().lower()
    if t != "host" and not re.fullmatch(r"\d{1,6}", t):
        raise ToolRefused("target must be 'host' or a container id")
    return t


def check_path(path: str) -> str:
    p = (path or "").strip()
    if not p.startswith("/") or "\x00" in p or "\n" in p:
        raise ToolRefused("give an absolute path, e.g. /etc/hosts")
    parts = [x for x in p.split("/") if x not in ("", ".")]
    if ".." in parts:
        raise ToolRefused("'..' is not allowed in a path")
    p = "/" + "/".join(parts)
    if secret(p):
        raise ToolRefused(f"{p} holds secrets: Lezrag does not read or change it")
    return p


def secret(path: str) -> bool:
    return any(fnmatch.fnmatch(path, pat) for pat in _SECRET) and not path.endswith(".pub")


def q(s: str) -> str:
    return shlex.quote(s)


def replace_once(text: str, old: str, new: str, replace_all: bool = False) -> str:
    """opencode's edit: old must be found (once, unless replace_all) and differ from new."""
    if old == new:
        raise ToolRefused("old_string and new_string are the same")
    if not old:
        raise ToolRefused("old_string is empty: use fs_write to create a file")
    n = text.count(old)
    if n == 0:
        raise ToolRefused("old_string was not found in the file (it must match exactly, spaces included)")
    if n > 1 and not replace_all:
        raise ToolRefused(f"old_string is found {n} times: add surrounding lines so it is unique, or set replace_all")
    return text.replace(old, new) if replace_all else text.replace(old, new, 1)


def parse_patch(patch: str) -> list[dict]:
    """opencode's patch envelope -> [{op: add|delete|update, path, move_to, lines|chunks}]."""
    lines = (patch or "").replace("\r\n", "\n").split("\n")
    while lines and not lines[0].strip():
        lines.pop(0)
    if not lines or lines[0].strip() != "*** Begin Patch":
        raise ToolRefused("a patch starts with '*** Begin Patch'")
    ops: list[dict] = []
    cur: dict | None = None
    for raw in lines[1:]:
        line = raw
        if line.strip() == "*** End Patch":
            cur = None
            break
        if line.startswith("*** Add File: "):
            cur = {"op": "add", "path": line[14:].strip(), "lines": []}
            ops.append(cur)
        elif line.startswith("*** Delete File: "):
            cur = {"op": "delete", "path": line[17:].strip()}
            ops.append(cur)
        elif line.startswith("*** Update File: "):
            cur = {"op": "update", "path": line[17:].strip(), "move_to": None, "chunks": [[]]}
            ops.append(cur)
        elif line.startswith("*** Move to: ") and cur and cur["op"] == "update":
            cur["move_to"] = line[13:].strip()
        elif cur is None:
            if line.strip():
                raise ToolRefused(f"unexpected line outside a file section: {line[:80]}")
        elif cur["op"] == "add":
            if not line.startswith("+"):
                raise ToolRefused("every line of an added file starts with '+'")
            cur["lines"].append(line[1:])
        elif cur["op"] == "update":
            if line.startswith("@@"):
                if cur["chunks"][-1]:
                    cur["chunks"].append([])
            elif line[:1] in (" ", "-", "+"):
                cur["chunks"][-1].append((line[0], line[1:]))
            elif line == "":
                cur["chunks"][-1].append((" ", ""))
            else:
                raise ToolRefused(f"a changed line starts with ' ', '-' or '+': {line[:80]}")
    if not ops:
        raise ToolRefused("the patch changes no file")
    for o in ops:
        if o["op"] == "update":
            o["chunks"] = [c for c in o["chunks"] if c]
            if not o["chunks"] and not o["move_to"]:
                raise ToolRefused(f"no change given for {o['path']}")
    return ops


def apply_chunks(text: str, chunks: list[list[tuple[str, str]]]) -> str:
    """Each chunk's ' ' and '-' lines must appear once, in order, after the previous chunk; they become ' ' and '+'."""
    lines = text.split("\n")
    pos = 0
    for chunk in chunks:
        old = [t for k, t in chunk if k in (" ", "-")]
        new = [t for k, t in chunk if k in (" ", "+")]
        if not old:                                    # only additions: append at the end
            end = len(lines) - (1 if lines and lines[-1] == "" else 0)
            lines[end:end] = new
            pos = end + len(new)
            continue
        found = [i for i in range(pos, len(lines) - len(old) + 1) if lines[i:i + len(old)] == old]
        if not found:
            found = [i for i in range(pos, len(lines) - len(old) + 1)
                     if [x.rstrip() for x in lines[i:i + len(old)]] == [x.rstrip() for x in old]]
        if not found:
            raise ToolRefused("a part of the patch does not match the file: read the file again and redo the patch")
        i = found[0]
        lines[i:i + len(old)] = new
        pos = i + len(new)
    return "\n".join(lines)


# ---------- talking to the target ----------

def _run(target: str, cmd: str, timeout: int = 40) -> dict:
    return run_shell(target, cmd, timeout)


def _real(target: str, path: str) -> str:
    """The path with every link resolved on the target, checked again (a link must not lead to a secret)."""
    out = _run(target, f"readlink -f -- {q(path)} 2>/dev/null", 20)["output"].strip().splitlines()
    real = out[-1].strip() if out else ""
    return check_path(real) if real.startswith("/") else path


def _cat(target: str, path: str) -> str | None:
    """The whole file as text, or None if it does not exist. Read as base64 so nothing is lost on the way, in pieces
    of READ_PIECE bytes: run_shell keeps only the last 20,000 characters of an output."""
    r = _run(target, f"if [ -f {q(path)} ]; then wc -c < {q(path)}; else echo __MISSING__; fi")
    out = r["output"].strip()
    if out == "__MISSING__":
        return None
    if r["exit_code"] != 0 or not out.isdigit():
        raise RuntimeError(f"cannot read {path}: {out[:300]}")
    size = int(out)
    if size > MAX_EDIT:
        raise ToolRefused(f"{path} is {size} bytes: too big to edit here (limit {MAX_EDIT})")
    data = b""
    for start in range(0, size, READ_PIECE):
        r = _run(target, f"tail -c +{start + 1} {q(path)} | head -c {READ_PIECE} | base64 | tr -d '\\n'", 60)
        if r["exit_code"] != 0:
            raise RuntimeError(f"cannot read {path}: {r['output'][:300]}")
        data += base64.b64decode(r["output"].strip())
    if b"\x00" in data[:8000]:
        raise ToolRefused(f"{path} is a binary file")
    return data.decode("utf-8", errors="replace")


def _backup(target: str, path: str) -> str | None:
    stamp = time.strftime("%Y%m%d-%H%M%S")
    dest = f"{BACKUPS}/{stamp}{path.replace('/', '__')}"
    r = _run(target, f"[ -f {q(path)} ] || exit 3; mkdir -p {BACKUPS} && chmod 700 {BACKUPS} && cp -p {q(path)} {q(dest)}")
    return dest if r["exit_code"] == 0 else None


def _put(target: str, path: str, text: str) -> None:
    """Write text to path through a temp file, keeping the old file's owner and mode."""
    b64 = base64.b64encode(text.encode()).decode()
    tmp = f"{path}.lezrag-tmp"
    pieces = [b64[i:i + CHUNK] for i in range(0, len(b64), CHUNK)] or [""]
    for n, piece in enumerate(pieces):
        redir = ">" if n == 0 else ">>"
        cmd = f"mkdir -p {q(path.rsplit('/', 1)[0] or '/')} && printf %s {q(piece)} {redir} {q(tmp + '.b64')}"
        r = _run(target, cmd)
        if r["exit_code"] != 0:
            raise RuntimeError(f"cannot write {path}: {r['output'][:300]}")
    finish = (f"base64 -d < {q(tmp + '.b64')} > {q(tmp)} && rm -f {q(tmp + '.b64')} && "
              f"if [ -f {q(path)} ]; then chmod --reference={q(path)} {q(tmp)} 2>/dev/null; "
              f"chown --reference={q(path)} {q(tmp)} 2>/dev/null; fi; mv -f {q(tmp)} {q(path)}")
    r = _run(target, finish)
    if r["exit_code"] != 0:
        _run(target, f"rm -f {q(tmp)} {q(tmp + '.b64')}")
        raise RuntimeError(f"cannot write {path}: {r['output'][:300]}")


def _skip_dirs() -> str:
    return " -o ".join(f"-name {d}" for d in SKIP_DIRS)


# ---------- reading ----------

@tool("fs_read",
      "Read a file (with line numbers) or list a folder, on the host or in a container. Reads up to 2000 lines "
      "from 'offset' (1-based). Use it before fs_edit or fs_patch.",
      obj({"target": TARGET, "path": PATH,
           "offset": {"type": "integer", "description": "first line, default 1"},
           "limit": {"type": "integer", "description": "lines to read, default and max 2000"}}, ["target", "path"]),
      domain="host")
def fs_read(target: str, path: str, offset: int = 1, limit: int = MAX_READ) -> dict:
    t, p = check_target(target), check_path(path)
    p = _real(t, p)
    a = max(1, int(offset or 1))
    b = a + max(1, min(int(limit or MAX_READ), MAX_READ)) - 1
    cmd = (f"if [ -d {q(p)} ]; then echo __DIR__; ls -la {q(p)} | sed -n '{a},{b}p' | head -c {MAX_OUT}; "
           f"elif [ -f {q(p)} ]; then if [ -s {q(p)} ] && ! grep -Iq . {q(p)}; then echo __BINARY__; "
           f"else echo __FILE__ $(wc -l < {q(p)}); awk 'NR>={a} && NR<={b} {{printf \"%6d\\t%s\\n\", NR, substr($0, 1, 2000)}}' {q(p)} | head -c {MAX_OUT}; fi; "
           f"else echo __MISSING__; fi")
    r = _run(t, cmd)
    out = r["output"]
    head, _, body = out.partition("\n")
    if head.startswith("__MISSING__"):
        raise ToolRefused(f"{p} does not exist on {t}")
    if head.startswith("__BINARY__"):
        return {"target": t, "path": p, "binary": True}
    if head.startswith("__DIR__"):
        return {"target": t, "path": p, "kind": "folder", "entries": body}
    total = int((head.split() + ["0", "0"])[1] or 0)
    rows = body.split("\n")
    if len(body) >= MAX_OUT - 1 and len(rows) > 1:      # cut by size: drop the partial last line, go on from it
        rows = rows[:-1]
        body = "\n".join(rows)
    last = int(rows[-1].split("\t", 1)[0]) if rows and rows[-1].split("\t", 1)[0].strip().isdigit() else b
    return {"target": t, "path": p, "kind": "file", "lines": total, "from": a,
            "next_offset": last + 1 if last < total else None, "content": body}


@tool("fs_glob", "Find files by name pattern under a folder (e.g. '*.conf', '**/docker-compose.yml'), newest first.",
      obj({"target": TARGET, "pattern": {"type": "string", "description": "glob pattern"},
           "path": {"type": "string", "description": "folder to search, default /"}}, ["target", "pattern"]),
      domain="host")
def fs_glob(target: str, pattern: str, path: str = "/") -> dict:
    t, root = check_target(target), check_path(path or "/")
    root = _real(t, root)
    pat = (pattern or "").strip()
    if not pat or len(pat) > 200:
        raise ToolRefused("give a pattern like '*.conf'")
    test = f"-path {q(root.rstrip('/') + '/' + pat.replace('**/', '*'))}" if "/" in pat else f"-name {q(pat)}"
    cmd = (f"find {q(root)} -xdev \\( {_skip_dirs()} \\) -prune -o -type f {test} -printf '%T@ %p\\n' 2>/dev/null "
           f"| sort -rn | head -200 | cut -d' ' -f2- | head -c {MAX_OUT}")
    files = [f for f in _run(t, cmd, 60)["output"].splitlines() if f and not secret(f)]
    return {"target": t, "pattern": pat, "files": files, "truncated": len(files) >= 200}


@tool("fs_grep", "Search file contents with a regular expression under a folder or in one file. Returns path:line: text.",
      obj({"target": TARGET, "pattern": {"type": "string", "description": "regular expression (extended)"},
           "path": {"type": "string", "description": "file or folder, default /etc"},
           "include": {"type": "string", "description": "optional file filter, e.g. '*.conf'"}},
          ["target", "pattern"]),
      domain="host")
def fs_grep(target: str, pattern: str, path: str = "/etc", include: str = "") -> dict:
    t, root = check_target(target), check_path(path or "/etc")
    root = _real(t, root)
    if not pattern or len(pattern) > 300:
        raise ToolRefused("give a pattern")
    inc = f"--include={q(include)}" if include else ""
    excl = " ".join(f"--exclude-dir={d}" for d in SKIP_DIRS + ("priv",))
    cmd = (f"grep -rIEn {excl} --exclude='id_*' --exclude=shadow --exclude=secrets.env --exclude=credentials.txt "
           f"{inc} -e {q(pattern)} -- {q(root)} 2>/dev/null | cut -c1-400 | head -200 | head -c {MAX_OUT}")
    hits = [h for h in _run(t, cmd, 60)["output"].splitlines() if h and not secret(h.split(":", 1)[0])]
    return {"target": t, "pattern": pattern, "matches": hits, "truncated": len(hits) >= 200}


# ---------- changing (the owner approves each one) ----------

def _changed(target: str, path: str, text: str, backup: str | None) -> dict:
    return {"target": target, "path": path, "lines": text.count("\n") + (0 if text.endswith("\n") else 1),
            "backup": backup}


@tool("fs_write", "Create or overwrite a file with the given content. Needs the owner's approval.",
      obj({"target": TARGET, "path": PATH, "content": {"type": "string", "description": "the whole new content"},
           "reason": REASON}, ["target", "path", "content", "reason"]),
      tier=Tier.DESTRUCTIVE, domain="host")
def fs_write(target: str, path: str, content: str, reason: str = "") -> dict:
    t, p = check_target(target), check_path(path)
    bak = _backup(t, p)
    _put(t, p, content)
    return _changed(t, p, content, bak)


@tool("fs_edit",
      "Replace exact text in a file: old_string must appear once (or set replace_all). Read the file first. "
      "Needs the owner's approval.",
      obj({"target": TARGET, "path": PATH, "old_string": {"type": "string", "description": "exact text to find"},
           "new_string": {"type": "string", "description": "text to put instead"},
           "replace_all": {"type": "boolean", "description": "replace every occurrence"}, "reason": REASON},
          ["target", "path", "old_string", "new_string", "reason"]),
      tier=Tier.DESTRUCTIVE, domain="host")
def fs_edit(target: str, path: str, old_string: str, new_string: str, replace_all: bool = False,
            reason: str = "") -> dict:
    t, p = check_target(target), check_path(path)
    text = _cat(t, p)
    if text is None:
        raise ToolRefused(f"{p} does not exist on {t}: use fs_write to create it")
    new = replace_once(text, old_string, new_string, bool(replace_all))
    bak = _backup(t, p)
    _put(t, p, new)
    return _changed(t, p, new, bak)


@tool("fs_multiedit", "Several exact replacements in one file, applied in order, all or none. Needs the owner's approval.",
      obj({"target": TARGET, "path": PATH,
           "edits": {"type": "array", "description": "[{old_string, new_string, replace_all?}]",
                     "items": {"type": "object", "properties": {"old_string": {"type": "string"},
                                                                "new_string": {"type": "string"},
                                                                "replace_all": {"type": "boolean"}},
                               "required": ["old_string", "new_string"]}},
           "reason": REASON}, ["target", "path", "edits", "reason"]),
      tier=Tier.DESTRUCTIVE, domain="host")
def fs_multiedit(target: str, path: str, edits: list, reason: str = "") -> dict:
    t, p = check_target(target), check_path(path)
    text = _cat(t, p)
    if text is None:
        raise ToolRefused(f"{p} does not exist on {t}")
    for n, e in enumerate(edits or [], 1):
        try:
            text = replace_once(text, e.get("old_string", ""), e.get("new_string", ""), bool(e.get("replace_all")))
        except ToolRefused as exc:
            raise ToolRefused(f"edit {n}: {exc}") from None
    bak = _backup(t, p)
    _put(t, p, text)
    return _changed(t, p, text, bak)


@tool("fs_patch",
      "Change several files at once with a patch: '*** Begin Patch', then '*** Add File: <path>' (+ lines), "
      "'*** Delete File: <path>' or '*** Update File: <path>' (optional '*** Move to: <path>', then '@@' parts of "
      "' ' context, '-' removed and '+' added lines), then '*** End Patch'. Paths are absolute. Needs the owner's "
      "approval.",
      obj({"target": TARGET, "patch": {"type": "string", "description": "the whole patch text"}, "reason": REASON},
          ["target", "patch", "reason"]),
      tier=Tier.DESTRUCTIVE, domain="host")
def fs_patch(target: str, patch: str, reason: str = "") -> dict:
    t = check_target(target)
    ops = parse_patch(patch)
    plan = []                                           # work everything out before changing anything
    for o in ops:
        p = check_path(o["path"])
        if o["op"] == "add":
            plan.append(("write", p, "\n".join(o["lines"]) + "\n"))
        elif o["op"] == "delete":
            if _cat(t, p) is None:
                raise ToolRefused(f"{p} does not exist on {t}")
            plan.append(("delete", p, None))
        else:
            text = _cat(t, p)
            if text is None:
                raise ToolRefused(f"{p} does not exist on {t}")
            new = apply_chunks(text, o["chunks"]) if o["chunks"] else text
            dest = check_path(o["move_to"]) if o["move_to"] else p
            plan.append(("write", dest, new))
            if dest != p:
                plan.append(("delete", p, None))
    done = []
    for kind, p, text in plan:
        bak = _backup(t, p)
        if kind == "write":
            _put(t, p, text)
        else:
            _run(t, f"rm -f {q(p)}")
        done.append({"op": kind, "path": p, "backup": bak})
    return {"target": t, "changes": done}
