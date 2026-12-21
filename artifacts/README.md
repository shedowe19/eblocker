# Release image artifacts

The distributable final 4.3.0 VM images — app build `4.3.0.20261221195124`
(lists `3.1.0~daily+20261221173314`, `eblocker-coredns` `0.9-6`,
`eblocker-squid`/`-common` `7.2-2`, `eblocker-network-tools` `2.4.4`,
Unbound `1.17.1-2+deb12u4`) — are **not committed to git** (binary images of
1.3–3.0 GiB each). They live in:

* `/var/lib/eblocker-vm/images/`: VM images (`qcow2`, `vdi`, `vmdk`) and
  `SHA256SUMS`;
* `/var/lib/eblocker-vm/images/rpi/`: final Raspberry Pi ARM64 image
  `eblocker-rpi-4.3.0.20261221195124-arm64.img.xz` and `SHA256SUMS`
  (`4.2.0.20261221103325` retained; see
  [docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md); the RPi image
  was built and verified separately by the RPi task);
* the chat context folder
  `/root/.config/openchamber/chats/2026-12-18/session-e72c6495-acb8-4b1b-b32c-e0f56216e3bf/`:
  a copy of `eblocker-vm-4.3.0.20261221195124-amd64.qcow2`, the retained
  previous `eblocker-vm-4.2.0.20261221103325-amd64.qcow2`, the existing RPi
  4.2.0 image, the lead-managed RPi 4.3.0.20261221195124 image and a
  matching 4-line `SHA256SUMS` (`sha256sum -c` OK); the combined 4-line list
  for the current release artifacts (with the retained RPi 4.2.0 reference)
  is `artifacts/SHA256SUMS` below.

Combined checksums (`artifacts/SHA256SUMS`, 4 lines; RPi image details in
[docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md)):

| File | Location | Size | SHA-256 |
| --- | --- | --- | --- |
| `eblocker-vm-4.3.0.20261221195124-amd64.qcow2` | `/var/lib/eblocker-vm/images/` (+ chat context copy) | 1,349,660,160 B (1.25 GiB) | `04400d87e058320c5e979142b4e91fc031a86b5363595bcb2d3e60f1e92a125b` |
| `eblocker-vm-4.3.0.20261221195124-amd64.vdi` | `/var/lib/eblocker-vm/images/` | 3,219,165,696 B (3.0 GiB) | `2885fa5c84be69379af737573f7ce75d6969662cc87102459e2c9bcbba847927` |
| `eblocker-vm-4.3.0.20261221195124-amd64.vmdk` | `/var/lib/eblocker-vm/images/` | 1,314,848,768 B (1.22 GiB) | `0a0500a95b319e8359eac0b2a5562f2c1743eb30836d750b41fff4d7b1c7cb0c` |
| `eblocker-rpi-4.3.0.20261221195124-arm64.img.xz` | `/var/lib/eblocker-vm/images/rpi/` (+ chat context copy) | 1,037,255,484 B (989.2 MiB) | `df26483a251fe650fdf81fae804bf6f9acfc0f41cbbdf08de5b12cc90ff91134` |

VM images: 9 GiB virtual disk, standalone (no backing file), all three formats
pass `sha256sum -c SHA256SUMS` and `qemu-img check` ("No errors were found on
the image"). The fresh-overlay verification **PASS** on a 4 GB overlay
(21/21 first boot, 20/20 post-reboot; **0 failed units**;
`unbound-resolvconf` masked/inactive and `/etc/default/unbound` with
`RESOLVCONF=false`; services icapserver, squid, certvalidator,
eblocker-coredns, unbound, eblocker-tls-forwarder, redis-server; lists
`20261221173314`; UI/API smoke with 41/41 routes and 6/6 functional pre/post;
Splash 4.3.0 EN/DE naming **CoreDNS 0.9-6**; UI style checks (56×56 px
blocker-details icon, 20×20 px pending/boot spinner, flush pending cards,
dialogs/overlays); new `ERR_ICAP_FAILURE` template (installed SHA-256
`bee969c3…54b8` matching source, `%c`/`%D`/`%E` and no external requests);
ICAP `OPTIONS` latency **100/100** pre and post (p95 5.9 ms / 15.0 ms, 32
dedicated `icap-transaction-*` threads, no rejected executions); invalid
secure-DNS configs → **HTTP 400** with config unchanged; DNSSEC/DoT/DoH live
8/8; TLS-forwarder live 200/400; filter smoke 15/15 pre/post; real
reboot/persistence; 0 OOM) applies to build **`4.3.0.20261221195124`**;
evidence: `/var/lib/eblocker-vm/evidence/4.3.0/vm-image-final/REPORT.md`.
Included fixes of this build (commits on `main` @ `c40aeeea`):
ICAP/TLS-forwarder event-loop isolation (transactor on its own executor
group, bounded 12 s body read / `maxBodyBytes`, immediate fallback for
streaming/oversized responses; commit `f5c4064d`), UI style/dialog/status
fixes and new `ERR_ICAP_FAILURE` page (commit `6ca10243`), blocker mutation
timeout 180 s (commit `62e3e439`), on top of the 4.3.0 CoreDNS 0.9-6 /
`unbound-resolvconf` mask / HTTP 400 secure-DNS fixes. Proxmox VM 106, the
Tryout VM, the test-device container and the APT container were not
rebooted or updated by this VM-image build/verification; all fresh-overlay
checks ran on a disposable overlay (see REPORT for the verification scope).

The superseded VM build `4.3.0.20261221173231` (`qcow2`/`vdi`/`vmdk` and its
chat-context qcow2 copy) was removed after the final build was verified; its
hashes and pre-cleanup listings are preserved in
`/var/lib/eblocker-vm/evidence/4.3.0/vm-image-final/build/`. (The earlier
intermediate `4.3.0.20261221161218` VM build was removed previously.)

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
`/var/lib/eblocker-vm/evidence/4.3.0/vm-image-final/build/`.)

Rebuild the VM image with `tools/vm/build-vm-image.sh` using
`TMPDIR=/var/lib/eblocker-vm/tmp` and
`EBLOCKER_EXPECTED_VERSION=4.3.0.20261221195124` (see
[docs/VM_IMAGE.md](../docs/VM_IMAGE.md)).
