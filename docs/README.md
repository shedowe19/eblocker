# eBlocker Documentation

Documentation index for the eBlocker backend/UI repository
(`modernization/phase-1` target state: JDK 21 build toolchain with Java 17
bytecode/runtime, Node 24, Maven Wrapper, jdeb 1.15). Existing docs are in
English. Statements verified from source are marked **[verified]**; items
depending on external repositories or concurrent work are marked
**[to verify]**.

## Getting started

* [README.md](../README.md) — what eBlocker is, user-facing install/update
  and Developer Mode overview, repository/module layout, prerequisites,
  self-contained build and test commands, local development setup and links
  to detailed docs.
* [CONTRIBUTING.md](../CONTRIBUTING.md) — development workflow, branch/PR
  policy, tests, EUPL header requirement, docs expectations.
* [SECURITY.md](../SECURITY.md) — supported versions, private disclosure,
  secrets policy, dependency triage.
* [CHANGELOG.md](../CHANGELOG.md) — Keep a Changelog with the **4.7.0
  release preparation entry** (2027-01-02; `[Unreleased]` empty; version bump
  `4.6.14` → `4.7.0`; published snapshot remains `v4.6.14` until release):
  feature and hardening release — Tor strict mode, Personal Firewall decision
  transparency, Doctor and device analysis, Developer statistics hub and
  windowed DNS cache (CoreDNS `0.9-14`), WireGuard phases 1–4, updater
  overhaul, diagnostics privacy/anonymization, history archive and
  USB-verified factory reset, HTTPS exception suggestions and v7 backup (SSL
  exceptions, OpenVPN config encryption, WireGuard state), root-only
  updater/DHCP logs and root-safe diagnostics read/publish, Dependabot
  bumps; prep tests Maven 4682 icapserver tests incl. 7 skipped + 86
  certificate-validator + baseconfig 0, UI Vitest 105 files / 1382 tests,
  Go license-server and CoreDNS Go tests (6 packages), CI shell/helper
  suites incl. `test-dhcp-log-hardening` 33 PASS, config reference 457
  keys, VM106 follow-up live QA PASS with exact released 4.6.14 baseline
  restored; **no new 4.7.0 images** (latest VM 4.6.4, RPi 4.6.8); no
  tag/GitHub Release/APT sync in prep; history 4.6.14/…/4.6.1 retained;
  evidence `/var/lib/eblocker-vm/evidence/4.7.0/prep/`,
  `/var/lib/eblocker-vm/evidence/qa-followups-final-vm106/REPORT.md`.
  The historical **final 4.6.14 hotfix release entry** (published snapshot;
  2026-12-31): device list export fix for the 4.6.13 regression DEFECT-1 (PR
  #78/commit `0878e9ee`/merge `3da3eaf6`; raw `.noSerialization()` response,
  non-conflicting `type` query parameter, strict `Format.fromString`, real
  HTTP `DeviceExportHttpIntegrationTest`), all 4.6.13 contents retained
  (CalimerO76 backlog PRs #65/#67/#69/#70/#72/#74, README rewrite PR #73,
  CoreDNS `0.9-13` with `cachestats`), release `v4.6.14` (tag object
  `55d1fb47…` → merge `f033ec54`, Release ID `505269868`, 42 assets =
  41 `.deb` + `SHA256SUMS`, 249,449,142 B, `SHA256SUMS`
  `cd181d67…ea1b`, `Release packages` run `52953828081` success Attempt 1
  12m06s, APT sync 505 checks OK, VM106 **65/65 PASS** incl. DEFECT-1 fix
  proof, project version `4.6.14`, DE/EN release notes 3 highlights link
  `v4.6.14`, tests Maven 3251 icapserver incl. 7 skipped + 86
  certificate-validator + baseconfig 0, Vitest 760/760 in 60 files, Go
  license-server 129 PASS lines, CoreDNS Go 6 packages, CI release-assets
  7/7, developer-scripts 35/35 etc.), **no new 4.6.14 images** (latest VM
  4.6.4, RPi 4.6.8), history 4.6.13/…/4.6.1 retained; evidence
  `/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md`.
  The historical **final 4.6.13 release entry** (released as `v4.6.13`,
  superseded by the 4.6.14 hotfix; 2026-12-31): CalimerO76 backlog fixes and
  features — firewall/DNS/device-switch fixes (PR #65/merge `68139679`),
  backend data quality (PR #67/merge `5b619518`), backup/restore/factory-reset
  security incl. reset gating and REST-01/02/03 (PR #69/merge `c425cc9c`), UI
  features (PR #70/merge `d0fa43ab`), central domain rules (PR #72/merge
  `4bd0e0ca`), UI/table/navigation/a11y fixes (PR #74/merge `c16376ee`),
  `eblocker-coredns` `0.9-13` package bump/rebuild with `cachestats` (PR #76
  `ad4d12b4`/merge `1b4644b5`), 4.6.12 docs finalization PR #71/merge
  `0a01c286` and README rewrite PR #73/merge `4401dddc`; all 4.6.12 contents
  retained; release `v4.6.13` (tag object `d7849c74…` → merge `1b4644b5`,
  Release ID `505189937`, 42 assets, 249,468,388 B, `SHA256SUMS`
  `52c01c57…5678`, `Release packages` run `52942846949` success Attempt 1
  12m15s, APT sync 505 checks OK attempt 1 in 20 s, VM106 live **61/65 PASS**
  with 4 FAIL = DEFECT-1 device export, fixed in 4.6.14), prep tests (Maven
  3247 icapserver incl. 7 skipped + 86 certificate-validator + baseconfig 0,
  Vitest 760/760 in 60 files, Go license-server 129 PASS lines, CoreDNS Go 6
  packages, CI release-assets 7/7, developer-scripts 35/35 etc.), **no new
  4.6.13 images** (latest VM 4.6.4, RPi 4.6.8); evidence
  `/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913,release-apt,vm106-final,docs-final}/REPORT.md`.
  The historical **final 4.6.12 release entry** (historical for
  4.6.13/4.6.14; 2026-12-31): boot-time Developer Mode guard (PR #62,
  merge `750bec2c`, commit `3548c364`; `eblocker-developer-guard.service` +
  `developer_boot_guard`/`developer_shadow_lock`, offline `activation.json`
  verification with root-owned public key/device id, fail-closed lockdown
  removing the root hash from `/etc/shadow` and `/etc/shadow-`, root/
  developer SSH keys/drop-in and SSH stop/disable, active token no-op,
  VM106 prep live **33/33 PASS** with exact rollback to 4.6.11), HaGeZi
  mirror hotfix (PR #66, commit `683a3c65`/merge `cb3fea07` after the first
  release attempt `52912607028` failed on upstream HTTP 404) and lists
  retention cleanup (PR #68, commit `c1fb8b43`/merge `e475fbdb`; old
  `lists-*` pruned, 0 `lists-*`/23 `v*` releases after release), all 4.6.11
  contents retained (Developer Mode + license service PR #58/merge
  `2fbe6af4`, license-domain follow-up PR #60/merge `3fd859b0`), project
  version `4.6.12`, release `v4.6.12` (tag object `5f4749ae…` → merge
  `e475fbdb`, GitHub Release ID `505019748`, 42 assets, 249,346,108 B,
  `SHA256SUMS` `6a646b54…835c`, 41/41 OK, notes 28,731 B, `Release packages`
  run `52918479932` success Attempt 1), canonical
  `/var/lib/eblocker-vm/final-release-4.6.12/` 41/41 OK (app/UI/baseconfig/
  certificate-validator `4.6.12.20261231064930`, lists
  `3.1.0~daily+20261231065039`, CoreDNS `0.9-12`, OpenSSH
  `1:10.7p2-1+deb12u0.eblocker1` (14 packages), Squid `7.8-1+eblocker4`,
  network-tools `2.4.5`, 29 backports versions-equal to 4.6.11), APT sync
  `v4.6.12` **505 checks OK**/41/41 byte-identical/attempt 1 in 19 s,
  external/LAN HTTP 200 `verify=0`, simulation 24/24 (234 newly installed),
  final VM106 live verification **63/63 PASS, 0 FAIL** (Before-Baseline &
  APT Upgrade/Reboot 13/13, Default Posture & License Domain 8/8, Tamper
  Test Inactive 3/3, Fail-Closed Token Cases 4/4, Active Positive Test &
  Deactivation Hash Removal 7/7, UI 4.6.12 11/11, Functional Regression
  9/9, Final Cleanup 8/8; final boot `60f5994d-3be9-4197-9e06-677876d2e38d`,
  dpkg hash `b124b18d…624f`, counts 16/18/8/19/14/7, Corefile
  `4ed8ecaa…44f8` and `/etc/hosts` `5c2f3d2b…0616` byte-identical, 0 failed
  units, 10 core services `NRestarts=0`, 0 App/Journal ERROR; defects none),
  DE/EN release notes 3 highlights link `v4.6.12`, tests (Maven 3176
  icapserver incl. `DeveloperBootGuardPackagingTest` 4 tests + 86
  certificate-validator + baseconfig 0, Vitest 695/695 in 52 files, Go
  license-server 129 PASS lines, CI release-assets 7/7, developer-scripts
  35/35 etc.), **no new 4.6.12 images** (latest VM 4.6.4, RPi 4.6.8;
  manifests/context unchanged), history 4.6.11/…/4.6.1 retained,
  `[Unreleased]` empty; evidence
  `/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-hotfix/hagezi,release-apt,vm106-final,docs-final}/REPORT.md`
  and `/var/lib/eblocker-vm/evidence/lists-release-cleanup/REPORT.md`.
  The historical **final 4.6.11 release entry** (2026-12-31): release
  `v4.6.11` (annotated tag object
  `494d79df…` → merge `204299e7…`, Release ID `504918617`, 42 assets =
  41 `.deb` + `SHA256SUMS`, 249,332,422 B, notes 29,099 B, `Release packages`
  run `52902391039` success Attempt 1), canonical
  `/var/lib/eblocker-vm/final-release-4.6.11/` 41/41 OK (`SHA256SUMS`
  `a51e27d3…6113`), app/UI/baseconfig/certificate-validator
  `4.6.11.20261231043649`, lists `3.1.0~daily+20261231043748`, CoreDNS
  `0.9-12`, OpenSSH `1:10.7p2-1+deb12u0.eblocker1` (14 packages), Squid
  `7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports; APT sync state
  `v4.6.11` with **505 checks OK** and 41/41 byte-identical (attempt 1 in
  19 s), external/LAN HTTP 200 `verify=0`, simulation 24/24; final VM106
  live verification **72/72 PASS, 0 FAIL** (Upgrade & Baseline 17/17,
  Default Posture & License Domain 8/8, Developer Mode
  Activation/Features/Teardown 16/16, UI 4.6.11 11/11, Functional Regression
  9/9, Final Cleanup & Verification 11/11; final boot
  `1f1c2e60-7f48-4ef8-991d-e4e30c7ff6c0`, 0 failed units, 10 core services
  `NRestarts=0`, 0 App/Journal ERROR; no rollback), **no Pi verification**;
  contents Developer Mode + license service (PR #58, merge `2fbe6af4`) and
  license-domain follow-up (PR #60, merge `3fd859b0`: canonical
  `https://apt-eblocker.clawsucht.eu/license/`, `GET /license/` →
  `302 /license/admin`, LAN IP fallback only, temporary `/etc/hosts`),
  3 release-note highlights, tests (UI 695/695 in 52 files, Maven 3172
  icapserver (7 skipped) + 86 certificate-validator + baseconfig 0, Go
  license-server 129 PASS lines/`go vet`, CI scripts), **no new 4.6.11
  images** (latest VM 4.6.4, RPi 4.6.8; manifests/context unchanged),
  history 4.6.10/…/4.6.1 retained; at 4.6.11 finalization main additionally
  carried the merged 4.6.12 boot-time Developer-Mode guard (PR #62, merge
  `750bec2c`, commit `3548c364`; now part of the 4.6.12 release above);
  evidence
  `/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.
  The historical **final 4.6.10 release entry** (2026-12-30): release `v4.6.10` (annotated tag object
  `186880e9…` → merge `89321ba0…`, parents `4335b3b1` + `35f2b235`;
  Release ID `504233110`, 42 assets = 41 `.deb` + `SHA256SUMS`,
  248,829,532 B, notes 5,900 B, `Release packages` run `52794273972`
  success Attempt 1), canonical
  `/var/lib/eblocker-vm/final-release-4.6.10/` 41/41 OK (`SHA256SUMS`
  `9f7c4ebe…2959a`), app/UI/baseconfig/certificate-validator
  `4.6.10.20261230164612`, lists `3.1.0~daily+20261230164949`, CoreDNS
  `0.9-12`, OpenSSH `1:10.7p2-1+deb12u0.eblocker1` (14 packages), Squid
  `7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports; APT sync state
  `v4.6.10` with **505 checks OK** and 41/41 byte-identical (attempt 1 in
  22 s, container healthy); final VM106 live verification **285/285 PASS,
  0 FAIL** + 20/20 read-only final check (8 version upgrades + 1
  same-version Squid reinstall, 3 reboots, 0 failed units, 10 core services
  `NRestarts=0`, CoreDNS live binary equal to release, no sshd/port 22;
  Upgrade/Baseline 21/21, Hardening/OpenSSH/Version-Hiding 34/34, DNS over
  TCP/53 + Localzones 22/22, network 57/57, UI 120/120 incl. E2E 22/22,
  cleanup/read-only 31/31; baseline 16/18/8/19/14/7, Corefile
  `0451fb70…fc9f` exact, 0 app/journal ERROR in final boot), **no Pi
  verification**; contents PR #56 security hardening (ICAP loopback
  `icapBindAddress=127.0.0.1`, systemd profiles incl. NNP-neutral
  `icapserver`/`script_wrapper` exception, `squid_reconfigure` systemctl
  reload, Squid/Unbound version hiding, sysctl; H1–H3 fix `11a81e2d`, dev
  retest 140/140), OpenSSH 10.7p2 (dev 41/41, rollback 10.6p2 PASS) and
  DNS over TCP/53 for clients (`d471cc9f`/`636c7869`/`aa645d9a`; UDP→TCP
  NAT mirror IPv4+IPv6, TC-bit/client retry, filter over TCP, upstream TCP
  fallback separate, `/stats` scope; dev **74/74 PASS**, rollback 4.6.9
  clean; limits dynamic IPv6 host rules/`::1:53`/tun33/Tor/VPN views not
  live-tested), 4 release-note highlights, tests (UI 608/608 in 48 files,
  Maven 3028 icapserver (7 skipped) + 86 certificate-validator, Go 110
  PASS/build/race/vet), **no new 4.6.10 images** (latest VM 4.6.4, RPi
  4.6.8; manifests/context unchanged), history 4.6.9/4.6.8/…/4.6.1
  retained, follow-ups (Debian OpenSSL/sudo/glibc/polkit, RPi kernel
  6.12.25, `script_wrapper` helper split, CI timing flake
  `test-squid-boot-race.sh` PR #56 Attempt 1/rerun green, H4 3128, F2/F3,
  Dependabot #71/#121, npm 5 moderate dev advisories); evidence
  `/var/lib/eblocker-vm/evidence/4.6.10/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.
  The historical final 4.6.9
  release entry (2026-12-30): release `v4.6.9` (annotated tag object
  `3b0a461b…` → merge `8faeb36a…`, main Verify `52702492857` success),
  GitHub Release ID `503581064` (42 assets, 248,211,496 B, notes 4,290 B,
  Release packages run `52702502351` success), canonical
  `/var/lib/eblocker-vm/final-release-4.6.9/` 41/41 OK (`SHA256SUMS`
  `a1bde57e…`), APT sync state `v4.6.9` with **502 checks OK** and 41/41
  byte-identical, final VM106 live verification **245/245 PASS** + 15/15
  final check (6 upgrades, 2 reboots, 0 failed units, regression 191/191,
  local DNS zones 54/54; F2/F3 known platform-wide follow-ups), **no Pi
  verification**, **no new 4.6.9 images** (latest VM 4.6.4, RPi 4.6.8;
  manifests/context unchanged), contents PR #54 local DNS zones with
  per-zone forwarding (CoreDNS 0.9-10 `localzones` plugin,
  `DnsServerConfig.localDnsZones`, validation/`LOCAL_ZONE_*` errors, admin
  API, backup validation, UI tab `#!/dns/localzones` with DE/EN, six
  warnings, diagnostics, 13-type inline test and confirmed DHCP-router
  suggestion, AD-bit clearing, TTL cache, Tor/VPN REFUSED, atomic Corefile
  rollback), Dependabot #52 (Maven Wrapper 3.4.0/Maven 3.10.3,
  `org.tukaani:xz` 1.13) and #53 (brotli 1.2.7), tests (Go 109/109, JUnit
  3016 icapserver + 86 certificate-validator, Vitest 608/608 in 48 files),
  post-release follow-ups (F2/F3, CI flake, CoreDNS test port conflict,
  Dependabot #71 low and #121 medium, RPi kernel/manual, IPv6/Windows
  external, Squid template, B8, QUIC limits, npm dev advisories,
  trademark/legal), and the historical 4.6.8 release entry: tag
  `v4.6.8`/GitHub Release `496842622` (42 assets),
  APT sync/verification **502/0 checks** (41/41 byte-identical), VM 106
  **42/42**, Pi 4 **304/304** + E2E 20/1/0, final RPi 4.6.8 image **556 OK /
  0 FAIL** + auto-expand loop PASS, **no 4.6.8 VM image built** (explicitly
  deferred by user; current VM image remains 4.6.4), context/retention and
  Dependabot state; release contents PR #49 (Controlbar blocked requests
  readable/decoded/structured with nested `ddforward` up to two levels,
  origin/path prominent, parameter rows/fragments separate, values over 120
  characters shortened with full masked title, sensitive parameter names,
  JWT-like and long hex/Base64 tokens, path tokens, credentials and fragments
  masked as `••••` before rendering, raw tokens never in DOM/title/aria, no
  new i18n keys; UI 597 tests in 47 files, typecheck, five SPAs, browser
  evidence) and PR #50 (Squid `missing_content_type` ACL quoted `^$` was
  interpreted as a file path/empty ACL so no-Content-Type responses bypassed
  the Squid RESPMOD fallback gate; unquoted `rep_mime_type ^$` blocks
  `/no-ct/eicar`, `/no-ct/eicar.bin`, other EICAR variants and
  `secure.eicar.org/eicar.com` while `STANDARD`/`STRICT` dynamic allow and
  `OFF` HTML-only are unchanged; JUnit `SquidStaticConfigTest`/
  `SquidConfigControllerTest`, Maven 2964+86, VM106 live before/after 32/32
  checks; history note for 4.6.7 PR #47/#48 and 4.6.6 PR #46; all older
  contents retained), the
  historical 4.6.7 release entry (tag `v4.6.7`/GitHub Release `496773484`, 42
  assets, app `4.6.7.20261225003923`, lists `3.1.0~daily+20261225004323`,
  Squid `7.8-1+eblocker4`, CoreDNS `0.9-9`, APT sync 502 checks; PR #47
  download protection gate through Squid RESPMOD and QUIC/HTTP3 parity and
  PR #48 Controlbar blocked-request details; VM106 final 42/43 with the
  quoted-ACL FAIL fixed by PR #50 in 4.6.8, RPi live 289/289; no 4.6.7
  VM/RPi images), the
  historical 4.6.6 release entry (tag `v4.6.6`/GitHub Release `496713417`, 42
  assets, app `4.6.6.20261224231230`, lists `3.1.0~daily+20261224231603`,
  Squid `7.8-1+eblocker4`, CoreDNS `0.9-9`, APT sync/verification; PR #46
  WebSocket/WebTransport handshake through real eBlocker ICAP fixed in
  `eblocker-icapserver` and `eblocker-quic-proxy`), the historical 4.6.5
  release entry (tag `v4.6.5`/GitHub Release `496638353`, 42 assets,
  app `4.6.5.20261224213254`, lists `3.1.0~daily+20261224213613`, Squid
  `7.8-1+eblocker4`, CoreDNS `0.9-9`, APT sync/verification, VM/RPi live
  verification; Squid first-boot timeout hardening, IPv6 NDP/ICAP session
  race and certvalidator CRL/OCSP fallback, QUIC/HTTP3 WebSocket/WebTransport/
  0-RTT/ECH expansion, deep archive/document inspection with Squid MIME
  forwarding, Vite 8.4.5/vue-tsc 3.4.4/maven-source-plugin 3.5.0 updates) and
  the historical 4.6.4 release entry: tag `v4.6.4`/GitHub
  Release `496343035` (42 assets), APT sync/verification, VM 106 **43/43**,
  Pi 4 **258/258** + E2E 20/1/0, final VM/RPi images and retention/context
  records, plus the release contents (PR #38 build-script hardening and
  QUIC/Squid first-start races, PR #37 legacy cleanup, CoreDNS 0.9-9, Squid
  7.8-1+eblocker3, dependency updates since 4.6.3 and Dependabot state), the
  4.6.3 release entry (toolbar edition badge contrast fix to WCAG AA/6.34:1,
  Raspberry Pi first-boot root-partition auto-expand with unchanged standard
  kernel), the 4.6.2 release entry (Shedowe Edition branding with
  independence/trademark disclaimer, rewritten About eBlocker and Legal pages
  without donation links, sidebar donation CTA removed, integrated offline
  help with 4 categories and 15 topics in DE/EN), the 4.6.1 release entry
  (Squid boot-race fix via certvalidator wait-for-certvalidator/restart and
  eblocker-squid 7.8-1+eblocker2, eblocker-coredns package bump to 0.9-8 for
  the CoreDNS 1.15.0/Go 1.27.5 binaries), the 4.6.0 release entry (security
  updates for Go 1.27.5/CoreDNS 1.15.0, Squid 7.8 with FTP deny, Unbound
  1.26.3, Tor 0.4.9.18 and OpenSSH 10.6p2; PR #492 content lists, element
  picker and Scriptlets 2.0; retained 4.5.2 status filter, dark mode and GitHub
  CORS fix), the 4.5.2 release entry (Personal Device Firewall status filter,
  persistent dark mode across all five Vue SPAs and the first-party GitHub
  asset exception in HTTPS Shield), the 4.5.1 release entry (VirusTotal API
  key configurable in the HTTPS Shield admin UI with Redis storage, dynamic
  reload and encrypted backup), the 4.5.0 release entries (QUIC/HTTP3-MITM
  proxy, MAC-based IPv6 firewall rules and Squid `macssl` port 3132, recursive
  ZIP archive inspection, optional VirusTotal hash lookup and the Twitch
  stream crash fix), the 4.4.1 release entries (Twitch KPSDK auth exemption
  in the HTTPS content blocker, AutoTrustApp repeated TLS reset evidence,
  tracking-link-loop/EICAR fixes), the 4.4.0 release entries (HTTPS Shield
  content/header blocker, experimental YouTube/Twitch ad blocking, HTTPS
  download/content protection) and the historical
  4.3.2/4.3.1/4.3.0/4.2.0/4.1.2 release notes.
