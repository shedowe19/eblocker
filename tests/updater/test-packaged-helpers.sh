#!/usr/bin/env bash
# Verify the *packaged* updater helpers from a built eblocker-icapserver deb:
# - new/changed shell helpers are byte-identical to source (catches Maven
#   resource-filtering corruption such as substituted ${file} expressions),
# - no build-host/worktree paths leak into packaged helper scripts,
# - extracted helpers pass syntax checks and execute state-write/reboot-gate/
#   restart-helper behavior from the extracted files.
set -euo pipefail

# Root-only checks (foreign-owned logs, extracted ownership) should also run in
# non-root CI when non-interactive sudo is available.
if [[ "$(id -u)" != 0 ]]; then
    if command -v sudo >/dev/null 2>&1 && sudo -n true 2>/dev/null; then
        exec sudo -n -E -- "${BASH:-/bin/bash}" \
            "$(cd "$(dirname "$0")" && pwd)/$(basename "$0")" "$@"
    fi
fi

root=$(cd "$(dirname "$0")/../.." && pwd)
deb=${1:-}
if [[ -z "$deb" ]]; then
    deb=$(find "$root/eblocker-icapserver/target" -maxdepth 1 -name 'eblocker-icapserver_*_all.deb' -printf '%T@ %p\n' 2>/dev/null | sort -nr | head -1 | cut -d' ' -f2- || true)
fi
[[ -n "$deb" && -f "$deb" ]] || {
    echo "FAIL: missing built eblocker-icapserver deb (run Maven package/verify first)" >&2
    exit 1
}

temp=$(mktemp -d)
trap 'rm -rf -- "$temp"' EXIT
dpkg-deb -x "$deb" "$temp/extract"
bin="$temp/extract/opt/eblocker-icap/bin"

fail() {
    printf 'FAIL: %s\n' "$*" >&2
    exit 1
}

pass() {
    printf 'PASS: %s\n' "$*"
}

source_bin="$root/eblocker-icapserver/src/main/package/bin"
helpers=(
    updater-common.sh
    updater-restart-services.sh
    eblocker-reboot.sh
    install-eblocker-updates.sh
    recover-eblocker-updates.sh
)
for helper in "${helpers[@]}"; do
    [[ -f "$bin/$helper" ]] || fail "missing packaged /opt/eblocker-icap/bin/$helper"
    bash -n "$bin/$helper" || fail "packaged $helper fails bash -n"
    cmp -s "$source_bin/$helper" "$bin/$helper" \
        || fail "packaged $helper differs from source (Maven filtering or stale package?)"
done
[[ -f "$bin/updater-log-run" ]] || fail "missing packaged /opt/eblocker-icap/bin/updater-log-run"
perl -c "$bin/updater-log-run" || fail "packaged updater-log-run fails perl -c"
cmp -s "$source_bin/updater-log-run" "$bin/updater-log-run" \
    || fail "packaged updater-log-run differs from source (Maven filtering or stale package?)"
[[ -f "$bin/log-read-safe" ]] || fail "missing packaged /opt/eblocker-icap/bin/log-read-safe"
perl -c "$bin/log-read-safe" || fail "packaged log-read-safe fails perl -c"
cmp -s "$source_bin/log-read-safe" "$bin/log-read-safe" \
    || fail "packaged log-read-safe differs from source (Maven filtering or stale package?)"
grep -Fq "tmp=\"\$file.tmp.\$\$\"" "$bin/updater-common.sh" \
    || fail "packaged updater-common.sh lost literal shell variable expression"
if grep -r -I -F -e "$root" -e '/worktrees/' -e '/pom.xml' "$bin" >/dev/null 2>&1; then
    fail "packaged bin scripts contain build-host paths/pom.xml substitution"
fi
pass "packaged updater helpers are byte-identical syntax-clean files without build-host paths"

unit="$temp/extract/lib/systemd/system/eblocker-updater.service"
[[ -f "$unit" ]] || fail "missing packaged eblocker-updater.service"
grep -Fxq 'UMask=0077' "$unit" \
    || fail "packaged eblocker-updater.service lacks UMask=0077"
grep -Fxq 'LogsDirectory=eblocker-updater' "$unit" \
    || fail "packaged eblocker-updater.service lacks LogsDirectory=eblocker-updater"
