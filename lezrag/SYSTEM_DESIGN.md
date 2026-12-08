# System design: mel homelab + Lezrag

How the system is built and why. As of **2026-12-05**. For current state and commands, see [HANDOVER.md](HANDOVER.md); for the build history, see [PLAN.md](PLAN.md).

## 1. Overview

```mermaid
flowchart TB
    subgraph Internet
        U[Visitors] -->|DuckDNS| R
        CF[Cloudflare Tunnel<br/>waiting for the token] -.-> N
    end
    subgraph Home["Home network LAN_SUBNET"]
        R[Router] --> H
        P[Owner's phone<br/>com.mel.jarvis app] -->|LAN or Tailscale| L
        subgraph H["Proxmox host .42 (i5-6500, 4 cores)"]
            HH[host_helper.sh<br/>forced-command SSH]
            HW[lezrag-hw<br/>RAPL, temperatures, profiles]
            NETD[lezrag-netd<br/>traffic and devices]
            TS[Tailscale subnet router]
            subgraph C100["CT 100 commercial-apps .49"]
                N[nginx 80/443<br/>limits + maintenance page] -->|TLS passthrough + proxy_protocol| T[Traefik 127.0.0.1:8081/8443]
                T --> APPS[Coolify apps]
                CO[Coolify :8000]
            end
            subgraph C200["CT 200 back-dors .50"]
                DB[(MariaDB / PostgreSQL / Redis)]
                FB[FileBrowser :8080]
            end
            subgraph C201["CT 201 study-lab .52"]
                LAB[Docker, nginx, local DBs<br/>PHP / Node / Python]
            end
            subgraph C202["CT 202 lezrag .53"]
                L[Lezrag API :8080] --- M[Monitor every minute]
                L --- NT[ntfy]
                L --- DNS[Home DNS]
                L --- SQ[(SQLite)]
            end
        end
        APPS --> DB
    end
    L -->|Proxmox API, limited tokens| H
    L -->|SSH, one key, one script| HH
    HH --> HW & NETD
    L -->|LiteLLM| LLM[Groq → Gemini → OpenRouter …]
    NT -->|stream| P
```

### Principles

- **Separation by role:** apps (100), data (200), study (201) and the agent (202) each live in their own container. A failure or experiment in one doesn't reach the others, and resource limits and backups can be set per role.
- **One entrance:** nginx is the only public face of CT 100. It limits request and connection rates, shows a maintenance page if Traefik/Coolify goes down, and passes TLS through without terminating it, so Coolify's certificates keep working. Traefik sees the visitor's real address through proxy_protocol.
- **The data stays inside:** CT 200 is not exposed to the internet; only the apps reach it over the LAN. study-lab's databases listen on localhost only.
- **Description lives with the server:** Proxmox tags and Notes (`en:` / `ar:` lines) are the single source of truth. The app and the agent read them, so a new server shows up with its description and kind without code changes.

## 2. Lezrag: the agent

```mermaid
flowchart LR
    subgraph Inputs
        PH[App / PWA] --> API
        CLI[jarvis chat / ask] --> AG
        MCP[MCP stdio<br/>proxmox / coolify] --> REG
        TIMER[monitor.timer<br/>every minute] --> MON
    end
    API[FastAPI<br/>api.py, app_api.py, web_api.py] --> AG[Agent loop<br/>agent.py]
    AG --> LLM[llm.py<br/>LiteLLM + provider order<br/>+ pre-emptive rate-limit switch]
    AG --> REG[Tool registry<br/>registry.py + tools_*.py]
    REG -->|read| X[Run]
    REG -->|reversible| X2[Run + log + notify]
    REG -->|destructive| APR[Approval request<br/>approvals.py] -->|button press<br/>10-minute one-time token| SNAP[Automatic snapshot] --> X3[Run]
    MON[monitor.py] -->|Finding fires/resolves| NOT[notify.py → ntfy]
    MON -->|new alert| DIAG[diagnose.py<br/>read-only tools]
    REG & MON --> DB[(SQLite<br/>audit, events, approvals, facts, hw, net)]
```

### Key decisions

