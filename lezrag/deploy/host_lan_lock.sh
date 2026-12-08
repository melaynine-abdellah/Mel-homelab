#!/bin/bash
# Runs on the Proxmox HOST: ssh mel 'bash -s' < deploy/host_lan_lock.sh   (safe to re-run)
# Run it only once the phone uses https://<host>.<tailnet>.ts.net (deploy/host_ts_serve.sh).
#
# Closes CT 202's plain-HTTP ports (8080 API, 80 ntfy) to the home network and the other containers.
# The only way in is then `tailscale serve` on this host, which is encrypted and tailnet-only.
# DNS (53) and everything else on CT 202 are untouched.
#
# How, with nftables on the host:
#   - bridge table: drops TCP 80/8080 that vmbr0 forwards to CT 202's port (home devices, other containers).
#     Traffic the host itself sends (tailscale serve) leaves through vmbr0's output path, not forward,
#     so it still gets through.
#   - ip table: drops the same ports routed from tailscale0 (the subnet route), so tailnet devices
#     can't skip HTTPS either.
# It also retires the old plain-HTTP Tailscale forward (host_ts_forward.sh).
# Undo: systemctl disable --now lezrag-lan-lock
set -euo pipefail
CT=${CT:-202}
CT_IP=${CT_IP:-192.168.100.53}

mkdir -p /etc/lezrag
cat > /etc/lezrag/lan-lock.nft <<EOF
# CT $CT plain HTTP (80, 8080) reachable only from this host (tailscale serve)
table bridge lezrag_lock
delete table bridge lezrag_lock
table bridge lezrag_lock {
  chain lock {
    type filter hook forward priority -10; policy accept;
    meta obrname "vmbr0" oifname { "fwpr${CT}p0", "veth${CT}i0" } meta l4proto tcp th dport { 80, 8080 } counter drop
  }
}
table ip lezrag_lock
delete table ip lezrag_lock
table ip lezrag_lock {
  chain lock {
    type filter hook forward priority -10; policy accept;
    iifname "tailscale0" ip daddr $CT_IP tcp dport { 80, 8080 } counter drop
  }
}
EOF

cat > /etc/systemd/system/lezrag-lan-lock.service <<'EOF'
[Unit]
Description=Close Lezrag's plain-HTTP ports (CT 202 :80/:8080) to the LAN; tailscale serve is the way in
After=network-online.target
Wants=network-online.target

[Service]
Type=oneshot
RemainAfterExit=yes
ExecStart=/usr/sbin/nft -f /etc/lezrag/lan-lock.nft
ExecStop=/bin/sh -c "nft delete table bridge lezrag_lock; nft delete table ip lezrag_lock"

[Install]
WantedBy=multi-user.target
EOF

systemctl daemon-reload
systemctl enable lezrag-lan-lock.service >/dev/null 2>&1
systemctl restart lezrag-lan-lock.service

if systemctl is-enabled lezrag-ts-forward.service >/dev/null 2>&1; then
    systemctl disable --now lezrag-ts-forward.service >/dev/null 2>&1 || true
    rm -f /etc/systemd/system/lezrag-ts-forward.service /etc/lezrag/ts-forward.nft
    systemctl daemon-reload
    echo "old plain-HTTP Tailscale forward removed"
fi
echo "CT $CT :80/:8080 closed to the LAN; open only through tailscale serve"