grep -Fxq 'LogsDirectoryMode=0700' "$unit" \
    || fail "packaged eblocker-updater.service lacks LogsDirectoryMode=0700"
grep -Fxq 'StandardOutput=append:/var/log/eblocker-updater/install-eblocker-updates.log' "$unit" \
    || fail "packaged eblocker-updater.service stdout log not in root-only dir"
grep -Fxq 'StandardError=append:/var/log/eblocker-updater/install-eblocker-updates.errors.log' "$unit" \
    || fail "packaged eblocker-updater.service stderr log not in root-only dir"
reboot_unit="$temp/extract/lib/systemd/system/eblocker-reboot.service"
[[ -f "$reboot_unit" ]] || fail "missing packaged eblocker-reboot.service"
grep -Fxq 'LogsDirectory=eblocker-updater' "$reboot_unit" \
    || fail "packaged eblocker-reboot.service lacks LogsDirectory=eblocker-updater"
grep -Fxq 'LogsDirectoryMode=0700' "$reboot_unit" \
    || fail "packaged eblocker-reboot.service lacks LogsDirectoryMode=0700"
grep -Fxq 'StandardOutput=append:/var/log/eblocker-updater/eblocker-reboot.log' "$reboot_unit" \
    || fail "packaged eblocker-reboot.service stdout log not in root-only dir"
log_dir="$temp/extract/var/log/eblocker-updater"
[[ -d "$log_dir" && ! -L "$log_dir" ]] || fail "missing packaged /var/log/eblocker-updater directory"
grep -qE '^drwx------ root/root .* \./var/log/eblocker-updater/$' <(dpkg-deb -c "$deb") \
    || fail "packaged /var/log/eblocker-updater is not 0700 root:root in the deb"
[[ "$(stat -c %a "$log_dir")" == 700 ]] \
    || fail "packaged /var/log/eblocker-updater directory mode is not 0700"
if [[ "$(id -u)" == 0 ]]; then
    [[ "$(stat -c '%u %g' "$log_dir")" == "0 0" ]] \
        || fail "extracted /var/log/eblocker-updater is not root:root"
else
    pass "SKIPPED: extracted log-dir ownership check requires root (no non-interactive sudo)"
fi
pass "packaged units use root-only 0700 updater log dir and packaged directory enforces 0700 root:root"

# Packaged truncate_updater_logs behavior: normal logs are truncated, symlink
# targets stay untouched, FIFOs are skipped without blocking/aborting.
mkdir -p "$temp/logs"
printf 'old stdout\n' > "$temp/logs/install-eblocker-updates.log"
printf 'old stderr\n' > "$temp/logs/install-eblocker-updates.errors.log"
env EBLOCKER_UPDATER_LOG_DIR="$temp/logs" bash -c '
    set -euo pipefail
    source "$1"
    truncate_updater_logs
' -- "$bin/updater-common.sh" || fail "packaged truncate_updater_logs failed on normal logs"
[[ ! -s "$temp/logs/install-eblocker-updates.log" && ! -s "$temp/logs/install-eblocker-updates.errors.log" ]] \
    || fail "packaged truncate_updater_logs did not truncate normal logs"
victim="$temp/logs-victim"
printf 'keep packaged victim\n' > "$victim"
victim_before=$(sha256sum "$victim" | cut -d' ' -f1)
printf 'old stdout\n' > "$temp/logs/install-eblocker-updates.log"
rm -f "$temp/logs/install-eblocker-updates.errors.log"
ln -s "$victim" "$temp/logs/install-eblocker-updates.errors.log"
env EBLOCKER_UPDATER_LOG_DIR="$temp/logs" bash -c '
    set -euo pipefail
    source "$1"
    truncate_updater_logs
' -- "$bin/updater-common.sh" || fail "packaged truncate_updater_logs aborted on symlink"
[[ ! -s "$temp/logs/install-eblocker-updates.log" ]] \
    || fail "packaged truncate_updater_logs skipped normal log next to symlink"
[[ -L "$temp/logs/install-eblocker-updates.errors.log" ]] \
    || fail "packaged truncate_updater_logs replaced symlink"
[[ "$(sha256sum "$victim" | cut -d' ' -f1)" == "$victim_before" ]] \
    || fail "packaged truncate_updater_logs truncated symlink target"
