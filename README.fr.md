<p align="center">
  <img src="docs/assets/banner.svg" alt="mel : un cloud privé sur un seul PC de bureau, géré par son propre agent d'IA" width="100%">
</p>

<p align="center"><a href="README.md">English</a> · <b>Français</b></p>

<p align="center"><a href="https://melaynine-abdellah.github.io/Mel-homelab/"><b>▶ Ouvrir la page d'accueil de Lezrag</b></a></p>

<p align="center">
  <a href="#tour"><b>Visite vidéo</b></a> ·
  <a href="#machine"><b>Machine</b></a> ·
  <a href="#architecture"><b>Architecture</b></a> ·
  <a href="#lezrag"><b>Lezrag</b></a> ·
  <a href="#model"><b>Modèle d'IA</b></a> ·
  <a href="#notes"><b>Notes techniques</b></a> ·
  <a href="#repo"><b>Dépôt</b></a>
</p>

Un simple PC de bureau transformé en cloud privé. Proxmox VE fait tourner quatre conteneurs Linux isolés qui
hébergent des applications web, leurs bases de données, un laboratoire d'apprentissage et **Lezrag** : un agent d'IA
qui surveille le serveur chaque minute, explique ce qui ne va pas et le répare avec l'accord du propriétaire. Aucun
port n'est ouvert sur la box ; l'accès à distance passe par un réseau maillé Tailscale (WireGuard).

> Les images et les vidéos sont en anglais ; leur texte est repris ici en français.

<p align="center">
  <img src="docs/assets/previews/lezrag.gif" alt="La console web de Lezrag : la salle de contrôle isométrique" width="100%">
</p>

<a id="tour"></a>

## <img src="docs/assets/icons/play.svg" width="26" align="top"> Visite vidéo

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/assets/previews/proxmox.gif" width="100%"><br><b>Proxmox VE</b><br><sub>L'hôte, ses quatre conteneurs et leurs graphiques en direct</sub><br><a href="media/videos/proxmox.mp4">▶ Vidéo complète · 59 s</a></td>
    <td align="center" width="33%"><img src="docs/assets/previews/coolify.gif" width="100%"><br><b>Coolify</b><br><sub>Les projets, l'application en ligne et le serveur où elle est déployée</sub><br><a href="media/videos/coolify.mp4">▶ Vidéo complète · 38 s</a></td>
    <td align="center" width="33%"><img src="docs/assets/previews/lezrag.gif" width="100%"><br><b>Lezrag</b><br><sub>Serveurs, énergie, réseau, alertes et discussion</sub><br><a href="media/videos/lezrag.mp4">▶ Vidéo complète · 93 s</a></td>
  </tr>
</table>

<p align="center"><b>Sur le téléphone : l'application Android de Lezrag</b></p>

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/assets/previews/phone-servers.gif" width="260"><br><b>Serveurs et terminal</b><br><sub>L'ouverture de l'application, la salle des serveurs, un conteneur, la vue d'ensemble et des commandes en lecture seule dans le terminal</sub><br><a href="media/videos/phone-servers.mp4">▶ Vidéo complète · 60 s</a></td>
    <td align="center" width="33%"><img src="docs/assets/previews/phone-lezrag.gif" width="260"><br><b>Lezrag</b><br><sub>L'agent interrogé sur l'état du serveur, puis ses pannes et ses diagnostics avec les corrections proposées</sub><br><a href="media/videos/phone-lezrag.mp4">▶ Vidéo complète · 50 s</a></td>
    <td align="center" width="33%"><img src="docs/assets/previews/phone-call.gif" width="260"><br><b>Lezrag appelle</b><br><sub>À la demande, il fait sonner le téléphone, puis parle et écoute en même temps : le propriétaire peut l'interrompre à tout moment (la vidéo est sans son)</sub><br><a href="media/videos/phone-call.mp4">▶ Vidéo complète · 52 s</a></td>
  </tr>
</table>

<p align="center"><a href="https://github.com/melaynine-abdellah/Mel-homelab/releases/tag/lezrag-v1.0"><b>⬇ Télécharger l'application Android (APK)</b></a> · <a href="lezrag/"><b>Code source</b></a></p>

