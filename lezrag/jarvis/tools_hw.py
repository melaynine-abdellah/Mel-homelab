"""Hardware: power, temperatures and the cooling profile of the Proxmox host.

The host's `lezrag-hw` (through the forced-command helper) samples the CPU's energy counters (RAPL) for a second and
estimates each server's share from its CPU time; temperatures come from the CPU, the board and the disks' SMART data.
The monitor stores one sample a minute here, for the charts and the heat alerts. This Lenovo's fans are run by its
embedded controller and are invisible to Linux: the cooling profile (power limit, turbo, frequency policy) is the
control there is — less heat, and the board slows the fans on its own.
"""
from __future__ import annotations

import json
import time

from . import db
from .i18n import t
from .registry import Tier, obj, tool
from .tools_host import helper

SCHEMA = """
CREATE TABLE IF NOT EXISTS hw (t INTEGER PRIMARY KEY, data TEXT);
"""
KEEP_DAYS = 7
CPU_HOT, CPU_CRIT = 85, 95       # °C (this CPU throttles at 100)
DISK_HOT = 50

PROFILE_INFO = {
    "quiet": ("Quiet: 25 W limit, no turbo. Coolest and quietest, slower under load.",
              "هادئ: حد 25 واط بلا تربو. الأبرد والأهدأ، وأبطأ تحت الضغط."),
    "balanced": ("Balanced: 45 W limit with turbo. Cooler, little speed lost.",
                 "متوازن: حد 45 واط مع التربو. أبرد مع خسارة قليلة في السرعة."),
    "performance": ("Performance: full 65 W and turbo. Fastest, warmest, the fans work hardest.",
                    "أداء: 65 واط كاملة مع التربو. الأسرع والأدفأ، والمراوح تعمل أكثر."),
}


def _hw(*args, timeout: int = 30):
    raw = helper("hw", *args, timeout=timeout, limit=60_000)
    return json.loads(raw)


def _store(sample: dict) -> None:
    with db.connect() as conn:
        conn.executescript(SCHEMA)
        conn.execute("INSERT OR REPLACE INTO hw (t, data) VALUES (?, ?)", (int(sample["t"]), json.dumps(sample)))
        conn.execute("DELETE FROM hw WHERE t < ?", (int(time.time()) - KEEP_DAYS * 86400,))


def history(minutes: int = 60) -> list[dict]:
    """Compact per-minute samples: package watts, hottest core, disk, and per-server watts."""
    with db.connect() as conn:
        conn.executescript(SCHEMA)
        rows = conn.execute("SELECT data FROM hw WHERE t >= ? ORDER BY t", (int(time.time()) - minutes * 60,)).fetchall()
    out = []
    for (data,) in rows:
        d = json.loads(data)
        out.append({"t": d["t"], "w": d.get("package_w"), "cpu_c": d.get("cpu_max_c"),
                    "disk_c": max([x["c"] for x in d.get("disk_temps", [])] or [0]),
                    "cts": {str(c["vmid"]): c["watts"] for c in d.get("containers", [])}})
    return out


@tool("hardware_status", "Power use (CPU package, cores, memory, an estimate per server), CPU/board/disk "
      "temperatures, fans and the cooling profile of the server, right now.", domain="hardware")
def hardware_status() -> dict:
    d = _hw("read")
    d["profile_info"] = t(*PROFILE_INFO[d["profile"]]) if d.get("profile") in PROFILE_INFO else ""
    return d


@tool("power_history", "Power and temperature over the last minutes (one sample a minute): watts, hottest CPU core, "
      "disk temperature, watts per server.", obj({"minutes": {"type": "integer", "description": "default 60, up to 10080"}}),
      domain="hardware")
def power_history(minutes: int = 60) -> dict:
    h = history(max(1, min(int(minutes or 60), KEEP_DAYS * 1440)))
    if not h:
        return {"samples": 0}
    ws = [x["w"] for x in h if x["w"] is not None]
    hours = len(h) / 60
    return {"samples": len(h), "avg_w": round(sum(ws) / len(ws), 1) if ws else None, "max_w": max(ws) if ws else None,
            "max_cpu_c": max(x["cpu_c"] or 0 for x in h), "energy_wh": round(sum(ws) / 60, 2),
            "note": t(f"CPU and memory only, over {hours:.1f} h; the whole PC at the wall draws roughly 15-25 W more.",
                      f"المعالج والذاكرة فقط، خلال {hours:.1f} ساعة؛ الجهاز كله من المقبس يستهلك نحو 15-25 واط إضافية.")}


@tool("set_cooling_profile", "Set the server's cooling profile: quiet (25 W, no turbo), balanced (45 W) or performance "
      "(65 W, turbo). Lower power means less heat, and the board then slows its fans by itself (they can't be set "
      "directly on this machine). Saved across reboots.",
      obj({"profile": {"type": "string", "enum": list(PROFILE_INFO)}}, ["profile"]),
      tier=Tier.REVERSIBLE, domain="hardware")
def set_cooling_profile(profile: str) -> dict:
    if profile not in PROFILE_INFO:
        raise ValueError(f"unknown profile {profile}")
    r = _hw("profile", profile)
    r["info"] = t(*PROFILE_INFO[profile])
    return r


def checks():
    """Monitor hook: store a sample and return heat findings (firing or resolved)."""
    from .monitor import Finding
    d = _hw("read")
    _store(d)
    cpu = d.get("cpu_max_c") or 0
    disk = max([x["c"] for x in d.get("disk_temps", [])] or [0])
    return [
        Finding("hw.cpu.hot", cpu >= CPU_HOT,
                t(f"The server's CPU is hot: {cpu:.0f}°C (it slows itself down at 100°C)",
                  f"معالج السيرفر ساخن: {cpu:.0f}°م (يبطئ نفسه عند 100°م)"),
                severity="urgent" if cpu >= CPU_CRIT else "high", diagnose=cpu >= CPU_CRIT),
        Finding("hw.disk.hot", disk >= DISK_HOT,
                t(f"The server's disk is hot: {disk}°C", f"قرص السيرفر ساخن: {disk}°م"), severity="high"),
    ]
