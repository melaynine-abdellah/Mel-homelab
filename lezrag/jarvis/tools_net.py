"""Network monitoring: what the server and the home network are doing.

Two sources:
  * the Proxmox host (lezrag-net, through the host helper): traffic per address pair, new connections,
    HTTPS site names, plain HTTP/FTP/SMB file transfers, devices on the network, failed logins,
    packet captures on demand, and address blocking;
  * the home DNS server in this container (dnsmasq): every lookup by every device that uses it, and
    domain blocking (a hosts file in /var/lib/jarvis/dnsblock, which dnsmasq re-reads by itself).

Blocking anything needs the owner's approval (DESTRUCTIVE tier); unblocking does not.
"""
from __future__ import annotations

import ipaddress
import json
import os
import re
import time
from pathlib import Path

from . import db, notify
from .i18n import t
from .registry import Tier, obj, tool
from .tools_host import helper

DNS_LOG = Path(os.environ.get("JARVIS_DNS_LOG", "/var/log/lezrag-dns/queries.log"))
BLOCK_DIR = Path(os.environ.get("JARVIS_DNS_BLOCKDIR", "/var/lib/lezrag-dns"))
BLOCK_FILE = BLOCK_DIR / "blocked.hosts"
MINUTES = {"type": "integer", "description": "how far back, in minutes (default 60, max 20160)"}
IP = {"type": "string", "description": "only traffic to or from this IP address (optional)"}

SCHEMA = """
CREATE TABLE IF NOT EXISTS dns (t REAL, client TEXT, domain TEXT, qtype TEXT, blocked INTEGER DEFAULT 0);
CREATE INDEX IF NOT EXISTS dns_t ON dns(t);
CREATE TABLE IF NOT EXISTS net_names (mac TEXT PRIMARY KEY, name TEXT, trusted INTEGER DEFAULT 0);
"""


def _conn():
    cm = db.connect()
    conn = cm.__enter__()
    conn.executescript(SCHEMA)
    return cm, conn


class _DB:
    def __enter__(self):
        self.cm, conn = _conn()
        return conn

    def __exit__(self, *exc):
        return self.cm.__exit__(*exc)


def net(*args, timeout: int = 60):
    """Run a lezrag-net command on the host; parsed JSON."""
    raw = helper("net", *args, timeout=timeout, limit=400_000)
    try:
        return json.loads(raw) if raw else None
    except ValueError:
        raise RuntimeError(f"unexpected answer from the host: {raw[:200]}")


def _mins(m, default=60) -> int:
    try:
        return max(1, min(int(m or default), 20160))
    except (TypeError, ValueError):
        return default


def _ip(ip: str | None) -> str:
    if not ip:
        return ""
    try:
        return str(ipaddress.ip_address(str(ip).strip()))
    except ValueError:
        raise ValueError(f"not an IP address: {ip}")


# --- naming: turn addresses into "jarvis (container 202)", "Ahmed's phone", "Internet: 142.250.x.x" -----

def labels() -> dict[str, str]:
    """IP -> friendly name, from the containers (cached hourly) and the named devices."""
    cached = _kv("net.ctips")
    at = float(_kv("net.ctips.at") or 0)
    if not cached or cached == "[]" or time.time() - at > 3600:
        try:                     # the host call happens with no database connection open
            cached = json.dumps(net("ctips"))
            with _DB() as conn:
                db.kv_set(conn, "net.ctips", cached); db.kv_set(conn, "net.ctips.at", str(time.time()))
        except Exception:
            cached = cached or "[]"
    with _DB() as conn:
        names = {r["mac"]: r["name"] for r in conn.execute("SELECT mac, name FROM net_names").fetchall()}
        devs = json.loads(db.kv_get(conn, "net.devices") or "[]")
    out = {"192.168.100.1": t("router", "الراوتر"), "192.168.100.42": t("Proxmox server", "سيرفر Proxmox")}
    for d in devs:
        n = names.get(d["mac"]) or d.get("hostname") or (d.get("vendor") or "").split(" ")[0]
        if n and not n.startswith("("):
            out[d["ip"]] = n
    for c in json.loads(cached or "[]"):
        out[c["ip"]] = f"{c['name']} (CT {c['vmid']})"
    return out


