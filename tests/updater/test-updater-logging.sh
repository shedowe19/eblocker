#!/usr/bin/env bash
# shellcheck disable=SC2016  # literal shell expressions are matched in scripts
# Regression tests for updater log handling (#80 F1, #191, #207):
# - unit logs use append: in the root-only /var/log/eblocker-updater dir
# - truncation uses O_NOFOLLOW + fstat validation (no stat-then-open race)
# - symlink/FIFO/foreign-owner/hardlink/directory paths are refused fail-safe
# - updater-log-run safely opens append/truncate log paths for root helpers
# - postinst creates the root-only dir and migrates only regular log files
# - ExecStopPost still preserves logs and removes the running marker
set -euo pipefail

# Privileged cases (foreign-owned paths, postinst migration/mode checks) must
# run in CI too; re-exec under non-interactive sudo when available.
if [[ "$(id -u)" != 0 ]]; then
    if command -v sudo >/dev/null 2>&1 && sudo -n true 2>/dev/null; then
        exec sudo -n -E -- "${BASH:-/bin/bash}" \
            "$(cd "$(dirname "$0")" && pwd)/$(basename "$0")" "$@"
    fi
fi

root=$(cd "$(dirname "$0")/../.." && pwd)
service="$root/eblocker-icapserver/src/main/package/systemd/eblocker-updater.service"
reboot_service="$root/eblocker-icapserver/src/main/package/systemd/eblocker-reboot.service"
install_script="$root/eblocker-icapserver/src/main/package/bin/install-eblocker-updates.sh"
common="$root/eblocker-icapserver/src/main/package/bin/updater-common.sh"
recovery_script="$root/eblocker-icapserver/src/main/package/bin/recover-eblocker-updates.sh"
log_run="$root/eblocker-icapserver/src/main/package/bin/updater-log-run"
postinst="$root/eblocker-icapserver/src/deb/control/postinst"
scripts_dir="$root/eblocker-icapserver/src/main/package/scripts"
temp=$(mktemp -d)
info_pid=""
trap 'if [ -n "$info_pid" ]; then kill "$info_pid" 2>/dev/null || true; wait "$info_pid" 2>/dev/null || true; fi; rm -rf -- "$temp"' EXIT
cd "$temp"

fail() {
    printf 'FAIL: %s\n' "$*" >&2
    exit 1
}

pass() {
    printf 'PASS: %s\n' "$*"
}

for file in "$service" "$reboot_service" "$install_script" "$common" "$recovery_script" "$log_run" "$postinst"; do
    [[ -f "$file" ]] || fail "missing $file"
done
bash -n "$install_script" "$common" "$recovery_script"
perl -c "$log_run"

# --- 1. Unit and script static assertions ----------------------------------
stdout_spec=$(sed -n 's/^StandardOutput=//p' "$service")
stderr_spec=$(sed -n 's/^StandardError=//p' "$service")
[[ "$stdout_spec" == "append:/var/log/eblocker-updater/install-eblocker-updates.log" ]] \
    || fail "eblocker-updater.service StandardOutput is not append: in root-only dir: $stdout_spec"
[[ "$stderr_spec" == "append:/var/log/eblocker-updater/install-eblocker-updates.errors.log" ]] \
    || fail "eblocker-updater.service StandardError is not append: in root-only dir: $stderr_spec"
if grep -Eq '^Standard(Output|Error)=truncate:' "$service"; then
    fail "eblocker-updater.service still uses truncate: outputs"
fi
grep -Fxq 'LogsDirectory=eblocker-updater' "$service" \
    || fail "eblocker-updater.service lacks LogsDirectory=eblocker-updater"
grep -Fxq 'LogsDirectoryMode=0700' "$service" \
    || fail "eblocker-updater.service lacks LogsDirectoryMode=0700"
grep -Fxq 'LogsDirectory=eblocker-updater' "$reboot_service" \
    || fail "eblocker-reboot.service lacks LogsDirectory=eblocker-updater"
grep -Fxq 'LogsDirectoryMode=0700' "$reboot_service" \
    || fail "eblocker-reboot.service lacks LogsDirectoryMode=0700"
grep -Fxq 'StandardOutput=append:/var/log/eblocker-updater/eblocker-reboot.log' "$reboot_service" \
    || fail "eblocker-reboot.service stdout log not in root-only dir"
grep -Fxq 'StandardError=append:/var/log/eblocker-updater/eblocker-reboot.errors.log' "$reboot_service" \
    || fail "eblocker-reboot.service stderr log not in root-only dir"
stop_post=$(sed -n 's/^ExecStopPost=//p' "$service")
[[ "$stop_post" == "/bin/rm -f /run/eblocker-updater-running" ]] \
    || fail "eblocker-updater.service lost ExecStopPost marker cleanup"
grep -Fq 'Environment=EBLOCKER_UPDATER_RUNNING=1' "$service" \
    || fail "eblocker-updater.service lost EBLOCKER_UPDATER_RUNNING=1"
grep -Fxq 'UMask=0077' "$service" \
    || fail "eblocker-updater.service lacks UMask=0077 for root-only updater logs"
pass "units use append: logs in root-only dir, LogsDirectory 0700, marker cleanup and UMask=0077"

grep -Fq 'truncate_updater_logs()' "$common" \
    || fail "updater-common.sh lacks truncate_updater_logs helper"
grep -Fq 'truncate_updater_log_file()' "$common" \
    || fail "updater-common.sh lacks O_NOFOLLOW single-file truncation helper"
grep -Fq 'O_NOFOLLOW' "$common" \
    || fail "updater truncation helper does not use O_NOFOLLOW"
grep -Fq 'EBLOCKER_UPDATER_LOG_DIR:-/var/log/eblocker-updater' "$common" \
    || fail "updater log directory default/override missing"
grep -Fq 'migrate_updater_logs /var/log/eblocker /var/log/eblocker-updater' "$postinst" \
    || fail "postinst does not migrate logs to root-only dir"
