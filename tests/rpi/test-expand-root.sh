#!/usr/bin/env bash
#
# Synthetic first-boot functional test for tools/rpi/eblocker-expand-root.
#
# Default: decompress the current 4.6.2 RPi product image (read-only source)
# into a disposable sparse raw image, extend it by 4 GiB, inject the expand
# script/unit from the repository, enable the unit offline in the arm64 chroot
# (qemu-user), then run the installed script from the mounted rootfs with host
# bash against the loop partition (mounted-image test; qemu-user does not
# translate the BLKPG partx ioctl on this host) and verify:
#   - root partition p2 and ext4 grow to the end of the larger disk
#   - p1 and the MBR disk identifier are unchanged (partition entry + content)
#   - a sentinel/pre-existing data is intact
#   - marker exists after run 1
#   - run 2 (marker present) changes nothing and exits 0
#   - run 3 (marker removed, partition already full) is idempotent and exits 0
#   - unit enable/disable roundtrip in the chroot
# Test-environment note: udisks2 is stopped for the duration of the loop test
# and restarted on exit so it cannot auto-mount/remount the test partitions.
#
# Alternatively set TEST_IMAGE to an already prepared larger raw image copy
# (in that case the image is used as-is and not deleted on exit).
# EVIDENCE (default: $WORK/evidence) receives logs/checksums.
# WORK (default: /var/lib/eblocker-vm/tmp/rpi-auto-expand/test-work) must have
# room for the uncompressed image (about 11 GiB).
#
# SPDX-License-Identifier: EUPL-1.2
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="${REPO_DIR:-$(cd "$SCRIPT_DIR/../.." && pwd)}"
SOURCE_XZ="${SOURCE_XZ:-/var/lib/eblocker-vm/images/rpi/eblocker-rpi-4.6.2.20261223222240-arm64.img.xz}"
WORK="${WORK:-/var/lib/eblocker-vm/tmp/rpi-auto-expand/test-work}"
EVIDENCE="${EVIDENCE:-$WORK/evidence}"
EXPAND_SCRIPT="$REPO_DIR/tools/rpi/eblocker-expand-root"
EXPAND_UNIT="$REPO_DIR/tools/rpi/eblocker-expand-root.service"
MOUNT_DIR="$WORK/rootfs"
LOOP=""
MOUNTS=()
OWN_IMAGE=0
UDISKS_STOPPED=0

log() { printf '[test-auto-expand] %s\n' "$*"; }
fail() { printf '[test-auto-expand] ERROR: %s\n' "$*" >&2; exit 1; }

