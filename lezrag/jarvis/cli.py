"""Command line: jarvis chat | ask | status | monitor | summary | tools | test-notify | dataset | rate"""
from __future__ import annotations

import argparse
import json
import sys
from .i18n import t


def _print_tool(name: str, args: dict) -> None:
    shown = json.dumps(args, ensure_ascii=False) if args else ""
    print(f"  · {name} {shown}", file=sys.stderr)


def cmd_chat(_args) -> int:
    from .agent import Agent
    from .llm import NoProvider

    try:
        import readline  # noqa: F401  (line editing / history)
    except ImportError:
        pass
    agent = Agent(on_tool=_print_tool)
    print("Lezrag is ready. Type your question, or exit to leave.")
    while True:
        try:
            text = input("\nyou › ").strip()
        except (EOFError, KeyboardInterrupt):
            print()
            return 0
        if text.lower() in {"exit", "quit", "خروج"}:
            return 0
        if not text:
            continue
        try:
            print(f"\nlezrag › {agent.ask(text)}")
        except NoProvider as exc:
            print(f"\n✗ {exc}", file=sys.stderr)


def cmd_ask(args) -> int:
    from .agent import Agent
    from .llm import NoProvider

    try:
        print(Agent(on_tool=_print_tool).ask(" ".join(args.question)))
        return 0
    except NoProvider as exc:
        print(f"✗ {exc}", file=sys.stderr)
        return 2


def cmd_status(_args) -> int:
    from . import tools

    for name in ("server_status", "list_containers", "storage_status", "check_services", "active_alerts",
                 "boot_history"):
        print(f"== {name}")
        try:
            print(json.dumps(tools.execute(name, {}, source="cli"), ensure_ascii=False, indent=2, default=str))
        except Exception as exc:
            print(f"error: {exc}")
    return 0


def cmd_monitor(args) -> int:
    from .monitor import run_once
    from .tools_phone import place_due_calls

    try:
        if n := place_due_calls():
            print(f"placed {n} scheduled call(s)")
    except Exception as exc:  # a broken schedule must not stop the health checks
        print(f"scheduled calls: {exc}")
    findings = run_once()
    firing = [f for f in findings if f.firing]
    if args.verbose or firing:
        for f in firing:
            print(f"FIRING {f.key}: {f.message}")
        print(f"{len(findings)} checks, {len(firing)} firing")
    return 0


def cmd_summary(_args) -> int:
    from .monitor import summary

    print(summary())
    return 0


def cmd_tools(_args) -> int:
    from . import tools
    from .config import settings

    allowed = tools.Tier.parse(settings().max_tier)
    for t in tools.REGISTRY.values():
        mark = "✓" if t.tier <= allowed else "✗"
        print(f"{mark} [{t.tier.label:11}] {t.domain:8} {t.name}: {t.description}")
    return 0


def cmd_test_notify(_args) -> int:
    from . import notify

    ok = notify.send(t("🧪 Lezrag: test", "🧪 لزرگ: اختبار"), t("If you got this, notifications work.", "إذا وصلك هذا فالإشعارات تعمل."), "default", ["test_tube"])
    print("sent" if ok else "failed")
    return 0 if ok else 1


def cmd_api(_args) -> int:
    from .api import serve

    serve()
    return 0


def cmd_mcp(args) -> int:
    from .mcp_server import serve

    serve(args.server)
    return 0


def cmd_diagnose(args) -> int:
    from .diagnose import run

    print(run(args.key, " ".join(args.message) or args.key))
    return 0


def cmd_approvals(_args) -> int:
    import time

    from .approvals import pending

    for a in pending():
        print(f"{a['id']}  {time.strftime('%m-%d %H:%M', time.localtime(a['created']))}  "
              f"{a['status']:8}  {a['tool']} {a['args']}")
    return 0


def cmd_set_pin(_args) -> int:
    import getpass

    from .web_api import set_pin

    pin = getpass.getpass("PIN for the web terminal (6+ digits/characters): ")
    if len(pin) < 6:
        print("too short: at least 6")
        return 1
    if getpass.getpass("again: ") != pin:
        print("the two entries differ")
        return 1
    set_pin(pin)
    print("PIN saved. Restart not needed.")
    return 0


SECRET_NAMES = {
    "ELEVENLABS_API_KEY": "ElevenLabs (Lezrag's call voice)",
    "UNREAL_SPEECH_API_KEY": "Unreal Speech (English voice, backup)",
    "GEMINI_API_KEY_2": "second Gemini key",
    "GEMINI_API_KEY_3": "third Gemini key",
    "BAZAARLINK_API_KEY": "BazaarLink router",
    "ORCA_API_KEY": "Orca Router",
    "GROQ_API_KEY": "Groq", "GEMINI_API_KEY": "Gemini", "OPENROUTER_API_KEY": "OpenRouter",
}


