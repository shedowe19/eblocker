#!/bin/bash
# Runs inside the disposable clone until reboot kills it.
LOG=/var/log/eblocker/update-monitor.log
end=$((SECONDS + 900))
while [ "$SECONDS" -lt "$end" ]; do
    printf '%s boot=%s updater=%s rebootunit=%s rebootreq=%s installlog=%s errorslog=%s\n' \
        "$(date +%s.%N)" \
        "$(cat /proc/sys/kernel/random/boot_id 2>/dev/null)" \
        "$(systemctl is-active eblocker-updater 2>/dev/null || true)" \
        "$(systemctl is-active eblocker-reboot 2>/dev/null || true)" \
        "$(test -e /run/reboot-required && echo yes || echo no)" \
        "$(stat -c %s /var/log/eblocker/install-eblocker-updates.log 2>/dev/null || echo missing)" \
        "$(stat -c %s /var/log/eblocker/install-eblocker-updates.errors.log 2>/dev/null || echo missing)"
    sleep 0.1
done
