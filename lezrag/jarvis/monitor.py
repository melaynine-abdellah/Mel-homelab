"""The LLM-free monitor: runs every minute from a systemd timer.

Each check yields Findings (key, firing?, message). An alert is sent when a
key changes state (OK -> firing, firing -> OK), plus a reminder every
JARVIS_REMIND_HOURS while it stays firing. A new alert also queues a
diagnosis (run by the API service, read-only, LLM).
"""
from __future__ import annotations

import json
import sys
import time
from dataclasses import dataclass

import requests

from . import db, diagnose, notify
from .config import settings
from .proxmox import Proxmox, ProxmoxError, gib, human_uptime, pct, tcp_check
from .i18n import t, t as tr


@dataclass
class Finding:
    key: str
    firing: bool
    message: str
    severity: str = "high"  # ntfy priority when firing
    diagnose: bool = False  # queue an LLM diagnosis when it starts firing


def _node_findings(px: Proxmox, s) -> tuple[list[Finding], dict]:
    st = px.node_status()
    mem, root = st["memory"], st["rootfs"]
    cores = st.get("cpuinfo", {}).get("cpus") or 1
    load1 = float((st.get("loadavg") or ["0"])[0])
    mem_p, root_p = pct(mem["used"], mem["total"]), pct(root["used"], root["total"])
    return [
        Finding("node.ram", mem_p >= s.mem_pct, t(f"Server RAM {mem_p}% ({gib(mem['used'])} of {gib(mem['total'])})", f"رام السيرفر {mem_p}% ({gib(mem['used'])} من {gib(mem['total'])})")),
        Finding("node.rootfs", root_p >= s.disk_pct, t(f"Server system disk is {root_p}% full", f"قرص النظام على السيرفر ممتلئ {root_p}%")),
        Finding("node.load", load1 >= cores * s.load_per_core,
                t(f"High CPU load: {load1} on {cores} cores", f"حمل المعالج مرتفع: {load1} على {cores} أنوية"), severity="default"),
    ], st


def _container_findings(px: Proxmox, s, inventory: dict) -> list[Finding]:
    out = []
    for c in px.containers():
        vmid, name = int(c["vmid"]), c.get("name", c["vmid"])
        cfg = px.container_config(vmid)
        onboot = bool(int(cfg.get("onboot", 0)))
        running = c.get("status") == "running"
        inventory["containers"].append({"vmid": vmid, "name": name, "status": c.get("status"), "onboot": onboot,
                                        "cores": cfg.get("cores"), "memory_mb": cfg.get("memory")})
        out.append(Finding(f"ct.{vmid}.down", onboot and not running,
                           t(f"Container {vmid} ({name}) is stopped although it is set to start on boot", f"الحاوية {vmid} ({name}) متوقفة رغم أنها مضبوطة للتشغيل التلقائي"),
                           severity="urgent", diagnose=True))
        if running:
            ram_p = pct(c.get("mem", 0), c.get("maxmem", 0))
            disk_p = pct(c.get("disk", 0), c.get("maxdisk", 0))
            out.append(Finding(f"ct.{vmid}.ram", ram_p >= s.ct_pct, t(f"Container {vmid} ({name}) RAM {ram_p}%", f"رام الحاوية {vmid} ({name}) {ram_p}%"),
                               severity="default", diagnose=True))
            out.append(Finding(f"ct.{vmid}.disk", disk_p >= s.ct_pct, t(f"Container {vmid} ({name}) disk is {disk_p}% full", f"قرص الحاوية {vmid} ({name}) ممتلئ {disk_p}%"),
                               diagnose=True))
    return out


def _storage_findings(px: Proxmox, s) -> list[Finding]:
    out = []
    for st in px.storage():
        name = st["storage"]
        if not st.get("active"):
            out.append(Finding(f"storage.{name}.inactive", True, t(f"Storage {name} is inactive", f"مساحة التخزين {name} غير نشطة")))
            continue
        out.append(Finding(f"storage.{name}.inactive", False, ""))
        p = pct(st.get("used", 0), st.get("total", 0))
        out.append(Finding(f"storage.{name}.full", p >= s.storage_pct, t(f"Storage {name} is {p}% full", f"مساحة التخزين {name} ممتلئة {p}%")))
    return out