| Decision | Why |
| --- | --- |
| Three permission tiers (read / reversible / destructive) with a ceiling `JARVIS_MAX_TIER` | A model mistake must not destroy anything; destructive actions need an explicit human press. |
| A snapshot before every destructive action, and before stopping 100 and 200 | It makes rolling back cheap, since there's no external backup (phase 0 was skipped). |
| Two Proxmox tokens: `monitor` (PVEAuditor) and `operator` (JarvisOperator) | Least privilege; the agent can't escalate beyond the role, even if asked. |
| The host is reached only through `host_helper.sh` with a forced-command key | No free shell on the host; every case is named, limited and logged in journald (`jarvis-host-helper`). |
| Lezrag never acts on CT 202, and has no tool that deletes a container | The agent can't destroy itself or the data. |
| The monitor runs without an LLM | Alerts keep working when quotas run out or the internet is down. |
| Notify on state change only (fault → recovery) plus a reminder every 6 hours | No notification flood. |
| Several LLM providers in order, switching on rate-limit headers | Free quotas: when one runs out, the next one picks up without a 429 error. |
| Secrets redacted from tool output before it goes to the model (`redact.py`) | Nothing leaks to an outside provider. |
| SQLite in a single file | One machine, low load; nothing to run. Lesson: don't keep a transaction open while calling the host (it caused "database is locked"). |

### Feature modules (pattern: tools + `checks()` for the monitor + `/api/app` routes + a screen in the app)

| Area | Lezrag | Host | App |
| --- | --- | --- | --- |
| Proxmox | `tools_proxmox.py`, `proxmox.py` | Proxmox API | Overview, Containers |
| Coolify | `tools_coolify.py` | Coolify API on .49:8000 | — |
| Network | `tools_net.py` | `host_net.py` / `lezrag-netd` | NetworkScreen + the router in the illustration |
| Hardware | `tools_hw.py` | `host_hw.py` / `lezrag-hw` | HardwareScreen + the power unit in the illustration |
| Phone | `tools_phone.py`, `voice.py`, `live.py` | — | Chat, calls, voice |
| Memory | `tools_memory.py`, `history.py` | — | — |
| Sites | `tools_sites.py` | Coolify API; `tunnel` in `host_helper.sh` → `lezrag-tunnel@<name>` in CT 100; home DNS | — |
| Files and web (after opencode) | `tools_files.py`, `tools_web.py` | `host_exec.sh` (root, writes approved) | — |

## 3. Power and cooling

```mermaid
sequenceDiagram
    participant M as Monitor (every minute)
    participant H as host_helper → lezrag-hw read
    participant D as SQLite hw
    participant A as App
    M->>H: hw read
    H-->>M: RAPL over 1 s + per-CT CPU time + temperatures + profile
    M->>D: store sample (7 days)
    M-->>M: cpu ≥ 85°C → alert (≥ 95 urgent + diagnosis); disk ≥ 50°C
    A->>A: every 30 s GET /api/app/hardware
    A->>A: draw watts, °C and fan speed by profile
```

- **Per-server share** = its CPU time ÷ (cores × sampling time) × package power. It's measured against the machine's whole capacity, so idle power stays with the host instead of being charged to the busy server.
- **Fans can't be controlled on this board.** The control is the **cooling profile** (power limits PL1/PL2, turbo, frequency policy), which reduces heat at the source; the board then slows its own fans. Profiles survive a reboot through `lezrag-hw.service`. Changing the profile is a reversible action.
- **In the illustration**, the fan speed is symbolic and follows the profile (quiet 3.6 s per turn, balanced 1.5 s, performance 0.65 s), faster when the CPU is hot. It isn't a real RPM reading.

## 4. Network

- `lezrag-netd` on the host counts interface traffic and the devices on the network; home DNS on CT 202 records lookups.
- The monitor raises security alerts (a new device, suspicious behaviour). Blocking a device is an action that needs the owner's approval.
- **API:** `/api/app/network`, `/rates`, `/dns`, `/captures`, `/devices/{mac}`.

## 5. The Android app

```mermaid
flowchart TB
    MA[MainActivity] --> ST[AppState in Core.kt<br/>navigation Screen/Tab, zoomTo]
    ST --> HS[HomeScreen<br/>TITLE+STATUS / CLUSTER / STATS / MENU]
    HS --> IS[IsoScene<br/>isometric drawing]
    HS -->|30 s| NV[rememberNetView] & HV[rememberHwView]
    ST --> SCR[Overview, Containers, Network, Hardware,<br/>Browser, Terminal, Chat, Alerts, Approval, Settings]
    PS[PushService<br/>persistent ntfy stream] --> NOTIF[Native notifications + approval buttons]
    ST --> API[Api in Core.kt<br/>Bearer token]
```

- **Transport:** HTTPS on the tailnet: `tailscale serve` on the host (`deploy/host_ts_serve.sh`) with a Let's Encrypt
  certificate, `https://<host>.<tailnet>.ts.net` for the API and `:8443` for ntfy. `deploy/host_lan_lock.sh` closes
  CT 202's plain-HTTP ports (80, 8080) to everything but the host. The app refuses plain HTTP to `*.ts.net`
  (`network_security_config.xml`).
