#!/usr/bin/env bash
#
# Isolated test for tools/apt-server/publish.sh multiarch support.
# Uses a temporary GPG test key and synthetic .deb packages in a temporary
# directory; production APT directories are never touched.
#
# SPDX-License-Identifier: EUPL-1.2

set -euo pipefail
umask 022

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
PUBLISH_SCRIPT="$REPO_ROOT/tools/apt-server/publish.sh"

PASS_COUNT=0
TMP_ROOT=""

fail() {
    printf 'FAIL: %s\n' "$*" >&2
    exit 1
}

pass() {
    PASS_COUNT=$((PASS_COUNT + 1))
    printf 'PASS: %s\n' "$*"
}

cleanup() {
    local rc=$?
    trap - EXIT
    if [[ -n "${TMP_ROOT:-}" && -d "$TMP_ROOT" ]]; then
        rm -rf "$TMP_ROOT"
    fi
    exit "$rc"
}

[[ -x "$PUBLISH_SCRIPT" ]] || { echo "missing executable $PUBLISH_SCRIPT" >&2; exit 1; }

mkdir -p /tmp/opencode
TMP_ROOT="$(mktemp -d /tmp/opencode/apt-publish-multiarch.XXXXXX)"
chmod 0700 "$TMP_ROOT"
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

KEY_DIR="$TMP_ROOT/keys"
GNUPG_HOME="$TMP_ROOT/gnupg"
mkdir -p "$KEY_DIR" "$GNUPG_HOME"
chmod 0700 "$KEY_DIR" "$GNUPG_HOME"

echo "== apt-publish multiarch test environment: $TMP_ROOT =="

cat > "$TMP_ROOT/keyparams" <<'KEYPARAMS'
%no-protection
Key-Type: RSA
Key-Length: 2048
Key-Usage: sign
Name-Real: eBlocker APT Multiarch Test Key
Name-Email: apt-multiarch-test@example.invalid
Expire-Date: 0
%commit
KEYPARAMS
if ! gpg --homedir "$GNUPG_HOME" --batch --no-tty --pinentry-mode loopback --passphrase '' \
    --gen-key "$TMP_ROOT/keyparams" >/dev/null 2>"$TMP_ROOT/gpg-gen.log"; then
    cat "$TMP_ROOT/gpg-gen.log" >&2
    fail "temporary GPG test key generation failed"
fi
FINGERPRINT="$(gpg --homedir "$GNUPG_HOME" --batch --with-colons --list-secret-keys 2>/dev/null \
    | awk -F: '$1 == "fpr" { print $10; exit }')"
[[ "$FINGERPRINT" =~ ^[0-9A-F]{40}$ ]] || fail "could not determine temporary GPG test key fingerprint"
(
    umask 077
    gpg --homedir "$GNUPG_HOME" --batch --no-tty --pinentry-mode loopback --passphrase '' \
        --armor --export-secret-keys "$FINGERPRINT" > "$KEY_DIR/eblocker-apt-private.asc"
)
gpg --homedir "$GNUPG_HOME" --batch --quiet --armor --export "$FINGERPRINT" > "$KEY_DIR/eblocker-apt-public.asc"
gpg --homedir "$GNUPG_HOME" --batch --quiet --export "$FINGERPRINT" > "$KEY_DIR/eblocker-apt.gpg"
printf '%s\n' "$FINGERPRINT" > "$KEY_DIR/fingerprint"
chmod 0600 "$KEY_DIR/eblocker-apt-private.asc"
chmod 0644 "$KEY_DIR/eblocker-apt-public.asc" "$KEY_DIR/eblocker-apt.gpg" "$KEY_DIR/fingerprint"
rm -rf "$GNUPG_HOME" "$TMP_ROOT/keyparams"

make_deb() {
    local pkg="$1" version="$2" arch="$3" out="$4" workdir
    workdir="$(mktemp -d "$TMP_ROOT/deb.XXXXXX")"
    mkdir -p "$workdir/DEBIAN"
    cat > "$workdir/DEBIAN/control" <<EOF
Package: $pkg
Version: $version
Architecture: $arch
Maintainer: apt multiarch test <test@example.invalid>
Description: synthetic package for apt multiarch publish tests
EOF
    dpkg-deb --root-owner-group --build "$workdir" "$out" >/dev/null
    rm -rf "$workdir"
}

