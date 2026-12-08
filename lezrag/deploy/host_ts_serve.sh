#!/bin/bash
# Runs on the Proxmox HOST: ssh mel 'bash -s' < deploy/host_ts_serve.sh   (safe to re-run)
# Puts Lezrag behind HTTPS on the tailnet with `tailscale serve` (free, real Let's Encrypt certificate):
#   https://<host>.<tailnet>.ts.net        -> CT 202 :8080  (API + web console)
#   https://<host>.<tailnet>.ts.net:8443   -> CT 202 :80    (ntfy)
# Nothing is opened to the internet: serve answers only on the tailnet (Funnel stays off).
# Needs, once, in the Tailscale admin console (DNS page): MagicDNS on, and "HTTPS Certificates" enabled.
set -euo pipefail
CT=${CT:-202}
CT_IP=${CT_IP:-192.168.100.53}

st=$(tailscale status --self --json)
DNS=$(printf '%s' "$st" | python3 -c 'import sys,json; print(json.load(sys.stdin)["Self"]["DNSName"].rstrip("."))')
CERTS=$(printf '%s' "$st" | python3 -c 'import sys,json; print(len(json.load(sys.stdin).get("CertDomains") or []))')
if [ "$CERTS" = 0 ]; then
    echo "HTTPS certificates are off for this tailnet."
    echo "Turn them on in the Tailscale admin console: DNS > HTTPS Certificates > Enable, then run this again."
    exit 1
fi

echo "==> tailscale serve"
tailscale serve --bg --https=443  "http://$CT_IP:8080" >/dev/null
tailscale serve --bg --https=8443 "http://$CT_IP:80"   >/dev/null
tailscale serve status

echo "==> CT $CT: public addresses"
pct exec "$CT" -- sed -i \
    -e "s|^JARVIS_API_PUBLIC_URL=.*|JARVIS_API_PUBLIC_URL=https://$DNS|" /etc/jarvis/jarvis.env
pct exec "$CT" -- sed -i -e "s|^base-url:.*|base-url: \"https://$DNS:8443\"|" /etc/ntfy/server.yml
pct exec "$CT" -- systemctl restart ntfy jarvis-api

TS_IP=$(tailscale ip -4 | head -1)
for p in 443 8443; do   # the first request also fetches the certificate, so give it time
    path=/; [ $p = 8443 ] && path=/v1/health
    code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 60 --resolve "$DNS:$p:$TS_IP" "https://$DNS:$p$path" || true)
    echo "    https://$DNS:$p$path -> $code"
done
echo "In the app: Settings > Server address = https://$DNS"
