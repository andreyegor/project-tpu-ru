#!/bin/sh
# Run on the dev host. Never read or execute the contents of a request.
set -eu
umask 077
cd /var/lib/project-dev-deploy
for request in komodo-requests/deploy.*; do
    [ -e "$request" ] || [ -L "$request" ] || continue
    id=${request##*/}
    if [ ! -f "$request" ] || [ -L "$request" ]; then
        # Keep malformed entries outside the watch pattern, without following links.
        rejected=$(mktemp -d komodo-requests/.rejected.XXXXXXXX)
        mv -T -- "$request" "$rejected/entry"
        echo "Quarantined invalid request in $rejected" >&2
        continue
    fi
    timestamp=$(stat -c %Y -- "$request")
    # Consume before starting. A crash must not replay a deployment on reboot.
    unlink -- "$request"
    case "$id" in
        *[!a-zA-Z0-9.]*|*.*.*) continue ;;
    esac
    [ "${#id}" -eq 19 ] || continue
    [ ! -e "komodo-results/$id" ] || continue

    age=$(( $(date +%s) - timestamp ))
    if [ "$age" -lt 0 ] || [ "$age" -gt 60 ]; then
        status=expired
    elif systemctl start project-dev-deploy.service; then
        status=success
    else
        status=failed
    fi
    printf '%s\n' "$status" > "komodo-results/.$id"
    mv "komodo-results/.$id" "komodo-results/$id"
    echo "$id: $status"
done
