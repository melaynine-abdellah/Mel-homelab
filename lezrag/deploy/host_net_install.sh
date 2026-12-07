#!/bin/bash
# Installs Lezrag's network monitoring on the Proxmox HOST (run as root on the host, from the deploy folder).
#   - packages: pmacct (traffic per address pair), tshark (connections, site names, file transfers),
#     arp-scan + ieee-data (devices on the home network)
#   - /usr/local/sbin/lezrag-net + the lezrag-netd service
set -euo pipefail
cd "$(dirname "$0")"
DEBIAN_FRONTEND=noninteractive apt-get install -y -q pmacct tshark arp-scan ieee-data file >/dev/null
install -m 0755 host_net.py /usr/local/sbin/lezrag-net
install -m 0755 host_helper.sh /usr/local/sbin/jarvis-host-helper
mkdir -p /var/lib/lezrag-net/captures && chmod 700 /var/lib/lezrag-net

cat > /etc/pmacct/lezrag-ifaces.map <<'MAP'
ifindex=1 ifname=nic0
ifindex=2 ifname=tailscale0
MAP
cat > /etc/pmacct/pmacctd.conf <<'CONF'
! Lezrag: bytes per (source, destination) address pair on the physical port and Tailscale
daemonize: true
pcap_interfaces_map: /etc/pmacct/lezrag-ifaces.map
plugins: memory[lz]
aggregate[lz]: src_host, dst_host
imt_path[lz]: /run/lezrag-pmacct.pipe
imt_mem_pools_number[lz]: 256
CONF

cat > /etc/systemd/system/lezrag-netd.service <<'UNIT'
[Unit]
Description=Lezrag network monitor (connections, site names, file transfers, devices)
After=network-online.target pmacctd.service
Wants=network-online.target pmacctd.service

[Service]
ExecStart=/usr/local/sbin/lezrag-net daemon
Restart=always
RestartSec=10
Nice=10
MemoryMax=1G
CPUQuota=60%

[Install]
WantedBy=multi-user.target
UNIT
systemctl daemon-reload
systemctl enable --now pmacctd lezrag-netd
systemctl restart pmacctd lezrag-netd
echo "installed"
