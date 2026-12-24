#!/usr/bin/env bash
# The only writable checkout in the release pipeline. Never run app code here.
set -euo pipefail
[[ $GITHUB_REF == refs/heads/dev && $(git rev-parse HEAD) == "$GITHUB_SHA" ]]
for digest in "$BACKEND" "$WEB" "$POSTGRES"; do
    [[ $digest =~ ^sha256:[0-9a-f]{64}$ ]] || { echo 'Missing image digest' >&2; exit 1; }
done
head=$(git ls-remote --exit-code origin refs/heads/dev)
if [[ ${head%%[[:space:]]*} != "$GITHUB_SHA" ]]; then
    echo "Superseded by another dev commit, skipping release."
    exit 0
fi
cat > infra/dev/release.env <<EOF
DEV_SHA=$GITHUB_SHA
BACKEND_DIGEST=$BACKEND
WEB_DIGEST=$WEB
POSTGRES_DIGEST=$POSTGRES
EOF

# Only public deployment inputs, without source history or any host env files.
export GIT_INDEX_FILE="$RUNNER_TEMP/release-index"
git read-tree --empty
git add -f -- infra/dev/{compose.yml,pgadmin.py,release.env}
release=$(git -c user.name='github-actions[bot]' -c user.email='41898282+github-actions[bot]@users.noreply.github.com' \
    commit-tree "$(git write-tree)" ${PARENT:+-p "$PARENT"} -m "dev $GITHUB_SHA")
# Fast-forward only. A competing writer cannot be overwritten.
git push --no-follow-tags origin "$release:refs/heads/release/dev"
echo "Released $GITHUB_SHA as $release" >> "$GITHUB_STEP_SUMMARY"
