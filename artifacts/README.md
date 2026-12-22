# Release image artifacts

The distributable final 4.4.1 VM images — app build `4.4.1.20261222173649`
(lists `3.1.0~daily+20261222174054`, `eblocker-coredns` `0.9-7` rebuilt by
the release workflow, `eblocker-squid`/`-common` `7.2-2`,
`eblocker-network-tools` `2.4.5`, Unbound `1.17.1-2+deb12u4`) — are **not
committed to git** (binary images of 1.2–3.0 GiB each). They live in:

* `/var/lib/eblocker-vm/images/`: VM images (`qcow2`, `vdi`, `vmdk`) and
  `SHA256SUMS` (current 4.4.1 images plus the retained legacy 4.2.0 images;
  the superseded 4.4.0 VM images were removed);
* `/var/lib/eblocker-vm/images/rpi/`: Raspberry Pi ARM64 images and
  `SHA256SUMS` (managed/documented separately in
  [docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md); the current
  RPi image is `eblocker-rpi-4.4.1.20261222173649-arm64.img.xz`, with the
  previous `4.4.0.20261222054000` and legacy `4.2.0.20261221103325` images
  retained alongside it; the superseded 4.3.2 image was removed;
  `rpi/SHA256SUMS` has two lines covering 4.4.1 and 4.4.0);
* the chat context folder
  `/root/.config/openchamber/chats/2026-12-18/session-e72c6495-acb8-4b1b-b32c-e0f56216e3bf/`:
  a copy of `eblocker-vm-4.4.1.20261222173649-amd64.qcow2`, the retained
  legacy `eblocker-vm-4.2.0.20261221103325-amd64.qcow2`, a copy of the
  `eblocker-rpi-4.4.1.20261222173649-arm64.img.xz` image, the retained legacy
  `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` image and a matching
  4-line `SHA256SUMS` (`sha256sum -c` OK: VM 4.4.1 qcow2, VM 4.2.0 qcow2,
  RPi 4.4.1, RPi 4.2.0); the superseded context copies of the 4.4.0 VM
  qcow2 and the RPi 4.4.0 image were removed. The RPi 4.4.0 image lives only
  under `/var/lib/eblocker-vm/images/rpi/` (it is retained there as the
  previous release, not copied into the chat context folder). The combined
  4-line list for the current release artifacts is `artifacts/SHA256SUMS`
  below (VM qcow2/vdi/vmdk + RPi 4.4.1).

Combined checksums (`artifacts/SHA256SUMS`, 4 lines; RPi image details in
[docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md)):

| File | Location | Size | SHA-256 |
| --- | --- | --- | --- |
| `eblocker-vm-4.4.1.20261222173649-amd64.qcow2` | `/var/lib/eblocker-vm/images/` (+ chat context copy) | 1,353,449,472 B (1.26 GiB) | `474c4d11b2863e12ae9b19ec8bef68f5254f149e0e9363e33f1f7ad1e56280c3` |
| `eblocker-vm-4.4.1.20261222173649-amd64.vdi` | `/var/lib/eblocker-vm/images/` | 3,176,174,080 B (2.96 GiB) | `a7a135c8d2ca627ef397ec60f8c2aae6d07ddb991b7f1edcb859ea3f250d58c6` |
| `eblocker-vm-4.4.1.20261222173649-amd64.vmdk` | `/var/lib/eblocker-vm/images/` | 1,319,833,600 B (1.23 GiB) | `5a6f3954c3694fdfa458118abc9d6fc508b933e570e1bae7d834a767ae1e7a6e` |
| `eblocker-rpi-4.4.1.20261222173649-arm64.img.xz` | `/var/lib/eblocker-vm/images/rpi/` (+ chat context copy) | 1,047,362,372 B (998.8 MiB; raw 7,054,819,328 B) | `b3f4962f630a09c827db88abf035b5c07886e4c93a4f7e126c25dc805f761296` |