def _backup_findings(px: Proxmox, s) -> list[Finding]:
    """Newest vzdump backup per running container must be younger than JARVIS_BACKUP_MAX_AGE_H (0 = off)."""
    if not s.backup_max_age_h:
        return []
    newest: dict[int, float] = {}
    for st in px.storage():
        if st.get("active") and "backup" in (st.get("content") or ""):
            for b in px.storage_content(st["storage"], "backup"):
                vmid = int(b.get("vmid") or 0)
                newest[vmid] = max(newest.get(vmid, 0), float(b.get("ctime") or 0))
    out = []
    for c in px.containers():
        vmid = int(c["vmid"])
        age_h = (time.time() - newest[vmid]) / 3600 if vmid in newest else None
        msg = (t(f"No backup of container {vmid}", f"لا توجد نسخة احتياطية للحاوية {vmid}") if age_h is None
               else t(f"Last backup of container {vmid} is {age_h:.0f} hours old", f"آخر نسخة احتياطية للحاوية {vmid} عمرها {age_h:.0f} ساعة"))
        out.append(Finding(f"backup.{vmid}", age_h is None or age_h > s.backup_max_age_h, msg, severity="default"))
    return out


def _task_events(px: Proxmox, conn) -> list[str]:
    """Failed tasks since the last run, reported once each (not as a lasting alert)."""
    last = float(db.kv_get(conn, "tasks.since") or time.time() - 120)
    now = time.time()
    failed = [t for t in px.tasks(limit=50, errors=True, since=last) if t.get("endtime")]
    db.kv_set(conn, "tasks.since", str(now))
    return [tr(f"Failed task: {k.get('type')} {k.get('id') or ''} — {k.get('status')}", f"مهمة فاشلة: {k.get('type')} {k.get('id') or ''} — {k.get('status')}") for k in failed]


def _service_findings(s, inventory: dict) -> list[Finding]:
    out = []
    for name, host, port in s.services:
        ok, _ = tcp_check(host, port)
        inventory["services"].append({"name": name, "address": f"{host}:{port}", "up": ok})
        out.append(Finding(f"svc.{name}", not ok, t(f"Service {name} ({host}:{port}) is not responding", f"الخدمة {name} ({host}:{port}) لا ترد"), diagnose=True))
    return out


# Critical outages ring the owner's phone as a call (tag "telephone"), whatever the app's call setting:
# a container that should run is down, a watched service stops answering, Proxmox can't be read.
RECALL_S = 15 * 60          # still down and critical: call again every 15 minutes...
RECALL_MAX = 3              # ...at most this many calls per outage
_calls_this_run = {"n": 0}  # one call per monitor pass, even when a container takes its services down with it


def _critical(f: Finding) -> bool:
    return f.severity == "urgent" or f.key.startswith("svc.")


def _call_tag(conn, f: Finding, now: float) -> list[str]:
    """["telephone"] when this finding should ring the phone now (and counts the call), else []."""
    if not _critical(f) or _calls_this_run["n"] >= 1:
        return []
    key = f"call.{f.key}"
    try:
        st = json.loads(db.kv_get(conn, key) or "{}")
    except ValueError:
        st = {}
    if st.get("n", 0) >= RECALL_MAX or now - st.get("at", 0) < RECALL_S:
        return []
    db.kv_set(conn, key, json.dumps({"n": st.get("n", 0) + 1, "at": now}))
    _calls_this_run["n"] += 1
    return ["telephone"]


