#!/usr/bin/env bash
# Regression tests for issue #213:
# - the dhclient updateIP hook writes the DHCP log via an O_NOFOLLOW/fstat root
#   helper into a root-only 0700 directory, never through shell redirection
# - the helper rejects symlinks, FIFOs, hardlinks, foreign owners and unsafe dirs
# - baseconfig postinst migrates the legacy log and the stock legacy conffile
#   race-safely while preserving locally modified hooks
# - log-read-safe safely reads/greps/copies diagnostics sources by fd
# - diagnostics-report keeps DHCP event and system-log output while skipping
#   symlinked/FIFO/hardlink/foreign sources
set -euo pipefail

if [[ "$(id -u)" != 0 ]]; then
    if command -v sudo >/dev/null 2>&1 && sudo -n true 2>/dev/null; then
        exec sudo -n -E -- "${BASH:-/bin/bash}" \
            "$(cd "$(dirname "$0")" && pwd)/$(basename "$0")" "$@"
    fi
fi

root=$(cd "$(dirname "$0")/../.." && pwd)
hook="$root/eblocker-baseconfig/src/main/setup/etc/dhcp/dhclient-exit-hooks.d/updateIP"
writer="$root/eblocker-baseconfig/src/main/package/bin/eblocker-dhcp-log"
tmpfiles="$root/eblocker-baseconfig/src/main/package/tmpfiles/eblocker-dhcp.conf"
base_postinst="$root/eblocker-baseconfig/src/deb/control/postinst"
base_pom="$root/eblocker-baseconfig/pom.xml"
safe_log="$root/eblocker-icapserver/src/main/package/bin/log-read-safe"
diag="$root/eblocker-icapserver/src/main/package/scripts/diagnostics-report"
icap_pom="$root/eblocker-icapserver/pom.xml"
temp=$(mktemp -d /tmp/opencode-dhcp-hardening.XXXXXX)
trap 'rm -rf -- "$temp"' EXIT
cd "$temp"

fail() {
    printf 'FAIL: %s\n' "$*" >&2
    exit 1
}

pass() {
    printf 'PASS: %s\n' "$*"
}

for file in "$hook" "$writer" "$tmpfiles" "$base_postinst" "$base_pom" "$safe_log" "$diag" "$icap_pom"; do
    [[ -f "$file" ]] || fail "missing $file"
done
sh -n "$base_postinst"
bash -n "$hook" "$diag"
perl -c "$writer" >/dev/null
perl -c "$safe_log" >/dev/null

# --- 1. Static and packaging assertions ------------------------------------
if grep -Fq '/var/log/eblocker/lastreceived_dhcp_ip.log' "$hook"; then
    fail "updateIP still references the icapd-owned legacy DHCP log path"
fi
if grep -Eq '>[[:space:]]*\$LOGFILE|>>[[:space:]]*\$LOGFILE|echo .*lastreceived_dhcp_ip' "$hook"; then
    fail "updateIP still writes the DHCP log via shell redirection"
fi
grep -Fq 'DHCP_LOG_DIR=/var/log/eblocker-dhcp' "$hook" \
    || fail "updateIP does not use the root-only DHCP log directory"
grep -Fq 'DHCP_LOG_HELPER=/opt/eblocker-baseconfig/bin/eblocker-dhcp-log' "$hook" \
    || fail "updateIP does not use the safe DHCP log helper"
grep -Fq '"$DHCP_LOG_HELPER" write "$DHCP_LOG_DIR"' "$hook" \
    || fail "updateIP does not call the helper with write"
grep -Eq '^d /var/log/eblocker-dhcp 0700 root root -$' "$tmpfiles" \
    || fail "tmpfiles entry for /var/log/eblocker-dhcp missing or wrong"
pass "updateIP uses the safe helper through a root-only DHCP log directory"

dev_logs="$root/eblocker-icapserver/src/main/package/scripts/developer_logs"
bash -n "$dev_logs"
grep -Fq 'SAFE_LOG="$(cd -- "$(dirname -- "$0")/.." && pwd)/bin/log-read-safe"' "$dev_logs" \
    || fail "developer_logs does not locate log-read-safe"
grep -Fq '"$SAFE_LOG" copy "$log_file" icapd "$extra_tmp"' "$dev_logs" \
    || fail "developer_logs does not safe-copy the system log"
grep -Fq 'if [ "$source" = "system" ]; then' "$dev_logs" \
    || fail "developer_logs lacks the system-log safe-copy branch"
pass "developer_logs reads the icapd-owned system log via the safe helper copy"

for needle in \
    'read_dhcp_log()' \
    'EBLOCKER_LOG_READ_HELPER:-/opt/eblocker-icap/bin/log-read-safe' \
    'EBLOCKER_DHCP_LOG_DIR:-/var/log/eblocker-dhcp' \
    'EBLOCKER_SYSTEM_LOG_DIR:-/var/log/eblocker' \
    '"$SAFE_LOG" grep "$SYSTEM_LOG_DIR" eblocker-system.log' \
    '"$SAFE_LOG" copy /var/log/openvpn.log root' \
    '"$SAFE_LOG" copy /var/log/certvalidator/certificate-validator.log certvalidatord' \
    '"$SAFE_LOG" copy /var/lib/dhcp/dhcpd.leases root' \
    '"$SAFE_LOG" read /opt/eblocker-icap/keys/ssl/eblocker.cert icapd'; do
    grep -Fq -- "$needle" "$diag" || fail "diagnostics-report missing safe read wiring: $needle"
done
if grep -Fq 'cat /var/log/eblocker/lastreceived_dhcp_ip.log' "$diag"; then
    fail "diagnostics-report still cats the legacy DHCP log directly"
fi
if grep -Eq 'zgrep[[:space:]].*/var/log/eblocker/eblocker-system\.log' "$diag"; then
    fail "diagnostics-report still zgreps the icapd-owned system log glob directly"
fi
if grep -Eq 'cp[[:space:]]+/var/log/(openvpn\.log|certvalidator/|sysstat)|cp[[:space:]]+/var/lib/dhcp/dhcpd\.leases' "$diag"; then
    fail "diagnostics-report still copies logs directly"
fi
for needle in \
    'if [ "$#" -ne 3 ]; then' \
    'validate_output_dir()' \
    'refusing unsafe output directory' \
    'mktemp -d /run/eblocker-diagnostics.XXXXXX' \
    'STAGE_DIR=$(mktemp -d' \
    '"$SAFE_LOG" publish-tree "$STAGE_DIR" "$DEST_DIR" "$DEST_OWNER_UID"'; do
    grep -Fq -- "$needle" "$diag" || fail "diagnostics-report missing root-safe output wiring: $needle"
done
if grep -Fq 'chown --recursive' "$diag"; then
    fail "diagnostics-report still contains recursive chown over caller OUT_DIR"
fi
if grep -Fq 'OUT_DIR' "$diag"; then
    fail "diagnostics-report still uses unvalidated caller OUT_DIR"
fi
pass "diagnostics-report routes root log reads through helper and stages/publishes output safely"

grep -Fq '# BEGIN dhcp log directory migration' "$base_postinst" \
    || fail "baseconfig postinst lacks DHCP log migration block"
grep -Fq '# BEGIN dhcp hook conffile migration' "$base_postinst" \
    || fail "baseconfig postinst lacks DHCP hook conffile migration block"
grep -Fq 'migrate_dhcp_logs /var/log/eblocker /var/log/eblocker-dhcp' "$base_postinst" \
    || fail "baseconfig postinst does not invoke DHCP log migration"
grep -Fq 'migrate_dhcp_hook /etc/dhcp/dhclient-exit-hooks.d/updateIP' "$base_postinst" \
    || fail "baseconfig postinst does not invoke DHCP hook migration"
grep -Fq 'ba44ff9675fc499d08eba84108ff81967e757aa841066447cc36d34caf4b6308' "$base_postinst" \
    || fail "baseconfig postinst lacks the known stock legacy hook hash"

python3 - "$base_pom" "$icap_pom" <<'PY' || fail "packaging config for DHCP hardening is incomplete"
import sys
import xml.etree.ElementTree as ET

base_ns = {'m': 'http://maven.apache.org/POM/4.0.0'}
base = ET.parse(sys.argv[1]).getroot()
icap = ET.parse(sys.argv[2]).getroot()

def has_data(root, ns, *, src_suffix=None, prefix=None, paths=None, conffile=None,
             filemode=None, dirmode=None, user=None, group=None):
    for plugin in root.findall('.//m:plugin', ns):
        if plugin.findtext('m:artifactId', namespaces=ns) != 'jdeb':
            continue
        for data in plugin.findall('.//m:data', ns):
            src = (data.findtext('m:src', namespaces=ns) or '').strip()
            dst = (data.findtext('m:dst', namespaces=ns) or '').strip()
            pref = (data.findtext('m:mapper/m:prefix', namespaces=ns) or '').strip()
            fm = (data.findtext('m:mapper/m:filemode', namespaces=ns) or '').strip()
            dm = (data.findtext('m:mapper/m:dirmode', namespaces=ns) or '').strip()
            usr = (data.findtext('m:mapper/m:user', namespaces=ns) or '').strip()
            grp = (data.findtext('m:mapper/m:group', namespaces=ns) or '').strip()
            cf = (data.findtext('m:conffile', namespaces=ns) or '').strip()
            ps = [(p.text or '').strip() for p in data.findall('.//m:paths/m:path', ns)]
            if src_suffix is not None and not src.endswith(src_suffix):
                continue
            if dst and prefix is not None:
                continue
            if prefix is not None and pref != prefix:
                continue
            if paths is not None and ps != paths:
                continue
            if conffile is not None and cf != conffile:
                continue
            if filemode is not None and fm != filemode:
                continue
            if dirmode is not None and dm != dirmode:
                continue
            if user is not None and usr != user:
                continue
            if group is not None and grp != group:
                continue
            return True
    return False

