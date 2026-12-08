"""Sites: put a GitHub repository online from its link alone.

Lezrag creates the app in Coolify (container 100) and builds it, gives it a name on the home DNS
(`<name>.<JARVIS_SITES_DOMAIN>`, pointing at container 100), and opens a public test link: a Cloudflare quick tunnel
(`https://<words>.trycloudflare.com`) that sends visitors to that name. Traefik in container 100 routes the name to the
app, the same way the portfolio's link works.

- The owner's own repositories (`JARVIS_GITHUB_OWNER`) deploy at once (`site_deploy`, a reversible action). Any other
  owner's code waits for the owner's approval, with a snapshot of container 100 first (`site_deploy_external`).
- Public repositories only, for now: Coolify clones them without a key.
- A test link stays open until the owner closes it. Its address changes if container 100 restarts.
- Coolify marks Lezrag's apps with the description `lezrag-site`, so they can be told from the others.
"""
from __future__ import annotations

import os
import re
import time
from pathlib import Path
from urllib.parse import urlparse

import requests

from .config import settings
from .registry import Tier, ToolRefused, obj, tool
from .tools_coolify import _req
from .tools_host import helper

MARK = "lezrag-site"
APPS_CT = 100
PROJECT = "Lezrag sites"
NAME = {"type": "string", "description": "Site name (from site_list), e.g. my-app"}
_NAME_RE = re.compile(r"^[a-z0-9][a-z0-9-]{0,39}$")
_REPO_RE = re.compile(r"^https?://(?:www\.)?github\.com/([A-Za-z0-9-]{1,39})/([A-Za-z0-9._-]{1,100}?)(?:\.git)?/?$")
_LINK_RE = re.compile(r"^https://[a-z0-9-]+\.trycloudflare\.com$")


def owner() -> str:
    return os.environ.get("JARVIS_GITHUB_OWNER", "melaynine-abdellah")


def domain() -> str:
    return os.environ.get("JARVIS_SITES_DOMAIN", "mel.lan")


def hosts_file() -> Path:
    return Path(os.environ.get("JARVIS_SITES_HOSTS", "/var/lib/lezrag-dns/sites.hosts"))


def apps_ip() -> str:
    return urlparse(settings().coolify_url).hostname or "192.168.100.49"


# ---------- pure helpers (tested in tests/test_sites.py) ----------

def parse_repo(url: str) -> tuple[str, str]:
    """'https://github.com/o/r(.git)' -> ('o', 'r'). Only GitHub, only https links."""
    m = _REPO_RE.match((url or "").strip())
    if not m:
        raise ToolRefused("send a GitHub repository link, like https://github.com/owner/repo")
    return m.group(1), m.group(2)


def slug(text: str) -> str:
    s = re.sub(r"[^a-z0-9-]+", "-", (text or "").lower()).strip("-")
    s = re.sub(r"-{2,}", "-", s)[:40].strip("-")
    if not _NAME_RE.match(s):
        raise ToolRefused("the site name must use a-z, 0-9 and '-', up to 40 characters")
    return s


def check_name(name: str) -> str:
    if not _NAME_RE.match(name or ""):
        raise ToolRefused("invalid site name: use the name from site_list")
    return name


def pick_build(files: set[str], port: int) -> tuple[str, int]:
    """Coolify build pack and the port the app listens on, from the repository's top-level files."""
    if "Dockerfile" in files:
        return "dockerfile", port or 3000
    if "index.html" in files and not files & {"package.json", "requirements.txt", "pyproject.toml", "go.mod",
                                                "Gemfile", "composer.json", "Cargo.toml", "pom.xml"}:
        return "static", 80
    return "nixpacks", port or 3000


def hosts_lines(text: str, name: str, ip: str | None) -> str:
    """The hosts file with `name` set to `ip` (or removed when ip is None). Other lines stay as they are."""
    host = f"{name}.{domain()}"
    keep = [ln for ln in text.splitlines() if ln.split()[1:2] != [host]]
    if ip:
        keep.append(f"{ip} {host}")
    return "\n".join(keep) + ("\n" if keep else "")


# ---------- the pieces: GitHub, Coolify, DNS, tunnel ----------

def _github(o: str, r: str) -> dict:
    try:
        resp = requests.get(f"https://api.github.com/repos/{o}/{r}", timeout=15,
                            headers={"Accept": "application/vnd.github+json"})
    except requests.RequestException as exc:
        raise RuntimeError(f"cannot reach GitHub: {exc}") from exc
    if resp.status_code == 404:
        raise ToolRefused(f"{o}/{r} was not found, or it is private (only public repositories can be deployed)")
    resp.raise_for_status()
    info = resp.json()
    if info.get("private"):
        raise ToolRefused(f"{o}/{r} is private: only public repositories can be deployed for now")
    files: set[str] = set()
    try:
        top = requests.get(f"https://api.github.com/repos/{o}/{r}/contents", timeout=15,
                           params={"ref": info.get("default_branch")})
        if top.ok:
            files = {f.get("name") for f in top.json() if isinstance(f, dict)}
    except requests.RequestException:
        pass
    return {"branch": info.get("default_branch") or "main", "files": files, "url": info.get("html_url")}


