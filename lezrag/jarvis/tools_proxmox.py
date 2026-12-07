"""Proxmox tools: read (monitor token), reversible and destructive (operator token)."""
from __future__ import annotations

import re
import time

from .config import settings
from .proxmox import gib, human_uptime, pct
from .registry import VMID, Tier, obj, opx, px, tool

SELF_VMID = 202  # Jarvis's own container: never stopped or rolled back by Jarvis
AUTO_PREFIX = "jarvis_auto_"
_SNAP_RE = re.compile(r"^[A-Za-z][A-Za-z0-9_-]{1,39}$")


def _vmid(vmid) -> int:
    vmid = int(vmid)
    if vmid not in {int(c["vmid"]) for c in px().containers()}:
        raise ValueError(f"no container with id {vmid}")
    return vmid


def _not_self(vmid: int) -> None:
    if vmid == SELF_VMID:
        raise ValueError("refusing to act on Jarvis's own container (202)")


def _snapname(name: str) -> str:
    if not _SNAP_RE.match(name or ""):
        raise ValueError("snapshot name must start with a letter: letters, digits, _ or -, max 40")
    return name


def auto_snapshot(vmid: int, reason: str) -> str:
    """Take a jarvis_auto_* snapshot and prune old ones beyond JARVIS_AUTO_SNAPSHOT_KEEP."""
    name = AUTO_PREFIX + time.strftime("%Y%m%d_%H%M%S")
    opx().snapshot_create(vmid, name, f"Jarvis automatic snapshot before: {reason}")
    autos = sorted((s for s in px().snapshots(vmid) if s["name"].startswith(AUTO_PREFIX)),
                   key=lambda s: s.get("snaptime", 0))
    for old in autos[:-settings().auto_snapshot_keep or None]:
        opx().snapshot_delete(vmid, old["name"])
    return name


# --- read -----------------------------------------------------------------------

@tool("server_status", "Proxmox host health: CPU, RAM, root disk, load average, uptime, versions.", domain="proxmox")
def server_status() -> dict:
    st = px().node_status()
    mem, root = st["memory"], st["rootfs"]
    return {
        "node": px().node,
        "uptime": human_uptime(st.get("uptime", 0)),
        "cpu_pct": round(st.get("cpu", 0) * 100, 1),
        "cores": st.get("cpuinfo", {}).get("cpus"),
        "loadavg": st.get("loadavg"),
        "ram": f"{gib(mem['used'])} / {gib(mem['total'])} ({pct(mem['used'], mem['total'])}%)",
        "root_disk": f"{gib(root['used'])} / {gib(root['total'])} ({pct(root['used'], root['total'])}%)",
        "pve_version": st.get("pveversion"),
        "kernel": st.get("kversion"),
    }


def _ip(c: dict, cfg: dict) -> str | None:
    """Static address from the config, else (DHCP) the live one from the running container."""
    m = re.search(r"ip=([\d.]+)", cfg.get("net0", ""))
    if m:
        return m.group(1)
    if c.get("status") != "running":
        return None
    try:
        for i in px().container_interfaces(c["vmid"]):
            if i.get("name") != "lo" and i.get("inet"):
                return i["inet"].split("/")[0]
    except Exception:
        pass
    return None


@tool("list_containers", "All LXC containers and VMs with status, autostart flag, RAM/disk use and uptime.",
      domain="proxmox")
