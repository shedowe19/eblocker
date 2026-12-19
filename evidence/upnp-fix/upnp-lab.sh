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
# Disposable lab for eBlocker router UPnP and real LAN-client verification.
#
# The lab boots a clone of the frozen verification VM on a Linux bridge with a
# router network namespace (DHCP/DNS/NAT and an emulated UPnP IGD) and a client
# network namespace. All host resources use the "ebupnp-" prefix. The script
# never touches the persistent eblocker-vm, Docker bridges or the default
# network namespace's existing rules; host NAT rules live in dedicated
# "EBUPNP-LAB" iptables chains that "stop"/"cleanup" remove again.
#
# Usage: tools/vm/upnp-lab.sh {up|stop|cleanup|status|ssh|igd|help}

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"

BASE_DIR="${EBUPNP_BASE_DIR:-/var/lib/eblocker-vm}"
LABDIR="${EBUPNP_LAB_DIR:-$BASE_DIR/labs/upnp}"
EVIDENCE_DIR="${EBUPNP_EVIDENCE_DIR:-$BASE_DIR/evidence/upnp}"
BASELINE="${EBUPNP_BASELINE:-$BASE_DIR/disks/baseline-eblocker-vm.qcow2}"
SEED_ISO="${EBUPNP_SEED_ISO:-$BASE_DIR/images/seed.iso}"
SSH_KEY="${EBUPNP_SSH_KEY:-$BASE_DIR/ssh/eblocker-vm_ed25519}"

VM_NAME="ebupnp-lab-vm"
VM_MAC="${EBUPNP_VM_MAC:-52:54:00:eb:20:03}"
VM_CPUS="${EBUPNP_VM_CPUS:-2}"
VM_MEMORY_MB="${EBUPNP_VM_MEMORY_MB:-3072}"

BRIDGE="ebupnp-br0"
TAP="ebupnp-tap0"
ROUTER_NS="ebupnp-router"
CLIENT_NS="ebupnp-client"
LAN_SUBNET="192.168.77.0/24"
ROUTER_IP="192.168.77.1"
HOST_IP="192.168.77.254"
VM_IP="192.168.77.10"
CLIENT_IP="192.168.77.50"
CLIENT_MAC="52:54:00:eb:20:04"
UPLINK_SUBNET="10.99.77.0/30"
HOST_UPLINK_IP="10.99.77.1"
ROUTER_UPLINK_IP="10.99.77.2"
HOST_UPLINK_IF="${EBUPNP_HOST_UPLINK:-ens18}"
HTTP_PORT="5000"
IGD_UDN="uuid:eb0c1ab0-0000-4000-8000-000000000001"

# Checksums for /etc/hosts-style idempotency are not needed; every resource is
# owned by the lab and removed by cleanup().

usage() {
    cat <<EOF
Usage: $(basename "$0") <command> [args...]

Commands:
  up                 Create network, start DHCP/DNS + emulated UPnP IGD and VM
  stop               Stop VM and tear down lab network/daemons (keeps overlay)
  cleanup            Stop everything and delete LABDIR (overlay, temp files)
  status             Show VM, network namespace and daemon state
  ssh [command...]   Run a command in the lab VM (eblocker@${VM_IP})
  igd <path> [json]  Query the IGD control endpoint from within the router NS
  help               Show this help

Environment overrides:
  EBUPNP_BASE_DIR       Base directory (default: /var/lib/eblocker-vm)
  EBUPNP_LAB_DIR        Lab runtime directory (default: \$EBUPNP_BASE_DIR/labs/upnp)
  EBUPNP_EVIDENCE_DIR   Evidence directory (default: \$EBUPNP_BASE_DIR/evidence/upnp)
  EBUPNP_BASELINE       Frozen baseline qcow2
  EBUPNP_SEED_ISO       cloud-init seed ISO
  EBUPNP_SSH_KEY        SSH private key (never stored in the repository)
  EBUPNP_VM_MAC         VM MAC address (default: 52:54:00:eb:20:03)
  EBUPNP_VM_CPUS        vCPUs (default: 2)
  EBUPNP_VM_MEMORY_MB   RAM in MiB (default: 3072)
  EBUPNP_HOST_UPLINK    Host uplink interface for NAT (default: ens18)
EOF
}

die() {
    echo "upnp-lab: $*" >&2
    exit 1
}

require_root() {
    [[ "$(id -u)" -eq 0 ]] || die "must be run as root (needs CAP_NET_ADMIN and /dev/kvm)"
}

qemu_running_pid() {
    local pid
    if [[ -r "$LABDIR/run/qemu.pid" ]]; then
        pid="$(cat "$LABDIR/run/qemu.pid" 2>/dev/null || true)"
        if [[ "$pid" =~ ^[0-9]+$ ]] && kill -0 "$pid" 2>/dev/null; then
            if tr '\0' ' ' < "/proc/$pid/cmdline" 2>/dev/null | grep -q "file=$LABDIR/disk.qcow2"; then
                printf '%s\n' "$pid"
                return 0
            fi
        fi
    fi
    return 1
}

pid_alive_matching() {
    local pidfile="$1" needle="$2" pid
    [[ -r "$pidfile" ]] || return 1
    pid="$(cat "$pidfile" 2>/dev/null || true)"
    [[ "$pid" =~ ^[0-9]+$ ]] || return 1
    kill -0 "$pid" 2>/dev/null || return 1
    tr '\0' ' ' < "/proc/$pid/cmdline" 2>/dev/null | grep -q "$needle" || return 1
    printf '%s\n' "$pid"
}

monitor_command() {
    local command="$1"
    [[ -S "$LABDIR/run/monitor.sock" ]] || return 1
    python3 - "$LABDIR/run/monitor.sock" "$command" <<'PY'
import socket
import sys
import time

path, command = sys.argv[1], sys.argv[2]
sock = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
sock.settimeout(3)
try:
    sock.connect(path)
    try:
        sock.recv(4096)
    except socket.timeout:
        pass
    sock.sendall((command + "\n").encode("ascii"))
    if command != "quit":
        time.sleep(0.3)
        try:
            sock.recv(4096)
        except socket.timeout:
            pass
finally:
    sock.close()
PY
}

wait_pid_exit() {
    local pid="$1" seconds="$2" i
    for ((i = 0; i < seconds; i++)); do
        kill -0 "$pid" 2>/dev/null || return 0
        sleep 1
    done
    return 1
}

ssh_opts() {
    SSH_OPTS=(
        -i "$SSH_KEY"
        -p 22
        -o BatchMode=yes
        -o StrictHostKeyChecking=accept-new
        -o UserKnownHostsFile="$LABDIR/ssh/known_hosts"
        -o ConnectTimeout=5
    )
}

stop_vm() {
    local pid requested=0
    if ! pid="$(qemu_running_pid)"; then
        rm -f "$LABDIR/run/qemu.pid"
        return 0
    fi
    if [[ -r "$SSH_KEY" && -f "$LABDIR/ssh/known_hosts" ]]; then
        ssh_opts
        if ssh "${SSH_OPTS[@]}" -o ConnectTimeout=3 "eblocker@$VM_IP" 'sudo -n systemctl poweroff' >/dev/null 2>&1; then
            echo "Requested VM shutdown via SSH (pid $pid)"
            requested=1
        fi
    fi
    if [[ "$requested" -eq 0 ]] && monitor_command "system_powerdown" 2>/dev/null; then
        echo "Requested ACPI shutdown via QEMU monitor (pid $pid)"
        requested=1
    fi
    if [[ "$requested" -eq 1 ]] && wait_pid_exit "$pid" 45; then
        rm -f "$LABDIR/run/qemu.pid"
        echo "Lab VM stopped"
        return 0
    fi
    if [[ "$requested" -eq 1 ]]; then
        echo "Graceful shutdown timed out; asking QEMU to quit" >&2
        monitor_command "quit" 2>/dev/null || true
        if wait_pid_exit "$pid" 5; then
            rm -f "$LABDIR/run/qemu.pid"
            echo "Lab VM stopped (QEMU quit)"
            return 0
        fi
    fi
    echo "Sending SIGTERM to QEMU (pid $pid)" >&2
    kill -TERM "$pid" 2>/dev/null || true
    if wait_pid_exit "$pid" 5; then
        rm -f "$LABDIR/run/qemu.pid"
        echo "Lab VM stopped"
        return 0
    fi
    echo "Sending SIGKILL to QEMU (pid $pid)" >&2
    kill -KILL "$pid" 2>/dev/null || true
    wait_pid_exit "$pid" 5 || true
    rm -f "$LABDIR/run/qemu.pid"
    echo "Lab VM stopped (forced)"
}

