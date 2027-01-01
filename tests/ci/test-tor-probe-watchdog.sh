#!/usr/bin/env bash
# Root smoke test for the device-bound Tor probe helper watchdog ownership
# guards. Requires root, CAP_NET_ADMIN and writable /run + /opt/eblocker-icap
# helper paths (run on a disposable VM or CI runner).
set -euo pipefail
umask 022

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
HELPER="$REPO_ROOT/eblocker-icapserver/src/main/package/scripts/eblocker-tor-probe"

TARGETS_FILE="/opt/eblocker-icap/network/tor-probe-targets.json"
STRICT_STATE_FILE="/opt/eblocker-icap/network/tor-strict.state"
RUN_STATE="/run/eblocker-tor-probe.state"
RUN_CONF="/run/eblocker-tor-probe.netns"
HOST_LINK="ebtorp0"
NS_LINK="ebtorp1"
SRC="198.51.100.50"
PROBE_TIMEOUT_MS=5000
PASS_COUNT=0
TMP_ROOT=""
UDP_PID=""
PROBE_GROUPS=()
CREATED_OPT=0
CREATED_NETWORK=0

fail() {
    printf 'FAIL: %s\n' "$*" >&2
    exit 1
}

pass() {
    PASS_COUNT=$((PASS_COUNT + 1))
    printf 'PASS: %s\n' "$*"
}

cleanup() {
    local rc=$?
    trap - EXIT
    local pid
    for pid in "${PROBE_GROUPS[@]:-}"; do
        [[ -n "$pid" ]] && kill -KILL -- "-$pid" 2>/dev/null || true
    done
    if [[ -n "$UDP_PID" ]]; then
        kill "$UDP_PID" 2>/dev/null || true
        wait "$UDP_PID" 2>/dev/null || true
    fi
    pkill -KILL -f "[p]ython3 - v4 $SRC $HOST_IP" 2>/dev/null || true
    pkill -KILL -f "[t]imeout --signal=TERM --kill-after=1 .*python3 - v4 $SRC $HOST_IP" 2>/dev/null || true
    if [[ -f "$RUN_CONF" ]]; then
        local holder
        holder="$(sed -n 's/^PID=//p' "$RUN_CONF" 2>/dev/null || true)"
        [[ -n "$holder" ]] && kill -KILL "$holder" 2>/dev/null || true
    fi
    bash "$HELPER" teardown >/dev/null 2>&1 || true
    rm -f "$RUN_STATE" "$RUN_CONF" /run/eblocker-tor-probe.out.* 2>/dev/null || true
    local f backup
    for f in "$TARGETS_FILE" "$STRICT_STATE_FILE"; do
        backup="$TMP_ROOT/backup/$(basename "$f")"
        if [[ -e "$backup" ]]; then
            cp -a "$backup" "$f" 2>/dev/null || true
        else
            rm -f "$f" 2>/dev/null || true
        fi
    done
    if (( CREATED_NETWORK )); then
        rmdir "$(dirname "$TARGETS_FILE")" 2>/dev/null || true
    fi
    if (( CREATED_OPT )); then
        rmdir /opt/eblocker-icap/network 2>/dev/null || true
        rmdir /opt/eblocker-icap 2>/dev/null || true
    fi
    if [[ -n "$TMP_ROOT" && -d "$TMP_ROOT" ]]; then
        rm -rf "$TMP_ROOT"
    fi
    exit "$rc"
}

[[ "$(id -u)" == "0" ]] || fail "must run as root (use sudo on CI runners)"
for tool in ip python3 flock unshare nsenter setsid timeout; do
    command -v "$tool" >/dev/null 2>&1 || fail "missing required tool: $tool"
done
[[ -x "$HELPER" ]] || fail "helper is not executable: $HELPER"
bash -n "$HELPER" || fail "helper has invalid shell syntax"

HOST_IP="$(ip -4 -o addr show scope global | awk '{split($4,a,"/"); print a[1]; exit}')"
[[ -n "$HOST_IP" ]] || fail "no global IPv4 address available for probe destination"

