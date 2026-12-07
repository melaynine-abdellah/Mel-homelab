# 5. Serveur d'Applications Web (LXC 100 - Coolify PaaS Engine)

![Coolify Self-Hosted PaaS](../assets/logos/coolify_logo.png)

### 1. Conception technique de l'environnement d'hébergement
* Conteneur **Debian 12 non privilégié** (Unprivileged) pour empêcher toute évasion vers l'hôte physique.
* Activation des fonctionnalités `nesting=1` et `keyctl=1` indispensables au fonctionnement du démon Docker et du pilote de stockage `overlay2` à l'intérieur d'un conteneur LXC.
* Déploiement de **Coolify** (alternative open-source à Heroku/Vercel) pour la gestion automatisée des applications via Git (CI/CD) et l'orchestration des bases de données (PostgreSQL, MySQL, Redis, MongoDB).

### 2. Script de déploiement automatisé :
```bash
#!/bin/bash

# Script : 02_deploy_web_apps_server.sh
# Rôle   : Provisionnement du conteneur LXC 100 et installation de Coolify


set -e

TEMPLATE=$(pveam list local | grep debian-12 | tail -n 1 | awk '{print $1}')
STORAGE=$(pvesm status -content rootdir | awk 'NR>1 {print $1; exit}')

echo "==> Création du conteneur LXC 100 (8 Go RAM, 4 cœurs, 80 Go Disque)..."
pct create 100 "$TEMPLATE" \
  --hostname web-apps \
  --cores 4 \
  --memory 8192 \
  --swap 2048 \
  --storage "$STORAGE" \
  --rootfs "${STORAGE}:80" \
  --net0 name=eth0,bridge=vmbr0,ip=dhcp,firewall=1 \
  --features nesting=1,keyctl=1 \
  --unprivileged 1 \
  --onboot 1

echo "==> Démarrage du conteneur..."
pct start 100
sleep 5

echo "==> Installation de Docker et de Coolify..."
pct exec 100 -- bash -c "apt update && apt install -y curl ca-certificates"
pct exec 100 -- bash -c "curl -fsSL https://cdn.coollabs.io/coolify/install.sh | bash"

echo "==> Adresse IP du serveur d'applications :"
pct exec 100 -- ip -4 addr show eth0 | grep inet | awk '{print $2}' | cut -d/ -f1
```

* **Accès au tableau de bord :** `http://192.168.100.49:8000` (sélectionner `This machine` lors de l'onboarding initial).