SRC_MIX="$TMP_ROOT/src-mix"
mkdir -p "$SRC_MIX"
make_deb eblocker-ui 1.0.0 all "$SRC_MIX/eblocker-ui_1.0.0_all.deb"
make_deb eblocker-coredns 0.9-5 amd64 "$SRC_MIX/eblocker-coredns_0.9-5_amd64.deb"
make_deb eblocker-coredns 0.9-5 arm64 "$SRC_MIX/eblocker-coredns_0.9-5_arm64.deb"
make_deb eblocker-network-tools 2.4.4 arm64 "$SRC_MIX/eblocker-network-tools_2.4.4_arm64.deb"
make_deb eblocker-squid 7.8-1+eblocker2 amd64 "$SRC_MIX/eblocker-squid_7.8-1+eblocker2_amd64.deb"
make_deb openssh-client "1:10.6p2-1+deb12u0.eblocker1" amd64 "$SRC_MIX/openssh-client_10.6p2-1+deb12u0.eblocker1_amd64.deb"
make_deb openssh-client "1:10.6p2-1+deb12u0.eblocker1" arm64 "$SRC_MIX/openssh-client_10.6p2-1+deb12u0.eblocker1_arm64.deb"

run_publish() {
    local log_file="$1" base="$2" repo="$3" source="$4"
    shift 4
    local rc=0
    env -u EBLOCKER_APT_ARCH -u EBLOCKER_APT_KEEP_OLD \
        EBLOCKER_APT_BASE="$base" \
        EBLOCKER_APT_KEYS_DIR="$KEY_DIR" \
        EBLOCKER_APT_REPO_DIR="$repo" \
        EBLOCKER_APT_SUITE=stable \
        EBLOCKER_APT_COMPONENT=main \
        "$@" \
        "$PUBLISH_SCRIPT" "$source" >"$log_file" 2>&1 || rc=$?
    return "$rc"
}

check_release_architectures() {
    local repo="$1" expected="$2"
    local release="$repo/dists/stable/Release"
    grep -Fxq "Architectures: $expected" "$release" || {
        sed -n '1,40p' "$release" >&2
        fail "Release Architectures is not '$expected'"
    }
}

check_release_indexes() {
    local repo="$1"
    shift
    local arch release
    release="$repo/dists/stable/Release"
    for arch in "$@"; do
        [[ -s "$repo/dists/stable/main/binary-$arch/Packages" ]] || fail "missing binary-$arch/Packages"
        [[ -s "$repo/dists/stable/main/binary-$arch/Packages.gz" ]] || fail "missing binary-$arch/Packages.gz"
        gzip -dc "$repo/dists/stable/main/binary-$arch/Packages.gz" \
            | cmp -s - "$repo/dists/stable/main/binary-$arch/Packages" \
            || fail "binary-$arch/Packages.gz does not match Packages"
        grep -Fq "main/binary-$arch/Packages" "$release" || fail "Release does not list binary-$arch/Packages"
        grep -Fq "main/binary-$arch/Packages.gz" "$release" || fail "Release does not list binary-$arch/Packages.gz"
    done
    gpgv --keyring "$KEY_DIR/eblocker-apt.gpg" "$repo/dists/stable/InRelease" >/dev/null 2>&1 \
        || fail "gpgv failed for InRelease"
    gpgv --keyring "$KEY_DIR/eblocker-apt.gpg" "$repo/dists/stable/Release.gpg" "$release" >/dev/null 2>&1 \
        || fail "gpgv failed for Release.gpg/Release"
}

