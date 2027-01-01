#!/usr/bin/env bash
# Root smoke test for the device-bound Tor probe ingress firewall path.
# Runs the helper and equivalent installed firewall rules inside a fresh
# network namespace (unshare -n) so iptables rules never touch the host.
set -euo pipefail
umask 022

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
HELPER="$REPO_ROOT/eblocker-icapserver/src/main/package/scripts/eblocker-tor-probe"

if [[ "${1:-}" != "--inner" ]]; then
    [[ "$(id -u)" == "0" ]] || {
        echo "FAIL: must run as root (use sudo on CI runners)" >&2
        exit 1
    }
    command -v unshare >/dev/null 2>&1 || { echo "SKIP: unshare not available" >&2; exit 0; }
    if ! unshare -n true 2>/dev/null; then
        echo "SKIP: unshare -n not permitted" >&2
        exit 0
    fi
    exec unshare -n bash "$0" --inner
fi

SRC="10.0.17.4"
OTHER="10.0.17.99"
EBLOCKER="10.0.17.90"
ENDPOINT="203.0.113.10"
TARGETS_FILE="/opt/eblocker-icap/network/tor-probe-targets.json"
STRICT_STATE_FILE="/opt/eblocker-icap/network/tor-strict.state"
RUN_STATE="/run/eblocker-tor-probe.state"
RUN_CONF="/run/eblocker-tor-probe.netns"
PASS_COUNT=0
TMP_ROOT=""
DNS_PID=""
TOR_PID=""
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
    [[ -n "$DNS_PID" ]] && kill "$DNS_PID" 2>/dev/null || true
    [[ -n "$TOR_PID" ]] && kill "$TOR_PID" 2>/dev/null || true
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

for tool in ip iptables python3 flock unshare nsenter setsid timeout; do
    if ! command -v "$tool" >/dev/null 2>&1; then
        echo "SKIP: required tool not available: $tool" >&2
        exit 0
    fi
done
[[ -x "$HELPER" ]] || fail "helper is not executable: $HELPER"
bash -n "$HELPER" || fail "helper has invalid shell syntax"

TMP_ROOT="$(mktemp -d "${TMPDIR:-/tmp}/tor-probe-ingress-test.XXXXXX")"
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
bash "$HELPER" teardown >/dev/null 2>&1 || true
rm -f "$RUN_STATE" "$RUN_CONF" /run/eblocker-tor-probe.out.* 2>/dev/null || true

python3 - "$TARGETS_FILE" "$STRICT_STATE_FILE" "$SRC" "$OTHER" "$EBLOCKER" "$ENDPOINT" <<'PY'
import json, sys
targets_path, state_path, src, other, eblocker, endpoint = sys.argv[1:]
with open(targets_path, "w", encoding="utf-8") as handle:
    json.dump({
        "v": 1,
        "eblockerIp4": eblocker,
        "eblockerIp6": "",
        "endpointIpv4": endpoint,
        "endpointIpv6": "",
    }, handle)
with open(state_path, "w", encoding="utf-8") as handle:
    json.dump({
        "v": 1,
        "generation": 1,
        "updatedAt": "2027-01-01T00:00:00Z",
        "torState": "outage",
        "strictDevices": [{"id": "device:test", "ip4": [src, other], "ip6": []}],
    }, handle)
PY
chmod 0600 "$TARGETS_FILE" "$STRICT_STATE_FILE"

ip link set lo up
ip addr add "${EBLOCKER}/32" dev lo

# Fake CoreDNS (port 5300) returning REFUSED, and fake Tor TransPort (12346)
# accepting TCP. The helper probe must land on these listeners only after the
# ebtorp0 ingress firewall/NAT rules match the strict source address.
python3 - "$EBLOCKER" >"$TMP_ROOT/dns.log" 2>&1 <<'PY' &
import select, socket, sys, threading
eblocker = sys.argv[1]
udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
udp.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
udp.bind((eblocker, 5300))
tcp = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
tcp.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
tcp.bind((eblocker, 5300))
tcp.listen(8)
print("bound", flush=True)

