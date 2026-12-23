#!/usr/bin/env bash
# Verify the eblocker-coredns package version bump and the places that pin
# the expected version. If EBLOCKER_COREDNS_DEB_DIR points to built packages,
# also verify their control metadata and architecture coverage.
#
# SPDX-License-Identifier: EUPL-1.2

set -euo pipefail
umask 022

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
CHANGELOG="$REPO_ROOT/subprojects/eblocker-coredns/debian/changelog"
RPI_SCRIPT="$REPO_ROOT/tools/rpi/build-rpi-image.sh"
RELEASE_TEST="$REPO_ROOT/tests/ci/test-release-assets.sh"

EXPECTED_VERSION="0.9-8"
EXPECTED_PREVIOUS="0.9-7"

PASS_COUNT=0

fail() {
    printf 'FAIL: %s\n' "$*" >&2
    exit 1
}

pass() {
    PASS_COUNT=$((PASS_COUNT + 1))
    printf 'PASS: %s\n' "$*"
}

top_version="$(sed -n '1s/^[^(]*(\([^)]*\)).*/\1/p' "$CHANGELOG")"
[[ "$top_version" == "$EXPECTED_VERSION" ]] || \
    fail "changelog top version is '$top_version', expected '$EXPECTED_VERSION'"
pass "eblocker-coredns Debian changelog top version is $EXPECTED_VERSION"

previous_version="$(awk '
    /^[^[:space:]].*\([^)]*\).*;/ {
        count++
        if (count == 2) {
            gsub(/^[^(]*\(|\).*$/, "")
            print
            exit
        }
    }
' "$CHANGELOG")"
[[ "$previous_version" == "$EXPECTED_PREVIOUS" ]] || \
    fail "changelog previous version is '$previous_version', expected '$EXPECTED_PREVIOUS'"
dpkg --compare-versions "$EXPECTED_VERSION" gt "$EXPECTED_PREVIOUS" || \
    fail "$EXPECTED_VERSION is not greater than $EXPECTED_PREVIOUS"
pass "changelog adds $EXPECTED_VERSION above $EXPECTED_PREVIOUS (APT upgrade path)"

grep -Fq "EXPECTED_COREDNS_VERSION=\"\${EBLOCKER_EXPECTED_COREDNS_VERSION-$EXPECTED_VERSION}\"" "$RPI_SCRIPT" || \
    fail "RPi build script default CoreDNS version is not $EXPECTED_VERSION"
pass "RPi build script expects $EXPECTED_VERSION"

if ! grep -Fq "make_deb eblocker-coredns \"\$coredns_version\"" "$RELEASE_TEST" || \
    ! grep -Fq "local coredns_version=\"\${2:-$EXPECTED_VERSION}\"" "$RELEASE_TEST"; then
    fail "release-assets test fixture does not default to $EXPECTED_VERSION"
fi
pass "release-assets test fixture defaults to $EXPECTED_VERSION"

if [[ -n "${EBLOCKER_COREDNS_DEB_DIR:-}" ]]; then
    [[ -d "$EBLOCKER_COREDNS_DEB_DIR" ]] || fail "missing deb dir: $EBLOCKER_COREDNS_DEB_DIR"
    for arch in amd64 arm64; do
        shopt -s nullglob
        debs=("$EBLOCKER_COREDNS_DEB_DIR"/eblocker-coredns_*_"$arch".deb)
        shopt -u nullglob
        ((${#debs[@]} == 1)) || fail "expected exactly one $arch CoreDNS deb, found ${#debs[@]}"
        deb="${debs[0]}"
        version="$(dpkg-deb -f "$deb" Version)"
        pkg="$(dpkg-deb -f "$deb" Package)"
        deb_arch="$(dpkg-deb -f "$deb" Architecture)"
        [[ "$pkg" == "eblocker-coredns" && "$version" == "$EXPECTED_VERSION" && "$deb_arch" == "$arch" ]] || \
            fail "unexpected metadata in $deb: Package=$pkg Version=$version Architecture=$deb_arch"
        [[ "$(basename "$deb")" == "eblocker-coredns_${EXPECTED_VERSION}_${arch}.deb" ]] || \
            fail "unexpected filename: $deb"
    done
    pass "built CoreDNS debs match $EXPECTED_VERSION for amd64 and arm64"
fi

printf 'All %d CoreDNS version tests passed.\n' "$PASS_COUNT"