def _where(ip: str, lab: dict) -> str:
    if ip in lab:
        return lab[ip]
    try:
        a = ipaddress.ip_address(ip)
        if a in ipaddress.ip_network("100.64.0.0/10"):
            return f"Tailscale {ip}"
        if a.is_private:
            return t(f"home device {ip}", f"جهاز منزلي {ip}")
        if a.is_multicast or a.is_link_local:
            return ip
        return t(f"internet {ip}", f"الإنترنت {ip}")
    except ValueError:
        return ip


def _mb(b) -> str:
    b = float(b or 0)
    return f"{b / 1e9:.2f} GB" if b >= 1e9 else f"{b / 1e6:.1f} MB" if b >= 1e6 else f"{b / 1e3:.0f} KB"


# --- home DNS (dnsmasq log in this container) -------------------------------------------------------

_Q = re.compile(r"^(\w{3}\s+\d+ \d\d:\d\d:\d\d) dnsmasq\[\d+\]: (?:\d+ )?(?:[\d.:a-f]+/\d+ )?query\[(\w+)\] (\S+) from (\S+)")
_B = re.compile(r"(?:config|/\S+) (\S+) is (?:0\.0\.0\.0|NXDOMAIN)")


def ingest_dns() -> int:
    """Read new lines of the dnsmasq query log into the database (called every minute by the monitor)."""
    if not DNS_LOG.exists():
        return 0
    with _DB() as conn:
        st = DNS_LOG.stat()
        pos = json.loads(db.kv_get(conn, "net.dnspos") or "{}")
        start = pos.get("at", 0) if pos.get("ino") == st.st_ino and pos.get("at", 0) <= st.st_size else 0
        rows, blocked = [], set()
        with DNS_LOG.open("r", errors="replace") as f:
            f.seek(start)
            year = time.localtime().tm_year
            for line in f:
                m = _Q.match(line)
                if m:
                    try:
                        ts = time.mktime(time.strptime(f"{year} {m.group(1)}", "%Y %b %d %H:%M:%S"))
                    except ValueError:
                        ts = time.time()
                    dom = m.group(3).lower().rstrip(".")
                    if dom.endswith((".arpa", ".local", ".lan")) or m.group(2) in ("PTR", "SRV"):
                        continue
                    rows.append((ts, m.group(4), dom, m.group(2)))
                else:
                    b = _B.search(line)
                    if b:
                        blocked.add(b.group(1).lower())
            end = f.tell()
        conn.executemany("INSERT INTO dns (t, client, domain, qtype) VALUES (?, ?, ?, ?)", rows)
        if blocked:
            conn.execute(f"UPDATE dns SET blocked = 1 WHERE t >= ? AND domain IN ({','.join('?' * len(blocked))})",
                         (time.time() - 600, *blocked))
        conn.execute("DELETE FROM dns WHERE t < ?", (time.time() - 14 * 86400,))
        db.kv_set(conn, "net.dnspos", json.dumps({"ino": st.st_ino, "at": end}))
    return len(rows)


# --- tools ----------------------------------------------------------------------------------------

@tool("network_overview",
      "Summary of the network: traffic of the server, each container and Tailscale; who talked to whom the most; "
      "busiest HTTPS sites; devices online; most looked-up domains by home devices; files moved; blocked addresses.",
      obj({"minutes": MINUTES}), domain="network")