checks = [
    ('baseconfig helper bin directory', has_data(base, base_ns,
        src_suffix='package/bin/', prefix='/opt/eblocker-baseconfig/bin', filemode='755', user='root', group='root')),
    ('baseconfig canonical updateIP share', has_data(base, base_ns,
        src_suffix='package/etc/dhcp/dhclient-exit-hooks.d/updateIP', prefix='/opt/eblocker-baseconfig/share',
        filemode='644', user='root', group='root')),
    ('baseconfig tmpfiles entry', has_data(base, base_ns,
        src_suffix='package/tmpfiles/eblocker-dhcp.conf', prefix='/lib/tmpfiles.d',
        filemode='644', user='root', group='root')),
    ('baseconfig root-only /var/log/eblocker-dhcp directory', has_data(base, base_ns,
        paths=['/var/log/eblocker-dhcp'], dirmode='700', user='root', group='root')),
    ('baseconfig updateIP still a conffile', has_data(base, base_ns,
        src_suffix='package/etc/', prefix='/etc', conffile='true')),
    ('icapserver bin directory packages helper', has_data(icap, base_ns,
        src_suffix='package/bin/', prefix='/opt/eblocker-icap/bin', filemode='755')),
]
for label, ok in checks:
    if not ok:
        sys.exit('missing packaging entry: ' + label)
PY
pass "baseconfig/icapserver poms package helper, hook share, tmpfiles and 0700 log dir"

# --- 2. DHCP writer helper adversarial and functional tests ----------------
hdir="$temp/dhcp-log"
mkdir -p "$hdir"
chmod 700 "$hdir"
logfile="$hdir/lastreceived_dhcp_ip.log"

timeout 5 "$writer" write "$hdir" "line one" "192.0.2.10" \
    || fail "writer failed on legitimate log directory"
[[ -f "$logfile" && ! -L "$logfile" ]] || fail "writer did not create a regular DHCP log"
[[ "$(stat -c '%a %u %g' "$logfile")" == "600 0 0" ]] \
    || fail "writer created DHCP log with wrong mode/owner: $(stat -c '%a %u %g' "$logfile")"
[[ "$(cat "$logfile")" == "$(printf 'line one\n192.0.2.10')" ]] \
    || fail "writer wrote wrong DHCP log content"
printf 'stale much longer content\nsecond stale line\nthird stale line\n' > "$logfile"
chmod 644 "$logfile"
timeout 5 "$writer" write "$hdir" "line two" "192.0.2.11" \
    || fail "writer failed rewriting existing log"
[[ "$(cat "$logfile")" == "$(printf 'line two\n192.0.2.11')" ]] \
    || fail "writer did not truncate/rewrite DHCP log"
[[ "$(stat -c %a "$logfile")" == 600 ]] || fail "writer did not tighten existing DHCP log mode"
pass "DHCP writer creates/rewrites 0600 root logs with exact content"

missing_dir="$temp/missing-dhcp-dir"
timeout 5 "$writer" write "$missing_dir" "created line" "192.0.2.12" \
    || fail "writer failed creating missing log directory"
[[ -d "$missing_dir" && ! -L "$missing_dir" ]] || fail "writer did not create real log directory"
[[ "$(stat -c '%a %u %g' "$missing_dir")" == "700 0 0" ]] \
    || fail "writer-created log directory is not 0700 root:root"
grep -Fxq '192.0.2.12' "$missing_dir/lastreceived_dhcp_ip.log" \
    || fail "writer-created log missing content"
pass "DHCP writer creates a missing root-only 0700 log directory safely"

victim="$temp/writer-victim"
printf 'do not overwrite victim\n' > "$victim"
chmod 644 "$victim"
victim_meta=$(stat -c '%a %u %g %h' "$victim")
victim_sha=$(sha256sum "$victim" | cut -d' ' -f1)

rm -f "$logfile"
ln -s "$victim" "$logfile"
if timeout 5 "$writer" write "$hdir" "evil line" "203.0.113.1" >/dev/null 2>&1; then
    fail "writer accepted symlinked DHCP log"
fi
[[ -L "$logfile" ]] || fail "writer replaced symlinked DHCP log path"
[[ "$(sha256sum "$victim" | cut -d' ' -f1)" == "$victim_sha" ]] \
    || fail "writer followed symlink and modified victim"
[[ "$(stat -c '%a %u %g %h' "$victim")" == "$victim_meta" ]] \
    || fail "writer changed symlink victim metadata"
rm -f "$logfile"
pass "DHCP writer refuses symlinked log target without touching victim"

mkfifo "$logfile"
if timeout 5 "$writer" write "$hdir" "evil line" "203.0.113.2" >/dev/null 2>&1; then
    fail "writer accepted FIFO DHCP log"
fi
[[ -p "$logfile" ]] || fail "writer replaced FIFO log path"
rm -f "$logfile"
pass "DHCP writer refuses FIFO log target without blocking"

ln "$victim" "$logfile"
if timeout 5 "$writer" write "$hdir" "evil line" "203.0.113.3" >/dev/null 2>&1; then
    fail "writer accepted hardlinked DHCP log"
fi
[[ "$(stat -c %h "$logfile")" == 2 ]] || fail "writer replaced hardlinked log path"
[[ "$(sha256sum "$victim" | cut -d' ' -f1)" == "$victim_sha" ]] \
    || fail "writer modified hardlink victim"
rm -f "$logfile"

printf 'foreign log keep\n' > "$logfile"
chown 65534:65534 "$logfile"
chmod 600 "$logfile"
foreign_sha=$(sha256sum "$logfile" | cut -d' ' -f1)
if timeout 5 "$writer" write "$hdir" "evil line" "203.0.113.4" >/dev/null 2>&1; then
    fail "writer accepted foreign-owned DHCP log"
fi
[[ "$(sha256sum "$logfile" | cut -d' ' -f1)" == "$foreign_sha" ]] \
    || fail "writer modified foreign-owned DHCP log"
rm -f "$logfile"

mkdir "$logfile"
if timeout 5 "$writer" write "$hdir" "evil line" "203.0.113.5" >/dev/null 2>&1; then
    fail "writer accepted directory at DHCP log path"
fi
[[ -d "$logfile" && ! -L "$logfile" ]] || fail "writer replaced directory log path"
rmdir "$logfile"
pass "DHCP writer refuses FIFO, hardlink, foreign-owned and directory log targets"

real_dir="$temp/writer-real-dir"
mkdir -m 700 "$real_dir"
ln -s "$real_dir" "$temp/writer-link-dir"
if timeout 5 "$writer" write "$temp/writer-link-dir" "evil" "203.0.113.6" >/dev/null 2>&1; then
    fail "writer accepted symlinked log directory"
fi
[[ -z "$(ls -A "$real_dir")" ]] || fail "writer wrote through symlinked log directory"
rm -f "$temp/writer-link-dir"

unsafe_dir="$temp/writer-unsafe-dir"
mkdir "$unsafe_dir"
chmod 770 "$unsafe_dir"
if timeout 5 "$writer" write "$unsafe_dir" "evil" "203.0.113.7" >/dev/null 2>&1; then
    fail "writer accepted group-writable log directory"
fi
[[ ! -e "$unsafe_dir/lastreceived_dhcp_ip.log" ]] || fail "writer wrote into insecure directory"
rm -rf "$unsafe_dir"

foreign_dir="$temp/writer-foreign-dir"
mkdir -m 700 "$foreign_dir"
chown 65534:65534 "$foreign_dir"
if timeout 5 "$writer" write "$foreign_dir" "evil" "203.0.113.8" >/dev/null 2>&1; then
    fail "writer accepted foreign-owned log directory"
fi
[[ ! -e "$foreign_dir/lastreceived_dhcp_ip.log" ]] || fail "writer wrote into foreign directory"
rm -rf "$foreign_dir"
pass "DHCP writer rejects symlinked, group-writable and foreign-owned log directories"

# Race: swap the log path between symlink and regular file while writing.
race_victim="$temp/writer-race-victim"
printf 'race victim keep\n' > "$race_victim"
race_victim_sha=$(sha256sum "$race_victim" | cut -d' ' -f1)
rm -f "$logfile"
(
    for _ in $(seq 1 80); do
        rm -f "$logfile" 2>/dev/null || true
        ln -s "$race_victim" "$logfile" 2>/dev/null || true
        rm -f "$logfile" 2>/dev/null || true
        : > "$logfile" 2>/dev/null || true
    done
) &
racer_pid=$!
for i in $(seq 1 80); do
    timeout 5 "$writer" write "$hdir" "race $i" "192.0.2.$((i % 200 + 1))" >/dev/null 2>&1 || true
done
wait "$racer_pid" 2>/dev/null || true
[[ "$(sha256sum "$race_victim" | cut -d' ' -f1)" == "$race_victim_sha" ]] \
    || fail "writer race modified symlink victim"
rm -f "$logfile"
pass "DHCP writer race keeps symlink victim untouched (fd-based O_NOFOLLOW/fstat)"

# Hook functional behavior with stubbed redis-cli/ifdown/ifup and temp paths.
hook_test_dir="$temp/hook-dhcp"
mkdir -m 700 "$hook_test_dir"
sed \
    -e "s#/opt/eblocker-baseconfig/bin/eblocker-dhcp-log#$writer#g" \
    -e "s#/var/log/eblocker-dhcp#$hook_test_dir#g" \
    "$hook" > "$temp/updateIP.test"
