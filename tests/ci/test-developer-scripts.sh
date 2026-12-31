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

write_bin() {
    local bin_dir="$1"
    local name="$2"
    local body="$3"
    mkdir -p "$bin_dir"
    printf '#!/bin/bash\n%s\n' "$body" > "$bin_dir/$name"
    chmod 0755 "$bin_dir/$name"
}

write_fake chpasswd '
: > "'"$FAKE_DIR"'/chpasswd.argv"
for a in "$@"; do printf "%s\n" "$a" >> "'"$FAKE_DIR"'/chpasswd.argv"; done
cat > "'"$FAKE_DIR"'/chpasswd.stdin"'
write_fake passwd 'printf "%s\n" "$*" >> "'"$FAKE_DIR"'/passwd.calls"'
write_fake systemd-run '
printf "%s\n" "$*" >> "'"$FAKE_DIR"'/systemd-run.calls"
stdin_file=""
while [ "$#" -gt 0 ]; do
    case "$1" in
        --quiet|--wait|--collect|--pipe) shift ;;
        --property=StandardInput=file:*)
            stdin_file="${1#--property=StandardInput=file:}"
            shift ;;
        --property=*) shift ;;
        --) shift; break ;;
        *) break ;;
    esac
done
if [ -n "$stdin_file" ]; then
    [ -f "$stdin_file" ] || { echo "missing stdin file" >&2; exit 1; }
    "$@" < "$stdin_file"
else
    "$@"
fi'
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
    developer_shadow_lock
    developer_boot_guard
    developer_ssh
    developer_ssh_keys
    developer_logs
    developer_services
    developer_debug
    developer_console
    developer_console_stop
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
for extra_script in \
    "$REPO_ROOT/tools/license-server/setup-server.sh" \
    "$REPO_ROOT/workflows/proxmox/configure-shieldpm-license.sh"; do
    [[ -f "$extra_script" ]] || fail "missing script: $extra_script"
    bash -n "$extra_script" || fail "syntax error in $extra_script"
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
expect_failure "root_lock bad root" run_script developer_root_lock --root
expect_failure "shadow_lock with arg" run_script developer_shadow_lock extra
expect_failure "shadow_lock bad root" run_script developer_shadow_lock --root "$TMP_ROOT/does-not-exist"
expect_failure "boot_guard with arg" run_script developer_boot_guard extra
expect_failure "boot_guard bad root" run_script developer_boot_guard --root "$TMP_ROOT/does-not-exist"
[[ ! -e "$FAKE_DIR/systemctl.calls" ]] || fail "invalid developer guard/root_lock invocation called systemctl"
expect_failure "console with arg" run_script developer_console extra
expect_failure "root_password with arg" run_script developer_root_password extra
pass "developer guard/root_lock/console/root_password reject unexpected arguments"

# --- developer_shadow_lock: remove root hash from shadow and shadow- -------
# Tests run as an unprivileged user on a temporary root directory.
SHADOW_ROOT="$TMP_ROOT/shadow-root"
mkdir -p "$SHADOW_ROOT/etc"
printf 'root:$6$current$secret:19000:0:99999:7:::\nicapd:!:19000:0:99999:7:::\n' > "$SHADOW_ROOT/etc/shadow"
chmod 0640 "$SHADOW_ROOT/etc/shadow"
printf 'root:!$6$backup$old:18000:0:99999:7:::\nicapd:!:18000:0:99999:7:::\n' > "$SHADOW_ROOT/etc/shadow-"
chmod 0600 "$SHADOW_ROOT/etc/shadow-"
reset_fake
"$SCRIPTS_DIR/developer_shadow_lock" --root "$SHADOW_ROOT" || fail "developer_shadow_lock failed"
[[ "$(awk -F: '$1=="root"{print $2}' "$SHADOW_ROOT/etc/shadow")" = "!" ]] \
    || fail "developer_shadow_lock did not clear root hash in /etc/shadow"
[[ "$(awk -F: '$1=="root"{print $2}' "$SHADOW_ROOT/etc/shadow-")" = "!" ]] \
    || fail "developer_shadow_lock did not clear root hash in /etc/shadow-"
grep -Fxq 'icapd:!:19000:0:99999:7:::' "$SHADOW_ROOT/etc/shadow" \
    || fail "developer_shadow_lock changed a non-root shadow entry"
[[ "$(stat -c '%a' "$SHADOW_ROOT/etc/shadow")" = "640" ]] \
    || fail "developer_shadow_lock did not preserve /etc/shadow mode"
[[ "$(stat -c '%a' "$SHADOW_ROOT/etc/shadow-")" = "600" ]] \
    || fail "developer_shadow_lock did not preserve /etc/shadow- mode"
rm -f "$SHADOW_ROOT/etc/shadow-"
"$SCRIPTS_DIR/developer_shadow_lock" --root "$SHADOW_ROOT" \
    || fail "developer_shadow_lock failed without shadow- backup"
[[ "$(awk -F: '$1=="root"{print $2}' "$SHADOW_ROOT/etc/shadow")" = "!" ]]

BROKEN_SHADOW="$TMP_ROOT/shadow-broken"
mkdir -p "$BROKEN_SHADOW/etc"
if "$SCRIPTS_DIR/developer_shadow_lock" --root "$BROKEN_SHADOW" >/dev/null 2>&1; then
    fail "developer_shadow_lock succeeded without /etc/shadow"
fi
printf 'icapd:!:19000:0:99999:7:::\n' > "$BROKEN_SHADOW/etc/shadow"
if "$SCRIPTS_DIR/developer_shadow_lock" --root "$BROKEN_SHADOW" >/dev/null 2>&1; then
    fail "developer_shadow_lock succeeded without root entry"
fi
grep -Fxq 'icapd:!:19000:0:99999:7:::' "$BROKEN_SHADOW/etc/shadow" \
    || fail "developer_shadow_lock modified shadow without root entry"
pass "developer_shadow_lock removes root hashes from shadow and shadow- preserving other entries/modes"