def network_overview(minutes: int = 60) -> dict:
    m = _mins(minutes)
    o = net("overview", m)
    lab = labels()
    cts = {f"ct{c['vmid']}": c["name"] for c in json.loads(_kv("net.ctips") or "[]")}
    names = {"nic0": t("server (network port)", "السيرفر (منفذ الشبكة)"), "tailscale0": "Tailscale"}
    o["interfaces"] = [{**i, "name": cts.get(i["iface"]) or names.get(i["iface"], i["iface"]),
                        "in": _mb(i["rx"]), "out": _mb(i["tx"])} for i in o.get("interfaces", [])]
    o["top_pairs"] = [{"from": _where(p["src"], lab), "to": _where(p["dst"], lab), "src": p["src"], "dst": p["dst"],
                       "bytes": p["bytes"], "size": _mb(p["bytes"])} for p in o.get("top_pairs", [])]
    with _DB() as conn:
        t0 = time.time() - m * 60
        o["dns_top"] = [dict(r) for r in conn.execute(
            "SELECT domain, COUNT(*) n FROM dns WHERE t >= ? GROUP BY domain ORDER BY n DESC LIMIT 15", (t0,)).fetchall()]
        o["dns_clients"] = [{"client": r["client"], "name": _where(r["client"], lab), "n": r["n"]} for r in conn.execute(
            "SELECT client, COUNT(*) n FROM dns WHERE t >= ? GROUP BY client ORDER BY n DESC LIMIT 15", (t0,)).fetchall()]
        o["dns_lookups"] = conn.execute("SELECT COUNT(*) FROM dns WHERE t >= ?", (t0,)).fetchone()[0]
        o["dns_active"] = DNS_LOG.exists() and time.time() - DNS_LOG.stat().st_mtime < 3600
    return o


def _kv(key: str) -> str | None:
    with _DB() as conn:
        return db.kv_get(conn, key)


@tool("network_devices",
      "Every device seen on the home network: IP, MAC, maker, name the owner gave it, online now or when last seen.",
      domain="network")
def network_devices() -> list[dict]:
    devs = net("devices") or []
    with _DB() as conn:
        db.kv_set(conn, "net.devices", json.dumps(devs))
        names = {r["mac"]: dict(r) for r in conn.execute("SELECT * FROM net_names").fetchall()}
    now = time.time()
    return [{"mac": d["mac"], "ip": d["ip"], "vendor": d.get("vendor") or "",
             "hostname": d.get("hostname") or "", "name": (names.get(d["mac"]) or {}).get("name") or "",
             "trusted": bool((names.get(d["mac"]) or {}).get("trusted")),
             "private_mac": d["mac"][1] in "26ae", "online": now - d["last_seen"] < 600,
             "first_seen": d["first_seen"], "last_seen": d["last_seen"]} for d in devs]


@tool("name_device", "Give a device on the network a name (e.g. \"Ahmed's phone\") and mark it as known/trusted.",
      obj({"mac": {"type": "string"}, "name": {"type": "string"}, "trusted": {"type": "boolean"}}, ["mac", "name"]),
      tier=Tier.REVERSIBLE, domain="network")
def name_device(mac: str, name: str, trusted: bool = True) -> dict:
    mac = mac.strip().lower()
    if not re.fullmatch(r"[0-9a-f]{2}(:[0-9a-f]{2}){5}", mac):
        raise ValueError("bad MAC address")
    with _DB() as conn:
        conn.execute("INSERT INTO net_names (mac, name, trusted) VALUES (?, ?, ?) ON CONFLICT(mac) DO UPDATE SET name = excluded.name, trusted = excluded.trusted",
                     (mac, name.strip()[:60], int(bool(trusted))))
    return {"ok": True, "mac": mac, "name": name}


@tool("network_traffic", "Bytes between pairs of addresses on the server's network port and Tailscale.",
      obj({"minutes": MINUTES, "ip": IP}), domain="network")
