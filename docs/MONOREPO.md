# eBlocker Monorepo

Date: 2026-12-25. This repository consolidates the eBlocker main project and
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
  root reactor (including `eblocker-icapserver:4.6.8` for the lists builder)
  and builds/publishes the four app packages.
* `subprojects/eblocker-lists` builds against `eblocker-icapserver:4.6.8` from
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

* **4.6.8 preparation (current, not released):** branch `release/4.6.8`
  (base `origin/main` `631fb156` = Merge PR #50; contains PR #49) includes
  PR #49 (`9f06212c`; commits `eeaff768`, `f9c39dcb`, `d0cbb250`): the
  Controlbar formats blocked requests readably, decoded and structured
  (`eblocker-ui/src-vue/controlbar/utils/blockedUrlFormat.ts`,
  `BlockedUrlParams.vue`, `FiltersMenu.vue`, `controlbar.css`). URL parsing
  covers absolute/relative/scheme-less/protocol-relative/malformed inputs,
  splits origin/path/query/fragment before decoding, decodes URL encoding per
  component/parameter (invalid sequences keep the raw value) and decodes
  nested URL-encoded values such as `ddforward` up to two levels while
  preserving encoded separators. The UI shows origin/path prominently,
  parameter rows and fragments separately, shortens values over 120
  characters with `…` while keeping the complete masked value in `title`,
  and wraps long values without horizontal overflow. Sensitive parameter
  names (`api-key`, `apikey`, `api_key`, `dd-api-key`, `key`, `token`,
  `access_token`, `refresh_token`, `id_token`, `auth`, `authorization`,
  `session`, `session_id`, `sid`, `secret`, `client_secret`, `password`,
  `passwd`, `pwd`, `signature`, `sig`, `jwt`, `bearer`, `code`, `cookie`,
  `csrf`, `nonce`, `credential`, etc.), JWT-like values, `Bearer …` values,
  long opaque hex/Base64/Base64URL tokens (≥40 characters), token-like path
  segments, origin credentials and fragment values/parameters are masked as
  `••••` before rendering; raw tokens never reach the DOM, `title`, `aria`
  or screenshots. No new i18n keys; UI **597 tests in 47 files** (including
  new `controlbar-blocked-url.spec.ts` 10 tests and extended
  `controlbar-menus.spec.ts`), typecheck, five SPAs and browser evidence
  (Light/EN, Dark/DE, Ads, no token leak, 0 errors) verify the change; PR #50
  (`631fb156`; commit `db53299c`) fixes the Squid `missing_content_type`
  ACL in `squid.static`: the quoted `rep_mime_type "^$"` was interpreted by
  Squid 7.8 as a file path (`Can not open file ^$ for reading`, empty ACL)
  and never matched, so responses without `Content-Type` bypassed the
  download gate on the Squid RESPMOD fallback (e.g. `/no-ct/eicar`,
  `/no-ct/eicar.bin`; `/no-ct/eicar.com` was only blocked by the `.com`
  extension rule). The unquoted `acl missing_content_type rep_mime_type ^$`
  now matches missing/empty `Content-Type`; `download_response any-of` and
  the dynamic `allow download_response` gate remain unchanged
  (`STANDARD`/`STRICT` only, `OFF` HTML-only). JUnit
  `SquidStaticConfigTest`/`SquidConfigControllerTest` (incl.
  `downloadGateTogglesForStandardAndStrictAndStaysOffInOffMode`) and Maven
  **2964 icapserver tests (7 skipped) + 86 certvalidator = 3050** verify the
  fix; VM106 live before/after: before `/no-ct/eicar` and `/no-ct/eicar.bin`
  were delivered and `squid -k parse` reported the empty ACL; after the fix
  `squid -k parse` RC 0 with no empty-ACL warning and **32/32 live checks**
  (28 requests): `/no-ct/eicar`, `/no-ct/eicar.bin`, `/no-ct/eicar.com`,
  `text/plain`, octet-stream, attachment, `.com`, EICAR ZIP and real
  `secure.eicar.org/eicar.com` blocked, harmless downloads/8 MiB+ video
  unchanged, `OFF` HTML-only, baseline restored, Pi unchanged. Project
  version is **`4.6.8`** (POMs root/parent/baseconfig/certificate-validator/
  icapserver/ui, `eblocker-ui/package.json`/`package-lock.json`,
  `eblocker-lists` dependency on `eblocker-icapserver:4.6.8`);
  `eblocker-coredns` stays **`0.9-9`** (unchanged), `eblocker-network-tools`
  `2.4.5` and the 29 Unbound/Tor/OpenSSH backports are unchanged;
  Squid/-common stays `7.8-1+eblocker4`. DE/EN 4.6.8 release notes/splash/
  message center link `v4.6.8` (Full-Changelog `v4.6.7...v4.6.8`) describe
  PR #49/#50 plus the history note that 4.6.7 (download gate, Controlbar
  details), 4.6.6 (WebSocket/WebTransport handshake fix) and
  4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included. Tests/checks after
  bump: UI **597** tests in **47** files, typecheck, five SPAs; Maven
  **2964** `eblocker-icapserver` tests (7 skipped) + **86**
  `eblocker-certificate-validator` = **3050**; CI helpers (release assets
  6/6, CoreDNS 4/4, Squid 7/7, QUIC unit 6/6, summarize/unittest), APT
  publish/sync, updater, Go coredns/tls-forwarder/quic-proxy, RPi auto-expand
  loop test read-only against the 4.6.4 image, shellcheck/bash/YAML/relative
  links/git diff --check. No package/image build, push, tag, GitHub release,
  APT publication, VM106/Pi change or force-push; evidence
  `/var/lib/eblocker-vm/evidence/4.6.8/prep/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.6.8/controlbar-url-display/REPORT.md` and
  `/var/lib/eblocker-vm/evidence/4.6.8/squid-missing-ct/REPORT.md`.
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
* **Project version:** `4.6.8` (application POMs,
  `eblocker-ui/package.json`/`package-lock.json` and `eblocker-lists`
  dependency on `eblocker-icapserver:4.6.8`); the latest tagged release is
  `v4.6.7`, while 4.6.8 is in preparation (not yet tagged or released).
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
  `/var/lib/eblocker-vm/evidence/4.6.8/squid-missing-ct/REPORT.md`); 4.6.8
  prep builds no package or image. 4.6.8 is the first release since 4.6.4
  to build new VM/RPi images (4.6.5, 4.6.6 and 4.6.7 had no own images;
  retention keeps 4.6.8 new + 4.6.4/4.6.3/4.6.2/4.6.0 plus existing RPi
  4.5.2/4.2.0).