# --- developer_root_lock: transient systemd units and direct fallback -------
create_lock_root() {
    local root="$1"
    rm -rf "$root"
    mkdir -p "$root/etc" "$root/root/.ssh"
    printf 'root:$6$current$secret:19000:0:99999:7:::\nicapd:!:19000:0:99999:7:::\n' > "$root/etc/shadow"
    printf 'root:$6$backup$old:18000:0:99999:7:::\nicapd:!:18000:0:99999:7:::\n' > "$root/etc/shadow-"
    printf 'ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl root\n' > "$root/root/.ssh/authorized_keys"
    printf 'ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl root2\n' > "$root/root/.ssh/authorized_keys2"
}
assert_lock_root_cleared() {
    local root="$1" label="$2"
    [[ "$(awk -F: '$1=="root"{print $2}' "$root/etc/shadow")" = "!" ]] \
        || fail "$label: developer_root_lock did not clear root hash in /etc/shadow"
    [[ "$(awk -F: '$1=="root"{print $2}' "$root/etc/shadow-")" = "!" ]] \
        || fail "$label: developer_root_lock did not clear root hash in /etc/shadow-"
    [[ ! -e "$root/root/.ssh/authorized_keys" ]] \
        || fail "$label: developer_root_lock did not remove root authorized_keys"
    [[ ! -e "$root/root/.ssh/authorized_keys2" ]] \
        || fail "$label: developer_root_lock did not remove root authorized_keys2"
}

LOCK_ROOT="$TMP_ROOT/lock-root"
create_lock_root "$LOCK_ROOT"
reset_fake
PATH="$FAKEBIN:$PATH" "$SCRIPTS_DIR/developer_root_lock" --direct --root "$LOCK_ROOT" >/dev/null 2>&1 \
    || fail "developer_root_lock --direct --root failed"
assert_lock_root_cleared "$LOCK_ROOT" "direct fallback"
[[ ! -e "$FAKE_DIR/systemd-run.calls" ]] || fail "developer_root_lock --direct used systemd-run"

create_lock_root "$LOCK_ROOT"
reset_fake
PATH="$FAKEBIN:$PATH" "$SCRIPTS_DIR/developer_root_lock" --root "$LOCK_ROOT" >/dev/null 2>&1 \
    || fail "developer_root_lock --root failed"
assert_lock_root_cleared "$LOCK_ROOT" "transient path"
if [ -d /run/systemd/system ]; then
    grep -Fq -- '--quiet --wait --collect' "$FAKE_DIR/systemd-run.calls" \
        || fail "developer_root_lock did not use transient systemd units"
    grep -Fq -- "/usr/bin/env $SCRIPTS_DIR/developer_shadow_lock --root $LOCK_ROOT" "$FAKE_DIR/systemd-run.calls" \
        || fail "developer_root_lock did not run developer_shadow_lock through systemd-run"
    grep -Fq -- "/usr/bin/env rm -f $LOCK_ROOT/root/.ssh/authorized_keys $LOCK_ROOT/root/.ssh/authorized_keys2" "$FAKE_DIR/systemd-run.calls" \
        || fail "developer_root_lock did not remove root authorized keys via systemd-run"
    [[ "$(wc -l < "$FAKE_DIR/systemd-run.calls")" -eq 2 ]] \
        || fail "developer_root_lock must run both privileged operations in transient units"
else
    [[ ! -e "$FAKE_DIR/systemd-run.calls" ]] \
        || fail "developer_root_lock used systemd-run without /run/systemd/system"
fi

BROKEN_LOCK="$TMP_ROOT/lock-broken"
mkdir -p "$BROKEN_LOCK/etc"
if PATH="$FAKEBIN:$PATH" "$SCRIPTS_DIR/developer_root_lock" --direct --root "$BROKEN_LOCK" >/dev/null 2>&1; then
    fail "developer_root_lock succeeded without /etc/shadow"
fi
if PATH="$FAKEBIN:$PATH" "$SCRIPTS_DIR/developer_root_lock" --direct --root "$LOCK_ROOT" extra >/dev/null 2>&1; then
    fail "developer_root_lock accepted unexpected argument"
fi
pass "developer_root_lock clears root hash and keys via transient units or direct mode and fails closed"

# --- developer_boot_guard: offline token verification and boot lockdown ------
command -v openssl >/dev/null 2>&1 || fail "openssl is required for developer guard tests"
GUARD_PRIV="$TMP_ROOT/guard-signing.pem"
GUARD_PRIV_OTHER="$TMP_ROOT/guard-signing-other.pem"
GUARD_PUB="$TMP_ROOT/guard-signing-public.pem"
openssl genpkey -algorithm ED25519 -out "$GUARD_PRIV" 2>/dev/null \
    || fail "could not generate test signing key"
openssl pkey -in "$GUARD_PRIV" -pubout -out "$GUARD_PUB" 2>/dev/null \
    || fail "could not export test signing public key"
openssl genpkey -algorithm ED25519 -out "$GUARD_PRIV_OTHER" 2>/dev/null \
    || fail "could not generate second test signing key"
GUARD_DEVICE_ID="11111111-2222-3333-4444-555555555555"
GUARD_OTHER_DEVICE_ID="99999999-2222-3333-4444-555555555555"
GUARD_VALID_PAYLOAD='{"v":1,"kid":"1","deviceId":"'"$GUARD_DEVICE_ID"'","iat":1767225600,"jti":"0123456789abcdef"}'

guard_sign_token() {
    local out="$1" key="$2" payload="$3"
    local payload_file="$TMP_ROOT/token-payload.json"
    local msg_file="$TMP_ROOT/token-msg"
    local sig_file="$TMP_ROOT/token-sig"
    local payload_b64 sig_b64
    printf '%s' "$payload" > "$payload_file"
    payload_b64=$(python3 - "$payload_file" <<'PY'
import base64
import sys
print(base64.urlsafe_b64encode(open(sys.argv[1], "rb").read()).rstrip(b"=").decode(), end="")
PY
)
    printf 'eb1.%s' "$payload_b64" > "$msg_file"
    openssl pkeyutl -sign -rawin -inkey "$key" -in "$msg_file" -out "$sig_file" 2>/dev/null \
        || fail "could not sign test token"
    sig_b64=$(python3 - "$sig_file" <<'PY'
import base64
import sys
print(base64.urlsafe_b64encode(open(sys.argv[1], "rb").read()).rstrip(b"=").decode(), end="")
PY
)
    printf 'eb1.%s.%s' "$payload_b64" "$sig_b64" > "$out"
}

write_activation_token() {
    local root="$1" token_file="$2"
    python3 - "$token_file" "$root/opt/eblocker-icap/developer/activation.json" <<'PY'
import json
import sys
token = open(sys.argv[1], encoding="utf-8").read()
with open(sys.argv[2], "w", encoding="utf-8") as handle:
    json.dump({"token": token, "activatedAt": 1767225600000}, handle)
PY
}

