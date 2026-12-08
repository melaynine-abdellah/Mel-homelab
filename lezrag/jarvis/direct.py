"""Commands the owner types in the chat, run without the LLM.

A chat message is a command when it starts with "$", or when its first word is a program known here and the
rest reads like a command: no Arabic, no question mark, no plain English words ("who is using the CPU?" goes
to the model; "who" alone runs). An optional "@server" first picks where it runs: @host (or @mel), a vmid
(@200) or a container name (@back-dors). Without it, the program decides: pct goes to the host, docker to
commercial-apps, redis-cli to back-dors, php to study-lab, jarvis to lezrag, the rest to the host.

- Read-only commands (status, lists, logs, df, docker ps, a SELECT…) run at once through the exec key, and
  their output is the answer.
- Anything else becomes a run_command approval request: the owner approves it in the app with the
  fingerprint, and its output comes back the same way, still without the LLM (api.chat_approval).
- Interactive or endless programs (editors, pagers, shells, -f) and anything touching secrets are refused.

The check is deliberately strict: a command that can't be shown to be read-only is treated as a change and
asked for. Pipes are allowed only into filters (grep, sort, head…); any other shell syntax (; && > $( ` …)
makes it a change.
"""
from __future__ import annotations

import re
import shlex
import time
from dataclasses import dataclass

from . import db, live
from .i18n import t
from .redact import redact

SOURCE = "chat-cmd"          # the source of the audit lines and approval requests made here
READ_TIMEOUT = 60
SHOW_CHARS = 6000            # output kept in the chat (the end of it, where logs put the news)

READ, CHANGE = "read", "change"


class Refused(Exception):
    """The message is a command, but it can't run from the chat (the reason is shown to the owner)."""


@dataclass
class Command:
    text: str                # the command as it will run
    target: str              # "host" or a vmid
    where: str               # for the owner: "host", "back-dors (200)"
    kind: str                # READ or CHANGE


# --- where it runs ------------------------------------------------------------------------------

HOST_NAMES = {"host", "mel", "proxmox", "pve", "node"}
DEFAULT_PLACE = {           # program -> where it runs when no @server is given
    **{p: "host" for p in ("pct", "qm", "pvesm", "pvesh", "pveam", "pveversion", "vzdump", "sensors", "smartctl",
                           "lezrag-hw", "lezrag-net", "tailscale", "ceph", "zfs", "zpool", "lvs", "vgs", "pvs",
                           "ifreload", "dmesg")},
    "docker": "100", "docker-compose": "100", "nginx": "100",
    "mariadb": "200", "mysql": "200", "psql": "200", "redis-cli": "200", "filebrowser": "200",
    "php": "201", "composer": "201", "node": "201", "npm": "201", "npx": "201", "pip": "201", "pip3": "201",
    "jarvis": "202", "sqlite3": "202",
}
HINTS = {                   # a word in the command that tells where (systemctl status mariadb -> back-dors)
    "jarvis-api": "202", "jarvis-monitor": "202", "jarvis-summary": "202", "ntfy": "202", "dnsmasq": "202",
    "mariadb": "200", "postgresql": "200", "postgresql@15-main": "200", "redis-server": "200", "redis": "200",
    "filebrowser": "200", "postgres": "200", "psql": "200", "mysql": "200", "redis-cli": "200",
    "nginx": "100", "coolify": "100", "docker": "100", "containerd": "100", "traefik": "100",
    "php8.2-fpm": "201",
    "pveproxy": "host", "pvedaemon": "host", "pvestatd": "host", "pve-firewall": "host", "pve-cluster": "host",
    "lezrag-netd": "host", "lezrag-hw": "host", "tailscaled": "host", "pmacctd": "host", "chrony": "host",
}
_names: tuple[float, dict[str, str]] = (0.0, {})


def _containers() -> dict[str, str]:
    """name -> vmid, from Proxmox (cached ten minutes)."""
    global _names
    if time.time() - _names[0] < 600 and _names[1]:
        return _names[1]
    try:
        from .registry import px
        names = {str(c["name"]).lower(): str(c["vmid"]) for c in px().containers() if c.get("name")}
    except Exception:
        names = _names[1]
    _names = (time.time(), names)
    return names


def _place(target: str) -> tuple[str, str]:
    """(target for run_shell, label for the owner)."""
    if target == "host":
        return "host", "host"
    name = next((n for n, v in _containers().items() if v == target), "")
    return target, f"{name} ({target})" if name else f"CT {target}"


def _hint(tokens: list[str]) -> str | None:
    for tok in tokens[1:]:
        for part in tok.split("/"):              # /var/log/nginx/error.log -> nginx
            base = part.removesuffix(".service")
            if base in HINTS:
                return HINTS[base]
            if base.startswith("coolify"):
                return "100"
    return None


def _resolve(word: str) -> str | None:
    w = word.lower()
    if w in HOST_NAMES:
        return "host"
    if w.isdigit():
        return w
    return _containers().get(w)


# --- reading the message ------------------------------------------------------------------------

