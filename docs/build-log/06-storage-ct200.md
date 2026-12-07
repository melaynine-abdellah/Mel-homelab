# 6. Serveur de Stockage Dédié (LXC 200 - FileBrowser & MinIO S3)

![FileBrowser Web Manager](../assets/logos/filebrowser_banner.png)

![MinIO High Performance Object Storage](../assets/logos/minio_logo.png)

### 1. Architecture du pôle stockage
Attribution de **600 Go** du disque HDD à ce serveur indépendant :
1. **FileBrowser (Port 8080) :** Gestionnaire de fichiers Web ultra-léger (< 20 Mo de RAM) pour le stockage, l'organisation et le partage direct des documents personnels via navigateur.
2. **MinIO Object Storage (Ports 9000 & 9001) :** Serveur de stockage objet compatible **Amazon S3 API** haute performance. Vos applications Web y téléversent leurs fichiers multimédias et sauvegardes de manière découplée.

### 2. Script de provisionnement automatisé :
```bash
#!/bin/bash

# Script : 03_deploy_storage_server.sh
# Rôle   : Provisionnement de 600 Go, déploiement de FileBrowser et de MinIO

set -e

TEMPLATE=$(pveam list local | grep debian-12 | tail -n 1 | awk '{print $1}')
STORAGE=$(pvesm status -content rootdir | awk 'NR>1 {print $1; exit}')

echo "==> Création du conteneur LXC 200 (600 Go de stockage, 3 Go RAM)..."
pct create 200 "$TEMPLATE" \
  --hostname storage-server \
  --cores 2 \
  --memory 3072 \
  --swap 1024 \
  --storage "$STORAGE" \
  --rootfs "${STORAGE}:600" \
  --net0 name=eth0,bridge=vmbr0,ip=dhcp,firewall=1 \
  --features nesting=1,keyctl=1 \
  --unprivileged 1 \
  --onboot 1

pct start 200
sleep 5

echo "==> Déploiement et sécurisation des services de stockage..."
pct exec 200 -- bash -c "
apt update && apt install -y curl wget
mkdir -p /srv/storage/personal /srv/storage/s3-data

# 1. Installation de FileBrowser
curl -fsSL https://raw.githubusercontent.com/filebrowser/get/master/get.sh | bash

cat << 'EOF' > /etc/systemd/system/filebrowser.service
[Unit]
Description=FileBrowser Storage Manager
After=network.target

[Service]
User=root
ExecStart=/usr/local/bin/filebrowser -r /srv/storage/personal -a 0.0.0.0 -p 8080 -d /srv/storage/filebrowser.db
Restart=always

[Install]
WantedBy=multi-user.target
EOF

/usr/local/bin/filebrowser config init -d /srv/storage/filebrowser.db
/usr/local/bin/filebrowser users add <UTILISATEUR> <VOTRE_MOT_DE_PASSE_SECURISE> --perm.admin -d /srv/storage/filebrowser.db
systemctl daemon-reload
systemctl enable --now filebrowser

# 2. Installation de MinIO S3
wget -q https://dl.min.io/server/minio/release/linux-amd64/minio -O /usr/local/bin/minio
chmod +x /usr/local/bin/minio

cat << 'EOF' > /etc/systemd/system/minio.service
[Unit]
Description=MinIO S3 Storage
After=network.target

[Service]
User=root
Environment=\"MINIO_ROOT_USER=<UTILISATEUR>\"
Environment=\"MINIO_ROOT_PASSWORD=<VOTRE_MOT_DE_PASSE_SECURISE>\"
ExecStart=/usr/local/bin/minio server /srv/storage/s3-data --address \":9000\" --console-address \":9001\"
Restart=always

[Install]
WantedBy=multi-user.target
EOF

systemctl daemon-reload
systemctl enable --now minio
"

echo "==> Pôle de stockage opérationnel !"
```

### 3. Exemple d'intégration logicielle (TypeScript / S3 SDK) :
Vos applications déployées dans Coolify communiquent directement avec le serveur de stockage via le réseau virtuel interne :
```typescript
import { S3Client, PutObjectCommand } from "@aws-sdk/client-s3";

const s3Client = new S3Client({
  endpoint: "http://data.lan:9000",
  region: "us-east-1",
  credentials: {
    accessKeyId: "<UTILISATEUR>",
    secretAccessKey: "<VOTRE_MOT_DE_PASSE_SECURISE>",
  },
  forcePathStyle: true,
});
```
