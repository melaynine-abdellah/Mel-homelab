# 10. Aide-Mémoire des Services et Ports Réseau (Cheat Sheet)

| Service / Machine | Adresse IP & Port | Rôle Technique | Protocole |
| :--- | :--- | :--- | :--- |
| **Hôte Proxmox VE** | `https://HOST_IP:8006` | Supervision globale, gestion des ressources et sauvegardes | HTTPS / Web |
| **Coolify PaaS** | `http://CT100_IP:8000` | Déploiement d'applications, orchestration Docker & SGBD | HTTP / Web |
| **FileBrowser Web** | `http://CT200_IP:8080` | Gestionnaire et explorateur de fichiers personnels (600 Go) | HTTP / Web |
| **MinIO Console** | `http://CT200_IP:9001` | Tableau de bord de gestion des buckets de stockage objet | HTTP / Web |
| **MinIO S3 API** | `http://CT200_IP:9000` | Point de terminaison API pour l'upload/download applicatif | S3 API |
| **Terminal SSH** | `ssh root@HOST_IP` | Accès distant en ligne de commande à l'hôte physique | SSH (Port 22) |
