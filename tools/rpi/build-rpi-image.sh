#!/usr/bin/env bash
#
# Copyright 2026 eBlocker Open Source GmbH
#
# Licensed under the EUPL, Version 1.2 or - as soon they will be
# approved by the European Commission - subsequent versions of the EUPL
# (the "License"); You may not use this work except in compliance with
# the License. You may obtain a copy of the License at:
#
#   https://joinup.ec.europa.eu/page/eupl-text-11-12
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
# implied. See the License for the specific language governing permissions
# and limitations under the License.
#
# Build a distributable eBlocker appliance image for Raspberry Pi from the
# official Raspberry Pi OS Lite 64-bit Bookworm image. The build runs in a
# qemu-user chroot (no full VM boot required): it grows the image, installs
# prebuilt eBlocker arm64/all packages plus Debian/Raspberry Pi OS
# dependencies, applies the appliance configuration (optional root SSH
# password login when EBLOCKER_RPI_ROOT_PASSWORD is set, USB Ethernet eth0
# mapping at boot, no baked-in SSH host keys), removes build
# users/secrets/logs, runs eBlocker's factory_reset with a safe chroot
# poweroff wrapper, and compresses the result as .img.xz (Raspberry Pi Imager
# compatible) with SHA256SUMS.
#
# SPDX-License-Identifier: EUPL-1.2

# dpkg-query format strings (${Version}, ${Architecture}, ...) are expanded
# inside the chroot by dpkg-query, not by the host shell.
# shellcheck disable=SC2016
set -euo pipefail
umask 022

# Optional root SSH login. Capture EBLOCKER_RPI_ROOT_PASSWORD into a
# non-exported shell variable and remove it from the environment immediately,
# before any child process is started. The value is never logged, written to
# files or passed on a command line; an empty value keeps the default
# locked-root image with OpenSSH installed but disabled.
ROOT_SSH_PASSWORD="${EBLOCKER_RPI_ROOT_PASSWORD:-}"
unset EBLOCKER_RPI_ROOT_PASSWORD
ROOT_SSH_MODE=0
if [[ -n "$ROOT_SSH_PASSWORD" ]]; then
    ROOT_SSH_MODE=1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
VM_DIR="${EBLOCKER_VM_DIR:-/var/lib/eblocker-vm}"

BASE_IMAGE="${EBLOCKER_RPI_BASE_IMAGE:-$VM_DIR/images/rpi/2025-05-13-raspios-bookworm-arm64-lite.img.xz}"
WORK_ROOT="${EBLOCKER_RPI_WORK_DIR:-$VM_DIR/rpi-image/work}"
OUTPUT_DIR="${EBLOCKER_IMAGE_OUTPUT_DIR:-$VM_DIR/images/rpi}"
ARM64_DEB_DIR="${EBLOCKER_RPI_ARM64_DEB_DIR:-$VM_DIR/rpi-build/debs}"
ALL_DEB_DIRS="${EBLOCKER_RPI_ALL_DEB_DIR:-$VM_DIR/debs}"
ROOT_EXTRA_MB="${EBLOCKER_RPI_ROOT_EXTRA_MB:-4096}"

FINAL_APT_URL="${EBLOCKER_FINAL_APT_URL:-https://10.0.17.138/eblocker}"
EXPECTED_KEY_FPR="28196AD226A85F18512B06D26C9CD2931A932182"
APT_LAN_CA="${EBLOCKER_APT_LAN_CA:-}"
APT_KEYRING_LOCAL="${EBLOCKER_APT_KEYRING:-}"

# Expected package versions. Empty = use the newest coherent set found in the
# package directories (the four eBlockers application packages must still
# share one version). Set EBLOCKER_EXPECTED_VERSION to pin an exact release.
EXPECTED_VERSION="${EBLOCKER_EXPECTED_VERSION-}"
EXPECTED_COREDNS_VERSION="${EBLOCKER_EXPECTED_COREDNS_VERSION-0.9-13}"
EXPECTED_NETWORK_TOOLS_VERSION="${EBLOCKER_EXPECTED_NETWORK_TOOLS_VERSION-2.4.5}"
EXPECTED_SQUID_VERSION="${EBLOCKER_EXPECTED_SQUID_VERSION-7.8-1+eblocker4}"
EXPECTED_SQUID_COMMON_VERSION="${EBLOCKER_EXPECTED_SQUID_COMMON_VERSION-7.8-1+eblocker4}"
EXPECTED_UNBOUND_VERSION="${EBLOCKER_EXPECTED_UNBOUND_VERSION-1.26.3-0+deb12u0.eblocker1}"
EXPECTED_TOR_VERSION="${EBLOCKER_EXPECTED_TOR_VERSION-0.4.9.18-1+deb12u0.eblocker1}"
EXPECTED_OPENSSH_VERSION="${EBLOCKER_EXPECTED_OPENSSH_VERSION-1:10.7p2-1+deb12u0.eblocker1}"
EXPECTED_LISTS_PATTERN='^3\.1\.0~daily\+[0-9]{14}$'
EXPECTED_VERSION_PATTERN='^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]{14}$'
BACKPORTS_DEB_DIRS="${EBLOCKER_RPI_BACKPORTS_DEB_DIR-}"

# Base OS upgrade after eBlockers packages are installed. Values:
#   none          do not upgrade base OS packages (default; deterministic)
#   upgrade       apt-get upgrade (kernel metapackages stay held back)
#   dist-upgrade  apt-get dist-upgrade (also installs the current RPi kernel)
APT_UPGRADE="${EBLOCKER_RPI_APT_UPGRADE:-none}"
# Verify the final HTTPS eBlockers APT repository inside the image. Requires
# the repository to carry the arm64 index (multiarch sync completed).
VERIFY_FINAL_APT="${EBLOCKER_RPI_VERIFY_FINAL_APT:-1}"
XZ_OPTIONS="${EBLOCKER_RPI_XZ_OPTIONS:--T0 -6}"
KEEP_WORK="${EBLOCKER_KEEP_WORK:-0}"
EVIDENCE_DIR="${EBLOCKER_RPI_EVIDENCE_DIR:-}"
DRY_RUN=0

ALL_PACKAGES=(
    eblocker-baseconfig
    eblocker-icapserver
    eblocker-ui
    eblocker-certificate-validator
    eblocker-lists
    eblocker-squid-common
)
ARM64_PACKAGES=(
    eblocker-squid
    eblocker-coredns
    eblocker-network-tools
)
EBLOCKER_PACKAGES=("${ALL_PACKAGES[@]}" "${ARM64_PACKAGES[@]}")
BACKPORTS_ARM64_PACKAGES=(unbound unbound-anchor libunbound8 tor)
BACKPORTS_SSH_ARM64_PACKAGES=(openssh-client openssh-common openssh-server openssh-sftp-server)
BACKPORTS_ALL_PACKAGES=(tor-geoipdb)
# OpenSSH is installed in both modes: eblocker-baseconfig depends on
# openssh-server. The default image keeps it installed but disabled with no
# host keys; root-SSH mode additionally enables root password login.
BACKPORT_PACKAGES=("${BACKPORTS_ARM64_PACKAGES[@]}" "${BACKPORTS_SSH_ARM64_PACKAGES[@]}" "${BACKPORTS_ALL_PACKAGES[@]}")
BASE_DEPENDENCIES=(
    ifupdown
    default-jre-headless
    unzip
    redis-server
    tor
    tor-geoipdb
    net-tools
    iptables-persistent
    isc-dhcp-client
    isc-dhcp-server
    tshark
    openvpn
    ipset
    sysstat
    netcat-openbsd
    traceroute
    iputils-ping
    procps
    logrotate
    libdbi-perl
    libcap2-bin
    ca-certificates
    adduser
    iproute2
    firmware-realtek
)
PURGE_PACKAGES=(
    network-manager
    raspberrypi-net-mods
    modemmanager
    userconf-pi
)

# Build state (populated later).
BUILD_DIR=""
ROOT=""
LOOP=""
DM_BOOT=""
DM_ROOT=""
DM_ROOT_DEV=""
DM_BOOT_DEV=""
QEMU_COPIED=0
REDIS_STARTED=0
MOUNTS=()
LOCAL_REPO_DIR=""
BASE_SHA256_BEFORE=""
WORK_IMAGE=""
ROOT_PARTUUID=""
KEYRING_FILE=""
declare -A SELECTED_DEB=()
declare -A SELECTED_VER=()
declare -A SELECTED_ARCH=()

usage() {
    cat <<EOF
Usage: $(basename "$0") [--check|--dry-run] [--help]

Build a Raspberry Pi Imager compatible eBlocker image
(eblocker-rpi-<version>-arm64.img.xz + SHA256SUMS) from Raspberry Pi OS Lite
64-bit Bookworm.

The build needs root, binfmt_misc (qemu-aarch64) and works in a disposable
copy in the work directory. The base .img.xz is only read.

Options:
  --check, --dry-run   Validate inputs and show the selected packages/steps;
                       do not create or modify an image.
  -h, --help           Show this help.

Environment:
  EBLOCKER_RPI_BASE_IMAGE          Base .img.xz (default: $BASE_IMAGE)
  EBLOCKER_RPI_WORK_DIR            Work directory (default: $WORK_ROOT)
  EBLOCKER_IMAGE_OUTPUT_DIR        Output directory (default: $OUTPUT_DIR)
  EBLOCKER_RPI_ARM64_DEB_DIR       arm64 eBlockers .deb directory
                                   (default: $ARM64_DEB_DIR)
  EBLOCKER_RPI_ALL_DEB_DIR         Architecture:all eBlockers .deb directory
                                   or colon-separated list (default: $ALL_DEB_DIRS)
  EBLOCKER_RPI_BACKPORTS_DEB_DIR   Debian security backport .deb directory or
                                   colon-separated list (default:
                                   $ARM64_DEB_DIR:$ALL_DEB_DIRS)
  EBLOCKER_RPI_ROOT_EXTRA_MB       Extra root partition space in MiB
                                   (default: $ROOT_EXTRA_MB)
  EBLOCKER_EXPECTED_VERSION        Expected eblocker-icapserver/baseconfig/ui/
                                   certificate-validator version (default:
                                   empty = newest coherent set in all .deb dir)
  EBLOCKER_EXPECTED_COREDNS_VERSION       (default: $EXPECTED_COREDNS_VERSION)
  EBLOCKER_EXPECTED_NETWORK_TOOLS_VERSION (default: $EXPECTED_NETWORK_TOOLS_VERSION)
  EBLOCKER_EXPECTED_SQUID_VERSION         (default: $EXPECTED_SQUID_VERSION)
  EBLOCKER_EXPECTED_SQUID_COMMON_VERSION  (default: $EXPECTED_SQUID_COMMON_VERSION)
  EBLOCKER_EXPECTED_UNBOUND_VERSION       (default: $EXPECTED_UNBOUND_VERSION)
  EBLOCKER_EXPECTED_TOR_VERSION           (default: $EXPECTED_TOR_VERSION)
  EBLOCKER_EXPECTED_OPENSSH_VERSION       (default: $EXPECTED_OPENSSH_VERSION)
  EBLOCKER_FINAL_APT_URL           Final eBlockers APT URL
                                   (default: $FINAL_APT_URL)
  EBLOCKER_APT_LAN_CA              Local APT LAN CA certificate (default:
                                   <script dir>/eblocker-apt-lan-ca.crt or
                                   <script dir>/../vm/eblocker-apt-lan-ca.crt)
  EBLOCKER_APT_KEYRING             Optional local public keyring instead of
                                   downloading <FINAL_APT_URL>/eblocker-apt.gpg
  EBLOCKER_RPI_APT_UPGRADE         none|upgrade|dist-upgrade (default: $APT_UPGRADE)
  EBLOCKER_RPI_VERIFY_FINAL_APT    1 = apt-get update against final HTTPS repo
                                   inside the image (default: $VERIFY_FINAL_APT;
                                   requires arm64 index in the repo)
  EBLOCKER_RPI_ROOT_PASSWORD       Optional root password for SSH password login.
                                   Empty/unset (default) = root locked and
                                   OpenSSH installed but disabled. Non-empty =
                                   enable root SSH password login (port 22) and
                                   write the password via stdin after factory
                                   reset; the value is never logged.
  EBLOCKER_RPI_XZ_OPTIONS          xz options (default: $XZ_OPTIONS)
  EBLOCKER_RPI_EVIDENCE_DIR        Optional directory for build logs/evidence
  EBLOCKER_KEEP_WORK               1 = keep work directory (debugging)

The image maps a USB Ethernet adapter to eth0 at boot via
/usr/lib/eblocker/eblocker-usb-ethernet (onboard eth0 is swapped to the old
USB interface name and left down).
EOF
}

log() {
    printf '[build-rpi-image] %s\n' "$*"
}

warn() {
    printf '[build-rpi-image] WARNING: %s\n' "$*" >&2
}

die() {
    printf '[build-rpi-image] ERROR: %s\n' "$*" >&2
    exit 1
}

case "${1:-}" in
    "")
        ;;
    --check|--dry-run)
        DRY_RUN=1
        ;;
    -h|--help)
        usage
        exit 0
        ;;
    *)
        die "unexpected argument: $1 (see --help)"
        ;;
esac
[[ $# -le 1 ]] || die "unexpected extra arguments (see --help)"

# ---------------------------------------------------------------------------
# Input validation and package selection
# ---------------------------------------------------------------------------

ensure_root_and_tools() {
    [[ "$(id -u)" -eq 0 ]] || die "must be run as root"
    if [[ "$ROOT_SSH_PASSWORD" == *$'\n'* || "$ROOT_SSH_PASSWORD" == *$'\r'* ]]; then
        die "EBLOCKER_RPI_ROOT_PASSWORD must be a single line without newlines"
    fi
    [[ -x "$SCRIPT_DIR/eblocker-usb-ethernet" ]] || die "required helper missing or not executable: $SCRIPT_DIR/eblocker-usb-ethernet"
    [[ -x "$SCRIPT_DIR/eblocker-expand-root" ]] || die "required helper missing or not executable: $SCRIPT_DIR/eblocker-expand-root"
    [[ -r "$SCRIPT_DIR/eblocker-expand-root.service" ]] || die "required unit file missing or unreadable: $SCRIPT_DIR/eblocker-expand-root.service"
    local tool
    for tool in qemu-aarch64-static xz sha256sum dpkg dpkg-deb sfdisk losetup dmsetup \
                e2fsck resize2fs fsck.vfat mkfs.vfat blkid blockdev findmnt flock chroot mount umount \
                curl gpg gpgv stat truncate sync; do
        command -v "$tool" >/dev/null 2>&1 || die "required host tool not found: $tool"
    done
    if [[ ! -r /proc/sys/fs/binfmt_misc/qemu-aarch64 ]] || ! grep -q '^enabled' /proc/sys/fs/binfmt_misc/qemu-aarch64 2>/dev/null; then
        log "qemu-aarch64 binfmt handler is not enabled; trying systemd-binfmt"
        if command -v systemctl >/dev/null 2>&1; then
            systemctl restart systemd-binfmt >/dev/null 2>&1 || true
            sleep 1
        fi
        if ! grep -q '^enabled' /proc/sys/fs/binfmt_misc/qemu-aarch64 2>/dev/null; then
            die "binfmt_misc qemu-aarch64 is not enabled; run 'systemctl restart systemd-binfmt' (or register /usr/lib/binfmt.d/qemu-aarch64.conf) first"
        fi
    fi
    [[ -f "$BASE_IMAGE" ]] || die "base image not found: $BASE_IMAGE"
    [[ -r "$BASE_IMAGE" ]] || die "base image not readable: $BASE_IMAGE"
    case "$ROOT_EXTRA_MB" in
        ''|*[!0-9]*) die "EBLOCKER_RPI_ROOT_EXTRA_MB must be a positive integer" ;;
    esac
    (( ROOT_EXTRA_MB > 0 )) || die "EBLOCKER_RPI_ROOT_EXTRA_MB must be > 0"
    case "$APT_UPGRADE" in
        none|upgrade|dist-upgrade) ;;
        *) die "EBLOCKER_RPI_APT_UPGRADE must be none, upgrade or dist-upgrade" ;;
    esac
    case "$VERIFY_FINAL_APT" in
        0|1) ;;
        *) die "EBLOCKER_RPI_VERIFY_FINAL_APT must be 0 or 1" ;;
    esac
}

