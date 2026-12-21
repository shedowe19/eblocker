# eBlocker VM Latest Build Verification (`4.2.0.20261221103325`)

Date: 2026-12-21. This document summarizes release `v4.2.0` / final app build
`4.2.0.20261221103325` (Splash-/Release-Notes update `b1508685`), the changes
since `4.1.2.20261221033032`, the rebuilt VM/RPi images, the fresh-overlay
verification of the prior build `4.2.0.20261221091835` (**PASS**, evidence
kept for that build), the Pi 4 update `091835 -> 103325` (**23/23 PASS**,
including Splash/Release-Notes DE/EN), and the CI/APT release state.

## Build and artifacts

| Item | Value |
| --- | --- |
| Main/backend/UI packages | `4.2.0.20261221103325` (icapserver, ui, baseconfig, certificate-validator, `all`); UI includes Splash-/Release-Notes update `b1508685` |
| Lists package | `eblocker-lists 3.1.0~daily+20261221033125` (`all`) |
| External packages | `eblocker-squid 7.2-2` (amd64+arm64), `eblocker-squid-common 7.2-2` (`all`), `eblocker-coredns 0.9-4` (amd64+arm64), `eblocker-network-tools 2.4.4` (amd64+arm64) — 12 `.deb` release assets (6 `all` + 6 native) |
| Git tag / release | `v4.2.0` on source commit `0c852d6f`; GitHub release `v4.2.0` (latest) assets replaced with 12 `.deb` files for final app build `4.2.0.20261221103325` + `SHA256SUMS` |
| GitHub runs | `Verify` `50755170994` (`4a39bf9b`) green; `50768383300` (`0c852d6f`) green; `50773706677` (`b27e250b`) green; `50781302841` (`b1508685`) green |
| APT repository | Signed multiarch repository `https://10.0.17.138/eblocker`: `binary-amd64` and `binary-arm64` with 9 packages each (`Architectures: amd64 arm64`), synchronized from release `v4.2.0` with app version `4.2.0.20261221103325`; Pi 4 UI updater installed the 4 app packages via HTTPS APT (errors log 0 bytes) |
| VM image (qcow2) | `eblocker-vm-4.2.0.20261221103325-amd64.qcow2`, 1,334,312,960 B (1.24 GiB), SHA-256 `f086640fd227ca3926b43a8323d5c5556f08a0119db42d075d5ec38bfaf1e1b5` |
| VM image (VDI) | `eblocker-vm-4.2.0.20261221103325-amd64.vdi`, 3,128,988,160 B (2.91 GiB), SHA-256 `7487aa9d891147805b44949196b8752fee809d1226b4eea9d582d3a15529dd1e` |
| VM image (VMDK) | `eblocker-vm-4.2.0.20261221103325-amd64.vmdk`, 1,301,050,880 B (1.21 GiB), SHA-256 `d8c13c84d402e6f8e7fde719e0ec3756055e16c5ef4802b004d38f981cf169f1` |
| Related RPi image (same build) | `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz`, 1,047,816,224 B (999.3 MiB), SHA-256 `bc76e37136e9e461ecf025411dc476539e18e9aba4d24a3f7eac6e855e027d67` (Root-SSH/USB-Ethernet; see [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md)) |

Artifact checks: `sha256sum -c SHA256SUMS` and `qemu-img check` pass for all
three VM formats; 9 GiB virtual disk, standalone images with no backing file.
Artifacts are in `/var/lib/eblocker-vm/images/`; `artifacts/README.md` and
`artifacts/SHA256SUMS` list the four current images (VM qcow2/VDI/VMDK + RPi).
The previous `4.2.0.20261221091835` and `4.1.2` VM/RPi images were removed;
only the base image (+ build helper), the latest 103325 build, `SHA256SUMS`
and `rpi/` are kept in `/var/lib/eblocker-vm/images/`. The chat context folder
holds copies of the 103325 qcow2 and RPi image plus a matching 2-line
`SHA256SUMS` (`sha256sum -c` OK). The Tryout VM was switched to `103325`.

Verification evidence:

- Fresh overlay (PASS, for build **`4.2.0.20261221091835`**):
  `/var/lib/eblocker-vm/evidence/new-build-4.2.0.20261221091835/fresh-overlay/REPORT.md`
- Pi 4 update `4.2.0.20261221091835 -> 4.2.0.20261221103325` (23/23 PASS):
  `/var/lib/eblocker-vm/evidence/pi4-4.2.0.20261221103325/REPORT.md`
