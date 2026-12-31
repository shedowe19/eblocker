#!/usr/bin/env bash
# Build the eblocker-lists Debian package with fresh upstream filter lists and
# write it to OUTPUT_DIR using the canonical Debian version in the filename
# (eblocker-lists_<version>_all.deb, e.g. 3.1.0~daily+20261219162958).
#
# This is the CI/release build helper. It expects the root reactor
# (eblocker-icapserver 4.6.12) to be installed in the local Maven repository
# first (for example via `mvn -DskipTests clean install` in the repository
# root, or workflows/eblocker/build-eblocker-packages.sh).
#
# Environment:
#   EBLOCKER_LISTS_DIR        default: <repo>/subprojects/eblocker-lists
#   EBLOCKER_LISTS_HTTP_CACHE default: $TMPDIR/eblocker-lists-http-cache
#                             (a fresh per-run cache avoids stale EasyList
#                             copies; set explicitly to reuse a persistent cache)
#   EBLOCKER_MAVEN_SETTINGS   optional Maven settings.xml (never committed)
#   EBLOCKER_MVN_OFFLINE      1 = pass -o to Maven
#   MVN                       Maven executable (default: mvn)
#   JAVA_HOME                 JDK 21 (default /usr/lib/jvm/java-21-openjdk-amd64)
#
# Usage: build-eblocker-lists-deb.sh [OUTPUT_DIR]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"
LISTS_DIR="${EBLOCKER_LISTS_DIR:-$ROOT_DIR/subprojects/eblocker-lists}"
OUTPUT_DIR="${1:-${EBLOCKER_LISTS_OUTPUT_DIR:-$ROOT_DIR/release-assets}}"
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
export PATH="$JAVA_HOME/bin:$PATH"
MVN_BIN="${MVN:-mvn}"

for tool in "$MVN_BIN" dpkg-deb sha256sum; do
    command -v "$tool" >/dev/null 2>&1 || { echo "required tool not found: $tool" >&2; exit 1; }
done
[[ -f "$LISTS_DIR/pom.xml" ]] || { echo "eblocker-lists source not found: $LISTS_DIR" >&2; exit 1; }

if [[ -n "${EBLOCKER_LISTS_HTTP_CACHE:-}" ]]; then
    HTTP_CACHE="$EBLOCKER_LISTS_HTTP_CACHE"
else
    HTTP_CACHE="${TMPDIR:-/tmp}/eblocker-lists-http-cache"
fi
mkdir -p "$HTTP_CACHE" "$OUTPUT_DIR"

MVN_ARGS=(-B -ntp -Pupdate-lists -DskipTests clean package)
if [[ -n "${EBLOCKER_MAVEN_SETTINGS:-}" ]]; then
    [[ -r "$EBLOCKER_MAVEN_SETTINGS" ]] || { echo "missing EBLOCKER_MAVEN_SETTINGS=$EBLOCKER_MAVEN_SETTINGS" >&2; exit 1; }
    MVN_ARGS+=(-s "$EBLOCKER_MAVEN_SETTINGS")
fi
if [[ "${EBLOCKER_MVN_OFFLINE:-0}" == "1" ]]; then
    MVN_ARGS+=(-o)
fi

echo "[lists] building fresh eblocker-lists package from $LISTS_DIR"
# Java may reject long certificate chains (UT Capitole); force IPv4 for hosts
# with broken IPv6 paths, keep a download cache and allow enough heap for
# compiling large parental-control blocklists on CI runners.
LISTS_JAVA_XMX="${EBLOCKER_LISTS_JAVA_XMX:-4g}"
(
    cd "$LISTS_DIR"
    JAVA_TOOL_OPTIONS="-Xmx$LISTS_JAVA_XMX -Djdk.tls.maxCertificateChainLength=30 -Djava.net.preferIPv4Stack=true -DhttpCachePath=$HTTP_CACHE" \
        "$MVN_BIN" "${MVN_ARGS[@]}"
)

shopt -s nullglob
debs=("$LISTS_DIR"/target/eblocker-lists_*_all.deb)
((${#debs[@]} > 0)) || { echo "no built eblocker-lists .deb found in $LISTS_DIR/target" >&2; exit 1; }
built_deb="${debs[0]}"
for deb in "${debs[@]}"; do
    if [[ "$deb" -nt "$built_deb" ]]; then
        built_deb="$deb"
    fi
done

package="$(dpkg-deb -f "$built_deb" Package)"
version="$(dpkg-deb -f "$built_deb" Version)"
[[ "$package" == "eblocker-lists" ]] || { echo "unexpected package name in $built_deb: $package" >&2; exit 1; }
[[ "$version" =~ ^3\.1\.0~daily\+[0-9]{14}$ ]] || { echo "unexpected eblocker-lists version: $version" >&2; exit 1; }

# jdeb names the file *.daily+<timestamp> while the control Version uses the
# Debian-canonical tilde (3.1.0~daily+...). publish.sh requires filename and
# control metadata to agree, so write the canonical filename here.
target_deb="$OUTPUT_DIR/eblocker-lists_${version}_all.deb"
for old_deb in "$OUTPUT_DIR"/eblocker-lists_*_all.deb; do
    [[ "$old_deb" == "$target_deb" ]] || rm -f "$old_deb"
done
install -m 0644 "$built_deb" "$target_deb"
echo "[lists] built $target_deb ($(stat -c '%s' "$target_deb") bytes)"