grep -Fq 'UPDATER_LOG_DIR="${EBLOCKER_UPDATER_LOG_DIR:-/var/log/eblocker-updater}"' \
    "$scripts_dir/diagnostics-report" \
    || fail "diagnostics-report does not read updater logs from root-only dir"
grep -Fq 'updater-log-run truncate' "$scripts_dir/updates-download-start" \
    || fail "updates-download-start does not use safe O_NOFOLLOW log open helper"
grep -Fq '"$LOG_RUN" append "$LOG_STDOUT" "$LOG_STDERR" -- "$RECOVER_SCRIPT"' \
    "$scripts_dir/updates-recovery-start" \
    || fail "updates-recovery-start does not use safe append helper"
if grep -Fq 'StandardOutput=append:' "$scripts_dir/updates-recovery-start"; then
    fail "updates-recovery-start still lets systemd append-transient logs directly"
fi
grep -Fq 'updater_log_dir' "$recovery_script" \
    || fail "recover-eblocker-updates.sh does not use configured root-only log dir"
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

# --- 4. Symlink/FIFO/hardlink/regular-file/owner-guarded truncation -------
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
hard_victim="$temp/hardlink-victim.txt"
printf 'do not truncate this hardlink victim\n' > "$hard_victim"
hard_before=$(sha256sum "$hard_victim" | cut -d' ' -f1)
ln "$hard_victim" "$sec_logs/install-eblocker-updates.errors.log"
printf 'stale stdout\n' > "$sec_logs/install-eblocker-updates.log"
env EBLOCKER_UPDATER_LOG_DIR="$sec_logs" bash -c '
    set -euo pipefail
    source "$1"
    truncate_updater_logs
' -- "$common" || fail "truncate_updater_logs aborted on hardlinked log"
[[ ! -s "$sec_logs/install-eblocker-updates.log" ]] \
    || fail "normal log was not truncated next to a hardlinked log"
[[ "$(stat -c %h "$sec_logs/install-eblocker-updates.errors.log")" == 2 ]] \
    || fail "hardlinked log was replaced instead of skipped"
[[ "$(sha256sum "$hard_victim" | cut -d' ' -f1)" == "$hard_before" ]] \
    || fail "hardlink target was truncated by truncate_updater_logs"
pass "truncation skips hardlinked logs and leaves the shared inode untouched"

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
else
    pass "SKIPPED: foreign-owner truncation case requires root (no non-interactive sudo)"
fi
pass "truncation skips non-regular paths and foreign-owned logs fail-safe"

# --- 5. updater-log-run safe append/open path helper ------------------------
helper_logs="$temp/helper-logs"
mkdir -p "$helper_logs"
printf 'existing append line\n' > "$helper_logs/append.log"
chmod 600 "$helper_logs/append.log"
"$log_run" append "$helper_logs/append.log" "$helper_logs/append.errors.log" -- \
    /bin/sh -c 'echo "new append line"; echo "new append error" >&2' \
    || fail "updater-log-run append failed on legitimate logs"
grep -Fxq 'existing append line' "$helper_logs/append.log" \
    || fail "updater-log-run append lost existing content"
grep -Fxq 'new append line' "$helper_logs/append.log" \
    || fail "updater-log-run append did not write stdout"
grep -Fxq 'new append error' "$helper_logs/append.errors.log" \
    || fail "updater-log-run append did not write stderr"
[[ "$(stat -c %a "$helper_logs/append.log")" == 600 && "$(stat -c %a "$helper_logs/append.errors.log")" == 600 ]] \
    || fail "updater-log-run append created/altered non-0600 logs"
rm -f "$helper_logs/created.log" "$helper_logs/created.errors.log"
"$log_run" append "$helper_logs/created.log" "$helper_logs/created.errors.log" -- \
    /bin/sh -c 'echo created-out; echo created-err >&2' \
    || fail "updater-log-run append failed creating missing logs"
grep -Fxq 'created-out' "$helper_logs/created.log" \
    || fail "updater-log-run did not create append stdout log"
grep -Fxq 'created-err' "$helper_logs/created.errors.log" \
    || fail "updater-log-run did not create append stderr log"
[[ "$(stat -c %a "$helper_logs/created.log")" == 600 ]] \
    || fail "updater-log-run created append log is not 0600"
pass "updater-log-run appends/creates regular logs and preserves existing content"

printf 'old truncate line\n' > "$helper_logs/truncate.log"
printf 'old truncate error\n' > "$helper_logs/truncate.errors.log"
chmod 600 "$helper_logs/truncate.log" "$helper_logs/truncate.errors.log"
"$log_run" truncate "$helper_logs/truncate.log" "$helper_logs/truncate.errors.log" -- \
    /bin/sh -c 'echo "new truncate line"; echo "new truncate error" >&2' \
    || fail "updater-log-run truncate failed on legitimate logs"
[[ "$(cat "$helper_logs/truncate.log")" == "new truncate line" ]] \
    || fail "updater-log-run truncate did not replace stdout log content"
[[ "$(cat "$helper_logs/truncate.errors.log")" == "new truncate error" ]] \
    || fail "updater-log-run truncate did not replace stderr log content"
printf 'old shared line\n' > "$helper_logs/shared.log"
chmod 600 "$helper_logs/shared.log"
"$log_run" truncate "$helper_logs/shared.log" "$helper_logs/shared.log" -- \
    /bin/sh -c 'echo "shared out"; echo "shared err" >&2' \
    || fail "updater-log-run shared-path truncate failed"
grep -Fxq 'shared out' "$helper_logs/shared.log" \
    || fail "updater-log-run shared log missing stdout"
grep -Fxq 'shared err' "$helper_logs/shared.log" \
    || fail "updater-log-run shared log missing stderr"
if grep -Fq 'old shared line' "$helper_logs/shared.log"; then
    fail "updater-log-run shared log was not truncated"
fi
pass "updater-log-run truncates legitimate logs including shared stdio path"

