#!/usr/bin/env bash
set -euo pipefail

tools="$RUNNER_TEMP/image-scan"
if [[ ! -x "$tools/gitleaks" ]]; then
  mkdir -p "$tools"
  (
    cd "$tools"
    curl -fsSL --retry 3 -o gitleaks.tgz https://github.com/gitleaks/gitleaks/releases/download/v8.30.1/gitleaks_8.30.1_linux_x64.tar.gz
    echo '551f6fc83ea457d62a0d98237cbad105af8d557003051f41f3e7ca7b3f2470eb  gitleaks.tgz' | sha256sum --check
    tar -xzf gitleaks.tgz gitleaks
  )
fi
PATH="$tools:$PATH" python3 -I -B "$(dirname "$0")/scan.py" "$@"
