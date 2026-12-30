#!/usr/bin/env bash
# Regression tests for the Squid/certvalidator boot race:
#  - the installed systemd unit orders Squid after certvalidator, waits for
#    the validator TCP port before Squid starts, and restarts on failure;
#  - the packaged wait helper blocks until the configured port accepts
#    connections and fails with a clear error on timeout;
#  - the unit/helper packaging is actually wired into eblocker-squid.
#
# SPDX-License-Identifier: EUPL-1.2

set -euo pipefail
umask 022

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
SQUID_DEBIAN="$REPO_ROOT/subprojects/eblocker-squid/debian"
UNIT="$REPO_ROOT/subprojects/eblocker-squid/tools/systemd/squid.service"
DEB_UNIT="$SQUID_DEBIAN/squid.service"
STALE_UNIT="$SQUID_DEBIAN/eblocker-squid.service"
POSTINST="$SQUID_DEBIAN/eblocker-squid.postinst"
WAIT_SCRIPT="$SQUID_DEBIAN/eblocker-wait-certvalidator"
TEMPLATE="$REPO_ROOT/eblocker-icapserver/src/main/package/conf/squid.ssl.template"

PASS_COUNT=0
TMP_ROOT=""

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
    if [[ -n "${LISTENER_PID:-}" ]] && kill -0 "$LISTENER_PID" 2>/dev/null; then
        kill "$LISTENER_PID" 2>/dev/null || true
        wait "$LISTENER_PID" 2>/dev/null || true
    fi
    if [[ -n "${TMP_ROOT:-}" && -d "$TMP_ROOT" ]]; then
        rm -rf "$TMP_ROOT"
    fi
    exit "$rc"
}

