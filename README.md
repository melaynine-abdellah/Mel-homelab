<p align="center">
  <img src="docs/assets/banner.svg" alt="mel: a private cloud on one desktop PC, run by its own AI agent" width="100%">
</p>

<p align="center"><b>English</b> · <a href="README.fr.md">Français</a></p>

<p align="center"><a href="https://melaynine-abdellah.github.io/Mel-homelab/"><b>▶ Open the Lezrag landing page</b></a></p>

<p align="center">
  <a href="#tour"><b>Video tour</b></a> ·
  <a href="#machine"><b>Machine</b></a> ·
  <a href="#architecture"><b>Architecture</b></a> ·
  <a href="#lezrag"><b>Lezrag</b></a> ·
  <a href="#model"><b>AI model</b></a> ·
  <a href="#notes"><b>Engineering notes</b></a> ·
  <a href="#repo"><b>Repository</b></a>
</p>

A single office desktop turned into a private cloud. Proxmox VE runs four isolated Linux containers that host
web apps, their databases, a study lab, and **Lezrag**: an AI agent that watches the server every minute, explains
what goes wrong, and fixes it with the owner's approval. Nothing is open on the home router; remote access goes
through a Tailscale (WireGuard) mesh.

<p align="center">
  <img src="docs/assets/previews/lezrag.gif" alt="Lezrag's web console: the isometric control room" width="100%">
</p>

<a id="tour"></a>

## <img src="docs/assets/icons/play.svg" width="26" align="top"> Video tour

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/assets/previews/proxmox.gif" width="100%"><br><b>Proxmox VE</b><br><sub>The host, its four containers and their live graphs</sub><br><a href="media/videos/proxmox.mp4">▶ Full video · 59 s</a></td>
    <td align="center" width="33%"><img src="docs/assets/previews/coolify.gif" width="100%"><br><b>Coolify</b><br><sub>Projects, the running app, and the server it deploys to</sub><br><a href="media/videos/coolify.mp4">▶ Full video · 38 s</a></td>
    <td align="center" width="33%"><img src="docs/assets/previews/lezrag.gif" width="100%"><br><b>Lezrag</b><br><sub>Servers, power, network, alerts and chat</sub><br><a href="media/videos/lezrag.mp4">▶ Full video · 93 s</a></td>
  </tr>
</table>

<p align="center"><b>On the phone: the Lezrag Android app</b></p>

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/assets/previews/phone-servers.gif" width="260"><br><b>Servers and CLI</b><br><sub>Opening the app, the server room, a container, the overview, and read-only commands in the terminal</sub><br><a href="media/videos/phone-servers.mp4">▶ Full video · 60 s</a></td>
    <td align="center" width="33%"><img src="docs/assets/previews/phone-lezrag.gif" width="260"><br><b>Lezrag</b><br><sub>Asking the agent for the server's status, then its faults and diagnoses with suggested fixes</sub><br><a href="media/videos/phone-lezrag.mp4">▶ Full video · 50 s</a></td>
    <td align="center" width="33%"><img src="docs/assets/previews/phone-call.gif" width="260"><br><b>Lezrag calls</b><br><sub>Asked to call, it rings the phone, then talks and listens at the same time, so the owner can cut in at any moment (the video has no sound)</sub><br><a href="media/videos/phone-call.mp4">▶ Full video · 52 s</a></td>
  </tr>
</table>

<p align="center"><a href="https://github.com/melaynine-abdellah/Mel-homelab/releases/tag/lezrag-v1.0"><b>⬇ Download the Android app (APK)</b></a> · <a href="lezrag/"><b>Source code</b></a></p>

<sub>Recorded by script, with sensitive text covered by black boxes before each frame is captured. See <a href="#recording">how</a>.</sub>

<a id="machine"></a>

## <img src="docs/assets/icons/cpu.svg" width="26" align="top"> The machine

