#!/bin/bash
# Runs on the Proxmox HOST as root. Idempotent.
#  - user jarvis@pve with two API tokens:
#      monitor   role PVEAuditor (read-only)
#      operator  role JarvisOperator (power + snapshots + rollback; no delete/config/shell)
#    secrets are written straight into container 202's secrets.env, never printed
#  - the restricted log helper, and Jarvis's SSH key locked to it
set -euo pipefail
VMID=202
USER=jarvis@pve
OPERATOR_PRIVS="VM.Audit,VM.PowerMgmt,VM.Snapshot,VM.Snapshot.Rollback,Datastore.Audit,Datastore.AllocateSpace,Sys.Audit"

pveum user list --output-format json | grep -q "\"$USER\"" \
    || pveum user add "$USER" --comment "Jarvis agent"

if pveum role list --output-format json | grep -q '"JarvisOperator"'; then
    pveum role modify JarvisOperator --privs "$OPERATOR_PRIVS"
else
    pveum role add JarvisOperator --privs "$OPERATOR_PRIVS"
fi
# user may hold both roles; each token is narrowed to one of them (privsep)
pveum acl modify / --users "$USER" --roles PVEAuditor,JarvisOperator

pct push $VMID /etc/pve/pve-root-ca.pem /etc/jarvis/pve-root-ca.pem --perms 644

make_token() {  # make_token <token-name> <role> <secrets-var>
    local name=$1 role=$2 var=$3 secret
    if pct exec $VMID -- grep -q "^$var=.\+" /etc/jarvis/secrets.env; then
        echo "token $USER!$name: secret already present in container $VMID"
    else
        pveum user token remove "$USER" "$name" >/dev/null 2>&1 || true
        secret=$(pveum user token add "$USER" "$name" --privsep 1 --comment "Jarvis $name" --output-format json \
            | python3 -c 'import sys, json; print(json.load(sys.stdin)["value"])')
        if pct exec $VMID -- grep -q "^$var=" /etc/jarvis/secrets.env; then
            printf '%s\n' "$secret" | pct exec $VMID -- sh -c \
                "read -r s; sed -i \"s|^$var=.*|$var=\$s|\" /etc/jarvis/secrets.env"
        else
            printf '%s\n' "$secret" | pct exec $VMID -- sh -c "read -r s; echo \"$var=\$s\" >> /etc/jarvis/secrets.env"
        fi
        echo "token $USER!$name created, secret written to container $VMID"
    fi
    pveum acl modify / --tokens "$USER!$name" --roles "$role"
    pveum user token permissions "$USER" "$name" --path / --output-format json \
        | python3 -c "import sys, json; p = json.load(sys.stdin).get('/', {}); print('  $name privileges:', ', '.join(sorted(p)))"
}
make_token monitor PVEAuditor PVE_TOKEN_SECRET
make_token operator JarvisOperator PVE_OPERATOR_TOKEN_SECRET

# --- restricted log helper ---------------------------------------------------------
install -m 755 /dev/stdin /usr/local/sbin/jarvis-host-helper <<'HELPER'
__HELPER__
HELPER

PUB=$(pct exec $VMID -- cat /var/lib/jarvis/.ssh/id_ed25519.pub)
JARVIS_IP=$(pct exec $VMID -- sh -c "ip -4 -o addr show eth0 | awk '{print \$4}' | cut -d/ -f1")
LINE="restrict,from=\"$JARVIS_IP\",command=\"/usr/local/sbin/jarvis-host-helper\" $PUB"
AK=/root/.ssh/authorized_keys
KEYBODY=$(echo "$PUB" | awk '{print $2}')
if grep -qF "$KEYBODY" "$AK"; then
    grep -vF "$KEYBODY" "$AK" > /tmp/ak.$$ || true
    cat /tmp/ak.$$ > "$AK"; rm -f /tmp/ak.$$
fi
echo "$LINE" >> "$AK"
echo "Jarvis SSH key authorized for the helper only (from $JARVIS_IP)"