* [eblocker-icapserver/readme.md](../eblocker-icapserver/readme.md) —
  backend module map, runtime, build/run notes.

## Architecture and operations

* [ARCHITECTURE.md](ARCHITECTURE.md) — repository modules, runtime
  components/ports (Java 3000/3443, ICAP loopback `127.0.0.1:1344`,
  Squid 3128/3130, cert-validator 7443, CoreDNS 5300, Redis 6379, blocking
  service 7777), five request flows, local DNS zones (4.6.9:
  config/validation/plugin chain/DNSSEC-AD/cache/Tor-VPN/API/UI), 4.6.10
  security hardening/OpenSSH 10.7p2 verification incl. H1–H3 fix round and
  DNS over TCP/53 client transport/fallback, 4.6.11 Developer Mode and
  license service architecture/license-domain follow-up, 4.6.12 boot-time
  Developer-Mode guard (offline verification/lockdown, released in 4.6.12,
  final VM106 63/63, prep guard 33/33; HaGeZi mirror hotfix PR #66; lists
  cleanup PR #68), 4.6.13 final release (firewall/DNS/device-switch, backend
  data quality, reset gating, central domain rules, cachestats, UI features;
  VM106 live 61/65 with DEFECT-1 device export), 4.6.14 final hotfix
  (device export over real HTTP: raw response, non-conflicting `type`
  parameter, real HTTP integration tests; VM106 live 65/65, DEFECT-1 fixed),
  4.7.0 preparation (Tor strict mode, PF decision transparency, Doctor/device
  analysis, statistics hub/windowed DNS cache, WireGuard phases 1–4, updater
  overhaul, diagnostics privacy, history/USB-verified reset, HTTPS
  exceptions/v7 backup, CoreDNS `0.9-14`, root-only logs and root-safe
  diagnostics; no new images; VM106 follow-up live QA PASS), data stores, root scripts via `script_wrapper`, external
  services/egress, verified-vs-to-verify summary (4.6.14 final VM106 65/65;
  4.6.13 final VM106 61/65; 4.6.12 final VM106 63/63; 4.6.11 historical
  VM106 72/72; 4.6.10 historical VM106 285/285).
