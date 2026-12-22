# eBlocker Monorepo

Date: 2026-12-19. This repository consolidates the eBlocker main project and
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
  root reactor (including `eblocker-icapserver:4.4.0` for the lists builder)
  and builds/publishes the four app packages.
* `subprojects/eblocker-lists` builds against `eblocker-icapserver:4.4.0` from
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

* **Release:** `v4.3.2` published on GitHub (tag `v4.3.2` on `013685ea`;
  12 `.deb` assets + `SHA256SUMS`); final app build `4.3.2.20261222033311`
  for baseconfig, certificate-validator, icapserver, ui; `eblocker-lists
  3.1.0~daily+20261222033336`; `eblocker-coredns 0.9-7` (amd64+arm64);
  `eblocker-network-tools 2.4.5` (amd64+arm64);
  `eblocker-squid`/`eblocker-squid-common 7.2-2`. GitHub Actions Verify run
  `50965371365` built and tested green including 12/12 C parser tests, but
  artifact/test-report upload failed with `Artifact storage quota has been
  hit`; Release-packages run `50965373777` hit the same quota at upload and
  skipped Publish, so the release was built and published locally (as for
  4.3.1). Signed multiarch APT repository synchronized (`binary-amd64` +
  `binary-arm64`, 9 packages each, app version `4.3.2.20261222033311`;
  `gpgv` key `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA + ZeroSSL
  verified).
* **Project version:** `4.4.0` (application POMs, `eblocker-ui/package.json`/
  `package-lock.json` and `eblocker-lists` dependency on
  `eblocker-icapserver:4.4.0`); latest published release is `4.3.2`.
* **Packages (final build `4.3.2.20261222033311`):** app packages
  `eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver`, `eblocker-ui` `4.3.2.20261222033311` (`all`;
  `eblocker-ui` includes the Splash-/Release-Notes 4.3.2 strings/links for
  automatic device names from DHCP host names, network-tools 2.4.5 and the
  v4.3.2 release link; `eblocker-baseconfig` includes the self-contained
  `ERR_ICAP_FAILURE` template; `eblocker-icapserver` includes automatic
  device names from DHCP host names with `HostnameSanitizer`/`NamingService`/
  `PendingDeviceNames`/`DeviceNameUtils`, `Device.nameSource` persistence and
  backup/restore, plus IPv4/IPv6 client port-853 firewall rejection,
  hostname-based DoT/DoH server validation, ICAP/TLS forwarder event-loop
  isolation with dedicated `icap-transaction-*` threads, 12 s body
  timeout/`maxBodyBytes` and streaming fallback); `eblocker-lists
  3.1.0~daily+20261222033336` (`all`); `eblocker-coredns 0.9-7`
  (amd64/arm64, pulling `unbound`/`unbound-anchor 1.17.1-2+deb12u4` and
  `dns-root-data 2024071801~deb12u1`, with NXDOMAIN for
  `use-application-dns.net` and 26 curated DoH/DoT provider domains plus
  CoreDNS bootstrap for hostname upstreams), `eblocker-network-tools 2.4.5`
  (amd64/arm64, `arp_read` publishes DHCP option 12 host names),
  `eblocker-squid 7.2-2` (amd64/arm64), `eblocker-squid-common 7.2-2`
  (`all`). `eblocker-crypto` remains local `2.9.8` (JSON crypto cache fix
  and long-CN CN≤64/SAN-full fix; 4.3.2 build artifact SHA-256
  `9bb9867f8c7c1de882b8c3733ec3d3e7b614b580c6a05a810c1bc237357a9ef6`,
  matching the 4.3.2 `eblocker-icapserver` package); updater conffile fix
  in `eblocker-icapserver`; static Go `eblocker-tls-forwarder`
  dispatcher/binaries and unit in `eblocker-icapserver`. `eblocker-coredns
  0.9-7` postinst masks `unbound-resolvconf.service` and writes
  `RESOLVCONF=false` in `/etc/default/unbound`; invalid Secure-DNS configs
  return HTTP 400 and leave the config unchanged.
* **Images:** final VM
  `eblocker-vm-4.3.2.20261222033311-amd64.{qcow2,vdi,vmdk}` (9 GiB virtual
  disk; qcow2 `66973b77…55ac` 1,345,847,296 B; VDI `4ada3774…0fd9`
  3,144,716,800 B; VMDK `05634669…b52b` 1,312,660,992 B; checksums in
  `/var/lib/eblocker-vm/images/SHA256SUMS` and `artifacts/SHA256SUMS`).
  Fresh-overlay verification **PASS** on final build
  `4.3.2.20261222033311`: 21/21 first boot, 20/20 post-reboot, **0 failed
  units**, 0 OOM, `unbound-resolvconf` masked/inactive (`RESOLVCONF=false`),
  services incl. Unbound, TLS-forwarder and arpread/arpwrite, lists
  `20261222033336`, DHCP device names including Pending/Duplicate/Manual
  protection and reboot persistence, CoreDNS 0.9-7 canary/provider NXDOMAIN
  + port-853 rules, hostname DoT/DoH with bootstrap Corefile and live
  DNSSEC/DoT/DoH, UI/API smoke (41/41 routes, 6/6 functional pre/post),
  Splash/Message-Center 4.3.2 EN/DE, dashboard DNS diagnosis + DNS status
  hint, `ERR_ICAP_FAILURE` template, ICAP OPTIONS **300/300** pre/post
  (3 passes, 32 dedicated `icap-transaction-*` threads, 0 event-loop TLS
  stacks), invalid Secure-DNS configs HTTP 400 (12/12), TLS-forwarder live
  200/400, filter smoke 15/15 pre/post, Backup v7, real reboot with
  persistence; evidence
  `/var/lib/eblocker-vm/evidence/4.3.2/vm-image-final/REPORT.md`. The
  superseded VM build `4.3.1.20261221225203` (`qcow2`/`vdi`/`vmdk` + context
  copy) was removed (earlier 4.3.0 builds `4.3.0.20261221195124`,
  `4.3.0.20261221173231` and `4.3.0.20261221161218` had been removed
  previously); the old `4.2.0.20261221103325` VM artifacts and context qcow2
  copy are retained (not deleted). RPi artifacts are maintained separately:
  current `eblocker-rpi-4.3.2.20261222033311-arm64.img.xz` 1,063,147,576 B
  SHA-256 `50b81aa5…6c92`, offline/chroot 204/204 OK, Pi 4 live **62/62**
  (real external DHCP rename of S26 Ultra `9C:83:06:F4:EB:24` from
  `Samsung Electronics Co.,Ltd (No. 2)` to `S26-Ultra-von-Dominik`/
  `nameSource=DHCP`, synthetic DHCP test 5/5, CoreDNS 14/14, Secure DNS
  8/8, filter smoke 16/16, ICAP final series < 20 ms, UI 4.3.2/E2E, Backup
  v7; evidence `/var/lib/eblocker-vm/evidence/4.3.2/rpi-final/REPORT.md`
  and `/var/lib/eblocker-vm/evidence/4.3.2/rpi-image-final/REPORT.md`); the
  4.3.1 and 4.2.0 RPi images were retained and `rpi/SHA256SUMS` has 2 lines
  (4.3.2 + 4.3.1). The context folder holds the final 4.3.2 VM qcow2, the
  retained 4.2.0 VM qcow2, the retained RPi 4.2.0 and RPi 4.3.1 images and
  a matching 4-line `SHA256SUMS` (the RPi 4.3.2 image is only under
  `/var/lib/eblocker-vm/images/rpi/`).
* **Included fixes/features (4.3.2):** automatic device names from DHCP host
  names (`cfe6c863`, `ddfdb37d`) with `network-tools` `2.4.5`, version bump
  `b6d19aed`, Splash/Release-Notes 4.3.2 (`013685ea`). Also included from
  4.3.1: CoreDNS 0.9-7 NXDOMAIN for `use-application-dns.net` and 26 curated
  DoH/DoT provider domains, IPv4/IPv6 client port-853 firewall blocking in
  FORWARD/INPUT with OUTPUT untouched, dashboard DNS firewall diagnosis and
  DNS status bypass hint (`140eb68a`), hostname-based DoT/DoH servers with
  CoreDNS bootstrap resolver (`b0288a1e`), Splash/Release-Notes 4.3.1
  (`bd691171`), release version bump `a2802672`; and from 4.3.0: upstream
  TLS/HTTP2 forwarder (PR #522), CoreDNS 0.9-6 DNSSEC/Unbound/DoT/DoH and
  secure DNS modes (PR #493), invalid secure-DNS config HTTP 400,
  `unbound-resolvconf` mask/RESOLVCONF fix, modern network filter engine
  (PR #517), cosmetic/scriptlet engine (PR #518), Pi-hole/AdGuard domain
  rule parity (PR #521), 4.3.0 Splash/Release-Notes (`48bea974`), VM image
  finalization fallback disabling/verifying `unbound-resolvconf.service`,
  ICAP/TLS-forwarder event-loop isolation (`f5c4064d`), UI style/pending/
  dialog/filter fixes incl. `ERR_ICAP_FAILURE` template (`6ca10243`), and
  blocker mutation timeout 180 s (`62e3e439`).
* **Proxmox VM 106:** `eblocker-vm` on `intern1`, `10.0.17.90/24`, gw
  `10.0.17.254`; HTTPS/SSL enabled; APT `https://10.0.17.138/eblocker`;
  automatic updates 02:30–04:30; GitHub release sync cron every 15 minutes
  on the APT host (local list refresh cron removed); APT serves the signed
  multiarch `binary-amd64`/`binary-arm64` indexes. VM 106 was updated and
  verified separately for 4.3.2 (**50/50** including C-side `arp_read`
  synthetic DHCP test, Java Pending/Rename/Manual protection and reboot
  persistence; evidence
  `/var/lib/eblocker-vm/evidence/4.3.2/vm106-final/REPORT.md`), not by the
  fresh-overlay VM-image task; its separate history is in
  `docs/PROXMOX_VM_106_REPORT.md` and the evidence tree.

## Reproducing

```sh
# 1) build app packages (installs subprojects dependencies + root reactor,
#    including eblocker-icapserver 4.4.0; publishes to local APT by default)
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
EBLOCKER_EXPECTED_VERSION=4.3.2.20261222033311 TMPDIR=/var/lib/eblocker-vm/tmp \
  EBLOCKER_BUILD_SERIAL_COPY=/var/lib/eblocker-vm/evidence/vm-image-build-serial.log \
  tools/vm/build-vm-image.sh

# 7) build the Raspberry Pi ARM64 image (requires root, qemu-aarch64 binfmt,
#    arm64-native packages and the multiarch APT index; see docs/RASPBERRY_PI_IMAGE.md)
sudo tools/rpi/build-rpi-image.sh --check
sudo EBLOCKER_EXPECTED_VERSION=4.3.2.20261222033311 \
  EBLOCKER_RPI_EVIDENCE_DIR=/var/lib/eblocker-vm/evidence/4.3.2/rpi-image-final/rpi \
  tools/rpi/build-rpi-image.sh

# 8) Proxmox deployment/test scripts
workflows/proxmox/provision-vm.sh
tests/proxmox-vm-106/ui-nav2.mjs
```

No credentials, tokens, private keys or production secrets are included in
this repository. The repository remote is `origin`
(`https://github.com/shedowe19/eblocker.git`).