VM images: 9 GiB virtual disk (`9,663,676,416` bytes), standalone (no backing
file), all three formats pass `sha256sum -c SHA256SUMS` and `qemu-img check`
("No errors were found on the image"). The fresh-overlay verification
**PASS** on a 4 GB overlay (21/21 first boot, 20/20 post-reboot, guest-state
invariants 78/78 pre/pre-reboot/post and 79/79 final; **0 failed units**, 0
OOM; `unbound-resolvconf` masked/inactive and `/etc/default/unbound` with
`RESOLVCONF=false`; services icapserver, squid, certvalidator,
eblocker-coredns, unbound, eblocker-tls-forwarder, redis-server, arpread,
arpwrite; lists `20261222174054`; CoreDNS 0.9-7 NXDOMAIN for
`use-application-dns.net` (A/AAAA/HTTPS/SVCB/TXT/ANY) + all 26 curated
DoH/DoT provider domains/subdomains while normal domains resolve; IPv4/IPv6
port-853 REJECT rules in FORWARD/INPUT (TCP tcp-reset, UDP port-unreachable)
before ACCEPT, no port-853 rules in OUTPUT; hostname DoT/DoH configs with
CoreDNS bootstrap and live DNSSEC/DoT/DoH; Secure DNS 14/14 incl. 12/12
invalid configs HTTP 400; UI/API smoke with 42/42 routes and 6/6 functional
pre/post; Splash/Message-Center 4.4.1 EN/DE with three 4.4.1 highlights and
`v4.4.1` link; HTTPS Shield settings page `#!/https/shield`; HTTPS Shield
API defaults `OFF/false/OFF` and 14/14 invalid requests HTTP 400; **48/48**
HTTPS Shield/4.4.1 checks pre and post via real Squid/ICAP/TLS-forwarder,
including the Twitch-auth KPSDK exemption (allowed exact `k.twitchcdn.net`
auth requests, negative cases blocked, header/cookie rules unchanged),
rendered-HTML EICAR exemption with HTML attachment/binary EICAR still
blocked, ForwardDecision PASS live flow without tracking-link loop,
AutoTrustApp repeated TLS-reset evidence with single-reset pending and
blocked-domain guard; persistence over a real reboot; ICAP `OPTIONS`
**300/300** pre and post (3 passes × 100, 32 dedicated `icap-transaction-*`
threads, 0 event-loop TLS-forwarder stacks, 0 rejected executions); ICAP
TLS-forwarder 15/15 and live 200/400; filter smoke **15/15** pre/post;
Backup v7 **12/12**; E2E **20 passed, 1 skipped, 0 failed**) applies to
build **`4.4.1.20261222173649`**; evidence:
`/var/lib/eblocker-vm/evidence/4.4.1/vm-image-final/REPORT.md`. Included
changes of this build (commits on `main` @ `3082f6fd`, tag `v4.4.1`):
Twitch-auth KPSDK content-blocker exemption (`b16b1265`, `d798f6e6`),
repeated TLS-reset evidence in AutoTrustApp (`698eb83e`), tracking-link
loop/EICAR/ForwardDecision PASS fixes (`4d0b92d9`), version bump
(`7cb8e02f`) and Splash/Release-Notes 4.4.1 (`3082f6fd`), on top of the
4.4.0 network-wide HTTPS content/header blocker, experimental
YouTube/Twitch/same-domain media ad-blocking and HTTPS download/content
protection, the 4.3.2 automatic device names from DHCP host names
(`eblocker-network-tools` 2.4.5), the 4.3.1 CoreDNS 0.9-7 DoH/DoT bypass
protection, IPv4/IPv6 client port-853 blocking, hostname-based DoT/DoH
servers with CoreDNS bootstrap resolver, dashboard/DNS diagnostics, and the
4.3.0 ICAP/TLS-forwarder event-loop isolation, UI style/`ERR_ICAP_FAILURE`
fixes, blocker timeout 180 s and CoreDNS 0.9-6 `unbound-resolvconf` mask /
HTTP 400 secure-DNS fix.