def _sites() -> list[dict]:
    apps = _req("GET", "/applications") or []
    return [a for a in apps if (a.get("description") or "") == MARK]


def _site(name: str) -> dict:
    for a in _sites():
        if a.get("name") == name:
            return a
    raise ToolRefused(f"no site named {name}: see site_list")


def _project_and_server() -> tuple[str, str]:
    projects = _req("GET", "/projects") or []
    uuid = next((p.get("uuid") for p in projects if p.get("name") == PROJECT), None)
    if not uuid:
        uuid = _req("POST", "/projects", {"name": PROJECT, "description": "Apps Lezrag deployed from a repository link"})["uuid"]
    servers = _req("GET", "/servers") or []
    if not servers:
        raise RuntimeError("Coolify has no server")
    server = next((s for s in servers if s.get("is_reachable") or (s.get("settings") or {}).get("is_reachable")),
                  servers[0])
    return uuid, server["uuid"]


def _dns(name: str, on: bool) -> str:
    f = hosts_file()
    old = f.read_text() if f.exists() else ""
    f.write_text(hosts_lines(old, name, apps_ip() if on else None))  # dnsmasq rereads its hostsdir on its own
    return f"{name}.{domain()}"


def _tunnels() -> dict[str, dict]:
    out: dict[str, dict] = {}
    for line in helper("tunnel", "list").splitlines():
        parts = line.split("\t")
        if len(parts) >= 3:
            n, host, state = parts[:3]
            link = parts[3] if len(parts) > 3 and _LINK_RE.match(parts[3]) else None
            out[n] = {"host": host, "state": state, "link": link}
    return out


def _open_link(name: str, wait: float = 20, host: str = "") -> str | None:
    helper("tunnel", "open", name, host or f"{name}.{domain()}")
    end = time.time() + wait
    while time.time() < end:
        t = _tunnels().get(name) or {}
        if t.get("link"):
            return t["link"]
        time.sleep(2)
    return None


def _deploy(repo: str, name: str, port: int, branch: str) -> dict:
    o, r = parse_repo(repo)
    gh = _github(o, r)
    name = slug(name or r)
    if any(a.get("name") == name for a in _sites()):
        raise ToolRefused(f"a site named {name} already exists: use site_redeploy, or give another name")
    build, port = pick_build(gh["files"], int(port or 0))
    project, server = _project_and_server()
    host = f"{name}.{domain()}"
    app = _req("POST", "/applications/public", {
        "project_uuid": project, "server_uuid": server, "environment_name": "production",
        "git_repository": f"https://github.com/{o}/{r}", "git_branch": branch or gh["branch"],
        "build_pack": build, "ports_exposes": str(port), "name": name, "description": MARK,
        "domains": f"http://{host}", "instant_deploy": True,
    })
    _dns(name, True)
    link = _open_link(name)
    return {
        "site": name, "repository": gh["url"], "branch": branch or gh["branch"], "build": build, "port": port,
        "coolify_uuid": app.get("uuid"), "local_address": f"http://{host}",
        "test_link": link or "opening: ask site_link in a few seconds",
        "note": "the first build takes a few minutes; the link answers once it is done (coolify_deployments)",
    }


# ---------- the tools ----------

@tool("site_list", "Sites Lezrag deployed from a repository link: app status, local address and public test link.",
      domain="coolify")
def site_list() -> list[dict]:
    tunnels = _tunnels()
    out = []
    for a in _sites():
        n = a.get("name")
        t = tunnels.get(n) or {}
        out.append({"site": n, "status": a.get("status"), "repository": a.get("git_repository"),
                    "branch": a.get("git_branch"), "local_address": f"http://{n}.{domain()}",
                    "test_link": t.get("link") if t.get("state") == "active" else None, "coolify_uuid": a.get("uuid")})
    return out


@tool("site_deploy",
      "Put one of the owner's GitHub repositories online from its link: build it on Coolify, give it a local name and "
      "open a public test link. For a repository of any other owner use site_deploy_external.",
      obj({"repo": {"type": "string", "description": "https://github.com/<owner>/<repo>"},
           "name": {"type": "string", "description": "optional site name (default: the repository's name)"},
           "port": {"type": "integer", "description": "optional port the app listens on (default 3000; static sites 80)"},
           "branch": {"type": "string", "description": "optional branch (default: the repository's default)"}},
          ["repo"]),
      tier=Tier.REVERSIBLE, domain="coolify")
