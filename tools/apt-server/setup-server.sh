#!/usr/bin/env bash
#
# Set up the persistent local eBlocker APT server:
#   1. create the signing key (passphrase-less, private file 0600) if absent,
#   2. publish the signed repository from the .deb source directory,
#   3. (re)create the nginx container eblocker-apt-server with restart policy
#      unless-stopped, a read-only repository bind mount and the read-only
#      nginx configuration from nginx.conf (directory listing enabled).
#
# Re-running this script keeps an existing signing key. It only replaces the
# eblocker-apt-server container; other containers are not touched.
#
# SPDX-License-Identifier: EUPL-1.2

set -euo pipefail
umask 022

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
NGINX_CONF="${EBLOCKER_APT_NGINX_CONF:-$SCRIPT_DIR/nginx.conf}"
BASE_DIR="${EBLOCKER_APT_BASE:-/var/lib/eblocker-apt}"
KEYS_DIR="${EBLOCKER_APT_KEYS_DIR:-$BASE_DIR/keys}"
REPO_DIR="${EBLOCKER_APT_REPO_DIR:-$BASE_DIR/repo}"
SOURCE_DIR="${EBLOCKER_APT_SOURCE_DIR:-/var/lib/eblocker-vm/debs}"
CONTAINER_NAME="${EBLOCKER_APT_CONTAINER_NAME:-eblocker-apt-server}"
IMAGE="${EBLOCKER_APT_IMAGE:-nginx:alpine}"
BIND_ADDR="${EBLOCKER_APT_BIND:-127.0.0.1}"
HOST_PORT="${EBLOCKER_APT_PORT:-18090}"
SUITE="${EBLOCKER_APT_SUITE:-stable}"
COMPONENT="${EBLOCKER_APT_COMPONENT:-main}"
ARCH="${EBLOCKER_APT_ARCH:-amd64 arm64}"
PRIVATE_KEY="$KEYS_DIR/eblocker-apt-private.asc"

usage() {
    cat <<EOF
Usage: $(basename "$0")

Create the local signing key if needed, publish the APT repository, and start
the persistent eblocker-apt-server container.

Environment:
  EBLOCKER_APT_BASE           Base directory (default: /var/lib/eblocker-apt)
  EBLOCKER_APT_KEYS_DIR       Key directory (default: \$EBLOCKER_APT_BASE/keys)
  EBLOCKER_APT_REPO_DIR       Repository directory (default: \$EBLOCKER_APT_BASE/repo)
  EBLOCKER_APT_SOURCE_DIR     .deb source directory (default: /var/lib/eblocker-vm/debs)
  EBLOCKER_APT_CONTAINER_NAME Container name (default: eblocker-apt-server)
  EBLOCKER_APT_IMAGE          nginx image (default: nginx:alpine)
  EBLOCKER_APT_NGINX_CONF     nginx config mounted at
                              /etc/nginx/conf.d/default.conf
                              (default: tools/apt-server/nginx.conf)
  EBLOCKER_APT_BIND           Host bind address (default: 127.0.0.1;
                              set 0.0.0.0 only if the VM cannot reach 10.0.2.2)
  EBLOCKER_APT_PORT           Host port (default: 18090)
  EBLOCKER_APT_SUITE          Suite (default: stable)
  EBLOCKER_APT_COMPONENT      Component (default: main)
  EBLOCKER_APT_ARCH           Architectures, space- or comma-separated
                              (default: amd64 arm64; allowed: amd64, arm64)

The script does not print private key material.
EOF
}

die() {
    echo "setup-server: $*" >&2
    exit 1
}

case "${1:-}" in
    -h|--help)
        usage
        exit 0
        ;;
    "")
        ;;
    *)
        die "unexpected argument: $1 (see --help)"
        ;;
esac

[[ "$(id -u)" -eq 0 ]] || die "must be run as root (for example via sudo)"
for tool in docker gpg gpgv curl install mktemp stat; do
    command -v "$tool" >/dev/null 2>&1 || die "required tool not found: $tool"
done
docker info >/dev/null 2>&1 || die "Docker daemon is not reachable"
[[ -f "$NGINX_CONF" && -r "$NGINX_CONF" ]] || die "nginx configuration not found or not readable: $NGINX_CONF"
[[ "$BIND_ADDR" != *[[:space:]]* && -n "$BIND_ADDR" ]] || die "invalid bind address: $BIND_ADDR"
[[ "$HOST_PORT" =~ ^[0-9]+$ ]] || die "invalid port: $HOST_PORT"

TMP_WORK=""
cleanup() {
    if [[ -n "$TMP_WORK" && -d "$TMP_WORK" ]]; then
        rm -rf "$TMP_WORK"
    fi
}
trap cleanup EXIT

fingerprint_from_home() {
    local gnupg_home="$1"
    gpg --homedir "$gnupg_home" --batch --with-colons --list-secret-keys 2>/dev/null \
        | awk -F: '$1 == "fpr" { print $10; exit }'
}

FINGERPRINT=""

