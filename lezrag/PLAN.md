# Plan for building Lezrag

This is the full plan for building Lezrag (called Jarvis while it was built) as described in "Jarvis: a specialised
agent for a Proxmox server", split into six phases. Phases 1 to 5 are built and deployed in container 202
(5 December 2026); the owner chose to skip phase 0.

<img src="../docs/assets/lezrag-phases.svg" alt="Animated: the six build phases fill in one after another; phase 0, backups, is skipped and replaced by a snapshot before every destructive action; phases 1 to 5 are done" width="100%">

| Phase | What it adds | State |
| --- | --- | --- |
| 0 | Backups to the laptop's disk | **Skipped by the owner's decision.** Instead: an automatic snapshot before every destructive action, and no tool that deletes a container |
| 1 | The monitor, ntfy alerts, read tools and `jarvis chat` | **Done** |
| 2 | Reversible actions (restart, stop, snapshot, Coolify) | **Done** |
| 3 | Destructive actions behind an approval button and an automatic snapshot | **Done** |
| 4 | Memory, runbooks, diagnosis and voice | **Done** (voice through Whisper on Groq only, without a local faster-whisper) |
| 5 | An API and a phone page (PWA) | **Done.** A native phone app was still to come |

What was built, against the specification:

| Specification | Implementation |
| --- | --- |
| Specific tools over MCP for Proxmox and Coolify | Two MCP servers, `jarvis mcp proxmox` (28 tools) and `jarvis mcp coolify`, with the same permission and approval rules |
| A plan, then a button approval, then a snapshot, then the action | A destructive tool sends a request with Approve / Deny buttons through ntfy, with a one-time token that expires after 10 minutes, then a `jarvis_auto_*` snapshot, then the action |
| Not as root | Two tokens: `monitor` (PVEAuditor) and `operator` (JarvisOperator: start/stop, snapshots and restore only). Logs come through an SSH key restricted to a read-only script on the host, with no shell |
| Runbooks you write | `/etc/jarvis/runbooks/*.md`. Lezrag reads them and proposes changes as a diff that needs approval |
| Memory of the server | An inventory the monitor keeps up to date, a failure count per item, and facts Lezrag saves (`remember_fact`) |
| Diagnosis before action | On a new alert: a diagnosis with read tools only, sent to you as a notification; nothing is run |
| Two models | `JARVIS_MODELS` for chat, `JARVIS_MODELS_COMPLEX` for diagnosis, switching ahead of time when usage limits get close |

## Architecture

Lezrag runs in LXC container 202 and talks to Proxmox through its API with a limited token, never through SSH or root.

```
your phone ──(Tailscale)──> ntfy in container 202 <── the monitor (every minute, no LLM)
                                                  <── the morning summary (07:00)
you ──> jarvis chat ──> agent loop ──> LLM (Groq → Gemini → OpenRouter)
                             │
                             └──> tool registry (tools.py) ──> Proxmox API with the jarvis@pve token
                                  every call is logged in SQLite
```

Every tool has one of three permission tiers, and the agent refuses any tool above the tier allowed in the settings
(`JARVIS_MAX_TIER`):

| Tier | Examples | Condition |
| --- | --- | --- |
| `read` | Status, containers, storage, tasks | None |
| `reversible` | Restart, stop, snapshot | Runs and is logged |
| `destructive` | Delete, firewall, free shell | Button approval, and a snapshot first |

## Phase 0: backups (prerequisite)

Lezrag gets no permission to act until a backup is running and a restore has been tested.

1. Set up the laptop's disk as Proxmox storage (NFS or SMB from the Mac, or a USB disk on the server).
2. Create a daily `vzdump` job for every container in `snapshot` mode with `zstd` compression, keeping the last 7.
3. Restore one container to a new ID as a test, check that it works, then delete it.
4. Add a "last backup older than 26 hours" check to the monitor (ready to add in `monitor.py`).

**Done when:** every container has a backup less than a day old, and a test restore has succeeded.

## Phase 1: read and alert only (done)