adv_output="$temp/helper-adv.out"
adv_error="$temp/helper-adv.err"
run_helper_adv() {
    local mode=$1 log_path=$2
    : > "$adv_output"
    : > "$adv_error"
    timeout 5 "$log_run" "$mode" "$log_path" "$temp/helper-adv.stderr.log" -- \
        /bin/sh -c 'echo helper-command-ran; echo helper-command-err >&2' \
        > "$adv_output" 2> "$adv_error"
}
victim="$temp/helper-victim.txt"
printf 'helper victim keep\n' > "$victim"
victim_before=$(sha256sum "$victim" | cut -d' ' -f1)
ln -s "$victim" "$temp/helper-symlink.log"
run_helper_adv truncate "$temp/helper-symlink.log" \
    || fail "updater-log-run truncate aborted on symlink path"
grep -Fxq 'helper-command-ran' "$adv_output" \
    || fail "updater-log-run did not execute command when truncate log was a symlink"
grep -Fxq 'helper-command-err' "$temp/helper-adv.stderr.log" \
    || fail "updater-log-run did not safely route stderr next to symlinked stdout"
[[ "$(sha256sum "$victim" | cut -d' ' -f1)" == "$victim_before" ]] \
    || fail "updater-log-run truncate followed symlink to victim"
rm -f "$temp/helper-symlink.log"
ln -s "$victim" "$temp/helper-symlink.log"
run_helper_adv append "$temp/helper-symlink.log" \
    || fail "updater-log-run append aborted on symlink path"
grep -Fxq 'helper-command-ran' "$adv_output" \
    || fail "updater-log-run did not execute command when append log was a symlink"
[[ "$(sha256sum "$victim" | cut -d' ' -f1)" == "$victim_before" ]] \
    || fail "updater-log-run append followed symlink to victim"
rm -f "$temp/helper-symlink.log"

mkfifo "$temp/helper-fifo.log"
rm -f "$temp/helper-adv.stderr.log"
if ! run_helper_adv append "$temp/helper-fifo.log"; then
    fail "updater-log-run blocked or failed on FIFO log path"
fi
grep -Fxq 'helper-command-ran' "$adv_output" \
    || fail "updater-log-run did not execute command when log was a FIFO"
grep -Fxq 'helper-command-err' "$temp/helper-adv.stderr.log" \
    || fail "updater-log-run did not route stderr when stdout log was a FIFO"
[[ -p "$temp/helper-fifo.log" ]] || fail "updater-log-run replaced FIFO log path"
rm -f "$temp/helper-fifo.log"

hard_victim="$temp/helper-hard-victim.txt"
printf 'helper hardlink victim keep\n' > "$hard_victim"
hard_before=$(sha256sum "$hard_victim" | cut -d' ' -f1)
ln "$hard_victim" "$temp/helper-hardlink.log"
run_helper_adv append "$temp/helper-hardlink.log" \
    || fail "updater-log-run append aborted on hardlinked log"
run_helper_adv truncate "$temp/helper-hardlink.log" \
    || fail "updater-log-run truncate aborted on hardlinked log"
[[ "$(sha256sum "$hard_victim" | cut -d' ' -f1)" == "$hard_before" ]] \
    || fail "updater-log-run modified hardlink victim"
[[ "$(stat -c %h "$temp/helper-hardlink.log")" == 2 ]] \
    || fail "updater-log-run replaced hardlink log path"
rm -f "$temp/helper-hardlink.log"

mkdir "$temp/helper-dir.log"
run_helper_adv append "$temp/helper-dir.log" \
    || fail "updater-log-run aborted on directory log path"
[[ -d "$temp/helper-dir.log" ]] || fail "updater-log-run replaced directory log path"
rmdir "$temp/helper-dir.log"

# differing stdout-safe / stderr-unsafe paths and '-' stdio sentinel
unsafe_err="$temp/helper-unsafe-stderr.log"
ln -s "$victim" "$unsafe_err"
unsafe_out="$temp/helper-safe-stdout.log"
: > "$adv_output"
: > "$adv_error"
"$log_run" append "$unsafe_out" "$unsafe_err" -- \
    /bin/sh -c 'echo safe-stdout-line; echo unsafe-stderr-line >&2' \
    > "$adv_output" 2> "$adv_error" \
    || fail "updater-log-run differing safe/unsafe stdio paths failed"
grep -Fxq 'safe-stdout-line' "$unsafe_out" \
    || fail "updater-log-run did not write safe stdout path when stderr was unsafe"
grep -Fxq 'unsafe-stderr-line' "$adv_error" \
    || fail "updater-log-run did not leave unsafe stderr inherited"
[[ "$(sha256sum "$victim" | cut -d' ' -f1)" == "$victim_before" ]] \
    || fail "updater-log-run wrote through unsafe stderr symlink"
[[ -L "$unsafe_err" ]] || fail "updater-log-run removed unsafe stderr symlink"
rm -f "$unsafe_err"
: > "$adv_output"
: > "$adv_error"
sentinel_out="$temp/helper-sentinel-out.log"
"$log_run" append "$sentinel_out" - -- \
    /bin/sh -c 'echo sentinel-stdout; echo sentinel-stderr >&2' \
    > "$adv_output" 2> "$adv_error" \
    || fail "updater-log-run stderr '-' sentinel failed"
grep -Fxq 'sentinel-stdout' "$sentinel_out" \
    || fail "updater-log-run did not write stdout log with stderr '-'"
grep -Fxq 'sentinel-stderr' "$adv_error" \
    || fail "updater-log-run did not inherit stderr with '-' sentinel"
sentinel_err="$temp/helper-sentinel-err.log"
: > "$adv_output"
: > "$adv_error"
"$log_run" append - "$sentinel_err" -- \
    /bin/sh -c 'echo out-to-parent; echo err-to-log >&2' \
    > "$adv_output" 2> "$adv_error" \
    || fail "updater-log-run stdout '-' sentinel failed"
grep -Fxq 'out-to-parent' "$adv_output" \
    || fail "updater-log-run did not inherit stdout with '-' sentinel"
grep -Fxq 'err-to-log' "$sentinel_err" \
    || fail "updater-log-run did not write stderr log with stdout '-'"

