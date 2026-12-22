# Release image artifacts

The distributable final 4.5.0 VM images — app build `4.5.0.20261222192856`
(lists `3.1.0~daily+20261222193309`, `eblocker-coredns` `0.9-7` rebuilt by
the release workflow, `eblocker-squid`/`-common` `7.2-2`,
`eblocker-network-tools` `2.4.5`, Unbound `1.17.1-2+deb12u4`) — are **not
committed to git** (binary images of 1.2–3.0 GiB each). They live in:

* `/var/lib/eblocker-vm/images/`: VM images (`qcow2`, `vdi`, `vmdk`) and
  `SHA256SUMS` (current 4.5.0 images plus the retained legacy 4.2.0 images;
  the superseded 4.4.1 VM images were removed);
* `/var/lib/eblocker-vm/images/rpi/`: Raspberry Pi ARM64 images and
  `SHA256SUMS` (managed/documented separately in
  [docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md); the current
  RPi image is `eblocker-rpi-4.5.0.20261222192856-arm64.img.xz`, with the
  previous `4.4.1.20261222173649` and legacy `4.2.0.20261221103325` images
  retained alongside it; the superseded 4.4.0 image was removed;
  `rpi/SHA256SUMS` has two lines covering 4.5.0 and 4.4.1);
* the chat context folder
  `/root/.config/openchamber/chats/2026-12-18/session-e72c6495-acb8-4b1b-b32c-e0f56216e3bf/`:
  a copy of `eblocker-vm-4.5.0.20261222192856-amd64.qcow2`, the retained
  legacy `eblocker-vm-4.2.0.20261221103325-amd64.qcow2`, a copy of the
  `eblocker-rpi-4.5.0.20261222192856-arm64.img.xz` image, the retained legacy
  `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` image and a matching
  4-line `SHA256SUMS` (`sha256sum -c` OK: VM 4.5.0 qcow2, VM 4.2.0 qcow2,
  RPi 4.5.0, RPi 4.2.0); the superseded context copies of the 4.4.1 VM
  qcow2 and the RPi 4.4.1 image were removed. The RPi 4.4.1 image remains
  only under `/var/lib/eblocker-vm/images/rpi/` (retained as the previous
  release, not copied into the chat context folder). The combined 4-line
  list for the current release artifacts is `artifacts/SHA256SUMS` below
  (VM qcow2/vdi/vmdk + RPi 4.5.0).

Combined checksums (`artifacts/SHA256SUMS`, 4 lines; RPi image details in
[docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md)):

| File | Location | Size | SHA-256 |
| --- | --- | --- | --- |
| `eblocker-vm-4.5.0.20261222192856-amd64.qcow2` | `/var/lib/eblocker-vm/images/` (+ chat context copy) | 1,356,201,984 B (1.26 GiB) | `deb83781abf7289e0ca6d8b22541d77544231211d21eb9f4df06ac9aa9a4b7b6` |
| `eblocker-vm-4.5.0.20261222192856-amd64.vdi` | `/var/lib/eblocker-vm/images/` | 3,169,882,624 B (2.95 GiB) | `8d446af1e0f9ec8edadf0651bd92490cc610fbdb88eed152f25654f70bda7277` |
| `eblocker-vm-4.5.0.20261222192856-amd64.vmdk` | `/var/lib/eblocker-vm/images/` | 1,322,249,216 B (1.23 GiB) | `8ca94b149c6652d3ec140bd1b3e0e1c2d0dc229f9c9d7a5147b9ad23ea897ebb` |
| `eblocker-rpi-4.5.0.20261222192856-arm64.img.xz` | `/var/lib/eblocker-vm/images/rpi/` (+ chat context copy) | 1,067,177,552 B (1,017.7 MiB; raw 7,054,819,328 B / 6,728.0 MiB) | `71c6add352431ce0a57c2ba19a40208822fe6b646a3d109a56a02342cb5eb25b` |

