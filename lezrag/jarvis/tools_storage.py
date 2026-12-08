"""Every storage space of the server in one place: the physical disks and their health (SMART), the Proxmox
storages, the LVM thin pool (data and its metadata), each container's disk, and the backups.

The monitor also keeps an hourly history of what Proxmox doesn't keep itself (the thin pool's metadata and the
disks' SMART counters), for the forecasts (forecast.py).
"""
from __future__ import annotations

import re
import time

from . import db
from .i18n import t
from .registry import px, tool

SCHEMA = """
CREATE TABLE IF NOT EXISTS stor_hist (t INTEGER NOT NULL, key TEXT NOT NULL, value REAL, PRIMARY KEY (t, key));
CREATE INDEX IF NOT EXISTS stor_hist_key ON stor_hist(key, t);
"""
KEEP_DAYS = 365
SAMPLE_S = 3600
GIB = 1024 ** 3

SMART_KEYS = {               # SMART attribute -> our name
    "Reallocated_Sector_Ct": "reallocated", "Current_Pending_Sector": "pending",
    "Offline_Uncorrectable": "uncorrectable", "UDMA_CRC_Error_Count": "crc_errors",
    "Power_On_Hours": "power_on_hours", "Temperature_Celsius": "temp_c", "Airflow_Temperature_Cel": "temp_c",
}
_smart_cache: dict[str, tuple[float, dict]] = {}


def gib(n) -> float:
    return round((n or 0) / GIB, 1)


def _raw_int(v) -> int | None:
    m = re.match(r"\s*(\d+)", str(v or ""))
    return int(m.group(1)) if m else None


def smart(dev: str) -> dict:
    """The SMART counters that matter, for one disk (cached five minutes)."""
    hit = _smart_cache.get(dev)
    if hit and time.time() - hit[0] < 300:
        return hit[1]
    out: dict = {}
    try:
        r = px().get(f"/nodes/{px().node}/disks/smart", disk=dev)
        out["health"] = r.get("health")
        for a in r.get("attributes") or []:
            k = SMART_KEYS.get(a.get("name"))
            if k and k not in out:
                out[k] = _raw_int(a.get("raw"))
    except Exception as exc:
        out["error"] = str(exc)[:200]
    _smart_cache[dev] = (time.time(), out)
    return out


def disk_state(d: dict, s: dict) -> tuple[str, str]:
    """(ok | warn | bad, why) for a physical disk."""
    if s.get("health") not in (None, "PASSED", "OK"):
        return "bad", t(f"SMART says {s.get('health')}", f"SMART يقول {s.get('health')}")
    if (s.get("uncorrectable") or 0) > 0 or (s.get("reallocated") or 0) > 50 or (s.get("pending") or 0) > 50:
        return "bad", t("many damaged sectors", "قطاعات تالفة كثيرة")
    why = []
    if s.get("pending"):
        why.append(t(f"{s['pending']} unreadable sectors waiting", f"{s['pending']} قطاعات معلّقة غير مقروءة"))
    if s.get("reallocated"):
        why.append(t(f"{s['reallocated']} sectors replaced", f"{s['reallocated']} قطاعات مستبدلة"))
    if s.get("crc_errors"):
        why.append(t(f"{s['crc_errors']} cable errors", f"{s['crc_errors']} أخطاء في الكابل"))
    if (s.get("temp_c") or 0) >= 50:
        why.append(t(f"hot: {s['temp_c']}°C", f"ساخن: {s['temp_c']}°م"))
    return ("warn", "; ".join(why)) if why else ("ok", "")


