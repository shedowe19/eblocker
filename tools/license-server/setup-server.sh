#!/usr/bin/env bash
#
# Set up and run the eBlocker Developer Mode license service container.
#
#   1. build the container image from tools/license-server,
#   2. install persistent DOCKER-USER firewall rules (systemd unit
#      eblocker-license-firewall.service) and apply/verify them fail-closed,
#   3. create the persistent state directory /var/lib/eblocker-license (0700),
#   4. with --init: create config.json, keys/developer-signing.key and
#      developer-signing-public.pem when absent (never overwritten); without
#      --admin-password-stdin a random admin password is generated and printed
#      exactly once,
#   5. start/replace the hardened container eblocker-license-server with restart
#      policy unless-stopped, read-only root filesystem, all capabilities
#      dropped, no-new-privileges, state bind mount and healthcheck
#      GET /license/healthz.
#
# Re-running with --init keeps an existing config and signing key. Re-running
# without --init refuses to start if config or signing key is missing (keys are
# never regenerated silently). Secrets are never logged or printed except the
# one-time generated admin password when --admin-password-stdin is not used.

set -euo pipefail
umask 022

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
STATE_DIR="${EBLOCKER_LICENSE_STATE_DIR:-/var/lib/eblocker-license}"
CONTAINER_NAME="${EBLOCKER_LICENSE_CONTAINER_NAME:-eblocker-license-server}"
IMAGE="${EBLOCKER_LICENSE_IMAGE:-eblocker-license-server:local}"
BIND_ADDR="${EBLOCKER_LICENSE_BIND:-10.0.17.83}"
HOST_PORT="${EBLOCKER_LICENSE_PORT:-18091}"
TRUSTED_PROXIES="${EBLOCKER_LICENSE_TRUSTED_PROXIES:-10.0.17.138}"
SHIELDPM_IP="${EBLOCKER_LICENSE_SHIELDPM_IP:-10.0.17.138}"
CONTAINER_UID="${EBLOCKER_LICENSE_UID:-10001}"
CONTAINER_STATE_DIR="/var/lib/eblocker-license"
FIREWALL_SCRIPT="/usr/local/lib/eblocker-license/firewall.sh"
FIREWALL_UNIT_NAME="eblocker-license-firewall.service"
FIREWALL_UNIT_PATH="/etc/systemd/system/${FIREWALL_UNIT_NAME}"
ROTATION_SECONDS=60
DO_INIT=0
ADMIN_PASSWORD_STDIN=0

usage() {
    cat <<EOF
Usage: $(basename "$0") [--init] [--admin-password-stdin] [--rotation-seconds N]

Build the license server image, install and apply the persistent host firewall
rules, prepare the state directory and start or replace the hardened
eblocker-license-server container. Firewall rules are enforced fail-closed
before any container is started.

Options:
  --init                     create config, signing key and public key when
                             absent (existing files are never overwritten)
  --admin-password-stdin     with --init: read the admin password from the
                             first stdin line instead of generating one
  --rotation-seconds N       with --init: developer key rotation period in
                             seconds (default: 60)
  -h, --help                 show this help

Environment:
  EBLOCKER_LICENSE_STATE_DIR         state directory (default: /var/lib/eblocker-license)
  EBLOCKER_LICENSE_CONTAINER_NAME    container name (default: eblocker-license-server)
  EBLOCKER_LICENSE_IMAGE             image tag (default: eblocker-license-server:local)
  EBLOCKER_LICENSE_BIND              host bind IPv4 address (default: 10.0.17.83)
  EBLOCKER_LICENSE_PORT              host port (default: 18091)
  EBLOCKER_LICENSE_TRUSTED_PROXIES   --trusted-proxies value (default: 10.0.17.138)
  EBLOCKER_LICENSE_SHIELDPM_IP       allowed firewall source IPv4 (default: 10.0.17.138)
  EBLOCKER_LICENSE_UID               container UID/GID owning state (default: 10001)

The script does not print file contents, hashes or key material.
EOF
}

die() {
    echo "setup-server: $*" >&2
    exit 1
}

