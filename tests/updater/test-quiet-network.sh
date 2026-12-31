#!/usr/bin/env bash
# Exercise the real decision path in a temporary shell with fake apt and time.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
target=$root/eblocker-icapserver/src/main/package/bin/install-eblocker-updates.sh
temp=$(mktemp -d)
trap 'rm -rf -- "$temp"' EXIT
cd "$temp"
# Exclude setup that modifies permissions. Do not execute real package commands.
sed -n '/^# Count aggregate receive traffic/,/^# Abort if the simulation/p' "$target" > guard
sed -n '/^CHECK_CMD=/,$p' "$target" > install
grep -q '^wait_for_quiet_network()' guard
grep -q '^check_plan$' install
cat > run <<'EOF'
set -eu
ERROR_TAG=test
SECONDS=0
source ./guard
network_rx_bytes() {
    case "$scenario" in
        busy) echo $((SECONDS * 100000)) ;;
        burst) echo $((SECONDS < 15 ? SECONDS * 100000 : 1500000)) ;;
        unavailable) return 1 ;;
        *) echo 0 ;;
    esac
}
sleep() { SECONDS=$((SECONDS + $1)); }
sync() { :; }
apt-get() {
    case "$*" in
        *--just-print*)
            if [[ "$scenario" == failed ]]; then return 1; fi
            if [[ "$scenario" == lists ]]; then echo "Inst eblocker-lists (1)"; return; fi
            if [[ "$scenario" == removed && $SECONDS -gt 0 ]]; then echo "Remv eblocker-ui"; return; fi
            echo "Inst eblocker-icapserver (2)" ;;
        *dist-upgrade*) echo "$SECONDS" > installed ;;
    esac
}
source ./install
EOF
for item in idle:30 burst:45 busy:900 unavailable:0 lists:0 disabled:0 removed:blocked failed:blocked; do
    scenario=${item%:*}
    expected=${item#*:}
    enabled=1
    if [[ $scenario == disabled ]]; then enabled=0; fi
    rm -f installed
    if scenario=$scenario EBLOCKER_QUIET_UPDATE=$enabled bash run; then
        [[ $expected != blocked && $(cat installed) == "$expected" ]]
    else
        [[ $expected == blocked && ! -e installed ]]
    fi
    echo "PASS $scenario"
done
