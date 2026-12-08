#!/bin/bash
# /usr/local/sbin/jarvis-host-helper on the Proxmox HOST.
# Jarvis's SSH key is locked to this script (authorized_keys: restrict,command=...).
# It runs only these fixed sub-commands, with validated arguments (read-only, except `net block/unblock`, `hw profile`
# and `tunnel open/close`, the test links of Lezrag's sites in CT 100).
set -euo pipefail
read -r -a a <<< "${SSH_ORIGINAL_COMMAND:-}"
cmd=${a[0]:-}
num()  { [[ "${1:-}" =~ ^[0-9]{1,6}$ ]]; }
deny() { echo "jarvis-host-helper: denied: ${SSH_ORIGINAL_COMMAND:-}" >&2; logger -t jarvis-host-helper "denied: ${SSH_ORIGINAL_COMMAND:-}"; exit 2; }
ct_ok() { num "$1" && pct status "$1" 2>/dev/null | grep -q running; }
lines() { local n=${1:-100}; num "$n" || deny; (( n > 500 )) && n=500; echo "$n"; }

logger -t jarvis-host-helper "run: ${SSH_ORIGINAL_COMMAND:-}"
case "$cmd" in
  ct-journal)              # ct-journal <vmid> <lines> [unit]
    vmid=${a[1]:-}; n=$(lines "${a[2]:-100}"); unit=${a[3]:-}
    ct_ok "$vmid" || { echo "container $vmid is not running"; exit 1; }
    if [ -n "$unit" ]; then
      [[ "$unit" =~ ^[A-Za-z0-9@._-]{1,80}$ ]] || deny
      exec pct exec "$vmid" -- journalctl -u "$unit" -n "$n" --no-pager -o short-iso
    fi
    exec pct exec "$vmid" -- journalctl -p warning -n "$n" --no-pager -o short-iso ;;
  ct-failed)               # ct-failed <vmid>
    vmid=${a[1]:-}; ct_ok "$vmid" || { echo "container $vmid is not running"; exit 1; }
    exec pct exec "$vmid" -- systemctl --failed --no-legend --plain ;;
  ct-docker)               # ct-docker <vmid>
    vmid=${a[1]:-}; ct_ok "$vmid" || { echo "container $vmid is not running"; exit 1; }
    pct exec "$vmid" -- sh -c 'command -v docker >/dev/null || { echo "no docker in this container"; exit 0; }
      docker ps -a --format "{{.Names}}\t{{.Status}}\t{{.Image}}"' ;;
  host-journal)            # host-journal <boot 0..-5> <lines>
    boot=${a[1]:-0}; [[ "$boot" =~ ^-?[0-5]$ ]] || deny; n=$(lines "${a[2]:-100}")
    exec journalctl -b "$boot" -p warning -n "$n" --no-pager -o short-iso ;;
  boot-history)
    last -x reboot shutdown 2>/dev/null | head -20
    echo "--- journal boots"; journalctl --list-boots --no-pager 2>/dev/null | tail -8 ;;
  host-health)
    echo "--- disk SMART"; smartctl -H -A /dev/sda 2>/dev/null \
      | grep -E "overall-health|Reallocated_Sector|Current_Pending|Offline_Uncorrectable|Power_On_Hours|Temperature_Celsius" || echo "smartctl unavailable"
    echo "--- temperatures"; for z in /sys/class/thermal/thermal_zone*/temp; do
      [ -r "$z" ] && echo "$(cat "${z%/temp}/type"): $(( $(cat "$z") / 1000 ))°C"; done 2>/dev/null || true
    echo "--- memory"; free -h
    echo "--- root"; df -h / ;;
  net)                     # net <sub> [args]: network monitoring (lezrag-net); block/unblock run only after the owner approved in Lezrag
    sub=${a[1]:-}
    case "$sub" in
      overview|rates|traffic|conns|sites|http|files|devices|scans|auth|watch|wan|wan-hours|ctips|captures|blocked|capture|capture-report|block|unblock) ;;
      *) deny ;;
    esac
    for x in "${a[@]:2}"; do [[ "$x" =~ ^[A-Za-z0-9./:_-]{1,64}$ ]] || deny; done
    exec /usr/local/sbin/lezrag-net "$sub" "${a[@]:2}" ;;
  backups)                 # every backup file on the backup storages, as JSON (read-only: Lezrag's API token
                           # can't list them without VM.Backup, a write privilege it shouldn't have)
    exec python3 -c '
import json, socket, subprocess
node = socket.gethostname()
out = []
for line in subprocess.run(["pvesm", "status", "--content", "backup"], capture_output=True, text=True).stdout.splitlines()[1:]:
    s = line.split()[0]
    r = subprocess.run(["pvesh", "get", f"/nodes/{node}/storage/{s}/content", "--content", "backup", "--output-format", "json"],
                       capture_output=True, text=True)
    for v in json.loads(r.stdout or "[]"):
        out.append({k: v.get(k) for k in ("volid", "vmid", "ctime", "size", "format", "notes")} | {"storage": s})
