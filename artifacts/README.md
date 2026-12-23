# Release image artifacts

The distributable final 4.5.2 VM images — app build `4.5.2.20261223155000`
(lists `3.1.0~daily+20261223155209`, `eblocker-coredns` `0.9-7` rebuilt by
the release workflow, `eblocker-squid`/`-common` `7.2-2`,
`eblocker-network-tools` `2.4.5`, Unbound `1.17.1-2+deb12u4`) — are **not
committed to git** (binary images of 1.2–3.0 GiB each). They live in:

* `/var/lib/eblocker-vm/images/`: VM images (`qcow2`, `vdi`, `vmdk`) and
  `SHA256SUMS` (current 4.5.2 images plus the retained legacy 4.2.0 images;
  the superseded 4.5.1 VM images were removed);
* `/var/lib/eblocker-vm/images/rpi/`: Raspberry Pi ARM64 images and
  `SHA256SUMS` (managed/documented separately in
  [docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md); the current
  RPi image is `eblocker-rpi-4.5.2.20261223155000-arm64.img.xz`, with the
  previous `4.5.1.20261223032248` and legacy `4.2.0.20261221103325` images
  retained alongside it; the superseded 4.5.0 image was removed;
  `rpi/SHA256SUMS` has three lines covering 4.5.2, 4.5.1 and 4.2.0);
* the chat context folder
  `/root/.config/openchamber/chats/2026-12-18/session-e72c6495-acb8-4b1b-b32c-e0f56216e3bf/`:
  a copy of `eblocker-vm-4.5.2.20261223155000-amd64.qcow2`, the retained
  legacy `eblocker-vm-4.2.0.20261221103325-amd64.qcow2`, a copy of the
  `eblocker-rpi-4.5.2.20261223155000-arm64.img.xz` image, the retained legacy
  `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` image and a matching
  4-line `SHA256SUMS` (`sha256sum -c` OK: VM 4.5.2 qcow2, VM 4.2.0 qcow2,
  RPi 4.5.2, RPi 4.2.0); the superseded context copies of the 4.5.1 VM
  qcow2 and the RPi 4.5.1 image were removed. The RPi 4.5.1 image remains
  only under `/var/lib/eblocker-vm/images/rpi/` (retained as the previous
  release, not copied into the chat context folder). The combined 4-line
  list for the current release artifacts is `artifacts/SHA256SUMS` below
  (VM qcow2/vdi/vmdk + RPi 4.5.2).

Combined checksums (`artifacts/SHA256SUMS`, 4 lines; RPi image details in
[docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md)):

| File | Location | Size | SHA-256 |
| --- | --- | --- | --- |
| `eblocker-vm-4.5.2.20261223155000-amd64.qcow2` | `/var/lib/eblocker-vm/images/` (+ chat context copy) | 1,350,565,888 B (1.26 GiB) | `7180f715f9967061d30e990a91806f07b3eed65823904d05fa8faafcf91ddd3b` |
| `eblocker-vm-4.5.2.20261223155000-amd64.vdi` | `/var/lib/eblocker-vm/images/` | 3,149,959,680 B (2.93 GiB) | `b1278138c1f15c0397d00e568cad90974737baa7c90c29a39cb8f1b166a9851d` |
| `eblocker-vm-4.5.2.20261223155000-amd64.vmdk` | `/var/lib/eblocker-vm/images/` | 1,316,678,144 B (1.23 GiB) | `a7ee6456cc0c3ba1d41375a68b4877f74f8bbe25cad1f03eb54a232f084b9a6b` |
| `eblocker-rpi-4.5.2.20261223155000-arm64.img.xz` | `/var/lib/eblocker-vm/images/rpi/` (+ chat context copy) | 1,056,824,680 B (1,007.9 MiB; raw 7,054,819,328 B / 6,728.0 MiB) | `0b2db212c26fc2a3cfee78670e23fce4cdf06b2a924d40751c200ec1b81ed982` |

