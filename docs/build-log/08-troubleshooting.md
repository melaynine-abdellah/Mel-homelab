# 8. Incident post-mortem and fixes (troubleshooting)

This chapter looks closely at every problem met during the build, its hardware or software cause, and the fix applied:

```mermaid
flowchart TD
    subgraph Incidents["Problems found"]
        I1["1. Kernel freeze on nvidiafb\n(kernel display freeze)"]
        I2["2. 401 error on apt update\n(apt exit code 100)"]
        I3["3. Web console times out\n(termproxy WebSocket timeout)"]
        I4["4. BoltDB lock and password length\n(BoltDB lock contention)"]
        I5["5. Replies to remote clients lost\n(asymmetric routing and NAT drop)"]
    end

    subgraph Resolutions["Fixes applied"]
        S1["nomodeset boot parameter\n(bypass KMS, VESA fallback)"]
        S2["Paid sources turned off\nand pve-no-subscription added"]
        S3["Plain SSH connection\non port 22"]
        S4["systemd service stopped for a moment\nand a password of 12+ characters"]
        S5["iptables MASQUERADE rule\nsaved with netfilter-persistent"]
    end

    I1 --> S1
    I2 --> S2
    I3 --> S3
    I4 --> S4
    I5 --> S5
```

<img src="../assets/build-incidents.svg" alt="Animated: five incidents, each one connecting to its fix in turn" width="100%">

### Incident 1: the machine froze while loading the graphics driver (`nvidiafb`)
* **Diagnosis:** modern Linux kernels (6.x/7.x) turn on **KMS (kernel mode setting)** by default. When an older Nvidia
  card starts, the framebuffer driver tries to set up video memory with registers the card doesn't support, and the
  hardware locks up (kernel lockup / interrupt stall).
* **Fix:** the **`nomodeset`** argument passed to GRUB makes the kernel skip the specific display drivers and leave the
  display to the stable generic BIOS/UEFI driver.

### Incident 2: package updates failed (`apt-get update` exit code 100 / HTTP 401)
* **Diagnosis:** a default Proxmox install includes the enterprise repositories (`enterprise.proxmox.com` and
  `ceph-squid/enterprise`). They need a valid subscription key. Without one, the server answers `401 Unauthorized`,
  which stops APT outright.
* **Fix:** the APT sources are replaced with `sed` so that they point only to the official public community
  repositories (`pve-no-subscription`).

### Incident 3: the web shell console closed early (`termproxy` timeout / exit code 1)
* **Diagnosis:** the Proxmox web interface uses `/usr/bin/termproxy` to connect the shell to the `xterm.js` JavaScript
  library over secure WebSockets (WSS). With self-signed SSL certificates, or browsers with strict security policies,
  the WebSocket handshake never completes. After its hard-coded 10-second timeout, `termproxy` exits with code 1.
* **Fix:** plain **SSH** instead (`ssh root@HOST_IP`), which gives a stable session free of the browser's limits.

### Incident 4: BoltDB lock conflict and the password complexity rule
* **Diagnosis:** FileBrowser's built-in database engine (**BoltDB**) is a single file (`/srv/storage/filebrowser.db`)
  protected by an exclusive system-level lock (`flock`). While the `systemd` service runs, the file is locked, and any
  CLI command that tries to change the database blocks until it times out. Recent FileBrowser versions also refuse
  passwords shorter than 12 characters.
* **Fix:** stop the daemon first (`systemctl stop filebrowser`), reset the database with a compliant password (at least
  12 characters, kept outside the repository), then start the service again.

### Incident 5: pages wouldn't load over Tailscale (asymmetric routing)
* **Diagnosis:** when an outside client (for example a 4G phone with the Tailscale address `100.64.1.2`) asks the
  container at `CT100_IP`:
  1. The SYN packet reaches the container correctly, through `tailscale0`, then `vmbr0`.
  2. The container sends its SYN-ACK reply to `100.64.1.2`. Its routing table sends the packet to its default gateway:
     the home internet box (`ROUTER_IP`).
  3. The box has no route to the `100.64.0.0/10` range and silently drops the packet. The TCP handshake fails
     (asymmetric, unroutable traffic / RFC 1812).
* **Fix:** a network address translation rule:
  ```bash
  iptables -t nat -A POSTROUTING -o vmbr0 -j MASQUERADE
  ```
  The Proxmox node rewrites the source address of incoming packets with its own local address (`HOST_IP`). The
  container answers it directly, and Proxmox sends the reply back, encrypted, through the Tailscale tunnel to the
  remote client.
