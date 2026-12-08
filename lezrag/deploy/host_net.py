#!/usr/bin/env python3
"""lezrag-net: network monitoring on the Proxmox HOST, for Lezrag.

Installed as /usr/local/sbin/lezrag-net. `lezrag-net daemon` runs as a service (lezrag-netd); every other
sub-command prints JSON and is what Lezrag reads through jarvis-host-helper.

What it watches (the host sees the server's own traffic; other home devices are covered by DNS in CT 202):
  * nic0 (the physical port: everything between the server, its containers and the world) and tailscale0
  * byte counts per pair of addresses        <- pmacctd (memory plugin), flushed every minute
  * new TCP connections, HTTPS site names (SNI), plain HTTP requests/responses,
    file transfers seen in plain HTTP / FTP / SMB                            <- one tshark process
  * bytes per container and per interface    <- kernel counters of veth<vmid>i0 / nic0 / tailscale0
  * devices on the home network              <- arp-scan every 2 minutes
  * failed logins (SSH, Proxmox web)         <- the journal
It can also record raw packets on demand (capture / capture-report) and block addresses (block / unblock),
which Lezrag only does after the owner approves.

Standard library only (the host's python3).
"""
from __future__ import annotations

import hashlib
import ipaddress
import json
import os
import re
import shutil
import signal
import socket
import sqlite3
import subprocess
import sys
import threading
import time
from pathlib import Path

HOME = Path("/var/lib/lezrag-net")
DB = HOME / "net.db"
CAPS = HOME / "captures"
BLOCKED = HOME / "blocked.json"
PIPE = "/run/lezrag-pmacct.pipe"
IFACES = ["nic0", "tailscale0"]
BRIDGE = "vmbr0"
CAP_LIMIT = 2 * 1024 ** 3                  # all captures together
FILE_MIN = 100_000                         # a response/upload this big counts as a file transfer
PLAIN_PORTS = "tcp port 80 or tcp port 21 or tcp port 445 or tcp port 3000 or tcp portrange 8000-8099 or tcp port 9000 or tcp port 9001"
BPF = ("(tcp[tcpflags] & (tcp-syn|tcp-ack) == tcp-syn) or "
       "(tcp[((tcp[12:1] & 0xf0) >> 2):1] = 0x16) or (" + PLAIN_PORTS + ")")
FIELDS = ["frame.time_epoch", "frame.number", "ip.src", "ip.dst", "tcp.srcport", "tcp.dstport", "tcp.flags.syn", "tcp.flags.ack",
          "tls.handshake.extensions_server_name", "http.request.method", "http.host", "http.request.uri",
          "http.response.code", "http.content_type", "http.content_length_header", "http.request_in",
          "mime_multipart.header.content-disposition", "ftp.request.command", "ftp.request.arg", "smb2.cmd", "smb2.filename"]

SCHEMA = """
CREATE TABLE IF NOT EXISTS traffic (t INTEGER, src TEXT, dst TEXT, bytes INTEGER, packets INTEGER);
CREATE INDEX IF NOT EXISTS traffic_t ON traffic(t);
CREATE TABLE IF NOT EXISTS conns (t REAL, src TEXT, dst TEXT, port INTEGER);
CREATE INDEX IF NOT EXISTS conns_t ON conns(t);
CREATE TABLE IF NOT EXISTS sni (t REAL, src TEXT, dst TEXT, name TEXT);
CREATE INDEX IF NOT EXISTS sni_t ON sni(t);
CREATE TABLE IF NOT EXISTS http (t REAL, client TEXT, server TEXT, method TEXT, host TEXT, uri TEXT, status INTEGER, ctype TEXT, size INTEGER);
CREATE INDEX IF NOT EXISTS http_t ON http(t);
CREATE TABLE IF NOT EXISTS files (t REAL, proto TEXT, direction TEXT, client TEXT, server TEXT, name TEXT, size INTEGER, detail TEXT);
CREATE INDEX IF NOT EXISTS files_t ON files(t);
CREATE TABLE IF NOT EXISTS ifstats (t INTEGER, iface TEXT, rx INTEGER, tx INTEGER);
CREATE INDEX IF NOT EXISTS ifstats_t ON ifstats(t);
CREATE TABLE IF NOT EXISTS wan (t INTEGER, target TEXT, role TEXT, sent INTEGER, lost INTEGER, avg_ms REAL, max_ms REAL);
CREATE INDEX IF NOT EXISTS wan_t ON wan (t);
CREATE TABLE IF NOT EXISTS devices (mac TEXT PRIMARY KEY, ip TEXT, vendor TEXT, hostname TEXT, first_seen REAL, last_seen REAL);
"""
KEEP_DAYS = {"wan": 14, "traffic": 7, "conns": 3, "sni": 14, "http": 14, "files": 30, "ifstats": 14}