<img src="docs/assets/machine.svg" alt="i5-6500 with 4 cores, 20 GB RAM, 1 TB HDD on ext4, Proxmox VE 9.2, 0 open ports, auto power-on" width="100%">

<details>
<summary><b>Why these choices</b></summary>

- **LXC only, no VMs:** containers share the host's kernel, so a mechanical disk isn't drowned by several full systems.
- **ext4, not ZFS:** copy-on-write would multiply writes on the HDD; the 20 GB of RAM absorb most I/O as page cache.
- **Power-on after an outage** is set in the BIOS, so the server comes back without anyone touching it.

</details>

<a id="architecture"></a>

## <img src="docs/assets/icons/network.svg" width="26" align="top"> Architecture

<img src="docs/assets/architecture.svg" alt="Visitors reach CT 100 over HTTPS; the owner reaches everything over Tailscale; four containers on the Proxmox host" width="100%">

<details>
<summary><b>The four containers in text</b></summary>

| CT | Name | Role |
| --- | --- | --- |
| 100 | `commercial-apps` | The public apps. Coolify deploys them in Docker; nginx in front limits request and connection rates, shows a maintenance page if the apps go down, and passes TLS through to Traefik with `proxy_protocol`. |
| 200 | `back-dors` | The apps' data: MariaDB, PostgreSQL, Redis, and FileBrowser for personal files. Reachable from the LAN only. |
| 201 | `study-lab` | A sandbox for learning: Docker, nginx, PHP 8.2, Node 18, Python 3.11, with databases on localhost only. |
| 202 | `lezrag` | Lezrag: its API and web console, the minute-by-minute monitor, home DNS, push notifications and the audit log. |

