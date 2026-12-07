# 10. Services and network ports (cheat sheet)

| Service / machine | Address and port | Role | Protocol |
| :--- | :--- | :--- | :--- |
| **Proxmox VE host** | `https://HOST_IP:8006` | Overall supervision, resources and backups | HTTPS / web |
| **Coolify PaaS** | `http://CT100_IP:8000` | Application deployment, Docker and database orchestration | HTTP / web |
| **FileBrowser web** | `http://CT200_IP:8080` | Personal file manager and browser (600 GB) | HTTP / web |
| **MinIO console** | `http://CT200_IP:9001` | Dashboard for the object storage buckets | HTTP / web |
| **MinIO S3 API** | `http://CT200_IP:9000` | API endpoint for application uploads and downloads | S3 API |
| **SSH terminal** | `ssh root@HOST_IP` | Command-line access to the physical host | SSH (port 22) |
