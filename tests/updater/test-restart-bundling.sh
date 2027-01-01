#!/usr/bin/env bash
# Deterministic tests for issue #80 restart bundling, reboot gating and drain:
# - maintainer script staging helpers and guarded restart calls
# - controlled restart ordering/drain/fail-safe behaviour
# - reboot need classification, pending-state coalescing
# - gated reboot quiet wait/manual override/timeout/failure/flag handling
# - recovery path forced reboot with active marker cleanup
set -euo pipefail

root=$(cd "$(dirname "$0")/../.." && pwd)
temp=$(mktemp -d)
trap 'rm -rf -- "$temp"' EXIT
cd "$temp"

fail() {
    printf 'FAIL: %s\n' "$*" >&2
    exit 1
}

pass() {
    printf 'PASS: %s\n' "$*"
}

BASH=$(command -v bash)
reboot_script="$root/eblocker-icapserver/src/main/package/bin/eblocker-reboot.sh"
restart_script="$root/eblocker-icapserver/src/main/package/bin/updater-restart-services.sh"
common_lib="$root/eblocker-icapserver/src/main/package/bin/updater-common.sh"
recovery_script="$root/eblocker-icapserver/src/main/package/bin/recover-eblocker-updates.sh"

for script in "$reboot_script" "$restart_script" "$common_lib" "$recovery_script"; do
    [[ -f "$script" ]] || fail "missing $script"
done
bash -n "$common_lib" "$reboot_script" "$restart_script" "$recovery_script"
pass "helper and updater scripts pass bash -n"

# --- 1. Maintainer scripts: staging helpers and guarded restarts -----------
postinsts=(
    "$root/eblocker-icapserver/src/deb/control/postinst"
    "$root/eblocker-baseconfig/src/deb/control/postinst"
    "$root/eblocker-certificate-validator/src/deb/control/postinst"
    "$root/subprojects/eblocker-squid/debian/eblocker-squid.postinst"
)
for postinst in "${postinsts[@]}"; do
    sh -n "$postinst" || fail "postinst syntax error: $postinst"
    grep -Fq '# BEGIN updater restart staging helpers' "$postinst" \
        || fail "$postinst lacks updater restart staging helpers"
    if grep -Fq 'touch /run/reboot-required' "$postinst"; then
        fail "$postinst still touches /run/reboot-required for eBlocker package updates"
    fi
    sed -n '/^# BEGIN updater restart staging helpers/,/^# END updater restart staging helpers/p' "$postinst" > helpers.sh
    sh -n helpers.sh || fail "helper syntax error from $postinst"
    rm -f restart-needed running-marker automatic-marker
    out=$(EBLOCKER_UPDATER_RUNNING_MARKER="$PWD/running-marker" \
        EBLOCKER_UPDATER_AUTOMATIC_MARKER="$PWD/automatic-marker" \
        EBLOCKER_UPDATER_RESTART_NEEDED="$PWD/restart-needed" \
        sh -c '. ./helpers.sh; if updater_active; then echo active; else echo inactive; fi')
    [[ "$out" == inactive ]] || fail "$postinst reported active without marker/env"
    : > running-marker
    out=$(EBLOCKER_UPDATER_RUNNING_MARKER="$PWD/running-marker" \
        EBLOCKER_UPDATER_AUTOMATIC_MARKER="$PWD/automatic-marker" \
        EBLOCKER_UPDATER_RESTART_NEEDED="$PWD/restart-needed" \
        sh -c '. ./helpers.sh; updater_active; stage_restart icapserver; stage_restart icapserver.service; stage_restart squid.service; stage_restart eblocker-quic-proxy.path; stage_restart unknown-unit; stage_restart "bad;unit"')
    [[ "$(cat restart-needed)" == $'icapserver\nsquid\neblocker-quic-proxy.path' ]] \
        || fail "$postinst staged unexpected names: $(tr '\n' ' ' < restart-needed)"
    [[ "$(stat -c %a restart-needed)" == 600 ]] || fail "$postinst staging file mode is not 600"
    out=$(EBLOCKER_UPDATER_RUNNING=1 EBLOCKER_UPDATER_RESTART_NEEDED="$PWD/restart-needed" \
        sh -c '. ./helpers.sh; stage_restart certvalidator')
    grep -Fxq certvalidator restart-needed || fail "$postinst env marker did not stage token"
    rm -f restart-needed running-marker automatic-marker
