# 3. Préparation du Support d'Installation et Résolution des Conflits GPU

![Proxmox VE Platform](../../assets/logos/proxmox_logo.png)

### 1. Création de la clé USB d'installation
* Téléchargement de l'image ISO officielle standard pour architecture **x86_64** (éviter impérativement les versions ARM64).
* Utilisation du logiciel **Rufus** avec sélection impérative du mode : **`Write in DD Image mode`** (pour préserver la structure exacte des blocs hybrides de Debian).

### 2. Résolution du gel de l'écran lors du boot (Nvidia / Legacy GPU Freeze)
Sur les machines équipées de cartes graphiques anciennes, le noyau Linux tente d'activer le pilote d'affichage avancé (`nvidiafb` ou `nouveau`) via le sous-système KMS (Kernel Mode Setting), provoquant un blocage total du noyau (Ring Buffer Stall).
* **Procédure de contournement :**
  1. Sélectionner l'entrée de démarrage **`Install Proxmox VE (Terminal UI)`**.
  2. Appuyer sur la touche **`e`** du clavier pour éditer les paramètres de la ligne de commande du noyau.
  3. Localiser la ligne débutant par `linux /boot/linux...`.
  4. Ajouter à la toute fin de cette ligne : **`nomodeset`**.
  5. Appuyer sur **`F10`** (ou `Ctrl + X`) pour forcer l'affichage générique stable (VESA/EFI Framebuffer) et lancer l'installateur sans aucun gel.
