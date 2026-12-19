#!/usr/bin/env bash
# Rebuild the four eBlocker app packages (with eblocker-crypto 2.9.8) and
# publish them into the local signed APT repository.
#
# The eblocker-crypto change (`fe4bb98`) raises JSONCryptoHandler's Jackson
# maxStringLength so encrypted filter caches >20 MB load on boot. The local
# eblocker-crypto artifact 2.9.8 must be installed in ~/.m2 first; this script
# does that from the sibling checkout when CRYPTO_DIR exists.
#
# Environment:
#   EBLOCKER_DIR   eblocker monorepo root (default: repository root)
#   CRYPTO_DIR     eblocker-crypto subproject (default: $ROOT/subprojects/eblocker-crypto)
#   SOURCE_DIR     APT .deb source dir (default /var/lib/eblocker-vm/debs)
#   JAVA_HOME      JDK 21 (default /usr/lib/jvm/java-21-openjdk-amd64)
#   EBLOCKER_MAVEN_SETTINGS  optional Maven settings.xml (never committed)
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"
EBLOCKER_DIR="${EBLOCKER_DIR:-$ROOT_DIR}"
CRYPTO_DIR="${CRYPTO_DIR:-$ROOT_DIR/subprojects/eblocker-crypto}"
SOURCE_DIR="${SOURCE_DIR:-/var/lib/eblocker-vm/debs}"
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
export PATH="$JAVA_HOME/bin:$PATH"

[[ -f "$EBLOCKER_DIR/pom.xml" ]] || { echo "missing $EBLOCKER_DIR/pom.xml" >&2; exit 1; }
[[ -d "$SOURCE_DIR" ]] || { echo "missing $SOURCE_DIR" >&2; exit 1; }

MVN_CRED=()
if [[ -n "${EBLOCKER_MAVEN_SETTINGS:-}" ]]; then
    [[ -r "$EBLOCKER_MAVEN_SETTINGS" ]] || { echo "missing EBLOCKER_MAVEN_SETTINGS=$EBLOCKER_MAVEN_SETTINGS" >&2; exit 1; }
    MVN_CRED=(-s "$EBLOCKER_MAVEN_SETTINGS")
elif [[ -r "$ROOT_DIR/settings.xml" ]]; then
    MVN_CRED=(-s "$ROOT_DIR/settings.xml")
fi

if [[ -f "$CRYPTO_DIR/pom.xml" ]]; then
    echo "[build] installing eblocker-crypto from $CRYPTO_DIR"
    (cd "$CRYPTO_DIR" && mvn -o "${MVN_CRED[@]}" -B -DskipTests install)
fi

cd "$EBLOCKER_DIR"
echo "[build] building eblocker packages (JAVA_HOME=$JAVA_HOME)"
if ! mvn -o "${MVN_CRED[@]}" -B -DskipTests clean package; then
    echo "[build] offline build failed, retrying with configured repositories"
    if ((${#MVN_CRED[@]})); then
        mvn "${MVN_CRED[@]}" -B -DskipTests clean package
    else
        mvn -B -DskipTests clean package
    fi
fi

shopt -s nullglob
for pkg in eblocker-baseconfig eblocker-certificate-validator eblocker-icapserver eblocker-ui; do
    debs=("$EBLOCKER_DIR/$pkg/target/${pkg}_4.1.2."*"_all.deb")
    ((${#debs[@]} > 0)) || { echo "no built deb for $pkg" >&2; exit 1; }
    latest="$(ls -t "${debs[@]}" | head -1)"
    version="$(dpkg-deb -f "$latest" Version)"
    [[ "$(basename "$latest")" == "${pkg}_${version}_all.deb" ]] || { echo "filename/version mismatch: $latest" >&2; exit 1; }
    rm -f "$SOURCE_DIR/${pkg}_"*"_all.deb"
    install -m 0644 "$latest" "$SOURCE_DIR/"
    echo "  $pkg $version"
done
shopt -u nullglob

(cd "$SOURCE_DIR" && sha256sum ./*.deb > SHA256SUMS)
"$EBLOCKER_DIR/tools/apt-server/publish.sh" "$SOURCE_DIR"