TMP_ROOT="$(mktemp -d "${TMPDIR:-/tmp}/tor-probe-watchdog-test.XXXXXX")"
chmod 0700 "$TMP_ROOT"
mkdir -p "$TMP_ROOT/backup"
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

if [[ ! -d /opt/eblocker-icap ]]; then
    mkdir -p "$(dirname "$TARGETS_FILE")"
    CREATED_OPT=1
elif [[ ! -d "$(dirname "$TARGETS_FILE")" ]]; then
    mkdir -p "$(dirname "$TARGETS_FILE")"
    CREATED_NETWORK=1
fi
for f in "$TARGETS_FILE" "$STRICT_STATE_FILE"; do
    if [[ -e "$f" ]]; then
        cp -a "$f" "$TMP_ROOT/backup/$(basename "$f")"
    fi
done

# Clear any prior helper runtime before the smoke starts.
bash "$HELPER" teardown >/dev/null 2>&1 || true
rm -f "$RUN_STATE" "$RUN_CONF" /run/eblocker-tor-probe.out.* 2>/dev/null || true

python3 - "$TARGETS_FILE" "$STRICT_STATE_FILE" "$SRC" "$HOST_IP" <<'PY'
import json, sys
targets_path, state_path, src, host = sys.argv[1:]
with open(targets_path, "w", encoding="utf-8") as handle:
    json.dump({
        "v": 1,
        "eblockerIp4": host,
        "eblockerIp6": "",
        "endpointIpv4": host,
        "endpointIpv6": "",
    }, handle)
with open(state_path, "w", encoding="utf-8") as handle:
    json.dump({
        "v": 1,
        "generation": 1,
        "updatedAt": "2027-01-01T00:00:00Z",
        "torState": "outage",
        "strictDevices": [{"id": "device:test", "ip4": [src], "ip6": []}],
    }, handle)
PY
chmod 0600 "$TARGETS_FILE" "$STRICT_STATE_FILE"

# Bind UDP/53 on the probe destination so the DNS probe stays in flight long
# enough to kill the helper while its watchdog is armed.
python3 - "$HOST_IP" >"$TMP_ROOT/udp.log" 2>&1 <<'PY' &
import socket, sys, time
sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
sock.bind((sys.argv[1], 53))
print("bound", flush=True)
time.sleep(120)
PY
UDP_PID=$!
for _ in $(seq 1 100); do
    if grep -q '^bound$' "$TMP_ROOT/udp.log" 2>/dev/null; then
        break
    fi
    kill -0 "$UDP_PID" 2>/dev/null || {
        cat "$TMP_ROOT/udp.log" >&2 2>/dev/null || true
        fail "UDP/53 destination holder exited before binding"
    }
    sleep 0.05
done
grep -q '^bound$' "$TMP_ROOT/udp.log" 2>/dev/null || fail "UDP/53 destination holder did not bind"

setup_helper() {
    local out
    out="$(bash "$HELPER" setup)" || fail "setup failed: $out"
    [[ "$out" == *'"ok":true'* ]] || fail "setup failed: $out"
}

teardown_helper() {
    local out
    out="$(bash "$HELPER" teardown)" || fail "teardown failed: $out"
    [[ "$out" == *'"ok":true'* ]] || fail "teardown failed: $out"
    assert_no_runtime
}

start_probe() {
    local log="$1"
    # Own process group so cleanup can reap helper descendants (nsenter,
    # timeout, python) without killing the watchdog before it wakes.
    setsid bash "$HELPER" probe-v4 "$SRC" "$HOST_IP" 53 "$PROBE_TIMEOUT_MS" dns \
        >"$log" 2>&1 &
    PROBE_PID=$!
    PROBE_GROUPS+=("$PROBE_PID")
}