create_guard_root() {
    local root="$1" device="${2-$GUARD_DEVICE_ID}"
    rm -rf "$root"
    mkdir -p "$root/etc/ssh/sshd_config.d" "$root/etc/ssh/eblocker-developer" \
        "$root/root/.ssh" "$root/etc/systemd/system/multi-user.target.wants" \
        "$root/etc/systemd/system/sockets.target.wants" \
        "$root/opt/eblocker-icap/scripts" "$root/opt/eblocker-icap/developer" \
        "$root/opt/eblocker-icap/registration" "$root/opt/eblocker-icap/conf"
    printf 'root:$6$current$secret:19000:0:99999:7:::\nicapd:!:19000:0:99999:7:::\n' > "$root/etc/shadow"
    chmod 0640 "$root/etc/shadow"
    printf 'root:$6$backup$old:18000:0:99999:7:::\nicapd:!:18000:0:99999:7:::\n' > "$root/etc/shadow-"
    chmod 0600 "$root/etc/shadow-"
    printf 'PermitRootLogin yes\n' > "$root/etc/ssh/sshd_config.d/10-eblocker-developer.conf"
    printf 'ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl dev\n' > "$root/etc/ssh/eblocker-developer/authorized_keys"
    printf 'ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl root\n' > "$root/root/.ssh/authorized_keys"
    ln -s /lib/systemd/system/ssh.service "$root/etc/systemd/system/multi-user.target.wants/ssh.service"
    ln -s /lib/systemd/system/ssh.socket "$root/etc/systemd/system/sockets.target.wants/ssh.socket"
    if [ -n "$device" ]; then
        printf 'registrationState=OK_UNREGISTERED\ndeviceId=%s\n' "$device" \
            > "$root/opt/eblocker-icap/registration/registration.properties"
    else
        printf 'registrationState=OK_UNREGISTERED\n' \
            > "$root/opt/eblocker-icap/registration/registration.properties"
    fi
    cp "$GUARD_PUB" "$root/opt/eblocker-icap/scripts/developer-signing-public.pem"
}

snapshot_tree() {
    local root="$1"
    (cd "$root" && find etc root opt -type f -exec sha256sum {} + | LC_ALL=C sort)
}

assert_guard_lockdown() {
    local root="$1" label="$2"
    [[ "$(awk -F: '$1=="root"{print $2}' "$root/etc/shadow")" = "!" ]] \
        || fail "$label: root hash not removed from /etc/shadow"
    [[ "$(awk -F: '$1=="root"{print $2}' "$root/etc/shadow-")" = "!" ]] \
        || fail "$label: root hash not removed from /etc/shadow-"
    grep -Fxq 'icapd:!:19000:0:99999:7:::' "$root/etc/shadow" \
        || fail "$label: non-root shadow entry changed"
    [[ "$(stat -c '%a' "$root/etc/shadow")" = "640" ]] \
        || fail "$label: /etc/shadow mode changed"
    [[ ! -e "$root/etc/ssh/sshd_config.d/10-eblocker-developer.conf" ]] \
        || fail "$label: developer ssh drop-in remains"
    [[ ! -e "$root/etc/ssh/eblocker-developer/authorized_keys" ]] \
        || fail "$label: developer authorized_keys remains"
    [[ ! -e "$root/root/.ssh/authorized_keys" ]] \
        || fail "$label: root authorized_keys remains"
    [[ ! -e "$root/etc/systemd/system/multi-user.target.wants/ssh.service" ]] \
        || fail "$label: ssh.service enable link remains"
    [[ ! -e "$root/etc/systemd/system/sockets.target.wants/ssh.socket" ]] \
        || fail "$label: ssh.socket enable link remains"
    grep -Fxq -- 'disable --now ssh.service ssh.socket' "$FAKE_DIR/systemctl.calls" \
        || fail "$label: guard did not call systemctl disable --now ssh.service ssh.socket"
}

expect_guard_lockdown() {
    local label="$1" root="$2" reason="${3-}"
    reset_fake
    if ! PATH="$FAKEBIN:$PATH" "$SCRIPTS_DIR/developer_boot_guard" --root "$root" \
        >"$FAKE_DIR/out" 2>"$FAKE_DIR/err"; then
        fail "$label: guard failed instead of enforcing lockdown: $(cat "$FAKE_DIR/err")"
    fi
    if [ -n "$reason" ]; then
        grep -Fq "($reason)" "$FAKE_DIR/err" \
            || fail "$label: expected reason $reason, got: $(cat "$FAKE_DIR/err")"
    fi
    assert_guard_lockdown "$root" "$label"
}

guard_sign_token "$TMP_ROOT/token-valid" "$GUARD_PRIV" "$GUARD_VALID_PAYLOAD"
guard_sign_token "$TMP_ROOT/token-wrong-device" "$GUARD_PRIV" \
    '{"v":1,"kid":"1","deviceId":"'"$GUARD_OTHER_DEVICE_ID"'","iat":1767225600,"jti":"0123456789abcdef"}'
guard_sign_token "$TMP_ROOT/token-unknown-kid" "$GUARD_PRIV" \
    '{"v":1,"kid":"2","deviceId":"'"$GUARD_DEVICE_ID"'","iat":1767225600,"jti":"0123456789abcdef"}'
guard_sign_token "$TMP_ROOT/token-v2" "$GUARD_PRIV" \
    '{"v":2,"kid":"1","deviceId":"'"$GUARD_DEVICE_ID"'","iat":1767225600,"jti":"0123456789abcdef"}'
guard_sign_token "$TMP_ROOT/token-no-jti" "$GUARD_PRIV" \
    '{"v":1,"kid":"1","deviceId":"'"$GUARD_DEVICE_ID"'","iat":1767225600,"jti":""}'
guard_sign_token "$TMP_ROOT/token-other-key" "$GUARD_PRIV_OTHER" "$GUARD_VALID_PAYLOAD"
python3 - "$TMP_ROOT/token-valid" "$TMP_ROOT/token-other-key" "$TMP_ROOT/token-tampered" <<'PY'
import sys
valid = open(sys.argv[1], encoding="utf-8").read().split(".")
other = open(sys.argv[2], encoding="utf-8").read().split(".")
open(sys.argv[3], "w", encoding="utf-8").write(valid[0] + "." + valid[1] + "." + other[2])
PY

