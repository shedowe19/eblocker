#!/usr/bin/env bash
# Regression tests for the QUIC proxy start condition on the eBlocker CA files:
#  - eblocker-quic-proxy.service is condition-gated on the exact CA cert/key
#    paths passed in ExecStart so a fresh image without SSL/CA is skipped
#    cleanly instead of restart-looping with Missing-CA;
#  - eblocker-quic-proxy.path activates the service when the CA files appear;
#  - packaging and build scripts install, enable and verify the path unit.
#
# SPDX-License-Identifier: EUPL-1.2

set -euo pipefail
umask 022

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
UNIT="$REPO_ROOT/eblocker-icapserver/src/main/package/systemd/eblocker-quic-proxy.service"
PATH_UNIT="$REPO_ROOT/eblocker-icapserver/src/main/package/systemd/eblocker-quic-proxy.path"
POSTINST="$REPO_ROOT/eblocker-icapserver/src/deb/control/postinst"
PRERM="$REPO_ROOT/eblocker-icapserver/src/deb/control/prerm"
POSTRM="$REPO_ROOT/eblocker-icapserver/src/deb/control/postrm"
VM_SCRIPT="$REPO_ROOT/tools/vm/build-vm-image.sh"
RPI_SCRIPT="$REPO_ROOT/tools/rpi/build-rpi-image.sh"
VERIFY_WORKFLOW="$REPO_ROOT/.github/workflows/verify.yml"
RELEASE_WORKFLOW="$REPO_ROOT/.github/workflows/release.yml"

EXPECTED_CERT="/opt/eblocker-icap/keys/ssl/eblocker.cert"
EXPECTED_KEY="/opt/eblocker-icap/keys/ssl/eblocker.key"

PASS_COUNT=0
RUNTIME_DIR=""
RUNTIME_UNIT=""

fail() {
    printf 'FAIL: %s\n' "$*" >&2
    exit 1
}

