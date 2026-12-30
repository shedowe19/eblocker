#!/usr/bin/env bash
# Tests for the developer mode privileged helper scripts:
# syntax, strict argument validation before any privileged action, stdin-only
# secret handling and allowlisted external tool invocations (via fake PATH).
set -euo pipefail
umask 022

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
SCRIPTS_DIR="$REPO_ROOT/eblocker-icapserver/src/main/package/scripts"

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
    if [[ -n "${TMP_ROOT:-}" && -d "$TMP_ROOT" ]]; then
        rm -rf "$TMP_ROOT"
    fi
    exit "$rc"
}

TMP_ROOT="$(mktemp -d "${TMPDIR:-/tmp}/developer-scripts-test.XXXXXX")"
chmod 0700 "$TMP_ROOT"
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

FAKEBIN="$TMP_ROOT/fakebin"
FAKE_DIR="$TMP_ROOT/fake-state"
FAKE_SHELL_TMP="$TMP_ROOT/tmp"
mkdir -p "$FAKEBIN" "$FAKE_DIR" "$FAKE_SHELL_TMP"
export TMPDIR="$FAKE_SHELL_TMP"

reset_fake() {
    rm -rf "$FAKE_DIR"
    mkdir -p "$FAKE_DIR"
}

write_fake() {
    local name="$1"
    local body="$2"
    printf '#!/bin/bash\n%s\n' "$body" > "$FAKEBIN/$name"
    chmod 0755 "$FAKEBIN/$name"
}

write_fake chpasswd '
: > "'"$FAKE_DIR"'/chpasswd.argv"
for a in "$@"; do printf "%s\n" "$a" >> "'"$FAKE_DIR"'/chpasswd.argv"; done
cat > "'"$FAKE_DIR"'/chpasswd.stdin"'
write_fake passwd 'printf "%s\n" "$*" >> "'"$FAKE_DIR"'/passwd.calls"'
write_fake ssh-keygen '
printf "%s\n" "$*" >> "'"$FAKE_DIR"'/ssh-keygen.calls"
if [ "${FAKE_SSH_KEYGEN_FAIL:-0}" = "1" ]; then exit 1; fi
exit 0'
write_fake systemctl '
printf "%s\n" "$*" >> "'"$FAKE_DIR"'/systemctl.calls"
case "$1" in
  show)
    printf "Id=%s.service\nActiveState=active\nSubState=running\nNRestarts=0\n" "$2"
    ;;
  is-enabled|is-active)
    exit 0
    ;;
esac
exit 0'
write_fake ss 'printf "LISTEN 0 128 0.0.0.0:22 0.0.0.0:*\n"'
write_fake tail '
printf "%s\n" "$*" >> "'"$FAKE_DIR"'/tail.calls"
printf "TAIL-OUTPUT\n"'
write_fake journalctl '
printf "%s\n" "$*" >> "'"$FAKE_DIR"'/journalctl.calls"
printf "JOURNAL-OUTPUT\n"'
write_fake squid_reconfigure 'printf "called\n" >> "'"$FAKE_DIR"'/squid_reconfigure.calls"'
write_fake ping '
printf "%s\n" "$*" >> "'"$FAKE_DIR"'/ping.calls"
printf "PING-OUTPUT\n"'
write_fake traceroute '
printf "%s\n" "$*" >> "'"$FAKE_DIR"'/traceroute.calls"
printf "TRACEROUTE-OUTPUT\n"'

run_script() {
    local script="$1"
    shift
    PATH="$FAKEBIN:$PATH" "$SCRIPTS_DIR/$script" "$@"
}

expect_failure() {
    local label="$1"
    shift
    if "$@" >/dev/null 2>&1; then
        fail "$label: expected non-zero exit"
    fi
}

# --- Syntax, executable bit and header checks ------------------------------
SCRIPTS=(
    developer_root_password
    developer_root_lock
    developer_ssh
    developer_ssh_keys
    developer_logs
    developer_services
    developer_debug
    developer_console
    developer_diag
)

for script in "${SCRIPTS[@]}"; do
    file="$SCRIPTS_DIR/$script"
    [[ -f "$file" ]] || fail "missing script: $file"
    [[ -x "$file" ]] || fail "script is not executable: $file"
    bash -n "$file" || fail "syntax error in $file"
    if grep -Eiq 'copyright|SPDX-License|EUPL' "$file"; then
        fail "$file must not contain a copyright/license header"
    fi
done
grep -Fq 'AuthorizedKeysFile /etc/ssh/eblocker-developer/authorized_keys' \
    "$SCRIPTS_DIR/developer_ssh" || fail "developer_ssh drop-in must use /etc/ssh/eblocker-developer/authorized_keys"
grep -Fq 'KEY_DIR=/etc/ssh/eblocker-developer' \
    "$SCRIPTS_DIR/developer_ssh_keys" || fail "developer_ssh_keys must use /etc/ssh/eblocker-developer"
pass "all developer scripts exist, are executable and syntactically valid"