resolve_ca_and_keyring() {
    if [[ -z "$APT_LAN_CA" ]]; then
        local candidate
        for candidate in \
            "$SCRIPT_DIR/eblocker-apt-lan-ca.crt" \
            "$SCRIPT_DIR/../vm/eblocker-apt-lan-ca.crt"; do
            if [[ -f "$candidate" ]]; then
                APT_LAN_CA="$candidate"
                break
            fi
        done
    fi
    [[ -n "$APT_LAN_CA" && -r "$APT_LAN_CA" ]] || die "missing local APT LAN CA certificate: ${APT_LAN_CA:-<not found>} (set EBLOCKER_APT_LAN_CA)"
    [[ "$FINAL_APT_URL" =~ ^https?://[^[:space:]]+$ ]] || die "invalid final APT URL: $FINAL_APT_URL"
    while [[ "$FINAL_APT_URL" == */ ]]; do
        FINAL_APT_URL="${FINAL_APT_URL%/}"
    done

    mkdir -p "$BUILD_DIR/gnupg" "$BUILD_DIR/apt-keyring"
    chmod 0700 "$BUILD_DIR/gnupg"
    KEYRING_FILE="$BUILD_DIR/apt-keyring/eblocker-apt.gpg"
    if [[ -n "$APT_KEYRING_LOCAL" ]]; then
        [[ -r "$APT_KEYRING_LOCAL" ]] || die "EBLOCKER_APT_KEYRING not readable: $APT_KEYRING_LOCAL"
        cp "$APT_KEYRING_LOCAL" "$KEYRING_FILE"
    else
        log "downloading eBlockers APT public key from $FINAL_APT_URL/eblocker-apt.gpg (verified via local LAN CA)"
        curl --proto '=https,http' --cacert "$APT_LAN_CA" -fsSL --max-time 30 \
            "$FINAL_APT_URL/eblocker-apt.gpg" -o "$KEYRING_FILE" \
            || die "could not download eBlockers APT public key (CA or URL problem)"
    fi
    [[ -s "$KEYRING_FILE" ]] || die "eBlockers APT keyring is empty"
    local actual_fpr
    actual_fpr="$(gpg --homedir "$BUILD_DIR/gnupg" --batch --with-colons --show-keys "$KEYRING_FILE" 2>/dev/null \
        | awk -F: '$1 == "fpr" { print $10; exit }')"
    if [[ "$actual_fpr" != "$EXPECTED_KEY_FPR" ]]; then
        die "unexpected eBlockers APT key fingerprint: ${actual_fpr:-<none>} (expected $EXPECTED_KEY_FPR)"
    fi
    chmod 0644 "$KEYRING_FILE"
    log "verified eBlockers APT key fingerprint: $actual_fpr"
}

deb_field() {
    dpkg-deb -f "$1" "$2" 2>/dev/null || true
}

# choose_highest_version <current_best_file> <current_best_version> <candidate_file> <candidate_version>
# Prints the winning filename.
choose_highest_version() {
    local best_file="$1" best_ver="$2" cand_file="$3" cand_ver="$4"
    if [[ -z "$best_file" ]]; then
        printf '%s\n' "$cand_file"
    elif dpkg --compare-versions "$cand_ver" gt "$best_ver"; then
        printf '%s\n' "$cand_file"
    else
        printf '%s\n' "$best_file"
    fi
}

# select_package <package> <architecture> <expected-version|pattern:REGEX|""> [eblocker|backport]
select_package() {
    local pkg="$1" arch="$2" spec="$3" scope="${4:-eblocker}"
    local -a dirs=()
    if [[ "$scope" == "backport" ]]; then
        IFS=':' read -r -a dirs <<< "$BACKPORTS_DEB_DIRS"
    elif [[ "$arch" == "arm64" ]]; then
        dirs=("$ARM64_DEB_DIR")
    else
        IFS=':' read -r -a dirs <<< "$ALL_DEB_DIRS"
        dirs+=("$ARM64_DEB_DIR")
    fi
    local dir deb p_arch p_ver p_name best_file="" best_ver="" cand
    local pattern=""
    if [[ "$spec" == pattern:* ]]; then
        pattern="${spec#pattern:}"
        spec=""
    fi
    local found=0
    for dir in "${dirs[@]}"; do
        [[ -n "$dir" && -d "$dir" ]] || continue
        while IFS= read -r -d '' deb; do
            p_name="$(deb_field "$deb" Package)"
            [[ "$p_name" == "$pkg" ]] || continue
            p_arch="$(deb_field "$deb" Architecture)"
            [[ "$p_arch" == "$arch" ]] || continue
            p_ver="$(deb_field "$deb" Version)"
            if [[ -n "$spec" ]]; then
                [[ "$p_ver" == "$spec" ]] || continue
            elif [[ -n "$pattern" ]]; then
                [[ "$p_ver" =~ $pattern ]] || continue
            fi
            found=1
            cand="$(choose_highest_version "$best_file" "$best_ver" "$deb" "$p_ver")"
            if [[ "$cand" == "$deb" ]]; then
                best_file="$deb"
                best_ver="$p_ver"
            fi
        done < <(find "$dir" -maxdepth 1 -type f -name '*.deb' -print0 | sort -z)
    done
    if [[ "$found" -ne 1 ]]; then
        return 1
    fi
    SELECTED_DEB["$pkg"]="$best_file"
    SELECTED_VER["$pkg"]="$best_ver"
    SELECTED_ARCH["$pkg"]="$arch"
    return 0
}

select_packages() {
    [[ -d "$ARM64_DEB_DIR" ]] || die "arm64 package directory not found: $ARM64_DEB_DIR"
    local -a all_dirs=()
    IFS=':' read -r -a all_dirs <<< "$ALL_DEB_DIRS"
    local d found_any=0
    for d in "${all_dirs[@]}"; do
        [[ -d "$d" ]] && found_any=1
    done
    [[ "$found_any" -eq 1 ]] || die "no Architecture:all package directory found (EBLOCKER_RPI_ALL_DEB_DIR=$ALL_DEB_DIRS)"
    if [[ -z "$BACKPORTS_DEB_DIRS" ]]; then
        BACKPORTS_DEB_DIRS="${ARM64_DEB_DIR}:${ALL_DEB_DIRS}"
    fi
    local -a backport_dirs=()
    IFS=':' read -r -a backport_dirs <<< "$BACKPORTS_DEB_DIRS"
    found_any=0
    for d in "${backport_dirs[@]}"; do
        [[ -d "$d" ]] && found_any=1
    done
    [[ "$found_any" -eq 1 ]] || die "no backport package directory found (EBLOCKER_RPI_BACKPORTS_DEB_DIR=$BACKPORTS_DEB_DIRS)"

    local pkg b_arch missing=()
    local -a missing_descriptions=()
    local spec

    # Architecture: all eBlockers application packages.
    for pkg in eblocker-baseconfig eblocker-icapserver eblocker-ui eblocker-certificate-validator; do
        if [[ -n "$EXPECTED_VERSION" ]]; then
            spec="$EXPECTED_VERSION"
        else
            spec="pattern:$EXPECTED_VERSION_PATTERN"
        fi
        if ! select_package "$pkg" all "$spec"; then
            missing+=("$pkg")
            missing_descriptions+=("$pkg (all, version ${EXPECTED_VERSION:-<pattern $EXPECTED_VERSION_PATTERN>})")
        fi
    done
    if ! select_package eblocker-lists all "pattern:$EXPECTED_LISTS_PATTERN"; then
        missing+=("eblocker-lists")
        missing_descriptions+=("eblocker-lists (all, version pattern $EXPECTED_LISTS_PATTERN)")
    fi
    if ! select_package eblocker-squid-common all "${EXPECTED_SQUID_COMMON_VERSION:-}"; then
        missing+=("eblocker-squid-common")
        missing_descriptions+=("eblocker-squid-common (all, version ${EXPECTED_SQUID_COMMON_VERSION:-<any>})")
    fi

    # arm64-native eBlockers packages: must come from ARM64_DEB_DIR, never amd64.
    declare -A arm_expect=(
        [eblocker-squid]="$EXPECTED_SQUID_VERSION"
        [eblocker-coredns]="$EXPECTED_COREDNS_VERSION"
        [eblocker-network-tools]="$EXPECTED_NETWORK_TOOLS_VERSION"
    )
    for pkg in "${ARM64_PACKAGES[@]}"; do
        if ! select_package "$pkg" arm64 "${arm_expect[$pkg]:-}"; then
            missing+=("$pkg")
            missing_descriptions+=("$pkg (arm64, version ${arm_expect[$pkg]:-<any>}, in $ARM64_DEB_DIR)")
        fi
    done

    # Debian 12 security backports (amd64/arm64 sources, installed on arm64).
    declare -A backport_expect=(
        [unbound]="$EXPECTED_UNBOUND_VERSION"
        [unbound-anchor]="$EXPECTED_UNBOUND_VERSION"
        [libunbound8]="$EXPECTED_UNBOUND_VERSION"
        [tor]="$EXPECTED_TOR_VERSION"
        [tor-geoipdb]="$EXPECTED_TOR_VERSION"
        [openssh-client]="$EXPECTED_OPENSSH_VERSION"
        [openssh-common]="$EXPECTED_OPENSSH_VERSION"
        [openssh-server]="$EXPECTED_OPENSSH_VERSION"
        [openssh-sftp-server]="$EXPECTED_OPENSSH_VERSION"
    )
    for pkg in "${BACKPORT_PACKAGES[@]}"; do
        b_arch="arm64"
        if printf '%s\n' "${BACKPORTS_ALL_PACKAGES[@]}" | grep -qx "$pkg"; then
            b_arch="all"
        fi
        if ! select_package "$pkg" "$b_arch" "${backport_expect[$pkg]}" backport; then
            missing+=("$pkg")
            missing_descriptions+=("$pkg ($b_arch, version ${backport_expect[$pkg]}, in $BACKPORTS_DEB_DIRS)")
        fi
    done

    if [[ "${#missing[@]}" -gt 0 ]]; then
        printf '[build-rpi-image] missing required eBlockers/backport packages:\n' >&2
        local desc
        for desc in "${missing_descriptions[@]}"; do
            printf '  - %s\n' "$desc" >&2
        done
        if printf '%s\n' "${missing[@]}" | grep -qE 'eblocker-(squid|coredns|network-tools)$'; then
            printf '[build-rpi-image] arm64-native packages are built asynchronously; waiting for %s. Never substitute amd64 packages.\n' "$ARM64_DEB_DIR" >&2
        fi
        die "package selection incomplete (${#missing[@]} missing)"
    fi

    # Validate cross-package version consistency and architecture metadata.
    if [[ -n "$EXPECTED_VERSION" ]]; then
        for pkg in eblocker-baseconfig eblocker-icapserver eblocker-ui eblocker-certificate-validator; do
            [[ "${SELECTED_VER[$pkg]}" == "$EXPECTED_VERSION" ]] || die "version mismatch for $pkg: selected ${SELECTED_VER[$pkg]}, expected $EXPECTED_VERSION"
        done
    else
        local app_ref="${SELECTED_VER[eblocker-icapserver]}"
        for pkg in eblocker-baseconfig eblocker-icapserver eblocker-ui eblocker-certificate-validator; do
            [[ "${SELECTED_VER[$pkg]}" == "$app_ref" ]] || die "inconsistent eBlockers app package versions in package directory (${pkg}=${SELECTED_VER[$pkg]}, eblocker-icapserver=$app_ref); set EBLOCKER_EXPECTED_VERSION to pin a release"
        done
        EXPECTED_VERSION="$app_ref"
        log "auto-selected coherent eBlockers application version: $EXPECTED_VERSION"
    fi
    [[ "${SELECTED_VER[eblocker-icapserver]}" =~ $EXPECTED_VERSION_PATTERN ]] || die "unexpected eblocker-icapserver version format: ${SELECTED_VER[eblocker-icapserver]}"
    [[ "${SELECTED_VER[eblocker-lists]}" =~ $EXPECTED_LISTS_PATTERN ]] || die "unexpected eblocker-lists version format: ${SELECTED_VER[eblocker-lists]}"
    for pkg in "${ALL_PACKAGES[@]}"; do
        [[ "$(deb_field "${SELECTED_DEB[$pkg]}" Architecture)" == "all" ]] || die "$pkg selected package is not Architecture: all"
    done
    for pkg in "${ARM64_PACKAGES[@]}"; do
        [[ "$(deb_field "${SELECTED_DEB[$pkg]}" Architecture)" == "arm64" ]] || die "$pkg selected package is not Architecture: arm64"
    done
    for pkg in "${BACKPORT_PACKAGES[@]}"; do
        [[ "${SELECTED_VER[$pkg]}" == "${backport_expect[$pkg]}" ]] || die "version mismatch for backport $pkg: selected ${SELECTED_VER[$pkg]}, expected ${backport_expect[$pkg]}"
        [[ "$(deb_field "${SELECTED_DEB[$pkg]}" Architecture)" == "${SELECTED_ARCH[$pkg]}" ]] || die "$pkg backport architecture changed"
    done

    log "selected eBlockers packages:"
    for pkg in "${EBLOCKER_PACKAGES[@]}"; do
        log "  $(basename "${SELECTED_DEB[$pkg]}")  (${SELECTED_ARCH[$pkg]}, ${SELECTED_VER[$pkg]})"
    done
    log "selected Debian security backport packages:"
    for pkg in "${BACKPORT_PACKAGES[@]}"; do
        log "  $(basename "${SELECTED_DEB[$pkg]}")  (${SELECTED_ARCH[$pkg]}, ${SELECTED_VER[$pkg]})"
    done
}

make_local_repo() {
    LOCAL_REPO_DIR="$BUILD_DIR/local-repo"
    mkdir -p "$LOCAL_REPO_DIR/pool"
    local pkg deb base
    for pkg in "${EBLOCKER_PACKAGES[@]}" "${BACKPORT_PACKAGES[@]}"; do
        deb="${SELECTED_DEB[$pkg]}"
        cp "$deb" "$LOCAL_REPO_DIR/pool/"
    done
    {
        for deb in "$LOCAL_REPO_DIR"/pool/*.deb; do
            dpkg-deb -f "$deb"
            base="$(basename "$deb")"
            printf 'Filename: pool/%s\n' "$base"
            printf 'Size: %s\n' "$(stat -c %s "$deb")"
            printf 'MD5sum: %s\n' "$(md5sum "$deb" | awk '{print $1}')"
            printf 'SHA1: %s\n' "$(sha1sum "$deb" | awk '{print $1}')"
            printf 'SHA256: %s\n' "$(sha256sum "$deb" | awk '{print $1}')"
            printf 'SHA512: %s\n\n' "$(sha512sum "$deb" | awk '{print $1}')"
        done
    } > "$LOCAL_REPO_DIR/Packages"
    chmod 0755 "$LOCAL_REPO_DIR" "$LOCAL_REPO_DIR/pool"
    chmod 0644 "$LOCAL_REPO_DIR"/Packages "$LOCAL_REPO_DIR"/pool/*.deb
}

# ---------------------------------------------------------------------------
# Image preparation (decompress, grow, attach via loop + dm-linear)
# ---------------------------------------------------------------------------

decompress_base_image() {
    WORK_IMAGE="$BUILD_DIR/eblocker-rpi-work.img"
    log "decompressing base image to $WORK_IMAGE (base xz is not modified)"
    xz -dc -- "$BASE_IMAGE" > "$WORK_IMAGE"
    local raw_size
    raw_size="$(stat -c %s "$WORK_IMAGE")"
    log "base raw image size: $raw_size bytes"
    # Validate the expected Raspberry Pi OS layout before touching anything.
    local table p1line p2line count
    table="$(sfdisk -d "$WORK_IMAGE")"
    count="$(grep -cE ' : start=' <<< "$table" || true)"
    [[ "$count" -eq 2 ]] || die "expected exactly 2 partitions in base image, found $count"
    p1line="$(grep -E '1 : start=' <<< "$table")"
    p2line="$(grep -E '2 : start=' <<< "$table")"
    [[ "$p1line" =~ type=c([,[:space:]]|$) ]] || die "partition 1 is not FAT32/LBA (type c): $p1line"
    [[ "$p2line" =~ type=83([,[:space:]]|$) ]] || die "partition 2 is not Linux (type 83): $p2line"
    grep -q '^label: dos' <<< "$table" || die "base image is not MBR/DOS partitioned"
    local label_id
    label_id="$(sed -n 's/^label-id: *0x//p' <<< "$table")"
    [[ "$label_id" =~ ^[0-9a-fA-F]{8}$ ]] || die "could not determine MBR disk identifier"
    ROOT_PARTUUID="$(tr '[:upper:]' '[:lower:]' <<< "$label_id")-02"
    log "base image MBR disk id: $label_id, root PARTUUID: $ROOT_PARTUUID"
}

grow_image_file() {
    local old_size new_size total_sectors p2_start new_p2_size
    old_size="$(stat -c %s "$WORK_IMAGE")"
    (( old_size % 512 == 0 )) || die "base image size is not a multiple of 512 bytes"
    local before_table after_table label_before label_after
    before_table="$(sfdisk -d "$WORK_IMAGE")"
    label_before="$(sed -n 's/^label-id: *//p' <<< "$before_table")"
    local p1_start_before p1_size_before p2_start_before p2_type_before
    p1_start_before="$(sed -n 's/.*1 : start= *\([0-9]*\),.*/\1/p' <<< "$before_table")"
    p1_size_before="$(sed -n 's/.*1 : start= *[0-9]*, size= *\([0-9]*\),.*/\1/p' <<< "$before_table")"
    p2_start_before="$(sed -n 's/.*2 : start= *\([0-9]*\),.*/\1/p' <<< "$before_table")"
    p2_type_before="$(sed -n 's/.*2 : start= *[0-9]*, size= *[0-9]*, type=\([^,[:space:]]*\).*/\1/p' <<< "$before_table")"

    log "growing image by ${ROOT_EXTRA_MB} MiB and root partition to end of disk"
    truncate -s "+${ROOT_EXTRA_MB}M" "$WORK_IMAGE"
    # Grow partition 2 in place; start, type, disk identifier and partition 1 are unchanged.
    printf 'size=+\n' | sfdisk --force --no-reread -N 2 "$WORK_IMAGE" >/dev/null

    new_size="$(stat -c %s "$WORK_IMAGE")"
    total_sectors=$((new_size / 512))
    after_table="$(sfdisk -d "$WORK_IMAGE")"
    label_after="$(sed -n 's/^label-id: *//p' <<< "$after_table")"
    local p1_start_after p1_size_after p2_start_after p2_size_after p2_type_after
    p1_start_after="$(sed -n 's/.*1 : start= *\([0-9]*\),.*/\1/p' <<< "$after_table")"
    p1_size_after="$(sed -n 's/.*1 : start= *[0-9]*, size= *\([0-9]*\),.*/\1/p' <<< "$after_table")"
    p2_start_after="$(sed -n 's/.*2 : start= *\([0-9]*\),.*/\1/p' <<< "$after_table")"
    p2_size_after="$(sed -n 's/.*2 : start= *[0-9]*, size= *\([0-9]*\),.*/\1/p' <<< "$after_table")"
    p2_type_after="$(sed -n 's/.*2 : start= *[0-9]*, size= *[0-9]*, type=\([^,[:space:]]*\).*/\1/p' <<< "$after_table")"

    [[ "$label_before" == "$label_after" ]] || die "MBR disk identifier changed while growing image"
    [[ "$p1_start_before" == "$p1_start_after" && "$p1_size_before" == "$p1_size_after" ]] || die "boot partition changed while growing image"
    [[ "$p2_start_before" == "$p2_start_after" ]] || die "root partition start changed while growing image"
    [[ "$p2_type_before" == "$p2_type_after" && "$p2_type_after" == "83" ]] || die "root partition type changed while growing image"
    new_p2_size=$((total_sectors - p2_start_before))
    [[ "$p2_size_after" == "$new_p2_size" ]] || die "root partition was not grown to end of disk (size=$p2_size_after, expected=$new_p2_size)"
    log "new image size: $new_size bytes, root partition size: $p2_size_after sectors"
}

unmount_one() {
    local target="$1"
    if mountpoint -q "$target" 2>/dev/null; then
        sync 2>/dev/null || true
        umount "$target" 2>/dev/null || umount -l "$target" 2>/dev/null || true
    fi
}

track_mount() {
    # track_mount <target> <source-or--options...>
    local target="$1"
    shift
    mount "$@" "$target"
    MOUNTS+=("$target")
}

attach_and_prepare_chroot() {
    ROOT="$BUILD_DIR/chroot-root"
    mkdir -p "$ROOT"
    LOOP="$(losetup -f --show "$WORK_IMAGE")"
    local table
    table="$(sfdisk -d "$WORK_IMAGE")"
    local p1_start p1_size p2_start p2_size
    p1_start="$(sed -n 's/.*1 : start= *\([0-9]*\),.*/\1/p' <<< "$table")"
    p1_size="$(sed -n 's/.*1 : start= *[0-9]*, size= *\([0-9]*\),.*/\1/p' <<< "$table")"
    p2_start="$(sed -n 's/.*2 : start= *\([0-9]*\),.*/\1/p' <<< "$table")"
    p2_size="$(sed -n 's/.*2 : start= *[0-9]*, size= *\([0-9]*\),.*/\1/p' <<< "$table")"

    # Use device-mapper linear mappings instead of kernel partition scanning
    # (losetup -P). This avoids udev/desktop automounters mounting the image's
    # partitions on the build host while the chroot uses them.
    local dm_suffix
    dm_suffix="$$-$(date +%s)"
    DM_BOOT="eb-rpi-${dm_suffix}-boot"
    DM_ROOT="eb-rpi-${dm_suffix}-root"
    echo "0 ${p1_size} linear ${LOOP} ${p1_start}" | dmsetup create "$DM_BOOT"
    echo "0 ${p2_size} linear ${LOOP} ${p2_start}" | dmsetup create "$DM_ROOT"
    DM_BOOT_DEV="/dev/mapper/$DM_BOOT"
    DM_ROOT_DEV="/dev/mapper/$DM_ROOT"
    local i
    for i in $(seq 1 50); do
        [[ -b "$DM_BOOT_DEV" && -b "$DM_ROOT_DEV" ]] && break
        sleep 0.1
    done
    [[ -b "$DM_BOOT_DEV" && -b "$DM_ROOT_DEV" ]] || die "device-mapper nodes did not appear"

    log "checking and growing root ext4 filesystem on $DM_ROOT_DEV"
    local fsck_rc
    set +e
    e2fsck -f -y "$DM_ROOT_DEV" > "$BUILD_DIR/e2fsck-before-grow.log" 2>&1
    fsck_rc=$?
    set -e
    (( fsck_rc <= 1 )) || { cat "$BUILD_DIR/e2fsck-before-grow.log" >&2; die "e2fsck failed before grow (exit $fsck_rc)"; }
    resize2fs "$DM_ROOT_DEV" >> "$BUILD_DIR/e2fsck-before-grow.log" 2>&1
    fsck.vfat -vn "$DM_BOOT_DEV" > "$BUILD_DIR/fsck-boot-before.log" 2>&1 || { cat "$BUILD_DIR/fsck-boot-before.log" >&2; die "boot FAT filesystem check failed"; }

    track_mount "$ROOT" "$DM_ROOT_DEV"
    mkdir -p "$ROOT/boot/firmware"
    track_mount "$ROOT/boot/firmware" "$DM_BOOT_DEV"

    # Verify the base identifies itself as the expected Bookworm arm64 image.
    [[ -f "$ROOT/etc/os-release" ]] || die "root filesystem looks empty"
    grep -q '^VERSION_ID="12"' "$ROOT/etc/os-release" || die "base image is not Debian 12 (bookworm)"
    grep -q '^VERSION_CODENAME=bookworm' "$ROOT/etc/os-release" || die "base image is not bookworm"
    if [[ -d "$ROOT/opt/eblocker-icap" ]]; then
        die "base image already contains eBlockers files"
    fi

    # Minimal virtual filesystems; base /dev contains static device nodes.
    track_mount "$ROOT/proc" -t proc proc
    track_mount "$ROOT/sys" --bind /sys
    track_mount "$ROOT/run" -t tmpfs -o mode=755,size=1g tmpfs
    track_mount "$ROOT/dev/console" --bind /dev/null
    track_mount "$ROOT/dev/pts" --bind /dev/pts
    track_mount "$ROOT/dev/shm" -t tmpfs -o mode=1777,size=256m tmpfs
    chmod 0755 "$ROOT/tmp" "$ROOT/var/tmp"
    chmod 1777 "$ROOT/tmp" "$ROOT/var/tmp"

    # Build-only resolver: only nameserver lines from the host, no search domains.
    rm -f "$ROOT/etc/resolv.conf"
    awk '/^nameserver[[:space:]]/ { print }' /etc/resolv.conf > "$ROOT/etc/resolv.conf"
    [[ -s "$ROOT/etc/resolv.conf" ]] || printf 'nameserver 8.8.8.8\n' > "$ROOT/etc/resolv.conf"
    chmod 0644 "$ROOT/etc/resolv.conf"

    # qemu-user emulator copied into the chroot (removed again at teardown).
    cp /usr/bin/qemu-aarch64-static "$ROOT/usr/bin/qemu-aarch64-static"
    chmod 0755 "$ROOT/usr/bin/qemu-aarch64-static"
    QEMU_COPIED=1

    # Chroot wrappers: never touch the host's systemd, sysctl or power state.
    local bindir="$ROOT/run/eblocker-chroot-bin"
    mkdir -p "$bindir"
    chmod 0755 "$bindir"
    cp -p "$ROOT/usr/bin/systemctl" "$bindir/systemctl.real"
    chmod 0755 "$bindir/systemctl.real"
    cat > "$bindir/poweroff" <<'EOS'
#!/bin/sh
printf 'chroot-noop: %s %s\n' "$(basename "$0")" "$*" >> /run/eblocker-chroot-bin/power.log 2>/dev/null || true
exit 0
EOS
    cp "$bindir/poweroff" "$bindir/reboot"
    cp "$bindir/poweroff" "$bindir/halt"
    cp "$bindir/poweroff" "$bindir/shutdown"
    chmod 0755 "$bindir/poweroff" "$bindir/reboot" "$bindir/halt" "$bindir/shutdown"

    mkdir -p "$BUILD_DIR/chroot-wrappers"
    cat > "$BUILD_DIR/chroot-wrappers/systemctl" <<'EOS'
#!/bin/bash
# Build-chroot wrapper for systemctl. Runtime state changes are no-ops;
# enable/disable/mask and similar offline operations are delegated to the
# real systemctl binary; power actions are never executed on the host.
set -u
LOG=/run/eblocker-chroot-bin/systemctl.log
REAL=/run/eblocker-chroot-bin/systemctl.real
printf 'systemctl %s\n' "$*" >> "$LOG" 2>/dev/null || true

self="$(basename "$0")"
case "$self" in
    poweroff|reboot|halt|shutdown)
        printf 'chroot-noop: %s %s\n' "$self" "$*" >> /run/eblocker-chroot-bin/power.log 2>/dev/null || true
        exit 0
        ;;
    runlevel)
        # systemd's runlevel alias resolves to systemctl; report a harmless runlevel.
        echo "N 2"
        exit 0
        ;;
    systemctl)
        ;;
    *)
        printf 'chroot-noop alias: %s %s\n' "$self" "$*" >> "$LOG" 2>/dev/null || true
        exit 0
        ;;
