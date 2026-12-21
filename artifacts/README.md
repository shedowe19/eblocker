# Release image artifacts

The final distributable images for release `v4.2.0`, final app build
`4.2.0.20261221103325` (Splash-/Release-Notes-Update `b1508685`; lists
`3.1.0~daily+20261221033125`, `eblocker-coredns` `0.9-4`,
`eblocker-squid` `7.2-2`, `eblocker-network-tools` `2.4.4`) are **not
committed to git** (binary images of 1.0–3.0 GiB each). They live in:

* `/var/lib/eblocker-vm/images/`: VM images (`qcow2`, `vdi`, `vmdk`) and
  `SHA256SUMS`;
* `/var/lib/eblocker-vm/images/rpi/`: Raspberry Pi ARM64 image (`img.xz`) and
  `SHA256SUMS` (the read-only Raspberry Pi OS base image is kept there too);
* the chat context folder
  `/root/.config/openchamber/chats/2026-12-18/session-e72c6495-acb8-4b1b-b32c-e0f56216e3bf/`:
  copies of `eblocker-vm-4.2.0.20261221103325-amd64.qcow2` and
  `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` plus a matching 2-line
  `SHA256SUMS` (`sha256sum -c` OK); the combined 4-line list for all artifacts
  (including VDI/VMDK) is `artifacts/SHA256SUMS` below.

Combined checksums (`artifacts/SHA256SUMS`, 4 lines):

| File | Location | Size | SHA-256 |
| --- | --- | --- | --- |
| `eblocker-vm-4.2.0.20261221103325-amd64.qcow2` | `/var/lib/eblocker-vm/images/` (+ chat context copy) | 1,334,312,960 B (1.24 GiB) | `f086640fd227ca3926b43a8323d5c5556f08a0119db42d075d5ec38bfaf1e1b5` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vdi` | `/var/lib/eblocker-vm/images/` | 3,128,988,160 B (2.91 GiB) | `7487aa9d891147805b44949196b8752fee809d1226b4eea9d582d3a15529dd1e` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vmdk` | `/var/lib/eblocker-vm/images/` | 1,301,050,880 B (1.21 GiB) | `d8c13c84d402e6f8e7fde719e0ec3756055e16c5ef4802b004d38f981cf169f1` |
| `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` | `/var/lib/eblocker-vm/images/rpi/` (+ chat context copy) | 1,047,816,224 B (999.3 MiB) | `bc76e37136e9e461ecf025411dc476539e18e9aba4d24a3f7eac6e855e027d67` |

VM images: 9 GiB virtual disk, standalone (no backing file), all three formats
pass `sha256sum -c SHA256SUMS` and `qemu-img check`. The fresh-overlay
verification **PASS** on a 4 GB overlay (21/21 first boot, 20/20 post-reboot,
E2E 21/21, navigation 38/38, blocked 12/12, real reboot, persistence and
cleanup) applied to the previous build `4.2.0.20261221091835`
(`/var/lib/eblocker-vm/evidence/new-build-4.2.0.20261221091835/fresh-overlay/REPORT.md`).
Build `4.2.0.20261221103325` changes only the Splash-/Release-Notes locales
and tests (UI package); it was verified on the Raspberry Pi 4 update
`091835 -> 103325` (**23/23 checks PASS**, including Splash/Release-Notes
DE/EN, navigation 38/38, E2E 20/1/0, Backup v7, USB/SSL/SSH/timer; evidence
`/var/lib/eblocker-vm/evidence/pi4-4.2.0.20261221103325/REPORT.md`) and by UI
tests/Verify. The new VM image `103325` was built and passes `qemu-img
check`; it was **not** re-run through a complete fresh-overlay test. The Tryout
VM was switched to `103325`. Proxmox VM 106 was not updated to 4.2.0 and last
ran `4.1.2.20261221075437`. See `docs/VM_IMAGE.md` and
`docs/VM_LATEST_BUILD_VERIFICATION.md` for details.

Raspberry Pi image: final Root-SSH-mode image built from repo `b1508685` with
the base Raspberry Pi OS Lite 64-bit Bookworm 2025-05-13 unchanged
(`443,120,736` bytes, SHA-256
`62d025b9bc7ca0e1facfec74ae56ac13978b6745c58177f081d39fbb8041ed45`); contains
the 9 eBlocker packages for build `4.2.0.20261221103325` (4 app packages
`all`, `eblocker-lists` `all`, `eblocker-squid-common` `all`, arm64-native
`eblocker-coredns`, `eblocker-network-tools`, `eblocker-squid`), Root-SSH
password login (password not documented; SSH login test passed during the
build) and USB Ethernet `eth0` boot mapping. The 103325 image itself was
verified via build/offline chroot checks and the build SSH login test; **no
hardware boot of the new 103325 image** was performed, and the 209 available
base-OS updates are not applied (`EBLOCKER_RPI_APT_UPGRADE=none`). Pi 4
hardware history: boot of `4.1.2.20261221033032` (47/47), update to
`4.2.0.20261221091835` (20/20 + Long-CN live), then UI update
`4.2.0.20261221091835 -> 4.2.0.20261221103325` (23/23 incl. Splash/Release-Notes
DE/EN). Evidence:
`/var/lib/eblocker-vm/evidence/pi-rpi-4.2.0.20261221103325/` (build),
`/var/lib/eblocker-vm/evidence/pi4-4.2.0.20261221103325/REPORT.md` (update);
see `docs/RASPBERRY_PI_IMAGE.md`.

Rebuild with `tools/vm/build-vm-image.sh` and `tools/rpi/build-rpi-image.sh`
(use `TMPDIR=/var/lib/eblocker-vm/tmp` if `/tmp` is a small tmpfs). Old
`4.2.0.20261221091835` and `4.1.2` VM/RPi images were removed; only the base
VM image (+ `seed.iso` build helper), the latest VM build, `SHA256SUMS` and
the `rpi/` subdirectory (Raspberry Pi base/final image + `SHA256SUMS`) are kept
in `/var/lib/eblocker-vm/images/`.
