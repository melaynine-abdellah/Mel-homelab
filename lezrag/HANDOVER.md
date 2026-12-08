# Handover: mel homelab + Lezrag (formerly Jarvis)

Read this first in a new session. It is the state as of **2026-12-06**. For how Lezrag works day to day, see [README.md](README.md); for the original design, [PLAN.md](PLAN.md); for the full architecture and the reasons behind the decisions, [SYSTEM_DESIGN.md](SYSTEM_DESIGN.md); for how the server was first built, [the build log](../docs/build-log/README.md) (partly outdated: MinIO and Laravel are gone).

## 1. Rules agreed with the owner (always in force)

- Never type API tokens or passwords into an app, a field or the app's terminal. The owner enters them.
- Never print the API token or any secret; mask secrets in output.
- No destructive action on CT 202 (lezrag) without asking first.
- The Cloudflare tunnel token is entered by the owner over SSH, not by Claude.
- Router settings need the owner's own password.
- When testing on the phone, first check the owner isn't using it (command in section 6); stop if they are. If the phone is locked, don't try to unlock it.
- The owner writes in Arabic; answer in Arabic.

## 2. The machine

- Proxmox host `HOST_IP`, reached as `ssh mel` (key auth, BatchMode works).
- Lenovo QiTian M410, i5-6500 (4 cores). The fans are run by the board's embedded controller: Linux can't read or set them. The **cooling profile** replaces fan control (section 5).
- Public name `<name>.duckdns.org` (DuckDNS). Its HTTPS certificate is self-signed (Let's Encrypt was never issued).
- Tailscale subnet routing on the host (unchanged).
- Backups taken before the restructure: `/var/lib/vz/dump/*2026_12_05-18*` on the host.
- **Disks:**
  - `sda`: WD10EZEX, 1 TB, serial WD-WCC6Y1FP79T5. The system and the containers (LVM thin). **Never touch it.**
  - `sdb`: HGST HTS545050A7E680, 500 GB laptop disk, serial TMA55C3508LT2L. The backup disk since 2026-12-07.
- **About sdb:** it came from an old Windows machine. On 2026-12-07 it was wiped in GParted, zero-filled (the 8 pending sectors were rewritten and went to 0; SMART PASSED), then given one GPT partition with ext4, label `backup`.
  - **Mount:** `/mnt/backup`, from fstab by UUID with `nofail`, so a missing disk doesn't stop the boot.
- **Backups (since 2026-12-07):**
  - **Storage:** Proxmox storage `backup` (dir, `is_mountpoint yes`, so nothing is written to the root disk if sdb isn't mounted).
  - **Pruning:** keep 7 daily, 4 weekly and 3 monthly.
  - **Job:** `nightly-all` at 03:00 backs up every container (snapshot mode, zstd, the note is the guest's name).
  - **First run:** 2026-12-07, 8.7 GB for the four containers in about 10 minutes; the archives tested intact with `zstd -t`.
  - **Lezrag:** `JARVIS_BACKUP_MAX_AGE_H=26` raises `backup.<vmid>` when a container's newest backup is older than that.
  - **How Lezrag reads them:** with the host helper's read-only `backups` command (`proxmox.storage_content` → `_backup_volumes`, cached a minute). Proxmox lists a backup file only to whoever has VM.Backup, a write privilege its API token deliberately lacks.

## 3. The four servers (LXC containers)

Each has Proxmox tags and Notes with `en:` and `ar:` lines; the app reads these as the description.

| CT | Name | IP | Tag | Role |
| --- | --- | --- | --- | --- |
| 100 | commercial-apps | .49 | apps | Hosts the apps. Coolify on :8000. nginx on 80/443 in front (rate and connection limits, a maintenance page, restart=always); it passes TLS through, with proxy_protocol, to Traefik on 127.0.0.1:8081/8443/8090. cloudflared is installed and **waiting for the owner's token**. |
| 200 | back-dors | .50 | data | App data: MariaDB 3306, PostgreSQL 5432, Redis 6379, FileBrowser 8080. Credentials in `/root/credentials.txt` inside the CT. |
| 201 | study-lab | .52 | lab | For study: Docker, nginx :80, MariaDB, PostgreSQL and Redis (all on localhost only), PHP 8.2, Node 18, Python 3.11. |
| 202 | lezrag | .53 | agent | The Lezrag agent (formerly jarvis): API :8080, the monitor, home DNS. |

- **Removed:** CT 101 laravel-app, the Laravel app on CT 100, MinIO and SeaweedFS. The owner decided they're not needed.
- **Original Traefik compose:** `/data/coolify/proxy/docker-compose.yml.before-nginx` on CT 100.
- **Restructure scripts:** `deploy/restructure/` (common.sh with `rename_ct`/`describe_ct`, and one script per server). Also copied to `/root/restructure` on the host.
- **Live service list** (`/etc/jarvis/jarvis.env` in CT 202): `apps-front .49:80, apps-https .49:443, coolify .49:8000, mariadb .50:3306, postgres .50:5432, redis .50:6379, filebrowser .50:8080`.
- **Command guides (2026-12-06):** every server (the host and the four containers) has `/root/COMMANDS.md`, the commands the owner may need, each with its useful options. They're read with `cmds`, searched with `cmds <word>`, and `cmds -l` lists the sections. The source is in `homelab/commands/` (the homelab repo); edit it there and run `homelab/commands/deploy.sh`.
- **Idle CPU (measured 2026-12-06):**
  - **The whole host:** about 29% of one core (about 7% of the four).
  - **By container:** CT 100 about 12%, CT 202 (Lezrag) 2.5–3.5%, CT 200 and CT 201 under 0.5%.
  - **On the host itself:** pvestatd and pvedaemon about 3% each, pve-firewall 1%, ceph-mon and ceph-mgr 1% (with 0 OSDs).
  - **Where Lezrag's CPU goes:** mostly the monitor. A new process starts every minute and uses about 0.8 s of CPU. Most of its 3 s run is waiting on 4 SSH calls to the host (`tools_hw._hw`, then 3 × `tools_net.net`), and each call is a full SSH handshake.
  - **Fixed the same day:** helper calls now reuse one SSH connection (see Host helper). Measured afterwards:
    - CT 202: from about 3.5% to about 1.1% of a core.
    - A monitor run: from 0.83 s to 0.25 s of CPU.
    - SSH logins from Lezrag to the host: from about 12 a minute to none.
  - **Memory to watch:** the API process had grown to about 400 MB in 1 GB of RAM before it was restarted, then started again at about 120 MB. If it climbs back, look for a leak.

### Pending, waiting on the owner

1. **Cloudflare Tunnel:** the owner runs, over SSH:
   ```bash
   ssh -t mel "pct exec 100 -- cloudflared service install <TOKEN>"
   ```
2. **HTTPS for Lezrag on the tailnet** (2026-12-08, phase 1 of hardening the app ↔ server link; free):
   - **Done in the code:** `deploy/host_ts_serve.sh` (tailscale serve on the host: `https://<host>.<tailnet>.ts.net`
     → CT 202 :8080, `:8443` → ntfy :80; sets `JARVIS_API_PUBLIC_URL` and ntfy's `base-url`), `deploy/host_lan_lock.sh`
     (nftables on the host: drops TCP 80/8080 to CT 202 from the LAN, the other containers and the Tailscale subnet
     route; the host's own traffic still passes), and the app (`normalizeServer` turns a `.ts.net` name into https
     with no port, `ntfyBase` uses `:8443` over https, `network_security_config.xml` refuses plain HTTP to `*.ts.net`,
     Settings warns when the address is not encrypted). The rules were checked on the host with count-only copies.
   - **Live since 2026-12-08:** HTTPS certificates are on in the tailnet, `host_ts_serve.sh` and `host_lan_lock.sh` have
     run, and the old `lezrag-ts-forward` is gone. Checked: the phone app (address `https://<host>.<tailnet>.ts.net`,
     Tailscale on with "Use Tailscale DNS") loads, and its API and ntfy connections come from `tailscaled`. Plain HTTP
     to CT 202 :80/:8080 is refused from the Mac (subnet route and the host's tailnet name) and from CT 100. The host
     itself, HTTPS and DNS on :53 still work. Undo the lock with `systemctl disable --now lezrag-lan-lock` on the host.
   - **The phone needs Tailscale on** (always-on VPN recommended), or the app can't reach Lezrag at all.
   - **Not touched:** `/api/app/ntfy` still answers `scheme://host` from `JARVIS_API_PUBLIC_URL` (no port); the app
     doesn't use it.
   - **Security fixes, same day (deployed, checked on the phone):**
     - **Approvals:** the ntfy buttons no longer carry `?t=<token>`, and `/approvals/{id}/approve|deny` are gone (404).
       Before, anyone who could read ntfy could approve without the fingerprint. Decisions go only through
       `/api/app/approvals/…` (fingerprint) and `/api/web/approvals/…` (PIN).
     - **ntfy:** `auth-default-access: deny-all`. Jarvis publishes and listens with `NTFY_TOKEN` (user `jarvis`), and the
       app reads with `NTFY_READ_TOKEN` (user `phone`, read-only, created by install.sh). The app gets it from
       `/api/app/ntfy` behind the API token and fetches a fresh one after a 401/403.
     - **web_fetch** (`tools_web.check_fetch`) opens only documentation sites (`DOCS`, plus `JARVIS_FETCH_ALLOW`), hosts
       from recent web_search results, and hosts the owner wrote (`trust_text`, from `Agent.run` for the sources in
       `OWNER_SOURCES`). It refuses internal addresses unless the owner wrote them, and checks every redirect. This
       closes the "page tells the model to send a secret to evil.example" path. Remaining gap: "Ask Lezrag" from the
       in-app browser sends page details as the owner's message, so a link inside them counts as written by the owner.
     - **File tools:** a much wider `_SECRET` list (env files, `/proc/*/environ`, shell histories, Tailscale state,
       docker `config.v2.json`, cloud logins, `*.pem`, names with secret/credential/password). `_real` resolves links
       on the target before reading, globbing or grepping.
     - **Tests:** `tests/test_new_tools.py` › `Exfiltration`.
   - **Next phases:** per-device short-lived tokens stored with the Android Keystore; then a Keystore key that needs
     the fingerprint, so the server itself checks it before destructive actions.
3. **Coolify API token for Lezrag:** `COOLIFY_TOKEN` in `/etc/jarvis/secrets.env` (CT 202) is empty, so every Coolify and
   site tool fails with "COOLIFY_TOKEN is not set". The owner creates one in Coolify (Keys & Tokens → API tokens, with
   write and deploy permission), writes it there over SSH, then runs `pct exec 202 -- systemctl restart jarvis-api`.

## 4. Lezrag (the agent, CT 202)

- **Code:** `homelab/lezrag/jarvis/` (Python package), in the homelab git repository. This is the only copy: the old `jarvis/` folder beside `homelab/` was renamed `jarvis-old/` on 2026-12-07 and keeps only the model file and screenshots. Main parts:
  - `agent.py`, `monitor.py`, `api.py`, `app_api.py` (the phone app's routes under `/api/app/...`)
  - Tools: `tools_proxmox.py`, `tools_coolify.py`, `tools_host.py`, `tools_net.py`, `tools_hw.py`, `tools_phone.py`, `tools_memory.py`
- **Permission tiers:** read, then REVERSIBLE (acts and notifies), then destructive (asks for approval first). It never acts on CT 202 itself.
- **Host helper:** `deploy/host_helper.sh`, a forced-command SSH key. Cases include `hw read|profile [name]` and the network cases. Every call is logged on the host under the `jarvis-host-helper` tag.
  - **One reused connection:** `tools_host.helper()` multiplexes its calls over one SSH connection.
    - The settings are `ControlMaster=auto`, socket `/var/lib/jarvis/.ssh/cm-helper-%C`, `ControlPersist=15m`, and ServerAlive 30 s × 3.
    - The API keeps the master open with its `ssh-master` thread (`keep_helper_master`, which checks every 5 minutes). The monitor, a new process every minute, reuses it.
    - If the master is gone, a call opens its own, so nothing breaks.
    - Only the helper key multiplexes. The exec key (`run_shell`) must never share that socket, because the connection would run the other key's forced command.
    - The host allows at most 10 sessions on one connection (`MaxSessions 10`).
- **Commands typed in the chat (`direct.py`, 2026-12-06):** a message that is a ready shell command runs without the LLM, in the app and the web page (`Agent(direct=True)`, only the API's sessions; the CLI, ntfy listener and diagnosis still go to the LLM).
  - **Recognized when** it starts with `$ ` or `@server `, or its first word is a known program (`KNOWN`) and it has no Arabic, no trailing `?` and no English stopwords outside quotes. Anything else goes to the LLM as before.
  - **Where it runs:** `@server` (name or vmid) › the program's home (`DEFAULT_PLACE`: pct/qm/sensors → host, docker → 100, mariadb/redis-cli → 200, php/npm → 201, jarvis/sqlite3 → 202) › a service or path word (`HINTS`, e.g. `nginx`, `jarvis-api`) › the host.
  - **Read-only** (judged per program in `RULES`; pipes only into grep/sort/head/tail/wc…) runs at once through `run_shell`, 60 s at most, audited as `chat-cmd`. The reply is `$ command   [where]` + the redacted output tail (6000 characters).
  - **Anything that changes something** (or that the rules can't judge: unknown program, `;`, `>`, `$(…)`) becomes a `run_command` approval with source `chat-cmd`: the usual card. After the decision, `/api/chat/approval` answers with the output itself, again without the LLM (`direct.decision_text`). Its phone notices come without sound (`approvals.TYPED`), since the owner is looking at the card.
  - **Refused, with a reason:** interactive programs (htop, nano, `docker exec -it`), ones that never end (`tail -f`, `journalctl -f`, `ping` over 20), and anything naming secrets (secrets.env, `.ssh/`, keys, passwords on the command line).
  - **The app and web page** show a reply that starts with `$ ` as a terminal: monospace, sideways scroll, left to right, no 👍/👎 (`CommandBubble` in `ChatScreen.kt`, `cmdHtml` in `app.js`).
  - **Tests:** `tests/test_direct.py` (run from `lezrag/`: `python3 -m unittest discover -s tests -v`; no packages needed). It checks everyday commands stay READ, and that commands that change something are never READ. Add cases with every new rule. `deploy.sh` and the deploy command below run it first.
  - **Fixed 2026-12-07:** the lexer took `#` inside a word as a comment, so `ls a#; reboot` was judged READ while bash ran the reboot without approval (`lex.commenters = ""` now). Also closed: `su -c "a; b"`, sqlite3 `.shell`/`writefile()`, `git -c`/`grep -O`/`--output`, SQL that writes from a SELECT or `EXPLAIN ANALYZE`, mariadb `--init-command`, psql `-o`/`-f`, curl `--request=`/`-D`/`-c`, `npm audit fix`, `dpkg -i … -l`, `tree -o`, `hostname --file`, `uniq IN OUT`, `docker exec --detach-keys`, redis `MEMORY PURGE`; `dmesg -w` is refused.
- **Deploy:** run from `homelab/lezrag/`:
  ```bash
  python3 -m unittest discover -s tests -q || exit 1
  find jarvis -name __pycache__ -prune -exec rm -r {} +
  COPYFILE_DISABLE=1 tar --exclude '__pycache__' --exclude 'jarvis-screens' --exclude 'jarvis-screens.zip' --exclude 'android' --exclude '*.gguf' -czf - . | ssh -o BatchMode=yes mel "pct exec 202 -- sh -c 'rm -rf /opt/jarvis/src && mkdir -p /opt/jarvis/src && tar -xzf - -C /opt/jarvis/src 2>/dev/null && /opt/jarvis/venv/bin/pip install -q --no-deps --force-reinstall /opt/jarvis/src && systemctl restart jarvis-api'"
  ```
- **API token** (put it in a variable; never print it):
  ```bash
  T=$(ssh mel "pct exec 202 -- sh -c 'grep ^JARVIS_API_TOKEN= /etc/jarvis/secrets.env | cut -d= -f2-'")
  curl -s -H "Authorization: Bearer $T" http://CT202_IP:8080/api/app/overview
  ```
- **Lessons learned:**
  - The monitor runs network checks before opening its own DB transaction, and `labels()` makes its host call with no DB connection open. Doing otherwise caused "database is locked".
  - Don't use `pgrep -f` or `pkill -f` in a loop over SSH: they match their own command line.
  - Host CPU (2026-12-06): Proxmox's `cpu` in `/nodes/<n>/status` covers only the time since that API worker last answered (it can be 2.5 s). Coolify's per-minute scheduler on CT 100 (1–2 s at 100%) then reads as 40–100%, and too-short windows read as 0. `px().node_status()` now replaces `cpu` with the last minute's average from `rrddata` (the raw value stays as `cpu_instant`). This covers the app, the web page and `server_status`.

### Training data for a local model (phase 1, since 2026-12-05)

The plan is to fine-tune a small model (Qwen3.5-2B) on Lezrag's own work, then run it on the server. Phase 1 collects the data.

- **`trajectories.py`:** every agent run is saved whole in the `trajectories` table: the messages the model saw, its tool calls and their results, the answer, which model answered each step, and how the run ended (`done`, `max_steps`, `error`, `abandoned`). Tool definitions are stored once per distinct set in `tool_specs`. Content is redacted when saved and again on export.
- **Labels:** the owner's 👍/👎 under each new answer in the app (`POST /api/app/feedback`, or `jarvis rate last 1`) wins. Without a rating, a run that failed, was nudged, or had an approval denied or failed is `bad`; one whose approvals all ran is `good`; the rest is `unrated`.
- **Test split:** every 10th run (a stable hash of its id) is marked `split: test` on export and must stay out of training.
- **Commands:** `jarvis dataset stats`, and `jarvis dataset export [--labels good,unrated] [--days N] [-o file]` (JSON lines, mode 600, default under `/var/lib/jarvis/`).
- Chat answers now carry `run` (in `/api/chat` and the `done` line of `/api/chat/stream`). Answers reloaded from history have no run id, so they can't be rated.
- **Training (`jarvis/finetune/`):** `lezrag_qwen35_finetune.ipynb` trains Qwen3.5-2B with LoRA on Colab from public tool-use data (ToolACE, Hermes function calling, ToolMind's synthetic split, LiteCoder terminal sessions; xLAM optional) plus Lezrag's export if it's on Drive, and saves a Q4_K_M GGUF to `MyDrive/lezrag-ft/`. The converters live in `convert.py` and `build.py`; after changing them, run `python3 make_notebook.py` to rebuild the notebook. The model learns only its own answers in the last turn; the empty think block is context, so thinking stays off. Lezrag's examples are about 7,500 tokens (61 tool definitions), so on a T4 (`MAX_LEN` 4096) they're left out.
- **Where the trials run (owner's decision):** collecting stays on CT 202, since that's where Lezrag answers. Running and testing the model (llama.cpp, the baseline before training, then the fine-tuned model) happens on **study-lab (CT 201)**, not on CT 202.
- **Status (2026-12-06): the owner has dropped the local-model idea for now.**
  - **What was stopped:** `llama-lezrag` on study-lab is stopped, and nothing listens on port 8090.
  - **What's left on disk:**
    - `/opt/llm` on study-lab (1.4 GB).
    - `Qwen3.5-2B.Q4_K_M.gguf` in `jarvis-old/` on the Mac.
    - `lezrag-ft/` in the owner's Google Drive.
  - **Still running:** the training-data collection on CT 202 (`trajectories.py`, the 👍/👎 buttons). It keeps recording runs.
  - **Phone mode (studied, not built):** the phone is a Redmi 13x (MT6769, 2× A75 + 6× A55, 7.5 GB RAM). It has the memory, but by estimate it is 3–5× slower than study-lab, too slow for Lezrag's 6,500-token prompt.
  - **If the idea comes back:**
    - The design would keep the agent loop on the server and make the phone only the model, so approvals and tiers stay server-side.
    - The app would switch between three models: cloud, server and phone.
- **First trained model (2026-12-06), on study-lab:**
  - **What it is:** a free Colab T4 run on public data only, 1,075 steps; the loss fell from about 0.50 to 0.33–0.42.
  - **Files:** the model is at `/opt/llm/models/lezrag-qwen35-2b.Q4_K_M.gguf` (1,262 MB, sha256 `35eec56c…`). llama.cpp b13023 (the official CPU build) is in `/opt/llm/llama-b13023`, with `/opt/llm/bin` linking to it. The test script is `/opt/llm/test/llm_test.py`.
  - **How it runs:** as a transient unit (it does not come back after a reboot): `systemd-run --unit=llama-lezrag -p Nice=10 /opt/llm/bin/llama-server -m … --jinja --reasoning off -c 8192 -np 1 -t 3 --host 127.0.0.1 --port 8090`. Stop it with `systemctl stop llama-lezrag`. It uses about 0.9 GB of RAM, and no CPU while idle.
  - **Why 3 threads:** with `-t 4` a request took all four of the host's cores (the app showed CPU at 93%). With `-t 3`, a core stays free during a request. Speed by thread count (`llama-bench`, 512-token prompt and 32-token answer):

    | Threads | Prompt (tok/s) | Answer (tok/s) |
    |---|---|---|
    | 2 | 55 | 11.2 |
    | 3 | 76 | 12.5 |
    | 4 | 92 | 11.1 |

    At 4 threads the answer is no faster, because the model competes with the rest of the server. `Nice=10` only ranks it below study-lab's own services, not below the other containers. For that, CT 201's `cpuunits` would have to be lowered on the host.
  - **Results:** the tool-call format is always right. It chose the right tool in 5 of 6 questions, and gave a correct final answer from the tool result. Its weaknesses:
    - Asked to restart CT 200, it read the logs instead.
    - On "full diagnosis" it fired 16 tools at once and ran out of tokens.
    - Lezrag's own data should fix both; it was left out of this run.
  - **Speed on the i5-6500** (measured with `-t 4`; at `-t 3` reading is about 18% slower):
    - Reading the prompt: about 80 tokens/s. Writing the answer: about 9–13 tokens/s.
    - The first request with Lezrag's 61 tools (6,511 tokens) takes 81 s. After that the system prompt and tools come from the cache and a tool call takes about 2 s.
    - Each tool result adds its own reading time, for example 757 tokens took 11 s.
  - **Not yet measured:** the base Qwen3.5-2B, before training, for comparison.

### Network tracking

- **On the host:** `lezrag-netd.service` and `deploy/host_net.py`, installed by `host_net_install.sh`.
- **Home DNS:** on CT 202 (`ct_dns_install.sh`).
- **Lezrag tools:** devices, rates, DNS and captures in `tools_net.py`. Alerts, and blocking a device only after the owner approves.
- **API:** `/api/app/network*`.
- **Internet line quality** (added 2026-12-05):
  - The `Wan` thread in `lezrag-netd` sends 20 pings each minute to the router, the provider's first gateway (found hourly by traceroute), 1.1.1.1 and 8.8.8.8, and stores them in the `wan` table (kept 14 days).
  - `lezrag-net wan [minutes]` returns loss and latency per step. The helper allows `net wan`.
  - Lezrag: the tool `internet_quality`, and in `tools_net.checks()` the function `_wan_notice()`. It is a **notice only, not an alert** (at the owner's request, so it isn't counted as an outage of the server or its services): one notification and a `network` event when the line turns bad (≥5% over 10 minutes, back to normal under 2%), goes down (2 minutes with no answer) or recovers. The state is kept in kv `net.wan.state`.
  - API: `GET /api/app/network/wan?minutes=N`. App: an "Internet line" card at the top of the Network screen.
  - Diagnosis at the time it was added: 0% loss to the router, about 10–15% from the provider's first gateway onward. The fault is the provider's line, not the server (the server uses under 2 MB a minute).

### Power and heat (`tools_hw.py`, `deploy/host_hw.py` → `/usr/local/sbin/lezrag-hw` on the host)

- **`lezrag-hw read`** returns JSON. It samples for 1 s:
  - power from RAPL: `package_w`
  - an estimate per container: its CPU time ÷ the machine's whole capacity (`cpu_count × dt`), so idle power stays with the host
  - temperatures from coretemp, acpitz and SMART on the disks
  - the current `profile` and the power limit `limit_w`
- **Profiles:** `lezrag-hw profile quiet|balanced|performance`. They set the power limits (25/30, 45/65, 65/81.25 W), turbo and the CPU frequency policy. The choice is saved in `/var/lib/lezrag-hw/profile` and re-applied at boot by `lezrag-hw.service` (a oneshot, so it shows "inactive" after it runs; that's normal). **Current profile: performance.**
- **Monitor:** stores one sample a minute in the `hw` table (kept 7 days). Alerts:
  - `hw.cpu.hot` at 85°C or more; urgent at 95°C or more
  - `hw.disk.hot` at 50°C or more
- **Lezrag tools:** `hardware_status`, `power_history`, `set_cooling_profile` (REVERSIBLE).
- **API:** `GET /api/app/hardware?minutes=N` and `POST /api/app/hardware/profile`.

### Storage, forecasts and the time machine (2026-12-07)

- **Storage (`tools_storage.py`):** `overview()` returns:
  - every physical disk with SMART (cached 5 min), its role (system / backup / spare) and a state ok / warn / bad;
  - Proxmox's storages and the thin pool (data, metadata, and how much is promised to containers);
  - each container's disk and the backups per container.
  - **History:** `sample()` keeps an hourly `stor_hist` (thin data/meta %, SMART counters per disk serial; 365 days). The monitor calls it.
  - **Tool:** `storage_overview`. **API:** `GET /api/app/storage`.
- **Forecasts (`forecast.py`):** a Theil-Sen slope (one-off jumps don't inflate it) and days to the limit.
  - **What it covers:** storages, the system disk, thin metadata, each container's disk, memory leaks (rising 3 days with r² ≥ 0.6), SMART counters rising this week, daily heat peaks, and the internet line's bad hours (`lezrag-net wan-hours`).
  - **Levels:** crit ≤ 7 days, warn ≤ 30, info, ok.
  - **Cache and alerts:** computed hourly and cached in kv `forecast.cache`, together with the language its text was written in. A crit becomes a `forecast.<key>` alert, and the morning summary lists what is due.
  - **Tool:** `forecasts`. **API:** `GET /api/app/forecast[?refresh=1]`.
- **Time machine (`timeline.py`):** frames from Proxmox's graphs (host and each container), the `hw` table, the internet pings and the event log. Alerts already firing at the start come as `initial`.
  - **Steps:** one frame a minute for 1, 6 or 24 h; every 30 min for 7 days.
  - **API:** `GET /api/app/timeline?hours=1|6|24|168`, gzipped (a day is ~320 KB raw, ~32 KB sent).
  - **Tool:** `server_at(minutes_ago | time=HH:MM)` answers "what was happening at 17:00 yesterday".
- **Web page:** `web/insights.js` holds the Storage and Forecasts pages (dock) and the time machine (a button on the home drawing; the bar replays the scene, the figures and the alerts at that moment).
- **App (`ui/Insights.kt`):**
  - `StorageScreen` and `ForecastScreen` (`Screen.Storage` / `Screen.Forecast`), plus the `Tab.STORAGE` / `Tab.FORECAST` tabs (off by default).
  - **Ways in:** two cards on the Overview page (`InsightLinks`), and the Disk figure on home opens Storage.
  - **The time machine:** `TimeMachine` replaces the home's node, containers and power with the frame's (`pastNode`, `pastCts`, `pastHw`), and `TimeMachineBar` sits on the drawing.

### Sites from a repository link (`tools_sites.py`, 2026-12-08)

- **What it does:** the owner sends a GitHub link; Lezrag creates the app in Coolify (project "Lezrag sites",
  description `lezrag-site`) and builds it, adds `<name>.mel.lan` to the home DNS (`/var/lib/lezrag-dns/sites.hosts`,
  pointing at CT 100), and opens a public test link.
- **Test links:** one Cloudflare quick tunnel per site in CT 100 (`lezrag-tunnel@<name>`, settings in
  `/etc/lezrag-tunnels/<name>.env`), sending visitors to nginx :80 with the site's name as Host, so Traefik routes them,
  the same way `portfolio-tunnel` works. The host helper's `tunnel list|open|close` runs them. A link stays open until
  the owner closes it; its address changes when CT 100 restarts.
- **Who decides (owner's choice):** the owner's repositories (`JARVIS_GITHUB_OWNER`, default `melaynine-abdellah`)
  deploy at once (`site_deploy`, reversible). Anyone else's waits for approval with a snapshot of CT 100
  (`site_deploy_external`). `site_remove` also needs approval. Public repositories only.
- **Tools:** `site_list`, `site_deploy`, `site_deploy_external`, `site_link`, `site_open_link`, `site_close_link`,
  `site_redeploy`, `site_logs`, `site_remove`.
- **Build pack:** a Dockerfile → `dockerfile`; only `index.html` and no project file → `static` (port 80); anything else
  → `nixpacks` (port 3000 unless given).

### opencode's tools on the whole server (`tools_files.py`, `tools_web.py`, 2026-12-08)

- Taken from opencode (anomalyco/opencode, `packages/core/src/tool/plugin`): read, glob, grep, write, edit, multiedit,
  patch (its `*** Begin Patch` format), webfetch, websearch and todowrite. Its shell is Lezrag's existing `run_command`.
- **Where:** every file tool takes `target` = `host` or a container id, and runs through the root exec key
  (`run_shell`).
- **Who decides (owner's choice: always ask):** `fs_write`, `fs_edit`, `fs_multiedit`, `fs_patch` and `run_command`
  wait for approval. `fs_read`, `fs_glob`, `fs_grep`, `web_fetch`, `web_search`, `todo_write`/`todo_read` run at once.
- **Safety:** arguments are shell-quoted; secret places are refused (`_SECRET` in `tools_files.py`: private keys,
  shadow, `/etc/pve/priv`, `secrets.env`, `credentials.txt`, cloudflared credentials); the old copy of every changed
  file goes to `/var/backups/lezrag-edits/` on the target. Big files go in 15,000-character pieces (the exec script
  takes 20,000 at most).
- **Not taken:** opencode's own sessions, subagents, skills, artifacts, images, video and MCP-resource tools.
- **Tests:** `tests/test_new_tools.py`.

## 5. The Android app (`homelab/lezrag/android`, package `com.mel.jarvis`)

- **Build and install:**
  ```bash
  export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
  cd homelab/lezrag/android && ./gradlew -q assembleDebug
  adb -s <device-id> install -r app/build/outputs/apk/debug/app-debug.apk
  adb -s <device-id> shell monkey -p com.mel.jarvis -c android.intent.category.LAUNCHER 1
  ```
- **Before touching the phone**, check it's idle. Continue only if the count is 0:
  ```bash
  timeout 6 adb shell getevent -l | grep -c "BTN_TOUCH.*DOWN"
  ```
- **Screenshot:** `adb exec-out screencap -p > s.png && sips -Z 1000 s.png` (touch coordinates are about the image coordinates × 2.46).
- **`Core.kt`:** the `Api` class (overview, net, hardware, setCooling…), `Ct` (with `desc`, `tags`, `describe()`), and the app's state and navigation (`Screen.*`, `Tab.*`).
- **Screens in `ui/`:**
  - `HomeScreen.kt`: the home layout. `HOME_VERSION=2`: TITLE+STATUS in one row, a big CLUSTER, STATS, a compact MENU; it fits the screen by itself. It also holds `rememberNetView` and `rememberHwView`, which poll every 30 s.
  - `IsoScene.kt`: the home illustration (details below).
  - `OverviewScreen`, `ContainersScreen` (the containers list, with descriptions), `NetworkScreen`, `HardwareScreen` (charts and cooling profiles; `heatColor()`), `BrowserScreen`, `TerminalScreen`, `ChatScreen`, `AlertsScreen`, `ApprovalScreen`, `SettingsScreen`, `CustomizeScreen`.
  - `BrowserScreen` is the in-app browser for checking the services. It has a start page of the services, an inspect panel (status, load time, TLS, failed resources, console errors) and "Ask Lezrag". Self-signed certificates are accepted only for private hosts. Overlays are laid out beside the WebView, because the WebView draws over anything stacked on top of it.

### The home illustration (`IsoScene.kt`)

- **Projection:** `P(cx, cy, u).o(x, y, z)` turns floor units into screen points, and `P.floorAt(screen, z)` reverses it. `projection(w, h, floor, zoom, pan)` fits the floor (default side W=20, centred on (10, 10)) with `u = minOf(w/29k, h/29.5k)` where k = floor/20, then applies zoom about the box's centre and the pan.
- **Layout (added 2026-12-06):** every item has a `Spot(x, y, s)` under a key: `host`, `router`, `power`, `ct:<vmid>`. `autoSpots()` gives the automatic places, and `SceneLayout` (floor side + moved spots, saved as JSON in `Prefs.sceneLayout`) overrides them. The host and router are drawn at (0, 0) at their design size (HS, RS) and placed with `local(p, spot, design)`, which scales them.
- **Zoom and editing:** pinch to zoom and move (one finger moves once zoomed in). The corner buttons are +, −, fit, and edit. In edit mode, `hitTest` picks the frontmost footprint under the finger, dragging moves it (snapped to 0.1 on release), and the panel sets the picked item's size, the floor size (12–40), "Auto place" for one item and "Reset all". Overlaps are outlined in red. Cards and tap areas are disabled while editing.
- **Presets (added 2026-12-06):** `PRESETS` = large (≤4, `largePlaces`), classic (≤7, `autoSpots` + `CARD`), ring (≤16, `ringPlaces`, `CardMode.FRAME`). `SceneLayout` stores `preset` ("auto" = first preset whose cap fits the count), `floor` only if the owner changed it, and moved spots as overrides. Cards: `CardPlan` per card, then `nearRects` (next to the building, pushed apart) or `frameSlots` + `dock` (docked around the edges; top and bottom first, sides when needed; the top-right corner stays free for the buttons). "Preview full" adds placeholder servers (negative vmids). Not yet checked on screen: the Ring preset and Preview, because the phone was in use and Lezrag sits behind MIUI's app lock.
- **Main server (host):** default place HX=HY=7.4, HS=5.2.
- **Router at the back:** default place RX=8.4, RY=0.9, RS=3.2, with an uplink line and a "Network" card that opens the Network screen.
- **Containers:** `slotsFor(n)` gives 7 fixed places, then a ring of smaller platforms. The building type comes from `kindOf` (tags first): WEB/APP/STORAGE/BUILD/LEZRAG/LAB.
- **Power and cooling unit:**
  - **Place:** a cabinet standing on the floor at `powerSlot(n)`: (8.4, 15.6, 3.4) up to 5 servers, (12.2, 15.7, 2.0) at 6–7 (the gap between the lower-left and front platforms), and a place reserved in the ring beyond that.
  - **Right face:** a screen with watts and °C painted isometric (`isoText`, a skew matrix on the native canvas). The °C turns amber at 70°C and red at 85°C.
  - **Left face:** one large fan. Time per turn comes from `fanTurnMs`: quiet 3.6 s, balanced 1.5 s, performance 0.65 s; ×0.75 above 70°C and ×0.5 above 85°C.
  - **Cable and tap:** a glowing cable with moving current runs to the main server. Tapping the cabinet opens Hardware.
  - **Data:** `HwView(watts, cpuC, diskC, profile)`.
  - **Design history:** a basement under the whole floor with a row of fans was tried first. The owner rejected it ("too many fans, I don't like where it is") and chose **a separate unit on the floor + one large fan**.
- **Draw order:** back to front, sorted by `Spot.depth` (`x + y + size`), for every key including the router.
- **Floating cards:** `Label`/`SceneCard`. Tap areas are transparent `Box`es laid out over the drawing.
- **Opening scan (2026-12-06):** `scan = introProgress(INTRO_SCAN, INTRO_SCAN_MS)` (200 ms after the splash, 2.2 s). A glowing diamond front grows from the host to the floor's edges (cubic ease-out). The ground (floor, pipes, cables) is clipped to the diamond. Each building rises and fades in as the front reaches it (`revealOf`, Chebyshev distance from the host ÷ 2.4), with a flash on its footprint. Its card follows (`cardReveal`).
- **Camera focus (2026-12-06):** `IsoScene(focus, focusK, focusAt)`. With a focused key the camera zooms to `z = 0.5w / (1.732·s·u)` (clamped 1.3–4.5), interpolated in log space, while the building glides to `focusAt`. The other buildings dim to 25 %, a glowing footprint marks the focused one, and the cards and corner buttons fade (`unfocus`).

### Motion in the app (2026-12-06)

- **`ui/Loading.kt`:**
  - **Skeletons:** `Modifier.shimmer()` and `Bone` are grey shapes with a light sweep. Ready-made ones: `SkeletonLines`, `SkeletonCard`, `SkeletonRow`/`SkeletonList`, `SkeletonEvents`, `SkeletonTiles`, `SkeletonCode`, `SkeletonText`. They replace every "Loading…" (home sections through `HomeSkeleton`, the containers, logs, alerts, approvals, chats, customize, network, hardware).
  - **`SnapLogo`:** the logo snaps its fingers. It parses the HAND/THUMB paths and runs a 1250 ms cycle: wind-up 0–0.28 (−11° about WRIST(186,178), scale 0.94), snap 0.28–0.36, settle with outBack. The thumb slips, a flash ring grows at SNAP_POINT(201,128), and the three sparks pull in, burst out and settle.
    - `loop = true` repeats it with a `pause` between snaps. Otherwise it snaps once on each `snapKey` change.
    - Used on the home header (it snaps on tap and on each open), the orbs, the chat's "Thinking", the call screen's orb (looping while ringing or thinking), and `LezragLoader`.
- **`ui/Intro.kt`:**
  - **`Splash`:** at least 3 s (`MIN_MS`), until the first overview or an error, at most 6.5 s. Then `Intro.start()` and a 750 ms fade with a scale-up.
  - **`Intro.startedAt`:** 0 while the splash shows. `introProgress(delay, dur)` stays 0 while waiting and is 1 for anything composed long after.
  - **`Modifier.popIn(order)`:** a control's turn comes at `INTRO_BUTTONS (350) + order × POP_STEP (110)` ms, over 560 ms: it rises 26 dp, grows from 0.6 and overshoots. The orders are header 0–3, title 4, status 5, scene buttons 6–9, KPIs 10–13, menu 14–18.
  - **The splash plays on every open:** `MainActivity.onStop` calls `Intro.stopped()` and `onStart` calls `Intro.resumed()`. It replays after more than 800 ms away, unless `Intro.keep` was set before the app opened its own screen (a call, the battery-exemption setting).
- **In-place server pages (`HomeScreen.kt`):**
  - **Opening one:** tapping a building or its card sets `state.homeFocus` (`"host"`, `"power"`, `"router"`, `"ct:<vmid>"`). The camera (`cam` 0→1, 850 ms) flies to the building and the home fades (`fade = 1 − cam·1.6`). After 520 ms the page (`panel`, 450 ms) and the bottom nav tabs come in.
  - **What opens:** `OverviewBody`, `HardwareBody`, `NetworkBody` or `ContainerBody` with `hero = false` and `topGap`. The full screens wrap the same bodies with `hero = true`.
  - **Back** (`BackHandler`, or the Home tab) reverses it: the page goes (280 ms), the camera flies back (750 ms), then `homeFocus = null`.

## 5b. The web page (`jarvis/jarvis/web`, served by `api.py` at `/` and `/static/<name>`)

Rebuilt on 2026-12-06 to match the app. It has no build step: plain files, loaded in this order by `index.html`.

- **`fx.js`:**
  - **`logoSvg({loop, pause, stroke, cls})`:** the snapping logo, the same cycle as `SnapLogo` (`logoFrame` sets the SVG transforms; one `requestAnimationFrame` loop drives every logo on the page).
    - `snapLogo(svg)` snaps a resting one, and `.snap-on-click` snaps on click.
  - **`SK.*`:** skeletons (`lines`, `list`, `stats`, `chart`, `code`, `thread`, `cards`) with the `.bone` shimmer. `loaderHtml()` is the full loader.
  - **`Intro` and `splash(ready, texts)`:** the same timing as `Intro.kt`. `body.intro-wait` hides every `[data-pop]` while the splash shows.
    - **`pops(root)`:** gives each `[data-pop="n"]` its CSS `popIn` animation, delayed to its turn. It is called after each render, and a control drawn after its turn shows at once.
- **`scene.js` (`ISO.Scene`):** a Canvas 2D port of `IsoScene.kt`: the same projection, presets (large ≤4, classic ≤7, ring beyond), buildings (`kindOf`, `topOf`), pipes, router, power unit, scan reveal and `nearRects` cards (HTML `.scard` elements with label/value rows).
  - **Web-only differences:**
    - **Floor size:** `u = min(w/30, h/21)`, a bigger floor whose corners may leave the box.
    - **Top inset:** `top` keeps room over the drawing for the KPI tiles.
    - **Background grid:** a faint grid runs past the floor.
    - **Fixed sizes:** pixel sizes are the phone's × `D = 0.42`.
    - **No layout editor:** places are always automatic.
    - **Controls:** zoom with the buttons (bottom right) or ctrl+wheel / trackpad pinch, drag to pan once zoomed in.
  - **Camera:** `focus(key)` / `unfocus()`. The camera state is `{z, pan}`. A flight keeps the target building's point fixed and moves its screen position linearly while z changes in log space, with Android's fast-out-slow-in easing, 850 ms in and 750 ms out. Switching from one building to another glides directly. `fk` drives dimming and fades.
- **`app.js`:**
  - **Home (`viewHome`, `renderDash`):** laid out after the owner's reference picture (an energy-platform dashboard).
    - The drawing fills the page, with the title and four KPI tiles over it (CPU, memory, disk, power from `/api/app/hardware`).
    - Under it: four summary strips (services, alerts, approvals, storage), then three panels: server information, CPU load with its average, and power and heat over the last hour (`lineChart`, SVG with HTML axis labels).
    - `sceneCts()` builds the servers as the app's `containers()` does (lxc only, own order, `problem`). `loadExtras()` polls network and hardware every 30 s.
  - **In place (`homeFocus`, `showPanel`, `homeUnfocus`, `focusBody`):** a click on a building or its card pushes `#home/<key>`.
    - **The page:** the home fades (`.focused`), the camera flies, and after 520 ms `#focusPanel` slides in over the drawing's lower part, whose bottom melts away (a CSS mask animated with `@property --fa/--fb`).
    - **Tabs:** ← Home, Overview, Power & heat, Network, then each container.
    - **Bodies:** host, `/api/app/hardware?minutes=60`, `/api/app/network?minutes=10`, or `containerBody(vmid, el, {inPlace})`, which is also the `#container/<id>` page.
    - **Back:** the ← Home tab, Esc or the browser's back reverse it.
  - **Navigation:** no sidebar. A floating dock at the bottom centre (`nav.dock`) holds a round button per page with a hover label, the alert badge and live dot, then the connection dot, language and sign-out. `route()` toggles `.dock a.on`.
  - **The splash (`openSplash`)** plays when the page opens and when it comes back after more than 2 minutes hidden.
- **Theme:** grey like the app (`--bg #1b1c20`), accent `--teal #3fe0c5`.
- **Checking it locally** (no token needed): a mock server answers the API from saved samples.
  - **The samples:** fetch them once with the token (section 4) into a folder: `overview`, `cpu`, `network`, `hardware`, `hardware60`, `events`, `chats`, `ct<vmid>`.
  - **Serving:** serve a copy of `web/` from outside `~/Documents`. A Python process reading `~/Documents` triggers a macOS privacy pop-up and hangs until it's answered.
  - **Signing in:** set `localStorage["jv.token"]` to any string in the browser.
  - **History:** the 2026-12-06 session used `mockserver.py` in its scratchpad and `.claude/launch.json` (`web-mock`, port 8765). The scratchpad is temporary, so recreate the script if it's gone.
- **Deploy:** the same command as Lezrag (section 4); it ships `jarvis/web` with the package. `/static/*` is served with `no-cache`.

## 6. Open points and ideas

- **Web page, not yet checked:**
  - Narrow screens and phones: the dock, the dashboard's media queries, and the chat and terminal heights now minus the dock.
  - The live page after deploy: only the served files were compared with the tested ones, since signing in needs the owner's token.
- **Web page, choices to confirm with the owner:**
  - The customizable card grid (drag, size, hide) is no longer on the home. Its code (`renderHome`, `layout()`, `CARDS`) is still in `app.js`, and `CARDS`/`cardBody` feed the in-place Overview.
  - The web drawing has no layout editor.
- **Web page, a small glitch:** during the opening scan the faint grid outside the floor is clipped with the floor, so it appears all at once when the scan ends.

- **Pending, waiting on the owner:** the Cloudflare token and the Let's Encrypt certificate (section 3).
- **Not verified on screen:** the latest version of the power unit (the floor cabinet). The phone was in use when it was installed.
- **Possible overlap:** the lezrag card may partly cover nearby elements in the illustration. Check it with a screenshot.
- **Repo copy of `deploy/jarvis.env`:** synced with the live file on 2026-12-07 (it is git-ignored, so it stays on the Mac).