# --- Invalid invocations fail without side effects -------------------------
reset_fake
expect_failure "developer_ssh invalid" run_script developer_ssh invalid
expect_failure "developer_ssh without action" run_script developer_ssh
[[ ! -e "$FAKE_DIR/systemctl.calls" ]] || fail "developer_ssh invalid called systemctl"
pass "developer_ssh rejects invalid actions"

reset_fake
expect_failure "logs invalid source" run_script developer_logs 'system;id' 100
expect_failure "logs extra arg" run_script developer_logs system 10 extra
expect_failure "logs non-numeric lines" run_script developer_logs system abc
[[ ! -e "$FAKE_DIR/tail.calls" && ! -e "$FAKE_DIR/journalctl.calls" ]] || fail "invalid developer_logs call invoked log command"
pass "developer_logs rejects invalid sources/arguments before reading logs"

reset_fake
expect_failure "services invalid unit" run_script developer_services restart '../etc'
expect_failure "services invalid action" run_script developer_services restart
[[ ! -e "$FAKE_DIR/systemctl.calls" ]] || fail "invalid developer_services call invoked systemctl"
pass "developer_services rejects invalid units before invoking systemctl"

reset_fake
expect_failure "debug invalid state" run_script developer_debug squid maybe
expect_failure "debug invalid service" run_script developer_debug unknown on
[[ ! -e "$FAKE_DIR/squid_reconfigure.calls" ]] || fail "invalid developer_debug call invoked squid_reconfigure"
pass "developer_debug rejects invalid service/state before side effects"

reset_fake
expect_failure "diag invalid host" run_script developer_diag ping 'x; id'
expect_failure "diag invalid kind" run_script developer_diag dns example.com
expect_failure "diag option-like host" run_script developer_diag ping -f
[[ ! -e "$FAKE_DIR/ping.calls" && ! -e "$FAKE_DIR/traceroute.calls" ]] || fail "invalid developer_diag call invoked command"
pass "developer_diag rejects invalid host/kind before invoking tools"

reset_fake
expect_failure "root_lock with arg" run_script developer_root_lock extra
[[ ! -e "$FAKE_DIR/passwd.calls" ]] || fail "invalid developer_root_lock called passwd"
expect_failure "console with arg" run_script developer_console extra
expect_failure "root_password with arg" run_script developer_root_password extra
pass "developer_root_lock/console/root_password reject unexpected arguments"

# --- developer_root_password: validation before chpasswd, stdin only --------
reset_fake
for bad in 'short' 'abcdefg' 'abcdefgh:ij'; do
    if printf '%s\n' "$bad" | run_script developer_root_password >/dev/null 2>&1; then
        fail "developer_root_password accepted invalid password"
    fi
done
if printf 'abcdefghij\nsecond\n' | run_script developer_root_password >/dev/null 2>&1; then
    fail "developer_root_password accepted multi-line password"
fi
if printf 'abcdefgh\tij\n' | run_script developer_root_password >/dev/null 2>&1; then
    fail "developer_root_password accepted control character"
fi
if printf '' | run_script developer_root_password >/dev/null 2>&1; then
    fail "developer_root_password accepted empty password"
fi
[[ ! -e "$FAKE_DIR/chpasswd.argv" && ! -e "$FAKE_DIR/chpasswd.stdin" ]] || fail "invalid root password reached chpasswd"
pass "developer_root_password rejects invalid input before calling chpasswd"

reset_fake
valid_password=' pa ss"w$rd!123 '
printf '%s\n' "$valid_password" | run_script developer_root_password >"$FAKE_DIR/out" 2>"$FAKE_DIR/err" \
    || fail "developer_root_password rejected a valid password"
[[ -f "$FAKE_DIR/chpasswd.stdin" ]] || fail "chpasswd was not called for valid password"
printf 'root:%s\n' "$valid_password" > "$FAKE_DIR/expected.stdin"
cmp -s "$FAKE_DIR/expected.stdin" "$FAKE_DIR/chpasswd.stdin" || fail "chpasswd did not receive root:<password> on stdin"
[[ ! -s "$FAKE_DIR/chpasswd.argv" ]] || fail "chpasswd received arguments"
if grep -Fq -- "$valid_password" "$FAKE_DIR/out" "$FAKE_DIR/err" "$FAKE_DIR/chpasswd.argv"; then
    fail "password leaked to output or argv"
fi
pass "developer_root_password passes valid password via stdin only"

# --- developer_ssh_keys: invalid lines never touch authorized_keys ----------
AUTH_KEYS=/etc/ssh/eblocker-developer/authorized_keys
auth_before_exists=0
auth_before_hash=""
if [[ -e "$AUTH_KEYS" ]]; then
    auth_before_exists=1
    auth_before_hash="$(sha256sum "$AUTH_KEYS" | awk '{print $1}')"
