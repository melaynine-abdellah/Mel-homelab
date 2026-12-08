# Lezrag

<p><b>English</b> · <a href="README.fr.md">Français</a></p>

**Landing page:** [https://melaynine-abdellah.github.io/Mel-homelab/](https://melaynine-abdellah.github.io/Mel-homelab/) (source in [landing/](landing/), sample data only).

Lezrag runs in container **202** (`lezrag`, formerly `jarvis`, address `CT202_IP`). It watches the server every
minute, alerts you through ntfy, answers your questions and carries out specific actions under split permissions. The
plan and the design are in [PLAN.md](PLAN.md). The code and the command keep the project's first name, `jarvis`.

> **Addresses:** `CT202_IP` stands for this container's address on the home network, and `HOST_IP` for the
> Proxmox host's.

> **For the next session:** start with [HANDOVER.md](HANDOVER.md) (state, commands and rules), then
> [SYSTEM_DESIGN.md](SYSTEM_DESIGN.md) (architecture and the reasons behind each decision).

<img src="../docs/assets/lezrag-tiers.svg" alt="Animated: a read request runs straight away; a reversible one runs and sends a notification; a destructive one waits for Approve, takes a snapshot, then runs" width="100%">

| Tier | Examples | What happens |
| --- | --- | --- |
| Read | Status, logs, Coolify, history | Runs straight away |
| Reversible | Restart, stop, snapshot, redeploy a Coolify app | Runs, then sends you a notification of what it did |
| Destructive | Force stop, restore a snapshot, delete a snapshot, edit a runbook | Sends you a request; you approve it in the app with your fingerprint, then it takes an automatic snapshot and runs |

Lezrag never acts on its own container (202) and has no tool that deletes a container.

<img src="../docs/assets/lezrag-tools.svg" alt="Lezrag's 85 tools by area and tier: 53 read, 19 reversible, 13 destructive" width="100%">

The picture is drawn from the tool registry by [`media/make-visuals.py`](../media/make-visuals.py): run it again
after adding a tool. How the app reaches the server, and what protects it, is in [SYSTEM_DESIGN.md](SYSTEM_DESIGN.md)
(the app section) and in the main [README](../README.md#lezrag).

## What it needs from you

1. **LLM keys** (for chat, diagnosis and voice) and a **Coolify token**:

   ```bash
   ssh -t mel "pct exec 202 -- nano /etc/jarvis/secrets.env"
   ```

   Fill in `GROQ_API_KEY` at least, then `GEMINI_API_KEY` and `OPENROUTER_API_KEY`. Create the Coolify token in
   Coolify › Keys & Tokens › API tokens with the read and deploy permissions, and put it in `COOLIFY_TOKEN`. After
   saving: `ssh mel pct exec 202 -- systemctl restart jarvis-api`.

2. **HTTPS on the tailnet (free):** in the Tailscale admin console, DNS page, keep MagicDNS on and enable
   "HTTPS Certificates". Then `ssh mel 'bash -s' < deploy/host_ts_serve.sh`. It serves Lezrag with a real
   Let's Encrypt certificate at `https://<host>.<tailnet>.ts.net` (API and web console) and ntfy at `:8443`, on the
   tailnet only. In the app, set the server address to that name. Once the phone works over HTTPS, close the plain
   HTTP ports with `ssh mel 'bash -s' < deploy/host_lan_lock.sh` (it also retires `host_ts_forward.sh`, the old
   plain-HTTP way in). Until then, `http://CT202_IP:8080` and ntfy on `http://CT202_IP` still work.

3. **The web console:** open `https://<host>.<tailnet>.ts.net` in a browser. It asks for the access token once; the token is
   `JARVIS_API_TOKEN` in the secrets file. The next section describes it.

## The web console

It follows the look and motion of the phone app.

- **On opening:** a splash screen where the logo snaps its fingers and a line fills up. It stays at least 3 seconds,
  until the server answers, then the buttons come in one after another. It also shows when you come back to the page
  after more than two minutes in another tab.
- **Home:**
  - **The drawing:** the server drawing fills the page and appears as a glowing line that starts at the central
    server and spreads to the edges of the floor. Each building has a card with its figures above it.
  - **At the top:** CPU, memory, disk and power draw in watts.
  - **Below the drawing:** a summary of services, alerts, approvals and storage, then the server's details and two
    charts of CPU load, and of power and temperature, over the last hour.
- **Tapping a building** (the central server, the power unit, the router or any container):
  - The camera moves in on it and the rest of the home page fades out, then its page appears in place, with tabs to
    move between buildings.
  - To go back: the "← Home" button, the Esc key or the browser's back button.
- **Zoom and pan:** the +, − and fit buttons at the bottom right of the drawing, or a trackpad pinch (or Ctrl with the
  mouse wheel). Once zoomed in, drag the drawing to move it.
- **Navigation:** a floating dock at the bottom with a button for each page (Home, Chat, Live, Containers, Alerts,
  Terminal); its name shows on hover. At its end: the connection state, the language button and the sign-out button.
- **While loading:** grey animated shapes stand in for each part until its data arrives.

## Commands (inside container 202)

| Command | What it does |
| --- | --- |
| `jarvis chat` / `jarvis ask "..."` | A conversation / a single question |
| `jarvis status` | The state straight from the tools, without an LLM |
| `jarvis tools` | The tools and their tiers |
| `jarvis approvals` | Recent approval requests |
| `jarvis diagnose svc.minio "MinIO is not answering"` | Diagnose now |
| `jarvis monitor -v` / `jarvis summary` | One monitoring cycle / the morning summary, now |
| `jarvis test-notify` | A test notification |
| `jarvis dataset stats` / `jarvis dataset export` | Training data for the local model: statistics / a redacted export |
| `jarvis rate last 1` | Rate the last answer (1 good, -1 bad, 0 clears) |

## MCP from any client

```bash
ssh mel pct exec 202 -- /usr/local/bin/jarvis mcp proxmox
```

```bash
ssh mel pct exec 202 -- /usr/local/bin/jarvis mcp coolify
```

Both are MCP servers on stdio, with the same permission, approval and logging rules.

## Files in the container

| Path | Contents |
| --- | --- |
| `/etc/jarvis/jarvis.env` | Settings: limits, services, models, `JARVIS_MAX_TIER` |
| `/etc/jarvis/secrets.env` | Secrets (640 root:jarvis) |
| `/etc/jarvis/runbooks/` | Runbooks (you write them) |
| `/var/lib/jarvis/jarvis.db` | Alerts, events, approvals, facts, and a log of every tool call |

Logs: `journalctl -u jarvis-api -n 50` and `journalctl -u jarvis-monitor -n 50`. On the host, every call to the
restricted script is logged: `journalctl -t jarvis-host-helper`.

## Updating

```bash
./deploy/deploy.sh
```

It redeploys from the Mac and leaves the secrets and existing values untouched.
