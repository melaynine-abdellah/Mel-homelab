"""Forecasts: warn before a problem, not after it.

From the history Proxmox keeps (a month at half-hour steps for the storages, the containers and the host) and the
history Lezrag keeps itself (hourly SMART counters and thin-pool metadata, per-minute heat, the internet line),
fit a straight line to the recent trend and say when a limit will be reached:

  - each storage, container disk and the system disk: "full in 12 days"
  - memory that only grows (a leak): "container 202 gains 40 MB a day, reaches its limit in 9 days"
  - a disk going bad: "unreadable sectors went from 8 to 14 this week"
  - heat creeping up (dust, a failing fan)
  - the internet line: the hours of the day it is worst, and whether it is getting worse

The monitor refreshes the forecasts hourly and raises an alert for anything due within a week; the morning summary
lists what is due within a month.
"""
from __future__ import annotations

import json
import time

from . import db
from .i18n import t
from .registry import px, tool

CACHE_KEY = "forecast.cache"
REFRESH_S = 3600
CRIT_DAYS, WARN_DAYS, INFO_DAYS = 7, 30, 180
LEVELS = {"crit": 0, "warn": 1, "info": 2, "ok": 3}
GIB = 1024 ** 3
DAY = 86400


# --- maths ----------------------------------------------------------------------------------------------------------

