# Release image artifacts

**4.7.0 release preparation (unreleased; published snapshot remains 4.6.14; no image/artifact changes):**
eBlockerOS **4.7.0** preparation on `release/4.7.0` (base main `ee5e71ae`,
version bump `4.6.14` → `4.7.0`, 2027-01-02) is a feature and hardening
release (Tor strict mode, Personal Firewall decision transparency, Doctor and
device analysis, statistics hub and windowed DNS cache, WireGuard
server/provider, updater overhaul, diagnostics privacy, history
archive/USB-verified reset, HTTPS exceptions and v7 backup, CoreDNS
`0.9-14`). **No new 4.7.0 VM/RPi images** (latest VM image remains 4.6.4,
latest RPi image remains 4.6.8; Pi off/not on site; manifests/context and
`artifacts/SHA256SUMS` unchanged; no user image decision was requested). At
preparation time the published snapshot remains **`v4.6.14`** (Release ID
`505269868`, 42 assets, VM106 65/65 PASS); no package/image build, tag,
GitHub Release or APT sync was performed in preparation. Prep checks: Maven
4682 icapserver tests (0 failures/errors, 7 skipped) + 86
certificate-validator + baseconfig 0; UI Vitest 105 files / 1382 tests,
typecheck + SPA builds; Go license-server and CoreDNS Go tests (6 packages);
CI shell/helper suites incl. `test-dhcp-log-hardening` 33 PASS; config
reference 457 keys; VM106 follow-up live QA PASS with exact released 4.6.14
baseline restored. Evidence: `/var/lib/eblocker-vm/evidence/4.7.0/prep/`,
`/var/lib/eblocker-vm/evidence/qa-followups-final-vm106/REPORT.md`.

**4.6.14 final hotfix release (published snapshot; no new images, no artifact changes):**
eBlockerOS **4.6.14** (hotfix for the 4.6.13 device-export regression
DEFECT-1; annotated tag `v4.6.14` object `55d1fb47…` → merge commit
`f033ec54f43eca989fad1c65bb933e8e43154b48`, `Merge pull request #79`;
export-fix PR #78 `0878e9ee`/merge `3da3eaf6`, prep PR #79
`e655ffe0`/merge `f033ec54`; PR Verify `52950937247` success, main Verify
`52952316092` success Attempt 1) was published as GitHub Release ID
`505269868` (`eBlocker v4.6.14`, latest, 42 assets = 41 `.deb` +
`SHA256SUMS`, total 249,449,142 B, notes 22,545 B, Full Changelog
`v4.6.13...v4.6.14`) by `Release packages` run `52953828081`
(`completed/success`, Attempt 1, 12m06s, all 7 jobs green). `SHA256SUMS`
4,690 B SHA-256 `cd181d67f5f989b866dc7905da4c41c133e52e544f8b2d5d4f7a76214199ea1b`
(41/41 OK); canonical set `/var/lib/eblocker-vm/final-release-4.6.14/`.
Packages: app/UI/baseconfig/certificate-validator
`4.6.14.20261231111111`, lists `3.1.0~daily+20261231111233` (fresh mirror
build, 104 files, HaGeZi 5,613,722 / 2,808,399 B), CoreDNS `0.9-13`
unchanged (with `cachestats`), OpenSSH `1:10.7p2-1+deb12u0.eblocker1` (14
packages), Squid/-common `7.8-1+eblocker4`, network-tools `2.4.5`, 29
backports. All 4.6.13 contents retained (CalimerO76 backlog PRs
#65/#67/#69/#70/#72/#74, README #73) plus the export fix (`?type=csv|tsv|xlsx`,
raw `.noSerialization()` response, strict `Format.fromString`, real HTTP
`DeviceExportHttpIntegrationTest`). APT sync `tag=v4.6.14`/`requested_release=v4.6.14`
(42 assets, 41 packages): source/pool/canonical 41/41 byte-identical, 0 old
entries, 24 stanzas per architecture, **505 checks OK / 0 failures**, gpgv
exit 0, attempt 1 in 19 s, 13 key-source files/`eblocker-apt.gpg`/4.6.13
canonical set unchanged, external via `37.221.92.10` HTTP 200 `verify=0`
with 24 stanzas/4× `4.6.14.20261231111111`/CoreDNS `0.9-13`, simulation
24/24 (234 newly installed, 0 errors). Final VM106 live verification with
released packages: **65/65 PASS, 0 FAIL**
(`/var/lib/eblocker-vm/evidence/4.6.14/vm106-final/REPORT.md`): Before/APT/
Reboot 14/14 (5 upgrades, CoreDNS stays `0.9-13`, Corefile unchanged
`a4bf2a48…eb0c`, dpkg-list SHA `e9ed2a7f…5542`), Guard/Inactive Posture &
License Domain 8/8, DEFECT-1 Export Fix Proof & 4.6.13 Feature Sanity 15/15
(CSV 4,537 B / TSV 4,533 B 17×19 / XLSX 4,669 B valid OOXML `Devices`
sheet, default 200 CSV, `type=pdf`/`format=csv` 400, no auth 401, POST 405,
real UI downloads and full 16-device export under search filter; DNS cache
info + central rules sanity), UI 4.6.14 11/11 (Splash EN+DE 3 highlights,
link `v4.6.14`), Functional Regression 9/9, Final Cleanup & Verification
8/8 (final boot `b51eee1f-3275-4db4-bfb5-7b26053d8b4f`, counts
16/18/8/19/14/7, `/etc/hosts` `5c2f3d2b…0616`, both shadow root fields `!`,
`apt list --upgradable` empty, 0 failed units, 10 core services
`NRestarts=0`, 0 App/Journal ERROR, temp/PVE/host routes clean; harness
notes transparent: dynamic "Last online" cell, unique-ID count, first runs
preserved). Prep checks at release: Maven 3251 icapserver tests (0
failures/errors, 7 skipped) + 86 certificate-validator + baseconfig 0;
Vitest 760/760 in 60 files; vue-tsc + five SPAs; Go license-server 129 PASS
lines/`go vet`; CoreDNS Go tests 6 packages; CI release-assets 7/7,
developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid
boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8; shellcheck 0, config-reference
426 keys, markdown 74 files/313 links/0 missing; secret scan 0. **No new
4.6.14 VM/RPi images** (latest VM image `eblocker-vm-4.6.4.20261224160745-amd64.qcow2`,
latest RPi image `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`; Pi
off/not on site; `artifacts/SHA256SUMS` 4 lines, `images/SHA256SUMS` 12/12,
`rpi/SHA256SUMS` 7/7 and context `SHA256SUMS` 4/4 unchanged; no 4.6.14
image entries). Follow-ups (not 4.6.14 blockers): central domain rules not
yet in the configuration backup, APP-01 VM image window mapping unproven,
developer-mode accessibility reachability open, CI timing flake
`tests/ci/test-squid-boot-race.sh`, Debian Bookworm OpenSSL (announced
2026-01-26)/sudo/glibc/polkit, RPi kernel 6.12.25 separately, F2/F3
backup-import follow-ups, H4 explicit forward proxy 3128, npm 5 moderate
dev-chain advisories (`npm audit --omit=dev`: 0), operator custody of
license signing key/rotation secret/admin password hash, guard boot-time
limit. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md`.

**4.6.13 final release (historical; released as v4.6.13, superseded by 4.6.14 hotfix; no new images, no artifact changes):**
eBlockerOS **4.6.13** (annotated tag `v4.6.13` object `d7849c74…` → merge
commit `1b4644b5aeb15c7719c2875dc47d19f340a41407`, `Merge pull request #76`;
prep PR #75 `f70bae49`/`cf9a7265`/merge `6b5f30fa`, CoreDNS `0.9-13` bump PR
#76 `ad4d12b4`/merge `1b4644b5`) was published as GitHub Release ID
`505189937` (`eBlocker v4.6.13`, latest at the time, 42 assets = 41 `.deb`
+ `SHA256SUMS`, total 249,468,388 B, `SHA256SUMS` 4,690 B SHA-256
`52c01c57aa3313967bfe80699a290d0879e580deb55d9415a6915578727e5678`,
notes 35,388 B, Full Changelog `v4.6.12...v4.6.13`) by `Release packages`
run `52942846949` (`completed/success`, Attempt 1, 12m15s, all 7 jobs
green); canonical set `/var/lib/eblocker-vm/final-release-4.6.13/`.
Packages: app/UI/baseconfig/certificate-validator
`4.6.13.20261231095159`, lists `3.1.0~daily+20261231095310`,
**CoreDNS `0.9-13`** (new `cachestats` plugin, `configupdater` writes
`cachestats` before `cache`), OpenSSH `1:10.7p2-1+deb12u0.eblocker1` (14
packages), Squid/-common `7.8-1+eblocker4`, network-tools `2.4.5`, 29
backports; release counts after publish 0 `lists-*`, 24 `v*`. APT sync
`tag=v4.6.13`/`requested_release=v4.6.13` (42 assets, 41 packages):
41/41 byte-identical, 0 old entries, 24 stanzas/arch, **505 checks OK / 0
failures**, gpgv exit 0, attempt 1 in 20 s, simulation 24/24 (candidate
`eblocker-coredns 0.9-13`), external via `37.221.92.10` HTTP 200
`verify=0`, 4× `4.6.13.20261231095159`/CoreDNS `0.9-13`, 13 key-source
files and 4.6.12 canonical set unchanged. Final VM106 live verification with
released packages: **61/65 PASS, 4 FAIL = DEFECT-1 device export**
(`/var/lib/eblocker-vm/evidence/4.6.13/vm106-final/REPORT.md`):
Before/APT/Reboot 14/14 (6 upgrades incl. CoreDNS `0.9-12 → 0.9-13`, new
Corefile `a4bf2a48…eb0c`, dpkg-list SHA `59a0b727…b5f9`),
Guard/Posture/License 8/8, New 4.6.13 Features 11/15 (DNS cache info PASS,
central rules PASS, device export 4 FAIL: `?format=csv|tsv|xlsx` HTTP 400
reserved `format`, without `format` HTTP 500 nesting depth from missing
`.noSerialization()`; fixed in 4.6.14), UI 4.6.13 11/11 (Splash EN+DE 4
highlights, link `v4.6.13`), Functional Regression 9/9, Final 8/8 (final
boot `a1ec2b86-4076-45e7-a5f5-5f83f9da8c2f`, counts 16/18/8/19/14/7,
Corefile `a4bf2a48…eb0c` and `/etc/hosts` `5c2f3d2b…0616`, both shadow root
fields `!`, 0 failed units, 10 core services `NRestarts=0`, 0 App/Journal
ERROR). Prep checks: Maven 3247 icapserver tests (0 failures/errors, 7
skipped) + 86 certificate-validator + baseconfig 0; Vitest 760/760 in 60
files; typecheck + five SPAs; Go license-server 129 PASS lines/`go vet`;
CoreDNS Go tests 6 packages; CI release-assets 7/7, developer-scripts 35/35,
security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC 6/6, helpers
8/8 + 8/8; shellcheck 0, config-reference 426 keys, markdown 313 links/0
missing. **No new 4.6.13 VM/RPi images** (latest VM image remains
`eblocker-vm-4.6.4.20261224160745-amd64.qcow2`, latest RPi image remains
`eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`; Pi off/not on site;
`artifacts/SHA256SUMS` 4 lines, `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS`
7/7 and context `SHA256SUMS` 4/4 unchanged; no 4.6.13 image entries).
Evidence:
`/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913,release-apt,vm106-final,docs-final}/REPORT.md`.

