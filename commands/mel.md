# mel: the Proxmox host (192.168.100.42)
# Runs the four containers. Proxmox VE 9.2 on Debian 13, i5-6500 (4 cores), 19 GB RAM, one 1 TB hard disk (sda).
# Web UI: https://192.168.100.42:8006   Containers: 100 commercial-apps .49, 200 back-dors .50, 201 study-lab .52, 202 lezrag .53
# Use: cmds (everything) · cmds <word> (search, e.g. cmds backup) · cmds -l (sections). Ask Lezrag only what needs thinking.

## Containers (pct)

pct list
    Every container: ID, status, name.

pct status 202 ; pct config 202
    Running or stopped; its settings (cores, memory, disk, network, start at boot).

pct enter 202
    A root shell inside the container. exit comes back to the host.

pct exec 202 -- systemctl status jarvis-api
    Run one command inside a container without entering it.

pct shutdown 202 ; pct start 202 ; pct reboot 202
    Clean shutdown, start, restart. --timeout 120 on shutdown waits longer.
    pct stop 202 cuts the power at once: only when shutdown hangs.

pct set 201 -memory 4096 -cores 2
    RAM in MB and number of cores. -onboot 1 starts it at boot. Proxmox applies these to a running
    container at once.

pct resize 201 rootfs +10G
    Grow a container's disk by 10 GB. Disks can grow, never shrink.

pct push 201 ./file /root/file ; pct pull 201 /root/file ./file
    Copy a file into a container, or out of it.

pct snapshot 202 before-update ; pct listsnapshot 202
    Take a snapshot before a risky change; list the snapshots.

pct rollback 202 before-update ; pct delsnapshot 202 before-update
    Go back to the snapshot (everything since is lost); delete a snapshot you no longer need.

pct unlock 202
    For a container stuck as "locked" after a failed backup or snapshot.

pct df 202
    Disk use inside a container.

## Backups and restore (vzdump)

vzdump 202 --storage local --mode snapshot --compress zstd
    Back up a container while it runs. Several at once: vzdump 100 200 202. Every container: --all 1.
    No backup job is scheduled at the moment; one manual backup of 100 exists.

ls -lh /var/lib/vz/dump/
    The backup files on the "local" storage (.tar.zst, with a .log beside each).

pct restore 210 /var/lib/vz/dump/<file>.tar.zst --storage local-lvm
    Restore as a new container 210: the original stays untouched. To replace the original, use its
    own ID with --force 1 (the current one is overwritten).

pvesh get /cluster/backup
    Scheduled backup jobs. Easier to create in the web UI: Datacenter > Backup > Add.

## Storage

pvesm status
    Proxmox storages and how full they are: local (backups, templates) and local-lvm (container disks).

lvs
    Each container disk is a thin volume; Data% is how much of it is used.

du -sh /var/lib/vz/*
    What takes space in "local": dump (backups), template, images.

## The node (Proxmox itself)

pveversion -v
    Proxmox version and the version of each of its packages.

pvesh get /nodes/mel/status --output-format json-pretty
    CPU, RAM, uptime and load, from Proxmox. /cluster/resources gives every container at once.

pvesh get /nodes/mel/tasks --limit 10
    The last tasks (backups, starts, stops) and whether they failed.

systemctl status pveproxy pvedaemon pvestatd
    The web UI and API. If the web UI won't open: systemctl restart pveproxy

apt update && apt full-upgrade
    Update Proxmox. Always full-upgrade here, never plain apt upgrade: it can leave Proxmox
    half-updated. Reboot after a kernel update.

pveam update ; pveam available --section system
    Refresh and list container templates. pveam download local <name from the list> downloads one.

## Hardware and health

sensors
    Temperatures: "Package id 0" is the CPU (high at 84 °C).

smartctl -H /dev/sda ; smartctl -a /dev/sda
    Disk health: -H pass or fail; -a everything. Watch Reallocated_Sector_Ct and
    Current_Pending_Sector: above 0 and growing means the disk is wearing out.

lezrag-hw read
    Power draw, temperatures and the cooling profile, as JSON (what Lezrag's app shows).

lezrag-hw profile ; lezrag-hw profile quiet
    Show the cooling profile; set quiet, balanced or performance (saved, and re-applied at boot).

lezrag-net
    Network summary of the last hour: traffic per container, who talks to whom, sites, devices.

dmesg -T | tail -30
    Kernel messages with times: disk errors, out-of-memory kills, USB devices.

last -x reboot | head
    When the server rebooted.

## Network (host)

ip -br a
    vmbr0 is the bridge the containers sit on (192.168.100.42); nic0 is the network card under it.

cat /etc/network/interfaces ; ifreload -a
    The network config; ifreload -a applies a change without rebooting.
    A mistake here can cut the server off the network: keep a screen and keyboard at hand.

tailscale status ; tailscale ip -4
    Tailscale: the devices, and this server's Tailscale address (for reaching it from outside home).

tcpdump -i vmbr0 -nn port 53
    Watch live traffic, here DNS. -c 50 stops after 50 packets; host 192.168.100.53 keeps one machine.

pve-firewall status
    Whether the Proxmox firewall is running.

## Ceph

ceph -s
    Ceph status. ceph-mon and ceph-mgr run here, but there is no Ceph disk (0 OSDs), so Ceph stores
    nothing. They still take some CPU and RAM.

