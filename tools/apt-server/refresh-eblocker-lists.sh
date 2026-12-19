#!/usr/bin/env bash
#
# Copyright 2026 eBlocker Open Source GmbH
#
# Licensed under the EUPL, Version 1.2 or - as soon they will be
# approved by the European Commission - subsequent versions of the EUPL
# (the "License"). You may not use this work except in compliance with the
# License. You may obtain a copy of the License at:
#
#   https://joinup.ec.europa.eu/page/eupl-text-11-12
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
# WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
# License for the specific language governing permissions and limitations
# under the License.
#
# Rebuild the eblocker-lists Debian package with fresh upstream filter lists
# (EasyList, EasyPrivacy, EasyList Germany, cookie/DDG/uBO lists, parental
# control domain lists, malware URLs/IPs, intermediate CAs, scriptlets) and
# publish it into the local signed APT repository.
#
# The eBlocker appliance's automatic updater (default window 02:30-04:30)
# runs `apt-get update && apt-get dist-upgrade` and installs the new
# eblocker-lists package; icapserver reloads changed filter resources via its
# periodic filterStore/malware/contentFilter updaters.
#
# SPDX-License-Identifier: EUPL-1.2

set -euo pipefail
umask 022
export PATH="/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"
LISTS_DIR="${EBLOCKER_LISTS_DIR:-$REPO_DIR/subprojects/eblocker-lists}"
SOURCE_DIR="${EBLOCKER_APT_SOURCE_DIR:-/var/lib/eblocker-vm/debs}"
HTTP_CACHE="${EBLOCKER_LISTS_HTTP_CACHE:-/var/cache/eblocker-lists-build}"
LOCK_FILE="${EBLOCKER_LISTS_REFRESH_LOCK:-/var/lib/eblocker-apt/.refresh-lists.lock}"

log() {
    printf '[refresh-eblocker-lists] %s\n' "$*"
}

die() {
    printf '[refresh-eblocker-lists] ERROR: %s\n' "$*" >&2
    exit 1
}

for tool in mvn dpkg-deb dpkg-query sha256sum flock; do
    command -v "$tool" >/dev/null 2>&1 || die "required tool not found: $tool"
done
[[ -d "$LISTS_DIR" && -f "$LISTS_DIR/pom.xml" ]] || die "eblocker-lists source not found: $LISTS_DIR (set EBLOCKER_LISTS_DIR)"
[[ -d "$SOURCE_DIR" ]] || die "APT source directory not found: $SOURCE_DIR"
[[ -x "$SCRIPT_DIR/publish.sh" ]] || die "missing publish script: $SCRIPT_DIR/publish.sh"

mkdir -p "$HTTP_CACHE" "$(dirname "$LOCK_FILE")"
exec 9>"$LOCK_FILE"
flock 9

log "building eblocker-lists with fresh lists from $LISTS_DIR (this may take 1-3 minutes)"
# Maven credentials are not committed: use settings.xml from the checkout if
# present (local, gitignored), an explicit EBLOCKER_MAVEN_SETTINGS file, or
# the cached local repository in offline mode.
MVN_ARGS=(-B -Pupdate-lists -DskipTests clean package)
if [[ -n "${EBLOCKER_MAVEN_SETTINGS:-}" ]]; then
    [[ -r "$EBLOCKER_MAVEN_SETTINGS" ]] || die "EBLOCKER_MAVEN_SETTINGS not readable: $EBLOCKER_MAVEN_SETTINGS"
    MVN_ARGS=(-s "$EBLOCKER_MAVEN_SETTINGS" "${MVN_ARGS[@]}")
elif [[ -r "$LISTS_DIR/settings.xml" ]]; then
    MVN_ARGS=(-s settings.xml "${MVN_ARGS[@]}")
elif [[ -r "$REPO_DIR/settings.xml" ]]; then
    MVN_ARGS=(-s "$REPO_DIR/settings.xml" "${MVN_ARGS[@]}")
else
    MVN_ARGS=(-o "${MVN_ARGS[@]}")
fi
# Java 11/21 may reject the current UT Capitole certificate chain (length > 10);
# force IPv4 (some hosts have broken IPv6 paths) and keep a download cache.
(
    cd "$LISTS_DIR"
    JAVA_TOOL_OPTIONS="-Djdk.tls.maxCertificateChainLength=30 -Djava.net.preferIPv4Stack=true -DhttpCachePath=$HTTP_CACHE" \
        mvn "${MVN_ARGS[@]}"
) || die "eblocker-lists Maven build failed; existing APT repository left unchanged"

built_deb="$(find "$LISTS_DIR/target" -maxdepth 1 -name 'eblocker-lists_*_all.deb' -printf '%T@ %p\n' | sort -nr | awk 'NR==1 { $1=""; sub(/^ /, ""); print }')"
[[ -n "$built_deb" && -f "$built_deb" ]] || die "no built eblocker-lists .deb found in $LISTS_DIR/target"

version="$(dpkg-deb -f "$built_deb" Version)"
package="$(dpkg-deb -f "$built_deb" Package)"
[[ "$package" == "eblocker-lists" ]] || die "unexpected package name in $built_deb: $package"
[[ "$version" =~ ^3\.1\.0~daily\+[0-9]{14}$ ]] || die "unexpected eblocker-lists version: $version"

target_deb="$SOURCE_DIR/eblocker-lists_${version}_all.deb"
if [[ "$(readlink -f "$built_deb")" != "$(readlink -f "$target_deb" 2>/dev/null || true)" ]]; then
    log "installing package $target_deb (built: $built_deb)"
    install -m 0644 "$built_deb" "$target_deb"
else
    log "package $target_deb already up to date"
fi

# Keep only the newest eblocker-lists package in the local source directory
# and regenerate the checksums before publishing the repository snapshot.
shopt -s nullglob
for old_deb in "$SOURCE_DIR"/eblocker-lists_*_all.deb; do
    [[ "$old_deb" == "$target_deb" ]] || rm -f "$old_deb"
done
shopt -u nullglob
(
    cd "$SOURCE_DIR"
    sha256sum ./*.deb > SHA256SUMS
)

log "publishing local APT repository"
"$SCRIPT_DIR/publish.sh" "$SOURCE_DIR"
log "done: eblocker-lists $version published"
