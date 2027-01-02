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
live_pid=""
trap 'if [ -n "$live_pid" ]; then kill "$live_pid" 2>/dev/null || true; wait "$live_pid" 2>/dev/null || true; fi; rm -rf -- "$temp"' EXIT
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
live_script="$temp/install-eblocker-updates.sh"
printf '#!/bin/bash\nsleep 60\n' > "$live_script"
chmod +x "$live_script"
bash "$live_script" &
live_pid=$!

for postinst in "${postinsts[@]}"; do
    sh -n "$postinst" || fail "postinst syntax error: $postinst"
    grep -Fq '# BEGIN updater restart staging helpers' "$postinst" \
        || fail "$postinst lacks updater restart staging helpers"
    grep -Fq 'updater_marker_active' "$postinst" \
        || fail "$postinst lacks live marker validation"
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
    # Empty/legacy marker files are stale and ignored/removed for manual dpkg.
    : > running-marker
    chmod 600 running-marker
    out=$(EBLOCKER_UPDATER_RUNNING_MARKER="$PWD/running-marker" \
        EBLOCKER_UPDATER_AUTOMATIC_MARKER="$PWD/automatic-marker" \
        EBLOCKER_UPDATER_RESTART_NEEDED="$PWD/restart-needed" \
        sh -c '. ./helpers.sh; if updater_active; then echo active; else echo inactive; fi')
    [[ "$out" == inactive && ! -e running-marker ]] \
        || fail "$postinst treated an empty stale running marker as active or did not clean it"
    printf '99999999\n' > automatic-marker
    chmod 600 automatic-marker
    out=$(EBLOCKER_UPDATER_RUNNING_MARKER="$PWD/running-marker" \
        EBLOCKER_UPDATER_AUTOMATIC_MARKER="$PWD/automatic-marker" \
        EBLOCKER_UPDATER_RESTART_NEEDED="$PWD/restart-needed" \
        sh -c '. ./helpers.sh; if updater_active; then echo active; else echo inactive; fi')
    [[ "$out" == inactive && ! -e automatic-marker ]] \
        || fail "$postinst treated a dead automatic marker as active or did not clean it"
    # Live PID marker matching an updater script is active.
    printf '%s\n' "$live_pid" > running-marker
    chmod 600 running-marker
    out=$(EBLOCKER_UPDATER_RUNNING_MARKER="$PWD/running-marker" \
        EBLOCKER_UPDATER_AUTOMATIC_MARKER="$PWD/automatic-marker" \
        EBLOCKER_UPDATER_RESTART_NEEDED="$PWD/restart-needed" \
        sh -c '. ./helpers.sh; updater_active && echo active; stage_restart icapserver; stage_restart icapserver.service; stage_restart squid.service; stage_restart eblocker-quic-proxy.path; stage_restart unknown-unit; stage_restart "bad;unit"')
    [[ "$out" == active ]] || fail "$postinst did not accept live running marker"
    [[ "$(cat restart-needed)" == $'icapserver\nsquid\neblocker-quic-proxy.path' ]] \
        || fail "$postinst staged unexpected names: $(tr '\n' ' ' < restart-needed)"
    [[ "$(stat -c %a restart-needed)" == 600 ]] || fail "$postinst staging file mode is not 600"
    rm -f restart-needed running-marker
    out=$(EBLOCKER_UPDATER_RUNNING=1 EBLOCKER_UPDATER_RESTART_NEEDED="$PWD/restart-needed" \
        sh -c '. ./helpers.sh; updater_active && echo active; stage_restart certvalidator')
    [[ "$out" == active ]] || fail "$postinst env marker not active"
    grep -Fxq certvalidator restart-needed || fail "$postinst env marker did not stage token"
    rm -f restart-needed running-marker automatic-marker
done
kill "$live_pid" 2>/dev/null || true
wait "$live_pid" 2>/dev/null || true
live_pid=""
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
    if grep -Fq 'systemctl status eblocker-updater' "$postinst"; then
        fail "$postinst stages based on systemctl status (pre-#184 bootstrap would skip restart)"
    fi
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
no_block=0
if [ "$1" = "--no-block" ]; then
    no_block=1
    shift
