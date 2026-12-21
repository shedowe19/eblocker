# Release image artifacts

The distributable final 4.3.1 VM images — app build `4.3.1.20261221225203`
(lists `3.1.0~daily+20261221173314`, `eblocker-coredns` `0.9-7`,
`eblocker-squid`/`-common` `7.2-2`, `eblocker-network-tools` `2.4.4`,
Unbound `1.17.1-2+deb12u4`) — are **not committed to git** (binary images of
1.2–2.9 GiB each). They live in:

* `/var/lib/eblocker-vm/images/`: VM images (`qcow2`, `vdi`, `vmdk`) and
  `SHA256SUMS`;
* `/var/lib/eblocker-vm/images/rpi/`: Raspberry Pi ARM64 images and
  `SHA256SUMS` (managed/documented separately in
  [docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md); the latest
  available RPi image remains `eblocker-rpi-4.3.1.20261221225203-arm64.img.xz`,
  retained as-is; no RPi image was built or modified in this VM-image task);
* the chat context folder
  `/root/.config/openchamber/chats/2026-12-18/session-e72c6495-acb8-4b1b-b32c-e0f56216e3bf/`:
  a copy of `eblocker-vm-4.3.1.20261221225203-amd64.qcow2`, the retained
  previous `eblocker-vm-4.2.0.20261221103325-amd64.qcow2`, the retained RPi
  4.2.0 image, the lead-managed RPi 4.3.1.20261221225203 image and a
  matching 4-line `SHA256SUMS` (`sha256sum -c` OK); the combined 4-line list
  for the current release artifacts is `artifacts/SHA256SUMS` below.

Combined checksums (`artifacts/SHA256SUMS`, 4 lines; RPi image details in
[docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md)):

| File | Location | Size | SHA-256 |
| --- | --- | --- | --- |
| `eblocker-vm-4.3.1.20261221225203-amd64.qcow2` | `/var/lib/eblocker-vm/images/` (+ chat context copy) | 1,309,278,208 B (1.22 GiB) | `9974ab0150a6d61b3731d87b3afdabe1f1a275a15635f1607624a25ac57231ec` |
| `eblocker-vm-4.3.1.20261221225203-amd64.vdi` | `/var/lib/eblocker-vm/images/` | 3,056,636,416 B (2.85 GiB) | `5ca60decfb7ba794029f99ca99836d57f6291f3bdf769f57075b780f5cb503b3` |
| `eblocker-vm-4.3.1.20261221225203-amd64.vmdk` | `/var/lib/eblocker-vm/images/` | 1,275,387,392 B (1.19 GiB) | `f5acfbe6f495e301f325ca81f4a5712aa1ef9a4c50ec21348adde955419d3306` |
| `eblocker-rpi-4.3.1.20261221225203-arm64.img.xz` | `/var/lib/eblocker-vm/images/rpi/` (+ chat context copy) | 1,065,485,364 B (1016.3 MiB) | `5f1bff94a9a71a667dfe854a6d24acff9d6407511c0d65f53f25821f9a7eb5c4` |

