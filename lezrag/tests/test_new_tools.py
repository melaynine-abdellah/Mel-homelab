"""Tests for the site, file and web tools' own logic (tools_sites.py, tools_files.py, tools_web.py).

Run from lezrag/:  python3 -m unittest discover -s tests -v
No server and no network: only the parts that decide what is allowed and how text is changed.
The rules these protect: secrets are never read, a repository of another owner never deploys without approval,
and an edit or a patch changes exactly what it says or nothing.
"""
import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

try:
    import requests  # noqa: F401
except ImportError:                       # the Mac that runs deploy.sh may not have it: these tests never call it
    import types
    stub = types.ModuleType("requests")
    stub.RequestException = type("RequestException", (Exception,), {})
    sys.modules["requests"] = stub

from jarvis import tools_files as F  # noqa: E402
from jarvis import tools_sites as S  # noqa: E402
from jarvis import tools_web as W  # noqa: E402
from jarvis.registry import REGISTRY, Tier, ToolRefused  # noqa: E402


class Sites(unittest.TestCase):
    def test_repo_links(self):
        self.assertEqual(S.parse_repo("https://github.com/anomalyco/opencode.git"), ("anomalyco", "opencode"))
        self.assertEqual(S.parse_repo("https://github.com/melaynine-abdellah/absat/"), ("melaynine-abdellah", "absat"))
        for bad in ("git@github.com:a/b.git", "https://gitlab.com/a/b", "https://github.com/a", "", "https://github.com/a/b;rm"):
            with self.assertRaises(ToolRefused):
                S.parse_repo(bad)

    def test_names(self):
        self.assertEqual(S.slug("My_Cool.App"), "my-cool-app")
        self.assertEqual(len(S.slug("x" * 80)), 40)
        with self.assertRaises(ToolRefused):
            S.slug("---")
        with self.assertRaises(ToolRefused):
            S.check_name("../etc")

    def test_build_pack(self):
        self.assertEqual(S.pick_build({"Dockerfile", "package.json"}, 0), ("dockerfile", 3000))
        self.assertEqual(S.pick_build({"index.html", "style.css"}, 0), ("static", 80))
        self.assertEqual(S.pick_build({"index.html", "package.json"}, 5173), ("nixpacks", 5173))

    def test_hosts_file(self):
        d = S.domain()
        text = S.hosts_lines("", "app", "192.168.100.49")
        self.assertEqual(text, f"192.168.100.49 app.{d}\n")
        text = S.hosts_lines(text + f"1.2.3.4 other.{d}\n", "app", "10.0.0.1")
        self.assertIn(f"1.2.3.4 other.{d}", text)
        self.assertIn(f"10.0.0.1 app.{d}", text)
        self.assertNotIn("192.168.100.49", text)
        self.assertEqual(S.hosts_lines(text, "app", None), f"1.2.3.4 other.{d}\n")

    def test_external_repos_need_approval(self):
        self.assertEqual(REGISTRY["site_deploy"].tier, Tier.REVERSIBLE)
        self.assertEqual(REGISTRY["site_deploy_external"].tier, Tier.DESTRUCTIVE)
        self.assertEqual(REGISTRY["site_remove"].tier, Tier.DESTRUCTIVE)
        self.assertEqual(REGISTRY["tunnel_list"].tier, Tier.READ)
        with self.assertRaises(ToolRefused):
            S.site_deploy("https://github.com/someone-else/app")


class Files(unittest.TestCase):
    def test_changes_need_approval(self):
        for name in ("fs_write", "fs_edit", "fs_multiedit", "fs_patch", "run_command"):
            self.assertEqual(REGISTRY[name].tier, Tier.DESTRUCTIVE, name)
        for name in ("fs_read", "fs_glob", "fs_grep"):
            self.assertEqual(REGISTRY[name].tier, Tier.READ, name)

    def test_targets(self):
        self.assertEqual(F.check_target("HOST"), "host")
        self.assertEqual(F.check_target(100), "100")
        for bad in ("all", "100; rm -rf /", ""):
            with self.assertRaises(ToolRefused):
                F.check_target(bad)

    def test_secret_paths_refused(self):
        for p in ("/etc/shadow", "/etc/jarvis/secrets.env", "/root/credentials.txt", "/etc/pve/priv/authkey.key",
                  "/root/.ssh/id_ed25519", "/var/lib/jarvis/.ssh/id_exec", "/etc/./shadow", "//etc/shadow"):
            with self.assertRaises(ToolRefused, msg=p):
                F.check_path(p)
        self.assertEqual(F.check_path("/root/.ssh/id_ed25519.pub"), "/root/.ssh/id_ed25519.pub")
        self.assertEqual(F.check_path("/etc//nginx/./nginx.conf"), "/etc/nginx/nginx.conf")
        for bad in ("etc/hosts", "/etc/../etc/shadow", "/tmp/a\nb"):
            with self.assertRaises(ToolRefused, msg=bad):
                F.check_path(bad)

    def test_quoting(self):
        self.assertEqual(F.q("a'b; rm -rf /"), "'a'\"'\"'b; rm -rf /'")

    def test_edit(self):
        self.assertEqual(F.replace_once("a b a", "b", "c"), "a c a")
        self.assertEqual(F.replace_once("a b a", "a", "x", replace_all=True), "x b x")
        for args in (("a b a", "a", "x"), ("abc", "z", "y"), ("abc", "a", "a"), ("abc", "", "y")):
            with self.assertRaises(ToolRefused):
                F.replace_once(*args)

    def test_patch(self):
        patch = """*** Begin Patch
*** Add File: /tmp/new.txt
+hello
+world
*** Update File: /etc/app.conf
*** Move to: /etc/app2.conf
@@ server
 listen 80;
-root /old;
+root /new;
*** Delete File: /tmp/old.txt
*** End Patch"""
        ops = F.parse_patch(patch)
        self.assertEqual([o["op"] for o in ops], ["add", "update", "delete"])
        self.assertEqual(ops[0]["lines"], ["hello", "world"])
        self.assertEqual(ops[1]["move_to"], "/etc/app2.conf")
        text = "server {\n  x;\nlisten 80;\nroot /old;\n}\n"
        self.assertEqual(F.apply_chunks(text, ops[1]["chunks"]), "server {\n  x;\nlisten 80;\nroot /new;\n}\n")
        with self.assertRaises(ToolRefused):
            F.apply_chunks("nothing here\n", ops[1]["chunks"])
        for bad in ("", "*** Add File: /a\n+x", "*** Begin Patch\n*** Add File: /a\nx\n*** End Patch",
                    "*** Begin Patch\n*** End Patch"):
            with self.assertRaises(ToolRefused, msg=bad):
                F.parse_patch(bad)


