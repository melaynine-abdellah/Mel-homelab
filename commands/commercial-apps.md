# commercial-apps (CT 100, 192.168.100.49)
# The apps in production: Coolify (deploys them, in Docker) and nginx in front on ports 80 and 443.
# Coolify UI: http://192.168.100.49:8000   Coolify's files: /data/coolify   nginx sites: /etc/nginx/sites-enabled
# Use: cmds (everything) · cmds <word> (search, e.g. cmds logs) · cmds -l (sections). Ask Lezrag only what needs thinking.

## Docker: what runs

docker ps
    Running containers: name, image, status, ports. -a adds the stopped ones.
    Coolify's own: coolify, coolify-db, coolify-redis, coolify-proxy (Traefik), coolify-sentinel.
    The others are your apps (long generated names).

docker stats --no-stream
    CPU, RAM and network of each container, once. Without --no-stream it stays live.

docker inspect <name> | less
    Everything about a container: env vars, volumes, networks, restart policy.

docker port <name>
    Which host ports go to the container.

## Docker: logs and fixing

docker logs -f --tail 100 <name>
    Follow a container's log, starting from the last 100 lines. --since 1h for the last hour only.

docker restart <name> ; docker stop <name> ; docker start <name>
    Restart, stop, start a container. For apps Coolify deploys, prefer Coolify's Restart and
    Redeploy buttons: they keep its state in step.

docker exec -it <name> sh
    A shell inside a container (bash if the image has it). exit comes back.

docker exec <name> env
    The environment variables a container really got.

## Docker: images and space

docker images
    Downloaded images and their sizes.

docker system df
    How much space images, containers, volumes and build cache take.

docker image prune -a
    Delete images no container uses. Frees space; a removed image is downloaded again when needed.

docker system prune
    Delete stopped containers, unused networks, dangling images and build cache.
    Never add --volumes here without thinking: volumes hold app and database data.

## Coolify

docker logs -f --tail 100 coolify
    Coolify's own log: deployments, errors, its scheduler.

docker restart coolify coolify-proxy
    Restart Coolify and its proxy if the UI or the apps' routing misbehave.

ls /data/coolify/applications ; ls /data/coolify/services ; ls /data/coolify/databases
    What Coolify deployed; each folder holds the docker compose file it generated.

ls /data/coolify/backups
    Database backups made by Coolify, if any are scheduled in its UI.

docker logs -f coolify-proxy
    Traefik: which requests reach which app, and certificate errors.

## nginx (in front, ports 80 and 443)

nginx -t
    Check the config for errors. Always run it before a reload.

systemctl reload nginx
    Apply a config change without dropping connections.

ls -l /etc/nginx/sites-enabled/ ; cat /etc/nginx/sites-enabled/front
    The enabled sites; the one here is "front".

tail -f /var/log/nginx/access.log ; tail -f /var/log/nginx/error.log
    Live requests; errors (502 means the app behind nginx isn't answering).

curl -I http://127.0.0.1 ; curl -kI https://127.0.0.1
    Does nginx answer locally (-k accepts the certificate's name not matching)?