GUARD_ROOT="$TMP_ROOT/guard-valid"
create_guard_root "$GUARD_ROOT"
write_activation_token "$GUARD_ROOT" "$TMP_ROOT/token-valid"
reset_fake
before_snapshot="$(snapshot_tree "$GUARD_ROOT")"
if ! PATH="$FAKEBIN:$PATH" "$SCRIPTS_DIR/developer_boot_guard" --root "$GUARD_ROOT" \
    >"$FAKE_DIR/out" 2>"$FAKE_DIR/err"; then
    fail "developer_boot_guard failed with a valid token: $(cat "$FAKE_DIR/err")"
fi
grep -Fq 'leaving root/SSH unchanged' "$FAKE_DIR/err" \
    || fail "developer_boot_guard did not report active no-op"
after_snapshot="$(snapshot_tree "$GUARD_ROOT")"
[[ "$before_snapshot" = "$after_snapshot" ]] \
    || fail "developer_boot_guard modified files with a valid token"
[[ ! -e "$FAKE_DIR/systemctl.calls" ]] \
    || fail "developer_boot_guard called systemctl with a valid token"
pass "developer_boot_guard leaves root, hash, SSH files and units untouched with a valid device token"

GUARD_ROOT="$TMP_ROOT/guard-state-override"
create_guard_root "$GUARD_ROOT"
mkdir -p "$GUARD_ROOT/custom/state"
write_activation_token "$GUARD_ROOT" "$TMP_ROOT/token-valid"
mv "$GUARD_ROOT/opt/eblocker-icap/developer/activation.json" "$GUARD_ROOT/custom/state/activation.json"
printf 'developer.mode.state.dir = /custom/state/\n' > "$GUARD_ROOT/opt/eblocker-icap/conf/configuration.properties"
reset_fake
if ! PATH="$FAKEBIN:$PATH" "$SCRIPTS_DIR/developer_boot_guard" --root "$GUARD_ROOT" \
    >"$FAKE_DIR/out" 2>"$FAKE_DIR/err"; then
    fail "developer_boot_guard failed with a valid token in an overridden state dir: $(cat "$FAKE_DIR/err")"
fi
grep -Fq 'leaving root/SSH unchanged' "$FAKE_DIR/err" \
    || fail "developer_boot_guard did not honor overridden developer.mode.state.dir"
[[ -e "$GUARD_ROOT/etc/ssh/sshd_config.d/10-eblocker-developer.conf" ]] \
    || fail "developer_boot_guard locked down despite a valid token in an overridden state dir"
pass "developer_boot_guard honors a validated developer.mode.state.dir override"

GUARD_ROOT="$TMP_ROOT/guard-missing"
create_guard_root "$GUARD_ROOT"
expect_guard_lockdown "missing activation" "$GUARD_ROOT" "activation-missing"
pass "developer_boot_guard enforces lockdown when activation.json is missing"

GUARD_ROOT="$TMP_ROOT/guard-malformed"
create_guard_root "$GUARD_ROOT"
printf 'not-json\n' > "$GUARD_ROOT/opt/eblocker-icap/developer/activation.json"
expect_guard_lockdown "malformed activation" "$GUARD_ROOT" "activation-invalid"

GUARD_ROOT="$TMP_ROOT/guard-missing-token-field"
create_guard_root "$GUARD_ROOT"
printf '{"activatedAt":1767225600000}\n' > "$GUARD_ROOT/opt/eblocker-icap/developer/activation.json"
expect_guard_lockdown "missing token field" "$GUARD_ROOT" "activation-invalid"

GUARD_ROOT="$TMP_ROOT/guard-token-format"
create_guard_root "$GUARD_ROOT"
printf '{"token":"not-a-token","activatedAt":1767225600000}\n' \
    > "$GUARD_ROOT/opt/eblocker-icap/developer/activation.json"
expect_guard_lockdown "bad token format" "$GUARD_ROOT" "token-format"

GUARD_ROOT="$TMP_ROOT/guard-token-encoding"
create_guard_root "$GUARD_ROOT"
printf '{"token":"eb1.abc=.def","activatedAt":1767225600000}\n' \
    > "$GUARD_ROOT/opt/eblocker-icap/developer/activation.json"
expect_guard_lockdown "bad token encoding" "$GUARD_ROOT" "token-encoding"
pass "developer_boot_guard fails closed on missing, malformed and badly encoded activation state"

GUARD_ROOT="$TMP_ROOT/guard-tampered"
create_guard_root "$GUARD_ROOT"
write_activation_token "$GUARD_ROOT" "$TMP_ROOT/token-tampered"
expect_guard_lockdown "tampered signature" "$GUARD_ROOT" "token-signature"

GUARD_ROOT="$TMP_ROOT/guard-other-key"
create_guard_root "$GUARD_ROOT"
write_activation_token "$GUARD_ROOT" "$TMP_ROOT/token-other-key"
expect_guard_lockdown "signature from other key" "$GUARD_ROOT" "token-signature"

GUARD_ROOT="$TMP_ROOT/guard-wrong-device"
create_guard_root "$GUARD_ROOT"
write_activation_token "$GUARD_ROOT" "$TMP_ROOT/token-wrong-device"
expect_guard_lockdown "wrong device id" "$GUARD_ROOT" "token-device"

GUARD_ROOT="$TMP_ROOT/guard-unknown-kid"
create_guard_root "$GUARD_ROOT"
write_activation_token "$GUARD_ROOT" "$TMP_ROOT/token-unknown-kid"
expect_guard_lockdown "unknown kid" "$GUARD_ROOT" "token-key"

GUARD_ROOT="$TMP_ROOT/guard-v2"
create_guard_root "$GUARD_ROOT"
write_activation_token "$GUARD_ROOT" "$TMP_ROOT/token-v2"
expect_guard_lockdown "unsupported token version" "$GUARD_ROOT" "token-version"

GUARD_ROOT="$TMP_ROOT/guard-no-jti"
create_guard_root "$GUARD_ROOT"
write_activation_token "$GUARD_ROOT" "$TMP_ROOT/token-no-jti"
expect_guard_lockdown "missing jti" "$GUARD_ROOT" "token-claims"
pass "developer_boot_guard rejects tampered, foreign-key, wrong-device, unknown-kid, wrong-version and claim-less tokens"

GUARD_ROOT="$TMP_ROOT/guard-no-device-id"
create_guard_root "$GUARD_ROOT" ""
write_activation_token "$GUARD_ROOT" "$TMP_ROOT/token-valid"
expect_guard_lockdown "missing device id property" "$GUARD_ROOT" "device-id-invalid"

GUARD_ROOT="$TMP_ROOT/guard-no-registration"
create_guard_root "$GUARD_ROOT"
rm -f "$GUARD_ROOT/opt/eblocker-icap/registration/registration.properties"
write_activation_token "$GUARD_ROOT" "$TMP_ROOT/token-valid"
expect_guard_lockdown "missing registration file" "$GUARD_ROOT" "device-id-missing"