<sub>Enregistré par script ; le texte sensible est couvert de rectangles noirs avant la capture de chaque image. Voir <a href="#recording">comment</a>.</sub>

<a id="machine"></a>

## <img src="docs/assets/icons/cpu.svg" width="26" align="top"> La machine

<img src="docs/assets/machine.svg" alt="i5-6500 à 4 cœurs, 20 Go de RAM, disque dur de 1 To en ext4, Proxmox VE 9.2, 0 port ouvert, redémarrage automatique" width="100%">

<details>
<summary><b>Pourquoi ces choix</b></summary>

- **Uniquement des conteneurs LXC, pas de VM :** les conteneurs partagent le noyau de l'hôte, ce qui évite de noyer un disque mécanique sous plusieurs systèmes complets.
- **ext4 plutôt que ZFS :** le copy-on-write multiplierait les écritures sur le disque dur ; les 20 Go de RAM absorbent l'essentiel des E/S dans le cache de pages.
- **Le redémarrage après une coupure de courant** est réglé dans le BIOS : le serveur repart sans intervention.

</details>

<a id="architecture"></a>

## <img src="docs/assets/icons/network.svg" width="26" align="top"> Architecture

<img src="docs/assets/architecture.svg" alt="Les visiteurs atteignent le CT 100 en HTTPS ; le propriétaire atteint tout par Tailscale ; quatre conteneurs sur l'hôte Proxmox" width="100%">

<details>
<summary><b>Les quatre conteneurs en texte</b></summary>

| CT | Nom | Rôle |
| --- | --- | --- |
| 100 | `commercial-apps` | Les applications publiques. Coolify les déploie dans Docker ; nginx, placé devant, limite le nombre de requêtes et de connexions, affiche une page de maintenance si les applications tombent et transmet le TLS à Traefik avec `proxy_protocol`. |
| 200 | `back-dors` | Les données des applications : MariaDB, PostgreSQL, Redis, et FileBrowser pour les fichiers personnels. Accessible depuis le réseau local uniquement. |
| 201 | `study-lab` | Un bac à sable pour apprendre : Docker, nginx, PHP 8.2, Node 18, Python 3.11, avec des bases de données en local uniquement. |
| 202 | `lezrag` | Lezrag : son API et sa console web, la surveillance minute par minute, le DNS de la maison, les notifications push et le journal d'audit. |