* [DATA_FLOW.md](DATA_FLOW.md) — privacy/egress inventory:
  `my/api.eblocker.org`, `apt.eblocker.org`, `controlbar.eblocker.org`
  fallback, `setup.eblocker.org`, doctor/connection-test probes, OCSP/CRL,
  stored data, backups, diagnostics bundle, 4.6.10 security hardening
  (ICAP loopback/package updates, no new egress) and DNS over TCP/53 client
  transport, 4.6.11 Developer Mode/license service data flow (activation
  request only new outbound call, no device registry/heartbeat/statistics,
  token `0600` offline, canonical license URL/temporary `/etc/hosts`),
  4.6.12 boot-time guard (released, local-only offline verification, no new
  egress; final VM106 63/63), 4.6.13 final (local-only central rules/
  cachestats/export, no new egress; VM106 61/65), 4.6.14 final hotfix (device
  export raw response over real HTTP via `?type=`, no new egress; VM106
  65/65), 4.7.0 preparation (local-only Tor/PF/analysis sinks, diagnostics
  privacy profiles, encrypted WireGuard/SSL/OpenVPN backup values, history
  archive/USB reset, no new external egress), and code-verified vs inferred.
* [RUNBOOK.md](RUNBOOK.md) — services/units/ports, logs and rotation, Redis
  keys/migrations/backups, backup/restore, updates/recovery, factory reset,
  diagnostics contents, Tor/OpenVPN/DNS/Squid/cert-validator
  troubleshooting (including 4.6.9 local DNS zones diagnosis: `/stats`,
  `/test`, `/router`, Corefile check and common error codes; 4.6.10
  security hardening/OpenSSH diagnostics: ICAP loopback, systemd profiles,
  Squid reload, sysctl, version hiding; 4.6.11 Developer Mode/license
  service diagnostics: healthz/302 admin, firewall 18091, key/admin page,
  device activation `activation.json` `0600`, Developer tabs/web console,
  default SSH lockdown/sandbox limits; 4.6.12 boot-time guard released,
  final VM106 live 63/63 with released packages (prep guard 33/33); 4.6.13
  final diagnostics for reset gating, network restore, central domain
  rules, DNS cache/resolver info, device export/recording (VM106 61/65);
  4.6.14 final hotfix diagnostics for device export `?type=` raw response and
  400/401/405 cases, verified live 65/65; 4.7.0 preparation diagnostics for
  Tor strict mode/probes, Doctor/device analysis, WireGuard, updater
  drain/reboot gate, root-only updater/DHCP logs and root-safe diagnostics
  read/publish, config reference 457 keys),
  security-sensitive files and permissions.