done
grep -Fq 'stage_restart icapserver' "$root/eblocker-icapserver/src/deb/control/postinst" \
    || fail "icapserver postinst does not stage icapserver"
grep -Fq 'stage_restart eblocker-tls-forwarder' "$root/eblocker-icapserver/src/deb/control/postinst" \
    || fail "icapserver postinst does not stage tls-forwarder"
grep -Fq 'stage_restart eblocker-quic-proxy' "$root/eblocker-icapserver/src/deb/control/postinst" \
    || fail "icapserver postinst does not stage quic-proxy"
grep -Fq 'stage_restart eblocker-quic-proxy.path' "$root/eblocker-icapserver/src/deb/control/postinst" \
    || fail "icapserver postinst does not stage quic-proxy.path"
grep -Fq 'stage_restart certvalidator' "$root/eblocker-icapserver/src/deb/control/postinst" \
    || fail "icapserver postinst does not stage certvalidator"
grep -Fq 'stage_restart squid' "$root/eblocker-baseconfig/src/deb/control/postinst" \
    || fail "baseconfig postinst does not stage squid"
grep -Fq 'stage_restart icapserver' "$root/eblocker-baseconfig/src/deb/control/postinst" \
    || fail "baseconfig postinst does not stage icapserver"
grep -Fq 'stage_restart squid' "$root/subprojects/eblocker-squid/debian/eblocker-squid.postinst" \
    || fail "eblocker-squid postinst does not stage squid"
grep -Fq 'stage_restart certvalidator' "$root/eblocker-certificate-validator/src/deb/control/postinst" \
    || fail "certvalidator postinst does not stage certvalidator"
for postinst in "${postinsts[@]}"; do
    grep -Fq 'systemctl daemon-reload' "$postinst" || fail "$postinst skips daemon-reload"
    while IFS= read -r line_no; do
        if ! sed -n "$((line_no - 5)),$((line_no - 1))p" "$postinst" | grep -Eq '(else|elif)'; then
            fail "$postinst has unguarded service restart at line $line_no"
        fi
    done < <(grep -nE 'systemctl (restart|try-restart) |deb-systemd-invoke restart squid\.service' "$postinst" | cut -d: -f1)
done
for prerm in "$root/eblocker-icapserver/src/deb/control/prerm" \
    "$root/eblocker-baseconfig/src/deb/control/prerm" \
    "$root/eblocker-certificate-validator/src/deb/control/prerm"; do
    sh -n "$prerm" || fail "prerm syntax error: $prerm"
    if grep -Eq 'systemctl (restart|try-restart)' "$prerm"; then
        fail "$prerm restarts services during upgrade"
    fi
done
pass "postinst staging helpers skip restarts and dedupe/sanitize staged units"

# --- 2. Controlled restart ordering and drain ------------------------------
fakebin="$temp/fakebin"
mkdir -p "$fakebin"
cat > "$fakebin/systemctl" <<'EOF'
#!/bin/sh
printf '%s\n' "$*" >> "${FAKE_SYSTEMCTL_LOG:?}"
case "$1" in
    is-active)
        unit=$3
        case " ${FAKE_ACTIVE_UNITS:-} " in
            *" $unit "*) exit 0 ;;
            *) exit 1 ;;
        esac
        ;;
    stop)
        unit=$2
        if [ "${FAKE_STOP_FAIL_UNIT:-}" = "$unit" ]; then
            exit 1
        fi
        if [ "${FAKE_STOP_SLEEP_UNIT:-}" = "$unit" ]; then
            exec sleep "${FAKE_STOP_SLEEP:-2}"
        fi
        exit 0
        ;;
    start|try-restart)
        exit 0
        ;;
    reboot)
        exit "${FAKE_REBOOT_RC:-0}"
        ;;
