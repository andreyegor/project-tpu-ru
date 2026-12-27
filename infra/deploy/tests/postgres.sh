#!/usr/bin/env bash
# No network, persistent volumes or credentials from the host.
set -euo pipefail
cid=$(docker run --rm -d --network none --tmpfs /var/lib/postgresql:rw,size=512m \
    -e POSTGRES_USER=docker -e POSTGRES_DB=mydb -e POSTGRES_PASSWORD=temporary \
    -e APP_DB_PASSWORD_URLENCODED='test%2Btest%25' "${1:?supply dev image}" \
    postgres -c shared_preload_libraries=pg_cron -c cron.database_name=mydb)
trap 'docker rm -f "$cid" >/dev/null 2>&1 || true' EXIT
for i in {1..60}; do
    if docker exec "$cid" pg_isready -qh 127.0.0.1 -U docker -d mydb; then break; fi
    if [[ $(docker inspect -f '{{.State.Running}}' "$cid") != true ]]; then exit 1; fi
    sleep 1
done
# Check the actual migration SQL under the runtime role. Flyway still owns history on dev.
psql=(docker exec -i -e PGPASSWORD='test+test%' "$cid" psql -qXw -v ON_ERROR_STOP=1 -h 127.0.0.1 -U project_app -d mydb)
migration_dir=apps/backend/src/main/resources/db/migration
find "$migration_dir" -name 'V*__*.sql' | sort -t V -k 2,2n | while read -r file; do
    echo "Checking ${file##*/}"
    "${psql[@]}" --single-transaction -f - < "$file" > /dev/null
done
"${psql[@]}" <<'SQL'
DO $$ BEGIN
    IF EXISTS (SELECT FROM pg_roles WHERE rolname = current_user AND (rolsuper OR rolcreatedb OR rolcreaterole)) THEN
        RAISE EXCEPTION 'Unexpected privileges';
    END IF;
    IF NOT EXISTS (SELECT FROM cron.job WHERE username = current_user) THEN
        RAISE EXCEPTION 'Missing scheduled jobs';
    END IF;
END $$;
SQL