_ARABIC = re.compile(r"[؀-ۿ]")
_QUOTED = re.compile(r"'[^']*'|\"[^\"]*\"")
STOPWORDS = {
    "is", "are", "was", "were", "the", "an", "my", "why", "what", "how", "when", "where", "which",
    "does", "do", "did", "can", "could", "should", "would", "please", "it", "its", "this", "that", "these",
    "those", "to", "of", "for", "with", "and", "or", "but", "not", "me", "you", "we", "on", "at",
    "from", "about", "any", "some", "there", "here", "have", "has", "been", "be", "will", "just", "so",
    "if", "then", "than", "also", "still", "again", "using", "running", "now",
}
SECRET = re.compile(r"secrets?\.env|credentials|/etc/g?shadow|\bid_(rsa|ed25519|ecdsa|exec)\b|\.pgpass|\.my\.cnf|"
                    r"jarvis\.env|/\.ssh/|password|passwd=|pgpassword|requirepass|\btoken\b|\.env\b",
                    re.IGNORECASE)
OPERATORS = {";", "&", "&&", "||", ">", ">>", "<", "<<", "<<<", "(", ")", ">&", "&>", "<&", "|&", ";;", "&>>"}


SMART = str.maketrans({"“": '"', "”": '"', "„": '"', "‘": "'", "’": "'", "—": "--", "–": "--"})


def _keyboard(text: str) -> str:
    """Undo what a phone keyboard does to a command: curly quotes, a dash for "--", and the capital letter it
    puts at the start of a message ("Docker ps"). Programs are lowercase, so a known one is lowercased back."""
    text = text.translate(SMART)
    word = text.split(" ", 1)[0]
    if word[:1].isupper() and word not in KNOWN and word.lower() in KNOWN:
        text = word.lower() + text[len(word):]
    return text


def parse(message: str) -> Command | None:
    """A Command if the message is one, else None (the model answers). Raises Refused for a command that
    must not run from the chat."""
    text = message.strip()
    forced = text.startswith("$")
    if forced:
        text = text[1:].strip()
    if not text or "\n" in text:
        return None
    target = None
    if text.startswith("@"):
        word, _, rest = text[1:].partition(" ")
        target = _resolve(word)
        if target is None:
            if forced:
                raise Refused(t(f"I don't know a server called {word}.", f"لا أعرف سيرفراً اسمه {word}."))
            return None
        text = rest.strip()
        forced = True              # "@server ..." is always meant as a command
        if text.startswith("$"):
            text = text[1:].strip()
        if not text:
            return None
    text = _keyboard(text)
    try:
        lex = shlex.shlex(text, posix=True, punctuation_chars=True)
        lex.whitespace_split = True
        lex.commenters = ""        # bash only starts a comment at a word's start: "a#; reboot" runs reboot
        tokens = list(lex)
    except ValueError:             # unbalanced quotes
        if forced:
            raise Refused(t("A quote is not closed.", "علامة اقتباس غير مغلقة."))
        return None
    if not tokens:
        return None
    prog = tokens[0].rsplit("/", 1)[-1]
    if not forced:
        if prog not in KNOWN:
            return None
        bare = _QUOTED.sub(" ", text)
        if _ARABIC.search(bare) or text.rstrip().endswith("?"):
            return None
        if any(w.lower().strip(",.!") in STOPWORDS for w in bare.split()[1:]):
            return None
    if SECRET.search(text):
        raise Refused(t("This touches passwords or keys: run it in the terminal, so they stay out of the chat.",
                        "هذا الأمر يمسّ كلمات سر أو مفاتيح: نفّذه من الطرفية حتى لا تبقى في المحادثة."))
    kind, text = classify(tokens, text)
    if kind is None:
        if not forced:
            return None
        kind = CHANGE
    target = target or DEFAULT_PLACE.get(prog) or _hint(tokens) or "host"
    target, where = _place(target)
    return Command(text=text, target=target, where=where, kind=kind)


# --- read-only or not -----------------------------------------------------------------------------

def classify(tokens: list[str], text: str) -> tuple[str | None, str]:
    """(READ | CHANGE | None, the command to run). None: not a command after all. Raises Refused."""
    if "`" in text or "$(" in text or "${" in text:
        return CHANGE, text
    if any(tok in OPERATORS for tok in tokens):
        return CHANGE, text
    segments, cur = [], []
    for tok in tokens:
        if tok == "|":
            segments.append(cur)
            cur = []
        else:
            cur.append(tok)
    segments.append(cur)
    if any(not s for s in segments):
        return CHANGE, text
    first = _segment(segments[0])
    if first is None:
        return None, text
    kinds = [first] + [READ if s[0] in FILTERS and _filter_ok(s) else CHANGE for s in segments[1:]]
    if len(segments) == 1 and first == READ:
        text = _adjust(segments[0], text)
    return (READ if all(k == READ for k in kinds) else CHANGE), text


FILTERS = {"grep", "egrep", "fgrep", "sort", "uniq", "head", "tail", "wc", "cut", "tr", "column", "nl", "cat"}


def _filter_ok(seg: list[str]) -> bool:
    if seg[0] == "sort" and any(a == "-o" or a.startswith(("-o", "--output", "--compress-program")) for a in seg):
        return False
    if seg[0] == "uniq" and len([a for a in seg[1:] if not a.startswith("-") or a == "-"]) > 1:
        return False               # uniq IN OUT writes OUT
    if seg[0] == "tail" and _has(seg, "-f", "-F", "--follow"):
        return False
    return True


def _adjust(seg: list[str], text: str) -> str:
    """Make a read-only command finish on its own: ping gets a count, top a single pass, docker stats one shot."""
    prog = seg[0].rsplit("/", 1)[-1]
    if prog == "ping" and not any(a.startswith("-c") for a in seg):
        return text.replace("ping", "ping -c 4", 1)
    if prog == "top" and "-b" not in seg:
        return text.replace("top", "top -b -n 1", 1)
    if prog == "top" and not any(a.startswith("-n") for a in seg):
        return text.replace("top", "top -n 1", 1)
    if prog == "docker" and len(seg) > 1 and seg[1] == "stats" and "--no-stream" not in seg:
        return text.replace("stats", "stats --no-stream", 1)
    return text