esac

now=0
filtered=()
verb=""
for arg in "$@"; do
    case "$arg" in
        --now) now=1 ;;
        *)
            filtered+=("$arg")
            if [ -z "$verb" ] && [ "${arg#-}" = "$arg" ]; then
                verb="$arg"
            fi
            ;;
    esac
done

case "$verb" in
    start|stop|restart|try-restart|reload|reload-or-restart|try-reload-or-restart|force-reload|condrestart|condreload|kill|clean|reset-failed|daemon-reload|daemon-reexec|daemon-reexecute|poweroff|reboot|halt|kexec|suspend|hibernate|hybrid-sleep|suspend-then-hibernate|default|rescue|emergency|exit)
        exit 0
        ;;
    status|is-active|is-failed|is-reloading|is-system-running)
        printf 'chroot wrapper: %s treated as inactive\n' "$*" >&2
        exit 3
        ;;
    show)
        exit 0
        ;;
    enable|disable|reenable|mask|unmask|preset|preset-all|link|revert|add-wants|add-requires|set-default|get-default|is-enabled|list-unit-files|list-units|cat|list-dependencies)
        "$REAL" "${filtered[@]}" || exit $?
        exit 0
        ;;
    *)
        # Unknown/read-only commands: delegate to real systemctl.
        "$REAL" "${filtered[@]}" || exit $?
        exit 0
        ;;
esac
EOS
    chmod 0755 "$BUILD_DIR/chroot-wrappers/systemctl"
    cat > "$BUILD_DIR/chroot-wrappers/sysctl" <<'EOS'
#!/bin/sh
# Build-chroot wrapper: never modify host kernel sysctls from postinst scripts.
printf 'chroot-noop sysctl: %s\n' "$*" >> /run/eblocker-chroot-bin/sysctl.log 2>/dev/null || true
exit 0
EOS
    chmod 0755 "$BUILD_DIR/chroot-wrappers/sysctl"

    track_mount "$ROOT/usr/sbin/sysctl" --bind "$BUILD_DIR/chroot-wrappers/sysctl"
    track_mount "$ROOT/usr/bin/systemctl" --bind "$BUILD_DIR/chroot-wrappers/systemctl"

    # qemu-user chroot workaround: initramfs-tools' update-initramfs trigger
    # (e.g. firmware package upgrades) runs mkinitramfs with MODULES=dep,
    # which cannot determine the root block device for "/" inside the chroot.
    # Store the original config host-side, disable updates during package work
    # and restore it before finalization (see restore_chroot_initramfs_updates).
    disable_chroot_initramfs_updates

    # Sanity check that qemu-user chroot works before doing any package work.
    chroot_run /bin/true || die "arm64 qemu-user chroot does not work"
    [[ "$(chroot_run dpkg --print-architecture)" == "arm64" ]] || die "chroot dpkg architecture is not arm64"
    log "arm64 chroot ready at $ROOT"
}

chroot_run() {
    chroot "$ROOT" env -i \
        PATH=/run/eblocker-chroot-bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin \
        HOME=/root TERM=dumb LANG=C LC_ALL=C \
        DEBIAN_FRONTEND=noninteractive APT_LISTCHANGES_FRONTEND=none NEEDRESTART_MODE=a \
        "$@"
}

run_chroot_script() {
    # run_chroot_script <name> [--keep] reads the script from stdin, stores it
    # in the tmpfs at /run (not in the final image) and runs it in the chroot.
    local name="$1"
    local path="/run/eblocker-chroot-bin/${name}.sh"
    cat > "$ROOT$path"
    chmod 0755 "$ROOT$path"
    chroot_run /bin/bash -euo pipefail "$path"
}

disable_chroot_initramfs_updates() {
    local cfg="$ROOT/etc/initramfs-tools/update-initramfs.conf"
    [[ -f "$cfg" ]] || die "missing /etc/initramfs-tools/update-initramfs.conf in base image"
    cp -a "$cfg" "$BUILD_DIR/update-initramfs.conf.orig"
    if grep -qE '^[[:space:]]*update_initramfs=' "$cfg"; then
        sed -i -E 's/^[[:space:]]*update_initramfs=.*/update_initramfs=no/' "$cfg"
    else
        printf '\nupdate_initramfs=no\n' >> "$cfg"
    fi
    grep -qx 'update_initramfs=no' "$cfg" \
        || die "could not disable update-initramfs in chroot"
    log "temporarily disabled update-initramfs in chroot (qemu-user mkinitramfs workaround)"
}

restore_chroot_initramfs_updates() {
    local cfg="$ROOT/etc/initramfs-tools/update-initramfs.conf"
    local backup="$BUILD_DIR/update-initramfs.conf.orig"
    [[ -f "$backup" ]] || die "missing saved update-initramfs.conf for restore"
    cp -a "$backup" "$cfg"
    rm -f "$backup"
    grep -qx 'update_initramfs=yes' "$cfg" \
        || die "update_initramfs was not restored to yes in chroot"
    log "restored stock update-initramfs.conf in chroot (update_initramfs=yes)"
}

stop_redis() {
    if [[ "${REDIS_STARTED:-0}" == "1" && -n "$ROOT" && -d "$ROOT/run/eblocker-chroot-bin" ]]; then
        chroot_run redis-cli -h 127.0.0.1 -p 6379 shutdown nosave >/dev/null 2>&1 || true
        local i
        for i in $(seq 1 40); do
            if ! chroot_run redis-cli -h 127.0.0.1 -p 6379 ping >/dev/null 2>&1; then
                break
            fi
            sleep 0.25
        done
        if [[ -f "$ROOT/run/redis/redis-server.pid" ]]; then
            local pid
            pid="$(tr -dc '0-9' < "$ROOT/run/redis/redis-server.pid" || true)"
            if [[ -n "$pid" && -r "/proc/$pid/cmdline" ]] && tr '\0' ' ' < "/proc/$pid/cmdline" | grep -q 'redis-server'; then
                kill "$pid" 2>/dev/null || true
                sleep 0.5
                kill -9 "$pid" 2>/dev/null || true
            fi
        fi
    fi
    REDIS_STARTED=0
}

