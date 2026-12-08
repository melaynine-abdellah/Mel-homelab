"""Tests for jarvis/direct.py: which chat messages run at once, which ask for approval, which go to the model.

Run from lezrag/:  python3 -m unittest discover -s tests -v
No server, no network, no installed packages needed: the container names are stubbed.

The rule these protect: a command that changes something must never be judged READ, because READ runs at once
without the owner's approval. When adding a rule to direct.py, add its cases here.
"""
import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from jarvis import direct  # noqa: E402

direct._containers = lambda: {"commercial-apps": "100", "back-dors": "200", "study-lab": "201", "lezrag": "202"}

READ, CHANGE = direct.READ, direct.CHANGE


def kind(message):
    """'read', 'change', 'llm' (not a command) or 'refused'."""
    try:
        cmd = direct.parse(message)
    except direct.Refused:
        return "refused"
    return cmd.kind if cmd else "llm"


class Case(unittest.TestCase):
    def check(self, expected, messages):
        for m in messages:
            with self.subTest(m=m):
                self.assertEqual(kind(m), expected, m)


class EverydayReads(Case):
    """Commands the owner types every day: they must keep running at once."""

    def test_reads(self):
        self.check(READ, [
            "df -h", "free -m", "uptime", "ls -la /var/log", "docker ps", "docker ps -a", "docker logs coolify",
            "docker logs --tail 50 coolify", "docker stats", "docker compose ps", "docker image ls",
            "docker exec coolify ls /data", "pct list", "pct config 200", "pct exec 200 -- df -h", "qm list",
            "systemctl status jarvis-api", "systemctl list-timers", "systemctl status mariadb --no-pager",
            "journalctl -u jarvis-api -n 50", "journalctl -p err --since today", "dmesg -T",
            "ps aux | grep python", "ps aux | sort -k3 -r | head", "cat /etc/hostname", "tail -n 100 /var/log/syslog",
            "grep -i error /var/log/syslog | tail", "ip a", "ip route", "ss -tlnp", "ping 1.1.1.1",
            "ping -c 3 1.1.1.1", "curl -sI http://localhost", "curl -fsSL http://localhost:8080/health", "top",
            "top -b", "sensors", "lezrag-hw read", "smartctl -a /dev/sda", "find /var/log -name '*.gz'",
            "du -sh /var/lib/jarvis", "lsblk", "hostname", "hostname -I", "date", "git status", "git log --oneline",
            "mariadb -e 'SHOW DATABASES'", "psql -c 'select count(*) from users'", "redis-cli INFO",
            "redis-cli -n 1 GET key", "redis-cli CONFIG GET maxmemory",
            "sqlite3 -readonly /var/lib/jarvis/jarvis.db .tables",
            "sqlite3 -readonly /var/lib/jarvis/jarvis.db 'SELECT count(*) FROM trajectories'",
            "jarvis status", "jarvis dataset stats", "npm ls", "npm audit", "dpkg -l", "dpkg -l nginx",
            "apt list --installed", "nginx -t", "tree /etc/nginx", "file /bin/ls", "tailscale status",
            "Docker ps",                                 # phone keyboard capital
            "@200 systemctl status mariadb", "@study-lab df -h", "$ uptime",
        ])


