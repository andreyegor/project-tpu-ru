#!/bin/bash
# Run on prod. A .sha256 file commits a backup, a .sent file records dev's receipt.
set -euo pipefail
export LC_ALL=C
umask 077

dir=/var/backups/project-prod-postgres
cd -P -- "$dir"
[[ $PWD == "$dir" && -O . && $(stat -c %a -- .) == 700 ]] || exit 1
exec 9<.
flock -n 9
[[ ${DEV_BACKUP_HOST:?} =~ ^[a-zA-Z0-9][a-zA-Z0-9.-]*$ ]] || exit 1
ssh_opts=(
    -T -F /dev/null -i /etc/project-prod/backup_ed25519
    -o BatchMode=yes -o IdentitiesOnly=yes -o IdentityAgent=none
    -o StrictHostKeyChecking=yes -o UpdateHostKeys=no
    -o UserKnownHostsFile=/etc/project-prod/backup_known_hosts
    -o GlobalKnownHostsFile=/dev/null
    -o ConnectTimeout=15 -o ServerAliveInterval=30 -o ServerAliveCountMax=3
)

cutoff=$(( $(date +%s) - 7 * 86400 ))
failed=0
shopt -s nullglob
for checksum in mydb-*.tgz.age.sha256; do
    file=${checksum%.sha256}
    sent=$file.sent
    if [[ ! $file =~ ^mydb-[0-9]{8}T[0-9]{6}Z\.tgz\.age$ ||
          ! -f $file || -L $file || ! -s $file || ! -f $checksum || -L $checksum ||
          -L $sent || ( -e $sent && ! -f $sent ) ]]; then
        echo 'Invalid backup entry' >&2
        failed=1
        continue
    fi
    actual=$(sha256sum -- "$file")
    digest=${actual%% *}
    if [[ $(<"$checksum") != "$actual" ]]; then
        echo "$file: local checksum mismatch" >&2
        failed=1
        continue
    fi
    if [[ ! -f $sent || $(<"$sent") != "$digest" ]]; then
        # Send two validated literals to the forced command on dev.
        # shellcheck disable=SC2029
        if ! reply=$(ssh "${ssh_opts[@]}" "project-backup@$DEV_BACKUP_HOST" \
                "store $file $digest" < "$file") || [[ $reply != "stored $digest" ]]; then
            echo "$file: receipt missing, will retry" >&2
            failed=1
            continue
        fi
        tmp=$(mktemp .receipt.XXXXXXXX)
        trap 'rm -f -- "$tmp"' EXIT
        printf '%s\n' "$digest" > "$tmp"
        mv -T -- "$tmp" "$sent"
        trap - EXIT
        echo "$file: confirmed"
    fi
    created=$(stat -c %Y -- "$file")
    if (( created < cutoff )); then
        rm -- "$checksum" "$file" "$sent"
    fi
done
exit "$failed"