**On the host:** a Tailscale subnet router, `tailscale serve` (Lezrag over HTTPS on the tailnet), `host_helper` (the agent's only way in: a forced-command SSH key, every case named and logged), `lezrag-hw` (power from RAPL counters, temperatures, cooling profiles) and `lezrag-netd` (traffic and devices on the network).

**Single source of truth:** each container's Proxmox tags and Notes describe it, so a new server appears in the app with its kind and description without any code change.

</details>

<a id="lezrag"></a>

## <img src="docs/assets/icons/brain.svg" width="26" align="top"> Lezrag, the agent that runs the server

<img src="docs/assets/lezrag-highlights.svg" alt="85 tools, 3 permission tiers, a 10-minute approval window with the fingerprint, 1-minute monitor cycle, secrets redacted, LLM failover, 2 clients, power per container" width="100%">

### The toolbox

Lezrag doesn't guess at the server: it acts through **85 tools**, and every one has a permission tier. Reading
runs at once; anything that changes the server is logged and notified; anything destructive waits for the
owner's fingerprint on the phone, and a container is snapshotted before it changes. The image below is drawn
from the tool registry itself, so it always matches the code.

<img src="docs/assets/lezrag-tools.svg" alt="Lezrag's 85 tools by area: Proxmox 16 (containers, snapshots, storage, forecasts), Coolify and sites 17 (apps, deploys, public links), network 19 (devices, traffic, DNS, firewall, captures), host and files 14 (logs, health, shell, read and edit files), memory and web 13 (facts, runbooks, alerts, search, tasks), power and cooling 3, phone calls 3. 53 read tools run at once, 19 reversible ones are logged and notified, 13 destructive ones wait for the fingerprint." width="100%">

<details>
<summary><b>How the app and the server talk, and what keeps it safe</b></summary>

| Layer | What it does |
| --- | --- |
| **Transport** | HTTPS only, on the Tailscale network: `tailscale serve` on the host gives Lezrag a real Let's Encrypt certificate (`https://<host>.<tailnet>.ts.net`, ntfy on `:8443`). Its plain-HTTP ports are closed to the home network, the other containers and the subnet route. The app refuses plain HTTP to `*.ts.net`. Free: no paid service. |
| **Who can call the API** | A Bearer token entered once in the app or the web console. The web terminal also needs a PIN. |
| **Approvals** | A destructive action waits for the fingerprint in the app (or the PIN on the web), for up to 10 minutes. The push notification carries only the request id, never a token. |
| **Push notifications** | Self-hosted ntfy refuses anonymous readers. Lezrag publishes with its own token; the app reads with a read-only one it gets from the API. |
| **The agent itself** | Files that hold secrets (keys, env files, shell histories, `/proc/*/environ`…) are refused, links are resolved first. `web_fetch` opens only known documentation sites, recent search results and links the owner sent, never an internal address the owner didn't give, so a page or a log line can't make Lezrag send data out. Secrets are redacted before anything reaches a model. |

Next on the list: per-device tokens kept in the Android Keystore, then a fingerprint the server checks itself.

</details>

<img src="docs/assets/lezrag-architecture.svg" alt="Inputs from the Android app, web console, CLI and MCP go through FastAPI to the agent loop, the LLM router and the tool registry; actions pass read, reversible or destructive tiers; the monitor runs without an LLM and pushes alerts through ntfy" width="100%">

<img src="docs/assets/lezrag-call.svg" alt="When something critical breaks, the monitor sends a push tagged telephone; the phone rings full screen over the lock screen and Lezrag talks the owner through it by voice" width="100%">

When a container that should run goes down or a watched service stops answering, Lezrag doesn't just send a
notification: **it calls the owner's phone**. The Android app rings like a real incoming call, over the lock screen.
On answering, Lezrag reads the alert aloud and the conversation goes on hands-free. Anything it wants to run still
needs the owner's fingerprint on the call screen.

**Full-duplex voice: it listens while it talks.** The microphone stays open for the whole call, so the owner can cut in
at any moment, as on a real phone call, instead of waiting for a turn:

<img src="docs/assets/lezrag-voice-duplex.svg" alt="Animated timeline of a call: Lezrag lowers its voice under a short mm-hmm and carries on; when the owner talks over it, it stops after 0.7 s and listens; after a 0.3 s pause transcription already starts; while a tool runs it says One moment, checking; the answer is spoken sentence by sentence as it streams" width="100%">

- **Echo cancelled.** Audio runs in voice-call mode with the phone's echo canceller and noise suppressor. While Lezrag is talking, a louder voice is needed to count, so its own voice never interrupts it.
- **Speech detected on the phone.** A small on-device model (Silero VAD) finds where each of the owner's sentences starts and ends. There is no system speech recognizer, so there are no start and stop beeps.
- **Natural turn-taking.** When the owner starts talking over Lezrag, it first lowers its voice. A short "mm-hmm" or "yeah" lets it carry on; talking on for about 0.7 s, or saying "wait" or "stop", makes it stop at once and listen. This works in English and Arabic.
- **Low latency.** After a 0.3 s pause the sentence is already sent for transcription, in case it is over; if the owner goes on, that copy is dropped. The answer streams in sentence by sentence and each one is spoken as soon as it arrives, with the next fetched while the current one plays. When a tool takes time, Lezrag says "One moment, checking." instead of going silent.

Speech becomes text with Whisper on the server (through Groq by default). Lezrag's voice comes from ElevenLabs, with
Unreal Speech (English) or the phone's own voice as fallbacks.

**Why it stands out.** Lezrag listens while it talks, as only the newest native voice models do, and on top of that
**it can act on what it hears**: in the middle of a call it can read logs, restart a container or run any of its 85
tools, and anything that changes the server waits for the owner's fingerprint on the call screen. It runs on any LLM,
with failover, and a call can cost nothing.

<img src="docs/assets/lezrag-voice-systems.svg" alt="The same interruption in three systems: Lezrag lowers its voice, stops after 0.7 s, starts transcribing at a 0.3 s pause and answers sentence by sentence, with 85 tools and fingerprint approval; a turn-based assistant does not hear the owner while it talks and answers only after a beep and a long wait; a native full-duplex model stops almost at once and answers from the audio" width="100%">

| | **Lezrag** | Turn-based voice assistants | Native full-duplex models (Moshi, OpenAI Realtime, Gemini Live) |
|---|---|---|---|
| Acts during the call | **Yes: all 85 tools, fingerprint approval for changes** | Depends on the app | Depends on the app |
| Model | **Any text LLM, with failover** | Fixed | One audio model |
| Cost of a minute of call | **$0 on free tiers**, ≈ $0.008–0.03 paid | — | ≈ $0.012–0.048 |
| Microphone while it talks | **On, echo cancelled** | Off | On |
| Cutting in | **Lowers its voice, stops after 0.7 s; a "mm-hmm" lets it go on** | Wait for the end, or press a button | Stops and listens |
| Answer starts | **Sentence by sentence, transcription starts at a 0.3 s pause** | After the whole answer is written | Almost at once |

<img src="docs/assets/lezrag-voice-price.svg" alt="Cost of one minute of a call at December 2026 list prices: Lezrag on free tiers $0, Lezrag on paid Groq with the phone's voice about $0.008 to $0.012, with ElevenLabs about $0.026 to $0.03; Gemini 3.8 Live about $0.012, OpenAI gpt-realtime-2.1-mini about $0.015, gpt-realtime-2.1 about $0.048" width="100%">

<details>
<summary><b>How the cost was worked out</b></summary>

One minute of call, each side talking about 30 seconds. List prices, read on the providers' pricing pages in December 2026.

| Part | Price | One minute |
|---|---|---|
| **Lezrag:** Whisper large v3 on Groq | $0.111 per hour of audio, at least 10 s billed per request | 6 short sentences, some sent twice by the early transcription: ≈ $0.002–0.004 |
| **Lezrag:** gpt-oss-120b on Groq | $0.33 per million input tokens, $0.71 per million output | 2–3 requests of about 8,000 tokens (6,500 are the tool definitions): ≈ $0.006–0.008 |
| **Lezrag:** ElevenLabs Flash / Turbo | $0.04 per 1,000 characters | 30 s of speech is about 450 characters: ≈ $0.018 |
| OpenAI gpt-realtime-2.1 | $32 per million audio tokens in, $64 out | 300 tokens heard, 600 spoken: ≈ $0.048 |
| OpenAI gpt-realtime-2.1-mini | $10 in, $20 out | ≈ $0.015 |
| Gemini 3.8 Live | $0.005 per minute heard, $0.018 per minute spoken | ≈ $0.012 |

The figures leave out the conversation history that every turn sends again, which raises all of them as a call grows.
On free tiers (Groq, Gemini) and the phone's own voice, a Lezrag call costs nothing; with paid Groq and the phone's
voice, only the first two lines count (≈ $0.008–0.012). The native models charge from the first minute, except Gemini's
free tier. Moshi's weights are free, but it runs on a GPU you host. What the native models do better: they hear the tone
of voice, not only the words, and start answering a moment sooner.

</details>

<details>
<summary><b>Design decisions</b></summary>

| Decision | Why |
| --- | --- |
| Three permission tiers (read, reversible, destructive) under a hard ceiling | A model's mistake must not destroy anything: destructive actions need a human press. |
| A snapshot before every destructive action | Rolling back stays cheap. |
| Two Proxmox API tokens: an auditor and a limited operator role | Least privilege: the agent can't go beyond its role, even if asked. |
| The host is reached only through `host_helper` | No free shell on the host; every call is named, limited and logged in journald. |
| Lezrag never acts on its own container and has no tool that deletes one | It can't destroy itself or the data. |
| The monitor runs without an LLM | Alerts keep working when quotas run out or the internet is down. |
| Notify on a change of state only, plus a reminder every 6 hours | No notification flood. |
| Several free LLM providers in order, switching on rate-limit headers | When one quota runs out, the next takes over before an error. |
| Secrets redacted from tool output before it reaches a model | Nothing leaks to an outside provider. |

</details>

<details>
<summary><b>The two clients: Android app and web console</b></summary>

- **Android app** (Kotlin, Jetpack Compose): an isometric drawing of the server room where each container is a building; tapping one flies the camera to it and opens its page in place. Native push notifications carry **Approve / Deny** buttons. Urgent problems and approval requests arrive as a **voice call from Lezrag** (see above). It also has chat with voice, a terminal locked behind a PIN, and an in-app browser that diagnoses each service (status, load time, TLS).
- **Web console** (plain HTML, CSS and JavaScript, no build step): the same drawing ported to Canvas 2D with the same camera maths and motion timings, laid out as a wide dashboard with KPI tiles, charts and a floating dock.
- **Power and heat:** each container's share of the CPU's power is computed from its CPU time and the RAPL energy counters, sampled every minute and kept for 7 days.
- **Network:** traffic per interface, the devices on the network, home DNS lookups, and an alert when a new device appears.

</details>

<a id="model"></a>

## <img src="docs/assets/icons/brain.svg" width="26" align="top"> Lezrag's own AI model

<img src="docs/assets/model-stats.svg" alt="Qwen3.5-2B fine-tuned for Lezrag: 100% valid tool calls, 5 of 6 right tools, about 2 s per tool call, 1,075 training steps, loss 0.50 to 0.33, 0.9 GB RAM" width="100%">

Lezrag answers through a cloud LLM. To make it independent, a small model was fine-tuned for its exact job,
then served by llama.cpp on the server itself: no cloud, no GPU, under 1 GB of RAM.

<img src="docs/assets/model-pipeline.svg" alt="Pipeline: Lezrag works, runs are rated, exported as a dataset, trained on Colab, quantized to GGUF, served on the server, and the model answers as Lezrag" width="100%">

<details>
<summary><b>Training and test details</b></summary>

| | |
| --- | --- |
| **Base model** | Qwen3.5-2B, LoRA fine-tuning |
| **Training data, round 1** | Public tool-use sets: ToolACE, Hermes function calling, ToolMind, LiteCoder terminal sessions |
| **Hardware** | Free Google Colab T4, 1,075 steps, loss from about 0.50 to 0.33–0.42 |
| **Model file** | GGUF Q4_K_M, 1.26 GB |
| **Serving** | llama.cpp (official CPU build) on CT 201, 3 threads, about 0.9 GB of RAM, idle CPU near zero |
| **Collected data** | Every Lezrag run with its tool calls, labelled by the owner's 👍/👎 or by its outcome, redacted, and every 10th run held out for testing |

**On the real server:** the tool-call format was right every time; it chose the right tool for 5 of 6 questions
and gave a correct answer from the tool's result. With all 61 tools loaded, a cached request takes about 2 s per
tool call.

**Round 2:** adds Lezrag's own recorded runs, aimed at the two cases it missed (a restart request it answered by
reading logs, and a "full diagnosis" that called 16 tools at once).

