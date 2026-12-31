#!/usr/bin/env bash
# Sandboxed regression tests for eblocker-icapserver apply_network_configuration.
#
# The production script runs as root inside the icapserver ProtectSystem=strict
# sandbox. Here it is copied with all system paths redirected into a temporary
# directory so that validation, in-place resolver updates, rollback and error
# handling can be exercised without touching the host.
set -euo pipefail
umask 022

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
SOURCE_SCRIPT="$REPO_ROOT/eblocker-icapserver/src/main/package/scripts/apply_network_configuration"

PASS_COUNT=0
fail() {
    printf 'FAIL: %s\n' "$*" >&2
    exit 1
}
pass() {
    PASS_COUNT=$((PASS_COUNT + 1))
    printf 'PASS: %s\n' "$*"
}

[[ -f "$SOURCE_SCRIPT" ]] || fail "missing script: $SOURCE_SCRIPT"
bash -n "$SOURCE_SCRIPT" || fail "apply_network_configuration has invalid shell syntax"
pass "apply_network_configuration shell syntax is valid"

# Exported wrappers:
# - chown: the test may run as non-root in CI, where chown root:root is not
#   permitted; calls are logged and verified, and actually applied only as root.
# - dd/mv: allow injecting a single write or rename failure to test rollback.
chown() {
    if [[ -n "${CHOWN_LOG:-}" ]]; then
        printf '%s\n' "$*" >> "$CHOWN_LOG"
    fi
    if [[ "$(id -u)" -eq 0 ]]; then
        command chown "$@"
    fi
}
export -f chown

dd() {
    if [[ -n "${DD_FAIL_PATTERN:-}" && "$*" == *"$DD_FAIL_PATTERN"* ]]; then
        local count=0
        if [[ -n "${DD_FAIL_COUNT_FILE:-}" && -f "$DD_FAIL_COUNT_FILE" ]]; then
            count="$(<"$DD_FAIL_COUNT_FILE")"
        fi
        local max="${DD_FAIL_MAX:-1}"
        if (( count < max )); then
            if [[ -n "${DD_FAIL_COUNT_FILE:-}" ]]; then
                printf '%s\n' "$((count + 1))" > "$DD_FAIL_COUNT_FILE"
            fi
            return 1
        fi
    fi
    command dd "$@"
}
export -f dd

mv() {
    if [[ -n "${FAIL_MV_PATTERN:-}" && "$*" == *"$FAIL_MV_PATTERN"* ]]; then
        return 1
    fi
    command mv "$@"
}
export -f mv

TMP_ROOT="$(mktemp -d "${TMPDIR:-/tmp}/apply-network-config-test.XXXXXX")"
trap 'rm -rf "$TMP_ROOT"' EXIT

CASE_DIR=""
PATCHED=""

new_sandbox() {
    local name="$1"
    CASE_DIR="$TMP_ROOT/$name"
    mkdir -p "$CASE_DIR/etc/network" "$CASE_DIR/conf" "$CASE_DIR/run" "$CASE_DIR/var/lib/ntp"
    printf 'nameserver 9.9.9.9\n' > "$CASE_DIR/etc/resolv.conf"
    chmod 0644 "$CASE_DIR/etc/resolv.conf"
    printf 'auto eth0\niface eth0 inet static\n' > "$CASE_DIR/etc/network/interfaces"
    chmod 0644 "$CASE_DIR/etc/network/interfaces"
    printf 'auto eth0\niface eth0 inet static\n    address 192.0.2.10\n' > "$CASE_DIR/conf/interfaces"
    printf 'nameserver 1.1.1.1\n' > "$CASE_DIR/conf/resolv.conf"
    printf 'old\n' > "$CASE_DIR/var/lib/ntp/ntp.conf.dhcp"
    unset DD_FAIL_PATTERN DD_FAIL_COUNT_FILE DD_FAIL_MAX FAIL_MV_PATTERN CHOWN_LOG || true
    export CHOWN_LOG="$CASE_DIR/chown.log"
    : > "$CHOWN_LOG"

    PATCHED="$CASE_DIR/apply_network_configuration"
    sed \
        -e "s#/opt/eblocker-icap/network#$CASE_DIR/conf#g" \
        -e "s#/etc/network#$CASE_DIR/etc/network#g" \
        -e "s#/etc/resolv.conf#$CASE_DIR/etc/resolv.conf#g" \
        -e "s#/run/eblocker-resolver\\.#$CASE_DIR/run/eblocker-resolver.#g" \
        -e "s#/var/lib/ntp#$CASE_DIR/var/lib/ntp#g" \
        "$SOURCE_SCRIPT" > "$PATCHED"
    chmod +x "$PATCHED"
}