**4.6.12 final release (historical for 4.6.13/4.6.14; no new images):** eBlockerOS
**4.6.12** (tag `v4.6.12`, annotated tag object
`5f4749ae316f9326600c32786ff99190888f4367` → merge commit
`e475fbdbff95d90805f0a883c170913a6362c693`, `Merge pull request #68`; prep
PR #64 `1b0c7950`/merge `1a0a0d88`, hotfix PR #66 `683a3c65`/merge
`cb3fea07`, cleanup PR #68 `c1fb8b43`/merge `e475fbdb`) was published as
GitHub Release ID `505019748` (`eBlocker v4.6.12`, latest, 42 assets = 41
`.deb` + `SHA256SUMS`, total 249,346,108 B, notes 28,731 B) by `Release
packages` run `52918479932` (`completed/success`, Attempt 1, 8m18s,
2026-12-31T06:48:04Z–06:56:22Z, all 7 jobs green). The first attempt run
`52912607028` had failed (12m38s) because upstream HaGeZi URLs returned HTTP
404; the hotfix switched all 7 HaGeZi list URLs to the official mirror
`https://hagezi-mirror.dnsbunker.org/...` (old tag `979c3bbe` deleted before
any release existed). The lists retention cleanup (PR #68) pruned all older
`lists-*` releases/tags; after the release 0 `lists-*` releases and 23 `v*`
releases remain. App/UI/baseconfig/certificate-validator
`4.6.12.20261231064930`, lists `3.1.0~daily+20261231065039`, CoreDNS
`0.9-12`, OpenSSH backport `1:10.7p2-1+deb12u0.eblocker1` (14 amd64/arm64
packages), Squid/-common `7.8-1+eblocker4`, network-tools `2.4.5`, 29
backports versions-equal to 4.6.11. Contents: boot-time Developer Mode guard
(PR #62, merge `750bec2c`, commit `3548c364`; `eblocker-developer-guard.service`
+ `developer_boot_guard`/`developer_shadow_lock`, offline `activation.json`
verification with root-owned public key/device id, fail-closed lockdown
removing the root hash from `/etc/shadow` and `/etc/shadow-`, root/developer
SSH keys/drop-in and SSH stop/disable, active token no-op,
`developer_root_lock` hash-removing on deactivation/factory reset, known
limit boot-time + manual unit start) with all 4.6.11 contents retained
(Developer Mode + license service PR #58/merge `2fbe6af4`; license-domain
follow-up PR #60/merge `3fd859b0`), DE/EN release notes 3 highlights link
`v4.6.12` (`v4.6.11...v4.6.12`) and 4.6.11 history. Canonical set
`/var/lib/eblocker-vm/final-release-4.6.12/` (41 `.deb` + `SHA256SUMS`,
4,690 B, SHA-256
`6a646b54c09861fe87060dbc0e9c322aa4054c8091155f0e08f011b93b11835c`,
41/41 OK). APT sync `tag=v4.6.12`/`requested_release=v4.6.12` (42 assets,
41 packages): source/pool/canonical 41/41 byte-identical, 0 old
packages/entries, 24 stanzas per architecture, **505 checks OK**, 0
failures, gpgv exit 0, 13 key-source files/`eblocker-apt.gpg`/4.6.11
canonical set unchanged, attempt 1 exit 0 in 19 s; external via
`37.221.92.10` HTTP 200 `verify=0` 24 stanzas/app
`4.6.12.20261231064930` and `InRelease` gpgv exit 0, LAN/internal HTTP 200,
simulation 24/24 with 234 newly installed. Final VM106 live verification
with released packages: **63/63 PASS, 0 FAIL**
(`/var/lib/eblocker-vm/evidence/4.6.12/vm106-final/REPORT.md`):
Before-Baseline & APT Upgrade/Reboot 13/13 (5 upgrades, 0 new/removed),
Default Posture & License Domain 8/8 (both shadow root fields exactly `!`,
SSH disabled/port 22 closed, 19/19 protected endpoints 403, UI card
inactive/no Developer nav), Tamper Test Inactive 3/3, Fail-Closed Token
Cases 4/4, Active Positive Test & Deactivation Hash Removal 7/7, UI 4.6.12
11/11, Functional Regression 9/9, Final Cleanup & Verification 8/8 (final
boot `60f5994d-3be9-4197-9e06-677876d2e38d`, dpkg hash `b124b18d…624f`,
counts 16/18/8/19/14/7, Corefile `4ed8ecaa…44f8` and `/etc/hosts`
`5c2f3d2b…0616` byte-identical, modes OFF/false/OFF, 0 failed units, 10
core services `NRestarts=0`, 0 App/Journal ERROR; defects none). Prep
checks: Maven 3176 icapserver tests (0 failures/errors, 7 skipped) incl.
`DeveloperBootGuardPackagingTest` (4 tests) + 86 certificate-validator +
baseconfig 0, Vitest 695/695 in 52 files, Go license-server 129 PASS lines,
CI release-assets 7/7, developer-scripts 35/35, security-hardening 9/9,
CoreDNS 4/4, Squid 8/8, QUIC 6/6, helpers 8/8 + 8/8, shellcheck 0,
config-reference 426 keys, markdown links 0 missing. **No new 4.6.12 VM/RPi
images** (user decision "Ja, 4.6.12 ohne neue Images (empfohlen)"): latest
VM image remains `eblocker-vm-4.6.4.20261224160745-amd64.qcow2`, latest RPi
image remains `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`; Pi off/not on
site; `artifacts/SHA256SUMS` (4 lines), `images/SHA256SUMS` (12 lines),
`rpi/SHA256SUMS` (7 lines) and context `SHA256SUMS` (4/4) unchanged; no
4.6.12 image entries. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-hotfix/hagezi,release-apt,vm106-final,docs-final}/REPORT.md`
and `/var/lib/eblocker-vm/evidence/lists-release-cleanup/REPORT.md`.

**4.6.11 final release (historical; superseded by 4.6.12/4.6.13/4.6.14; no new images):** eBlockerOS **4.6.11**
(tag `v4.6.11`, annotated tag object `494d79df…` → merge commit
`204299e7…`; `main` = `204299e7`, PR #61) was published as GitHub Release
ID `504918617` (`eBlocker v4.6.11`, latest, 42 assets = 41 `.deb` +
`SHA256SUMS`, total 249,332,422 B, notes 29,099 B) by `Release packages`
run `52902391039` (`completed/success`, Attempt 1, 10m17s,
2026-12-31T04:35:37Z–04:45:54Z, all 7 jobs green). App/UI/baseconfig/
certificate-validator `4.6.11.20261231043649`, lists
`3.1.0~daily+20261231043748`, CoreDNS `0.9-12` (CoreDNS 1.15.0 / Go 1.27.5
/ go-redis 9.6.3, rebuilt same version with new hashes), OpenSSH backport
`1:10.7p2-1+deb12u0.eblocker1` (14 amd64/arm64 packages), Squid/-common
`7.8-1+eblocker4` (bytes identical to 4.6.10), network-tools `2.4.5`
(bytes identical to 4.6.10), 29 backports versions-equal to 4.6.10.
Canonical set `/var/lib/eblocker-vm/final-release-4.6.11/` (41 `.deb` +
`SHA256SUMS`, 4,690 B, SHA-256
`a51e27d38cb5385039fc262cb07992ef905cbe56795350d83834fe18ffe26113`,
41/41 OK). APT sync `tag=v4.6.11`/`requested_release=v4.6.11` (42 assets,
41 packages): source/pool/canonical 41/41 byte-identical to canonical, 0 old
packages/entries, 24 stanzas per architecture, **505 checks OK**, 0
failures, gpgv/13 key-source files/`eblocker-apt.gpg`/`final-release-4.6.10`
unchanged, attempt 1 exit 0 in 19 s; external via `37.221.92.10` HTTP 200
`verify=0` bytes identical with 24 stanzas/app `4.6.11.20261231043649` and
`InRelease` gpgv exit 0, LAN/internal HTTP 200, simulation 24/24 with 234
newly installed. Final VM106 live verification with released packages:
**72/72 PASS, 0 FAIL** (`/var/lib/eblocker-vm/evidence/4.6.11/vm106-final/REPORT.md`):
Upgrade & Baseline 4.6.11 17/17 (5 upgrades + 2 expected new
`openssh-server`/`openssh-sftp-server`, 0 removals, `openssh-server`
installed but SSH disabled/stopped/port 22 closed/root locked L), Default
Posture & License Domain 8/8, Developer Mode Activation/Features/Teardown
16/16, UI 4.6.11 11/11, Functional Regression 9/9, Final Cleanup &
Verification 11/11 (final boot ID `1f1c2e60-7f48-4ef8-991d-e4e30c7ff6c0`,
dpkg hash `07375489…1f29`, counts 16/18/8/19/14/7, Corefile
`4ed8ecaa…44f8` and `/etc/hosts` `5c2f3d2b…0616` byte-identical, 0 failed
units, 10 core services `NRestarts=0`, 0 App/Journal ERROR; 4 transient
Squid journal ERROR during regression mode toggling, non-blocking; no
rollback). Contents: Developer Mode + license service (PR #58, merge
`2fbe6af4`) and license-domain follow-up (PR #60, merge `3fd859b0`).
**User decision continued: no new 4.6.11 VM/RPi images** — latest VM image
remains `eblocker-vm-4.6.4.20261224160745-amd64.qcow2` (SHA-256
`dcb7f348…65aa`), latest RPi image remains
`eblocker-rpi-4.6.8.20261225021754-arm64.img.xz` (SHA-256 `2920f1a6…63090`);
Pi is off/not on site (no Pi verification). `artifacts/SHA256SUMS` (4 lines),
`images/SHA256SUMS` (12 lines), `rpi/SHA256SUMS` (7 lines) and context
`SHA256SUMS` (4/4) remain unchanged; no 4.6.11 image entries exist. At
4.6.11 finalization main additionally carried the merged 4.6.12 boot-time
Developer-Mode guard (PR #62, merge `750bec2c`, commit `3548c364`; now part
of the 4.6.12 release above with VM106 final 63/63). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.

**4.6.10 final release (historical; no new images):** eBlockerOS **4.6.10**
(tag `v4.6.10`, annotated tag object `186880e9…`, merge commit
`89321ba0…`; `main` = `89321ba0`) was published as GitHub Release ID
`504233110` (`eBlocker v4.6.10`, latest, 42 assets = 41 `.deb` +
`SHA256SUMS`, total 248,829,532 B, notes 5,900 B) by `Release packages`
run `52794273972` (`completed/success`, Attempt 1,
2026-12-30T16:42:07Z–16:53:33Z). App/UI/baseconfig/certificate-validator
`4.6.10.20261230164612`, lists `3.1.0~daily+20261230164949`, CoreDNS
`0.9-12` (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3), OpenSSH backport
`1:10.7p2-1+deb12u0.eblocker1` (14 amd64/arm64 packages), Squid/-common
`7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports. Canonical set
`/var/lib/eblocker-vm/final-release-4.6.10/` (41 `.deb` +
`SHA256SUMS`, 4,690 B, SHA-256
`9f7c4ebe659896a58ff47211c2f4f179598923fd65afed83d17e0ee42482959a`,
41/41 OK). APT sync `tag=v4.6.10`/`requested_release=v4.6.10` (42
assets, 41 packages): source and pool 41/41 byte-identical to canonical,
0 old packages/entries, 24 stanzas per architecture, **505 checks OK**,
gpgv/keyring/13 key/source files unchanged, LAN-CA/ZeroSSL 5/5 HTTP 200
`verify=0`, Docker simulation 24/24, attempt 1 in 22 s. Final VM106 live
verification with released packages: **285/285 PASS, 0 FAIL**
(`/var/lib/eblocker-vm/evidence/4.6.10/vm106-final/REPORT.md`): 8 version
upgrades (four app packages, CoreDNS `0.9-12`, lists, OpenSSH
client/common) + 1 same-version Squid reinstall = 9 APT entries, 0
new/removed; 3 reboots (24.2/24.2/24.0 s), final boot ID
`792c118c-5e6a-4065-82d9-5e9402175b53`; 0 failed units, 10 core services
`NRestarts=0`, CoreDNS live binary equal to release, no sshd/port 22;
categories: Upgrade/Baseline 21/21, Hardening/OpenSSH/Version-Hiding
34/34, DNS over TCP/53 + Localzones 22/22, network regression 57/57, UI
regression 120/120 (incl. E2E 22/22), final cleanup/read-only 31/31;
baseline 16/18/8/19/14/7, Corefile `0451fb70…fc9f` exact, 0 app/journal
ERROR in the final boot. Contents: PR #56 security hardening (ICAP
loopback `127.0.0.1:1344`, systemd hardening incl. NNP-neutral
`icapserver` exception, `squid_reconfigure` systemd reload, Squid/Unbound
version hiding, sysctl; H1–H3 fix `11a81e2d`, VM106 retest 140/140),
OpenSSH 10.7p2 (VM106 41/41, no sshd/port 22, rollback 10.6p2 PASS) and
DNS over TCP/53 for clients (`feat/dns-tcp-53-4610`, commits
`d471cc9f`/`636c7869`/`aa645d9a`; VM106 dev 74/74 PASS, rollback 4.6.9
clean; limits dynamic IPv6 host rules, `::1:53`, tun33/Tor/VPN views not
live-tested). **User decision continued: no new 4.6.10 VM/RPi images are
built** — the latest VM image remains
`eblocker-vm-4.6.4.20261224160745-amd64.{qcow2,vdi,vmdk}` (qcow2 SHA-256
`dcb7f34840c473af71e6c76edaf6790dea7429700f94cd58c4d5df4234a065aa`)
and the latest RPi image remains
`eblocker-rpi-4.6.8.20261225021754-arm64.img.xz` (SHA-256 `2920f1a6…63090`); Pi is
off/not on site (no Pi verification). `artifacts/SHA256SUMS` (3 VM 4.6.4
lines + 1 RPi 4.6.8 line, 4/4), `images/SHA256SUMS` (12 lines, 12/12),
`rpi/SHA256SUMS` (7 lines, 7/7) and the chat context `SHA256SUMS` (4/4)
remain unchanged; no 4.6.10 image entries exist and product images/context
files were read-only checked (byte-identical before/after). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.10/{prep,release-apt,vm106-final,docs-final}/REPORT.md`,
`/var/lib/eblocker-vm/evidence/security-hardening-4610/` and
`/var/lib/eblocker-vm/evidence/dns-tcp-feedback-4610/vm106-dev/REPORT.md`.

**4.6.9 final release (historical; superseded by 4.6.10/v4.6.11; no new images):** eBlockerOS **4.6.9**
(tag `v4.6.9`, annotated tag object `3b0a461b…`, merge commit `8faeb36a…`;
`main` = `8faeb36a`; Main Verify run `52702492857` success) was published
as GitHub Release ID `503581064` (`eBlocker v4.6.9`, latest, 42 assets =
41 `.deb` + `SHA256SUMS`, total 248,211,496 B, notes 4,290 B) by
`Release packages` run `52702502351` (`completed/success`, Attempt 1,
2026-12-30T07:23:13Z–07:36:31Z). App/UI/baseconfig/certificate-validator
`4.6.9.20261230072516`, lists `3.1.0~daily+20261230072917`, CoreDNS
`0.9-10` (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3), Squid/-common
`7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports versions-equal.
Canonical set `/var/lib/eblocker-vm/final-release-4.6.9/` (41 `.deb` +
`SHA256SUMS`, 4,686 B, SHA-256 `a1bde57e…07c70`, 41/41 OK). APT sync
`tag=v4.6.9`/`requested_release=v4.6.9` (42 assets, 41 packages): source
and pool 41/41 byte-identical to canonical, 0 old packages/entries,
24 stanzas per architecture, **502 checks OK**, gpgv/keyring/13
key/source files unchanged, LAN-CA/ZeroSSL 5/5 HTTP 200 `verify=0`,
Docker simulation 24/24. Final VM106 live verification with released
packages: **245/245 PASS** + 15/15 read-only final check (6 upgrades,
0 new/removed, 2 reboots 25.8/24.2 s, 0 failed units, 10 services
`NRestarts=0`, CoreDNS live binary = release `626a69ee…8929`, QUIC UDP
3140, no sshd; regression 191/191, local DNS zones 54/54; baseline
16/18/8/19/14/7, Corefile `0451fb70…fc9f` exact, only new optional
`localDnsZones=[]`; only drift F3 ID renumbering). Contents: PR #54 local
DNS zones (backend, CoreDNS `0.9-10` `localzones` plugin, admin API, Vue
tab `#!/dns/localzones`, backup/validation), Dependabot #52 (Maven
Wrapper/`org.tukaani:xz` 1.13) and #53 (`brotli` 1.2.7). Known
platform-wide follow-ups (not 4.6.9 fixes): F2 `includeKeys=true`
SSL-context rebind/HTTP-response loss (import completes; `includeKeys=false`
HTTP 200) and F3 `UsersBackupProvider`/`importDevices` side effects; no Pi
live verification (Pi off/not on site). **User decision: no new 4.6.9
VM/RPi images are built** — the latest VM image remains
`eblocker-vm-4.6.4.20261224160745-amd64.{qcow2,vdi,vmdk}` (4.6.4 is the last
VM image) and the latest RPi image remains
`eblocker-rpi-4.6.8.20261225021754-arm64.img.xz` (4.6.8 is the last RPi
image). `artifacts/SHA256SUMS` (3 VM 4.6.4 lines + 1 RPi 4.6.8 line),
`images/SHA256SUMS` (12 lines), `rpi/SHA256SUMS` (7 lines) and the chat
context `SHA256SUMS` (4 lines; VM 4.6.4 qcow2, VM 4.2.0 qcow2, RPi 4.6.8,
RPi 4.2.0) are unchanged; no 4.6.9 entries exist and product images/context
files were only read-only checked (byte-identical before/after). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.9/{prep,release-apt,vm106-final,docs-final}/REPORT.md`
and `/var/lib/eblocker-vm/evidence/local-dns-zones/`.

**Historical 4.6.8 release / artifacts (superseded by final 4.6.9
packages):** eBlockerOS **4.6.8** (app build
`4.6.8.20261225021754`, lists `3.1.0~daily+20261225022134`,
`eblocker-coredns` `0.9-9`, `eblocker-squid`/`-common` `7.8-1+eblocker4`,
`eblocker-network-tools` `2.4.5`, 29 Debian Bookworm security backports
versions-equal and byte-identical to 4.6.4). **A 4.6.8 RPi image was built;
no 4.6.8 VM image was built** on explicit user instruction ("Bitte erstmal
kein VM image build" – stopped/deferred). The current VM image therefore
remains the final 4.6.4 VM image build `4.6.4.20261224160745`. No 4.6.8 or
4.6.9 VM entries exist in the product manifests or in
`artifacts/SHA256SUMS`; 4.6.5, 4.6.6, 4.6.7, 4.6.9, 4.6.10, 4.6.11, 4.6.12, 4.6.13 and 4.6.14
have neither VM nor RPi images. Binary images are **not
committed to git**. They live in:

* `/var/lib/eblocker-vm/images/`: VM images (`qcow2`, `vdi`, `vmdk`) and
  `SHA256SUMS` (**12 lines**, unchanged: 4.6.4 + retained 4.6.3 + retained
  4.6.2 + retained 4.6.0; `sha256sum -c` 12/12 OK). The legacy 4.2.0 VM
  images are retained in the same directory but not listed in the product
  manifest; the superseded 4.5.2 VM images were removed after the 4.6.0
  build. **4.6.5–4.6.14 have no VM images** (4.6.8 VM image deferred by the
  user; 4.6.9, 4.6.10, 4.6.11, 4.6.12, 4.6.13 and 4.6.14 build no new images).
* `/var/lib/eblocker-vm/images/rpi/`: Raspberry Pi ARM64 images and
  `SHA256SUMS` (**7 lines**, 791 B: 4.6.8 + retained 4.6.4 + 4.6.3 + 4.6.2 +
  4.6.0 + 4.5.2 + legacy 4.2.0; `sha256sum -c` 7/7 OK; base Raspberry Pi OS
  image unchanged). Current RPi image:
  `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`.
* the chat context folder
  `/root/.config/openchamber/chats/2026-12-18/session-e72c6495-acb8-4b1b-b32c-e0f56216e3bf/`:
  a copy of `eblocker-vm-4.6.4.20261224160745-amd64.qcow2` (no newer VM
  image), the retained legacy `eblocker-vm-4.2.0.20261221103325-amd64.qcow2`,
  a copy of `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`, the retained
  legacy `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` and a matching
  4-line `SHA256SUMS` (`sha256sum -c` 4/4 OK: VM 4.6.4 qcow2, VM 4.2.0 qcow2,
  RPi 4.6.8, RPi 4.2.0); the superseded context copies of the RPi 4.6.4 and
  older RPi images were removed. `Corefile`, `eblocker-monorepo/`, `status`,
  `trufflehog.jsonl` and `trufflehog.log` in the context folder were left
  untouched. The retained 4.6.4/4.6.3/4.6.2/4.6.0 VM/RPi images and RPi
  4.5.2 image remain under `/var/lib/eblocker-vm/images/` / `images/rpi/`
  only (not all copied into the chat context folder). The combined 4-line
  list for the current release artifacts is `artifacts/SHA256SUMS` below
  (**3 VM 4.6.4 lines + 1 RPi 4.6.8 line**).

Combined checksums (`artifacts/SHA256SUMS`, 4 lines; RPi image details in
[docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md); VM image
details in [docs/VM_IMAGE.md](../docs/VM_IMAGE.md)):

| File | Location | Size | SHA-256 |
| --- | --- | --- | --- |
| `eblocker-vm-4.6.4.20261224160745-amd64.qcow2` | `/var/lib/eblocker-vm/images/` (+ chat context copy; latest VM image, no 4.6.8/4.6.9/4.6.10/4.6.11/4.6.12/4.6.13/4.6.14 VM image built) | 1,427,724,800 B (1.33 GiB) | `dcb7f34840c473af71e6c76edaf6790dea7429700f94cd58c4d5df4234a065aa` |
| `eblocker-vm-4.6.4.20261224160745-amd64.vdi` | `/var/lib/eblocker-vm/images/` | 3,405,812,224 B (3.17 GiB) | `d92069b64280f1693f8942557b7defe74163ec4febade622561b2dc2784efc00` |
| `eblocker-vm-4.6.4.20261224160745-amd64.vmdk` | `/var/lib/eblocker-vm/images/` | 1,391,690,240 B (1.30 GiB) | `ec8e9087167c549edba864ca5a07c6ffb0d6c7685e3a31d5b0adfa26dc2e54d1` |
| `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz` | `/var/lib/eblocker-vm/images/rpi/` (+ chat context copy) | 1,070,427,660 B (1,020.8 MiB; raw 7,054,819,328 B / 6,728.0 MiB) | `2920f1a6c1965dd543aa23f4917a21be8a992b32767fcc4d4c79f74bf5463090` |

**VM image status (4.6.8):** No 4.6.8 VM image was built. The user stopped
the VM image build explicitly ("Bitte erstmal kein VM image build"); it is
deferred (open follow-up). `/var/lib/eblocker-vm/images/SHA256SUMS` remains
unchanged at **12 entries** (4.6.4 + 4.6.3 + 4.6.2 + 4.6.0), `sha256sum -c`
12/12 OK, and all VM images are byte-identical before/after this docs task.
The latest/final **VM** image remains `4.6.4.20261224160745` (9 GiB virtual
disk, standalone; fresh-overlay **765/765 PASS**; evidence
`/var/lib/eblocker-vm/evidence/4.6.4/vm-image-final/REPORT.md`). The 4.6.8
changes (PR #49 Controlbar URL display and PR #50 Squid
`missing_content_type` ACL fix) are verified live on VM106 and Pi 4 and in
the RPi image; no fresh 4.6.8 VM overlay exists because the image build was
deferred.

**RPi image and 4.6.8 verification:** RPi image
`eblocker-rpi-4.6.8.20261225021754-arm64.img.xz` is 1,070,427,660 B
(1,020.8 MiB compressed; raw 7,054,819,328 B / 6,728.0 MiB, raw SHA-256
`d90dd032c4cfee2c0c7428cc5922a6644ef9c109d5b827b3c4de19a64e2c4a5c`) with
SHA-256
`2920f1a6c1965dd543aa23f4917a21be8a992b32767fcc4d4c79f74bf5463090`;
offline/chroot verification **556 OK, 0 FAIL** (second run after correcting
4 script expectations without weakening assertions: intro closing
punctuation and legacy `HttpsShieldZipScanner` → current
`HttpsShieldArchiveScanner`; evidence
`/var/lib/eblocker-vm/evidence/4.6.8/rpi-image-final/REPORT.md`), standard
kernel `6.12.25+rpt-rpi-v8`/`-2712`, auto-expand installed/enabled and
mounted-image loop test `ALL CHECKS PASSED`, built with the unchanged repo
script `tools/rpi/build-rpi-image.sh` (SHA-256 `f8ed69f2…03ff8`); no
hardware boot of the new image file. Pi 4 live: **304/304 PASS** (83/83
system/baseline + 221/221 feature checks) + E2E **20 pass/1 skip/0 fail**
(5 upgrades = four app packages + lists; 2 reboots with Squid autostart
`NRestarts=0`; Controlbar URL display live **35/35**; Squid ACL fix live
markers/checks **32/32**; badge contrast **6.34:1** light+dark, page badges
5.04:1/6.99:1; Splash/Message-Center 4.6.8; Dark 14/14; Statusfilter 19/19;
Nav 42/42; baseline **13/15/8/14/19/7** incl. real device Shedowe-WLP/User
169, normalized hash before==after
`80906abc22daf0028129fd0786c122e887147e640ded366d7e69f4fc29aa5e73`,
kernel `6.18.70-v8+` and root 235G unchanged; two initial FAILs were test
script bugs, corrected without weakening; evidence
`/var/lib/eblocker-vm/evidence/4.6.8/rpi-final/REPORT.md`). VM106 live:
**42/42 PASS** (`/var/lib/eblocker-vm/evidence/4.6.8/vm106-final/REPORT.md`;
5 upgrades = four app packages + lists, no Debian security side effects; 2
reboots 23.7 s/24.2 s, Squid `NRestarts=0`; Squid ACL fix **31/31** in final
verification incl. `/no-ct/eicar` and `.bin` blocked, dedicated fix run
**32/32** on 28 requests (`squid-missing-ct/REPORT.md`); Controlbar URL
display **49/49**; archive **57/57**; QUIC download **12/12**; QUIC live
**14/14**; QUIC smoke **6/6**; Missing-CA **18/18**; E2E 20/1/0; baseline
15/17/8/19/14/7). Live VM106 uses the 4.6.4 CoreDNS 0.9-9 binary
(`a42f3e5a…`) because APT did not reinstall the same version; the 4.6.8
0.9-9 package is a rebuilt binary (`08c4d60b…`) with the same CoreDNS
1.15.0/Go 1.27.5/go-redis 9.6.3.

Release `v4.6.8` (annotated tag object
`038d8a593943d21390bcff25b053cde9c670aceb` dereferencing to merge commit
`6fa2bc9f2ce6449804311a856a87987f3e57c856`, `Merge branch 'release/4.6.8'
into main`) was published latest on 2026-12-25T02:26:13Z as GitHub Release
ID `496842622`, `draft=false`, `prerelease=false`, with **42 assets** = 41
`.deb` files + `SHA256SUMS` (4,684 B, SHA-256
`9a77a219c8e3a6b96320faf65503f7308e4177fb22c3069ec1726df645d4b6c9`;
`sha256sum -c` 41/41 OK; 42 assets total 247,549,044 B). The release was
built and published by the `Release packages` workflow run `51707922564`
(`completed/success`, 2026-12-25T02:15:54Z–02:26:18Z, Attempt 1), which
transfers each build leg's packages via GitHub Actions artifacts (7-day
retention) and publishes the 41-package bundle. Release notes were set
(`eBlockerOS 4.6.8 – Shedowe Edition`, Full Changelog
`v4.6.7...v4.6.8`, link `v4.6.8`, 3,618 B); assets were untouched by the
note edit. Packages: app/UI/baseconfig/certificate-validator
`4.6.8.20261225021754`; lists `3.1.0~daily+20261225022134` (GitHub hosts
the `.daily+` filename; canonicalized in `final-release-4.6.8/`); CoreDNS
`0.9-9` amd64/arm64 rebuilt by the workflow (CoreDNS 1.15.0/Go 1.27.5/
go-redis 9.6.3); network-tools `2.4.5`; Squid/-common `7.8-1+eblocker4`;
29 backports versions-equal to 4.6.7/4.6.6 and byte-identical to 4.6.4. The
canonical 41-package set is `/var/lib/eblocker-vm/final-release-4.6.8/`
(41 `.deb` + `SHA256SUMS`, 41/41 OK). The APT sync of `v4.6.8` populated the
signed multiarch repository (`binary-amd64`/`binary-arm64`, 24 stanzas each,
41 unique pool `.deb` files byte-identical to `final-release-4.6.8`, **502
checks OK**, 0 old 4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/`0.9-8`/`0.9-7`/
`eblocker3`/old-lists entries; `gpgv` key
`28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA + ZeroSSL HTTP 200
`verify=0`, `apt-get update`/install simulation PASS with 234 newly
installed in simulation). Sync notes: attempt 1 hit a GitHub CDN trickle
timeout before writing; the periodic cron sync completed v4.6.8 with
`latest`, and explicit attempt 3 (`EBLOCKER_GITHUB_RELEASE=v4.6.8`,
02:32:15–02:32:46 UTC) exited 0 with state `tag=v4.6.8`,
`requested_release=v4.6.8`; source `SHA256SUMS` hash `a1e4a1ce…` has the
same 41 entries in a different line order (41/41 OK). Details in
[docs/APT_SERVER.md](../docs/APT_SERVER.md) and
`/var/lib/eblocker-vm/evidence/4.6.8/release-apt/REPORT.md`.

