#!/usr/bin/env bash
# Install and verify built eBlocker backport packages in disposable Debian 12
# (bookworm) Docker containers (no host/Pi/VM changes, no services started on
# the host). Tests Unbound, Tor and OpenSSH configs from this repository.
#
# Usage: verify-bookworm-backports.sh [--arch amd64|arm64|all]
#                                     [--deb-dir DIR] [--log-dir DIR] [--help]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"
DEFAULT_IMAGE="debian:bookworm"
IMAGE="${EBLOCKER_BACKPORTS_IMAGE:-$DEFAULT_IMAGE}"
DEB_DIR="${EBLOCKER_BACKPORTS_OUTPUT_DIR:-$ROOT_DIR/backports-output}"
ARCHS=(amd64 arm64)
LOG_DIR=""

usage() {
    awk 'NR > 1 && /^#/ { sub(/^# ?/, ""); print; next } NR > 1 { exit }' "${BASH_SOURCE[0]}"
}

die() {
    echo "[verify] error: $*" >&2
    exit 1
}

while (($# > 0)); do
    case "$1" in
        --arch)
            [[ $# -ge 2 ]] || die "--arch needs a value"
            case "$2" in
                all) ARCHS=(amd64 arm64) ;;
                amd64|arm64) ARCHS=("$2") ;;
                *) die "invalid --arch: $2" ;;
            esac
            shift 2
            ;;
        --deb-dir)
            [[ $# -ge 2 ]] || die "--deb-dir needs a value"
            DEB_DIR="$2"
            shift 2
            ;;
        --log-dir)
            [[ $# -ge 2 ]] || die "--log-dir needs a value"
            LOG_DIR="$2"
            shift 2
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            echo "unknown argument: $1" >&2
            usage >&2
            exit 2
            ;;
    esac
done

[[ -d "$DEB_DIR" ]] || die "deb directory not found: $DEB_DIR"
DEB_DIR="$(cd "$DEB_DIR" && pwd)"
command -v docker >/dev/null 2>&1 || die "docker not found"
docker info >/dev/null 2>&1 || die "docker daemon is not available"

if [[ -n "$LOG_DIR" ]]; then
    mkdir -p "$LOG_DIR"
    LOG_DIR="$(cd "$LOG_DIR" && pwd)"
fi

for arch in "${ARCHS[@]}"; do
    echo "[verify] testing $arch packages from $DEB_DIR"
    if [[ -n "$LOG_DIR" ]]; then
        log="$LOG_DIR/verify-$arch.log"
        docker run --rm --platform "linux/$arch" \
            -e "ARCH=$arch" \
            -v "$DEB_DIR:/debs:ro" \
            -v "$SCRIPT_DIR/verify-in-container.sh:/verify-in-container.sh:ro" \
            -v "$ROOT_DIR/subprojects/eblocker-coredns/debian/eblocker-dnssec.conf:/eblocker-dnssec.conf:ro" \
            -v "$ROOT_DIR/eblocker-baseconfig/src/main/setup/etc/tor/torrc:/eblocker-torrc:ro" \
            "$IMAGE" bash /verify-in-container.sh 2>&1 | tee "$log"
    else
        docker run --rm --platform "linux/$arch" \
            -e "ARCH=$arch" \
            -v "$DEB_DIR:/debs:ro" \
            -v "$SCRIPT_DIR/verify-in-container.sh:/verify-in-container.sh:ro" \
            -v "$ROOT_DIR/subprojects/eblocker-coredns/debian/eblocker-dnssec.conf:/eblocker-dnssec.conf:ro" \
            -v "$ROOT_DIR/eblocker-baseconfig/src/main/setup/etc/tor/torrc:/eblocker-torrc:ro" \
            "$IMAGE" bash /verify-in-container.sh
    fi
done
echo "[verify] all checks passed"
