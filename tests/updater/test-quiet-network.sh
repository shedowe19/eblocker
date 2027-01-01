#!/usr/bin/env bash
# Exercise the real decision path, parser and managed-settings overlay in a
# temporary shell with a fake clock, fake apt and fixture /proc/net/dev files.
# Deterministic: no wall clock.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
target=$root/eblocker-icapserver/src/main/package/bin/install-eblocker-updates.sh
temp=$(mktemp -d)
trap 'rm -rf -- "$temp"' EXIT
cd "$temp"
# Shared helper library plus the real install section (starting at CHECK_CMD).
cp "$root/eblocker-icapserver/src/main/package/bin/updater-common.sh" guard
sed -n '/^CHECK_CMD=/,$p' "$target" > install
grep -q '^network_rx_bytes()' guard
grep -q '^wait_for_quiet_network()' guard
grep -q '^now_seconds()' guard
grep -q '^apply_managed_quiet_settings()' guard
grep -q '^check_plan$' install
grep -q '^# Perform the upgrade' "$target"

cat > netdev-fixture <<'EOF'
Inter-|   Receive                                                |  Transmit
 face |bytes    packets errs drop fifo frame compressed multicast|bytes    packets errs drop fifo colls carrier compressed
    lo: 999999 10 0 0 0 0 0 0 999999 10 0 0 0 0 0 0
  eth0: 1000 10 0 0 0 0 0 0 500 5 0 0 0 0 0 0
 wlan0: 234 2 0 0 0 0 0 0 0 0 0 0 0 0 0 0
eth0.100: 10 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0
veth123: 500 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0
docker0: 400 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0
  br-lan: 300 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0
   tun0: 200 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0
   tap0: 100 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0
     wg0: 150 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0
tailscale0: 50 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0
 virbr0: 25 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0
EOF
cat > netdev-empty <<'EOF'
Inter-|   Receive                                                |  Transmit
 face |bytes    packets errs drop fifo frame compressed multicast|bytes    packets errs drop fifo colls carrier compressed
EOF
cat > netdev-malformed <<'EOF'
Inter-|   Receive                                                |  Transmit
 face |bytes    packets errs drop fifo frame compressed multicast|bytes    packets errs drop fifo colls carrier compressed
  eth0: not-a-number 10 0 0 0 0 0 0 500 5 0 0 0 0 0 0
EOF
cat > netdev-virtual-only <<'EOF'
Inter-|   Receive                                                |  Transmit
 face |bytes    packets errs drop fifo frame compressed multicast|bytes    packets errs drop fifo colls carrier compressed
    lo: 100 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0
 veth0: 200 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0
docker0: 300 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0
  br-lan: 400 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0
   tun0: 500 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0
     wg0: 600 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0
tailscale0: 700 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0
 virbr0: 800 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0
EOF
cat > run-parser <<'EOF'
set -eu
source ./guard
export EBLOCKER_UPDATE_NETDEV_FILE=$1
network_rx_bytes
EOF
[[ "$(bash run-parser netdev-fixture)" == "1244" ]]
for bad in netdev-empty netdev-malformed netdev-virtual-only; do
    if bash run-parser "$bad" >/dev/null 2>&1; then
        echo "FAIL parser accepted $bad" >&2
        exit 1
    fi
done
[[ "$(bash -c 'source ./guard; EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=abc; env_uint EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB 8')" == "8" ]]
[[ "$(bash -c 'source ./guard; EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=08; env_uint EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB 8')" == "8" ]]
[[ "$(bash -c 'source ./guard; EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=0; env_uint EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB 8')" == "8" ]]
[[ "$(bash -c 'source ./guard; EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=000; env_uint EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB 8')" == "8" ]]
[[ "$(bash -c 'source ./guard; EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=86400; env_uint EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB 8')" == "86400" ]]
[[ "$(bash -c 'source ./guard; EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=86401; env_uint EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB 8')" == "8" ]]
[[ "$(bash -c 'source ./guard; EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=99999999999999999999; env_uint EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB 8')" == "8" ]]
[[ "$(bash -c 'source ./guard; EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=9223372036854775808; env_uint EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB 8')" == "8" ]]
[[ "$(bash -c 'source ./guard; EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=0000000000000000000000000000000000000008; env_uint EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB 8')" == "8" ]]
echo "PASS parser"

