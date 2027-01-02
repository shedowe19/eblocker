#!/bin/bash
# Regression checks for history/USB helper scripts, packaging trust boundaries and CI wiring.
set -euo pipefail
REPO_ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$REPO_ROOT"

fail() { echo "FAIL: $*" >&2; exit 1; }
pass() { echo "PASS: $*"; }

bash tests/recording/history.sh >/tmp/test-history-recording.log 2>&1 \
    || { cat /tmp/test-history-recording.log >&2; fail "tests/recording/history.sh failed"; }
pass "recording history script test"

out=$(bash eblocker-icapserver/src/test/scripts/history_usb_media.sh)
[[ "$out" == *"10 media checks passed"* ]] || fail "history_usb_media.sh failed: $out"
pass "history_usb media checks"

out=$(bash eblocker-icapserver/src/test/scripts/history_usb_lifecycle.sh)
[[ "$out" == *"history_usb lifecycle checks passed"* ]] || fail "history_usb_lifecycle.sh failed: $out"
pass "history_usb restore cleanup and early-finalize checks"

TMPFILES="eblocker-icapserver/src/main/package/tmpfiles/eblocker-history.conf"
[[ -f "$TMPFILES" ]] || fail "missing $TMPFILES"
grep -Fxq 'd /var/lib/eblocker-restored 0700 root root -' "$TMPFILES" \
    || fail "restored tmpfiles entry must be 0700 root:root"
grep -Fxq 'd /var/lib/eblocker-history-imports 0750 root icapd -' "$TMPFILES" \
    || fail "imports tmpfiles entry must be 0750 root:icapd"
pass "root-owned history directories in tmpfiles source"

python3 - <<'PY' || fail "pom/verify.yml missing history tmpfiles packaging checks"
import sys
import xml.etree.ElementTree as ET
pom = ET.parse('eblocker-icapserver/pom.xml')
ns = {'m': 'http://maven.apache.org/POM/4.0.0'}
found = False
for data in pom.findall('.//m:data', ns):
    src = data.findtext('m:src', '', ns) or ''
    if src.endswith('/package/tmpfiles/eblocker-history.conf'):
        mapper = data.find('m:mapper', ns)
        if mapper is not None:
            prefix = mapper.findtext('m:prefix', '', ns)
            mode = mapper.findtext('m:filemode', '', ns)
            user = mapper.findtext('m:user', '', ns)
            group = mapper.findtext('m:group', '', ns)
            if (prefix, mode, user, group) == ('/lib/tmpfiles.d', '644', 'root', 'root'):
                found = True
if not found:
    sys.exit('missing jdeb /lib/tmpfiles.d/eblocker-history.conf 0644 root:root entry')
workflow = open('.github/workflows/verify.yml').read()
for needle in [
    'lib/tmpfiles.d/eblocker-history.conf',
    'bash tests/ci/test-history-usb.sh',
    'Test updater scripts',
]:
    if needle not in workflow:
        sys.exit('verify.yml missing ' + needle)
PY
pass "tmpfiles packaging and CI wiring"

SCRIPT="eblocker-icapserver/src/main/package/scripts/history_usb"
bash -n "$SCRIPT"
grep -Fq 'HISTORY_PROOF_ID' "$SCRIPT" || fail "history_usb must pin HISTORY_PROOF_ID through finalize"
grep -Fq 'touch "$state/finalized"' "$SCRIPT" || fail "history_usb must signal finalize completion for lock holder"
if grep -Fq 'flock -u' "$SCRIPT"; then fail "history_usb must not release the lock before finalize"; fi
grep -Fq 'if [[ $1 != finalize ]]; then flock -n 8; fi' "$SCRIPT" \
    || fail "history_usb finalize must not re-acquire the held helper lock"
grep -Fq 'stat -c' "$SCRIPT" || fail "history_usb must validate root-owned state directory"
grep -Fq 'HistoryRestoreCleanup' "$SCRIPT" || fail "history_usb restore failure must discard restored staging"
grep -Fq 'in_unit=1' "$SCRIPT" || fail "history_usb finalize must gate early finalized marker on reset unit"
grep -Fq 'exit 77' eblocker-icapserver/src/main/package/scripts/factory_reset \
    || fail "factory_reset guard missing"
pass "history_usb lock/proof handoff and factory_reset guard"

echo "All history/USB helper checks passed."
