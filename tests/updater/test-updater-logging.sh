#!/usr/bin/env bash
# shellcheck disable=SC2016  # literal shell expressions are matched in scripts
# Regression tests for issue #80 finding F1: updater logs must not be wiped by
# systemd when ExecStopPost runs on service stop.
# - static unit assertions: append: outputs, no truncate:, ExecStopPost intact
# - behavioral simulation of systemd StandardOutput=/StandardError= open
#   semantics for ExecStart and ExecStopPost (including the truncate: negative
#   control mirroring the QA transient-unit repro)
# - ExecStopPost still removes the running marker on service stop
# - install-eblocker-updates.sh truncates both logs once at startup after the
#   unit append-opens them, keeping per-run logs and stale error detection
set -euo pipefail

root=$(cd "$(dirname "$0")/../.." && pwd)
service="$root/eblocker-icapserver/src/main/package/systemd/eblocker-updater.service"
install_script="$root/eblocker-icapserver/src/main/package/bin/install-eblocker-updates.sh"
common="$root/eblocker-icapserver/src/main/package/bin/updater-common.sh"
recovery_script="$root/eblocker-icapserver/src/main/package/bin/recover-eblocker-updates.sh"
temp=$(mktemp -d)
trap 'rm -rf -- "$temp"' EXIT
cd "$temp"

fail() {
    printf 'FAIL: %s\n' "$*" >&2
    exit 1
}

pass() {
    printf 'PASS: %s\n' "$*"
}

for file in "$service" "$install_script" "$common" "$recovery_script"; do
    [[ -f "$file" ]] || fail "missing $file"
done
bash -n "$install_script" "$common" "$recovery_script"

# --- 1. Unit and script static assertions ----------------------------------
stdout_spec=$(sed -n 's/^StandardOutput=//p' "$service")
stderr_spec=$(sed -n 's/^StandardError=//p' "$service")
[[ "$stdout_spec" == "append:/var/log/eblocker/install-eblocker-updates.log" ]] \
    || fail "eblocker-updater.service StandardOutput is not append:...: $stdout_spec"
[[ "$stderr_spec" == "append:/var/log/eblocker/install-eblocker-updates.errors.log" ]] \
    || fail "eblocker-updater.service StandardError is not append:...: $stderr_spec"
if grep -Eq '^Standard(Output|Error)=truncate:' "$service"; then
    fail "eblocker-updater.service still uses truncate: outputs"
fi
stop_post=$(sed -n 's/^ExecStopPost=//p' "$service")
[[ "$stop_post" == "/bin/rm -f /run/eblocker-updater-running" ]] \
    || fail "eblocker-updater.service lost ExecStopPost marker cleanup"
grep -Fq 'Environment=EBLOCKER_UPDATER_RUNNING=1' "$service" \
    || fail "eblocker-updater.service lost EBLOCKER_UPDATER_RUNNING=1"
grep -Fxq 'UMask=0077' "$service" \
    || fail "eblocker-updater.service lacks UMask=0077 for root-only updater logs"
pass "unit uses append: logs, keeps ExecStopPost marker cleanup and sets UMask=0077"

grep -Fq 'truncate_updater_logs()' "$common" \
    || fail "updater-common.sh lacks truncate_updater_logs helper"
grep -Fq 'EBLOCKER_UPDATER_LOG_DIR:-/var/log/eblocker' "$common" \
    || fail "updater log directory override missing"
grep -Fq 'trap cleanup_running_marker EXIT' "$install_script" \
    || fail "install script lacks EXIT running-marker cleanup trap"
grep -Fq "trap 'on_signal 143' TERM" "$install_script" \
    || fail "install script lacks TERM running-marker cleanup trap"
grep -Fq 'rm -f "$RUNNING_MARKER"' "$install_script" \
    || fail "install script lacks running-marker startup cleanup"
grep -Fq 'trap cleanup_running_marker EXIT' "$recovery_script" \
    || fail "recovery script lacks EXIT running-marker cleanup trap"
grep -Fq 'rm -f "$RUNNING_MARKER"' "$recovery_script" \
    || fail "recovery script lacks running-marker cleanup"
source_line=$(grep -nF 'source "$SCRIPT_DIR/updater-common.sh"' "$install_script" | head -n1 | cut -d: -f1)
trunc_line=$(grep -nE '^[[:space:]]*truncate_updater_logs[[:space:]]*$' "$install_script" | head -n1 | cut -d: -f1)
echo_line=$(grep -nF 'Starting eBlocker updates at:' "$install_script" | head -n1 | cut -d: -f1)
apt_line=$(grep -nF 'apt-get -y update' "$install_script" | head -n1 | cut -d: -f1)
[[ -n "$source_line" && -n "$trunc_line" && -n "$echo_line" && -n "$apt_line" ]] \
    || fail "could not locate source/truncate/echo/apt lines in install script"
(( source_line < trunc_line && trunc_line < echo_line && trunc_line < apt_line )) \
    || fail "truncate_updater_logs must run after sourcing common and before first log line/apt"
