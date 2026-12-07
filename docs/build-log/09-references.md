# 9. Official references (engineering standards)

Every technical choice in this architecture rests on recognised standards and official documentation:

1. **Proxmox virtualisation and storage models:**
   * [Proxmox VE Documentation: Linux Containers (LXC)](https://pve.proxmox.com/pve-docs/chapter-pct.html): no CPU/RAM
     overhead and direct access to resources.
   * [Proxmox Wiki: Storage Models & ZFS Performance](https://pve.proxmox.com/wiki/Storage): the performance cost of
     ZFS on a single HDD.

2. **The Linux kernel's display subsystem:**
   * [The Linux Kernel Documentation: Kernel Mode Setting (KMS)](https://www.kernel.org/doc/html/latest/gpu/drm-kms.html):
     the `nomodeset` parameter.

3. **Debian repositories and package management:**
   * [Debian Sources.list Format Specification](https://wiki.debian.org/SourcesList): the modern deb822 repository
     file format.
   * [Proxmox Package Repositories](https://pve.proxmox.com/wiki/Package_Repositories): the no-subscription community
     repositories.

4. **The Coolify platform and Docker:**
   * [Coolify Documentation: Requirements & LXC Setup](https://coolify.io/docs): official guidance on the container
     options (`nesting`, `keyctl`).

5. **The BoltDB storage engine and concurrency:**
   * [BoltDB Specification & File Locking Mechanisms](https://github.com/boltdb/bolt): exclusive single-writer access
     through `flock`.

6. **Network protocols and IETF routing standards:**
   * [Tailscale Documentation: Subnet Routers](https://tailscale.com/kb/1019/subnets): setting up the subnet gateway.
   * [IETF RFC 1812: Requirements for IP Version 4 Routers](https://datatracker.ietf.org/doc/html/rfc1812): how
     asymmetric routing is handled.
   * [IETF RFC 3022: Traditional IP Network Address Translator (NAT / MASQUERADE)](https://datatracker.ietf.org/doc/html/rfc3022):
     network address rewriting.

7. **The S3 object storage API:**
   * [Amazon Simple Storage Service (S3) API Reference](https://docs.aws.amazon.com/AmazonS3/latest/API/Welcome.html):
     the standard MinIO implements.
