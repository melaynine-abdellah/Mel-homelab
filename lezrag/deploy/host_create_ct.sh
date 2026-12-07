#!/bin/bash
# Runs on the Proxmox HOST as root: creates container 202 (jarvis) if it does not exist.
set -euo pipefail
VMID=202
TEMPLATE=local:vztmpl/debian-12-standard_12.12-1_amd64.tar.zst

if pct status $VMID >/dev/null 2>&1; then
    echo "container $VMID already exists"
else
    pct create $VMID "$TEMPLATE" \
        --hostname jarvis \
        --description "Jarvis: monitoring agent (phase 1, read-only)" \
        --memory 1024 --swap 512 --cores 1 \
        --rootfs local-lvm:8 \
        --net0 name=eth0,bridge=vmbr0,ip=dhcp,firewall=1 \
        --unprivileged 1 --features nesting=1 \
        --onboot 1 --startup order=9 \
        --timezone host --ostype debian
    echo "container $VMID created"
fi
pct status $VMID | grep -q running || pct start $VMID

for _ in $(seq 1 30); do
    if pct exec $VMID -- sh -c 'ip -4 -o addr show eth0 | grep -q inet && getent hosts deb.debian.org >/dev/null'; then
        break
    fi
    sleep 2
done
pct exec $VMID -- sh -c 'mkdir -p /opt/jarvis/src && ip -4 -br addr show eth0'
