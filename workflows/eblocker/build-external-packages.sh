#!/usr/bin/env bash
# Build the native eBlocker Debian packages from the vendored subprojects:
#   - eblocker-coredns         (Go, static; any host with Go >= 1.27.5)
#   - eblocker-network-tools   (C; build on Debian 12/bookworm)
#   - eblocker-squid + eblocker-squid-common (C++; build on Debian 12/bookworm
#     with the squid Build-Depends installed, e.g. via mk-build-deps)
#
# Packages are written to OUTPUT_DIR with their canonical filename. The build
# needs debhelper, dpkg-dev and the per-package build dependencies; this script
# does not install system packages itself (the GitHub Actions workflow does).
#
# Environment:
#   EBLOCKER_EXTERNAL_PACKAGES  space-separated list of packages to build
#                               (default: "coredns network-tools squid")
#   EBLOCKER_DEB_OUTPUT_DIR     output directory (default: <repo>/release-assets)
#   ARCH                        Debian architecture (default: amd64)
#
# Usage: build-external-packages.sh [package ...]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"
OUTPUT_DIR="${EBLOCKER_DEB_OUTPUT_DIR:-$ROOT_DIR/release-assets}"
ARCH="${ARCH:-amd64}"
if (($# > 0)); then
    PACKAGES=("$@")
else
    # shellcheck disable=SC2206
    PACKAGES=(${EBLOCKER_EXTERNAL_PACKAGES:-coredns network-tools squid})
fi
mkdir -p "$OUTPUT_DIR"

for tool in dpkg-deb dpkg-buildpackage dpkg-architecture fakeroot; do
    command -v "$tool" >/dev/null 2>&1 || { echo "required tool not found: $tool" >&2; exit 1; }
done

copy_deb() {
    local src="$1" expected_pkg="$2"
    local pkg version arch base target
    pkg="$(dpkg-deb -f "$src" Package)"
    version="$(dpkg-deb -f "$src" Version)"
    arch="$(dpkg-deb -f "$src" Architecture)"
    [[ "$pkg" == "$expected_pkg" ]] || { echo "unexpected package in $src: $pkg (expected $expected_pkg)" >&2; exit 1; }
    base="$(basename "$src")"
    [[ "$base" == "${pkg}_${version}_${arch}.deb" ]] || { echo "filename/control mismatch: $src (Package=$pkg Version=$version Architecture=$arch)" >&2; exit 1; }
    target="$OUTPUT_DIR/$base"
    install -m 0644 "$src" "$target"
    echo "[external] built $target ($(stat -c '%s' "$target") bytes)"
}

cleanup_dpkg_artifacts() {
    local parent="$1" stem="$2"
    rm -f "$parent/$stem".deb "$parent/$stem".buildinfo "$parent/$stem".changes
}

build_coredns() {
    command -v go >/dev/null 2>&1 || { echo "go not found; install Go >= 1.27.5 for eblocker-coredns" >&2; exit 1; }
    local dir="$ROOT_DIR/subprojects/eblocker-coredns"
    echo "[external] building eblocker-coredns"
    (
        cd "$dir"
        make clean >/dev/null 2>&1 || true
        ARCH="$ARCH" make package
    )
    local deb
    deb="$(ls -t "$ROOT_DIR/subprojects"/eblocker-coredns_*_"$ARCH".deb | head -1)"
    # Guard against incomplete packages (for example when the systemd unit
    # source was accidentally missing/stale in the build tree): the package
    # must ship the unit and DNSSEC config matching the source tree.
    local unit_source="$dir/debian/eblocker-coredns.service"
    local unit_rel="usr/lib/systemd/system/eblocker-coredns.service"
    local dnssec_rel="etc/unbound/unbound.conf.d/eblocker-dnssec.conf"
    [[ -f "$unit_source" ]] || { echo "missing CoreDNS unit source: $unit_source" >&2; exit 1; }
    local verify_tmp
    verify_tmp="$(mktemp -d)"
    if ! dpkg-deb -x "$deb" "$verify_tmp"; then
        rm -rf "$verify_tmp"
        exit 1
    fi
    if [[ ! -f "$verify_tmp/$unit_rel" ]] || ! cmp -s "$verify_tmp/$unit_rel" "$unit_source"; then
        echo "built CoreDNS package $deb is missing /$unit_rel or differs from source" >&2
        rm -rf "$verify_tmp"
        exit 1
    fi
    if [[ ! -f "$verify_tmp/$dnssec_rel" ]] || ! cmp -s "$verify_tmp/$dnssec_rel" "$dir/debian/eblocker-dnssec.conf"; then
        echo "built CoreDNS package $deb is missing /$dnssec_rel or differs from source" >&2
        rm -rf "$verify_tmp"
        exit 1
    fi
    local dropin_source="$dir/debian/unbound.service.d/eblocker-hardening.conf"
    local dropin_rel="usr/lib/systemd/system/unbound.service.d/eblocker-hardening.conf"
    [[ -f "$dropin_source" ]] || { echo "missing Unbound hardening drop-in source: $dropin_source" >&2; exit 1; }
    if [[ ! -f "$verify_tmp/$dropin_rel" ]] || ! cmp -s "$verify_tmp/$dropin_rel" "$dropin_source"; then
        echo "built CoreDNS package $deb is missing /$dropin_rel or differs from source" >&2
        rm -rf "$verify_tmp"
        exit 1
    fi
    rm -rf "$verify_tmp"
    copy_deb "$deb" eblocker-coredns
    cleanup_dpkg_artifacts "$ROOT_DIR/subprojects" "$(basename "$deb" .deb)"
    # Remove debhelper state/build output so consecutive amd64/arm64 builds
    # start clean without ad-hoc recursive removals in debian/.
    (cd "$dir" && fakeroot debian/rules clean >/dev/null 2>&1 || true)
}

build_network_tools() {
    local dir="$ROOT_DIR/subprojects/eblocker-network-tools"
    echo "[external] building eblocker-network-tools"
    if ! getent group icapd >/dev/null 2>&1; then
        if [[ "$(id -u)" == "0" ]]; then
            groupadd --system icapd
        else
            echo "system group 'icapd' is missing (required by debian/rules dh_fixperms); run as root or create it" >&2
            exit 1
        fi
    fi
    (
        cd "$dir"
        dpkg-buildpackage -us -uc -b -a"$ARCH"
    )
    local deb
    deb="$(ls -t "$ROOT_DIR/subprojects"/eblocker-network-tools_*_"$ARCH".deb | head -1)"
    copy_deb "$deb" eblocker-network-tools
    cleanup_dpkg_artifacts "$ROOT_DIR/subprojects" "$(basename "$deb" .deb)"
    rm -f "$ROOT_DIR/subprojects"/eblocker-network-tools-dbgsym_*_"$ARCH".deb "$ROOT_DIR/subprojects"/eblocker-network-tools-dbgsym_*_"$ARCH".buildinfo
}

build_squid() {
    local dir="$ROOT_DIR/subprojects/eblocker-squid"
    if ! (cd "$dir" && dpkg-checkbuilddeps >/dev/null 2>&1); then
        echo "missing squid Build-Depends (install them first, e.g. mk-build-deps --install --remove --tool 'apt-get -y' debian/control)" >&2
        (cd "$dir" && dpkg-checkbuilddeps) || true
        exit 1
    fi
    echo "[external] building eblocker-squid (this takes several minutes)"
    (
        cd "$dir"
        dpkg-buildpackage -us -uc -b -a"$ARCH" -j"$(nproc)"
    )
    local deb version common
    deb="$(ls -t "$ROOT_DIR/subprojects"/eblocker-squid_*_"$ARCH".deb | head -1)"
    version="$(dpkg-deb -f "$deb" Version)"
    copy_deb "$deb" eblocker-squid
    common="$(ls -t "$ROOT_DIR/subprojects"/eblocker-squid-common_*_all.deb | head -1)"
    copy_deb "$common" eblocker-squid-common
    rm -f "$ROOT_DIR/subprojects"/eblocker-squid-dbgsym_*_"$ARCH".deb "$ROOT_DIR/subprojects"/eblocker-squid-dbgsym_*_"$ARCH".buildinfo
    cleanup_dpkg_artifacts "$ROOT_DIR/subprojects" "$(basename "$deb" .deb)"
    cleanup_dpkg_artifacts "$ROOT_DIR/subprojects" "$(basename "$common" .deb)"
    cleanup_dpkg_artifacts "$ROOT_DIR/subprojects" "squid_${version}_${ARCH}"
}

for package in "${PACKAGES[@]}"; do
    case "$package" in
        coredns) build_coredns ;;
        network-tools) build_network_tools ;;
        squid) build_squid ;;
        *) echo "unknown package: $package (expected coredns, network-tools, squid)" >&2; exit 2 ;;
    esac
done