def _has(seg: list[str], *flags: str) -> bool:
    for a in seg[1:]:
        if a in flags:
            return True
        if any(f.startswith("--") and a.startswith(f + "=") for f in flags):
            return True
        # combined short flags: -fn100 has -f
        if a.startswith("-") and not a.startswith("--") and any(len(f) == 2 and f[0] == "-" and f[1] in a[1:]
                                                                for f in flags):
            return True
    return False


def _sub(seg: list[str], skip_with_value: tuple[str, ...] = ()) -> tuple[str, list[str]]:
    """The first word after the options (and the words after it). Options in skip_with_value take a value."""
    i = 1
    while i < len(seg) and seg[i].startswith("-"):
        i += 2 if seg[i] in skip_with_value else 1
    return (seg[i] if i < len(seg) else ""), seg[i + 1:]


def _never_ends(why: str) -> Refused:
    return Refused(t(f"{why} doesn't end on its own: run it in the terminal.",
                     f"{why} لا ينتهي من تلقاء نفسه: نفّذه من الطرفية."))


def _interactive(why: str) -> Refused:
    return Refused(t(f"{why} waits for typing: run it in the terminal.",
                     f"{why} ينتظر منك الكتابة: نفّذه من الطرفية."))


ALWAYS_READ = {"df", "du", "free", "uptime", "nproc", "lsblk", "lscpu", "uname", "whoami", "id", "pveversion",
               "ls", "wc", "stat", "getent", "last", "who", "w", "ps", "head", "cat", "grep", "egrep", "fgrep",
               "lsof", "pgrep", "lsusb", "lspci", "findmnt", "netstat", "lvs", "vgs", "pvs", "cmds", "which",
               "file", "tree", "echo", "printf"}
INTERACTIVE = {"less", "more", "most", "vi", "vim", "nano", "emacs", "htop", "btop", "mc", "ssh", "telnet",
               "screen", "tmux", "bash", "sh", "zsh", "passwd", "visudo", "ftp", "sftp"}
NEVER_ENDS = {"watch", "yes", "iotop", "nload", "iftop", "bmon"}
CHANGE_ONLY = {"rm", "rmdir", "mv", "cp", "mkdir", "touch", "chmod", "chown", "chgrp", "ln", "tar", "unzip", "zip",
               "gzip", "gunzip", "truncate", "tee", "dd", "sed", "awk", "reboot", "shutdown", "poweroff", "halt",
               "pkill", "killall", "vzdump", "wget", "ifreload", "ifup", "ifdown", "useradd", "userdel", "usermod",
               "groupadd", "crontab", "service", "mount", "umount", "modprobe", "sysctl", "iptables", "nft",
               "dpkg-reconfigure", "update-grub", "npx", "python3", "python", "perl", "certbot", "ufw", "rsync",
               "scp"}


def _segment(seg: list[str]) -> str | None:
    """READ, CHANGE or None (not a command), for one command without pipes."""
    prog = seg[0].rsplit("/", 1)[-1]
    args = seg[1:]
    rule = RULES.get(prog)
    if rule:
        return rule(seg)
    if prog in INTERACTIVE:
        raise _interactive(prog)
    if prog in NEVER_ENDS:
        raise _never_ends(prog)
    if prog in ALWAYS_READ:
        return READ
    if prog in CHANGE_ONLY:
        return CHANGE
    return None


def _date(seg):
    return CHANGE if _has(seg, "-s", "--set") else READ


def _hostname(seg):
    return READ if all(a in ("-s", "-f", "-d", "-i", "-I", "-A", "-a", "-y", "--short", "--fqdn", "--long",
                             "--domain", "--ip-address", "--all-ip-addresses", "--all-fqdns", "--alias",
                             "-V", "--version", "-h", "--help") for a in seg[1:]) else CHANGE


def _ss(seg):
    return CHANGE if _has(seg, "-K", "--kill") else READ


def _sensors(seg):
    return CHANGE if _has(seg, "-s", "--set") else READ


def _tail(seg):
    if _has(seg, "-f", "-F", "--follow"):
        raise _never_ends("tail -f")
    return READ


def _journalctl(seg):
    if _has(seg, "-f", "--follow"):
        raise _never_ends("journalctl -f")
    if any(a.split("=")[0] in ("--vacuum-size", "--vacuum-time", "--vacuum-files", "--rotate", "--flush",
                                "--sync", "--relinquish-var", "--smart-relinquish-var", "--setup-keys",
                                "--update-catalog") for a in seg[1:]):
        return CHANGE
    return READ


def _dmesg(seg):
    if _has(seg, "-w", "-W", "--follow", "--follow-new"):
        raise _never_ends("dmesg -w")
    return CHANGE if _has(seg, "-C", "-c", "--clear", "--read-clear", "-D", "-E", "-n", "--console-off",
                          "--console-on", "--console-level") else READ


def _find(seg):
    if any(a in ("-delete", "-exec", "-execdir", "-ok", "-okdir", "-fprint", "-fprint0", "-fprintf", "-fls")
           for a in seg[1:]):
        return CHANGE
    if len(seg) > 1 and not seg[1].startswith(("/", ".", "~", "-")):
        return None                # "find big files" is a sentence
    return READ