cat > run-settings <<'EOF'
set -eu
source ./guard
init_quiet_update_settings
printf '%s|%s|%s|%s|%s\n' "$QUIET_UPDATE_ENABLED" "$QUIET_UPDATE_MAX_WAIT" "$QUIET_UPDATE_WINDOW" "$QUIET_UPDATE_INTERVAL" "$QUIET_UPDATE_THRESHOLD_KIB"
EOF
settings() {
    EBLOCKER_UPDATE_SETTINGS_FILE="$PWD/managed-settings" "$@"
}
rm -f managed-settings
[[ "$(settings bash run-settings)" == "1|900|30|5|8" ]]
cat > managed-settings <<'EOF'
# managed
EBLOCKER_QUIET_UPDATE=0
EBLOCKER_QUIET_UPDATE_MAX_WAIT=10
EBLOCKER_QUIET_UPDATE_WINDOW=11
EBLOCKER_QUIET_UPDATE_INTERVAL=2
EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=1
EOF
[[ "$(settings bash run-settings)" == "0|10|11|2|1" ]]
[[ "$(settings env EBLOCKER_QUIET_UPDATE_MAX_WAIT=20 bash run-settings)" == "0|10|11|2|1" ]]
[[ "$(settings env EBLOCKER_QUIET_UPDATE=1 bash run-settings)" == "0|10|11|2|1" ]]
cat > managed-settings <<'EOF'
EBLOCKER_QUIET_UPDATE=2
EBLOCKER_QUIET_UPDATE_MAX_WAIT=0
EBLOCKER_QUIET_UPDATE_WINDOW=86401
EBLOCKER_QUIET_UPDATE_INTERVAL=99999999999999999999
EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=$(touch pwned)
EOF
[[ "$(settings env EBLOCKER_QUIET_UPDATE_MAX_WAIT=12 bash run-settings)" == "1|12|30|5|8" ]]
[[ ! -e pwned ]]
printf ' # comment\n EBLOCKER_QUIET_UPDATE_WINDOW = 7\r\nEBLOCKER_QUIET_UPDATE=1\n' > managed-settings
[[ "$(settings bash run-settings)" == "1|900|7|5|8" ]]
cp managed-settings real-settings
rm -f managed-settings
ln -s real-settings managed-settings
if [[ "$(settings env EBLOCKER_QUIET_UPDATE_MAX_WAIT=15 bash run-settings)" != "1|15|30|5|8" ]]; then
    echo "FAIL symlinked settings file was applied" >&2
    exit 1
fi
rm -f managed-settings
head -c 5000 /dev/zero | tr '\0' '#' > managed-settings
[[ "$(settings bash run-settings)" == "1|900|30|5|8" ]]
rm -f managed-settings real-settings
echo "PASS managed settings"

