#!/usr/bin/env bash
#
# Copyright 2026 eBlocker Open Source GmbH
#
# Licensed under the EUPL, Version 1.2 or - as soon they will be
# approved by the European Commission - subsequent versions of the EUPL
# (the "License"); You may not use this work except in compliance with
# the License. You may obtain a copy of the License at:
#
#   https://joinup.ec.europa.eu/page/eupl-text-11-12
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
# implied. See the License for the specific language governing
# permissions and limitations under the License.
#
# Build a distributable eBlocker appliance VM image (qcow2, vdi, vmdk) from
# a Debian 12 genericcloud base image and the local eBlocker APT repository.
#
# The build runs in a temporary disposable qcow2 overlay with a temporary
# cloud-init NoCloud seed and SSH key, installs the eBlocker packages, applies
# appliance configuration, removes cloud-init/SSH/build users/keys/secrets,
# runs the eBlocker factory reset and powers the VM off. The finalized disk is
# then converted into standalone qcow2/VDI/VMDK artifacts and checksummed.
#
# SPDX-License-Identifier: EUPL-1.2

set -euo pipefail
umask 022

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APT_SERVER_DIR="$(cd "$SCRIPT_DIR/../apt-server" && pwd)"

VM_DIR="${EBLOCKER_VM_DIR:-/var/lib/eblocker-vm}"
BASE_IMAGE="${EBLOCKER_BASE_IMAGE:-$VM_DIR/images/debian-12-genericcloud-amd64.qcow2}"
OUTPUT_DIR="${EBLOCKER_IMAGE_OUTPUT_DIR:-$VM_DIR/images}"
LAB_BASE="${EBLOCKER_BUILD_LAB_BASE:-$VM_DIR/labs}"
DISK_SIZE="${EBLOCKER_VM_DISK_SIZE:-9G}"
CPUS="${EBLOCKER_BUILD_CPUS:-2}"
MEMORY_MB="${EBLOCKER_BUILD_MEMORY_MB:-3072}"
SSH_PORT="${EBLOCKER_BUILD_SSH_PORT:-22430}"
VM_MAC="${EBLOCKER_BUILD_MAC:-52:54:00:eb:20:10}"
BUILD_APT_URL="${EBLOCKER_BUILD_APT_URL:-http://10.0.2.2:18090/eblocker}"
FINAL_APT_URL="${EBLOCKER_FINAL_APT_URL:-https://10.0.17.138/eblocker}"
APT_LAN_CA="${EBLOCKER_APT_LAN_CA:-$SCRIPT_DIR/eblocker-apt-lan-ca.crt}"
EXPECTED_KEY_FPR="28196AD226A85F18512B06D26C9CD2931A932182"
EXPECTED_VERSION="${EBLOCKER_EXPECTED_VERSION:-}"
EXPECTED_UNBOUND_VERSION="${EBLOCKER_EXPECTED_UNBOUND_VERSION:-1.26.3-0+deb12u0.eblocker1}"
EXPECTED_TOR_VERSION="${EBLOCKER_EXPECTED_TOR_VERSION:-0.4.9.18-1+deb12u0.eblocker1}"
EXPECTED_SQUID_VERSION="${EBLOCKER_EXPECTED_SQUID_VERSION:-7.8-1+eblocker4}"
BUILD_SERIAL_COPY="${EBLOCKER_BUILD_SERIAL_COPY:-}"
KEEP_LAB="${EBLOCKER_KEEP_LAB:-0}"
PACKAGES=(
    eblocker-baseconfig
    eblocker-icapserver
    eblocker-ui
    eblocker-certificate-validator
    eblocker-squid
    eblocker-squid-common
    eblocker-coredns
    eblocker-network-tools
    eblocker-lists
    qemu-guest-agent
)