**Hardware:** it is paused on this 4-core i5-6500, where it shares the CPU with production: the first request
(6,500 tokens of tool definitions) takes 81 s and answers come at 9–13 tokens/s. The model, its serving setup and
the training notebook are kept, ready for a machine with more cores or a GPU.

</details>

<a id="notes"></a>

## <img src="docs/assets/icons/wrench.svg" width="26" align="top"> Engineering notes

<img src="docs/assets/problems.svg" alt="Four problems solved: asymmetric routing over Tailscale fixed with MASQUERADE, GPU freeze fixed with nomodeset, apt 401 fixed with pve-no-subscription, web shell timeouts replaced by native SSH" width="100%">

The full diagnosis of each one is in the [troubleshooting post-mortem](docs/build-log/08-troubleshooting.md).

<a id="repo"></a>

## <img src="docs/assets/icons/folder.svg" width="26" align="top"> Repository

<table>
  <tr>
    <td width="60" align="center"><img src="docs/assets/icons/book.svg" width="30"></td>
    <td><a href="docs/build-log/"><b>docs/build-log/</b></a><br>The original build, step by step: BIOS, install, post-install script, Coolify, storage, Tailscale, incidents, references.</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/assets/icons/terminal.svg" width="30"></td>
    <td><a href="commands/"><b>commands/</b></a><br>The command guide installed on every server, read there with <code>cmds</code> (<code>cmds &lt;word&gt;</code> searches it). <code>./deploy.sh</code> installs it over SSH.</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/assets/icons/brain.svg" width="30"></td>
    <td><a href="lezrag/"><b>lezrag/</b></a><br>Lezrag's full source: the agent and its API (<a href="lezrag/jarvis/">Python, FastAPI</a>), the web console (<a href="lezrag/jarvis/web/">plain JS</a>), the <a href="lezrag/android/">Android app</a> (Kotlin, Jetpack Compose), the <a href="lezrag/deploy/">install and host scripts</a>, and the <a href="lezrag/finetune/">fine-tuning notebook</a>. Its internal name in the code is still <code>jarvis</code>. The built app is in the <a href="https://github.com/melaynine-abdellah/Mel-homelab/releases/tag/lezrag-v1.0">releases</a>.</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/assets/icons/camera.svg" width="30"></td>
    <td><a href="media/"><b>media/</b></a><br>The scripts that record the video tour and draw this page's images, and the videos.</td>
  </tr>
