#!/usr/bin/env bash
# Build eBlocker-selected security backports for Debian 12 (bookworm), amd64
# and arm64, from pinned Debian source packages:
#
#   unbound  1.26.3-0+deb13u1 (trixie-security) -> 1.26.3-0+deb12u0.eblocker1
#   tor      0.4.9.18-1 (sid)                  -> 0.4.9.18-1+deb12u0.eblocker1
#   openssh  1:10.6p2-1 (sid)                  -> 1:10.6p2-1+deb12u0.eblocker1
#
# Each architecture is built in a disposable Debian bookworm Docker container.
# arm64 builds require an arm64 host (native, as in CI) or Docker
# binfmt/qemu-user emulation as a local fallback. Packaging adjustments are in
# workflows/backports/patches/<package>-bookworm.patch. The script only builds
# local .deb files plus SHA256SUMS/manifest; it never pushes, tags, releases
# or publishes to the APT repository.
#
# Host requirements: bash, docker (arm64: native arm64 host or binfmt/qemu-user),
# curl, dpkg-dev (dpkg-source), dpkg-deb, patch, sha256sum.
#
# Environment:
#   EBLOCKER_BACKPORTS_OUTPUT_DIR  output directory (default: <repo>/backports-output)
#   EBLOCKER_BACKPORTS_WORK_DIR    work/cache directory (default: <repo>/.cache/backports)
#   EBLOCKER_BACKPORTS_IMAGE       bookworm image (default: debian:bookworm)
#   EBLOCKER_BACKPORTS_JOBS        parallel make jobs (default: nproc)
#
# Usage: build-bookworm-backports.sh [--arch amd64|arm64|all]
#                                    [--package unbound|tor|openssh|all]
#                                    [--output-dir DIR] [--work-dir DIR]
#                                    [--prepare-only] [--help]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"
PATCH_DIR="$SCRIPT_DIR/patches"
DEFAULT_IMAGE="debian:bookworm"
IMAGE="${EBLOCKER_BACKPORTS_IMAGE:-$DEFAULT_IMAGE}"
OUTPUT_DIR="${EBLOCKER_BACKPORTS_OUTPUT_DIR:-$ROOT_DIR/backports-output}"
WORK_DIR="${EBLOCKER_BACKPORTS_WORK_DIR:-$ROOT_DIR/.cache/backports}"
JOBS="${EBLOCKER_BACKPORTS_JOBS:-$(nproc 2>/dev/null || echo 2)}"
ARCHS=(amd64 arm64)
PACKAGES=(unbound tor openssh)
PREPARE_ONLY=0

usage() {
    awk 'NR > 1 && /^#/ { sub(/^# ?/, ""); print; next } NR > 1 { exit }' "${BASH_SOURCE[0]}"
}

die() {
    echo "[backports] error: $*" >&2
    exit 1
}

need_tool() {
    command -v "$1" >/dev/null 2>&1 || die "required host tool not found: $1"
}

fetch() {
    local url="$1" expected="$2" name="$3"
    local dest="$SRC_CACHE/$name" tmp="$SRC_CACHE/$name.download.$$"
    if [[ -f "$dest" ]] && printf '%s  %s\n' "$expected" "$dest" | sha256sum -c --status; then
        return 0
    fi
    rm -f "$tmp"
    echo "[backports] downloading $name"
    curl -fL --retry 5 --retry-delay 2 --connect-timeout 20 -o "$tmp" "$url" \
        || die "download failed: $url"
    if ! printf '%s  %s\n' "$expected" "$tmp" | sha256sum -c --status; then
        rm -f "$tmp"
        die "SHA256 mismatch for $name (expected $expected)"
    fi
    mv -f "$tmp" "$dest"
}

apply_patch() {
    local pkg="$1" dir="$2"
    local patch_file="$PATCH_DIR/${pkg}-bookworm.patch"
    [[ -f "$patch_file" ]] || die "missing patch: $patch_file"
    patch -d "$dir" -p1 --batch --forward < "$patch_file" \
        || die "failed to apply $patch_file"
}

prepare_unbound() {
    local base="https://deb.debian.org/debian/pool/main/u/unbound"
    fetch "$base/unbound_1.26.3-0+deb13u1.dsc" \
        "a5b233617398612b87843e29839503fce40511f9d770f20396714be7bc621316" "unbound_1.26.3-0+deb13u1.dsc"
    fetch "$base/unbound_1.26.3.orig.tar.gz" \
        "9a5d920d9bfbfda561a9e14fad286f3d76906d037c5a152c75c895539da5df04" "unbound_1.26.3.orig.tar.gz"
    fetch "$base/unbound_1.26.3.orig.tar.gz.asc" \
        "9c6746066316bd5a8d6e886a749a33ee332c808edf6d6fa7e36d8596caff4b61" "unbound_1.26.3.orig.tar.gz.asc"
    fetch "$base/unbound_1.26.3-0+deb13u1.debian.tar.xz" \
        "1edba818ddbed6c87d1e0ef7b439c780c8b876ca816a5af560b545b1043f8584" "unbound_1.26.3-0+deb13u1.debian.tar.xz"
    rm -rf "$SRC_CACHE/unbound-1.26.3"
    (cd "$SRC_CACHE" && dpkg-source -x unbound_1.26.3-0+deb13u1.dsc)
    apply_patch unbound "$SRC_CACHE/unbound-1.26.3"
}

