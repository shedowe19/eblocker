# Release image artifacts

The distributable final 4.5.1 VM images — app build `4.5.1.20261223032248`
(lists `3.1.0~daily+20261223032737`, `eblocker-coredns` `0.9-7` rebuilt by
the release workflow, `eblocker-squid`/`-common` `7.2-2`,
`eblocker-network-tools` `2.4.5`, Unbound `1.17.1-2+deb12u4`) — are **not
committed to git** (binary images of 1.2–3.0 GiB each). They live in:

* `/var/lib/eblocker-vm/images/`: VM images (`qcow2`, `vdi`, `vmdk`) and
  `SHA256SUMS` (current 4.5.1 images plus the retained legacy 4.2.0 images;
  the superseded 4.5.0 VM images were removed);
* `/var/lib/eblocker-vm/images/rpi/`: Raspberry Pi ARM64 images and
  `SHA256SUMS` (managed/documented separately in
  [docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md); the current
  RPi image is `eblocker-rpi-4.5.1.20261223032248-arm64.img.xz`, with the
  previous `4.5.0.20261222192856` and legacy `4.2.0.20261221103325` images
  retained alongside it; the superseded 4.4.1 image was removed;
  `rpi/SHA256SUMS` has two lines covering 4.5.1 and 4.5.0);
* the chat context folder
  `/root/.config/openchamber/chats/2026-12-18/session-e72c6495-acb8-4b1b-b32c-e0f56216e3bf/`:
  a copy of `eblocker-vm-4.5.1.20261223032248-amd64.qcow2`, the retained
  legacy `eblocker-vm-4.2.0.20261221103325-amd64.qcow2`, a copy of the
  `eblocker-rpi-4.5.1.20261223032248-arm64.img.xz` image, the retained legacy
  `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` image and a matching
  4-line `SHA256SUMS` (`sha256sum -c` OK: VM 4.5.1 qcow2, VM 4.2.0 qcow2,
  RPi 4.5.1, RPi 4.2.0); the superseded context copies of the 4.5.0 VM
  qcow2 and the RPi 4.5.0 image were removed. The RPi 4.5.0 image remains
  only under `/var/lib/eblocker-vm/images/rpi/` (retained as the previous
  release, not copied into the chat context folder). The combined 4-line
  list for the current release artifacts is `artifacts/SHA256SUMS` below
  (VM qcow2/vdi/vmdk + RPi 4.5.1).

Combined checksums (`artifacts/SHA256SUMS`, 4 lines; RPi image details in
[docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md)):

| File | Location | Size | SHA-256 |
| --- | --- | --- | --- |
| `eblocker-vm-4.5.1.20261223032248-amd64.qcow2` | `/var/lib/eblocker-vm/images/` (+ chat context copy) | 1,279,127,552 B (1.19 GiB) | `d48d4a39d9f0bdfe9c655447ebe52c3facd48b6b042922f945e9c49c87a633a7` |
| `eblocker-vm-4.5.1.20261223032248-amd64.vdi` | `/var/lib/eblocker-vm/images/` | 2,967,507,456 B (2.76 GiB) | `3541390a5ca83b26767b187a9e61afd659099e729a13d4d14e500df272ddfa6b` |
| `eblocker-vm-4.5.1.20261223032248-amd64.vmdk` | `/var/lib/eblocker-vm/images/` | 1,245,116,928 B (1.16 GiB) | `0493aaa230c3d36d641a2e5b49e2b02475710af0d846a79369020d913c0ace82` |
| `eblocker-rpi-4.5.1.20261223032248-arm64.img.xz` | `/var/lib/eblocker-vm/images/rpi/` (+ chat context copy) | 1,059,094,816 B (1,010.0 MiB; raw 7,054,819,328 B / 6,728.0 MiB) | `c887f601a2d1b8f79a26dce2beadfa7b1eafcf0fe5474e6cccf4e22e5e9ed6e3` |

