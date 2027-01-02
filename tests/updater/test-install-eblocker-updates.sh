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
COMMON="$REPO_ROOT/eblocker-icapserver/src/main/package/bin/updater-common.sh"
RESTART_SCRIPT="$REPO_ROOT/eblocker-icapserver/src/main/package/bin/updater-restart-services.sh"
REBOOT_SCRIPT="$REPO_ROOT/eblocker-icapserver/src/main/package/bin/eblocker-reboot.sh"
RECOVERY_SCRIPT="$REPO_ROOT/eblocker-icapserver/src/main/package/bin/recover-eblocker-updates.sh"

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

grep -Fq 'EBLOCKER_UPDATE_AUTOMATIC_MARKER:-/run/eblocker-updater-automatic' "$COMMON" \
    || fail "updater library lacks automatic marker default path"
grep -Fq 'EBLOCKER_UPDATE_NOW_MARKER:-/run/eblocker-updater-now' "$COMMON" \
    || fail "updater library lacks install preemption marker default path"
grep -Fq 'EBLOCKER_UPDATER_REBOOT_NOW_MARKER:-/run/eblocker-updater-reboot-now' "$COMMON" \
    || fail "updater library lacks separate reboot preemption marker default path"
grep -Fq "rm -f \"\$AUTOMATIC_MARKER\"" "$START_SCRIPT" \
    || fail "manual updates-start does not clear the automatic-update marker"
grep -Fq 'NOW_MARKER' "$START_SCRIPT" \
    || fail "manual updates-start does not signal an already waiting automatic run"
grep -Fq 'AUTOMATIC_MARKER' "$START_AUTO_SCRIPT" \
    || fail "updates-start-automatic does not mark automatic updates"
grep -Fq "rm -f \"\$NOW_MARKER\"" "$START_AUTO_SCRIPT" \
    || fail "updates-start-automatic does not clear a stale preemption marker"
grep -Fq 'systemctl start eblocker-updater.service' "$START_AUTO_SCRIPT" \
    || fail "updates-start-automatic does not start eblocker-updater.service"
grep -Fq 'REBOOT_NOW_MARKER' "$START_SCRIPT" \
    || fail "manual updates-start lacks reboot-pending preemption branch"
grep -Fq 'systemctl --no-block start eblocker-reboot.service' "$START_SCRIPT" \
    || fail "manual updates-start reboot-pending branch does not start gated reboot non-blocking"
if grep -Eq 'systemctl[[:space:]]+start[[:space:]]+eblocker-reboot\.service' "$START_SCRIPT"; then
    fail "manual updates-start reboot-pending branch starts gated reboot synchronously"
fi
if grep -Fq 'systemctl start eblocker-updater.service' "$START_SCRIPT"; then :; else
    fail "manual updates-start normal branch lost updater start"
fi
grep -Fq 'REBOOT_PENDING' "$START_AUTO_SCRIPT" \
    || fail "updates-start-automatic lacks reboot-pending guard"
pass "manual and automatic updater start scripts are separated by the marker"

grep -Fq 'updates.start.automatic.command = updates-start-automatic' "$CONFIG" \
    || fail "configuration.properties lacks updates.start.automatic.command"
pass "automatic updater command is configured"

SETTINGS_PATH="/opt/eblocker-icap/updater/settings.conf"
grep -Fq "$SETTINGS_PATH" "$COMMON" \
    || fail "updater common library does not read backend-managed settings file"
grep -Fq 'apply_managed_quiet_settings' "$COMMON" \
    || fail "updater common library lacks managed settings parser"
grep -Fq 'tmp="$file.tmp.$$"' "$COMMON" \
    || fail "updater common library lacks Maven-filtering-safe temp path"
if grep -Fq 'tmp="${file}.tmp.$$"' "$COMMON"; then
    fail "updater common library contains Maven-filtered \${file} expression"
fi
grep -Fq "source \"\$SCRIPT_DIR/updater-common.sh\"" "$TARGET" \
    || fail "install script does not source the shared updater library"
if grep -Eq '(source|\.)[[:space:]]+.*SETTINGS_FILE' "$COMMON" "$TARGET"; then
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

for script in "$COMMON" "$RESTART_SCRIPT" "$REBOOT_SCRIPT" "$RECOVERY_SCRIPT"; do
    [[ -f "$script" ]] || fail "missing updater helper $script"
    bash -n "$script"
done
grep -Fq "EBLOCKER_UPDATER_RUNNING=1" "$SERVICE" \
    || fail "eblocker-updater.service does not set EBLOCKER_UPDATER_RUNNING=1"
grep -Fq "RUNNING_MARKER=\$(running_marker_file)" "$TARGET" \
    || fail "install script does not create updater running marker"
