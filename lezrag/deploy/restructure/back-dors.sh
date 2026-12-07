#!/bin/sh
# CT 200 storage-server -> back-dors: every web app's data in one place.
. "$(dirname "$0")/common.sh"
ID=200
rename_ct $ID back-dors
describe_ct $ID data \
  "Data for the web apps: MariaDB, PostgreSQL, Redis, MinIO (S3 files) and FileBrowser on the 600 GB disk." \
  "بيانات تطبيقات الويب: MariaDB وPostgreSQL وRedis وMinIO (ملفات S3) وFileBrowser على قرص 600 جيجابايت."
pct set $ID --memory 4096 --cores 2
pct exec $ID -- sh -s <<'IN'
set -eu
export DEBIAN_FRONTEND=noninteractive
apt-get update -qq && apt-get install -y -qq postgresql redis-server curl openssl >/dev/null
CRED=/root/credentials.txt; touch $CRED; chmod 600 $CRED
pw() { openssl rand -base64 24 | tr -d '/+=' | cut -c1-24; }
# PostgreSQL: reachable from the servers' network, passwords required
PGV=$(ls /etc/postgresql); PGC=/etc/postgresql/$PGV/main
sed -i "s/^#\?listen_addresses.*/listen_addresses = '*'/" $PGC/postgresql.conf
grep -q "192.168.100.0/24" $PGC/pg_hba.conf || echo "host all all 192.168.100.0/24 scram-sha-256" >> $PGC/pg_hba.conf
systemctl restart postgresql
if ! grep -q '^postgres_admin' $CRED; then
  P=$(pw); su - postgres -c "psql -qc \"DO \\\$\\\$ BEGIN IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname='admin') THEN CREATE ROLE admin LOGIN SUPERUSER PASSWORD '$P'; END IF; END \\\$\\\$;\""
  echo "postgres_admin  admin / $P  (192.168.100.50:5432)" >> $CRED
fi
# Redis: on the network with a password
if ! grep -q '^redis' $CRED; then
  P=$(pw)
  sed -i "s/^bind .*/bind 0.0.0.0 ::/; s/^# *requirepass .*/requirepass $P/; s/^requirepass .*/requirepass $P/" /etc/redis/redis.conf
  echo "redis  password $P  (192.168.100.50:6379)" >> $CRED
fi
systemctl enable -q redis-server; systemctl restart redis-server
# MinIO: S3 storage for the apps' files
if [ ! -x /usr/local/bin/minio ]; then
  curl -fsSL https://dl.min.io/server/minio/release/linux-amd64/minio -o /usr/local/bin/minio && chmod +x /usr/local/bin/minio
fi
mkdir -p /srv/storage/s3-data
if [ ! -f /etc/default/minio ]; then
  P=$(pw); printf 'MINIO_ROOT_USER=admin\nMINIO_ROOT_PASSWORD=%s\n' "$P" > /etc/default/minio; chmod 600 /etc/default/minio
  echo "minio  admin / $P  (API 192.168.100.50:9000, console :9001)" >> $CRED
fi
cat > /etc/systemd/system/minio.service <<'U'
[Unit]
Description=MinIO S3 storage
After=network-online.target
[Service]
EnvironmentFile=/etc/default/minio
ExecStart=/usr/local/bin/minio server /srv/storage/s3-data --address :9000 --console-address :9001
Restart=always
RestartSec=3
LimitNOFILE=65536
[Install]
WantedBy=multi-user.target
U
systemctl daemon-reload; systemctl enable -q --now minio
# MariaDB already listens on the network; a home for the old databases' dumps
mkdir -p /srv/backups; chmod 700 /srv/backups
IN
echo "back-dors ready"