Release `v4.4.1` (annotated tag `v4.4.1` on `3082f6fd`, published latest on
2026-12-22) was built and published by the artifact-free `Release packages`
workflow via a temporary staging draft release and cleanup; run `51124538413`
was `completed/success` through all jobs including Publish and Cleanup, and
Verify run `51124528360` was `completed/success`; both runs created/used no
Actions artifacts (`total_count=0`). The release carries **13 assets** = 12
`.deb` files + `SHA256SUMS` (`4.4.1.20261222173649` app packages: baseconfig,
certificate-validator, icapserver, ui; lists
`3.1.0~daily+20261222174054` — GitHub normalizes `~` to `.` in the hosted
asset name, canonicalized in `final-release-4.4.1`; network-tools `2.4.5`
amd64/arm64; CoreDNS `0.9-7` amd64/arm64 rebuilt by the workflow; Squid
`7.2-2` amd64/arm64; Squid-common `7.2-2` all) and was synchronized into the
signed multiarch APT repository (9 packages per architecture, 12 pool
`.deb` files byte-identical to the release, old 4.4.0 apps replaced, `gpgv`
key `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA + ZeroSSL verified;
`/var/lib/eblocker-vm/debs` holds the 12 packages + `SHA256SUMS`; see
[docs/APT_SERVER.md](../docs/APT_SERVER.md)). Release-build verification
recorded 2889 Java tests (2808 icapserver + 81 certificate-validator; 0
failures, 0 errors, 6 pre-existing skipped), UI 513 tests in 39 files,
typecheck, C 12/12 and CI helper tests 8+5; reports go to the job
summary/logs (optional `EBLOCKER_CI_REPORT_DIR`) without Actions artifacts.
GitHub Release assets use a separate storage pool from Actions artifacts, so
the former Actions artifact quota does not affect Verify or Release (see
[.github/workflows](../.github/workflows) and
[docs/GITHUB_ACTIONS.md](../docs/GITHUB_ACTIONS.md)). Proxmox VM 106 was
updated and verified separately (**60/60** including 5-package update,
Twitch KPSDK live/synthetic checks, EICAR HTML/ForwardDecision PASS,
AutoTrustApp repeated resets, regressions CoreDNS/port 853/Secure DNS/
hostname/ICAP/TLS-forwarder/filter 52/52/domain 10/10/Backup v7/APT/UI
20/1/0/nav 42/42, 0 failed units, cleanup OFF/false/OFF and 15 devices/17
users; evidence `/var/lib/eblocker-vm/evidence/4.4.1/vm106-final/REPORT.md`).
The Pi 4 and RPi image were verified separately (**134/134** live incl.
Twitch 28 direct-ICAP cases + header/cookie live, EICAR HTML/attachment +
live HTTP 4/4, AutoTrust evidence/VM106 reference, CoreDNS 14/14, Secure DNS
8/8, port 853, ICAP < 20 ms, filter 16/16, UI nav 41/41, E2E 20 pass/1
skip/0 fail, Backup v7 8/8, APT LAN-CA/ZeroSSL, test device/user removed,
12 existing devices preserved incl. S26 `sslEnabled=false` and Ugreen sole
`sslEnabled=true`, baseline `STANDARD/true/STANDARD`; and **225/225**
offline/chroot checks; evidence
`/var/lib/eblocker-vm/evidence/4.4.1/rpi-final/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.4.1/rpi-image-final/REPORT.md`). All
fresh-overlay checks ran on a disposable overlay (see REPORT for the scope).

RPi image `eblocker-rpi-4.4.1.20261222173649-arm64.img.xz` is
1,047,362,372 B (998.8 MiB compressed; raw 7,054,819,328 B / 6,728.0 MiB)
with SHA-256
`b3f4962f630a09c827db88abf035b5c07886e4c93a4f7e126c25dc805f761296`;
offline/chroot verification **225/225 OK** (all 210 prior checks plus 15 new
4.4.1 checks for the Twitch/EICAR/ForwardDecision/AutoTrustApp markers and
4.4.1 UI texts; no hardware boot of the new image file was performed). The
Pi 4 hardware was updated in place to `4.4.1.20261222173649` and passed
**134/134** checks (5-upgrade APT run of the four app packages plus lists;
4.4.1 fixes verified via direct ICAP/HTTP/UI/API as above; regression
CoreDNS 14/14, Secure DNS 8/8, port 853, ICAP final series < 20 ms, filter
16/16, UI/E2E 20/1/0, Backup v7 8/8; 0 failed units/OOM). The temporary
test device and user were removed and the 12 existing devices including the
S26 Ultra were preserved; the Pi baseline `STANDARD/true/STANDARD` and
`ssl_enabled=true` were restored. The 4.4.0 and 4.2.0 RPi images were
retained; the 4.3.2 image was removed (`rpi/SHA256SUMS` lists 4.4.1 +
4.4.0; the 4.2.0 image is kept in the directory but not listed in the
manifest). The context folder holds the 4.4.1 and 4.2.0 RPi copies; the
superseded context copy of the RPi 4.4.0 image was removed (the 4.4.0 image
remains in the product directory only).

The superseded VM build `4.4.0.20261222054000` (`qcow2`/`vdi`/`vmdk`) was
removed after the final 4.4.1 build was verified; its pre-cleanup listing is
preserved in
`/var/lib/eblocker-vm/evidence/4.4.1/vm-image-final/build/pre-images-SHA256SUMS.txt`
and the historical 4.4.0 verification record in
[docs/VM_IMAGE.md](../docs/VM_IMAGE.md) /
[docs/VM_LATEST_BUILD_VERIFICATION.md](../docs/VM_LATEST_BUILD_VERIFICATION.md).
Its chat-context qcow2 copy was removed during final release/context cleanup
(the context manifest was updated to the four 4.4.1/4.2.0 entries). (Earlier
4.3.2, 4.3.1 and 4.3.0 VM builds were removed previously.)

Retained previous artifacts (not deleted; not part of the current
`artifacts/SHA256SUMS` and present in `/var/lib/eblocker-vm/images/` or
`/var/lib/eblocker-vm/images/rpi/`; the 4.2.0 qcow2/RPi files are also in
the context folder, while the 4.4.0 RPi image is only in the product
directory):

| File | Size | SHA-256 |
| --- | --- | --- |
| `eblocker-vm-4.2.0.20261221103325-amd64.qcow2` | 1,334,312,960 B | `f086640fd227ca3926b43a8323d5c5556f08a0119db42d075d5ec38bfaf1e1b5` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vdi` | 3,128,988,160 B | `7487aa9d891147805b44949196b8752fee809d1226b4eea9d582d3a15529dd1e` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vmdk` | 1,301,050,880 B | `d8c13c84d402e6f8e7fde719e0ec3756055e16c5ef4802b004d38f981cf169f1` |
| `eblocker-rpi-4.4.0.20261222054000-arm64.img.xz` | 1,061,158,412 B | `04469cc29273a305c5aa1ab821e2e1fd95b318a888b5c618abd3e7508c5d1713` |
| `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` | 1,047,816,224 B | `bc76e37136e9e461ecf025411dc476539e18e9aba4d24a3f7eac6e855e027d67` |

(Reason: instruction to keep the 4.2.0 images and the previous 4.4.0 RPi
image; the removed 4.4.0 VM hashes and the pre-task context manifest are
also preserved in
`/var/lib/eblocker-vm/evidence/4.4.1/vm-image-final/build/pre-images-SHA256SUMS.txt`,
`pre-context-SHA256SUMS.txt` and `pre-images-dir-SHA256SUMS.txt`. The
removed 4.3.2 RPi image hash remains documented in
[docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md).)

Rebuild the VM image with `tools/vm/build-vm-image.sh` using
`TMPDIR=/var/lib/eblocker-vm/tmp` and
`EBLOCKER_EXPECTED_VERSION=4.4.1.20261222173649` (note: the script at HEAD
still checks `^4.4.0.` in its version guard; the final 4.4.1 build used a
temporary external copy with that guard updated to `^4.4.1.`, see
[docs/VM_IMAGE.md](../docs/VM_IMAGE.md)).
