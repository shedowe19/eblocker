#!/usr/bin/env bash
# Exercise the real decision path and parser in a temporary shell with a fake
# clock, fake apt and fixture /proc/net/dev files. Deterministic: no wall clock.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
target=$root/eblocker-icapserver/src/main/package/bin/install-eblocker-updates.sh
temp=$(mktemp -d)
trap 'rm -rf -- "$temp"' EXIT
cd "$temp"
# Exclude setup that modifies permissions. Do not execute real package commands.
sed -n '/^# Count aggregate receive traffic/,/^# Abort if the simulation/p' "$target" > guard
sed -n '/^CHECK_CMD=/,$p' "$target" > install
grep -q '^network_rx_bytes()' guard
grep -q '^wait_for_quiet_network()' guard
grep -q '^now_seconds()' guard
grep -q '^check_plan$' install
grep -q '^# Perform the upgrade.' "$target"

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
echo "PASS parser"

cat > run <<'EOF'
set -eu
ERROR_TAG=test
export EBLOCKER_UPDATE_AUTOMATIC_MARKER="$PWD/automatic-marker"
fake_now=0
source ./guard
now_seconds() { echo "$fake_now"; }
sleep() {
    if [[ "$scenario" == sleepfail ]]; then return 1; fi
    fake_now=$((fake_now + $1))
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
        invalid-env) echo $((fake_now * 8192)) ;;
        *) echo 0 ;;
    esac
}
apt-get() {
    case "$*" in
        *--just-print*)
            if [[ "$scenario" == failed ]]; then return 1; fi
            if [[ "$scenario" == removed && $fake_now -gt 0 ]]; then echo "Remv eblocker-ui"; return; fi
            if [[ "$scenario" == lists ]]; then echo "Inst eblocker-lists (1)"; return; fi
            if [[ "$scenario" == empty ]]; then return; fi
            if [[ "$scenario" == lists_other ]]; then printf 'Inst eblocker-lists (1)\nInst eblocker-icapserver (2)\n'; return; fi
            echo "Inst eblocker-icapserver (2)" ;;
        *dist-upgrade*) echo "$fake_now" > installed ;;
    esac
}
source ./install
EOF

cases=(
    "idle|30|1||yes"
    "burst|45|1||yes"
    "busy|900|1||yes"
    "maxwait|10|1|EBLOCKER_QUIET_UPDATE_MAX_WAIT=10|yes"
    "unavailable|0|1||yes"
    "late-unavailable|5|1||yes"
    "rollover|35|1||yes"
    "threshold|900|1||yes"
    "below|30|1||yes"
    "custom-threshold|900|1|EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=1|yes"
    "custom-below|30|1|EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=1|yes"
    "invalid-env|900|1|EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=abc|yes"
    "sleepfail|blocked|1||yes"
    "empty|0|1||yes"
    "lists|0|1||yes"
    "lists_other|30|1||yes"
    "disabled|0|0||yes"
    "manual|0|1||no"
    "removed|blocked|1||yes"
    "failed|blocked|1||yes"
)
for item in "${cases[@]}"; do
    IFS='|' read -r scenario expected enabled extra marker <<< "$item"
    rm -f installed automatic-marker
    if [[ $marker == yes ]]; then : > automatic-marker; fi
    env_args=()
    if [[ -n $extra ]]; then env_args=("$extra"); fi
    set +e
    env scenario="$scenario" EBLOCKER_QUIET_UPDATE="$enabled" "${env_args[@]}" bash run > "output-$scenario.log" 2>&1
    rc=$?
    set -e
    if [[ $expected == blocked ]]; then
        [[ $rc -ne 0 && ! -e installed ]] || { echo "FAIL $scenario: expected blocked, rc=$rc" >&2; cat "output-$scenario.log" >&2; exit 1; }
    else
        if [[ $rc -ne 0 || ! -e installed || $(cat installed) != "$expected" ]]; then
            echo "FAIL $scenario: expected=$expected rc=$rc installed=$(cat installed 2>/dev/null || echo missing)" >&2
            cat "output-$scenario.log" >&2
            exit 1
        fi
    fi
    echo "PASS $scenario"
done

grep -q 'Update: manual update, skipping quiet-network deferral' output-manual.log
grep -q 'Update: waiting for quiet network: active traffic, deferring automatic installation for up to 900 seconds' output-busy.log
grep -q 'Update: waiting for quiet network: network quiet, proceeding after 30 seconds' output-idle.log
grep -q 'Update: waiting for quiet network: deferral limit reached, proceeding after 900 seconds' output-busy.log
grep -q 'Update: quiet-network deferral disabled' output-disabled.log
grep -q 'Update: traffic counters unavailable, proceeding' output-unavailable.log
grep -q 'Update: traffic counters unavailable, proceeding' output-late-unavailable.log
grep -q "Output of 'apt-get -y --just-print dist-upgrade':" output-removed.log
grep -q 'Remv eblocker-ui' output-removed.log
echo "PASS log-checks"