def _ping(seg):
    for i, a in enumerate(seg):
        n = seg[i + 1] if a == "-c" and i + 1 < len(seg) else a[2:] if a.startswith("-c") else ""
        if n.isdigit() and int(n) > 20:
            raise Refused(t("At most 20 pings from the chat.", "20 طلب ping كحد أقصى من المحادثة."))
    if _has(seg, "-f"):
        return CHANGE
    return READ


def _curl(seg):
    for i, a in enumerate(seg[1:], 1):
        if a in ("-X", "--request") and i + 1 < len(seg) and seg[i + 1].upper() not in ("GET", "HEAD"):
            return CHANGE
        if a.startswith("--request=") and a.split("=", 1)[1].upper() not in ("GET", "HEAD"):
            return CHANGE
        if "%output{" in a:          # -w '%output{file}' writes a file
            return CHANGE
    if _has(seg, "-d", "--data", "--data-raw", "--data-binary", "--data-urlencode", "-F", "--form", "-T",
            "--upload-file", "-o", "-O", "--output", "--remote-name", "-K", "--config", "--json",
            "-c", "--cookie-jar", "-D", "--dump-header", "--trace", "--trace-ascii", "--stderr", "--libcurl",
            "--etag-save", "--hsts", "--alt-svc", "--output-dir", "--remote-name-all", "--create-dirs"):
        return CHANGE
    return READ


def _top(seg):
    return READ


def _ip(seg):
    words = [a for a in seg[1:] if not a.startswith("-")]
    if not words:
        return READ if len(seg) > 1 else None
    if words[0] not in ("a", "addr", "address", "r", "ro", "route", "l", "link", "n", "neigh", "neighbor",
                        "neighbour", "rule", "maddr", "netns", "tunnel", "monitor"):
        return None
    if "monitor" in words:
        raise _never_ends("ip monitor")
    if set(words) & {"add", "del", "delete", "set", "flush", "change", "replace", "append", "prepend", "restore",
                     "exec", "up", "down"}:
        return CHANGE
    return READ


def _systemctl(seg):
    sub, rest = _sub(seg, ("-t", "--type", "--state", "-p", "--property", "-n", "--lines"))
    if sub == "" or sub in ("status", "is-active", "is-enabled", "is-failed", "list-units", "list-unit-files",
                            "list-timers", "list-sockets", "list-dependencies", "list-jobs", "show", "cat",
                            "get-default", "list-machines"):
        if sub == "status" and _has(seg, "-f", "--follow"):
            raise _never_ends("systemctl status -f")
        return READ
    if sub == "edit":
        raise _interactive("systemctl edit")
    if sub in ("start", "stop", "restart", "reload", "try-restart", "reload-or-restart", "try-reload-or-restart",
               "enable", "disable", "reenable", "mask", "unmask", "daemon-reload", "daemon-reexec", "kill",
               "reset-failed", "isolate", "reboot", "poweroff", "halt", "suspend", "set-property", "preset",
               "set-default"):
        return CHANGE
    return None


def _service(seg):
    return READ if len(seg) == 3 and seg[2] == "status" else CHANGE


def _subcommands(read: set[str], change: set[str], interactive: set[str] = frozenset(),
                 never: set[str] = frozenset(), skip: tuple[str, ...] = (), bare: str | None = None):
    def rule(seg):
        sub, _ = _sub(seg, skip)
        if not sub:
            return bare
        if sub in interactive:
            raise _interactive(f"{seg[0]} {sub}")
        if sub in never:
            raise _never_ends(f"{seg[0]} {sub}")
        if sub in read:
            return READ
        if sub in change:
            return CHANGE
        return None
    return rule


def _pct(seg):
    sub, rest = _sub(seg)
    if sub == "exec":              # pct exec <id> -- <command>: the inner command decides
        if "--" in seg:
            inner = seg[seg.index("--") + 1:]
            return (_segment(inner) or CHANGE) if inner else CHANGE
        return CHANGE
    return _subcommands(
        {"list", "status", "config", "listsnapshot", "df", "pending", "cpusets", "help"},
        {"start", "stop", "shutdown", "reboot", "suspend", "resume", "set", "resize", "snapshot", "rollback",
         "delsnapshot", "unlock", "push", "pull", "restore", "destroy", "clone", "migrate", "mount", "unmount",
         "rescan", "template", "create", "move-volume", "fstrim", "remote-migrate"},
        interactive={"enter", "console"})(seg)


