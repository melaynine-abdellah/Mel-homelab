# 4. Script d'Automatisation Post-Installation (Proxmox Host Optimization)

Une fois Proxmox installé, la gestion s'effectue via un terminal distant :
```bash
ssh root@192.168.100.42
```

Ce script configure les dépôts gratuits, désactive les alertes payantes, met à jour le système et télécharge le modèle de conteneur Debian 12 :

```bash
#!/bin/bash

# Script : 01_proxmox_post_install.sh
# Rôle   : Configuration des dépôts communautaires et mise à jour du système

set -e

echo "==> 1. Désactivation des dépôts d'entreprise et activation du dépôt gratuit..."
sed -i 's/^deb/#deb/' /etc/apt/sources.list.d/pve-enterprise.list 2>/dev/null || true
sed -i 's/^deb/#deb/' /etc/apt/sources.list.d/ceph.sources 2>/dev/null || true

cat << 'EOF' > /etc/apt/sources.list.d/pve-no-subscription.sources
Types: deb
URIs: http://download.proxmox.com/debian/pve
Suites: trixie
Components: pve-no-subscription
Signed-By: /usr/share/keyrings/proxmox-archive-keyring.gpg
EOF

echo "==> 2. Mise à jour complète des paquets système..."
apt update && apt dist-upgrade -y

echo "==> 3. Téléchargement du modèle de conteneur LXC (Debian 12)..."
pveam update
DEBIAN_TEMPLATE=$(pveam available | grep debian-12-standard | head -n 1 | awk '{print $2}')
pveam download local "$DEBIAN_TEMPLATE"

echo "==> Hôte Proxmox configuré avec succès !"
```
