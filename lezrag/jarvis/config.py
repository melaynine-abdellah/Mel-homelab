"""Settings, read from /etc/jarvis/jarvis.env and /etc/jarvis/secrets.env.

Real environment variables win over the files, so a value can be overridden
for one run (JARVIS_MAX_TIER=read jarvis ask ...).
"""
from __future__ import annotations

import os
from dataclasses import dataclass
from functools import lru_cache
from pathlib import Path

CONFIG_DIR = Path(os.environ.get("JARVIS_CONFIG_DIR", "/etc/jarvis"))


def _load_env_file(path: Path) -> None:
    if not path.is_file():
        return
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        os.environ.setdefault(key.strip(), value.strip().strip('"').strip("'"))


def _int(name: str, default: int) -> int:
    return int(os.environ.get(name, default))


def _float(name: str, default: float) -> float:
    return float(os.environ.get(name, default))


def _list(name: str, default: str = "") -> list[str]:
    return [p.strip() for p in os.environ.get(name, default).split(",") if p.strip()]


def _services(raw: str) -> list[tuple[str, str, int]]:
    """"coolify=192.168.100.49:8000,minio=192.168.100.50:9000" -> [(name, host, port)]"""
    out = []
    for item in filter(None, (p.strip() for p in raw.split(","))):
        name, addr = item.split("=", 1)
        host, port = addr.rsplit(":", 1)
        out.append((name.strip(), host.strip(), int(port)))
    return out


@dataclass(frozen=True)
class Settings:
    pve_url: str
    pve_node: str
    pve_token_id: str
    pve_token_secret: str
    pve_operator_token_id: str
    pve_operator_token_secret: str
    pve_verify: str | bool

    coolify_url: str
    coolify_token: str

    host_ssh: str            # user@host for the restricted log helper
    host_ssh_key: str

    ntfy_url: str            # how Jarvis reaches ntfy (localhost)
    ntfy_topic: str
    ntfy_token: str
    ntfy_read_token: str     # read-only, for the phone app (handed out by /api/app/ntfy)
    api_public_url: str      # how the phone reaches the Jarvis API (approval buttons)
    api_token: str
    approval_ttl_min: int

    db_path: Path
    runbooks_dir: Path
    services: list[tuple[str, str, int]]
    snapshot_before_stop: list[int]
    auto_snapshot_keep: int

    mem_pct: float
    disk_pct: float
    storage_pct: float
    ct_pct: float
    load_per_core: float
    remind_hours: float
    heartbeat_url: str
    backup_max_age_h: float  # 0 = backup check off

    models: list[str]
    models_complex: list[str]
    transcribe_model: str
    max_steps: int
    max_tier: str
    diagnose: bool


@lru_cache(maxsize=1)
def settings() -> Settings:
    _load_env_file(CONFIG_DIR / "jarvis.env")
    _load_env_file(CONFIG_DIR / "secrets.env")
    env = os.environ

    ca = env.get("PVE_CA_FILE", str(CONFIG_DIR / "pve-root-ca.pem"))
    verify: str | bool = ca if Path(ca).is_file() else env.get("PVE_VERIFY_TLS", "1") != "0"
    models = _list("JARVIS_MODELS")

    return Settings(
        pve_url=env.get("PVE_URL", "https://192.168.100.42:8006").rstrip("/"),
        pve_node=env.get("PVE_NODE", "mel"),
        pve_token_id=env.get("PVE_TOKEN_ID", ""),
        pve_token_secret=env.get("PVE_TOKEN_SECRET", ""),
        pve_operator_token_id=env.get("PVE_OPERATOR_TOKEN_ID", ""),
        pve_operator_token_secret=env.get("PVE_OPERATOR_TOKEN_SECRET", ""),
        pve_verify=verify,
        coolify_url=env.get("COOLIFY_URL", "http://192.168.100.49:8000").rstrip("/"),
        coolify_token=env.get("COOLIFY_TOKEN", ""),
        host_ssh=env.get("JARVIS_HOST_SSH", "root@192.168.100.42"),
        host_ssh_key=env.get("JARVIS_HOST_SSH_KEY", "/var/lib/jarvis/.ssh/id_ed25519"),
        ntfy_url=env.get("NTFY_URL", "http://127.0.0.1").rstrip("/"),
        ntfy_topic=env.get("NTFY_TOPIC", "jarvis"),
        ntfy_token=env.get("NTFY_TOKEN", ""),
        ntfy_read_token=env.get("NTFY_READ_TOKEN", ""),
        api_public_url=env.get("JARVIS_API_PUBLIC_URL", "http://192.168.100.53:8080").rstrip("/"),
        api_token=env.get("JARVIS_API_TOKEN", ""),
        approval_ttl_min=_int("JARVIS_APPROVAL_TTL_MIN", 10),
        db_path=Path(env.get("JARVIS_DB", "/var/lib/jarvis/jarvis.db")),
        runbooks_dir=Path(env.get("JARVIS_RUNBOOKS", str(CONFIG_DIR / "runbooks"))),
        services=_services(env.get("JARVIS_SERVICES", "")),
        snapshot_before_stop=[int(v) for v in _list("JARVIS_SNAPSHOT_BEFORE_STOP")],
        auto_snapshot_keep=_int("JARVIS_AUTO_SNAPSHOT_KEEP", 3),
        mem_pct=_float("JARVIS_MEM_PCT", 90),
        disk_pct=_float("JARVIS_DISK_PCT", 85),
        storage_pct=_float("JARVIS_STORAGE_PCT", 85),
        ct_pct=_float("JARVIS_CT_PCT", 90),
        load_per_core=_float("JARVIS_LOAD_PER_CORE", 2.0),
        remind_hours=_float("JARVIS_REMIND_HOURS", 6),
        heartbeat_url=env.get("JARVIS_HEARTBEAT_URL", ""),
        backup_max_age_h=_float("JARVIS_BACKUP_MAX_AGE_H", 0),
        models=models,
        models_complex=_list("JARVIS_MODELS_COMPLEX") or models,
        transcribe_model=env.get("JARVIS_TRANSCRIBE_MODEL", "groq/whisper-large-v3"),
        max_steps=_int("JARVIS_MAX_STEPS", 8),
        max_tier=env.get("JARVIS_MAX_TIER", "read"),
        diagnose=env.get("JARVIS_DIAGNOSE", "1") != "0",
    )
