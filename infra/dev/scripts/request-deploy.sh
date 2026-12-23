#!/bin/sh
# Run inside Periphery. Only the empty file's name crosses the boundary.
set -eu
umask 077
[ -f /dev-deploy-results/accepting ] || {
    echo "The host is not accepting Komodo deployment requests." >&2
    exit 1
}
request=$(mktemp /dev-deploy-requests/deploy.XXXXXXXXXXXX)
id=${request##*/}
echo "Waiting for $id"

seconds=0
while [ "$seconds" -lt 1920 ]; do
    if [ -f "/dev-deploy-results/$id" ]; then
        read -r status < "/dev-deploy-results/$id"
        echo "$id: $status"
        [ "$status" = success ] && exit 0
        exit 1
    fi
    sleep 1
    seconds=$((seconds + 1))
done

echo "No result for $id. Check the service before retrying." >&2
exit 1
