"""The time machine: the whole server as it was at any moment of the last week.

Frames come from the history that already exists: Proxmox's graphs (host and each container: CPU, memory, disk,
running or not; one point a minute over the last day, every half hour over the week), Lezrag's per-minute power and
heat samples, the internet line's per-minute pings, and the event log (alerts, recoveries, restarts, actions). The
app and the web page replay them in the home drawing: drag the bar back and the buildings, figures, power unit and
alerts show that moment.
"""
from __future__ import annotations

import json
import time

from . import db
from .i18n import t
from .registry import obj, px, tool

RANGES = {1: "hour", 6: "day", 24: "day", 168: "week"}
EVENT_KINDS = ("alert", "resolved", "reboot", "task_failed", "approval", "network", "diagnosis", "action")


def _rrd(path: str, tf: str) -> list[dict]:
    try:
        return px().get(path, timeframe=tf, cf="AVERAGE") or []
    except Exception:
        return []


def _pct(a, b):
    return round(100 * a / b, 1) if a is not None and b else None


def build(hours: int = 24) -> dict:
    hours = min(RANGES, key=lambda h: abs(h - int(hours or 24)))
    tf = RANGES[hours]
    p = px()
    now = time.time()
    start = now - hours * 3600

    node_rows = [r for r in _rrd(f"/nodes/{p.node}/rrddata", tf) if r.get("time", 0) >= start]
    if not node_rows:
        return {"hours": hours, "frames": [], "cts": [], "events": [], "initial": {}}
    times = [int(r["time"]) for r in node_rows]
    step = (times[-1] - times[0]) / max(1, len(times) - 1) if len(times) > 1 else 60
    bucket = lambda x: int(round((x - times[0]) / step)) if step else 0   # frame index for a time

    cts = sorted(p.containers(), key=lambda c: int(c["vmid"]))
    ct_rows = {}
    for c in cts:
        vmid = int(c["vmid"])
        ct_rows[vmid] = {int(r["time"]): r for r in _rrd(f"/nodes/{p.node}/lxc/{vmid}/rrddata", tf)}

    # power and heat: Lezrag's per-minute samples, folded into the frames (mean watts, hottest reading)
    from .tools_hw import SCHEMA as HW_SCHEMA
    hw: dict[int, list[dict]] = {}
    with db.connect() as conn:
        conn.executescript(HW_SCHEMA)
        for (data,) in conn.execute("SELECT data FROM hw WHERE t >= ? ORDER BY t", (int(start - step),)):
            d = json.loads(data)
            hw.setdefault(bucket(d["t"]), []).append(d)

    # the internet line (per-minute points exist for the last day only)
    wan: dict[int, list[int]] = {}
    if hours <= 24:
        try:
            from .tools_net import net
            for pt in (net("wan", hours * 60) or {}).get("points", []):
                if pt.get("role") == "internet" and pt.get("sent"):
                    a = wan.setdefault(bucket(pt["t"]), [0, 0])
                    a[0] += pt["sent"]
                    a[1] += pt["lost"]
        except Exception:
            pass

    frames = []
    for i, r in enumerate(node_rows):
        tt = int(r["time"])
        f = {"t": tt, "cpu": round(100 * r["cpu"], 1) if r.get("cpu") is not None else None,
             "ram": _pct(r.get("memused"), r.get("memtotal")), "disk": _pct(r.get("rootused"), r.get("roottotal")),
             "load": round(r["loadavg"], 2) if r.get("loadavg") is not None else None,
             "ni": round(r["netin"]) if r.get("netin") is not None else None,
             "no": round(r["netout"]) if r.get("netout") is not None else None, "ct": {}}
        hs = hw.get(i)
        if hs:
            ws = [h.get("package_w") for h in hs if h.get("package_w") is not None]
            f["w"] = round(sum(ws) / len(ws), 1) if ws else None
            f["cc"] = max((h.get("cpu_max_c") or 0) for h in hs)
            f["dc"] = max([x["c"] for h in hs for x in h.get("disk_temps", [])] or [0]) or None
            f["prof"] = hs[-1].get("profile")
        w = wan.get(i)
        if w:
            f["wan"] = round(100 * w[1] / w[0], 1)
        for c in cts:
            vmid = int(c["vmid"])
            cr = ct_rows[vmid].get(tt)
            running = bool(cr and cr.get("cpu") is not None and cr.get("mem"))
            f["ct"][str(vmid)] = [1 if running else 0,
                                  round(100 * cr["cpu"], 1) if running else 0,
                                  _pct(cr.get("mem"), cr.get("maxmem")) if running else 0,
                                  _pct(cr.get("disk"), cr.get("maxdisk")) if cr and cr.get("disk") else None]
        frames.append(f)

    # the event log: what happened in the window, and the alerts already firing when it starts
    with db.connect() as conn:
        rows = conn.execute("SELECT ts, kind, key, message FROM events WHERE ts >= ? AND ts <= ? ORDER BY ts",
                            (start - step, now)).fetchall()
        before = conn.execute("SELECT key, kind, message, MAX(ts) ts FROM events WHERE kind IN ('alert', 'resolved') "
                              "AND key IS NOT NULL AND ts < ? AND ts > ? GROUP BY key", (start, start - 30 * 86400)).fetchall()
        # some alerts were closed without a "resolved" event (older quiet closes, renamed keys): one that isn't
        # firing now ends at its last sighting, so the past doesn't show it firing forever
        firing = {r["key"]: (r["firing"], r["last_sent"]) for r in conn.execute("SELECT key, firing, last_sent FROM alerts")}
    initial = {r["key"]: r["message"] for r in before if r["kind"] == "alert"}
    events = [{"t": r["ts"], "kind": r["kind"], "key": r["key"], "msg": r["message"]} for r in rows]
    open_at: dict[str, float] = {k: start for k in initial}
    msgs = dict(initial)
    for e in events:
        if e["key"] and e["kind"] == "alert":
            open_at[e["key"]] = e["t"]
            msgs[e["key"]] = e["msg"]
        elif e["key"] and e["kind"] == "resolved":
            open_at.pop(e["key"], None)
    for key, since in open_at.items():
        state = firing.get(key)
        if state is not None and state[0]:
            continue                                   # still firing: it is right to show it
        end = max(since, state[1] if state else since) + 60
        if end < start:
            initial.pop(key, None)
        else:
            events.append({"t": end, "kind": "resolved", "key": key, "msg": t("Ended: ", "انتهى: ") + (msgs.get(key) or key)})
    events.sort(key=lambda e: e["t"])
    return {"hours": hours, "step": round(step), "start": times[0], "end": times[-1],
            "cts": [{"vmid": int(c["vmid"]), "name": c.get("name")} for c in cts],
            "frames": frames, "initial": initial, "events": events}