Included changes since 4.6.7: PR #49 Controlbar URL display (`9f06212c`;
`eeaff768`, `f9c39dcb`, `d0cbb250`: blocked requests readable/decoded/
structured, `ddforward` nested up to 2 levels, values >120 chars shortened
with full masked `title`, sensitive names/JWT/long tokens/path tokens/
credentials/fragments masked as `••••` before rendering, raw tokens never in
DOM/title/aria, no new i18n keys; UI 597 tests in 47 files; evidence
`controlbar-url-display/REPORT.md`) and PR #50 Squid missing_content_type
ACL fix (`631fb156`; `db53299c`: unquoted `rep_mime_type ^$` instead of
quoted path trap; no-Content-Type responses blocked on Squid RESPMOD
fallback; `STANDARD`/`STRICT` dynamic gate, `OFF` HTML-only; Maven 2964
icapserver + 86 certvalidator; evidence `squid-missing-ct/REPORT.md`).
4.6.7 contained PR #47 (Download-Gate through Squid RESPMOD + QUIC/HTTP3
parity) and PR #48 (Controlbar details); 4.6.6 PR #46 (WebSocket/
WebTransport handshake); 4.6.5 PR #42–#45/#39/#40 (Squid timeout
hardening, IPv6 fixes, QUIC expansion, archive protection, dependency
updates) and 4.6.4 PR #37/#38, CoreDNS 0.9-9, Squid 7.8-1+eblocker3 and
retained 4.6.3/4.6.2/4.6.1/4.6.0 contents. Details in `CHANGELOG.md` and
the dedicated docs/evidence.