def _docker(seg):
    sub, rest = _sub(seg, ("-H", "--host", "--context", "-c", "--config", "-l", "--log-level"))
    if sub in ("logs",) and _has(seg, "-f", "--follow"):
        raise _never_ends("docker logs -f")
    if sub == "events" and "--until" not in " ".join(seg):
        raise _never_ends("docker events")
    if sub == "exec":
        opts, i = [], seg.index("exec") + 1
        while i < len(seg) and seg[i].startswith("-"):
            opts.append(seg[i])
            i += 2 if seg[i] in ("-e", "--env", "-u", "--user", "-w", "--workdir", "--env-file", "--detach-keys") else 1
        if any(o in ("-i", "-t", "-it", "-ti", "--interactive", "--tty") for o in opts):
            raise _interactive("docker exec -it")
        inner = seg[i + 1:]
        return (_segment(inner) or CHANGE) if inner else CHANGE
    if sub in ("compose",):
        csub, _ = _sub(["compose"] + rest, ("-f", "--file", "-p", "--project-name", "--env-file"))
        if csub == "logs" and _has(seg, "-f", "--follow"):
            raise _never_ends("docker compose logs -f")
        return READ if csub in ("ps", "logs", "ls", "config", "images", "top", "version") else CHANGE
    groups = {"network": {"ls", "inspect"}, "volume": {"ls", "inspect"}, "image": {"ls", "inspect", "history"},
              "container": {"ls", "inspect", "logs", "port", "top", "diff"}, "system": {"df", "info"},
              "context": {"ls", "inspect", "show"}, "builder": set(), "buildx": {"ls", "version"}}
    if sub in groups:
        inner, _ = _sub([sub] + rest)
        if sub == "container" and inner == "logs" and _has(seg, "-f", "--follow"):
            raise _never_ends("docker container logs -f")
        return READ if inner in groups[sub] else CHANGE
    if sub in ("ps", "images", "logs", "inspect", "port", "top", "stats", "version", "info", "history", "diff",
               "events", "search"):
        return READ
    if sub in ("attach", "login"):
        raise _interactive(f"docker {sub}")
    if sub in ("run", "start", "stop", "restart", "rm", "rmi", "pull", "push", "build", "kill", "pause",
               "unpause", "update", "rename", "cp", "commit", "create", "save", "load", "import", "export", "tag",
               "logout", "wait", "prune"):
        return CHANGE
    return None


def _compose_v1(seg):
    sub, _ = _sub(seg, ("-f", "--file", "-p", "--project-name", "--env-file"))
    if sub == "logs" and _has(seg, "-f", "--follow"):
        raise _never_ends("docker-compose logs -f")
    if not sub:
        return None
    return READ if sub in ("ps", "logs", "config", "images", "top", "version", "ls") else CHANGE


def _nginx(seg):
    if any(a in ("-t", "-T", "-v", "-V", "-h", "-?") for a in seg[1:]) and "-s" not in seg:
        return READ
    return CHANGE


def _apt(seg):
    sub, _ = _sub(seg, ("-o", "-c", "-t"))
    if sub in ("list", "search", "show", "policy", "depends", "rdepends", "showsrc", "madison", "stats"):
        return READ
    if sub in ("install", "remove", "purge", "upgrade", "full-upgrade", "dist-upgrade", "autoremove", "update",
               "reinstall", "clean", "autoclean", "build-dep", "satisfy", "edit-sources"):
        if sub == "edit-sources":
            raise _interactive("apt edit-sources")
        return CHANGE
    return None


def _dpkg(seg):
    if not all(a in ("-l", "-L", "-s", "-S", "-p", "--list", "--listfiles", "--status", "--search", "--print-avail",
                     "--get-selections", "--audit", "-C") or not a.startswith("-") for a in seg[1:]):
        return CHANGE
    if any(a in ("-l", "-L", "-s", "-S", "-p", "--list", "--listfiles", "--status", "--search", "--print-avail",
                 "--get-selections", "--audit", "-C") for a in seg[1:]):
        return READ
    return CHANGE


def _kill(seg):
    rest = [a for a in seg[1:] if not (a.startswith("-") and (a[1:].isdigit() or a[1:].isalpha()))]
    if rest and all(a.isdigit() for a in rest):
        return CHANGE
    if seg[1:] == ["-l"]:
        return READ
    return None


def _smartctl(seg):
    if _has(seg, "-t", "--test", "-s", "--smart", "-X", "--abort", "-o", "--offlineauto", "-S", "--saveauto"):
        return CHANGE
    return READ if len(seg) > 1 else None


def _sql_read(sql: str) -> bool:
    s = sql.strip().rstrip(";").strip()
    return bool(re.match(r"(?is)^(select|show|describe|desc|explain|\\d|\\l|\\dt|\\du|\\x|\\conninfo)\b", s)) \
        and ";" not in s and not SQL_WRITES.search(s)


SQL_WRITES = re.compile(           # things a SELECT or EXPLAIN can do besides reading
    r"(?is)\binto\b|\bset\s|\bexplain\b.*\banaly[sz]e\b|\bfor\s+(update|share|no\s+key)\b|"
    r"\b(pg_sleep|pg_terminate_backend|pg_cancel_backend|pg_reload_conf|pg_rotate_logfile|pg_switch_wal|"
    r"pg_create_\w+|pg_drop_\w+|pg_advisory\w*|pg_read_\w*file|pg_ls_dir|pg_promote|setval|nextval|set_config|"
    r"lo_\w+|dblink\w*|load_file|get_lock|release_lock|sleep|benchmark|writefile|readfile|load_extension|edit|"
    r"fts3_tokenizer)\s*\(")


def _mariadb(seg):
    if any(a == "-p" or (a.startswith("-p") and len(a) > 2) or a.startswith("--password") for a in seg[1:]):
        raise _no_password_args(seg[0])
    if any(a.split("=")[0] in ("--init-command", "--tee", "--pager", "--plugin-dir", "--default-auth",
                                "--defaults-file", "--defaults-extra-file", "--load-data-local-dir", "--local-infile")
           for a in seg[1:]):
        return CHANGE
    sql = None
    for i, a in enumerate(seg[1:], 1):
        if a in ("-e", "--execute") and i + 1 < len(seg):
            sql = seg[i + 1]
        elif a.startswith("--execute="):
            sql = a.split("=", 1)[1]
        elif a.startswith("-e") and len(a) > 2:
            sql = a[2:]
    if sql is None:
        raise _interactive(seg[0])
    return READ if _sql_read(sql) else CHANGE