ensure_signing_key() {
    local fpr=""

    install -d -m 0700 "$KEYS_DIR"
    chmod 0700 "$KEYS_DIR"

    if [[ -f "$PRIVATE_KEY" ]]; then
        chmod 0600 "$PRIVATE_KEY"
        TMP_WORK="$(mktemp -d "$BASE_DIR/.key-existing.XXXXXX")"
        chmod 0700 "$TMP_WORK"
        if ! gpg --homedir "$TMP_WORK" --batch --quiet --no-tty --import "$PRIVATE_KEY" >/dev/null 2>"$TMP_WORK/gpg.log"; then
            cat "$TMP_WORK/gpg.log" >&2
            die "existing private key could not be imported: $PRIVATE_KEY"
        fi
    else
        if [[ -e "$KEYS_DIR/eblocker-apt-public.asc" || -e "$KEYS_DIR/eblocker-apt.gpg" || -e "$KEYS_DIR/fingerprint" ]]; then
            die "key directory is incomplete ($KEYS_DIR has public material but no eblocker-apt-private.asc); restore the private key or move the keys directory aside for key rotation"
        fi
        TMP_WORK="$(mktemp -d "$BASE_DIR/.key-new.XXXXXX")"
        chmod 0700 "$TMP_WORK"
        cat > "$TMP_WORK/keyparams" <<'EOF'
%no-protection
Key-Type: RSA
Key-Length: 4096
Key-Usage: sign
Name-Real: eBlocker Local APT Repository Signing Key
Name-Email: apt-server@eblocker.local
Expire-Date: 0
%commit
EOF
        if ! gpg --homedir "$TMP_WORK" --batch --no-tty --pinentry-mode loopback --passphrase '' --gen-key "$TMP_WORK/keyparams" >/dev/null 2>"$TMP_WORK/gpg.log"; then
            cat "$TMP_WORK/gpg.log" >&2
            die "failed to generate GPG signing key"
        fi
    fi

    if ! fpr="$(fingerprint_from_home "$TMP_WORK")" || [[ -z "$fpr" ]]; then
        die "could not determine signing key fingerprint"
    fi
    [[ "$fpr" =~ ^[0-9A-F]{40}$ ]] || die "unexpected signing key fingerprint: $fpr"

    if [[ ! -f "$PRIVATE_KEY" ]]; then
        (
            umask 077
            gpg --homedir "$TMP_WORK" --batch --no-tty --pinentry-mode loopback --passphrase '' \
                --armor --export-secret-keys "$fpr" > "$TMP_WORK/private.asc"
        )
        [[ -s "$TMP_WORK/private.asc" ]] || die "exported private key is empty"
        install -m 0600 "$TMP_WORK/private.asc" "$PRIVATE_KEY"
    fi
    chmod 0600 "$PRIVATE_KEY"

    gpg --homedir "$TMP_WORK" --batch --quiet --armor --export "$fpr" > "$TMP_WORK/public.asc"
    gpg --homedir "$TMP_WORK" --batch --quiet --export "$fpr" > "$TMP_WORK/public.gpg"
    printf '%s\n' "$fpr" > "$TMP_WORK/fingerprint"
    [[ -s "$TMP_WORK/public.asc" && -s "$TMP_WORK/public.gpg" ]] || die "exported public key is empty"

    install -m 0644 "$TMP_WORK/public.asc" "$KEYS_DIR/eblocker-apt-public.asc"
    install -m 0644 "$TMP_WORK/public.gpg" "$KEYS_DIR/eblocker-apt.gpg"
    install -m 0644 "$TMP_WORK/fingerprint" "$KEYS_DIR/fingerprint"

    rm -rf "$TMP_WORK"
    TMP_WORK=""
    FINGERPRINT="$fpr"
}

install -d -m 0755 "$BASE_DIR" "$REPO_DIR"
ensure_signing_key

echo "Signing key fingerprint: $FINGERPRINT"
echo "Public key: $KEYS_DIR/eblocker-apt.gpg"
echo "Private key: $PRIVATE_KEY (mode 0600, contents not shown)"
echo "Nginx config: $NGINX_CONF (mounted read-only at /etc/nginx/conf.d/default.conf)"

EBLOCKER_APT_BASE="$BASE_DIR" \
EBLOCKER_APT_KEYS_DIR="$KEYS_DIR" \
EBLOCKER_APT_REPO_DIR="$REPO_DIR" \
EBLOCKER_APT_SUITE="$SUITE" \
EBLOCKER_APT_COMPONENT="$COMPONENT" \
EBLOCKER_APT_ARCH="$ARCH" \
    "$SCRIPT_DIR/publish.sh" "$SOURCE_DIR"

if ! docker image inspect "$IMAGE" >/dev/null 2>&1; then
    echo "Pulling container image $IMAGE"
    docker pull "$IMAGE"
fi

if docker container inspect "$CONTAINER_NAME" >/dev/null 2>&1; then
    echo "Replacing existing container $CONTAINER_NAME"
    docker rm -f "$CONTAINER_NAME" >/dev/null
fi

container_id="$(docker run -d \
    --name "$CONTAINER_NAME" \
    --restart unless-stopped \
    --label eblocker.apt-server=true \
    --publish "${BIND_ADDR}:${HOST_PORT}:80" \
    --mount "type=bind,source=${REPO_DIR},target=/usr/share/nginx/html/eblocker,readonly=true" \
    --mount "type=bind,source=${NGINX_CONF},target=/etc/nginx/conf.d/default.conf,readonly=true" \
    --health-cmd "wget -q -O /dev/null http://127.0.0.1/eblocker/dists/${SUITE}/InRelease || exit 1" \
    --health-interval 10s \
    --health-timeout 3s \
    --health-retries 3 \
    "$IMAGE")"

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
check_url="http://${CHECK_HOST}:${HOST_PORT}/eblocker/dists/${SUITE}/InRelease"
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

echo "HTTP check OK: $check_url"
echo "Local URL: http://${CHECK_HOST}:${HOST_PORT}/eblocker"
echo "Directory listing: http://${CHECK_HOST}:${HOST_PORT}/ (redirects to /eblocker/)"
echo "QEMU guest URL (slirp host alias 10.0.2.2): http://10.0.2.2:${HOST_PORT}/eblocker"
echo "Container: $(docker ps --filter "name=^/${CONTAINER_NAME}$" --format '{{.Names}} {{.Status}} {{.Ports}}')"