cat > fake-restart-script <<'EOF'
#!/bin/bash
cat "$EBLOCKER_UPDATER_RESTART_NEEDED" 2>/dev/null | tr '\n' ',' > restart-list
printf 'restart\n' >> events
rm -f "$EBLOCKER_UPDATER_RESTART_NEEDED" 2>/dev/null || true
EOF
chmod +x fake-restart-script
cat > run <<'EOF'
set -eu
ERROR_TAG=test
export EBLOCKER_UPDATE_AUTOMATIC_MARKER="$PWD/automatic-marker"
export EBLOCKER_UPDATE_NOW_MARKER="$PWD/now-marker"
export EBLOCKER_UPDATE_RUNNING_MARKER="$PWD/running-marker"
export EBLOCKER_UPDATER_RESTART_NEEDED="$PWD/restart-needed"
export EBLOCKER_UPDATER_REBOOT_PENDING_FILE="$PWD/reboot-pending"
export EBLOCKER_REBOOT_FLAG="$PWD/reboot-required"
export EBLOCKER_REBOOT_PKGS="$PWD/reboot-required.pkgs"
export EBLOCKER_UPDATER_DRAIN_STATE_FILE="$PWD/drain-state"
export EBLOCKER_UPDATER_RESTART_SCRIPT="$PWD/fake-restart-script"
export EBLOCKER_UPDATE_SETTINGS_FILE="$PWD/managed-settings"
fake_now=0
: > events
source ./guard
init_quiet_update_settings
now_seconds() { echo "$fake_now"; }
record() { printf '%s %s\n' "$1" "$fake_now" >> events; }
sleep() {
    if [[ -e apt.lock ]]; then
        echo "FAIL: apt lock held during quiet-network wait" >&2
        exit 99
    fi
    : > waited
    if [[ "$scenario" == sleepfail ]]; then return 1; fi
    local next=$((fake_now + $1))
    if [[ "$scenario" == preempt && $next -ge 10 ]]; then
        fake_now=10
        : > "$EBLOCKER_UPDATE_NOW_MARKER"
        return 0
    fi
    fake_now=$next
}
sync() { :; }
network_rx_bytes() {
    case "$scenario" in
        busy) echo $((fake_now * 100000)) ;;
        burst) if (( fake_now < 15 )); then echo $((fake_now * 100000)); else echo 1500000; fi ;;
        unavailable) return 1 ;;
        late-unavailable)
            if (( fake_now == 0 )); then
                echo 0
            else
                return 1
            fi
            ;;
        rollover)
            if (( fake_now == 0 )); then
                echo 1000000
            else
                echo 200000
            fi
            ;;
        threshold) echo $((fake_now * 8192)) ;;
        below) echo $((fake_now * 8191)) ;;
        custom-threshold) echo $((fake_now * 1024)) ;;
        custom-below) echo $((fake_now * 1023)) ;;
        invalid-env|overflow-env) echo $((fake_now * 8192)) ;;
        managed-maxwait|managed-disabled|managed-invalid|managed-overrides-env|managed-env-fallback)
            echo $((fake_now * 100000)) ;;
        *) echo 0 ;;
    esac
}
apt-get() {
    local args="$*"
    local rc=0
    : > apt.lock
    if [[ -e "$EBLOCKER_UPDATE_RUNNING_MARKER" ]] && grep -Eq '^[0-9]+$' "$EBLOCKER_UPDATE_RUNNING_MARKER"; then
        printf 'running-marker-present %s\n' "$fake_now" >> events
    else
        printf 'running-marker-invalid %s\n' "$fake_now" >> events
    fi
    if [[ "$args" == "-y update" ]]; then
        record update
        if [[ "$scenario" == updatefail ]]; then rc=1; fi
        rm -f apt.lock
        return $rc
    fi
    case "$args" in
        *--just-print*)
            record plan
            if [[ "$scenario" == failed ]]; then
                rc=1
            elif [[ "$scenario" == removed && $fake_now -gt 0 ]]; then
                echo "Remv eblocker-ui"
            elif [[ "$scenario" == kernel-reboot ]]; then
                echo "Inst linux-image-amd64 (6.1)"
            elif [[ "$scenario" == planchange && $fake_now -gt 0 ]]; then
                echo "Inst eblocker-icapserver (3)"
            elif [[ "$scenario" == lists ]]; then
                echo "Inst eblocker-lists (1)"
            elif [[ "$scenario" == empty ]]; then
                :
            elif [[ "$scenario" == lists_other ]]; then
                printf 'Inst eblocker-lists (1)\nInst eblocker-icapserver (2)\n'
            else
                echo "Inst eblocker-icapserver (2)"
            fi
            ;;
        *--download-only*)
            record download
            if [[ "$scenario" == downloadfail ]]; then rc=1; fi
            ;;
        *dist-upgrade*)
            record install
            echo "$fake_now" > installed
            case "$scenario" in
                staged-only|staged-disabled|staged-manual|kernel-reboot)
                    printf 'icapserver\nsquid\n' > "$EBLOCKER_UPDATER_RESTART_NEEDED" ;;
                package-flag)
                    : > "$EBLOCKER_REBOOT_FLAG"
                    printf 'libc6\n' > "$EBLOCKER_REBOOT_PKGS"
                    printf 'icapserver\n' > "$EBLOCKER_UPDATER_RESTART_NEEDED" ;;
            esac
            ;;
    esac
    rm -f apt.lock
    return $rc
}
source ./install
EOF

fail() {
    echo "FAIL $*" >&2
    exit 1
}

