# 4. Post-install automation script (Proxmox host optimisation)

Once Proxmox is installed, it is managed from a remote terminal:
```bash
ssh root@HOST_IP
```

This script sets up the free repositories, turns off the paid-subscription warnings, updates the system and downloads
the Debian 12 container template:

```bash
#!/bin/bash

# Script : 01_proxmox_post_install.sh
# Purpose: set up the community repositories and update the system

set -e

echo "==> 1. Turning off the enterprise repositories and turning on the free one..."
sed -i 's/^deb/#deb/' /etc/apt/sources.list.d/pve-enterprise.list 2>/dev/null || true
sed -i 's/^deb/#deb/' /etc/apt/sources.list.d/ceph.sources 2>/dev/null || true

cat << 'EOF' > /etc/apt/sources.list.d/pve-no-subscription.sources
Types: deb
URIs: http://download.proxmox.com/debian/pve
Suites: trixie
Components: pve-no-subscription
Signed-By: /usr/share/keyrings/proxmox-archive-keyring.gpg
EOF

echo "==> 2. Full update of the system packages..."
apt update && apt dist-upgrade -y

echo "==> 3. Downloading the LXC container template (Debian 12)..."
pveam update
DEBIAN_TEMPLATE=$(pveam available | grep debian-12-standard | head -n 1 | awk '{print $2}')
pveam download local "$DEBIAN_TEMPLATE"

echo "==> Proxmox host configured."
```