Local/prep verification recorded **597** UI tests in **47** files, Maven
**2964 icapserver (7 skipped) + 86 certificate-validator = 3050**, typecheck,
all five SPAs, CI helper tests (release assets 6/6, CoreDNS 4/4, Squid 7/7,
QUIC unit 6/6, summarize 8/8, unittest 8/8), APT tests, Go tests incl.
quic-proxy race/vet, RPi auto-expand loop test and `git diff --check`;
evidence `/var/lib/eblocker-vm/evidence/4.6.8/prep/REPORT.md`.

Retained previous/legacy artifacts (not deleted; not part of the current
`artifacts/SHA256SUMS` and present in `/var/lib/eblocker-vm/images/` or
`/var/lib/eblocker-vm/images/rpi/`; only the 4.2.0 qcow2/RPi and 4.6.4
VM qcow2 + 4.6.8 RPi files are also in the context folder):

| File | Size | SHA-256 |
| --- | --- | --- |
| `eblocker-vm-4.6.3.20261224050112-amd64.qcow2` | 1,342,570,496 B | `6e0bcbd7b771b6b9d3ef418174d81bcdf41272d2c66327633dfe29565c2042bb` |
| `eblocker-vm-4.6.3.20261224050112-amd64.vdi` | 3,145,765,376 B | `166e5882f6ac4e339e360ec1ba6d9f45a08ba090b80a2417ef718b7a21cc201b` |
| `eblocker-vm-4.6.3.20261224050112-amd64.vmdk` | 1,308,200,448 B | `70a306f9a46a00cd1e65336b8b37bcdf56fc28754599c9c963ff33aeb88b33e6` |
| `eblocker-vm-4.6.2.20261223222240-amd64.qcow2` | 1,320,026,112 B | `d35440870de34ca86284f6df143b407777a2c3235cded040eee537e308678e53` |
| `eblocker-vm-4.6.2.20261223222240-amd64.vdi` | 3,053,490,688 B | `14078abf508548019b0efc44ac043e9de05ebd0041cc0e6350c1bc88b699092e` |
| `eblocker-vm-4.6.2.20261223222240-amd64.vmdk` | 1,286,705,152 B | `888abdf9f8b1e13fc5f20f1ce656349e27e0a19291e2ec780ca418e5983bc6d5` |
| `eblocker-vm-4.6.0.20261223171545-amd64.qcow2` | 1,280,245,760 B | `c2f150b232023c76855680554ed4dc8cd9e03420b2e5e08f20589bc4ee012990` |
| `eblocker-vm-4.6.0.20261223171545-amd64.vdi` | 2,964,361,728 B | `83ac84b717e4d0cfcd7ec018ae762961cbbd0eb4c1b1f92cd5f5621552e4d647` |
| `eblocker-vm-4.6.0.20261223171545-amd64.vmdk` | 1,246,587,904 B | `fb38ff3e16a84cc1b92a01cae2f5b943678eda4f1e7a8ac81cab97de3f7ef463` |
| `eblocker-vm-4.2.0.20261221103325-amd64.qcow2` | 1,334,312,960 B | `f086640fd227ca3926b43a8323d5c5556f08a0119db42d075d5ec38bfaf1e1b5` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vdi` | 3,128,988,160 B | `7487aa9d891147805b44949196b8752fee809d1226b4eea9d582d3a15529dd1e` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vmdk` | 1,301,050,880 B | `d8c13c84d402e6f8e7fde719e0ec3756055e16c5ef4802b004d38f981cf169f1` |
| `eblocker-rpi-4.6.4.20261224160745-arm64.img.xz` | 1,067,259,988 B | `b025528d9d67560108e76d32526faf6fb6aadcdb1fc435bccedda31e2db06617` |
| `eblocker-rpi-4.6.3.20261224050112-arm64.img.xz` | 1,068,421,852 B | `f337e58bf720012b788faf41bbeb544ba983d7cea80058c3f3d11efdd36d8a3a` |
| `eblocker-rpi-4.6.2.20261223222240-arm64.img.xz` | 1,081,919,736 B | `9e3dd76af64e5b7cc2597fb5102b86c13d98bf31d716fffd5b16e4266c49d493` |
| `eblocker-rpi-4.6.0.20261223171545-arm64.img.xz` | 1,069,751,576 B | `7f60205609756f74e2eaac7e2983edb68f734c1387e0761dcfddba663d878141` |
| `eblocker-rpi-4.5.2.20261223155000-arm64.img.xz` | 1,056,824,680 B | `0b2db212c26fc2a3cfee78670e23fce4cdf06b2a924d40751c200ec1b81ed982` |
| `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` | 1,047,816,224 B | `bc76e37136e9e461ecf025411dc476539e18e9aba4d24a3f7eac6e855e027d67` |

