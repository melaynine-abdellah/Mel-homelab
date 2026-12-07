# study-lab (CT 201, 192.168.100.52)
# For learning and trials: Docker, nginx :80, PHP 8.2 (FPM), Node 18, Python 3.11, git.
# MariaDB, PostgreSQL 15 and Redis run here too, on localhost only (no password for root locally).
# Use: cmds (everything) · cmds <word> (search, e.g. cmds php) · cmds -l (sections). Ask Lezrag only what needs thinking.

## nginx (port 80)

ls /etc/nginx/sites-available /etc/nginx/sites-enabled ; ls /var/www/html
    Site configs; the enabled ones (only "default" now); the default web root.

ln -s /etc/nginx/sites-available/mysite /etc/nginx/sites-enabled/
    Enable a site you wrote in sites-available. rm the link to disable it.

nginx -t && systemctl reload nginx
    Check the config, and apply it only if it's valid.

tail -f /var/log/nginx/access.log /var/log/nginx/error.log
    Live requests and errors.

## PHP 8.2

php -v ; php -m
    Version; loaded extensions.

php -S 0.0.0.0:8000 -t public
    PHP's built-in server for a quick test: http://192.168.100.52:8000 (public is the web root).

systemctl restart php8.2-fpm
    Restart PHP-FPM (what nginx uses) after changing /etc/php/8.2/fpm/php.ini.

composer install ; composer require vendor/package ; composer dump-autoload
    Install a project's dependencies; add one; rebuild the autoloader.

## Node 18

node -v ; npm -v
    Versions.

npm install ; npm install <pkg> ; npm run dev ; npm run build
    Install a project's dependencies; add one; run the scripts in package.json.

npx <tool>
    Run a tool without installing it globally (e.g. npx serve .).

node app.js
    Run a script. For one that should keep running, make it a systemd service.

## Python 3.11

python3 -m venv .venv && . .venv/bin/activate
    A virtual environment for a project, then switch to it (deactivate leaves).

pip install -r requirements.txt ; pip install <pkg> ; pip freeze > requirements.txt
    Install a project's packages; add one; record what's installed. Inside the venv only.

python3 -m http.server 8000
    Serve the current folder over HTTP: http://192.168.100.52:8000

## Docker

docker ps -a ; docker images
    Containers (stopped ones too); images.

docker run -d --name web -p 8080:80 nginx
    Run an image in the background with a name, mapping host port 8080 to its port 80.

docker logs -f --tail 100 <name> ; docker exec -it <name> sh
    Follow its log; open a shell inside it.

docker stop <name> && docker rm <name>
    Stop and delete a container (its image stays).

docker-compose up -d ; docker-compose ps ; docker-compose logs -f ; docker-compose down
    Run the docker-compose.yml in this folder. Here it's docker-compose (v1), not "docker compose".
    down -v also deletes its volumes (their data).

docker system df ; docker system prune
    Space Docker uses; clean stopped containers, unused networks and build cache.

## Databases (localhost only)

mariadb
    MariaDB shell as root (no password locally). Commands: see "cmds mariadb" on back-dors, they're the same.

su - postgres -c psql
    PostgreSQL shell. \l databases, \c db connect, \dt tables, \q quit.

redis-cli
    Redis shell (no password here). PING, KEYS *, GET key, FLUSHALL empties everything.

## git

git clone <url> ; git status ; git log --oneline -10
    Copy a repository; what changed; the last 10 commits.

git pull ; git checkout -b <branch> ; git add -A && git commit -m "message" ; git push
    Get updates; start a branch; save your changes; send them.

git diff ; git restore <file>
    See unsaved changes; throw away the changes to a file.

## Local model (kept, stopped)

systemd-run --unit=llama-lezrag -p Nice=10 /opt/llm/bin/llama-server -m /opt/llm/models/lezrag-qwen35-2b.Q4_K_M.gguf --jinja --reasoning off -c 8192 -np 1 -t 3 --host 127.0.0.1 --port 8090
    Start the trained Qwen3.5-2B again (it stays up until stopped or a reboot). Uses 3 of the host's 4 cores
    while it answers.

systemctl stop llama-lezrag
    Stop it.

