#!/usr/bin/env bash
# Create an eBlocker VM on Proxmox from the distributable qcow2 image.
#
# Credentials are never stored here. Use an SSH key for root@proxmox, or export
# SSHPASS (used only via `sshpass -e`, never on the command line).
#
# Required environment:
#   PROXMOX_HOST        Proxmox host/IP (e.g. 10.0.17.253)
#   IMAGE               path to eblocker-vm-<version>-amd64.qcow2
# Optional:
#   PROXMOX_SSH_PORT    default 22 (this environment used 25528)
#   PROXMOX_USER        default root
#   VMID                default 106
#   VM_NAME             default eblocker-vm
#   VM_MEMORY_MB        default 4096
#   VM_CORES            default 2
#   VM_BRIDGE           default intern1
#   VM_MAC              default BC:24:11:EB:4C:01
#   VM_DISK_SIZE        default 9G (qcow2 virtual size; don't shrink)
#
# Static network (10.0.17.90/24, gw 10.0.17.254) is configured separately via
# the eBlocker API after first boot, or via configure-static-network.py.
set -euo pipefail

PROXMOX_HOST="${PROXMOX_HOST:?set PROXMOX_HOST}"
IMAGE="${IMAGE:?set IMAGE to the eblocker-vm-*.qcow2}"
PROXMOX_SSH_PORT="${PROXMOX_SSH_PORT:-22}"
PROXMOX_USER="${PROXMOX_USER:-root}"
VMID="${VMID:-106}"
VM_NAME="${VM_NAME:-eblocker-vm}"
VM_MEMORY_MB="${VM_MEMORY_MB:-4096}"
VM_CORES="${VM_CORES:-2}"
VM_BRIDGE="${VM_BRIDGE:-intern1}"
VM_MAC="${VM_MAC:-BC:24:11:EB:4C:01}"
VM_DISK_SIZE="${VM_DISK_SIZE:-9G}"

[[ -r "$IMAGE" ]] || { echo "image not found: $IMAGE" >&2; exit 1; }
command -v ssh >/dev/null
command -v scp >/dev/null
if [[ -n "${SSHPASS:-}" ]]; then
    command -v sshpass >/dev/null || { echo "sshpass not found" >&2; exit 1; }
    SSH=(sshpass -e ssh -p "$PROXMOX_SSH_PORT" -o StrictHostKeyChecking=accept-new)
    SCP=(sshpass -e scp -P "$PROXMOX_SSH_PORT" -o StrictHostKeyChecking=accept-new)
else
    SSH=(ssh -p "$PROXMOX_SSH_PORT" -o StrictHostKeyChecking=accept-new)
    SCP=(scp -P "$PROXMOX_SSH_PORT" -o StrictHostKeyChecking=accept-new)
fi
remote="${PROXMOX_USER}@${PROXMOX_HOST}"

sha256="$(sha256sum "$IMAGE" | awk '{print $1}')"
remote_img="/tmp/$(basename "$IMAGE")"
echo "[provision] copying $IMAGE -> $remote:$remote_img"
"${SCP[@]}" "$IMAGE" "$remote:$remote_img"
remote_sha="$("${SSH[@]}" "$remote" "sha256sum '$remote_img' | awk '{print \$1}'")"
[[ "$remote_sha" == "$sha256" ]] || { echo "checksum mismatch after upload" >&2; exit 1; }

"${SSH[@]}" "$remote" "bash -s" <<EOF
set -euo pipefail
if qm status "$VMID" >/dev/null 2>&1; then
    echo "VM $VMID already exists" >&2
    exit 1
fi
qm create "$VMID" --name "$VM_NAME" --memory "$VM_MEMORY_MB" --cores "$VM_CORES" \
    --cpu host --ostype l26 --scsihw virtio-scsi-single \
    --net0 "virtio=$VM_MAC,bridge=$VM_BRIDGE" --agent 1 --serial0 socket --vga std --onboot 0
qm importdisk "$VMID" "$remote_img" local --format qcow2
qm set "$VMID" --scsi0 "local:$VMID/vm-$VMID-disk-0.qcow2,discard=on,ssd=1" --boot order=scsi0
rm -f "$remote_img"
qm start "$VMID"
for i in \$(seq 1 60); do
    qm guest cmd "$VMID" ping >/dev/null 2>&1 && break
    sleep 2
done
qm status "$VMID"
qm config "$VMID" | grep -E '^(name|net0|scsi0|memory|cores|agent):'
EOF
echo "[provision] VM $VMID created. Set static network/CA/APT URL with configure-static-network.py and configure-guest-apt-lan.sh."
