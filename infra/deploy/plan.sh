#!/usr/bin/env bash
# Compare against the last complete release, even after skipped or failed runs.
set -euo pipefail
last=refs/remotes/origin/release/dev
if git show-ref --verify -q "$last"; then
    manifest=$(git show "$last:infra/dev/release.env")
    echo "parent=$(git rev-parse "$last")"
else
    manifest=''
fi
base=$(sed -n 's/^DEV_SHA=//p' <<< "$manifest")
changed() {
    if [[ ! $base =~ ^[0-9a-f]{40}$ ]] || ! git cat-file -e "$base^{commit}" 2>/dev/null; then
        return 0
    fi
    if git diff --quiet "$base" HEAD -- "$@"; then return 1; fi
    return 0
}

release=false
component() {
    local key=$1 digest
    shift
    digest=$(sed -n "s/^${key}_DIGEST=//p" <<< "$manifest")
    if [[ ${HARD:-false} == true || ! $digest =~ ^sha256:[0-9a-f]{64}$ ]] || changed "$@"; then
        echo "$key=build"
        release=true
    else
        echo "$key=$digest"
    fi
}

component BACKEND apps/backend/{Dockerfile.dev,.dockerignore,build.sbt,project,src/main}
component WEB apps/frontend-{admin,main} packages package.json pnpm-{lock,workspace}.yaml \
    contracts/openapi.yaml infra/dev/{web.dockerfile,web.dockerfile.dockerignore,web.conf}
component POSTGRES infra/dev/{db.dockerfile,.dockerignore,init-db.sh}
if changed infra/dev/{compose.yml,pgadmin.py,db.dockerfile,init-db.sh,.dockerignore}; then
    echo "environment=dev-infra"
    release=true
else
    echo "environment=dev-release"
fi
echo "release=$release"