def _psql(seg):
    if _has(seg, "-f", "--file", "-o", "--output", "-L", "--log-file"):
        return CHANGE
    sql = None
    for i, a in enumerate(seg[1:], 1):
        if a in ("-c", "--command") and i + 1 < len(seg):
            sql = seg[i + 1]
        elif a.startswith("--command="):
            sql = a.split("=", 1)[1]
    if sql is None:
        if _has(seg, "-l", "--list"):
            return READ
        raise _interactive("psql")
    return READ if _sql_read(sql) else CHANGE


REDIS_READ = {"PING", "INFO", "DBSIZE", "GET", "MGET", "TTL", "PTTL", "TYPE", "EXISTS", "SCAN", "KEYS", "STRLEN",
              "LLEN", "LRANGE", "LINDEX", "HGET", "HMGET", "HGETALL", "HKEYS", "HVALS", "HLEN", "HEXISTS", "SCARD",
              "SMEMBERS", "SISMEMBER", "ZCARD", "ZRANGE", "ZSCORE", "ZRANK", "CONFIG", "CLIENT", "MEMORY",
              "SLOWLOG", "LASTSAVE", "TIME", "ROLE", "OBJECT", "XLEN", "XRANGE", "XINFO", "PUBSUB", "COMMAND",
              "LATENCY"}


def _no_password_args(prog: str) -> Refused:
    return Refused(t(f"Don't put a password in the chat: run {prog} with it in the terminal.",
                     f"لا تضع كلمة سر في المحادثة: نفّذ {prog} بها من الطرفية."))


def _redis(seg):
    if any(a in ("-a", "--pass", "--askpass", "--user") or a.startswith("--pass=") for a in seg[1:]):
        raise _no_password_args("redis-cli")
    i = 1
    while i < len(seg) and seg[i].startswith("-"):
        if seg[i] in ("--scan", "--bigkeys", "--memkeys", "--stat-never", "--latency-never"):
            return READ
        if seg[i] in ("--stat", "--latency", "--latency-history", "-r"):
            raise _never_ends(f"redis-cli {seg[i]}")
        i += 2 if seg[i] in ("-h", "-p", "-n", "-s", "-u", "--user", "--pattern", "-i", "-d") else 1
    if i >= len(seg):
        raise _interactive("redis-cli")
    cmd, rest = seg[i].upper(), [a.upper() for a in seg[i + 1:]]
    if cmd in ("MONITOR", "SUBSCRIBE", "PSUBSCRIBE"):
        raise _never_ends(f"redis-cli {cmd}")
    if cmd == "CONFIG" and (not rest or rest[0] != "GET"):
        return CHANGE
    if cmd == "CLIENT" and (not rest or rest[0] not in ("LIST", "INFO", "GETNAME", "ID")):
        return CHANGE
    if cmd in ("SLOWLOG", "LATENCY") and rest and rest[0] == "RESET":
        return CHANGE
    if cmd == "MEMORY" and rest[:1] == ["PURGE"]:
        return CHANGE
    return READ if cmd in REDIS_READ else CHANGE


SQLITE_OPTS = {"-readonly", "-header", "-noheader", "-column", "-csv", "-json", "-line", "-list", "-box", "-table",
               "-markdown", "-html", "-quote", "-batch"}
SQLITE_DOT = {".tables", ".schema", ".indexes", ".indices", ".databases", ".dbinfo", ".mode", ".headers",
              ".show", ".help", ".dump", ".fullschema", ".width"}


def _sqlite3(seg):
    """READ only with -readonly, plain display options, and SELECTs or listing dot-commands: the CLI's
    .shell/.system/.output/.load and writefile() act even on a read-only database."""
    if "-readonly" not in seg:
        return CHANGE
    rest = [a for a in seg[1:] if a not in SQLITE_OPTS]
    if any(a.startswith("-") for a in rest):
        return CHANGE
    for a in rest[1:]:                 # rest[0] is the database file
        if a.startswith("."):
            if a.split()[0] not in SQLITE_DOT:
                return CHANGE
        elif not _sql_read(a):
            return CHANGE
    return READ


def _su(seg):
    """su - postgres -c "psql -c '…'": the inner command decides."""
    if "-c" in seg and seg.index("-c") + 1 < len(seg):
        inner = seg[seg.index("-c") + 1]
        try:
            lex = shlex.shlex(inner, posix=True, punctuation_chars=True)
            lex.whitespace_split, lex.commenters = True, ""
            kind, _ = classify(list(lex), inner)
        except ValueError:
            return CHANGE
        return kind or CHANGE
    raise _interactive("su")


def _runuser(seg):
    if "--" in seg:
        inner = seg[seg.index("--") + 1:]
        return (_segment(inner) or CHANGE) if inner else CHANGE
    return _su(seg)


def _git(seg):
    if any(a in ("-c", "--config-env", "--exec-path") or a.startswith(("--config-env=", "--exec-path=", "--output",
           "-O", "--open-files-in-pager", "--ext-diff", "--textconv")) for a in seg[1:]):
        return CHANGE              # -c core.fsmonitor=…, grep -O<cmd> and diff drivers run programs; --output writes
    sub, rest = _sub(seg, ("-C", "--git-dir", "--work-tree"))
    if sub in ("status", "log", "diff", "show", "blame", "shortlog", "ls-files", "rev-parse", "describe",
               "reflog", "whatchanged", "grep", "ls-remote", "count-objects"):
        return READ
    if sub == "branch" and all(a.startswith("-") and a in ("-a", "-r", "-v", "-vv", "--list", "--all") for a in rest):
        return READ
    if sub == "remote" and all(a in ("-v", "show") for a in rest):
        return READ
    if sub == "tag" and not rest:
        return READ
    if sub == "config" and any(a in ("--list", "-l", "--get", "--get-all") for a in rest):
        return READ
    if sub in ("commit",) and not _has(seg, "-m", "--message", "-F", "--file", "--no-edit"):
        raise _interactive("git commit without -m")
    return CHANGE if sub else None