* [ON_DEVICE_VERIFICATION.md](ON_DEVICE_VERIFICATION.md) — packaged `.deb`
  install, runtime checks, legacy-JKS upgrade, test-device license activation
  and Playwright browser smoke/E2E on Debian Bookworm.
* [VM_VERIFICATION.md](VM_VERIFICATION.md) — persistent KVM Debian Bookworm
  verification VM with real `eblocker-squid`, `eblocker-coredns` and
  `eblocker-network-tools` packages, final package state
  (`4.1.2.20261218170058`), Playwright E2E results and verification summary;
  helpers under `tools/vm/` (`eblocker-vm.sh`, `upnp-lab.sh`,
  `visual-check.mjs`).
* [VM_IMAGE.md](VM_IMAGE.md) — reproducible distributable eBlocker KVM image
  build (`tools/vm/build-vm-image.sh`) from Debian 12 genericcloud and the
  local signed APT repository: first-boot keystore secrets, factory reset,
  final HTTPS APT source, qcow2/VDI/VMDK artifacts, checksums and seedless
  boot verification.
* [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md) — reproducible eBlocker
  Raspberry Pi ARM64 image build (`tools/rpi/build-rpi-image.sh`) from
  Raspberry Pi OS Lite 64-bit Bookworm (2025-05-13): arm64/all package
  prerequisites and multiarch APT index, qemu-user chroot, ifupdown/eth0,
  APT LAN CA/source, first-boot keystore, offline factory reset, `.img.xz`
  + `SHA256SUMS` for Raspberry Pi Imager, verification and limits without
  real Pi hardware.