check_index() {
    local repo="$1" arch="$2"
    shift 2
    python3 - "$repo/dists/stable/main/binary-$arch/Packages" "$repo/pool/main" "$arch" "$@" <<'PY'
import hashlib
import os
import sys

pkg_file, pool_dir, arch = sys.argv[1:4]
expected = {}
for spec in sys.argv[4:]:
    pkg, version, entry_arch, filename = spec.split("|", 3)
    expected[(pkg, version, entry_arch)] = filename

with open(pkg_file, encoding="utf-8") as fh:
    raw = fh.read()
stanzas = {}
for block in raw.strip().split("\n\n"):
    if not block.strip():
        continue
    fields = {}
    for line in block.splitlines():
        if line.startswith((" ", "\t")) or ":" not in line:
            continue
        key, value = line.split(":", 1)
        fields[key.strip()] = value.strip()
    pkg = fields.get("Package")
    if not pkg:
        raise SystemExit(f"{arch}: stanza without Package field")
    key = (pkg, fields.get("Version"), fields.get("Architecture"))
    if key in stanzas:
        raise SystemExit(f"{arch}: duplicate package entry {key}")
    stanzas[key] = fields

if set(stanzas) != set(expected):
    raise SystemExit(f"{arch}: unexpected package set: {sorted(stanzas)} != {sorted(expected)}")


def sha256_file(path):
    hasher = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(1024 * 1024), b""):
            hasher.update(chunk)
    return hasher.hexdigest()


for key, filename in expected.items():
    fields = stanzas[key]
    if fields.get("Architecture") not in (arch, "all"):
        raise SystemExit(f"{arch}: wrong architecture in entry {key}: {fields.get('Architecture')}")
    if fields.get("Filename") != f"pool/main/{filename}":
        raise SystemExit(f"{arch}: unexpected Filename for {key}: {fields.get('Filename')}")
    pool_path = os.path.join(pool_dir, filename)
    if not os.path.isfile(pool_path):
        raise SystemExit(f"{arch}: missing pool file {pool_path}")
    if fields.get("SHA256") != sha256_file(pool_path):
        raise SystemExit(f"{arch}: SHA256 mismatch for {filename}")
print(f"{arch}: {len(stanzas)} package entries OK")
PY
}

check_pool_files() {
    local repo="$1"
    shift
    python3 - "$repo/pool/main" "$@" <<'PY'
import os
import sys

pool_dir = sys.argv[1]
expected = sorted(sys.argv[2:])
actual = sorted(name for name in os.listdir(pool_dir) if name.endswith(".deb"))
if actual != expected:
    raise SystemExit(f"unexpected pool files: {actual} != {expected}")
PY
}

# ---------------------------------------------------------------------------
# (1) Default multiarch publish: amd64 + arm64 + Architecture: all
# ---------------------------------------------------------------------------
echo "== test (1) default multiarch publish =="
APT_DEFAULT="$TMP_ROOT/apt-default"
REPO_DEFAULT="$APT_DEFAULT/repo"
LOG_DEFAULT="$TMP_ROOT/publish-default.log"
rc=0
run_publish "$LOG_DEFAULT" "$APT_DEFAULT" "$REPO_DEFAULT" "$SRC_MIX" || rc=$?
if [[ $rc -ne 0 ]]; then cat "$LOG_DEFAULT" >&2; fi
[[ $rc -eq 0 ]] || fail "default multiarch publish failed with exit code $rc"
grep -Fq "binary-amd64" "$LOG_DEFAULT" || fail "publish summary does not mention binary-amd64"
grep -Fq "binary-arm64" "$LOG_DEFAULT" || fail "publish summary does not mention binary-arm64"
check_release_architectures "$REPO_DEFAULT" "amd64 arm64"
check_release_indexes "$REPO_DEFAULT" amd64 arm64
check_pool_files "$REPO_DEFAULT" \
    eblocker-coredns_0.9-5_amd64.deb \
    eblocker-coredns_0.9-5_arm64.deb \
    eblocker-network-tools_2.4.4_arm64.deb \
    eblocker-squid_7.8-1+eblocker2_amd64.deb \
    eblocker-ui_1.0.0_all.deb \
    openssh-client_10.6p2-1+deb12u0.eblocker1_amd64.deb \
    openssh-client_10.6p2-1+deb12u0.eblocker1_arm64.deb
check_index "$REPO_DEFAULT" amd64 \
    "eblocker-ui|1.0.0|all|eblocker-ui_1.0.0_all.deb" \
    "eblocker-coredns|0.9-5|amd64|eblocker-coredns_0.9-5_amd64.deb" \
    "eblocker-squid|7.8-1+eblocker2|amd64|eblocker-squid_7.8-1+eblocker2_amd64.deb" \
    "openssh-client|1:10.6p2-1+deb12u0.eblocker1|amd64|openssh-client_10.6p2-1+deb12u0.eblocker1_amd64.deb"