def db() -> sqlite3.Connection:
    c = sqlite3.connect(DB, timeout=60)
    c.row_factory = sqlite3.Row
    c.execute("PRAGMA journal_mode=WAL")
    c.executescript(SCHEMA)
    return c


def out(obj) -> None:
    print(json.dumps(obj, ensure_ascii=False, default=str))


def since(minutes: int) -> float:
    return time.time() - max(1, min(int(minutes), 60 * 24 * 14)) * 60


def valid_ip(s: str) -> str:
    try:
        return str(ipaddress.ip_network(s, strict=False)) if "/" in s else str(ipaddress.ip_address(s))
    except ValueError:
        sys.exit(f"not an IP address: {s}")


# --- the daemon ------------------------------------------------------------------------------

class Tshark(threading.Thread):
    """Reads one long-running tshark and stores connections, site names, HTTP and file transfers."""

    def __init__(self):
        super().__init__(daemon=True)
        self.proc: subprocess.Popen | None = None
        self.requests: dict[str, tuple] = {}          # frame number -> (method, host, uri, client, server)

    def run(self):
        while True:
            started = time.time()
            try:
                self.read()
            except Exception as exc:                  # keep going whatever happens
                print(f"tshark reader: {exc}", file=sys.stderr, flush=True)
            time.sleep(5 if time.time() - started > 60 else 30)

    def read(self):
        cmd = ["tshark", "-n", "-l", "-Q", "-M", "200000", "-a", "duration:3600", "-f", BPF,
               "-Y", "(tcp.flags.syn==1 && tcp.flags.ack==0) || tls.handshake.type==1 || http.request || http.response || ftp.request || smb2.filename",
               "-T", "fields", "-E", "separator=\t", "-E", "occurrence=f"]
        for i in IFACES:
            if Path(f"/sys/class/net/{i}").exists():
                cmd += ["-i", i]
        for f in FIELDS:
            cmd += ["-e", f]
        self.proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, bufsize=1)
        c = db()
        c.isolation_level = None            # autocommit: never hold the write lock between packets
        for line in self.proc.stdout:
            v = dict(zip(FIELDS, line.rstrip("\n").split("\t")))
            try:
                self.handle(c, v)
            except (ValueError, sqlite3.Error):
                continue
        c.close()

    def handle(self, c, v):
        t = float(v["frame.time_epoch"] or time.time())
        src, dst = v["ip.src"], v["ip.dst"]
        if not src:
            return
        if v["tcp.flags.syn"] in ("1", "True") and v["tcp.flags.ack"] in ("0", "False"):
            c.execute("INSERT INTO conns VALUES (?,?,?,?)", (t, src, dst, int(v["tcp.dstport"] or 0)))
        if v["tls.handshake.extensions_server_name"]:
            c.execute("INSERT INTO sni VALUES (?,?,?,?)", (t, src, dst, v["tls.handshake.extensions_server_name"][:200]))
        if v["http.request.method"]:
            m, host, uri = v["http.request.method"], v["http.host"][:200], v["http.request.uri"][:500]
            self.requests[v["frame.number"]] = (m, host, uri, src, dst)
            if len(self.requests) > 5000:
                for k in list(self.requests)[:2500]:
                    del self.requests[k]
            size = int(v["http.content_length_header"] or 0)
            c.execute("INSERT INTO http VALUES (?,?,?,?,?,?,?,?,?)", (t, src, dst, m, host, uri, None, None, size or None))
            disp = v["mime_multipart.header.content-disposition"]
            fname = re.search(r'filename="?([^";]+)', disp or "")
            if m in ("POST", "PUT") and (size >= FILE_MIN or fname):
                name = fname.group(1) if fname else (uri.split("?")[0].rstrip("/").rsplit("/", 1)[-1] or uri)
                c.execute("INSERT INTO files VALUES (?,?,?,?,?,?,?,?)", (t, "http", "upload", src, dst, name[:300], size or None, f"{m} {host}{uri}"[:500]))
        if v["http.response.code"]:
            req = self.requests.pop(v["http.request_in"], None)
            size = int(v["http.content_length_header"] or 0)
            ctype = (v["http.content_type"] or "").split(";")[0][:80]
            m, host, uri = (req[0], req[1], req[2]) if req else ("", "", "")
            c.execute("INSERT INTO http VALUES (?,?,?,?,?,?,?,?,?)", (t, dst, src, m, host, uri, int(v["http.response.code"]), ctype, size or None))
            page = ctype in ("text/html", "application/json", "text/css", "application/javascript", "text/javascript")
            if size >= FILE_MIN and not page and m in ("GET", ""):
                name = uri.split("?")[0].rstrip("/").rsplit("/", 1)[-1] or uri or "?"
                c.execute("INSERT INTO files VALUES (?,?,?,?,?,?,?,?)", (t, "http", "download", dst, src, name[:300], size, f"{host}{uri} ({ctype})"[:500]))
        if v["ftp.request.command"] in ("RETR", "STOR", "APPE") and v["ftp.request.arg"]:
            c.execute("INSERT INTO files VALUES (?,?,?,?,?,?,?,?)", (t, "ftp", "download" if v["ftp.request.command"] == "RETR" else "upload",
                                                                     src, dst, v["ftp.request.arg"][:300], None, v["ftp.request.command"]))
        if v["smb2.filename"] and v["smb2.cmd"] == "5":          # CREATE = open a file
            name = v["smb2.filename"]
            if name and not name.endswith(("\\", "srvsvc", "wkssvc", "lsarpc")):
                c.execute("INSERT INTO files VALUES (?,?,?,?,?,?,?,?)", (t, "smb", "open", src, dst, name[:300], None, "SMB open"))