def network_traffic(minutes: int = 60, ip: str = "") -> list[dict]:
    lab = labels()
    return [{"from": _where(r["src"], lab), "to": _where(r["dst"], lab), "src": r["src"], "dst": r["dst"],
             "size": _mb(r["bytes"]), "bytes": r["bytes"], "packets": r["packets"]}
            for r in net("traffic", _mins(minutes), _ip(ip)) or []]


@tool("network_connections",
      "New connections (who opened a connection to what address and port), grouped, most frequent first.",
      obj({"minutes": MINUTES, "ip": IP}), domain="network")
def network_connections(minutes: int = 60, ip: str = "") -> list[dict]:
    lab = labels()
    return [{"from": _where(r["src"], lab), "to": _where(r["dst"], lab), "src": r["src"], "dst": r["dst"],
             "port": r["port"], "count": r["n"], "last": time.strftime("%H:%M", time.localtime(r["last"]))}
            for r in net("conns", _mins(minutes), _ip(ip)) or []]


@tool("network_sites", "HTTPS sites (from the TLS handshake) contacted by the server, its containers or its users.",
      obj({"minutes": MINUTES, "ip": IP}), domain="network")
def network_sites(minutes: int = 60, ip: str = "") -> list[dict]:
    lab = labels()
    return [{"who": _where(r["src"], lab), "ip": r["src"], "site": r["name"], "count": r["n"]}
            for r in net("sites", _mins(minutes), _ip(ip)) or []]


@tool("dns_lookups",
      "Domains looked up through the home DNS (every device that uses it): which sites each device visits. "
      "Filter by device IP and/or part of a domain.",
      obj({"minutes": MINUTES, "client": {"type": "string", "description": "device IP (optional)"},
           "domain": {"type": "string", "description": "part of a domain name (optional)"}}), domain="network")
def dns_lookups(minutes: int = 60, client: str = "", domain: str = "") -> dict:
    lab = labels()
    q, args = "SELECT client, domain, COUNT(*) n, MAX(t) last, MAX(blocked) blocked FROM dns WHERE t >= ?", [time.time() - _mins(minutes) * 60]
    if client:
        q += " AND client = ?"; args.append(_ip(client))
    if domain:
        q += " AND domain LIKE ?"; args.append(f"%{domain.strip().lower()}%")
    q += " GROUP BY client, domain ORDER BY n DESC LIMIT 120"
    with _DB() as conn:
        rows = [dict(r) for r in conn.execute(q, args).fetchall()]
    # in use = a home device (not the server or a container) asked it something in the last day
    with _DB() as conn:
        mine = OWN | {c["ip"] for c in json.loads(db.kv_get(conn, "net.ctips") or "[]")}
        seen = {r[0] for r in conn.execute("SELECT DISTINCT client FROM dns WHERE t > ?", (time.time() - 86400,)).fetchall()}
    active = bool(seen - mine)
    return {"dns_in_use": active,
            "note": "" if active else t("No device uses the home DNS yet: set the router's DHCP DNS to 192.168.100.53.",
                                        "لا يوجد جهاز يستخدم DNS المنزل بعد: اضبط DNS في DHCP الراوتر على 192.168.100.53."),
            "lookups": [{"device": _where(r["client"], lab), "ip": r["client"], "domain": r["domain"], "count": r["n"],
                         "last": time.strftime("%m-%d %H:%M", time.localtime(r["last"])), "blocked": bool(r["blocked"])} for r in rows]}


@tool("file_transfers",
      "Files moved over the network that could be seen: uploads/downloads in plain HTTP (including your apps on "
      "the LAN), FTP, and files opened over SMB. HTTPS contents are encrypted and can't be seen.",
      obj({"minutes": {"type": "integer", "description": "how far back (default 1440 = a day)"}, "ip": IP}), domain="network")