cleanup() {
    local rc=$?
    set +e
    local i
    for ((i = ${#MOUNTS[@]} - 1; i >= 0; i--)); do
        umount "${MOUNTS[$i]}" 2>/dev/null || umount -l "${MOUNTS[$i]}" 2>/dev/null || true
    done
    MOUNTS=()
    if [[ -n "$LOOP" ]] && losetup "$LOOP" >/dev/null 2>&1; then
        losetup -d "$LOOP" 2>/dev/null || true
    fi
    if [[ "$UDISKS_STOPPED" == "1" ]]; then
        systemctl start udisks2 2>/dev/null || true
    fi
    if [[ "$OWN_IMAGE" == "1" && -n "${IMG:-}" && -f "$IMG" ]]; then
        rm -f "$IMG"
    fi
    exit "$rc"
}

run_expand_script() {
    # run_expand_script <logfile> <partition device>
    # Executes the script installed in the mounted image rootfs with host bash
    # and host util-linux/e2fsprogs against the mounted loop partition.
    local logfile="$1"
    local part_dev="$2"
    local -a env_args=(
        PATH=/usr/sbin:/usr/bin:/sbin:/bin HOME=/root LANG=C LC_ALL=C
        EBLOCKER_EXPAND_ROOT_PART_DEV="$part_dev"
        EBLOCKER_EXPAND_ROOT_MARKER="$MOUNT_DIR/var/lib/eblocker/expand-root.done"
    )
    set +e
    /usr/bin/env -i "${env_args[@]}" /bin/bash "$MOUNT_DIR/usr/lib/eblocker/eblocker-expand-root" \
        > "$logfile" 2>&1
    local rc=$?
    set -e
    return "$rc"
}

mkdir -p "$WORK" "$EVIDENCE"
trap cleanup EXIT
rm -rf "$MOUNT_DIR"
mkdir -p "$MOUNT_DIR"

if systemctl is-active --quiet udisks2 2>/dev/null; then
    systemctl stop udisks2
    UDISKS_STOPPED=1
fi

if [[ -n "${TEST_IMAGE:-}" ]]; then
    IMG="$TEST_IMAGE"
    [[ -f "$IMG" ]] || fail "TEST_IMAGE not found: $IMG"
else
    IMG="$WORK/test-rpi-auto-expand.img"
    OWN_IMAGE=1
    log "decompressing read-only source image $SOURCE_XZ to $IMG"
    xz -dc -- "$SOURCE_XZ" > "$IMG"
    truncate -s "+${EXTRA_SIZE:-4G}" "$IMG"
fi
log "test image: $IMG ($(stat -c %s "$IMG") bytes)"
sfdisk -d "$IMG" > "$EVIDENCE/partitions-before.txt"

LOOP="$(losetup -f --show --partscan "$IMG")"
log "attached loop device: $LOOP"
for _ in $(seq 1 50); do
    [[ -b "${LOOP}p1" && -b "${LOOP}p2" ]] && break
    sleep 0.1
done
[[ -b "${LOOP}p1" && -b "${LOOP}p2" ]] || fail "loop partition devices did not appear"
# Udev/udisks may auto-mount the partitions; unmount our loop's mounts.
udevadm settle --timeout=5 2>/dev/null || true
for p in "${LOOP}p1" "${LOOP}p2"; do
    while mnt="$(findmnt -rn -o TARGET -S "$p" 2>/dev/null | head -n 1)" && [[ -n "$mnt" ]]; do
        log "unmounting auto-mount $mnt ($p)"
        umount "$mnt"
    done
done
LOOP_P2="${LOOP}p2"
LOOP_NAME="${LOOP##*/}"

mount "$LOOP_P2" "$MOUNT_DIR"
MOUNTS+=("$MOUNT_DIR")

# Inject the repository script and unit as the build script would.
install -m 0755 "$EXPAND_SCRIPT" "$MOUNT_DIR/usr/lib/eblocker/eblocker-expand-root"
install -m 0644 "$EXPAND_UNIT" "$MOUNT_DIR/etc/systemd/system/eblocker-expand-root.service"
printf 'eblocker-auto-expand-sentinel-4.6.2\n' > "$MOUNT_DIR/root/auto-expand-sentinel.txt"
chmod 0644 "$MOUNT_DIR/root/auto-expand-sentinel.txt"
[[ ! -e "$MOUNT_DIR/var/lib/eblocker/expand-root.done" ]] || fail "marker unexpectedly present before test"
(
    cd "$MOUNT_DIR"
    sha256sum root/auto-expand-sentinel.txt etc/hostname > "$EVIDENCE/sentinel-before.sha256"
)

# Offline systemctl enable/disable roundtrip inside the arm64 chroot.
{
    echo '$ systemctl enable eblocker-expand-root.service'
    chroot "$MOUNT_DIR" /bin/systemctl enable eblocker-expand-root.service
    echo '$ systemctl is-enabled eblocker-expand-root.service'
    chroot "$MOUNT_DIR" /bin/systemctl is-enabled eblocker-expand-root.service
    echo '$ systemctl disable eblocker-expand-root.service'
    chroot "$MOUNT_DIR" /bin/systemctl disable eblocker-expand-root.service
    echo '$ systemctl is-enabled eblocker-expand-root.service'
    chroot "$MOUNT_DIR" /bin/systemctl is-enabled eblocker-expand-root.service 2>&1 || true
    echo '$ systemctl enable eblocker-expand-root.service'
    chroot "$MOUNT_DIR" /bin/systemctl enable eblocker-expand-root.service
    echo '$ systemctl is-enabled eblocker-expand-root.service'
    chroot "$MOUNT_DIR" /bin/systemctl is-enabled eblocker-expand-root.service
} > "$EVIDENCE/systemctl-enable-disable.log" 2>&1
[[ -L "$MOUNT_DIR/etc/systemd/system/multi-user.target.wants/eblocker-expand-root.service" ]] \
    || fail "enable symlink missing after systemctl enable"
grep -q '^enabled$' "$EVIDENCE/systemctl-enable-disable.log" || fail "systemctl is-enabled did not report enabled"
# Use host-side systemd-analyze to validate the unit file if available.
if command -v systemd-analyze >/dev/null 2>&1; then
    systemd-analyze verify --root="$MOUNT_DIR" /etc/systemd/system/eblocker-expand-root.service \
        > "$EVIDENCE/systemd-analyze-verify.log" 2>&1 || true
fi

# Snapshot before first boot.
sfdisk -d "$IMG" > "$EVIDENCE/partitions-before.txt"
dd if="$IMG" bs=1 skip=0 count=446 status=none | sha256sum > "$EVIDENCE/mbr-head-before.sha256"
dd if="$IMG" bs=1 skip=440 count=4 status=none | od -An -tx4 | tr -d ' \n' > "$EVIDENCE/disk-id-before.txt"
echo >> "$EVIDENCE/disk-id-before.txt"
dd if="$IMG" bs=1 skip=446 count=16 status=none | sha256sum > "$EVIDENCE/p1-entry-before.sha256"
dd if="$IMG" bs=512 skip=16384 count=1048576 status=none | sha256sum > "$EVIDENCE/p1-before.sha256"
df -B1 "$MOUNT_DIR" > "$EVIDENCE/df-before.txt"
dumpe2fs -h "$LOOP_P2" > "$EVIDENCE/ext4-before.txt" 2>&1
before_kernel="$(<"/sys/class/block/${LOOP_NAME}p2/size")"

# Run 1: first boot, partition table and filesystem grow.
log "run 1: first-boot expansion (mounted image, installed script via host bash)"
if ! run_expand_script "$EVIDENCE/first-boot-run1.log" "$LOOP_P2"; then
    cat "$EVIDENCE/first-boot-run1.log" >&2 || true
    fail "first-boot run failed"
fi
[[ -f "$MOUNT_DIR/var/lib/eblocker/expand-root.done" ]] || fail "marker missing after first-boot run"
cp "$MOUNT_DIR/var/lib/eblocker/expand-root.done" "$EVIDENCE/marker.txt"

# Verify after run 1.
sfdisk -d "$IMG" > "$EVIDENCE/partitions-after-run1.txt"
dd if="$IMG" bs=1 skip=0 count=446 status=none | sha256sum > "$EVIDENCE/mbr-head-after-run1.sha256"
dd if="$IMG" bs=1 skip=440 count=4 status=none | od -An -tx4 | tr -d ' \n' > "$EVIDENCE/disk-id-after-run1.txt"
echo >> "$EVIDENCE/disk-id-after-run1.txt"
dd if="$IMG" bs=1 skip=446 count=16 status=none | sha256sum > "$EVIDENCE/p1-entry-after-run1.sha256"
dd if="$IMG" bs=512 skip=16384 count=1048576 status=none | sha256sum > "$EVIDENCE/p1-after-run1.sha256"
df -B1 "$MOUNT_DIR" > "$EVIDENCE/df-after-run1.txt"
dumpe2fs -h "$LOOP_P2" > "$EVIDENCE/ext4-after-run1.txt" 2>&1
p2_before="$(sed -n 's/.*2 : start= *[0-9]*, size= *\([0-9]*\),.*/\1/p' "$EVIDENCE/partitions-before.txt")"
p2_after="$(sed -n 's/.*2 : start= *[0-9]*, size= *\([0-9]*\),.*/\1/p' "$EVIDENCE/partitions-after-run1.txt")"
{
    echo "kernel_p2_sectors_before=$before_kernel"
    echo "p2_sectors_before=$p2_before"
    echo "p2_sectors_after_run1=$p2_after"
    echo "kernel_p2_sectors_after_run1=$(<"/sys/class/block/${LOOP_NAME}p2/size")"
} > "$EVIDENCE/sizes-before-after.txt"

# p1/MBR/table assertions.
p1_before="$(sed -n 's/^.*1 : start=/p1 : start=/p' "$EVIDENCE/partitions-before.txt")"
p1_after="$(sed -n 's/^.*1 : start=/p1 : start=/p' "$EVIDENCE/partitions-after-run1.txt")"
[[ "$p1_before" == "$p1_after" ]] || fail "p1 partition entry changed"
grep -q '^label-id: 0x' "$EVIDENCE/partitions-before.txt" || fail "missing MBR label-id before"
grep -q '^label-id: 0x' "$EVIDENCE/partitions-after-run1.txt" || fail "missing MBR label-id after"
cmp -s "$EVIDENCE/mbr-head-before.sha256" "$EVIDENCE/mbr-head-after-run1.sha256" || fail "MBR boot code/disk id/reserved changed"
cmp -s "$EVIDENCE/disk-id-before.txt" "$EVIDENCE/disk-id-after-run1.txt" || fail "MBR disk signature changed"
cmp -s "$EVIDENCE/p1-entry-before.sha256" "$EVIDENCE/p1-entry-after-run1.sha256" || fail "p1 partition table entry changed"
cmp -s "$EVIDENCE/p1-before.sha256" "$EVIDENCE/p1-after-run1.sha256" || fail "p1 content hash changed"
(
    cd "$MOUNT_DIR"
    sha256sum -c "$EVIDENCE/sentinel-before.sha256"
) > "$EVIDENCE/sentinel-check.log"
total_sectors="$(stat -c %s "$IMG")"
total_sectors=$((total_sectors / 512))
p2_start="$(sed -n 's/.*2 : start= *\([0-9]*\),.*/\1/p' "$EVIDENCE/partitions-after-run1.txt")"
[[ "$p2_after" == "$((total_sectors - p2_start))" ]] || fail "p2 did not grow to end of disk ($p2_after != $((total_sectors - p2_start)))"
[[ "$(<"/sys/class/block/${LOOP_NAME}p2/size")" == "$p2_after" ]] || fail "kernel p2 size did not update"
grep -q 'root_partition_sectors='"$p2_after" "$EVIDENCE/marker.txt" || fail "marker does not record the expanded size"
log "run 1 OK: p2 $p2_before -> $p2_after sectors (disk $total_sectors sectors), p1/MBR unchanged"

# Run 2: marker present, must be a no-op and exit 0.
marker_hash_before="$(sha256sum "$MOUNT_DIR/var/lib/eblocker/expand-root.done" | awk '{print $1}')"
log "run 2: marker present (idempotence)"
if ! run_expand_script "$EVIDENCE/first-boot-run2-marker.log" "$LOOP_P2"; then
    cat "$EVIDENCE/first-boot-run2-marker.log" >&2 || true
    fail "second run with marker failed"
fi
grep -q 'marker .* exists; root expansion already completed, nothing to do' "$EVIDENCE/first-boot-run2-marker.log" \
    || fail "second run did not log marker skip"
marker_hash_after="$(sha256sum "$MOUNT_DIR/var/lib/eblocker/expand-root.done" | awk '{print $1}')"
[[ "$marker_hash_before" == "$marker_hash_after" ]] || fail "marker changed during second run"
sfdisk -d "$IMG" > "$EVIDENCE/partitions-after-run2.txt"
cmp -s "$EVIDENCE/partitions-after-run1.txt" "$EVIDENCE/partitions-after-run2.txt" || fail "partition table changed during second run"
df -B1 "$MOUNT_DIR" > "$EVIDENCE/df-after-run2.txt"
cmp -s "$EVIDENCE/df-after-run1.txt" "$EVIDENCE/df-after-run2.txt" || fail "df changed during second run"
(
    cd "$MOUNT_DIR"
    sha256sum -c "$EVIDENCE/sentinel-before.sha256"
) >> "$EVIDENCE/sentinel-check.log"
log "run 2 OK: marker skip, no table/df/data change"

# Run 3: marker removed but partition already full; must exit 0 and re-create marker.
rm -f "$MOUNT_DIR/var/lib/eblocker/expand-root.done"
log "run 3: marker removed, partition already full"
if ! run_expand_script "$EVIDENCE/first-boot-run3-already-full.log" "$LOOP_P2"; then
    cat "$EVIDENCE/first-boot-run3-already-full.log" >&2 || true
    fail "third run (already full) failed"
fi
grep -q 'already extends to the end of' "$EVIDENCE/first-boot-run3-already-full.log" \
    || fail "third run did not detect already-full partition"
grep -q 'Nothing to do!' "$EVIDENCE/first-boot-run3-already-full.log" \
    || fail "third run resize2fs was not a no-op"
[[ -f "$MOUNT_DIR/var/lib/eblocker/expand-root.done" ]] || fail "marker missing after third run"
sfdisk -d "$IMG" > "$EVIDENCE/partitions-after-run3.txt"
cmp -s "$EVIDENCE/partitions-after-run1.txt" "$EVIDENCE/partitions-after-run3.txt" || fail "partition table changed during third run"
df -B1 "$MOUNT_DIR" > "$EVIDENCE/df-after-run3.txt"
(
    cd "$MOUNT_DIR"
    sha256sum -c "$EVIDENCE/sentinel-before.sha256"
) >> "$EVIDENCE/sentinel-check.log"
log "run 3 OK: already-full path idempotent, marker re-created"

# Cleanup rootfs mount, then check filesystems offline.
for ((i = ${#MOUNTS[@]} - 1; i >= 0; i--)); do
    umount "${MOUNTS[$i]}"
done
MOUNTS=()
sync
set +e
e2fsck -f -n "$LOOP_P2" > "$EVIDENCE/fsck-root-after.txt" 2>&1
fsck_rc=$?
fsck.vfat -vn "${LOOP}p1" > "$EVIDENCE/fsck-boot-after.txt" 2>&1
boot_fsck_rc=$?
set -e
[[ "$fsck_rc" -eq 0 ]] || { cat "$EVIDENCE/fsck-root-after.txt" >&2; fail "e2fsck -f -n failed (exit $fsck_rc)"; }
[[ "$boot_fsck_rc" -eq 0 ]] || { cat "$EVIDENCE/fsck-boot-after.txt" >&2; fail "fsck.vfat -vn failed (exit $boot_fsck_rc)"; }
log "offline fsck clean: ext4 and vfat"
log "ALL CHECKS PASSED"
