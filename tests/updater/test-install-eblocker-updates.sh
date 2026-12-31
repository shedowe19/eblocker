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

SERVICE="$REPO_ROOT/eblocker-icapserver/src/main/package/systemd/eblocker-updater.service"
DEFAULTS="$REPO_ROOT/eblocker-icapserver/src/main/package/default/eblocker-updater"
START_SCRIPT="$REPO_ROOT/eblocker-icapserver/src/main/package/scripts/updates-start"
START_AUTO_SCRIPT="$REPO_ROOT/eblocker-icapserver/src/main/package/scripts/updates-start-automatic"
CONFIG="$REPO_ROOT/eblocker-icapserver/src/main/resources/configuration.properties"

grep -Fq 'EnvironmentFile=-/etc/default/eblocker-updater' "$SERVICE" \
    || fail "eblocker-updater.service does not load /etc/default/eblocker-updater"
pass "eblocker-updater.service loads /etc/default/eblocker-updater"

for key in EBLOCKER_QUIET_UPDATE EBLOCKER_QUIET_UPDATE_MAX_WAIT EBLOCKER_QUIET_UPDATE_WINDOW EBLOCKER_QUIET_UPDATE_INTERVAL EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB; do
    grep -Eq "^${key}=[0-9]+$" "$DEFAULTS" || fail "default file lacks active setting $key"
done
grep -Eq '^EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=8$' "$DEFAULTS" \
    || fail "default quiet-network threshold must cover typical 128-192 kbit/s audio (8 KiB/s)"
pass "default updater configuration documents active quiet-network settings"

grep -Fq 'rm -f /run/eblocker-updater-automatic' "$START_SCRIPT" \
    || fail "manual updates-start does not clear the automatic-update marker"
grep -Fq 'touch /run/eblocker-updater-automatic' "$START_AUTO_SCRIPT" \
    || fail "updates-start-automatic does not mark automatic updates"
grep -Fq 'systemctl start eblocker-updater.service' "$START_AUTO_SCRIPT" \
    || fail "updates-start-automatic does not start eblocker-updater.service"
pass "manual and automatic updater start scripts are separated by the marker"

grep -Fq 'updates.start.automatic.command = updates-start-automatic' "$CONFIG" \
    || fail "configuration.properties lacks updates.start.automatic.command"
pass "automatic updater command is configured"

printf 'all updater install-script tests passed\n'
