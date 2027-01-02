# eBlocker Monorepo

Date: 2027-01-02 (4.7.0 release preparation on `release/4.7.0`, base main
`ee5e71ae`; version bump `4.6.14` → `4.7.0`; published snapshot remains
`v4.6.14`). This repository consolidates the eBlocker main project and
all formerly separate eBlocker repositories into one Git repository, together
with the operational workflows, tests, documentation, patches and verification
evidence. It is hosted as the private GitHub repository
`https://github.com/shedowe19/eblocker` (`origin`, branch `main`); see
`docs/GITHUB_ACTIONS.md` for the CI/release and APT sync automation.

## Layout

```
<repo root>                main eBlocker project (pom.xml, eblocker-icapserver,
                           eblocker-ui, eblocker-parent, eblocker-baseconfig,
                           eblocker-certificate-validator, tools/, docs/,
                           .github/workflows/, ...)
subprojects/               former sibling repositories (source snapshots):
  eblocker-lists/          filter/list package builder
  eblocker-crypto/         crypto library (local 2.9.8 cache + long-CN fixes,
                           baseline commit fe4bb98)
  eblocker-top/            parent POM
  eblocker-registration-api/
  eblocker-network-tools/
  eblocker-dyndns/
  eblocker-bootstrap/
  eblocker-build/          VM/Packer/Ansible build assets (private license
                           files not imported)
  eblocker-environment-simulator/
  eblocker-apps/
  eblocker-docs/
  help/
  netty-icap/
  RestExpress/             legacy (archived, see docs/LEGACY.md; ADR-0009)
  eblocker-coredns/        Go DNS server
  eblocker-dns/            legacy Ruby DNS component (see docs/LEGACY.md)
  async-dns/               legacy Ruby async DNS library (see docs/LEGACY.md)
  eblocker-squid/          maintained Squid fork (Debian packaging 7.8-1+eblocker4)
  squid/                   older Squid fork/upstream mirror (4.6)
  eblocker-led/            legacy Ruby LED component (see docs/LEGACY.md)
  async-io/                legacy Ruby async I/O library (see docs/LEGACY.md)
  eblocker-async-redis/    legacy Ruby async Redis library (see docs/LEGACY.md)
  process-daemon/          legacy Ruby process daemon/library (see docs/LEGACY.md)
  eblocker.github.io/      website
  ddg-tr-as-easylist/      generated DuckDuckGo Tracker Radar EasyList
                           data (~197 MB, imported in full)
workflows/                 operational workflow scripts/docs:
  proxmox/                 provisioning, static network, ShieldPM APT LAN CA,
                           guest APT LAN config, QGA helper, README
  eblocker/                build-dependencies.sh (subprojects -> ~/.m2),
                           build-eblocker-packages.sh (4 app debs),
                           build-external-packages.sh (coredns/network-tools/squid)
  backports/               Debian 12 backports build/verify (Unbound/Tor/OpenSSH,
                           disposable containers; wired into 4.6.0 release
                           workflow/APT/image integration, no auto-deploy)
  lists/                   build-eblocker-lists-deb.sh + notes
  vm-image/                VM image workflow notes (scripts in tools/vm/)
tools/apt-server/          signed APT server + publish.sh +
                           sync-github-releases.sh + install-github-sync-cron.sh
                           (GitHub release -> APT) + local lists refresh scripts
tools/vm/                  build-vm-image.sh, eblocker-apt-lan-ca.crt,
                           eblocker-vm.sh, upnp-lab.sh, visual-check.mjs
tools/rpi/                 build-rpi-image.sh (Raspberry Pi OS Lite 64-bit
                           Bookworm ARM64 image; qemu-user chroot, multiarch
                           packages, APT LAN CA/Repo, `.img.xz` + SHA256SUMS)
tests/                     verification scripts (Playwright/API/QGA)
evidence/                  complete verification evidence (logs, JSON,
                           screenshots, build serial logs)
patches/                   local git patches for eblocker/crypto changes
artifacts/                 SHA256SUMS + notes for image binaries (outside git)
```

`subprojects/` contains all 25 sibling repositories of the eblocker GitHub
organisation. `subprojects/README.md` records upstream URLs, branches and
imported commit hashes. Tracked files were imported with `git archive` (no
nested `.git`, `target/` or `node_modules/`; generated outputs of
`eblocker-lists` are excluded, while `ddg-tr-as-easylist` is imported in
full). Local Maven `settings.xml` files and the upstream private license
key/cert from `eblocker-build` are excluded; see `subprojects/README.md`.

## What changed relative to separate repositories

* The eBlocker main project stays at the repository root, so its Maven
  reactor, `mvnw`, UI, docs and `.github/workflows` work as before.
* `tools/apt-server/refresh-eblocker-lists.sh` now defaults to
  `subprojects/eblocker-lists` (override with `EBLOCKER_LISTS_DIR`). Maven
  settings are optional: `EBLOCKER_MAVEN_SETTINGS`, local
  `subprojects/eblocker-lists/settings.xml`, root `settings.xml`, or offline
  mode (`-o`) with the local `~/.m2` cache.
* `workflows/eblocker/build-dependencies.sh` builds and installs the local
  Maven prerequisites (`eblocker-top`, `netty-icap`, `eblocker-crypto` 2.9.8,
  `eblocker-registration-api`) from `subprojects/`; no GitHub Packages token is
  needed. `workflows/eblocker/build-eblocker-packages.sh` uses it, installs the
  root reactor (including `eblocker-icapserver:4.7.0` for the lists builder)
  and builds/publishes the four app packages.
* `subprojects/eblocker-lists` builds against `eblocker-icapserver:4.7.0` from
  this repository; its pom and sources were adapted for the current
  dependencies and the atomic temp-file handling. The stale
  `subprojects/*/.mvn/maven.config` files referencing excluded `settings.xml`
  files were removed.
* `tools/vm/build-vm-image.sh` uses the built packages from the local APT
  repository (now including `eblocker-lists`) and writes the final image with
  the local APT LAN CA and `https://10.0.17.138/eblocker`.
* The Proxmox deployment workflow is in `workflows/proxmox/` (see its README
  for the exact VM 106 / `10.0.17.90` deployment).
* `tools/rpi/build-rpi-image.sh` builds a Raspberry Pi Imager compatible ARM64
  image from Raspberry Pi OS Lite 64-bit Bookworm using the `Architecture: all`
  eBlocker packages plus the arm64-native `eblocker-coredns`,
  `eblocker-network-tools` and `eblocker-squid` packages; see
  `docs/RASPBERRY_PI_IMAGE.md`.
* Tests and evidence are kept in-tree: `tests/`, `evidence/`,
  `docs/PROXMOX_VM_106_REPORT.md`, `docs/VM_IMAGE.md`,
  `docs/RASPBERRY_PI_IMAGE.md`, `docs/APT_SERVER.md`,
  `docs/GITHUB_ACTIONS.md`.
* Legacy source snapshots are archived in place and documented in
  `docs/LEGACY.md`: RestExpress (replaced per ADR-0009), the Ruby components
  (including their gemspecs) and other unbuilt reference subprojects are not
  part of build/release and receive no dependency fixes. Dependabot
  version-update scans exclude their paths. The stale unused `cling-core`,
  `cling-support` and `commons-lang` 2.x dependency-management entries were
  removed from `eblocker-parent` and `eblocker-top`; the RestExpress
  Dependabot PRs #29–#31 were closed as legacy.

## Current release state

