#!/usr/bin/env bash
# Static regression test for the eBlocker updater install script:
#   - the real dist-upgrade invocation non-interactively keeps conffiles
#     (--force-confdef/--force-confold), preventing dpkg conffile prompts;
#   - the pre-upgrade safety check refusing removal of eblocker-icapserver or
#     eblocker-ui remains in place before the real upgrade.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
TARGET="$REPO_ROOT/eblocker-icapserver/src/main/package/bin/install-eblocker-updates.sh"

fail() {
    printf 'FAIL: %s\n' "$*" >&2
    exit 1
}

pass() {
    printf 'PASS: %s\n' "$*"
}

[[ -f "$TARGET" ]] || fail "missing $TARGET"
bash -n "$TARGET"
pass "install-eblocker-updates.sh passes bash -n"

grep -Fq "CHECK_CMD='apt-get -y --just-print dist-upgrade'" "$TARGET" \
    || fail "safety check simulation command (CHECK_CMD --just-print) missing"
pass "safety check still uses apt-get -y --just-print dist-upgrade"

grep -Fq "grep -E '^Remv\\s+(eblocker-icapserver|eblocker-ui)'" "$TARGET" \
    || fail "guard refusing removal of eblocker-icapserver/eblocker-ui missing"
pass "removal guard for eblocker-icapserver/eblocker-ui retained"

# Join the real upgrade command (it may be wrapped with backslash newlines)
# while ignoring the --just-print simulation line and comments.
upgrade_cmd="$(awk '
    /^[[:space:]]*#/ { next }
    /^[[:space:]]*apt-get[[:space:]]/ {
        if ($0 ~ /--just-print/ || $0 ~ /--download-only/) next
        line = $0
        while (line ~ /\\[[:space:]]*$/) {
            sub(/\\[[:space:]]*$/, "", line)
            if (getline nextline <= 0) break
            line = line " " nextline
        }
        if (line ~ /dist-upgrade/) print line
    }
' "$TARGET")"

[[ -n "$upgrade_cmd" ]] || fail "no real dist-upgrade invocation found"
if [[ "$(printf '%s\n' "$upgrade_cmd" | grep -c .)" -ne 1 ]]; then
    fail "expected exactly one real dist-upgrade invocation, got: $upgrade_cmd"
fi
case "$upgrade_cmd" in
    *"apt-get -y"*"dist-upgrade"*) ;;
    *) fail "unexpected dist-upgrade invocation: $upgrade_cmd" ;;
esac
case "$upgrade_cmd" in
    *"-o Dpkg::Options::=--force-confdef"*) ;;
    *) fail "dist-upgrade lacks -o Dpkg::Options::=--force-confdef: $upgrade_cmd" ;;
esac
case "$upgrade_cmd" in
    *"-o Dpkg::Options::=--force-confold"*) ;;
    *) fail "dist-upgrade lacks -o Dpkg::Options::=--force-confold: $upgrade_cmd" ;;
esac
pass "dist-upgrade invocation sets --force-confdef and --force-confold"

check_line="$(grep -nF "grep -E '^Remv\\s+(eblocker-icapserver|eblocker-ui)'" "$TARGET" | head -n1 | cut -d: -f1)"
upgrade_line="$(awk '
    /^[[:space:]]*#/ { next }
    /^[[:space:]]*apt-get[[:space:]]/ {
        if ($0 ~ /--just-print/ || $0 ~ /--download-only/) next
        start = NR
        line = $0
        while (line ~ /\\[[:space:]]*$/) {
            sub(/\\[[:space:]]*$/, "", line)
            if (getline nextline <= 0) break
            line = line " " nextline
        }
        if (line ~ /dist-upgrade/) { print start; exit }
    }
' "$TARGET")"
[[ -n "$check_line" && -n "$upgrade_line" ]] || fail "could not locate checks in $TARGET"
[[ "$check_line" -lt "$upgrade_line" ]] || fail "removal guard must run before the real dist-upgrade"
pass "removal guard precedes the real dist-upgrade"

printf 'all updater install-script tests passed\n'