validate_ipv4() {
    local label="$1"
    local ip="$2"
    local octet value
    [[ "$ip" =~ ^([0-9]{1,3}\.){3}[0-9]{1,3}$ ]] || die "invalid IPv4 address for ${label}: ${ip}"
    local IFS=.
    for octet in $ip; do
        [[ "$octet" =~ ^[0-9]{1,3}$ ]] || die "invalid IPv4 address for ${label}: ${ip}"
        value=$((10#$octet))
        [[ "$value" -le 255 ]] || die "invalid IPv4 address for ${label}: ${ip}"
    done
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        --init)
            DO_INIT=1
            shift
            ;;
        --admin-password-stdin)
            ADMIN_PASSWORD_STDIN=1
            shift
            ;;
        --rotation-seconds)
            [[ $# -ge 2 ]] || die "--rotation-seconds requires a value"
            ROTATION_SECONDS="$2"
            shift 2
            ;;
        --rotation-seconds=*)
            ROTATION_SECONDS="${1#*=}"
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            die "unexpected argument: $1 (see --help)"
            ;;
    esac
done

[[ "$ROTATION_SECONDS" =~ ^[0-9]+$ ]] || die "invalid rotation seconds: $ROTATION_SECONDS"
[[ "$ROTATION_SECONDS" -gt 0 ]] || die "rotation seconds must be positive: $ROTATION_SECONDS"
if [[ "$ADMIN_PASSWORD_STDIN" == "1" && "$DO_INIT" != "1" ]]; then
    die "--admin-password-stdin is only valid together with --init"
fi

validate_ipv4 "bind address" "$BIND_ADDR"
validate_ipv4 "ShieldPM IP" "$SHIELDPM_IP"
[[ "$HOST_PORT" =~ ^[0-9]+$ ]] || die "invalid port: $HOST_PORT"
[[ "$HOST_PORT" -ge 1 && "$HOST_PORT" -le 65535 ]] || die "port out of range: $HOST_PORT"
[[ "$CONTAINER_UID" =~ ^[0-9]+$ ]] || die "invalid container UID: $CONTAINER_UID"

[[ "$(id -u)" -eq 0 ]] || die "must be run as root (for example via sudo)"
for tool in docker curl install stat iptables systemctl; do
    command -v "$tool" >/dev/null 2>&1 || die "required tool not found: $tool"
done
[[ -d /run/systemd/system ]] || die "systemd is required for persistent firewall rules (eblocker-license-firewall.service)"
docker info >/dev/null 2>&1 || die "Docker daemon is not reachable"
iptables -S DOCKER-USER >/dev/null 2>&1 \
    || die "iptables chain DOCKER-USER is not available (is Docker running with iptables networking?)"

CONFIG_FILE="$STATE_DIR/config.json"
KEY_FILE="$STATE_DIR/keys/developer-signing.key"
PUBLIC_KEY_FILE="$STATE_DIR/developer-signing-public.pem"

install_firewall_script() {
    local tmp
    install -d -m 0755 "$(dirname "$FIREWALL_SCRIPT")"
    tmp="$(mktemp "${FIREWALL_SCRIPT}.XXXXXX")"
    cat > "$tmp" <<EOF
#!/usr/bin/env bash
# Managed by tools/license-server/setup-server.sh: allow TCP ${HOST_PORT} on
# DOCKER-USER only from ${SHIELDPM_IP}; drop all other sources. Idempotent.
set -euo pipefail

PORT="${HOST_PORT}"
SHIELDPM_IP="${SHIELDPM_IP}"

if ! command -v iptables >/dev/null 2>&1; then
    echo "eblocker-license-firewall: iptables not found" >&2
    exit 1
fi
if ! iptables -S DOCKER-USER >/dev/null 2>&1; then
    echo "eblocker-license-firewall: DOCKER-USER chain not available" >&2
    exit 1
fi

ALLOW_RULE=(-p tcp -m conntrack --ctorigdstport "\$PORT" --ctdir ORIGINAL -s "\${SHIELDPM_IP}/32" -j RETURN)
DENY_RULE=(-p tcp -m conntrack --ctorigdstport "\$PORT" --ctdir ORIGINAL -j DROP)

delete_port_rules() {
    local line num target
    while :; do
        num=0
        target=""
        while IFS= read -r line; do
            [[ "\$line" == "-A DOCKER-USER "* ]] || continue
            num=\$((num + 1))
            if [[ "\$line" == *"--ctorigdstport \${PORT} "* ]]; then
                target="\$num"
                break
            fi
        done < <(iptables -S DOCKER-USER)
        [[ -n "\$target" ]] || break
        iptables -D DOCKER-USER "\$target"
    done
}

verify_rules() {
    local line idx=0
    while IFS= read -r line; do
        [[ "\$line" == "-A DOCKER-USER "* ]] || continue
        [[ "\$line" == *"--ctorigdstport \${PORT} "* ]] || continue
        idx=\$((idx + 1))
        if [[ "\$idx" -eq 1 ]]; then
            [[ "\$line" == *"-s \${SHIELDPM_IP}/32 "* && "\$line" == *"-j RETURN"* && "\$line" != *"-j DROP"* ]] || return 1
        elif [[ "\$idx" -eq 2 ]]; then
            [[ "\$line" == *"-j DROP"* && "\$line" != *"-s "* ]] || return 1
        else
            return 1
        fi
    done < <(iptables -S DOCKER-USER)
    [[ "\$idx" -eq 2 ]]
}

if verify_rules; then
    echo "DOCKER-USER firewall rules already present for TCP \${PORT} (allow only \${SHIELDPM_IP})"
else
    delete_port_rules
    iptables -I DOCKER-USER 1 "\${ALLOW_RULE[@]}"
    iptables -I DOCKER-USER 2 "\${DENY_RULE[@]}"
    if ! verify_rules; then
        echo "eblocker-license-firewall: failed to verify DOCKER-USER rules for TCP \${PORT}" >&2
        iptables -S DOCKER-USER >&2 || true
        exit 1
    fi
    echo "Applied DOCKER-USER firewall rule for TCP \${PORT} (allow only \${SHIELDPM_IP})"
fi
EOF
    chown root:root "$tmp"
    chmod 0755 "$tmp"
    mv -f "$tmp" "$FIREWALL_SCRIPT"
}

install_firewall_unit() {
    local tmp
    tmp="$(mktemp "${FIREWALL_UNIT_PATH}.XXXXXX")"
    cat > "$tmp" <<EOF
[Unit]
Description=eBlocker license service DOCKER-USER firewall rules
After=docker.service
Wants=docker.service

[Service]
Type=oneshot
RemainAfterExit=yes
ExecStartPre=/bin/sh -c 'i=0; while [ "\$i" -lt 20 ]; do if iptables -S DOCKER-USER >/dev/null 2>&1; then exit 0; fi; i=\$((i+1)); sleep 1; done; echo "DOCKER-USER chain not available after 20s" >&2; exit 1'
ExecStart=${FIREWALL_SCRIPT}

[Install]
WantedBy=multi-user.target
EOF
    chown root:root "$tmp"
    chmod 0644 "$tmp"
    mv -f "$tmp" "$FIREWALL_UNIT_PATH"
}

verify_firewall_rules() {
    local rules line idx=0
    rules="$(iptables -S DOCKER-USER 2>/dev/null)" || return 1
    while IFS= read -r line; do
        [[ "$line" == "-A DOCKER-USER "* ]] || continue
        [[ "$line" == *"--ctorigdstport ${HOST_PORT} "* ]] || continue
        idx=$((idx + 1))
        if [[ "$idx" -eq 1 ]]; then
            [[ "$line" == *"-s ${SHIELDPM_IP}/32 "* && "$line" == *"-j RETURN"* && "$line" != *"-j DROP"* ]] || return 1
        elif [[ "$idx" -eq 2 ]]; then
            [[ "$line" == *"-j DROP"* && "$line" != *"-s "* ]] || return 1
        else
            return 1
        fi
    done <<< "$rules"
    [[ "$idx" -eq 2 ]]
}

setup_and_apply_firewall() {
    install_firewall_script
    install_firewall_unit
    systemctl daemon-reload
    systemctl enable --now "$FIREWALL_UNIT_NAME" >/dev/null
    if ! systemctl restart "$FIREWALL_UNIT_NAME"; then
        die "could not apply DOCKER-USER firewall rules via ${FIREWALL_UNIT_NAME}"
    fi
    if ! systemctl is-active --quiet "$FIREWALL_UNIT_NAME"; then
        die "${FIREWALL_UNIT_NAME} is not active after applying firewall rules"
    fi
    if ! verify_firewall_rules; then
        echo "Current DOCKER-USER chain:" >&2
        iptables -S DOCKER-USER >&2 || true
        die "DOCKER-USER firewall rules for TCP ${HOST_PORT} failed verification (allow ${SHIELDPM_IP} then drop)"
    fi
    echo "Firewall: ${FIREWALL_UNIT_NAME} enabled and active (DOCKER-USER allow ${SHIELDPM_IP}, drop others on TCP ${HOST_PORT})"
}

echo "Building license server image $IMAGE"
docker build -t "$IMAGE" "$SCRIPT_DIR"

# Enforce and persist the firewall before any container is started.
setup_and_apply_firewall

install -d -m 0700 "$STATE_DIR"
chmod 0700 "$STATE_DIR"
chown -R "${CONTAINER_UID}:${CONTAINER_UID}" "$STATE_DIR"

if [[ "$DO_INIT" == "1" ]]; then
    if [[ -f "$CONFIG_FILE" || -f "$KEY_FILE" || -f "$PUBLIC_KEY_FILE" ]]; then
        if [[ -f "$CONFIG_FILE" && -f "$KEY_FILE" ]]; then
            echo "Existing license state kept in $STATE_DIR (config and signing key are never overwritten)"
        else
            die "incomplete license state in $STATE_DIR; refusing to overwrite existing files (restore the missing files or move the state directory aside)"
        fi
    else
        init_args=(init --state-dir "$CONTAINER_STATE_DIR" --rotation-seconds "$ROTATION_SECONDS")
        if [[ "$ADMIN_PASSWORD_STDIN" == "1" ]]; then
            docker run --rm -i \
                --user "${CONTAINER_UID}:${CONTAINER_UID}" \
                --mount "type=bind,source=${STATE_DIR},target=${CONTAINER_STATE_DIR}" \
                "$IMAGE" "${init_args[@]}" --admin-password-stdin
        else
            docker run --rm \
                --user "${CONTAINER_UID}:${CONTAINER_UID}" \
                --mount "type=bind,source=${STATE_DIR},target=${CONTAINER_STATE_DIR}" \
                "$IMAGE" "${init_args[@]}"
        fi
        [[ -f "$CONFIG_FILE" && -f "$KEY_FILE" ]] || die "init did not create config and signing key in $STATE_DIR"
        echo "Initialized license state in $STATE_DIR"
    fi
else
    if [[ ! -f "$CONFIG_FILE" || ! -f "$KEY_FILE" ]]; then
        die "license state is not initialized in $STATE_DIR (missing config.json or keys/developer-signing.key); run: sudo bash $0 --init [--admin-password-stdin]"
    fi
fi

chmod 0700 "$STATE_DIR"
if [[ -d "$STATE_DIR/keys" ]]; then
    chmod 0700 "$STATE_DIR/keys"
fi
chmod 0600 "$CONFIG_FILE" "$KEY_FILE"
if [[ -f "$PUBLIC_KEY_FILE" ]]; then
    chmod 0600 "$PUBLIC_KEY_FILE"
else
    echo "Warning: public key file $PUBLIC_KEY_FILE is missing (existing signing key kept)" >&2
fi
chown -R "${CONTAINER_UID}:${CONTAINER_UID}" "$STATE_DIR"

if docker container inspect "$CONTAINER_NAME" >/dev/null 2>&1; then
    echo "Replacing existing container $CONTAINER_NAME"
    docker rm -f "$CONTAINER_NAME" >/dev/null
fi

container_id="$(docker run -d \
    --name "$CONTAINER_NAME" \
    --restart unless-stopped \
    --label eblocker.license-server=true \
    --read-only \
    --cap-drop=ALL \
    --security-opt no-new-privileges:true \
    --tmpfs /tmp:rw,noexec,nosuid,nodev,size=16m \
    --publish "${BIND_ADDR}:${HOST_PORT}:8080" \
    --mount "type=bind,source=${STATE_DIR},target=${CONTAINER_STATE_DIR}" \
    --health-cmd "wget -qO- http://127.0.0.1:8080/license/healthz" \
    --health-interval 10s \
    --health-timeout 3s \
    --health-retries 3 \
    "$IMAGE" \
    --listen :8080 \
    --base-path /license \
    --state-dir "$CONTAINER_STATE_DIR" \
    --trusted-proxies "$TRUSTED_PROXIES")"

