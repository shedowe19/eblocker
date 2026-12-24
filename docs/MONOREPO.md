# eBlocker Monorepo

Date: 2026-12-24. This repository consolidates the eBlocker main project and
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
  eblocker-squid/          maintained Squid fork (Debian packaging 7.8-1+eblocker3)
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
  root reactor (including `eblocker-icapserver:4.6.4` for the lists builder)
  and builds/publishes the four app packages.
* `subprojects/eblocker-lists` builds against `eblocker-icapserver:4.6.4` from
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

* **4.6.4 preparation (local branch `release/4.6.4`, not released):** based
  on `main` `01ed8610` (merge of PR #38). Bumps the application version to
  `4.6.4`, `eblocker-coredns` to `0.9-9` (go-redis 9.6.3; CoreDNS 1.15.0 /
  Go 1.27.5) and `eblocker-squid`/`eblocker-squid-common` to
  `7.8-1+eblocker3` (fresh-install start guard; 4.6.1 wait-for-certvalidator
  retained). Includes PR #37 legacy cleanup (`b611b1f7`, `docs/LEGACY.md`),
  PR #38 build-script hardening and QUIC/Squid first-start races
  (`9010a32d`/`bb6b0dfe`/`01ed8610`), and the dependency updates since
  4.6.3 (#15–#23/#25/#27/#28/#34/#35). DE/EN release notes/splash/message
  center target `v4.6.4`; 4.6.3 contents (toolbar badge contrast 6.34:1,
  RPi root auto-expand) and 4.6.2/4.6.1 fixes remain included. No package
  or image build, APT sync/publication, push, tag or VM106/Pi change was
  performed by the prep step; evidence
  `/var/lib/eblocker-vm/evidence/4.6.4/prep/REPORT.md`.
* **Release:** `v4.6.3` (latest published release) was published on GitHub as latest, not
  draft/prerelease, on 2026-12-24T05:10:46Z: annotated tag object
  `52c7404f86a3115a9bf8ba8935381ab445b5c740` dereferencing to commit
  `1631feed02668114c978ae0c7b1d4a39ec864368` (`Merge branch 'release/4.6.3'
  into main`; `main` at `1631feed`); GitHub Release ID `495652027`; **42
  assets** = 41 `.deb` files + `SHA256SUMS` (4,684 B, SHA-256
  `72e35abccce1a7a082269f872460d8a2249ca33feaeaf6601a1888e5ebfb8efa`;
  `sha256sum -c` 41/41 OK; 42 assets total 245,848,876 B). Release notes
  (`eBlockerOS 4.6.3 – Shedowe Edition`, Full Changelog `v4.6.2...v4.6.3`,
  link `v4.6.3`) were set on the existing release without changing assets.
  The `Release packages` workflow run `51513654821` is
  `completed/success` through all jobs including Publish; it transfers build
  legs via GitHub Actions artifacts (7-day retention). Final app build
  `4.6.3.20261224050112` for `eblocker-baseconfig`,
  `eblocker-certificate-validator`, `eblocker-icapserver`, `eblocker-ui`;
  `eblocker-lists 3.1.0~daily+20261224050524`; `eblocker-coredns 0.9-8`
  (amd64+arm64 rebuilt by the workflow; CoreDNS 1.15.0 / Go 1.27.5);
  `eblocker-network-tools 2.4.5` (amd64+arm64, byte-identical to 4.6.2);
  `eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker2` (amd64+arm64/all,
  rebuilt at the same version); 29 Debian Bookworm security backports
  (Unbound `1.26.3-0+deb12u0.eblocker1`, Tor
  `0.4.9.18-1+deb12u0.eblocker1`, OpenSSH
  `1:10.6p2-1+deb12u0.eblocker1`; 24/29 byte-identical to 4.6.2, 5/29
  rebuilt at the same version). Canonical 41-package set:
  `/var/lib/eblocker-vm/final-release-4.6.3/` (41 `.deb` + `SHA256SUMS`,
  41/41 OK). Prep/local verification: **2997** Java tests (2916
  `eblocker-icapserver` incl. 7 skipped + 81
  `eblocker-certificate-validator`; 0 failures/errors), UI **578** tests in
  **46** files, typecheck, all five SPAs, CI helpers (6/6, 4/4/5/5, 5/5,
  8/8, 8/8), APT tests, RPi auto-expand loop test
  (`/var/lib/eblocker-vm/evidence/4.6.3/prep/REPORT.md`). Signed multiarch
  APT repository synchronized to the 4.6.3 set (`binary-amd64` +
  `binary-arm64`, 24 stanzas each, 41 pool `.deb` files byte-identical to
  the release, **614 checks OK**, 0 old 4.6.2 entries, `gpgv` key
  `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA + ZeroSSL HTTP 200
  `verify=0`; evidence
  `/var/lib/eblocker-vm/evidence/4.6.3/release-apt/REPORT.md`).
  Release `v4.6.2` (tag object `eb025c3d00193e821f44e305eb461ce1dbf1be7e`
  on commit `18e11ea9`, Release ID `495316843`, 42 assets, `SHA256SUMS`
  `59e4b9e0…d20288`, manual publication when the Actions budget was
  exhausted), `v4.6.1` (tag on `c79c898f`, Release ID `495245964`) and
  older releases are superseded historical records in `CHANGELOG.md` and
  the dedicated docs/evidence.
* **Project version:** `4.6.4` (application POMs,
  `eblocker-ui/package.json`/`package-lock.json` and `eblocker-lists`
  dependency on `eblocker-icapserver:4.6.4`); the latest tagged release is
  `v4.6.3`.
* **Release preparation history:** 4.6.0 assembled the local canonical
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
  `/var/lib/eblocker-vm/evidence/4.6.4/prep/REPORT.md`).
* **Packages (final build `4.6.3.20261224050112`):** app packages
  `eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver`, `eblocker-ui` `4.6.3.20261224050112` (`all`;
  `eblocker-ui` carries 4.6.3 Splash/Release-Notes/Message-Center strings
  and links, the Shedowe Edition/About/Legal/HelpCenter content, toolbar
  badge CSS `var(--eb-accent-hover,#a83c00)`, status-filter/dark-mode/
  GitHub-CORS UI; `eblocker-icapserver` includes the 4.6.3 release and the
  retained 4.6.2/4.6.1/4.6.0 features — PR #492 content lists/element
  hiding/picker, GitHub-CORS dynamic-`import()` fix, HTTPS Shield, ZIP,
  VirusTotal, Twitch, QUIC/HTTP3-MITM, DNS/ICAP hardening);
  `eblocker-lists 3.1.0~daily+20261224050524` (`all`);
  `eblocker-coredns 0.9-8` (amd64/arm64, rebuilt by the 4.6.3 workflow:
  CoreDNS 1.15.0/Go 1.27.5, binary amd64 `f7eee668…4e54`), pulls Unbound
  `1.26.3-0+deb12u0.eblocker1`; `eblocker-network-tools 2.4.5`
  (amd64/arm64, DHCP option 12 host names), `eblocker-squid 7.8-1+eblocker2`
  (amd64/arm64), `eblocker-squid-common 7.8-1+eblocker2` (`all`); 29
  backports. `eblocker-crypto` remains local `2.9.8` (71,674 B, 4.6.3
  canonical build SHA-256
  `0b35b2bd592ca081db1880c1e482730cc4a47207592bb6886c37cc7c1f8cc462`);
  canonical 4.6.3 icapserver JAR `eblocker-icapserver_4.6.3.20261224050112_all.jar`
  **2,882,298 B** SHA-256
  `45e9b6478d7e2c5f5cf6d2d46e57d7c212c3eaff655f6e7f9ef6fa113f131e10`,
  `Implementation-Version: 4.6.3`, `Build-Jdk-Spec: 21`.
* **Images:** final VM
  `eblocker-vm-4.6.3.20261224050112-amd64.{qcow2,vdi,vmdk}` (9 GiB virtual
  disk; qcow2 `6e0bcbd7…42bb` 1,342,570,496 B; VDI `166e5882…201b`
  3,145,765,376 B; VMDK `70a306f9…33e6` 1,308,200,448 B; standalone,
  `qemu-img check` OK; `/var/lib/eblocker-vm/images/SHA256SUMS` 9 lines =
  4.6.3 + retained 4.6.2 + retained 4.6.0, 9/9 OK;
  `artifacts/SHA256SUMS` lists 4.6.3 VM + RPi). Fresh-overlay verification
  **PASS, 694/694 checks, 0 FAIL** on final build `4.6.3.20261224050112`:
  firstboot 21/21 pre + 20/20 post, guest-state 132/132 pre + 138/138
  post/final, **408 packages**, kernel `6.1.0-59-cloud-amd64`, 0 failed
  units, 0 OOM, `unbound-resolvconf` masked/inactive, lists
  `20261224050524`, services incl. **eblocker-quic-proxy**, Squid 7.8
  `7.8-1+eblocker2` active `acl ipv4clients src ipv4` (0 warnings) and UDP
  `:3140`, CoreDNS 0.9-8 (1.15.0/go1.27.5), OpenSSH client/common
  `1:10.6p2-1+deb12u0.eblocker1` and no `sshd`; UI 4.6.3
  Shedowe/About/Legal/HelpCenter (14/14), badge contrast **6.34:1**,
  Splash/Message-Center, navigation 42/42, Update UI, HTTPS Shield/system
  suite 46/46, API smoke 23/23, real reboot/persistence and cleanup;
  evidence `/var/lib/eblocker-vm/evidence/4.6.3/vm-image-final/REPORT.md`.
  Build note: attempts 1/2 failed in the test harness (transient SSH
  keepalive drop, host `/tmp` full during VDI conversion); attempt 3
  succeeded with a temporary external `tools/vm/build-vm-image.sh` copy
  (repo unchanged, patch
  `/var/lib/eblocker-vm/evidence/4.6.3/vm-image-final/build/vm-build-script-4.6.3-temp.patch`).
  Before SSL/CA creation `eblocker-quic-proxy` had 62 restarts/63 Missing-CA
  journal lines (0 failed units); after `ssl-enable` + clean restart
  `NRestarts=0`/UDP `:3140`, and 0 Missing-CA/0 boot-race lines after the
  real reboot. RPi artifacts: current
  `eblocker-rpi-4.6.3.20261224050112-arm64.img.xz` 1,068,421,852 B (1,018.9
  MiB compressed; raw 7,054,819,328 B / 6,728.0 MiB, raw SHA-256
  `5f9b1fea…1d12`) SHA-256 `f337e58b…d8a3a`; offline/chroot **465 OK/0
  FAIL**; auto-expand installed/enabled in the fresh image and the
  mounted-image loop test passed (`ALL CHECKS PASSED`); Pi 4 live **250/250**
  (5 upgrades, 2 reboots, 10 core services, badge 6.34:1, status filter
  19/19, dark mode 14/14, branding/help 14/14, GitHub-CORS 42 initial +
  14 dynamic chunks 0 errors, baseline 12/14/8/14/19/7,
  `STANDARD/true/STANDARD`, S26 `sslEnabled=false`, Ugreen sole
  `sslEnabled=true`; kernel `6.18.70-v8+` and root 235G unchanged; test
  device/user removed). RPi retention: 4.6.3 + 4.6.2 + 4.6.0 + 4.5.2 + 4.2.0
  (`rpi/SHA256SUMS` 5 lines, 5/5 OK); VM retention: 4.6.3 + 4.6.2 + 4.6.0 +
  legacy 4.2.0 (`images/SHA256SUMS` 9 lines covering 4.6.3/4.6.2/4.6.0; the
  4.5.2 VM images were removed after 4.6.0). **Open RPi point:** the 4.6.3
  image keeps the standard kernel `6.12.25+rpt-rpi-v8`/`-2712`;
  `dist-upgrade` stays disabled (`EBLOCKER_RPI_APT_UPGRADE=none`, 210
  pending base updates: 19 kernel/Raspi, 0 eBlocker, 1 `ssh` metapackage);
  the unchanged repo build script's OpenSSH 10.6 `sshd -T` Mixed-Case check
  required a temporary external copy with four `grep -qx`→`grep -qix`
  changes (repo clean; patch in `evidence/4.6.3/rpi-image-final/logs/`).
  The 4.6.3 RPi image file was verified offline/chroot, not booted on
  hardware. Context folder holds 4.6.3 VM qcow2, 4.2.0 VM qcow2, 4.6.3 RPi
  image, 4.2.0 RPi image and a matching 4-line `SHA256SUMS` (`sha256sum -c`
  4/4 OK); superseded 4.5.2 context copies removed; `Corefile`,
  `eblocker-monorepo/`, `status` and `trufflehog.*` left untouched. The
  4.6.2/4.6.0 VM and RPi images and the RPi 4.5.2 image remain only under
  `/var/lib/eblocker-vm/images/` / `images/rpi/` (not in the context
  folder).
* **Historical image/verification notes:** 4.6.2 final images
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
* **Included fixes/features (4.6.4, 4.6.3 and retained 4.6.2/4.6.1/4.6.0/4.5.x):**
  4.6.4 PR #38 build-script hardening/start races (VM/RPi harness fixes,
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
  on the APT host. VM 106 was updated and verified separately for 4.6.3 with
  **41/41 checks PASS, 0 FAIL** (5-package update, explicit reboot 26.2 s,
  0 failed units, 0 boot-race lines, badge 6.34:1, branding/help 14/14,
  status filter 19/19, dark mode 14/14, GitHub-CORS 20/20 + browser 56/56,
  PR #492 16/16 + 12/12, regressions, cleanup `OFF/false/OFF`, baseline 15
  devices/17 users/8 profiles/19 blockers/14 filterlists/7 patterns;
  evidence `/var/lib/eblocker-vm/evidence/4.6.3/vm106-final/REPORT.md`).
  Historical VM 106 runs: 4.6.2 39/39, 4.6.1 50/50, 4.6.0 48/48, 4.5.2
  47/48 (1 FAIL GitHub dynamic imports, fixed in 4.6.0), 4.5.1 55/55, 4.5.0
  55/55, 4.4.1 60/60, 4.4.0 55/55. Pi 4 live evidence for 4.6.3 is under
  `/var/lib/eblocker-vm/evidence/4.6.3/rpi-final/REPORT.md`; RPi image
  evidence under `.../4.6.3/rpi-image-final/REPORT.md`.
* **Open follow-ups:** 4.6.4 prep resolves the CoreDNS `0.9-8` → `0.9-9`
  bump, the Squid `7.8-1+eblocker3` fresh-install guard bump and the RPi
  OpenSSH 10.6 `sshd -T` case fix; remaining points: runtime validation of
  the PR #38 QUIC/Squid start behavior on the next freshly built VM/RPi
  image, RPi kernel/base-OS update and hardware boot of a 4.6.4 RPi image,
  optional `ant-launcher` 1.8.2 → 1.10.11 alignment in `netty-icap`,
  GitHub rescan/auto-close of the 6 active Dependabot alerts fixed by PR #37,
  trademark/legal review (operator point), splash outro still contains the
  historical upstream donation link (About/Legal/Sidebar/HelpCenter are
  donation-free). See
  `/var/lib/eblocker-vm/evidence/pr-triage/REPORT.md` for the post-release
  dependency merges on `main` (#15–#23, #25, #27, #28, #34, #35;
  #24/#26/#32/#33 closed as superseded; Verify run `51523964155` Attempt 2
  success on final `main` `5d2ff80d`; these merges plus PR #37 and PR #38
  are included in the 4.6.4 preparation, base `main` `01ed8610`).

## Reproducing

```sh
# 1) build app packages (installs subprojects dependencies + root reactor,
#    including eblocker-icapserver 4.6.4; publishes to local APT by default)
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
#    version (^4\.6\.4\.[0-9]{14}$); the 4.6.3 image build needed a temporary
#    external copy, but the harness fixes (SSH/cloud-init timeouts, TMPDIR,
#    OpenSSH dist-upgrade, policy-rc.d/squid install race, CA-conditioned
#    QUIC check) are now in the repository script via PR #38 (see
#    docs/VM_IMAGE.md); no 4.6.4 image was built by the prep step
EBLOCKER_EXPECTED_VERSION=4.6.4.<timestamp> TMPDIR=/var/lib/eblocker-vm/tmp \
  EBLOCKER_BUILD_SERIAL_COPY=/var/lib/eblocker-vm/evidence/vm-image-build-serial.log \
  tools/vm/build-vm-image.sh

# 7) build the Raspberry Pi ARM64 image (requires root, qemu-aarch64 binfmt,
#    arm64-native packages and the multiarch APT index; see docs/RASPBERRY_PI_IMAGE.md)
sudo tools/rpi/build-rpi-image.sh --check
sudo EBLOCKER_EXPECTED_VERSION=4.6.4.<timestamp> \
  EBLOCKER_RPI_EVIDENCE_DIR=/var/lib/eblocker-vm/evidence/4.6.4/rpi-image-final/rpi \
  tools/rpi/build-rpi-image.sh

# 8) Proxmox deployment/test scripts
workflows/proxmox/provision-vm.sh
tests/proxmox-vm-106/ui-nav2.mjs
```

No credentials, tokens, private keys or production secrets are included in
this repository. The repository remote is `origin`
(`https://github.com/shedowe19/eblocker.git`).
