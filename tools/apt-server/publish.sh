#!/usr/bin/env bash
#
# Publish all .deb files from a source directory into the local signed APT
# repository. The repository is rebuilt from the source directory on every run
# (set EBLOCKER_APT_KEEP_OLD=1 to keep existing pool packages that are not in the
# source directory). The container serves the repository read-only, so files are
# synchronized in place instead of renaming the repository directory.
#
# SPDX-License-Identifier: EUPL-1.2

set -euo pipefail
umask 022

BASE_DIR="${EBLOCKER_APT_BASE:-/var/lib/eblocker-apt}"
KEYS_DIR="${EBLOCKER_APT_KEYS_DIR:-$BASE_DIR/keys}"
REPO_DIR="${EBLOCKER_APT_REPO_DIR:-$BASE_DIR/repo}"
SUITE="${EBLOCKER_APT_SUITE:-stable}"
COMPONENT="${EBLOCKER_APT_COMPONENT:-main}"
ARCH_RAW="${EBLOCKER_APT_ARCH:-amd64 arm64}"
KEEP_OLD="${EBLOCKER_APT_KEEP_OLD:-0}"
SOURCE_DIR="${EBLOCKER_APT_SOURCE_DIR:-/var/lib/eblocker-vm/debs}"

usage() {
    cat <<EOF
Usage: $(basename "$0") [SOURCE_DIR]

Build, sign and publish the local eBlocker APT repository.

Arguments:
  SOURCE_DIR   Directory containing .deb files
               (default: \$EBLOCKER_APT_SOURCE_DIR or /var/lib/eblocker-vm/debs)

Environment:
  EBLOCKER_APT_BASE        Base directory (default: /var/lib/eblocker-apt)
  EBLOCKER_APT_REPO_DIR    Published repository (default: \$EBLOCKER_APT_BASE/repo)
  EBLOCKER_APT_KEYS_DIR    Key directory (default: \$EBLOCKER_APT_BASE/keys)
  EBLOCKER_APT_SUITE       APT suite (default: stable)
  EBLOCKER_APT_COMPONENT   APT component (default: main)
  EBLOCKER_APT_ARCH        APT architectures, space- or comma-separated (default: amd64 arm64; allowed: amd64, arm64)
                           Architecture: all packages are included in every binary-$arch index
  EBLOCKER_APT_KEEP_OLD    1 = retain existing pool packages not in SOURCE_DIR
                           (default: 0 = replace repository snapshot)
EOF
}

die() {
    echo "publish: $*" >&2
    exit 1
}

if (($# > 1)); then
    usage >&2
    exit 2
fi

case "${1:-}" in
    -h|--help)
        usage
        exit 0
        ;;
    -*)
        die "unknown option: $1"
        ;;
    "")
        ;;
    *)
        SOURCE_DIR="$1"
        ;;
esac

case "$KEEP_OLD" in
    0|1) ;;
    *) die "EBLOCKER_APT_KEEP_OLD must be 0 or 1" ;;
esac

# Normalize and validate the configured architectures. Both whitespace and
# comma separated lists are accepted; duplicates are removed while preserving
# the requested order.
ARCHS=()
declare -A ARCH_SEEN=()
ARCH_TOKENS_RAW="${ARCH_RAW//,/ }"
read -r -a ARCH_TOKENS <<< "$ARCH_TOKENS_RAW"
for arch_token in "${ARCH_TOKENS[@]}"; do
    arch_token="${arch_token//[[:space:]]/}"
    [[ -n "$arch_token" ]] || continue
    case "$arch_token" in
        amd64|arm64) ;;
        *) die "unsupported architecture '$arch_token' in EBLOCKER_APT_ARCH (allowed: amd64, arm64)" ;;
    esac
    if [[ -z "${ARCH_SEEN[$arch_token]+x}" ]]; then
        ARCHS+=("$arch_token")
        ARCH_SEEN["$arch_token"]=1
    fi
