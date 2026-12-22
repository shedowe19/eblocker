# Release image artifacts

The distributable final 4.3.2 VM images — app build `4.3.2.20261222033311`
(lists `3.1.0~daily+20261222033336`, `eblocker-coredns` `0.9-7`,
`eblocker-squid`/`-common` `7.2-2`, `eblocker-network-tools` `2.4.5`,
Unbound `1.17.1-2+deb12u4`) — are **not committed to git** (binary images of
1.2–2.9 GiB each). They live in:

* `/var/lib/eblocker-vm/images/`: VM images (`qcow2`, `vdi`, `vmdk`) and
  `SHA256SUMS`;
* `/var/lib/eblocker-vm/images/rpi/`: Raspberry Pi ARM64 images and
  `SHA256SUMS` (managed/documented separately in
  [docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md); the current
  RPi image is `eblocker-rpi-4.3.2.20261222033311-arm64.img.xz`, with the
  `4.3.1.20261221225203` and `4.2.0.20261221103325` images retained
  alongside it; `rpi/SHA256SUMS` has two lines covering 4.3.2 and 4.3.1);
* the chat context folder
  `/root/.config/openchamber/chats/2026-12-18/session-e72c6495-acb8-4b1b-b32c-e0f56216e3bf/`:
  a copy of `eblocker-vm-4.3.2.20261222033311-amd64.qcow2`, the retained
  previous `eblocker-vm-4.2.0.20261221103325-amd64.qcow2`, the retained RPi
  4.2.0 image, the retained RPi 4.3.1.20261221225203 image and a matching
  4-line `SHA256SUMS` (`sha256sum -c` OK); the combined 4-line list for the
  current release artifacts is `artifacts/SHA256SUMS` below. The RPi 4.3.2
  image itself lives only under `/var/lib/eblocker-vm/images/rpi/` (it was
  not copied into the chat context folder).

Combined checksums (`artifacts/SHA256SUMS`, 4 lines; RPi image details in
[docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md)):

| File | Location | Size | SHA-256 |
| --- | --- | --- | --- |
| `eblocker-vm-4.3.2.20261222033311-amd64.qcow2` | `/var/lib/eblocker-vm/images/` (+ chat context copy) | 1,345,847,296 B (1.25 GiB) | `66973b779d62d5db78f79d814a53843ef5c83926ae31433723d86bf046f755ac` |
| `eblocker-vm-4.3.2.20261222033311-amd64.vdi` | `/var/lib/eblocker-vm/images/` | 3,144,716,800 B (2.93 GiB) | `4ada3774035da7b05357e9ce251d54e91d628249e51869e6d9f73cb612390fd9` |
| `eblocker-vm-4.3.2.20261222033311-amd64.vmdk` | `/var/lib/eblocker-vm/images/` | 1,312,660,992 B (1.22 GiB) | `056346699e293615be306416710f8e898a56c1cc190934fd1c32753c220db52b` |
| `eblocker-rpi-4.3.2.20261222033311-arm64.img.xz` | `/var/lib/eblocker-vm/images/rpi/` | 1,063,147,576 B (1013.9 MiB) | `50b81aa5747a7abb5f25a764bdc9ae4dadf5a3e83c6971a7179b6c174e2e6c92` |

