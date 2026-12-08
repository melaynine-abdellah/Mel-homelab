# Lezrag

<p><a href="README.md">English</a> · <b>Français</b></p>

**Page d'accueil :** [https://melaynine-abdellah.github.io/Mel-homelab/](https://melaynine-abdellah.github.io/Mel-homelab/) (source dans [landing/](landing/), données d'exemple seulement).

Lezrag tourne dans le conteneur **202** (`lezrag`, anciennement `jarvis`, adresse `CT202_IP`). Il surveille le serveur
chaque minute, vous alerte par ntfy, répond à vos questions et exécute des actions précises avec des permissions
séparées. Le plan et la conception sont dans [PLAN.md](PLAN.md) (en anglais). Le code et la commande gardent le premier
nom du projet, `jarvis`.

> **Adresses :** `CT202_IP` désigne l'adresse de ce conteneur sur le réseau de la maison, et `HOST_IP` celle de
> l'hôte Proxmox.

> **Pour la prochaine session :** commencer par [HANDOVER.md](HANDOVER.md) (état, commandes et règles), puis
> [SYSTEM_DESIGN.md](SYSTEM_DESIGN.md) (architecture et raisons de chaque choix), tous deux en anglais.

<img src="../docs/assets/lezrag-tiers.svg" alt="Animation : une requête de lecture s'exécute aussitôt ; une action réversible s'exécute et envoie une notification ; une action destructrice attend l'approbation, prend un instantané, puis s'exécute" width="100%">

| Niveau | Exemples | Ce qui se passe |
| --- | --- | --- |
| Lecture | État, journaux, Coolify, historique | S'exécute aussitôt |
| Réversible | Redémarrage, arrêt, instantané, redéploiement d'une application Coolify | S'exécute, puis vous notifie de ce qu'il a fait |
| Destructeur | Arrêt forcé, restauration ou suppression d'un instantané, modification d'un runbook | Vous envoie une demande ; vous l'approuvez dans l'application avec votre empreinte, puis il prend un instantané automatique et s'exécute |

Lezrag n'agit jamais sur son propre conteneur (202) et n'a aucun outil pour supprimer un conteneur.

<img src="../docs/assets/lezrag-tools.svg" alt="Les 85 outils de Lezrag par domaine et par niveau : 53 en lecture, 19 réversibles, 13 destructifs" width="100%">

