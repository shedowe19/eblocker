#!/usr/bin/env bash
# Install the eBlocker Maven artifacts that are built from the vendored
# subprojects (subprojects/) into the local Maven repository. This makes the
# monorepo build self-contained: no GitHub Packages credentials are needed.
#
# Order matters:
#   1. eblocker-top              parent POM (2.4.20)
#   2. netty-icap                ICAP codec (2.1.5)
#   3. eblocker-crypto           crypto library (2.9.8, local cache + long-CN fixes)
#   4. eblocker-registration-api license/registration API (2.7.9)
#
# After these are installed, the root reactor (4.6.11) and the lists builder
# (subprojects/eblocker-lists, which depends on eblocker-icapserver 4.6.11 from
# the root reactor) build from source without external eBlocker artifacts.
#
# Environment:
#   EBLOCKER_MAVEN_SETTINGS  optional Maven settings.xml (never committed)
#   EBLOCKER_MVN_OFFLINE     1 = pass -o to Maven (requires a full ~/.m2 cache)
#   MVN                      Maven executable (default: mvn)
#   JAVA_HOME                JDK 21 (default /usr/lib/jvm/java-21-openjdk-amd64)
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
export PATH="$JAVA_HOME/bin:$PATH"
MVN_BIN="${MVN:-mvn}"

command -v "$MVN_BIN" >/dev/null 2>&1 || { echo "mvn not found (set MVN)" >&2; exit 1; }

MVN_ARGS=(-B -ntp)
if [[ -n "${EBLOCKER_MAVEN_SETTINGS:-}" ]]; then
    [[ -r "$EBLOCKER_MAVEN_SETTINGS" ]] || { echo "missing EBLOCKER_MAVEN_SETTINGS=$EBLOCKER_MAVEN_SETTINGS" >&2; exit 1; }
    MVN_ARGS+=(-s "$EBLOCKER_MAVEN_SETTINGS")
fi
if [[ "${EBLOCKER_MVN_OFFLINE:-0}" == "1" ]]; then
    MVN_ARGS+=(-o)
fi

install_subproject() {
    local name="$1"
    shift
    local dir="$ROOT_DIR/subprojects/$name"
    [[ -f "$dir/pom.xml" ]] || { echo "missing $dir/pom.xml" >&2; exit 1; }
    echo "[deps] installing $name"
    (
        cd "$dir"
        "$MVN_BIN" "${MVN_ARGS[@]}" "$@"
    )
}

install_subproject eblocker-top -N install -DskipTests
install_subproject netty-icap install -DskipTests
install_subproject eblocker-crypto install -DskipTests
install_subproject eblocker-registration-api install -DskipTests
echo "[deps] local eBlocker artifacts installed (eblocker-top, netty-icap, eblocker-crypto, eblocker-registration-api)"
