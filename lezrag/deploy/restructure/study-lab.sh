#!/bin/sh
# CT 201 build-server (empty) -> study-lab: a sandbox that does everything.
. "$(dirname "$0")/common.sh"
ID=201
rename_ct $ID study-lab
describe_ct $ID lab \
  "Study sandbox that does everything: Docker, web apps (nginx, Node, PHP, Python) and databases (MariaDB, PostgreSQL, Redis). Safe to break." \
  "مختبر للدراسة يفعل كل شيء: Docker وتطبيقات الويب (nginx وNode وPHP وPython) وقواعد البيانات (MariaDB وPostgreSQL وRedis). يمكن تجربته وكسره بأمان."
pct set $ID --memory 4096 --cores 4 --features nesting=1,keyctl=1
pct exec $ID -- sh -s <<'IN'
set -eu
export DEBIAN_FRONTEND=noninteractive
apt-get update -qq
apt-get install -y -qq docker.io docker-compose nginx mariadb-server postgresql redis-server \
  php-fpm php-mysql php-pgsql php-cli composer nodejs npm python3-venv python3-pip git curl build-essential >/dev/null
systemctl enable -q --now docker nginx mariadb postgresql redis-server
# the databases stay on this server only (Debian's defaults: localhost); open them yourself when a lesson needs it
IN
echo "study-lab ready"