def reply(query):
    if len(query) < 12:
        return b""
    return query[:2] + b"\x81\x85" + query[4:6] + b"\x00\x00\x00\x00\x00\x00" + query[12:]

def handle(conn):
    try:
        query = conn.recv(4096)
        answer = reply(query)
        if answer:
            conn.sendall(answer)
    finally:
        conn.close()

while True:
    ready, _, _ = select.select([udp, tcp], [], [], 1.0)
    for sock in ready:
        if sock is udp:
            data, addr = udp.recvfrom(4096)
            print("udp-query", addr, flush=True)
            answer = reply(data)
            if answer:
                udp.sendto(answer, addr)
        else:
            conn, addr = tcp.accept()
            print("tcp-query", addr, flush=True)
            threading.Thread(target=handle, args=(conn,), daemon=True).start()
PY
DNS_PID=$!
python3 - "$EBLOCKER" >"$TMP_ROOT/tor.log" 2>&1 <<'PY' &
import socket, sys
eblocker = sys.argv[1]
sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
sock.bind((eblocker, 12346))
sock.listen(8)
print("bound", flush=True)
while True:
    conn, addr = sock.accept()
    print("tor-conn", addr, flush=True)
    conn.close()
PY
TOR_PID=$!
for _ in $(seq 1 100); do
    grep -q '^bound$' "$TMP_ROOT/dns.log" 2>/dev/null && \
        grep -q '^bound$' "$TMP_ROOT/tor.log" 2>/dev/null && break
    sleep 0.05
done
grep -q '^bound$' "$TMP_ROOT/dns.log" || fail "fake CoreDNS did not bind"
grep -q '^bound$' "$TMP_ROOT/tor.log" || fail "fake Tor listener did not bind"

# Mirror the generated strict-device probe-ingress rules (TableGeneratorIp4):
# active TOR-STRICT, ebtorp0 DNS/Tor DNAT scoped to SRC, narrow INPUT accepts
# and fail-closed INPUT/FORWARD rules for any other ebtorp0 traffic.
iptables -t mangle -N TOR-STRICT
iptables -t mangle -A PREROUTING -j TOR-STRICT
iptables -t mangle -A TOR-STRICT -s "$SRC" -p udp --dport 443 -j DROP
iptables -t mangle -A TOR-STRICT -s "$SRC" -j RETURN
iptables -t mangle -A TOR-STRICT -j RETURN
iptables -t nat -A PREROUTING -i ebtorp0 -s "$SRC" -d "$EBLOCKER" -p udp --dport 53 -j DNAT --to-destination "$EBLOCKER:5300"
iptables -t nat -A PREROUTING -i ebtorp0 -s "$SRC" -d "$EBLOCKER" -p tcp --dport 53 -j DNAT --to-destination "$EBLOCKER:5300"
iptables -t nat -A PREROUTING -i ebtorp0 -s "$SRC" -p tcp -j DNAT --to-destination "$EBLOCKER:12346"
iptables -A INPUT -i ebtorp0 -s "$SRC" -d "$EBLOCKER" -p udp --dport 5300 -j ACCEPT
iptables -A INPUT -i ebtorp0 -s "$SRC" -d "$EBLOCKER" -p tcp --dport 5300 -j ACCEPT
iptables -A INPUT -i ebtorp0 -s "$SRC" -d "$EBLOCKER" -p tcp --dport 12346 -j ACCEPT
iptables -A INPUT -i ebtorp0 -j DROP
iptables -A FORWARD -i ebtorp0 -j REJECT

out="$(bash "$HELPER" setup)"
[[ "$out" == *'"ok":true'* ]] || fail "helper setup failed: $out"

# Active strict device DNS reaches fake CoreDNS through the real DNAT +
# INPUT accept path and gets a genuine DNS REFUSED response.
dns_out="$(bash "$HELPER" probe-v4 "$SRC" "$EBLOCKER" 53 2000 dns)"
[[ "$dns_out" == *'"result":"refused_dns"'* && "$dns_out" == *'"rcode":5'* ]] || \
    fail "active device_dns did not reach fake CoreDNS: $dns_out"