class Answers(unittest.TestCase):
    def test_links_keep_plain_hyphens(self):
        from jarvis.agent import plain_dashes
        self.assertEqual(plain_dashes("https://teenage\u2011loan\u2010x.trycloudflare.com"),
                         "https://teenage-loan-x.trycloudflare.com")


class Web(unittest.TestCase):
    def test_html_to_text(self):
        t = W.html_to_text('<html><head><title>x</title><script>bad()</script></head><body><h1>Hi</h1>'
                           '<p>One &amp; <a href="https://a.b/c">two</a></p><ul><li>x</li></ul></body></html>')
        self.assertIn("# Hi", t)
        self.assertIn("One & two (https://a.b/c)", t)
        self.assertIn("- x", t)
        self.assertNotIn("bad()", t)

    def test_search_results(self):
        page = ('<a rel="nofollow" class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fopencode.ai%2F&rut=1">'
                'Open<b>Code</b></a><a class="result__snippet" href="x">An AI <b>coding</b> agent</a>'
                '<a rel="nofollow" class="result__a" href="https://example.com/">Example</a>')
        r = W.ddg_results(page)
        self.assertEqual(r[0]["url"], "https://opencode.ai/")
        self.assertEqual(r[0]["title"], "Open Code")
        self.assertEqual(r[0]["snippet"], "An AI coding agent")
        self.assertEqual(r[1]["url"], "https://example.com/")


class Exfiltration(unittest.TestCase):
    """A page or a log line must not be able to make Lezrag read a secret or send data out."""

    def setUp(self):
        W._search_hosts.clear()
        W._owner_hosts.clear()

    def test_more_secret_paths(self):
        for p in ("/proc/1/environ", "/root/.bash_history", "/var/lib/tailscale/tailscaled.state",
                  "/data/coolify/applications/x/.env", "/srv/app/.env.production", "/root/.git-credentials",
                  "/etc/ssl/private/site.pem", "/var/lib/docker/containers/abc/config.v2.json", "/opt/db_password.txt"):
            with self.assertRaises(ToolRefused, msg=p):
                F.check_path(p)
        for ok in ("/etc/passwd", "/etc/nginx/nginx.conf", "/var/log/syslog"):
            self.assertEqual(F.check_path(ok), ok)

    def test_links_are_resolved(self):
        real = F._run
        try:
            F._run = lambda t, cmd, timeout=40: {"output": "/etc/shadow\n"}
            with self.assertRaises(ToolRefused):
                F._real("host", "/tmp/innocent")
            F._run = lambda t, cmd, timeout=40: {"output": "/etc/hosts\n"}
            self.assertEqual(F._real("host", "/tmp/link"), "/etc/hosts")
        finally:
            F._run = real

    def test_fetch_unknown_site_refused(self):
        with self.assertRaises(ToolRefused):
            W.check_fetch("https://evil.example/?d=secret")

    def test_fetch_docs_search_and_owner(self):
        real = W._internal
        W._internal = lambda host: False
        try:
            self.assertEqual(W.check_fetch("https://pve.proxmox.com/wiki/Main_Page"), "pve.proxmox.com")
            W._learn(W._search_hosts, "https://blog.example.net/post")
            self.assertEqual(W.check_fetch("https://blog.example.net/other"), "blog.example.net")
            W.trust_text("please read https://my.site.example/page and tell me")
            self.assertEqual(W.check_fetch("https://my.site.example/x"), "my.site.example")
        finally:
            W._internal = real

    def test_fetch_internal_refused_unless_owner_wrote_it(self):
        for u in ("http://127.0.0.1/jarvis/json", "http://192.168.100.53:8080/", "http://[::1]/", "http://100.64.1.2/"):
            with self.assertRaises(ToolRefused, msg=u):
                W.check_fetch(u)
        W._learn(W._search_hosts, "http://192.168.100.49/")          # a search result can't open the LAN
        with self.assertRaises(ToolRefused):
            W.check_fetch("http://192.168.100.49/")
        W.trust_text("check http://192.168.100.49:8000 please")
        self.assertEqual(W.check_fetch("http://192.168.100.49:8000/"), "192.168.100.49")


if __name__ == "__main__":
    unittest.main()
