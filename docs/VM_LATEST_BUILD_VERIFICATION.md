# eBlocker VM Latest Build Verification (current VM image `4.6.4.20261224160745`; 4.7.0 preparation: no new image, VM106 follow-up live QA PASS with 4.6.14 baseline restored; 4.6.14 final hotfix VM106 65/65 PASS with DEFECT-1 fixed; 4.6.13 final VM106 61/65 PASS with DEFECT-1 device export; historical 4.6.12 release VM106 63/63)

Date: 2027-01-02 (4.7.0 release preparation on `release/4.7.0`, base main
`ee5e71ae`, version bump `4.6.14` → `4.7.0`; published snapshot remains
`v4.6.14`; **no new 4.7.0 VM/RPi images**; latest VM image remains 4.6.4,
latest RPi image remains 4.6.8; VM106 follow-up live QA PASS with exact
released 4.6.14 baseline restored). The current/latest built **VM image
remains the final release `v4.6.4` image `4.6.4.20261224160745`** (main
checkout `5cbb403a`, tag `v4.6.4`). **No 4.7.0, 4.6.14, 4.6.13, 4.6.12,
4.6.11, 4.6.10 or 4.6.9 VM image was built** (4.6.14/4.6.13 user decisions
"Keine neuen Images"/"Ja, 4.6.12 ohne neue Images (empfohlen)"/"Veröffentliche
4.6.14 als Hotfix ohne neue Images"; no user image decision was requested for
4.7.0); **no 4.6.8 VM image was built** either (deferred on explicit user
instruction "Bitte erstmal kein VM image build").
`/var/lib/eblocker-vm/images/SHA256SUMS` remains unchanged at 12 entries
(VM 4.6.4 + retained 4.6.3 + 4.6.2 + 4.6.0), and no
4.7.0/4.6.14/4.6.13/4.6.12/4.6.11/4.6.10/4.6.9/4.6.8 VM entries exist in
product manifests or `artifacts/SHA256SUMS`. The final 4.6.14 hotfix release was verified live on
VM106 **65/65 PASS (0 FAIL)** with the published packages, including the live
DEFECT-1 export fix proof (`/var/lib/eblocker-vm/evidence/4.6.14/vm106-final/REPORT.md`);
the 4.6.13 release was verified live on VM106 **61/65 PASS, 4 FAIL = DEFECT-1
device export** (fixed in 4.6.14;
`/var/lib/eblocker-vm/evidence/4.6.13/vm106-final/REPORT.md`); the historical
4.6.12 release passed **63/63 PASS (0 FAIL)**
(`/var/lib/eblocker-vm/evidence/4.6.12/vm106-final/REPORT.md`). There is no
4.6.14/4.6.13/4.6.12 VM fresh-overlay verification and no Pi verification
(Pi off/not on site).

## 4.7.0 release preparation (unpublished; no 4.7.0 VM image built; current VM image remains 4.6.4; published snapshot remains `v4.6.14`)