def file_transfers(minutes: int = 1440, ip: str = "") -> list[dict]:
    lab = labels()
    return [{"time": time.strftime("%m-%d %H:%M", time.localtime(r["t"])), "direction": r["direction"], "protocol": r["proto"],
             "file": r["name"], "size": _mb(r["size"]) if r["size"] else "?", "who": _where(r["client"], lab), "client": r["client"],
             "server": _where(r["server"], lab), "detail": r["detail"]}
            for r in net("files", _mins(minutes, 1440), _ip(ip)) or []]


@tool("web_requests", "Plain-HTTP requests and responses seen on the network (method, host, path, status, type, size).",
      obj({"minutes": MINUTES, "ip": IP}), domain="network")
def web_requests(minutes: int = 60, ip: str = "") -> list[dict]:
    lab = labels()
    return [{"time": time.strftime("%H:%M:%S", time.localtime(r["t"])), "client": _where(r["client"], lab),
             "server": _where(r["server"], lab), "method": r["method"], "url": f"{r['host'] or ''}{r['uri'] or ''}",
             "status": r["status"], "type": r["ctype"], "size": r["size"]}
            for r in net("http", _mins(minutes), _ip(ip)) or []
            if not (r["server"] == "192.168.100.53" and (r["uri"] or "").startswith("/api/"))]   # Lezrag's own API (the app)


@tool("security_events", "Port scans, failed logins (SSH, Proxmox) and unusually big transfers right now.",
      domain="network")
def security_events() -> dict:
    lab = labels()
    w = net("watch") or {}
    return {"port_scans": [{**s, "who": _where(s["src"], lab)} for s in w.get("scans", [])],
            "failed_logins": [{**a, "who": _where(a["ip"], lab)} for a in w.get("auth", [])],
            "big_transfers": [{"from": _where(x["src"], lab), "to": _where(x["dst"], lab), "size": _mb(x["bytes"])} for x in w.get("transfers", [])]}


WAN_LOSS, WAN_CLEAR = 5.0, 2.0      # % loss to the internet over 10 minutes: alert at 5, clear under 2


def _wan_where(r: dict) -> tuple[str, str]:
    """Where the loss starts, from the loss at each step of the path."""
    router = (r.get("router") or {}).get("loss_pct") or 0
    isp = (r.get("isp") or {}).get("loss_pct")
    inet = (r.get("internet") or {}).get("loss_pct") or 0
    if router >= max(2.0, inet * 0.5):
        return ("inside the home: between the server and the router (cable, Wi-Fi or the router itself)",
                "داخل البيت: بين السيرفر والراوتر (الكابل أو الواي فاي أو الراوتر نفسه)")
    if isp is not None and isp >= max(2.0, inet * 0.5):
        return ("at the internet provider: loss starts at its first gateway, right after the router",
                "عند مزوّد الإنترنت: الفقد يبدأ من أول بوابة له بعد الراوتر مباشرة")
    return ("beyond the provider's gateway (the provider's network or the wider internet)",
            "بعد بوابة المزوّد (شبكة المزوّد أو الإنترنت الأوسع)")


@tool("internet_quality",
      "Quality of the home internet line, measured every minute from the server: packet loss and latency to the "
      "router, to the provider's first gateway and to the internet (1.1.1.1, 8.8.8.8), and where a fault starts.",
      obj({"minutes": {"type": "integer", "description": "default 60, up to 20160"}}), domain="network")
def internet_quality(minutes: int = 60, ip: str = "") -> dict:
    r = net("wan", _mins(minutes)) or {}
    roles = r.get("roles", {})
    inet = (roles.get("internet") or {}).get("loss_pct")
    lab = {"router": t("router", "الراوتر"), "isp": t("provider gateway", "بوابة المزوّد"), "internet": t("internet", "الإنترنت")}
    r["summary"] = [{"step": lab[k], **v} for k, v in roles.items()]
    if inet is None:
        r["verdict"] = t("No measurements yet (one a minute).", "لا قياسات بعد (قياس كل دقيقة).")
    elif inet < WAN_CLEAR:
        r["verdict"] = t(f"The line is fine: {inet}% loss.", f"الخط سليم: فقد {inet}%.")
    else:
        where = _wan_where(roles)
        r["verdict"] = t(f"{inet}% of packets lost to the internet; the fault is {where[0]}.",
                         f"يُفقد {inet}% من الحزم نحو الإنترنت؛ الخلل {where[1]}.")
    return r


