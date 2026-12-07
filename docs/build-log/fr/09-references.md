# 9. Références et Sources Officielles Internationales (Engineering Standards)

Chaque choix technique mis en œuvre dans cette architecture s'appuie sur des standards reconnus et des documentations officielles :

1. **Virtualisation Proxmox et modèles de stockage :**
   * [Proxmox VE Documentation: Linux Containers (LXC)](https://pve.proxmox.com/pve-docs/chapter-pct.html) — Référence sur l'absence d'overhead CPU/RAM et l'accès direct aux ressources.
   * [Proxmox Wiki: Storage Models & ZFS Performance](https://pve.proxmox.com/wiki/Storage) — Analyse des pertes de performances liées à ZFS sur disque HDD individuel.

2. **Sous-système du Noyau Linux et gestion de l'affichage :**
   * [The Linux Kernel Documentation: Kernel Mode Setting (KMS)](https://www.kernel.org/doc/html/latest/gpu/drm-kms.html) — Spécification du paramètre `nomodeset`.

3. **Spécifications des dépôts Debian et gestion des paquets :**
   * [Debian Sources.list Format Specification](https://wiki.debian.org/SourcesList) — Format moderne deb822 des fichiers de dépôts.
   * [Proxmox Package Repositories](https://pve.proxmox.com/wiki/Package_Repositories) — Dépôts communautaires No-Subscription.

4. **Architecture de la plateforme Coolify et Docker :**
   * [Coolify Documentation: Requirements & LXC Setup](https://coolify.io/docs) — Directives officielles pour l'activation des options de conteneurs (`nesting`, `keyctl`).

5. **Moteur de stockage BoltDB et concurrence :**
   * [BoltDB Specification & File Locking Mechanisms](https://github.com/boltdb/bolt) — Modèle d'accès exclusif monoclé via les primitives `flock`.

6. **Protocoles réseau et normes de routage IETF :**
   * [Tailscale Documentation: Subnet Routers](https://tailscale.com/kb/1019/subnets) — Guide de configuration de la passerelle de sous-réseau.
   * [IETF RFC 1812: Requirements for IP Version 4 Routers](https://datatracker.ietf.org/doc/html/rfc1812) — Standardisation du traitement du routage asymétrique.
   * [IETF RFC 3022: Traditional IP Network Address Translator (NAT / MASQUERADE)](https://datatracker.ietf.org/doc/html/rfc3022) — Définition de la réécriture d'adresses réseau.

7. **Standard API de stockage objet S3 :**
   * [Amazon Simple Storage Service (S3) API Reference](https://docs.aws.amazon.com/AmazonS3/latest/API/Welcome.html) — Standard implémenté par MinIO.