rm -f "$temp/logs/install-eblocker-updates.errors.log"
mkfifo "$temp/logs/install-eblocker-updates.errors.log"
printf 'old stdout\n' > "$temp/logs/install-eblocker-updates.log"
timeout 10 env EBLOCKER_UPDATER_LOG_DIR="$temp/logs" bash -c '
    set -euo pipefail
    source "$1"
    truncate_updater_logs
' -- "$bin/updater-common.sh" || fail "packaged truncate_updater_logs blocked/aborted on FIFO"
[[ ! -s "$temp/logs/install-eblocker-updates.log" ]] \
    || fail "packaged truncate_updater_logs skipped normal log next to FIFO"
[[ -p "$temp/logs/install-eblocker-updates.errors.log" ]] \
    || fail "packaged truncate_updater_logs replaced FIFO"
rm -f "$temp/logs/install-eblocker-updates.errors.log"
hard_victim="$temp/packaged-hard-victim"
printf 'packaged hardlink victim\n' > "$hard_victim"
hard_before=$(sha256sum "$hard_victim" | cut -d' ' -f1)
ln "$hard_victim" "$temp/logs/install-eblocker-updates.errors.log"
printf 'old stdout\n' > "$temp/logs/install-eblocker-updates.log"
env EBLOCKER_UPDATER_LOG_DIR="$temp/logs" bash -c '
    set -euo pipefail
    source "$1"
    truncate_updater_logs
' -- "$bin/updater-common.sh" || fail "packaged truncate_updater_logs aborted on hardlink"
[[ ! -s "$temp/logs/install-eblocker-updates.log" ]] \
    || fail "packaged truncate_updater_logs skipped normal log next to hardlink"
[[ "$(stat -c %h "$temp/logs/install-eblocker-updates.errors.log")" == 2 ]] \
    || fail "packaged truncate_updater_logs replaced hardlinked log"
[[ "$(sha256sum "$hard_victim" | cut -d' ' -f1)" == "$hard_before" ]] \
    || fail "packaged truncate_updater_logs truncated hardlink target"
if [[ "$(id -u)" == 0 ]]; then
    rm -f "$temp/logs/install-eblocker-updates.errors.log"
    printf 'packaged foreign log\n' > "$temp/logs/install-eblocker-updates.errors.log"
    chown 65534:65534 "$temp/logs/install-eblocker-updates.errors.log"
    printf 'old stdout\n' > "$temp/logs/install-eblocker-updates.log"
    env EBLOCKER_UPDATER_LOG_DIR="$temp/logs" bash -c '
        set -euo pipefail
        source "$1"
        truncate_updater_logs
    ' -- "$bin/updater-common.sh" || fail "packaged truncate_updater_logs aborted on foreign log"
    [[ ! -s "$temp/logs/install-eblocker-updates.log" ]] \
        || fail "packaged truncate_updater_logs skipped normal log next to foreign log"
    grep -Fq 'packaged foreign log' "$temp/logs/install-eblocker-updates.errors.log" \
        || fail "packaged truncate_updater_logs truncated foreign-owned log"
else
    pass "SKIPPED: packaged foreign-owner truncation case requires root (no non-interactive sudo)"
fi
pass "packaged log truncation is symlink/hardlink-safe, regular-file/owner-guarded and fail-safe"

# Packaged updater-log-run: legitimate append/truncate and adversarial paths.
printf 'packaged append old\n' > "$temp/logs/append.log"
chmod 600 "$temp/logs/append.log"
"$bin/updater-log-run" append "$temp/logs/append.log" "$temp/logs/append.errors.log" -- \
    /bin/sh -c 'echo "packaged append new"; echo "packaged append err" >&2' \
    || fail "packaged updater-log-run append failed"
grep -Fxq 'packaged append old' "$temp/logs/append.log" \
    || fail "packaged updater-log-run append lost existing content"
grep -Fxq 'packaged append new' "$temp/logs/append.log" \
    || fail "packaged updater-log-run append missing stdout"
grep -Fxq 'packaged append err' "$temp/logs/append.errors.log" \
    || fail "packaged updater-log-run append missing stderr"