esac
exit 0
EOF
chmod +x "$fakebin/systemctl"

restart_env() {
    local log=$1
    shift
    env EBLOCKER_UPDATER_PATH="$fakebin:/usr/bin:/bin" \
        EBLOCKER_UPDATER_RESTART_NEEDED="$PWD/restart-needed" \
        EBLOCKER_UPDATER_DRAIN_STATE_FILE="$PWD/drain-state" \
        EBLOCKER_UPDATE_DRAIN_SECONDS="${DRAIN_SECONDS:-5}" \
        EBLOCKER_UPDATE_SETTINGS_FILE="$PWD/no-settings" \
        FAKE_SYSTEMCTL_LOG="$log" \
        "$@"
}

rm -f systemctl.log restart-needed drain-state
printf '%s\n' squid icapserver certvalidator eblocker-tls-forwarder eblocker-quic-proxy eblocker-quic-proxy.path > restart-needed
restart_env "$PWD/systemctl.log" FAKE_ACTIVE_UNITS="squid.service eblocker-tls-forwarder eblocker-quic-proxy" \
    bash "$restart_script" > restart-output.log 2>&1
actions=$(grep -v '^is-active' systemctl.log)
expected=$'stop squid.service\nstop eblocker-quic-proxy\nstop eblocker-tls-forwarder\ntry-restart icapserver\ntry-restart certvalidator\nstart eblocker-tls-forwarder\nstart eblocker-quic-proxy\ntry-restart eblocker-quic-proxy.path\nstart squid'
[[ "$actions" == "$expected" ]] || fail "unexpected controlled restart order:
$actions"
[[ ! -e restart-needed ]] || fail "staged restart file not removed"
grep -Fq 'state=idle' drain-state || fail "drain state not reset to idle"
grep -Fq 'Update: draining connections before service restart' restart-output.log \
    || fail "restart output missing drain log"
grep -Fq 'Update: staged service restarts complete' restart-output.log \
    || fail "restart output missing completion log"

rm -f systemctl.log restart-needed drain-state
printf '%s\n' icapserver > restart-needed
restart_env "$PWD/systemctl.log" FAKE_ACTIVE_UNITS="squid.service eblocker-tls-forwarder eblocker-quic-proxy" \
    bash "$restart_script" > restart-output.log 2>&1
actions=$(grep -v '^is-active' systemctl.log)
expected=$'stop squid.service\nstop eblocker-quic-proxy\nstop eblocker-tls-forwarder\ntry-restart icapserver\nstart eblocker-tls-forwarder\nstart eblocker-quic-proxy\nstart squid'
[[ "$actions" == "$expected" ]] || fail "icapserver-only restart drained/restarted wrong units:
$actions"

rm -f systemctl.log restart-needed drain-state
printf '%s\n' eblocker-quic-proxy.path > restart-needed
restart_env "$PWD/systemctl.log" FAKE_ACTIVE_UNITS="squid.service" \
    bash "$restart_script" > restart-output.log 2>&1
actions=$(grep -v '^is-active' systemctl.log)
[[ "$actions" == "try-restart eblocker-quic-proxy.path" ]] \
    || fail "path-only restart must not drain frontends: $actions"

rm -f systemctl.log restart-needed drain-state
restart_env "$PWD/systemctl.log" FAKE_ACTIVE_UNITS="squid.service" \
    bash "$restart_script" > restart-output.log 2>&1
grep -Fq 'no staged service restarts' restart-output.log \
    || fail "missing no-staged-restarts log"
[[ ! -s systemctl.log ]] || fail "no staged restart must not call systemctl"