VM images: 9 GiB virtual disk (`9,663,676,416` bytes), standalone (no backing
file), all three formats pass `sha256sum -c SHA256SUMS` and `qemu-img check`
("No errors were found on the image"). The fresh-overlay verification
**PASS** on a 4 GB overlay (21/21 first boot, 20/20 post-reboot, guest-state
invariants **123/123** pre/pre-reboot and **127/127** post/final; **0 failed
units**, 0 OOM; `unbound-resolvconf` masked/inactive and `/etc/default/unbound`
with `RESOLVCONF=false`; services icapserver, squid, certvalidator,
eblocker-coredns, unbound, eblocker-tls-forwarder, **eblocker-quic-proxy**,
redis-server, arpread, arpwrite; lists `20261223032737`; Squid listeners
3128/3130/**3132 `macssl`** with active `acl ipv4clients src ipv4` (no active
`0.0.0.0/0` ACL rule, 0 `0.0.0.0/0` warnings) and QUIC proxy UDP `:3140`;
IPv4/IPv6 NAT rules UDP/443→3140 and MAC-based IPv6 TCP/443→3132 plus
INPUT-3132 protection with no FORWARD UDP/443 rejects; CoreDNS 0.9-7 NXDOMAIN
for `use-application-dns.net` (A/AAAA/HTTPS/SVCB/TXT/ANY) + all 26 curated
DoH/DoT provider domains/subdomains while normal domains resolve; IPv4/IPv6
port-853 REJECT rules in FORWARD/INPUT before ACCEPT, no port-853 rules in
OUTPUT; hostname DoT/DoH configs with CoreDNS bootstrap and live
DNSSEC/DoT/DoH; Secure DNS 7/7 incl. invalid configs HTTP 400; **4.5.1
feature checks pre and post**: QUIC/HTTP3-MITM **14/14** (11 requests,
dynamic eBlocker-CA leaves verified, allowed page, filter/content blocks,
YouTube/Twitch media-adblock, no-SNI/ECH rejection, 421 mismatch, ICAP
`X-Client-IP` + session/device attribution), ZIP archive scan **9/9**,
Twitch native/legacy dummy **4/4**, HTTPS Shield live Feature 1–3 **4/4**
(89 requests) and 4.4.1-fix regression **5/5** (36 requests) via real
Squid/ICAP/TLS-forwarder, VirusTotal key API **12/12** and UI **PASS** each
(save/delete, persisted across reboot, no key in responses/DOM/logs, no
`icapd` restart; defaults OFF/no key, 0 VirusTotal requests); MAC/Squid
firewall and DNS/firewall regressions; Shield settings page `#!/https/shield`
with 3 feature cards, API defaults `OFF/false/OFF` and invalid requests HTTP
400; Splash/Message-Center 4.5.1 EN/DE with VirusTotal key, QUIC and IPv6
fix highlights and `v4.5.1` link (no old 4.5.0/4.4.x texts); navigation
**42/42** pre/post and functional UI **6/6**; API smoke 14/14; persistence
over a real reboot; ICAP `OPTIONS` **300/300** pre and post (3 passes × 100,
32 dedicated `icap-transaction-*` threads, 0 event-loop TLS-forwarder stacks,
0 rejected executions); ICAP TLS-forwarder 15/15 and live 200/400; filter
smoke 15/15 pre/post; Backup v7 13/13; E2E **20 passed, 1 skipped, 0 failed**)
applies to build **`4.5.1.20261223032248`**; evidence:
`/var/lib/eblocker-vm/evidence/4.5.1/vm-image-final/REPORT.md`.

Included changes of this build (commits on `main` @ `913b6dde`, tag
`v4.5.1`): VirusTotal API key configurable in the admin UI (`f0f3980c`;
status-only API, Redis storage/precedence, dynamic reload without `icapd`
restart, encrypted backup, UI password field/remove confirmation, DE/EN),
Squid IPv6 HTTPS filtering fix (`2a88a6b2`, cherry-picked from `6ec212ef`:
`acl ipv4clients src ipv4` instead of legacy `0.0.0.0/0` so IPv6 clients on
`macssl` port 3132 are bumped/filtered instead of spliced), Splash/Release-
Notes/Message-Center 4.5.1 (`54c0cefc`, `545885e0`), version bump
(`ae2a5456`) and verification docs (`913b6dde`); all 4.5.0 features
(QUIC/HTTP3-MITM, MAC-based IPv6 firewall rules/Squid `macssl` 3132,
recursive ZIP inspection, optional VirusTotal SHA-256 lookup, Twitch
native/legacy fix, dynamic VM build guard) and all 4.4.1/4.4.0/4.3.x
protections remain included. Fresh-image note: before SSL/CA initialization
the image has no `eblocker.cert`/`eblocker.key`; `eblocker-quic-proxy`
therefore retried (32 Missing-CA start attempts, 0 failed units, no listener)
until SSL was enabled and the service restarted; after a real reboot with the
persisted CA it started without Missing-CA attempts (`NRestarts=0`, UDP
`:3140`). Build-script note: the dynamic version guard
(`^4\.5\.1\.[0-9]{14}$` derived from `eblocker-parent/pom.xml`; the RPi
builder already used the generic `^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]{14}$`)
was in place; the final 4.5.1 VM image build used a temporary external copy
of `tools/vm/build-vm-image.sh` with harness-only fixes for the known races
(cloud-init `status: done` wait, SSH `ServerAlive`/`timeout` probes and the
impossible QUIC listener/active check before SSL/CA creation; first build
attempt succeeded; patch in
`/var/lib/eblocker-vm/evidence/4.5.1/vm-image-final/build/vm-build-script-4.5.1-temp.patch`,
temporary copy deleted). The repository script was not changed; follow-ups
are recommended in [docs/VM_IMAGE.md](../docs/VM_IMAGE.md).

Release `v4.5.1` (annotated tag object
`adb971c9f0cb56834ef8ac792d9c55f9bc2c5518` on commit `913b6dde`, published
latest on 2026-12-23T03:38:51Z) was built and published by the artifact-free
`Release packages` workflow via a temporary staging draft release and
cleanup; run `51236568317` was `completed/success` through all 7 jobs
including Publish and Cleanup, and Verify run `51236565812` was
`completed/success`; both runs created/used no Actions artifacts
(`total_count=0`). The release carries **13 assets** = 12 `.deb` files +
`SHA256SUMS` (1,283 bytes, SHA-256
`ea82ba0b38cddbaa4b4698d3c54545cc5ec0e3c2a754c4c16973bd8a435fdbd4`;
`4.5.1.20261223032248` app packages: baseconfig, certificate-validator,
icapserver, ui; lists `3.1.0~daily+20261223032737` — GitHub normalizes `~`
to `.` in the hosted asset name, canonicalized in `final-release-4.5.1`;
network-tools `2.4.5` amd64/arm64; CoreDNS `0.9-7` amd64/arm64 rebuilt by
the workflow; Squid `7.2-2` amd64/arm64; Squid-common `7.2-2` all) and was
synchronized into the signed multiarch APT repository (`2026-12-23T03:39:48Z`
to `03:39:57Z`, 9 packages per architecture, 12 pool `.deb` files
byte-identical to the release, old 4.5.0 app/lists packages replaced, `gpgv`
key `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA + ZeroSSL HTTP 200
`verify=0`; `/var/lib/eblocker-vm/debs` holds the 12 packages +
`SHA256SUMS`; see [docs/APT_SERVER.md](../docs/APT_SERVER.md)). Local
verification recorded 2960 Java tests (2879 `eblocker-icapserver` incl. 7
skipped + 81 `eblocker-certificate-validator`; 0 failures/errors),
`SquidStaticConfigTest` 3/3, UI 520 tests in 39 files, typecheck, settings
build and CI helper tests 8+5+8; job results are in the Verify workflow
summary/logs (no Actions artifacts). GitHub Release assets use a separate
storage pool from Actions artifacts, so the former Actions artifact quota
does not affect Verify or Release (see
[.github/workflows](../.github/workflows) and
[docs/GITHUB_ACTIONS.md](../docs/GITHUB_ACTIONS.md)). Proxmox VM 106 was
updated and verified separately (**55/55** checks: 5-package update,
auto-reboot 25.4 s, explicit reboot 25.6 s, 0 failed units, ZIP 9/9, QUIC
14/14, Twitch 4/4, HTTPS Shield 4/4 (89 requests), 4.4.1 fixes 5/5 (36
requests), VirusTotal key UI/backend/fallback live PASS with synthetic key
never logged, Squid ACL fix active with 0 warnings after explicit reboot,
cleanup OFF/false/OFF and baseline 15 devices/17 users; evidence
`/var/lib/eblocker-vm/evidence/4.5.1/vm106-final/REPORT.md`). The Pi 4 and
RPi image were verified separately (**101/101** live checks: 5-upgrade APT
update, reboot, 10 core services, Squid ACL fix active/0 old warnings after
last reload, Ugreen-PC IPv6 traffic on 3132 observed, VirusTotal key UI
lifecycle 26/26 `KEY_FILE → UI → KEY_FILE` with no restart/no leak and real
key file unchanged, 4.5.1 Splash/Message-Center, HTTPS Shield UI/API,
CoreDNS 14/14, E2E 20 pass/1 skip/0 fail, Backup v7, APT; cleanup and
baseline 12/14/8/14/19/7, `STANDARD/true/STANDARD`, S26 `sslEnabled=false`,
Ugreen sole `sslEnabled=true`; evidence
`/var/lib/eblocker-vm/evidence/4.5.1/rpi-final/REPORT.md`; Windows-PC IPv6
live test still pending with the user, no packet captures; and **258/258**
offline/chroot checks including 21 new 4.5.1 checks; evidence
`/var/lib/eblocker-vm/evidence/4.5.1/rpi-image-final/REPORT.md`). All
fresh-overlay checks ran on a disposable overlay (see REPORT for the scope).

RPi image `eblocker-rpi-4.5.1.20261223032248-arm64.img.xz` is
1,059,094,816 B (1,010.0 MiB compressed; raw 7,054,819,328 B / 6,728.0 MiB,
raw SHA-256 `e0274db0aaeec293c2996f9e548f649482ea6a1e6f2d887265ead160d15c8aca`)
with SHA-256
`c887f601a2d1b8f79a26dce2beadfa7b1eafcf0fe5474e6cccf4e22e5e9ed6e3`;
offline/chroot verification **258/258 OK, 0 failures** (all 237 prior
checks plus 21 new 4.5.1 checks for VirusTotal key UI/jar/resolver/scanner/
route/Redis key, Squid `acl ipv4clients src ipv4` active/legacy ACL 0,
template hash, UI 4.5.1 markers/no old 4.5.0 title/URL and 0 64-hex secrets
in jar; no hardware boot of the new image file was performed; **no
VirusTotal key in the image**). The Pi 4 hardware was updated in place to
`4.5.1.20261223032248` and passed **101/101** checks (5-upgrade APT run of
the four app packages plus lists; 0 failed units/OOM; 10 core services
active; Squid ACL fix active; VirusTotal key UI lifecycle; test device/user
removed; baseline restored, 12 existing devices preserved, S26
`sslEnabled=false`, Ugreen sole `sslEnabled=true`). The 4.5.0 and 4.2.0 RPi
images were retained; the 4.4.1 image was removed (`rpi/SHA256SUMS` lists
4.5.1 + 4.5.0; the 4.2.0 image is kept in the directory but not listed in
the manifest). The context folder holds the 4.5.1 and 4.2.0 RPi copies; the
superseded context copies of the RPi 4.5.0 image and the VM 4.5.0 qcow2
were removed (the 4.5.0 RPi image remains in the product directory only).

The superseded VM build `4.5.0.20261222192856` (`qcow2`/`vdi`/`vmdk`) was
removed after the final 4.5.1 build was verified; its pre-cleanup listing is
preserved in
`/var/lib/eblocker-vm/evidence/4.5.1/vm-image-final/build/pre-images-SHA256SUMS.txt`
and the historical 4.5.0 verification record in
[docs/VM_IMAGE.md](../docs/VM_IMAGE.md) /
[docs/VM_LATEST_BUILD_VERIFICATION.md](../docs/VM_LATEST_BUILD_VERIFICATION.md).
Its chat-context qcow2 copy and the RPi 4.5.0 context copy were removed
during final release/context cleanup (the context manifest was updated to
the four 4.5.1/4.2.0 entries). The superseded RPi `4.4.1.20261222173649`
image was removed from `/var/lib/eblocker-vm/images/rpi/` as well (retention:
4.2.0 legacy + 4.5.0 previous + 4.5.1). (Earlier 4.4.1/4.4.0 VM,
4.3.2/4.3.1/4.3.0 VM builds and 4.4.1/4.4.0/4.3.2/4.3.1/4.3.0 RPi builds
were removed previously; pre-RPi listing in
`/var/lib/eblocker-vm/evidence/4.5.1/rpi-image-final/rpi/image-retention-before.txt`.)

Retained previous artifacts (not deleted; not part of the current
`artifacts/SHA256SUMS` and present in `/var/lib/eblocker-vm/images/` or
`/var/lib/eblocker-vm/images/rpi/`; the 4.2.0 qcow2/RPi files are also in
the context folder, while the 4.5.0 RPi image is only in the product
directory):

| File | Size | SHA-256 |
| --- | --- | --- |
| `eblocker-vm-4.2.0.20261221103325-amd64.qcow2` | 1,334,312,960 B | `f086640fd227ca3926b43a8323d5c5556f08a0119db42d075d5ec38bfaf1e1b5` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vdi` | 3,128,988,160 B | `7487aa9d891147805b44949196b8752fee809d1226b4eea9d582d3a15529dd1e` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vmdk` | 1,301,050,880 B | `d8c13c84d402e6f8e7fde719e0ec3756055e16c5ef4802b004d38f981cf169f1` |
| `eblocker-rpi-4.5.0.20261222192856-arm64.img.xz` | 1,067,177,552 B | `71c6add352431ce0a57c2ba19a40208822fe6b646a3d109a56a02342cb5eb25b` |
| `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` | 1,047,816,224 B | `bc76e37136e9e461ecf025411dc476539e18e9aba4d24a3f7eac6e855e027d67` |

(Reason: keep the 4.2.0 legacy images, the previous 4.5.0 RPi image and the
legacy 4.2.0 RPi image; the removed 4.5.0 VM hashes and the pre-task context
manifest are preserved in
`/var/lib/eblocker-vm/evidence/4.5.1/vm-image-final/build/pre-images-SHA256SUMS.txt`,
`pre-images-dir-SHA256SUMS.txt` and `pre-context-SHA256SUMS.txt`. The
removed 4.4.1 RPi image hash `b3f4962f…1296` and earlier history remain in
[docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md) and the 4.5.0
artifact records.)

Rebuild the VM image with `tools/vm/build-vm-image.sh` using
`TMPDIR=/var/lib/eblocker-vm/tmp` and
`EBLOCKER_EXPECTED_VERSION=4.5.1.20261223032248`; the version guard is
derived from `eblocker-parent/pom.xml` (`^4\.5\.1\.[0-9]{14}$`). See
[docs/VM_IMAGE.md](../docs/VM_IMAGE.md) for the temporary-copy workaround
used for the final 4.5.1 image build and the recommended follow-up fixes for
the SSH timeout and QUIC pre-CA listener verification races.