- RPi 103325 image build/chroot/SSH-login verification:
  `/var/lib/eblocker-vm/evidence/pi-rpi-4.2.0.20261221103325/`
- Historical Pi 4 update `4.1.2.20261221075437 -> 4.2.0.20261221091835`
  (20/20 + Long-CN live):
  `/var/lib/eblocker-vm/evidence/pi4-4.2.0.20261221091835/REPORT.md`
- Historical Pi 4 hardware boot `4.1.2.20261221033032` (47/47):
  `/var/lib/eblocker-vm/evidence/pi4-4.1.2.20261221033032/REPORT.md`

## Changes included since `4.1.2.20261221033032`

* **Splash-/Release-Notes update to eBlockerOS 4.2.0 (commit `b1508685`):**
  Settings splash card/toolbar/menu/intro/highlights (DE/EN) and controlbar
  message-center release-notes content/URLs updated to eBlockerOS 4.2.0 with
  link `https://github.com/shedowe19/eblocker/releases/tag/v4.2.0`; UI tests
  updated; app packages rebuilt as `4.2.0.20261221103325`; GitHub release
  `v4.2.0` assets and multiarch APT repository replaced/synchronized; `Verify`
  run `50781302841` green.
* **Release version 4.2.0 (commit `8df49b4f`):** reactor/module POMs, UI
  `package.json`/`package-lock.json` and the `eblocker-lists` dependency on
  `eblocker-icapserver` moved to `4.2.0`; CHANGELOG and current-version docs
  updated. `eblocker-crypto` remains independent at local version `2.9.8`;
  native packages remain `eblocker-coredns 0.9-4`, `eblocker-network-tools
  2.4.4`, `eblocker-squid`/`-common 7.2-2`; `eblocker-lists` remains `3.1.0`.
* **Updater conffile fix (commit `4a39bf9b`):**
  `install-eblocker-updates.sh` runs `apt-get -y dist-upgrade` with
  `-o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold`,
  preventing aborts at dpkg conffile prompts such as `initramfs.conf`;
  regression test `tests/updater/test-install-eblocker-updates.sh`.
* **Long-hostname HTTPS certificate fix (commit `0c852d6f`):**
  `PKI.getSubjectDN` caps the subject commonName at the RFC 5280
  `ub-common-name` limit of 64 characters (surrogate-pair-safe), while SAN
  keeps the full hostname. `eblocker-crypto` stays `2.9.8`; regression tests
  in `PKITest` and `GeneratingKeyManagerTest` cover 110-character CN/SAN and
  long-SNI certificates. The packaged `eblocker-crypto-2.9.8.jar` matches the
  patched local jar.
* **Image build fixes (commit `b27e250b`):** RPi build disables
  `update-initramfs` via `update_initramfs=no` during qemu-user chroot package
  work and restores/verifies `update_initramfs=yes` with empty `conf.d` before
  finalization; VM finalization stops `icapserver`/`certvalidator` and waits
  until inactive before deleting keystore/JWT secrets, preventing recreation
  of `jwt-signing.key`.
* **4.2.0 packages and release:** final app packages built as
  `4.2.0.20261221103325` (previous `4.2.0.20261221091835` superseded), GitHub
  release `v4.2.0` assets replaced with 12 `.deb` files for this build +
  `SHA256SUMS`, and the signed multiarch APT repository synchronized.
