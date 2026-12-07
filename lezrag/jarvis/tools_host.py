"""Log/diagnostic tools that need the host, through a restricted SSH helper.

Jarvis's SSH key on the host is locked to /usr/local/sbin/jarvis-host-helper
(authorized_keys `restrict,command=`), which accepts only the fixed, read-only
sub-commands below. There is no shell.
"""
from __future__ import annotations

import os
import subprocess
import time

from .config import settings
from .registry import VMID, Tier, obj, tool

LINES = {"type": "integer", "description": "1-500, default 100"}


def _helper_ssh() -> list[str]:
    """ssh to the host with the helper key, reusing one open connection: a call then costs a new channel
    instead of a full handshake and login session (about 0.01 s of CPU instead of 0.13 s, on both sides).
    The socket sits next to the key. A master closes 15 minutes after its last use. Only the helper key
    multiplexes: the exec key must never reach the helper's connection, or the other way round."""
    s = settings()
    sock = os.path.join(os.path.dirname(s.host_ssh_key), "cm-helper-%C")
    return ["ssh", "-i", s.host_ssh_key, "-o", "BatchMode=yes", "-o", "ConnectTimeout=8",
            "-o", "StrictHostKeyChecking=yes", "-o", "ControlMaster=auto", "-o", f"ControlPath={sock}",
            "-o", "ControlPersist=15m", "-o", "ServerAliveInterval=30", "-o", "ServerAliveCountMax=3"]


def keep_helper_master() -> None:
    """Run by the API in a thread: keep a helper connection open. The monitor is a new process every minute,
    and a master it opened itself would die with it, so it reuses this one."""
    s = settings()
    while True:
        try:
            ssh = _helper_ssh()
            if subprocess.run(ssh + ["-O", "check", s.host_ssh], capture_output=True, timeout=10).returncode != 0:
                subprocess.run(ssh + ["-f", "-N", s.host_ssh], stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL,
                               stderr=subprocess.DEVNULL, timeout=30)
        except Exception as exc:  # the next round tries again; helper() works without a master anyway
            print(f"helper ssh master: {exc}")
        time.sleep(300)


def helper(*args: object, timeout: int = 40, limit: int = 12000) -> str:
    s = settings()
    cmd = _helper_ssh() + [s.host_ssh, " ".join(str(a) for a in args)]
    r = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
    if r.returncode != 0:
        raise RuntimeError(f"host helper failed ({r.returncode}): {(r.stderr or r.stdout).strip()[:300]}")
    out = r.stdout.strip()
    return out[-limit:] if len(out) > limit else out


def _lines(n) -> int:
    return max(1, min(int(n), 500))


@tool("container_logs", "System journal of a container: warnings and errors, or one systemd unit's log.",
      obj({"vmid": VMID, "unit": {"type": "string", "description": "systemd unit, e.g. minio (optional)"},
           "lines": LINES}, ["vmid"]), domain="host")
def container_logs(vmid: int, unit: str = "", lines: int = 100) -> str:
    return helper("ct-journal", int(vmid), _lines(lines), unit or "")


@tool("container_failed_units", "systemd units that are in failed state inside a container.",
      obj({"vmid": VMID}, ["vmid"]), domain="host")
def container_failed_units(vmid: int) -> str:
    return helper("ct-failed", int(vmid)) or "no failed units"


@tool("docker_containers", "Docker containers inside an LXC (e.g. Coolify's apps in container 100).",
      obj({"vmid": VMID}, ["vmid"]), domain="host")
def docker_containers(vmid: int) -> str:
    return helper("ct-docker", int(vmid))


@tool("host_logs", "Host warnings/errors from the journal of this boot (0) or the previous one (-1), "
      "useful to find why the server crashed.",
      obj({"boot": {"type": "integer", "description": "0 = current boot, -1 = previous, ... down to -5"},
           "lines": LINES}), domain="host")
def host_logs(boot: int = 0, lines: int = 100) -> str:
    return helper("host-journal", max(-5, min(int(boot), 0)), _lines(lines))


@tool("boot_history", "Recent reboots and shutdowns of the host, marking crashes (no clean shutdown).",
      domain="host")
def boot_history() -> str:
    return helper("boot-history")


@tool("host_health", "Host hardware health: disk SMART status, temperatures, memory, root disk.", domain="host")
def host_health() -> str:
    return helper("host-health")


# --- shell commands (root), through the separate exec key -------------------------
# The owner's terminal calls run_shell() directly; Jarvis only reaches it through the
# run_command tool, which is DESTRUCTIVE: it runs only after the owner approves it.

EXEC_KEY = os.environ.get("JARVIS_HOST_EXEC_KEY", "/var/lib/jarvis/.ssh/id_exec")


def run_shell(target: str, command: str, timeout: int = 60) -> dict:
    """Run one command as root on the host ("host") or in a container (vmid)."""
    target = str(target).strip().lower()
    if target != "host" and not target.isdigit():
        raise ValueError("target must be 'host' or a container id")
    command = (command or "").strip()
    if not command:
        raise ValueError("empty command")
    timeout = max(1, min(int(timeout), 600))
    s = settings()
    ssh = ["ssh", "-i", EXEC_KEY, "-o", "BatchMode=yes", "-o", "ConnectTimeout=8",
           "-o", "StrictHostKeyChecking=yes", s.host_ssh, f"exec {target} {timeout}"]
    t0 = time.time()
    try:
        r = subprocess.run(ssh, input=command, capture_output=True, text=True, timeout=timeout + 15)
        code, out = r.returncode, (r.stdout + r.stderr)
    except subprocess.TimeoutExpired:
        code, out = 124, ""
    if code == 124:
        out += f"\n[timed out after {timeout} s]"
    if len(out) > 20000:
        out = "…\n" + out[-20000:]
    return {"target": target, "command": command, "exit_code": code, "output": out.rstrip(),
            "seconds": round(time.time() - t0, 1)}


@tool("run_command",
      "Run a shell command as root on the Proxmox host (target 'host') or inside a container "
      "(target = its vmid). Use it to fix problems after diagnosing them. Needs the owner's approval: "
      "the owner sees the exact command first. One focused command per call; explain in 'reason' what it "
      "does and why. Prefer read-only checks with the other tools before changing anything.",
      obj({"target": {"type": "string", "description": "'host' or a container id like '200'"},
           "command": {"type": "string", "description": "the exact shell command"},
           "reason": {"type": "string", "description": "short explanation in Arabic for the owner"},
           "timeout": {"type": "integer", "description": "seconds, 1-600, default 60"}},
          ["target", "command", "reason"]),
      tier=Tier.DESTRUCTIVE, domain="host")
def run_command(target: str, command: str, reason: str = "", timeout: int = 60) -> dict:
    return run_shell(target, command, timeout)
