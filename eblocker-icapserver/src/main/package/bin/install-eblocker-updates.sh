#!/bin/bash
#
# Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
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

ERROR_TAG="eBlocker_Update_Error"

# Minimal path needed for apt-get
export PATH=/usr/sbin:/usr/bin:/sbin:/bin

# We have no terminal
export DEBIAN_FRONTEND=noninteractive

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=updater-common.sh
# shellcheck disable=SC1091
source "$SCRIPT_DIR/updater-common.sh"
# The systemd unit uses append: so ExecStopPost does not truncate the logs on
# service stop; truncate them once here before the first log line to keep one
# bounded run per log.
truncate_updater_logs
init_quiet_update_settings

# For diagnostics report:
echo "Starting eBlocker updates at: $(date)"

# Change file permission if running on Debian Stretch and above.
# Local-mode installations do not need licence certificate files; missing or
# unreadable files must not make updates fail.
if id -u _apt > /dev/null 2>&1; then
    for license_file in /opt/eblocker-icap/keys/license.cert /opt/eblocker-icap/keys/license.key; do
        if [ -f "$license_file" ]; then
            chown _apt "$license_file" 2>/dev/null || true
        fi
    done
fi

# Abort if the simulation itself fails. Never install a plan removing core packages.
CHECK_CMD='apt-get -y --just-print dist-upgrade'
check_plan() {
    plan=$($CHECK_CMD) || {
        echo "$ERROR_TAG: Could not simulate dist-upgrade" >&2
        exit 1
    }
    if printf '%s\n' "$plan" | grep -E '^Remv\s+(eblocker-icapserver|eblocker-ui)' >/dev/null; then
        echo "$ERROR_TAG: Refusing removal of core packages" >&2
        echo "Output of '$CHECK_CMD':" >&2
        printf '%s\n' "$plan" >&2
        exit 1
    fi
}

# Consume the automatic-update marker before any apt operation (including
# apt-get update and the plan simulation), so failed runs never leave it
# behind; only automatic starts are deferred.
AUTOMATIC_UPDATE=0
AUTOMATIC_UPDATE_MARKER="${EBLOCKER_UPDATE_AUTOMATIC_MARKER:-/run/eblocker-updater-automatic}"
if [[ -e "$AUTOMATIC_UPDATE_MARKER" ]]; then
    AUTOMATIC_UPDATE=1
    rm -f "$AUTOMATIC_UPDATE_MARKER"
fi
# Clear a stale manual-preemption marker on startup; updates-start sets it
# while an automatic wait is already running.
IMMEDIATE_UPDATE_MARKER="${EBLOCKER_UPDATE_NOW_MARKER:-/run/eblocker-updater-now}"
rm -f "$IMMEDIATE_UPDATE_MARKER"
MANUAL_PREEMPTED=0

# Mark the updater as active for maintainer scripts (postinst/prerm) so they
# stage restarts instead of restarting services mid-installation.
RUNNING_MARKER=$(running_marker_file)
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

apt-get -y update || {
    echo "$ERROR_TAG: Could not run apt-get update" >&2
    exit 1
}

check_plan
PLAN_BEFORE_WAIT=$plan

needs_install=0
needs_wait=0
if grep -Eq '^(Inst|Remv) ' <<< "$plan"; then
    needs_install=1
    if grep -E '^(Inst|Remv) ' <<< "$plan" | grep -qvE '^Inst eblocker-lists(:[^ ]+)? '; then
        needs_wait=1
    fi
fi

# Download package files before waiting for a quiet installation window:
# download traffic is neither avoided nor deferred, and only installation and
# restarts are postponed. A failed download aborts without installing.
if (( needs_install )); then
    apt-get -y --download-only dist-upgrade || {
        echo "$ERROR_TAG: Could not download packages for dist-upgrade" >&2
        exit 1
    }
fi

