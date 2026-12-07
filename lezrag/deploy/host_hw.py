#!/usr/bin/python3
"""lezrag-hw: power, temperatures and the cooling profile of the Proxmox host (stdlib only, run as root).

  read                     JSON: power (CPU package, cores, memory) sampled over 1 s, an estimate per container from
                           its share of CPU time, CPU / board / disk temperatures, fans (if the board exposes any)
  profile                  JSON: the cooling profile in force and the choices
  profile <name>           set quiet | balanced | performance (saved; re-applied at boot by lezrag-hw.service)
  apply                    re-apply the saved profile (boot)

The fans of this Lenovo are run by the board's embedded controller and are not visible to Linux: the cooling profile
lowers heat at the source (power limit, turbo, frequency policy) and the board slows its fans by itself.
"""
import glob
import json
import os
import subprocess
import sys
import time

RAPL = "/sys/class/powercap/intel-rapl:0"
STATE = "/var/lib/lezrag-hw"
CPU = "/sys/devices/system/cpu"

# power limits in watts (long term / short term), turbo, governor, energy-performance preference
PROFILES = {
    "quiet":       {"pl1": 25, "pl2": 30, "turbo": False, "governor": "powersave", "epp": "power"},
    "balanced":    {"pl1": 45, "pl2": 65, "turbo": True, "governor": "powersave", "epp": "balance_performance"},
    "performance": {"pl1": 65, "pl2": 81.25, "turbo": True, "governor": "performance", "epp": "performance"},
}


def rd(path, default=None):
    try:
        with open(path) as f:
            return f.read().strip()
    except OSError:
        return default


def wr(path, value):
    try:
        with open(path, "w") as f:
            f.write(str(value))
        return True
    except OSError:
        return False


def energy():
    """µJ counters: package and its parts (core, uncore, dram)."""
    out = {}
    for z in [RAPL] + sorted(glob.glob(RAPL + ":*")):
        name = rd(z + "/name")
        e = rd(z + "/energy_uj")
        if name and e is not None:
            out[name] = (int(e), int(rd(z + "/max_energy_range_uj", "0") or 0))
    return out


def ct_cpu():
    """CPU time (µs) used so far by each container, and by the whole machine (busy jiffies → µs)."""
    cts = {}
    for d in glob.glob("/sys/fs/cgroup/lxc/*/cpu.stat"):
        vmid = d.split("/")[-2]
        if vmid.isdigit():
            for line in open(d):
                if line.startswith("usage_usec"):
                    cts[vmid] = int(line.split()[1])
    f = open("/proc/stat").readline().split()[1:]
    v = list(map(int, f))
    busy = sum(v) - v[3] - (v[4] if len(v) > 4 else 0)        # all but idle and iowait
    hz = os.sysconf("SC_CLK_TCK")
    return cts, busy * 1_000_000 // hz


def names():
    out = {}
    for conf in glob.glob("/etc/pve/lxc/*.conf"):
        vmid = os.path.basename(conf)[:-5]
        for line in open(conf):
            if line.startswith("hostname:"):
                out[vmid] = line.split(":", 1)[1].strip()
                break
    return out


def temps():
    cpu, board = [], []
    for h in glob.glob("/sys/class/hwmon/hwmon*"):
        name = rd(h + "/name")
        for t in sorted(glob.glob(h + "/temp*_input")):
            v = rd(t)
            if v is None:
                continue
            base = t[:-6]
            row = {"label": rd(base + "_label") or f"{name} {os.path.basename(base)}", "c": round(int(v) / 1000, 1)}
            crit = rd(base + "_crit"); high = rd(base + "_max")
            if crit: row["crit"] = int(crit) // 1000
            if high: row["max"] = int(high) // 1000
            (cpu if name == "coretemp" else board).append(row)
    disks = []
    for dev in sorted(glob.glob("/dev/sd?") + glob.glob("/dev/nvme?n1")):
        try:
            outp = subprocess.run(["smartctl", "-A", "-j", dev], capture_output=True, text=True, timeout=10).stdout
            j = json.loads(outp)
            t = (j.get("temperature") or {}).get("current")
            if t is not None:
                disks.append({"label": os.path.basename(dev), "c": t})
        except Exception:
            pass
    return cpu, board, disks