cases=(
    "idle|30|1||yes|"
    "burst|45|1||yes|"
    "busy|900|1||yes|"
    "maxwait|10|1|EBLOCKER_QUIET_UPDATE_MAX_WAIT=10|yes|"
    "unavailable|0|1||yes|"
    "late-unavailable|5|1||yes|"
    "rollover|35|1||yes|"
    "threshold|900|1||yes|"
    "below|30|1||yes|"
    "custom-threshold|900|1|EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=1|yes|"
    "custom-below|30|1|EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=1|yes|"
    "invalid-env|900|1|EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=abc|yes|"
    "overflow-env|900|1|EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=99999999999999999999|yes|"
    "preempt|10|1||yes|"
    "sleepfail|blocked|1||yes|"
    "empty|0|1||yes|"
    "lists|0|1||yes|"
    "lists_other|30|1||yes|"
    "disabled|0|0||yes|"
    "manual|0|1||no|"
    "removed|blocked|1||yes|"
    "failed|blocked|1||yes|"
    "updatefail|blocked|1||yes|"
    "downloadfail|blocked|1||yes|"
    "planchange|30|1||yes|"
    "managed-maxwait|10|1||yes|EBLOCKER_QUIET_UPDATE_MAX_WAIT=10"
    "managed-disabled|0|1||yes|EBLOCKER_QUIET_UPDATE=0"
    "managed-invalid|10|1|EBLOCKER_QUIET_UPDATE_MAX_WAIT=10|yes|EBLOCKER_QUIET_UPDATE_MAX_WAIT=abc"
    "managed-overrides-env|20|1|EBLOCKER_QUIET_UPDATE_MAX_WAIT=10|yes|EBLOCKER_QUIET_UPDATE_MAX_WAIT=20"
    "managed-env-fallback|10|1|EBLOCKER_QUIET_UPDATE_MAX_WAIT=10|yes|"
    "staged-only|30|1||yes|"
    "staged-disabled|0|0||yes|"
    "staged-manual|0|1||no|"
    "kernel-reboot|30|1||yes|"
    "package-flag|30|1||yes|"
)
for item in "${cases[@]}"; do
    IFS='|' read -r scenario expected enabled extra marker managed <<< "$item"
    rm -f installed automatic-marker now-marker running-marker waited events managed-settings restart-needed reboot-pending reboot-required reboot-required.pkgs drain-state
    if [[ $marker == yes ]]; then : > automatic-marker; fi
    if [[ -n $managed ]]; then printf '%s\n' "$managed" > managed-settings; fi
    env_args=()
    if [[ -n $extra ]]; then env_args=("$extra"); fi
    set +e
    env scenario="$scenario" EBLOCKER_QUIET_UPDATE="$enabled" "${env_args[@]}" bash run > "output-$scenario.log" 2>&1
    rc=$?
    set -e
    if [[ $expected == blocked ]]; then
        [[ $rc -ne 0 && ! -e installed ]] || fail "$scenario: expected blocked, rc=$rc"
        if [[ $scenario == downloadfail && -e waited ]]; then
            fail "$scenario: waited after download failure"
        fi
    else
        if [[ $rc -ne 0 || ! -e installed || $(cat installed) != "$expected" ]]; then
            echo "FAIL $scenario: expected=$expected rc=$rc installed=$(cat installed 2>/dev/null || echo missing)" >&2
            cat "output-$scenario.log" >&2
            exit 1
        fi
        if ! grep -q '^running-marker-present ' events; then
            fail "$scenario: updater running marker was not present during apt operation"
        fi
        if [[ $expected != 0 && ! -e waited ]]; then
            fail "$scenario: expected quiet-network wait but no sleep happened"
        fi
        if [[ $expected == 0 && -e waited ]]; then
            fail "$scenario: slept although installation should proceed immediately"
        fi
        install_count=$(awk '$1 == "install" { n++ } END { print n + 0 }' events)
        [[ $install_count -eq 1 ]] || fail "$scenario: expected one install, got $install_count"
        install_time=$(awk '$1 == "install" { print $2 }' events)
        [[ $install_time == "$expected" ]] || fail "$scenario: install at $install_time, expected $expected"
        download_times=$(awk '$1 == "download" { print $2 }' events)
        if [[ -n $download_times ]]; then
            first_download=$(printf '%s\n' "$download_times" | head -n1)
            [[ $first_download == 0 ]] || fail "$scenario: first download at $first_download, expected before wait at 0"
        fi
        case "$scenario" in
            empty)
                [[ -z $download_times ]] || fail "$scenario: unexpected download for empty plan"
                ;;
            planchange)
                [[ $(printf '%s\n' "$download_times" | wc -l) -eq 2 ]] || fail "$scenario: expected re-download after plan change"
                [[ $(printf '%s\n' "$download_times" | tail -n1) == "$expected" ]] || fail "$scenario: re-download not after wait"
                ;;
            *)
                [[ $(printf '%s\n' "$download_times" | grep -c .) -eq 1 ]] || fail "$scenario: expected one download before wait"
                ;;
        esac
    fi
    if [[ -e automatic-marker ]]; then
        fail "$scenario: automatic-update marker left behind"
    fi
    if [[ -e now-marker ]]; then
        fail "$scenario: manual-preemption marker left behind"
    fi
    if [[ -e running-marker ]]; then
        fail "$scenario: updater running marker left behind"
    fi
    if grep -q '^running-marker-invalid ' events; then
        fail "$scenario: updater running marker lacked a PID"
    fi
    cp events "events-$scenario"
    for state_file in reboot-pending reboot-required reboot-required.pkgs restart-needed drain-state; do
        if [[ -e $state_file ]]; then
            cp "$state_file" "saved-$scenario-$state_file"
        fi
    done
    echo "PASS $scenario"