rm -f systemctl.log restart-needed drain-state
printf '%s\n' icapserver > restart-needed
restart_env "$PWD/systemctl.log" FAKE_ACTIVE_UNITS="squid.service icapserver" \
    FAKE_STOP_FAIL_UNIT="squid.service" bash "$restart_script" > restart-output.log 2>&1 \
    || fail "restart script must continue after drain failure"
grep -Fq 'timed out or failed; continuing' restart-output.log \
    || fail "missing drain failure warning"
grep -Fxq 'try-restart icapserver' systemctl.log || fail "restart after drain failure missing"

rm -f systemctl.log restart-needed drain-state
printf '%s\n' icapserver > restart-needed
start_epoch=$(date +%s)
restart_env "$PWD/systemctl.log" FAKE_ACTIVE_UNITS="squid.service" EBLOCKER_UPDATE_DRAIN_SECONDS=1 \
    FAKE_STOP_SLEEP_UNIT="squid.service" FAKE_STOP_SLEEP=5 bash "$restart_script" > restart-output.log 2>&1 \
    || fail "restart script must continue after drain timeout"
elapsed=$(( $(date +%s) - start_epoch ))
(( elapsed < 4 )) || fail "drain timeout not bounded (elapsed ${elapsed}s)"
grep -Fq 'timed out or failed; continuing' restart-output.log \
    || fail "missing drain timeout warning"

nobin="$temp/nobin"
mkdir -p "$nobin"
for cmd in dirname wc id chmod chown mv rm mkdir; do
    ln -s "$(command -v "$cmd")" "$nobin/$cmd"
done
rm -f restart-needed drain-state systemctl.log
printf '%s\n' icapserver > restart-needed
env EBLOCKER_UPDATER_PATH="$nobin" \
    EBLOCKER_UPDATER_RESTART_NEEDED="$PWD/restart-needed" \
    EBLOCKER_UPDATER_DRAIN_STATE_FILE="$PWD/drain-state" \
    EBLOCKER_UPDATE_SETTINGS_FILE="$PWD/no-settings" \
    PATH="$nobin" "$BASH" "$restart_script" > restart-no-systemctl.log 2>&1 \
    || fail "restart script failed without systemctl"
grep -Fq 'systemctl unavailable; skipping connection drain' restart-no-systemctl.log \
    || fail "missing systemctl drain fallback log"
grep -Fq 'systemctl unavailable; cannot restart icapserver' restart-no-systemctl.log \
    || fail "missing systemctl restart fallback log"
[[ ! -e restart-needed ]] || fail "no-systemctl restart did not clear staged file"
pass "controlled restart drains in order, restarts staged units and is bounded/fail-safe"

# --- 3. Reboot-need classification and pending coalescing ------------------
cat > run-lib <<'EOF'
set -eu
source "$1"
shift
"$@"
EOF
lib() {
    bash run-lib "$common_lib" "$@"
}
rm -f reboot-required reboot-required.pkgs reboot-pending restart-needed drain-state
export EBLOCKER_REBOOT_FLAG="$PWD/reboot-required"
export EBLOCKER_REBOOT_PKGS="$PWD/reboot-required.pkgs"
export EBLOCKER_UPDATER_REBOOT_PENDING_FILE="$PWD/reboot-pending"
export EBLOCKER_UPDATER_RESTART_NEEDED="$PWD/restart-needed"
export EBLOCKER_UPDATER_DRAIN_STATE_FILE="$PWD/drain-state"
plan_eblocker=$'Inst eblocker-icapserver (2) [amd64]\nInst eblocker-ui (2) [all]\nInst eblocker-lists (1) [all]\nInst libexpat1 (2) [amd64]\n'
[[ -z "$(lib classify_reboot_reasons "$plan_eblocker")" ]] \
    || fail "pure eBlocker/list/library update was classified as reboot-required"