VM images: 9 GiB virtual disk, standalone (no backing file), all three formats
pass `sha256sum -c SHA256SUMS` and `qemu-img check` ("No errors were found on
the image"). The fresh-overlay verification **PASS** on a 4 GB overlay
(21/21 first boot, 20/20 post-reboot; **0 failed units**, 0 OOM;
`unbound-resolvconf` masked/inactive and `/etc/default/unbound` with
`RESOLVCONF=false`; services icapserver, squid, certvalidator,
eblocker-coredns, unbound, eblocker-tls-forwarder, redis-server, arpread,
arpwrite; lists `20261222033336`; CoreDNS 0.9-7 NXDOMAIN for
`use-application-dns.net` (A/AAAA/HTTPS/SVCB/TXT/ANY, IN/CH/ANY-class) + all
26 curated DoH/DoT provider domains/subdomains while normal domains resolve;
IPv4/IPv6 port-853 REJECT rules in FORWARD/INPUT (TCP tcp-reset, UDP
port-unreachable) before ACCEPT, no port-853 rules in OUTPUT; hostname
DoT/DoH configs accepted with CoreDNS bootstrap `resolver` (live `AD=true`,
bogus SERVFAIL); invalid configs HTTP 400 unchanged; automatic device names
from DHCP host names including Pending/Duplicate/Manual protection and
reboot persistence, with real `arp_read` DHCP option 12 broadcast captured
pre/post; UI/API smoke with 41/41 routes and 6/6 functional pre/post;
Splash/Message-Center 4.3.2 EN/DE; dashboard DNS diagnosis and DNS status
hint; `ERR_ICAP_FAILURE` template unchanged (SHA-256 `bee969c3…54b8`);
ICAP `OPTIONS` **300/300** pre and post (3 passes × 100, p95 ≤ 41.1 ms pre
/ ≤ 10.3 ms post; 32 dedicated `icap-transaction-*` threads, 0 event-loop
TLS-forwarder stacks, 0 rejected executions); TLS-forwarder live 200/400;
filter smoke 15/15 pre/post; Backup v7 pre/post; real reboot/persistence)
applies to build **`4.3.2.20261222033311`**; evidence:
`/var/lib/eblocker-vm/evidence/4.3.2/vm-image-final/REPORT.md`. Included
changes of this build (commits on `main` @ `013685ea`, tag `v4.3.2`):
automatic device names from DHCP host names (`cfe6c863`, `ddfdb37d`,
`eblocker-network-tools` 2.4.5), version bump (`b6d19aed`), Splash/Release
Notes 4.3.2 (`013685ea`), on top of the 4.3.1 CoreDNS 0.9-7 DoH/DoT bypass
protection, IPv4/IPv6 client port-853 blocking, hostname-based DoT/DoH
servers with CoreDNS bootstrap resolver, dashboard/DNS diagnostics, and the
4.3.0 ICAP/TLS-forwarder event-loop isolation, UI style/`ERR_ICAP_FAILURE`
fixes, blocker timeout 180 s and CoreDNS 0.9-6 `unbound-resolvconf` mask /
HTTP 400 secure-DNS fix.

The release assets were built and published locally because GitHub Actions
artifact uploads hit the storage quota: `Verify` run `50965371365` for
`013685ea` built and tested green (including 12/12 C parser tests) and failed
only at test-report upload with `Artifact storage quota has been hit`;
`Release packages` run `50965373777` built the packages but `Upload native
packages` failed with the same quota and Publish was skipped. GitHub release
`v4.3.2` (tag on `013685ea`) carries the 12 `.deb` assets (`4.3.2.20261222033311`
app packages, lists `3.1.0~daily+20261222033336`, network-tools `2.4.5`
amd64/arm64, unchanged CoreDNS `0.9-7`/Squid `7.2-2`) + `SHA256SUMS` and was
synchronized into the signed multiarch APT repository (LAN-CA + ZeroSSL
verified; see [docs/APT_SERVER.md](../docs/APT_SERVER.md)). Proxmox VM 106 was
updated and verified separately (50/50 including C `arp_read` synthetic DHCP,
Java Pending/Rename/Manual protection and reboot persistence; evidence
`/var/lib/eblocker-vm/evidence/4.3.2/vm106-final/REPORT.md`). The Pi 4 and
RPi image were verified separately (62/62 live including the external
`S26-Ultra-von-Dominik` DHCP rename, 204/204 offline/chroot; evidence
`/var/lib/eblocker-vm/evidence/4.3.2/rpi-final/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.3.2/rpi-image-final/REPORT.md`). All
fresh-overlay checks ran on a disposable overlay (see REPORT for the scope).

RPi image `eblocker-rpi-4.3.2.20261222033311-arm64.img.xz` is 1,063,147,576 B
(1013.9 MiB compressed; raw 7,054,819,328 B) with SHA-256
`50b81aa5747a7abb5f25a764bdc9ae4dadf5a3e83c6971a7179b6c174e2e6c92`;
offline/chroot verification **204/204 OK** (no hardware boot of the new image
file was performed). The Pi 4 hardware was updated in place to
`4.3.2.20261222033311` and passed **62/62** checks (S26 Ultra
`9C:83:06:F4:EB:24` externally renamed by its real DHCP host name from
`Samsung Electronics Co.,Ltd (No. 2)` to `S26-Ultra-von-Dominik` with
`nameSource=DHCP`, synthetic DHCP test 5/5 including pending name, duplicate
suffix, auto-rename and manual protection, CoreDNS 14/14, Secure DNS 8/8,
filter smoke 16/16, ICAP final series < 20 ms, UI 4.3.2/E2E 20 pass/1 skip/0
fail, Backup v7). The 4.3.1 and 4.2.0 RPi images were retained (4.3.1
intentionally kept due to available disk space; `rpi/SHA256SUMS` lists 4.3.2
+ 4.3.1).

The superseded VM build `4.3.1.20261221225203` (`qcow2`/`vdi`/`vmdk` and its
chat-context qcow2 copy) was removed after the final 4.3.2 build was verified;
its hashes and pre-cleanup listings are preserved in
`/var/lib/eblocker-vm/evidence/4.3.2/vm-image-final/build/`. (Earlier 4.3.0
VM builds `4.3.0.20261221195124`, `4.3.0.20261221173231` and
`4.3.0.20261221161218` were removed previously.)

Retained previous artifacts (not deleted, not part of the current
`artifacts/SHA256SUMS`; still present in `/var/lib/eblocker-vm/images/` and,
for the qcow2/RPi files, in the context folder, `sha256sum -c` against the
saved manifest OK):

| File | Size | SHA-256 |
| --- | --- | --- |
| `eblocker-vm-4.2.0.20261221103325-amd64.qcow2` | 1,334,312,960 B | `f086640fd227ca3926b43a8323d5c5556f08a0119db42d075d5ec38bfaf1e1b5` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vdi` | 3,128,988,160 B | `7487aa9d891147805b44949196b8752fee809d1226b4eea9d582d3a15529dd1e` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vmdk` | 1,301,050,880 B | `d8c13c84d402e6f8e7fde719e0ec3756055e16c5ef4802b004d38f981cf169f1` |
| `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` | 1,047,816,224 B | `bc76e37136e9e461ecf025411dc476539e18e9aba4d24a3f7eac6e855e027d67` |
| `eblocker-rpi-4.3.1.20261221225203-arm64.img.xz` | 1,065,485,364 B | `5f1bff94a9a71a667dfe854a6d24acff9d6407511c0d65f53f25821f9a7eb5c4` |

(Reason: instruction to keep the 4.2.0 images, and the 4.3.1 RPi image was
kept due to available disk space; the retained hashes and context manifest
are also preserved in
`/var/lib/eblocker-vm/evidence/4.3.2/vm-image-final/build/`.)

Rebuild the VM image with `tools/vm/build-vm-image.sh` using
`TMPDIR=/var/lib/eblocker-vm/tmp` and
`EBLOCKER_EXPECTED_VERSION=4.3.2.20261222033311` (see
[docs/VM_IMAGE.md](../docs/VM_IMAGE.md)).