(Retention: VM 4.6.4 + 4.6.3 + 4.6.2 + 4.6.0 + legacy 4.2.0, **no 4.6.8,
4.6.9, 4.6.10, 4.6.11, 4.6.12, 4.6.13 or 4.6.14 VM image**, latest VM image remains 4.6.4;
RPi 4.6.8 + 4.6.4 + 4.6.3 + 4.6.2 + 4.6.0 + 4.5.2 + 4.2.0, latest RPi image
remains 4.6.8, no 4.6.9, 4.6.10, 4.6.11, 4.6.12, 4.6.13 or 4.6.14 image; 4.6.5, 4.6.6 and 4.6.7 had no own
images.
`images/SHA256SUMS` has 12 lines, 12/12 OK; `rpi/SHA256SUMS` has 7 lines,
7/7 OK.)

Rebuild a RPi image with `tools/rpi/build-rpi-image.sh` using
`EBLOCKER_EXPECTED_VERSION=4.6.8.20261225021754` and the canonical
`final-release-4.6.8/` package directories; the 4.6.8 image was built with
the unchanged repo script (no temporary copy/patch). A 4.6.8 VM image rebuild
remains deferred by the user; when resumed, use
`tools/vm/build-vm-image.sh` with `EBLOCKER_EXPECTED_VERSION=4.6.8.<timestamp>`,
`TMPDIR=/var/lib/eblocker-vm/tmp`, preserve the retained `images/SHA256SUMS`
lines and append the new VM lines (see [docs/VM_IMAGE.md](../docs/VM_IMAGE.md)).