done

grep -q 'Update: manual update, skipping quiet-network deferral' output-manual.log
grep -q 'Update: waiting for quiet network: active traffic, deferring automatic installation for up to 900 seconds' output-busy.log
grep -q 'Update: waiting for quiet network: network quiet, proceeding after 30 seconds' output-idle.log
grep -q 'Update: waiting for quiet network: deferral limit reached, proceeding after 900 seconds' output-busy.log
grep -q 'Update: waiting for quiet network: manual update requested, proceeding after 10 seconds' output-preempt.log
grep -q 'Update: quiet-network deferral disabled' output-disabled.log
grep -q 'Update: quiet-network deferral disabled' output-managed-disabled.log
grep -q 'Could not run apt-get update' output-updatefail.log
grep -q 'Could not download packages for dist-upgrade' output-downloadfail.log
grep -q 'Update: package plan changed while waiting, downloading updated packages' output-planchange.log
grep -q 'Update: traffic counters unavailable, proceeding' output-unavailable.log
grep -q 'Update: traffic counters unavailable, proceeding' output-late-unavailable.log
grep -q "Output of 'apt-get -y --just-print dist-upgrade':" output-removed.log
grep -q 'Remv eblocker-ui' output-removed.log
grep -q 'Update: no reboot required' output-staged-only.log
[[ $(grep -c 'network quiet, proceeding after 30 seconds' output-staged-only.log) -eq 2 ]] \
    || { echo "FAIL staged-only: expected initial and pre-restart quiet waits" >&2; cat output-staged-only.log >&2; exit 1; }
grep -qx 'restart' events-staged-only
grep -qx 'icapserver,squid,' restart-list
[[ ! -e saved-staged-only-reboot-pending && ! -e saved-staged-only-reboot-required ]]
grep -q 'Update: no reboot required' output-staged-disabled.log
grep -qx 'restart' events-staged-disabled
[[ ! -e saved-staged-disabled-reboot-pending && ! -e saved-staged-disabled-reboot-required ]]
grep -q 'Update: manual update, skipping quiet-network deferral for service restart' output-staged-manual.log
grep -qx 'restart' events-staged-manual
[[ ! -e saved-staged-manual-reboot-pending && ! -e saved-staged-manual-reboot-required ]]
grep -q 'Update: reboot pending: reason=linux-image-amd64 (automatic=1)' output-kernel-reboot.log
grep -q 'Update: deferring staged service restarts until reboot' output-kernel-reboot.log
grep -Fxq 'reason=linux-image-amd64' saved-kernel-reboot-reboot-pending
[[ -e saved-kernel-reboot-reboot-required ]]
if grep -qx 'restart' events-kernel-reboot; then
    echo "FAIL kernel-reboot: restarted services despite pending reboot" >&2
    exit 1
fi
grep -q 'Update: reboot pending: reason=libc6,package-requested (automatic=1)' output-package-flag.log
grep -Fxq 'reason=libc6,package-requested' saved-package-flag-reboot-pending
[[ -e saved-package-flag-reboot-required ]]
if grep -qx 'restart' events-package-flag; then
    echo "FAIL package-flag: restarted services despite pending reboot" >&2
    exit 1
fi
echo "PASS post-install staging/reboot"
echo "PASS log-checks"