printf 'packaged truncate old\n' > "$temp/logs/truncate.log"
chmod 600 "$temp/logs/truncate.log"
"$bin/updater-log-run" truncate "$temp/logs/truncate.log" "$temp/logs/truncate.errors.log" -- \
    /bin/sh -c 'echo "packaged truncate new"; echo "packaged truncate err" >&2' \
    || fail "packaged updater-log-run truncate failed"
[[ "$(cat "$temp/logs/truncate.log")" == "packaged truncate new" ]] \
    || fail "packaged updater-log-run truncate did not replace stdout"
[[ "$(cat "$temp/logs/truncate.errors.log")" == "packaged truncate err" ]] \
    || fail "packaged updater-log-run truncate did not replace stderr"
victim="$temp/logs-victim"
printf 'keep packaged helper victim\n' > "$victim"
victim_before=$(sha256sum "$victim" | cut -d' ' -f1)
ln -s "$victim" "$temp/logs/symlink.log"
timeout 5 "$bin/updater-log-run" truncate "$temp/logs/symlink.log" "$temp/logs/symlink.err" -- \
    /bin/true || fail "packaged updater-log-run aborted on symlink"
[[ "$(sha256sum "$victim" | cut -d' ' -f1)" == "$victim_before" ]] \
    || fail "packaged updater-log-run followed symlink"
mkfifo "$temp/logs/fifo.log"
timeout 5 "$bin/updater-log-run" append "$temp/logs/fifo.log" "$temp/logs/fifo.err" -- \
    /bin/true || fail "packaged updater-log-run blocked/failed on FIFO"
[[ -p "$temp/logs/fifo.log" ]] || fail "packaged updater-log-run replaced FIFO"
hard_victim="$temp/logs-hard-victim"
printf 'keep packaged helper hardlink\n' > "$hard_victim"
hard_before=$(sha256sum "$hard_victim" | cut -d' ' -f1)
ln "$hard_victim" "$temp/logs/hard.log"
timeout 5 "$bin/updater-log-run" append "$temp/logs/hard.log" "$temp/logs/hard.err" -- \
    /bin/true || fail "packaged updater-log-run aborted on hardlink"
[[ "$(sha256sum "$hard_victim" | cut -d' ' -f1)" == "$hard_before" ]] \
    || fail "packaged updater-log-run modified hardlink target"
pass "packaged updater-log-run safely opens append/truncate logs and refuses symlink/FIFO/hardlink paths"

# Packaged log-read-safe reads/greps/copies only validated regular logs.
printf 'SECRET-PACKAGED-VICTIM\n' > "$temp/log-read-victim"
ln -s "$temp/log-read-victim" "$temp/log-read-symlink"
if timeout 5 "$bin/log-read-safe" read "$temp/log-read-symlink" root > "$temp/log-read-symlink.out" 2>/dev/null; then
    fail "packaged log-read-safe accepted symlink"
fi
[[ ! -s "$temp/log-read-symlink.out" ]] || fail "packaged log-read-safe leaked symlink target"
printf 'safe line\n' > "$temp/log-read-regular"
"$bin/log-read-safe" read "$temp/log-read-regular" root > "$temp/log-read-regular.out" \
    || fail "packaged log-read-safe failed legit file"
grep -Fxq 'safe line' "$temp/log-read-regular.out" || fail "packaged log-read-safe wrong output"
mkdir -p "$temp/log-read-grep"
printf '2027 [ERROR] OutOfMemoryError packaged\n' > "$temp/log-read-grep/eblocker-system.log"
ln -s "$temp/log-read-victim" "$temp/log-read-grep/eblocker-system.log.evil"
"$bin/log-read-safe" grep "$temp/log-read-grep" eblocker-system.log 'OutOfMemoryError' \
    > "$temp/log-read-grep.out" 2>/dev/null || fail "packaged log-read-safe grep failed"
grep -Fxq '2027 [ERROR] OutOfMemoryError packaged' "$temp/log-read-grep.out" \
    || fail "packaged log-read-safe grep missed match"
if grep -Fq 'SECRET-PACKAGED-VICTIM' "$temp/log-read-grep.out"; then
    fail "packaged log-read-safe grep followed symlink"
fi
echo "safe copy" > "$temp/log-read-src"
"$bin/log-read-safe" copy "$temp/log-read-src" root "$temp/log-read-dest" \
    || fail "packaged log-read-safe copy failed"
