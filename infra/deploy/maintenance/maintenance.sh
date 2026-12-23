#!/bin/sh
# Runs inside Periphery. Only root can write to this VM's persistent directory.
set -eu

fail() {
    echo "$*" >&2
    exit 1
}

[ "$#" -eq 2 ] || fail "Expected dev|prod maintenance-on|maintenance-off|maintenance-status"
case "$1" in dev|prod) ;; *) fail "Unknown environment" ;; esac
case "$2" in maintenance-on|maintenance-off|maintenance-status) ;; *) fail "Unknown operation" ;; esac

[ "$(id -u)" = 0 ] || fail "Administrative access required"
cd /var/lib/project-maintenance
exec 9<environment
flock -n 9 || fail "Cannot lock maintenance state"
read -r environment <&9
[ "$environment" = "$1" ] || fail "Wrong target VM"

# An atomic rename changes the mode. Never initialise or repair state on a run.
[ ! -L on ] && [ ! -L off ] || fail "Unexpected symlink"
if [ -f off ] && [ ! -e on ]; then
    state=off
elif [ -f on ] && [ ! -e off ]; then
    state=on
else
    fail "Missing or inconsistent maintenance state"
fi

requested=${2#maintenance-}
if [ "$requested" != status ] && [ "$requested" != "$state" ]; then
    mv "$state" "$requested"
    state=$requested
fi
printf '%s maintenance=%s\n' "$environment" "$state"