def _wan_notice() -> None:
    """Internet line quality as a notice only: one notification when the line turns bad, goes down or recovers.
    Not an alert: it doesn't count as a fault of the server or its services."""
    r = (net("wan", 10) or {}).get("roles", {})
    inet = r.get("internet") or {}
    loss = inet.get("loss_pct")
    if loss is None:
        return
    pts = [p for p in ((net("wan", 3) or {}).get("points") or []) if p["role"] == "internet"]
    by_t: dict = {}
    for p in pts:
        a = by_t.setdefault(p["t"], [0, 0]); a[0] += p["sent"]; a[1] += p["lost"]
    last = [by_t[k] for k in sorted(by_t)[-2:]]
    down = len(last) == 2 and all(s and l == s for s, l in last)
    with _DB() as conn:
        was = db.kv_get(conn, "net.wan.state") or "ok"
        bad = loss >= WAN_LOSS or (was == "bad" and loss >= WAN_CLEAR)
        now = "down" if down else "bad" if bad else "ok"
        if now == was:
            return
        db.kv_set(conn, "net.wan.state", now)
        where = _wan_where(r)
        if now == "down":
            msg = t(f"The internet is down (no answer for 2 minutes); the fault is {where[0]}",
                    f"الإنترنت مقطوع (لا رد منذ دقيقتين)؛ الخلل {where[1]}")
        elif now == "bad":
            msg = t(f"Unstable internet: {loss}% of packets lost in 10 minutes; the fault is {where[0]}",
                    f"الإنترنت غير مستقر: فُقد {loss}% من الحزم خلال 10 دقائق؛ الخلل {where[1]}")
        else:
            msg = t(f"The internet line is back to normal ({loss}% loss)", f"عاد خط الإنترنت طبيعياً (فقد {loss}%)")
        db.event(conn, "network", msg, "net.wan")
    notify.send(t("🌐 Lezrag: internet line", "🌐 لزرگ: خط الإنترنت"), msg, "default", ["globe_with_meridians"])


@tool("start_capture",
      "Record the raw packets on the server's network port for some seconds (optionally only one IP and/or port), "
      "to investigate. Read it afterwards with capture_report.",
      obj({"seconds": {"type": "integer", "description": "5-600, default 60"}, "ip": IP,
           "port": {"type": "integer", "description": "only this port (optional)"}}),
      tier=Tier.REVERSIBLE, domain="network")
def start_capture(seconds: int = 60, ip: str = "", port: int | None = None) -> dict:
    return net("capture", max(5, min(int(seconds or 60), 600)), _ip(ip) or "", str(int(port)) if port else "")


@tool("list_captures", "Packet captures taken so far (newest first).", domain="network")
def list_captures() -> list[dict]:
    return net("captures") or []


@tool("capture_report",
      "Analyse a packet capture: conversations, protocols, HTTPS sites, and the files that could be pulled out "
      "of it (plain HTTP, SMB, FTP, TFTP, email), with type, size and SHA-256.",
      obj({"name": {"type": "string", "description": "capture name from list_captures"}}, ["name"]), domain="network")
def capture_report(name: str) -> dict:
    if not re.fullmatch(r"cap-\d{8}-\d{6}\.pcap", name or ""):
        raise ValueError("bad capture name")
    return net("capture-report", name, timeout=400)


