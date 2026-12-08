#!/bin/bash
# Runs INSIDE container 202 as root, after the source was copied to /opt/jarvis/src.
# Idempotent: safe to re-run to upgrade the code. Never overwrites existing values.
set -euo pipefail
SRC=/opt/jarvis/src
D=$SRC/deploy
export DEBIAN_FRONTEND=noninteractive LC_ALL=C.UTF-8

echo "==> packages"
apt-get update -qq
apt-get install -y -qq python3-venv curl ca-certificates sqlite3 openssl openssh-client >/dev/null

echo "==> user and directories"
id jarvis >/dev/null 2>&1 || useradd --system --home-dir /var/lib/jarvis --shell /usr/sbin/nologin jarvis
install -d -o jarvis -g jarvis -m 750 /var/lib/jarvis
install -d -o root -g jarvis -m 750 /etc/jarvis
install -d -o jarvis -g jarvis -m 750 /etc/jarvis/runbooks

# config files: install once, then only append keys that are missing
merge_env() {  # merge_env <template> <target>
    local tpl=$1 dst=$2
    [ -f "$dst" ] || { install -o root -g jarvis -m 640 "$tpl" "$dst"; return; }
    local added=0
    while IFS= read -r line; do
        [[ "$line" =~ ^([A-Z_][A-Z0-9_]*)= ]] || continue
        grep -q "^${BASH_REMATCH[1]}=" "$dst" || { echo "$line" >> "$dst"; added=$((added + 1)); }
    done < "$tpl"
    [ $added -eq 0 ] || echo "    $added new setting(s) appended to $dst"
}
merge_env "$D/jarvis.env" /etc/jarvis/jarvis.env
merge_env "$D/secrets.env.example" /etc/jarvis/secrets.env
for rb in "$D"/runbooks/*.md; do
    [ -e "/etc/jarvis/runbooks/$(basename "$rb")" ] || install -o jarvis -g jarvis -m 640 "$rb" /etc/jarvis/runbooks/
done

echo "==> python venv"
[ -x /opt/jarvis/venv/bin/python ] || python3 -m venv /opt/jarvis/venv
/opt/jarvis/venv/bin/pip install -q --upgrade pip
/opt/jarvis/venv/bin/pip install -q --upgrade "$SRC"
install -m 755 "$D/jarvis-wrapper.sh" /usr/local/bin/jarvis

echo "==> SSH key for the restricted host helper"
install -d -o jarvis -g jarvis -m 700 /var/lib/jarvis/.ssh
[ -f /var/lib/jarvis/.ssh/id_ed25519 ] || \
    runuser -u jarvis -- ssh-keygen -q -t ed25519 -N "" -C "jarvis@202" -f /var/lib/jarvis/.ssh/id_ed25519
HOST=$(grep '^JARVIS_HOST_SSH=' /etc/jarvis/jarvis.env | cut -d@ -f2)
ssh-keyscan -t ed25519 "$HOST" 2>/dev/null > /var/lib/jarvis/.ssh/known_hosts
chown jarvis:jarvis /var/lib/jarvis/.ssh/known_hosts

echo "==> API token"
if ! grep -q '^JARVIS_API_TOKEN=.\+' /etc/jarvis/secrets.env; then
    sed -i "s|^JARVIS_API_TOKEN=.*|JARVIS_API_TOKEN=$(openssl rand -hex 24)|" /etc/jarvis/secrets.env
    echo "    generated (read it with: grep JARVIS_API_TOKEN /etc/jarvis/secrets.env)"
fi

echo "==> ntfy"
if ! command -v ntfy >/dev/null; then
    install -d -m 755 /etc/apt/keyrings
    curl -fsSL -o /etc/apt/keyrings/ntfy.gpg https://archive.ntfy.sh/apt/keyring.gpg
    echo "deb [arch=amd64 signed-by=/etc/apt/keyrings/ntfy.gpg] https://archive.ntfy.sh/apt stable main" \
        > /etc/apt/sources.list.d/ntfy.list
    apt-get update -qq
    apt-get install -y -qq ntfy >/dev/null
fi
IP=$(ip -4 -o addr show eth0 | awk '{print $4}' | cut -d/ -f1)
HTTPS_BASE=$(grep -s '^base-url: "https://' /etc/ntfy/server.yml || true)   # set by host_ts_serve.sh: keep it
sed "s|__IP__|$IP|" "$D/ntfy-server.yml" > /etc/ntfy/server.yml
[ -z "$HTTPS_BASE" ] || sed -i "s|^base-url:.*|$HTTPS_BASE|" /etc/ntfy/server.yml
install -d -o ntfy -g ntfy /var/cache/ntfy /var/lib/ntfy
systemctl enable -q ntfy
systemctl restart ntfy
sleep 2
if ! grep -q '^NTFY_TOKEN=tk_' /etc/jarvis/secrets.env; then
    if ! ntfy user list 2>&1 | grep -q '^user jarvis'; then
        NTFY_PASSWORD=$(openssl rand -base64 24) ntfy user add jarvis >/dev/null
    fi
    ntfy access jarvis jarvis read-write >/dev/null
    TOKEN=$(ntfy token add jarvis 2>&1 | grep -o 'tk_[A-Za-z0-9]*')
    sed -i "s|^NTFY_TOKEN=.*|NTFY_TOKEN=$TOKEN|" /etc/jarvis/secrets.env
    echo "    ntfy token written to secrets.env"
fi
if ! grep -q '^NTFY_READ_TOKEN=tk_' /etc/jarvis/secrets.env; then   # the phone app: read-only, topic jarvis
    if ! ntfy user list 2>&1 | grep -q '^user phone'; then
        NTFY_PASSWORD=$(openssl rand -base64 24) ntfy user add phone >/dev/null
    fi
    ntfy access phone jarvis read-only >/dev/null
    TOKEN=$(ntfy token add phone 2>&1 | grep -o 'tk_[A-Za-z0-9]*')
    grep -q '^NTFY_READ_TOKEN=' /etc/jarvis/secrets.env || echo 'NTFY_READ_TOKEN=' >> /etc/jarvis/secrets.env
    sed -i "s|^NTFY_READ_TOKEN=.*|NTFY_READ_TOKEN=$TOKEN|" /etc/jarvis/secrets.env
    echo "    ntfy read token for the phone written to secrets.env"
fi

echo "==> systemd"
for u in jarvis-monitor.service jarvis-monitor.timer jarvis-summary.service jarvis-summary.timer jarvis-api.service; do
    install -m 644 "$D/$u" /etc/systemd/system/$u
done
systemctl daemon-reload
systemctl enable -q --now jarvis-monitor.timer jarvis-summary.timer jarvis-api.service
systemctl restart jarvis-api.service

echo "==> done. ntfy: http://$IP/jarvis   phone page: http://$IP:8080"
