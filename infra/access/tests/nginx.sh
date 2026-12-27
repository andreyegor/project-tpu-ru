#!/usr/bin/env bash
# Docker без внешней сети, OpenSSL с -addext.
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
mkdir -p "$sso" "$tmp/etc/project-dev-monitor"
# Only replace the terminal socket in this isolated network namespace.
for file in ../nginx/*.conf; do
    sed 's|unix:/run/project-console/ttyd.sock|127.0.0.1:9090|g' "$file" > "$sso/${file##*/}"
done
cp ../nginx/panel-exit.html "$sso/"
cat > "$tmp/etc/nginx/nginx.conf" <<'CONF'
events {}
http {
    include /etc/nginx/mime.types;
    include /etc/nginx/project-sso/dev.conf;
}
CONF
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

openssl req -x509 -nodes -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 -days 1 \
    -subj '/CN=TPU dev monitor CA' -addext 'basicConstraints=critical,CA:TRUE' \
    -keyout "$tmp/monitor.key" -out "$tmp/etc/project-dev-monitor/ca.crt"
openssl req -new -nodes -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 \
    -subj '/CN=project-dev-monitor' -keyout "$tmp/client.key" -out "$tmp/client.csr"
openssl x509 -req -in "$tmp/client.csr" -CA "$tmp/etc/project-dev-monitor/ca.crt" \
    -CAkey "$tmp/monitor.key" -set_serial 1 -days 1 -out "$tmp/client.crt"
cid=$(docker create --network none --entrypoint sh nginx:1.27-alpine \
    -ec 'nginx -t -c /etc/nginx/check-prod.conf && nginx -t && exec nginx -g "daemon off;"')
docker cp "$tmp/etc/." "$cid:/etc/"
docker start "$cid" >/dev/null
docker run --rm -i --network "container:$cid" --read-only \
    -e TEST_CA="$(cat "$certs/$domain/fullchain.pem")" \
    -e TEST_CERT="$(cat "$tmp/client.crt")" -e TEST_KEY="$(cat "$tmp/client.key")" \
    node:22-alpine node --input-type=module - < nginx.mjs ||
    { docker logs "$cid"; exit 1; }
