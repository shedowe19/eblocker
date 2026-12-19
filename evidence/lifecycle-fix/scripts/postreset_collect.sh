#!/bin/sh
echo "=== host time ==="
date -Is
echo "=== units ==="
for u in icapserver squid certvalidator redis-server eblocker-coredns arpread arpwrite tor@eblocker networking ssh; do
  printf '%s active=%s substate=%s nrestarts=%s exec_status=%s\n' "$u" \
    "$(systemctl show -p ActiveState --value "$u")" \
    "$(systemctl show -p SubState --value "$u")" \
    "$(systemctl show -p NRestarts --value "$u")" \
    "$(systemctl show -p ExecMainStatus --value "$u")"
done
echo "failed_units_count=$(systemctl --failed --no-legend | wc -l)"
echo "failed_units=$(systemctl --failed --no-legend)"
echo "=== http setup ==="
curl -s -o /dev/null -w 'http_code=%{http_code}\n' http://127.0.0.1:3000/setup/
echo "=== files and permissions ==="
sudo -n stat -c '%a %U:%G %s %n' /etc/resolv.conf /etc/network/interfaces /opt/eblocker-icap/keys/ssl /opt/eblocker-icap/keys/ssl/* /opt/eblocker-icap/keys/keystore-secrets.properties 2>&1
echo "resolv.conf_icapd_readable=$(sudo -n -u icapd cat /etc/resolv.conf >/dev/null 2>&1 && echo yes || echo no)"
echo "resolv.conf_content:"
cat /etc/resolv.conf
echo "interfaces_sha=$(sha256sum /etc/network/interfaces | cut -d' ' -f1)"
echo "ssl_files=$(sudo -n ls -1 /opt/eblocker-icap/keys/ssl | tr '\n' ' ')"
echo "truststore_sha=$(sudo -n sha256sum /opt/eblocker-icap/keys/ssl/registration-truststore.jks | cut -d' ' -f1)"
echo "squid_eblocker_conf=$(sudo -n test -f /opt/eblocker-icap/network/squid-eblocker.conf && echo yes || echo no)"
echo "squid_conf_has_cert_refs=$(sudo -n grep -c 'eblocker.cert\|eblocker.key' /etc/squid/squid.conf 2>/dev/null || true)"
echo "dns_enabled_flag=$(test -f /opt/eblocker-icap/conf/eblocker/eblocker-dns.enabled && echo yes || echo no)"
echo "registration_file=$(sudo -n test -f /opt/eblocker-icap/registration/registration.properties && echo yes || echo no)"
echo "systemkey_file=$(sudo -n test -f /opt/eblocker-icap/keys/systemkey.properties && echo yes || echo no)"
echo "license_files=$(sudo -n ls /opt/eblocker-icap/keys/license.cert /opt/eblocker-icap/keys/license.key 2>/dev/null | wc -l)"
echo "filter_files=$(sudo -n ls -1 /opt/eblocker-icap/conf/filter | wc -l)"
echo "=== redis ==="
sudo -n redis-cli --raw dbsize
echo "epoch=$(sudo -n redis-cli --raw get token_revocation_epoch)"
echo "pw_exists=$(sudo -n redis-cli --raw exists consolePassword)"
echo "product=$(sudo -n redis-cli --raw get ProductInfo:0)"
echo "=== icapserver boot journal ==="
sudo -n journalctl -u icapserver -b --no-pager -n 80
echo "=== squid boot journal (errors/fatal/start) ==="
sudo -n journalctl -u squid -b --no-pager | grep -iE 'FATAL|No valid signing|ERROR|Failed to|Started squid|Starting Squid' | tail -80 || true
echo "=== app log search (resolv/permission/IndexOutOfBounds/Keystore/NetworkStateMachine/squid config) ==="
sudo -n grep -nE 'resolv\.conf|Permission denied|IndexOutOfBounds|KeystoreSecrets|Cannot get native|NETWORK_STATE_MACHINE/NetworkStateMachine|squid-eblocker\.conf' /var/log/eblocker/eblocker-system.log | tail -80 || true
echo "resolv_permission_error_count=$(sudo -n grep -cE 'resolv\.conf.*Permission denied|Cannot get native nameserver addresses' /var/log/eblocker/eblocker-system.log || true)"
echo "index_out_of_bounds_count=$(sudo -n grep -c 'IndexOutOfBounds' /var/log/eblocker/eblocker-system.log || true)"
echo "keystore_secrets_error_count=$(sudo -n grep -c 'KeystoreSecrets' /var/log/eblocker/eblocker-system.log || true)"
echo "=== app log errors/warnings ==="
sudo -n grep -nE '\[ERROR\]|\[WARN \]' /var/log/eblocker/eblocker-system.log | tail -100 || true
echo "=== certvalidator log tail ==="
sudo -n tail -30 /var/log/certvalidator/certificate-validator.log 2>/dev/null || true