print(json.dumps(out))' ;;
  hw)                      # hw read | hw profile [quiet|balanced|performance]: power, temperatures, cooling profile
    sub=${a[1]:-}
    case "$sub" in
      read) exec /usr/local/sbin/lezrag-hw read ;;
      profile)
        p=${a[2]:-}
        case "$p" in ""|quiet|balanced|performance) ;; *) deny ;; esac
        exec /usr/local/sbin/lezrag-hw profile $p ;;
      *) deny ;;
    esac ;;
  tunnel)                  # tunnel list | open <name> <host> | close <name>: public test links for Lezrag's sites,
                           # one Cloudflare quick tunnel each in CT 100, sending visitors to <host> through nginx/Traefik
    T=100; sub=${a[1]:-}; name=${a[2]:-}
    ct_ok "$T" || { echo "container $T is not running"; exit 1; }
    case "$sub" in
      list) ;;
      open|close) [[ "$name" =~ ^[a-z0-9][a-z0-9-]{0,39}$ ]] || deny ;;
      *) deny ;;
    esac
    case "$sub" in
      list)
        exec pct exec "$T" -- sh -c 'for f in /etc/lezrag-tunnels/*.env; do
          [ -e "$f" ] || continue; n=$(basename "$f" .env); HOST=$(sed -n "s/^HOST=//p" "$f")
          st=$(systemctl is-active "lezrag-tunnel@$n" 2>/dev/null || true)
          since=$(systemctl show -p ActiveEnterTimestamp --value "lezrag-tunnel@$n" 2>/dev/null)
          u=$(journalctl -u "lezrag-tunnel@$n" --since "${since:-today}" --no-pager -o cat 2>/dev/null \
              | grep -o "https://[a-z0-9-]*\.trycloudflare\.com" | tail -1)
          printf "%s\t%s\t%s\t%s\n" "$n" "$HOST" "$st" "$u"; done
        for f in /etc/systemd/system/*-tunnel.service; do      # tunnels set up by hand, e.g. portfolio-tunnel
          [ -e "$f" ] && grep -q cloudflared "$f" || continue; unit=$(basename "$f" .service); n=${unit%-tunnel}
          [ -e "/etc/lezrag-tunnels/$n.env" ] && continue
          HOST=$(grep -o -- "--http-host-header [^ ]*" "$f" | cut -d" " -f2)
          st=$(systemctl is-active "$unit" 2>/dev/null || true)
          since=$(systemctl show -p ActiveEnterTimestamp --value "$unit" 2>/dev/null)
          u=$(journalctl -u "$unit" --since "${since:-today}" --no-pager -o cat 2>/dev/null \
              | grep -o "https://[a-z0-9-]*\.trycloudflare\.com" | tail -1)
          printf "%s\t%s\t%s\t%s\n" "$n" "$HOST" "$st" "$u"; done' ;;
      open)
        if pct exec "$T" -- test -e "/etc/systemd/system/$name-tunnel.service"; then   # a tunnel set up by hand
          pct exec "$T" -- systemctl enable "$name-tunnel" >/dev/null 2>&1
          exec pct exec "$T" -- systemctl restart "$name-tunnel"
        fi
        host=${a[3]:-}; [[ "$host" =~ ^[a-z0-9][a-z0-9.-]{0,120}$ ]] || deny
        pct exec "$T" -- sh -c 'cat > /etc/systemd/system/lezrag-tunnel@.service' <<'UNIT'
[Unit]
Description=Lezrag test link for %i (Cloudflare quick tunnel)
After=network-online.target nginx.service
Wants=network-online.target

[Service]
EnvironmentFile=/etc/lezrag-tunnels/%i.env
ExecStart=/bin/cloudflared tunnel --no-autoupdate --url http://127.0.0.1:80 --http-host-header ${HOST}
Restart=always
RestartSec=5

[Install]
WantedBy=multi-user.target
UNIT
        pct exec "$T" -- sh -c "mkdir -p /etc/lezrag-tunnels && printf 'HOST=%s\n' '$host' > /etc/lezrag-tunnels/$name.env"
        pct exec "$T" -- systemctl daemon-reload
        pct exec "$T" -- systemctl enable "lezrag-tunnel@$name" >/dev/null 2>&1
        exec pct exec "$T" -- systemctl restart "lezrag-tunnel@$name" ;;
      close)
        if pct exec "$T" -- test -e "/etc/systemd/system/$name-tunnel.service"; then
          exec pct exec "$T" -- systemctl disable --now "$name-tunnel"
        fi
        pct exec "$T" -- systemctl disable --now "lezrag-tunnel@$name" >/dev/null 2>&1 || true
        exec pct exec "$T" -- rm -f "/etc/lezrag-tunnels/$name.env" ;;
    esac ;;
  *) deny ;;
esac
