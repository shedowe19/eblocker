# Release image artifacts

The final distributable images for build `4.1.2.20261221033032` (lists
`3.1.0~daily+20261221033125`, `eblocker-coredns` `0.9-4`, `eblocker-squid`
`7.2-2`, `eblocker-network-tools` `2.4.4`) are **not committed to git**
(binary images of 1.0–3.0 GiB each). They live in:

* `/var/lib/eblocker-vm/images/`: VM images (`qcow2`, `vdi`, `vmdk`) and
  `SHA256SUMS`;
* `/var/lib/eblocker-vm/images/rpi/`: Raspberry Pi ARM64 image (`img.xz`) and
  `SHA256SUMS` (the read-only Raspberry Pi OS base image is kept there too);
* the chat context folder
  `/root/.config/openchamber/chats/2026-12-18/session-e72c6495-acb8-4b1b-b32c-e0f56216e3bf/`:
  copies of `eblocker-vm-4.1.2.20261221033032-amd64.qcow2` and
  `eblocker-rpi-4.1.2.20261221033032-arm64.img.xz` plus a matching 2-line
  `SHA256SUMS` (`sha256sum -c` OK); the combined 4-line list for all artifacts
  (including VDI/VMDK) is `artifacts/SHA256SUMS` below.

Combined checksums (`artifacts/SHA256SUMS`, 4 lines):

| File | Location | Size | SHA-256 |
| --- | --- | --- | --- |
| `eblocker-vm-4.1.2.20261221033032-amd64.qcow2` | `/var/lib/eblocker-vm/images/` (+ chat context copy) | 1,335,164,928 B (1.24 GiB) | `e78ab15b0d11fc4606f2abbbc6b5d3311152681897fe0894722d015c1c190f13` |
| `eblocker-vm-4.1.2.20261221033032-amd64.vdi` | `/var/lib/eblocker-vm/images/` | 3,144,716,800 B (2.93 GiB) | `cf7f5f6fc2e9a61817716e31eca32b7eb705c25103112f0f949b914d920a4f81` |
| `eblocker-vm-4.1.2.20261221033032-amd64.vmdk` | `/var/lib/eblocker-vm/images/` | 1,302,155,776 B (1.21 GiB) | `568a28305307c9d70ef82736751360ee79b98c32935cee31807908027ddcfdc8` |
| `eblocker-rpi-4.1.2.20261221033032-arm64.img.xz` | `/var/lib/eblocker-vm/images/rpi/` (+ chat context copy) | 1,041,176,020 B (992.9 MiB) | `078fae82b9faf5b7ad0d4548c634fc5a130e6586c751ecaa584e46f65fcc9509` |

VM images: 9 GiB virtual disk, standalone (no backing file), all three formats
pass `sha256sum -c SHA256SUMS` and `qemu-img check`. VM 106 update verification
passed 78/78 checks
(`/var/lib/eblocker-vm/evidence/new-build-4.1.2.20261221033032/vm106/REPORT.md`);
fresh-overlay verification of the new VM image completed **PASS** on a 4 GB
overlay (21/21 first boot, 20/20 post-reboot, E2E 21/21 before/after reboot,
real reboot; evidence
`/var/lib/eblocker-vm/evidence/new-build-4.1.2.20261221033032/fresh-overlay/REPORT.md`).
See `docs/VM_IMAGE.md` and `docs/VM_LATEST_BUILD_VERIFICATION.md` for details.

Raspberry Pi image: base Raspberry Pi OS Lite 64-bit Bookworm 2025-05-13
unchanged (`443,120,736` bytes, SHA-256
`62d025b9bc7ca0e1facfec74ae56ac13978b6745c58177f081d39fbb8041ed45`); contains
the 9 eBlocker packages for build `4.1.2.20261221033032`, optional/build-time
Root SSH mode (enabled in this image; password not documented, SSH login test
succeeded in a throwaway chroot copy) and USB Ethernet `eth0` boot mapping.
Build verification 0 errors; `e2fsck`/`fsck.vfat`/`xz -t`/`sha256sum` OK; no
hardware boot (209 base-OS updates not applied). Evidence:
`/var/lib/eblocker-vm/evidence/hardening-20261221/rpi/final-root-ssh/REPORT.md`;
see `docs/RASPBERRY_PI_IMAGE.md`.

Rebuild with `tools/vm/build-vm-image.sh` and `tools/rpi/build-rpi-image.sh`
(use `TMPDIR=/var/lib/eblocker-vm/tmp` if `/tmp` is a small tmpfs). Previous
`4.1.2.20261220045224` images were removed; only the base image (+ `seed.iso`
build helper), the latest VM build, `SHA256SUMS` and the `rpi/` subdirectory are
kept in `/var/lib/eblocker-vm/images/`.
