#!/usr/bin/env bash
#
# Configure a Debian client (for example the QEMU eBlocker VM) to use the
# local signed eBlocker APT repository. Run as root on the client. The script
# downloads the public key and InRelease from the repository, verifies the
# signature with gpgv before changing APT configuration, installs the keyring
# and writes a signed-by source list. No secrets are needed.
#
# SPDX-License-Identifier: EUPL-1.2

set -euo pipefail
umask 022

BASE_URL="${EBLOCKER_APT_URL:-http://10.0.2.2:18090/eblocker}"
SUITE="${EBLOCKER_APT_SUITE:-stable}"
COMPONENT="${EBLOCKER_APT_COMPONENT:-main}"
KEY_FILE=""
KEYRING_DIR="/etc/apt/keyrings"
KEYRING_PATH="$KEYRING_DIR/eblocker-apt.gpg"
SOURCES_FILE="/etc/apt/sources.list.d/eblocker-apt.list"

usage() {
    cat <<EOF
Usage: $(basename "$0") [--url URL] [--key-file FILE] [URL]

Install the eBlocker APT public key and source list on a Debian client.

Options:
  --url URL        Repository base URL
                   (default: \$EBLOCKER_APT_URL or http://10.0.2.2:18090/eblocker)
  --key-file FILE  Use a local public keyring instead of downloading
                   <URL>/eblocker-apt.gpg
  -h, --help       Show this help

Environment:
  EBLOCKER_APT_URL        Repository base URL
  EBLOCKER_APT_SUITE      Suite (default: stable)
  EBLOCKER_APT_COMPONENT  Component (default: main)

Run as root, for example:
  sudo $(basename "$0") --url http://10.0.2.2:18090/eblocker
EOF
}

die() {
    echo "configure-client: $*" >&2
    exit 1
}

while (($# > 0)); do
    case "$1" in
        --url)
            (($# >= 2)) || die "--url requires an argument"
            BASE_URL="$2"
            shift 2
            ;;
        --url=*)
            BASE_URL="${1#--url=}"
            shift
            ;;
        --key-file)
            (($# >= 2)) || die "--key-file requires an argument"
            KEY_FILE="$2"
            shift 2
            ;;
        --key-file=*)
            KEY_FILE="${1#--key-file=}"
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        -?*)
            die "unknown option: $1"
            ;;
        *)
            BASE_URL="$1"
            shift
            ;;
    esac
done

[[ "$(id -u)" -eq 0 ]] || die "must be run as root (for example via sudo)"
[[ "$BASE_URL" =~ ^https?://[^[:space:]]+$ ]] || die "invalid repository URL: $BASE_URL"
while [[ "$BASE_URL" == */ ]]; do
    BASE_URL="${BASE_URL%/}"
done
[[ -n "$SUITE" && "$SUITE" != *[[:space:]]* ]] || die "invalid suite: $SUITE"
[[ -n "$COMPONENT" && "$COMPONENT" != *[[:space:]]* ]] || die "invalid component: $COMPONENT"

for tool in curl gpgv install mktemp; do
    command -v "$tool" >/dev/null 2>&1 || die "required tool not found: $tool"
done

TMP_DIR="$(mktemp -d)"
SOURCES_TMP=""
cleanup() {
    if [[ -n "$SOURCES_TMP" && -e "$SOURCES_TMP" ]]; then
        rm -f "$SOURCES_TMP"
    fi
    rm -rf "$TMP_DIR"
}
trap cleanup EXIT

KEY_TMP="$TMP_DIR/eblocker-apt.gpg"
INRELEASE_TMP="$TMP_DIR/InRelease"

if [[ -n "$KEY_FILE" ]]; then
    [[ -r "$KEY_FILE" ]] || die "public key file not readable: $KEY_FILE"
    cp "$KEY_FILE" "$KEY_TMP"
else
    curl --proto '=http,https' -fsSL --max-time 30 "$BASE_URL/eblocker-apt.gpg" -o "$KEY_TMP" \
        || die "could not download public key from $BASE_URL/eblocker-apt.gpg"
fi
[[ -s "$KEY_TMP" ]] || die "downloaded public key is empty"

curl --proto '=http,https' -fsSL --max-time 30 "$BASE_URL/dists/$SUITE/InRelease" -o "$INRELEASE_TMP" \
    || die "could not download InRelease from $BASE_URL/dists/$SUITE/InRelease"

if ! gpgv --keyring "$KEY_TMP" "$INRELEASE_TMP" >/dev/null 2>"$TMP_DIR/gpgv.log"; then
    cat "$TMP_DIR/gpgv.log" >&2
    die "InRelease signature verification failed; APT configuration was not changed"
fi

install -d -m 0755 "$KEYRING_DIR"
install -m 0644 "$KEY_TMP" "$KEYRING_PATH"

SOURCES_TMP="$(mktemp "$TMP_DIR/eblocker-apt.list.XXXXXX")"
{
    printf '%s\n' "# Managed by eBlocker tools/apt-server/configure-client.sh"
    printf 'deb [signed-by=%s] %s %s %s\n' "$KEYRING_PATH" "$BASE_URL" "$SUITE" "$COMPONENT"
} > "$SOURCES_TMP"
install -m 0644 "$SOURCES_TMP" "$SOURCES_FILE"

echo "Configured eBlocker APT repository:"
echo "  URL:      $BASE_URL"
echo "  Key:      $KEYRING_PATH"
echo "  Sources:  $SOURCES_FILE"
echo "  Verified: InRelease signature OK (gpgv)"
echo "Next step: sudo apt-get update"
