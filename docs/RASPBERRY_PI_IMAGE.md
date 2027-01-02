# Distributable eBlocker Raspberry Pi Image (ARM64, Bookworm)

The repository contains the reproducible Raspberry Pi image build script
[`tools/rpi/build-rpi-image.sh`](../tools/rpi/build-rpi-image.sh). It builds a
Raspberry Pi Imager compatible eBlocker appliance image from Raspberry Pi OS
Lite 64-bit Bookworm in a `qemu-user` arm64 chroot and writes
`eblocker-rpi-<icapserver-version>-arm64.img.xz` plus `SHA256SUMS`.

**4.7.0 release preparation (unreleased; no new VM/RPi images; published snapshot remains v4.6.14):**
eBlockerOS **4.7.0** preparation on `release/4.7.0` (base main `ee5e71ae`,
version bump `4.6.14` → `4.7.0`, 2027-01-02) is a feature and hardening
release (Tor strict mode, Personal Firewall decision transparency, Doctor
and device analysis, statistics hub/windowed DNS cache with CoreDNS
`0.9-14`, WireGuard phases 1–4, updater overhaul, diagnostics privacy,
history archive/USB-verified factory reset, HTTPS exceptions and v7 backup,
root-only updater/DHCP logs, root-safe diagnostics read/publish). **No new
4.7.0 RPi/VM images** (latest RPi image remains
`eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`, latest VM image remains
`4.6.4.20261224160745`; Pi off/not on site; `rpi/SHA256SUMS` 7/7,
`images/SHA256SUMS` 12/12, `artifacts/SHA256SUMS` 4 lines and context
`SHA256SUMS` 4/4 unchanged; no user image decision was requested); no
package/image build, tag, GitHub Release or APT sync in preparation (CoreDNS
package `0.9-14`; the RPi build-script expected version and CI fixtures are
updated for a future image). Prep checks: Maven 4682 icapserver tests (0
failures/errors, 7 skipped) + 86 certificate-validator + baseconfig 0; UI
Vitest 105 files / 1382 tests, typecheck + SPA builds; Go license-server and
CoreDNS Go tests (6 packages); CI shell/helper suites incl.
`test-dhcp-log-hardening` 33 PASS; config reference 457 keys; VM106
follow-up live QA PASS with exact released 4.6.14 baseline restored.
Evidence: `/var/lib/eblocker-vm/evidence/4.7.0/prep/`,
`/var/lib/eblocker-vm/evidence/qa-followups-final-vm106/REPORT.md`.

**4.6.14 final hotfix release (published snapshot; no new VM/RPi images):**
eBlockerOS **4.6.14** (annotated tag `v4.6.14` object `55d1fb47…` → merge
commit `f033ec54f43eca989fad1c65bb933e8e43154b48`, `Merge pull request #79`;
export-fix PR #78 `0878e9ee`/merge `3da3eaf6`, prep PR #79
`e655ffe0`/merge `f033ec54`) was published as GitHub Release ID `505269868`
(`eBlocker v4.6.14`, latest, 42 assets = 41 `.deb` + `SHA256SUMS`, total
249,449,142 B, `SHA256SUMS` 4,690 B SHA-256
`cd181d67f5f989b866dc7905da4c41c133e52e544f8b2d5d4f7a76214199ea1b`, 41/41
OK, notes 22,545 B, Full Changelog `v4.6.13...v4.6.14`) by `Release packages`
run `52953828081` success Attempt 1 (12m06s, all 7 jobs green); canonical
`/var/lib/eblocker-vm/final-release-4.6.14/` 41/41 OK. Packages: app/UI/
baseconfig/certificate-validator `4.6.14.20261231111111`; lists
`3.1.0~daily+20261231111233` (fresh mirror, 104 files, HaGeZi 5,613,722 /
2,808,399 B); CoreDNS `0.9-13` unchanged; Squid/-common `7.8-1+eblocker4`;
network-tools `2.4.5`; 29 backports. PR #78 device export fix (raw
`.noSerialization()` response, `?type=csv|tsv|xlsx`, default CSV, unknown
400, strict `Format.fromString`, UI `?type=`, real HTTP
`DeviceExportHttpIntegrationTest`); all 4.6.13 contents retained
(CalimerO76 backlog PRs #65/#67/#69/#70/#72/#74, README #73, CoreDNS
`0.9-13` with `cachestats`). APT sync `v4.6.14` (41/41 byte-identical, 24
stanzas/arch, **505 checks OK**, attempt 1 in 19 s, 13 keys/sources and
4.6.13 canonical set unchanged, simulation 24/24 with 234 newly installed).
Final VM106 live verification with released packages: **65/65 PASS, 0 FAIL**
(Before/APT/Reboot 14/14 with 5 upgrades and CoreDNS stays `0.9-13`,
Corefile unchanged `a4bf2a48…eb0c`, dpkg-list SHA `e9ed2a7f…5542`;
Guard/Posture/License 8/8; DEFECT-1 Export Fix Proof & 4.6.13 Feature Sanity
15/15; UI 4.6.14 11/11; Functional Regression 9/9; Final 8/8, final boot
`b51eee1f-3275-4db4-bfb5-7b26053d8b4f`, both shadow root fields `!`, 0
failed units, 10 core services `NRestarts=0`, 0 App/Journal ERROR). Prep
checks: Maven 3251 icapserver tests (0 failures/errors, 7 skipped) + 86
certificate-validator + baseconfig 0; Vitest 760/760 in 60 files; vue-tsc +
five SPAs; Go license-server 129 PASS lines/`go vet`; CoreDNS Go tests 6
packages; CI release-assets 7/7, developer-scripts 35/35, security-hardening
9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8;
shellcheck 0, config-reference 426 keys, markdown 74 files/313 links/0
missing; secret scan 0. **No new 4.6.14 VM/RPi images** (latest VM image
remains `4.6.4.20261224160745`, latest RPi image remains
`eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`; Pi off/not on site;
manifests/context unchanged). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md`.

**4.6.13 final release (historical; released as v4.6.13, superseded by 4.6.14 hotfix; no new VM/RPi images):**
eBlockerOS **4.6.13** (annotated tag `v4.6.13` object `d7849c74…` → merge
commit `1b4644b5aeb15c7719c2875dc47d19f340a41407`, `Merge pull request #76`;
prep PR #75 `f70bae49`/`cf9a7265`/merge `6b5f30fa`; CoreDNS `0.9-13` bump PR
#76 `ad4d12b4`/merge `1b4644b5`) was published as GitHub Release ID
`505189937` (`eBlocker v4.6.13`, 42 assets,
249,468,388 B, `SHA256SUMS` 4,690 B SHA-256
`52c01c57aa3313967bfe80699a290d0879e580deb55d9415a6915578727e5678`,
41/41 OK, notes 35,388 B, Full Changelog `v4.6.12...v4.6.13`) by `Release
packages` run `52942846949` success Attempt 1 (12m15s, all 7 jobs green);
canonical `/var/lib/eblocker-vm/final-release-4.6.13/` 41/41 OK. Packages:
app/UI/baseconfig/certificate-validator `4.6.13.20261231095159`; lists
`3.1.0~daily+20261231095310`; **CoreDNS `0.9-13`** (new `cachestats`
plugin, `configupdater` writes `cachestats` before `cache`); Squid/-common
`7.8-1+eblocker4`; network-tools `2.4.5`; 29 backports. APT sync `v4.6.13`
(41/41 byte-identical, 505 checks OK attempt 1 in 20 s, 13 keys/sources and
4.6.12 canonical set unchanged). Final VM106 live verification with released
packages: **61/65 PASS, 4 FAIL = DEFECT-1 device export** (Before/APT/Reboot
14/14 with 6 upgrades incl. CoreDNS `0.9-12 → 0.9-13`, Corefile
`a4bf2a48…eb0c`, dpkg-list SHA `59a0b727…b5f9`; Guard/Posture/License 8/8;
New 4.6.13 Features 11/15: DNS cache info PASS, central rules PASS, device
export 4 FAIL (`format` reserved → 400; missing `.noSerialization()` → 500
nesting depth), fixed in 4.6.14; UI 4.6.13 11/11; Functional Regression 9/9;
Final 8/8, final boot `a1ec2b86-4076-45e7-a5f5-5f83f9da8c2f`, both shadow
root fields `!`, 0 failed units, 10 core services `NRestarts=0`, 0
App/Journal ERROR). Prep checks: Maven 3247 icapserver tests (0
failures/errors, 7 skipped) + 86 certificate-validator + baseconfig 0;
Vitest 760/760 in 60 files; typecheck + five SPAs; Go license-server 129
PASS lines/`go vet`; CoreDNS Go tests 6 packages; CI release-assets 7/7,
developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid
boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8; shellcheck 0, config-reference
426 keys, markdown 313 links/0 missing. **No new 4.6.13 VM/RPi images**
(latest VM image remains `4.6.4.20261224160745`, latest RPi image remains
`eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`; Pi off/not on site;
manifests/context unchanged). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913,release-apt,vm106-final,docs-final}/REPORT.md`.

**Final 4.6.12 release (historical; superseded by 4.6.13/4.6.14; no new RPi image built; project version 4.6.12):**
eBlockerOS **4.6.12** (tag `v4.6.12`, annotated tag object
`5f4749ae…`, merge commit `e475fbdb…`; GitHub Release ID `505019748`,
title `eBlocker v4.6.12`, latest, 42 assets = 41 `.deb` + `SHA256SUMS`,
249,346,108 B, notes 28,731 B, Full Changelog `v4.6.11...v4.6.12`) was
published by `Release packages` run `52918479932` (`completed/success`,
Attempt 1, 2026-12-31T06:48:04Z–06:56:22Z, 8m18s, all 7 jobs green); the
first attempt run `52912607028` failed on upstream HaGeZi HTTP 404 (fixed
by PR #66 official mirror), and PR #68 pruned all older `lists-*`
releases/tags (0 `lists-*`/23 `v*` releases after release). Canonical set
`/var/lib/eblocker-vm/final-release-4.6.12/` 41/41 OK (`SHA256SUMS` 4,690
B, SHA-256
`6a646b54c09861fe87060dbc0e9c322aa4054c8091155f0e08f011b93b11835c`):
app/UI/baseconfig/certificate-validator `4.6.12.20261231064930`, lists
`3.1.0~daily+20261231065039` (built fresh from the HaGeZi mirror, 110
files), CoreDNS `0.9-12` (same version, rebuilt with new hashes), OpenSSH
backport `1:10.7p2-1+deb12u0.eblocker1` (14 amd64/arm64 packages),
Squid/-common `7.8-1+eblocker4` and network-tools `2.4.5` unchanged, 29
backports versions-equal to 4.6.11. Contents: boot-time Developer Mode
guard (PR #62/merge `750bec2c`/commit `3548c364`: offline `activation.json`
verification with root-owned public key/device id, fail-closed lockdown
removing the root hash from `/etc/shadow` and `/etc/shadow-`, SSH
stop/disable, hash-removing `developer_root_lock` on
deactivation/factory reset, known limit boot-time + manual unit start), all
4.6.11 contents retained (Developer Mode + license service PR #58/merge
`2fbe6af4`; license-domain follow-up PR #60/merge `3fd859b0`). VM106 final
live verification with released packages: **63/63 PASS, 0 FAIL**
(Before-Baseline & APT Upgrade/Reboot 13/13: 5 upgrades, 0 new/removed;
Default Posture & License Domain 8/8: both shadow root fields `!`, root L,
SSH disabled/port 22 closed, 19/19 protected endpoints 403, UI card
inactive/no Developer nav; Tamper Test Inactive 3/3; Fail-Closed Token
Cases 4/4; Active Positive Test & Deactivation Hash Removal 7/7; UI 4.6.12
11/11; Functional Regression 9/9; Final Cleanup 8/8; final boot
`60f5994d-3be9-4197-9e06-677876d2e38d`, dpkg hash `b124b18d…624f`, 0
failed units, 10 core services `NRestarts=0`, 0 App/Journal ERROR; defects
none; prep guard dev-build 33/33 with exact rollback to 4.6.11); APT sync
`v4.6.12` 505 checks OK, 41/41 byte-identical, attempt 1 in 19 s. Prep
checks at release: Maven 3176 icapserver (0 failures/errors, 7 skipped) +
86 certificate-validator + baseconfig 0, Vitest 695/695 in 52 files, Go
license-server 129 PASS lines/`go vet`, CI release-assets 7/7,
developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid 8/8,
QUIC 6/6, helpers 8/8 + 8/8, shellcheck 0, config-reference 426 keys,
markdown links 0 missing. **User decision: no new 4.6.12 RPi/VM images**
(latest RPi image remains `4.6.8.20261225021754`, latest VM image remains
4.6.4; Pi off/not on site); manifests/context unchanged (no 4.6.12
entries). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-hotfix/hagezi,release-apt,vm106-final,docs-final}/REPORT.md`
and `/var/lib/eblocker-vm/evidence/lists-release-cleanup/REPORT.md`.

**Final 4.6.11 release (historical; superseded by 4.6.12/4.6.13/4.6.14; no new RPi image built):**
project version is `4.6.11` (final build `4.6.11.20261231043649`; lists
`3.1.0~daily+20261231043748`); build script defaults unchanged:
`eblocker-coredns 0.9-12` (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3;
rebuilt same version with new hashes), `eblocker-squid`/
`eblocker-squid-common 7.8-1+eblocker4`, `eblocker-network-tools 2.4.5`,
29 bookworm backports with OpenSSH `1:10.7p2-1+deb12u0.eblocker1` (14
amd64/arm64 packages, pinned Debian-sid `openssh_10.7p2-1`). Contents:
Developer Mode and license service (PR #58, merge `2fbe6af4`: online
activation against `tools/license-server` with standard license `FAMLFT`,
rotating 8-char developer key, Ed25519 device-bound token `0600` without
expiry, Developer page tabs and fixed 100x30 Jetty WebSocket console) and
license-domain follow-up (PR #60, merge `3fd859b0`: canonical external
`https://apt-eblocker.clawsucht.eu/license/`, `GET /license/` -> `302
/license/admin`, LAN IP fallback only, temporary `/etc/hosts` for internal
tests). DE/EN release notes link `v4.6.11` with 3 highlights and retain
4.6.10/.../4.6.1 history. Release `v4.6.11` (tag object `494d79df…` → merge
`204299e7`, Release ID `504918617`, 42 assets, 41/41 OK, notes 29,099 B,
`Release packages` run `52902391039` success Attempt 1) was synced to APT
(505 checks OK, 41/41 byte-identical, attempt 1 in 19 s) and verified live
on VM106 **72/72 PASS** (Upgrade & Baseline 17/17, Default Posture & License
Domain 8/8, Developer Mode 16/16, UI 4.6.11 11/11, Functional Regression
9/9, Final Cleanup 11/11; final boot `1f1c2e60-7f48-4ef8-991d-e4e30c7ff6c0`,
0 failed units, 10 core services `NRestarts=0`, 0 App/Journal ERROR; no
Pi verification). **User decision continued: no new 4.6.11 RPi/VM images
are built** (latest RPi image remains `4.6.8.20261225021754`, latest VM
image remains 4.6.4; Pi off/not on site); manifests/context unchanged (no
4.6.11 entries). At 4.6.11 finalization main additionally carried the merged
4.6.12 boot-time Developer-Mode guard (PR #62, merge `750bec2c`, commit
`3548c364`; now part of the 4.6.12 release above, VM106 final 63/63).
Prep checks
at release: Vitest 695/695 in 52 files, typecheck/five SPAs, Maven 3172
icapserver tests (0 failures/errors, 7 skipped) + 86 certificate-validator
+ baseconfig 0, Go license-server 129 PASS lines/`go vet` PASS, CI
release-assets 6/6, developer-scripts 24/24, security-hardening 9/9,
CoreDNS 4/4, Squid 8/8, QUIC 6/6, helpers 8/8 + 8/8. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.

**Final 4.6.10 release (historical; published snapshot; no new RPi image built):** project version
is `4.6.10` (`4.6.10.20261230164612`); the build script defaults are
`eblocker-coredns 0.9-12` (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3;
hardened unit/Unbound drop-in from 0.9-11, clean rebuild 0.9-12),
`eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker4`,
`eblocker-network-tools 2.4.5`, 29 bookworm backports with OpenSSH default
`1:10.7p2-1+deb12u0.eblocker1` (14 amd64/arm64 packages, pinned Debian-sid
`openssh_10.7p2-1`) and lists `3.1.0~daily+20261230164949`. PR #56 security
hardening (ICAP loopback `icapBindAddress=127.0.0.1`, systemd profiles
incl. NNP-neutral `icapserver`/`script_wrapper` exception,
`squid_reconfigure` systemd reload, Squid/Unbound version hiding, sysctl
hardening; H1–H3 fix round `11a81e2d`, VM106 retest 140/140), OpenSSH
10.7p2 (VM106 41/41, only client/common, no sshd/port 22, rollback 10.6p2
PASS) and DNS over TCP/53 for clients (`feat/dns-tcp-53-4610`, commits
`d471cc9f`/`636c7869`/`aa645d9a`; VM106 dev 74/74 PASS, rollback 4.6.9
clean; limits dynamic IPv6 host rules, `::1:53`, tun33/Tor/VPN views not
live-tested) are included; prep checks UI 608/608 in 48 files, Maven 3028
icapserver (7 skipped) + 86 certificate-validator, Go 110 PASS/build/race/
vet, CI/APT/updater/shell/YAML/link checks. Release `v4.6.10` (merge
`89321ba0`, tag object `186880e9`, Release ID `504233110`, 42 assets,
41/41 OK, notes 5,900 B, `Release packages` run `52794273972` success) was
synced to APT (505 checks OK, 41/41 byte-identical, attempt 1 in 22 s) and
verified live on VM106 **285/285 PASS** + 20/20 read-only final check
(baseline 16/18/8/19/14/7, Corefile `0451fb70…fc9f`, 0 failed units, no
sshd). **User decision continued: no new 4.6.10 RPi/VM images are built.**
Latest built RPi image remains `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`
(SHA-256 `2920f1a6…63090`), latest VM image remains
`4.6.4.20261224160745` (qcow2 `dcb7f348…`); Pi is off/not on site (no Pi
verification). `rpi/SHA256SUMS` 7/7, `images/SHA256SUMS` 12/12,
`artifacts/SHA256SUMS` 4 lines and context `SHA256SUMS` 4/4 are unchanged;
no 4.6.10 image entries. Out of scope: Debian Bookworm fixes (OpenSSL
2026-01-26, sudo/glibc/polkit), RPi kernel 6.12.25 separately, long-term
`script_wrapper` helper split, CI timing flake
`tests/ci/test-squid-boot-race.sh` (PR #56 Attempt 1, rerun green, not
weakened), H4 explicit forward proxy 3128 pre-existing intercept behavior,
F2/F3 backup-import follow-ups. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.10/{prep,release-apt,vm106-final,docs-final}/REPORT.md`,
`/var/lib/eblocker-vm/evidence/security-hardening-4610/` and
`/var/lib/eblocker-vm/evidence/dns-tcp-feedback-4610/vm106-dev/REPORT.md`.

**4.6.9 final release (historical; superseded by 4.6.10/v4.6.11; no new RPi image built):** project version
is `4.6.9`; the build script defaults to `eblocker-coredns 0.9-10`
(CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3),
`eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker4`,
`eblocker-network-tools 2.4.5` and the 29 bookworm security backports.
PR #54 local DNS zones/CoreDNS `localzones` plugin, Dependabot #52/#53 and
the 4.6.9 test/doc/version updates are included. Release `v4.6.9`
(annotated tag object `3b0a461b…` → merge `8faeb36a…`; Release ID
`503581064`, 42 assets = 41 `.deb` + `SHA256SUMS`, total 248,211,496 B;
`Release packages` run `52702502351` success; canonical
`/var/lib/eblocker-vm/final-release-4.6.9/` 41/41 OK, `SHA256SUMS`
`a1bde57e…07c70`; APT sync state `v4.6.9`, 502 checks OK, 41/41
byte-identical) was verified live on VM106 **245/245 PASS** + 15/15 final
check. **User decision: no new 4.6.9 VM/RPi images were built**; the latest
RPi image remains the 4.6.8 image below, the latest VM image remains 4.6.4.
Pi is off/not on site, so **no Pi live verification** for 4.6.9. The chat
context folder and product image manifests are unchanged (`rpi/SHA256SUMS`
7/7, `images/SHA256SUMS` 12/12, `artifacts/SHA256SUMS` 4 lines, context
`SHA256SUMS` 4/4); no 4.6.9 image entries. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.9/{prep,release-apt,vm106-final,docs-final}/REPORT.md`
and `/var/lib/eblocker-vm/evidence/local-dns-zones/`.

