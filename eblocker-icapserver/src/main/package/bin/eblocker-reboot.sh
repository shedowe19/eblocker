#!/bin/bash
# Gated reboot for eBlocker updates. Started by eblocker-reboot.service after a
# successful updater run (OnSuccess). Coalesces pending reboot requests, waits
# for a bounded quiet-traffic window, drains active connections and only clears
# the pending/reboot-required flags after systemctl reboot succeeds. On abort
# or reboot-command failure previously active frontends are restarted.

set -u
export PATH="${EBLOCKER_UPDATER_PATH:-/usr/sbin:/usr/bin:/sbin:/bin}"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=updater-common.sh
# shellcheck disable=SC1091
source "$SCRIPT_DIR/updater-common.sh"

REBOOT_LOCK_FILE="${EBLOCKER_UPDATER_REBOOT_LOCK:-/run/eblocker-updater-reboot.lock}"
SQUID_STOPPED=0
QUIC_STOPPED=0
TLS_STOPPED=0
FRONTENDS_STOPPED=0
REBOOT_SUCCESS=0

# Acquire a root/current-user-only 0600 lock file. Returns 0 when acquired,
# 2 when another valid gate run already holds the lock, 1 for any lock error.
acquire_reboot_lock() {
    local lock_file=$1
    local current_uid uid mode parent
    if ! command -v flock >/dev/null 2>&1; then
        echo "Update: reboot gate lock helper unavailable; continuing without lock"
        return 0
    fi
    current_uid=$(id -u)
    parent=$(dirname "$lock_file")
    if ! mkdir -p "$parent" 2>/dev/null; then
        echo "Update: reboot gate lock directory error: $parent"
        return 1
    fi
    if [[ -L "$lock_file" ]]; then
        echo "Update: reboot gate lock invalid (symlink): $lock_file"
        return 1
    fi
    if [[ -e "$lock_file" ]]; then
        uid=$(stat -c %u "$lock_file" 2>/dev/null || echo bad)
        mode=$(stat -c %a "$lock_file" 2>/dev/null || echo bad)
        if [[ "$uid" != "$current_uid" ]] || { (( current_uid == 0 )) && [[ "$uid" != 0 ]]; }; then
            echo "Update: reboot gate lock invalid owner: $lock_file"
            return 1
        fi
        if [[ "$mode" != "600" ]]; then
            echo "Update: reboot gate lock invalid mode ($mode): $lock_file"
            return 1
        fi
    else
        if ! ( umask 077; set -C; : > "$lock_file" ) 2>/dev/null; then
            echo "Update: reboot gate lock create failed: $lock_file"
            return 1
        fi
        if ! chmod 0600 "$lock_file" 2>/dev/null; then
            echo "Update: reboot gate lock chmod failed: $lock_file"
            return 1
        fi
        if (( current_uid == 0 )); then
            if ! chown root:root "$lock_file" 2>/dev/null; then
                echo "Update: reboot gate lock chown failed: $lock_file"
                return 1
            fi
        fi
    fi
    if ! exec 9<>"$lock_file" 2>/dev/null; then
        echo "Update: reboot gate lock open failed: $lock_file"
        return 1
    fi
    if ! flock -n 9 2>/dev/null; then
        echo "Update: reboot gate already running"
        return 2
    fi
    return 0
}

updater_active_runtime() {
    if updater_active_live; then
        return 0
    fi
    if command -v systemctl >/dev/null 2>&1 && systemctl is-active --quiet eblocker-updater.service; then
        return 0
    fi
    return 1
}

restore_frontends() {
    if (( FRONTENDS_STOPPED == 0 )); then
        return 0
    fi
    if ! command -v systemctl >/dev/null 2>&1; then
        FRONTENDS_STOPPED=0
        return 0
    fi
    if (( TLS_STOPPED )); then
        echo "Update: restarting eblocker-tls-forwarder after aborted reboot"
        run_bounded "$DRAIN_SECONDS" systemctl start eblocker-tls-forwarder || \
            echo "Update: restart of eblocker-tls-forwarder failed"
        TLS_STOPPED=0
    fi
    if (( QUIC_STOPPED )); then
        echo "Update: restarting eblocker-quic-proxy after aborted reboot"
        run_bounded "$DRAIN_SECONDS" systemctl start eblocker-quic-proxy || \
            echo "Update: restart of eblocker-quic-proxy failed"
        QUIC_STOPPED=0
    fi
    if (( SQUID_STOPPED )); then
        echo "Update: restarting squid.service after aborted reboot"
        run_bounded "$DRAIN_SECONDS" systemctl start squid.service || \
            echo "Update: restart of squid.service failed"
        SQUID_STOPPED=0
    fi
    FRONTENDS_STOPPED=0
    return 0
}

cleanup_on_exit() {
    if (( REBOOT_SUCCESS == 0 )); then
        restore_frontends
    fi
}