VM images: 9 GiB virtual disk, standalone (no backing file), all three formats
pass `sha256sum -c SHA256SUMS` and `qemu-img check` ("No errors were found on
the image"). The fresh-overlay verification **PASS** on a 4 GB overlay
(21/21 first boot, 20/20 post-reboot; **0 failed units**;
`unbound-resolvconf` masked/inactive and `/etc/default/unbound` with
`RESOLVCONF=false`; services icapserver, squid, certvalidator,
eblocker-coredns, unbound, eblocker-tls-forwarder, redis-server; lists
`20261221173314`; CoreDNS 0.9-7 NXDOMAIN for `use-application-dns.net`
(A/AAAA/HTTPS/SVCB/TXT/ANY, IN/CH/ANY-class) + all 26 curated DoH/DoT
provider domains/subdomains while normal domains resolve; IPv4/IPv6 port-853
REJECT rules in FORWARD/INPUT (TCP tcp-reset, UDP port-unreachable) before
ACCEPT, no port-853 rules in OUTPUT; hostname DoT/DoH configs accepted with
CoreDNS bootstrap `resolver` (live `AD=true`, bogus SERVFAIL); invalid
configs HTTP 400 unchanged; UI/API smoke with 41/41 routes and 6/6 functional
pre/post; Splash 4.3.1 EN/DE naming **CoreDNS 0.9-7**; dashboard DNS
diagnosis auto-expands cached/DoH/DoT/VPN explanation and DNS status shows
the bypass hint; UI style checks (56×56 px blocker icon, 20×20 px spinners,
flush pending cards, dialogs); new `ERR_ICAP_FAILURE` template (SHA-256
`bee969c3…54b8`); ICAP `OPTIONS` **300/300** pre and post (3 passes × 100,
p95 ≤ 22 ms pre / ≤ 16 ms post; SIGQUIT thread dump 32 `icap-transaction-*`
threads, 0 event-loop TLS-forwarder stacks, 0 rejected executions);
TLS-forwarder live 200/400; filter smoke 15/15 pre/post; real
reboot/persistence; 0 OOM) applies to build **`4.3.1.20261221225203`**;
evidence: `/var/lib/eblocker-vm/evidence/4.3.1/vm-image-final/REPORT.md`.
Included fixes of this build (commits on `main` @ `99da5539`):
CoreDNS 0.9-7 DoH/DoT bypass protection (`use-application-dns.net` + 26
provider domains NXDOMAIN), IPv4/IPv6 client port-853 blocking
(`140eb68a`), dashboard/DNS-status diagnostics (`140eb68a`), hostname-based
DoT/DoH servers with CoreDNS bootstrap resolver (`b0288a1e`), Splash/Release
Notes 4.3.1 (`bd691171`), on top of the 4.3.0 ICAP/TLS-forwarder
event-loop isolation (`f5c4064d`), UI style/`ERR_ICAP_FAILURE` fixes
(`6ca10243`), blocker timeout 180 s (`62e3e439`) and CoreDNS 0.9-6
`unbound-resolvconf` mask / HTTP 400 secure-DNS fix. Proxmox VM 106, the
Tryout VM, the test-device container and the APT container were not
rebooted or updated by this VM-image build/verification; all fresh-overlay
checks ran on a disposable overlay (see REPORT for the verification scope).

The superseded VM build `4.3.0.20261221195124` (`qcow2`/`vdi`/`vmdk` and its
chat-context qcow2 copy) was removed after the final build was verified; its
hashes and pre-cleanup listings are preserved in
`/var/lib/eblocker-vm/evidence/4.3.1/vm-image-final/build/`. (Earlier 4.3.0
VM builds `4.3.0.20261221173231` and `4.3.0.20261221161218` were removed
previously.)

Retained previous artifacts (not deleted, not part of the current
`artifacts/SHA256SUMS`; still present in `/var/lib/eblocker-vm/images/` and
the context folder, `sha256sum -c` against the saved manifest OK):

| File | Size | SHA-256 |
| --- | --- | --- |
| `eblocker-vm-4.2.0.20261221103325-amd64.qcow2` | 1,334,312,960 B | `f086640fd227ca3926b43a8323d5c5556f08a0119db42d075d5ec38bfaf1e1b5` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vdi` | 3,128,988,160 B | `7487aa9d891147805b44949196b8752fee809d1226b4eea9d582d3a15529dd1e` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vmdk` | 1,301,050,880 B | `d8c13c84d402e6f8e7fde719e0ec3756055e16c5ef4802b004d38f981cf169f1` |
| `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` | 1,047,816,224 B | `bc76e37136e9e461ecf025411dc476539e18e9aba4d24a3f7eac6e855e027d67` |

(Reason: instruction to keep the 4.2.0 images; the 4.2.0 hashes and context
manifest are also preserved in
`/var/lib/eblocker-vm/evidence/4.3.1/vm-image-final/build/`.)

Rebuild the VM image with `tools/vm/build-vm-image.sh` using
`TMPDIR=/var/lib/eblocker-vm/tmp` and
`EBLOCKER_EXPECTED_VERSION=4.3.1.20261221225203` (see
[docs/VM_IMAGE.md](../docs/VM_IMAGE.md)).