def _versions_only(*extra_read: str):
    def rule(seg):
        if len(seg) > 1 and all(a in ("-v", "--version", "-V", "version", *extra_read) for a in seg[1:]):
            return READ
        return CHANGE if len(seg) > 1 else None
    return rule


def _jarvis(seg):
    sub, rest = _sub(seg)
    if sub in ("status", "tools", "approvals") or (sub == "dataset" and rest[:1] == ["stats"]):
        return READ
    if sub in ("chat", "set-pin", "set-secret", "mcp", "api"):
        raise _interactive(f"jarvis {sub}")
    if sub == "ask":
        raise Refused(t("That one uses the AI: just write your question here.",
                        "هذا يستعمل الذكاء الاصطناعي: اكتب سؤالك هنا مباشرة."))
    return CHANGE if sub else None


def _lezrag_hw(seg):
    if seg[1:] in (["read"], ["profile"], []):
        return READ
    return CHANGE


def _lezrag_net(seg):
    if len(seg) == 1:
        return READ
    if seg[1] == "daemon":
        raise _never_ends("lezrag-net daemon")
    return CHANGE


def _tcpdump(seg):
    if not any(a.startswith("-c") for a in seg[1:]):
        raise _never_ends("tcpdump without -c")
    return CHANGE if _has(seg, "-w") else READ


def _tree(seg):
    return CHANGE if _has(seg, "-o") else READ


def _file(seg):
    return CHANGE if _has(seg, "-C", "--compile") else READ


def _timedatectl(seg):
    sub, _ = _sub(seg)
    return READ if sub in ("", "status", "show", "list-timezones", "timesync-status", "show-timesync") else CHANGE


_NPM = _subcommands({"ls", "list", "outdated", "view", "info", "-v", "--version", "doctor", "audit"},
                   {"install", "i", "ci", "uninstall", "remove", "update", "run", "start", "test", "init",
                    "publish", "link", "exec", "rebuild", "cache", "prune", "dedupe"})

RULES = {
    "date": _date, "hostname": _hostname, "ss": _ss, "sensors": _sensors, "tail": _tail, "journalctl": _journalctl,
    "dmesg": _dmesg, "find": _find, "ping": _ping, "curl": _curl, "top": _top, "ip": _ip, "systemctl": _systemctl,
    "service": _service, "pct": _pct, "docker": _docker, "docker-compose": _compose_v1, "nginx": _nginx,
    "apt": _apt, "apt-get": _apt, "apt-cache": _apt, "dpkg": _dpkg, "kill": _kill, "smartctl": _smartctl,
    "mariadb": _mariadb, "mysql": _mariadb, "psql": _psql, "redis-cli": _redis, "sqlite3": _sqlite3, "su": _su,
    "runuser": _runuser, "git": _git, "jarvis": _jarvis, "lezrag-hw": _lezrag_hw, "lezrag-net": _lezrag_net,
    "tcpdump": _tcpdump, "timedatectl": _timedatectl, "tree": _tree, "file": _file,
    "qm": _subcommands({"list", "status", "config", "listsnapshot", "pending", "showcmd", "help"},
                       {"start", "stop", "shutdown", "reboot", "reset", "suspend", "resume", "set", "resize",
                        "snapshot", "rollback", "delsnapshot", "unlock", "destroy", "clone", "migrate", "create",
                        "template", "importdisk", "move-disk", "rescan"}, interactive={"terminal", "monitor"}),
    "pvesm": _subcommands({"status", "list", "path", "scan", "help"},
                          {"add", "remove", "set", "alloc", "free", "prune-backups", "import", "export"}),
    "pvesh": _subcommands({"get", "ls", "usage", "help"}, {"create", "set", "delete"},
                          skip=("--output-format",)),
    "pveam": _subcommands({"list", "available", "update", "help"}, {"download", "remove"}),
    "zfs": _subcommands({"list", "get", "help"}, {"create", "destroy", "snapshot", "rollback", "set", "send",
                                                  "receive", "mount", "unmount", "rename", "clone", "promote"}),
    "zpool": _subcommands({"list", "status", "get", "history", "iostat", "help"},
                          {"create", "destroy", "add", "remove", "scrub", "import", "export", "set", "clear",
                           "online", "offline", "replace", "attach", "detach", "upgrade", "trim"}),
    "tailscale": _subcommands({"status", "ip", "netcheck", "version", "whois", "ping", "dns", "metrics"},
                              {"up", "down", "set", "logout", "serve", "funnel", "cert", "file", "switch", "update",
                               "lock", "drive"}, interactive={"login", "ssh"}),
    "ceph": lambda seg: READ if (seg[1:2] in (["-s"], ["status"], ["health"], ["df"], ["versions"], ["-v"],
                                              ["version"])
                                 or seg[1:3] in (["osd", "ls"], ["osd", "tree"], ["osd", "df"], ["osd", "stat"],
                                                 ["mon", "stat"], ["mon", "dump"])) else
    (CHANGE if len(seg) > 1 else None),
    "npm": lambda seg: CHANGE if "fix" in seg[2:] else _NPM(seg),
    "composer": _subcommands({"show", "outdated", "depends", "why", "why-not", "licenses", "diagnose", "-V",
                              "--version", "validate", "info", "search"},
                             {"install", "require", "remove", "update", "dump-autoload", "create-project", "run",
                              "clear-cache", "self-update", "config", "init", "exec"}),
    "pip": _subcommands({"list", "show", "freeze", "check", "--version", "-V", "search", "index"},
                        {"install", "uninstall", "download", "wheel", "cache", "config"}),
    "pip3": None,
    "node": _versions_only(), "php": _versions_only("-m", "-i", "--ini"),
}
RULES["pip3"] = RULES["pip"]
KNOWN = set(RULES) | ALWAYS_READ | INTERACTIVE | NEVER_ENDS | CHANGE_ONLY