VM images: 9 GiB virtual disk (`9,663,676,416` bytes), standalone (no backing
file), all three formats pass `sha256sum -c SHA256SUMS` and `qemu-img check`
("No errors were found on the image"). The fresh-overlay verification
**PASS** on a 4 GB overlay (21/21 first boot, 20/20 post-reboot, guest-state
invariants **160/160** pre and **161/161** post/final; **0 failed units**, 0 OOM;
`unbound-resolvconf` masked/inactive and `/etc/default/unbound`
with `RESOLVCONF=false`; **411** packages; services icapserver, squid,
certvalidator, eblocker-coredns, unbound, eblocker-tls-forwarder,
**eblocker-quic-proxy**, redis-server, arpread, arpwrite; lists
`20261223155209`; Squid listeners 3128/3130/**3132 `macssl`** with active
`acl ipv4clients src ipv4` (no active `0.0.0.0/0` ACL rule, 0 `0.0.0.0/0`
warnings) and QUIC proxy UDP `:3140`; CoreDNS 0.9-7 NXDOMAIN canary + 26
curated providers, port-853 rules, hostname DoT/DoH with bootstrap and live
DNSSEC/DoT/DoH; Secure DNS **8/8** incl. invalid configs HTTP 400; **4.5.2
feature checks pre and post**: status filter API/UI EN+DE **PASS**, dark mode
across all 5 SPAs **PASS** (cookie/port persistence, system mode, no flash,
contrast ≥4.71:1), GitHub-CORS protocol check **PASS** (first-party asset 200,
third-party/spoofed 307, Origin evidence clean; the real-browser dynamic
import limitation is recorded below), HTTPS Shield live Feature 1–3 + ZIP +
Twitch + 4.4.1 fixes + GitHub-CORS **18/18** (58 requests) each, QUIC/HTTP3
**14/14** (11 requests), ZIP **9/9**, Twitch native **3** checks, VirusTotal
key API **11/11**, Backup v7 **15/15**, CoreDNS **6/6**, port 853 **5/5**,
ICAP OPTIONS **300/300**, UI E2E **20 pass/1 skip/0 fail**, navigation
**38/38**, functional UI **6/6**, API smoke **13/13**, real reboot and
persistence; evidence
`/var/lib/eblocker-vm/evidence/4.5.2/vm-image-final/REPORT.md`).

Included changes of this build (commits on `main` @ `3c3b2321`, tag
`v4.5.2`): Personal Device Firewall status filter (`4a87a17b`, merged in
`0181ed7d`: All/Allowed/Partially blocked/Blocked, facet counters, search
AND status, empty state, selection across filters, bulk actions), persistent
light/dark/system theme across all five Vue SPAs (`10ada35f`, merged in
`3e89bac6`; host-wide `eblocker-theme` cookie + localStorage fallback,
cross-port/focus sync, `/theme-init.js` early bootstrap, shared tokens, dark
filter styling fix `d93ba19e`), and the narrow GitHub first-party asset CORS
exception in HTTPS Shield (`6bf28321`, merged in `c398b305`; exact
`github.githubassets.com` HTTPS script requests with valid GitHub
Referer/Origin, fail-closed for missing/mismatched/spoofed values); all 4.5.1
features (VirusTotal key UI, Squid IPv6 `macssl` ACL fix), 4.5.0 features
(QUIC/HTTP3-MITM, MAC-based IPv6 firewall/Squid `macssl` 3132, recursive ZIP
inspection, optional VirusTotal SHA-256 lookup, Twitch native/legacy fix,
dynamic VM build guard) and 4.4.1/4.4.0/4.3.x protections remain included.
**Open product finding:** the GitHub-CORS fix works for initial/top-level
assets, but dynamic `import()` chunks from `github.githubassets.com` use an
asset-host Referer and are still blocked with `307 about:blank`: on VM 106
42 top-level scripts loaded while 52 chunks failed with CORS errors; on the
Pi 42/42 initial scripts loaded while 49 dynamic chunks failed. This remains
a follow-up (see VM 106 / Pi reports). Fresh-image notes:
`eblocker-quic-proxy` had 61 Missing-CA start attempts before SSL/CA creation
(0 failed units, no listener), started cleanly after `ssl-enable` + restart,
and had 0 Missing-CA attempts after a real reboot with persisted CA. The
Squid boot race (`ssl_crt_validator helpers are crashing too rapidly`, 15
post-reboot lines, 42 cumulative final) recovered automatically with 0 failed
units and 0 active `0.0.0.0/0` warnings. Build-script note: the dynamic
version guard (`^4\.5\.2\.[0-9]{14}$` derived from
`eblocker-parent/pom.xml`; the RPi builder uses the generic timestamp
pattern) was in place; the final 4.5.2 VM image build used a temporary
external copy of `tools/vm/build-vm-image.sh` with the same harness-only
fixes as 4.5.1 (cloud-init `status: done` wait, SSH `ServerAlive`/`timeout`
probes, no impossible pre-finalization QUIC listener check before CA
creation; first attempt succeeded; patch in
`/var/lib/eblocker-vm/evidence/4.5.2/vm-image-final/build/vm-build-script-4.5.2-temp.patch`,
temporary copy deleted). The repository script was not changed; follow-ups
are recommended in [docs/VM_IMAGE.md](../docs/VM_IMAGE.md).

Release `v4.5.2` (annotated tag object
`9ffd94a154107c152362dd3e32c1e24af9c60c34` on commit `3c3b2321`, published
latest on 2026-12-23T15:55:30Z) was built and published by the artifact-free
`Release packages` workflow via a temporary staging draft release and
cleanup; run `51367523210` attempt 3 was `completed/success` through all 7
jobs including Publish and Cleanup, and Verify run `51367523103` was
`completed/success`; both runs created/used no Actions artifacts
(`total_count=0`). Attempt 1 failed in the lists build with a data-dependent
`java.nio.BufferOverflowException` in `SingleFileFilter` (fixed 1024-byte
buffer; transient upstream data, no code change); attempt 2 reused the
already-deleted attempt-1 staging output (`--failed` rerun hazard); attempt 3
(full rerun) succeeded. The release carries **13 assets** = 12 `.deb` files +
`SHA256SUMS` (1,283 bytes, SHA-256
`1fc3029585f70219288f5be017ba6a6e077aade57101db72de05967c54aacbc3`;
`4.5.2.20261223155000` app packages: baseconfig, certificate-validator,
icapserver, ui; lists `3.1.0~daily+20261223155209` — GitHub normalizes `~`
to `.` in the hosted asset name, canonicalized in `final-release-4.5.2`;
network-tools `2.4.5` amd64/arm64; CoreDNS `0.9-7` amd64/arm64 rebuilt by
the workflow; Squid `7.2-2` amd64/arm64; Squid-common `7.2-2` all; 12 debs
totaling 225,777,236 bytes, `sha256sum -c` 12/12 OK). APT sync ran
`2026-12-23T15:57:15Z` to `15:57:26Z` (9 packages per architecture, 12 pool
`.deb` files byte-identical to the release, old 4.5.1 app/lists packages
replaced, `gpgv` key `28196AD226A85F18512B06D26C9CD2931A932182`; LAN-CA +
ZeroSSL HTTP 200 `verify=0`; `/var/lib/eblocker-vm/debs` holds the 12
packages + `SHA256SUMS`; see [docs/APT_SERVER.md](../docs/APT_SERVER.md)).
Local/prep verification recorded **2966** Java tests (2885
`eblocker-icapserver` incl. 7 skipped + 81 `eblocker-certificate-validator`;
0 failures/errors), `HttpsShield*Test` 129 tests/1 skipped, UI **555** tests
in **42** files, typecheck + all five SPAs, CI helper tests 8+5+8, Go tests
for TLS forwarder and QUIC proxy in package build; Verify job summary/logs
contain the CI results (no Actions artifacts).

Proxmox VM 106 was updated and verified separately in **47/48 checks PASS,
1 FAIL**: 5-package update (4 app + lists), auto-reboot 25.6 s, explicit
reboot 26.1 s, 0 failed units, status filter **19/19**, dark mode **14/14**
(8 scenarios, min. contrast 4.71:1, 0 flash), GitHub-CORS protocol **11/11**
but real-browser **FAIL** (42 top-level scripts load, 52 dynamic chunks
blocked with CORS errors), regressions pre+post (HTTPS Shield 4/4/89 req,
4.4.1 fixes 5/5/36 req, ZIP 9/9, Twitch 4/4, QUIC 14/14, ICAP/TLS 8/8,
filter 52/52 + C516 10/10, domain format 10/10, CoreDNS 3/3, port 853 3/3,
Secure DNS 8/8, hostname DoT/DoH 8/8, UI nav 42/42, E2E 20/1/0, Backup v7,
APT, API smoke 22/22), cleanup `OFF/false/OFF` and baseline 15 devices/17
users/8 profiles/19 blockers/14 filterlists/7 patterns; evidence
`/var/lib/eblocker-vm/evidence/4.5.2/vm106-final/REPORT.md`. The Pi 4 was
updated in place via APT with exactly 5 upgrades, rebooted with 0 failed
units and 10 core services, and passed **86/86** checks: status filter and
dark mode live (min. contrast 4.54:1, 0 errors), GitHub-CORS partially
effective (42/42 initial assets 200 with ACAO `*`, 49 dynamic chunks
blocked; third-party scripts and wrong Referer blocked), HTTPS Shield UI/API
+ VT key status, CoreDNS 14/14, Secure DNS 8/8, port 853/ICAP 6/6, filter
16/16, Backup v7 9/9, APT 6/6, Squid IPv6 ACL active; baseline
`STANDARD/true/STANDARD`, 12 devices/14 users/8 profiles/14 filterlists/
19 blockers/7 patterns, S26 `sslEnabled=false`, Ugreen sole
`sslEnabled=true`; kernel after reboot `6.18.70-v8+` (boot kernel already
present before the task, no kernel package in the 5 upgrades); Squid boot
transient recovered automatically; evidence
`/var/lib/eblocker-vm/evidence/4.5.2/rpi-final/REPORT.md`.

RPi image `eblocker-rpi-4.5.2.20261223155000-arm64.img.xz` is
1,056,824,680 B (1,007.9 MiB compressed; raw 7,054,819,328 B / 6,728.0 MiB,
raw SHA-256 `4ea166996b263174e4dc1e59f035ef12e525e65b9c46a7c3fc133213252560b5`)
with SHA-256
`0b2db212c26fc2a3cfee78670e23fce4cdf06b2a924d40751c200ec1b81ed982`;
offline/chroot verification **312 OK, 0 FAIL** (`rpi/verify-run.log`,
`verify-summary.txt`; all 4.5.1 checks version-adjusted plus 4.5.2 UI/title/
URL/highlights/status-filter/dark-mode/GitHub-CORS/theme-init/JAR-GitHub-CORS
and kernel-fallback checks; no hardware boot of the new image file was
performed; **no VirusTotal key in the image**). **Kernel note:** the
`dist-upgrade` path is technically blocked and the final build used
`EBLOCKER_RPI_APT_UPGRADE=none`: attempt 1 resolved no external repos
(`/etc/resolv.conf` set to `127.0.0.1` before final apt update, no-op), and
attempt 2 with a temporary DNS forwarder failed with `EXDEV` on
`systemd`/`/bin/systemctl` because of the build-time bind-mounted wrapper.
The final image keeps kernel `6.12.25+rpt-rpi-v8`/`-2712`; target `6.12.119`
was not reached and remains an open follow-up (209 pending base updates in
chroot simulation: 19 kernel/Raspi, 0 eBlocker). The previous 4.5.1 and
legacy 4.2.0 RPi images are retained; the superseded 4.5.0 image was removed
(`rpi/SHA256SUMS` lists 4.5.2, 4.5.1 and 4.2.0, `sha256sum -c` 3/3 OK).

The chat context folder holds the 4.5.2 VM qcow2, the retained 4.2.0 VM
qcow2, the 4.5.2 RPi image, the retained 4.2.0 RPi image and a matching
4-line `SHA256SUMS` (`sha256sum -c` 4/4 OK); the superseded context copies of
the 4.5.1 VM qcow2 and RPi 4.5.1 image were removed (the RPi 4.5.1 image
remains only under `/var/lib/eblocker-vm/images/rpi/`).

The superseded VM build `4.5.1.20261223032248` (`qcow2`/`vdi`/`vmdk`) was
removed after the final 4.5.2 build was verified; its pre-cleanup listing is
preserved in
`/var/lib/eblocker-vm/evidence/4.5.2/vm-image-final/build/pre-images-SHA256SUMS.txt`
and the historical 4.5.1 verification record in
[docs/VM_IMAGE.md](../docs/VM_IMAGE.md) /
[docs/VM_LATEST_BUILD_VERIFICATION.md](../docs/VM_LATEST_BUILD_VERIFICATION.md).
The superseded RPi `4.5.0.20261222192856` image was removed from
`/var/lib/eblocker-vm/images/rpi/` as well (retention: 4.2.0 legacy + 4.5.1
previous + 4.5.2).

Retained previous artifacts (not deleted; not part of the current
`artifacts/SHA256SUMS` and present in `/var/lib/eblocker-vm/images/` or
`/var/lib/eblocker-vm/images/rpi/`; the 4.2.0 qcow2/RPi files are also in
the context folder, while the 4.5.1 RPi image is only in the product
directory):

| File | Size | SHA-256 |
| --- | --- | --- |
| `eblocker-vm-4.2.0.20261221103325-amd64.qcow2` | 1,334,312,960 B | `f086640fd227ca3926b43a8323d5c5556f08a0119db42d075d5ec38bfaf1e1b5` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vdi` | 3,128,988,160 B | `7487aa9d891147805b44949196b8752fee809d1226b4eea9d582d3a15529dd1e` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vmdk` | 1,301,050,880 B | `d8c13c84d402e6f8e7fde719e0ec3756055e16c5ef4802b004d38f981cf169f1` |
| `eblocker-rpi-4.5.1.20261223032248-arm64.img.xz` | 1,059,094,816 B | `c887f601a2d1b8f79a26dce2beadfa7b1eafcf0fe5474e6cccf4e22e5e9ed6e3` |
| `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` | 1,047,816,224 B | `bc76e37136e9e461ecf025411dc476539e18e9aba4d24a3f7eac6e855e027d67` |

(Reason: keep the 4.2.0 legacy images, the previous 4.5.1 RPi image and the
legacy 4.2.0 RPi image; the removed 4.5.1 VM hashes and the pre-task context
manifest are preserved in
`/var/lib/eblocker-vm/evidence/4.5.2/vm-image-final/build/pre-images-SHA256SUMS.txt`,
`pre-images-dir-SHA256SUMS.txt` and `pre-context-SHA256SUMS.txt`; RPi
retention proof in
`/var/lib/eblocker-vm/evidence/4.5.2/rpi-image-final/rpi/image-retention-before.txt`
and `retention-applied.txt`.)

Rebuild the VM image with `tools/vm/build-vm-image.sh` using
`TMPDIR=/var/lib/eblocker-vm/tmp` and
`EBLOCKER_EXPECTED_VERSION=4.5.2.20261223155000`; the version guard is
derived from `eblocker-parent/pom.xml` (`^4\.5\.2\.[0-9]{14}$`). See
[docs/VM_IMAGE.md](../docs/VM_IMAGE.md) for the temporary-copy workaround
used for the final 4.5.2 image build and the recommended follow-up fixes.
