# 3. Preparing the install media and fixing GPU conflicts

![Proxmox VE Platform](../assets/logos/proxmox_logo.png)

### 1. Making the installation USB key
* Download the official standard ISO image for the **x86_64** architecture (never the ARM64 versions).
* Use **Rufus** and choose the **`Write in DD Image mode`** option (it keeps the exact block layout of Debian's hybrid
  image).

### 2. Fixing the screen freeze at boot (Nvidia / legacy GPU freeze)
On machines with older graphics cards, the Linux kernel tries to start the advanced display driver (`nvidiafb` or
`nouveau`) through KMS (kernel mode setting), and the kernel locks up completely (ring buffer stall).
* **The workaround:**
  1. Select the **`Install Proxmox VE (Terminal UI)`** boot entry.
  2. Press **`e`** to edit the kernel command line.
  3. Find the line that starts with `linux /boot/linux...`.
  4. Add **`nomodeset`** at the very end of that line.
  5. Press **`F10`** (or `Ctrl + X`) to force the stable generic display (VESA/EFI framebuffer) and start the installer
     without any freeze.
