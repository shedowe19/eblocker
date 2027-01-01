#!/bin/bash
# Gated reboot for eBlocker updates. Started by eblocker-reboot.service after a
# successful updater run (OnSuccess). Coalesces pending reboot requests, waits
# for a bounded quiet-traffic window, drains active connections and only clears
# the pending/reboot-required flags after systemctl reboot succeeds.

set -u
export PATH="${EBLOCKER_UPDATER_PATH:-/usr/sbin:/usr/bin:/sbin:/bin}"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=updater-common.sh
# shellcheck disable=SC1091
source "$SCRIPT_DIR/updater-common.sh"

REBOOT_LOCK_FILE="${EBLOCKER_UPDATER_REBOOT_LOCK:-/run/eblocker-updater-reboot.lock}"

main() {
    init_quiet_update_settings
    local pending_file flag_file lock_file reason flag_reasons merged automatic now max_wait scheduled unit
    pending_file=$(reboot_pending_file)
    flag_file=$(reboot_flag_file)

    if command -v flock >/dev/null 2>&1; then
        lock_file=$REBOOT_LOCK_FILE
        mkdir -p "$(dirname "$lock_file")" 2>/dev/null || true
        exec 9>"$lock_file" 2>/dev/null || true
        if ! flock -n 9 2>/dev/null; then
            echo "Update: reboot gate already running"
            return 0
        fi
    fi

    if [[ ! -f "$pending_file" && ! -e "$flag_file" ]]; then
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

    if [[ "$QUIET_UPDATE_ENABLED" != 1 ]]; then
        echo "Update: quiet-network deferral disabled"
    elif [[ "$automatic" == 1 ]]; then
        wait_for_quiet_network "$QUIET_UPDATE_MAX_WAIT" "$QUIET_UPDATE_WINDOW" "$QUIET_UPDATE_INTERVAL" "$QUIET_UPDATE_THRESHOLD_BYTES" "automatic reboot" || \
            echo "Update: quiet-network wait interrupted, proceeding with reboot"
        if (( MANUAL_PREEMPTED )); then
            echo "Update: manual update requested, proceeding with reboot"
        fi
    else
        echo "Update: manual update, skipping reboot quiet-network deferral"
    fi

    update_reboot_pending_state "draining" "$scheduled"
    write_drain_state "draining" "reboot"
    echo "Update: draining connections before reboot"
    if command -v systemctl >/dev/null 2>&1; then
        if systemctl is-active --quiet squid.service; then
            echo "Update: draining Squid connections before reboot (timeout ${DRAIN_SECONDS}s)"
            run_bounded "$DRAIN_SECONDS" systemctl stop squid.service || \
                echo "Update: Squid drain timed out or failed; continuing"
        fi
        # Stop TLS/QUIC frontends after Squid has drained; both have bounded
        # graceful-shutdown handlers in the Go proxies.
        for unit in eblocker-quic-proxy eblocker-tls-forwarder; do
            if systemctl is-active --quiet "$unit"; then
                echo "Update: stopping $unit after Squid drain (timeout ${DRAIN_SECONDS}s)"
                run_bounded "$DRAIN_SECONDS" systemctl stop "$unit" || \
                    echo "Update: stop of $unit timed out or failed; continuing"
            fi
        done
    else
        echo "Update: systemctl unavailable; skipping connection drain"
    fi

    update_reboot_pending_state "rebooting" "$scheduled"
    write_drain_state "rebooting" "reboot"
    sync
    echo "Update: rebooting now: reason=$merged"
    if command -v systemctl >/dev/null 2>&1 && run_bounded 30 systemctl reboot; then
        clear_reboot_pending
        clear_drain_state
        echo "Update: reboot triggered"
        return 0
    fi
    echo "Update: reboot command failed; keeping reboot pending"
    update_reboot_pending_state "pending" "$scheduled"
    clear_drain_state
    return 1
}

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
    main "$@"
fi
