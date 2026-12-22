# Release image artifacts

The distributable final 4.4.0 VM images — app build `4.4.0.20261222054000`
(lists `3.1.0~daily+20261222054534`, `eblocker-coredns` `0.9-7`,
`eblocker-squid`/`-common` `7.2-2`, `eblocker-network-tools` `2.4.5`,
Unbound `1.17.1-2+deb12u4`) — are **not committed to git** (binary images of
1.2–2.9 GiB each). They live in:

* `/var/lib/eblocker-vm/images/`: VM images (`qcow2`, `vdi`, `vmdk`) and
  `SHA256SUMS` (current 4.4.0 images plus the retained 4.2.0 images; the
  superseded 4.3.2 VM images were removed);
* `/var/lib/eblocker-vm/images/rpi/`: Raspberry Pi ARM64 images and
  `SHA256SUMS` (managed/documented separately in
  [docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md); the current
  RPi image is `eblocker-rpi-4.4.0.20261222054000-arm64.img.xz`, with the
  previous `4.3.2.20261222033311` and legacy `4.2.0.20261221103325` images
  retained alongside it; the superseded 4.3.1 image was removed;
  `rpi/SHA256SUMS` has two lines covering 4.4.0 and 4.3.2);
* the chat context folder
  `/root/.config/openchamber/chats/2026-12-18/session-e72c6495-acb8-4b1b-b32c-e0f56216e3bf/`:
  a copy of `eblocker-vm-4.4.0.20261222054000-amd64.qcow2`, the retained
  legacy `eblocker-vm-4.2.0.20261221103325-amd64.qcow2`, a copy of the
  `eblocker-rpi-4.4.0.20261222054000-arm64.img.xz` image, the retained legacy
  `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` image and a matching
  4-line `SHA256SUMS` (`sha256sum -c` OK); the superseded context copies of
  the 4.3.2 VM qcow2 and the RPi 4.3.1 image were removed. The RPi 4.3.2
  image lives only under `/var/lib/eblocker-vm/images/rpi/` (it was retained
  there as the previous release, not copied into the chat context folder).
  The combined 4-line list for the current release artifacts is
  `artifacts/SHA256SUMS` below (VM qcow2/vdi/vmdk + RPi 4.4.0).

Combined checksums (`artifacts/SHA256SUMS`, 4 lines; RPi image details in
[docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md)):

| File | Location | Size | SHA-256 |
| --- | --- | --- | --- |
| `eblocker-vm-4.4.0.20261222054000-amd64.qcow2` | `/var/lib/eblocker-vm/images/` (+ chat context copy) | 1,299,972,096 B (1.21 GiB) | `3c14cd51d920556b449f536d6bc4a885c96fed33df7baa4543c38528243f25e7` |
| `eblocker-vm-4.4.0.20261222054000-amd64.vdi` | `/var/lib/eblocker-vm/images/` | 3,071,316,480 B (2.86 GiB) | `ef2ae173903e6cbacd232b0cab062f0135288d99214cbf1da092bfb0bd28499b` |
| `eblocker-vm-4.4.0.20261222054000-amd64.vmdk` | `/var/lib/eblocker-vm/images/` | 1,265,033,728 B (1.18 GiB) | `55284e9a414cfd22f1cd6d098cf2fe34cbbc4714dd91f2a7fb998dea8bdf341b` |
| `eblocker-rpi-4.4.0.20261222054000-arm64.img.xz` | `/var/lib/eblocker-vm/images/rpi/` (+ chat context copy) | 1,061,158,412 B (1012.0 MiB) | `04469cc29273a305c5aa1ab821e2e1fd95b318a888b5c618abd3e7508c5d1713` |