grep -Fxq 'safe copy' "$temp/log-read-dest" || fail "packaged log-read-safe copy wrong content"
mkdir -p "$temp/pub-stage" "$temp/pub-base"
chmod 700 "$temp/pub-stage" "$temp/pub-base"
printf 'published packaged\n' > "$temp/pub-stage/eblocker-status.log"
mkdir -m 700 "$temp/pub-base/diag-raw-pkg"
"$bin/log-read-safe" publish-tree "$temp/pub-stage" "$temp/pub-base/diag-raw-pkg" 0 \
    || fail "packaged log-read-safe publish-tree failed"
grep -Fxq 'published packaged' "$temp/pub-base/diag-raw-pkg/eblocker-status.log" \
    || fail "packaged log-read-safe publish-tree wrong content"
pass "packaged log-read-safe safely reads/greps/copies/publishes and rejects symlink targets"

# State writer/coalescing/drain behavior from the extracted packaged library.
mkdir -p "$temp/state"
# shellcheck disable=SC2016
env EBLOCKER_UPDATER_REBOOT_PENDING_FILE="$temp/state/pending" \
    EBLOCKER_UPDATER_DRAIN_STATE_FILE="$temp/state/drain" \
    EBLOCKER_UPDATE_SETTINGS_FILE="$temp/state/no-settings" \
    bash -c '
        set -euo pipefail
        source "$1"
        init_quiet_update_settings
        merged=$(mark_reboot_pending "libc6:amd64,systemd" 1)
        [[ "$merged" == "libc6,systemd" ]]
        grep -Fxq "pending=1" "$EBLOCKER_UPDATER_REBOOT_PENDING_FILE"
        grep -Fxq "reason=libc6,systemd" "$EBLOCKER_UPDATER_REBOOT_PENDING_FILE"
        grep -Fxq "automatic=1" "$EBLOCKER_UPDATER_REBOOT_PENDING_FILE"
        update_reboot_pending_state waiting 12345
        grep -Fxq "scheduledAt=12345" "$EBLOCKER_UPDATER_REBOOT_PENDING_FILE"
        write_drain_state draining restart
        grep -Fxq "state=draining" "$EBLOCKER_UPDATER_DRAIN_STATE_FILE"
        clear_drain_state
        grep -Fxq "state=idle" "$EBLOCKER_UPDATER_DRAIN_STATE_FILE"
    ' -- "$bin/updater-common.sh" || fail "packaged updater-common.sh state writes failed"
pass "packaged state writer/coalescing/drain state behavior works"

# Gated reboot script from the package exits cleanly when no reboot is pending.
mkdir -p "$temp/reboot"
env EBLOCKER_UPDATER_PATH="/usr/bin:/bin" \
    EBLOCKER_UPDATER_REBOOT_PENDING_FILE="$temp/reboot/pending" \
    EBLOCKER_REBOOT_FLAG="$temp/reboot/flag" \
    EBLOCKER_REBOOT_PKGS="$temp/reboot/pkgs" \
    EBLOCKER_UPDATER_REBOOT_LOCK="$temp/reboot/lock" \
    EBLOCKER_UPDATER_DRAIN_STATE_FILE="$temp/reboot/drain" \
    EBLOCKER_UPDATER_RESTART_NEEDED="$temp/reboot/restart" \
    EBLOCKER_UPDATER_REBOOT_NOW_MARKER="$temp/reboot/reboot-now" \
    EBLOCKER_UPDATE_NOW_MARKER="$temp/reboot/now" \
    EBLOCKER_UPDATE_RUNNING_MARKER="$temp/reboot/running" \
    EBLOCKER_UPDATE_SETTINGS_FILE="$temp/reboot/no-settings" \
    bash "$bin/eblocker-reboot.sh" > "$temp/reboot/log" 2>&1 \
    || fail "packaged eblocker-reboot.sh failed no-pending path"
grep -Fq 'Update: reboot gate: no reboot pending' "$temp/reboot/log" \
    || fail "packaged eblocker-reboot.sh no-pending output missing"
[[ "$(stat -c %a "$temp/reboot/lock")" == 600 ]] \
    || fail "packaged eblocker-reboot.sh lock mode is not 600"
