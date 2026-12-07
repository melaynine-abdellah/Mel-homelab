#!/bin/bash
# /usr/local/sbin/jarvis-host-helper on the Proxmox HOST.
# Jarvis's SSH key is locked to this script (authorized_keys: restrict,command=...).
# It runs only these fixed sub-commands, with validated arguments (read-only, except `net block/unblock`).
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
      overview|rates|traffic|conns|sites|http|files|devices|scans|auth|watch|wan|ctips|captures|blocked|capture|capture-report|block|unblock) ;;
      *) deny ;;
    esac
    for x in "${a[@]:2}"; do [[ "$x" =~ ^[A-Za-z0-9./:_-]{1,64}$ ]] || deny; done
    exec /usr/local/sbin/lezrag-net "$sub" "${a[@]:2}" ;;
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
  *) deny ;;
esac
