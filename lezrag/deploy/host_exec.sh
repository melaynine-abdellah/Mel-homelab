#!/bin/bash
# /usr/local/sbin/jarvis-host-exec on the Proxmox HOST.
#
# Runs ONE shell command as root, on the host or inside a container, for:
#   - the owner's terminal in the Jarvis app (fingerprint-unlocked), and
#   - Jarvis's run_command tool, only after the owner approved that exact command.
# A separate SSH key (id_exec) is locked to this script with authorized_keys
# `restrict,from=<jarvis ip>,command=...`; the read-only key keeps using jarvis-host-helper.
#
# Protocol: SSH_ORIGINAL_COMMAND = "exec <host|vmid> <timeout-seconds>", the command on stdin.
# Every command is logged to the host journal (tag jarvis-host-exec).
set -uo pipefail
read -r -a a <<< "${SSH_ORIGINAL_COMMAND:-}"
deny() { echo "jarvis-host-exec: denied: ${SSH_ORIGINAL_COMMAND:-}" >&2; logger -t jarvis-host-exec "denied: ${SSH_ORIGINAL_COMMAND:-}"; exit 2; }

[ "${a[0]:-}" = "exec" ] || deny
target=${a[1]:-}
secs=${a[2]:-60}
[[ "$secs" =~ ^[0-9]{1,4}$ ]] && (( secs >= 1 && secs <= 600 )) || deny
cmd=$(head -c 20000)
[ -n "$cmd" ] || deny

logger -t jarvis-host-exec "target=$target: $cmd"
if [ "$target" = "host" ]; then
  exec timeout -k 5 "$secs" bash -lc "$cmd" < /dev/null 2>&1
fi
[[ "$target" =~ ^[0-9]{1,6}$ ]] || deny
pct status "$target" 2>/dev/null | grep -q running || { echo "container $target is not running"; exit 125; }
exec timeout -k 5 "$secs" pct exec "$target" -- sh -lc "$cmd" < /dev/null 2>&1