fi
case "$1" in
    is-active)
        unit=$3
        if [ "$unit" = "eblocker-updater.service" ] && [ -n "${FAKE_UPDATER_ACTIVE_MARKER:-}" ] && [ -e "$FAKE_UPDATER_ACTIVE_MARKER" ]; then
            exit 0
        fi
        if [ "$unit" = "eblocker-updater.service" ] && [ -n "${FAKE_UPDATER_ACTIVE_ON_CALL:-}" ] && [ -n "${FAKE_UPDATER_ACTIVE_CALL_FILE:-}" ]; then
            call_count=0
            if [ -f "$FAKE_UPDATER_ACTIVE_CALL_FILE" ]; then
                call_count=$(cat "$FAKE_UPDATER_ACTIVE_CALL_FILE")
            fi
            call_count=$((call_count + 1))
            printf '%s\n' "$call_count" > "$FAKE_UPDATER_ACTIVE_CALL_FILE"
            if [ "$call_count" -ge "$FAKE_UPDATER_ACTIVE_ON_CALL" ]; then
                if [ -n "${FAKE_UPDATER_ACTIVE_TOUCH_FILE:-}" ]; then
                    : > "$FAKE_UPDATER_ACTIVE_TOUCH_FILE"
                fi
                exit 0
            fi
        fi
        case " ${FAKE_ACTIVE_UNITS:-} " in
            *" $unit "*) exit 0 ;;
            *) exit 1 ;;
        esac
        ;;
    stop)
        unit=$2
        if [ -n "${FAKE_STOP_TOUCH_FILE:-}" ]; then
            : > "$FAKE_STOP_TOUCH_FILE"
        fi
        if [ "${FAKE_STOP_FAIL_UNIT:-}" = "$unit" ]; then
            exit 1
        fi
        if [ "${FAKE_STOP_SLEEP_UNIT:-}" = "$unit" ]; then
            exec sleep "${FAKE_STOP_SLEEP:-2}"
        fi
        exit 0
        ;;
    start)
        if [ "$2" = "eblocker-reboot.service" ] && [ "$no_block" -ne 1 ]; then
            # Simulate the oneshot gate's long-running ExecStart.
            sleep 5
        fi
        exit 0
        ;;
    try-restart)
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
plan_multiarch=$'Inst libc6:amd64 (2.36) [amd64]\nInst linux-image-amd64:amd64 (6.1) [amd64]\nInst eblocker-icapserver:all (2) [all]\n'
reasons=$(lib classify_reboot_reasons "$plan_multiarch" | sort -u | tr '\n' ',')
reasons=${reasons%,}
[[ "$reasons" == "libc6,linux-image-amd64" ]] \
    || fail "multiarch reboot classification unexpected: $reasons"
touch reboot-required
printf 'libc6:amd64\nsystemd\n../evil\nbad;token\n' > reboot-required.pkgs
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
nobin_sleep="$temp/nobin-sleep"
mkdir -p "$nobin_sleep"
ln -s "$(command -v sleep)" "$nobin_sleep/sleep"
fallback_start=$(date +%s)
set +e
# shellcheck disable=SC2016
env PATH="$nobin_sleep" "$BASH" -c 'source "$1"; run_bounded 1 "$2" -c "trap \"\" TERM; sleep 5"' -- "$common_lib" "$BASH" >/dev/null 2>&1
fallback_rc=$?
set -e
fallback_elapsed=$(( $(date +%s) - fallback_start ))
[[ $fallback_rc -ne 0 ]] || fail "run_bounded fallback unexpectedly succeeded for killed child"
(( fallback_elapsed < 4 )) || fail "run_bounded TERM-ignoring fallback not bounded (${fallback_elapsed}s)"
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
        : > "$EBLOCKER_UPDATER_REBOOT_NOW_MARKER"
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
    rm -f reboot-pending reboot-required reboot-required.pkgs drain-state systemctl.log now-marker reboot-now-marker running-marker automatic-marker reboot.lock updater-active-marker updater-active-calls recovery-marker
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
        EBLOCKER_UPDATER_REBOOT_NOW_MARKER="$PWD/reboot-now-marker" \
        EBLOCKER_UPDATE_RUNNING_MARKER="$PWD/running-marker" \
        EBLOCKER_UPDATE_AUTOMATIC_MARKER="$PWD/automatic-marker" \
        EBLOCKER_UPDATE_SETTINGS_FILE="$PWD/no-settings" \
        EBLOCKER_UPDATE_DRAIN_SECONDS=2 \
        FAKE_SYSTEMCTL_LOG="$PWD/systemctl.log" \
        FAKE_UPDATER_ACTIVE_CALL_FILE="$PWD/updater-active-calls" \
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
[[ "$(stat -c %a reboot.lock)" == 600 ]] || fail "reboot gate lock mode is not 600"
if [[ "$(id -u)" == 0 ]] && command -v setpriv >/dev/null 2>&1; then
    if setpriv --reuid=65534 --regid=65534 --clear-groups flock -x "$PWD/reboot.lock" true >/dev/null 2>&1; then
        fail "unprivileged user could open/flock root-owned reboot lock"
    fi