# Only automatic (timer-triggered) updates are deferred; manual UI/API updates
# run immediately. Administrators may disable or tune the deferral via the
# admin console API or /etc/default/eblocker-updater. Do not hold an apt lock
# during the wait.
if (( needs_wait )); then
    if [[ "$QUIET_UPDATE_ENABLED" != 1 ]]; then
        echo "Update: quiet-network deferral disabled"
    elif (( AUTOMATIC_UPDATE )); then
        wait_for_quiet_network "$QUIET_UPDATE_MAX_WAIT" "$QUIET_UPDATE_WINDOW" "$QUIET_UPDATE_INTERVAL" "$QUIET_UPDATE_THRESHOLD_BYTES" || exit 1
        check_plan
        if [[ "$plan" != "$PLAN_BEFORE_WAIT" ]]; then
            echo "Update: package plan changed while waiting, downloading updated packages"
            apt-get -y --download-only dist-upgrade || {
                echo "$ERROR_TAG: Could not download packages for dist-upgrade" >&2
                exit 1
            }
            check_plan
        fi
    else
        echo "Update: manual update, skipping quiet-network deferral"
    fi
fi

# Perform the upgrade from packages downloaded above. There is no terminal:
# never prompt for conffiles (e.g. initramfs.conf during base-OS upgrades);
# keep the existing config. --no-download avoids fetching packages during the
# installation phase after the quiet wait.
apt-get -y --no-download \
    -o Dpkg::Options::=--force-confdef \
    -o Dpkg::Options::=--force-confold \
    dist-upgrade || {
    echo "$ERROR_TAG: Could not run apt-get dist-upgrade" >&2
    exit 1
}

# Bundled post-install phase: classify reboot need, then either let the gated
# reboot unit handle the (deferred) reboot or run one controlled drain and
# restart of staged services.
restart_file=$(restart_needed_file)
reasons=$(classify_reboot_reasons "$plan" | sort -u | tr '\n' ',')
reasons=${reasons%,}
if [[ -n "$reasons" ]]; then
    auto_flag=$AUTOMATIC_UPDATE
    if (( MANUAL_PREEMPTED )); then
        auto_flag=0
    fi
    merged_reasons=$(mark_reboot_pending "$reasons" "$auto_flag" 2>/dev/null) || merged_reasons=$reasons
    flag_file=$(reboot_flag_file)
    mkdir -p "$(dirname "$flag_file")" 2>/dev/null || true
    touch "$flag_file" 2>/dev/null || true
    write_drain_state idle none
    echo "Update: reboot pending: reason=${merged_reasons:-package-requested} (automatic=$auto_flag)"
    if [[ -s "$restart_file" ]]; then
        echo "Update: deferring staged service restarts until reboot"
    fi
else
    echo "Update: no reboot required"
    if [[ -s "$restart_file" ]]; then
        if has_core_staged_restart "$restart_file"; then
            write_drain_state waiting restart
            if [[ "$QUIET_UPDATE_ENABLED" != 1 ]]; then
                echo "Update: quiet-network deferral disabled"
            elif (( AUTOMATIC_UPDATE )) && (( ! MANUAL_PREEMPTED )); then
                wait_for_quiet_network "$QUIET_UPDATE_MAX_WAIT" "$QUIET_UPDATE_WINDOW" "$QUIET_UPDATE_INTERVAL" "$QUIET_UPDATE_THRESHOLD_BYTES" "automatic service restart" || \
                    echo "Update: quiet-network wait interrupted, proceeding with service restart"
            elif (( MANUAL_PREEMPTED )); then
                echo "Update: manual update requested, skipping quiet-network deferral for service restart"
            else
                echo "Update: manual update, skipping quiet-network deferral for service restart"
            fi
        fi
        restart_script="${EBLOCKER_UPDATER_RESTART_SCRIPT:-/opt/eblocker-icap/bin/updater-restart-services.sh}"
        if [[ -x "$restart_script" ]]; then
            "$restart_script" || echo "Update: staged service restart script failed"
        else
            echo "Update: staged service restart script unavailable"
        fi
    else
        echo "Update: no staged service restarts"
    fi
fi

apt-get clean
sync