def fit(points: list[tuple[float, float]]) -> tuple[float, float, float] | None:
    """(slope per day, value now on the line, r²). None with too little data. The slope is Theil-Sen (the median of
    the slopes between pairs of points), so one sudden jump (a backup written, logs rotated) doesn't pass for a
    trend; r² of the least-squares line says how steady the growth is."""
    pts = [(x, y) for x, y in points if y is not None]
    if len(pts) < 6 or pts[-1][0] - pts[0][0] < DAY / 4:
        return None
    n = len(pts)
    mx = sum(x for x, _ in pts) / n
    my = sum(y for _, y in pts) / n
    sxx = sum((x - mx) ** 2 for x, _ in pts)
    if not sxx:
        return None
    sxy = sum((x - mx) * (y - my) for x, y in pts)
    syy = sum((y - my) ** 2 for _, y in pts)
    r2 = (sxy * sxy) / (sxx * syy) if syy else 1.0
    sample = pts if len(pts) <= 80 else [pts[int(i * len(pts) / 80)] for i in range(80)] + [pts[-1]]
    slopes = sorted((b[1] - a[1]) / (b[0] - a[0]) for i, a in enumerate(sample) for b in sample[i + 1:] if b[0] > a[0])
    slope = slopes[len(slopes) // 2] if slopes else sxy / sxx
    return slope * DAY, pts[-1][1], r2


def thin_out(points: list[tuple[float, float]], n: int = 90) -> list[list[float]]:
    pts = [p for p in points if p[1] is not None]
    if len(pts) <= n:
        return [[int(x), round(y, 3)] for x, y in pts]
    step = len(pts) / n
    return [[int(pts[int(i * step)][0]), round(pts[int(i * step)][1], 3)] for i in range(n)] + [[int(pts[-1][0]), round(pts[-1][1], 3)]]


def level_for(days: float | None) -> str:
    if days is None:
        return "ok"
    return "crit" if days <= CRIT_DAYS else "warn" if days <= WARN_DAYS else "info" if days <= INFO_DAYS else "ok"


def when(days: float | None) -> tuple[str, str]:
    if days is None:
        return "", ""
    if days < 1:
        return f"in {max(1, round(days * 24))} hours", f"خلال {max(1, round(days * 24))} ساعة"
    if days < 60:
        return f"in {days:.0f} days", f"خلال {days:.0f} يوماً"
    if days < 730:
        return f"in about {days / 30:.0f} months", f"خلال {days / 30:.0f} أشهر تقريباً"
    return "in more than two years", "بعد أكثر من سنتين"


def rate_text(per_day: float, unit: str) -> tuple[str, str]:
    if unit == "GiB":
        b = per_day * GIB
        s = f"{b / 1e9:.1f} GB" if abs(b) >= 1e9 else f"{b / 1e6:.0f} MB"
        return f"{s} a day", f"{s} يومياً"
    return f"{per_day:+.1f}{unit} a day", f"{per_day:+.1f}{unit} يومياً"


def _rrd(path: str, timeframe: str = "month") -> list[dict]:
    try:
        return px().get(path, timeframe=timeframe, cf="AVERAGE") or []
    except Exception:
        return []


# --- one forecast: a quantity heading for a limit -------------------------------------------------------------------

def fill_forecast(key: str, kind: str, name_en: str, name_ar: str, points: list[tuple[float, float]], limit: float,
                  unit: str, recent_days: float = 7, min_rate: float = 0.0) -> dict | None:
    """points: (time, used) in `unit`; limit: the size. Trend over the last `recent_days`; if that window is too
    noisy (backups pruned, logs rotated), over the whole history."""
    pts = [p for p in points if p[1] is not None]
    if not pts or not limit:
        return None
    now_v = pts[-1][1]
    recent = [p for p in pts if p[0] >= pts[-1][0] - recent_days * DAY]
    f = fit(recent)
    if f and f[2] < 0.3:
        f2 = fit(pts)
        if f2 and f2[2] > f[2]:
            f = f2
    item = {"key": key, "kind": kind, "unit": unit, "now": round(now_v, 2), "limit": round(limit, 2),
            "series": thin_out(pts), "proj": None, "eta_days": None, "rate": None, "confidence": None}
    pct_now = 100 * now_v / limit
    if not f:
        item.update(level="ok", title=t(f"{name_en}: {pct_now:.0f}% used", f"{name_ar}: مستعمل {pct_now:.0f}%"),
                    detail=t("Not enough history yet for a forecast.", "لا يكفي التاريخ بعد للتنبؤ."))
        return item
    per_day, _, r2 = f
    item["rate"] = round(per_day, 4)
    item["confidence"] = round(r2, 2)
    if per_day <= max(min_rate, limit * 0.0001):
        item.update(level="ok", title=t(f"{name_en}: stable at {pct_now:.0f}%", f"{name_ar}: مستقر عند {pct_now:.0f}%"),
                    detail=t("Not growing: no limit in sight.", "لا ينمو: لا حدّ في الأفق.") if per_day <= 0 else
                    t(f"Grows {rate_text(per_day, unit)[0]}: no limit in sight.", f"ينمو {rate_text(per_day, unit)[1]}: لا حدّ في الأفق."))
        return item
    days = (limit - now_v) / per_day
    lvl = level_for(days)
    if r2 < 0.3 and lvl in ("crit", "warn"):
        lvl = "info"          # a weak trend: say it, don't alarm
    item["eta_days"] = round(days, 1)
    item["proj"] = [[int(pts[-1][0]), round(now_v, 3)], [int(pts[-1][0] + days * DAY), round(limit, 3)]]
    w = when(days)
    r = rate_text(per_day, unit)
    item.update(level=lvl, title=t(f"{name_en} full {w[0]}", f"{name_ar} يمتلئ {w[1]}"),
                detail=t(f"{pct_now:.0f}% used, growing {r[0]}" + ("" if r2 >= 0.6 else " (uneven growth)"),
                         f"مستعمل {pct_now:.0f}%، ينمو {r[1]}" + ("" if r2 >= 0.6 else " (نمو غير منتظم)")))
    return item


# --- the sources ----------------------------------------------------------------------------------------------------

def _storages() -> list[dict]:
    out = []
    p = px()
    for s in p.storage():
        if not s.get("active") or not s.get("total"):
            continue
        name = s["storage"]
        rows = _rrd(f"/nodes/{p.node}/storage/{name}/rrddata")
        pts = [(r["time"], r["used"] / GIB) for r in rows if "used" in r]
        if not pts:
            pts = [(time.time(), (s.get("used") or 0) / GIB)]
        it = fill_forecast(f"storage.{name}", "disk", f"Storage {name}", f"التخزين {name}", pts, s["total"] / GIB, "GiB")
        if it:
            out.append(it)
    return out


def _containers() -> list[dict]:
    out = []
    p = px()
    for c in p.containers():
        vmid, name = int(c["vmid"]), c.get("name") or c["vmid"]
        rows = _rrd(f"/nodes/{p.node}/lxc/{vmid}/rrddata")
        disk = [(r["time"], r["disk"] / GIB) for r in rows if r.get("disk")]
        maxdisk = (c.get("maxdisk") or 0) / GIB
        it = fill_forecast(f"ct.{vmid}.disk", "disk", f"Disk of {name} ({vmid})", f"قرص {name} ({vmid})", disk, maxdisk, "GiB")
        if it:
            out.append(it)
        # memory: a leak is memory that only grows, steadily, over days
        mem = [(r["time"], r["mem"] / 1024 ** 2) for r in rows if r.get("mem") and r["time"] >= time.time() - 7 * DAY]
        maxmem = (c.get("maxmem") or 0) / 1024 ** 2
        f = fit([p_ for p_ in mem if p_[0] >= time.time() - 3 * DAY])
        if f and maxmem and c.get("status") == "running":
            per_day, now_v, r2 = f
            leak = per_day > maxmem * 0.02 and r2 >= 0.6
            item = {"key": f"ct.{vmid}.mem", "kind": "memory", "unit": "MiB", "now": round(mem[-1][1], 1), "limit": round(maxmem),
                    "series": thin_out(mem), "rate": round(per_day, 1), "confidence": round(r2, 2), "proj": None, "eta_days": None}
            if leak:
                days = (maxmem - mem[-1][1]) / per_day
                item["eta_days"] = round(days, 1)
                item["proj"] = [[int(mem[-1][0]), round(mem[-1][1], 1)], [int(mem[-1][0] + days * DAY), round(maxmem)]]
                w = when(days)
                item.update(level=level_for(days) if days > 0 else "crit",
                            title=t(f"Memory of {name} keeps growing", f"ذاكرة {name} تزداد باستمرار"),
                            detail=t(f"+{per_day:.0f} MB a day for 3 days, like a leak; reaches its {maxmem:.0f} MB limit {w[0]}.",
                                     f"+{per_day:.0f} ميغابايت يومياً منذ 3 أيام، مثل التسريب؛ تبلغ حدها {maxmem:.0f} ميغابايت {w[1]}."))
            else:
                item.update(level="ok", title=t(f"Memory of {name}: steady", f"ذاكرة {name}: مستقرة"),
                            detail=t(f"{mem[-1][1]:.0f} of {maxmem:.0f} MB, no steady growth.",
                                     f"{mem[-1][1]:.0f} من {maxmem:.0f} ميغابايت، بلا نمو مستمر."))
            out.append(item)
    return out


def _host() -> list[dict]:
    p = px()
    rows = _rrd(f"/nodes/{p.node}/rrddata")
    out = []
    root = [(r["time"], r["rootused"] / GIB) for r in rows if r.get("rootused")]
    total = next((r["roottotal"] for r in reversed(rows) if r.get("roottotal")), 0) / GIB
    it = fill_forecast("node.root", "disk", "System disk", "قرص النظام", root, total, "GiB")
    if it:
        out.append(it)
    meta = [(t_, v) for t_, v in _hist("thin.meta_pct")]
    it = fill_forecast("thin.meta", "disk", "Thin pool metadata", "بيانات وصف المخزن (thin)", meta, 100.0, "%", min_rate=0.01)
    if it and meta:
        out.append(it)
    return out


def _hist(key: str, days: float = 30):
    from .tools_storage import hist
    return hist(key, days)


def _disk_health() -> list[dict]:
    from .tools_storage import overview
    out = []
    try:
        disks = overview()["disks"]
    except Exception:
        return out
    for d in disks:
        serial, name = d["serial"], f"{d['model']} ({d['dev']})"
        grew = []
        series = {}
        for k, en, ar in (("pending", "unreadable sectors", "القطاعات المعلّقة"), ("reallocated", "replaced sectors", "القطاعات المستبدلة"),
                          ("uncorrectable", "uncorrectable sectors", "القطاعات غير القابلة للإصلاح")):
            h = _hist(f"disk.{serial}.{k}", 30)
            series[k] = h
            week = [v for t_, v in h if t_ >= time.time() - 7 * DAY]
            if len(week) >= 2 and week[-1] > week[0]:
                grew.append((en, ar, int(week[0]), int(week[-1])))
        pts = series.get("pending") or []
        item = {"key": f"disk.{serial}.health", "kind": "health", "unit": "", "now": d.get("pending"), "limit": None,
                "series": thin_out(pts), "proj": None, "eta_days": None, "rate": None, "confidence": None}
        if d["state"] == "bad" or grew:
            what_en = "; ".join(f"{en} {a} → {b}" for en, _, a, b in grew)
            what_ar = "؛ ".join(f"{ar} {a} ← {b}" for _, ar, a, b in grew)
            item.update(level="crit" if d["state"] == "bad" else "warn",
                        title=t(f"Disk {name} is wearing out", f"القرص {name} يتدهور"),
                        detail=(t(f"This week: {what_en}. ", f"هذا الأسبوع: {what_ar}. ") if grew else "") +
                        t("Keep its backups elsewhere and plan to replace it.", "احفظ نسخه في مكان آخر وخطط لاستبداله."))
        elif d["state"] == "warn":
            item.update(level="info", title=t(f"Disk {name}: watch it", f"القرص {name}: تحت المراقبة"),
                        detail=t(f"{d['why']}; not getting worse.", f"{d['why']}؛ لا يزداد سوءاً."))
        else:
            item.update(level="ok", title=t(f"Disk {name}: healthy", f"القرص {name}: سليم"),
                        detail=t("No damaged sectors.", "لا قطاعات تالفة."))
        out.append(item)
    return out


def _heat() -> list[dict]:
    from .tools_hw import KEEP_DAYS, SCHEMA
    with db.connect() as conn:
        conn.executescript(SCHEMA)
        rows = conn.execute("SELECT data FROM hw WHERE t >= ? ORDER BY t", (int(time.time()) - KEEP_DAYS * DAY,)).fetchall()
    daily: dict[int, float] = {}
    for (data,) in rows:
        d = json.loads(data)
        day = int(d["t"] // DAY * DAY)
        daily[day] = max(daily.get(day, 0), d.get("cpu_max_c") or 0)
    today = int(time.time() // DAY * DAY)
    pts = sorted((k, v) for k, v in daily.items() if k < today)       # whole days only
    if len(pts) < 2:
        return []
    item = {"key": "heat.cpu", "kind": "heat", "unit": "°C", "now": pts[-1][1], "limit": 85, "series": [[k, v] for k, v in pts],
            "proj": None, "eta_days": None, "rate": None, "confidence": None}
    xs = [(k, v) for k, v in pts]
    n = len(xs)
    mx = sum(k for k, _ in xs) / n
    my = sum(v for _, v in xs) / n
    sxx = sum((k - mx) ** 2 for k, _ in xs)
    sxy = sum((k - mx) * (v - my) for k, v in xs)
    syy = sum((v - my) ** 2 for _, v in xs)
    per_day = (sxy / sxx) * DAY if sxx else 0
    r2 = (sxy * sxy) / (sxx * syy) if sxx and syy else 0
    item["rate"] = round(per_day, 2)
    if len(pts) >= 5 and per_day >= 1 and r2 >= 0.6 and 65 <= pts[-1][1] < 85:
        days = (85 - pts[-1][1]) / per_day
        item["eta_days"] = round(days, 1)
        item["proj"] = [[pts[-1][0], pts[-1][1]], [int(pts[-1][0] + days * DAY), 85]]
        w = when(days)
        item.update(level=level_for(days), title=t("The CPU runs hotter every day", "المعالج يسخن أكثر كل يوم"),
                    detail=t(f"Daily peak {pts[-1][1]:.0f}°C, rising {per_day:.1f}°C a day; reaches 85°C {w[0]}. Dust or a weak fan?",
                             f"أعلى حرارة يومية {pts[-1][1]:.0f}°م، ترتفع {per_day:.1f}°م يومياً؛ تبلغ 85°م {w[1]}. غبار أو مروحة ضعيفة؟"))
    else:
        item.update(level="warn" if pts[-1][1] >= 85 else "ok",
                    title=t(f"CPU heat: daily peak {pts[-1][1]:.0f}°C", f"حرارة المعالج: الذروة اليومية {pts[-1][1]:.0f}°م"),
                    detail=t("Not rising from day to day.", "لا ترتفع من يوم لآخر."))
    return [item]


def _internet() -> list[dict]:
    from .tools_net import net
    try:
        r = net("wan-hours", 14) or {}
    except Exception:
        return []
    hours = [h for h in r.get("hours", []) if h.get("loss_pct") is not None and (h.get("minutes") or 0) >= 30]
    days = [d for d in r.get("by_day", []) if d.get("loss_pct") is not None]
    if len(hours) < 6:
        return []
    total_min = sum(h["minutes"] for h in hours)
    avg = sum(h["loss_pct"] * h["minutes"] for h in hours) / total_min
    bad = sorted([h for h in hours if h["loss_pct"] >= max(3.0, 2 * avg)], key=lambda h: h["h"])
    item = {"key": "wan.hours", "kind": "network", "unit": "%", "now": round(avg, 2), "limit": None,
            "series": [[h["h"], h["loss_pct"]] for h in hours], "series_kind": "hours", "proj": None, "eta_days": None,
            "rate": None, "confidence": None,
            "days": [[d["day"], d["loss_pct"]] for d in days]}
    if bad:
        spans, cur = [], [bad[0]["h"], bad[0]["h"]]
        for h in bad[1:]:
            if h["h"] == cur[1] + 1:
                cur[1] = h["h"]
            else:
                spans.append(cur)
                cur = [h["h"], h["h"]]
        spans.append(cur)
        txt = ", ".join(f"{a:02d}:00–{(b + 1) % 24:02d}:00" for a, b in spans)
        worst = max(bad, key=lambda h: h["loss_pct"])
        item.update(level="info", title=t(f"The internet line is worst {txt}", f"خط الإنترنت في أسوأ حالاته {txt}"),
                    detail=t(f"Up to {worst['loss_pct']:.0f}% of packets lost then, against {avg:.1f}% on average (last 14 days). "
                             "The fault is on the provider's side, so it is worth telling them these hours.",
                             f"يُفقد حتى {worst['loss_pct']:.0f}% من الحزم في هذه الأوقات، مقابل {avg:.1f}% في المتوسط (آخر 14 يوماً). "
                             "الخلل عند المزوّد، فيفيد إخباره بهذه الأوقات."))
    else:
        item.update(level="ok", title=t(f"Internet line: {avg:.1f}% loss, even through the day", f"خط الإنترنت: فقد {avg:.1f}%، متساوٍ خلال اليوم"),
                    detail=t("No hour of the day stands out.", "لا ساعة من اليوم أسوأ من غيرها."))
    if len(days) >= 5:
        dx = [(i * DAY, d[1]) for i, d in enumerate(item["days"])]
        f = fit(dx)
        if f and f[0] >= 0.5 and f[2] >= 0.5:
            item["level"] = "warn"
            item["detail"] += " " + t(f"And it is getting worse: +{f[0]:.1f}% loss a day.", f"ويزداد سوءاً: +{f[0]:.1f}% فقد يومياً.")
    return [item]


# --- all of them, cached -----------------------------------------------------------------------------------------------

def compute() -> dict:
    items: list[dict] = []
    errors = []
    for part in (_storages, _host, _containers, _disk_health, _heat, _internet):
        try:
            items += part()
        except Exception as exc:
            errors.append(f"{part.__name__}: {type(exc).__name__}: {exc}"[:200])
    items.sort(key=lambda i: (LEVELS.get(i["level"], 9), i["eta_days"] if i["eta_days"] is not None else 1e9))
    from .i18n import lang
    out = {"time": time.time(), "lang": lang(), "items": items, "errors": errors}
    with db.connect() as conn:
        db.kv_set(conn, CACHE_KEY, json.dumps(out, ensure_ascii=False))
    return out


def cached(max_age: float = REFRESH_S) -> dict:
    with db.connect() as conn:
        raw = db.kv_get(conn, CACHE_KEY)
    if raw:
        d = json.loads(raw)
        from .i18n import lang
        if time.time() - d.get("time", 0) < max_age and d.get("lang") == lang():   # its text is in one language
            return d
    return compute()


def findings():
    """Monitor hook: an alert for anything due within a week; refreshed hourly, the cache in between (so the alerts
    don't flap when one refresh fails)."""
    from .monitor import Finding
    try:
        d = cached()
    except Exception:
        with db.connect() as conn:
            raw = db.kv_get(conn, CACHE_KEY)
        d = json.loads(raw) if raw else {"items": []}
    return [Finding(f"forecast.{i['key']}", i["level"] == "crit", f"{i['title']}: {i['detail']}", severity="default")
            for i in d.get("items", [])]


def summary_lines() -> list[str]:
    try:
        items = cached().get("items", [])
    except Exception:
        return []
    due = [i for i in items if i["level"] in ("crit", "warn")]
    if not due:
        return [t("Forecasts: nothing due within a month ✓", "التنبؤات: لا شيء متوقع خلال شهر ✓")]
    return [t("Forecasts:", "التنبؤات:")] + [f"• {i['title']}" for i in due[:5]]


@tool("forecasts", "Forecasts for the server: when each storage, container disk and the system disk will be full at "
      "the current rate, memory that keeps growing (leaks), disks wearing out (SMART counters rising), CPU heat "
      "creeping up day after day, and the hours of the day the internet line is worst. Levels: crit (within a week), "
      "warn (within a month), info, ok.", domain="proxmox")
def forecasts() -> dict:
    d = cached()
    return {"time": d["time"], "items": [{k: v for k, v in i.items() if k not in ("series", "proj", "days")} for i in d["items"]],
            "errors": d.get("errors", [])}