GUARD_ROOT="$TMP_ROOT/guard-no-public-key"
create_guard_root "$GUARD_ROOT"
write_activation_token "$GUARD_ROOT" "$TMP_ROOT/token-valid"
rm -f "$GUARD_ROOT/opt/eblocker-icap/scripts/developer-signing-public.pem"
expect_guard_lockdown "missing public key" "$GUARD_ROOT" "public-key-missing"
pass "developer_boot_guard fails closed without a device id or signing public key"

GUARD_ROOT="$TMP_ROOT/guard-no-python"
create_guard_root "$GUARD_ROOT"
write_activation_token "$GUARD_ROOT" "$TMP_ROOT/token-valid"
NO_TOOL_BIN="$TMP_ROOT/no-tools"
mkdir -p "$NO_TOOL_BIN"
write_bin "$NO_TOOL_BIN" python3 'exit 127'
reset_fake
if ! PATH="$NO_TOOL_BIN:$FAKEBIN:$PATH" "$SCRIPTS_DIR/developer_boot_guard" --root "$GUARD_ROOT" \
    >"$FAKE_DIR/out" 2>"$FAKE_DIR/err"; then
    fail "developer_boot_guard failed to lock down without python3"
fi
grep -Fq '(verification-unavailable)' "$FAKE_DIR/err" \
    || fail "developer_boot_guard did not report missing python3"
assert_guard_lockdown "$GUARD_ROOT" "missing python3"

GUARD_ROOT="$TMP_ROOT/guard-no-openssl"
create_guard_root "$GUARD_ROOT"
write_activation_token "$GUARD_ROOT" "$TMP_ROOT/token-valid"
write_bin "$NO_TOOL_BIN" openssl 'exit 127'
reset_fake
if ! PATH="$NO_TOOL_BIN:$FAKEBIN:$PATH" "$SCRIPTS_DIR/developer_boot_guard" --root "$GUARD_ROOT" \
    >"$FAKE_DIR/out" 2>"$FAKE_DIR/err"; then
    fail "developer_boot_guard failed to lock down without openssl"
fi
assert_guard_lockdown "$GUARD_ROOT" "missing openssl"
pass "developer_boot_guard still enforces lockdown when python3 or openssl is unavailable"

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
grep -Fq -- '--wait' "$FAKE_DIR/systemd-run.calls" || fail "developer_root_password did not wait for the transient unit"
grep -Fq -- '--property=StandardInput=file:' "$FAKE_DIR/systemd-run.calls" || fail "developer_root_password did not pass the password via stdin file"
if grep -Fq -- "$valid_password" "$FAKE_DIR/systemd-run.calls"; then
    fail "password leaked to systemd-run arguments"
fi
pwfile="$(sed -n 's/.*StandardInput=file:\([^ ]*\).*/\1/p' "$FAKE_DIR/systemd-run.calls" | head -n1)"
[[ -n "$pwfile" && ! -e "$pwfile" ]] || fail "temporary password file was not removed"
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

# --- Packaging, sandbox, factory reset, image build, CI and docs checks -----
UNIT="$REPO_ROOT/eblocker-icapserver/src/main/package/systemd/icapserver.service"
ICAP_RWP="$(awk -F= '/^ReadWritePaths=/{print $2}' "$UNIT")"
for path in /etc/ssh /etc/unbound /etc/systemd/system; do
    [[ " $ICAP_RWP " == *" $path "* ]] || fail "icapserver.service ReadWritePaths missing $path"
done
if [[ " $ICAP_RWP " == *" /etc "* || " $ICAP_RWP " == *" /etc/shadow "* || " $ICAP_RWP " == *" /root "* ]]; then
    fail "icapserver.service must not make /etc, /etc/shadow or /root writable"
fi
grep -Fq 'ProtectSystem=strict' "$UNIT" || fail "icapserver.service ProtectSystem changed"
grep -Fq 'ProtectHome=true' "$UNIT" || fail "icapserver.service ProtectHome changed"
grep -Fq 'NoNewPrivileges=false' "$UNIT" || fail "icapserver.service NoNewPrivileges changed"
grep -Fq '/etc/shadow' "$UNIT" || fail "icapserver.service must document why /etc/shadow stays read-only"
grep -Fq 'systemd-run --quiet --wait --collect' "$SCRIPTS_DIR/developer_root_password" \
    || fail "developer_root_password must use a waited transient systemd unit"
grep -Fq 'StandardInput=file:' "$SCRIPTS_DIR/developer_root_password" \
    || fail "developer_root_password must pass stdin via file"
grep -Fq 'systemd-run --quiet --wait --collect' "$SCRIPTS_DIR/developer_root_lock" \
    || fail "developer_root_lock must use a waited transient systemd unit"
grep -Fq '"$SELF_DIR/developer_shadow_lock"' "$SCRIPTS_DIR/developer_root_lock" \
    || fail "developer_root_lock must clear the root hash via developer_shadow_lock"
grep -Fq 'rm -f "${ROOT_PREFIX}/root/.ssh/authorized_keys"' "$SCRIPTS_DIR/developer_root_lock" \
    || fail "developer_root_lock must remove root authorized keys through the transient helper"
if grep -Fq 'passwd -l root' "$SCRIPTS_DIR/developer_root_lock"; then
    fail "developer_root_lock must not keep a disabled hash with passwd -l root"
fi
if grep -Fq 'passwd -l root' "$SCRIPTS_DIR/developer_boot_guard"; then
    fail "developer_boot_guard must remove the root hash, not only lock it with passwd -l"
fi
grep -Fq 'developer_shadow_lock' "$SCRIPTS_DIR/developer_boot_guard" \
    || fail "developer_boot_guard must clear the root hash via developer_shadow_lock"
grep -Fq -- '--root is not supported for the installed helper' "$SCRIPTS_DIR/developer_boot_guard" \
    || fail "developer_boot_guard must ignore --root when installed"
grep -Fq -- '--root is not supported for the installed helper' "$SCRIPTS_DIR/developer_shadow_lock" \
    || fail "developer_shadow_lock must ignore --root when installed"
pass "icapserver sandbox has narrow developer write paths and shadow/root helpers stay outside"