bash -n "$temp/updateIP.test"
fakebin="$temp/hook-bin"
mkdir -p "$fakebin"
cat > "$fakebin/redis-cli" <<EOF
#!/bin/bash
printf '%s\n' "\$*" >> "$temp/redis-calls"
exit 0
EOF
cat > "$fakebin/ifdown" <<EOF
#!/bin/bash
printf 'ifdown %s\n' "\$*" >> "$temp/if-calls"
exit 0
EOF
cat > "$fakebin/ifup" <<EOF
#!/bin/bash
printf 'ifup %s\n' "\$*" >> "$temp/if-calls"
exit 0
EOF
chmod +x "$fakebin"/*
: > "$temp/redis-calls"
PATH="$fakebin:$PATH" reason=BOUND interface=eth1 new_ip_address=10.9.8.7 \
    new_routers='10.9.8.1 10.9.8.2' new_domain_name_servers='1.1.1.1 8.8.8.8' \
    bash "$temp/updateIP.test" || fail "updateIP hook failed for BOUND event"
grep -Fq 'At ' "$hook_test_dir/lastreceived_dhcp_ip.log" \
    || fail "updateIP did not write DHCP event through helper"
grep -Fxq '10.9.8.7' "$hook_test_dir/lastreceived_dhcp_ip.log" \
    || fail "updateIP log missing new IP"
grep -Fq 'the ethernet interface eth1 got this address assigned:' "$hook_test_dir/lastreceived_dhcp_ip.log" \
    || fail "updateIP log missing interface text"
grep -Fq 'PUBLISH dhcp_ip:in eth1 10.9.8.7 10.9.8.1,10.9.8.2 1.1.1.1,8.8.8.8' "$temp/redis-calls" \
    || fail "updateIP did not preserve redis publish payload"
[[ "$(stat -c '%a %u' "$hook_test_dir/lastreceived_dhcp_ip.log")" == "600 0" ]] \
    || fail "updateIP helper log mode/owner changed"
: > "$temp/redis-calls"
PATH="$fakebin:$PATH" reason=BOUND interface=eth0 new_ip_address=10.9.8.8 \
    new_routers='10.9.8.1' new_domain_name_servers='1.1.1.1' \
    bash "$temp/updateIP.test" || fail "updateIP hook failed for eth0 BOUND event"
grep -Fq 'ifdown eth0:0' "$temp/if-calls" || fail "updateIP lost eth0 alias ifdown behavior"
grep -Fq 'ifup eth0:1' "$temp/if-calls" || fail "updateIP lost eth0 alias ifup behavior"
: > "$temp/redis-calls"
printf 'unchanged\n' > "$hook_test_dir/lastreceived_dhcp_ip.log"
PATH="$fakebin:$PATH" reason=RENEW interface=eth1 new_ip_address=10.9.8.9 \
    new_routers='10.9.8.1' new_domain_name_servers='1.1.1.1' \
    bash "$temp/updateIP.test" || fail "updateIP hook failed for non-BOUND event"
[[ "$(cat "$hook_test_dir/lastreceived_dhcp_ip.log")" == 'unchanged' ]] \
    || fail "updateIP wrote log for non-BOUND event"
[[ ! -s "$temp/redis-calls" ]] || fail "updateIP published redis for non-BOUND event"
pass "updateIP hook preserves BOUND logging, eth0 aliases and redis publish"

# Hook must still publish Redis when the log target is unsafe (helper fail-safe).
victim2="$temp/hook-victim"
printf 'hook victim keep\n' > "$victim2"
victim2_sha=$(sha256sum "$victim2" | cut -d' ' -f1)
rm -f "$hook_test_dir/lastreceived_dhcp_ip.log"
ln -s "$victim2" "$hook_test_dir/lastreceived_dhcp_ip.log"
: > "$temp/redis-calls"
PATH="$fakebin:$PATH" reason=BOUND interface=eth1 new_ip_address=10.9.8.10 \
    new_routers='10.9.8.1' new_domain_name_servers='1.1.1.1' \
    bash "$temp/updateIP.test" || fail "updateIP aborted on unsafe log target"
[[ "$(sha256sum "$victim2" | cut -d' ' -f1)" == "$victim2_sha" ]] \
    || fail "updateIP modified symlink victim"
grep -Fq 'PUBLISH dhcp_ip:in eth1 10.9.8.10' "$temp/redis-calls" \
    || fail "updateIP skipped redis publish when log target was unsafe"
pass "updateIP fails safe on unsafe log target and still publishes Redis"

# --- 3. Baseconfig postinst DHCP log migration ----------------------------
migration_helpers="$temp/dhcp-log-migration.sh"
sed -n '/^# BEGIN dhcp log directory migration/,/^# END dhcp log directory migration/p' \
    "$base_postinst" > "$migration_helpers"
[[ -s "$migration_helpers" ]] || fail "postinst DHCP log migration block missing"
sh -n "$migration_helpers"

olddir="$temp/legacy-dhcp"
newdir="$temp/root-dhcp"
mkdir -p "$olddir"
printf 'At old time interface eth0 got 192.0.2.20\n' > "$olddir/lastreceived_dhcp_ip.log"
chmod 644 "$olddir/lastreceived_dhcp_ip.log"
sh -c '. "$1"; migrate_dhcp_logs "$2" "$3"' -- "$migration_helpers" "$olddir" "$newdir"
[[ -d "$newdir" && ! -L "$newdir" ]] || fail "postinst did not create DHCP log directory"
[[ "$(stat -c '%a %u %g' "$newdir")" == "700 0 0" ]] \
    || fail "postinst DHCP log directory is not 0700 root:root"
grep -Fq '192.0.2.20' "$newdir/lastreceived_dhcp_ip.log" \
    || fail "postinst did not migrate regular root-owned legacy DHCP log"
[[ ! -e "$olddir/lastreceived_dhcp_ip.log" ]] || fail "postinst left migrated legacy DHCP log behind"
[[ "$(stat -c '%a %u %g' "$newdir/lastreceived_dhcp_ip.log")" == "600 0 0" ]] \
    || fail "postinst did not set migrated DHCP log to 0600 root:root"
pass "postinst migrates legacy regular root DHCP log into 0700 root-only dir"

olddir2="$temp/legacy-dhcp2"
newdir2="$temp/root-dhcp2"
mkdir -p "$olddir2" "$newdir2"
mig_victim="$temp/mig-victim"
printf 'migration victim\n' > "$mig_victim"
mig_victim_sha=$(sha256sum "$mig_victim" | cut -d' ' -f1)
ln -s "$mig_victim" "$olddir2/lastreceived_dhcp_ip.log"
sh -c '. "$1"; migrate_dhcp_logs "$2" "$3"' -- "$migration_helpers" "$olddir2" "$newdir2"
[[ -L "$olddir2/lastreceived_dhcp_ip.log" ]] || fail "postinst consumed legacy symlink DHCP log"
[[ ! -e "$newdir2/lastreceived_dhcp_ip.log" && ! -L "$newdir2/lastreceived_dhcp_ip.log" ]] \
    || fail "postinst migrated legacy symlink DHCP log"
[[ "$(sha256sum "$mig_victim" | cut -d' ' -f1)" == "$mig_victim_sha" ]] \
    || fail "postinst migration modified symlink victim"

rm -f "$olddir2/lastreceived_dhcp_ip.log"
printf 'foreign DHCP log\n' > "$olddir2/lastreceived_dhcp_ip.log"
chown 65534:65534 "$olddir2/lastreceived_dhcp_ip.log"
printf 'migration hard victim\n' > "$temp/mig-hard-victim"
mig_hard_sha=$(sha256sum "$temp/mig-hard-victim" | cut -d' ' -f1)
sh -c '. "$1"; migrate_dhcp_logs "$2" "$3"' -- "$migration_helpers" "$olddir2" "$newdir2"
grep -Fq 'foreign DHCP log' "$olddir2/lastreceived_dhcp_ip.log" \
    || fail "postinst migrated foreign-owned legacy DHCP log"
[[ ! -e "$newdir2/lastreceived_dhcp_ip.log" ]] || fail "postinst copied foreign-owned DHCP log"
chown 0:0 "$olddir2/lastreceived_dhcp_ip.log"
rm -f "$olddir2/lastreceived_dhcp_ip.log"
ln "$temp/mig-hard-victim" "$olddir2/lastreceived_dhcp_ip.log"
sh -c '. "$1"; migrate_dhcp_logs "$2" "$3"' -- "$migration_helpers" "$olddir2" "$newdir2"
[[ "$(stat -c %h "$olddir2/lastreceived_dhcp_ip.log")" == 2 ]] \
    || fail "postinst migrated hardlinked legacy DHCP log"
[[ "$(sha256sum "$temp/mig-hard-victim" | cut -d' ' -f1)" == "$mig_hard_sha" ]] \
    || fail "postinst migration modified hardlink victim"
rm -f "$olddir2/lastreceived_dhcp_ip.log"
mkfifo "$olddir2/lastreceived_dhcp_ip.log"
sh -c '. "$1"; migrate_dhcp_logs "$2" "$3"' -- "$migration_helpers" "$olddir2" "$newdir2"
[[ -p "$olddir2/lastreceived_dhcp_ip.log" ]] || fail "postinst consumed legacy DHCP FIFO"
[[ ! -e "$newdir2/lastreceived_dhcp_ip.log" ]] || fail "postinst copied legacy DHCP FIFO"
rm -f "$olddir2/lastreceived_dhcp_ip.log"
pass "postinst refuses legacy symlink/FIFO/foreign/hardlink DHCP logs"

olddir3="$temp/legacy-dhcp3"
newdir3="$temp/root-dhcp3"
mkdir -p "$olddir3" "$newdir3"
printf 'new target wins\n' > "$newdir3/lastreceived_dhcp_ip.log"
chmod 600 "$newdir3/lastreceived_dhcp_ip.log"
printf 'legacy duplicate\n' > "$olddir3/lastreceived_dhcp_ip.log"
sh -c '. "$1"; migrate_dhcp_logs "$2" "$3"' -- "$migration_helpers" "$olddir3" "$newdir3"
grep -Fxq 'new target wins' "$newdir3/lastreceived_dhcp_ip.log" \
    || fail "postinst overwrote existing new-dir DHCP log"
[[ ! -e "$olddir3/lastreceived_dhcp_ip.log" ]] \
    || fail "postinst left duplicate legacy DHCP log"

# Unsafe existing target (symlink/dangling/directory) is removed without follow.
for kind in symlink dangling directory; do
    old4="$temp/legacy-dhcp-$kind"
    new4="$temp/root-dhcp-$kind"
    mkdir -p "$old4" "$new4"
    target4="$new4/lastreceived_dhcp_ip.log"
    case "$kind" in
        symlink)
            ln -s "$mig_victim" "$target4"
            ;;
        dangling)
            ln -s "$temp/dangling-must-not-exist" "$target4"
            ;;
        directory)
            mkdir -p "$target4/sub"
            ln -s "$mig_victim" "$target4/victim-link"
            printf 'inside dir\n' > "$target4/sub/file"
            ;;
    esac
    sh -c '. "$1"; migrate_dhcp_logs "$2" "$3"' -- "$migration_helpers" "$old4" "$new4"
    [[ ! -e "$target4" && ! -L "$target4" ]] \
        || fail "postinst left unsafe $kind at DHCP target"
done
[[ "$(sha256sum "$mig_victim" | cut -d' ' -f1)" == "$mig_victim_sha" ]] \
    || fail "postinst DHCP target cleanup followed victim symlink"
[[ ! -e "$temp/dangling-must-not-exist" ]] || fail "postinst created dangling DHCP symlink referent"
pass "postinst keeps new-wins duplicates and removes unsafe DHCP target entries safely"

# Race regression: fake mv swaps legacy after pre-check before real mv.
racebin="$temp/migration-race-bin"
mkdir -p "$racebin"
real_mv=$(command -v mv)
cat > "$racebin/mv" <<'EOF'
#!/bin/bash
src="${RACE_LEGACY:?}"
rm -f -- "$src"
case "${RACE_MODE:?}" in
    symlink) ln -s "${RACE_VICTIM:?}" "$src" ;;
    directory)
        mkdir -p -- "$src"
        ln -s "${RACE_VICTIM:?}" "$src/victim-link"
        printf 'attacker dir file\n' > "$src/file"
        ;;
    *) exit 99 ;;
esac
exec "$REAL_MV" "$@"
EOF
chmod +x "$racebin/mv"
for mode in symlink directory; do
    race_old="$temp/race-$mode-old"
    race_new="$temp/race-$mode-new"
    mkdir -p "$race_old"
    printf 'legacy file attacker replaces\n' > "$race_old/lastreceived_dhcp_ip.log"
    race_victim_dir="$temp/race-$mode-victim"
    mkdir -p "$race_victim_dir"
    printf 'race content keep\n' > "$race_victim_dir/content"
    chmod 755 "$race_victim_dir"
    chmod 644 "$race_victim_dir/content"
    race_meta=$(stat -c '%a %u %g' "$race_victim_dir")
    race_content_sha=$(sha256sum "$race_victim_dir/content" | cut -d' ' -f1)
    PATH="$racebin:$PATH" REAL_MV="$real_mv" \
        RACE_LEGACY="$race_old/lastreceived_dhcp_ip.log" \
        RACE_MODE="$mode" RACE_VICTIM="$race_victim_dir" \
        sh -c '. "$1"; migrate_dhcp_logs "$2" "$3"' -- \
        "$migration_helpers" "$race_old" "$race_new"
    [[ ! -e "$race_new/lastreceived_dhcp_ip.log" && ! -L "$race_new/lastreceived_dhcp_ip.log" ]] \
        || fail "postinst left raced $mode DHCP target behind"
    [[ "$(stat -c '%a %u %g' "$race_victim_dir")" == "$race_meta" ]] \
        || fail "postinst DHCP migration raced $mode changed victim metadata"
    [[ "$(sha256sum "$race_victim_dir/content" | cut -d' ' -f1)" == "$race_content_sha" ]] \
        || fail "postinst DHCP migration raced $mode changed victim content"
done
pass "postinst DHCP migration race-safe for symlink/directory swaps"

linkdir="$temp/link-dhcp-dir"
realdir="$temp/real-dhcp-dir"
mkdir -p "$realdir"
ln -s "$realdir" "$linkdir"
sh -c '. "$1"; migrate_dhcp_logs "$2" "$3"' -- "$migration_helpers" "$olddir3" "$linkdir"
[[ -d "$linkdir" && ! -L "$linkdir" ]] || fail "postinst left symlinked DHCP log directory"
[[ -z "$(ls -A "$realdir")" ]] || fail "postinst wrote through symlinked DHCP log directory"
pass "postinst replaces symlinked DHCP log directory without writing through"

# --- 4. Conffile migration tests -------------------------------------------
hook_helpers="$temp/dhcp-hook-migration.sh"
sed -n '/^# BEGIN dhcp hook conffile migration/,/^# END dhcp hook conffile migration/p' \
    "$base_postinst" > "$hook_helpers"
[[ -s "$hook_helpers" ]] || fail "postinst DHCP hook migration block missing"
sh -n "$hook_helpers"

legacy_hook="$temp/updateIP.legacy-stock"
python3 - "$hook" "$legacy_hook" <<'PY'
import sys
from pathlib import Path
src = Path(sys.argv[1]).read_text()
new_block = '''    #restart eth0:0 and eth0:1 if the eth0 interface got a new address
    if [ "$interface" = 'eth0' ] ; then
        ifdown eth0:0
        ifdown eth0:1
        ifup eth0:0
        ifup eth0:1
    fi

    # Write the DHCP event through the O_NOFOLLOW/fstat-checked root helper into
    # the root-only 0700 log directory; never redirect into an icapd-writable dir.
    DHCP_LOG_DIR=/var/log/eblocker-dhcp
    DHCP_LOG_HELPER=/opt/eblocker-baseconfig/bin/eblocker-dhcp-log
    TIME=$(date)
    "$DHCP_LOG_HELPER" write "$DHCP_LOG_DIR" \\
        "At $TIME the ethernet interface $interface got this address assigned:" \\
        "$new_ip_address" || true
'''
old_block = '''    #restart eth0:0 and eth0:1 if the eth0 interface got a new address
    if [ $interface = 'eth0' ] ; then
        ifdown eth0:0
        ifdown eth0:1
        ifup eth0:0
        ifup eth0:1
    fi

    LOGFILE=/var/log/eblocker/lastreceived_dhcp_ip.log
    TIME=$(date)
    echo "At $TIME the ethernet interface $interface got this address assigned:" > $LOGFILE
    echo $new_ip_address >> $LOGFILE
'''
if new_block not in src:
    sys.exit('cannot derive legacy stock hook from current hook')
Path(sys.argv[2]).write_text(src.replace(new_block, old_block, 1))
PY
[[ "$(sha256sum "$legacy_hook" | cut -d' ' -f1)" == "ba44ff9675fc499d08eba84108ff81967e757aa841066447cc36d34caf4b6308" ]] \
    || fail "derived legacy stock hook does not match known old hash"
new_hook="$temp/updateIP.new-stock"
cp "$hook" "$new_hook"
new_hook_sha=$(sha256sum "$new_hook" | cut -d' ' -f1)

hooks_dir="$temp/etc-dhcp-hooks"
mkdir -p "$hooks_dir"
installed="$hooks_dir/updateIP"
cp "$legacy_hook" "$installed"
chmod 644 "$installed"
cp "$new_hook" "${installed}.dpkg-dist"
backup="$temp/etc-dhcp/updateIP.legacy-stock.bak"
sh -c '. "$1"; migrate_dhcp_hook "$2" "$3" "$4"' -- \
    "$hook_helpers" "$installed" "$new_hook" "$backup"
[[ "$(sha256sum "$installed" | cut -d' ' -f1)" == "$new_hook_sha" ]] \
    || fail "postinst did not migrate stock legacy updateIP conffile"
[[ "$(stat -c '%a %u %g' "$installed")" == "644 0 0" ]] \
    || fail "migrated updateIP conffile has wrong mode/owner"
[[ -f "$backup" && ! -L "$backup" ]] || fail "postinst did not back up legacy stock updateIP"
[[ "$(sha256sum "$backup" | cut -d' ' -f1)" == "ba44ff9675fc499d08eba84108ff81967e757aa841066447cc36d34caf4b6308" ]] \
    || fail "backup does not contain legacy stock updateIP"
[[ "$(stat -c '%a %u %g' "$backup")" == "600 0 0" ]] \
    || fail "legacy updateIP backup is not 0600 root:root"
[[ ! -e "${installed}.dpkg-dist" ]] || fail "postinst left stale new-stock .dpkg-dist after migration"
pass "postinst migrates exact stock legacy updateIP conffile with backup"

before_installed_sha=$(sha256sum "$installed" | cut -d' ' -f1)
before_backup_sha=$(sha256sum "$backup" | cut -d' ' -f1)
sh -c '. "$1"; migrate_dhcp_hook "$2" "$3" "$4"' -- \
    "$hook_helpers" "$installed" "$new_hook" "$backup"
[[ "$(sha256sum "$installed" | cut -d' ' -f1)" == "$before_installed_sha" ]] \
    || fail "idempotent updateIP migration changed hardened hook"
[[ "$(sha256sum "$backup" | cut -d' ' -f1)" == "$before_backup_sha" ]] \
    || fail "idempotent updateIP migration changed backup"
pass "updateIP conffile migration is idempotent"

modified_dir="$temp/modified-hooks"
mkdir -p "$modified_dir"
modified="$modified_dir/updateIP"
cp "$legacy_hook" "$modified"
printf '# local admin customization\n' >> "$modified"
chmod 644 "$modified"
modified_sha=$(sha256sum "$modified" | cut -d' ' -f1)
cp "$new_hook" "${modified}.dpkg-dist"
modified_backup="$temp/modified-dhcp/updateIP.legacy-stock.bak"
mod_err="$temp/modified-hook.err"
sh -c '. "$1"; migrate_dhcp_hook "$2" "$3" "$4"' -- \
    "$hook_helpers" "$modified" "$new_hook" "$modified_backup" 2>"$mod_err"
[[ "$(sha256sum "$modified" | cut -d' ' -f1)" == "$modified_sha" ]] \
    || fail "postinst overwrote locally modified updateIP conffile"
[[ ! -e "$modified_backup" ]] || fail "postinst created legacy backup for modified updateIP"
[[ -f "${modified}.dpkg-dist" ]] || fail "postinst removed new-stock .dpkg-dist for modified updateIP"
grep -Fq 'locally modified' "$mod_err" || fail "postinst did not warn about modified updateIP"
grep -Fq "$new_hook" "$mod_err" || fail "postinst warning lacks canonical hardened hook path"
grep -Fq '/var/log/eblocker/lastreceived_dhcp_ip.log' "$mod_err" \
    || fail "postinst warning does not mention legacy insecure log path"
grep -Fq '/var/log/eblocker-dhcp' "$mod_err" \
    || fail "postinst warning does not mention hardened log path"
pass "postinst preserves locally modified updateIP and warns with hardened hook location"

symlink_dir="$temp/symlink-hooks"
mkdir -p "$symlink_dir"
symlink_hook="$symlink_dir/updateIP"
ln -s "$mig_victim" "$symlink_hook"
symlink_err="$temp/symlink-hook.err"
sh -c '. "$1"; migrate_dhcp_hook "$2" "$3" "$4"' -- \
    "$hook_helpers" "$symlink_hook" "$new_hook" "$temp/symlink-backup" 2>"$symlink_err"
[[ -L "$symlink_hook" ]] || fail "postinst replaced symlinked updateIP"
[[ "$(sha256sum "$mig_victim" | cut -d' ' -f1)" == "$mig_victim_sha" ]] \
    || fail "postinst updateIP migration modified symlink victim"
grep -Fq 'not a regular single-link root-owned file' "$symlink_err" \
    || fail "postinst did not reject symlinked updateIP"

hard_hook="$symlink_dir/updateIP.hard"
ln "$mig_victim" "$hard_hook"
hard_err="$temp/hard-hook.err"
sh -c '. "$1"; migrate_dhcp_hook "$2" "$3" "$4"' -- \
    "$hook_helpers" "$hard_hook" "$new_hook" "$temp/hard-backup" 2>"$hard_err"
[[ "$(stat -c %h "$hard_hook")" == 2 ]] || fail "postinst replaced hardlinked updateIP"
[[ "$(sha256sum "$mig_victim" | cut -d' ' -f1)" == "$mig_victim_sha" ]] \
    || fail "postinst updateIP migration modified hardlink victim"
grep -Fq 'not a regular single-link root-owned file' "$hard_err" \
    || fail "postinst did not reject hardlinked updateIP"

foreign_hook="$symlink_dir/updateIP.foreign"
cp "$legacy_hook" "$foreign_hook"
chown 65534:65534 "$foreign_hook"
foreign_hook_sha=$(sha256sum "$foreign_hook" | cut -d' ' -f1)
foreign_err="$temp/foreign-hook.err"
sh -c '. "$1"; migrate_dhcp_hook "$2" "$3" "$4"' -- \
    "$hook_helpers" "$foreign_hook" "$new_hook" "$temp/foreign-backup" 2>"$foreign_err"
[[ "$(sha256sum "$foreign_hook" | cut -d' ' -f1)" == "$foreign_hook_sha" ]] \
    || fail "postinst replaced foreign-owned updateIP"
grep -Fq 'not a regular single-link root-owned file' "$foreign_err" \
    || fail "postinst did not reject foreign-owned updateIP"

bad_source="$temp/updateIP.bad-source"
mkdir -p "$bad_source"
bad_err="$temp/bad-source.err"
cp "$legacy_hook" "$modified_dir/updateIP.badsourcecheck"
sh -c '. "$1"; migrate_dhcp_hook "$2" "$3" "$4"' -- \
    "$hook_helpers" "$modified_dir/updateIP.badsourcecheck" "$bad_source" "$temp/bad-backup" 2>"$bad_err"
grep -Fq 'packaged DHCP hook' "$bad_err" || fail "postinst accepted unsafe canonical new hook source"
sh -c '. "$1"; migrate_dhcp_hook "$2" "$3" "$4"' -- \
    "$hook_helpers" "$temp/does-not-exist-hook" "$new_hook" "$temp/nohook-backup"
pass "postinst updateIP migration rejects symlink/hardlink/foreign hook and unsafe source"

# --- 5. log-read-safe helper adversarial tests -----------------------------
read_victim="$temp/read-victim"
printf 'SECRET-VICTIM-MARKER\n' > "$read_victim"
read_victim_sha=$(sha256sum "$read_victim" | cut -d' ' -f1)
"$safe_log" read "$read_victim" root > "$temp/read.out"
grep -Fxq 'SECRET-VICTIM-MARKER' "$temp/read.out" || fail "read helper failed legit root file"

cp "$read_victim" "$temp/read-foreign"
chown 65534:65534 "$temp/read-foreign"
if "$safe_log" read "$temp/read-foreign" root > "$temp/read-foreign.out" 2>/dev/null; then
    fail "read helper accepted foreign-owned file"
fi
[[ ! -s "$temp/read-foreign.out" ]] || fail "read helper leaked foreign-owned file"

ln -s "$read_victim" "$temp/read-symlink"
if "$safe_log" read "$temp/read-symlink" root > "$temp/read-symlink.out" 2>/dev/null; then
    fail "read helper accepted symlinked file"
fi
[[ ! -s "$temp/read-symlink.out" ]] || fail "read helper leaked symlink target"

mkfifo "$temp/read-fifo"
if timeout 5 "$safe_log" read "$temp/read-fifo" root > "$temp/read-fifo.out" 2>/dev/null; then
    fail "read helper accepted FIFO"
fi
[[ ! -s "$temp/read-fifo.out" ]] || fail "read helper produced output for FIFO"
rm -f "$temp/read-fifo"

ln "$read_victim" "$temp/read-hardlink"
if "$safe_log" read "$temp/read-hardlink" root > "$temp/read-hardlink.out" 2>/dev/null; then
    fail "read helper accepted hardlinked file"
fi
[[ ! -s "$temp/read-hardlink.out" ]] || fail "read helper leaked hardlink target"
rm -f "$temp/read-hardlink"

mkdir "$temp/read-dir"
if "$safe_log" read "$temp/read-dir" root > "$temp/read-dir.out" 2>/dev/null; then
    fail "read helper accepted directory"
fi
if "$safe_log" read "$temp/read-missing" root > "$temp/read-missing.out" 2>/dev/null; then
    fail "read helper accepted missing file"
fi
[[ "$(sha256sum "$read_victim" | cut -d' ' -f1)" == "$read_victim_sha" ]] \
    || fail "read helper modified victim"
pass "log-read-safe read validates regular single-link owner and rejects unsafe paths"

# grep helper: safe plain/gz files, skip symlink/FIFO/hardlink/foreign/directory.
gdir="$temp/grep-dir"
mkdir -m 700 "$gdir"
printf '2027 [ERROR] OutOfMemoryError here\nroutine line\n2027 [WARN] failed to update foo\n' > "$gdir/eblocker-system.log"
printf '2027 [ERROR] rotating failed to update bar\n' > "$gdir/eblocker-system.log.1"
printf '2027 [ERROR] gz Can not update current filter\n' > "$temp/gz-source"
gzip -c "$temp/gz-source" > "$gdir/eblocker-system.log.2.gz"
grep_victim="$temp/grep-victim"
printf 'SECRET-GREP-VICTIM OutOfMemoryError\n' > "$grep_victim"
ln -s "$grep_victim" "$gdir/eblocker-system.log.symlink"
mkfifo "$gdir/eblocker-system.log.fifo"
ln "$grep_victim" "$gdir/eblocker-system.log.hardlink"
cp "$grep_victim" "$gdir/eblocker-system.log.foreign"
chown 65534:65534 "$gdir/eblocker-system.log.foreign"
mkdir "$gdir/eblocker-system.log.dir"
printf 'OutOfMemoryError unrelated prefix\n' > "$gdir/other.log"
grep_out="$temp/grep.out"
timeout 10 "$safe_log" grep "$gdir" eblocker-system.log \
    'OutOfMemoryError|failed to update|Can not update' > "$grep_out" 2>"$temp/grep.err" \
    || fail "grep helper failed on mixed safe/unsafe files"
grep -Fxq '2027 [ERROR] OutOfMemoryError here' "$grep_out" || fail "grep helper missed plain match"
grep -Fxq '2027 [WARN] failed to update foo' "$grep_out" || fail "grep helper missed second plain match"
grep -Fxq '2027 [ERROR] rotating failed to update bar' "$grep_out" || fail "grep helper missed rotated match"
grep -Fxq '2027 [ERROR] gz Can not update current filter' "$grep_out" || fail "grep helper missed gzip match"
if grep -Fq 'routine line' "$grep_out"; then fail "grep helper emitted non-matching line"; fi
if grep -Fq 'SECRET-GREP-VICTIM' "$grep_out"; then fail "grep helper followed/read unsafe file"; fi
if grep -Fq 'unrelated prefix' "$grep_out"; then fail "grep helper processed non-prefix file"; fi
[[ "$(grep -c . "$grep_out")" -eq 4 ]] || fail "grep helper emitted unexpected line count"
rm -f "$gdir/eblocker-system.log" "$gdir/eblocker-system.log.1" "$gdir/eblocker-system.log.2.gz"
grep_out2="$temp/grep2.out"
timeout 10 "$safe_log" grep "$gdir" eblocker-system.log 'OutOfMemoryError' > "$grep_out2" 2>/dev/null \
    || fail "grep helper failed with only unsafe files"
[[ ! -s "$grep_out2" ]] || fail "grep helper read unsafe files when no safe files exist"
pass "log-read-safe grep reads only regular single-link owned files (plain and gzip)"


# R-2: oversized logs are skipped instead of copied unboundedly.
find "$gdir" -maxdepth 1 -name 'eblocker-system.log*' -type f -delete 2>/dev/null || true
truncate -s 17000000 "$gdir/eblocker-system.log.huge"
oversize_out="$temp/grep-oversize.out"
timeout 10 "$safe_log" grep "$gdir" eblocker-system.log 'OutOfMemoryError' \
    > "$oversize_out" 2> "$temp/grep-oversize.err" \
    || fail "grep helper failed on oversized log"
[[ ! -s "$oversize_out" ]] || fail "grep helper copied oversized log"
grep -Fq 'oversized' "$temp/grep-oversize.err" \
    || fail "grep helper did not report oversized log skip"
rm -f "$gdir/eblocker-system.log.huge"
printf 'OutOfMemoryError small after huge\n' > "$gdir/eblocker-system.log"
timeout 10 "$safe_log" grep "$gdir" eblocker-system.log 'OutOfMemoryError' \
    > "$oversize_out" 2>/dev/null || fail "grep helper failed after oversized skip"
grep -Fxq 'OutOfMemoryError small after huge' "$oversize_out" \
    || fail "grep helper did not resume normal files after oversized skip"
rm -f "$gdir/eblocker-system.log"
pass "log-read-safe grep skips oversized logs (16 MiB/file, 64 MiB total cap)"

# grep race: swap a safe file with a symlink to a victim while grepping.
race_gdir="$temp/grep-race"
mkdir -m 700 "$race_gdir"
printf 'OutOfMemoryError safe line\n' > "$race_gdir/eblocker-system.log"
race_secret="$temp/grep-race-secret"
printf 'SECRET-RACE OutOfMemoryError\n' > "$race_secret"
(
    for _ in $(seq 1 80); do
        rm -f "$race_gdir/eblocker-system.log" 2>/dev/null || true
        ln -s "$race_secret" "$race_gdir/eblocker-system.log" 2>/dev/null || true
        rm -f "$race_gdir/eblocker-system.log" 2>/dev/null || true
        printf 'OutOfMemoryError safe line\n' > "$race_gdir/eblocker-system.log" 2>/dev/null || true
    done
) &
grep_racer=$!
for _ in $(seq 1 40); do
    timeout 10 "$safe_log" grep "$race_gdir" eblocker-system.log 'OutOfMemoryError' \
        > "$temp/grep-race.out" 2>/dev/null || true
    if grep -Fq 'SECRET-RACE' "$temp/grep-race.out"; then
        fail "grep helper race followed symlink victim"
    fi
done
wait "$grep_racer" 2>/dev/null || true
if grep -Fq 'SECRET-RACE' "$temp/grep-race.out"; then
    fail "grep helper race followed symlink victim"
fi
pass "log-read-safe grep has no symlink race (open O_NOFOLLOW + fstat fd)"

# copy helper.
cdir="$temp/copy-dir"
mkdir -m 700 "$cdir"
"$safe_log" copy "$gdir/other.log" root "$cdir/copied.log" \
    || fail "copy helper failed on legit source"
[[ "$(cat "$cdir/copied.log")" == 'OutOfMemoryError unrelated prefix' ]] \
    || fail "copy helper wrote wrong content"
printf 'old destination content\n' > "$cdir/overwrite.log"
chmod 644 "$cdir/overwrite.log"
"$safe_log" copy "$gdir/other.log" root "$cdir/overwrite.log" \
    || fail "copy helper failed overwriting regular destination"
[[ "$(cat "$cdir/overwrite.log")" == 'OutOfMemoryError unrelated prefix' ]] \
    || fail "copy helper did not truncate destination"
copy_victim="$temp/copy-victim"
printf 'COPY-VICTIM\n' > "$copy_victim"
copy_victim_sha=$(sha256sum "$copy_victim" | cut -d' ' -f1)
ln -s "$grep_victim" "$cdir/unsafe-source-link"
if "$safe_log" copy "$cdir/unsafe-source-link" root "$cdir/should-not-exist.log" 2>/dev/null; then
    fail "copy helper accepted symlink source"
fi
[[ ! -e "$cdir/should-not-exist.log" ]] || fail "copy helper created destination for unsafe source"
ln -s "$copy_victim" "$cdir/dest-symlink"
if "$safe_log" copy "$gdir/other.log" root "$cdir/dest-symlink" 2>/dev/null; then
    fail "copy helper followed destination symlink"
fi
[[ "$(sha256sum "$copy_victim" | cut -d' ' -f1)" == "$copy_victim_sha" ]] \
    || fail "copy helper modified destination symlink victim"
mkdir -p "$cdir/real-subdir"
ln -s "$cdir/real-subdir" "$cdir/link-subdir"
if "$safe_log" copy "$gdir/other.log" root "$cdir/link-subdir/via-link.log" 2>/dev/null; then
    fail "copy helper followed symlinked destination directory"
fi
[[ ! -e "$cdir/real-subdir/via-link.log" ]] \
    || fail "copy helper wrote through symlinked destination directory"
mkfifo "$cdir/copy-fifo"
rm -f "$cdir/copy-fifo"
if "$safe_log" copy "$temp/read-missing" root "$cdir/missing-src.log" 2>/dev/null; then
    fail "copy helper accepted missing source"
fi
[[ ! -e "$cdir/missing-src.log" ]] || fail "copy helper created destination for missing source"
pass "log-read-safe copy validates source/destination and does not follow links"


# publish-tree helper: copies only validated regular files/dirs, no overwrite/follow, chowns created entries.
pub_stage="$temp/pub-stage"
pub_base="$temp/pub-base"
mkdir -m 700 "$pub_stage" "$pub_base"
mkdir -m 700 "$pub_stage/sysstat"
printf 'status payload\n' > "$pub_stage/eblocker-status.log"
printf 'sa payload\n' > "$pub_stage/sysstat/sa01"
chmod 600 "$pub_stage/eblocker-status.log" "$pub_stage/sysstat/sa01"
pub_ok="$pub_base/diag-raw-ok"
mkdir -m 700 "$pub_ok"
"$safe_log" publish-tree "$pub_stage" "$pub_ok" 0 \
    || fail "publish-tree failed on legitimate stage/destination"
grep -Fxq 'status payload' "$pub_ok/eblocker-status.log" || fail "publish-tree missing status file"
grep -Fxq 'sa payload' "$pub_ok/sysstat/sa01" || fail "publish-tree missing nested file"
[[ "$(stat -c '%a %u %g' "$pub_ok/eblocker-status.log")" == "600 0 0" ]] \
    || fail "publish-tree file mode/owner wrong"
[[ "$(stat -c '%a %u %g' "$pub_ok/sysstat")" == "700 0 0" ]] \
    || fail "publish-tree dir mode/owner wrong"

pub_victim="$temp/pub-victim"
mkdir -p "$pub_victim/victim-sub"
printf 'PUBLISH-VICTIM\n' > "$pub_victim/original"
printf 'PUBLISH-DIR-VICTIM\n' > "$pub_victim/victim-sub/original"
pub_victim_sha=$(sha256sum "$pub_victim/original" "$pub_victim/victim-sub/original")
rm -f "$pub_stage/eblocker-status.log"
ln -s "$pub_victim/original" "$pub_stage/eblocker-status.log"
mkfifo "$pub_stage/fifo"
ln -s "$pub_victim/victim-sub" "$pub_stage/linkdir"
pub_evil="$pub_base/diag-raw-evil"
mkdir -m 700 "$pub_evil"
ln -s "$pub_victim/original" "$pub_evil/eblocker-status.log"
ln -s "$pub_victim/victim-sub" "$pub_evil/sysstat"
"$safe_log" publish-tree "$pub_stage" "$pub_evil" 0 2>/dev/null \
    || fail "publish-tree failed safely on pre-planted dest entries"
[[ "$(sha256sum "$pub_victim/original" "$pub_victim/victim-sub/original")" == "$pub_victim_sha" ]] \
    || fail "publish-tree modified pre-planted symlink victim"
[[ ! -e "$pub_evil/eblocker-status.log" || -L "$pub_evil/eblocker-status.log" ]] \
    || fail "publish-tree replaced symlink destination"
[[ -L "$pub_evil/sysstat" ]] || fail "publish-tree replaced symlinked destination dir"
[[ ! -e "$pub_victim/victim-sub/eblocker-status.log" ]] \
    || fail "publish-tree wrote through symlinked destination dir"

# existing regular destination entries are refused without overwrite.
pub_existing="$pub_base/diag-raw-existing"
mkdir -m 700 "$pub_existing"
printf 'KEEP-EXISTING\n' > "$pub_existing/eblocker-status.log"
"$safe_log" publish-tree "$pub_stage" "$pub_existing" 0 2>/dev/null \
    || fail "publish-tree failed on existing destination"
grep -Fxq 'KEEP-EXISTING' "$pub_existing/eblocker-status.log" \
    || fail "publish-tree overwrote existing regular destination"

# unsafe stage/dest owner/mode/name are rejected.
pub_badstage="$temp/pub-badstage"
mkdir -m 755 "$pub_badstage"
if "$safe_log" publish-tree "$pub_badstage" "$pub_ok" 0 2>/dev/null; then
    fail "publish-tree accepted insecure stage dir"
fi
pub_badmode="$pub_base/diag-raw-badmode"
mkdir -m 755 "$pub_badmode"
if "$safe_log" publish-tree "$pub_stage" "$pub_badmode" 0 2>/dev/null; then
    fail "publish-tree accepted mode-0755 destination"
fi
pub_foreign="$pub_base/diag-raw-foreign"
mkdir -m 700 "$pub_foreign"
chown 65534:65534 "$pub_foreign"
if "$safe_log" publish-tree "$pub_stage" "$pub_foreign" 65534 2>/dev/null; then
    fail "publish-tree accepted foreign owner"
fi
if "$safe_log" publish-tree "$pub_stage" "$pub_base/not-diag-raw" 0 2>/dev/null; then
    fail "publish-tree accepted unexpected destination name"
fi
pass "log-read-safe publish-tree copies validated files/dirs safely and chowns only created entries"

# --- 6. Diagnostics-report functional behavior -----------------------------
diag_root="$temp/diag"
diag_dhcp="$diag_root/dhcp"
diag_sys="$diag_root/system"
diag_upd="$diag_root/updater"
diag_fakebin="$temp/diag-fakebin"
diag_base="$temp/diag-base"
diag_out1="$diag_base/diag-raw-out1"
mkdir -p "$diag_dhcp" "$diag_sys" "$diag_upd" "$diag_fakebin" "$diag_base" "$diag_out1"
chmod 700 "$diag_dhcp" "$diag_upd" "$diag_base" "$diag_out1"
chown_called="$temp/diag-chown-called"

cat > "$diag_fakebin/redis-cli" <<'EOF'
#!/bin/bash
case "$1 $2" in
    "get ssl_enabled") echo true ;;
    "get networkState") echo "ONLINE" ;;
    "get gateway") echo "192.0.2.1" ;;
    "PUBSUB NUMSUB") echo "arp:in 0 ip6:in 0" ;;
    *) echo "" ;;
esac
exit 0
EOF
cat > "$diag_fakebin/systemctl" <<'EOF'
#!/bin/bash
if [[ "$1" == "show" && "$2" == "icapserver" ]]; then
    echo ""
elif [[ "$1" == "show" ]]; then
    echo "Id=stub ActiveState=active SubState=running NRestarts=0 ExecMainStatus=0"
else
    echo "stub systemctl status"
fi
exit 0
EOF
cat > "$diag_fakebin/curl" <<'EOF'
#!/bin/bash
echo '{}'
exit 0
EOF
cat > "$diag_fakebin/ifconfig" <<'EOF'
#!/bin/bash
echo 'eth0: flags=4163<UP>'
exit 0
EOF
cat > "$diag_fakebin/ip" <<'EOF'
#!/bin/bash
echo 'stub ip output'
exit 0
EOF
cat > "$diag_fakebin/netstat" <<'EOF'
#!/bin/bash
echo 'stub netstat output'
exit 0
EOF
cat > "$diag_fakebin/traceroute" <<'EOF'
#!/bin/bash
echo 'stub traceroute'
exit 0
EOF
cat > "$diag_fakebin/journalctl" <<'EOF'
#!/bin/bash
echo 'stub journal line'
exit 0
EOF
cat > "$diag_fakebin/last" <<'EOF'
#!/bin/bash
echo 'stub last'
exit 0
EOF
cat > "$diag_fakebin/chown" <<EOF
#!/bin/bash
printf '%s\n' "\$*" >> "$chown_called"
exit 0
EOF
cat > "$diag_fakebin/openssl" <<'EOF'
#!/bin/bash
printf 'Not After : Jan  1 00:00:00 2035 GMT\n'
exit 0
EOF
chmod +x "$diag_fakebin"/*

printf 'At test time the ethernet interface eth0 got this address assigned:\n192.0.2.55\n' \
    > "$diag_dhcp/lastreceived_dhcp_ip.log"
chmod 600 "$diag_dhcp/lastreceived_dhcp_ip.log"
printf 'At legacy time interface eth0 got 198.51.100.9\n' \
    > "$diag_sys/lastreceived_dhcp_ip.log"
chmod 644 "$diag_sys/lastreceived_dhcp_ip.log"
printf '2027 [ERROR] failed to update from 192.0.2.55\nroutine line\n' \
    > "$diag_sys/eblocker-system.log"
printf '2027 [ERROR] OutOfMemoryError rotated\n' > "$diag_sys/eblocker-system.log.1"
printf '2027 [ERROR] Cannot update current filter gz\n' | gzip > "$diag_sys/eblocker-system.log.2.gz"
diag_secret="$temp/diag-secret"
printf 'DIAG-SECRET OutOfMemoryError\n' > "$diag_secret"
ln -s "$diag_secret" "$diag_sys/eblocker-system.log.symlink"
printf 'eBlocker_Update_Error: diag updater line\n' > "$diag_upd/install-eblocker-updates.log"
chmod 600 "$diag_upd/install-eblocker-updates.log"
ln -s "$diag_secret" "$diag_upd/recover-eblocker-updates.log"

PATH="$diag_fakebin:$PATH" \
    EBLOCKER_LOG_READ_HELPER="$safe_log" \
    EBLOCKER_DHCP_LOG_DIR="$diag_dhcp" \
    EBLOCKER_SYSTEM_LOG_DIR="$diag_sys" \
    EBLOCKER_UPDATER_LOG_DIR="$diag_upd" \
    EBLOCKER_DIAG_OUT_BASE="$diag_base" \
    TMPDIR="$temp" \
    bash "$diag" "$diag_out1" test-system-token 127.0.0.1 \
    > "$temp/diag1.stdout" 2> "$temp/diag1.stderr" \
    || fail "diagnostics-report failed in sandbox: $(tail -n 5 "$temp/diag1.stderr")"
grep -Fq 'Last DHCP event:' "$diag_out1/eblocker-status.log" \
    || fail "diagnostics status missing Last DHCP event section"
grep -Fq '192.0.2.55' "$diag_out1/eblocker-status.log" \
    || fail "diagnostics status missing current DHCP IP"
if grep -Fq '198.51.100.9' "$diag_out1/eblocker-status.log"; then
    fail "diagnostics used legacy DHCP log instead of root-only new log"
fi
if grep -Fq 'DIAG-SECRET' "$diag_out1/eblocker-status.log"; then
    fail "diagnostics leaked symlinked secret"
fi
grep -Fq '2027 [ERROR] failed to update from 192.0.2.55' "$diag_out1/known-application-failures.log" \
    || fail "diagnostics system log grep missing main match"
grep -Fq '2027 [ERROR] OutOfMemoryError rotated' "$diag_out1/known-application-failures.log" \
    || fail "diagnostics system log grep missing rotated match"
grep -Fq '2027 [ERROR] Cannot update current filter gz' "$diag_out1/known-application-failures.log" \
    || fail "diagnostics system log grep missing gzip match"
if grep -Fq 'routine line' "$diag_out1/known-application-failures.log"; then
    fail "diagnostics system log grep included non-matching line"
fi
if grep -Fq 'DIAG-SECRET' "$diag_out1/known-application-failures.log"; then
    fail "diagnostics system log grep followed symlinked log"
fi
grep -Fxq 'eBlocker_Update_Error: diag updater line' "$diag_out1/install-eblocker-updates.log" \
    || fail "diagnostics did not copy regular updater log"
[[ ! -e "$diag_out1/recover-eblocker-updates.log" ]] \
    || fail "diagnostics copied symlinked updater log"
pass "diagnostics-report preserves DHCP/system-log output and skips unsafe symlink sources"

# Legacy DHCP fallback when new log is absent, then reject symlinked legacy/new.
diag_out2="$diag_base/diag-raw-out2"
mkdir -m 700 "$diag_out2"
rm -f "$diag_dhcp/lastreceived_dhcp_ip.log"
PATH="$diag_fakebin:$PATH" \
    EBLOCKER_LOG_READ_HELPER="$safe_log" \
    EBLOCKER_DHCP_LOG_DIR="$diag_dhcp" \
    EBLOCKER_SYSTEM_LOG_DIR="$diag_sys" \
    EBLOCKER_UPDATER_LOG_DIR="$diag_upd" \
    EBLOCKER_DIAG_OUT_BASE="$diag_base" \
    TMPDIR="$temp" \
    bash "$diag" "$diag_out2" test-system-token 127.0.0.1 \
    > /dev/null 2>&1 || fail "diagnostics-report fallback run failed"
grep -Fq '198.51.100.9' "$diag_out2/eblocker-status.log" \
    || fail "diagnostics did not fall back to validated legacy DHCP log"
diag_out3="$diag_base/diag-raw-out3"
mkdir -m 700 "$diag_out3"
rm -f "$diag_sys/lastreceived_dhcp_ip.log"
ln -s "$diag_secret" "$diag_sys/lastreceived_dhcp_ip.log"
ln -s "$diag_secret" "$diag_dhcp/lastreceived_dhcp_ip.log"
PATH="$diag_fakebin:$PATH" \
    EBLOCKER_LOG_READ_HELPER="$safe_log" \
    EBLOCKER_DHCP_LOG_DIR="$diag_dhcp" \
    EBLOCKER_SYSTEM_LOG_DIR="$diag_sys" \
    EBLOCKER_UPDATER_LOG_DIR="$diag_upd" \
    EBLOCKER_DIAG_OUT_BASE="$diag_base" \
    TMPDIR="$temp" \
    bash "$diag" "$diag_out3" test-system-token 127.0.0.1 \
    > /dev/null 2>&1 || fail "diagnostics-report symlink run failed"
if grep -Fq 'DIAG-SECRET' "$diag_out3/eblocker-status.log"; then
    fail "diagnostics followed symlinked DHCP log"
fi
pass "diagnostics-report reads validated legacy DHCP fallback and rejects symlink attacks"

# --- 6b. C-1 regression: root-safe output dir, staging and publish ---------
[[ ! -e "$chown_called" ]] || fail "diagnostics-report invoked shell chown: $(cat "$chown_called")"
[[ "$(stat -c '%a %u' "$diag_out1/eblocker-status.log")" == "600 0" ]] \
    || fail "published diagnostics status has wrong mode/owner"
stage_before=$(find /run -maxdepth 1 -name 'eblocker-diagnostics.*' 2>/dev/null | sort)
# Symlinked output file in an otherwise valid diag-raw dir must not be followed.
diag_symlink_out="$diag_base/diag-raw-symlinkfile"
mkdir -m 700 "$diag_symlink_out"
symlink_victim="$temp/diag-symlink-victim"
printf 'ORIGINAL-VICTIM-CONTENT\n' > "$symlink_victim"
chmod 640 "$symlink_victim"
symlink_victim_meta=$(stat -c '%a %u %g %h' "$symlink_victim")
symlink_victim_sha=$(sha256sum "$symlink_victim" | cut -d' ' -f1)
ln -s "$symlink_victim" "$diag_symlink_out/eblocker-status.log"
mkdir -m 700 "$diag_symlink_out/sysstat"
mkdir -m 755 "$temp/diag-symlink-subvictim"
ln -s "$temp/diag-symlink-subvictim" "$diag_symlink_out/apt"
PATH="$diag_fakebin:$PATH" \
    EBLOCKER_LOG_READ_HELPER="$safe_log" \
    EBLOCKER_DHCP_LOG_DIR="$diag_dhcp" \
    EBLOCKER_SYSTEM_LOG_DIR="$diag_sys" \
    EBLOCKER_UPDATER_LOG_DIR="$diag_upd" \
    EBLOCKER_DIAG_OUT_BASE="$diag_base" \
    TMPDIR="$temp" \
    bash "$diag" "$diag_symlink_out" test-system-token 127.0.0.1 \
    > "$temp/diag-symlink.stdout" 2> "$temp/diag-symlink.stderr" \
    || fail "diagnostics-report failed on valid out dir with planted symlink entries"
[[ "$(sha256sum "$symlink_victim" | cut -d' ' -f1)" == "$symlink_victim_sha" ]] \
    || fail "diagnostics-report overwrote symlinked output file victim"
[[ "$(stat -c '%a %u %g %h' "$symlink_victim")" == "$symlink_victim_meta" ]] \
    || fail "diagnostics-report changed symlinked output victim metadata"
[[ -L "$diag_symlink_out/eblocker-status.log" ]] \
    || fail "diagnostics-report replaced planted output symlink"
[[ -z "$(ls -A "$temp/diag-symlink-subvictim")" ]] \
    || fail "diagnostics-report wrote through symlinked apt output dir"
[[ -f "$diag_symlink_out/network-packet-info.log" ]] \
    || fail "diagnostics-report did not publish safe sibling outputs"
[[ ! -e "$chown_called" ]] || fail "diagnostics-report shell-chowned on symlink output case"
pass "diagnostics-report stages root-only and skips planted output symlinks/subdirs (no overwrite)"

# Arbitrary/malicious OUT_DIR (victim tree) must be rejected before any write/chown.
victim_tree="$temp/diag-victim-tree"
mkdir -p "$victim_tree/sub"
chmod 755 "$victim_tree"
printf 'KEEP-TREE\n' > "$victim_tree/sub/important"
chmod 640 "$victim_tree/sub/important"
tree_victim_meta=$(stat -c '%a %u %g' "$victim_tree" "$victim_tree/sub/important" | tr '\n' ' ')
tree_victim_sha=$(sha256sum "$victim_tree/sub/important" | cut -d' ' -f1)
run_diag_expect_reject() {
    local label=$1 out_arg=$2
    shift 2
    if PATH="$diag_fakebin:$PATH" \
        EBLOCKER_LOG_READ_HELPER="$safe_log" \
        EBLOCKER_DHCP_LOG_DIR="$diag_dhcp" \
        EBLOCKER_SYSTEM_LOG_DIR="$diag_sys" \
        EBLOCKER_UPDATER_LOG_DIR="$diag_upd" \
        EBLOCKER_DIAG_OUT_BASE="$diag_base" \
        TMPDIR="$temp" \
        timeout 20 bash "$diag" "$out_arg" test-system-token 127.0.0.1 "$@" \
        > "$temp/reject.out" 2> "$temp/reject.err"; then
        fail "diagnostics-report accepted unsafe output case: $label"
    fi
}
run_diag_expect_reject "arbitrary victim tree" "$victim_tree"
run_diag_expect_reject "outside base diag-raw name" "$temp/diag-raw-outside"
run_diag_expect_reject "traversal path" "$diag_base/../diag-victim-tree"
run_diag_expect_reject "wrong basename prefix" "$diag_base/out"
run_diag_expect_reject "symlinked OUT_DIR" "$diag_base/diag-raw-link"
ln -s "$victim_tree" "$diag_base/diag-raw-link"
run_diag_expect_reject "symlinked OUT_DIR" "$diag_base/diag-raw-link"
rm -f "$diag_base/diag-raw-link"
mkdir -m 755 "$diag_base/diag-raw-mode755"
run_diag_expect_reject "mode 0755 OUT_DIR" "$diag_base/diag-raw-mode755"
rmdir "$diag_base/diag-raw-mode755"
mkdir -m 700 "$diag_base/diag-raw-foreign"
chown 65534:65534 "$diag_base/diag-raw-foreign"
run_diag_expect_reject "foreign-owned OUT_DIR" "$diag_base/diag-raw-foreign"
rm -rf "$diag_base/diag-raw-foreign"
mkdir -m 700 "$diag_base/diag-raw-extra"
run_diag_expect_reject "extra argv" "$diag_base/diag-raw-extra" extra
if PATH="$diag_fakebin:$PATH" EBLOCKER_DIAG_OUT_BASE="$diag_base" \
    EBLOCKER_LOG_READ_HELPER="$safe_log" timeout 20 bash "$diag" "$diag_base/diag-raw-extra" test-system-token \
    >/dev/null 2>&1; then
    fail "diagnostics-report accepted missing argv"
fi
if PATH="$diag_fakebin:$PATH" EBLOCKER_DIAG_OUT_BASE="$diag_base" \
    EBLOCKER_LOG_READ_HELPER="$safe_log" timeout 20 bash "$diag" >/dev/null 2>&1; then
    fail "diagnostics-report accepted zero argv"
fi
run_diag_expect_reject "option-like OUT_DIR" "-out"
run_diag_expect_reject "newline OUT_DIR" "$diag_base/diag-raw-extra
x"
[[ "$(stat -c '%a %u %g' "$victim_tree" "$victim_tree/sub/important" | tr '\n' ' ')" == "$tree_victim_meta" ]] \
    || fail "diagnostics-report rejected-path probe changed victim tree metadata"
[[ "$(sha256sum "$victim_tree/sub/important" | cut -d' ' -f1)" == "$tree_victim_sha" ]] \
    || fail "diagnostics-report rejected-path probe changed victim content"
[[ "$(find "$victim_tree" -mindepth 1 | wc -l)" -eq 2 ]] \
    || fail "diagnostics-report wrote into rejected victim tree"
[[ ! -e "$chown_called" ]] || fail "diagnostics-report shell-chowned arbitrary OUT_DIR target"
# Existing destination files are not overwritten by publish either.
diag_keep_out="$diag_base/diag-raw-existing"
mkdir -m 700 "$diag_keep_out"
printf 'KEEP-STATUS\n' > "$diag_keep_out/eblocker-status.log"
PATH="$diag_fakebin:$PATH" \
    EBLOCKER_LOG_READ_HELPER="$safe_log" \
    EBLOCKER_DHCP_LOG_DIR="$diag_dhcp" \
    EBLOCKER_SYSTEM_LOG_DIR="$diag_sys" \
    EBLOCKER_UPDATER_LOG_DIR="$diag_upd" \
    EBLOCKER_DIAG_OUT_BASE="$diag_base" \
    TMPDIR="$temp" \
    bash "$diag" "$diag_keep_out" test-system-token 127.0.0.1 > /dev/null 2>&1 \
    || fail "diagnostics-report failed on existing valid output"
grep -Fxq 'KEEP-STATUS' "$diag_keep_out/eblocker-status.log" \
    || fail "diagnostics-report overwrote existing output file"
stage_after=$(find /run -maxdepth 1 -name 'eblocker-diagnostics.*' 2>/dev/null | sort)
[[ "$stage_before" == "$stage_after" ]] \
    || fail "diagnostics-report left private staging dir behind: $stage_after"
pass "diagnostics-report rejects arbitrary/symlinked/foreign OUT_DIR without writes or chown"
pass "diagnostics-report preserves existing destination entries and cleans private staging dir"

printf 'all DHCP log hardening tests passed\n'