**Sur l'hôte :** un routeur de sous-réseau Tailscale, `tailscale serve` (Lezrag en HTTPS sur le tailnet), `host_helper` (le seul accès de l'agent : une clé SSH à commande forcée, chaque cas nommé et journalisé), `lezrag-hw` (la consommation d'après les compteurs RAPL, les températures, les profils de refroidissement) et `lezrag-netd` (le trafic et les appareils du réseau).

**Une seule source de vérité :** les tags et les notes Proxmox de chaque conteneur le décrivent, si bien qu'un nouveau serveur apparaît dans l'application avec son type et sa description sans modifier le code.

</details>

<a id="lezrag"></a>

## <img src="docs/assets/icons/brain.svg" width="26" align="top"> Lezrag, l'agent qui gère le serveur

<img src="docs/assets/lezrag-highlights.svg" alt="85 outils, 3 niveaux de permission, 10 minutes pour approuver avec l'empreinte, cycle de surveillance d'une minute, secrets masqués, bascule entre LLM, 2 clients, consommation par conteneur" width="100%">

### La boîte à outils

Lezrag ne devine pas : il agit sur le serveur à travers **85 outils**, et chacun a son niveau de permission. La
lecture s'exécute tout de suite ; ce qui modifie le serveur est journalisé et notifié ; ce qui est destructif
attend l'empreinte du propriétaire sur le téléphone, et le conteneur est sauvegardé (snapshot) avant le
changement. L'image ci-dessous est tirée du registre des outils lui-même : elle suit toujours le code.

<img src="docs/assets/lezrag-tools.svg" alt="Les 85 outils de Lezrag par domaine : Proxmox 16, Coolify et sites 17, réseau 19, hôte et fichiers 14, mémoire et web 13, énergie et refroidissement 3, appels 3. 53 outils de lecture s'exécutent tout de suite, 19 réversibles sont journalisés et notifiés, 13 destructifs attendent l'empreinte." width="100%">

<details>
<summary><b>Comment l'application parle au serveur, et ce qui la protège</b></summary>

| Couche | Ce qu'elle fait |
| --- | --- |
| **Transport** | HTTPS uniquement, sur le réseau Tailscale : `tailscale serve` sur l'hôte donne à Lezrag un vrai certificat Let's Encrypt (`https://<hote>.<tailnet>.ts.net`, ntfy sur `:8443`). Ses ports HTTP en clair sont fermés au réseau de la maison, aux autres conteneurs et à la route de sous-réseau. L'application refuse le HTTP en clair vers `*.ts.net`. Gratuit : aucun service payant. |
| **Qui peut appeler l'API** | Un jeton Bearer saisi une fois dans l'application ou la console web. Le terminal web demande aussi un code PIN. |
| **Approbations** | Une action destructive attend l'empreinte dans l'application (ou le PIN sur le web), pendant 10 minutes au plus. La notification ne porte que l'identifiant de la demande, jamais un jeton. |
| **Notifications** | ntfy, hébergé sur place, refuse les lecteurs anonymes. Lezrag publie avec son propre jeton ; l'application lit avec un jeton en lecture seule qu'elle reçoit de l'API. |
| **L'agent lui-même** | Les fichiers qui contiennent des secrets (clés, fichiers env, historiques du shell, `/proc/*/environ`…) sont refusés, après résolution des liens. `web_fetch` n'ouvre que des sites de documentation connus, les résultats d'une recherche récente et les liens envoyés par le propriétaire, jamais une adresse interne qu'il n'a pas donnée : une page ou une ligne de journal ne peut pas faire sortir des données. Les secrets sont masqués avant d'atteindre un modèle. |

Prochaines étapes : un jeton par appareil gardé dans l'Android Keystore, puis une empreinte vérifiée par le serveur lui-même.

</details>

<img src="docs/assets/lezrag-architecture.svg" alt="Les entrées de l'application Android, de la console web, de la ligne de commande et de MCP passent par FastAPI vers la boucle de l'agent, le routeur de LLM et le registre d'outils ; les actions passent par les niveaux lecture, réversible ou destructeur ; la surveillance tourne sans LLM et envoie ses alertes par ntfy" width="100%">

<img src="docs/assets/lezrag-call.svg" alt="Quand une panne critique survient, la surveillance envoie une notification marquée téléphone ; le téléphone sonne en plein écran par-dessus l'écran de verrouillage et Lezrag guide le propriétaire à la voix" width="100%">

Quand un conteneur qui devrait tourner s'arrête ou qu'un service surveillé ne répond plus, Lezrag ne se contente pas
d'envoyer une notification : **il appelle le téléphone du propriétaire**. L'application Android sonne comme un vrai
appel entrant, par-dessus l'écran de verrouillage. Au décroché, Lezrag lit l'alerte à voix haute et la conversation se
poursuit mains libres. Toute action qu'il veut lancer demande encore l'empreinte digitale du propriétaire sur l'écran
d'appel.

**Voix en full-duplex : il écoute pendant qu'il parle.** Le micro reste ouvert pendant tout l'appel : le propriétaire
peut l'interrompre à tout moment, comme dans un vrai appel, sans attendre son tour :

<img src="docs/assets/lezrag-voice-duplex.svg" alt="Chronologie animée d'un appel : Lezrag baisse la voix sous un bref « mm-hmm » et continue ; quand le propriétaire parle par-dessus, il s'arrête au bout de 0,7 s et écoute ; après une pause de 0,3 s, la transcription commence déjà ; pendant qu'un outil tourne, il dit « Un instant, je vérifie » ; la réponse est prononcée phrase par phrase à mesure qu'elle arrive" width="100%">

- **Écho supprimé.** Le son passe en mode appel vocal, avec l'annulation d'écho et la réduction de bruit du téléphone. Pendant que Lezrag parle, il faut une voix plus forte pour être prise en compte : sa propre voix ne l'interrompt donc jamais.
- **Parole détectée sur le téléphone.** Un petit modèle embarqué (Silero VAD) repère le début et la fin de chaque phrase du propriétaire. Aucun outil de reconnaissance vocale du système n'est utilisé, donc aucun bip de début ni de fin.
- **Tours de parole naturels.** Quand le propriétaire commence à parler par-dessus Lezrag, celui-ci baisse d'abord la voix. Un bref « mm-hmm » ou « oui » le laisse continuer ; parler pendant environ 0,7 s, ou dire « attends » ou « stop », l'arrête aussitôt pour écouter. Cela fonctionne en anglais et en arabe.
- **Faible latence.** Après une pause de 0,3 s, la phrase part déjà en transcription, au cas où elle serait finie ; si le propriétaire continue, cette copie est abandonnée. La réponse arrive phrase par phrase et chacune est prononcée dès son arrivée, la suivante étant préparée pendant la lecture de la précédente. Quand un outil prend du temps, Lezrag dit « Un instant, je vérifie » au lieu de se taire.

La parole est transcrite par Whisper sur le serveur (via Groq par défaut). La voix de Lezrag vient d'ElevenLabs, avec
Unreal Speech (en anglais) ou la voix du téléphone en secours.

**Ce qui le distingue.** Lezrag écoute pendant qu'il parle, comme seuls les modèles vocaux natifs les plus récents, et
en plus **il peut agir sur ce qu'il entend** : en plein appel, il peut lire des journaux, redémarrer un conteneur ou
lancer n'importe lequel de ses 85 outils, et tout ce qui modifie le serveur attend l'empreinte du propriétaire sur
l'écran d'appel. Il fonctionne avec n'importe quel LLM, avec bascule automatique, et un appel peut ne rien coûter.

<img src="docs/assets/lezrag-voice-systems.svg" alt="La même interruption dans trois systèmes : Lezrag baisse la voix, s'arrête au bout de 0,7 s, commence la transcription à une pause de 0,3 s et répond phrase par phrase, avec 85 outils et une approbation par empreinte ; un assistant à tour de rôle n'entend pas le propriétaire pendant qu'il parle et ne répond qu'après un bip et une longue attente ; un modèle full-duplex natif s'arrête presque aussitôt et répond à partir du son" width="100%">

| | **Lezrag** | Assistants vocaux à tour de rôle | Modèles full-duplex natifs (Moshi, OpenAI Realtime, Gemini Live) |
|---|---|---|---|
| Agit pendant l'appel | **Oui : ses 85 outils, approbation par empreinte pour les changements** | Selon l'application | Selon l'application |
| Modèle | **N'importe quel LLM texte, avec bascule** | Imposé | Un seul modèle audio |
| Coût d'une minute d'appel | **0 $ avec les offres gratuites**, ≈ 0,008–0,03 $ en payant | — | ≈ 0,012–0,048 $ |
| Micro pendant qu'il parle | **Ouvert, écho supprimé** | Fermé | Ouvert |
| Interruption | **Baisse la voix, s'arrête au bout de 0,7 s ; un « mm-hmm » le laisse continuer** | Attendre la fin, ou appuyer sur un bouton | S'arrête et écoute |
| Début de la réponse | **Phrase par phrase, transcription dès une pause de 0,3 s** | Une fois la réponse entièrement écrite | Presque aussitôt |

<img src="docs/assets/lezrag-voice-price.svg" alt="Coût d'une minute d'appel aux tarifs publics de décembre 2026 : Lezrag avec les offres gratuites 0 $, Lezrag avec Groq payant et la voix du téléphone environ 0,008 à 0,012 $, avec ElevenLabs environ 0,026 à 0,03 $ ; Gemini 3.8 Live environ 0,012 $, OpenAI gpt-realtime-2.1-mini environ 0,015 $, gpt-realtime-2.1 environ 0,048 $" width="100%">

<details>
<summary><b>Comment le coût a été calculé</b></summary>

Une minute d'appel, chaque côté parlant environ 30 secondes. Tarifs publics, relevés sur les pages de prix des fournisseurs en décembre 2026.

| Élément | Prix | Une minute |
|---|---|---|
| **Lezrag :** Whisper large v3 sur Groq | 0,111 $ par heure d'audio, au moins 10 s facturées par requête | 6 phrases courtes, certaines envoyées deux fois par la transcription anticipée : ≈ 0,002–0,004 $ |
| **Lezrag :** gpt-oss-120b sur Groq | 0,33 $ par million de jetons en entrée, 0,71 $ par million en sortie | 2 à 3 requêtes d'environ 8 000 jetons (dont 6 500 de définitions d'outils) : ≈ 0,006–0,008 $ |
| **Lezrag :** ElevenLabs Flash / Turbo | 0,04 $ pour 1 000 caractères | 30 s de parole font environ 450 caractères : ≈ 0,018 $ |
| OpenAI gpt-realtime-2.1 | 32 $ par million de jetons audio en entrée, 64 $ en sortie | 300 jetons entendus, 600 prononcés : ≈ 0,048 $ |
| OpenAI gpt-realtime-2.1-mini | 10 $ en entrée, 20 $ en sortie | ≈ 0,015 $ |
| Gemini 3.8 Live | 0,005 $ par minute entendue, 0,018 $ par minute prononcée | ≈ 0,012 $ |

