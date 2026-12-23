#!/usr/bin/env bash
# Runs on prod only. This directory is never a source for transfer.sh.
set -euo pipefail
umask 077
: "${AGE_RECIPIENT:?Set AGE_RECIPIENT in /etc/project-prod/backup.env}"
src=/srv/project-prod/uploads
dest=/var/backups/project-prod-uploads
[[ -d $src && $(realpath -e "$src") == "$src" && $(stat -c %u "$src") == 10001 ]]
[[ $(realpath -m "$dest") == "$dest" ]]
install -d -m 0700 "$dest"
cd -P "$dest"
[[ $PWD == "$dest" && -O . ]]
exec 9<.
flock -n 9

name="uploads-$(date -u +%Y%m%dT%H%M%SZ).tgz.age"
[[ ! -e $name && ! -e $name.sha256 ]]
work=$(mktemp -d "$dest/.working.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
trap 'exit 1' HUP INT TERM
# LocalFileStorage writes a flat directory of regular files.
unexpected=$(find "$src" -mindepth 1 \( ! -type f -o -links +1 \) -print -quit)
[[ -z $unexpected ]] || { echo "Unexpected entry in uploads" >&2; exit 1; }
tar -C "$src" --one-file-system -czf "$work/uploads.tgz" .
tar -C "$src" -dzf "$work/uploads.tgz"
age -r "$AGE_RECIPIENT" -o "$work/$name" "$work/uploads.tgz"
(cd "$work" && sha256sum "$name" > "$name.sha256")
mv "$work/$name" .
mv "$work/$name.sha256" .

cutoff=$(( $(date +%s) - 7 * 86400 ))
for old in uploads-*.tgz.age; do
    [[ $old != "$name" && $old =~ ^uploads-[0-9]{8}T[0-9]{6}Z\.tgz\.age$ &&
       -f $old && ! -L $old && -f $old.sha256 && ! -L $old.sha256 ]] || continue
    created=$(stat -c %Y -- "$old")
    if (( created < cutoff )); then
        rm -- "$old.sha256" "$old"
    fi
done
printf '%s\n' "$dest/$name"
