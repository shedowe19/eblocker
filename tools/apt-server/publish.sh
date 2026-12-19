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
ARCH="${EBLOCKER_APT_ARCH:-amd64}"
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
  EBLOCKER_APT_ARCH        APT architecture (default: amd64; includes _all)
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

[[ "$REPO_DIR" != "/" && "$REPO_DIR" != "$BASE_DIR" ]] || die "refusing unsafe repository path: $REPO_DIR"
[[ -d "$SOURCE_DIR" ]] || die "source directory not found: $SOURCE_DIR"

for tool in dpkg-deb dpkg-scanpackages apt-ftparchive gpg gpgv gzip flock install mktemp sha256sum; do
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
BINARY_DIR="$DIST_DIR/$COMPONENT/binary-$ARCH"

install -d -m 0755 "$STAGE_DIR" "$POOL_DIR" "$BINARY_DIR"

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

scan_log="$WORK_DIR/dpkg-scanpackages.log"
if ! (
    cd "$STAGE_DIR"
    dpkg-scanpackages --arch "$ARCH" "pool/$COMPONENT" /dev/null > "$WORK_DIR/Packages.raw" 2> "$scan_log"
); then
    cat "$scan_log" >&2
    die "dpkg-scanpackages failed"
fi

PACKAGES_FILE="$BINARY_DIR/Packages"

# The Debian control Version must equal the version in the .deb filename
# (<package>_<version>_<architecture>.deb). Packages is generated directly by
# dpkg-scanpackages from the control metadata; reject mismatches instead of
# rewriting package versions, so APT, dpkg and filenames always agree.
for deb in "$POOL_DIR"/*.deb; do
    deb_base="$(basename "$deb" .deb)"
    IFS='_' read -r deb_pkg deb_filever deb_arch extra <<< "$deb_base"
    if [[ -z "$deb_pkg" || -z "$deb_filever" || -z "$deb_arch" || -n "${extra:-}" ]]; then
        die "unexpected .deb filename format: $(basename "$deb")"
    fi
    control_pkg="$(dpkg-deb -f "$deb" Package)"
    control_ver="$(dpkg-deb -f "$deb" Version)"
    if [[ "$control_pkg" != "$deb_pkg" || "$control_ver" != "$deb_filever" ]]; then
        die "package metadata mismatch for $(basename "$deb"): Package=$control_pkg Version=$control_ver"
    fi
done
install -m 0644 "$WORK_DIR/Packages.raw" "$PACKAGES_FILE"

if ! grep -q '^Package:' "$PACKAGES_FILE"; then
    die "generated Packages file is empty"
fi

duplicates="$(awk '/^Package:/{p=$2} /^Version:/{v=$2} /^Architecture:/{print p " " v " " $2}' "$PACKAGES_FILE" | sort | uniq -d)"
[[ -z "$duplicates" ]] || die "duplicate package entries in Packages: $duplicates"

stanza_count="$(grep -c '^Package:' "$PACKAGES_FILE")"
staged_count="$(find "$POOL_DIR" -maxdepth 1 -type f -name '*.deb' | wc -l | tr -d '[:space:]')"
if [[ "$stanza_count" != "$staged_count" ]]; then
    die "Packages entries ($stanza_count) do not match staged .deb files ($staged_count)"
fi

gzip -9 -n -c "$PACKAGES_FILE" > "$BINARY_DIR/Packages.gz"

RELEASE_FILE="$DIST_DIR/Release"
(
    cd "$DIST_DIR"
    apt-ftparchive \
        -o "APT::FTPArchive::Release::Origin=eBlocker" \
        -o "APT::FTPArchive::Release::Label=eBlocker Local APT Repository" \
        -o "APT::FTPArchive::Release::Suite=$SUITE" \
        -o "APT::FTPArchive::Release::Codename=$SUITE" \
        -o "APT::FTPArchive::Release::Architectures=$ARCH" \
        -o "APT::FTPArchive::Release::Components=$COMPONENT" \
        -o "APT::FTPArchive::Release::Description=Local eBlocker package repository for development and integration testing" \
        release . > "$WORK_DIR/Release"
)
install -m 0644 "$WORK_DIR/Release" "$RELEASE_FILE"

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
echo "  Suite:      $SUITE/$COMPONENT ($ARCH)"
echo "  Signing key fingerprint: $FINGERPRINT"
echo "  Packages:"
awk -F': ' '
    /^Package:/ { pkg = $2 }
    /^Version:/ { ver = $2 }
    /^Architecture:/ { arch = $2 }
    /^SHA256:/ {
        printf "    %-32s %-24s %-5s %s\n", pkg, ver, arch, $2
    }
' "$PACKAGES_FILE"
