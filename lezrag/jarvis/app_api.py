"""Endpoints for the Jarvis Android app (all behind Bearer JARVIS_API_TOKEN).

  GET  /api/app/overview                    host, containers, storage, services, alerts, pending approvals
  GET  /api/app/cpu                         host CPU over the last hour (for the sparkline)
  GET  /api/app/containers/{vmid}           details + snapshots
  GET  /api/app/containers/{vmid}/logs      recent journal warnings/errors
  POST /api/app/containers/{vmid}/{action}  start | shutdown | reboot | snapshot | rollback
  GET  /api/app/events                      timeline: alerts, recoveries, diagnoses, actions
  GET  /api/app/approvals/{id}              approval screen data (plan, target, diff)
  POST /api/app/approvals/{id}/approve|deny owner decision (the phone checks the fingerprint)
  GET  /api/app/storage                     disks (+SMART), storages, thin pool, container disks, backups
  GET  /api/app/forecast                    forecasts with their history and projection (?refresh=1 recomputes)
  GET  /api/app/timeline?hours=1|6|24|168   the time machine: frames of the whole server, events, initial alerts
  GET  /api/app/ntfy                        where the app subscribes for pushes
  GET  /api/app/network                     network overview (+ security events)
  GET  /api/app/network/{part}              devices | rates | traffic | conns | sites | dns | files | http | captures | blocked
  GET  /api/app/network/captures/{name}     analysis of one packet capture
  POST /api/app/network/capture             start a capture {seconds, ip, port}
  POST /api/app/network/devices/{mac}       name a device {name, trusted}
  POST /api/app/network/block|unblock       {ip} or {domain}, {reason}: blocking becomes an approval request
  POST /api/app/exec                        the owner's terminal: one root command on host or a container
                                            (local network only; the app unlocks it with the fingerprint)

Read data goes through tools.execute (so it is audited like everything else);
actions go through it too, so tiers and approvals stay enforced: a rollback
from the app becomes an approval request just like one from chat.
"""
from __future__ import annotations

import ipaddress
import time

from fastapi import APIRouter, HTTPException, Request
from pydantic import BaseModel

from . import approvals, db, tools
from .config import settings
from .registry import ToolRefused, px

router = APIRouter(prefix="/api/app")


def _run(name: str, args: dict | None = None):
    try:
        return tools.execute(name, args or {}, source="app")
    except ToolRefused as exc:
        raise HTTPException(403, str(exc))
    except ValueError as exc:
        raise HTTPException(400, str(exc))
    except Exception as exc:
        raise HTTPException(502, f"{type(exc).__name__}: {exc}")


def _safe(name: str, args: dict | None = None):
    try:
        return tools.execute(name, args or {}, source="app")
    except Exception as exc:
        return {"error": f"{type(exc).__name__}: {exc}"}


def _node() -> dict:
    st = px().node_status()
    mem, root = st["memory"], st["rootfs"]
    g = 1024 ** 3
    return {
        "name": px().node, "uptime_s": st.get("uptime", 0), "cpu_pct": round(st.get("cpu", 0) * 100, 1),
        "cores": st.get("cpuinfo", {}).get("cpus"), "loadavg": st.get("loadavg"),
        "ram_used_gib": round(mem["used"] / g, 1), "ram_total_gib": round(mem["total"] / g, 1),
        "disk_used_gib": round(root["used"] / g, 1), "disk_total_gib": round(root["total"] / g, 1),
        "pve_version": st.get("pveversion"),
    }


def _pending() -> list[dict]:
    now = time.time()
    with db.connect() as conn:
        rows = conn.execute("SELECT id, created, expires, tool, args FROM approvals "
                            "WHERE status = 'pending' AND expires > ? ORDER BY expires", (now,)).fetchall()
    return [{**dict(r), "now": now} for r in rows]


@router.get("/overview")
def overview():
    try:
        node = _node()
    except Exception as exc:
        node = {"error": f"{type(exc).__name__}: {exc}"}
    return {
        "time": time.time(),
        "node": node,
        "containers": _safe("list_containers"),
        "storage": _safe("storage_status"),
        "services": _safe("check_services"),
        "alerts": _safe("active_alerts"),
        "approvals": _pending(),
    }


@router.get("/cpu")
def cpu():
    try:
        rows = px().get(f"/nodes/{px().node}/rrddata", timeframe="hour", cf="AVERAGE")
    except Exception as exc:
        raise HTTPException(502, str(exc))
    return [{"t": r["time"], "cpu_pct": round(r.get("cpu", 0) * 100, 1)} for r in rows if "cpu" in r]


