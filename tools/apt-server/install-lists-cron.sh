#!/usr/bin/env bash
# Install the daily eblocker-lists refresh cron job (01:30, before the eBlocker
# appliance automatic update window 02:30-04:30).
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REFRESH="$SCRIPT_DIR/refresh-eblocker-lists.sh"
LOG="${EBLOCKER_LISTS_REFRESH_LOG:-/var/log/eblocker-lists-refresh.log}"
CRON_FILE=/etc/cron.d/eblocker-lists-refresh

[[ -x "$REFRESH" ]] || { echo "missing executable $REFRESH" >&2; exit 1; }
cat > "$CRON_FILE" <<EOF
# Refresh the eblocker-lists package with current upstream lists and publish it
# to the local signed APT repository. Runs daily before the eBlocker appliance
# automatic update window (default 02:30-04:30).
SHELL=/bin/sh
PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
30 1 * * * root $REFRESH >> $LOG 2>&1
EOF
chmod 0644 "$CRON_FILE"
echo "installed $CRON_FILE -> $LOG"
cat "$CRON_FILE"