@tool("blocked_addresses", "IP addresses blocked on the server, and domains blocked in the home DNS.", domain="network")
def blocked_addresses() -> dict:
    doms = sorted({l.split()[1] for l in BLOCK_FILE.read_text().splitlines() if l.strip() and not l.startswith("#")}) if BLOCK_FILE.exists() else []
    return {"ips": net("blocked") or [], "domains": doms}


@tool("block_ip",
      "Block an IP address (or a range like 1.2.3.0/24) from reaching the server and its containers. "
      "The router, the server and the containers can't be blocked. Needs the owner's approval.",
      obj({"ip": {"type": "string"}, "reason": {"type": "string"}}, ["ip", "reason"]),
      tier=Tier.DESTRUCTIVE, domain="network")
def block_ip(ip: str, reason: str = "") -> dict:
    ip = ip.strip()
    ipaddress.ip_network(ip, strict=False)
    with _DB() as conn:
        db.event(conn, "action", t(f"Blocked {ip}: {reason}", f"حُظر {ip}: {reason}"), f"net.block.{ip}")
    return net("block", ip)


@tool("unblock_ip", "Remove an IP address from the block list.", obj({"ip": {"type": "string"}}, ["ip"]),
      tier=Tier.REVERSIBLE, domain="network")
def unblock_ip(ip: str) -> dict:
    ip = ip.strip()
    ipaddress.ip_network(ip, strict=False)
    return net("unblock", ip)


_DOMAIN = re.compile(r"^(?=.{3,253}$)([a-z0-9-]{1,63}\.)+[a-z]{2,63}$")


def _write_blocks(domains: set[str]) -> None:
    BLOCK_DIR.mkdir(parents=True, exist_ok=True)
    lines = ["# domains blocked by Lezrag (dnsmasq reads this folder by itself)"]
    for d in sorted(domains):
        lines += [f"0.0.0.0 {d}", f"0.0.0.0 www.{d}" if not d.startswith("www.") else ""]
    tmp = BLOCK_FILE.with_suffix(".tmp")
    tmp.write_text("\n".join(l for l in lines if l) + "\n")
    tmp.chmod(0o644)
    tmp.replace(BLOCK_FILE)


def _blocked_domains() -> set[str]:
    if not BLOCK_FILE.exists():
        return set()
    return {l.split()[1] for l in BLOCK_FILE.read_text().splitlines() if l.strip() and not l.startswith("#") and not l.split()[1].startswith("www.")}


@tool("block_domain", "Block a domain for every device that uses the home DNS. Needs the owner's approval.",
      obj({"domain": {"type": "string"}, "reason": {"type": "string"}}, ["domain"]), tier=Tier.DESTRUCTIVE, domain="network")
def block_domain(domain: str, reason: str = "") -> dict:
    d = domain.strip().lower().removeprefix("https://").removeprefix("http://").split("/")[0].removeprefix("www.")
    if not _DOMAIN.match(d):
        raise ValueError(f"not a domain: {domain}")
    _write_blocks(_blocked_domains() | {d})
    with _DB() as conn:
        db.event(conn, "action", t(f"Blocked the domain {d}: {reason}", f"حُظر النطاق {d}: {reason}"), f"net.dns.{d}")
    return {"blocked": d}


@tool("unblock_domain", "Remove a domain from the home DNS block list.", obj({"domain": {"type": "string"}}, ["domain"]),
      tier=Tier.REVERSIBLE, domain="network")
def unblock_domain(domain: str) -> dict:
    d = domain.strip().lower().removeprefix("www.")
    cur = _blocked_domains()
    if d not in cur:
        raise ValueError(f"{d} is not blocked")
    _write_blocks(cur - {d})
    return {"unblocked": d}


# --- the monitor's per-minute checks --------------------------------------------------------------

OWN = {"192.168.100.42", "192.168.100.53", "192.168.100.1"}


