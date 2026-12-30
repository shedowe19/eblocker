#!/usr/bin/env bash
#
# Set up and run the eBlocker Developer Mode license service container.
#
#   1. build the container image from tools/license-server,
#   2. create the persistent state directory /var/lib/eblocker-license (0700),
#   3. with --init: create config.json, keys/developer-signing.key and
#      developer-signing-public.pem when absent (never overwritten); without
#      --admin-password-stdin a random admin password is generated and printed
#      exactly once,
#   4. start/replace the container eblocker-license-server with restart policy
#      unless-stopped, state bind mount and healthcheck GET /license/healthz,
#   5. apply an idempotent DOCKER-USER firewall rule that allows TCP 18091 only
#      from ShieldPM and drops it from all other sources.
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
ROTATION_SECONDS=60
DO_INIT=0
ADMIN_PASSWORD_STDIN=0

usage() {
    cat <<EOF
Usage: $(basename "$0") [--init] [--admin-password-stdin] [--rotation-seconds N]

Build the license server image, prepare the state directory, start or replace
the eblocker-license-server container and apply the host firewall rule.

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
  EBLOCKER_LICENSE_BIND              host bind address (default: 10.0.17.83)
  EBLOCKER_LICENSE_PORT              host port (default: 18091)
  EBLOCKER_LICENSE_TRUSTED_PROXIES   --trusted-proxies value (default: 10.0.17.138)
  EBLOCKER_LICENSE_SHIELDPM_IP       allowed firewall source IP (default: 10.0.17.138)
  EBLOCKER_LICENSE_UID               container UID/GID owning state (default: 10001)

The script does not print file contents, hashes or key material.
EOF
}

die() {
    echo "setup-server: $*" >&2
    exit 1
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

[[ "$(id -u)" -eq 0 ]] || die "must be run as root (for example via sudo)"
for tool in docker curl install stat; do
    command -v "$tool" >/dev/null 2>&1 || die "required tool not found: $tool"
done
docker info >/dev/null 2>&1 || die "Docker daemon is not reachable"
[[ -n "$BIND_ADDR" && "$BIND_ADDR" != *[[:space:]]* ]] || die "invalid bind address: $BIND_ADDR"
[[ "$HOST_PORT" =~ ^[0-9]+$ ]] || die "invalid port: $HOST_PORT"
[[ -n "$SHIELDPM_IP" && "$SHIELDPM_IP" != *[[:space:]]* ]] || die "invalid ShieldPM IP: $SHIELDPM_IP"
[[ "$CONTAINER_UID" =~ ^[0-9]+$ ]] || die "invalid container UID: $CONTAINER_UID"

CONFIG_FILE="$STATE_DIR/config.json"
KEY_FILE="$STATE_DIR/keys/developer-signing.key"
PUBLIC_KEY_FILE="$STATE_DIR/developer-signing-public.pem"

echo "Building license server image $IMAGE"
docker build -t "$IMAGE" "$SCRIPT_DIR"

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

ALLOW_RULE=(-p tcp -m conntrack --ctorigdstport "$HOST_PORT" --ctdir ORIGINAL -s "${SHIELDPM_IP}/32" -j RETURN)
DENY_RULE=(-p tcp -m conntrack --ctorigdstport "$HOST_PORT" --ctdir ORIGINAL -j DROP)

print_firewall_rule() {
    echo "DOCKER-USER firewall rule for TCP ${HOST_PORT} (allow only ${SHIELDPM_IP}):"
    echo "  iptables -I DOCKER-USER 1 ${ALLOW_RULE[*]}"
    echo "  iptables -I DOCKER-USER 2 ${DENY_RULE[*]}"
}

apply_firewall() {
    if ! command -v iptables >/dev/null 2>&1; then
        echo "iptables not found; firewall rule not applied" >&2
        print_firewall_rule
        return 0
    fi
    if ! iptables -S DOCKER-USER >/dev/null 2>&1; then
        echo "iptables chain DOCKER-USER not available; firewall rule not applied" >&2
        print_firewall_rule
        return 0
    fi

    local allow_line deny_line
    allow_line="$(iptables -S DOCKER-USER | awk -v port="$HOST_PORT" -v src="${SHIELDPM_IP}/32" '
        $1 == "-A" && $2 == "DOCKER-USER" && index($0, "--ctorigdstport " port " ") > 0 && index($0, "-s " src " ") > 0 { print NR; exit }')"
    deny_line="$(iptables -S DOCKER-USER | awk -v port="$HOST_PORT" '
        $1 == "-A" && $2 == "DOCKER-USER" && index($0, "--ctorigdstport " port " ") > 0 && $0 ~ /-j DROP/ { print NR; exit }')"

    if [[ -n "$allow_line" && -n "$deny_line" && "$allow_line" -lt "$deny_line" ]]; then
        echo "DOCKER-USER firewall rule already present"
    else
        if [[ -n "$allow_line" || -n "$deny_line" ]]; then
            iptables -D DOCKER-USER "${ALLOW_RULE[@]}" >/dev/null 2>&1 || true
            iptables -D DOCKER-USER "${DENY_RULE[@]}" >/dev/null 2>&1 || true
        fi
        iptables -I DOCKER-USER 1 "${ALLOW_RULE[@]}"
        iptables -I DOCKER-USER 2 "${DENY_RULE[@]}"
        echo "Applied DOCKER-USER firewall rule"
    fi
    iptables -S DOCKER-USER | grep -F -- "--ctorigdstport ${HOST_PORT} " || true
}

apply_firewall

echo "HTTP check OK: $check_url"
echo "Public key: $PUBLIC_KEY_FILE"
echo "Admin page (via ShieldPM): https://10.0.17.138/license/admin"
echo "Admin page (hostname, via ShieldPM): https://apt-eblocker.clawsucht.eu/license/admin"
echo "State directory: $STATE_DIR (mode 0700; back up config.json and keys/ and never commit them)"
echo "Container: $(docker ps --filter "name=^/${CONTAINER_NAME}$" --format '{{.Names}} {{.Status}} {{.Ports}}')"