</table>

<a id="recording"></a>

## <img src="docs/assets/icons/camera.svg" width="26" align="top"> Recording the videos

The tour is recorded with Playwright in a headless Chromium, captured frame by frame and encoded to H.264 at 1080p.
A drawn cursor glides between targets, and every match of [`sensitive.mjs`](media/sensitive.mjs) (IP and MAC
addresses, e-mails, accounts, public host names, keys) is covered by a solid black box drawn over the page before
the frame is taken, so the video itself is never edited afterwards.

```bash
cd media
npm install && npx playwright install chromium
node login.mjs          # sign in by hand in the window, then close it
node rec-proxmox.mjs    # -> videos/proxmox.mp4
node rec-coolify.mjs    # -> videos/coolify.mp4
```

Lezrag is recorded through [`lezrag-proxy.mjs`](media/lezrag-proxy.mjs), a local proxy that adds the API token on
the Mac (read over SSH, never printed) and forwards read requests only, so the token never goes into a browser
and the recording can't change anything:

```bash
JV_TOKEN=$(ssh mel "pct exec 202 -- sh -c 'grep ^JARVIS_API_TOKEN= /etc/jarvis/secrets.env | cut -d= -f2-'") node lezrag-proxy.mjs
node rec-lezrag.mjs     # in another terminal
```

The phone videos are recorded with `adb shell screenrecord` while a script taps through the app (read-only
screens and commands only), from a recording build of the app whose text function paints the same patterns as
solid black boxes; the app drawer is blurred except for Lezrag's icon. [`frame-phone.sh`](media/frame-phone.sh) then puts each one in a
phone frame drawn by [`phone-frame.mjs`](media/phone-frame.mjs).

The images on this page are drawn by [`make-visuals.py`](media/make-visuals.py) and checked with `node render.mjs <file.svg>`.

## <img src="docs/assets/icons/lock.svg" width="26" align="top"> Secrets

> [!IMPORTANT]
> No password, token or key is stored in this repository. They stay on the servers (for example
> `/root/credentials.txt` in CT 200 and `/etc/jarvis/secrets.env` in CT 202) or in a password manager, and are
> never sent to a model. Placeholders such as `<YOUR_SECURE_PASSWORD>` mark where one goes.