def checks() -> list:
    """Security findings for the monitor, plus new-device notices. Never raises."""
    from .monitor import Finding
    out: list = []
    try:
        ingest_dns()
    except Exception as exc:
        print(f"dns ingest: {exc}")
    try:
        w = net("watch") or {}
    except Exception as exc:
        print(f"net watch: {exc}")
        return out
    lab = labels()
    firing: set[str] = set()
    for s in w.get("scans", []):
        if s["src"] in OWN:
            continue
        key = f"net.scan.{s['src']}"
        firing.add(key)
        local = ipaddress.ip_address(s["src"]).is_private
        out.append(Finding(key, True, t(f"Port scan from {_where(s['src'], lab)}: {s['ports']} ports on {s['hosts']} addresses in 5 minutes",
                                        f"مسح منافذ من {_where(s['src'], lab)}: {s['ports']} منفذاً على {s['hosts']} عنواناً خلال 5 دقائق"),
                           severity="urgent" if local else "high", diagnose=False))
    for a in w.get("auth", []):
        if a["fails"] < 10:
            continue
        key = f"net.auth.{a['ip']}"
        firing.add(key)
        out.append(Finding(key, True, t(f"{a['fails']} failed logins in 10 minutes from {_where(a['ip'], lab)}",
                                        f"{a['fails']} محاولة دخول فاشلة خلال 10 دقائق من {_where(a['ip'], lab)}"),
                           severity="urgent" if a["fails"] >= 30 else "high"))
    for x in w.get("transfers", []):
        try:
            outbound = ipaddress.ip_address(x["src"]).is_private and not ipaddress.ip_address(x["dst"]).is_private
        except ValueError:
            continue
        if not outbound:
            continue
        key = f"net.upload.{x['src']}"
        firing.add(key)
        out.append(Finding(key, True, t(f"Big upload: {_where(x['src'], lab)} sent {_mb(x['bytes'])} to {_where(x['dst'], lab)} in 10 minutes",
                                        f"رفع كبير: {_where(x['src'], lab)} أرسل {_mb(x['bytes'])} إلى {_where(x['dst'], lab)} خلال 10 دقائق"),
                           severity="high"))
    with _DB() as conn:
        prev = set(json.loads(db.kv_get(conn, "net.firing") or "[]"))
        db.kv_set(conn, "net.firing", json.dumps(sorted(firing)))
    out += [Finding(k, False, "") for k in prev - firing]
    try:
        _wan_notice()
    except Exception as exc:
        print(f"wan: {exc}")
    try:
        _new_devices()
    except Exception as exc:
        print(f"devices: {exc}")
    return out


def _new_devices() -> None:
    with _DB() as conn:
        last = float(db.kv_get(conn, "net.devices.at") or 0)
    if time.time() - last < 240:
        return
    devs = network_devices()           # also refreshes the cached list
    with _DB() as conn:
        db.kv_set(conn, "net.devices.at", str(time.time()))
        known = db.kv_get(conn, "net.known")
        seen = set(json.loads(known)) if known else None
        macs = {d["mac"] for d in devs}
        if seen is None:                # first run: everything already here is known
            db.kv_set(conn, "net.known", json.dumps(sorted(macs)))
            return
        new = [d for d in devs if d["mac"] not in seen]
        for d in new:
            who = d["vendor"] if d["vendor"] and not d["vendor"].startswith("(") else (t("a phone or laptop (private address)", "هاتف أو حاسوب (عنوان خاص)") if d["private_mac"] else t("unknown maker", "صانع غير معروف"))
            msg = t(f"New device on the network: {d['ip']} ({who}), MAC {d['mac']}", f"جهاز جديد على الشبكة: {d['ip']} ({who})، MAC {d['mac']}")
            db.event(conn, "network", msg, f"net.device.{d['mac']}")
            notify.send(t("📶 Lezrag: new device", "📶 لزرگ: جهاز جديد"), msg, "high", ["signal_strength"])
        if new:
            db.kv_set(conn, "net.known", json.dumps(sorted(seen | macs)))
