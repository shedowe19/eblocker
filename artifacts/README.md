# Release image artifacts

The distributable 4.3.0 VM images — app build `4.3.0.20261221161218`
(lists `3.1.0~daily+20261221161308`, `eblocker-coredns` `0.9-5`,
`eblocker-squid`/`-common` `7.2-2`, `eblocker-network-tools` `2.4.4`,
Unbound `1.17.1-2+deb12u4`) — are **not committed to git** (binary images of
1.2–3.0 GiB each). They live in:

* `/var/lib/eblocker-vm/images/`: VM images (`qcow2`, `vdi`, `vmdk`) and
  `SHA256SUMS`;
* `/var/lib/eblocker-vm/images/rpi/`: Raspberry Pi ARM64 image
  (`eblocker-rpi-4.2.0.20261221103325-arm64.img.xz`) and `SHA256SUMS` — no
  new RPi image was built for 4.3.0 in this VM-image task; the
  read-only Raspberry Pi OS base image is kept there too;
* the chat context folder
  `/root/.config/openchamber/chats/2026-12-18/session-e72c6495-acb8-4b1b-b32c-e0f56216e3bf/`:
  a copy of `eblocker-vm-4.3.0.20261221161218-amd64.qcow2`, the retained
  previous `eblocker-vm-4.2.0.20261221103325-amd64.qcow2`, the RPi image and
  a matching 3-line `SHA256SUMS` (`sha256sum -c` OK); the combined 4-line
  list for the current release artifacts is `artifacts/SHA256SUMS` below.

Combined checksums (`artifacts/SHA256SUMS`, 4 lines):

| File | Location | Size | SHA-256 |
| --- | --- | --- | --- |
| `eblocker-vm-4.3.0.20261221161218-amd64.qcow2` | `/var/lib/eblocker-vm/images/` (+ chat context copy) | 1,351,286,784 B (1.26 GiB) | `5a7bce0cafacf490e489cf44155ab734eab9a9f5e2e97d65dcbc74b211d0f58f` |
| `eblocker-vm-4.3.0.20261221161218-amd64.vdi` | `/var/lib/eblocker-vm/images/` | 3,170,931,200 B (2.95 GiB) | `7313da621595b8024f8ee7d56d5b164a57abaca176c88fc320df8e0368979b58` |
| `eblocker-vm-4.3.0.20261221161218-amd64.vmdk` | `/var/lib/eblocker-vm/images/` | 1,317,301,248 B (1.23 GiB) | `34c979ab249d8d60fd1065a71af1bdf2e6366c920ba6e32fc3ce9371acaa7183` |
| `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` | `/var/lib/eblocker-vm/images/rpi/` (+ chat context copy) | 1,047,816,224 B (999.3 MiB) | `bc76e37136e9e461ecf025411dc476539e18e9aba4d24a3f7eac6e855e027d67` |

VM images: 9 GiB virtual disk, standalone (no backing file), all three formats
pass `sha256sum -c SHA256SUMS` and `qemu-img check` ("No errors were found on
the image"). The fresh-overlay verification **PASS** on a 4 GB overlay
(21/21 first boot, 20/20 post-reboot; services icapserver, squid,
certvalidator, eblocker-coredns, unbound, eblocker-tls-forwarder,
redis-server; UI/API smoke, lists `20261221161308`, DNSSEC/DoT/DoH live,
TLS-forwarder live test, filter smoke 15/15 pre/post, real reboot and
persistence) applies to build **`4.3.0.20261221161218`**; evidence:
`/var/lib/eblocker-vm/evidence/4.3.0/vm-image-fresh/REPORT.md`. The 4.3.0
build fix disables Debian's `unbound-resolvconf.service` (the helper failed
on first boot against the systemd-resolved `/sbin/resolvconf` compatibility
symlink even though eBlocker manages `/etc/resolv.conf` itself) and verifies
`RESOLVCONF=false` offline. Proxmox VM 106 and the Tryout VM were not touched
by this VM-image build/verification.

Retained previous VM artifacts (not deleted, not part of the current
`artifacts/SHA256SUMS`; still present in `/var/lib/eblocker-vm/images/` and
the context folder, `sha256sum -c` against the saved manifest OK):

| File | Size | SHA-256 |
| --- | --- | --- |
| `eblocker-vm-4.2.0.20261221103325-amd64.qcow2` | 1,334,312,960 B | `f086640fd227ca3926b43a8323d5c5556f08a0119db42d075d5ec38bfaf1e1b5` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vdi` | 3,128,988,160 B | `7487aa9d891147805b44949196b8752fee809d1226b4eea9d582d3a15529dd1e` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vmdk` | 1,301,050,880 B | `d8c13c84d402e6f8e7fde719e0ec3756055e16c5ef4802b004d38f981cf169f1` |

(Reason: instruction not to delete old images without coordination. The
previous 4.2.0 hashes and context list are also preserved in
`/var/lib/eblocker-vm/evidence/4.3.0/vm-image-fresh/build/`.)

Raspberry Pi image: the latest available RPi image remains the Root-SSH-mode
`4.2.0.20261221103325` build (base Raspberry Pi OS Lite 64-bit Bookworm
2025-05-13 unchanged, `443,120,736` bytes, SHA-256
`62d025b9bc7ca0e1facfec74ae56ac13978b6745c58177f081d39fbb8041ed45`);
see `docs/RASPBERRY_PI_IMAGE.md` and
`/var/lib/eblocker-vm/evidence/pi-rpi-4.2.0.20261221103325/`. No 4.3.0 RPi
image was built or booted in this task.

Rebuild the VM image with `tools/vm/build-vm-image.sh` using
`TMPDIR=/var/lib/eblocker-vm/tmp` and
`EBLOCKER_EXPECTED_VERSION=4.3.0.20261221161218` (see `docs/VM_IMAGE.md`).