Ces chiffres n'incluent pas l'historique de la conversation renvoyé à chaque tour, qui les augmente tous à mesure que
l'appel s'allonge. Avec les offres gratuites (Groq, Gemini) et la voix du téléphone, un appel Lezrag ne coûte rien ;
avec Groq payant et la voix du téléphone, seules les deux premières lignes comptent (≈ 0,008–0,012 $). Les modèles
natifs facturent dès la première minute, sauf l'offre gratuite de Gemini. Les poids de Moshi sont gratuits, mais il
tourne sur un GPU que vous hébergez. Ce que les modèles natifs font mieux : ils entendent le ton de la voix, pas
seulement les mots, et commencent à répondre un peu plus tôt.

</details>

<details>
<summary><b>Choix de conception</b></summary>

| Choix | Pourquoi |
| --- | --- |
| Trois niveaux de permission (lecture, réversible, destructeur) sous un plafond strict | Une erreur du modèle ne doit rien détruire : les actions destructrices exigent une pression humaine. |
| Un instantané avant chaque action destructrice | Revenir en arrière reste peu coûteux. |
| Deux jetons d'API Proxmox : un auditeur et un rôle d'opérateur limité | Moindre privilège : l'agent ne peut pas sortir de son rôle, même si on le lui demande. |
| L'hôte n'est accessible que par `host_helper` | Pas de shell libre sur l'hôte ; chaque appel est nommé, limité et journalisé dans journald. |
| Lezrag n'agit jamais sur son propre conteneur et n'a aucun outil pour en supprimer un | Il ne peut se détruire ni détruire les données. |
| La surveillance tourne sans LLM | Les alertes continuent quand les quotas sont épuisés ou qu'Internet est coupé. |
| Une notification seulement quand l'état change, plus un rappel toutes les 6 heures | Pas d'avalanche de notifications. |
| Plusieurs fournisseurs de LLM gratuits, dans l'ordre, avec bascule selon les en-têtes de limite | Quand un quota s'épuise, le suivant prend le relais avant une erreur. |
| Les secrets sont retirés de la sortie des outils avant d'atteindre un modèle | Rien ne fuit vers un fournisseur extérieur. |