class Changes(Case):
    """Commands that change something: they must wait for the owner's approval."""

    def test_plain_changes(self):
        self.check(CHANGE, [
            "rm -rf /tmp/x", "systemctl restart jarvis-api", "docker restart coolify", "docker rm x", "pct stop 201",
            "pct exec 200 -- rm /tmp/x", "reboot", "apt install htop", "kill 1234", "npm install",
            "mariadb -e 'DROP TABLE x'", "psql -c 'delete from users'", "redis-cli FLUSHALL", "redis-cli SET a 1",
            "sqlite3 /var/lib/jarvis/jarvis.db 'select 1'", "git pull", "curl -X POST http://x",
            "curl -d a=1 http://x", "curl -o /tmp/x http://x", "nginx -s reload", "journalctl --vacuum-size=100M",
            "date -s 2020-01-01", "ip link set eth0 down", "ss -K dst 1.2.3.4",
            "$ mytool --flag", "@host whatever --flag",
        ])

    def test_shell_syntax_makes_a_change(self):
        self.check(CHANGE, [
            "ls; rm -rf /tmp/x", "ls && reboot", "ls || reboot", "ls > /tmp/x", "ls >> /tmp/x", "cat < /etc/x",
            "ls $(reboot)", "ls `reboot`", "ls ${HOME}", "ls & reboot", "ls | xargs rm", "ls | tee /tmp/x",
            "ls | sh", "ls | awk '{print}'", "ls | sort -o /tmp/x", "ls | uniq - /tmp/x",
            "ls | sort --compress-program=sh",
        ])

    def test_hash_is_not_a_comment_inside_a_word(self):
        # shlex used to stop at '#', bash doesn't: these ran their second half without approval
        self.check(CHANGE, [
            "ls a#; touch /tmp/x", "cat /etc/hostname#&& reboot", "df -h#|sh", "uptime #; reboot",
        ])

    def test_inner_commands(self):
        self.check(CHANGE, [
            'su - root -c "ls; touch /tmp/x"', 'su - postgres -c "ls && reboot"', "su -c 'rm /tmp/x'",
            "runuser -u postgres -- rm /tmp/x", "docker exec --detach-keys x ls rm -rf /",
            "docker exec -u root coolify rm /tmp/x",
        ])

    def test_reading_tools_that_can_write_or_run_code(self):
        self.check(CHANGE, [
            # sqlite3 CLI acts even on a read-only database
            "sqlite3 -readonly /var/lib/jarvis/jarvis.db '.shell touch /tmp/x'",
            "sqlite3 -readonly x.db '.system id'", "sqlite3 -readonly x.db '.output /tmp/x'",
            "sqlite3 -readonly x.db '.load /tmp/evil'", "sqlite3 -readonly x.db -cmd '.shell id' .tables",
            "sqlite3 -readonly x.db \"select writefile('/tmp/x','a')\"",
            "sqlite3 -readonly x.db \"select load_extension('/tmp/evil')\"",
            # git runs configured programs and writes files
            "git -c core.fsmonitor=/tmp/evil status", "git grep -O/tmp/evil foo", "git log --output=/tmp/x",
            "git diff --ext-diff",
            # SQL that writes although it starts with SELECT or EXPLAIN
            "psql -c 'explain analyze delete from t'", "psql -c \"select pg_terminate_backend(123)\"",
            "psql -c \"select setval('s', 1)\"", "psql -c 'select 1' -o /tmp/x", "psql -c 'select 1' -f x.sql",
            "mariadb -e \"select 1 into dumpfile '/tmp/x'\"", "mariadb -e \"select 1 into outfile '/tmp/x'\"",
            "mariadb -e 'select 1' --init-command='drop database x'", "mariadb -e 'select 1' --tee=/tmp/x",
            "mariadb -e 'select get_lock(\"a\", 10)'",
            # curl writing files or sending other methods
            "curl --request=DELETE http://x", "curl -XDELETE http://x", "curl -D /etc/cron.d/x http://x",
            "curl -c /tmp/jar http://x", "curl --trace /tmp/x http://x", "curl -w '%output{/tmp/x}' http://x",
            # others
            "npm audit fix", "dpkg -i x.deb -l", "tree -o /tmp/x /", "hostname --file=/tmp/x", "hostname newname",
            "redis-cli MEMORY PURGE", "redis-cli CONFIG SET maxmemory 1", "file -C -m /tmp/magic",
        ])


class Refused(Case):
    """Commands that can't run from the chat at all."""

    def test_refused(self):
        self.check("refused", [
            "htop", "nano /etc/hosts", "vim x", "less /var/log/syslog", "bash", "ssh mel",
            "docker exec -it coolify sh", "pct enter 200", "tail -f /var/log/syslog", "journalctl -fu jarvis-api",
            "docker logs -f coolify", "dmesg -w", "watch df", "ping -c 100 1.1.1.1", "ping -c100 1.1.1.1",
            "cat /etc/jarvis/secrets.env", "grep token /etc/x", "cat ~/.ssh/id_ed25519", "mariadb -pSecret",
            "redis-cli -a secret INFO", "jarvis chat", "jarvis ask hi", "$ @nowhere ls", "tcpdump -i eth0",
        ])


class GoesToTheModel(Case):
    """Questions and sentences: the model answers them."""

    def test_sentences(self):
        self.check("llm", [
            "who is using the CPU?", "why is the disk full", "ls ماذا يوجد هنا", "docker is slow today",
            "find big files", "hello", "restart the server please", "كيف حال السيرفر؟", "top processes now",
        ])


class WhereItRuns(unittest.TestCase):
    def test_targets(self):
        for message, target in [
            ("docker ps", "100"), ("redis-cli INFO", "200"), ("php -v", "201"), ("jarvis status", "202"),
            ("pct list", "host"), ("df -h", "host"), ("systemctl status mariadb", "200"),
            ("tail -n 5 /var/log/nginx/error.log", "100"), ("systemctl status jarvis-api", "202"),
            ("@200 df -h", "200"), ("@back-dors df -h", "200"), ("@host docker ps", "host"),
        ]:
            with self.subTest(m=message):
                self.assertEqual(direct.parse(message).target, target)

    def test_finishes_on_its_own(self):
        self.assertEqual(direct.parse("ping 1.1.1.1").text, "ping -c 4 1.1.1.1")
        self.assertEqual(direct.parse("top").text, "top -b -n 1")
        self.assertEqual(direct.parse("top -b").text, "top -n 1 -b")
        self.assertEqual(direct.parse("docker stats").text, "docker stats --no-stream")


if __name__ == "__main__":
    unittest.main()
