#!/bin/bash
# Forced command on dev. Never evaluate SSH_ORIGINAL_COMMAND.
set -euo pipefail
export LC_ALL=C
umask 077

dir=/srv/backups/project-prod-postgres
cd -P -- "$dir"
[[ $PWD == "$dir" && -O . && $(stat -c %a -- .) == 700 ]] || exit 1
name='mydb-[0-9]{8}T[0-9]{6}Z\.tgz\.age'
request="^store ($name) ([0-9a-f]{64})$"
[[ ${SSH_ORIGINAL_COMMAND:-} =~ $request ]] || exit 1
file=${BASH_REMATCH[1]}
digest=${BASH_REMATCH[2]}

exec 9<.
flock -w 60 9
tmp=$(mktemp -d .incoming.XXXXXXXX)
trap 'rm -f -- "$tmp/$file" "$tmp/$file.sha256"; rmdir -- "$tmp"' EXIT
cat > "$tmp/$file"
[[ -s $tmp/$file && $(sha256sum -- "$tmp/$file") == "$digest  $tmp/$file" ]] || exit 1
printf '%s  %s\n' "$digest" "$file" > "$tmp/$file.sha256"

# Hard links publish complete files without replacing a previous delivery.
# A retry after a broken SSH connection must match the original bytes.
publish() {
    if [[ -e $2 || -L $2 ]]; then
        [[ -f $2 && ! -L $2 ]] && cmp -s -- "$1" "$2"
    else
        ln -T -- "$1" "$2"
    fi
}
publish "$tmp/$file" "$file"
publish "$tmp/$file.sha256" "$file.sha256"

cutoff=$(( $(date +%s) - 30 * 86400 ))
shopt -s nullglob
for old in mydb-*.tgz.age; do
    [[ $old != "$file" && $old =~ ^$name$ && -f $old && ! -L $old &&
       -f $old.sha256 && ! -L $old.sha256 ]] || continue
    received=$(stat -c %Y -- "$old")
    if (( received < cutoff )); then
        rm -- "$old.sha256" "$old"
    fi
done
printf 'stored %s\n' "$digest"