def fans():
    out = []
    for h in glob.glob("/sys/class/hwmon/hwmon*"):
        for f in sorted(glob.glob(h + "/fan*_input")):
            out.append({"label": rd(f[:-6] + "_label") or os.path.basename(f[:-6]), "rpm": int(rd(f, "0") or 0)})
    return out


def current_profile():
    saved = rd(STATE + "/profile")
    return saved if saved in PROFILES else None


def cmd_read():
    e0, (c0, b0), t0 = energy(), ct_cpu(), time.time()
    time.sleep(1.0)
    e1, (c1, b1), t1 = energy(), ct_cpu(), time.time()
    dt = t1 - t0
    watts = {}
    for k, (v1, rng) in e1.items():
        v0 = e0.get(k, (v1, rng))[0]
        d = v1 - v0 if v1 >= v0 else v1 + rng - v0            # counter wrapped
        watts[k] = round(d / dt / 1e6, 2)
    pkg = watts.get("package-0", 0.0)
    # a server's share is its CPU time over the whole machine's capacity, so idle power stays with "idle & host"
    busy = max(1, int(os.cpu_count() * dt * 1_000_000))
    nm = names()
    per = []
    used = 0.0
    for vmid, u1 in c1.items():
        share = max(0, u1 - c0.get(vmid, u1)) / busy
        w = round(pkg * min(share, 1.0), 2)
        used += w
        per.append({"vmid": int(vmid), "name": nm.get(vmid, vmid), "cpu_share": round(share * 100, 2), "watts": w})
    per.sort(key=lambda r: -r["watts"])
    cpu, board, disks = temps()
    print(json.dumps({
        "t": int(t1), "watts": watts, "package_w": pkg,
        "containers": per, "host_w": round(max(0.0, pkg - used), 2),
        "cpu_temps": cpu, "board_temps": board, "disk_temps": disks,
        "cpu_max_c": max([r["c"] for r in cpu] or [0]),
        "fans": fans(),
        "fans_note": "" if fans() else "The board's embedded controller runs the fans; Linux can't read or set them.",
        "profile": current_profile(),
        "limit_w": round(int(rd(RAPL + "/constraint_0_power_limit_uw", "0") or 0) / 1e6, 1),
    }))


def apply(name):
    p = PROFILES[name]
    ok = True
    ok &= wr(RAPL + "/constraint_0_power_limit_uw", int(p["pl1"] * 1e6))
    ok &= wr(RAPL + "/constraint_1_power_limit_uw", int(p["pl2"] * 1e6))
    wr(CPU + "/intel_pstate/no_turbo", 0 if p["turbo"] else 1)
    for c in glob.glob(CPU + "/cpu[0-9]*/cpufreq"):
        ok &= wr(c + "/scaling_governor", p["governor"])
        wr(c + "/energy_performance_preference", p["epp"])      # after the governor (performance fixes it)
    return ok


def cmd_profile(args):
    if args:
        name = args[0]
        if name not in PROFILES:
            print(json.dumps({"error": f"unknown profile {name}"})); sys.exit(2)
        os.makedirs(STATE, exist_ok=True)
        ok = apply(name)
        wr(STATE + "/profile", name)
        print(json.dumps({"profile": name, "applied": bool(ok), **PROFILES[name]}))
        return
    print(json.dumps({"profile": current_profile(), "profiles": PROFILES,
                      "limit_w": round(int(rd(RAPL + "/constraint_0_power_limit_uw", "0") or 0) / 1e6, 1),
                      "turbo": rd(CPU + "/intel_pstate/no_turbo") == "0",
                      "governor": rd(CPU + "/cpu0/cpufreq/scaling_governor")}))


def main():
    a = sys.argv[1:]
    if not a or a[0] == "read":
        cmd_read()
    elif a[0] == "profile":
        cmd_profile(a[1:])
    elif a[0] == "apply":
        p = current_profile()
        if p:
            apply(p)
    else:
        print(json.dumps({"error": "usage: read | profile [quiet|balanced|performance] | apply"})); sys.exit(2)


if __name__ == "__main__":
    main()