fi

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
[[ ! -e reboot-now-marker ]] || fail "reboot preemption marker left behind"
[[ ! -e now-marker ]] || fail "install preemption marker unexpectedly created"

write_pending 1 libc6
run_reboot_case missing NET_MODE=missing EBLOCKER_QUIET_UPDATE_WINDOW=30 EBLOCKER_QUIET_UPDATE_MAX_WAIT=60 EBLOCKER_QUIET_UPDATE_INTERVAL=5
grep -Fq 'traffic counters unavailable, proceeding' reboot-missing.log \
    || fail "missing counters did not proceed with reboot"

write_pending 1 libc6
run_reboot_case disabled NET_MODE=busy EBLOCKER_QUIET_UPDATE=0 EBLOCKER_QUIET_UPDATE_WINDOW=30 EBLOCKER_QUIET_UPDATE_MAX_WAIT=900 EBLOCKER_QUIET_UPDATE_INTERVAL=5
grep -Fq 'Update: quiet-network deferral disabled' reboot-disabled.log \
    || fail "disabled quiet deferral not logged for reboot"

# Disabled-wait branch with updater becoming active after the pre-wait check:
# call 1 (pre-wait) sees the updater inactive, the disabled-wait branch runs,
# and call 2 (post-wait) sees it active and defers. The disabled branch's own
# marker rm is subsumed by the unconditional rm before the post-wait check in
# the same flow (no exit in between), so the stale marker assertion below
# checks cleanup while the branch itself is asserted via log and state.
write_pending 1 libc6
: > reboot-now-marker
if run_reboot_case disabled-updater-active NET_MODE=busy EBLOCKER_QUIET_UPDATE=0 FAKE_UPDATER_ACTIVE_ON_CALL=2 EBLOCKER_QUIET_UPDATE_WINDOW=30 EBLOCKER_QUIET_UPDATE_MAX_WAIT=900 EBLOCKER_QUIET_UPDATE_INTERVAL=5; then
    fail "reboot gate did not defer at post-wait after disabled wait while updater active"
fi
grep -Fq 'Update: quiet-network deferral disabled' reboot-disabled-updater-active.log \
    || fail "disabled-wait branch was not reached before updater became active"
grep -Fq 'reboot gate: updater active, deferring reboot' reboot-disabled-updater-active.log \
    || fail "post-wait updater-active deferral log missing after disabled wait"
if grep -Fq 'waiting for quiet network' reboot-disabled-updater-active.log; then
    fail "disabled-wait case entered quiet-network wait"
fi
if grep -Fq 'Update: draining connections before reboot' reboot-disabled-updater-active.log; then
    fail "disabled-wait updater-active case entered drain"
fi
grep -Fxq 'state=pending' reboot-pending \
    || fail "disabled-wait post-wait deferral state wrong"
grep -Fxq 'automatic=1' reboot-pending \
    || fail "disabled-wait post-wait deferral automatic flag lost"
grep -Fxq 'scheduledAt=1900' reboot-pending \
    || fail "disabled-wait post-wait deferral schedule wrong"
grep -Fxq 'state=idle' drain-state \
    || fail "disabled-wait post-wait deferral left drain state active"
[[ ! -e reboot-now-marker ]] || fail "disabled-wait deferral left stale reboot-now marker"
if grep -qE '^(stop|start|try-restart|reboot)' systemctl.log; then
    fail "disabled-wait post-wait deferral touched services"