# --- Developer state dir + tmpfiles packaging wiring ------------------------
ICAP_POM="$REPO_ROOT/eblocker-icapserver/pom.xml"
TMPFILES_CONF="$REPO_ROOT/eblocker-icapserver/src/main/package/tmpfiles/eblocker-developer.conf"
[[ -f "$TMPFILES_CONF" ]] || fail "missing developer tmpfiles source: $TMPFILES_CONF"
python3 - "$ICAP_POM" "$TMPFILES_CONF" <<'PY' || fail "eblocker-icapserver package is missing developer directory/tmpfiles wiring"
import sys
import xml.etree.ElementTree as ET

pom_path, tmpfiles_path = sys.argv[1], sys.argv[2]
ns = {'m': 'http://maven.apache.org/POM/4.0.0'}
root = ET.parse(pom_path).getroot()


def child_text(elem, path):
    node = elem.find(path, ns)
    return None if node is None else (node.text or '').strip()


def find_plugin(artifact_id):
    for plugin in root.findall('.//m:plugin', ns):
        if child_text(plugin, 'm:artifactId') == artifact_id:
            return plugin
    return None


errors = []

runs = []
for line in open(tmpfiles_path, encoding='utf-8'):
    line = line.strip()
    if line and not line.startswith('#'):
        runs.append(line)
if runs != ['d /opt/eblocker-icap/developer 0700 icapd icapd -']:
    errors.append('tmpfiles source must contain exactly: d /opt/eblocker-icap/developer 0700 icapd icapd -')

resources = find_plugin('maven-resources-plugin')
found_copy = False
if resources is not None:
    for execution in resources.findall('m:executions/m:execution', ns):
        if child_text(execution, 'm:id') != 'copy-resources-tmpfiles':
            continue
        cfg = execution.find('m:configuration', ns)
        if cfg is None:
            continue
        out_dir = child_text(cfg, 'm:outputDirectory') or ''
        res = cfg.find('m:resources/m:resource', ns)
        directory = child_text(res, 'm:directory') if res is not None else ''
        filtering = child_text(res, 'm:filtering') if res is not None else ''
        if out_dir.endswith('/package/tmpfiles') and directory == 'src/main/package/tmpfiles' and filtering == 'false':
            found_copy = True
if not found_copy:
    errors.append('missing maven-resources-plugin copy-resources-tmpfiles execution')

jdeb = find_plugin('jdeb')
found_file = False
found_dir = False
found_pem = False
if jdeb is not None:
    for data in jdeb.findall('m:executions/m:execution/m:configuration/m:dataSet/m:data', ns):
        data_type = child_text(data, 'm:type') or ''
        mapper = data.find('m:mapper', ns)
        if mapper is None:
            continue
        src = child_text(data, 'm:src') or ''
        if (data_type == 'file'
                and src.endswith('/package/tmpfiles/eblocker-developer.conf')
                and child_text(mapper, 'm:type') == 'perm'
                and child_text(mapper, 'm:prefix') == '/lib/tmpfiles.d'
                and child_text(mapper, 'm:filemode') == '644'
                and child_text(mapper, 'm:user') == 'root'
                and child_text(mapper, 'm:group') == 'root'):
            found_file = True
        if (data_type == 'file'
                and src.endswith('src/main/resources/developer/developer-signing-public.pem')
                and child_text(mapper, 'm:type') == 'perm'
                and child_text(mapper, 'm:prefix') == '/opt/eblocker-icap/scripts'
                and child_text(mapper, 'm:filemode') == '644'
                and child_text(mapper, 'm:user') == 'root'
                and child_text(mapper, 'm:group') == 'root'):
            found_pem = True
        if data_type == 'template':
            paths = [p.text.strip() for p in data.findall('m:paths/m:path', ns) if p.text]
            if ('/opt/eblocker-icap/developer' in paths
                    and child_text(mapper, 'm:type') == 'perm'
                    and child_text(mapper, 'm:user') == 'icapd'
                    and child_text(mapper, 'm:group') == 'icapd'
                    and child_text(mapper, 'm:dirmode') == '700'):
                found_dir = True
if not found_file:
    errors.append('missing jdeb file entry /lib/tmpfiles.d/eblocker-developer.conf (0644 root:root)')
if not found_dir:
    errors.append('missing jdeb template directory /opt/eblocker-icap/developer (0700 icapd:icapd)')
if not found_pem:
    errors.append('missing jdeb file entry /opt/eblocker-icap/scripts/developer-signing-public.pem (0644 root:root)')

if errors:
    for error in errors:
        print(error, file=sys.stderr)
    sys.exit(1)
PY
grep -Fq 'lib/tmpfiles.d/eblocker-developer.conf' "$REPO_ROOT/.github/workflows/verify.yml" \
    || fail "verify.yml must check packaged developer tmpfiles file"
grep -Fq 'opt/eblocker-icap/developer/' "$REPO_ROOT/.github/workflows/verify.yml" \
    || fail "verify.yml must check packaged developer state directory"
for packaged in \
    'lib/systemd/system/eblocker-developer-guard.service' \
    'opt/eblocker-icap/scripts/developer_boot_guard' \
    'opt/eblocker-icap/scripts/developer_shadow_lock' \
    'opt/eblocker-icap/scripts/developer-signing-public.pem'; do
    grep -Fq "$packaged" "$REPO_ROOT/.github/workflows/verify.yml" \
        || fail "verify.yml must check packaged guard artifact: $packaged"
done
pass "eblocker-icapserver packages developer state dir, tmpfiles, boot guard and public key"

# --- Boot-time developer guard unit, packaging enablement and docs ----------
GUARD_UNIT="$REPO_ROOT/eblocker-icapserver/src/main/package/systemd/eblocker-developer-guard.service"
[[ -f "$GUARD_UNIT" ]] || fail "missing developer guard unit: $GUARD_UNIT"
python3 - "$GUARD_UNIT" <<'PY' || fail "developer guard unit has wrong type/ordering/install wiring"
import sys

sections = {}
current = None
for raw in open(sys.argv[1], encoding="utf-8"):
    line = raw.strip()
    if not line or line.startswith("#") or line.startswith(";"):
        continue
    if line.startswith("[") and line.endswith("]"):
        current = line[1:-1]
        sections.setdefault(current, {})
        continue
    if "=" in line and current is not None:
        key, value = line.split("=", 1)
        sections[current][key.strip()] = value.strip()

errors = []
unit = sections.get("Unit", {})
service = sections.get("Service", {})
install = sections.get("Install", {})
if service.get("Type") != "oneshot":
    errors.append("Service.Type must be oneshot")