unmount_all_chroot() {
    set +e
    stop_redis
    if [[ -n "$ROOT" && -d "$ROOT/run/eblocker-chroot-bin" ]] && mountpoint -q "$ROOT/run"; then
        # Preserve build-time logs before the /run tmpfs disappears.
        if [[ -n "$BUILD_DIR" && -d "$BUILD_DIR" ]]; then
            mkdir -p "$BUILD_DIR/logs"
            cp "$ROOT/run/eblocker-chroot-bin/"*.log "$BUILD_DIR/logs/" 2>/dev/null || true
            if [[ -f "$BUILD_DIR/factory-reset.log" ]]; then
                cp "$BUILD_DIR/factory-reset.log" "$BUILD_DIR/logs/" 2>/dev/null || true
            fi
        fi
        if [[ -n "$EVIDENCE_DIR" ]]; then
            mkdir -p "$EVIDENCE_DIR"
            cp "$ROOT/run/eblocker-chroot-bin/"*.log "$EVIDENCE_DIR/" 2>/dev/null || true
            if [[ -f "$BUILD_DIR/factory-reset.log" ]]; then
                cp "$BUILD_DIR/factory-reset.log" "$EVIDENCE_DIR/factory-reset.log" 2>/dev/null || true
            fi
        fi
    fi
    if [[ "$QEMU_COPIED" == "1" && -n "$ROOT" && -f "$ROOT/usr/bin/qemu-aarch64-static" ]]; then
        rm -f "$ROOT/usr/bin/qemu-aarch64-static"
    fi
    QEMU_COPIED=0
    local i
    for ((i=${#MOUNTS[@]}-1; i>=0; i--)); do
        unmount_one "${MOUNTS[$i]}"
    done
    MOUNTS=()
    # Never remove a directory tree unless the mount table confirms that
    # nothing is mounted below it anymore.
    if [[ -n "$ROOT" ]] && [[ -n "$(findmnt -R -n -o TARGET "$ROOT" 2>/dev/null || true)" ]]; then
        warn "mounts still present below $ROOT; keeping $BUILD_DIR for manual cleanup:"
        findmnt -R -n -o TARGET "$ROOT" 2>/dev/null >&2 || true
        return 1
    fi
    return 0
}

detach_image() {
    set +e
    local failed=0
    if [[ -n "$DM_ROOT" ]] && dmsetup info "$DM_ROOT" >/dev/null 2>&1; then
        dmsetup remove "$DM_ROOT" >/dev/null 2>&1 || true
    fi
    if [[ -n "$DM_BOOT" ]] && dmsetup info "$DM_BOOT" >/dev/null 2>&1; then
        dmsetup remove "$DM_BOOT" >/dev/null 2>&1 || true
    fi
    if [[ -n "$LOOP" ]] && losetup "$LOOP" >/dev/null 2>&1; then
        losetup -d "$LOOP" >/dev/null 2>&1 || true
    fi
    if [[ -n "$DM_ROOT" ]] && dmsetup info "$DM_ROOT" >/dev/null 2>&1; then
        warn "device-mapper mapping $DM_ROOT is still active"
        failed=1
    fi
    if [[ -n "$DM_BOOT" ]] && dmsetup info "$DM_BOOT" >/dev/null 2>&1; then
        warn "device-mapper mapping $DM_BOOT is still active"
        failed=1
    fi
    if [[ -n "$LOOP" ]] && losetup "$LOOP" >/dev/null 2>&1; then
        warn "loop device $LOOP is still attached"
        failed=1
    fi
    if [[ "$failed" -eq 0 ]]; then
        DM_ROOT=""
        DM_BOOT=""
        DM_ROOT_DEV=""
        DM_BOOT_DEV=""
        LOOP=""
    fi
    return "$failed"
}

teardown() {
    set +e
    if unmount_all_chroot; then
        if detach_image; then
            if [[ -n "$ROOT" && -d "$ROOT" ]]; then
                # Confirm again right before recursive deletion.
                if [[ -z "$(findmnt -R -n -o TARGET "$ROOT" 2>/dev/null || true)" ]]; then
                    rm -rf --one-file-system "$ROOT"
                fi
            fi
            ROOT=""
        else
            warn "could not detach image devices; keeping $BUILD_DIR for manual cleanup"
        fi
    fi
    return 0
}

cleanup() {
    local rc=$?
    ROOT_SSH_PASSWORD=""
    trap - EXIT INT TERM
    set +e
    teardown
    if [[ "$KEEP_WORK" != "1" && -n "$BUILD_DIR" && -d "$BUILD_DIR" ]]; then
        if [[ -z "$ROOT" || -z "$(findmnt -R -n -o TARGET "$ROOT" 2>/dev/null || true)" ]]; then
            rm -rf --one-file-system "$BUILD_DIR" 2>/dev/null || true
        fi
    fi
    if [[ -n "$BASE_SHA256_BEFORE" && -f "$BASE_IMAGE" ]]; then
        local base_after
        base_after="$(sha256sum "$BASE_IMAGE" | awk '{print $1}')"
        if [[ "$base_after" != "$BASE_SHA256_BEFORE" ]]; then
            printf '[build-rpi-image] ERROR: base image checksum changed during build!\n' >&2
            rc=1
        fi
    fi
    if [[ "$rc" -ne 0 ]]; then
        log "build FAILED (exit $rc)"
    else
        log "build finished cleanly"
    fi
    exit "$rc"
}

# ---------------------------------------------------------------------------
# Chroot build stages
# ---------------------------------------------------------------------------

install_policy_and_ca() {
    log "installing build policy-rc.d and local APT LAN CA into chroot"
    cat > "$ROOT/usr/sbin/policy-rc.d" <<'EOF'
#!/bin/sh
# Build-chroot policy: package maintainer scripts must not start services.
exit 101
EOF
    chmod 0755 "$ROOT/usr/sbin/policy-rc.d"
    install -D -m 0644 "$APT_LAN_CA" "$ROOT/usr/local/share/ca-certificates/eblocker-apt-lan-ca.crt"
    # ca-certificates and openssl are part of the base image.
    chroot_run update-ca-certificates >/dev/null
}

apt_update_chroot() {
    log "apt-get update in arm64 chroot"
    chroot_run apt-get update -o Acquire::Retries=3 \
        -o Acquire::http::Timeout=30 -o Acquire::https::Timeout=30
}

install_base_dependencies() {
    log "installing ifupdown, USB Ethernet firmware/tools and eBlockers base dependencies from Debian/Raspberry Pi OS repositories"
    local -a packages=("${BASE_DEPENDENCIES[@]}")
    if [[ "$ROOT_SSH_MODE" == "1" ]]; then
        packages+=(openssh-server)
    fi
    chroot_run apt-get install -y --no-install-recommends \
        -o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold \
        "${packages[@]}"
}

configure_root_ssh_early() {
    log "configuring optional root SSH login (password will be set at finalization; value not logged)"
    chroot_run dpkg-query -W -f='${Status}' openssh-server 2>/dev/null | grep -q 'install ok installed' \
        || die "openssh-server is not installed in root SSH mode"

    mkdir -p "$ROOT/etc/ssh/sshd_config.d" "$ROOT/etc/tmpfiles.d" "$ROOT/run/sshd"
    chmod 0755 "$ROOT/etc/ssh" "$ROOT/etc/ssh/sshd_config.d" "$ROOT/run/sshd"

    local cfg="$ROOT/etc/ssh/sshd_config"
    local cfg_tmp="$cfg.eblocker-tmp"
    if [[ -f "$cfg" ]]; then
        awk '
            {
                line = $0
                sub(/^[[:space:]]+/, "", line)
                split(line, fields, /[[:space:]]+/)
                keyword = tolower(fields[1])
                if (keyword == "port" || keyword == "permitrootlogin" ||
                    keyword == "passwordauthentication" || keyword == "usepam" ||
                    keyword == "kbdinteractiveauthentication") {
                    next
                }
                print
            }
        ' "$cfg" > "$cfg_tmp"
    else
        cat > "$cfg_tmp" <<'EOF'
Port 22
HostKey /etc/ssh/ssh_host_rsa_key
HostKey /etc/ssh/ssh_host_ecdsa_key
HostKey /etc/ssh/ssh_host_ed25519_key
Subsystem sftp /usr/lib/openssh/sftp-server
EOF
    fi
    {
        printf '# eBlocker root SSH mode (build-time setting; first value wins)\n'
        printf 'Port 22\n'
        printf 'PermitRootLogin yes\n'
        printf 'PasswordAuthentication yes\n'
        printf 'UsePAM yes\n'
        printf 'KbdInteractiveAuthentication no\n'
        printf 'PermitEmptyPasswords no\n'
        printf '\n'
        if ! grep -qE '^[[:space:]]*Include[[:space:]]+/etc/ssh/sshd_config\.d/\*\.conf' "$cfg_tmp"; then
            printf 'Include /etc/ssh/sshd_config.d/*.conf\n'
        fi
        cat "$cfg_tmp"
    } > "$cfg"
    rm -f "$cfg_tmp"
    chmod 0644 "$cfg"

    cat > "$ROOT/etc/ssh/sshd_config.d/10-eblocker-root.conf" <<'EOF'
# eBlocker root SSH mode: allow root password login over SSH.
PermitRootLogin yes
PasswordAuthentication yes
UsePAM yes
EOF
    chmod 0644 "$ROOT/etc/ssh/sshd_config.d/10-eblocker-root.conf"
    cat > "$ROOT/etc/tmpfiles.d/eblocker-sshd.conf" <<'EOF'
d /run/sshd 0755 root root -
EOF
    chmod 0644 "$ROOT/etc/tmpfiles.d/eblocker-sshd.conf"
    chown -R root:root "$ROOT/etc/ssh" "$ROOT/run/sshd"

    chroot_run usermod -d /root -s /bin/bash root

    chroot_run systemctl unmask ssh.service >/dev/null 2>&1 || true
    chroot_run systemctl disable ssh.socket >/dev/null 2>&1 || true
    rm -f "$ROOT/etc/systemd/system/sockets.target.wants/ssh.socket" \
          "$ROOT/etc/systemd/system/ssh.socket.wants/ssh.service"
    chroot_run systemctl enable ssh.service
}

lock_down_ssh_and_root_early() {
    run_chroot_script 01b-ssh-root-lockdown <<'EOS'
# Keep /etc/ssh and the OpenSSH package installed (Developer Mode enables SSH
# on demand), but remove host keys/root keys and lock root in the default image.
rm -rf /root/.ssh /var/lib/openssh
rm -f /etc/ssh/ssh_host_* /etc/ssh/sshd_config.d/10-eblocker-root.conf \
      /etc/ssh/sshd_config.d/10-eblocker-developer.conf \
      /etc/ssh/sshd_config.d/50-cloud-init.conf
passwd -l root >/dev/null 2>&1 || true
usermod -L root >/dev/null 2>&1 || true
EOS
}

configure_network_and_lockdown_early() {
    local -a purge_packages=("${PURGE_PACKAGES[@]}")
    if [[ "$ROOT_SSH_MODE" == "1" ]]; then
        log "purging NetworkManager/ModemManager/userconf and switching to ifupdown eth0 (OpenSSH server kept for root SSH)"
    else
        log "purging NetworkManager/ModemManager/userconf and switching to ifupdown eth0 (OpenSSH installed but disabled)"
    fi
    chroot_run apt-get purge -y "${purge_packages[@]}"
    # Remove any stale conffiles/directories left by the purged packages.
    run_chroot_script 01-base-config <<'EOS'
export DEBIAN_FRONTEND=noninteractive
rm -rf /etc/NetworkManager /etc/netplan /etc/cloud /var/lib/cloud
rm -f /etc/network/interfaces.d/* 2>/dev/null || true
cat > /etc/network/interfaces <<'IFACES'
# Initial network configuration provided by eBlocker

auto lo
iface lo inet loopback

auto eth0
allow-hotplug eth0
iface eth0 inet dhcp

auto eth0:0
allow-hotplug eth0:0
iface eth0:0 inet static
	address 169.254.94.109
	netmask 255.255.0.0

auto eth0:1
allow-hotplug eth0:1
iface eth0:1 inet static
	address 169.254.7.53
	netmask 255.255.0.0

IFACES
chmod 0644 /etc/network/interfaces
mkdir -p /etc/network/interfaces.d

# RPi OS ships predictable interface naming disabled via /dev/null link files.
# Add net.ifnames=0 to cmdline.txt as well; eth0 is required by eBlocker.
CMDLINE=/boot/firmware/cmdline.txt
test -f "$CMDLINE"
line="$(tr -d '\r\n' < "$CMDLINE")"
line="$(printf '%s\n' "$line" | sed -E 's/[[:space:]]+init=[^[:space:]]+//g; s/^init=[^[:space:]]+[[:space:]]*//')"
if ! grep -qE '(^|[[:space:]])net\.ifnames=0([[:space:]]|$)' <<< "$line"; then
    line="$line net.ifnames=0"
fi
printf '%s\n' "$line" > "$CMDLINE"
sync
rm -f /boot/firmware/firstrun.sh /boot/firmware/userconf /boot/firmware/userconf.txt \
      /boot/firmware/custom.toml /boot/firmware/failed_userconf /boot/firmware/failed_userconf.txt

# Enable ifupdown networking and disable/mask Wi-Fi supplicant and Raspberry Pi boot hooks.
systemctl enable networking
systemctl disable wpa_supplicant || true
systemctl mask wpa_supplicant.service
systemctl disable sshswitch.service regenerate_ssh_host_keys.service || true
systemctl mask sshswitch.service regenerate_ssh_host_keys.service
# Make sure no stale enablement symlinks survive.
rm -f /etc/systemd/system/multi-user.target.wants/sshswitch.service \
      /etc/systemd/system/multi-user.target.wants/regenerate_ssh_host_keys.service \
      /etc/systemd/system/multi-user.target.wants/wpa_supplicant.service \
      /etc/systemd/system/dbus-fi.w1.wpa_supplicant1.service

# Remove RPi default user and stale SSH user keys.
# No pkill: the chroot shares the host PID namespace, so uid 1000 could belong
# to a host user even though /etc/passwd inside the chroot says 'pi'.
if id pi >/dev/null 2>&1; then
    userdel -r pi 2>/dev/null || userdel -f -r pi || true
fi
if getent group pi >/dev/null 2>&1; then
    groupdel pi || true
fi
rm -rf /home/pi /root/.ssh
rm -f /etc/sudoers.d/010_pi-nopasswd
for f in /etc/subuid /etc/subgid; do
    [ -f "$f" ] && sed -i '/^pi:/d' "$f" || true
done
EOS

    if [[ "$ROOT_SSH_MODE" == "1" ]]; then
        configure_root_ssh_early
    else
        lock_down_ssh_and_root_early
    fi
}

install_eblocker_packages() {
    log "adding temporary local file APT repository with arm64/all eBlockers packages"
    mkdir -p "$ROOT/mnt/eblocker-local-repo"
    track_mount "$ROOT/mnt/eblocker-local-repo" --bind "$LOCAL_REPO_DIR"
    cat > "$ROOT/etc/apt/sources.list.d/eblocker-local.list" <<'EOF'
# Temporary build-time local file repository (removed before finalization).
deb [trusted=yes] file:/mnt/eblocker-local-repo ./
EOF
    chmod 0644 "$ROOT/etc/apt/sources.list.d/eblocker-local.list"
    rm -rf "$ROOT/var/lib/apt/lists"/*
    chroot_run apt-get update -o Acquire::Retries=3 \
        -o Acquire::http::Timeout=30 -o Acquire::https::Timeout=30

    # Start a temporary Redis server for eblocker-lists' postinst
    # ("redis-cli set lists-version ..."), which otherwise fails in a chroot
    # where systemd has not started redis-server.
    if command -v ss >/dev/null 2>&1 && ss -ltn 2>/dev/null | grep -qE '[:.]6379[[:space:]]'; then
        die "TCP port 6379 is already in use on the build host; cannot start the chroot Redis for package postinst"
    fi
    log "starting temporary Redis server inside chroot for package postinst"
    mkdir -p "$ROOT/run/redis" "$ROOT/var/lib/redis" "$ROOT/var/log/redis"
    chown redis:redis "$ROOT/run/redis" "$ROOT/var/lib/redis" "$ROOT/var/log/redis" 2>/dev/null || true
    # Redis 7.0 on arm64 refuses to start under qemu-user because its
    # ARM64-COW-BUG kernel heuristic misfires on the emulated uname.
    # ignore-warnings only affects this temporary build instance.
    chroot_run redis-server /etc/redis/redis.conf --daemonize yes --supervised no \
        --bind 127.0.0.1 --port 6379 --save '' --appendonly no --dir /var/lib/redis \
        --pidfile /run/redis/redis-server.pid --logfile /run/redis/redis-server.log \
        --ignore-warnings ARM64-COW-BUG
    REDIS_STARTED=1
    local i
    for i in $(seq 1 60); do
        if chroot_run redis-cli -h 127.0.0.1 -p 6379 ping 2>/dev/null | grep -q PONG; then
            break
        fi
        sleep 0.5
    done
    chroot_run redis-cli -h 127.0.0.1 -p 6379 ping 2>/dev/null | grep -q PONG \
        || { tail -50 "$ROOT/run/redis/redis-server.log" >&2 2>/dev/null || true; die "temporary chroot Redis server did not start"; }

    log "installing Debian security backports (including OpenSSH in root SSH mode) from local repository"
    local -a backport_specs=()
    local pkg actual_backport_ver
    for pkg in "${BACKPORT_PACKAGES[@]}"; do
        backport_specs+=("$pkg=${SELECTED_VER[$pkg]}")
    done
    chroot_run apt-get install -y --no-install-recommends \
        -o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold \
        "${backport_specs[@]}"

    log "installing eBlockers packages (arm64 + all) from local repository"
    chroot_run apt-get install -y --no-install-recommends \
        -o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold \
        "${EBLOCKER_PACKAGES[@]}"

    for pkg in "${BACKPORT_PACKAGES[@]}"; do
        actual_backport_ver="$(chroot_run dpkg-query -W -f='${Version}' "$pkg")"
        [[ "$actual_backport_ver" == "${SELECTED_VER[$pkg]}" ]] \
            || die "$pkg backport version mismatch: installed $actual_backport_ver, expected ${SELECTED_VER[$pkg]}"
    done

    # Verify that postinst keystore migration and tor instance creation worked.
    [[ -s "$ROOT/opt/eblocker-icap/keys/keystore-secrets.properties" ]] \
        || die "keystore secrets were not generated by eblocker-icapserver postinst (keytool/qemu problem?)"
    [[ -s "$ROOT/opt/eblocker-icap/keys/ssl/registration-truststore.jks" ]] \
        || die "registration truststore was not generated by keystore migration"
    [[ -L "$ROOT/etc/tor/instances/eblocker/torrc" ]] || die "tor-instance-create did not create /etc/tor/instances/eblocker/torrc"
    chroot_run id -nG icapd | grep -qw _tor-eblocker \
        || die "icapd is not a member of _tor-eblocker"
    chroot_run id -nG certvalidatord | grep -qw proxy || die "certvalidatord is not a member of proxy"
    chroot_run id -nG icapd | grep -qw proxy || die "icapd is not a member of proxy"
    chroot_run id -nG icapd | grep -qw redis || die "icapd is not a member of redis"

    # The Architecture: all eblocker-icapserver package embeds static
    # eblocker-tls-forwarder and eblocker-quic-proxy binaries for amd64 and
    # arm64 plus architecture dispatchers. Verify the arm64 payload and service
    # units are present.
    for forwarder_file in \
        /opt/eblocker-icap/bin/eblocker-tls-forwarder \
        /opt/eblocker-icap/bin/eblocker-tls-forwarder-amd64 \
        /opt/eblocker-icap/bin/eblocker-tls-forwarder-arm64 \
        /opt/eblocker-icap/bin/eblocker-quic-proxy \
        /opt/eblocker-icap/bin/eblocker-quic-proxy-amd64 \
        /opt/eblocker-icap/bin/eblocker-quic-proxy-arm64; do
        [[ -x "$ROOT$forwarder_file" ]] || die "missing executable $forwarder_file in arm64 image"
    done
    assert_file "$ROOT/lib/systemd/system/eblocker-tls-forwarder.service" "TLS forwarder systemd unit"
    grep -Fxq 'Before=squid.service' "$ROOT/lib/systemd/system/eblocker-tls-forwarder.service" \
        || die "eblocker-tls-forwarder.service is not ordered before squid.service"
    grep -Fxq 'ExecStart=/opt/eblocker-icap/bin/eblocker-tls-forwarder -listen 127.0.0.1:3129 -fingerprint chrome' \
        "$ROOT/lib/systemd/system/eblocker-tls-forwarder.service" \
        || die "eblocker-tls-forwarder.service ExecStart mismatch"
    tls_help="$(chroot_run /opt/eblocker-icap/bin/eblocker-tls-forwarder -h 2>&1 || true)"
    grep -q 'Usage of' <<< "$tls_help" \
        || die "arm64 eblocker-tls-forwarder did not execute under qemu-user: $tls_help"
    assert_file "$ROOT/lib/systemd/system/eblocker-quic-proxy.service" "QUIC proxy systemd unit"
    grep -Fxq 'After=icapserver.service' "$ROOT/lib/systemd/system/eblocker-quic-proxy.service" \
        || die "eblocker-quic-proxy.service is not ordered after icapserver.service"
    grep -Fxq 'ConditionPathExists=/opt/eblocker-icap/keys/ssl/eblocker.cert' "$ROOT/lib/systemd/system/eblocker-quic-proxy.service" \
        || die "eblocker-quic-proxy.service CA certificate condition missing"
    grep -Fxq 'ConditionPathExists=/opt/eblocker-icap/keys/ssl/eblocker.key' "$ROOT/lib/systemd/system/eblocker-quic-proxy.service" \
        || die "eblocker-quic-proxy.service CA key condition missing"
    grep -Fxq 'ExecStart=/opt/eblocker-icap/bin/eblocker-quic-proxy -listen :3140 -icap 127.0.0.1:1344 -ca-cert /opt/eblocker-icap/keys/ssl/eblocker.cert -ca-key /opt/eblocker-icap/keys/ssl/eblocker.key' \
        "$ROOT/lib/systemd/system/eblocker-quic-proxy.service" \
        || die "eblocker-quic-proxy.service ExecStart mismatch"
    assert_file "$ROOT/lib/systemd/system/eblocker-quic-proxy.path" "QUIC proxy CA path unit"
    grep -Fxq 'PathChanged=/opt/eblocker-icap/keys/ssl/eblocker.cert' "$ROOT/lib/systemd/system/eblocker-quic-proxy.path" \
        || die "eblocker-quic-proxy.path CA certificate watch missing"
    grep -Fxq 'PathChanged=/opt/eblocker-icap/keys/ssl/eblocker.key' "$ROOT/lib/systemd/system/eblocker-quic-proxy.path" \
        || die "eblocker-quic-proxy.path CA key watch missing"
    grep -Fxq 'Unit=eblocker-quic-proxy.service' "$ROOT/lib/systemd/system/eblocker-quic-proxy.path" \
        || die "eblocker-quic-proxy.path Unit target mismatch"

    # eblocker-coredns 0.9-13 validates DNSSEC through the local Unbound
    # validator. The image installs packages with --no-install-recommends, so
    # verify the declared runtime dependencies and packaged Unbound config.
    for dep in unbound unbound-anchor dns-root-data; do
        chroot_run dpkg-query -W -f='${Status}' "$dep" 2>/dev/null | grep -q 'install ok installed' \
            || die "missing eblocker-coredns DNSSEC dependency: $dep"
    done
    assert_file "$ROOT/etc/unbound/unbound.conf.d/eblocker-dnssec.conf" "CoreDNS DNSSEC Unbound config"
    grep -Fq 'interface: 127.0.0.1@5354' "$ROOT/etc/unbound/unbound.conf.d/eblocker-dnssec.conf" \
        || die "eblocker-dnssec.conf does not define the loopback DNSSEC validator on 127.0.0.1@5354"

    local lists_version redis_version lists_ts
    lists_version="$(chroot_run dpkg-query -W -f='${Version}' eblocker-lists)"
    echo "$lists_version" | grep -Eq "$EXPECTED_LISTS_PATTERN" || die "unexpected eblocker-lists version: $lists_version"
    redis_version="$(chroot_run redis-cli -h 127.0.0.1 -p 6379 GET lists-version | tr -d '\r')"
    lists_ts="${lists_version##*+}"
    log "eblocker-lists version: $lists_version, Redis lists-version: $redis_version"
    [[ "$redis_version" == "$lists_ts" ]] || die "Redis lists-version ($redis_version) does not match package version timestamp ($lists_ts)"

    # eblocker-lists does not ship the daily-news placeholder; keep it empty.
    mkdir -p "$ROOT/opt/eblocker-lists/news"
    printf '[]\n' > "$ROOT/opt/eblocker-lists/news/daily-news.json"
    chown -R root:root "$ROOT/opt/eblocker-lists/news" 2>/dev/null || true
    chmod 0755 "$ROOT/opt/eblocker-lists/news"
    chmod 0644 "$ROOT/opt/eblocker-lists/news/daily-news.json"

    # Remove the temporary local source and unmount the local repository.
    rm -f "$ROOT/etc/apt/sources.list.d/eblocker-local.list"
    unmount_one "$ROOT/mnt/eblocker-local-repo"

    # Temporary Redis is no longer needed; factory reset must see an empty DB.
    stop_redis
}

apply_appliance_configuration() {
    log "applying final eBlockers appliance configuration, final APT source and boot config"
    local version
    version="$(chroot_run dpkg-query -W -f='${Version}' eblocker-icapserver)"
    [[ "$version" =~ $EXPECTED_VERSION_PATTERN ]] || die "unexpected eblocker-icapserver version: $version"
    if [[ -n "$EXPECTED_VERSION" && "$version" != "$EXPECTED_VERSION" ]]; then
        die "version mismatch: installed $version, expected $EXPECTED_VERSION"
    fi
    log "installed eBlockers version: $version"

    # Final APT source: local LAN APT repository over HTTPS.
    install -d -m 0755 "$ROOT/etc/apt/keyrings"
    install -m 0644 "$KEYRING_FILE" "$ROOT/etc/apt/keyrings/eblocker-apt.gpg"
    cat > "$ROOT/etc/apt/sources.list.d/eblocker-apt.list" <<EOF
# eBlocker package repository from the local LAN APT server (HTTPS).
# The local APT LAN CA is installed in the system trust store.
deb [signed-by=/etc/apt/keyrings/eblocker-apt.gpg] $FINAL_APT_URL stable main
EOF
    chmod 0644 "$ROOT/etc/apt/sources.list.d/eblocker-apt.list"
    chmod 0644 "$ROOT/etc/apt/keyrings/eblocker-apt.gpg"

    # Hostname / hosts.
    printf 'eblocker\n' > "$ROOT/etc/hostname"
    chmod 0644 "$ROOT/etc/hostname"
    cat > "$ROOT/etc/hosts" <<'HOSTS'
127.0.0.1 localhost
127.0.1.1 eblocker

# The following lines are desirable for IPv6 capable hosts
::1     localhost ip6-localhost ip6-loopback
ff02::1 ip6-allnodes
ff02::2 ip6-allrouters
HOSTS
    chmod 0644 "$ROOT/etc/hosts"
    # hostnamectl is a no-op/failure in a chroot without systemd; ignore it.
    chroot_run hostnamectl set-hostname eblocker >/dev/null 2>&1 || true

    write_issue_file "$version"

    # Permanent ifupdown configuration (factory_reset writes the same in the end).
    cat > "$ROOT/etc/network/interfaces" <<'IFACES'
# Initial network configuration provided by eBlocker

auto lo
iface lo inet loopback

auto eth0
allow-hotplug eth0
iface eth0 inet dhcp

auto eth0:0
allow-hotplug eth0:0
iface eth0:0 inet static
	address 169.254.94.109
	netmask 255.255.0.0

auto eth0:1
allow-hotplug eth0:1
iface eth0:1 inet static
	address 169.254.7.53
	netmask 255.255.0.0
IFACES
    chmod 0644 "$ROOT/etc/network/interfaces"

    rm -f "$ROOT/etc/resolv.conf"
    printf 'nameserver 127.0.0.1\n' > "$ROOT/etc/resolv.conf"
    chmod 0644 "$ROOT/etc/resolv.conf"

    # USB Ethernet -> eth0 boot mapping script and service.
    install -d -m 0755 "$ROOT/usr/lib/eblocker"
    install -m 0755 "$SCRIPT_DIR/eblocker-usb-ethernet" "$ROOT/usr/lib/eblocker/eblocker-usb-ethernet"
    # First-boot root partition/filesystem expansion script and service.
    install -m 0755 "$SCRIPT_DIR/eblocker-expand-root" "$ROOT/usr/lib/eblocker/eblocker-expand-root"
    install -m 0644 "$SCRIPT_DIR/eblocker-expand-root.service" "$ROOT/etc/systemd/system/eblocker-expand-root.service"
    cat > "$ROOT/etc/systemd/system/eblocker-usb-ethernet.service" <<'UNIT'
[Unit]
Description=Assign USB Ethernet adapter to eBlocker interface eth0
After=local-fs.target systemd-udevd.service
Wants=systemd-udevd.service
Before=networking.service icapserver.service eblocker-coredns.service squid.service certvalidator.service

[Service]
Type=oneshot
RemainAfterExit=yes
ExecStart=/usr/lib/eblocker/eblocker-usb-ethernet

[Install]
WantedBy=multi-user.target
UNIT
    chmod 0644 "$ROOT/etc/systemd/system/eblocker-usb-ethernet.service"

    # First-boot keystore unit and lists-version sync unit/script.
    cat > "$ROOT/etc/systemd/system/eblocker-firstboot-keystore.service" <<'UNIT'
[Unit]
Description=eBlocker first-boot keystore secret initialization
ConditionPathExists=!/opt/eblocker-icap/keys/keystore-secrets.properties
After=local-fs.target
Before=icapserver.service certvalidator.service eblocker-quic-proxy.service

[Service]
Type=oneshot
ExecStart=/opt/eblocker-icap/scripts/migrate-keystore-secrets
RemainAfterExit=yes

[Install]
WantedBy=multi-user.target
UNIT
    chmod 0644 "$ROOT/etc/systemd/system/eblocker-firstboot-keystore.service"

    if [[ "$ROOT_SSH_MODE" == "1" ]]; then
        cat > "$ROOT/etc/systemd/system/eblocker-firstboot-sshkeys.service" <<'UNIT'
[Unit]
Description=eBlocker first-boot SSH host key generation
ConditionPathExists=!/etc/ssh/ssh_host_ed25519_key
After=local-fs.target
Before=ssh.service ssh.socket

[Service]
Type=oneshot
ExecStart=/usr/bin/ssh-keygen -A
RemainAfterExit=yes

[Install]
WantedBy=multi-user.target
UNIT
        chmod 0644 "$ROOT/etc/systemd/system/eblocker-firstboot-sshkeys.service"
    fi

    cat > "$ROOT/opt/eblocker-icap/scripts/sync-lists-version" <<'SYNC'
#!/bin/sh
v="$(dpkg-query -W -f='${Version}' eblocker-lists 2>/dev/null || true)"
ts="$(printf '%s\n' "$v" | sed -n 's/.*+\([0-9]\{14\}\)$/\1/p')"
if [ -n "$ts" ]; then
    redis-cli set lists-version "$ts" >/dev/null 2>&1 || true
fi
exit 0
SYNC
    chmod 0755 "$ROOT/opt/eblocker-icap/scripts/sync-lists-version"
    cat > "$ROOT/etc/systemd/system/eblocker-lists-version.service" <<'UNIT'
[Unit]
Description=Sync installed eBlocker lists version to Redis
After=redis-server.service
Before=icapserver.service
Wants=redis-server.service

[Service]
Type=oneshot
ExecStart=/opt/eblocker-icap/scripts/sync-lists-version
RemainAfterExit=yes

[Install]
WantedBy=multi-user.target
UNIT
    chmod 0644 "$ROOT/etc/systemd/system/eblocker-lists-version.service"

    # Re-assert service enablement and disabled DHCP server.
    run_chroot_script 02-services <<'EOS'
systemctl daemon-reload
systemctl enable networking redis-server unbound icapserver certvalidator squid eblocker-coredns \
    eblocker-tls-forwarder eblocker-quic-proxy eblocker-quic-proxy.path arpread arpwrite eblocker-reset eblocker-network-config-import \
    eblocker-firstboot-keystore.service eblocker-lists-version.service \
    eblocker-usb-ethernet.service eblocker-expand-root.service
systemctl disable --now isc-dhcp-server >/dev/null 2>&1 || true
systemctl mask sshswitch.service regenerate_ssh_host_keys.service wpa_supplicant.service >/dev/null 2>&1 || true
rm -f /etc/systemd/system/multi-user.target.wants/sshswitch.service \
      /etc/systemd/system/multi-user.target.wants/regenerate_ssh_host_keys.service \
      /etc/systemd/system/multi-user.target.wants/wpa_supplicant.service \
      /etc/systemd/system/multi-user.target.wants/isc-dhcp-server.service \
      /etc/systemd/system/dbus-fi.w1.wpa_supplicant1.service
EOS

    if [[ "$ROOT_SSH_MODE" == "1" ]]; then
        run_chroot_script 02b-root-ssh-services <<'EOS'
systemctl daemon-reload
systemctl unmask ssh.service >/dev/null 2>&1 || true
systemctl disable ssh.socket >/dev/null 2>&1 || true
rm -f /etc/systemd/system/sockets.target.wants/ssh.socket \
      /etc/systemd/system/ssh.socket.wants/ssh.service
systemctl enable ssh.service eblocker-firstboot-sshkeys.service
EOS
    fi

    # Verify package list data and architecture/version facts.
    verify_installed_packages_in_chroot "$version"

    # Optional final HTTPS APT verification / base upgrade.
    final_apt_update_and_optional_upgrade "$version"
}

write_issue_file() {
    local version="$1"
    if [[ "$ROOT_SSH_MODE" == "1" ]]; then
        printf 'eBlocker OS %s\n\nSettings: http://\\4{eth0}:3000/\n          https://\\4{eth0}:3443/\n\nSSH root login is enabled (password authentication). Change the root password after login.\n' "$version" > "$ROOT/etc/issue"
    else
        printf 'eBlocker OS %s\n\nSettings: http://\\4{eth0}:3000/\n          https://\\4{eth0}:3443/\n\nConsole login is locked; SSH is disabled. Use the Web UI.\n' "$version" > "$ROOT/etc/issue"
    fi
    chmod 0644 "$ROOT/etc/issue"
}

verify_installed_packages_in_chroot() {
    local version="$1"
    log "verifying installed package versions, architectures and eblocker-lists data"
    [[ "$(chroot_run dpkg-query -W -f='${Architecture}' eblocker-coredns)" == "arm64" ]] || die "eblocker-coredns is not arm64"
    [[ "$(chroot_run dpkg-query -W -f='${Architecture}' eblocker-network-tools)" == "arm64" ]] || die "eblocker-network-tools is not arm64"
    [[ "$(chroot_run dpkg-query -W -f='${Architecture}' eblocker-squid)" == "arm64" ]] || die "eblocker-squid is not arm64"
    for pkg in eblocker-baseconfig eblocker-ui eblocker-certificate-validator eblocker-squid-common; do
        [[ "$(chroot_run dpkg-query -W -f='${Architecture}' "$pkg")" == "all" ]] || die "$pkg is not Architecture: all"
    done
    [[ "$(chroot_run dpkg-query -W -f='${Version}' eblocker-icapserver)" == "$version" ]] || die "installed eblocker-icapserver version changed unexpectedly"
    local pkg actual
    for pkg in "${BACKPORT_PACKAGES[@]}"; do
        actual="$(chroot_run dpkg-query -W -f='${Version}' "$pkg")"
        [[ "$actual" == "${SELECTED_VER[$pkg]}" ]] || die "installed backport $pkg version changed unexpectedly: $actual != ${SELECTED_VER[$pkg]}"
        [[ "$(chroot_run dpkg-query -W -f='${Architecture}' "$pkg")" == "${SELECTED_ARCH[$pkg]}" ]] || die "installed backport $pkg architecture changed unexpectedly"
    done
    if chroot_run dpkg-query -W -f='${Architecture}\n' 'eblocker-*' 2>/dev/null | grep -qx 'amd64'; then
        die "an amd64 eBlockers package is installed in the arm64 image"
    fi

    run_chroot_script 03-verify-lists <<'EOS'
for f in easylist.txt easylistgermany.txt easyprivacy.txt easylist-cookie.txt ddgtr.txt \
         tracking-redirect.txt eblocker-filter.txt ubofilters.txt; do
    test -s "/opt/eblocker-icap/conf/easylist/$f" || { echo "missing/empty list: $f" >&2; exit 1; }
done
for f in appModules.json parentalcontrol-search-engines.json parentalcontrol-filter.json \
         malware-urls.json malware-ip-ports.json malware-ip6-ports.json intermediate.pem; do
    test -s "/opt/eblocker-lists/lists/$f" || { echo "missing/empty list metadata: $f" >&2; exit 1; }
done
test -n "$(find /opt/eblocker-lists/lists/squidblacklist.org -maxdepth 1 -name '*.filter' -size +0c -print -quit)"
test -n "$(find /opt/eblocker-lists/lists/squidblacklist.org -maxdepth 1 -name '*.bloom' -size +0c -print -quit)"
test -d /opt/eblocker-lists/lists-source && test -s /opt/eblocker-lists/lists-source/easylist.txt_src
test -n "$(find /opt/eblocker-lists/scriptlets -maxdepth 1 -name '*.js' -print -quit 2>/dev/null)"
test "$(cat /opt/eblocker-lists/news/daily-news.json)" = "[]"
test -x /opt/eblocker-icap/scripts/factory_reset
test -x /opt/eblocker-icap/scripts/migrate-keystore-secrets
test -x /opt/eblocker-icap/scripts/sync-lists-version
test -s /etc/iptables/rules.v4
grep -q 'eth0' /etc/iptables/rules.v4
EOS
}

final_apt_update_and_optional_upgrade() {
    local version="$1"
    if [[ "$VERIFY_FINAL_APT" == "1" ]]; then
        log "verifying final HTTPS eBlockers APT source and Debian/RPi repositories (apt-get update)"
        # Start with fresh lists so no temporary local-repo index can be used.
        rm -rf "$ROOT/var/lib/apt/lists"/*
        mkdir -p "$ROOT/var/lib/apt/lists/partial"
        if ! chroot_run apt-get update -o Acquire::Retries=3 \
                -o Acquire::http::Timeout=30 -o Acquire::https::Timeout=30; then
            die "apt-get update against final repositories failed (is arm64 already published in $FINAL_APT_URL?)"
        fi
        run_chroot_script 04-apt-policy <<'EOS'
apt-cache policy eblocker-ui | sed -n '1,12p'
EOS
        if [[ "$APT_UPGRADE" != "none" ]]; then
            log "upgrading base OS packages (mode: $APT_UPGRADE); eBlockers packages are held to the validated version"
            local hold_args=()
            local pkg
            for pkg in "${EBLOCKER_PACKAGES[@]}" "${BACKPORT_PACKAGES[@]}"; do
                hold_args+=("$pkg")
            done
            chroot_run apt-mark hold "${hold_args[@]}" >/dev/null
            local upgrade_args=(-y -o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold)
            if [[ "$APT_UPGRADE" == "dist-upgrade" ]]; then
                chroot_run apt-get "${upgrade_args[@]}" dist-upgrade
            else
                chroot_run apt-get "${upgrade_args[@]}" upgrade
            fi
            chroot_run apt-mark unhold "${hold_args[@]}" >/dev/null
            log "installed eBlockers version after base upgrade: $(chroot_run dpkg-query -W -f='${Version}' eblocker-icapserver)"
            [[ "$(chroot_run dpkg-query -W -f='${Version}' eblocker-icapserver)" == "$version" ]] \
                || die "eBlockers version changed during base upgrade"
        else
            log "base OS upgrade disabled (EBLOCKER_RPI_APT_UPGRADE=none); pending upgrades: $(chroot_run apt-get -s upgrade 2>/dev/null | grep -c '^Inst ' || true)"
        fi
    else
        log "skipping final APT repository verification (EBLOCKER_RPI_VERIFY_FINAL_APT=0); final source list/keyring/CA are still installed"
    fi
    chroot_run apt-get check
    local audit
    audit="$(chroot_run dpkg --audit 2>&1 || true)"
    [[ -z "$audit" ]] || die "dpkg --audit reports problems: $audit"
}

run_finalization() {
    log "writing and running offline finalization (cleanup, lockdown, factory reset with safe poweroff wrapper)"
    local version
    version="$(chroot_run dpkg-query -W -f='${Version}' eblocker-icapserver)"
    # Build-only mode marker for the chroot finalization script (0/1; not secret).
    printf '%s\n' "$ROOT_SSH_MODE" > "$ROOT/run/eblocker-chroot-bin/root-ssh-mode"
    chmod 0644 "$ROOT/run/eblocker-chroot-bin/root-ssh-mode"
    # Keep us from ever accidentally altering the host's power state: the
    # poweroff/reboot/halt/shutdown wrappers are first in PATH inside the chroot.
    cat > "$ROOT/run/eblocker-chroot-bin/finalize.sh" <<'EOS'
#!/bin/bash
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive

ROOT_SSH_MODE="0"
if [ -r /run/eblocker-chroot-bin/root-ssh-mode ]; then
    ROOT_SSH_MODE="$(cat /run/eblocker-chroot-bin/root-ssh-mode)"
fi

echo "=== eBlocker RPi image finalization start ==="

# Restore /etc/issue in case a base package upgrade touched it.
VERSION="$(dpkg-query -W -f='${Version}' eblocker-icapserver)"
if [ "$ROOT_SSH_MODE" = "1" ]; then
    printf 'eBlocker OS %s\n\nSettings: http://\\4{eth0}:3000/\n          https://\\4{eth0}:3443/\n\nSSH root login is enabled (password authentication). Change the root password after login.\n' "$VERSION" > /etc/issue
else
    printf 'eBlocker OS %s\n\nSettings: http://\\4{eth0}:3000/\n          https://\\4{eth0}:3443/\n\nConsole login is locked; SSH is disabled. Use the Web UI.\n' "$VERSION" > /etc/issue
fi
chmod 0644 /etc/issue

# Hide per-install keystore secrets and regenerable keys; first boot recreates them.
rm -f /opt/eblocker-icap/keys/keystore-secrets.properties
rm -f /opt/eblocker-icap/keys/jwt-signing.key
find /opt/eblocker-icap/keys/ssl -mindepth 1 -delete 2>/dev/null || true
find /opt/eblocker-icap/keys/mobile -mindepth 1 -delete 2>/dev/null || true

# Ensure first-boot keystore, lists-version, root auto-expand and USB Ethernet services are enabled.
systemctl daemon-reload
systemctl enable eblocker-firstboot-keystore.service eblocker-lists-version.service networking \
    unbound icapserver certvalidator squid eblocker-coredns eblocker-tls-forwarder eblocker-quic-proxy eblocker-quic-proxy.path arpread arpwrite eblocker-reset \
    eblocker-network-config-import redis-server eblocker-usb-ethernet.service eblocker-expand-root.service
systemctl disable --now isc-dhcp-server >/dev/null 2>&1 || true

if [ "$ROOT_SSH_MODE" = "1" ]; then
    # Root SSH mode: keep openssh-server, sshd config and root account active;
    # generate host keys on first boot and run ssh.service (not ssh.socket).
    if dpkg-query -W -f='${Status}' userconf-pi 2>/dev/null | grep -q 'install ok installed'; then
        apt-get purge -y userconf-pi || true
    fi
    systemctl unmask ssh.service >/dev/null 2>&1 || true
    systemctl disable ssh.socket >/dev/null 2>&1 || true
    rm -f /etc/systemd/system/sockets.target.wants/ssh.socket \
          /etc/systemd/system/ssh.socket.wants/ssh.service
    systemctl enable eblocker-firstboot-sshkeys.service ssh.service
    systemctl mask sshswitch.service regenerate_ssh_host_keys.service >/dev/null 2>&1 || true
    rm -f /etc/systemd/system/multi-user.target.wants/sshswitch.service \
          /etc/systemd/system/multi-user.target.wants/regenerate_ssh_host_keys.service
    rm -f /etc/ssh/ssh_host_* /etc/ssh/ssh_host_*.pub
    rm -rf /root/.ssh
else
    # Default mode: OpenSSH stays installed (eblocker-baseconfig depends on
    # openssh-server) but disabled, with no host keys, no authorized keys and
    # locked root, consistent with the VM image. ssh.service/ssh.socket are
    # disabled but not masked so Developer Mode can enable them on demand.
    for pkg in userconf-pi; do
        if dpkg-query -W -f='${Status}' "$pkg" 2>/dev/null | grep -q 'install ok installed'; then
            apt-get purge -y "$pkg" || true
        fi
    done
    systemctl disable ssh.service ssh.socket sshswitch.service regenerate_ssh_host_keys.service 2>/dev/null || true
    rm -f /etc/systemd/system/multi-user.target.wants/ssh.service \
          /etc/systemd/system/sockets.target.wants/ssh.socket \
          /etc/systemd/system/ssh.socket.wants/ssh.service \
          /etc/systemd/system/multi-user.target.wants/sshswitch.service \
          /etc/systemd/system/multi-user.target.wants/regenerate_ssh_host_keys.service
    systemctl mask sshswitch.service regenerate_ssh_host_keys.service >/dev/null 2>&1 || true
    rm -rf /root/.ssh /var/lib/openssh
    rm -f /etc/ssh/ssh_host_* /etc/ssh/ssh_host_*.pub \
          /etc/ssh/sshd_config.d/10-eblocker-root.conf \
          /etc/ssh/sshd_config.d/10-eblocker-developer.conf \
          /etc/ssh/sshd_config.d/50-cloud-init.conf
    passwd -l root >/dev/null 2>&1 || true
    usermod -L root >/dev/null 2>&1 || true
fi

# Remove RPi default user/home and stale sudoers file in both modes.
if id pi >/dev/null 2>&1; then userdel -r pi 2>/dev/null || userdel -f -r pi || true; fi
if getent group pi >/dev/null 2>&1; then groupdel pi || true; fi
rm -rf /home/pi
rm -f /etc/sudoers.d/010_pi-nopasswd

# ifupdown eth0 configuration (also rewritten by factory_reset below).
systemctl disable wpa_supplicant >/dev/null 2>&1 || true
systemctl mask wpa_supplicant.service >/dev/null 2>&1 || true
rm -f /etc/systemd/system/multi-user.target.wants/wpa_supplicant.service \
      /etc/systemd/system/dbus-fi.w1.wpa_supplicant1.service
rm -rf /etc/NetworkManager /etc/netplan /etc/cloud /var/lib/cloud
rm -f /etc/resolv.conf
printf 'nameserver 127.0.0.1\n' > /etc/resolv.conf
chmod 0644 /etc/resolv.conf

# Empty machine-id -> systemd generates a unique one on first boot.
truncate -s 0 /etc/machine-id
if [ -d /var/lib/dbus ]; then
    ln -sf /etc/machine-id /var/lib/dbus/machine-id
fi

# Clean history, logs and package caches.
rm -f /root/.bash_history /home/*/.bash_history /root/.python_history /root/.wget-hsts 2>/dev/null || true
rm -rf /root/.gnupg /tmp/* /tmp/.[!.]* /var/tmp/* /var/tmp/.[!.]* 2>/dev/null || true
apt-get clean >/dev/null 2>&1 || true
rm -rf /var/lib/apt/lists/* /var/cache/apt/archives/*.deb /var/cache/apt/archives/partial/* \
       /var/cache/apt/pkgcache.bin /var/cache/apt/srcpkgcache.bin
rm -rf /var/log/journal/* /run/log/journal/* 2>/dev/null || true
find /var/log -type f -delete 2>/dev/null || true

echo "=== finalization pre-reset done ==="
EOS
    chroot_run /bin/bash -euo pipefail /run/eblocker-chroot-bin/finalize.sh

    # Run the real eBlockers factory_reset. It ends with `poweroff`; PATH
    # places /run/eblocker-chroot-bin/poweroff first and /usr/bin/systemctl is
    # wrapped too, so no host power action can ever happen.
    log "running eBlockers factory_reset inside chroot with poweroff wrapper"
    local reset_log="$BUILD_DIR/factory-reset.log"
    if ! chroot_run /bin/bash -x /opt/eblocker-icap/scripts/factory_reset > "$reset_log" 2>&1; then
        tail -80 "$reset_log" >&2 || true
        die "eBlockers factory_reset failed"
    fi
    if ! grep -q 'STARTING EBLOCKER FACTORY RESET' "$reset_log"; then
        tail -80 "$reset_log" >&2 || true
        die "factory reset start marker not found (path/console redirection problem)"
    fi
    if ! grep -q 'RESET DONE\. Shutting down' "$reset_log"; then
        tail -80 "$reset_log" >&2 || true
        die "factory reset completion marker not found"
    fi
    if [[ ! -f "$ROOT/run/eblocker-chroot-bin/power.log" ]] || ! grep -q '^chroot-noop: poweroff' "$ROOT/run/eblocker-chroot-bin/power.log"; then
        die "poweroff wrapper was not invoked by factory_reset"
    fi
    log "factory_reset completed and poweroff was safely intercepted"

    # Remove residual artifacts that factory_reset/journald/dhclient could leave.
    run_chroot_script 05-post-reset-cleanup <<'EOS'
set -e
# factory_reset calls 'apt-get clean' again, which recreates lock files in
# /var/lib/apt/lists; remove all APT lists/caches after the reset.
apt-get clean >/dev/null 2>&1 || true
rm -rf /var/lib/apt/lists/* /var/cache/apt/archives/*.deb /var/cache/apt/archives/partial/* \
       /var/cache/apt/pkgcache.bin /var/cache/apt/srcpkgcache.bin 2>/dev/null || true
find /var/log -type f -delete 2>/dev/null || true
rm -rf /var/log/journal/* /run/log/journal/* /run/log/* 2>/dev/null || true
rm -f /var/lib/dhcp/dhclient.eth0.leases /var/lib/dhcp/dhclient.leases /var/lib/dhcp/dhclient.*.leases \
      /var/lib/dhcp/dhcpd.leases /var/lib/dhcp/dhcpd.leases~ 2>/dev/null || true
rm -rf /root/.gnupg /tmp/* /tmp/.[!.]* /var/tmp/* /var/tmp/.[!.]* 2>/dev/null || true
rm -f /root/.bash_history /root/.python_history /root/.wget-hsts /home/*/.bash_history 2>/dev/null || true
rm -f /etc/resolv.conf
printf 'nameserver 127.0.0.1\n' > /etc/resolv.conf
chmod 0644 /etc/resolv.conf
rm -f /etc/apt/sources.list.d/eblocker-local.list
rm -f /usr/sbin/policy-rc.d
truncate -s 0 /etc/machine-id
if [ -d /var/lib/dbus ]; then ln -sf /etc/machine-id /var/lib/dbus/machine-id; fi
EOS

    if [[ "$ROOT_SSH_MODE" == "1" ]]; then
        log "setting root SSH password via chpasswd stdin (value not logged)"
        chroot_run usermod -U root >/dev/null 2>&1 || true
        chroot_run passwd -u root >/dev/null 2>&1 || true
        if ! printf 'root:%s\n' "$ROOT_SSH_PASSWORD" | chroot_run chpasswd >/dev/null 2>&1; then
            ROOT_SSH_PASSWORD=""
            die "failed to set root SSH password via chpasswd"
        fi
        ROOT_SSH_PASSWORD=""
        local root_hash
        root_hash="$(awk -F: '$1 == "root" { print $2 }' "$ROOT/etc/shadow")"
        case "$root_hash" in
            ''|'!'*|'*'*) die "root password hash is not active after finalization" ;;
        esac
        log "root SSH enabled (password set)"
    fi
}

# ---------------------------------------------------------------------------
# Verification and evidence
# ---------------------------------------------------------------------------

assert_file() {
    [[ -f "$1" ]] || die "verification failed: missing file $2"
}
assert_nonempty() {
    [[ -s "$1" ]] || die "verification failed: empty/missing file $2"
}
assert_absent() {
    [[ ! -e "$1" ]] || die "verification failed: unexpected file $2"
}
assert_symlink_target() {
    [[ -L "$1" && "$(readlink "$1")" == "$2" ]] || die "verification failed: $3 ($1 is not a symlink to $2)"
}

verify_final_image_tree() {
    local version="$1"
    local boot="$ROOT/boot/firmware"
    log "verifying finalized image contents"
    local report="$BUILD_DIR/verification.txt"
    : > "$report"
    {
        echo "eBlocker RPi image verification"
        echo "version: $version"
        echo "base image: $BASE_IMAGE"
        echo "base sha256: $BASE_SHA256_BEFORE"
        echo "root PARTUUID: $ROOT_PARTUUID"
    } >> "$report"

    # OS and architecture.
    grep -q '^VERSION_ID="12"' "$ROOT/etc/os-release" || die "final image is not Debian 12"
    grep -q '^VERSION_CODENAME=bookworm' "$ROOT/etc/os-release" || die "final image is not bookworm"
    local dpkg_arch
    dpkg_arch="$(chroot_run dpkg --print-architecture)"
    [[ "$dpkg_arch" == "arm64" ]] || die "final dpkg architecture is $dpkg_arch, not arm64"
    echo "dpkg architecture: $dpkg_arch" >> "$report"

    # eBlocker and Debian security backport packages and versions.
    local pkg arch ver
    for pkg in "${EBLOCKER_PACKAGES[@]}" "${BACKPORT_PACKAGES[@]}"; do
        ver="$(chroot_run dpkg-query -W -f='${Version}' "$pkg")"
        arch="$(chroot_run dpkg-query -W -f='${Architecture}' "$pkg")"
        chroot_run dpkg-query -W -f='${Status}' "$pkg" | grep -q 'install ok installed' || die "$pkg is not installed"
        [[ "$ver" == "${SELECTED_VER[$pkg]}" ]] || die "$pkg version changed: $ver != ${SELECTED_VER[$pkg]}"
        [[ "$arch" == "${SELECTED_ARCH[$pkg]}" ]] || die "$pkg architecture changed: $arch != ${SELECTED_ARCH[$pkg]}"
        printf 'package: %s %s %s\n' "$pkg" "$ver" "$arch" >> "$report"
    done
    [[ "$(chroot_run dpkg-query -W -f='${Version}' eblocker-icapserver)" == "$version" ]] || die "eblocker-icapserver version is not $version"
    if chroot_run dpkg-query -W -f='${Architecture}\n' 'eblocker-*' 2>/dev/null | grep -qx 'amd64'; then
        die "amd64 eBlockers package present in final image"
    fi

    # Hostname, issue, APT and trust store.
    [[ "$(cat "$ROOT/etc/hostname")" == "eblocker" ]] || die "unexpected /etc/hostname"
    grep -qE '^127\.0\.1\.1[[:space:]]+eblocker$' "$ROOT/etc/hosts" || die "/etc/hosts lacks eblocker entry"
    grep -q "eBlocker OS $version" "$ROOT/etc/issue" || die "/etc/issue version mismatch"
    local initramfs_conf="$ROOT/etc/initramfs-tools/update-initramfs.conf"
    assert_file "$initramfs_conf" "/etc/initramfs-tools/update-initramfs.conf"
    grep -qx 'update_initramfs=yes' "$initramfs_conf" \
        || die "update_initramfs is not set to yes in final image"
    if find "$ROOT/etc/initramfs-tools/conf.d" -mindepth 1 -print -quit 2>/dev/null | grep -q .; then
        die "unexpected files in /etc/initramfs-tools/conf.d"
    fi
    [[ ! -e "$ROOT/usr/local/sbin/update-initramfs" && ! -e "$ROOT/usr/local/bin/update-initramfs" ]] \
        || die "update-initramfs wrapper residue present"
    echo "initramfs: update_initramfs=yes, /etc/initramfs-tools/conf.d empty, no wrapper residue" >> "$report"
    grep -Fxq "deb [signed-by=/etc/apt/keyrings/eblocker-apt.gpg] $FINAL_APT_URL stable main" "$ROOT/etc/apt/sources.list.d/eblocker-apt.list" \
        || die "final eBlockers APT source list is wrong"
    [[ ! -e "$ROOT/etc/apt/sources.list.d/eblocker-local.list" ]] || die "temporary local APT source list still present"
    if grep -RIlE 'file:/mnt/eblocker-local-repo|10\.0\.2\.2|10\.0\.17\.83' "$ROOT/etc/apt" 2>/dev/null | grep -q .; then
        die "build-time/lab APT source remains in /etc/apt"
    fi
    local actual_fpr ca_line
    actual_fpr="$(gpg --homedir "$BUILD_DIR/gnupg" --batch --with-colons --show-keys "$ROOT/etc/apt/keyrings/eblocker-apt.gpg" 2>/dev/null \
        | awk -F: '$1 == "fpr" { print $10; exit }')"
    [[ "$actual_fpr" == "$EXPECTED_KEY_FPR" ]] || die "installed APT keyring fingerprint mismatch: $actual_fpr"
    cmp -s "$APT_LAN_CA" "$ROOT/usr/local/share/ca-certificates/eblocker-apt-lan-ca.crt" || die "local APT CA certificate missing/altered"
    ca_line="$(awk '!/^-----/ && NF { print; exit }' "$APT_LAN_CA")"
    grep -Fq "$ca_line" "$ROOT/etc/ssl/certs/ca-certificates.crt" || die "local APT CA not present in system trust bundle"
    echo "apt key fingerprint: $actual_fpr" >> "$report"

    # Network configuration.
    chroot_run dpkg-query -W -f='${Status}' ifupdown 2>/dev/null | grep -q 'install ok installed' || die "ifupdown is not installed"
    if chroot_run dpkg-query -W -f='${Status}' network-manager 2>/dev/null | grep -q 'install ok installed'; then
        die "network-manager is still installed"
    fi
    chroot_run dpkg-query -W -f='${Status}' dhcpcd5 2>/dev/null | grep -q 'install ok installed' && die "dhcpcd5 is installed"
    [[ -L "$ROOT/etc/systemd/network/99-default.link" && "$(readlink "$ROOT/etc/systemd/network/99-default.link")" == "/dev/null" ]] \
        || die "predictable interface naming is not disabled via 99-default.link"
    assert_file "$ROOT/etc/network/interfaces" "/etc/network/interfaces"
    for pat in '^auto eth0$' '^allow-hotplug eth0$' '^iface eth0 inet dhcp$' '^auto eth0:0$' 'address 169\.254\.94\.109' '^auto eth0:1$' 'address 169\.254\.7\.53'; do
        grep -qE "$pat" "$ROOT/etc/network/interfaces" || die "/etc/network/interfaces missing: $pat"
    done
    grep -q '^nameserver 127\.0\.0\.1$' "$ROOT/etc/resolv.conf" || die "/etc/resolv.conf not set to 127.0.0.1"
    [[ ! -e "$ROOT/etc/NetworkManager" ]] || die "/etc/NetworkManager still present"
    [[ -L "$ROOT/etc/systemd/system/wpa_supplicant.service" && "$(readlink "$ROOT/etc/systemd/system/wpa_supplicant.service")" == "/dev/null" ]] \
        || die "wpa_supplicant.service is not masked"
    [[ ! -e "$ROOT/etc/systemd/system/multi-user.target.wants/wpa_supplicant.service" ]] || die "wpa_supplicant still enabled"
    local net_enabled=0
    if find "$ROOT/etc/systemd/system" -maxdepth 2 -name 'networking.service' -type l -print -quit | grep -q .; then
        net_enabled=1
    fi
    if find "$ROOT/etc/rc"*.d -maxdepth 1 -name 'S*networking' -type l -print -quit 2>/dev/null | grep -q .; then
        net_enabled=1
    fi
    if [[ "$net_enabled" -ne 1 ]]; then
        # systemctl enable networking may only have created the rc links or unit symlink
        chroot_run systemctl is-enabled networking 2>/dev/null | grep -q '^enabled$' || die "networking.service is not enabled"
    fi

    # USB Ethernet: helper script, boot unit, firmware and kernel modules.
    assert_file "$ROOT/usr/lib/eblocker/eblocker-usb-ethernet" "USB Ethernet helper script"
    [[ -x "$ROOT/usr/lib/eblocker/eblocker-usb-ethernet" ]] || die "USB Ethernet helper script is not executable"
    cmp -s "$SCRIPT_DIR/eblocker-usb-ethernet" "$ROOT/usr/lib/eblocker/eblocker-usb-ethernet" || die "USB Ethernet helper script differs from repository source"
    local usb_unit="$ROOT/etc/systemd/system/eblocker-usb-ethernet.service"
    assert_file "$usb_unit" "USB Ethernet unit"
    for unit_line in \
        'Type=oneshot' 'RemainAfterExit=yes' \
        'ExecStart=/usr/lib/eblocker/eblocker-usb-ethernet' \
        'After=local-fs.target systemd-udevd.service' \
        'Wants=systemd-udevd.service' \
        'Before=networking.service icapserver.service eblocker-coredns.service squid.service certvalidator.service' \
        'WantedBy=multi-user.target'; do
        grep -Fxq "$unit_line" "$usb_unit" || die "USB Ethernet unit missing: $unit_line"
    done
    chroot_run dpkg-query -W -f='${Status}' firmware-realtek 2>/dev/null | grep -q 'install ok installed' || die "firmware-realtek is not installed"
    run_chroot_script 06-verify-usb-net <<'EOS'
set -e
test -s /lib/firmware/rtl_nic/rtl8153a-2.fw || { echo "missing firmware: rtl8153a-2.fw" >&2; exit 1; }
for m in r8152 cdc_ether cdc_ncm ax88179_178a asix rndis_host; do
    if ! find /lib/modules -type f \( -name "$m.ko" -o -name "$m.ko.*" \) -print -quit | grep -q .; then
        echo "missing USB Ethernet kernel module: $m" >&2
        exit 1
    fi
done
for d in /etc/modprobe.d /usr/lib/modprobe.d /lib/modprobe.d; do
    [ -d "$d" ] || continue
    if grep -RhsE '^[[:space:]]*blacklist[[:space:]]+(r8152|cdc_ether|cdc_ncm|ax88179_178a|asix|rndis_host|cdc_eem|cdc_subset|dm9601|mcs7830|rtl8150|aqc111)([[:space:]]|$)' "$d" >/dev/null; then
        echo "USB Ethernet module blacklist found in $d" >&2
        exit 1
    fi
done
EOS
    echo "usb ethernet: service enabled, firmware-realtek and USB net modules verified" >> "$report"

    # First-boot root partition/filesystem auto-expand script and unit.
    local expand_script="$ROOT/usr/lib/eblocker/eblocker-expand-root"
    local expand_unit="$ROOT/etc/systemd/system/eblocker-expand-root.service"
    assert_file "$expand_script" "root auto-expand script"
    [[ -x "$expand_script" ]] || die "root auto-expand script is not executable"
    cmp -s "$SCRIPT_DIR/eblocker-expand-root" "$expand_script" || die "root auto-expand script differs from repository source"
    assert_file "$expand_unit" "root auto-expand unit"
    cmp -s "$SCRIPT_DIR/eblocker-expand-root.service" "$expand_unit" || die "root auto-expand unit differs from repository source"
    for unit_line in \
        'Type=oneshot' 'RemainAfterExit=yes' \
        'ConditionPathExists=!/var/lib/eblocker/expand-root.done' \
        'ExecStart=/usr/lib/eblocker/eblocker-expand-root' \
        'After=local-fs.target systemd-remount-fs.service systemd-udevd.service' \
        'Before=eblocker-firstboot-keystore.service eblocker-usb-ethernet.service networking.service icapserver.service eblocker-coredns.service squid.service certvalidator.service multi-user.target' \
        'WantedBy=multi-user.target'; do
        grep -Fxq "$unit_line" "$expand_unit" || die "root auto-expand unit missing: $unit_line"
    done
    [[ ! -e "$ROOT/var/lib/eblocker/expand-root.done" ]] || die "root auto-expand marker is unexpectedly present in image"
    for tool in /usr/sbin/sfdisk /usr/bin/partx /usr/sbin/resize2fs /usr/sbin/blkid /usr/bin/findmnt; do
        [[ -x "$ROOT$tool" ]] || die "root auto-expand prerequisite missing in image: $tool"
    done
    echo "root auto-expand: first-boot service enabled, script/unit verified, marker absent" >> "$report"

    # Boot configuration and firmware partition.
    assert_file "$boot/cmdline.txt" "/boot/firmware/cmdline.txt"
    local cmdline lines
    lines="$(awk 'END { print NR }' "$boot/cmdline.txt")"
    [[ "$lines" -eq 1 ]] || die "cmdline.txt must be a single line"
    cmdline="$(tr -d '\r\n' < "$boot/cmdline.txt")"
    if grep -qE '(^|[[:space:]])init=' <<< "$cmdline"; then die "cmdline.txt still contains init= (firstboot hook)"; fi
    if grep -q 'firstboot' <<< "$cmdline"; then die "cmdline.txt still references firstboot"; fi
    grep -qE "(^|[[:space:]])root=PARTUUID=${ROOT_PARTUUID}([[:space:]]|$)" <<< "$cmdline" || die "cmdline.txt root PARTUUID mismatch (expected $ROOT_PARTUUID)"
    grep -qE '(^|[[:space:]])net\.ifnames=0([[:space:]]|$)' <<< "$cmdline" || die "cmdline.txt lacks net.ifnames=0"
    grep -qE "(^|[[:space:]])rootfstype=ext4([[:space:]]|$)" <<< "$cmdline" || die "cmdline.txt lacks rootfstype=ext4"
    grep -q 'arm_64bit=1' "$boot/config.txt" || die "config.txt does not enable arm_64bit=1"
    grep -q "PARTUUID=${ROOT_PARTUUID}" "$ROOT/etc/fstab" || die "/etc/fstab root PARTUUID mismatch"
    for f in bootcode.bin start4.elf fixup4.dat kernel8.img kernel_2712.img initramfs8 initramfs_2712; do
        assert_nonempty "$boot/$f" "/boot/firmware/$f"
    done
    if [[ ! -d "$boot/overlays" ]] || ! find "$boot/overlays" -maxdepth 1 -name '*.dtbo' -print -quit | grep -q .; then
        die "boot overlays missing"
    fi
    for f in firstrun.sh userconf userconf.txt custom.toml failed_userconf; do
        [[ ! -e "$boot/$f" ]] || die "unexpected Raspberry Pi Imager/first-boot file on boot partition: $f"
    done

    # SSH/root mode, cloud-init and build users.
    local root_hash root_entry r_name r_pw r_uid r_gid r_gecos r_home r_shell cfg sshd_effective
    if [[ "$ROOT_SSH_MODE" == "1" ]]; then
        # Root SSH mode: openssh-server installed, active root password hash,
        # root password login in sshd_config/drop-in and first-boot host keys.
        chroot_run dpkg-query -W -f='${Status}' openssh-server 2>/dev/null | grep -q 'install ok installed' \
            || die "openssh-server is not installed in root SSH mode"
        [[ -x "$ROOT/usr/sbin/sshd" ]] || die "/usr/sbin/sshd missing in root SSH mode"
        root_entry="$(chroot_run getent passwd root)"
        IFS=: read -r r_name r_pw r_uid r_gid r_gecos r_home r_shell <<< "$root_entry"
        [[ "$r_name" == "root" && "$r_pw" == "x" && "$r_uid" == "0" && "$r_gid" == "0" && -n "$r_gecos" && "$r_home" == "/root" && "$r_shell" == "/bin/bash" ]] \
            || die "root account fields/home/shell/uid unexpected: home=$r_home shell=$r_shell uid=$r_uid"
        [[ -d "$ROOT/root" ]] || die "root home directory missing"
        assert_file "$ROOT/etc/ssh/sshd_config" "/etc/ssh/sshd_config"
        assert_file "$ROOT/etc/ssh/sshd_config.d/10-eblocker-root.conf" "/etc/ssh/sshd_config.d/10-eblocker-root.conf"
        for cfg in "$ROOT/etc/ssh/sshd_config" "$ROOT/etc/ssh/sshd_config.d/10-eblocker-root.conf"; do
            grep -qE '^[[:space:]]*PermitRootLogin[[:space:]]+yes$' "$cfg" || die "PermitRootLogin yes missing in ${cfg#"$ROOT"}"
            grep -qE '^[[:space:]]*PasswordAuthentication[[:space:]]+yes$' "$cfg" || die "PasswordAuthentication yes missing in ${cfg#"$ROOT"}"
            grep -qE '^[[:space:]]*UsePAM[[:space:]]+yes$' "$cfg" || die "UsePAM yes missing in ${cfg#"$ROOT"}"
        done
        assert_file "$ROOT/etc/tmpfiles.d/eblocker-sshd.conf" "sshd tmpfiles entry"
        grep -qE '^d[[:space:]]+/run/sshd[[:space:]]+0755[[:space:]]+root[[:space:]]+root' "$ROOT/etc/tmpfiles.d/eblocker-sshd.conf" \
            || die "sshd tmpfiles entry for /run/sshd missing/incorrect"
        if [[ -L "$ROOT/etc/systemd/system/ssh.service" && "$(readlink "$ROOT/etc/systemd/system/ssh.service")" == "/dev/null" ]]; then
            die "ssh.service is masked in root SSH mode"
        fi
        local sshkey_unit="$ROOT/etc/systemd/system/eblocker-firstboot-sshkeys.service"
        assert_file "$sshkey_unit" "first-boot SSH key unit"
        grep -Fxq 'ConditionPathExists=!/etc/ssh/ssh_host_ed25519_key' "$sshkey_unit" || die "first-boot SSH key condition missing"
        grep -Fxq 'ExecStart=/usr/bin/ssh-keygen -A' "$sshkey_unit" || die "first-boot SSH key ExecStart missing"
        grep -Fxq 'Before=ssh.service ssh.socket' "$sshkey_unit" || die "first-boot SSH key ordering missing"
        grep -Fxq 'WantedBy=multi-user.target' "$sshkey_unit" || die "first-boot SSH key WantedBy missing"
        [[ -x "$ROOT/usr/bin/ssh-keygen" ]] || die "ssh-keygen missing in root SSH mode"
        if find "$ROOT/etc/ssh" -maxdepth 1 -name 'ssh_host_*' -print -quit | grep -q .; then
            die "build host SSH keys remain in /etc/ssh"
        fi
        # Validate sshd config with temporary keys, then remove them again.
        install -d -m 0755 -o root -g root "$ROOT/run/sshd"
        chroot_run /usr/bin/ssh-keygen -A >/dev/null 2>&1 || die "temporary ssh-keygen -A failed"
        chroot_run /usr/sbin/sshd -t >/dev/null 2>&1 || die "sshd -t failed in root SSH mode"
        if ! sshd_effective="$(chroot_run /usr/sbin/sshd -T -C user=root,host=localhost,addr=127.0.0.1 2>/dev/null)"; then
            die "sshd -T failed in root SSH mode"
        fi
        grep -qix 'port 22' <<< "$sshd_effective" || die "effective sshd config does not use port 22"
        grep -qix 'permitrootlogin yes' <<< "$sshd_effective" || die "effective sshd config does not allow root login"
        grep -qix 'passwordauthentication yes' <<< "$sshd_effective" || die "effective sshd config does not allow password authentication"
        grep -qix 'usepam yes' <<< "$sshd_effective" || die "effective sshd config does not use PAM"
        rm -f "$ROOT/etc/ssh"/ssh_host_*
        if find "$ROOT/etc/ssh" -maxdepth 1 -name 'ssh_host_*' -print -quit | grep -q .; then
            die "temporary SSH host keys could not be removed"
        fi
        root_hash="$(awk -F: '$1 == "root" { print $2 }' "$ROOT/etc/shadow")"
        case "$root_hash" in
            ''|'!'*|'*'*) die "root account is not active in /etc/shadow in root SSH mode" ;;
        esac
        grep -q 'SSH root login is enabled' "$ROOT/etc/issue" || die "/etc/issue does not mention enabled root SSH login"
        if grep -q 'SSH is disabled' "$ROOT/etc/issue"; then
            die "/etc/issue still says SSH is disabled in root SSH mode"
        fi
        echo "root SSH enabled (password set)" >> "$report"
        echo "root SSH host keys: generated on first boot" >> "$report"
    else
        # Default mode: openssh-server installed but disabled, no host keys,
        # root locked, no build user.
        chroot_run dpkg-query -W -f='${Status}' openssh-server 2>/dev/null | grep -q 'install ok installed' \
            || die "openssh-server is not installed in finalized image"
        [[ -x "$ROOT/usr/sbin/sshd" ]] || die "/usr/sbin/sshd missing in finalized image"
        if find "$ROOT/etc/ssh" -maxdepth 1 -name 'ssh_host_*' -print -quit 2>/dev/null | grep -q .; then
            die "SSH host keys found in finalized image"
        fi
        for artifact in \
            etc/ssh/sshd_config.d/10-eblocker-root.conf \
            etc/ssh/sshd_config.d/10-eblocker-developer.conf \
            etc/ssh/sshd_config.d/50-cloud-init.conf \
            etc/ssh/eblocker-developer \
            opt/eblocker-icap/developer \
            root/.ssh; do
            [[ ! -e "$ROOT/$artifact" ]] || die "unexpected SSH/developer artifact in finalized image: /$artifact"
        done
        root_hash="$(awk -F: '$1 == "root" { print $2 }' "$ROOT/etc/shadow")"
        case "$root_hash" in
            '!'*|'*'*) ;;
            *) die "root account is not locked in /etc/shadow" ;;
        esac
        for unit in ssh.service ssh.socket; do
            if [[ -L "$ROOT/etc/systemd/system/$unit" && "$(readlink "$ROOT/etc/systemd/system/$unit")" == "/dev/null" ]]; then
                die "$unit is masked in default mode (Developer Mode must be able to enable it)"
            fi
        done
        for link in \
            multi-user.target.wants/ssh.service \
            sockets.target.wants/ssh.socket \
            ssh.socket.wants/ssh.service; do
            [[ ! -L "$ROOT/etc/systemd/system/$link" ]] || die "SSH unit is still enabled: $link"
        done
        for unit in sshswitch.service regenerate_ssh_host_keys.service; do
            [[ -L "$ROOT/etc/systemd/system/$unit" && "$(readlink "$ROOT/etc/systemd/system/$unit")" == "/dev/null" ]] \
                || die "$unit is not masked"
            [[ ! -e "$ROOT/etc/systemd/system/multi-user.target.wants/$unit" ]] || die "$unit still enabled"
        done
        grep -q 'SSH is disabled' "$ROOT/etc/issue" || die "/etc/issue does not mention disabled SSH"
        echo "root SSH: disabled (root locked, OpenSSH installed but disabled)" >> "$report"
    fi

    # Common checks: no build user, sudoers file, cloud-init or RPi SSH hooks.
    for pkg in userconf-pi cloud-init; do
        if chroot_run dpkg-query -W -f='${Status}' "$pkg" 2>/dev/null | grep -q 'install ok installed'; then
            die "forbidden package still installed: $pkg"
        fi
    done
    if chroot_run id pi >/dev/null 2>&1; then die "user pi still exists"; fi
    if chroot_run getent passwd | awk -F: '$3 >= 1000 && $1 != "nobody" { print $1 }' | grep -q .; then
        die "regular user with uid >= 1000 still exists"
    fi
    [[ ! -e "$ROOT/home/pi" && ! -e "$ROOT/root/.ssh" ]] || die "pi home or /root/.ssh still present"
    [[ ! -e "$ROOT/etc/sudoers.d/010_pi-nopasswd" ]] || die "pi sudoers file still present"
    for unit in sshswitch.service regenerate_ssh_host_keys.service; do
        [[ -L "$ROOT/etc/systemd/system/$unit" && "$(readlink "$ROOT/etc/systemd/system/$unit")" == "/dev/null" ]] \
            || die "$unit is not masked"
        [[ ! -e "$ROOT/etc/systemd/system/multi-user.target.wants/$unit" ]] || die "$unit still enabled"
    done
    [[ ! -e "$ROOT/etc/systemd/system/userconfig.service" && ! -e "$ROOT/lib/systemd/system/userconfig.service" ]] || die "userconfig.service still present"
    [[ ! -e "$ROOT/etc/cloud" && ! -e "$ROOT/var/lib/cloud" ]] || die "cloud-init state present"
    if find "$ROOT/etc/systemd/system" "$ROOT/lib/systemd/system" -maxdepth 2 -iname '*cloud-init*' -print -quit 2>/dev/null | grep -q .; then
        die "cloud-init units present"
    fi

    # First-boot units, services and list data.
    assert_file "$ROOT/etc/systemd/system/eblocker-firstboot-keystore.service" "first-boot keystore unit"
    assert_file "$ROOT/etc/systemd/system/eblocker-lists-version.service" "lists-version unit"
    grep -q 'ExecStart=/opt/eblocker-icap/scripts/migrate-keystore-secrets' "$ROOT/etc/systemd/system/eblocker-firstboot-keystore.service" || die "first-boot keystore ExecStart missing"
    grep -q 'ConditionPathExists=!/opt/eblocker-icap/keys/keystore-secrets.properties' "$ROOT/etc/systemd/system/eblocker-firstboot-keystore.service" || die "first-boot keystore condition missing"
    assert_file "$ROOT/opt/eblocker-icap/scripts/sync-lists-version" "sync-lists-version script"
    [[ -x "$ROOT/opt/eblocker-icap/scripts/sync-lists-version" ]] || die "sync-lists-version not executable"
    assert_file "$ROOT/etc/unbound/unbound.conf.d/eblocker-dnssec.conf" "CoreDNS DNSSEC Unbound config"
    local unit d found_enabled
    for unit in eblocker-firstboot-keystore.service eblocker-lists-version.service eblocker-usb-ethernet.service eblocker-expand-root.service unbound.service icapserver.service certvalidator.service squid.service eblocker-coredns.service eblocker-tls-forwarder.service eblocker-quic-proxy.service eblocker-quic-proxy.path arpread.service arpwrite.service eblocker-reset.service eblocker-network-config-import.service redis-server.service; do
        if [[ -e "$ROOT/etc/systemd/system/$unit" && -L "$ROOT/etc/systemd/system/$unit" && "$(readlink "$ROOT/etc/systemd/system/$unit")" == "/dev/null" ]]; then
            die "$unit is unexpectedly masked"
        fi
        found_enabled=0
        for d in "$ROOT/etc/systemd/system/multi-user.target.wants" "$ROOT/etc/systemd/system/sysinit.target.wants" "$ROOT/etc/systemd/system/network-online.target.wants" "$ROOT/etc/systemd/system/basic.target.wants" "$ROOT/etc/systemd/system/dbus-org.freedesktop.timesync1.service.wants"; do
            if [[ -L "$d/$unit" ]]; then found_enabled=1; fi
        done
        if [[ "$found_enabled" -ne 1 ]]; then
            chroot_run systemctl is-enabled "$unit" 2>/dev/null | grep -qE '^(enabled|static|indirect|generated)$' || die "$unit is not enabled"
        fi
    done
    if [[ "$ROOT_SSH_MODE" == "1" ]]; then
        for unit in ssh.service eblocker-firstboot-sshkeys.service; do
            if [[ -L "$ROOT/etc/systemd/system/$unit" && "$(readlink "$ROOT/etc/systemd/system/$unit")" == "/dev/null" ]]; then
                die "$unit is unexpectedly masked"
            fi
            found_enabled=0
            for d in "$ROOT/etc/systemd/system/multi-user.target.wants" "$ROOT/etc/systemd/system/sysinit.target.wants" "$ROOT/etc/systemd/system/sockets.target.wants"; do
                if [[ -L "$d/$unit" ]]; then found_enabled=1; fi
            done
            if [[ "$found_enabled" -ne 1 ]]; then
                chroot_run systemctl is-enabled "$unit" 2>/dev/null | grep -qE '^(enabled|static|indirect|generated)$' || die "$unit is not enabled"
            fi
        done
        if [[ -L "$ROOT/etc/systemd/system/sockets.target.wants/ssh.socket" ]]; then
            die "ssh.socket is still enabled in root SSH mode"
        fi
    fi
    [[ ! -e "$ROOT/etc/systemd/system/multi-user.target.wants/isc-dhcp-server.service" ]] || die "isc-dhcp-server still enabled"
    assert_nonempty "$ROOT/opt/eblocker-lists/news/daily-news.json" "daily-news placeholder"
    [[ "$(cat "$ROOT/opt/eblocker-lists/news/daily-news.json")" == "[]" ]] || die "daily-news.json is not []"
    assert_nonempty "$ROOT/etc/iptables/rules.v4" "iptables rules"
    if ! grep -q 'dport 80' "$ROOT/etc/iptables/rules.v4" || ! grep -q 'dport 443' "$ROOT/etc/iptables/rules.v4"; then
        die "iptables rules missing redirects"
    fi
    [[ -x "$ROOT/etc/network/if-up.d/ipforward" ]] || die "ipforward if-up hook missing"
    assert_file "$ROOT/etc/dhcp/dhclient-enter-hooks.d/eblocker-no-dhcp-nameservers-updates" "dhclient enter hook"
    assert_file "$ROOT/etc/dhcp/dhclient-exit-hooks.d/updateIP" "dhclient exit hook"

    # Factory-reset / secret / cache state.
    for secret in keystore-secrets.properties jwt-signing.key systemkey.properties license.cert license.key; do
        [[ ! -e "$ROOT/opt/eblocker-icap/keys/$secret" ]] || die "secret/license file remains: $secret"
    done
    if find "$ROOT/opt/eblocker-icap/keys/ssl" -mindepth 1 -print -quit 2>/dev/null | grep -q .; then die "SSL key directory is not empty"; fi
    if find "$ROOT/opt/eblocker-icap/keys/mobile" -mindepth 1 -print -quit 2>/dev/null | grep -q .; then die "Mobile key directory is not empty"; fi
    [[ ! -e "$ROOT/opt/eblocker-icap/registration/registration.properties" ]] || die "registration remains"
    # factory_reset removes filter/* (non-hidden); the package postinst keeps a
    # hidden migration marker .filter-cache-v403 which is not user filter data.
    if find "$ROOT/opt/eblocker-icap/conf/filter" -mindepth 1 -type f ! -name '.filter-cache-*' -print -quit 2>/dev/null | grep -q .; then
        find "$ROOT/opt/eblocker-icap/conf/filter" -mindepth 1 -ls >&2 2>/dev/null || true
        die "filter data remains"
    fi
    if find "$ROOT/opt/eblocker-icap/network" -mindepth 1 -maxdepth 1 -type f -print -quit 2>/dev/null | grep -q .; then die "network state data remains"; fi
    if find "$ROOT/var/lib/redis" -mindepth 1 -type f -print -quit 2>/dev/null | grep -q .; then die "Redis database files remain"; fi
    assert_file "$ROOT/etc/squid/squid.conf" "squid placeholder"
    grep -q '^http_port 3128$' "$ROOT/etc/squid/squid.conf" || die "squid.conf is not the minimal reset placeholder"
    [[ ! -e "$ROOT/opt/eblocker-icap/conf/eblocker/eblocker-dns.enabled" ]] || die "eblocker-dns.enabled flag remains"
    [[ ! -e "$ROOT/var/lib/ssl_db" ]] || die "/var/lib/ssl_db remains"
    for f in "$ROOT/var/cache/certvalidator/crl.cache" "$ROOT/var/cache/certvalidator/ocsp.cache"; do
        [[ ! -e "$f" ]] || die "certvalidator cache remains: ${f#"$ROOT"}"
    done
    if [[ -d "$ROOT/var/cache/eblocker-icap" ]] && find "$ROOT/var/cache/eblocker-icap" -type f \( -name 'index.json' -o -name 'stats.db*' \) -print -quit 2>/dev/null | grep -q .; then
        die "eblocker-icap cache/statistics remain"
    fi
    for f in ca.crt dh2048.pem eblocker.conf eblocker.crt eblocker.key ipp.txt ta.key; do
        [[ ! -e "$ROOT/etc/openvpn/$f" ]] || die "OpenVPN mobile material remains: $f"
    done

    # machine-id and cleanup.
    [[ "$(stat -c %s "$ROOT/etc/machine-id")" -eq 0 ]] || die "/etc/machine-id is not empty"
    if find "$ROOT/var/log" -type f -print -quit 2>/dev/null | grep -q .; then
        find "$ROOT/var/log" -type f >&2 || true
        die "log files remain in /var/log"
    fi
    [[ ! -e "$ROOT/root/.bash_history" && ! -e "$ROOT/root/.gnupg" && ! -e "$ROOT/root/.wget-hsts" ]] || die "root history/gnupg remains"
    if find "$ROOT/var/lib/dhcp" -maxdepth 1 -type f -name '*lease*' -print -quit 2>/dev/null | grep -q .; then die "DHCP leases remain"; fi
    if find "$ROOT/var/lib/apt/lists" -mindepth 1 -type f -print -quit 2>/dev/null | grep -q .; then die "APT lists remain"; fi
    if find "$ROOT/var/cache/apt/archives" -maxdepth 1 -name '*.deb' -print -quit 2>/dev/null | grep -q .; then die "APT archive .deb files remain"; fi
    [[ ! -e "$ROOT/var/cache/apt/pkgcache.bin" && ! -e "$ROOT/var/cache/apt/srcpkgcache.bin" ]] || die "APT pkgcache remains"
    if find "$ROOT/tmp" "$ROOT/var/tmp" -mindepth 1 -print -quit 2>/dev/null | grep -q .; then die "/tmp or /var/tmp not empty"; fi
    [[ ! -e "$ROOT/usr/sbin/policy-rc.d" ]] || die "build policy-rc.d remains"
    [[ ! -e "$ROOT/etc/ld.so.preload" ]] || die "/etc/ld.so.preload exists"

    df -h "$ROOT" | tail -1 >> "$report"
    echo "verification: OK" >> "$report"
    log "image verification passed"
    if [[ -n "$EVIDENCE_DIR" ]]; then
        mkdir -p "$EVIDENCE_DIR"
        cp "$report" "$EVIDENCE_DIR/verification.txt"
    fi
}

