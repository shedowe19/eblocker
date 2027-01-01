#!/bin/bash
# Controlled drain and restart of services staged by package maintainer
# scripts while an updater run is active. Runs as root from
# install-eblocker-updates.sh after package installation.

set -u
export PATH="${EBLOCKER_UPDATER_PATH:-/usr/sbin:/usr/bin:/sbin:/bin}"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=updater-common.sh
# shellcheck disable=SC1091
source "$SCRIPT_DIR/updater-common.sh"

SERVICE_TIMEOUT=330

STAGED_UNITS=()

read_staged_units() {
    local file
    local size
    local unit
    local -A seen=()
    STAGED_UNITS=()
    file=$(restart_needed_file)
    if [[ ! -f "$file" || -L "$file" || ! -r "$file" ]]; then
        return 0
    fi
    size=$(wc -c < "$file" 2>/dev/null || echo 0)
    if [[ ! "$size" =~ ^[0-9]+$ ]] || (( size > 4096 )); then
        return 0
    fi
    while IFS= read -r unit || [[ -n "$unit" ]]; do
        unit=${unit%$'\r'}
        case "$unit" in
            icapserver.service) unit=icapserver ;;
            certvalidator.service) unit=certvalidator ;;
            eblocker-tls-forwarder.service) unit=eblocker-tls-forwarder ;;
            eblocker-quic-proxy.service) unit=eblocker-quic-proxy ;;
            squid.service) unit=squid ;;
        esac
        if is_known_restart_unit "$unit" && [[ -z "${seen[$unit]:-}" ]]; then
            seen["$unit"]=1
            STAGED_UNITS+=("$unit")
        fi
    done < "$file"
}

unit_staged() {
    local unit
    for unit in "${STAGED_UNITS[@]}"; do
        if [[ "$unit" == "$1" ]]; then
            return 0
        fi
    done
    return 1
}

service_active() {
    if command -v systemctl >/dev/null 2>&1; then
        systemctl is-active --quiet "$1"
        return $?
    fi
    return 1
}

stop_frontend() {
    local unit=$1
    if service_active "$unit"; then
        echo "Update: draining connections: stopping $unit gracefully (timeout ${DRAIN_SECONDS}s)"
        if ! run_bounded "$DRAIN_SECONDS" systemctl stop "$unit"; then
            echo "Update: stop of $unit timed out or failed; continuing"
        fi
    fi
}

main() {
    init_quiet_update_settings
    read_staged_units
    if (( ${#STAGED_UNITS[@]} == 0 )); then
        echo "Update: no staged service restarts"
        rm -f "$(restart_needed_file)"
        clear_drain_state
        return 0
    fi

    local core=0 unit
    for unit in "${STAGED_UNITS[@]}"; do
        if is_core_restart_unit "$unit"; then
            core=1
        fi
    done

    local squid_active=0 tls_active=0 quic_active=0
    if (( core )); then
        write_drain_state "draining" "restart" "${STAGED_UNITS[*]}"
        echo "Update: draining connections before service restart: ${STAGED_UNITS[*]}"
        if command -v systemctl >/dev/null 2>&1; then
            if service_active squid.service; then squid_active=1; fi
            if service_active eblocker-tls-forwarder; then tls_active=1; fi
            if service_active eblocker-quic-proxy; then quic_active=1; fi
            # Squid drains HTTP/HTTPS connections gracefully (shutdown_lifetime);
            # TLS and QUIC frontends are stopped only after Squid has drained.
            if (( squid_active )); then
                stop_frontend squid.service
            fi
            if (( quic_active )); then
                stop_frontend eblocker-quic-proxy
            fi
            if (( tls_active )); then
                stop_frontend eblocker-tls-forwarder
            fi
        else
            echo "Update: systemctl unavailable; skipping connection drain"
        fi
    fi

    write_drain_state "restarting" "restart" "${STAGED_UNITS[*]}"
    echo "Update: restarting staged services: ${STAGED_UNITS[*]}"
    for unit in icapserver certvalidator eblocker-tls-forwarder eblocker-quic-proxy eblocker-quic-proxy.path squid; do
        local was_stopped=0
        case "$unit" in
            squid)
                if (( squid_active )); then was_stopped=1; fi
                ;;
            eblocker-tls-forwarder)
                if (( tls_active )); then was_stopped=1; fi
                ;;
            eblocker-quic-proxy)
                if (( quic_active )); then was_stopped=1; fi
                ;;
        esac
        if ! unit_staged "$unit" && (( ! was_stopped )); then
            continue
        fi
        if ! command -v systemctl >/dev/null 2>&1; then
            echo "Update: systemctl unavailable; cannot restart $unit"
            continue
        fi
        if (( was_stopped )); then
            echo "Update: starting $unit"
            run_bounded "$SERVICE_TIMEOUT" systemctl start "$unit" || echo "Update: service start failed: $unit"
        else
            echo "Update: restarting $unit"
            run_bounded "$SERVICE_TIMEOUT" systemctl try-restart "$unit" || echo "Update: service restart failed: $unit"
        fi
    done

    rm -f "$(restart_needed_file)"
    clear_drain_state
    echo "Update: staged service restarts complete"
    return 0
}

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
    main "$@"
fi