usage() {
    cat <<EOF
Usage: $(basename "$0")

Build a distributable eBlocker KVM image (qcow2 + vdi + vmdk) from the local
APT repository. Requires root (KVM, qemu-img, cloud-localds, ssh-keygen),
the Debian 12 genericcloud base image and a running local APT server.

Environment:
  EBLOCKER_VM_DIR               Base VM directory (default: /var/lib/eblocker-vm)
  EBLOCKER_BASE_IMAGE           Debian 12 genericcloud qcow2 base image
  EBLOCKER_IMAGE_OUTPUT_DIR     Output directory (default: \$EBLOCKER_VM_DIR/images)
  EBLOCKER_VM_DISK_SIZE         Virtual disk size (default: 9G)
  EBLOCKER_BUILD_CPUS           vCPUs (default: 2)
  EBLOCKER_BUILD_MEMORY_MB      RAM in MiB (default: 3072)
  EBLOCKER_BUILD_SSH_PORT       Temporary SSH hostfwd port (default: 22430)
  EBLOCKER_BUILD_MAC            Temporary build VM MAC
  EBLOCKER_BUILD_APT_URL        Build-time eBlocker APT URL (default: http://10.0.2.2:18090/eblocker)
  EBLOCKER_FINAL_APT_URL        Final eBlocker APT URL written to the image
                                (default: https://10.0.17.138/eblocker)
  EBLOCKER_APT_LAN_CA           Local CA certificate trusted for the final APT IP
                                (default: tools/vm/eblocker-apt-lan-ca.crt)
  EBLOCKER_EXPECTED_VERSION     Expected eblocker-icapserver version (default:
                                empty = any version matching ^${PROJECT_VERSION}.<timestamp>$)
  EBLOCKER_EXPECTED_UNBOUND_VERSION  Expected Unbound backport version
                                (default: $EXPECTED_UNBOUND_VERSION)
  EBLOCKER_EXPECTED_TOR_VERSION Expected Tor backport version
                                (default: $EXPECTED_TOR_VERSION)
  EBLOCKER_EXPECTED_SQUID_VERSION Expected eblocker-squid version
                                (default: $EXPECTED_SQUID_VERSION)
  EBLOCKER_BUILD_SERIAL_COPY    Optional host path to save the build serial log
  EBLOCKER_KEEP_LAB             1 = keep the temporary lab directory (debugging)
  TMPDIR                        Host staging directory for the build seed, SSH key
                                and converted qcow2/VDI/VMDK files (default: /tmp;
                                needs about 6 GiB free for conversion)
EOF
}

log() {
    printf '[build-vm-image] %s\n' "$*"
}

die() {
    printf '[build-vm-image] ERROR: %s\n' "$*" >&2
    exit 1
}

# Derive the accepted package version from the project version so the guard
# cannot drift from the POMs (previously hard-coded to an older release).
PROJECT_POM="$SCRIPT_DIR/../../eblocker-parent/pom.xml"
[[ -r "$PROJECT_POM" ]] || die "missing project POM: $PROJECT_POM"
PROJECT_VERSION="$(sed -n 's:.*<version>\([^<]*\)</version>.*:\1:p' "$PROJECT_POM" | head -n1)"
[[ "$PROJECT_VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] \
    || die "could not determine project version from $PROJECT_POM"
EXPECTED_VERSION_PATTERN="^${PROJECT_VERSION//./\\.}\\.[0-9]{14}$"

case "${1:-}" in
    -h|--help)
        usage
        exit 0
        ;;
    "")
        ;;
    *)
        die "unexpected argument: $1 (see --help)"
        ;;
esac

[[ "$(id -u)" -eq 0 ]] || die "must be run as root"
[[ -c /dev/kvm ]] || die "/dev/kvm is not available"
[[ -f "$BASE_IMAGE" ]] || die "base image not found: $BASE_IMAGE"
[[ -r "$APT_SERVER_DIR/configure-client.sh" ]] || die "missing $APT_SERVER_DIR/configure-client.sh"
[[ -r "$APT_LAN_CA" ]] || die "missing local APT CA certificate: $APT_LAN_CA (set EBLOCKER_APT_LAN_CA)"
for tool in qemu-img qemu-nbd qemu-system-x86_64 cloud-localds ssh ssh-keygen curl ss; do
    command -v "$tool" >/dev/null 2>&1 || die "required tool not found: $tool"
done
if ss -lnt 2>/dev/null | grep -qE "[:.]${SSH_PORT}[[:space:]]"; then
    die "build SSH port $SSH_PORT is already in use"
fi

mkdir -p "$OUTPUT_DIR" "$LAB_BASE"
LAB_DIR="$(mktemp -d "$LAB_BASE/vm-image-build.XXXXXX")"
TMP_DIR="$(mktemp -d "${TMPDIR:-/tmp}/eblocker-vm-image.XXXXXX")"
log "temporary directory: $TMP_DIR (TMPDIR=${TMPDIR:-/tmp}; conversion staging needs about 6 GiB free)"
tmp_avail_kib="$(df -Pk "$TMP_DIR" 2>/dev/null | awk 'NR==2 { print $4 }')"
if [[ "$tmp_avail_kib" =~ ^[0-9]+$ ]] && (( tmp_avail_kib < 6 * 1024 * 1024 )); then
    log "WARNING: only $((tmp_avail_kib / 1024)) MiB free in ${TMPDIR:-/tmp}; point TMPDIR at a filesystem with at least ~6 GiB free"
fi
SSH_KEY="$TMP_DIR/id_ed25519"
QEMU_PID=""
OFFLINE_NBD=""
OFFLINE_MNT=""

cleanup_offline_mount() {
    if [[ -n "$OFFLINE_MNT" ]]; then
        if mountpoint -q "$OFFLINE_MNT" 2>/dev/null; then
            sync 2>/dev/null || true
            umount "$OFFLINE_MNT" 2>/dev/null || umount -l "$OFFLINE_MNT" 2>/dev/null || true
        fi
        rmdir "$OFFLINE_MNT" 2>/dev/null || true
        OFFLINE_MNT=""
    fi
    if [[ -n "$OFFLINE_NBD" ]]; then
        qemu-nbd --disconnect "$OFFLINE_NBD" >/dev/null 2>&1 || true
        OFFLINE_NBD=""
    fi
}

cleanup() {
    local rc=$?
    cleanup_offline_mount
    if [[ -n "$QEMU_PID" ]] && kill -0 "$QEMU_PID" 2>/dev/null; then
        kill -TERM "$QEMU_PID" 2>/dev/null || true
        sleep 2
        kill -KILL "$QEMU_PID" 2>/dev/null || true
    fi
    if [[ -n "$BUILD_SERIAL_COPY" && -f "$LAB_DIR/serial-build.log" ]]; then
        cp "$LAB_DIR/serial-build.log" "$BUILD_SERIAL_COPY" 2>/dev/null || true
    fi
    if [[ "$KEEP_LAB" != "1" ]]; then
        rm -rf "$TMP_DIR" "$LAB_DIR"
    else
        log "keeping lab directory: $LAB_DIR and temp directory: $TMP_DIR"
    fi
    if [[ "$rc" -ne 0 ]]; then
        log "build FAILED (exit $rc)"
    fi
}
trap cleanup EXIT

log "lab directory: $LAB_DIR"
log "base image: $BASE_IMAGE"
log "creating ${DISK_SIZE} disposable overlay"
qemu-img create -f qcow2 -b "$BASE_IMAGE" -F qcow2 "$LAB_DIR/disk.qcow2" >/dev/null
qemu-img resize "$LAB_DIR/disk.qcow2" "$DISK_SIZE" >/dev/null

log "generating temporary build SSH key and NoCloud seed"
ssh-keygen -q -t ed25519 -N '' -C 'eblocker-vm-image-build' -f "$SSH_KEY"
cat > "$TMP_DIR/user-data" <<EOF
#cloud-config
users:
  - name: eblocker
    gecos: eBlocker image build
    shell: /bin/bash
    sudo: ALL=(ALL) NOPASSWD:ALL
    lock_passwd: true
    ssh_authorized_keys:
      - $(cat "$SSH_KEY.pub")
ssh_pwauth: false
disable_root: true
package_update: false
package_upgrade: false
EOF
cat > "$TMP_DIR/meta-data" <<EOF
instance-id: eblocker-vm-image-build-$(date +%s)
local-hostname: eblocker-vm
EOF
cloud-localds "$TMP_DIR/seed.iso" "$TMP_DIR/user-data" "$TMP_DIR/meta-data"

log "starting build VM (${CPUS} vCPU, ${MEMORY_MB} MiB RAM, SSH 127.0.0.1:${SSH_PORT})"
qemu-system-x86_64 \
    -name eblocker-vm-image-build \
    -enable-kvm -cpu host -smp "$CPUS" -m "$MEMORY_MB" \
    -drive "file=$LAB_DIR/disk.qcow2,if=virtio,format=qcow2,cache=writeback" \
    -drive "file=$TMP_DIR/seed.iso,media=cdrom,readonly=on,format=raw" \
    -netdev "user,id=net0,hostfwd=tcp:127.0.0.1:${SSH_PORT}-:22" \
    -device "virtio-net-pci,netdev=net0,mac=$VM_MAC" \
    -object rng-random,filename=/dev/urandom,id=rng0 -device virtio-rng-pci,rng=rng0 \
    -display none -vga none \
    -chardev "file,id=ser0,path=$LAB_DIR/serial-build.log" \
    -serial chardev:ser0 \
    -device virtio-serial-pci \
    -chardev "socket,id=qga0,path=$LAB_DIR/qga.sock,server=on,wait=off" \
    -device "virtserialport,chardev=qga0,name=org.qemu.guest_agent.0" \
    -daemonize -pidfile "$LAB_DIR/qemu.pid"
QEMU_PID="$(cat "$LAB_DIR/qemu.pid")"

SSH_OPTS=(
    -i "$SSH_KEY" -p "$SSH_PORT"
    -o BatchMode=yes -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null
    -o ConnectTimeout=5 -o ServerAliveInterval=5 -o ServerAliveCountMax=6 -o LogLevel=ERROR
)
# The command string/arguments are intentionally expanded on the host side.
# shellcheck disable=SC2029
vm_ssh() {
    ssh "${SSH_OPTS[@]}" eblocker@127.0.0.1 "$@"
}

# Probe with a hard wall-clock limit: QEMU hostfwd can accept TCP while the guest
# sshd is restarting and then hang before the SSH banner exchange.
vm_ssh_probe() {
    timeout 15 ssh "${SSH_OPTS[@]}" eblocker@127.0.0.1 "$@"
}

log "waiting for build VM SSH"
ready=0
for _ in $(seq 1 240); do
    if vm_ssh_probe 'echo ready' 2>/dev/null | grep -qx ready; then
        ready=1
        break
    fi
    if ! kill -0 "$QEMU_PID" 2>/dev/null; then
        die "build VM exited during boot; serial log: $LAB_DIR/serial-build.log"
    fi
    sleep 1
done
[[ "$ready" -eq 1 ]] || die "timeout waiting for build VM SSH"
log "build VM SSH ready"
# Cloud-init restarts sshd once its config modules run; wait until cloud-init reports done
# before opening the long-lived preparation session.
ci_done=0
for _ in $(seq 1 90); do
    if vm_ssh_probe 'cloud-init status 2>/dev/null | grep -q "status: done" && echo ci-done' 2>/dev/null | grep -qx ci-done; then
        ci_done=1
        break
    fi
    sleep 1
done
[[ "$ci_done" -eq 1 ]] || die "cloud-init did not finish before build preparation"

log "preparing Debian base (cloud-init wait, filesystem grow, base tools, eth0 + serial GRUB)"
vm_ssh 'sudo -n bash -s' <<'EOS'
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive
cloud-init status --wait >/dev/null 2>&1 || true
root_src="$(findmnt -n -o SOURCE /)"
if [ "$root_src" = "/dev/vda1" ]; then
    growpart /dev/vda 1 >/dev/null 2>&1 || true
    resize2fs /dev/vda1 >/dev/null 2>&1 || true
fi
apt-get update -qq
apt-get install -y -qq --no-install-recommends ifupdown ca-certificates curl gnupg qemu-guest-agent cron logrotate
systemctl enable qemu-guest-agent >/dev/null 2>&1 || true
systemctl start qemu-guest-agent
# eth0 naming and serial console are applied by the reboot below; eblocker-baseconfig's
# postinst requires eth0 to exist already, so reboot before installing eBlocker packages.
sed -i 's|^GRUB_CMDLINE_LINUX=.*|GRUB_CMDLINE_LINUX="net.ifnames=0 biosdevname=0 console=tty0 console=ttyS0,115200 earlyprintk=ttyS0,115200 consoleblank=0"|' /etc/default/grub
sed -i 's/^GRUB_TIMEOUT=.*/GRUB_TIMEOUT=1/' /etc/default/grub
grep -q '^GRUB_TERMINAL=' /etc/default/grub || echo 'GRUB_TERMINAL="console serial"' >> /etc/default/grub
grep -q '^GRUB_SERIAL_COMMAND=' /etc/default/grub || echo 'GRUB_SERIAL_COMMAND="serial --speed=115200"' >> /etc/default/grub
update-grub >/dev/null
cat > /etc/network/interfaces <<'IFACES'
# Network configuration for the eBlocker VM
auto lo
iface lo inet loopback

auto eth0
allow-hotplug eth0
iface eth0 inet dhcp
IFACES
chmod 0644 /etc/network/interfaces
systemctl enable serial-getty@ttyS0.service >/dev/null 2>&1 || true

# Switch to ifupdown (eth0 DHCP) and remove cloud-init/netplan/networkd before reboot
# so no netplan .link rule renames eth0 back to ens2.
systemctl disable --now systemd-networkd systemd-resolved >/dev/null 2>&1 || true
systemctl enable networking >/dev/null 2>&1 || true
apt-get purge -y cloud-init cloud-initramfs-growroot netplan.io
apt-get autoremove -y
rm -rf /etc/cloud /var/lib/cloud /etc/netplan /run/systemd/network/* /etc/systemd/network/*
rm -f /etc/resolv.conf
: > /etc/resolv.conf
chmod 0644 /etc/resolv.conf
update-initramfs -u -k all >/dev/null 2>&1 || true
systemctl daemon-reload
EOS

log "rebooting build VM to activate eth0 naming, ifupdown networking and serial console"
vm_ssh 'sudo -n systemctl reboot' >/dev/null 2>&1 || true
sleep 3
eth0_ready=0
for _ in $(seq 1 240); do
    if vm_ssh_probe 'test -e /sys/class/net/eth0 && ip -4 addr show eth0 | grep -q "inet " && echo eth0-ready' 2>/dev/null | grep -qx eth0-ready; then
        eth0_ready=1
        break
    fi
    if ! kill -0 "$QEMU_PID" 2>/dev/null; then
        die "build VM exited during eth0 reboot"
    fi
    sleep 1
done
[[ "$eth0_ready" -eq 1 ]] || die "timeout waiting for eth0 after build VM reboot"
log "build VM rebooted with eth0, ifupdown DHCP and serial console"
# Build-only resolver for the QEMU user-mode network; the final image
# replaces /etc/resolv.conf during finalization/first boot.
vm_ssh "sudo -n bash -c 'printf \"nameserver 8.8.8.8\\n\" > /etc/resolv.conf && chmod 644 /etc/resolv.conf'"
log "build resolver check: $(vm_ssh "tr '\n' ' ' < /etc/resolv.conf; getent hosts deb.debian.org | head -1 || true")"

log "configuring build-time eBlocker APT client: $BUILD_APT_URL"
vm_ssh "sudo -n bash -s -- --url '$BUILD_APT_URL'" < "$APT_SERVER_DIR/configure-client.sh" >/dev/null

log "installing eBlocker packages from local repository"
vm_ssh 'sudo -n bash -s' <<EOS
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive
# Build-only Debian policy helper: do not start squid.service while dpkg is
# still configuring eBlocker packages. eblocker-squid.postinst already defers
# the fresh-install start until keystore secrets exist, but keeping this guard
# ensures no package action can start Squid before eblocker-icapserver has
# generated the keystore secrets and certvalidator is ready (the Squid unit
# waits for certvalidator:7443). All other package service actions
# (redis/unbound/coredns/tor/icapserver/certvalidator) proceed normally; squid
# is started explicitly after dpkg finishes.
cat >/usr/sbin/policy-rc.d <<'POLICY'
#!/bin/sh
if [ "\$1" = "squid.service" ]; then
    exit 101
fi
exit 0
POLICY
chmod 0755 /usr/sbin/policy-rc.d
# Keep the build SSH connection alive while eblocker-baseconfig.postinst runs:
# it disables openssh-server by default unless this build marker is present.
touch /run/eblocker-image-build
apt-get update -qq
apt-get install -y ${PACKAGES[*]}
rm -f /run/eblocker-image-build
rm -f /usr/sbin/policy-rc.d
systemctl daemon-reload
systemctl start squid
systemctl enable qemu-guest-agent >/dev/null 2>&1 || true
systemctl restart qemu-guest-agent
EOS

log "verifying eblocker-tls-forwarder and eblocker-quic-proxy installation, activation and listeners"
vm_ssh 'sudo -n bash -s' <<'EOS'
set -euo pipefail
for forwarder_file in \
    /opt/eblocker-icap/bin/eblocker-tls-forwarder \
    /opt/eblocker-icap/bin/eblocker-tls-forwarder-amd64 \
    /opt/eblocker-icap/bin/eblocker-tls-forwarder-arm64 \
    /opt/eblocker-icap/bin/eblocker-quic-proxy \
    /opt/eblocker-icap/bin/eblocker-quic-proxy-amd64 \
    /opt/eblocker-icap/bin/eblocker-quic-proxy-arm64; do
    test -x "$forwarder_file"
done
test -f /lib/systemd/system/eblocker-tls-forwarder.service
test -f /lib/systemd/system/eblocker-quic-proxy.service
test -f /lib/systemd/system/eblocker-quic-proxy.path
grep -Fxq 'ConditionPathExists=/opt/eblocker-icap/keys/ssl/eblocker.cert' /lib/systemd/system/eblocker-quic-proxy.service
grep -Fxq 'ConditionPathExists=/opt/eblocker-icap/keys/ssl/eblocker.key' /lib/systemd/system/eblocker-quic-proxy.service
grep -Fxq 'PathChanged=/opt/eblocker-icap/keys/ssl/eblocker.cert' /lib/systemd/system/eblocker-quic-proxy.path
grep -Fxq 'PathChanged=/opt/eblocker-icap/keys/ssl/eblocker.key' /lib/systemd/system/eblocker-quic-proxy.path
systemctl is-enabled eblocker-tls-forwarder
systemctl is-enabled eblocker-quic-proxy
systemctl is-enabled eblocker-quic-proxy.path
for _ in $(seq 1 20); do
    if ss -lnt | grep -q '127\.0\.0\.1:3129'; then
        break
    fi
    sleep 0.25
done
ss -lnt | grep -q '127\.0\.0\.1:3129'
systemctl is-active eblocker-tls-forwarder
# eblocker-quic-proxy is condition-gated on the eBlocker CA PEM files, which
# are only created after SSL/CA initialization (first boot/API) and are deleted
# by finalization; its active state and UDP :3140 listener are verified on the
# fresh overlay after SSL enable. The finalized disk verifies the QUIC proxy
# binaries, service/path units and enable symlinks.
EOS

log "verifying 4.6.14 system/backport package versions from the local APT repository"
vm_ssh "sudo -n env EXPECTED_UNBOUND_VERSION='$EXPECTED_UNBOUND_VERSION' EXPECTED_TOR_VERSION='$EXPECTED_TOR_VERSION' EXPECTED_SQUID_VERSION='$EXPECTED_SQUID_VERSION' bash -s" <<'EOS'
set -euo pipefail
check_version() {
    local pkg="$1" expected="$2" actual
    actual="$(dpkg-query -W -f='${Version}' "$pkg")"
    if [[ "$actual" != "$expected" ]]; then
        echo "unexpected $pkg version: $actual (expected $expected)" >&2
        exit 1
    fi
    echo "verified $pkg=$actual"
}
check_version unbound "$EXPECTED_UNBOUND_VERSION"
check_version unbound-anchor "$EXPECTED_UNBOUND_VERSION"
check_version libunbound8 "$EXPECTED_UNBOUND_VERSION"
check_version tor "$EXPECTED_TOR_VERSION"
check_version tor-geoipdb "$EXPECTED_TOR_VERSION"
check_version eblocker-squid "$EXPECTED_SQUID_VERSION"
check_version eblocker-squid-common "$EXPECTED_SQUID_VERSION"
EOS

log "verifying eblocker-coredns DNSSEC dependencies, Unbound config and validator listener"
vm_ssh 'sudo -n bash -s' <<'EOS'
set -euo pipefail
for dep in unbound unbound-anchor dns-root-data; do
    dpkg-query -W -f='${Status}' "$dep" 2>/dev/null | grep -q 'install ok installed'
done
test -f /etc/unbound/unbound.conf.d/eblocker-dnssec.conf
grep -Fq 'interface: 127.0.0.1@5354' /etc/unbound/unbound.conf.d/eblocker-dnssec.conf
systemctl is-enabled unbound
systemctl is-active unbound
for _ in $(seq 1 20); do
    if ss -lntu | grep -q '127\.0\.0\.1:5354'; then
        break
    fi
    sleep 0.25
done
ss -lntu | grep -q '127\.0\.0\.1:5354'
EOS

log "verifying eblocker-lists package installation and list provisioning"
vm_ssh 'sudo -n bash -s' <<'EOS'
set -euo pipefail
LISTS_VERSION="$(dpkg-query -W -f='${Version}' eblocker-lists)"
echo "$LISTS_VERSION" | grep -Eq '^3\.1\.0~daily\+[0-9]{14}$'
echo "eblocker-lists version: $LISTS_VERSION"
# eblocker-lists does not ship the daily-news placeholder; keep it empty.
mkdir -p /opt/eblocker-lists/news
printf '[]\n' > /opt/eblocker-lists/news/daily-news.json
chown -R root:root /opt/eblocker-lists/news
chmod 0755 /opt/eblocker-lists/news
chmod 0644 /opt/eblocker-lists/news/daily-news.json
# The package postinst copies lists-source/*.txt_src to the ICAP easylist dir.
for f in easylist.txt easylistgermany.txt easyprivacy.txt easylist-cookie.txt ddgtr.txt \
         tracking-redirect.txt eblocker-filter.txt ubofilters.txt; do
    test -s "/opt/eblocker-icap/conf/easylist/$f"
done
for f in appModules.json parentalcontrol-search-engines.json parentalcontrol-filter.json \
         malware-urls.json malware-ip-ports.json malware-ip6-ports.json intermediate.pem; do
    test -s "/opt/eblocker-lists/lists/$f"
done
find /opt/eblocker-lists/lists/squidblacklist.org -maxdepth 1 -name '*.filter' -size +0c | grep -q .
find /opt/eblocker-lists/lists/squidblacklist.org -maxdepth 1 -name '*.bloom' -size +0c | grep -q .
test -d /opt/eblocker-lists/lists-source && test -s /opt/eblocker-lists/lists-source/easylist.txt_src
test -d /opt/eblocker-lists/scriptlets && find /opt/eblocker-lists/scriptlets -maxdepth 1 -name '*.js' | grep -q .
REDIS_VERSION="$(redis-cli GET lists-version | tr -d '\r')"
echo "lists-version redis: $REDIS_VERSION"
[[ "$REDIS_VERSION" =~ ^[0-9]{14}$ ]]
EOS

log "installing local APT LAN CA into the guest trust store"
vm_ssh 'sudo -n tee /usr/local/share/ca-certificates/eblocker-apt-lan-ca.crt >/dev/null && sudo -n chmod 0644 /usr/local/share/ca-certificates/eblocker-apt-lan-ca.crt' < "$APT_LAN_CA"

log "applying appliance configuration, final APT source, cloud-init removal"
vm_ssh "sudo -n env EBLOCKER_FINAL_APT_URL='$FINAL_APT_URL' EBLOCKER_EXPECTED_KEY_FPR='$EXPECTED_KEY_FPR' bash -s" <<'EOS'
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive

# Trust the local CA for the final LAN-IP APT reverse proxy.
update-ca-certificates >/dev/null

# Final APT source: HTTPS reverse proxy on the LAN IP (no lab source, no DNS/hairpin).
cat > /etc/apt/sources.list.d/eblocker-apt.list <<LIST
# eBlocker package repository via HTTPS reverse proxy on LAN IP 10.0.17.138.
# Direct LAN IP avoids DNS/hairpin via OPNsense. TLS certificate is signed by
# the local CA "eBlocker APT LAN CA 10.0.17.138" installed in the system trust store.
deb [signed-by=/etc/apt/keyrings/eblocker-apt.gpg] $EBLOCKER_FINAL_APT_URL stable main
LIST
chmod 0644 /etc/apt/sources.list.d/eblocker-apt.list
chmod 0644 /etc/apt/keyrings/eblocker-apt.gpg
actual_fpr="$(gpg --batch --with-colons --show-keys /etc/apt/keyrings/eblocker-apt.gpg 2>/dev/null | awk -F: '$1 == "fpr" { print $10; exit }')"
if [ "$actual_fpr" != "$EBLOCKER_EXPECTED_KEY_FPR" ]; then
    echo "unexpected eBlocker APT key fingerprint: $actual_fpr" >&2
    exit 1
fi

# Hostname, hosts and persistent ifupdown network configuration.
echo eblocker-vm > /etc/hostname
hostnamectl set-hostname eblocker-vm 2>/dev/null || true
cat > /etc/hosts <<'HOSTS'
127.0.0.1 localhost
127.0.1.1 eblocker-vm

# The following lines are desirable for IPv6 capable hosts
::1     localhost ip6-localhost ip6-loopback
ff02::1 ip6-allnodes
ff02::2 ip6-allrouters
HOSTS
chmod 0644 /etc/hosts
cat > /etc/network/interfaces <<'IFACES'
# Network configuration for the eBlocker VM
auto lo
iface lo inet loopback

auto eth0
allow-hotplug eth0
iface eth0 inet dhcp
IFACES
chmod 0644 /etc/network/interfaces

# Device naming eth0 + serial console in GRUB.
sed -i 's|^GRUB_CMDLINE_LINUX=.*|GRUB_CMDLINE_LINUX="net.ifnames=0 biosdevname=0 console=tty0 console=ttyS0,115200 earlyprintk=ttyS0,115200 consoleblank=0"|' /etc/default/grub
sed -i 's/^GRUB_TIMEOUT=.*/GRUB_TIMEOUT=1/' /etc/default/grub
grep -q '^GRUB_TERMINAL=' /etc/default/grub || echo 'GRUB_TERMINAL="console serial"' >> /etc/default/grub
grep -q '^GRUB_SERIAL_COMMAND=' /etc/default/grub || echo 'GRUB_SERIAL_COMMAND="serial --speed=115200"' >> /etc/default/grub
update-grub >/dev/null
grep -q 'net.ifnames=0' /boot/grub/grub.cfg
grep -q 'console=ttyS0,115200' /boot/grub/grub.cfg
systemctl enable serial-getty@ttyS0.service >/dev/null 2>&1 || true

# Versioned /etc/issue with IP hint (agetty \4{eth0}).
VERSION="$(dpkg-query -W -f='${Version}' eblocker-icapserver)"
printf 'eBlocker OS %s\n\nSettings: http://\\4{eth0}:3000/\n          https://\\4{eth0}:3443/\n\nConsole login is locked; SSH is disabled. Use the Web UI.\n' "$VERSION" > /etc/issue
chmod 0644 /etc/issue

# Verify final HTTPS reverse-proxy APT source inside the build VM.
# Apply pending Debian base/security upgrades (e.g. libexpat1 from
# debian-security) so the shipped image is up to date, then verify that no
# package (eBlocker or Debian) remains pending.
apt-get update
apt-cache policy eblocker-ui
apt-get -y dist-upgrade
if apt-get --just-print dist-upgrade | grep -q '^Inst '; then
    echo "unexpected pending upgrades after final repository configuration" >&2
    apt-get --just-print dist-upgrade >&2
    exit 1
fi
if grep -RIlE '10\.0\.2\.2|10\.0\.17\.83' /etc/apt /etc/hosts /etc/network /etc/issue 2>/dev/null; then
    echo "lab repository address found in final configuration" >&2
    exit 1
fi

# Remove cloud-init / netplan completely; final boot uses ifupdown only.
apt-get purge -y cloud-init cloud-initramfs-growroot netplan.io
apt-get autoremove -y
rm -rf /etc/cloud /var/lib/cloud /etc/netplan
update-initramfs -u -k all >/dev/null 2>&1 || true
systemctl daemon-reload
if systemctl list-unit-files 2>/dev/null | grep -qi '^cloud-init'; then
    echo "cloud-init units still present" >&2
    exit 1
fi
EOS

VERSION="$(vm_ssh "dpkg-query -W -f='\${Version}' eblocker-icapserver" | tr -d '\r\n')"
[[ "$VERSION" =~ $EXPECTED_VERSION_PATTERN ]] || die "unexpected eblocker-icapserver version: $VERSION (expected $EXPECTED_VERSION_PATTERN)"
if [[ -n "$EXPECTED_VERSION" && "$VERSION" != "$EXPECTED_VERSION" ]]; then
    die "version mismatch: installed $VERSION, expected $EXPECTED_VERSION"
fi
log "installed eBlocker version: $VERSION"

log "writing guest finalization script (cleanup + first-boot keystore unit + factory reset)"
cat > "$TMP_DIR/finalize.sh" <<'EOS'
#!/bin/bash
set -u
exec >/dev/console 2>&1
export DEBIAN_FRONTEND=noninteractive

echo "=== eBlocker VM image finalization start ==="

# Stop icapserver/certvalidator/eblocker-tls-forwarder/eblocker-quic-proxy before
# removing the per-install secrets: icapserver writes jwt-signing.key while
# starting up, so a still-running or starting instance could recreate it after
# the cleanup and leave it in the finalized image. Stop the CA path watcher
# first so stopping the proxy does not report an active triggering unit. Wait
# until all units are definitely inactive.
systemctl stop eblocker-quic-proxy.path >/dev/null 2>&1 || true
systemctl stop icapserver certvalidator eblocker-tls-forwarder eblocker-quic-proxy >/dev/null 2>&1 || true
for unit in icapserver certvalidator eblocker-tls-forwarder eblocker-quic-proxy eblocker-quic-proxy.path; do
    for _ in $(seq 1 30); do
        systemctl is-active --quiet "$unit" || break
        sleep 1
    done
    if systemctl is-active --quiet "$unit"; then
        echo "ERROR: $unit is still active; cannot remove keystore secrets safely" >&2
        exit 1
    fi
done

# Keep the keystore secrets out of the distributed image: generate fresh
# per-install secrets and the rekeyed registration truststore on first boot.
rm -f /opt/eblocker-icap/keys/keystore-secrets.properties
rm -f /opt/eblocker-icap/keys/jwt-signing.key
rm -f /opt/eblocker-icap/keys/ssl/*
rm -rf /opt/eblocker-icap/keys/mobile/*
cat > /etc/systemd/system/eblocker-firstboot-keystore.service <<'UNIT'
[Unit]
Description=eBlocker first-boot keystore secret initialization
ConditionPathExists=!/opt/eblocker-icap/keys/keystore-secrets.properties
After=local-fs.target
Before=icapserver.service certvalidator.service eblocker-quic-proxy.service

[Service]
Type=oneshot
ExecStart=/opt/eblocker-icap/scripts/migrate-keystore-secrets
RemainAfterExit=yes

[Install]
WantedBy=multi-user.target
UNIT
systemctl daemon-reload
systemctl enable eblocker-firstboot-keystore.service >/dev/null 2>&1 || true
systemctl enable eblocker-tls-forwarder.service >/dev/null 2>&1 || true
systemctl enable eblocker-quic-proxy.service >/dev/null 2>&1 || true
systemctl enable eblocker-quic-proxy.path >/dev/null 2>&1 || true
systemctl enable unbound.service >/dev/null 2>&1 || true

# Keep Redis lists-version in sync with the installed eblocker-lists package
# (factory reset clears Redis, and the package postinst only runs on install).
cat > /opt/eblocker-icap/scripts/sync-lists-version <<'SYNC'
#!/bin/sh
v="$(dpkg-query -W -f='${Version}' eblocker-lists 2>/dev/null || true)"
ts="$(printf '%s\n' "$v" | sed -n 's/.*+\([0-9]\{14\}\)$/\1/p')"
if [ -n "$ts" ]; then
    redis-cli set lists-version "$ts" >/dev/null 2>&1 || true
fi
exit 0
SYNC
chmod 0755 /opt/eblocker-icap/scripts/sync-lists-version
cat > /etc/systemd/system/eblocker-lists-version.service <<'UNIT'
[Unit]
Description=Sync installed eBlocker lists version to Redis
After=redis-server.service
Before=icapserver.service
Wants=redis-server.service

[Service]
Type=oneshot
ExecStart=/opt/eblocker-icap/scripts/sync-lists-version
RemainAfterExit=yes

[Install]
WantedBy=multi-user.target
UNIT
systemctl daemon-reload
systemctl enable eblocker-lists-version.service >/dev/null 2>&1 || true

# Disable DHCP server; factory reset also does this.
systemctl disable --now isc-dhcp-server >/dev/null 2>&1 || true

# eBlocker manages /etc/resolv.conf itself (nameserver 127.0.0.1) and does not
# use the resolvconf framework. Debian's unbound-resolvconf helper fails on
# boot against the systemd-resolved /sbin/resolvconf compatibility symlink
# when resolvconf is not installed, leaving a failed unit; disable it and make
# the helper a no-op if it is ever started.
printf 'RESOLVCONF=false\n' > /etc/default/unbound
chmod 0644 /etc/default/unbound
systemctl disable --now unbound-resolvconf.service >/dev/null 2>&1 || true
rm -f /etc/systemd/system/unbound.service.wants/unbound-resolvconf.service

# Keep openssh-server/openssh-sftp-server installed (Developer Mode enables
# SSH on demand) but disabled: no listener on port 22, no active sshd, no
# per-device host keys (generated on the device by developer_ssh enable), no
# cloud-init/developer sshd drop-in, no authorized keys, build user removed and
# root locked.
if ! command -v ss >/dev/null 2>&1; then
    echo "ERROR: ss is not available; cannot verify that no SSH listener remains on port 22" >&2
    exit 1
fi
systemctl disable --now ssh.service ssh.socket >/dev/null 2>&1 || true
systemctl stop ssh.service ssh.socket >/dev/null 2>&1 || true
pkill -x sshd >/dev/null 2>&1 || true
for _ in $(seq 1 10); do
    if ! ss -lnt 2>/dev/null | grep -Eq '[:.]22[[:space:]]'; then
        break
    fi
    sleep 1
done
if ss -lnt 2>/dev/null | grep -Eq '[:.]22[[:space:]]'; then
    echo "ERROR: SSH listener still active on port 22" >&2
    exit 1
fi
rm -f /etc/ssh/ssh_host_*
rm -f /etc/ssh/sshd_config.d/50-cloud-init.conf
rm -f /etc/ssh/sshd_config.d/10-eblocker-developer.conf
rm -rf /root/.ssh /home/eblocker
loginctl terminate-user eblocker >/dev/null 2>&1 || true
pkill -u eblocker >/dev/null 2>&1 || true
sleep 1
userdel -r eblocker >/dev/null 2>&1 || userdel -f -r eblocker >/dev/null 2>&1 || true
if id eblocker >/dev/null 2>&1; then
    pkill -9 -u eblocker >/dev/null 2>&1 || true
    sleep 1
    userdel -f -r eblocker >/dev/null 2>&1 || true
fi
rm -rf /home/eblocker /var/lib/openssh
passwd -l root >/dev/null 2>&1 || true
usermod -L root >/dev/null 2>&1 || true

# Switch from cloud-init/networkd/resolved to ifupdown eth0 DHCP.
systemctl disable systemd-networkd systemd-resolved >/dev/null 2>&1 || true
systemctl enable networking >/dev/null 2>&1 || true
rm -rf /etc/cloud /var/lib/cloud /etc/netplan /run/systemd/network/* /etc/systemd/network/*
rm -f /etc/resolv.conf
printf 'nameserver 127.0.0.1\n' > /etc/resolv.conf
chmod 0644 /etc/resolv.conf
cat > /etc/network/interfaces <<'IFACES'
# Network configuration for the eBlocker VM
auto lo
iface lo inet loopback

auto eth0
allow-hotplug eth0
iface eth0 inet dhcp
IFACES
chmod 0644 /etc/network/interfaces

# Empty machine-id -> systemd generates a unique one on first boot.
truncate -s 0 /etc/machine-id
if [ -d /var/lib/dbus ]; then
    ln -sf /etc/machine-id /var/lib/dbus/machine-id
fi

# Clean history, logs and package caches.
rm -f /root/.bash_history /home/*/.bash_history /root/.python_history /root/.wget-hsts
rm -rf /tmp/* /tmp/.[!.]* /var/tmp/* /var/tmp/.[!.]* 2>/dev/null || true
apt-get clean >/dev/null 2>&1 || true
rm -rf /var/lib/apt/lists/* /var/cache/apt/archives/*.deb /var/cache/apt/pkgcache.bin /var/cache/apt/srcpkgcache.bin
rm -rf /var/log/journal/* /run/log/journal/* 2>/dev/null || true
find /var/log -type f -delete 2>/dev/null || true
rm -f /root/finalize-image.sh /root/update-monitor.sh

echo "=== starting eBlocker factory reset ==="
exec /opt/eblocker-icap/scripts/factory_reset
EOS

log "uploading and starting guest finalization"
vm_ssh 'sudo -n tee /root/finalize-image.sh >/dev/null && sudo -n chmod 700 /root/finalize-image.sh' < "$TMP_DIR/finalize.sh"
vm_ssh "sudo -n bash -c 'nohup setsid /bin/bash /root/finalize-image.sh >/dev/null 2>&1 < /dev/null & echo started'" | grep -q started

log "waiting for factory reset and poweroff"
powered_off=0
for _ in $(seq 1 360); do
    if ! kill -0 "$QEMU_PID" 2>/dev/null; then
        powered_off=1
        break
    fi
    sleep 1
done
if [[ "$powered_off" -ne 1 ]]; then
    tail -80 "$LAB_DIR/serial-build.log" >&2 || true
    die "build VM did not power off after factory reset"
fi
QEMU_PID=""
log "build VM powered off cleanly"

if ! grep -q 'STARTING EBLOCKER FACTORY RESET' "$LAB_DIR/serial-build.log"; then
    tail -80 "$LAB_DIR/serial-build.log" >&2 || true
    die "factory reset markers not found in serial log"
fi
if ! grep -q 'RESET DONE. Shutting down' "$LAB_DIR/serial-build.log"; then
    tail -80 "$LAB_DIR/serial-build.log" >&2 || true
    die "factory reset completion marker not found in serial log"
fi

# journald and dhclient write final entries after the factory reset and on
# shutdown; remove those residual build-time files from the powered-off disk
# so the delivered image contains no build logs, empty gpg home or build lease.
log "removing residual build journal, gpg home and DHCP lease from finalized disk"
modprobe nbd max_part=8 >/dev/null 2>&1 || true
for candidate in /dev/nbd0 /dev/nbd1 /dev/nbd2 /dev/nbd3 /dev/nbd4 /dev/nbd5 /dev/nbd6 /dev/nbd7 \
                 /dev/nbd8 /dev/nbd9 /dev/nbd10 /dev/nbd11 /dev/nbd12 /dev/nbd13 /dev/nbd14 /dev/nbd15; do
    if [[ -b "$candidate" && ! -e "/sys/block/${candidate#/dev/}/pid" ]]; then
        OFFLINE_NBD="$candidate"
        break
    fi
done
[[ -n "$OFFLINE_NBD" ]] || die "no free nbd device for offline image cleanup"
qemu-nbd --connect="$OFFLINE_NBD" --format=qcow2 "$LAB_DIR/disk.qcow2"
partprobe "$OFFLINE_NBD" >/dev/null 2>&1 || true
udevadm settle >/dev/null 2>&1 || true
offline_root_part=""
for _ in $(seq 1 30); do
    offline_root_part="$(lsblk -nr -o NAME,FSTYPE "$OFFLINE_NBD" | awk '$2 == "ext4" { print $1; exit }')"
    [[ -n "$offline_root_part" ]] && break
    sleep 0.5
done
[[ -n "$offline_root_part" ]] || die "root ext4 partition not found on $OFFLINE_NBD"
OFFLINE_MNT="$(mktemp -d "$TMP_DIR/offline-root.XXXXXX")"
mount -o rw "/dev/$offline_root_part" "$OFFLINE_MNT"
find "$OFFLINE_MNT/var/log/journal" -mindepth 1 -delete 2>/dev/null || true
rm -rf "$OFFLINE_MNT/root/.gnupg"
rm -f "$OFFLINE_MNT/var/lib/dhcp/dhclient.eth0.leases" "$OFFLINE_MNT/var/lib/dhcp/dhclient.leases"
if [[ -n "$(find "$OFFLINE_MNT/var/log" -type f -print -quit)" ]]; then
    die "log files remain in finalized disk"
fi
if [[ -e "$OFFLINE_MNT/opt/eblocker-icap/keys/keystore-secrets.properties" || -e "$OFFLINE_MNT/opt/eblocker-icap/keys/jwt-signing.key" ]]; then
    die "keystore secrets found in finalized disk"
fi
if [[ "$(stat -c %s "$OFFLINE_MNT/etc/machine-id")" -ne 0 ]]; then
    die "/etc/machine-id is not empty in finalized disk"
fi
# OpenSSH is installed but disabled in the shipped image: no enabled service
# links, no per-device host keys, no developer/cloud-init SSH configuration,
# no Developer Mode state and root locked in /etc/shadow.
awk 'BEGIN { RS=""; FS="\n" }
    {
        pkg = 0; installed = 0
        for (i = 1; i <= NF; i++) {
            if ($i == "Package: openssh-server") pkg = 1
            if ($i == "Status: install ok installed") installed = 1
        }
        if (pkg && installed) found = 1
    }
    END { exit(found ? 0 : 1) }' "$OFFLINE_MNT/var/lib/dpkg/status" \
    || die "openssh-server is not installed in finalized disk"
for ssh_link in \
    etc/systemd/system/multi-user.target.wants/ssh.service \
    etc/systemd/system/sockets.target.wants/ssh.socket; do
    if [[ -L "$OFFLINE_MNT/$ssh_link" ]]; then
        die "SSH unit is enabled in finalized disk: /$ssh_link"
    fi
done
if find "$OFFLINE_MNT/etc/ssh" -maxdepth 1 -name 'ssh_host_*' -print -quit 2>/dev/null | grep -q .; then
    die "SSH host keys found in finalized disk"
fi
for ssh_artifact in \
    etc/ssh/sshd_config.d/10-eblocker-developer.conf \
    etc/ssh/sshd_config.d/50-cloud-init.conf \
    etc/ssh/eblocker-developer \
    opt/eblocker-icap/developer \
    root/.ssh; do
    if [[ -e "$OFFLINE_MNT/$ssh_artifact" ]]; then
        die "unexpected SSH/developer artifact in finalized disk: /$ssh_artifact"
    fi
done
root_shadow_hash="$(awk -F: '$1 == "root" { print $2; exit }' "$OFFLINE_MNT/etc/shadow")"
case "$root_shadow_hash" in
    '!'*|'*'*) ;;
    *) die "root account is not locked in finalized disk" ;;
esac
for list_path in opt/eblocker-icap/conf/easylist/easylist.txt \
                 opt/eblocker-lists/lists/parentalcontrol-filter.json \
                 opt/eblocker-lists/lists/malware-urls.json \
                 opt/eblocker-lists/news/daily-news.json; do
    [[ -s "$OFFLINE_MNT/$list_path" ]] || die "missing list data in finalized disk: /$list_path"
done
if [[ ! -s "$OFFLINE_MNT/usr/local/share/ca-certificates/eblocker-apt-lan-ca.crt" ]]; then
    die "local APT CA certificate missing in finalized disk"
fi
for forwarder_file in \
    opt/eblocker-icap/bin/eblocker-tls-forwarder \
    opt/eblocker-icap/bin/eblocker-tls-forwarder-amd64 \
    opt/eblocker-icap/bin/eblocker-tls-forwarder-arm64 \
    opt/eblocker-icap/bin/eblocker-quic-proxy \
    opt/eblocker-icap/bin/eblocker-quic-proxy-amd64 \
    opt/eblocker-icap/bin/eblocker-quic-proxy-arm64; do
    [[ -x "$OFFLINE_MNT/$forwarder_file" ]] || die "missing executable in finalized disk: /$forwarder_file"
done
[[ -f "$OFFLINE_MNT/lib/systemd/system/eblocker-tls-forwarder.service" ]] \
    || die "eblocker-tls-forwarder.service missing in finalized disk"
[[ -L "$OFFLINE_MNT/etc/systemd/system/multi-user.target.wants/eblocker-tls-forwarder.service" ]] \
    || die "eblocker-tls-forwarder.service is not enabled in finalized disk"
[[ -f "$OFFLINE_MNT/lib/systemd/system/eblocker-quic-proxy.service" ]] \
    || die "eblocker-quic-proxy.service missing in finalized disk"
[[ -L "$OFFLINE_MNT/etc/systemd/system/multi-user.target.wants/eblocker-quic-proxy.service" ]] \
    || die "eblocker-quic-proxy.service is not enabled in finalized disk"
[[ -f "$OFFLINE_MNT/lib/systemd/system/eblocker-quic-proxy.path" ]] \
    || die "eblocker-quic-proxy.path missing in finalized disk"
[[ -L "$OFFLINE_MNT/etc/systemd/system/multi-user.target.wants/eblocker-quic-proxy.path" ]] \
    || die "eblocker-quic-proxy.path is not enabled in finalized disk"
grep -Fxq 'ConditionPathExists=/opt/eblocker-icap/keys/ssl/eblocker.cert' "$OFFLINE_MNT/lib/systemd/system/eblocker-quic-proxy.service" \
    || die "eblocker-quic-proxy.service CA certificate condition missing in finalized disk"
grep -Fxq 'ConditionPathExists=/opt/eblocker-icap/keys/ssl/eblocker.key' "$OFFLINE_MNT/lib/systemd/system/eblocker-quic-proxy.service" \
    || die "eblocker-quic-proxy.service CA key condition missing in finalized disk"
grep -Fxq 'Unit=eblocker-quic-proxy.service' "$OFFLINE_MNT/lib/systemd/system/eblocker-quic-proxy.path" \
    || die "eblocker-quic-proxy.path Unit target missing in finalized disk"
[[ -f "$OFFLINE_MNT/etc/unbound/unbound.conf.d/eblocker-dnssec.conf" ]] \
    || die "CoreDNS DNSSEC Unbound config missing in finalized disk"
[[ -L "$OFFLINE_MNT/etc/systemd/system/multi-user.target.wants/unbound.service" ]] \
    || die "unbound.service is not enabled in finalized disk"
if [[ -L "$OFFLINE_MNT/etc/systemd/system/unbound.service.wants/unbound-resolvconf.service" ]]; then
    die "unbound-resolvconf.service is still enabled in finalized disk"
fi
if [[ ! -f "$OFFLINE_MNT/etc/default/unbound" ]] || ! grep -q '^RESOLVCONF=false$' "$OFFLINE_MNT/etc/default/unbound"; then
    die "unbound RESOLVCONF=false default missing in finalized disk"
fi
sync
cleanup_offline_mount

OUT_QC_BASE="eblocker-vm-${VERSION}-amd64.qcow2"
OUT_VDI_BASE="eblocker-vm-${VERSION}-amd64.vdi"
OUT_VMDK_BASE="eblocker-vm-${VERSION}-amd64.vmdk"
TMP_QC="$TMP_DIR/$OUT_QC_BASE"
TMP_VDI="$TMP_DIR/$OUT_VDI_BASE"
TMP_VMDK="$TMP_DIR/$OUT_VMDK_BASE"

log "converting finalized disk to standalone compressed qcow2"
qemu-img convert -c -O qcow2 "$LAB_DIR/disk.qcow2" "$TMP_QC"
qemu-img check "$TMP_QC"
qemu-img info "$TMP_QC"

log "converting to VDI"
qemu-img convert -O vdi "$TMP_QC" "$TMP_VDI"
qemu-img info "$TMP_VDI"
set +e
qemu-img check "$TMP_VDI"
vdi_check_rc=$?
set -e
log "qemu-img check VDI exit code: $vdi_check_rc"

log "converting to VMDK (streamOptimized)"
qemu-img convert -O vmdk -o subformat=streamOptimized "$TMP_QC" "$TMP_VMDK"
qemu-img info "$TMP_VMDK"
set +e
qemu-img check "$TMP_VMDK"
vmdk_check_rc=$?
set -e
log "qemu-img check VMDK exit code: $vmdk_check_rc"

mv -f "$TMP_QC" "$OUTPUT_DIR/$OUT_QC_BASE"
mv -f "$TMP_VDI" "$OUTPUT_DIR/$OUT_VDI_BASE"
mv -f "$TMP_VMDK" "$OUTPUT_DIR/$OUT_VMDK_BASE"
(
    cd "$OUTPUT_DIR"
    sha256sum "$OUT_QC_BASE" "$OUT_VDI_BASE" "$OUT_VMDK_BASE" > SHA256SUMS
)
log "wrote:"
ls -lh "$OUTPUT_DIR/$OUT_QC_BASE" "$OUTPUT_DIR/$OUT_VDI_BASE" "$OUTPUT_DIR/$OUT_VMDK_BASE" "$OUTPUT_DIR/SHA256SUMS"
cat "$OUTPUT_DIR/SHA256SUMS"

log "build complete (version $VERSION)"