unit_section() {
    local file="$1" section="$2" key="$3"
    awk -v section="[$section]" -v key="$key" '
        /^\[/ { in_section = ($0 == section); next }
        in_section && index($0, key "=") == 1 {
            print substr($0, length(key) + 2)
        }
    ' "$file"
}

unit_has() {
    local file="$1" section="$2" expected="$3"
    unit_section "$file" "$section" "${expected%%=*}" | grep -Fxq -- "${expected#*=}"
}

free_port() {
    python3 - <<'PY'
import socket
sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
sock.bind(("127.0.0.1", 0))
print(sock.getsockname()[1])
sock.close()
PY
}

command -v python3 >/dev/null 2>&1 || { echo "python3 is required" >&2; exit 1; }
TMP_ROOT="$(mktemp -d "${TMPDIR:-/tmp}/squid-boot-race-test.XXXXXX")"
chmod 0700 "$TMP_ROOT"
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

# --- Unit content and packaging wiring -------------------------------------
[[ -f "$UNIT" ]] || fail "missing Squid systemd unit source: $UNIT"
[[ -e "$DEB_UNIT" ]] || fail "missing debian unit entry: $DEB_UNIT"
[[ "$(readlink -f "$DEB_UNIT")" == "$(readlink -f "$UNIT")" ]] || \
    fail "debian/squid.service does not resolve to tools/systemd/squid.service"
if [[ -e "$STALE_UNIT" ]]; then
    cmp -s "$UNIT" "$STALE_UNIT" || fail "debian/eblocker-squid.service diverges from the installed unit"
fi
grep -Fq 'dh_installsystemd -peblocker-squid --name=squid' "$SQUID_DEBIAN/rules" || \
    fail "rules do not install squid.service via --name=squid"
grep -Fq 'dh_installsystemd -peblocker-squid --name=squid --no-start' "$SQUID_DEBIAN/rules" || \
    fail "rules must not auto-start squid during package configure (--no-start)"
grep -Fq 'debian/eblocker-wait-certvalidator' "$SQUID_DEBIAN/rules" || \
    fail "rules do not install debian/eblocker-wait-certvalidator"
grep -Eq '^usr/lib/eblocker-squid$' "$SQUID_DEBIAN/eblocker-squid.install" || \
    fail "eblocker-squid.install does not package /usr/lib/eblocker-squid"
[[ -x "$WAIT_SCRIPT" ]] || fail "missing executable wait helper $WAIT_SCRIPT"
changelog_version="$(sed -n '1s/^[^(]*(\([^)]*\)).*/\1/p' "$SQUID_DEBIAN/changelog")"
[[ "$changelog_version" == "7.8-1+eblocker4" ]] || \
    fail "unexpected eblocker-squid changelog top version: $changelog_version"
grep -Fq 'EBLOCKER_EXPECTED_SQUID_VERSION-7.8-1+eblocker4' "$REPO_ROOT/tools/rpi/build-rpi-image.sh" || \
    fail "RPi build default does not expect eblocker-squid 7.8-1+eblocker4"
grep -Fq 'EBLOCKER_EXPECTED_SQUID_COMMON_VERSION-7.8-1+eblocker4' "$REPO_ROOT/tools/rpi/build-rpi-image.sh" || \
    fail "RPi build default does not expect eblocker-squid-common 7.8-1+eblocker4"
grep -Fq 'EBLOCKER_EXPECTED_SQUID_VERSION:-7.8-1+eblocker4' "$REPO_ROOT/tools/vm/build-vm-image.sh" || \
    fail "VM build default does not expect eblocker-squid 7.8-1+eblocker4"
pass "Squid unit, wait helper and 7.8-1+eblocker4 package version are wired into packaging/defaults"

# --- Fresh-install start guard and placeholder config -----------------------
[[ -f "$POSTINST" ]] || fail "missing eblocker-squid postinst: $POSTINST"
sh -n "$POSTINST" || fail "eblocker-squid postinst has invalid shell syntax"
if grep -Fq 'cp /etc/squid/default.conf /etc/squid/squid.conf' "$POSTINST"; then
    fail "postinst still seeds /etc/squid/squid.conf with Debian's generic default.conf"
fi
grep -Fq 'cat > /etc/squid/squid.conf' "$POSTINST" || \
    fail "postinst does not write the minimal Squid placeholder configuration"
grep -Fq 'http_port 3128' "$POSTINST" || \
    fail "Squid placeholder configuration does not contain http_port 3128"
if ! awk '
    /\[ -f \/opt\/eblocker-icap\/keys\/keystore-secrets\.properties \]/ { guard = NR }
    /deb-systemd-invoke restart squid\.service/ { restart = NR }
    END { exit (guard > 0 && restart > guard) ? 0 : 1 }
' "$POSTINST"; then
    fail "postinst does not gate the Squid start/restart on keystore-secrets.properties"
fi
# Only a single guarded start/restart action may remain (no unconditional start).
restart_lines="$(grep -c 'deb-systemd-invoke restart squid.service' "$POSTINST" || true)"
[[ "$restart_lines" -eq 1 ]] || fail "unexpected number of Squid start/restart lines in postinst: $restart_lines"
pass "Squid fresh-install start is deferred until keystore secrets exist and config uses a minimal placeholder"

unit_has "$UNIT" Unit 'Requires=certvalidator.service' || \
    fail "squid.service does not require certvalidator.service"
after="$(unit_section "$UNIT" Unit After)"
[[ " $after " == *" certvalidator.service "* ]] || \
    fail "squid.service is not ordered After=certvalidator.service (After=$after)"
unit_has "$UNIT" Service 'Restart=on-failure' || \
    fail "squid.service has no Restart=on-failure"
unit_has "$UNIT" Service 'RestartSec=5s' || \
    fail "squid.service has no RestartSec=5s"
exec_pre="$(unit_section "$UNIT" Service ExecStartPre)"
grep -Fxq '/usr/lib/eblocker-squid/wait-for-certvalidator' <<<"$exec_pre" || \
    fail "squid.service does not wait for certvalidator in ExecStartPre"
grep -Fxq '/usr/sbin/squid --foreground -z' <<<"$exec_pre" || \
    fail "squid.service lost the squid -z ExecStartPre step"
pass "Squid unit requires/orders certvalidator, waits for port readiness and restarts on failure"

# Security hardening of the Squid unit and the baseconfig drop-in fallback.
for directive in \
    'NoNewPrivileges=true' \
    'ProtectSystem=full' \
    'ProtectHome=true' \
    'PrivateTmp=true' \
    'PrivateDevices=true' \
    'ProtectKernelTunables=true' \
    'ProtectKernelModules=true' \
    'ProtectControlGroups=true' \
    'ProtectClock=true' \
    'ProtectHostname=true' \
    'RestrictNamespaces=true' \
    'RestrictRealtime=true' \
    'RestrictSUIDSGID=true' \
    'LockPersonality=true'; do
    unit_has "$UNIT" Service "$directive" || fail "squid.service missing hardening directive: $directive"
done
after_families="$(unit_section "$UNIT" Service RestrictAddressFamilies)"
for family in AF_INET AF_INET6 AF_UNIX AF_NETLINK; do
    [[ " $after_families " == *" $family "* ]] || fail "squid.service RestrictAddressFamilies missing $family"
done
capabilities="$(unit_section "$UNIT" Service CapabilityBoundingSet)"
for cap in CAP_NET_ADMIN CAP_SETUID CAP_SETGID CAP_CHOWN CAP_KILL; do
    [[ " $capabilities " == *" $cap "* ]] || fail "squid.service CapabilityBoundingSet missing $cap"
done
grep -Fq 'ProtectSystem=full' "$REPO_ROOT/eblocker-baseconfig/src/main/setup/etc/systemd/system/squid.service.d/90-eblocker-hardening.conf" || \
    fail "baseconfig squid drop-in missing ProtectSystem=full"
pass "Squid unit and baseconfig drop-in include systemd hardening"

# Slow cold starts of the Java certvalidator (observed ~68 s to bind 7443,
# 70-120 s on slower hosts/VMs, plus test/overhead margin) must not make the
# first Squid start attempt fail. The helper's bounded default timeout
# therefore needs generous headroom, and the unit's start timeout must cover
# the whole ExecStartPre wait plus Squid's own startup (Type=notify otherwise
# defaults to 90 s and would kill the unit before the helper finishes waiting).
helper_timeout="$(grep -E '^timeout="\$\{EBLOCKER_CERTVALIDATOR_TIMEOUT:-[0-9]+\}"$' "$WAIT_SCRIPT" | sed -E 's/.*:-([0-9]+)\}"$/\1/')"
[[ "$helper_timeout" =~ ^[0-9]+$ ]] || \
    fail "wait helper does not define a numeric default EBLOCKER_CERTVALIDATOR_TIMEOUT"
(( helper_timeout >= 240 )) || \
    fail "wait helper default timeout ${helper_timeout}s is too short for slow certvalidator cold starts (need >=240s)"
unit_timeout_raw="$(unit_section "$UNIT" Service TimeoutStartSec)"
[[ "$unit_timeout_raw" =~ ^([0-9]+)s?$ ]] || \
    fail "squid.service does not define a numeric TimeoutStartSec (got '$unit_timeout_raw')"
unit_timeout="${BASH_REMATCH[1]}"
(( unit_timeout >= helper_timeout + 30 )) || \
    fail "squid.service TimeoutStartSec=${unit_timeout}s leaves no margin above wait helper timeout ${helper_timeout}s"
pass "wait helper allows ${helper_timeout}s for cold certvalidator start and squid.service TimeoutStartSec=${unit_timeout}s covers it with margin"

# --- Validator port coupling and helper behavior ---------------------------
validator_line="$(grep -E '^[[:space:]]*sslcrtvalidator_program[[:space:]]' "$TEMPLATE" | head -1)"
[[ -n "$validator_line" ]] || fail "squid.ssl.template has no sslcrtvalidator_program"
validator_host="$(awk '{print $(NF-1)}' <<<"$validator_line")"
validator_port="$(awk '{print $NF}' <<<"$validator_line")"
[[ "$validator_host" == "127.0.0.1" && "$validator_port" == "7443" ]] || \
    fail "unexpected sslcrtvalidator endpoint: $validator_host:$validator_port"
grep -Fq 'EBLOCKER_CERTVALIDATOR_PORT:-7443' "$WAIT_SCRIPT" || \
    fail "wait helper default port does not match sslcrtvalidator_program"
pass "squid config template and wait helper agree on 127.0.0.1:7443"

# Startup race reproduction: the port only opens after a delay.
port="$(free_port)"
python3 - "$port" <<'PY' &
import socket
import sys
import time

port = int(sys.argv[1])
time.sleep(0.7)
sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
sock.bind(("127.0.0.1", port))
sock.listen(4)
try:
    time.sleep(5)
finally:
    sock.close()
PY
LISTENER_PID=$!
start_ms="$(date +%s%3N)"
if ! EBLOCKER_CERTVALIDATOR_HOST=127.0.0.1 \
    EBLOCKER_CERTVALIDATOR_PORT="$port" \
    EBLOCKER_CERTVALIDATOR_TIMEOUT=5 \
    EBLOCKER_CERTVALIDATOR_INTERVAL=0.1 \
    "$WAIT_SCRIPT" >"$TMP_ROOT/wait-ready.out" 2>"$TMP_ROOT/wait-ready.err"; then
    cat "$TMP_ROOT/wait-ready.err" >&2
    fail "wait helper failed although the port opened before the timeout"
fi
end_ms="$(date +%s%3N)"
elapsed_ms=$((end_ms - start_ms))
((elapsed_ms >= 500)) || fail "wait helper returned before the listener was ready (${elapsed_ms} ms)"
kill "$LISTENER_PID" 2>/dev/null || true
wait "$LISTENER_PID" 2>/dev/null || true
LISTENER_PID=""
pass "wait helper blocks until the validator port accepts connections (${elapsed_ms} ms)"

# Timeout: an unreachable port must fail instead of letting Squid start.
port="$(free_port)"
start_ms="$(date +%s%3N)"
if EBLOCKER_CERTVALIDATOR_HOST=127.0.0.1 \
    EBLOCKER_CERTVALIDATOR_PORT="$port" \
    EBLOCKER_CERTVALIDATOR_TIMEOUT=1 \
    EBLOCKER_CERTVALIDATOR_INTERVAL=0.1 \
    "$WAIT_SCRIPT" >"$TMP_ROOT/wait-timeout.out" 2>"$TMP_ROOT/wait-timeout.err"; then
    fail "wait helper succeeded for an unreachable validator port"
fi
end_ms="$(date +%s%3N)"
elapsed_ms=$((end_ms - start_ms))
((elapsed_ms >= 800)) || fail "wait helper timed out too early (${elapsed_ms} ms)"
grep -Eqi 'not ready|timed out|timeout' "$TMP_ROOT/wait-timeout.err" || \
    fail "wait helper timeout did not print a diagnostic"
pass "wait helper fails with a diagnostic when the validator stays unreachable (${elapsed_ms} ms)"

printf 'All %d squid boot-race tests passed.\n' "$PASS_COUNT"