fi

# Post-wait deferral marker cleanup: the unconditional rm before the post-wait
# check clears pre-existing markers, so create reboot-now-marker concurrently
# at the post-wait active check itself; only the post-wait deferral rm can
# clear it.
write_pending 0 libc6
: > reboot-now-marker
if run_reboot_case postwait-updater-active NET_MODE=idle FAKE_UPDATER_ACTIVE_ON_CALL=2 FAKE_UPDATER_ACTIVE_TOUCH_FILE="$PWD/reboot-now-marker"; then
    fail "reboot gate did not defer at post-wait check"
fi
grep -Fq 'manual update, skipping reboot quiet-network deferral' reboot-postwait-updater-active.log \
    || fail "manual deferral skip log missing before post-wait check"
grep -Fq 'reboot gate: updater active, deferring reboot' reboot-postwait-updater-active.log \
    || fail "post-wait updater-active deferral log missing"
if grep -Fq 'Update: draining connections before reboot' reboot-postwait-updater-active.log; then
    fail "post-wait updater-active case entered drain"
fi
[[ ! -e reboot-now-marker ]] || fail "post-wait deferral left concurrently created reboot-now marker"
grep -Fxq 'state=pending' reboot-pending || fail "post-wait deferral state wrong"
grep -Fxq 'automatic=0' reboot-pending || fail "post-wait deferral automatic flag lost"
grep -Fxq 'state=idle' drain-state || fail "post-wait deferral left drain state active"
if grep -qE '^(stop|start|try-restart|reboot)' systemctl.log; then
    fail "post-wait updater-active case touched services"
fi

write_pending 1 libc6
: > reboot-now-marker
if run_reboot_case prewait-updater-active NET_MODE=idle FAKE_ACTIVE_UNITS="eblocker-updater.service" EBLOCKER_QUIET_UPDATE_WINDOW=30 EBLOCKER_QUIET_UPDATE_MAX_WAIT=900 EBLOCKER_QUIET_UPDATE_INTERVAL=5; then
    fail "reboot gate did not defer before wait while updater active"
fi
grep -Fq 'reboot gate: updater active, deferring reboot' reboot-prewait-updater-active.log \
    || fail "pre-wait updater-active deferral log missing"
[[ ! -e reboot-now-marker ]] || fail "pre-wait deferral left stale reboot-now marker"

write_pending 1 libc6
: > reboot-now-marker
if run_reboot_case disabled-fail NET_MODE=idle EBLOCKER_QUIET_UPDATE=0 FAKE_REBOOT_RC=1 FAKE_EPOCH=1000 EBLOCKER_QUIET_UPDATE_WINDOW=30 EBLOCKER_QUIET_UPDATE_MAX_WAIT=900 EBLOCKER_QUIET_UPDATE_INTERVAL=5; then
    fail "expected disabled-wait reboot command failure"
fi
grep -Fq 'reboot command failed; keeping reboot pending' reboot-disabled-fail.log \
    || fail "disabled-wait reboot failure log missing"
[[ ! -e reboot-now-marker ]] || fail "disabled-wait reboot failure left stale reboot-now marker"

write_pending 1 libc6
touch reboot-required
if run_reboot_case fails NET_MODE=idle FAKE_REBOOT_RC=1 FAKE_EPOCH=1000 EBLOCKER_QUIET_UPDATE_WINDOW=5 EBLOCKER_QUIET_UPDATE_MAX_WAIT=20 EBLOCKER_QUIET_UPDATE_INTERVAL=5 FAKE_ACTIVE_UNITS="squid.service eblocker-tls-forwarder eblocker-quic-proxy"; then
    fail "expected reboot command failure"
fi
grep -Fq 'reboot command failed; keeping reboot pending' reboot-fails.log \
    || fail "reboot failure log missing"
[[ -e reboot-pending && -e reboot-required ]] || fail "reboot failure cleared flags"
grep -Fxq 'state=pending' reboot-pending || fail "reboot failure state wrong"
grep -Fxq 'scheduledAt=1020' reboot-pending || fail "scheduledAt not persisted on reboot failure"
actions=$(grep -v '^is-active' systemctl.log)
expected=$'stop squid.service\nstop eblocker-quic-proxy\nstop eblocker-tls-forwarder\nreboot\nstart eblocker-tls-forwarder\nstart eblocker-quic-proxy\nstart squid.service'
[[ "$actions" == "$expected" ]] || fail "reboot failure did not restore frontends:
$actions"
grep -Fq 'Update: restarting squid.service after aborted reboot' reboot-fails.log \
    || fail "reboot failure rollback log missing"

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