wait_for_probe_ready() {
    local pid="$1"
    local log="$2"
    local i
    for ((i = 0; i < 160; i++)); do
        kill -0 "$pid" 2>/dev/null || {
            cat "$log" >&2 2>/dev/null || true
            fail "probe exited before creating state/route"
        }
        if [[ -f "$RUN_STATE" ]] && ip route show "$SRC/32" 2>/dev/null | grep -q "dev $HOST_LINK"; then
            sleep 0.3
            kill -0 "$pid" 2>/dev/null || {
                cat "$log" >&2 2>/dev/null || true
                fail "probe exited immediately after creating state/route"
            }
            return 0
        fi
        sleep 0.05
    done
    cat "$log" >&2 2>/dev/null || true
    fail "probe did not create state/route"
}

stop_probe() {
    local pid="$1"
    kill -TERM "$pid" 2>/dev/null || true
    local i
    for ((i = 0; i < 40; i++)); do
        kill -0 "$pid" 2>/dev/null || break
        sleep 0.05
    done
    kill -KILL "$pid" 2>/dev/null || true
    wait "$pid" 2>/dev/null || true
}

holder_from_pidfile() {
    sed -n 's/^PID=//p' "$RUN_CONF" 2>/dev/null || true
}

process_running() {
    local pid="$1"
    [[ -n "$pid" && -d "/proc/$pid" ]] || return 1
    [[ "$(awk '{print $3}' "/proc/$pid/stat" 2>/dev/null || true)" != "Z" ]]
}

holder_mode_from_pidfile() {
    sed -n 's/^MODE=//p' "$RUN_CONF" 2>/dev/null || true
}

state_token() {
    sed -n 's/^TOKEN=//p' "$RUN_STATE" 2>/dev/null || true
}

ns_link_exists() {
    local holder mode
    holder="$(holder_from_pidfile)"
    mode="$(holder_mode_from_pidfile)"
    [[ -n "$holder" ]] || return 1
    if [[ "$mode" == "userns" ]]; then
        nsenter -t "$holder" -U -n ip link show dev "$NS_LINK" >/dev/null 2>&1
    else
        nsenter -t "$holder" -n ip link show dev "$NS_LINK" >/dev/null 2>&1
    fi
}

assert_no_runtime() {
    [[ ! -e "$RUN_STATE" ]] || fail "state file residue: $RUN_STATE"
    [[ ! -e "$RUN_CONF" ]] || fail "pid file residue: $RUN_CONF"
    if ip link show dev "$HOST_LINK" >/dev/null 2>&1; then
        fail "veth residue: $HOST_LINK"
    fi
    if [[ -n "$(ip route show "$SRC/32" 2>/dev/null || true)" ]]; then
        fail "host route residue for $SRC/32"
    fi
    if [[ -n "$(ls /run/eblocker-tor-probe.out.* 2>/dev/null || true)" ]]; then
        fail "probe out file residue"
    fi
}

# ---------------------------------------------------------------------------
# Scenario 1: stale watchdog must not delete a new setup+probe runtime started
# within its 1 s death delay.
# ---------------------------------------------------------------------------
setup_helper
start_probe "$TMP_ROOT/probe1.log"
OLD_PROBE_PID=$PROBE_PID
wait_for_probe_ready "$OLD_PROBE_PID" "$TMP_ROOT/probe1.log"
old_holder="$(holder_from_pidfile)"
old_token="$(state_token)"
[[ -n "$old_holder" && -n "$old_token" ]] || fail "initial holder/state missing"
[[ -f "$RUN_STATE" ]] || fail "initial state file missing"
start_ns="$(date +%s%N)"
kill -KILL "$OLD_PROBE_PID"
wait "$OLD_PROBE_PID" 2>/dev/null || true

setup_helper
new_holder="$(holder_from_pidfile)"
[[ -n "$new_holder" && "$new_holder" != "$old_holder" ]] || fail "setup did not create a new holder"
start_probe "$TMP_ROOT/probe2.log"
NEW_PROBE_PID=$PROBE_PID
wait_for_probe_ready "$NEW_PROBE_PID" "$TMP_ROOT/probe2.log"
new_token="$(state_token)"
[[ -n "$new_token" && "$new_token" != "$old_token" ]] || fail "new state token missing or unchanged"
ready_delay_ms=$(( ($(date +%s%N) - start_ns) / 1000000 ))
printf 'INFO: old kill -> new runtime ready in %s ms\n' "$ready_delay_ms"