if service.get("ExecStart") != "/opt/eblocker-icap/scripts/developer_boot_guard":
    errors.append("Service.ExecStart must run /opt/eblocker-icap/scripts/developer_boot_guard")
if unit.get("DefaultDependencies") != "no":
    errors.append("Unit.DefaultDependencies must be no")
after = set(unit.get("After", "").split())
for needed in ("local-fs.target", "systemd-remount-fs.service"):
    if needed not in after:
        errors.append("Unit.After missing " + needed)
before = set(unit.get("Before", "").split())
for needed in ("sysinit.target", "ssh.service", "ssh.socket"):
    if needed not in before:
        errors.append("Unit.Before missing " + needed)
if install.get("WantedBy") != "sysinit.target":
    errors.append("Install.WantedBy must be sysinit.target")
if not unit.get("Description"):
    errors.append("Unit.Description missing")
if service.get("RemainAfterExit") == "yes":
    errors.append("Service.RemainAfterExit=yes would block later runtime SSH activation")
if errors:
    for error in errors:
        print(error, file=sys.stderr)
    sys.exit(1)
PY
if command -v systemd-analyze >/dev/null 2>&1; then
    UNIT_CHECK_DIR="$TMP_ROOT/unit-check"
    mkdir -p "$UNIT_CHECK_DIR"
    sed 's#/opt/eblocker-icap/scripts/developer_boot_guard#/bin/true#' "$GUARD_UNIT" \
        > "$UNIT_CHECK_DIR/eblocker-developer-guard.service"
    systemd-analyze verify "$UNIT_CHECK_DIR/eblocker-developer-guard.service" >/dev/null 2>&1 \
        || fail "systemd-analyze verify rejected eblocker-developer-guard.service"
fi
pass "eblocker-developer-guard.service is a oneshot ordered after local-fs/before sysinit and ssh"

ICAP_POSTINST="$REPO_ROOT/eblocker-icapserver/src/deb/control/postinst"
sh -n "$ICAP_POSTINST" || fail "eblocker-icapserver postinst syntax error"
grep -Fq 'systemctl enable eblocker-developer-guard.service' "$ICAP_POSTINST" \
    || fail "eblocker-icapserver postinst must enable the developer guard"
ICAP_POSTRM="$REPO_ROOT/eblocker-icapserver/src/deb/control/postrm"
sh -n "$ICAP_POSTRM" || fail "eblocker-icapserver postrm syntax error"
grep -Fq 'systemctl disable eblocker-developer-guard.service' "$ICAP_POSTRM" \
    || fail "eblocker-icapserver postrm must disable the developer guard"
pass "icapserver package enables the developer guard on install/upgrade"

CONTROL="$REPO_ROOT/eblocker-baseconfig/src/deb/control/control"
grep -Eq '^Depends:.*openssh-server' "$CONTROL" || fail "eblocker-baseconfig must depend on openssh-server"
POSTINST="$REPO_ROOT/eblocker-baseconfig/src/deb/control/postinst"
sh -n "$POSTINST" || fail "eblocker-baseconfig postinst syntax error"
grep -Fq 'systemctl disable --now ssh.service ssh.socket' "$POSTINST" \
    || fail "eblocker-baseconfig postinst must disable ssh.service/ssh.socket"
grep -Fq '/run/eblocker-image-build' "$POSTINST" \
    || fail "eblocker-baseconfig postinst must preserve build SSH via image build marker"
grep -Fq '10-eblocker-developer.conf' "$POSTINST" \
    || fail "eblocker-baseconfig postinst must preserve active developer SSH"
grep -Fq 'systemctl enable eblocker-developer-guard.service' "$POSTINST" \
    || fail "eblocker-baseconfig postinst must enable the developer guard"
if grep -Eq 'systemctl disable[^\n]*eblocker-developer-guard' "$POSTINST"; then
    fail "eblocker-baseconfig postinst must not disable the developer guard"
fi
pass "eblocker-baseconfig installs openssh-server, enables the guard and disables SSH by default"

FACTORY_RESET="$SCRIPTS_DIR/factory_reset"
bash -n "$FACTORY_RESET" || fail "factory_reset syntax error"
for needle in \
    'systemctl disable --now ssh.service ssh.socket' \
    'rm -rf /opt/eblocker-icap/developer' \
    '/etc/ssh/sshd_config.d/10-eblocker-developer.conf' \
    'rm -rf /etc/ssh/eblocker-developer' \
    '/root/.ssh/authorized_keys' \
    'passwd -l root' \
    '/etc/unbound/unbound.conf.d/90-eblocker-developer-debug.conf' \
    '/etc/systemd/system/eblocker-tls-forwarder.service.d/90-eblocker-developer-debug.conf' \
    '/etc/systemd/system/eblocker-quic-proxy.service.d/90-eblocker-developer-debug.conf' \
    'systemctl daemon-reload'; do
    grep -Fq -- "$needle" "$FACTORY_RESET" || fail "factory_reset missing developer cleanup: $needle"
done
if grep -Fq 'rm -f /etc/ssh/ssh_host_' "$FACTORY_RESET"; then
    fail "factory_reset must keep device SSH host keys"
fi
grep -Fq 'if ! /opt/eblocker-icap/scripts/developer_root_lock; then' "$FACTORY_RESET" \
    || fail "factory_reset must lock root/remove root keys via developer_root_lock and abort on failure"
if grep -Fq 'passwd -l root >/dev/null 2>&1 || true' "$FACTORY_RESET"; then
    fail "factory_reset must not swallow passwd -l root failures"
fi
if grep -Fq '/root/.ssh/authorized_keys || true' "$FACTORY_RESET"; then
    fail "factory_reset must not swallow authorized_keys cleanup failures"
fi
pass "factory_reset removes developer state and uses sandbox-safe root/key cleanup"

IMAGE_BUILD="$REPO_ROOT/tools/vm/build-vm-image.sh"
bash -n "$IMAGE_BUILD" || fail "build-vm-image.sh syntax error"
if grep -Eq 'apt-get purge .*openssh-(server|sftp-server)' "$IMAGE_BUILD"; then
    fail "build-vm-image.sh must not purge openssh-server/openssh-sftp-server"
fi
for needle in \
    'systemctl disable --now ssh.service ssh.socket' \
    'rm -f /etc/ssh/ssh_host_*' \
    'passwd -l root' \
    'usermod -L root' \
    '/run/eblocker-image-build' \
    'openssh-server is not installed in finalized disk' \
    'SSH host keys found in finalized disk' \
    'root account is not locked in finalized disk'; do
    grep -Fq -- "$needle" "$IMAGE_BUILD" || fail "build-vm-image.sh missing SSH image check: $needle"