* [LOCAL_LICENSE.md](LOCAL_LICENSE.md) — cloud-free local FAMLFT license
  default (`registration.cloud.enabled=false`), auto-provisioning, UI
  behavior, verification and remaining Mobile/DynDNS/Doctor touchpoints
  (ADR-0016).
* [APT_SERVER.md](APT_SERVER.md) — local signed APT repository
  (`eblocker-apt-server`, 127.0.0.1:18090, gpgv-verified), jdeb
  build-qualified control versions, client configuration, APT upgrade
  verification on main VM/clone (ADR-0016), and the Developer Mode license
  service container/port/reverse proxy (`/license/`).
* [DEVELOPER_MODE.md](DEVELOPER_MODE.md) — Developer Mode and license service:
  APT-host container/state/admin page/activation API/key custody/backup,
  ShieldPM reverse proxy and firewall, device activation/token persistence,
  config keys (`developer.license.server.url`, `developer.mode.state.dir`),
  developer tools (root password, SSH/keys, web console, logs/debug,
  services, certificates, tools), security model/limits, packaging/VM
  image/factory-reset behavior and verification commands.
* [VM_LIFECYCLE_VERIFICATION.md](VM_LIFECYCLE_VERIFICATION.md) /
  [VM_LIFECYCLE_FIXES.md](VM_LIFECYCLE_FIXES.md) — backup/restore, factory
  reset, password reset and PBKDF2 verification on disposable KVM clones,
  fixed F1/F2/F7; F3/F4/F5/F6 and SEC-30 fixed in
  `VM_BACKUP_SECURITY_FIXES.md` / ADR-0015 / ADR-0017.
