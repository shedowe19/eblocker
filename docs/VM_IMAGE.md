# Distributable eBlocker VM Image (Debian 12, KVM)

Date: 2027-01-02 (4.7.0 release preparation on `release/4.7.0`, base
main `ee5e71ae`, version bump `4.6.14` → `4.7.0`; published snapshot
remains `v4.6.14`; **no new 4.7.0 VM/RPi images**, latest VM image
remains 4.6.4 and latest RPi image remains 4.6.8; previous: 2026-12-31 updated: 4.6.14 final hotfix release `v4.6.14` — Release ID 505269868, tag object `55d1fb47…` → merge `f033ec54`, workflow `52953828081` success 12m06s, 42 assets, APT 505 checks OK, VM106 live **65/65 PASS** with DEFECT-1 fixed live; 4.6.13 final release `v4.6.13` — Release ID 505189937, tag object `d7849c74…` → merge `1b4644b5`, workflow `52942846949` success 12m15s, 42 assets, APT 505 checks OK attempt 1 in 20 s, VM106 live **61/65 PASS** with 4 FAIL = DEFECT-1 device export fixed in 4.6.14; project version `4.6.14`; **no new 4.6.14, 4.6.13, 4.6.12, 4.6.11, 4.6.10 or 4.6.9 VM/RPi images**, latest VM image remains 4.6.4 and latest RPi image remains 4.6.8; 4.6.12 release verified live on VM106 63/63 and historical; 4.6.11 release verified live on VM106 72/72 and historical; 4.6.10, 4.6.9, 4.6.8 final release/Pi verification and 4.6.7/4.6.6/4.6.5/4.6.4 historical).

**4.7.0 release preparation (unreleased; no new VM/RPi images; published snapshot remains v4.6.14):**
eBlockerOS **4.7.0** preparation on `release/4.7.0` (base main `ee5e71ae`,
version bump `4.6.14` → `4.7.0`, 2027-01-02) is a feature and hardening
release (Tor strict mode, Personal Firewall decision transparency, Doctor
and device analysis, statistics hub/windowed DNS cache with CoreDNS
`0.9-14`, WireGuard phases 1–4, updater overhaul, diagnostics privacy,
history archive/USB-verified factory reset, HTTPS exceptions and v7 backup,
root-only updater/DHCP logs and root-safe diagnostics read/publish). **No
new 4.7.0 VM/RPi images** (latest VM image remains `4.6.4.20261224160745`,
latest RPi image remains `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`; Pi
off/not on site; `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7,
`artifacts/SHA256SUMS` 4 lines and context `SHA256SUMS` 4/4 unchanged; no
user image decision was requested); no package/image build, tag, GitHub
Release or APT sync in preparation. Prep checks: Maven 4682 icapserver
tests (0 failures/errors, 7 skipped) + 86 certificate-validator + baseconfig
0; UI Vitest 105 files / 1382 tests, typecheck + SPA builds; Go
license-server and CoreDNS Go tests (6 packages); CI shell/helper suites
incl. `test-dhcp-log-hardening` 33 PASS; config reference 457 keys; VM106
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
2,808,399 B); CoreDNS `0.9-13` unchanged (with `cachestats`); Squid/-common
`7.8-1+eblocker4`; network-tools `2.4.5`; 29 backports. Hotfix: export route
`.noSerialization()` raw response, `type` parameter (`?type=csv|tsv|xlsx`,
default CSV, unknown 400), strict `Format.fromString`, UI `?type=`, real HTTP
`DeviceExportHttpIntegrationTest`; all 4.6.13 contents retained
(CalimerO76 backlog PRs #65/#67/#69/#70/#72/#74, README #73, CoreDNS
`0.9-13` with `cachestats`). APT sync `v4.6.14` (state
`tag=v4.6.14`/`requested_release=v4.6.14`, 42 assets/41 packages, 41/41
byte-identical, 24 stanzas/arch, **505 checks OK**, attempt 1 exit 0 in
19 s, 13 keys/sources and 4.6.13 canonical set unchanged, simulation 24/24
with 234 newly installed). Final VM106 live verification with released
packages: **65/65 PASS, 0 FAIL** (Before/APT/Reboot 14/14 with 5 upgrades,
CoreDNS stays `0.9-13`, Corefile unchanged `a4bf2a48…eb0c`, dpkg-list SHA
`e9ed2a7f…5542`; Guard/Posture/License 8/8; DEFECT-1 Export Fix Proof &
4.6.13 Feature Sanity 15/15; UI 4.6.14 11/11; Functional Regression 9/9;
Final 8/8, final boot `b51eee1f-3275-4db4-bfb5-7b26053d8b4f`, both shadow
root fields `!`, 0 failed units, 10 core services `NRestarts=0`, 0
App/Journal ERROR). Prep checks: Maven 3251 icapserver tests (0
failures/errors, 7 skipped) + 86 certificate-validator + baseconfig 0;
Vitest 760/760 in 60 files; vue-tsc + five SPAs; Go license-server 129 PASS
lines/`go vet`; CoreDNS Go tests 6 packages; CI release-assets 7/7,
developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid
boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8; shellcheck 0, config-reference
426 keys, markdown 74 files/313 links/0 missing; secret scan 0. **No new
4.6.14 VM/RPi images** (latest VM image remains
`4.6.4.20261224160745`, latest RPi image remains
`eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`; Pi off/not on site;
`images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4
lines and context `SHA256SUMS` 4/4 unchanged; no 4.6.14 image entries).
Evidence:
`/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md`.

**4.6.13 final release (historical; released as v4.6.13, superseded by 4.6.14 hotfix; no new VM/RPi images):**
eBlockerOS **4.6.13** (annotated tag `v4.6.13` object `d7849c74…` → merge
commit `1b4644b5aeb15c7719c2875dc47d19f340a41407`, `Merge pull request #76`;
prep PR #75 `f70bae49`/`cf9a7265`/merge `6b5f30fa`; CoreDNS `0.9-13` bump PR
#76 `ad4d12b4`/merge `1b4644b5`) was published as GitHub Release ID
`505189937` (`eBlocker v4.6.13`, 42 assets, 249,468,388 B, `SHA256SUMS`
4,690 B SHA-256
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
14/14 with 6 upgrades incl. CoreDNS `0.9-12 → 0.9-13`, new Corefile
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

**Final 4.6.12 release (historical; superseded by 4.6.13/4.6.14; no VM/RPi image built; project version 4.6.12):**
eBlockerOS **4.6.12** (tag `v4.6.12`, annotated tag object
`5f4749ae…`, merge commit `e475fbdb…`; GitHub Release ID `505019748`,
title `eBlocker v4.6.12`, latest, 42 assets = 41 `.deb` + `SHA256SUMS`,
249,346,108 B, notes 28,731 B, Full Changelog `v4.6.11...v4.6.12`) was
published by `Release packages` run `52918479932` (`completed/success`,
Attempt 1, 2026-12-31T06:48:04Z–06:56:22Z, 8m18s, all 7 jobs green); the
first release attempt run `52912607028` failed on upstream HaGeZi HTTP 404
and was fixed by PR #66 (official mirror), while PR #68 pruned all older
`lists-*` releases/tags (0 `lists-*`/23 `v*` releases after release).
Canonical set `/var/lib/eblocker-vm/final-release-4.6.12/` 41/41 OK
(`SHA256SUMS` 4,690 B, SHA-256
`6a646b54c09861fe87060dbc0e9c322aa4054c8091155f0e08f011b93b11835c`):
app/UI/baseconfig/certificate-validator `4.6.12.20261231064930`, lists
`3.1.0~daily+20261231065039` (built fresh from the HaGeZi mirror, 110
files), CoreDNS `0.9-12` (same version, rebuilt with new hashes),
OpenSSH backport `1:10.7p2-1+deb12u0.eblocker1` (14 amd64/arm64 packages),
Squid/-common `7.8-1+eblocker4` and network-tools `2.4.5` unchanged,
29 backports versions-equal to 4.6.11. Contents: boot-time Developer Mode
guard (PR #62, merge `750bec2c`, commit `3548c364`:
`eblocker-developer-guard.service`, offline `activation.json` verification
with root-owned public key/device id, fail-closed lockdown removing the root
hash from `/etc/shadow` and `/etc/shadow-`, root/developer SSH keys/drop-in
and SSH stop/disable, active token no-op, hash-removing
`developer_root_lock` on deactivation/factory reset, known limit boot-time +
manual unit start) and all 4.6.11 contents (Developer Mode + license
service PR #58/merge `2fbe6af4`; license-domain follow-up PR #60/merge
`3fd859b0`). Prep checks at release: Maven 3176 icapserver tests (0
failures/errors, 7 skipped) incl. `DeveloperBootGuardPackagingTest` (4) +
86 certificate-validator + baseconfig 0, Vitest 695/695 in 52 files, Go
license-server 129 PASS lines/`go vet`, CI release-assets 7/7,
developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid 8/8,
QUIC 6/6, helpers 8/8 + 8/8, shellcheck 0, config-reference 426 keys,
markdown links 0 missing. APT sync state `v4.6.12`/`requested=v4.6.12` (42
assets, 41 packages): source/pool/canonical 41/41 byte-identical, 0 old
entries, 24 stanzas/arch, **505 checks OK**, attempt 1 exit 0 in 19 s,
gpgv/13 key-source files/`eblocker-apt.gpg`/4.6.11 canonical set unchanged,
external via `37.221.92.10` HTTP 200 `verify=0`, LAN/internal HTTP 200,
simulation 24/24 with 234 newly installed. Final live verification on VM106
with released packages: **63/63 PASS, 0 FAIL** (Before-Baseline & APT
Upgrade/Reboot 13/13: 5 upgrades, 0 new/removed; Default Posture & License
Domain 8/8: both shadow root fields exactly `!`, root L, SSH
disabled/stopped/port 22 closed, 19/19 protected endpoints 403, default
domain URL, UI card inactive/no Developer nav; Tamper Test Inactive 3/3;
Fail-Closed Token Cases 4/4; Active Positive Test & Deactivation Hash
Removal 7/7; UI 4.6.12/Message Center/Core Smoke 11/11: Splash EN+DE 4.6.12
3 highlights link `v4.6.12`, Message Center 4.6.12, core smoke 7/7;
Functional Regression 9/9; Final Cleanup & Verification 8/8: final boot ID
`60f5994d-3be9-4197-9e06-677876d2e38d`, dpkg-list SHA `b124b18d…624f`,
`apt list --upgradable` empty, counts 16/18/8/19/14/7, Corefile
`4ed8ecaa…44f8` and `/etc/hosts` `5c2f3d2b…0616` byte-identical, modes
OFF/false/OFF, 0 failed units, 10 core services `NRestarts=0`, 0
App/Journal ERROR; defects none, harness-only expectation fixes
documented). **User decision: no new 4.6.12 VM/RPi images**; latest VM
image remains `4.6.4.20261224160745`, latest RPi image remains
`eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`; Pi is off/not on site
(no Pi verification); `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7,
`artifacts/SHA256SUMS` 4 lines and context `SHA256SUMS` 4/4 unchanged (no
4.6.12 image entries). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-hotfix/hagezi,release-apt,vm106-final,docs-final}/REPORT.md`
and `/var/lib/eblocker-vm/evidence/lists-release-cleanup/REPORT.md`.

**Final 4.6.11 release (historical; superseded by 4.6.12/4.6.13/4.6.14; no VM/RPi image built; packages released):**
eBlockerOS **4.6.11** (tag `v4.6.11`, annotated tag object
`494d79df…`, merge commit `204299e7…`; GitHub Release ID `504918617`,
title `eBlocker v4.6.11`, latest, 42 assets = 41 `.deb` + `SHA256SUMS`,
249,332,422 B, notes 29,099 B, Full Changelog `v4.6.10...v4.6.11`) was
published by `Release packages` run `52902391039` (`completed/success`,
Attempt 1, 2026-12-31T04:35:37Z–04:45:54Z, 10m17s, all 7 jobs green).
Canonical set `/var/lib/eblocker-vm/final-release-4.6.11/` 41/41 OK
(`SHA256SUMS` 4,690 B, SHA-256
`a51e27d38cb5385039fc262cb07992ef905cbe56795350d83834fe18ffe26113`):
app/UI/baseconfig/certificate-validator `4.6.11.20261231043649`, lists
`3.1.0~daily+20261231043748`, CoreDNS `0.9-12` (CoreDNS 1.15.0 / Go 1.27.5 /
go-redis 9.6.3; rebuilt same version with new hashes, `localzones`),
OpenSSH backport `1:10.7p2-1+deb12u0.eblocker1` (14 amd64/arm64 packages),
Squid/-common `7.8-1+eblocker4` and network-tools `2.4.5` unchanged,
29 backports versions-equal to 4.6.10. Contents: PR #58 Developer Mode and
license service (merge `2fbe6af4`): Go `tools/license-server`, container
`eblocker-license-server` on `10.0.17.83:18091`, standard license `FAMLFT`,
rotating 8-character developer key, Ed25519 device-bound token `0600` in
`0700` without expiry, Developer page tabs and fixed 100x30 Jetty WebSocket
web console with one-time ticket, allowlisted `developer_*` helpers via
`script_wrapper`, default SSH off/root locked/no host keys, deactivation/
factory-reset teardown; PR #60 license-domain follow-up (merge `3fd859b0`):
`GET /license/` → `302 /license/admin`, canonical external
`https://apt-eblocker.clawsucht.eu/license/`, LAN IP fallback only,
temporary `/etc/hosts` (`10.0.17.138 apt-eblocker.clawsucht.eu`) for
internal tests. Prep checks at release: Vitest 695/695 in 52 files,
typecheck/five SPAs, Maven 3172 icapserver tests (0 failures/errors, 7
skipped) + 86 certificate-validator + baseconfig 0, Go license-server
129 PASS lines/`go vet` PASS, CI release-assets 6/6, developer-scripts
24/24, security-hardening 9/9, CoreDNS 4/4, Squid 8/8, QUIC 6/6, helpers
8/8 + 8/8. APT sync state `v4.6.11`/`requested=v4.6.11` (42 assets, 41
packages): source/pool/canonical 41/41 byte-identical, 0 old entries, 24
stanzas/arch, **505 checks OK**, attempt 1 exit 0 in 19 s, gpgv/13
key/source files/`eblocker-apt.gpg` unchanged, external via `37.221.92.10`
HTTP 200 `verify=0` bytes identical, LAN/internal HTTP 200, simulation
24/24 with 234 newly installed. Final live verification on VM106 with
released packages: **72/72 PASS, 0 FAIL** (Upgrade & Baseline 4.6.11 17/17:
5 upgrades + 2 expected new `openssh-server`/`openssh-sftp-server`, 0
removals, `openssh-server` installed but SSH disabled/stopped/port 22
closed/root locked L; Default Posture & License Domain 8/8: inactive,
default domain URL, 19/19 protected endpoints 403, domain `/license/` 302 →
`/license/admin`, `healthz` 200, admin 200 system CA verify=0, `/etc/hosts`
`5c2f3d2b…0616` unchanged; Developer Mode 16/16: token `0600`/`0700`
Ed25519/device-bound reboot-persistent, root password/SSH key+drop-in/
console ticket/debug on-off, UI deactivation teardown 19/19 403; UI 4.6.11
11/11: Splash EN+DE 4.6.11 3 highlights link `v4.6.11`, Message Center
4.6.11, core smoke 7/7; Functional Regression 9/9: DNS UDP/TCP/5300,
localzones+cleanup, HTTP/HTTPS, QUIC/HTTP3, TLSF/Cert/ICAP, EICAR/download
gate, modes OFF/false/OFF; Final Cleanup 11/11: boot ID
`1f1c2e60-7f48-4ef8-991d-e4e30c7ff6c0`, dpkg hash `07375489…1f29`, `apt
list --upgradable` empty, counts 16/18/8/19/14/7, Corefile
`4ed8ecaa…44f8` and `/etc/hosts` byte-identical, developer dir empty, 0
failed units, 10 core services `NRestarts=0`, 0 App/Journal ERROR; 4
transient Squid journal ERROR during regression mode toggling,
non-blocking; defects none in 4.6.11 scope). **User decision continued: no
new 4.6.11 VM/RPi images are built**; latest VM image remains
`4.6.4.20261224160745`, latest RPi image remains
`eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`; Pi is off/not on site (no
Pi verification); `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7,
`artifacts/SHA256SUMS` 4 lines and context `SHA256SUMS` 4/4 unchanged (no
4.6.11 image entries). At 4.6.11 finalization main additionally carried the
merged 4.6.12 boot-time Developer-Mode guard (PR #62, merge `750bec2c`,
commit `3548c364`; now part of the 4.6.12 release above, VM106 final
63/63). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.

**Final 4.6.10 release (historical; published snapshot; no VM/RPi image built):** eBlockerOS **4.6.10**
(tag `v4.6.10`, annotated tag object `186880e9…`, merge commit
`89321ba0…`; `main` = `89321ba0`) was published as GitHub Release ID
`504233110` (`eBlocker v4.6.10`, latest, 42 assets = 41 `.deb` +
`SHA256SUMS`, 248,829,532 B, notes 5,900 B) by `Release packages` run
`52794273972` (`completed/success`, Attempt 1,
2026-12-30T16:42:07Z–16:53:33Z). Canonical set
`/var/lib/eblocker-vm/final-release-4.6.10/` 41/41 OK (`SHA256SUMS`
4,690 B, SHA-256
`9f7c4ebe659896a58ff47211c2f4f179598923fd65afed83d17e0ee42482959a`):
app/UI/baseconfig/certificate-validator `4.6.10.20261230164612`, lists
`3.1.0~daily+20261230164949`, `eblocker-coredns 0.9-12` (CoreDNS 1.15.0 /
Go 1.27.5 / go-redis 9.6.3; hardened unit and Unbound drop-in from 0.9-11,
clean rebuild 0.9-12), OpenSSH backport
`1:10.7p2-1+deb12u0.eblocker1` (14 amd64/arm64 packages, pinned
Debian-sid `openssh_10.7p2-1`), Squid/-common `7.8-1+eblocker4` and
network-tools `2.4.5` unchanged, 29 backports. Contents: PR #56 security
hardening (ICAP loopback `icapBindAddress=127.0.0.1`, systemd profiles
including NNP-neutral `icapserver`/`script_wrapper` exception,
`squid_reconfigure` systemd reload, Squid/Unbound version hiding, sysctl
hardening; fix round `11a81e2d`, VM106 retest 140/140), OpenSSH 10.7p2
(VM106 41/41, no sshd/port 22) and DNS over TCP/53 for clients
(`feat/dns-tcp-53-4610`, commits `d471cc9f`/`636c7869`/`aa645d9a`; VM106
dev 74/74 PASS, rollback 4.6.9 clean). Prep checks: UI 608/608 in 48
files, Maven 3028 icapserver (7 skipped) + 86 certificate-validator, Go
110 PASS/build/race/vet, CI security-hardening/OpenSSH/CoreDNS/Squid/QUIC
and APT/updater/shell/YAML/link checks. APT sync state `v4.6.10`/
`requested=v4.6.10` (42 assets, 41 packages): 41/41 byte-identical, 0 old
entries, **505 checks OK**, attempt 1 in 22 s, gpgv/keys/sources
unchanged, TLS/simulation green. Final live verification on VM106 with
released packages: **285/285 PASS, 0 FAIL** + 20/20 read-only final check
(8 version upgrades + 1 Squid same-version reinstall, 0 new/removed, 3
reboots, 0 failed units, 10 core services `NRestarts=0`, baseline
16/18/8/19/14/7, Corefile `0451fb70…fc9f` exact, 0 app/journal ERROR).
**User decision continued: no new 4.6.10 VM/RPi images are built**; latest
built VM image remains `eblocker-vm-4.6.4.20261224160745-amd64.qcow2`
(SHA-256 `dcb7f34840c473af71e6c76edaf6790dea7429700f94cd58c4d5df4234a065aa`),
latest RPi image remains `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`
(SHA-256 `2920f1a6c1965dd543aa23f4917a21be8a992b32767fcc4d4c79f74bf5463090`);
Pi is off/not on site (no Pi verification). `images/SHA256SUMS` (12
lines, 12/12), `rpi/SHA256SUMS` (7 lines, 7/7), `artifacts/SHA256SUMS`
(4 lines) and context `SHA256SUMS` (4/4) are unchanged; no 4.6.10 image
entries exist; product images/context files were read-only checked
(byte-identical before/after). Out of scope/follow-ups: Debian Bookworm
fixes (OpenSSL 2026-01-26, sudo/glibc/polkit), RPi kernel 6.12.25
separately, long-term `script_wrapper` helper split, CI timing flake
`tests/ci/test-squid-boot-race.sh` (PR #56 Attempt 1, rerun green, not
weakened), H4 explicit forward proxy 3128 pre-existing intercept behavior,
F2/F3 backup-import follow-ups, DNS over TCP/53 limits (dynamic IPv6 host
rules, `::1:53`, tun33/Tor/VPN views not live-tested, Tor DNSPort 9053
UDP-only, `/stats` scope). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.10/{prep,release-apt,vm106-final,docs-final}/REPORT.md`,
`/var/lib/eblocker-vm/evidence/security-hardening-4610/` and
`/var/lib/eblocker-vm/evidence/dns-tcp-feedback-4610/vm106-dev/REPORT.md`.

**Final 4.6.9 release (historical; superseded by final 4.6.10 release; no new VM/RPi image built):** eBlockerOS
**4.6.9** was published as release `v4.6.9` (annotated tag object
`3b0a461b41d2d6dfa26bf3dd583ec2b26420fb06` → merge commit
`8faeb36a115d472677273efdb96063d7ca20d82e`, parents `dd572fe5` +
`9147994a`; `main` = `8faeb36a`; Main Verify run `52702492857` success),
GitHub Release ID `503581064` (`eBlocker v4.6.9`, latest, 42 assets = 41
`.deb` + `SHA256SUMS`, total 248,211,496 B, notes 4,290 B), Release packages
run `52702502351` `completed/success` Attempt 1 (07:23:13Z–07:36:31Z).
Canonical set `/var/lib/eblocker-vm/final-release-4.6.9/` 41/41 OK
(`SHA256SUMS` 4,686 B, SHA-256 `a1bde57e…07c70`): app/UI/baseconfig/
certificate-validator `4.6.9.20261230072516`, lists
`3.1.0~daily+20261230072917`, CoreDNS `0.9-10` (CoreDNS 1.15.0 / Go 1.27.5
/ go-redis 9.6.3, `localzones` plugin), Squid/-common `7.8-1+eblocker4`,
network-tools `2.4.5`, 29 backports versions-equal. APT sync state
`tag=v4.6.9`/`requested_release=v4.6.9` (42 assets, 41 packages), source/
pool 41/41 byte-identical, 0 old entries, 24 stanzas per architecture,
**502 checks OK**, gpgv/keys 13/13 unchanged, LAN-CA/ZeroSSL 5/5 HTTP 200
`verify=0`, Docker simulation 24/24. Final VM106 live verification with the
released packages: **245/245 PASS** + 15/15 read-only final check (6
upgrades, 0 new/removed, 2 reboots 25.8/24.2 s, 0 failed units, 10 core
services `NRestarts=0`, Squid wait helper status=0, CoreDNS live binary =
release `626a69ee…8929` with `localzones` markers, QUIC UDP 3140, no sshd;
regression 191/191 incl. UI 118/118/E2E 22/22 and network 52/52; local DNS
zones 54/54 incl. UI 22/22, E2E 8/8, privacy 3/3, backup/reboot/F2/F3
14/14; baseline 16/18/8/19/14/7; Corefile `0451fb70…fc9f` exact; only new
optional `localDnsZones=[]`; only drift F3 user/profile ID renumbering).
Contents: PR #54 local DNS zones (backend, CoreDNS `localzones`, admin API,
Vue tab `#!/dns/localzones`, backup/validation), Dependabot #52 (Maven
Wrapper/`org.tukaani:xz` 1.13) and #53 (brotli 1.2.7), DE/EN release notes
(link `v4.6.9`). **User decision: no new 4.6.9 VM/RPi images are built**;
the latest built VM image remains `4.6.4.20261224160745` (current VM image,
retention 4.6.4/4.6.3/4.6.2/4.6.0 + legacy 4.2.0, `images/SHA256SUMS` 12
lines, 12/12 OK) and the latest built RPi image remains
`eblocker-rpi-4.6.8.20261225021754-arm64.img.xz` (retention 4.6.8 + 4.6.4/
4.6.3/4.6.2/4.6.0/4.5.2/4.2.0, `rpi/SHA256SUMS` 7 lines, 7/7 OK;
4.6.5–4.6.7 had no own images). `artifacts/SHA256SUMS` stays 4 lines (3 VM
4.6.4 + 1 RPi 4.6.8); the chat context folder remains VM 4.6.4 qcow2, VM
4.2.0 qcow2, RPi 4.6.8, RPi 4.2.0 and a 4/4 `SHA256SUMS`, read-only checked
and byte-identical before/after. Pi is off/not on site, so **no Pi live
verification**. Known platform-wide follow-ups (not 4.6.9 fixes): F2
(`includeKeys=true` SSL-context rebind/HTTP-response loss; async import
completes; `includeKeys=false` HTTP 200) and F3 (`UsersBackupProvider`/
`importDevices` side effects); CI timing flake
`tests/ci/test-squid-boot-race.sh` (Main Verify `52694464896` Attempt 1,
rerun success); transient CoreDNS Go test port conflict (`:50234`, rerun
PASS); Dependabot #71 (low, rescan pending, not dismissed) and #121 (medium,
`minimatch`, opened 2026-12-30, not dismissed); RPi kernel/manual update;
IPv6 E2E external; Windows-PC test manual; Squid template expansion; RPi
hardware boot B8 deferred; QUIC tunnel limits; npm 3 moderate dev
advisories; trademark/legal review. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.9/{prep,release-apt,vm106-final,docs-final}/REPORT.md`
and `/var/lib/eblocker-vm/evidence/local-dns-zones/`.

**Final 4.6.8 release (historical; superseded by 4.6.9 packages; no 4.6.8 VM image built – deferred by user):**
project version `4.6.8`; `eblocker-coredns 0.9-9` (unchanged version;
rebuilt package, CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3),
`eblocker-squid`/`-common 7.8-1+eblocker4` (unchanged),
`eblocker-network-tools 2.4.5` and the 29 backports unchanged. The release
`v4.6.8` (annotated tag object
`038d8a593943d21390bcff25b053cde9c670aceb` dereferencing to merge commit
`6fa2bc9f2ce6449804311a856a87987f3e57c856`) was published 2026-12-25T02:26:13Z
as GitHub Release ID `496842622` (42 assets, total 247,549,044 B,
`SHA256SUMS` `9a77a219…b6c9`, 4,684 B, 41/41 OK, latest, draft/prerelease
false); `Release packages` run `51707922564` success; canonical set
`/var/lib/eblocker-vm/final-release-4.6.8/` 41/41 OK; APT sync 41/41
byte-identical, **502 checks OK**. Contents: PR #49 Controlbar blocked-URL
display (readable/decoded/structured, nested `ddforward` up to two levels,
truncation >120 chars with full masked title, sensitive names/JWT/long
tokens/path tokens/credentials/fragments masked as `••••` before rendering,
raw tokens never in DOM/title/aria, no new i18n keys; UI 597 tests/47 files,
browser evidence) and PR #50 Squid `missing_content_type` ACL fix (unquoted
`rep_mime_type ^$`; quoted `"^$"` was treated as a file path/empty ACL so
no-Content-Type responses bypassed the Squid RESPMOD fallback; now blocked
in `STANDARD`/`STRICT`, `OFF` HTML-only, dynamic allow unchanged; Maven
2964 icapserver + 86 certvalidator; VM106 live before/after 32/32 in the
dedicated fix run and 31/31 in final verification); 4.6.7 content (PR #47
download gate + PR #48 Controlbar details), 4.6.6 (PR #46 WebSocket/
WebTransport handshake), 4.6.5 (PR #42–#45/#39/#40) and older contents
remain included. Live verification: VM106 **42/42 PASS** (5 upgrades, 2
reboots, Squid `NRestarts=0`, Controlbar 49/49, archive 57/57, QUIC download
12/12, QUIC live 14/14, smoke 6/6, Missing-CA 18/18, E2E 20/1/0, baseline
15/17/8/19/14/7); Pi 4 **304/304 PASS** + E2E 20/1/0 (5 upgrades, 2 reboots,
Controlbar live 35/35, Squid ACL 32/32, badge 6.34:1, Dark 14/14, status
filter 19/19, nav 42/42, baseline 13/15/8/14/19/7, hash `80906abc…a5e73`,
kernel `6.18.70-v8+` and root 235G unchanged). The **4.6.8 RPi image** was
built: `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz` (1,070,427,660 B,
SHA-256 `2920f1a6…63090`, raw SHA-256 `d90dd032…c4a5c`), offline/chroot
**556 OK, 0 FAIL** (4 script expectations corrected without weakening),
auto-expand loop test PASS, standard kernel `6.12.25+rpt-rpi-v8`/`-2712`, no
hardware boot.

**No 4.6.8 VM image was built.** On explicit user instruction ("Bitte
erstmal kein VM image build") the VM image build was stopped and deferred;
nothing was built for 4.6.8, `/var/lib/eblocker-vm/images/SHA256SUMS`
remains unchanged at **12 entries** (VM 4.6.4/4.6.3/4.6.2/4.6.0, 12/12 OK),
and no 4.6.8 VM entries exist in product manifests or
`artifacts/SHA256SUMS`. The current/latest built and verified VM image
therefore remains **`4.6.4.20261224160745`** (see §1 and §5 below).
4.6.8 VM-level features were verified live on VM106 (42/42) instead of a new
fresh-overlay run. Retention: VM 4.6.4 + 4.6.3 + 4.6.2 + 4.6.0 + legacy
4.2.0 (no 4.6.8 VM image); RPi 4.6.8 + 4.6.4 + 4.6.3 + 4.6.2 + 4.6.0 +
4.5.2 + 4.2.0 (`rpi/SHA256SUMS` 7 lines, 7/7 OK; 4.6.5/4.6.6/4.6.7 had no
own images). The context folder holds the 4.6.4 VM qcow2, legacy 4.2.0 VM
qcow2, 4.6.8 RPi image and legacy 4.2.0 RPi image with a 4-line
`SHA256SUMS` (4/4 OK); the old RPi 4.6.4 context copy was removed;
`Corefile`, `eblocker-monorepo/`, `status` and `trufflehog.*` untouched.
Open follow-ups: 4.6.8 VM image deferred by user; RPi kernel/base-OS
`dist-upgrade` manual; global IPv6 E2E and Windows-PC test external/manual;
Dependabot alert #71 rescan pending (`main` pins 9.7.3, not dismissed);
Squid template expansion stays in `icapserver`/`squid_reconfigure`; hardware
boot of new RPi image deferred (B8); QUIC tunnel/WebTransport limits
documented; trademark/legal review operator point; Splash-Outro donation
link remains. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.8/{prep,release-apt,vm106-final,rpi-final,rpi-image-final,controlbar-url-display,squid-missing-ct}/REPORT.md`
and `/var/lib/eblocker-vm/evidence/4.6.4/vm-image-final/REPORT.md`.

**4.6.8 preparation (historical; final release above):** project version
`4.6.8`; `eblocker-squid`/`-common 7.8-1+eblocker4`, `eblocker-coredns
0.9-9`, `eblocker-network-tools 2.4.5` and 29 backports unchanged; PR #49
Controlbar formatting/masking (UI 597/47) and PR #50 Squid ACL fix (Maven
2964+86, VM106 fix run 32/32); release notes link `v4.6.8`. That prep step
built no packages/images and changed no VM106/Pi; the final release, RPi
image and live verification followed above. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.8/prep/REPORT.md`.

**Final 4.6.7 release (historical, packages released; no 4.6.7 image):**
app/UI/baseconfig/certificate-validator `4.6.7.20261225003923` (`all`),
`eblocker-lists 3.1.0~daily+20261225004323`, `eblocker-coredns 0.9-9`
(rebuilt by the release workflow; CoreDNS 1.15.0 / Go 1.27.5 / go-redis
9.6.3), `eblocker-squid`/`-common 7.8-1+eblocker4`, `eblocker-network-tools
2.4.5` and the 29 backports. Release `v4.6.7` (annotated tag object
`64644975…` on merge `cc1e60f3`, GitHub Release ID `496773484`, 42 assets;
Release packages run `51695314761` `success`), APT sync 502 checks, 41/41
byte-identical, `SHA256SUMS` `9ab47e57…`. 4.6.7 contained PR #47
(`72599a33`, `01f01956`, download protection gate through Squid RESPMOD and
QUIC/HTTP3 parity) and PR #48 (`212e721c`; `440f9d2d`, `bf1dedcf`, Controlbar
blocked-request details); VM106 final passed 42/43 (the single FAIL was the
quoted `missing_content_type` ACL, fixed by PR #50 in 4.6.8; mandatory EICAR
cases and QUIC 12/12 passed), Pi 4 live passed 289/289 + E2E 20/1/0. No
4.6.7 VM or RPi image was built; the latest built images remain the 4.6.4
images. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.7/{prep,release-apt,vm106-final,rpi-final,download-gating,controlbar-details}/REPORT.md`.

