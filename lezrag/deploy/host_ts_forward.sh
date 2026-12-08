#!/bin/bash
# Runs on the Proxmox HOST (deploy.sh pipes it over ssh). Safe to re-run.
# Makes Lezrag reachable on the host's own Tailscale address, so the phone app can use
# http://<host tailscale ip>:8080 (API) and :80 (ntfy) without "Use Tailscale subnets".
# Only connections that arrive on tailscale0 for those two ports are forwarded to CT 202;
# masquerade makes CT 202 answer through the host, not through the home router.
set -euo pipefail
CT_IP=${CT_IP:-192.168.100.53}
TS_IP=$(tailscale ip -4 | head -1)
[ -n "$TS_IP" ] || { echo "no Tailscale address on this host"; exit 1; }

mkdir -p /etc/lezrag
cat > /etc/lezrag/ts-forward.nft <<EOF
# Lezrag reachable on the host Tailscale address: $TS_IP:8080 (API) and :80 (ntfy) -> CT 202 ($CT_IP)
table ip lezrag_ts
delete table ip lezrag_ts
table ip lezrag_ts {
  chain pre {
    type nat hook prerouting priority dstnat; policy accept;
    iifname "tailscale0" ip daddr $TS_IP tcp dport { 80, 8080 } dnat to $CT_IP
  }
  chain post {
    type nat hook postrouting priority srcnat; policy accept;
    oifname "vmbr0" ip saddr 100.64.0.0/10 ip daddr $CT_IP tcp dport { 80, 8080 } masquerade
  }
}
EOF

cat > /etc/systemd/system/lezrag-ts-forward.service <<'EOF'
[Unit]
Description=Forward Lezrag API and ntfy from the host Tailscale address to CT 202
After=network-online.target tailscaled.service
Wants=network-online.target

[Service]
Type=oneshot
RemainAfterExit=yes
ExecStart=/usr/sbin/nft -f /etc/lezrag/ts-forward.nft
ExecStop=/usr/sbin/nft delete table ip lezrag_ts

[Install]
WantedBy=multi-user.target
EOF

systemctl daemon-reload
systemctl enable lezrag-ts-forward.service >/dev/null 2>&1
systemctl restart lezrag-ts-forward.service
echo "Lezrag on Tailscale: http://$TS_IP:8080 (ntfy on :80) -> $CT_IP"