def overview() -> dict:
    p = px()
    node = p.node
    now = time.time()

    # physical disks; the one holding the pve volume group is the system disk
    lvm = p.get(f"/nodes/{node}/disks/lvm") or {}
    sys_devs = {re.sub(r"p?\d+$", "", leaf["name"]) for vg in lvm.get("children", []) if vg.get("name") == "pve"
                for leaf in vg.get("children", [])}
    stores = p.storage()
    backup_store = next((s for s in stores if "backup" in (s.get("content") or "") and s.get("type") == "dir"
                         and s.get("storage") != "local" and s.get("active")), None)
    disks = []
    for d in p.get(f"/nodes/{node}/disks/list") or []:
        s = smart(d["devpath"])
        state, why = disk_state(d, s)
        role = "system" if d["devpath"] in sys_devs else ("backup" if backup_store else "spare")
        disks.append({
            "dev": d["devpath"], "model": (d.get("model") or "").replace("_", " "), "serial": d.get("serial"),
            "size_gib": gib(d.get("size")), "type": d.get("type"), "rpm": d.get("rpm"), "role": role,
            "role_label": {"system": t("System and containers", "النظام والحاويات"),
                           "backup": t(f"Backups ({backup_store['storage']})", f"النسخ الاحتياطية ({backup_store['storage']})")
                           if backup_store else "",
                           "spare": t("Not in use", "غير مستعمل")}[role],
            "health": s.get("health"), "state": state, "why": why,
            **{k: s.get(k) for k in ("temp_c", "pending", "reallocated", "uncorrectable", "crc_errors", "power_on_hours")},
        })

    pools = []
    for s in stores:
        used, total = s.get("used") or 0, s.get("total") or 0
        pools.append({"name": s["storage"], "type": s.get("type"), "content": s.get("content"),
                      "active": bool(s.get("active")), "used_gib": gib(used), "total_gib": gib(total),
                      "free_gib": gib(total - used), "used_pct": round(100 * used / total, 1) if total else 0})

    thin = None
    for tp in p.get(f"/nodes/{node}/disks/lvmthin") or []:
        cts = p.containers()
        alloc = sum(c.get("maxdisk") or 0 for c in cts)
        thin = {"name": f"{tp.get('vg')}/{tp.get('lv')}", "used_gib": gib(tp.get("used")), "size_gib": gib(tp.get("lv_size")),
                "used_pct": round(100 * (tp.get("used") or 0) / tp["lv_size"], 1) if tp.get("lv_size") else 0,
                "meta_used_mib": round((tp.get("metadata_used") or 0) / 1024 ** 2, 1),
                "meta_size_mib": round((tp.get("metadata_size") or 0) / 1024 ** 2, 1),
                "meta_pct": round(100 * (tp.get("metadata_used") or 0) / tp["metadata_size"], 1) if tp.get("metadata_size") else 0,
                "allocated_gib": gib(alloc),
                "allocated_pct": round(100 * alloc / tp["lv_size"], 1) if tp.get("lv_size") else 0}
        break

    containers = []
    for c in sorted(p.containers(), key=lambda c: int(c["vmid"])):
        used, mx = c.get("disk") or 0, c.get("maxdisk") or 0
        containers.append({"vmid": int(c["vmid"]), "name": c.get("name"), "running": c.get("status") == "running",
                           "used_gib": gib(used), "size_gib": gib(mx), "used_pct": round(100 * used / mx, 1) if mx else 0})

    backups = {"storages": [], "count": 0, "total_gib": 0.0, "per_ct": []}
    newest: dict[int, dict] = {}
    for s in stores:
        if not s.get("active") or "backup" not in (s.get("content") or ""):
            continue
        items = p.storage_content(s["storage"], "backup")
        size = sum(b.get("size") or 0 for b in items)
        backups["storages"].append({"name": s["storage"], "count": len(items), "size_gib": gib(size)})
        backups["count"] += len(items)
        backups["total_gib"] = round(backups["total_gib"] + size / GIB, 1)
        for b in items:
            v = int(b.get("vmid") or 0)
            if b.get("ctime", 0) > newest.get(v, {}).get("ctime", 0):
                newest[v] = {"ctime": b.get("ctime", 0), "size": b.get("size") or 0, "storage": s["storage"]}
    for c in containers:
        b = newest.get(c["vmid"])
        backups["per_ct"].append({"vmid": c["vmid"], "name": c["name"],
                                  "last": b["ctime"] if b else None, "age_h": round((now - b["ctime"]) / 3600, 1) if b else None,
                                  "size_gib": gib(b["size"]) if b else None, "storage": b["storage"] if b else None})
    return {"time": now, "disks": disks, "pools": pools, "thin": thin, "containers": containers, "backups": backups}


# --- hourly history (what Proxmox's own graphs don't keep) ---------------------------------------------------------

def sample(force: bool = False) -> None:
    """Called by the monitor every minute; stores a sample once an hour."""
    with db.connect() as conn:
        conn.executescript(SCHEMA)
        last = float(db.kv_get(conn, "stor.sampled") or 0)
        if not force and time.time() - last < SAMPLE_S:
            return
        db.kv_set(conn, "stor.sampled", str(time.time()))
    o = overview()
    now = int(time.time())
    rows = []
    if o["thin"]:
        rows += [("thin.data_pct", o["thin"]["used_pct"]), ("thin.meta_pct", o["thin"]["meta_pct"])]
    for d in o["disks"]:
        for k in ("pending", "reallocated", "uncorrectable", "crc_errors", "temp_c"):
            if d.get(k) is not None:
                rows.append((f"disk.{d['serial']}.{k}", d[k]))
    with db.connect() as conn:
        conn.executescript(SCHEMA)
        conn.executemany("INSERT OR REPLACE INTO stor_hist (t, key, value) VALUES (?, ?, ?)",
                         [(now, k, v) for k, v in rows])
        conn.execute("DELETE FROM stor_hist WHERE t < ?", (now - KEEP_DAYS * 86400,))


def hist(key: str, days: float = 30) -> list[tuple[int, float]]:
    with db.connect() as conn:
        conn.executescript(SCHEMA)
        return [(r["t"], r["value"]) for r in conn.execute(
            "SELECT t, value FROM stor_hist WHERE key = ? AND t >= ? ORDER BY t", (key, time.time() - days * 86400))]


@tool("storage_overview", "Every storage space of the server: the physical disks with their health (SMART: damaged or "
      "unreadable sectors, temperature), the Proxmox storages, the LVM thin pool and its metadata, how much of the pool "
      "the containers' disks could take (allocated), each container's disk, and the backups (count, size, newest per "
      "container).", domain="proxmox")
def storage_overview() -> dict:
    return overview()