if [[ "$(id -u)" == 0 ]]; then
    printf 'helper foreign log keep\n' > "$temp/helper-foreign.log"
    chown 65534:65534 "$temp/helper-foreign.log"
    chmod 600 "$temp/helper-foreign.log"
    foreign_before=$(sha256sum "$temp/helper-foreign.log" | cut -d' ' -f1)
    run_helper_adv append "$temp/helper-foreign.log" \
        || fail "updater-log-run append aborted on foreign-owned log"
    run_helper_adv truncate "$temp/helper-foreign.log" \
        || fail "updater-log-run truncate aborted on foreign-owned log"
    [[ "$(sha256sum "$temp/helper-foreign.log" | cut -d' ' -f1)" == "$foreign_before" ]] \
        || fail "updater-log-run modified foreign-owned log"
else
    pass "SKIPPED: updater-log-run foreign-owner case requires root (no non-interactive sudo)"
fi
pass "updater-log-run handles mixed safe/unsafe stdio and '-' sentinels fail-safe"
pass "updater-log-run refuses symlinks, FIFOs, hardlinks, foreign-owned and directory paths"

# --- 6. Postinst root-only log directory creation and safe migration --------
migration_helpers="$temp/updater-log-migration.sh"
sed -n '/^# BEGIN updater log directory migration/,/^# END updater log directory migration/p' \
    "$postinst" > "$migration_helpers"
[[ -s "$migration_helpers" ]] || fail "postinst migration helper block missing"
sh -n "$migration_helpers"
if [[ "$(id -u)" == 0 ]]; then
    olddir="$temp/legacy-logs"
    newdir="$temp/root-logs"
    mkdir -p "$olddir" "$newdir"
    printf 'migrated install log\n' > "$olddir/install-eblocker-updates.log"
    printf 'legacy symlink victim\n' > "$temp/migration-victim"
    migration_victim_before=$(sha256sum "$temp/migration-victim" | cut -d' ' -f1)
    ln -s "$temp/migration-victim" "$olddir/install-eblocker-updates.errors.log"
    printf 'legacy foreign log\n' > "$olddir/eblocker-reboot.log"
    chown 65534:65534 "$olddir/eblocker-reboot.log"
    printf 'migration hardlink victim\n' > "$temp/migration-hard-victim"
    migration_hard_before=$(sha256sum "$temp/migration-hard-victim" | cut -d' ' -f1)
    ln "$temp/migration-hard-victim" "$olddir/eblocker-reboot.errors.log"
    printf 'legacy recover log\n' > "$olddir/recover-eblocker-updates.log"
    printf 'existing recover log\n' > "$newdir/recover-eblocker-updates.log"
    mkfifo "$olddir/recover-eblocker-updates.errors.log"
    printf 'unsafe target victim\n' > "$temp/migration-target-victim"
    migration_target_before=$(sha256sum "$temp/migration-target-victim" | cut -d' ' -f1)
    ln -s "$temp/migration-target-victim" "$newdir/recover-eblocker-updates.errors.log"
    sh -c '. "$1"; migrate_updater_logs "$2" "$3"' -- \
        "$migration_helpers" "$olddir" "$newdir"
    [[ -d "$newdir" && ! -L "$newdir" ]] || fail "postinst did not create a real log directory"
    [[ "$(stat -c '%a %u %g' "$newdir")" == "700 0 0" ]] \
        || fail "postinst log directory is not 0700 root:root"
    grep -Fxq 'migrated install log' "$newdir/install-eblocker-updates.log" \
        || fail "postinst did not migrate regular root-owned install log"
    [[ ! -e "$olddir/install-eblocker-updates.log" ]] \
        || fail "postinst left migrated legacy install log behind"
    [[ "$(stat -c %a "$newdir/install-eblocker-updates.log")" == 600 ]] \
        || fail "postinst did not tighten migrated log mode to 0600"
    [[ -L "$olddir/install-eblocker-updates.errors.log" && ! -e "$newdir/install-eblocker-updates.errors.log" ]] \
        || fail "postinst followed/migrated legacy symlink log"
    [[ "$(sha256sum "$temp/migration-victim" | cut -d' ' -f1)" == "$migration_victim_before" ]] \
        || fail "postinst migration modified symlink victim"
    grep -Fxq 'legacy foreign log' "$olddir/eblocker-reboot.log" \
        || fail "postinst migrated foreign-owned legacy log"
    [[ ! -e "$newdir/eblocker-reboot.log" ]] \
        || fail "postinst copied foreign-owned legacy log"
    [[ "$(sha256sum "$temp/migration-hard-victim" | cut -d' ' -f1)" == "$migration_hard_before" ]] \
        || fail "postinst migration modified hardlink legacy target"
    grep -Fxq 'migration hardlink victim' "$temp/migration-hard-victim" \
        || fail "postinst migration lost hardlink legacy target content"
    [[ "$(stat -c %h "$olddir/eblocker-reboot.errors.log")" == 2 ]] \
        || fail "postinst migrated hardlinked legacy log"
    grep -Fxq 'existing recover log' "$newdir/recover-eblocker-updates.log" \
        || fail "postinst overwrote existing new-directory log"
    [[ ! -e "$olddir/recover-eblocker-updates.log" ]] \
        || fail "postinst left duplicate legacy log after destination existed"
    [[ -p "$olddir/recover-eblocker-updates.errors.log" ]] \
        || fail "postinst consumed legacy FIFO"
    [[ ! -e "$newdir/recover-eblocker-updates.errors.log" && ! -L "$newdir/recover-eblocker-updates.errors.log" ]] \
        || fail "postinst left unsafe symlink at new log path"
    [[ "$(sha256sum "$temp/migration-target-victim" | cut -d' ' -f1)" == "$migration_target_before" ]] \
        || fail "postinst migration followed unsafe target symlink"

    # Pre-existing dangling symlink at a known target name is removed without
    # being dereferenced/created.
    dangling_old="$temp/dangling-target-old"
    dangling_new="$temp/dangling-target-new"
    mkdir -p "$dangling_old" "$dangling_new"
    dangling_dest="$temp/dangling-dest-must-not-exist"
    rm -f "$dangling_dest"
    ln -s "$dangling_dest" "$dangling_new/install-eblocker-updates.log"
    sh -c '. "$1"; migrate_updater_logs "$2" "$3"' -- \
        "$migration_helpers" "$dangling_old" "$dangling_new"
    [[ ! -e "$dangling_new/install-eblocker-updates.log" && ! -L "$dangling_new/install-eblocker-updates.log" ]] \
        || fail "postinst left dangling symlink at known log target"
    [[ ! -e "$dangling_dest" && ! -L "$dangling_dest" ]] \
        || fail "postinst migration created dangling symlink referent"

    # Pre-existing directory at a known log name must be removed safely without
    # following symlinks inside it.
    dir_target_old="$temp/dir-target-old"
    dir_target_new="$temp/dir-target-new"
    mkdir -p "$dir_target_old" "$dir_target_new"
    dir_target_victim="$temp/dir-target-victim"
    printf 'dir target victim keep\n' > "$dir_target_victim"
    dir_target_victim_before=$(sha256sum "$dir_target_victim" | cut -d' ' -f1)
    mkdir -p "$dir_target_new/install-eblocker-updates.errors.log/subdir"
    ln -s "$dir_target_victim" "$dir_target_new/install-eblocker-updates.errors.log/victim-link"
    printf 'blocking dir\n' > "$dir_target_new/install-eblocker-updates.errors.log/subdir/file"
    sh -c '. "$1"; migrate_updater_logs "$2" "$3"' -- \
        "$migration_helpers" "$dir_target_old" "$dir_target_new"
    [[ ! -e "$dir_target_new/install-eblocker-updates.errors.log" && ! -L "$dir_target_new/install-eblocker-updates.errors.log" ]] \
        || fail "postinst left directory at known log path"
    [[ "$(sha256sum "$dir_target_victim" | cut -d' ' -f1)" == "$dir_target_victim_before" ]] \
        || fail "postinst directory cleanup followed symlink inside target directory"

    # Race regression: fake mv swaps the legacy path after the pre-move check
    # (exact -fT -- source target form), moving either a symlink or a directory
    # into the new root-only dir. Fixed code revalidates after the move before
    # chown/chmod and removes the unsafe entry without touching the victim.
    racebin="$temp/migration-race-bin"
    mkdir -p "$racebin"
    real_mv=$(command -v mv)
    cat > "$racebin/mv" <<'EOF'