plan_base=$'Inst linux-image-amd64 (6.1) [amd64]\nInst libc6 (2.36) [amd64]\nInst systemd (252) [amd64]\nInst openssh-server (9) [amd64]\n'
reasons=$(lib classify_reboot_reasons "$plan_base" | sort -u | tr '\n' ',')
reasons=${reasons%,}
[[ "$reasons" == "libc6,linux-image-amd64,systemd" ]] \
    || fail "unexpected base-OS reboot classification: $reasons"
touch reboot-required
printf 'libc6\nsystemd\n../evil\nbad;token\n' > reboot-required.pkgs
reasons=$(lib classify_reboot_reasons "" | sort -u | tr '\n' ',')
reasons=${reasons%,}
[[ "$reasons" == "libc6,package-requested,systemd" ]] \
    || fail "package-contract reboot reasons unexpected: $reasons"
rm -f reboot-required.pkgs
rm -f reboot-required reboot-pending
out=$(bash -c '
source "$1"
date() { echo 1000; }
mark_reboot_pending "libc6" 1 >/dev/null
date() { echo 2000; }
mark_reboot_pending "systemd,libc6" 1
' -- "$common_lib")
[[ "$out" == "libc6,systemd" ]] || fail "coalesced reasons wrong: $out"
grep -Fxq 'requestedAt=1000' reboot-pending || fail "requestedAt was not preserved"
grep -Fxq 'automatic=1' reboot-pending || fail "automatic flag wrong"
[[ "$(stat -c %a reboot-pending)" == 644 ]] || fail "pending state mode is not 644"
out=$(bash -c '
source "$1"
date() { echo 3000; }
update_reboot_pending_state waiting 4010
mark_reboot_pending "udev" 0
' -- "$common_lib")
grep -Fxq 'automatic=0' reboot-pending || fail "manual pending flag was not preserved"
grep -Fxq 'scheduledAt=4010' reboot-pending || fail "scheduledAt was not preserved"
grep -Fxq 'state=waiting' reboot-pending || fail "waiting state was not preserved"
grep -Fxq 'reason=libc6,systemd,udev' reboot-pending || fail "merged reason missing"
printf '%s\n' eblocker-quic-proxy.path > restart-needed
if lib has_core_staged_restart restart-needed; then fail "path-only staged token counted as core"; fi
printf '%s\n' squid >> restart-needed
lib has_core_staged_restart restart-needed || fail "squid staged token not counted as core"
rm -f restart-needed reboot-pending
[[ "$(bash -c 'source "$1"; env_uint_max EBLOCKER_UPDATE_DRAIN_SECONDS 15 300' -- "$common_lib")" == 15 ]]
[[ "$(EBLOCKER_UPDATE_DRAIN_SECONDS=0 bash -c 'source "$1"; env_uint_max EBLOCKER_UPDATE_DRAIN_SECONDS 15 300' -- "$common_lib")" == 15 ]]
[[ "$(EBLOCKER_UPDATE_DRAIN_SECONDS=301 bash -c 'source "$1"; env_uint_max EBLOCKER_UPDATE_DRAIN_SECONDS 15 300' -- "$common_lib")" == 15 ]]
[[ "$(EBLOCKER_UPDATE_DRAIN_SECONDS=300 bash -c 'source "$1"; env_uint_max EBLOCKER_UPDATE_DRAIN_SECONDS 15 300' -- "$common_lib")" == 300 ]]
pass "reboot classification, coalescing, staging core check and drain bounds"

# --- 4. Gated reboot behaviour ---------------------------------------------
cat > run-reboot <<'EOF'
#!/bin/bash
set -u
source "$1"
fake_now=0
fake_epoch=${FAKE_EPOCH:-1000}
now_seconds() { echo "$fake_now"; }
date() { echo "$fake_epoch"; }
sleep() {
    local next=$((fake_now + $1))
    if [[ "${REBOOT_PREEMPT:-0}" == 1 && $next -ge 10 ]]; then
        fake_now=10
        : > "$EBLOCKER_UPDATE_NOW_MARKER"
        return 0
    fi
    fake_now=$next
}
sync() { :; }
network_rx_bytes() {
    case "${NET_MODE:-idle}" in
        busy) echo $((fake_now * 100000)) ;;
        missing) return 1 ;;
        late-missing)
            if (( fake_now == 0 )); then echo 0; else return 1; fi
            ;;
        *) echo 0 ;;
    esac
}
main
EOF
chmod +x run-reboot