@router.get("/containers/{vmid}")
def container(vmid: int):
    d = _run("container_details", {"vmid": vmid})
    try:
        st = px().container_status(vmid)
        d["ram_pct"] = round(100 * st.get("mem", 0) / st["maxmem"], 1) if st.get("maxmem") else 0
        d["disk_pct"] = round(100 * st.get("disk", 0) / st["maxdisk"], 1) if st.get("maxdisk") else 0
        d["ram_used_gib"] = round(st.get("mem", 0) / 1024 ** 3, 1)
        d["ram_total_gib"] = round(st.get("maxmem", 0) / 1024 ** 3, 1)
    except Exception:
        pass
    d.pop("config", None)
    d["snapshots"] = _safe("list_snapshots", {"vmid": vmid})
    return d


@router.get("/containers/{vmid}/logs")
def container_logs(vmid: int, lines: int = 40):
    return {"text": _run("container_logs", {"vmid": vmid, "lines": max(5, min(lines, 200))})}


class ActionIn(BaseModel):
    name: str = ""       # snapshot name (snapshot) or snapshot to restore (rollback)


ACTIONS = {"start": "start_container", "shutdown": "shutdown_container", "reboot": "reboot_container",
           "snapshot": "snapshot_container", "rollback": "rollback_container"}


@router.post("/containers/{vmid}/{action}")
def container_action(vmid: int, action: str, body: ActionIn | None = None):
    tool = ACTIONS.get(action)
    if tool is None:
        raise HTTPException(404, f"unknown action {action}")
    args: dict = {"vmid": vmid}
    name = (body.name if body else "").strip()
    if action == "snapshot":
        args["name"] = name or "app_" + time.strftime("%Y%m%d_%H%M")
        args["note"] = "taken from the Jarvis app"
    elif action == "rollback":
        if not name:
            raise HTTPException(400, "snapshot name required")
        args["snapshot"] = name
    return {"result": _run(tool, args)}


@router.get("/events")
def events(limit: int = 50, before: float = 0):
    limit = max(1, min(limit, 200))
    with db.connect() as conn:
        rows = conn.execute(
            "SELECT id, ts, kind, key, message FROM events WHERE kind != 'diag_request' AND (? = 0 OR ts < ?) "
            "ORDER BY ts DESC LIMIT ?", (before, before, limit)).fetchall()
    return [dict(r) for r in rows]


def _decide(fn, rid: str):
    try:
        return fn(rid, None)
    except approvals.ApprovalError as exc:
        raise HTTPException(exc.status, str(exc))


@router.get("/approvals/{rid}")
def approval(rid: str):
    try:
        return approvals.details(rid)
    except approvals.ApprovalError as exc:
        raise HTTPException(exc.status, str(exc))


@router.post("/approvals/{rid}/approve")
def approve(rid: str):
    return _decide(approvals.approve, rid)


@router.post("/approvals/{rid}/deny")
def deny(rid: str):
    return _decide(approvals.deny, rid)


@router.get("/ntfy")
def ntfy():
    from urllib.parse import urlsplit

    s = settings()
    pub = urlsplit(s.api_public_url)
    # behind tailscale serve ntfy is on :8443 (HTTPS); on plain HTTP it is port 80 of the same host
    url = f"https://{pub.hostname}:8443" if pub.scheme == "https" else f"http://{pub.hostname}"
    return {"url": url, "topic": s.ntfy_topic, "token": s.ntfy_read_token}


class ExecIn(BaseModel):
    target: str
    command: str
    timeout: int = 60


def owner_exec(body: ExecIn, request: Request, source: str) -> dict:
    """The owner typed this command (app or web terminal): run it as is, local network only, audited."""
    from .tools_host import run_shell

    client = request.client.host if request.client else ""
    try:
        if not ipaddress.ip_address(client).is_private:
            raise HTTPException(403, "the terminal works only from the local network")
    except ValueError:
        raise HTTPException(403, "unknown client address")
    args = {"target": body.target, "command": body.command}
    try:
        out = run_shell(body.target, body.command, max(1, min(body.timeout, 600)))
    except ValueError as exc:
        raise HTTPException(400, str(exc))
    except Exception as exc:
        db.audit(source, "shell", "owner", args, False, f"{type(exc).__name__}: {exc}")
        raise HTTPException(502, f"{type(exc).__name__}: {exc}")
    db.audit(source, "shell", "owner", args, out["exit_code"] == 0, f"exit {out['exit_code']}: {out['output'][-300:]}")
    return out


@router.post("/exec")
def exec_command(body: ExecIn, request: Request):
    return owner_exec(body, request, "app-terminal")


# --- network ----------------------------------------------------------------------------------------

class NetIn(BaseModel):
    ip: str = ""
    domain: str = ""
    reason: str = ""
    seconds: int = 60
    port: int | None = None
    name: str = ""
    trusted: bool = True


