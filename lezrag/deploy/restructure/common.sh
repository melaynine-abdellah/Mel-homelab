#!/bin/sh
# Shared helpers for the restructure scripts (run on the Proxmox host as root).
set -eu
# rename a container now and for good: Proxmox config, /etc/hostname, /etc/hosts
rename_ct() {  # vmid new-name
    old=$(pct config "$1" | awk '/^hostname:/{print $2}')
    pct set "$1" --hostname "$2"
    pct exec "$1" -- sh -c "echo $2 > /etc/hostname; hostname $2; sed -i 's/\b$old\b/$2/g' /etc/hosts"
}
# Notes shown in the app: one "en:" and one "ar:" line
describe_ct() {  # vmid tags en ar
    pct set "$1" --tags "$2" --description "$(printf 'en: %s\nar: %s\n' "$3" "$4")"
}