</details>

<details>
<summary><b>Les deux clients : l'application Android et la console web</b></summary>

- **Application Android** (Kotlin, Jetpack Compose) : un dessin isométrique de la salle des serveurs où chaque conteneur est un bâtiment ; un appui sur l'un d'eux y amène la caméra et ouvre sa page sur place. Les notifications push natives portent des boutons **Approuver / Refuser**. Les problèmes urgents et les demandes d'approbation arrivent sous forme d'**appel vocal de Lezrag** (voir plus haut). Elle offre aussi une discussion vocale, un terminal protégé par un code PIN et un navigateur intégré qui diagnostique chaque service (état, temps de chargement, TLS).
- **Console web** (HTML, CSS et JavaScript simples, sans étape de build) : le même dessin porté en Canvas 2D avec les mêmes calculs de caméra et les mêmes animations, présenté comme un large tableau de bord avec des indicateurs, des graphiques et un dock flottant.
- **Énergie et chaleur :** la part de la consommation du processeur de chaque conteneur est calculée à partir de son temps CPU et des compteurs d'énergie RAPL, mesurée chaque minute et conservée 7 jours.
- **Réseau :** le trafic par interface, les appareils du réseau, les requêtes DNS de la maison et une alerte quand un nouvel appareil apparaît.

</details>