grep -Fq 'mark_reboot_pending' "$TARGET" \
    || fail "install script does not record pending reboot state"
grep -Fq 'deferring staged service restarts until reboot' "$TARGET" \
    || fail "install script does not skip staged restarts when reboot is pending"
grep -Fq 'EBLOCKER_UPDATER_RESTART_SCRIPT' "$TARGET" \
    || fail "install script does not invoke staged restart helper"
grep -Fq 'run_bounded' "$RESTART_SCRIPT" \
    || fail "restart helper lacks bounded drain/restart timeouts"
grep -Fq 'stop_frontend squid.service' "$RESTART_SCRIPT" \
    || fail "restart helper does not drain Squid first"
grep -Fq 'for unit in icapserver certvalidator eblocker-tls-forwarder eblocker-quic-proxy eblocker-quic-proxy.path squid' "$RESTART_SCRIPT" \
    || fail "restart helper lacks controlled restart order"
grep -Fq 'reboot_pending_file' "$REBOOT_SCRIPT" \
    || fail "reboot gate does not use pending state"
grep -Fq 'EBLOCKER_UPDATER_REBOOT_PENDING_FILE' "$COMMON" \
    || fail "common library lacks pending reboot state path"
grep -Fq 'wait_for_quiet_network' "$REBOOT_SCRIPT" \
    || fail "reboot gate lacks quiet wait"
grep -Fq 'clear_reboot_pending' "$REBOOT_SCRIPT" \
    || fail "reboot gate does not clear flags after successful reboot"
grep -Fq 'EBLOCKER_UPDATE_RUNNING_MARKER:-/run/eblocker-updater-running' "$RECOVERY_SCRIPT" \
    || fail "recovery script does not mark updater active during dpkg repair"
grep -Fq 'reboot_gate_pending_or_active' "$RECOVERY_SCRIPT" \
    || fail "recovery script lacks reboot-gate guard"
grep -Fq 'mark_reboot_pending "update-recovery" 0' "$RECOVERY_SCRIPT" \
    || fail "recovery script does not mark a forced pending reboot"
grep -Fq 'eblocker-reboot.sh' "$RECOVERY_SCRIPT" \
    || fail "recovery script does not use the gated reboot path"
if grep -Fq 'systemctl reboot' "$RECOVERY_SCRIPT"; then
    fail "recovery script still calls systemctl reboot directly"
fi
REBOOT_SERVICE="$REPO_ROOT/eblocker-icapserver/src/main/package/systemd/eblocker-reboot.service"
grep -Fq 'EnvironmentFile=-/etc/default/eblocker-updater' "$REBOOT_SERVICE" \
    || fail "eblocker-reboot.service does not load updater environment defaults"
grep -Fq 'ExecStart=/opt/eblocker-icap/bin/eblocker-reboot.sh' "$REBOOT_SERVICE" \
    || fail "eblocker-reboot.service does not use the gated reboot script"
if grep -Fq 'ExecStart=systemctl reboot' "$REBOOT_SERVICE"; then
    fail "eblocker-reboot.service still reboots immediately"
fi
grep -Fq 'shutdown_lifetime 10 seconds' "$REPO_ROOT/eblocker-icapserver/src/main/package/conf/squid.static" \
    || fail "Squid config lacks bounded graceful shutdown drain"
grep -Eq '^EBLOCKER_UPDATE_DRAIN_SECONDS=15$' "$DEFAULTS" \
    || fail "default updater config lacks EBLOCKER_UPDATE_DRAIN_SECONDS=15"
for postinst in "$REPO_ROOT/eblocker-icapserver/src/deb/control/postinst" "$REPO_ROOT/eblocker-baseconfig/src/deb/control/postinst" "$REPO_ROOT/eblocker-certificate-validator/src/deb/control/postinst" "$REPO_ROOT/subprojects/eblocker-squid/debian/eblocker-squid.postinst"; do
    grep -Fq 'BEGIN updater restart staging helpers' "$postinst" \
        || fail "$postinst lacks updater restart staging helpers"
    grep -Fq 'updater_marker_active' "$postinst" \
        || fail "$postinst lacks live PID marker validation"
done
if grep -Fq 'systemctl status eblocker-updater' "$REPO_ROOT/eblocker-icapserver/src/deb/control/postinst"; then
    fail "icapserver postinst still stages based on systemctl status during pre-#184 upgrade"
fi
grep -Fq 'ExecStopPost=/bin/rm -f /run/eblocker-updater-running' "$SERVICE" \
    || fail "eblocker-updater.service lacks ExecStopPost marker cleanup"
grep -Fxq 'StandardOutput=append:/var/log/eblocker-updater/install-eblocker-updates.log' "$SERVICE" \
    || fail "eblocker-updater.service must append stdout log in the root-only log dir"