def list_containers() -> list[dict]:
    out = []
    for c in px().containers():
        cfg = px().container_config(c["vmid"])
        out.append({
            "vmid": int(c["vmid"]), "name": c.get("name"), "type": "lxc", "status": c.get("status"),
            "onboot": bool(int(cfg.get("onboot", 0))), "cores": cfg.get("cores"),
            "ip": _ip(c, cfg),
            "ram_pct": pct(c.get("mem", 0), c.get("maxmem", 0)),
            "disk_pct": pct(c.get("disk", 0), c.get("maxdisk", 0)),
            "uptime": human_uptime(c.get("uptime", 0)),
            # what the server is for, as set in Proxmox (Notes and Tags): the app shows it, the agent reads it
            "description": (cfg.get("description") or "").strip(),
            "tags": [t for t in str(c.get("tags") or cfg.get("tags") or "").replace(",", ";").split(";") if t],
        })
    for v in px().vms():
        out.append({"vmid": int(v["vmid"]), "name": v.get("name"), "type": "qemu", "status": v.get("status"),
                    "uptime": human_uptime(v.get("uptime", 0))})
    return out


@tool("container_details", "Detailed status, resources, network addresses and config of one LXC container.",
      obj({"vmid": VMID}, ["vmid"]), domain="proxmox")
def container_details(vmid: int) -> dict:
    vmid = _vmid(vmid)
    st = px().container_status(vmid)
    cfg = px().container_config(vmid)
    cfg.pop("digest", None)
    addrs = []
    if st.get("status") == "running":
        addrs = [{"name": i.get("name"), "inet": i.get("inet")}
                 for i in px().container_interfaces(vmid) if i.get("name") != "lo"]
    return {
        "vmid": vmid, "name": st.get("name"), "status": st.get("status"),
        "uptime": human_uptime(st.get("uptime", 0)), "cpu_pct": round(st.get("cpu", 0) * 100, 1),
        "ram": f"{gib(st.get('mem', 0))} / {gib(st.get('maxmem', 0))}",
        "disk": f"{gib(st.get('disk', 0))} / {gib(st.get('maxdisk', 0))}",
        "interfaces": addrs, "config": cfg,
    }


@tool("storage_status", "Usage of every Proxmox storage pool (local, local-lvm, backups...).", domain="proxmox")
def storage_status() -> list[dict]:
    return [{
        "storage": s["storage"], "type": s.get("type"), "active": bool(s.get("active")), "content": s.get("content"),
        "used": gib(s.get("used", 0)), "total": gib(s.get("total", 0)),
        "used_pct": pct(s.get("used", 0), s.get("total", 0)),
    } for s in px().storage()]


@tool("recent_tasks", "Recent Proxmox tasks (start/stop, backups, snapshots...) with their result.",
      obj({"errors_only": {"type": "boolean", "description": "Only failed tasks. Default false."},
           "limit": {"type": "integer", "description": "How many, 1-50. Default 15."}}), domain="proxmox")
def recent_tasks(errors_only: bool = False, limit: int = 15) -> list[dict]:
    limit = max(1, min(int(limit), 50))
    return [{
        "started": time.strftime("%Y-%m-%d %H:%M", time.localtime(t.get("starttime", 0))),
        "type": t.get("type"), "id": t.get("id"), "user": t.get("user"), "status": t.get("status", "running"),
    } for t in px().tasks(limit=limit, errors=errors_only)]


@tool("list_snapshots", "Snapshots of one container, oldest first.", obj({"vmid": VMID}, ["vmid"]), domain="proxmox")
def list_snapshots(vmid: int) -> list[dict]:
    vmid = _vmid(vmid)
    snaps = sorted(px().snapshots(vmid), key=lambda s: s.get("snaptime", 0))
    return [{"name": s["name"], "description": s.get("description", "").strip(),
             "time": time.strftime("%Y-%m-%d %H:%M", time.localtime(s.get("snaptime", 0)))} for s in snaps]


# --- reversible -----------------------------------------------------------------

@tool("start_container", "Start a stopped container.", obj({"vmid": VMID}, ["vmid"]),
      tier=Tier.REVERSIBLE, domain="proxmox")
def start_container(vmid: int) -> dict:
    vmid = _vmid(vmid)
    opx().container_power(vmid, "start")
    return {"vmid": vmid, "status": px().container_status(vmid).get("status")}