run_script() {
    local status=0
    if bash "$PATCHED" >"$CASE_DIR/output.log" 2>&1; then
        status=0
    else
        status=$?
    fi
    return "$status"
}

assert_equals() {
    local actual="$1" expected="$2" message="$3"
    [[ "$actual" == "$expected" ]] || fail "$message (got '$actual', expected '$expected')"
}

assert_run_dir_empty() {
    local entries
    entries="$(ls -A "$CASE_DIR/run")"
    [[ -z "$entries" ]] || fail "leftover files in sandbox /run: $entries"
}

assert_resolver_unchanged() {
    local expected="$1"
    assert_equals "$(cat "$CASE_DIR/etc/resolv.conf")" "$expected" "resolv.conf content changed"
}

assert_interfaces_unchanged() {
    [[ -f "$CASE_DIR/etc/network/interfaces" ]] || fail "interfaces target disappeared"
    assert_equals "$(cat "$CASE_DIR/etc/network/interfaces")" \
        "auto eth0
iface eth0 inet static" "interfaces target changed"
    [[ -f "$CASE_DIR/conf/interfaces" ]] || fail "staging interfaces was consumed on failure"
}

# 1. Valid IPv4 resolver: in-place update keeps inode/mode, interfaces installed.
new_sandbox ipv4
inode_before="$(stat -c '%i' "$CASE_DIR/etc/resolv.conf")"
printf 'nameserver 1.1.1.1\nnameserver 8.8.8.8\n' > "$CASE_DIR/conf/resolv.conf"
run_script || fail "valid IPv4 resolver failed: $(cat "$CASE_DIR/output.log")"
assert_equals "$(cat "$CASE_DIR/etc/resolv.conf")" \
    "nameserver 1.1.1.1
nameserver 8.8.8.8" "IPv4 resolver content mismatch"
assert_equals "$(stat -c '%i' "$CASE_DIR/etc/resolv.conf")" "$inode_before" "IPv4 update replaced inode"
assert_equals "$(stat -c '%a' "$CASE_DIR/etc/resolv.conf")" "644" "IPv4 resolver mode mismatch"
grep -Fq "root:root $CASE_DIR/etc/resolv.conf" "$CHOWN_LOG" || fail "resolver chown root:root not called"
assert_equals "$(cat "$CASE_DIR/etc/network/interfaces")" \
    "auto eth0
iface eth0 inet static
    address 192.0.2.10" "interfaces content mismatch"
grep -Fq "root:root $CASE_DIR/etc/network/interfaces" "$CHOWN_LOG" || fail "interfaces chown root:root not called"
[[ ! -e "$CASE_DIR/conf/resolv.conf" ]] || fail "staging resolver not removed after success"
[[ ! -e "$CASE_DIR/conf/interfaces" ]] || fail "staging interfaces not moved after success"
[[ ! -e "$CASE_DIR/var/lib/ntp/ntp.conf.dhcp" ]] || fail "ntp dhcp file not removed for static interfaces"
assert_run_dir_empty
pass "valid IPv4 resolver is applied in place (inode/mode preserved) and interfaces installed"

# 2. Valid IPv6 and mixed resolver lines.
new_sandbox ipv6
inode_before="$(stat -c '%i' "$CASE_DIR/etc/resolv.conf")"
printf 'nameserver 2001:db8::53\nnameserver 127.0.0.1\n' > "$CASE_DIR/conf/resolv.conf"
run_script || fail "valid IPv6 resolver failed: $(cat "$CASE_DIR/output.log")"
assert_equals "$(cat "$CASE_DIR/etc/resolv.conf")" \
    "nameserver 2001:db8::53
nameserver 127.0.0.1" "IPv6 resolver content mismatch"
assert_equals "$(stat -c '%i' "$CASE_DIR/etc/resolv.conf")" "$inode_before" "IPv6 update replaced inode"
assert_run_dir_empty
pass "valid IPv6 and mixed resolver lines are applied in place"