| Item | 4.7.0 preparation status |
| --- | --- |
| Release | Not released; `release/4.7.0` prep on base main `ee5e71ae`, version bump `4.6.14` → `4.7.0` (2027-01-02). Published snapshot remains `v4.6.14` (tag `v4.6.14` → `f033ec54`, Release ID `505269868`, 42 assets, VM106 65/65 PASS). No tag, GitHub Release, package/image build or APT sync in preparation. |
| Packages / APT | No 4.7.0 packages or APT sync in preparation; published packages remain 4.6.14 (`4.6.14.20261231111111`, lists `3.1.0~daily+20261231111233`, CoreDNS `0.9-13`). Next release would ship CoreDNS `0.9-14` (`strictrefuse`, `dns_cache_bins`), config reference 457 keys. |
| Contents (prep) | Tor strict mode (#92), Personal Firewall decision transparency (#97), Doctor/device analysis (#98/#99), statistics hub/windowed DNS cache (#95/#96), WireGuard phases 1–4 (#93/#107), updater overhaul (#80), diagnostics privacy (#102/#103), history archive/USB-verified factory reset (#109/#134), HTTPS exceptions/v7 backup (#101), hardening follow-ups #205–#214 (root-only updater/DHCP logs, root-safe diagnostics read/publish C-1 fix), Dependabot bumps. DE/EN notes 3 highlights link `v4.7.0`, Full Changelog `v4.6.14...v4.7.0`. |
| Prep checks | Maven 4682 icapserver tests (0 failures/errors, 7 skipped) + 86 certificate-validator + baseconfig 0; UI Vitest 105 files / 1382 tests, typecheck + five SPAs; Go license-server and CoreDNS Go tests (6 packages); CI shell/helper suites incl. `test-dhcp-log-hardening` 33 PASS; config reference 457 keys. |
| VM106 live | Follow-up live QA **PASS** with a dev build from main `4cf3d483`, then exact released 4.6.14 baseline restored (417 packages SHA-256 `c6f62daa…d32e`, CoreDNS `0.9-13`, 0 failed units, baseline counts 16/18/8/19/14/7; non-blocking notes N1–N3 documented). Evidence `/var/lib/eblocker-vm/evidence/qa-followups-final-vm106/REPORT.md`. |
| Pi / images / context | No Pi verification (Pi off/not on site); **no new 4.7.0 VM/RPi image built**; latest VM image remains `4.6.4.20261224160745`, latest RPi image remains `4.6.8.20261225021754`; `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4 lines and context `SHA256SUMS` 4/4 unchanged. |
| Evidence | `/var/lib/eblocker-vm/evidence/4.7.0/prep/`, `/var/lib/eblocker-vm/evidence/qa-followups-final-vm106/REPORT.md` |

## 4.6.14 hotfix release verification (published snapshot; no 4.6.14 VM image built; current VM image remains 4.6.4)

| Item | 4.6.14 status |
| --- | --- |
| Release | `v4.6.14`, annotated tag object `55d1fb475b81d7fbcc82dcb53e3d6e6303ce2ff5` → merge commit `f033ec54f43eca989fad1c65bb933e8e43154b48` (`Merge pull request #79`; export fix PR #78 `0878e9ee`/merge `3da3eaf6`, prep PR #79 `e655ffe0`/merge `f033ec54`; PR Verify `52950937247` success, main Verify `52952316092` success Attempt 1; PR #78 PR Verify `52948492753` success 4m31s, main Verify `52949209945` success 5m09s); GitHub Release ID `505269868` (title `eBlocker v4.6.14`, 42 assets = 41 `.deb` + `SHA256SUMS`, total 249,449,142 B, `SHA256SUMS` 4,690 B SHA-256 `cd181d67f5f989b866dc7905da4c41c133e52e544f8b2d5d4f7a76214199ea1b`, 41/41 OK, notes 22,545 B — body replaced the workflow auto-notes after publish; release ID/assets/timestamps unchanged, Full Changelog `v4.6.13...v4.6.14`, latest, `draft=false`, `prerelease=false`, created 2026-12-31T11:09:37Z, published 2026-12-31T11:21:41Z); `Release packages` run `52953828081` `completed/success` Attempt 1 (11:09:40Z–11:21:46Z, 12m06s, all 7 jobs green). Release counts after publish: 0 `lists-*`, 25 `v*` (`v4.6.14` latest) |
| Packages / APT | app/UI/baseconfig/certificate-validator `4.6.14.20261231111111`; lists `3.1.0~daily+20261231111233` (fresh mirror build, 104 files, HaGeZi 5,613,722 / 2,808,399 B); CoreDNS `0.9-13` unchanged (with `cachestats`); OpenSSH backport `1:10.7p2-1+deb12u0.eblocker1` (14 amd64/arm64 packages); Squid/-common `7.8-1+eblocker4`; network-tools `2.4.5`; 29 backports. Canonical `/var/lib/eblocker-vm/final-release-4.6.14/` 41/41 OK. APT sync state `tag=v4.6.14`, `requested_release=v4.6.14` (42 assets/41 packages); source/pool/canonical 41/41 byte-identical, 0 old entries, 24 stanzas per arch (7 all + 17 each), **505 checks OK**, 0 failures; gpgv OK, 13 key/APT source files unchanged, `eblocker-apt.gpg` SHA-256 unchanged, `final-release-4.6.13` unchanged (42/42); attempt 1 exit 0 in 19 s; internal/LAN/external public IP/SNI `37.221.92.10` HTTP 200 `verify=0`, 24 stanzas, 4× `Version: 4.6.14.20261231111111`, CoreDNS `0.9-13`, lists `3.1.0~daily+20261231111233`, external `InRelease` gpgv exit 0; APT simulation `apt-get update` exit 0, 24/24 checks, install simulation exit 0 (234 newly installed, 0 errors) |
| Contents | Device list export hotfix (raw `.noSerialization()` response, non-conflicting `type` parameter `?type=csv|tsv|xlsx`, default CSV, unknown 400, strict `Format.fromString`, UI `?type=`, real HTTP `DeviceExportHttpIntegrationTest`); all 4.6.13 contents retained (CalimerO76 backlog, README, CoreDNS `0.9-13` with `cachestats`); DE/EN release notes 3 highlights/link `v4.6.14`/history 4.6.13/…/4.6.1; prep checks Maven 3251 icapserver (7 skipped) + 86 certificate-validator + baseconfig 0, Vitest 760/760 in 60 files, vue-tsc + five SPAs, Go license-server 129 PASS lines/`go vet`, CoreDNS Go tests 6 packages, CI release-assets 7/7, developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8, shellcheck 0, config-reference 426 keys, markdown 74 files/313 links/0 missing |
| VM106 live | **65/65 PASS, 0 FAIL** (`/var/lib/eblocker-vm/evidence/4.6.14/vm106-final/REPORT.md`, `POINTS_SUMMARY.json`): Before-Baseline & APT Upgrade/Reboot 14/14 (exact 4.6.13 baseline `a1ec2b86…` before; 5 upgrades = four app packages `4.6.14.20261231111111` + lists `3.1.0~daily+20261231111233`, 0 new/removed; CoreDNS stays `0.9-13` not in APT history, binary SHA unchanged `a0987488…c976`, Corefile unchanged `a4bf2a48…eb0c`, dpkg-list SHA `e9ed2a7f…5542`); Guard/Inactive Posture & License Domain 8/8 (guard enabled/ordered/exit 0, both shadow root fields `!`, root L, SSH off/port 22 closed, dev inactive/default serverUrl, 19/19 403, UI card inactive/no nav 3/3, domain healthz 200 / `/license/` 302 / admin 200 verify=0); **DEFECT-1 Export Fix Proof & 4.6.13 Feature Sanity 15/15** (API `?type=csv` 200 `text/csv; charset=UTF-8` `devices.csv` 4,537 B 19-column header + 16×19 rows lossless vs devices API incl. 13 multi-IP devices, IPv6 order, comma vendor; `?type=tsv` 200 `text/tab-separated-values; charset=UTF-8` `devices.tsv` 4,533 B 17×19 identical; `?type=xlsx` 200 OOXML `devices.xlsx` 4,669 B valid ZIP/openpyxl sheet `Devices` 17×19; default 200 CSV; `type=pdf` 400; old `format=csv` 400; no auth 401; POST 405; search/columns/page params leave full 16-device export; UI CSV/TSV/XLSX buttons downloaded real files 4,537/4,533/4,669 B without error notifications, search "OpenClaw" 1 row shown but full 16 devices exported; 4.6.13 sanity: cache info 200 available=true + UI flush 200, central rules `[]`/preview + tab, quick-help "percentage", events search 100→78 + pagination, core smoke 7/7); UI 4.6.14 11/11 (Splash EN+DE 3 highlights incl. DEFECT-1 hotfix + link `v4.6.14`, Message Center, core smoke, no Developer nav); Functional Regression 9/9; Final Cleanup & Verification 8/8 (VM stays on 4.6.14; final boot `b51eee1f-3275-4db4-bfb5-7b26053d8b4f`; dpkg-list SHA `e9ed2a7f…5542`; counts 16/18/8/19/14/7; `/etc/hosts` `5c2f3d2b…0616` byte-identical; Corefile `a4bf2a48…eb0c`; both shadow root fields `!`; `apt list --upgradable` empty; 0 failed units, 10 core services `NRestarts=0`, 0 App/Journal ERROR; temp/PVE/host routes clean). Harness notes transparent (dynamic "Last online" cell, unique-ID count, first runs preserved) |
| Pi / images / context | No Pi verification (Pi off/not on site); **no new 4.6.14 VM/RPi image built**; latest VM image remains `4.6.4.20261224160745`, latest RPi image remains `4.6.8.20261225021754`; `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4 lines, context 4/4 unchanged; no 4.6.14 image entries |
| Open follow-ups | Central domain rules not yet in the configuration backup; APP-01 VM image window mapping unproven; developer-mode accessibility reachability open; CI timing flake `tests/ci/test-squid-boot-race.sh`; Debian Bookworm OpenSSL (announced 2026-01-26)/sudo/glibc/polkit; RPi kernel 6.12.25 separately; long-term `script_wrapper` helper split; F2 backup import `includeKeys=true` SSL-context rebind and F3 `UsersBackupProvider`/`importDevices` side effects; H4 explicit forward proxy 3128; npm 5 moderate dev-chain advisories (`npm audit --omit=dev`: 0); operator custody of license signing key/rotation secret/admin password hash; guard boot-time limit; PR #77 not merged/not part of 4.6.13/4.6.14 |
| Evidence | `/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md` |

## 4.6.13 release verification (historical; no 4.6.13 VM image built; current VM image remains 4.6.4)

| Item | 4.6.13 status |
| --- | --- |
| Release | `v4.6.13`, annotated tag object `d7849c74…` → merge commit `1b4644b5aeb15c7719c2875dc47d19f340a41407` (`Merge pull request #76`; prep PR #75 `f70bae49`/`cf9a7265`/merge `6b5f30fa`, CoreDNS `0.9-13` bump PR #76 `ad4d12b4`/merge `1b4644b5`; PR Verify `52937937174` success, main Verify `52939496082` success Attempt 1; PR #76 PR Verify `52941302853` success, main Verify `52941985537` success Attempt 1); GitHub Release ID `505189937` (title `eBlocker v4.6.13`, 42 assets = 41 `.deb` + `SHA256SUMS`, total 249,468,388 B, `SHA256SUMS` 4,690 B SHA-256 `52c01c57aa3313967bfe80699a290d0879e580deb55d9415a6915578727e5678`, 41/41 OK, notes 35,388 B, Full Changelog `v4.6.12...v4.6.13`, latest at the time); `Release packages` run `52942846949` `completed/success` Attempt 1 (12m15s, all 7 jobs green); after publish 0 `lists-*`, 24 `v*` releases |
| Packages / APT | app/UI/baseconfig/certificate-validator `4.6.13.20261231095159`; lists `3.1.0~daily+20261231095310` (fresh mirror lists, HaGeZi 5,613,722 / 2,808,399 B); CoreDNS `0.9-13` (new `cachestats` plugin, `-plugins` lists `cachestats`; bumped because PR #70 added the plugin while version was still `0.9-12`; configupdater writes `cachestats` before `cache`); OpenSSH backport `1:10.7p2-1+deb12u0.eblocker1` (14 packages); Squid/-common `7.8-1+eblocker4`; network-tools `2.4.5`; 29 backports. Canonical `/var/lib/eblocker-vm/final-release-4.6.13/` 41/41 OK. APT sync state `tag=v4.6.13`, `requested_release=v4.6.13` (42 assets/41 packages); source/pool/canonical 41/41 byte-identical, 0 old entries, 24 stanzas per arch, **505 checks OK**, 0 failures; gpgv OK, 13 key/APT source files unchanged, `final-release-4.6.12` unchanged; attempt 1 exit 0 in 20 s; external via `37.221.92.10` `InRelease` 200 `verify=0` + gpgv 0, `Packages` 200 `verify=0` with 4× `4.6.13.20261231095159`, CoreDNS `0.9-13`, lists; simulation 24/24 |
| Contents | CalimerO76 backlog: firewall/DNS/device-switch, backend data quality, backup/restore/reset security incl. reset gating and REST-01/02/03, UI features (device columns/export, PF recording, partially blocked, DNS cache info, events, IPv6, quick help), central domain rules, UI/table/navigation/a11y fixes, CoreDNS `0.9-13` rebuild with `cachestats`; all 4.6.12 contents retained; DE/EN release notes 4 highlights/link `v4.6.13`/history 4.6.12/…/4.6.1; prep checks Maven 3247 icapserver (7 skipped) + 86 certificate-validator + baseconfig 0, Vitest 760/760 in 60 files, Go license-server 129 PASS lines, CoreDNS Go tests 6 packages, CI release-assets 7/7, developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8, shellcheck 0, config-reference 426 keys, markdown 313 links/0 missing |
| VM106 live | **61/65 PASS, 4 FAIL = DEFECT-1 device export broken** (`/var/lib/eblocker-vm/evidence/4.6.13/vm106-final/REPORT.md`, `POINTS_SUMMARY.json`): Before/APT/Reboot 14/14 (exact 4.6.12 baseline before; 6 upgrades = four app packages `4.6.13.20261231095159` + lists `3.1.0~daily+20261231095310` + CoreDNS `0.9-12 → 0.9-13`, 0 new/removed; CoreDNS binary SHA `a0987488…c976`, `-plugins` lists `cachestats`; Corefile `cachestats` line 13 before `cache` line 14 → `a4bf2a487ea0f2c61a6e2721b10d6df7b849d9b9a08e8a15c576a0f7730ceb0c`; dpkg-list SHA `59a0b727…b5f9`); Guard/Posture/License 8/8 (guard enabled/ordered/exit 0 `activation-missing` → `lockdown enforced`; both shadow root fields `!`, root L; SSH off/port 22 closed; dev inactive/default serverUrl, 19/19 403; UI card inactive/no nav 3/3; domain healthz 200 / `/license/` 302 / admin 200 verify=0); New 4.6.13 Features 11/15 (DNS cache info PASS `/dns/cache/info` 200 available=true counters rising + Redis `dns_cache_stats` + UI cache card/flush 200 "Cache flush requested"; central rules PASS list `[]`, preview `Example.Test.` → `example.test` affectedDevices/conflicts/protectionRequirements, apply → undo/delete leave `[]`, UI tab + preview; device export 4 FAIL = DEFECT-1); UI 4.6.13 11/11 (Splash EN+DE 4 highlights + link `v4.6.13`, Message Center, quick-help "percentage", events search 100→78 + pagination, columns chooser + export buttons visible, core smoke 7/7, no Developer nav); Functional Regression 9/9; Final Cleanup & Verification 8/8 (VM stays on 4.6.13; final boot `a1ec2b86-4076-45e7-a5f5-5f83f9da8c2f`; counts 16/18/8/19/14/7; `/etc/hosts` `5c2f3d2b…0616` byte-identical; Corefile `a4bf2a48…eb0c`; both shadow root fields `!`; `apt list --upgradable` empty; 0 failed units, 10 core services `NRestarts=0`, 0 App/Journal ERROR). **DEFECT-1 (fixed in 4.6.14):** GET `/api/adminconsole/devices/export?format=csv|tsv|xlsx` → HTTP 400 `Requested representation format not supported: … Supported formats: json`; without `format` → HTTP 500 `Document nesting depth (1001) exceeds maximum`; UI CSV click 400 + error; root cause `Request.parseQueryString()` copied `format` into headers, `WebServer.negotiateResponseMediaType()` reserves `format`, route lacked `.noSerialization()` so ByteBuf was Jackson-serialized; unit tests mocked fetch |
| Pi / images / context | No Pi verification (Pi off/not on site); **no new 4.6.13 VM/RPi image built**; latest VM image remains `4.6.4.20261224160745`, latest RPi image remains `4.6.8.20261225021754`; `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4 lines, context 4/4 unchanged; no 4.6.13 image entries |
| Evidence | `/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913,release-apt,vm106-final,docs-final}/REPORT.md` |

## 4.6.12 release verification (historical for 4.6.13/4.6.14; no 4.6.12 VM image built; current VM image remains 4.6.4)

| Item | 4.6.12 status |
| --- | --- |
| Release | `v4.6.12`, annotated tag object `5f4749ae316f9326600c32786ff99190888f4367` → merge commit `e475fbdbff95d90805f0a883c170913a6362c693` (`Merge pull request #68`; parents `cb3fea07` + `c1fb8b43`; prep PR #64 `1b0c7950`/merge `1a0a0d88`; hotfix PR #66 `683a3c65`/merge `cb3fea07`; cleanup PR #68 `c1fb8b43`/merge `e475fbdb`); PR Verify `52910086215` Attempt 2 success after known flake, main Verify `52911237769` success Attempt 1; GitHub Release ID `505019748` (title `eBlocker v4.6.12`, 42 assets = 41 `.deb` + `SHA256SUMS`, total 249,346,108 B, `SHA256SUMS` 4,690 B SHA-256 `6a646b54c09861fe87060dbc0e9c322aa4054c8091155f0e08f011b93b11835c`, 41/41 OK, notes 28,731 B, latest, `draft=false`, `prerelease=false`, created 2026-12-31T06:48:01Z, published 2026-12-31T06:56:15Z); `Release packages` run `52918479932` `completed/success` Attempt 1 (06:48:04Z–06:56:22Z, 8m18s, all 7 jobs green); first attempt run `52912607028` failed (12m38s) in `Build eblocker-lists package with fresh lists` on upstream HaGeZi HTTP 404 (other 5 build jobs green, publish skipped, no release/APT sync; old tag object `979c3bbe` on `1a0a0d88` deleted before any release existed), fixed by PR #66 mirror (`hagezi-mirror.dnsbunker.org`, 7 URLs HTTP 200; lists package 110 files, `hagezi-pro.txt_src` 5,609,993 B, `hagezi-tif-mini.txt_src` 2,782,999 B); PR #68 prune on release left 0 `lists-*` releases and 23 `v*` releases |
| Packages / APT | app/UI/baseconfig/certificate-validator `4.6.12.20261231064930`; lists `3.1.0~daily+20261231065039`; CoreDNS `0.9-12`; OpenSSH backport `1:10.7p2-1+deb12u0.eblocker1` (14 amd64/arm64 packages); Squid/-common `7.8-1+eblocker4`; network-tools `2.4.5`; 29 backports versions-equal to 4.6.11. Canonical `/var/lib/eblocker-vm/final-release-4.6.12/` 41/41 OK. APT sync state `tag=v4.6.12`, `requested_release=v4.6.12` (42 assets/41 packages); source/pool/canonical 41/41 byte-identical, 0 old entries, 24 stanzas per arch (7 all + 17 each), **505 checks OK**, 0 failures; gpgv OK, 13 key/APT source files unchanged, `eblocker-apt.gpg` SHA-256 unchanged, `final-release-4.6.11` unchanged (42/42); attempt 1 exit 0 in 19 s; external public IP/SNI `37.221.92.10` HTTP 200 `verify=0`, 24 stanzas, `Version: 4.6.12.20261231064930` for icapserver/baseconfig/UI/cert-validator and lists `3.1.0~daily+20261231065039`, external `InRelease` gpgv exit 0; LAN/internal HTTP 200; APT simulation `apt-get update` exit 0, 24/24 checks, install simulation exit 0 (234 `Inst`, 0 failures) |
| Contents | PR #62 boot-time Developer Mode guard (merge `750bec2c`, commit `3548c364`): `eblocker-developer-guard.service` (`Type=oneshot`, `DefaultDependencies=no`, `After=local-fs.target systemd-remount-fs.service`, `Before=sysinit.target ssh.service ssh.socket`, `WantedBy=sysinit.target`), offline `activation.json` verification with packaged root-owned public key/device id, fail-closed lockdown removing the root hash from `/etc/shadow` and `/etc/shadow-` via `developer_shadow_lock`, root/developer SSH keys/drop-in and SSH stop/disable, active token no-op, hash-removing `developer_root_lock` on deactivation/factory reset, known limit boot-time + manual unit start; all 4.6.11 contents retained (Developer Mode + license service PR #58/merge `2fbe6af4`; license-domain follow-up PR #60/merge `3fd859b0`); HaGeZi mirror hotfix PR #66 (`683a3c65`/merge `cb3fea07`) and lists retention cleanup PR #68 (`c1fb8b43`/merge `e475fbdb`); DE/EN release notes 3 highlights/link `v4.6.12`/history 4.6.11/…/4.6.1; prep tests Maven 3176 icapserver (7 skipped) incl. `DeveloperBootGuardPackagingTest` 4 tests + 86 certificate-validator + baseconfig 0, Vitest 695/695 in 52 files, Go license-server 129 PASS lines, CI release-assets 7/7, developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid 8/8, QUIC 6/6, helpers 8/8 + 8/8; prep guard dev-build VM106 live 33/33 with exact rollback to 4.6.11 |
| VM106 live | **63/63 PASS, 0 FAIL** (`/var/lib/eblocker-vm/evidence/4.6.12/vm106-final/REPORT.md`, `POINTS_SUMMARY.json`): Before-Baseline & APT Upgrade/Reboot 13/13 (actual before boot `c4d1761c…` exact 4.6.11 baseline, stale lists candidate refreshed in step 2; APT update 4.6.11 → 4.6.12 via `https://10.0.17.138/eblocker stable` RC 0, 5 upgrades = four app packages `4.6.12.20261231064930` + lists `3.1.0~daily+20261231065039`, 0 new/removed, no manual debs, CoreDNS/OpenSSH/Squid/network-tools unchanged, reboot); Default Posture & License Domain 8/8 (guard unit 0644 root:root enabled/ordered `sysinit.target.wants`, `Type=oneshot`/`DefaultDependencies=no`/After/Before/WantedBy, `Result=success`/`ExecMainStatus=0`, boot journal `activation-missing` → `lockdown enforced`; shadow transition: 4.6.11 root `!`-prefixed hash len 74 + `/etc/shadow-` hash len 73 → 4.6.12 both root fields exactly `!` len 1, 0640 0:42, root L; SSH disabled/stopped, port 22 closed, no drop-in/keys; developer inactive, default `serverUrl=https://apt-eblocker.clawsucht.eu/license` no override, 19/19 protected endpoints 403, UI License card inactive/no Developer nav 3/3; 12 `developer_*` helpers); Tamper Test Inactive 3/3 (root password via `chpasswd` + root/dev keys + drop-in + SSH active port 22 → reboot → both shadow fields `!`, root L, SSH disabled/stopped, port 22 closed/refused, drop-in+keys removed, guard exit 0); Fail-Closed Token Cases 4/4 (malformed JSON `activation-invalid`, unknown kid `token-key`, bad signature `token-signature` each lockdown both shadow files/SSH/port 22/drop-in/keys, exit 0, no valid token left); Active Positive Test & Deactivation Hash Removal 7/7 (default-domain API activation, root P/hash + SSH key/enable → reboot → guard log `activation is valid … leaving root/SSH unchanged`, token byte-identical valid, root P, SSH active/port 22, drop-in/keys unchanged, exit 0, 0 errors; deactivation active=false, token/debug/SSH/drop-in/keys gone, root L and both shadow root fields `!` via hash-removing helper, reboot guard confirms lock exit 0); UI 4.6.12/Message Center/Core Smoke 11/11 (Splash EN+DE 4.6.12 3 highlights link `v4.6.12`, Message Center 4.6.12, core UI smoke 7/7; raw UI default 3/3, splash 3/3, message center 1/1, core smoke 7/7); Functional Regression 9/9 (DNS UDP/TCP/5300 `example.com`, localzones+cleanup, HTTP/HTTPS 200, QUIC HTTP/3 200 verify=0 via 3140, TLSF/Cert/ICAP active, EICAR `/no-ct/eicar` + `/download/eicar.bin` blocked without EICAR bytes, harmless download byte-identical, modes OFF/false/OFF); Final Cleanup & Verification 8/8 (final boot ID `60f5994d-3be9-4197-9e06-677876d2e38d`; 4.6.12 packages, no rollback; dpkg-list SHA `b124b18d…624f`; `apt list --upgradable` empty; counts 16/18/8/19/14/7; Corefile `4ed8ecaa…44f8` and `/etc/hosts` `5c2f3d2b…0616` byte-identical; modes OFF/false/OFF; both shadow root fields `!`; no token/debug/drop-ins/keys; 0 failed units, 10 core services `NRestarts=0`, 0 App/Journal ERROR; temp/PVE/host routes cleaned). Defects: none; observation: 4.6.12 guard removes the empty `/etc/ssh/eblocker-developer` directory; harness-only expectation corrections documented, no checks weakened |
| Pi / images / context | **No Pi verification** (Pi off/not on site); **no new 4.6.12 VM/RPi image built** (user decision). Latest VM image remains `4.6.4.20261224160745` (765/765 fresh-overlay PASS); latest RPi image remains `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`. `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4 lines (3 VM 4.6.4 + 1 RPi 4.6.8); context folder 4/4 (`SHA256SUMS`) with VM 4.6.4/4.2.0 and RPi 4.6.8/4.2.0, unchanged; no 4.6.12 image entries |
| Open follow-ups | Guard boot-time/manual-unit limit (runtime root `systemctl start ssh` while inactive corrected only at next boot; invalid activation state not auto-deleted by a running icapserver); Debian Bookworm OpenSSL (announced 2026-01-26)/sudo/glibc/polkit; RPi kernel 6.12.25 separately; long-term `script_wrapper` helper split; CI timing flake `tests/ci/test-squid-boot-race.sh`; F2 backup import `includeKeys=true` SSL-context rebind/HTTP-response loss; F3 `UsersBackupProvider`/`importDevices` side effects; H4 explicit forward proxy 3128 pre-existing intercept; npm 5 moderate dev-chain advisories (`npm audit --omit=dev`: 0); operator custody/backup of license signing key, rotation secret and admin password hash; trademark/legal review; RPi `dist-upgrade` manual; global IPv6/Windows tests external; Squid template expansion; RPi hardware boot B8; QUIC tunnel/WebTransport limits; DNS over TCP/53 limits (dynamic IPv6 host rules, `::1:53`, `tun33`/Tor/VPN views not live-tested, Tor DNSPort 9053 UDP-only, `/stats` scope) |

## 4.6.11 release verification (historical; superseded by 4.6.12/4.6.13/4.6.14; no 4.6.11 VM image built; current VM image remains 4.6.4)


| Item | 4.6.11 status |
| --- | --- |
| Release | `v4.6.11`, annotated tag object `494d79dfd3c57eaa84c541013a65789878232f16` → merge commit `204299e70309e2294184e40b941e6bff2424efd5` (PR #61; parents `3fd859b0` + `0d2cdcb8`, prep commit `0d2cdcb8`); PR Verify run `52899775207` success Attempt 1, main Verify run `52901017236` success Attempt 1; GitHub Release ID `504918617` (title `eBlocker v4.6.11`, 42 assets = 41 `.deb` + `SHA256SUMS`, total 249,332,422 B, notes 29,099 B, latest, `draft=false`, `prerelease=false`, published 2026-12-31T04:45:51Z); Release packages run `52902391039` `completed/success` Attempt 1 (04:35:37Z–04:45:54Z, 10m17s, all 7 jobs green) |
| Packages / APT | app/UI/baseconfig/certificate-validator `4.6.11.20261231043649`; lists `3.1.0~daily+20261231043748`; CoreDNS `0.9-12` (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3, static, `localzones`); OpenSSH backport `1:10.7p2-1+deb12u0.eblocker1` (14 amd64/arm64 packages); Squid/-common `7.8-1+eblocker4`; network-tools `2.4.5`; 29 backports versions-equal to 4.6.10. Canonical `/var/lib/eblocker-vm/final-release-4.6.11/` 41/41 OK, `SHA256SUMS` 4,690 B SHA-256 `a51e27d38cb5385039fc262cb07992ef905cbe56795350d83834fe18ffe26113`. APT sync state `tag=v4.6.11`, `requested_release=v4.6.11` (42 assets/41 packages); source/pool/canonical 41/41 byte-identical, 0 old entries, 24 stanzas per arch (7 all + 17 each), **505 checks OK**, 0 failures; gpgv OK, 13 key/APT source files unchanged, `eblocker-apt.gpg` SHA-256 unchanged, `final-release-4.6.10` unchanged; attempt 1 exit 0 in 19 s; external public IP/SNI `37.221.92.10` HTTP 200 `verify=0` bytes identical, LAN HTTP 200, APT simulation `apt-get update` exit 0, 24/24 checks, install simulation exit 0 (234 newly installed) |
| Contents | PR #58 Developer Mode + license service (merge `2fbe6af4`): Go `tools/license-server`, container `eblocker-license-server` on `10.0.17.83:18091`, standard license `FAMLFT`, rotating 8-character developer key, Ed25519 device-bound token `0600` in `0700` without expiry, Developer page tabs Access/Logs & Debug/Services/Certificates/Tools incl. DNS/system, fixed 100x30 Jetty WebSocket web console with one-time ticket, allowlisted `developer_*` helpers via `script_wrapper`, default SSH off/root locked/no host keys, deactivation/factory-reset teardown; PR #60 license-domain follow-up (merge `3fd859b0`): `GET /license/` → `302 /license/admin`, canonical external `https://apt-eblocker.clawsucht.eu/license/`, LAN IP fallback only, temporary `/etc/hosts` (`10.0.17.138 apt-eblocker.clawsucht.eu`) for internal tests; DE/EN release notes 3 highlights/history 4.6.10/…/4.6.1; prep tests Go license-server 129 PASS lines, JUnit 3172 icapserver (7 skipped) + 86 certificate-validator + baseconfig 0, Vitest 695/695 in 52 files, CI release-assets 6/6, developer-scripts 24/24, security-hardening 9/9, CoreDNS 4/4, Squid 8/8, QUIC 6/6, helpers 8/8 + 8/8; content checks UI 4.6.11 + 3 highlights and 0 stale current 4.6.10 titles/links, JAR 4.6.11 with Developer Mode/license-domain code |
| VM106 live | **72/72 PASS, 0 FAIL** (`/var/lib/eblocker-vm/evidence/4.6.11/vm106-final/REPORT.md`, `POINTS_SUMMARY.json`): Upgrade & Baseline 4.6.11 17/17 (APT update 4.6.10 → 4.6.11 via `https://10.0.17.138/eblocker stable`: 5 upgrades = four app packages `4.6.11.20261231043649` + lists `3.1.0~daily+20261231043748`, 2 expected newly installed `openssh-server`/`openssh-sftp-server` `1:10.7p2-1+deb12u0.eblocker1` from baseconfig Depends, 0 removals; reboot; CoreDNS `0.9-12`/Squid `7.8-1+eblocker4`/network-tools `2.4.5` unchanged; `openssh-server` installed but SSH disabled/stopped/port 22 closed/root locked L); Default Posture & License Domain 8/8 (inactive, default `serverUrl=https://apt-eblocker.clawsucht.eu/license` with no config override, 19/19 protected endpoints 403, UI Developer card inactive/no nav entry, `/etc/hosts` single line byte-identical `5c2f3d2b…0616`, domain endpoints `healthz` 200, `/license/` 302 → `/license/admin`, admin 200 with system CA verify=0); Developer Mode Activation/Features/Teardown 16/16 (UI activation via default domain, token `0600` in `0700` Ed25519 valid/device-bound `v=1`/`kid=1`, reboot token byte-identical same `activatedAt`, root password API never logged, SSH key+enable drop-in/port 22/`ssh.service` active → remove+disable, console ticket 200 64-hex 30 s no session, debug on→off drop-ins gone, UI deactivation + full teardown + 19/19 403); UI 4.6.11 11/11 (Splash EN+DE 4.6.11 3 highlights link `v4.6.11`, Message Center 4.6.11, core UI smoke 7/7; raw UI subchecks default 3/3, activation 7/7, deactivation 5/5); Functional Regression 9/9 (DNS UDP/TCP/5300, localzones + cleanup, HTTP/HTTPS 200 example.com, QUIC/HTTP3 200 verify=0 via 3140, TLSF/Cert/ICAP active, EICAR `/no-ct/eicar` and `/download/eicar.bin` blocked without EICAR bytes, harmless download byte-identical, modes OFF/false/OFF; non-blocking 4 transient Squid journal ERROR during mode toggling, service active `NRestarts=0`, final clean boot 0 errors); Final Cleanup & Verification 11/11 (final boot ID `1f1c2e60-7f48-4ef8-991d-e4e30c7ff6c0`; VM106 remains on released 4.6.11 packages, no rollback; dpkg-list SHA `07375489…1f29`; `apt list --upgradable` empty; counts 16/18/8/19/14/7; Corefile `4ed8ecaa…44f8` and `/etc/hosts` `5c2f3d2b…0616` byte-identical; modes OFF/false/OFF; developer dir empty/no token/debug/drop-ins/keys; 0 failed units, 10 core services `NRestarts=0`, 0 App/Journal ERROR; temp/PVE/host routes cleaned, repo clean). Defects: none in 4.6.11 scope; harness-only first-run parser/comparison fixes (02/06/13) preserved in `logs/*-first-run.json`, re-evaluated read-only, no checks weakened. Compare 4.6.10: 285/285 + 20/20, APT sync 22 s |
| Pi / images / context | **No Pi verification** (Pi off/not on site); **no new 4.6.11 VM/RPi image built** (user decision). Latest VM image remains `4.6.4.20261224160745` (765/765 fresh-overlay PASS); latest RPi image remains `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`. `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4 lines (3 VM 4.6.4 + 1 RPi 4.6.8); context folder 4/4 (`SHA256SUMS`) with VM 4.6.4/4.2.0 and RPi 4.6.8/4.2.0, unchanged; no 4.6.11 image entries |
| Open follow-ups | Debian Bookworm OpenSSL (announced 2026-01-26)/sudo/glibc/polkit; RPi kernel 6.12.25 separately; long-term `script_wrapper` helper split; CI timing flake `tests/ci/test-squid-boot-race.sh`; F2 backup import `includeKeys=true` SSL-context rebind/HTTP-response loss; F3 `UsersBackupProvider`/`importDevices` side effects; H4 explicit forward proxy 3128 pre-existing intercept; npm 5 moderate dev-chain advisories (`npm audit --omit=dev`: 0); operator custody/backup of license signing key, rotation secret and admin password hash; trademark/legal review; RPi `dist-upgrade` manual; global IPv6/Windows tests external; Squid template expansion; RPi hardware boot B8; QUIC tunnel/WebTransport limits; DNS over TCP/53 limits (dynamic IPv6 host rules, `::1:53`, `tun33`/Tor/VPN views not live-tested, Tor DNSPort 9053 UDP-only, `/stats` scope). 4.6.12 boot-time guard released (PR #62 merge `750bec2c`, commit `3548c364`, `DeveloperBootGuardPackagingTest` 4 tests, prep live VM106 33/33 with exact rollback to 4.6.11, final VM106 63/63 with released packages; evidence `/var/lib/eblocker-vm/evidence/4.6.12/{prep,vm106-final}/REPORT.md`), no new 4.6.12 images |

## 4.6.10 release verification (historical; no 4.6.10 VM image built; current VM image remains 4.6.4)

| Item | 4.6.10 status |
| --- | --- |
| Release | `v4.6.10`, annotated tag object `186880e995b0bedd0ba700d608de80328b3cf588` → merge commit `89321ba0993afc8ca6914d00a455ad256bb88589` (parents `4335b3b1` + `35f2b235`, `main` = `89321ba0`); GitHub Release ID `504233110` (42 assets = 41 `.deb` + `SHA256SUMS`, total 248,829,532 B, notes 5,900 B, latest, `draft=false`, `prerelease=false`, published 2026-12-30T16:53:29Z); Release packages run `52794273972` `completed/success` Attempt 1 (16:42:07Z–16:53:33Z) |
| Packages / APT | app/UI/baseconfig/certificate-validator `4.6.10.20261230164612`; lists `3.1.0~daily+20261230164949`; CoreDNS `0.9-12` (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3, static, `localzones`); OpenSSH backport `1:10.7p2-1+deb12u0.eblocker1` (14 amd64/arm64 packages, no 10.6p2); Squid/-common `7.8-1+eblocker4`; network-tools `2.4.5`; 29 backports. Canonical `/var/lib/eblocker-vm/final-release-4.6.10/` 41/41 OK, `SHA256SUMS` 4,690 B SHA-256 `9f7c4ebe659896a58ff47211c2f4f179598923fd65afed83d17e0ee42482959a`. APT sync state `tag=v4.6.10`, `requested_release=v4.6.10` (42 assets/41 packages); source/pool 41/41 byte-identical, 24 stanzas per arch, **505 checks OK**, 0 old entries; gpgv/keys 13/13 unchanged, LAN-CA/ZeroSSL 5/5 HTTP 200 `verify=0`, Docker simulation 24/24; attempt 1 in 22 s, container already healthy |
| Contents | PR #56 security hardening (ICAP loopback `127.0.0.1:1344`/`icapBindAddress`, systemd profiles incl. NNP-neutral `icapserver`, `squid_reconfigure` systemd reload, Squid/Unbound version hiding, sysctl hardening; H1–H3 fix `11a81e2d`, dev retest 140/140) and OpenSSH 10.7p2 (dev 41/41) plus DNS over TCP/53 for clients (`d471cc9f`, `636c7869`, `aa645d9a`; dev 74/74, rollback 4.6.9 clean); CoreDNS 0.9-12/verification/build records; Go 110, JUnit 3028 icapserver (7 skipped) + 86 certificate-validator, Vitest 608/608 in 48 files; content checks UI 4.6.10 + 4 highlights, 0 old current 4.6.9 titles/links, JAR 4.6.10 + `Rule.dnsTcp`/`TableGeneratorIp4/6` + `icapBindAddress=127.0.0.1`, hardening/OpenSSH/CoreDNS markers, CI release-assets 6/6, coredns-version 5/5, squid-boot-race 8/8, quic-proxy-unit 6/6, security-hardening 9/9 |
| VM106 live | **285/285 PASS, 0 FAIL + 20/20 read-only final check** (`/var/lib/eblocker-vm/evidence/4.6.10/vm106-final/REPORT.md`): 8 version upgrades (four app packages `4.6.10.20261230164612`, CoreDNS `0.9-12`, lists `3.1.0~daily+20261230164949`, `openssh-client`/`openssh-common` `1:10.7p2-1+deb12u0.eblocker1`) + 1 same-version reinstall `eblocker-squid 7.8-1+eblocker4` = 9 APT entries, 0 new installs/removals; 3 reboots (24.2/24.2/24.0 s, final boot ID `792c118c-5e6a-4065-82d9-5e9402175b53`); 0 failed units, 10 core services `NRestarts=0`, Squid wait status=0, CoreDNS live binary = release binary, no sshd/port 22. Areas: Upgrade/Baseline 21/21; Hardening/OpenSSH/Version-Hiding 34/34 (ICAP only `127.0.0.1:1344` + `NoNewPrivs=0`, 5 units, sysctl `1,1,1,2,0`, Squid/Unbound hiding, header audit, NAT mirroring IPv4 3/3 + IPv6 31/31, OpenSSH 10.7p2); DNS over TCP/53 + Localzones 22/22 (UDP/TCP/DNSSEC IPv4+IPv6, localzones, TC/client retry/upstream TCP, `/stats` scope, domainfilter over TCP, generic `eth0`); network regression 57/57 (Squid/TLS/Brotli 26/26, HTTP/HTTPS ICAP 5/5, QUIC Missing-CA 18/18, HTTP/3 smoke 6/6, cleanup 2/2); UI regression 120/120 (Splash 2/2, Message-Center 1/1, Branding/Legal/Help 14/14, badge `6,34:1` 2/2, Dark 14/14, status filter 19/19 + fixture/cleanup 2/2, nav 42/42, update 2/2, E2E 22/22); final cleanup/read-only 31/31. Final baseline 16/18/8/19/14/7, Corefile `0451fb70…fc9f` exact, `apt list --upgradable` empty, 0 app/journal ERROR in final boot; deviations: 9 APT entries (8 changes + Squid reinstall), baseconfig conffiles restored with `--force-confmiss`, earlier boot 6 harness-caused 404 app-ERROR lines (final 0) |
| Pi / images / context | **No Pi verification** (Pi off/not on site); **no new 4.6.10 VM/RPi image built** (user decision). Latest VM image remains `4.6.4.20261224160745` (765/765 fresh-overlay PASS); latest RPi image remains `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`. `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4 lines (3 VM 4.6.4 + 1 RPi 4.6.8); context folder 4/4 (`SHA256SUMS`) with VM 4.6.4/4.2.0 and RPi 4.6.8/4.2.0, read-only checked and byte-identical before/after; no 4.6.10 image entries |
| Open follow-ups | Debian Bookworm OpenSSL (announced 2026-01-26)/sudo/glibc/polkit fixes; RPi kernel 6.12.25 separately; long-term `script_wrapper` helper split; CI timing flake `tests/ci/test-squid-boot-race.sh` (PR #56 Attempt 1, rerun green, not weakened); H4 explicit forward proxy 3128 pre-existing intercept behavior; F2 backup import `includeKeys=true` SSL-context rebind/HTTP-response loss; F3 `UsersBackupProvider`/`importDevices` side effects; Dependabot #71 low (rescan pending, not dismissed) and #121 medium (`minimatch`, opened 2026-12-30, not dismissed), no open PRs; global IPv6 E2E external; Windows-PC test manual; Squid template expansion stays in `icapserver`/`squid_reconfigure`; RPi hardware boot deferred (B8); QUIC tunnel/WebTransport limits documented; npm 5 moderate dev advisories (`--omit=dev`: 0); trademark/legal review operator point; DNS over TCP/53 limits (dynamic IPv6 host rules, `::1:53` boundary, `tun33`/Tor/VPN views not live-tested, Tor DNSPort 9053 UDP-only, `/stats` scope) |

## 4.6.9 release verification (historical; no 4.6.9 VM image built; current VM image remains 4.6.4)

| Item | 4.6.9 status |
| --- | --- |
| Release | `v4.6.9`, annotated tag object `3b0a461b41d2d6dfa26bf3dd583ec2b26420fb06` → merge commit `8faeb36a115d472677273efdb96063d7ca20d82e` (parents `dd572fe5` + `9147994a`, `main` = `8faeb36a`); Main Verify run `52702492857` `completed/success` Attempt 1; GitHub Release ID `503581064` (42 assets = 41 `.deb` + `SHA256SUMS`, total 248,211,496 B, notes 4,290 B, latest, `draft=false`, `prerelease=false`, published 2026-12-30T07:36:28Z); Release packages run `52702502351` `completed/success` Attempt 1 (07:23:13Z–07:36:31Z) |
| Packages / APT | app/UI/baseconfig/certificate-validator `4.6.9.20261230072516`; lists `3.1.0~daily+20261230072917`; CoreDNS `0.9-10` (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3, `localzones` markers); Squid/-common `7.8-1+eblocker4` (unchanged); network-tools `2.4.5`; 29 backports versions-equal. Canonical `/var/lib/eblocker-vm/final-release-4.6.9/` 41/41 OK, `SHA256SUMS` 4,686 B SHA-256 `a1bde57e8beb74ed4628340603dba520eb023832a8194236d6e39aa9c9d07c70`. APT sync state `tag=v4.6.9`, `requested_release=v4.6.9` (42 assets/41 packages); source/pool 41/41 byte-identical, 24 stanzas per arch, **502 checks OK**, 0 old entries; gpgv/keys 13/13 unchanged, LAN-CA/ZeroSSL 5/5 HTTP 200 `verify=0`, Docker simulation 24/24; APT server container healthy after non-destructive recreate with persistent `nginx.conf` path (legacy container removed on user request) |
| Contents | PR #54 local DNS zones (backend/CoreDNS `localzones`/admin API/UI `#!/dns/localzones`, backup/validation), Dependabot #52 (Maven Wrapper 3.4.0/Maven 3.10.3, xz 1.13) and #53 (brotli 1.2.7); Go 109/109, JUnit 3016 icapserver + 86 certificate-validator, Vitest 608/608 in 48 files; content checks UI/JAR 4.6.9 + local-zone markers, CI coredns 5/5, release-assets 6/6, squid 7/7, quic 6/6 |
| VM106 live | **245/245 PASS, 0 FAIL + 15/15 read-only final check** (`/var/lib/eblocker-vm/evidence/4.6.9/vm106-final/REPORT.md`): 6 upgrades (four app packages `4.6.9.20261230072516`, CoreDNS `0.9-10`, lists `3.1.0~daily+20261230072917`), 0 new installs/removals; 2 reboots (upgrade 25.8 s, persistence 24.2 s); 0 failed units, 10 core services `NRestarts=0`, Squid `wait-for-certvalidator` status=0, CoreDNS live binary = release `626a69ee…8929` with `localzones` markers, QUIC UDP 3140, no sshd; regression 191/191 (DNS/filter 4/4, UI 118/118 incl. E2E 22/22, network 52/52 incl. Squid/TLS/Brotli 26/26, QUIC Missing-CA 18/18, smoke 6/6) and local DNS zones 54/54 (UI 22/22, E2E 8/8, privacy 3/3, backup/reboot/F2/F3 14/14); baseline 16/18/8/19/14/7, Corefile `0451fb70b0ed87b8f4bf4c4f65ad2b506a4d0393a0280b7e76db84383d59fc9f` exact, only new optional `localDnsZones=[]`; only drift F3 ID renumbering restored |
| Pi / images / context | **No Pi verification** (Pi off/not on site); **no new 4.6.9 VM/RPi image built** (user decision). Latest VM image remains `4.6.4.20261224160745` (765/765 fresh-overlay PASS); latest RPi image remains `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`. `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4 lines (3 VM 4.6.4 + 1 RPi 4.6.8); context folder 4/4 (`SHA256SUMS`) with VM 4.6.4/4.2.0 and RPi 4.6.8/4.2.0, read-only checked and byte-identical before/after; no 4.6.9 image entries |
| Open follow-ups | F2 backup import `includeKeys=true` SSL-context rebind/HTTP-response loss; F3 `UsersBackupProvider`/`importDevices` side effects; CI timing flake `tests/ci/test-squid-boot-race.sh` (Main Verify `52694464896` Attempt 1, rerun success); transient CoreDNS Go test port conflict `:50234` (rerun PASS); Dependabot #71 low (rescan pending, not dismissed) and #121 medium (`minimatch`, opened 2026-12-30, not dismissed), no open PRs; RPi kernel/base-OS manual; global IPv6 E2E external; Windows-PC test manual; Squid template expansion stays in `icapserver`/`squid_reconfigure`; RPi hardware boot deferred (B8); QUIC tunnel/WebTransport limits documented; npm 3 moderate dev advisories; trademark/legal review operator point |

## 4.6.8 release verification (historical; no 4.6.8 VM image built; current VM image remains 4.6.4)

| Item | 4.6.8 status |
| --- | --- |
| Release | `v4.6.8`, annotated tag object `038d8a593943d21390bcff25b053cde9c670aceb` → merge commit `6fa2bc9f2ce6449804311a856a87987f3e57c856`; GitHub Release ID `496842622` (42 assets = 41 `.deb` + `SHA256SUMS`, total 247,549,044 B, latest, `draft=false`, `prerelease=false`, published 2026-12-25T02:26:13Z); Release notes set (`eBlockerOS 4.6.8 – Shedowe Edition`, Full Changelog `v4.6.7...v4.6.8`, link `v4.6.8`, 3,618 B); `Release packages` run `51707922564` `completed/success` (02:15:54Z–02:26:18Z, Attempt 1) |
| Packages / APT | app/UI/baseconfig/certificate-validator `4.6.8.20261225021754`; lists `3.1.0~daily+20261225022134`; CoreDNS `0.9-9` (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3, rebuilt same version); Squid/-common `7.8-1+eblocker4` (unchanged); network-tools `2.4.5`; 29 backports versions-equal to 4.6.7/4.6.6 and byte-identical to 4.6.4. Canonical `/var/lib/eblocker-vm/final-release-4.6.8/` 41/41 OK, `SHA256SUMS` 4,684 B SHA-256 `9a77a219c8e3a6b96320faf65503f7308e4177fb22c3069ec1726df645d4b6c9`. APT sync: 41/41 byte-identical between release/canonical/source/pool, 24 stanzas per arch, **502 checks OK**, 0 old entries, `gpgv`/TLS/simulation PASS (LAN CA and ZeroSSL HTTP 200 `verify=0`, simulation 234 newly installed); sync state `tag=v4.6.8`, `requested_release=v4.6.8` after explicit attempt 3 (attempt 1 CDN timeout, cron completed v4.6.8) |
| Contents since 4.6.7 | PR #49 Controlbar URL display (`9f06212c`; `eeaff768`, `f9c39dcb`, `d0cbb250`): blocked URLs readable/decoded/structured, nested `ddforward` up to 2 levels, values >120 chars shortened with full masked `title`, sensitive names/JWT/long tokens/path tokens/credentials/fragments masked as `••••` before rendering, no raw tokens in DOM/title/aria, no new i18n keys; UI 597 tests/47 files, typecheck, five SPAs, browser evidence. PR #50 Squid `missing_content_type` ACL fix (`631fb156`; `db53299c`): unquoted `rep_mime_type ^$` instead of quoted path trap; no-Content-Type responses blocked on Squid RESPMOD fallback, `STANDARD`/`STRICT` dynamic gate, `OFF` HTML-only; Maven 2964 icapserver (7 skipped) + 86 certvalidator. 4.6.7 PR #47 download gate + PR #48 Controlbar details, 4.6.6 PR #46 WebSocket/WebTransport handshake, 4.6.5 PR #42–#45/#39/#40 and older contents retained |
| VM106 live | **42/42 PASS, 0 FAIL** (`/var/lib/eblocker-vm/evidence/4.6.8/vm106-final/REPORT.md`): 5 upgrades (four app packages + lists; Squid/CoreDNS/network-tools/backports unchanged, no Debian security side effects), 2 explicit reboots 23.7 s/24.2 s, Squid `NRestarts=0`, 0 failed units, 0 boot-race lines; Squid ACL fix **31/31** in final verification (dedicated fix run **32/32** on 28 requests, 4.6.7 FAIL closed); Controlbar URL display **49/49**; archive **57/57**; QUIC download **12/12**; QUIC live **14/14**; QUIC smoke **6/6**; Missing-CA **18/18**; E2E **20/1/0**; badge 6.34:1, branding/help 14/14, dark 14/14, status filter 19/19, nav 42/42, GitHub-CORS 20/20 + browser 56/56, PR #492 16/16 + 12/12, HTTPS Shield 4/4, 4.4.1 fixes 5/5, ZIP 9/9, Twitch 4/4, filter smoke 52/52 + C516 10/10, Secure DNS 8/8, hostname DoT/DoH 8/8, Backup v7, APT host+guest, API smoke 22/22; baseline 15/17/8/19/14/7, cleanup `OFF/false/OFF`. Live CoreDNS remains 4.6.4 0.9-9 binary `a42f3e5a…` because APT did not reinstall the same version; 4.6.8 0.9-9 package rebuilt (`08c4d60b…`) with same version/modules |
| Pi 4 live | **304/304 PASS, 0 FAIL** (83/83 system/baseline + 221/221 feature) + E2E **20/1/0** (`/var/lib/eblocker-vm/evidence/4.6.8/rpi-final/REPORT.md`): 5 upgrades (four app packages + lists), 2 planned reboots with Squid autostart `NRestarts=0`, 0 failed units; Controlbar live **35/35**; Squid ACL fix **32/32** (VM106 reference markers/checks on Pi); badge **6.34:1** light+dark (page badges 5.04:1/6.99:1); Splash/Message-Center 4.6.8; Dark 14/14; Statusfilter 19/19; Nav 42/42; CoreDNS 14/14, Secure DNS 6/6, port 853/ICAP 6/6, filter 17/17, Backup v7 9/9, APT 6/6, PR #492 17/17, GitHub-CORS curl 8/8 + browser 6/6 (42 initial + 14 dynamic chunks); baseline **13/15/8/14/19/7** incl. real device Shedowe-WLP/User 169, hash before==after `80906abc22daf0028129fd0786c122e887147e640ded366d7e69f4fc29aa5e73`, kernel `6.18.70-v8+` and root 235G unchanged; two initial FAILs were test script bugs (APT-history extraction, Squid parse RC file) corrected without weakening; old-boot transitional ACL errors during APT upgrade stopped after new config 03:46:23, both reboots/final 0 ACL errors |
| RPi 4.6.8 image | `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`, 1,070,427,660 B (1,020.8 MiB; raw 7,054,819,328 B / 6,728.0 MiB, raw SHA-256 `d90dd032c4cfee2c0c7428cc5922a6644ef9c109d5b827b3c4de19a64e2c4a5c`), SHA-256 `2920f1a6c1965dd543aa23f4917a21be8a992b32767fcc4d4c79f74bf5463090`; offline/chroot **556 OK, 0 FAIL** (second run after 4 script expectation fixes: intro punctuation, current `HttpsShieldArchiveScanner`; no weakening); standard kernel `6.12.25+rpt-rpi-v8`/`-2712` (`EBLOCKER_RPI_APT_UPGRADE=none`), auto-expand installed/enabled and loop test `ALL CHECKS PASSED`, built with unchanged repo script `tools/rpi/build-rpi-image.sh` (`f8ed69f2…03ff8`), no hardware boot. `rpi/SHA256SUMS` 7/7 OK (4.6.8 + 4.6.4 + 4.6.3 + 4.6.2 + 4.6.0 + 4.5.2 + 4.2.0). Evidence `/var/lib/eblocker-vm/evidence/4.6.8/rpi-image-final/REPORT.md` |
| VM image / retention / context | **No 4.6.8 VM image built** (user instruction "Bitte erstmal kein VM image build"; deferred). `images/SHA256SUMS` unchanged 12/12 (4.6.4 + 4.6.3 + 4.6.2 + 4.6.0), legacy 4.2.0 VM images retained; `artifacts/SHA256SUMS` = 3 VM 4.6.4 lines + 1 RPi 4.6.8 line; `images/SHA256SUMS` 12/12 OK, `rpi/SHA256SUMS` 7/7 OK. Context folder: VM 4.6.4 qcow2, VM 4.2.0 qcow2, RPi 4.6.8 image, RPi 4.2.0 image and 4-line `SHA256SUMS` 4/4 OK; old RPi 4.6.4 context copy removed; `Corefile`, `eblocker-monorepo/`, `status`, `trufflehog.*` untouched |
| Open follow-ups | 4.6.8 VM image deferred by user (current VM image remains 4.6.4); RPi kernel/base-OS `dist-upgrade` manual (6.12.25 kept; 210 pending upgrades: 19 kernel/Raspi, 0 eBlocker, 1 `ssh`); global IPv6 E2E external; Windows-PC test manual; Dependabot #71 low open (main pins 9.7.3, rescan pending, not dismissed); Squid template expansion stays in `icapserver`/`squid_reconfigure`; RPi hardware boot deferred (B8); QUIC tunnel/WebTransport limits documented; trademark/legal review operator point; Splash-Outro donation link remains |

## Current VM image: 4.6.4.20261224160745 (latest built VM image)

Date: 2026-12-24. This section summarizes the final release `v4.6.4` VM
image build `4.6.4.20261224160745` (main checkout `5cbb403a`, tag `v4.6.4`),
its artifacts, the 4.6.4 changes since the superseded 4.6.3 VM build
`4.6.3.20261224050112`, and the fresh-overlay verification result (**PASS,
765/765 checks, 0 FAIL**, Run 2 canonical; evidence under
`/var/lib/eblocker-vm/evidence/4.6.4/vm-image-final/`). This image remains
current because no 4.6.8, 4.6.9, 4.6.10, 4.6.11, 4.6.12, 4.6.13 or 4.6.14 VM image was built.

## Build and artifacts

| Item | Value |
| --- | --- |
| Main/backend/UI packages | `4.6.4.20261224160745` (icapserver, ui, baseconfig, certificate-validator, `all`) |
| Lists package | `eblocker-lists 3.1.0~daily+20261224161043` (`all`) |
| Native/external packages | `eblocker-coredns 0.9-9` (amd64+arm64 rebuilt by the workflow; CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3), `eblocker-network-tools 2.4.5` (amd64+arm64, byte-identical to 4.6.3/4.6.2), `eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker3` (amd64+arm64/all) — 41 release `.deb` assets + `SHA256SUMS` (42 GitHub release assets, total 245,944,280 B; `SHA256SUMS` 4,684 B SHA-256 `ce57a8f2cb4e7087c08e0aa45e04b3de7439c78bf60d254c4df5a01b51b7811f`, 41/41 OK) |
| Security backports | 29 Debian Bookworm packages: Unbound `1.26.3-0+deb12u0.eblocker1`, Tor `0.4.9.18-1+deb12u0.eblocker1`, OpenSSH `1:10.6p2-1+deb12u0.eblocker1` (VM image contains client/common only; sshd removed); versions equal to 4.6.3/4.6.2, 29/29 byte-identical to 4.6.3, 24/29 byte-identical to 4.6.2 |
| Git checkout | `main` at `5cbb403aab61b44d3ce02fd26c7995643e10e49e` (`Merge branch 'release/4.6.4' into main`); annotated release tag `v4.6.4` (tag object `c1badf71a7c58129cc1c4e9b16db003fd16e8d04`) on `5cbb403a` |
| Release build note | GitHub Actions `Release packages` run `51621167443` (`completed/success`, 2026-12-24T16:06:07Z–16:18:45Z) built and published release `v4.6.4` (GitHub Release ID `496343035`, latest, `draft=false`, `prerelease=false`, published 2026-12-24T16:18:40Z; release notes set; 42 assets). Prep/local verification: **2998** Java tests (2917 icapserver incl. 7 skipped + 81 certificate-validator; 0 failures, 0 errors), UI **578** tests in **46** files, typecheck, all five SPAs, CI helper tests (release assets 6/6, CoreDNS 4/4/5/5, Squid 6/6, QUIC unit 5/5, summarize 8/8, unittest 8/8), APT tests, Go tests, RPi auto-expand loop test (`/var/lib/eblocker-vm/evidence/4.6.4/prep/REPORT.md`) |
| APT repository | Signed multiarch repository `https://10.0.17.138/eblocker`: `binary-amd64` and `binary-arm64` with 24 stanzas each (7 `all` + 17 arch-specific; 41 unique pool `.deb` files), app `4.6.4.20261224160745`, lists `3.1.0~daily+20261224161043`, CoreDNS `0.9-9`, network-tools `2.4.5`, Squid/-common `7.8-1+eblocker3`, 29 backports; 41/41 byte-identical to `final-release-4.6.4`, **553 checks OK**, 0 old 4.6.3 entries, `gpgv` key `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA and ZeroSSL HTTP 200 `verify=0`, sync 2026-12-24T16:19:43Z–16:20:08Z (attempt 1, no retries) |
| VM image (qcow2) | `eblocker-vm-4.6.4.20261224160745-amd64.qcow2`, 1,427,724,800 B (1.33 GiB), SHA-256 `dcb7f34840c473af71e6c76edaf6790dea7429700f94cd58c4d5df4234a065aa` |
| VM image (VDI) | `eblocker-vm-4.6.4.20261224160745-amd64.vdi`, 3,405,812,224 B (3.17 GiB), SHA-256 `d92069b64280f1693f8942557b7defe74163ec4febade622561b2dc2784efc00` |
| VM image (VMDK) | `eblocker-vm-4.6.4.20261224160745-amd64.vmdk`, 1,391,690,240 B (1.30 GiB), SHA-256 `ec8e9087167c549edba864ca5a07c6ffb0d6c7685e3a31d5b0adfa26dc2e54d1` |
| RPi images | maintained separately (see [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md)); current `eblocker-rpi-4.6.4.20261224160745-arm64.img.xz` 1,067,259,988 B (raw 7,054,819,328 B, raw SHA-256 `ff822708…790d`) SHA-256 `b025528d…6617`, offline/chroot **500 OK/0 FAIL**, auto-expand loop test PASS, Pi 4 live **258/258** + E2E 20/1/0 (9 upgrades, 2 reboots, badge 6.34:1, QUIC Path-Watcher active/UDP 3140, baseline 13/15/8/14/19/7 incl. real device Shedowe-WLP/User 169, hash before==after `80906abc…a5e73`, kernel `6.18.70-v8+`/root 235G unchanged); RPi 4.6.4 + 4.6.3 + 4.6.2 + 4.6.0 + 4.5.2 + 4.2.0 retained (`rpi/SHA256SUMS` 6 lines, 6/6 OK); no hardware boot of the 4.6.4 image file |

Artifact checks: `sha256sum -c SHA256SUMS` and `qemu-img check` pass for all
three VM formats; 9 GiB virtual disk (`9,663,676,416` bytes), standalone
images with no backing file. Artifacts are in `/var/lib/eblocker-vm/images/`;
`/var/lib/eblocker-vm/images/SHA256SUMS` has **12 entries** (3 new 4.6.4 +
3 retained 4.6.3 + 3 retained 4.6.2 + 3 retained 4.6.0), `sha256sum -c` 12/12
OK; legacy 4.2.0 VM images (`f086640f…`, `7487aa9d…`, `d8c13c84…`) are
retained in the product directory (not in `images/SHA256SUMS`).
`artifacts/README.md` and `artifacts/SHA256SUMS` list the current release
artifacts (4 lines: VM qcow2/vdi/vmdk + RPi 4.6.4). The superseded VM build
`4.6.3.20261224050112` (qcow2 `6e0bcbd7…`, VDI `166e5882…`, VMDK
`70a306f9…`), `4.6.2.20261223222240` (qcow2 `d3544087…`, VDI `14078abf…`,
VMDK `888abdf9…`) and `4.6.0.20261223171545` (qcow2 `c2f150b2…`, VDI
`83ac84b7…`, VMDK `fb38ff3e…`) are retained (not deleted; hashes in
`artifacts/README.md`); the older 4.5.2 VM images were removed after the 4.6.0
build. The context folder was updated for the final release: it holds the new
final 4.6.4 qcow2, the retained legacy 4.2.0 qcow2, the 4.6.4 RPi image, the
retained 4.2.0 RPi image and a matching 4-line `SHA256SUMS` (`sha256sum -c`
4/4 OK); the superseded context copies of the 4.6.3 qcow2 and RPi 4.6.3 image
were removed (`Corefile`, `eblocker-monorepo/`, `status` and
`trufflehog.*` untouched). Product images were read-only verified and not
modified by the docs/context task.

Proxmox VM 106 (`10.0.17.90`) was updated and verified separately and passed
**43/43 checks PASS, 0 FAIL** (9 upgrades = eight eBlocker packages + Debian
Security `libc-ares2`; explicit reboot 25.3 s, 0 failed units, 0 boot-race
lines, QUIC Missing-CA/PathChanged **18/18**, badge 6.34:1, branding/help
14/14, status filter 19/19, dark mode 14/14, GitHub-CORS 20/20 + browser
56/56, PR #492 16/16 + 12/12, regressions, cleanup `OFF/false/OFF`, baseline
15 devices/17 users/8 profiles/19 blockers/14 filterlists/7 patterns;
evidence `/var/lib/eblocker-vm/evidence/4.6.4/vm106-final/REPORT.md`). Pi 4
live checks passed **258/258** + E2E 20/1/0
(`/var/lib/eblocker-vm/evidence/4.6.4/rpi-final/REPORT.md`); RPi image
offline/chroot **500 OK/0 FAIL**
(`/var/lib/eblocker-vm/evidence/4.6.4/rpi-image-final/REPORT.md`).

Verification evidence:

- Fresh overlay (PASS, final build `4.6.4.20261224160745`, Run 2):
  `/var/lib/eblocker-vm/evidence/4.6.4/vm-image-final/REPORT.md`
- Build logs, serial logs, exit codes, unchanged-script proof and
  `SHA256SUMS` merge:
  `/var/lib/eblocker-vm/evidence/4.6.4/vm-image-final/build/vm-build.log`,
  `vm-build-serial.log`, `vm-build.exit-code`,
  `build-vm-image.sh.repo-unchanged`, `post-build-SHA256SUMS.txt`,
  `pre-/post-build-images-sha256.txt`
- APT/GitHub release evidence:
  `/var/lib/eblocker-vm/evidence/4.6.4/release-apt/REPORT.md`,
  `sync.log`, `state-check.txt`, `apt-checks.txt`, `package-table.md`
- Separate VM 106 / Pi / RPi-image evidence:
  `/var/lib/eblocker-vm/evidence/4.6.4/vm106-final/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.6.4/rpi-final/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.6.4/rpi-image-final/REPORT.md`
- Prep / legacy-deps / hardening:
  `/var/lib/eblocker-vm/evidence/4.6.4/prep/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.6.4/legacy-deps/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.6.4/hardening/REPORT.md`
- Docs/artifact/context finalization:
  `/var/lib/eblocker-vm/evidence/4.6.4/docs-final/REPORT.md`

## Changes included since the superseded 4.6.3 VM build `4.6.3.20261224050112`

* **PR #38 build hardening and first-start races (`9010a32d`/`bb6b0dfe`,
  merged `01ed8610`):** VM script SSH/cloud-init timeouts,
  `ServerAlive*`, `dist-upgrade`, `TMPDIR` handling, build-only Squid
  `policy-rc.d`, CA-conditioned QUIC verification; `eblocker-quic-proxy.path`
  with `PathChanged` and `ConditionPathExists`; Squid `--no-start`/postinst
  keystore guard/placeholder `http_port 3128`; RPi OpenSSH-10.6 `grep -qix`
  and QUIC path-unit checks/enable. Tests/docs: `QuicProxyPackagingTest`,
  `test-squid-boot-race.sh` 6/6, `test-quic-proxy-unit.sh` 5/5,
  workflows, `docs/VM_IMAGE.md`, `docs/RASPBERRY_PI_IMAGE.md`,
  `docs/GITHUB_ACTIONS.md`, `tests/README.md`.
* **PR #37 legacy cleanup (`b611b1f7`):** RestExpress/Ruby archived in
  `docs/LEGACY.md`, Dependabot excludes, Guava 33.8.0-jre in
  `eblocker-lists`, go-redis 9.7.3 in `environment-simulator`, unused
  Cling/commons-lang entries removed from `eblocker-parent`/`eblocker-top`,
  PRs #29–#31 closed, 27 legacy alerts dismissed `not_used`; five of the six
  active fixed alerts auto-closed as `fixed` after merge and one low alert
  (#71 environment-simulator go-redis) remains open pending GitHub rescan
  while `main` already pins 9.7.3 (not dismissed). Dependabot PRs #39/#40
  remain open and are not part of 4.6.4.
* **Package bumps and dependency updates:** CoreDNS `0.9-9` (go-redis 9.6.3;
  CoreDNS 1.15.0/Go 1.27.5) and Squid/-common `7.8-1+eblocker3` replace
  `0.9-8`/`7.8-1+eblocker2`; dependency PRs #15–#23/#25/#27/#28/#34/#35
  (CoreDNS 1.14.7 in `eblocker-dyndns`, gRPC 1.83.2, x/net 0.58.0/x/crypto
  0.55.0, go-redis 9.6.3, Ant 1.10.11, JUnit 4.13.1, Jackson 2.22.3, Guava
  33.7.2-jre, klauspost/compress 1.21.0, Netty 4.1.137.Final across all four
  `netty-icap` modules).
* **Version, release notes, splash and message center:** POMs/UI/lists
  metadata bumped to `4.6.4`; DE/EN splash, release-notes link/menu label
  and controlbar message-center release/patch messages target eBlockerOS
  4.6.4 with the three highlights (PR #38 build hardening/start races,
  CoreDNS 0.9-9/Squid 7.8-1+eblocker3/dependency updates, PR #37 legacy
  cleanup/retained 4.6.3/4.6.2/4.6.1 contents) and link `v4.6.4`; no old
  4.6.3/4.6.2/4.6.1 titles/links.
* **Included from 4.6.3/4.6.2/4.6.1/4.6.0 (unchanged):** toolbar badge
  contrast **6.34:1**, RPi first-boot root auto-expand (RPi only),
  Shedowe Edition branding/disclaimer, rewritten About/Legal pages without
  donation links, sidebar donation CTA removed, integrated offline help
  (4 categories/15 topics); Squid `certvalidator` requires/after/wait-helper
  and restart-on-failure; PR #492 content lists/element-hiding/picker,
  GitHub-CORS dynamic-import fix, Debian 12 security backports (Unbound
  1.26.3, Tor 0.4.9.18, OpenSSH 10.6p2), Squid 7.8 FTP deny; retained
  4.5.x/4.4.x features (status filter, dark mode across all five SPAs,
  GitHub-CORS first-party fix, VirusTotal key UI, Squid IPv6 `macssl` ACL
  fix, QUIC/HTTP3-MITM, ZIP/VirusTotal/Twitch).
* **Package byte notes:** app/lists/Squid/CoreDNS are new builds; 29/29
  backports byte-identical to 4.6.3 (24/29 to 4.6.2); network-tools 2.4.5
  byte-identical to 4.6.3/4.6.2. Canonical 4.6.4 icapserver JAR
  `eblocker-icapserver_4.6.4.20261224160745_all.jar` **2,882,297 B** SHA-256
  `b7ccd049931fff95292cfb50ab17bfdc0c7aeac8205234d5e46ce7abfc254dd0`
  (`Implementation-Version: 4.6.4`, `Build-Jdk-Spec: 21`);
  `eblocker-crypto-2.9.8.jar` 71,674 B SHA-256
  `b5effd96394ca66d265b5a9fe6209478924b6e4f91087a035fc2394f8d30a0f9`.

## Fresh overlay verification (PASS, final build `4.6.4.20261224160745`, Run 2)

Evidence: `/var/lib/eblocker-vm/evidence/4.6.4/vm-image-final/REPORT.md`
(disposable overlay `vm464pre2-20261224`, 4096 MiB RAM, 2 vCPU, QEMU
user-mode networking, base port 26600, MAC `52:54:00:eb:d9:65`, test device
`device:52550a000232` / `10.0.2.50` / `52:55:0a:00:02:32`; base image
read-only with SHA-256
`bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`
unchanged; overlay/VM stopped and purged afterwards; VM 106, Pi 4 and RPi
image were verified in separate runs). The build used the **unchanged
repository script** `tools/vm/build-vm-image.sh` (no temporary copy/patch;
`build/build-vm-image.sh.repo-unchanged`); after the build the 9 retained
`images/SHA256SUMS` lines were restored and the 3 new 4.6.4 lines appended
(12/12 OK; script untouched).

| Area | Result |
| --- | --- |
| First boot / packages / runtime | **21/21** first-boot checks pre-reboot (boot ID `5bf51cac-6eef-485e-b54c-4920767e1b8d`) and **20/20** post-reboot (`--allow-ssl-enabled`, boot ID `2920f4ea-d5d7-4552-8db9-554862ac101b`); guest-state baseline **140/140** pre, **143/143** post, **143/143** final; systemd `running`, **0 failed units**; **408** installed packages; app/UI/baseconfig/certificate-validator `4.6.4.20261224160745`, `eblocker-lists 3.1.0~daily+20261224161043`, CoreDNS `0.9-9` (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3), Unbound `1.26.3-0+deb12u0.eblocker1`, Tor `0.4.9.18-1+deb12u0.eblocker1`, Squid/Squid-common `7.8-1+eblocker3`, network-tools `2.4.5`, OpenSSH client/common `1:10.6p2-1+deb12u0.eblocker1`; **no `sshd`**, no `/etc/ssh`, root locked, no cloud-init/netplan/build user, 0 authorized_keys; `/etc/issue` `eBlocker OS 4.6.4.20261224160745`; kernel `6.1.0-59-cloud-amd64`; `unbound-resolvconf` masked/inactive (`RESOLVCONF=false`); APT source `https://10.0.17.138/eblocker`; only `eblocker-crypto-2.9.8.jar` (71,674 B); QUIC pre-SSL inactive/condition-skipped with no UDP listener/`missingCa=0`, automatic start 0.32 s after `ssl-enable`; post/final UDP `:3140`, `squid_boot_race=0`, `squid_zero_acl_warn=0`; SSL key inventory pre 3 files, post=final 8 files (SHA `2ab44077…ad2a`) |
| Hardening (QUIC/Squid) | **15/15** pre, **17/17** post, **17/17** final: pre-SSL `ConditionPathExists` skip, `eblocker-quic-proxy.path` enabled/active, automatic start after `ssl-enable` (0.32 s, no manual restart), Squid postinst guard/placeholder config/no `_dh_action`, Squid unit requirements/wait helper, `squid -k parse` RC 0, active `acl ipv4clients src ipv4`/no active `0.0.0.0/0`, `NRestarts=0` post/final |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, eblocker-quic-proxy, eblocker-quic-proxy.path, eblocker-lists-version, qemu-guest-agent, networking, arpread, arpwrite, tor@eblocker active; listeners 3000/3443, 8080/3128/3130/3132, 5300, 127.0.0.1:5354/5355 (Unbound), 127.0.0.1:3129 (TLS forwarder), UDP `*:3140` (QUIC proxy), 127.0.0.1:7443, 6379; `NRestarts=0`/`ExecMainStatus=0` for icapserver, Squid, Certvalidator, CoreDNS, Unbound, TLS forwarder, QUIC proxy; 0 OOM; Java `-Xmx2000m`; Squid 7.8 `squid -k parse` RC 0, active `acl ipv4clients src ipv4`, `ssl_bump splice macsslport ipv4clients`, `https_port 3132 name=macssl` |
| Lists / APT | Redis `lists-version=20261224161043` = package timestamp; UI shows app `4.6.4`, lists version `2026-12-24-16-10-43`, `No updates available`; `apt-get update` exit 0 pre/post, checked package policies `Installed == Candidate`, `dist-upgrade` 0 `Inst`; host APT repo `gpgv` OK, 24 stanzas/arch (41 unique pool `.deb`), 41/41 byte-identical to release, LAN-CA + ZeroSSL HTTP 200 `verify=0` |
| 4.6.4 UI / features (pre/post) | **Branding/About/Legal/HelpCenter 14/14** pre+post (Shedowe Edition, 6 core features, no `about-1.png`/`volunteer_activism`, About/Legal/Sidebar/HelpCenter donation-free EN/DE, 4 categories/15 topics, search/empty state, no iframe/external docs); **toolbar badge contrast 2/2** pre+post (6.34:1 light+dark, screenshots); **Splash/Message-Center 4.6.4 PASS** pre+post (`eBlockerOS Release 4.6.4`, 3 highlights, link `v4.6.4`, no old titles/links); **navigation 42/42** pre+post; Update UI post (`4.6.4`, lists `2026-12-24-16-10-43`, `No updates available`, API `projectVersion=4.6.4`, `updatesAvailable=false`, `updateablePackages=[]`, `listsPacketVersion=20261224161043`); UI 61/61 pre, 63/63 post; 21 screenshots; no console/HTTP errors |
| System / API / Shield defaults | **System suite 47/47** pre and post (API smoke **23/23**, HTTPS Shield defaults **4/4** `OFF/false/OFF`, VirusTotal key API **11/11** `configured=false`/`source=NONE`, APT **5/5**, CoreDNS **4/4** normal resolution + canary `use-application-dns.net` + provider canary `dns.google`); `ERR_ICAP_FAILURE` 7,712 B SHA `bee969c3…54b8` and `arp_read` 18,792 B SHA `eb305432…6866` unchanged; `unbound-checkconf` OK; Tor 0.4.9.18 active |
| Real reboot / persistence | QGA reboot old boot ID `5bf51cac…1b8d` → **`2920f4ea-d5d7-4552-8db9-554862ac101b`**, QGA/systemd `running` after 9.7 s, HTTP+HTTPS `/settings/` 200 after 30.7 s / 34.0 s; post-reboot firstboot **20/20**; packages/lists/services/listeners unchanged; post=final guest baseline **143/143**; Squid/QUIC/CoreDNS/Certvalidator/Unbound/TLS `NRestarts=0`; UDP `:3140`; 0 failed units/OOM; SSL key inventory post=final identical (8 files, SHA `2ab44077…ad2a`) |
| Final cleanup / evidence | Run-2 overlay `vm464pre2-20261224` and Run-1 overlay `vm464fin-20261224` purged, ports 22430/26500–26502/26600–26602 free, host `eblocker.box` entry removed (byte-identical `/etc/hosts`), no QEMU/Loop/Device-Mapper leftovers, temp dirs removed; build/verify scripts archived under evidence `scripts/`; 4.6.4 image SHA before/after boot identical; 4.6.3/4.6.2/4.6.0/4.2.0 VM images, base image and RPi images unchanged; `images/SHA256SUMS` 12/12 OK, RPi `SHA256SUMS` 6/6 OK; secret scan (252 files) 0 hits, 0 forbidden key/capture files; evidence `/var/lib/eblocker-vm/evidence/4.6.4/vm-image-final/` |

Notes/limits for this run:

- **Run 1 Squid first-boot timing (transparently archived, no product
  defect):** on the first cold boot of Run 1, `wait-for-certvalidator`
  waited 60 s and timed out because Certvalidator Java first initialized
  slowly (~67 s to first config line, 7443 bound ~68 s after process start);
  systemd restarted Squid via `Restart=on-failure` after 5 s (`NRestarts=1`,
  active/running, 0 failed units), and after reboot `NRestarts=0`. In Run 2
  (canonical) Squid was clean (`NRestarts=0`) from cold boot. Run-1 evidence
  is archived under `backup/run1-vm464fin-20261224/`. Residual risk: very
  slow/overloaded hosts may exceed 60 s and cause one self-healing Squid
  restart; this is not a fresh-install deadlock.
- **Run-1 baseline check fix (harness only):** pre-SSL `keys/ssl/` contains
  `registration-truststore.jks` (not `eblocker.cert`/`.key`); the corrected
  check requires only the CA cert/key to be absent
  (`json/hardening-pre.json` 15/15; Run-2 pre baseline 140/140).
- **QUIC Path-Unit journal:** no separate "Triggering..." line is logged for
  the PathChanged trigger (`j_trigger=0`); proof is via
  `Triggers=eblocker-quic-proxy.service`, `enabled/active`, pre-SSL skip,
  start timestamp directly after `ssl-enable`, no manual restart,
  `NRestarts=0` and UDP `:3140`. Path SubState is `waiting` pre and `running`
  after trigger; the check requires `enabled/active`.
- **SHA256SUMS merge:** the repo script rewrites `images/SHA256SUMS` with
  only the 3 new lines; 9 retained lines were restored from
  `build/pre-images-SHA256SUMS.txt` and the 3 new 4.6.4 lines appended
  (`build/post-build-SHA256SUMS.txt`, 12 lines, 12/12 OK). Repo script
  unchanged.
- **RPi auto-expand is RPi-specific:** the VM image does not contain
  `eblocker-expand-root`; that mechanism is verified on the separate 4.6.4
  RPi image (500 OK/0 FAIL, loop test PASS) and Pi 4 live (258/258). No
  hardware boot of the 4.6.4 RPi image file.
- **Verification scope:** this VM-image task verified build, artifacts,
  fresh boot, versions, services, hardening (QUIC/Squid), UI 4.6.4
  markers/About/Legal/Help/badge/Splash/Message Center, navigation, Update
  UI, system suite, real reboot/persistence and cleanup. The full 4.6.0
  feature matrix (HTTPS-Shield live requests, QUIC/HTTP3 live, Backup v7,
  Secure DNS, PR-#492 picker live, E2E) is covered by the VM106 4.6.4 live
  evidence (`/var/lib/eblocker-vm/evidence/4.6.4/vm106-final/REPORT.md`) and
  statically in the RPi offline image; it was not repeated in this fresh VM
  overlay run.
- **No secrets:** synthetic VirusTotal test key only in process/Redis and
  deleted afterwards, never logged/saved; no root passwords/keys in
  evidence; secret scan clean; no packet captures.
- **Retention:** 4.6.3/4.6.2/4.6.0/4.2.0 VM images, base image and RPi
  images were not deleted/overwritten; 4.6.4 VM images newly added. Context
  folder updated to 4.6.4 VM qcow2 + RPi 4.6.4 + legacy 4.2.0 VM/RPi copies
  with a 4-line `SHA256SUMS` (4/4 OK); superseded 4.6.3 context copies
  removed.

# Historical: eBlocker VM Build Verification (`4.6.3.20261224050112`)

Date: 2026-12-24. This document summarizes the final release `v4.6.3` VM
image build `4.6.3.20261224050112` (main checkout `1631feed`, tag `v4.6.3`),
its artifacts, the 4.6.3 changes since the superseded 4.6.2 VM build
`4.6.2.20261223222240`, and the fresh-overlay verification result (**PASS,
694/694 checks, 0 FAIL**, evidence under
`/var/lib/eblocker-vm/evidence/4.6.3/vm-image-final/`).

## Build and artifacts

| Item | Value |
| --- | --- |
| Main/backend/UI packages | `4.6.3.20261224050112` (icapserver, ui, baseconfig, certificate-validator, `all`) |
| Lists package | `eblocker-lists 3.1.0~daily+20261224050524` (`all`) |
| Native/external packages | `eblocker-coredns 0.9-8` (amd64+arm64 rebuilt by the workflow; CoreDNS 1.15.0 / Go 1.27.5), `eblocker-network-tools 2.4.5` (amd64+arm64, byte-identical to 4.6.2), `eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker2` (amd64+arm64/all, rebuilt at same version) — 41 release `.deb` assets + `SHA256SUMS` (42 GitHub release assets, total 245,848,876 B; `SHA256SUMS` 4,684 B SHA-256 `72e35abccce1a7a082269f872460d8a2249ca33feaeaf6601a1888e5ebfb8efa`, 41/41 OK) |
| Security backports | 29 Debian Bookworm packages: Unbound `1.26.3-0+deb12u0.eblocker1`, Tor `0.4.9.18-1+deb12u0.eblocker1`, OpenSSH `1:10.6p2-1+deb12u0.eblocker1` (VM image contains client/common only; sshd removed); 24/29 byte-identical to 4.6.2, 5/29 rebuilt at same version |
| Git checkout | `main` at `1631feed02668114c978ae0c7b1d4a39ec864368` (`Merge branch 'release/4.6.3' into main`); annotated release tag `v4.6.3` (tag object `52c7404f86a3115a9bf8ba8935381ab445b5c740`) on `1631feed` |
| Release build note | GitHub Actions `Release packages` run `51513654821` is `completed/success` through all jobs incl. Publish; transfers build results via short-lived Actions artifacts (7 days) and publishes release `v4.6.3` (GitHub Release ID `495652027`, latest, `draft=false`, published 2026-12-24T05:10:46Z; release notes set). Prep/local verification: **2997** Java tests (2916 icapserver incl. 7 skipped + 81 certificate-validator; 0 failures, 0 errors), UI **578** tests in **46** files, typecheck, all five SPAs, CI helper tests (6/6, 4/4/5/5, 5/5, 8/8, 8/8), APT tests and RPi auto-expand loop test (`/var/lib/eblocker-vm/evidence/4.6.3/prep/REPORT.md`) |
| APT repository | Signed multiarch repository `https://10.0.17.138/eblocker`: `binary-amd64` and `binary-arm64` with 24 stanzas each (7 `all` + 17 arch-specific; 41 unique pool `.deb` files), app `4.6.3.20261224050112`, lists `3.1.0~daily+20261224050524`, CoreDNS `0.9-8` (rebuilt), network-tools `2.4.5`, Squid/-common `7.8-1+eblocker2`, 29 backports; 41/41 byte-identical to `final-release-4.6.3`, **614 checks OK**, 0 old 4.6.2 entries, `gpgv` key `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA and ZeroSSL HTTP 200 `verify=0`, sync 2026-12-24T05:24:53Z–05:25:14Z (attempt 3 after CDN stalls) |
| VM image (qcow2) | `eblocker-vm-4.6.3.20261224050112-amd64.qcow2`, 1,342,570,496 B (1.25 GiB), SHA-256 `6e0bcbd7b771b6b9d3ef418174d81bcdf41272d2c66327633dfe29565c2042bb` |
| VM image (VDI) | `eblocker-vm-4.6.3.20261224050112-amd64.vdi`, 3,145,765,376 B (2.93 GiB), SHA-256 `166e5882f6ac4e339e360ec1ba6d9f45a08ba090b80a2417ef718b7a21cc201b` |
| VM image (VMDK) | `eblocker-vm-4.6.3.20261224050112-amd64.vmdk`, 1,308,200,448 B (1.22 GiB), SHA-256 `70a306f9a46a00cd1e65336b8b37bcdf56fc28754599c9c963ff33aeb88b33e6` |
| RPi images | maintained separately (see [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md)); current `eblocker-rpi-4.6.3.20261224050112-arm64.img.xz` 1,068,421,852 B (raw 7,054,819,328 B, raw SHA-256 `5f9b1fea…1d12`) SHA-256 `f337e58b…d8a3a`, offline/chroot **465 OK/0 FAIL**, auto-expand loop test PASS, Pi 4 live **250/250** (5 upgrades, 2 reboots, badge 6.34:1, baseline 12/14/8/14/19/7, kernel `6.18.70-v8+`/root 235G unchanged); RPi 4.6.3 + 4.6.2 + 4.6.0 + 4.5.2 + 4.2.0 retained (`rpi/SHA256SUMS` 5 lines, 5/5 OK); no hardware boot of the 4.6.3 image file |

Artifact checks: `sha256sum -c SHA256SUMS` and `qemu-img check` pass for all
three VM formats; 9 GiB virtual disk (`9,663,676,416` bytes), standalone
images with no backing file. Artifacts are in `/var/lib/eblocker-vm/images/`;
`/var/lib/eblocker-vm/images/SHA256SUMS` has **9 entries** (3 new 4.6.3 + 3
retained 4.6.2 + 3 retained 4.6.0), `sha256sum -c` 9/9 OK; legacy 4.2.0 VM
images (`f086640f…`, `7487aa9d…`, `d8c13c84…`) are retained in the product
directory (not in `images/SHA256SUMS`). At the time, `artifacts/README.md` and
`artifacts/SHA256SUMS` listed the then-current release artifacts (4 lines: VM
qcow2/vdi/vmdk + RPi 4.6.3); superseded by the 4.6.4 artifacts above. The superseded VM build
`4.6.2.20261223222240` (qcow2 `d3544087…`, VDI `14078abf…`, VMDK
`888abdf9…`) and the `4.6.0.20261223171545` build (qcow2 `c2f150b2…`, VDI
`83ac84b7…`, VMDK `fb38ff3e…`) are retained (not deleted; hashes in
`artifacts/README.md`); the older 4.5.2 VM images were removed after the
4.6.0 build. The context folder was updated for the final release: it holds
the new final 4.6.3 qcow2, the retained legacy 4.2.0 qcow2, the 4.6.3 RPi
image, the retained 4.2.0 RPi image and a matching 4-line `SHA256SUMS`
(`sha256sum -c` 4/4 OK); the superseded context copies of the 4.5.2 qcow2
and RPi 4.5.2 image were removed (`Corefile`, `eblocker-monorepo/`, `status`
and `trufflehog.*` untouched). Product images were read-only verified and
not modified by the docs/context task.

Proxmox VM 106 (`10.0.17.90`) was updated and verified separately and passed
**41/41 checks PASS, 0 FAIL** (5-package update, explicit reboot 26.2 s, 0
failed units, 0 boot-race lines, badge 6.34:1, branding/help 14/14, status
filter 19/19, dark mode 14/14, GitHub-CORS 20/20 + browser 56/56, PR #492
16/16 + 12/12, regressions, cleanup `OFF/false/OFF`, baseline 15 devices/17
users/8 profiles/19 blockers/14 filterlists/7 patterns; evidence
`/var/lib/eblocker-vm/evidence/4.6.3/vm106-final/REPORT.md`). Pi 4 live
checks passed **250/250** (`/var/lib/eblocker-vm/evidence/4.6.3/rpi-final/REPORT.md`);
RPi image offline/chroot **465 OK/0 FAIL**
(`/var/lib/eblocker-vm/evidence/4.6.3/rpi-image-final/REPORT.md`).

Verification evidence:

- Fresh overlay (PASS, final build `4.6.3.20261224050112`):
  `/var/lib/eblocker-vm/evidence/4.6.3/vm-image-final/REPORT.md`
- Build logs, serial logs, exit codes and temporary-script patch:
  `/var/lib/eblocker-vm/evidence/4.6.3/vm-image-final/build/vm-build.log`,
  `vm-build-serial.log`, `vm-build.exit-code`,
  `vm-build-script-4.6.3-temp.patch`, `vm-build-attempt{1,2}-failed.log`,
  `pre-/post-build-images-SHA256SUMS.txt`
- APT/GitHub release evidence:
  `/var/lib/eblocker-vm/evidence/4.6.3/release-apt/REPORT.md`,
  `sync.log`, `last-sync.json`, `apt-checks.txt`, `package-table.md`,
  `/var/lib/eblocker-vm/evidence/4.6.3/release-actions/gh-run-watch-51513654821.log`
- Separate VM 106 / Pi / RPi-image evidence:
  `/var/lib/eblocker-vm/evidence/4.6.3/vm106-final/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.6.3/rpi-final/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.6.3/rpi-image-final/REPORT.md`
- Docs/artifact/context finalization:
  `/var/lib/eblocker-vm/evidence/4.6.3/docs-final/REPORT.md`

## Changes included since the superseded 4.6.2 VM build `4.6.2.20261223222240`

* **Toolbar edition badge contrast fixed to WCAG AA (commit `05964f2d`,
  merged in `a9f9a392`):** the `Shedowe Edition` toolbar badge now uses
  `var(--eb-accent-hover,#a83c00)` and reaches **6.34:1** contrast
  (previously 3.80:1), in light and dark themes. Regression test
  `eblocker-ui/src-vue/__tests__/settings-badge-contrast.spec.ts`; Vue suite
  46 files / 578 tests. In the image: CSS rule
  `.toolbar-edition-badge{background:var(--eb-accent-hover,#a83c00)…}` in
  `index-DFIFbvrx.css`, `--eb-accent-hover`/`a83c00` in all 5 CSS bundles,
  `6.34:1` markers, old translucent white rule 0×; live Playwright check in
  light+dark: `rgb(255,255,255)` on `rgb(168,60,0)`, 6.34:1, 0 errors.
* **Raspberry Pi root auto-expand on first boot (commit `41110cb3`, merged
  in `30799162`, RPi images only):** new RPi images install/enable
  `eblocker-expand-root` and its unit (oneshot, marker
  `/var/lib/eblocker/expand-root.done`) to grow root partition p2 and ext4
  to the full SD card while keeping MBR/Disk-ID/p1 unchanged; retries on
  error without blocking boot; standard Linux kernel unchanged and no
  `dist-upgrade`. The VM image (Debian cloud base) does not contain or
  expect this RPi-specific mechanism; the 4.6.3 RPi image is verified
  separately (offline/chroot 465 OK/0 FAIL and mounted-image loop test
  `ALL CHECKS PASSED`; no hardware boot).
* **Version, release notes, splash and message center (release commit
  `c755aa0b`):** POMs/UI/lists metadata bumped to `4.6.3`; DE/EN splash,
  release-notes link/menu label and controlbar message-center
  release/patch messages target eBlockerOS 4.6.3 with the three highlights
  (badge contrast 6.34:1, RPi auto-expand/standard kernel, retained 4.6.2
  contents + 4.6.1 fixes) and link `v4.6.3`; no old 4.6.2 titles/links.
* **Included from 4.6.2/4.6.1/4.6.0 (unchanged):** Shedowe Edition branding
  and independence disclaimer, rewritten About/Legal pages without donation
  links, sidebar donation CTA removed, integrated offline help (4
  categories/15 topics); Squid `certvalidator` requires/after/wait-helper
  and restart-on-failure plus CoreDNS `0.9-8`; PR #492 content
  lists/element-hiding/picker, GitHub-CORS dynamic-import fix, Debian 12
  security backports (Unbound 1.26.3, Tor 0.4.9.18, OpenSSH 10.6p2), Squid
  7.8 FTP deny; and retained 4.5.x/4.4.x features (status filter, dark mode
  across all five SPAs, GitHub-CORS first-party fix, VirusTotal key UI,
  Squid IPv6 `macssl` ACL fix, QUIC/HTTP3-MITM, ZIP/VirusTotal/Twitch).
* **Package byte notes:** app/lists are new builds; CoreDNS `0.9-8` and
  Squid/-common `7.8-1+eblocker2` were rebuilt at the same version (new
  hashes/sizes); network-tools `2.4.5` is byte-identical to 4.6.2; 24/29
  backports byte-identical, 5/29 rebuilt at same version. Canonical 4.6.3
  icapserver JAR `eblocker-icapserver_4.6.3.20261224050112_all.jar`
  2,882,298 B SHA-256
  `45e9b6478d7e2c5f5cf6d2d46e57d7c212c3eaff655f6e7f9ef6fa113f131e10`
  (`Implementation-Version: 4.6.3`, `Build-Jdk-Spec: 21`);
  `eblocker-crypto-2.9.8.jar` 71,674 B SHA-256
  `0b35b2bd592ca081db1880c1e482730cc4a47207592bb6886c37cc7c1f8cc462`.

## Fresh overlay verification (PASS, final build `4.6.3.20261224050112`)

Evidence: `/var/lib/eblocker-vm/evidence/4.6.3/vm-image-final/REPORT.md`
(disposable overlay `vm463fin-20261224`, 4096 MiB RAM, 2 vCPU, QEMU
user-mode networking, base port 26500, MAC `52:54:00:eb:d9:63`, test device
`device:52550a000232` / `10.0.2.50` / `52:55:0a:00:02:32`; base image
read-only with SHA-256
`bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`
unchanged; overlay/VM stopped and purged afterwards; VM 106, Pi 4 and RPi
image were verified in separate runs). The build used a temporary external
copy of `tools/vm/build-vm-image.sh` (repo unchanged; attempts 1 and 2
failed in the test harness — transient SSH keepalive drop and host `/tmp`
full during VDI conversion; attempt 3 succeeded with
`TMPDIR=/var/lib/eblocker-vm/tmp/vm463-build-tmp`; patch
`build/vm-build-script-4.6.3-temp.patch`; the temporary copy also carried
the known harness fixes: SSH probes/ServerAliveCountMax=6, cloud-init wait,
dist-upgrade for OpenSSH backports, build-only `policy-rc.d` for
`squid.service`, and no impossible pre-finalization QUIC listener check).

| Area | Result |
| --- | --- |
| First boot / packages / runtime | **21/21** first-boot checks pre-reboot (boot ID `e342f22f-5605-422a-88e2-61ac5f6ca70b`) and **20/20** post-reboot (`--allow-ssl-enabled`, boot ID `d0687b8b-9531-4b8a-9ecb-00b3154ef5db`); guest-state baseline **132/132** pre, **138/138** post, **138/138** final; systemd `running`, **0 failed units**; **408** installed packages; app/UI/baseconfig/certificate-validator `4.6.3.20261224050112`, `eblocker-lists 3.1.0~daily+20261224050524`, CoreDNS `0.9-8`, Unbound `1.26.3-0+deb12u0.eblocker1`, Tor `0.4.9.18-1+deb12u0.eblocker1`, Squid/Squid-common `7.8-1+eblocker2`, network-tools `2.4.5`, OpenSSH client/common `1:10.6p2-1+deb12u0.eblocker1`; **no `sshd`**, no `/etc/ssh`, root locked, no cloud-init/netplan/build user, 0 authorized_keys; `/etc/issue` `eBlocker OS 4.6.3.20261224050112`; kernel `6.1.0-59-cloud-amd64`; `unbound-resolvconf` masked/inactive (`RESOLVCONF=false`); APT source `https://10.0.17.138/eblocker`; only `eblocker-crypto-2.9.8.jar` (71,674 B); QUIC proxy pre-SSL expected missing-CA restarts (62 restarts, 63 Missing-CA journal lines, 0 failed units), after `ssl-enable` + clean restart `NRestarts=0`, UDP `*:3140`, post/final `missingCa=0`; post/final `squid_boot_race=0`, `squid_zero_acl_warn=0`, `squid_essential_down=0` |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, **eblocker-quic-proxy**, eblocker-lists-version, qemu-guest-agent, networking, arpread, arpwrite, tor@eblocker active; listeners 3000/3443, 8080/3128/3130/3132, 5300, 127.0.0.1:5354 (Unbound tcp/udp), 127.0.0.1:3129 (TLS forwarder), UDP `*:3140` (QUIC proxy), 127.0.0.1:7443 (certvalidator), 6379; `NRestarts=0`/`ExecMainStatus=0` for icapserver, Squid, Certvalidator, CoreDNS, Unbound, TLS forwarder and QUIC proxy; 0 kernel/icapserver/journal OOM; Java `-Xmx2000m`/FORK/ExitOnOutOfMemoryError; TLS-forwarder `127.0.0.1:3129` only, `-fingerprint chrome`, `GOMEMLIMIT=128MiB`, `Before=squid`; QUIC unit `After=icapserver`, `User/Group=icapd`, `GOMEMLIMIT=128MiB`, MemoryHigh/Max 192/256 MiB, `ProtectSystem=strict`; Squid 7.8 `squid -k parse` RC 0, active `acl ipv4clients src ipv4`, `ssl_bump splice macsslport ipv4clients`, `https_port 3132 name=macssl` |
| Lists / APT | Redis `lists-version=20261224050524` = package timestamp; UI shows app `4.6.3`, lists version `2026-12-24-05-05-24`, `No updates available`; `apt-get update` exit 0 pre/post, checked package policies `Installed == Candidate`, `dist-upgrade` 0 `Inst`, `squid -k parse` RC 0; host APT repo `gpgv` OK, 24 stanzas/arch (41 unique pool `.deb`), 41/41 byte-identical to release, LAN-CA + ZeroSSL HTTP 200 `verify=0` |
| 4.6.3 UI / features (pre/post) | **Branding/About/Legal/HelpCenter 14/14** pre+post (Shedowe Edition, 6 core features, no `about-1.png`/`volunteer_activism`, About/Legal/Sidebar/HelpCenter donation-free EN/DE, 4 categories/15 topics, search/empty state, no iframe/external docs); **toolbar badge contrast 2/2** pre+post (6.34:1 light+dark, screenshots); **Splash/Message-Center 4.6.3 PASS** pre+post (`eBlockerOS Release 4.6.3`, 3 highlights, link `v4.6.3`, no old titles/links); **navigation 42/42** pre+post; Update UI post (`4.6.3`, lists `2026-12-24-05-05-24`, `No updates available`, API `projectVersion=4.6.3`, `updatesAvailable=false`); 21 screenshots; no console/HTTP errors |
| System / API / Shield defaults | **System suite 46/46** pre and post (API smoke **23/23**, HTTPS Shield defaults **4/4** `OFF/false/OFF`, VirusTotal key API **11/11** with synthetic key never logged, APT **5/5**, CoreDNS **3/3** normal resolution + canary `use-application-dns.net` + provider canary `dns.google`); `unbound-checkconf` OK; Tor 0.4.9.18 active; `ERR_ICAP_FAILURE` 7,712 B SHA `bee969c3…54b8` and `arp_read` 18,792 B SHA `eb305432…6866` unchanged |
| Real reboot / persistence | QGA reboot old boot ID `2cb50789…` → **`d0687b8b-9531-4b8a-9ecb-00b3154ef5db`** (initial pre boot ID `e342f22f…`), QGA/systemd running after 17 s, HTTP/HTTPS `/settings/` 200 after 41.5 s / 27.4 s; post-reboot firstboot **20/20**; packages/lists/services/listeners unchanged; post=final guest baseline **138/138**; `squid_boot_race=0`, `missingCa=0`, 0 failed units/OOM; SSL key inventory post=final identical (8 files, SHA-256 `c81f618e21acca7e20f5394c70abca100fc116d31d7a79d863498ff2d7d9a81d`) |
| Final cleanup / evidence | Overlay `vm463fin-20261224` purged, ports 26500–26502/22430 free, host `eblocker.box` entry removed (byte-identical `/etc/hosts`), no QEMU/Loop/Device-Mapper leftovers, temp dirs removed; build/verify scripts archived under evidence `scripts/`; 4.6.3 image SHA before/after boot identical; 4.6.2/4.6.0/4.2.0 VM images, base image and RPi images unchanged; `images/SHA256SUMS` 9/9 OK, RPi `SHA256SUMS` 5/5 OK; secret scan (184 files) 0 hits, 0 forbidden key/capture files; evidence `/var/lib/eblocker-vm/evidence/4.6.3/vm-image-final/` |

Notes/limits for this run:

- **Build/harness iterations (no product defect):** build attempt 1 failed on
  a transient SSH keepalive drop (`ServerAliveCountMax=2`), attempt 2 on
  host `/tmp` full during VDI conversion; attempt 3 succeeded with
  `ServerAliveCountMax=6` and `TMPDIR` on NVMe (`build/vm-build-attempt{1,2}-failed.log`,
  `build/vm-build-attempt{1,2}-failure-analysis.txt`). The first pre-UI run
  with IP SNI got `400 Invalid SNI`; with a temporary `/etc/hosts` entry
  `127.0.0.1 eblocker.box` and `BASE=https://eblocker.box:26501` all pre/post
  UI runs passed. The reboot test relay under `/run` was restarted after
  reboot (`relay-start.sh`). Repo remained clean (`HEAD=1631feed`).
- **RPi auto-expand is RPi-specific:** the VM image uses the Debian
  cloud base with its own disk/partitioning and does not contain
  `eblocker-expand-root`; that mechanism is verified on the separate 4.6.3
  RPi image and Pi 4 live.
- **Badge contrast fix:** CSS rule in the settings bundle and
  `--eb-accent-hover`/`a83c00` in all 5 bundles, `6.34:1`/`3.80:1` markers,
  regression test in tag `v4.6.3`; live 6.34:1 in light and dark. No
  separate UI test build needed/embedded in the image.
- **Donation-link scope:** About/Legal/Sidebar/HelpCenter are live
  donation-free in EN/DE. Historical shared-locale strings on other
  surfaces (e.g. Splash-Outro) remain (`ui_legacy_donate_urls=50`,
  `ui_sidebar_cta=5` static), documented as outside the 4.6.3 scope.
- **Verification scope:** this VM-image task verified build, artifacts,
  fresh boot, versions, services (Squid/CoreDNS/Certvalidator/Unbound/TLS
  forwarder/QUIC proxy), UI markers/About/Legal/Help/badge/Splash/Message
  Center, navigation, Update UI, system suite, real reboot/persistence and
  cleanup. The full 4.6.0 feature matrix (HTTPS-Shield live requests,
  QUIC/HTTP3 live, Backup v7, Secure DNS, PR-#492 picker live, E2E) is
  covered by the parallel VM106 live evidence
  (`/var/lib/eblocker-vm/evidence/4.6.3/vm106-final/REPORT.md`) and
  statically in the RPi offline image; it was not repeated in this fresh
  VM overlay run.
- **No secrets:** synthetic VirusTotal test key only in process/Redis and
  deleted afterwards, never logged/saved; no root passwords/keys in evidence;
  secret scan clean; no packet captures.
- **Retention:** 4.6.2/4.6.0/4.2.0 VM images, base image and RPi images were
  not deleted/overwritten; 4.6.3 VM images newly added. Context folder
  updated to 4.6.3 VM qcow2 + RPi 4.6.3 + legacy 4.2.0 VM/RPi copies with a
  4-line `SHA256SUMS` (4/4 OK); superseded 4.5.2 context copies removed.

## Historical 4.6.2 verification (build `4.6.2.20261223222240`)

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
4.6.3), VM 106 4.6.2 passed **39/39**. VM 4.6.2 retention is alongside 4.6.0
and legacy 4.2.0; details in
`/var/lib/eblocker-vm/evidence/4.6.2/vm-image-final/REPORT.md`.

## Historical 4.6.0 verification (build `4.6.0.20261223171545`)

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

## Historical 4.5.2 verification (build `4.5.2.20261223155000`)

Historical record of the 4.5.2 release; superseded by the 4.6.4/4.6.3
verification above. The 4.5.2 VM images were removed after the 4.6.0 build; historical
details remain below.

Date: 2026-12-23. This document summarizes the final release `v4.5.2` VM image
build `4.5.2.20261223155000` (main checkout `3c3b2321`, tag `v4.5.2`), its
artifacts, the 4.5.2 changes since the superseded 4.5.1 VM build
`4.5.1.20261223032248`, and the fresh-overlay verification result (**PASS**,
evidence under `/var/lib/eblocker-vm/evidence/4.5.2/vm-image-final/`).

## Build and artifacts

| Item | Value |
| --- | --- |
| Main/backend/UI packages | `4.5.2.20261223155000` (icapserver, ui, baseconfig, certificate-validator, `all`) |
| Lists package | `eblocker-lists 3.1.0~daily+20261223155209` (`all`) |
| Native/external packages | `eblocker-coredns 0.9-7` (amd64+arm64, rebuilt by the workflow), `eblocker-network-tools 2.4.5` (amd64+arm64), `eblocker-squid`/`eblocker-squid-common 7.2-2` — 12 release `.deb` assets + `SHA256SUMS` (13 GitHub release assets, 12 debs 225,777,236 B) |
| New VM dependencies | `unbound 1.17.1-2+deb12u4`, `unbound-anchor 1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1` |
| Git checkout | `main` at `3c3b23214cb3f09c322ad7d4e018f106ee1b6ae9`; annotated release tag `v4.5.2` (tag object `9ffd94a154107c152362dd3e32c1e24af9c60c34`) on `3c3b2321` |
| Release build note | GitHub Actions `Release packages` run `51367523210` **attempt 3** (tag `v4.5.2`) is `completed/success` through all 7 jobs including Publish and Cleanup, using a temporary staging draft release and no Actions artifacts; Verify run `51367523103` on `main` is `completed/success` (0 Actions artifacts in both runs). Attempt 1 failed in lists build (`BufferOverflowException` in `SingleFileFilter`, data-dependent); attempt 2 (`--failed`) reused the already-deleted staging output; full rerun attempt 3 succeeded. Prep/local verification: **2966** Java tests (2885 icapserver incl. 7 skipped + 81 certificate-validator; 0 failures, 0 errors), `HttpsShield*Test` 129/1 skipped, UI **555** tests in **42** files, typecheck, all five SPAs, Go package-build tests and CI helper 8+5+8 (`/var/lib/eblocker-vm/evidence/4.5.2/prep/REPORT.md`) |
| APT repository | Signed multiarch repository `https://10.0.17.138/eblocker`: `binary-amd64` and `binary-arm64` with 9 packages each (`Architectures: amd64 arm64`), app version `4.5.2.20261223155000`, CoreDNS `0.9-7` (rebuilt), network-tools `2.4.5`, lists `20261223155209`; `gpgv` OK (key `28196AD226A85F18512B06D26C9CD2931A932182`), old 4.5.1 app/lists replaced, 12 local/pool files byte-identical to `final-release-4.5.2`, LAN-CA and ZeroSSL endpoints HTTP 200 `verify=0`; sync 2026-12-23T15:57:15Z–15:57:26Z |
| VM image (qcow2) | `eblocker-vm-4.5.2.20261223155000-amd64.qcow2`, 1,350,565,888 B (1.26 GiB), SHA-256 `7180f715f9967061d30e990a91806f07b3eed65823904d05fa8faafcf91ddd3b` |
| VM image (VDI) | `eblocker-vm-4.5.2.20261223155000-amd64.vdi`, 3,149,959,680 B (2.93 GiB), SHA-256 `b1278138c1f15c0397d00e568cad90974737baa7c90c29a39cb8f1b166a9851d` |
| VM image (VMDK) | `eblocker-vm-4.5.2.20261223155000-amd64.vmdk`, 1,316,678,144 B (1.23 GiB), SHA-256 `a7ee6456cc0c3ba1d41375a68b4877f74f8bbe25cad1f03eb54a232f084b9a6b` |
| RPi images | maintained separately (see [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md)); current `eblocker-rpi-4.5.2.20261223155000-arm64.img.xz` 1,056,824,680 B (raw 7,054,819,328 B, raw SHA-256 `4ea16699…60b5`) SHA-256 `0b2db212…1ed982`, offline/chroot **312 OK/0 FAIL**, Pi 4 live **86/86** (5 upgrades, reboot, 0 failed units, 10 core services; status filter + dark mode live; GitHub-CORS partial 42 initial assets vs 49 dynamic chunks blocked; baseline `STANDARD/true/STANDARD`, S26 `sslEnabled=false`, Ugreen sole `sslEnabled=true`; kernel after reboot `6.18.70-v8+`, boot kernel already present; Squid boot transient recovered); RPi 4.5.1 + 4.2.0 retained, 4.5.0 removed (`rpi/SHA256SUMS` 3 lines: 4.5.2 + 4.5.1 + 4.2.0); no RPi image was built or modified in this VM-image task |

Artifact checks: `sha256sum -c SHA256SUMS` and `qemu-img check` pass for all
three VM formats; 9 GiB virtual disk (`9,663,676,416` bytes), standalone
images with no backing file. Artifacts are in `/var/lib/eblocker-vm/images/`;
`artifacts/README.md` and `artifacts/SHA256SUMS` list the current release
artifacts (4 lines: VM qcow2/vdi/vmdk + RPi 4.5.2). The superseded VM build
`4.5.1.20261223032248` (`qcow2`/`vdi`/`vmdk`) was removed after the final
4.5.2 build passed verification; its pre-cleanup listing is preserved in
`/var/lib/eblocker-vm/evidence/4.5.2/vm-image-final/build/pre-images-SHA256SUMS.txt`
and the historical 4.5.1 record below. The previous `4.2.0.20261221103325`
VM artifacts (`qcow2`/`vdi`/`vmdk`) and its context qcow2 copy are retained
(not deleted; hashes in `artifacts/README.md`). The context folder was
updated for the final release: it holds the new final 4.5.2 qcow2, the
retained 4.2.0 qcow2, the 4.5.2 RPi image, the retained 4.2.0 RPi image and
a matching 4-line `SHA256SUMS` (`sha256sum -c` 4/4 OK); the superseded
context copies of the 4.5.1 qcow2 and RPi 4.5.1 image were removed. Product
images were not modified by the context copy: VM 4.5.2 + 4.2.0 remain in
`/var/lib/eblocker-vm/images/`, RPi 4.5.2 + 4.5.1 + 4.2.0 remain in
`/var/lib/eblocker-vm/images/rpi/` (4.5.0 removed).

Proxmox VM 106 (`10.0.17.90`) was updated and verified separately and passed
**47/48 checks PASS, 1 FAIL**: 5-package update, auto-reboot 25.6 s, explicit
reboot 26.1 s, 0 failed units, status filter 19/19, dark mode 14/14, Squid
ACL active/0 warnings, regressions pre+post (HTTPS Shield 4/4/89 requests,
4.4.1 fixes 5/5/36 requests, ZIP 9/9, Twitch 4/4, QUIC 14/14, ICAP/TLS 8/8,
filter 52/52 + C516 10/10, domain format 10/10, CoreDNS 3/3, port 853 3/3,
Secure DNS 8/8, hostname DoT/DoH 8/8, UI nav 42/42, E2E 20/1/0, Backup v7,
APT, API smoke 22/22), cleanup `OFF/false/OFF`, baseline 15 devices/17
users/8 profiles/19 blockers/14 filterlists/7 patterns. The FAIL is the real
GitHub browser test: status-filter/dark-mode and the GitHub-CORS protocol
matrix (11/11) pass, but 42 top-level `githubassets` scripts load while 52
dynamic module chunks remain blocked with 52 CORS errors (asset-host
Referer vs GitHub Origin; fail-closed check rejects it); this is an open
product finding, evidence
`/var/lib/eblocker-vm/evidence/4.5.2/vm106-final/REPORT.md`. Pi 4 live
checks passed **86/86** (`/var/lib/eblocker-vm/evidence/4.5.2/rpi-final/REPORT.md`);
RPi image offline/chroot **312 OK/0 FAIL**
(`/var/lib/eblocker-vm/evidence/4.5.2/rpi-image-final/REPORT.md`).

Verification evidence:

- Fresh overlay (PASS, final build `4.5.2.20261223155000`):
  `/var/lib/eblocker-vm/evidence/4.5.2/vm-image-final/REPORT.md`
- Build logs, serial log, exit code and temporary-script patch:
  `/var/lib/eblocker-vm/evidence/4.5.2/vm-image-final/build/vm-build.log`,
  `vm-build-serial.log`, `vm-build.exit-code`,
  `vm-build-script-4.5.2-temp.patch`, `release-4.5.2-SHA256SUMS.txt`,
  `pre-images-SHA256SUMS.txt`
- APT repository/TLS/artifact checks:
  `/var/lib/eblocker-vm/evidence/4.5.2/vm-image-final/logs/00-pre-build-checks.log`,
  `01-artifacts-check.log`, `43-cleanup-images.log`
- APT sync and GitHub run/release evidence:
  `/var/lib/eblocker-vm/evidence/4.5.2/apt-sync/REPORT.md`,
  `sync.log`, `run-release-51367523210.json`,
  `run-verify-51367523103.json`, `actions-artifacts-check.txt`,
  `release-v4.5.2.json`, `retry-notes.txt`
- Separate VM 106 / Pi / RPi-image evidence:
  `/var/lib/eblocker-vm/evidence/4.5.2/vm106-final/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.5.2/rpi-final/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.5.2/rpi-image-final/REPORT.md`


## Changes included since the superseded 4.5.1 VM build `4.5.1.20261223032248`

* **Personal Device Firewall status filter (feature commit `4a87a17b`,
  merged in `0181ed7d`):** the recorded-domain card filters by **All**,
  **Allowed**, **Partially blocked** and **Blocked** using the same status
  derivation as the icons/legend. Facet counters cover all recorded domains;
  status combines with text search (AND), resets with Refresh/Reset and shows
  a localized empty state. Selection survives filter/search changes with a
  live selection summary; bulk apply acts on all selected domains; search
  syncs external clears. Native radio/fieldset semantics, keyboard focus and
  DE/EN labels are covered by 12 new Vitest cases.
* **Persistent light/dark/system theme across all five Vue SPAs (feature
  commit `10ada35f`, merged in `3e89bac6`, CSS integration `d93ba19e`):**
  shared accessible `ThemeSwitcher` (Light, Dark, System; default System),
  host-wide `eblocker-theme` cookie with `localStorage` fallback and
  cross-port/focus sync. A CSP-compatible same-origin `/theme-init.js` sets
  `data-theme`, `data-theme-preference` and `color-scheme` before first paint
  in Setup, Advice, Controlbar, Dashboard and Settings. Shared semantic
  tokens cover cards/forms/tables/dialogs/charts/status/icons/scrollbars;
  device-firewall filter/selection styles use the shared tokens. Covered by
  23 new tests and browser evidence.
* **GitHub first-party asset CORS fix in HTTPS Shield (fix commit
  `6bf28321`, merged in `c398b305`):** `HttpsShieldSupport` maps
  `github.com` (including `*.github.com`) to exact host
  `github.githubassets.com`; `HttpsShieldRequestProcessor` allows a blocked
  third-party script only for HTTPS `SCRIPT` requests to that exact asset
  host with valid GitHub page Referer/Origin, failing closed for
  missing/mismatched/invalid/spoofed values. Other third-party scripts stay
  blocked; STRICT cookie/fingerprint and Twitch handling are unchanged.
  **Open finding:** dynamic `import()` chunks send an asset-host Referer
  (`github.githubassets.com/assets/...`) with GitHub Origin and are still
  blocked with `307 about:blank`; VM 106 real browser had 52 such CORS
  errors (42 top-level scripts loaded), Pi had 49 dynamic chunks blocked
  (42/42 initial scripts 200). A follow-up fix in `HttpsShieldSupport` with
  dynamic-import tests is required.
* **Version, release notes, splash and message center (release commit
  `3c3b2321`):** POMs/UI/lists metadata bumped to `4.5.2`; DE/EN splash,
  release-notes link/menu label, controlbar message-center release/patch
  messages and UI tests target eBlockerOS 4.5.2 with the three highlights
  (Statusfilter, Dark Mode, GitHub-CORS-Fix) and link `v4.5.2`; all 4.5.1
  release notes/CHANGELOG history remain preserved. External versions remain
  network-tools `2.4.5`, CoreDNS `0.9-7`, Squid/Squid-common `7.2-2`.
* **Included from 4.5.1 and earlier (unchanged):** VirusTotal key UI/API/
  Redis precedence/dynamic reload/encrypted backup, Squid IPv6 `macssl` ACL
  fix (`acl ipv4clients src ipv4`), 4.5.0 QUIC/HTTP3-MITM, MAC-based IPv6
  firewall/Squid `macssl` 3132, ZIP/VirusTotal/Twitch, 4.4.1 KPSDK/EICAR/
  AutoTrust/ForwardDecision fixes, 4.4.0 HTTPS Shield content/header/media/
  download protection, 4.3.2 DHCP device names, 4.3.1 CoreDNS/port-853/DoT/
  DoH, 4.3.0 DNSSEC/TLS-forwarder/filter/UI hardening. Package byte notes:
  app/lists are new builds; `eblocker-coredns 0.9-7` was rebuilt by the
  workflow (new hashes), while network-tools/squid/squid-common are
  byte-identical to 4.5.1. Canonical 4.5.2 icapserver JAR `2,865,791` B
  SHA-256 `6f7f60f2d96aa2d9012f128c4aa7124435ec8cf3b28fae98d844f106b4bddf61`;
  Squid template SHA-256
  `636ce4bd527d58b7ce30824faf89253b976cafba85c2d81d98fd8e7dc747d860`
  with active `acl ipv4clients src ipv4` and 0 active `0.0.0.0/0`.

## Fresh overlay verification (PASS, final build `4.5.2.20261223155000`)

Evidence: `/var/lib/eblocker-vm/evidence/4.5.2/vm-image-final/REPORT.md`
(disposable overlay `vm452fin-20261223`, 4096 MiB RAM, 2 vCPU, base image
read-only, QEMU user-mode networking, base port 26400, MAC
`52:54:00:eb:d9:02`, test device `10.0.2.50` / `52:55:0a:00:02:32`;
overlay/VM stopped and purged afterwards; base image hash unchanged
`bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`;
VM 106, Pi 4 and RPi image were verified in separate runs). The build used a
temporary external copy of `tools/vm/build-vm-image.sh` (repo unchanged,
first attempt succeeded; same harness fixes as 4.5.1; see notes below).

| Area | Result |
| --- | --- |
| First boot / packages / runtime | **21/21** first-boot checks pre-reboot (boot ID `4385f799-b5d9-4232-bb28-73e4a660236d`) and **20/20** post-reboot (`--allow-ssl-enabled`, boot ID `2414cb1c-5ae8-4d61-8244-c5768606c3ba`); guest-state invariants **160/160** pre, **161/161** post/final; systemd `running`, **0 failed units**; **411** installed packages; app `4.5.2.20261223155000` (4), `eblocker-lists 3.1.0~daily+20261223155209`, CoreDNS `0.9-7`, Unbound/Unbound-Anchor `1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1`, Squid `7.2-2`, network-tools `2.4.5`; `unbound-resolvconf` **masked/inactive** (`RESOLVCONF=false`), first-boot keystore active pre / inactive post; root locked, no sshd/cloud-init/netplan/build user, 0 authorized_keys, eth0 DHCP; `/etc/issue` `eBlocker OS 4.5.2.20261223155000`; APT source `https://10.0.17.138/eblocker`; only `eblocker-crypto-2.9.8.jar`; `ERR_ICAP_FAILURE` 7,712 B hash `bee969c3…54b8`; `arp_read` 18,792 B hash `eb305432…6866`; QUIC proxy dispatcher/static binaries/unit enabled; Squid template/config active `acl ipv4clients src ipv4` (0 active `0.0.0.0/0`, 0 warnings); VirusTotal key absent/defaults disabled; status-filter/dark-mode/GitHub-CORS markers in JAR/UI (`theme-init.js`, 11 JS/CSS files with markers); raw `logErrorCount` final 85 (62 intended HTTP-400 negative tests, 6 `squid_reconfigure`, rest known boot-race/session messages; invariant categories 0); before SSL/CA `eblocker-quic-proxy` had **61** Missing-CA start attempts (0 failed units, no listener), after `ssl-enable` + restart `NRestarts=0` UDP `:3140`, after reboot with persisted CA 0 Missing-CA attempts |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, **eblocker-quic-proxy**, eblocker-lists-version, qemu-guest-agent, networking, arpread, arpwrite, tor@eblocker active; listeners 3000/3443, 8080/3128/3130/3132, 5300, 127.0.0.1:5354 (Unbound tcp/udp), 127.0.0.1:3129 (TLS forwarder), UDP `*:3140` (QUIC proxy), 127.0.0.1:7443 (certvalidator), 6379; `NRestarts=0`/`ExecMainStatus=0` for icapserver, Squid, Certvalidator, CoreDNS, Unbound, TLS forwarder and QUIC proxy; 0 kernel/icapserver OOM; Java `-Xmx2000m`/FORK/ExitOnOutOfMemoryError; Redis lists `20261223155209`, pub/sub `arp:in/ip6:in/features:in/dhcp:in` = 1/1/1/1; `ipset malware` 22,748; `unbound-checkconf` OK; TLS-forwarder `127.0.0.1:3129` only, `-fingerprint chrome`, `GOMEMLIMIT=128MiB`, `Before=squid.service`; QUIC unit `After=icapserver.service`, `User/Group=icapd`, `GOMEMLIMIT=128MiB`, MemoryHigh/Max 192/256 MiB, `ProtectSystem=strict`; `configuration.properties` `quic.proxy.port=3140`, `proxyHTTPSMacPort=3132`, `proxyHTTPSPort=3130`, `Implementation-Version=4.5.2`; Squid `squid -k parse` RC 0 |
| Lists / APT | Redis `lists-version=20261223155209` = package timestamp; UI shows app `4.5.2`, lists version `2026-12-23-15-52-09`, `No updates available`; `apt-get update` exit 0 pre/post, all 12 package policies `Installed == Candidate`, `dist-upgrade`/parse checks PASS; host APT repo `gpgv` OK, binary-amd64/arm64 9 packages each, 12 local/pool files byte-identical, LAN-CA + ZeroSSL HTTP 200 `verify=0` |
| 4.5.2 features (pre/post) | **Statusfilter Personal Device Firewall:** API 6 domains/counters/pattern promotion, UI EN/DE labels All (6)/Allowed (2)/Partially blocked (2)/Blocked (2), filter/search AND, empty state, selection over filters, bulk allow on hidden row, restore; **PASS** pre/post. **Dark Mode:** all 5 SPAs light/dark, cookie across ports, localStorage fallback, 7-step system mode, early `/theme-init.js` before Vue render, 3 contrast runs min **4.71:1**, 0 bright surfaces/low-contrast, DE labels; **PASS** pre/post. **GitHub-CORS (protocol):** OFF 200; STANDARD first-party `github.githubassets.com` script 200 without CORS block; tracker/spoofed/non-asset host 307 `about:blank` no ACAO; Origin log 40 entries, 0 blocked tags seen, 0 allowed tags missing; **PASS** pre/post (real-browser dynamic-import finding in VM106/Pi runs) |
| HTTPS Shield / UI / UI 4.5.2 | **PASS** pre/post: defaults `OFF/false/OFF`, invalid probes HTTP 400; Shield live **18/18** (58 requests) incl. Features 1–3, ZIP 9 checks, Twitch native 3, 4.4.1 KPSDK/HTML-EICAR, GitHub-CORS; **QUIC/HTTP3-MITM 14/14** (11 requests, 9 handshakes, 6 leaves, 5 origin sightings); UI 4.5.2 Splash/Message-Center/Lizenz/Update/Shield EN/DE, 3 highlights + `v4.5.2` link, no old 4.5.1/4.5.0 texts; navigation **38/38**; functional UI **6/6**; API smoke **13/13**; E2E **20 pass/1 skip/0 fail**; no console/HTTP errors |
| Regression / reboot / persistence | VirusTotal key API **11/11** pre/post; Backup v7 **15/15** (format 7/schema 48, 10.948/10.961 B); Secure DNS **8/8**; CoreDNS **6/6**; port-853 **5/5**; ICAP OPTIONS **5/5 / 300/300**; TLS-forwarder PASS; filter smoke **5/5**; QGA reboot boot ID `4385f799…` → `2414cb1c…` (~24.8 s); 9 SSL key files hashes/modes identical pre/post; HTTPS Shield `STRICT/true/STRICT` persisted pre-reboot then reset OFF; VirusTotal UI key persisted `configured=true/source=UI` then deleted; packages/lists/services unchanged; recorder cleanup pass |

Notes/limits for this run:

- **Build script races in `tools/vm/build-vm-image.sh` (4.5.2, repo
  unchanged):** same temporary external copy as 4.5.1
  (`build/vm-build-script-4.5.2-temp.patch`) with cloud-init `status: done`
  wait, SSH `timeout`/`ServerAlive` probes and removal of the impossible
  pre-finalization QUIC listener/active check before SSL/CA creation.
  Binaries/unit/enable symlink remains checked on the final disk; live status
  and UDP `:3140` were verified after `ssl-enable` on the overlay. First
  build attempt succeeded; a repo follow-up for the QUIC/CA check is
  recommended.
- **QUIC proxy on fresh image without SSL/CA:** 61 Missing-CA start attempts
  before `ssl-enable` (0 failed units, no listener, firstboot 21/21); after
  `ssl-enable` + clean restart `active/running`, `NRestarts=0`, UDP `*:3140`;
  after real reboot with persisted CA 0 Missing-CA attempts. Follow-up:
  `ConditionPathExists`/start condition or CA creation before unit start.
- **Squid boot race:** after reboot/restarts the known
  `ssl_crt_validator helpers are crashing too rapidly` lines appear (15
  post, 42 final cumulative over several restarts); systemd recovers Squid
  (final active/running, `NRestarts=0`, `ExecMainStatus=0`, parse 0, 0 failed
  units, 0 `0.0.0.0/0` warnings). Same behavior as 4.5.0/4.5.1.
- **QUIC/firewall test path:** Go client and proxy run in the same VM;
  firewall/NAT/MAC rules verified live via `iptables-save`/`ip6tables-save`,
  test traffic temporarily used local OUTPUT-DNAT; no separate LAN client
  or real IPv6 end-to-end in Slirp. Origin checks show expected 5 sightings,
  0 for blocked/handshake failures.
- **E2E post-run:** same repo E2E 20 pass/1 skip/0 fail; Dashboard self-test
  XHR to `https://eblocker.box:3001` lacks OPTIONS ACAH, so the post-run
  used a temporary host CORS shim (no repo/product change, stopped after).
- **Feature scope/limits:** 4.4.1 AutoTrust/ForwardDecision synthetic paths
  and full 15-filter catalog were not repeated in this image run (covered by
  4.5.1/unit evidence); Twitch uses synthetic endpoints, filter smoke uses
  dynamically resolved malware entries plus example/Surrogate; ZIP live is
  STANDARD only, STRICT archive anomalies/ClamAV covered by unit/release
  evidence; VirusTotal uses synthetic keys only, no real key/malware upload;
  Pi real key file untouched and GitHub dynamic-import limitation confirmed
  on VM106/Pi separate runs.
- **Logs/no secrets:** raw `logErrorCount` 85 (62 intended HTTP-400 negative
  tests, 6 harmless `squid_reconfigure`, rest known boot-race/session
  messages); invariant error categories 0, kernel/icapserver/journal OOM 0,
  0 failed units. Evidence secret scan clean (0 `.key/.pem/.crt/.jks/.p12/
  .eblcfg`, synthetic VT/backup values never logged, test CA/server key/CRL
  only in deleted work dir). The VM-image task did not modify the context
  folder; a parallel external process placed an unrelated `Corefile` there
  (`18:05:44`), left untouched. Final docs/context update done by the
  docs-final task.


## Historical 4.5.1 verification (build `4.5.1.20261223032248`)

Historical record of the 4.5.1 release; superseded by the 4.5.2 verification
above. The 4.5.1 VM artifacts were removed after the final 4.5.2 build passed
verification; 4.2.0 VM artifacts and the 4.5.1/4.2.0 RPi images remain
retained as described above. Evidence:
`/var/lib/eblocker-vm/evidence/4.5.1/vm-image-final/REPORT.md`.

Date: 2026-12-23. This document summarizes the final release `v4.5.1` VM image
build `4.5.1.20261223032248` (main checkout `913b6dde`, tag `v4.5.1`), its
artifacts, the 4.5.1 changes since the superseded 4.5.0 VM build
`4.5.0.20261222192856`, and the fresh-overlay verification result (**PASS**,
evidence under `/var/lib/eblocker-vm/evidence/4.5.1/vm-image-final/`).

### Build and artifacts (4.5.1)

| Item | Value |
| --- | --- |
| Main/backend/UI packages | `4.5.1.20261223032248` (icapserver, ui, baseconfig, certificate-validator, `all`) |
| Lists package | `eblocker-lists 3.1.0~daily+20261223032737` (`all`) |
| Native/external packages | `eblocker-coredns 0.9-7` (amd64+arm64, rebuilt by the workflow), `eblocker-network-tools 2.4.5` (amd64+arm64), `eblocker-squid`/`eblocker-squid-common 7.2-2` — 12 release `.deb` assets + `SHA256SUMS` (13 GitHub release assets) |
| New VM dependencies | `unbound 1.17.1-2+deb12u4`, `unbound-anchor 1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1` |
| Git checkout | `main` at `913b6ddea00c937d27e84cbf295a32079e0ae5a7`; annotated release tag `v4.5.1` (tag object `adb971c9f0cb56834ef8ac792d9c55f9bc2c5518`) on `913b6dde` |
| Release build note | GitHub Actions `Release packages` run `51236568317` (tag `v4.5.1`) is `completed/success` through all 7 jobs including Publish and Cleanup, using a temporary staging draft release and no Actions artifacts; Verify run `51236565812` on `main` is `completed/success` (0 Actions artifacts in both runs). Local verification: 2960 Java tests (2879 icapserver incl. 7 pre-existing skipped tests + 81 certificate-validator; 0 failures, 0 errors), `SquidStaticConfigTest` 3/3, UI 520 tests in 39 files, typecheck, settings build, CI helper 8+5+8; GitHub Verify includes the Go tests and icapserver package content check |
| APT repository | Signed multiarch repository `https://10.0.17.138/eblocker`: `binary-amd64` and `binary-arm64` with 9 packages each (`Architectures: amd64 arm64`), app version `4.5.1.20261223032248`, CoreDNS `0.9-7` (rebuilt), network-tools `2.4.5`, lists `20261223032737`; `gpgv` OK (RSA key `28196AD226A85F18512B06D26C9CD2931A932182`), old 4.5.0 app/lists replaced, 12 local/pool files byte-identical to `final-release-4.5.1`, local-CA and ZeroSSL endpoints (`apt-eblocker.clawsucht.eu`, LAN and public) HTTP 200 `verify=0` |
| VM image (qcow2) | `eblocker-vm-4.5.1.20261223032248-amd64.qcow2`, 1,279,127,552 B (1.19 GiB), SHA-256 `d48d4a39d9f0bdfe9c655447ebe52c3facd48b6b042922f945e9c49c87a633a7` |
| VM image (VDI) | `eblocker-vm-4.5.1.20261223032248-amd64.vdi`, 2,967,507,456 B (2.76 GiB), SHA-256 `3541390a5ca83b26767b187a9e61afd659099e729a13d4d14e500df272ddfa6b` |
| VM image (VMDK) | `eblocker-vm-4.5.1.20261223032248-amd64.vmdk`, 1,245,116,928 B (1.16 GiB), SHA-256 `0493aaa230c3d36d641a2e5b49e2b02475710af0d846a79369020d913c0ace82` |
| RPi images | maintained separately (see [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md)); current `eblocker-rpi-4.5.1.20261223032248-arm64.img.xz` 1,059,094,816 B (raw 7,054,819,328 B, raw SHA-256 `e0274db0…8aca`) SHA-256 `c887f601…6e3`, offline/chroot **258/258**, Pi 4 live **101/101** (5 upgrades, reboot, 0 failed units, 10 core services incl. `eblocker-quic-proxy`; Squid ACL fix active in config/template, Ugreen-PC IPv6 traffic on 3132 observed; VirusTotal key UI lifecycle 26/26 `KEY_FILE → UI → KEY_FILE`, no `icapd` restart, no key leak, real key file unchanged `0600 icapd:icapd` 64 B; 4.5.1 Splash/Message-Center, HTTPS-Shield UI/API, CoreDNS 14/14, E2E 20/1/0, Backup v7, APT; test device/user removed, baseline 12/14/8/14/19/7, `STANDARD/true/STANDARD`, S26 `sslEnabled=false`, Ugreen sole `sslEnabled=true`; Ugreen name `DESKTOP-79FDB99` via DHCP; Windows-PC live test pending); RPi 4.5.0 + 4.2.0 retained, 4.4.1 removed (`rpi/SHA256SUMS` 2 lines: 4.5.1 + 4.5.0); no RPi image was built or modified in this VM-image task (the context folder holds the 4.5.1 and 4.2.0 RPi copies; the RPi 4.5.0 image is only under `/var/lib/eblocker-vm/images/rpi/`) |

Artifact checks: `sha256sum -c SHA256SUMS` and `qemu-img check` pass for all
three VM formats; 9 GiB virtual disk (`9,663,676,416` bytes), standalone
images with no backing file. Artifacts are in `/var/lib/eblocker-vm/images/`;
`artifacts/README.md` and `artifacts/SHA256SUMS` list the current release
artifacts (4 lines: VM qcow2/vdi/vmdk + RPi 4.5.1). The superseded VM build
`4.5.0.20261222192856` (`qcow2`/`vdi`/`vmdk`) was removed after the final
4.5.1 build passed verification; its pre-cleanup listing is preserved in
`/var/lib/eblocker-vm/evidence/4.5.1/vm-image-final/build/pre-images-SHA256SUMS.txt`
and the historical 4.5.0 record below. The previous `4.2.0.20261221103325`
VM artifacts (`qcow2`/`vdi`/`vmdk`) and its context qcow2 copy are retained
(not deleted; hashes in `artifacts/README.md` and the pre-cleanup listing).
The context folder was updated for the final release: it holds the new final
4.5.1 qcow2, the retained 4.2.0 qcow2, the 4.5.1 RPi image, the retained
4.2.0 RPi image and a matching 4-line `SHA256SUMS` (`sha256sum -c` OK); the
superseded context copies of the 4.5.0 qcow2 and RPi 4.5.0 image were
removed. Product images were not modified by the context copy: VM 4.5.1 +
4.2.0 remain in `/var/lib/eblocker-vm/images/`, RPi 4.5.1 + 4.5.0 + 4.2.0
remain in `/var/lib/eblocker-vm/images/rpi/` (4.4.1 removed).

Proxmox VM 106 (`10.0.17.90`) was updated and verified separately in
**55/55** checks (5-package update, auto-reboot 25.4 s, explicit reboot
25.6 s, 0 failed units, ZIP 9/9, QUIC 14/14 (11 requests), Twitch 4/4,
HTTPS Shield 4/4 (89 requests), 4.4.1 fixes 5/5 (36 requests), VirusTotal
key UI/backend/fallback live PASS with synthetic key never logged and no
`icapd` restart in the final cycle, Squid ACL fix active with 0 ACL warnings
after the explicit reboot, filter 52/52, domain 10/10, Backup v7, APT, UI/E2E
20/1/0, nav 42/42, cleanup OFF/false/OFF and 15 devices/17 users; evidence
`/var/lib/eblocker-vm/evidence/4.5.1/vm106-final/REPORT.md`); this VM-image
task did not change VM 106. Pi 4 and RPi image are documented in
[RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md) (101/101 live and 258/258
offline/chroot).

Verification evidence:

- Fresh overlay (PASS, final build `4.5.1.20261223032248`):
  `/var/lib/eblocker-vm/evidence/4.5.1/vm-image-final/REPORT.md`
- Build logs, serial log, exit code and temporary-script patch:
  `/var/lib/eblocker-vm/evidence/4.5.1/vm-image-final/build/vm-build.log`,
  `vm-build-serial.log`, `vm-build.exit-code`,
  `vm-build-script-4.5.1-temp.patch`, `release-4.5.1-SHA256SUMS.txt`,
  `pre-images-SHA256SUMS.txt`
- APT repository/TLS/artifact checks:
  `/var/lib/eblocker-vm/evidence/4.5.1/vm-image-final/logs/00-pre-build-checks.log`,
  `01-artifacts-check.log`, `43-cleanup-images.log`
- APT sync and GitHub run/release evidence:
  `/var/lib/eblocker-vm/evidence/4.5.1/apt-sync/REPORT.md`,
  `sync.log`, `run-release-51236568317.json`,
  `run-verify-51236565812.json`, `actions-artifacts-check.txt`,
  `release-v4.5.1.json`
- Separate VM 106 / Pi / RPi-image evidence:
  `/var/lib/eblocker-vm/evidence/4.5.1/vm106-final/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.5.1/rpi-final/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.5.1/rpi-image-final/REPORT.md`

### Changes included since the superseded 4.5.0 VM build `4.5.0.20261222192856` (4.5.1)

* **VirusTotal API key configurable in the admin UI (feature commit
  `f0f3980c`):** HTTPS Shield > Download Protection exposes
  `GET`/`PUT`/`DELETE /api/adminconsole/https-shield/virustotal-key`.
  `PUT` validates 16–128 characters from letters, digits, `.`, `_` and `-`,
  rejects invalid input with HTTP 400 without echoing it, and stores the key
  in Redis `https_shield_virustotal_api_key`; all responses carry only
  `{configured, source}` (`UI`, `SYSTEM_PROPERTY`, `ENVIRONMENT`, `KEY_FILE`,
  `NONE`). Precedence is UI > system property > environment > key file
  (`/opt/eblocker-icap/keys/virustotal.key`); save/delete publishes a feature
  reload and clears the scanner cache without an `icapd` restart, and the
  key is never logged. Backup v7 keeps the UI key encrypted and skips it with
  `NO_PASSWORD_VIRUSTOTAL_API_KEY_NOT_IMPORTED` on restore without password/
  keys. UI adds an unpopulated password field (`autocomplete=new-password`),
  status/source and save/remove confirmation (EN/DE). The VM image ships
  without a key (defaults disabled).
* **Windows-PC IPv6 HTTPS filtering fix on Squid `macssl` port 3132 (fix
  commit `6ec212ef`, cherry-picked as `2a88a6b2`):** IPv6 temporary-address
  traffic is MAC-redirected to Squid `3132 name=macssl`, but the template
  used `acl ipv4clients src 0.0.0.0/0`. Squid treats the legacy form as
  `all` including IPv6, so `ssl_bump splice macsslport ipv4clients` spliced
  IPv6 connections uninspected. The ACL is now `acl ipv4clients src ipv4`:
  only direct IPv4 connections on 3132 are spliced; IPv6 reaches the default
  `ssl_bump bump` and is filtered through ICAP/HTTPS Shield. Regression test
  `SquidStaticConfigTest.macSslPortSplicesOnlyIpv4Clients` checks `src ipv4`,
  forbids `0.0.0.0/0` and verifies the splice rule. Limits: direct IPv4
  connections on 3132 remain intentionally spliced; unrelated
  certificate-validator CRL retrieval failures and DoH endpoints remain
  separate issues.
* **Release version, UI, config, docs and tests (commits `ae2a5456`,
  `54c0cefc`, `545885e0`, `913b6dde`):** project/POM/UI/lists metadata is
  `4.5.1` (external versions network-tools `2.4.5`, CoreDNS `0.9-7`, Squid
  `7.2-2` unchanged); `eblocker-ui` 4.5.1 Splash/Release-Notes DE/EN,
  message center and toolbar/menu highlight the VirusTotal key UI, QUIC/
  HTTP3-MITM and the IPv6/Windows Squid ACL fix with links to GitHub release
  `v4.5.1`. Tests: 2960 Java tests (2879 `eblocker-icapserver` incl. 7
  pre-existing skipped tests + 81 `eblocker-certificate-validator`; 0
  failures, 0 errors), `SquidStaticConfigTest` 3/3, UI 520 tests in 39 files,
  clean typecheck, settings build and CI helper 8+5+8. Package byte note:
  app/lists packages are new builds; `eblocker-coredns 0.9-7` keeps the same
  version but was rebuilt by the 4.5.1 workflow (new hashes), while
  `eblocker-network-tools 2.4.5`, `eblocker-squid 7.2-2` and
  `eblocker-squid-common 7.2-2` are byte-identical to 4.5.0. Canonical
  `eblocker-crypto-2.9.8.jar` in the 4.5.1 package/images is 71,674 B SHA-256
  `cdb446e84776ad331ab21482a62c6e4bfd127314966ec36505f28e98c9ebbdc9`
  (content identical to 4.5.0 jar `607cf604…4952`, only ZIP timestamp
  differs); icapserver JAR `2,864,659` B SHA-256
  `93790adb6af60849971c1309b9b5ddccb2ed5a479c3e3c9c78ec63de40603ef3`;
  Squid template SHA-256
  `636ce4bd527d58b7ce30824faf89253b976cafba85c2d81d98fd8e7dc747d860`
  with active `acl ipv4clients src ipv4` and 0 active `0.0.0.0/0` rules.
* **Included from 4.5.0/4.4.1/4.4.0/4.3.2/4.3.1/4.3.0 (unchanged):**
  QUIC/HTTP3-MITM proxy (`eblocker-quic-proxy`, UDP/443→3140, dynamic CA
  leaves, ICAP filtering/media adblock), MAC-based IPv6 firewall rules,
  recursive ZIP archive inspection, optional VirusTotal SHA-256 lookup,
  Twitch native/legacy crash fix; Twitch-auth KPSDK content-blocker
  exemption, repeated TLS-reset evidence in AutoTrustApp, tracking-link/
  EICAR/ForwardDecision PASS fixes; network-wide HTTPS content/header
  blocker, experimental YouTube/Twitch/same-domain media ad blocking, HTTPS
  download/content protection and `#!/https/shield` settings page; automatic
  device names from DHCP host names (`eblocker-network-tools 2.4.5`), CoreDNS
  0.9-7 NXDOMAIN for `use-application-dns.net` and 26 curated DoH/DoT
  provider domains, IPv4/IPv6 client port-853 firewall blocking in FORWARD/
  INPUT with OUTPUT untouched, hostname-based DoT/DoH servers with CoreDNS
  bootstrap `resolver`, dashboard DNS firewall diagnosis and DNS status
  bypass hint, ICAP/TLS-forwarder event-loop isolation (32
  `icap-transaction-*` threads, 12 s body timeout/`maxBodyBytes`, streaming
  fallback; commit `f5c4064d`), UI style/pending/dialog/filter fixes with
  the self-contained `ERR_ICAP_FAILURE` template (SHA-256
  `bee969c31527f3b226afe57f9bd3e4653470b754f88d65fd661ae05ca73a54b8`,
  7,712 B; commit `6ca10243`), blocker mutation timeout 180 s (commit
  `62e3e439`), CoreDNS 0.9-6 `unbound-resolvconf` mask/`RESOLVCONF=false`,
  invalid Secure-DNS HTTP 400, DNSSEC/Unbound/DoT/DoH live, upstream
  TLS/HTTP2 forwarder (PR #522), filter engine (PRs #517/#518) and domain
  rule parity (PR #521).

### Fresh overlay verification (PASS, final build `4.5.1.20261223032248`)

Evidence: `/var/lib/eblocker-vm/evidence/4.5.1/vm-image-final/REPORT.md`
(disposable overlay `vm451fin-20261223`, 4096 MiB RAM, 2 vCPU, base image
read-only, QEMU user-mode networking, base port 26400, MAC
`52:54:00:eb:d9:01`, test device `10.0.2.50` / `52:55:0a:00:02:32`;
overlay/VM stopped and purged afterwards; base image hash unchanged
`bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`;
VM 106, Tryout VM, test-device container and APT container were not changed
by this VM-image task; all checks shown here ran on the disposable overlay;
VM 106, Pi 4 and RPi image were verified in separate runs). The build used a
temporary external copy of `tools/vm/build-vm-image.sh` (repo unchanged,
first attempt succeeded; harness fixes for the known races; see notes below).

| Area | Result |
| --- | --- |
| First boot / packages / runtime | **21/21** first-boot checks pre-reboot (boot ID `19a25885-a234-4945-945b-657ecd6a2793`) and **20/20** post-reboot (`--allow-ssl-enabled`, boot ID `d6089dca-2113-4fb1-9066-35277fb81542`); guest-state invariants **123/123** pre/pre-reboot and **127/127** post/final; systemd `running`, **0 failed units**; **411** installed packages; app `4.5.1.20261223032248` (4), `eblocker-lists 3.1.0~daily+20261223032737`, CoreDNS `0.9-7`, Unbound/Unbound-Anchor `1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1`, Squid `7.2-2`, network-tools `2.4.5`; `unbound-resolvconf` **masked/inactive** (`Result=success`, `UnitFileState=masked`), `/etc/default/unbound` = `RESOLVCONF=false`; first-boot keystore unit `active/exited` pre and `inactive/dead` post; root locked, no sshd/cloud-init/netplan/build user, 0 authorized_keys, eth0 DHCP; `/etc/issue` `eBlocker OS 4.5.1.20261223032248`; APT source `https://10.0.17.138/eblocker`, 0 lab address leaks; Java `-Xmx2000m`/`ExitOnOutOfMemoryError`; only `eblocker-crypto-2.9.8.jar` (71,674 B SHA-256 `cdb446e8…bdc9`, content identical to 4.5.0 jar `607cf604…4952` except ZIP timestamp); `ipset malware` 22,748; Redis `lists-version=20261223032737`, pub/sub `arp:in`/`ip6:in`/`features:in`/`dhcp:in` 1/1/1/1; 0 `failed to load`/missing filter/malware-update/updates-failed/backup/OOM category errors; 0 kernel/icapserver OOM; raw `logErrorCount` 1981 (1852 `SessionStore` "Could not find a device with IP 127.0.0.1" lines from the initial local proxy probe, 95 HTTP-400 validation lines, 5 harmless `squid_reconfigure` startup lines and other intended negative tests); `ERR_ICAP_FAILURE` template 7,712 B SHA-256 `bee969c3…54b8` = repo source; `/opt/eblocker-network/bin/arp_read` 18,792 B SHA-256 `eb305432…6866` with `1/%02x%02x%02x%02x%02x%02x/%s`, `dhcp:in`, `arpread.service` active/enabled; QUIC proxy dispatcher + static amd64/arm64 binaries + unit present/enabled; Squid template/config `https_port 3132 … name=macssl` with active `acl ipv4clients src ipv4` (no active `0.0.0.0/0`, 0 `0.0.0.0/0` journal warnings); VirusTotal key absent/defaults disabled; fresh-boot note: before SSL/CA creation `eblocker-quic-proxy` had 32 Missing-CA start attempts (0 failed units, no UDP listener), after `ssl-enable` + restart active/running `NRestarts=0` UDP `:3140`, after reboot with persisted CA 0 Missing-CA attempts and no restarts |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, **eblocker-quic-proxy**, eblocker-lists-version, qemu-guest-agent, networking, arpread, arpwrite, tor@eblocker active; listeners 3000/3443 (Java), 8080/3128/3130/3132 (Squid), 5300 tcp/udp (CoreDNS), 127.0.0.1:5354 tcp/udp (Unbound), 127.0.0.1:3129 (TLS forwarder), UDP `*:3140` (QUIC proxy), 127.0.0.1:7443 (certvalidator), 6379 (Redis); `NRestarts=0`/`ExecMainStatus=0` for icapserver, Squid, Certvalidator, CoreDNS, Unbound, TLS forwarder and QUIC proxy; `unbound-checkconf` OK and root trust anchor present; TLS forwarder `127.0.0.1:3129` only, `-fingerprint chrome`, `GOMEMLIMIT=128MiB`, `Before=squid.service`; QUIC unit `After=icapserver.service`, `User/Group=icapd`, `ExecStart` with `-listen :3140 -icap 127.0.0.1:1344 -ca-cert …/eblocker.cert -ca-key …/eblocker.key`, `GOMEMLIMIT=128MiB`, MemoryHigh/Max 192/256 MiB, `ProtectSystem=strict`; `configuration.properties` `quic.proxy.port=3140`, `proxyHTTPSMacPort=3132`, `proxyHTTPSPort=3130`, `Implementation-Version=4.5.1`; Squid `squid -k parse` RC 0 |
| Lists / APT | Redis `lists-version=20261223032737` equals package timestamp; UI shows app `4.5.1`, lists version `2026-12-23-03-27-37`, `No updates available`; `apt-get update` exit 0 pre/post, `Installed == Candidate` for all 12 policies (app `4.5.1.20261223032248`/CoreDNS 0.9-7/lists 20261223032737/Unbound/Squid/network-tools), `dist-upgrade` simulation empty (209 non-eBlocker candidates, 19 kernel/Raspi, 0 eBlocker), `squid -k parse` exit 0; host APT repo `gpgv` OK, binary-amd64/arm64 9 packages each, 12 local/pool files byte-identical, local CA + ZeroSSL endpoints HTTP 200 `verify=0` |
| 4.5.1 features live (pre/post) | Squid ACL fix active in template/generated config (`acl ipv4clients src ipv4`, 0 active `0.0.0.0/0`, `ssl_bump splice macsslport ipv4clients`, `squid -k parse` RC 0, 0 `0.0.0.0/0` warnings; IPv4 TCP/443→3130, UDP/443→3140, IPv6 MAC TCP/443→3132, UDP/443→3140, INPUT-3132 MAC accept/default reject, no FORWARD UDP/443 reject). VirusTotal key API **12/12 each** and UI **PASS each** (status-only GET/PUT/DELETE, 8 invalid PUTs HTTP 400, synthetic key only never in evidence, no `icapd` restart/leak, Redis set then deleted, persisted across reboot then removed, final key absent in Redis/file/logs). VirusTotal defaults/no key **2/2 each** (key absent, no VT env/systemd/config, harmless PDF download 200 with 0 requests/uploads, `/etc/hosts` restored). QUIC/HTTP3-MITM **14/14 each** (11 requests, 9 successful HTTP/3 connections, 2 expected handshake rejections, 6 distinct verified leaves, filter/content blocks, media adblock, no-SNI/ECH rejected, 421 mismatch, `X-Client-IP=10.0.2.50`, googleads counter +1, TCP fallback 200). ZIP archive scan **9/9 each** (9 requests: stored/nested/deflated/nested-deflated EICAR blocked, harmless ZIP exact bytes allowed, rendered HTML EICAR allowed, binary/HTML attachment blocked, PDF allowed). Twitch native/legacy **4/4 each** (9 requests: no fetch metadata → 200 1-pixel-SVG dummy, fetch metadata keeps 307 `about:blank`, media adblock, EICAR document blocked) |
| HTTPS Shield API / UI and 4.5.1 UI | **PASS** pre/post: defaults `OFF/false/OFF`; invalid API probes HTTP 400 without state change; `STRICT/true/STRICT` persisted across a real reboot, reset to `OFF/false/OFF` final in API, Redis and guest state (`https_shield_reset_off=true`); UI `#!/https/shield` with header + 3 feature cards EN/DE plus VirusTotal key section (password field, save/remove confirmation, status/source), activation via UI, reload persistence and reset; Splash/Message-Center `eBlockerOS Release 4.5.1` EN/DE with three 4.5.1 highlights (VirusTotal key UI, QUIC/HTTP3-MITM, IPv6/Windows Squid macssl ACL fix) and link `v4.5.1` (no old 4.5.0/4.4.x text/link); navigation **42/42** pre/post; functional UI **6/6** pre/post; API smoke **14/14** pre/pre-reboot/post/final (`projectVersion=4.5.1`, `listsPacketVersion=20261223032737`, setup/localMode + FAMLFT, 14 filterlists, 19 blockers, 5 devices incl. test device in overlay only, amd64/2 cores); E2E **20 pass/1 skip/0 fail** pre/post; no console/HTTP errors |
| HTTPS Shield / 4.4.1 fix live checks | **4/4 groups PASS (89 requests) pre and post** HTTPS Shield checks plus **5/5 groups PASS (36 requests) pre and post** 4.4.1-fix checks via real Squid/ICAP/TLS-forwarder: content/header/media-adblock/download-protection modes, Twitch KPSDK exemption STANDARD/STRICT, rendered HTML EICAR vs attachment/binary, ForwardDecision PASS flow (one-time approval, no loop), AutoTrustApp repeated-reset evidence/guard, Origin counters process-scoped; temporary test origin/TLS/CA/hosts/loopback alias removed, `/etc/hosts` and CA bundle byte-identical to clean state, guest cleanup PASS |
| Regression (pre/post) | API smoke **14/14**; CoreDNS 0.9-7 NXDOMAIN canary/providers **6/6**; port-853 IPv4/IPv6 rules **5/5**; Secure DNS **7/7** (invalid configs HTTP 400); TLS-forwarder **15/15** and live 200/400; `ERR_ICAP_FAILURE` template unchanged; filter smoke **15/15** pre/post (OpenPhish M1 fixture `tara-facebook.blogspot.com` reflecting current daily list); ICAP OPTIONS **7/7 checks, 300/300** pre/post (3×100; 32 dedicated `icap-transaction-*` threads, 0 event-loop TLS-forwarder stacks, 0 `RejectedExecutionException`; p95 < 500 ms, max < 2000 ms); Backup v7 **13/13** pre/post (format 7/schema 48, 12 entries, verify/negative password handling, VT key encrypted); UI/E2E pass |
| Real reboot / persistence | boot ID `19a25885-a234-4945-945b-657ecd6a2793` -> `d6089dca-2113-4fb1-9066-35277fb81542`; HTTP `/settings/` 200, HTTPS `eblocker.box` `/settings/` 200, systemd `running`, 0 failed units, post-reboot firstboot **20/20**; 9 SSL key files hashes/modes identical pre/post (`allEqual=true`); packages/lists/services/listeners (3128/3130/3132/3140) unchanged, DNS baseline `custom` `[1.1.1.1, 9.9.9.9]`, HTTPS Shield `STRICT/true/STRICT` persisted (`shield-api-enabled-post-reboot.json` 4/4), VirusTotal UI key persisted (`configured=true/source=UI`) then deleted to NONE, all post-reboot feature/regression checks pass; final guest state **127/127**, final cleanup removed aliases/temp files, `/etc/hosts` and CA bundle byte-identical to clean state, no lab leaks; overlay/VM/work dirs purged, base image hash unchanged; QGA timing helper went stale after reboot, so no exact reboot timings were recorded |

Notes/limits for this run:

- **Build script races in `tools/vm/build-vm-image.sh` (4.5.1, repo
  unchanged):** the known 4.5.0 harness races remained (SSH `vm_ssh` without
  wall-clock timeout, cloud-init wait, and the pre-finalization QUIC listener/
  active check before SSL/CA files exist). The successful 4.5.1 build ran in
  the first attempt with a temporary copy **outside the repository**
  (`build/vm-build-script-4.5.1-temp.patch`, 3323 B; deleted afterwards)
  adding cloud-init `status: done` wait, `timeout` SSH probes/ServerAlive
  options and removing the impossible pre-finalization QUIC listener/active
  check (binaries/unit/enable symlink remained checked on the final disk;
  live verification ran after SSL enable in the guest). Recommended
  follow-up: move the QUIC check to the final image/first boot or add a CA
  dependency/start condition.
- **QUIC proxy on fresh image without SSL/CA:** `eblocker-quic-proxy` starts
  before SSL activation in a restart loop with missing CA PEMs (32
  Missing-CA start attempts, no UDP listener, 0 failed units, firstboot
  21/21). After `ssl-enable` (CA creation) + clean `systemctl restart
  eblocker-quic-proxy` it was `active/running`, `NRestarts=0`, UDP `*:3140`
  bound; after a real reboot with persisted CA there were 0 Missing-CA
  attempts and no restarts. Follow-up: `ConditionPathExists`/start condition
  or CA creation before unit start.
- **Squid boot race/ACL window:** the fresh image had 0 `0.0.0.0/0` journal
  warnings; after real reboots/restarts the known `ssl_crt_validator helpers
  are crashing too rapidly` lines appeared (15 post, 51 final accumulated
  over several restarts) and systemd recovered Squid (final active/running,
  `NRestarts=0`, `ExecMainStatus=0`, `squid -k parse` 0, 0 failed units).
  The in-place update on VM106/Pi showed the transient first-boot window with
  the old generated config until `icapserver` reloads it (details in the
  VM106/Pi reports and `docs/VM_IMAGE.md`); the fixed config is persistent
  and explicit reboot/VM106 final had 0 ACL warnings.
- **QUIC live test path/scope:** Go client and proxy ran in the same VM; the
  client bound source IP `10.0.2.50` and spoke to the local proxy at
  `10.0.2.50:3140`. IPv4/IPv6 firewall rules (`UDP/443→3140`,
  `TCP/443→3132`, MAC rules, INPUT-3132) were verified live via
  `iptables-save`/`ip6tables-save`, but no separate LAN client was routed
  through the NAT chain; `X-Client-IP=10.0.2.50` is proven via
  TransactionRecorder session and blocked-domain statistics. IPv6 in QEMU
  slirp is link-local only (`fe80::5054:ff:feeb:d901`), no global IPv6
  end-to-end; MAC rules/unit fixtures cover the rules. The VM106 IPv6 probe
  proved MAC-DNAT to 3132 and an eBlocker-CA bump certificate, but its dummy
  origin answered 503 (full reproduction in
  `/var/lib/eblocker-vm/evidence/windows-youtube/REPORT.md`); the real
  Windows-PC live test remains pending with the user, no packet captures.
- **VirusTotal/ZIP/Twitch limits:** VirusTotal live tests used only
  synthetic keys (never logged/evidenced; API returns HTTP 401
  `WrongCredentialsError`, scanner fails open to `UNAVAILABLE`, clean
  download stays HTTP 200); no real API key/malware lookup and no file
  upload. The Pi's existing real key file remained unchanged (`0600
  icapd:icapd`, 64 B) and the UI lifecycle restored `KEY_FILE`, but no
  clean-download live test was run on the Pi. ZIP live only `STANDARD`
  (EICAR stored/nested/DEFLATE, harmless, rendered HTML EICAR, binary/HTML
  attachment, PDF); `STRICT` archive anomalies, ClamAV and size/ratio limits
  are covered by unit/release evidence, not in this VM run. Twitch fix
  checked with native/legacy requests against synthetic endpoints/filter
  lists/media adblock, not a real Twitch app. AutoTrustApp test path uses
  documented Squid `cache.log` `eblkr:` lines and real service processing
  like 4.5.0; real device/Twitch WebView resets remain real-device scope.
  OpenPhish daily list drift required updating the M1 fixture to
  `tara-facebook.blogspot.com` (assertion unchanged); AutoTrust baseline
  retained pre-existing `origin.test` entries (11/28).
- **Expected log messages:** raw `logErrorCount` 1981 (1852 `SessionStore`
  "Could not find a device with IP 127.0.0.1" lines from the initial local
  proxy probe in minute 04:56 plus mostly intended 400/404/405/500 negative
  tests; 95 HTTP-400 log lines; 5 harmless `squid_reconfigure` startup
  lines); categories `failedToLoad`, `missingFilterResource`,
  `failedUpdateMalware`, `updatesFailed`, `failedBackupRedis`, `oom`,
  `rejectedExecution` all 0; kernel/icapserver OOM 0; 0 failed units. QUIC
  proxy journal contains the expected quic-go `failed to sufficiently
  increase receive buffer size` warning (not an error) and the pre-SSL
  Missing-CA start attempts counted separately.
- **No secrets:** evidence secret scan clean (0 `.key/.pem/.crt/.jks/.p12/
  .eblcfg` files, synthetic VT keys never logged/evidenced); keystore/JWT/
  SSL files only as SHA-256/modes; test-CA/server keys only in the deleted
  work dir; no admin tokens/passwords stored.


## Historical 4.5.0 verification (build `4.5.0.20261222192856`)

Historical record of the 4.5.0 release; superseded by the 4.5.2 verification
and the historical 4.5.1 verification above. The 4.5.0 VM artifacts were
removed after the final 4.5.1 build passed verification (pre-cleanup listing
under `/var/lib/eblocker-vm/evidence/4.5.1/vm-image-final/build/`); current
4.2.0 VM and RPi retention is described above.

### Build and artifacts (4.5.0)

| Item | Value |
| --- | --- |
| Main/backend/UI packages | `4.5.0.20261222192856` (icapserver, ui, baseconfig, certificate-validator, `all`) |
| Lists package | `eblocker-lists 3.1.0~daily+20261222193309` (`all`) |
| Native/external packages | `eblocker-coredns 0.9-7` (amd64+arm64, rebuilt by the workflow), `eblocker-network-tools 2.4.5` (amd64+arm64), `eblocker-squid`/`eblocker-squid-common 7.2-2` — 12 release `.deb` assets + `SHA256SUMS` (13 GitHub release assets) |
| New VM dependencies | `unbound 1.17.1-2+deb12u4`, `unbound-anchor 1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1` |
| Git checkout | `main` at `4ada91457a7b2a6b026cb571a531d82cf6c50ceb`; annotated release tag `v4.5.0` on `4ada9145` |
| Release build note | GitHub Actions `Release packages` run `51148696374` (tag `v4.5.0`) is `completed/success` through all jobs including Publish and Cleanup, using a temporary staging draft release and no Actions artifacts; Verify run `51148694216` on `main` is `completed/success` (0 Actions artifacts in both runs). Release-build verification: 2940 Java tests (2859 icapserver incl. 1 opt-in skipped live VirusTotal test + 81 certificate-validator; 0 failures, 0 errors, 7 skipped total), Go QUIC proxy 47 test functions / 100 test+subtest events (static amd64/arm64 binaries), UI 513 tests in 39 files, typecheck, C 12/12, CI helper 8+5 (+8 summarize-test) |
| APT repository | Signed multiarch repository `https://10.0.17.138/eblocker`: `binary-amd64` and `binary-arm64` with 9 packages each (`Architectures: amd64 arm64`), app version `4.5.0.20261222192856`, CoreDNS `0.9-7` (rebuilt), network-tools `2.4.5`, lists `20261222193309`; `gpgv` OK (RSA key `28196AD226A85F18512B06D26C9CD2931A932182`), old 4.4.1 app/lists replaced, 12 local/pool files byte-identical to `final-release-4.5.0`, local-CA and ZeroSSL endpoints (`apt-eblocker.clawsucht.eu`, LAN and public) HTTP 200 `verify=0` |
| VM image (qcow2) | `eblocker-vm-4.5.0.20261222192856-amd64.qcow2`, 1,356,201,984 B (1.26 GiB), SHA-256 `deb83781abf7289e0ca6d8b22541d77544231211d21eb9f4df06ac9aa9a4b7b6` |
| VM image (VDI) | `eblocker-vm-4.5.0.20261222192856-amd64.vdi`, 3,169,882,624 B (2.95 GiB), SHA-256 `8d446af1e0f9ec8edadf0651bd92490cc610fbdb88eed152f25654f70bda7277` |
| VM image (VMDK) | `eblocker-vm-4.5.0.20261222192856-amd64.vmdk`, 1,322,249,216 B (1.23 GiB), SHA-256 `8ca94b149c6652d3ec140bd1b3e0e1c2d0dc229f9c9d7a5147b9ad23ea897ebb` |
| RPi images | maintained separately (see [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md)); current `eblocker-rpi-4.5.0.20261222192856-arm64.img.xz` 1,067,177,552 B (7,054,819,328 B raw, raw SHA-256 `c48b4f4c…6d2cd`) SHA-256 `71c6add3…eb25b`, offline/chroot **237/237**, Pi 4 live **131/131** (5 upgrades, 0 failed units, 10 core services incl. `eblocker-quic-proxy`; Squid `macssl` 3132 + IPv4/IPv6 MAC firewall rules; Twitch native 200 dummy response; ZIP STANDARD+STRICT; VirusTotal key provisioned `0600 icapd:icapd` at `/opt/eblocker-icap/keys/virustotal.key`, valid API key accepted, clean candidate not blocked, key never logged and left in place; CoreDNS 14/14, Secure DNS 8/8, port 853, ICAP < 20 ms, filter 16/16, UI nav 41/41, E2E 20/1/0, active page smoke 7/7, Backup v7 8/8, APT; test device/user removed, 12 existing devices preserved, S26 `sslEnabled=false`, Ugreen sole `sslEnabled=true`, baseline `STANDARD/true/STANDARD`); RPi 4.4.1 + 4.2.0 retained, 4.4.0 removed (`rpi/SHA256SUMS` 2 lines: 4.5.0 + 4.4.1); no RPi image was built or modified in this VM-image task (the context folder holds the 4.5.0 and 4.2.0 RPi copies; the RPi 4.4.1 image is only under `/var/lib/eblocker-vm/images/rpi/`) |

Artifact checks: `sha256sum -c SHA256SUMS` and `qemu-img check` pass for all
three VM formats; 9 GiB virtual disk (`9,663,676,416` bytes), standalone
images with no backing file. Artifacts are in `/var/lib/eblocker-vm/images/`;
`artifacts/README.md` and `artifacts/SHA256SUMS` list the current release
artifacts (4 lines: VM qcow2/vdi/vmdk + RPi 4.5.0). The superseded VM build
`4.4.1.20261222173649` (`qcow2`/`vdi`/`vmdk`) was removed after the final
4.5.0 build passed verification; its pre-cleanup listing is preserved in
`/var/lib/eblocker-vm/evidence/4.5.0/vm-image-final/build/pre-images-SHA256SUMS.txt`
and the historical 4.4.1 record below. The previous `4.2.0.20261221103325`
VM artifacts (`qcow2`/`vdi`/`vmdk`) and its context qcow2 copy are retained
(not deleted; hashes in `artifacts/README.md` and
`/var/lib/eblocker-vm/evidence/4.5.0/vm-image-final/build/pre-images-SHA256SUMS.txt`).
The context folder was updated for the final release: it holds the new final
4.5.0 qcow2, the retained 4.2.0 qcow2, the 4.5.0 RPi image, the retained
4.2.0 RPi image and a matching 4-line `SHA256SUMS` (`sha256sum -c` OK); the
superseded context copies of the 4.4.1 qcow2 and RPi 4.4.1 image were
removed. Product images were not modified by the context copy: VM 4.5.0 +
4.2.0 remain in `/var/lib/eblocker-vm/images/`, RPi 4.5.0 + 4.4.1 + 4.2.0
remain in `/var/lib/eblocker-vm/images/rpi/` (4.4.0 removed).

Proxmox VM 106 (`10.0.17.90`) was updated and verified separately in
**55/55** checks (5-package update, auto-reboot 24.0 s, explicit reboot
26.5 s, 0 failed units, `eblocker-quic-proxy` active with `NRestarts=0`,
Squid 3130+3132, IPv4 UDP/443→3140, IPv6 MAC rules/INPUT-3132 with no
FORWARD UDP/443 rejects, QUIC 14/14, ZIP 9/9, Twitch 4/4, optional VirusTotal
7/7 with temporary key never logged, 4.4.1 regression 4/4 + 5/5, filter
52/52, domain 10/10, Backup v7, APT, UI/E2E 20/1/0, nav 42/42, cleanup
OFF/false/OFF and 15 devices/17 users; evidence
`/var/lib/eblocker-vm/evidence/4.5.0/vm106-final/REPORT.md`); this VM-image
task did not change VM 106. Pi 4 and RPi image are documented in
[RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md) (131/131 live and 237/237
offline/chroot).

Verification evidence:

- Fresh overlay (PASS, final build `4.5.0.20261222192856`):
  `/var/lib/eblocker-vm/evidence/4.5.0/vm-image-final/REPORT.md`
- Build logs, serial log, race attempts and temporary-script patch:
  `/var/lib/eblocker-vm/evidence/4.5.0/vm-image-final/build/vm-build.log`,
  `vm-build-serial.log`, `vm-build-attempt1/2/3/4-*`,
  `vm-build-script-4.5.0-temp.patch`
- APT repository/TLS/artifact checks:
  `/var/lib/eblocker-vm/evidence/4.5.0/vm-image-final/logs/00-pre-build-checks.log`,
  `01-artifacts-check.log`, `43-cleanup-images.log`
- APT sync and GitHub run/release evidence:
  `/var/lib/eblocker-vm/evidence/4.5.0/apt-sync/REPORT.md`,
  `sync.log`, `run-release-51148696374.json`,
  `run-verify-51148694216.json`, `actions-artifacts-check.txt`
- Release-build evidence:
  `/var/lib/eblocker-vm/evidence/4.5.0/release-build/REPORT.md`
- Separate VM 106 / Pi / RPi-image evidence:
  `/var/lib/eblocker-vm/evidence/4.5.0/vm106-final/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.5.0/rpi-final/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.5.0/rpi-image-final/REPORT.md`

### Changes included since the superseded 4.4.1 VM build `4.4.1.20261222173649` (4.5.0)

* **QUIC/HTTP3-MITM proxy for UDP/443 (commits `b7e6ecc8`, `1fba05fe`,
  merged in `a8bac85d`):** new Go daemon `eblocker-quic-proxy`
  (`eblocker-quic-proxy/`) as an HTTP/3 server on UDP `:3140` (dual-stack,
  `quic.proxy.port=3140`). It terminates QUIC with dynamic, short-lived,
  cached leaf certificates issued from the eBlocker CA (SNI-bound, validated
  CA/key pair, atomic reload), sends REQMOD (and optional `-resmod=true`
  RESPMOD) to ICAP `127.0.0.1:1344` with `X-Client-IP`, and falls back to
  the TLS upstream only when ICAP returns 204; ICAP errors fail closed with
  502. IPv4/IPv6 firewall NAT redirects UDP/443 of SSL-enabled devices to
  local port `3140` instead of the previous FORWARD reject; disabled
  devices, local/private traffic, parental-control and Tor priorities remain
  intact. Packaging adds the dispatcher, static `amd64`/`arm64` binaries,
  hardened `eblocker-quic-proxy.service` (`After=icapserver`, `User=icapd`,
  `GOMEMLIMIT=128MiB`, memory caps), postinst/prerm/postrm lifecycle,
  diagnostics/factory-reset, Maven/CI/build integration and VM/RPi image
  verification. **Limits:** SNI-only (no-SNI/ECH rejected); no
  WebTransport/WebSocket/CONNECT/Upgrade/0-RTT; ICAP-204 fallback is
  unfiltered; request bodies capped at 16 MiB (413 above); ICAP
  session/device mapping stays IP-based and the first request from a
  brand-new IPv6 temporary address can still race NDP learning; live
  verification used local test servers/clients, not public QUIC sites.
* **MAC-based IPv6 firewall rules and Squid `macssl` port 3132 (commits
  `fd18cf17`, `1407052f`):** modern Windows/Android clients use rotating
  IPv6 privacy/temporary addresses that eBlocker learns only after NDP;
  until then no per-IP IPv6 rule matched and TCP/UDP 443 was forwarded
  unfiltered (Windows PC YouTube/HTTPS bypass). IPv6 firewall now installs
  MAC-based rules before per-IP rules for enabled/SSL-enabled LAN devices
  (IPv4 unchanged; disabled MACs and Tor/parental-control priorities remain),
  redirecting TCP/443 to Squid `https_port 3132 name=macssl` and UDP/443 to
  QUIC `:3140`. Squid template gains `https_port 3132 name=macssl` with
  matching ACLs/splices, `proxyHTTPSMacPort=3132`, and an INPUT-3132
  protection rule (MAC accept, default reject). **Limits:** ICAP
  session/device mapping stays IP-based (first request from a new IPv6
  temporary address before NDP learning can race/fail open); MAC rules
  protect the firewall path only; VM106/QEMU have link-local IPv6 only, so
  end-to-end IPv6 internet traffic was not tested.
* **Recursive ZIP archive inspection in HTTPS download protection (commit
  `a41e6f35`):** new `HttpsShieldZipScanner` inspects ZIP archives in
  memory (`java.util.zip.ZipInputStream`, no disk extraction/Zip-Slip) by
  magic/Content-Type/`.zip` filename, recursively up to 3 archive levels,
  checking EICAR, PE/ELF/Mach-O magic, PowerShell encoded commands, optional
  ClamAV (raw plus up to 32 entries), double/hidden extensions in
  STANDARD/STRICT and simple dangerous extensions in STRICT. Limits: 512
  entries per archive, 8 MiB per entry and total decompressed budget, 100:1
  compression ratio with 64 KiB floor, EOCD truncation checks;
  encrypted/corrupt/limit-exceeded archives fail open in STANDARD and are
  blocked in STRICT; OOXML/ODF/EPUB and rendered HTML are deliberately not
  treated as ZIP archives. **Limits:** only ZIP is recursively inspected
  (RAR/7z/TAR/GZIP keep raw/name/ClamAV checks); only the first 32 archive
  entries are additionally scanned by ClamAV.
* **Optional VirusTotal hash lookup (commit `bb852b7d`):** download
  protection can additionally query VirusTotal API v3
  (`GET https://www.virustotal.com/api/v3/files/{sha256}`) for buffered,
  non-HTML download candidates after local checks did not already block.
  Only the SHA-256 hash is sent; files are never uploaded. Opt-in: without
  an API key (property `eblocker.httpsShield.virustotal.apiKey`, environment
  `EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_API_KEY`, or key file
  `eblocker.httpsShield.virustotal.keyFile` /
  `EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_KEY_FILE`, default
  `/opt/eblocker-icap/keys/virustotal.key`, recommended mode `0600`) no
  request is made; the key is never logged. Defaults: timeout 4000 ms
  (capped 30 s), request budget 4/minute, in-memory LRU cache of 512 entries
  (`CLEAN`/`INFECTED` 1 h, unknown/404 5 min); any error fails open as
  `UNAVAILABLE`; only `malicious > 0` blocks with reason `VirusTotal`.
  Rendered HTML, OFF/excluded transactions, oversized responses and locally
  blocked downloads are never sent. **Limits:** no key is provisioned on
  devices/images by the release (VM image has no key; Pi key was provisioned
  separately and left in place); unknown hashes remain `UNAVAILABLE`;
  `suspicious` does not block; cache/rate budget are per-process; when
  enabled VirusTotal sees eBlocker's IP, timing and content hash; live API
  test is opt-in and skipped in normal unit runs.
* **Twitch stream crash fix for native clients (commit `9717bce8`):**
  native Twitch IVS clients (Android OkHttp) crashed with an NPE when
  eBlocker answered a blocked request (e.g. `player.stats.live-video.net`)
  with `307 Location: about:blank` (redirect parser cannot handle
  `about:blank`). In `AbstractTransaction.block()`, browser requests with
  `Sec-Fetch-Dest` or `X-Requested-With: XMLHttpRequest` keep the previous
  responses (307 `about:blank` for subresources/fetch/HEAD, empty
  frame/CSS/1-pixel-SVG responses), while requests without fetch metadata
  now receive the harmless `200 OK` 1-pixel-SVG dummy instead of 307. The
  blocked request stays blocked; filter decisions, HTTPS Shield, media
  adblock and certificate handling are unchanged. **Limits:** native/legacy
  clients that send `Sec-Fetch-Dest`/`X-Requested-With` still get 307; the
  analytics request remains blocked (dummy response); live Twitch app
  verification on a device is a follow-up; the Twitch HLS stitched-ad
  rewriter is unchanged.
* **Release version, UI, config, build guard and tests (commits `b5d5737a`,
  `4ada9145`):** `quic.proxy.port=3140` and `proxyHTTPSMacPort=3132` bring
  the generated configuration reference to **423 keys**. Project/POM/UI/
  lists metadata bumped to `4.5.0` (external versions `2.4.5`, `0.9-7`,
  `7.2-2` unchanged). `tools/vm/build-vm-image.sh` no longer hard-codes
  `^4.4.0`: it derives the accepted
  `^<project-version>\.[0-9]{14}$` pattern from `eblocker-parent/pom.xml`
  (currently `^4\.5\.0\.[0-9]{14}$`) and reports the expected pattern on
  mismatch; `tools/rpi/build-rpi-image.sh` already used the generic
  `^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]{14}$` pattern. `eblocker-ui` 4.5.0
  Splash/Release-Notes DE/EN, message center and toolbar/menu updated for
  QUIC/HTTP3-MITM, IPv6/MAC/Squid `macssl` and ZIP/VirusTotal/Twitch with
  links to GitHub release `v4.5.0`; UI tests/fixtures updated. Tests: 2940
  Java tests (2859 `eblocker-icapserver` incl. 1 opt-in skipped live
  VirusTotal test + 81 `eblocker-certificate-validator`; 0 failures, 0
  errors, 7 skipped total), Go QUIC proxy 47 test functions / 100 events,
  UI 513 tests in 39 files, clean typecheck, C 12/12 and CI helper 8+5
  (+8 summarize-test). Package byte note: app/lists packages are new builds;
  `eblocker-coredns 0.9-7` keeps the same version but was rebuilt by the
  4.5.0 workflow (new hashes), while `eblocker-network-tools 2.4.5`,
  `eblocker-squid 7.2-2` and `eblocker-squid-common 7.2-2` are byte-identical
  to 4.4.1. Canonical `eblocker-crypto-2.9.8.jar` in the 4.5.0 package/
  images is 71,674 B SHA-256
  `607cf604ef4d419afc98c6ddb27862c3023dad33689328938423b85c83204952`.
* **Included from 4.4.1/4.4.0/4.3.2/4.3.1/4.3.0 (unchanged):** Twitch-auth
  KPSDK content-blocker exemption, repeated TLS-reset evidence in
  AutoTrustApp, tracking-link/EICAR/ForwardDecision PASS fixes; network-wide
  HTTPS content/header blocker, experimental YouTube/Twitch/same-domain media
  ad blocking, HTTPS download/content protection and `#!/https/shield`
  settings page; automatic device names from DHCP host names
  (`eblocker-network-tools 2.4.5`), CoreDNS 0.9-7 NXDOMAIN for
  `use-application-dns.net` and 26 curated DoH/DoT provider domains,
  IPv4/IPv6 client port-853 firewall blocking in FORWARD/INPUT with OUTPUT
  untouched, hostname-based DoT/DoH servers with CoreDNS bootstrap
  `resolver`, dashboard DNS firewall diagnosis and DNS status bypass hint,
  ICAP/TLS-forwarder event-loop isolation (32 `icap-transaction-*` threads,
  12 s body timeout/`maxBodyBytes`, streaming fallback; commit `f5c4064d`),
  UI style/pending/dialog/filter fixes with the self-contained
  `ERR_ICAP_FAILURE` template (SHA-256
  `bee969c31527f3b226afe57f9bd3e4653470b754f88d65fd661ae05ca73a54b8`,
  7,712 B; commit `6ca10243`), blocker mutation timeout 180 s (commit
  `62e3e439`), CoreDNS 0.9-6 `unbound-resolvconf` mask/`RESOLVCONF=false`,
  invalid Secure-DNS HTTP 400, DNSSEC/Unbound/DoT/DoH live, upstream
  TLS/HTTP2 forwarder (PR #522), filter engine (PRs #517/#518) and domain rule
  parity (PR #521).

### Fresh overlay verification (PASS, final build `4.5.0.20261222192856`)

Evidence: `/var/lib/eblocker-vm/evidence/4.5.0/vm-image-final/REPORT.md`
(disposable overlay `vm450fin-20261222`, 4096 MiB RAM, 2 vCPU, base image
read-only, QEMU user-mode networking, base port 26400, MAC
`52:54:00:eb:d9:01`, test device `10.0.2.50` / `52:55:0a:00:02:32`;
overlay/VM stopped and purged afterwards; base image hash unchanged
`bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`;
VM 106, Tryout VM, test-device container and APT container were not changed
by this VM-image task; all checks shown here ran on the disposable overlay;
VM 106, Pi 4 and RPi image were verified in separate runs). The build used a
temporary external copy of `tools/vm/build-vm-image.sh` (repo unchanged;
harness fixes for two races; see notes below).

| Area | Result |
| --- | --- |
| First boot / packages / runtime | **21/21** first-boot checks pre-reboot and **20/20** post-reboot; guest-state invariants **99/99** pre/pre-reboot/post and **100/100** final; systemd `running`, **0 failed units**; 407 installed packages; app `4.5.0.20261222192856` (4), `eblocker-lists 3.1.0~daily+20261222193309`, CoreDNS `0.9-7`, Unbound/Unbound-Anchor `1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1`, Squid `7.2-2`, network-tools `2.4.5`; `unbound-resolvconf` **masked/inactive** (`Result=success`, `UnitFileState=masked`), `/etc/default/unbound` = `RESOLVCONF=false`; first-boot keystore unit `active/exited` pre and `inactive/dead` post; root locked, no sshd/cloud-init/netplan/build user, 0 authorized_keys, eth0 DHCP; `/etc/issue` `eBlocker OS 4.5.0.20261222192856`; APT source `https://10.0.17.138/eblocker`, 0 lab address leaks; Java `-Xmx2000m`/`FORK`/`ExitOnOutOfMemoryError`; only `eblocker-crypto-2.9.8.jar` (71,674 B SHA-256 `607cf604ef4d419afc98c6ddb27862c3023dad33689328938423b85c83204952`, matching the canonical 4.5.0 package/VM/RPi images); `ipset malware` 22,748; Redis `lists-version=20261222193309`, pub/sub `arp:in`/`ip6:in`/`features:in`/`dhcp:in` 1/1/1/1; 0 `failed to load`/missing filter/malware-update/updates-failed/backup/OOM log errors; 0 kernel/icapserver OOM; 4 harmless `squid_reconfigure` startup lines plus expected negative-test logs; `ERR_ICAP_FAILURE` template 7,712 B SHA-256 `bee969c3…54b8` = repo source; `/opt/eblocker-network/bin/arp_read` 18,792 B SHA-256 `eb305432…6866` with `1/%02x%02x%02x%02x%02x%02x/%s`, `dhcp:in`, `arpread.service` active/enabled; QUIC proxy dispatcher + static amd64/arm64 binaries + unit present/enabled; Squid template/config `https_port 3132 … name=macssl`; VirusTotal key absent/defaults disabled; fresh-boot note: before SSL/CA creation `eblocker-quic-proxy` retried 10 times (0 failed units, no UDP listener), after `ssl-enable` + restart active/running `NRestarts=0` UDP `:3140`, after reboot with persisted CA clean start without restarts |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, **eblocker-quic-proxy**, eblocker-lists-version, qemu-guest-agent, networking, arpread, arpwrite, tor@eblocker active; listeners 3000/3443 (Java), 8080/3128/3130/3132 (Squid), 5300 tcp/udp (CoreDNS), 127.0.0.1:5354 tcp/udp (Unbound), 127.0.0.1:3129 (TLS forwarder), UDP `*:3140` (QUIC proxy), 127.0.0.1:7443 (certvalidator), 6379 (Redis); `NRestarts=0`/`ExecMainStatus=0` for icapserver, Squid, Certvalidator, CoreDNS, Unbound, TLS forwarder and QUIC proxy; `unbound-checkconf` OK and root trust anchor present; TLS forwarder `127.0.0.1:3129` only, `-fingerprint chrome`, `GOMEMLIMIT=128MiB`, `Before=squid.service`; QUIC unit `After=icapserver.service`, `User/Group=icapd`, `ExecStart` with `-listen :3140 -icap 127.0.0.1:1344 -ca-cert …/eblocker.cert -ca-key …/eblocker.key`, `GOMEMLIMIT=128MiB`, MemoryHigh/Max 192/256 MiB, `ProtectSystem=strict`; `configuration.properties` `quic.proxy.port=3140`, `proxyHTTPSMacPort=3132`, `proxyHTTPSPort=3130`, `Implementation-Version=4.5.0`; Squid `squid -k parse` RC 0 |
| Lists / APT | Redis `lists-version=20261222193309` equals package timestamp; UI shows app `4.5.0`, lists version `2026-12-22-19-33-09`, `No updates available`; `apt-get update` exit 0 pre/post, `Installed == Candidate` and expected versions for app `4.5.0.20261222192856`/CoreDNS 0.9-7/lists 20261222193309/Unbound/Squid/network-tools, `dist-upgrade` simulation empty (`0 upgraded, 0 newly installed, 0 to remove and 0 not upgraded`), `squid -k parse` exit 0; host APT repo `gpgv` OK, binary-amd64/arm64 9 packages each, 12 local/pool files byte-identical, local CA + ZeroSSL endpoints HTTP 200 `verify=0` |
| 4.5.0 features live (pre/post) | QUIC/HTTP3-MITM **14/14 each** (11 requests, 9 successful HTTP/3 connections, 2 expected handshake rejections; Go `h3client` quic-go, root CA = eBlocker CA; allowed page HTTP/3 200, filter/content blocks 307/200 surrogate, YouTube player ad fields removed/Twitch HLS stitched-ad removed, normal controls unchanged; no-SNI and synthetic ECH `CRYPTO_ERROR 0x150`; SNI/authority mismatch 421; 9 verified leaves / 6 distinct SNI groups; ICAP REQMOD captured with `X-Client-IP=10.0.2.50`, TransactionRecorder session + googleads blocked counter +1; TCP fallback control 200). ZIP archive scan **9/9 each** (stored/nested/deflated/nested-deflated EICAR ZIPs -> 200 `image/svg+xml` block page `/redirect/prepare` with no EICAR/ZIP delivered; harmless ZIP exact bytes `application/zip` allowed; rendered HTML EICAR page allowed; binary/HTML attachments blocked; benign PDF allowed; live STANDARD). Twitch native/legacy **9/9 each** (native/legacy without `Sec-Fetch-Dest`/`X-Requested-With` -> 200 `image/svg+xml` 1-pixel-SVG dummy, no Location, origin never contacted; `script`/`empty`/`XMLHttpRequest` -> 307 `about:blank`; document/iframe/style/etc. cases and normal control preserved). VirusTotal disabled/no-key **2/2 each** (scanner classes present, key file absent, no VT env/systemd/config properties, harmless PDF download 200 with 0 requests/uploads to virustotal.com, `/etc/hosts` restored). MAC/Squid firewall **7/7 each** (IPv4 TCP/443→3130, UDP/443→3140 with private/local UDP RETURN before DNAT, no FORWARD UDP/443 reject; IPv6 MAC TCP/443→3132, UDP/443→3140 for test MAC + INPUT-3132 MAC accept/default reject; Squid template/config/parse, ports 3130/3132/3140, device `sslEnabled=true/enabled=true/MAC 52:55:0a:00:02:32`, 5 services active `NRestarts=0`, 0 failed units) |
| HTTPS Shield API / UI and 4.5.0 UI | **PASS** pre/post: defaults `OFF/false/OFF`; **14/14** invalid requests HTTP 400 with unchanged values/Redis keys; `STRICT/STRICT/true` persisted across a real reboot, reset to `OFF/false/OFF` final in API, Redis and guest state (`https_shield_reset_off=true`); UI `#!/https/shield` with 3 feature cards EN/DE, defaults OFF, activation via UI, reload persistence and reset; Splash/Message-Center `eBlockerOS Release 4.5.0` EN/DE with three 4.5.0 highlights (QUIC/HTTP3-MITM, IPv6/MAC/Squid macssl, ZIP/VirusTotal/Twitch) and link `v4.5.0` (no old 4.4.x text/link); navigation **42/42** pre/post; functional UI **6/6** pre/post; UI style/diagnosis **6/6**; API smoke 13/13 pre/pre-reboot/post/final (`projectVersion=4.5.0`, `listsPacketVersion=20261222193309`, setup/localMode + FAMLFT, 14 filterlists, 19 blockers, 5 devices incl. test device in overlay only, amd64/2 cores); E2E **20 passed, 1 skipped, 0 failed**; no console/HTTP errors |
| HTTPS Shield / 4.4.1 fix live checks | **48/48 PASS pre and 48/48 post** HTTPS Shield checks plus **48/48 pre and 48/48 post** 4.4.1-fix checks via real Squid/ICAP/TLS-forwarder: content/header modes OFF/STANDARD/STRICT, client hints/cookies/media adblock/download protection incl. 4.5.0 native block response; Twitch KPSDK exemption STANDARD/STRICT, rendered HTML EICAR allowed vs HTML attachment/binary blocked, ForwardDecision PASS tracking flow (301 -> UUID -> PASS -> one-time release -> no loop), AutoTrustApp repeated-reset evidence and blocked-domain guard; Origin counters filtered per test process; temporary test origin/TLS/CA/hosts/loopback alias removed, `/etc/hosts` and CA bundle byte-identical to clean state, guest cleanup PASS |
| Regression (pre/post) | API smoke **13/13**; CoreDNS 0.9-7 NXDOMAIN canary/providers **6/6**; port-853 IPv4/IPv6 rules **4/4**; Secure DNS **14/14** (12/12 invalid configs HTTP 400); TLS-forwarder **15/15** and live 200/400; `ERR_ICAP_FAILURE` template unchanged; filter smoke **15/15** pre/post (current 4.5.0 OpenPhish domain `verification-network-center.vercel.app`); ICAP OPTIONS **7/7 checks, 300/300** pre/post (3×100; 32 dedicated `icap-transaction-*` threads, 0 event-loop TLS-forwarder stacks, 0 `RejectedExecutionException`; p95 < 500 ms, max < 2000 ms); Backup v7 **12/12** (format 7/schema 48, 12 entries, verify/negative password handling); `arp_read` DHCP option 12 broadcast captured **3/3** pre/post; UI/E2E pass |
| Real reboot / persistence | boot ID `165a286b-7dde-4b73-8e90-662f14696fb3` -> `a721f01d-cd2a-41f4-b256-157edb1d8be5`; QGA ready **17.27 s**, relay restart **18.14 s**, HTTP 200 **38.47 s**, HTTPS 200 **57.10 s**, systemd running/0 failed/core complete 2× **57.48 s**; post-reboot firstboot **20/20**, 0 failed units, `unbound-resolvconf` masked/inactive, 0 OOM/NRestarts; packages/lists/services/listeners (3128/3130/3132/3140) unchanged, 9 SSL key files hashes/modes identical pre/post (allEqual=true), DNS baseline `custom` `[1.1.1.1, 9.9.9.9]`, HTTPS Shield `STRICT/true/STRICT` persisted (then reset OFF), all post-reboot feature/regression checks pass; final cleanup removed aliases/temp files, `/etc/hosts` and CA bundle byte-identical to clean state, final guest state **100/100**, no lab leaks; overlay/VM/work dirs purged, base image hash unchanged |

Notes/limits for this run:

- **Build script races in `tools/vm/build-vm-image.sh` (4.5.0, repo
  unchanged):** three failures before success documented two independent
  races: (a) SSH `vm_ssh` calls without wall-clock timeout hung on the QEMU
  hostfwd while sshd was not ready during boot/cloud-init restart
  (`build/vm-build-attempt1-*`, `attempt4-*`); (b) the new verification
  expected `eblocker-quic-proxy` active with UDP `:3140` **already during
  package installation before finalization**, but
  `/opt/eblocker-icap/keys/ssl/eblocker.cert` and `.key` only exist after
  SSL/CA initialization (first boot/API) and are deliberately deleted by
  finalization (`build/vm-build-attempt2/3-*-quicverify.log`, offline
  inspection `build/vm-build-attempt3-offline-inspection.txt`: keys/ssl
  contained only `registration-truststore.jks`). The successful build used a
  temporary copy **outside the repository**
  (`build/vm-build-script-4.5.0-temp.patch`; deleted afterwards) with a
  cloud-init wait, `timeout` SSH probes, ServerAlive options and removal of
  the impossible pre-finalization QUIC listener check (binaries/unit/enable
  symlink still checked on the final disk; live verification ran after SSL
  enable in the guest). Recommended follow-up: move the QUIC check to the
  final image/first boot or add a CA dependency/start condition.
- **QUIC proxy on fresh image without SSL/CA:** as observed in the first
  boot, `eblocker-quic-proxy` starts before SSL activation in a restart loop
  with missing CA PEMs (10 automatic restarts, no UDP listener, 0 failed
  units, firstboot 21/21). After `ssl-enable` (CA creation) + clean
  `systemctl restart eblocker-quic-proxy` it was `active/running`,
  `NRestarts=0`, UDP `*:3140` bound; after a real reboot with persisted CA
  it started without restarts. Follow-up: `ConditionPathExists`/start
  condition or CA creation before unit start.
- **Squid restart race:** during a manual service restart after installing
  the test CA/`update-ca-certificates`, Squid failed once with
  `ssl_crt_validator helpers are crashing too rapidly` (restart too early
  after certvalidator restart); a clean restart after waiting for
  certvalidator fixed it. Final state 0 failed units, 5 services
  `NRestarts=0`/`ExecMainStatus=0`; same observation as the VM106 report.
- **QUIC live test path/scope:** Go client and proxy ran in the same VM; the
  client bound source IP `10.0.2.50` and spoke to the local proxy at
  `10.0.2.50:3140`. IPv4/IPv6 firewall rules (`UDP/443→3140`,
  `TCP/443→3132`, MAC rules, INPUT-3132) were verified live via
  `iptables-save`/`ip6tables-save`, but no separate LAN client was routed
  through the NAT chain; `X-Client-IP=10.0.2.50` is proven via
  TransactionRecorder session and blocked-domain statistics. IPv6 in QEMU
  slirp is link-local only (`fe80::5054:ff:feeb:d901`), no global IPv6
  end-to-end; MAC rules/unit fixtures cover the rules.
- **Test adjustments without assertion weakening:** OpenPhish test domain
  updated to the current 4.5.0 lists content
  (`verification-network-center.vercel.app`); `filter_smoke` c516 HEAD
  expects the new 4.5.0 native behavior (200 `image/svg+xml` block page with
  positive length, no origin content) instead of 307; `shield_live_test`
  counts Origin hits only from process start (avoids pre/post log
  accumulation); the VirusTotal configuration scan ignores filter-list
  comments containing virustotal.com URLs; all substantive
  block/allow/security assertions remain unchanged.
- **Feature limits:** ZIP scan live only `STANDARD` (EICAR stored/nested/
  DEFLATE, harmless, rendered HTML EICAR, binary/HTML attachment, PDF);
  `STRICT` archive anomalies, ClamAV and size/ratio limits are covered by
  4.5.0 unit/release evidence, not in this VM run. VirusTotal tested live
  only without key/disabled (no upload, no request); a real API-key test is
  deliberately not part of the image. Twitch fix checked with native/legacy
  requests against synthetic endpoints/filter lists/media adblock, not a
  real Twitch app/TLS-reset generation. AutoTrustApp test path uses
  documented Squid `cache.log` `eblkr:` lines and real service processing
  like 4.4.1; real device/Twitch WebView resets remain real-device scope.
- **Expected log messages:** 4 harmless `squid_reconfigure` startup lines;
  raw `logErrorCount` 47 and `http400LogCount` 40 final due to intentional
  negative tests (Shield/Secure DNS/Backup/API validation/QUIC error cases);
  categories `failedToLoad`, `missingFilterResource`, `failedUpdateMalware`,
  `updatesFailed`, `failedBackupRedis`, `oom`, `rejectedExecution` all 0;
  kernel/icapserver OOM 0; 0 failed units. QUIC proxy journal contains the
  expected quic-go `failed to sufficiently increase receive buffer size`
  warning (not an error) and the pre-SSL Missing-CA start attempts counted
  separately.
- **No secrets:** keystore/JWT/SSL files only as SHA-256/modes; Squid error
  token redacted in `mac-squid-firewall-*.json`; admin tokens/passwords
  never output/stored; backup password only ephemeral in process
  environment; test-CA/server keys only in the deleted work dir; secret scan
  clean.

## Historical 4.4.1 verification

Historical record (state at the 4.4.1 release): the final release `v4.4.1` VM image
build `4.4.1.20261222173649` (main checkout `3082f6fd`, tag `v4.4.1`), its
artifacts, the 4.4.1 changes since the superseded 4.4.0 VM build
`4.4.0.20261222054000`, and the fresh-overlay verification result (**PASS**,
evidence under `/var/lib/eblocker-vm/evidence/4.4.1/vm-image-final/`).

### Build and artifacts (4.4.1)

| Item | Value |
| --- | --- |
| Main/backend/UI packages | `4.4.1.20261222173649` (icapserver, ui, baseconfig, certificate-validator, `all`) |
| Lists package | `eblocker-lists 3.1.0~daily+20261222174054` (`all`) |
| Native/external packages | `eblocker-coredns 0.9-7` (amd64+arm64, rebuilt by the workflow), `eblocker-network-tools 2.4.5` (amd64+arm64), `eblocker-squid`/`eblocker-squid-common 7.2-2` — 12 release `.deb` assets + `SHA256SUMS` (13 GitHub release assets) |
| New VM dependencies | `unbound 1.17.1-2+deb12u4`, `unbound-anchor 1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1` |
| Git checkout | `main` at `3082f6fdb751d2aea37920bfc7a1710e2d5f4a5a`; annotated release tag `v4.4.1` on `3082f6fd` |
| Release build note | GitHub Actions `Release packages` run `51124538413` (tag `v4.4.1`) is `completed/success` through all jobs including Publish and Cleanup, using a temporary staging draft release and no Actions artifacts; Verify run `51124528360` on `main` is `completed/success` (0 Actions artifacts in both runs). Release-build verification: 2889 Java tests (2808 icapserver + 81 certificate-validator; 0 failures, 0 errors, 6 pre-existing skipped), UI 513 tests in 39 files, typecheck, C 12/12, CI helper 8+5 |
| APT repository | Signed multiarch repository `https://10.0.17.138/eblocker`: `binary-amd64` and `binary-arm64` with 9 packages each (`Architectures: amd64 arm64`), app version `4.4.1.20261222173649`, CoreDNS `0.9-7` (rebuilt), network-tools `2.4.5`, lists `20261222174054`; `gpgv` OK (RSA key `28196AD226A85F18512B06D26C9CD2931A932182`), old 4.4.0 app/lists replaced, 12 local/pool files byte-identical to `final-release-4.4.1`, local-CA and ZeroSSL endpoints (`apt-eblocker.clawsucht.eu`, LAN and public) HTTP 200 `verify=0` |
| VM image (qcow2) | `eblocker-vm-4.4.1.20261222173649-amd64.qcow2`, 1,353,449,472 B (1.26 GiB), SHA-256 `474c4d11b2863e12ae9b19ec8bef68f5254f149e0e9363e33f1f7ad1e56280c3` |
| VM image (VDI) | `eblocker-vm-4.4.1.20261222173649-amd64.vdi`, 3,176,174,080 B (2.96 GiB), SHA-256 `a7a135c8d2ca627ef397ec60f8c2aae6d07ddb991b7f1edcb859ea3f250d58c6` |
| VM image (VMDK) | `eblocker-vm-4.4.1.20261222173649-amd64.vmdk`, 1,319,833,600 B (1.23 GiB), SHA-256 `5a6f3954c3694fdfa458118abc9d6fc508b933e570e1bae7d834a767ae1e7a6e` |
| RPi images | maintained separately (see [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md)); then-current `eblocker-rpi-4.4.1.20261222173649-arm64.img.xz` 1,047,362,372 B (7,054,819,328 B raw) SHA-256 `b3f4962f…1296`, offline/chroot **225/225**, Pi 4 live **134/134** (5 upgrades, 0 failed units, 9 core services; Twitch KPSDK 28 direct-ICAP cases + header/cookie live, EICAR HTML/attachment + live HTTP 4/4, AutoTrust evidence + VM106 reference, CoreDNS 14/14, Secure DNS 8/8, port 853, ICAP < 20 ms, filter 16/16, UI nav 41/41, E2E 20/1/0, Backup v7 8/8, APT, test device/user removed, 12 existing devices preserved, S26 `sslEnabled=false`, Ugreen sole `sslEnabled=true`, baseline `STANDARD/true/STANDARD`); RPi 4.4.0 + 4.2.0 retained, 4.3.2 removed (`rpi/SHA256SUMS` 2 lines: 4.4.1 + 4.4.0); no RPi image was built or modified in this VM-image task (the context folder holds the 4.4.1 and 4.2.0 RPi copies; the RPi 4.4.0 image is only under `/var/lib/eblocker-vm/images/rpi/`) |

Artifact checks: `sha256sum -c SHA256SUMS` and `qemu-img check` pass for all
three VM formats; 9 GiB virtual disk (`9,663,676,416` bytes), standalone
images with no backing file. Artifacts are in `/var/lib/eblocker-vm/images/`;
`artifacts/README.md` and `artifacts/SHA256SUMS` list the current release
artifacts (4 lines: VM qcow2/vdi/vmdk + RPi 4.4.1). The superseded VM build
`4.4.0.20261222054000` (`qcow2`/`vdi`/`vmdk`) was removed after the final
4.4.1 build passed verification; its pre-cleanup listing is preserved in
`/var/lib/eblocker-vm/evidence/4.4.1/vm-image-final/build/pre-images-SHA256SUMS.txt`
and the 4.4.0 history below. The previous `4.2.0.20261221103325` VM
artifacts (`qcow2`/`vdi`/`vmdk`) and its context qcow2 copy are retained
(not deleted; hashes in `artifacts/README.md` and
`/var/lib/eblocker-vm/evidence/4.4.1/vm-image-final/build/pre-images-SHA256SUMS.txt`).
The context folder was updated for the final release: it holds the new final
4.4.1 qcow2, the retained 4.2.0 qcow2, the 4.4.1 RPi image, the retained
4.2.0 RPi image and a matching 4-line `SHA256SUMS` (`sha256sum -c` OK); the
superseded context copies of the 4.4.0 qcow2 and RPi 4.4.0 image were
removed. Product images were not modified by the context copy: VM 4.4.1 +
4.2.0 remain in `/var/lib/eblocker-vm/images/`, RPi 4.4.1 + 4.4.0 + 4.2.0
remain in `/var/lib/eblocker-vm/images/rpi/`.

Proxmox VM 106 (`10.0.17.90`) was updated and verified separately in
**60/60** checks (5-package update, live/synthetic Twitch KPSDK exemption,
rendered-HTML EICAR/attachment and ForwardDecision PASS flow, AutoTrustApp
repeated TLS resets, regression CoreDNS/port 853/Secure DNS/hostname/ICAP/
TLS-forwarder/filter 52/52/domain 10/10/Backup v7/APT/UI 20/1/0/nav 42/42,
0 failed units, cleanup OFF/false/OFF and 15 devices/17 users; evidence
`/var/lib/eblocker-vm/evidence/4.4.1/vm106-final/REPORT.md`); this VM-image
task did not change VM 106. Pi 4 and RPi image are documented in
[RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md) (134/134 live and 225/225
offline/chroot).

Verification evidence:

- Fresh overlay (PASS, final build `4.4.1.20261222173649`):
  `/var/lib/eblocker-vm/evidence/4.4.1/vm-image-final/REPORT.md`
- Build logs and serial log:
  `/var/lib/eblocker-vm/evidence/4.4.1/vm-image-final/build/vm-build.log`,
  `vm-build-serial.log`
- APT repository/TLS/artifact checks:
  `/var/lib/eblocker-vm/evidence/4.4.1/vm-image-final/logs/00-pre-build-checks.log`,
  `01-artifacts-check.log`, `43-cleanup-images.log`
- APT sync and GitHub run/release evidence:
  `/var/lib/eblocker-vm/evidence/4.4.1/apt-sync/REPORT.md`,
  `sync.log`, `run-release-51124538413.json`,
  `run-verify-51124528360.json`, `actions-artifacts-check.txt`
- Release-build evidence:
  `/var/lib/eblocker-vm/evidence/4.4.1/release-build/REPORT.md`
- Separate VM 106 / Pi / RPi-image evidence:
  `/var/lib/eblocker-vm/evidence/4.4.1/vm106-final/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.4.1/rpi-final/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.4.1/rpi-image-final/REPORT.md`

### Changes included since the superseded 4.4.0 VM build `4.4.0.20261222054000`

* **Twitch-auth KPSDK exemption in the HTTPS content blocker (commits
  `b16b1265`, `d798f6e6`):** Twitch's WebView auth portal loads its Kasada
  KPSDK script and follow-up requests from `k.twitchcdn.net`, which the 4.4.0
  third-party content blocker classified as `SCRIPT`/`XHR_FETCH`/`FRAME` and
  blocked in `STANDARD`/`STRICT`; the missing `window.KPSDK` broke the
  passport integrity chain (`5025`). `HttpsShieldRequestProcessor` skips
  `transaction.block()` only when `HttpsShieldSupport.isTwitchAuthKpsdkRequest`
  proves all of: HTTPS target on exactly `k.twitchcdn.net` (default/443
  port, no userinfo), raw path `/<uuid>/<uuid>/(p.js|ips.js|mfc|fp|tl)` with
  kind pairs `SCRIPT` `p.js`/`ips.js`, `XHR_FETCH` `mfc`/`tl`, `FRAME` `fp`,
  and an HTTPS `Referer` on `m.twitch.tv` or `passport.twitch.tv` either with
  the full auth path `/wv/auth/login` or `/wv/auth/signup` (query allowed) or
  the origin-only `/`/empty path without query that Chromium sends for
  cross-origin subresources; an optional non-`null` `Origin` must be
  origin-only and match the referrer host. Everything else fails closed,
  including `www.twitch.tv`, subdomains/suffix/userinfo tricks, other
  `k.twitchcdn.net` paths/kinds and conflicting origins. Header and cookie
  rules are unchanged (fingerprinting headers are still removed and `STRICT`
  still removes third-party cookies/headers); there is no general WebView/UA
  exemption. **Limits:** Arkose captcha scripts/frames from
  `api.arkoselabs.com`/`client-api.arkoselabs.com` remain blocked, so a
  Twitch Arkose challenge can still fail; the exemption is tied to the
  observed KPSDK path pattern and returns fail-closed if Twitch changes the
  UUID/file layout.
* **Repeated TLS reset evidence in AutoTrustApp (commit `698eb83e`):**
  `SquidWarningService` aggregated failures per domain and persisted only
  `lastOccurrence`, while `AutoTrustAppService.pendingDomains` deduplicated
  timestamps in a `TreeSet<Instant>`; repeated `CONNECTION_RESET` /
  `SSL_ERROR_SYSCALL` errors within one polling interval or second therefore
  collapsed into one occurrence and kept the host pending. `FailedConnection`
  now carries up to 32 individual `occurrences` (backward-compatible fallback
  to `[lastOccurrence]` for old Redis entries), `SquidWarningService` appends
  each polled entry and keeps occurrences in `clearFailedConnections`, and
  `AutoTrustAppService` uses `Occurrence(instant, duplicateIndex)` tokens for
  repeated `CONNECTION_RESET`/`SSL_ERROR_SYSCALL` entries only. Existing
  thresholds and guards are unchanged: 2 occurrences within 30 minutes
  (`api.` immediate, `www.` 3, certificate errors immediate), device
  `enabled && sslEnabled`, `tooOld`, `isBlocked`/pattern guard,
  `SuccessfulSSLDomains`, explicit exclusions and purge behavior. **Limits:**
  a single TLS reset remains pending until a second reset occurs within the
  30-minute window; reset/syscall is not definitive certificate-pinning
  evidence; the global success bloom filter and the disabled built-in Twitch
  module #76 are unchanged.
* **Tracking-link loop and EICAR false positive in HTTPS download protection
  (commit `4d0b92d9`):** the 4.4.0 download protection scanned rendered HTML
  pages for the EICAR substring, so an antivirus vendor page mentioning
  `EICAR-STANDARD-ANTIVIRUS-TEST-FILE` was blocked as an infected download;
  after clicking Continue, `ForwardDecisionProcessor` returned `false` on
  `PASS` without setting `Decision.PASS`, so the response phase re-blocked
  the page and generated a new warning UUID each time (tracking-link loop).
  Rendered HTML responses (HTML Content-Type without
  `Content-Disposition: attachment`) are now excluded from the EICAR scan
  while HTML attachments and non-HTML content remain scanned; PE/ELF/Mach-O,
  PowerShell, ClamAV, extension and phishing checks are unchanged.
  `ForwardDecisionProcessor` now sets `transaction.setDecision(Decision.PASS)`
  and continues the pipeline on `PASS`, so filters and response-phase HTTPS
  shield processors honor the user's one-time approval. **Limits:** rendered
  HTML containing the actual EICAR test string is no longer scanned as a
  download (attachments still are); blocked top-level download responses still
  use the tracking-link `BlockOptions` warning copy (UX follow-up); on
  separate ICAP RESP MOD transactions (for example plain-HTTP/fallback paths)
  the transaction decision can still be lost and would need a session-based
  response approval follow-up.
* **Release version, UI and tests (commits `7cb8e02f`, `3082f6fd`):** project
  and package version bumped to `4.4.1`; `eblocker-ui` 4.4.1
  Splash/Release-Notes DE/EN and message-center updated for the Twitch KPSDK
  auth exemption, repeated TLS reset evidence in AutoTrustApp and the
  tracking-link/EICAR/ForwardDecision fixes, with links to GitHub release
  `v4.4.1`. Tests: 2889 Java tests (2808 `eblocker-icapserver` + 81
  `eblocker-certificate-validator`, 0 failures, 0 errors, 6 pre-existing
  skipped), UI 513 tests in 39 files, clean typecheck, C 12/12 and CI helper
  tests 8+5. Package byte note: app/lists packages are new builds;
  `eblocker-coredns 0.9-7` stays at the same version but was rebuilt by the
  release workflow (new hashes), while `eblocker-network-tools 2.4.5`,
  `eblocker-squid 7.2-2` and `eblocker-squid-common 7.2-2` are byte-identical
  to 4.4.0.
* **Included from 4.4.0/4.3.2/4.3.1/4.3.0 (unchanged):** network-wide HTTPS
  content/header blocker, experimental YouTube/Twitch/same-domain media ad
  blocking, HTTPS download/content protection and `#!/https/shield` settings
  page; automatic device names from DHCP host names (`eblocker-network-tools`
  2.4.5), CoreDNS 0.9-7 NXDOMAIN for `use-application-dns.net` and 26 curated
  DoH/DoT provider domains, IPv4/IPv6 client port-853 firewall blocking in
  FORWARD/INPUT with OUTPUT untouched, hostname-based DoT/DoH servers with
  CoreDNS bootstrap `resolver`, dashboard DNS firewall diagnosis and DNS
  status bypass hint, ICAP/TLS-forwarder event-loop isolation (32
  `icap-transaction-*` threads, 12 s body timeout/`maxBodyBytes`, streaming
  fallback; commit `f5c4064d`), UI style/pending/dialog/filter fixes with the
  self-contained `ERR_ICAP_FAILURE` template (SHA-256
  `bee969c31527f3b226afe57f9bd3e4653470b754f88d65fd661ae05ca73a54b8`,
  7,712 B; commit `6ca10243`), blocker mutation timeout 180 s (commit
  `62e3e439`), CoreDNS 0.9-6 `unbound-resolvconf` mask/`RESOLVCONF=false`,
  invalid Secure-DNS HTTP 400, DNSSEC/Unbound/DoT/DoH live, upstream
  TLS/HTTP2 forwarder (PR #522), filter engine (PRs #517/#518) and domain rule
  parity (PR #521).

### Fresh overlay verification (PASS, final build `4.4.1.20261222173649`)

Evidence: `/var/lib/eblocker-vm/evidence/4.4.1/vm-image-final/REPORT.md`
(disposable overlay `vm441fin-20261222`, 4096 MiB RAM, 2 vCPU, base image
read-only, QEMU user-mode networking, base port 26400, MAC
`52:54:00:eb:d9:01`; overlay/VM stopped and purged afterwards; base image hash
unchanged `bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`;
VM 106, Tryout VM, test-device container and APT container were not changed by
this VM-image task; all checks shown here ran on the disposable overlay; VM 106,
Pi 4 and RPi image were verified in separate runs).

| Area | Result |
| --- | --- |
| First boot / packages / runtime | **21/21** first-boot checks pre-reboot and **20/20** post-reboot; guest-state invariants **78/78** pre/pre-reboot/post and **79/79** final; systemd `running`, **0 failed units**; 407 installed packages; app `4.4.1.20261222173649` (4), `eblocker-lists 3.1.0~daily+20261222174054`, CoreDNS `0.9-7`, Unbound/Unbound-Anchor `1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1`, Squid `7.2-2`, network-tools `2.4.5`; `unbound-resolvconf` **masked/inactive** (`Result=success`, `UnitFileState=masked`), `/etc/default/unbound` = `RESOLVCONF=false`; first-boot keystore unit `active/exited` pre and `inactive/dead` post; root locked, no sshd/cloud-init/netplan/build user, 0 authorized_keys, eth0 DHCP; `/etc/issue` `eBlocker OS 4.4.1.20261222173649`; APT source `https://10.0.17.138/eblocker`, 0 lab address leaks; Java `-Xmx2000m`/`FORK`/`ExitOnOutOfMemoryError`; only `eblocker-crypto-2.9.8.jar` (71,674 B SHA-256 `d4e31f30c5f75817e7daf2d068d8142f526f75ff9cb09d09c45bc9bb76c5a3aa`, matching the 4.4.1 package); `ipset malware` 22,748; Redis `lists-version=20261222174054`, pub/sub `arp:in`/`ip6:in`/`features:in`/`dhcp:in` 1/1/1/1; 0 `failed to load`/missing filter/malware-update/updates-failed/backup/OOM log errors; 0 kernel/icapserver OOM; 4–5 benign startup `squid_reconfigure` messages plus expected negative-test logs; `ERR_ICAP_FAILURE` template 7,712 B SHA-256 `bee969c3…54b8` = repo source; `/opt/eblocker-network/bin/arp_read` 18,792 B SHA-256 `eb305432…6866` with `1/%02x%02x%02x%02x%02x%02x/%s`, `dhcp:in`, `arpread.service` active/enabled |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, eblocker-lists-version, qemu-guest-agent, networking, arpread, arpwrite, tor@eblocker active; listeners 3000/3443 (Java), 8080/3128/3130 (Squid), 5300 tcp/udp (CoreDNS), 127.0.0.1:5354 tcp/udp (Unbound), 127.0.0.1:3129 (TLS forwarder), 127.0.0.1:7443 (certvalidator), 6379 (Redis); `NRestarts=0`/`ExecMainStatus=0` for icapserver, Squid, Certvalidator, CoreDNS, Unbound and TLS forwarder; `unbound-checkconf` OK and root trust anchor present; TLS forwarder `127.0.0.1:3129` only, `-fingerprint chrome`, `GOMEMLIMIT=128MiB`, `Before=squid.service` |
| Lists / APT | Redis `lists-version=20261222174054` equals package timestamp; UI shows app `4.4.1`, lists version `2026-12-22-17-40-54`, `No updates available`; `apt-get update` exit 0 pre/post, `Installed == Candidate` and expected versions for app `4.4.1.20261222173649`/CoreDNS 0.9-7/lists 20261222174054/Unbound/Squid/network-tools, `dist-upgrade` simulation empty (`0 upgraded, 0 newly installed, 0 to remove and 0 not upgraded`), `squid -k parse` exit 0; host APT repo `gpgv` OK, binary-amd64/arm64 9 packages each, 12 local/pool files byte-identical, local CA + ZeroSSL endpoints HTTP 200 `verify=0` |
| HTTPS Shield API / UI and 4.4.1 UI | **PASS** pre/post: defaults `OFF/false/OFF`; **14/14** invalid requests HTTP 400 with unchanged values/Redis keys; `STRICT/true/STRICT` persisted across a real reboot, reset to `OFF/false/OFF` final in API, Redis and guest state (`https_shield_reset_off=true`); UI `#!/https/shield` with 3 feature cards EN/DE, defaults OFF, activation via UI, reload persistence and reset; Splash/Message-Center `eBlockerOS Release 4.4.1` EN/DE with three 4.4.1 highlights (Twitch KPSDK auth exemption, AutoTrustApp repeated TLS resets, tracking-link/EICAR fix) and link `v4.4.1` (no old 4.4.0/4.3.x text/link); navigation **42/42** pre/post incl. `admin-https-shield`; functional UI **6/6** pre/post; UI style/diagnosis **6/6**; API smoke 13/13 pre/post/final (`projectVersion=4.4.1`, `listsPacketVersion=20261222174054`, setup/localMode + FAMLFT, 14 filterlists, 19 blockers, 5 devices incl. test device in overlay only, amd64/2 cores); E2E **20 passed, 1 skipped, 0 failed**; no console/HTTP errors |
| 4.4.1 fixes and HTTPS Shield live checks | **48/48 PASS pre and 48/48 post** via real Squid/ICAP/TLS-forwarder: Twitch KPSDK exemption (15 STANDARD + 17 STRICT checks; exact `k.twitchcdn.net` `/<uuid>/<uuid>/(p.js|ips.js|mfc|fp|tl)` requests with HTTPS `m.twitch.tv`/`passport.twitch.tv` auth or origin-only referer and matching Origin allowed; other third-party scripts, wrong host/subdomain/path/referer/origin/kind and Arkose blocked; fingerprint-header removal and STANDARD vs. STRICT Cookie/Set-Cookie rules unchanged); rendered HTML EICAR page (`text/html`, no attachment) returns HTTP 200 original content in STANDARD/STRICT, HTML attachment and binary EICAR remain blocked, benign PDF allowed (8 checks); ForwardDecision PASS live flow: blocked EICAR attachment -> SVG `/redirect/prepare` -> 301 dashboard UUID -> `/redirect/PASS/<uuid>` -> 301 original URL -> **HTTP 200 original EICAR content**, no new UUID/loop, next request blocked again (one-time approval); AutoTrustApp via real service path/synthetic `eblkr:` cache log format: single reset remains pending, two resets in the same second counted as two occurrences and `gql.twitch.tv` whitelisted, blocked `googleads.g.doubleclick.net` guard not whitelisted, then module/recording restored. Temporary test origin/TLS/CA/hosts/loopback alias removed, guest cleanup PASS |
| Regression (pre/post) | API smoke **13/13**; CoreDNS 0.9-7 NXDOMAIN canary/providers **6/6**; port-853 IPv4/IPv6 firewall rules; Secure DNS **14/14** (12/12 invalid configs HTTP 400); TLS-forwarder **15/15** and live 200/400; `ERR_ICAP_FAILURE` template unchanged; filter smoke **15/15** pre/post (fresh 4.4.1 OpenPhish domain `verification-network-center.vercel.app`; see note); ICAP OPTIONS **300/300** pre/post (3×100; 32 dedicated `icap-transaction-*` threads, 0 event-loop TLS-forwarder stacks, 0 `RejectedExecutionException`; pre p95 17.79/5.05/4.72 ms, post p95 39.85/6.46/7.22 ms; all p95 < 500 ms/max < 2000 ms); Backup v7 **12/12** (format 7/schema 48, 12 entries, verify/negative password handling); `arp_read` DHCP option 12 broadcast captured pre/post; UI/E2E pass |
| Real reboot / persistence | boot ID `8a176da9-81a3-4422-ab4c-68bd9c681fc3` -> `ef8ea4cd-cb8d-4903-b7b8-51e92ef7a716`; QGA ready **13.57 s**, relay restart **14.18 s**, HTTP 200 **38.30 s**, HTTPS 200 **62.63 s**, systemd running/0 failed/core complete 2× **62.92 s**; post-reboot firstboot **20/20**, 0 failed units, `unbound-resolvconf` masked/inactive, 0 OOM/NRestarts; packages/lists/services/listeners unchanged, 9 SSL key files hashes/modes identical pre/post (allEqual=true), DNS baseline `custom` `[1.1.1.1, 9.9.9.9]`, HTTPS Shield `STRICT/true/STRICT` persisted (then reset OFF), all post-reboot feature/regression checks pass; final cleanup removed loopback alias/temp files, `/etc/hosts` and CA bundle byte-identical to clean state, no lab leaks; overlay/VM/work dirs purged, base image hash unchanged |

Notes/limits for this run:

- **Build script version guard:** `tools/vm/build-vm-image.sh` documents
  `^4.4.1.<timestamp>` in its help text but its guard still checked
  `^4\.4\.0\.[0-9]{14}$` at HEAD `3082f6fd`; the first build attempt failed
  after package installation at that check (`build/vm-build.attempt1-regex-failure.log`).
  The repo was not changed; the successful build used a byte-identical
  temporary copy outside the repository with only that guard updated to
  `^4\.4\.1\.`, removed afterwards. Follow-up in the repository is
  recommended.
- **OpenPhish test domain rotated:** the 4.4.0 test domain
  `verification-workflow-center.vercel.app` is no longer in the fresh 4.4.1
  lists package; the smoke uses the current OpenPhish domain
  `verification-network-center.vercel.app` and the same strict HTTP/HTTPS
  `303` + `EBLKR_BLOCKED_MALWARE` + `Phishing: OpenPhish` assertions (15/15
  pre and post, no assertion weakened).
- **AutoTrustApp test path:** repeated TLS resets were exercised via the
  documented Squid `cache.log` `eblkr:` format through the real
  `SquidCacheLogReader`/`SquidWarningService`/`AutoTrustAppService`
  processing (single pending, same-second repeat -> whitelist, blocked-domain
  guard, restore); the release unit tests (`AutoTrustAppResetEvidenceTest`)
  cover the class, and VM 106 additionally ran the live HTTPS reset test.
- **Feature limits (4.4.1):** Twitch KPSDK exemption is intentionally narrow
  (exact `k.twitchcdn.net`, UUID/KPSDK path/kind pairs, `m.twitch.tv`/
  `passport.twitch.tv` auth referer, Origin consistency; Arkose and
  `www.twitch.tv` remain blocked; fail-closed on path change). A single TLS
  reset remains pending (not definitive pinning evidence; guards/thresholds/
  bloom filter unchanged). Rendered HTML is not EICAR-scanned (HTML
  attachments/non-HTML still are); blocked top-level downloads still use the
  tracking-link warning copy; separate ICAP RESP MOD fallback transactions
  can still lose the one-time PASS decision.
- **Expected log messages:** 4–5 harmless `squid_reconfigure` startup lines;
  raw `logErrorCount` rises from 5 pre to 33/34/48 due to intentional
  negative tests (HTTPS Shield 14, Secure DNS 12, backup wrong password,
  further 400s). Categories `failedToLoad`, `missingFilterResource`,
  `failedUpdateMalware`, `updatesFailed`, `failedBackupRedis`, `oom` and
  `rejectedExecution` are all 0, as are kernel/icapserver OOM and failed
  units.
- **Not separately repeated:** optional 4.3.2 DHCP hostname scripts;
  `arp_read` DHCP option 12 pre/post passed and DHCP function is unchanged.
- **Not in scope:** full 4.2 fresh matrix, destructive update install, backup
  restore (export/upload/verify only), password/factory reset, real
  LAN/TAP/bridge client routing, VPN/Tor/Mobile/cloud registration and
  ARM64/RPi execution (RPi separately). VM 106, Tryout VM, Docker test
  device and APT container were not touched.
- **No secrets:** keystore/JWT/SSL files only as SHA-256/modes; admin
  tokens/passwords never output or stored; backup test file deleted;
  test-CA/server keys existed only in the deleted work dir; evidence secret
  scan clean.

## Historical 4.4.0 verification

Historical record for the final 4.4.0 release; superseded by the 4.5.0
verification and the historical 4.4.1 verification above.
The 4.4.0 VM artifacts were removed after final 4.4.1 verification (their
pre-cleanup listing and the pre-task context manifest are preserved under
`/var/lib/eblocker-vm/evidence/4.4.1/vm-image-final/build/`); 4.2.0 VM/RPi
artifacts and the 4.4.0 RPi image were retained at that time (the 4.4.0 RPi
image was later removed in the 4.5.0 retention cleanup).

### Build and artifacts

| Item | Value |
| --- | --- |
| Main/backend/UI packages | `4.4.0.20261222054000` (icapserver, ui, baseconfig, certificate-validator, `all`) |
| Lists package | `eblocker-lists 3.1.0~daily+20261222054534` (`all`) |
| Native/external packages | `eblocker-coredns 0.9-7` (amd64+arm64), `eblocker-network-tools 2.4.5` (amd64+arm64), `eblocker-squid`/`eblocker-squid-common 7.2-2` — 12 release `.deb` assets + `SHA256SUMS` |
| New VM dependencies | `unbound 1.17.1-2+deb12u4`, `unbound-anchor 1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1` |
| Git checkout | `main` at `312f40e8bf64a15efe05cf1d1b982d46567b0e51`; release tag `v4.4.0` on `312f40e8` |
| Release build note | GitHub Actions Release workflow run `50982553719` built and published `v4.4.0` artifact-free through a temporary staging draft release and cleanup (all jobs green including Publish + Cleanup, no Actions artifacts); Verify runs `50977625373` (CI workflow conversion), `50979680382` (features) and `50982550750` (release 4.4.0) were green (2871 Java tests, UI 513 tests in 39 files, typecheck, C 12/12, CI helper 8+5) |
| APT repository | Signed multiarch repository `https://10.0.17.138/eblocker`: `binary-amd64` and `binary-arm64` with 9 packages each (`Architectures: amd64 arm64`), app version `4.4.0.20261222054000`, CoreDNS `0.9-7`, network-tools `2.4.5`, lists `20261222054534`; `gpgv` OK (RSA key `28196AD226A85F18512B06D26C9CD2931A932182`), 12 local/pool files byte-identical, local-CA and ZeroSSL endpoints (`apt-eblocker.clawsucht.eu`, LAN and public) HTTP 200 `verify=0` |
| VM image (qcow2) | `eblocker-vm-4.4.0.20261222054000-amd64.qcow2`, 1,299,972,096 B (1.21 GiB), SHA-256 `3c14cd51d920556b449f536d6bc4a885c96fed33df7baa4543c38528243f25e7` |
| VM image (VDI) | `eblocker-vm-4.4.0.20261222054000-amd64.vdi`, 3,071,316,480 B (2.86 GiB), SHA-256 `ef2ae173903e6cbacd232b0cab062f0135288d99214cbf1da092bfb0bd28499b` |
| VM image (VMDK) | `eblocker-vm-4.4.0.20261222054000-amd64.vmdk`, 1,265,033,728 B (1.18 GiB), SHA-256 `55284e9a414cfd22f1cd6d098cf2fe34cbbc4714dd91f2a7fb998dea8bdf341b` |
| RPi images | maintained separately (see [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md)); then-current `eblocker-rpi-4.4.0.20261222054000-arm64.img.xz` 1,061,158,412 B SHA-256 `04469cc2…1713`, offline/chroot 210/210, Pi 4 live 74/74 (features 1-3 active as `STANDARD`/`true`/`STANDARD`), 4.3.2+4.2.0 retained (`rpi/SHA256SUMS` 2 lines: 4.4.0 + 4.3.2), 4.3.1 removed; no RPi image was built or modified in this VM-image task (the context folder then held the 4.4.0 and 4.2.0 RPi copies; the RPi 4.3.2 image was only under `/var/lib/eblocker-vm/images/rpi/`) |

Artifact checks: `sha256sum -c SHA256SUMS` and `qemu-img check` pass for all
three VM formats; 9 GiB virtual disk (`9663676416` bytes), standalone images
with no backing file. Artifacts are in `/var/lib/eblocker-vm/images/`;
`artifacts/README.md` and `artifacts/SHA256SUMS` then listed the release
artifacts (4 lines: VM qcow2/vdi/vmdk + RPi 4.4.0). The superseded VM build
`4.3.2.20261222033311` (`qcow2`/`vdi`/`vmdk`) was removed after the final
build passed verification; the previous `4.2.0.20261221103325` VM artifacts
(`qcow2`/`vdi`/`vmdk`) and its context qcow2 copy are retained (not deleted;
hashes in `artifacts/README.md` and
`/var/lib/eblocker-vm/evidence/4.4.0/vm-image-final/build/pre-image-hashes.txt`).
The context folder was updated for the final release: it held the final
4.4.0 qcow2, the retained 4.2.0 qcow2, the 4.4.0 RPi image, the retained
4.2.0 RPi image and a matching 4-line `SHA256SUMS` (`sha256sum -c` OK); the
superseded context copies of the 4.3.2 qcow2 and RPi 4.3.1 image were
removed. Product images were not modified by the context copy: VM 4.4.0 +
4.2.0 remained in `/var/lib/eblocker-vm/images/`, RPi 4.4.0 + 4.3.2 + 4.2.0
remained in `/var/lib/eblocker-vm/images/rpi/`.

Proxmox VM 106 (`10.0.17.90`) was updated and verified separately in
**55/55** checks (5-package update, live tests of all three HTTPS Shield
features over the real HTTPS bump/CA, regression and 0 failed units; evidence
`/var/lib/eblocker-vm/evidence/4.4.0/vm106-final/REPORT.md`); this VM-image
task did not change VM 106.

Verification evidence:

- Fresh overlay (PASS, final build `4.4.0.20261222054000`):
  `/var/lib/eblocker-vm/evidence/4.4.0/vm-image-final/REPORT.md`
- Build logs and serial log:
  `/var/lib/eblocker-vm/evidence/4.4.0/vm-image-final/build/vm-build.log`,
  `vm-build-serial.log`
- APT repository/TLS/artifact checks:
  `/var/lib/eblocker-vm/evidence/4.4.0/vm-image-final/logs/00-pre-build-checks.log`,
  `01-artifacts-check.log`, `43-cleanup-images.log`
- APT sync evidence:
  `/var/lib/eblocker-vm/evidence/4.4.0/apt-sync/sync.log`
- Release/CI evidence: `/var/lib/eblocker-vm/evidence/4.4.0/release-build/SUMMARY.md`,
  `/var/lib/eblocker-vm/evidence/4.4.0/ci-reports/`
- Separate VM 106 / Pi / RPi-image evidence:
  `/var/lib/eblocker-vm/evidence/4.4.0/vm106-final/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.4.0/rpi-final/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.4.0/rpi-image-final/REPORT.md`

### Changes included since the superseded 4.3.2 VM build `4.3.2.20261222033311`

* **Network-wide HTTPS content/header blocker (commits `c79140f6`,
  `766e5605`, `213defe8`, `0137b661`):** new global `HttpsShieldMode` (`OFF`,
  `STANDARD`, `STRICT`; default `OFF`, Redis key `https_shield_mode`, additive
  backup/restore that keeps existing settings when the field is absent) and
  API `GET/PUT /api/adminconsole/https-shield/content-blocker`
  (`{"mode":"OFF|STANDARD|STRICT"}`, HTTP 400 on invalid input). `STANDARD`
  blocks third-party scripts and removes fingerprinting headers (`Sec-CH-UA*`,
  `Device-Memory`, `Downlink`, `ECT`, `RTT`, `Save-Data`, `Viewport-Width`,
  `Width`); `STRICT` additionally blocks third-party iframes/frames/XHR/fetch
  and removes third-party `Cookie`/`Set-Cookie` headers from subresources.
  Existing filters, whitelists and top-level document navigation remain
  untouched; third-party detection fails open without context. UI: HTTPS
  settings page `HttpsShieldPage` (`#!/https/shield`) with OFF/STANDARD/STRICT
  selector and DE/EN copy. Requires HTTPS support and the eBlocker certificate
  for HTTPS traffic.
* **Experimental YouTube/Twitch and same-domain ad blocking (commits
  `4fb8f8e1`, `921c0ea1`):** new global boolean
  `https_shield_media_adblock_enabled` (default `false`, additive
  backup/restore) and API `GET/PUT
  /api/adminconsole/https-shield/media-adblock` (`{"enabled":true|false}`,
  HTTP 400 on invalid input). Blocks known YouTube/YouTube-nocookie/YouTubei
  and Twitch ad/telemetry endpoints, removes ad fields from YouTube player
  JSON (`adPlacements`, `playerAds`, `adSlots`, `adBreakHeartbeatParams`,
  `adParams`) and rewrites marked Twitch HLS stitched-ad playlists.
  Experimental best-effort: arms race with providers; server-side ad
  insertion, DRM, pinned apps, QUIC/HTTP3 or unpinned/non-bumped HTTPS are not
  covered; normal video/player/API paths are intentionally not blocked and
  Twitch playlists without explicit markers are not rewritten. UI: toggle in
  `HttpsShieldPage` with DE/EN warning; requires HTTPS support and the
  eBlocker certificate for HTTPS traffic.
* **HTTPS download and content protection (commit `d5623f90`):** new global
  `HttpsShieldDownloadProtectionMode` (`OFF`, `STANDARD`, `STRICT`; default
  `OFF`, Redis key `https_shield_download_protection_mode`, additive
  backup/restore) and API `GET/PUT
  /api/adminconsole/https-shield/download-protection`
  (`{"mode":"OFF|STANDARD|STRICT"}`, HTTP 400 on invalid input). `STANDARD`
  blocks EICAR markers, disguised executable magic bytes (PE/ELF/Mach-O),
  dangerous PowerShell encoded commands, suspicious double/hidden extensions
  and optional ClamAV `INFECTED` results; `STRICT` additionally blocks risky
  executable/installer/script downloads by extension, Content-Type or magic
  and cross-domain HTML password forms (phishing). Content scan limit is
  8 MiB (only HTTP 200 responses; larger downloads skip content scanning but
  `STRICT` extension/type rules still apply); ClamAV is optional
  (`eblocker.httpsShield.clamav.command` or
  `EBLOCKER_HTTPS_SHIELD_CLAMAV_COMMAND`, else `clamdscan`/`clamscan` on
  PATH, 5 s timeout, no mandatory dependency). Blocking uses
  `transaction.block()` without modifying content; legitimate cross-domain
  password forms (SSO/OAuth) and downloads can trigger false positives,
  especially in `STRICT`. UI: OFF/STANDARD/STRICT selector in
  `HttpsShieldPage` with DE/EN copy; requires HTTPS support and the eBlocker
  certificate for HTTPS traffic. All three switches are global and default to
  OFF.
* **Release version, UI and tests (commits `3320436c`, `312f40e8`):** project
  and package version bumped to `4.4.0`; `eblocker-ui` 4.4.0
  Splash/Release-Notes DE/EN and message-center updated for HTTPS
  content/header blocking, experimental YouTube/Twitch/same-domain media ad
  blocking and HTTPS download/content protection, with links to GitHub
  release `v4.4.0`. Tests: 2871 Java tests (2790 `eblocker-icapserver` + 81
  `eblocker-certificate-validator`, 0 failures, 0 errors, 6 pre-existing
  skipped), UI 513 tests in 39 files, clean typecheck, C 12/12 and CI helper
  tests 8+5.
* **Included from 4.3.2/4.3.1/4.3.0 (unchanged):** automatic device names
  from DHCP host names (`cfe6c863`, `ddfdb37d`, `eblocker-network-tools`
  2.4.5), CoreDNS 0.9-7 NXDOMAIN for `use-application-dns.net` and 26 curated
  DoH/DoT provider domains, IPv4/IPv6 client port-853 firewall blocking in
  FORWARD/INPUT with OUTPUT untouched, hostname-based DoT/DoH servers with
  CoreDNS bootstrap `resolver`, dashboard DNS firewall diagnosis and DNS
  status bypass hint, ICAP/TLS-forwarder event-loop isolation (32
  `icap-transaction-*` threads, 12 s body timeout/`maxBodyBytes`, streaming
  fallback; commit `f5c4064d`), UI style/pending/dialog/filter fixes with the
  self-contained `ERR_ICAP_FAILURE` template (SHA-256
  `bee969c31527f3b226afe57f9bd3e4653470b754f88d65fd661ae05ca73a54b8`,
  7,712 B; commit `6ca10243`), blocker mutation timeout 180 s (commit
  `62e3e439`), CoreDNS 0.9-6 `unbound-resolvconf` mask/`RESOLVCONF=false`,
  invalid Secure-DNS HTTP 400, DNSSEC/Unbound/DoT/DoH live, upstream
  TLS/HTTP2 forwarder (PR #522), filter engine (PRs #517/#518) and domain rule
  parity (PR #521).

### Fresh overlay verification (PASS, final build `4.4.0.20261222054000`)

Evidence: `/var/lib/eblocker-vm/evidence/4.4.0/vm-image-final/REPORT.md`
(disposable overlay `vm440fin-20261222`, 4096 MiB RAM, 2 vCPU, base image
read-only, QEMU user-mode networking, base port 26400, MAC
`52:54:00:eb:d9:01`; overlay/VM stopped and purged afterwards; base image hash
unchanged `bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`;
VM 106, Tryout VM, test-device container and APT container were not changed by
this VM-image task; all checks shown here ran on the disposable overlay; VM 106,
Pi 4 and RPi image were verified in separate runs).

| Area | Result |
| --- | --- |
| First boot / packages / runtime | **21/21** first-boot checks pre-reboot and **20/20** post-reboot; guest-state invariants **78/78** pre/pre-reboot/post and **79/79** final; systemd `running`, **0 failed units**; 407 installed packages; app `4.4.0.20261222054000` (4), `eblocker-lists 3.1.0~daily+20261222054534`, CoreDNS `0.9-7`, Unbound/Unbound-Anchor `1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1`, Squid `7.2-2`, network-tools `2.4.5`; `unbound-resolvconf` **masked/inactive** (`Result=success`, `UnitFileState=masked`), `/etc/default/unbound` = `RESOLVCONF=false`; first-boot keystore unit `active/exited` pre and `inactive/dead` post; root locked, no sshd/cloud-init/netplan/build user, 0 authorized_keys, eth0 DHCP; `/etc/issue` `eBlocker OS 4.4.0.20261222054000`; APT source `https://10.0.17.138/eblocker`, 0 lab address leaks; Java `-Xmx2000m`/`FORK`/`ExitOnOutOfMemoryError`; only `eblocker-crypto-2.9.8.jar` (71,674 B SHA-256 `ece4dd197f7c5521dbba9ff6a441e3f8e15d776f2560b039bb233d413867f816`, matching the 4.4.0 package); `ipset malware` 22,748; Redis `lists-version=20261222054534`, pub/sub `arp:in`/`ip6:in`/`features:in`/`dhcp:in` 1/1/1/1; 0 `failed to load`/missing filter/malware-update/updates-failed/backup/OOM log errors; 0 kernel/icapserver OOM; 5 benign startup `squid_reconfigure` messages pre and 6 post plus expected negative-test logs; `ERR_ICAP_FAILURE` template 7,712 B SHA-256 `bee969c3…54b8` = repo source; `/opt/eblocker-network/bin/arp_read` 18,792 B SHA-256 `eb305432…6866` with `1/%02x%02x%02x%02x%02x%02x/%s`, `dhcp:in`, `arpread.service` active/enabled |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, eblocker-lists-version, qemu-guest-agent, networking, arpread, arpwrite, tor@eblocker active; listeners 3000/3443 (Java), 8080/3128/3130 (Squid), 5300 tcp/udp (CoreDNS), 127.0.0.1:5354 tcp/udp (Unbound), 127.0.0.1:3129 (TLS forwarder), 127.0.0.1:7443 (certvalidator), 6379 (Redis); `NRestarts=0`/`ExecMainStatus=0` for icapserver, Squid, Certvalidator, CoreDNS, Unbound and TLS forwarder; `unbound-checkconf` OK and root trust anchor present; TLS forwarder `127.0.0.1:3129` only, `-fingerprint chrome`, `GOMEMLIMIT=128MiB`, `Before=squid.service` |
| Lists / APT | Redis `lists-version=20261222054534` equals package timestamp; UI shows app `4.4.0`, lists version `2026-12-22-05-45-34`, `No updates available`; `apt-get update` exit 0 pre/post, `Installed == Candidate` and expected versions for app/CoreDNS 0.9-7/lists 20261222054534/Unbound/Squid/network-tools, `dist-upgrade` simulation empty (`0 upgraded, 0 newly installed, 0 to remove and 0 not upgraded`), `squid -k parse` exit 0; host APT repo `gpgv` OK, binary-amd64/arm64 9 packages each, 12 local/pool files byte-identical, local CA + ZeroSSL endpoints HTTP 200 `verify=0` |
| HTTPS Shield API / UI | **PASS** pre/post: defaults `OFF/false/OFF`; **14/14** invalid requests HTTP 400 with unchanged values/Redis keys; `STRICT/true/STRICT` persisted across a real reboot, reset to `OFF/false/OFF` final in API, Redis and guest state (`https_shield_reset_off=true`); UI `#!/https/shield` with 3 feature cards EN/DE, defaults OFF, activation via UI, reload persistence and reset; Splash/Message-Center `eBlockerOS Release 4.4.0` EN/DE with three HTTPS Shield highlights and link `v4.4.0` (no old 4.3.x text/link); navigation **42/42** pre/post incl. `admin-https-shield`; functional UI **6/6** pre/post; UI style/diagnosis **6/6**; API smoke 13/13 pre/post/final (`projectVersion=4.4.0`, `listsPacketVersion=20261222054534`, setup/localMode + FAMLFT, 14 filterlists, 19 blockers, 6 devices incl. stray overlay test device, amd64/2 cores); E2E **20 passed, 1 skipped, 0 failed**; no console/HTTP errors |
| HTTPS Shield live tests | **48/48 PASS pre and 48/48 post** via temporary HTTPS origin -> Squid `127.0.0.1:8080` -> ICAP -> TLS-forwarder: **21** content/header checks (OFF/STANDARD/STRICT; third-party script/frame/XHR blocked per mode, fingerprint headers removed, third-party `Cookie`/`Set-Cookie` stripped in STRICT, first-party/top-level preserved), **10** media-adblock checks (YouTube ad/telemetry endpoints blocked, YouTube player JSON ad fields removed while streaming/UTF-8 metadata retained, marked Twitch HLS stitched-ad segments/DATERANGE removed, normal playlists unchanged), **17** download/content-protection checks (EICAR, PE/ELF magic, PowerShell encoded command, double extension; STRICT `.exe`/installer/cross-domain password form; legitimate PDF/TXT/HTML/`setup.exe` in STANDARD and same-domain form allowed; 8 MiB boundary and large-file skip). Temporary test origin/TLS/CA/hosts removed, host/CA hashes restored (`shield-guest-cleanup-*-*.json` `pass=true`) |
| Regression (pre/post) | API smoke **13/13**; CoreDNS 0.9-7 NXDOMAIN canary/providers **6/6**; port-853 IPv4/IPv6 firewall rules; Secure DNS **14/14** (12/12 invalid configs HTTP 400); TLS-forwarder **15/15** and live 200/400; `ERR_ICAP_FAILURE` template unchanged; filter smoke **15/15** pre/post; ICAP OPTIONS **300/300** pre/post (3×100; 32 dedicated `icap-transaction-*` threads, 0 event-loop TLS-forwarder stacks, 0 `RejectedExecutionException`; pre p95 15.07/9.58/9.42 ms, post p95 6.24/4.46/14.97 ms); Backup v7 **12/12** (format 7/schema 48, 12 entries, verify/negative password handling); `arp_read` DHCP option 12 broadcast captured pre/post; UI/E2E pass |
| Real reboot / persistence | boot ID `c699e100-0543-480a-b5e5-f54dcf193cd1` -> `dce92436-274e-4da7-829e-e9edddc80527`; QGA ready **20.62 s**, relay restart **25.45 s**, HTTP 200 **51.89 s**, HTTPS 200 **79.10 s**, systemd running/0 failed/core complete 2× **79.44 s**; post-reboot firstboot **20/20**, 0 failed units, `unbound-resolvconf` masked/inactive, 0 OOM/NRestarts; packages/lists/services/listeners unchanged, 9 SSL key files hashes/modes identical pre/post (allEqual=true), DNS baseline `custom` `[1.1.1.1, 9.9.9.9]`, HTTPS Shield `STRICT/true/STRICT` persisted (then reset OFF), all post-reboot feature/regression checks pass; final cleanup removed loopback alias/temp files, `/etc/hosts` and CA bundle byte-identical to clean state, no lab leaks; overlay/VM/work dirs purged, base image hash unchanged |

Notes/limits for this run:

- **HTTPS Shield test harness:** the first live-test attempt failed because
  the test domains initially pointed to RFC1918 `10.0.2.2` (Squid skipped
  ICAP via `localnetDst`) and the certvalidator required a CRLDP/CRL for the
  temporary test CA; the setup was changed to public TEST-NET
  `198.51.100.10` with CRLDP/CRL and a Squid restart. Afterwards all 48
  checks passed pre and post; this was a test-harness issue, not an image
  defect, and the setup was fully removed.
- **`youtubei.googleapis.com` vs. `www.youtube.com`:** the live `ad_break`
  test used `www.youtube.com/youtubei/v1/player/ad_break` because
  `youtubei.googleapis.com` is in the existing Squid SSL-domain whitelist
  (`.googleapis.com`) and is intentionally spliced (not bumped through ICAP).
  The rule is implemented for both hosts; the `www.youtube.com` path was
  verified live.
- **Stray overlay test device:** an initial `device-ensure` additionally
  created `device:52550a000032` (`52:55:0a:00:00:32`, no IP, offline), which
  remained in the device list after DELETE; the API smoke therefore reports
  6 devices (test device + 4 existing + stray). Tests were unaffected; the
  overlay was deleted and the shipped image contains no test device.
- **Expected log messages:** 5 harmless `squid_reconfigure` startup lines pre
  and 6 post, plus HTTP-400 errors from intentional negative tests (HTTPS
  Shield 14, Secure DNS 12, backup wrong password). Categories
  `failedToLoad`, `missingFilterResource`, `failedUpdateMalware`,
  `updatesFailed`, `failedBackupRedis`, `oom` and `rejectedExecution` are all
  0, as are kernel/icapserver OOM and failed units.
- **Feature limits:** HTTPS Shield requires HTTPS support and the eBlocker
  certificate; media ad blocking is best-effort (no server-side ads, DRM,
  pinned apps, QUIC/HTTP3, non-bumped HTTPS; Twitch only with explicit
  markers); download/content protection scans up to 8 MiB (larger files skip
  content scanning, STRICT extension/header/magic policy still applies),
  ClamAV is optional/not installed, phishing-form detection is conservative
  and can false-positive on cross-domain SSO; feature 1 never blocks
  top-level document navigation.
- **Not separately re-run:** the optional 4.3.2 DHCP hostname scripts
  (`dhcp_hostname_pre/post`) were not run in this overlay pass; the
  `arp_read` DHCP option 12 capture passed pre/post and the 4.3.2 DHCP
  feature was unchanged.
- **Scope not re-run:** full 4.2 fresh matrix, destructive update install,
  backup restore (export/upload/verify only), password/factory reset, real
  LAN/TAP/bridge client routing, VPN/Tor/Mobile/cloud registration and
  ARM64/RPi execution (RPi separately). VM 106, Tryout VM, test-device and
  APT containers were not changed by this VM-image task; read-only Docker
  inspection confirmed the lab containers running.
- **No secrets:** keystore/JWT/SSL files only as SHA-256/modes; admin
  tokens/passwords never output or stored; backup test file deleted
  immediately; test CA/server keys existed only in the deleted work dir;
  evidence secret scan clean.

## Historical 4.3.2 verification

Historical record for the 4.3.2 release; superseded by the 4.5.0 verification
and the historical 4.4.1/4.4.0 subsections above.

### Build and artifacts

| Item | Value |
| --- | --- |
| Main/backend/UI packages | `4.3.2.20261222033311` (icapserver, ui, baseconfig, certificate-validator, `all`) |
| Lists package | `eblocker-lists 3.1.0~daily+20261222033336` (`all`) |
| Native/external packages | `eblocker-coredns 0.9-7` (amd64+arm64), `eblocker-network-tools 2.4.5` (amd64+arm64), `eblocker-squid`/`eblocker-squid-common 7.2-2` — 12 release `.deb` assets + `SHA256SUMS` |
| New VM dependencies | `unbound 1.17.1-2+deb12u4`, `unbound-anchor 1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1` |
| Git checkout | `main` at `013685ea`; release tag `v4.3.2` on `013685ea`; this VM-image build/verification task made no repo push/tag/image/lab changes |
| Release build note | GitHub Actions `Verify` run `50965371365` built/tested green including 12/12 C parser tests, but test-report upload failed with `Artifact storage quota has been hit`; `Release packages` run `50965373777` hit the same quota at `Upload native packages` and skipped Publish, so the release assets were built/published locally (as for 4.3.1) |
| APT repository | Signed multiarch repository `https://10.0.17.138/eblocker`: `binary-amd64` and `binary-arm64` with 9 packages each (`Architectures: amd64 arm64`), app version `4.3.2.20261222033311`, CoreDNS `0.9-7`, network-tools `2.4.5`, lists `20261222033336`; `gpgv` OK (RSA key `28196AD226A85F18512B06D26C9CD2931A932182`), 12 local/pool files byte-identical, local-CA and ZeroSSL endpoints (`apt-eblocker.clawsucht.eu`, LAN and public) HTTP 200 `verify=0` |
| VM image (qcow2) | `eblocker-vm-4.3.2.20261222033311-amd64.qcow2`, 1,345,847,296 B (1.25 GiB), SHA-256 `66973b779d62d5db78f79d814a53843ef5c83926ae31433723d86bf046f755ac` |
| VM image (VDI) | `eblocker-vm-4.3.2.20261222033311-amd64.vdi`, 3,144,716,800 B (2.93 GiB), SHA-256 `4ada3774035da7b05357e9ce251d54e91d628249e51869e6d9f73cb612390fd9` |
| VM image (VMDK) | `eblocker-vm-4.3.2.20261222033311-amd64.vmdk`, 1,312,660,992 B (1.22 GiB), SHA-256 `056346699e293615be306416710f8e898a56c1cc190934fd1c32753c220db52b` |
| RPi images | maintained separately (see [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md)); then-current `eblocker-rpi-4.3.2.20261222033311-arm64.img.xz` 1,063,147,576 B SHA-256 `50b81aa5…6c92`, offline/chroot 204/204, Pi 4 live 62/62, 4.3.1+4.2.0 retained (`rpi/SHA256SUMS` 2 lines); no RPi image was built or modified in this VM-image task (the context folder then kept the RPi 4.3.1 and 4.2.0 copies; the RPi 4.3.2 image is only under `/var/lib/eblocker-vm/images/rpi/`) |

Artifact checks: `sha256sum -c SHA256SUMS` and `qemu-img check` pass for all
three VM formats; 9 GiB virtual disk (`9663676416` bytes), standalone images
with no backing file. Artifacts are in `/var/lib/eblocker-vm/images/`;
`artifacts/README.md` and `artifacts/SHA256SUMS` then listed the current
release artifacts. The superseded VM build `4.3.1.20261221225203`
(`qcow2`/`vdi`/`vmdk` + chat-context qcow2 copy) was removed after the final
build passed verification; the previous `4.2.0.20261221103325` VM artifacts
(`qcow2`/`vdi`/`vmdk`) and its context qcow2 copy were retained (not deleted;
hashes in `artifacts/README.md` and
`/var/lib/eblocker-vm/evidence/4.3.2/vm-image-final/build/pre-image-hashes.txt`).
The context folder then held the new final 4.3.2 qcow2, the retained 4.2.0 qcow2,
the RPi 4.2.0 image, the retained RPi 4.3.1.20261221225203 image and a
matching 4-line `SHA256SUMS` (`sha256sum -c` OK).

Verification evidence:

- Fresh overlay (PASS, final build `4.3.2.20261222033311`):
  `/var/lib/eblocker-vm/evidence/4.3.2/vm-image-final/REPORT.md`
- Build logs and serial log:
  `/var/lib/eblocker-vm/evidence/4.3.2/vm-image-final/build/vm-build.log`,
  `vm-build-serial.log`
- APT repository/TLS/artifact checks:
  `/var/lib/eblocker-vm/evidence/4.3.2/vm-image-final/logs/00-pre-build-checks.log`,
  `01-artifacts-check.log`, `43-cleanup-images.log`
- APT sync evidence:
  `/var/lib/eblocker-vm/evidence/4.3.2/apt-sync/sync.log`

### Changes included since the superseded 4.3.1 VM build `4.3.1.20261221225203`

* **Automatic device names from DHCP host names (commits `cfe6c863`,
  `ddfdb37d`, `eblocker-network-tools` 2.4.5):** `arp_read` parses DHCP
  option 12 client host names (with option-overload handling and bounds
  checks) and publishes them hex-encoded as a third token on Redis `dhcp:in`.
  The backend decodes and sanitizes the host name (UTF-8 validation, control
  characters removed, whitespace collapsed, max. 64 characters), caches names
  for devices that do not exist yet (`PendingDeviceNames`), and names new
  devices like their router DHCP host name with unique `(2)`, `(3)`, ...
  suffixes for duplicates. Existing devices whose name is still automatically
  generated (`Device (No. N)`, `Gerät (No. N)` or `<vendor> (No. N)`) are
  renamed; manual names and names already assigned from DHCP stay protected.
  `Device.nameSource` (`DEFAULT`, `DHCP`, `MANUAL`) is persisted and handled
  by device creation, controller updates and backup/restore.
* **Release version and UI (commits `b6d19aed`, `013685ea`):** project and
  package version bumped to `4.3.2` and `eblocker-network-tools` to `2.4.5`;
  `eblocker-ui` 4.3.2 Splash/Release-Notes DE/EN and message-center updated
  for automatic device names from DHCP host names, renaming/protecting names
  and network-tools 2.4.5, with links to GitHub release `v4.3.2`.
* **Included from 4.3.1 (unchanged):** CoreDNS 0.9-7 NXDOMAIN for
  `use-application-dns.net` and 26 curated DoH/DoT provider domains, IPv4/IPv6
  client port-853 firewall blocking in FORWARD/INPUT with output untouched,
  hostname-based DoT/DoH servers with CoreDNS bootstrap `resolver`,
  dashboard DNS firewall diagnosis and DNS status bypass hint, Splash/Release
  Notes 4.3.1 naming CoreDNS 0.9-7, ICAP/TLS-forwarder event-loop isolation
  (32 `icap-transaction-*` threads, 12 s body timeout/`maxBodyBytes`,
  streaming fallback; commit `f5c4064d`), UI style/pending/dialog/filter fixes
  with the self-contained `ERR_ICAP_FAILURE` template (SHA-256
  `bee969c31527f3b226afe57f9bd3e4653470b754f88d65fd661ae05ca73a54b8`,
  7,712 B; commit `6ca10243`), blocker mutation timeout 180 s (commit
  `62e3e439`), CoreDNS 0.9-6 `unbound-resolvconf` mask/`RESOLVCONF=false`,
  invalid Secure-DNS HTTP 400, DNSSEC/Unbound/DoT/DoH live, upstream
  TLS/HTTP2 forwarder (PR #522), filter engine (PRs #517/#518) and domain rule
  parity (PR #521).

### Fresh overlay verification (PASS, final build `4.3.2.20261222033311`)

Evidence: `/var/lib/eblocker-vm/evidence/4.3.2/vm-image-final/REPORT.md`
(disposable overlay `vm432fin-20261222`, 4096 MiB RAM, 2 vCPU, base image
read-only, QEMU user-mode networking, base port 26400, MAC
`52:54:00:eb:d9:01`; overlay/VM stopped and purged afterwards; base image hash
unchanged `bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`;
VM 106, Tryout VM, test-device container and APT container were not changed by
this VM-image task; all checks shown here ran on the disposable overlay).

| Area | Result |
| --- | --- |
| First boot / packages / runtime | **21/21** first-boot checks pre-reboot and **20/20** post-reboot; systemd `running`, **0 failed units**; 407 installed packages; app `4.3.2.20261222033311` (4), `eblocker-lists 3.1.0~daily+20261222033336`, CoreDNS `0.9-7`, Unbound/Unbound-Anchor `1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1`, Squid `7.2-2`, network-tools `2.4.5`; `unbound-resolvconf` **masked/inactive** (`Result=success`, `UnitFileState=masked`), `/etc/default/unbound` = `RESOLVCONF=false`; first-boot keystore unit `active/exited` pre and `inactive/dead` post; root locked, no sshd/cloud-init/netplan/build user, 0 authorized_keys, eth0 DHCP; `/etc/issue` `eBlocker OS 4.3.2.20261222033311`; APT source `https://10.0.17.138/eblocker`, 0 lab address leaks; Java `-Xmx2000m`/`FORK`/`ExitOnOutOfMemoryError`; only `eblocker-crypto-2.9.8.jar` (SHA-256 `9bb9867f…9ef6`, matching the 4.3.2 package); `ipset malware` 22,748; Redis `lists-version=20261222033336`, pub/sub `arp:in`/`ip6:in`/`features:in`/`dhcp:in` 1/1/1/1; 0 `failed to load`/missing filter/malware-update/updates-failed/backup/OOM log errors; 0 kernel/icapserver OOM; 5 benign startup `squid_reconfigure` messages plus expected negative-test logs |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, eblocker-lists-version, qemu-guest-agent, networking, arpread, arpwrite, tor@eblocker active; listeners 3000/3443 (Java), 8080 (Squid), 5300 tcp/udp (CoreDNS), 127.0.0.1:5354 tcp/udp (Unbound), 127.0.0.1:3129 (TLS forwarder), 6379 (Redis); `NRestarts=0`/`ExecMainStatus=0` for icapserver, CoreDNS, Unbound and TLS forwarder; `/opt/eblocker-network/bin/arp_read` 18,792 B SHA-256 `eb3054323800aeee94cfb7e8e5c0eb8458bf5ac7f6ecb661f875b75a4d306866` with `1/%02x%02x%02x%02x%02x%02x/%s` and `dhcp:in`, `arpread.service` active/enabled; `ERR_ICAP_FAILURE` template SHA-256 `bee969c3…54b8` (7,712 B) = repo source; root trust anchor and `unbound-checkconf` OK |
| Lists / APT | Redis `lists-version=20261222033336` equals package timestamp; UI shows app `4.3.2`, lists version `2026-12-22-03-33-36`, `No updates available`; `apt-get update` exit 0 pre/post, `Installed == Candidate` and expected versions for app/CoreDNS 0.9-7/lists 20261222033336/Unbound/Squid/network-tools, `dist-upgrade` simulation empty (`0 upgraded, 0 newly installed, 0 to remove and 0 not upgraded`), `squid -k parse` exit 0; host APT repo `gpgv` OK, binary-amd64/arm64 9 packages each, 12 local/pool files byte-identical, local CA + ZeroSSL endpoints HTTP 200 `verify=0` |
| DHCP device names (4.3.2) | **PASS** pre/post: service-path test verified manual `VM Test Device` (`nameSource=MANUAL`) unchanged by DHCP host name; new Device A got DHCP name `OpenCode-DHCP-Test`/`DHCP` and a second host name did not overwrite it; DHCP host name arriving before ARP for Device B was held in the pending cache and produced `OpenCode-DHCP-Test (2)`/`DHCP`; after QGA reboot all three names/sources persisted and new post-reboot DHCP broadcasts changed neither DHCP nor manual names. Real `arp_read` DHCP option 12 broadcast captured via temporary veth pre/post with payload `1/52550a0002ee/417270526561642d4f7074696f6e31322d54657374` (veth/test process removed) |
| CoreDNS 0.9-7 NXDOMAIN canary/providers | **PASS** pre/post: Corefile `template ANY ANY use-application-dns.net` and 26-provider `template ANY ANY` block ordered before HTTPS/SVCB templates and `cache 30`; canary NXDOMAIN for A/AAAA/HTTPS/SVCB/TXT/ANY in IN/CH and ANY-class; canary + provider subdomains NXDOMAIN; all 26 curated provider domains NXDOMAIN (empty answers); normal `example.com` A resolves (3 answers, AD=true) and HTTPS/SVCB return NOERROR (not NXDOMAIN) |
| Port-853 firewall rules | **PASS** pre/post: IPv4 `iptables-save -t filter` and IPv6 `ip6tables-save -t filter` contain in `FORWARD` and `INPUT` TCP `--dport 853 -j REJECT --reject-with tcp-reset` and UDP `--dport 853 -j REJECT --reject-with icmp[6]-port-unreachable`, ordered before ACCEPT rules; `OUTPUT` contains no port-853 rules (live DoT/DoH upstream tests pass) |
| UI / API smoke | Navigation **41/41** routes pre/post; functional UI **6/6** pre/post (update check `No updates available`, license EN/DE, devices list, HTTPS status, network settings, controlbar pause/resume); license/update EN/DE show 4.3.2 and lists `2026-12-22-03-33-36`; API smoke pass pre/post/final (`projectVersion=4.3.2`, `listsPacketVersion=20261222033336`, setup/localMode + FAMLFT, 14 filterlists, 19 blockers, 5 devices initially/7 after DHCP test devices, amd64/2 cores); Splash/Message-Center `eBlockerOS Release 4.3.2` EN/DE with automatic device names/network-tools 2.4.5 and link `v4.3.2` (no old 4.3.1 texts); DNS status bypass hint; dashboard DNS diagnosis auto-expands 3 causes; Secure-DNS UI; style checks (56×56 px filter icon, 20×20 px spinner, flush pending/boot cards, dialog 21.6 px/0 px/full backdrop/Escape); ERR_ICAP_FAILURE rendered desktop/mobile/dark; E2E **20 passed, 1 skipped, 0 failed** (expected legacy token epoch skip); no console/HTTP errors |
| Secure DNS validation + live | **PASS** pre/post: **14/14** checks (12/12 invalid configs -> HTTP 400 with message and unchanged config; plain DNSSEC, DoT IP and DoH IP live `AD=true` + bogus SERVFAIL; DoT/DoH hostname configs with Corefile `tls_servername` and non-loopback bootstrap `resolver`; `unbound-checkconf` OK); baseline custom DNS `[1.1.1.1, 9.9.9.9]` restored after each run (`resolver_custom`, cache flush 200) |
| TLS forwarder / Filter smoke / Backup v7 | TLS forwarder active/enabled, loopback `127.0.0.1:3129` only, dispatcher + static amd64/arm64 binaries, unit `Before=squid`, memory limits, `-fingerprint chrome`; live `X-eBlocker-Forward-URL: https://example.com/` -> HTTP 200 `Example Domain`, invalid URL -> 400 `X-Eblocker-Proxy-Error: 1`, journal err 0. Filter smoke **15/15** pre/post (M1 4/4, originals 3/3, tracker subresources 3/3, surrogate 1/1, #516 4/4; loopback alias removed). Backup v7 pre/post PASS: export/download/upload 200, verify correct 200 `warnings=[]`, wrong password 400 `invalid_password`, no import, `eBlocker-Backup-Version: 7`, `Schema-Version: 48`, 12 entries, temp backup deleted |
| ICAP OPTIONS stability / threads | **300/300** `ICAP/1.0 200 OK` pre and **300/300** post (3 passes × [20 sequential + 80 concurrent] alternating `/request`/`/response`); pre p95 per pass 41.1/22.4/17.3 ms (max ≤46.8 ms), post p95 10.2/8.0/10.0 ms (max ≤35.1 ms); SIGQUIT thread dump: 32 dedicated `icap-transaction-*` threads, 0 event-loop threads with TLS-forwarder stack, 0 `RejectedExecutionException`; filter smoke through Squid/ICAP passed pre/post |
| Real reboot / persistence | boot ID `7299baa2-1ff2-42b5-bb45-6bcc009b6a50` -> `a98ae011-d6ae-4739-9f28-1dbb7bd9f4b7`; QGA ready **26.05 s**, relay restart **33.82 s**, HTTP 200 **81.61 s**, HTTPS 200 **155.44 s**, systemd running/0 failed/core complete 2× **155.78 s**; post-reboot firstboot **20/20**, 0 failed units, `unbound-resolvconf` masked/inactive, 0 OOM/NRestarts, packages/lists/services/listeners unchanged, SSL key hashes/modes identical pre/post, DNS baseline/Corefile templates/DHCP test devices persisted; UI/API/style/diagnostics/CoreDNS/port-853/secure-DNS/hostname/TLS-forwarder/filter smoke/ICAP OPTIONS/Backup v7 pass post-reboot; temp alias/veth/tests removed, overlay/VM/serial copied and run dir purged |

Notes/limits for this run:

- The first pre-run DHCP test subscriber buffer missed the already-buffered
  `dhcp:in` message, so the rename/pending/manual-protection test used the
  explicitly allowed `dhcp:in` service path (`redis-publish-fallback`); after
  fixing the buffer, post-reboot packets showed `source=arp_read-raw`, and the
  installed `arp_read` binary was additionally verified pre/post with a real
  DHCP option 12 broadcast over a temporary veth pair.
- DoH Corefiles use CoreDNS's `forward . https://<host>` spelling; the check
  matched that and documented the full URL in `resolverstats doh
  https://<host>/dns-query|<tls-name>`. `dhcpNameServers` varied between
  `10.0.2.3`/`fec0::3` in the lab, always yielding non-loopback bootstrap
  resolvers; custom DNS baseline stayed `[1.1.1.1, 9.9.9.9]`.
- Reboot timings were somewhat slower than 4.3.1 (QGA 26.05 s, relay 33.82 s,
  HTTP 81.61 s, HTTPS 155.44 s, systemReady 155.78 s), with 0 failed Units, 0
  OOM, 0 Restarts and all persistence/service checks PASS.
- Expected log messages: 5 harmless `squid_reconfigure` startup lines,
  404s for intentionally not-yet-existing DHCP test devices, 400/invalid
  password logs from intentional backup/Secure-DNS negative tests; 0
  `failed to load`/filter/cache/malware/backup/OOM/`RejectedExecutionException`
  errors. Crypto JAR remains only `eblocker-crypto-2.9.8.jar` (71,539 B,
  SHA-256 `9bb9867f…9ef6`, matching the 4.3.2 app package; 4.3.1 was
  `be98ee59…a59b`).
- Pattern ads/tracker filters apply to subresources, not top-level documents;
  M1 blocks documents. UI/filter/DHCP/backup tests changed only overlay state
  (7 devices incl. test device + 2 DHCP test devices, 14 filterlists, 19
  blockers; locale/baseline restored); temp backup/veth/alias removed. No
  secrets in evidence (keystore/JWT/SSL only hashes/modes; backups deleted).
- Scope not re-run: full 4.2 fresh matrix (E2E 21/21, blocked pages 12/12,
  SafeRichText, PnP/Pause), destructive update install, backup restore,
  password/factory reset, real LAN/TAP/bridge client routing, UPnP/router,
  VPN/Tor/Mobile/cloud registration, ARM64/RPi execution (RPi separately).
  VM 106/Tryout/test-device/APT containers were not changed by this VM-image
  task; Docker inspect read-only confirmed the lab containers running.

## Historical 4.3.1 verification

The previous release `v4.3.1` VM image build `4.3.1.20261221225203` (main
checkout `99da5539`) passed fresh-overlay verification (21/21 first boot,
20/20 post-reboot, 0 failed units; CoreDNS 0.9-7 canary/provider NXDOMAIN,
port-853 rules, hostname DoT/DoH live, 12/12 invalid Secure-DNS configs HTTP
400, ICAP OPTIONS 300/300 pre/post, TLS forwarder 200/400, filter smoke 15/15,
reboot persistence, 0 OOM). Its artifacts were
`eblocker-vm-4.3.1.20261221225203-amd64.{qcow2,vdi,vmdk}` (qcow2
1,309,278,208 B SHA-256 `9974ab0150a6d61b3731d87b3afdabe1f1a275a15635f1607624a25ac57231ec`;
VDI 3,056,636,416 B `5ca60decfb7ba794029f99ca99836d57f6291f3bdf769f57075b780f5cb503b3`;
VMDK 1,275,387,392 B `f5acfbe6f495e301f325ca81f4a5712aa1ef9a4c50ec21348adde955419d3306`)
and were removed after the 4.3.2 build passed verification; the 4.2.0
artifacts were retained. Evidence:
`/var/lib/eblocker-vm/evidence/4.3.1/vm-image-final/REPORT.md`; earlier 4.3.0
evidence remains under `/var/lib/eblocker-vm/evidence/4.3.0/`.