<a id="model"></a>

## <img src="docs/assets/icons/brain.svg" width="26" align="top"> Le modèle d'IA de Lezrag

<img src="docs/assets/model-stats.svg" alt="Qwen3.5-2B affiné pour Lezrag : 100 % d'appels d'outils valides, le bon outil 5 fois sur 6, environ 2 s par appel d'outil, 1 075 étapes d'entraînement, perte de 0,50 à 0,33, 0,9 Go de RAM" width="100%">

Lezrag répond grâce à un LLM dans le cloud. Pour le rendre indépendant, un petit modèle a été affiné pour sa tâche
précise, puis servi par llama.cpp sur le serveur lui-même : pas de cloud, pas de GPU, moins de 1 Go de RAM.

<img src="docs/assets/model-pipeline.svg" alt="Chaîne : Lezrag travaille, ses exécutions sont notées, exportées en jeu de données, entraînées sur Colab, quantifiées en GGUF, servies sur le serveur, et le modèle répond comme Lezrag" width="100%">

<details>
<summary><b>Détails de l'entraînement et des tests</b></summary>

| | |
| --- | --- |
| **Modèle de base** | Qwen3.5-2B, affinage LoRA |
| **Données, premier tour** | Jeux publics d'utilisation d'outils : ToolACE, Hermes function calling, ToolMind, sessions de terminal LiteCoder |
| **Matériel** | Google Colab T4 gratuit, 1 075 étapes, perte d'environ 0,50 à 0,33–0,42 |
| **Fichier du modèle** | GGUF Q4_K_M, 1,26 Go |
| **Service** | llama.cpp (version CPU officielle) sur le CT 201, 3 threads, environ 0,9 Go de RAM, CPU au repos proche de zéro |
| **Données collectées** | Chaque exécution de Lezrag avec ses appels d'outils, étiquetée par le 👍/👎 du propriétaire ou par son résultat, masquée, une exécution sur dix étant mise de côté pour les tests |

**Sur le vrai serveur :** le format des appels d'outils était correct à chaque fois ; il a choisi le bon outil pour 5
questions sur 6 et donné une réponse juste à partir du résultat de l'outil. Avec les 61 outils chargés, une requête en
cache prend environ 2 s par appel d'outil.