done
((${#ARCHS[@]} > 0)) || die "EBLOCKER_APT_ARCH must contain at least one architecture (allowed: amd64, arm64)"
ARCHS_SPACE="${ARCHS[*]}"

[[ "$REPO_DIR" != "/" && "$REPO_DIR" != "$BASE_DIR" ]] || die "refusing unsafe repository path: $REPO_DIR"
[[ -d "$SOURCE_DIR" ]] || die "source directory not found: $SOURCE_DIR"

for tool in python3 dpkg-deb dpkg-scanpackages apt-ftparchive gpg gpgv gzip flock install mktemp sha256sum; do
    command -v "$tool" >/dev/null 2>&1 || die "required tool not found: $tool"
done

PRIVATE_KEY="$KEYS_DIR/eblocker-apt-private.asc"
PUBLIC_KEY_ASC="$KEYS_DIR/eblocker-apt-public.asc"
PUBLIC_KEYRING="$KEYS_DIR/eblocker-apt.gpg"
FINGERPRINT_FILE="$KEYS_DIR/fingerprint"

[[ -s "$PRIVATE_KEY" ]] || die "private signing key missing: $PRIVATE_KEY (run setup-server.sh first)"
[[ -s "$PUBLIC_KEY_ASC" ]] || die "public signing key missing: $PUBLIC_KEY_ASC"
[[ -s "$PUBLIC_KEYRING" ]] || die "public keyring missing: $PUBLIC_KEYRING"
[[ -s "$FINGERPRINT_FILE" ]] || die "key fingerprint file missing: $FINGERPRINT_FILE"

private_mode="$(stat -c '%a' "$PRIVATE_KEY")"
case "$private_mode" in
    400|600) ;;
    *) die "private signing key must not be accessible by group/others (mode $private_mode): $PRIVATE_KEY" ;;
esac

FINGERPRINT="$(tr -d '[:space:]' < "$FINGERPRINT_FILE")"
[[ "$FINGERPRINT" =~ ^[0-9A-F]{40}$ ]] || die "invalid fingerprint in $FINGERPRINT_FILE"

mkdir -p "$BASE_DIR"
exec 9>"$BASE_DIR/.publish.lock"
flock 9

WORK_DIR=""
GNUPGHOME_TMP=""
cleanup() {
    if [[ -n "$GNUPGHOME_TMP" && -d "$GNUPGHOME_TMP" ]]; then
        rm -rf "$GNUPGHOME_TMP"
    fi
    if [[ -n "$WORK_DIR" && -d "$WORK_DIR" ]]; then
        rm -rf "$WORK_DIR"
    fi
}
trap cleanup EXIT

WORK_DIR="$(mktemp -d "$BASE_DIR/.publish.XXXXXX")"
STAGE_DIR="$WORK_DIR/repo"
POOL_DIR="$STAGE_DIR/pool/$COMPONENT"
DIST_DIR="$STAGE_DIR/dists/$SUITE"

install -d -m 0755 "$STAGE_DIR" "$POOL_DIR" "$DIST_DIR"
for arch in "${ARCHS[@]}"; do
    install -d -m 0755 "$DIST_DIR/$COMPONENT/binary-$arch"
done

shopt -s nullglob

if [[ "$KEEP_OLD" == "1" && -d "$REPO_DIR/pool/$COMPONENT" ]]; then
    old_debs=("$REPO_DIR/pool/$COMPONENT"/*.deb)
    if ((${#old_debs[@]} > 0)); then
        for old_deb in "${old_debs[@]}"; do
            install -m 0644 "$old_deb" "$POOL_DIR/"
        done
    fi
fi

source_debs=("$SOURCE_DIR"/*.deb)
((${#source_debs[@]} > 0)) || die "no .deb files found in $SOURCE_DIR"
for deb in "${source_debs[@]}"; do
    install -m 0644 "$deb" "$POOL_DIR/"
done

# The Debian control Package, Version and Architecture must match the values in
# the .deb filename (<package>_<version>_<architecture>.deb). Debian omits a
# version epoch (for example "1:10.6p2...") from filenames while keeping it in
# the control Version field, so accept either the full control version or the
# epoch-free version in the filename. Packages files are generated directly by
# dpkg-scanpackages from the control metadata; reject mismatches instead of
# rewriting values, so APT, dpkg and filenames always agree.
POOL_TSV="$WORK_DIR/pool.tsv"
: > "$POOL_TSV"
shopt -s nullglob
pool_debs=("$POOL_DIR"/*.deb)
shopt -u nullglob
((${#pool_debs[@]} > 0)) || die "no staged .deb files found in $POOL_DIR"
for deb in "${pool_debs[@]}"; do
    deb_name="$(basename "$deb")"
    deb_base="$(basename "$deb" .deb)"
    IFS='_' read -r deb_pkg deb_filever deb_arch extra <<< "$deb_base"
    if [[ -z "$deb_pkg" || -z "$deb_filever" || -z "$deb_arch" || -n "${extra:-}" ]]; then
        die "unexpected .deb filename format: $deb_name"
    fi
    if [[ ! "$deb_pkg" =~ ^[a-z0-9][a-z0-9+.-]+$ ]]; then
        die "unexpected package name in .deb filename: $deb_name"
    fi
    case "$deb_arch" in
        all|amd64|arm64) ;;
        *) die "unsupported package architecture '$deb_arch' in $deb_name (allowed: all, amd64, arm64)" ;;
    esac
    if [[ "$deb_arch" != "all" && -z "${ARCH_SEEN[$deb_arch]+x}" ]]; then
        die "package $deb_name architecture $deb_arch is not configured in EBLOCKER_APT_ARCH ($ARCHS_SPACE)"
    fi
    control_pkg="$(dpkg-deb -f "$deb" Package)"
    control_ver="$(dpkg-deb -f "$deb" Version)"
    control_arch="$(dpkg-deb -f "$deb" Architecture)"
    control_filever="${control_ver#*:}"
    if [[ "$control_pkg" != "$deb_pkg" || ( "$control_ver" != "$deb_filever" && "$control_filever" != "$deb_filever" ) || "$control_arch" != "$deb_arch" ]]; then
        die "package metadata mismatch for $deb_name: Package=$control_pkg Version=$control_ver Architecture=$control_arch"
    fi
    printf '%s\t%s\t%s\t%s\n' "$deb_name" "$deb_pkg" "$control_ver" "$deb_arch" >> "$POOL_TSV"
done

for arch in "${ARCHS[@]}"; do
    scan_log="$WORK_DIR/dpkg-scanpackages-$arch.log"
    packages_raw="$WORK_DIR/Packages-$arch.raw"
    packages_file="$DIST_DIR/$COMPONENT/binary-$arch/Packages"
    if ! (
        cd "$STAGE_DIR"
        dpkg-scanpackages --arch "$arch" "pool/$COMPONENT" /dev/null > "$packages_raw" 2> "$scan_log"
    ); then
        cat "$scan_log" >&2
        die "dpkg-scanpackages failed for architecture $arch"
    fi
    install -m 0644 "$packages_raw" "$packages_file"
    if ! grep -q '^Package:' "$packages_file"; then
        die "generated Packages file for architecture $arch is empty"
    fi
    gzip -9 -n -c "$packages_file" > "$DIST_DIR/$COMPONENT/binary-$arch/Packages.gz"
done

# Validate every generated index: no duplicate Package/Version/Architecture
# entries, every pool .deb is present in its matching index(es), every
# Architecture: all package is present in all configured indexes, and no index
# contains foreign-architecture packages.
if ! python3 - "$DIST_DIR" "$COMPONENT" "$POOL_TSV" "${ARCHS[@]}" > "$WORK_DIR/index-check.log" 2>&1 <<'PYCHECK'
import os
import sys

dist_dir, component, pool_tsv = sys.argv[1:4]
architectures = sys.argv[4:]

pool = []
with open(pool_tsv, encoding="utf-8") as fh:
    for raw in fh:
        raw = raw.rstrip("\n")
        if not raw:
            continue
        filename, pkg, version, arch = raw.split("\t")
        pool.append({"filename": filename, "package": pkg, "version": version, "architecture": arch})
pool_by_filename = {entry["filename"]: entry for entry in pool}


def parse_index(path):
    entries = []
    current = {}
    with open(path, encoding="utf-8") as fh:
        for raw in fh:
            line = raw.rstrip("\n")
            if not line:
                if current:
                    entries.append(current)
                    current = {}
                continue
            if line[0] in " \t" or ":" not in line:
                continue
            key, value = line.split(":", 1)
            current[key.strip()] = value.strip()
        if current:
            entries.append(current)
    return entries


index_by_arch = {}
for arch in architectures:
    index_path = os.path.join(dist_dir, component, f"binary-{arch}", "Packages")
    entries = parse_index(index_path)
    if not entries:
        raise SystemExit(f"Packages index for architecture {arch} is empty")
    seen = set()
    by_filename = {}
    for entry in entries:
        pkg = entry.get("Package")
        version = entry.get("Version")
        entry_arch = entry.get("Architecture")
        filename = entry.get("Filename")
        if not pkg or not version or not entry_arch or not filename:
            raise SystemExit(f"{arch}: incomplete Packages stanza: {entry!r}")
        key = (pkg, version, entry_arch)
        if key in seen:
            raise SystemExit(f"{arch}: duplicate package entry {pkg} {version} {entry_arch}")
        seen.add(key)
        prefix = f"pool/{component}/"
        if not filename.startswith(prefix):
            raise SystemExit(f"{arch}: unexpected Filename {filename!r}")
        base = filename[len(prefix):]
        pool_entry = pool_by_filename.get(base)
        if pool_entry is None:
            raise SystemExit(f"{arch}: Packages entry references unknown pool file {base}")
        if (pool_entry["package"], pool_entry["version"], pool_entry["architecture"]) != key:
            raise SystemExit(f"{arch}: metadata mismatch for pool file {base}: {key}")
        if entry_arch != "all" and entry_arch != arch:
            raise SystemExit(f"{arch}: foreign architecture package {pkg} ({entry_arch}) in index")
        if base in by_filename:
            raise SystemExit(f"{arch}: pool file {base} listed more than once")
        by_filename[base] = entry
    expected = {
        entry["filename"]
        for entry in pool
        if entry["architecture"] == "all" or entry["architecture"] == arch
    }
    if set(by_filename) != expected:
        missing = sorted(expected - set(by_filename))
        extra = sorted(set(by_filename) - expected)
        raise SystemExit(f"{arch}: index/pool mismatch: missing={missing} extra={extra}")
    index_by_arch[arch] = by_filename

all_pool_files = {entry["filename"] for entry in pool if entry["architecture"] == "all"}
for arch in architectures:
    missing_all = sorted(all_pool_files - set(index_by_arch[arch]))
    if missing_all:
        raise SystemExit(f"{arch}: Architecture: all packages missing from index: {missing_all}")

for arch in architectures:
    print(f"validated binary-{arch}: {len(index_by_arch[arch])} package entr" + ("y" if len(index_by_arch[arch]) == 1 else "ies"))
PYCHECK
then
    cat "$WORK_DIR/index-check.log" >&2
    die "Packages index validation failed"
fi

RELEASE_FILE="$DIST_DIR/Release"
(
    cd "$DIST_DIR"
    apt-ftparchive \
        -o "APT::FTPArchive::Release::Origin=eBlocker" \
        -o "APT::FTPArchive::Release::Label=eBlocker Local APT Repository" \
        -o "APT::FTPArchive::Release::Suite=$SUITE" \
        -o "APT::FTPArchive::Release::Codename=$SUITE" \
        -o "APT::FTPArchive::Release::Architectures=$ARCHS_SPACE" \
        -o "APT::FTPArchive::Release::Components=$COMPONENT" \
        -o "APT::FTPArchive::Release::Description=Local eBlocker package repository for development and integration testing" \
        release . > "$WORK_DIR/Release"
)
install -m 0644 "$WORK_DIR/Release" "$RELEASE_FILE"

grep -Fxq "Architectures: $ARCHS_SPACE" "$RELEASE_FILE" || die "Release file has unexpected Architectures header (expected: $ARCHS_SPACE)"
for arch in "${ARCHS[@]}"; do
    grep -Fq "$COMPONENT/binary-$arch/Packages" "$RELEASE_FILE" || die "Release file does not reference $COMPONENT/binary-$arch/Packages"
    grep -Fq "$COMPONENT/binary-$arch/Packages.gz" "$RELEASE_FILE" || die "Release file does not reference $COMPONENT/binary-$arch/Packages.gz"
done

# Only public key material is published.
install -m 0644 "$PUBLIC_KEYRING" "$STAGE_DIR/eblocker-apt.gpg"
install -m 0644 "$PUBLIC_KEY_ASC" "$STAGE_DIR/eblocker-apt.asc"

GNUPGHOME_TMP="$(mktemp -d "$BASE_DIR/.gnupg.XXXXXX")"
chmod 0700 "$GNUPGHOME_TMP"
if ! gpg --homedir "$GNUPGHOME_TMP" --batch --quiet --no-tty --import "$PRIVATE_KEY" >/dev/null 2>&1; then
    die "failed to import signing key from $PRIVATE_KEY"
fi

if ! gpg --homedir "$GNUPGHOME_TMP" --batch --no-tty --with-colons --list-secret-keys "$FINGERPRINT" 2>/dev/null \
    | awk -F: '$1 == "sec" { found = 1 } END { exit !found }'; then
    die "signing key $FINGERPRINT not found in private key file"
fi

SIGN_ARGS=(
    --homedir "$GNUPGHOME_TMP"
    --batch
    --yes
    --no-tty
    --pinentry-mode loopback
    --passphrase ""
    --local-user "$FINGERPRINT"
    --digest-algo SHA256
)

if ! gpg "${SIGN_ARGS[@]}" --clearsign --output "$DIST_DIR/InRelease" "$RELEASE_FILE" >/dev/null 2>"$WORK_DIR/gpg-sign.log"; then
    cat "$WORK_DIR/gpg-sign.log" >&2
    die "failed to create InRelease"
fi
if ! gpg "${SIGN_ARGS[@]}" --armor --detach-sign --output "$DIST_DIR/Release.gpg" "$RELEASE_FILE" >/dev/null 2>"$WORK_DIR/gpg-sign.log"; then
    cat "$WORK_DIR/gpg-sign.log" >&2
    die "failed to create Release.gpg"
fi

if ! gpgv --keyring "$PUBLIC_KEYRING" "$DIST_DIR/InRelease" >/dev/null 2>"$WORK_DIR/gpgv-inrelease.log"; then
    cat "$WORK_DIR/gpgv-inrelease.log" >&2
    die "gpgv verification of InRelease failed"
fi
if ! gpgv --keyring "$PUBLIC_KEYRING" "$DIST_DIR/Release.gpg" "$RELEASE_FILE" >/dev/null 2>"$WORK_DIR/gpgv-release.log"; then
    cat "$WORK_DIR/gpgv-release.log" >&2
    die "gpgv verification of Release.gpg failed"
fi

install -d -m 0755 "$REPO_DIR"
find "$REPO_DIR" -mindepth 1 -delete
cp -a "$STAGE_DIR/." "$REPO_DIR/"
chmod -R a+rX "$REPO_DIR"

echo "Published $(basename "$REPO_DIR") from $SOURCE_DIR"
echo "  Repository: $REPO_DIR"
echo "  Suite:      $SUITE/$COMPONENT"
echo "  Architectures: $ARCHS_SPACE"
echo "  Signing key fingerprint: $FINGERPRINT"
for arch in "${ARCHS[@]}"; do
    packages_file="$DIST_DIR/$COMPONENT/binary-$arch/Packages"
    stanza_count="$(grep -c '^Package:' "$packages_file")"
    echo "  Index $COMPONENT/binary-$arch ($stanza_count package(s)):"
    awk -F': ' '
        /^Package:/ { pkg = $2 }
        /^Version:/ { ver = $2 }
        /^Architecture:/ { pkg_arch = $2 }
        /^SHA256:/ {
            printf "    %-32s %-24s %-5s %s\n", pkg, ver, pkg_arch, $2
        }
    ' "$packages_file"
done
