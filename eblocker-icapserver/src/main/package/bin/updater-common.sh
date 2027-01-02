# shellcheck shell=bash
# shellcheck disable=SC2034  # configuration globals are consumed by sourcing scripts
# Shared helpers for eBlocker's root updater scripts.
# Sourced by install-eblocker-updates.sh, updater-restart-services.sh and
# eblocker-reboot.sh. No addresses, destinations or packet contents are
# collected or logged here.

# Count aggregate receive traffic of physical network interfaces, including
# downloads forwarded to LAN clients. Loopback and common virtual interfaces
# (bridges, containers, tunnels, VPNs) are excluded to avoid double counting.
network_rx_bytes() {
    local netdev="${EBLOCKER_UPDATE_NETDEV_FILE:-/proc/net/dev}"
    awk '
        function is_virtual(name) {
            return name ~ /^(lo|veth|docker|br-|tun|tap|wg|tailscale|virbr|cni|flannel|kube|podman|dummy|zt)/
        }
        NR > 2 {
            iface = $1
            sub(/:$/, "", iface)
            if (is_virtual(iface)) next
            if ($2 ~ /^[0-9]+$/) {
                sum += $2
                found = 1
            }
        }
        END {
            if (!found) exit 1
            printf "%.0f\n", sum
        }
    ' "$netdev"
}