# F1 lock validation failures and valid concurrent holder
write_pending 0 libc6
printf '' > reboot.lock
chmod 644 reboot.lock
if run_reboot_case lock-mode NET_MODE=idle EBLOCKER_QUIET_UPDATE=0; then
    fail "reboot gate accepted mode-0644 lock"
fi
grep -Fq 'lock invalid mode (644)' reboot-lock-mode.log || fail "lock mode error log missing"
[[ -e reboot-pending ]] || fail "lock mode failure cleared pending"
[[ ! -s systemctl.log ]] || fail "lock mode failure still called systemctl"

write_pending 0 libc6
printf '' > real-lock
chmod 600 real-lock
ln -s real-lock reboot.lock
if run_reboot_case lock-symlink NET_MODE=idle EBLOCKER_QUIET_UPDATE=0; then
    fail "reboot gate accepted symlink lock"
fi
grep -Fq 'lock invalid (symlink)' reboot-lock-symlink.log || fail "lock symlink error log missing"
[[ -e reboot-pending ]] || fail "lock symlink failure cleared pending"

write_pending 0 libc6
touch reboot-required
printf '' > reboot.lock
chmod 600 reboot.lock
flock -x reboot.lock sleep 4 &
lock_holder=$!
sleep 0.3
if ! run_reboot_case lock-held NET_MODE=idle EBLOCKER_QUIET_UPDATE=0; then
    fail "concurrent valid lock holder should make gate exit success"
fi
grep -Fq 'Update: reboot gate already running' reboot-lock-held.log || fail "already-running log missing"
[[ -e reboot-pending && -e reboot-required ]] || fail "already-running gate cleared flags"
[[ ! -s systemctl.log ]] || fail "already-running gate called systemctl"
kill "$lock_holder" 2>/dev/null || true
wait "$lock_holder" 2>/dev/null || true

# F2: updater active before drain and becoming active during drain abort/rollback
write_pending 0 libc6
touch reboot-required
if run_reboot_case updater-active NET_MODE=idle EBLOCKER_QUIET_UPDATE=0 FAKE_ACTIVE_UNITS="eblocker-updater.service"; then
    fail "reboot gate did not defer while updater service active"
fi
grep -Fq 'reboot gate: updater active, deferring reboot' reboot-updater-active.log \
    || fail "updater-active deferral log missing"
[[ -e reboot-pending && -e reboot-required ]] || fail "updater-active deferral cleared flags"
if grep -qE '^(stop|start|try-restart|reboot)' systemctl.log; then
    fail "updater-active gate touched services"
fi

# Updater active during drain abort/rollback: the touch file is the reboot-now
# marker, created during drain (after the unconditional rm) and also making the
# fake updater active, so the abort path must clear this concurrent marker.
write_pending 0 libc6
touch reboot-required
if run_reboot_case abort-after-drain NET_MODE=idle EBLOCKER_QUIET_UPDATE=0 \
    FAKE_ACTIVE_UNITS="squid.service eblocker-tls-forwarder eblocker-quic-proxy" \
    FAKE_STOP_TOUCH_FILE="$PWD/reboot-now-marker" \
    FAKE_UPDATER_ACTIVE_MARKER="$PWD/reboot-now-marker"; then
    fail "reboot gate did not abort when updater became active during drain"
fi
grep -Fq 'aborting reboot and restoring frontends' reboot-abort-after-drain.log \
    || fail "abort-after-drain log missing"
actions=$(grep -v '^is-active' systemctl.log)
expected=$'stop squid.service\nstop eblocker-quic-proxy\nstop eblocker-tls-forwarder\nstart eblocker-tls-forwarder\nstart eblocker-quic-proxy\nstart squid.service'
[[ "$actions" == "$expected" ]] || fail "abort-after-drain rollback order wrong:
$actions"
[[ -e reboot-pending && -e reboot-required ]] || fail "abort-after-drain cleared flags"
if grep -qx 'reboot' systemctl.log; then fail "abort-after-drain still ran reboot"; fi
[[ ! -e reboot-now-marker ]] || fail "abort-after-drain left concurrently created reboot-now marker"

