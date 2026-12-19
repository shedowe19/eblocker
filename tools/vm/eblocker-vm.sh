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
# Control helper for the local eBlocker verification VM (QEMU/KVM).
#
# The VM, its disk, cloud-init seed and SSH key live outside the repository
# (default: /var/lib/eblocker-vm). This script stores no secrets; it reads the
# SSH private key from EBLOCKER_VM_SSH_KEY at runtime. All defaults can be
# overridden through EBLOCKER_VM_* environment variables (see usage).
#
# Usage: tools/vm/eblocker-vm.sh {start|stop|restart|status|ssh|console|help}

set -euo pipefail

VM_DIR="${EBLOCKER_VM_DIR:-/var/lib/eblocker-vm}"
VM_NAME="${EBLOCKER_VM_NAME:-eblocker-vm}"
VM_DISK="${EBLOCKER_VM_DISK:-$VM_DIR/disks/eblocker-vm.qcow2}"
VM_SEED_ISO="${EBLOCKER_VM_SEED_ISO:-$VM_DIR/images/seed.iso}"
VM_SSH_KEY="${EBLOCKER_VM_SSH_KEY:-$VM_DIR/ssh/eblocker-vm_ed25519}"
VM_SSH_USER="${EBLOCKER_VM_SSH_USER:-eblocker}"
VM_BIND="${EBLOCKER_VM_BIND:-127.0.0.1}"
VM_SSH_PORT="${EBLOCKER_VM_SSH_PORT:-22022}"
VM_HTTP_PORT="${EBLOCKER_VM_HTTP_PORT:-23000}"
VM_HTTPS_PORT="${EBLOCKER_VM_HTTPS_PORT:-23443}"
VM_CPUS="${EBLOCKER_VM_CPUS:-4}"
VM_MEMORY_MB="${EBLOCKER_VM_MEMORY_MB:-4096}"
VM_MAC="${EBLOCKER_VM_MAC:-52:54:00:eb:10:01}"
VM_RUN_DIR="${EBLOCKER_VM_RUN_DIR:-$VM_DIR/run}"
VM_LOG_DIR="${EBLOCKER_VM_LOG_DIR:-$VM_DIR/logs}"
VM_PID_FILE="${EBLOCKER_VM_PID_FILE:-$VM_RUN_DIR/qemu.pid}"
VM_SERIAL_SOCK="${EBLOCKER_VM_SERIAL_SOCK:-$VM_RUN_DIR/serial.sock}"
VM_SERIAL_LOG="${EBLOCKER_VM_SERIAL_LOG:-$VM_LOG_DIR/serial.log}"
VM_MONITOR_SOCK="${EBLOCKER_VM_MONITOR_SOCK:-$VM_RUN_DIR/monitor.sock}"
VM_SSH_KNOWN_HOSTS="${EBLOCKER_VM_SSH_KNOWN_HOSTS:-$VM_DIR/ssh/known_hosts}"
VM_QEMU="${EBLOCKER_VM_QEMU:-qemu-system-x86_64}"
VM_STOP_TIMEOUT="${EBLOCKER_VM_STOP_TIMEOUT:-60}"

usage() {
    cat <<EOF
Usage: $(basename "$0") <command> [args...]

Commands:
  start              Start the VM headless in the background (QEMU/KVM)
  stop               Shut the VM down gracefully, with monitor/signal fallback
  restart            Stop, then start the VM
  status             Show VM state and endpoints (exit 0 running, 3 stopped)
  ssh [command...]   Open an SSH session or run a remote command
  console            Attach to the serial console (exit with Ctrl-])
  help               Show this help

Environment overrides:
  EBLOCKER_VM_DIR            Base directory (default: /var/lib/eblocker-vm)
  EBLOCKER_VM_DISK           qcow2 overlay (default: \$EBLOCKER_VM_DIR/disks/eblocker-vm.qcow2)
  EBLOCKER_VM_SEED_ISO       cloud-init NoCloud seed ISO (default: \$EBLOCKER_VM_DIR/images/seed.iso)
  EBLOCKER_VM_SSH_KEY        SSH private key (default: \$EBLOCKER_VM_DIR/ssh/eblocker-vm_ed25519)
  EBLOCKER_VM_SSH_USER       SSH user (default: eblocker)
  EBLOCKER_VM_BIND           Host bind address for forwarded ports (default: 127.0.0.1)
  EBLOCKER_VM_SSH_PORT       Host SSH port (default: 22022)
  EBLOCKER_VM_HTTP_PORT      Host HTTP port -> guest 3000 (default: 23000)
  EBLOCKER_VM_HTTPS_PORT     Host HTTPS port -> guest 3443 (default: 23443)
  EBLOCKER_VM_CPUS           vCPUs (default: 4)
  EBLOCKER_VM_MEMORY_MB      RAM in MiB (default: 4096)
  EBLOCKER_VM_MAC            Guest MAC address (default: 52:54:00:eb:10:01)
  EBLOCKER_VM_RUN_DIR        Runtime files (default: \$EBLOCKER_VM_DIR/run)
  EBLOCKER_VM_LOG_DIR        Serial log directory (default: \$EBLOCKER_VM_DIR/logs)
  EBLOCKER_VM_STOP_TIMEOUT   Graceful shutdown timeout in seconds (default: 60)