done
pass "VM image build keeps openssh-server installed but disabled with no host keys"

RPI_BUILD="$REPO_ROOT/tools/rpi/build-rpi-image.sh"
bash -n "$RPI_BUILD" || fail "build-rpi-image.sh syntax error"
if grep -Eq 'apt-get purge .*openssh-(server|sftp-server)' "$RPI_BUILD"; then
    fail "build-rpi-image.sh must not purge openssh-server/openssh-sftp-server"
fi
if grep -Fq 'rm -rf /etc/ssh' "$RPI_BUILD"; then
    fail "build-rpi-image.sh must keep /etc/ssh config in the default image"
fi
grep -Fq 'BACKPORT_PACKAGES=("${BACKPORTS_ARM64_PACKAGES[@]}" "${BACKPORTS_SSH_ARM64_PACKAGES[@]}" "${BACKPORTS_ALL_PACKAGES[@]}")' "$RPI_BUILD" \
    || fail "build-rpi-image.sh must include OpenSSH backport packages in both modes"
grep -Fq 'systemctl disable ssh.service ssh.socket' "$RPI_BUILD" \
    || fail "build-rpi-image.sh must disable ssh.service/ssh.socket in the default image"
if grep -Eq 'systemctl mask ssh\.service( |$)' "$RPI_BUILD"; then
    fail "build-rpi-image.sh must not mask ssh.service (Developer Mode must be able to enable it)"
fi
for needle in \
    'openssh-server is not installed in finalized image' \
    'SSH host keys found in finalized image' \
    'is masked in default mode (Developer Mode must be able to enable it)' \
    'SSH unit is still enabled'; do
    grep -Fq -- "$needle" "$RPI_BUILD" || fail "build-rpi-image.sh missing default SSH image check: $needle"
done
pass "RPi image build keeps openssh-server installed but disabled with no host keys in both modes"

VERIFY_WORKFLOW="$REPO_ROOT/.github/workflows/verify.yml"
grep -Fq 'working-directory: tools/license-server' "$VERIFY_WORKFLOW" \
    || fail "verify.yml missing license-server Go tests"
grep -Fq 'go test ./...' "$VERIFY_WORKFLOW" || fail "verify.yml missing go test"
grep -Fq 'bash tests/ci/test-developer-scripts.sh' "$VERIFY_WORKFLOW" \
    || fail "verify.yml missing test-developer-scripts.sh"
grep -Fq 'bash tests/ci/test-security-hardening.sh' "$VERIFY_WORKFLOW" \
    || fail "verify.yml missing test-security-hardening.sh"
pass "verify.yml runs license-server Go tests and developer script checks"

for doc in "$REPO_ROOT/docs/DEVELOPER_MODE.md" "$REPO_ROOT/docs/RUNBOOK.md" "$REPO_ROOT/CHANGELOG.md"; do
    grep -Fq 'eblocker-developer-guard' "$doc" \
        || fail "$doc must document eblocker-developer-guard.service"
done
grep -Fq 'eblocker-developer-guard' "$REPO_ROOT/docs/DEVELOPER_MODE.md" \
    || fail "DEVELOPER_MODE.md missing boot guard documentation"
pass "developer boot guard is documented in DEVELOPER_MODE, RUNBOOK and CHANGELOG"

DOCS_REF="$REPO_ROOT/docs/configuration-reference.md"
grep -Fq 'developer.license.server.url' "$DOCS_REF" || fail "configuration reference missing developer.license.server.url"
grep -Fq 'developer.mode.state.dir' "$DOCS_REF" || fail "configuration reference missing developer.mode.state.dir"
[[ -f "$REPO_ROOT/docs/DEVELOPER_MODE.md" ]] || fail "missing docs/DEVELOPER_MODE.md"
grep -Fq 'license' "$REPO_ROOT/docs/APT_SERVER.md" || fail "docs/APT_SERVER.md missing license service documentation"
grep -Fq 'configure-shieldpm-license.sh' "$REPO_ROOT/workflows/proxmox/README.md" \
    || fail "workflows/proxmox/README.md missing configure-shieldpm-license.sh"
grep -Fq 'DEVELOPER_MODE.md' "$REPO_ROOT/README.md" || fail "README.md missing Developer Mode link"
grep -Fq 'Developer Mode' "$REPO_ROOT/CHANGELOG.md" || fail "CHANGELOG.md missing Developer Mode entry"
for doc in \
    "$REPO_ROOT/README.md" \
    "$REPO_ROOT/docs/DEVELOPER_MODE.md" \
    "$REPO_ROOT/docs/APT_SERVER.md" \
    "$REPO_ROOT/docs/RUNBOOK.md" \
    "$REPO_ROOT/workflows/proxmox/README.md" \
    "$REPO_ROOT/tools/license-server/README.md" \
    "$REPO_ROOT/CHANGELOG.md"; do
    grep -Fq 'https://apt-eblocker.clawsucht.eu/license/' "$doc" \
        || fail "$doc missing canonical external license URL"
    grep -Fq '/license/admin' "$doc" \
        || fail "$doc missing license admin redirect target"
    grep -Fq '/etc/hosts' "$doc" \
        || fail "$doc missing internal /etc/hosts test note"
done
grep -Fq '10.0.17.138 apt-eblocker.clawsucht.eu' "$REPO_ROOT/docs/DEVELOPER_MODE.md" \
    || fail "DEVELOPER_MODE.md missing temporary hosts entry example"
grep -Fq 'https://apt-eblocker.clawsucht.eu/license/admin' "$REPO_ROOT/tools/license-server/setup-server.sh" \
    || fail "setup-server.sh must print the external admin URL first"
grep -Fq '/license/ redirects here' "$REPO_ROOT/tools/license-server/setup-server.sh" \
    || fail "setup-server.sh must mention the /license/ redirect"
grep -Fq '302' "$REPO_ROOT/tools/license-server/README.md" \
    || fail "tools/license-server/README.md must document the /license/ 302 redirect"
grep -Fq 'redirect' "$REPO_ROOT/tools/license-server/README.md" \
    || fail "tools/license-server/README.md must document the /license/ redirect"
python3 "$REPO_ROOT/tools/generate-config-reference.py" --check >/dev/null \
    || fail "docs/configuration-reference.md is out of date"
pass "developer documentation and configuration reference are present"

printf 'All %d developer script test groups passed.\n' "$PASS_COUNT"
