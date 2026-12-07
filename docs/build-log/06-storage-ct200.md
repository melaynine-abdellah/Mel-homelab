# 6. Dedicated storage server (LXC 200, FileBrowser and MinIO S3)

![FileBrowser Web Manager](../assets/logos/filebrowser_banner.png)

![MinIO High Performance Object Storage](../assets/logos/minio_logo.png)

### 1. How the storage server is laid out
**600 GB** of the HDD go to this separate server:
1. **FileBrowser (port 8080):** a very light web file manager (under 20 MB of RAM) to store, organise and share
   personal documents from a browser.
2. **MinIO object storage (ports 9000 and 9001):** a high-performance object storage server compatible with the
   **Amazon S3 API**. The web applications upload their media and backups to it, decoupled from the apps themselves.

### 2. Automated provisioning script
```bash
#!/bin/bash

# Script : 03_deploy_storage_server.sh
# Purpose: provision 600 GB, deploy FileBrowser and MinIO

set -e

TEMPLATE=$(pveam list local | grep debian-12 | tail -n 1 | awk '{print $1}')
STORAGE=$(pvesm status -content rootdir | awk 'NR>1 {print $1; exit}')

echo "==> Creating LXC container 200 (600 GB of storage, 3 GB RAM)..."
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

echo "==> Deploying and securing the storage services..."
pct exec 200 -- bash -c "
apt update && apt install -y curl wget
mkdir -p /srv/storage/personal /srv/storage/s3-data

# 1. Install FileBrowser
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
/usr/local/bin/filebrowser users add admin <YOUR_SECURE_PASSWORD> --perm.admin -d /srv/storage/filebrowser.db
systemctl daemon-reload
systemctl enable --now filebrowser

# 2. Install MinIO S3
wget -q https://dl.min.io/server/minio/release/linux-amd64/minio -O /usr/local/bin/minio
chmod +x /usr/local/bin/minio

cat << 'EOF' > /etc/systemd/system/minio.service
[Unit]
Description=MinIO S3 Storage
After=network.target

[Service]
User=root
Environment=\"MINIO_ROOT_USER=admin\"
Environment=\"MINIO_ROOT_PASSWORD=<YOUR_SECURE_PASSWORD>\"
ExecStart=/usr/local/bin/minio server /srv/storage/s3-data --address \":9000\" --console-address \":9001\"
Restart=always

[Install]
WantedBy=multi-user.target
EOF

systemctl daemon-reload
systemctl enable --now minio
"

echo "==> Storage server running."
```

### 3. Example integration (TypeScript / S3 SDK)
The applications deployed in Coolify talk to the storage server directly over the internal network:
```typescript
import { S3Client, PutObjectCommand } from "@aws-sdk/client-s3";

const s3Client = new S3Client({
  endpoint: "http://CT200_IP:9000",
  region: "us-east-1",
  credentials: {
    accessKeyId: "admin",
    secretAccessKey: "<YOUR_SECURE_PASSWORD>",
  },
  forcePathStyle: true,
});
```