main() {
    init_quiet_update_settings
    local pending_file flag_file lock_file lock_rc reason flag_reasons merged automatic now max_wait scheduled unit
    local reboot_now_marker
    pending_file=$(reboot_pending_file)
    flag_file=$(reboot_flag_file)
    reboot_now_marker=$(reboot_now_marker_file)

    lock_file=$REBOOT_LOCK_FILE
    acquire_reboot_lock "$lock_file"
    lock_rc=$?
    if (( lock_rc == 2 )); then
        return 0
    fi
    if (( lock_rc != 0 )); then
        return 1
    fi

    trap cleanup_on_exit EXIT
    trap 'exit 143' TERM
    trap 'exit 130' INT
    trap 'exit 129' HUP

    if [[ ! -f "$pending_file" && ! -e "$flag_file" ]]; then
        rm -f "$reboot_now_marker"
        echo "Update: reboot gate: no reboot pending"
        return 0
    fi

    if [[ ! -f "$pending_file" ]]; then
        flag_reasons=$(classify_reboot_reasons "" | sort -u | tr '\n' ',')
        flag_reasons=${flag_reasons%,}
        if [[ -z "$flag_reasons" ]]; then
            flag_reasons="package-requested"
        fi
        mark_reboot_pending "$flag_reasons" 1 >/dev/null || true
    fi

    reason=$(read_state_value "$pending_file" reason 2>/dev/null || true)
    flag_reasons=$(classify_reboot_reasons "" | sort -u | tr '\n' ',')
    flag_reasons=${flag_reasons%,}
    merged=$(mark_reboot_pending "${reason},${flag_reasons}" 1 2>/dev/null) || merged=$(sanitize_reason_tokens "${reason},${flag_reasons}")
    if [[ -z "$merged" ]]; then
        merged="package-requested"
    fi
    automatic=$(read_state_value "$pending_file" automatic 2>/dev/null || echo 1)
    if [[ "$automatic" != 0 ]]; then
        automatic=1
    fi

    now=$(date +%s 2>/dev/null || echo 0)
    max_wait=$QUIET_UPDATE_MAX_WAIT
    scheduled=$(read_state_value "$pending_file" scheduledAt 2>/dev/null || true)
    if [[ ! "$scheduled" =~ ^[0-9]+$ ]] || (( scheduled <= now )); then
        scheduled=$((now + max_wait))
    fi

    update_reboot_pending_state "waiting" "$scheduled"
    write_drain_state "waiting" "reboot"
    echo "Update: reboot pending: reason=$merged latest-after=${max_wait}s"

    if updater_active_runtime; then
        rm -f "$reboot_now_marker"
        echo "Update: reboot gate: updater active, deferring reboot"
        update_reboot_pending_state "pending" "$scheduled"
        clear_drain_state
        return 1
    fi

    if [[ "$QUIET_UPDATE_ENABLED" != 1 ]]; then
        rm -f "$reboot_now_marker"
        echo "Update: quiet-network deferral disabled"
    elif [[ "$automatic" == 1 ]]; then
        wait_for_quiet_network "$QUIET_UPDATE_MAX_WAIT" "$QUIET_UPDATE_WINDOW" "$QUIET_UPDATE_INTERVAL" "$QUIET_UPDATE_THRESHOLD_BYTES" "automatic reboot" "$reboot_now_marker" || \
            echo "Update: quiet-network wait interrupted, proceeding with reboot"
        if (( MANUAL_PREEMPTED )); then
            echo "Update: manual update requested, proceeding with reboot"
        fi
    else
        rm -f "$reboot_now_marker"
        echo "Update: manual update, skipping reboot quiet-network deferral"
    fi
    # The reboot-now marker only preempts the quiet wait above; clear any
    # unconsumed marker so early exits/disabled waits do not leave it stale.
    rm -f "$reboot_now_marker"

    if updater_active_runtime; then
        rm -f "$reboot_now_marker"
        echo "Update: reboot gate: updater active, deferring reboot"
        update_reboot_pending_state "pending" "$scheduled"
        clear_drain_state
        return 1
    fi

    update_reboot_pending_state "draining" "$scheduled"
    write_drain_state "draining" "reboot"
    echo "Update: draining connections before reboot"
    if command -v systemctl >/dev/null 2>&1; then
        if systemctl is-active --quiet squid.service; then
            SQUID_STOPPED=1
            FRONTENDS_STOPPED=1
            echo "Update: draining Squid connections before reboot (timeout ${DRAIN_SECONDS}s)"
            run_bounded "$DRAIN_SECONDS" systemctl stop squid.service || \
                echo "Update: Squid drain timed out or failed; continuing"
        fi
        # Stop TLS/QUIC frontends after Squid has drained; both have bounded
        # graceful-shutdown handlers in the Go proxies.
        for unit in eblocker-quic-proxy eblocker-tls-forwarder; do
            if systemctl is-active --quiet "$unit"; then
                if [[ "$unit" == "eblocker-quic-proxy" ]]; then
                    QUIC_STOPPED=1
                else
                    TLS_STOPPED=1
                fi
                FRONTENDS_STOPPED=1
                echo "Update: stopping $unit after Squid drain (timeout ${DRAIN_SECONDS}s)"
                run_bounded "$DRAIN_SECONDS" systemctl stop "$unit" || \
                    echo "Update: stop of $unit timed out or failed; continuing"
            fi
        done
    else
        echo "Update: systemctl unavailable; skipping connection drain"
    fi

    if updater_active_runtime; then
        rm -f "$reboot_now_marker"
        echo "Update: reboot gate: updater active, aborting reboot and restoring frontends"
        restore_frontends
        update_reboot_pending_state "pending" "$scheduled"
        clear_drain_state
        return 1
    fi

    update_reboot_pending_state "rebooting" "$scheduled"
    write_drain_state "rebooting" "reboot"
    sync
    echo "Update: rebooting now: reason=$merged"
    if command -v systemctl >/dev/null 2>&1 && run_bounded 30 systemctl reboot; then
        REBOOT_SUCCESS=1
        FRONTENDS_STOPPED=0
        rm -f "$reboot_now_marker"
        clear_reboot_pending
        clear_drain_state
        echo "Update: reboot triggered"
        return 0
    fi
    echo "Update: reboot command failed; keeping reboot pending"
    rm -f "$reboot_now_marker"
    restore_frontends
    update_reboot_pending_state "pending" "$scheduled"
    clear_drain_state
    return 1
}

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
    main "$@"
fi