def site_deploy(repo: str, name: str = "", port: int = 0, branch: str = "") -> dict:
    o, _ = parse_repo(repo)
    if o.lower() != owner().lower():
        raise ToolRefused(f"this repository belongs to {o}, not to the owner: use site_deploy_external, "
                          "which waits for the owner's approval")
    return _deploy(repo, name, port, branch)


@tool("site_deploy_external",
      "Put someone else's public GitHub repository online (same as site_deploy). Runs only after the owner approves, "
      "with a snapshot of container 100 first, since it runs code the owner did not write.",
      obj({"repo": {"type": "string", "description": "https://github.com/<owner>/<repo>"},
           "name": {"type": "string", "description": "optional site name"},
           "port": {"type": "integer", "description": "optional port the app listens on"},
           "branch": {"type": "string", "description": "optional branch"}},
          ["repo"]),
      tier=Tier.DESTRUCTIVE, domain="coolify", snapshot_vmid=lambda a: APPS_CT)
def site_deploy_external(repo: str, name: str = "", port: int = 0, branch: str = "") -> dict:
    return _deploy(repo, name, port, branch)


@tool("tunnel_list",
      "Every public link (Cloudflare quick tunnel) in container 100: the sites Lezrag deployed and the ones set up by "
      "hand, such as the portfolio. Use it first for any question about a public, test or Cloudflare link.",
      domain="coolify")
def tunnel_list() -> list[dict]:
    return [{"name": n, "state": t["state"], "public_link": t["link"] if t["state"] == "active" else None,
             "sends_to_host": t["host"]} for n, t in _tunnels().items()]


@tool("site_link", "The public test link of a site (opening it if it was closed is site_open_link).",
      obj({"name": NAME}, ["name"]), domain="coolify")
def site_link(name: str) -> dict:
    t = _tunnels().get(check_name(name)) or {}
    return {"site": name, "state": t.get("state", "closed"), "test_link": t.get("link")}


@tool("site_open_link",
      "Open (or reopen) the public link of a site, or of a tunnel from tunnel_list such as the portfolio. "
      "Reopening gives a new address.", obj({"name": NAME}, ["name"]),
      tier=Tier.REVERSIBLE, domain="coolify")
def site_open_link(name: str) -> dict:
    known = _tunnels().get(check_name(name))
    if known is None:
        _site(name)                              # only sites Lezrag deployed get a new tunnel
    elif known["state"] == "active" and known["link"]:
        return {"site": name, "test_link": known["link"], "note": "already open"}
    link = _open_link(name, host=(known or {}).get("host", ""))
    return {"site": name, "test_link": link or "opening: ask site_link in a few seconds"}


@tool("site_close_link", "Close the public test link of a site. The app keeps running on its local address.",
      obj({"name": NAME}, ["name"]), tier=Tier.REVERSIBLE, domain="coolify")
def site_close_link(name: str) -> dict:
    helper("tunnel", "close", check_name(name))
    return {"site": name, "test_link": None}


@tool("site_redeploy", "Pull the latest commit of a site's repository and rebuild it.", obj({"name": NAME}, ["name"]),
      tier=Tier.REVERSIBLE, domain="coolify")
def site_redeploy(name: str) -> dict:
    a = _site(check_name(name))
    return {"site": name, "result": _req("GET", "/deploy", uuid=a["uuid"])}


@tool("site_logs", "Last log lines of a site's app.",
      obj({"name": NAME, "lines": {"type": "integer", "description": "1-300, default 100"}}, ["name"]), domain="coolify")
def site_logs(name: str, lines: int = 100) -> dict:
    a = _site(check_name(name))
    data = _req("GET", f"/applications/{a['uuid']}/logs", lines=max(1, min(int(lines), 300)))
    logs = data.get("logs", data) if isinstance(data, dict) else data
    return {"site": name, "logs": logs if isinstance(logs, str) else str(logs)}


@tool("site_remove", "Take a site down for good: close its test link, delete its app in Coolify and its local name.",
      obj({"name": NAME}, ["name"]), tier=Tier.DESTRUCTIVE, domain="coolify", snapshot_vmid=lambda a: APPS_CT)
def site_remove(name: str) -> dict:
    a = _site(check_name(name))
    helper("tunnel", "close", name)
    _req("DELETE", f"/applications/{a['uuid']}", delete_configurations="true", delete_volumes="true",
         docker_cleanup="true", delete_connected_networks="true")
    _dns(name, False)
    return {"site": name, "removed": True}