def pmacct_flush(c) -> None:
    try:
        r = subprocess.run(["pmacct", "-p", PIPE, "-s", "-O", "json", "-e"], capture_output=True, text=True, timeout=20)
    except (OSError, subprocess.TimeoutExpired):
        return
    minute = int(time.time() // 60 * 60)
    rows = []
    for line in r.stdout.splitlines():
        try:
            e = json.loads(line)
        except ValueError:
            continue
        if e.get("bytes"):
            rows.append((minute, e.get("ip_src", ""), e.get("ip_dst", ""), int(e["bytes"]), int(e.get("packets", 0))))
    c.executemany("INSERT INTO traffic VALUES (?,?,?,?,?)", rows)


_last_if: dict[str, tuple[int, int]] = {}


def ifstats(c) -> None:
    minute = int(time.time() // 60 * 60)
    for p in Path("/sys/class/net").iterdir():
        n = p.name
        if not (n in IFACES or re.fullmatch(r"veth\d+i0", n)):
            continue
        try:
            rx = int((p / "statistics/rx_bytes").read_text()); tx = int((p / "statistics/tx_bytes").read_text())
        except OSError:
            continue
        prev = _last_if.get(n)
        _last_if[n] = (rx, tx)
        if prev and rx >= prev[0] and tx >= prev[1]:
            # a container's veth: host side rx = what the container sent; store from the container's point of view
            if n.startswith("veth"):
                c.execute("INSERT INTO ifstats VALUES (?,?,?,?)", (minute, "ct" + n[4:-2], tx - prev[1], rx - prev[0]))
            else:
                c.execute("INSERT INTO ifstats VALUES (?,?,?,?)", (minute, n, rx - prev[0], tx - prev[1]))


def scan_devices(c) -> None:
    now = time.time()
    found: dict[str, tuple[str, str]] = {}
    try:
        r = subprocess.run(["arp-scan", "--localnet", "-I", BRIDGE, "--plain", "-x", "-g", "-r", "2"],
                           capture_output=True, text=True, timeout=60)
        for line in r.stdout.splitlines():
            p = line.split("\t")
            if len(p) >= 2:
                found[p[1].lower()] = (p[0], p[2] if len(p) > 2 else "")
    except (OSError, subprocess.TimeoutExpired):
        pass
    try:     # devices that answered recently but not to the scan (phones asleep)
        for line in subprocess.run(["ip", "neigh", "show", "dev", BRIDGE], capture_output=True, text=True).stdout.splitlines():
            m = re.match(r"(\d+\.\d+\.\d+\.\d+) lladdr ([0-9a-f:]{17}) (REACHABLE|DELAY|PROBE)", line)
            if m and m.group(2) not in found:
                found[m.group(2)] = (m.group(1), "")
    except OSError:
        pass
    known = {r["mac"] for r in c.execute("SELECT mac FROM devices").fetchall()}
    c.commit()
    names: dict[str, str] = {}
    for mac, (ip, _) in found.items():
        if mac not in known:
            try:
                socket.setdefaulttimeout(2)
                names[mac] = socket.gethostbyaddr(ip)[0]
            except OSError:
                names[mac] = ""
            finally:
                socket.setdefaulttimeout(None)
    for mac, (ip, vendor) in found.items():
        if mac not in known:
            c.execute("INSERT INTO devices VALUES (?,?,?,?,?,?)", (mac, ip, vendor, names.get(mac, ""), now, now))
        else:
            c.execute("UPDATE devices SET ip = ?, last_seen = ?, vendor = CASE WHEN ? != '' THEN ? ELSE vendor END WHERE mac = ?",
                      (ip, now, vendor, vendor, mac))


# --- internet line quality -------------------------------------------------------------------------
# Each minute, 20 pings over 10 s to: the router, the provider's first gateway (found by traceroute), and two
# public addresses. Where loss starts tells where the fault is: the home network, the provider's line, or beyond.

class Wan(threading.Thread):
    PUBLIC = ("1.1.1.1", "8.8.8.8")

    def __init__(self):
        super().__init__(daemon=True)
        self.isp: str | None = None
        self.isp_at = 0.0

    def router(self) -> str | None:
        m = re.search(r"default via (\S+)", subprocess.run(["ip", "-4", "route", "show", "default"],
                                                           capture_output=True, text=True).stdout)
        return m.group(1) if m else None

    def find_isp(self, router: str | None) -> None:
        """First hop after the router (hourly): the provider's gateway."""
        try:
            r = subprocess.run(["traceroute", "-n", "-m", "4", "-q", "1", "-w", "1", self.PUBLIC[0]],
                               capture_output=True, text=True, timeout=20).stdout
            hops = [m.group(1) for m in re.finditer(r"^\s*\d+\s+(\d+\.\d+\.\d+\.\d+)", r, re.M)]
            self.isp = next((h for h in hops if h != router), None)
        except (OSError, subprocess.TimeoutExpired):
            pass
        self.isp_at = time.time()

    @staticmethod
    def ping(ip: str) -> tuple[int, int, float | None, float | None]:
        try:
            r = subprocess.run(["ping", "-n", "-q", "-c", "20", "-i", "0.5", "-W", "1", ip],
                               capture_output=True, text=True, timeout=25).stdout
        except (OSError, subprocess.TimeoutExpired):
            return 20, 20, None, None
        m = re.search(r"(\d+) packets transmitted, (\d+) received", r)
        sent, got = (int(m.group(1)), int(m.group(2))) if m else (20, 0)
        rtt = re.search(r"= [\d.]+/([\d.]+)/([\d.]+)/", r)
        return sent, sent - got, float(rtt.group(1)) if rtt else None, float(rtt.group(2)) if rtt else None

    def run(self):
        while True:
            time.sleep(60 - time.time() % 60 + 15)           # mid-minute, away from the scans at :00
            try:
                gw = self.router()
                if not self.isp or time.time() - self.isp_at > 3600:
                    self.find_isp(gw)
                targets = [(gw, "router"), (self.isp, "isp")] + [(p, "internet") for p in self.PUBLIC]
                targets = [(ip, role) for ip, role in targets if ip]
                res: dict = {}
                ths = [threading.Thread(target=lambda ip=ip: res.__setitem__(ip, self.ping(ip))) for ip, _ in targets]
                for t in ths: t.start()
                for t in ths: t.join()
                now = int(time.time() // 60 * 60)
                c = db()
                try:
                    for ip, role in targets:
                        sent, lost, avg, mx = res.get(ip, (20, 20, None, None))
                        c.execute("INSERT INTO wan VALUES (?,?,?,?,?,?,?)", (now, ip, role, sent, lost, avg, mx))
                    c.commit()
                finally:
                    c.close()
            except Exception as exc:                          # keep going whatever happens
                print(f"wan probe: {exc}", file=sys.stderr, flush=True)


def wan_report(minutes: int) -> dict:
    """Per role: loss % and latency over the window, plus per-minute points for charts."""
    rows = q("SELECT t, role, SUM(sent) sent, SUM(lost) lost, AVG(avg_ms) avg_ms, MAX(max_ms) max_ms FROM wan "
             "WHERE t >= ? GROUP BY t, role ORDER BY t", (since(minutes),))
    out_: dict = {"minutes": minutes, "roles": {}, "points": rows,
                  "targets": q("SELECT DISTINCT target, role FROM wan WHERE t >= ?", (since(minutes),))}
    for role in ("router", "isp", "internet"):
        rs = [r for r in rows if r["role"] == role]
        sent = sum(r["sent"] for r in rs); lost = sum(r["lost"] for r in rs)
        lat = [r["avg_ms"] for r in rs if r["avg_ms"] is not None]
        out_["roles"][role] = {"loss_pct": round(100 * lost / sent, 1) if sent else None,
                               "avg_ms": round(sum(lat) / len(lat), 1) if lat else None,
                               "max_ms": max([r["max_ms"] or 0 for r in rs] or [0]),
                               "down_minutes": sum(1 for r in rs if r["sent"] and r["lost"] == r["sent"])}
    return out_


def wan_hours(days: int) -> dict:
    """Internet line quality by hour of the day (local time) and by day, over the last days: for Lezrag's
    forecasts ("evenings are worse"). Small, unlike the per-minute points."""
    start = time.time() - max(1, min(int(days), 14)) * 86400
    hours = q("SELECT CAST(strftime('%H', t, 'unixepoch', 'localtime') AS INTEGER) h, SUM(sent) sent, SUM(lost) lost, "
              "AVG(avg_ms) avg_ms, COUNT(DISTINCT t) minutes FROM wan WHERE role = 'internet' AND t >= ? GROUP BY h ORDER BY h",
              (start,))
    by_day = q("SELECT strftime('%Y-%m-%d', t, 'unixepoch', 'localtime') d, SUM(sent) sent, SUM(lost) lost, "
               "AVG(avg_ms) avg_ms FROM wan WHERE role = 'internet' AND t >= ? GROUP BY d ORDER BY d", (start,))
    pct = lambda r: round(100 * r["lost"] / r["sent"], 2) if r["sent"] else None
    return {"days": days,
            "hours": [{"h": r["h"], "loss_pct": pct(r), "avg_ms": round(r["avg_ms"], 1) if r["avg_ms"] else None,
                       "minutes": r["minutes"]} for r in hours],
            "by_day": [{"day": r["d"], "loss_pct": pct(r), "avg_ms": round(r["avg_ms"], 1) if r["avg_ms"] else None}
                       for r in by_day]}


def cleanup(c) -> None:
    for table, days in KEEP_DAYS.items():
        c.execute(f"DELETE FROM {table} WHERE t < ?", (time.time() - days * 86400,))


def daemon() -> None:
    HOME.mkdir(parents=True, exist_ok=True); CAPS.mkdir(exist_ok=True)
    apply_blocks()
    Tshark().start()
    Wan().start()
    n = 0
    c = db(); ifstats(c); c.commit(); c.close()          # first counter sample, so the first minute has data
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(0))
    while True:
        c = db()
        try:
            pmacct_flush(c)
            ifstats(c)
            if n % 2 == 0:
                scan_devices(c)
            if n % 60 == 0:
                cleanup(c)
            c.commit()
        except sqlite3.Error as exc:
            print(f"loop: {exc}", file=sys.stderr, flush=True)
        finally:
            c.close()
        n += 1
        time.sleep(60 - time.time() % 60)


# --- blocking ------------------------------------------------------------------------------------

NFT = """
table bridge lezrag {
  set ip4 { type ipv4_addr; flags interval; }
  chain lzforward {
    type filter hook forward priority -200; policy accept;
    ip saddr @ip4 drop
    ip daddr @ip4 drop
  }
}
table inet lezrag {
  set ip4 { type ipv4_addr; flags interval; }
  chain lzinput {
    type filter hook input priority -200; policy accept;
    ip saddr @ip4 drop
  }
  chain lzoutput {
    type filter hook output priority -200; policy accept;
    ip daddr @ip4 drop
  }
}
"""


def _blocked() -> dict:
    try:
        return json.loads(BLOCKED.read_text())
    except (OSError, ValueError):
        return {}


def apply_blocks() -> None:
    subprocess.run(["nft", "delete", "table", "bridge", "lezrag"], capture_output=True)
    subprocess.run(["nft", "delete", "table", "inet", "lezrag"], capture_output=True)
    subprocess.run(["nft", "-f", "-"], input=NFT, text=True, check=False)
    ips = list(_blocked())
    if ips:
        els = "{ " + ", ".join(ips) + " }"
        for fam in ("bridge", "inet"):
            subprocess.run(["nft", "add", "element", fam, "lezrag", "ip4", els], capture_output=True)


def protected() -> list:
    """Addresses that must never be blocked: the router, the host, the containers."""
    keep = ["192.168.100.1", "192.168.100.42", "127.0.0.0/8"]
    try:
        for line in subprocess.run(["ip", "-4", "-br", "addr"], capture_output=True, text=True).stdout.splitlines():
            keep += [a.split("/")[0] for a in line.split()[2:]]
        for f in Path("/etc/pve/lxc").glob("*.conf"):
            keep += re.findall(r"ip=(\d+\.\d+\.\d+\.\d+)", f.read_text())
    except OSError:
        pass
    return keep


def block(ip: str, reason: str) -> None:
    ip = valid_ip(ip)
    net = ipaddress.ip_network(ip, strict=False)
    if net.version != 4:
        sys.exit("only IPv4 addresses can be blocked")
    for k in protected():
        if ipaddress.ip_network(k, strict=False).overlaps(net):
            sys.exit(f"refused: {ip} covers {k} (router, server or a container)")
    b = _blocked(); b[ip] = {"since": time.time(), "reason": reason[:200]}
    BLOCKED.write_text(json.dumps(b)); apply_blocks()
    out({"blocked": ip})


def unblock(ip: str) -> None:
    ip = valid_ip(ip)
    b = _blocked()
    if b.pop(ip, None) is None:
        sys.exit(f"{ip} is not blocked")
    BLOCKED.write_text(json.dumps(b)); apply_blocks()
    out({"unblocked": ip})


# --- captures ------------------------------------------------------------------------------------

def capture(seconds: int, host: str = "", port: str = "") -> None:
    seconds = max(5, min(int(seconds), 600))
    CAPS.mkdir(parents=True, exist_ok=True)
    caps = sorted(CAPS.glob("cap-*.pcap"), key=lambda p: p.stat().st_mtime)
    while caps and sum(p.stat().st_size for p in caps) > CAP_LIMIT * 0.8:
        old = caps.pop(0); old.unlink(missing_ok=True); Path(str(old) + ".json").unlink(missing_ok=True)
        shutil.rmtree(str(old) + ".files", ignore_errors=True)
    filt = []
    if host:
        filt.append(f"host {valid_ip(host).split('/')[0]}")
    if port:
        if not port.isdigit():
            sys.exit("port must be a number")
        filt.append(f"port {int(port)}")
    name = time.strftime("cap-%Y%m%d-%H%M%S.pcap")
    path = CAPS / name
    cmd = ["timeout", str(seconds), "tcpdump", "-n", "-s", "0", "-c", "2000000", "-i", IFACES[0], "-w", str(path)] + (" and ".join(filt).split() if filt else [])
    subprocess.Popen(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=True)
    out({"capture": name, "seconds": seconds, "filter": " and ".join(filt) or "everything", "ready_at": time.time() + seconds})


def captures() -> None:
    out([{"name": p.name, "size": p.stat().st_size, "time": p.stat().st_mtime,
          "running": time.time() - p.stat().st_mtime < 3, "report": Path(str(p) + ".json").exists()}
         for p in sorted(CAPS.glob("cap-*.pcap"), key=lambda p: -p.stat().st_mtime)[:30]])


def capture_report(name: str) -> None:
    if not re.fullmatch(r"cap-\d{8}-\d{6}\.pcap", name):
        sys.exit("bad capture name")
    p = CAPS / name
    if not p.exists():
        sys.exit("no such capture")
    cached = Path(str(p) + ".json")
    if cached.exists() and cached.stat().st_mtime >= p.stat().st_mtime:
        print(cached.read_text()); return
    rep: dict = {"name": name, "size": p.stat().st_size}

    def ts(*args, timeout=180):
        return subprocess.run(["tshark", "-n", "-r", str(p), *args], capture_output=True, text=True, timeout=timeout).stdout

    conv = []
    for line in ts("-q", "-z", "conv,ip").splitlines():
        m = re.match(r"\s*(\S+)\s+<->\s+(\S+)\s+(\d+)\s+(\S+ \S+|\S+)\s+(\d+)\s+(\S+ \S+|\S+)\s+(\d+)\s+(\S+ \S+|\S+)", line)
        if m:
            conv.append({"a": m.group(1), "b": m.group(2), "frames": int(m.group(7)), "bytes": m.group(8)})
    rep["conversations"] = conv[:40]
    rep["protocols"] = [l.strip() for l in ts("-q", "-z", "io,phs").splitlines() if "frames:" in l][:40]
    names: dict[str, int] = {}
    for n in ts("-Y", "tls.handshake.type==1", "-T", "fields", "-e", "tls.handshake.extensions_server_name").split():
        names[n] = names.get(n, 0) + 1
    rep["sites"] = sorted(names.items(), key=lambda x: -x[1])[:40]
    fdir = Path(str(p) + ".files"); shutil.rmtree(fdir, ignore_errors=True); fdir.mkdir()
    args = []
    for proto in ("http", "smb", "ftp-data", "tftp", "imf"):
        (fdir / proto).mkdir()
        args += ["--export-objects", f"{proto},{fdir / proto}"]
    ts("-q", *args, timeout=300)
    files = []
    for f in sorted(fdir.rglob("*")):
        if f.is_file():
            kind = subprocess.run(["file", "-b", str(f)], capture_output=True, text=True).stdout.strip()[:80] if shutil.which("file") else ""
            files.append({"proto": f.parent.name, "name": f.name, "size": f.stat().st_size,
                          "sha256": hashlib.sha256(f.read_bytes()).hexdigest(), "type": kind})
    rep["files"] = files[:200]
    cached.write_text(json.dumps(rep, ensure_ascii=False))
    out(rep)


# --- queries ------------------------------------------------------------------------------------

def q(sql: str, args=()) -> list[dict]:
    c = db()
    try:
        return [dict(r) for r in c.execute(sql, args).fetchall()]
    finally:
        c.close()


def ip_filter(ip: str, *cols: str) -> tuple[str, tuple]:
    if not ip:
        return "", ()
    ip = valid_ip(ip)
    return " AND (" + " OR ".join(f"{c} = ?" for c in cols) + ")", tuple([ip] * len(cols))


def auth_fails(minutes: int) -> list[dict]:
    r = subprocess.run(["journalctl", "--since", f"-{int(minutes)}min", "--no-pager", "-o", "cat",
                        "-u", "ssh", "-u", "pvedaemon", "-u", "pveproxy"], capture_output=True, text=True, timeout=30).stdout
    fails: dict[str, int] = {}
    for line in r.splitlines():
        if "Failed password" in line or "Invalid user" in line or "authentication failure" in line:
            m = re.search(r"(?:from|rhost=)\s*(?:::ffff:)?(\d+\.\d+\.\d+\.\d+)", line)
            ip = m.group(1) if m else "?"
            fails[ip] = fails.get(ip, 0) + 1
    return [{"ip": k, "fails": v} for k, v in sorted(fails.items(), key=lambda x: -x[1])]


def main(argv: list[str]) -> None:
    cmd = argv[0] if argv else "overview"
    a = argv[1:]
    arg = lambda i, d="": a[i] if len(a) > i else d
    mins = lambda i, d=60: int(arg(i, str(d))) if arg(i, str(d)).isdigit() else d
    if cmd == "daemon":
        daemon()
    elif cmd == "overview":
        t0 = since(mins(0))
        out({
            "minutes": mins(0),
            "interfaces": q("SELECT iface, SUM(rx) rx, SUM(tx) tx FROM ifstats WHERE t >= ? GROUP BY iface ORDER BY rx + tx DESC", (t0,)),
            "top_pairs": q("SELECT src, dst, SUM(bytes) bytes FROM traffic WHERE t >= ? GROUP BY src, dst ORDER BY bytes DESC LIMIT 15", (t0,)),
            "connections": q("SELECT COUNT(*) n FROM conns WHERE t >= ?", (t0,))[0]["n"],
            "top_sites": q("SELECT name, COUNT(*) n FROM sni WHERE t >= ? GROUP BY name ORDER BY n DESC LIMIT 15", (t0,)),
            "files": q("SELECT COUNT(*) n FROM files WHERE t >= ?", (t0,))[0]["n"],
            "devices_online": q("SELECT COUNT(*) n FROM devices WHERE last_seen >= ?", (time.time() - 600,))[0]["n"],
            "devices": q("SELECT COUNT(*) n FROM devices")[0]["n"],
            "blocked": len(_blocked()),
        })
    elif cmd == "rates":          # bytes per minute, per interface / container, for charts
        out(q("SELECT t, iface, rx, tx FROM ifstats WHERE t >= ? ORDER BY t", (since(mins(0)),)))
    elif cmd == "traffic":
        w, p = ip_filter(arg(1), "src", "dst")
        out(q(f"SELECT src, dst, SUM(bytes) bytes, SUM(packets) packets FROM traffic WHERE t >= ?{w} GROUP BY src, dst ORDER BY bytes DESC LIMIT 60",
              (since(mins(0)), *p)))
    elif cmd == "conns":
        w, p = ip_filter(arg(1), "src", "dst")
        out(q(f"SELECT src, dst, port, COUNT(*) n, MAX(t) last FROM conns WHERE t >= ?{w} GROUP BY src, dst, port ORDER BY n DESC LIMIT 80",
              (since(mins(0)), *p)))
    elif cmd == "sites":
        w, p = ip_filter(arg(1), "src")
        out(q(f"SELECT src, name, COUNT(*) n, MAX(t) last FROM sni WHERE t >= ?{w} GROUP BY src, name ORDER BY n DESC LIMIT 80",
              (since(mins(0)), *p)))
    elif cmd == "http":
        w, p = ip_filter(arg(1), "client", "server")
        out(q(f"SELECT * FROM http WHERE t >= ?{w} ORDER BY t DESC LIMIT 100", (since(mins(0)), *p)))
    elif cmd == "files":
        w, p = ip_filter(arg(1), "client", "server")
        out(q(f"SELECT * FROM files WHERE t >= ?{w} ORDER BY t DESC LIMIT 100", (since(mins(0, 1440)), *p)))
    elif cmd == "devices":
        out(q("SELECT * FROM devices ORDER BY last_seen DESC"))
    elif cmd == "scans":          # sources that opened many ports or hosts recently (port scans)
        out(q("SELECT src, COUNT(DISTINCT port) ports, COUNT(DISTINCT dst) hosts, COUNT(*) n FROM conns WHERE t >= ? "
              "GROUP BY src HAVING ports >= 20 OR hosts >= 15 ORDER BY ports DESC LIMIT 20", (since(mins(0, 5)),)))
    elif cmd == "watch":          # one call per minute for Lezrag's monitor: scans, failed logins, big transfers
        out({"scans": q("SELECT src, COUNT(DISTINCT port) ports, COUNT(DISTINCT dst) hosts FROM conns WHERE t >= ? "
                        "GROUP BY src HAVING ports >= 20 OR hosts >= 15 ORDER BY ports DESC LIMIT 20", (since(5),)),
             "auth": auth_fails(10),
             "transfers": q("SELECT src, dst, SUM(bytes) bytes FROM traffic WHERE t >= ? GROUP BY src, dst "
                            "HAVING bytes >= 1500000000 ORDER BY bytes DESC LIMIT 10", (since(10),))})
    elif cmd == "auth":           # failed logins (SSH, Proxmox web) in the last N minutes
        out(auth_fails(mins(0, 60)))
    elif cmd == "capture":
        capture(mins(0, 60), arg(1), arg(2))
    elif cmd == "captures":
        captures()
    elif cmd == "capture-report":
        capture_report(arg(0))
    elif cmd == "block":
        block(arg(0), " ".join(a[1:]))
    elif cmd == "unblock":
        unblock(arg(0))
    elif cmd == "ctips":          # container addresses and names, to label traffic
        res = []
        for f in sorted(Path("/etc/pve/lxc").glob("*.conf")):
            txt = f.read_text().split("\n[")[0]
            host = re.search(r"^hostname:\s*(\S+)", txt, re.M)
            name = host.group(1) if host else f.stem
            ips = set(re.findall(r"ip=(\d+\.\d+\.\d+\.\d+)", txt))
            for mac in re.findall(r"hwaddr=([0-9A-Fa-f:]{17})", txt):      # DHCP containers: find them by MAC
                ips |= {r["ip"] for r in q("SELECT ip FROM devices WHERE mac = ?", (mac.lower(),))}
            for ip in sorted(ips):
                res.append({"vmid": int(f.stem), "name": name, "ip": ip})
        out(res)
    elif cmd == "wan":            # internet line quality: loss and latency to router, provider, internet
        out(wan_report(mins(0, 60)))
    elif cmd == "wan-hours":      # loss and latency by hour of the day and by day, over N days (default 14)
        out(wan_hours(int(argv[1]) if len(argv) > 1 and argv[1].isdigit() else 14))
    elif cmd == "blocked":
        out([{"ip": k, **v} for k, v in _blocked().items()])
    else:
        sys.exit(f"unknown command: {cmd}")


if __name__ == "__main__":
    main(sys.argv[1:])
