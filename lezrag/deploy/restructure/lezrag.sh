#!/bin/sh
# CT 202 jarvis -> lezrag (the agent's own container; only its name and notes change)
. "$(dirname "$0")/common.sh"
ID=202
rename_ct $ID lezrag
describe_ct $ID agent \
  "Lezrag, the AI agent: watches the server and the network, answers in the app and by phone, asks before risky actions." \
  "لزرگ، الوكيل الذكي: يراقب السيرفر والشبكة، ويجيب في التطبيق وبالهاتف، ويطلب الموافقة قبل أي فعل خطِر."
E=/etc/jarvis/jarvis.env
pct exec $ID -- sed -i \
  -e 's#^JARVIS_SERVICES=.*#JARVIS_SERVICES=apps-front=192.168.100.49:80,apps-https=192.168.100.49:443,coolify=192.168.100.49:8000,mariadb=192.168.100.50:3306,postgres=192.168.100.50:5432,redis=192.168.100.50:6379,filebrowser=192.168.100.50:8080#' \
  -e 's#^JARVIS_SNAPSHOT_BEFORE_STOP=.*#JARVIS_SNAPSHOT_BEFORE_STOP=100,200#' $E
echo "lezrag renamed"