pass "packaged reboot gate executes and creates a mode-0600 lock"

# Controlled restart helper from the package handles empty staged state.
mkdir -p "$temp/restart"
env EBLOCKER_UPDATER_PATH="/usr/bin:/bin" \
    EBLOCKER_UPDATER_RESTART_NEEDED="$temp/restart/none" \
    EBLOCKER_UPDATER_DRAIN_STATE_FILE="$temp/restart/drain" \
    EBLOCKER_UPDATE_SETTINGS_FILE="$temp/restart/no-settings" \
    bash "$bin/updater-restart-services.sh" > "$temp/restart/log" 2>&1 \
    || fail "packaged updater-restart-services.sh failed empty path"
grep -Fq 'Update: no staged service restarts' "$temp/restart/log" \
    || fail "packaged updater-restart-services.sh empty output missing"
grep -Fxq 'state=idle' "$temp/restart/drain" \
    || fail "packaged updater-restart-services.sh did not reset drain state"
pass "packaged controlled restart helper executes"

# Packaged recovery helper fails closed before dpkg while a reboot gate is pending.
mkdir -p "$temp/recovery"
printf 'pending=1\nreason=libc6\nrequestedAt=900\nautomatic=1\nstate=waiting\nscheduledAt=1000\n' \
    > "$temp/recovery/pending"
if env EBLOCKER_UPDATER_REBOOT_PENDING_FILE="$temp/recovery/pending" \
    EBLOCKER_REBOOT_FLAG="$temp/recovery/flag" \
    EBLOCKER_UPDATER_REBOOT_LOCK="$temp/recovery/lock" \
    EBLOCKER_UPDATE_RUNNING_MARKER="$temp/recovery/running" \
    bash "$bin/recover-eblocker-updates.sh" > "$temp/recovery/log" 2>&1; then
    fail "packaged recovery ran while reboot pending"
fi
grep -Fq 'Reboot gate pending or active; refusing update recovery' "$temp/recovery/log" \
    || fail "packaged recovery pending-gate refusal missing"
[[ ! -e "$temp/recovery/running" ]] || fail "packaged blocked recovery wrote running marker"
pass "packaged recovery helper refuses while reboot gate is pending"

# Packaged diagnostics script is byte-identical to source and uses safe staged publish.
if [[ -f "$temp/extract/opt/eblocker-icap/scripts/diagnostics-report" ]]; then
    cmp -s "$root/eblocker-icapserver/src/main/package/scripts/diagnostics-report" \
        "$temp/extract/opt/eblocker-icap/scripts/diagnostics-report" \
        || fail "packaged diagnostics-report differs from source"
fi
grep -Fq '"$SAFE_LOG" publish-tree "$STAGE_DIR" "$DEST_DIR" "$DEST_OWNER_UID"' \
    "$temp/extract/opt/eblocker-icap/scripts/diagnostics-report" \
    || fail "packaged diagnostics-report lacks safe staged publish"
if grep -Fq 'chown --recursive' "$temp/extract/opt/eblocker-icap/scripts/diagnostics-report"; then
    fail "packaged diagnostics-report still contains recursive chown"
fi
pass "packaged diagnostics-report matches source and publishes via safe staging"

# Control postinst (if extracted) is byte-identical for icapserver.
dpkg-deb -e "$deb" "$temp/control"
if [[ -f "$temp/control/postinst" ]]; then
    cmp -s "$root/eblocker-icapserver/src/deb/control/postinst" "$temp/control/postinst" \
        || fail "packaged icapserver postinst differs from source"
fi
pass "packaged icapserver control postinst matches source"

# Packaged baseconfig DHCP hardening: helper, canonical hook, tmpfiles, 0700 dir.
base_deb=${2:-}
if [[ -z "$base_deb" ]]; then
    base_deb=$(find "$root/eblocker-baseconfig/target" -maxdepth 1 -name 'eblocker-baseconfig_*_all.deb' -printf '%T@ %p\n' 2>/dev/null | sort -nr | head -1 | cut -d' ' -f2- || true)