echo "Started container $CONTAINER_NAME (${container_id:0:12})"

case "$BIND_ADDR" in
    0.0.0.0|::)
        CHECK_HOST="127.0.0.1"
        ;;
    *)
        CHECK_HOST="$BIND_ADDR"
        ;;
esac

ready=0
check_url="http://${CHECK_HOST}:${HOST_PORT}/license/healthz"
for _ in {1..30}; do
    if curl -fsS --max-time 2 "$check_url" >/dev/null 2>&1; then
        ready=1
        break
    fi
    sleep 1
done
if [[ "$ready" != "1" ]]; then
    docker logs "$CONTAINER_NAME" >&2 || true
    die "HTTP readiness check failed: $check_url"
fi

# Re-verify the fail-closed rule after the container is started as well.
if ! verify_firewall_rules; then
    die "DOCKER-USER firewall rules were lost after container start"
fi

echo "HTTP check OK: $check_url"
echo "Firewall unit: ${FIREWALL_UNIT_NAME} (persistent across reboots; re-run: systemctl restart ${FIREWALL_UNIT_NAME})"
echo "Firewall script: $FIREWALL_SCRIPT"
echo "Public key: $PUBLIC_KEY_FILE"
echo "Admin page (external, via ShieldPM): https://apt-eblocker.clawsucht.eu/license/admin (/license/ redirects here)"
echo "Admin page (LAN IP, internal test fallback only): https://10.0.17.138/license/admin"
echo "State directory: $STATE_DIR (mode 0700; back up config.json and keys/ and never commit them)"
echo "Container: $(docker ps --filter "name=^/${CONTAINER_NAME}$" --format '{{.Names}} {{.Status}} {{.Ports}}')"
