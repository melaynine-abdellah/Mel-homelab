#!/bin/bash
# Home DNS for Lezrag, inside CT 202 (run as root in the container).
# Devices that use it (set the router's DHCP "primary DNS" to this container's address) are logged, so Lezrag
# can tell which sites each device visits; domains Lezrag blocks (after approval) answer 0.0.0.0.
set -euo pipefail
DEBIAN_FRONTEND=noninteractive apt-get install -y -q dnsmasq >/dev/null
mkdir -p /var/log/lezrag-dns /var/lib/lezrag-dns
chown dnsmasq:adm /var/log/lezrag-dns; chmod 0755 /var/log/lezrag-dns
touch /var/log/lezrag-dns/queries.log; chown dnsmasq:adm /var/log/lezrag-dns/queries.log; chmod 0644 /var/log/lezrag-dns/queries.log
chown jarvis:jarvis /var/lib/lezrag-dns; chmod 0755 /var/lib/lezrag-dns
[ -f /var/lib/lezrag-dns/blocked.hosts ] || { echo "# domains blocked by Lezrag" > /var/lib/lezrag-dns/blocked.hosts; chown jarvis:jarvis /var/lib/lezrag-dns/blocked.hosts; }
IP=$(ip -4 -br addr show eth0 | awk '{print $3}' | cut -d/ -f1)
cat > /etc/dnsmasq.d/lezrag.conf <<CONF
# Lezrag home DNS
interface=eth0
bind-interfaces
listen-address=$IP
no-resolv
server=192.168.100.1
server=1.1.1.1
server=8.8.8.8
cache-size=10000
domain-needed
bogus-priv
log-queries
log-facility=/var/log/lezrag-dns/queries.log
hostsdir=/var/lib/lezrag-dns
CONF
cat > /etc/logrotate.d/lezrag-dns <<'ROT'
/var/log/lezrag-dns/queries.log {
    daily
    rotate 2
    copytruncate
    missingok
    notifempty
    create 0644 dnsmasq adm
}
ROT
systemctl enable dnsmasq >/dev/null 2>&1
systemctl restart dnsmasq
sleep 1
systemctl is-active dnsmasq
echo "DNS on $IP"
