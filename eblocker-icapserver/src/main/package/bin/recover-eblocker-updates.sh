#!/bin/bash
#
# Copyright 2024 eBlocker Open Source UG (haftungsbeschraenkt)
#
# Licensed under the EUPL, Version 1.2 or - as soon they will be
# approved by the European Commission - subsequent versions of the EUPL
# (the "License"); You may not use this work except in compliance with
# the License. You may obtain a copy of the License at:
#
#   https://joinup.ec.europa.eu/page/eupl-text-11-12
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" basis,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
# implied. See the License for the specific language governing
# permissions and limitations under the License.
#

ERROR_TAG="eBlocker_Update_Recovery_Error"

# Minimal path needed for apt-get
export PATH=/usr/sbin:/usr/bin:/sbin:/bin

# We have no terminal
export DEBIAN_FRONTEND=noninteractive

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=updater-common.sh
# shellcheck disable=SC1091
source "$SCRIPT_DIR/updater-common.sh"

# Recovery runs dpkg and requests an immediate reboot, so it must not race a
# pending/active reboot gate (quiet wait, drain or reboot) or another updater
# run. Fail closed here as a second line of defense behind the API check.
reboot_gate_pending_or_active() {
    local pending flag lock
    pending=$(reboot_pending_file)
    flag=$(reboot_flag_file)
    lock="${EBLOCKER_UPDATER_REBOOT_LOCK:-/run/eblocker-updater-reboot.lock}"
    if [[ -e "$pending" || -e "$flag" ]]; then
        return 0
    fi
    if command -v systemctl >/dev/null 2>&1 && systemctl is-active --quiet eblocker-reboot.service; then
        return 0
    fi
    if [[ -e "$lock" && ! -L "$lock" ]] && command -v flock >/dev/null 2>&1; then
        if ! flock -n "$lock" true 2>/dev/null; then
            return 0
        fi
    fi
    return 1
}

if reboot_gate_pending_or_active; then
    echo "$ERROR_TAG: Reboot gate pending or active; refusing update recovery." >&2
    exit 1
fi
if updater_active_live; then
    echo "$ERROR_TAG: Updater already active; refusing update recovery." >&2
    exit 1
fi

# Mark the updater as active while dpkg reconfigures packages so maintainer
# scripts stage restarts instead of interrupting services mid-repair. The
# gated reboot drains connections in order afterwards.
RUNNING_MARKER="${EBLOCKER_UPDATE_RUNNING_MARKER:-/run/eblocker-updater-running}"
cleanup_running_marker() {
    rm -f "$RUNNING_MARKER"
}
on_signal() {
    cleanup_running_marker
    exit "$1"
}
trap cleanup_running_marker EXIT
trap 'on_signal 143' TERM
trap 'on_signal 130' INT
trap 'on_signal 129' HUP
rm -f "$RUNNING_MARKER"
if ( umask 077; printf '%s\n' "$$" > "$RUNNING_MARKER" ) 2>/dev/null; then
    chmod 0600 "$RUNNING_MARKER" 2>/dev/null || true
fi

echo "Attempting update recovery"
date

dpkg --force-confold --force-confdef --configure -a || {
    echo "$ERROR_TAG: Running 'dpkg --configure -a' failed." >&2
    exit 1
}

# Recovery seems to have been successful, remove update error log:
log_dir=$(updater_log_dir)
rm -f "$log_dir/install-eblocker-updates.errors.log"
rm -f "$RUNNING_MARKER"

# A reboot ensures that all services (which might have been re-configured) are
# restarted. Route it through the gated manual reboot path (automatic=0 skips
# the quiet wait) so Squid/QUIC/TLS are drained in order and a failed reboot
# leaves the pending flags intact for retry.
if ! mark_reboot_pending "update-recovery" 0 >/dev/null 2>&1; then
    echo "$ERROR_TAG: Could not record pending recovery reboot." >&2
    exit 1
fi
sync
REBOOT_SCRIPT="${EBLOCKER_REBOOT_SCRIPT:-$SCRIPT_DIR/eblocker-reboot.sh}"
if [[ ! -x "$REBOOT_SCRIPT" ]]; then
    echo "$ERROR_TAG: Reboot gate script unavailable: $REBOOT_SCRIPT" >&2
    exit 1
fi
if ! "$REBOOT_SCRIPT"; then
    echo "$ERROR_TAG: Gated recovery reboot failed; reboot remains pending." >&2
    exit 1
fi