VM images: 9 GiB virtual disk, standalone (no backing file), all three formats
pass `sha256sum -c SHA256SUMS` and `qemu-img check` ("No errors were found on
the image"). The fresh-overlay verification **PASS** on a 4 GB overlay
(21/21 first boot, 20/20 post-reboot, guest-state invariants 78/78 pre/post
and 79/79 final; **0 failed units**, 0 OOM; `unbound-resolvconf`
masked/inactive and `/etc/default/unbound` with `RESOLVCONF=false`; services
icapserver, squid, certvalidator, eblocker-coredns, unbound,
eblocker-tls-forwarder, redis-server, arpread, arpwrite; lists
`20261222054534`; CoreDNS 0.9-7 NXDOMAIN for `use-application-dns.net`
(A/AAAA/HTTPS/SVCB/TXT/ANY, IN/CH/ANY-class) + all 26 curated DoH/DoT
provider domains/subdomains while normal domains resolve; IPv4/IPv6 port-853
REJECT rules in FORWARD/INPUT (TCP tcp-reset, UDP port-unreachable) before
ACCEPT, no port-853 rules in OUTPUT; hostname DoT/DoH configs with CoreDNS
bootstrap and live DNSSEC/DoT/DoH; Secure DNS 14/14 incl. 12/12 invalid
configs HTTP 400; UI/API smoke with 42/42 routes and 6/6 functional pre/post;
Splash/Message-Center 4.4.0 EN/DE and HTTPS Shield settings page
`#!/https/shield`; HTTPS Shield API defaults `OFF/false/OFF` and 14/14
invalid requests HTTP 400; **48/48** live HTTPS Shield checks pre and post
via real Squid/ICAP/TLS-forwarder (21 content/header-blocker, 10
media-adblock, 17 download/content-protection checks) with persistence over
a real reboot; ICAP `OPTIONS` **300/300** pre and post (3 passes × 100, 32
dedicated `icap-transaction-*` threads, 0 event-loop TLS-forwarder stacks, 0
rejected executions); TLS-forwarder 15/15 and live 200/400; filter smoke
**15/15** pre/post; Backup v7 **12/12**; E2E **20 passed, 1 skipped, 0
failed**) applies to build **`4.4.0.20261222054000`**; evidence:
`/var/lib/eblocker-vm/evidence/4.4.0/vm-image-final/REPORT.md`. Included
changes of this build (commits on `main` @ `312f40e8`, tag `v4.4.0`):
network-wide HTTPS content/header blocker (`c79140f6`, `766e5605`,
`213defe8`, `0137b661`), experimental YouTube/Twitch/same-domain media
ad-blocking (`4fb8f8e1`, `921c0ea1`), HTTPS download/content protection
(`d5623f90`), version bump (`3320436c`) and Splash/Release-Notes 4.4.0
(`312f40e8`), on top of the 4.3.2 automatic device names from DHCP host
names (`eblocker-network-tools` 2.4.5), the 4.3.1 CoreDNS 0.9-7 DoH/DoT
bypass protection, IPv4/IPv6 client port-853 blocking, hostname-based
DoT/DoH servers with CoreDNS bootstrap resolver, dashboard/DNS diagnostics,
and the 4.3.0 ICAP/TLS-forwarder event-loop isolation, UI
style/`ERR_ICAP_FAILURE` fixes, blocker timeout 180 s and CoreDNS 0.9-6
`unbound-resolvconf` mask / HTTP 400 secure-DNS fix.

Release `v4.4.0` (tag `v4.4.0` on `312f40e8`) was built and published by the
new artifact-free `Release packages` workflow via a temporary staging draft
release and cleanup; run `50982553719` was green through Publish and Cleanup
and used no Actions artifacts. The release carries the 12 `.deb` assets
(`4.4.0.20261222054000` app packages, lists
`3.1.0~daily+20261222054534`, network-tools `2.4.5` amd64/arm64, unchanged
CoreDNS `0.9-7`/Squid `7.2-2`) + `SHA256SUMS` and was synchronized into the
signed multiarch APT repository (9 packages per architecture, `gpgv` key
`28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA + ZeroSSL verified; see
[docs/APT_SERVER.md](../docs/APT_SERVER.md)). Verify runs `50977625373`
(CI workflow conversion), `50979680382` (HTTPS Shield features) and
`50982550750` (release 4.4.0) were green with 2871 Java tests (2790
icapserver + 81 certificate-validator), UI 513 tests in 39 files, typecheck,
C 12/12 and CI helper tests 8+5; reports go to the job summary/logs
(optional `EBLOCKER_CI_REPORT_DIR`) without Actions artifacts. GitHub
Release assets use a separate storage pool from Actions artifacts, so the
former Actions artifact quota does not affect Verify or Release (see
[.github/workflows](../.github/workflows) and
[docs/GITHUB_ACTIONS.md](../docs/GITHUB_ACTIONS.md)). Proxmox VM 106 was
updated and verified separately (55/55 including 5-package update, live
tests of all three HTTPS Shield features over real HTTPS bump/CA,
regression and 0 failed units; evidence
`/var/lib/eblocker-vm/evidence/4.4.0/vm106-final/REPORT.md`). The Pi 4 and
RPi image were verified separately (74/74 live incl. active HTTPS Shield
features and 210/210 offline/chroot; evidence
`/var/lib/eblocker-vm/evidence/4.4.0/rpi-final/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.4.0/rpi-image-final/REPORT.md`). All
fresh-overlay checks ran on a disposable overlay (see REPORT for the scope).

RPi image `eblocker-rpi-4.4.0.20261222054000-arm64.img.xz` is 1,061,158,412 B
(1012.0 MiB compressed; raw 7,054,819,328 B) with SHA-256
`04469cc29273a305c5aa1ab821e2e1fd95b318a888b5c618abd3e7508c5d1713`;
offline/chroot verification **210/210 OK** (no hardware boot of the new image
file was performed). The Pi 4 hardware was updated in place to
`4.4.0.20261222054000` and passed **74/74** checks (5-upgrade APT run of the
four app packages plus lists; features 1-3 verified via direct ICAP 19/19,
HTTP/ICAP live 11/11 and HTTPS bump/CA 6/6; regression CoreDNS 14/14, Secure
DNS 8/8, filter 16/16, ICAP final series < 20 ms, UI/E2E 20 pass/1 skip/0
fail, Backup v7 8/8; 0 failed units/OOM). The three HTTPS Shield features
were activated and left active: `content-blocker=STANDARD`,
`media-adblock=true`, `download-protection=STANDARD` (API+Redis+UI; active
smoke checks 4/4, pages 7/7, E2E 20 pass/1 skip/0 fail). The temporary test
device was removed and the 12 existing devices including the S26 Ultra were
preserved. The 4.3.2 and 4.2.0 RPi images were retained; the 4.3.1 image was
removed (`rpi/SHA256SUMS` lists 4.4.0 + 4.3.2). The context folder holds the
4.4.0 and 4.2.0 RPi copies; the context copy of the 4.3.1 image was removed.

The superseded VM build `4.3.2.20261222033311` (`qcow2`/`vdi`/`vmdk`) was
removed after the final 4.4.0 build was verified; its hashes and pre-cleanup
listings are preserved in
`/var/lib/eblocker-vm/evidence/4.4.0/vm-image-final/build/`. Its chat-context
qcow2 copy was removed during final release/context cleanup (the context
manifest was updated to the four 4.4.0/4.2.0 entries). (Earlier 4.3.1 and
4.3.0 VM builds were removed previously.)

Retained previous artifacts (not deleted; not part of the current
`artifacts/SHA256SUMS` and present in `/var/lib/eblocker-vm/images/`; the
4.2.0 qcow2/RPi files are also in the context folder, while the 4.3.2 RPi
image is only under `/var/lib/eblocker-vm/images/rpi/`):

| File | Size | SHA-256 |
| --- | --- | --- |
| `eblocker-vm-4.2.0.20261221103325-amd64.qcow2` | 1,334,312,960 B | `f086640fd227ca3926b43a8323d5c5556f08a0119db42d075d5ec38bfaf1e1b5` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vdi` | 3,128,988,160 B | `7487aa9d891147805b44949196b8752fee809d1226b4eea9d582d3a15529dd1e` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vmdk` | 1,301,050,880 B | `d8c13c84d402e6f8e7fde719e0ec3756055e16c5ef4802b004d38f981cf169f1` |
| `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` | 1,047,816,224 B | `bc76e37136e9e461ecf025411dc476539e18e9aba4d24a3f7eac6e855e027d67` |
| `eblocker-rpi-4.3.2.20261222033311-arm64.img.xz` | 1,063,147,576 B | `50b81aa5747a7abb5f25a764bdc9ae4dadf5a3e83c6971a7179b6c174e2e6c92` |

(Reason: instruction to keep the 4.2.0 images, and the 4.3.2 RPi image was
kept as the previous release; the retained VM hashes and the pre-task context
manifest are also preserved in
`/var/lib/eblocker-vm/evidence/4.4.0/vm-image-final/build/`; the RPi 4.3.2
hash is documented in `docs/RASPBERRY_PI_IMAGE.md`.)

Rebuild the VM image with `tools/vm/build-vm-image.sh` using
`TMPDIR=/var/lib/eblocker-vm/tmp` and
`EBLOCKER_EXPECTED_VERSION=4.4.0.20261222054000` (see
[docs/VM_IMAGE.md](../docs/VM_IMAGE.md)).
