#!/bin/sh
# CT 100 web-apps -> commercial-apps: public web apps. Coolify deploys them; nginx stands in front on 80/443 so a
# flood or a crashed app can't take everything down; Cloudflare Tunnel (and DuckDNS) publish them.
. "$(dirname "$0")/common.sh"
ID=100
rename_ct $ID commercial-apps
describe_ct $ID apps \
  "Public web apps. Coolify deploys them from Git; nginx in front limits abuse and shows a fallback page when an app is down; Cloudflare Tunnel and DuckDNS publish them." \
  "تطبيقات الويب العامة. ينشرها Coolify من Git، وnginx في الواجهة يحدّ من الضغط ويعرض صفحة بديلة عند تعطل تطبيق، وتنشرها Cloudflare Tunnel وDuckDNS."

# 1. the old Laravel test app goes (the owner's choice; it stays in the vzdump backup of CT 100)
pct exec $ID -- sh -s <<'IN'
set -eu
export DEBIAN_FRONTEND=noninteractive
rm -f /etc/nginx/sites-enabled/laravel /etc/nginx/sites-available/laravel
rm -rf /var/www/mon_application
systemctl disable -q --now mariadb php8.2-fpm 2>/dev/null || true
apt-get purge -y -qq 'mariadb-server*' 'mariadb-client*' 'php8.2*' >/dev/null 2>&1 || true
apt-get autoremove -y -qq >/dev/null 2>&1 || true
rm -rf /var/lib/mysql
IN

# 2. nginx in front of Coolify's Traefik
pct exec $ID -- sh -s <<'IN'
set -eu
export DEBIAN_FRONTEND=noninteractive
apt-get update -qq && apt-get install -y -qq libnginx-mod-stream >/dev/null
mkdir -p /var/www/front /etc/nginx/stream.d
cat > /var/www/front/maintenance.html <<'H'
<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Back soon</title><style>body{margin:0;height:100vh;display:grid;place-items:center;background:#17181b;color:#e8eaed;
font-family:system-ui,sans-serif;text-align:center}h1{font-weight:600}p{color:#8b9098}</style></head>
<body><div><h1>Back in a moment</h1><p>This app is restarting. Please try again shortly.</p>
<p dir="rtl">التطبيق يُعاد تشغيله. حاول بعد قليل.</p></div></body></html>
H
cat > /etc/nginx/sites-available/front <<'N'
# Front door for every Coolify app on plain HTTP (Traefik behind it on 127.0.0.1:8081)
limit_req_zone $binary_remote_addr zone=front_req:10m rate=30r/s;
limit_conn_zone $binary_remote_addr zone=front_conn:10m;
map $http_upgrade $front_upgrade { default upgrade; '' close; }
upstream traefik_http { server 127.0.0.1:8081 max_fails=3 fail_timeout=10s; keepalive 32; }
server {
    listen 80 default_server;
    listen [::]:80 default_server;
    server_name _;
    client_max_body_size 200m;
    limit_req zone=front_req burst=80 nodelay;
    limit_conn front_conn 60;
    limit_req_status 429;
    limit_conn_status 429;
    location / {
        proxy_pass http://traefik_http;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection $front_upgrade;
        proxy_connect_timeout 5s;
        proxy_read_timeout 300s;
        proxy_next_upstream error timeout http_502 http_503 http_504;
        proxy_intercept_errors on;
        error_page 502 503 504 = /maintenance.html;
    }
    location = /maintenance.html { root /var/www/front; internal; }
}
N
ln -sf /etc/nginx/sites-available/front /etc/nginx/sites-enabled/front
cat > /etc/nginx/stream.d/front.conf <<'N'
# HTTPS passes through untouched (Coolify keeps its certificates); nginx only limits connections per address
limit_conn_zone $binary_remote_addr zone=front_tls:10m;
upstream traefik_https { server 127.0.0.1:8443 max_fails=3 fail_timeout=10s; }
server {
    listen 443;
    listen [::]:443;
    proxy_pass traefik_https;
    proxy_protocol on;            # Traefik still sees the visitor's real address
    limit_conn front_tls 100;
    proxy_connect_timeout 5s;
    proxy_timeout 600s;
}
N
grep -q '^stream' /etc/nginx/nginx.conf || printf '\nstream {\n    include /etc/nginx/stream.d/*.conf;\n}\n' >> /etc/nginx/nginx.conf
mkdir -p /etc/systemd/system/nginx.service.d
printf '[Service]\nRestart=always\nRestartSec=2\n' > /etc/systemd/system/nginx.service.d/restart.conf
systemctl daemon-reload

# Traefik moves behind nginx: loopback ports, proxy protocol from nginx, no HTTP/3 (UDP can't pass nginx here)
C=/data/coolify/proxy/docker-compose.yml
[ -f $C.before-nginx ] || cp $C $C.before-nginx
python3 - "$C" <<'PY'
import sys
p = sys.argv[1]; s = open(p).read()
s = s.replace("      - '80:80'\n", "      - '127.0.0.1:8081:80'\n").replace("      - '443:443'\n", "      - '127.0.0.1:8443:443'\n")
s = s.replace("      - '443:443/udp'\n", "").replace("      - '8080:8080'\n", "      - '127.0.0.1:8090:8080'\n")
s = s.replace("      - '--entrypoints.https.http3'\n", "")
trust = "10.0.0.0/8,172.16.0.0/12,127.0.0.1/32"
add = (f"      - '--entrypoints.https.proxyProtocol.trustedIPs={trust}'\n"
       f"      - '--entrypoints.http.forwardedHeaders.trustedIPs={trust}'\n")
if "proxyProtocol" not in s:
    s = s.replace("      - '--entrypoints.https.address=:443'\n", "      - '--entrypoints.https.address=:443'\n" + add)
open(p, "w").write(s)
PY
cd /data/coolify/proxy && docker compose up -d --force-recreate >/dev/null 2>&1
nginx -t
systemctl restart nginx
IN

# 3. Cloudflare Tunnel's connector, waiting for the owner's tunnel token
pct exec $ID -- sh -s <<'IN'
set -eu
if ! command -v cloudflared >/dev/null; then
  mkdir -p --mode=0755 /usr/share/keyrings
  curl -fsSL https://pkg.cloudflare.com/cloudflare-main.gpg -o /usr/share/keyrings/cloudflare-main.gpg
  echo 'deb [signed-by=/usr/share/keyrings/cloudflare-main.gpg] https://pkg.cloudflare.com/cloudflared bookworm main' > /etc/apt/sources.list.d/cloudflared.list
  apt-get update -qq && apt-get install -y -qq cloudflared >/dev/null
fi
IN
echo "commercial-apps ready"
