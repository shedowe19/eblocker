#!/usr/bin/env bash
# Copyright 2026 eBlocker Open Source GmbH
#
# Licensed under the EUPL, Version 1.2 or - as soon they will be approved by
# the European Commission - subsequent versions of the EUPL (the "License").
# You may not use this work except in compliance with the License. You may
# obtain a copy of the License at:
#
#   https://joinup.ec.europa.eu/page/eupl-text-11-12
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
# WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
# License for the specific language governing permissions and limitations
# under the License.
#
# SPDX-License-Identifier: EUPL-1.2
#
# Validate a directory of downloaded eBlocker release .deb files and write
# SHA256SUMS. GitHub release uploads normalize '~' in asset names to '.', so
# restore the canonical Debian filename (for example eblocker-lists
# 3.1.0~daily+...) before enforcing the strict canonical filename/control
# checks. Only regular .deb files are accepted; no network or GitHub API calls.

set -euo pipefail
umask 022

ASSETS_DIR="${1:-release-assets}"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
COREDNS_CHANGELOG="${EBLOCKER_COREDNS_CHANGELOG:-$REPO_ROOT/subprojects/eblocker-coredns/debian/changelog}"

die() {
    echo "::error::$*" >&2
    exit 1
}

[[ -f "$COREDNS_CHANGELOG" ]] || die "missing eblocker-coredns changelog: $COREDNS_CHANGELOG"
COREDNS_CHANGELOG_VERSION="$(sed -n '1s/^[^(]*(\([^)]*\)).*/\1/p' "$COREDNS_CHANGELOG")"
[[ -n "$COREDNS_CHANGELOG_VERSION" ]] || die "cannot determine eblocker-coredns version from $COREDNS_CHANGELOG"

[[ -d "$ASSETS_DIR" ]] || die "missing release-assets directory: $ASSETS_DIR"

shopt -s nullglob
entries=("$ASSETS_DIR"/*)
shopt -u nullglob
((${#entries[@]} > 0)) || die "release-assets directory is empty: $ASSETS_DIR"

# Validate file types, reject non-.deb files and restore canonical filenames
# that GitHub normalized by replacing '~' with '.'.
for file in "${entries[@]}"; do
    name="$(basename "$file")"
    if [[ ! -f "$file" ]]; then
        die "unexpected non-file in release-assets: ${name}"
    fi
    if [[ "$name" != *.deb ]]; then
        die "unexpected file ${name} in release-assets"
    fi
    if ! pkg="$(dpkg-deb -f "$file" Package 2>/dev/null)"; then
        die "cannot read Package control field from ${name}"
    fi
    if ! version="$(dpkg-deb -f "$file" Version 2>/dev/null)"; then
        die "cannot read Version control field from ${name}"
    fi
    if ! arch="$(dpkg-deb -f "$file" Architecture 2>/dev/null)"; then
        die "cannot read Architecture control field from ${name}"
    fi
    if [[ -z "$pkg" || -z "$version" || -z "$arch" ]]; then
        die "incomplete package control metadata in ${name}"
    fi
    # Debian package filenames omit the epoch (for example OpenSSH
    # 1:10.6p2-1+deb12u0.eblocker1 is stored as ..._10.6p2-...deb) while the
    # control Version field keeps it. Restore the epoch-free filename.
    canonical="${pkg}_${version#*:}_${arch}.deb"
    alias="$(printf '%s' "$canonical" | tr '~' '.')"
    if [[ "$name" == "$canonical" ]]; then
        continue
    fi
    if [[ "$name" == "$alias" ]]; then
        [[ -e "$ASSETS_DIR/$canonical" ]] && die "duplicate filename after restoring canonical name: ${canonical}"
        mv -- "$file" "$ASSETS_DIR/$canonical"
        echo "restored canonical filename ${name} -> ${canonical}"
        continue
    fi
    die "filename/control mismatch: ${name} (Package=${pkg} Version=${version} Architecture=${arch})"
done

ls -l "$ASSETS_DIR"

check_one() {
    local pattern="$1"
    local -a matches=()
    mapfile -t matches < <(compgen -G "$pattern" || true)
    if ((${#matches[@]} != 1)); then
        die "expected exactly one asset matching ${pattern}, found ${#matches[@]}"
    fi
}

for prefix in \
    eblocker-baseconfig_ eblocker-certificate-validator_ \
    eblocker-icapserver_ eblocker-ui_ eblocker-lists_ \
    eblocker-squid-common_ tor-geoipdb_; do
    check_one "${ASSETS_DIR}/${prefix}*_all.deb"
done
for prefix in \
    eblocker-coredns_ eblocker-network-tools_ eblocker-squid_ \
    unbound_ unbound-anchor_ unbound-host_ libunbound8_ \
    libunbound-dev_ python3-unbound_ tor_ \
    openssh-client_ openssh-common_ openssh-server_ \
    openssh-sftp-server_ openssh-tests_ ssh_ ssh-askpass-gnome_; do
    check_one "${ASSETS_DIR}/${prefix}*_amd64.deb"
    check_one "${ASSETS_DIR}/${prefix}*_arm64.deb"
done

mapfile -t debs < <(
    find "$ASSETS_DIR" -maxdepth 1 -type f -name '*.deb' -printf '%f\n' | sort
)
if ((${#debs[@]} != 41)); then
    die "expected exactly 41 .deb assets, found ${#debs[@]}"
fi

declare -A seen_packages=()
for deb in "${debs[@]}"; do
    pkg="$(dpkg-deb -f "$ASSETS_DIR/${deb}" Package)"
    version="$(dpkg-deb -f "$ASSETS_DIR/${deb}" Version)"
    arch="$(dpkg-deb -f "$ASSETS_DIR/${deb}" Architecture)"
    if [[ "${deb}" != "${pkg}_${version#*:}_${arch}.deb" ]]; then
        die "filename/control mismatch: ${deb} (Package=${pkg} Version=${version} Architecture=${arch})"
    fi
    if [[ "$pkg" == "eblocker-coredns" && "$version" != "$COREDNS_CHANGELOG_VERSION" ]]; then
        die "eblocker-coredns version ${version} does not match Debian changelog version ${COREDNS_CHANGELOG_VERSION}; bump subprojects/eblocker-coredns/debian/changelog for rebuilt binaries"
    fi
    key="${pkg}/${arch}"
    if [[ -n "${seen_packages["$key"]:-}" ]]; then
        die "duplicate package/architecture ${key}: ${seen_packages["$key"]} and ${deb}"
    fi
    seen_packages["$key"]="${deb}"
done

unexpected="$(find "$ASSETS_DIR" -mindepth 1 -maxdepth 1 \
    ! -name '*.deb' -printf '%f\n')"
if [[ -n "$unexpected" ]]; then
    die "unexpected files in release-assets: ${unexpected}"
fi

(
    cd "$ASSETS_DIR"
    rm -f SHA256SUMS
    sha256sum -- *.deb > SHA256SUMS
    cat SHA256SUMS
)
