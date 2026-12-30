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
[[ ! -e "$FAKE_DIR/passwd.calls" ]] || fail "invalid developer_root_lock called passwd"
expect_failure "console with arg" run_script developer_console extra
expect_failure "root_password with arg" run_script developer_root_password extra
pass "developer_root_lock/console/root_password reject unexpected arguments"

# --- developer_root_lock: transient systemd units and direct fallback -------
# Use a dedicated fake bin so the fake systemd-run can only run fake passwd/rm
# (never the host's passwd/rm or /root/.ssh/authorized_keys).
LOCK_BIN_SANDBOX="$TMP_ROOT/lock-bin-sandbox"
LOCK_BIN_DIRECT="$TMP_ROOT/lock-bin-direct"
write_bin "$LOCK_BIN_SANDBOX" passwd '
printf "%s\n" "$*" >> "'"$FAKE_DIR"'/passwd.calls"
if [ "${FAKE_PASSWD_FAIL:-0}" = "1" ]; then exit 1; fi
exit 0'
write_bin "$LOCK_BIN_SANDBOX" rm '
printf "%s\n" "$*" >> "'"$FAKE_DIR"'/rm.calls"
if [ "${FAKE_RM_FAIL:-0}" = "1" ]; then exit 1; fi
exit 0'
write_bin "$LOCK_BIN_SANDBOX" systemd-run '
printf "%s\n" "$*" >> "'"$FAKE_DIR"'/systemd-run.calls"
while [ "$#" -gt 0 ]; do
    case "$1" in
        --quiet|--wait|--collect|--pipe) shift ;;
        --property=*) shift ;;
        --) shift; break ;;
        *) break ;;
    esac
done
"$@"'
write_bin "$LOCK_BIN_DIRECT" passwd '
printf "%s\n" "$*" >> "'"$FAKE_DIR"'/passwd.calls"
if [ "${FAKE_PASSWD_FAIL:-0}" = "1" ]; then exit 1; fi
exit 0'
write_bin "$LOCK_BIN_DIRECT" rm '
printf "%s\n" "$*" >> "'"$FAKE_DIR"'/rm.calls"
if [ "${FAKE_RM_FAIL:-0}" = "1" ]; then exit 1; fi
exit 0'

reset_fake
PATH="$LOCK_BIN_SANDBOX" "$SCRIPTS_DIR/developer_root_lock" >/dev/null 2>&1 \
    || fail "developer_root_lock (sandbox path) failed"
grep -Fxq -- '-l root' "$FAKE_DIR/passwd.calls" || fail "developer_root_lock did not call passwd -l root"
grep -Fxq -- '-f /root/.ssh/authorized_keys' "$FAKE_DIR/rm.calls" \
    || fail "developer_root_lock did not remove /root/.ssh/authorized_keys"
grep -Fq -- '--quiet --wait --collect' "$FAKE_DIR/systemd-run.calls" \
    || fail "developer_root_lock did not use transient systemd units"
grep -Fq -- '/usr/bin/env passwd -l root' "$FAKE_DIR/systemd-run.calls" \
    || fail "developer_root_lock did not run passwd via systemd-run"
grep -Fq -- '/usr/bin/env rm -f /root/.ssh/authorized_keys' "$FAKE_DIR/systemd-run.calls" \
    || fail "developer_root_lock did not remove root authorized keys via systemd-run"
[[ "$(wc -l < "$FAKE_DIR/systemd-run.calls")" -eq 2 ]] \
    || fail "developer_root_lock must run both privileged operations in transient units"

reset_fake
if PATH="$LOCK_BIN_SANDBOX" FAKE_PASSWD_FAIL=1 "$SCRIPTS_DIR/developer_root_lock" >/dev/null 2>&1; then
    fail "developer_root_lock ignored passwd failure in transient unit"
fi
if PATH="$LOCK_BIN_SANDBOX" FAKE_RM_FAIL=1 "$SCRIPTS_DIR/developer_root_lock" >/dev/null 2>&1; then
    fail "developer_root_lock ignored authorized_keys removal failure in transient unit"
fi

reset_fake
PATH="$LOCK_BIN_DIRECT" "$SCRIPTS_DIR/developer_root_lock" >/dev/null 2>&1 \
    || fail "developer_root_lock (direct fallback) failed"
grep -Fxq -- '-l root' "$FAKE_DIR/passwd.calls" || fail "direct fallback did not call passwd -l root"
grep -Fxq -- '-f /root/.ssh/authorized_keys' "$FAKE_DIR/rm.calls" \
    || fail "direct fallback did not remove /root/.ssh/authorized_keys"
[[ ! -e "$FAKE_DIR/systemd-run.calls" ]] || fail "direct fallback used systemd-run"
if PATH="$LOCK_BIN_DIRECT" FAKE_PASSWD_FAIL=1 "$SCRIPTS_DIR/developer_root_lock" >/dev/null 2>&1; then
    fail "developer_root_lock ignored passwd failure in direct fallback"
fi
if PATH="$LOCK_BIN_DIRECT" FAKE_RM_FAIL=1 "$SCRIPTS_DIR/developer_root_lock" >/dev/null 2>&1; then
    fail "developer_root_lock ignored authorized_keys removal failure in direct fallback"
fi
pass "developer_root_lock locks root and removes root keys via transient unit or direct fallback"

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
grep -Fq 'run_privileged passwd -l root' "$SCRIPTS_DIR/developer_root_lock" \
    || fail "developer_root_lock must run passwd through the transient helper"
grep -Fq 'run_privileged rm -f /root/.ssh/authorized_keys' "$SCRIPTS_DIR/developer_root_lock" \
    || fail "developer_root_lock must remove root authorized_keys through the transient helper"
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

if errors:
    for error in errors:
        print(error, file=sys.stderr)
    sys.exit(1)
PY
grep -Fq 'lib/tmpfiles.d/eblocker-developer.conf' "$REPO_ROOT/.github/workflows/verify.yml" \
    || fail "verify.yml must check packaged developer tmpfiles file"
grep -Fq 'opt/eblocker-icap/developer/' "$REPO_ROOT/.github/workflows/verify.yml" \
    || fail "verify.yml must check packaged developer state directory"
pass "eblocker-icapserver packages developer state dir (0700 icapd) and tmpfiles file"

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
pass "eblocker-baseconfig installs openssh-server and disables SSH by default"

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