# 3. Empty resolver (e.g. automatic network without gateway/nameservers).
new_sandbox empty-resolver
inode_before="$(stat -c '%i' "$CASE_DIR/etc/resolv.conf")"
: > "$CASE_DIR/conf/resolv.conf"
run_script || fail "empty resolver staging failed: $(cat "$CASE_DIR/output.log")"
[[ -f "$CASE_DIR/etc/resolv.conf" && ! -s "$CASE_DIR/etc/resolv.conf" ]] || fail "resolver not truncated to empty"
assert_equals "$(stat -c '%i' "$CASE_DIR/etc/resolv.conf")" "$inode_before" "empty update replaced inode"
[[ ! -e "$CASE_DIR/conf/resolv.conf" ]] || fail "staging resolver not removed"
pass "empty resolver staging is accepted and applied in place"

# 4. Invalid resolver content must fail before any system file is touched.
invalid_cases=(
    "nameserver null"
    "nameserver 2001:db8:::1"
    "nameserver 1::2::3"
    "nameserver 1:2:3:4:5:6:7:8:9"
    "nameserver 12345::1"
    "nameserver 1.2.3.256"
    "nameserver 1.2.3"
    "nameserver 1.1.1.1 extra"
    "nameserver fe80::1%eth0"
    "nameserver 2001:db8::53:"
    "# comment"
)
for content in "${invalid_cases[@]}"; do
    new_sandbox "invalid-${PASS_COUNT}-${RANDOM}"
    printf '%s\n' "$content" > "$CASE_DIR/conf/resolv.conf"
    if run_script; then
        fail "invalid resolver accepted: '$content'"
    fi
    assert_resolver_unchanged "nameserver 9.9.9.9"
    assert_interfaces_unchanged
    [[ -f "$CASE_DIR/conf/resolv.conf" ]] || fail "staging resolver removed on invalid input: '$content'"
    assert_run_dir_empty
    if grep -Fq "$CASE_DIR/etc/network/interfaces" "$CHOWN_LOG"; then
        fail "interfaces were touched despite invalid resolver: '$content'"
    fi
done
pass "invalid resolver lines (incl. 'nameserver null' and malformed IPv6) fail before interfaces are touched"

# 5. Oversized staging resolver (> 4096 bytes) is rejected before any mutation.
new_sandbox oversized
{
    for _ in $(seq 1 300); do printf 'nameserver 1.1.1.1\n'; done
} > "$CASE_DIR/conf/resolv.conf"
if run_script; then
    fail "oversized resolver staging accepted"
fi
assert_resolver_unchanged "nameserver 9.9.9.9"
assert_interfaces_unchanged
assert_run_dir_empty
pass "resolver staging larger than 4096 bytes is rejected before any mutation"

# 6. Symlinked /etc/resolv.conf target is rejected before any mutation.
new_sandbox symlink-target
mv "$CASE_DIR/etc/resolv.conf" "$CASE_DIR/outside-resolv.conf"
ln -s "$CASE_DIR/outside-resolv.conf" "$CASE_DIR/etc/resolv.conf"
if run_script; then
    fail "symlink resolver target accepted"
fi
[[ -L "$CASE_DIR/etc/resolv.conf" ]] || fail "resolver target symlink was replaced"
assert_equals "$(cat "$CASE_DIR/outside-resolv.conf")" "nameserver 9.9.9.9" "symlink target was modified"
assert_interfaces_unchanged
assert_run_dir_empty
pass "symlinked resolver target is rejected without modifying link target or interfaces"

# 7. Missing /etc/resolv.conf is created on success.
new_sandbox missing-target
rm -f "$CASE_DIR/etc/resolv.conf"
printf 'nameserver 2001:db8::53\n' > "$CASE_DIR/conf/resolv.conf"
run_script || fail "missing resolver target was not created: $(cat "$CASE_DIR/output.log")"
assert_equals "$(cat "$CASE_DIR/etc/resolv.conf")" "nameserver 2001:db8::53" "created resolver content mismatch"
assert_equals "$(stat -c '%a' "$CASE_DIR/etc/resolv.conf")" "644" "created resolver mode mismatch"
grep -Fq "root:root $CASE_DIR/etc/resolv.conf" "$CHOWN_LOG" || fail "created resolver chown root:root not called"
[[ ! -e "$CASE_DIR/conf/interfaces" ]] || fail "interfaces not installed with created resolver"
pass "missing resolver target is created with mode 0644 and applied together with interfaces"

