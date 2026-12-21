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
  root reactor (including `eblocker-icapserver:4.3.0` for the lists builder)
  and builds/publishes the four app packages.
* `subprojects/eblocker-lists` builds against `eblocker-icapserver:4.3.0` from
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

* **Release:** `v4.2.0` (GitHub release latest; tag `v4.2.0` on source commit
  `0c852d6f`); release assets replaced with 12 `.deb` files for the final app
  build `4.2.0.20261221103325` (Splash-/Release-Notes update `b1508685`) +
  `SHA256SUMS`. GitHub Actions `Verify` runs `50755170994` (`4a39bf9b`),
  `50768383300` (`0c852d6f`), `50773706677` (`b27e250b`) and `50781302841`
  (`b1508685`) are green. Signed multiarch APT repository synchronized
  (`binary-amd64` + `binary-arm64`, 9 packages each, app version
  `4.2.0.20261221103325`).
* **Project version:** `4.3.0` (application POMs, `eblocker-ui/package.json`/
  `package-lock.json` and `eblocker-lists` dependency on
  `eblocker-icapserver:4.3.0`); the latest built/published release remains
  `4.2.0` below until fresh 4.3.0 packages and images are built.
* **Packages (final build `4.2.0.20261221103325`):** app packages
  `eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver`, `eblocker-ui` `4.2.0.20261221103325` (`all`;
  `eblocker-ui` includes the Splash-/Release-Notes 4.2.0 strings/links);
  `eblocker-lists 3.1.0~daily+20261221033125` (`all`); `eblocker-coredns
  0.9-4` (amd64/arm64), `eblocker-network-tools 2.4.4` (amd64/arm64),
  `eblocker-squid 7.2-2` (amd64/arm64), `eblocker-squid-common 7.2-2`
  (`all`). `eblocker-crypto` remains local `2.9.8` (JSON crypto cache fix and
  long-CN CN≤64/SAN-full fix); updater conffile fix in `eblocker-icapserver`.
* **Images:** final VM
  `eblocker-vm-4.2.0.20261221103325-amd64.{qcow2,vdi,vmdk}` and Raspberry Pi
  `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` (Root-SSH mode,
  USB-Ethernet `eth0`; build/chroot/SSH-login test PASS, no hardware boot of
  the 103325 image itself; evidence directory
  `/var/lib/eblocker-vm/evidence/pi-rpi-4.2.0.20261221103325/`). The
  fresh-overlay **PASS** (21/21 first boot, 20/20 post-reboot, E2E 21/21,
  navigation 38/38, blocked 12/12, real reboot; evidence
  `/var/lib/eblocker-vm/evidence/new-build-4.2.0.20261221091835/fresh-overlay/REPORT.md`)
  applied to build `4.2.0.20261221091835`; build `103325` changes only
  Splash-/Release-Notes locales/tests (UI) and was verified on Pi 4
  (**23/23** checks incl. Splash/Release-Notes DE/EN) plus UI tests/Verify;
  the new VM image `103325` was built and `qemu-img check`-verified, not
  re-run through a complete fresh-overlay test. Checksums (4 lines) are in
  `artifacts/SHA256SUMS`; old `091835` and `4.1.2` VM/RPi images were removed;
  the Tryout VM was switched to `103325`. Pi 4 hardware: earlier boot of
  `4.1.2.20261221033032` passed 47/47, updated from
  `4.1.2.20261221075437` to `4.2.0.20261221091835` (20/20, live long-CN
  HTTPS), then via UI updater `091835 -> 103325` (**23/23**, Splash/Release-
  Notes DE/EN; evidence
  `/var/lib/eblocker-vm/evidence/pi4-4.2.0.20261221103325/REPORT.md`).
* **Included fixes:** version bump `8df49b4f`; updater conffile fix `4a39bf9b`;
  long-CN fix `0c852d6f` (`PKI.getSubjectDN` CN ≤ 64, SAN full); image build
  fixes `b27e250b` (RPi `update_initramfs=no`/restore, VM stop
  `icapserver`/`certvalidator` before secret deletion); Splash-/Release-Notes
  update `b1508685` (eBlockerOS 4.2.0 DE/EN, GitHub release link).
* **Proxmox VM 106:** `eblocker-vm` on `intern1`, `10.0.17.90/24`, gw
  `10.0.17.254`; HTTPS/SSL enabled; APT `https://10.0.17.138/eblocker`;
  automatic updates 02:30–04:30; GitHub release sync cron every 15 minutes
  on the APT host (local list refresh cron removed); APT serves the signed
  multiarch `binary-amd64`/`binary-arm64` indexes. VM 106 was **not** updated
  to 4.2.0 in the final batch; it last ran `4.1.2.20261221075437`.

## Reproducing

```sh
# 1) build app packages (installs subprojects dependencies + root reactor,
#    including eblocker-icapserver 4.3.0; publishes to local APT by default)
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
EBLOCKER_EXPECTED_VERSION=4.2.0.20261221103325 TMPDIR=/var/lib/eblocker-vm/tmp \
  EBLOCKER_BUILD_SERIAL_COPY=/var/lib/eblocker-vm/evidence/vm-image-build-serial.log \
  tools/vm/build-vm-image.sh

# 7) build the Raspberry Pi ARM64 image (requires root, qemu-aarch64 binfmt,
#    arm64-native packages and the multiarch APT index; see docs/RASPBERRY_PI_IMAGE.md)
sudo tools/rpi/build-rpi-image.sh --check
sudo EBLOCKER_EXPECTED_VERSION=4.2.0.20261221103325 \
  EBLOCKER_RPI_EVIDENCE_DIR=/var/lib/eblocker-vm/evidence/pi-rpi-4.2.0.20261221103325 \
  tools/rpi/build-rpi-image.sh

# 8) Proxmox deployment/test scripts
workflows/proxmox/provision-vm.sh
tests/proxmox-vm-106/ui-nav2.mjs
```

No credentials, tokens, private keys or production secrets are included in
this repository. The repository remote is `origin`
(`https://github.com/shedowe19/eblocker.git`).
