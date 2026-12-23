#!/usr/bin/env bash
# verify-backup.sh ARCHIVE.tgz.age IDENTITY [LOCAL_IMAGE]
# --plain is the internal check before encryption, without the private identity.
set -euo pipefail
umask 077
fail() { echo "$*" >&2; exit 1; }
[[ $# == 2 || $# == 3 ]] || fail "Usage: $0 ARCHIVE.tgz.age IDENTITY [LOCAL_IMAGE]"
image=${3:-}
if [[ -z $image ]]; then
    source_id=$(docker compose --env-file .env -f compose.yml -p prod-backend ps -q postgres)
    [[ $source_id =~ ^[0-9a-f]{12,64}$ ]] || fail "Expected one prod-backend postgres or an explicit local image"
    image=$(docker inspect -f '{{.Image}}' "$source_id")
fi

work=$(mktemp -d)
target=
cleanup() {
    if [[ -n $target ]]; then docker rm -f "$target" >/dev/null; fi
    rm -rf -- "$work"
}
trap cleanup EXIT
trap 'exit 1' HUP INT TERM
if [[ $1 == --plain ]]; then
    files=$2
else
    files=$work
    # Compare exactly this archive, never follow filenames from an external checksum file.
    (cd "$(dirname "$1")" && sha256sum -- "${1##*/}") | cmp -s - "$1.sha256" || fail "Checksum mismatch"
    age -d -i "$2" "$1" > "$work/archive.tgz"
    for file in roles.sql mydb.pgdump; do
        tar -xOzf "$work/archive.tgz" "$file" > "$work/$file"
    done
fi
[[ -s $files/roles.sql && -s $files/mydb.pgdump ]] || fail "Incomplete backup"

target=$(docker run --rm -d --pull=never --network none --log-driver none \
    --tmpfs /var/lib/postgresql:rw,size=1g \
    -e PGDATA=/var/lib/postgresql/18/docker -e POSTGRES_DB=postgres -e POSTGRES_USER=postgres \
    -e POSTGRES_HOST_AUTH_METHOD=trust "$image" postgres -c listen_addresses= \
    -c shared_preload_libraries=pg_cron -c cron.database_name=mydb -c cron.launch_active_jobs=off)
db=(docker exec -i --user postgres "$target")
# The entrypoint starts a temporary server while initdb runs. Wait for the final postmaster.
for (( i=0; i<60; i++ )); do
    if "${db[@]}" grep -qx postgres /proc/1/comm && "${db[@]}" pg_isready -q -U postgres -d postgres; then
        break
    fi
    sleep 1
done
(( i < 60 )) || fail "Restore container did not become ready"
psql=("${db[@]}" psql -X -v ON_ERROR_STOP=1 -U postgres)
# Keep postgres as the original bootstrap grantor (PG 18 checks GRANTED BY).
# Skip its duplicate CREATE only, retaining the exported ALTER ROLE and grants.
sed '/^CREATE ROLE postgres;$/d' "$files/roles.sql" | "${psql[@]}" -d postgres >/dev/null
"${db[@]}" pg_restore --exit-on-error --create -U postgres -d postgres < "$files/mydb.pgdump"
"${psql[@]}" -d mydb >/dev/null <<'SQL'
DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM public.flyway_schema_history)
        OR EXISTS (SELECT FROM public.flyway_schema_history WHERE success IS NOT TRUE)
        OR current_setting('cron.launch_active_jobs') <> 'off' THEN
        RAISE EXCEPTION 'Invalid migration history or enabled pg_cron jobs';
    END IF;
    PERFORM 1 FROM public.users LIMIT 1;
    PERFORM 1 FROM public.projects LIMIT 1;
    PERFORM 1 FROM public.sprints LIMIT 1;
END $$;
SQL
echo "Isolated database restore verified" >&2