reset_reboot_state() {
    rm -f reboot-pending reboot-required reboot-required.pkgs drain-state systemctl.log now-marker reboot.lock recovery-marker
}

run_reboot_case() {
    local name=$1
    shift
    env EBLOCKER_UPDATER_PATH="$fakebin:/usr/bin:/bin" \
        EBLOCKER_UPDATER_REBOOT_PENDING_FILE="$PWD/reboot-pending" \
        EBLOCKER_REBOOT_FLAG="$PWD/reboot-required" \
        EBLOCKER_REBOOT_PKGS="$PWD/reboot-required.pkgs" \
        EBLOCKER_UPDATER_DRAIN_STATE_FILE="$PWD/drain-state" \
        EBLOCKER_UPDATER_RESTART_NEEDED="$PWD/restart-needed" \
        EBLOCKER_UPDATER_REBOOT_LOCK="$PWD/reboot.lock" \
        EBLOCKER_UPDATE_NOW_MARKER="$PWD/now-marker" \
        EBLOCKER_UPDATE_SETTINGS_FILE="$PWD/no-settings" \
        EBLOCKER_UPDATE_DRAIN_SECONDS=2 \
        FAKE_SYSTEMCTL_LOG="$PWD/systemctl.log" \
        "$@" bash run-reboot "$reboot_script" > "reboot-$name.log" 2>&1
}

write_pending() {
    local automatic=$1 reason=$2 scheduled=${3:-}
    reset_reboot_state
    printf 'pending=1\nreason=%s\nrequestedAt=900\nautomatic=%s\nstate=pending\nscheduledAt=%s\n' \
        "$reason" "$automatic" "$scheduled" > reboot-pending
}

write_pending 1 libc6
run_reboot_case idle NET_MODE=idle EBLOCKER_QUIET_UPDATE_WINDOW=30 EBLOCKER_QUIET_UPDATE_MAX_WAIT=60 EBLOCKER_QUIET_UPDATE_INTERVAL=5 FAKE_ACTIVE_UNITS="squid.service eblocker-tls-forwarder eblocker-quic-proxy"
grep -Fq 'Update: reboot pending: reason=libc6 latest-after=60s' reboot-idle.log \
    || fail "reboot pending announcement missing"
grep -Fq 'network quiet, proceeding after 30 seconds' reboot-idle.log \
    || fail "reboot did not wait for quiet window"
[[ ! -e reboot-pending ]] || fail "successful reboot did not clear pending state"
grep -Fq 'state=idle' drain-state || fail "drain state not reset after reboot"
actions=$(grep -v '^is-active' systemctl.log)
[[ "$actions" == $'stop squid.service\nstop eblocker-quic-proxy\nstop eblocker-tls-forwarder\nreboot' ]] \
    || fail "unexpected reboot drain order: $actions"

write_pending 1 libc6
run_reboot_case busy NET_MODE=busy EBLOCKER_QUIET_UPDATE_WINDOW=30 EBLOCKER_QUIET_UPDATE_MAX_WAIT=10 EBLOCKER_QUIET_UPDATE_INTERVAL=5
grep -Fq 'deferring automatic reboot for up to 10 seconds' reboot-busy.log \
    || fail "reboot deferral log missing"
grep -Fq 'deferral limit reached, proceeding with automatic reboot after 10 seconds' reboot-busy.log \
    || fail "reboot max wait log missing"
[[ ! -e reboot-pending ]] || fail "busy reboot max wait did not clear pending"