* Includes the earlier 4.2.0 modernization/hardening work: Jetty 12, Vue 3 +
  Vite UI, local FAMLFT license, authenticated backups v6/v7, PRs #495–#516
  (including #501 disabled-device isolation, #510 packaging filter-cache
  invalidation, #512 certvalidator CRL bounds, #513 PNA/blocked counters,
  #516 blocked-subresource `307 about:blank`) and issue fixes/tests #399,
  #405, #410, #411, #414, #445, #104, #393.

## Fresh overlay verification (PASS, build `4.2.0.20261221091835`)

Evidence: `/var/lib/eblocker-vm/evidence/new-build-4.2.0.20261221091835/fresh-overlay/REPORT.md`
(disposable overlay `ui-420-20261221`, 4096 MiB RAM, 2 vCPU, base image
read-only, overlay/VM stopped and removed afterwards; base image hash
unchanged; no secrets in evidence). Result: **PASS** for build
`4.2.0.20261221091835`.

**Scope note:** build `4.2.0.20261221103325` changes only the
Splash-/Release-Notes locales and tests (UI package) compared to `091835`.
It was verified on the Pi 4 update (`23/23`, including DE/EN Splash/
Release-Notes, navigation 38/38, E2E 20/1/0, Backup v7, USB/SSL/SSH/timer)
and by UI tests (`npm test` 36 files / 483 tests, `typecheck:vue`, Verify run
`50781302841`); the new VM image `103325` was built and passes `qemu-img
check`, but was **not** re-run through a complete fresh-overlay test.

| Area | Result (build `4.2.0.20261221091835`) |
| --- | --- |
| First boot / packages / runtime | **21/21** first-boot checks pre-reboot and **20/20** post-reboot; app packages `4.2.0.20261221091835` (4), `eblocker-lists 3.1.0~daily+20261221033125`, CoreDNS `0.9-4`, Squid `7.2-2`, network-tools `2.4.4`, 402 installed packages; first-boot keystore unit `active/exited` pre (`ExecMainStatus=0`) and `inactive/dead` post (`ConditionResult=no`); systemd `running`, **0 failed units**; Java `-Xmx1920m` + `FORK` + `ExitOnOutOfMemoryError`; no `peterlowe.txt`; `ipset malware` **22,748** entries; Redis `lists-version=20261221033125`, subscribers **1/1/1**; no OOM/restarts (`NRestarts=0`, `ExecMainStatus=0`); root locked, no sshd/cloud-init/build user; 0 failed-to-load/missing-filter/malware/updates-failed/backup/OOM log errors; updater flags present and `eblocker-crypto-2.9.8.jar` (71,664 B, SHA-256 `be98ee59…8a59b`) present |
| E2E / navigation / UI | E2E **21 pass / 0 fail / 0 skip** pre- and post-reboot (temporary token epoch cycle `0→1→2`); navigation **38/38** routes pre/post; blocked pages **12/12** pre/post; functional pages **6/6**; license/update EN+DE PASS (`projectVersion=4.2.0`, lists version `2026-12-21-03-31-25`, `No updates available`, API `updatesAvailable=false`, `updateablePackages=[]`); SafeRichText/HTML EN+DE PASS; Controlbar Pause/Resume PASS; new-feature UI #410/#411/#414/#445 PASS |
| New features | **#399** CoreDNS HTTPS/SVCB `NOERROR`, 0 answers, no `alpn=h3`; **#410** system-parameters API/UI; **#411** device sort/aria-sort persistence; **#414** DNS resolver test reachable/timeout/HTTP 400; **#445** duplicate custom filter-list names `409`; **#516** blocked subresources **10/10** (`307 about:blank` etc.); **#513** PNA header present (`OPTIONS` returns `405 Allow: GET`) |
| Network / filters | Guest loopback `10.0.2.50/32` + Squid proxy `8080`: M1 **4/4**, D1 **24/24**, Pattern **14/14**, #516 **10/10** pre/post; PnP DNS **7/7**; Pause/Unpause **13/13** (6 s re-engage wait); 0 host routes via `10.0.17.90` |
| Backup / APT / TLS | Backup v7 export/download/upload/verify pre and post PASS (no restore; `.eblcfg` temp cleanup `2→0`); guest `apt-get update` OK, all 9 packages `Installed == Candidate`, dist-upgrade simulation empty, `squid -k parse` OK; host Local-CA and ZeroSSL (`--resolve` + public) HTTP 200 / `verify=0` |
| Real reboot / persistence | Boot ID `0edf6d60…` → `3b0bb3b0…`; QGA ready **15.27 s**, HTTP 200 **31.05 s**, HTTPS 200 **138.77 s**, systemd/core ready **139.07 s**; packages, lists, CoreDNS template, patterns, ipset 22,748, Redis/PubSub, keys/SSL, update status, UI/E2E/navigation/blocked checks persisted; 0 failed units/OOM/NRestarts; host work dir/overlay removed |

Notes/limits from that report: BPjM logs one benign INFO line (0 warnings/
errors); E2E 21/21 required the in-memory epoch cycle; the 60 s update-check
rate limit was respected; the OpenPhish probe uses the currently resolving
`varkumo-beldari-cu20.pages.dev/`; PnP HTTP/HTTPS was checked representatively
at DNS/Corefile level (DNS 7/7), while Pause traffic was fully checked via
proxy; Pause re-engage wait is 6 s; `OPTIONS /filter/badge/...` returns `405
Allow: GET`; reboot timings were measured on a shared host. **Not covered:**
real LAN/TAP/bridge client routing, UPnP/router, Mobile/VPN/Tor egress, cloud
registration, destructive update installation, backup restore, password
reset/factory reset/lifecycle, and ARM64/RPi execution (fresh overlay is amd64
only).

## Pi 4 hardware update verification (`103325`, 23/23 PASS)

Device: Raspberry Pi 4 Model B Rev. 1.4, `root@192.168.50.131`, hostname
`eblocker`. Evidence:
`/var/lib/eblocker-vm/evidence/pi4-4.2.0.20261221103325/REPORT.md`.

| Area | Result |
| --- | --- |
| Update path | `4.2.0.20261221091835` → **`4.2.0.20261221103325`** (4 app packages: baseconfig, certificate-validator, icapserver, ui) via the eBlocker UI updater; automatic reboot; errors log 0 bytes; apt history shows only the 4 app upgrades; downtime 139.83 s; boot ID changed; kernel `6.12.119+rpt-rpi-v8`, lists `3.1.0~daily+20261221033125`, CoreDNS `0.9-4`, Squid `7.2-2`, network-tools `2.4.4`, OpenSSH `1:9.2p1-2+deb12u10` unchanged |
| Verification | **23/23 checks PASS**: packages (`4.2.0.20261221103325`), updater fix, status/APT, systemd/Dienste, logs, USB Ethernet (`eth0` r8152 `192.168.50.131/24`, `eth1` bcmgenet down), SSH/timer/iptables, SSL/HTTPS, CoreDNS/filters, UI update/license EN/DE, **Splash/Release-Notes**, Message-Center, navigation **38/38**, E2E **20 pass / 1 skip / 0 fail**, Backup v7, Splash flag baseline, Cleanup |
| Splash/Release-Notes DE/EN | **PASS** — auto-splash with `showSplashScreen=true` and menu reopen; title `eBlockerOS Release 4.2.0` (DE toolbar `Neues eBlockerOS Release 4.2.0`), menu labels `Neu in eBlockerOS 4.2.0` / `New in eBlockerOS 4.2.0`; 4.2.0 intro/highlights; 3 `strong` tags rendered as formatting (no raw HTML); release-notes link exactly `https://github.com/shedowe19/eblocker/releases/tag/v4.2.0` (`target=_blank`, `rel="noopener noreferrer"`); 0 old `4.1`/`release-notes-4-1` hits on splash, menu or main page; screenshots `ui/screenshots/splash-{de,en}.png`, `splash-{de,en}-reopen.png`, `menu-label-{de,en}.png` |
| Message-Center | **PASS** — Message-Center DE/EN shows the system-event notice; no old `Release 4.1`/`release-notes-4-1` texts or links; `VersionInfo=4.2.0`; updated Shared release-notes strings (`Neu in eBlockerOS 4.2.0…`, `New in eBlockerOS 4.2.0…`, GitHub v4.2.0) present in all 5 UI bundles, 0 old 4.1 hits (`after/ui-bundle-release-strings.txt`); no active Release-Notes MessageContainer 42/43 (patch provider creates none because VersionInfo is already 4.2.0) |
| Deviations | Transient Squid boot race after the automatic reboot (`ssl_crt_validator helpers are crashing too rapidly`), recovered by systemd restart; final state `active (running)`, `NRestarts=0`, `ExecMainStatus=0`, `squid -k parse` OK; `showSplashScreen` default `true` after update and restored to baseline `false`; temporary test device removed and baseline restored |

### Historical Pi 4 updates

- Update from `4.1.2.20261221075437` to `4.2.0.20261221091835`:
  **20/20 checks PASS** including the live long-CN HTTPS test (dynamic SNI
  listener `127.0.0.1:3004`: before `commonName length 110` error, after
  handshake OK, CN 64, full SAN; static `3443` stable), E2E 20/1/0,
  navigation 38/38, USB `eth0` r8152, SSL/Root-SSH active (evidence
  `/var/lib/eblocker-vm/evidence/pi4-4.2.0.20261221091835/REPORT.md`).
- Earlier hardware boot with the `4.1.2.20261221033032` image: **47/47**
  checks PASS (evidence
  `/var/lib/eblocker-vm/evidence/pi4-4.1.2.20261221033032/REPORT.md`).

The **4.2.0.20261221103325 RPi image** itself was built in Root-SSH mode
(USB-Ethernet `eth0`, base Raspberry Pi OS unchanged) and verified via
build/in-chroot/offline checks plus the build SSH login test; **no hardware
boot of the new 103325 image file** was performed yet. Pi 4 hardware was
booted with the earlier `4.1.2.20261221033032` image and subsequently updated
through `091835` to `103325`; see [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md)
and `/var/lib/eblocker-vm/evidence/pi-rpi-4.2.0.20261221103325/`.

## VM 106 status

Proxmox VM 106 (`eblocker-vm`, `10.0.17.90`) was **not** updated to 4.2.0 in
this final batch; it last ran `4.1.2.20261221075437`. Historical VM 106
verification for build `4.1.2.20261221033032` passed 78/78 checks (evidence
`/var/lib/eblocker-vm/evidence/new-build-4.1.2.20261221033032/vm106/REPORT.md`);
it is not a 4.2.0 verification result.

## Automated tests, CI and release

* GitHub `Verify` runs are green for the release chain: `50755170994`
  (`4a39bf9b`), `50768383300` (`0c852d6f`), `50773706677` (`b27e250b`) and
  `50781302841` (`b1508685`).
* GitHub release `v4.2.0` (latest) carries 12 `.deb` assets for final app
  build `4.2.0.20261221103325` + `SHA256SUMS`; the annotated tag `v4.2.0`
  resolves to source commit `0c852d6f`.
* Signed APT repository `/var/lib/eblocker-apt/repo` publishes
  `binary-amd64` and `binary-arm64` indexes with 9 packages each (`amd64
  arm64`, app version `4.2.0.20261221103325`); `/var/lib/eblocker-vm/debs`
  holds the 12 matching `.deb` files and `SHA256SUMS` (all hashes match the
  release assets).
* Local 4.2.0 verification baselines: backend **2579 tests**, certificate
  validator **81 tests**, UI **483 tests** in 36 files, `eblocker-crypto`
  **56 tests** (including long-CN and >20 MB JSON crypto tests) and Playwright
  E2E **21 tests**; the Splash update passed `npm test` (36 files / 483
  tests), `typecheck:vue` and Verify `50781302841`.
* Final RPi image build for `4.2.0.20261221103325` (Root-SSH mode,
  USB-Ethernet) and its build/chroot/SSH-login verification are documented in
  [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md) and
  `/var/lib/eblocker-vm/evidence/pi-rpi-4.2.0.20261221103325/`.
* The Tryout VM was switched to `4.2.0.20261221103325`.

## Notes and remaining limits

* Fresh-overlay verification of the complete image was performed on build
  `4.2.0.20261221091835` and passed; build `4.2.0.20261221103325` only changes
  Splash-/Release-Notes locales/tests and was verified on Pi 4 (23/23) and by
  UI tests/Verify; the new VM image `103325` was built and `qemu-img
  check`-verified, not re-run through a complete fresh-overlay test. Real
  LAN/TAP/bridge routing, UPnP/router, Mobile/VPN/Tor egress, cloud
  registration, destructive update installation/restore/factory reset and
  ARM64/RPi execution remain out of scope for the fresh-overlay run.
* VM 106 was not updated to 4.2.0; the full 426-check lifecycle suite and the
  isolated bridge/tap network namespace suite were last executed on build
  `4.1.2.20261220014119` and were not re-run in their entirety for this
  incremental build; related unit/integration suites, the fresh-overlay suite
  and the Pi 4 update suites passed.
* Full public HaGeZi Multi PRO + TIF Mini pattern lists require **4 GB RAM**
  (dynamic heap; fresh overlay used 4096 MiB).
* The VM image remains factory-reset with no SSH server, no cloud-init, no
  build user and root locked; the RPi image's optional Root-SSH mode is
  separate (enabled in the 103325 image and verified via the build SSH login
  test; Root-SSH also remained active on the Pi 4 hardware device after its
  updates). The new 103325 RPi image has no hardware boot yet, and its base OS
  remains un-updated (`EBLOCKER_RPI_APT_UPGRADE=none`, 209 available base
  updates/0 eBlocker updates).
* Pi 4 hardware note: one transient Squid boot race after the automatic reboot
  recovered by systemd restart (final `active (running)`, `NRestarts=0`);
  kernel and non-eBlocker packages stayed unchanged across the `091835 ->
  103325` update.