# --- running and showing ------------------------------------------------------------------------

def run_read(cmd: Command) -> str:
    """Run a read-only command now; the answer to show (also audited)."""
    from .tools_host import run_shell
    args = {"target": cmd.target, "command": cmd.text}
    try:
        out = run_shell(cmd.target, cmd.text, READ_TIMEOUT)
    except Exception as exc:
        db.audit(SOURCE, "shell", "read", args, False, f"{type(exc).__name__}: {exc}")
        return render(cmd.text, cmd.where, f"{type(exc).__name__}: {exc}", 1)
    db.audit(SOURCE, "shell", "read", args, out["exit_code"] == 0, f"exit {out['exit_code']}: {out['output'][-300:]}")
    return render(cmd.text, cmd.where, out["output"], out["exit_code"])


def request_change(cmd: Command) -> tuple[str, str | None]:
    """Ask for the owner's approval (the usual run_command request); (answer, approval id or None)."""
    from . import tools
    try:
        req = tools.execute("run_command", {"target": cmd.target, "command": cmd.text,
                                            "reason": t("Typed by you in the chat", "كتبته أنت في المحادثة")},
                            source=SOURCE)
    except tools.ToolRefused as exc:
        return t(f"Commands that change things are off on this server: {exc}",
                 f"الأوامر التي تغيّر شيئاً معطّلة في هذا السيرفر: {exc}"), None
    rid = (req or {}).get("pending_approval")
    return (f"$ {cmd.text}   [{cmd.where}]\n"
            + t("Changes something: approve below.", "يغيّر شيئاً: وافق في الأسفل.")), rid


def render(command: str, where: str, output: str, code: int) -> str:
    """How a command and its output look in the chat: the app shows a reply that starts with "$ " as a terminal."""
    body = redact((output or "").rstrip()) or t("(no output)", "(لا مخرجات)")
    if len(body) > SHOW_CHARS:
        body = "…\n" + body[-SHOW_CHARS:]
    tail = "" if code == 0 else f"\n[exit {code}]"
    return f"$ {command}   [{where}]\n{body}{tail}"


def decision_text(rid: str, res: dict, approved: bool) -> str:
    """The answer after the owner approved or denied a command typed in the chat (no LLM)."""
    import json
    with db.connect() as conn:
        row = conn.execute("SELECT args, result FROM approvals WHERE id = ?", (rid,)).fetchone()
    args = json.loads(row["args"]) if row else {}
    command, target = args.get("command", "?"), str(args.get("target", "host"))
    where = _place(target)[1]
    if not approved:
        return f"$ {command}   [{where}]\n" + t("Not run: you denied it.", "لم يُنفَّذ: رفضته.")
    raw = (row["result"] if row and row["result"] else res.get("result")) or ""
    try:
        out = json.loads(raw)
        return render(command, where, out.get("output", ""), int(out.get("exit_code", 0)))
    except (ValueError, TypeError, AttributeError):
        pass
    cut = _cut_output(raw)
    if cut:
        return render(command, where, cut[0] + "\n[…]", cut[1])
    return render(command, where, raw, 0 if res.get("status") == "done" else 1)


def _cut_output(raw: str) -> tuple[str, int] | None:
    """Output and exit code of a run_command result whose JSON the database cut (it keeps 4000 characters):
    run_shell writes exit_code, then output, so both are there, the output up to the cut."""
    import json
    m = re.search(r'"exit_code": (-?\d+), "output": "', raw)
    if not m:
        return None
    rest = raw[m.end():]
    for end in range(len(rest), max(len(rest) - 8, -1), -1):   # the cut may split an escape such as \n or \u00e9
        try:
            return json.loads(f'"{rest[:end]}"'), int(m.group(1))
        except ValueError:
            continue
    return None


def publish(session: str, source: str, text: str, answer: str, approvals: list[str]) -> None:
    """Show the command and its result in the live view, like a run of the agent."""
    run_id = f"c{time.time_ns():x}"
    live.publish("run_start", run=run_id, session=session, source=source, text=redact(text)[:2000])
    for rid in approvals:
        live.publish("approval", run=run_id, approval=rid, tool="run_command")
    live.publish("run_end", run=run_id, answer=redact(answer)[:4000], approvals=approvals, steps=0, ms=0)


def source_of(rid: str) -> str:
    """Who asked for an approval: SOURCE when the owner typed the command in the chat."""
    with db.connect() as conn:
        row = conn.execute("SELECT source FROM approvals WHERE id = ?", (rid,)).fetchone()
    return row["source"] if row else ""