* [VM_BACKUP_SECURITY_FIXES.md](VM_BACKUP_SECURITY_FIXES.md) — authenticated
  configuration backups v6/v7 (PBKDF2-HMAC-SHA256/HMAC/key-check, v7
  AES-256-GCM/random-salt KDF, ADR-0015/0017), F4 restore semantics, backup
  API 400 error mapping (F5) and session-IP fix (F6), with v6 stage 65/65 API
  + 37/37 UI and final v7/F4 63/63 API + 15/15 UI checks and main-VM
  evidence.
* [VM_UPNP_VERIFICATION.md](VM_UPNP_VERIFICATION.md) /
  [VM_UPNP_FIXES.md](VM_UPNP_FIXES.md) — router UPnP/real LAN-client lab
  verification and fixed delete-failure/listener-race defects.
* [VM_BROWSER_VERIFICATION.md](VM_BROWSER_VERIFICATION.md) /
  [VM_BROWSER_FIXES.md](VM_BROWSER_FIXES.md) — visual browser, iframe/Pause
  and first-run verification and fixes.
* [VM_UI_F6_FIXES.md](VM_UI_F6_FIXES.md) — UI-F6 mobile polish (heading wrap,
  settings header, 44 px touch targets, CLS 0), local-license UI and
  backup-dialog UI contract (password v6/v7, legacy opt-in, error codes;
  37/37 v6 + 15/15 v7 live backup-flow checks).
