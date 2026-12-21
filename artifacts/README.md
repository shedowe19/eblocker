# Release image artifacts

The final distributable images for release `v4.2.0`, build
`4.2.0.20261221091835` (lists `3.1.0~daily+20261221033125`,
`eblocker-coredns` `0.9-4`, `eblocker-squid` `7.2-2`, `eblocker-network-tools`
`2.4.4`) are **not committed to git** (binary images of 1.0–3.0 GiB each).
They live in:

* `/var/lib/eblocker-vm/images/`: VM images (`qcow2`, `vdi`, `vmdk`) and
  `SHA256SUMS`;
* `/var/lib/eblocker-vm/images/rpi/`: Raspberry Pi ARM64 image (`img.xz`) and
  `SHA256SUMS` (the read-only Raspberry Pi OS base image is kept there too);
* the chat context folder
  `/root/.config/openchamber/chats/2026-12-18/session-e72c6495-acb8-4b1b-b32c-e0f56216e3bf/`:
  copies of `eblocker-vm-4.2.0.20261221091835-amd64.qcow2` and
  `eblocker-rpi-4.2.0.20261221091835-arm64.img.xz` plus a matching 2-line
  `SHA256SUMS` (`sha256sum -c` OK); the combined 4-line list for all artifacts
  (including VDI/VMDK) is `artifacts/SHA256SUMS` below.

Combined checksums (`artifacts/SHA256SUMS`, 4 lines):

| File | Location | Size | SHA-256 |
| --- | --- | --- | --- |
| `eblocker-vm-4.2.0.20261221091835-amd64.qcow2` | `/var/lib/eblocker-vm/images/` (+ chat context copy) | 1,257,373,696 B (1.17 GiB) | `1886b5c1bce9529180529b3ff674067a26cecc9816e1c43fdb4799ef7dbfc68b` |
| `eblocker-vm-4.2.0.20261221091835-amd64.vdi` | `/var/lib/eblocker-vm/images/` | 2,933,953,024 B (2.73 GiB) | `86b4fe49a4ae503726d65859a6a8d27af4669ea31e7e6e4b50471505ded0c386` |
| `eblocker-vm-4.2.0.20261221091835-amd64.vmdk` | `/var/lib/eblocker-vm/images/` | 1,224,573,952 B (1.14 GiB) | `097cc273e2a6b6fab7743071b417257082b8ef811efa04136d9d9f6c1341b06f` |
| `eblocker-rpi-4.2.0.20261221091835-arm64.img.xz` | `/var/lib/eblocker-vm/images/rpi/` (+ chat context copy) | 1,034,918,956 B (987.0 MiB) | `ed6025e3c630f44e96f81af695011453f3f89a9266337138d8a69cc14bc1d037` |

VM images: 9 GiB virtual disk, standalone (no backing file), all three formats
pass `sha256sum -c SHA256SUMS` and `qemu-img check`. Fresh-overlay verification
of the 4.2.0 VM image completed **PASS** on a 4 GB overlay (21/21 first boot,
20/20 post-reboot, E2E 21/21 before/after reboot, navigation 38/38, blocked
12/12, real reboot, persistence and cleanup; evidence
`/var/lib/eblocker-vm/evidence/new-build-4.2.0.20261221091835/fresh-overlay/REPORT.md`).
A Raspberry Pi 4 was updated via the UI updater from
`4.1.2.20261221075437` to `4.2.0.20261221091835`: **20/20 checks PASS**
including the live long-CN HTTPS test (evidence
`/var/lib/eblocker-vm/evidence/pi4-4.2.0.20261221091835/REPORT.md`). Proxmox
VM 106 was not updated to 4.2.0 in this final batch; it last ran
`4.1.2.20261221075437`. See `docs/VM_IMAGE.md` and
`docs/VM_LATEST_BUILD_VERIFICATION.md` for details.

Raspberry Pi image: final Root-SSH-mode image built from repo `b27e250b` with
the base Raspberry Pi OS Lite 64-bit Bookworm 2025-05-13 unchanged
(`443,120,736` bytes, SHA-256
`62d025b9bc7ca0e1facfec74ae56ac13978b6745c58177f081d39fbb8041ed45`); contains
the 9 eBlocker packages for build `4.2.0.20261221091835` (4 app packages
`all`, `eblocker-lists` `all`, `eblocker-squid-common` `all`, arm64-native
`eblocker-coredns`, `eblocker-network-tools`, `eblocker-squid`), Root-SSH
password login (password not documented; throwaway chroot SSH login test
passed with correct password and rejected wrong password) and USB Ethernet
`eth0` boot mapping. The 4.2.0 image itself was verified via build/offline
chroot checks and the SSH login test; **no hardware boot of the new 4.2.0
image** was performed, and the 209 available base-OS updates are not applied
(`EBLOCKER_RPI_APT_UPGRADE=none`). The separate Pi 4 hardware boot was done
with the `4.1.2.20261221033032` image and then updated to `4.2.0`. Evidence:
`/var/lib/eblocker-vm/evidence/pi-rpi-4.2.0.20261221091835/REPORT.md`; see
`docs/RASPBERRY_PI_IMAGE.md`.

Rebuild with `tools/vm/build-vm-image.sh` and `tools/rpi/build-rpi-image.sh`
(use `TMPDIR=/var/lib/eblocker-vm/tmp` if `/tmp` is a small tmpfs). Old
`4.1.2.20261221033032` VM and RPi images were removed; only the base VM image
(+ `seed.iso` build helper), the latest VM build, `SHA256SUMS` and the `rpi/`
subdirectory (Raspberry Pi base/final image + `SHA256SUMS`) are kept in
`/var/lib/eblocker-vm/images/`.
