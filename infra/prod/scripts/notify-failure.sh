#!/bin/bash
set -euo pipefail
export LC_ALL=C
recipient=${ALERT_EMAIL:-root}
[[ $recipient == root || $recipient =~ ^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+$ ]] || exit 1
/usr/sbin/sendmail -oi -t <<EOF
To: $recipient
Subject: [project-prod] Backup or delivery failed

Check both production backups (database and uploads) and the dev receipt
for the database. Uploads stay on production.
On prod run: journalctl -u project-prod-backup.service --since today
EOF