# F2: updates-start/automatic coordinators and separate reboot-now marker
start_script="$root/eblocker-icapserver/src/main/package/scripts/updates-start"
start_auto_script="$root/eblocker-icapserver/src/main/package/scripts/updates-start-automatic"
reset_coord() {
    rm -f reboot-pending reboot-required reboot-now-marker updater-now-marker automatic-marker running-marker systemctl.log
}
run_start() {
    local script=$1
    local label=$2
    env EBLOCKER_UPDATER_PATH="$fakebin:/usr/bin:/bin" \
        EBLOCKER_UPDATER_REBOOT_PENDING_FILE="$PWD/reboot-pending" \
        EBLOCKER_REBOOT_FLAG="$PWD/reboot-required" \
        EBLOCKER_UPDATER_REBOOT_NOW_MARKER="$PWD/reboot-now-marker" \
        EBLOCKER_UPDATE_NOW_MARKER="$PWD/updater-now-marker" \
        EBLOCKER_UPDATE_AUTOMATIC_MARKER="$PWD/automatic-marker" \
        EBLOCKER_UPDATE_RUNNING_MARKER="$PWD/running-marker" \
        FAKE_SYSTEMCTL_LOG="$PWD/systemctl.log" \
        "$BASH" "$script" > "coord-$(basename "$script")-$label.log" 2>&1
}
reset_coord
printf 'pending=1\nreason=libc6\nrequestedAt=900\nautomatic=1\nstate=waiting\nscheduledAt=1000\n' > reboot-pending
: > automatic-marker
start_ms=$(date +%s%3N)
run_start "$start_script" pending
elapsed_ms=$(( $(date +%s%3N) - start_ms ))
grep -Fxq -- '--no-block start eblocker-reboot.service' systemctl.log \
    || fail "updates-start pending did not start reboot gate non-blocking"
(( elapsed_ms < 3000 )) \
    || fail "updates-start pending blocked on reboot gate (${elapsed_ms}ms)"
if grep -Fxq 'start eblocker-updater.service' systemctl.log; then
    fail "updates-start pending started updater concurrently with reboot gate"
fi
[[ -e reboot-now-marker ]] || fail "updates-start pending did not touch reboot-now marker"
[[ ! -e updater-now-marker && ! -e automatic-marker ]] || fail "updates-start pending left marker state wrong"

reset_coord
run_start "$start_script" normal
grep -Fxq 'start eblocker-updater.service' systemctl.log || fail "normal updates-start lost updater start"
[[ -e updater-now-marker && ! -e reboot-now-marker ]] || fail "normal updates-start preemption marker wrong"

reset_coord
printf 'pending=1\nreason=libc6\nrequestedAt=900\nautomatic=1\nstate=waiting\nscheduledAt=1000\n' > reboot-pending
run_start "$start_auto_script" pending
if [ -s systemctl.log ]; then fail "updates-start-automatic started service while reboot pending"; fi
[[ ! -e automatic-marker && ! -e updater-now-marker ]] || fail "automatic skip changed marker state"

reset_coord
run_start "$start_auto_script" normal
grep -Fxq 'start eblocker-updater.service' systemctl.log || fail "normal updates-start-automatic lost start"
[[ -e automatic-marker ]] || fail "normal automatic start did not set automatic marker"
grep -Eq '^[0-9]+$' automatic-marker || fail "automatic marker does not contain PID"
[[ ! -e updater-now-marker ]] || fail "normal automatic start did not clear stale now marker"
pass "reboot gate lock validation, updater-active/rollback guards and start-script coordination"

# --- 5. Recovery path: staged marker during dpkg, gated drained reboot ------
recovery_test="$temp/recover-test.sh"
cp "$common_lib" "$temp/updater-common.sh"
cp "$reboot_script" "$temp/eblocker-reboot.sh"
chmod +x "$temp/eblocker-reboot.sh"
sed \
    -e "s#export PATH=/usr/sbin:/usr/bin:/sbin:/bin#export PATH=\"$fakebin:/usr/bin:/bin\"#" \
    "$recovery_script" > "$recovery_test"