## 4.6.14 hotfix release state (published snapshot)

Final 4.6.14 release `v4.6.14` (tag object `55d1fb47…` → merge `f033ec54`,
Release ID `505269868`, 42 assets, 249,449,142 B, notes 22,545 B, 41/41 OK,
`Release packages` run `52953828081` success Attempt 1, 12m06s, APT sync
`v4.6.14` 505 checks OK, attempt 1 in 19 s, VM106 **65/65 PASS, 0 FAIL**
with DEFECT-1 fixed live, final boot `b51eee1f-3275-4db4-bfb5-7b26053d8b4f`,
dpkg-list SHA `e9ed2a7f…5542`, Corefile unchanged `a4bf2a48…eb0c`, both
shadow root fields `!`, 0 failed units, 10 core services `NRestarts=0`,
0 App/Journal ERROR, temp/PVE/host routes clean; harness notes transparent:
dynamic "Last online" cell, unique-ID count, first runs preserved) is
documented above and in `CHANGELOG.md`/`docs/`. All 4.6.13 contents
retained incl. CalimerO76 backlog PRs #65/#67/#69/#70/#72/#74, README #73,
CoreDNS `0.9-13` with `cachestats`; no new 4.6.14 VM/RPi images (latest VM
4.6.4, latest RPi 4.6.8; Pi off/not on site; `artifacts/SHA256SUMS` 4
lines, `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, context
`SHA256SUMS` 4/4 unchanged). Prep checks: Maven 3251 icapserver tests (0
failures/errors, 7 skipped) incl. `DeviceExportHttpIntegrationTest` + 86
certificate-validator + baseconfig 0, Vitest 760/760 in 60 files, vue-tsc +
five SPAs, Go license-server 129 PASS lines/`go vet`, CoreDNS Go tests 6
packages, CI release-assets 7/7, developer-scripts 35/35, security-hardening
9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8,
shellcheck 0, config-reference 426 keys, markdown 74 files/313 links/0
missing; secret scan 0. Open follow-ups (not 4.6.14 blockers): central
domain rules not yet in the configuration backup, APP-01 VM image window
mapping unproven, developer-mode accessibility reachability open, CI timing
flake `tests/ci/test-squid-boot-race.sh`, Debian Bookworm OpenSSL
(announced 2026-01-26)/sudo/glibc/polkit, RPi kernel 6.12.25 separately,
long-term `script_wrapper` helper split, F2 backup import `includeKeys=true`
SSL-context rebind and F3 `UsersBackupProvider`/`importDevices` side
effects, H4 explicit forward proxy 3128, npm 5 moderate dev-chain advisories
(`npm audit --omit=dev`: 0), operator custody of license signing
key/rotation secret/admin password hash, guard boot-time limit. PR #77
(CalimerO78 `qa/backup-restore-4612-followup`) is not merged and not part
of 4.6.13/4.6.14. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md`.

## 4.6.13 release state (historical; released as v4.6.13)

Final 4.6.13 release `v4.6.13` (tag object `d7849c74…` → merge `1b4644b5`,
Release ID `505189937`, 42 assets, 249,468,388 B, notes 35,388 B, 41/41 OK,
`Release packages` run `52942846949` success Attempt 1, 12m15s, APT sync
`v4.6.13` 505 checks OK, attempt 1 in 20 s, VM106 **61/65 PASS, 4 FAIL =
DEFECT-1 device export** fixed in 4.6.14, final boot `a1ec2b86…`,
dpkg-list SHA `59a0b727…b5f9`, Corefile `a4bf2a48…eb0c` with `cachestats`,
both shadow root fields `!`, 0 failed units, 10 core services
`NRestarts=0`, 0 App/Journal ERROR) is documented above and in
`CHANGELOG.md`/`docs/`. Prep checks: Maven 3247 icapserver tests (7 skipped)
+ 86 certificate-validator + baseconfig 0, Vitest 760/760 in 60 files,
typecheck + five SPAs, Go license-server 129 PASS lines, CoreDNS Go tests 6
packages, CI release-assets 7/7, developer-scripts 35/35, security-hardening
9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8,
shellcheck 0, config-reference 426 keys, markdown 313 links/0 missing. No
new 4.6.13 VM/RPi images (latest VM 4.6.4, latest RPi 4.6.8; Pi off/not on
site). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913,release-apt,vm106-final,docs-final}/REPORT.md`.

## Post-release state and follow-ups (4.6.12, historical for 4.6.13/4.6.14)

Final 4.6.12 release `v4.6.12` (tag object `5f4749ae…` → merge `e475fbdb`,
Release ID `505019748`, 42 assets, 249,346,108 B, notes 28,731 B, 41/41 OK,
`Release packages` run `52918479932` success Attempt 1, APT sync 505 checks,
attempt 1 in 19 s, VM106 **63/63 PASS, 0 FAIL**, final boot
`60f5994d-3be9-4197-9e06-677876d2e38d`, defects none, no rollback, no Pi
verification, no new images; first release attempt `52912607028` failed on
upstream HaGeZi HTTP 404, fixed by PR #66 mirror, lists cleanup PR #68
pruned old `lists-*` releases) is documented above and in `CHANGELOG.md`/
`docs/`. All 4.6.11 contents retained; no new 4.6.12 VM/RPi images (latest VM
4.6.4, latest RPi 4.6.8; Pi off/not on site; manifests/context unchanged).
Open follow-ups (not 4.6.12 blockers):
Debian Bookworm OpenSSL (announced 2026-01-26)/sudo/glibc/polkit fixes;
RPi kernel 6.12.25 separately; long-term `script_wrapper` helper split;
CI timing flake `tests/ci/test-squid-boot-race.sh`; F2 backup import
`includeKeys=true` SSL-context rebind and F3 `UsersBackupProvider`/
`importDevices` side effects; H4 explicit forward proxy 3128 pre-existing
intercept behavior; npm 5 moderate dev-chain advisories (`npm audit
--omit=dev`: 0); operator custody/backup of the license signing key,
rotation secret and admin password hash; guard boot-time limit (runtime root
SSH start while inactive corrected only at next boot; invalid activation
state not auto-deleted by a running icapserver); trademark/legal review; RPi
`dist-upgrade` manual; global IPv6/Windows tests external; Squid template
expansion; RPi hardware boot B8; QUIC tunnel/WebTransport limits; DNS over
TCP/53 limits. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-apt,vm106-final,docs-final}/REPORT.md`
and `/var/lib/eblocker-vm/evidence/developer-startup-guard/vm106/REPORT.md`.

