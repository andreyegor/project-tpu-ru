#!/usr/bin/env bash
# Run from apps/backend. Only the container created by this invocation is stopped.
set -euo pipefail

image=$(docker build --quiet - < ../../infra/local/db.dockerfile)
export POSTGRES_PASSWORD
POSTGRES_PASSWORD=$(openssl rand -hex 24)
container=$(docker run --detach --rm --tmpfs /var/lib/postgresql \
  --publish 127.0.0.1::5432 \
  --env POSTGRES_USER=tpu_test --env POSTGRES_DB=tpu_test --env POSTGRES_PASSWORD \
  "$image" postgres -c shared_preload_libraries=pg_cron -c cron.database_name=tpu_test)
trap 'docker stop --time 5 "$container" >/dev/null' EXIT
trap 'exit 130' INT TERM

for attempt in {1..60}; do
  if docker exec "$container" pg_isready -q -h 127.0.0.1 -U tpu_test -d tpu_test; then
    export TPU_TEST_POSTGRES_PORT
    TPU_TEST_POSTGRES_PORT=$(docker port "$container" 5432/tcp | cut -d: -f2)
    export TPU_TEST_POSTGRES_PASSWORD="$POSTGRES_PASSWORD"
    unset POSTGRES_PASSWORD
    "$@"
    exit 0
  fi
  sleep 1
done

docker logs "$container" >&2
exit 1