write_pending 0 libc6
run_reboot_case manual NET_MODE=busy EBLOCKER_QUIET_UPDATE_WINDOW=30 EBLOCKER_QUIET_UPDATE_MAX_WAIT=900 EBLOCKER_QUIET_UPDATE_INTERVAL=5
grep -Fq 'manual update, skipping reboot quiet-network deferral' reboot-manual.log \
    || fail "manual pending reboot was deferred"
if grep -Fq 'waiting for quiet network' reboot-manual.log; then
    fail "manual pending reboot entered quiet wait"
fi

write_pending 1 libc6
run_reboot_case preempt NET_MODE=busy REBOOT_PREEMPT=1 EBLOCKER_QUIET_UPDATE_WINDOW=30 EBLOCKER_QUIET_UPDATE_MAX_WAIT=900 EBLOCKER_QUIET_UPDATE_INTERVAL=5
grep -Fq 'manual update requested, proceeding after 10 seconds' reboot-preempt.log \
    || fail "manual preemption wait log missing"
grep -Fq 'Update: manual update requested, proceeding with reboot' reboot-preempt.log \
    || fail "manual preemption gate log missing"
[[ ! -e now-marker ]] || fail "manual preemption marker left behind"

write_pending 1 libc6
run_reboot_case missing NET_MODE=missing EBLOCKER_QUIET_UPDATE_WINDOW=30 EBLOCKER_QUIET_UPDATE_MAX_WAIT=60 EBLOCKER_QUIET_UPDATE_INTERVAL=5
grep -Fq 'traffic counters unavailable, proceeding' reboot-missing.log \
    || fail "missing counters did not proceed with reboot"

write_pending 1 libc6
run_reboot_case disabled NET_MODE=busy EBLOCKER_QUIET_UPDATE=0 EBLOCKER_QUIET_UPDATE_WINDOW=30 EBLOCKER_QUIET_UPDATE_MAX_WAIT=900 EBLOCKER_QUIET_UPDATE_INTERVAL=5
grep -Fq 'Update: quiet-network deferral disabled' reboot-disabled.log \
    || fail "disabled quiet deferral not logged for reboot"

write_pending 1 libc6
touch reboot-required
if run_reboot_case fails NET_MODE=idle FAKE_REBOOT_RC=1 FAKE_EPOCH=1000 EBLOCKER_QUIET_UPDATE_WINDOW=5 EBLOCKER_QUIET_UPDATE_MAX_WAIT=20 EBLOCKER_QUIET_UPDATE_INTERVAL=5; then
    fail "expected reboot command failure"
fi
grep -Fq 'reboot command failed; keeping reboot pending' reboot-fails.log \
    || fail "reboot failure log missing"
[[ -e reboot-pending && -e reboot-required ]] || fail "reboot failure cleared flags"
grep -Fxq 'state=pending' reboot-pending || fail "reboot failure state wrong"
grep -Fxq 'scheduledAt=1020' reboot-pending || fail "scheduledAt not persisted on reboot failure"

write_pending 1 libc6
touch reboot-required
printf 'systemd\n' > reboot-required.pkgs
run_reboot_case coalesce NET_MODE=idle EBLOCKER_QUIET_UPDATE_WINDOW=5 EBLOCKER_QUIET_UPDATE_MAX_WAIT=20 EBLOCKER_QUIET_UPDATE_INTERVAL=5
grep -Fq 'reason=libc6,package-requested,systemd' reboot-coalesce.log \
    || fail "flag and pending reasons not coalesced"
[[ ! -e reboot-pending && ! -e reboot-required && ! -e reboot-required.pkgs ]] \
    || fail "successful reboot did not clear all reboot flags"

reset_reboot_state
touch reboot-required
run_reboot_case flagonly NET_MODE=idle EBLOCKER_QUIET_UPDATE_WINDOW=5 EBLOCKER_QUIET_UPDATE_MAX_WAIT=20 EBLOCKER_QUIET_UPDATE_INTERVAL=5
grep -Fq 'Update: reboot pending: reason=package-requested' reboot-flagonly.log \
    || fail "flag-only reboot did not import package-requested reason"
