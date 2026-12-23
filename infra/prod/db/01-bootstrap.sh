#!/usr/bin/env bash
# Выполняется postgres-entrypoint на пустом томе. На существующем — через exec -T.
set +x
set -euo pipefail

cd "$(dirname "$0")"
[[ ${POSTGRES_DB:?} == mydb && ${POSTGRES_USER:?} == postgres ]] || exit 1
: "${APP_DB_PASSWORD:?}" "${ADMIN_DB_PASSWORD:?}" "${ANALYST_DB_PASSWORD:?}"
[[ $APP_DB_PASSWORD =~ ^[[:xdigit:]]+$ ]] || {
    echo 'APP_DB_PASSWORD must be hexadecimal for the JDBC URL' >&2
    exit 1
}

psql_cmd=(psql -X -w -v ON_ERROR_STOP=1 -U postgres -d mydb)
"${psql_cmd[@]}" -f sql/bootstrap.sql

# \password шифрует пароль на стороне клиента. Пароли не попадают в argv или SQL.
# Повторный запуск сохраняет действующие пароли, в том числе после ротации.
export PGOPTIONS='-c password_encryption=scram-sha-256 -c log_statement=none -c log_min_error_statement=panic'
configure_login() {
    local role=$1 password=$2
    if [[ $password == *$'\n'* || $password == *$'\r'* ]]; then
        echo "Expected a single-line password for $role" >&2
        exit 1
    fi
    local needs_password
    needs_password=$("${psql_cmd[@]}" -Atc "SELECT rolpassword IS NULL FROM pg_authid WHERE rolname = '$role'")
    if [[ $needs_password == t ]]; then
        printf '%s\n%s\n' "$password" "$password" | "${psql_cmd[@]}" -c "\\password $role"
        "${psql_cmd[@]}" -c "ALTER ROLE $role LOGIN"
    fi
}
configure_login project_app "$APP_DB_PASSWORD"
configure_login project_admin "$ADMIN_DB_PASSWORD"
configure_login project_analyst "$ANALYST_DB_PASSWORD"