# 8. Missing /etc/resolv.conf with invalid staging: nothing is created or replaced.
new_sandbox missing-target-invalid
rm -f "$CASE_DIR/etc/resolv.conf"
printf 'nameserver null\n' > "$CASE_DIR/conf/resolv.conf"
if run_script; then
    fail "invalid resolver with missing target accepted"
fi
[[ ! -e "$CASE_DIR/etc/resolv.conf" ]] || fail "resolver target was created on invalid input"
assert_interfaces_unchanged
assert_run_dir_empty
pass "missing resolver target with invalid staging fails before creating or replacing files"

# 9. Write failure rolls back previous resolver content and mode; interfaces untouched.
new_sandbox rollback-write
chmod 0600 "$CASE_DIR/etc/resolv.conf"
inode_before="$(stat -c '%i' "$CASE_DIR/etc/resolv.conf")"
export DD_FAIL_PATTERN="of=$CASE_DIR/etc/resolv.conf"
export DD_FAIL_COUNT_FILE="$CASE_DIR/dd-fail-count"
export DD_FAIL_MAX=1
if run_script; then
    fail "injected resolver write failure was ignored"
fi
assert_equals "$(cat "$CASE_DIR/etc/resolv.conf")" "nameserver 9.9.9.9" "rollback did not restore previous resolver"
assert_equals "$(stat -c '%a' "$CASE_DIR/etc/resolv.conf")" "600" "rollback did not restore previous mode"
assert_equals "$(stat -c '%i' "$CASE_DIR/etc/resolv.conf")" "$inode_before" "rollback replaced inode"
assert_interfaces_unchanged
[[ -f "$CASE_DIR/conf/resolv.conf" ]] || fail "staging resolver removed after failed write"
assert_run_dir_empty
pass "resolver write failure restores previous content and mode without touching interfaces"

# 10. Failed rollback is reported explicitly and still leaves interfaces untouched.
new_sandbox rollback-fails
export DD_FAIL_PATTERN="of=$CASE_DIR/etc/resolv.conf"
unset DD_FAIL_COUNT_FILE || true
export DD_FAIL_MAX=99
if run_script; then
    fail "injected resolver write+rollback failure was ignored"
fi
grep -Fq "failed to restore previous " "$CASE_DIR/output.log" \
    || fail "failed rollback was not reported: $(cat "$CASE_DIR/output.log")"
assert_interfaces_unchanged
assert_run_dir_empty
pass "failed resolver rollback is reported and interfaces remain untouched"

# 11. Interface move failure rolls back the already written resolver.
new_sandbox rollback-interfaces
chmod 0640 "$CASE_DIR/etc/resolv.conf"
inode_before="$(stat -c '%i' "$CASE_DIR/etc/resolv.conf")"
printf 'nameserver 1.0.0.1\n' > "$CASE_DIR/conf/resolv.conf"
export FAIL_MV_PATTERN="$CASE_DIR/etc/network/"
if run_script; then
    fail "injected interfaces move failure was ignored"
fi
assert_equals "$(cat "$CASE_DIR/etc/resolv.conf")" "nameserver 9.9.9.9" "resolver not rolled back after interfaces failure"
assert_equals "$(stat -c '%a' "$CASE_DIR/etc/resolv.conf")" "640" "resolver mode not restored after interfaces failure"
assert_equals "$(stat -c '%i' "$CASE_DIR/etc/resolv.conf")" "$inode_before" "rollback replaced inode"
assert_interfaces_unchanged
[[ -f "$CASE_DIR/conf/resolv.conf" ]] || fail "staging resolver removed after interfaces failure"
assert_run_dir_empty
pass "interfaces failure rolls back resolver to previous content, mode and inode"

# 12. DHCP interfaces keep /var/lib/ntp/ntp.conf.dhcp (existing cleanup semantics).
new_sandbox dhcp
printf 'auto eth0\niface eth0 inet dhcp\n' > "$CASE_DIR/conf/interfaces"
run_script || fail "DHCP interfaces failed: $(cat "$CASE_DIR/output.log")"
[[ -f "$CASE_DIR/var/lib/ntp/ntp.conf.dhcp" ]] || fail "ntp dhcp file removed for dhcp interfaces"
assert_equals "$(cat "$CASE_DIR/etc/network/interfaces")" \
    "auto eth0
iface eth0 inet dhcp" "DHCP interfaces content mismatch"
pass "DHCP interfaces preserve ntp.conf.dhcp"

printf 'All %d apply_network_configuration tests passed.\n' "$PASS_COUNT"