# Old watchdog wakes ~1 s after the kill; wait beyond that window.
sleep 2.0
kill -0 "$NEW_PROBE_PID" 2>/dev/null || fail "new probe was killed after stale watchdog deadline"
process_running "$new_holder" || fail "new holder was killed by stale watchdog"
[[ "$(holder_from_pidfile)" == "$new_holder" ]] || fail "new pid file was removed/replaced"
[[ -f "$RUN_STATE" && "$(state_token)" == "$new_token" ]] || fail "new state was removed/replaced"
ip link show dev "$HOST_LINK" >/dev/null 2>&1 || fail "new host veth was deleted by stale watchdog"
ns_link_exists || fail "new netns veth was deleted by stale watchdog"
[[ -n "$(ip route show "$SRC/32" 2>/dev/null || true)" ]] || fail "new host route was deleted by stale watchdog"
pass "stale watchdog left live new holder/veth/state intact"
stop_probe "$NEW_PROBE_PID"
teardown_helper

# ---------------------------------------------------------------------------
# Scenario 2: stale watchdog must not delete a new setup when no probe holds
# the command lock (generation marker must detect the new runtime).
# ---------------------------------------------------------------------------
setup_helper
start_probe "$TMP_ROOT/probe3.log"
OLD_PROBE_PID=$PROBE_PID
wait_for_probe_ready "$OLD_PROBE_PID" "$TMP_ROOT/probe3.log"
old_holder="$(holder_from_pidfile)"
kill -KILL "$OLD_PROBE_PID"
wait "$OLD_PROBE_PID" 2>/dev/null || true
setup_helper
new_holder="$(holder_from_pidfile)"
[[ -n "$new_holder" && "$new_holder" != "$old_holder" ]] || fail "setup did not create a new holder"
sleep 2.0
process_running "$new_holder" || fail "new holder killed during no-probe gap"
[[ "$(holder_from_pidfile)" == "$new_holder" ]] || fail "pid file removed during no-probe gap"
ip link show dev "$HOST_LINK" >/dev/null 2>&1 || fail "new veth removed during no-probe gap"
ns_link_exists || fail "new netns veth removed during no-probe gap"
[[ ! -e "$RUN_STATE" ]] || fail "unexpected state file during no-probe gap"
pass "stale watchdog left new holder/veth intact without an active probe"
teardown_helper

# ---------------------------------------------------------------------------
# Scenario 3: with no newer helper, a stale watchdog still cleans residue from
# the dead probe (route, neighbor, state, holder, veth, pid file, out file).
# ---------------------------------------------------------------------------
setup_helper
start_probe "$TMP_ROOT/probe4.log"
OLD_PROBE_PID=$PROBE_PID
wait_for_probe_ready "$OLD_PROBE_PID" "$TMP_ROOT/probe4.log"
old_holder="$(holder_from_pidfile)"
[[ -n "$old_holder" ]] || fail "holder missing before stale cleanup test"
[[ -n "$(ls /run/eblocker-tor-probe.out.* 2>/dev/null || true)" ]] || fail "probe out file missing before kill"
kill -KILL "$OLD_PROBE_PID"
wait "$OLD_PROBE_PID" 2>/dev/null || true
cleaned=0
for _ in $(seq 1 100); do
    if [[ ! -e "$RUN_STATE" && ! -e "$RUN_CONF" ]] \
        && ! process_running "$old_holder" \
        && ! ip link show dev "$HOST_LINK" >/dev/null 2>&1 \
        && [[ -z "$(ip route show "$SRC/32" 2>/dev/null || true)" ]] \
        && [[ -z "$(ls /run/eblocker-tor-probe.out.* 2>/dev/null || true)" ]]; then
        cleaned=1
        break
    fi
    sleep 0.05
done
[[ "$cleaned" == "1" ]] || fail "stale watchdog did not clean dead-probe residue"
pass "stale watchdog cleaned dead-probe holder/veth/route/state residue"
teardown_helper

printf 'All %d tor-probe watchdog ownership tests passed.\n' "$PASS_COUNT"
