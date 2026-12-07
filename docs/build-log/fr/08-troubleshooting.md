# 8. Analyse Rétrospective des Incidents et Résolutions (Troubleshooting Post-Mortem)

Ce chapitre analyse en profondeur chaque anomalie rencontrée lors de l'implémentation, son origine physique ou logicielle, et la correction appliquée :

```mermaid
flowchart TD
    subgraph Incidents["Anomalies Techniques Constatées"]
        I1["1. Blocage noyau sur nvidiafb\n(Kernel Display Freeze)"]
        I2["2. Erreur 401 lors du apt update\n(Apt Exit Code 100)"]
        I3["3. Expiration de la console web\n(termproxy WebSocket Timeout)"]
        I4["4. Verrouillage BoltDB & longueur MDP\n(BoltDB Lock Contention)"]
        I5["5. Perte des paquets retour distants\n(Routage Asymétrique & NAT Drop)"]
    end

    subgraph Resolutions["Corrections d'Ingénierie Appliquées"]
        S1["Paramètre de boot nomodeset\n(Bypass KMS & VESA Fallback)"]
        S2["Désactivation des sources payantes\n& injection de pve-no-subscription"]
        S3["Connexion directe en SSH natif\nsur port 22"]
        S4["Arrêt temporaire du service systemd\n& mise à jour MDP >= 12 caractères"]
        S5["Règle iptables MASQUERADE\n& sauvegarde netfilter-persistent"]
    end

    I1 --> S1
    I2 --> S2
    I3 --> S3
    I4 --> S4
    I5 --> S5
```

<img src="../../assets/build-incidents.svg" alt="Animation : cinq incidents, chacun relié tour à tour à sa correction" width="100%">

### Incident 1 : Gel de la machine lors du chargement des pilotes graphiques (`nvidiafb`)
* **Diagnostic d'ingénierie :** Le noyau Linux moderne (Kernel 6.x/7.x) active par défaut le sous-système **KMS (Kernel Mode Setting)**. Lors de l'initialisation des cartes graphiques Nvidia anciennes, le pilote framebuffer tente de configurer la mémoire vidéo avec des registres non pris en charge, provoquant un blocage matériel (Kernel Lockup / Interrupt Stall).
* **Correction appliquée :** L'argument **`nomodeset`** transmis à GRUB force le noyau à désactiver les pilotes d'affichage spécifiques et à déléguer l'affichage au pilote générique stable du BIOS/UEFI.

### Incident 2 : Échec de la mise à jour des paquets (`apt-get update` exit code 100 / HTTP 401)
* **Diagnostic d'ingénierie :** L'installation par défaut de Proxmox intègre les dépôts de niveau entreprise (`enterprise.proxmox.com` et `ceph-squid/enterprise`). Ces serveurs exigent une clé d'authentification valide. En son absence, le serveur HTTP répond par un code d'erreur `401 Unauthorized`, ce qui interrompt violemment l'exécution du gestionnaire APT.
* **Correction appliquée :** Remplacement automatisé des sources APT via `sed` pour pointer exclusivement vers les dépôts publics communautaires officiels (`pve-no-subscription`).

### Incident 3 : Fermeture prématurée de la console Shell web (`termproxy` Timeout / exit code 1)
* **Diagnostic d'ingénierie :** L'interface Web de Proxmox utilise le binaire `/usr/bin/termproxy` pour relier le shell à la bibliothèque JavaScript `xterm.js` via des connexions WebSocket sécurisées (WSS). Face à des certificats SSL auto-signés ou des navigateurs appliquant des politiques strictes de sécurité, la poignée de main WebSocket (Handshake) n'aboutit pas. Au terme du délai d'attente codé en dur (10 secondes), `termproxy` quitte avec le code d'erreur 1.
* **Correction appliquée :** Utilisation directe du protocole **SSH natif** (`ssh root@HOST_IP`), garantissant une session stable, non soumise aux contraintes du navigateur.

### Incident 4 : Conflit de verrouillage BoltDB et exigence de complexité du mot de passe
* **Diagnostic d'ingénierie :** Le moteur de base de données intégré à FileBrowser (**BoltDB**) repose sur un fichier unique (`/srv/storage/filebrowser.db`) protégé par un verrou exclusif au niveau système (`flock`). Lorsque le service `systemd` est actif, le fichier est verrouillé. Toute commande CLI tentant de modifier la base subit un blocage d'accès (Timeout). De plus, les versions récentes de FileBrowser intègrent une politique de sécurité refusant les mots de passe de moins de 12 caractères.
* **Correction appliquée :** Arrêt préventif du démon (`systemctl stop filebrowser`), réinitialisation de la base avec un mot de passe conforme (12 caractères minimum, conservé hors du dépôt), puis réactivation du service.

### Incident 5 : Échec de chargement des pages via Tailscale (Routage Asymétrique)
* **Diagnostic d'ingénierie :** Lorsqu'un client externe (ex. smartphone 4G ayant l'IP Tailscale `100.64.1.2`) interroge le conteneur `CT100_IP` :
  1. Le paquet SYN arrive correctement au conteneur via l'interface `tailscale0` puis `vmbr0`.
  2. Le conteneur génère la réponse SYN-ACK à destination de l'IP `100.64.1.2`. En consultant sa table de routage, il envoie ce paquet à sa passerelle par défaut : la box Internet du domicile (`ROUTER_IP`).
  3. La box Internet ne connaît pas la route vers la plage d'adresses `100.64.0.0/10` et rejette silencieusement le paquet. La poignée de main TCP échoue (Routage asymétrique non routé / RFC 1812).
* **Correction appliquée :** Ajout d'une règle de traduction d'adresses réseau :
  ```bash
  iptables -t nat -A POSTROUTING -o vmbr0 -j MASQUERADE
  ```
  Le nœud Proxmox réécrit l'adresse source des paquets entrants avec sa propre adresse locale (`HOST_IP`). Le conteneur lui répond directement, et Proxmox retransmet la réponse chiffrée dans le tunnel Tailscale vers le client distant.
