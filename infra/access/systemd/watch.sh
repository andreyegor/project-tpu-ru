#!/bin/sh
# Root-owned, installed independently of the app. No Docker socket or SSO cookie.
set -eu
cd /etc/project-dev-monitor
umask 077
if ! openssl x509 -in probe.crt -noout -checkend 172800 >/dev/null 2>&1; then
    openssl req -new -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 -nodes \
        -subj /CN=project-dev-monitor -keyout next.key -out next.csr
    printf '%s\n' 'basicConstraints=critical,CA:FALSE' 'keyUsage=critical,digitalSignature' \
        'extendedKeyUsage=clientAuth' > client.ext
    openssl x509 -req -in next.csr -CA ca.crt -CAkey ca.key -days 7 \
        -set_serial "0x$(openssl rand -hex 16)" -extfile client.ext -out next.crt
    openssl verify -purpose sslclient -CAfile ca.crt next.crt
    mv next.key probe.key
    mv next.crt probe.crt
fi
probe() { curl -qfsS --noproxy '*' --max-time 10 "$@"; }
for domain in devproject.red.tpu.ru adm.devproject.red.tpu.ru; do
    local_https() { probe --resolve "$domain:443:127.0.0.1" "$@"; }
    site="https://$domain"
    local_https --cert probe.crt --key probe.key "$site/" | grep -q 'id="root"'
    for path in /api/sprints/current '/api/projects?limit=1' '/api/projects?limit=1&q=project'; do
        body=$(local_https --cert probe.crt --key probe.key "$site$path")
        case "$path" in
            /api/projects*) printf '%s' "$body" | jq -e '(.hits|type == "array") and (.total|type == "number")' >/dev/null ;;
            *) printf '%s' "$body" | jq -e 'type == "array" and length > 0' >/dev/null ;;
        esac
    done
    code=$(curl -qsS --noproxy '*' --max-time 10 --resolve "$domain:443:127.0.0.1" \
        -o /dev/null -w '%{http_code}' "$site/api/sprints/current")
    test "$code" = 401
    openssl x509 -in "/etc/letsencrypt/live/$domain/fullchain.pem" -noout -checkend 1209600
done
probe -o /dev/null http://127.0.0.1:9120/version
probe -o /dev/null http://127.0.0.1:4180/ready
probe -o /dev/null http://127.0.0.1:9000/idp/-/health/ready/
systemctl is-active --quiet certbot.timer
test "$(df -Pk /var/lib/docker | awk 'END {print $4}')" -gt 5242880
