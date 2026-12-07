#!/bin/sh
# Install the command guides on the host and in each container:
#   /root/COMMANDS.md  = <server>.md followed by common.md
#   /usr/local/bin/cmds = the viewer
# Run from the Mac: ./deploy.sh   (uses the "mel" SSH alias; HOST=... to change it)
set -eu
cd "$(dirname "$0")"
HOST=${HOST:-mel}

# The guides in the repository use placeholders (HOST_IP, CT100_IP...). addresses.env, kept out of git, holds the
# real values as NAME=address lines; they are put back on the way to the servers.
fill() {
    if [ -f addresses.env ]; then
        sed "$(sed -n 's/^\([A-Z0-9_]*\)=\(.*\)$/s#\1#\2#g;/p' addresses.env)"
    else
        cat
    fi
}

for pair in mel:host commercial-apps:100 back-dors:200 study-lab:201 lezrag:202; do
    name=${pair%%:*}
    id=${pair##*:}
    if [ "$id" = host ]; then
        run="sh -c"
    else
        run="pct exec $id -- sh -c"
    fi
    cat "$name.md" common.md | fill | ssh "$HOST" "$run 'cat > /root/COMMANDS.md && chmod 644 /root/COMMANDS.md'"
    ssh "$HOST" "$run 'cat > /usr/local/bin/cmds && chmod 755 /usr/local/bin/cmds'" < cmds
    echo "$name: $(ssh "$HOST" "$run 'wc -l < /root/COMMANDS.md'") lines"
done