grep -q "udp-query ('$SRC'" "$TMP_ROOT/dns.log" || fail "fake CoreDNS saw no query from $SRC"
pass "active device_dns reaches eBlocker DNS via ebtorp0 redirect (refused_dns)"

# Active strict device TCP goes to the Tor TransPort DNAT target, never direct.
tcp_out="$(bash "$HELPER" probe-v4 "$SRC" "$ENDPOINT" 443 2000 tcp)"
[[ "$tcp_out" == *'"result":"connected"'* ]] || \
    fail "active device_tcp did not reach the Tor TransPort target: $tcp_out"
grep -q "tor-conn ('$SRC'" "$TMP_ROOT/tor.log" || fail "Tor listener saw no connection from $SRC"
pass "active device_tcp follows Tor DNAT on ebtorp0 (connected to 12346)"

# A source address that the helper allows but that has no probe-ingress rule
# must not be accepted/redirected on ebtorp0 (no blanket interface bypass).
before_dns="$(grep -c "udp-query ('$SRC'" "$TMP_ROOT/dns.log" || true)"
other_out="$(bash "$HELPER" probe-v4 "$OTHER" "$EBLOCKER" 53 1000 dns)"
[[ "$other_out" == *'"result":"timeout_dns"'* ]] || \
    fail "non-strict source was not fail-closed on ebtorp0: $other_out"
if grep -q "udp-query ('$OTHER'" "$TMP_ROOT/dns.log"; then
    fail "non-strict source reached fake CoreDNS through ebtorp0"
fi
after_dns="$(grep -c "udp-query ('$SRC'" "$TMP_ROOT/dns.log" || true)"
[[ "$before_dns" == "$after_dns" ]] || fail "unexpected DNS query count change"
pass "ebtorp0 ingress is per-device scoped and fails closed for other sources"

# Outage: strict device DNS to eBlocker still allowed; all other traffic is
# dropped by TOR-STRICT before NAT/forwarding (no Tor connection).
iptables -t mangle -F TOR-STRICT
iptables -t mangle -A TOR-STRICT -s "$SRC" -d "$EBLOCKER" -p udp --dport 53 -j RETURN
iptables -t mangle -A TOR-STRICT -s "$SRC" -d "$EBLOCKER" -p tcp --dport 53 -j RETURN
iptables -t mangle -A TOR-STRICT -s "$SRC" -j DROP
iptables -t mangle -A TOR-STRICT -j RETURN

outage_dns="$(bash "$HELPER" probe-v4 "$SRC" "$EBLOCKER" 53 2000 dns)"
[[ "$outage_dns" == *'"result":"refused_dns"'* && "$outage_dns" == *'"rcode":5'* ]] || \
    fail "outage device_dns did not reach fake CoreDNS: $outage_dns"
outage_tcp="$(bash "$HELPER" probe-v4 "$SRC" "$ENDPOINT" 443 1500 tcp)"
[[ "$outage_tcp" == *'"result":"timeout"'* ]] || \
    fail "outage device_tcp was not blocked: $outage_tcp"
if [[ "$(grep -c "tor-conn ('$SRC'" "$TMP_ROOT/tor.log" || true)" != "1" ]]; then
    fail "outage device_tcp reached Tor listener"
fi
iptables -t mangle -L TOR-STRICT -v -n | grep -Eq '^[[:space:]]*[1-9][0-9]*[[:space:]]+[0-9]+[[:space:]]+DROP' || \
    fail "outage TOR-STRICT drop counter is zero"
pass "outage device_dns still reaches CoreDNS and device_tcp is blocked (no Tor connection)"

out="$(bash "$HELPER" teardown)"
[[ "$out" == *'"ok":true'* ]] || fail "helper teardown failed: $out"
[[ ! -e "$RUN_STATE" && ! -e "$RUN_CONF" ]] || fail "helper runtime residue after teardown"
if ip link show dev ebtorp0 >/dev/null 2>&1; then
    fail "ebtorp0 residue after teardown"
fi
pass "helper teardown removed probe ingress artifacts"

printf 'All %d tor-probe ingress firewall tests passed.\n' "$PASS_COUNT"