**4.6.8 final release (historical; latest built RPi image):** the build script defaulted to
`eblocker-coredns 0.9-9` (unchanged version; go-redis 9.6.3; CoreDNS 1.15.0
/ Go 1.27.5), `eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker4`
(unchanged), `eblocker-network-tools 2.4.5` and includes the exact arm64/all
Debian Bookworm backport packages (Unbound 1.26.3, Tor 0.4.9.18, OpenSSH
10.6p2 only in root-SSH mode) in its temporary local repository and final
verification. Project version is `4.6.8`; PR #49 Controlbar blocked-URL
display/masking and PR #50 Squid `missing_content_type` ACL fix are included;
4.6.7 (PR #47/#48), 4.6.6 (PR #46), 4.6.5 (PR #42–#45/#39/#40) and older
contents remain included.

Status: **final image built and verified (2026-12-25)** for release `v4.6.8`
(final app build `4.6.8.20261225021754`, Root-SSH mode; includes PR #49
Controlbar readable/decoded/structured/masked URLs, PR #50 Squid ACL fix,
retained 4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents and the RPi
auto-expand mechanism).

* **Image:** `/var/lib/eblocker-vm/images/rpi/eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`
  (`1,070,427,660` bytes / 1,020.8 MiB; raw `7,054,819,328` bytes / 6,728.0
  MiB; raw SHA-256
  `d90dd032c4cfee2c0c7428cc5922a6644ef9c109d5b827b3c4de19a64e2c4a5c`),
  SHA-256 `2920f1a6c1965dd543aa23f4917a21be8a992b32767fcc4d4c79f74bf5463090`;
  `rpi/SHA256SUMS` has **7 lines** (791 B; file SHA-256
  `67152369f544ec27d61ad4fbc47cf67ea68245a158ffbb8048d07b434d608121`:
  4.6.8 + 4.6.4 + 4.6.3 + 4.6.2 + 4.6.0 + 4.5.2 + 4.2.0; `sha256sum -c`
  7/7 OK). Retained previous/legacy images: `4.6.4.20261224160745`
  (1,067,259,988 B, `b025528d…6617`), `4.6.3.20261224050112`
  (1,068,421,852 B, `f337e58b…d8a3a`), `4.6.2.20261223222240`
  (1,081,919,736 B, `9e3dd76a…d493`), `4.6.0.20261223171545`
  (1,069,751,576 B, `7f602056…8141`), `4.5.2.20261223155000`
  (1,056,824,680 B, `0b2db212…ed982`) and `4.2.0.20261221103325`
  (1,047,816,224 B, `bc76e371…027d67`). 4.6.5, 4.6.6 and 4.6.7 had no own
  images; 4.5.1 remains removed. The chat context folder holds the 4.6.8 RPi
  copy and retained 4.2.0 RPi copy; the old RPi 4.6.4 context copy was
  removed (RPi 4.6.4/4.6.3/4.6.2/4.6.0/4.5.2 remain only under
  `/var/lib/eblocker-vm/images/rpi/`). **No 4.6.8 VM image was built**
  (explicit user deferral "Bitte erstmal kein VM image build"); the VM image
  remains 4.6.4.
* **Kernel note (open follow-up):** the final 4.6.8 image was built with
  `EBLOCKER_RPI_APT_UPGRADE=none` and keeps the standard kernel
  `6.12.25+rpt-rpi-v8`/`-2712` (`linux-image-rpi-v8 1:6.12.25-1+rpt1`; target
  `6.12.119` not included). Chroot APT simulation: **210 pending** base
  upgrades (19 kernel/Raspi, **0 eBlocker**, 1 `ssh` metapackage); the
  `dist-upgrade` blocker remains an open manual follow-up.
* **Base:** Raspberry Pi OS Lite 64-bit Bookworm 2025-05-13, unchanged
  (`443,120,736` bytes, `62d025b9bc7ca0e1facfec74ae56ac13978b6745c58177f081d39fbb8041ed45`).
* **Packages:** 9 eBlocker packages — application/UI/baseconfig/certificate
  validator `4.6.8.20261225021754` (`all`), `eblocker-lists`
  `3.1.0~daily+20261225022134` (`all`), `eblocker-squid-common`
  `7.8-1+eblocker4` (`all`), `eblocker-squid` `7.8-1+eblocker4` (`arm64`),
  `eblocker-coredns` `0.9-9` (`arm64`), `eblocker-network-tools` `2.4.5`
  (`arm64`); no `amd64` package (128 `all`, 532 `arm64`, 0 `amd64`); 9
  backport packages (`unbound`/`unbound-anchor`/`libunbound8`
  `1.26.3-0+deb12u0.eblocker1`, `tor`/`tor-geoipdb`
  `0.4.9.18-1+deb12u0.eblocker1`, `openssh-client`/`-common`/`-server`/
  `-sftp-server` `1:10.6p2-1+deb12u0.eblocker1`, root-SSH mode), 29 backport
  debs byte-identical to 4.6.4. 4.6.8 icapserver JAR
  `eblocker-icapserver_4.6.8.20261225021754_all.jar` 2,910,146 B SHA-256
  `03ab74f804a0d3fad47b640275c0dbd1e0606b8a8e9a640b79fecb685dca4ec2`
  (`Implementation-Version: 4.6.8`, `Build-Jdk-Spec: 21`,
  `HttpsShieldArchiveScanner` replaces legacy `HttpsShieldZipScanner`,
  archive deps commons-compress 1.28.0/xz 1.12/junrar 8.1.2, PR #49/#50
  markers); certvalidator JAR SHA `1c1ea741…`; crypto JAR 71,674 B SHA-256
  `f3b271a05c274e58a167291cc07def7b7fbd36b7c2811d9cf448d806195945d0`.
  Squid static config 7,653 B SHA-256
  `667d59c40c1afe551a8d8a5eabe6fb0abb08c75ed0dd2f15eec78232c1c89d57`
  with **unquoted** `acl missing_content_type rep_mime_type ^$` (1×, quoted
  0×), `download_response any-of`, `html_response`; dynamic `allow
  download_response` only at runtime in `STANDARD`/`STRICT`, `OFF`
  HTML-only. Squid unit `Requires=certvalidator.service`,
  `After=…certvalidator`, `TimeoutStartSec=300s`,
  `ExecStartPre=…wait-for-certvalidator` (helper default
  `EBLOCKER_CERTVALIDATOR_TIMEOUT:-240`), `Restart=on-failure`,
  `RestartSec=5s`; Squid postinst guard/placeholder `http_port 3128`
  retained. Certvalidator `After/Wants=eblocker-coredns.service`. QUIC
  service/path `ConditionPathExists`/`PathChanged` enabled, QUIC binaries
  arm64 `4a4d672a…`/amd64 `1771777c…`, Go 1.27.5, webtransport-go v0.12.0/
  quic-go v0.61.0. UI: `eBlockerOS Release 4.6.8` (5 files),
  `releases/tag/v4.6.8` (5), `Shedowe Edition` 1 settings file, HelpCenter
  `HELP_CENTER` markers 5, old 4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1/
  4.6.0/4.5.2 titles/URLs 0, `about-1.png` 0, `volunteer_activism` 0;
  settings JS `index-BJ4dNjTI.js` 1,482,886 B SHA-256 `2e0eb302…aa4c9`,
  CSS `index-DFIFbvrx.css` 47,286 B unchanged (`277ea54d…8fab`);
  Controlbar JS `index-BKObeOR5.js` 803,406 B SHA-256
  `c72faf34…9fab` with `BlockedUrlParams`/`ddforward`/`••••`/`is-masked`/
  `dd-api-key`/`fullText` markers; Auto-Expand installed/enabled, marker
  absent.
* **Root SSH:** enabled in this image (built with `EBLOCKER_RPI_ROOT_PASSWORD`
  from environment; value never documented/stored): active root hash,
  `PermitRootLogin yes`, `PasswordAuthentication yes`, `UsePAM yes`, port 22,
  `ssh.service` enabled, `ssh.socket` disabled,
  `eblocker-firstboot-sshkeys.service` enabled, no host keys baked in; real
  SSH login test in throwaway chroot PASS (correct exit 0, wrong exit 255).
  The new `4.6.8.20261225021754` image itself was **not booted on Pi
  hardware**; Pi 4 hardware was updated in place via APT to
  `4.6.8.20261225021754` (**304/304 PASS** + E2E 20/1/0; 5 upgrades = four
  app packages + lists, 2 planned reboots with Squid autostart
  `NRestarts=0`, Controlbar live **35/35**, Squid ACL fix **32/32**, badge
  contrast 6.34:1 light+dark and page badges 5.04:1/6.99:1, Splash/Message
  Center 4.6.8, Dark 14/14, Statusfilter 19/19, Nav 42/42, CoreDNS 14/14,
  Secure DNS 6/6, port 853/ICAP 6/6, filter 17/17, Backup v7 9/9, APT 6/6,
  PR #492 17/17, GitHub-CORS curl 8/8 + browser 6/6; baseline
  **13/15/8/14/19/7** incl. Shedowe-WLP/User 169, normalized hash
  before==after
  `80906abc22daf0028129fd0786c122e887147e640ded366d7e69f4fc29aa5e73`,
  kernel `6.18.70-v8+` and root 235G unchanged; earlier hardware history
  below).
* **USB Ethernet:** `firmware-realtek` with `rtl8153a-2.fw`, six USB net
  modules for both kernels (`6.12.25+rpt-rpi-v8`/`-2712`), no blacklists,
  helper + enabled service; verified statically in the 4.6.8 image and on Pi
  4 hardware (Realtek `r8152` USB 2.5GbE became `eth0`
  `192.168.50.131/24`, onboard `bcmgenet` `eth1` down, service active across
  updates).
* **Verification:** final `4.6.8.20261225021754` image: offline/chroot
  **556 OK, 0 FAIL** (`rpi/verify-run.log`, `verify-summary.txt`, exit 0;
  all 4.6.4 checks version-adjusted plus new 4.6.8 checks for Controlbar
  formatter/masking, Squid unquoted ACL/Download-Gate/Mimetypes,
  `TimeoutStartSec=300s`/helper 240 s, certvalidator `After/Wants=eblocker-coredns`,
  `HttpsShieldArchiveScanner`/EICAR/ClamAV, 7-line retention and 4.6.4
  preservation). **First verify run had 4 script expectation errors**
  (second intro variant had a duplicate closing period; legacy
  `HttpsShieldZipScanner` expected instead of current
  `HttpsShieldArchiveScanner`); corrected to exact/stronger 4.6.8 markers and
  second run **556 OK, 0 FAIL** without weakening. Auto-expand loop test on
  final 4.6.8 `.img.xz` copy: **Exit 0, `ALL CHECKS PASSED`** (p2
  12,713,984 → 21,102,592 sectors on +4 GiB copy, p1/MBR/Disk-ID unchanged,
  marker/idempotence runs 2/3, FSCK clean). **The new image file itself was
  not booted on Pi hardware.** Pi 4 hardware was updated via APT to
  `4.6.8.20261225021754` with exactly 5 upgrades (four app packages + lists
  `3.1.0~daily+20261225022134`; Squid/CoreDNS/network-tools/backports
  unchanged) and passed **304/304 checks** (83/83 system/baseline + 221/221
  feature, 0 failed units, 0 OOM, 10 core services; 2 planned reboots with
  `wait-for-certvalidator` status 0 and automatic Squid start, 0 boot-race
  lines; Controlbar live 35/35, Squid ACL 32/32, badge 6.34:1, Dark 14/14,
  Statusfilter 19/19, Nav 42/42, CoreDNS 14/14, Secure DNS 6/6, port
  853/ICAP 6/6, filter 17/17, Backup v7 9/9, APT 6/6, PR #492 17/17,
  GitHub-CORS curl 8/8 + browser 6/6; baseline 13/15/8/14/19/7,
  `STANDARD/true/STANDARD`, S26 `sslEnabled=false`, Ugreen sole
  `sslEnabled=true`; test device/user 176 removed, 10 old `.eblcfg` kept, 0
  new). Two initial Pi verify FAILs were test-script bugs (APT-history block
  extraction, Squid parse RC evidence file), corrected without weakening;
  old-boot transitional Squid ACL errors during APT upgrade stopped after
  config regeneration (03:46:23), both reboots and final had 0 ACL errors.
  Earlier Pi 4 hardware checks: `4.6.7` 289/289, `4.6.5` 267/267, `4.6.4`
  258/258, `4.6.3` 250/250, `4.6.2` 347/348 (1 FAIL badge contrast fixed in
  4.6.3), `4.6.1` 222/222, `4.6.0` 209/209, `4.5.2` 86/86, `4.5.1` 101/101,
  `4.5.0` 131/131, `4.4.1` 134/134, `4.4.0` 74/74, `4.3.2` 62/62, `4.3.1`
  51/51, `4.3.0` 62/62, `4.2.0.20261221103325` 23/23,
  `4.2.0.20261221091835` 20/20 incl. long-CN, initial
  `4.1.2.20261221033032` boot 47/47.
* **Build-script note (unmodified repo script):** the final 4.6.8 RPi image
  was built with the **unmodified repository script**
  `tools/rpi/build-rpi-image.sh` (SHA-256
  `f8ed69f21af22f87c2534310b3d73d9f98b5537bf0fd4db21e3c74e72bb03ff8`,
  diff vs 4.6.4 only Squid version defaults), including OpenSSH-10.6
  `grep -qix`, QUIC path-unit verification/enable and Auto-Expand; no
  temporary copy or patch. Historical 4.6.4 used `b71c1934…4a82d`;
  historical 4.6.3 used an external copy for four `grep -qix` lines
  (`evidence/4.6.3/rpi-image-final/logs/build-script-openssh-10.6-case.patch`).
* **Evidence:** Release `v4.6.8` (annotated tag object
  `038d8a593943d21390bcff25b053cde9c670aceb` on merge `6fa2bc9f`, GitHub
  Release ID `496842622`, 42 assets, Release packages run `51707922564`
  success; APT sync 41/41 byte-identical, 502 checks OK; VM106 42/42).
  Final build/chroot
  `/var/lib/eblocker-vm/evidence/4.6.8/rpi-image-final/REPORT.md`; Pi 4
  update/tests `/var/lib/eblocker-vm/evidence/4.6.8/rpi-final/REPORT.md`;
  feature evidence `/var/lib/eblocker-vm/evidence/4.6.8/{controlbar-url-display,squid-missing-ct,prep,release-apt}/REPORT.md`;
  historical 4.6.7/4.6.5/4.6.4/4.6.3/older evidence under
  `/var/lib/eblocker-vm/evidence/<version>/`.

**4.6.7 final release (historical; packages released, no 4.6.7 image built):**
the build script defaulted to `eblocker-coredns 0.9-9` and
`eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker4`; project version was
`4.6.7` with PR #47 (`72599a33`, `01f01956`, download protection gate
through Squid RESPMOD and QUIC/HTTP3 parity; `squid.static`
`missing_content_type` was quoted `"^$"` in 4.6.7, fixed to unquoted `^$` in
4.6.8 PR #50) and PR #48 (`212e721c`; `440f9d2d`, `bf1dedcf`, Controlbar
blocked-request details) and 4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents.
The release followed as tag `v4.6.7` (annotated tag object `64644975…` on
merge `cc1e60f3`, GitHub Release `496773484`, 42 assets; app
`4.6.7.20261225003923`, lists `3.1.0~daily+20261225004323`, Squid/-common
`7.8-1+eblocker4`, CoreDNS `0.9-9`, network-tools `2.4.5`, 29 backports;
APT sync 502 checks, 41/41 byte-identical; `SHA256SUMS` `9ab47e57…`). VM106
final passed 42/43 (the single FAIL was the quoted `missing_content_type`
ACL, fixed by PR #50 in 4.6.8); Pi 4 live update passed **289/289** + E2E
20/1/0, while no 4.6.7 RPi image was built. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.7/{prep,release-apt,vm106-final,rpi-final,download-gating,controlbar-details}/REPORT.md`.

**4.6.6 final release (historical; packages released, no 4.6.6 image built):**
the build script defaulted to `eblocker-coredns 0.9-9` and
`eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker4`; project version was
`4.6.6` with PR #46 (`6bb07287`, `73cf2044`, WebSocket/WebTransport
handshake through real eBlocker ICAP fixed in `eblocker-icapserver` and
`eblocker-quic-proxy`) and 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents. The
release followed as tag `v4.6.6` (annotated tag object `7c60b09a…` on merge
`d23a77b7`, GitHub Release `496713417`, 42 assets; app
`4.6.6.20261224231230`, lists `3.1.0~daily+20261224231603`, Squid/-common
`7.8-1+eblocker4`, CoreDNS `0.9-9`, network-tools `2.4.5`, 29 backports;
APT sync 502 checks, 41/41 byte-identical; `SHA256SUMS` `391c960b…`). PR #46
was verified by JUnit 5/Go tests and a temporary VM106 live swap with
baseline restored; no 4.6.6 RPi image was built and no Pi live run was part
of the release. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.6/{prep,release-apt,quic-ws-fix}/REPORT.md`.

**4.6.5 final release (historical; packages released, no 4.6.5 image built):**
the build script defaulted to `eblocker-coredns 0.9-9` and
`eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker4`; project version was
`4.6.5` with PR #42 (Squid first-boot timeout), PR #43 (IPv6 NDP/ICAP
session race + certvalidator CRL/OCSP address fallback + start after
eblocker-coredns), PR #44 (QUIC/HTTP3 WebSocket/WebTransport, 0-RTT 425, ECH
retry_configs, webtransport-go v0.12.0), PR #45 (deep archive/document
inspection ZIP/RAR4-5/7z/TAR/GZIP/BZIP2/XZ and OOXML/ODF/EPUB, limits,
STANDARD/STRICT, Squid MIME forwarding), PR #39/#40 (Vite 8.4.5/vue-tsc
3.4.4, maven-source-plugin 3.5.0) and PR #38/#37. The release followed as
tag `v4.6.5` (GitHub Release `496638353`, 42 assets; app
`4.6.5.20261224213254`, lists `3.1.0~daily+20261224213613`, Squid/-common
`7.8-1+eblocker4`, CoreDNS `0.9-9`, network-tools `2.4.5`, 29 backports);
Pi 4 live update passed **267/267** + E2E 20/1/0, while VM106 passed 46/47
(the single FAIL was the live WebSocket tunnel closing after the handshake,
fixed by PR #46 in 4.6.6). No 4.6.5 RPi image was built. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.5/{prep,release-apt,rpi-final}/REPORT.md`.

**4.6.4 final release (historical; retained previous built image):** the build script defaulted to
`eblocker-coredns 0.9-9` (rebuilt with go-redis 9.6.3; CoreDNS 1.15.0 /
Go 1.27.5) and `eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker3`
(fresh-install start guard) and includes the exact arm64/all Debian Bookworm
backport packages (Unbound 1.26.3, Tor 0.4.9.18, OpenSSH 10.6p2 only in
root-SSH mode) in its temporary local repository and final verification.
Project version is `4.6.4`; PR #38's OpenSSH-10.6 case-insensitive
`grep -qix` checks and QUIC path-unit verification/enable are in the
repository script, and PR #37 legacy cleanup, the dependency updates since
4.6.3 and the CoreDNS/Squid package bumps are included. 4.6.3 contents
(toolbar badge contrast 6.34:1, first-boot root auto-expand with unchanged
standard kernel/no dist-upgrade) and 4.6.2/4.6.1 fixes remain included.

Status: **final image built and verified (2026-12-24)** for release `v4.6.4`
(final app build `4.6.4.20261224160745`, Root-SSH mode, includes the 4.6.4
changes — PR #38 build hardening/start races, CoreDNS 0.9-9/Squid
7.8-1+eblocker3, PR #37 legacy cleanup — plus the retained 4.6.3 contents,
4.6.2 Shedowe Edition/About/Legal/HelpCenter changes, 4.6.1 Squid/CoreDNS
fixes, 4.6.0 PR #492/GitHub-CORS dynamic-import fix/security backports/Squid
7.8, and earlier 4.5.x/4.4.x/4.3.x protections).

* **Image:** `/var/lib/eblocker-vm/images/rpi/eblocker-rpi-4.6.4.20261224160745-arm64.img.xz`
  (`1,067,259,988` bytes / 1,017.8 MiB; raw `7,054,819,328` bytes / 6,728.0
  MiB; raw SHA-256
  `ff822708b2e370907ad6bd01a5d5335a9aac43a16d4e59dfafab576a13e0790d`),
  SHA-256 `b025528d9d67560108e76d32526faf6fb6aadcdb1fc435bccedda31e2db06617`;
  `SHA256SUMS` in the same directory has **6 lines** (4.6.4 + 4.6.3 + 4.6.2
  + 4.6.0 + 4.5.2 + 4.2.0; `sha256sum -c` 6/6 OK). Retained
  previous/legacy images: `4.6.3.20261224050112`
  (`1,068,421,852` bytes, SHA-256
  `f337e58bf720012b788faf41bbeb544ba983d7cea80058c3f3d11efdd36d8a3a`),
  `4.6.2.20261223222240` (`1,081,919,736` bytes, SHA-256
  `9e3dd76af64e5b7cc2597fb5102b86c13d98bf31d716fffd5b16e4266c49d493`),
  `4.6.0.20261223171545` (`1,069,751,576` bytes, SHA-256
  `7f60205609756f74e2eaac7e2983edb68f734c1387e0761dcfddba663d878141`),
  `4.5.2.20261223155000` (`1,056,824,680` bytes, SHA-256
  `0b2db212c26fc2a3cfee78670e23fce4cdf06b2a924d40751c200ec1b81ed982`) and
  `4.2.0.20261221103325` (`1,047,816,224` bytes, SHA-256
  `bc76e37136e9e461ecf025411dc476539e18e9aba4d24a3f7eac6e855e027d67`).
  The 4.5.1 image remains removed. At the time of the 4.6.4 release the chat
  context folder held the 4.6.4 RPi copy and the retained 4.2.0 RPi copy
  (the superseded 4.6.3 context copy was removed; RPi 4.6.3/4.6.2/4.6.0/4.5.2
  remain only under `/var/lib/eblocker-vm/images/rpi/`); the current 4.6.8
  context holds the 4.6.8 and 4.2.0 copies (see top).
* **Kernel note (open follow-up):** the final 4.6.4 image was built with
  `EBLOCKER_RPI_APT_UPGRADE=none` and keeps the standard kernel
  `6.12.25+rpt-rpi-v8`/`-2712` (`linux-image-rpi-v8 1:6.12.25-1+rpt1`; target
  `6.12.119` not included). The chroot APT simulation shows **210** pending
  base upgrades (19 kernel/Raspi, **0 eBlocker**, 1 `ssh` metapackage); the
  `dist-upgrade` blocker (resolver before final apt update; EXDEV on
  bind-mounted `/usr/bin/systemctl`) remains an open manual follow-up.
* **Base:** Raspberry Pi OS Lite 64-bit Bookworm 2025-05-13, unchanged
  (`443,120,736` bytes, SHA-256
  `62d025b9bc7ca0e1facfec74ae56ac13978b6745c58177f081d39fbb8041ed45`).
* **Packages:** 9 eBlocker packages — application/UI/baseconfig/certificate
  validator `4.6.4.20261224160745` (`all`), `eblocker-lists`
  `3.1.0~daily+20261224161043` (`all`), `eblocker-squid-common`
  `7.8-1+eblocker3` (`all`), `eblocker-squid` `7.8-1+eblocker3` (`arm64`),
  `eblocker-coredns` `0.9-9` (`arm64`, rebuilt by the 4.6.4 workflow;
  CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3; with Unbound/dns-root-data and
  `unbound-resolvconf` masked), `eblocker-network-tools` `2.4.5` (`arm64`,
  DHCP option 12); no `amd64` package (128 `all`, 532 `arm64`, 0 `amd64`).
  9 backport packages: `unbound`/`unbound-anchor`/`libunbound8`
  `1.26.3-0+deb12u0.eblocker1`, `tor`/`tor-geoipdb`
  `0.4.9.18-1+deb12u0.eblocker1`,
  `openssh-client`/`-common`/`-server`/`-sftp-server`
  `1:10.6p2-1+deb12u0.eblocker1` (`arm64`, root-SSH mode). The 4.6.4
  icapserver JAR `eblocker-icapserver_4.6.4.20261224160745_all.jar`
  (`2,882,297` B, SHA-256
  `b7ccd049931fff95292cfb50ab17bfdc0c7aeac8205234d5e46ce7abfc254dd0`) has
  `Implementation-Version: 4.6.4`, `Build-Jdk-Spec: 21`, and retained
  HttpsShield, PR #492, GitHub-CORS dynamic-import, VirusTotal/ZIP/Twitch/
  QUIC markers; 0 64-hex literals. Squid template SHA-256 `636ce4bd…47d860`
  with active `acl ipv4clients src ipv4` (1×; 0 active legacy `0.0.0.0/0`),
  `ssl_bump splice macsslport ipv4clients`; Squid static config
  `115ced2e…2b8e761` with FTP deny (`acl ftp_proto proto FTP`,
  `http_access deny ftp_proto`, no `Safe_ports port 21`, `cache deny all`);
  Squid unit `Requires=certvalidator.service`, `After=…certvalidator`,
  `ExecStartPre=…wait-for-certvalidator`, `Restart=on-failure`,
  `RestartSec=5s`; `eblocker-squid.postinst` with `--no-start`/keystore guard,
  exactly one restart call and placeholder `http_port 3128`; QUIC
  `eblocker-quic-proxy.service` with `ConditionPathExists` on cert/key and
  `eblocker-quic-proxy.path` with `PathChanged`/`Unit=` enabled, plus
  dispatcher/static binaries; `eblocker-crypto-2.9.8.jar` 71,674 B SHA-256
  `b5effd96394ca66d265b5a9fe6209478924b6e4f91087a035fc2394f8d30a0f9`. The
  UI bundle has `eBlockerOS Release 4.6.4` (5 files), `releases/tag/v4.6.4`
  (5), `Shedowe Edition` (5), HelpCenter `4 categories and 15 topics` (5),
  badge CSS `var(--eb-accent-hover,#a83c00)` / `#a83c00` in all 5 CSS bundles
  (settings JS `index-DRiAmtrD.js` 1,477,314 B, SHA-256
  `c86302ed0f30f3b1610141ea32989290174b7112154617b7e256107ffd2f7749`;
  settings CSS `index-DFIFbvrx.css` 47,286 B, SHA-256
  `277ea54dde170ccb4a1754289eb251c1c198c002bc2ddf462746dbe63fb68fab`),
  old 4.6.3/4.6.2/4.6.1/4.6.0/4.5.2/4.5.1/4.5.0/4.4.1 titles/URLs 0,
  `about-1.png` 0, `volunteer_activism` 0; About/Legal scoped donation
  terms 0; Auto-Expand script/unit installed and enabled, marker absent.
* **Root SSH:** enabled in this image (built with `EBLOCKER_RPI_ROOT_PASSWORD`
  from the environment; value never documented/stored): active root shadow
  hash, `PermitRootLogin yes`, `PasswordAuthentication yes`, `UsePAM yes`,
  port 22, `ssh.service` enabled, `ssh.socket` disabled,
  `eblocker-firstboot-sshkeys.service` enabled, no host keys baked in; real
  SSH login test in throwaway chroot succeeded (correct password exit 0,
  wrong exit 255). The new `4.6.4.20261224160745` image itself was **not
  booted on Pi hardware**; the Pi 4 hardware was updated in place via APT to
  `4.6.4.20261224160745` (**258/258** checks, 0 FAIL + E2E 20/1/0; 2 planned
  reboots, Squid autostart `NRestarts=0`, QUIC Path-Watcher active, UDP
  `:3140`, badge contrast 6.34:1, status filter 19/19, dark mode 14/14,
  branding/help 14/14, CoreDNS 14/14, Secure DNS 6/6, port 853/ICAP 6/6,
  filter 17/17, Backup v7 9/9, APT 6/6, PR #492 17/17, GitHub-CORS curl 8/8
  + browser 6/6 with 42 initial + 14 dynamic chunks, 0 CORS errors;
  baseline **13/15/8/14/19/7** incl. real device Shedowe-WLP/User 169,
  normalized hash before==after
  `80906abc22daf0028129fd0786c122e887147e640ded366d7e69f4fc29aa5e73`,
  kernel `6.18.70-v8+` and root 235G unchanged; earlier hardware history
  below).
* **USB Ethernet:** `firmware-realtek` with `rtl8153a-2.fw`, six USB net
  modules for both kernels (`6.12.25+rpt-rpi-v8`/`-2712`), no blacklists,
  helper + enabled service; verified statically in the 4.6.4 image and on
  Pi 4 hardware during earlier/current updates with a Realtek `r8152` USB
  2.5GbE adapter (`eth0` `192.168.50.131/24`, onboard `bcmgenet` `eth1`
  down, service active across updates).
* **Verification:** final `4.6.4.20261224160745` image: offline/chroot
  **500 OK, 0 FAIL** (`rpi/verify-run.log`, `verify-summary.txt`, exit 0;
  all 4.6.3 checks version-adjusted plus new 4.6.4 checks for QUIC
  CA-gating/Path-Unit, Squid unit/postinst/placeholder config, 42-asset set
  with `SHA256SUMS` hash, build verification package lines and 6-line
  retention incl. unchanged 4.6.3 image; `e2fsck`/`fsck.vfat`/`xz -t`/
  `sha256sum`, image SHA unchanged before/after verify, 9 eBlocker + 9
  backport packages installed, no amd64, `dpkg --audit` empty,
  `unbound-resolvconf` masked, root SSH login test, no VirusTotal key in
  image). Auto-expand mounted-image loop test on the final 4.6.4 `.img.xz`
  copy: **Exit 0, `ALL CHECKS PASSED`** (p2 12,713,984 → 21,102,592 sectors
  on the +4 GiB copy, p1/MBR/Disk-ID unchanged, marker/idempotence runs 2/3,
  FSCK clean). **The new image file itself was not booted on Pi hardware.**
  Pi 4 hardware was updated via APT to `4.6.4.20261224160745` (exactly 9
  upgrades: eight eBlocker packages — four app packages, lists
  `3.1.0~daily+20261224161043`, CoreDNS `0.9-9`, Squid/-common
  `7.8-1+eblocker3` — plus Debian-Security `libc-ares2` `1.18.1-3+deb12u1`)
  and passed **258/258** checks (0 failed units, 0 OOM, 10 core services;
  2 planned reboots with `wait-for-certvalidator` status 0 and automatic
  Squid start, 0 boot-race lines; status filter 19/19, dark mode 14/14,
  badge 6.34:1, Splash/Message-Center 4.6.4, branding/help 14/14, CoreDNS
  14/14, Secure DNS 6/6, port 853/ICAP 6/6 (300/300 OPTIONS), filter 17/17,
  Backup v7 9/9, APT 6/6, PR #492 17/17, GitHub-CORS curl 8/8 + browser
  6/6; baseline 13/15/8/14/19/7, `STANDARD/true/STANDARD`, S26
  `sslEnabled=false`, Ugreen sole `sslEnabled=true`; test device/user
  removed). Earlier Pi 4 hardware checks: `4.6.3` **250/250**, `4.6.2`
  347/348 (1 FAIL toolbar badge contrast 3.8:1, fixed in 4.6.3), `4.6.1`
  222/222, `4.6.0` 209/209, `4.5.2` 86/86, `4.5.1` 101/101, `4.5.0`
  131/131, `4.4.1` 134/134, `4.4.0` 74/74, `4.3.2` 62/62, `4.3.1` 51/51,
  `4.3.0` 62/62, `4.2.0.20261221103325` 23/23,
  `4.2.0.20261221091835` 20/20 incl. long-CN, initial
  `4.1.2.20261221033032` boot 47/47.
* **Build-script note (OpenSSH 10.6 and QUIC path unit):** the final 4.6.4
  RPi image was built with the **unmodified repository script**
  `tools/rpi/build-rpi-image.sh` (SHA-256
  `b71c1934aaa5845a921e3b392388f16ea109c86c1a162a082b433d9f1b34a82d`),
  which includes PR #38's four case-insensitive `grep -qix` checks and the
  QUIC path-unit verification/enablement; no temporary script copy or patch
  was needed. Historical 4.6.3 used an external copy with four
  `grep -qx`→`grep -qix` lines patched (`evidence/4.6.3/rpi-image-final/logs/build-script-openssh-10.6-case.patch`).
* **Evidence:** Release `v4.6.4` (annotated tag object `c1badf71…8d04` on
  commit `5cbb403a`, GitHub Release ID `496343035`, 42 assets, release run
  `51621167443` success; APT sync 41/41 byte-identical, 553 checks OK).
  Final build/chroot
  `/var/lib/eblocker-vm/evidence/4.6.4/rpi-image-final/REPORT.md`;
  Pi 4 update/tests `/var/lib/eblocker-vm/evidence/4.6.4/rpi-final/REPORT.md`;
  historical `/var/lib/eblocker-vm/evidence/4.6.3/{rpi-image-final,rpi-final}/REPORT.md`
  and older version directories below.

**4.6.3 final release (historical):** the build script
defaulted to `eblocker-coredns 0.9-8` and `eblocker-squid`/
`eblocker-squid-common 7.8-1+eblocker2` and included the exact arm64/all
Debian Bookworm backport packages (Unbound 1.26.3, Tor 0.4.9.18, OpenSSH
10.6p2 only in root-SSH mode) in its temporary local repository and final
verification. Project version was
`4.6.3` (toolbar edition badge contrast fix to WCAG AA 6.34:1; 4.6.2
Shedowe Edition branding/About/Legal/offline help and 4.6.1 fixes remain
included). New 4.6.3 images install and enable the first-boot root
auto-expand mechanism (see below) while keeping the standard Linux kernel
unchanged and performing no `dist-upgrade`.

Status: **final image built and verified (2026-12-24)** for release `v4.6.3` (historical),
final app build `4.6.3.20261224050112` (Root-SSH mode, includes the 4.6.3
changes — toolbar badge contrast 6.34:1 and first-boot root auto-expand —
plus the retained 4.6.2 Shedowe Edition/About/Legal/HelpCenter changes,
4.6.1 Squid/CoreDNS fixes, 4.6.0 PR #492/GitHub-CORS dynamic-import fix/
security backports/Squid 7.8, and earlier 4.5.x/4.4.x/4.3.x protections).

* **Image:** `/var/lib/eblocker-vm/images/rpi/eblocker-rpi-4.6.3.20261224050112-arm64.img.xz`
  (`1,068,421,852` bytes / 1,018.9 MiB; raw `7,054,819,328` bytes / 6,728.0 MiB;
  raw SHA-256
  `5f9b1feaa23ea5e15b12ccf428e2b74425d06f6f08ebcb8c718a66cfbcca1d12`),
  SHA-256 `f337e58bf720012b788faf41bbeb544ba983d7cea80058c3f3d11efdd36d8a3a`;
  `SHA256SUMS` in the same directory has **5 lines** (4.6.3 + 4.6.2 + 4.6.0 +
  4.5.2 + 4.2.0; `sha256sum -c` 5/5 OK). Retained previous/legacy images:
  `4.6.2.20261223222240` (`1,081,919,736` bytes, SHA-256
  `9e3dd76af64e5b7cc2597fb5102b86c13d98bf31d716fffd5b16e4266c49d493`),
  `4.6.0.20261223171545` (`1,069,751,576` bytes, SHA-256
  `7f60205609756f74e2eaac7e2983edb68f734c1387e0761dcfddba663d878141`),
  `4.5.2.20261223155000` (`1,056,824,680` bytes, SHA-256
  `0b2db212c26fc2a3cfee78670e23fce4cdf06b2a924d40751c200ec1b81ed982`) and
  `4.2.0.20261221103325` (`1,047,816,224` bytes, SHA-256
  `bc76e37136e9e461ecf025411dc476539e18e9aba4d24a3f7eac6e855e027d67`).
  The 4.5.1 image remains removed. At the time of the 4.6.3 release the chat
  context folder held the 4.6.3 RPi copy and the retained 4.2.0 RPi copy
  (the superseded 4.5.2 context copy was removed; RPi 4.6.2/4.6.0/4.5.2 remain
  only under `/var/lib/eblocker-vm/images/rpi/`); the current 4.6.8 context
  holds the 4.6.8 and 4.2.0 copies (see top).
* **Kernel note (open follow-up):** the final 4.6.3 image was built with
  `EBLOCKER_RPI_APT_UPGRADE=none` and keeps the standard kernel
  `6.12.25+rpt-rpi-v8`/`-2712` (`linux-image-rpi-v8 1:6.12.25-1+rpt1`; target
  `6.12.119` not included). The chroot APT simulation shows **210** pending
  base upgrades (19 kernel/Raspi, **0 eBlocker**, 1 `ssh` metapackage); the
  `dist-upgrade` blocker (resolver before final apt update; EXDEV on
  bind-mounted `/usr/bin/systemctl`) remains open for a follow-up release.
* **Base:** Raspberry Pi OS Lite 64-bit Bookworm 2025-05-13, unchanged
  (`443,120,736` bytes, SHA-256
  `62d025b9bc7ca0e1facfec74ae56ac13978b6745c58177f081d39fbb8041ed45`).
* **Packages:** 9 eBlocker packages — application/UI/baseconfig/certificate
  validator `4.6.3.20261224050112` (`all`), `eblocker-lists`
  `3.1.0~daily+20261224050524` (`all`), `eblocker-squid-common`
  `7.8-1+eblocker2` (`all`), `eblocker-squid` `7.8-1+eblocker2` (`arm64`),
  `eblocker-coredns` `0.9-8` (`arm64`, rebuilt by the 4.6.3 workflow; with
  Unbound/dns-root-data and `unbound-resolvconf` masked),
  `eblocker-network-tools` `2.4.5` (`arm64`, DHCP option 12); no `amd64`
  package (128 `all`, 532 `arm64`, 0 `amd64`). 9 backport packages:
  `unbound`/`unbound-anchor`/`libunbound8`
  `1.26.3-0+deb12u0.eblocker1`, `tor`/`tor-geoipdb`
  `0.4.9.18-1+deb12u0.eblocker1`,
  `openssh-client`/`-common`/`-server`/`-sftp-server`
  `1:10.6p2-1+deb12u0.eblocker1` (`arm64`, root-SSH mode). The 4.6.3
  icapserver JAR `eblocker-icapserver_4.6.3.20261224050112_all.jar`
  (`2,882,298` B, SHA-256
  `45e9b6478d7e2c5f5cf6d2d46e57d7c212c3eaff655f6e7f9ef6fa113f131e10`) has
  `Implementation-Version: 4.6.3`, `Build-Jdk-Spec: 21`, 9 HttpsShield
  classes, PR #492 classes, GitHub-CORS dynamic-import fix and retained
  VirusTotal/ZIP/Twitch/QUIC markers; 0 64-hex literals. Squid template
  SHA-256 `636ce4bd…47d860` with active `acl ipv4clients src ipv4` (1×; 0
  active legacy `0.0.0.0/0`), `ssl_bump splice macsslport ipv4clients`; Squid
  static config `115ced2e…2b8e761` with FTP deny (`acl ftp_proto proto FTP`,
  `http_access deny ftp_proto`, no `Safe_ports port 21`, `cache deny all`);
  Squid unit `Requires=certvalidator.service`, `After=…certvalidator`,
  `ExecStartPre=…wait-for-certvalidator`, `Restart=on-failure`,
  `RestartSec=5s`; 6 Netty-QUIC jars and QUIC proxy dispatcher/static
  binaries/unit enabled; `eblocker-crypto-2.9.8.jar` is 71,674 B SHA-256
  `0b35b2bd592ca081db1880c1e482730cc4a47207592bb6886c37cc7c1f8cc462`. The
  UI bundle has `eBlockerOS Release 4.6.3` (5 files), `releases/tag/v4.6.3`
  (5), `Shedowe Edition` (5), HelpCenter `4 categories and 15 topics` (5),
  badge CSS `var(--eb-accent-hover,#a83c00)` / `#a83c00` in all 5 CSS bundles
  (`settings/assets/index-DFIFbvrx.css` 47,286 B, settings JS
  `index-Cl-60atw.js` 1,474,964 B), old 4.6.2/4.6.1/4.6.0/4.5.2 titles/URLs 0,
  `about-1.png` 0, `volunteer_activism` 0; About/Legal scoped donation
  terms 0; Auto-Expand script/unit installed and enabled, marker absent.
* **Root SSH:** enabled in this image (built with `EBLOCKER_RPI_ROOT_PASSWORD`
  from the environment; value never documented/stored): active root shadow
  hash, `PermitRootLogin yes`, `PasswordAuthentication yes`, `UsePAM yes`,
  port 22, `ssh.service` enabled, `ssh.socket` disabled,
  `eblocker-firstboot-sshkeys.service` enabled, no host keys baked in; real
  SSH login test in throwaway chroot succeeded (correct password exit 0,
  wrong exit 255). The new `4.6.3.20261224050112` image itself was **not
  booted on Pi hardware**; the Pi 4 hardware was updated in place via APT to
  `4.6.3.20261224050112` (**250/250** checks, 0 FAIL + E2E 20/1/0; badge
  contrast 6.34:1, status filter 19/19, dark mode 14/14, branding/help 14/14,
  GitHub-CORS 42 initial + 14 dynamic chunks with 0 errors, 2 reboots with
  automatic Squid start, baseline 12/14/8/14/19/7, kernel `6.18.70-v8+` and
  root 235G unchanged; earlier hardware history below).
* **USB Ethernet:** `firmware-realtek` with `rtl8153a-2.fw`, six USB net
  modules for both kernels (`6.12.25+rpt-rpi-v8`/`-2712`), no blacklists,
  helper + enabled service; verified statically in the 4.6.3 image and on
  Pi 4 hardware during earlier updates with a Realtek `r8152` USB 2.5GbE
  adapter (`eth0` `192.168.50.131/24`, onboard `bcmgenet` `eth1` down,
  service active across updates).
* **Verification:** final `4.6.3.20261224050112` image: offline/chroot
  **465 OK, 0 FAIL** (`rpi/verify-run.log`, `verify-summary.txt`, exit 0; all
  4.6.2 checks version-adjusted plus 4.6.3 checks for UI title/URL/
  highlights/Shedowe/badge/About/Legal/Help/Splash/Message-Center and
  auto-expand installation/unit/enable/marker/syntax/build-integration;
  `e2fsck`/`fsck.vfat`/`xz -t`/`sha256sum`, image SHA unchanged before/after
  verify, 9 eBlocker + 9 backport packages installed, no amd64,
  `dpkg --audit` empty, `unbound-resolvconf` masked, root SSH login test, no
  VirusTotal key in image). Auto-expand mounted-image loop test on the final
  4.6.3 `.img.xz` copy: **Exit 0, `ALL CHECKS PASSED`** (p2
  12,713,984 → 21,102,592 sectors on the +4 GiB copy, p1/MBR/Disk-ID
  unchanged, marker/idempotence runs 2/3, FSCK clean). **The new image file
  itself was not booted on Pi hardware.** Pi 4 hardware was updated via APT
  to `4.6.3.20261224050112` (exactly 5 upgrades: four app packages + lists
  `3.1.0~daily+20261224050524`; CoreDNS/network-tools/Squid/Unbound/Backports
  unchanged) and passed **250/250** checks (0 failed units, 0 OOM, 10 core
  services; 2 planned reboots with `wait-for-certvalidator` status 0 and
  automatic Squid start; status filter 19/19, dark mode 14/14, badge 6.34:1,
  Splash/Message-Center 4.6.3, branding/help 14/14, CoreDNS 14/14, Secure
  DNS 6/6, port 853/ICAP 6/6 (300/300 OPTIONS), filter 17/17, Backup v7 9/9,
  APT 6/6, PR #492 17/17, GitHub-CORS curl 8/8 + browser 6/6; baseline
  12/14/8/14/19/7, `STANDARD/true/STANDARD`, S26 `sslEnabled=false`, Ugreen
  sole `sslEnabled=true`; test device removed). Earlier Pi 4 hardware
  checks: `4.6.2` 347/348 (1 FAIL toolbar badge contrast 3.8:1, fixed in
  4.6.3), `4.6.1` 222/222, `4.6.0` 209/209, `4.5.2` 86/86, `4.5.1` 101/101,
  `4.5.0` 131/131, `4.4.1` 134/134, `4.4.0` 74/74, `4.3.2` 62/62, `4.3.1`
  51/51, `4.3.0` 62/62, `4.2.0.20261221103325` 23/23,
  `4.2.0.20261221091835` 20/20 incl. long-CN, initial
  `4.1.2.20261221033032` boot 47/47.
* **Build-script note (OpenSSH 10.6):** the final 4.6.3 RPi image was built
  with a temporary external script copy whose four `sshd -T` checks used
  `grep -qix` instead of `grep -qx` (OpenSSH 10.6p2 emits Mixed Case; patch
  `/var/lib/eblocker-vm/evidence/4.6.3/rpi-image-final/logs/build-script-openssh-10.6-case.patch`).
  The repository `tools/rpi/build-rpi-image.sh` now includes the four
  case-insensitive `grep -qix` checks, so no temporary script copy is needed
  for subsequent Root-SSH builds.
* **Evidence:** Release `v4.6.3` (annotated tag object `52c7404f…b740` on
  commit `1631feed`, GitHub Release ID `495652027`, 42 assets) was
  built/published by `Release packages` run `51513654821`
  (`completed/success`; APT sync 41/41 byte-identical, 614 checks OK). Final
  build/chroot `/var/lib/eblocker-vm/evidence/4.6.3/rpi-image-final/REPORT.md`;
  Pi 4 update/tests `/var/lib/eblocker-vm/evidence/4.6.3/rpi-final/REPORT.md`;
  historical `/var/lib/eblocker-vm/evidence/4.6.2/rpi-image-final/` and
  `.../4.6.2/rpi-final/`, `/var/lib/eblocker-vm/evidence/4.6.0/...`,
  `/var/lib/eblocker-vm/evidence/4.5.2/...`, 4.5.1, 4.5.0, 4.4.x, 4.3.x,
  `.../pi-rpi-4.2.0.20261221103325/`,
  `/var/lib/eblocker-vm/evidence/pi4-4.2.0.20261221103325/REPORT.md`.

**Historical preparation notes:**

**4.6.5 preparation (historical; no package/image built by prep):** the
project version is 4.6.5; the build script defaults to
`eblocker-coredns 0.9-9` (unchanged) and `eblocker-squid`/
`eblocker-squid-common 7.8-1+eblocker4` (first-boot timeout hardening) and
includes PR #42/#43/#44/#45 plus PR #39/#40; 4.6.4/4.6.3/4.6.2/4.6.1
contents remain included. No package or 4.6.5 image, APT publication,
push/tag/release or Pi/VM106 change was performed; the latest built image
remains 4.6.4.20261224160745. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.5/prep/REPORT.md`.

**4.6.4 preparation (historical; final release above):** the project
version is 4.6.4; the build script defaults to
`eblocker-coredns 0.9-9` and `eblocker-squid`/`eblocker-squid-common
7.8-1+eblocker3` and includes PR #38 (OpenSSH 10.6 `grep -qix` checks,
QUIC path-unit verification/enable), PR #37 legacy cleanup, the dependency
updates since 4.6.3 and the CoreDNS/Squid package bumps; 4.6.3 contents
(toolbar badge contrast 6.34:1, RPi first-boot root auto-expand with
standard kernel unchanged/no dist-upgrade) and 4.6.2/4.6.1 fixes remain
included. That prep step did not build packages/images, tag/release, publish
APT or change Pi/VM106; the release build ran via GitHub Actions and the
image was built afterwards (above). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.4/prep/REPORT.md`.

**4.6.3 preparation (historical, at that time no package/image built by
prep):** the project version was 4.6.3 (toolbar edition badge contrast fix to
WCAG AA 6.34:1; 4.6.2 features such as Shedowe Edition branding, revised
About/Legal pages without donation links and integrated offline help remain
included, as do the 4.6.1 fixes). New images built from this branch install
and enable the first-boot root auto-expand mechanism while keeping the
standard Linux kernel unchanged and performing no `dist-upgrade`. No package
or 4.6.3 image was built by that prep step and no 4.6.3 push/tag/release, APT
publication or Pi/VM106 change was performed by it; the release build ran via
GitHub Actions and the image was built separately afterwards (above).

**4.6.2 preparation (historical, image not yet built at that time):** the
build script defaulted to `eblocker-coredns 0.9-8` and
`eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker2` and included the
exact arm64/all Debian Bookworm backport packages (Unbound 1.26.3, Tor
0.4.9.18, OpenSSH 10.6p2 only in root-SSH mode). The project version was
4.6.2 (Shedowe Edition branding, revised About/Legal pages without donation
links and integrated offline help); a 4.6.2 product image was subsequently
built and verified without the later auto-expand change (409 OK/0 FAIL;
retained).

**4.6.1 preparation (historical, image not built):** the build script
defaulted to `eblocker-coredns 0.9-8` and
`eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker2` and included the
exact arm64/all Debian Bookworm backport packages. The project version was
4.6.1; no 4.6.1 image was built (live VM106/Pi updates only).

**4.6.0 preparation (historical, image built later):** the build script
defaulted to `eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker1` and
included the exact arm64/all Debian Bookworm backport packages. The former
local arm64 Squid 7.8 blocker was resolved (amd64 and arm64 packages built
and verified, 122/122 tests each), and the project version was 4.6.0. A
4.6.0 image was subsequently built and verified (389 OK/0 FAIL; retained).

## 1. Base image

| Property | Value |
| --- | --- |
| Base | Raspberry Pi OS Lite 64-bit Bookworm, release 2025-05-13 (pi-gen stage2, Debian 12.10 arm64) |
| Default file | `/var/lib/eblocker-vm/images/rpi/2025-05-13-raspios-bookworm-arm64-lite.img.xz` (`EBLOCKER_RPI_BASE_IMAGE`) |
| Compressed size / SHA-256 | 443,120,736 bytes / `62d025b9bc7ca0e1facfec74ae56ac13978b6745c58177f081d39fbb8041ed45` |
| Layout | MBR, disk identifier `0xd9c86127`; p1 FAT32 `bootfs` 512 MiB (`PARTUUID d9c86127-01`), p2 ext4 `rootfs` (~2.06 GiB, `PARTUUID d9c86127-02`) |
| Kernel / boot | `kernel8.img` and `kernel_2712.img` (`6.12.25+rpt`), `initramfs8`/`initramfs_2712`, 356 overlays |
| Default network | NetworkManager (no ifupdown, no dhcpcd5), `eth0`/`wlan0` because predictable naming is already disabled |

The base `.img.xz` is **only read** and never modified. The script records its
SHA-256 before the build and checks it again in the cleanup trap. The image is
decompressed into a disposable work directory, grown by 4096 MiB by default
(`EBLOCKER_RPI_ROOT_EXTRA_MB`) and the second partition is extended to the end
of the disk with `sfdisk` while preserving the MBR disk identifier, partition 1
and the root `PARTUUID`.

The base image contains Raspberry Pi OS first-boot hooks
(`init=/usr/lib/raspberrypi-sys-mods/firstboot`, `userconfig.service`,
`sshswitch.service`, `regenerate_ssh_host_keys.service`, the `pi` user with
`NOPASSWD` sudo, no SSH host keys). The build removes/disables them, removes
the `init=` hook from `cmdline.txt`, adds `net.ifnames=0`, and by default
keeps `openssh-server` installed but disabled (`ssh.service`/`ssh.socket`
disabled and not masked, no port-22 units enabled, no host keys, root locked).
If `EBLOCKER_RPI_ROOT_PASSWORD` is set (non-empty), root SSH password login is
enabled instead and SSH host keys are generated on each Pi's first boot (see
section 5). The image also maps a USB Ethernet adapter to `eth0` at boot.

