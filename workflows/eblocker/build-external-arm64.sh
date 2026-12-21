#!/usr/bin/env bash
# Build the arm64-native eBlocker packages on an x86_64 Debian/Ubuntu host:
#   - eblocker-network-tools (C, Architecture: arm64)
#   - eblocker-squid          (C++, Architecture: arm64)
#
# The packages are built inside a temporary Debian 12 (bookworm) arm64 chroot
# created with debootstrap/qemu-debootstrap and executed through qemu-user
# (binfmt_misc). On newer Ubuntu releases qemu-user-static is a virtual package
# provided by qemu-user-binfmt (providing qemu-aarch64 instead of
# qemu-aarch64-static) and qemu-debootstrap is absent; the script supports both
# layouts once the qemu-aarch64 binfmt handler is enabled.
# eblocker-coredns is built on the host with Go (see
# build-external-packages.sh) and eblocker-squid-common is Architecture: all,
# so it is intentionally not copied by this helper (the amd64 job provides it).
# eblocker-tls-forwarder is also not a separate package: Maven cross-builds
# both its amd64 and arm64 static binaries into the Architecture: all
# eblocker-icapserver package in the app job (Go version from
# eblocker-tls-forwarder/go.mod).
#
# The script must run as root because it mounts /proc, /sys, /dev and /dev/pts
# inside the chroot and removes the temporary chroot on exit. It never modifies
# tracked repository files or system packages on the host.
#
# Environment:
#   EBLOCKER_DEB_OUTPUT_DIR       output directory (default: <repo>/release-assets)
#   EBLOCKER_ARM64_MIRROR         Debian mirror (default: http://ftp.de.debian.org/debian)
#   EBLOCKER_ARM64_KEEP_WORK_DIR  1 = keep the temporary chroot for debugging
#
# Usage: build-external-arm64.sh [--check] [--help]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"
MIRROR="${EBLOCKER_ARM64_MIRROR:-http://ftp.de.debian.org/debian}"
DEBIAN_KEYRING="${EBLOCKER_ARM64_KEYRING:-/usr/share/keyrings/debian-archive-keyring.gpg}"
KEEP_WORK_DIR="${EBLOCKER_ARM64_KEEP_WORK_DIR:-0}"
MODE=build
WORK_DIR=""
CHROOT=""
SHIM_DIR=""

