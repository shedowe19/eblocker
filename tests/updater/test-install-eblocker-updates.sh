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

case "$upgrade_cmd" in
    *"--no-download"*) ;;
    *) fail "install dist-upgrade must use --no-download after pre-downloading: $upgrade_cmd" ;;
esac
pass "install dist-upgrade uses --no-download"

grep -Fq 'apt-get -y --download-only dist-upgrade' "$TARGET" \
    || fail "updater does not pre-download packages before waiting"
grep -Fq 'Could not download packages for dist-upgrade' "$TARGET" \
    || fail "download failure does not abort with error tag"
grep -Fq 'package plan changed while waiting, downloading updated packages' "$TARGET" \
    || fail "plan change after wait is not re-downloaded"
download_line="$(grep -nF 'apt-get -y --download-only dist-upgrade' "$TARGET" | head -n1 | cut -d: -f1)"
wait_line="$(awk '/^[[:space:]]*wait_for_quiet_network[[:space:]]+"/ { print NR; exit }' "$TARGET")"
install_line="$(awk '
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
[[ -n "$download_line" && -n "$wait_line" && -n "$install_line" ]] || fail "could not locate download/wait/install lines"
[[ "$download_line" -lt "$wait_line" ]] || fail "download must happen before the quiet-network wait"
[[ "$wait_line" -lt "$install_line" ]] || fail "installation must happen after the quiet-network wait"
pass "download precedes wait and installation follows wait"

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
grep -Fq 'touch /run/eblocker-updater-now' "$START_SCRIPT" \
    || fail "manual updates-start does not signal an already waiting automatic run"
grep -Fq 'touch /run/eblocker-updater-automatic' "$START_AUTO_SCRIPT" \
    || fail "updates-start-automatic does not mark automatic updates"
grep -Fq 'rm -f /run/eblocker-updater-now' "$START_AUTO_SCRIPT" \
    || fail "updates-start-automatic does not clear a stale preemption marker"
grep -Fq 'systemctl start eblocker-updater.service' "$START_AUTO_SCRIPT" \
    || fail "updates-start-automatic does not start eblocker-updater.service"
pass "manual and automatic updater start scripts are separated by the marker"

grep -Fq 'updates.start.automatic.command = updates-start-automatic' "$CONFIG" \
    || fail "configuration.properties lacks updates.start.automatic.command"
pass "automatic updater command is configured"

SETTINGS_PATH="/opt/eblocker-icap/updater/settings.conf"
grep -Fq "$SETTINGS_PATH" "$TARGET" \
    || fail "install script does not read backend-managed settings file"
grep -Fq 'apply_managed_quiet_settings' "$TARGET" \
    || fail "install script lacks managed settings parser"
if grep -Eq '(source|\.)[[:space:]]+.*SETTINGS_FILE' "$TARGET"; then
    fail "managed settings file must not be sourced as shell code"
fi
JAVA_STORE="$REPO_ROOT/eblocker-icapserver/src/main/java/org/eblocker/server/common/update/QuietUpdateSettingsStore.java"
grep -Fq '"/opt/eblocker-icap/updater"' "$JAVA_STORE" \
    || fail "QuietUpdateSettingsStore does not use the packaged updater directory"
grep -Fq 'settings.conf' "$JAVA_STORE" \
    || fail "QuietUpdateSettingsStore does not write settings.conf"
FACTORY_RESET="$REPO_ROOT/eblocker-icapserver/src/main/package/scripts/factory_reset"
grep -Fq 'rm -f /opt/eblocker-icap/updater/settings.conf' "$FACTORY_RESET" \
    || fail "factory reset does not remove managed updater settings"
pass "managed updater settings file path and parser are wired"

python3 - "$REPO_ROOT/eblocker-icapserver/pom.xml" <<'PY' || fail "eblocker-updater is not packaged as a dpkg conffile"
import sys
import xml.etree.ElementTree as ET

ns = {'m': 'http://maven.apache.org/POM/4.0.0'}
root = ET.parse(sys.argv[1]).getroot()
updater_conffile = False
directory_excludes_updater = False
for plugin in root.findall('.//m:plugin', ns):
    artifact = plugin.findtext('m:artifactId', namespaces=ns)
    if artifact != 'jdeb':
        continue
    for data in plugin.findall('.//m:data', ns):
        src = (data.findtext('m:src', namespaces=ns) or '').strip()
        conffile = (data.findtext('m:conffile', namespaces=ns) or '').strip()
        prefix = (data.findtext('m:mapper/m:prefix', namespaces=ns) or '').strip()
        excludes = (data.findtext('m:excludes', namespaces=ns) or '').strip()
        if src.endswith('package/default/eblocker-updater') and prefix == '/etc/default' and conffile == 'true':
            updater_conffile = True
        if src.endswith('package/default/') and prefix == '/etc/default':
            if conffile == 'true' or 'eblocker-updater' in [x.strip() for x in excludes.split(',')]:
                directory_excludes_updater = True
if not updater_conffile:
    sys.exit('missing dedicated jdeb data entry with conffile=true for /etc/default/eblocker-updater')
if not directory_excludes_updater:
    sys.exit('package/default directory entry must exclude eblocker-updater to avoid duplicate install')
updater_dir = False
for plugin in root.findall('.//m:plugin', ns):
    artifact = plugin.findtext('m:artifactId', namespaces=ns)
    if artifact != 'jdeb':
        continue
    for data in plugin.findall('.//m:data', ns):
        if data.findtext('m:type', namespaces=ns) != 'template':
            continue
        paths = [(x.text or '').strip() for x in data.findall('m:paths/m:path', ns)]
        if '/opt/eblocker-icap/updater' not in paths:
            continue
        if data.findtext('m:mapper/m:user', namespaces=ns) != 'icapd':
            continue
        if data.findtext('m:mapper/m:group', namespaces=ns) != 'icapd':
            continue
        if data.findtext('m:mapper/m:dirmode', namespaces=ns) != '750':
            continue
        updater_dir = True
if not updater_dir:
    sys.exit('missing jdeb template entry for /opt/eblocker-icap/updater (icapd:icapd 0750)')
PY
pass "eblocker-updater is packaged as a dpkg conffile and managed settings dir is packaged"

printf 'all updater install-script tests passed\n'
