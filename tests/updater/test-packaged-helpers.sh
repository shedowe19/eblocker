#!/usr/bin/env bash
# Verify the *packaged* updater helpers from a built eblocker-icapserver deb:
# - new/changed shell helpers are byte-identical to source (catches Maven
#   resource-filtering corruption such as substituted ${file} expressions),
# - no build-host/worktree paths leak into packaged helper scripts,
# - extracted helpers pass syntax checks and execute state-write/reboot-gate/
#   restart-helper behavior from the extracted files.
set -euo pipefail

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
pass "packaged updater unit sets root-only UMask=0077"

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
pass "packaged log truncation is symlink-safe, regular-file guarded and fail-safe"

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

# Control postinst (if extracted) is byte-identical for icapserver.
dpkg-deb -e "$deb" "$temp/control"
if [[ -f "$temp/control/postinst" ]]; then
    cmp -s "$root/eblocker-icapserver/src/deb/control/postinst" "$temp/control/postinst" \
        || fail "packaged icapserver postinst differs from source"
fi
pass "packaged icapserver control postinst matches source"

printf 'all packaged helper tests passed\n'