VM images: 9 GiB virtual disk (`9,663,676,416` bytes), standalone (no backing
file), all three formats pass `sha256sum -c SHA256SUMS` and `qemu-img check`
("No errors were found on the image"). The fresh-overlay verification
**PASS** on a 4 GB overlay (21/21 first boot, 20/20 post-reboot, guest-state
invariants **99/99** pre/pre-reboot/post and **100/100** final; **0 failed
units**, 0 OOM; `unbound-resolvconf` masked/inactive and `/etc/default/unbound`
with `RESOLVCONF=false`; services icapserver, squid, certvalidator,
eblocker-coredns, unbound, eblocker-tls-forwarder, **eblocker-quic-proxy**,
redis-server, arpread, arpwrite; lists `20261222193309`; Squid listeners
3128/3130/**3132 `macssl`** and QUIC proxy UDP `:3140`; IPv4/IPv6 NAT rules
UDP/443→3140 and MAC-based IPv6 TCP/443→3132 plus INPUT-3132 protection with
no FORWARD UDP/443 rejects; CoreDNS 0.9-7 NXDOMAIN for
`use-application-dns.net` (A/AAAA/HTTPS/SVCB/TXT/ANY) + all 26 curated
DoH/DoT provider domains/subdomains while normal domains resolve; IPv4/IPv6
port-853 REJECT rules in FORWARD/INPUT before ACCEPT, no port-853 rules in
OUTPUT; hostname DoT/DoH configs with CoreDNS bootstrap and live
DNSSEC/DoT/DoH; Secure DNS 14/14 incl. 12/12 invalid configs HTTP 400;
**4.5.0 feature checks pre and post**: QUIC/HTTP3-MITM **14/14** (11 requests,
dynamic eBlocker-CA leaves verified, allowed page, filter/content blocks,
YouTube/Twitch media-adblock, no-SNI/ECH rejection, 421 mismatch, ICAP
`X-Client-IP` + session/device attribution), ZIP archive scan **9/9**
(stored/deflated/nested EICAR blocked, harmless ZIP byte-identical, rendered
HTML EICAR allowed, binary/HTML attachment blocked, PDF allowed), Twitch
native/legacy dummy **9/9** (no fetch metadata → 200 1-pixel-SVG instead of
307 `about:blank`; fetch metadata cases stay 307), VirusTotal disabled/no-key
**2/2** (key file absent, no VT requests/uploads), MAC/Squid firewall
**7/7**; HTTPS Shield live **48/48** and 4.4.1-fix regression **48/48** pre
and post via real Squid/ICAP/TLS-forwarder; Shield settings page
`#!/https/shield` with 3 feature cards, API defaults `OFF/false/OFF` and
14/14 invalid requests HTTP 400; Splash/Message-Center 4.5.0 EN/DE with
three 4.5.0 highlights (QUIC/HTTP3-MITM, IPv6/MAC/Squid macssl,
ZIP/VirusTotal/Twitch) and `v4.5.0` link; navigation **42/42** pre/post and
functional UI **6/6**; API smoke 13/13; persistence over a real reboot; ICAP
`OPTIONS` **300/300** pre and post (3 passes × 100, 32 dedicated
`icap-transaction-*` threads, 0 event-loop TLS-forwarder stacks, 0 rejected
executions); ICAP TLS-forwarder 15/15 and live 200/400; filter smoke 15/15
pre/post; Backup v7 12/12; E2E **20 passed, 1 skipped, 0 failed**) applies to
build **`4.5.0.20261222192856`**; evidence:
`/var/lib/eblocker-vm/evidence/4.5.0/vm-image-final/REPORT.md`.

Included changes of this build (commits on `main` @ `4ada9145`, tag
`v4.5.0`): QUIC/HTTP3-MITM (new Go daemon `eblocker-quic-proxy`, UDP/443
NAT redirect to `:3140` for SSL devices, dynamic eBlocker-CA leaves,
ICAP filtering/media-adblock/content-blocker, upstream fallback), MAC-based
IPv6 firewall rules and Squid `macssl` port `3132` (Windows PC / IPv6
temporary-address bypass fix), recursive ZIP archive inspection, optional
VirusTotal SHA-256 lookup (API v3, key via property/environment/key file,
cache/rate limit/fail-open, no upload), Twitch native/legacy stream crash fix
(200 dummy response instead of 307 `about:blank`), UI/Splash/Message-Center
4.5.0 and the dynamic VM build version guard; all 4.4.1/4.4.0/4.3.x
protections (Twitch-auth KPSDK exemption, AutoTrustApp repeated TLS reset
evidence, tracking-link/EICAR/ForwardDecision fixes, HTTPS Shield
content/header blocker, media ad-blocking, download protection, DHCP device
names, CoreDNS/DoT/DoH/port-853 protections, hostname DoT/DoH servers,
TLS-forwarder event-loop isolation, UI/`ERR_ICAP_FAILURE` fixes) remain
included. Fresh-image note: before SSL/CA initialization the image has no
`eblocker.cert`/`eblocker.key`; `eblocker-quic-proxy` therefore retried 10
times on the very first boot (0 failed units, no listener) until SSL was
enabled and the service restarted; after a real reboot with the persisted CA
it started cleanly (`NRestarts=0`, UDP `:3140`). Build-script note: the
4.5.0 dynamic version guard (`^4\.5\.0\.[0-9]{14}$` derived from
`eblocker-parent/pom.xml`; the RPi builder already used the generic
`^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]{14}$`) was in place, but the final VM image
build used a temporary external copy of `tools/vm/build-vm-image.sh` with
harness-only fixes because of two observed races (SSH `vm_ssh` without
wall-clock timeout during cloud-init reboot and the QUIC listener check
running before SSL/CA creation; patch saved in the evidence directory,
temporary copy deleted). The repository script was not changed; follow-ups
are recommended in [docs/VM_IMAGE.md](../docs/VM_IMAGE.md)

Release `v4.5.0` (annotated tag `v4.5.0` on `4ada9145`, published latest on
2026-12-22T19:43:43Z) was built and published by the artifact-free `Release
packages` workflow via a temporary staging draft release and cleanup; run
`51148696374` was `completed/success` through all jobs including Publish and
Cleanup, and Verify run `51148694216` was `completed/success`; both runs
created/used no Actions artifacts (`total_count=0`). The release carries
**13 assets** = 12 `.deb` files + `SHA256SUMS` (`4.5.0.20261222192856` app
packages: baseconfig, certificate-validator, icapserver, ui; lists
`3.1.0~daily+20261222193309` — GitHub normalizes `~` to `.` in the hosted
asset name, canonicalized in `final-release-4.5.0`; network-tools `2.4.5`
amd64/arm64; CoreDNS `0.9-7` amd64/arm64 rebuilt by the workflow; Squid
`7.2-2` amd64/arm64; Squid-common `7.2-2` all) and was synchronized into the
signed multiarch APT repository (9 packages per architecture, 12 pool
`.deb` files byte-identical to the release, old 4.4.1 app/lists packages
replaced, `gpgv` key `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA +
ZeroSSL verified; `/var/lib/eblocker-vm/debs` holds the 12 packages +
`SHA256SUMS`; see [docs/APT_SERVER.md](../docs/APT_SERVER.md)). Release-build
verification recorded **2940** Java tests (2859 `eblocker-icapserver` + 81
`eblocker-certificate-validator`; 0 failures, 0 errors, 7 skipped including
the opt-in live VirusTotal test and 6 pre-existing skips), Go QUIC proxy
**47** test functions / **100** test+subtest events (static amd64/arm64
binaries), UI **513** tests in **39** files, typecheck, C **12/12** and CI
helper tests **8+5+8**; reports go to the job summary/logs (optional
`EBLOCKER_CI_REPORT_DIR`) without Actions artifacts. GitHub Release assets
use a separate storage pool from Actions artifacts, so the former Actions
artifact quota does not affect Verify or Release (see
[.github/workflows](../.github/workflows) and
[docs/GITHUB_ACTIONS.md](../docs/GITHUB_ACTIONS.md)). Proxmox VM 106 was
updated and verified separately (**55/55** including 5-package update,
auto-reboot 24.0 s, reboot 26.5 s, 0 failed units, QUIC proxy active with
`NRestarts=0`, Squid 3130+3132, IPv4 UDP/443→3140, IPv6 MAC rules/INPUT-3132,
no FORWARD UDP/443 rejects; QUIC 14/14, ZIP 9/9, Twitch 4/4, optional
VirusTotal 7/7 with temporary key never logged, 4.4.1 regression checks,
cleanup OFF/false/OFF and 15 devices/17 users; evidence
`/var/lib/eblocker-vm/evidence/4.5.0/vm106-final/REPORT.md`). The Pi 4 and
RPi image were verified separately (**131/131** live including 5-upgrade APT
update, reboot, 10 core services incl. `eblocker-quic-proxy`, Squid
3132/`macssl`, firewall rules, Twitch native 200 dummy, ZIP STANDARD+STRICT,
VirusTotal key securely provisioned (`0600 icapd:icapd`, valid key accepted,
clean candidate not blocked, key never logged), CoreDNS 14/14, Secure DNS
8/8, port 853, ICAP < 20 ms, filter 16/16, UI navigation 41/41, E2E 20 pass/
1 skip/0 fail, Backup v7 8/8, APT LAN-CA/ZeroSSL, test device/user removed,
12 existing devices preserved incl. S26 `sslEnabled=false` and Ugreen sole
`sslEnabled=true`, baseline `STANDARD/true/STANDARD`; and **237/237**
offline/chroot checks including 12 new 4.5.0 checks; evidence
`/var/lib/eblocker-vm/evidence/4.5.0/rpi-final/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.5.0/rpi-image-final/REPORT.md`). All
fresh-overlay checks ran on a disposable overlay (see REPORT for the scope).

RPi image `eblocker-rpi-4.5.0.20261222192856-arm64.img.xz` is
1,067,177,552 B (1,017.7 MiB compressed; raw 7,054,819,328 B / 6,728.0 MiB,
raw SHA-256 `c48b4f4c647ec6c20d947cafed0c76a6ab1cf33655270be34a7f531fbab6d2cd`)
with SHA-256
`71c6add352431ce0a57c2ba19a40208822fe6b646a3d109a56a02342cb5eb25b`;
offline/chroot verification **237/237 OK** (all 225 prior checks plus 12 new
4.5.0 checks for QUIC proxy dispatcher/binaries/unit, Squid `macssl` 3132,
ZIP/VirusTotal/Twitch jar classes, Netty QUIC jars, service enablement and
4.5.0 UI texts; no hardware boot of the new image file was performed). The
Pi 4 hardware was updated in place to `4.5.0.20261222192856` and passed
**131/131** checks (5-upgrade APT run of the four app packages plus lists;
VirusTotal key provisioned at `/opt/eblocker-icap/keys/virustotal.key` with
`0600 icapd:icapd` and left in place; 0 failed units/OOM; 10 core services
active). The temporary test device and user were removed and the 12 existing
devices including the S26 Ultra were preserved; the Pi baseline
`STANDARD/true/STANDARD` and `ssl_enabled=true` were restored. The 4.4.1 and
4.2.0 RPi images were retained; the 4.4.0 image was removed
(`rpi/SHA256SUMS` lists 4.5.0 + 4.4.1; the 4.2.0 image is kept in the
directory but not listed in the manifest). The context folder holds the
4.5.0 and 4.2.0 RPi copies; the superseded context copy of the RPi 4.4.1
image was removed (the 4.4.1 image remains in the product directory only).

The superseded VM build `4.4.1.20261222173649` (`qcow2`/`vdi`/`vmdk`) was
removed after the final 4.5.0 build was verified; its pre-cleanup listing is
preserved in
`/var/lib/eblocker-vm/evidence/4.5.0/vm-image-final/build/pre-images-SHA256SUMS.txt`
and the historical 4.4.1 verification record in
[docs/VM_IMAGE.md](../docs/VM_IMAGE.md) /
[docs/VM_LATEST_BUILD_VERIFICATION.md](../docs/VM_LATEST_BUILD_VERIFICATION.md).
Its chat-context qcow2 copy and the RPi 4.4.1 context copy were removed
during final release/context cleanup (the context manifest was updated to
the four 4.5.0/4.2.0 entries). The superseded RPi `4.4.0.20261222054000`
image was removed from `/var/lib/eblocker-vm/images/rpi/` as well (retention:
4.2.0 legacy + 4.4.1 previous + 4.5.0). (Earlier 4.4.0 VM, 4.3.2/4.3.1/4.3.0
VM builds and 4.3.2/4.3.1/4.3.0 RPi builds were removed previously; pre-RPi
listing in
`/var/lib/eblocker-vm/evidence/4.5.0/rpi-image-final/rpi/image-retention-before.txt`.)

Retained previous artifacts (not deleted; not part of the current
`artifacts/SHA256SUMS` and present in `/var/lib/eblocker-vm/images/` or
`/var/lib/eblocker-vm/images/rpi/`; the 4.2.0 qcow2/RPi files are also in
the context folder, while the 4.4.1 RPi image is only in the product
directory):

| File | Size | SHA-256 |
| --- | --- | --- |
| `eblocker-vm-4.2.0.20261221103325-amd64.qcow2` | 1,334,312,960 B | `f086640fd227ca3926b43a8323d5c5556f08a0119db42d075d5ec38bfaf1e1b5` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vdi` | 3,128,988,160 B | `7487aa9d891147805b44949196b8752fee809d1226b4eea9d582d3a15529dd1e` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vmdk` | 1,301,050,880 B | `d8c13c84d402e6f8e7fde719e0ec3756055e16c5ef4802b004d38f981cf169f1` |
| `eblocker-rpi-4.4.1.20261222173649-arm64.img.xz` | 1,047,362,372 B | `b3f4962f630a09c827db88abf035b5c07886e4c93a4f7e126c25dc805f761296` |
| `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` | 1,047,816,224 B | `bc76e37136e9e461ecf025411dc476539e18e9aba4d24a3f7eac6e855e027d67` |

(Reason: keep the 4.2.0 legacy images and the previous 4.4.1 RPi image; the
removed 4.4.1 VM hashes and the pre-task context manifest are preserved in
`/var/lib/eblocker-vm/evidence/4.5.0/vm-image-final/build/pre-images-SHA256SUMS.txt`,
`pre-images-dir-SHA256SUMS.txt` and `pre-context-SHA256SUMS.txt`. The
removed 4.4.0 RPi image hash `04469cc2…1713` and earlier history remain in
[docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md) and the 4.4.1
artifact records.)

Rebuild the VM image with `tools/vm/build-vm-image.sh` using
`TMPDIR=/var/lib/eblocker-vm/tmp` and
`EBLOCKER_EXPECTED_VERSION=4.5.0.20261222192856`; the version guard is
derived from `eblocker-parent/pom.xml` (`^4\.5\.0\.[0-9]{14}$`). See
[docs/VM_IMAGE.md](../docs/VM_IMAGE.md) for the temporary-copy workaround
used for the final 4.5.0 image build and the recommended follow-up fixes for
the SSH timeout and QUIC pre-CA listener verification races.
