# 1. Architecture Globale du Système (System Architecture)

```mermaid
flowchart TD
    subgraph ExternalClients["Clients Externes Sécurisés (Remote Access)"]
        Client["Appareils personnels (Smartphone / Ordinateur portable)\nPartout dans le monde (4G/5G / Wi-Fi distant)"]
    end

    subgraph SecureMesh["Tunnel de Chiffrement Militaire (Zero Open Ports)"]
        TailscaleMesh["Réseau Maillé Tailscale (Protocole WireGuard)\n- Aucun port ouvert sur le routeur domestique\n- Routage de sous-réseau (Subnet Route) 192.168.100.0/24 avec MASQUERADE"]
    end

    subgraph HostLayer["Couche Hôte Physique (Proxmox VE 9.x Bare-Metal)"]
        HostNode["Nœud Hôte : mel (IP : 192.168.100.42:8006)\n- Système de fichiers : ext4 (Protection des performances du disque mécanique HDD)\n- Allocation mémoire : 20 Go de RAM distribués par conteneur"]
    end

    subgraph ContainerLayer["Serveurs Virtuels Isolés (Conteneurs LXC non privilégiés)"]
        LXC100["LXC 100 : Plateforme d'Applications Web (Coolify PaaS)\n- IP : 192.168.100.49:8000\n- Ressources : 8 Go RAM | 4 cœurs vCPU | 80 Go Disque\n- Rôle : Hébergement CI/CD (Node.js, Python, Laravel, bases de données)"]
        LXC200["LXC 200 : Serveur de Stockage Centralisé\n- IP : 192.168.100.50\n- Ressources : 3 Go RAM | 2 cœurs vCPU | 600 Go Disque\n- MinIO S3 API (:9000) & Console (:9001)\n- FileBrowser Web (:8080) pour les fichiers personnels"]
    end

    ExternalClients ==> SecureMesh
    SecureMesh ==> HostLayer
    HostLayer --> LXC100
    HostLayer --> LXC200
    LXC100 -- "Téléversement et persistance des médias via S3 API (:9000)" --> LXC200
```