stop_daemon() {
    local name="$1" pidfile="$2" needle="$3" pid i
    if pid="$(pid_alive_matching "$pidfile" "$needle")"; then
        kill -TERM "$pid" 2>/dev/null || true
        for ((i = 0; i < 20; i++)); do
            kill -0 "$pid" 2>/dev/null || break
            sleep 0.25
        done
        if kill -0 "$pid" 2>/dev/null; then
            kill -KILL "$pid" 2>/dev/null || true
            wait_pid_exit "$pid" 5 || true
        fi
        echo "$name stopped"
    fi
    rm -f "$pidfile"
}

cleanup_iptables_chains() {
    local table chain
    for table in nat filter; do
        if [[ "$table" == "nat" ]]; then
            for _ in 1 2 3 4 5; do
                iptables -t nat -D POSTROUTING -j EBUPNP-LAB 2>/dev/null || break
            done
            iptables -t nat -F EBUPNP-LAB 2>/dev/null || true
            iptables -t nat -X EBUPNP-LAB 2>/dev/null || true
        else
            for _ in 1 2 3 4 5; do
                iptables -D FORWARD -j EBUPNP-LAB 2>/dev/null || break
            done
            iptables -F EBUPNP-LAB 2>/dev/null || true
            iptables -X EBUPNP-LAB 2>/dev/null || true
        fi
    done
}

cleanup_network() {
    stop_daemon "UPnP IGD emulator" "$LABDIR/run/igd.pid" "$LABDIR/bin/igd.py"
    stop_daemon "dnsmasq" "$LABDIR/run/dnsmasq.pid" "$LABDIR/conf/dnsmasq.conf"
    # Safety net for children whose pidfile was lost.
    pkill -f "$LABDIR/bin/igd.py" 2>/dev/null || true
    pkill -f "dnsmasq --conf-file=$LABDIR/conf/dnsmasq.conf" 2>/dev/null || true

    rm -rf "/etc/netns/$CLIENT_NS"
    rmdir /etc/netns 2>/dev/null || true
    ip netns delete "$CLIENT_NS" 2>/dev/null || true
    ip netns delete "$ROUTER_NS" 2>/dev/null || true
    ip link delete "$TAP" 2>/dev/null || true
    ip link delete "ebupnp-br-r0" 2>/dev/null || true
    ip link delete "ebupnp-br-c0" 2>/dev/null || true
    ip link delete "ebupnp-uph" 2>/dev/null || true
    ip link delete "$BRIDGE" 2>/dev/null || true
    cleanup_iptables_chains
}

teardown() {
    stop_vm
    cleanup_network
}

cmd_stop() {
    teardown
    echo "Lab network and VM stopped (overlay and logs kept in $LABDIR)"
}

cmd_cleanup() {
    teardown
    rm -rf "$LABDIR"
    echo "Lab cleaned up; removed $LABDIR (evidence in $EVIDENCE_DIR is untouched)"
}

write_configs() {
    mkdir -p "$LABDIR"/{bin,conf,logs,run,ssh} "$EVIDENCE_DIR"
    chmod 700 "$LABDIR/run" "$LABDIR/ssh"

    cat > "$LABDIR/conf/dnsmasq.conf" <<EOF
port=53
interface=ebupnp-r0
bind-interfaces
no-resolv
no-hosts
server=1.1.1.1
server=8.8.8.8
cache-size=1000
log-queries
log-dhcp
log-facility=$LABDIR/logs/dnsmasq.log
pid-file=$LABDIR/run/dnsmasq.pid
dhcp-leasefile=$LABDIR/run/dnsmasq.leases
dhcp-range=192.168.77.100,192.168.77.199,255.255.255.0,12h
dhcp-host=$VM_MAC,$VM_IP,eblocker-lab
dhcp-host=$CLIENT_MAC,$CLIENT_IP,upnp-client
dhcp-option=option:router,$ROUTER_IP
dhcp-option=option:dns-server,$ROUTER_IP
EOF
}

setup_network() {
    if ip link show "$BRIDGE" >/dev/null 2>&1 || ip netns list | grep -q "^$ROUTER_NS "; then
        die "lab network resources already exist; run '$(basename "$0") cleanup' first"
    fi
    ip link add "$BRIDGE" type bridge
    ip link set "$BRIDGE" up
    if [[ -w "/sys/class/net/$BRIDGE/bridge/multicast_snooping" ]]; then
        echo 0 > "/sys/class/net/$BRIDGE/bridge/multicast_snooping"
    fi
    ip addr add "$HOST_IP/24" dev "$BRIDGE"

    ip tuntap add dev "$TAP" mode tap
    ip link set "$TAP" master "$BRIDGE" up

    ip netns add "$ROUTER_NS"
    ip netns add "$CLIENT_NS"

    # Router LAN leg.
    ip link add "ebupnp-r0" type veth peer name "ebupnp-br-r0"
    ip link set "ebupnp-br-r0" master "$BRIDGE" up
    ip link set "ebupnp-r0" netns "$ROUTER_NS"
    ip netns exec "$ROUTER_NS" ip link set lo up
    ip netns exec "$ROUTER_NS" ip link set "ebupnp-r0" up
    ip netns exec "$ROUTER_NS" ip addr add "$ROUTER_IP/24" dev "ebupnp-r0"

    # Router uplink leg to the host (NATed out of the host uplink).
    ip link add "ebupnp-up0" type veth peer name "ebupnp-uph"
    ip link set "ebupnp-uph" up
    ip addr add "$HOST_UPLINK_IP/30" dev "ebupnp-uph"
    ip link set "ebupnp-up0" netns "$ROUTER_NS"
    ip netns exec "$ROUTER_NS" ip link set "ebupnp-up0" up
    ip netns exec "$ROUTER_NS" ip addr add "$ROUTER_UPLINK_IP/30" dev "ebupnp-up0"
    ip netns exec "$ROUTER_NS" ip route add default via "$HOST_UPLINK_IP"

    # LAN client leg.
    ip link add "ebupnp-c0" type veth peer name "ebupnp-br-c0"
    ip link set "ebupnp-br-c0" master "$BRIDGE" up
    ip link set "ebupnp-c0" netns "$CLIENT_NS"
    ip netns exec "$CLIENT_NS" ip link set lo up
    ip netns exec "$CLIENT_NS" ip link set "ebupnp-c0" up
    ip netns exec "$CLIENT_NS" ip link set "ebupnp-c0" address "$CLIENT_MAC"
    ip netns exec "$CLIENT_NS" ip addr add "$CLIENT_IP/24" dev "ebupnp-c0"
    ip netns exec "$CLIENT_NS" ip route add default via "$ROUTER_IP"
    # Per-netns resolv.conf (ip-netns bind-mounts /etc/netns/<ns>/resolv.conf).
    mkdir -p "/etc/netns/$CLIENT_NS"
    printf 'nameserver %s\n' "$ROUTER_IP" > "/etc/netns/$CLIENT_NS/resolv.conf"

    # Router namespace forwarding/NAT.
    ip netns exec "$ROUTER_NS" sysctl -q -w net.ipv4.ip_forward=1
    ip netns exec "$ROUTER_NS" iptables -t nat -A POSTROUTING -o "ebupnp-up0" -j MASQUERADE
    ip netns exec "$ROUTER_NS" iptables -A FORWARD -i "ebupnp-r0" -o "ebupnp-up0" -j ACCEPT
    ip netns exec "$ROUTER_NS" iptables -A FORWARD -i "ebupnp-up0" -o "ebupnp-r0" -m conntrack --ctstate RELATED,ESTABLISHED -j ACCEPT

    # Host NAT for the router uplink, isolated in dedicated chains.
    iptables -t nat -N EBUPNP-LAB
    iptables -t nat -A POSTROUTING -j EBUPNP-LAB
    iptables -t nat -A EBUPNP-LAB -s "$UPLINK_SUBNET" -o "$HOST_UPLINK_IF" -j MASQUERADE
    iptables -N EBUPNP-LAB
    iptables -I FORWARD 1 -j EBUPNP-LAB
    # This host has net.bridge.bridge-nf-call-iptables=1, so bridged lab
    # traffic also traverses FORWARD and must be accepted explicitly.
    iptables -A EBUPNP-LAB -i "$BRIDGE" -o "$BRIDGE" -j ACCEPT
    iptables -A EBUPNP-LAB -i "ebupnp-uph" -o "$HOST_UPLINK_IF" -j ACCEPT
    iptables -A EBUPNP-LAB -i "$HOST_UPLINK_IF" -o "ebupnp-uph" -m conntrack --ctstate RELATED,ESTABLISHED -j ACCEPT
}

