#!/usr/bin/env bash
# Static regression checks for the eBlocker security hardening changes:
# ICAP loopback bind, systemd hardening of the five core services, sysctl
# hardening, Squid/Unbound version hiding and packaging/install wiring.
set -euo pipefail
umask 022

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"

PASS_COUNT=0
fail() {
    printf 'FAIL: %s\n' "$*" >&2
    exit 1
}
pass() {
    PASS_COUNT=$((PASS_COUNT + 1))
    printf 'PASS: %s\n' "$*"
}

unit_value() {
    local file="$1" section="$2" key="$3"
    awk -v section="[$section]" -v key="$key" '
        /^\[/ { in_section = ($0 == section); next }
        in_section && index($0, key "=") == 1 {
            print substr($0, length(key) + 2)
            found = 1
            exit
        }
        END { if (!found) exit 1 }
    ' "$file"
}

require_value() {
    local file="$1" section="$2" key="$3" expected="$4"
    local actual
    actual="$(unit_value "$file" "$section" "$key" || true)"
    [[ "$actual" == "$expected" ]] || fail "$file: [$section] $key='$actual', expected '$expected'"
}

require_contains() {
    local file="$1" section="$2" key="$3" needle="$4"
    local actual
    actual="$(unit_value "$file" "$section" "$key" || true)"
    [[ " $actual " == *" $needle "* ]] || fail "$file: [$section] $key='$actual' does not contain '$needle'"
}

assert_common_hardening() {
    local file="$1" nnp="$2" protect_system="$3"
    require_value "$file" Service NoNewPrivileges "$nnp"
    require_value "$file" Service ProtectSystem "$protect_system"
    require_value "$file" Service ProtectHome true
    require_value "$file" Service PrivateTmp true
    require_value "$file" Service ProtectKernelTunables true
    require_value "$file" Service ProtectKernelModules true
    require_value "$file" Service ProtectControlGroups true
    require_value "$file" Service ProtectClock true
    require_value "$file" Service ProtectHostname true
    require_value "$file" Service RestrictNamespaces true
    require_value "$file" Service RestrictRealtime true
    require_value "$file" Service RestrictSUIDSGID true
    require_value "$file" Service LockPersonality true
    require_contains "$file" Service RestrictAddressFamilies AF_INET
    require_contains "$file" Service RestrictAddressFamilies AF_INET6
    require_contains "$file" Service RestrictAddressFamilies AF_UNIX
}

ICAP_UNIT="$REPO_ROOT/eblocker-icapserver/src/main/package/systemd/icapserver.service"
CERT_UNIT="$REPO_ROOT/eblocker-certificate-validator/src/main/package/systemd/certvalidator.service"
COREDNS_UNIT="$REPO_ROOT/subprojects/eblocker-coredns/debian/eblocker-coredns.service"
SQUID_UNIT="$REPO_ROOT/subprojects/eblocker-squid/tools/systemd/squid.service"
SQUID_DROPIN="$REPO_ROOT/eblocker-baseconfig/src/main/setup/etc/systemd/system/squid.service.d/90-eblocker-hardening.conf"
UNBOUND_DROPIN="$REPO_ROOT/subprojects/eblocker-coredns/debian/unbound.service.d/eblocker-hardening.conf"
SYSCTL_CONF="$REPO_ROOT/eblocker-baseconfig/src/main/setup/etc/sysctl.d/90-eblocker-hardening.conf"
BASECONFIG_POSTINST="$REPO_ROOT/eblocker-baseconfig/src/deb/control/postinst"

for file in "$ICAP_UNIT" "$CERT_UNIT" "$COREDNS_UNIT" "$SQUID_UNIT" "$SQUID_DROPIN" "$UNBOUND_DROPIN" "$SYSCTL_CONF" "$BASECONFIG_POSTINST"; do
    [[ -f "$file" ]] || fail "missing required file: $file"
done

# ICAP bind address and version hiding configs
grep -Fq 'icapBindAddress = 127.0.0.1' "$REPO_ROOT/eblocker-icapserver/src/main/resources/configuration.properties" \
    || fail "icapBindAddress default must be 127.0.0.1"
if grep -Eq '^[[:space:]]*icapBindAddress[[:space:]]*=[[:space:]]*0\.0\.0\.0' "$REPO_ROOT/eblocker-icapserver/src/main/resources/configuration.properties"; then
    fail "icapBindAddress must not default to 0.0.0.0"
fi
pass "ICAP bind address defaults to loopback"

grep -Fq 'httpd_suppress_version_string on' "$REPO_ROOT/eblocker-icapserver/src/main/package/conf/squid.static" \
    || fail "squid.static does not suppress the version string"
grep -Fq 'hide-identity: yes' "$REPO_ROOT/subprojects/eblocker-coredns/debian/eblocker-dnssec.conf" \
    || fail "unbound config does not hide identity"
grep -Fq 'hide-version: yes' "$REPO_ROOT/subprojects/eblocker-coredns/debian/eblocker-dnssec.conf" \
    || fail "unbound config does not hide version"
pass "Squid and Unbound version hiding is configured"

# icapserver.service (NoNewPrivileges exception for setuid script_wrapper)
assert_common_hardening "$ICAP_UNIT" false strict
grep -q 'script_wrapper' "$ICAP_UNIT" || fail "icapserver.service must document the script_wrapper NNP exception"
require_contains "$ICAP_UNIT" Service RestrictAddressFamilies AF_NETLINK
require_contains "$ICAP_UNIT" Service RestrictAddressFamilies AF_PACKET
require_contains "$ICAP_UNIT" Service CapabilityBoundingSet CAP_NET_ADMIN
require_contains "$ICAP_UNIT" Service CapabilityBoundingSet CAP_SETUID
if unit_value "$ICAP_UNIT" Service CapabilityBoundingSet | grep -q 'CAP_SYS_ADMIN'; then
    fail "icapserver.service capability bounding set must not contain CAP_SYS_ADMIN"
fi
require_value "$ICAP_UNIT" Service AmbientCapabilities ""
for path in /etc/network /etc/resolv.conf /etc/dhcp /etc/squid /etc/openvpn /etc/sysctl.d /etc/iproute2 /etc/apt/preferences.d /etc/tor /opt/eblocker-icap /var/lib /var/log /var/cache/eblocker-icap /var/cache/certvalidator /var/cache/apt /run; do
    require_contains "$ICAP_UNIT" Service ReadWritePaths "$path"
done
pass "icapserver.service is hardened with documented script_wrapper exception"

# certvalidator.service
assert_common_hardening "$CERT_UNIT" true strict
require_value "$CERT_UNIT" Service CapabilityBoundingSet ""
require_value "$CERT_UNIT" Service AmbientCapabilities ""
require_contains "$CERT_UNIT" Service ReadWritePaths /var/log/certvalidator
require_contains "$CERT_UNIT" Service ReadWritePaths /var/cache/certvalidator
pass "certvalidator.service is hardened"

# eblocker-coredns.service
assert_common_hardening "$COREDNS_UNIT" true strict
require_value "$COREDNS_UNIT" Service CapabilityBoundingSet ""
require_contains "$COREDNS_UNIT" Service ReadWritePaths /run/eblocker-coredns
pass "eblocker-coredns.service is hardened"

# squid.service and baseconfig drop-in
assert_common_hardening "$SQUID_UNIT" true full
require_contains "$SQUID_UNIT" Service RestrictAddressFamilies AF_NETLINK
require_contains "$SQUID_UNIT" Service CapabilityBoundingSet CAP_NET_ADMIN
require_contains "$SQUID_UNIT" Service CapabilityBoundingSet CAP_SETUID
require_contains "$SQUID_UNIT" Service CapabilityBoundingSet CAP_KILL
if unit_value "$SQUID_UNIT" Service CapabilityBoundingSet | grep -q 'CAP_SYS_ADMIN'; then
    fail "squid.service capability bounding set must not contain CAP_SYS_ADMIN"
fi
for key in NoNewPrivileges PrivateTmp PrivateDevices ProtectSystem ProtectHome ProtectKernelTunables ProtectKernelModules ProtectControlGroups ProtectClock ProtectHostname RestrictAddressFamilies RestrictNamespaces RestrictRealtime RestrictSUIDSGID LockPersonality CapabilityBoundingSet AmbientCapabilities; do
    unit_val="$(unit_value "$SQUID_UNIT" Service "$key" || true)"
    drop_val="$(unit_value "$SQUID_DROPIN" Service "$key" || true)"
    [[ "$unit_val" == "$drop_val" ]] || fail "squid drop-in differs from unit for $key ('$drop_val' vs '$unit_val')"
done
grep -Fq 'ProtectSystem=full' "$SQUID_DROPIN" || fail "squid drop-in missing ProtectSystem=full"
pass "squid.service and baseconfig drop-in are hardened and in sync"

# unbound drop-in
assert_common_hardening "$UNBOUND_DROPIN" true strict
require_value "$UNBOUND_DROPIN" Service CapabilityBoundingSet "CAP_SETGID CAP_SETUID"
require_value "$UNBOUND_DROPIN" Service AmbientCapabilities ""
require_contains "$UNBOUND_DROPIN" Service RestrictAddressFamilies AF_NETLINK
require_contains "$UNBOUND_DROPIN" Service ReadWritePaths /run
require_contains "$UNBOUND_DROPIN" Service ReadWritePaths /var/lib/unbound
grep -Fq "UNBOUND_DROPIN_DIR := \$(DESTDIR)/usr/lib/systemd/system/unbound.service.d" \
    "$REPO_ROOT/subprojects/eblocker-coredns/Makefile" \
    || fail "eblocker-coredns Makefile does not define the Unbound drop-in target"
grep -Fq "cp debian/unbound.service.d/eblocker-hardening.conf \$(UNBOUND_DROPIN_DIR)/eblocker-hardening.conf" \
    "$REPO_ROOT/subprojects/eblocker-coredns/Makefile" \
    || fail "eblocker-coredns Makefile does not install the Unbound hardening drop-in"
pass "unbound hardening drop-in is wired into eblocker-coredns"

# sysctl
grep -Fxq 'kernel.kptr_restrict = 1' "$SYSCTL_CONF" || fail "kernel.kptr_restrict missing"
grep -Fxq 'kernel.yama.ptrace_scope = 1' "$SYSCTL_CONF" || fail "kernel.yama.ptrace_scope missing"
grep -Fxq 'kernel.kexec_load_disabled = 1' "$SYSCTL_CONF" || fail "kernel.kexec_load_disabled missing"
grep -Fxq 'net.core.bpf_jit_harden = 2' "$SYSCTL_CONF" || fail "net.core.bpf_jit_harden missing"
if grep -Eq '^[[:space:]]*net\.ipv4\.conf\.all\.rp_filter[[:space:]]*=' "$SYSCTL_CONF"; then
    fail "rp_filter must remain unchanged (documented only)"
fi
grep -Fq 'sysctl -p /etc/sysctl.d/90-eblocker-hardening.conf' "$BASECONFIG_POSTINST" \
    || fail "eblocker-baseconfig postinst does not apply the sysctl hardening file"
grep -Fq 'systemctl daemon-reload' "$BASECONFIG_POSTINST" \
    || fail "eblocker-baseconfig postinst does not reload systemd units"
grep -Fq 'systemctl try-restart squid.service' "$BASECONFIG_POSTINST" \
    || fail "eblocker-baseconfig postinst does not apply the Squid drop-in"
sh -n "$BASECONFIG_POSTINST" || fail "eblocker-baseconfig postinst has invalid shell syntax"
pass "sysctl hardening file and postinst wiring are present"

printf 'All %d security-hardening tests passed.\n' "$PASS_COUNT"
