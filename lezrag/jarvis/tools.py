"""The tool registry: every action Jarvis can take, each with a permission tier.

The agent never runs shell commands; it can only call functions registered
here. `execute` enforces the tiers:
  read         runs freely
  reversible   runs and is audited + announced on ntfy
  destructive  never runs directly: it becomes an approval request with
               Approve / Deny buttons on the phone; on approval a snapshot
               is taken first, then the tool runs (see approvals.py)
"""
from __future__ import annotations

import json
from typing import Any

from . import db
from .config import settings
from .registry import REGISTRY, Tier, Tool, ToolRefused  # noqa: F401  (re-exported)

# importing the domain modules registers their tools
from . import tools_proxmox, tools_coolify, tools_host, tools_memory, tools_phone, tools_net, tools_hw  # noqa: E402,F401
from . import tools_storage, forecast, timeline, tools_sites, tools_files, tools_web  # noqa: E402,F401
from .i18n import t


def allowed_tier() -> Tier:
    return Tier.parse(settings().max_tier)


def specs(max_tier: Tier | None = None, domain: str | None = None) -> list[dict]:
    max_tier = allowed_tier() if max_tier is None else max_tier
    return [t.spec() for t in REGISTRY.values()
            if t.tier <= max_tier and (domain is None or t.domain == domain)]


def _summary(result: Any) -> str:
    return json.dumps(result, ensure_ascii=False, default=str)[:2000]


def execute(name: str, args: dict, source: str = "agent", approved: bool = False, quiet: bool = False) -> Any:
    """Run a tool by name, enforcing its tier, and audit the call. quiet: the phone notice comes without sound."""
    tl = REGISTRY.get(name)
    if tl is None:
        raise ToolRefused(f"unknown tool: {name}")
    if tl.tier > allowed_tier():
        db.audit(source, name, tl.tier.label, args, False, "refused: tier above JARVIS_MAX_TIER")
        raise ToolRefused(f"{name} needs tier '{tl.tier.label}', allowed is '{allowed_tier().label}'")

    if tl.tier == Tier.DESTRUCTIVE and not approved:
        from . import approvals
        req = approvals.request(tl, args, source)
        db.audit(source, name, tl.tier.label, args, True, f"approval requested: {req['pending_approval']}")
        return req

    try:
        result = tl.func(**args)
    except Exception as exc:
        db.audit(source, name, tl.tier.label, args, False, f"{type(exc).__name__}: {exc}")
        raise
    db.audit(source, name, tl.tier.label, args, True, _summary(result))

    if tl.tier >= Tier.REVERSIBLE:
        from . import notify
        shown = " ".join(f"{k}={v}" for k, v in args.items())
        notify.send(t("🛠 Lezrag ran", "🛠 لزرگ نفّذ"), f"{name} {shown}\n{_summary(result)[:400]}", "low" if quiet else "default",
                    ["hammer_and_wrench"])
    return result
