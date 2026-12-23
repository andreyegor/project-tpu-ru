#!/usr/bin/env bash
# Run as root from /opt/project/prod. The private age identity stays off PROD.
set -euo pipefail
umask 077
: "${AGE_RECIPIENT:?Set AGE_RECIPIENT in /etc/project-prod/backup.env}"
dest=/var/backups/project-prod-postgres
[[ $(realpath -m "$dest") == "$dest" ]]
install -d -m 0700 "$dest"
[[ -O $dest ]]
exec 9<"$dest"
flock -n 9 || { echo "Backup already running" >&2; exit 1; }

compose=(docker compose --env-file .env -f compose.yml -p prod-backend)
container=$("${compose[@]}" ps -q postgres)
[[ $container =~ ^[0-9a-f]{12,64}$ ]] || { echo "Expected one running prod-backend postgres" >&2; exit 1; }
image=$(docker inspect -f '{{.Image}}' "$container")
name="mydb-$(date -u +%Y%m%dT%H%M%SZ).tgz.age"
[[ ! -e $dest/$name && ! -e $dest/$name.sha256 ]] || exit 1

work=$(mktemp -d "$dest/.working.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
trap 'exit 1' HUP INT TERM
"${compose[@]}" exec -T --user postgres postgres pg_dumpall -U postgres --roles-only --no-role-passwords > "$work/roles.sql"
"${compose[@]}" exec -T --user postgres postgres pg_dump -U postgres -Fc mydb > "$work/mydb.pgdump"
[[ $("${compose[@]}" ps -q postgres) == "$container" ]] || { echo "Postgres changed during backup" >&2; exit 1; }

./scripts/verify-backup.sh --plain "$work" "$image"
tar -C "$work" -czf - roles.sql mydb.pgdump | age -r "$AGE_RECIPIENT" -o "$work/$name"
(cd "$work" && sha256sum "$name" > "$name.sha256")
# Consumers look for the checksum, published last. Both renames stay on one filesystem.
mv "$work/$name" "$dest/"
mv "$work/$name.sha256" "$dest/"
printf '%s\n' "$dest/$name"
