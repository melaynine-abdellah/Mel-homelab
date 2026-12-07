# 10. Aide-Mémoire des Services et Ports Réseau (Cheat Sheet)

| Service / Machine | Adresse IP & Port | Rôle Technique | Protocole |
| :--- | :--- | :--- | :--- |
| **Hôte Proxmox VE** | `https://192.168.100.42:8006` | Supervision globale, gestion des ressources et sauvegardes | HTTPS / Web |
| **Coolify PaaS** | `http://192.168.100.49:8000` | Déploiement d'applications, orchestration Docker & SGBD | HTTP / Web |
| **FileBrowser Web** | `http://192.168.100.50:8080` | Gestionnaire et explorateur de fichiers personnels (600 Go) | HTTP / Web |
| **MinIO Console** | `http://192.168.100.50:9001` | Tableau de bord de gestion des buckets de stockage objet | HTTP / Web |
| **MinIO S3 API** | `http://192.168.100.50:9000` | Point de terminaison API pour l'upload/download applicatif | S3 API |
| **Terminal SSH** | `ssh root@192.168.100.42` | Accès distant en ligne de commande à l'hôte physique | SSH (Port 22) |
