#!/usr/bin/env bash
# Runs inside a disposable Debian bookworm container. Mounts:
#   /debs                  built .deb files (read-only)
#   /eblocker-dnssec.conf  subprojects/eblocker-coredns/debian/eblocker-dnssec.conf
#   /eblocker-torrc        eblocker-baseconfig/src/main/setup/etc/tor/torrc
# Environment: ARCH=amd64|arm64
set -euo pipefail

: "${ARCH:?ARCH must be set}"
export DEBIAN_FRONTEND=noninteractive

# Never start services in the disposable test container.
printf '#!/bin/sh\nexit 101\n' > /usr/sbin/policy-rc.d
chmod 0755 /usr/sbin/policy-rc.d

apt-get update -qq
apt-get install -y --no-install-recommends ca-certificates openssl passwd >/dev/null

have_deb() {
    local pkg="$1" arch="${2:-$ARCH}"
    compgen -G "/debs/${pkg}_*_${arch}.deb" >/dev/null
}

echo "=== verify arch=$ARCH in $(. /etc/os-release && echo "$PRETTY_NAME") ==="

if have_deb unbound && have_deb unbound-anchor && have_deb libunbound8; then
    echo "--- Unbound install + config test ---"
    debs=(
        /debs/libunbound8_*_"${ARCH}".deb
        /debs/unbound_*_"${ARCH}".deb
        /debs/unbound-anchor_*_"${ARCH}".deb
    )
    apt-get install -y --no-install-recommends dns-root-data "${debs[@]}"
    unbound -V | head -n 4
    unbound -V | grep -q 'Version 1.26.3'
    echo "installed: unbound=$(dpkg-query -W -f='${Version}' unbound) unbound-anchor=$(dpkg-query -W -f='${Version}' unbound-anchor) libunbound8=$(dpkg-query -W -f='${Version}' libunbound8)"
    unbound-checkconf /eblocker-dnssec.conf
    unbound -d -c /eblocker-dnssec.conf >/tmp/unbound-start.log 2>&1 &
    unbound_pid=$!
    sleep 2
    if ! kill -0 "$unbound_pid" 2>/dev/null; then
        cat /tmp/unbound-start.log >&2
        echo "unbound failed to start with eblocker-dnssec.conf" >&2
        exit 1
    fi
    echo "unbound started with eblocker-dnssec.conf (pid $unbound_pid)"
    kill "$unbound_pid"
    wait "$unbound_pid" || true
    rm -f /run/unbound.pid
fi

if have_deb tor; then
    echo "--- Tor install + config test ---"
    tor_debs=(/debs/tor_*_"${ARCH}".deb)
    if have_deb tor-geoipdb all; then
        tor_debs+=(/debs/tor-geoipdb_*_all.deb)
    fi
    apt-get install -y --no-install-recommends "${tor_debs[@]}"
    tor --version
    tor --version | grep -q 'Tor version 0.4.9.18'
    echo "installed: tor=$(dpkg-query -W -f='${Version}' tor)"
    tor --verify-config -f /eblocker-torrc
fi

if have_deb openssh-server && have_deb openssh-client; then
    echo "--- OpenSSH install + config test ---"
    ssh_debs=(
        /debs/openssh-common_*_"${ARCH}".deb
        /debs/openssh-client_*_"${ARCH}".deb
        /debs/openssh-server_*_"${ARCH}".deb
        /debs/openssh-sftp-server_*_"${ARCH}".deb
    )
    apt-get install -y --no-install-recommends "${ssh_debs[@]}"
    ssh -V 2>&1
    ssh -V 2>&1 | grep -q 'OpenSSH_10.6p2'
    echo "installed: $(dpkg-query -W -f='${Package}=${Version} ' openssh-client openssh-server openssh-common openssh-sftp-server)"
    getent group _ssh
    getent passwd sshd
    stat -c '%A %U %G %n' /usr/bin/ssh-agent
    mkdir -p /run/sshd
    chmod 0755 /run/sshd
    sshd -t
    cat > /tmp/sshd_config.eblocker <<'SSHD'
Port 22
HostKey /etc/ssh/ssh_host_rsa_key
HostKey /etc/ssh/ssh_host_ecdsa_key
HostKey /etc/ssh/ssh_host_ed25519_key
PermitRootLogin yes
PasswordAuthentication yes
UsePAM yes
KbdInteractiveAuthentication no
PermitEmptyPasswords no
Include /etc/ssh/sshd_config.d/*.conf
Subsystem sftp /usr/lib/openssh/sftp-server
SSHD
    sshd -t -f /tmp/sshd_config.eblocker
    sshd -T -f /tmp/sshd_config.eblocker | grep -iE '^(port|permitrootlogin|passwordauthentication|usepam|kbdinteractiveauthentication|subsystem) '
    echo "default sshd -t and eBlocker-RPi sshd config test OK"

    echo "--- OpenSSH local public-key login test ---"
    useradd -m -s /bin/sh sshtest
    usermod -p "$(openssl passwd -6 testpass)" sshtest
    install -d -m 0700 -o sshtest -g sshtest /home/sshtest/.ssh
    ssh-keygen -q -t ed25519 -N '' -f /tmp/ssh_client_key
    cp /tmp/ssh_client_key.pub /home/sshtest/.ssh/authorized_keys
    chown sshtest:sshtest /home/sshtest/.ssh/authorized_keys
    chmod 0600 /home/sshtest/.ssh/authorized_keys
    cat > /tmp/sshd_test_config <<'SSHD'
Port 2222
ListenAddress 127.0.0.1
HostKey /tmp/ssh_host_ed25519_key
PidFile /tmp/sshd_test.pid
PermitRootLogin no
PasswordAuthentication no
KbdInteractiveAuthentication no
PubkeyAuthentication yes
UsePAM no
AllowUsers sshtest
Subsystem sftp /usr/lib/openssh/sftp-server
SSHD
    ssh-keygen -q -t ed25519 -N '' -f /tmp/ssh_host_ed25519_key
    /usr/sbin/sshd -f /tmp/sshd_test_config -E /tmp/sshd_test.log
    sleep 1
    if ssh -p 2222 -i /tmp/ssh_client_key \
        -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null \
        -o BatchMode=yes -o ConnectTimeout=5 \
        sshtest@127.0.0.1 'echo SSH_LOGIN_OK' > /tmp/ssh_login.out 2>&1; then
        cat /tmp/ssh_login.out
        grep -q SSH_LOGIN_OK /tmp/ssh_login.out
        echo "local public-key SSH login OK"
    elif grep -q 'PR_SET_SECCOMP.*Invalid argument' /tmp/sshd_test.log; then
        # qemu-user cannot apply OpenSSH's preauth seccomp sandbox; this is a
        # limitation of the emulated arm64 test environment, not of the package.
        echo "NOTE: local SSH login not runnable under qemu-user: sshd preauth seccomp (PR_SET_SECCOMP) unsupported"
        cat /tmp/ssh_login.out
    else
        cat /tmp/ssh_login.out >&2
        cat /tmp/sshd_test.log >&2
        kill "$(cat /tmp/sshd_test.pid)" 2>/dev/null || true
        exit 1
    fi
    kill "$(cat /tmp/sshd_test.pid)" 2>/dev/null || true
fi

echo "=== verification complete for arch=$ARCH ==="