New images built from this branch (4.6.3, 4.6.4 and 4.6.8; no 4.6.5, 4.6.6
or 4.6.7 images were built) install and enable the first-boot root
auto-expand script/unit described in
[Root partition auto-expand on first boot](#root-partition-auto-expand-on-first-boot-new-images).
The 4.6.8 and retained 4.6.4 product images contain it (script/unit
byte-identical to repo, marker absent, loop test PASS); the existing `4.6.2`
product image and older images were built before that change and do not
contain it.

## 2. ARM64 package prerequisites

The build needs nine eBlocker packages, split by architecture:

**Architecture: `all`** (from `EBLOCKER_RPI_ALL_DEB_DIR`, default
`/var/lib/eblocker-vm/debs`; a colon-separated list is accepted):

* `eblocker-baseconfig`
* `eblocker-icapserver`
* `eblocker-ui`
* `eblocker-certificate-validator`
* `eblocker-lists` (version pattern `3.1.0~daily+<14 digits>`)
* `eblocker-squid-common` (`7.8-1+eblocker4` by default)

The four application packages must share one coherent build-qualified version
(`4.7.0.<14-digit timestamp>` for new builds; the current latest published
RPi image remains `4.6.8.20261225021754`; no 4.6.9, 4.6.10, 4.6.11, 4.6.12,
4.6.13, 4.6.14 or 4.7.0 image was built (the 4.6.9/4.6.10/4.6.11 releases used
packages only and build no images, the 4.6.12/4.6.13/4.6.14 releases build no
images, user decision; 4.7.0 preparation builds no image, no user image
decision requested) and no
4.6.5, 4.6.6 or 4.6.7
RPi image was built;
retained previous product images are `4.6.4.20261224160745`,
`4.6.3.20261224050112`, `4.6.2.20261223222240`, `4.6.0.20261223171545`,
`4.5.2.20261223155000` and `4.2.0.20261221103325`; earlier
4.5.1/4.5.0/4.4.1/4.4.0/4.3.2/4.3.1/4.3.0
builds included `4.5.1.20261223032248`, `4.5.0.20261222192856`,
`4.4.1.20261222173649`, `4.4.0.20261222054000`, `4.3.2.20261222033311`,
`4.3.1.20261221225203` and `4.3.0.20261221195124`, and the historical baseline
was `4.1.2.20261221033032`). If `EBLOCKER_EXPECTED_VERSION` is empty, the script
selects the newest coherent set and fails if the four versions differ; set
`EBLOCKER_EXPECTED_VERSION` to pin an exact release (for example the latest
published image build `4.6.8.20261225021754`; a future 4.7.0 image build
would use `4.7.0.<timestamp>` (no 4.7.0 image is built in release preparation),
the 4.6.14/4.6.13/4.6.12/4.6.11/4.6.10/4.6.9/4.6.7
package release baselines are `4.6.14.20261231111111`/
`4.6.13.20261231095159`/`4.6.12.20261231064930`/`4.6.11.20261231043649`/
`4.6.10.20261230164612`/`4.6.9.20261230072516`/`4.6.7.20261225003923`, and no
4.6.5/4.6.6/4.6.7/4.6.9/4.6.10/4.6.11/4.6.12/4.6.13/4.6.14 image is built).

**Architecture: `arm64`** (from `EBLOCKER_RPI_ARM64_DEB_DIR`, default
`/var/lib/eblocker-vm/rpi-build/debs`):

| Package | Default expected version |
| --- | --- |
| `eblocker-coredns` | `0.9-14` |
| `eblocker-network-tools` | `2.4.5` |
| `eblocker-squid` | `7.8-1+eblocker4` |

Expected versions can be overridden with `EBLOCKER_EXPECTED_COREDNS_VERSION`,
`EBLOCKER_EXPECTED_NETWORK_TOOLS_VERSION`, `EBLOCKER_EXPECTED_SQUID_VERSION`
and `EBLOCKER_EXPECTED_SQUID_COMMON_VERSION`.

**Debian security backports** are selected from
`EBLOCKER_RPI_BACKPORTS_DEB_DIR` (default
`$ARM64_DEB_DIR:$ALL_DEB_DIRS`, i.e. `$EBLOCKER_RPI_ARM64_DEB_DIR` and
`$EBLOCKER_RPI_ALL_DEB_DIR`):

| Package | Default expected version | Architecture |
| --- | --- | --- |
| `unbound`, `unbound-anchor`, `libunbound8` | `1.26.3-0+deb12u0.eblocker1` | `arm64` |
| `tor` | `0.4.9.18-1+deb12u0.eblocker1` | `arm64` |
| `tor-geoipdb` | `0.4.9.18-1+deb12u0.eblocker1` | `all` |
| `openssh-client`, `openssh-common`, `openssh-server`, `openssh-sftp-server` | `1:10.7p2-1+deb12u0.eblocker1` | `arm64` (both modes; disabled by default) |

They can be overridden with `EBLOCKER_EXPECTED_UNBOUND_VERSION`,
`EBLOCKER_EXPECTED_TOR_VERSION` and `EBLOCKER_EXPECTED_OPENSSH_VERSION`. All
selected backport packages are copied into the temporary local build repository
and installed with exact version pins in both modes: the default image needs
`openssh-server` because `eblocker-baseconfig` depends on it and keeps it
installed but disabled, while root-SSH mode additionally enables root password
login. Their versions and architectures are verified before and after
finalization.

`eblocker-coredns` 0.9-14 declares runtime dependencies on `unbound`,
`unbound-anchor` and `dns-root-data`. With the backport local repository,
the exact backport packages above are installed even with
`--no-install-recommends`; `/etc/unbound/unbound.conf.d/eblocker-dnssec.conf`
is verified and `unbound.service` is enabled in the finalized image.

Only `Architecture: arm64` files are accepted from the arm64 directory; amd64
packages are never substituted. If an arm64-native package is missing, the
script lists every missing package and exits with an error before any image
work starts.

The final APT repository used inside the image must contain
`main/binary-arm64/Packages` (and the `Architecture: all` packages in it). With
`EBLOCKER_RPI_VERIFY_FINAL_APT=1` (default) the build runs `apt-get update`
against the final HTTPS repository inside the image and fails if the arm64
index/verification is not available. `EBLOCKER_RPI_VERIFY_FINAL_APT=0` is only
for intermediate tests and still installs the final source list, keyring and CA
into the image.

## 3. Prerequisites and invocation

Run as `root` on a Debian/Ubuntu build host with:

* `qemu-aarch64-static` and an enabled `binfmt_misc` handler
  (`/proc/sys/fs/binfmt_misc/qemu-aarch64`; the script tries
  `systemctl restart systemd-binfmt` if necessary),
* `xz`, `sha256sum`, `dpkg`, `dpkg-deb`, `sfdisk`, `losetup`, `dmsetup`,
  `e2fsck`, `resize2fs`, `fsck.vfat`, `mkfs.vfat`, `blkid`, `blockdev`,
  `findmnt`, `flock`, `chroot`, `mount`, `umount`, `curl`, `gpg`, `gpgv`,
  `stat`, `truncate`, `sync`,
* the base `.img.xz`, the architecture `all` packages and the three arm64
  packages,
* network access inside the chroot to the Debian and Raspberry Pi OS
  repositories for base dependencies (unless cached/proxied), and access to
  the final LAN APT repository for `EBLOCKER_RPI_VERIFY_FINAL_APT=1`.

The build operates on a disposable copy in the work directory and uses a lock
(`flock` on `<work dir>/.build.lock`) to prevent two concurrent builds in the
same work root. The output directory is written only after verification,
compression and `xz -t` succeed. A failure leaves the previously built image
and `SHA256SUMS` untouched.

Examples (run from the repository root):

```bash
# Validate tools, inputs, CA/keyring and select packages; no image is created
sudo tools/rpi/build-rpi-image.sh --check

# Real build once all arm64 packages and the multiarch APT index are available
# No new 4.6.14 RPi image is built; for a future image use the real build version (e.g. 4.6.14.20261231111111):
sudo EBLOCKER_EXPECTED_VERSION=4.6.14.20261231111111 \
  EBLOCKER_RPI_EVIDENCE_DIR=/var/lib/eblocker-vm/evidence/4.6.14/rpi-image-final/rpi \
  tools/rpi/build-rpi-image.sh

# Optional intermediate test before the final APT index is published
sudo EBLOCKER_RPI_VERIFY_FINAL_APT=0 tools/rpi/build-rpi-image.sh

# Optional root SSH password login: read the password without echo, pass it
# only through the environment (never on a command line or in a file), then
# unset it again. The build script prints/logs no password.
read -rsp 'Root password for image: ' EBLOCKER_RPI_ROOT_PASSWORD; echo
export EBLOCKER_RPI_ROOT_PASSWORD
sudo -E tools/rpi/build-rpi-image.sh
unset EBLOCKER_RPI_ROOT_PASSWORD
```

Leave `EBLOCKER_RPI_ROOT_PASSWORD` unset or empty for the default secure image
(root locked, OpenSSH installed but disabled with no port-22 listener and no
baked host keys). If it is non-empty, treat the value as a temporary
provisioning password and change it after the first SSH login.

`--check`/`--dry-run` validates inputs, the APT LAN CA/keyring fingerprint and
the package selection, builds the temporary local package repository in the
disposable work directory and prints the selected packages and planned output
path; it does not create or modify an image and its cleanup trap removes the
temporary build directory. `--help` prints the complete environment variable
reference.

### Environment variables

| Variable | Default | Purpose |
| --- | --- | --- |
| `EBLOCKER_RPI_BASE_IMAGE` | `/var/lib/eblocker-vm/images/rpi/2025-05-13-raspios-bookworm-arm64-lite.img.xz` | Base image (read-only) |
| `EBLOCKER_RPI_WORK_DIR` | `/var/lib/eblocker-vm/rpi-image/work` | Work root for disposable `build.XXXXXX` directories |
| `EBLOCKER_IMAGE_OUTPUT_DIR` | `/var/lib/eblocker-vm/images/rpi` | Output directory for `.img.xz` and `SHA256SUMS` |
| `EBLOCKER_RPI_ARM64_DEB_DIR` | `/var/lib/eblocker-vm/rpi-build/debs` | arm64-native package directory |
| `EBLOCKER_RPI_ALL_DEB_DIR` | `/var/lib/eblocker-vm/debs` | `Architecture: all` package directory or colon-separated list |
| `EBLOCKER_RPI_BACKPORTS_DEB_DIR` | `$ARM64_DEB_DIR:$ALL_DEB_DIRS` | Backport `.deb` directory or colon-separated list (Unbound, Tor, OpenSSH) |
| `EBLOCKER_RPI_ROOT_EXTRA_MB` | `4096` | Extra root partition size in MiB (> 0) |
| `EBLOCKER_EXPECTED_VERSION` | empty (auto) | Pin the four application packages to an exact version |
| `EBLOCKER_EXPECTED_COREDNS_VERSION` | `0.9-14` | Expected arm64 CoreDNS version |
| `EBLOCKER_EXPECTED_NETWORK_TOOLS_VERSION` | `2.4.5` | Expected arm64 network-tools version |
| `EBLOCKER_EXPECTED_SQUID_VERSION` | `7.8-1+eblocker4` | Expected arm64 Squid version |
| `EBLOCKER_EXPECTED_SQUID_COMMON_VERSION` | `7.8-1+eblocker4` | Expected `eblocker-squid-common` version |
| `EBLOCKER_EXPECTED_UNBOUND_VERSION` | `1.26.3-0+deb12u0.eblocker1` | Expected Unbound backport version |
| `EBLOCKER_EXPECTED_TOR_VERSION` | `0.4.9.18-1+deb12u0.eblocker1` | Expected Tor backport version |
| `EBLOCKER_EXPECTED_OPENSSH_VERSION` | `1:10.7p2-1+deb12u0.eblocker1` | Expected OpenSSH backport version (both modes) |
| `EBLOCKER_FINAL_APT_URL` | `https://10.0.17.138/eblocker` | Final eBlocker APT URL written to the image |
| `EBLOCKER_APT_LAN_CA` | auto: `<script dir>/eblocker-apt-lan-ca.crt` or `<script dir>/../vm/eblocker-apt-lan-ca.crt` (`tools/vm/eblocker-apt-lan-ca.crt` in the repo) | Local APT LAN CA certificate trusted inside the image |
| `EBLOCKER_APT_KEYRING` | empty | Optional local public keyring instead of downloading `<EBLOCKER_FINAL_APT_URL>/eblocker-apt.gpg` |
| `EBLOCKER_RPI_APT_UPGRADE` | `none` | `none`, `upgrade` or `dist-upgrade` for Debian/RPi base packages; eBlocker and selected backport packages are held during the upgrade |
| `EBLOCKER_RPI_VERIFY_FINAL_APT` | `1` | `1` = final `apt-get update` against the HTTPS repository (requires arm64 index); `0` = skip only that verification |
| `EBLOCKER_RPI_ROOT_PASSWORD` | empty/unset | If non-empty, enable root SSH password login (`PermitRootLogin yes`, `PasswordAuthentication yes`, `UsePAM yes`, port 22), set the root password via `chpasswd` stdin after factory reset, remove build SSH host keys and generate fresh keys on first boot. Never logged/written; empty keeps root locked and `openssh-server` installed but disabled with no host keys |
| `EBLOCKER_RPI_XZ_OPTIONS` | `-T0 -6` | xz options for final compression |
| `EBLOCKER_RPI_EVIDENCE_DIR` | empty | Optional evidence directory for logs, `verification.txt`, `build-summary.txt` |
| `EBLOCKER_KEEP_WORK` | `0` | `1` = keep the disposable work directory for debugging (cleanup still checks mounts/devices) |

The local APT LAN CA is the public certificate already used by the VM image
workflow (`tools/vm/eblocker-apt-lan-ca.crt`, SHA-256
`d9d897bfb66aabdeadc8bff255da5997f448ab9344ad945b42b7395cbe8370af`). It is
selected automatically via the relative fallback path; no duplicate copy is
required in `tools/rpi/`. The expected APT signing key fingerprint is
`28196AD226A85F18512B06D26C9CD2931A932182` (checked on download/copy and again
inside the finalized image).

## 4. Build flow

1. **Image preparation.** Decompress the base xz to a disposable raw image,
   validate the two-partition MBR layout, grow the file and partition 2 to the
   end of disk, check the MBR disk identifier and both PARTUUIDs are unchanged,
   run `e2fsck` and `resize2fs` on the root filesystem, and attach both
   partitions with a loop device plus `dmsetup linear` mappings (no partition
   scan, so no host automounter mounts them). Mount root at
   `<build>/chroot-root` and boot at `/boot/firmware`.
2. **Chroot setup.** Bind `/proc`, `/sys`, a tmpfs `/run`, `/dev/console` (to
   `/dev/null`), `/dev/pts` and `/dev/shm`; verify Debian 12 `bookworm` and
   architecture `arm64`; copy `qemu-aarch64-static` into the chroot; install
   `policy-rc.d` (exit 101) and wrappers for `systemctl` (run/start/stop/reload
   are no-ops; enable/disable/mask delegate to the real `systemctl`),
   `sysctl` (no-op, so `ipforward` never touches host sysctls) and
   `poweroff`/`reboot`/`halt`/`shutdown` (log `chroot-noop` instead of acting
   on the host). The stock `/etc/initramfs-tools/update-initramfs.conf` is
   saved host-side and temporarily set to `update_initramfs=no` before package
   work (qemu-user chroot cannot run `mkinitramfs` with `MODULES=dep`), then
   restored byte-for-byte before finalization. Install the local APT LAN CA and
   run `update-ca-certificates`.
3. **Base dependencies.** `apt-get update` and install
   `ifupdown`, `default-jre-headless`, `unzip`, `redis-server`, `tor`,
   `tor-geoipdb`, `net-tools`, `iptables-persistent`, `isc-dhcp-client`,
   `isc-dhcp-server`, `tshark`, `openvpn`, `ipset`, `sysstat`,
   `netcat-openbsd`, `traceroute`, `iputils-ping`, `procps`, `logrotate`,
   `libdbi-perl`, `libcap2-bin`, `ca-certificates`, `adduser`, `iproute2` and
   `firmware-realtek` with `--no-install-recommends` and noninteractive
   conffile handling; in root SSH mode also `openssh-server` from the base
   repositories before configuring root login.
4. **Network, SSH and root setup.** Purge `network-manager`,
   `raspberrypi-net-mods`, `modemmanager` and `userconf-pi` (OpenSSH packages
   are kept in both modes); remove NetworkManager/netplan/cloud files; write
   the ifupdown `/etc/network/interfaces` configuration (`lo`, `eth0` DHCP with
   `allow-hotplug`, `eth0:0` `169.254.94.109/16`, `eth0:1` `169.254.7.53/16`);
   keep `wpa_supplicant` installed but disabled and masked; enable `networking`;
   mask the Raspberry Pi `sshswitch`/`regenerate_ssh_host_keys` hooks; remove
   `firstrun.sh`/`userconf`/`custom.toml` from the boot partition; remove the
   `pi` user/home/sudoers. In the default mode remove `/root/.ssh`,
   `/var/lib/openssh`, `/etc/ssh/ssh_host_*` and any root/developer/cloud-init
   sshd drop-ins, keep `/etc/ssh` and the OpenSSH packages, and lock root. With
   `EBLOCKER_RPI_ROOT_PASSWORD` non-empty, write `/etc/ssh/sshd_config` and
   `/etc/ssh/sshd_config.d/10-eblocker-root.conf` with `PermitRootLogin yes`,
   `PasswordAuthentication yes` and `UsePAM yes`, add
   `/etc/tmpfiles.d/eblocker-sshd.conf` for `/run/sshd` (`0755 root root`),
   ensure root home `/root`/shell `/bin/bash`, enable `ssh.service` (disable
   `ssh.socket`; the masked RPi hooks do not interfere), and do not lock root.
5. **eBlocker and backport packages.** Build a temporary local `file:` APT
   repository in the work directory with the nine selected eBlocker packages
   plus the selected backport packages (`pool/` + `Packages` with
   MD5/SHA1/SHA256/SHA512 fields), bind-mount it at
   `/mnt/eblocker-local-repo`, start a temporary Redis inside the chroot for
   the `eblocker-lists` postinst (`--ignore-warnings ARM64-COW-BUG` is needed
   only under qemu-user), install the exact backport versions and all eBlocker
   packages with APT, and verify the package postinst effects (keystore
   secrets and registration truststore were generated, Tor instance symlink
   and groups exist, Redis `lists-version` matches the package timestamp, list
   data is present). The temporary local source is removed and Redis is
   stopped after installation.
6. **Appliance configuration.** Install the verified APT public keyring and the
   final `/etc/apt/sources.list.d/eblocker-apt.list` pointing at
   `EBLOCKER_FINAL_APT_URL` (default `https://10.0.17.138/eblocker`), configure
   hostname `eblocker`, `/etc/hosts`, mode-specific `/etc/issue` (using
   `\4{eth0}`; root SSH mode states that SSH root login is enabled, default
   says console locked/SSH disabled), `/etc/network/interfaces`,
   `/etc/resolv.conf` (`nameserver 127.0.0.1`), the first-boot keystore
   service, the lists-version sync service/script,
   `/usr/lib/eblocker/eblocker-usb-ethernet` with its enabled
   `eblocker-usb-ethernet.service`, the first-boot root auto-expand script
   `/usr/lib/eblocker/eblocker-expand-root` with its enabled
   `eblocker-expand-root.service` (marker
   `/var/lib/eblocker/expand-root.done` intentionally absent), and in root SSH
   mode `eblocker-firstboot-sshkeys.service`; enable the eBlocker/USB units,
   disable/mask the RPi SSH hooks, user config, Wi-Fi and DHCP-server units; in
   root SSH mode enable `ssh.service` and `eblocker-firstboot-sshkeys.service`
   and disable `ssh.socket`; verify installed package versions and
   architectures (`eblocker-coredns`, `eblocker-network-tools`, `eblocker-squid`
   arm64; application/all packages `all`; selected backport versions and
   architectures including OpenSSH in both modes; no amd64 eBlocker package).
   When
   `EBLOCKER_RPI_VERIFY_FINAL_APT=1`, run `apt-get update` against the final
   repositories, show `apt-cache policy eblocker-ui`, optionally upgrade base
   packages (`EBLOCKER_RPI_APT_UPGRADE=none` by default; `upgrade` or
   `dist-upgrade` holds eBlocker packages), then run `apt-get check` and
   `dpkg --audit`.
7. **Offline finalization.** Remove per-install keystore secrets, JWT key,
   SSL/Mobile key material and `pi`; reset `/etc/resolv.conf` to `127.0.0.1`;
   clear machine-id, history, logs, APT lists/caches, DHCP leases,
   `/tmp`/`/var/tmp` and build policy/wrappers. In default mode keep
   `openssh-server` installed and `/etc/ssh` config, remove any
   `/etc/ssh/ssh_host_*` host keys and root/developer authorized keys, disable
   `ssh.service`/`ssh.socket` (without masking them so Developer Mode can
   enable SSH on demand), lock root and mask only the Raspberry Pi SSH hooks;
   in root SSH mode keep `openssh-server` and sshd config, remove any
   `/etc/ssh/ssh_host_*` build keys, ensure
   `ssh.service`/`eblocker-firstboot-sshkeys.service` are enabled and
   `ssh.socket` is disabled. Run the real eBlocker `factory_reset` inside
   the chroot with the safe **no-op poweroff wrapper** (the script verifies the
   start/completion markers and that the poweroff wrapper was invoked; no host
   power action is possible); remove residual files recreated by the reset
   (`apt-get clean` lock files, logs, DHCP leases, `policy-rc.d`, temporary
   sources) and clean again. In root SSH mode, after the reset and post-reset
   cleanup, unlock root, write the password via `chpasswd` stdin (never on a
   command line, in logs or in evidence), clear the variable and check that
   the `/etc/shadow` root hash is active without printing it.
8. **Verification and image output.** Verify the finalized tree (OS/version,
   package versions/architectures, APT keyring fingerprint and LAN CA in the
   trust bundle, `update_initramfs=yes` with empty
   `/etc/initramfs-tools/conf.d` and no wrapper residue,
   ifupdown/network/eth0/PARTUUID/`cmdline.txt`/firmware files,
   `firmware-realtek` and USB Ethernet kernel modules without blacklists,
   USB Ethernet helper/unit, root auto-expand helper/unit (sources match,
   enabled, marker absent, `sfdisk`/`partx`/`resize2fs`/`blkid`/`findmnt`
   present), QUIC proxy service/path units (CA `ConditionPathExists`/
   `PathChanged` lines and both units enabled), mode-specific SSH state,
   enabled/masked units,
   cloud-init/`pi` absent, no secrets/SSL/Mobile/registration/filter/network/
   Redis state, no logs/leases/APT caches/tmp). Default mode verifies
   `openssh-server` and `/usr/sbin/sshd` installed, `ssh.service`/`ssh.socket`
   disabled and not masked, no enabled SSH symlinks, no host keys, no
   developer/root/cloud-init SSH artifacts, locked root and masked RPi SSH
   hooks; root SSH mode verifies `openssh-server` installed, `ssh.service` and
   `eblocker-firstboot-sshkeys.service` enabled, `sshd_config`/drop-in and
   `sshd -t`/`sshd -T` effective `PermitRootLogin yes`/
   `PasswordAuthentication yes`/`UsePAM yes`, an active root shadow hash and
   no baked-in host keys (temporary test keys generated for `sshd -t` are
   removed again); reports only `root SSH enabled (password set)` without any
   secret. Unmount, run offline `e2fsck -f -n` on ext4 and `fsck.vfat -vn` on
   FAT32, detach dm/loop devices, compress with `xz` (`-T0 -6` by default), test
   with `xz -t`, atomically move to
   `eblocker-rpi-<eblocker-icapserver-version>-arm64.img.xz` and write
   `SHA256SUMS`. Teardown/cleanup traps always unmount tracked mounts, check
   `findmnt` before deleting directories, release dm/loop devices, remove the
   work directory unless `EBLOCKER_KEEP_WORK=1`, and re-check the base image
   SHA-256.

The output file name uses the installed `eblocker-icapserver` version, for
example `eblocker-rpi-<version>-arm64.img.xz`; the build script writes a
`SHA256SUMS` entry with the SHA-256 and file name for the new image. For the
final 4.6.8 release, the manifest contains **seven** entries (4.6.8, 4.6.4,
4.6.3, 4.6.2, 4.6.0, 4.5.2 and 4.2.0; see section 6).

## 5. Network, APT and first-boot behavior

* **Network:** the image uses `ifupdown` + `eth0` DHCP with the eBlocker
  link-local aliases (`169.254.94.109`, `169.254.7.53`) and
  `/etc/resolv.conf -> nameserver 127.0.0.1`. NetworkManager, ModemManager and
  Raspberry Pi network mods are purged; Wi-Fi supplicant is masked; `eth0` is
  guaranteed by the existing `99-default.link`/`73-usb-net-by-mac.link`
  symlinks plus `net.ifnames=0` in `cmdline.txt` and the boot-time USB
  Ethernet mapping below.
* **USB Ethernet:** `firmware-realtek` and `iproute2` are installed and the
  kernel USB Ethernet modules (`r8152`, `cdc_ether`, `cdc_ncm`,
  `ax88179_178a`, `asix`, `rndis_host`, ...) remain available without
  blacklists. The enabled `eblocker-usb-ethernet.service` runs
  `/usr/lib/eblocker/eblocker-usb-ethernet` as a oneshot after
  `local-fs.target`/`systemd-udevd.service` and before `networking.service` and
  the eBlocker services. It waits for udev (`udevadm settle --timeout=5`) and at
  most 5 seconds, then inspects `/sys/class/net/*`: an Ethernet interface (type
  1) whose `device/subsystem` is USB is a candidate, except onboard Raspberry
  Pi USB LAN controllers (`smsc95xx` for Pi 1-3/Zero, `lan78xx` for Pi 3B+/
  Compute Module; platform controllers such as `bcmgenet` are not USB). If the
  USB adapter is already `eth0` or no USB adapter exists, nothing changes. If
  `eth0` is missing, the first USB adapter is renamed to `eth0`. If `eth0` is
  an onboard interface, `eth0` is first moved to a free temporary name
  (`ebtmp0`, ...), the USB adapter is renamed to `eth0`, and the onboard
  interface takes the USB adapter's old name (for example `eth1`) and stays
  down so it cannot create a second default route. `networking.service` then
  brings up `eth0` via DHCP (`auto eth0` + `allow-hotplug eth0`). Errors are
  logged and partial swaps are rolled back; there is no unbounded loop.
* **USB Ethernet hotplug limits:** attach the USB adapter **before boot** for
  automatic `eth0` selection (including swapping an onboard `eth0`). On
  Pi Zero/Pi 1-3 without onboard Ethernet, a USB adapter plugged in later
  appears as `eth0` and is handled by `allow-hotplug eth0` + ifupdown DHCP. On
  models with an onboard `eth0`, hot-plugging a USB adapter after boot does
  **not** swap the live `eth0` (there is no udev-triggered live rename, to
  avoid disrupting an active network); reboot with the adapter attached. The
  rename/swap logic can be tested on the host with fake sysfs/mock `ip` using
  `EBLOCKER_SYSFS_ROOT`, `EBLOCKER_IP_CMD`, `EBLOCKER_UDEVADM_CMD` and
  `EBLOCKER_USB_ETH_WAIT_SECONDS`.
* **Root SSH login (optional):** by default the image keeps `openssh-server`
  installed but `ssh.service`/`ssh.socket` disabled (and unmasked so Developer
  Mode can enable SSH after activation), has no SSH host keys or authorized
  keys, locks root and `/etc/issue` says SSH is disabled. If
  `EBLOCKER_RPI_ROOT_PASSWORD` is non-empty at build time, `openssh-server`
  stays installed, `PermitRootLogin yes`, `PasswordAuthentication yes` and
  `UsePAM yes` are set in both `/etc/ssh/sshd_config` and
  `/etc/ssh/sshd_config.d/10-eblocker-root.conf`, `ssh.service` is enabled on
  port 22 (`ssh.socket` is disabled), and the root password is written via
  `chpasswd` stdin after factory reset. No build host SSH keys are shipped:
  `/etc/ssh/ssh_host_*` are removed during finalization and the enabled
  `eblocker-firstboot-sshkeys.service` runs `/usr/bin/ssh-keygen -A` on first
  boot when `/etc/ssh/ssh_host_ed25519_key` is missing (before
  `ssh.service`/`ssh.socket`), so every Pi gets its own keys. The password is
  never printed, logged, written to evidence or passed in argv; provide it via
  the environment (for example `read -rsp` + `sudo -E` + `unset` as in section
  3) and treat it as temporary: change it after first login with `passwd`. No
  additional `pi`/regular user is created; `userconf`/cloud-init remain
  removed.
* **APT LAN CA/source:** the public LAN CA from `tools/vm/eblocker-apt-lan-ca.crt`
  is installed at `/usr/local/share/ca-certificates/eblocker-apt-lan-ca.crt`
  and included in the system trust bundle. The APT keyring is placed at
  `/etc/apt/keyrings/eblocker-apt.gpg` and checked against fingerprint
  `28196AD226A85F18512B06D26C9CD2931A932182`; the final source is
  `deb [signed-by=/etc/apt/keyrings/eblocker-apt.gpg] <EBLOCKER_FINAL_APT_URL>
  stable main`. `EBLOCKER_FINAL_APT_URL` and `EBLOCKER_APT_LAN_CA` can be
  changed for another LAN APT endpoint/CA; `EBLOCKER_APT_KEYRING` allows a
  local public keyring instead of a download.
* **First boot / root auto-expand:** new images grow the root partition p2 and
  its ext4 filesystem to the end of the SD card on first boot; see
  [Root partition auto-expand on first boot](#root-partition-auto-expand-on-first-boot-new-images).
  Already flashed images (including the `4.6.2`, `4.6.1`, `4.6.0`, `4.5.x`
  and older product images) do not contain this mechanism; the current
  `4.6.8` product image and the retained `4.6.4`/`4.6.3` images do include it.
* **First boot / keystore:** no per-install secrets are baked into the image.
  `/opt/eblocker-icap/keys/keystore-secrets.properties`,
  `jwt-signing.key`, `keys/ssl/*`, `keys/mobile/*` and registration data are
  removed during finalization. The enabled
  `eblocker-firstboot-keystore.service` (condition: keystore file missing,
  ordered before `icapserver`/`certvalidator`) runs
  `/opt/eblocker-icap/scripts/migrate-keystore-secrets` on first boot.
  `eblocker-lists-version.service` restores Redis `lists-version` from the
  installed `eblocker-lists` package on every boot; `/opt/eblocker-lists/news/daily-news.json`
  is created as an empty `[]` placeholder. In root SSH mode, the enabled
  `eblocker-firstboot-sshkeys.service` additionally generates fresh SSH host
  keys before `ssh.service`/`ssh.socket`. `eblocker-quic-proxy.service` is
  condition-gated on `/opt/eblocker-icap/keys/ssl/eblocker.cert` and
  `eblocker.key` and the enabled `eblocker-quic-proxy.path` activates it once
  SSL/CA setup writes those files (fresh images without CA skip the service
  cleanly and start it automatically after `ssl-enable`, with the same
  behavior on reboot when the CA is persisted). `eblocker-squid.postinst`
  does not start Squid during fresh package installation before keystore
  secrets exist and seeds `/etc/squid/squid.conf` with the minimal
  `http_port 3128` placeholder; icapserver generates and applies the full
  configuration through `squid_reconfigure` (the 4.6.1
  `wait-for-certvalidator` unit fix is retained).
* **Factory reset offline:** `factory_reset` is executed inside the chroot
  during the build (not on first boot), with the poweroff wrapper intercepting
  its final shutdown. The resulting filesystem is already factory-reset and
  contains no build user `pi`, no registration/license data, no developer
  state and no build logs/state. In default mode `openssh-server` and the
  sshd config remain installed but disabled with no host keys and locked root;
  in root SSH mode `openssh-server` and the sshd config remain, the root
  password is set only after the reset/cleanup, and SSH host keys are
  generated on first boot.
* **Raspberry Pi Imager:** flash the generated `.img.xz` as a custom OS image
  (verify the accompanying `SHA256SUMS` first). Do **not** enable Raspberry Pi
  Imager "OS Customisation" features that rely on `userconf`/`firstboot`/SSH:
  they are intentionally removed/disabled. Boot the Pi on the wired `eth0`
  network (or a USB Ethernet adapter attached before boot), wait for DHCP, then
  open the settings URL printed in `/etc/issue` (`http://<pi-ip>:3000/` or
  `https://<pi-ip>:3443/`). In default mode SSH and serial/console login are
  disabled by design; in root SSH mode SSH is active on port 22 with root
  password login—change the temporary root password after the first login.

## 6. Verification, evidence and limits

The build performs comprehensive in-chroot and offline verification before
publishing the output; with `EBLOCKER_RPI_EVIDENCE_DIR` set it writes
`verification.txt`, `build-summary.txt`, filesystem check logs and interceptor/
factory-reset logs (no secrets). Basic post-build checks on the host:

```bash
cd /var/lib/eblocker-vm/images/rpi
sha256sum -c SHA256SUMS
xz -t eblocker-rpi-<version>-arm64.img.xz
```

**Limits / open items:**

* **4.6.14 final hotfix release (no image, no Pi verification):** project
  version `4.6.14`, release `v4.6.14` (tag object `55d1fb47…` → merge
  `f033ec54`, Release ID `505269868`, 42 assets, 249,449,142 B, `SHA256SUMS`
  `cd181d67…ea1b`, `Release packages` run `52953828081` success Attempt 1
  12m06s, APT sync 505 checks OK attempt 1 in 19 s, VM106 live **65/65 PASS**
  with DEFECT-1 fixed live; final boot `b51eee1f-3275-4db4-bfb5-7b26053d8b4f`,
  Corefile unchanged `a4bf2a48…eb0c`, dpkg-list SHA `e9ed2a7f…5542`, both
  shadow root fields `!`, 0 failed units, 10 core services `NRestarts=0`,
  0 App/Journal ERROR); PR #78 device export fix (raw `.noSerialization()`
  response, non-conflicting `type` parameter, real HTTP tests), all 4.6.13
  contents retained (CalimerO76 backlog, README, CoreDNS `0.9-13` with
  `cachestats`); prep checks Maven 3251 icapserver tests (0 failures/errors,
  7 skipped) + 86 certificate-validator + baseconfig 0, Vitest 760/760 in 60
  files, vue-tsc + five SPAs, Go license-server 129 PASS lines, CoreDNS Go
  tests 6 packages, CI release-assets 7/7, developer-scripts 35/35,
  security-hardening 9/9, CoreDNS 4/4, Squid 8/8, QUIC 6/6, helpers 8/8 +
  8/8; **no new 4.6.14 RPi/VM images** (latest RPi image remains
  `4.6.8.20261225021754`, latest VM image remains 4.6.4; Pi off/not on site);
  manifests/context unchanged. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md`.
* **4.6.13 final release (historical; released as v4.6.13; no image, no Pi verification):** project version
  `4.6.13`, release `v4.6.13` (tag object `d7849c74…` → merge `1b4644b5`,
  Release ID `505189937`, 42 assets, 249,468,388 B, `SHA256SUMS`
  `52c01c57…5678`, `Release packages` run `52942846949` success Attempt 1
  12m15s, APT sync 505 checks OK attempt 1 in 20 s, VM106 live **61/65 PASS**
  with 4 FAIL = DEFECT-1 device export fixed in 4.6.14; final boot
  `a1ec2b86-4076-45e7-a5f5-5f83f9da8c2f`, Corefile `a4bf2a48…eb0c`,
  dpkg-list SHA `59a0b727…b5f9`, both shadow root fields `!`, 0 failed
  units, 10 core services `NRestarts=0`, 0 App/Journal ERROR);
  CalimerO76 backlog PRs #65/#67/#69/#70/#72/#74 (firewall/DNS/
  device-switch, backend data quality, backup/restore/reset security incl.
  reset gating REST-01/02/03, UI features, central domain rules, UI/table/
  navigation/a11y fixes), CoreDNS `0.9-13` bump PR #76 and README rewrite PR
  #73 and 4.6.12 docs finalization PR #71; all 4.6.12 contents retained;
  prep checks Maven 3247 icapserver tests (0 failures/errors, 7 skipped) + 86
  certificate-validator + baseconfig 0, Vitest 760/760 in 60 files, Go
  license-server 129 PASS lines, CoreDNS Go tests 6 packages, CI
  release-assets 7/7, developer-scripts 35/35, security-hardening 9/9,
  CoreDNS 4/4, Squid 8/8, QUIC 6/6, helpers 8/8 + 8/8; **no new 4.6.13
  RPi/VM images** (latest RPi image remains `4.6.8.20261225021754`, latest
  VM image remains 4.6.4; Pi off/not on site); manifests/context unchanged
  (no 4.6.13 image entries). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913,release-apt,vm106-final,docs-final}/REPORT.md`.
* **Final 4.6.12 release (historical for 4.6.13/4.6.14; no image, no Pi verification):** project version
  `4.6.12`, boot-time Developer Mode guard (PR #62/merge `750bec2c`, commit
  `3548c364`), HaGeZi mirror hotfix (PR #66), lists cleanup (PR #68), all
  4.6.11 contents retained; release `v4.6.12` (Release ID `505019748`, 42
  assets, 41/41 OK, notes 28,731 B, `Release packages` run `52918479932`
  success Attempt 1, APT 505 checks, attempt 1 in 19 s) was verified live on
  VM106 with released packages: **63/63 PASS** (Before-Baseline & APT
  Upgrade/Reboot 13/13, Default Posture & License Domain 8/8, Tamper Test
  Inactive 3/3, Fail-Closed Token Cases 4/4, Active Positive Test &
  Deactivation Hash Removal 7/7, UI 4.6.12 11/11, Functional Regression 9/9,
  Final Cleanup 8/8; final boot `60f5994d-3be9-4197-9e06-677876d2e38d`, 0
  failed units, 10 core services `NRestarts=0`, 0 App/Journal ERROR; prep
  guard dev-build 33/33 with exact rollback to 4.6.11); prep checks Maven
  3176 icapserver (7 skipped) + 86 certificate-validator + baseconfig 0,
  Vitest 695/695 in 52 files, Go license-server 129 PASS lines, CI
  release-assets 7/7, developer-scripts 35/35, security-hardening 9/9,
  CoreDNS 4/4, Squid 8/8, QUIC 6/6, helpers 8/8 + 8/8; no new 4.6.12 RPi/VM
  images (user decision), no Pi verification, latest RPi image remains
  `4.6.8.20261225021754`, latest VM image remains 4.6.4; manifests/context
  unchanged (`rpi/SHA256SUMS` 7/7, `images/SHA256SUMS` 12/12,
  `artifacts/SHA256SUMS` 4 lines, context `SHA256SUMS` 4/4; no 4.6.12
  entries). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.
* **4.6.11 final release (historical published snapshot; no image, no Pi verification):** release
  `v4.6.11` (`4.6.11.20261231043649`, lists `3.1.0~daily+20261231043748`,
  CoreDNS `0.9-12`, OpenSSH `1:10.7p2-1+deb12u0.eblocker1`, Developer Mode +
  license service PR #58/merge `2fbe6af4`, license-domain follow-up PR
  #60/merge `3fd859b0`; Release ID `504918617`, 42 assets, 41/41 OK, notes
  29,099 B, APT 505 checks, attempt 1 in 19 s) was verified live on VM106
  **72/72 PASS** (Upgrade & Baseline 17/17, Default Posture & License Domain
  8/8, Developer Mode 16/16, UI 4.6.11 11/11, Functional Regression 9/9,
  Final Cleanup 11/11; final boot `1f1c2e60-7f48-4ef8-991d-e4e30c7ff6c0`,
  0 failed units, 10 core services `NRestarts=0`, 0 App/Journal ERROR; no
  rollback). No new 4.6.11 RPi/VM images (user decision), no Pi verification,
  latest RPi image remains `4.6.8.20261225021754`, latest VM image remains
  4.6.4; manifests and context unchanged (`rpi/SHA256SUMS` 7/7,
  `images/SHA256SUMS` 12/12, `artifacts/SHA256SUMS` 4 lines, context
  `SHA256SUMS` 4/4; no 4.6.11 entries). At 4.6.11 finalization main
  additionally carried the merged 4.6.12 boot-time guard (PR #62/merge
  `750bec2c`; now part of the 4.6.14/4.6.13 releases above, historical for 4.6.13/4.6.14 preparation). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.
* **4.6.10 final release (historical published snapshot; no image, no Pi verification):** release
  `v4.6.10` (`4.6.10.20261230164612`, CoreDNS `0.9-12`, OpenSSH
  `1:10.7p2-1+deb12u0.eblocker1`, PR #56 hardening/OpenSSH 10.7p2 and DNS
  over TCP/53; Release ID `504233110`, 42 assets, 41/41 OK, APT 505
  checks) was verified live on VM106 **285/285 PASS** + 20/20 read-only
  final check. No new 4.6.10 RPi/VM images (user decision), no Pi
  verification, latest RPi image remains `4.6.8.20261225021754`, latest VM
  image remains 4.6.4; context and manifests unchanged (`rpi/SHA256SUMS`
  7/7, `images/SHA256SUMS` 12/12, `artifacts/SHA256SUMS` 4 lines, context
  `SHA256SUMS` 4/4; no 4.6.10 entries). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.10/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.
* **4.6.9 (no image, no Pi verification):** the final 4.6.9 release
  packages (`4.6.9.20261230072516`, CoreDNS `0.9-10`, lists
  `3.1.0~daily+20261230072917`) were verified live on VM106 **245/245 PASS**
  + 15/15 final check. No new 4.6.9 RPi image was built (user decision) and
  Pi was off/not on site, so there is no Pi live verification for 4.6.9; the
  latest built RPi image remains `4.6.8.20261225021754` and the latest VM
  image remains 4.6.4. Context folder, `rpi/SHA256SUMS` 7/7,
  `images/SHA256SUMS` 12/12 and `artifacts/SHA256SUMS` 4 lines unchanged.
* **Hardware coverage:** the final `4.6.8.20261225021754` image passed
  build-time/offline checks (**556 OK, 0 FAIL** in the corrected second run;
  first run had 4 script expectation errors: duplicate closing period in the
  second intro variant and legacy `HttpsShieldZipScanner` instead of current
  `HttpsShieldArchiveScanner`, corrected to exact/stronger 4.6.8 checks
  without weakening; checks cover Controlbar formatter/masking, Squid
  unquoted ACL/Download-Gate/Mimetypes, `TimeoutStartSec=300s`/helper 240 s,
  certvalidator `After/Wants=eblocker-coredns`, HttpsShieldArchiveScanner/
  EICAR/ClamAV, 7-line retention and 4.6.4 preservation; `e2fsck -f -n`,
  `fsck.vfat -vn`, `xz -t`, `sha256sum -c`, build/throwaway chroot SSH login
  test, image SHA unchanged, no VirusTotal key in image). The mounted-image
  auto-expand loop test on the final 4.6.8 `.img.xz` copy passed (`ALL
  CHECKS PASSED`; p2 12,713,984 → 21,102,592 sectors on the +4 GiB copy,
  p1/MBR/Disk-ID unchanged, marker/idempotence runs 2/3, FSCK clean). **No
  hardware boot of the new 4.6.8 image file was performed.** Pi 4 hardware
  was updated in place to `4.6.8.20261225021754` and passed **304/304**
  checks (83/83 system/baseline + 221/221 feature) + E2E 20/1/0 (5-upgrade
  APT update = four app packages + lists; 2 planned reboots with automatic
  Squid start, 0 failed units, 10 core services, Controlbar live 35/35,
  Squid ACL 32/32, badge contrast 6.34:1 light+dark, page badges
  5.04:1/6.99:1, Splash/Message-Center 4.6.8, Dark 14/14, Statusfilter 19/19,
  Nav 42/42, CoreDNS 14/14, Secure DNS 6/6, port 853/ICAP 6/6, filter 17/17,
  Backup v7 9/9, APT 6/6, PR #492 17/17, GitHub-CORS curl 8/8 + browser 6/6
  with 42 initial + 14 dynamic chunks; baseline **13/15/8/14/19/7** incl.
  real device Shedowe-WLP/User 169, normalized hash before==after
  `80906abc22daf0028129fd0786c122e887147e640ded366d7e69f4fc29aa5e73`,
  `STANDARD/true/STANDARD`, S26 `sslEnabled=false`, Ugreen sole
  `sslEnabled=true`; kernel `6.18.70-v8+` and root 235G unchanged). Two
  initial Pi verify FAILs were test-script bugs (APT-history block
  extraction, Squid parse RC evidence file), corrected without weakening.
  Historical: 4.6.7 Pi live **289/289** + E2E 20/1/0 (no 4.6.7 image);
  4.6.5 Pi live **267/267** + E2E 20/1/0 (no 4.6.5 image); 4.6.4 image
  offline **500/0**, Pi live **258/258**; 4.6.3 image offline **465/0** and
  Pi live **250/250**; 4.6.2 image offline **409/0** and Pi live **347/348**
  (1 FAIL toolbar badge contrast 3.8:1, fixed in 4.6.3); 4.6.0 image offline
  **389/0** and Pi live **209/209**; 4.6.1 had no image file (Pi live
  **222/222**); 4.5.2 image **312/0** and Pi **86/86**; 4.5.1 image
  **258/258** and Pi **101/101**; 4.5.0 image **237/237** and Pi **131/131**;
  4.4.1 image **225/225** and Pi **134/134**; 4.4.0 image **210/210** and Pi
  **74/74** (no hardware boot of those final image files either). Pi 4
  hardware history: the `4.1.2.20261221033032` image was booted on a
  **Raspberry Pi 4 Model B Rev. 1.4** (8 GB, arm64, kernel
  `6.12.25+rpt-rpi-v8`) with **47/47 target checks PASS**; the same device
  was updated via APT/UI through `4.2.0.20261221091835` (**20/20**),
  `4.2.0.20261221103325` (**23/23**), `4.3.0.20261221195124` (**62/62**),
  `4.3.1.20261221225203` (**51/51**), `4.3.2.20261222033311` (**62/62**),
  `4.4.0.20261222054000` (**74/74**), `4.4.1.20261222173649` (**134/134**),
  `4.5.0.20261222192856` (**131/131**), `4.5.1.20261223032248` (**101/101**),
  `4.5.2.20261223155000` (**86/86**), `4.6.0.20261223171545` (**209/209**),
  `4.6.1.20261223204350` (**222/222**), `4.6.2.20261223222240` (**347/348**,
  1 FAIL badge contrast), `4.6.3.20261224050112` (**250/250**),
  `4.6.4.20261224160745` (**258/258**), `4.6.5.20261224213254` (**267/267**),
  `4.6.7.20261225003923` (**289/289**) and `4.6.8.20261225021754`
  (**304/304**). There is still no test on other Pi models (Pi Zero/Pi
  3B+/CM/Pi 5), no separate real LAN-client/TAP/bridge traffic (filter checks
  used direct ICAP probes and DNS/config; parental tests were config/API
  only), and no hardware-specific late USB hotplug test.
* **Root SSH is intentionally active:** root password login over SSH port 22
  is enabled (`PermitRootLogin yes`, `PasswordAuthentication yes`, `UsePAM
  yes`) and the password set at build time is not documented in this
  repository or evidence. Treat it as a temporary provisioning password and
  change it after first login with `passwd`; the active root password is also
  usable on the local console. First-boot SSH host keys are generated on the
  image only on first boot (`eblocker-firstboot-sshkeys.service`; the image
  contains none). For the `4.6.8.20261225021754` image, SSH root password
  login was verified in the build/throwaway chroot test (correct password
  accepted, wrong password rejected); on the Pi 4 hardware test (updated in
  place to 4.6.8), root SSH remained active, the temporary test device
  `Pi4 468 Test`/User 176 were removed, and the 13 existing devices
  (including the real device Shedowe-WLP/User 169 and S26) were preserved.
  Historical 4.6.4: 13 devices preserved; historical 4.6.3: 12 devices
  preserved.
* **USB Ethernet rename is boot-only / hotplug limits:** the final
  `4.6.8.20261225021754` image was verified statically (helper, unit,
  firmware, modules, no blacklists), by host-side fake-sysfs/mock-`ip` tests;
  on real Raspberry Pi 4 hardware (updated through releases to 4.6.8) with a
  Realtek `r8152` USB 2.5GbE adapter, the adapter became `eth0`
  `192.168.50.131/24`, onboard `bcmgenet` became `eth1` down, and the service
  remained active across updates. No hardware test was performed with other
  USB Ethernet adapters or on other Pi models.
  `eblocker-usb-ethernet.service` runs once at boot with a bounded wait (max
  5 s); attach the adapter before boot for automatic `eth0` selection/swap.
  Late hotplug after the service started is not renamed; on Pi Zero/Pi 1-3
  without onboard Ethernet a later adapter normally appears as `eth0` and
  `allow-hotplug eth0` + ifupdown can bring it up, while models with onboard
  `eth0` require a reboot with the adapter attached. Multiple USB adapters:
  only the first is used.
* **Base OS not updated (kernel blocker, open follow-up):**
  `EBLOCKER_RPI_APT_UPGRADE=none`; the final 4.6.8 image keeps kernel
  `6.12.25+rpt-rpi-v8`/`-2712` (`linux-image-rpi-v8 1:6.12.25-1+rpt1`) and
  does not apply the 210 available base upgrades (19 kernel/RPi, 0
  eBlocker, 1 `ssh` metapackage). Attempt 1 with `dist-upgrade` set `/etc/resolv.conf` to
  `127.0.0.1` before the final apt update, so external repositories failed
  and the upgrade became a no-op. Attempt 2 with a temporary DNS forwarder
  downloaded the base upgrade set incl. kernel `6.12.119` (209 package
  installs at that time), but aborted with
  `EXDEV` when dpkg replaced the bind-mounted `/usr/bin/systemctl` during
  the `systemd` upgrade. The script must preserve a resolver for the final
  apt run and avoid the systemctl bind-mount during package upgrades before a
  kernel-updated image can be built; image CVE/update audit remains open.
  The build script temporarily disables
  `update-initramfs` via `/etc/initramfs-tools/update-initramfs.conf` while
  installing packages (the qemu-user chroot cannot run `mkinitramfs` with
  `MODULES=dep`) and restores the stock `update_initramfs=yes` configuration
  before finalization; the final image has `update_initramfs=yes`, an empty
  `/etc/initramfs-tools/conf.d`, no wrapper remnants and the base initramfs
  unchanged. `upgrade`/`dist-upgrade` should be tested separately before
  selecting them for a release.
* **Image retention:** the final `4.6.8.20261225021754` image remains the
  current/latest built RPi image (no new 4.6.9 image was built); the
  `4.6.4.20261224160745`, `4.6.3.20261224050112`,
  `4.6.2.20261223222240`, `4.6.0.20261223171545`,
  `4.5.2.20261223155000` and `4.2.0.20261221103325` images are retained and
  `rpi/SHA256SUMS` has **seven lines** (4.6.8, 4.6.4, 4.6.3, 4.6.2, 4.6.0,
  4.5.2, 4.2.0; 791 B; `sha256sum -c` 7/7 OK). 4.6.5, 4.6.6 and 4.6.7 had no
  own images; the 4.5.1 image remains removed; earlier 4.4.x/4.3.x images
  were removed previously. The context folder holds the 4.6.8 and 4.2.0 RPi
  copies (the old RPi 4.6.4 context copy was removed; RPi
  4.6.4/4.6.3/4.6.2/4.6.0/4.5.2 remain only under
  `/var/lib/eblocker-vm/images/rpi/`); the context also keeps the 4.6.4 VM
  qcow2 and legacy 4.2.0 VM qcow2 because no 4.6.8 VM image was built. No
  VirusTotal API key is baked into the image (keys directory empty); on the
  Pi the existing real key file was preserved unchanged (`0600 icapd:icapd`,
  64 B, SHA-256 `2aaca7ba…7b10`). Historical 4.6.2 Pi run had 1 FAIL (badge
  contrast 3.8:1) which triggered the 4.6.3 fix; historical shared-locale
  donation strings on other surfaces remain outside 4.6.x scope (About/
  Legal/Sidebar/HelpCenter are donation-free).
* **Build-script OpenSSH 10.6 / QUIC path-unit note (fixed in repo and
  used for 4.6.8):** at `main @ 1631feed` the 4.6.3
  `tools/rpi/build-rpi-image.sh` compared `sshd -T` case-sensitively while
  OpenSSH 10.6p2 emits Mixed Case, so the historical final 4.6.3 Root-SSH
  image used a temporary external script copy with four `grep -qx`→`grep
  -qix` lines changed (patch
  `/var/lib/eblocker-vm/evidence/4.6.3/rpi-image-final/logs/build-script-openssh-10.6-case.patch`,
  also historical 4.6.0/4.6.2 patches). The repository script (PR #38) uses
  `grep -qix` for all four effective `sshd -T` checks and verifies/enables
  the QUIC path unit; the **final 4.6.8 Root-SSH image was built with the
  unmodified repository script** (`f8ed69f2…03ff8`), no temporary copy, no
  patch. Historical 4.6.4 used `b71c1934…4a82d`.
* The build host needs `qemu-aarch64-static`/binfmt support and root; no
  secrets or private signing keys are copied into the output image or logs.
  The final `4.6.8.20261225021754` image build/verification evidence
  directory is `/var/lib/eblocker-vm/evidence/4.6.8/rpi-image-final/`
  (`rpi/verification.txt`, `rpi/verify-summary.txt`, `rpi/verify-run.log`
  with 556 OK / 0 FAIL, build/factory-reset/fsck/expand-root-test logs;
  no password/hash values in evidence); Pi 4 update/feature evidence is in
  `/var/lib/eblocker-vm/evidence/4.6.8/rpi-final/`; historical 4.6.4/4.6.3
  evidence in `/var/lib/eblocker-vm/evidence/4.6.4/` and
  `/var/lib/eblocker-vm/evidence/4.6.3/rpi-image-final/` and
  `.../4.6.3/rpi-final/`, 4.6.2 and
  4.6.0 evidence in `/var/lib/eblocker-vm/evidence/4.6.2/` and `.../4.6.0/`,
  4.5.2 evidence in `/var/lib/eblocker-vm/evidence/4.5.2/rpi-final/` and
  `.../4.5.2/rpi-image-final/`, historical 4.5.1
  evidence is in `/var/lib/eblocker-vm/evidence/4.5.1/rpi-final/` and
  `/var/lib/eblocker-vm/evidence/4.5.1/rpi-image-final/`, 4.5.0
  evidence is in `/var/lib/eblocker-vm/evidence/4.5.0/rpi-final/` and
  `/var/lib/eblocker-vm/evidence/4.5.0/rpi-image-final/`, 4.4.1 evidence in
  `/var/lib/eblocker-vm/evidence/4.4.1/rpi-final/` and
  `/var/lib/eblocker-vm/evidence/4.4.1/rpi-image-final/`, 4.4.0 evidence in
  `/var/lib/eblocker-vm/evidence/4.4.0/rpi-final/` and
  `/var/lib/eblocker-vm/evidence/4.4.0/rpi-image-final/`, 4.3.2 evidence in
  `/var/lib/eblocker-vm/evidence/4.3.2/rpi-final/` and
  `/var/lib/eblocker-vm/evidence/4.3.2/rpi-image-final/`, and 4.3.1 evidence
  in `/var/lib/eblocker-vm/evidence/4.3.1/rpi-final/`.

## Root partition auto-expand on first boot (new images)

**Scope:** this applies to eBlockerOS 4.6.3, 4.6.4 and 4.6.8 images
built with `tools/rpi/build-rpi-image.sh` (merged from
`feat/rpi-auto-expand`; no 4.6.5/4.6.6/4.6.7/4.6.9 images were built). The
existing `4.6.2` image (`eblocker-rpi-4.6.2.20261223222240-arm64.img.xz`) was
built before this change and does **not** contain the auto-expand unit/script;
the same is true for all older images. The standard Linux kernel remains
unchanged and no `dist-upgrade` is performed.

### Mechanism and files

* `tools/rpi/eblocker-expand-root` → installed as
  `/usr/lib/eblocker/eblocker-expand-root` (mode 0755).
* `tools/rpi/eblocker-expand-root.service` → installed as
  `/etc/systemd/system/eblocker-expand-root.service` (mode 0644) and enabled
  via `systemctl enable eblocker-expand-root.service` (symlink in
  `/etc/systemd/system/multi-user.target.wants/`).
* `tools/rpi/build-rpi-image.sh` installs both files, enables the unit during
  appliance configuration and finalization, verifies the installed files/unit
  and prerequisite tools (`sfdisk`, `partx`, `resize2fs`, `blkid`, `findmnt`),
  and fails the build if the marker
  `/var/lib/eblocker/expand-root.done` is present in the image.
* `tests/rpi/test-expand-root.sh` — synthetic loop-image test harness.
* No `init=` kernel command line hook, no initramfs change, no kernel change,
  no dist-upgrade and no `init_resize.sh`/whiptail/reboot path is used. The
  Raspberry Pi `init_resize.sh` from `raspi-config` remains in the rootfs but
  is not activated because `cmdline.txt` deliberately has no `init=` hook.
  `cmdline.txt` and p1 (FAT32 boot partition) are never modified at runtime.

### First-boot behavior

The unit runs once at boot (oneshot, `RemainAfterExit=yes`,
`TimeoutStartSec=120`) after
`local-fs.target systemd-remount-fs.service systemd-udevd.service` and before
`eblocker-firstboot-keystore.service`, `eblocker-usb-ethernet.service`,
`networking.service`, `icapserver.service`, `eblocker-coredns.service`,
`squid.service`, `certvalidator.service` and `multi-user.target`. The script:

1. Skips immediately if `/var/lib/eblocker/expand-root.done` exists (also
   guarded by `ConditionPathExists=!/var/lib/eblocker/expand-root.done` in the
   unit, so later boots do not even execute the script).
2. Resolves `/` (`findmnt -n -o SOURCE --target /`; handles
   `/dev/mmcblk0p2`, `/dev/sda2`, `/dev/nvme0n1p2`, ...) and refuses to touch
   anything that is not an ext4 partition on a block disk with an MBR/DOS
   table, exactly two partitions and root as partition 2 (p2). GPT, additional
   partitions, p2 not last, non-ext4, unusual partition numbering and disks
   beyond the MBR 32-bit limit are refused before any write.
3. Computes the new end from the parent disk size (`/sys/class/block/.../size`,
   512-byte sectors) and grows only the p2 entry to the last sector using
   `sfdisk --force --no-reread --no-tell-kernel -N 2` (`size=+`). It then
   verifies that the MBR disk identifier, boot code and p1 entry/size are
   unchanged, p2 start/type are unchanged and p2 size equals the computed
   target.
4. Refreshes the in-kernel partition size with `partx -u <disk>` and verifies
   the kernel sysfs partition size equals the new size (if the kernel already
   reports the full size, e.g. after a previous partial boot, `partx -u` is
   skipped).
5. Grows the ext4 filesystem online with `resize2fs <root-partition>` (if the
   partition already reaches the end of the disk, `resize2fs` is still called
   and is a safe no-op with "Nothing to do!").
6. Writes the marker atomically
   (`version=1`, root partition, sectors, disk) to
   `/var/lib/eblocker/expand-root.done`.

**Logging and errors:** log lines are prefixed `[eblocker-expand-root]` and go
to stdout/stderr (captured by the systemd journal). Any error is logged with
the prefix, exits non-zero and does not write the marker, so the next boot
retries; no unit `Requires` this service, so a failure never blocks the boot
(only its ordered `Before=` units wait for it to finish/timeout). If the partition
is already full and the filesystem already full, the script exits 0 and writes
the marker. All IDs/paths are derived at runtime; p1/boot is never modified.

### Verification and evidence

`tests/rpi/test-expand-root.sh` (root, loop devices, `qemu-aarch64` binfmt, about
12 GiB free in `WORK`) decompresses a read-only `.img.xz` into a disposable
copy, extends the file by 4 GiB, attaches it via a loop device, injects the
repository script/unit, enables the unit offline in the arm64 chroot
(`systemctl enable`/`disable`/`is-enabled` roundtrip), and runs the installed
script against the mounted root partition. The feature-branch test used the
`4.6.2` image as fixture (`/var/lib/eblocker-vm/evidence/rpi-auto-expand/REPORT.md`);
the final 4.6.3, 4.6.4 and 4.6.8 images were each tested against their own
unpacked copy (`SOURCE_XZ` final `.img.xz`, `EVIDENCE`
`evidence/4.6.{3,4,8}/rpi-image-final/rpi/expand-root-test`). Run:

```bash
sudo EVIDENCE=/var/lib/eblocker-vm/evidence/rpi-auto-expand \
  WORK=/var/lib/eblocker-vm/tmp/rpi-auto-expand/test-work \
  bash tests/rpi/test-expand-root.sh
```

Result on 2026-12-25 for 4.6.8 (details/logs in
`/var/lib/eblocker-vm/evidence/4.6.8/rpi-image-final/rpi/expand-root-test/`,
historical `/var/lib/eblocker-vm/evidence/4.6.4/rpi-image-final/rpi/expand-root-test/`
and `/var/lib/eblocker-vm/evidence/4.6.3/rpi-image-final/rpi/expand-root-test/`
and the feature-branch `/var/lib/eblocker-vm/evidence/rpi-auto-expand/REPORT.md`;
all runs passed `ALL CHECKS PASSED`):

* Test disk: 11,349,786,624 bytes / 22,167,552 sectors (image copy + 4 GiB
  sparse extension).
* Run 1: p2 `12,713,984 → 21,102,592` sectors (6.06 → 10.06 GiB, exactly
  `total − start`); kernel p2 size updated to `21,102,592`; ext4 block count
  `1,589,248 → 2,637,824` (4 KiB blocks, UUID unchanged); `df -B1` size
  `6,337,941,504 → 10,566,959,104` bytes; marker written.
* p1: partition entry, 512-byte p1 content hash, MBR boot code/disk ID/head,
  MBR disk identifier `d9c86127` and p1 type/start/size unchanged; sentinel
  files in the rootfs intact; offline `e2fsck -f -n` and `fsck.vfat -vn` clean.
* Run 2 (marker present): exit 0, logs marker skip, marker hash / partition
  table / `df` unchanged.
* Run 3 (marker removed, partition already full): exit 0, logs "already
  extends to the end" and `resize2fs ... Nothing to do!`, partition table
  unchanged, marker re-created.
* `systemctl enable`/`disable`/`enable` roundtrip in chroot and
  `systemd-analyze verify` passed; the 4.6.8 image build itself verifies the
  installed script/unit (byte-identical to repo), marker absence and
  enablement (`rpi/auto-expand.txt`, `rpi/auto-expand-systemctl-enabled.txt`).
  The historical feature-branch/4.6.3 test additionally covered a synthetic
  3-partition safety-refusal table (`error-layout-refusal.log`).

**Test limitation:** the arm64 `partx -u` ioctl (`BLKPG_RESIZE_PARTITION`) is
not translated by qemu-user on this build host (`partx: error updating
partitions 1-2`), so the final functional run executed the installed script
from the mounted rootfs with host bash/util-linux/e2fsprogs against the loop
partition; the arm64 chroot was used for `systemctl enable/disable`,
`systemd-analyze verify`, unit/script inspection and tool checks. A hardware
boot of a rebuilt image was not performed by this task (no Pi changes).

### Existing images, updates and rebuilding

* **Existing flashed images / APT updates:** the current
  `eblocker-rpi-4.6.8.*` image and the retained `eblocker-rpi-4.6.4.*` and
  `eblocker-rpi-4.6.3.*` images **do** include the unit/script (installed,
  enabled, marker absent; build verification and loop test passed).
  `eblocker-rpi-4.6.2.*` and all older images do not include it, and eBlocker
  APT updates only update installed packages — they do **not** add or enable
  this mechanism.
  Flashing such an image on a larger SD card still leaves p2 at the image size
  until it is expanded manually (for example `sfdisk`/`parted` + `partx -u` +
  `resize2fs`, or `raspi-config` expand) or a newly built image is flashed.
  To retrofit an existing image offline, copy
  `tools/rpi/eblocker-expand-root` to
  `/usr/lib/eblocker/eblocker-expand-root` (0755),
  `tools/rpi/eblocker-expand-root.service` to
  `/etc/systemd/system/eblocker-expand-root.service` (0644), ensure
  `/var/lib/eblocker/expand-root.done` is absent, and run
  `systemctl enable eblocker-expand-root.service` in the image; on next boot
  (on a larger card) it expands once.
* **Building a future image:** use the normal build script from this branch
  (no new environment variable). The build installs and enables the unit; the
  verification log contains `root auto-expand: first-boot service enabled,
  script/unit verified, marker absent` and `build-summary.txt` contains
  `root auto-expand: enabled (first boot, p2 + ext4 to end of disk)`.
* **Rebuilding a RPi image with auto-expand (4.6.8 example):** use an own
  work/output directory so the running product images/build directories are not
  touched, for example (packages from the canonical 4.6.8 release directory,
  standard kernel kept with `EBLOCKER_RPI_APT_UPGRADE=none`):

  ```bash
  cd /path/to/worktree
  sudo env EBLOCKER_EXPECTED_VERSION=4.6.8.20261225021754 \
    EBLOCKER_RPI_ARM64_DEB_DIR=/var/lib/eblocker-vm/final-release-4.6.8 \
    EBLOCKER_RPI_ALL_DEB_DIR=/var/lib/eblocker-vm/final-release-4.6.8 \
    EBLOCKER_RPI_BACKPORTS_DEB_DIR=/var/lib/eblocker-vm/final-release-4.6.8 \
    EBLOCKER_RPI_WORK_DIR=/var/lib/eblocker-vm/tmp/rpi-auto-expand/build-work \
    EBLOCKER_IMAGE_OUTPUT_DIR=/var/lib/eblocker-vm/tmp/rpi-auto-expand/build-out \
    EBLOCKER_RPI_ROOT_EXTRA_MB=4096 \
    EBLOCKER_RPI_APT_UPGRADE=none \
    EBLOCKER_RPI_VERIFY_FINAL_APT=1 \
    tools/rpi/build-rpi-image.sh
  ```

  For root-SSH mode additionally pass `EBLOCKER_RPI_ROOT_PASSWORD` via the
  environment as described in section 3. The 4.6.8 image needed no external
  script copy or patch: the repository `tools/rpi/build-rpi-image.sh`
  includes the four case-insensitive `grep -qix` checks, QUIC path-unit
  verification/enablement and Auto-Expand (build script SHA-256
  `f8ed69f2…03ff8`; historical 4.6.3 evidence:
  `/var/lib/eblocker-vm/evidence/4.6.3/rpi-image-final/REPORT.md`).

## Hardware verification: Raspberry Pi 4 (2026-12-21/25)

**Distinction:** the hardware boot was performed with the earlier
`4.1.2.20261221033032` image (47/47 checks). That Pi 4 was later updated via
the UI updater from `4.1.2.20261221075437` to `4.2.0.20261221091835` (20/20
checks, including the live long-CN HTTPS test), and then from
`4.2.0.20261221091835` to `4.2.0.20261221103325` (23/23 checks, including
Splash/Release-Notes DE/EN). Subsequent final RPi image files (4.2.0, 4.4.0,
4.4.1, 4.5.0, 4.5.1, 4.5.2, 4.6.0, 4.6.2, 4.6.3, 4.6.4 and 4.6.8) were
verified via build/chroot/offline checks and the build SSH login test, not
booted on Pi hardware; the Pi 4 hardware was updated in place via APT for the
live checks (304/304 for 4.6.8, 289/289 for 4.6.7, 267/267 for 4.6.5, 258/258
for 4.6.4, 250/250 for 4.6.3, 347/348 for 4.6.2 with 1 FAIL badge contrast,
209/209 for 4.6.0, 222/222 for 4.6.1, 86/86 for 4.5.2, 101/101 for 4.5.1,
131/131 for 4.5.0, 134/134 for 4.4.1, 74/74 for 4.4.0).

### Raspberry Pi 4 hardware boot with `4.1.2.20261221033032` (47/47 checks)

Hardware test on a **Raspberry Pi 4 Model B Rev. 1.4** (8 GB RAM, arm64,
kernel `6.12.25+rpt-rpi-v8`, Debian 12 Bookworm), image build
`4.1.2.20261221033032`, lists `3.1.0~daily+20261221033125`, CoreDNS `0.9-4`
arm64: **47/47 target checks PASS**.

* **USB Ethernet and boot network:** Realtek `r8152` (`0bda:8156` 2.5GbE) USB
  adapter was detected at boot and became `eth0` (`192.168.50.131/24`); onboard
  `bcmgenet` became `eth1` and stayed down; `eblocker-usb-ethernet.service`
  was active across real reboot.
* **Root SSH:** root SSH password login worked; first-boot host keys were
  generated via `eblocker-firstboot-sshkeys.service` and remained unchanged
  after reboot; `passwd -S root` reported active password (`P`).
* **HTTPS/SSL:** activated via API; Root-CA fingerprint
  `91:D4:A9:A3:BB:2E:77:B9:18:89:73:94:A0:40:2E:56:A1:AB:31:39:2F:77:FF:5C:E4:90:FB:70:C2:06:96:5E`;
  server certificate SAN includes `192.168.50.131`; all 5 SPAs HTTP+HTTPS 200.
* **UI/features/filtering/backup/APT/reboot:** navigation **38/38**, E2E
  **20 pass / 1 skip / 0 fail** (epoch-0 legacy skip), license/update EN/DE,
  `#410/#414/#411/#445`, Controlbar Pause/Resume, SafeRichText EN/DE; direct
  ICAP matrix `#516` **10/10**, M1 **4/4**, D1 **8/8**, Pattern **14/14**,
  CoreDNS HTTPS/SVCB `NOERROR`; backup v7 before/after; APT update OK, 9
  packages installed==candidate, 209 base updates/0 eBlocker simulated;
  real reboot: SSH 44.5 s, HTTP/HTTPS 143.5 s, 0 failed units, `NRestarts=0`,
  0 OOM, state persisted.
* **Evidence:** `/var/lib/eblocker-vm/evidence/pi4-4.1.2.20261221033032/REPORT.md`
  (47/47 checks; no secrets/passwords).

### Pi 4 update to `4.2.0.20261221091835` (20/20 checks + Long-CN live)

The same Pi 4 was updated via the eBlocker UI updater from
`4.1.2.20261221075437` to **`4.2.0.20261221091835`** (4 app packages:
baseconfig, certificate-validator, icapserver, ui) with automatic reboot;
errors log 0 bytes, apt history shows only the 4 app upgrades, downtime
141.41 s, kernel/lists/CoreDNS/Squid/network-tools/OpenSSH unchanged:
**20/20 checks PASS**.

* **Long-CN live test:** before update, dynamic SNI listener `127.0.0.1:3004`
  with a 110-character hostname failed with `IllegalArgumentException:
  commonName length 110 exceeds RFC 5280 ub-common-name (64)`; after update
  the handshake succeeded (`OPENSSL_3004_RC=0`), subject CN **64 characters**
  (`86aa28aa…c8dd.`), SAN contains the full 110-character hostname, 0 new
  `commonName` exceptions in the boot journal; static `127.0.0.1:3443` listener
  stayed stable with the long SNI.
* **Post-update state:** `projectVersion=4.2.0`, `updatesAvailable=false`,
  `updateablePackages=[]`, updater fix confirmed in
  `/opt/eblocker-icap/bin/install-eblocker-updates.sh`
  (`--force-confdef/--force-confold`), 0 failed units, logs clean (benign
  BPjM info only), USB `eth0` r8152 up, `eth1` bcmgenet down, SSL/HTTPS active,
  Root-SSH active, navigation **38/38**, E2E **20 pass / 1 skip / 0 fail**,
  Backup v7 PASS, cleanup baseline restored (temporary test device removed).
* **Deviations:** one transient Squid boot race after the automatic reboot
  (`ssl_crt_validator helpers are crashing too rapidly`) recovered by systemd
  restart; final state `active (running)`, `NRestarts=0`, `ExecMainStatus=0`,
  `squid -k parse` OK.
* **Evidence:** `/var/lib/eblocker-vm/evidence/pi4-4.2.0.20261221091835/REPORT.md`.

### Pi 4 update to `4.2.0.20261221103325` (23/23 checks + Splash/Release-Notes)

The same Pi 4 was updated via the eBlocker UI updater from
`4.2.0.20261221091835` to **`4.2.0.20261221103325`** (4 app packages:
baseconfig, certificate-validator, icapserver, ui) with automatic reboot;
errors log 0 bytes, apt history shows only the 4 app upgrades, downtime
139.83 s, boot ID changed, kernel/lists/CoreDNS/Squid/network-tools/OpenSSH
unchanged: **23/23 checks PASS**.

* **Splash/Release-Notes DE/EN:** auto-splash with `showSplashScreen=true`
  and menu reopen; title `eBlockerOS Release 4.2.0` (DE toolbar
  `Neues eBlockerOS Release 4.2.0`), menu labels `Neu in eBlockerOS 4.2.0` /
  `New in eBlockerOS 4.2.0`; 4.2.0 intro/highlights; 3 `strong` tags rendered
  as formatting (no raw HTML); release-notes link exactly
  `https://github.com/shedowe19/eblocker/releases/tag/v4.2.0`
  (`target=_blank`, `rel="noopener noreferrer"`); 0 old
  `4.1`/`release-notes-4-1` hits on splash, menu or main page; Message-Center
  DE/EN has no old 4.1 texts/links and updated shared release-notes strings
  in all 5 UI bundles.
* **Post-update state:** `projectVersion=4.2.0`, `updatesAvailable=false`,
  `updateablePackages=[]`, updater fix confirmed, 0 failed units, logs clean
  (benign BPjM info only), USB `eth0` r8152 up, `eth1` bcmgenet down,
  SSL/HTTPS active, Root-SSH active, timer/iptables intact, navigation
  **38/38**, E2E **20 pass / 1 skip / 0 fail**, Backup v7 PASS, Splash flag
  restored to baseline `false`, temporary test device removed.
* **Deviations:** one transient Squid boot race after the automatic reboot
  (`ssl_crt_validator helpers are crashing too rapidly`) recovered by systemd
  restart; final state `active (running)`, `NRestarts=0`, `ExecMainStatus=0`,
  `squid -k parse` OK. No release-notes MessageContainer 42/43 active
  (`VersionInfo` already 4.2.0); updated shared strings verified in bundles.
* **Evidence:** `/var/lib/eblocker-vm/evidence/pi4-4.2.0.20261221103325/REPORT.md`.

### Final 4.2.0 RPi image (`4.2.0.20261221103325`, build/chroot/SSH-login verification)

The final `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` (Root-SSH mode,
USB-Ethernet) was built with repo `b1508685` (Splash-/Release-Notes update),
passed build/in-chroot/offline checks (`verification.txt`, `e2fsck`,
`fsck.vfat`, `xz -t`, `sha256sum -c`, `update_initramfs=yes`/empty conf.d/no
wrapper residue; 9 eBlocker packages at `4.2.0.20261221103325`) and the
build/chroot SSH login test. It was **not** booted on Raspberry Pi hardware;
the 209 base-OS updates remain uninstalled (`EBLOCKER_RPI_APT_UPGRADE=none`,
0 eBlocker updates). Evidence:
`/var/lib/eblocker-vm/evidence/pi-rpi-4.2.0.20261221103325/`.

### Pi 4 update to `4.4.0.20261222054000` (74/74 checks; HTTPS Shield features 1–3 active)

The same Pi 4 was updated in place via APT from `4.3.2.20261222033311` to
**`4.4.0.20261222054000`**: exactly 5 upgrades (the four app packages +
`eblocker-lists` `3.1.0~daily+20261222054534`; network-tools `2.4.5`,
CoreDNS `0.9-7` and Squid `7.2-2` unchanged). After reboot (boot ID
`72949315…` → `bfac4dce…`; transient Squid boot race recovered
automatically) all 9 core services were active, 0 failed units, 0 OOM, and
the final verification passed **74/74** checks including:

* HTTPS Shield UI/API (`#!/https/shield`, 3 feature cards, defaults
  `OFF/false/OFF`, 12 invalid API cases HTTP 400, UI/API/Redis persistence),
  Splash/Message-Center 4.4.0 DE/EN and link `v4.4.0`.
* Features 1–3 via direct ICAP **19/19**, HTTP/ICAP live **11/11** and real
  HTTPS bump/CA live **6/6**: content/header blocker (STANDARD/STRICT,
  fingerprint headers, third-party scripts/frames/XHR, Cookie/Set-Cookie),
  experimental YouTube/Twitch/same-domain media ad blocking (YouTube player
  JSON cleanup, Twitch HLS rewrite) and download/content protection
  (EICAR/PE magic/double extensions/PowerShell, STRICT extensions and
  cross-domain password forms, legitimate files allowed).
* Regression: CoreDNS **14/14**, Secure DNS **8/8**, port-853 rules and ICAP
  OPTIONS final series **< 20 ms** (max 8.73/4.63 ms and 6.44/3.03 ms, 50/50
  each), filter smoke **16/16**, UI navigation **41/41**, E2E **20 pass/1
  skip/0 fail**, Backup v7 **8/8**, APT LAN-CA/ZeroSSL verified.
* Activation left active as requested: `content-blocker=STANDARD`,
  `media-adblock=true`, `download-protection=STANDARD` (API+Redis+UI; active
  Direct-ICAP smoke **4/4**, pages **7/7**, E2E **20 pass/1 skip/0 fail**).
  The temporary test device was removed; all 12 existing devices including
  the S26 Ultra were preserved unchanged.

The new `4.4.0.20261222054000` image file was verified via build/chroot
checks (**210/210**), not booted on Pi hardware. Evidence:
`/var/lib/eblocker-vm/evidence/4.4.0/rpi-final/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.4.0/rpi-image-final/REPORT.md`.

### Pi 4 update to `4.4.1.20261222173649` (134/134 checks; 4.4.1 fixes live/ICAP)

The same Pi 4 was updated in place via APT from `4.4.0.20261222054000` to
**`4.4.1.20261222173649`**: exactly 5 upgrades (the four app packages +
`eblocker-lists` `3.1.0~daily+20261222174054`; `eblocker-network-tools 2.4.5`,
CoreDNS `0.9-7` [version unchanged; release workflow rebuilt the package] and
Squid/Squid-common `7.2-2` unchanged). After reboot (boot ID `58fe4689…` →
`663703a2-252b-4716-b6f0-b396bfc55392`, kernel `6.12.119+rpt-rpi-v8`) systemd
was `running` with **0 failed units**, all **9 core services** active
(`NRestarts=0`, `ExecMainStatus=0`, `Result=success`), 0 OOM/log errors, and
the final verification passed **134/134** checks including:

* 4.4.1 fixes: Twitch-auth KPSDK exemption via direct ICAP **28/28** cases
  (STANDARD 14/14 + STRICT 14/14: exact `k.twitchcdn.net` UUID/KPSDK
  path/kind pairs `p.js`, `ips.js`, `mfc`, `tl`, `fp` with `m.twitch.tv`/
  `passport.twitch.tv` auth or origin-only Referer and matching Origin
  allowed; other third-party scripts, wrong host/subdomain/path/kind/scheme/
  referer/origin blocked; header/cookie rules unchanged with live HTTP
  verification, plus VM106 HTTPS-bump evidence); rendered-HTML EICAR page
  allowed and HTML attachment/text/binary EICAR blocked (direct ICAP
  STANDARD 9/9 + STRICT 5/5, live HTTP over Squid 4/4; legitimate PDF/HTML/
  same-domain forms allowed, PE-magic/cross-domain form blocked); AutoTrust
  evidence from the Pi 4.4.1 jar (`FailedConnection.getOccurrences`/32 limit,
  `AutoTrustAppService$Occurrence`, `ForwardDecisionProcessor.PASS`,
  `isTwitchAuthKpsdkRequest`, `isHtmlContentType`) plus read-only
  `ataStatus=true`/module status, and VM106 live proof for repeated TLS
  resets/ForwardDecision PASS (plain-HTTP separate-RESPMOD limit remains
  documented).
* UI/API: Splash DE/EN `eBlockerOS Release 4.4.1` with 3 highlights and
  `v4.4.1` link, Message-Center 4.4.1 DE/EN, no old release text, 0 errors;
  `#!/https/shield` with 3 feature cards and active `STANDARD/true/STANDARD`
  display; API baseline `STANDARD/true/STANDARD` in API+Redis, 12 invalid
  cases HTTP 400 unchanged, valid mode changes persist, final baseline
  `STANDARD/true/STANDARD`; active page smoke 7/7, navigation 41/41, E2E
  **20 pass/1 skip/0 fail**.
* Regression: CoreDNS **14/14**, Secure DNS **8/8** + baseline restore,
  port-853 block IPv4/IPv6 (INPUT/FORWARD REJECT, OUTPUT free), ICAP
  `OPTIONS` **< 20 ms** (3 series 50/50 per direction, max 6.04 ms), filter
  smoke **16/16** (6 DOMAIN formats etc.), Backup v7 **8/8** (manifest 7,
  schema 48, 12 entries), APT LAN-CA/ZeroSSL (all 9 packages
  `installed==candidate`), 0 OOM/service log errors.
* Cleanup/baseline: temporary test device `Pi4 441 Test` and test user
  removed, no custom blockers/filterlists/profiles, `sslclients` only Ugreen
  entries, 12 existing devices preserved (end counters 12 Geräte / 14 User /
  8 Profile / 14 Filterlisten / 19 Blocker / 7 Pattern; S26
  `sslEnabled=false`/baseline, Ugreen sole `sslEnabled=true`; a transient S26
  mismatch was reset to baseline and documented in the report), DNS baseline
  `dot`+`plain`, Splash `false`, Locale `de`, Shield active
  `STANDARD/true/STANDARD`, `ssl_enabled=true`, `ataStatus=true`.

The new `4.4.1.20261222173649` image file was verified via build/chroot
checks (**225/225**), not booted on Pi hardware. Evidence:
`/var/lib/eblocker-vm/evidence/4.4.1/rpi-final/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.4.1/rpi-image-final/REPORT.md`.

### Pi 4 update to `4.5.0.20261222192856` (131/131 checks; QUIC/MAC/VT/ZIP/Twitch live)

The same Pi 4 was updated in place via APT from `4.4.1.20261222173649` to
**`4.5.0.20261222192856`**: exactly 5 upgrades (the four app packages +
`eblocker-lists` `3.1.0~daily+20261222193309`; `eblocker-network-tools 2.4.5`,
CoreDNS `0.9-7`, Squid/Squid-common `7.2-2` and `unbound 1.17.1-2+deb12u4`
unchanged; `APT_RC=0`). After reboot (boot ID `663703a2…` →
`119f77de-7222-4166-bdde-462b9bfe3513`, kernel `6.12.119+rpt-rpi-v8`;
known transient Squid boot race recovered automatically) systemd was
`running` with **0 failed units**, 0 OOM and all **10 core services** active
(`icapserver`, `squid`, `eblocker-coredns`, `unbound`,
`eblocker-tls-forwarder`, `certvalidator`, `redis-server`, `arpread`,
`arpwrite`, new `eblocker-quic-proxy`; `NRestarts=0`, `ExecMainStatus=0`,
`Result=success`); `unbound-resolvconf` masked/inactive,
`RESOLVCONF=false`, `unbound-checkconf` clean; `dpkg --audit` empty,
`apt-get -s dist-upgrade` 0, no `/run/reboot-required`, updater inactive,
~5.6 GB RAM available. The final verification passed **131/131** checks
including:

* **QUIC proxy, Squid `macssl` 3132, firewall:** `eblocker-quic-proxy`
  active/running/enabled `NRestarts=0`, listening UDP `*:3140`; dispatcher
  and static amd64/arm64 binaries under `/opt/eblocker-icap/bin/` with
  hardened unit (`After=icapserver.service`, `User/Group=icapd`, `ExecStart`
  `-listen :3140 -icap 127.0.0.1:1344 -ca-cert … -ca-key …`,
  `GOMEMLIMIT=128MiB`, memory caps, `ProtectSystem=strict`). Squid
  `squid -k parse` rc=0; `/etc/squid/squid.conf` with `https_port 3130` and
  `https_port 3132 … name=macssl`, `acl macsslport`, splices; listeners 3130
  and 3132 (`listening port: macssl`). IPv4 NAT UDP/443→3140 for SSL device
  `.204`; no FORWARD-UDP443-REJECT; IPv6 MAC-based `local-redirects` TCP/443
  → `[…]:3132`, UDP/443→`[…]:3140` for MAC `6c:1f:f7:1f:71:eb` plus IPv6
  per-IP UDP443→3140 for Ugreen addresses; no IPv6 FORWARD-UDP443-REJECT;
  IPv6 INPUT MAC accept for port 3132 and default `REJECT --reject-with
  tcp-reset`. **Limit:** no real HTTP/3 client end-to-end against the Pi's
  QUIC proxy was run (service/binaries/unit/ports/Squid/firewall verified;
  Go tests, VM live QUIC and image checks cover the rest; Changelog limits:
  SNI-only, no ECH/WebTransport/WebSocket/0-RTT, ICAP-204 fallback
  unfiltered, 16 MiB body cap).
* **ZIP scan and EICAR HTML:** STANDARD (6 cases): rendered HTML page with
  EICAR text **200 allowed** (content preserved); EICAR ZIP deflated,
  stored and nested (depth 2) **blocked** (SVG redirect, no EICAR body);
  harmless ZIP **200 allowed and byte-identical**; corrupt ZIP **fail-open
  allowed**. STRICT (7 cases): deflated/nested EICAR ZIP blocked; harmless
  ZIP allowed; corrupt ZIP **blocked**; `invoice.pdf.exe` (double extension)
  and `setup.exe` (dangerous extension) blocked; rendered HTML EICAR page
  allowed. Resource/security limits (512 entries, depth 3, 8 MiB
  entry/total, 100:1 ratio, 64 KiB floor, EOCD check, no disk extraction)
  are covered by jar/unit/image evidence and CHANGELOG.
* **Twitch-native block response:** blocked requests without
  `Sec-Fetch-Dest` and without `X-Requested-With` → **HTTP 200 OK**
  `image/svg+xml`, 524 B 1-pixel SVG with `/redirect/prepare?url=…`, no
  `Location: about:blank`; with `Sec-Fetch-Dest: script` or `empty` or
  `X-Requested-With: XMLHttpRequest` → **307 Temporary Redirect** `Location:
  about:blank` (0 B). The request stays blocked.
* **VirusTotal key and clean candidate:** key copied from
  `/tmp/opencode/virustotal.key` via stdin directly to
  `/opt/eblocker-icap/keys/virustotal.key`; owner `icapd:icapd` (108:114),
  mode **`0600`**, 64 B, file SHA-256
  `2aaca7baaf23e5a3c3b7cdc3bc1f99455294d6d90ed473119d5b9b57c98b7b10`
  (identical to source; **key content never printed/logged**); `icapserver`
  restarted (new core start `2026-12-22T20:55:25`; the scanner reads the key
  file in its singleton constructor, so restart is required after key
  changes). API-v3 hash lookup (`GET /api/v3/files/<sha256>`, no file
  upload) returned HTTP **404 `NotFoundError`** = key accepted (invalid key
  would return 401). Clean candidate over direct ICAP RESPMOD
  (`https://site.example/download/clean-450.bin`,
  `application/octet-stream`, attachment, content `eBlocker 4.5.0 clean
  VirusTotal integration test`) → **HTTP 200, body unchanged, no block**
  (unknown hash → `UNAVAILABLE`/fail-open). No malware download; no `CLEAN`
  verdict for this unknown hash; `malicious > 0` blocks (unit tests, 2859
  icapserver tests 0 failures). Key file remains intentionally `0600
  icapd:icapd` on the Pi and is in no evidence/log file.
* **UI/API:** Splash/Release-Notes DE/EN `eBlockerOS Release 4.5.0`, 3
  highlights (QUIC/HTTP3-MITM, IPv6/MAC/Squid macssl, ZIP/VirusTotal/Twitch),
  link `https://github.com/shedowe19/eblocker/releases/tag/v4.5.0`, menu/
  reopen, no old 4.4.1 text/link, 0 errors; Message-Center EN/DE
  `eBlockerOS v4.5.0` + full release text + link, no old 4.4.1/4.4.0 text,
  0 errors; `#!/https/shield` header + 3 feature cards DE/EN, radio groups
  with `STANDARD` active and media checkbox `true`, UI change to
  `STRICT/false/STRICT` and return to `STANDARD/true/STANDARD` confirmed by
  API, 0 errors; Shield API **4/4 PASS** (baseline API+Redis, 12 invalid
  inputs HTTP 400 unchanged, valid switches persisted, end values baseline);
  active page smoke **7/7** (0 console/page/HTTP/request errors); UI
  navigation **41/41**; E2E **21 tests: 20 pass / 1 skip / 0 fail**, 40.3 s,
  JWT key not in log.
* **Regression:** CoreDNS **14/14**, Secure DNS **8/8** + baseline restore,
  port-853 block IPv4/IPv6 (INPUT/FORWARD REJECT tcp-reset/port-unreachable,
  OUTPUT free; local Pi connect to `9.9.9.9:853` possible), ICAP `OPTIONS`
  **< 20 ms** (3 series 50/50 per direction, max **10.07 ms**), filter smoke
  **16/16** (6 DOMAIN formats, PATTERN/ADS `$removeparam`/`!#if`, exact
  cleanup), Backup v7 **8/8** (export/download/upload/verify 200
  `warnings=[]`, wrong password 400 `invalid_password`, no import; manifest
  7, schema 48, AES-256-GCM, PBKDF2/HmacSHA256 120000, 12 entries, 13,256
  bytes, SHA-256 `0a7c5c26…`, `.eblcfg` removed), APT LAN-CA/ZeroSSL (all 9
  packages `installed==candidate`, LAN-CA `10.0.17.138` and ZeroSSL resolve
  HTTP 200 `verify=0`, public ZeroSSL HTTP 200 `verify=0`), 0 OOM/service
  log errors.
* **Cleanup/baseline:** temporary test device `Pi4 450 Test` (`device:
  52550a990435`, MAC `52:55:0a:99:04:35`, IP `192.168.50.252`, user 148,
  `sslEnabled=false`) and test user fully removed; no custom
  blockers/filterlists/profiles, no `lo` test aliases/temp fixture files;
  `sslclients` unchanged (only Ugreen, no test IP); end counters **12
  devices / 14 users / 8 profiles / 14 filterlists / 19 blockers / 7
  pattern**; baseline DNS `dot/plain`, Splash `false`, Locale `de`, Shield
  active `STANDARD/true/STANDARD`, `ssl_enabled=true`, `ataStatus=true`; 12
  existing devices preserved, S26 `sslEnabled=false`, Ugreen sole
  `sslEnabled=true`. Config fingerprints differ only dynamically (new IPv6
  addresses of S26 and automatic built-in list update); stable fields equal
  (`stableConfigSha256=22dbdd9e2fe71452d0ff1a9596bfdd9f534be3fdd80131b091e090b3fbf2afe1`).

The new `4.5.0.20261222192856` image file was verified via build/chroot
checks (**237/237**), not booted on Pi hardware. Evidence:
`/var/lib/eblocker-vm/evidence/4.5.0/rpi-final/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.5.0/rpi-image-final/REPORT.md`.

### Pi 4 update to `4.6.8.20261225021754` (304/304 checks + E2E 20/1/0; Controlbar-URL-Display 35/35, Squid-ACL 32/32, 2 Reboots, Baseline 13/15/8/14/19/7 erhalten)

The same Pi 4 was updated in place via APT from `4.6.7.20261225003923` to
**`4.6.8.20261225021754`** with exactly 5 upgrades (four app packages:
baseconfig, certificate-validator, icapserver, ui + lists
`3.1.0~daily+20261225022134`; Squid/-common `7.8-1+eblocker4`, CoreDNS
`0.9-9`, network-tools `2.4.5`, `libc-ares2 1.18.1-3+deb12u1` and backports
unchanged; `APT_RC=0`, `CONFIGURE_RC=0`, APT history 03:43:22–03:44:18 CET,
no kernel/firmware packages). Two planned reboots (boot IDs
`0197f57b-…` → `7c76942f-68f4-4506-a002-01317652d6ad` →
`8302e1fb-f0b0-4609-9085-f44a312ecfe1`) started Squid automatically
(`wait-for-certvalidator` status 0, `NRestarts=0`, `ExecMainStatus=0`, 0
helper crash lines, 0 failed units, 10 core services active/running/enabled,
ports 3128/3130/3132, CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3, QUIC proxy
active/running/enabled and triggered by path unit, UDP `:3140`). During the
APT upgrade in the old boot, transitional errors from the old quoted Squid
ACL were visible until the new config was generated (03:46:23); since then,
in both reboots and final, 0 ACL errors. Final verification passed
**304/304 checks, 0 FAIL** (83/83 system/baseline + 221/221 feature) plus
E2E **20 pass / 1 skip / 0 fail**:

* **NEU Controlbar URL display live (PR #49): 35/35 PASS** — real page via
  Pi-ICAP/Squid, real Controlbar iframe, synthetic fixture tokens; RUM URL
  structured (`ddforward → /api/v2/rum`, `ddsource = browser`, masked
  `dd-api-key = ••••`, truncated `note` with full masked title, `opaque =
  ••••`), path token masked (`/collect/••••/gtag/js`), Ads nested `click`
  and masked `token`/`longparam`; no raw/URL-encoded fixture token in
  DOM/text/title/aria (`leakAll.hits=[]`); keyboard Enter/Space, Light/EN and
  Dark/DE, no horizontal overflow, backend crosscheck 200, 0 errors.
* **NEU Squid `missing_content_type` ACL fix (PR #50): 32/32 live
  markers/checks** — `squid.static` 7,653 B SHA `667d59c4…` unquoted `^$`,
  live `squid.conf` unquoted + `adaptation_access eblocker_respmod allow
  download_response`, `/etc/squid/mimetypes` 59 lines; `squid -k parse` RC 0,
  0 ACL errors; VM106 live reference 32/32 incl. `/no-ct/eicar`,
  `/no-ct/eicar.bin`, `/no-ct/eicar.com` blocked; heavy EICAR/archive/QUIC
  live test kept on VM106.
* **Badge/UI:** toolbar badge contrast **6.34:1** light+dark, page badges
  About/Legal 5.04:1 light / 6.99:1 dark; Branding/About/Legal/HelpCenter
  **14/14**; Dark Mode **14/14** (min. contrast 4.71:1); Statusfilter
  **19/19**; Splash/Message-Center 4.6.8 EN/DE (old 4.6.7/4.6.6/4.6.5 titles/
  links 0); Navigation **42/42**.
* **Regressions:** CoreDNS **14/14**, Secure DNS **6/6**, port 853/ICAP
  **6/6** (300/300 OPTIONS, max <20 ms), filter smoke **17/17**, Backup v7
  **9/9**, APT LAN-CA/ZeroSSL **6/6**, PR #492 API **17/17**, GitHub-CORS
  curl **8/8** + browser **6/6** (42/42 initial + 14/14 dynamic chunks, 0
  CORS errors), E2E 20/1/0; API snapshot 30/30; no failed units, 0 OOM.
* **Cleanup/baseline:** counters **13 devices / 15 users / 8 profiles / 14
  filterlists / 19 blockers / 7 patterns** incl. real device
  `Shedowe-WLP`/User 169; normalized hash before==after
  `80906abc22daf0028129fd0786c122e887147e640ded366d7e69f4fc29aa5e73`;
  `STANDARD/true/STANDARD`, `ssl_enabled=true`, S26 `sslEnabled=false`/`OFF`,
  Ugreen `sslEnabled=true`/`ON_ALL_DEVICES`, `sslclients` 4 Ugreen entries;
  VT key file intact (`0600 icapd:icapd`, 64 B, SHA-256 `2aaca7ba…7b10`);
  test device `Pi4 468 Test`/User 176/recorder/filters/alias/.252 NAT/shim/
  tunnel removed, 2 new `.eblcfg` removed, 10 old kept, 0 new; kernel
  **`6.18.70-v8+`** unchanged, root **`/dev/mmcblk0p2` 255,324,061,696 B** /
  `df -B1 /` 251,359,232,000 B (235G) unchanged.

The new `4.6.8.20261225021754` image file was verified via offline/chroot
checks (**556 OK, 0 FAIL**) and the mounted-image auto-expand loop test
(`ALL CHECKS PASSED`), not booted on Pi hardware. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.8/rpi-final/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.6.8/rpi-image-final/REPORT.md`.

### Historical: Pi 4 update to `4.6.4.20261224160745` (258/258 checks; 2 Reboots, QUIC-Path-Watcher, Baseline 13/15/8/14/19/7 erhalten)

The same Pi 4 was updated in place via APT from `4.6.3.20261224050112` to
**`4.6.4.20261224160745`** with exactly 9 upgrades (eight eBlocker packages:
app/UI/baseconfig/certificate-validator, lists
`3.1.0~daily+20261224161043`, CoreDNS `0.9-9`, Squid/-common
`7.8-1+eblocker3`; plus Debian-Security `libc-ares2`
`1.18.1-3 → 1.18.1-3+deb12u1`; `APT_RC=0`, `CONFIGURE_RC=0`, history
18:03:44–18:04:40 CET, no kernel/firmware packages). Two planned reboots
(boot IDs `9c8b48a2…` → `39d77909-17e0-4231-9db2-a872b461b0a8` →
`029c0318-502e-4af5-bffc-9c5f8b3ce671`) started Squid automatically
(`wait-for-certvalidator` status 0, certvalidator before Squid,
`NRestarts=0`, `ExecMainStatus=0`, 0 helper crash lines, 0 failed units,
10 core services active/running/enabled, ports 3128/3130/3132, CoreDNS
1.15.0 / go1.27.5 / go-redis 9.6.3, QUIC proxy active/running/enabled and
triggered by `eblocker-quic-proxy.path`, UDP `:3140`). One-time 3 Squid
helper crash lines occurred in the old boot during the APT upgrade restart
and recovered automatically; both reboots and final had 0 boot-race lines.
Final verification passed **258/258 checks, 0 FAIL** plus E2E
**20 pass / 1 skip / 0 fail**:

* **Toolbar badge contrast:** computed styles in light+dark: white on
  `rgb(168,60,0)`, `--eb-accent-hover=#a83c00`, **6.34:1** (≥4.5:1),
  0 errors, 2/2 PASS, screenshots.
* **Branding/About/Legal/HelpCenter 14/14**, Dark Mode 14/14 (min. contrast
  4.71:1, badge 6.34:1 in all 4 settings scenarios), Statusfilter 19/19,
  Splash/Message-Center 4.6.4 EN/DE, navigation 42/42; about-1.png 0,
  donation links/texts in About/Legal/Sidebar/HelpCenter 0; HelpCenter
  4 categories/15 topics offline.
* **Regressions:** CoreDNS **14/14**, Secure DNS **6/6**, port 853/ICAP
  **6/6** (300/300 OPTIONS, max <20 ms), filter smoke **17/17**, Backup v7
  **9/9**, APT LAN-CA/ZeroSSL **6/6**, PR #492 API **17/17**, GitHub-CORS
  curl **8/8** + browser **6/6** (42/42 initial + 14/14 dynamic `import()`
  chunks, 0 CORS errors), E2E 20/1/0; no failed units, 0 OOM.
* **Cleanup/baseline:** counters **13 devices / 15 users / 8 profiles / 14
  filterlists / 19 blockers / 7 patterns** (the real LAN device
  `Shedowe-WLP`/User 169 was added since 4.6.3 and preserved; normalized
  baseline hash before==after
  `80906abc22daf0028129fd0786c122e887147e640ded366d7e69f4fc29aa5e73`);
  `STANDARD/true/STANDARD`, `ssl_enabled=true`, S26 `sslEnabled=false`/`OFF`,
  Ugreen `sslEnabled=true`/`ON_ALL_DEVICES` (only SSL device), `sslclients`
  4 Ugreen entries; VT key file intact (`0600 icapd:icapd`, 64 B, SHA-256
  `2aaca7ba…7b10`); test device/user 170/recorder/filters/tunnel removed,
  10 old `.eblcfg` preserved, 0 new; kernel **`6.18.70-v8+`** unchanged,
  root **`/dev/mmcblk0p2` 255,324,061,696 B** / `df -B1 /`
  251,359,232,000 B (235G) unchanged.

The new `4.6.4.20261224160745` image file was verified via offline/chroot
checks (**500 OK, 0 FAIL**) and the mounted-image auto-expand loop test
(`ALL CHECKS PASSED`), not booted on Pi hardware. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.4/rpi-final/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.6.4/rpi-image-final/REPORT.md`.

### Historical: Pi 4 update to `4.6.3.20261224050112` (250/250 checks; Badge-Kontrast 6,34:1, 2 Reboots, Baseline erhalten)

The same Pi 4 was updated in place via APT from `4.6.2.20261223222240` to
**`4.6.3.20261224050112`** with exactly 5 upgrades (app/UI/baseconfig/
certificate-validator + lists `3.1.0~daily+20261224050524`; Squid/-common
`7.8-1+eblocker2`, CoreDNS `0.9-8`, network-tools `2.4.5`, Unbound 1.26.3,
Tor 0.4.9.18 and OpenSSH 10.6p2 unchanged; `APT_RC=0`, `CONFIGURE_RC=0`).
Two planned reboots (boot IDs `03f4ca33…` → `f3ac6f3f-7490-4e13-b053-20d7f49d6fe0`
→ `9c8b48a2-c9db-4ed4-9d68-a35e31a1f00a`)
started Squid automatically (`wait-for-certvalidator` status 0,
certvalidator before Squid, `NRestarts=0`, `ExecMainStatus=0`, 0 helper crash
lines, 0 failed units, 10 core services active/running/enabled, ports
3128/3130/3132, CoreDNS 1.15.0 / go1.27.5). One-time Squid helper crash lines
occurred in the old boot during the APT upgrade restart and recovered
automatically; both reboots and final had 0 boot-race lines. Final verification
passed **250/250 checks, 0 FAIL** plus E2E **20 pass / 1 skip / 0 fail**:

* **Toolbar badge contrast:** computed styles in light+dark: white on
  `rgb(168,60,0)`, `--eb-accent-hover=#a83c00`, **6.34:1** (≥4.5:1; previous
  3.80:1), 0 errors, 2/2 PASS, screenshots.
* **Branding/About/Legal/HelpCenter 14/14**, Dark Mode 14/14 (min. contrast
  4.71:1, badge 6.34:1 in all 4 settings scenarios), Statusfilter 19/19,
  Splash/Message-Center 4.6.3 EN/DE, navigation 42/42; about-1.png 0,
  donation links/texts in About/Legal/Sidebar/HelpCenter 0.
* **Regressions:** CoreDNS **14/14**, Secure DNS **6/6**, port 853/ICAP
  **6/6** (300/300 OPTIONS, max <20 ms), filter smoke **17/17**, Backup v7
  **9/9**, APT LAN-CA/ZeroSSL **6/6**, PR #492 API **17/17**, GitHub-CORS curl
  **8/8** + browser **6/6** (42/42 initial + 14/14 dynamic `import()` chunks,
  0 CORS errors), Splash/Shield/PR #492 UI 9/9, Statusfilter 6/6, navigation
  42/42, E2E 20/1/0.
* **Cleanup/baseline:** counters **12 devices / 14 users / 8 profiles / 14
  filterlists / 19 blockers / 7 patterns**, normalized baseline hash
  before==after `632cc2b608b966adb9cdc4b9c76c3563353100bab5f7e8403a7c13240c04d582`;
  `STANDARD/true/STANDARD`, `ssl_enabled=true`, S26 `sslEnabled=false`/`OFF`,
  Ugreen `sslEnabled=true`/`ON_ALL_DEVICES` (only SSL device), `sslclients`
  4 Ugreen entries; VT key file intact (`0600 icapd:icapd`, 64 B, SHA-256
  `2aaca7ba…7b10`); test device/user 167/recorder/filters/tunnel removed;
  kernel **`6.18.70-v8+`** unchanged, root **`/dev/mmcblk0p2`
  255,324,061,696 B** / `df -B1 /` 251,359,232,000 B (235G) unchanged.

The new `4.6.3.20261224050112` image file was verified via offline/chroot
checks (**465 OK, 0 FAIL**) and the mounted-image auto-expand loop test
(`ALL CHECKS PASSED`), not booted on Pi hardware. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.3/rpi-final/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.6.3/rpi-image-final/REPORT.md`.

### Historical Pi 4 updates 4.6.0–4.6.2

* **4.6.2 (4.6.1 → 4.6.2):** 4 app upgrades, 2 planned reboots with automatic
  Squid start (`NRestarts=0`), UI branding/About/Legal/HelpCenter 136/136
  checks in 8 scenarios, dark mode 9/10 with **1 FAIL: toolbar badge contrast
  3.8:1** (fixed in 4.6.3), regressions PASS, baseline 12/14/8/14/19/7;
  total **347/348 PASS, 1 FAIL**; RPi 4.6.2 image offline/chroot **409/0**;
  evidence `/var/lib/eblocker-vm/evidence/4.6.2/{rpi-final,rpi-image-final}/REPORT.md`.
* **4.6.1 (4.6.0 → 4.6.1):** 7 upgrades incl. Squid `7.8-1+eblocker2` and
  CoreDNS `0.9-8` (the first arm64 CoreDNS package lacked the unit and was
  reinstalled from the corrected package), 2 reboots with automatic Squid
  start via `wait-for-certvalidator`, regressions PASS, baseline
  12/14/8/14/19/7; total **222/222 PASS**; no 4.6.1 image file; evidence
  `/var/lib/eblocker-vm/evidence/4.6.1/rpi-final/REPORT.md`.
* **4.6.0:** 7 upgrades, 2 reboots, 10 core services, security backports,
  PR #492 and GitHub-CORS dynamic-import checks PASS, baseline
  12/14/8/14/19/7; total **209/209 PASS**; RPi 4.6.0 image offline/chroot
  **389/0**; evidence `/var/lib/eblocker-vm/evidence/4.6.0/{rpi-final,rpi-image-final}/REPORT.md`.

### Pi 4 update to `4.5.2.20261223155000` (86/86 checks; Statusfilter, Dark Mode, GitHub-CORS teilweise)

The same Pi 4 was updated in place via APT from `4.5.1.20261223032248` to
**`4.5.2.20261223155000`** with exactly 5 upgrades (four app packages + lists
`3.1.0~daily+20261223155209`; network-tools `2.4.5`, CoreDNS `0.9-7`,
Squid/-common `7.2-2`, Unbound `1.17.1-2+deb12u4` unchanged; `APT_RC=0`).
After reboot (boot ID `d5a0ebd1…` → `3f243ebf-d628-4b5b-9b0b-6e57f13e2c36`)
systemd was `running` with **0 failed units**, 0 OOM and **10 core services**
active (`NRestarts=0`, `ExecMainStatus=0`, `Result=success`); kernel after
reboot was `6.18.70-v8+` (the boot partition already contained that kernel
before the task; the 5 APT upgrades contained no kernel/firmware package, not
rolled back). The known Squid boot transient (`ssl_crt_validator helpers are
crashing too rapidly`, 17 error lines) recovered automatically; final state
had 0 failed units and 0 Squid errors since recovery. The final verification
passed **86/86** checks:

* **Statusfilter Personal Device Firewall:** synthetic test device with 6
  domains (2 Allowed, 2 Partially blocked, 2 Blocked incl. pattern promotion);
  counters, all status filters, search+status AND, DE/EN empty state,
  selection preserved over filters/search, bulk "Always allow" and "Always
  block" live applied and filters cleared; test device/user/data removed.
* **Dark Mode:** Settings/Dashboard live via SSH tunnel, DE/EN light/dark/
  system switcher, host-wide cookie across ports + localStorage fallback,
  focus/reload sync, 7-step system mode, no flash (`/theme-init.js` sets
  `data-theme` before Vue bundle), 8 contrast matrices min. **4.54:1**, 0
  errors; 16 screenshots.
* **GitHub-CORS partial:** JAR/code markers present; live through real Pi
  Squid/ICAP: initial **42/42** `github.githubassets.com` scripts load 200
  with ACAO `*`, third-party scripts and wrong Referer get 307 `about:blank`;
  **but 49 dynamic `import()` chunks remain blocked** with 49 CORS errors
  because their Referer is the asset URL (`github.githubassets.com/assets/…`)
  with `Origin: https://github.com`, rejected by the fail-closed check. Open
  follow-up (same finding as VM 106's 52 chunks).
* **UI/regressions:** Splash/Message-Center 4.5.2 EN/DE PASS (3 highlights,
  `v4.5.2` link, no old 4.5.1/4.5.0 texts); HTTPS Shield UI/API + VT key
  status `KEY_FILE` PASS; UI nav **42/42**; active smoke **7/7**; E2E **20
  pass/1 skip/0 fail**; CoreDNS **14/14**; Secure DNS **8/8**; port 853/ICAP
  OPTIONS **6/6** (300/300, max <20 ms); filter smoke **16/16**; Backup v7
  **9/9**; APT LAN-CA/ZeroSSL **6/6**; Squid IPv6 ACL active and Ugreen IPv6
  traffic/counters active.
* **Cleanup/baseline:** end counters **12 devices / 14 users / 8 profiles /
  14 filterlists / 19 blockers / 7 patterns**; normalized config hash
  before==after (`990d586a…e2078`); Shield `STANDARD/true/STANDARD`,
  `ssl_enabled=true`, `ataStatus=true`, DNS `dot/plain`, S26
  `sslEnabled=false`/`OFF`, Ugreen sole `sslEnabled=true`/`ON_ALL_DEVICES`;
  real VT key file unchanged (`0600 icapd:icapd`, 64 B, SHA-256
  `2aaca7ba…7b10`); test device/user/keys/alias removed.

The new `4.5.2.20261223155000` image file was verified via offline/chroot
checks (**312 OK, 0 FAIL**; kernel `6.12.25+rpt-rpi-v8`/`-2712`,
`dist-upgrade` blocked, see §6), not booted on Pi hardware. Evidence:
`/var/lib/eblocker-vm/evidence/4.5.2/rpi-final/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.5.2/rpi-image-final/REPORT.md`.

### Pi 4 update to `4.5.1.20261223032248` (101/101 checks; VT-Key-UI und IPv6-ACL-Fix live)

The same Pi 4 was updated in place via APT from `4.5.0.20261222192856` to
**`4.5.1.20261223032248`**: exactly 5 upgrades (the four app packages +
`eblocker-lists` `3.1.0~daily+20261223032737`; `eblocker-network-tools 2.4.5`,
CoreDNS `0.9-7`, Squid/Squid-common `7.2-2` and `unbound 1.17.1-2+deb12u4`
unchanged; `APT_RC=0`). After reboot (boot ID `2037e5e5…` →
`09b6d500-bb00-429f-8692-a08d2e83cc74`, kernel `6.12.119+rpt-rpi-v8`;
transient Squid boot race recovered automatically) systemd was `running` with
**0 failed units**, 0 OOM and all **10 core services** active (`icapserver`,
`squid`, `eblocker-coredns`, `unbound`, `eblocker-tls-forwarder`,
`certvalidator`, `redis-server`, `arpread`, `arpwrite`, `eblocker-quic-proxy`;
`NRestarts=0`, `ExecMainStatus=0`, `Result=success`); `unbound-resolvconf`
masked/inactive, `RESOLVCONF=false`, `unbound-checkconf` clean;
`dpkg --audit` empty, `apt-get -s dist-upgrade` 0, no `/run/reboot-required`,
updater inactive, SSH active/enabled. The final verification passed
**101/101** checks including:

* **Squid IPv6 ACL fix active:** `/etc/squid/squid.conf` and
  `/opt/eblocker-icap/conf/squid.ssl.template` contain active
  `acl ipv4clients src ipv4` and `ssl_bump splice macsslport ipv4clients`,
  with **no active `acl ipv4clients src 0.0.0.0/0`** (`0.0.0.0/0` only in the
  explanatory comment); `squid -k parse` rc=0; ports 3130/3132 TCP and
  3140/UDP listening; Ugreen-MAC `6c:1f:f7:1f:71:eb` ip6tables rules TCP/443
  → `[fe80::6e1f:f7ff:fe60:65ff]:3132` (counter `455 pkts / 32.694 B`),
  UDP/443→3140, INPUT-3132 MAC ACCEPT and default reject present.
  Ugreen-PC IPv6 temporary address
  `2a0d:3344:1500:81a0:50b6:2c73:4447:9492` had 7/11 established connections
  to 3132; counters rose in a 22-s window (NAT443 19→24, INPUT3132
  1218→1709); `sslclients` contains Ugreen IPv4 and IPv6 entries. Squid
  `access_log none`/debug level provides no explicit Bump log tag and no
  packet captures were taken, so the fix is proven by loaded ACL, active IPv6
  connections/counters and package/VM evidence; the real Windows-PC IPv6 live
  test remains pending with the user. Boot timeline: first boot after update
  logged 56 old `0.0.0.0/0 … Using 'all' instead` journal lines and
  `cache.log` retained 196 historical lines (last 04:48:02) until
  `icapserver` reloaded Squid at 04:48:29/34; **after the last reload
  2026-12-23T05:19:54.255900+0100 there were 0 old warnings** in journal and
  `cache.log`, and the fixed config is persistent.
* **VirusTotal-Key-UI lifecycle (`KEY_FILE → UI → KEY_FILE`):** initial
  `GET /api/adminconsole/https-shield/virustotal-key` returned
  `configured=true, source=KEY_FILE` (only these two fields); real key file
  `/opt/eblocker-icap/keys/virustotal.key` stayed `0600 icapd:icapd` (108/114),
  64 B, SHA-256 `2aaca7baaf23e5a3c3b7cdc3bc1f99455294d6d90ed473119d5b9b57c98b7b10`
  and was never read/copied/logged. 10 invalid API probes → HTTP 400 without
  echo/change. UI password field (`type=password`, `autocomplete=new-password`,
  empty), status/source and save/remove confirmation EN/DE; synthetic
  57-character test key (in-memory only) saved via UI → status
  `Configured (source: Admin console)`, API `{configured:true, source:"UI"}`,
  Redis `https_shield_virustotal_api_key` present (in-memory match),
  **icapserver PID 985 / start 25368315 unchanged, no restart**, no key leak
  (32 log files + journal + evidence scan 0; API/DOM only status fields).
  Confirmation cancel kept the UI key; confirmation remove restored
  `KEY_FILE`, removed the Redis key, real key file unchanged; **26/26 UI
  checks PASS**, 8 screenshots. Optional clean-download live test was not
  performed on the Pi.
* **UI/API/regressions:** Splash/Release-Notes 4.5.1 DE/EN PASS (title, intro,
  VirusTotal key/QUIC/IPv6 highlights, v4.5.1 link, no old 4.5.0/4.4/4.3
  text); Message-Center 4.5.1 EN/DE PASS; `#!/https/shield` UI **7/7** +
  API **4/4** (baseline `STANDARD/true/STANDARD`, 12 invalid inputs 400,
  STRICT switch and restore, VT key field); active pages smoke **7/7**; UI
  navigation **42/42**; E2E **21 tests: 20 pass / 1 skip / 0 fail**, 124.6 s
  (JWT key not in log); CoreDNS **14/14**; Secure DNS **8/8** + baseline
  restore; Port-853 + ICAP OPTIONS **6/6** (3 series × 50/50 per direction
  all < 20 ms, max 8.031/5.453, 5.481/7.500, 5.407/4.681 ms); filter smoke
  **16/16** (6 DOMAIN formats etc., exact cleanup); Backup v7 **8/8**
  (export/download/upload/verify 200 `warnings=[]`, wrong password 400
  `invalid_password`, no import; manifest 7/schema 48/AES-256-GCM/PBKDF2
  120000, 12 entries, 13,355 B, SHA-256 `963104541b860983…`, temp archive
  removed); APT LAN-CA/ZeroSSL **6/6** (LAN-CA and ZeroSSL-LAN HTTP 200
  `verify=0` at `10.0.17.138`; ZeroSSL-public HTTP 200 `verify=0` at
  `2a12:de40:39:1::1f4`; local source; 9 packages installed==candidate;
  LAN-CA `CA_FP=b8a38cf1…`).
* **Cleanup/baseline:** temporary test device `Pi4 451 Test` (`device:
  52550a990451`, MAC `52:55:0a:99:04:51`, IP `192.168.50.252`, user 150,
  `sslEnabled=false`) and test user removed; no custom blockers/filterlists/
  profiles, no `lo` alias `.252`, no temp/fixture files; end counters **12
  devices / 14 users / 8 profiles / 14 filterlists / 19 blockers / 7
  pattern**; baseline DNS `dot/plain`, Splash `false`, Locale `de`, Shield
  `STANDARD/true/STANDARD` API+Redis, `ssl_enabled=true`, `ataStatus=true`;
  `sslclients` only Ugreen; stable config fields identical
  (`stableFieldsEqual=true`, stable hash
  `21ef0e4f7cf5fdba…`). S26 `sslEnabled=false`/`iconMode=OFF` baseline; an
  external `sslEnabled=true` change at 04:54:34 was reset to baseline
  `false`/`OFF`. Ugreen-PC remains the only SSL device (`sslEnabled=true`,
  `iconMode=ON_ALL_DEVICES`, MAC `6c:1f:f7:1f:71:eb`, IP `192.168.50.204`);
  its current Pi name is `DESKTOP-79FDB99` (`nameSource=DHCP`, vendor Ugreen
  Group Limited; already present before the update, not renamed). Real key
  file unchanged; no key content in evidence/logs; no packet captures.

The new `4.5.1.20261223032248` image file was verified via build/chroot
checks (**258/258 OK, 0 failures**), not booted on Pi hardware. Evidence:
`/var/lib/eblocker-vm/evidence/4.5.1/rpi-final/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.5.1/rpi-image-final/REPORT.md`.