* [eblocker-ui/e2e/README.md](../eblocker-ui/e2e/README.md) — Playwright
  smoke/E2E suite for all five SPAs, headers/CSP/HSTS, auth and admin pages
  (22 tests in the 4.6.10 suite, 22 pass/0 fail/0 skip on final VM106 for
  4.6.10 and 4.6.9; 21 on the older test device/final main VM;
  `playwright-core`, no browser download).
* [configuration-reference.md](configuration-reference.md) — generated
  reference for all **426** keys in
  `eblocker-icapserver/src/main/resources/configuration.properties`
  (credential-like values redacted; includes `registration.cloud.enabled`).

## Security and modernization

* [SECURITY_AUDIT.md](SECURITY_AUDIT.md) — fixed findings (committed PAT
  removal, boot-gated password reset, PBKDF2-SHA256 password/PIN hashing
  with legacy rehash, trusted X-Forwarded-For handling, auth-header log
  redaction, decompression limit, validator OCSP/CRL SSRF/size hardening,
  keys 0750/2750 + `UMask=0027` (icapserver) / `UMask=0077` (certvalidator),
  persistent JWT key, Tor cookie auth, security headers + Vue CSP, dashboard
  route ownership audit + wave 4 dashboard profile/global checks, wave 6
  token revocation epoch / restricted `CONSOLE` context / dashboard metadata
  narrowing, per-install keystore secrets with postinst migration and removal
  of legacy static password fallback from runtime config (ADR-0014),
  Cling→jUPnP 4 / MapDB 3, Jetty 12 HTTP layer, full Vue 3/Vite migration
  (all five SPAs; AngularJS/Gulp/Karma removed) with 462 Vitest tests in 35
  files and `npm audit` 0 findings, Playwright smoke/E2E suite (21 tests),
  JUnit 5 migration, Java 17 runtime compatibility for Bookworm packages,
  build/CI modernization, docs redaction, on-device verification, offline
  fallback/license activation on a Bookworm test device, KVM verification VM
  lifecycle/factory-reset/UPnP/browser fixes, UI-F6 mobile polish/local-license
  UI, authenticated backup v6/v7/F4/F5/F6 fixes (v6 stage 65/65 API + 37/37
  UI; v7/F4 63/63 API + 15/15 UI), cloud-free local FAMLFT license default
  (no cloud registration/license calls; EN/DE UI 18/18 each), signed local
  APT repository + jdeb version alignment (main VM and clone upgraded via APT
  to `4.1.2.20261218170058`, idempotent dist-upgrade), main-VM E2E 21/21 and
  focused UI 18/18; current suites: 2314 backend tests, 73 cert-validator
  tests, 462 UI tests, 21 E2E tests), and remaining risks (accepted global
  dashboard metadata, Squid token lifetime, old raw-JKS backup restore,
  legacy `allowUnsigned` opt-in, explicit cloud opt-in/Mobile/DynDNS/Doctor
  touchpoints, production APT transport/key protection, fork maintenance,
  external CI/PAT/hardware follow-ups). No secret values.