* **Latest built packages (4.6.7 final build `4.6.7.20261225003923`; 4.6.8
  preparation builds no package):** app packages
  `eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver`, `eblocker-ui` `4.6.7.20261225003923` (`all`;
  `eblocker-ui` carries 4.6.7 Splash/Release-Notes/Message-Center strings
  and links), `eblocker-lists 3.1.0~daily+20261225004323` (`all`;
  GitHub hosts the asset with `.` instead of `~`, bytes/SHA identical),
  `eblocker-coredns 0.9-9` (amd64/arm64; CoreDNS 1.15.0 / Go 1.27.5 /
  go-redis 9.6.3, rebuilt by the 4.6.7 workflow), `eblocker-network-tools
  2.4.5` (amd64/arm64), `eblocker-squid 7.8-1+eblocker4`
  (amd64/arm64), `eblocker-squid-common 7.8-1+eblocker4` (`all`) and 29
  backports versions-equal to 4.6.6/4.6.5; canonical set
  `/var/lib/eblocker-vm/final-release-4.6.7/` (42 assets, 41/41 OK;
  release `v4.6.7`, Release ID `496773484`; APT sync 502 checks, 41/41
  byte-identical, `SHA256SUMS` `9ab47e57…`). The 4.6.8 preparation builds
  no packages.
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
* **Latest built images (4.6.4 final build; 4.6.5/4.6.6/4.6.7 had no own
  images; 4.6.8 is the first release since 4.6.4 to build new VM/RPi
  images):** no 4.6.5, 4.6.6 or 4.6.7 images were built (the 4.6.7 final
  release published packages and live-verified VM106 42/43 / RPi 289/289
  on existing devices); the latest built images remain the 4.6.4 VM/RPi
  artifacts. The 4.6.8 preparation builds no image; the 4.6.8 release is
  the first to build new VM/RPi images after 4.6.4, with retention keeping
  4.6.8 new + 4.6.4/4.6.3/4.6.2/4.6.0 (and the existing RPi 4.5.2/4.2.0
  images). Final VM
  `eblocker-vm-4.6.4.20261224160745-amd64.{qcow2,vdi,vmdk}` (9 GiB virtual
  disk; qcow2 `dcb7f348…65aa` 1,427,724,800 B; VDI `d92069b6…fc00`
  3,405,812,224 B; VMDK `ec8e9087…54d1` 1,391,690,240 B; standalone,
  `qemu-img check` OK; `/var/lib/eblocker-vm/images/SHA256SUMS` 12 lines =
  4.6.4 + retained 4.6.3 + retained 4.6.2 + retained 4.6.0, 12/12 OK;
  `artifacts/SHA256SUMS` lists 4.6.4 VM + RPi). Fresh-overlay verification
  **PASS, 765/765 checks, 0 FAIL** (Run 2 canonical) on final build
  `4.6.4.20261224160745`: firstboot 21/21 pre + 20/20 post, guest-state
  140/140 pre + 143/143 post/final, **408 packages**, kernel
  `6.1.0-59-cloud-amd64`, 0 failed units, 0 OOM, `unbound-resolvconf`
  masked/inactive, lists `20261224161043`, services incl.
  **eblocker-quic-proxy** + **eblocker-quic-proxy.path**, Squid 7.8
  `7.8-1+eblocker3` active `acl ipv4clients src ipv4` (0 warnings) and UDP
  `:3140`, CoreDNS 0.9-9 (1.15.0/go1.27.5/go-redis 9.6.3), OpenSSH
  client/common `1:10.6p2-1+deb12u0.eblocker1` and no `sshd`; UI 4.6.4
  Shedowe/About/Legal/HelpCenter (14/14), badge contrast **6.34:1**,
  Splash/Message-Center, navigation 42/42, Update UI, system suite 47/47,
  hardening 15/15 pre + 17/17 post/final, UI 61/61 pre + 63/63 post, real
  reboot/persistence and cleanup; evidence
  `/var/lib/eblocker-vm/evidence/4.6.4/vm-image-final/REPORT.md`. Build
  used the **unchanged repository script** (no temporary copy/patch; PR #38
  fixes included); only `images/SHA256SUMS` needed a manual post-build
  retention merge (9 retained + 3 new lines, 12/12 OK). Run 1 hit a slow
  Certvalidator first-start `wait-for-certvalidator` 60 s timeout with
  automatic systemd restart (`NRestarts=1`, active, post-reboot 0; archived
  under `backup/run1-vm464fin-20261224/`), not a fresh-install deadlock; Run 2
  was clean (`NRestarts=0`). Before SSL/CA creation `eblocker-quic-proxy`
  is inactive/condition-skipped (0 restarts, 0 missing-CA lines, no UDP
  listener); after `ssl-enable` the path unit starts it automatically in
  0.32 s. RPi artifacts: current
  `eblocker-rpi-4.6.4.20261224160745-arm64.img.xz` 1,067,259,988 B (1,017.8
  MiB compressed; raw 7,054,819,328 B / 6,728.0 MiB, raw SHA-256
  `ff822708…790d`) SHA-256 `b025528d…6617`; offline/chroot **500 OK/0
  FAIL**; auto-expand installed/enabled in the fresh image and the
  mounted-image loop test passed (`ALL CHECKS PASSED`); Pi 4 live **258/258**
  + E2E 20/1/0 (9 upgrades = eight eBlocker packages + `libc-ares2`, 2
  reboots, 10 core services, QUIC Path-Watcher active/UDP `:3140`, badge
  6.34:1, status filter 19/19, dark mode 14/14, branding/help 14/14, CoreDNS
  14/14, Secure DNS 6/6, port 853/ICAP 6/6, filter 17/17, Backup v7 9/9, APT
  6/6, PR #492 17/17, GitHub-CORS curl 8/8 + browser 6/6; baseline
  **13/15/8/14/19/7** incl. real device Shedowe-WLP/User 169, normalized
  hash before==after
  `80906abc22daf0028129fd0786c122e887147e640ded366d7e69f4fc29aa5e73`,
  `STANDARD/true/STANDARD`, S26 `sslEnabled=false`, Ugreen sole
  `sslEnabled=true`; kernel `6.18.70-v8+` and root 235G unchanged; test
  device/user removed). RPi retention: 4.6.4 + 4.6.3 + 4.6.2 + 4.6.0 + 4.5.2
  + 4.2.0 (`rpi/SHA256SUMS` 6 lines, 6/6 OK); VM retention: 4.6.4 + 4.6.3 +
  4.6.2 + 4.6.0 + legacy 4.2.0 (`images/SHA256SUMS` 12 lines covering
  4.6.4/4.6.3/4.6.2/4.6.0; 4.5.2 VM images removed after 4.6.0). **Open RPi
  point:** the 4.6.4 image keeps the standard kernel
  `6.12.25+rpt-rpi-v8`/`-2712`; `dist-upgrade` stays disabled
  (`EBLOCKER_RPI_APT_UPGRADE=none`, 210 pending base updates: 19
  kernel/Raspi, 0 eBlocker, 1 `ssh` metapackage); the 4.6.4 image was built
  with the unchanged repo script (OpenSSH-10.6 `grep -qix` fix and QUIC
  path-unit checks included, no temporary copy/patch) and was verified
  offline/chroot, not booted on hardware. Context folder holds 4.6.4 VM
  qcow2, 4.2.0 VM qcow2, 4.6.4 RPi image, 4.2.0 RPi image and a matching
  4-line `SHA256SUMS` (`sha256sum -c` 4/4 OK); superseded 4.6.3 context
  copies removed; `Corefile`, `eblocker-monorepo/`, `status` and
  `trufflehog.*` left untouched. The 4.6.3/4.6.2/4.6.0 VM and RPi images and
  the RPi 4.5.2 image remain only under `/var/lib/eblocker-vm/images/` /
  `images/rpi/` (not in the context folder).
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
* **Included fixes/features (4.6.8 preparation, 4.6.7 final release, 4.6.6
  release, 4.6.5 release, 4.6.4 release, 4.6.3 and retained
  4.6.2/4.6.1/4.6.0/4.5.x):**
  4.6.8 preparation includes PR #49 (`9f06212c`; commits `eeaff768`,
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
  restored, Pi unchanged). 4.6.7 final release includes PR #47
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
  on the APT host. VM 106 was updated and verified separately for 4.6.4 with
  **43/43 checks PASS, 0 FAIL** (9-package update = eight eBlocker packages
  + `libc-ares2`, explicit reboot 25.3 s, 0 failed units, 0 boot-race lines,
  QUIC Missing-CA/PathChanged **18/18**, badge 6.34:1, branding/help 14/14,
  status filter 19/19, dark mode 14/14, GitHub-CORS 20/20 + browser 56/56,
  PR #492 16/16 + 12/12, regressions, cleanup `OFF/false/OFF`, baseline 15
  devices/17 users/8 profiles/19 blockers/14 filterlists/7 patterns;
  evidence `/var/lib/eblocker-vm/evidence/4.6.4/vm106-final/REPORT.md`).
  Historical VM 106 runs: 4.6.3 41/41, 4.6.2 39/39, 4.6.1 50/50, 4.6.0
  48/48, 4.5.2 47/48 (1 FAIL GitHub dynamic imports, fixed in 4.6.0), 4.5.1
  55/55, 4.5.0 55/55, 4.4.1 60/60, 4.4.0 55/55. Pi 4 live evidence for 4.6.4
  is under `/var/lib/eblocker-vm/evidence/4.6.4/rpi-final/REPORT.md`
  (**258/258** + E2E 20/1/0; 4.6.3 historical **250/250**); RPi image
  evidence under `.../4.6.4/rpi-image-final/REPORT.md` (500/0) and
  historical `.../4.6.3/rpi-image-final/REPORT.md` (465/0).