start_daemons() {
    write_configs
    ip netns exec "$ROUTER_NS" dnsmasq --conf-file="$LABDIR/conf/dnsmasq.conf"
    local i
    for ((i = 0; i < 40; i++)); do
        pid_alive_matching "$LABDIR/run/dnsmasq.pid" "$LABDIR/conf/dnsmasq.conf" >/dev/null && break
        sleep 0.25
    done
    pid_alive_matching "$LABDIR/run/dnsmasq.pid" "$LABDIR/conf/dnsmasq.conf" >/dev/null \
        || die "dnsmasq failed to start; see $LABDIR/logs/dnsmasq.log"

    ip netns exec "$ROUTER_NS" nohup python3 "$LABDIR/bin/igd.py" \
        --listen "$ROUTER_IP" --http-port "$HTTP_PORT" --ifname "ebupnp-r0" \
        --udn "$IGD_UDN" --log "$LABDIR/logs/igd-calls.jsonl" \
        --log-text "$LABDIR/logs/igd.log" \
        >> "$LABDIR/logs/igd.out" 2>&1 &
    echo $! > "$LABDIR/run/igd.pid"
    for ((i = 0; i < 40; i++)); do
        if ip netns exec "$ROUTER_NS" curl -fsS -m 2 "http://$ROUTER_IP:$HTTP_PORT/_lab/state" >/dev/null 2>&1; then
            break
        fi
        sleep 0.25
    done
    ip netns exec "$ROUTER_NS" curl -fsS -m 2 "http://$ROUTER_IP:$HTTP_PORT/_lab/state" >/dev/null \
        || die "UPnP IGD emulator failed to start; see $LABDIR/logs/igd.out"
    echo "Started dnsmasq and UPnP IGD emulator in namespace $ROUTER_NS"
}

start_vm() {
    [[ -f "$BASELINE" ]] || die "baseline disk not found: $BASELINE"
    [[ -f "$SEED_ISO" ]] || die "seed ISO not found: $SEED_ISO"
    [[ -c /dev/kvm && -w /dev/kvm ]] || die "/dev/kvm is not available/writable"
    rm -f "$LABDIR/run/qemu.pid" "$LABDIR/run/serial.sock" "$LABDIR/run/monitor.sock"
    qemu-system-x86_64 \
        -name "$VM_NAME" \
        -enable-kvm -cpu host -smp "$VM_CPUS" -m "$VM_MEMORY_MB" \
        -drive "file=$LABDIR/disk.qcow2,if=virtio,format=qcow2,cache=writeback" \
        -drive "file=$SEED_ISO,media=cdrom,readonly=on,format=raw" \
        -netdev "tap,id=net0,ifname=$TAP,script=no,downscript=no" \
        -device "virtio-net-pci,netdev=net0,mac=$VM_MAC" \
        -object rng-random,filename=/dev/urandom,id=rng0 -device virtio-rng-pci,rng=rng0 \
        -display none -vga none \
        -chardev "socket,id=ser0,path=$LABDIR/run/serial.sock,server=on,wait=off,logfile=$LABDIR/logs/serial.log,logappend=on" \
        -serial chardev:ser0 \
        -monitor "unix:$LABDIR/run/monitor.sock,server=on,wait=off" \
        -pidfile "$LABDIR/run/qemu.pid" \
        -daemonize
    local i
    for ((i = 0; i < 40; i++)); do
        qemu_running_pid >/dev/null && return 0
        sleep 0.25
    done
    die "QEMU failed to start; see $LABDIR/logs/serial.log"
}

wait_ssh() {
    local i
    for ((i = 0; i < 120; i++)); do
        if ssh -i "$SSH_KEY" -p 22 -o BatchMode=yes -o StrictHostKeyChecking=accept-new \
            -o UserKnownHostsFile="$LABDIR/ssh/known_hosts" -o ConnectTimeout=1 \
            "eblocker@$VM_IP" 'true' >/dev/null 2>&1; then
            return 0
        fi
        sleep 1
    done
    return 1
}

cmd_up() {
    require_root
    if qemu_running_pid >/dev/null; then
        echo "Lab VM is already running"
        return 0
    fi
    mkdir -p "$LABDIR" "$EVIDENCE_DIR"
    trap 'echo "upnp-lab: setup failed, tearing down network/VM" >&2; teardown >/dev/null 2>&1 || true' ERR
    if [[ ! -f "$LABDIR/disk.qcow2" ]]; then
        qemu-img create -f qcow2 -b "$BASELINE" -F qcow2 "$LABDIR/disk.qcow2" >/dev/null
        echo "Created overlay $LABDIR/disk.qcow2"
    fi
    # Write the embedded emulator before start_daemons.
    embed_igd
    setup_network
    start_daemons
    start_vm
    trap - ERR
    echo "Lab VM started (pid $(qemu_running_pid))"
    echo "  SSH:  $(basename "$0") ssh   (eblocker@$VM_IP)"
    echo "  HTTP: http://$VM_IP:3000/   HTTPS: https://$VM_IP:3443/"
    echo "  IGD:  http://$ROUTER_IP:$HTTP_PORT/rootDesc.xml (inside $ROUTER_NS)"
    echo "  Logs: $LABDIR/logs/"
    if wait_ssh; then
        echo "SSH is ready"
    else
        echo "SSH not ready after 120s; check $LABDIR/logs/serial.log" >&2
    fi
}

