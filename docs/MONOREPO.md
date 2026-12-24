# eBlocker Monorepo

Date: 2026-12-23. This repository consolidates the eBlocker main project and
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
  RestExpress/
  eblocker-coredns/        Go DNS server
  eblocker-dns/            Ruby DNS component
  async-dns/               Ruby async DNS library
  eblocker-squid/          maintained Squid fork (Debian packaging 7.8-1+eblocker2)
  squid/                   older Squid fork/upstream mirror (4.6)
  eblocker-led/            Ruby LED component
  async-io/                Ruby async I/O library
  eblocker-async-redis/    Ruby async Redis library
  process-daemon/          Ruby process daemon/library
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
  root reactor (including `eblocker-icapserver:4.6.3` for the lists builder)
  and builds/publishes the four app packages.
* `subprojects/eblocker-lists` builds against `eblocker-icapserver:4.6.3` from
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

## Current release state

* **Release:** `v4.5.2` published on GitHub (annotated tag object
  `9ffd94a154107c152362dd3e32c1e24af9c60c34` on commit
  `3c3b23214cb3f09c322ad7d4e018f106ee1b6ae9`; `main` at `3c3b2321`; 13
  assets = 12 `.deb` + `SHA256SUMS`) on 2026-12-23T15:55:30Z as latest, not
  draft/prerelease; final app build `4.5.2.20261223155000` for baseconfig,
  certificate-validator, icapserver, ui; `eblocker-lists
  3.1.0~daily+20261223155209`; `eblocker-coredns 0.9-7` (amd64+arm64,
  rebuilt by the release workflow at the same version);
  `eblocker-network-tools 2.4.5` (amd64+arm64); `eblocker-squid`/
  `eblocker-squid-common 7.2-2`. Release `Release packages` run `51367523210`
  attempt 3 is green through all 7 jobs including Publish and Cleanup; Verify
  run `51367523103` is green; both have 0 Actions artifacts. Attempt 1 failed
  with a data-dependent `BufferOverflowException` in `SingleFileFilter`
  (fixed 1024-byte buffer, no code change); attempt 2 (`--failed`) reused the
  already-deleted staging tag; full rerun attempt 3 succeeded. Prep/local
  verification: **2966** Java tests (2885 `eblocker-icapserver` incl. 7
  skipped + 81 `eblocker-certificate-validator`; 0 failures/errors),
  `HttpsShield*Test` 129 tests/1 skipped, UI **555** tests in **42** files,
  typecheck, all five SPAs, Go package-build tests and CI helper 8+5+8
  (`/var/lib/eblocker-vm/evidence/4.5.2/prep/REPORT.md`). Signed multiarch
  APT repository synchronized (`binary-amd64` + `binary-arm64`, 9 packages
  each, 12 pool `.deb` files byte-identical to the release, old 4.5.1
  app/lists packages replaced, app version `4.5.2.20261223155000`; `gpgv` key
  `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA + ZeroSSL HTTP 200
  `verify=0`; evidence `/var/lib/eblocker-vm/evidence/4.5.2/apt-sync/REPORT.md`).
  Release `v4.5.1` (tag on `913b6dde`, 2960 Java tests, release run
  `51236568317`) and older releases are superseded historical records in
  `CHANGELOG.md` and the dedicated docs/evidence.
* **Project version:** `4.6.3` (application POMs, `eblocker-ui/package.json`/
  `package-lock.json` and `eblocker-lists` dependency on
  `eblocker-icapserver:4.6.3`); the latest tagged release is `4.6.2`.
  The 4.6.0 release prep assembled a local canonical 41-package set
  (12 eBlocker packages including Squid 7.8 amd64/arm64 and CoreDNS
  1.15.0/Go 1.27.5 plus 29 Debian Bookworm backports) under
  `/var/lib/eblocker-vm/final-release-4.6.0/`; evidence:
  `/var/lib/eblocker-vm/evidence/4.6.0/final-prep/REPORT.md`. No 4.6.0
  push/tag/release/APT publication or VM106/Pi change was performed by that
  prep step.
  The 4.6.1 release prep bumps the app version to `4.6.1`, sets
  `eblocker-coredns` to `0.9-8` (CoreDNS 1.15.0/Go 1.27.5 unchanged) so APT
  replaces 4.6.0 installations, bumps `eblocker-squid`/
  `eblocker-squid-common` to `7.8-1+eblocker2` (installed `squid.service`
  requires/orders `certvalidator.service`, waits for port 7443 via
  `wait-for-certvalidator` and restarts on failure) and assembles the local
  canonical 41-package set under `/var/lib/eblocker-vm/final-release-4.6.1/`;
  evidence: `/var/lib/eblocker-vm/evidence/4.6.1/prep/REPORT.md`. No 4.6.1
  push/tag/release/APT publication or VM106/Pi change was performed by that
  prep step.
  The 4.6.2 release prep merges `feat/branding-help` (Shedowe Edition
  branding, independence/trademark disclaimer, rewritten About/Legal pages
  without donation links, sidebar donation CTA removed, integrated offline
  help with 4 categories and 15 topics in DE/EN), bumps the app version to
  `4.6.2`, keeps `eblocker-coredns 0.9-8`, `eblocker-squid`/
  `eblocker-squid-common 7.8-1+eblocker2`, verified `eblocker-lists`,
  `eblocker-network-tools 2.4.5` and the 29 backports, and assembles the local
  canonical 41-package set under `/var/lib/eblocker-vm/final-release-4.6.2/`;
  evidence: `/var/lib/eblocker-vm/evidence/4.6.2/prep/REPORT.md`. No 4.6.2
  push/tag/release/APT publication or VM106/Pi change is performed.
  The 4.6.3 release prep merges `fix/badge-contrast` (toolbar edition badge
  contrast raised to WCAG AA 6.34:1 with a regression test) and
  `feat/rpi-auto-expand` (first-boot root-partition/ext4 expansion to the full
  SD card, standard Linux kernel unchanged, no dist-upgrade), bumps the app
  version to `4.6.3`, adds DE/EN 4.6.3 release notes/splash/message-center
  (link `v4.6.3`) and keeps all 4.6.2 and 4.6.1 features/fixes. No package or
  image build, tag or APT publication is performed by this prep step; the
  release build runs via GitHub Actions. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.3/prep/REPORT.md`.
* **Packages (final build `4.5.2.20261223155000`):** app packages
  `eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver`, `eblocker-ui` `4.5.2.20261223155000` (`all`;
  `eblocker-ui` includes the 4.5.2 Splash-/Release-Notes/Message-Center
  strings/links (Statusfilter, Dark Mode, GitHub-CORS-Fix), `theme-init.js`
  early theme bootstrap, shared light/dark tokens, status-filter and theme
  tests; `eblocker-icapserver` includes the 4.5.2 GitHub first-party asset
  exception (`HttpsShieldSupport`/`HttpsShieldRequestProcessor`, fail-closed
  for missing/mismatched/spoofed Referer/Origin) on top of the 4.5.1
  VirusTotal key UI/API and Squid IPv6 `macssl` ACL fix and retained 4.5.0/
  4.4.x features — QUIC/HTTP3-MITM proxy, ZIP scanner, optional VirusTotal
  scanner, Twitch native/legacy fix, HTTPS Shield modes/media/download
  protection, automatic DHCP device names, CoreDNS/port-853/DoT/DoH and
  ICAP/TLS-forwarder hardening; `eblocker-lists
  3.1.0~daily+20261223155209` (`all`); `eblocker-coredns 0.9-7` (amd64/arm64,
  rebuilt by the 4.5.2 workflow, new hashes; pulls Unbound `1.17.1-2+deb12u4`
  and `dns-root-data 2024071801~deb12u1`), `eblocker-network-tools 2.4.5`
  (amd64/arm64, DHCP option 12 host names), `eblocker-squid 7.2-2`
  (amd64/arm64), `eblocker-squid-common 7.2-2` (`all`). `eblocker-crypto`
  remains local `2.9.8` (71,674 B, 4.5.2 RPi-image rebuild
  `26869a0784c7caadcbf1b68f9da463bb335b617d86ad880e93a757bb2847078b`;
  4.5.1 was `cdb446e8…bdc9`, content identical to the 4.5.0 jar
  `607cf604…4952` except ZIP timestamp); canonical 4.5.2 icapserver JAR
  `2,865,791 B` SHA-256
  `6f7f60f2d96aa2d9012f128c4aa7124435ec8cf3b28fae98d844f106b4bddf61`.
  External versions remain network-tools `2.4.5`, CoreDNS `0.9-7` and
  Squid/Squid-common `7.2-2`; network-tools/squid/squid-common `.deb` bytes
  are identical to 4.5.1.

* **Images:** final VM
  `eblocker-vm-4.5.2.20261223155000-amd64.{qcow2,vdi,vmdk}` (9 GiB virtual
  disk; qcow2 `7180f715…ddd3b` 1,350,565,888 B; VDI `b1278138…9851d`
  3,149,959,680 B; VMDK `a7ee6456…9a6b` 1,316,678,144 B; standalone,
  `qemu-img check` OK; checksums in `/var/lib/eblocker-vm/images/SHA256SUMS`
  and `artifacts/SHA256SUMS`). Fresh-overlay verification **PASS** on final
  build `4.5.2.20261223155000`: 21/21 first boot, 20/20 post-reboot,
  guest-state invariants 160/160 pre and 161/161 post/final, 0 failed units,
  0 OOM, 411 packages, `unbound-resolvconf` masked/inactive, lists
  `20261223155209`, services incl. **eblocker-quic-proxy**, Squid active
  `acl ipv4clients src ipv4` (0 warnings) and UDP `:3140`, status filter
  API/UI PASS, dark mode across 5 SPAs PASS (contrast ≥4.71:1, no flash,
  cookie/port persistence), GitHub-CORS protocol PASS, UI 4.5.2
  Splash/Message-Center/Lizenz/Update/Shield PASS, HTTPS Shield live
  **18/18** (58 requests, incl. GitHub-CORS) and QUIC 14/14, ZIP 9/9,
  Backup v7 15/15, Secure DNS 8/8, ICAP OPTIONS 300/300, TLS-forwarder,
  filter smoke, E2E 20 pass/1 skip/0 fail, real reboot/persistence;
  evidence `/var/lib/eblocker-vm/evidence/4.5.2/vm-image-final/REPORT.md`.
  The superseded 4.5.1 VM images were removed; the legacy 4.2.0 VM artifacts
  are retained. Build-script note: the 4.5.2 VM build used a temporary
  external copy of `tools/vm/build-vm-image.sh` (repo unchanged, first
  attempt succeeded; patch
  `/var/lib/eblocker-vm/evidence/4.5.2/vm-image-final/build/vm-build-script-4.5.2-temp.patch`).
  Before SSL/CA creation `eblocker-quic-proxy` had 61 Missing-CA attempts
  (0 failed units); after `ssl-enable`/restart and after reboot with
  persisted CA it ran cleanly. Known boot race: Squid logs transient
  `ssl_crt_validator helpers are crashing too rapidly` lines (15 post, 42
  cumulative) and recovers automatically with 0 failed units.
  RPi artifacts: current `eblocker-rpi-4.5.2.20261223155000-arm64.img.xz`
  1,056,824,680 B (raw 7,054,819,328 B, raw SHA-256 `4ea16699…60b5`) SHA-256
  `0b2db212…1ed982`; offline/chroot **312 OK/0 FAIL**; Pi 4 live **86/86**
  (5 upgrades, 10 core services, status filter/dark mode live, GitHub-CORS
  only partial: 42 initial assets vs 49 dynamic chunks blocked, baseline
  `STANDARD/true/STANDARD`, S26 `sslEnabled=false`, Ugreen sole
  `sslEnabled=true`; kernel after reboot `6.18.70-v8+` with boot kernel
  already present; Squid boot transient recovered). RPi retention: 4.5.2 +
  4.5.1 + 4.2.0 (4.5.0 removed); `rpi/SHA256SUMS` 3 lines. **Open RPi
  kernel point:** image keeps kernel `6.12.25+rpt-rpi-v8`/`-2712`;
  `dist-upgrade` blocked by resolver setup before final apt update and
  EXDEV on bind-mounted `/usr/bin/systemctl` during systemd upgrade; final
  build used `EBLOCKER_RPI_APT_UPGRADE=none` (209 pending base updates,
  19 kernel/Raspi, 0 eBlocker). New image not booted on hardware. Context
  folder holds 4.5.2 VM qcow2, 4.2.0 VM qcow2, 4.5.2 RPi image, 4.2.0 RPi
  image and a matching 4-line `SHA256SUMS` (4/4 OK); superseded 4.5.1
  context copies removed (4.5.1 RPi image remains only in
  `/var/lib/eblocker-vm/images/rpi/`).
* **Open product finding (GitHub-CORS dynamic imports):** the 4.5.2 fix
  allows initial/top-level `github.githubassets.com` scripts (42/42 with
  ACAO `*`) and blocks missing/spoofed/third-party scripts fail-closed, but
  dynamic `import()` chunks send `Referer: github.githubassets.com/...` with
  `Origin: https://github.com` and are still blocked with `307 about:blank`
  (VM 106: 52 chunks / 52 CORS errors; Pi: 49 chunks / 49 CORS errors).
  Browser criterion on VM 106 is therefore **FAIL (47/48 checks)**;
  follow-up in `HttpsShieldSupport` with dynamic-import tests recommended.
  Evidence `/var/lib/eblocker-vm/evidence/4.5.2/vm106-final/REPORT.md`,
  `rpi-final/REPORT.md`.
* **Included fixes/features (4.5.2 and retained 4.5.1/4.5.0/4.4.x base):**
  status filter Personal Device Firewall (`4a87a17b`, merged `0181ed7d`),
  dark mode across all 5 SPAs (`10ada35f`, merged `3e89bac6`, styling fix
  `d93ba19e`), GitHub first-party asset CORS fix (`6bf28321`, merged
  `c398b305`), release commit `3c3b2321`. Retained from 4.5.1: VirusTotal
  key UI (`f0f3980c`), Squid IPv6 `macssl` ACL fix (`2a88a6b2`),
  Splash/Release-Notes 4.5.1 (`54c0cefc`, `545885e0`); from 4.5.0: QUIC/
  HTTP3-MITM, MAC IPv6 firewall/Squid `macssl` 3132, ZIP/VirusTotal/Twitch,
  dynamic VM build guard; and the documented 4.4.1/4.4.0/4.3.x
  protections.
* **Proxmox VM 106:** `eblocker-vm` on `intern1`, `10.0.17.90/24`, gw
  `10.0.17.254`; HTTPS/SSL enabled; APT `https://10.0.17.138/eblocker`;
  automatic updates 02:30–04:30; GitHub release sync cron every 15 minutes
  on the APT host. VM 106 was updated and verified separately for 4.5.2 with
  **47/48 checks PASS, 1 FAIL** (5-package update, auto-reboot 25.6 s,
  explicit reboot 26.1 s, 0 failed units, status filter 19/19, dark mode
  14/14, GitHub-CORS protocol 11/11 but browser FAIL 52 chunks, regressions,
  cleanup `OFF/false/OFF`, 15 devices/17 users; evidence
  `/var/lib/eblocker-vm/evidence/4.5.2/vm106-final/REPORT.md`). Historical
  4.5.1 VM 106 run passed 55/55; 4.5.0 55/55, 4.4.1 60/60, 4.4.0 55/55.
  Pi 4 live evidence for 4.5.2 is under
  `/var/lib/eblocker-vm/evidence/4.5.2/rpi-final/REPORT.md`; RPi image
  evidence under `.../4.5.2/rpi-image-final/REPORT.md`.


## Reproducing

```sh
# 1) build app packages (installs subprojects dependencies + root reactor,
#    including eblocker-icapserver 4.6.3; publishes to local APT by default)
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
#    version (^4\.5\.2\.[0-9]{14}$); the final 4.5.2 image build used a
#    temporary external copy with harness fixes for the known SSH timeout,
#    cloud-init wait and the pre-finalization QUIC listener check before CA
#    initialization (see docs/VM_IMAGE.md; repo script unchanged)
EBLOCKER_EXPECTED_VERSION=4.5.2.20261223155000 TMPDIR=/var/lib/eblocker-vm/tmp \
  EBLOCKER_BUILD_SERIAL_COPY=/var/lib/eblocker-vm/evidence/vm-image-build-serial.log \
  tools/vm/build-vm-image.sh

# 7) build the Raspberry Pi ARM64 image (requires root, qemu-aarch64 binfmt,
#    arm64-native packages and the multiarch APT index; see docs/RASPBERRY_PI_IMAGE.md)
sudo tools/rpi/build-rpi-image.sh --check
sudo EBLOCKER_EXPECTED_VERSION=4.5.2.20261223155000 \
  EBLOCKER_RPI_EVIDENCE_DIR=/var/lib/eblocker-vm/evidence/4.5.2/rpi-image-final/rpi \
  tools/rpi/build-rpi-image.sh

# 8) Proxmox deployment/test scripts
workflows/proxmox/provision-vm.sh
tests/proxmox-vm-106/ui-nav2.mjs
```

No credentials, tokens, private keys or production secrets are included in
this repository. The repository remote is `origin`
(`https://github.com/shedowe19/eblocker.git`).