#!/bin/bash
src="${RACE_LEGACY:?}"
rm -f -- "$src"
case "${RACE_MODE:?}" in
    symlink) ln -s "${RACE_VICTIM:?}" "$src" ;;
    directory)
        mkdir -p -- "$src"
        ln -s "${RACE_VICTIM:?}" "$src/victim-link"
        printf 'attacker dir file
' > "$src/file"
        ;;
    *) exit 99 ;;
esac
exec "$REAL_MV" "$@"
EOF
    chmod +x "$racebin/mv"

    race_old="$temp/race-symlink-old"
    race_new="$temp/race-symlink-new"
    mkdir -p "$race_old"
    printf 'legacy file that attacker replaces\n' > "$race_old/install-eblocker-updates.log"
    race_victim_dir="$temp/race-victim-dir"
    mkdir -p "$race_victim_dir"
    chmod 755 "$race_victim_dir"
    race_victim_before=$(stat -c '%a %u %g' "$race_victim_dir")
    PATH="$racebin:$PATH" REAL_MV="$real_mv" RACE_LEGACY="$race_old/install-eblocker-updates.log" \
        RACE_MODE=symlink RACE_VICTIM="$race_victim_dir" \
        sh -c '. "$1"; migrate_updater_logs "$2" "$3"' -- \
        "$migration_helpers" "$race_old" "$race_new"
    [[ ! -e "$race_new/install-eblocker-updates.log" && ! -L "$race_new/install-eblocker-updates.log" ]] \
        || fail "postinst left raced symlink target behind"
    [[ "$(stat -c '%a %u %g' "$race_victim_dir")" == "$race_victim_before" ]] \
        || fail "postinst migration raced symlink changed victim directory metadata"

    race_old2="$temp/race-symlink-file-old"
    race_new2="$temp/race-symlink-file-new"
    mkdir -p "$race_old2"
    printf 'legacy file that attacker replaces\n' > "$race_old2/install-eblocker-updates.log"
    race_victim_file="$temp/race-victim-file"
    printf 'race victim file keep\n' > "$race_victim_file"
    chmod 640 "$race_victim_file"
    race_file_meta_before=$(stat -c '%a %u %g' "$race_victim_file")
    race_file_content_before=$(sha256sum "$race_victim_file" | cut -d' ' -f1)
    PATH="$racebin:$PATH" REAL_MV="$real_mv" RACE_LEGACY="$race_old2/install-eblocker-updates.log" \
        RACE_MODE=symlink RACE_VICTIM="$race_victim_file" \
        sh -c '. "$1"; migrate_updater_logs "$2" "$3"' -- \
        "$migration_helpers" "$race_old2" "$race_new2"
    [[ ! -e "$race_new2/install-eblocker-updates.log" && ! -L "$race_new2/install-eblocker-updates.log" ]] \
        || fail "postinst left raced symlink file target behind"
    [[ "$(stat -c '%a %u %g' "$race_victim_file")" == "$race_file_meta_before" ]] \
        || fail "postinst migration raced symlink changed victim file metadata"
    [[ "$(sha256sum "$race_victim_file" | cut -d' ' -f1)" == "$race_file_content_before" ]] \
        || fail "postinst migration raced symlink changed victim file content"

    race_old3="$temp/race-dir-old"
    race_new3="$temp/race-dir-new"
    mkdir -p "$race_old3"
    printf 'legacy file that attacker replaces\n' > "$race_old3/install-eblocker-updates.log"
    race_dir_victim="$temp/race-dir-victim"
    mkdir -p "$race_dir_victim"
    printf 'dir race victim keep\n' > "$race_dir_victim/content"
    chmod 755 "$race_dir_victim"
    race_dir_meta_before=$(stat -c '%a %u %g' "$race_dir_victim")
    race_dir_content_before=$(sha256sum "$race_dir_victim/content" | cut -d' ' -f1)
    PATH="$racebin:$PATH" REAL_MV="$real_mv" RACE_LEGACY="$race_old3/install-eblocker-updates.log" \
        RACE_MODE=directory RACE_VICTIM="$race_dir_victim" \
        sh -c '. "$1"; migrate_updater_logs "$2" "$3"' -- \
        "$migration_helpers" "$race_old3" "$race_new3"
    [[ ! -e "$race_new3/install-eblocker-updates.log" && ! -L "$race_new3/install-eblocker-updates.log" ]] \
        || fail "postinst left raced directory target behind"
    [[ "$(stat -c '%a %u %g' "$race_dir_victim")" == "$race_dir_meta_before" ]] \
        || fail "postinst migration raced directory changed victim metadata"
    [[ "$(sha256sum "$race_dir_victim/content" | cut -d' ' -f1)" == "$race_dir_content_before" ]] \
        || fail "postinst migration raced directory changed victim content"
    pass "postinst migration race-safe: post-move validation prevents symlink/dir races and chown/chmod victims"

    linkdir="$temp/link-logs"
    realdir="$temp/real-logs"
    mkdir -p "$realdir"
    ln -s "$realdir" "$linkdir"
    sh -c '. "$1"; migrate_updater_logs "$2" "$3"' -- \
        "$migration_helpers" "$olddir" "$linkdir"
    [[ -d "$linkdir" && ! -L "$linkdir" ]] \
        || fail "postinst migration left symlinked log directory"
    [[ -z "$(ls -A "$realdir")" ]] \
        || fail "postinst migration wrote through symlinked log directory"