fi
assert_auth_unchanged() {
    if [[ "$auth_before_exists" = "1" ]]; then
        [[ -e "$AUTH_KEYS" ]] || fail "authorized_keys disappeared"
        local now
        now="$(sha256sum "$AUTH_KEYS" | awk '{print $1}')"
        [[ "$now" = "$auth_before_hash" ]] || fail "authorized_keys was modified"
    else
        [[ ! -e "$AUTH_KEYS" ]] || fail "authorized_keys was created"
    fi
}
reset_fake
if printf 'not-a-key\n' | run_script developer_ssh_keys set >/dev/null 2>&1; then
    fail "developer_ssh_keys accepted invalid line"
fi
assert_auth_unchanged
[[ ! -e "$FAKE_DIR/ssh-keygen.calls" ]] || fail "invalid key format reached ssh-keygen"

reset_fake
if printf 'ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl test@example\n' \
    | FAKE_SSH_KEYGEN_FAIL=1 run_script developer_ssh_keys set >/dev/null 2>&1; then
    fail "developer_ssh_keys accepted key rejected by ssh-keygen"
fi
[[ -s "$FAKE_DIR/ssh-keygen.calls" ]] || fail "developer_ssh_keys did not validate key with ssh-keygen"
assert_auth_unchanged
pass "developer_ssh_keys rejects invalid lines without touching authorized_keys"

# --- developer_logs: clamping and fixed commands ----------------------------
reset_fake
out="$(run_script developer_logs icapserver 10)" || fail "developer_logs icapserver failed"
[[ "$out" == "JOURNAL-OUTPUT" ]] || fail "developer_logs did not return journal output"
grep -Fxq -- '-u icapserver -n 50 --no-pager -o short-iso' "$FAKE_DIR/journalctl.calls" \
    || fail "developer_logs did not clamp lines to 50 with fixed journalctl args"

reset_fake
out="$(run_script developer_logs journal 99999)" || fail "developer_logs journal failed"
grep -Fxq -- '-n 500 --no-pager -o short-iso' "$FAKE_DIR/journalctl.calls" \
    || fail "developer_logs did not clamp lines to 500"
pass "developer_logs clamps lines and uses fixed journalctl arguments"

# --- developer_services: status parsing and restart -------------------------
reset_fake
out="$(run_script developer_services status)" || fail "developer_services status failed"
printf '%s\n' "$out" | grep -Fq $'icapserver\tactive\trunning\t0' \
    || fail "developer_services status output malformed: $out"
if printf '%s\n' "$out" | grep -q '\.service'; then
    fail "developer_services status must report short allowlisted unit names: $out"
fi
grep -Fq -- 'show icapserver' "$FAKE_DIR/systemctl.calls" || fail "developer_services status did not query systemctl show"

reset_fake
run_script developer_services restart icapserver >/dev/null || fail "developer_services restart failed"
grep -Fxq -- 'restart icapserver' "$FAKE_DIR/systemctl.calls" || fail "developer_services restart did not call systemctl restart"
pass "developer_services reports status and restarts allowlisted units"

# --- developer_debug: squid triggers squid_reconfigure ----------------------
reset_fake
run_script developer_debug squid on >/dev/null || fail "developer_debug squid on failed"
[[ -f "$FAKE_DIR/squid_reconfigure.calls" ]] || fail "developer_debug squid did not call squid_reconfigure"
reset_fake
run_script developer_debug squid off >/dev/null || fail "developer_debug squid off failed"
[[ -f "$FAKE_DIR/squid_reconfigure.calls" ]] || fail "developer_debug squid off did not call squid_reconfigure"
pass "developer_debug squid delegates to squid_reconfigure"

# --- developer_ssh status (read-only) ---------------------------------------
reset_fake
out="$(run_script developer_ssh status)" || fail "developer_ssh status failed"
for line in enabled running listening rootPasswordSet; do
    printf '%s\n' "$out" | grep -Eq "^${line}=[01]$" || fail "developer_ssh status missing ${line}: $out"
done
printf '%s\n' "$out" | grep -Fxq 'running=1' || fail "developer_ssh status did not report running=1"
printf '%s\n' "$out" | grep -Fxq 'listening=1' || fail "developer_ssh status did not report listening=1"
pass "developer_ssh status reports enabled/running/listening/rootPasswordSet"

# --- developer_diag: fixed ping/traceroute arguments ------------------------
reset_fake
out="$(run_script developer_diag ping example.com)" || fail "developer_diag ping failed"
[[ "$out" == "PING-OUTPUT" ]] || fail "developer_diag ping output mismatch"
grep -Fxq -- '-c 4 -W 2 example.com' "$FAKE_DIR/ping.calls" || fail "developer_diag ping arguments mismatch"

reset_fake
out="$(run_script developer_diag traceroute 192.168.1.1)" || fail "developer_diag traceroute failed"
[[ "$out" == "TRACEROUTE-OUTPUT" ]] || fail "developer_diag traceroute output mismatch"
grep -Fxq -- '-n -w 1 -m 16 192.168.1.1' "$FAKE_DIR/traceroute.calls" || fail "developer_diag traceroute arguments mismatch"
pass "developer_diag runs fixed ping/traceroute commands with validated host"

pass "all developer script tests passed (${PASS_COUNT} groups)"
