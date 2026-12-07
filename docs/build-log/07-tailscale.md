# 7. Accès Distant Sécurisé 24/7 (Tailscale Subnet Routing)

![Tailscale Secure Networking](../assets/logos/tailscale_logo.png)

Pour accéder à vos conteneurs depuis n'importe quel réseau externe sans exposer le routeur domestique à des scans de ports malveillants :

```bash
# 1. Activation du routage IPv4 au niveau du noyau Linux
echo 'net.ipv4.ip_forward = 1' | tee -a /etc/sysctl.d/99-tailscale.conf
sysctl -p /etc/sysctl.d/99-tailscale.conf

# 2. Installation du client officiel Tailscale
curl -fsSL https://tailscale.com/install.sh | sh

# 3. Annonce du sous-réseau interne des serveurs
tailscale up --advertise-routes=192.168.100.0/24

# 4. Règle NAT MASQUERADE et persistance permanente après redémarrage
iptables -t nat -A POSTROUTING -o vmbr0 -j MASQUERADE
apt install -y iptables-persistent && netfilter-persistent save
```

* **Validation administrative :** Se connecter à la console [Tailscale Admin](https://login.tailscale.com/admin/machines) ➔ cliquer sur les trois points `...` en regard de `mel` ➔ **Edit route settings** ➔ cocher et valider **`192.168.100.0/24`** (Approved).