L'image est tirée du registre des outils par [`media/make-visuals.py`](../media/make-visuals.py) : la relancer après
l'ajout d'un outil. Comment l'application joint le serveur, et ce qui la protège, est décrit dans
[SYSTEM_DESIGN.md](SYSTEM_DESIGN.md) (la partie application) et dans le [README](../README.fr.md#lezrag) principal.

## Ce dont il a besoin

1. **Les clés LLM** (pour la discussion, le diagnostic et la voix) et un **jeton Coolify** :

   ```bash
   ssh -t mel "pct exec 202 -- nano /etc/jarvis/secrets.env"
   ```

   Renseigner au moins `GROQ_API_KEY`, puis `GEMINI_API_KEY` et `OPENROUTER_API_KEY`. Le jeton Coolify se crée dans
   Coolify › Keys & Tokens › API tokens avec les permissions read et deploy, et se place dans `COOLIFY_TOKEN`. Après
   l'enregistrement : `ssh mel pct exec 202 -- systemctl restart jarvis-api`.

2. **HTTPS sur le tailnet (gratuit) :** dans la console d'administration Tailscale, page DNS, garder MagicDNS et activer
   « HTTPS Certificates ». Puis `ssh mel 'bash -s' < deploy/host_ts_serve.sh`. Lezrag est alors servi avec un vrai
   certificat Let's Encrypt sur `https://<hote>.<tailnet>.ts.net` (API et console web), et ntfy sur `:8443`, sur le
   tailnet uniquement. Dans l'application, mettre ce nom comme adresse du serveur. Quand le téléphone marche en HTTPS,
   fermer les ports HTTP en clair avec `ssh mel 'bash -s' < deploy/host_lan_lock.sh` (il retire aussi
   `host_ts_forward.sh`, l'ancien accès en clair). D'ici là, `http://CT202_IP:8080` et ntfy sur `http://CT202_IP`
   marchent encore.

3. **La console web :** ouvrir `https://<hote>.<tailnet>.ts.net` dans un navigateur. Elle demande une seule fois le jeton
   d'accès, qui est `JARVIS_API_TOKEN` dans le fichier des secrets. La section suivante la décrit.

## La console web

Elle reprend l'apparence et les animations de l'application mobile.

- **À l'ouverture :** un écran d'accueil où le logo claque des doigts et une ligne se remplit. Il reste au moins
  3 secondes, le temps que le serveur réponde, puis les boutons arrivent l'un après l'autre. Il réapparaît aussi quand
  on revient sur la page après plus de deux minutes dans un autre onglet.
- **Accueil :**
  - **Le dessin :** le dessin du serveur remplit la page et apparaît comme une ligne lumineuse qui part du serveur
    central et s'étend jusqu'aux bords du sol. Chaque bâtiment porte une carte avec ses chiffres.
  - **En haut :** processeur, mémoire, disque et consommation en watts.
  - **Sous le dessin :** un résumé des services, des alertes, des approbations et du stockage, puis les détails du
    serveur et deux graphiques de la charge du processeur, et de l'énergie et de la température, sur la dernière
    heure.
- **Appui sur un bâtiment** (le serveur central, l'alimentation, le routeur ou un conteneur) :
  - La caméra s'en approche et le reste de l'accueil s'efface, puis sa page apparaît à la place, avec des onglets pour
    passer d'un bâtiment à l'autre.
  - Pour revenir : le bouton « ← Accueil », la touche Échap ou le bouton retour du navigateur.
- **Zoom et déplacement :** les boutons +, − et ajuster en bas à droite du dessin, ou un pincement sur le pavé tactile
  (ou Ctrl avec la molette). Une fois zoomé, faire glisser le dessin pour le déplacer.
- **Navigation :** un dock flottant en bas avec un bouton par page (Accueil, Discussion, Direct, Conteneurs, Alertes,
  Terminal) ; son nom s'affiche au survol. À sa fin : l'état de la connexion, le bouton de langue et le bouton de
  déconnexion.
- **Pendant le chargement :** des formes grises animées remplacent chaque partie jusqu'à l'arrivée de ses données.

## Commandes (dans le conteneur 202)

| Commande | Ce qu'elle fait |
| --- | --- |
| `jarvis chat` / `jarvis ask "..."` | Une discussion / une seule question |
| `jarvis status` | L'état directement depuis les outils, sans LLM |
| `jarvis tools` | Les outils et leurs niveaux |
| `jarvis approvals` | Les demandes d'approbation récentes |
| `jarvis diagnose svc.minio "MinIO ne répond pas"` | Diagnostiquer maintenant |
| `jarvis monitor -v` / `jarvis summary` | Un cycle de surveillance / le résumé du matin, maintenant |
| `jarvis test-notify` | Une notification de test |
| `jarvis dataset stats` / `jarvis dataset export` | Les données d'entraînement du modèle local : statistiques / export masqué |
| `jarvis rate last 1` | Noter la dernière réponse (1 bonne, -1 mauvaise, 0 annule) |

## MCP depuis n'importe quel client

```bash
ssh mel pct exec 202 -- /usr/local/bin/jarvis mcp proxmox
```

```bash
ssh mel pct exec 202 -- /usr/local/bin/jarvis mcp coolify
```

Ce sont deux serveurs MCP sur stdio, avec les mêmes règles de permission, d'approbation et de journalisation.

## Les fichiers dans le conteneur

| Chemin | Contenu |
| --- | --- |
| `/etc/jarvis/jarvis.env` | Réglages : limites, services, modèles, `JARVIS_MAX_TIER` |
| `/etc/jarvis/secrets.env` | Les secrets (640 root:jarvis) |
| `/etc/jarvis/runbooks/` | Les runbooks (c'est vous qui les écrivez) |
| `/var/lib/jarvis/jarvis.db` | Alertes, événements, approbations, faits, et le journal de chaque appel d'outil |

Journaux : `journalctl -u jarvis-api -n 50` et `journalctl -u jarvis-monitor -n 50`. Sur l'hôte, chaque appel au
script restreint est journalisé : `journalctl -t jarvis-host-helper`.

## Mise à jour

```bash
./deploy/deploy.sh
```

Il redéploie depuis le Mac sans toucher aux secrets ni aux valeurs existantes.
