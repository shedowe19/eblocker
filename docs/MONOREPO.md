# eBlocker Monorepo

Date: 2026-12-22. This repository consolidates the eBlocker main project and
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
  eblocker-squid/          maintained Squid fork (Debian packaging 7.2-2)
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
  root reactor (including `eblocker-icapserver:4.5.1` for the lists builder)
  and builds/publishes the four app packages.
* `subprojects/eblocker-lists` builds against `eblocker-icapserver:4.5.1` from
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

* **Release:** `v4.5.0` published on GitHub (annotated tag `v4.5.0` on
  `4ada91457a7b2a6b026cb571a531d82cf6c50ceb`; `main` at `4ada9145`; 13
  assets = 12 `.deb` + `SHA256SUMS`) on 2026-12-22T19:43:43Z as latest,
  not draft/prerelease; final app build `4.5.0.20261222192856` for
  baseconfig, certificate-validator, icapserver, ui;
  `eblocker-lists 3.1.0~daily+20261222193309`; `eblocker-coredns 0.9-7`
  (amd64+arm64, rebuilt by the release workflow at the same version);
  `eblocker-network-tools 2.4.5` (amd64+arm64);
  `eblocker-squid`/`eblocker-squid-common 7.2-2`. The release was built and
  published by the artifact-free `Release packages` workflow via a temporary
  staging draft release (run `51148696374` fully green including Publish and
  Cleanup; Verify run `51148694216` green; 0 Actions artifacts for both
  runs). Release-build verification: 2940 Java tests (2859
  `eblocker-icapserver` incl. 1 opt-in skipped live VirusTotal test + 81
  `eblocker-certificate-validator`; 0 failures, 0 errors, 7 skipped total),
  Go QUIC proxy 47 test functions / 100 test+subtest events (static
  amd64/arm64 binaries), UI 513 tests in 39 files, typecheck, C 12/12 and CI
  helper 8+5 (+8 summarize-test); reports as job summary/logs, optional
  `EBLOCKER_CI_REPORT_DIR`. Signed multiarch APT repository synchronized
  (`binary-amd64` + `binary-arm64`, 9 packages each, 12 pool `.deb` files
  byte-identical to the release, old 4.4.1 app/lists packages replaced, app
  version `4.5.0.20261222192856`; `gpgv` key
  `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA + ZeroSSL verified).
  The previous `v4.4.1` release (tag on `3082f6fd`, 2889 Java tests, release
  run `51124538413`) and `v4.4.0` (tag on `312f40e8`, 2871 Java tests,
  release run `50982553719`) are superseded and documented in historical
  sections and in `CHANGELOG.md`.
* **Project version:** `4.5.1` (application POMs, `eblocker-ui/package.json`/
  `package-lock.json` and `eblocker-lists` dependency on
  `eblocker-icapserver:4.5.1`); latest published release is `4.5.0`.
* **Packages (final build `4.5.0.20261222192856`):** app packages
  `eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver`, `eblocker-ui` `4.5.0.20261222192856` (`all`;
  `eblocker-ui` includes the Splash-/Release-Notes 4.5.0 strings/links for
  QUIC/HTTP3-MITM, IPv6/MAC/Squid `macssl` 3132 and ZIP/VirusTotal/Twitch
  with the `v4.5.0` release link, plus the retained 4.4.0 HTTPS Shield
  cards; `eblocker-baseconfig` includes the self-contained
  `ERR_ICAP_FAILURE` template; `eblocker-icapserver` includes the 4.5.0
  features — new Go `eblocker-quic-proxy` dispatcher, static `amd64`/`arm64`
  binaries and hardened unit (HTTP/3 on UDP `:3140`, ICAP `127.0.0.1:1344`,
  dynamic eBlocker-CA leaves, `GOMEMLIMIT=128MiB`), `HttpsShieldZipScanner`
  recursive ZIP inspection, optional `HttpsShieldVirusTotalScanner` API v3
  hash lookup, Twitch native/legacy 200 dummy response in
  `AbstractTransaction`, Squid `macssl` port `3132` template/ACL/splice and
  `quic.proxy.port=3140`/`proxyHTTPSMacPort=3132`, Netty QUIC codec jars —
  on top of the 4.4.1 fixes — Twitch-auth KPSDK exemption in
  `HttpsShieldRequestProcessor`/`HttpsShieldSupport`, `FailedConnection`
  occurrence list/`AutoTrustAppService` repeated TLS-reset evidence and
  `ForwardDecisionProcessor` `Decision.PASS` plus rendered-HTML EICAR
  exclusion — and the 4.4.0 global `HttpsShieldMode` OFF/STANDARD/STRICT,
  `https_shield_media_adblock_enabled` and
  `HttpsShieldDownloadProtectionMode` settings, APIs, Redis persistence and
  additive backup/restore, content/header request/response processors,
  experimental YouTube/Twitch/same-domain media ad-blocking and download/
  content-protection processors (EICAR/PE/ELF/Mach-O/PowerShell/double
  extensions/optional ClamAV; STRICT extensions/content-types/cross-domain
  password forms; 8 MiB scan limit), plus automatic device names from DHCP
  host names with `Device.nameSource` persistence, IPv4/IPv6 client port-853
  firewall rejection, hostname-based DoT/DoH validation, and ICAP/TLS
  forwarder event-loop isolation with dedicated `icap-transaction-*`
  threads); `eblocker-lists 3.1.0~daily+20261222193309` (`all`);
  `eblocker-coredns 0.9-7` (amd64/arm64, pulling
  `unbound`/`unbound-anchor 1.17.1-2+deb12u4` and
  `dns-root-data 2024071801~deb12u1`, with NXDOMAIN for
  `use-application-dns.net` and 26 curated DoH/DoT provider domains plus
  CoreDNS bootstrap for hostname upstreams), `eblocker-network-tools 2.4.5`
  (amd64/arm64, `arp_read` publishes DHCP option 12 host names),
  `eblocker-squid 7.2-2` (amd64/arm64), `eblocker-squid-common 7.2-2`
  (`all`). `eblocker-crypto` remains local `2.9.8` (JSON crypto cache fix
  and long-CN CN≤64/SAN-full fix; canonical 4.5.0 build artifact SHA-256
  `607cf604ef4d419afc98c6ddb27862c3023dad33689328938423b85c83204952`,
  71,674 B, matching the 4.5.0 `eblocker-icapserver` package deb and VM/RPi
  images; 4.4.1 was
  `d4e31f30c5f75817e7daf2d068d8142f526f75ff9cb09d09c45bc9bb76c5a3aa`,
  4.4.0 was `ece4dd197f7c5521dbba9ff6a441e3f8e15d776f2560b039bb233d413867f816`,
  4.3.2 was `9bb9867f…9ef6`); updater conffile fix in
  `eblocker-icapserver`; static Go `eblocker-tls-forwarder` and
  `eblocker-quic-proxy` dispatcher/binaries and units in
  `eblocker-icapserver`. `eblocker-coredns 0.9-7` postinst masks
  `unbound-resolvconf.service` and writes `RESOLVCONF=false` in
  `/etc/default/unbound`; invalid Secure-DNS configs return HTTP 400 and
  leave the config unchanged. External versions remain network-tools
  `2.4.5`, CoreDNS `0.9-7` (rebuilt by the 4.5.0 workflow, new hashes) and
  Squid/Squid-common `7.2-2`; network-tools/squid/squid-common `.deb` bytes
  are identical to 4.4.1.
* **Images:** final VM
  `eblocker-vm-4.5.0.20261222192856-amd64.{qcow2,vdi,vmdk}` (9 GiB virtual
  disk; qcow2 `deb83781…b7b6` 1,356,201,984 B; VDI `8d446af1…7277`
  3,169,882,624 B; VMDK `8ca94b14…7ebb` 1,322,249,216 B; standalone,
  `qemu-img check` OK; checksums in
  `/var/lib/eblocker-vm/images/SHA256SUMS` and `artifacts/SHA256SUMS`).
  Fresh-overlay verification **PASS** on final build
  `4.5.0.20261222192856`: 21/21 first boot, 20/20 post-reboot, guest-state
  invariants 99/99 pre/pre-reboot/post and 100/100 final, **0 failed units**,
  0 OOM, `unbound-resolvconf` masked/inactive (`RESOLVCONF=false`), services
  incl. Unbound, TLS-forwarder, **eblocker-quic-proxy** and arpread/arpwrite,
  lists `20261222193309`, Squid `macssl` 3132 and UDP `:3140`, CoreDNS 0.9-7
  canary/provider NXDOMAIN + port-853 rules, hostname DoT/DoH with bootstrap
  Corefile and live DNSSEC/DoT/DoH, Secure DNS 14/14 incl. 12/12 invalid
  configs HTTP 400, UI/API smoke (42/42 routes, 6/6 functional pre/post),
  Splash/Message-Center 4.5.0 EN/DE with 3 highlights and `v4.5.0` link,
  HTTPS Shield settings page `#!/https/shield`, HTTPS Shield API defaults
  `OFF/false/OFF` and 14/14 invalid requests HTTP 400, **48/48** live
  HTTPS Shield checks and **48/48** 4.4.1-fix regression checks pre and post
  via real Squid/ICAP/TLS-forwarder, 4.5.0 features pre/post (QUIC/HTTP3-MITM
  14/14, ZIP 9/9, Twitch 9/9, VirusTotal no-key 2/2, MAC/Squid 7/7), ICAP
  OPTIONS **300/300** pre/post (3 passes, 32 dedicated
  `icap-transaction-*` threads, 0 event-loop TLS stacks), TLS-forwarder
  15/15 and live 200/400, filter smoke 15/15 pre/post, Backup v7 12/12,
  E2E 20 pass/1 skip/0 fail, real reboot with persistence; evidence
  `/var/lib/eblocker-vm/evidence/4.5.0/vm-image-final/REPORT.md`. The
  superseded 4.4.1 VM images (`qcow2`/`vdi`/`vmdk`) were removed; the old
  `4.2.0.20261221103325` VM artifacts (`qcow2`/`vdi`/`vmdk`) and context
  qcow2 copy are retained (not deleted; earlier 4.4.1/4.4.0/4.3.x builds were
  removed previously; pre-cleanup listing in
  `/var/lib/eblocker-vm/evidence/4.5.0/vm-image-final/build/pre-images-SHA256SUMS.txt`).
  RPi artifacts are maintained separately: current
  `eblocker-rpi-4.5.0.20261222192856-arm64.img.xz` 1,067,177,552 B
  (7,054,819,328 B raw, raw SHA-256 `c48b4f4c…6d2cd`) SHA-256
  `71c6add3…eb25b`, offline/chroot **237/237** OK, Pi 4 live **131/131**
  (5-package update; 10 core services incl. new `eblocker-quic-proxy`;
  Squid `macssl` 3132 + IPv4/IPv6 MAC firewall rules; Twitch native 200
  dummy response; ZIP STANDARD+STRICT; VirusTotal key provisioned `0600
  icapd:icapd` at `/opt/eblocker-icap/keys/virustotal.key`, valid API key
  accepted, clean candidate not blocked, key never logged and left in
  place; CoreDNS 14/14, Secure DNS 8/8, port 853, ICAP < 20 ms, filter
  16/16, UI navigation 41/41, E2E 20/1/0, active page smoke 7/7, Backup v7
  8/8, APT LAN-CA/ZeroSSL; test device/user removed, 12 existing devices
  preserved, S26 `sslEnabled=false`, Ugreen sole `sslEnabled=true`, baseline
  `STANDARD/true/STANDARD` restored; evidence
  `/var/lib/eblocker-vm/evidence/4.5.0/rpi-final/REPORT.md` and
  `/var/lib/eblocker-vm/evidence/4.5.0/rpi-image-final/REPORT.md`); the
  4.4.1 and 4.2.0 RPi images were retained, the 4.4.0 image was removed and
  `rpi/SHA256SUMS` has 2 lines (4.5.0 + 4.4.1). The context folder holds the
  final 4.5.0 VM qcow2, the retained 4.2.0 VM qcow2, the 4.5.0 RPi image,
  the retained 4.2.0 RPi image and a matching 4-line `SHA256SUMS`;
  superseded context copies of the 4.4.1 VM qcow2 and RPi 4.4.1 image were
  removed (the RPi 4.4.1 image remains only under
  `/var/lib/eblocker-vm/images/rpi/`). The 4.5.0 VM build guard is derived
  dynamically from `eblocker-parent/pom.xml` (`^4\.5\.0\.[0-9]{14}$`); the
  final image build used a temporary external copy of
  `tools/vm/build-vm-image.sh` with harness-only fixes for observed SSH
  timeout and pre-finalization QUIC listener-verification races (patch in
  `/var/lib/eblocker-vm/evidence/4.5.0/vm-image-final/build/vm-build-script-4.5.0-temp.patch`,
  repo unchanged; follow-ups in `docs/VM_IMAGE.md`). On the fresh image
  `eblocker-quic-proxy` starts before SSL/CA creation with 10 automatic
  restarts (0 failed units) until SSL is enabled/restarted, then starts
  cleanly after reboot with persisted CA.
* **Included fixes/features (4.5.0 and retained 4.4.1/4.4.0/4.3.x base):**
  QUIC/HTTP3-MITM (`b7e6ecc8`, `1fba05fe`, merged in `a8bac85d`),
  MAC-based IPv6 firewall rules and Squid `macssl` 3132 (`fd18cf17`,
  `1407052f`), recursive ZIP archive inspection (`a41e6f35`), optional
  VirusTotal hash lookup (`bb852b7d`), Twitch native/legacy stream crash fix
  (`9717bce8`), version bump and dynamic VM build guard `b5d5737a`,
  Splash/Release-Notes/CHANGELOG 4.5.0 (`4ada9145`). Retained from 4.4.1:
  Twitch-auth KPSDK exemption (`b16b1265`, `d798f6e6`), repeated TLS-reset
  evidence in AutoTrustApp (`698eb83e`), tracking-link/EICAR/ForwardDecision
  PASS fixes (`4d0b92d9`), version bump `7cb8e02f`, Splash/Release-Notes
  4.4.1 (`3082f6fd`). Also included from 4.4.0: network-wide HTTPS content/header
  blocker (`c79140f6`, `766e5605`, `213defe8`, `0137b661`), experimental
  YouTube/Twitch and same-domain media ad blocking (`4fb8f8e1`, `921c0ea1`),
  HTTPS download/content protection (`d5623f90`), version bump `3320436c`,
  Splash/Release-Notes 4.4.0 (`312f40e8`); from 4.3.2: automatic device
  names from DHCP host names (`cfe6c863`, `ddfdb37d`) with
  `network-tools` `2.4.5`; from 4.3.1: CoreDNS 0.9-7 NXDOMAIN for
  `use-application-dns.net` and 26 curated DoH/DoT provider domains,
  IPv4/IPv6 client port-853 firewall blocking in FORWARD/INPUT with OUTPUT
  untouched, dashboard DNS firewall diagnosis and DNS status bypass hint
  (`140eb68a`), hostname-based DoT/DoH servers with CoreDNS bootstrap
  resolver (`b0288a1e`), Splash/Release-Notes 4.3.1 (`bd691171`), release
  version bump `a2802672`; and from 4.3.0: upstream TLS/HTTP2 forwarder
  (PR #522), CoreDNS 0.9-6 DNSSEC/Unbound/DoT/DoH and secure DNS modes
  (PR #493), invalid secure-DNS config HTTP 400, `unbound-resolvconf`
  mask/RESOLVCONF fix, modern network filter engine (PR #517),
  cosmetic/scriptlet engine (PR #518), Pi-hole/AdGuard domain rule parity
  (PR #521), 4.3.0 Splash/Release-Notes (`48bea974`), VM image finalization
  fallback disabling/verifying `unbound-resolvconf.service`,
  ICAP/TLS-forwarder event-loop isolation (`f5c4064d`), UI style/pending/
  dialog/filter fixes incl. `ERR_ICAP_FAILURE` template (`6ca10243`), and
  blocker mutation timeout 180 s (`62e3e439`).
* **Proxmox VM 106:** `eblocker-vm` on `intern1`, `10.0.17.90/24`, gw
  `10.0.17.254`; HTTPS/SSL enabled; APT `https://10.0.17.138/eblocker`;
  automatic updates 02:30–04:30; GitHub release sync cron every 15 minutes
  on the APT host (local list refresh cron removed); APT serves the signed
  multiarch `binary-amd64`/`binary-arm64` indexes. VM 106 was updated and
  verified separately for 4.5.0 (**55/55**, 5-package update, auto-reboot
  24.0 s, explicit reboot 26.5 s, 0 failed units, `eblocker-quic-proxy`
  active with `NRestarts=0`, Squid 3130+3132, IPv4 UDP/443→3140 and IPv6
  MAC rules/INPUT-3132 with no FORWARD UDP/443 rejects, QUIC 14/14, ZIP
  9/9, Twitch 4/4, optional VirusTotal 7/7 with temporary key never logged,
  4.4.1 regression 4/4 + 5/5, filter smoke 52/52, domain 10/10, Backup v7,
  APT, UI/E2E 20/1/0, nav 42/42, cleanup OFF/false/OFF and 15 devices/17
  users; evidence `/var/lib/eblocker-vm/evidence/4.5.0/vm106-final/REPORT.md`),
  not by the fresh-overlay VM-image task. The previous 4.4.1 run passed
  60/60 (`/var/lib/eblocker-vm/evidence/4.4.1/vm106-final/REPORT.md`) and
  the 4.4.0 run 55/55
  (`/var/lib/eblocker-vm/evidence/4.4.0/vm106-final/REPORT.md`). Its
  separate history is in `docs/PROXMOX_VM_106_REPORT.md` and the evidence
  tree.

## Reproducing

```sh
# 1) build app packages (installs subprojects dependencies + root reactor,
#    including eblocker-icapserver 4.5.1; publishes to local APT by default)
workflows/eblocker/build-eblocker-packages.sh

# 2) build lists package (manual/local; the GitHub workflow does this daily)
workflows/lists/build-eblocker-lists-deb.sh /tmp/eblocker-release-assets

# 3) build native external packages (coredns/network-tools/squid; Debian 12)
EBLOCKER_EXTERNAL_PACKAGES="coredns network-tools squid" \
  EBLOCKER_DEB_OUTPUT_DIR=/tmp/eblocker-release-assets \
  workflows/eblocker/build-external-packages.sh

# 4) GitHub: push a tag or dispatch the release workflow (see docs/GITHUB_ACTIONS.md)
# 5) APT server: sync latest GitHub release and install 15-minute cron
sudo EBLOCKER_GITHUB_REPO=shedowe19/eblocker tools/apt-server/install-github-sync-cron.sh

# 6) build the VM image (requires root, KVM, running eblocker-apt-server)
#    note: build-vm-image.sh derives its version guard from the project
#    version (^4\.5\.1\.[0-9]{14}$); the final 4.5.0 image build used a
#    temporary external copy with harness fixes for SSH timeout and the
#    pre-finalization QUIC listener check before CA initialization (see
#    docs/VM_IMAGE.md; repo script unchanged)
EBLOCKER_EXPECTED_VERSION=4.5.0.20261222192856 TMPDIR=/var/lib/eblocker-vm/tmp \
  EBLOCKER_BUILD_SERIAL_COPY=/var/lib/eblocker-vm/evidence/vm-image-build-serial.log \
  tools/vm/build-vm-image.sh

# 7) build the Raspberry Pi ARM64 image (requires root, qemu-aarch64 binfmt,
#    arm64-native packages and the multiarch APT index; see docs/RASPBERRY_PI_IMAGE.md)
sudo tools/rpi/build-rpi-image.sh --check
sudo EBLOCKER_EXPECTED_VERSION=4.5.0.20261222192856 \
  EBLOCKER_RPI_EVIDENCE_DIR=/var/lib/eblocker-vm/evidence/4.5.0/rpi-image-final/rpi \
  tools/rpi/build-rpi-image.sh

# 8) Proxmox deployment/test scripts
workflows/proxmox/provision-vm.sh
tests/proxmox-vm-106/ui-nav2.mjs
```

No credentials, tokens, private keys or production secrets are included in
this repository. The repository remote is `origin`
(`https://github.com/shedowe19/eblocker.git`).
