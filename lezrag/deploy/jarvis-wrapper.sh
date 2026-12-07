#!/bin/sh
# /usr/local/bin/jarvis: always run as the jarvis user so the database keeps one owner.
export LC_ALL="${LC_ALL:-C.UTF-8}"
if [ "$(id -u)" = 0 ]; then
    exec runuser -u jarvis -- /opt/jarvis/venv/bin/jarvis "$@"
fi
exec /opt/jarvis/venv/bin/jarvis "$@"