else
    pass "SKIPPED: postinst migration root-only checks require root (no non-interactive sudo)"
fi
pass "postinst creates 0700 root log dir and migrates only regular single-link root logs"


# --- 7. Consumers use the root-only dir and refuse unsafe log paths ---------
consumer_dir="$temp/consumer-logs"
mkdir -p "$consumer_dir"
consumer_victim="$temp/consumer-victim"
printf 'eBlocker_Update_Error: consumer victim keep\n' > "$consumer_victim"
consumer_victim_before=$(sha256sum "$consumer_victim" | cut -d' ' -f1)

printf 'eBlocker_Update_Error: old install failure\n' > "$consumer_dir/install-eblocker-updates.errors.log"
chmod 600 "$consumer_dir/install-eblocker-updates.errors.log"
EBLOCKER_UPDATER_LOG_DIR="$consumer_dir" bash "$scripts_dir/updates-failed" > "$temp/failed.out" 2>&1 \
    || fail "updates-failed did not report the error tag from the root-only log dir"
grep -Fq 'eBlocker_Update_Error: old install failure' "$temp/failed.out" \
    || fail "updates-failed output missing error tag"
printf 'refresh complete without error\n' > "$consumer_dir/install-eblocker-updates.errors.log"
if EBLOCKER_UPDATER_LOG_DIR="$consumer_dir" bash "$scripts_dir/updates-failed" > "$temp/failed-ok.out" 2>&1; then
    fail "updates-failed returned 0 for log without error tag"
fi
if EBLOCKER_UPDATER_LOG_DIR="$consumer_dir" bash "$scripts_dir/updates-failed" > "$temp/failed-missing.out" 2>&1; then
    fail "updates-failed returned 0 for missing error log"
fi
ln -sf "$consumer_victim" "$consumer_dir/install-eblocker-updates.errors.log"
if EBLOCKER_UPDATER_LOG_DIR="$consumer_dir" bash "$scripts_dir/updates-failed" > "$temp/failed-symlink.out" 2>&1; then
    fail "updates-failed followed symlinked error log"
else
    [[ "$?" == 2 ]] || fail "updates-failed did not return 2 for symlinked error log"
fi
[[ "$(sha256sum "$consumer_victim" | cut -d' ' -f1)" == "$consumer_victim_before" ]] \
    || fail "updates-failed modified symlink target"
rm -f "$consumer_dir/install-eblocker-updates.errors.log"
mkfifo "$consumer_dir/install-eblocker-updates.errors.log"
if timeout 5 env EBLOCKER_UPDATER_LOG_DIR="$consumer_dir" bash "$scripts_dir/updates-failed" > "$temp/failed-fifo.out" 2>&1; then
    fail "updates-failed accepted FIFO error log"
else
    [[ "$?" == 2 ]] || fail "updates-failed did not return 2 for FIFO error log"
fi
rm -f "$consumer_dir/install-eblocker-updates.errors.log"
ln "$consumer_victim" "$consumer_dir/install-eblocker-updates.errors.log"
if EBLOCKER_UPDATER_LOG_DIR="$consumer_dir" bash "$scripts_dir/updates-failed" > "$temp/failed-hardlink.out" 2>&1; then
    fail "updates-failed accepted hardlinked error log"
else
    [[ "$?" == 2 ]] || fail "updates-failed did not return 2 for hardlinked error log"
fi
rm -f "$consumer_dir/install-eblocker-updates.errors.log"
if [[ "$(id -u)" == 0 ]]; then
    printf 'eBlocker_Update_Error: foreign\n' > "$consumer_dir/install-eblocker-updates.errors.log"
    chown 65534:65534 "$consumer_dir/install-eblocker-updates.errors.log"
    if EBLOCKER_UPDATER_LOG_DIR="$consumer_dir" bash "$scripts_dir/updates-failed" > "$temp/failed-foreign.out" 2>&1; then
        fail "updates-failed accepted foreign-owned error log"
    else
        [[ "$?" == 2 ]] || fail "updates-failed did not return 2 for foreign-owned error log"
    fi