* **Open follow-ups (4.6.8 preparation):** 4.6.8 resolves the
  `missing_content_type` ACL gap found by the 4.6.7 final VM106 run (42/43:
  quoted `^$` treated as a file path/empty ACL, no-Content-Type responses
  bypassing the Squid RESPMOD fallback) through PR #50, and improves the
  Controlbar blocked-request display (readable/decoded/structured, nested
  `ddforward` up to two levels, masked sensitive values/tokens before
  rendering) through PR #49 (UI-only, no backend change); 4.6.7 resolved
  the download protection gate gap for responses without `Content-Type`,
  `text/plain`, Content-Disposition attachments and dangerous URL suffixes
  (Squid RESPMOD) and the QUIC/HTTP3 RESPMOD gap through PR #47, and added
  the Controlbar Tracker/Ads blocked-request detail display through PR #48
  (UI-only, no backend change); 4.6.6
  already resolved the WebSocket/WebTransport ICAP handshake failure found
  live in 4.6.5. The 4.6.5 release already resolved the Squid first-boot
  timeout (wait-for-certvalidator 240 s/`TimeoutStartSec=300s`,
  Squid/-common `7.8-1+eblocker4`), the IPv6 NDP/ICAP session race and
  certvalidator CRL/OCSP address fallback, the QUIC/HTTP3 WebSocket/
  WebTransport/0-RTT/ECH gaps, the archive/document inspection and Squid
  MIME forwarding gap, and the Vite/vue-tsc/maven-source-plugin dependency
  updates (PR #39/#40 merged). Remaining points: RPi kernel/base-OS
  `dist-upgrade` remains a manual follow-up (`6.12.25` standard kernel
  kept; 210 pending base upgrades: 19 kernel/Raspi, 0 eBlocker, 1 `ssh`
  metapackage); real global IPv6 end-to-end testing remains external (the
  lab covers NDP/ICAP/Squid/certvalidator paths; host/VM106 have no global
  IPv6 internet); a Windows PC privacy-address test remains manual;
  GitHub rescan of the one remaining low Dependabot alert (#71
  environment-simulator go-redis; `main` already pins `v9.7.3`; not
  dismissed; 27 legacy alerts dismissed and five of six PR #37-fixed alerts
  auto-closed); Squid template expansion intentionally stays in
  `icapserver`/`squid_reconfigure`; QUIC tunnel payload/WebTransport limits
  remain documented limits (tunnels are bounded by `-max-tunnel-streams`
  64, `-max-tunnel-datagram-size` 1200 and idle timeout 2m; payload stays
  end-to-end without content inspection); hardware boot of a new RPi image
  is deferred (B8 — the 4.6.4 RPi image was verified offline/chroot and via
  the mounted-image loop test, not booted on hardware); trademark/legal
  review (operator point); splash outro still contains the historical
  upstream donation link (About/Legal/Sidebar/HelpCenter are donation-free).
  4.6.7, 4.6.6 and 4.6.5 packages are released; no 4.6.5/4.6.6/4.6.7 VM/RPi
  images exist. 4.6.8 is the first release since 4.6.4 to build new VM/RPi
  images (retention keeps 4.6.8 new + 4.6.4/4.6.3/4.6.2/4.6.0 plus existing
  RPi 4.5.2/4.2.0; 4.6.5–4.6.7 have no own images), and runtime verification
  of PR #49/#50 (and retained PR #47/#48) on a freshly built 4.6.8 VM/RPi
  image remains for the release agent.
  See
  `/var/lib/eblocker-vm/evidence/pr-triage/REPORT.md` for the historical
  post-release dependency merges on `main` (#15–#23, #25, #27, #28, #34,
  #35; #24/#26/#32/#33 closed as superseded; Verify run `51523964155`
  Attempt 2 success on final `main` `5d2ff80d`; these merges plus PR #37 and
  PR #38 are included in 4.6.4, release merge `5cbb403a`),
  `/var/lib/eblocker-vm/evidence/4.6.5/{squid-firstboot-timeout,ipv6,quic,archive}/REPORT.md`
  for the 4.6.5 feature evidence,
  `/var/lib/eblocker-vm/evidence/4.6.6/quic-ws-fix/REPORT.md` for the PR #46
  fix/live evidence,
  `/var/lib/eblocker-vm/evidence/4.6.6/prep/REPORT.md` for the 4.6.6
  preparation evidence,
  `/var/lib/eblocker-vm/evidence/4.6.7/download-gating/REPORT.md` for the
  PR #47 fix/live evidence,
  `/var/lib/eblocker-vm/evidence/4.6.7/controlbar-details/REPORT.md` for the
  PR #48 Controlbar evidence,
  `/var/lib/eblocker-vm/evidence/4.6.7/{prep,release-apt,vm106-final,rpi-final}/REPORT.md`
  for the 4.6.7 preparation/final release/live evidence,
  `/var/lib/eblocker-vm/evidence/4.6.8/controlbar-url-display/REPORT.md` for
  PR #49, `/var/lib/eblocker-vm/evidence/4.6.8/squid-missing-ct/REPORT.md`
  for PR #50, and `/var/lib/eblocker-vm/evidence/4.6.8/prep/REPORT.md` for
  the 4.6.8 preparation evidence.

## Reproducing

```sh
# 1) build app packages (installs subprojects dependencies + root reactor,
#    including eblocker-icapserver 4.6.8; publishes to local APT by default)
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
#    version (^4\.6\.8\.[0-9]{14}$); no 4.6.8 image is built by prep (4.6.8
#    is the first release since 4.6.4 to build new VM/RPi images; the 4.6.7
#    package release is the current baseline; see docs/VM_IMAGE.md). Example
#    timestamp below; the release agent uses the real build version. After
#    the build, restore retained SHA256SUMS lines + append the new lines if
#    needed (script writes only the new lines).
EBLOCKER_EXPECTED_VERSION=4.6.8.20261225000000 TMPDIR=/var/lib/eblocker-vm/tmp \
  EBLOCKER_BUILD_SERIAL_COPY=/var/lib/eblocker-vm/evidence/vm-image-build-serial.log \
  tools/vm/build-vm-image.sh

# 7) build the Raspberry Pi ARM64 image (requires root, qemu-aarch64 binfmt,
#    arm64-native packages and the multiarch APT index; see docs/RASPBERRY_PI_IMAGE.md)
sudo tools/rpi/build-rpi-image.sh --check
sudo EBLOCKER_EXPECTED_VERSION=4.6.8.20261225000000 \
  EBLOCKER_RPI_EVIDENCE_DIR=/var/lib/eblocker-vm/evidence/4.6.8/rpi-image-final/rpi \
  tools/rpi/build-rpi-image.sh

# 8) Proxmox deployment/test scripts
workflows/proxmox/provision-vm.sh
tests/proxmox-vm-106/ui-nav2.mjs
```

No credentials, tokens, private keys or production secrets are included in
this repository. The repository remote is `origin`
(`https://github.com/shedowe19/eblocker.git`).