# Parse a plain decimal integer in 1..86400. Leading zeros are stripped
# before arithmetic so absurdly long values cannot wrap. Returns 1 on invalid.
bounded_uint() {
    local value=$1
    if [[ ! "$value" =~ ^[0-9]+$ ]]; then
        return 1
    fi
    value=${value#"${value%%[!0]*}"}
    if [[ -z "$value" || ${#value} -gt 5 ]]; then
        return 1
    fi
    value=$((10#$value))
    if (( value < 1 || value > 86400 )); then
        return 1
    fi
    echo "$value"
}

# Read a positive integer environment setting (1..86400), falling back to the
# default on invalid, zero or oversized input.
env_uint() {
    local name=$1
    local default=$2
    local value=${!name:-$default}
    local parsed
    if parsed=$(bounded_uint "$value"); then
        echo "$parsed"
    else
        echo "$default"
    fi
}

env_uint_max() {
    local name=$1
    local default=$2
    local max=$3
    local parsed
    if parsed=$(bounded_uint "${!name:-$default}") && (( parsed <= max )); then
        echo "$parsed"
    else
        echo "$default"
    fi
}

# Monotonic seconds source; tests override this for deterministic timing.
now_seconds() {
    echo "$SECONDS"
}

updater_log_dir() {
    echo "${EBLOCKER_UPDATER_LOG_DIR:-/var/log/eblocker-updater}"
}

# Truncate one log file without following symlinks and without a stat-then-open
# race: open once with O_NOFOLLOW|O_NONBLOCK, verify the opened descriptor is a
# regular single-link file owned by the expected user, then ftruncate that
# descriptor. Symlinks, FIFOs, devices, directories, hardlinks and foreign-owned
# files are refused without writing.
truncate_updater_log_file() {
    local file=$1
    local expected_owner=${2:-$(id -u)}
    if [[ ! "$expected_owner" =~ ^[0-9]+$ ]]; then
        return 1
    fi
    if ! command -v perl >/dev/null 2>&1; then
        return 1
    fi
    perl -MFcntl=:DEFAULT,:mode -e '
        use strict;
        use warnings;
        my ($path, $expected) = @ARGV;
        exit 1 unless defined $path && defined $expected && $expected =~ /^[0-9]+$/;
        sysopen(my $fh, $path, O_WRONLY|O_NOFOLLOW|O_NONBLOCK|O_NOCTTY) or exit 1;
        my @st = stat($fh) or exit 1;
        exit 1 unless (($st[2] & S_IFMT) == S_IFREG);
        exit 1 unless $st[4] == $expected;
        exit 1 unless $st[3] == 1;
        truncate($fh, 0) or exit 1;
        exit 0;
    ' "$file" "$expected_owner" 2>/dev/null
}

# eblocker-updater.service opens its logs in append mode in the root-only
# /var/log/eblocker-updater directory so systemd does not truncate them when
# ExecStopPost runs and icapd cannot replace the log paths. Truncate both logs
# once at the start of each run to keep each log bounded to the current run and
# keep updates-failed reporting only the latest attempt's errors.
truncate_updater_logs() {
    local dir file expected_owner
    dir=$(updater_log_dir)
    expected_owner=$(id -u)
    for file in "$dir/install-eblocker-updates.log" "$dir/install-eblocker-updates.errors.log"; do
        truncate_updater_log_file "$file" "$expected_owner" || true
    done
}

# State/flag paths are environment-overridable for deterministic tests.
running_marker_file() {
    echo "${EBLOCKER_UPDATE_RUNNING_MARKER:-/run/eblocker-updater-running}"
}

restart_needed_file() {
    echo "${EBLOCKER_UPDATER_RESTART_NEEDED:-/run/eblocker-updater-restart-needed}"
}

reboot_pending_file() {
    echo "${EBLOCKER_UPDATER_REBOOT_PENDING_FILE:-/run/eblocker-updater-reboot-pending}"
}

reboot_flag_file() {
    echo "${EBLOCKER_REBOOT_FLAG:-/run/reboot-required}"
}

reboot_pkgs_file() {
    echo "${EBLOCKER_REBOOT_PKGS:-/run/reboot-required.pkgs}"
}

drain_state_file() {
    echo "${EBLOCKER_UPDATER_DRAIN_STATE_FILE:-/run/eblocker-updater-drain-state}"
}

automatic_marker_file() {
    echo "${EBLOCKER_UPDATE_AUTOMATIC_MARKER:-/run/eblocker-updater-automatic}"
}

update_now_marker_file() {
    echo "${EBLOCKER_UPDATE_NOW_MARKER:-/run/eblocker-updater-now}"
}

reboot_now_marker_file() {
    echo "${EBLOCKER_UPDATER_REBOOT_NOW_MARKER:-/run/eblocker-updater-reboot-now}"
}

# Check that a root/current-user marker references a live process whose
# command line contains the expected script name. Stale markers (dead PID,
# symlink, wrong owner, malformed content) are not treated as active.
updater_marker_live() {
    local marker=$1 pattern=$2 pid cmdline mode
    if [[ ! -f "$marker" || -L "$marker" || ! -r "$marker" ]]; then
        return 1
    fi
    if [[ "$(stat -c %u "$marker" 2>/dev/null || echo bad)" != "$(id -u)" ]]; then
        return 1
    fi
    mode=$(stat -c %a "$marker" 2>/dev/null || echo bad)
    case "$mode" in
        600|640|644) ;;
        *) return 1 ;;
    esac
    pid=$(sed -n '1p' "$marker" 2>/dev/null | tr -cd '0-9')
    if [[ -z "$pid" || ${#pid} -gt 7 ]]; then
        return 1
    fi
    kill -0 "$pid" 2>/dev/null || return 1
    cmdline=$(tr '\0' ' ' < "/proc/$pid/cmdline" 2>/dev/null || true)
    case "$cmdline" in
        *"$pattern"*) return 0 ;;
    esac
    return 1
}

updater_active_live() {
    updater_marker_live "$(running_marker_file)" "updates.sh" && return 0
    return 1
}

# Quiet-network and drain configuration. Defaults come from environment
# variables loaded by the updater units from the dpkg conffile
# /etc/default/eblocker-updater; a backend-written settings file may override
# the quiet values at run time (see apply_managed_quiet_settings below).
init_quiet_update_settings() {
    SETTINGS_FILE="${EBLOCKER_UPDATE_SETTINGS_FILE:-/opt/eblocker-icap/updater/settings.conf}"
    QUIET_UPDATE_ENABLED="${EBLOCKER_QUIET_UPDATE:-1}"
    QUIET_UPDATE_MAX_WAIT=$(env_uint EBLOCKER_QUIET_UPDATE_MAX_WAIT 900)
    QUIET_UPDATE_WINDOW=$(env_uint EBLOCKER_QUIET_UPDATE_WINDOW 30)
    QUIET_UPDATE_INTERVAL=$(env_uint EBLOCKER_QUIET_UPDATE_INTERVAL 5)
    QUIET_UPDATE_THRESHOLD_KIB=$(env_uint EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB 8)
    DRAIN_SECONDS=$(env_uint_max EBLOCKER_UPDATE_DRAIN_SECONDS 15 300)
    QUIET_UPDATE_THRESHOLD_BYTES=$((QUIET_UPDATE_THRESHOLD_KIB * 1024))
    apply_managed_quiet_settings
}

# Apply settings persisted by the admin console without sourcing or eval'ing
# the file: only whitelisted keys with bounded integers are accepted, and the
# file must be a small regular file (not a symlink). Malformed or unreadable
# files are ignored so /etc/default values or built-in defaults stay active.
apply_managed_quiet_settings() {
    local file=$SETTINGS_FILE
    local line key value parsed size
    if [[ ! -f "$file" || -L "$file" || ! -r "$file" ]]; then
        return 0
    fi
    size=$(wc -c < "$file" 2>/dev/null || echo 0)
    if [[ ! "$size" =~ ^[0-9]+$ ]] || (( size > 4096 )); then
        return 0
    fi
    while IFS= read -r line || [[ -n "$line" ]]; do
        line=${line%$'\r'}
        [[ "$line" =~ ^[[:space:]]*(#|$) ]] && continue
        [[ "$line" == *=* ]] || continue
        key=${line%%=*}
        value=${line#*=}
        key=${key//[[:space:]]/}
        value=${value//[[:space:]]/}
        case "$key" in
            EBLOCKER_QUIET_UPDATE)
                if [[ "$value" == 0 || "$value" == 1 ]]; then
                    QUIET_UPDATE_ENABLED=$value
                fi
                ;;
            EBLOCKER_QUIET_UPDATE_MAX_WAIT)
                if parsed=$(bounded_uint "$value"); then
                    QUIET_UPDATE_MAX_WAIT=$parsed
                fi
                ;;
            EBLOCKER_QUIET_UPDATE_WINDOW)
                if parsed=$(bounded_uint "$value"); then
                    QUIET_UPDATE_WINDOW=$parsed
                fi
                ;;
            EBLOCKER_QUIET_UPDATE_INTERVAL)
                if parsed=$(bounded_uint "$value"); then
                    QUIET_UPDATE_INTERVAL=$parsed
                fi
                ;;
            EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB)
                if parsed=$(bounded_uint "$value"); then
                    QUIET_UPDATE_THRESHOLD_KIB=$parsed
                fi
                ;;
        esac
    done < "$file"
    QUIET_UPDATE_THRESHOLD_BYTES=$((QUIET_UPDATE_THRESHOLD_KIB * 1024))
}

# Arguments: maximum delay, required quiet period, sample period (seconds),
# bytes/s, optional action label (default: automatic installation) and
# optional preemption-marker path (default: installer /run/eblocker-updater-now).
wait_for_quiet_network() {
    local limit=$1 quiet=$2 interval=$3 threshold=$4
    local action=${5:-automatic installation}
    local start last idle_since before after now delay elapsed busy=0
    local now_marker=${6:-${EBLOCKER_UPDATE_NOW_MARKER:-/run/eblocker-updater-now}}
    MANUAL_PREEMPTED=0
    start=$(now_seconds)
    last=$start
    idle_since=$start
    before=$(network_rx_bytes) || { echo "Update: traffic counters unavailable, proceeding"; return 0; }
    while :; do
        if [[ -e "$now_marker" ]]; then
            rm -f "$now_marker"
            MANUAL_PREEMPTED=1
            now=$(now_seconds)
            echo "Update: waiting for quiet network: manual update requested, proceeding after $((now - start)) seconds"
            return 0
        fi
        now=$(now_seconds)
        if (( now - start >= limit )); then break; fi
        delay=$((limit - (now - start)))
        if (( delay > interval )); then delay=$interval; fi
        if (( delay <= 0 )); then break; fi
        sleep "$delay" || return 1
        now=$(now_seconds)
        if [[ -e "$now_marker" ]]; then
            rm -f "$now_marker"
            MANUAL_PREEMPTED=1
            echo "Update: waiting for quiet network: manual update requested, proceeding after $((now - start)) seconds"
            return 0
        fi
        after=$(network_rx_bytes) || { echo "Update: traffic counters unavailable, proceeding"; return 0; }
        elapsed=$((now - last))
        if (( elapsed < 1 )); then elapsed=1; fi
        if (( after < before || after - before >= threshold * elapsed )); then
            idle_since=$now
            if (( ! busy )); then
                echo "Update: waiting for quiet network: active traffic, deferring $action for up to $limit seconds"
                busy=1
            fi
        elif (( now - idle_since >= quiet )); then
            echo "Update: waiting for quiet network: network quiet, proceeding after $((now - start)) seconds"
            return 0
        fi
        before=$after
        last=$now
    done
    if [[ "$action" == automatic\ installation ]]; then
        echo "Update: waiting for quiet network: deferral limit reached, proceeding after $((now - start)) seconds"
    else
        echo "Update: waiting for quiet network: deferral limit reached, proceeding with $action after $((now - start)) seconds"
    fi
    return 0
}

# Run a command with a bounded wall-clock timeout. Falls back to a background
# watchdog if coreutils timeout is unavailable.
run_bounded() {
    local limit=$1
    shift
    if command -v timeout >/dev/null 2>&1; then
        timeout "$limit" "$@"
        return $?
    fi
    local pid elapsed=0 status=0
    "$@" &
    pid=$!
    while kill -0 "$pid" 2>/dev/null && (( elapsed < limit )); do
        sleep 1
        elapsed=$((elapsed + 1))
    done
    if kill -0 "$pid" 2>/dev/null; then
        kill -TERM "$pid" 2>/dev/null || true
        sleep 1
        if kill -0 "$pid" 2>/dev/null; then
            kill -KILL "$pid" 2>/dev/null || true
        fi
    fi
    wait "$pid" 2>/dev/null || status=$?
    return "$status"
}

# Write a small root-owned state file atomically. Content is only supplied by
# callers from validated tokens, never from network data.
write_state_file() {
    local file=$1
    shift
    local dir tmp
    dir=$(dirname "$file")
    mkdir -p "$dir" 2>/dev/null || return 1
    tmp="$file.tmp.$$"
    (
        umask 077
        printf '%s\n' "$@" > "$tmp"
    ) || { rm -f "$tmp"; return 1; }
    chmod 0644 "$tmp" 2>/dev/null || true
    if [[ $(id -u) -eq 0 ]]; then
        chown root:root "$tmp" 2>/dev/null || true
    fi
    mv -f "$tmp" "$file" || { rm -f "$tmp"; return 1; }
    return 0
}

# Read a single key from a small KEY=value state file without sourcing it.
read_state_value() {
    local file=$1
    local key=$2
    local size line k v
    if [[ ! -f "$file" || -L "$file" || ! -r "$file" ]]; then
        return 1
    fi
    size=$(wc -c < "$file" 2>/dev/null || echo 0)
    if [[ ! "$size" =~ ^[0-9]+$ ]] || (( size > 4096 )); then
        return 1
    fi
    while IFS= read -r line || [[ -n "$line" ]]; do
        line=${line%$'\r'}
        [[ "$line" == *=* ]] || continue
        k=${line%%=*}
        v=${line#*=}
        if [[ "$k" == "$key" ]]; then
            printf '%s\n' "$v"
            return 0
        fi
    done < "$file"
    return 1
}

write_drain_state() {
    local state=$1
    local phase=$2
    local detail=${3:-}
    local file
    file=$(drain_state_file)
    if [[ -n "$detail" ]]; then
        write_state_file "$file" "state=$state" "phase=$phase" "detail=$detail" "updatedAt=$(now_seconds)" || true
    else
        write_state_file "$file" "state=$state" "phase=$phase" "updatedAt=$(now_seconds)" || true
    fi
}

clear_drain_state() {
    local file
    file=$(drain_state_file)
    write_state_file "$file" "state=idle" "phase=none" "updatedAt=$(now_seconds)" || true
}

is_known_restart_unit() {
    case "$1" in
        icapserver|certvalidator|eblocker-tls-forwarder|eblocker-quic-proxy|eblocker-quic-proxy.path|squid)
            return 0
            ;;
        *)
            return 1
            ;;
    esac
}

is_core_restart_unit() {
    case "$1" in
        icapserver|certvalidator|eblocker-tls-forwarder|eblocker-quic-proxy|squid)
            return 0
            ;;
        *)
            return 1
            ;;
    esac
}

has_core_staged_restart() {
    local file=$1
    local unit
    if [[ ! -f "$file" || -L "$file" || ! -r "$file" ]]; then
        return 1
    fi
    while IFS= read -r unit || [[ -n "$unit" ]]; do
        unit=${unit%$'\r'}
        if is_core_restart_unit "$unit"; then
            return 0
        fi
    done < "$file"
    return 1
}

sanitize_reason_tokens() {
    local input=${1:-}
    input=${input//$'\n'/ }
    input=${input//,/ }
    local -a raw=()
    local token out="" count=0
    local -A seen=()
    read -r -a raw <<< "$input"
    for token in "${raw[@]}"; do
        token=${token%%:*}
        if [[ ! "$token" =~ ^[A-Za-z0-9][A-Za-z0-9.+_-]{0,63}$ ]]; then
            continue
        fi
        if [[ -n "${seen[$token]:-}" ]]; then
            continue
        fi
        seen["$token"]=1
        if [[ -n "$out" ]]; then
            out="${out},${token}"
        else
            out=$token
        fi
        count=$((count + 1))
        if (( count >= 20 || ${#out} >= 400 )); then
            break
        fi
    done
    printf '%s\n' "$out"
}

# Compute explicit reboot needs from Debian's package contract
# (/run/reboot-required[.pkgs]) and critical base-OS/kernel/libc/systemd/init
# package names in the apt plan. Pure eBlocker package/UI/list updates are not
# classified as reboot-required. Outputs sanitized tokens, one per line.
classify_reboot_reasons() {
    local plan=${1:-}
    local flag_file pkgs_file pkg line
    flag_file=$(reboot_flag_file)
    pkgs_file=$(reboot_pkgs_file)
    if [[ -e "$flag_file" || -s "$pkgs_file" ]]; then
        echo "package-requested"
    fi
    if [[ -f "$pkgs_file" && ! -L "$pkgs_file" && -r "$pkgs_file" ]]; then
        while IFS= read -r pkg || [[ -n "$pkg" ]]; do
            pkg=${pkg%%[[:space:]]*}
            pkg=${pkg%%:*}
            if [[ "$pkg" =~ ^[A-Za-z0-9][A-Za-z0-9.+_-]{0,63}$ ]]; then
                echo "$pkg"
            fi
        done < "$pkgs_file"
    fi
    while IFS= read -r line; do
        [[ "$line" =~ ^Inst[[:space:]]+([^[:space:]]+) ]] || continue
        pkg=${BASH_REMATCH[1]}
        pkg=${pkg%%:*}
        case "$pkg" in
            linux-image|linux-image-*|linux-base|libc6|libc-bin|systemd|systemd-*|libsystemd0|udev|initramfs-tools|initramfs-tools-core|grub-*|shim-*|kmod|dmsetup|busybox)
                echo "$pkg"
                ;;
        esac
    done <<< "$plan"
}

# Create or update the coalesced reboot-pending record. Preserves existing
# reasons/requestedAt and a still-pending wait state/schedule. Prints the
# merged comma-separated reason list.
mark_reboot_pending() {
    local new_reasons=${1:-}
    local automatic=${2:-1}
    local file reason requested scheduled state old_reason old_requested old_scheduled old_state old_automatic
    file=$(reboot_pending_file)
    old_reason=$(read_state_value "$file" reason 2>/dev/null || true)
    old_requested=$(read_state_value "$file" requestedAt 2>/dev/null || true)
    old_scheduled=$(read_state_value "$file" scheduledAt 2>/dev/null || true)
    old_state=$(read_state_value "$file" state 2>/dev/null || true)
    old_automatic=$(read_state_value "$file" automatic 2>/dev/null || true)
    reason=$(sanitize_reason_tokens "${old_reason},${new_reasons}")
    if [[ -z "$reason" ]]; then
        reason="package-requested"
    fi
    requested=${old_requested:-}
    if [[ ! "$requested" =~ ^[0-9]+$ ]]; then
        requested=$(date +%s 2>/dev/null || echo 0)
    fi
    if [[ -n "$old_automatic" && "$old_automatic" == 0 ]] || [[ "$automatic" == 0 ]]; then
        automatic=0
    else
        automatic=1
    fi
    case "$old_state" in
        waiting|draining|rebooting)
            state=$old_state
            ;;
        *)
            state=pending
            ;;
    esac
    if [[ "$old_scheduled" =~ ^[0-9]+$ ]]; then
        scheduled=$old_scheduled
    else
        scheduled=""
    fi
    if write_state_file "$file" \
        "pending=1" \
        "reason=$reason" \
        "requestedAt=$requested" \
        "automatic=$automatic" \
        "state=$state" \
        "scheduledAt=$scheduled"; then
        printf '%s\n' "$reason"
        return 0
    fi
    return 1
}

update_reboot_pending_state() {
    local state=$1
    local scheduled=${2:-}
    local file reason requested automatic
    file=$(reboot_pending_file)
    reason=$(read_state_value "$file" reason 2>/dev/null || true)
    requested=$(read_state_value "$file" requestedAt 2>/dev/null || true)
    automatic=$(read_state_value "$file" automatic 2>/dev/null || true)
    [[ -n "$reason" ]] || reason="package-requested"
    [[ "$requested" =~ ^[0-9]+$ ]] || requested=$(date +%s 2>/dev/null || echo 0)
    [[ "$automatic" == 0 ]] || automatic=1
    if [[ "$state" == waiting && -z "$scheduled" ]]; then
        local old_scheduled
        old_scheduled=$(read_state_value "$file" scheduledAt 2>/dev/null || true)
        if [[ "$old_scheduled" =~ ^[0-9]+$ ]]; then
            scheduled=$old_scheduled
        fi
    fi
    write_state_file "$file" \
        "pending=1" \
        "reason=$reason" \
        "requestedAt=$requested" \
        "automatic=$automatic" \
        "state=$state" \
        "scheduledAt=$scheduled"
}

clear_reboot_pending() {
    local file flag pkgs restart
    file=$(reboot_pending_file)
    flag=$(reboot_flag_file)
    pkgs=$(reboot_pkgs_file)
    restart=$(restart_needed_file)
    rm -f "$file" "$flag" "$pkgs" "$restart"
}