prepare_tor() {
    local base="https://deb.debian.org/debian/pool/main/t/tor"
    fetch "$base/tor_0.4.9.18-1.dsc" \
        "419cf08d8db13528ee82ad62ef9c368c5f94eced41b7c77b54aa6d2e62d1d065" "tor_0.4.9.18-1.dsc"
    fetch "$base/tor_0.4.9.18.orig.tar.gz" \
        "d40321e3b9fadd8783e2c9d1606586592f2c65184b1c6e81d1fbe3fd586cdc59" "tor_0.4.9.18.orig.tar.gz"
    fetch "$base/tor_0.4.9.18-1.diff.gz" \
        "ccdc9e44d2777a0ee31586bee27150385b221822693115e69b69a640e269e0cf" "tor_0.4.9.18-1.diff.gz"
    rm -rf "$SRC_CACHE/tor-0.4.9.18"
    (cd "$SRC_CACHE" && dpkg-source -x --skip-patches tor_0.4.9.18-1.dsc)
    apply_patch tor "$SRC_CACHE/tor-0.4.9.18"
}

prepare_openssh() {
    local base="https://deb.debian.org/debian/pool/main/o/openssh"
    fetch "$base/openssh_10.6p2-1.dsc" \
        "06bd15f83361804d3061732039b8117dfd53d209db2073356592d647b658fa49" "openssh_10.6p2-1.dsc"
    fetch "$base/openssh_10.6p2.orig.tar.xz" \
        "20e8db19f30863121a539f469012711ba9333cbcbc3bf6b3fd493308d77a7d61" "openssh_10.6p2.orig.tar.xz"
    fetch "$base/openssh_10.6p2-1.debian.tar.xz" \
        "81b5c5c9e17a1212b71427b4d8b0c0d49c0b6e91c9c1a18a3cf114585464faf8" "openssh_10.6p2-1.debian.tar.xz"
    rm -rf "$SRC_CACHE/openssh-10.6p2"
    (cd "$SRC_CACHE" && dpkg-source -x openssh_10.6p2-1.dsc)
    apply_patch openssh "$SRC_CACHE/openssh-10.6p2"
}

prepare_source() {
    case "$1" in
        unbound) prepare_unbound ;;
        tor) prepare_tor ;;
        openssh) prepare_openssh ;;
        *) die "unknown package: $1" ;;
    esac
}

package_srcdir() {
    case "$1" in
        unbound) echo unbound-1.26.3 ;;
        tor) echo tor-0.4.9.18 ;;
        openssh) echo openssh-10.6p2 ;;
    esac
}