**Deuxième tour :** il ajoute les exécutions enregistrées de Lezrag lui-même, ciblées sur les deux cas manqués (une
demande de redémarrage à laquelle il a répondu en lisant les journaux, et un « diagnostic complet » qui a appelé 16
outils d'un coup).

**Matériel :** il est en pause sur cet i5-6500 à 4 cœurs, où il partage le processeur avec la production : la première
requête (6 500 jetons de définitions d'outils) prend 81 s et les réponses arrivent à 9–13 jetons/s. Le modèle, sa
configuration de service et le notebook d'entraînement sont conservés, prêts pour une machine avec plus de cœurs ou un
GPU.

</details>

<a id="notes"></a>

## <img src="docs/assets/icons/wrench.svg" width="26" align="top"> Notes techniques

<img src="docs/assets/problems.svg" alt="Quatre problèmes résolus : routage asymétrique via Tailscale corrigé par MASQUERADE, gel du GPU corrigé par nomodeset, erreur apt 401 corrigée par pve-no-subscription, expirations du shell web remplacées par SSH natif" width="100%">

Le diagnostic complet de chacun se trouve dans l'[analyse des incidents](docs/build-log/fr/08-troubleshooting.md).

<a id="repo"></a>

## <img src="docs/assets/icons/folder.svg" width="26" align="top"> Le dépôt

<table>
  <tr>
    <td width="60" align="center"><img src="docs/assets/icons/book.svg" width="30"></td>
    <td><a href="docs/build-log/fr/"><b>docs/build-log/fr/</b></a><br>La construction d'origine, étape par étape : BIOS, installation, script post-installation, Coolify, stockage, Tailscale, incidents, références.</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/assets/icons/terminal.svg" width="30"></td>
    <td><a href="commands/"><b>commands/</b></a><br>Le guide des commandes installé sur chaque serveur, consulté là-bas avec <code>cmds</code> (<code>cmds &lt;mot&gt;</code> y cherche). <code>./deploy.sh</code> l'installe par SSH. En anglais.</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/assets/icons/brain.svg" width="30"></td>
    <td><a href="lezrag/README.fr.md"><b>lezrag/</b></a><br>Tout le code de Lezrag : l'agent et son API (<a href="lezrag/jarvis/">Python, FastAPI</a>), la console web (<a href="lezrag/jarvis/web/">JS simple</a>), l'<a href="lezrag/android/">application Android</a> (Kotlin, Jetpack Compose), les <a href="lezrag/deploy/">scripts d'installation et de l'hôte</a> et le <a href="lezrag/finetune/">notebook d'affinage</a>. Son nom interne dans le code est encore <code>jarvis</code>. L'application compilée se trouve dans les <a href="https://github.com/melaynine-abdellah/Mel-homelab/releases/tag/lezrag-v1.0">releases</a>.</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/assets/icons/camera.svg" width="30"></td>
    <td><a href="media/"><b>media/</b></a><br>Les scripts qui enregistrent la visite vidéo et dessinent les images de cette page, ainsi que les vidéos.</td>
  </tr>
</table>

<a id="recording"></a>

## <img src="docs/assets/icons/camera.svg" width="26" align="top"> L'enregistrement des vidéos

La visite est enregistrée avec Playwright dans un Chromium sans interface, capturée image par image et encodée en
H.264 en 1080p. Un curseur dessiné glisse d'une cible à l'autre, et tout ce que repère
[`sensitive.mjs`](media/sensitive.mjs) (adresses IP et MAC, e-mails, comptes, noms d'hôtes publics, clés) est couvert
d'un rectangle noir plein dessiné sur la page avant la capture de l'image : la vidéo n'est donc jamais retouchée
ensuite.

```bash
cd media
npm install && npx playwright install chromium
node login.mjs          # se connecter à la main dans la fenêtre, puis la fermer
node rec-proxmox.mjs    # -> videos/proxmox.mp4
node rec-coolify.mjs    # -> videos/coolify.mp4
```

Lezrag est enregistré à travers [`lezrag-proxy.mjs`](media/lezrag-proxy.mjs), un proxy local qui ajoute le jeton d'API
sur le Mac (lu par SSH, jamais affiché) et ne transmet que des requêtes de lecture : le jeton n'entre jamais dans un
navigateur et l'enregistrement ne peut rien modifier :

```bash
JV_TOKEN=$(ssh mel "pct exec 202 -- sh -c 'grep ^JARVIS_API_TOKEN= /etc/jarvis/secrets.env | cut -d= -f2-'") node lezrag-proxy.mjs
node rec-lezrag.mjs     # dans un autre terminal
```

Les vidéos du téléphone sont enregistrées avec `adb shell screenrecord` pendant qu'un script navigue dans l'application
(écrans et commandes en lecture seule uniquement), à partir d'une version d'enregistrement de l'application dont la
fonction d'affichage du texte peint les mêmes motifs en rectangles noirs pleins ; le tiroir d'applications est flouté,
sauf l'icône de Lezrag. [`frame-phone.sh`](media/frame-phone.sh) place ensuite chacune dans un cadre de téléphone
dessiné par [`phone-frame.mjs`](media/phone-frame.mjs).

Les images de cette page sont dessinées par [`make-visuals.py`](media/make-visuals.py) et vérifiées avec
`node render.mjs <fichier.svg>`.

## <img src="docs/assets/icons/lock.svg" width="26" align="top"> Les secrets

> [!IMPORTANT]
> Aucun mot de passe, jeton ou clé n'est stocké dans ce dépôt. Ils restent sur les serveurs (par exemple
> `/root/credentials.txt` dans le CT 200 et `/etc/jarvis/secrets.env` dans le CT 202) ou dans un gestionnaire de mots
> de passe, et ne sont jamais envoyés à un modèle. Des repères comme `<YOUR_SECURE_PASSWORD>` indiquent où en placer un.