pass "start and recovery marker cleanup plus startup truncation ordering are wired"

# --- 2. Behavioral systemd Exec stdio simulation --------------------------
# Mirrors systemd: each Exec* command of a unit opens StandardOutput/Error
# according to the configured mode before running the command. truncate: uses
# O_TRUNC (shell >), append: uses O_APPEND (shell >>).
simulate_exec() {
    local out_spec=$1
    local err_spec=$2
    shift 2
    local out_mode out_path err_mode err_path
    out_mode=${out_spec%%:*}
    out_path=${out_spec#*:}
    err_mode=${err_spec%%:*}
    err_path=${err_spec#*:}
    (
        case "$out_mode" in
            truncate) exec >"$out_path" ;;
            append) exec >>"$out_path" ;;
            *) exit 91 ;;
        esac
        case "$err_mode" in
            truncate) exec 2>"$err_path" ;;
            append) exec 2>>"$err_path" ;;
            *) exit 92 ;;
        esac
        "$@"
    )
}

logs="$temp/logs"
mkdir -p "$logs" "$temp/run"
unit_out_path=${stdout_spec#*:}
unit_err_path=${stderr_spec#*:}
local_out="$logs/$(basename "$unit_out_path")"
local_err="$logs/$(basename "$unit_err_path")"
sim_out_spec="${stdout_spec%%:*}:$local_out"
sim_err_spec="${stderr_spec%%:*}:$local_err"

cat > fake-updater.sh <<'EOF'
#!/usr/bin/env bash
echo "Starting eBlocker updates at: simulated run"
echo "eBlocker_Update_Error: simulated failure" >&2
EOF
chmod +x fake-updater.sh
simulate_exec "$sim_out_spec" "$sim_err_spec" "$temp/fake-updater.sh" \
    || fail "simulated ExecStart failed"
grep -Fq 'Starting eBlocker updates at: simulated run' "$local_out" \
    || fail "simulated ExecStart stdout not logged"
grep -Fq 'eBlocker_Update_Error: simulated failure' "$local_err" \
    || fail "simulated ExecStart stderr not logged"

marker="$temp/run/eblocker-updater-running"
printf '%s\n' "$$" > "$marker"
chmod 600 "$marker"
stop_cmd_local=$(printf '%s\n' "$stop_post" | sed "s#/run/eblocker-updater-running#$marker#g")
out_hash=$(sha256sum "$local_out" | cut -d' ' -f1)
err_hash=$(sha256sum "$local_err" | cut -d' ' -f1)
out_size=$(stat -c %s "$local_out")
err_size=$(stat -c %s "$local_err")
[[ "$out_size" -gt 0 && "$err_size" -gt 0 ]] || fail "simulated ExecStart logs are empty"
simulate_exec "$sim_out_spec" "$sim_err_spec" /bin/sh -c "$stop_cmd_local" \
    || fail "simulated ExecStopPost failed"
[[ ! -e "$marker" ]] || fail "ExecStopPost did not remove the running marker on stop"
[[ "$(sha256sum "$local_out" | cut -d' ' -f1)" == "$out_hash" ]] \
    || fail "ExecStopPost modified/truncated updater stdout log"
[[ "$(sha256sum "$local_err" | cut -d' ' -f1)" == "$err_hash" ]] \
    || fail "ExecStopPost modified/truncated updater error log"
[[ "$(stat -c %s "$local_out")" -eq "$out_size" && "$(stat -c %s "$local_err")" -eq "$err_size" ]] \
    || fail "updater log sizes changed on service stop"
pass "simulated service stop preserves both logs and cleans the running marker"

# Negative control mirroring the QA repro: truncate: specs plus a second Exec
# command (/bin/true) wipe seeded logs to 0 bytes; append: preserves them.
legacy_out="$temp/legacy-out.log"
legacy_err="$temp/legacy-err.log"
printf 'previous stdout line\n' > "$legacy_out"
printf 'previous stderr line\n' > "$legacy_err"
simulate_exec "truncate:$legacy_out" "truncate:$legacy_err" /bin/true \
    || fail "truncate negative control simulation failed"
[[ ! -s "$legacy_out" && ! -s "$legacy_err" ]] \
    || fail "truncate: second Exec did not wipe logs (simulation invalid)"
printf 'previous stdout line\n' > "$legacy_out"
printf 'previous stderr line\n' > "$legacy_err"
simulate_exec "append:$legacy_out" "append:$legacy_err" /bin/true \
    || fail "append negative control simulation failed"
grep -Fq 'previous stdout line' "$legacy_out" \
    || fail "append: second Exec wiped stdout log"
grep -Fq 'previous stderr line' "$legacy_err" \
    || fail "append: second Exec wiped stderr log"
pass "truncate/append open-semantics simulation reproduces QA repro and fix"

# --- 3. Startup truncation keeps one bounded run per log -------------------
printf 'old stdout from previous run\n' > "$local_out"
printf 'eBlocker_Update_Error: old failure\n' > "$local_err"
(
    exec >>"$local_out" 2>>"$local_err"
    EBLOCKER_UPDATER_LOG_DIR="$logs" bash -c '
        set -euo pipefail
        source "$1"
        truncate_updater_logs
        echo "Starting eBlocker updates at: new run"
        echo "new run stderr" >&2
    ' -- "$common"
) || fail "startup truncation simulation failed"
[[ "$(cat "$local_out")" == "Starting eBlocker updates at: new run" ]] \
    || fail "startup truncation did not reset stdout log for the new run"
[[ "$(cat "$local_err")" == "new run stderr" ]] \
    || fail "startup truncation did not reset error log for the new run"
if grep -Fq 'eBlocker_Update_Error' "$local_err"; then
    fail "stale error tag survived startup truncation"
fi
env EBLOCKER_UPDATER_LOG_DIR="$temp/missing-dir" bash -c '
    set -euo pipefail
    source "$1"
    truncate_updater_logs
' -- "$common" || fail "truncate_updater_logs failed on missing log directory"
pass "startup truncation bounds logs to the current run and clears stale errors"

# --- 4. Symlink-safe / regular-file / owner-guarded truncation ------------
sec_logs="$temp/secure-logs"
mkdir -p "$sec_logs"
victim="$temp/victim.txt"
printf 'do not truncate this victim\n' > "$victim"
victim_before=$(sha256sum "$victim" | cut -d' ' -f1)
printf 'stale stdout\n' > "$sec_logs/install-eblocker-updates.log"
ln -s "$victim" "$sec_logs/install-eblocker-updates.errors.log"
env EBLOCKER_UPDATER_LOG_DIR="$sec_logs" bash -c '
    set -euo pipefail
    source "$1"
    truncate_updater_logs
' -- "$common" || fail "truncate_updater_logs aborted on symlinked log"
[[ ! -s "$sec_logs/install-eblocker-updates.log" ]] \
    || fail "normal log was not truncated next to a symlinked log"
[[ -L "$sec_logs/install-eblocker-updates.errors.log" ]] \
    || fail "symlink log was replaced instead of skipped"
[[ "$(sha256sum "$victim" | cut -d' ' -f1)" == "$victim_before" ]] \
    || fail "symlink target was truncated by truncate_updater_logs"
pass "truncation skips symlinked logs and leaves the target untouched"

rm -f "$sec_logs/install-eblocker-updates.errors.log"
mkfifo "$sec_logs/install-eblocker-updates.errors.log"
printf 'stale stdout\n' > "$sec_logs/install-eblocker-updates.log"
timeout 10 env EBLOCKER_UPDATER_LOG_DIR="$sec_logs" bash -c '
    set -euo pipefail
    source "$1"
    truncate_updater_logs
' -- "$common" || fail "truncate_updater_logs blocked or aborted on FIFO log path"
[[ ! -s "$sec_logs/install-eblocker-updates.log" ]] \
    || fail "normal log was not truncated next to a FIFO log"
[[ -p "$sec_logs/install-eblocker-updates.errors.log" ]] \
    || fail "FIFO log path was replaced instead of skipped"
rm -f "$sec_logs/install-eblocker-updates.errors.log"
mkdir "$sec_logs/install-eblocker-updates.errors.log"
printf 'stale stdout\n' > "$sec_logs/install-eblocker-updates.log"
env EBLOCKER_UPDATER_LOG_DIR="$sec_logs" bash -c '
    set -euo pipefail
    source "$1"
    truncate_updater_logs
' -- "$common" || fail "truncate_updater_logs aborted on non-regular log path"
[[ ! -s "$sec_logs/install-eblocker-updates.log" ]] \
    || fail "normal log was not truncated next to a directory log path"
[[ -d "$sec_logs/install-eblocker-updates.errors.log" ]] \
    || fail "directory log path was removed instead of skipped"
rmdir "$sec_logs/install-eblocker-updates.errors.log"
if [[ "$(id -u)" == 0 ]]; then
    printf 'foreign-owned log\n' > "$sec_logs/install-eblocker-updates.errors.log"
    chown 65534:65534 "$sec_logs/install-eblocker-updates.errors.log"
    printf 'stale stdout\n' > "$sec_logs/install-eblocker-updates.log"
    env EBLOCKER_UPDATER_LOG_DIR="$sec_logs" bash -c '
        set -euo pipefail
        source "$1"
        truncate_updater_logs
    ' -- "$common" || fail "truncate_updater_logs aborted on foreign-owned log"
    [[ ! -s "$sec_logs/install-eblocker-updates.log" ]] \
        || fail "normal log was not truncated next to a foreign-owned log"
    grep -Fq 'foreign-owned log' "$sec_logs/install-eblocker-updates.errors.log" \
        || fail "foreign-owned log was truncated instead of skipped"
fi
pass "truncation skips non-regular paths and foreign-owned logs fail-safe"

printf 'all updater logging tests passed\n'