cat > "$fakebin/dpkg" <<EOF
#!/bin/sh
printf '%s\\n' "\$*" >> "$temp/dpkg.log"
if [ -e "\$EBLOCKER_UPDATE_RUNNING_MARKER" ]; then
    echo marker-present >> "$temp/dpkg.log"
    if grep -Eq '^[0-9]+$' "\$EBLOCKER_UPDATE_RUNNING_MARKER"; then echo marker-pid >> "$temp/dpkg.log"; fi
fi
exit "\${FAKE_DPKG_RC:-0}"
EOF
chmod +x "$fakebin/dpkg"
cat > "$fakebin/sync" <<'EOF'
#!/bin/sh
exit 0
EOF
chmod +x "$fakebin/sync"
recovery_env() {
    local log=$1
    shift
    env EBLOCKER_UPDATER_PATH="$fakebin:/usr/bin:/bin" \
        EBLOCKER_UPDATER_REBOOT_PENDING_FILE="$temp/recovery-reboot-pending" \
        EBLOCKER_REBOOT_FLAG="$temp/recovery-reboot-required" \
        EBLOCKER_REBOOT_PKGS="$temp/recovery-reboot-required.pkgs" \
        EBLOCKER_UPDATER_REBOOT_LOCK="$temp/recovery-reboot.lock" \
        EBLOCKER_UPDATER_DRAIN_STATE_FILE="$temp/recovery-drain-state" \
        EBLOCKER_UPDATER_RESTART_NEEDED="$temp/recovery-restart-needed" \
        EBLOCKER_UPDATER_REBOOT_NOW_MARKER="$temp/recovery-reboot-now" \
        EBLOCKER_UPDATE_NOW_MARKER="$temp/recovery-now" \
        EBLOCKER_UPDATE_RUNNING_MARKER="$temp/recovery-marker" \
        EBLOCKER_UPDATE_AUTOMATIC_MARKER="$temp/recovery-automatic" \
        EBLOCKER_UPDATE_SETTINGS_FILE="$temp/no-settings" \
        EBLOCKER_UPDATER_LOG_DIR="$temp/recovery-logs" \
        FAKE_SYSTEMCTL_LOG="$log" \
        "$@"
}
rm -f dpkg.log systemctl.log recovery-marker \
    "$temp/recovery-logs/install-eblocker-updates.errors.log" \
    "$temp/recovery-reboot-pending" "$temp/recovery-reboot-required" \
    "$temp/recovery-reboot-required.pkgs" "$temp/recovery-reboot.lock" \
    "$temp/recovery-drain-state" "$temp/recovery-restart-needed" \
    "$temp/recovery-reboot-now" "$temp/recovery-now" "$temp/recovery-automatic"
mkdir -p "$temp/recovery-logs"
printf 'stale error log\n' > "$temp/recovery-logs/install-eblocker-updates.errors.log"
if ! recovery_env "$PWD/systemctl.log" FAKE_ACTIVE_UNITS="squid.service eblocker-quic-proxy eblocker-tls-forwarder" FAKE_DPKG_RC=0 \
    bash "$recovery_test" > recovery.log 2>&1; then
    fail "recovery script failed"
fi
grep -Fq -- '--force-confold --force-confdef --configure -a' dpkg.log \
    || fail "recovery did not run dpkg configure repair"
grep -Fq 'marker-present' dpkg.log \
    || fail "recovery did not mark updater active during dpkg configure"
grep -Fq 'marker-pid' dpkg.log || fail "recovery active marker lacks PID"
[[ ! -e recovery-marker ]] || fail "recovery left running marker behind"
[[ ! -e "$temp/recovery-logs/install-eblocker-updates.errors.log" ]] \
    || fail "recovery did not remove the updater error log from the new log dir"
recovery_actions=$(grep -v '^is-active' systemctl.log)
expected_recovery_actions=$'stop squid.service\nstop eblocker-quic-proxy\nstop eblocker-tls-forwarder\nreboot'
[[ "$recovery_actions" == "$expected_recovery_actions" ]] \
    || fail "recovery reboot bypassed drain/order: $recovery_actions"