def _apply(conn, f: Finding, now: float, remind_s: float) -> None:
    row = conn.execute("SELECT * FROM alerts WHERE key = ?", (f.key,)).fetchone()
    if f.firing:
        if row is None or not row["firing"]:
            conn.execute(
                "INSERT INTO alerts (key, firing, severity, message, since, last_sent) VALUES (?, 1, ?, ?, ?, ?) "
                "ON CONFLICT(key) DO UPDATE SET firing=1, severity=excluded.severity, message=excluded.message, "
                "since=excluded.since, last_sent=excluded.last_sent",
                (f.key, f.severity, f.message, now, now),
            )
            db.event(conn, "alert", f.message, f.key)
            db.kv_set(conn, f"call.{f.key}", "{}")
            notify.send(t("⚠️ Lezrag: alert", "⚠️ لزرگ: تنبيه"), f.message, f.severity, ["warning", *_call_tag(conn, f, now)])
            if f.diagnose and settings().diagnose:
                diagnose.queue(conn, f.key, f.message)
        else:
            conn.execute("UPDATE alerts SET message = ? WHERE key = ?", (f.message, f.key))
            if call := _call_tag(conn, f, now):
                since = human_uptime(now - row["since"])
                notify.send(t("⚠️ Lezrag: still down", "⚠️ لزرگ: ما زال متوقفاً"),
                            f"{f.message}\n" + t(f"(since {since})", f"(منذ {since})"), "urgent", ["warning", *call])
                conn.execute("UPDATE alerts SET last_sent = ? WHERE key = ?", (now, f.key))
            elif now - row["last_sent"] >= remind_s:
                since = human_uptime(now - row["since"])
                notify.send(t("⏰ Lezrag: still firing", "⏰ لزرگ: ما زال قائماً"), f"{f.message}\n" + t(f"(since {since})", f"(منذ {since})"), "default", ["hourglass"])
                conn.execute("UPDATE alerts SET last_sent = ? WHERE key = ?", (now, f.key))
    elif row is not None and row["firing"]:
        conn.execute("UPDATE alerts SET firing = 0 WHERE key = ?", (f.key,))
        db.kv_set(conn, f"call.{f.key}", "{}")
        lasted = human_uptime(now - row["since"])
        msg = t(f"Recovered: {row['message']} (lasted {lasted})", f"تعافى: {row['message']} (استمر {lasted})")
        db.event(conn, "resolved", msg, f.key)
        notify.send(t("✅ Lezrag: back to normal", "✅ لزرگ: عاد طبيعياً"), msg, "low", ["white_check_mark"])


def _heartbeat(url: str, ok: bool) -> None:
    """Ping an external dead-man's switch (e.g. healthchecks.io) so a dead server is noticed."""
    if not url:
        return
    try:
        requests.get(url if ok else url.rstrip("/") + "/fail", timeout=8)
    except requests.RequestException as exc:
        print(f"heartbeat failed: {exc}", file=sys.stderr)


def run_once() -> list[Finding]:
    _calls_this_run["n"] = 0
    s = settings()
    now = time.time()
    findings: list[Finding] = []
    api_ok = True
    inventory: dict = {"updated": time.strftime("%Y-%m-%d %H:%M"), "containers": [], "services": []}
    # network (port scans, failed logins, big uploads, new devices, home DNS log): before the monitor's own
    # database transaction, since these checks write to the database themselves
    net_findings: list[Finding] = []
    try:
        from . import tools_net
        net_findings = tools_net.checks()
    except Exception as exc:
        print(f"network checks: {exc}", file=sys.stderr)
    try:                    # power and temperatures: a sample for the charts, heat alerts
        from . import tools_hw
        net_findings += tools_hw.checks()
    except Exception as exc:
        print(f"hardware checks: {exc}", file=sys.stderr)
    try:                    # hourly storage history (SMART counters, thin metadata), then the forecasts
        from . import forecast, tools_storage
        tools_storage.sample()
        net_findings += forecast.findings()
    except Exception as exc:
        print(f"storage/forecast: {exc}", file=sys.stderr)

    with db.connect() as conn:
        try:
            px = Proxmox(s)
            node_f, st = _node_findings(px, s)
            findings += node_f
            findings += _container_findings(px, s, inventory)
            findings += _storage_findings(px, s)
            findings += _backup_findings(px, s)

            # reboot detection: uptime went backwards since the last run
            uptime = float(st.get("uptime", 0))
            prev = db.kv_get(conn, "node.uptime")
            if prev is not None and uptime < float(prev):
                msg = t(f"The server restarted. Uptime is now {human_uptime(uptime)}", f"السيرفر أعاد التشغيل. مدة التشغيل الآن {human_uptime(uptime)}")
                db.event(conn, "reboot", msg, "node.reboot")
                notify.send(t("🔄 Lezrag: restart", "🔄 لزرگ: إعادة تشغيل"), msg, "high", ["arrows_counterclockwise"])
                if s.diagnose:
                    diagnose.queue(conn, "node.reboot", msg + " — look for the cause in the previous boot's log (host_logs boot=-1).")
            db.kv_set(conn, "node.uptime", str(uptime))

            for msg in _task_events(px, conn):
                db.event(conn, "task_failed", msg, "tasks")
                notify.send(t("❌ Lezrag: failed task", "❌ لزرگ: مهمة فاشلة"), msg, "default", ["x"])
        except ProxmoxError as exc:
            api_ok = False
            findings.append(Finding("pve.api", True, t(f"Cannot read the Proxmox API: {exc}", f"لا أستطيع قراءة Proxmox API: {exc}"), severity="urgent"))
        else:
            findings.append(Finding("pve.api", False, ""))

        findings += _service_findings(s, inventory)
        findings += net_findings

        remind_s = s.remind_hours * 3600
        for f in findings:
            _apply(conn, f, now, remind_s)

        # alerts whose subject disappeared (e.g. a deleted container) are closed quietly
        if api_ok:
            seen = {f.key for f in findings}
            for row in conn.execute("SELECT key, message FROM alerts WHERE firing = 1").fetchall():
                if row["key"] not in seen:
                    conn.execute("UPDATE alerts SET firing = 0 WHERE key = ?", (row["key"],))
                    db.event(conn, "resolved", t(f"Closed (no longer present): {row['message']}", f"أُغلق (لم يعد موجوداً): {row['message']}"), row["key"])
            db.kv_set(conn, "inventory", json.dumps(inventory, ensure_ascii=False))

        db.kv_set(conn, "monitor.last_run", str(now))

    _heartbeat(s.heartbeat_url, api_ok)
    return findings