**Final 4.6.6 release (historical, packages released; no 4.6.6 image):**
app/UI/baseconfig/certificate-validator `4.6.6.20261224231230` (`all`),
`eblocker-lists 3.1.0~daily+20261224231603`, `eblocker-coredns 0.9-9`
(rebuilt by the release workflow; CoreDNS 1.15.0 / Go 1.27.5 / go-redis
9.6.3), `eblocker-squid`/`-common 7.8-1+eblocker4`, `eblocker-network-tools
2.4.5` and the 29 backports. Release `v4.6.6` (annotated tag object
`7c60b09a…` on merge `d23a77b7`, GitHub Release ID `496713417`, 42 assets;
Release packages run `51684008394` `success`), APT sync 502 checks, 41/41
byte-identical, `SHA256SUMS` `391c960b…`. 4.6.6 contained PR #46
(`6bb07287`, `73cf2044`, WebSocket/WebTransport handshake through real
eBlocker ICAP fixed in icapserver + quic-proxy); PR #46 was verified via
JUnit 5/Go tests and a temporary VM106 live swap with baseline restored,
but no 4.6.6 VM or RPi image was built. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.6/{prep,release-apt,quic-ws-fix}/REPORT.md`.

**Final 4.6.5 release (historical, packages released; no 4.6.5 image):**
app/UI/baseconfig/certificate-validator `4.6.5.20261224213254` (`all`),
`eblocker-lists 3.1.0~daily+20261224213613`, `eblocker-coredns 0.9-9`
(rebuilt by the release workflow; CoreDNS 1.15.0 / Go 1.27.5 / go-redis
9.6.3), `eblocker-squid`/`-common 7.8-1+eblocker4`, `eblocker-network-tools
2.4.5` and the 29 backports. Release `v4.6.5` (tag on merge `1c568fda`,
GitHub Release ID `496638353`, 42 assets), APT sync 502 checks; VM106
**46/47** (the single FAIL was the live WebSocket tunnel closing after the
handshake, fixed by PR #46 in 4.6.6) and Pi 4 **267/267** + E2E 20/1/0. No
4.6.5 VM or RPi image was built. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.5/{prep,release-apt,vm106-final,rpi-final}/REPORT.md`.

**Final 4.6.4 release (historical, latest built image):** **`4.6.4.20261224160745`** (backend,
certificate validator, baseconfig, UI) with `eblocker-lists
3.1.0~daily+20261224161043`, `eblocker-coredns 0.9-9` (rebuilt by the
release workflow; CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3), Unbound
`1.26.3-0+deb12u0.eblocker1`, Tor `0.4.9.18-1+deb12u0.eblocker1`, OpenSSH
client/common `1:10.6p2-1+deb12u0.eblocker1` (sshd purged from the VM image),
`eblocker-squid`/`-common 7.8-1+eblocker3` and `eblocker-network-tools
2.4.5` from the signed multiarch APT repository. The image includes PR #38
build-script hardening/start races (VM harness SSH/cloud-init timeouts,
`ServerAlive*`, `dist-upgrade`, TMPDIR handling, build-only Squid
`policy-rc.d`, CA-conditioned QUIC verification; `eblocker-quic-proxy.path`;
Squid `--no-start`/postinst guard/placeholder config; RPi OpenSSH-10.6
`grep -qix` checks), PR #37 legacy cleanup (`docs/LEGACY.md`), the dependency
updates since 4.6.3 (#15–#23/#25/#27/#28/#34/#35), and all 4.6.3 contents
(toolbar badge contrast 6.34:1, RPi root auto-expand), 4.6.2 contents
(Shedowe Edition branding/disclaimer, rewritten About/Legal without donation
links, offline help 4 categories/15 topics), 4.6.1 fixes (Squid
`certvalidator` ordering/wait helper), 4.6.0 contents (PR #492 content
lists/element-hiding/picker, GitHub-CORS dynamic-`import()` fix, security
backports, Squid 7.8 FTP deny) and retained 4.5.x/4.4.x/4.3.x protections.
Fresh-overlay verification **PASS, 765/765 checks, 0 FAIL** (Run 2 canonical)
on a disposable qcow2 overlay (`vm464pre2-20261224`, 4096 MiB RAM, 2 vCPU,
QEMU user-mode networking, base port 26600, base image read-only): firstboot
21/21 pre + 20/20 post, guest-state **140/140** pre + **143/143**
post/final, **0 failed units**, 0 OOM, 408 packages,
`unbound-resolvconf` masked/inactive, kernel `6.1.0-59-cloud-amd64`, no
`sshd`; services incl. Unbound/TLS-forwarder/**eblocker-quic-proxy**/
**eblocker-quic-proxy.path**/arpread/arpwrite; lists `20261224161043`;
Squid 7.8 `7.8-1+eblocker3` with active `acl ipv4clients src ipv4` and UDP
`:3140`; CoreDNS 0.9-9 NXDOMAIN canaries; QUIC pre-SSL inactive/condition
skipped with 0 missing-CA lines, automatic start in 0.32 s after
`ssl-enable` via `PathChanged`; UI 4.6.4 Shedowe/About/Legal/HelpCenter
14/14, badge contrast 6.34:1, Splash/Message-Center, navigation 42/42,
Update UI; hardening 15/15 pre + 17/17 post/final, system suite 47/47,
UI 61/61 pre + 63/63 post, artifact 15/15, real reboot and persistence;
evidence `/var/lib/eblocker-vm/evidence/4.6.4/vm-image-final/REPORT.md`.
Run 1 hit a transparently archived slow Certvalidator first-start timeout
(`wait-for-certvalidator` 60 s, systemd auto-restart recovered, `NRestarts=1`;
post-reboot 0; Run 2 clean). The final VM image was built with the unchanged
repository script (`build/build-vm-image.sh.repo-unchanged`); only
`images/SHA256SUMS` needed a manual post-build retention merge (3 new lines +
9 restored lines, 12/12 OK). Release tag `v4.6.4` is on
`5cbb403aab61b44d3ce02fd26c7995643e10e49e` (annotated tag object
`c1badf71a7c58129cc1c4e9b16db003fd16e8d04`; `main` at `5cbb403a`); GitHub
Release ID `496343035` (42 assets = 41 `.deb` + `SHA256SUMS` 4,684 B SHA-256
`ce57a8f2…811f`, total 245,944,280 B, latest, `draft=false`,
`prerelease=false`, published 2026-12-24T16:18:40Z, notes set) was built and
published by the Actions-artifact `Release packages` run `51621167443`
(`completed/success`; see `artifacts/README.md` and
[docs/GITHUB_ACTIONS.md](GITHUB_ACTIONS.md)). The 41-package canonical set
`/var/lib/eblocker-vm/final-release-4.6.4/` passes 41/41; APT sync published
41/41 byte-identical packages, 553 checks OK, 0 old 4.6.3 entries, gpgv/TLS/
simulation PASS. VM 106 live **43/43 PASS** (`evidence/4.6.4/vm106-final/`);
Pi 4 live **258/258 PASS** + E2E 20/1/0 (`evidence/4.6.4/rpi-final/`; 2
reboots, baseline 13/15/8/14/19/7 incl. new real device Shedowe-WLP/User 169,
hash before==after `80906abc…a5e73`, kernel `6.18.70-v8+` and root 235G
unchanged); RPi image offline/chroot **500 OK/0 FAIL**, auto-expand loop test
PASS, no hardware boot (`evidence/4.6.4/rpi-image-final/`).

The superseded VM build `4.6.3.20261224050112` (qcow2
`6e0bcbd7…42bb`, VDI `166e5882…201b`, VMDK `70a306f9…33e6`),
`4.6.2.20261223222240` (qcow2 `d3544087…`, VDI `14078abf…`, VMDK
`888abdf9…`) and `4.6.0.20261223171545` (qcow2 `c2f150b2…`, VDI
`83ac84b7…`, VMDK `fb38ff3e…`) are retained in `/var/lib/eblocker-vm/images/`;
`images/SHA256SUMS` lists 12 entries (4.6.4 + 4.6.3 + 4.6.2 + 4.6.0, 12/12
OK). The legacy `4.2.0.20261221103325` VM images (`qcow2`/`vdi`/`vmdk`) and
context qcow2 copy are retained (not deleted; not listed in
`images/SHA256SUMS`). The older 4.5.2 VM images were removed after the 4.6.0
build. At the time of the 4.6.4 release the context folder held the 4.6.4 VM
qcow2, the retained 4.2.0 VM qcow2, the 4.6.4 RPi image and the retained
4.2.0 RPi image with a matching 4-line `SHA256SUMS` (`sha256sum -c` 4/4 OK);
the superseded context copies of the 4.6.3 VM qcow2 and RPi 4.6.3 image were
removed (`Corefile`, `eblocker-monorepo/`, `status` and `trufflehog.*`
untouched). The 4.6.8 context (historical; unchanged for 4.6.9) holds the 4.6.4 VM qcow2, legacy 4.2.0
VM qcow2, 4.6.8 RPi image and legacy 4.2.0 RPi image (see top block). RPi
images are documented separately in [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md);
product RPi retention before 4.6.8 was 4.6.4 + 4.6.3 + 4.6.2 + 4.6.0 + 4.5.2
+ 4.2.0 (`rpi/SHA256SUMS` 6 lines, 6/6 OK); with 4.6.8 it is 7 lines, 7/7
OK. Open points: RPi kernel `dist-upgrade`
remains disabled (`6.12.25` kept, manual follow-up), Squid template expansion
intentionally stays in `icapserver`, IPv6 end-to-end testing is external,
trademark/legal review is an operator point, the historical Splash-Outro
donation link remains, and one low-severity Dependabot alert (#71
`environment-simulator` go-redis) awaits GitHub's rescan (main already pins
9.7.3; not dismissed). This document describes the reproducible build
of the distributable eBlocker appliance VM image from the Debian 12
`genericcloud` base image and the local signed multiarch APT repository, the
resulting first-boot state, and the verification performed on VM 106, fresh
overlays and reference builds (see
[VM_LATEST_BUILD_VERIFICATION.md](VM_LATEST_BUILD_VERIFICATION.md)).

The persistent verification VM in [VM_VERIFICATION.md](VM_VERIFICATION.md)
remains a separate, non-distributable development environment (cloud-init
seed, SSH, 40 GiB overlay). The distributable image has no cloud-init, no SSH
server or host keys and no per-install secrets baked in.

## 1. Artifacts

Built by `tools/vm/build-vm-image.sh` into
`/var/lib/eblocker-vm/images/` (override with
`EBLOCKER_IMAGE_OUTPUT_DIR`). All three formats are standalone (no backing
file) with a 9 GiB virtual disk (`9663676416` bytes):

| File | Format | File size | SHA-256 |
| --- | --- | --- | --- |
| `eblocker-vm-4.6.4.20261224160745-amd64.qcow2` | qcow2, compressed (`-c`) | 1,427,724,800 B (1.33 GiB) | `dcb7f34840c473af71e6c76edaf6790dea7429700f94cd58c4d5df4234a065aa` |
| `eblocker-vm-4.6.4.20261224160745-amd64.vdi` | VDI (converted from qcow2) | 3,405,812,224 B (3.17 GiB) | `d92069b64280f1693f8942557b7defe74163ec4febade622561b2dc2784efc00` |
| `eblocker-vm-4.6.4.20261224160745-amd64.vmdk` | VMDK `streamOptimized`, compressed | 1,391,690,240 B (1.30 GiB) | `ec8e9087167c549edba864ca5a07c6ffb0d6c7685e3a31d5b0adfa26dc2e54d1` |

`/var/lib/eblocker-vm/images/SHA256SUMS` lists 12 files (4.6.4 + retained
4.6.3 + retained 4.6.2 + retained 4.6.0); `sha256sum -c SHA256SUMS` (12/12) and
`qemu-img check` pass for all formats. The qcow2 file is compressed (`1.33 GiB`
file size); VDI/VMDK are converted from the verified compressed qcow2. The
fresh overlay verification (**PASS 765/765, 0 FAIL**, Run 2 canonical: 21/21
first boot, 20/20 post-reboot, guest-state 140/140 pre and 143/143
post/final; hardening 15/15 pre + 17/17 post/final; 0 failed units, 0 OOM,
408 packages, `unbound-resolvconf` masked/inactive; services icapserver,
squid, certvalidator, eblocker-coredns, unbound, eblocker-tls-forwarder,
eblocker-quic-proxy, eblocker-quic-proxy.path, redis-server, arpread,
arpwrite; lists `20261224161043`; Squid 7.8 `7.8-1+eblocker3` listeners
3128/3130/3132 `macssl` with active `acl ipv4clients src ipv4` and QUIC UDP
`:3140`; CoreDNS 0.9-9; UI 4.6.4 with badge 6.34:1, About/Legal/HelpCenter
14/14, Splash/Message Center, navigation 42/42, Update UI; system suite 47/47,
UI 61/61 pre + 63/63 post, API smoke 23/23, real reboot and persistence;
evidence `/var/lib/eblocker-vm/evidence/4.6.4/vm-image-final/REPORT.md`) was
performed on final build `4.6.4.20261224160745`. The 4.6.3, 4.6.2 and 4.6.0 VM
images and the legacy 4.2.0 VM images are retained (hashes in
`artifacts/README.md`); the superseded 4.5.2 VM artifacts
(`4.5.2.20261223155000`) were removed after the 4.6.0 build. The context
folder holds the 4.6.4 VM qcow2 (no 4.6.8 VM image built), the retained 4.2.0
VM qcow2, the 4.6.8 RPi image, the retained 4.2.0 RPi image and a matching
4-line `SHA256SUMS`; the old RPi 4.6.4 context copy was removed (the RPi
4.6.4/4.6.3/4.6.2/4.6.0/4.5.2 images remain only under
`/var/lib/eblocker-vm/images/rpi/`). Raspberry Pi artifacts are maintained
separately (see [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md)); the product
directory keeps **RPi 4.6.8** plus retained 4.6.4/4.6.3/4.6.2/4.6.0/4.5.2/
4.2.0 (**7 lines**, 7/7 OK); 4.6.5, 4.6.6 and 4.6.7 had no own images. **No
4.6.8 VM image exists** (explicit user deferral); VM retention remains
4.6.4 + 4.6.3 + 4.6.2 + 4.6.0 (12 lines, 12/12 OK) plus legacy 4.2.0. The
base image (`debian-12-genericcloud-amd64.qcow2`, SHA-256
`bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`) and
`seed.iso` remain in `/var/lib/eblocker-vm/images/`. Earlier 4.5.x/4.4.x/
4.3.x VM builds were removed previously.

## 2. Build inputs and invocation

Run as root on a host with KVM (`/dev/kvm`), `qemu-system-x86_64`, `qemu-img`,
`qemu-nbd`, `cloud-localds`, `ssh`, `ssh-keygen`, `curl`, `ss`, the Debian 12
`genericcloud` base image, the local APT server running
(`eblocker-apt-server`, `127.0.0.1:18090`) with the signed multiarch APT
repository (24 stanzas per architecture index = 7 `all` + 17 arch-specific,
41 unique pool `.deb` files including `eblocker-lists` and the 29 security
backports), and the local APT LAN CA certificate.

**4.6.11 final release (historical; superseded by 4.6.12/4.6.13/4.6.14; no VM image built, packages released):**
app version `4.6.11` (`4.6.11.20261231043649`); `eblocker-coredns 0.9-12`
(CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3), OpenSSH backport
`1:10.7p2-1+deb12u0.eblocker1`, Squid/-common `7.8-1+eblocker4` and
network-tools `2.4.5` unchanged, 29 backports versions-equal to 4.6.10;
Developer Mode + license service (PR #58) and license-domain follow-up
(PR #60); DE/EN notes link `v4.6.11`; release `v4.6.11` (merge `204299e7`,
tag object `494d79df`, Release ID `504918617`, 42 assets, 41/41 OK, notes
29,099 B, APT 505 checks, attempt 1 in 19 s) was verified live on VM106
**72/72 PASS** (Upgrade & Baseline 17/17, Default Posture & License Domain
8/8, Developer Mode 16/16, UI 4.6.11 11/11, Functional Regression 9/9,
Final Cleanup 11/11; no rollback, VM106 remains on released 4.6.11);
**no new 4.6.11 VM/RPi images** (user decision), no Pi verification;
latest VM image remains 4.6.4, latest RPi 4.6.8; context/manifests
unchanged (no 4.6.11 entries). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.
Full details in the top block and `CHANGELOG.md`.

**4.6.10 final release (historical; no VM image built, packages released):**
app version `4.6.10` (`4.6.10.20261230164612`); `eblocker-coredns 0.9-12`
(CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3), OpenSSH backport
`1:10.7p2-1+deb12u0.eblocker1`, Squid/-common `7.8-1+eblocker4` and
network-tools `2.4.5` unchanged, 29 backports; PR #56 hardening + OpenSSH
10.7p2 + DNS over TCP/53; DE/EN notes link `v4.6.10`; release `v4.6.10`
(merge `89321ba0`, tag object `186880e9`, Release ID `504233110`, 42
assets, 41/41 OK, APT 505 checks, attempt 1 in 22 s) was verified live on
VM106 **285/285 PASS** + 20/20 read-only final check; **no new 4.6.10
VM/RPi images** (user decision), no Pi verification; latest VM image
remains 4.6.4, latest RPi 4.6.8; context/manifests unchanged (no 4.6.10
entries). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.10/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.
Full details in the top block and `CHANGELOG.md`.

**4.6.9 final release (historical; no VM image built, packages released):**
app version `4.6.9`; `eblocker-coredns 0.9-10` (CoreDNS 1.15.0 /
Go 1.27.5 / go-redis 9.6.3), `eblocker-squid`/`-common 7.8-1+eblocker4`,
network-tools `2.4.5` and the 29 backports unchanged; PR #54 local DNS zones
(CoreDNS plugin, backend/API/backup, UI `#!/dns/localzones`), Dependabot
#52/#53, DE/EN notes link `v4.6.9`. Final release `v4.6.9` (merge
`8faeb36a`, tag object `3b0a461b`, Release ID `503581064`, 42 assets,
41/41 OK, APT 502 checks) was verified live on VM106 **245/245 PASS** +
15/15 final check; **no new 4.6.9 VM/RPi images** (user decision): latest VM
image remains 4.6.4, latest RPi image 4.6.8; Pi was not verified (off/not
on site). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.9/{prep,release-apt,vm106-final,docs-final}/REPORT.md`
and `/var/lib/eblocker-vm/evidence/local-dns-zones/`.

**4.6.8 preparation (historical; final release above; no VM image built):**
app version `4.6.8`; `eblocker-coredns 0.9-9` (unchanged; go-redis 9.6.3;
CoreDNS 1.15.0 / Go 1.27.5), `eblocker-squid`/`eblocker-squid-common
7.8-1+eblocker4` (unchanged), network-tools `2.4.5` and the 29 backports;
PR #49 Controlbar blocked-URL rendering/masking (UI 597/47) and PR #50
Squid `missing_content_type` ACL unquoted `^$` (Maven 2964+86; VM106 live
fix run 32/32); DE/EN notes link `v4.6.8`. That prep step built no
packages/images, synced/published no APT and changed no VM106/Pi. The final
4.6.8 release, APT sync, RPi image (556/0) and live verification (VM106
42/42, Pi 304/304) followed above; **the 4.6.8 VM image build was deferred
by explicit user instruction** ("Bitte erstmal kein VM image build"), so the
current VM image remains 4.6.4. Retention: VM 4.6.4/4.6.3/4.6.2/4.6.0;
RPi 4.6.8/4.6.4/4.6.3/4.6.2/4.6.0/4.5.2/4.2.0. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.8/prep/REPORT.md`,
`/var/lib/eblocker-vm/evidence/4.6.8/release-apt/REPORT.md`,
`/var/lib/eblocker-vm/evidence/4.6.8/rpi-final/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.6.8/vm106-final/REPORT.md`.