def cmd_set_secret(args) -> int:
    """Store API keys in secrets.env without them appearing on screen, in shell history or in logs."""
    import getpass
    import os
    import subprocess

    from .config import CONFIG_DIR

    names = args.names or [n for n in SECRET_NAMES if n not in ("GROQ_API_KEY", "GEMINI_API_KEY", "OPENROUTER_API_KEY")]
    bad = [n for n in names if n not in SECRET_NAMES]
    if bad:
        print("unknown: " + ", ".join(bad) + "\nknown: " + ", ".join(SECRET_NAMES))
        return 1
    path = CONFIG_DIR / "secrets.env"
    lines = path.read_text(encoding="utf-8").splitlines() if path.exists() else []
    changed = []
    for name in names:
        value = getpass.getpass(f"{name} ({SECRET_NAMES[name]}), paste then Enter (empty = skip): ").strip()
        if not value:
            continue
        if any(c in value for c in "\n\r \"'"):
            print(f"  {name}: contains spaces or quotes, not saved")
            continue
        lines = [l for l in lines if not l.startswith(name + "=")] + [f"{name}={value}"]
        changed.append(f"{name} (…{value[-4:]})")
    if not changed:
        print("nothing changed")
        return 0
    st = path.stat() if path.exists() else None
    tmp = path.with_suffix(".tmp")
    tmp.write_text("\n".join(lines) + "\n", encoding="utf-8")
    if st:
        os.chown(tmp, st.st_uid, st.st_gid)
        os.chmod(tmp, st.st_mode & 0o777)
    tmp.replace(path)
    print("saved: " + ", ".join(changed))
    if not args.no_restart:
        subprocess.run(["systemctl", "restart", "jarvis-api"], check=False)
        print("jarvis-api restarted")
    return 0


def cmd_dataset(args) -> int:
    """Training data for a local model: stats, or export as JSON lines (redacted)."""
    from . import trajectories

    if args.action == "stats":
        print(json.dumps(trajectories.stats(), ensure_ascii=False, indent=2))
        return 0
    import time
    from pathlib import Path

    labels = set(args.labels.split(",")) if args.labels else None
    since = time.time() - args.days * 86400 if args.days else 0
    path = Path(args.output or f"/var/lib/jarvis/dataset-{time.strftime('%Y%m%d-%H%M')}.jsonl")
    with path.open("w", encoding="utf-8") as f:
        n = trajectories.export(f, labels=labels, since=since)
    path.chmod(0o600)
    print(f"{n} runs -> {path}")
    return 0


def cmd_rate(args) -> int:
    from . import db, trajectories

    run = args.run
    if run == "last":
        with db.connect() as conn:
            trajectories._ensure(conn)
            row = conn.execute("SELECT id FROM trajectories ORDER BY ts DESC LIMIT 1").fetchone()
        if not row:
            print("no runs saved yet", file=sys.stderr)
            return 1
        run = row["id"]
    if not trajectories.rate(run, args.rating, " ".join(args.note)):
        print(f"unknown run {run}", file=sys.stderr)
        return 1
    print(f"{run}: {args.rating:+d}")
    return 0


def main(argv: list[str] | None = None) -> int:
    p = argparse.ArgumentParser(prog="jarvis", description="Jarvis: agent for the mel Proxmox server")
    sub = p.add_subparsers(dest="cmd", required=True)
    sub.add_parser("chat", help="interactive chat").set_defaults(func=cmd_chat)
    a = sub.add_parser("ask", help="one question, one answer")
    a.add_argument("question", nargs="+")
    a.set_defaults(func=cmd_ask)
    sub.add_parser("status", help="print server state using the read tools (no LLM)").set_defaults(func=cmd_status)
    m = sub.add_parser("monitor", help="run the monitor checks once (systemd timer runs this)")
    m.add_argument("-v", "--verbose", action="store_true")
    m.set_defaults(func=cmd_monitor)
    sub.add_parser("summary", help="send the morning summary now").set_defaults(func=cmd_summary)
    sub.add_parser("tools", help="list tools and whether the current tier allows them").set_defaults(func=cmd_tools)
    sub.add_parser("test-notify", help="send a test ntfy notification").set_defaults(func=cmd_test_notify)
    sub.add_parser("api", help="run the HTTP API (systemd runs this)").set_defaults(func=cmd_api)
    mc = sub.add_parser("mcp", help="run an MCP server on stdio")
    mc.add_argument("server", choices=["proxmox", "coolify"])
    mc.set_defaults(func=cmd_mcp)
    dg = sub.add_parser("diagnose", help="diagnose an alert now (read-only) and send the result")
    dg.add_argument("key")
    dg.add_argument("message", nargs="*")
    dg.set_defaults(func=cmd_diagnose)
    sub.add_parser("approvals", help="recent approval requests").set_defaults(func=cmd_approvals)
    sub.add_parser("set-pin", help="set the PIN that opens the terminal in the web page").set_defaults(func=cmd_set_pin)
    ss = sub.add_parser("set-secret", help="store API keys (typed hidden) in secrets.env")
    ss.add_argument("names", nargs="*", help="which keys; default: the new provider and voice keys")
    ss.add_argument("--no-restart", action="store_true")
    ss.set_defaults(func=cmd_set_secret)
    ds = sub.add_parser("dataset", help="training data from saved runs: stats | export")
    ds.add_argument("action", choices=["stats", "export"])
    ds.add_argument("-o", "--output", help="file to write (default /var/lib/jarvis/dataset-<time>.jsonl)")
    ds.add_argument("--labels", help="keep only these labels, comma-separated: good,bad,unrated")
    ds.add_argument("--days", type=float, default=0, help="only runs from the last N days")
    ds.set_defaults(func=cmd_dataset)
    rt = sub.add_parser("rate", help="rate an answer for the training data: jarvis rate last 1 | <run> -1 [note]")
    rt.add_argument("run", help="run id, or 'last'")
    rt.add_argument("rating", type=int, choices=[-1, 0, 1])
    rt.add_argument("note", nargs="*")
    rt.set_defaults(func=cmd_rate)
    args = p.parse_args(argv)
    return args.func(args)


if __name__ == "__main__":
    sys.exit(main())