grep -Fxq 'StandardError=append:/var/log/eblocker-updater/install-eblocker-updates.errors.log' "$SERVICE" \
    || fail "eblocker-updater.service must append stderr log in the root-only log dir"
grep -Fxq 'LogsDirectory=eblocker-updater' "$SERVICE" \
    || fail "eblocker-updater.service lacks root-only LogsDirectory=eblocker-updater"
grep -Fxq 'LogsDirectoryMode=0700' "$SERVICE" \
    || fail "eblocker-updater.service lacks LogsDirectoryMode=0700"
if grep -Fq 'StandardOutput=append:/var/log/eblocker/' "$SERVICE" || \
    grep -Fq 'StandardError=append:/var/log/eblocker/' "$SERVICE"; then
    fail "eblocker-updater.service still appends logs in icapd-owned /var/log/eblocker"
fi
if grep -Eq '^Standard(Output|Error)=truncate:' "$SERVICE"; then
    fail "eblocker-updater.service still truncates logs via systemd truncate: mode"
fi
grep -Fq 'truncate_updater_logs' "$TARGET" \
    || fail "install script does not truncate updater logs once at startup"
grep -Fq 'truncate_updater_logs()' "$COMMON" \
    || fail "updater common library lacks startup log truncation helper"
grep -Fxq 'UMask=0077' "$SERVICE" \
    || fail "eblocker-updater.service lacks UMask=0077"
grep -Fq 'UMask=0077' "$REBOOT_SERVICE" \
    || fail "eblocker-reboot.service lacks UMask=0077"
grep -Fxq 'LogsDirectory=eblocker-updater' "$REBOOT_SERVICE" \
    || fail "eblocker-reboot.service lacks root-only LogsDirectory=eblocker-updater"
grep -Fxq 'LogsDirectoryMode=0700' "$REBOOT_SERVICE" \
    || fail "eblocker-reboot.service lacks LogsDirectoryMode=0700"
grep -Fxq 'StandardOutput=append:/var/log/eblocker-updater/eblocker-reboot.log' "$REBOOT_SERVICE" \
    || fail "eblocker-reboot.service stdout log not in root-only log dir"
grep -Fxq 'StandardError=append:/var/log/eblocker-updater/eblocker-reboot.errors.log' "$REBOOT_SERVICE" \
    || fail "eblocker-reboot.service stderr log not in root-only log dir"
for consumer in updates-failed updates-running-info updates-download-start updates-recovery-start diagnostics-report; do
    grep -Fq '/var/log/eblocker-updater' "$REPO_ROOT/eblocker-icapserver/src/main/package/scripts/$consumer" \
        || fail "consumer $consumer does not use the root-only updater log dir"
done
grep -Fq 'migrate_updater_logs /var/log/eblocker /var/log/eblocker-updater' \
    "$REPO_ROOT/eblocker-icapserver/src/deb/control/postinst" \
    || fail "icapserver postinst does not migrate/ensure the root-only updater log dir"
grep -Fq '/var/log/eblocker-updater' "$COMMON" \
    || fail "updater-common.sh default log dir is not root-only"
if grep -rn -F -e '/var/log/eblocker/install-eblocker-updates' -e '/var/log/eblocker/recover-eblocker-updates' -e '/var/log/eblocker/eblocker-reboot' \
    "$REPO_ROOT/eblocker-icapserver/src/main/package" >/dev/null 2>&1; then
    fail "packaged scripts/units still reference the old updater log paths"
fi
grep -Fq 'TimeoutStartSec=90000s' "$REBOOT_SERVICE" \
    || fail "eblocker-reboot.service timeout below worst-case wait+drain budget"
grep -Fq 'ConditionPathExists=/run/reboot-required' "$REBOOT_SERVICE" \
    || fail "eblocker-reboot.service lost Debian reboot-required condition"
if grep -Fq 'touch /run/reboot-required' "$REPO_ROOT/eblocker-icapserver/src/deb/control/postinst"; then
    fail "icapserver postinst still requests reboot for pure eBlocker updates"
fi
grep -Fq 'test-restart-bundling.sh' "$REPO_ROOT/.github/workflows/verify.yml" \
    || fail "verify workflow does not run test-restart-bundling.sh"
grep -Fq 'test-updater-logging.sh' "$REPO_ROOT/.github/workflows/verify.yml" \
    || fail "verify workflow does not run test-updater-logging.sh"
grep -Fq 'test-packaged-helpers.sh' "$REPO_ROOT/.github/workflows/verify.yml" \
    || fail "verify workflow does not run extracted-deb helper checks"
pass "restart bundling/drain helpers, units, defaults and postinst guards are wired"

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