else
    pass "SKIPPED: updates-failed foreign-owner case requires root (no non-interactive sudo)"
fi
pass "updates-failed reads only regular single-link owned logs from the root-only dir"

running_log="$consumer_dir/install-eblocker-updates.log"
rm -f "$running_log"
ln -sf "$consumer_victim" "$running_log"
if timeout 5 env EBLOCKER_UPDATER_LOG_DIR="$consumer_dir" bash "$scripts_dir/updates-running-info" > "$temp/running-symlink.out" 2>&1; then
    fail "updates-running-info followed symlinked log"
else
    [[ "$?" == 2 ]] || fail "updates-running-info did not return 2 for symlinked log"
fi
[[ "$(sha256sum "$consumer_victim" | cut -d' ' -f1)" == "$consumer_victim_before" ]] \
    || fail "updates-running-info modified symlink target"
rm -f "$running_log"
mkfifo "$running_log"
if timeout 5 env EBLOCKER_UPDATER_LOG_DIR="$consumer_dir" bash "$scripts_dir/updates-running-info" > "$temp/running-fifo.out" 2>&1; then
    fail "updates-running-info accepted FIFO log"
else
    [[ "$?" == 2 ]] || fail "updates-running-info did not return 2 for FIFO log"
fi
rm -f "$running_log"
ln "$consumer_victim" "$running_log"
if timeout 5 env EBLOCKER_UPDATER_LOG_DIR="$consumer_dir" bash "$scripts_dir/updates-running-info" > "$temp/running-hardlink.out" 2>&1; then
    fail "updates-running-info accepted hardlinked log"
else
    [[ "$?" == 2 ]] || fail "updates-running-info did not return 2 for hardlinked log"
fi
[[ "$(sha256sum "$consumer_victim" | cut -d' ' -f1)" == "$consumer_victim_before" ]] \
    || fail "updates-running-info modified hardlink victim"
rm -f "$running_log"
if [[ "$(id -u)" == 0 ]]; then
    printf 'foreign running log\n' > "$running_log"
    chown 65534:65534 "$running_log"
    if timeout 5 env EBLOCKER_UPDATER_LOG_DIR="$consumer_dir" bash "$scripts_dir/updates-running-info" > "$temp/running-foreign.out" 2>&1; then
        fail "updates-running-info accepted foreign-owned log"
    else
        [[ "$?" == 2 ]] || fail "updates-running-info did not return 2 for foreign-owned log"
    fi
    rm -f "$running_log"
else
    pass "SKIPPED: updates-running-info foreign-owner case requires root (no non-interactive sudo)"
fi
printf 'running info seed\n' > "$running_log"
chmod 600 "$running_log"
: > "$temp/running-info.out"
EBLOCKER_UPDATER_LOG_DIR="$consumer_dir" bash "$scripts_dir/updates-running-info" > "$temp/running-info.out" 2>&1 &
info_pid=$!
sleep 0.3
printf 'running info appended line\n' >> "$running_log"
for _ in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do
    if grep -Fq 'running info appended line' "$temp/running-info.out"; then break; fi
    sleep 0.1
done
kill "$info_pid" 2>/dev/null || true
wait "$info_pid" 2>/dev/null || true
info_pid=""
grep -Fq 'running info appended line' "$temp/running-info.out" \
    || fail "updates-running-info did not tail appended log line"
rm -f "$running_log"
timeout 2 env EBLOCKER_UPDATER_LOG_DIR="$consumer_dir" bash "$scripts_dir/updates-running-info" > "$temp/running-create.out" 2>&1 || true
[[ -f "$running_log" && ! -L "$running_log" ]] \
    || fail "updates-running-info did not create a regular log file when missing"
[[ "$(stat -c %a "$running_log")" == 600 ]] \
    || fail "updates-running-info created log with unsafe mode"
pass "updates-running-info tails regular logs, creates missing logs 0600 and refuses unsafe paths"

fakebin="$temp/consumer-bin"
mkdir -p "$fakebin" "$temp/emptybin"
cat > "$temp/fake-download.sh" <<EOF
#!/bin/bash
printf 'download output line\n'
printf 'download error line\n' >&2
: > "$temp/download-ran"
EOF
chmod +x "$temp/fake-download.sh"
sed \
    -e "s#/opt/eblocker-icap/bin/updater-log-run#$log_run#g" \
    -e "s#/opt/eblocker-icap/bin/updates-download.sh#$temp/fake-download.sh#g" \
    "$scripts_dir/updates-download-start" > "$temp/updates-download-start"
bash -n "$temp/updates-download-start"
printf 'old download log\n' > "$consumer_dir/install-eblocker-updates.log"
chmod 600 "$consumer_dir/install-eblocker-updates.log"
EBLOCKER_UPDATER_LOG_DIR="$consumer_dir" bash "$temp/updates-download-start" \
    > "$temp/download-run.out" 2>&1 \
    || fail "updates-download-start failed on legitimate log paths"
[[ -f "$temp/download-ran" ]] || fail "updates-download-start did not execute download script"
grep -Fxq 'download output line' "$consumer_dir/install-eblocker-updates.log" \
    || fail "updates-download-start did not write stdout to install log"
grep -Fxq 'download error line' "$consumer_dir/install-eblocker-updates.log" \
    || fail "updates-download-start did not write stderr to install log"
if grep -Fq 'old download log' "$consumer_dir/install-eblocker-updates.log"; then
    fail "updates-download-start did not truncate previous log"
fi
rm -f "$consumer_dir/install-eblocker-updates.log" "$temp/download-ran"
ln -s "$consumer_victim" "$consumer_dir/install-eblocker-updates.log"
EBLOCKER_UPDATER_LOG_DIR="$consumer_dir" bash "$temp/updates-download-start" \
    > "$temp/download-symlink.out" 2>&1 \
    || fail "updates-download-start aborted on symlinked log"
[[ -f "$temp/download-ran" ]] || fail "updates-download-start skipped download on symlinked log"
[[ "$(sha256sum "$consumer_victim" | cut -d' ' -f1)" == "$consumer_victim_before" ]] \
    || fail "updates-download-start truncated/wrote symlink target"
