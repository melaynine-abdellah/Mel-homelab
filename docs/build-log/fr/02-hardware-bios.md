# 2. Dimensionnement Matériel et Configuration du BIOS

![Debian & Linux Core](../../assets/logos/debian_logo.png)

### 1. Analyse et arbitrage technique du matériel
* **Le goulot d'étranglement (HDD mécanique 1 To) :** Les disques durs magnétiques affichent des latences critiques lors des opérations d'écriture/lecture aléatoires (Random IOPS). L'exécution de plusieurs machines virtuelles complètes (KVM) saturerait rapidement la bande passante du disque.
* **Stratégie d'optimisation retenue :**
  1. Adoption exclusive des **conteneurs LXC (Linux Containers)** : ils partagent directement le noyau Linux de l'hôte sans couche d'émulation matérielle (Zero Overhead).
  2. Choix du système de fichiers **`ext4`** en lieu et place de ZFS (qui amplifie considérablement les cycles d'écriture Copy-on-Write).
  3. Exploitation de la capacité mémoire (20 Go de RAM) pour saturer le cache de pages du noyau (**Linux Page Cache**), absorbant ainsi la majorité des entrées/sorties en mémoire vive.

### 2. Configuration requise du BIOS pour un fonctionnement 24/7
Lors du démarrage de la machine, accéder au BIOS (`F2`, `Suppr` ou `F12`) :
* **Virtualization Technology (VT-x / AMD-V) :** `Enabled` (indispensable pour l'isolation des conteneurs).
* **Restore on AC Power Loss / AC Back :** `Power On` ou `Always On` (garantit le redémarrage automatique après une panne de courant sans intervention humaine).
* **Secure Boot :** `Disabled` (évite les blocages de signatures de modules personnalisés).
* **Ordre de démarrage (Boot Priority) :** Clé USB en première position pour la phase d'installation.