check_index "$REPO_DEFAULT" arm64 \
    "eblocker-ui|1.0.0|all|eblocker-ui_1.0.0_all.deb" \
    "eblocker-coredns|0.9-5|arm64|eblocker-coredns_0.9-5_arm64.deb" \
    "eblocker-network-tools|2.4.4|arm64|eblocker-network-tools_2.4.4_arm64.deb" \
    "openssh-client|1:10.6p2-1+deb12u0.eblocker1|arm64|openssh-client_10.6p2-1+deb12u0.eblocker1_arm64.deb"
if grep -RIl "PRIVATE KEY" "$REPO_DEFAULT" >/dev/null 2>&1; then
    fail "published repository contains private key material"
fi
pass "default publish creates signed amd64 and arm64 indexes with all packages"

# ---------------------------------------------------------------------------
# (2) Comma-separated architecture list and single-arch compatibility
# ---------------------------------------------------------------------------
echo "== test (2) comma-separated architectures =="
APT_COMMA="$TMP_ROOT/apt-comma"
REPO_COMMA="$APT_COMMA/repo"
LOG_COMMA="$TMP_ROOT/publish-comma.log"
rc=0
run_publish "$LOG_COMMA" "$APT_COMMA" "$REPO_COMMA" "$SRC_MIX" EBLOCKER_APT_ARCH="arm64,amd64" || rc=$?
if [[ $rc -ne 0 ]]; then cat "$LOG_COMMA" >&2; fi
[[ $rc -eq 0 ]] || fail "comma-separated architecture publish failed with exit code $rc"
check_release_architectures "$REPO_COMMA" "arm64 amd64"
check_release_indexes "$REPO_COMMA" arm64 amd64
pass "comma-separated EBLOCKER_APT_ARCH publishes all requested architectures"

echo "== test (3) single architecture compatibility =="
SRC_AMD64="$TMP_ROOT/src-amd64"
mkdir -p "$SRC_AMD64"
cp "$SRC_MIX/eblocker-ui_1.0.0_all.deb" "$SRC_AMD64/"
cp "$SRC_MIX/eblocker-coredns_0.9-5_amd64.deb" "$SRC_AMD64/"
cp "$SRC_MIX/eblocker-squid_7.8-1+eblocker2_amd64.deb" "$SRC_AMD64/"
APT_AMD64="$TMP_ROOT/apt-amd64"
REPO_AMD64="$APT_AMD64/repo"
LOG_AMD64="$TMP_ROOT/publish-amd64.log"
rc=0
run_publish "$LOG_AMD64" "$APT_AMD64" "$REPO_AMD64" "$SRC_AMD64" EBLOCKER_APT_ARCH=amd64 || rc=$?
if [[ $rc -ne 0 ]]; then cat "$LOG_AMD64" >&2; fi
[[ $rc -eq 0 ]] || fail "single-architecture publish failed with exit code $rc"
[[ ! -e "$REPO_AMD64/dists/stable/main/binary-arm64" ]] || fail "single-arch publish created binary-arm64"
check_release_architectures "$REPO_AMD64" "amd64"
check_release_indexes "$REPO_AMD64" amd64
check_index "$REPO_AMD64" amd64 \
    "eblocker-ui|1.0.0|all|eblocker-ui_1.0.0_all.deb" \
    "eblocker-coredns|0.9-5|amd64|eblocker-coredns_0.9-5_amd64.deb" \
    "eblocker-squid|7.8-1+eblocker2|amd64|eblocker-squid_7.8-1+eblocker2_amd64.deb"
pass "single-arch EBLOCKER_APT_ARCH=amd64 remains compatible"

# ---------------------------------------------------------------------------
# (4) Validation failures: unsupported arch and uncovered pool package arch
# ---------------------------------------------------------------------------
echo "== test (4) architecture validation failures =="
APT_INVALID="$TMP_ROOT/apt-invalid"
LOG_INVALID="$TMP_ROOT/publish-invalid.log"
rc=0
run_publish "$LOG_INVALID" "$APT_INVALID" "$APT_INVALID/repo" "$SRC_AMD64" EBLOCKER_APT_ARCH=i386 || rc=$?
[[ $rc -ne 0 ]] || fail "unsupported EBLOCKER_APT_ARCH=i386 unexpectedly succeeded"
grep -Fq "unsupported architecture" "$LOG_INVALID" || fail "missing unsupported architecture error"
[[ ! -e "$APT_INVALID/repo/dists" ]] || fail "failed publish wrote repository metadata"