# ---------------------------------------------------------------------------
# Main build sequence
# ---------------------------------------------------------------------------

main() {
    ensure_root_and_tools
    if [[ "$ROOT_SSH_MODE" == "1" ]]; then
        log "root SSH mode: enabled (password from environment; not logged)"
    else
        log "root SSH mode: disabled (root locked, OpenSSH installed but disabled)"
    fi
    BASE_SHA256_BEFORE="$(sha256sum "$BASE_IMAGE" | awk '{print $1}')"
    log "base image: $BASE_IMAGE"
    log "base sha256: $BASE_SHA256_BEFORE"

    mkdir -p "$WORK_ROOT" "$OUTPUT_DIR"
    BUILD_DIR="$(mktemp -d "$WORK_ROOT/build.XXXXXX")"
    chmod 0755 "$BUILD_DIR"
    trap 'exit 130' INT
    trap 'exit 143' TERM
    trap cleanup EXIT
    log "build directory: $BUILD_DIR"

    resolve_ca_and_keyring
    select_packages
    make_local_repo

    if [[ "$DRY_RUN" == "1" ]]; then
        log "dry run: inputs/package selection OK; no image was created"
        log "would write: $OUTPUT_DIR/eblocker-rpi-<version>-arm64.img.xz"
        log "root extra space: ${ROOT_EXTRA_MB} MiB; APT upgrade mode: $APT_UPGRADE; verify final APT: $VERIFY_FINAL_APT"
        return 0
    fi

    # Lock to avoid two concurrent builds sharing the same work/output directory.
    exec 9>"$WORK_ROOT/.build.lock"
    flock -n 9 || die "another build is already running (lock $WORK_ROOT/.build.lock)"

    decompress_base_image
    grow_image_file
    attach_and_prepare_chroot
    install_policy_and_ca
    apt_update_chroot
    install_base_dependencies
    configure_network_and_lockdown_early
    install_eblocker_packages
    apply_appliance_configuration
    # All package installation/upgrade work is complete; restore the stock
    # update-initramfs setting before finalization and final verification.
    restore_chroot_initramfs_updates
    run_finalization

    local version
    version="$(chroot_run dpkg-query -W -f='${Version}' eblocker-icapserver)"
    verify_final_image_tree "$version"

    # All chroot work is done: remove qemu-user, unmount, and fsck offline
    # while the dm-linear mappings still exist.
    if [[ -f "$ROOT/usr/bin/qemu-aarch64-static" ]]; then
        rm -f "$ROOT/usr/bin/qemu-aarch64-static"
    fi
    QEMU_COPIED=0
    [[ ! -e "$ROOT/usr/bin/qemu-aarch64-static" ]] || die "qemu-aarch64-static could not be removed from image"
    sync
    log "unmounting chroot and checking filesystems offline"
    unmount_all_chroot || die "could not unmount the chroot cleanly"

    local fsck_rc
    set +e
    e2fsck -f -n "$DM_ROOT_DEV" > "$BUILD_DIR/fsck-root.log" 2>&1
    fsck_rc=$?
    set -e
    if [[ "$fsck_rc" -ne 0 ]]; then
        cat "$BUILD_DIR/fsck-root.log" >&2 || true
        die "root ext4 filesystem check failed (exit $fsck_rc)"
    fi
    if ! fsck.vfat -vn "$DM_BOOT_DEV" > "$BUILD_DIR/fsck-boot.log" 2>&1; then
        cat "$BUILD_DIR/fsck-boot.log" >&2 || true
        die "boot FAT filesystem check failed"
    fi
    log "filesystem checks clean (ext4 and FAT32)"
    detach_image || die "could not detach image devices after build"
    if [[ -n "$ROOT" && -d "$ROOT" ]]; then
        if [[ -z "$(findmnt -R -n -o TARGET "$ROOT" 2>/dev/null || true)" ]]; then
            rm -rf --one-file-system "$ROOT"
        fi
    fi
    ROOT=""

    local out_base="eblocker-rpi-${version}-arm64.img.xz"
    local tmp_out="$BUILD_DIR/$out_base"
    log "compressing image as $out_base (xz $XZ_OPTIONS)"
    # shellcheck disable=SC2086
    xz -c $XZ_OPTIONS "$WORK_IMAGE" > "$tmp_out"
    log "testing compressed image"
    xz -t "$tmp_out"
    local out_hash
    out_hash="$(sha256sum "$tmp_out" | awk '{print $1}')"
    mv -f "$tmp_out" "$OUTPUT_DIR/$out_base"
    (
        cd "$OUTPUT_DIR"
        printf '%s  %s\n' "$out_hash" "$out_base" > SHA256SUMS.tmp
        mv -f SHA256SUMS.tmp SHA256SUMS
    )
    log "wrote: $OUTPUT_DIR/$out_base"
    log "wrote: $OUTPUT_DIR/SHA256SUMS"
    cat "$OUTPUT_DIR/SHA256SUMS"
    log "image size: $(stat -c %s "$OUTPUT_DIR/$out_base") bytes, sha256: $out_hash"
    if [[ -n "$EVIDENCE_DIR" ]]; then
        mkdir -p "$EVIDENCE_DIR"
        {
            echo "image: $OUTPUT_DIR/$out_base"
            echo "sha256: $out_hash"
            echo "base image: $BASE_IMAGE"
            echo "base sha256: $BASE_SHA256_BEFORE"
            echo "version: $version"
            echo "root extra space MiB: $ROOT_EXTRA_MB"
            echo "apt upgrade mode: $APT_UPGRADE"
            echo "verify final apt: $VERIFY_FINAL_APT"
            if [[ "$ROOT_SSH_MODE" == "1" ]]; then
                echo "root SSH enabled (password set)"
            else
                echo "root SSH disabled (root locked, OpenSSH installed but disabled)"
            fi
            echo "usb ethernet: enabled (boot mapping to eth0)"
            echo "root auto-expand: enabled (first boot, p2 + ext4 to end of disk)"
        } > "$EVIDENCE_DIR/build-summary.txt"
        cp "$BUILD_DIR/fsck-root.log" "$EVIDENCE_DIR/fsck-root.log" 2>/dev/null || true
        cp "$BUILD_DIR/fsck-boot.log" "$EVIDENCE_DIR/fsck-boot.log" 2>/dev/null || true
    fi
    log "build complete (version $version)"
}

main "$@"
