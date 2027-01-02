#!/bin/bash
# Exercise history_usb failure cleanup and early-finalize lock release with stubs.
set -euo pipefail
src=$(dirname "$0")/../../main/package/scripts/history_usb
temp=$(mktemp -d)
trap 'rm -rf -- "$temp"' EXIT
mkdir -p "$temp/base/mnt" "$temp/state"
chmod 700 "$temp/state"
script="$temp/history_usb"
sed -e 's|^\[\[ \$EUID == 0 && \$# == 1 \]\]$|[[ $# == 1 ]]|' \
    -e "s|^base=/opt/eblocker-icap\$|base=$temp/base|" \
    -e "s|^state=/run/eblocker-history-usb\$|state=$temp/state|" \
    -e 's|^install -d -o root -g root -m 700 .*|install -d -m 700 "$state"|' \
    -e 's|^\[\[ -d "\$state" && ! -L "\$state" && .*$|[[ -d "$state" \&\& ! -L "$state" ]] \|\| exit 1|' \
    -e 's|^device=\$(media)$|device=testdev|' \
    -e "s|/proc/self/cgroup|$temp/cgroup|" \
    -e "s|/usr/bin/java|$temp/java|g" \
    -e 's|^    sync -f /var/lib$|    :|' \
    -e 's|^    sync -f "\$usb"$|    :|' \
    "$src" > "$script"
chmod 700 "$script"
bash -n "$script"
grep -Fq "base=$temp/base" "$script" || { echo "sed patch failed: base" >&2; exit 1; }
grep -Fq "state=$temp/state" "$script" || { echo "sed patch failed: state" >&2; exit 1; }
grep -Fq "device=testdev" "$script" || { echo "sed patch failed: device" >&2; exit 1; }
grep -Fq "$temp/cgroup" "$script" || { echo "sed patch failed: cgroup" >&2; exit 1; }
if grep -Fq 'stat -c' "$script"; then echo "sed patch failed: state validation" >&2; exit 1; fi
if grep -Fq 'install -d -o root' "$script"; then echo "sed patch failed: state install" >&2; exit 1; fi
if grep -Fq '[[ $EUID == 0' "$script"; then echo "sed patch failed: root check" >&2; exit 1; fi

cat > "$temp/java" <<'STUB'
#!/bin/bash
set -eu
printf '%s\n' "$*" >> "$JAVA_LOG"
case "$*" in
    *"HistoryUsb restore"*)
        printf '%s\n' "${RESTORED_NAME:-history-1700000000000-00000000-0000-0000-0000-000000000000}"
        exit 0
        ;;
    *"HistoryUsb check"*) exit 1 ;;
    *"HistoryIndex"*) exit "${INDEX_RC:-0}" ;;
    *"HistoryRestoreCleanup "* ) exit "${CLEANUP_RC:-0}" ;;
    *) exit 0 ;;
esac
STUB
chmod 700 "$temp/java"

export JAVA_LOG="$temp/java.log"
umask 077

# Restore validation failure invokes the no-follow staging cleanup with the restored name.
rm -f "$JAVA_LOG"
if INDEX_RC=1 bash "$script" restore </dev/null >/dev/null 2>&1; then
    echo "restore must fail when HistoryIndex validation fails" >&2
    exit 1
fi
grep -Fq 'HistoryIndex' "$JAVA_LOG" || { echo "restore did not invoke HistoryIndex" >&2; exit 1; }
grep -Fq 'HistoryRestoreCleanup history-1700000000000-00000000-0000-0000-0000-000000000000' "$JAVA_LOG" \
    || { echo "restore failure did not invoke staging cleanup" >&2; exit 1; }

rm -f "$JAVA_LOG"
INDEX_RC=0 bash "$script" restore </dev/null >/dev/null 2>&1 \
    || { echo "restore success path failed" >&2; exit 1; }
if grep -Fq 'HistoryRestoreCleanup' "$JAVA_LOG"; then
    echo "restore success path must not clean staging" >&2
    exit 1
fi

# Direct finalize outside the reset unit cgroup must not release the lock holder.
: > "$temp/cgroup"
id=1700000000000-00000000-0000-0000-0000-000000000000
if INVOCATION_ID=inv HISTORY_PROOF_ID=$id bash "$script" finalize >/dev/null 2>&1; then
    echo "finalize must require reset unit cgroup" >&2
    exit 1
fi
[[ ! -e "$temp/state/finalized" ]] || { echo "finalize outside unit touched finalized" >&2; exit 1; }

printf '/system.slice/eblocker-history-reset.service\n' > "$temp/cgroup"
if env -u INVOCATION_ID -u HISTORY_PROOF_ID bash "$script" finalize >/dev/null 2>&1; then
    echo "finalize must require invocation id" >&2
    exit 1
fi
[[ ! -e "$temp/state/finalized" ]] || { echo "finalize without invocation id touched finalized" >&2; exit 1; }

# Early guard failure inside the unit touches finalized so the reset holder releases.
if INVOCATION_ID=inv HISTORY_PROOF_ID=$id bash "$script" finalize >/dev/null 2>&1; then
    echo "finalize without proof must fail" >&2
    exit 1
fi
[[ -e "$temp/state/finalized" ]] || { echo "early finalize guard failure did not release holder" >&2; exit 1; }

# Worker-check failure before accepted also releases the holder without failed marker.
rm -f "$temp/state/finalized"
printf '%s\n00\n' "$id" > "$temp/state/proof"
printf 'testdev\n' > "$temp/state/device"
if printf 'secret\n' | INVOCATION_ID=inv HISTORY_PROOF_ID=$id bash "$script" finalize \
        >/dev/null 2>&1; then
    echo "finalize worker check failure must fail" >&2
    exit 1
fi
[[ -e "$temp/state/finalized" ]] || { echo "worker check failure did not release holder" >&2; exit 1; }
[[ ! -e "$temp/state/failed" ]] || { echo "pre-accepted failure must not mark failed" >&2; exit 1; }

echo 'history_usb lifecycle checks passed'
