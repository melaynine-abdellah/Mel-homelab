# back-dors (CT 200, 192.168.100.50)
# The apps' data: MariaDB 3306, PostgreSQL 15 on 5432, Redis 6379, FileBrowser 8080. All reachable from the LAN.
# Passwords: /root/credentials.txt (don't paste them into chats or commands that stay in history).
# Use: cmds (everything) · cmds <word> (search, e.g. cmds dump) · cmds -l (sections). Ask Lezrag only what needs thinking.

## MariaDB (MySQL), port 3306

mariadb
    The SQL shell as root (root logs in through the local socket, no password). quit or Ctrl+D leaves.
    From another machine: mariadb -h 192.168.100.50 -u <user> -p

mariadb -e "SHOW DATABASES;"
    Run one statement without opening the shell. -D <db> picks a database.

SHOW DATABASES;  USE app;  SHOW TABLES;  DESCRIBE users;
    Inside the shell: list databases, pick one, list its tables, show a table's columns.

CREATE DATABASE app;  CREATE USER 'appuser'@'%' IDENTIFIED BY '...';  GRANT ALL ON app.* TO 'appuser'@'%';
    A database for an app and a user that can use it from anywhere ('%'; a single IP is safer).

SHOW PROCESSLIST;
    The queries running now (a slow one shows a high Time). KILL <id>; stops one.

mariadb -e "SELECT table_schema, ROUND(SUM(data_length+index_length)/1024/1024,1) AS mb FROM information_schema.tables GROUP BY table_schema;"
    Size of each database in MB.

mariadb-dump --single-transaction app > app.sql
    Back up one database (--single-transaction: consistent, without locking the tables).
    Every database: mariadb-dump --all-databases --single-transaction > all.sql

mariadb app < app.sql
    Restore a dump into the database "app" (create it first if it doesn't exist).

## PostgreSQL 15, port 5432

su - postgres -c psql
    The SQL shell as the postgres superuser. \q leaves.
    From another machine: psql -h 192.168.100.50 -U <user> -d <db>

\l   \c app   \dt   \d users   \du   \x
    Inside psql: list databases, connect to one, list tables, describe a table, list users,
    toggle the vertical display for wide rows.

su - postgres -c "createuser -P appuser" ; su - postgres -c "createdb -O appuser app"
    A user (asks for its password) and a database it owns.

su - postgres -c "pg_dump -Fc app" > app.dump
    Back up one database in PostgreSQL's compact format. Every database, as SQL:
    su - postgres -c pg_dumpall > all.sql

su - postgres -c "pg_restore -d app" < app.dump
    Restore it (the database must exist; --clean replaces the objects already there).

SELECT pid, state, now()-query_start AS running, left(query,80) FROM pg_stat_activity WHERE state <> 'idle';
    In psql: the queries running now. SELECT pg_cancel_backend(<pid>); stops one.

pg_lsclusters ; systemctl reload postgresql
    Cluster status, port, data folder and log file; reload after editing the config.

/etc/postgresql/15/main/postgresql.conf ; /etc/postgresql/15/main/pg_hba.conf
    Settings; who may connect from where (pg_hba). Reload after changing either.

tail -f /var/log/postgresql/postgresql-15-main.log
    PostgreSQL's log: failed logins, errors, slow starts.

## Redis, port 6379 (password required)

redis-cli
    The Redis shell. It has a password: type AUTH <password> first (from /root/credentials.txt).
    Typing it inside the shell keeps it out of your shell history, unlike redis-cli -a.

PING ; INFO memory ; INFO keyspace ; DBSIZE
    Inside redis-cli: is it alive (PONG); memory used; keys per database; keys in this database.

SCAN 0 MATCH user:* COUNT 100
    List keys by pattern, a page at a time. Avoid KEYS * on big data: it blocks Redis.

GET key ; TTL key ; TYPE key ; DEL key
    Read a value; seconds until it expires (-1 never); its type; delete it.

MONITOR
    Every command Redis receives, live (heavy: only for a short look). Ctrl+C stops.

CONFIG GET maxmemory ; BGSAVE
    The memory limit (0 = none); save a snapshot to disk in the background.

## FileBrowser, port 8080

systemctl status filebrowser ; systemctl restart filebrowser
    The web file manager: http://192.168.100.50:8080

ls -lah /srv/storage/personal
    The files it shares. Its settings and users are in /srv/storage/filebrowser.db.

filebrowser -d /srv/storage/filebrowser.db users ls
    Its users. Stop the service first (systemctl stop filebrowser): the database is locked while it
    runs. Start it again afterwards.

## Space used by the data

du -sh /var/lib/mysql /var/lib/postgresql /srv/storage
    Size of MariaDB's, PostgreSQL's and FileBrowser's data.