@tool("shutdown_container", "Gracefully shut down a container (forced stop only after the timeout).",
      obj({"vmid": VMID, "timeout": {"type": "integer", "description": "Seconds before forcing, default 60"}},
          ["vmid"]), tier=Tier.REVERSIBLE, domain="proxmox")
def shutdown_container(vmid: int, timeout: int = 60) -> dict:
    vmid = _vmid(vmid)
    _not_self(vmid)
    snap = auto_snapshot(vmid, "shutdown") if vmid in settings().snapshot_before_stop else None
    opx().container_power(vmid, "shutdown", timeout=max(10, min(int(timeout), 300)), forceStop=1)
    return {"vmid": vmid, "status": px().container_status(vmid).get("status"), "snapshot": snap}


@tool("reboot_container", "Reboot a container (clean shutdown then start).", obj({"vmid": VMID}, ["vmid"]),
      tier=Tier.REVERSIBLE, domain="proxmox")
def reboot_container(vmid: int) -> dict:
    vmid = _vmid(vmid)
    _not_self(vmid)
    snap = auto_snapshot(vmid, "reboot") if vmid in settings().snapshot_before_stop else None
    opx().container_power(vmid, "reboot", timeout=60)
    return {"vmid": vmid, "status": px().container_status(vmid).get("status"), "snapshot": snap}


@tool("snapshot_container", "Take a named snapshot of a container.",
      obj({"vmid": VMID, "name": {"type": "string", "description": "Starts with a letter; letters, digits, _ -"},
           "note": {"type": "string"}}, ["vmid", "name"]), tier=Tier.REVERSIBLE, domain="proxmox")
def snapshot_container(vmid: int, name: str, note: str = "") -> dict:
    vmid = _vmid(vmid)
    opx().snapshot_create(vmid, _snapname(name), note or "taken by Jarvis")
    return {"vmid": vmid, "snapshot": name}


# --- destructive (approval + automatic snapshot first) ----------------------------

@tool("force_stop_container", "Hard-stop a container immediately (like pulling the plug). Needs approval.",
      obj({"vmid": VMID}, ["vmid"]), tier=Tier.DESTRUCTIVE, domain="proxmox",
      snapshot_vmid=lambda a: int(a["vmid"]))
def force_stop_container(vmid: int) -> dict:
    vmid = _vmid(vmid)
    _not_self(vmid)
    opx().container_power(vmid, "stop")
    return {"vmid": vmid, "status": px().container_status(vmid).get("status")}


@tool("rollback_container", "Roll a container back to a snapshot, discarding later changes. Needs approval.",
      obj({"vmid": VMID, "snapshot": {"type": "string"}}, ["vmid", "snapshot"]),
      tier=Tier.DESTRUCTIVE, domain="proxmox", snapshot_vmid=lambda a: int(a["vmid"]))
def rollback_container(vmid: int, snapshot: str) -> dict:
    vmid = _vmid(vmid)
    _not_self(vmid)
    if snapshot not in {s["name"] for s in px().snapshots(vmid)}:
        raise ValueError(f"container {vmid} has no snapshot '{snapshot}'")
    opx().snapshot_rollback(vmid, snapshot)
    return {"vmid": vmid, "rolled_back_to": snapshot, "status": px().container_status(vmid).get("status")}


@tool("delete_snapshot", "Delete one snapshot of a container. Needs approval.",
      obj({"vmid": VMID, "snapshot": {"type": "string"}}, ["vmid", "snapshot"]),
      tier=Tier.DESTRUCTIVE, domain="proxmox")
def delete_snapshot(vmid: int, snapshot: str) -> dict:
    vmid = _vmid(vmid)
    if snapshot not in {s["name"] for s in px().snapshots(vmid)}:
        raise ValueError(f"container {vmid} has no snapshot '{snapshot}'")
    opx().snapshot_delete(vmid, snapshot)
    return {"vmid": vmid, "deleted": snapshot}