* **4.7.0 release preparation (in preparation; 2027-01-02; base main `ee5e71ae`; version bump `4.6.14` → `4.7.0`; published snapshot remains `v4.6.14`):**
  `release/4.7.0` is a feature and hardening release: Tor strict mode
  (#92, fail-closed IPv4/IPv6/QUIC/outage, CoreDNS `0.9-14` `strictrefuse`,
  Tor-Doktor/probes), Personal Firewall decision transparency (#97),
  Doctor/device analysis (#98/#99), Developer statistics hub and windowed
  DNS cache (#95/#96, `dns_cache_bins`), WireGuard phases 1–4
  (#93/#107 server Lite/Full IPv4/Full IPv6+DNS push, provider and
  authorization, v7 backup), updater overhaul (#80), diagnostics privacy
  (#102/#103), history archive/USB-verified factory reset (#109/#134),
  HTTPS exception suggestions and v7 backup (#101), security hardening
  (#205–#214: root-only updater/DHCP logs, root-safe diagnostics
  read/publish C-1 fix, `recorded_domains` purge, SSL audit-ID partial
  import) and Dependabot bumps (Maven Wrapper `3.4.1`, enforcer `3.8.0`,
  zxing `3.6.0`, vite `8.4.6`, vue-tsc `3.4.5`). CoreDNS package `0.9-14`;
  configuration reference 457 keys (no new key in the final hardening
  follow-ups). **No new 4.7.0 VM/RPi images** (latest VM 4.6.4, latest RPi
  4.6.8; Pi off/not on site; manifests/`artifacts/SHA256SUMS` unchanged; no
  user image decision requested); no package/image build, tag, GitHub
  Release or APT sync was performed in preparation. Prep checks: Maven
  4682 icapserver tests (0 failures/errors, 7 skipped) + 86
  certificate-validator + baseconfig 0; UI Vitest 105 files / 1382 tests,
  typecheck + SPA builds; Go license-server and CoreDNS Go tests (6
  packages); CI shell/helper suites incl. `test-dhcp-log-hardening` 33 PASS;
  VM106 follow-up live QA PASS with exact released 4.6.14 baseline restored.
  Evidence: `/var/lib/eblocker-vm/evidence/4.7.0/prep/`,
  `/var/lib/eblocker-vm/evidence/qa-followups-final-vm106/REPORT.md`.
* **Final 4.6.14 hotfix release (previous published snapshot; 2026-12-31):** `v4.6.14`
  uses annotated tag object `55d1fb475b81d7fbcc82dcb53e3d6e6303ce2ff5`
  (`eBlockerOS 4.6.14`) dereferencing to merge commit
  `f033ec54f43eca989fad1c65bb933e8e43154b48` (`Merge pull request #79`;
  prep PR #79 `e655ffe0`/merge `f033ec54`, export-fix PR #78
  `0878e9ee`/merge `3da3eaf6`; PR Verify `52950937247` success, main Verify
  `52952316092` success Attempt 1; PR #78 PR Verify `52948492753` success
  4m31s, main Verify `52949209945` success 5m09s). GitHub Release ID
  `505269868` (`eBlocker v4.6.14`, latest, 42 assets = 41 `.deb` +
  `SHA256SUMS`, total 249,449,142 B, `SHA256SUMS` 4,690 B SHA-256
  `cd181d67f5f989b866dc7905da4c41c133e52e544f8b2d5d4f7a76214199ea1b`,
  41/41 OK, notes 22,545 B, Full Changelog `v4.6.13...v4.6.14`); `Release
  packages` run `52953828081` success Attempt 1 (12m06s, all 7 jobs green).
  After publish: 0 `lists-*`, 25 `v*` releases. It fixes the 4.6.13
  device-export regression (DEFECT-1): raw export response
  (`.noSerialization()`), non-conflicting `type` query parameter
  (`?type=csv|tsv|xlsx`, default CSV, unknown 400; HTTP server reserves
  `format`), strict `Format.fromString`, UI `?type=`, docs (DATA_FLOW/RUNBOOK,
  4.6.13 splash URL text) and real HTTP `DeviceExportHttpIntegrationTest`
  (CSV/TSV 200 lossless, XLSX 200 valid OOXML, default CSV 200, format=csv/
  type=pdf 400, no auth 401, POST 405). All 4.6.13 contents retained
  (CalimerO76 backlog PRs #65/#67/#69/#70/#72/#74, README #73, CoreDNS
  `0.9-13` with `cachestats`). Packages: app/UI/baseconfig/
  certificate-validator `4.6.14.20261231111111`, lists
  `3.1.0~daily+20261231111233` (fresh mirror, 104 files, HaGeZi 5,613,722 /
  2,808,399 B), CoreDNS `0.9-13` unchanged, Squid/-common
  `7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports; canonical
  `/var/lib/eblocker-vm/final-release-4.6.14/` 41/41 OK. APT sync
  `tag=v4.6.14`/`requested_release=v4.6.14` (42 assets/41 packages):
  41/41 byte-identical, 24 stanzas/arch, **505 checks OK / 0 failures**,
  gpgv OK, attempt 1 exit 0 in 19 s, simulation 24/24 (234 newly installed),
  internal/LAN/external `37.221.92.10` HTTP 200 `verify=0`, 13 keys/sources
  and 4.6.13 canonical set unchanged. Final VM106 live verification with
  released packages: **65/65 PASS, 0 FAIL** (Before/APT/Reboot 14/14 incl.
  CoreDNS stays `0.9-13`; Guard/Posture/License 8/8; DEFECT-1 Export Fix
  Proof & 4.6.13 Feature Sanity 15/15 — CSV 4,537 B 16×19 lossless, TSV
  4,533 B 17×19, XLSX 4,669 B valid OOXML `Devices`, default 200 CSV,
  `type=pdf`/`format=csv` 400, no auth 401, POST 405, real UI downloads and
  full 16-device export under search filter, DNS cache/central rules sanity;
  UI 4.6.14 11/11; Functional Regression 9/9; Final 8/8, final boot
  `b51eee1f-3275-4db4-bfb5-7b26053d8b4f`, dpkg-list SHA `e9ed2a7f…5542`,
  Corefile `a4bf2a48…eb0c`, both shadow root fields `!`, 0 failed units, 10
  core services `NRestarts=0`, 0 App/Journal ERROR; harness notes
  transparent). Prep checks: Maven 3251 icapserver tests (0
  failures/errors, 7 skipped) + 86 certificate-validator + baseconfig 0,
  Vitest 760/760 in 60 files, vue-tsc + five SPAs, Go license-server 129
  PASS lines/`go vet`, CoreDNS Go tests 6 packages, CI release-assets 7/7,
  developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid
  boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8, shellcheck 0, config-reference
  426 keys, markdown 74 files/313 links/0 missing; secret scan 0. No new
  4.6.14 VM/RPi images (latest VM 4.6.4, latest RPi 4.6.8; Pi off/not on
  site). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md`.
* **Final 4.6.13 release (historical; superseded by 4.6.14 hotfix; 2026-12-31):** `v4.6.13`
  uses annotated tag object `d7849c74…` (`eBlockerOS 4.6.13`) dereferencing
  to merge commit `1b4644b5aeb15c7719c2875dc47d19f340a41407` (`Merge pull
  request #76`; prep PR #75 `f70bae49`/`cf9a7265`/merge `6b5f30fa`; CoreDNS
  `0.9-13` bump PR #76 `ad4d12b4`/merge `1b4644b5`; PR Verify `52937937174`
  success, main Verify `52939496082` success Attempt 1; PR #76 PR Verify
  `52941302853` success, main Verify `52941985537` success Attempt 1).
  GitHub Release ID `505189937` (`eBlocker v4.6.13`, 42 assets, 249,468,388 B,
  `SHA256SUMS` `52c01c57…5678`, 41/41 OK, notes 35,388 B, Full Changelog
  `v4.6.12...v4.6.13`); `Release packages` run `52942846949` success Attempt 1
  (12m15s, all 7 jobs green); after publish 0 `lists-*`, 24 `v*` releases.
  Based on `origin/main` `c16376ee` (PRs #65/merge `68139679`, #67/merge
  `5b619518`, #69/merge `c425cc9c`, #70/merge `d0fa43ab`, #72/merge
  `4bd0e0ca`, #74/merge `c16376ee`; 4.6.12 docs finalization PR #71/merge
  `0a01c286`; README rewrite PR #73/merge `4401dddc`), project version
  `4.6.13`, CoreDNS `0.9-12` -> `0.9-13` (rebuilt with `cachestats`).
  Contents: CalimerO76 backlog — firewall/DNS/device switch fixes, backend
  recording/usage/statistics/device cleanup/CoreDNS fixes,
  backup/restore/factory-reset security incl. server-side reset gating and
  REST-01/02/03, UI features (device columns/export, personal firewall
  recording, partially-blocked explanation, DNS cache info, events, IPv6,
  quick help), central domain rules, UI/table/navigation/a11y fixes; all
  4.6.12 contents retained. Packages: app/UI/baseconfig/certificate-validator
  `4.6.13.20261231095159`, lists `3.1.0~daily+20261231095310`, CoreDNS
  `0.9-13`, Squid/-common `7.8-1+eblocker4`, network-tools `2.4.5`, 29
  backports; canonical `/var/lib/eblocker-vm/final-release-4.6.13/` 41/41 OK.
  APT sync `v4.6.13` (41/41 byte-identical, 505 checks OK attempt 1 in 20 s,
  13 keys/sources and 4.6.12 canonical set unchanged). Final VM106 live
  verification with released packages: **61/65 PASS, 4 FAIL = DEFECT-1
  device export** (Before/APT/Reboot 14/14 with 6 upgrades incl. CoreDNS
  `0.9-12 → 0.9-13`, Corefile `a4bf2a48…eb0c`, dpkg-list SHA
  `59a0b727…b5f9`; Guard/Posture/License 8/8; New 4.6.13 Features 11/15:
  DNS cache info PASS, central rules PASS, device export 4 FAIL
  (`format` reserved → 400; missing `.noSerialization()` → 500 nesting
  depth); UI 4.6.13 11/11; Functional Regression 9/9; Final 8/8, final boot
  `a1ec2b86-4076-45e7-a5f5-5f83f9da8c2f`, both shadow root fields `!`, 0
  failed units, 10 core services `NRestarts=0`, 0 App/Journal ERROR).
  Prep checks: Maven 3247 icapserver tests (0 failures/errors, 7 skipped) +
  86 certificate-validator + baseconfig 0, Vitest 760/760 in 60 files,
  typecheck/five SPAs, Go license-server 129 PASS lines/`go vet`, CoreDNS Go
  tests 6 packages, CI release-assets 7/7, developer-scripts 35/35,
  security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC 6/6,
  helpers 8/8 + 8/8, shellcheck 0, config-reference 426 keys, markdown 313
  links/0 missing. No new 4.6.13 VM/RPi images (latest VM 4.6.4, latest RPi
  4.6.8; Pi off/not on site). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913,release-apt,vm106-final,docs-final}/REPORT.md`.
* **Final 4.6.12 release (historical; superseded by 4.6.13/4.6.14; 2026-12-31):** release `v4.6.12` uses annotated tag object `5f4749ae316f9326600c32786ff99190888f4367` (`eBlockerOS 4.6.12`) dereferencing to merge commit `e475fbdbff95d90805f0a883c170913a6362c693` (`Merge pull request #68`; parents `cb3fea07` + `c1fb8b43`; PR #66 hotfix `683a3c65`/merge `cb3fea07`, PR #68 cleanup `c1fb8b43`/merge `e475fbdb`, prep PR #64 `1b0c7950`/merge `1a0a0d88`; PR Verify `52910086215` Attempt 2 after known flake, main Verify `52911237769` Attempt 1). GitHub Release ID `505019748` (`eBlocker v4.6.12`, latest, `draft=false`, `prerelease=false`, published 2026-12-31T06:56:15Z), **42 assets** = 41 `.deb` + `SHA256SUMS` (4,690 B, SHA-256 `6a646b54c09861fe87060dbc0e9c322aa4054c8091155f0e08f011b93b11835c`, 41/41 OK, total 249,346,108 B), notes 28,731 B (Full Changelog `v4.6.11...v4.6.12`); `Release packages` run `52918479932` success Attempt 1 (8m18s, all 7 jobs green). The first attempt run `52912607028` failed (12m38s) on upstream HaGeZi HTTP 404 (old tag `979c3bbe` deleted before any release existed); PR #66 switched all 7 HaGeZi list URLs to `https://hagezi-mirror.dnsbunker.org/...`, PR #68 pruned all old `lists-*` releases/tags (after release: 0 `lists-*` releases, 23 `v*` releases). Content: boot-time Developer Mode guard (PR #62, merge `750bec2c`, commit `3548c364`: `eblocker-developer-guard.service`, offline `activation.json` verification with packaged root-owned public key/device id, fail-closed lockdown removing the root password hash from `/etc/shadow` and `/etc/shadow-` via `developer_shadow_lock`, root/developer SSH keys/drop-in and SSH stop/disable, active token no-op, hash-removing `developer_root_lock` on deactivation/factory reset, known limit boot-time + manual unit start), all 4.6.11 contents retained (Developer Mode/license service PR #58/merge `2fbe6af4`, license-domain follow-up PR #60/merge `3fd859b0`), DE/EN release notes/splash/message center link `v4.6.12` with 3 highlights and 4.6.11 history. Project version `4.6.12` (POMs; `eblocker-lists` dependency on `eblocker-icapserver:4.6.12`). Canonical package set `/var/lib/eblocker-vm/final-release-4.6.12/` (42 assets, 41/41 OK): app/UI/baseconfig/certificate-validator `4.6.12.20261231064930`, lists `3.1.0~daily+20261231065039`, CoreDNS `0.9-12`, OpenSSH `1:10.7p2-1+deb12u0.eblocker1` (14 packages), Squid `7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports versions-equal to 4.6.11. APT sync state `tag=v4.6.12`/`requested_release=v4.6.12` (42 assets/41 packages): source/pool/canonical 41/41 byte-identical, 0 old entries, 24 stanzas/arch, **505 checks OK**, 0 failures, attempt 1 exit 0 in 19 s, gpgv/13 key-source files/`eblocker-apt.gpg`/4.6.11 canonical set unchanged, external via `37.221.92.10` HTTP 200 `verify=0`, LAN/internal HTTP 200, simulation 24/24 with 234 newly installed. Final VM106 live verification with released packages: **63/63 PASS, 0 FAIL** (Before-Baseline & APT Upgrade/Reboot 13/13, Default Posture & License Domain 8/8, Tamper Test Inactive 3/3, Fail-Closed Token Cases 4/4, Active Positive Test & Deactivation Hash Removal 7/7, UI 4.6.12/Message Center/Core Smoke 11/11, Functional Regression 9/9, Final Cleanup & Verification 8/8; final boot `60f5994d-3be9-4197-9e06-677876d2e38d`, dpkg-list SHA `b124b18d…624f`, counts 16/18/8/19/14/7, Corefile `4ed8ecaa…44f8` and `/etc/hosts` `5c2f3d2b…0616` byte-identical, 0 failed units, 10 core services `NRestarts=0`, 0 App/Journal ERROR; defects none). **No new 4.6.12 VM/RPi images** (latest VM image 4.6.4, latest RPi image 4.6.8; Pi off/not on site; manifests/context unchanged). Evidence: `/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-hotfix/hagezi,release-apt,vm106-final,docs-final}/REPORT.md` and `/var/lib/eblocker-vm/evidence/lists-release-cleanup/REPORT.md`.
* **Final 4.6.11 release (historical; superseded by 4.6.12/4.6.13/4.6.14; 2026-12-31):** release
  `v4.6.11` uses annotated tag object
  `494d79dfd3c57eaa84c541013a65789878232f16` (`eBlockerOS 4.6.11`)
  dereferencing to merge commit
  `204299e70309e2294184e40b941e6bff2424efd5` (PR #61; parents `3fd859b0` +
  `0d2cdcb8`; prep commit `0d2cdcb8`; PR Verify run `52899775207` success
  Attempt 1; main Verify run `52901017236` success Attempt 1). GitHub
  Release ID `504918617` (`eBlocker v4.6.11`, latest, `draft=false`,
  `prerelease=false`, published 2026-12-31T04:45:51Z) has **42 assets**
  (41 `.deb` + `SHA256SUMS`, 249,332,422 B) and 29,099 B DE/EN release
  notes (Full Changelog `v4.6.10...v4.6.11`); `Release packages` run
  `52902391039` `completed/success` Attempt 1
  (2026-12-31T04:35:37Z–04:45:54Z, 10m17s, all seven jobs green). Project
  version **`4.6.11`** (application POMs, UI `package.json`/`package-lock`,
  `eblocker-lists` dependency on `eblocker-icapserver:4.6.11`).
  `eblocker-coredns` is **`0.9-12`** (CoreDNS 1.15.0 / Go 1.27.5 / go-redis
  9.6.3; hardened unit/Unbound drop-in, `localzones` retained; rebuilt same
  version with new hashes); OpenSSH backport is
  **`1:10.7p2-1+deb12u0.eblocker1`** (14 amd64/arm64 packages); Squid/-common
  `7.8-1+eblocker4` and network-tools `2.4.5` identical to 4.6.10; 29
  backports; lists `3.1.0~daily+20261231043748`. Contents: PR #58 Developer
  Mode and license service (merge `2fbe6af4`) and PR #60 license-domain
  follow-up (merge `3fd859b0`), detailed in the preparation block below.
  Canonical package set `/var/lib/eblocker-vm/final-release-4.6.11/`
  (41 `.deb` + `SHA256SUMS` 4,690 B, SHA-256
  `a51e27d38cb5385039fc262cb07992ef905cbe56795350d83834fe18ffe26113`,
  41/41 OK): app/UI/baseconfig/certificate-validator
  `4.6.11.20261231043649`, lists `3.1.0~daily+20261231043748`, CoreDNS
  `0.9-12`, 14 OpenSSH packages `1:10.7p2-1+deb12u0.eblocker1`,
  Squid/-common `7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports
  versions-equal to 4.6.10. APT sync state `tag=v4.6.11`,
  `requested_release=v4.6.11` (42 assets, 41 packages): source/pool/canonical
  41/41 byte-identical, 0 old entries, 24 stanzas/arch, **505 checks OK / 0
  failures**, attempt 1 exit 0 in 19 s
  (`2026-12-31T04:47:23Z–04:47:42Z`), gpgv/13 key/source files/
  `eblocker-apt.gpg`/`final-release-4.6.10` unchanged, external via
  `37.221.92.10` HTTP 200 `verify=0`/24 stanzas/gpgv OK, LAN/internal HTTP
  200, simulation 24/24 with 234 newly installed. Final VM106 live
  verification with released packages: **72/72 PASS, 0 FAIL**
  (Upgrade & Baseline 4.6.11 17/17; Default Posture & License Domain 8/8;
  Developer Mode Activation/Features/Teardown 16/16; UI 4.6.11 11/11;
  Functional Regression 9/9; Final Cleanup & Verification 11/11; 5 upgrades
  + 2 expected new `openssh-server`/`openssh-sftp-server`, 0 removals;
  default posture inactive/19/19 403/default domain URL;
  `/license/` 302 → `/license/admin`, `healthz` 200, admin 200 system CA
  verify=0; token `0600`/`0700` Ed25519 reboot-persistent; UI deactivation
  teardown; final boot ID `1f1c2e60-7f48-4ef8-991d-e4e30c7ff6c0`, dpkg hash
  `07375489…1f29`, counts 16/18/8/19/14/7, Corefile `4ed8ecaa…44f8` and
  `/etc/hosts` `5c2f3d2b…0616` byte-identical, 0 failed units, 10 core
  services `NRestarts=0`, 0 App/Journal ERROR). Prep test counts at release:
  Maven 3172 icapserver tests (0 failures/errors, 7 skipped; +144 vs 4.6.10
  from 13 Developer-Mode test classes), 86 certificate-validator, baseconfig
  0; Vitest 695/695 in 52 files; Go license-server 129 PASS lines (44
  top-level + 85 subtests), `go vet` PASS; CI release-assets 6/6,
  developer-scripts 24/24, security-hardening 9/9, CoreDNS 4/4, Squid 8/8,
  QUIC 6/6, helpers 8/8 + 8/8. **No new 4.6.11 VM/RPi images** (latest VM
  image 4.6.4, latest RPi image 4.6.8; Pi off/not on site; manifests/context
  unchanged; no 4.6.11 entries). At 4.6.11 finalization main additionally
  carried the merged 4.6.12 boot-time Developer-Mode guard (PR #62, merge
  `750bec2c`, commit `3548c364`; now part of the 4.6.12 release above).
  Post-release follow-ups (not
  4.6.11 blockers): Debian Bookworm OpenSSL (announced 2026-01-26)/sudo/
  glibc/polkit; RPi kernel 6.12.25; long-term `script_wrapper` helper split;
  CI timing flake `tests/ci/test-squid-boot-race.sh`; F2/F3 backup-import
  follow-ups; H4 explicit forward proxy 3128; npm 5 moderate dev-chain
  advisories (`npm audit --omit=dev`: 0); operator custody/backup of license
  signing key, rotation secret and admin password hash; trademark/legal
  review. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.
* **4.6.11 preparation (historical; superseded by final 4.6.11 release):** branch
  `release/4.6.11` based on `origin/main` `3fd859b0` (Merge PR #60
  `fix/license-domain-url`, commit `fbcdb70a`; PR #58 `feat/developer-mode`
  merge `2fbe6af4`). It bumps the project version to **`4.6.11`** (POMs
  root/parent/baseconfig/certificate-validator/icapserver/ui, UI
  `package.json`/`package-lock.json`, `eblocker-lists` dependency on
  `eblocker-icapserver:4.6.11`) and adds Developer Mode plus the license
  service: Go service `tools/license-server` (container
  `eblocker-license-server` on the APT host `10.0.17.83:18091`, state
  `/var/lib/eblocker-license/`, standard license `FAMLFT` `WOL,BAS,PRO,FAM`,
  rotating 8-character developer key via HMAC-SHA256 current+previous 60 s
  step, bcrypt-protected rate-limited admin page with
  `HttpOnly; Secure; SameSite=Strict` session cookie, Ed25519-signed
  device-bound activation tokens without expiry, `POST
  /license/api/v1/developer/activate`, `GET /license/healthz`, fail-closed
  `DOCKER-USER` firewall allowing TCP 18091 only from ShieldPM
  `10.0.17.138`); device activation/token persistence
  (`DeveloperModeService`/`DeveloperActivationClient`, `activation.json`
  `0600` in `0700` under `/opt/eblocker-icap/developer`, offline verification,
  full teardown on deactivate/invalid token/factory reset); Developer page
  tabs (Access, Logs & Debug, Services, Certificates, Tools incl. DNS/system)
  and browser web console (fixed 100x30 PTY `/bin/login` over Jetty WebSocket
  with one-time 30 s ticket, 15 min idle); allowlisted `developer_*` helpers
  via `script_wrapper` and default SSH lockdown unchanged; license admin
  canonical external URL `https://apt-eblocker.clawsucht.eu/license/` (`GET
  /license/` -> `302` `/license/admin`) via TLS-only ShieldPM vhosts, LAN IP
  internal fallback only, temporary `/etc/hosts` entry for internal tests
  (PR #60). Package baselines unchanged: CoreDNS `0.9-12`, OpenSSH
  `1:10.7p2-1+deb12u0.eblocker1`, Squid `7.8-1+eblocker4`, network-tools
  `2.4.5`, 29 backports. DE/EN release notes/splash/message center target
  `4.6.11` (`v4.6.11`) with 3 highlights and history note for all 4.6.10
  contents. Prep checks: Vitest **695/695 in 52 files**, typecheck/five SPAs,
  Maven `3172 icapserver tests (0 failures/errors, 7 skipped), 86 certificate-validator tests, baseconfig 0 tests`, Go license-server `go test ./...`/`go vet ./...`, CI
  release-assets 6/6, developer-scripts 24/24, security-hardening 9/9,
  CoreDNS 4/4, Squid boot-race 8/8, QUIC unit 6/6 and helper tests
  8/8 + 8/8. **No new 4.6.11 VM/RPi images** (latest VM image 4.6.4, latest
  RPi image 4.6.8; Pi off/not on site). No push, tag, GitHub release,
  package/image build or APT sync was performed in this preparation; at that
  time the published release remained `v4.6.10`. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.11/prep/REPORT.md`.
* **Final 4.6.10 release (historical; superseded by final 4.6.11 release):**
  release `v4.6.10`
  uses annotated tag object
  `186880e995b0bedd0ba700d608de80328b3cf588` (`eBlockerOS 4.6.10`)
  dereferencing to merge commit
  `89321ba0993afc8ca6914d00a455ad256bb88589` (`Merge branch
  'release/4.6.10' into main`; parents `4335b3b1` + `35f2b235`; `main` =
  `89321ba0`). GitHub Release ID `504233110` (`eBlocker v4.6.10`, latest,
  `draft=false`, `prerelease=false`, published 2026-12-30T16:53:29Z) has
  **42 assets** (41 `.deb` + `SHA256SUMS`, 248,829,532 B) and 5,900 B
  release notes (Full Changelog `v4.6.9...v4.6.10`); `Release packages`
  run `52794273972` `completed/success` Attempt 1
  (2026-12-30T16:42:07Z–16:53:33Z, all seven jobs green). Project version
  **`4.6.10`** (application POMs, UI `package.json`/`package-lock`,
  `eblocker-lists` dependency on `eblocker-icapserver:4.6.10`).
  `eblocker-coredns` is **`0.9-12`** (CoreDNS 1.15.0 / Go 1.27.5 / go-redis
  9.6.3; 0.9-11 added the hardened unit/Unbound drop-in and
  hide-identity/version, 0.9-12 is a clean VM106-retest rebuild without code
  changes; `localzones` retained); OpenSSH backport is
  **`1:10.7p2-1+deb12u0.eblocker1`** (14 amd64/arm64 packages, pinned
  Debian-sid `openssh_10.7p2-1` sources); Squid/-common stay
  `7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports (OpenSSH version
  updated), lists `3.1.0~daily+20261230164949`. Contents: PR #56 security
  hardening (`icapBindAddress=127.0.0.1` loopback ICAP 1344; systemd
  hardening for eblocker-coredns/certvalidator/squid/unbound with
  `NoNewPrivileges=true` and the documented NNP-neutral `icapserver` profile
  for setuid `script_wrapper`; `squid_reconfigure` uses
  `systemctl is-active/reload` + pidfile/service fallback instead of
  `pidof`/procfs; Squid `httpd_suppress_version_string on`/Server header
  deny and Unbound `hide-identity`/`hide-version`; sysctl
  `/etc/sysctl.d/90-eblocker-hardening.conf` with `kptr_restrict=1`,
  `ptrace_scope=1`, `kexec_load_disabled=1`, `bpf_jit_harden=2` and
  `rp_filter` unchanged/documented; commits `0098e03d`, `11a81e2d`) and
  OpenSSH 10.7p2 backport (`0c0fd626`) and DNS over TCP/53 merged from
  `feat/dns-tcp-53-4610` (commits `d471cc9f`, `636c7869`, `aa645d9a`:
  firewall NAT mirrors UDP/53 to TCP/53 IPv4+IPv6, TC-bit/client retry,
  filter over TCP, separate upstream TCP fallback, `/stats` scope; VM106 dev
  **74/74 PASS**, rollback 4.6.9 clean; limits: dynamic IPv6 host rules,
  `::1:53` loopback boundary, `tun33`/Tor/VPN views not live-tested).
  Canonical package set `/var/lib/eblocker-vm/final-release-4.6.10/`
  (41 `.deb` + `SHA256SUMS` 4,690 B, SHA-256
  `9f7c4ebe659896a58ff47211c2f4f179598923fd65afed83d17e0ee42482959a`,
  41/41 OK): app/UI/baseconfig/certificate-validator
  `4.6.10.20261230164612`, lists `3.1.0~daily+20261230164949`,
  CoreDNS `0.9-12`, 14 OpenSSH packages `1:10.7p2-1+deb12u0.eblocker1`,
  Squid/-common `7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports
  (no 10.6p2 packages). APT sync state `tag=v4.6.10`,
  `requested_release=v4.6.10` (42 assets, 41 packages): source/pool 41/41
  byte-identical, 0 old entries, 24 stanzas/arch, **505 checks OK**,
  gpgv/keys 13/13 unchanged, LAN-CA/ZeroSSL 5/5 HTTP 200 `verify=0`,
  Docker simulation 24/24; attempt 1 succeeded in 22 s
  (`16:54:45Z–16:55:07Z`), container already healthy. Final VM106 live
  verification with released packages: **285/285 PASS, 0 FAIL** + 20/20
  read-only final check (8 version upgrades + 1 same-version Squid
  reinstall = 9 APT entries, 0 new/removed, 3 reboots 24.2/24.2/24.0 s,
  final boot ID `792c118c-5e6a-4065-82d9-5e9402175b53`, 0 failed units, 10
  core services `NRestarts=0`, CoreDNS live binary equal to release, no
  sshd/port 22; Upgrade/Baseline 21/21, Hardening/OpenSSH/Version-Hiding
  34/34, DNS over TCP/53 + Localzones 22/22, network 57/57, UI 120/120
  incl. E2E 22/22, cleanup/read-only 31/31; baseline
  16/18/8/19/14/7, Corefile `0451fb70…fc9f` exact, 0 app/journal ERROR in
  final boot). Prep verification (historical): hardening dev Build1 failed
  on VM106 H1/H2/H3 and was fixed by `11a81e2d`; Build2 retest **140/140
  PASS**; OpenSSH 10.7p2 **41/41 PASS** (only client/common, no sshd/port
  22, rollback to 10.6p2 PASS); prep tests on the final commit: UI
  **608/608 in 48 files**, typecheck/five SPAs, Maven **3028 icapserver
  tests (7 skipped) + 86 certificate-validator**, Go 110 PASS/build/race/
  vet, CI/APT/updater/shell/YAML/link checks (report:
  `/var/lib/eblocker-vm/evidence/4.6.10/prep/REPORT.md`). PR #56 CI was
  success on Attempt 2 (Attempt 1 hit the known timing flake
  `tests/ci/test-squid-boot-race.sh` “wait helper timed out too early
  (456 ms)”, rerun green, test not weakened). **No new 4.6.10 VM/RPi
  images** (user decision continued): latest VM image remains 4.6.4
  (`eblocker-vm-4.6.4.20261224160745-amd64.qcow2`, SHA `dcb7f348…`), latest
  RPi image remains 4.6.8
  (`eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`, SHA `2920f1a6…`);
  Pi is off/not on site (no Pi verification). Context/manifests unchanged
  (`images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS`
  4 lines, context `SHA256SUMS` 4/4; no 4.6.10 entries); product
  images/context read-only checked and byte-identical before/after. Out of
  scope/follow-ups: Debian Bookworm fixes (OpenSSL announced 2026-01-26,
  sudo/glibc/polkit), RPi kernel 6.12.25 separately, long-term
  `script_wrapper` helper split, CI timing flake
  `tests/ci/test-squid-boot-race.sh` (PR #56 Attempt 1, rerun green, not
  weakened), H4 explicit forward proxy 3128 pre-existing intercept
  behavior, F2/F3 backup-import follow-ups, DNS over TCP/53 limits. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.10/{prep,release-apt,vm106-final,docs-final}/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/security-hardening-4610/`,
  `/var/lib/eblocker-vm/evidence/dns-tcp-feedback-4610/vm106-dev/REPORT.md`
  and `/var/lib/eblocker-vm/evidence/security-check-2026-12/`.
* **Final 4.6.9 release (historical published release; superseded by final
  4.6.10 release):** release `v4.6.9`
  uses annotated tag object `3b0a461b41d2d6dfa26bf3dd583ec2b26420fb06`
  dereferencing to merge commit `8faeb36a115d472677273efdb96063d7ca20d82e`
  (parents `dd572fe5` + `9147994a`; `main` = `8faeb36a`; Main Verify run
  `52702492857` success). GitHub Release ID `503581064` (`eBlocker v4.6.9`,
  latest, 42 assets = 41 `.deb` + `SHA256SUMS`, total 248,211,496 B, notes
  4,290 B) was published 2026-12-30T07:36:28Z by `Release packages` run
  `52702502351` (`completed/success`, Attempt 1, 07:23:13Z–07:36:31Z).
  Canonical set `/var/lib/eblocker-vm/final-release-4.6.9/` 41/41 OK
  (`SHA256SUMS` 4,686 B, SHA-256 `a1bde57e…07c70`): app/UI/baseconfig/
  certificate-validator `4.6.9.20261230072516`, lists
  `3.1.0~daily+20261230072917`, CoreDNS `0.9-10` (CoreDNS 1.15.0 / Go
  1.27.5 / go-redis 9.6.3; `localzones` markers), Squid/-common
  `7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports versions-equal.
  Contents: PR #54 (`301faa92`, `c8a1254a`, `7eb0cd12`, `d605dbe5`,
  `7ea57cbe`, `3e8fc920`, `bb20feaa`) local DNS zones with per-zone
  forwarding, CoreDNS `localzones`, admin API/backup/diagnostics and Vue
  tab `#!/dns/localzones`; Dependabot #52 (Maven Wrapper 3.4.0/Maven 3.10.3,
  `org.tukaani:xz` 1.13) and #53 (`brotli` 1.2.7). APT sync state
  `tag=v4.6.9`, `requested_release=v4.6.9` (42 assets, 41 packages):
  source/pool 41/41 byte-identical, 0 old entries, 24 stanzas/arch,
  **502 checks OK**, gpgv/keys 13/13 unchanged, LAN-CA/ZeroSSL 5/5 HTTP 200
  `verify=0`, Docker simulation 24/24; APT server container restored
  non-destructively with persistent `nginx.conf` path (legacy container
  removed on user request). Final VM106 live verification with released
  packages: **245/245 PASS** + 15/15 read-only final check (6 upgrades,
  0 new/removed, 2 reboots 25.8/24.2 s, 0 failed units, 10 core services
  `NRestarts=0`, Squid wait helper status=0, CoreDNS live binary = release
  `626a69ee…8929` with `localzones`, QUIC UDP 3140, no sshd; regression
  191/191 incl. UI 118/118/E2E 22/22 and network 52/52; local DNS zones
  54/54 incl. UI 22/22, E2E 8/8, privacy 3/3, backup/reboot/F2/F3 14/14;
  baseline 16/18/8/19/14/7; Corefile `0451fb70…fc9f` exact, only new
  optional `localDnsZones=[]`; only drift F3 ID renumbering). Known
  platform-wide follow-ups (not 4.6.9 fixes): F2 `includeKeys=true`
  SSL-context rebind/HTTP-response loss; F3 `UsersBackupProvider`/
  `importDevices` side effects. **No new 4.6.9 VM/RPi images** (user
  decision): latest VM image remains 4.6.4, latest RPi image remains 4.6.8;
  Pi was not verified (off/not on site). `images/SHA256SUMS` 12/12,
  `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4 lines and context
  `SHA256SUMS` 4/4 unchanged; no 4.6.9 image entries. Dependabot API at
  finalization: open #71 (low) and #121 (medium, `minimatch`, opened
  2026-12-30), no open PRs. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.9/{prep,release-apt,vm106-final,docs-final}/REPORT.md`
  and `/var/lib/eblocker-vm/evidence/local-dns-zones/`.
* **Release:** `v4.6.8` (historical; superseded by 4.6.9)
  was published on GitHub as latest, not
  draft/prerelease, on 2026-12-25T02:26:13Z: annotated tag object
  `038d8a593943d21390bcff25b053cde9c670aceb` dereferencing to merge commit
  `6fa2bc9f2ce6449804311a856a87987f3e57c856` (`Merge branch 'release/4.6.8'
  into main`); GitHub Release ID `496842622`; **42 assets** = 41 `.deb`
  files + `SHA256SUMS` (4,684 B, SHA-256
  `9a77a219c8e3a6b96320faf65503f7308e4177fb22c3069ec1726df645d4b6c9`;
  `sha256sum -c` 41/41 OK; 42 assets total 247,549,044 B). Release notes
  (`eBlockerOS 4.6.8 – Shedowe Edition`, Full Changelog
  `v4.6.7...v4.6.8`, link `v4.6.8`, 3,618 B) were set without changing
  assets. `Release packages` run `51707922564` is `completed/success`
  (2026-12-25T02:15:54Z–02:26:18Z, Attempt 1) through all jobs including
  Publish; it transfers build legs via GitHub Actions artifacts (7-day
  retention). Final app build `4.6.8.20261225021754` for
  `eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver`, `eblocker-ui`; `eblocker-lists
  3.1.0~daily+20261225022134`; `eblocker-coredns 0.9-9` (amd64+arm64 rebuilt
  same version; CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3);
  `eblocker-network-tools 2.4.5`; `eblocker-squid`/`eblocker-squid-common
  7.8-1+eblocker4`; 29 Debian Bookworm security backports versions-equal to
  4.6.7/4.6.6 and byte-identical to 4.6.4. Canonical 41-package set
  `/var/lib/eblocker-vm/final-release-4.6.8/` (41 `.deb` + `SHA256SUMS`,
  41/41 OK). APT sync 41/41 byte-identical between release/canonical/source/
  pool, 24 stanzas per arch, **502 checks OK**, 0 old entries, `gpgv`/TLS/
  simulation PASS; state `tag=v4.6.8`, `requested_release=v4.6.8` after
  attempt 1 CDN timeout, cron completion and explicit attempt 3. 4.6.8
  includes PR #49 (`9f06212c`; commits `eeaff768`, `f9c39dcb`, `d0cbb250`):
  Controlbar formats blocked requests readably/decoded/structured
  (`blockedUrlFormat.ts`, `BlockedUrlParams.vue`, `FiltersMenu.vue`,
  `controlbar.css`), origin/path prominent, parameter rows/fragments
  separate, URL decoding per component/parameter, nested `ddforward` up to
  two levels, values >120 chars shortened with full masked `title`, and
  sensitive parameter names, JWT-like values, long hex/Base64 tokens, path
  tokens, credentials and fragments masked as `••••` before rendering so raw
  tokens never reach DOM/title/aria (no new i18n keys; UI **597 tests in 47
  files**, typecheck, five SPAs, browser evidence), and PR #50 (`631fb156`;
  commits `db53299c`, plus PR #49 merge `9f06212c`): Squid
  `missing_content_type` ACL fixed to unquoted `rep_mime_type ^$` (quoted
  `"^$"` was Squid 7.8 file path/empty ACL; no-Content-Type responses
  bypassed the download gate on Squid RESPMOD fallback; now blocked in
  `STANDARD`/`STRICT`, `OFF` HTML-only; dynamic allow unchanged; JUnit
  `SquidStaticConfigTest`/`SquidConfigControllerTest`, Maven **2964
  icapserver tests (7 skipped) + 86 certvalidator = 3050**, VM106 live
  before/after **32/32** checks). DE/EN 4.6.8 release notes/splash/message
  center link `v4.6.8` and retain all older contents/history notes. Final
  live verification: VM106 **42/42 PASS** (Squid ACL 31/31 final and 32/32
  dedicated run, Controlbar 49/49, archive 57/57, QUIC download 12/12, QUIC
  live 14/14, smoke 6/6, Missing-CA 18/18, E2E 20/1/0, baseline
  15/17/8/19/14/7); Pi 4 **304/304 PASS** + E2E 20/1/0 (Controlbar live
  35/35, Squid ACL 32/32, badge 6.34:1, Splash/Messages 4.6.8, Dark 14/14,
  Statusfilter 19/19, Nav 42/42, baseline 13/15/8/14/19/7, hash
  `80906abc…a5e73`, kernel `6.18.70-v8+`/root 235G unchanged). RPi image
  `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz` built: 1,070,427,660 B,
  SHA-256 `2920f1a6…63090`, raw SHA-256 `d90dd032…c4a5c`; offline/chroot
  **556 OK, 0 FAIL** (4 script expectations corrected without weakening),
  auto-expand loop PASS, standard kernel 6.12.25, unchanged repo script, no
  hardware boot. **No 4.6.8 VM image was built** – stopped/deferred on
  explicit user instruction ("Bitte erstmal kein VM image build");
  `images/SHA256SUMS` remains unchanged 12 entries and current VM image
  remains 4.6.4. **Dependabot state:** one open low-severity alert (#71,
  `github.com/redis/go-redis/v9` in
  `subprojects/eblocker-environment-simulator/go.mod`; `main` pins `v9.7.3`,
  rescan pending, not dismissed), 27 dismissed `not_used`, PR #37-fixed
  alerts auto-closed except #71; no Dependabot PR open. Evidence
  `/var/lib/eblocker-vm/evidence/4.6.8/{prep,release-apt,controlbar-url-display,squid-missing-ct,vm106-final,rpi-final,rpi-image-final,docs-final}/REPORT.md`.
* **4.6.7 final release (historical; packages released, no 4.6.7 images):**
  branch `release/4.6.7`
  (base `origin/main` `212e721c` = Merge PR #48; contains PR #47) includes
  PR #47
  (`72599a33`, `01f01956`): download protection now reaches ICAP RESPMOD
  through Squid for responses without `Content-Type` (e.g. real
  `secure.eicar.org/eicar.com`), `text/plain`, `Content-Disposition:
  attachment` and dangerous/archive/document URL suffixes. `squid.static`
  defines `missing_content_type` (`^$`), `content_disposition_attachment`,
  `download_extension` and the combined `download_response` `any-of` ACL;
  `SquidConfigController` adds `text/plain`, `binary/octet-stream`,
  `application/x-download`, `application/force-download` and
  `application/download` to the download-protection MIME types, appends the
  dynamic `adaptation_access eblocker_respmod allow download_response` rule
  only for `STANDARD`/`STRICT`, and rewrites `/etc/squid/mimetypes` and
  `squid.conf` on mode changes; `OFF` stays HTML-only. `eblocker-quic-proxy`
  reaches RESPMOD parity over QUIC/HTTP3 for missing/empty `Content-Type`,
  `text/plain`, download/archive/document/dangerous MIME types,
  `Content-Disposition: attachment` and dangerous/archive/document URL
  suffixes, bounded by `-max-icap-body`, with large media streaming,
  fail-closed ICAP errors and unchanged tunnel/CONNECT paths. EICAR test
  files, archives and documents are inspected again. PR #48 (`212e721c`;
  features `440f9d2d`, test fix `bf1dedcf`) adds Controlbar Tracker/Ads
  detail rows: clicking a domain expands an accessible button
  (`aria-expanded`/`aria-controls`, chevron, Enter/Space) showing the exact
  blocked requests/URLs including path/query/fragment (long URLs wrap,
  `title` = full URL, dark/light styling, DE/EN labels, `PLUG_AND_PLAY_NO_SSL`
  unchanged). `FilterService.processUrls()` groups domain → `urls: string[]`
  with `countBlocked = urls.length`; the backend is unchanged
  (`/api/filter/blockedTrackings|blockedAds` already return the full URLs
  stored by `PageContext`). The HelpCenter close test now asserts the
  `onClose` listener on VTU 2.6. The preparation bumped the project version to **`4.6.7`** (POMs root/
  parent/baseconfig/certificate-validator/icapserver/ui,
  `eblocker-ui/package.json`/`package-lock.json`, `eblocker-lists`
  dependency on `eblocker-icapserver:4.6.7`); `eblocker-coredns` stayed
  **`0.9-9`** (unchanged), `eblocker-network-tools` `2.4.5` and the 29
  Unbound/Tor/OpenSSH backports were unchanged; Squid/-common stayed
  `7.8-1+eblocker4`. DE/EN 4.6.7 release notes/splash/message center linked
  `v4.6.7` (Full-Changelog `v4.6.6...v4.6.7`) and described the
  download-protection fix and the Controlbar blocked-request details (no
  backend change) with no further changes and retained all
  4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents. Prep tests/checks: UI
  **586** tests in **46** files, typecheck, five SPAs; Maven **2963**
  `eblocker-icapserver` tests (7 skipped) + **86**
  `eblocker-certificate-validator` = **3049**; CI helpers (release assets
  6/6, CoreDNS 4/4, Squid 7/7, QUIC unit 6/6, summarize/unittest), APT
  publish/sync, updater, Go coredns/tls-forwarder/quic-proxy (73 top-level
  tests + race/vet), RPi auto-expand loop test read-only against the 4.6.4
  image, shellcheck/bash/YAML/relative links/git diff --check. The final
  4.6.7 release followed: tag `v4.6.7` (annotated tag object `64644975…`)
  on merge `cc1e60f3`, GitHub Release ID `496773484`, 42 assets, Release
  packages run `51695314761` `success`; app/UI/baseconfig/certificate-
  validator `4.6.7.20261225003923`, lists `3.1.0~daily+20261225004323`,
  CoreDNS `0.9-9`, Squid/-common `7.8-1+eblocker4`, network-tools `2.4.5`,
  29 backports; APT sync 502 checks, 41/41 byte-identical (`SHA256SUMS`
  `9ab47e57…`). VM106 final passed 42/43 (the single FAIL was the quoted
  `missing_content_type` ACL, fixed by PR #50 in 4.6.8; mandatory EICAR
  cases and QUIC 12/12 passed); Pi 4 live passed 289/289 + E2E 20/1/0. The
  preparation step itself performed no package/image build, push, tag,
  GitHub release, APT publication or VM106/Pi change. No 4.6.7 VM/RPi image
  was built. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.7/{prep,release-apt,vm106-final,rpi-final,download-gating,controlbar-details}/REPORT.md`.
* **4.6.6 final release (historical; packages released, no 4.6.6 image):**
  branch `release/4.6.6` (base `origin/main` `3ad9284e` = Merge PR #46)
  includes PR #46 (`6bb07287`, `73cf2044`): WebSocket/WebTransport
  handshakes through the real eBlocker ICAP fixed in `eblocker-icapserver`
  (unchanged empty CONNECT/HTTP-200 upgrade responses again return `204 No
  Content`; non-empty responses keep the `200` replacement path) and
  `eblocker-quic-proxy` (exactly equivalent ICAP `200` accepted as
  unchanged, every deviation remains a fail-closed policy replacement;
  normal client/peer tunnel closes/deadlines no longer logged as errors).
  Project version is **`4.6.6`**; `eblocker-coredns` `0.9-9`,
  `eblocker-network-tools` `2.4.5`, 29 backports and Squid/-common
  `7.8-1+eblocker4` are unchanged. The final release followed: tag `v4.6.6`
  (annotated tag object `7c60b09a…`) on merge `d23a77b7`, GitHub Release
  `496713417`, 42 assets, Release packages run `51684008394` `success`;
  app/UI/baseconfig/certificate-validator `4.6.6.20261224231230`, lists
  `3.1.0~daily+20261224231603`, CoreDNS `0.9-9`, Squid/-common
  `7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports; APT sync 502
  checks, 41/41 byte-identical (`SHA256SUMS` `391c960b…`). PR #46 was
  verified by JUnit 5/Go tests and a temporary VM106 live swap with baseline
  restored; no 4.6.6 VM or RPi image was built. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.6/{prep,release-apt,quic-ws-fix}/REPORT.md`.
* **4.6.5 final release (historical; packages released, no 4.6.5 image):**
  branch `release/4.6.5` (base `origin/main` `f89a1b5b` = Merge PR #45)
  includes PR #39 (`f383d8f1`, npm
  minor/patch group: Vite 8.4.5, vue-tsc 3.4.4), PR #40 (`32125660`,
  maven-source-plugin 3.5.0), PR #42 (`0c60ea5d`, Squid first-boot timeout
  hardening: wait-for-certvalidator default 240 s, `TimeoutStartSec=300s`,
  package `eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker4`), PR #43
  (`cd600e67`, IPv6 NDP/ICAP session race fixed via kernel neighbor table
  `ip -6 neigh` + `NeighborDeviceResolver`/`DeviceIpUpdater`/`SessionStore`,
  certvalidator CRL/OCSP address fallback IPv4-first with Host/SNI
  preservation and fail-fast TLS errors, certvalidator starts after
  `eblocker-coredns`), PR #44 (`c2ad5304`, QUIC/HTTP3 WebSocket/WebTransport
  Extended CONNECT through ICAP REQMOD/RESPMOD, 0-RTT early data rejected
  with 425, ECH rejection with `retry_configs` + termination after retry,
  tunnel limits/log hygiene, `webtransport-go v0.12.0`, static amd64/arm64
  binaries rebuilt) and PR #45 (`f89a1b5b`, `HttpsShieldArchiveScanner`
  replaces the ZIP-only scanner for ZIP/RAR4/RAR5 via junrar 8.1.2, 7z via
  commons-compress 1.28.0, TAR, GZIP/BZIP2/XZ via xz 1.12, nested depth 3,
  OOXML/ODF/EPUB deep scan, limits 512 entries/8 MiB/100:1/5 s, STANDARD
  fail-open vs STRICT, Squid MIME forwarding via `SquidConfigController`,
  new Java deps pinned). Project version is **`4.6.5`** (POMs root/parent/
  baseconfig/certificate-validator/icapserver/ui, `eblocker-ui/package.json`
  and `package-lock.json`, `eblocker-lists` dependency on
  `eblocker-icapserver:4.6.5`); `eblocker-coredns` stays **`0.9-9`**
  (unchanged), `eblocker-network-tools` `2.4.5` and the 29 Unbound/Tor/
  OpenSSH backports are unchanged; Squid/-common is `7.8-1+eblocker4`.
  DE/EN 4.6.5 release notes/splash/message center link `v4.6.5` and retain
  all 4.6.4/4.6.3/4.6.2/4.6.1 contents. Tests/checks after bump: UI
  **578** tests in **46** files, typecheck, five SPAs; Maven (exact counts in
  `/var/lib/eblocker-vm/evidence/4.6.5/prep/REPORT.md`), CI helpers (release
  assets 6/6, CoreDNS 4/4, Squid 7/7, QUIC unit 6/6, summarize/unittest),
  APT publish/sync, updater, Go coredns/tls-forwarder/quic-proxy, RPi
  auto-expand loop test read-only against the 4.6.4 image, shellcheck/bash/
  YAML/relative links/git diff --check. The 4.6.5 prep step performed no
  package/image build, push, tag, GitHub release, APT publication,
  VM106/Pi change or force-push. The final 4.6.5 release followed: tag
  `v4.6.5` (annotated tag object `82b8e23b…`) on merge `1c568fda`,
  GitHub Release `496638353`, 42 assets, app/UI/baseconfig/certificate-
  validator `4.6.5.20261224213254`, lists
  `3.1.0~daily+20261224213613`, Squid/-common `7.8-1+eblocker4`, CoreDNS
  `0.9-9`, network-tools `2.4.5`, 29 backports; APT sync 502 checks,
  VM106 46/47 (the single FAIL was the live WebSocket tunnel closing after
  the handshake, fixed by PR #46 in 4.6.6), Pi 4 267/267 + E2E 20/1/0; no
  4.6.5 VM or RPi images were built. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.5/{prep,release-apt,vm106-final,rpi-final}/REPORT.md`.
* **Historical release:** `v4.6.4` was published on GitHub as latest, not
  draft/prerelease, on 2026-12-24T16:18:40Z: annotated tag object
  `c1badf71a7c58129cc1c4e9b16db003fd16e8d04` dereferencing to commit
  `5cbb403aab61b44d3ce02fd26c7995643e10e49e` (`Merge branch 'release/4.6.4'
  into main`; `main` at `5cbb403a`); GitHub Release ID `496343035`; **42
  assets** = 41 `.deb` files + `SHA256SUMS` (4,684 B, SHA-256
  `ce57a8f2cb4e7087c08e0aa45e04b3de7439c78bf60d254c4df5a01b51b7811f`;
  `sha256sum -c` 41/41 OK; 42 assets total 245,944,280 B). Release notes
  (`eBlockerOS 4.6.4 – Shedowe Edition`, Full Changelog `v4.6.3...v4.6.4`,
  link `v4.6.4`) were set on the existing release without changing assets.
  The `Release packages` workflow run `51621167443` is
  `completed/success` (2026-12-24T16:06:07Z–16:18:45Z) through all jobs
  including Publish; it transfers build legs via GitHub Actions artifacts
  (7-day retention). Final app build `4.6.4.20261224160745` for
  `eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver`, `eblocker-ui`; `eblocker-lists
  3.1.0~daily+20261224161043`; `eblocker-coredns 0.9-9` (amd64+arm64 rebuilt
  by the workflow; CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3);
  `eblocker-network-tools 2.4.5` (amd64+arm64, byte-identical to 4.6.3 and
  4.6.2); `eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker3`
  (amd64+arm64/all); 29 Debian Bookworm security backports (Unbound
  `1.26.3-0+deb12u0.eblocker1`, Tor `0.4.9.18-1+deb12u0.eblocker1`, OpenSSH
  `1:10.6p2-1+deb12u0.eblocker1`; versions equal to 4.6.3/4.6.2, 29/29
  byte-identical to 4.6.3 and 24/29 byte-identical to 4.6.2). Canonical
  41-package set: `/var/lib/eblocker-vm/final-release-4.6.4/` (41 `.deb` +
  `SHA256SUMS`, 41/41 OK). Prep/local verification: **2998** Java tests
  (2917 `eblocker-icapserver` incl. 7 skipped + 81
  `eblocker-certificate-validator`; 0 failures/errors), UI **578** tests in
  **46** files, typecheck, all five SPAs, CI helpers (release assets 6/6,
  CoreDNS 4/4/5/5, Squid 6/6, QUIC unit 5/5, summarize 8/8, unittest 8/8),
  APT tests, Go tests, RPi auto-expand loop test
  (`/var/lib/eblocker-vm/evidence/4.6.4/prep/REPORT.md`). Signed multiarch
  APT repository synchronized to the 4.6.4 set (`binary-amd64` +
  `binary-arm64`, 24 stanzas each, 41 pool `.deb` files byte-identical to
  the release, **553 checks OK**, 0 old 4.6.3 entries, `gpgv` key
  `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA + ZeroSSL HTTP 200
  `verify=0`; evidence
  `/var/lib/eblocker-vm/evidence/4.6.4/release-apt/REPORT.md`). 4.6.4
  includes PR #37 legacy cleanup (`b611b1f7`, `docs/LEGACY.md`), PR #38
  build-script hardening and QUIC/Squid first-start races
  (`9010a32d`/`bb6b0dfe`/`01ed8610`), the dependency updates since 4.6.3
  (#15–#23/#25/#27/#28/#34/#35), and DE/EN release notes/splash/message
  center targeting `v4.6.4`; 4.6.3/4.6.2/4.6.1 contents remain included.
  **Dependabot state:** one open low-severity alert (#71,
  `github.com/redis/go-redis/v9` in
  `subprojects/eblocker-environment-simulator/go.mod`; `main` already pins
  `v9.7.3`, GitHub rescan/auto-close pending, not dismissed), 27 dismissed
  `not_used` legacy alerts and five of the six PR #37-fixed alerts
  auto-closed as `fixed`; Dependabot PRs #39 and #40 were open at 4.6.4
  release time and merged later for 4.6.5. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.4/{prep,legacy-deps,release-apt}/REPORT.md`.
* **Historical release:** `v4.6.3` was published on GitHub as latest, not
  draft/prerelease, on 2026-12-24T05:10:46Z: annotated tag object
  `52c7404f86a3115a9bf8ba8935381ab445b5c740` dereferencing to commit
  `1631feed02668114c978ae0c7b1d4a39ec864368` (`Merge branch 'release/4.6.3'
  into main`); GitHub Release ID `495652027`; 42 assets = 41 `.deb` files +
  `SHA256SUMS` (4,684 B, SHA-256 `72e35abc…b8efa`, 41/41 OK; total
  245,848,876 B); `Release packages` run `51513654821` success; app build
  `4.6.3.20261224050112`, lists `3.1.0~daily+20261224050524`, CoreDNS
  `0.9-8`, network-tools `2.4.5`, Squid/-common `7.8-1+eblocker2`, 29
  backports; canonical `/var/lib/eblocker-vm/final-release-4.6.3/` (41/41
  OK); APT sync 41/41 byte-identical, 614 checks OK. Prep/local verification:
  2997 Java tests, UI 578 tests/46 files. `v4.6.2` (tag object
  `eb025c3d00193e821f44e305eb461ce1dbf1be7e` on commit `18e11ea9`, Release
  ID `495316843`, 42 assets, `SHA256SUMS` `59e4b9e0…d20288`), `v4.6.1` (tag
  on `c79c898f`, Release ID `495245964`) and older releases are superseded
  historical records in `CHANGELOG.md` and the dedicated docs/evidence.
* **Project version:** `4.7.0` (release preparation; application POMs,
  `eblocker-ui/package.json`/`package-lock.json` and `eblocker-lists`
  dependency on `eblocker-icapserver:4.7.0`); the latest published/tagged
  release remains `v4.6.14` (Release ID `505269868`, tag object `55d1fb47…` →
  merge `f033ec54`, workflow `52953828081` success Attempt 1 12m06s, 42
  assets, 249,449,142 B, SHA256SUMS `cd181d67…ea1b`, APT sync 505 checks OK,
  VM106 live 65/65 PASS with DEFECT-1 fixed live). 4.6.14 includes PR #78
  (commit `0878e9ee`, merge `3da3eaf6`: device export over real HTTP with
  raw `.noSerialization()` response, `type` parameter and real HTTP tests),
  retaining all 4.6.13 contents (CalimerO76 backlog PRs #65/merge `68139679`,
  #67/merge `5b619518`, #69/merge `c425cc9c`, #70/merge `d0fa43ab`, #72/merge
  `4bd0e0ca`, #74/merge `c16376ee`; docs #71, README #73/merge `4401dddc`;
  CoreDNS `0.9-13` with `cachestats`) and all 4.6.12 and older contents.
  Prep: 3251 icapserver tests (7 skipped) + 86 certificate-validator +
  baseconfig 0, Vitest 760/760 in 60 files, Go license-server 129 PASS lines,
  CoreDNS Go 6 packages, CI scripts green. 4.6.13 was the previous release
  (merge `1b4644b5`, release ID `505189937`, 42 assets, APT 505 checks,
  VM106 61/65 with DEFECT-1 device export fixed in 4.6.14); 4.6.12 older
  (merge `e475fbdb`, release ID `505019748`, VM106 63/63 PASS); 4.6.11
  older still (merge `204299e7`, release ID `504918617`, VM106 72/72 PASS);
  4.6.10 older (merge `89321ba0`, release ID `504233110`, VM106 285/285
  PASS). No new 4.6.10, 4.6.11, 4.6.12, 4.6.13 or 4.6.14 VM/RPi image was
  built; the latest VM image remains 4.6.4 and the latest RPi image remains
  4.6.8.
* **Release preparation history:** 4.6.14 final hotfix release adds the device export PR #78 (see above; 42 assets, 249,449,142 B, `SHA256SUMS` `cd181d67…ea1b`, no new images); 4.6.13 final release followed its prep (see above/project version). 4.6.0 assembled the local canonical
  41-package set (12 eBlocker packages including Squid 7.8 amd64/arm64 and
  CoreDNS 1.15.0/Go 1.27.5 plus 29 Debian Bookworm backports) under
  `/var/lib/eblocker-vm/final-release-4.6.0/` (evidence
  `/var/lib/eblocker-vm/evidence/4.6.0/final-prep/REPORT.md`). 4.6.1 bumped
  the app version, set `eblocker-coredns` to `0.9-8` so APT replaces 4.6.0
  installations, bumped `eblocker-squid`/`eblocker-squid-common` to
  `7.8-1+eblocker2` (unit requires/orders `certvalidator.service`, waits for
  port 7443 via `wait-for-certvalidator`, restarts on failure) and assembled
  `/var/lib/eblocker-vm/final-release-4.6.1/` (evidence
  `.../4.6.1/prep/REPORT.md`). 4.6.2 merged `feat/branding-help` (Shedowe
  Edition branding, independence/trademark disclaimer, rewritten About/Legal
  pages without donation links, sidebar donation CTA removed, integrated
  offline help with 4 categories and 15 topics in DE/EN), bumped the version
  and assembled `/var/lib/eblocker-vm/final-release-4.6.2/` (evidence
  `.../4.6.2/prep/REPORT.md`). 4.6.3 merged `fix/badge-contrast` (toolbar
  badge contrast to WCAG AA 6.34:1 with regression test) and
  `feat/rpi-auto-expand` (first-boot root-partition/ext4 expansion to the
  full SD card, standard Linux kernel unchanged, no dist-upgrade), bumped
  the version, added DE/EN 4.6.3 release notes/splash/message-center and
  kept all 4.6.2/4.6.1 fixes (evidence
  `/var/lib/eblocker-vm/evidence/4.6.3/prep/REPORT.md`). 4.6.4 includes
  PR #37 (legacy cleanup: RestExpress/Ruby archived in `docs/LEGACY.md`,
  Dependabot exclusions, Guava 33.8.0-jre in `eblocker-lists`, go-redis
  9.7.3 in the environment simulator, unused Cling/commons-lang entries
  removed, 27 legacy alerts dismissed, PRs #29–#31 closed), PR #38
  (VM/RPi build-script hardening, QUIC proxy CA condition + path unit,
  Squid fresh-install start guard, OpenSSH 10.6 RPi checks), the dependency
  updates since 4.6.3 (#15–#23/#25/#27/#28/#34/#35), bumps app version to
  `4.6.4`, CoreDNS to `0.9-9` and Squid/-common to `7.8-1+eblocker3`,
  adds DE/EN 4.6.4 release notes/splash/message center (link `v4.6.4`) and
  keeps 4.6.3/4.6.2/4.6.1 contents (evidence
  `/var/lib/eblocker-vm/evidence/4.6.4/prep/REPORT.md`); the final release
  `v4.6.4` followed on merge commit `5cbb403a` (tag object `c1badf71`), with
  42 assets, APT sync and live/image verification as recorded above. 4.6.5
  includes PR #39/#40 (Vite 8.4.5/vue-tsc 3.4.4, maven-source-plugin 3.5.0),
  PR #42 (Squid first-boot timeout: wait-for-certvalidator 240 s,
  `TimeoutStartSec=300s`, Squid/-common `7.8-1+eblocker4`), PR #43 (IPv6
  NDP/ICAP session race via kernel neighbor table, certvalidator CRL/OCSP
  IPv4-first address fallback, start after eblocker-coredns), PR #44
  (QUIC/HTTP3 WebSocket/WebTransport through ICAP, 0-RTT 425, ECH
  retry_configs, webtransport-go v0.12.0, static binaries rebuilt) and PR #45
  (HttpsShieldArchiveScanner deep archive/document inspection, Squid MIME
  forwarding, commons-compress 1.28.0/xz 1.12/junrar 8.1.2), bumps app
  version to `4.6.5`, keeps CoreDNS `0.9-9` unchanged, adds DE/EN 4.6.5
  release notes/splash/message center (link `v4.6.5`) and keeps all
  4.6.4/4.6.3/4.6.2/4.6.1 contents (evidence
  `/var/lib/eblocker-vm/evidence/4.6.5/prep/REPORT.md`); the final 4.6.5
  release followed (tag `v4.6.5`, app `4.6.5.20261224213254`, lists
  `3.1.0~daily+20261224213613`, APT sync 502 checks, VM106 46/47 with the
  WebSocket tunnel failure fixed by PR #46 in 4.6.6, Pi 267/267 + E2E
  20/1/0, no 4.6.5 image). 4.6.6 includes PR #46 (WebSocket/WebTransport
  handshake through real eBlocker ICAP fixed in icapserver + quic-proxy),
  bumps app version to `4.6.6`, keeps CoreDNS `0.9-9`, Squid/-common
  `7.8-1+eblocker4`, network-tools `2.4.5` and the 29 backports unchanged,
  adds DE/EN 4.6.6 release notes/splash/message center (link `v4.6.6`,
  Full-Changelog `v4.6.5...v4.6.6`) and keeps all
  4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents (evidence
  `/var/lib/eblocker-vm/evidence/4.6.6/prep/REPORT.md` and
  `/var/lib/eblocker-vm/evidence/4.6.6/quic-ws-fix/REPORT.md`); the final
  4.6.6 release followed (tag `v4.6.6`, app `4.6.6.20261224231230`, lists
  `3.1.0~daily+20261224231603`, Release ID `496713417`, APT sync 502
  checks, 41/41 byte-identical, no 4.6.6 image). 4.6.7 includes PR #47
  (`72599a33`, `01f01956`: Squid RESPMOD download-protection gate for
  missing Content-Type, `text/plain`, Content-Disposition attachments and
  dangerous/archive/document URL suffixes, dynamic gate only for
  `STANDARD`/`STRICT`, `OFF` HTML-only, mode changes rewrite `squid.conf`;
  QUIC/HTTP3 RESPMOD parity with `-max-icap-body` bound, media streaming,
  fail-closed ICAP errors and unchanged tunnels; EICAR test files, archives
  and documents inspected) and PR #48 (`212e721c`; `440f9d2d` Controlbar
  Tracker/Ads domain rows expand to exact blocked URLs via accessible
  buttons, keyboard Enter/Space, wrapped URLs and dark/light styling,
  `FilterService.processUrls()` keeps `urls: string[]`; UI-only, no backend
  change; `bf1dedcf` HelpCenter close-listener test fix), bumps app version
  to `4.6.7`, keeps CoreDNS `0.9-9`, Squid/-common `7.8-1+eblocker4`,
  network-tools `2.4.5` and the 29 backports unchanged, adds DE/EN 4.6.7
  release notes/splash/message center (link `v4.6.7`, Full-Changelog
  `v4.6.6...v4.6.7`; download protection + Controlbar details) and keeps
  all 4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents (evidence
  `/var/lib/eblocker-vm/evidence/4.6.7/download-gating/REPORT.md` and
  `/var/lib/eblocker-vm/evidence/4.6.7/controlbar-details/REPORT.md`); the
  final 4.6.7 release followed (tag `v4.6.7`, merge `cc1e60f3`, Release ID
  `496773484`, 42 assets, Release packages run `51695314761` `success`,
  app `4.6.7.20261225003923`, lists `3.1.0~daily+20261225004323`, APT sync
  502 checks, 41/41 byte-identical, `SHA256SUMS` `9ab47e57…`, VM106 final
  42/43 with the quoted-ACL FAIL fixed by PR #50 in 4.6.8, RPi live
  289/289 + E2E 20/1/0; no 4.6.7 VM/RPi image built). 4.6.8 includes PR #49
  (`9f06212c`; `eeaff768`, `f9c39dcb`, `d0cbb250`: Controlbar blocked-URL
  formatter/masking, UI 597/47, typecheck, five SPAs, browser evidence) and
  PR #50 (`631fb156`; `db53299c`: Squid `missing_content_type` ACL unquoted
  `rep_mime_type ^$`, JUnit + Maven 2964+86 = 3050, VM106 live before/after
  32/32 checks, baseline restored), bumps app version to `4.6.8`, keeps
  CoreDNS `0.9-9`, Squid/-common `7.8-1+eblocker4`, network-tools `2.4.5`
  and the 29 backports unchanged, adds DE/EN 4.6.8 release notes/splash/
  message center (link `v4.6.8`, Full-Changelog `v4.6.7...v4.6.8`; PR #49/
  #50 plus history note for 4.6.7/4.6.6) and keeps all
  4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents (evidence
  `/var/lib/eblocker-vm/evidence/4.6.8/controlbar-url-display/REPORT.md` and
  `/var/lib/eblocker-vm/evidence/4.6.8/squid-missing-ct/REPORT.md`). The
  final 4.6.8 release followed on merge `6fa2bc9f` (tag `v4.6.8`, object
  `038d8a59`, Release ID `496842622`, 42 assets, Release packages run
  `51707922564` `success`; APT sync 502 checks OK, 41/41 byte-identical,
  `SHA256SUMS` `9a77a219…`, canonical `final-release-4.6.8`); a new 4.6.8
  RPi image was built (`556 OK / 0 FAIL`, auto-expand loop PASS), **no 4.6.8
  VM image was built** (explicitly deferred by user: "Bitte erstmal kein VM
  image build"); live verification VM106 42/42 and Pi 304/304. 4.6.5, 4.6.6
  and 4.6.7 had no own images.
* **Latest built packages (published: 4.6.14 final hotfix build
  `4.6.14.20261231111111`; 4.7.0 preparation builds no packages):**
  app packages `eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver`, `eblocker-ui` `4.6.14.20261231111111` (`all`; UI
  4.6.14 + 3 highlights, JAR 4.6.14 with device export fix/CalimerO76
  backlog), `eblocker-lists 3.1.0~daily+20261231111233` (`all`; GitHub hosts
  `.` instead of `~`, bytes/SHA identical; fresh mirror build, 104 files,
  HaGeZi 5,613,722 / 2,808,399 B), `eblocker-coredns 0.9-13`
  (amd64/arm64; unchanged from 4.6.13, with `cachestats`),
  `eblocker-network-tools 2.4.5` (amd64/arm64), `eblocker-squid`/
  `eblocker-squid-common 7.8-1+eblocker4` (amd64/arm64/all) and 29
  backports including 14 OpenSSH packages `1:10.7p2-1+deb12u0.eblocker1`;
  canonical set `/var/lib/eblocker-vm/final-release-4.6.14/` (42 assets = 41
  `.deb` + `SHA256SUMS`, 41/41 OK; release `v4.6.14`, Release ID `505269868`;
  APT sync 505 checks OK, 41/41 byte-identical, 24 stanzas/arch, attempt 1 in
  19 s, `SHA256SUMS` `cd181d67…ea1b`); live VM106 verification **65/65 PASS,
  0 FAIL** (Before/APT/Reboot 14/14, Guard/Posture/License 8/8, DEFECT-1
  Export Fix Proof & 4.6.13 Feature Sanity 15/15, UI 4.6.14 11/11,
  Functional Regression 9/9, Final 8/8; final boot
  `b51eee1f-3275-4db4-bfb5-7b26053d8b4f`, dpkg-list SHA `e9ed2a7f…5542`,
  Corefile unchanged `a4bf2a48…eb0c`, 0 failed units, 10 services
  `NRestarts=0`, baseline 16/18/8/19/14/7, 0 App/Journal ERROR).
* **Historical built packages (4.6.13 final build `4.6.13.20261231095159`):**
  app packages `4.6.13.20261231095159` (UI 4.6.13 + 4 highlights, JAR 4.6.13
  with CalimerO76 backlog), `eblocker-lists 3.1.0~daily+20261231095310`
  (fresh mirror, HaGeZi 5,613,722 / 2,808,399 B), `eblocker-coredns 0.9-13`
  (new `cachestats` plugin, `configupdater` writes `cachestats` before
  `cache`), `eblocker-network-tools 2.4.5`, Squid/-common
  `7.8-1+eblocker4`, 29 backports; canonical set
  `/var/lib/eblocker-vm/final-release-4.6.13/` (42 assets, 41/41 OK; release
  `v4.6.13`, Release ID `505189937`; APT sync 505 checks OK, attempt 1 in
  20 s, `SHA256SUMS` `52c01c57…5678`); live VM106 verification **61/65
  PASS, 4 FAIL = DEFECT-1 device export** (Before/APT/Reboot 14/14 with 6
  upgrades incl. CoreDNS `0.9-12 → 0.9-13`, Corefile `a4bf2a48…eb0c`,
  dpkg-list SHA `59a0b727…b5f9`; Guard/Posture/License 8/8; New 4.6.13
  Features 11/15: DNS cache info PASS, central rules PASS, device export 4
  FAIL; UI 4.6.13 11/11; Functional Regression 9/9; Final 8/8, final boot
  `a1ec2b86-4076-45e7-a5f5-5f83f9da8c2f`, 0 failed units, 10 services
  `NRestarts=0`, 0 App/Journal ERROR).
* **Historical built packages (4.6.12 final build `4.6.12.20261231064930`):**
  app packages `eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver`, `eblocker-ui` `4.6.12.20261231064930` (`all`; UI
  4.6.12 + 3 highlights, JAR 4.6.12 with boot-time guard/Developer
  Mode/license-domain code), `eblocker-lists 3.1.0~daily+20261231065039`
  (`all`; built fresh from the official HaGeZi mirror, 110 files, 5,609,993
  / 2,782,999 B), `eblocker-coredns 0.9-12` (amd64/arm64; CoreDNS 1.15.0 /
  Go 1.27.5 / go-redis 9.6.3, static, hardened unit/Unbound drop-in,
  `localzones` markers; rebuilt same version with new hashes),
  `eblocker-network-tools 2.4.5` (amd64/arm64), `eblocker-squid`/
  `eblocker-squid-common 7.8-1+eblocker4` (amd64/arm64/all) and 29
  backports including 14 OpenSSH packages `1:10.7p2-1+deb12u0.eblocker1`;
  canonical set `/var/lib/eblocker-vm/final-release-4.6.12/` (42 assets = 41
  `.deb` + `SHA256SUMS`, 41/41 OK; release `v4.6.12`, Release ID `505019748`;
  APT sync 505 checks, 41/41 byte-identical, `SHA256SUMS` `6a646b54…835c`);
  live VM106 verification **63/63 PASS** (Before-Baseline & APT
  Upgrade/Reboot 13/13, Default Posture & License Domain 8/8, Tamper Test
  Inactive 3/3, Fail-Closed Token Cases 4/4, Active Positive Test &
  Deactivation Hash Removal 7/7, UI 4.6.12 11/11, Functional Regression 9/9,
  Final Cleanup 8/8; final boot `60f5994d-3be9-4197-9e06-677876d2e38d`, 0
  failed units, 10 services `NRestarts=0`, baseline 16/18/8/19/14/7, 0
  App/Journal ERROR).
* **Historical built packages (4.6.11 final build `4.6.11.20261231043649`):** app packages `eblocker-baseconfig`,
  `eblocker-certificate-validator`, `eblocker-icapserver`, `eblocker-ui`
  `4.6.11.20261231043649` (`all`; UI 4.6.11 + 3 highlights, JAR 4.6.11 with
  Developer Mode/license-domain code), `eblocker-lists
  3.1.0~daily+20261231043748` (`all`; GitHub hosts `.` instead of `~`,
  bytes/SHA identical), `eblocker-coredns 0.9-12` (amd64/arm64; CoreDNS
  1.15.0 / Go 1.27.5 / go-redis 9.6.3, static, hardened unit/Unbound
  drop-in, `localzones` markers; rebuilt same version with new hashes),
  `eblocker-network-tools 2.4.5` (amd64/arm64, bytes identical to 4.6.10),
  `eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker4` (amd64/arm64/all,
  bytes identical to 4.6.10) and 29 backports including 14 OpenSSH packages
  `1:10.7p2-1+deb12u0.eblocker1` (all versions-equal to 4.6.10); canonical
  set `/var/lib/eblocker-vm/final-release-4.6.11/` (42 assets = 41 `.deb` +
  `SHA256SUMS`, 41/41 OK; release `v4.6.11`, Release ID `504918617`; APT
  sync 505 checks, 41/41 byte-identical, `SHA256SUMS` `a51e27d3…6113`);
  live VM106 verification **72/72 PASS** (Upgrade & Baseline 17/17, Default
  Posture & License Domain 8/8, Developer Mode 16/16, UI 4.6.11 11/11,
  Functional Regression 9/9, Final Cleanup 11/11; final boot
  `1f1c2e60-7f48-4ef8-991d-e4e30c7ff6c0`, 0 failed units, 10 services
  `NRestarts=0`, baseline 16/18/8/19/14/7, 0 App/Journal ERROR).
* **Historical built packages (4.6.10 final build `4.6.10.20261230164612`):** app packages `eblocker-baseconfig`,
  `eblocker-certificate-validator`, `eblocker-icapserver`, `eblocker-ui`
  `4.6.10.20261230164612` (`all`; UI 4.6.10 + four highlights, JAR 4.6.10 +
  `Rule.dnsTcp`/`TableGeneratorIp4/6` + `icapBindAddress=127.0.0.1`),
  `eblocker-lists 3.1.0~daily+20261230164949` (`all`; GitHub hosts `.`
  instead of `~`, bytes/SHA identical), `eblocker-coredns 0.9-12`
  (amd64/arm64; CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3, static,
  hardened unit/Unbound drop-in, `localzones` markers),
  `eblocker-network-tools 2.4.5` (amd64/arm64), `eblocker-squid`/
  `eblocker-squid-common 7.8-1+eblocker4` and 29 backports including 14
  OpenSSH packages `1:10.7p2-1+deb12u0.eblocker1` (no 10.6p2 packages);
  canonical set `/var/lib/eblocker-vm/final-release-4.6.10/` (42 assets =
  41 `.deb` + `SHA256SUMS`, 41/41 OK; release `v4.6.10`, Release ID
  `504233110`; APT sync 505 checks, 41/41 byte-identical, `SHA256SUMS`
  `9f7c4ebe…2959a`); live VM106 verification **285/285 PASS** + 20/20
  read-only final check (8 version upgrades + 1 Squid same-version
  reinstall, 3 reboots, 0 failed units, 10 core services `NRestarts=0`,
  baseline 16/18/8/19/14/7, Corefile `0451fb70…fc9f` exact, 0 app/journal
  ERROR in final boot).
* **Historical built packages (4.6.9 final build `4.6.9.20261230072516`):**
  app packages `eblocker-baseconfig`,
  `eblocker-certificate-validator`, `eblocker-icapserver`, `eblocker-ui`
  `4.6.9.20261230072516` (`all`; UI/JAR 4.6.9 + local DNS zone markers),
  `eblocker-lists 3.1.0~daily+20261230072917` (`all`; GitHub hosts `.`
  instead of `~`, bytes/SHA identical), `eblocker-coredns 0.9-10`
  (amd64/arm64; CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3, static,
  `localzones` markers), `eblocker-network-tools 2.4.5` (amd64/arm64),
  `eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker4` and 29 backports
  versions-equal; canonical set `/var/lib/eblocker-vm/final-release-4.6.9/`
  (42 assets, 41/41 OK; release `v4.6.9`, Release ID `503581064`; APT sync
  502 checks, 41/41 byte-identical, `SHA256SUMS` `a1bde57e…07c70`);
  icapserver JAR SHA-256 `aa6ba051…f2444`, `Implementation-Version: 4.6.9`,
  `Build-Jdk-Spec: 21`; `xz-1.13.jar` present and `xz-1.12.jar` absent;
  TLS-forwarder binaries contain `brotli v1.2.7`; live VM106 verification
  **245/245 PASS** + 15/15 final check.
* **Historical built packages (4.6.8 final build `4.6.8.20261225021754`):** app
  packages `eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver`, `eblocker-ui` `4.6.8.20261225021754` (`all`;
  `eblocker-ui` carries 4.6.8 Splash/Release-Notes/Message-Center strings
  and links, Controlbar formatter/masking, Shedowe Edition/About/Legal/
  HelpCenter and retained UI), `eblocker-lists 3.1.0~daily+20261225022134`
  (`all`; GitHub hosts `.` instead of `~`, bytes/SHA identical),
  `eblocker-coredns 0.9-9` (amd64/arm64; CoreDNS 1.15.0 / Go 1.27.5 /
  go-redis 9.6.3, rebuilt same version by the 4.6.8 workflow),
  `eblocker-network-tools 2.4.5` (amd64/arm64), `eblocker-squid
  7.8-1+eblocker4` (amd64/arm64), `eblocker-squid-common 7.8-1+eblocker4`
  (`all`) and 29 backports versions-equal to 4.6.7/4.6.6 and byte-identical
  to 4.6.4; canonical set `/var/lib/eblocker-vm/final-release-4.6.8/`
  (42 assets, 41/41 OK; release `v4.6.8`, Release ID `496842622`; APT sync
  502 checks, 41/41 byte-identical, `SHA256SUMS` `9a77a219…`).
  `eblocker-icapserver` JAR `eblocker-icapserver_4.6.8.20261225021754_all.jar`
  **2,910,146 B** SHA-256 `03ab74f8…4ec2`, `Implementation-Version: 4.6.8`,
  `Build-Jdk-Spec: 21`; `eblocker-crypto-2.9.8.jar` 71,674 B SHA-256
  `f3b271a0…5945d0`; Squid `squid.static` 7,653 B SHA-256 `667d59c4…9d57`
  with unquoted `missing_content_type ^$`.
* **Historical built packages (4.6.7 final build `4.6.7.20261225003923`):**
  app/UI/baseconfig/certificate-validator `4.6.7.20261225003923` (`all`; UI
  carries 4.6.7 Splash/Release-Notes/Message-Center strings and links),
  `eblocker-lists 3.1.0~daily+20261225004323` (`all`), CoreDNS `0.9-9`,
  network-tools `2.4.5`, Squid/-common `7.8-1+eblocker4` and 29 backports;
  canonical `/var/lib/eblocker-vm/final-release-4.6.7/` (42 assets, 41/41
  OK; release `v4.6.7`, Release ID `496773484`; APT sync 502 checks,
  41/41 byte-identical, `SHA256SUMS` `9ab47e57…`).
* **Historical built packages (4.6.6 final build `4.6.6.20261224231230`):**
  app/UI/baseconfig/certificate-validator `4.6.6.20261224231230` (`all`; UI
  carries 4.6.6 Splash/Release-Notes/Message-Center strings and links),
  `eblocker-lists 3.1.0~daily+20261224231603` (`all`), CoreDNS `0.9-9`,
  network-tools `2.4.5`, Squid/-common `7.8-1+eblocker4` and 29 backports;
  canonical `/var/lib/eblocker-vm/final-release-4.6.6/` (42 assets, 41/41
  OK; release `v4.6.6`, Release ID `496713417`; APT sync 502 checks,
  41/41 byte-identical, `SHA256SUMS` `391c960b…`).
* **Historical built packages (4.6.5 final build `4.6.5.20261224213254`):**
  app/UI/baseconfig/certificate-validator `4.6.5.20261224213254` (`all`;
  UI carries 4.6.5 Splash/Release-Notes/Message-Center strings and links),
  `eblocker-lists 3.1.0~daily+20261224213613` (`all`), CoreDNS `0.9-9`,
  network-tools `2.4.5`, Squid/-common `7.8-1+eblocker4` and 29 backports;
  canonical `/var/lib/eblocker-vm/final-release-4.6.5/` (42 assets, 41/41
  OK; release `v4.6.5`, Release ID `496638353`; APT sync 502 checks,
  41/41 byte-identical).
* **Historical built packages (4.6.4 final build `4.6.4.20261224160745`):**
  app packages
  `eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver`, `eblocker-ui` `4.6.4.20261224160745` (`all`;
  `eblocker-ui` carries 4.6.4 Splash/Release-Notes/Message-Center strings
  and links, the Shedowe Edition/About/Legal/HelpCenter content, toolbar
  badge CSS `var(--eb-accent-hover,#a83c00)`, status-filter/dark-mode/
  GitHub-CORS UI; `eblocker-icapserver` includes the 4.6.4 release/PR #38
  units and the retained PR #492 content lists/element hiding/picker,
  GitHub-CORS dynamic-`import()` fix, HTTPS Shield, ZIP, VirusTotal,
  Twitch, QUIC/HTTP3-MITM, DNS/ICAP hardening);
  `eblocker-lists 3.1.0~daily+20261224161043` (`all`);
  `eblocker-coredns 0.9-9` (amd64/arm64, rebuilt by the 4.6.4 workflow:
  CoreDNS 1.15.0/Go 1.27.5/go-redis 9.6.3, binary amd64
  `a42f3e5a…7806`), pulls Unbound `1.26.3-0+deb12u0.eblocker1`;
  `eblocker-network-tools 2.4.5` (amd64/arm64, DHCP option 12 host names),
  `eblocker-squid 7.8-1+eblocker3` (amd64/arm64), `eblocker-squid-common
  7.8-1+eblocker3` (`all`); 29 backports (versions equal to 4.6.3/4.6.2;
  29/29 byte-identical to 4.6.3, 24/29 to 4.6.2). `eblocker-crypto` remains
  local `2.9.8` (71,674 B, 4.6.4 canonical build SHA-256
  `b5effd96394ca66d265b5a9fe6209478924b6e4f91087a035fc2394f8d30a0f9`);
  canonical 4.6.4 icapserver JAR
  `eblocker-icapserver_4.6.4.20261224160745_all.jar` **2,882,297 B**
  SHA-256
  `b7ccd049931fff95292cfb50ab17bfdc0c7aeac8205234d5e46ce7abfc254dd0`,
  `Implementation-Version: 4.6.4`, `Build-Jdk-Spec: 21`.
* **Latest built images (current: 4.6.8 final RPi image; current VM image remains 4.6.4; no new 4.6.9–4.6.14 or 4.7.0 images):** The 4.7.0 release preparation builds **no new VM/RPi images** (no user image decision requested; latest VM image remains `4.6.4.20261224160745`, latest RPi image remains `4.6.8.20261225021754`; `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4 lines and context `SHA256SUMS` 4/4 unchanged); project version `4.7.0` (prep), no 4.7.0 image entries; evidence `/var/lib/eblocker-vm/evidence/4.7.0/prep/`. The final 4.6.14 hotfix release (`v4.6.14`, Release ID `505269868`, 42 assets, 249,449,142 B, APT 505 checks OK attempt 1 in 19 s, VM106 **65/65 PASS** incl. live DEFECT-1 export fix proof) builds **no new VM/RPi images** (user decision "Veröffentliche 4.6.14 als Hotfix ohne neue Images"); project version `4.6.14`, device export fix PR #78/merge `3da3eaf6`, all 4.6.13 contents retained (CalimerO76 backlog, README, CoreDNS `0.9-13` with `cachestats`); latest VM image remains 4.6.4 and latest RPi image remains 4.6.8; `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4 lines and context `SHA256SUMS` 4/4 unchanged (no 4.6.14 image entries); evidence `/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md`. The final 4.6.13 release (`v4.6.13`, Release ID `505189937`, 42 assets, 249,468,388 B, APT 505 checks OK attempt 1 in 20 s, VM106 **61/65 PASS** with 4 FAIL = DEFECT-1 device export) builds **no new VM/RPi images** (user decision "Veröffentliche 4.6.13 ohne neue Images"); project version `4.6.13`, CoreDNS `0.9-13` with `cachestats`, CalimerO76 backlog; latest VM image remains 4.6.4 and latest RPi image remains 4.6.8; manifests/context unchanged (no 4.6.13 image entries); evidence `/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913,release-apt,vm106-final,docs-final}/REPORT.md`. The final 4.6.12 release (`v4.6.12`, Release ID `505019748`, 42 assets, APT 505 checks, VM106 **63/63 PASS**) builds **no new VM/RPi images** (user decision "Ja, 4.6.12 ohne neue Images (empfohlen)"); project version `4.6.12`, boot-time Developer Mode guard (PR #62/merge `750bec2c`), HaGeZi mirror hotfix (PR #66), lists retention cleanup (PR #68); latest VM image remains 4.6.4 and latest RPi image remains 4.6.8; manifests/context unchanged (no 4.6.12 image entries); evidence `/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-apt,vm106-final,docs-final}/REPORT.md` and `/var/lib/eblocker-vm/evidence/lists-release-cleanup/REPORT.md`. The final 4.6.11 release (`v4.6.11`, Release ID `504918617`, 42 assets, APT 505 checks, VM106 **72/72 PASS**) builds **no new VM/RPi images** (user decision continued); project version `4.6.11`, Developer Mode + license service (PR #58) and license-domain follow-up (PR #60); latest VM image remains 4.6.4 and latest RPi image remains 4.6.8; `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4 lines and context `SHA256SUMS` 4/4 unchanged (no 4.6.11 image entries); Pi off/not on site; evidence `/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`. The final 4.6.10 release (historical) builds **no new VM/RPi images** (user decision continued); project version `4.6.10`, CoreDNS `0.9-12`, OpenSSH `1:10.7p2-1+deb12u0.eblocker1`, PR #56 hardening/OpenSSH 10.7p2 and DNS over TCP/53, released `v4.6.10` (Release ID `504233110`, 42 assets, APT 505 checks) and verified live on VM106 **285/285 PASS** + 20/20 read-only final check, no Pi verification; latest VM image remains 4.6.4 and latest RPi image remains 4.6.8; `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4 lines and context `SHA256SUMS` 4/4 unchanged (no 4.6.10 image entries); product images/context read-only checked, byte-identical before/after. The final 4.6.9 release (`v4.6.9`, 2026-12-30) built **no new VM/RPi images** (user decision) and was verified live on VM106 **245/245 PASS** + 15/15 final check; Pi was not verified (off/not on site); latest VM image remains 4.6.4 and latest RPi image remains 4.6.8; `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4 lines and context `SHA256SUMS` 4/4 unchanged (no 4.6.9 image entries). **Historical 4.6.8 image details:** No 4.6.8 VM image was built – stopped/deferred on explicit user instruction ("Bitte erstmal kein VM image build"); `/var/lib/eblocker-vm/images/SHA256SUMS` remains unchanged at 12 lines = VM 4.6.4 + 4.6.3 + 4.6.2 + 4.6.0 (12/12 OK), and no 4.6.8 VM entries exist in product manifests or `artifacts/SHA256SUMS`. The current VM image remains `eblocker-vm-4.6.4.20261224160745-amd64.{qcow2,vdi,vmdk}` (9 GiB virtual disk; qcow2 `dcb7f348…65aa` 1,427,724,800 B; VDI `d92069b6…fc00` 3,405,812,224 B; VMDK `ec8e9087…54d1` 1,391,690,240 B; standalone, `qemu-img check` OK; `/var/lib/eblocker-vm/images/SHA256SUMS` 12 lines, 12/12 OK; `artifacts/SHA256SUMS` = 3 VM 4.6.4 lines + 1 RPi 4.6.8 line). Fresh-overlay verification **PASS, 765/765 checks, 0 FAIL** (Run 2 canonical) on final build `4.6.4.20261224160745`: firstboot 21/21 pre + 20/20 post, guest-state 140/140 pre + 143/143 post/final, **408 packages**, kernel `6.1.0-59-cloud-amd64`, 0 failed units, 0 OOM, `unbound-resolvconf` masked/inactive, lists `20261224161043`, services incl. **eblocker-quic-proxy** + **eblocker-quic-proxy.path**, Squid 7.8 `7.8-1+eblocker3` active `acl ipv4clients src ipv4` and UDP `:3140`, CoreDNS 0.9-9, OpenSSH client/common and no `sshd`; UI 4.6.4 Shedowe/About/Legal/HelpCenter 14/14, badge 6.34:1, Splash/Message-Center, navigation 42/42, Update UI, system suite 47/47, hardening 15/15 pre + 17/17 post/final, UI 61/61 pre + 63/63 post, real reboot/persistence and cleanup; evidence `/var/lib/eblocker-vm/evidence/4.6.4/vm-image-final/REPORT.md`. Build used the unchanged repository script (no temporary copy/patch; PR #38 fixes included); only `images/SHA256SUMS` needed a manual post-build retention merge (9 retained + 3 new lines, 12/12 OK). Run 1 hit a slow Certvalidator first-start 60 s timeout with automatic systemd restart (`NRestarts=1`, post-reboot 0; archived under `backup/run1-vm464fin-20261224/`); Run 2 was clean (`NRestarts=0`). Before SSL/CA creation `eblocker-quic-proxy` is inactive/condition-skipped; after `ssl-enable` the path unit starts it automatically in 0.32 s. RPi artifacts: current `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz` 1,070,427,660 B (1,020.8 MiB compressed; raw 7,054,819,328 B / 6,728.0 MiB, raw SHA-256 `d90dd032…c4a5c`) SHA-256 `2920f1a6…63090`; offline/chroot **556 OK, 0 FAIL** (second run after 4 script expectation fixes: intro punctuation, current `HttpsShieldArchiveScanner`; no weakening); auto-expand installed/enabled and loop test `ALL CHECKS PASSED`; built with unchanged repo script `tools/rpi/build-rpi-image.sh` (`f8ed69f2…03ff8`), standard kernel 6.12.25, no hardware boot. Pi 4 live **304/304 PASS** + E2E 20/1/0 (5 upgrades = four app packages + lists; 2 planned reboots, Squid autostart `NRestarts=0`; Controlbar live 35/35; Squid ACL 32/32; badge 6.34:1 light+dark and page badges 5.04:1/6.99:1; Splash/Message-Center 4.6.8; Dark 14/14; Statusfilter 19/19; Nav 42/42; CoreDNS 14/14; Secure DNS 6/6; port 853/ICAP 6/6; filter 17/17; Backup v7 9/9; APT 6/6; PR #492 17/17; GitHub-CORS curl 8/8 + browser 6/6; baseline **13/15/8/14/19/7** incl. real Shedowe-WLP/User 169, hash before==after `80906abc22daf0028129fd0786c122e887147e640ded366d7e69f4fc29aa5e73`, kernel `6.18.70-v8+` and root 235G unchanged; test device/user 176 removed). VM106 live **42/42 PASS** (5 upgrades = four app packages + lists, no Debian security side effects; 2 reboots 23.7/24.2 s; Squid `NRestarts=0`; Squid ACL fix 31/31 final and 32/32 dedicated run; Controlbar 49/49; archive 57/57; QUIC download 12/12; QUIC live 14/14; smoke 6/6; Missing-CA 18/18; E2E 20/1/0; baseline 15/17/8/19/14/7). RPi retention: 4.6.8 + 4.6.4 + 4.6.3 + 4.6.2 + 4.6.0 + 4.5.2 + 4.2.0 (`rpi/SHA256SUMS` 7 lines, 7/7 OK); VM retention: 4.6.4 + 4.6.3 + 4.6.2 + 4.6.0 + legacy 4.2.0 (`images/SHA256SUMS` 12 lines covering 4.6.4/4.6.3/4.6.2/4.6.0; 4.5.2 VM images removed after 4.6.0). **Open RPi point:** the 4.6.8 image keeps the standard kernel `6.12.25+rpt-rpi-v8`/`-2712`; `dist-upgrade` stays disabled (`EBLOCKER_RPI_APT_UPGRADE=none`, 210 pending base updates: 19 kernel/Raspi, 0 eBlocker, 1 `ssh` metapackage); the 4.6.8 image was verified offline/chroot, not booted on hardware. Context folder holds the 4.6.4 VM qcow2, legacy 4.2.0 VM qcow2, 4.6.8 RPi image, legacy 4.2.0 RPi image and a matching 4-line `SHA256SUMS` (`sha256sum -c` 4/4 OK); the old RPi 4.6.4 context copy was removed; `Corefile`, `eblocker-monorepo/`, `status` and `trufflehog.*` left untouched. The 4.6.4/4.6.3/4.6.2/4.6.0 VM/RPi images and RPi 4.5.2/4.2.0 images remain under `/var/lib/eblocker-vm/images/` / `images/rpi/` (not all in the context folder).
* **Historical image/verification notes:** 4.6.3 final images
  (`4.6.3.20261224050112`, qcow2 `6e0bcbd7…42bb` 1,342,570,496 B, VDI
  `166e5882…201b`, VMDK `70a306f9…33e6`; fresh-overlay PASS 694/694, built
  with temporary external script patch) and RPi 4.6.3
  (`eblocker-rpi-4.6.3.20261224050112-arm64.img.xz`, 1,068,421,852 B,
  `f337e58b…d8a3a`, offline/chroot **465/0 PASS**, auto-expand loop PASS,
  Pi live **250/250**) are retained. 4.6.2 final images
  (`4.6.2.20261223222240`, qcow2 `d3544087…8e53`, VDI `14078abf…092e`,
  VMDK `888abdf9…c6d5`; fresh-overlay PASS) and RPi 4.6.2
  (`eblocker-rpi-4.6.2.20261223222240-arm64.img.xz`, 1,081,919,736 B,
  `9e3dd76a…d493`, offline/chroot **409/0 PASS**) are retained; Pi 4.6.2
  live was **347/348 PASS, 1 FAIL** (toolbar badge contrast 3.8:1, fixed in
  4.6.3), VM 106 4.6.2 **39/39 PASS**. 4.6.0 final images
  (`4.6.0.20261223171545`, qcow2 `c2f150b2…2990`, VDI `83ac84b7…d647`,
  VMDK `fb38ff3e…f463`) and RPi 4.6.0
  (`eblocker-rpi-4.6.0.20261223171545-arm64.img.xz`, 1,069,751,576 B,
  `7f602056…8141`, offline/chroot **389 OK/0 FAIL**) are retained; Pi 4.6.0
  live **209/209 PASS**. RPi 4.5.2
  (`eblocker-rpi-4.5.2.20261223155000-arm64.img.xz`, 1,056,824,680 B,
  `0b2db212…1ed982`) and legacy 4.2.0 VM/RPi artifacts are retained;
  4.6.1 (VM 106 **50/50**, Pi **222/222**) had no separate image files.
* **Included changes in 4.6.14 final hotfix release (published snapshot):** device export hotfix PR #78/commit `0878e9ee`/merge `3da3eaf6` (raw `.noSerialization()` response, non-conflicting `type` parameter `?type=csv|tsv|xlsx`, default CSV, unknown 400, strict `Format.fromString`, UI `?type=`, docs and 4.6.13 splash URL text, real HTTP `DeviceExportHttpIntegrationTest`); 4.6.13 contents retained incl. CoreDNS `0.9-13`; prep PR #79 `e655ffe0`/merge `f033ec54` 3251 icapserver tests (7 skipped) + 86 certificate-validator + baseconfig 0, Vitest 760/760 in 60 files, vue-tsc + five SPAs, Go CoreDNS 6 packages, license-server 129 PASS lines/`go vet`, CI release-assets 7/7, developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid 8/8, QUIC 6/6, helpers 8/8 + 8/8; release `v4.6.14` (Release ID `505269868`, 42 assets, 249,449,142 B, `SHA256SUMS` `cd181d67…ea1b`, `Release packages` run `52953828081` success Attempt 1 12m06s, APT sync 505 checks OK attempt 1 in 19 s, VM106 live **65/65 PASS** with DEFECT-1 fixed live); no new 4.6.14 images; evidence `/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md`.
* **Included changes in 4.6.13 final release (historical; superseded by 4.6.14 hotfix):** CalimerO76 backlog — firewall/DNS/device-switch fixes (PR #65/merge `68139679`), backend data quality (PR #67/merge `5b619518`), backup/restore/reset security incl. reset gating and REST-01/02/03 (PR #69/merge `c425cc9c`), UI features (PR #70/merge `d0fa43ab`), central domain rules (PR #72/merge `4bd0e0ca`), UI/table/navigation/a11y fixes (PR #74/merge `c16376ee`), `eblocker-coredns` 0.9-13 rebuild with `cachestats` (PR #76 `ad4d12b4`/merge `1b4644b5`); README rewrite (PR #73/merge `4401dddc`); all 4.6.12 contents retained; prep PR #75 `f70bae49`/`cf9a7265`/merge `6b5f30fa` 3247 icapserver tests (7 skipped) + 86 certificate-validator + baseconfig 0, Vitest 760/760 in 60 files, Go CoreDNS 6 packages, license-server 129 PASS lines, CI release-assets 7/7, developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid 8/8, QUIC 6/6, helpers 8/8 + 8/8; release `v4.6.13` (Release ID `505189937`, 42 assets, 249,468,388 B, `SHA256SUMS` `52c01c57…5678`, `Release packages` run `52942846949` success Attempt 1 12m15s, APT sync 505 checks OK attempt 1 in 20 s, VM106 live **61/65 PASS** with 4 FAIL = DEFECT-1 device export fixed in 4.6.14); no new 4.6.13 images; evidence `/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913,release-apt,vm106-final,docs-final}/REPORT.md`.
* **Included changes in final 4.6.12 release (historical; superseded by 4.6.13/4.6.14):** boot-time Developer Mode
  guard (PR #62, merge `750bec2c`, commit `3548c364`):
  `eblocker-developer-guard.service`, offline `activation.json` verification
  with root-owned public key and device id, fail-closed lockdown removing the
  root password hash from `/etc/shadow` and `/etc/shadow-` (via
  `developer_shadow_lock`), root/developer SSH keys/drop-in and SSH
  stop/disable before SSH starts, active token no-op, hash-removing
  `developer_root_lock` for deactivation/factory reset; HaGeZi mirror hotfix
  (PR #66, merge `cb3fea07`) after the first release attempt failed on
  upstream HTTP 404; lists retention cleanup (PR #68, merge `e475fbdb`,
  old `lists-*` pruned); tests `3176 icapserver` incl.
  `DeveloperBootGuardPackagingTest` (4) + 86 certificate-validator +
  baseconfig 0, Vitest 695/695 in 52 files, Go license-server 129 PASS
  lines, CI release-assets 7/7, developer-scripts 35/35; VM106 final live
  63/63 PASS (prep guard dev build 33/33 with exact rollback to 4.6.11); no
  new 4.6.12 images; see the top final-release block and `CHANGELOG.md`.
* **Included changes in final 4.6.11 release (historical for 4.6.12/4.6.13/4.6.14):** Developer Mode and license
  service (PR #58, merge `2fbe6af4`) and license-domain follow-up (PR #60,
  merge `3fd859b0`): `tools/license-server`, device activation/token
  (`activation.json` `0600`, Ed25519, no expiry), Developer page/web console,
  packaging/factory-reset/SSH lockdown, canonical license URL
  `https://apt-eblocker.clawsucht.eu/license/` (`302` -> `/license/admin`),
  LAN fallback only, temporary `/etc/hosts` for internal tests; released as
  `v4.6.11` (Release ID `504918617`, 42 assets, APT 505 checks, VM106 72/72
  PASS), no new 4.6.11 images; see the top published-snapshot block and
  `CHANGELOG.md`.
* **Included changes in final 4.6.10 release (historical for 4.6.11
  preparation):** security
  hardening (ICAP loopback `127.0.0.1:1344` via `icapBindAddress`, systemd
  profiles incl. NNP exception for `icapserver`/`script_wrapper`,
  `squid_reconfigure` systemd reload, Squid/Unbound version hiding, sysctl
  hardening; H1–H3 fix round `11a81e2d`, VM106 retest 140/140), OpenSSH
  10.7p2 backport (`0c0fd626`, 41/41 VM106), DNS over TCP/53 for clients
  (`d471cc9f`, `636c7869`, `aa645d9a`; dev 74/74), CoreDNS `0.9-12`, no new
  images; see the top final-release block and `CHANGELOG.md`.
* **Included changes in final 4.6.9 release (historical):** PR #54 local DNS
  zones with per-zone forwarding (CoreDNS 0.9-10 `localzones` plugin, Java
  config/validation/backup/API/diagnostics, Vue tab `#!/dns/localzones`),
  Dependabot #52 (Maven Wrapper + `org.tukaani:xz` 1.13) and #53 (brotli
  1.2.7), version/notes/docs/tests for 4.6.9, no new images. Final release
  `v4.6.9` published 2026-12-30 (tag object `3b0a461b`, merge `8faeb36a`,
  Release ID `503581064`, 42 assets, 41/41 OK, APT 502 checks, VM106
  **245/245 PASS** + 15/15 final check, no Pi verification); see the top
  final-release block and `CHANGELOG.md`.
* **Included fixes/features (4.6.8 final release, 4.6.7 final release, 4.6.6
  release, 4.6.5 release, 4.6.4 release, 4.6.3 and retained
  4.6.2/4.6.1/4.6.0/4.5.x):**
  4.6.8 final release (`6fa2bc9f`, tag object `038d8a59`) includes PR #49 (`9f06212c`; commits `eeaff768`,
  `f9c39dcb`, `d0cbb250`): Controlbar blocked-URL formatter
  (`blockedUrlFormat.ts`), recursive `BlockedUrlParams.vue`, updated
  `FiltersMenu.vue`/`controlbar.css`; origin/path prominent, parameter rows
  and fragments separate, decoding per component/parameter, nested
  `ddforward` up to two levels, values >120 characters shortened with full
  masked title, masking of sensitive parameter names, JWT-like values, long
  hex/Base64 tokens, path tokens, credentials and fragments as `••••`
  before rendering (raw tokens never in DOM/title/aria), no new i18n keys;
  UI **47 files / 597 tests**, typecheck, five SPAs, browser evidence
  (Light/EN, Dark/DE, Ads, no token leak, 0 errors). PR #50 (`631fb156`;
  `db53299c`): Squid `missing_content_type` ACL quoted `^$` was treated as
  a file path/empty ACL so no-Content-Type responses bypassed the Squid
  RESPMOD fallback gate; unquoted `rep_mime_type ^$` now matches
  missing/empty Content-Type while `download_response any-of`/dynamic allow
  stay unchanged (`STANDARD`/`STRICT` only, `OFF` HTML-only); JUnit
  `SquidStaticConfigTest`/`SquidConfigControllerTest`,
  `downloadGateTogglesForStandardAndStrictAndStaysOffInOffMode`, Maven
  **2964 icapserver tests (7 skipped) + 86 certvalidator = 3050**, VM106
  live before/after **32/32 checks** (28 requests: `/no-ct/eicar`,
  `/no-ct/eicar.bin`, `/no-ct/eicar.com`, `text/plain`, octet-stream,
  attachment, `.com`, EICAR ZIP and `secure.eicar.org/eicar.com` blocked;
  harmless downloads/8 MiB+ video unchanged; `OFF` HTML-only; baseline
  restored, Pi unchanged). Final 4.6.8 live verification: VM106 **42/42
  PASS** (Squid ACL 31/31 final / 32/32 dedicated run, Controlbar 49/49,
  archive 57/57, QUIC download 12/12, QUIC live 14/14, smoke 6/6, Missing-CA
  18/18, E2E 20/1/0, baseline 15/17/8/19/14/7), Pi 4 **304/304 PASS** + E2E
  20/1/0 (Controlbar live 35/35, Squid ACL 32/32, badge 6.34:1, Dark 14/14,
  status filter 19/19, nav 42/42, baseline 13/15/8/14/19/7, hash `80906abc…`),
  RPi image **556 OK / 0 FAIL** + auto-expand loop PASS; **no 4.6.8 VM image
  built** (explicit user deferral; current VM image remains 4.6.4). 4.6.7
  final release includes PR #47
  (`72599a33`, `01f01956`): download
  protection gate through Squid RESPMOD (static ACLs `missing_content_type`
  (`^$`; quoted in 4.6.7, unquoted via PR #50 in 4.6.8),
  `content_disposition_attachment`, `download_extension`,
  `download_response` `any-of`; dynamic `adaptation_access eblocker_respmod
  allow download_response` only for `STANDARD`/`STRICT`; `text/plain` and
  download content-type aliases in `/etc/squid/mimetypes`; mode changes
  rewrite `squid.conf`; `OFF` HTML-only) and QUIC/HTTP3 RESPMOD parity in
  `eblocker-quic-proxy` (missing/empty Content-Type, `text/plain`,
  download/archive/document/dangerous MIME types, Content-Disposition
  attachment, dangerous/archive/document URL suffixes; `-max-icap-body`
  bound with prefix-preserving streaming fallback; large media streaming;
  ICAP errors fail closed; tunnel/CONNECT paths unchanged). EICAR test
  files including real `secure.eicar.org/eicar.com`, archives and documents
  are inspected; Go **73 top-level tests** + race/vet, Maven **2963
  icapserver tests (7 skipped) + 86 certvalidator**, CI helper **6/6** and
  VM106 live checks (Squid **24/24**, QUIC downloads **12/12**, QUIC smoke
  **6/6**, QUIC regression **14/14**, baseline restored; Pi unchanged)
  verify the fix. PR #48 (`212e721c`; feature `440f9d2d`, test fix
  `bf1dedcf`) adds accessible Controlbar Tracker/Ads domain rows that expand
  to the exact blocked requests/URLs (path/query/fragment preserved,
  `aria-expanded`/`aria-controls`, chevron, click and Enter/Space, long-URL
  wrapping with full-URL `title`, dark/light CSS, DE/EN labels and key
  parity, `PLUG_AND_PLAY_NO_SSL` unchanged); `FilterService.processUrls()`
  bundles `urls: string[]` (`countBlocked = urls.length`) from the unchanged
  `/api/filter/blockedTrackings|blockedAds` backend/PageContext data (no
  backend change); UI tests **586/586 in 46 files**, including the
  `settings-branding-help` close-listener fix (`wrapper.emitted()` replaced
  by `onClose` spy on VTU 2.6 without weakening assertions). 4.6.6 release
  includes PR #46 (`6bb07287`, `73cf2044`):
  WebSocket/WebTransport handshakes through real eBlocker ICAP fixed in
  `eblocker-icapserver` (unchanged empty CONNECT/HTTP-200 upgrade responses
  again return `204 No Content`; non-empty responses keep `200`
  replacement; `UpgradeHandshakeRespmodTest`, 2 JUnit 5 tests) and
  `eblocker-quic-proxy` (exactly equivalent ICAP `200` accepted as
  unchanged, every deviation remains fail-closed; normal closes/deadlines
  not logged as errors; `TestEquivalentTunnelResponse`,
  `TestIsBenignTunnelClose`, WebSocket/WebTransport E2E mocks; VM106 live
  smoke 6/6 including WebSocket echo through real ICAP, QUIC regression
  14/14, baseline restored).
  4.6.5 release includes
  PR #42
  (Squid first-boot timeout hardening, `wait-for-certvalidator` 240 s,
  `TimeoutStartSec=300s`, `eblocker-squid`/`-common 7.8-1+eblocker4`), PR #43
  (IPv6 NDP/ICAP session race via `ip -6 neigh`/`NeighborDeviceResolver`/
  `DeviceIpUpdater`/`SessionStore`, certvalidator CRL/OCSP address fallback
  IPv4-first with Host/SNI preservation, certvalidator after
  `eblocker-coredns`), PR #44 (QUIC/HTTP3 WebSocket/WebTransport Extended
  CONNECT through ICAP REQMOD/RESPMOD, 0-RTT 425 rejection, ECH
  rejection with `retry_configs` and inner-SNI termination, tunnel limits,
  `webtransport-go v0.12.0`, rebuilt static binaries), PR #45
  (`HttpsShieldArchiveScanner` for ZIP/RAR4/RAR5/7z/TAR/GZIP/BZIP2/XZ,
  nested depth 3, OOXML/ODF/EPUB, limits 512/8 MiB/100:1/5 s,
  STANDARD fail-open vs STRICT, Squid MIME forwarding, new Java deps
  commons-compress 1.28.0/xz 1.12/junrar 8.1.2) and PR #39/#40 (Vite 8.4.5,
  vue-tsc 3.4.4, maven-source-plugin 3.5.0). 4.6.4 release merge `5cbb403a`
  / tag `v4.6.4` `c1badf71`, PR #38
  build-script hardening/start races (VM/RPi harness fixes,
  QUIC proxy `ConditionPathExists` + `eblocker-quic-proxy.path`
  `PathChanged`, Squid `--no-start`/keystore guard/minimal placeholder
  config, OpenSSH 10.6 `grep -qix` RPi checks; `9010a32d`/`bb6b0dfe`,
  merged `01ed8610`), PR #37 legacy cleanup (`b611b1f7`), CoreDNS
  `0.9-9` (go-redis 9.6.3) and Squid/-common `7.8-1+eblocker3` package
  bumps, dependency updates (#15–#23/#25/#27/#28/#34/#35); 4.6.3 toolbar
  edition badge contrast fix (`05964f2d`, merged `a9f9a392`),
  RPi first-boot root auto-expand (`41110cb3`, merged `30799162`), release
  commit `c755aa0b`, merge `1631feed`; retained from 4.6.2: Shedowe Edition
  branding/disclaimer, About/Legal without donation links, offline help
  (`096d4187`, merged `c5c6a771`); from 4.6.1: Squid `certvalidator`
  requires/after/wait-helper/restart-on-failure (`9618f071`, `c79c898f`,
  `a5448d5b`, `5dc75b17`, `ec82d78e`) and CoreDNS `0.9-8`; from 4.6.0:
  PR #492 content lists/element-hiding/picker, GitHub-CORS dynamic-import
  fix, security backports (Unbound 1.26.3, Tor 0.4.9.18, OpenSSH 10.6p2),
  Squid 7.8 FTP deny; from 4.5.2/4.5.1/4.5.0/4.4.x: status filter, dark mode
  across all five SPAs, GitHub-CORS first-party fix (dynamic imports fixed
  in 4.6.0), VirusTotal key UI, Squid IPv6 `macssl` ACL fix, QUIC/HTTP3-MITM,
  ZIP/VirusTotal/Twitch, and documented earlier protections.
* **Proxmox VM 106:** `eblocker-vm` on `intern1`, `10.0.17.90/24`, gw
  `10.0.17.254`; HTTPS/SSL enabled; APT `https://10.0.17.138/eblocker`;
  automatic updates 02:30–04:30; GitHub release sync cron every 15 minutes
  on the APT host. VM 106 was updated with the released 4.6.9 packages and
  verified finally with **245/245 checks PASS, 0 FAIL** plus a 15/15
  read-only final check (6 upgrades = four app packages `4.6.9.20261230072516`
  + CoreDNS `0.9-10` + lists `3.1.0~daily+20261230072917`, 0 new/removed,
  2 reboots 25.8/24.2 s, 0 failed units, 10 core services `NRestarts=0`,
  CoreDNS live binary = release `626a69ee…8929` with `localzones` markers,
  QUIC UDP 3140, no sshd; regression 191/191 = DNS/filter 4/4, UI 118/118
  incl. E2E 22/22, network 52/52; local DNS zones 54/54 = UI 22/22, E2E 8/8,
  privacy 3/3, backup/reboot/F2/F3 14/14; baseline 16/18/8/19/14/7;
  Corefile `0451fb70…fc9f` exact, only new optional `localDnsZones=[]`; only
  drift F3 user/profile ID renumbering restored; evidence
  `/var/lib/eblocker-vm/evidence/4.6.9/vm106-final/REPORT.md`). Historical
  VM 106 was updated and verified separately for 4.6.8 with
  **42/42 checks PASS, 0 FAIL** (5-package update = four app packages +
  lists, 2 reboots 23.7/24.2 s, Squid `NRestarts=0`, 0 failed units, 0
  boot-race lines, Squid ACL fix 31/31 final / 32/32 dedicated run,
  Controlbar URL display 49/49, archive 57/57, QUIC download 12/12, QUIC
  live 14/14, smoke 6/6, Missing-CA 18/18, E2E 20/1/0, badge 6.34:1,
  branding/help 14/14, status filter 19/19, dark mode 14/14, GitHub-CORS
  20/20 + browser 56/56, PR #492 16/16 + 12/12, cleanup `OFF/false/OFF`,
  baseline 15 devices/17 users/8 profiles/19 blockers/14 filterlists/7
  patterns; evidence `/var/lib/eblocker-vm/evidence/4.6.8/vm106-final/REPORT.md`).
  Historical VM 106 runs: 4.6.7 42/43 (quoted-ACL FAIL fixed in 4.6.8),
  4.6.5 46/47 (WebSocket tunnel FAIL fixed in 4.6.6), 4.6.4 43/43, 4.6.3
  41/41, 4.6.2 39/39, 4.6.1 50/50, 4.6.0 48/48, 4.5.2 47/48 (1 FAIL GitHub
  dynamic imports, fixed in 4.6.0), 4.5.1 55/55, 4.5.0 55/55, 4.4.1 60/60,
  4.4.0 55/55. Pi 4 live evidence for 4.6.8 is under
  `/var/lib/eblocker-vm/evidence/4.6.8/rpi-final/REPORT.md` (**304/304** +
  E2E 20/1/0; historical 4.6.7 **289/289**, 4.6.4 **258/258**, 4.6.3
  **250/250**); RPi image evidence under `.../4.6.8/rpi-image-final/REPORT.md`
  (556/0) and historical `.../4.6.4/rpi-image-final/REPORT.md` (500/0),
  `.../4.6.3/rpi-image-final/REPORT.md` (465/0).
* **Open follow-ups (4.6.9 final):** final VM106 live verification with the
  released packages passed **245/245 PASS** + 15/15 read-only final check
  (6 upgrades, 2 reboots 25.8/24.2 s, 0 failed units, 10 services
  `NRestarts=0`, CoreDNS live binary = release `626a69ee…8929` with
  `localzones`, QUIC UDP 3140, no sshd; regression 191/191, local DNS zones
  54/54; baseline 16/18/8/19/14/7; Corefile `0451fb70…fc9f` exact, only new
  optional `localDnsZones=[]`; F2/F3 as below; only drift F3 ID renumbering);
  Pi live verification is unavailable (Pi off/not on site); **no new 4.6.9
  images** (current VM image remains 4.6.4, latest RPi image 4.6.8); known
  platform-wide follow-ups: F2 full backup import with `includeKeys=true`
  loses the HTTP response through the pre-existing
  `HttpsKeysBackupProvider`/SSL-context rebind (import completes;
  `includeKeys=false` HTTP 200), and F3 `UsersBackupProvider`/`importDevices`
  side effects (duplicate system users, cleared device IPs); main Verify run
  `52694464896` Attempt 1 hit the known timing flake
  `tests/ci/test-squid-boot-race.sh` (“wait helper timed out too early
  489 ms”), Attempt 2 and PR #54 Verify `52698176498` succeeded (test not
  weakened); CoreDNS Go test transient port conflict `:50234` (rerun PASS).
  Existing open points remain RPi kernel/base-OS manual updates, real global
  IPv6 E2E and Windows-PC tests, Dependabot #71 (low, rescan pending, not
  dismissed) and #121 (medium, `minimatch` in `eblocker-ui/package-lock.json`,
  opened 2026-12-30, not dismissed; no open PRs), npm 3 moderate dev
  advisories, Squid template ownership, RPi hardware boot B8, QUIC tunnel
  limits, trademark/legal review and splash outro donation link.
* **Open follow-ups (4.6.8 final, historical):** 4.6.8 resolved the `missing_content_type`
  ACL gap found by the 4.6.7 VM106 run (PR #50; final VM106 42/42) and
  improved the Controlbar blocked-request display (PR #49; live 49/49 on
  VM106, 35/35 on Pi); release `v4.6.8` and APT sync (502 checks) are green,
  VM106 passed 42/42, Pi 4 passed 304/304 + E2E 20/1/0 and the RPi 4.6.8
  image passed 556 OK/0 FAIL + auto-expand loop PASS. **Remaining points:**
  **4.6.8 VM image deferred by explicit user instruction** ("Bitte erstmal
  kein VM image build"; current VM image remains 4.6.4, no 4.6.8 VM entries
  in manifests/artifacts); RPi kernel/base-OS `dist-upgrade` remains manual
  (`6.12.25` standard kernel kept; 210 pending base upgrades: 19
  kernel/Raspi, 0 eBlocker, 1 `ssh` metapackage); real global IPv6
  end-to-end testing remains external (lab covers NDP/ICAP/Squid/
  certvalidator paths; host/VM106 have no global IPv6 internet); a Windows PC
  privacy-address test remains manual; GitHub rescan of the one remaining low
  Dependabot alert (#71 environment-simulator go-redis; `main` already pins
  `v9.7.3`; not dismissed; 27 legacy alerts dismissed and PR #37-fixed alerts
  auto-closed except #71); Squid template expansion intentionally stays in
  `icapserver`/`squid_reconfigure`; hardware boot of a new RPi image is
  deferred (B8 — the 4.6.8 RPi image was verified offline/chroot and via the
  mounted-image loop test, not booted on hardware); QUIC tunnel payload/
  WebTransport limits remain documented (tunnels bounded by
  `-max-tunnel-streams` 64, `-max-tunnel-datagram-size` 1200 and idle timeout
  2m; payload end-to-end without content inspection); trademark/legal review
  (operator point); splash outro still contains the historical upstream
  donation link (About/Legal/Sidebar/HelpCenter are donation-free).
  See `/var/lib/eblocker-vm/evidence/pr-triage/REPORT.md` for historical
  post-release dependency merges on `main` (#15–#23, #25, #27, #28, #34,
  #35; #24/#26/#32/#33 closed as superseded; Verify run `51523964155`
  Attempt 2 success on `5d2ff80d`; included in 4.6.4, release merge
  `5cbb403a`),
  `/var/lib/eblocker-vm/evidence/4.6.5/{squid-firstboot-timeout,ipv6,quic,archive}/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.6.6/{prep,release-apt,quic-ws-fix}/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.6.7/{prep,release-apt,vm106-final,rpi-final,download-gating,controlbar-details}/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.6.8/{prep,release-apt,controlbar-url-display,squid-missing-ct,vm106-final,rpi-final,rpi-image-final,docs-final}/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.6.9/{prep,release-apt,vm106-final,docs-final}/REPORT.md`
  and `/var/lib/eblocker-vm/evidence/4.6.4/vm-image-final/REPORT.md`
  (current VM image).

## Reproducing

```sh
# 1) build app packages (installs subprojects dependencies + root reactor,
#    including eblocker-icapserver 4.7.0; publishes to local APT by default)
workflows/eblocker/build-eblocker-packages.sh

# 2) build lists package (manual/local; the GitHub workflow does this daily)
workflows/lists/build-eblocker-lists-deb.sh /tmp/eblocker-release-assets

# 3) build native external packages (coredns/network-tools/squid; Debian 12)
EBLOCKER_EXTERNAL_PACKAGES="coredns network-tools squid" \
  EBLOCKER_DEB_OUTPUT_DIR=/tmp/eblocker-release-assets \
  workflows/eblocker/build-external-packages.sh

# 3b) optional Debian 12 security backports + disposable verification
workflows/backports/build-bookworm-backports.sh --arch all --package all
workflows/backports/verify-bookworm-backports.sh --arch all --deb-dir backports-output

# 4) GitHub: push a tag or dispatch the release workflow (see docs/GITHUB_ACTIONS.md)
# 5) APT server: sync latest GitHub release and install 15-minute cron
sudo EBLOCKER_GITHUB_REPO=shedowe19/eblocker tools/apt-server/install-github-sync-cron.sh

# 6) build the VM image (requires root, KVM, running eblocker-apt-server)
#    note: build-vm-image.sh derives its version guard from the project
#    version (^4\.7\.0\.[0-9]{14}$); NO 4.7.0 VM image is built in release prep
#    (latest VM image remains 4.6.4, see docs/VM_IMAGE.md).
#    If ever rebuilt, use the real 4.7.0 build version (e.g. 4.7.0.20270102000000), and after the build
#    restore retained SHA256SUMS lines + append the new lines (script writes
#    only the new lines).
EBLOCKER_EXPECTED_VERSION=4.7.0.20270102000000 TMPDIR=/var/lib/eblocker-vm/tmp \
  EBLOCKER_BUILD_SERIAL_COPY=/var/lib/eblocker-vm/evidence/vm-image-build-serial.log \
  tools/vm/build-vm-image.sh

# 7) build the Raspberry Pi ARM64 image (requires root, qemu-aarch64 binfmt,
#    arm64-native packages and the multiarch APT index; see docs/RASPBERRY_PI_IMAGE.md)
sudo tools/rpi/build-rpi-image.sh --check
# No new 4.7.0 RPi image is built in release prep (latest RPi image remains 4.6.8);
# for a future image use the real 4.7.0 build version, e.g.:
sudo EBLOCKER_EXPECTED_VERSION=4.7.0.20270102000000 \
  EBLOCKER_RPI_EVIDENCE_DIR=/var/lib/eblocker-vm/evidence/4.7.0/rpi-image-final/rpi \
  tools/rpi/build-rpi-image.sh

# 8) Proxmox deployment/test scripts
workflows/proxmox/provision-vm.sh
tests/proxmox-vm-106/ui-nav2.mjs
```

No credentials, tokens, private keys or production secrets are included in
this repository. The repository remote is `origin`
(`https://github.com/shedowe19/eblocker.git`).