fi
[[ -n "$base_deb" && -f "$base_deb" ]] || {
    echo "FAIL: missing built eblocker-baseconfig deb (run Maven package/verify first)" >&2
    exit 1
}
base_temp="$temp/baseconfig"
mkdir -p "$base_temp/extract"
dpkg-deb -x "$base_deb" "$base_temp/extract"
base_contents=$(dpkg-deb -c "$base_deb")
grep -qE '^drwx------ root/root .* \./var/log/eblocker-dhcp/$' <<< "$base_contents" \
    || fail "packaged /var/log/eblocker-dhcp is not 0700 root:root"
grep -qE '^-rwxr-xr-x root/root .* \./opt/eblocker-baseconfig/bin/eblocker-dhcp-log$' <<< "$base_contents" \
    || fail "packaged eblocker-dhcp-log is not 0755 root:root"
grep -qE '^-rw-r--r-- root/root .* \./opt/eblocker-baseconfig/share/updateIP$' <<< "$base_contents" \
    || fail "packaged canonical updateIP share is not 0644 root:root"
grep -qE '^-rw-r--r-- root/root .* \./lib/tmpfiles\.d/eblocker-dhcp\.conf$' <<< "$base_contents" \
    || fail "packaged eblocker-dhcp tmpfiles drop-in is not 0644 root:root"
base_helper="$base_temp/extract/opt/eblocker-baseconfig/bin/eblocker-dhcp-log"
base_share="$base_temp/extract/opt/eblocker-baseconfig/share/updateIP"
base_hook="$base_temp/extract/etc/dhcp/dhclient-exit-hooks.d/updateIP"
base_tmpfiles="$base_temp/extract/lib/tmpfiles.d/eblocker-dhcp.conf"
[[ -f "$base_helper" && -f "$base_share" && -f "$base_hook" && -f "$base_tmpfiles" ]] \
    || fail "packaged baseconfig files missing after extraction"
perl -c "$base_helper" || fail "packaged eblocker-dhcp-log fails perl -c"
cmp -s "$root/eblocker-baseconfig/src/main/package/bin/eblocker-dhcp-log" "$base_helper" \
    || fail "packaged eblocker-dhcp-log differs from source"
cmp -s "$base_hook" "$base_share" \
    || fail "packaged /etc updateIP differs from canonical share updateIP"
cmp -s "$root/eblocker-baseconfig/src/main/setup/etc/dhcp/dhclient-exit-hooks.d/updateIP" "$base_hook" \
    || fail "packaged updateIP hook differs from source (Maven filtering or stale package?)"
grep -Fq '/opt/eblocker-baseconfig/bin/eblocker-dhcp-log' "$base_hook" \
    || fail "packaged updateIP does not invoke the safe helper"
if grep -Fq '/var/log/eblocker/lastreceived_dhcp_ip.log' "$base_hook"; then
    fail "packaged updateIP still uses the legacy icapd-owned DHCP log path"
fi
grep -Eq '^d /var/log/eblocker-dhcp 0700 root root -$' "$base_tmpfiles" \
    || fail "packaged tmpfiles drop-in lacks root-only DHCP log directory"
dpkg-deb -e "$base_deb" "$base_temp/control"
if [[ -f "$base_temp/control/postinst" ]]; then
    cmp -s "$root/eblocker-baseconfig/src/deb/control/postinst" "$base_temp/control/postinst" \
        || fail "packaged baseconfig postinst differs from source"
fi
grep -Eq '^\.?/?etc/dhcp/dhclient-exit-hooks\.d/updateIP$' "$base_temp/control/conffiles" \
    || fail "updateIP missing from baseconfig conffiles"
mkdir -p "$base_temp/logs" && chmod 700 "$base_temp/logs"
"$base_helper" write "$base_temp/logs" "At packaged test" "192.0.2.99" \
    || fail "packaged eblocker-dhcp-log failed legit write"
grep -Fxq '192.0.2.99' "$base_temp/logs/lastreceived_dhcp_ip.log" \
    || fail "packaged eblocker-dhcp-log wrote wrong content"
[[ "$(stat -c '%a %u' "$base_temp/logs/lastreceived_dhcp_ip.log")" == "600 0" ]] \
    || fail "packaged eblocker-dhcp-log wrote wrong mode/owner"
pass "packaged baseconfig ships safe DHCP helper/hook, tmpfiles and 0700 log dir"

printf 'all packaged helper tests passed\n'
