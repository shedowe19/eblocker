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

# For diagnostics report:
echo "Starting eBlocker updates at: $(date)"

# Minimal path needed for apt-get
export PATH=/usr/sbin:/usr/bin:/sbin:/bin

# We have no terminal
export DEBIAN_FRONTEND=noninteractive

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

# Count aggregate receive traffic of physical network interfaces, including
# downloads forwarded to LAN clients. Loopback and common virtual interfaces
# (bridges, containers, tunnels, VPNs) are excluded to avoid double counting.
# No addresses, destinations or packet contents are stored.
network_rx_bytes() {
    local netdev="${EBLOCKER_UPDATE_NETDEV_FILE:-/proc/net/dev}"
    awk '
        function is_virtual(name) {
            return name ~ /^(lo|veth|docker|br-|tun|tap|wg|tailscale|virbr|cni|flannel|kube|podman|dummy|zt)/
        }
        NR > 2 {
            iface = $1
            sub(/:$/, "", iface)
            if (is_virtual(iface)) next
            if ($2 ~ /^[0-9]+$/) {
                sum += $2
                found = 1
            }
        }
        END {
            if (!found) exit 1
            printf "%.0f\n", sum
        }
    ' "$netdev"
}

# Parse a plain decimal integer in 1..86400. Leading zeros are stripped
# before arithmetic so absurdly long values cannot wrap. Returns 1 on invalid.
bounded_uint() {
    local value=$1
    if [[ ! "$value" =~ ^[0-9]+$ ]]; then
        return 1
    fi
    value=${value#"${value%%[!0]*}"}
    if [[ -z "$value" || ${#value} -gt 5 ]]; then
        return 1
    fi
    value=$((10#$value))
    if (( value < 1 || value > 86400 )); then
        return 1
    fi
    echo "$value"
}

# Read a positive integer environment setting (1..86400), falling back to the
# default on invalid, zero or oversized input.
env_uint() {
    local name=$1
    local default=$2
    local value=${!name:-$default}
    local parsed
    if parsed=$(bounded_uint "$value"); then
        echo "$parsed"
    else
        echo "$default"
    fi
}

# Monotonic seconds source; tests override this for deterministic timing.
now_seconds() {
    echo "$SECONDS"
}

# Quiet-network deferral configuration. Defaults come from environment
# variables loaded by eblocker-updater.service from the dpkg conffile
# /etc/default/eblocker-updater; a backend-written settings file may override
# them at run time (see apply_managed_quiet_settings below). All numeric
# values are bounded to 1..86400 and fall back to the defaults on invalid
# input.
SETTINGS_FILE="${EBLOCKER_UPDATE_SETTINGS_FILE:-/opt/eblocker-icap/updater/settings.conf}"
QUIET_UPDATE_ENABLED="${EBLOCKER_QUIET_UPDATE:-1}"
QUIET_UPDATE_MAX_WAIT=$(env_uint EBLOCKER_QUIET_UPDATE_MAX_WAIT 900)
QUIET_UPDATE_WINDOW=$(env_uint EBLOCKER_QUIET_UPDATE_WINDOW 30)
QUIET_UPDATE_INTERVAL=$(env_uint EBLOCKER_QUIET_UPDATE_INTERVAL 5)
QUIET_UPDATE_THRESHOLD_KIB=$(env_uint EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB 8)
QUIET_UPDATE_THRESHOLD_BYTES=$((QUIET_UPDATE_THRESHOLD_KIB * 1024))

# Apply settings persisted by the admin console without sourcing or eval'ing
# the file: only whitelisted keys with bounded integers are accepted, and the
# file must be a small regular file (not a symlink). Malformed or unreadable
# files are ignored so /etc/default values or built-in defaults stay active.
apply_managed_quiet_settings() {
    local file=$SETTINGS_FILE
    local line key value parsed size
    if [[ ! -f "$file" || -L "$file" || ! -r "$file" ]]; then
        return 0
    fi
    size=$(wc -c < "$file" 2>/dev/null || echo 0)
    if [[ ! "$size" =~ ^[0-9]+$ ]] || (( size > 4096 )); then
        return 0
    fi
    while IFS= read -r line || [[ -n "$line" ]]; do
        line=${line%$'\r'}
        [[ "$line" =~ ^[[:space:]]*(#|$) ]] && continue
        [[ "$line" == *=* ]] || continue
        key=${line%%=*}
        value=${line#*=}
        key=${key//[[:space:]]/}
        value=${value//[[:space:]]/}
        case "$key" in
            EBLOCKER_QUIET_UPDATE)
                if [[ "$value" == 0 || "$value" == 1 ]]; then
                    QUIET_UPDATE_ENABLED=$value
                fi
                ;;
            EBLOCKER_QUIET_UPDATE_MAX_WAIT)
                if parsed=$(bounded_uint "$value"); then
                    QUIET_UPDATE_MAX_WAIT=$parsed
                fi
                ;;
            EBLOCKER_QUIET_UPDATE_WINDOW)
                if parsed=$(bounded_uint "$value"); then
                    QUIET_UPDATE_WINDOW=$parsed
                fi
                ;;
            EBLOCKER_QUIET_UPDATE_INTERVAL)
                if parsed=$(bounded_uint "$value"); then
                    QUIET_UPDATE_INTERVAL=$parsed
                fi
                ;;
            EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB)
                if parsed=$(bounded_uint "$value"); then
                    QUIET_UPDATE_THRESHOLD_KIB=$parsed
                fi
                ;;
        esac
    done < "$file"
    QUIET_UPDATE_THRESHOLD_BYTES=$((QUIET_UPDATE_THRESHOLD_KIB * 1024))
}
apply_managed_quiet_settings

# Arguments: maximum delay, required quiet period, sample period (seconds), bytes/s.
wait_for_quiet_network() {
    local limit=$1 quiet=$2 interval=$3 threshold=$4
    local start last idle_since before after now delay elapsed busy=0
    local now_marker="${EBLOCKER_UPDATE_NOW_MARKER:-/run/eblocker-updater-now}"
    start=$(now_seconds)
    last=$start
    idle_since=$start
    before=$(network_rx_bytes) || { echo "Update: traffic counters unavailable, proceeding"; return 0; }
    while :; do
        if [[ -e "$now_marker" ]]; then
            rm -f "$now_marker"
            now=$(now_seconds)
            echo "Update: waiting for quiet network: manual update requested, proceeding after $((now - start)) seconds"
            return 0
        fi
        now=$(now_seconds)
        if (( now - start >= limit )); then break; fi
        delay=$((limit - (now - start)))
        if (( delay > interval )); then delay=$interval; fi
        if (( delay <= 0 )); then break; fi
        sleep "$delay" || return 1
        now=$(now_seconds)
        if [[ -e "$now_marker" ]]; then
            rm -f "$now_marker"
            echo "Update: waiting for quiet network: manual update requested, proceeding after $((now - start)) seconds"
            return 0
        fi
        after=$(network_rx_bytes) || { echo "Update: traffic counters unavailable, proceeding"; return 0; }
        elapsed=$((now - last))
        if (( elapsed < 1 )); then elapsed=1; fi
        if (( after < before || after - before >= threshold * elapsed )); then
            idle_since=$now
            if (( ! busy )); then
                echo "Update: waiting for quiet network: active traffic, deferring automatic installation for up to $limit seconds"
                busy=1
            fi
        elif (( now - idle_since >= quiet )); then
            echo "Update: waiting for quiet network: network quiet, proceeding after $((now - start)) seconds"
            return 0
        fi
        before=$after
        last=$now
    done
    echo "Update: waiting for quiet network: deferral limit reached, proceeding after $((now - start)) seconds"
    return 0
}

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

apt-get clean
sync
