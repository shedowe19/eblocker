#!/usr/bin/env bash
# Local dry-run tests for workflows/ci/verify-release-assets.sh using
# synthetic Debian packages. No GitHub API or real releases are touched.
#
# SPDX-License-Identifier: EUPL-1.2

set -euo pipefail
umask 022

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
VERIFY_SCRIPT="$REPO_ROOT/workflows/ci/verify-release-assets.sh"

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

assert_contains() {
    local file="$1" needle="$2"
    grep -Fq -- "$needle" "$file" || fail "expected '$needle' in $file"
}

cleanup() {
    local rc=$?
    trap - EXIT
    if [[ -n "${TMP_ROOT:-}" && -d "$TMP_ROOT" ]]; then
        rm -rf "$TMP_ROOT"
    fi
    exit "$rc"
}

[[ -x "$VERIFY_SCRIPT" ]] || { echo "missing executable $VERIFY_SCRIPT" >&2; exit 1; }
command -v dpkg-deb >/dev/null 2>&1 || { echo "dpkg-deb is required" >&2; exit 1; }

mkdir -p /tmp/opencode
TMP_ROOT="$(mktemp -d /tmp/opencode/release-assets-test.XXXXXX)"
chmod 0700 "$TMP_ROOT"
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

make_deb() {
    local pkg="$1" version="$2" arch="$3" out_dir="$4"
    local workdir
    workdir="$(mktemp -d "$TMP_ROOT/deb.XXXXXX")"
    mkdir -p "$workdir/DEBIAN"
    cat > "$workdir/DEBIAN/control" <<EOF
Package: $pkg
Version: $version
Architecture: $arch
Maintainer: CI test <ci-test@example.invalid>
Description: synthetic package for release asset validation tests
EOF
    mkdir -p "$out_dir"
    # Like Debian, omit the epoch from the filename while keeping it in control.
    dpkg-deb --root-owner-group --build "$workdir" "$out_dir/${pkg}_${version#*:}_${arch}.deb" >/dev/null
    rm -rf "$workdir"
}

make_release_set() {
    local out_dir="$1"
    local coredns_version="${2:-0.9-8}"
    local app_version="4.6.2.20261223000000"
    local lists_version="3.1.0~daily+20261222000000"
    local squid_version="7.8-1+eblocker2"
    local unbound_version="1.26.3-0+deb12u0.eblocker1"
    local tor_version="0.4.9.18-1+deb12u0.eblocker1"
    local openssh_version="1:10.6p2-1+deb12u0.eblocker1"
    rm -rf "$out_dir"
    mkdir -p "$out_dir"
    for pkg in eblocker-baseconfig eblocker-certificate-validator eblocker-icapserver eblocker-ui; do
        make_deb "$pkg" "$app_version" all "$out_dir"
    done
    make_deb eblocker-lists "$lists_version" all "$out_dir"
    make_deb eblocker-squid-common "$squid_version" all "$out_dir"
    make_deb tor-geoipdb "$tor_version" all "$out_dir"
    for arch in amd64 arm64; do
        make_deb eblocker-coredns "$coredns_version" "$arch" "$out_dir"
        make_deb eblocker-network-tools 2.4.5 "$arch" "$out_dir"
        make_deb eblocker-squid "$squid_version" "$arch" "$out_dir"
        for pkg in unbound unbound-anchor unbound-host libunbound8 libunbound-dev python3-unbound; do
            make_deb "$pkg" "$unbound_version" "$arch" "$out_dir"
        done
        make_deb tor "$tor_version" "$arch" "$out_dir"
        for pkg in openssh-client openssh-common openssh-server openssh-sftp-server openssh-tests ssh ssh-askpass-gnome; do
            make_deb "$pkg" "$openssh_version" "$arch" "$out_dir"
        done
    done

    # Simulate GitHub release asset name normalization: '~' becomes '.' when a
    # staging release asset is downloaded again.
    local canonical="eblocker-lists_${lists_version}_all.deb"
    local alias="eblocker-lists_${lists_version//\~/.}_all.deb"
    mv "$out_dir/$canonical" "$out_dir/$alias"
}

