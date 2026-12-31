#!/usr/bin/env bash
# Rebuild the four eBlocker app packages from this monorepo.
#
# Self-contained: all org.eblocker build dependencies (eblocker-top,
# netty-icap, eblocker-crypto 2.9.8, eblocker-registration-api) are built
# from subprojects/ and installed into the local Maven repository first, so no
# GitHub Packages credentials are required. The root reactor is installed so
# the lists builder (subprojects/eblocker-lists) can resolve
# eblocker-icapserver 4.6.14 from the local repository.
#
# By default the packages are copied to the local APT source directory,
# checksummed and published to the local signed APT repository. For CI/release
# use set EBLOCKER_DEB_OUTPUT_DIR to a staging directory and
# EBLOCKER_SKIP_APT_PUBLISH=1.
#
# Environment:
#   EBLOCKER_DIR             eblocker monorepo root (default: repository root)
#   EBLOCKER_DEB_OUTPUT_DIR  output directory (default: $SOURCE_DIR)
#   SOURCE_DIR               default APT source dir (default /var/lib/eblocker-vm/debs)
#   EBLOCKER_SKIP_APT_PUBLISH  1 = do not call tools/apt-server/publish.sh
#   EBLOCKER_MAVEN_SETTINGS  optional Maven settings.xml (never committed)
#   EBLOCKER_MVN_OFFLINE     1 = pass -o to Maven
#   MVN                      Maven executable (default: mvn)
#   JAVA_HOME                JDK 21 (default /usr/lib/jvm/java-21-openjdk-amd64)
#   Go >= 1.27.5 and make are required; the eblocker-icapserver package embeds
#   statically cross-built amd64 and arm64 eblocker-tls-forwarder and
#   eblocker-quic-proxy binaries.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"
EBLOCKER_DIR="${EBLOCKER_DIR:-$ROOT_DIR}"
SOURCE_DIR="${SOURCE_DIR:-/var/lib/eblocker-vm/debs}"
OUTPUT_DIR="${EBLOCKER_DEB_OUTPUT_DIR:-$SOURCE_DIR}"
SKIP_PUBLISH="${EBLOCKER_SKIP_APT_PUBLISH:-0}"
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
export PATH="$JAVA_HOME/bin:$PATH"
MVN_BIN="${MVN:-mvn}"

[[ -f "$EBLOCKER_DIR/pom.xml" ]] || { echo "missing $EBLOCKER_DIR/pom.xml" >&2; exit 1; }
[[ -f "$EBLOCKER_DIR/eblocker-parent/pom.xml" ]] || { echo "missing $EBLOCKER_DIR/eblocker-parent/pom.xml" >&2; exit 1; }
[[ -x "$SCRIPT_DIR/build-dependencies.sh" ]] || { echo "missing $SCRIPT_DIR/build-dependencies.sh" >&2; exit 1; }
command -v go >/dev/null 2>&1 || { echo "go not found; install Go >= 1.27.5 for eblocker-tls-forwarder and eblocker-quic-proxy" >&2; exit 1; }
command -v make >/dev/null 2>&1 || { echo "make not found; required to build eblocker-tls-forwarder and eblocker-quic-proxy" >&2; exit 1; }
[[ -f "$EBLOCKER_DIR/eblocker-tls-forwarder/Makefile" ]] || { echo "missing $EBLOCKER_DIR/eblocker-tls-forwarder/Makefile" >&2; exit 1; }
[[ -f "$EBLOCKER_DIR/eblocker-quic-proxy/Makefile" ]] || { echo "missing $EBLOCKER_DIR/eblocker-quic-proxy/Makefile" >&2; exit 1; }
PROJECT_VERSION="$(sed -n 's:.*<version>\([^<]*\)</version>.*:\1:p' "$EBLOCKER_DIR/eblocker-parent/pom.xml" | head -n1)"
[[ "$PROJECT_VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] \
    || { echo "could not determine project version from $EBLOCKER_DIR/eblocker-parent/pom.xml" >&2; exit 1; }
mkdir -p "$OUTPUT_DIR"

echo "[build] installing eBlocker build dependencies from subprojects/"
"$SCRIPT_DIR/build-dependencies.sh"

echo "[build] testing eblocker-tls-forwarder"
make -C "$EBLOCKER_DIR/eblocker-tls-forwarder" test

echo "[build] testing eblocker-quic-proxy"
make -C "$EBLOCKER_DIR/eblocker-quic-proxy" test

MVN_ARGS=(-B -ntp)
if [[ -n "${EBLOCKER_MAVEN_SETTINGS:-}" ]]; then
    MVN_ARGS+=(-s "$EBLOCKER_MAVEN_SETTINGS")
fi
if [[ "${EBLOCKER_MVN_OFFLINE:-0}" == "1" ]]; then
    MVN_ARGS+=(-o)
fi

cd "$EBLOCKER_DIR"
echo "[build] building eblocker packages (JAVA_HOME=$JAVA_HOME)"
"$MVN_BIN" "${MVN_ARGS[@]}" -DskipTests clean install

shopt -s nullglob
for pkg in eblocker-baseconfig eblocker-certificate-validator eblocker-icapserver eblocker-ui; do
    debs=("$EBLOCKER_DIR/$pkg/target/${pkg}_${PROJECT_VERSION}."*"_all.deb")
    ((${#debs[@]} > 0)) || { echo "no built deb for $pkg" >&2; exit 1; }
    latest="${debs[0]}"
    for deb in "${debs[@]}"; do
        if [[ "$deb" -nt "$latest" ]]; then
            latest="$deb"
        fi
    done
    version="$(dpkg-deb -f "$latest" Version)"
    [[ "$(basename "$latest")" == "${pkg}_${version}_all.deb" ]] || { echo "filename/version mismatch: $latest" >&2; exit 1; }
    for old_deb in "$OUTPUT_DIR/${pkg}_"*"_all.deb"; do
        [[ "$old_deb" == "$OUTPUT_DIR/$(basename "$latest")" ]] || rm -f "$old_deb"
    done
    install -m 0644 "$latest" "$OUTPUT_DIR/"
    echo "  $pkg $version"
done
shopt -u nullglob

(cd "$OUTPUT_DIR" && sha256sum ./*.deb > SHA256SUMS)

if [[ "$SKIP_PUBLISH" == "1" ]]; then
    echo "[build] EBLOCKER_SKIP_APT_PUBLISH=1: packages written to $OUTPUT_DIR (not published)"
else
    "$EBLOCKER_DIR/tools/apt-server/publish.sh" "$OUTPUT_DIR"
fi