def summary() -> str:
    """Plain-text morning summary (no LLM) and send it."""
    s = settings()
    lines: list[str] = []
    try:
        px = Proxmox(s)
        st = px.node_status()
        mem, root = st["memory"], st["rootfs"]
        lines.append(t(f"Server up for {human_uptime(st.get('uptime', 0))}", f"السيرفر يعمل منذ {human_uptime(st.get('uptime', 0))}"))
        lines.append(t(f"RAM {pct(mem['used'], mem['total'])}% · system disk {pct(root['used'], root['total'])}%", f"الرام {pct(mem['used'], mem['total'])}% · قرص النظام {pct(root['used'], root['total'])}%"))
        cts = px.containers()
        running = [c for c in cts if c.get("status") == "running"]
        lines.append(t(f"Containers: {len(running)} of {len(cts)} running", f"الحاويات: {len(running)} تعمل من {len(cts)}"))
        for stor in px.storage():
            if stor.get("active"):
                lines.append(t(f"Storage {stor['storage']}: {pct(stor.get('used', 0), stor.get('total', 0))}%", f"التخزين {stor['storage']}: {pct(stor.get('used', 0), stor.get('total', 0))}%"))
    except ProxmoxError as exc:
        lines.append(t(f"Could not read Proxmox: {exc}", f"تعذّرت قراءة Proxmox: {exc}"))

    if s.services:
        up = sum(1 for _, h, p in s.services if tcp_check(h, p)[0])
        lines.append(t(f"Services: {up} of {len(s.services)} responding", f"الخدمات: {up} ترد من {len(s.services)}"))

    with db.connect() as conn:
        firing = conn.execute("SELECT message FROM alerts WHERE firing = 1 ORDER BY since").fetchall()
        day = conn.execute("SELECT kind, COUNT(*) n FROM events WHERE ts > ? GROUP BY kind",
                           (time.time() - 86400,)).fetchall()
    counts = {r["kind"]: r["n"] for r in day}
    lines.append(t(f"Last 24 hours: {counts.get('alert', 0)} alerts, {counts.get('reboot', 0)} restarts, {counts.get('approval', 0)} approval events",
                   f"آخر 24 ساعة: {counts.get('alert', 0)} تنبيه، {counts.get('reboot', 0)} إعادة تشغيل، {counts.get('approval', 0)} حدث موافقة"))
    if firing:
        lines.append(t("Firing now:", "قائم الآن:"))
        lines += [f"• {r['message']}" for r in firing]
    else:
        lines.append(t("No alerts firing ✓", "لا توجد تنبيهات قائمة ✓"))

    try:
        from . import forecast
        lines += forecast.summary_lines()
    except Exception as exc:
        print(f"forecast summary: {exc}", file=sys.stderr)

    text = "\n".join(lines)
    notify.send(t("☀️ Lezrag: morning summary", "☀️ لزرگ: ملخص الصباح"), text, "low", ["sunny"])
    return text
