# 5. Web application server (LXC 100, the Coolify PaaS engine)

![Coolify Self-Hosted PaaS](../assets/logos/coolify_logo.png)

### 1. How the hosting environment is designed
* An **unprivileged Debian 12** container, so nothing can escape to the physical host.
* The `nesting=1` and `keyctl=1` features turned on: the Docker daemon and the `overlay2` storage driver need them to
  run inside an LXC container.
* **Coolify** (an open-source alternative to Heroku/Vercel) deployed to manage applications from Git (CI/CD) and run
  databases (PostgreSQL, MySQL, Redis, MongoDB).

### 2. Automated deployment script
```bash
#!/bin/bash

# Script : 02_deploy_web_apps_server.sh
# Purpose: create LXC container 100 and install Coolify


set -e

TEMPLATE=$(pveam list local | grep debian-12 | tail -n 1 | awk '{print $1}')
STORAGE=$(pvesm status -content rootdir | awk 'NR>1 {print $1; exit}')

echo "==> Creating LXC container 100 (8 GB RAM, 4 cores, 80 GB disk)..."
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

echo "==> Starting the container..."
pct start 100
sleep 5

echo "==> Installing Docker and Coolify..."
pct exec 100 -- bash -c "apt update && apt install -y curl ca-certificates"
pct exec 100 -- bash -c "curl -fsSL https://cdn.coollabs.io/coolify/install.sh | bash"

echo "==> IP address of the application server:"
pct exec 100 -- ip -4 addr show eth0 | grep inet | awk '{print $2}' | cut -d/ -f1
```

* **The dashboard:** `http://CT100_IP:8000` (choose `This machine` during the first onboarding).