VALID_DIR="$TMP_ROOT/valid"
LOG="$TMP_ROOT/verify.log"

make_release_set "$VALID_DIR"
"$VERIFY_SCRIPT" "$VALID_DIR" >"$LOG" 2>&1 || { cat "$LOG" >&2; fail "valid 41-package set was rejected"; }
[[ -f "$VALID_DIR/eblocker-lists_3.1.0~daily+20261222000000_all.deb" ]] || fail "tilde alias was not restored to canonical filename"
[[ ! -e "$VALID_DIR/eblocker-lists_3.1.0.daily+20261222000000_all.deb" ]] || fail "normalized alias filename still present"
[[ -f "$VALID_DIR/openssh-server_10.6p2-1+deb12u0.eblocker1_amd64.deb" ]] || fail "epoch OpenSSH package filename was not preserved"
[[ "$(wc -l < "$VALID_DIR/SHA256SUMS")" -eq 41 ]] || fail "SHA256SUMS does not contain 41 entries"
assert_contains "$VALID_DIR/SHA256SUMS" "eblocker-lists_3.1.0~daily+20261222000000_all.deb"
assert_contains "$VALID_DIR/SHA256SUMS" "openssh-server_10.6p2-1+deb12u0.eblocker1_arm64.deb"
(
    cd "$VALID_DIR"
    sha256sum -c SHA256SUMS >/dev/null
) || fail "SHA256SUMS does not verify the 41 packages"
pass "valid 41-package set (including tilde alias and OpenSSH epoch) is accepted and checksummed"

BAD_DIR="$TMP_ROOT/unexpected"
cp -a "$VALID_DIR" "$BAD_DIR"
printf 'unexpected\n' > "$BAD_DIR/notes.txt"
if "$VERIFY_SCRIPT" "$BAD_DIR" >"$LOG" 2>&1; then
    fail "unexpected non-.deb file was accepted"
fi
assert_contains "$LOG" "unexpected file notes.txt"
pass "unexpected non-.deb file is rejected"

BAD_DIR="$TMP_ROOT/missing"
make_release_set "$BAD_DIR"
rm -f "$BAD_DIR/eblocker-coredns_0.9-8_arm64.deb"
if "$VERIFY_SCRIPT" "$BAD_DIR" >"$LOG" 2>&1; then
    fail "missing arm64 package was accepted"
fi
assert_contains "$LOG" "expected exactly one asset matching"
pass "missing package is rejected"

BAD_DIR="$TMP_ROOT/mismatch"
make_release_set "$BAD_DIR"
mv "$BAD_DIR/eblocker-coredns_0.9-8_amd64.deb" "$BAD_DIR/eblocker-coredns_0.9-9_amd64.deb"
if "$VERIFY_SCRIPT" "$BAD_DIR" >"$LOG" 2>&1; then
    fail "filename/control mismatch was accepted"
fi
assert_contains "$LOG" "filename/control mismatch"
pass "filename/control mismatch is rejected"

BAD_DIR="$TMP_ROOT/duplicate"
make_release_set "$BAD_DIR"
make_deb eblocker-coredns 0.9-9 amd64 "$BAD_DIR"
if "$VERIFY_SCRIPT" "$BAD_DIR" >"$LOG" 2>&1; then
    fail "duplicate package/architecture was accepted"
fi
assert_contains "$LOG" "expected exactly one asset matching"
pass "duplicate package/architecture is rejected"

BAD_DIR="$TMP_ROOT/stale-coredns"
make_release_set "$BAD_DIR" "0.9-7"
if "$VERIFY_SCRIPT" "$BAD_DIR" >"$LOG" 2>&1; then
    fail "stale eblocker-coredns 0.9-7 package was accepted"
fi
assert_contains "$LOG" "eblocker-coredns version 0.9-7 does not match Debian changelog"
pass "stale same-version eblocker-coredns package is rejected"

printf 'All %d release-assets tests passed.\n' "$PASS_COUNT"