APT_UNCOVERED="$TMP_ROOT/apt-uncovered"
LOG_UNCOVERED="$TMP_ROOT/publish-uncovered.log"
rc=0
run_publish "$LOG_UNCOVERED" "$APT_UNCOVERED" "$APT_UNCOVERED/repo" "$SRC_MIX" EBLOCKER_APT_ARCH=amd64 || rc=$?
[[ $rc -ne 0 ]] || fail "publish with uncovered arm64 packages unexpectedly succeeded"
grep -Fq "not configured" "$LOG_UNCOVERED" || fail "missing uncovered pool architecture error"
[[ ! -e "$APT_UNCOVERED/repo/dists" ]] || fail "failed uncovered publish wrote repository metadata"
pass "invalid architectures and uncovered pool packages are rejected"

# ---------------------------------------------------------------------------
# (5) EBLOCKER_APT_KEEP_OLD=1 retains previously published multiarch packages
# ---------------------------------------------------------------------------
echo "== test (5) KEEP_OLD with multiarch =="
SRC_KEEP="$TMP_ROOT/src-keep"
mkdir -p "$SRC_KEEP"
make_deb eblocker-squid-common 7.8-1+eblocker2 all "$SRC_KEEP/eblocker-squid-common_7.8-1+eblocker2_all.deb"
LOG_KEEP="$TMP_ROOT/publish-keep.log"
rc=0
run_publish "$LOG_KEEP" "$APT_DEFAULT" "$REPO_DEFAULT" "$SRC_KEEP" EBLOCKER_APT_KEEP_OLD=1 || rc=$?
if [[ $rc -ne 0 ]]; then cat "$LOG_KEEP" >&2; fi
[[ $rc -eq 0 ]] || fail "KEEP_OLD multiarch publish failed with exit code $rc"
check_release_architectures "$REPO_DEFAULT" "amd64 arm64"
check_release_indexes "$REPO_DEFAULT" amd64 arm64
check_pool_files "$REPO_DEFAULT" \
    eblocker-coredns_0.9-5_amd64.deb \
    eblocker-coredns_0.9-5_arm64.deb \
    eblocker-network-tools_2.4.4_arm64.deb \
    eblocker-squid_7.8-1+eblocker2_amd64.deb \
    eblocker-squid-common_7.8-1+eblocker2_all.deb \
    eblocker-ui_1.0.0_all.deb \
    openssh-client_10.6p2-1+deb12u0.eblocker1_amd64.deb \
    openssh-client_10.6p2-1+deb12u0.eblocker1_arm64.deb
check_index "$REPO_DEFAULT" amd64 \
    "eblocker-ui|1.0.0|all|eblocker-ui_1.0.0_all.deb" \
    "eblocker-squid-common|7.8-1+eblocker2|all|eblocker-squid-common_7.8-1+eblocker2_all.deb" \
    "eblocker-coredns|0.9-5|amd64|eblocker-coredns_0.9-5_amd64.deb" \
    "eblocker-squid|7.8-1+eblocker2|amd64|eblocker-squid_7.8-1+eblocker2_amd64.deb" \
    "openssh-client|1:10.6p2-1+deb12u0.eblocker1|amd64|openssh-client_10.6p2-1+deb12u0.eblocker1_amd64.deb"
check_index "$REPO_DEFAULT" arm64 \
    "eblocker-ui|1.0.0|all|eblocker-ui_1.0.0_all.deb" \
    "eblocker-squid-common|7.8-1+eblocker2|all|eblocker-squid-common_7.8-1+eblocker2_all.deb" \
    "eblocker-coredns|0.9-5|arm64|eblocker-coredns_0.9-5_arm64.deb" \
    "eblocker-network-tools|2.4.4|arm64|eblocker-network-tools_2.4.4_arm64.deb" \
    "openssh-client|1:10.6p2-1+deb12u0.eblocker1|arm64|openssh-client_10.6p2-1+deb12u0.eblocker1_arm64.deb"
pass "KEEP_OLD=1 retains old multiarch packages and adds the new all package"

echo
printf 'ALL APT PUBLISH MULTIARCH TESTS PASSED (%d checks)\n' "$PASS_COUNT"
