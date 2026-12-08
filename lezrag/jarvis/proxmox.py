"""Proxmox VE API client, authenticated with an API token.

Two tokens are used: `monitor` (PVEAuditor, read-only) for everything that
reads, and `operator` (role JarvisOperator: power, snapshots) for actions.
"""
from __future__ import annotations

import socket
import time
from typing import Any

import requests

from .config import Settings, settings


class ProxmoxError(RuntimeError):
    pass


class Proxmox:
    def __init__(self, s: Settings | None = None, operator: bool = False):
        self.s = s or settings()
        token_id = self.s.pve_operator_token_id if operator else self.s.pve_token_id
        secret = self.s.pve_operator_token_secret if operator else self.s.pve_token_secret
        if not (token_id and secret):
            which = "PVE_OPERATOR_TOKEN_ID / PVE_OPERATOR_TOKEN_SECRET" if operator else "PVE_TOKEN_ID / PVE_TOKEN_SECRET"
            raise ProxmoxError(f"{which} are not set")
        self.node = self.s.pve_node
        self.http = requests.Session()
        self.http.headers["Authorization"] = f"PVEAPIToken={token_id}={secret}"
        self.http.verify = self.s.pve_verify

    def _call(self, method: str, path: str, params: dict | None = None, data: dict | None = None) -> Any:
        url = f"{self.s.pve_url}/api2/json{path}"
        try:
            r = self.http.request(method, url, params=params, data=data, timeout=15)
        except requests.RequestException as exc:
            raise ProxmoxError(f"cannot reach Proxmox API: {exc}") from exc
        if r.status_code == 401:
            raise ProxmoxError("Proxmox API rejected the token (401)")
        if r.status_code == 403:
            raise ProxmoxError(f"token lacks permission for {method} {path} (403)")
        if not r.ok:
            raise ProxmoxError(f"{method} {path} -> HTTP {r.status_code}: {r.text[:300]}")
        return r.json().get("data")

    def get(self, path: str, **params: Any) -> Any:
        return self._call("GET", path, params=params)

    def post(self, path: str, **data: Any) -> Any:
        return self._call("POST", path, data=data)

    def delete(self, path: str, **params: Any) -> Any:
        return self._call("DELETE", path, params=params)

    def wait_task(self, upid: str, timeout: float = 180) -> dict:
        """Block until a task (UPID) finishes; raise if it failed."""
        deadline = time.time() + timeout
        while time.time() < deadline:
            st = self.get(f"/nodes/{self.node}/tasks/{upid}/status")
            if st.get("status") == "stopped":
                if st.get("exitstatus") != "OK":
                    raise ProxmoxError(f"task failed: {st.get('exitstatus')}")
                return st
            time.sleep(1.5)
        raise ProxmoxError(f"task still running after {timeout:.0f}s: {upid}")

    # --- node -------------------------------------------------------------
    def node_status(self) -> dict:
        """Node status, with `cpu` replaced by the last minute's average.

        Proxmox's own `cpu` covers only the time since that API worker last answered (as little as 2.5 s), so a
        short burst (Coolify's scheduler every minute) can read as 40-100% while the machine is mostly idle.
        """
        st = self.get(f"/nodes/{self.node}/status")
        try:
            rows = [r for r in self.get(f"/nodes/{self.node}/rrddata", timeframe="hour", cf="AVERAGE")
                    if r.get("cpu") is not None]
            if rows:
                st["cpu_instant"] = st.get("cpu", 0)
                st["cpu"] = rows[-1]["cpu"]
        except Exception:
            pass
        return st

    def storage(self) -> list[dict]:
        return self.get(f"/nodes/{self.node}/storage")

    def storage_content(self, storage: str, content: str = "backup") -> list[dict]:
        if content == "backup":
            # Proxmox shows a backup file only to whoever may back that guest up (VM.Backup), a write privilege
            # Lezrag's token doesn't have: the host helper lists them read-only instead (cached a minute)
            vols = _backup_volumes()
            if vols is not None:
                return [v for v in vols if v.get("storage") == storage]
        return self.get(f"/nodes/{self.node}/storage/{storage}/content", content=content)


    def tasks(self, limit: int = 20, errors: bool = False, since: float | None = None) -> list[dict]:
        params: dict[str, Any] = {"limit": limit}
        if errors:
            params["errors"] = 1
        if since:
            params["since"] = int(since)
        return self.get(f"/nodes/{self.node}/tasks", **params)

    # --- guests -----------------------------------------------------------
    def containers(self) -> list[dict]:
        return sorted(self.get(f"/nodes/{self.node}/lxc"), key=lambda c: int(c["vmid"]))

    def vms(self) -> list[dict]:
        return self.get(f"/nodes/{self.node}/qemu")

    def container_status(self, vmid: int) -> dict:
        return self.get(f"/nodes/{self.node}/lxc/{int(vmid)}/status/current")

    def container_config(self, vmid: int) -> dict:
        return self.get(f"/nodes/{self.node}/lxc/{int(vmid)}/config")

    def container_interfaces(self, vmid: int) -> list[dict]:
        return self.get(f"/nodes/{self.node}/lxc/{int(vmid)}/interfaces") or []

    def snapshots(self, vmid: int) -> list[dict]:
        return [s for s in self.get(f"/nodes/{self.node}/lxc/{int(vmid)}/snapshot") if s.get("name") != "current"]

    # --- actions (operator token) -------------------------------------------
    def container_power(self, vmid: int, action: str, **data: Any) -> dict:
        assert action in {"start", "shutdown", "stop", "reboot"}
        upid = self.post(f"/nodes/{self.node}/lxc/{int(vmid)}/status/{action}", **data)
        return self.wait_task(upid, timeout=240)

    def snapshot_create(self, vmid: int, name: str, description: str = "") -> dict:
        upid = self.post(f"/nodes/{self.node}/lxc/{int(vmid)}/snapshot", snapname=name, description=description)
        return self.wait_task(upid)

    def snapshot_rollback(self, vmid: int, name: str) -> dict:
        upid = self.post(f"/nodes/{self.node}/lxc/{int(vmid)}/snapshot/{name}/rollback")
        return self.wait_task(upid, timeout=300)

    def snapshot_delete(self, vmid: int, name: str) -> dict:
        upid = self.delete(f"/nodes/{self.node}/lxc/{int(vmid)}/snapshot/{name}")
        return self.wait_task(upid)