build_one() {
    local arch="$1" pkg="$2"
    local srcdir opts="" profiles=""
    srcdir="$(package_srcdir "$pkg")"
    if [[ "$arch" == "arm64" ]]; then
        opts="nocheck"
    fi
    if [[ "$pkg" == "openssh" ]]; then
        profiles="noudeb"
    fi

    local root="$WORK_DIR/build/$arch/$pkg"
    rm -rf "$root"
    mkdir -p "$root" "$LOG_DIR"
    cp -a "$SRC_CACHE/$srcdir" "$root/"

    local log="$LOG_DIR/${pkg}-${arch}.log"
    echo "[backports] building $pkg for $arch (log: $log)"
    if ! docker run --rm --platform "linux/$arch" \
        -v "$WORK_DIR:/work" \
        -e "ARCH=$arch" -e "PKG=$pkg" -e "SRCDIR=$srcdir" -e "JOBS=$JOBS" \
        -e "DEB_BUILD_OPTIONS=$opts" -e "DEB_BUILD_PROFILES=$profiles" \
        "$IMAGE" bash -c '
            set -euo pipefail
            export DEBIAN_FRONTEND=noninteractive
            apt-get update
            apt-get install -y --no-install-recommends \
                build-essential devscripts equivs fakeroot ca-certificates patch file
            cd "/work/build/${ARCH}/${PKG}/${SRCDIR}"
            mk-build-deps --install --remove \
                --tool "apt-get -y --no-install-recommends" debian/control
            dpkg-buildpackage -us -uc -b -j"${JOBS}"
        ' 2>&1 | tee "$log"; then
        die "build failed for $pkg/$arch (see $log)"
    fi

    local deb deb_arch base dest
    shopt -s nullglob
    local debs=("$root"/*.deb)
    shopt -u nullglob
    ((${#debs[@]} > 0)) || die "no .deb files produced for $pkg/$arch"
    for deb in "${debs[@]}"; do
        base="$(basename "$deb")"
        if [[ "$base" == *-dbgsym_* ]]; then
            continue
        fi
        deb_arch="$(dpkg-deb -f "$deb" Architecture)"
        if [[ "$deb_arch" == "$arch" ]]; then
            :
        elif [[ "$deb_arch" == "all" ]]; then
            # Architecture: all packages are built by both arches; keep the
            # first (prefer amd64) copy instead of overwriting it.
            if [[ "$arch" != "amd64" && -e "$OUTPUT_DIR/$base" ]]; then
                continue
            fi
        else
            die "unexpected architecture $deb_arch in $base"
        fi
        dest="$OUTPUT_DIR/$base"
        install -m 0644 "$deb" "$dest"
        echo "[backports] wrote $dest"
    done
}

write_manifest() {
    local deb base pkg ver arch sha
    local debs=()
    while IFS= read -r base; do
        debs+=("$OUTPUT_DIR/$base")
    done < <(find "$OUTPUT_DIR" -maxdepth 1 -type f -name '*.deb' -printf '%f\n' | sort)
    ((${#debs[@]} > 0)) || die "no .deb files in $OUTPUT_DIR"
    (cd "$OUTPUT_DIR" && sha256sum -- *.deb > SHA256SUMS)
    {
        printf 'package\tversion\tarchitecture\tfilename\tsha256\n'
        for deb in "${debs[@]}"; do
            pkg="$(dpkg-deb -f "$deb" Package)"
            ver="$(dpkg-deb -f "$deb" Version)"
            arch="$(dpkg-deb -f "$deb" Architecture)"
            sha="$(sha256sum "$deb" | awk '{print $1}')"
            printf '%s\t%s\t%s\t%s\t%s\n' "$pkg" "$ver" "$arch" "$(basename "$deb")" "$sha"
        done
    } > "$OUTPUT_DIR/backports-manifest.tsv"
    echo "[backports] wrote $OUTPUT_DIR/SHA256SUMS and backports-manifest.tsv"
}

main() {
    while (($# > 0)); do
        case "$1" in
            --arch)
                [[ $# -ge 2 ]] || die "--arch needs a value"
                case "$2" in
                    all) ARCHS=(amd64 arm64) ;;
                    amd64|arm64) ARCHS=("$2") ;;
                    *) die "invalid --arch: $2 (expected amd64, arm64 or all)" ;;
                esac
                shift 2
                ;;
            --package)
                [[ $# -ge 2 ]] || die "--package needs a value"
                case "$2" in
                    all) PACKAGES=(unbound tor openssh) ;;
                    unbound|tor|openssh) PACKAGES=("$2") ;;
                    *) die "invalid --package: $2 (expected unbound, tor, openssh or all)" ;;
                esac
                shift 2
                ;;
            --output-dir)
                [[ $# -ge 2 ]] || die "--output-dir needs a value"
                OUTPUT_DIR="$2"
                shift 2
                ;;
            --work-dir)
                [[ $# -ge 2 ]] || die "--work-dir needs a value"
                WORK_DIR="$2"
                shift 2
                ;;
            --prepare-only)
                PREPARE_ONLY=1
                shift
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

    for tool in curl dpkg-source dpkg-deb patch sha256sum; do
        need_tool "$tool"
    done

    mkdir -p "$OUTPUT_DIR" "$WORK_DIR"
    OUTPUT_DIR="$(cd "$OUTPUT_DIR" && pwd)"
    WORK_DIR="$(cd "$WORK_DIR" && pwd)"
    SRC_CACHE="$WORK_DIR/sources"
    LOG_DIR="$WORK_DIR/logs"
    mkdir -p "$SRC_CACHE" "$LOG_DIR"

    local pkg
    for pkg in "${PACKAGES[@]}"; do
        prepare_source "$pkg"
    done
    if [[ "$PREPARE_ONLY" == "1" ]]; then
        echo "[backports] sources prepared in $SRC_CACHE"
        exit 0
    fi

    need_tool docker
    docker info >/dev/null 2>&1 || die "docker daemon is not available"
    echo "[backports] using image $IMAGE (jobs=$JOBS)"
    local arch
    for arch in "${ARCHS[@]}"; do
        for pkg in "${PACKAGES[@]}"; do
            build_one "$arch" "$pkg"
        done
    done
    write_manifest
    echo "[backports] packages available in $OUTPUT_DIR (not published)"
}

main "$@"
