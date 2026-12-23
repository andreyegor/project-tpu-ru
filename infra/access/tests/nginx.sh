#!/usr/bin/env bash
# Два контейнера делят только loopback. Нужны Docker и OpenSSL с -addext.
set -euo pipefail
cd "$(dirname "$0")"
umask 022
tmp=$(mktemp -d)
cid=
cleanup() {
    if [[ -n $cid ]]; then docker rm -f "$cid" >/dev/null; fi
    rm -rf -- "$tmp"
}
trap cleanup EXIT

mkdir -p "$tmp/etc/nginx/project-access" "$tmp/srv/project/dev-backend"
cp ../nginx/*.conf "$tmp/etc/nginx/project-access/"
cat > "$tmp/etc/nginx/nginx.conf" <<'CONF'
events {}
http {
    include /etc/nginx/mime.types;
    include /etc/nginx/project-access/dev.conf;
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
    -subj "/CN=$domain" -addext "subjectAltName=DNS:$domain,DNS:adm.$domain,DNS:auth.$domain" \
    -keyout "$certs/$domain/privkey.pem" -out "$certs/$domain/fullchain.pem"
cp -R "$certs/$domain" "$certs/adm.$domain"
cp -R "$certs/$domain" "$certs/auth.$domain"

cid=$(docker create --network none --entrypoint sh nginx:1.27-alpine \
    -ec 'nginx -t && exec nginx -g "daemon off;"')
docker cp "$tmp/etc/." "$cid:/etc/"
docker cp "$tmp/srv/." "$cid:/srv/"
docker start "$cid" >/dev/null
docker run --rm -i --network "container:$cid" --read-only \
    -e TEST_CA="$(cat "$certs/$domain/fullchain.pem")" node:22-alpine \
    node --input-type=module < nginx.mjs || { docker logs "$cid"; exit 1; }