cmd_status() {
    local rc=0 pid
    if pid="$(qemu_running_pid)"; then
        echo "lab VM: running (pid $pid, $VM_IP)"
    else
        echo "lab VM: stopped"
        rc=3
    fi
    if ip link show "$BRIDGE" >/dev/null 2>&1; then
        echo "bridge: $BRIDGE up"
    else
        echo "bridge: $BRIDGE absent"
    fi
    if ip netns list | grep -q "^$ROUTER_NS "; then
        echo "router namespace: $ROUTER_NS present"
    else
        echo "router namespace: $ROUTER_NS absent"
    fi
    if ip netns list | grep -q "^$CLIENT_NS "; then
        echo "client namespace: $CLIENT_NS present (client $CLIENT_IP)"
    else
        echo "client namespace: $CLIENT_NS absent"
    fi
    if pid="$(pid_alive_matching "$LABDIR/run/igd.pid" "$LABDIR/bin/igd.py")"; then
        echo "UPnP IGD: running (pid $pid)"
    else
        echo "UPnP IGD: stopped"
    fi
    if pid="$(pid_alive_matching "$LABDIR/run/dnsmasq.pid" "$LABDIR/conf/dnsmasq.conf")"; then
        echo "dnsmasq: running (pid $pid)"
    else
        echo "dnsmasq: stopped"
    fi
    return "$rc"
}

cmd_ssh() {
    [[ -r "$SSH_KEY" ]] || die "SSH private key not readable: $SSH_KEY"
    ssh_opts
    exec ssh "${SSH_OPTS[@]}" "eblocker@$VM_IP" "$@"
}

cmd_igd() {
    local path="${1:-/_lab/state}" body="${2:-}" method="GET"
    case "$path" in
        /_lab/mode*|/_lab/preset*|/_lab/delete*|/_lab/clear*) method="POST" ;;
    esac
    if [[ -n "$body" ]]; then
        ip netns exec "$ROUTER_NS" curl -fsS -X "$method" -H 'Content-Type: application/json' --data "$body" "http://$ROUTER_IP:$HTTP_PORT$path"
    elif [[ "$method" == "POST" ]]; then
        ip netns exec "$ROUTER_NS" curl -fsS -X POST "http://$ROUTER_IP:$HTTP_PORT$path"
    else
        ip netns exec "$ROUTER_NS" curl -fsS "http://$ROUTER_IP:$HTTP_PORT$path"
    fi
    echo
}