def state_at(when: float, hours: int) -> dict:
    d = build(hours)
    if not d["frames"]:
        return {"error": "no history"}
    f = min(d["frames"], key=lambda x: abs(x["t"] - when))
    active = dict(d["initial"])
    for e in d["events"]:
        if e["t"] > f["t"]:
            break
        if e["kind"] == "alert" and e["key"]:
            active[e["key"]] = e["msg"]
        elif e["kind"] == "resolved" and e["key"]:
            active.pop(e["key"], None)
    names = {str(c["vmid"]): c["name"] for c in d["cts"]}
    near = [e for e in d["events"] if abs(e["t"] - f["t"]) <= 1800]
    return {
        "at": time.strftime("%Y-%m-%d %H:%M", time.localtime(f["t"])),
        "host": {"cpu_pct": f["cpu"], "ram_pct": f["ram"], "system_disk_pct": f["disk"], "load": f["load"],
                 "watts": f.get("w"), "cpu_c": f.get("cc"), "disk_c": f.get("dc"), "cooling_profile": f.get("prof"),
                 "internet_loss_pct": f.get("wan")},
        "containers": [{"vmid": int(k), "name": names.get(k), "running": bool(v[0]), "cpu_pct": v[1], "ram_pct": v[2],
                        "disk_pct": v[3]} for k, v in f["ct"].items()],
        "alerts_firing": list(active.values()),
        "events_within_30_min": [{"at": time.strftime("%H:%M", time.localtime(e["t"])), "kind": e["kind"], "message": e["msg"]}
                                 for e in near],
    }


@tool("server_at", "The whole server as it was at a past moment of the last week (the time machine): host CPU, "
      "memory, power, heat, cooling profile, internet loss, each container (running, CPU, memory, disk), the alerts "
      "firing then and the events within 30 minutes. Give minutes_ago, or a clock time today/yesterday as HH:MM.",
      obj({"minutes_ago": {"type": "integer", "description": "how long ago, in minutes (up to 10080)"},
           "time": {"type": "string", "description": "HH:MM, local time; the latest such moment that has passed"}}),
      domain="proxmox")
def server_at(minutes_ago: int | None = None, time_: str | None = None, **kw) -> dict:
    clock = time_ or kw.get("time")
    now = time.time()
    if clock:
        hh, mm = (int(x) for x in str(clock).split(":")[:2])
        lt = time.localtime(now)
        when = time.mktime((lt.tm_year, lt.tm_mon, lt.tm_mday, hh, mm, 0, 0, 0, -1))
        if when > now:
            when -= 86400
    else:
        when = now - max(0, min(int(minutes_ago or 0), 10080)) * 60
    ago_h = (now - when) / 3600
    return state_at(when, 1 if ago_h <= 0.9 else 24 if ago_h <= 23.5 else 168)

