# 1. Overall system architecture

```mermaid
flowchart TD
    subgraph ExternalClients["Secure outside clients (remote access)"]
        Client["Personal devices (smartphone / laptop)\nAnywhere in the world (4G/5G / remote Wi-Fi)"]
    end

    subgraph SecureMesh["Encrypted tunnel (zero open ports)"]
        TailscaleMesh["Tailscale mesh network (WireGuard protocol)\n- No port open on the home router\n- Subnet route LAN_SUBNET with MASQUERADE"]
    end

    subgraph HostLayer["Physical host layer (Proxmox VE 9.x, bare metal)"]
        HostNode["Host node: mel (HOST_IP:8006)\n- File system: ext4 (protects the mechanical HDD's performance)\n- Memory: 20 GB of RAM shared out per container"]
    end

    subgraph ContainerLayer["Isolated virtual servers (unprivileged LXC containers)"]
        LXC100["LXC 100: web application platform (Coolify PaaS)\n- CT100_IP:8000\n- Resources: 8 GB RAM | 4 vCPU cores | 80 GB disk\n- Role: CI/CD hosting (Node.js, Python, Laravel, databases)"]
        LXC200["LXC 200: central storage server\n- CT200_IP\n- Resources: 3 GB RAM | 2 vCPU cores | 600 GB disk\n- MinIO S3 API (:9000) and console (:9001)\n- FileBrowser web (:8080) for personal files"]
    end

    ExternalClients ==> SecureMesh
    SecureMesh ==> HostLayer
    HostLayer --> LXC100
    HostLayer --> LXC200
    LXC100 -- "Media uploads and storage through the S3 API (:9000)" --> LXC200
```