## Post-release state and follow-ups (4.6.11, historical)

Final 4.6.11 release `v4.6.11` (tag object `494d79df…` → merge `204299e7`,
Release ID `504918617`, 42 assets, 249,332,422 B, notes 29,099 B, 41/41 OK,
APT sync 505 checks, attempt 1 in 19 s, VM106 **72/72 PASS, 0 FAIL**, final
boot `1f1c2e60-7f48-4ef8-991d-e4e30c7ff6c0`, no rollback, no Pi
verification, no new images) is documented above and in `CHANGELOG.md`/
`docs/`. At 4.6.11 finalization main additionally carried the merged 4.6.12
boot-time Developer-Mode guard (PR #62, commit `3548c364`, merge `750bec2c`;
`DeveloperBootGuardPackagingTest` 4 tests, 3176 icapserver tests, CI
Attempt 1 hit the known `tests/ci/test-squid-boot-race.sh` timing flake and
Attempt 2 succeeded; now part of the 4.6.12 release above with VM106
final 63/63). Open follow-ups (not 4.6.11 blockers): Debian Bookworm OpenSSL
(announced 2026-01-26)/sudo/glibc/polkit fixes; RPi kernel 6.12.25
separately; long-term `script_wrapper` helper split; CI timing flake
`tests/ci/test-squid-boot-race.sh`; F2 backup import `includeKeys=true`
SSL-context rebind and F3 `UsersBackupProvider`/`importDevices` side
effects; H4 explicit forward proxy 3128 pre-existing intercept behavior;
npm 5 moderate dev-chain advisories (`npm audit --omit=dev`: 0); operator
custody/backup of the license signing key, rotation secret and admin
password hash (losing the key only affects new tokens); trademark/legal
review; RPi `dist-upgrade` manual, global IPv6/Windows tests external,
Squid template expansion, RPi hardware boot B8, QUIC tunnel/WebTransport
limits, DNS over TCP/53 limits. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.

## Post-release state and follow-ups (4.6.10, historical)