usage() {
    cat <<'EOF'
Usage: build-external-arm64.sh [--check] [--help]

Build arm64 Debian 12 (bookworm) packages for eblocker-network-tools and
eblocker-squid inside a temporary qemu-user chroot and copy only the arm64
.deb files into EBLOCKER_DEB_OUTPUT_DIR.

Options:
  --check   Verify prerequisites (root, tools, keyring, source trees,
            qemu-aarch64 binfmt handler) without creating a chroot.
  --help    Show this help.

Environment:
  EBLOCKER_DEB_OUTPUT_DIR       output directory (default: <repo>/release-assets)
  EBLOCKER_ARM64_MIRROR         Debian mirror (default: http://ftp.de.debian.org/debian)
  EBLOCKER_ARM64_KEYRING        Debian archive keyring (default:
                                /usr/share/keyrings/debian-archive-keyring.gpg)
  EBLOCKER_ARM64_KEEP_WORK_DIR  1 = keep the temporary chroot for debugging
  TMPDIR                        base directory for the temporary chroot (/tmp)

Host prerequisites (Debian/Ubuntu):
  qemu-user-static, or on newer Ubuntu releases qemu-user-binfmt /
  qemu-user-binfmt-hwe (provides qemu-aarch64 and binfmt registration;
  qemu-debootstrap is not required), plus binfmt-support debootstrap
  fakeroot debian-archive-keyring ca-certificates curl gpgv

The script needs root (use sudo). It builds eblocker-squid including its test
suite under qemu-user, which can take several hours on a 4-core runner.
EOF
}

die() {
    echo "[arm64] error: $*" >&2
    exit 1
}

cleanup() {
    local status=$?
    local mp
    local still_mounted=0
    trap - EXIT INT TERM
    set +e
    if [[ -n "$CHROOT" && -d "$CHROOT" ]]; then
        for mp in "$CHROOT/dev/pts" "$CHROOT/dev" "$CHROOT/sys" "$CHROOT/proc"; do
            if mountpoint -q "$mp" >/dev/null 2>&1; then
                umount "$mp" >/dev/null 2>&1 || umount -l "$mp" >/dev/null 2>&1 || true
            fi
            if mountpoint -q "$mp" >/dev/null 2>&1; then
                echo "[arm64] warning: could not unmount $mp" >&2
                still_mounted=1
            fi
        done
    fi
    if [[ -n "$WORK_DIR" && -d "$WORK_DIR" ]]; then
        if [[ "$KEEP_WORK_DIR" == "1" || "$still_mounted" == "1" ]]; then
            echo "[arm64] keeping temporary work directory: $WORK_DIR" >&2
        else
            rm -rf -- "$WORK_DIR"
        fi
    fi
    exit "$status"
}

check_root() {
    if [[ "${EUID}" -ne 0 ]]; then
        die "must be run as root (use sudo)"
    fi
}

check_tools() {
    local tool
    for tool in awk chroot cp curl debootstrap dpkg-deb gpgv install \
        mount mountpoint mktemp nproc umount; do
        command -v "$tool" >/dev/null 2>&1 || die "required tool not found: $tool"
    done
    if ! command -v qemu-aarch64-static >/dev/null 2>&1 && ! command -v qemu-aarch64 >/dev/null 2>&1; then
        die "required QEMU user binary not found: qemu-aarch64-static or qemu-aarch64 (install qemu-user-static or qemu-user-binfmt)"
    fi
    [[ -r "$DEBIAN_KEYRING" ]] || die "Debian archive keyring not found: $DEBIAN_KEYRING (install debian-archive-keyring)"
    [[ -f "$ROOT_DIR/subprojects/eblocker-network-tools/debian/control" ]] || die "missing subprojects/eblocker-network-tools"
    [[ -f "$ROOT_DIR/subprojects/eblocker-squid/debian/control" ]] || die "missing subprojects/eblocker-squid"
}

ensure_binfmt() {
    local entry=/proc/sys/fs/binfmt_misc/qemu-aarch64
    local interpreter
    local conf line
    local -a confs=(
        /usr/lib/binfmt.d/qemu-aarch64.conf
        /usr/share/qemu/binfmt.d/qemu-aarch64.conf
    )

    if [[ -r "$entry" ]] && grep -qx 'enabled' "$entry"; then
        :
    else
        if ! mountpoint -q /proc/sys/fs/binfmt_misc >/dev/null 2>&1; then
            mount -t binfmt_misc binfmt_misc /proc/sys/fs/binfmt_misc >/dev/null 2>&1 || true
        fi
        if command -v update-binfmts >/dev/null 2>&1; then
            update-binfmts --enable qemu-aarch64 >/dev/null 2>&1 || true
        fi
        if [[ ! -r "$entry" ]] || ! grep -qx 'enabled' "$entry"; then
            if command -v systemctl >/dev/null 2>&1; then
                systemctl restart systemd-binfmt >/dev/null 2>&1 || true
            fi
        fi
        if [[ ! -r "$entry" ]] || ! grep -qx 'enabled' "$entry"; then
            for conf in "${confs[@]}"; do
                [[ -r "$conf" ]] || continue
                while IFS= read -r line; do
                    [[ -n "$line" && "$line" != \#* ]] || continue
                    { printf '%s\n' "$line" > /proc/sys/fs/binfmt_misc/register; } 2>/dev/null || true
                done < "$conf"
                break
            done
        fi
        if [[ ! -r "$entry" ]] || ! grep -qx 'enabled' "$entry"; then
            die "qemu-aarch64 binfmt handler is not enabled (install qemu-user-static, or qemu-user-binfmt/qemu-user-binfmt-hwe on newer Ubuntu, and binfmt-support)"
        fi
    fi
    interpreter="$(awk '/^interpreter / {print $2; exit}' "$entry")"
    if [[ -z "$interpreter" || ! -x "$interpreter" ]]; then
        die "qemu-aarch64 binfmt interpreter is missing or not executable: ${interpreter:-<none>}"
    fi
}

create_wget_shim() {
    SHIM_DIR="$WORK_DIR/bin"
    mkdir -p "$SHIM_DIR"
    cat > "$SHIM_DIR/wget" <<'SHIM'
#!/usr/bin/env bash
# wget-compatible shim for debootstrap: uses curl with retries and stall
# detection because plain wget downloads to Debian mirrors can stall.
set -euo pipefail

out=""
ua="Wget"
urls=()
while (($# > 0)); do
    case "$1" in
        -O)
            [[ $# -ge 2 ]] || { echo "wget shim: -O needs an argument" >&2; exit 2; }
            out="$2"
            shift 2
            ;;
        -O*)
            out="${1#-O}"
            shift
            ;;
        -U)
            [[ $# -ge 2 ]] || { echo "wget shim: -U needs an argument" >&2; exit 2; }
            ua="$2"
            shift 2
            ;;
        --)
            shift
            while (($# > 0)); do
                urls+=("$1")
                shift
            done
            ;;
        --quiet|--no-verbose|--no-check-certificate)
            shift
            ;;
        --*|-q|-nv)
            shift
            ;;
        -*)
            shift
            ;;
        *)
            urls+=("$1")
            shift
            ;;
    esac
done
if ((${#urls[@]} == 0)); then
    echo "wget shim: missing URL" >&2
    exit 2
fi
curl_args=(
    --fail --silent --show-error --location
    --retry 8 --retry-all-errors --retry-delay 1
    --connect-timeout 10 --max-time 600
    --speed-limit 1024 --speed-time 15
    --user-agent "$ua"
)
if [[ -n "$out" ]]; then
    exec curl "${curl_args[@]}" -o "$out" "${urls[@]}"
fi
exec curl "${curl_args[@]}" "${urls[@]}"
SHIM
    chmod 0755 "$SHIM_DIR/wget"
}

run_debootstrap() {
    local -a bootstrap_cmd
    if command -v qemu-debootstrap >/dev/null 2>&1; then
        bootstrap_cmd=(qemu-debootstrap)
    else
        # Newer Ubuntu releases dropped qemu-debootstrap; plain debootstrap
        # works directly once the qemu-aarch64 binfmt handler is enabled.
        bootstrap_cmd=(debootstrap)
    fi
    echo "[arm64] bootstrapping Debian 12 (bookworm) arm64 chroot: $CHROOT"
    DEBIAN_FRONTEND=noninteractive LANG=C LC_ALL=C PATH="$SHIM_DIR:$PATH" \
        "${bootstrap_cmd[@]}" --arch=arm64 --variant=minbase --components=main \
        --keyring="$DEBIAN_KEYRING" bookworm "$CHROOT" "$MIRROR"
}

mount_chroot_filesystems() {
    mkdir -p "$CHROOT/proc" "$CHROOT/sys" "$CHROOT/dev/pts"
    if ! mountpoint -q "$CHROOT/proc" >/dev/null 2>&1; then
        mount -t proc proc "$CHROOT/proc"
    fi
    if ! mountpoint -q "$CHROOT/sys" >/dev/null 2>&1; then
        mount --bind /sys "$CHROOT/sys"
    fi
    if ! mountpoint -q "$CHROOT/dev" >/dev/null 2>&1; then
        mount --bind /dev "$CHROOT/dev"
    fi
    if ! mountpoint -q "$CHROOT/dev/pts" >/dev/null 2>&1; then
        mount --bind /dev/pts "$CHROOT/dev/pts"
    fi
}

configure_chroot() {
    cp -L /etc/resolv.conf "$CHROOT/etc/resolv.conf"
    mkdir -p "$CHROOT/usr/sbin" "$CHROOT/etc/apt/apt.conf.d"
    cat > "$CHROOT/usr/sbin/policy-rc.d" <<'EOF'
#!/bin/sh
exit 101
EOF
    chmod 0755 "$CHROOT/usr/sbin/policy-rc.d"
    cat > "$CHROOT/etc/apt/apt.conf.d/99local-timeouts" <<'EOF'
Acquire::http::Timeout "20";
Acquire::https::Timeout "20";
Acquire::Retries "5";
Acquire::http::Pipeline-Depth "0";
EOF
    echo "[arm64] configured policy-rc.d, APT timeouts and resolv.conf in chroot"
}

copy_sources() {
    mkdir -p "$CHROOT/build"
    cp -a "$ROOT_DIR/subprojects/eblocker-network-tools" "$CHROOT/build/network-tools"
    cp -a "$ROOT_DIR/subprojects/eblocker-squid" "$CHROOT/build/squid"
}

chroot_run() {
    local -a env_args=(
        -i
        PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
        HOME=/root
        LANG=C
        LC_ALL=C
        DEBIAN_FRONTEND=noninteractive
    )
    local var
    for var in http_proxy https_proxy no_proxy HTTP_PROXY HTTPS_PROXY NO_PROXY; do
        if [[ -n "${!var:-}" ]]; then
            env_args+=("$var=${!var}")
        fi
    done
    chroot "$CHROOT" env "${env_args[@]}" "$@"
}

install_build_tools() {
    echo "[arm64] installing build tools and network-tools Build-Depends in chroot"
    chroot_run apt-get update
    chroot_run apt-get install -y --no-install-recommends \
        build-essential debhelper devscripts dpkg-dev equivs fakeroot quilt \
        ca-certificates file binutils gcc g++ \
        libnet1-dev libpcap-dev libhiredis-dev
    if ! chroot_run getent group icapd >/dev/null 2>&1; then
        chroot_run groupadd --system icapd
    fi
    echo "[arm64] installing squid Build-Depends via mk-build-deps in chroot"
    chroot_run bash -c 'cd /build/squid && exec mk-build-deps --install --remove --tool "apt-get -y --no-install-recommends" debian/control'
}

build_network_tools() {
    echo "[arm64] building eblocker-network-tools in chroot"
    chroot_run sh -c 'cd /build/network-tools && exec dpkg-buildpackage -us -uc -b'
}

build_squid() {
    local jobs
    jobs="$(nproc)"
    if [[ ! "$jobs" =~ ^[0-9]+$ || "$jobs" -lt 1 ]]; then
        jobs=1
    fi
    echo "[arm64] building eblocker-squid in chroot with -j$jobs (this can take hours under QEMU)"
    chroot_run sh -c "cd /build/squid && exec dpkg-buildpackage -us -uc -b -j${jobs}"
}

install_arm64_deb() {
    local package="$1"
    local -a matches=()
    local src pkg version arch base
    shopt -s nullglob
    matches=("$CHROOT/build/${package}_"*"_arm64.deb")
    shopt -u nullglob
    if ((${#matches[@]} != 1)); then
        die "expected exactly one ${package}_*_arm64.deb in $CHROOT/build, found ${#matches[@]}"
    fi
    src="${matches[0]}"
    pkg="$(dpkg-deb -f "$src" Package)"
    version="$(dpkg-deb -f "$src" Version)"
    arch="$(dpkg-deb -f "$src" Architecture)"
    [[ "$pkg" == "$package" ]] || die "unexpected package in $src: $pkg (expected $package)"
    [[ "$arch" == "arm64" ]] || die "unexpected architecture in $src: $arch (expected arm64)"
    base="$(basename "$src")"
    [[ "$base" == "${pkg}_${version}_${arch}.deb" ]] || die "filename/control mismatch: $src (Package=$pkg Version=$version Architecture=$arch)"
    install -m 0644 "$src" "$OUTPUT_DIR/$base"
    echo "[arm64] built $OUTPUT_DIR/$base ($(stat -c '%s' "$OUTPUT_DIR/$base") bytes)"
}

main() {
    while (($# > 0)); do
        case "$1" in
            -h|--help)
                usage
                exit 0
                ;;
            --check)
                MODE=check
                shift
                ;;
            *)
                echo "unknown argument: $1" >&2
                usage >&2
                exit 2
                ;;
        esac
    done

    check_root
    check_tools
    ensure_binfmt

    if [[ "$MODE" == "check" ]]; then
        echo "[arm64] prerequisites OK: root, tools, Debian keyring, qemu-aarch64 binfmt, source trees"
        exit 0
    fi

    OUTPUT_DIR="${EBLOCKER_DEB_OUTPUT_DIR:-$ROOT_DIR/release-assets}"
    mkdir -p "$OUTPUT_DIR"
    OUTPUT_DIR="$(cd "$OUTPUT_DIR" && pwd)"

    local tmp_base="${TMPDIR:-/tmp}"
    mkdir -p "$tmp_base"
    WORK_DIR="$(mktemp -d "${tmp_base%/}/eblocker-arm64-build.XXXXXX")"
    WORK_DIR="$(cd "$WORK_DIR" && pwd)"
    CHROOT="$WORK_DIR/bookworm-arm64"
    trap cleanup EXIT
    trap 'exit 130' INT
    trap 'exit 143' TERM

    create_wget_shim
    run_debootstrap
    mount_chroot_filesystems
    configure_chroot
    copy_sources
    install_build_tools
    build_network_tools
    build_squid
    install_arm64_deb eblocker-network-tools
    install_arm64_deb eblocker-squid
    if compgen -G "$CHROOT/build/eblocker-squid-common_*_all.deb" >/dev/null; then
        echo "[arm64] note: eblocker-squid-common (all) was built in the chroot but not copied; the amd64 job provides it"
    fi
    echo "[arm64] arm64 packages written to $OUTPUT_DIR"
}

main "$@"