EOF
}

die() {
    echo "eblocker-vm: $*" >&2
    exit 1
}

running_pid() {
    local pid
    if [[ -r "$VM_PID_FILE" ]]; then
        pid="$(cat "$VM_PID_FILE" 2>/dev/null || true)"
        if [[ "$pid" =~ ^[0-9]+$ ]] && kill -0 "$pid" 2>/dev/null; then
            printf '%s\n' "$pid"
            return 0
        fi
    fi
    return 1
}

ssh_options() {
    SSH_OPTIONS=(
        -i "$VM_SSH_KEY"
        -p "$VM_SSH_PORT"
        -o BatchMode=yes
        -o StrictHostKeyChecking=accept-new
        -o UserKnownHostsFile="$VM_SSH_KNOWN_HOSTS"
        -o ConnectTimeout=5
    )
}

# Send one HMP command to the QEMU monitor socket without waiting for a human.
monitor_command() {
    local command="$1"
    [[ -S "$VM_MONITOR_SOCK" ]] || return 1
    command -v python3 >/dev/null 2>&1 || return 1
    python3 - "$VM_MONITOR_SOCK" "$command" <<'PY'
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

cmd_start() {
    [[ -c /dev/kvm ]] || die "/dev/kvm is not available (KVM acceleration required)"
    [[ -w /dev/kvm ]] || die "/dev/kvm is not writable by $(id -un)"
    command -v "$VM_QEMU" >/dev/null 2>&1 || die "$VM_QEMU not found (install qemu-system-x86)"
    [[ -f "$VM_DISK" ]] || die "VM disk not found: $VM_DISK"
    [[ -f "$VM_SEED_ISO" ]] || die "cloud-init seed ISO not found: $VM_SEED_ISO"

    local pid
    if pid="$(running_pid)"; then
        echo "eblocker-vm is already running (pid $pid)"
        return 0
    fi

    mkdir -p "$VM_RUN_DIR" "$VM_LOG_DIR"
    chmod 700 "$VM_RUN_DIR" 2>/dev/null || true
    rm -f "$VM_PID_FILE" "$VM_SERIAL_SOCK" "$VM_MONITOR_SOCK" "$VM_SERIAL_LOG"

    "$VM_QEMU" \
        -name "$VM_NAME" \
        -enable-kvm -cpu host -smp "$VM_CPUS" -m "$VM_MEMORY_MB" \
        -drive "file=$VM_DISK,if=virtio,format=qcow2,cache=writeback" \
        -drive "file=$VM_SEED_ISO,media=cdrom,readonly=on,format=raw" \
        -netdev "user,id=net0,hostfwd=tcp:${VM_BIND}:${VM_SSH_PORT}-:22,hostfwd=tcp:${VM_BIND}:${VM_HTTP_PORT}-:3000,hostfwd=tcp:${VM_BIND}:${VM_HTTPS_PORT}-:3443" \
        -device "virtio-net-pci,netdev=net0,mac=$VM_MAC" \
        -object rng-random,filename=/dev/urandom,id=rng0 -device virtio-rng-pci,rng=rng0 \
        -display none -vga none \
        -chardev "socket,id=ser0,path=${VM_SERIAL_SOCK},server=on,wait=off,logfile=${VM_SERIAL_LOG},logappend=on" \
        -serial chardev:ser0 \
        -monitor "unix:${VM_MONITOR_SOCK},server=on,wait=off" \
        -pidfile "$VM_PID_FILE" \
        -daemonize

    for _ in 1 2 3 4 5; do
        if pid="$(running_pid)"; then
            echo "eblocker-vm started (pid $pid)"
            echo "  SSH:  $(basename "$0") ssh   (${VM_SSH_USER}@${VM_BIND}:${VM_SSH_PORT})"
            echo "  HTTP: http://${VM_BIND}:${VM_HTTP_PORT}/   HTTPS: https://${VM_BIND}:${VM_HTTPS_PORT}/"
            return 0
        fi
        sleep 1
    done
    die "QEMU exited during startup; see $VM_SERIAL_LOG"
}

wait_for_exit() {
    local pid="$1" seconds="$2" i
    for ((i = 0; i < seconds; i++)); do
        if ! kill -0 "$pid" 2>/dev/null; then
            return 0
        fi
        sleep 1
    done
    return 1
}

cmd_stop() {
    local pid
    if ! pid="$(running_pid)"; then
        rm -f "$VM_PID_FILE"
        echo "eblocker-vm is not running"
        return 0
    fi

    local requested=0
    if [[ -r "$VM_SSH_KEY" ]]; then
        ssh_options
        if ssh "${SSH_OPTIONS[@]}" "${VM_SSH_USER}@${VM_BIND}" 'sudo -n systemctl poweroff' >/dev/null 2>&1; then
            echo "Requested shutdown via SSH (pid $pid)"
            requested=1
        fi
    fi
    if [[ "$requested" -eq 0 ]]; then
        if monitor_command "system_powerdown" 2>/dev/null; then
            echo "Requested ACPI shutdown via QEMU monitor (pid $pid)"
            requested=1
        fi
    fi

    if [[ "$requested" -eq 1 ]] && wait_for_exit "$pid" "$VM_STOP_TIMEOUT"; then
        rm -f "$VM_PID_FILE"
        echo "eblocker-vm stopped"
        return 0
    fi

    if [[ "$requested" -eq 1 ]]; then
        echo "Graceful shutdown timed out after ${VM_STOP_TIMEOUT}s; asking QEMU to quit" >&2
        monitor_command "quit" 2>/dev/null || true
        if wait_for_exit "$pid" 5; then
            rm -f "$VM_PID_FILE"
            echo "eblocker-vm stopped (QEMU quit)"
            return 0
        fi
    fi

    echo "Sending SIGTERM to QEMU (pid $pid)" >&2
    kill -TERM "$pid" 2>/dev/null || true
    if wait_for_exit "$pid" 5; then
        rm -f "$VM_PID_FILE"
        echo "eblocker-vm stopped"
        return 0
    fi
    echo "Sending SIGKILL to QEMU (pid $pid)" >&2
    kill -KILL "$pid" 2>/dev/null || true
    wait_for_exit "$pid" 5 || true
    rm -f "$VM_PID_FILE"
    echo "eblocker-vm stopped (forced)"
}

cmd_status() {
    local pid
    if pid="$(running_pid)"; then
        echo "eblocker-vm: running (pid $pid)"
        echo "  disk:          $VM_DISK"
        echo "  serial socket: $VM_SERIAL_SOCK"
        echo "  serial log:    $VM_SERIAL_LOG"
        echo "  SSH:           ${VM_SSH_USER}@${VM_BIND}:${VM_SSH_PORT}"
        echo "  HTTP:          http://${VM_BIND}:${VM_HTTP_PORT}/"
        echo "  HTTPS:         https://${VM_BIND}:${VM_HTTPS_PORT}/"
        return 0
    fi
    echo "eblocker-vm: stopped"
    echo "  disk: $VM_DISK"
    return 3
}

cmd_ssh() {
    [[ -r "$VM_SSH_KEY" ]] || die "SSH private key not readable: $VM_SSH_KEY"
    ssh_options
    exec ssh "${SSH_OPTIONS[@]}" "${VM_SSH_USER}@${VM_BIND}" "$@"
}

cmd_console() {
    [[ -S "$VM_SERIAL_SOCK" ]] || die "serial socket not found: $VM_SERIAL_SOCK (is the VM running?)"
    command -v socat >/dev/null 2>&1 || die "socat not found (install socat for serial console access)"
    echo "Attaching to $VM_SERIAL_SOCK; press Ctrl-] to exit." >&2
    exec socat '-,raw,echo=0,escape=0x1d' "UNIX-CONNECT:$VM_SERIAL_SOCK"
}

case "${1:-help}" in
    start)
        shift
        cmd_start "$@"
        ;;
    stop)
        shift
        cmd_stop "$@"
        ;;
    restart)
        shift
        cmd_stop "$@"
        cmd_start
        ;;
    status)
        shift
        cmd_status "$@"
        ;;
    ssh)
        shift
        cmd_ssh "$@"
        ;;
    console)
        shift
        cmd_console "$@"
        ;;
    help|-h|--help)
        usage
        ;;
    *)
        usage >&2
        exit 2
        ;;
esac
