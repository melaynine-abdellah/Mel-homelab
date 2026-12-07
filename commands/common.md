## Linux: services (systemd)

systemctl status <service>
    Is it running, since when, and its last log lines. Example: systemctl status nginx

systemctl restart <service>
    Stop and start it. Prefer "reload" when the service supports it (nginx, postgresql):
    it rereads its config without dropping connections.

systemctl start <service> ; systemctl stop <service>
    Start or stop it now. Does not change whether it starts at boot.

systemctl enable --now <service> ; systemctl disable --now <service>
    Start it now and at every boot; or stop it and keep it off at boot.

systemctl list-units --type=service --state=running
    Every service that is running.

systemctl --failed
    Services that crashed or failed to start.

systemctl list-timers
    Scheduled jobs (systemd's cron): when each runs next, and when it last ran.

## Linux: logs (journalctl)

journalctl -u <service> -f
    Follow a service's log live; Ctrl+C stops.
    -n 100            the last 100 lines
    --since "1 hour ago"   also "today", "yesterday", "2026-12-06 10:00"

journalctl -p err -b
    Only errors (-p err) since this boot (-b). -b -1 is the previous boot: look there after an
    unexpected reboot.

journalctl --disk-usage ; journalctl --vacuum-size=200M
    How much space the logs take; trim them to 200 MB.

tail -f /var/log/<file>
    Follow a plain log file. -n 200 shows more lines first.

## Linux: disk and files

df -h
    Free space on each filesystem (-h: sizes in G and M).

du -sh /path/* | sort -h
    Size of each item in a folder, biggest last. The way to answer "what fills the disk?".

ls -lah
    Files with size, owner and permissions, hidden ones included.

find /path -name "*.log" -mtime +7
    Files named *.log older than 7 days. -size +100M finds big files.
    -delete removes what it finds: run it without -delete first and read the list.

grep -rn "text" /path
    Search text inside files. -r into folders, -n line numbers, -i ignore case, -l file names only.

tar czf backup.tar.gz /path
    Pack and compress a folder. tar tzf file lists it; tar xzf file -C /dest unpacks it.

cp -a src dst ; mv src dst ; rm -r folder
    -a keeps owners, permissions and dates. rm has no trash: what it deletes is gone.

chown -R user:group /path ; chmod 644 file ; chmod 755 dir-or-script
    Owner and permissions. 644: owner writes, everyone reads. 755: also executable.

nano file
    Simple editor. Ctrl+O save, Ctrl+X quit, Ctrl+W search.

## Linux: memory, CPU and processes

free -h
    RAM and swap. Read "available", not "free": Linux uses spare RAM as cache.

top
    Live processes. Inside: P sorts by CPU, M by memory, k kills, q quits.

ps aux --sort=-%cpu | head
    The processes using the most CPU now. --sort=-%mem for memory.

uptime ; nproc
    Time since boot and the load average over 1, 5 and 15 minutes. A load above the number of
    cores (nproc) means work is waiting.

kill <pid> ; kill -9 <pid> ; pkill -f <name>
    Ask a process to stop; -9 forces it (no chance to clean up); pkill matches by name.

## Linux: network

ip -br a
    Interfaces and their IP addresses, one per line.

ip r
    Routes. "default via ..." is the gateway (the router).

ss -tulpn
    Listening ports and the program behind each. -t TCP, -u UDP, -l listening, -p program,
    -n numbers instead of names.

ping -c 4 1.1.1.1 ; ping -c 4 google.com
    Is the network up? The second also tests DNS.

curl -I http://host:port
    Does a web service answer? -I headers only, -v every detail, -k accept self-signed
    certificates, -m 5 give up after 5 seconds.

getent hosts <name>
    What a name resolves to (no dig needed).

## Linux: packages (apt)

apt update && apt upgrade
    Refresh the package lists, then install the updates.

apt install <pkg> ; apt remove <pkg> ; apt purge <pkg>
    Install; remove; remove with its config files.

apt search <word> ; apt show <pkg> ; apt list --upgradable
    Find a package; its details; what has updates waiting.

## Linux: SSH, copying and users

ssh root@<ip>
    Log in to another machine. -p <port> if it isn't 22.

scp file root@<ip>:/path/ ; scp -r folder root@<ip>:/path/
    Copy to another machine (swap the two sides to copy back).

rsync -avh --progress src/ root@<ip>:/dst/
    Better for big or repeated copies: it only sends what changed. -n first shows what it would do.

passwd [user] ; useradd -m <name> ; usermod -aG <group> <name>
    Change a password; add a user with a home folder; add a user to a group.

last -n 10 ; who
    Recent logins; who is logged in now.

## Linux: time and scheduled jobs

date ; timedatectl
    The current time and time zone.

crontab -l ; crontab -e
    List or edit this user's cron jobs. One line per job: minute hour day month weekday command.
    Example, every day at 03:00:  0 3 * * * /root/backup.sh

## Linux: shell tricks

history | grep <word>
    A command you ran before. !123 runs line 123 again; Ctrl+R searches as you type.

<command> | less
    Page through long output: q quits, /word searches, n next match.

<command> > out.txt 2>&1
    Save output and errors to a file; >> appends instead of replacing.

watch -n 2 <command>
    Rerun a command every 2 seconds, e.g. watch -n 2 df -h

Ctrl+C stops the running command. Ctrl+D or exit logs out. Ctrl+L clears the screen.
    These servers are used as root, so there is no sudo: commands that change things act at once.
