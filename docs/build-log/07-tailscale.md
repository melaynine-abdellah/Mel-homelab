# 7. Secure remote access, 24/7 (Tailscale subnet routing)

![Tailscale Secure Networking](../assets/logos/tailscale_logo.png)

To reach the containers from any outside network without exposing the home router to malicious port scans:

```bash
# 1. Turn on IPv4 forwarding in the Linux kernel
echo 'net.ipv4.ip_forward = 1' | tee -a /etc/sysctl.d/99-tailscale.conf
sysctl -p /etc/sysctl.d/99-tailscale.conf

# 2. Install the official Tailscale client
curl -fsSL https://tailscale.com/install.sh | sh

# 3. Advertise the servers' internal subnet
tailscale up --advertise-routes=LAN_SUBNET

# 4. NAT MASQUERADE rule, kept after reboots
iptables -t nat -A POSTROUTING -o vmbr0 -j MASQUERADE
apt install -y iptables-persistent && netfilter-persistent save
```

* **Approve it in the admin console:** sign in to the [Tailscale admin console](https://login.tailscale.com/admin/machines)
  ➔ click the three dots `...` next to `mel` ➔ **Edit route settings** ➔ tick and approve **`LAN_SUBNET`** (Approved).