**4.6.7 final release (historical; no 4.6.7 image built):** app version
`4.6.7`; `eblocker-coredns 0.9-9` (unchanged; go-redis 9.6.3; CoreDNS
1.15.0 / Go 1.27.5), `eblocker-squid`/`eblocker-squid-common
7.8-1+eblocker4`, network-tools `2.4.5` and the 29 backports. PR #47 fixed
download protection through Squid RESPMOD (static ACLs
`missing_content_type` — quoted `^$` in 4.6.7, fixed in 4.6.8 PR #50 —
`content_disposition_attachment`, `download_extension`, `download_response`;
dynamic gate only in `STANDARD`/`STRICT`; `text/plain` + content-type
aliases in `/etc/squid/mimetypes`; `squid.conf` rewritten on mode changes;
`OFF` HTML-only) and QUIC/HTTP3 RESPMOD parity. PR #48 added accessible
Controlbar Tracker/Ads domain rows with blocked URLs (UI-only). Release
`v4.6.7` (tag object `64644975…` on merge `cc1e60f3`, GitHub Release ID
`496773484`, 42 assets; Release packages run `51695314761` `success`),
app/UI/baseconfig/certificate-validator `4.6.7.20261225003923`, lists
`3.1.0~daily+20261225004323`, APT sync 502 checks, 41/41 byte-identical,
`SHA256SUMS` `9ab47e57…`; VM106 final 42/43 (single FAIL: quoted ACL, fixed
by PR #50 in 4.6.8), Pi live 289/289 + E2E 20/1/0; no 4.6.7 image built.
Evidence:
`/var/lib/eblocker-vm/evidence/4.6.7/{prep,release-apt,vm106-final,rpi-final,download-gating,controlbar-details}/REPORT.md`.

**4.6.6 preparation (historical; final release above):** app version
`4.6.6`; `eblocker-coredns 0.9-9` (unchanged; go-redis 9.6.3; CoreDNS
1.15.0 / Go 1.27.5), `eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker4`
(unchanged), network-tools `2.4.5` and the 29 backports; DE/EN 4.6.6
release notes/splash/message center link `v4.6.6`
(Full-Changelog `v4.6.5...v4.6.6`, handshake fix, no further changes);
4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included. PR #46 fixed the
WebSocket/WebTransport handshake through the real eBlocker ICAP. No
package build, 41-package set, image, APT sync/tag/release or VM106/Pi
change was performed by that prep step; the final 4.6.6 release followed
(see above). Evidence: `/var/lib/eblocker-vm/evidence/4.6.6/prep/REPORT.md`.

**4.6.5 preparation (historical; final release above):** app
version `4.6.5`; `eblocker-coredns 0.9-9` (unchanged; go-redis 9.6.3;
CoreDNS 1.15.0 / Go 1.27.5), `eblocker-squid`/`eblocker-squid-common
7.8-1+eblocker4` (first-boot timeout hardening; 4.6.4 wait-for-certvalidator
preserved), network-tools `2.4.5` and the 29 backports; DE/EN 4.6.5 release
notes/splash/message center link `v4.6.5`; 4.6.4/4.6.3/4.6.2/4.6.1 contents
remain included. No package build, 41-package set, image, APT sync/tag/
release or VM106/Pi change was performed by that prep step; the final
release followed (see above). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.5/prep/REPORT.md`.

**4.6.4 preparation (historical; final release above):** app
version `4.6.4`; `eblocker-coredns 0.9-9` (rebuilt with go-redis 9.6.3;
CoreDNS 1.15.0 / Go 1.27.5), `eblocker-squid`/`eblocker-squid-common
7.8-1+eblocker3` (fresh-install start guard; 4.6.1 wait-for-certvalidator
retained), network-tools `2.4.5` and the 29 Unbound/Tor/OpenSSH backports;
DE/EN 4.6.4 release notes/splash/message center link `v4.6.4`; 4.6.3
contents (toolbar badge contrast 6.34:1, RPi auto-expand) and 4.6.2/4.6.1
fixes remain included. PR #37 legacy cleanup and PR #38 build-hardening/
start-race changes are in the repository scripts/units (see §4/§6). That
prep step did not build packages or images, sync/publish APT, tag/release
or change VM106/Pi; the final release build ran via GitHub Actions and the
images were built afterwards (above). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.4/prep/REPORT.md`.

**4.6.3 final and preparation (historical):** the release tag `v4.6.3` (commit
`1631feed`, 42 release assets = 41 `.deb` + `SHA256SUMS`) was built via
GitHub Actions (`Release packages` run `51513654821`) and synced into the
signed APT repository; the final 4.6.3 VM image `4.6.3.20261224050112` was
built from `/var/lib/eblocker-vm/final-release-4.6.3/` (app version `4.6.3`:
toolbar edition badge contrast fix to WCAG AA 6.34:1, RPi auto-expand in RPi
images only, DE/EN release notes/splash/message center; 4.6.2 features and
4.6.1 fixes retained; `eblocker-coredns 0.9-8`, `eblocker-squid`/
`eblocker-squid-common 7.8-1+eblocker2`, network-tools 2.4.5 and the 29
Unbound/Tor/OpenSSH backports). The prep step itself did not build packages
or images (evidence `/var/lib/eblocker-vm/evidence/4.6.3/prep/REPORT.md`).

**4.6.2 preparation (historical):** app version `4.6.2` (Shedowe Edition
branding, rewritten About/Legal pages without donation links, sidebar donation
CTA removed and integrated offline help with 4 categories and 15 topics);
`eblocker-coredns` `0.9-8` and `eblocker-squid`/`eblocker-squid-common`
`7.8-1+eblocker2` unchanged; canonical local 41-package set under
`/var/lib/eblocker-vm/final-release-4.6.2/`; the prep step did not build a
4.6.2 VM image (the final 4.6.2 VM image and release followed separately; see
[VM_LATEST_BUILD_VERIFICATION.md](VM_LATEST_BUILD_VERIFICATION.md)).

**4.6.1 preparation (historical):** app version `4.6.1`;
`eblocker-coredns` `0.9-8` and `eblocker-squid`/`eblocker-squid-common`
`7.8-1+eblocker2` (unit waits for certvalidator port 7443 and restarts on
failure); canonical local 41-package set under
`/var/lib/eblocker-vm/final-release-4.6.1/`; the prep step did not build a
4.6.1 VM image (no 4.6.1 image files were produced; live VM106/Pi updates
were verified separately).

**4.6.0 package integration (historical):** with the 4.6.0 release/APT
integration the repository additionally carries the Debian Bookworm backports
(Unbound 1.26.3, Tor 0.4.9.18, OpenSSH 10.6p2) and Squid 7.8. The VM image
script installs from that repository and asserts the exact versions
`unbound`/`unbound-anchor`/`libunbound8 1.26.3-0+deb12u0.eblocker1`,
`tor`/`tor-geoipdb 0.4.9.18-1+deb12u0.eblocker1` and
`eblocker-squid`/`eblocker-squid-common` 7.8-1+eblocker1/2
(`EBLOCKER_EXPECTED_UNBOUND_VERSION`, `EBLOCKER_EXPECTED_TOR_VERSION`,
`EBLOCKER_EXPECTED_SQUID_VERSION` override them). OpenSSH is purged from the
finalized VM image and is not installed there (only client/common backports
remain installed). At the time of that prep step no 4.6.0 VM image had been
built yet; the former arm64 Squid 7.8 blocker was resolved (amd64 and arm64
packages built and verified, 122/122 tests each). The 4.6.0 VM image and
release followed later (see [VM_LATEST_BUILD_VERIFICATION.md](VM_LATEST_BUILD_VERIFICATION.md)).

```sh
cd <eblocker-monorepo>
EBLOCKER_EXPECTED_VERSION=4.6.4.20261224160745 \
TMPDIR=/var/lib/eblocker-vm/tmp \
EBLOCKER_BUILD_SERIAL_COPY=/var/lib/eblocker-vm/evidence/vm-image-build-serial.log \
  tools/vm/build-vm-image.sh > /var/lib/eblocker-vm/evidence/vm-image-build.log 2>&1
```

Note: the 4.4.1 release (`3082f6fd`) still had the stale `^4\.4\.0\.` guard
and was built with a temporary copy updated to `^4\.4\.1\.`. This is fixed in
4.5.0: `tools/vm/build-vm-image.sh` derives the accepted version pattern
from the project version in `eblocker-parent/pom.xml` (`^4\.6\.14\.[0-9]{14}$`
for 4.6.14; 4.6.13 used `^4\.6\.13\.[0-9]{14}$`; 4.6.12 used `^4\.6\.12\.[0-9]{14}$`; 4.6.11 used `^4\.6\.11\.[0-9]{14}$`; 4.6.10 used `^4\.6\.10\.[0-9]{14}$`; 4.6.9 used `^4\.6\.9\.[0-9]{14}$`; 4.6.8 used `^4\.6\.8\.[0-9]{14}$`; 4.6.7 used `^4\.6\.7\.[0-9]{14}$`; 4.6.6 used `^4\.6\.6\.[0-9]{14}$`; 4.6.5 used `^4\.6\.5\.[0-9]{14}$`; 4.6.4 used
`^4\.6\.4\.[0-9]{14}$`; 4.6.3 used `^4\.6\.3\.[0-9]{14}$`; 4.5.2 used
`^4\.5\.2\.[0-9]{14}$`) and reports the expected pattern on mismatch. The
final 4.6.3 image build (historical) used a temporary external copy of the
script (repo unchanged; attempts 1 and 2 failed in the test harness —
transient SSH keepalive drop and host `/tmp` full during VDI conversion —
attempt 3 succeeded with `ServerAliveCountMax=6` and `TMPDIR` on NVMe) with
the harness-only fixes now merged in PR #38. The **final 4.6.4 image build
used the unchanged repository script** (no temporary copy, no patch; PR #38
fixes included): cloud-init `status: done` wait, SSH
`ServerAliveInterval=5`/`ServerAliveCountMax=6` with `timeout 15` probes,
`apt-get -y dist-upgrade` for the OpenSSH backports, build-only `policy-rc.d`
returning `101` only for `squid.service` during fresh install, CA-conditioned
QUIC verification and offline checks for `eblocker-quic-proxy.path`/enable
symlinks/CA conditions/`Unit=`. Binaries/unit/enable symlink are checked on
the final disk; live listener verification after SSL enable ran in the
fresh-overlay guest. After the build, the repo script had rewritten
`images/SHA256SUMS` with only the 3 new lines; the 9 retained entries were
restored from `pre-images-SHA256SUMS.txt` and the 3 new 4.6.4 lines appended
(12 entries, 12/12 OK) without changing the script. Historical 4.6.3 patch:
`/var/lib/eblocker-vm/evidence/4.6.3/vm-image-final/build/vm-build-script-4.6.3-temp.patch`;
historical 4.5.2 patch:
`/var/lib/eblocker-vm/evidence/4.5.2/vm-image-final/build/vm-build-script-4.5.2-temp.patch`;
see §6 for the follow-up status.

The repository script includes the harness fixes directly, and the 4.6.4
fresh-overlay verification confirmed them end-to-end: cloud-init
`status: done` wait, SSH `ServerAliveInterval=5`/`ServerAliveCountMax=6`
with `timeout 15` probes (wall-clock bounded SSH boot/eth0 checks),
`apt-get -y dist-upgrade` for the OpenSSH backports, build-only
`policy-rc.d` returning `101` only for `squid.service` during dpkg install
(defense in depth on top of the package postinst deferring the fresh-install
Squid start), and no impossible pre-SSL QUIC listener/active check.
`eblocker-quic-proxy.service`/`.path` CA conditions and the Squid postinst
fresh-install guard are verified in the build and on the finalized disk (see
§3, §4 and §6).

Inputs and environment (see `--help`):

| Input / variable | Default | Purpose |
| --- | --- | --- |
| Base image (`EBLOCKER_BASE_IMAGE`) | `/var/lib/eblocker-vm/images/debian-12-genericcloud-amd64.qcow2` | Debian 12 genericcloud amd64 base (SHA-256 `bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`) |
| Build-time APT URL (`EBLOCKER_BUILD_APT_URL`) | `http://10.0.2.2:18090/eblocker` | Build-time repository inside QEMU slirp (configured with `tools/apt-server/configure-client.sh`); contains the 4 app packages, 4 external packages and `eblocker-lists` |
| Final APT URL (`EBLOCKER_FINAL_APT_URL`) | `https://10.0.17.138/eblocker` | Written to `/etc/apt/sources.list.d/eblocker-apt.list` (direct LAN IP, avoids DNS/hairpin via OPNsense) |
| Local APT CA (`EBLOCKER_APT_LAN_CA`) | `tools/vm/eblocker-apt-lan-ca.crt` | CA certificate (`CN=eBlocker APT LAN CA 10.0.17.138`) trusted in the image for the HTTPS reverse proxy at `10.0.17.138` |
| Expected version (`EBLOCKER_EXPECTED_VERSION`) | empty (accepts any coherent `<project-version>.<timestamp>` install from the configured APT repository; 4.7.0 preparation builds no package/image; published 4.6.14 hotfix build `4.6.14.20261231111111` (CoreDNS `0.9-13`); historical 4.6.13 build `4.6.13.20261231095159`; latest/current built VM image: `4.6.4.20261224160745`; no 4.6.8–4.6.14 or 4.7.0 VM image build – 4.6.8 deferred by user, 4.6.9–4.6.14 no new images by user decision, 4.7.0 preparation no new image/no user image decision requested) | Build fails on eblocker-icapserver version mismatch or non-`<project-version>.<timestamp>` format (the guard is derived dynamically from the project version; see the build note above) |
| Disk size (`EBLOCKER_VM_DISK_SIZE`) | `9G` | Virtual disk size (cloud-init grows the root partition on first build boot) |
| Serial copy (`EBLOCKER_BUILD_SERIAL_COPY`) | none | Optional host path for the build VM serial log |
| Keep lab (`EBLOCKER_KEEP_LAB`) | `0` | `1` keeps the temporary lab/temp directories for debugging |
| Temp directory (`TMPDIR`) | `/tmp` | Host staging directory for the NoCloud seed, SSH key and converted qcow2/VDI/VMDK files; needs about 6 GiB free during conversion (the script logs it and warns below that threshold) |

The script creates a temporary disposable qcow2 overlay, temporary NoCloud
seed and temporary SSH key under a `mktemp` directory. The conversion
temporary directory uses `${TMPDIR:-/tmp}` and needs about 6 GB free (qcow2 +
VDI + VMDK); if `/tmp` is a small tmpfs, point `TMPDIR` to a directory on the
image disk (for example `TMPDIR=/var/lib/eblocker-vm/tmp`). The script logs
the staging directory and prints a warning when the filesystem has less than
~6 GiB free, so a full host `/tmp` is flagged at startup rather than failing
during VDI conversion. The trap removes the lab directory, overlay, seed and key on exit;
no seed or SSH key exists in the final image.

## 3. Build flow

1. **Base preparation and early reboot.** The temporary cloud-init seed boots
   the overlay; the script waits for SSH with 15 s wall-clock probes
   (`ServerAliveInterval=5`/`ServerAliveCountMax=6` for long-lived sessions),
   then waits until `cloud-init status` reports `status: done` (cloud-init
   restarts sshd while applying its modules) before opening the preparation
   session. `growpart`/`resize2fs` grow the root filesystem. The build
   installs `ifupdown`, `ca-certificates`, `curl`, `gnupg`,
   `qemu-guest-agent`, `cron` and `logrotate`, writes GRUB
   `net.ifnames=0 biosdevname=0 console=tty0 console=ttyS0,115200 ...` and
   serial console settings, configures ifupdown DHCP on `eth0`, purges
   `cloud-init`, `cloud-initramfs-growroot` and `netplan.io` (and their
   networkd/resolved remnants), then reboots. The reboot is required so
   `eth0` exists before `eblocker-baseconfig` postinst runs and no cloud-init
   `.link` rule renames it to `ens2`.
2. **Build-time resolver and package install.** A build-only
   `/etc/resolv.conf` (`nameserver 8.8.8.8`) is written inside the disposable
   build VM because the QEMU slirp DNS `10.0.2.3` timed out in this lab
   environment; the final image uses `nameserver 127.0.0.1` (eBlocker CoreDNS).
   The local APT client is configured and the build installs the 9 eBlocker
   packages for amd64 (`eblocker-baseconfig`, `eblocker-icapserver`,
   `eblocker-ui`, `eblocker-certificate-validator`, `eblocker-squid`,
   `eblocker-squid-common`, `eblocker-coredns`, `eblocker-network-tools`,
   `eblocker-lists`; the shared APT pool also serves the arm64 native variants)
   plus `qemu-guest-agent`. During `apt-get install` a build-only
   `/usr/sbin/policy-rc.d` returns `101` only for `squid.service` (defense in
   depth; `eblocker-squid.postinst` itself now defers the fresh-install start),
   is removed right after installation, then `systemctl daemon-reload` and
   `systemctl start squid` are run. The build verifies the TLS-forwarder
   listener/active state and the QUIC proxy binaries, service/path units,
   CA-condition lines and enable symlinks; pre-SSL `eblocker-quic-proxy`
   remains cleanly skipped instead of restart-looping. The
   `eblocker-lists` postinst copies `lists-source/*.txt_src` to
   `/opt/eblocker-icap/conf/easylist/*.txt` and sets Redis `lists-version`
   (verified as 14-digit timestamp); the build script additionally verifies
   `/opt/eblocker-lists/lists` (appModules, search engines, parental-control
   metadata, malware lists, intermediate CAs, 28 squidblacklist filter/bloom
   files), `scriptlets` and creates the empty
   `/opt/eblocker-lists/news/daily-news.json` placeholder.
3. **Final configuration.** Copies the local APT LAN CA to
   `/usr/local/share/ca-certificates/eblocker-apt-lan-ca.crt`, runs
   `update-ca-certificates`, writes the final HTTPS APT source
   `deb [signed-by=/etc/apt/keyrings/eblocker-apt.gpg] https://10.0.17.138/eblocker stable main`
   with key fingerprint `28196AD226A85F18512B06D26C9CD2931A932182`, sets
   `/etc/hostname` (`eblocker-vm`), `/etc/hosts` (no APT hostname override),
   `/etc/network/interfaces` (lo + eth0 DHCP), GRUB device naming/serial
   console, versioned `/etc/issue` (agetty expands `\4{eth0}` to the DHCP IP),
   and rejects lab addresses (`10.0.2.2`, `10.0.17.83`) in `/etc/apt`,
   `/etc/hosts`, `/etc/network`, `/etc/issue`. It runs `apt-get update`
   against `https://10.0.17.138/eblocker` inside the build VM (TLS verified
   with the local CA), calls `apt-cache policy eblocker-ui`, applies pending
   Debian base/security upgrades with `apt-get -y dist-upgrade` (so the
   OpenSSH backports are not held back; `libexpat1 2.5.0-1+deb12u6`), verifies
   no package remains pending, and purges cloud-init/netplan again.
4. **Finalization, factory reset and poweroff.** A guest script first stops
   the `eblocker-quic-proxy.path` CA watcher and then `icapserver`,
   `certvalidator`, `eblocker-tls-forwarder` and `eblocker-quic-proxy`, and
   waits for them to become inactive (prevents a still-starting `icapserver`
   from recreating `jwt-signing.key` after cleanup, the QUIC proxy from
   recreating state, and the path watcher from reporting an active trigger),
   then removes
   `keystore-secrets.properties`,
   `jwt-signing.key`, `ssl/*`, `mobile/*`,
   creates and enables `eblocker-firstboot-keystore.service` (see §4),
   re-enables `eblocker-quic-proxy.service` and `eblocker-quic-proxy.path`,
   creates and enables `eblocker-lists-version.service` + helper
   `/opt/eblocker-icap/scripts/sync-lists-version` (restores Redis
   `lists-version` from the installed `eblocker-lists` package on every boot),
   disables `isc-dhcp-server`, writes `/etc/default/unbound` with
   `RESOLVCONF=false`, disables the Debian `unbound-resolvconf.service` helper
   (and its `unbound.service.wants` symlink) so it cannot fail on first boot
   against the systemd-resolved `/sbin/resolvconf` compatibility symlink
   (CoreDNS 0.9-9 postinst additionally masks the unit and writes
   `/etc/default/unbound`),
   keeps `openssh-server`/`openssh-sftp-server` installed but disables and
   stops `ssh.service`/`ssh.socket`, asserts no listener on port 22, removes
   `/etc/ssh/ssh_host_*` host keys (generated per device on first enable) and
   cloud-init/developer sshd drop-ins, removes `/root/.ssh` and
   `/home/eblocker`, deletes the `eblocker` build user, locks root, switches
   to ifupdown + `nameserver 127.0.0.1`, truncates
   `/etc/machine-id`, clears history, `/tmp`, APT caches and logs, then
   executes `/opt/eblocker-icap/scripts/factory_reset`, which finishes with
   poweroff. The serial log must contain the factory-reset start and completion
   markers.
5. **Offline cleanup of residual shutdown state.** After the VM is powered
   off, the script attaches the finalized overlay with `qemu-nbd`, mounts the
   root partition read-write, and removes files recreated by journald/dhclient
   during shutdown (`/var/log/journal/*`, `/root/.gnupg`,
   `/var/lib/dhcp/dhclient.eth0.leases`). It asserts `/var/log` has no files,
   keystore secrets are absent, `/etc/machine-id` is 0 bytes, list data
   (`easylist.txt`, `parentalcontrol-filter.json`, `malware-urls.json`,
   `news/daily-news.json`), the TLS-forwarder and QUIC-proxy
   dispatchers/binaries/units (service and path unit, CA `ConditionPathExists`
   lines, both enable symlinks), the Unbound DNSSEC config/enabled service and
   `/etc/default/unbound` with `RESOLVCONF=false` (and no
   `unbound-resolvconf.service` enablement) and the local APT CA are present;
   it also asserts `openssh-server` is installed, no SSH enable symlinks,
   host keys or developer artifacts exist, and root is locked in
   `/etc/shadow`.
6. **Conversion and checksums.** Converts the finalized disk to compressed
   qcow2, VDI and `streamOptimized` VMDK under the `TMPDIR` staging directory
   (about 6 GiB free; script logs it and warns below the threshold), runs
   `qemu-img info`/`qemu-img check` on each (qcow2/VDI/VMDK check exit 0),
   atomically moves them to the output directory and writes `SHA256SUMS`.

## 4. First-boot and runtime state

The shipped image is a fresh, factory-reset appliance with no per-install
secrets:

* **First-boot keystore initialization.** No
  `/opt/eblocker-icap/keys/keystore-secrets.properties`,
  `jwt-signing.key`, `systemkey.properties`, `license.*`,
  `ssl/registration-truststore.jks` or `registration.properties` exist in the
  image. Enabled unit
  `/etc/systemd/system/eblocker-firstboot-keystore.service` has
  `ConditionPathExists=!/opt/eblocker-icap/keys/keystore-secrets.properties`,
  `After=local-fs.target`, `Before=icapserver.service certvalidator.service`
  and `ExecStart=/opt/eblocker-icap/scripts/migrate-keystore-secrets`. On the
  first boot it generates random per-install keystore secrets and the rekeyed
  `registration-truststore.jks` (modes `0640 icapd:proxy`), then icapserver
  generates `jwt-signing.key` (`0600`), `systemkey.properties` and
  `registration.properties`. Subsequent boots skip the unit because the
  secrets file exists; a user factory reset preserves both files
  (`clear-ssl-keystores` keeps `registration-truststore.jks`).
* **QUIC proxy CA start condition.** On a fresh image without SSL/CA the
  enabled `eblocker-quic-proxy.service` has
  `ConditionPathExists=/opt/eblocker-icap/keys/ssl/eblocker.cert` and
  `.../eblocker.key`, so it is skipped cleanly (inactive/condition, no restart
  loop, no `Missing-CA` journal flood, no UDP `:3140` listener) instead of
  crashing repeatedly. The enabled `eblocker-quic-proxy.path` watches both
  files with `PathChanged=` and activates the service when SSL/CA setup
  creates/writes them (for example `ssl-enable`), so no manual restart is
  needed; the proxy also reloads changed CA files itself. After a reboot with
  the persisted CA the service starts directly via its enable symlink, and
  stopping the service manually is not overridden while the CA files are
  unchanged.
* **Squid first start and config.** `eblocker-squid.postinst` is built with
  `dh_installsystemd --no-start`: during `configure` it only runs
  `deb-systemd-invoke restart squid.service` if
  `/opt/eblocker-icap/keys/keystore-secrets.properties` already exists (so
  upgrades behave as before). On fresh installs it seeds `/etc/squid/squid.conf`
  with the minimal `http_port 3128` placeholder (same as `factory_reset`)
  and leaves the start to `icapserver`, which is configured afterwards,
  creates the keystore secrets, restarts `certvalidator`, generates the full
  `/opt/eblocker-icap/network/squid-eblocker.conf` plus ACL files and applies
  them via `squid_reconfigure`; this removes the dpkg fresh-install deadlock
  (`wait-for-certvalidator` vs. keystore secrets) while keeping the 4.6.1
  `Requires=`/`After=certvalidator`, `wait-for-certvalidator` readiness probe
  and `Restart=on-failure` intact. Expanding the full eBlocker Squid template
  in `eblocker-squid.postinst` is not safe: `squid.static`,
  `squid.ssl.template`, `squid.no_ssl.exclusive`, `squid.ssl.exclusive` and
  the dynamic ACL/SSL state are owned by `eblocker-icapserver`, which is
  installed/configured after `eblocker-squid` on fresh installs, so the
  template expansion remains in `icapserver`/`squid_reconfigure`; the
  postinst only provides the minimal valid placeholder before any first start.
  On the shipped image `factory_reset` writes the same placeholder.
* **Lists and automatic updates.** The image contains `eblocker-lists`
  `3.1.0~daily+20261224161043` with current public lists: EasyList
  (`easylist.txt`, `easylistgermany.txt`), EasyPrivacy, EasyList Cookie,
  DuckDuckGo Tracker Radar (`ddgtr.txt`), uBlock Origin filters
  (`ubofilters.txt`), eBlocker CSV rules (`eblocker-filter.txt`,
  `tracking-redirect.txt`), parental-control domain lists (28
  `.filter`/`.bloom` files + `parentalcontrol-filter.json`, 14 metadata
  entries after removing BPjM), malware URLs + IP lists, intermediate CAs,
  scriptlets, app modules and search engines. The former API-key lists
  (BPjM, MalwarePatrol, URLhaus) are removed; free public pattern lists
  (AdGuard Base/German/Annoyances, uBlock Origin Badware/Privacy, HaGeZi Multi
  PRO and TIF Mini eBlocker-ready adblock lists) and free
  DNS/malware/phishing/scam/adult/gambling/piracy lists (HaGeZi Multi PRO in
  ads/trackers plus NSFW, gambling mini, anti-piracy, TIF Mini; Phishing Army,
  BlocklistProject, Spam404, Disconnect.me, public PhishTank, OpenPhish,
  Threat-Intel) replace them.
  `eblocker-lists-version.service` writes the package timestamp to Redis
  `lists-version` on every boot (needed because factory reset clears Redis;
  on first boot this yields `20261224161043`), so the UI shows e.g.
  `Blocker Lists Version 2026-12-24-16-10-43` and the outdated warning works.
  Automatic updates: `eblocker-updater` runs the appliance `apt-get update &&
  dist-upgrade` in the configured daily window (default 02:30-04:30) and
  installs a newer `eblocker-lists` package from
  `https://10.0.17.138/eblocker`; the helper
  `tools/apt-server/refresh-eblocker-lists.sh` rebuilds and republishes that
  package daily (cron `/etc/cron.d/eblocker-lists-refresh` at 01:30 on the
  APT host). icapserver reloads changed list resources through its periodic
  `FilterManager` (30 min), `MalwareFilterService` (15 min) and watched
  parental-control metadata/content filters.
* **CoreDNS 0.9-9, secure DNS and TLS forwarder.** New 4.6.4 images ship
  `eblocker-coredns 0.9-9` (rebuilt with go-redis 9.6.3; CoreDNS 1.15.0 /
  Go 1.27.5; the 4.6.3 image shipped 0.9-8) with `/etc/unbound/unbound.conf.d/eblocker-dnssec.conf`
  (validator on `127.0.0.1@5354`, upstream CoreDNS loopback `127.0.0.1@5355`,
  `val-permissive-mode: no`), `unbound`/`unbound-anchor`/`dns-root-data`
  installed, `unbound.service` enabled/active and the root trust anchor in
  `/var/lib/unbound/root.key`. `eblocker-coredns 0.9-9` masks Debian's `unbound-resolvconf.service` helper
  and writes `RESOLVCONF=false` in `/etc/default/unbound`; the VM build
  finalization also disables/verifies it offline (`unbound-resolvconf` is
  masked/inactive, `Result=success`, no failed unit) because eBlocker manages
  `/etc/resolv.conf` itself. The static Go
  `eblocker-tls-forwarder` dispatcher plus `-amd64`/`-arm64` binaries are
  installed; `eblocker-tls-forwarder.service` runs as `icapd`, ordered
  `Before=squid.service`, listening only on `127.0.0.1:3129` with
  `-fingerprint chrome`, `GOMEMLIMIT=128MiB`, `MemoryHigh=192M`,
  `MemoryMax=256M`. The packaged `configuration.properties` defaults are
  `tls.forwarder.enabled = true` and
  `tls.forwarder.url = http://127.0.0.1:3129/`. The static Go
  `eblocker-quic-proxy` dispatcher plus `-amd64`/`-arm64` binaries and the
  hardened `eblocker-quic-proxy.service` are installed/enabled (ordered
  `After=icapserver.service`, `User/Group=icapd`, `ExecStart` with
  `-listen :3140 -icap 127.0.0.1:1344 -ca-cert …/eblocker.cert -ca-key
  …/eblocker.key`, `GOMEMLIMIT=128MiB`, `MemoryHigh=192M`,
  `MemoryMax=256M`, `ProtectSystem=strict`); `configuration.properties`
  contains `quic.proxy.port = 3140` and `proxyHTTPSMacPort = 3132`. The
  packaged Squid template and generated `squid.conf` contain
  `https_port 3130` and `https_port 3132 … name=macssl` with `acl macsslport
  myportname macssl`, active `acl ipv4clients src ipv4` (no active
  `acl ipv4clients src 0.0.0.0/0` rule), `ssl_bump splice macsslport
  ipv4clients` and `ssl_bump splice !sslclients !macsslport`; Squid listens
  on 3128/3130/3132 and `squid -k parse` exits 0.
* **Automatic device names from DHCP host names (4.3.2).** `arp_read`
  (`eblocker-network-tools 2.4.5`) parses DHCP option 12 client host names
  (with option-overload handling and bounds checks) and publishes them
  hex-encoded as a third token on `dhcp:in`; the backend validates/sanitizes
  the host name (UTF-8, control characters removed, whitespace collapsed, max
  64 characters), caches names for devices that do not exist yet
  (`PendingDeviceNames`), and names new devices like their DHCP host name,
  making duplicates unique with `(2)`, `(3)`, ... suffixes. Existing devices
  with automatically generated names (`Device (No. N)`, `Gerät (No. N)` or
  `<vendor> (No. N)`) are renamed; manual names and existing DHCP names stay
  protected. `Device.nameSource` (`DEFAULT`/`DHCP`/`MANUAL`) is persisted and
  handled by device creation, controller updates and backup/restore.
* **HTTPS Shield (4.4.0).** Global settings in Redis with additive
  backup/restore: `HttpsShieldMode` (`https_shield_mode`, default `OFF`,
  values `OFF`/`STANDARD`/`STRICT`), experimental media ad blocking
  (`https_shield_media_adblock_enabled`, default `false`) and
  `HttpsShieldDownloadProtectionMode`
  (`https_shield_download_protection_mode`, default `OFF`/`STANDARD`/`STRICT`).
  Admin APIs under `/api/adminconsole/https-shield/{content-blocker,
  media-adblock,download-protection}` return HTTP 400 for invalid input.
  `STANDARD` blocks third-party scripts and removes fingerprinting headers
  (`Sec-CH-UA*`, `Device-Memory`, `Downlink`, `ECT`, `RTT`, `Save-Data`,
  `Viewport-Width`, `Width`); `STRICT` also blocks third-party
  frames/XHR/fetch and strips third-party `Cookie`/`Set-Cookie`, leaving
  top-level document navigation and first-party cookies intact. Media
  ad-blocking (best effort) blocks known YouTube/Twitch ad/telemetry
  endpoints, cleans YouTube player ad fields and rewrites marked Twitch HLS
  stitched-ad playlists. Download/content protection blocks EICAR markers,
  PE/ELF/Mach-O magic, PowerShell encoded commands, dangerous double
  extensions and optional ClamAV `INFECTED` results in `STANDARD`; `STRICT`
  adds risky extensions/content types and cross-domain password forms
  (8 MiB content-scan limit, only HTTP 200; ClamAV optional/unavailable by
  default). UI `#!/https/shield` shows three feature cards. Requires HTTPS
  support and the eBlocker certificate; shipped defaults are
  `OFF/false/OFF`. Splash/Message-Center 4.6.4 (DE/EN) with the 4.6.4
  highlights (PR #38 build hardening/start races, CoreDNS 0.9-9/Squid
  7.8-1+eblocker3 and dependency updates, PR #37 legacy cleanup, retained
  4.6.3 contents and 4.6.2/4.6.1 fixes) and the `v4.6.4` release link
  supersede the older 4.6.3/4.6.2/4.6.1/4.5.x/4.4.x texts.
* **4.4.1 content-blocker, AutoTrustApp and download-protection fixes.**
  `HttpsShieldRequestProcessor`/`HttpsShieldSupport` allow only exact
  `k.twitchcdn.net` `/<uuid>/<uuid>/(p.js|ips.js|mfc|fp|tl)` auth requests
  in the `m.twitch.tv`/`passport.twitch.tv` auth context (full login/signup
  path or origin-only `/` Referer without query, matching optional `Origin`,
  kind/path pairing); all other hosts/paths/kinds/origins fail closed and
  header/cookie rules are unchanged. `FailedConnection` carries up to 32
  `occurrences` with backward-compatible fallback, `SquidWarningService`
  appends polled entries and `AutoTrustAppService` counts repeated
  `CONNECTION_RESET`/`SSL_ERROR_SYSCALL` entries individually with
  `Occurrence(instant, duplicateIndex)` tokens while preserving thresholds,
  guards, purge and single-reset pending behavior. Rendered HTML responses
  (HTML Content-Type, no `Content-Disposition: attachment`) are excluded from
  the EICAR scan while HTML attachments/non-HTML remain scanned;
  `ForwardDecisionProcessor` sets `Decision.PASS` and continues on `PASS` so
  the one-time approval is honored in the HTTPS bumped response path
  (separate RESP MOD fallback transactions remain a documented limit).
* **4.5.0 QUIC/HTTP3-MITM, MAC-IPv6/Squid `macssl`, ZIP/VirusTotal and Twitch
  fix.** `eblocker-quic-proxy` terminates HTTP/3 on UDP `:3140` with dynamic
  SNI-bound eBlocker-CA leaf certificates, sends REQMOD/RESPMOD to ICAP
  `127.0.0.1:1344` with `X-Client-IP`, and falls back to upstream only on
  ICAP 204 (errors fail closed with 502); IPv4/IPv6 firewall NAT redirects
  UDP/443 of SSL devices to `:3140` (no FORWARD UDP/443 reject). IPv6
  firewall rules are MAC-based before per-IP rules (TCP/443→Squid `3132
  macssl`, UDP/443→`3140`), with INPUT-3132 MAC accept/default reject.
  `HttpsShieldZipScanner` recursively inspects ZIP archives in memory
  (EICAR/PE/ELF/Mach-O/PowerShell/optional ClamAV, limits 512 entries, depth
  3, 8 MiB, 100:1 ratio; STANDARD fail-open, STRICT blocks corrupt/encrypted/
  oversized and dangerous extensions). `HttpsShieldVirusTotalScanner`
  optionally queries VirusTotal API v3 by SHA-256 only (key property/env or
  default key file `/opt/eblocker-icap/keys/virustotal.key`, `0600`;
  disabled/absent by default in the image; cache/rate limit/fail-open; only
  `malicious > 0` blocks; no upload). `AbstractTransaction` returns a 200
  1-pixel-SVG dummy response instead of 307 `about:blank` for blocked
  requests without `Sec-Fetch-Dest`/`X-Requested-With` (Twitch native/legacy
  fix), while browser requests with fetch metadata keep the previous
  responses. On a fresh image without SSL/CA the QUIC proxy retries (62
  restarts / 63 Missing-CA journal lines in 4.6.3, 0 failed units) until
  SSL is enabled/restarted; after reboot with persisted CA it starts
  without restarts (`NRestarts=0`, UDP `:3140`).
* **4.5.2 Statusfilter, Dark Mode and GitHub-CORS.** The Personal Device
  Firewall card filters recorded domains by All/Allowed/Partially blocked/
  Blocked using the icon/legend status derivation, computes facet counters
  over all domains, combines status with search (AND), shows a localized
  empty state, keeps selection across filters/search with an `aria-live`
  summary, and applies bulk allow/block to all selected domains. The shared
  `ThemeSwitcher` (Light/Dark/System, default System) persists via host-wide
  `eblocker-theme` cookie + localStorage fallback, syncs across ports/focus,
  and `/theme-init.js` sets `data-theme`/`data-theme-preference`/
  `color-scheme` before first paint in all five SPAs; shared tokens cover
  dark cards/forms/tables/dialogs/charts/status and the device-firewall
  filters. `HttpsShieldSupport` maps GitHub page domains to exact
  `github.githubassets.com` and allows only HTTPS script requests with valid
  GitHub Referer/Origin, failing closed otherwise; the dynamic `import()`
  limitation of 4.5.2 was fixed in 4.6.0 (see the 4.6.0 bullet above; 42
  top-level + 14 dynamic chunks load with 0 CORS errors on VM 106 4.6.4
  and Pi 4).
* **4.6.8 Controlbar blocked-URL formatting/masking and Squid
  `missing_content_type` ACL fix (PR #49, PR #50).** The Controlbar formats
  blocked requests readably/decoded/structured (nested `ddforward` up to two
  levels, values over 120 characters shortened with full masked title) and
  masks sensitive parameter names, JWT-like values, long hex/Base64 tokens,
  path tokens, credentials and fragments as `••••` before rendering so raw
  tokens never reach DOM/title/aria (UI-only, no new i18n keys; **47 UI test
  files / 597 tests**, typecheck, five SPAs, browser evidence Light/EN,
  Dark/DE, Ads, no token leak, 0 errors). `squid.static` now uses the
  unquoted `acl missing_content_type rep_mime_type ^$`; the quoted `"^$"` was
  interpreted by Squid 7.8 as a file path/empty ACL, letting no-Content-Type
  responses bypass the download gate on the Squid RESPMOD fallback.
  `download_response any-of`/dynamic allow stay unchanged (`STANDARD`/
  `STRICT` only, `OFF` HTML-only); JUnit
  `SquidStaticConfigTest`/`SquidConfigControllerTest`, Maven **2964
  icapserver tests (7 skipped) + 86 certvalidator**, and VM106 live
  before/after **32/32 checks** (28 requests: `/no-ct/eicar`,
  `/no-ct/eicar.bin`, `/no-ct/eicar.com`, `text/plain`, octet-stream,
  attachment, `.com`, EICAR ZIP and `secure.eicar.org/eicar.com` blocked;
  harmless downloads/8 MiB+ video unchanged; `OFF` HTML-only; baseline
  restored, Pi unchanged) verify the fixes. Final live verification 4.6.8:
  VM106 **42/42 PASS** (Controlbar live **49/49**, Squid ACL fix **31/31**
  in final verification, archive **57/57**, QUIC download **12/12**, QUIC
  live **14/14**, smoke **6/6**, Missing-CA **18/18**); Pi 4 **304/304
  PASS** + E2E 20/1/0 (Controlbar live **35/35**, Squid ACL **32/32**,
  badge 6.34:1, Dark 14/14, status filter 19/19, nav 42/42); RPi 4.6.8
  image offline/chroot **556 OK / 0 FAIL** (4 script expectations corrected,
  no weakening), auto-expand loop PASS. **No 4.6.8 VM image was built**
  (deferred by explicit user instruction), so VM-level 4.6.8 verification is
  live VM106 only.
* **4.6.7 download protection gate through Squid RESPMOD and QUIC/HTTP3
  parity (PR #47) and Controlbar blocked-request details (PR #48).**
  Responses without `Content-Type` (e.g. real
  `secure.eicar.org/eicar.com`), `text/plain`, `Content-Disposition:
  attachment` and dangerous/archive/document URL suffixes now reach ICAP
  RESPMOD through Squid; the gate is dynamic (`STANDARD`/`STRICT` only,
  `OFF` stays HTML-only), `/etc/squid/mimetypes` includes `text/plain` and
  download content-type aliases, and mode changes rewrite `squid.conf`.
  `eblocker-quic-proxy` matches the candidate set over HTTP/3 (bounded by
  `-max-icap-body`, large media streaming, ICAP errors fail closed,
  tunnels unchanged). PR #48 adds accessible Controlbar Tracker/Ads domain
  rows expanding to exact blocked URLs (UI-only; 46 files/586 tests).
  Go **73 top-level tests** + race/vet, Maven **2963
  icapserver tests (7 skipped) + 86 certvalidator**, CI helper **6/6**, and
  VM106 live checks (Squid **24/24**, QUIC downloads **12/12**, QUIC smoke
  **6/6**, QUIC regression **14/14**, baseline restored) verified PR #47;
  Pi unchanged. 4.6.7 final release published packages (tag `v4.6.7`, app
  `4.6.7.20261225003923`, VM106 42/43 with the quoted-ACL FAIL fixed by
  PR #50 in 4.6.8, Pi live 289/289); no 4.6.7 image was built, 4.6.7 release
  packages were the package baseline before 4.6.8 and 4.6.4 images remained
  the latest built and verified images. For 4.6.8, a new RPi image was built
  (`556 OK / 0 FAIL`, auto-expand loop PASS), but **no 4.6.8 VM image was
  built** (explicitly deferred by user); the current VM image remains 4.6.4
  and retention keeps VM 4.6.4/4.6.3/4.6.2/4.6.0 plus legacy 4.2.0, RPi
  4.6.8/4.6.4/4.6.3/4.6.2/4.6.0/4.5.2/4.2.0 (4.6.5–4.6.7 had no own images).
* **4.6.6 WebSocket/WebTransport ICAP handshake fix (PR #46).** Unchanged
  empty CONNECT/HTTP-200 upgrade handshakes again return ICAP `204 No
  Content` (instead of `200` + `Content-Length: 0`) from `icapserver`;
  `eblocker-quic-proxy` accepts an exactly equivalent ICAP `200` as
  unchanged (any status/body/header deviation remains a fail-closed policy
  replacement and prevents the tunnel) and no longer logs normal
  client/peer tunnel closes or deadlines as errors. JUnit 5
  `UpgradeHandshakeRespmodTest` (2 tests), Go
  `TestEquivalentTunnelResponse`/`TestIsBenignTunnelClose` plus
  WebSocket/WebTransport E2E mocks, and VM106 live smoke **6/6** (including
  WebSocket echo through real ICAP) / QUIC regression **14/14** with
  baseline restored verify the fix; no 4.6.6 image was built, 4.6.6 release
  packages are the current package baseline and 4.6.4 images remain the
  latest built and verified images.
* **4.6.5 Squid timeout, IPv6, QUIC, archive protection and dependencies
  (PR #42–#45/#39/#40).** `eblocker-squid`/`-common` `7.8-1+eblocker4` raises
  the `wait-for-certvalidator` default to 240 s and sets
  `TimeoutStartSec=300s` (cold-boot test with 90 s certvalidator delay:
  Squid started in 113 s, `NRestarts=0`); `certvalidator.service` starts
  `After=`/`Wants=eblocker-coredns.service` and falls back IPv4-first across
  all validated CRL/OCSP addresses with Host/SNI preserved; ICAP
  `SessionStore` resolves unknown IPv6 addresses synchronously from
  `ip -6 neigh` via `NeighborDeviceResolver`/`DeviceIpUpdater`, closing the
  NDP/ICAP session race (fresh HTTP/HTTPS requests blocked instead of
  fail-open). `eblocker-quic-proxy` filters WebSocket/WebTransport Extended
  CONNECT tunnels via ICAP REQMOD/RESPMOD, rejects 0-RTT early data with
  `425 Too Early`, terminates ECH after an RFC 9849 `retry_configs`
  rejection, rejects generic CONNECT/MASQUE with `405`, adds
  `-tunnel-idle-timeout`/`-max-tunnel-streams`/`-max-tunnel-datagram-size`
  limits and uses `webtransport-go v0.12.0`; static binaries rebuilt.
  `HttpsShieldArchiveScanner` deep-scans ZIP/RAR4-5/7z/TAR/GZIP/BZIP2/XZ
  and OOXML/ODF/EPUB (nested depth 3, limits 512 entries/8 MiB/100:1/5 s,
  STANDARD fail-open vs STRICT) and Squid forwards download/document MIME
  types to ICAP when download protection is active; new dependencies
  `commons-compress` 1.28.0, `xz` 1.12, `junrar` 8.1.2. Vite 8.4.5,
  vue-tsc 3.4.4 and maven-source-plugin 3.5.0 updated. No 4.6.5 image was
  built by prep; 4.6.4 images remain the latest built and verified images.
* **4.6.4 build hardening, start races, package bumps and legacy cleanup
  (PR #38/#37).** The VM build script includes SSH keepalive/`timeout 15`
  probes, cloud-init `status: done` wait, `apt-get -y dist-upgrade` for
  OpenSSH backports, `TMPDIR` staging documentation/logging and a <6 GiB
  warning, build-only `policy-rc.d` for `squid.service` (removed after
  install) and CA-conditioned QUIC checks (final disk verifies path unit,
  enable symlinks, CA conditions and `Unit=` target). The RPi script uses
  case-insensitive `grep -qix` for four `sshd -T` checks and verifies/enables
  the QUIC path unit. `eblocker-quic-proxy.service` has
  `ConditionPathExists` for `eblocker.cert`/`eblocker.key`; the new
  `eblocker-quic-proxy.path` uses `PathChanged` and is enabled/stopped by
  postinst/prerm/postrm/factory_reset, so fresh images skip the service
  cleanly (no missing-CA restart loop) and start it automatically after
  `ssl-enable`. `eblocker-squid` is built with `dh_installsystemd --no-start`;
  its postinst restarts Squid only when keystore secrets exist and seeds a
  minimal `http_port 3128` placeholder config, while the 4.6.1
  `Requires`/`After=certvalidator`/`wait-for-certvalidator`/restart-on-failure
  unit remains. Package versions: `eblocker-coredns 0.9-9` (go-redis 9.6.3)
  and `eblocker-squid`/`-common 7.8-1+eblocker3` replace `0.9-8` and
  `7.8-1+eblocker2` via APT. Dependency updates since 4.6.3: CoreDNS 1.14.7
  in `eblocker-dyndns`, gRPC 1.83.2, x/net 0.58.0/x/crypto 0.55.0, go-redis
  9.6.3, Ant 1.10.11, JUnit 4.13.1, Jackson 2.22.3, Guava 33.7.2-jre,
  klauspost/compress 1.21.0 and Netty 4.1.137.Final across all four
  `netty-icap` modules. Legacy cleanup (#37): RestExpress/Ruby archived
  (`docs/LEGACY.md`), unused Cling/commons-lang entries removed, Guava
  33.8.0-jre in `eblocker-lists`, go-redis 9.7.3 in the environment
  simulator, PRs #29–#31 closed, 27 legacy alerts dismissed; 5 of the 6
  active fixed alerts auto-closed after merge and 1 low alert (#71,
  environment-simulator go-redis) remains open pending GitHub rescan
  (`main` already pins 9.7.3; not dismissed). The runtime behavior of the
  #38 start conditions was confirmed on the final 4.6.4 VM image
  (pre-SSL clean skip, automatic start 0.32 s after `ssl-enable`, Squid
  postinst guard and `NRestarts=0` from cold boot in Run 2; Run 1 slow
  Certvalidator timeout recovered via systemd and is archived), on VM 106
  (18/18 QUIC Missing-CA/PathChanged checks, two clean VM boots) and on
  Pi 4 (Path watcher active, UDP 3140, zero boot-race lines after both
  reboots).
* **4.6.3 toolbar badge contrast and RPi auto-expand.** The `Shedowe
  Edition` toolbar badge uses `var(--eb-accent-hover,#a83c00)` and reaches
  **6.34:1** contrast in light and dark themes (previously 3.80:1; WCAG AA);
  `settings-badge-contrast.spec.ts` guards token/value/contrast. New RPi
  images install/enable first-boot root auto-expand (`eblocker-expand-root`,
  p2/ext4 to full SD card, MBR/Disk-ID/p1 unchanged, idempotence marker,
  retry without blocking boot, standard kernel unchanged, no `dist-upgrade`);
  the VM image does not contain this RPi-only mechanism.
* **4.6.2 Shedowe Edition, donation-free About/Legal and offline help.**
  `BRANDING.edition` (`Shedowe Edition`) with edition badges and
  independence/trademark disclaimer; rewritten About and Legal pages
  (6 core features, no team image, no donation links/texts, EUPL-1.2
  modification notice dated 23 December 2026, copyright/address/trademark
  notices); sidebar donation CTA removed; integrated offline help center
  with 4 categories and 15 topics, search and category/related-topic
  navigation in DE/EN (no iframe, no external docs link). About/Legal/
  Sidebar/HelpCenter are donation-free; historical shared-locale donation
  strings on other surfaces (e.g. Splash-Outro) remain outside this scope.
* **4.6.1 Squid `certvalidator` boot ordering and CoreDNS `0.9-8`.**
  `eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker2` install a
  `squid.service` with `Requires=certvalidator.service`/`After=…`,
  `ExecStartPre=/usr/lib/eblocker-squid/wait-for-certvalidator` (waits for
  `127.0.0.1:7443`, 60 s timeout), `Restart=on-failure`, `RestartSec=5s`;
  `eblocker-coredns 0.9-8` (CoreDNS 1.15.0/Go 1.27.5) replaces 0.9-7 so APT
  updates existing installations.
* **4.6.0 PR #492, GitHub-CORS dynamic imports, backports and Squid 7.8.**
  PR #492 adds custom content lists, element-hiding rules and the live
  element picker (API `element-hiding` route group, UI dialog/picker,
  scriptlets 2.0, CSP markers); `HttpsShieldSupport` allows dynamic
  `github.githubassets.com` chunks with asset-host Referer/Origin
  (`isAllowedAssetInitiatorHost`, fail-closed otherwise), verified with
  56/56 scripts (42 top-level + 14 chunks) on VM 106 and Pi; Debian 12
  security backports (Unbound 1.26.3, Tor 0.4.9.18, OpenSSH 10.6p2) are
  built/verified by the workflow and installed in the image (no `sshd` in
  VM); Squid 7.8 denies FTP (`acl ftp_proto proto FTP`, `http_access deny
  ftp_proto`, no `Safe_ports port 21`, `cache deny all`).
* **4.5.1 VirusTotal key UI and Squid IPv6 ACL fix.** The admin console
  section `#!/https/shield` exposes a password-only VirusTotal API key field
  with save/remove confirmation; `GET`/`PUT`/`DELETE
  /api/adminconsole/https-shield/virustotal-key` returns only
  `{configured, source}` and stores the validated key in Redis
  `https_shield_virustotal_api_key` (precedence UI > system property >
  environment > key file `/opt/eblocker-icap/keys/virustotal.key`), reloads
  the scanner dynamically without `icapd` restart and keeps the key
  encrypted in backup v7. The image ships without a key (defaults disabled).
  The Squid template and generated `squid.conf` use the active IPv4 ACL
  `acl ipv4clients src ipv4` instead of legacy `0.0.0.0/0`: direct IPv4
  connections on 3132 remain spliced, while IPv6 clients reach the default
  `ssl_bump bump` and are filtered through ICAP/HTTPS Shield. After an
  in-place update from 4.5.0, Squid can briefly start with the old generated
  config until `icapserver` regenerates/reloads it; after the next boot
  (verified with an explicit reboot) the journal has 0 `0.0.0.0/0` warnings.
* **DoH/DoT bypass protection, port 853 and hostname servers (4.3.1).**
  `eblocker-coredns 0.9-7` emits client-facing `template ANY ANY` NXDOMAIN
  blocks for `use-application-dns.net` and 26 curated DoH/DoT provider
  domains before the HTTPS/SVCB templates and cache (covering all RR
  types/classes and subdomains), while eBlocker's IP-literal Secure DNS
  upstreams remain unaffected. The IPv4 and IPv6 firewall filter tables
  reject client TCP/UDP port 853 in `FORWARD` and `INPUT` (TCP `tcp-reset`,
  UDP port-unreachable) before ACCEPT rules; `OUTPUT` stays unfiltered so
  eBlocker's own DoT/DoH upstreams work. DoT `HOSTNAME|TLS-NAME`/`HOSTNAME`
  and DoH `https://HOSTNAME/dns-query[|TLS-NAME]` are accepted with
  CoreDNS bootstrap `resolver` from configured plain resolvers. The
  dashboard DNS firewall test auto-expands cache/DoH/DoT/VPN causes on
  failure, the DNS status page shows the bypass hint, and the 4.3.1
  Splash/Release-Notes (commit `bd691171`) names CoreDNS 0.9-7.
* **ICAP/TLS-forwarder event-loop isolation (commit `f5c4064d`).** ICAP
  transactions (including `UpstreamTlsForwarderProcessor`) run on a dedicated
  `DefaultEventExecutorGroup` of 32 daemon threads `icap-transaction-N`
  instead of the Netty NIO event loops; `OPTIONS` stays on the event loop.
  Upstream TLS-forwarder response bodies use a 12 s body timeout and
  `maxBodyBytes` (default 16 MB) with immediate fallback to Squid for
  streaming content types, oversized declared bodies, status 101 and
  `X-eBlocker-Proxy-Error`; stalled/oversized chunked bodies cancel the read
  and fall back without throwing.
* **UI style fixes, ERR_ICAP_FAILURE and blocker timeout (included from
  4.3.1).** `eblocker-ui` (fixes introduced in 4.3.1, commit `6ca10243`)
  fixes spinner sizes
  (`.eb-spinner-small` 20×20, `.eb-spinner-tiny` 14×14), pending/boot screens
  (flush headers, no first-child double padding, reactive scanning state,
  actions/footer), filter overview/details (`settings-filter-status-image`
  56×56 px instead of a giant SVG, status dots), dialog titles/actions and
  overlays/z-indexes. `eblocker-baseconfig` installs
  the modern self-contained `ERR_ICAP_FAILURE` template (embedded logo,
  `%c`/`%D`/`%E`, responsive/dark-mode CSS, no scripts/external resources;
  SHA-256 `bee969c31527f3b226afe57f9bd3e4653470b754f88d65fd661ae05ca73a54b8`,
  7,712 B). Blocker create/update/delete/reload requests use a 180 s timeout
  (commit `62e3e439`), avoiding false timeout errors during slow list reloads.
* **Machine ID and hostname.** `/etc/machine-id` is empty in the image;
  systemd generates a unique ID on first boot. Hostname is `eblocker-vm`.
* **License and setup state.** Cloud registration is disabled by default;
  the local FAMLFT license reports `setup/info` =
  `{"setupRequired":false,"registrationAvailable":false,"localMode":true}`
  and `/api/adminconsole/registration` =
  `{"registrationState":"OK_UNREGISTERED",...,"productInfo":{"productId":"FAMLFT","productName":"eBlocker Family Lifetime (Cube)",...},"localMode":true}`.
  The Admin Console license page shows `License Type eBlocker Family`,
  `Activation Status Local license active`, product
  `eBlocker Family Lifetime (Cube)`.
* **Web UI and HTTPS.** HTTP port 3000 serves all five SPAs (`/setup/`,
  `/dashboard/`, `/advice/`, `/controlbar/`, `/settings/`) and the admin
  pages. Because the image is factory-reset, `/api/adminconsole/ssl/status`
  is `false` and HTTPS port 3443 is not bound until the user enables SSL in
  the UI/API. Enabling it (`POST /api/adminconsole/ssl/status` with
  `enabled:true` and `caOptions`) generates the CA/server keystores from the
  first-boot secrets; HTTPS then serves `/settings/`, `/setup/` and the other
  SPAs (certificate SANs include current device addresses such as
  `10.0.17.x`/`10.0.2.15`/`169.254.94.109` and `eblocker.box`).
* **Network and console.** `/etc/network/interfaces` uses ifupdown DHCP on
  `eth0` (factory reset adds `eth0:0` `169.254.94.109/16` and `eth0:1`
  `169.254.7.53/16` link-local aliases). `/etc/hosts` has no APT hostname
  override; `/etc/issue` shows `eBlocker OS 4.6.4.20261224160745`, the
  HTTP/HTTPS hints and `Console login is locked; SSH is disabled. Use the Web
  UI.` GRUB uses `net.ifnames=0 biosdevname=0 console=tty0
  console=ttyS0,115200 ...`. `qemu-guest-agent` is installed and active
  (static/device-activated unit).
* **Login/SSH/cloud-init.** In this existing 4.6.4 image `openssh-server` is
  not installed; `/etc/ssh`, `/usr/sbin/sshd`, `/root/.ssh`, `/home/eblocker`,
  `/etc/cloud`, `/var/lib/cloud` and `/etc/netplan` are absent (the empty
  `/root/.ssh` directory created by Debian's `systemd-tmpfiles` at boot
  contains no keys); no `authorized_keys`, SSH host keys or private keys
  exist; the `eblocker` user does not exist; `root` shadow entry is `root:!*`
  (locked); cloud-init is not installed or in the serial boot log. Images
  built with the updated script keep `openssh-server` installed but disabled
  with no listener on port 22, no host keys and locked root (see step 4
  above); Developer Mode enables SSH on demand.
* **Package versions.** `eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver`, `eblocker-ui` `4.6.4.20261224160745`; `eblocker-lists`
  `3.1.0~daily+20261224161043`; `eblocker-squid` and
  `eblocker-squid-common` `7.8-1+eblocker3`; `eblocker-coredns` `0.9-9`
  (`amd64` in the VM image; `arm64` variant in the multiarch APT pool; rebuilt
  by the 4.6.4 release workflow, CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3,
  binary amd64 SHA-256
  `a42f3e5a9959ea984bede49eeca8aa1362935b9fab5c3988489fc8c38bed7806`);
  `eblocker-network-tools` `2.4.5`; `unbound`/`unbound-anchor`/`libunbound8`
  `1.26.3-0+deb12u0.eblocker1`, `tor`/`tor-geoipdb`
  `0.4.9.18-1+deb12u0.eblocker1`, OpenSSH client/common
  `1:10.6p2-1+deb12u0.eblocker1` (no `sshd` in the VM image);
  `qemu-guest-agent` installed (408 packages total). The `eblocker-crypto`
  dependency is **2.9.8** (local fork): `JSONCryptoHandler` raises Jackson's
  `StreamReadConstraints.maxStringLength` for >20 MB encrypted filter caches
  and `PKI.getSubjectDN` caps the subject CN at the RFC 5280 64-character
  limit while SAN keeps the full hostname (long-CN fix, commit `0c852d6f`).
  Only `eblocker-crypto-2.9.8.jar` is packaged (71,674 B; 4.6.4 canonical
  build SHA-256
  `b5effd96394ca66d265b5a9fe6209478924b6e4f91087a035fc2394f8d30a0f9`);
  the updater conffile fix (`--force-confdef`/`--force-confold`, commit
  `4a39bf9b`) is present and the 4.6.4 UI package contains the updated
  Splash-/Release-Notes/Message-Center strings (eBlockerOS 4.6.4, DE/EN,
  build hardening/start races, CoreDNS 0.9-9/Squid 7.8-1+eblocker3,
  legacy cleanup, retained 4.6.3/4.6.2/4.6.1 contents, link to GitHub
  release `v4.6.4`, plus `theme-init.js`, badge CSS
  `var(--eb-accent-hover,#a83c00)`, Shedowe Edition/About/Legal/HelpCenter
  content); the icapserver JAR (`2,882,297` B, SHA-256
  `b7ccd049931fff95292cfb50ab17bfdc0c7aeac8205234d5e46ce7abfc254dd0`)
  carries `Implementation-Version: 4.6.4`, `Build-Jdk-Spec: 21`, 28
  HttpsShield classes, 6 PR #492 classes, the GitHub-CORS
  `HttpsShieldSupport`/`RequestProcessor` markers incl. the dynamic-import
  fix (`isAllowedAssetInitiatorHost`), and the retained VirusTotal/ZIP/
  Twitch/QUIC classes.
* **APT source.** `/etc/apt/sources.list.d/eblocker-apt.list` contains
  `deb [signed-by=/etc/apt/keyrings/eblocker-apt.gpg] https://10.0.17.138/eblocker stable main`.
  The local CA `/usr/local/share/ca-certificates/eblocker-apt-lan-ca.crt`
  (`CN=eBlocker APT LAN CA 10.0.17.138`, SHA-256
  `B8:A3:8C:F1:48:7D:90:24:FC:F2:BD:74:50:99:A3:99:8B:F0:A7:B4:AA:9C:92:94:81:8B:FE:17:0A:61:E1:BC`)
  is in the system trust store; ShieldPM (10.0.17.138) serves a certificate
  with `SAN IP:10.0.17.138,DNS:apt-eblocker.clawsucht.eu`. No public DNS or
  OPNsense hairpin is involved.

## 5. Verification (current VM image build `4.6.4.20261224160745`; 4.7.0 preparation: no new image, VM106 follow-up live QA PASS with 4.6.14 baseline restored; 4.6.14 final hotfix verified live on VM106 65/65 PASS with DEFECT-1 fixed; 4.6.13 final release verified live on VM106 61/65 PASS with DEFECT-1 device export fixed in 4.6.14; historical 4.6.12 release verified without VM image – VM106 63/63 PASS with released packages, no Pi verification; historical 4.6.11 release verified without VM image – VM106 72/72 PASS; historical 4.6.10 VM106 285/285 + 20/20 final check, 4.6.9 VM106 245/245 + 15/15 final check, 4.6.8 VM106 42/42, Pi 304/304, RPi image 556/0; 4.6.3, 4.6.2, 4.6.0, 4.5.2, 4.5.1, 4.5.0, 4.4.1, 4.4.0, 4.3.2, 4.3.1 and 4.1.2 reference tables below)

**4.7.0 status (release preparation; no VM image built; no new images; published snapshot remains v4.6.14):**
project version `4.7.0` (prep), no 4.7.0 VM/RPi image built (latest VM
`4.6.4.20261224160745`, latest RPi `4.6.8.20261225021754`), CoreDNS `0.9-14`
(`strictrefuse`, `dns_cache_bins`), config reference 457 keys; prep checks
Maven 4682 icapserver tests (0 failures/errors, 7 skipped) + 86
certificate-validator + baseconfig 0, UI Vitest 105 files / 1382 tests,
typecheck + five SPAs, Go license-server and CoreDNS Go tests (6 packages),
CI shell/helper suites incl. `test-dhcp-log-hardening` 33 PASS, VM106
follow-up live QA PASS with exact released 4.6.14 baseline restored;
evidence `/var/lib/eblocker-vm/evidence/4.7.0/prep/`,
`/var/lib/eblocker-vm/evidence/qa-followups-final-vm106/REPORT.md`.

**4.6.14 status (published hotfix release; no VM image built; VM106 live 65/65 PASS):**
project version `4.6.14`, PR #78 device export fix (raw `.noSerialization()`
response, non-conflicting `type` parameter `?type=csv|tsv|xlsx`, default CSV,
unknown 400, strict `Format.fromString`, UI `?type=`, docs and 4.6.13 splash
URL text, real HTTP `DeviceExportHttpIntegrationTest`); all 4.6.13 contents
retained (CalimerO76 backlog PRs #65/#67/#69/#70/#72/#74, README #73,
CoreDNS `0.9-13` with `cachestats`). Release `v4.6.14` (tag object
`55d1fb47…` → merge `f033ec54`, Release ID `505269868`, 42 assets,
249,449,142 B, `SHA256SUMS` `cd181d67…ea1b`, `Release packages` run
`52953828081` success Attempt 1 12m06s, APT sync 505 checks OK attempt 1 in
19 s). No new 4.6.14 VM/RPi images (latest VM 4.6.4, latest RPi 4.6.8; Pi
off/not on site). Final VM106 live verification with released packages:
**65/65 PASS, 0 FAIL** — Before/APT/Reboot 14/14 (5 upgrades; CoreDNS stays
`0.9-13`; Corefile unchanged `a4bf2a48…eb0c`; dpkg-list SHA
`e9ed2a7f…5542`), Guard/Posture/License 8/8, DEFECT-1 Export Fix Proof &
4.6.13 Feature Sanity 15/15 (CSV 4,537 B 16×19 lossless, TSV 4,533 B 17×19,
XLSX 4,669 B valid OOXML `Devices`, default 200 CSV, `type=pdf`/`format=csv`
400, no auth 401, POST 405, real UI downloads and full 16-device export
under search filter, DNS cache info + central rules sanity), UI 4.6.14 11/11,
Functional Regression 9/9, Final 8/8 (final boot
`b51eee1f-3275-4db4-bfb5-7b26053d8b4f`, both shadow root fields `!`, 0
failed units, 10 core services `NRestarts=0`, 0 App/Journal ERROR). Prep
checks: Maven 3251 icapserver (0 failures/errors, 7 skipped) + 86
certificate-validator + baseconfig 0; Vitest 760/760 in 60 files; vue-tsc +
five SPAs; Go license-server 129 PASS lines/`go vet`; CoreDNS Go tests 6
packages; CI release-assets 7/7, developer-scripts 35/35, security-hardening
9/9, CoreDNS 4/4, Squid 8/8, QUIC 6/6, helpers 8/8 + 8/8; shellcheck 0,
config-reference 426 keys, markdown 74 files/313 links/0 missing; secret scan
0. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md`.

**4.6.13 status (historical; released as v4.6.13; no VM image built; VM106 live 61/65 PASS with DEFECT-1):**
project version `4.6.13`, CalimerO76 backlog PRs #65/#67/#69/#70/#72/#74
(firewall/DNS/device-switch, backend data quality, backup/restore/reset
security incl. reset gating REST-01/02/03, UI features, central domain
rules, UI/table/navigation/a11y fixes), README rewrite PR #73 and 4.6.12 docs
finalization PR #71; all 4.6.12 contents retained (boot-time Developer Mode
guard PR #62/merge `750bec2c`, Developer Mode/license service PR #58/merge
`2fbe6af4`, license-domain follow-up PR #60/merge `3fd859b0`);
`eblocker-coredns` `0.9-13` rebuild with `cachestats` (bumped from `0.9-12`,
PR #76 `ad4d12b4`/merge `1b4644b5`); release `v4.6.13` (tag object
`d7849c74…` → merge `1b4644b5`, Release ID `505189937`, 42 assets,
249,468,388 B, `SHA256SUMS` `52c01c57…5678`, `Release packages` run
`52942846949` success Attempt 1 12m15s, APT sync 505 checks OK attempt 1 in
20 s); no new 4.6.13 VM/RPi images (latest VM 4.6.4, latest RPi 4.6.8; Pi
off/not on site). Final VM106 live verification with released packages:
**61/65 PASS, 4 FAIL = DEFECT-1 device export** (Before/APT/Reboot 14/14
with 6 upgrades incl. CoreDNS `0.9-12 → 0.9-13`, Corefile `a4bf2a48…eb0c`,
dpkg-list SHA `59a0b727…b5f9`; Guard/Posture/License 8/8; New 4.6.13
Features 11/15: DNS cache info PASS, central rules PASS, device export 4
FAIL (`format` reserved → 400; missing `.noSerialization()` → 500 nesting
depth), fixed in 4.6.14; UI 4.6.13 11/11; Functional Regression 9/9; Final
8/8, final boot `a1ec2b86-4076-45e7-a5f5-5f83f9da8c2f`, both shadow root
fields `!`, 0 failed units, 10 core services `NRestarts=0`, 0 App/Journal
ERROR). Prep checks: Maven 3247 icapserver (0 failures/errors, 7 skipped) +
86 certificate-validator + baseconfig 0; Vitest 760/760 in 60 files;
typecheck + five SPAs; Go license-server 129 PASS lines; CoreDNS Go tests 6
packages; CI release-assets 7/7, developer-scripts 35/35, security-hardening
9/9, CoreDNS 4/4, Squid 8/8, QUIC 6/6, helpers 8/8 + 8/8. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913,release-apt,vm106-final,docs-final}/REPORT.md`.

**4.6.12 status (final release, historical for 4.6.13/4.6.14; no VM image built):** project version
`4.6.12`, boot-time Developer Mode guard (PR #62/merge `750bec2c`, commit
`3548c364`), all 4.6.11 contents retained, HaGeZi mirror hotfix (PR #66)
and lists cleanup (PR #68); release `v4.6.12` (tag object `5f4749ae…`,
merge `e475fbdb`, Release ID `505019748`, 42 assets, 41/41 OK, notes
28,731 B, `Release packages` run `52918479932` success Attempt 1) was
synced to APT (505 checks OK, 41/41 byte-identical, attempt 1 in 19 s) and
verified live on VM106 with released packages: **63/63 PASS, 0 FAIL**
(Before-Baseline & APT Upgrade/Reboot 13/13; Default Posture & License
Domain 8/8; Tamper Test Inactive 3/3; Fail-Closed Token Cases 4/4; Active
Positive Test & Deactivation Hash Removal 7/7; UI 4.6.12 11/11; Functional
Regression 9/9; Final Cleanup & Verification 8/8; final boot
`60f5994d-3be9-4197-9e06-677876d2e38d`, 0 failed units, 10 core services
`NRestarts=0`, 0 App/Journal ERROR; defects none; prep guard dev-build
33/33 with exact rollback to 4.6.11); no new 4.6.12 VM/RPi images (latest
VM 4.6.4, latest RPi 4.6.8), Pi off/not on site; prep checks: Maven 3176
icapserver (0 failures/errors, 7 skipped) + 86 certificate-validator +
baseconfig 0, Vitest 695/695 in 52 files, Go license-server 129 PASS lines,
CI release-assets 7/7, developer-scripts 35/35, security-hardening 9/9,
CoreDNS 4/4, Squid 8/8, QUIC 6/6, helpers 8/8 + 8/8. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.

**4.6.11 status (historical published snapshot; final release; no VM image built):** the final 4.6.11
release (tag `v4.6.11` object `494d79df…`, merge `204299e7`, Release ID
`504918617`, 42 assets, 41/41 OK, notes 29,099 B, APT 505 checks) was
verified live on VM106 with the released packages: **72/72 PASS, 0 FAIL**
(Upgrade & Baseline 4.6.11 17/17; Default Posture & License Domain 8/8;
Developer Mode Activation/Features/Teardown 16/16; UI 4.6.11 11/11;
Functional Regression 9/9; Final Cleanup & Verification 11/11; 5 upgrades
+ 2 expected new `openssh-server`/`openssh-sftp-server`, 0 removals;
`openssh-server` installed but SSH disabled/stopped/port 22 closed/root
locked L; activation via default domain with `/etc/hosts` unchanged; token
`0600`/`0700` Ed25519 reboot-persistent; UI deactivation teardown; final
boot ID `1f1c2e60-7f48-4ef8-991d-e4e30c7ff6c0`, dpkg hash
`07375489…1f29`, counts 16/18/8/19/14/7, Corefile `4ed8ecaa…44f8` and
`/etc/hosts` `5c2f3d2b…0616` byte-identical, 0 failed units, 10 core
services `NRestarts=0`, 0 App/Journal ERROR; 4 transient Squid journal
ERROR during regression mode toggling, non-blocking; no rollback, VM106
remains on released 4.6.11). **No 4.6.11 VM or RPi image was built** (user
decision; latest VM image remains 4.6.4, latest RPi image 4.6.8); **no Pi
live verification** (Pi off/not on site). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.

**4.6.10 status (historical published snapshot; no VM image built):** the final 4.6.10 release (tag
`v4.6.10` object `186880e9…`, merge `89321ba0`, Release ID `504233110`,
42 assets, 41/41 OK, APT 505 checks) was verified live on VM106 with the
released packages: **285/285 PASS, 0 FAIL** plus a 20/20 read-only final
check (8 version upgrades + 1 same-version Squid reinstall = 9 APT
entries, 0 new/removed, 3 reboots 24.2/24.2/24.0 s, final boot ID
`792c118c-5e6a-4065-82d9-5e9402175b53`, 0 failed units, 10 core services
`NRestarts=0`, CoreDNS live binary equal to release, no sshd/port 22;
categories: Upgrade/Baseline 21/21, Hardening/OpenSSH/Version-Hiding 34/34,
DNS over TCP/53 + Localzones 22/22, network regression 57/57, UI
regression 120/120 incl. E2E 22/22, final cleanup/read-only 31/31;
baseline 16/18/8/19/14/7, Corefile `0451fb70…fc9f` exact, 0 app/journal
ERROR in the final boot). **No 4.6.10 VM or RPi image was built** (user
decision; latest VM image remains 4.6.4, latest RPi image 4.6.8); **no Pi
live verification** (Pi off/not on site). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.10/{release-apt,vm106-final,docs-final}/REPORT.md`.

**4.6.9 status (historical; no VM image built):** the final 4.6.9 release (tag
`v4.6.9` object `3b0a461b…`, merge `8faeb36a`, Release ID `503581064`,
42 assets, 41/41 OK, APT 502 checks) was verified live on VM106 with the
released packages: **245/245 PASS, 0 FAIL** plus a 15/15 read-only final
check (6 upgrades, 0 new/removed, 2 reboots 25.8/24.2 s, 0 failed units, 10
core services `NRestarts=0`, CoreDNS 0.9-10 live binary = release
`626a69ee…8929` with `localzones` markers, QUIC UDP 3140, no sshd; regression
191/191 = DNS/filter 4/4, UI 118/118 incl. E2E 22/22, network 52/52; local
DNS zones 54/54 = UI 22/22, E2E 8/8, privacy 3/3, backup/reboot/F2/F3 14/14;
baseline 16/18/8/19/14/7, Corefile `0451fb70…fc9f` exact, only new optional
`localDnsZones=[]`). **No 4.6.9 VM or RPi image was built** (user decision;
latest VM image remains 4.6.4, latest RPi image 4.6.8); **no Pi live
verification** (Pi off/not on site). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.9/{release-apt,vm106-final,docs-final}/REPORT.md`.

**4.6.8 status (historical; no VM image built):** the 4.6.8 release was verified live on
VM106 (**42/42 PASS**, 5 upgrades app+lists, 2 reboots 23.7/24.2 s, Squid
`NRestarts=0`, Squid ACL fix 31/31 final / 32/32 dedicated run, Controlbar
URL display 49/49, archive 57/57, QUIC download 12/12, QUIC live 14/14,
smoke 6/6, Missing-CA 18/18, E2E 20/1/0, baseline 15/17/8/19/14/7) and on
Pi 4 (**304/304 PASS** + E2E 20/1/0, Controlbar live 35/35, Squid ACL 32/32,
badge 6.34:1, baseline 13/15/8/14/19/7, hash `80906abc…a5e73`); the 4.6.8 RPi
image passed offline/chroot **556 OK / 0 FAIL** and the auto-expand loop
test. **The 4.6.8 VM image was not built** (stopped/deferred on explicit user
instruction "Bitte erstmal kein VM image build"); there is no 4.6.8 VM
fresh-overlay verification. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.8/{vm106-final,rpi-final,rpi-image-final}/REPORT.md`
and [VM_LATEST_BUILD_VERIFICATION.md](VM_LATEST_BUILD_VERIFICATION.md). The
current VM image remains the final 4.6.4 build, verified as follows:

The final 4.6.4 VM image was built with the **unchanged repository script**
`tools/vm/build-vm-image.sh` (`build/build-vm-image.sh.repo-unchanged`,
byte-identical to `main @ 5cbb403a`; no temporary external copy/patch; all
PR #38 harness fixes included) and verified in Run 2 on a fresh disposable
4 GB overlay (`vm464pre2-20261224`, 2 vCPU, 4096 MiB RAM, QEMU user-mode
networking, base port 26600, MAC `52:54:00:eb:d9:65`, test device
`device:52550a000232` / `10.0.2.50` / `52:55:0a:00:02:32`, base image
read-only); the overlay and VM were stopped/purged, the
base image sha256 remained unchanged
(`bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`).
Overall result: **PASS, 765/765 checks, 0 FAIL** (Run 2 canonical). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.4/vm-image-final/REPORT.md`. Run 1 and its
transparently archived Squid first-boot timeout are described in the notes
below and under `backup/run1-vm464fin-20261224/`.

| Area | Result (final build `4.6.4.20261224160745`, Run 2) |
| --- | --- |
| Artifact checks | qcow2/VDI/VMDK standalone 9 GiB virtual disk (`9,663,676,416` B); `images/SHA256SUMS` 12 lines, `sha256sum -c SHA256SUMS` 12/12 OK (4.6.4 + retained 4.6.3 + retained 4.6.2 + retained 4.6.0); `qemu-img check` exit 0 for all formats; 4.6.3/4.6.2/4.6.0/legacy 4.2.0 VM hashes and base image unchanged; RPi 4.6.4 image `b025528d…6617` and RPi `SHA256SUMS` 6/6 OK; context `SHA256SUMS` 4 lines OK (VM 4.6.4 qcow2, VM 4.2.0 qcow2, RPi 4.6.4, RPi 4.2.0); post-build `SHA256SUMS` merge restored the 9 retained lines + 3 new 4.6.4 lines by hand (repo script not changed) |
| First boot / packages | **21/21** first-boot checks pre-reboot (boot ID `5bf51cac-6eef-485e-b54c-4920767e1b8d`), **20/20** post-reboot (`--allow-ssl-enabled`, boot ID `2920f4ea-d5d7-4552-8db9-554862ac101b`); guest-state baseline **140/140** pre, **143/143** post, **143/143** final; systemd `running`, **0 failed units**; **408** packages; app/UI/baseconfig/certificate-validator `4.6.4.20261224160745`, lists `3.1.0~daily+20261224161043`, CoreDNS `0.9-9` (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3), Unbound `1.26.3-0+deb12u0.eblocker1`, Tor `0.4.9.18-1+deb12u0.eblocker1`, Squid/Squid-common `7.8-1+eblocker3`, network-tools `2.4.5`, OpenSSH client/common `1:10.6p2-1+deb12u0.eblocker1`; **no `sshd`**/no `/etc/ssh`, root locked, no cloud-init/netplan/build user, 0 authorized_keys; kernel `6.1.0-59-cloud-amd64`; `unbound-resolvconf` **masked/inactive** (`RESOLVCONF=false`); `/etc/issue` `eBlocker OS 4.6.4.20261224160745`; only `eblocker-crypto-2.9.8.jar` (71,674 B); SSL key inventory pre 3 files (SHA `63e5b47f…16e5`), post=final 8 files (SHA `2ab44077…ad2a`); QUIC pre-SSL **inactive/dead**, `ConditionResult=no`, `NRestarts=0`, no UDP `:3140` listener, `missingCa=0`, 0 restart-loop/journal-flood lines, path unit enabled/active; after `ssl-enable` automatic start via PathChanged/Condition in **0.32 s** (`NRestarts=0`, UDP `:3140`); HTTPS Shield defaults `OFF/false/OFF`, VirusTotal `NONE`; UI 4.6.4 markers (Release 4.6.4, `v4.6.4`, Shedowe Edition, 4 categories/15 topics, badge CSS `var(--eb-accent-hover,#a83c00)`, `6.34:1`, no `about-1.png`/`volunteer_activism`, old 4.6.3/4.6.2/4.6.1/4.6.0 titles 0) |
| Hardening (QUIC/Squid) | **15/15** pre, **17/17** post, **17/17** final: pre-SSL QUIC skip + no UDP listener/restart loop; path watcher trigger + automatic start after `ssl-enable` (0.32 s); Squid postinst has keystore guard, exactly one `deb-systemd-invoke restart squid.service`, no `_dh_action`/`start` block, placeholder `http_port 3128` + marker, no `default.conf`; unit `Requires`/`After=certvalidator`, `wait-for-certvalidator`, `Restart=on-failure`, helper executable; `squid -k parse` RC 0; template/config active `acl ipv4clients src ipv4` (1×), 0 active `0.0.0.0/0`, `ssl_bump splice macsslport ipv4clients`; Squid active/running post/final `NRestarts=0`; UDP `:3140` post/final; 0 failed units |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, **eblocker-quic-proxy**, **eblocker-quic-proxy.path**, eblocker-lists-version, qemu-guest-agent, networking, arpread, arpwrite, tor@eblocker active/running; listeners 3000/3443, 8080/3128/3130/3132, 5300, 127.0.0.1:5354/5355 (Unbound), 127.0.0.1:3129 (TLS forwarder), UDP `*:3140` (QUIC proxy), 127.0.0.1:7443 (certvalidator), 6379; `NRestarts=0`/`ExecMainStatus=0` for icapserver, Squid, Certvalidator, CoreDNS, Unbound, TLS forwarder and QUIC proxy; 0 kernel/icapserver/journal OOM; Java `-Xmx2000m`/FORK/ExitOnOutOfMemoryError; Redis lists `20261224161043`, pub/sub `arp:in/ip6:in/features:in/dhcp:in` = 1/1/1/1; `unbound-checkconf` OK; TLS-forwarder `127.0.0.1:3129` only, `-fingerprint chrome`, `GOMEMLIMIT=128MiB`, `Before=squid.service`; QUIC unit `After=icapserver.service`, `User/Group=icapd`, `GOMEMLIMIT=128MiB`, MemoryHigh/Max 192/256 MiB, `ProtectSystem=strict`; `configuration.properties` `quic.proxy.port=3140`, `proxyHTTPSMacPort=3132`, `proxyHTTPSPort=3130`; Squid 7.8 `squid -k parse` RC 0 |
| Lists / APT | Redis `lists-version=20261224161043` = package timestamp; UI shows app `4.6.4`, lists version `2026-12-24-16-10-43`, `No updates available`; `apt-get update` exit 0 pre/post, checked package policies `Installed == Candidate`, `dist-upgrade` 0 `Inst`; host APT repo `gpgv` OK, binary-amd64/arm64 24 stanzas each (41 unique pool files), 41/41 byte-identical to release, local CA + ZeroSSL endpoints HTTP 200 `verify=0` |
| 4.6.4 UI / features (pre/post) | **Branding/About/Legal/HelpCenter 14/14** pre+post (Shedowe Edition, 6 core features, no team image, About/Legal/Sidebar/HelpCenter donation-free EN/DE, offline HelpCenter 4 categories/15 topics, search/empty state, no iframe/external docs); **toolbar badge contrast 2/2** pre+post (6.34:1 light+dark, `rgb(255,255,255)` on `rgb(168,60,0)`, `--eb-accent-hover=#a83c00`, screenshots); **Splash/Message-Center 4.6.4 PASS** pre+post (3 highlights, link `releases/tag/v4.6.4`, no old titles/links); **UI-Navigation 42/42** pre+post; Update-UI post (`4.6.4`, lists `2026-12-24-16-10-43`, `CHECK NOW`, `No updates available`, API `projectVersion=4.6.4`, `updatesAvailable=false`, `updateablePackages=[]`, `listsPacketVersion=20261224161043`); UI 61/61 pre, 63/63 post; 21 screenshots; no console/HTTP errors |
| System / API / Shield defaults | **System suite 47/47** pre and post (API smoke **23/23**, HTTPS Shield defaults **4/4** `OFF/false/OFF`, VirusTotal key API **11/11** `configured=false`/`source=NONE`, APT **5/5**, CoreDNS **4/4** normal resolution + canary `use-application-dns.net` + provider canary `dns.google`); `ERR_ICAP_FAILURE` 7,712 B SHA `bee969c3…54b8` and `arp_read` 18,792 B SHA `eb305432…6866` unchanged; `unbound-checkconf` OK; Tor 0.4.9.18 active; Unbound 1.26.3 on `127.0.0.1@5354` forwarding to `127.0.0.1@5355`; `unbound-resolvconf` masked/inactive |
| Real reboot / persistence | QGA reboot old boot ID `5bf51cac-6eef-485e-b54c-4920767e1b8d` → **`2920f4ea-d5d7-4552-8db9-554862ac101b`**, QGA/systemd `running` after 9.7 s, HTTP+HTTPS `/settings/` 200 after 30.7 s / 34.0 s; post-reboot firstboot **20/20**; packages/lists/services/listeners unchanged; post=final guest baseline **143/143**; Squid/QUIC/CoreDNS/Certvalidator/Unbound/TLS-Forwarder `NRestarts=0`; UDP `:3140`; 0 failed units/OOM; SSL key inventory post=final identical (8 files, SHA `2ab44077…ad2a`) |
| Final cleanup / evidence | Run-2 overlay `vm464pre2-20261224` and Run-1 overlay `vm464fin-20261224` purged; ports 22430/26500–26502/26600–26602 free; host `eblocker.box` entry removed (`/etc/hosts` byte-identical); no QEMU/Loop/Device-Mapper leftovers; temp dirs removed; build/verify scripts archived under evidence `scripts/`; 4.6.4 image SHA before/after boot identical; 4.6.3/4.6.2/4.6.0/4.2.0 VM images, base image and RPi images unchanged; `images/SHA256SUMS` 12/12 OK, RPi `SHA256SUMS` 6/6 OK; secret scan (252 files) 0 hits, 0 forbidden key/capture files; evidence `/var/lib/eblocker-vm/evidence/4.6.4/vm-image-final/` |

Notes/limits for the 4.6.4 Run 2:

- **Run 1 / Squid first-boot timing (transparently archived):** in the first
  cold boot of Run 1, Squid started at 17:50:43, `wait-for-certvalidator`
  waited 60 s and timed out at 17:51:44 because Certvalidator Java logged its
  first configuration line at 17:51:46 (~67 s after process start) and bound
  7443 at 17:51:47; systemd restarted Squid via `Restart=on-failure` after
  5 s, Squid was active/running at 17:52:03 (`NRestarts=1`, `Result=success`,
  `ExecMainStatus=0`, 0 failed units), and after reboot `NRestarts=0`. This
  is not a fresh-install deadlock but a timing timeout on a slow first
  Certvalidator initialization; wait helper and restart path worked as
  designed. In Run 2 (canonical) Squid was already clean (`NRestarts=0`) from
  cold boot. Residual risk: on very slow/overloaded hosts Certvalidator may
  exceed 60 s and cause one self-healing Squid restart. Run-1 evidence is
  archived in full under `backup/run1-vm464fin-20261224/`.
- **Run-1 baseline check fix (harness only):** the first pre-baseline
  expected 0 files in `keys/ssl/`, but pre-SSL `registration-truststore.jks`
  legitimately exists; the corrected check requires `eblocker.cert` and
  `eblocker.key` to be absent (`json/hardening-pre.json` 15/15, Run-2
  pre-baseline 140/140). No product change.
- **QUIC Path-Unit journal:** systemd does not log a separate
  "Triggering..." line for the PathChanged trigger (`j_trigger=0`); the
  automatic start is proven by `Triggers=eblocker-quic-proxy.service`,
  `enabled/active`, pre-SSL skip (`ConditionPathExists`), start timestamp
  directly after `ssl-enable`, no manual restarts, `NRestarts=0` and UDP
  `:3140`. The check requires `enabled/active`, not SubState `waiting` vs
  `running` (Path-SubState pre `waiting`, after trigger `running`).
- **SHA256SUMS merge:** the unchanged repo script rewrites
  `images/SHA256SUMS` with only the 3 new lines; the 9 retained lines were
  restored from `build/pre-images-SHA256SUMS.txt` and the 3 new 4.6.4 lines
  appended (`build/post-build-SHA256SUMS.txt`, 12 lines, 12/12 OK). Repo
  script untouched.
- **RPi auto-expand is RPi-specific:** the VM image uses the Debian cloud
  base and does not contain `eblocker-expand-root`; that mechanism is verified
  on the separate 4.6.4 RPi image (`500 OK/0 FAIL`, auto-expand loop test
  PASS) and Pi 4 live (258/258 + E2E 20/1/0); no hardware boot of the 4.6.4
  RPi image file. VM 106 live 4.6.4 passed 43/43.
- **Verification scope:** the fresh-overlay task verified build, artifacts,
  pre/post fresh boot, versions, services/ports, hardening (QUIC pre-SSL skip
  and auto start; Squid guard/template ACL), UI 4.6.4 markers/About/Legal/
  Help/badge/Splash/Message Center, navigation, Update UI, system suite,
  reboot/persistence and cleanup. The full feature matrix (HTTPS-Shield live
  requests, QUIC/HTTP3 live, Backup v7, Secure DNS, PR-#492 picker live, E2E)
  is covered by the VM106 4.6.4 live evidence
  (`/var/lib/eblocker-vm/evidence/4.6.4/vm106-final/REPORT.md`) and
  statically in the RPi offline image; it was not repeated in this overlay
  run. 4.5.x feature limits (SNI-only QUIC, no WebTransport/WebSocket-over-H3/
  0-RTT, 16 MiB request body cap, IP-based session mapping, ZIP recursion only
  for ZIP, VirusTotal hash-only/opt-in, Twitch native/legacy synthetic
  checks) remain documented in §6.
- **No secrets:** synthetic VirusTotal test key only in process/Redis and
  deleted afterwards, never logged/saved; no root passwords/keys in
  evidence; secret scan clean (252 files); no packet captures.
- **Retention:** 4.6.3/4.6.2/4.6.0/4.2.0 VM images, base image and RPi
  images were not deleted/overwritten; 4.6.4 VM images newly added; context
  folder updated to 4.6.4 VM qcow2 + RPi 4.6.4 + legacy 4.2.0 VM/RPi copies
  with a 4-line `SHA256SUMS` (4/4 OK); superseded 4.6.3 context copies
  removed.

### Historical 4.6.3 verification (build `4.6.3.20261224050112`)

The final 4.6.3 VM image was built with a temporary external copy of
`tools/vm/build-vm-image.sh` (repo unchanged; harness-only fixes for the
known SSH timeout, cloud-init wait, OpenSSH backports dist-upgrade,
build-only Squid `policy-rc.d` and pre-finalization QUIC listener check
before CA creation; attempts 1/2 failed in the harness, attempt 3 succeeded
with `TMPDIR` on NVMe; see §2/§6) and verified on a fresh disposable 4 GB
overlay (`vm463fin-20261224`, 2 vCPU, 4096 MiB RAM, QEMU user-mode
networking, base port 26500, MAC `52:54:00:eb:d9:63`, test device
`device:52550a000232` / `10.0.2.50` / `52:55:0a:00:02:32`, base image
read-only); the overlay and VM were stopped/purged, the base image sha256
remained unchanged
(`bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`).
Overall result: **PASS, 694/694 checks, 0 FAIL**. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.3/vm-image-final/REPORT.md`.

| Area | Historical 4.6.3 result (final build `4.6.3.20261224050112`) |
| --- | --- |
| Artifact checks | qcow2/VDI/VMDK standalone 9 GiB virtual disk (`9,663,676,416` B); `sha256sum -c SHA256SUMS` 9/9 OK (4.6.3 + retained 4.6.2 + retained 4.6.0); `qemu-img check` exit 0 for all formats; 4.6.2/4.6.0/legacy 4.2.0 VM hashes and base image unchanged; 4.5.2 VM files removed earlier; context `SHA256SUMS` 4 lines OK (VM 4.6.3 qcow2, VM 4.2.0 qcow2, RPi 4.6.3, RPi 4.2.0), superseded context copies 4.5.2 qcow2 and RPi 4.5.2 removed; RPi retention 4.6.3 + 4.6.2 + 4.6.0 + 4.5.2 + 4.2.0 (`rpi/SHA256SUMS` 5/5 OK) |
| First boot / packages | **21/21** first-boot checks pre-reboot (boot ID `e342f22f-5605-422a-88e2-61ac5f6ca70b`), **20/20** post-reboot (`--allow-ssl-enabled`, boot ID `d0687b8b-9531-4b8a-9ecb-00b3154ef5db`); guest-state baseline **132/132** pre, **138/138** post, **138/138** final; systemd `running`, **0 failed units**; **408** packages; app `4.6.3.20261224050112`, lists `3.1.0~daily+20261224050524`, CoreDNS `0.9-8` (CoreDNS 1.15.0 / Go 1.27.5), Unbound `1.26.3-0+deb12u0.eblocker1`, Tor `0.4.9.18-1+deb12u0.eblocker1`, Squid/Squid-common `7.8-1+eblocker2`, network-tools `2.4.5`, OpenSSH client/common `1:10.6p2-1+deb12u0.eblocker1`; **no `sshd`**/no `/etc/ssh`; kernel `6.1.0-59-cloud-amd64`; `unbound-resolvconf` **masked/inactive** (`RESOLVCONF=false`), first-boot keystore active pre / inactive post; only `eblocker-crypto-2.9.8.jar` (71,674 B); `/etc/issue` `eBlocker OS 4.6.3.20261224050112`; `ERR_ICAP_FAILURE` 7,712 B SHA-256 `bee969c3…54b8`; `arp_read` 18,792 B SHA-256 `eb305432…6866`; QUIC proxy dispatcher + static amd64/arm64 binaries + unit enabled; Squid template/config active `acl ipv4clients src ipv4` (no active `0.0.0.0/0`, 0 boot-race/ACL warnings); HTTPS Shield defaults `OFF/false/OFF`, VirusTotal `NONE`; UI 4.6.3 markers (Release 4.6.3, `v4.6.3`, Shedowe Edition, 4 categories/15 topics, badge CSS `var(--eb-accent-hover,#a83c00)`, no `about-1.png`/`volunteer_activism`); SSL key inventory pre 3 files (SHA `3d42c3d6…e703`), post=final 8 files (SHA `c81f618e21acca7e20f5394c70abca100fc116d31d7a79d863498ff2d7d9a81d`); fresh-image note: before SSL/CA creation `eblocker-quic-proxy` had **62** restarts / **63** Missing-CA journal lines (0 failed units, no UDP listener), after `ssl-enable` + clean restart `active/running` `NRestarts=0` UDP `:3140`, post/final `missingCa=0` |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, **eblocker-quic-proxy**, eblocker-lists-version, qemu-guest-agent, networking, arpread, arpwrite, tor@eblocker active; listeners 3000/3443, 8080/3128/3130/3132, 5300, 127.0.0.1:5354 (Unbound tcp/udp), 127.0.0.1:3129 (TLS forwarder), UDP `*:3140` (QUIC proxy), 127.0.0.1:7443 (certvalidator), 6379; `NRestarts=0`/`ExecMainStatus=0` for icapserver, Squid, Certvalidator, CoreDNS, Unbound, TLS forwarder and QUIC proxy; 0 kernel/icapserver/journal OOM; Java `-Xmx2000m`/FORK/ExitOnOutOfMemoryError; Redis lists `20261224050524`, pub/sub `arp:in/ip6:in/features:in/dhcp:in` = 1/1/1/1; `unbound-checkconf` OK; TLS-forwarder `127.0.0.1:3129` only, `-fingerprint chrome`, `GOMEMLIMIT=128MiB`, `Before=squid.service`; QUIC unit `After=icapserver.service`, `User/Group=icapd`, `GOMEMLIMIT=128MiB`, MemoryHigh/Max 192/256 MiB, `ProtectSystem=strict`; `configuration.properties` `quic.proxy.port=3140`, `proxyHTTPSMacPort=3132`, `proxyHTTPSPort=3130`, `Implementation-Version=4.6.3`; Squid 7.8 `squid -k parse` RC 0 |
| Lists / APT | Redis `lists-version=20261224050524` = package timestamp; UI shows app `4.6.3`, lists version `2026-12-24-05-05-24`, `No updates available`; `apt-get update` exit 0 pre/post, checked package policies `Installed == Candidate`, `dist-upgrade` 0 `Inst`; host APT repo `gpgv` OK, binary-amd64/arm64 24 stanzas each (41 unique pool files), 41/41 byte-identical to release, local CA + ZeroSSL endpoints HTTP 200 `verify=0` |
| 4.6.3 features (pre/post) | **Branding/About/Legal/HelpCenter 14/14** pre+post (Shedowe Edition, 6 core features, no team image, About/Legal/Sidebar/HelpCenter donation-free EN/DE, offline HelpCenter 4 categories/15 topics, search/empty state, no iframe/external docs); **toolbar badge contrast 2/2** pre+post (6.34:1 light+dark, `rgb(255,255,255)` on `rgb(168,60,0)`, `--eb-accent-hover=#a83c00`, screenshots); **Splash/Message-Center 4.6.3 PASS** pre+post (3 highlights, link `releases/tag/v4.6.3`, no old titles/links); **UI-Navigation 42/42** pre+post; Update-UI post (`4.6.3`, lists `2026-12-24-05-05-24`, `CHECK NOW`, `No updates available`, API `projectVersion=4.6.3`, `updatesAvailable=false`); 21 screenshots; no console/HTTP errors |
| System / API / Shield defaults | **System suite 46/46** pre and post (API smoke **23/23**, HTTPS Shield defaults **4/4** `OFF/false/OFF`, VirusTotal key API **11/11** with synthetic key never logged, APT **5/5**, CoreDNS **3/3** normal resolution + canary `use-application-dns.net` + provider canary `dns.google`); `ERR_ICAP_FAILURE`/`arp_read` unchanged; `unbound-checkconf` OK; Tor 0.4.9.18 active |
| Real reboot / persistence | QGA reboot old boot ID `2cb50789…` → **`d0687b8b-9531-4b8a-9ecb-00b3154ef5db`** (initial pre boot ID `e342f22f…`); QGA/systemd `running` after 17 s, HTTP+HTTPS `/settings/` 200 after 41.5 s / 27.4 s; post-reboot firstboot **20/20**; packages/lists/services/listeners unchanged; post=final guest baseline **138/138**; `squid_boot_race=0`, `missingCa=0`, 0 failed units/OOM; SSL key inventory post=final identical (8 files, SHA `c81f618e…9a81d`) |
| Final cleanup / evidence | Verification VM `vm463fin-20261224` purged; ports 26500–26502/22430 free; host `eblocker.box` entry removed (`/etc/hosts` byte-identical); no QEMU/Loop/Device-Mapper leftovers; temp dirs removed; build/verify scripts archived under `scripts/`; 4.6.3 image SHA before/after boot identical; 4.6.2/4.6.0/4.2.0 VM images, base image and RPi 4.6.3 image unchanged; `images/SHA256SUMS` 9/9 OK, RPi `SHA256SUMS` 5/5 OK; secret scan (184 files) 0 hits, 0 forbidden key/capture files; evidence `/var/lib/eblocker-vm/evidence/4.6.3/vm-image-final/` |

Notes/limits for this run:

- **Build/harness iterations (no product defect):** build attempt 1 failed on
  a transient SSH keepalive drop (`ServerAliveCountMax=2`), attempt 2 on
  host `/tmp` full during VDI conversion; attempt 3 succeeded with
  `ServerAliveCountMax=6` and `TMPDIR` on NVMe. The first pre-UI run with IP
  SNI got `400 Invalid SNI`; with temporary `/etc/hosts` entry
  `127.0.0.1 eblocker.box` and `BASE=https://eblocker.box:26501` all pre/post
  UI runs passed. The reboot test relay under `/run` was restarted after
  reboot. Repo remained clean (`HEAD=1631feed`).
- **RPi auto-expand is RPi-specific:** the VM image uses the Debian cloud
  base and does not contain `eblocker-expand-root`; that mechanism is
  verified on the separate 4.6.3 RPi image (`465 OK/0 FAIL`, loop test PASS)
  and Pi 4 live (250/250); no hardware boot of the RPi image file.
- **Badge contrast fix:** CSS rule in the settings bundle and
  `--eb-accent-hover`/`a83c00` in all 5 bundles, `6.34:1`/`3.80:1` markers,
  regression test in tag `v4.6.3`; live 6.34:1 in light and dark. No
  separate UI test build needed/embedded in the image.
- **Donation-link scope:** About/Legal/Sidebar/HelpCenter are live
  donation-free in EN/DE. Historical shared-locale strings on other
  surfaces (e.g. Splash-Outro) remain (`ui_legacy_donate_urls=50`,
  `ui_sidebar_cta=5` static), documented as outside the 4.6.3 scope.
- **Feature scope / limits:** this VM-image task verified build, artifacts,
  fresh boot, versions, services (Squid/CoreDNS/Certvalidator/Unbound/TLS
  forwarder/QUIC proxy), UI markers/About/Legal/Help/badge/Splash/Message
  Center, navigation, Update UI, system suite, real reboot/persistence and
  cleanup. The full 4.6.0 feature matrix (HTTPS-Shield live requests,
  QUIC/HTTP3 live, Backup v7, Secure DNS, PR-#492 picker live, E2E) is
  covered by the parallel VM106 4.6.3 live evidence
  (`/var/lib/eblocker-vm/evidence/4.6.3/vm106-final/REPORT.md`) and
  statically in the RPi offline image; it was not repeated in this fresh VM
  overlay run. TLS-forwarder/TCP/ICAP, ZIP, Twitch, QUIC live runs are
  covered by that VM106/RPi evidence; 4.5.x feature limits (SNI-only QUIC,
  no WebTransport/WebSocket-over-H3/0-RTT, 16 MiB request body cap, IP-based
  session mapping, ZIP recursion only for ZIP, VirusTotal hash-only/opt-in,
  Twitch native/legacy synthetic checks) remain as documented in §6.
- **No secrets:** synthetic VirusTotal test key only in process/Redis and
  deleted afterwards, never logged/saved; no root passwords/keys in
  evidence; secret scan clean; no packet captures.
- **Retention:** 4.6.2/4.6.0/4.2.0 VM images, base image and RPi images were
  not deleted/overwritten; 4.6.3 VM images newly added. Context folder
  updated to 4.6.3 VM qcow2 + RPi 4.6.3 + legacy 4.2.0 VM/RPi copies with a
  4-line `SHA256SUMS` (4/4 OK); superseded 4.5.2 context copies removed.

### Historical 4.6.2 verification (build `4.6.2.20261223222240`)

Historical record of the 4.6.2 release; superseded by the 4.6.4/4.6.3
verifications above. VM images `eblocker-vm-4.6.2.20261223222240-amd64.{qcow2,vdi,vmdk}`
(1,320,026,112 B `d3544087…8e53`; 3,053,490,688 B `14078abf…092e`;
1,286,705,152 B `888abdf9…c6d5`) remain retained. Fresh-overlay verification
**PASS** on `vm462fin-20261224`: firstboot **21/21** pre and **20/20** post,
guest-state **131/131** pre and **137/137** post/final, 408 packages, kernel
`6.1.0-59-cloud-amd64`, 0 failed units/0 OOM, system suite **46/46** pre/post,
UI branding/About/Legal/HelpCenter **14/14**, navigation 42/42, Splash/Message
Center 4.6.2, real reboot/persistence and cleanup; the 4.6.2 Pi 4 live run
passed **347/348 checks, 1 FAIL** (toolbar badge contrast 3.8:1, fixed in
4.6.3), VM 106 4.6.2 passed **39/39**. Details in
`/var/lib/eblocker-vm/evidence/4.6.2/vm-image-final/REPORT.md`.

### Historical 4.6.0 verification (build `4.6.0.20261223171545`)

Historical record of the 4.6.0 release; superseded by 4.6.4/4.6.3/4.6.2. VM images
`eblocker-vm-4.6.0.20261223171545-amd64.{qcow2,vdi,vmdk}` (1,280,245,760 B
`c2f150b2…2990`; 2,964,361,728 B `83ac84b7…d647`; 1,246,587,904 B
`fb38ff3e…f463`) remain retained. Fresh-overlay verification **PASS** on
`vm460fin-20261223`: firstboot **21/21** pre and **20/20** post,
guest-state invariants **170/170** pre and **171/171** post/final, 408
packages, system suite **51/51**, PR #492 API 16/16 + UI 12/12, GitHub-CORS
dynamic-import protocol 20/20 + browser PASS, backports Unbound 1.26.3/Tor
0.4.9.18/OpenSSH 10.6p2, real reboot/persistence and cleanup; the only
post-reboot drift was an external parallel 4.6.1 APT sync. Pi 4 live 4.6.0
passed **209/209**, VM 106 4.6.0 **48/48**. Details in
`/var/lib/eblocker-vm/evidence/4.6.0/vm-image-final/REPORT.md`.

### Historical 4.5.2 verification (build `4.5.2.20261223155000`)

Historical record of the 4.5.2 release; superseded by the 4.6.4/4.6.3 verification
above.

The final 4.5.2 VM image was built with a temporary external copy of
`tools/vm/build-vm-image.sh` (repo unchanged; harness-only fixes for the
known SSH timeout, cloud-init wait and pre-finalization QUIC listener check
before CA creation; see §2/§6) in the first attempt and verified on a fresh
disposable 4 GB overlay (`vm452fin-20261223`, 2 vCPU, 4096 MiB RAM, QEMU
user-mode networking, base port 26400, MAC `52:54:00:eb:d9:02`, test device
`10.0.2.50` / `52:55:0a:00:02:32`, base image read-only); the overlay and VM
were stopped/purged, the base image sha256 remained unchanged
(`bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`), and no
other VM, container or test device was rebooted/updated by this image task.
Evidence: `/var/lib/eblocker-vm/evidence/4.5.2/vm-image-final/REPORT.md`.

| Area | Result (final build `4.5.2.20261223155000`) |
| --- | --- |
| Artifact checks | qcow2/VDI/VMDK standalone 9 GiB virtual disk; `sha256sum -c SHA256SUMS` OK; `qemu-img check` exit 0 for all formats; 4.2.0 images retained and hashes unchanged; superseded 4.5.1.20261223032248 VM files removed; context `SHA256SUMS` 4 lines OK (VM 4.5.2 qcow2, VM 4.2.0 qcow2, RPi 4.5.2, RPi 4.2.0), superseded context copies 4.5.1 qcow2 and RPi 4.5.1 removed; RPi 4.5.0 removed from product directory, 4.5.1/4.2.0 retained |
| First boot / packages | **21/21** first-boot checks pre-reboot (boot ID `4385f799-b5d9-4232-bb28-73e4a660236d`), **20/20** post-reboot (`--allow-ssl-enabled`, boot ID `2414cb1c-5ae8-4d61-8244-c5768606c3ba`); guest-state invariants **160/160** pre and **161/161** post/final; systemd `running`, **0 failed units**; **411** packages; app `4.5.2.20261223155000`, lists `3.1.0~daily+20261223155209`, CoreDNS `0.9-7`, Unbound/Unbound-Anchor `1.17.1-2+deb12u4`, dns-root-data `2024071801~deb12u1`, Squid `7.2-2`, network-tools `2.4.5`; `unbound-resolvconf` **masked/inactive** (`RESOLVCONF=false`), first-boot keystore active pre / inactive post; only `eblocker-crypto-2.9.8.jar` (71,674 B); `/etc/issue` `eBlocker OS 4.5.2.20261223155000`; `ERR_ICAP_FAILURE` 7,712 B SHA-256 `bee969c3…54b8`; `arp_read` 18,792 B SHA-256 `eb305432…6866`; QUIC proxy dispatcher + static amd64/arm64 binaries + unit enabled; Squid template/config active `acl ipv4clients src ipv4` (no active `0.0.0.0/0`, 0 warnings); VirusTotal key absent/defaults disabled; UI release `theme-init.js` + 11 JS/CSS status-filter/dark-mode/GitHub markers; JAR `HttpsShieldSupport.isFirstPartyAssetScriptRequest`/`github.githubassets.com`; raw `logErrorCount` 85 (62 intended HTTP-400 validation tests, 6 `squid_reconfigure`, rest known boot-race/session messages), invariant categories 0; fresh-image note: before SSL/CA creation `eblocker-quic-proxy` had **61** Missing-CA start attempts (0 failed units, no UDP listener), after `ssl-enable` + restart `active/running` `NRestarts=0` UDP `:3140`, after reboot with persisted CA 0 Missing-CA attempts |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, **eblocker-quic-proxy**, eblocker-lists-version, qemu-guest-agent, networking, arpread, arpwrite, tor@eblocker active; listeners 3000/3443, 8080/3128/3130/3132, 5300, 127.0.0.1:5354 (Unbound tcp/udp), 127.0.0.1:3129 (TLS forwarder), UDP `*:3140` (QUIC proxy), 127.0.0.1:7443 (certvalidator), 6379; `NRestarts=0`/`ExecMainStatus=0` for icapserver, Squid, Certvalidator, CoreDNS, Unbound, TLS forwarder and QUIC proxy; 0 kernel/icapserver OOM; Java `-Xmx2000m`/FORK/ExitOnOutOfMemoryError; Redis lists `20261223155209`, pub/sub `arp:in/ip6:in/features:in/dhcp:in` = 1/1/1/1; `ipset malware` 22,748; `unbound-checkconf` OK; TLS-forwarder `127.0.0.1:3129` only, `-fingerprint chrome`, `GOMEMLIMIT=128MiB`, `Before=squid.service`; QUIC unit `After=icapserver.service`, `User/Group=icapd`, `GOMEMLIMIT=128MiB`, MemoryHigh/Max 192/256 MiB, `ProtectSystem=strict`; `configuration.properties` `quic.proxy.port=3140`, `proxyHTTPSMacPort=3132`, `proxyHTTPSPort=3130`, `Implementation-Version=4.5.2`; Squid `squid -k parse` RC 0 |
| Lists / APT | Redis `lists-version=20261223155209` = package timestamp; UI shows app `4.5.2`, lists version `2026-12-23-15-52-09`, `No updates available`; `apt-get update` exit 0 pre/post, all 12 package policies `Installed == Candidate`, `dist-upgrade` simulation/parse PASS; host APT repo `gpgv` OK, binary-amd64/arm64 9 packages each, 12 local/pool files byte-identical, local CA + ZeroSSL endpoints HTTP 200 `verify=0` |


| 4.5.2 features (pre/post) | **Statusfilter:** API 6 domains/counters/pattern promotion, UI EN/DE labels All (6)/Allowed (2)/Partially blocked (2)/Blocked (2), filter/search AND, empty state, selection over filters, bulk allow on hidden row, restore (screenshots `status-filter-*`); **PASS** pre/post. **Dark Mode:** all 5 SPAs light/dark, cookie across ports, localStorage fallback, 7-step system, early `/theme-init.js` before Vue render, 3 contrast runs min **4.71:1**, 0 bright surfaces/low-contrast, DE labels; **PASS** pre/post, 28 screenshots. **GitHub-CORS (protocol):** OFF 200; STANDARD first-party asset script 200 without CORS block; tracker/spoofed/non-asset host 307 `about:blank` no ACAO; Origin log 40 entries, 0 blocked tags seen, 0 allowed tags missing; **PASS** pre/post (real-browser dynamic imports still open per VM106/Pi) |
| HTTPS Shield / UI / UI 4.5.2 | **PASS** pre/post: defaults `OFF/false/OFF`; invalid API probes HTTP 400; HTTPS Shield live **18/18** (58 requests) incl. Features 1–3, ZIP 9 checks, Twitch native 3, 4.4.1 KPSDK/HTML-EICAR, GitHub-CORS; **QUIC/HTTP3-MITM 14/14** (11 requests, 9 handshakes/6 leaves, 5 origin sightings); UI 4.5.2 Splash/Message-Center/Lizenz/Update/Shield EN/DE, 3 highlights + `v4.5.2` link, no old 4.5.1/4.5.0 text/link; navigation **38/38**; functional UI **6/6**; API smoke **13/13**; E2E **20 pass/1 skip/0 fail**; no console/HTTP errors |
| Regression / ICAP / Backup | VirusTotal key API **11/11** pre/post (8×400, PUT/GET/DELETE, no restart/leak); Backup v7 **15/15** pre/post (format 7/schema 48, 10.948/10.961 B, wrong PW 400, no import, VT key encrypted); Secure DNS **8/8**; CoreDNS **6/6**; port-853 **5/5**; ICAP OPTIONS **5/5 / 300/300** pre/post (32 threads, 0 rejected; p95 3.8–4.9 ms pre / 7.5–62 ms post); TLS-forwarder unit/live 200/400 PASS; filter smoke **5/5** pre/post; `ERR_ICAP_FAILURE` 7,712 B unchanged; `arp_read`/system/POST checks PASS |
| Real reboot / persistence | QGA reboot boot ID `4385f799…` → `2414cb1c-5ae8-4d61-8244-c5768606c3ba` (~24.8 s); firstboot **20/20**; 9 SSL key files hashes/modes identical pre/post (`allEqual=true`); packages/lists/services/listeners unchanged; HTTPS Shield `STRICT/true/STRICT` persisted pre-reboot then reset OFF; VirusTotal UI key persisted `configured=true/source=UI` then deleted to NONE; DNS baseline custom `[1.1.1.1, 9.9.9.9]`; recorder cleanup PASS; final guest state **161/161**; 0 failed units/OOM |
| Final cleanup / evidence | Host test origin/loopback alias/ports/hosts cleaned; guest test CA/alias/DNAT/fixtures/keys removed; base image hash unchanged; 4.2.0 and 4.5.2 VM hashes verified; 4.5.1 VM files removed; evidence secret scan clean; context folder not modified by this task (external unrelated `Corefile` left untouched); evidence `/var/lib/eblocker-vm/evidence/4.5.2/vm-image-final/REPORT.md` |


### Historical 4.5.1 verification (build `4.5.1.20261223032248`)

Historical record of the 4.5.1 release; superseded by the 4.5.2 verification above.
The final 4.5.1 VM image was built with a temporary external copy of
`tools/vm/build-vm-image.sh` (repo unchanged; harness-only fixes for the
known SSH timeout, cloud-init wait and pre-finalization QUIC listener check
before CA creation; see §2/§6) in the first attempt and verified on a fresh
disposable 4 GB overlay (`vm451fin-20261223`, 2 vCPU, 4096 MiB RAM, QEMU
user-mode networking, base port 26400, MAC `52:54:00:eb:d9:01`, test device
`10.0.2.50` / `52:55:0a:00:02:32`, base image read-only); the overlay and VM
were stopped/purged, the base image sha256 remained unchanged
(`bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`), and no
other VM, container or test device was rebooted/updated by this image task.
Evidence: `/var/lib/eblocker-vm/evidence/4.5.1/vm-image-final/REPORT.md`.

| Area | Result (final build `4.5.1.20261223032248`) |
| --- | --- |
| Artifact checks | qcow2/VDI/VMDK standalone 9 GiB virtual disk; `sha256sum -c SHA256SUMS` OK; `qemu-img check` exit 0 for all formats; 4.2.0 images retained and hashes unchanged; superseded 4.5.0.20261222192856 VM files removed; context `SHA256SUMS` 4 lines OK (VM 4.5.1 qcow2, VM 4.2.0 qcow2, RPi 4.5.1, RPi 4.2.0), superseded context copies 4.5.0 qcow2 and RPi 4.5.0 removed; RPi 4.4.1 removed from product directory, 4.5.0/4.2.0 retained |
| First boot / packages | **21/21** first-boot checks pre-reboot (boot ID `19a25885-a234-4945-945b-657ecd6a2793`), **20/20** post-reboot (`--allow-ssl-enabled`, boot ID `d6089dca-2113-4fb1-9066-35277fb81542`); guest-state invariants **123/123** pre/pre-reboot and **127/127** post/final; systemd `running`, **0 failed units**; **411** packages; app `4.5.1.20261223032248`, lists `3.1.0~daily+20261223032737`, CoreDNS `0.9-7`, Unbound/Unbound-Anchor `1.17.1-2+deb12u4`, dns-root-data `2024071801~deb12u1`, Squid `7.2-2`, network-tools `2.4.5`; `unbound-resolvconf` **masked/inactive** (`RESOLVCONF=false`), first-boot keystore active pre / inactive post; only `eblocker-crypto-2.9.8.jar` (`cdb446e8…bdc9`, 71,674 B matching the canonical 4.5.1 app package deb/VM/RPi image; content identical to 4.5.0 jar `607cf604…4952`, only ZIP timestamp differs); `/etc/issue` `eBlocker OS 4.5.1.20261223032248`; `ERR_ICAP_FAILURE` template 7,712 B SHA-256 `bee969c3…54b8` = repo source; `arp_read` 18,792 B SHA-256 `eb305432…6866`; QUIC proxy dispatcher + static amd64/arm64 binaries + unit enabled; Squid template/config `https_port 3132 … name=macssl` with active `acl ipv4clients src ipv4` (no active `0.0.0.0/0` ACL rule, 0 Squid `0.0.0.0/0` warnings); VirusTotal key absent/defaults disabled; fresh-image note: before SSL/CA creation `eblocker-quic-proxy` had 32 Missing-CA start attempts (0 failed units, no UDP listener), after `ssl-enable` + restart `active/running` `NRestarts=0` UDP `:3140`; after reboot with persisted CA 0 Missing-CA attempts and no restarts |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, **eblocker-quic-proxy**, eblocker-lists-version, qemu-guest-agent, networking, arpread, arpwrite, tor@eblocker active; listeners 3000/3443, 8080/3128/3130/3132, 5300, 127.0.0.1:5354 (Unbound tcp/udp), 127.0.0.1:3129 (TLS forwarder), UDP `*:3140` (QUIC proxy), 127.0.0.1:7443 (certvalidator), 6379; `NRestarts=0`/`ExecMainStatus=0` for icapserver, Squid, Certvalidator, CoreDNS, Unbound, TLS forwarder and QUIC proxy; 0 kernel/icapserver OOM; Java `-Xmx2000m`/FORK/ExitOnOutOfMemoryError; Redis lists `20261223032737`, pub/sub `arp:in/ip6:in/features:in/dhcp:in` = 1/1/1/1; `ipset malware` 22,748; `unbound-checkconf` OK; TLS-forwarder `127.0.0.1:3129` only, `-fingerprint chrome`, `GOMEMLIMIT=128MiB`, `Before=squid.service`; QUIC unit `After=icapserver.service`, `User/Group=icapd`, `GOMEMLIMIT=128MiB`, MemoryHigh/Max 192/256 MiB, `ProtectSystem=strict`; `configuration.properties` `quic.proxy.port=3140`, `proxyHTTPSMacPort=3132`, `proxyHTTPSPort=3130`, `Implementation-Version=4.5.1`; Squid `squid -k parse` RC 0 |
| Lists / APT | Redis `lists-version=20261223032737` = package timestamp; UI shows app `4.5.1`, lists version `2026-12-23-03-27-37`, `No updates available`; `apt-get update` exit 0 pre/post, all checked packages `Installed == Candidate` (12 policies; app 4.5.1.20261223032248, CoreDNS 0.9-7, lists 20261223032737, Unbound/Squid/network-tools), `dist-upgrade` simulation empty (209 non-eBlocker candidates, 0 eBlocker), `squid -k parse` exit 0; host APT repo `gpgv` OK, binary-amd64/arm64 9 packages each, 12 local/pool files byte-identical, local CA + ZeroSSL endpoints HTTP 200 `verify=0` |
| 4.5.1 features (pre/post) | Squid ACL fix active in template and generated config (`acl ipv4clients src ipv4`, 0 active `0.0.0.0/0`, `ssl_bump splice macsslport ipv4clients`, `squid -k parse` RC 0, 0 `0.0.0.0/0` journal warnings; IPv4 TCP/443→3130, UDP/443→3140, IPv6 MAC TCP/443→3132, UDP/443→3140, INPUT-3132 MAC accept/default reject); VirusTotal key API **12/12** each and UI **PASS** each (status-only GET/PUT/DELETE, 8 invalid PUTs HTTP 400, synthetic key only never in evidence, no `icapd` restart/leak, Redis set then deleted, key persisted over reboot then removed, final key absent); VirusTotal defaults/no key **2/2** each (key file absent, no VT requests/uploads, harmless PDF 200, `/etc/hosts` restored); QUIC/HTTP3-MITM **14/14** each (11 requests, 9 successful HTTP/3 connections, 2 expected handshake rejections, 6 distinct leaves verified, filter/content blocks, media adblock, no-SNI/ECH rejected, 421 mismatch, `X-Client-IP=10.0.2.50`, googleads counter +1); ZIP archive scan **9/9** each (9 requests; stored/nested/deflated/nested-deflated EICAR blocked, harmless ZIP exact bytes, rendered HTML EICAR allowed, binary/HTML attachment blocked, PDF allowed); Twitch native/legacy **4/4** each (9 requests; no fetch metadata → 200 1-pixel-SVG dummy, fetch metadata keeps 307 `about:blank`, media adblock, EICAR document blocked) |
| HTTPS Shield API / UI and 4.5.1 UI | **PASS** pre/post: defaults `OFF/false/OFF`; invalid API probes HTTP 400 without state change; `STRICT/true/STRICT` persisted across reboot, reset to `OFF/false/OFF` final in API, Redis and guest state; UI `#!/https/shield` with 3 feature cards EN/DE plus VirusTotal key section (password field, save/remove confirmation, status/source), activation/reload/reset; Splash/Message-Center 4.5.1 EN/DE with three 4.5.1 highlights (VirusTotal key UI, QUIC/HTTP3-MITM, IPv6/Windows Squid macssl ACL fix) and `v4.5.1` link (no old 4.5.0/4.4.x texts); navigation **42/42** pre/post; functional UI **6/6** pre/post; API smoke **14/14** pre/pre-reboot/post/final (`projectVersion=4.5.1`, `listsPacketVersion=20261223032737`, 14 filterlists, 19 blockers, 5 devices incl. test device in overlay only, amd64/2 cores); E2E **20 pass/1 skip/0 fail** pre/post; no console/HTTP errors |
| HTTPS Shield / 4.4.1 fix live checks | **4/4 groups PASS (89 requests) pre and post** HTTPS Shield live checks plus **5/5 groups PASS (36 requests) pre and post** 4.4.1-fix checks via real Squid/ICAP/TLS-forwarder: content/header/media-adblock/download-protection modes, Twitch KPSDK exemption, rendered HTML EICAR/attachment, ForwardDecision PASS flow without loop, AutoTrustApp repeated-reset evidence/guard, Origin counters process-scoped; temporary test origin/TLS/CA/hosts/loopback alias removed, `/etc/hosts` and CA bundle byte-identical to clean state, guest cleanup PASS |
| Regression (pre/post) | API smoke **14/14**; CoreDNS 0.9-7 NXDOMAIN **6/6**; port-853 IPv4/IPv6 rules **5/5**; Secure DNS **7/7**; TLS-forwarder **15/15** and live 200/400; `ERR_ICAP_FAILURE` template unchanged (`bee969c3…54b8`, 7,712 B); filter smoke **15/15** pre/post (OpenPhish M1 fixture updated to current listed `tara-facebook.blogspot.com`, assertion unchanged); ICAP OPTIONS **7/7 checks, 300/300** pre/post (3×100; 32 dedicated `icap-transaction-*` threads, 0 event-loop TLS stacks, 0 rejected executions; p95 < 500 ms, max < 2000 ms); Backup v7 **13/13** pre/post (format 7/schema 48, 12 entries, verify/negative password handling, VT key encrypted); real reboot and persistence |
| Real reboot / persistence | boot ID `19a25885-a234-4945-945b-657ecd6a2793` -> `d6089dca-2113-4fb1-9066-35277fb81542`; HTTP `/settings/` 200, HTTPS `eblocker.box` `/settings/` 200, systemd `running`, 0 failed units, post-reboot firstboot **20/20**; SSL key hashes/modes identical pre/post (9 files, `allEqual=true`); packages, lists, services/listeners (3128/3130/3132/3140), Corefile templates, DNS baseline `custom` `[1.1.1.1, 9.9.9.9]`, HTTPS Shield `STRICT/true/STRICT` and VirusTotal UI key persisted (then reset OFF/DELETE → NONE); 0 failed units/OOM/NRestarts; final guest state **127/127**, final cleanup removed aliases/temp files, `/etc/hosts`/CA bundle byte-identical, 0 lab leaks; overlay/VM/work dirs purged, base image hash unchanged; QGA timing helper went stale after reboot, so no exact reboot timings were recorded (new boot ID and HTTP/HTTPS 200 verified) |

### Historical 4.5.0 verification (build `4.5.0.20261222192856`)

Historical record of the 4.5.0 release; superseded by the 4.5.2 verification
and the historical 4.5.1 verification above. The 4.5.0 VM artifacts were
removed after the final 4.5.1 build passed verification (pre-cleanup listing
under `/var/lib/eblocker-vm/evidence/4.5.1/vm-image-final/build/`); current
4.2.0 VM and RPi retention is described above.
The final 4.5.0 VM image was built with a temporary external copy of
`tools/vm/build-vm-image.sh` (repo unchanged; harness-only fixes for SSH
timeout and the pre-finalization QUIC listener check before CA creation; see
§2/§6) and verified on a fresh disposable 4 GB overlay
(`vm450fin-20261222`, 2 vCPU, 4096 MiB RAM, QEMU user-mode networking, base
port 26400, MAC `52:54:00:eb:d9:01`, base image read-only); the overlay and
VM were stopped/purged, the base image sha256 remained unchanged
(`bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`),
and no other VM, container or test device was rebooted/updated by this
image task. Evidence:
`/var/lib/eblocker-vm/evidence/4.5.0/vm-image-final/REPORT.md`.

| Area | Result (final build `4.5.0.20261222192856`) |
| --- | --- |
| Artifact checks | qcow2/VDI/VMDK standalone 9 GiB virtual disk; `sha256sum -c SHA256SUMS` OK; `qemu-img check` exit 0 for all formats; 4.2.0 images retained and hashes unchanged; superseded 4.4.1.20261222173649 VM files removed; context `SHA256SUMS` 4 lines OK (VM 4.5.0 qcow2, VM 4.2.0 qcow2, RPi 4.5.0, RPi 4.2.0), superseded context copies 4.4.1 qcow2 and RPi 4.4.1 removed; RPi 4.4.0 removed from product directory, 4.4.1/4.2.0 retained |
| First boot / packages | **21/21** first-boot checks pre-reboot, **20/20** post-reboot; guest-state invariants **99/99** pre/pre-reboot/post and **100/100** final; systemd `running`, **0 failed units**; 407 packages; app `4.5.0.20261222192856`, lists `3.1.0~daily+20261222193309`, CoreDNS `0.9-7`, Unbound/Unbound-Anchor `1.17.1-2+deb12u4`, dns-root-data `2024071801~deb12u1`, Squid `7.2-2`, network-tools `2.4.5`; `unbound-resolvconf` **masked/inactive** (`RESOLVCONF=false`), first-boot keystore active pre / inactive post; only `eblocker-crypto-2.9.8.jar` (`607cf604…4952`, 71,674 B matching the canonical 4.5.0 app package deb/VM/RPi image); `/etc/issue` `eBlocker OS 4.5.0.20261222192856`; `ERR_ICAP_FAILURE` template 7,712 B SHA-256 `bee969c3…54b8` = repo source; `arp_read` 18,792 B SHA-256 `eb305432…6866`; QUIC proxy dispatcher + static amd64/arm64 binaries + unit enabled; Squid template/config with `https_port 3132 … name=macssl`; VirusTotal key absent/defaults disabled; fresh-image note: before SSL/CA creation `eblocker-quic-proxy` retried 10 times (0 failed units, no UDP listener), after `ssl-enable` + restart `active/running` `NRestarts=0` UDP `:3140`; after reboot with persisted CA no restarts |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, **eblocker-quic-proxy**, eblocker-lists-version, qemu-guest-agent, networking, arpread, arpwrite, tor@eblocker active; listeners 3000/3443, 8080/3128/3130/3132, 5300, 127.0.0.1:5354 (Unbound tcp/udp), 127.0.0.1:3129 (TLS forwarder), UDP `*:3140` (QUIC proxy), 127.0.0.1:7443 (certvalidator), 6379; `NRestarts=0`/`ExecMainStatus=0` for icapserver, Squid, Certvalidator, CoreDNS, Unbound, TLS forwarder and QUIC proxy; 0 kernel/icapserver OOM; Java `-Xmx2000m`/FORK/ExitOnOutOfMemoryError; Redis lists `20261222193309`, pub/sub `arp:in/ip6:in/features:in/dhcp:in` = 1/1/1/1; `ipset malware` 22,748; `unbound-checkconf` OK; TLS-forwarder `127.0.0.1:3129` only, `-fingerprint chrome`, `GOMEMLIMIT=128MiB`, `Before=squid.service`; QUIC unit `After=icapserver.service`, `User/Group=icapd`, `GOMEMLIMIT=128MiB`, MemoryHigh/Max 192/256 MiB, `ProtectSystem=strict`; `configuration.properties` `quic.proxy.port=3140`, `proxyHTTPSMacPort=3132`, `proxyHTTPSPort=3130`, `Implementation-Version=4.5.0`; Squid `squid -k parse` RC 0 |
| Lists / APT | Redis `lists-version=20261222193309` = package timestamp; UI shows app `4.5.0`, lists version `2026-12-22-19-33-09`, `No updates available`; `apt-get update` exit 0 pre/post, all checked packages `Installed == Candidate` (app 4.5.0.20261222192856, CoreDNS 0.9-7, lists 20261222193309, Unbound/Squid/network-tools), `dist-upgrade` simulation empty, `squid -k parse` exit 0; host APT repo `gpgv` OK, binary-amd64/arm64 9 packages each, 12 local/pool files byte-identical, local CA + ZeroSSL endpoints HTTP 200 `verify=0` |
| 4.5.0 features (pre/post) | QUIC/HTTP3-MITM **14/14** each (11 requests, 9 successful HTTP/3 connections, 2 expected handshake rejections; dynamic eBlocker-CA leaves, 9 verified leaves / 6 distinct SNI groups; allowed page 200, filter/content blocks 307/200 surrogate, YouTube/Twitch media adblock, no-SNI/ECH rejected, SNI/authority mismatch 421, ICAP `X-Client-IP=10.0.2.50` with session/device attribution and googleads counter +1, TCP fallback control 200); ZIP archive scan **9/9** each (stored/nested/deflated/nested-deflated EICAR ZIPs blocked with SVG block page, harmless ZIP exact bytes allowed, rendered HTML EICAR allowed, binary/HTML attachment blocked, PDF allowed; live STANDARD); Twitch native/legacy **9/9** each (requests without fetch metadata get 200 1-pixel-SVG dummy without Location, fetch-metadata cases remain 307 `about:blank`; media adblock native/script/document cases; normal page 200); VirusTotal disabled/no-key **2/2** each (scanner classes present, key file absent, no env/systemd/config properties, harmless PDF download 200 with 0 requests/uploads to virustotal.com and `/etc/hosts` restored); MAC/Squid firewall **7/7** each (IPv4 TCP/443→3130, UDP/443→3140 with private/local UDP RETURN before DNAT, no FORWARD UDP/443 reject; IPv6 MAC TCP/443→3132, UDP/443→3140 for test MAC + INPUT-3132 MAC accept/default reject; Squid template/config/parse, ports 3130/3132/3140, device `sslEnabled`, 5 services active `NRestarts=0`, 0 failed units) |
| HTTPS Shield API / UI and 4.5.0 UI | **PASS** pre/post: defaults `OFF/false/OFF`; **14/14** invalid requests HTTP 400 without state change; `STRICT/STRICT/true` persisted across reboot, reset to `OFF/false/OFF` final in API, Redis and guest state; UI `#!/https/shield` with 3 feature cards EN/DE, defaults OFF, activation via UI, reload persistence and reset; Splash/Message-Center 4.5.0 EN/DE with three 4.5.0 highlights (QUIC/HTTP3-MITM, IPv6/MAC/Squid macssl, ZIP/VirusTotal/Twitch) and `v4.5.0` link (no old 4.4.x texts); navigation **42/42** pre/post; functional UI **6/6** pre/post; UI style/diagnosis **6/6**; API smoke 13/13 pre/pre-reboot/post/final (`projectVersion=4.5.0`, `listsPacketVersion=20261222193309`, 14 filterlists, 19 blockers, 5 devices incl. test device in overlay only, amd64/2 cores); E2E **20 pass/1 skip/0 fail**; no console/HTTP errors |
| HTTPS Shield / 4.5.0 live checks | **48/48 PASS pre and 48/48 post** HTTPS Shield checks plus **48/48 pre and 48/48 post** 4.4.1-fix checks via real Squid/ICAP/TLS-forwarder: Twitch KPSDK exemption, rendered HTML EICAR/attachment, ForwardDecision PASS flow (one-time approval, no loop), AutoTrustApp repeated-reset guards, content/header/media-adblock/download-protection modes and 4.5.0 native block response, Origin counters process-scoped; temporary test origin/TLS/CA/hosts/loopback alias removed, `/etc/hosts` and CA bundle byte-identical to clean state, guest cleanup PASS |
| Regression (pre/post) | API smoke **13/13**; CoreDNS 0.9-7 NXDOMAIN canary/providers **6/6**; port-853 IPv4/IPv6 rules **4/4**; Secure DNS **14/14** (12/12 invalid configs HTTP 400); TLS-forwarder **15/15** and live 200/400; `ERR_ICAP_FAILURE` template unchanged (`bee969c3…54b8`, 7,712 B); filter smoke **15/15** pre/post (current 4.5.0 OpenPhish domain `verification-network-center.vercel.app`); ICAP OPTIONS **300/300** pre/post (3×100; 32 dedicated `icap-transaction-*` threads, 0 event-loop TLS stacks, 0 rejected executions; p95 < 500 ms, max < 2000 ms); Backup v7 **12/12**; `arp_read` DHCP option 12 broadcast captured pre/post; real reboot and persistence |
| Real reboot / persistence | boot ID `165a286b-7dde-4b73-8e90-662f14696fb3` -> `a721f01d-cd2a-41f4-b256-157edb1d8be5`; QGA ready 17.27 s, relay 18.14 s, HTTP 200 38.47 s, HTTPS 200 57.10 s, systemd running/0 failed/core complete 2× 57.48 s; post-reboot firstboot **20/20**, 0 failed units; SSL key hashes/modes identical pre/post (9 files); packages, lists, services/listeners (3128/3130/3132/3140), Corefile templates, DNS baseline, and HTTPS Shield `STRICT/true/STRICT` persisted (then reset OFF); 0 failed units/OOM/NRestarts; final guest state **100/100**, final cleanup removed aliases/temp files, `/etc/hosts`/CA bundle byte-identical, 0 lab leaks; overlay/VM/work dirs purged, base image hash unchanged |

### Historical 4.4.1 verification (build `4.4.1.20261222173649`)

Historical record of the 4.4.1 release; superseded by the 4.5.2 verification
and the historical 4.5.1/4.5.0 verifications above. The 4.4.1 VM artifacts
were removed after the final 4.5.0 build passed verification (pre-cleanup
listing under `/var/lib/eblocker-vm/evidence/4.5.0/vm-image-final/build/`);
current 4.2.0 VM and RPi retention is described above.
The final 4.4.1 VM image was built with a byte-identical temporary copy of
`tools/vm/build-vm-image.sh` (version guard updated from `^4.4.0.` to
`^4.4.1.`, outside the repo; see §2/§6) and verified on a fresh disposable
4 GB overlay (`vm441fin-20261222`, 2 vCPU, 4096 MiB RAM, QEMU user-mode
networking, base port 26400, MAC `52:54:00:eb:d9:01`, base image read-only);
the overlay and VM were stopped/purged, the base image sha256 remained
unchanged (`bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`),
and no other VM, container or test device was rebooted/updated by this
image task. Evidence:
`/var/lib/eblocker-vm/evidence/4.4.1/vm-image-final/REPORT.md`.

| Area | Result (final build `4.4.1.20261222173649`) |
| --- | --- |
| Artifact checks | qcow2/VDI/VMDK standalone 9 GiB virtual disk; `sha256sum -c SHA256SUMS` OK; `qemu-img check` exit 0 for all formats; 4.2.0 images retained and hashes unchanged; superseded 4.4.0.20261222054000 VM files removed; context `SHA256SUMS` 4 lines OK (VM 4.4.1 qcow2, VM 4.2.0 qcow2, RPi 4.4.1, RPi 4.2.0), superseded context copies 4.4.0 qcow2 and RPi 4.4.0 removed |
| First boot / packages | **21/21** first-boot checks pre-reboot, **20/20** post-reboot; guest-state invariants **78/78** pre/pre-reboot/post and **79/79** final; systemd `running`, **0 failed units**; 407 packages; app `4.4.1.20261222173649`, lists `3.1.0~daily+20261222174054`, CoreDNS `0.9-7`, Unbound/Unbound-Anchor `1.17.1-2+deb12u4`, dns-root-data `2024071801~deb12u1`, Squid `7.2-2`, network-tools `2.4.5`; `unbound-resolvconf` **masked/inactive** (`RESOLVCONF=false`), first-boot keystore active pre / inactive post; only `eblocker-crypto-2.9.8.jar` (`d4e31f30…a3aa`, matching the 4.4.1 app package); `/etc/issue` `eBlocker OS 4.4.1.20261222173649`; `ERR_ICAP_FAILURE` template 7,712 B SHA-256 `bee969c3…54b8` = repo source |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, eblocker-lists-version, qemu-guest-agent, networking, arpread, arpwrite, tor@eblocker active; listeners 3000/3443, 8080/3128/3130, 5300, 127.0.0.1:5354 (Unbound tcp/udp), 127.0.0.1:3129 (TLS forwarder), 127.0.0.1:7443 (certvalidator), 6379; `NRestarts=0`/`ExecMainStatus=0` for icapserver, Squid, Certvalidator, CoreDNS, Unbound, TLS forwarder; 0 kernel/icapserver OOM; Java `-Xmx2000m`/FORK/ExitOnOutOfMemoryError; Redis lists `20261222174054`, pub/sub `arp:in/ip6:in/features:in/dhcp:in` = 1/1/1/1; `ipset malware` 22,748; `unbound-checkconf` OK; `/opt/eblocker-network/bin/arp_read` 18,792 B SHA-256 `eb305432…6866`, new formatstring + `dhcp:in` |
| Lists / APT | Redis `lists-version=20261222174054` = package timestamp; UI shows app `4.4.1`, lists version `2026-12-22-17-40-54`, `No updates available`; `apt-get update` exit 0 pre/post, all checked packages `Installed == Candidate` (app 4.4.1.20261222173649, CoreDNS 0.9-7, lists 20261222174054, Unbound/Squid/network-tools), `dist-upgrade` simulation empty, `squid -k parse` exit 0; host APT repo `gpgv` OK, binary-amd64/arm64 9 packages each, 12 local/pool files byte-identical, local CA + ZeroSSL endpoints HTTP 200 `verify=0` |
| HTTPS Shield API / UI and 4.4.1 UI | **PASS** pre/post: defaults `OFF/false/OFF`; **14/14** invalid requests HTTP 400 without state change; `STRICT/true/STRICT` persisted across reboot, reset to `OFF/false/OFF` final in API, Redis and guest state; settings page `#!/https/shield` with 3 feature cards EN/DE; Splash/Message-Center 4.4.1 EN/DE with three 4.4.1 highlights and `v4.4.1` link (no old 4.4.0/4.3.x texts); navigation **42/42** pre/post (41 existing + `/https/shield`); functional UI **6/6** pre/post; UI style/diagnosis **6/6**; API smoke 13/13 pre/post/final (`projectVersion=4.4.1`, `listsPacketVersion=20261222174054`, 14 filterlists, 19 blockers, 5 devices incl. test device in overlay only, amd64/2 cores); E2E **20 pass/1 skip/0 fail** |
| 4.4.1 fixes / HTTPS Shield live tests | **48/48 PASS pre and 48/48 post** via real Squid/ICAP/TLS-forwarder: Twitch KPSDK exemption (15 STANDARD + 17 STRICT checks; exact `k.twitchcdn.net` `/<uuid>/<uuid>/(p.js|ips.js|mfc|fp|tl)` auth requests with HTTPS `m.twitch.tv`/`passport.twitch.tv` auth or origin-only referer and matching Origin allowed; other third-party scripts, wrong host/subdomain/path/referer/origin/kind and Arkose blocked; header/Cookie rules unchanged); rendered HTML EICAR page HTTP 200 original content in STANDARD/STRICT, HTML attachment and binary EICAR blocked, benign PDF allowed (8 checks); ForwardDecision PASS live flow (blocked EICAR attachment -> SVG `/redirect/prepare` -> 301 dashboard UUID -> `/redirect/PASS/<uuid>` -> 301 original URL -> HTTP 200 original EICAR content, no loop/new UUID, one-time approval consumed); AutoTrustApp via real service path/synthetic `eblkr:` cache log (single reset pending, two same-second resets counted and `gql.twitch.tv` whitelisted, blocked `googleads.g.doubleclick.net` guard not whitelisted, module/recording restored); temporary test origin/TLS/CA/hosts/alias removed and guest cleanup PASS |
| Regression (pre/post) | API smoke **13/13**; CoreDNS 0.9-7 NXDOMAIN canary/providers **6/6**; port-853 IPv4/IPv6 rules; Secure DNS **14/14** (12/12 invalid configs HTTP 400); TLS-forwarder **15/15** and live 200/400; `ERR_ICAP_FAILURE` template unchanged (`bee969c3…54b8`, 7,712 B); filter smoke **15/15** pre/post (fresh 4.4.1 OpenPhish domain `verification-network-center.vercel.app`); ICAP OPTIONS **300/300** pre/post (3×100; 32 dedicated `icap-transaction-*` threads, 0 event-loop TLS stacks, 0 rejected executions); Backup v7 **12/12**; `arp_read` DHCP option 12 broadcast captured pre/post; real reboot and persistence |
| Real reboot / persistence | boot ID `8a176da9-81a3-4422-ab4c-68bd9c681fc3` -> `ef8ea4cd-cb8d-4903-b7b8-51e92ef7a716`; QGA ready 13.57 s, relay 14.18 s, HTTP 200 38.30 s, HTTPS 200 62.63 s, systemd running/0 failed/core complete 2× 62.92 s; SSL key hashes/modes identical pre/post (9 files); packages, lists, services/listeners, Corefile templates, DNS baseline, and HTTPS Shield `STRICT/true/STRICT` persisted (then reset OFF); 0 failed units/OOM/NRestarts; all post-reboot feature/regression checks pass; overlay/VM/work dirs purged, base image hash unchanged |

### Historical 4.4.0 verification (build `4.4.0.20261222054000`)

Historical record at the time of the 4.4.0 release; superseded by the 4.5.2
verification and the historical 4.5.1/4.5.0/4.4.1 verifications above. The 4.4.0 VM
artifacts were removed after the 4.4.1 build passed verification (listing
preserved under `/var/lib/eblocker-vm/evidence/4.4.1/vm-image-final/build/`);
the 4.2.0 VM/RPi artifacts and the 4.4.0 RPi image were retained at that time
(the 4.4.0 RPi image was later removed in the 4.5.0 retention cleanup). The final 4.4.0 VM image
was built with `tools/vm/build-vm-image.sh` and
verified on a fresh disposable 4 GB overlay (`vm440fin-20261222`, 2 vCPU,
4096 MiB RAM, QEMU user-mode networking, base port 26400, MAC
`52:54:00:eb:d9:01`, base image read-only); the overlay and VM were
stopped/purged, the base image sha256 remained unchanged (`bb108e06…3cb`),
and no other VM, container or test device was rebooted/updated by this
image task. Evidence:
`/var/lib/eblocker-vm/evidence/4.4.0/vm-image-final/REPORT.md`.

| Area | Result (final build `4.4.0.20261222054000`) |
| --- | --- |
| Artifact checks | qcow2/VDI/VMDK standalone 9 GiB virtual disk; `sha256sum -c SHA256SUMS` OK; `qemu-img check` exit 0 for all formats; 4.2.0 images retained and hashes unchanged; superseded 4.3.2.20261222033311 VM files removed; context `SHA256SUMS` 4 lines OK (VM 4.4.0 qcow2, VM 4.2.0 qcow2, RPi 4.4.0, RPi 4.2.0), superseded context copies 4.3.2 qcow2 and RPi 4.3.1 removed |
| First boot / packages | **21/21** first-boot checks pre-reboot, **20/20** post-reboot; guest-state invariants **78/78** pre/pre-reboot/post and **79/79** final; systemd `running`, **0 failed units**; 407 packages; app `4.4.0.20261222054000`, lists `3.1.0~daily+20261222054534`, CoreDNS `0.9-7`, Unbound/Unbound-Anchor `1.17.1-2+deb12u4`, dns-root-data `2024071801~deb12u1`, Squid `7.2-2`, network-tools `2.4.5`; `unbound-resolvconf` **masked/inactive** (`RESOLVCONF=false`), first-boot keystore active pre / inactive post; only `eblocker-crypto-2.9.8.jar` (`ece4dd19…f816`, matching the 4.4.0 app package) |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, eblocker-lists-version, qemu-guest-agent, networking, arpread, arpwrite, tor@eblocker active; listeners 3000/3443, 8080/3128/3130, 5300, 127.0.0.1:5354 (Unbound tcp/udp), 127.0.0.1:3129 (TLS forwarder), 127.0.0.1:7443 (certvalidator), 6379; `NRestarts=0`/`ExecMainStatus=0` for icapserver, Squid, Certvalidator, CoreDNS, Unbound, TLS forwarder; 0 kernel/icapserver OOM; Java `-Xmx2000m`/FORK/ExitOnOutOfMemoryError; Redis lists `20261222054534`, pub/sub `arp:in/ip6:in/features:in/dhcp:in` = 1/1/1/1; `ipset malware` 22,748; `unbound-checkconf` OK; `/opt/eblocker-network/bin/arp_read` 18,792 B SHA-256 `eb305432…6866`, new formatstring + `dhcp:in` |
| Lists / APT | Redis `lists-version=20261222054534` = package timestamp; UI shows app `4.4.0`, lists version `2026-12-22-05-45-34`, `No updates available`; `apt-get update` exit 0 pre/post, all checked packages `Installed == Candidate` (app 4.4.0.20261222054000, CoreDNS 0.9-7, lists 20261222054534, Unbound/Squid/network-tools), `dist-upgrade` simulation empty, `squid -k parse` exit 0; host APT repo `gpgv` OK, binary-amd64/arm64 9 packages each, 12 local/pool files byte-identical, local CA + ZeroSSL endpoints HTTP 200 `verify=0` |
| HTTPS Shield API / UI | **PASS** pre/post: defaults `OFF/false/OFF`; **14/14** invalid requests HTTP 400 without state change; `STRICT/true/STRICT` persisted across reboot, reset to `OFF/false/OFF` final in API and Redis; settings page `#!/https/shield` with 3 feature cards EN/DE; Splash/Message-Center 4.4.0 EN/DE with `v4.4.0` link; navigation **42/42** pre/post; functional UI **6/6** pre/post; UI style/diagnosis **6/6**; API smoke 13/13 pre/post/final (`projectVersion=4.4.0`, `listsPacketVersion=20261222054534`, 14 filterlists, 19 blockers, 6 devices incl. stray test device in overlay only, amd64/2 cores); E2E **20 pass/1 skip/0 fail** |
| HTTPS Shield live tests | **48/48 PASS pre and 48/48 post** via temporary HTTPS origin -> Squid `127.0.0.1:8080` -> ICAP -> TLS-forwarder: **21** content/header checks (OFF/STANDARD/STRICT; third-party script/frame/XHR blocked per mode, fingerprint headers removed, third-party `Cookie`/`Set-Cookie` stripped in STRICT, first-party/top-level preserved), **10** media-adblock checks (YouTube ad/telemetry endpoints blocked, YouTube player JSON ad fields removed while streaming/UTF-8 metadata retained, marked Twitch HLS stitched-ad segments/DATERANGE removed, normal playlists unchanged), **17** download/content-protection checks (EICAR, PE/ELF magic, PowerShell encoded command, double extension; STRICT `.exe`/installer/cross-domain password form; legitimate PDF/TXT/HTML/`setup.exe` in STANDARD and same-domain form allowed; 8 MiB boundary/large-file skip). Temporary test origin/TLS/CA/hosts removed, host/CA hashes restored |
| Regression (pre/post) | API smoke **13/13**; CoreDNS 0.9-7 NXDOMAIN canary/providers **6/6**; port-853 IPv4/IPv6 rules; Secure DNS **14/14** (12/12 invalid configs HTTP 400); TLS-forwarder **15/15** and live 200/400; `ERR_ICAP_FAILURE` template unchanged (`bee969c3…54b8`, 7,712 B); filter smoke **15/15** pre/post; ICAP OPTIONS **300/300** pre/post (3×100; 32 dedicated `icap-transaction-*` threads, 0 event-loop TLS stacks, 0 rejected executions); Backup v7 **12/12**; `arp_read` DHCP option 12 broadcast captured pre/post; real reboot and persistence |
| Real reboot / persistence | boot ID `c699e100-0543-480a-b5e5-f54dcf193cd1` -> `dce92436-274e-4da7-829e-e9edddc80527`; QGA ready 20.62 s, relay 25.45 s, HTTP 200 51.89 s, HTTPS 200 79.10 s, systemd running/0 failed/core complete 2× 79.44 s; SSL key hashes/modes identical pre/post (9 files); packages, lists, services/listeners, Corefile templates, DNS baseline, and HTTPS Shield `STRICT/true/STRICT` persisted (then reset OFF); 0 failed units/OOM/NRestarts; all post-reboot feature/regression checks pass; overlay/VM purged |

### Historical 4.3.2 verification (build `4.3.2.20261222033311`)

Historical record of the 4.3.2 release (state at that time; the current 4.5.2
artifacts and context folder are described above, 4.5.1, 4.5.0, 4.4.1 and
4.4.0 are in the previous historical subsections). The final 4.3.2 VM image
was built with `tools/vm/build-vm-image.sh` and
verified on a fresh disposable 4 GB overlay (`vm432fin-20261222`, 2 vCPU,
4096 MiB RAM, QEMU user-mode networking, base port 26400, base image
read-only); the overlay and VM were stopped/purged, the base image sha256
remained unchanged (`bb108e06…3cb`), and no other VM, container or test device
was rebooted/updated by this image task. Evidence:
`/var/lib/eblocker-vm/evidence/4.3.2/vm-image-final/REPORT.md`.

| Area | Result (final build `4.3.2.20261222033311`) |
| --- | --- |
| Artifact checks | qcow2/VDI/VMDK standalone 9 GiB virtual disk; `sha256sum -c SHA256SUMS` OK; `qemu-img check` exit 0 for all formats; 4.2.0 images retained and hashes unchanged; superseded 4.3.1.20261221225203 VM files + context copy removed; context `SHA256SUMS` 4 lines OK (4.2.0 qcow2, 4.3.2 qcow2, RPi 4.2.0, RPi 4.3.1) |
| First boot / packages | **21/21** first-boot checks pre-reboot, **20/20** post-reboot; systemd `running`, **0 failed units**; 407 packages; app `4.3.2.20261222033311`, lists `3.1.0~daily+20261222033336`, CoreDNS `0.9-7`, Unbound/Unbound-Anchor `1.17.1-2+deb12u4`, dns-root-data `2024071801~deb12u1`, Squid `7.2-2`, network-tools `2.4.5`; `unbound-resolvconf` **masked/inactive** (`RESOLVCONF=false`), first-boot keystore active pre / inactive post; only `eblocker-crypto-2.9.8.jar` (`9bb9867f…9ef6`, matching the 4.3.2 app package) |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, eblocker-lists-version, qemu-guest-agent, networking, arpread, arpwrite, tor@eblocker active; listeners 3000/3443, 8080, 5300, 127.0.0.1:5354 (Unbound tcp/udp), 127.0.0.1:3129 (TLS forwarder), 6379; `NRestarts=0`/`ExecMainStatus=0` for icapserver, CoreDNS, Unbound, TLS forwarder; 0 kernel/icapserver OOM; Java `-Xmx2000m`/FORK/ExitOnOutOfMemoryError; Redis lists `20261222033336`, pub/sub `arp:in/ip6:in/features:in/dhcp:in` = 1/1/1/1; `unbound-checkconf` OK; `/opt/eblocker-network/bin/arp_read` 18,792 B SHA-256 `eb305432…6866`, new formatstring + `dhcp:in` |
| Lists / APT | Redis `lists-version=20261222033336` = package timestamp; UI shows app `4.3.2`, lists version `2026-12-22-03-33-36`, `No updates available`; `apt-get update` exit 0 pre/post, all checked packages `Installed == Candidate` (app 4.3.2.20261222033311, CoreDNS 0.9-7, lists 20261222033336, Unbound/Squid/network-tools), `dist-upgrade` simulation empty, `squid -k parse` exit 0; host APT repo `gpgv` OK, binary-amd64/arm64 9 packages each, local CA + ZeroSSL endpoints HTTP 200 `verify=0` |
| DHCP device names (4.3.2) | **PASS** pre/post: `arp_read` DHCP option 12 payload captured with temporary veth (pre/post); service-path test exercised pending cache before ARP, duplicate hostname -> `(2)` suffix, automatic rename of existing `Device (No. N)`/`nameSource=DEFAULT`, manual/`MANUAL` protection, DHCP-name preservation, idempotent repeats, and persistence of `OpenCode-DHCP-Test`/`DHCP`, `OpenCode-DHCP-Test (2)`/`DHCP`, `VM Test Device`/`MANUAL` after QGA reboot; post-reboot captures changed neither name |
| CoreDNS 0.9-7 NXDOMAIN | **PASS** pre/post: Corefile `template ANY ANY use-application-dns.net` + 26-provider `template ANY ANY` block ordered before HTTPS/SVCB/cache; canary NXDOMAIN for A/AAAA/HTTPS/SVCB/TXT/ANY across IN/CH/ANY-class, canary+provider subdomains NXDOMAIN; all 26 provider domains NXDOMAIN; normal `example.com` A resolves (3 answers, AD=true) and HTTPS/SVCB NOERROR (not NXDOMAIN) |
| Port-853 firewall | **PASS** pre/post: IPv4 `iptables-save -t filter` + IPv6 `ip6tables-save -t filter` contain in `FORWARD`/`INPUT` TCP `--dport 853 -j REJECT --reject-with tcp-reset` and UDP `--dport 853 -j REJECT --reject-with icmp[6]-port-unreachable`, ordered before ACCEPT; `OUTPUT` has no port-853 rules |
| UI / API smoke | 41/41 navigation routes pre/post; functional UI **6/6** pre/post; API smoke pass pre/post/final (`projectVersion=4.3.2`, `listsPacketVersion=20261222033336`, local setup/FAMLFT, 14 filterlists, 19 blockers, 5 devices initially/7 after DHCP tests, amd64 system parameters); Splash/Message-Center 4.3.2 EN/DE with `v4.3.2` link, no old 4.3.1 texts; E2E 20 pass/1 skip/0 fail; Backup v7 pre/post; no console/HTTP errors |
| DNS diagnostics + Secure DNS | **PASS** pre/post: dashboard DNS firewall diagnosis auto-expands 3 causes, DNS status bypass hint; **12/12 invalid configs -> HTTP 400** with message and unchanged config; plain DNSSEC + DoT/DoH IP/hostname live `AD=true` + bogus SERVFAIL, bootstrap `resolver` without loopback; `unbound-checkconf` OK; baseline custom DNS `[1.1.1.1, 9.9.9.9]` restored |
| ICAP OPTIONS stability | **300/300** `ICAP/1.0 200 OK` pre and **300/300** post (3 passes × [20 sequential + 80 concurrent]); pre p95 per pass 41.1/22.4/17.3 ms (max ≤46.8 ms), post p95 10.2/8.0/10.0 ms (max ≤35.1 ms); SIGQUIT thread dump: 32 dedicated `icap-transaction-*` threads, 0 event-loop threads in TLS-forwarder stack, 0 `RejectedExecutionException` |
| TLS forwarder / Filter smoke | TLS forwarder active/enabled, loopback `127.0.0.1:3129` only, `-fingerprint chrome`, memory limits, `X-eBlocker-Forward-URL: https://example.com/` -> 200, invalid URL -> 400, journal err 0; filter smoke **15/15** pre/post (M1 4/4, originals 3/3, tracker subresources 3/3, surrogate 1/1, #516 4/4), temporary alias removed |
| Real reboot / persistence | boot ID `7299baa2-1ff2-42b5-bb45-6bcc009b6a50` -> `a98ae011-d6ae-4739-9f28-1dbb7bd9f4b7`; QGA ready 26.05 s, relay 33.82 s, HTTP 200 81.61 s, HTTPS 200 155.44 s, systemd running/0 failed/core complete 2× 155.78 s; SSL key hashes/modes identical pre/post; packages, lists, Redis/PubSub, services/listeners, DHCP test devices, Corefile templates, DNS baseline and test-device flags persisted; 0 failed units/OOM/NRestarts; UI/API/Secure-DNS/port-853/CoreDNS/TLS-forwarder/filter smoke/ICAP/Backup v7 pass post-reboot; overlay/VM purged |

### Historical 4.3.1 verification (build `4.3.1.20261221225203`)

The final 4.3.1 VM image was built with `tools/vm/build-vm-image.sh` and
verified on a fresh disposable 4 GB overlay (`ui-431fin-20261221`, 2 vCPU,
4096 MiB RAM, QEMU user-mode networking, base port 26300, base image
read-only); the overlay and VM were stopped/purged, the base image sha256
remained unchanged (`bb108e06…3cb`), and no other VM, container or test device
was rebooted/updated. Evidence:
`/var/lib/eblocker-vm/evidence/4.3.1/vm-image-final/REPORT.md`.

| Area | Result (final build `4.3.1.20261221225203`) |
| --- | --- |
| Artifact checks | qcow2/VDI/VMDK standalone 9 GiB virtual disk; `sha256sum -c SHA256SUMS` OK; `qemu-img check` exit 0 for all formats; 4.2.0 images retained and hashes unchanged; superseded 4.3.0.20261221195124 VM files + context copy removed |
| First boot / packages | **21/21** first-boot checks pre-reboot, **20/20** post-reboot; systemd `running`, **0 failed units**; 407 packages; app `4.3.1.20261221225203`, lists `3.1.0~daily+20261221173314`, CoreDNS `0.9-7`, Unbound/Unbound-Anchor `1.17.1-2+deb12u4`, dns-root-data `2024071801~deb12u1`, Squid `7.2-2`, network-tools `2.4.4`; `unbound-resolvconf` **masked/inactive** (`Result=success`, `UnitFileState=masked`), `/etc/default/unbound` = `RESOLVCONF=false`; first-boot keystore active pre / inactive post; only `eblocker-crypto-2.9.8.jar` (`be98ee59…8a59b`) |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, eblocker-lists-version active; listeners 3000/3443, 8080, 5300, 127.0.0.1:5354 (Unbound tcp/udp), 127.0.0.1:3129 (TLS forwarder), 6379; `NRestarts=0`/`ExecMainStatus=0` for icapserver, CoreDNS, Unbound, TLS forwarder; kernel/icapserver OOM 0; Java `-Xmx2000m`/FORK/ExitOnOutOfMemoryError; `ipset malware` 22,748; Redis lists `20261221173314`, pub/sub 1/1/1; `unbound-checkconf` OK, root trust anchor 1,247 B |
| Lists / APT | Redis `lists-version=20261221173314` = package timestamp; UI update page shows lists version `2026-12-21-17-33-14`, app `4.3.1`, `No updates available`; `apt-get update` exit 0 pre/post, all checked packages `Installed == Candidate` (app 4.3.1.20261221225203, CoreDNS 0.9-7, lists 20261221173314, Unbound/Squid/network-tools), `dist-upgrade` simulation empty, `squid -k parse` exit 0; host APT repo `gpgv` OK, binary-amd64/arm64 9 packages each, local CA + ZeroSSL endpoints HTTP 200 `verify=0` |
| CoreDNS 0.9-7 NXDOMAIN | **PASS** pre/post: Corefile `template ANY ANY use-application-dns.net` + 26-provider `template ANY ANY` block ordered before HTTPS/SVCB/cache; canary NXDOMAIN for A/AAAA/HTTPS/SVCB/TXT/ANY across IN/CH/ANY-class, canary+provider subdomains NXDOMAIN; all 26 provider domains NXDOMAIN; normal `example.com` A resolves (3 answers, AD=true) and HTTPS/SVCB NOERROR (not NXDOMAIN) |
| Port-853 firewall | **PASS** pre/post: IPv4 `iptables-save -t filter` + IPv6 `ip6tables-save -t filter` contain in `FORWARD` and `INPUT` TCP `--dport 853 -j REJECT --reject-with tcp-reset` and UDP `--dport 853 -j REJECT --reject-with icmp[6]-port-unreachable`, ordered before ACCEPT; `OUTPUT` has no port-853 rules (live DoT/DoH proves eBlocker output unaffected) |
| UI / API smoke | 41/41 navigation routes pre/post; functional UI **6/6** pre/post (update/license/devices/HTTPS/network/controlbar pause); API smoke pass pre/post/final (`projectVersion=4.3.1`, `listsPacketVersion=20261221173314`, local setup/FAMLFT, 14 filterlists, 19 blockers, 5 devices, amd64 system parameters); Splash 4.3.1 EN/DE **names CoreDNS 0.9-7** (no 0.9-6, canary/26 providers/port 853, 3 highlights, link v4.3.1); no console/HTTP errors |
| DNS diagnostics + UI style | **PASS** pre/post: dashboard connection test with failed DNS firewall check auto-expands 3 causes (cached DNS response, Secure DNS/DoH in Edge/Chrome/Firefox, DoT/Private DNS/VPN); DNS status page shows bypass hint (`use-application-dns.net`, 853, Firefox, Secure DNS, upstreams unaffected); filter-details icon 56×56 px; pending/boot cards flush header/padding `0px`/20×20 px spinner/no overflow; Information dialog title `21.6px`/margin `0px`/full backdrop/Escape; 0 settings errors |
| ERR_ICAP_FAILURE template | Installed template SHA-256 `bee969c31527f3b226afe57f9bd3e4653470b754f88d65fd661ae05ca73a54b8` (7,712 B) = repo source; `%c`/`%D`/`%E`, data-URI logo, dark mode, no scripts/external HTTP; rendered desktop/mobile/dark: card/header present, 0 external requests/errors, no overflow |
| ICAP OPTIONS stability | **300/300** `ICAP/1.0 200 OK` pre and **300/300** post (3 passes × [20 sequential + 80 concurrent] per pass); pre p95 per pass 22.0/9.3/5.2 ms (max ≤42.7 ms), post p95 15.8/7.5/4.8 ms (max ≤30.9 ms); SIGQUIT dump: 32 dedicated `icap-transaction-*` threads, 0 event-loop threads in TLS-forwarder stack, 0 `RejectedExecutionException`; filter smoke through Squid/ICAP pass pre/post |
| Secure DNS validation + live | **PASS** pre/post: **12/12 invalid configs → HTTP 400** with message and unchanged config (incl. `Invalid DoT server IP`, `Invalid DoH URL`, `Invalid DoT server`, `Invalid TLS server name`, `Invalid encrypted DNS server list`, `Unsupported encrypted DNS list strategy`, `Invalid DNSSEC server list`); plain DNSSEC (Unbound 5354/upstream 5355) `AD=true` + bogus SERVFAIL; DoT IP (`tls://9.9.9.9`, `tls_servername dns.quad9.net`, 5360) and DoH IP (`https://9.9.9.9/dns-query`, 5380) `AD=true` + bogus SERVFAIL; `unbound-checkconf` OK; baseline custom DNS restored afterwards (`resolver_custom`, no dot/doh/5354, cache flush 200) |
| DoT/DoH hostname + bootstrap | **PASS** pre/post: DoT `dns.quad9.net|dns.quad9.net` and `dns.quad9.net`, DoH `https://dns.quad9.net/dns-query` and `https://dns.quad9.net/dns-query|dns.quad9.net` accepted; Corefile uses `tls://dns.quad9.net`/`https://dns.quad9.net/dns-query`, `tls_servername dns.quad9.net`, bootstrap `resolver 1.1.1.1 9.9.9.9 10.0.2.3` (plain resolvers, no loopback/unspecified); live via bootstrap+Unbound/DoT and bootstrap+Unbound/DoH resolves example.com with `AD=true`, bogus SERVFAIL |
| TLS forwarder | service active/enabled, loopback `127.0.0.1:3129` only, dispatcher + static amd64/arm64 binaries, unit `Before=squid`/memory limits/`-fingerprint chrome`; live `X-eBlocker-Forward-URL: https://example.com/` → 200 with `Example Domain`; invalid URL → 400 `X-Eblocker-Proxy-Error: 1`; journal err count 0 (pre+post) |
| Filter smoke | **15/15** pre and post: M1 OpenPhish HTTP/HTTPS + Threat-Intel HTTP/HTTPS **4/4** (`303 EBLKR_BLOCKED_MALWARE`), example.com HTTP/HTTPS + neverssl HTTP original **3/3**, tracker scripts `ads.js` HTTP/HTTPS and `trackersimulator.org/tracker.js` HTTPS **3/3** `307 about:blank`, google-analytics analytics surrogate **1/1** 200 JS, #516 HEAD/image-blocked 307 + empty iframe + adsbygoogle surrogate script **4/4**; loopback alias removed |
| Real reboot / persistence | boot ID `2e87550d-287c-49a8-9de2-0b00ed204df9` → `8bdb2349-102d-4b99-ab16-745257e9df2b`; QGA ready **23.32 s**, relay restart **28.81 s**, HTTP 200 **59.32 s**, HTTPS 200 **105.08 s**, systemd running/0 failed/core complete 2× **105.67 s**; post-reboot FilterManager init 22.4 s; packages, lists, ipset 22,748, Redis/PubSub, services/listeners, SSL key hashes/modes (identical pre/post), Corefile templates/canary-provider order, DNS baseline and device flags persisted; 0 failed units/OOM/NRestarts; UI/API/style/diagnostics/CoreDNS/port-853/secure-DNS/hostname/TLS-forwarder/filter smoke/ICAP OPTIONS pass post-reboot; overlay/VM purged |

The tables below document the historical reference build
`4.1.2.20261219154847` (with lists `20261219152326`). Older VM 106
verification of `4.1.2.20261221033032` (78/78 checks) remains in
`/var/lib/eblocker-vm/evidence/new-build-4.1.2.20261221033032/vm106/REPORT.md`.

Evidence: `/var/lib/eblocker-vm/evidence/vm-image/verify-lists-*.txt`,
`serial-lists-boot1.log`, `serial-lists-boot2.log`,
`verify-lists-new-image-update.png`, and the build log
`/var/lib/eblocker-vm/evidence/vm-image-lists-build.log`; filtering and
update-flow tests on Proxmox VM 106 are documented in
`/var/lib/eblocker-vm/evidence/proxmox-vm-106/REPORT.md` and
[APT_SERVER.md](APT_SERVER.md).

| Area | Result | Evidence |
| --- | --- | --- |
| Artifact checks | 3 formats present, 9 GiB virtual size, standalone; `sha256sum -c SHA256SUMS` OK; `qemu-img check` OK for qcow2/VDI/VMDK | `verify-lists-artifacts.txt` |
| Seedless first boot | HTTP `/settings/` 200 after 19 s; `eBlocker Core start-up complete` after ~70 s (`FilterManager/init` 60.5 s parsing lists and building caches); 0 failed units; all services active; GRUB/BIOS serial boot with locked login and no cloud-init | `verify-lists-new-image-boot1.txt`, `serial-lists-boot1.log` |
| Image contents | 402 installed packages; app packages `4.1.2.20261219154847`; `eblocker-lists 3.1.0~daily+20261219152326`; `libexpat1 6`; only `eblocker-crypto-2.9.8.jar`; `/opt/eblocker-lists` 161 MB, `/opt/eblocker-icap/conf/easylist` 6.4 MB, domain cache 146 MB, filter caches 6 KB–43 MB; Redis `lists-version=20261219152326`; `sync-lists-version` + `eblocker-lists-version.service` active; APT source `https://10.0.17.138/eblocker`, local CA installed, no `/etc/hosts` override | `verify-lists-new-image-boot1.txt`, `verify-lists-new-image-boot2.txt` |
| APIs/UI | `setup/info` localMode, `registration` `OK_UNREGISTERED`/FAMLFT/localMode, `ssl/status=false`, 15 parental-control filter lists, `updates/status` `listsPacketVersion=20261219152326`, `updatesAvailable=false`; `updates/check` completes with no updates; Playwright settings/update page shows `Blocker Lists Version 2026-12-19-15-23-26`, no console/UI errors | `verify-lists-new-image-boot1.txt`, `verify-lists-new-image-update.png` |
| Second boot (caches) | Real reboot of the same overlay: HTTP 200 after 17 s, core complete after 34 s, `FilterManager/init` 27.6 s loading the >20 MB caches, `failed to load` count **0**, Redis `lists-version=20261219152326`, 0 failed units | `verify-lists-new-image-boot2.txt`, `serial-lists-boot2.log` |
| Security state | `root:!*`, no `sshd`, no `eblocker` user, no authorized_keys; first-boot keystore unit ran and is inactive on second boot | `verify-lists-new-image-boot1/2.txt` |
| Filtering / lists (Proxmox VM 106, same packages) | Real lists active: HTTP/HTTPS requests to `trackersimulator.org`, Google Analytics/GTM/AdSense return eBlocker block placeholders (200 text/svg stubs) and increment dashboard ads/trackers stats; parental-control profile (list 3) blocks `pornhub.com`/`thepiratebay.org` via eBlocker DNS (`169.254.93.109`) while `example.com` resolves; 15 filter lists listed; malware ipset (5 entries) loaded; `failed to update malware filter` gone; filter cache reload after restart has 0 `failed to load` | `/var/lib/eblocker-vm/evidence/proxmox-vm-106/REPORT.md`, `guest/lists-reload.txt`, `guest/filter-cache-crypto-test.txt` |
| Automatic list update (Proxmox VM 106) | Published `eblocker-lists 3.1.0~daily+20261219152326`; temporary auto-update window 16:26–16:28: updater installed 68.9 MB from `https://10.0.17.138/eblocker` at 16:26:27, errors log 0 bytes, `lists-version=20261219152326`, lists copied to `conf/easylist`, no reboot required; default window 02:30–04:30 restored; `lists-version` persisted across reboot | `guest/auto-update-test.txt`, `auto-update-test.txt` |
| Main environment untouched | Local main VM `eblocker-vm`, `eblocker-test-device`, `eblocker-apt-server` continue running; no cloud/PAT/push operations | — |

## 6. Known limitations and notes

* **Memory sizing (hardware + filter lists):**
  `/opt/eblocker-icap/bin/eblocker-icapserver.sh` derives the JVM heap from
  the system RAM (`MemTotal`) and the total size of the pattern lists in
  `/opt/eblocker-icap/conf/easylist/*.txt`:
  `max(512 MB, 400 MB + 80 MB per list MB)`, capped at 60% of RAM with a
  warning when capped. The full public list set (~19 MB incl. HaGeZi Multi
  PRO and TIF Mini) therefore gets 2000 MB heap on a 4 GB VM (instead of
  the former fixed 500 MB / 981 MB). **4 GB RAM is required for the full
  pattern filter list set**; a 2 GiB VM is below the measured requirement
  (Java/kernel OOM during first-boot filter initialization). Memory check
  on a fresh 4 GB overlay: heap -Xmx2000m, 0 Java/kernel OOM, 0 restarts,
  peak RSS ~2.2 GB and >=1.1 GB MemAvailable under UI/SSL/network load.
  With smaller/legacy list sets the formula scales down automatically
  (e.g. ~1.4 GB for 12 MB lists, 512 MB floor).
* **Filter list sources:** proprietary/API-key lists (BPjM, MalwarePatrol,
  URLhaus) were removed from the active build and package; all included lists
  are free public sources. The legacy `BpjmFilterService` code remains dormant
  and logs `Optional BPjM list does not exist` once at startup because no
  BPjM file is shipped. See `workflows/lists/README.md` for the full list of
  sources and licenses.
* **First-boot filter initialization:** on a factory-reset image, icapserver
  parses the full EasyList/EasyPrivacy/DDG/cookie/uBO lists and builds
  encrypted filter caches on the first boot (`FilterManager/init` ~60 s in the
  3 GiB/2 vCPU QEMU test; `eBlocker Core start-up complete` ~70 s while the UI
  HTTP port is already reachable after ~19 s). Subsequent boots load the
  caches in ~28 s (QEMU test) and have no load errors. The earlier transient
  first-boot log noise was fixed in build `4.1.2.20261220014119`:
  `factory_reset` now writes a minimal valid `/etc/squid/squid.conf` so Squid
  starts cleanly on the first boot, `RedisBackupService` skips a missing
  `/var/lib/redis/dump.rdb`, and `updates-failed` suppresses the missing-log
  error (`grep -s`, exit code 2 unchanged). The remaining
  `squid_reconfigure`/`dhclient-exit-hooks updateIP` startup messages were
  observed on the reference build and are harmless.
* **HTTPS disabled until enabled:** the shipped image is factory-reset, so
  port 3443 is unbound (`ssl/status=false`) until the user enables HTTPS.
  Use SSL API/UI, then access via the device IP or `eblocker.box`. In the
  eBlocker UI, enabling global SSL plus per-device SSL/CA gives devices the
  `ADVANCED` pattern-filter mode (EasyList ads/trackers); otherwise devices
  run in `PLUG_AND_PLAY` and use DNS/domain filtering.
* **Environment-specific APT mapping:** the image's APT source points to the
  local LAN IP `https://10.0.17.138/eblocker` and trusts the local CA
  `eBlocker APT LAN CA 10.0.17.138`; the legacy hostname proxy
  `apt-eblocker.clawsucht.eu` remains available for other clients. Change the
  URL/CA for another deployment. The APT server's list refresh cron lives on
  this host (`/etc/cron.d/eblocker-lists-refresh` → `tools/apt-server/refresh-eblocker-lists.sh`).
* **Lab networking:** verification used QEMU user-mode networking (slirp)
  with DHCP `10.0.2.15`; real LAN DHCP/UPnP/router hardware and real camera/
  mobile hardware remain outside this lab. The Proxmox deployment is on
  `intern1` with static `10.0.17.90` and separately verified.
* **No SSH/cloud-init:** the image intentionally has no SSH server, no build
  user, no authorized keys and no cloud-init; console login is locked. Use the
  Web UI (or attach a cloud-init-free console for debugging if you modify the
  image yourself). `qemu-guest-agent` is active for host management.
* **Build script version guard, 4.6.4 final build and 4.6.3 historical build notes:** at 4.4.1 HEAD
  `3082f6fd`, `tools/vm/build-vm-image.sh` documented
  `^4.4.1.<timestamp>` in `--help` while its guard still checked
  `^4\.4\.0\.[0-9]{14}$`; the final 4.4.1 image used a byte-identical
  temporary external copy with only that guard updated to `^4\.4\.1\.`.
  Since 4.5.0 the script derives `EXPECTED_VERSION_PATTERN` from
  `eblocker-parent/pom.xml` (currently `^4\.6\.4\.[0-9]{14}$`; 4.6.3 used
  `^4\.6\.3\.[0-9]{14}$`, 4.6.2 used
  `^4\.6\.2\.[0-9]{14}$`, 4.5.2 `^4\.5\.2\.[0-9]{14}$`, 4.5.1
  `^4\.5\.1\.[0-9]{14}$`, 4.5.0 `^4\.5\.0\.[0-9]{14}$`), so no hard-coded old
  version remains; `tools/rpi/build-rpi-image.sh` already uses the generic
  `^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]{14}$` pattern. The final 4.6.3 image build
  used a temporary external copy (repo unchanged; attempts 1/2 failed in the
  test harness — transient SSH keepalive drop, host `/tmp` full during VDI
  conversion — attempt 3 succeeded with `ServerAliveCountMax=6` and `TMPDIR`
  on NVMe) for the known races/fresh-install issues: SSH `vm_ssh` calls
  without wall-clock timeout, cloud-init `status: done` not awaited,
  `apt-get -y upgrade` holding back the OpenSSH backports (changed to
  `dist-upgrade`), `eblocker-squid.postinst` starting Squid during fresh
  install while Certvalidator waits for the keystore secrets created by
  `eblocker-icapserver.postinst` (build-only `/usr/sbin/policy-rc.d`
  returning `101` only for `squid.service`, removed after install, then
  `systemctl start squid`), and the verification expecting
  `eblocker-quic-proxy` active with UDP `:3140` before finalization while
  the SSL CA/key files do not exist until SSL/CA initialization. Binaries,
  unit and enable symlink remained checked on the final disk; live listener
  checks ran after SSL enable in the guest. Patch:
  `/var/lib/eblocker-vm/evidence/4.6.3/vm-image-final/build/vm-build-script-4.6.3-temp.patch`
  (temporary copy removed; historical 4.6.2 patch
  `.../4.6.2/vm-image-final/build/vm-build-script-4.6.2-temp.patch`,
  4.5.2 patch `.../4.5.2/vm-image-final/build/vm-build-script-4.5.2-temp.patch`).
  Repository hardening follow-ups from the 4.6.3 build were implemented in
  PR #38 for 4.6.4:
  the QUIC check accepts the CA-conditioned inactive state and the finalized
  disk verifies service/path units + enable symlinks; SSH/cloud-init waits,
  `timeout 15` probes, `ServerAlive*` options and `dist-upgrade` are in
  `tools/vm/build-vm-image.sh`; `TMPDIR` is documented/logged and a <6 GiB
  free-space warning is printed; build-only `policy-rc.d` for `squid.service`
  is kept as defense in depth; `eblocker-squid.postinst` defers the
  fresh-install start until keystore secrets exist and writes a minimal
  placeholder config; `eblocker-quic-proxy.service`/`.path` gate/start on the
  CA PEM files; the RPi build script uses case-insensitive `grep -qix` for
  `sshd -T` (all covered by Maven/CI helper tests). The **final 4.6.4 image
  was built with this unchanged repository script** (no temporary copy, no
  patch; `build/build-vm-image.sh.repo-unchanged`); the only post-build
  manual step was restoring the 9 retained `images/SHA256SUMS` lines and
  appending the 3 new 4.6.4 lines (`build/post-build-SHA256SUMS.txt`,
  12/12 OK).
* **QUIC proxy on fresh image without SSL/CA:** before SSL activation the
  final 4.6.3 image has no `eblocker.cert`/`eblocker.key`;
  `eblocker-quic-proxy` had **62** restarts / **63** Missing-CA journal
  lines on first boot (0 failed units, no UDP listener; 4.5.2 had 61,
  4.5.1 32, 4.5.0 10). After `ssl-enable` and a clean restart it was
  `active/running` (`NRestarts=0`, UDP `:3140`); after a real reboot with
  the persisted CA it started without Missing-CA attempts or restarts.
  Since 4.6.4 (PR #38), `eblocker-quic-proxy.service` is
  condition-gated on both CA files and the enabled
  `eblocker-quic-proxy.path` watches them with
  `PathChanged=`; a fresh pre-SSL boot leaves the proxy cleanly inactive
  (0 restarts, `missingCa=0`, no UDP listener) and `ssl-enable` creates the
  CA files, which activates the path unit and starts the proxy automatically
  without a manual `systemctl restart`; a reboot with the persisted CA starts
  the enabled service directly. Verified on the final 4.6.4 fresh VM overlay
  (pre-SSL inactive/condition skipped with no listener; automatic start
  0.32 s after `ssl-enable`, `NRestarts=0`, UDP `:3140`; post-reboot clean),
  on VM 106 (Missing-CA/PathChanged test **18/18**, automatic start <1 s
  after CA return, 0 restart loop/journal flood) and on Pi 4 (path watcher
  active/enabled, proxy active/running triggered by the path unit, UDP
  `:3140`, 0 boot-race lines); also covered by `QuicProxyPackagingTest` and
  `tests/ci/test-quic-proxy-unit.sh` 5/5 (including systemd runtime check;
  `PathChanged` avoids the trigger loop that `PathExists=` would cause while
  only one CA file exists). For 4.6.4+ fresh-overlay baselines pre-SSL expect
  `eblocker-quic-proxy` inactive/condition-skipped and `missingCa=0`, not the
  historical restart loop.
* **Squid boot race:** the 4.6.1 fixes (`Requires`/`After=certvalidator`,
  `wait-for-certvalidator`, `Restart=on-failure`) removed the boot race for
  4.6.3: fresh VM image post-reboot/final `squid_boot_race=0`, 0 ACL
  warnings, 0 failed units; VM 106 and Pi 4 had 0 boot-race lines after
  explicit reboot/final (one-time Squid helper crash lines occurred in the
  old boot during the APT upgrade restart on VM106/Pi and recovered
  automatically). Historical 4.5.2 VM image had 15 post-reboot / 42
  cumulative lines and Pi had a transient boot failure; the historical
  in-place 4.5.0 → 4.5.1 window (old generated config until icapserver
  reload) is fixed persistently in template/config. The 4.6.1 fixes are
  retained, and the additional fresh-install deadlock (Squid started by
  `eblocker-squid.postinst` during dpkg configure while `certvalidator` waits
  for keystore secrets generated by the later `eblocker-icapserver.postinst`)
  is fixed in the `eblocker-squid` `7.8-1+eblocker3` packaging (4.6.4,
  PR #38 and verified on the final VM image): `dh_installsystemd --no-start`,
  the postinst restarts Squid only when `keystore-secrets.properties` already
  exists, and it seeds `/etc/squid/squid.conf` with the minimal `http_port
  3128` placeholder (same as `factory_reset`) instead of Debian's generic
  `default.conf`. On the final 4.6.4 VM image Run 2, Squid was active/running
  with `NRestarts=0` from cold boot, `squid -k parse` RC 0, 0 boot-race/ACL
  warnings, 0 failed units; VM 106 and Pi 4 also had 0 boot-race lines after
  explicit reboot/final (during the APT upgrade restart in the old boot, the
  Certvalidator restart produced one-time 3 Squid helper crash lines on both
  devices and Squid recovered automatically via `Restart=on-failure`). Run 1
  of the fresh VM overlay hit a slow Certvalidator first initialization:
  `wait-for-certvalidator` timed out after 60 s, systemd restarted Squid after
  5 s (`NRestarts=1`, active/running, 0 failed units), post-reboot
  `NRestarts=0`; evidence is transparently archived under
  `vm-image-final/backup/run1-vm464fin-20261224/`. Residual risk: on very
  slow/overloaded hosts Certvalidator may exceed 60 s and cause one
  self-healing Squid restart; this is not a fresh-install deadlock. Expanding
  the full eBlocker Squid template in
  `eblocker-squid.postinst` was evaluated and rejected as unsafe: the
  template fragments and dynamic ACL/SSL state are owned by
  `eblocker-icapserver`, which is installed/configured after `eblocker-squid`
  on fresh installs, and the generated config requires ACL files/SSL state
  that only icapserver creates; the full config stays in
  `icapserver`/`squid_reconfigure`, which also starts/reloads Squid. The
  build script's squid-only `policy-rc.d` guard remains as defense in depth.
  `tests/ci/test-squid-boot-race.sh` covers unit ordering, wait helper,
  packaging wiring and the fresh-install start guard.
* **Feature scope and limits (4.6.4 and retained 4.6.3/4.6.2/4.6.1/4.6.0/4.5.x):**
  toolbar badge contrast is fixed to **6.34:1** (light/dark); GitHub-CORS
  dynamic `import()` chunks are fixed in 4.6.0 (`isAllowedAssetInitiatorHost`,
  fail-closed otherwise) and verified with 56/56 scripts (42 top-level + 14
  dynamic chunks, 0 CORS errors) on VM106/Pi 4.6.4; RPi auto-expand is
  RPi-only (VM image does not contain it). Remaining 4.5.x feature limits:
  QUIC/HTTP3 is SNI-only
  (no-SNI and ECH rejected), no WebTransport (QUIC datagrams disabled), no
  WebSocket/CONNECT/Upgrade over HTTP/3 and no 0-RTT (`Allow0RTT=false`);
  ICAP-204 fallback is intentionally unfiltered and request bodies are
  capped at 16 MiB (`-max-icap-body`, 413 above); ICAP session/device
  mapping stays IP-based, so the first request from a brand-new IPv6
  temporary address can race NDP learning before the MAC firewall rules
  apply (the MAC rules protect the firewall path only). The 4.5.1 Squid ACL
  fix filters IPv6 clients on 3132 through bump/ICAP; direct IPv4
  connections on 3132 remain intentionally spliced. IPv6 live scope: VM106
  MAC-DNAT to 3132 and eBlocker-CA bump certificate were proven in earlier
  probes; QEMU slirp has only link-local IPv6, so IPv6 MAC rules/INPUT-3132
  were verified via live `iptables-save`/`ip6tables-save` plus
  unit/fixtures, not end-to-end IPv6 internet traffic. ZIP archive
  inspection is recursive for ZIP only (RAR/7z/TAR/GZIP remain raw/name/
  ClamAV checks; 512 entries, depth 3, 8 MiB total/entry, 100:1 ratio,
  ClamAV entry cap 32; STANDARD fail-open for corrupt/encrypted/oversized
  archives; OOXML/ODF/EPUB and rendered HTML are deliberately not
  archive-inspected). VirusTotal is opt-in and disabled by default in the
  image (`/opt/eblocker-icap/keys/virustotal.key` absent; no
  env/systemd/config key); only SHA-256 hashes are sent, files are never
  uploaded, unknown hashes stay `UNAVAILABLE`, only `malicious > 0` blocks,
  cache/rate budget are per process, and when enabled VirusTotal sees
  eBlocker's IP, timing and hash; on the Pi the existing real key file
  remained unchanged. The Twitch fix was verified with native/legacy
  response checks (no real Twitch app on a device). About/Legal/Sidebar/
  HelpCenter are donation-free; historical shared-locale donation strings
  on other surfaces (e.g. Splash-Outro) remain outside the 4.6.x scope.
  Trademark/legal review (DPMA/EUIPO, operator details) is an open operator
  point. RPi image kernel remains `6.12.25+rpt-rpi-v8`/`-2712`
  (`dist-upgrade` disabled via `EBLOCKER_RPI_APT_UPGRADE=none`, 210 pending
  base updates: 19 kernel/Raspi, 0 eBlocker, 1 `ssh` metapackage); the 4.6.8
  RPi image file was verified offline/chroot (**556 OK, 0 FAIL**; 4 script
  expectations corrected without weakening, including current
  `HttpsShieldArchiveScanner`), auto-expand loop test `ALL CHECKS PASSED`,
  not booted on Pi hardware; Pi 4 live checks were performed after the
  in-place APT update to 4.6.8 (**304/304 PASS**, E2E 20/1/0, Controlbar live
  35/35, Squid ACL 32/32, badge 6.34:1, Dark 14/14, status filter 19/19, nav
  42/42; kernel `6.18.70-v8+` and root 235G unchanged; baseline 13 devices/15
  users/8 profiles/14 filterlists/19 blockers/7 patterns incl. real device
  Shedowe-WLP/User 169, normalized hash before==after `80906abc…a5e73`).
  Historical 4.6.4 RPi image: offline/chroot **500 OK, 0 FAIL**, loop test
  PASS, Pi live 258/258 + E2E 20/1/0; historical 4.6.3 RPi image:
  offline/chroot **465 OK, 0 FAIL**, loop test PASS, Pi live 250/250. The
  final 4.6.4 VM image (current VM image, since no 4.6.8 VM image was built)
  records 0 failed units, 0 OOM, `squid_boot_race=0`, `missingCa=0`
  post/final and 0 invariant error categories; expected log messages include
  quic-go's receive-buffer warning. Historical 4.6.3 VM image: 694/694 PASS
  and 62 pre-SSL Missing-CA restarts before the Path-Unit fix. Pre-existing
  unrelated certificate-validator CRL retrieval failures and DoH endpoint
  issues remain separate/documented limits.
* **4.6.9 final scope (no VM image; final packages live verified on VM106,
  no Pi verification):** version `4.6.9`, CoreDNS `0.9-10` (CoreDNS 1.15.0/
  Go 1.27.5/go-redis 9.6.3, `localzones`), Squid `7.8-1+eblocker4`, PR #54
  local DNS zones, Dependabot #52/#53. Release `v4.6.9` (tag object
  `3b0a461b…`, merge `8faeb36a`, Release ID `503581064`, 42 assets,
  `SHA256SUMS` `a1bde57e…`, Release packages run `52702502351` success),
  APT sync state `v4.6.9` (502 checks OK, 41/41 byte-identical), canonical
  set 41/41 OK. Final VM106 live verification **245/245 PASS** + 15/15
  read-only final check (6 upgrades, 2 reboots 25.8/24.2 s, 0 failed units,
  10 services `NRestarts=0`, CoreDNS live binary = release `626a69ee…8929`,
  QUIC UDP 3140, no sshd; regression 191/191, local DNS zones 54/54; baseline
  16/18/8/19/14/7; Corefile `0451fb70…fc9f` exact, only new optional
  `localDnsZones=[]`; F2/F3 known platform-wide follow-ups; only drift F3 ID
  renumbering). **No 4.6.9 VM/RPi image built** (user decision); `images/SHA256SUMS`
  12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4 lines and context
  4/4 unchanged; Pi off/not on site (no Pi verification). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.9/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.
* **4.6.8 final scope (historical; no VM image; RPi image built and live verified):**
  version `4.6.8`, CoreDNS `0.9-9` (unchanged version, rebuilt package),
  Squid `7.8-1+eblocker4` (unchanged), PR #49 Controlbar blocked-URL
  formatting/masking (UI 597/47) and PR #50 Squid `missing_content_type` ACL
  fix (Maven 2964+86). Release `v4.6.8` (tag object `038d8a59…`, merge
  `6fa2bc9f`, Release ID `496842622`, 42 assets, `SHA256SUMS` `9a77a219…`,
  run `51707922564` success) and APT sync (502 checks OK, 41/41 byte-identical)
  are documented above. Final live verification: VM106 **42/42 PASS** (5
  upgrades app+lists, 2 reboots, Squid `NRestarts=0`, Squid ACL 31/31 final /
  32/32 dedicated, Controlbar 49/49, archive 57/57, QUIC download 12/12,
  QUIC live 14/14, smoke 6/6, Missing-CA 18/18, E2E 20/1/0, baseline
  15/17/8/19/14/7); Pi 4 **304/304 PASS** + E2E 20/1/0; RPi image **556 OK /
  0 FAIL** + auto-expand loop PASS, built with the unchanged repo script (no
  temporary copy/patch), standard kernel 6.12.25, no hardware boot.
  **4.6.8 VM image: NOT built** – stopped/deferred on explicit user
  instruction ("Bitte erstmal kein VM image build"); `images/SHA256SUMS`
  unchanged at 12 entries and no 4.6.8 VM entries in artifacts. The current
  VM image remains 4.6.4. Open follow-ups: 4.6.8 VM image deferred; RPi
  kernel/base-OS `dist-upgrade` manual; global IPv6 E2E and Windows-PC test
  external/manual; Dependabot #71 rescan pending (`main` pins 9.7.3, not
  dismissed); Squid template expansion stays in `icapserver`/
  `squid_reconfigure`; hardware boot of new RPi image deferred (B8); QUIC
  tunnel/WebTransport limits documented; trademark/legal review operator
  point; Splash-Outro donation link remains. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.8/{prep,release-apt,vm106-final,rpi-final,rpi-image-final}/REPORT.md`.
* **4.6.7 final release scope (historical):** version `4.6.7`, CoreDNS
  `0.9-9` (unchanged), Squid `7.8-1+eblocker4`, PR #47 (download protection
  gate through Squid RESPMOD + QUIC/HTTP3 RESPMOD parity) and PR #48
  (Controlbar blocked-request details); prep tests passed
  (`/var/lib/eblocker-vm/evidence/4.6.7/prep/REPORT.md`); final release
  followed (tag `v4.6.7`, app `4.6.7.20261225003923`, lists
  `3.1.0~daily+20261225004323`, APT sync 502 checks, VM106 42/43 with the
  quoted-ACL FAIL fixed by PR #50 in 4.6.8, Pi live 289/289 + E2E 20/1/0),
  no 4.6.7 VM/RPi image was built, RPi hardware boot remains deferred (B8).
* **4.6.6 final scope (historical):** version `4.6.6`, CoreDNS `0.9-9`
  (unchanged), Squid `7.8-1+eblocker4`, PR #46 (WebSocket/WebTransport ICAP
  handshake fix); prep tests passed
  (`/var/lib/eblocker-vm/evidence/4.6.6/prep/REPORT.md`); release followed
  (tag `v4.6.6`, app `4.6.6.20261224231230`, APT sync 502 checks), no
  4.6.6 VM/RPi image was built, RPi hardware boot remains deferred (B8).
* **4.6.5 preparation scope (historical):** version `4.6.5`, CoreDNS `0.9-9`
  (unchanged), Squid `7.8-1+eblocker4`, PR #42/#43/#44/#45 plus PR #39/#40;
  all prep tests passed (see
  `/var/lib/eblocker-vm/evidence/4.6.5/prep/REPORT.md`); no VM/RPi image and
  no package set were built by the prep step. The final 4.6.5 package
  release and VM106/Pi live verification followed (see above); RPi hardware
  boot remains deferred (B8) and no 4.6.5 images were built.
* **4.6.4 final scope:** version `4.6.4`, CoreDNS `0.9-9`, Squid
  `7.8-1+eblocker3`, PR #37/#38 and dependency updates since 4.6.3; all prep
  tests pass (`evidence/4.6.4/prep/REPORT.md`), release built and published
  via Actions run `51621167443` (42 assets, Release ID `496343035`, 41/41
  packages, APT sync 41/41 byte-identical, 553 checks OK), and verified on
  VM 106 (43/43), Pi 4 (258/258 + E2E 20/1/0), final RPi image (500/0) and
  final VM overlay (765/765). Runtime behavior of the QUIC path unit and
  Squid fresh-install guard is confirmed on the final images; Run-1 Squid
  slow-Certvalidator timeout is transparently archived and Run 2 is clean.
* **Old images:** the current VM release build is **still**
  `eblocker-vm-4.6.4.20261224160745-amd64.{qcow2,vdi,vmdk}` plus
  `SHA256SUMS` (12 entries: 4.6.4 + retained 4.6.3 + retained 4.6.2 +
  retained 4.6.0), because **no 4.6.8 VM image was built** (deferred by
  user); 4.6.5–4.6.7 had no VM images either. The 4.6.3 (`6e0bcbd7…`,
  `166e5882…`, `70a306f9…`), 4.6.2 (`d3544087…`, `14078abf…`, `888abdf9…`),
  4.6.0 (`c2f150b2…`, `83ac84b7…`, `fb38ff3e…`) and legacy 4.2.0
  (`f086640f…`, `7487aa9d…`, `d8c13c84…`) VM images are retained in
  `/var/lib/eblocker-vm/images/` (legacy 4.2.0 not listed in
  `images/SHA256SUMS`); the superseded 4.5.2 VM artifacts were removed after
  the 4.6.0 build, and earlier 4.5.x/4.4.x/4.3.x builds were removed
  previously. The context folder contains the 4.6.4 VM qcow2, the retained
  4.2.0 VM qcow2, the 4.6.8 RPi image, the retained 4.2.0 RPi image and a
  matching 4-line `SHA256SUMS` (4/4 OK); the old RPi 4.6.4 context copy was
  removed. The product directory retains **RPi 4.6.8**, 4.6.4, 4.6.3, 4.6.2,
  4.6.0, 4.5.2 and 4.2.0 (`rpi/SHA256SUMS` 7 lines, 7/7 OK); the
  4.6.4/4.6.3/4.6.2/4.6.0 VM/RPi images and RPi 4.5.2/4.2.0 remain only
  under `/var/lib/eblocker-vm/images/` / `images/rpi/`. The base image
  (`debian-12-genericcloud-amd64.qcow2`, plus `seed.iso`) and the `rpi/`
  subdirectory (managed separately; see
  [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md)) are kept in
  `/var/lib/eblocker-vm/images/`. Earlier 4.5.x/4.4.x/4.3.x builds,
  `4.2.0.20261221091835` and `4.1.2` artifacts remain superseded/removed.

## 7. Rebuilding and re-verifying

1. Ensure `eblocker-apt-server` is running with the signed multiarch repository
   (24 stanzas per architecture index, 41 unique pool `.deb` files,
   `binary-amd64`/`binary-arm64`, gpgv OK) and
   `tools/vm/eblocker-apt-lan-ca.crt` matches the CA installed on ShieldPM
   (`/data/tls/eblocker-apt-lan/ca.crt`). To refresh the list package, run
   `tools/apt-server/refresh-eblocker-lists.sh` (or wait for its daily 01:30
   cron job).
2. Run the build command from §2. It writes the three output files named with
   the built eblocker version and `SHA256SUMS` into
   `/var/lib/eblocker-vm/images/`.
3. Verify artifacts and a seedless boot with a disposable overlay (never boot
   the shipped qcow2 directly if you want to keep its checksum):

```sh
cd /var/lib/eblocker-vm/images
sha256sum -c SHA256SUMS
for f in eblocker-vm-4.6.4.20261224160745-amd64.{qcow2,vdi,vmdk}; do
  qemu-img info "$f" | grep -E 'file format:|virtual size:|disk size:|backing file'
  qemu-img check "$f"
done

qemu-img create -f qcow2 \
  -b /var/lib/eblocker-vm/images/eblocker-vm-4.6.4.20261224160745-amd64.qcow2 \
  -F qcow2 /tmp/eblocker-image-test.qcow2
qemu-system-x86_64 -name eblocker-image-test -enable-kvm -cpu host -smp 2 -m 4096 \
  -drive file=/tmp/eblocker-image-test.qcow2,if=virtio,format=qcow2,cache=writeback \
  -netdev user,id=net0,hostfwd=tcp:127.0.0.1:24420-:3000,hostfwd=tcp:127.0.0.1:24860-:3443 \
  -device virtio-net-pci,netdev=net0,mac=52:54:00:eb:20:11 \
  -object rng-random,filename=/dev/urandom,id=rng0 -device virtio-rng-pci,rng=rng0 \
  -display none -vga none -serial file:/tmp/eblocker-image-serial.log \
  -device virtio-serial-pci \
  -chardev socket,id=qga0,path=/tmp/eblocker-image-qga.sock,server=on,wait=off \
  -device virtserialport,chardev=qga0,name=org.qemu.guest_agent.0 \
  -daemonize -pidfile /tmp/eblocker-image-qemu.pid
```

Wait for `eBlocker Core start-up complete!` in the guest log (not just HTTP
200), check packages/lists/service state through the QGA socket, then power
off and reboot the same overlay to verify cache loading (no `failed to load`
entries). Remove the disposable overlay, pidfile, serial log and QGA socket
afterwards.

The 4.6.4 fresh-overlay verification of `4.6.4.20261224160745` (Run 2)
exercised the release image end-to-end and passed **765/765 checks, 0 FAIL**:
first boot 21/21 and post-reboot 20/20, guest-state 140/140 pre and 143/143
post/final, 408 packages, 0 failed units, 0 OOM; hardening 15/15 pre and
17/17 post/final; UI 4.6.4 Shedowe/About/Legal/HelpCenter 14/14, badge
contrast 6.34:1, Splash/Message Center, navigation 42/42, Update UI; system
suite 47/47 (API smoke 23/23, Shield defaults 4/4, VT key API 11/11, APT 5/5,
CoreDNS 4/4), real reboot with persistence and final cleanup; evidence
`/var/lib/eblocker-vm/evidence/4.6.4/vm-image-final/REPORT.md`. Release
`v4.6.4` was built/published by the Actions-artifact Release workflow run
`51621167443` (`completed/success`, Release ID `496343035`, 42 assets,
`SHA256SUMS` `ce57a8f2…811f`); APT sync verified 41/41 byte-identical
packages and 553 checks OK. VM 106 (43/43 PASS), Pi 4 (258/258 PASS + E2E
20/1/0), RPi image (500 OK/0 FAIL) and APT evidence are in
`/var/lib/eblocker-vm/evidence/4.6.4/`. Historical 4.6.3 evidence (VM image
694/694, VM 106 41/41, Pi 250/250, RPi image 465/0, APT 614 checks) remains
under `/var/lib/eblocker-vm/evidence/4.6.3/`; earlier
4.6.2/4.6.0/4.5.2/4.5.1/4.5.0/4.4.1/4.4.0/4.3.2/4.3.1/4.3.0 verification
remains in the corresponding `evidence/<version>/` directories.

**4.7.0 note:** **no new 4.7.0 VM or RPi images are built** (no user
image decision requested; latest VM image remains `4.6.4.20261224160745`,
latest RPi image remains `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`,
Pi off/not on site; `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7,
`artifacts/SHA256SUMS` 4 lines and context `SHA256SUMS` 4/4 unchanged; no
4.7.0 image entries); project version `4.7.0` (prep), published snapshot
remains `v4.6.14`, no package/image build, tag, GitHub Release or APT sync
in preparation; evidence `/var/lib/eblocker-vm/evidence/4.7.0/prep/`.

**4.6.14 note:** **no new 4.6.14 VM or RPi images are built** (user decision
"Veröffentliche 4.6.14 als Hotfix ohne neue Images" / "Ja, 4.6.14 ohne neue
Images (empfohlen)"): project version `4.6.14`, release `v4.6.14` (tag object
`55d1fb47…` → merge `f033ec54`, Release ID `505269868`, 42 assets,
249,449,142 B, `SHA256SUMS` `cd181d67…ea1b`, `Release packages` run
`52953828081` success Attempt 1 12m06s, APT sync 505 checks OK attempt 1 in
19 s, VM106 live **65/65 PASS** with DEFECT-1 fixed live; final boot
`b51eee1f-3275-4db4-bfb5-7b26053d8b4f`, Corefile unchanged `a4bf2a48…eb0c`,
dpkg-list SHA `e9ed2a7f…5542`, both shadow root fields `!`, 0 failed units,
10 core services `NRestarts=0`, 0 App/Journal ERROR); PR #78 device export
hotfix; 4.6.13 contents retained (CalimerO76 backlog, README, CoreDNS
`0.9-13` with `cachestats`); latest VM image remains `4.6.4.20261224160745`
and latest RPi image `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`;
`images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4
lines and context `SHA256SUMS` 4/4 unchanged (no 4.6.14 image entries).
Evidence:
`/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md`.

**4.6.13 note:** **no new 4.6.13 VM or RPi images are built** (user decision
"Veröffentliche 4.6.13 ohne neue Images"): project version `4.6.13`, release
`v4.6.13` (tag object `d7849c74…` → merge `1b4644b5`, Release ID `505189937`,
42 assets, 249,468,388 B, `SHA256SUMS` `52c01c57…5678`, `Release packages`
run `52942846949` success Attempt 1 12m15s, APT sync 505 checks OK attempt 1
in 20 s, VM106 live **61/65 PASS** with 4 FAIL = DEFECT-1 device export
fixed in 4.6.14; final boot `a1ec2b86-4076-45e7-a5f5-5f83f9da8c2f`, Corefile
`a4bf2a48…eb0c`, dpkg-list SHA `59a0b727…b5f9`, both shadow root fields `!`,
0 failed units, 10 core services `NRestarts=0`, 0 App/Journal ERROR);
CalimerO76 backlog PRs #65/#67/#69/#70/#72/#74, CoreDNS `0.9-13` bump PR #76
and README rewrite PR #73; all 4.6.12 contents retained; latest VM image
remains `4.6.4.20261224160745` and latest RPi image
`eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`; `images/SHA256SUMS` 12/12,
`rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4 lines and context
`SHA256SUMS` 4/4 unchanged (no 4.6.13 image entries). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913,release-apt,vm106-final,docs-final}/REPORT.md`.

**4.6.12 note:** **no new 4.6.12 VM or RPi images were built** (user decision
"Ja, 4.6.12 ohne neue Images (empfohlen)"): project version `4.6.12`,
boot-time Developer Mode guard (PR #62/merge `750bec2c`), HaGeZi mirror
hotfix (PR #66), lists cleanup (PR #68); release `v4.6.12` published
(GitHub Release ID `505019748`, 42 assets, 41/41 OK, notes 28,731 B, APT
505 checks) and verified live on VM106 **63/63 PASS** with the released
packages (prep guard dev-build 33/33 with exact rollback to 4.6.11); latest
VM image remains `4.6.4.20261224160745` and latest RPi image
`eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`; `images/SHA256SUMS`
12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4 lines and context
`SHA256SUMS` 4/4 unchanged (no 4.6.12 image entries). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.

**4.6.11 note:** **no new 4.6.11 VM or RPi images were built** (user decision
continued): project version `4.6.11`, Developer Mode + license service
(PR #58/merge `2fbe6af4`) and license-domain follow-up (PR #60/merge
`3fd859b0`); release `v4.6.11` published (GitHub Release ID `504918617`,
42 assets, 41/41 OK, notes 29,099 B, APT 505 checks) and verified live on
VM106 **72/72 PASS** (no rollback); main additionally has the merged 4.6.12
boot-time guard (PR #62/merge `750bec2c`); latest VM image remains
`4.6.4.20261224160745` and latest RPi image
`eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`; `images/SHA256SUMS` 12/12,
`rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4 lines and context
`SHA256SUMS` 4/4 unchanged (no 4.6.11 image entries). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.

**4.6.10 note:** **no new 4.6.10 VM or RPi images were built** (user
decision continued): project version `4.6.10` (`4.6.10.20261230164612`),
CoreDNS `0.9-12`, OpenSSH `1:10.7p2-1+deb12u0.eblocker1`, PR #56 hardening
and OpenSSH 10.7p2 and DNS over TCP/53; release `v4.6.10` published
(GitHub Release ID `504233110`, 42 assets, 41/41 OK, APT 505 checks) and
verified live on VM106 **285/285 PASS** + 20/20 read-only final check; no
Pi verification; latest VM image remains `4.6.4.20261224160745` and
latest RPi image `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`;
`images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS`
4 lines and context `SHA256SUMS` 4/4 unchanged (no 4.6.10 image entries).
Evidence:
`/var/lib/eblocker-vm/evidence/4.6.10/{prep,release-apt,vm106-final,docs-final}/REPORT.md`,
`/var/lib/eblocker-vm/evidence/security-hardening-4610/` and
`/var/lib/eblocker-vm/evidence/dns-tcp-feedback-4610/vm106-dev/REPORT.md`.

**4.6.9 note:** **no new 4.6.9 VM or RPi images were built** (user decision);
the latest VM image remains `4.6.4.20261224160745` and the latest RPi image
remains `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`. The final 4.6.9
packages (release `v4.6.9`, 42 assets, 41/41 OK, APT 502 checks) were
verified live on VM106 **245/245 PASS** + 15/15 final check; Pi was not
verified (off/not on site); `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7,
`artifacts/SHA256SUMS` 4 lines and context `SHA256SUMS` 4/4 remain unchanged
(no 4.6.9 image entries). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.9/{prep,release-apt,vm106-final,docs-final}/REPORT.md`
and `/var/lib/eblocker-vm/evidence/local-dns-zones/`.

**4.6.8 note:** no 4.6.8 VM image was built (explicitly deferred by user:
"Bitte erstmal kein VM image build"). Release verification is VM106
**42/42 PASS**, Pi 4 **304/304 PASS** + E2E 20/1/0 and RPi image **556 OK /
0 FAIL** with auto-expand loop PASS (evidence
`/var/lib/eblocker-vm/evidence/4.6.8/`). The latest VM image remains
`4.6.4.20261224160745` (765/765 fresh-overlay PASS, evidence
`/var/lib/eblocker-vm/evidence/4.6.4/vm-image-final/REPORT.md`); `images/SHA256SUMS`
remains 12 entries (4.6.4/4.6.3/4.6.2/4.6.0), `rpi/SHA256SUMS` has 7 entries
(4.6.8 added). Release `v4.6.8` was built/published by Actions run
`51707922564` (`completed/success`, Release ID `496842622`, 42 assets,
`SHA256SUMS` `9a77a219…b6c9`), APT sync 502 checks OK, 41/41 byte-identical.
