# lezrag (CT 202, 192.168.100.53)
# Lezrag, the agent: its API on port 8080 (the app and web page talk to it), ntfy on port 80 (phone notifications),
# dnsmasq on port 53 (DNS for the network tracking). Code: /opt/jarvis · settings: /etc/jarvis/jarvis.env · data: /var/lib/jarvis
# Use: cmds (everything) · cmds <word> (search, e.g. cmds monitor) · cmds -l (sections). Ask Lezrag only what needs thinking.

## Lezrag without the AI (jarvis command)

jarvis status
    The server's state from the read tools, no LLM: node, containers, storage, services, active
    alerts and recent boots, as JSON. The quick look.

jarvis tools
    Every tool Lezrag has, and whether its current tier allows it.

jarvis approvals
    Recent approval requests and what happened to each.

jarvis monitor
    Run the monitor's checks once now (the timer runs them every minute anyway).

jarvis test-notify
    Send a test notification to the phone through ntfy.

jarvis summary
    Send the morning summary now (normally at 07:00).

jarvis dataset stats ; jarvis rate last 1
    Training data saved from Lezrag's runs; mark the last answer good (1) or bad (-1).

## Commands in Lezrag's chat (no AI)

docker ps        (typed as a chat message, in the app or the web page)
    A message that is a ready command runs at once without the AI and shows its output. Commands that
    only read run straight away; ones that change something show an Approve / Deny card first.

@study-lab df -h ; @200 systemctl status mariadb
    @server (name or number) picks where it runs. Without it: pct, qm, sensors on the host, docker on
    100, mariadb and redis-cli on 200, php and npm on 201, jarvis on 202, otherwise the host.

$ mytool --flag
    A leading $ forces command mode for a program Lezrag doesn't know (it then asks for approval).
    Interactive programs (htop, nano), never-ending ones (tail -f) and secrets stay in the terminal.

## Lezrag with the AI

jarvis ask "how full is the backup storage?"
    One question, one answer, in the terminal.

jarvis chat
    An interactive chat in the terminal. Ctrl+D leaves.

jarvis diagnose <key> [message]
    Diagnose an alert now (read-only) and send the result to the phone.

## Its services

systemctl status jarvis-api ; systemctl restart jarvis-api
    The API the app talks to. Restart it after changing /etc/jarvis/jarvis.env.

journalctl -u jarvis-api -f
    Follow its log: each app request, tool calls, errors.

systemctl list-timers 'jarvis*'
    jarvis-monitor (every minute, no LLM) and jarvis-summary (07:00): next and last run.

journalctl -u jarvis-monitor -n 30
    The monitor's last runs.

systemctl status ntfy ; journalctl -u ntfy -n 50
    The notification server (subscribers, messages sent).

systemctl status dnsmasq ; ls /etc/dnsmasq.d
    The DNS server Lezrag uses to see which sites devices visit.

## Settings and data

nano /etc/jarvis/jarvis.env
    Settings: models, alert limits, services to check. Restart jarvis-api afterwards.

jarvis set-secret
    Store an API key (you type it hidden; it goes to /etc/jarvis/secrets.env). Never cat that file.

jarvis set-pin
    Set the PIN that opens the terminal in the web page.

ls /etc/jarvis/runbooks
    The runbooks: step-by-step notes Lezrag follows when one fits a problem. It can only propose
    changes to them; you approve.

sqlite3 -readonly /var/lib/jarvis/jarvis.db ".tables"
    Lezrag's database (chats, alerts, approvals, saved runs), read-only so nothing changes.
    Example: sqlite3 -readonly /var/lib/jarvis/jarvis.db "SELECT count(*) FROM trajectories;"

du -sh /var/lib/jarvis
    How much space its data takes.