@router.get("/network")
def network(minutes: int = 60):
    o = _run("network_overview", {"minutes": minutes})
    o["security"] = _safe("security_events")
    return o


_PARTS = {"devices": ("network_devices", False), "traffic": ("network_traffic", True), "conns": ("network_connections", True),
          "sites": ("network_sites", True), "files": ("file_transfers", True), "http": ("web_requests", True),
          "captures": ("list_captures", False), "blocked": ("blocked_addresses", False), "wan": ("internet_quality", True)}


@router.get("/network/rates")
def network_rates(minutes: int = 60):
    from .tools_net import net, labels, _kv
    import json as _json
    rows = net("rates", max(1, min(minutes, 1440))) or []
    cts = {f"ct{c['vmid']}": c["name"] for c in _json.loads(_kv("net.ctips") or "[]")}
    for r in rows:
        r["name"] = cts.get(r["iface"], r["iface"])
    return rows


@router.get("/network/dns")
def network_dns(minutes: int = 60, client: str = "", domain: str = ""):
    return _run("dns_lookups", {"minutes": minutes, "client": client, "domain": domain})


@router.get("/network/captures/{name}")
def network_capture(name: str):
    return _run("capture_report", {"name": name})


@router.get("/network/{part}")
def network_part(part: str, minutes: int = 60, ip: str = ""):
    if part not in _PARTS:
        raise HTTPException(404, "unknown part")
    tool, timed = _PARTS[part]
    args = {"minutes": minutes, "ip": ip} if timed else {}
    if part == "files" and minutes == 60:
        args["minutes"] = 1440
    return _run(tool, args)


@router.post("/network/capture")
def network_start_capture(body: NetIn):
    return _run("start_capture", {"seconds": body.seconds, "ip": body.ip, "port": body.port})


@router.post("/network/devices/{mac}")
def network_name_device(mac: str, body: NetIn):
    return _run("name_device", {"mac": mac, "name": body.name, "trusted": body.trusted})


@router.post("/network/{what}")
def network_block(what: str, body: NetIn):
    if what not in ("block", "unblock"):
        raise HTTPException(404, "unknown action")
    if body.domain:
        return _run(f"{what}_domain", {"domain": body.domain, "reason": body.reason} if what == "block" else {"domain": body.domain})
    if body.ip:
        return _run(f"{what}_ip", {"ip": body.ip, "reason": body.reason} if what == "block" else {"ip": body.ip})
    raise HTTPException(400, "give an ip or a domain")


# --- hardware: power, temperatures, cooling profile -------------------------------------------------------------

class ProfileIn(BaseModel):
    profile: str


@router.get("/hardware")
def hardware(minutes: int = 60):
    from .tools_hw import history
    o = _run("hardware_status")
    o["history"] = history(max(1, min(minutes, 10080)))
    return o


@router.post("/hardware/profile")
def hardware_profile(body: ProfileIn):
    return _run("set_cooling_profile", {"profile": body.profile})


class FeedbackIn(BaseModel):
    run: str
    rating: int          # 1 good, -1 bad, 0 clears
    note: str = ""


# --- storage, forecasts, the time machine ------------------------------------------------------------------------

@router.get("/storage")
def storage():
    return _run("storage_overview")


@router.get("/forecast")
def forecast_all(refresh: bool = False):
    from . import forecast
    try:
        return forecast.compute() if refresh else forecast.cached()
    except Exception as exc:
        raise HTTPException(502, f"{type(exc).__name__}: {exc}")


@router.get("/timeline")
def timeline_frames(request: Request, hours: int = 24):
    """Gzipped when the client accepts it: a day is 1,440 frames (about 380 KB of JSON, 40 KB gzipped)."""
    import gzip
    import json
    from fastapi.responses import Response
    from . import timeline
    try:
        body = json.dumps(timeline.build(hours), separators=(",", ":")).encode()
    except Exception as exc:
        raise HTTPException(502, f"{type(exc).__name__}: {exc}")
    if "gzip" in request.headers.get("accept-encoding", ""):
        return Response(gzip.compress(body, 5), media_type="application/json",
                        headers={"Content-Encoding": "gzip", "Vary": "Accept-Encoding"})
    return Response(body, media_type="application/json")


@router.post("/feedback")
def feedback(body: FeedbackIn):
    """The owner's 👍/👎 on one of Lezrag's answers: it labels that run as training data (trajectories.py)."""
    from . import trajectories
    if body.rating not in (-1, 0, 1):
        raise HTTPException(400, "rating must be -1, 0 or 1")
    if not trajectories.rate(body.run[:40], body.rating, body.note):
        raise HTTPException(404, "unknown run")
    return {"ok": True, "run": body.run, "rating": body.rating}
