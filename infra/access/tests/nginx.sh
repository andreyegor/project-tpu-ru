#!/usr/bin/env bash
# Docker без внешней сети, OpenSSL с -addext и Python 3.11+ для TOML.
set -euo pipefail
cd "$(dirname "$0")"
umask 022
tmp=$(mktemp -d "$PWD/.nginx-test.XXXXXXXX")
cid=
cleanup() {
    if [[ -n $cid ]]; then docker rm -f "$cid" >/dev/null; fi
    rm -rf -- "$tmp"
}
trap cleanup EXIT

sso="$tmp/etc/nginx/project-sso"
mkdir -p "$sso" "$tmp/srv/project/dev-backend" "$tmp/etc/project-dev-monitor"
# The Node stubs share only Nginx's isolated network namespace, not its /run.
for file in ../nginx/*.conf; do
    sed -e 's|unix:/run/project-dev-sso.sock:|127.0.0.1:9090|g' \
        -e 's|unix:/run/project-dev-sso.sock|127.0.0.1:9090|g' "$file" > "$sso/${file##*/}"
done
cp ../nginx/panel-exit.html "$sso/"
printf 'komodo-ui' > "$sso/komodo-2.4.0.html"
printf 'dbgate-bundle' > "$sso/dbgate-7.4.0.js"
cat > "$tmp/etc/nginx/nginx.conf" <<'CONF'
events {}
http {
    include /etc/nginx/mime.types;
    # A CA trusted by the outer config must not grant maintenance preview.
    ssl_trusted_certificate /etc/letsencrypt/live/devproject.red.tpu.ru/fullchain.pem;
    include /etc/nginx/project-sso/dev.conf;

    # Test fixture only. Production uses the VM's existing HTTPS virtual host.
    server {
        listen 443 ssl;
        server_name project.tpu.ru;
        ssl_certificate /etc/letsencrypt/live/devproject.red.tpu.ru/fullchain.pem;
        ssl_certificate_key /etc/letsencrypt/live/devproject.red.tpu.ru/privkey.pem;
        include /etc/nginx/project-maintenance/nginx.conf;
        location / { return 200 "index-frontend"; }
        location ~ ^/(?:dev/)?api(?:/|$) { proxy_pass http://127.0.0.1:8080; }
    }
}
CONF
for app in frontend admin; do
    dist="$tmp/srv/project/$app/dist"
    mkdir -p "$dist/assets"
    printf 'index-%s' "$app" > "$dist/index.html"
    printf 'asset-%s' "$app" > "$dist/assets/test.js"
done
printf 'openapi: test' > "$tmp/srv/project/dev-backend/openapi.yaml"

domain=devproject.red.tpu.ru
certs="$tmp/etc/letsencrypt/live"
mkdir -p "$certs/$domain"
openssl req -x509 -nodes -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 -days 1 \
    -subj "/CN=$domain" -addext "subjectAltName=DNS:$domain,DNS:adm.$domain,DNS:project.tpu.ru,DNS:project.red.tpu.ru,DNS:adm.project.red.tpu.ru" \
    -keyout "$certs/$domain/privkey.pem" -out "$certs/$domain/fullchain.pem"
cp -R "$certs/$domain" "$certs/adm.$domain"
cp -R "$certs/$domain" "$certs/project.red.tpu.ru"
cp ../nginx/upstream.conf "$tmp/etc/nginx/project-public-upstream.conf"
cp ../../prod/nginx.conf "$tmp/etc/nginx/prod.conf"
printf 'events {} http { include /etc/nginx/prod.conf; }\n' > "$tmp/etc/nginx/check-prod.conf"

maintenance=../../deploy/maintenance
conf="$tmp/etc/nginx/project-maintenance"
mkdir -p "$conf"
cp "$maintenance/nginx.conf" "$conf/"
for kind in maintenance monitor; do
    openssl req -x509 -nodes -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 -days 1 \
        -subj "/CN=TPU dev $kind CA" -addext 'basicConstraints=critical,CA:TRUE' \
        -keyout "$tmp/$kind-ca.key" -out "$tmp/$kind-ca.pem"
    openssl req -nodes -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 -subj "/CN=Test $kind" \
        -keyout "$tmp/$kind.key" -out "$tmp/$kind.csr"
    openssl x509 -req -in "$tmp/$kind.csr" -CA "$tmp/$kind-ca.pem" -CAkey "$tmp/$kind-ca.key" \
        -days 1 -set_serial 1 -out "$tmp/$kind.pem"
done
cp "$tmp/maintenance-ca.pem" "$conf/admin-ca.pem"
cat "$tmp/"*-ca.pem > "$tmp/etc/project-dev-monitor/client-ca.pem"

actions=$(python3 -c 'import json, sys, tomllib; print(json.dumps(tomllib.load(sys.stdin.buffer)["action"]))' \
    < "$maintenance/actions.toml")
run_test() {
    docker run --rm -i --network "container:$cid" --read-only \
        --mount "type=bind,src=$state,dst=/var/lib/project-maintenance" \
        -e TEST_CA="$(cat "$certs/$domain/fullchain.pem")" -e TEST_ENV="$environment" \
        -e CLIENT_KEY="$(cat "$tmp/maintenance.key")" -e CLIENT_CERT="$(cat "$tmp/maintenance.pem")" \
        -e MONITOR_KEY="$(cat "$tmp/monitor.key")" -e MONITOR_CERT="$(cat "$tmp/monitor.pem")" \
        -e FOREIGN_KEY="$(cat "$certs/$domain/privkey.pem")" -e ACTIONS="$actions" \
        node:22-alpine node --input-type=module - "${2:-}" < "$1" ||
        { docker logs "$cid"; exit 1; }
}

for environment in dev prod; do
    state="$tmp/$environment"
    mkdir -m 0711 "$state"
    cp "$maintenance/maintenance.sh" "$state/"
    echo "$environment" > "$state/environment"
    touch "$state/off"
    cid=$(docker create --network none --entrypoint sh \
        --mount "type=bind,src=$state,dst=/var/lib/project-maintenance,readonly" \
        nginx:1.27-alpine -ec 'nginx -t -c /etc/nginx/check-prod.conf && nginx -t && exec nginx -g "daemon off;"')
    docker cp "$tmp/etc/." "$cid:/etc/"
    docker cp "$tmp/srv/." "$cid:/srv/"
    docker start "$cid" >/dev/null
    if [[ $environment == dev ]]; then run_test nginx.mjs; fi
    run_test maintenance.mjs
    docker restart "$cid" >/dev/null
    run_test maintenance.mjs restarted
    docker rm -f "$cid" >/dev/null
    cid=
done