| Component | File | What it does |
| --- | --- | --- |
| Monitor | `jarvis/monitor.py` | Every minute: RAM, disk and load, containers stopped although set to `onboot`, full containers, storage, ports, failed tasks, server reboots, and the Proxmox API going down |
| Alerts | `jarvis/notify.py` | Sent only when the state changes (failure, then recovery), with a reminder every 6 hours while a failure lasts |
| Morning summary | `monitor.summary()` | Every day at 07:00, Nouakchott time |
| Read tools | `jarvis/tools.py` | 8 tools, all at the `read` tier |
| The brain | `jarvis/llm.py`, `jarvis/agent.py` | LiteLLM with a fallback order, and secrets removed from tool output before it is sent |
| Log | `jarvis/db.py` | SQLite: alert state, events and every tool call |

Permissions in this phase:

- The Proxmox token `jarvis@pve!monitor` has only the `PVEAuditor` role, so it cannot change anything even if asked to.
- The ntfy server lets anyone on your network read, and only Lezrag's token publish.

**What it needs from you:** put the Groq, Gemini and OpenRouter keys in `/etc/jarvis/secrets.env` inside container
202, and subscribe to the `jarvis` topic in the ntfy app on your phone. Details are in `README.md`.

**Done when:** an alert reaches the phone within two minutes of a container stopping, and `jarvis ask` answers about
the server's state from the tools.

## Phase 2: reversible actions

Starts once phase 0 is complete.

1. Create a custom role `JarvisOperator` with only `VM.Audit, VM.PowerMgmt, VM.Snapshot, Datastore.Audit, Sys.Audit`,
   and a second token `jarvis@pve!operator` limited to it. The first token stays with the monitor.
2. Add to `tools.py` at the `reversible` tier: `start_container`, `stop_container` (a clean shutdown, then a timeout),
   `reboot_container` and `snapshot_container`.
3. Make every action write to `audit` before and after it runs, and send an ntfy notification of what it did.
4. Raise `JARVIS_MAX_TIER=reversible`.
5. Make containers 100 and 200 (sensitive data) take an automatic snapshot before any stop.

**Done when:** "restart laravel-app" runs, is logged and sends a notification, and "delete laravel-app" is refused.

## Phase 3: destructive actions with approval

1. Add an `approvals` table (ID, tool, arguments, plan, state, expiry after 10 minutes).
2. A destructive tool does not run: it creates an approval request and sends an ntfy notification with Approve and
   Deny buttons (ntfy `actions` of type `http`).
3. Add a small FastAPI service that takes the tap with a one-time token, takes a snapshot, runs the action and sends
   the result.
4. Use `interrupt` in LangGraph to carry on the conversation after the approval, or keep the current loop with its
   state in SQLite.
5. A free shell stays forbidden; instead, specific tools such as "read the log of service X in container Y".

**Done when:** nothing is deleted without a tap, the tap expires, and every deletion is preceded by a snapshot.

## Phase 4: intelligence

1. **Server memory:** a table of containers, services and ports, kept up to date by the monitor, with the history of
   every failure and how it was fixed.
2. **Runbooks:** Markdown files in `/etc/jarvis/runbooks/` that you write. Lezrag proposes a change as a diff, and
   nothing is saved without your approval.
3. **Diagnosis:** on a failure, it reads the logs, compares them with past failures and sends a suggestion, without
   running anything.
4. **The cause of crashes:** the server rebooted after a crash three times on 3 December. Add a tool that reads
   `journalctl -b -1` and the temperature and memory readings.
5. **Voice:** Whisper on Groq, with a local faster-whisper as a fallback.
6. **Watching usage limits:** read the `x-ratelimit-*` headers and move to the next provider before a 429 error.

## Phase 5: the interface

1. A FastAPI API with a token, serving chat, approvals and status.
2. A phone app (or PWA) that talks to this API over Tailscale and receives notifications from ntfy.

## Known limits

- **The monitor runs on the server itself:** if the whole server stops, no alert reaches you. The fix, in phase 2: a
  heartbeat from Lezrag every 5 minutes to an outside service (such as healthchecks.io) that alerts you when it stops.
- **ntfy on the local network:** the phone reaches it from outside only through Tailscale, which is currently off on
  the Mac.
- **The container's address comes from DHCP:** reserve it in the router so the ntfy subscription link doesn't change.
