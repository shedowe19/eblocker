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

apt-get -y update || {
    echo "$ERROR_TAG: Could not run apt-get update" >&2
    exit 1
}

# Count aggregate receive traffic, including downloads forwarded to LAN clients.
# No addresses, destinations or packet contents are stored.
network_rx_bytes() {
    awk 'NR > 2 && $1 != "lo:" && $2 ~ /^[0-9]+$/ { sum += $2; found = 1 }
         END { if (!found) exit 1; printf "%.0f\n", sum }' /proc/net/dev
}

# Arguments: maximum delay, required quiet period, sample period (seconds), bytes/s.
wait_for_quiet_network() {
    local limit=$1 quiet=$2 interval=$3 threshold=$4
    local start=$SECONDS last=$SECONDS idle_since=$SECONDS before after now delay elapsed busy=0
    before=$(network_rx_bytes) || { echo "Update: traffic counters unavailable, proceeding"; return 0; }
    while (( SECONDS - start < limit )); do
        delay=$((limit - SECONDS + start))
        if (( delay > interval )); then delay=$interval; fi
        if (( delay <= 0 )); then break; fi
        sleep "$delay" || return 1
        after=$(network_rx_bytes) || { echo "Update: traffic counters unavailable, proceeding"; return 0; }
        now=$SECONDS
        elapsed=$((now - last))
        if (( elapsed < 1 )); then elapsed=1; fi
        if (( after < before || after - before >= threshold * elapsed )); then
            idle_since=$now
            if (( ! busy )); then
                echo "Update: active traffic, deferring installation for at most $limit seconds"
                busy=1
            fi
        elif (( now - idle_since >= quiet )); then
            echo "Update: network quiet, proceeding after $((now - start)) seconds"
            return 0
        fi
        before=$after
        last=$now
    done
    echo "Update: deferral limit reached, proceeding after $((SECONDS - start)) seconds"
    return 0
}

# Abort if the simulation itself fails. Never install a plan removing core packages.
CHECK_CMD='apt-get -y --just-print dist-upgrade'
check_plan() {
    plan=$($CHECK_CMD) || {
        echo "$ERROR_TAG: Could not simulate dist-upgrade" >&2
        exit 1
    }
    if printf '%s\n' "$plan" | grep -E '^Remv\s+(eblocker-icapserver|eblocker-ui)'; then
        echo "$ERROR_TAG: Refusing removal of core packages" >&2
        exit 1
    fi
}

check_plan
# No waiting for list-only upgrades. Administrators may opt out via the
# systemd service environment. Do not hold an apt lock during the wait.
if [[ "${EBLOCKER_QUIET_UPDATE:-1}" == 1 ]] &&
    grep -Eq '^(Inst|Remv) ' <<< "$plan" &&
    grep -E '^(Inst|Remv) ' <<< "$plan" | grep -qvE '^Inst eblocker-lists(:[^ ]+)? '; then
    wait_for_quiet_network 900 30 5 32768 || exit 1
    check_plan
fi

# Perform the upgrade. There is no terminal: never prompt for conffiles
# (e.g. initramfs.conf during base-OS upgrades); keep the existing config.
apt-get -y \
    -o Dpkg::Options::=--force-confdef \
    -o Dpkg::Options::=--force-confold \
    dist-upgrade || {
    echo "$ERROR_TAG: Could not run apt-get dist-upgrade" >&2
    exit 1
}

apt-get clean
sync
