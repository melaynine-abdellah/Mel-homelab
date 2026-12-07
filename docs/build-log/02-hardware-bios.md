# 2. Hardware sizing and BIOS settings

![Debian & Linux Core](../assets/logos/debian_logo.png)

### 1. Hardware analysis and trade-offs
* **The bottleneck (a 1 TB mechanical HDD):** magnetic hard disks have very high latency on random reads and writes
  (random IOPS). Running several full virtual machines (KVM) would quickly saturate the disk's bandwidth.
* **The optimisation strategy chosen:**
  1. **LXC (Linux Containers) only:** they share the host's Linux kernel directly, with no hardware emulation layer
     (zero overhead).
  2. The **`ext4`** file system instead of ZFS (whose copy-on-write design multiplies write cycles).
  3. Using the 20 GB of RAM to fill the kernel's page cache (**Linux page cache**), so that most reads and writes are
     absorbed in memory.

### 2. BIOS settings needed for 24/7 operation
While the machine starts, enter the BIOS (`F2`, `Del` or `F12`):
* **Virtualization Technology (VT-x / AMD-V):** `Enabled` (required to isolate the containers).
* **Restore on AC Power Loss / AC Back:** `Power On` or `Always On` (restarts the machine on its own after a power
  cut, with no one present).
* **Secure Boot:** `Disabled` (avoids signature blocks on custom modules).
* **Boot priority:** the USB key first, for the installation.
