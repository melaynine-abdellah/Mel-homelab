# Documentation d'Ingénierie Système : Déploiement d'un Cloud Privé Domestique 24/7 (De A à Z)

> **Document d'architecture et d'exploitation technique destiné aux ingénieurs logiciels et administrateurs systèmes (DevOps & Systems Architecture)**  
> **Objectif :** Transformer un ordinateur de bureau domestique (20 Go RAM, 1 To HDD) en une plateforme cloud privée, isolée, résiliente 24/7, 100 % gratuite et sécurisée selon les normes de l'industrie.

> **Note (décembre 2026) :** ce journal décrit la construction initiale. Depuis, MinIO et le CT 101 ont été retirés, et deux conteneurs ont été ajoutés (CT 201 study-lab, CT 202 lezrag). L’état actuel est décrit dans le [README](../../README.md).

## Sommaire

1. [Architecture Globale du Système (System Architecture)](01-architecture.md)
2. [Dimensionnement Matériel et Configuration du BIOS](02-hardware-bios.md)
3. [Préparation du Support d'Installation et Résolution des Conflits GPU](03-install-usb-gpu.md)
4. [Script d'Automatisation Post-Installation (Proxmox Host Optimization)](04-proxmox-post-install.md)
5. [Serveur d'Applications Web (LXC 100 - Coolify PaaS Engine)](05-coolify-ct100.md)
6. [Serveur de Stockage Dédié (LXC 200 - FileBrowser & MinIO S3)](06-storage-ct200.md)
7. [Accès Distant Sécurisé 24/7 (Tailscale Subnet Routing)](07-tailscale.md)
8. [Analyse Rétrospective des Incidents et Résolutions (Troubleshooting Post-Mortem)](08-troubleshooting.md)
9. [Références et Sources Officielles Internationales (Engineering Standards)](09-references.md)
10. [Aide-Mémoire des Services et Ports Réseau (Cheat Sheet)](10-cheat-sheet.md)