Final 4.6.10 release `v4.6.10` (merge `89321ba0`, Release ID `504233110`,
42 assets, 41/41 OK, APT sync 505 checks, VM106 **285/285 PASS** + 20/20
read-only final check, no Pi verification, no new images) is documented
above and in `CHANGELOG.md`/`docs/`. GitHub Dependabot API state at
finalization (2026-12-30): **2 open alerts** — #71 (low,
`github.com/redis/go-redis/v9` in
`subprojects/eblocker-environment-simulator/go.mod`; `main` already pins
`v9.7.3`, rescan/auto-close pending, not dismissed) and #121 (medium,
`minimatch` in `eblocker-ui/package-lock.json`, CVE-2026-162207, opened
2026-12-30T03:30:07Z, not dismissed); no open pull requests. npm reports 5
moderate dev-chain advisories (`npm audit --omit=dev`: 0). Open follow-ups
(not 4.6.10 blockers): Debian Bookworm OpenSSL (announced 2026-01-26)/sudo/
glibc/polkit fixes; RPi kernel 6.12.25 separately; long-term
`script_wrapper` helper split; CI timing flake
`tests/ci/test-squid-boot-race.sh` (PR #56 Attempt 1, rerun green, not
weakened); H4 explicit forward proxy 3128 pre-existing intercept behavior;
F2 backup import `includeKeys=true` SSL-context rebind/HTTP-response loss;
F3 `UsersBackupProvider`/`importDevices` side effects; RPi
`dist-upgrade` manual; global IPv6 end-to-end and Windows-PC tests
external/manual; Squid template expansion; RPi hardware boot B8 deferred;
QUIC tunnel/WebTransport limits; DNS over TCP/53 limits (dynamic IPv6 host
rules, `::1:53` boundary, `tun33`/Tor/VPN views not live-tested, Tor
DNSPort 9053 UDP-only, `/stats` scope); trademark/legal review. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.10/prep/REPORT.md`,
`/var/lib/eblocker-vm/evidence/4.6.10/release-apt/REPORT.md`,
`/var/lib/eblocker-vm/evidence/4.6.10/vm106-final/REPORT.md`,
`/var/lib/eblocker-vm/evidence/security-hardening-4610/` and
`/var/lib/eblocker-vm/evidence/security-check-2026-12/`.

## Post-release state and follow-ups (4.6.9)

GitHub Dependabot API state at finalization (2026-12-30): **2 open alerts**
— #71 (low, `github.com/redis/go-redis/v9` in
`subprojects/eblocker-environment-simulator/go.mod`; `main` already pins
`v9.7.3`, rescan/auto-close pending, not dismissed) and #121 (medium,
`minimatch` in `eblocker-ui/package-lock.json`, CVE-2026-162207, opened
2026-12-30T03:30:07Z, not dismissed); 27 legacy alerts dismissed
`not_used`, PR #37-fixed alerts auto-closed except #71; no open Dependabot
or other PRs at finalization. The 3 moderate npm advisories are in the
dev/test chain (`npm audit --omit=dev`: 0).

Open follow-ups (not 4.6.9 blockers): F2 backup import `includeKeys=true`
SSL-context rebind/HTTP-response loss; F3 `UsersBackupProvider`/
`importDevices` side effects; CI timing flake
`tests/ci/test-squid-boot-race.sh` (main Verify `52694464896` Attempt 1,
rerun success); transient CoreDNS Go test port conflict (`:50234`, rerun
PASS); RPi standard-kernel/base-OS `dist-upgrade` manual (`6.12.25`
standard kernel kept; 210 pending base upgrades: 19 kernel/Raspi,
0 eBlocker, 1 `ssh` metapackage); real global IPv6 end-to-end and
Windows-PC privacy-address tests remain external/manual; Dependabot #71
rescan and #121 triage open; Squid template expansion stays in
`icapserver`/`squid_reconfigure`; hardware boot of a new RPi image is
deferred (B8); QUIC tunnel payload/WebTransport limits remain documented
limits; trademark/legal review remains an operator point; the splash
outro still contains a historical upstream donation link
(About/Legal/Sidebar/HelpCenter are donation-free).

Historical 4.6.8 state (superseded): no 4.6.8 VM image was built (deferred
by explicit user instruction "Bitte erstmal kein VM image build"); the
4.6.8 RPi image (`eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`,
1,070,427,660 B, SHA-256 `2920f1a6…63090`) was verified offline/chroot
556/0 with auto-expand loop PASS; VM106 42/42 and Pi 4 304/304 + E2E
20/1/0.

### 4.6.7 final release (historical; packages released, no 4.6.7 images built)

The 4.6.7 preparation on `release/4.6.7` (base `origin/main` `212e721c`,
Merge PR #48; contains PR #47) contains PR #47 (`72599a33`, `01f01956`) and
PR #48 (`440f9d2d`, test fix `bf1dedcf`): download protection
now reaches ICAP RESPMOD through Squid for responses without `Content-Type`
(e.g. real `secure.eicar.org/eicar.com`), `text/plain`, `Content-Disposition:
attachment` and dangerous/archive/document URL suffixes; `squid.static`
defines `missing_content_type` (quoted `"^$"` in 4.6.7, fixed to unquoted
`^$` in 4.6.8 PR #50), `content_disposition_attachment`,
`download_extension` and `download_response` ACLs, the dynamic
`allow download_response` rule is active only for `STANDARD`/`STRICT`
(`OFF` HTML-only), Squid mimetypes include `text/plain` and download
content-type aliases, and mode changes rewrite `squid.conf`. `eblocker-quic-proxy`
matches the candidate set over QUIC/HTTP3 (bounded by `-max-icap-body`,
large media streaming, ICAP errors fail closed, tunnel/CONNECT paths
unchanged). EICAR test files, archives and documents are inspected again.
PR #48 adds accessible Controlbar Tracker/Ads domain rows that expand to
show the exact blocked request URLs per domain (path/query/fragment,
keyboard Enter/Space, long-URL wrapping, dark/light styling; UI-only, no
backend change), with the HelpCenter close-listener test fix (46 files /
586 UI tests). Project version was `4.6.7` (POMs/package/lockfile and
`eblocker-lists` dependency `eblocker-icapserver:4.6.7`); `eblocker-squid`/
`-common` stayed `7.8-1+eblocker4`, `eblocker-coredns` `0.9-9`,
`eblocker-network-tools` `2.4.5` and the 29 backports unchanged. DE/EN 4.6.7
release notes/splash/message center linked `v4.6.7` (Full-Changelog
`v4.6.6...v4.6.7`). The final 4.6.7 release followed: tag `v4.6.7`
(annotated tag object `64644975…`) on merge `cc1e60f3`, GitHub Release ID
`496773484`, 42 assets, Release packages run `51695314761` `success`;
app/UI/baseconfig/certificate-validator `4.6.7.20261225003923`, lists
`3.1.0~daily+20261225004323`, CoreDNS `0.9-9`, Squid/-common
`7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports; APT sync 502 checks,
41/41 byte-identical, `SHA256SUMS` `9ab47e57…`; VM106 final 42/43 (the
single FAIL was the quoted `missing_content_type` ACL, fixed by PR #50 in
4.6.8), RPi live 289/289. No 4.6.7 VM/RPi image was built and the existing
4.6.6/4.6.5/4.6.4 artifacts, images and hashes remain unchanged; evidence:
`/var/lib/eblocker-vm/evidence/4.6.7/{prep,release-apt,vm106-final,rpi-final,download-gating,controlbar-details}/REPORT.md`.

### 4.6.6 final release (historical; packages released, no 4.6.6 images built)

The 4.6.6 release on `release/4.6.6` (base `origin/main` `3ad9284e`, Merge
PR #46) contained PR #46 (`6bb07287`, `73cf2044`): WebSocket/WebTransport
handshakes through the real eBlocker ICAP fixed in `eblocker-icapserver` and
`eblocker-quic-proxy`. The release followed as tag `v4.6.6` (annotated tag
object `7c60b09a…` on merge `d23a77b7`, GitHub Release `496713417`, 42
assets; app/UI/baseconfig/certificate-validator `4.6.6.20261224231230`,
lists `3.1.0~daily+20261224231603`, Squid/-common `7.8-1+eblocker4`, CoreDNS
`0.9-9`, network-tools `2.4.5`, 29 backports; APT sync 502 checks, 41/41
byte-identical; `SHA256SUMS` `391c960b…`). No 4.6.6 packages, images or
artifacts were built by the prep step; the package release followed and no
4.6.6 images were built. The existing 4.6.5/4.6.4 artifacts, images and
hashes remain unchanged; evidence:
`/var/lib/eblocker-vm/evidence/4.6.6/{prep,release-apt,quic-ws-fix}/REPORT.md`.

### 4.6.5 final release (historical; packages released, no 4.6.5 images built)

After the 4.6.4 release, PR #39 (`f383d8f1`, npm minor/patch group: Vite
8.4.5, vue-tsc 3.4.4) and PR #40 (`32125660`, maven-source-plugin 3.5.0)
merged, followed by PR #42 (`0c60ea5d`, Squid first-boot timeout hardening:
wait-for-certvalidator 240 s, `TimeoutStartSec=300s`, package
`eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker4`), PR #43
(`cd600e67`, IPv6 NDP/ICAP session race fix and certvalidator CRL/OCSP
address fallback IPv4-first plus `eblocker-coredns` ordering), PR #44
(`c2ad5304`, QUIC/HTTP3 WebSocket/WebTransport Extended CONNECT via ICAP,
0-RTT rejection 425, ECH retry_configs, webtransport-go v0.12.0, rebuilt
static amd64/arm64 binaries) and PR #45 (`f89a1b5b`, HttpsShieldArchiveScanner
for ZIP/RAR4-5/7z/TAR/GZIP/BZIP2/XZ, nested depth 3, OOXML/ODF/EPUB,
STANDARD/STRICT limits, Squid MIME forwarding, new Java deps
commons-compress 1.28.0, xz 1.12, junrar 8.1.2), bringing `main` to
`f89a1b5b`. The 4.6.5 release (tag `v4.6.5`/merge `1c568fda`, GitHub Release
`496638353`, 42 assets) bumps the application version to `4.6.5`
(`4.6.5.20261224213254`), keeps `eblocker-coredns 0.9-9` and
`eblocker-network-tools 2.4.5` unchanged (29 backports unchanged) and uses
Squid/-common `7.8-1+eblocker4` plus lists
`3.1.0~daily+20261224213613`, with DE/EN 4.6.5 release
notes/splash/message center (link `v4.6.5`). APT sync/verification
(502 checks) and VM106/Pi live verification followed; the only 4.6.5
VM106 failure (WebSocket tunnel closing after the handshake) is fixed by
PR #46 in 4.6.6. The 4.6.5 prep task built no images or packages; the
4.6.5 package release followed separately, and no 4.6.5 images were built.
The 4.6.4 artifact hashes/records above remain unchanged. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.5/prep/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.6.5/release-apt/REPORT.md`.

### 4.6.4 final release (historical; VM image remains current because no 4.6.8 or 4.6.9 VM image was built)

The 4.6.4 VM image remains the latest built VM image (app
`4.6.4.20261224160745`, Squid/-common `7.8-1+eblocker3`, CoreDNS `0.9-9`,
lists `3.1.0~daily+20261224161043`, 29 backports; fresh-overlay
**765/765 PASS**; evidence `/var/lib/eblocker-vm/evidence/4.6.4/vm-image-final/REPORT.md`).
Its RPi 4.6.4 image is retained (`rpi/SHA256SUMS` 7/7) and its complete
release/APT/verification records remain in `CHANGELOG.md`, `docs/` and
`/var/lib/eblocker-vm/evidence/4.6.4/`.
