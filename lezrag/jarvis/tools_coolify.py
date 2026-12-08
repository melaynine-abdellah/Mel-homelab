"""Coolify tools (container 100) through the Coolify v4 API with a Bearer token."""
from __future__ import annotations

import re

import requests

from .config import settings
from .registry import Tier, obj, tool

UUID = {"type": "string", "description": "Coolify resource uuid (from coolify_resources)"}
_UUID_RE = re.compile(r"^[a-z0-9]{8,40}$")


class CoolifyError(RuntimeError):
    pass


def _req(method: str, path: str, body: dict | None = None, **params) -> object:
    s = settings()
    if not s.coolify_token:
        raise CoolifyError("COOLIFY_TOKEN is not set: create one in Coolify > Keys & Tokens > API tokens")
    url = f"{s.coolify_url}/api/v1{path}"
    headers = {"Authorization": f"Bearer {s.coolify_token}", "Accept": "application/json"}
    try:
        r = requests.request(method, url, headers=headers, params=params, json=body, timeout=30)
        if r.status_code == 405 and method == "GET":  # some actions are POST-only on newer versions
            r = requests.post(url, headers=headers, params=params, timeout=20)
    except requests.RequestException as exc:
        raise CoolifyError(f"cannot reach Coolify: {exc}") from exc
    if r.status_code in (401, 403):
        raise CoolifyError(f"Coolify rejected the token ({r.status_code}); check its permissions")
    if not r.ok:
        raise CoolifyError(f"{method} {path} -> HTTP {r.status_code}: {r.text[:300]}")
    return r.json() if r.content else {}


def _uuid(uuid: str) -> str:
    if not _UUID_RE.match(uuid or ""):
        raise ValueError("invalid Coolify uuid")
    return uuid


@tool("coolify_resources", "Coolify applications, services and databases with their status and URLs.",
      domain="coolify")
def coolify_resources() -> dict:
    def short(items, kind):
        return [{"kind": kind, "uuid": i.get("uuid"), "name": i.get("name"), "status": i.get("status"),
                 "fqdn": i.get("fqdn")} for i in items or []]
    return {
        "applications": short(_req("GET", "/applications"), "application"),
        "services": short(_req("GET", "/services"), "service"),
        "databases": short(_req("GET", "/databases"), "database"),
    }


@tool("coolify_deployments", "Deployments currently running or queued in Coolify.", domain="coolify")
def coolify_deployments() -> list[dict]:
    return [{"application": d.get("application_name"), "status": d.get("status"),
             "commit": (d.get("commit") or "")[:10], "created": d.get("created_at")}
            for d in _req("GET", "/deployments") or []]


@tool("coolify_app_logs", "Last log lines of one Coolify application.",
      obj({"uuid": UUID, "lines": {"type": "integer", "description": "1-300, default 100"}}, ["uuid"]),
      domain="coolify")
def coolify_app_logs(uuid: str, lines: int = 100) -> dict:
    data = _req("GET", f"/applications/{_uuid(uuid)}/logs", lines=max(1, min(int(lines), 300)))
    logs = data.get("logs", data) if isinstance(data, dict) else data
    return {"uuid": uuid, "logs": logs if isinstance(logs, str) else str(logs)}


@tool("coolify_restart_app", "Restart a Coolify application (same build).", obj({"uuid": UUID}, ["uuid"]),
      tier=Tier.REVERSIBLE, domain="coolify")
def coolify_restart_app(uuid: str) -> dict:
    return {"uuid": uuid, "result": _req("GET", f"/applications/{_uuid(uuid)}/restart")}


@tool("coolify_stop_app", "Stop a Coolify application.", obj({"uuid": UUID}, ["uuid"]),
      tier=Tier.REVERSIBLE, domain="coolify")
def coolify_stop_app(uuid: str) -> dict:
    return {"uuid": uuid, "result": _req("GET", f"/applications/{_uuid(uuid)}/stop")}


@tool("coolify_start_app", "Start (deploy) a stopped Coolify application.", obj({"uuid": UUID}, ["uuid"]),
      tier=Tier.REVERSIBLE, domain="coolify")
def coolify_start_app(uuid: str) -> dict:
    return {"uuid": uuid, "result": _req("GET", f"/applications/{_uuid(uuid)}/start")}


@tool("coolify_redeploy", "Rebuild and redeploy a Coolify resource from its source.", obj({"uuid": UUID}, ["uuid"]),
      tier=Tier.REVERSIBLE, domain="coolify")
def coolify_redeploy(uuid: str) -> dict:
    return {"uuid": uuid, "result": _req("GET", "/deploy", uuid=_uuid(uuid))}