[[ ! -e reboot-required ]] || fail "flag-only reboot did not clear reboot-required"

write_pending 0 libc6
start_epoch=$(date +%s)
run_reboot_case drain-timeout NET_MODE=idle EBLOCKER_QUIET_UPDATE=0 EBLOCKER_UPDATE_DRAIN_SECONDS=1 FAKE_ACTIVE_UNITS="squid.service" FAKE_STOP_SLEEP_UNIT="squid.service" FAKE_STOP_SLEEP=3
elapsed=$(( $(date +%s) - start_epoch ))
(( elapsed < 4 )) || fail "reboot drain timeout not bounded (${elapsed}s)"
grep -Fq 'timed out or failed; continuing' reboot-drain-timeout.log \
    || fail "reboot drain timeout warning missing"

reset_reboot_state
run_reboot_case none NET_MODE=idle
grep -Fq 'no reboot pending' reboot-none.log || fail "no-pending gate output missing"
[[ ! -s systemctl.log ]] || fail "no-pending gate called systemctl"
pass "gated reboot quiet wait/announcement/manual override/timeout/failure/coalescing"

# --- 5. Recovery path: staged marker during dpkg, forced reboot ------------
recovery_test="$temp/recover-test.sh"
sed \
    -e "s#export PATH=/usr/sbin:/usr/bin:/sbin:/bin#export PATH=\"$fakebin:/usr/bin:/bin\"#" \
    -e "s#RUNNING_MARKER=/run/eblocker-updater-running#RUNNING_MARKER=$temp/recovery-marker#" \
    -e "s#/var/log/eblocker/install-eblocker-updates.errors.log#$temp/recovery-errors.log#" \
    "$recovery_script" > "$recovery_test"
cat > "$fakebin/dpkg" <<EOF
#!/bin/sh
printf '%s\\n' "\$*" >> "$temp/dpkg.log"
if [ -e "$temp/recovery-marker" ]; then echo marker-present >> "$temp/dpkg.log"; fi
exit "\${FAKE_DPKG_RC:-0}"
EOF
chmod +x "$fakebin/dpkg"
cat > "$fakebin/sync" <<'EOF'
#!/bin/sh
exit 0
EOF
chmod +x "$fakebin/sync"
rm -f dpkg.log systemctl.log recovery-marker recovery-errors.log
if ! env FAKE_SYSTEMCTL_LOG="$PWD/systemctl.log" FAKE_ACTIVE_UNITS="" FAKE_DPKG_RC=0 \
    bash "$recovery_test" > recovery.log 2>&1; then
    fail "recovery script failed"
fi
grep -Fq -- '--force-confold --force-confdef --configure -a' dpkg.log \
    || fail "recovery did not run dpkg configure repair"
grep -Fq 'marker-present' dpkg.log \
    || fail "recovery did not mark updater active during dpkg configure"
[[ ! -e recovery-marker ]] || fail "recovery left running marker behind"
grep -Fxq 'reboot' systemctl.log || fail "recovery did not force reboot"
rm -f dpkg.log systemctl.log recovery-marker
if env FAKE_SYSTEMCTL_LOG="$PWD/systemctl.log" FAKE_ACTIVE_UNITS="" FAKE_DPKG_RC=1 \
    bash "$recovery_test" > recovery-fail.log 2>&1; then
    fail "recovery should fail when dpkg configure fails"
fi
[[ ! -e recovery-marker ]] || fail "failed recovery left running marker behind"
if [ -f systemctl.log ] && grep -Fxq 'reboot' systemctl.log; then
    fail "failed recovery still rebooted"
fi
pass "recovery marks updater active, cleans marker and forces reboot"

printf 'all restart-bundling tests passed\n'