embed_igd() {
    mkdir -p "$LABDIR/bin"
    cat > "$LABDIR/bin/igd.py" <<'PY'
#!/usr/bin/env python3
"""Lightweight UPnP IGD emulator for the eBlocker router-UPnP lab.

Implements SSDP discovery, device/service descriptors and the SOAP actions of
WANIPConnection:1 and WANCommonInterfaceConfig:1. Every SSDP datagram and SOAP
call is logged as JSON lines; a small /_lab control API lets the test script
inspect state, preset mappings, or simulate IGD faults.
"""

import argparse
import email.utils
import http.server
import json
import os
import socket
import struct
import sys
import threading
import time
import urllib.parse
import xml.etree.ElementTree as ET
from datetime import datetime, timezone

SERVER = "Debian/12 UPnP/1.1 eBlockerLabIGD/1.0"
SSDP_ADDR = "239.255.255.250"
SSDP_PORT = 1900
EXTERNAL_IP = "198.51.100.10"

ERRORS = {
    401: "Invalid Action",
    402: "Invalid Args",
    501: "Action Failed",
    713: "SpecifiedArrayIndexInvalid",
    714: "NoSuchEntryInArray",
    718: "ConflictInMappingEntry",
}

STATE = None


def utcnow():
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.%f")[:-3] + "Z"


class LabState:
    def __init__(self, log_path, text_path):
        self.lock = threading.RLock()
        self.mode = "normal"
        self.reject_code = 501
        self.mappings = {}
        self.counters = {}
        self.log_path = log_path
        self.text_path = text_path
        os.makedirs(os.path.dirname(log_path), exist_ok=True)
        os.makedirs(os.path.dirname(text_path), exist_ok=True)
        self.log_fh = open(log_path, "a", buffering=1, encoding="utf-8")
        self.text_fh = open(text_path, "a", buffering=1, encoding="utf-8")

    def log(self, event, **fields):
        rec = {"ts": utcnow(), "event": event}
        rec.update(fields)
        line = json.dumps(rec, sort_keys=True)
        with self.lock:
            self.log_fh.write(line + "\n")
            self.text_fh.write(f"{rec['ts']} {event} {json.dumps(fields, sort_keys=True)}\n")

    def count(self, name):
        with self.lock:
            self.counters[name] = self.counters.get(name, 0) + 1

    def snapshot(self):
        with self.lock:
            return {
                "mode": self.mode,
                "rejectCode": self.reject_code,
                "mappings": list(self.mappings.values()),
                "counters": dict(self.counters),
            }


def mapping_key(remote_host, external_port, protocol):
    return (remote_host or "", int(external_port), (protocol or "").upper())


def mapping_dict(m):
    return {
        "remoteHost": m["remoteHost"],
        "externalPort": m["externalPort"],
        "protocol": m["protocol"],
        "internalPort": m["internalPort"],
        "internalClient": m["internalClient"],
        "enabled": bool(m["enabled"]),
        "description": m["description"],
        "leaseDuration": m["leaseDuration"],
    }


def desc_xml(base):
    return f"""<?xml version="1.0"?>
<root xmlns="urn:schemas-upnp-org:device-1-0">
  <specVersion><major>1</major><minor>0</minor></specVersion>
  <URLBase>{base}/</URLBase>
  <device>
    <deviceType>urn:schemas-upnp-org:device:InternetGatewayDevice:1</deviceType>
    <friendlyName>eBlocker Lab UPnP IGD</friendlyName>
    <manufacturer>eBlocker Lab</manufacturer>
    <manufacturerURL>https://eblocker.org/</manufacturerURL>
    <modelDescription>Emulated UPnP IGD for verification</modelDescription>
    <modelName>LabIGD</modelName>
    <modelNumber>1</modelNumber>
    <modelURL>https://eblocker.org/</modelURL>
    <serialNumber>0001</serialNumber>
    <UDN>{STATE.udn}</UDN>
    <deviceList>
      <device>
        <deviceType>urn:schemas-upnp-org:device:WANDevice:1</deviceType>
        <friendlyName>WANDevice</friendlyName>
        <manufacturer>eBlocker Lab</manufacturer>
        <manufacturerURL>https://eblocker.org/</manufacturerURL>
        <modelDescription>WAN Device</modelDescription>
        <modelName>WANDevice</modelName>
        <modelNumber>1</modelNumber>
        <modelURL>https://eblocker.org/</modelURL>
        <UDN>{STATE.udn[:-1]}2</UDN>
        <serviceList>
          <service>
            <serviceType>urn:schemas-upnp-org:service:WANCommonInterfaceConfig:1</serviceType>
            <serviceId>urn:upnp-org:serviceId:WANCommonIFC1</serviceId>
            <SCPDURL>/WANCommonInterfaceConfig.xml</SCPDURL>
            <controlURL>/ctl/WANCommonIFC</controlURL>
            <eventSubURL>/evt/WANCommonIFC</eventSubURL>
          </service>
        </serviceList>
        <deviceList>
          <device>
            <deviceType>urn:schemas-upnp-org:device:WANConnectionDevice:1</deviceType>
            <friendlyName>WANConnectionDevice</friendlyName>
            <manufacturer>eBlocker Lab</manufacturer>
            <manufacturerURL>https://eblocker.org/</manufacturerURL>
            <modelDescription>WAN Connection Device</modelDescription>
            <modelName>WANConnectionDevice</modelName>
            <modelNumber>1</modelNumber>
            <modelURL>https://eblocker.org/</modelURL>
            <UDN>{STATE.udn[:-1]}3</UDN>
            <serviceList>
              <service>
                <serviceType>urn:schemas-upnp-org:service:WANIPConnection:1</serviceType>
                <serviceId>urn:upnp-org:serviceId:WANIPConn1</serviceId>
                <SCPDURL>/WANIPConnection.xml</SCPDURL>
                <controlURL>/ctl/IPConn</controlURL>
                <eventSubURL>/evt/IPConn</eventSubURL>
              </service>
            </serviceList>
          </device>
        </deviceList>
      </device>
    </deviceList>
  </device>
</root>
"""


def scpd_wanip():
    return """<?xml version="1.0"?>
<scpd xmlns="urn:schemas-upnp-org:service-1-0">
  <specVersion><major>1</major><minor>0</minor></specVersion>
  <actionList>
    <action><name>AddPortMapping</name><argumentList>
      <argument><name>NewRemoteHost</name><direction>in</direction><relatedStateVariable>RemoteHost</relatedStateVariable></argument>
      <argument><name>NewExternalPort</name><direction>in</direction><relatedStateVariable>ExternalPort</relatedStateVariable></argument>
      <argument><name>NewProtocol</name><direction>in</direction><relatedStateVariable>PortMappingProtocol</relatedStateVariable></argument>
      <argument><name>NewInternalPort</name><direction>in</direction><relatedStateVariable>InternalPort</relatedStateVariable></argument>
      <argument><name>NewInternalClient</name><direction>in</direction><relatedStateVariable>InternalClient</relatedStateVariable></argument>
      <argument><name>NewEnabled</name><direction>in</direction><relatedStateVariable>PortMappingEnabled</relatedStateVariable></argument>
      <argument><name>NewPortMappingDescription</name><direction>in</direction><relatedStateVariable>PortMappingDescription</relatedStateVariable></argument>
      <argument><name>NewLeaseDuration</name><direction>in</direction><relatedStateVariable>PortMappingLeaseDuration</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>DeletePortMapping</name><argumentList>
      <argument><name>NewRemoteHost</name><direction>in</direction><relatedStateVariable>RemoteHost</relatedStateVariable></argument>
      <argument><name>NewExternalPort</name><direction>in</direction><relatedStateVariable>ExternalPort</relatedStateVariable></argument>
      <argument><name>NewProtocol</name><direction>in</direction><relatedStateVariable>PortMappingProtocol</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetExternalIPAddress</name><argumentList>
      <argument><name>NewExternalIPAddress</name><direction>out</direction><relatedStateVariable>ExternalIPAddress</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetGenericPortMappingEntry</name><argumentList>
      <argument><name>NewPortMappingIndex</name><direction>in</direction><relatedStateVariable>PortMappingNumberOfEntries</relatedStateVariable></argument>
      <argument><name>NewRemoteHost</name><direction>out</direction><relatedStateVariable>RemoteHost</relatedStateVariable></argument>
      <argument><name>NewExternalPort</name><direction>out</direction><relatedStateVariable>ExternalPort</relatedStateVariable></argument>
      <argument><name>NewProtocol</name><direction>out</direction><relatedStateVariable>PortMappingProtocol</relatedStateVariable></argument>
      <argument><name>NewInternalPort</name><direction>out</direction><relatedStateVariable>InternalPort</relatedStateVariable></argument>
      <argument><name>NewInternalClient</name><direction>out</direction><relatedStateVariable>InternalClient</relatedStateVariable></argument>
      <argument><name>NewEnabled</name><direction>out</direction><relatedStateVariable>PortMappingEnabled</relatedStateVariable></argument>
      <argument><name>NewPortMappingDescription</name><direction>out</direction><relatedStateVariable>PortMappingDescription</relatedStateVariable></argument>
      <argument><name>NewLeaseDuration</name><direction>out</direction><relatedStateVariable>PortMappingLeaseDuration</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetSpecificPortMappingEntry</name><argumentList>
      <argument><name>NewRemoteHost</name><direction>in</direction><relatedStateVariable>RemoteHost</relatedStateVariable></argument>
      <argument><name>NewExternalPort</name><direction>in</direction><relatedStateVariable>ExternalPort</relatedStateVariable></argument>
      <argument><name>NewProtocol</name><direction>in</direction><relatedStateVariable>PortMappingProtocol</relatedStateVariable></argument>
      <argument><name>NewInternalPort</name><direction>out</direction><relatedStateVariable>InternalPort</relatedStateVariable></argument>
      <argument><name>NewInternalClient</name><direction>out</direction><relatedStateVariable>InternalClient</relatedStateVariable></argument>
      <argument><name>NewEnabled</name><direction>out</direction><relatedStateVariable>PortMappingEnabled</relatedStateVariable></argument>
      <argument><name>NewPortMappingDescription</name><direction>out</direction><relatedStateVariable>PortMappingDescription</relatedStateVariable></argument>
      <argument><name>NewLeaseDuration</name><direction>out</direction><relatedStateVariable>PortMappingLeaseDuration</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetStatusInfo</name><argumentList>
      <argument><name>NewConnectionStatus</name><direction>out</direction><relatedStateVariable>ConnectionStatus</relatedStateVariable></argument>
      <argument><name>NewLastConnectionError</name><direction>out</direction><relatedStateVariable>LastConnectionError</relatedStateVariable></argument>
      <argument><name>NewUptime</name><direction>out</direction><relatedStateVariable>Uptime</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetConnectionTypeInfo</name><argumentList>
      <argument><name>NewConnectionType</name><direction>out</direction><relatedStateVariable>ConnectionType</relatedStateVariable></argument>
      <argument><name>NewPossibleConnectionTypes</name><direction>out</direction><relatedStateVariable>PossibleConnectionTypes</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetNATRSIPStatus</name><argumentList>
      <argument><name>NewRSIPAvailable</name><direction>out</direction><relatedStateVariable>RSIPAvailable</relatedStateVariable></argument>
      <argument><name>NewNATEnabled</name><direction>out</direction><relatedStateVariable>NATEnabled</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>ForceTermination</name></action>
    <action><name>RequestConnection</name></action>
  </actionList>
  <serviceStateTable>
    <stateVariable sendEvents="no"><name>RemoteHost</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>ExternalPort</name><dataType>ui2</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>PortMappingProtocol</name><dataType>string</dataType><allowedValueList><allowedValue>TCP</allowedValue><allowedValue>UDP</allowedValue></allowedValueList></stateVariable>
    <stateVariable sendEvents="no"><name>InternalPort</name><dataType>ui2</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>InternalClient</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>PortMappingEnabled</name><dataType>boolean</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>PortMappingDescription</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>PortMappingLeaseDuration</name><dataType>ui4</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>PortMappingNumberOfEntries</name><dataType>ui2</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>ExternalIPAddress</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>ConnectionStatus</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>LastConnectionError</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>Uptime</name><dataType>ui4</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>ConnectionType</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>PossibleConnectionTypes</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>RSIPAvailable</name><dataType>boolean</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>NATEnabled</name><dataType>boolean</dataType></stateVariable>
  </serviceStateTable>
</scpd>
"""


def scpd_wancommon():
    return """<?xml version="1.0"?>
<scpd xmlns="urn:schemas-upnp-org:service-1-0">
  <specVersion><major>1</major><minor>0</minor></specVersion>
  <actionList>
    <action><name>GetCommonLinkProperties</name><argumentList>
      <argument><name>NewWANAccessType</name><direction>out</direction><relatedStateVariable>WANAccessType</relatedStateVariable></argument>
      <argument><name>NewLayer1UpstreamMaxBitRate</name><direction>out</direction><relatedStateVariable>Layer1UpstreamMaxBitRate</relatedStateVariable></argument>
      <argument><name>NewLayer1DownstreamMaxBitRate</name><direction>out</direction><relatedStateVariable>Layer1DownstreamMaxBitRate</relatedStateVariable></argument>
      <argument><name>NewPhysicalLinkStatus</name><direction>out</direction><relatedStateVariable>PhysicalLinkStatus</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetTotalBytesSent</name><argumentList>
      <argument><name>NewTotalBytesSent</name><direction>out</direction><relatedStateVariable>TotalBytesSent</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetTotalBytesReceived</name><argumentList>
      <argument><name>NewTotalBytesReceived</name><direction>out</direction><relatedStateVariable>TotalBytesReceived</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetTotalPacketsSent</name><argumentList>
      <argument><name>NewTotalPacketsSent</name><direction>out</direction><relatedStateVariable>TotalPacketsSent</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetTotalPacketsReceived</name><argumentList>
      <argument><name>NewTotalPacketsReceived</name><direction>out</direction><relatedStateVariable>TotalPacketsReceived</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>GetEnabledForInternet</name><argumentList>
      <argument><name>NewEnabledForInternet</name><direction>out</direction><relatedStateVariable>EnabledForInternet</relatedStateVariable></argument>
    </argumentList></action>
    <action><name>SetEnabledForInternet</name><argumentList>
      <argument><name>NewEnabledForInternet</name><direction>in</direction><relatedStateVariable>EnabledForInternet</relatedStateVariable></argument>
    </argumentList></action>
  </actionList>
  <serviceStateTable>
    <stateVariable sendEvents="no"><name>WANAccessType</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>Layer1UpstreamMaxBitRate</name><dataType>ui4</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>Layer1DownstreamMaxBitRate</name><dataType>ui4</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>PhysicalLinkStatus</name><dataType>string</dataType><allowedValueList><allowedValue>Up</allowedValue><allowedValue>Down</allowedValue><allowedValue>Initializing</allowedValue><allowedValue>Unavailable</allowedValue></allowedValueList></stateVariable>
    <stateVariable sendEvents="no"><name>TotalBytesSent</name><dataType>ui4</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>TotalBytesReceived</name><dataType>ui4</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>TotalPacketsSent</name><dataType>ui4</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>TotalPacketsReceived</name><dataType>ui4</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>EnabledForInternet</name><dataType>boolean</dataType></stateVariable>
  </serviceStateTable>
</scpd>
"""


class SoapError(Exception):
    def __init__(self, code):
        super().__init__(ERRORS.get(code, "Error"))
        self.code = code
        self.description = ERRORS.get(code, "Error")


def local_name(tag):
    return tag.rsplit("}", 1)[-1]


def soap_response(service_type, action, out_args=None):
    args = ""
    for name, value in (out_args or {}).items():
        args += f"<{name}>{xml_escape(value)}</{name}>"
    return (
        '<?xml version="1.0"?>'
        '<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" '
        's:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">'
        f'<s:Body><u:{action}Response xmlns:u="{service_type}">{args}'
        f"</u:{action}Response></s:Body></s:Envelope>"
    )


def soap_fault(code, description):
    return (
        '<?xml version="1.0"?>'
        '<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" '
        's:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">'
        "<s:Body><s:Fault><faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring>"
        '<detail><UPnPError xmlns="urn:schemas-upnp-org:control-1-0">'
        f"<errorCode>{code}</errorCode><errorDescription>{xml_escape(description)}</errorDescription>"
        "</UPnPError></detail></s:Fault></s:Body></s:Envelope>"
    )


def xml_escape(value):
    s = "" if value is None else str(value)
    return (s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace('"', "&quot;").replace("'", "&apos;"))


def parse_bool(value):
    return str(value).strip().lower() in ("1", "true", "yes", "on")


def parse_soap_action(header, body):
    action = None
    service_type = None
    if header:
        raw = header.strip().strip('"')
        if "#" in raw:
            service_type, action = raw.split("#", 1)
        else:
            action = raw
    if body:
        try:
            root = ET.fromstring(body)
        except ET.ParseError:
            root = None
        if root is not None:
            body_el = None
            for child in root:
                if local_name(child.tag) == "Body":
                    body_el = child
                    break
            if body_el is not None:
                action_el = None
                for child in body_el:
                    if local_name(child.tag) != "Fault":
                        action_el = child
                        break
                if action_el is not None:
                    if action is None:
                        action = local_name(action_el.tag)
                    args = {}
                    for child in action_el:
                        args[local_name(child.tag)] = (child.text or "").strip()
                    return action, service_type, args
                fault = body_el.find("{*}Fault")
                if fault is not None:
                    return "Fault", service_type, {}
    return action, service_type, {}


def dispatch_wanip(action, args):
    st = STATE
    if action == "AddPortMapping":
        remote_host = args.get("NewRemoteHost", "")
        ext_port = int(args.get("NewExternalPort", "0") or 0)
        protocol = args.get("NewProtocol", "").upper()
        int_port = int(args.get("NewInternalPort", "0") or 0)
        internal_client = args.get("NewInternalClient", "")
        enabled = parse_bool(args.get("NewEnabled", "1"))
        description = args.get("NewPortMappingDescription", "")
        lease = int(args.get("NewLeaseDuration", "0") or 0)
        if st.mode == "reject-add":
            raise SoapError(st.reject_code)
        if st.mode == "conflict-add" or protocol not in ("TCP", "UDP") or not (1 <= ext_port <= 65535) or not (1 <= int_port <= 65535):
            raise SoapError(718 if st.mode == "conflict-add" else 402)
        key = mapping_key(remote_host, ext_port, protocol)
        with st.lock:
            existing = st.mappings.get(key)
            if existing and (existing["internalClient"] != internal_client or existing["internalPort"] != int_port):
                raise SoapError(718)
            st.mappings[key] = {
                "remoteHost": remote_host or "",
                "externalPort": ext_port,
                "protocol": protocol,
                "internalPort": int_port,
                "internalClient": internal_client,
                "enabled": enabled,
                "description": description,
                "leaseDuration": lease,
            }
        return None
    if action == "DeletePortMapping":
        remote_host = args.get("NewRemoteHost", "")
        ext_port = int(args.get("NewExternalPort", "0") or 0)
        protocol = args.get("NewProtocol", "").upper()
        if st.mode == "reject-delete":
            raise SoapError(st.reject_code)
        key = mapping_key(remote_host, ext_port, protocol)
        with st.lock:
            if key not in st.mappings:
                raise SoapError(714)
            del st.mappings[key]
        return None
    if action == "GetGenericPortMappingEntry":
        index = int(args.get("NewPortMappingIndex", "0") or 0)
        with st.lock:
            values = [mapping_dict(m) for m in st.mappings.values()]
        if index < 0 or index >= len(values):
            raise SoapError(713)
        m = values[index]
        return {
            "NewRemoteHost": m["remoteHost"],
            "NewExternalPort": str(m["externalPort"]),
            "NewProtocol": m["protocol"],
            "NewInternalPort": str(m["internalPort"]),
            "NewInternalClient": m["internalClient"],
            "NewEnabled": "1" if m["enabled"] else "0",
            "NewPortMappingDescription": m["description"],
            "NewLeaseDuration": str(m["leaseDuration"]),
        }
    if action == "GetSpecificPortMappingEntry":
        key = mapping_key(args.get("NewRemoteHost", ""), args.get("NewExternalPort", "0"),
                          args.get("NewProtocol", ""))
        with st.lock:
            m = st.mappings.get(key)
            if not m:
                raise SoapError(714)
            m = mapping_dict(m)
        return {
            "NewInternalPort": str(m["internalPort"]),
            "NewInternalClient": m["internalClient"],
            "NewEnabled": "1" if m["enabled"] else "0",
            "NewPortMappingDescription": m["description"],
            "NewLeaseDuration": str(m["leaseDuration"]),
        }
    if action == "GetExternalIPAddress":
        return {"NewExternalIPAddress": EXTERNAL_IP}
    if action == "GetStatusInfo":
        return {"NewConnectionStatus": "Connected", "NewLastConnectionError": "ERROR_NONE", "NewUptime": "12345"}
    if action == "GetConnectionTypeInfo":
        return {"NewConnectionType": "IP_Routed", "NewPossibleConnectionTypes": "IP_Routed"}
    if action == "GetNATRSIPStatus":
        return {"NewRSIPAvailable": "0", "NewNATEnabled": "1"}
    if action in ("ForceTermination", "RequestConnection"):
        return None
    raise SoapError(401)


def dispatch_wancommon(action, args):
    if action == "GetCommonLinkProperties":
        return {
            "NewWANAccessType": "Ethernet",
            "NewLayer1UpstreamMaxBitRate": "100000000",
            "NewLayer1DownstreamMaxBitRate": "1000000000",
            "NewPhysicalLinkStatus": "Up",
        }
    if action == "GetTotalBytesSent":
        return {"NewTotalBytesSent": "0"}
    if action == "GetTotalBytesReceived":
        return {"NewTotalBytesReceived": "0"}
    if action == "GetTotalPacketsSent":
        return {"NewTotalPacketsSent": "0"}
    if action == "GetTotalPacketsReceived":
        return {"NewTotalPacketsReceived": "0"}
    if action == "GetEnabledForInternet":
        return {"NewEnabledForInternet": "1"}
    if action == "SetEnabledForInternet":
        return None
    raise SoapError(401)


class Handler(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version = "eBlockerLabIGD/1.0"
    sys_version = ""

    def log_message(self, fmt, *args):
        pass

    def _send(self, code, content_type, body, extra_headers=None):
        data = body.encode("utf-8")
        self.send_response(code)
        self.send_header("Server", SERVER)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("EXT", "")
        for k, v in (extra_headers or {}).items():
            self.send_header(k, v)
        self.end_headers()
        if data:
            self.wfile.write(data)

    def do_GET(self):
        STATE.log("http", method="GET", path=self.path, peer=self.client_address[0])
        parsed = urllib.parse.urlparse(self.path)
        path = parsed.path
        base = f"http://{STATE.listen}:{STATE.port}"
        if path == "/rootDesc.xml":
            self._send(200, 'text/xml; charset="utf-8"', desc_xml(base))
        elif path == "/WANIPConnection.xml":
            self._send(200, 'text/xml; charset="utf-8"', scpd_wanip())
        elif path == "/WANCommonInterfaceConfig.xml":
            self._send(200, 'text/xml; charset="utf-8"', scpd_wancommon())
        elif path == "/_lab/state":
            self._send_control(200, STATE.snapshot())
        else:
            self._send(404, "text/plain; charset=utf-8", "not found\n")

    def _send_control(self, code, obj):
        self._send(code, "application/json", json.dumps(obj, sort_keys=True) + "\n")

    def do_HEAD(self):
        STATE.log("http", method="HEAD", path=self.path, peer=self.client_address[0])
        parsed = urllib.parse.urlparse(self.path)
        base = f"http://{STATE.listen}:{STATE.port}"
        paths = {
            "/rootDesc.xml": desc_xml(base),
            "/WANIPConnection.xml": scpd_wanip(),
            "/WANCommonInterfaceConfig.xml": scpd_wancommon(),
        }
        if parsed.path in paths:
            data = paths[parsed.path].encode("utf-8")
            self.send_response(200)
            self.send_header("Server", SERVER)
            self.send_header("Content-Type", 'text/xml; charset="utf-8"')
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
        else:
            self.send_response(404)
            self.send_header("Content-Length", "0")
            self.end_headers()

    def do_SUBSCRIBE(self):
        STATE.log("http", method="SUBSCRIBE", path=self.path, peer=self.client_address[0],
                  callback=self.headers.get("CALLBACK"), nt=self.headers.get("NT"))
        sid = f"uuid:eb0c1ab0-0000-4000-8000-{int(time.time()) % 1000000000:09d}"
        self._send(200, "text/plain; charset=utf-8", "", {
            "SID": sid,
            "TIMEOUT": "Second-1800",
        })

    def do_UNSUBSCRIBE(self):
        STATE.log("http", method="UNSUBSCRIBE", path=self.path, peer=self.client_address[0])
        self._send(200, "text/plain; charset=utf-8", "")

    def do_NOTIFY(self):
        STATE.log("http", method="NOTIFY", path=self.path, peer=self.client_address[0])
        self._send(200, "text/plain; charset=utf-8", "")

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0") or 0)
        body = self.rfile.read(length).decode("utf-8", "replace") if length else ""
        parsed = urllib.parse.urlparse(self.path)
        path = parsed.path
        peer = self.client_address[0]
        if path.startswith("/_lab/"):
            self.handle_control(path, parsed.query, body, peer)
            return
        soap_header = self.headers.get("SOAPACTION", "")
        action, service_type, args = parse_soap_action(soap_header, body)
        STATE.log("http", method="POST", path=path, peer=peer, action=action,
                  service=service_type, soapaction=soap_header)
        if path == "/ctl/IPConn":
            default_service = "urn:schemas-upnp-org:service:WANIPConnection:1"
            dispatcher = dispatch_wanip
        elif path == "/ctl/WANCommonIFC":
            default_service = "urn:schemas-upnp-org:service:WANCommonInterfaceConfig:1"
            dispatcher = dispatch_wancommon
        else:
            self._send(404, "text/plain; charset=utf-8", "not found\n")
            return
        if service_type is None:
            service_type = default_service
        STATE.count(f"soap:{action}")
        try:
            out_args = dispatcher(action, args)
            STATE.log("soap", action=action, service=service_type, args=args, result="ok",
                      outputs=out_args or {})
            payload = soap_response(service_type, action, out_args)
            self._send(200, 'text/xml; charset="utf-8"', payload, {"EXT": ""})
        except SoapError as e:
            STATE.count(f"soap_error:{action}:{e.code}")
            STATE.log("soap", action=action, service=service_type, args=args, result="error",
                      errorCode=e.code, errorDescription=e.description)
            payload = soap_fault(e.code, e.description)
            self._send(500, 'text/xml; charset="utf-8"', payload)
        except Exception as e:
            STATE.log("soap", action=action, service=service_type, args=args, result="exception",
                      error=repr(e))
            payload = soap_fault(501, "Action Failed")
            self._send(500, 'text/xml; charset="utf-8"', payload)

    def handle_control(self, path, query, body, peer):
        st = STATE
        if path == "/_lab/mode":
            q = urllib.parse.parse_qs(query)
            data = {}
            if body.strip():
                try:
                    data = json.loads(body)
                except json.JSONDecodeError:
                    data = {}
            mode = (q.get("mode") or [data.get("mode")])[0]
            code = (q.get("code") or [data.get("code")])[0]
            with st.lock:
                if mode:
                    st.mode = str(mode)
                    if code:
                        st.reject_code = int(code)
                    else:
                        st.reject_code = 718 if st.mode == "conflict-add" else 501
            st.log("control", path=path, peer=peer, mode=st.mode, rejectCode=st.reject_code)
            self._send_control(200, st.snapshot())
            return
        if path == "/_lab/preset":
            q = urllib.parse.parse_qs(query)
            data = {}
            if body.strip():
                try:
                    data = json.loads(body)
                except json.JSONDecodeError:
                    data = {}
            def pick(name, default):
                return (q.get(name) or [data.get(name, default)])[0]
            try:
                ext_port = int(pick("port", "1194"))
                proto = str(pick("protocol", "UDP")).upper()
                int_port = int(pick("internalPort", str(ext_port)))
                remote_host = str(pick("remoteHost", ""))
                m = {
                    "remoteHost": remote_host,
                    "externalPort": ext_port,
                    "protocol": proto,
                    "internalPort": int_port,
                    "internalClient": str(pick("internalClient", "192.168.77.99")),
                    "enabled": parse_bool(pick("enabled", "1")),
                    "description": str(pick("description", "preset")),
                    "leaseDuration": int(pick("lease", "0")),
                }
                with st.lock:
                    st.mappings[mapping_key(remote_host, ext_port, proto)] = m
                st.log("control", path=path, peer=peer, mapping=mapping_dict(m))
                self._send_control(200, st.snapshot())
            except Exception as e:
                self._send_control(400, {"error": str(e)})
            return
        if path == "/_lab/delete":
            q = urllib.parse.parse_qs(query)
            remote_host = (q.get("remoteHost") or [""])[0]
            ext_port = (q.get("port") or ["1194"])[0]
            proto = (q.get("protocol") or ["UDP"])[0].upper()
            with st.lock:
                existed = st.mappings.pop(mapping_key(remote_host, ext_port, proto), None) is not None
            st.log("control", path=path, peer=peer, deleted=existed, port=ext_port, protocol=proto)
            self._send_control(200, st.snapshot())
            return
        if path == "/_lab/clear":
            with st.lock:
                st.mode = "normal"
                st.reject_code = 501
                st.mappings.clear()
            st.log("control", path=path, peer=peer, cleared=True)
            self._send_control(200, st.snapshot())
            return
        self._send_control(404, {"error": "unknown control path"})


def ssdp_response(location, st, usn, date):
    return (
        "HTTP/1.1 200 OK\r\n"
        "CACHE-CONTROL: max-age=1800\r\n"
        f"DATE: {date}\r\n"
        "EXT:\r\n"
        f"LOCATION: {location}\r\n"
        f"SERVER: {SERVER}\r\n"
        f"ST: {st}\r\n"
        f"USN: {usn}\r\n"
        "BOOTID.UPNP.ORG: 1\r\n"
        "CONFIGID.UPNP.ORG: 1\r\n"
        "Content-Length: 0\r\n"
        "\r\n"
    )


def ssdp_loop(listen, ifname, port, udn):
    location = f"http://{listen}:{port}/rootDesc.xml"
    ifindex = socket.if_nametoindex(ifname)
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM, socket.IPPROTO_UDP)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    sock.bind(("", SSDP_PORT))
    mreqn = struct.pack("4s4si", socket.inet_aton(SSDP_ADDR), socket.inet_aton(listen), ifindex)
    sock.setsockopt(socket.IPPROTO_IP, socket.IP_ADD_MEMBERSHIP, mreqn)
    sock.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_IF, mreqn)
    sock.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_TTL, 2)
    sock.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_LOOP, 0)
    STATE.log("ssdp", phase="bind", listen=listen, ifname=ifname, ifindex=ifindex, port=SSDP_PORT)

    def send_alive():
        date = email.utils.formatdate(usegmt=True)
        targets = [
            ("upnp:rootdevice", f"{udn}::upnp:rootdevice"),
            ("urn:schemas-upnp-org:device:InternetGatewayDevice:1",
             f"{udn}::urn:schemas-upnp-org:device:InternetGatewayDevice:1"),
            (udn, udn),
        ]
        for _ in range(2):
            for nt, usn in targets:
                msg = (
                    "NOTIFY * HTTP/1.1\r\n"
                    "HOST: 239.255.255.250:1900\r\n"
                    "CACHE-CONTROL: max-age=1800\r\n"
                    f"LOCATION: {location}\r\n"
                    f"NT: {nt}\r\n"
                    "NTS: ssdp:alive\r\n"
                    f"SERVER: {SERVER}\r\n"
                    f"USN: {usn}\r\n"
                    "BOOTID.UPNP.ORG: 1\r\n"
                    "CONFIGID.UPNP.ORG: 1\r\n"
                    "\r\n"
                )
                try:
                    sock.sendto(msg.encode("utf-8"), (SSDP_ADDR, SSDP_PORT))
                except OSError as e:
                    STATE.log("ssdp", phase="notify-error", error=repr(e))
            time.sleep(0.1)
        STATE.log("ssdp", phase="notify-alive", ip=listen)

    send_alive()

    while True:
        try:
            data, addr = sock.recvfrom(65535)
        except OSError as e:
            STATE.log("ssdp", phase="recv-error", error=repr(e))
            time.sleep(1)
            continue
        text = data.decode("utf-8", "replace")
        if not text.startswith("M-SEARCH"):
            continue
        headers = {}
        for line in text.split("\r\n")[1:]:
            if ":" in line:
                k, v = line.split(":", 1)
                headers[k.strip().lower()] = v.strip()
        st = headers.get("st", "")
        if STATE.mode == "ssdp-off":
            STATE.log("ssdp", phase="m-search", peer=f"{addr[0]}:{addr[1]}", st=st, ignored="ssdp-off")
            continue
        STATE.log("ssdp", phase="m-search", peer=f"{addr[0]}:{addr[1]}", st=st,
                  man=headers.get("man", ""), mx=headers.get("mx", ""))
        targets = []
        if st in ("ssdp:all", "upnp:rootdevice"):
            targets.append(("upnp:rootdevice", f"{udn}::upnp:rootdevice"))
        if st in ("ssdp:all", "urn:schemas-upnp-org:device:InternetGatewayDevice:1"):
            targets.append(("urn:schemas-upnp-org:device:InternetGatewayDevice:1",
                            f"{udn}::urn:schemas-upnp-org:device:InternetGatewayDevice:1"))
        if st == "ssdp:all":
            targets.append((udn, udn))
        elif st == udn:
            targets.append((udn, udn))
        if not targets:
            STATE.log("ssdp", phase="ignore", peer=f"{addr[0]}:{addr[1]}", st=st)
            continue
        date = email.utils.formatdate(usegmt=True)
        for tst, usn in targets:
            msg = ssdp_response(location, tst, usn, date)
            try:
                sock.sendto(msg.encode("utf-8"), addr)
                STATE.log("ssdp", phase="response", to=f"{addr[0]}:{addr[1]}", st=tst, usn=usn,
                          location=location)
            except OSError as e:
                STATE.log("ssdp", phase="send-error", to=f"{addr[0]}:{addr[1]}", error=repr(e))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--listen", required=True)
    parser.add_argument("--http-port", type=int, default=5000)
    parser.add_argument("--ifname", required=True)
    parser.add_argument("--udn", required=True)
    parser.add_argument("--log", required=True)
    parser.add_argument("--log-text", required=True)
    args = parser.parse_args()

    global STATE
    STATE = LabState(args.log, args.log_text)
    STATE.listen = args.listen
    STATE.port = args.http_port
    STATE.udn = args.udn
    STATE.log("start", listen=args.listen, httpPort=args.http_port, ifname=args.ifname, udn=args.udn)

    ssdp_thread = threading.Thread(target=ssdp_loop, args=(args.listen, args.ifname, args.http_port, args.udn),
                                   daemon=True)
    ssdp_thread.start()
    server = http.server.ThreadingHTTPServer((args.listen, args.http_port), Handler)
    STATE.log("http-listening", address=f"{args.listen}:{args.http_port}")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        STATE.log("stop")


if __name__ == "__main__":
    main()
PY
    chmod +x "$LABDIR/bin/igd.py"
}

case "${1:-help}" in
    up)
        shift
        cmd_up "$@"
        ;;
    stop)
        shift
        require_root
        cmd_stop "$@"
        ;;
    cleanup)
        shift
        require_root
        cmd_cleanup "$@"
        ;;
    status)
        shift
        cmd_status "$@"
        ;;
    ssh)
        shift
        cmd_ssh "$@"
        ;;
    igd)
        shift
        cmd_igd "$@"
        ;;
    help|-h|--help)
        usage
        ;;
    *)
        usage >&2
        exit 2
        ;;
esac