* [UI_MIGRATION.md](UI_MIGRATION.md) — AngularJS 1.8 → Vue 3 +
  Vite + TypeScript migration record (all five SPAs migrated; legacy AngularJS/Gulp/Karma removed), SPA-by-SPA order, test/security/build
  prerequisites, risks, exit criteria.
* [GLOSSARY.md](GLOSSARY.md) — English/German domain glossary mapped to
  code identifiers.
* [LEGACY.md](LEGACY.md) — legacy/archived source snapshots (RestExpress,
  Ruby components and other unbuilt subprojects), Dependabot scope and
  rationale for the 4.6.4 cleanup.
* [ECOSYSTEM.md](ECOSYSTEM.md) — overview of the 26 repositories in the
  eblocker GitHub organization, versions/pinning drift, legacy/archive
  candidates.
* [adr/](adr/) — architecture decision records:
  * [0000-template.md](adr/0000-template.md)
  * [0001-license-eupl-and-squid-boundary.md](adr/0001-license-eupl-and-squid-boundary.md)
  * [0002-guice-dependency-injection.md](adr/0002-guice-dependency-injection.md)
  * [0003-restexpress-fork-and-icap-stack.md](adr/0003-restexpress-fork-and-icap-stack.md) (HTTP layer superseded by ADR-0009)
  * [0009-replace-restexpress-with-jetty-12.md](adr/0009-replace-restexpress-with-jetty-12.md)
  * [0010-security-wave3-jwt-tor-headers-route-authz.md](adr/0010-security-wave3-jwt-tor-headers-route-authz.md)
  * [0011-replace-cling-and-mapdb.md](adr/0011-replace-cling-and-mapdb.md)
  * [0012-security-wave4-dashboard-ownership-and-keystore-secrets.md](adr/0012-security-wave4-dashboard-ownership-and-keystore-secrets.md)
  * [0013-security-wave6-token-revocation-and-java17-runtime.md](adr/0013-security-wave6-token-revocation-and-java17-runtime.md)
  * [0014-remove-legacy-keystore-passwords.md](adr/0014-remove-legacy-keystore-passwords.md)
  * [0015-authenticated-configuration-backups.md](adr/0015-authenticated-configuration-backups.md)
  * [0016-local-license-and-self-hosted-apt.md](adr/0016-local-license-and-self-hosted-apt.md)
  * [0017-backup-v7-aead-and-f4.md](adr/0017-backup-v7-aead-and-f4.md)
  * [0004-redis-persistence-and-migrations.md](adr/0004-redis-persistence-and-migrations.md)
  * [0005-angularjs-legacy-ui-vue-migration.md](adr/0005-angularjs-legacy-ui-vue-migration.md)
  * [0006-squid-fork-patch-cadence.md](adr/0006-squid-fork-patch-cadence.md)
  * [0007-maven-github-packages-auth.md](adr/0007-maven-github-packages-auth.md)
  * [0008-security-baseline-and-password-reset-boot-proof.md](adr/0008-security-baseline-and-password-reset-boot-proof.md)

## Community templates

* `.github/ISSUE_TEMPLATE/bug_report.yml` — bug report form with
  environment, component, steps, redacted logs/diagnostics reminder.
* `.github/ISSUE_TEMPLATE/feature_request.yml` — feature request form.
* `.github/PULL_REQUEST_TEMPLATE.md` — summary, testing, docs/changelog/
  licence/secrets checklist.
* `.github/CODEOWNERS` — commented placeholder (maintainer handles are not
  known in this repository; add real handles when confirmed).

## Maintaining these docs

* **Configuration reference:** edit keys/comments in
  `eblocker-icapserver/src/main/resources/configuration.properties`, then run:

  ```sh
  python3 tools/generate-config-reference.py
  python3 tools/generate-config-reference.py --check
  ```

  The script attaches contiguous `#`/`!` comments directly above a key as
  the description and redacts values of credential keys ending in
  `password`, `passwd`, `secret`, or `token`. Current count: **426 keys**.
* **ADRs:** copy `docs/adr/0000-template.md`, number sequentially, set an
  honest status (e.g. proposed/accepted, implementation pending), and link
  from this index.
* **Verified vs to-verify:** cite paths/observations for claims; mark
  unverified external components (CoreDNS internals, Squid fork patch set,
  `script_wrapper` policy, concurrent security changes) as **[to verify]**
  until checked.
* **No secrets:** never include credential values, tokens, private keys, or
  real registration properties in docs, examples, issues, or changelogs.
* **Ecosystem docs:** older developer docs live in
  [`eblocker-docs`](https://github.com/eblocker/eblocker-docs); some pages
  still mention Debian Buster/Java 11 and are referenced as historical
  context only.