- **Auth:** a Bearer token that the owner enters once. ntfy refuses anonymous readers; the app reads with a
  read-only ntfy token from `/api/app/ntfy`. Approval notifications carry only the request id, never a token. The terminal is also locked behind a PIN (`web_api.py`: `/unlock`).
- **Notifications:** `PushService` keeps one connection to self-hosted ntfy (topic `jarvis`) instead of the ntfy app. It depends on reaching it over the LAN or Tailscale. On Tailscale the app can use the host's own address: `lezrag-ts-forward.service` (from `deploy/host_ts_forward.sh`) forwards ports 8080 and 80 that arrive on `tailscale0` to CT 202, so the phone needs no subnet routes.
- **The illustration (`IsoScene`):**
  - A 20×20 floor: the main server in the middle, the router at the back, and servers at fixed places (7) then a ring.
  - The power unit sits on the floor in front and is linked to the main server by a cable: the front place up to 5 servers, the gap between the lower-left and front platforms at 6–7, and a reserved place in the ring beyond that.
  - Building types come from tags.
  - **Zoom and layout:** pinch to zoom and move the drawing (one finger moves it once zoomed in). The buttons in its corner zoom in or out, fit it back, and open the layout editor. In the editor, any building (a server, the host, the router or the power unit) can be dragged to a new place and resized, and the floor made larger or smaller (12–40 units). Overlapping buildings are outlined in red. The arrangement is saved on the phone (`Prefs.sceneLayout`, JSON: floor + moved places by key `host` / `router` / `power` / `ct:<vmid>`). Anything not moved keeps its place in the preset, so a new server still appears on its own.
  - **Presets** (in the editor), each made for a number of servers so every card stays readable: **Large** (up to 4, big platforms), **Classic** (up to 7), **Ring + cards** (up to 16: servers on a ring, and the cards docked around the edges with a line to each building, the drawing fitted inside them). **Auto** picks the first preset made for the current count. **Preview full** fills the free places with placeholders to see a preset at capacity. Cards next to buildings are pushed apart until none covers another (`nearRects`); docked cards go round in the same order as their buildings, so the lines don't cross (`frameSlots` + `dock`).
  - Everything is drawn back to front, and the cards and tap areas are Compose elements laid over the drawing.
- **In-app browser:** checks the services from inside the app, with diagnostics (status, load time, TLS, failed resources). It accepts self-signed certificates for private hosts only.
- **Opening and focus:** a splash on every open, controls popping in one by one, and the drawing revealed by a scan from the host. Tapping a building flies the camera to it and shows its page in place, instead of opening a new screen. Skeletons replace every "Loading…".

### The web page

The same features in plain HTML, CSS and JS (`jarvis/web`, no build step), on the same `/api/app` routes.

- **Why a port and not a WebView of the app:** the browser gets its own layout, a dashboard made for a wide screen after the owner's reference picture.
  - The drawing fills the page, with KPI tiles over it, summary strips and charts under it, and a floating dock instead of a sidebar.
- **What it shares with the app:** the drawing's rules (presets, places, building types), the camera math, the motion timings, and the snapping logo's keyframes.
  - So the drawing logic exists twice: `IsoScene.kt` (Compose) and `scene.js` (Canvas 2D). A change to one should be mirrored in the other.
- **What differs:** the web has no layout editor (places are always automatic). The home's old customizable card grid gave way to the fixed dashboard.

## 6. Security

- **Access from outside:** Tailscale (for management, Lezrag over HTTPS with `tailscale serve`), plus DuckDNS / a Cloudflare Tunnel (pending) for the apps only. No management port is open to the internet.
- **Secrets:** `/etc/jarvis/secrets.env` (640 root:jarvis) and `/root/credentials.txt` in CT 200. They're never printed, never sent to a model, and never typed by Claude into an interface.
- **Audit:** every tool call goes to SQLite, and every host call to the host's journald.
- **Approval:** a one-time token that expires after 10 minutes, then a snapshot, then the action.

## 7. Known limits

- **A single machine:** if the host goes down, there's no outside alert (the heartbeat `JARVIS_HEARTBEAT_URL` is empty).
- **No outside backup:** only local snapshots and dumps on the same disk.
- **Self-signed public certificate:** no Let's Encrypt yet.
- **The power estimate** covers only the CPU and memory (RAPL); the whole machine at the wall draws about 15–25 W more.
- **No version control:** the project isn't in git.
