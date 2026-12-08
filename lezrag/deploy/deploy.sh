#!/bin/bash
# Runs on the Mac: create container 202, copy the code in, install, create the API tokens
# and the restricted host helper. Needs `ssh mel` to work with a key. Safe to re-run to upgrade.
set -euo pipefail
cd "$(dirname "$0")/.."
VMID=202

echo "### 0/3 tests"
python3 -m unittest discover -s tests -q

echo "### 1/3 container"
ssh mel 'bash -s' < deploy/host_create_ct.sh

echo "### 2/3 code + install"
COPYFILE_DISABLE=1 tar --exclude '__pycache__' --exclude '*.egg-info' --exclude build --exclude android -czf - . \
    | ssh mel "pct exec $VMID -- sh -c 'rm -rf /opt/jarvis/src && mkdir -p /opt/jarvis/src && tar -xzf - -C /opt/jarvis/src 2>/dev/null'"
ssh mel "pct exec $VMID -- bash /opt/jarvis/src/deploy/install.sh"

echo "### 3/3 Proxmox tokens + host helper"
sed -e '/__HELPER__/{r deploy/host_helper.sh' -e 'd' -e '}' deploy/host_token.sh | ssh mel 'bash -s'
ssh mel "pct exec $VMID -- systemctl restart jarvis-api"
# HTTPS on the tailnet (tailscale serve). Plain HTTP stays open until host_lan_lock.sh has been run once;
# after that the old plain-HTTP Tailscale forward is not put back.
ssh mel 'bash -s' < deploy/host_ts_serve.sh || echo "    HTTPS not set up yet (see deploy/host_ts_serve.sh)"
if ! ssh mel 'systemctl -q is-enabled lezrag-lan-lock 2>/dev/null'; then
    ssh mel 'bash -s' < deploy/host_ts_forward.sh  # Lezrag + ntfy on the host's Tailscale address (plain HTTP)
fi

echo "### check"
ssh mel "pct exec $VMID -- /usr/local/bin/jarvis monitor -v"