pass() {
    PASS_COUNT=$((PASS_COUNT + 1))
    printf 'PASS: %s\n' "$*"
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

finish_cleanup() {
    local rc=$?
    trap - EXIT
    if [[ -n "$RUNTIME_UNIT" ]]; then
        systemctl stop "$RUNTIME_UNIT.path" >/dev/null 2>&1 || true
        systemctl stop "$RUNTIME_UNIT.service" >/dev/null 2>&1 || true
        rm -f "/run/systemd/system/$RUNTIME_UNIT.path" "/run/systemd/system/$RUNTIME_UNIT.service"
        systemctl daemon-reload >/dev/null 2>&1 || true
    fi
    if [[ -n "$RUNTIME_DIR" && -d "$RUNTIME_DIR" ]]; then
        rm -rf "$RUNTIME_DIR"
    fi
    exit "$rc"
}
trap finish_cleanup EXIT

# --- Service condition matches the real CA paths ---------------------------
[[ -f "$UNIT" ]] || fail "missing QUIC proxy service unit: $UNIT"
[[ -f "$PATH_UNIT" ]] || fail "missing QUIC proxy path unit: $PATH_UNIT"
exec_start="$(unit_section "$UNIT" Service ExecStart)"
[[ -n "$exec_start" ]] || fail "QUIC proxy service unit has no ExecStart"
cert_path="$(awk '{ for (i = 1; i <= NF; i++) if ($i == "-ca-cert") print $(i + 1) }' <<<"$exec_start")"
key_path="$(awk '{ for (i = 1; i <= NF; i++) if ($i == "-ca-key") print $(i + 1) }' <<<"$exec_start")"
[[ "$cert_path" == "$EXPECTED_CERT" ]] || fail "unexpected QUIC proxy -ca-cert path: '$cert_path'"
[[ "$key_path" == "$EXPECTED_KEY" ]] || fail "unexpected QUIC proxy -ca-key path: '$key_path'"
unit_has "$UNIT" Unit "ConditionPathExists=$cert_path" || \
    fail "QUIC proxy service is not condition-gated on $cert_path"
unit_has "$UNIT" Unit "ConditionPathExists=$key_path" || \
    fail "QUIC proxy service is not condition-gated on $key_path"
if unit_section "$UNIT" Service ConditionPathExists | grep -q .; then
    fail "ConditionPathExists must be in [Unit], not [Service]"
fi
pass "QUIC proxy service conditions match the ExecStart CA cert/key paths"

# --- Path unit starts the service once both CA files are written -----------
unit_has "$PATH_UNIT" Path "PathChanged=$cert_path" || \
    fail "QUIC path unit does not watch $cert_path"
unit_has "$PATH_UNIT" Path "PathChanged=$key_path" || \
    fail "QUIC path unit does not watch $key_path"
if unit_section "$PATH_UNIT" Path PathExists | grep -q .; then
    fail "QUIC path unit must use PathChanged (PathExists re-triggers while the condition is unmet)"
fi
unit_has "$PATH_UNIT" Path 'Unit=eblocker-quic-proxy.service' || \
    fail "QUIC path unit does not target eblocker-quic-proxy.service"
unit_has "$PATH_UNIT" Install 'WantedBy=multi-user.target' || \
    fail "QUIC path unit is not enabled via multi-user.target"
pass "QUIC path unit watches both CA files and activates the proxy service"

# --- Packaging/install scripts enable and remove the path unit -------------
grep -Fq 'systemctl enable eblocker-quic-proxy.path' "$POSTINST" || \
    fail "icapserver postinst does not enable eblocker-quic-proxy.path"
grep -Fq 'systemctl restart eblocker-quic-proxy.path || true' "$POSTINST" || \
    fail "icapserver postinst does not activate eblocker-quic-proxy.path"
grep -Fq 'systemctl stop eblocker-quic-proxy.path || true' "$PRERM" || \
    fail "icapserver prerm does not stop eblocker-quic-proxy.path"
grep -Fq 'systemctl disable eblocker-quic-proxy.path || true' "$POSTRM" || \
    fail "icapserver postrm does not disable eblocker-quic-proxy.path"
pass "icapserver packaging enables, activates and removes the QUIC path unit"

# --- CI workflows, VM and RPi builds verify the path unit ------------------
grep -Fq 'lib/systemd/system/eblocker-quic-proxy.path' "$VERIFY_WORKFLOW" || \
    fail "verify workflow does not check the packaged QUIC path unit"
grep -Fq 'lib/systemd/system/eblocker-quic-proxy.path' "$RELEASE_WORKFLOW" || \
    fail "release workflow does not check the packaged QUIC path unit"
for script in "$VM_SCRIPT" "$RPI_SCRIPT"; do
    grep -Fq 'eblocker-quic-proxy.path' "$script" || \
        fail "$(basename "$script") does not verify/enable eblocker-quic-proxy.path"
    grep -Fq "ConditionPathExists=$EXPECTED_CERT" "$script" || \
        fail "$(basename "$script") does not verify the QUIC CA cert condition"
    grep -Fq "ConditionPathExists=$EXPECTED_KEY" "$script" || \
        fail "$(basename "$script") does not verify the QUIC CA key condition"
done
pass "verify/release workflows and VM/RPi build scripts cover the QUIC path unit and conditions"

# --- QUIC proxy 4.6.10 download-gating/RESPMOD/ECH/0-RTT dependency and documentation contract
GO_MOD="$REPO_ROOT/eblocker-quic-proxy/go.mod"
QUIC_README="$REPO_ROOT/eblocker-quic-proxy/README.md"
[[ -f "$GO_MOD" ]] || fail "missing QUIC proxy go.mod: $GO_MOD"
[[ -f "$QUIC_README" ]] || fail "missing QUIC proxy README: $QUIC_README"
grep -Fq 'go 1.27.5' "$GO_MOD" || fail "QUIC proxy go.mod must require Go 1.27.5"
grep -Fq 'github.com/quic-go/quic-go v0.61.0' "$GO_MOD" || \
    fail "QUIC proxy go.mod must pin quic-go v0.61.0"
grep -Fq 'github.com/quic-go/webtransport-go v0.12.0' "$GO_MOD" || \
    fail "QUIC proxy go.mod must pin webtransport-go v0.12.0"
for marker in \
    'Extended CONNECT – WebSocket' \
    'Extended CONNECT – WebTransport' \
    'allow0rtt' \
    'Allow0RTT=true' \
    'retry_configs' \
    '405 Method Not Allowed' \
    '-tunnel-idle-timeout' \
    '-max-tunnel-streams' \
    '-max-tunnel-datagram-size' \
    'exakt der gesendeten Handshake-Antwort' \
    'Policy-Ersatzantwort' \
    'fehlendem/leerem' \
    'Content-Disposition: attachment' \
    '-max-icap-body' \
    'fail closed'; do
    grep -Fqi -- "$marker" "$QUIC_README" || \
        fail "QUIC proxy README does not document $marker"
done
pass "QUIC proxy go.mod and README document tunnel, WebTransport, 0-RTT and ECH contracts"

# --- Optional runtime check with real systemd (root + systemd only) --------
if [[ "$(id -u)" -eq 0 && -d /run/systemd/system ]] && command -v systemctl >/dev/null 2>&1; then
    RUNTIME_DIR="$(mktemp -d "${TMPDIR:-/tmp}/quic-proxy-unit-test.XXXXXX")"
    RUNTIME_UNIT="eblocker-quic-proxy-selftest-$$"
    runtime_cert="$RUNTIME_DIR/eblocker.cert"
    runtime_key="$RUNTIME_DIR/eblocker.key"
    cat > "/run/systemd/system/$RUNTIME_UNIT.service" <<EOF
[Unit]
Description=QUIC proxy start-condition selftest
ConditionPathExists=$runtime_cert
ConditionPathExists=$runtime_key

[Service]
Type=simple
ExecStart=/bin/sleep 30
EOF
    cat > "/run/systemd/system/$RUNTIME_UNIT.path" <<EOF
[Unit]
Description=QUIC proxy CA path selftest

[Path]
PathChanged=$runtime_cert
PathChanged=$runtime_key
Unit=$RUNTIME_UNIT.service

[Install]
WantedBy=multi-user.target
EOF
    systemctl daemon-reload
    systemctl start "$RUNTIME_UNIT.path" >/dev/null
    [[ "$(systemctl is-active "$RUNTIME_UNIT.path")" == "active" ]] || fail "runtime path unit did not become active"
    # One CA file only: the condition skips the service and the path unit stays active (no trigger loop).
    touch "$runtime_cert"
    sleep 0.3
    [[ "$(systemctl is-active "$RUNTIME_UNIT.service" || true)" == "inactive" ]] || \
        fail "runtime service started with only the CA certificate present"
    [[ "$(systemctl is-active "$RUNTIME_UNIT.path")" == "active" ]] || \
        fail "runtime path unit left active state after skipped condition"
    # Second CA file appears: the path unit triggers the service.
    touch "$runtime_key"
    started=0
    for _ in $(seq 1 20); do
        if [[ "$(systemctl is-active "$RUNTIME_UNIT.service" || true)" == "active" ]]; then
            started=1
            break
        fi
        sleep 0.1
    done
    [[ "$started" -eq 1 ]] || fail "runtime path unit did not start the service after both CA files were written"
    # Stopping the service while the CA files still exist must not loop-restart it.
    systemctl stop "$RUNTIME_UNIT.service" >/dev/null 2>&1 || true
    sleep 0.3
    [[ "$(systemctl is-active "$RUNTIME_UNIT.service" || true)" == "inactive" ]] || \
        fail "runtime path unit restarted a manually stopped service with existing CA files"
    # Removing and recreating the CA files triggers the service again.
    rm -f "$runtime_cert" "$runtime_key"
    sleep 0.2
    ( umask 077; printf 'key\n' > "$runtime_key" )
    ( umask 077; printf 'cert\n' > "$runtime_cert" )
    started=0
    for _ in $(seq 1 20); do
        if [[ "$(systemctl is-active "$RUNTIME_UNIT.service" || true)" == "active" ]]; then
            started=1
            break
        fi
        sleep 0.1
    done
    [[ "$started" -eq 1 ]] || fail "runtime path unit did not start the service after CA files were recreated"
    systemctl stop "$RUNTIME_UNIT.path" >/dev/null 2>&1 || true
    systemctl stop "$RUNTIME_UNIT.service" >/dev/null 2>&1 || true
    pass "systemd runtime check: ConditionPathExists + PathChanged starts on CA creation without trigger loops"
else
    printf 'SKIP: systemd runtime check requires root and a running systemd\n'
fi

printf 'All %d QUIC proxy unit tests passed.\n' "$PASS_COUNT"