pass "updates-download-start truncates via safe helper and refuses symlinked log"

cat > "$temp/fake-recover.sh" <<EOF
#!/bin/bash
printf 'recovery stdout line\n'
printf 'recovery stderr line\n' >&2
: > "$temp/recover-ran"
EOF
chmod +x "$temp/fake-recover.sh"
sed \
    -e "s#/opt/eblocker-icap/bin/updater-log-run#$log_run#g" \
    -e "s#/opt/eblocker-icap/bin/recover-eblocker-updates.sh#$temp/fake-recover.sh#g" \
    "$scripts_dir/updates-recovery-start" > "$temp/updates-recovery-start"
bash -n "$temp/updates-recovery-start"
printf 'old recovery stdout\n' > "$consumer_dir/recover-eblocker-updates.log"
printf 'old recovery stderr\n' > "$consumer_dir/recover-eblocker-updates.errors.log"
EBLOCKER_UPDATER_LOG_DIR="$consumer_dir" PATH="$temp/emptybin" \
    /bin/bash "$temp/updates-recovery-start" > "$temp/recovery-start.out" 2>&1 \
    || fail "updates-recovery-start fallback failed"
for _ in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do
    if [ -f "$temp/recover-ran" ]; then break; fi
    sleep 0.1
done
[[ -f "$temp/recover-ran" ]] || fail "updates-recovery-start fallback did not start recovery"
grep -Fxq 'recovery stdout line' "$consumer_dir/recover-eblocker-updates.log" \
    || fail "updates-recovery-start fallback did not truncate/write stdout log"
grep -Fxq 'recovery stderr line' "$consumer_dir/recover-eblocker-updates.errors.log" \
    || fail "updates-recovery-start fallback did not truncate/write stderr log"
rm -f "$consumer_dir/recover-eblocker-updates.log" "$temp/recover-ran"
ln -s "$consumer_victim" "$consumer_dir/recover-eblocker-updates.log"
EBLOCKER_UPDATER_LOG_DIR="$consumer_dir" PATH="$temp/emptybin" \
    /bin/bash "$temp/updates-recovery-start" > "$temp/recovery-symlink.out" 2>&1 \
    || fail "updates-recovery-start aborted on symlinked stdout log"
for _ in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do
    if [ -f "$temp/recover-ran" ]; then break; fi
    sleep 0.1
done
[[ -f "$temp/recover-ran" ]] || fail "updates-recovery-start skipped recovery on symlinked log"
[[ "$(sha256sum "$consumer_victim" | cut -d' ' -f1)" == "$consumer_victim_before" ]] \
    || fail "updates-recovery-start wrote through symlinked stdout log"
pass "updates-recovery-start uses safe append/truncate helper and refuses symlinked log"

# systemd-run transient-unit branch uses updater-log-run append (no raw
# systemd append property and no truncation of existing log content).
sysbin="$temp/systemd-run-bin"
mkdir -p "$sysbin"
cat > "$sysbin/systemd-run" <<'EOF'
#!/bin/bash
printf '%s\n' "$*" > "${FAKE_SYSTEMD_RUN_LOG:?}"
while [ "$#" -gt 0 ]; do
    case "$1" in
        --) shift; break ;;
        -*) shift; continue ;;
        *) break ;;
    esac
done
exec "$@"
EOF
chmod +x "$sysbin/systemd-run"
rm -f "$consumer_dir/recover-eblocker-updates.log" "$consumer_dir/recover-eblocker-updates.errors.log" \
    "$temp/recover-ran" "$temp/systemd-run.args"
printf 'existing recovery stdout\n' > "$consumer_dir/recover-eblocker-updates.log"
printf 'existing recovery stderr\n' > "$consumer_dir/recover-eblocker-updates.errors.log"
chmod 600 "$consumer_dir/recover-eblocker-updates.log" "$consumer_dir/recover-eblocker-updates.errors.log"
FAKE_SYSTEMD_RUN_LOG="$temp/systemd-run.args" \
    EBLOCKER_UPDATER_LOG_DIR="$consumer_dir" PATH="$sysbin:$PATH" \
    /bin/bash "$temp/updates-recovery-start" > "$temp/recovery-systemd.out" 2>&1 \
    || fail "updates-recovery-start systemd-run branch failed"
for _ in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do
    if [ -f "$temp/recover-ran" ]; then break; fi
    sleep 0.1
done
[[ -f "$temp/recover-ran" ]] || fail "systemd-run branch did not run recovery via helper"
grep -Fq 'updater-log-run' "$temp/systemd-run.args" \
    || fail "systemd-run branch did not invoke updater-log-run"
grep -Fq ' append ' "$temp/systemd-run.args" \
    || fail "systemd-run branch did not use append mode"
grep -Fq "$consumer_dir/recover-eblocker-updates.log" "$temp/systemd-run.args" \
    || fail "systemd-run branch missing stdout log path"
if grep -Fq 'StandardOutput=append:' "$temp/systemd-run.args" || \
    grep -Fq 'StandardError=append:' "$temp/systemd-run.args"; then
    fail "systemd-run branch still passes raw systemd append properties"
fi
grep -Fxq 'existing recovery stdout' "$consumer_dir/recover-eblocker-updates.log" \
    || fail "systemd-run append branch truncated existing stdout log"
grep -Fxq 'recovery stdout line' "$consumer_dir/recover-eblocker-updates.log" \
    || fail "systemd-run append branch missing appended stdout line"
grep -Fxq 'existing recovery stderr' "$consumer_dir/recover-eblocker-updates.errors.log" \
    || fail "systemd-run append branch truncated existing stderr log"
grep -Fxq 'recovery stderr line' "$consumer_dir/recover-eblocker-updates.errors.log" \
    || fail "systemd-run append branch missing appended stderr line"
pass "updates-recovery-start systemd-run branch appends safely via updater-log-run"

printf 'all updater logging tests passed\n'