grep -Fq 'Update: manual update, skipping reboot quiet-network deferral' recovery.log \
    || fail "recovery reboot did not use forced manual gate path"
[[ ! -e "$temp/recovery-reboot-pending" && ! -e "$temp/recovery-reboot-required" ]] \
    || fail "recovery gated reboot success left pending state"
grep -Fxq 'state=idle' "$temp/recovery-drain-state" \
    || fail "recovery gated reboot success left drain state"
rm -f dpkg.log systemctl.log recovery-marker \
    "$temp/recovery-logs/install-eblocker-updates.errors.log" \
    "$temp/recovery-reboot-pending" "$temp/recovery-reboot-required" \
    "$temp/recovery-reboot-required.pkgs" "$temp/recovery-reboot.lock" \
    "$temp/recovery-drain-state" "$temp/recovery-restart-needed" \
    "$temp/recovery-reboot-now" "$temp/recovery-now" "$temp/recovery-automatic"
if recovery_env "$PWD/systemctl.log" FAKE_ACTIVE_UNITS="" FAKE_DPKG_RC=1 \
    bash "$recovery_test" > recovery-fail.log 2>&1; then
    fail "recovery should fail when dpkg configure fails"
fi
[[ ! -e recovery-marker ]] || fail "failed recovery left running marker behind"
if [ -f systemctl.log ] && grep -Fxq 'reboot' systemctl.log; then
    fail "failed recovery still rebooted"
fi
pass "recovery marks updater active, drains in order and uses the gated reboot path"

# Recovery must fail closed while the reboot gate is pending or active.
rm -f dpkg.log systemctl.log recovery-marker \
    "$temp/recovery-logs/install-eblocker-updates.errors.log" \
    "$temp/recovery-reboot-pending" "$temp/recovery-reboot-required" \
    "$temp/recovery-reboot-required.pkgs" "$temp/recovery-reboot.lock" \
    "$temp/recovery-drain-state" "$temp/recovery-restart-needed" \
    "$temp/recovery-reboot-now" "$temp/recovery-now" "$temp/recovery-automatic"
printf 'pending=1\nreason=libc6\nrequestedAt=900\nautomatic=1\nstate=waiting\nscheduledAt=1000\n' \
    > "$temp/recovery-reboot-pending"
if recovery_env "$PWD/systemctl.log" FAKE_ACTIVE_UNITS="" FAKE_DPKG_RC=0 \
    bash "$recovery_test" > recovery-blocked-pending.log 2>&1; then
    fail "recovery ran while reboot pending"
fi
grep -Fq 'Reboot gate pending or active; refusing update recovery' recovery-blocked-pending.log \
    || fail "pending-gate recovery refusal message missing"
if [ -f dpkg.log ]; then
    fail "recovery ran dpkg while reboot pending"
fi
if [ -f systemctl.log ] && grep -Fxq 'reboot' systemctl.log; then
    fail "recovery rebooted while reboot pending"
fi
[[ ! -e recovery-marker ]] || fail "blocked recovery wrote running marker"

rm -f dpkg.log systemctl.log recovery-marker \
    "$temp/recovery-logs/install-eblocker-updates.errors.log" \
    "$temp/recovery-reboot-pending" "$temp/recovery-reboot-required" \
    "$temp/recovery-reboot-required.pkgs" "$temp/recovery-reboot.lock" \
    "$temp/recovery-drain-state" "$temp/recovery-restart-needed" \
    "$temp/recovery-reboot-now" "$temp/recovery-now" "$temp/recovery-automatic"
if recovery_env "$PWD/systemctl.log" FAKE_ACTIVE_UNITS="eblocker-reboot.service" FAKE_DPKG_RC=0 \
    bash "$recovery_test" > recovery-blocked-active.log 2>&1; then
    fail "recovery ran while reboot gate active"
fi
grep -Fq 'Reboot gate pending or active; refusing update recovery' recovery-blocked-active.log \
    || fail "active-gate recovery refusal message missing"
if [ -f dpkg.log ]; then
    fail "recovery ran dpkg while reboot gate active"
fi
[[ ! -e recovery-marker ]] || fail "blocked recovery wrote running marker"
pass "recovery refuses while reboot gate is pending or active"

printf 'all restart-bundling tests passed\n'
