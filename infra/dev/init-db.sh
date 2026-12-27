#!/usr/bin/env bash
# Executed by the PostgreSQL entrypoint only on the first initdb.
set -euo pipefail
[[ $POSTGRES_USER == docker && $POSTGRES_DB == mydb ]]
# The backend uses the URL-encoded value in JDBC. Decode percent escapes
# without passing the password to SQL, the command line or the image build.
encoded=${APP_DB_PASSWORD_URLENCODED:?}
[[ $encoded =~ ^([A-Za-z0-9._~-]|%[[:xdigit:]]{2})+$ && ! $encoded =~ %0[0aAdD] ]] || exit 1
printf -v password '%b' "${encoded//%/\\x}"
db=(psql -Xw -v ON_ERROR_STOP=1 -U docker -d mydb)
"${db[@]}" <<'SQL'
BEGIN;
CREATE ROLE project_app NOLOGIN;
CREATE EXTENSION pg_trgm;
CREATE EXTENSION vector;
CREATE EXTENSION pg_cron;
GRANT USAGE, CREATE ON SCHEMA public TO project_app;
GRANT USAGE ON SCHEMA cron TO project_app;
GRANT EXECUTE ON FUNCTION cron.schedule(text, text, text) TO project_app;
COMMIT;
SQL
printf '%s\n%s\n' "$password" "$password" | "${db[@]}" -c '\password project_app'
"${db[@]}" -c 'ALTER ROLE project_app LOGIN'
