# Systems engineering log: building a 24/7 private home cloud, from A to Z

> **An architecture and operations document for software engineers and system administrators (DevOps and systems
> architecture).**
> **Goal:** turn a home desktop computer (20 GB of RAM, 1 TB HDD) into a private cloud platform that is isolated,
> resilient around the clock, 100% free and secured to industry standards.

> **Note (December 2026):** this log describes the initial build. Since then, MinIO and CT 101 have been removed, and
> two containers have been added (CT 201 study-lab, CT 202 lezrag). The current state is described in the
> [README](../../README.md).

<p><b>English</b> · <a href="fr/README.md">Français</a></p>

> **Addresses:** local network addresses are written as placeholders: `HOST_IP` for the Proxmox host, `CT100_IP`,
> `CT200_IP`, `CT201_IP` and `CT202_IP` for the containers, `ROUTER_IP` for the home router and `LAN_SUBNET` for the
> home network (a `/24`).

<img src="../assets/build-log.svg" alt="Animated: the ten chapters of the build log light up in order, from architecture to the cheat sheet" width="100%">

## Contents

1. [Overall system architecture](01-architecture.md)
2. [Hardware sizing and BIOS settings](02-hardware-bios.md)
3. [Preparing the install media and fixing GPU conflicts](03-install-usb-gpu.md)
4. [Post-install automation script (Proxmox host optimisation)](04-proxmox-post-install.md)
5. [Web application server (LXC 100, the Coolify PaaS engine)](05-coolify-ct100.md)
6. [Dedicated storage server (LXC 200, FileBrowser and MinIO S3)](06-storage-ct200.md)
7. [Secure remote access, 24/7 (Tailscale subnet routing)](07-tailscale.md)
8. [Incident post-mortem and fixes (troubleshooting)](08-troubleshooting.md)
9. [Official references (engineering standards)](09-references.md)
10. [Services and network ports (cheat sheet)](10-cheat-sheet.md)