def tcp_check(host: str, port: int, timeout: float = 3.0) -> tuple[bool, float | None]:
    """Return (open, latency_ms)."""
    start = time.monotonic()
    try:
        with socket.create_connection((host, port), timeout=timeout):
            return True, round((time.monotonic() - start) * 1000, 1)
    except OSError:
        return False, None


def pct(used: float, total: float) -> float:
    return round(100.0 * used / total, 1) if total else 0.0


def gib(n: float) -> str:
    return f"{n / 1024 ** 3:.1f}GiB"


def human_uptime(seconds: float) -> str:
    seconds = int(seconds or 0)
    days, rem = divmod(seconds, 86400)
    hours, rem = divmod(rem, 3600)
    minutes = rem // 60
    if days:
        return f"{days}d {hours}h"
    if hours:
        return f"{hours}h {minutes}m"
    return f"{minutes}m"


_backups_cache: dict[str, Any] = {"at": 0.0, "vols": None}


def _backup_volumes() -> list[dict] | None:
    if time.time() - _backups_cache["at"] < 60:
        return _backups_cache["vols"]
    try:
        import json
        from .tools_host import helper
        vols = json.loads(helper("backups", timeout=60, limit=2_000_000) or "[]")
    except Exception:
        vols = None                                   # helper unreachable: fall back to the API
    _backups_cache.update(at=time.time(), vols=vols)
    return vols
