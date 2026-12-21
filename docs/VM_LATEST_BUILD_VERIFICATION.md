# eBlocker VM Latest Build Verification (`4.2.0.20261221091835`)

Date: 2026-12-21. This document summarizes release `v4.2.0` / build
`4.2.0.20261221091835`, the changes since `4.1.2.20261221033032`, the rebuilt
distributable VM image, the completed fresh-overlay verification of that image
(**PASS**), the Pi 4 update and long-CN hardware verification, and the CI/APT
release state.

## Build and artifacts

| Item | Value |
| --- | --- |
| Main/backend/UI packages | `4.2.0.20261221091835` (icapserver, ui, baseconfig, certificate-validator, `all`) |
| Lists package | `eblocker-lists 3.1.0~daily+20261221033125` (`all`) |
| External packages | `eblocker-squid 7.2-2` (amd64+arm64), `eblocker-squid-common 7.2-2` (`all`), `eblocker-coredns 0.9-4` (amd64+arm64), `eblocker-network-tools 2.4.4` (amd64+arm64) — 12 `.deb` release assets (6 `all` + 6 native) |
| Git tag / release | `v4.2.0` on source commit `0c852d6f`; GitHub release `v4.2.0` (latest) with 12 `.deb` assets + `SHA256SUMS` |
| GitHub runs | `Verify` `50755170994` (`4a39bf9b`) green; `50768383300` (`0c852d6f`) green; `50773706677` (`b27e250b`) green |
| APT repository | Signed multiarch repository `https://10.0.17.138/eblocker`: `binary-amd64` and `binary-arm64` with 9 packages each (`Architectures: amd64 arm64`), synchronized from release `v4.2.0`; local CA and ZeroSSL (`--resolve` + public) HTTP 200 / `verify=0` |
| VM image (qcow2) | `eblocker-vm-4.2.0.20261221091835-amd64.qcow2`, 1,257,373,696 B (1.17 GiB), SHA-256 `1886b5c1bce9529180529b3ff674067a26cecc9816e1c43fdb4799ef7dbfc68b` |
| VM image (VDI) | `eblocker-vm-4.2.0.20261221091835-amd64.vdi`, 2,933,953,024 B (2.73 GiB), SHA-256 `86b4fe49a4ae503726d65859a6a8d27af4669ea31e7e6e4b50471505ded0c386` |
| VM image (VMDK) | `eblocker-vm-4.2.0.20261221091835-amd64.vmdk`, 1,224,573,952 B (1.14 GiB), SHA-256 `097cc273e2a6b6fab7743071b417257082b8ef811efa04136d9d9f6c1341b06f` |
| Related RPi image (same build) | `eblocker-rpi-4.2.0.20261221091835-arm64.img.xz`, 1,034,918,956 B (987.0 MiB), SHA-256 `ed6025e3c630f44e96f81af695011453f3f89a9266337138d8a69cc14bc1d037` (see [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md)) |

Artifact checks: `sha256sum -c SHA256SUMS` and `qemu-img check` pass for all
three VM formats; 9 GiB virtual disk, standalone images with no backing file.
Artifacts are in `/var/lib/eblocker-vm/images/`; `artifacts/README.md` and
`artifacts/SHA256SUMS` list the four current images (VM qcow2/VDI/VMDK + RPi).
The previous `4.1.2` VM and RPi images (`4.1.2.20261221033032` and earlier)
were removed; only the base image (+ build helper), the latest 4.2.0 build,
`SHA256SUMS` and `rpi/` are kept in `/var/lib/eblocker-vm/images/`. The chat
context folder holds copies of the 4.2.0 qcow2 and RPi image plus a matching
2-line `SHA256SUMS` (`sha256sum -c` OK).

Verification evidence:

- Fresh overlay (PASS):
  `/var/lib/eblocker-vm/evidence/new-build-4.2.0.20261221091835/fresh-overlay/REPORT.md`
- Pi 4 hardware update (20/20 PASS):
  `/var/lib/eblocker-vm/evidence/pi4-4.2.0.20261221091835/REPORT.md`
- RPi 4.2.0 image build/chroot/SSH-login test:
  `/var/lib/eblocker-vm/evidence/pi-rpi-4.2.0.20261221091835/REPORT.md`

## Changes included since `4.1.2.20261221033032`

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
* **4.2.0 packages and release:** app packages built as
  `4.2.0.20261221091835`, release `v4.2.0` published with 12 `.deb` assets
  and `SHA256SUMS`, and the signed multiarch APT repository synchronized.
* Includes the earlier 4.2.0 modernization/hardening work: Jetty 12, Vue 3 +
  Vite UI, local FAMLFT license, authenticated backups v6/v7, PRs #495–#516
  (including #501 disabled-device isolation, #510 packaging filter-cache
  invalidation, #512 certvalidator CRL bounds, #513 PNA/blocked counters,
  #516 blocked-subresource `307 about:blank`) and issue fixes/tests #399,
  #405, #410, #411, #414, #445, #104, #393.

## Fresh overlay verification (PASS)

Evidence: `/var/lib/eblocker-vm/evidence/new-build-4.2.0.20261221091835/fresh-overlay/REPORT.md`
(disposable overlay `ui-420-20261221`, 4096 MiB RAM, 2 vCPU, base image
read-only, overlay/VM stopped and removed afterwards; base image hash
unchanged; no secrets in evidence). Result: **PASS**.

| Area | Result |
| --- | --- |
| First boot / packages / runtime | **21/21** first-boot checks pre-reboot and **20/20** post-reboot; app packages `4.2.0.20261221091835` (4), `eblocker-lists 3.1.0~daily+20261221033125`, CoreDNS `0.9-4`, Squid `7.2-2`, network-tools `2.4.4`, 402 installed packages; first-boot keystore unit `active/exited` pre (`ExecMainStatus=0`) and `inactive/dead` post (`ConditionResult=no`); systemd `running`, **0 failed units**; Java `-Xmx1920m` + `FORK` + `ExitOnOutOfMemoryError`; no `peterlowe.txt`; `ipset malware` **22,748** entries; Redis `lists-version=20261221033125`, subscribers **1/1/1**; no OOM/restarts (`NRestarts=0`, `ExecMainStatus=0`); root locked, no sshd/cloud-init/build user; 0 failed-to-load/missing-filter/malware/updates-failed/backup/OOM log errors; updater flags present and `eblocker-crypto-2.9.8.jar` (71,664 B, SHA-256 `be98ee59…8a59b`) present |
| E2E / navigation / UI | E2E **21 pass / 0 fail / 0 skip** pre- and post-reboot (temporary token epoch cycle `0→1→2`); navigation **38/38** routes pre/post; blocked pages **12/12** pre/post; functional pages **6/6**; license/update EN+DE PASS (`projectVersion=4.2.0`, lists version `2026-12-21-03-31-25`, `No updates available`, API `updatesAvailable=false`, `updateablePackages=[]`); SafeRichText/HTML EN+DE PASS; Controlbar Pause/Resume PASS; new-feature UI #410/#411/#414/#445 PASS |
| New features | **#399** CoreDNS HTTPS/SVCB `NOERROR`, 0 answers, no `alpn=h3`; **#410** system-parameters API/UI; **#411** device sort/aria-sort persistence; **#414** DNS resolver test reachable/timeout/HTTP 400; **#445** duplicate custom filter-list names `409`; **#516** blocked subresources **10/10** (`307 about:blank` etc.); **#513** PNA header present (`OPTIONS` returns `405 Allow: GET`) |
| Network / filters | Guest loopback `10.0.2.50/32` + Squid proxy `8080`: M1 **4/4**, D1 **24/24**, Pattern **14/14**, #516 **10/10** pre/post; PnP DNS **7/7**; Pause/Unpause **13/13** (6 s re-engage wait); 0 host routes via `10.0.17.90` |
| Backup / APT / TLS | Backup v7 export/download/upload/verify pre and post PASS (no restore; `.eblcfg` temp cleanup `2→0`); guest `apt-get update` OK, all 9 packages `Installed == Candidate`, dist-upgrade simulation empty, `squid -k parse` OK; host Local-CA and ZeroSSL (`--resolve` + public) HTTP 200 / `verify=0` |
| Real reboot / persistence | Boot ID `0edf6d60…` → `3b0bb3b0…`; QGA ready **15.27 s**, HTTP 200 **31.05 s**, HTTPS 200 **138.77 s**, systemd/core ready **139.07 s**; packages, lists, CoreDNS template, patterns, ipset 22,748, Redis/PubSub, keys/SSL, update status, UI/E2E/navigation/blocked checks persisted; 0 failed units/OOM/NRestarts; host work dir/overlay removed |

Notes/limits from the report: BPjM logs one benign INFO line (0 warnings/
errors); E2E 21/21 required the in-memory epoch cycle; the 60 s update-check
rate limit was respected; the OpenPhish probe uses the currently resolving
`varkumo-beldari-cu20.pages.dev/`; PnP HTTP/HTTPS was checked representatively
at DNS/Corefile level (DNS 7/7), while Pause traffic was fully checked via
proxy; Pause re-engage wait is 6 s; `OPTIONS /filter/badge/...` returns `405
Allow: GET`; reboot timings were measured on a shared host. **Not covered:**
real LAN/TAP/bridge client routing, UPnP/router, Mobile/VPN/Tor egress, cloud
registration, destructive update installation, backup restore, password
reset/factory reset/lifecycle, and ARM64/RPi execution (fresh overlay is amd64
only; Pi 4 is separate).

## Pi 4 hardware update verification (20/20 PASS)

Device: Raspberry Pi 4 Model B Rev. 1.4, `root@192.168.50.131`, hostname
`eblocker`. Evidence:
`/var/lib/eblocker-vm/evidence/pi4-4.2.0.20261221091835/REPORT.md`.

| Area | Result |
| --- | --- |
| Update path | `4.1.2.20261221075437` → **`4.2.0.20261221091835`** (4 app packages: baseconfig, certificate-validator, icapserver, ui) via the eBlocker UI updater; automatic reboot; errors log 0 bytes; apt history shows only the 4 app upgrades; downtime 141.41 s; boot ID changed; kernel `6.12.119+rpt-rpi-v8`, lists `3.1.0~daily+20261221033125`, CoreDNS `0.9-4`, Squid `7.2-2`, network-tools `2.4.4`, OpenSSH `1:9.2p1-2+deb12u10` unchanged |
| Verification | **20/20 checks PASS**: packages, updater fix (`--force-confdef/--force-confold`, script matches deb), status/APT (`projectVersion=4.2.0`, `updatesAvailable=false`, 0 dist-upgrade), systemd/Dienste (0 failed), logs, USB Ethernet (`eth0` r8152 `192.168.50.131/24`, `eth1` bcmgenet down), SSL/HTTPS active, CoreDNS/filters, UI/license/update EN+DE, navigation **38/38**, E2E **20 pass / 1 skip / 0 fail**, Backup v7, Cleanup |
| Long-CN live test | On dynamic SNI listener `127.0.0.1:3004`: before update handshake failed with `IllegalArgumentException: commonName length 110 exceeds RFC 5280 ub-common-name (64)`; after update handshake OK (`OPENSSL_3004_RC=0`), subject CN **64 characters**, SAN contains the full 110-character hostname (`86aa28aa…c8dd.us-east-1…a2z.com`), 0 new `commonName` exceptions; static `127.0.0.1:3443` listener stayed stable |
| Deviations | Transient Squid boot race after automatic reboot (`ssl_crt_validator helpers are crashing too rapidly`), recovered by systemd restart, final `active (running)`, `NRestarts=0`, `ExecStatus=0`, `squid -k parse` OK; temporary test device removed, baseline restored |

The **4.2.0 RPi image itself** was built in Root-SSH mode and verified via
build/in-chroot/offline checks plus a throwaway qemu-user chroot SSH login test
(correct password accepted, wrong password rejected; no hardware boot of the
new 4.2.0 image yet). The Pi 4 hardware boot above was done with the
`4.1.2.20261221033032` image and then updated to 4.2.0; see
[RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md).

## VM 106 status

Proxmox VM 106 (`eblocker-vm`, `10.0.17.90`) was **not** updated to 4.2.0 in
this final batch; it last ran `4.1.2.20261221075437`. Historical VM 106
verification for build `4.1.2.20261221033032` passed 78/78 checks (evidence
`/var/lib/eblocker-vm/evidence/new-build-4.1.2.20261221033032/vm106/REPORT.md`);
it is not a 4.2.0 verification result.

## Automated tests, CI and release

* GitHub `Verify` runs are green for the release chain: `50755170994`
  (`4a39bf9b`), `50768383300` (`0c852d6f`) and `50773706677` (`b27e250b`).
* GitHub release `v4.2.0` (latest) carries 12 `.deb` assets + `SHA256SUMS`;
  the annotated tag `v4.2.0` resolves to source commit `0c852d6f`.
* Signed APT repository `/var/lib/eblocker-apt/repo` publishes
  `binary-amd64` and `binary-arm64` indexes with 9 packages each (`amd64
  arm64`); `/var/lib/eblocker-vm/debs` holds the 12 matching `.deb` files and
  `SHA256SUMS` (all hashes match the release assets).
* Local 4.2.0 verification baselines: backend **2579 tests**, certificate
  validator **81 tests**, UI **483 tests** in 36 files, `eblocker-crypto`
  **56 tests** (including long-CN and >20 MB JSON crypto tests) and Playwright
  E2E **21 tests**.
* Final RPi image build for `4.2.0.20261221091835` (Root-SSH mode,
  USB-Ethernet) and its chroot/SSH-login verification are documented in
  [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md) and
  `/var/lib/eblocker-vm/evidence/pi-rpi-4.2.0.20261221091835/REPORT.md`.

## Notes and remaining limits

* Fresh-overlay verification covers first boot, post-reboot persistence,
  UI/E2E, new features, proxy-path network/filter checks, backup v7, APT/TLS
  and a real reboot; real LAN/TAP/bridge routing, UPnP/router, Mobile/VPN/Tor
  egress, cloud registration, destructive update installation/restore/factory
  reset and ARM64/RPi execution remain out of scope for that run (Pi 4 update
  is separate).
* VM 106 was not updated to 4.2.0; the full 426-check lifecycle suite and the
  isolated bridge/tap network namespace suite were last executed on build
  `4.1.2.20261220014119` and were not re-run in their entirety for this
  incremental build; related unit/integration suites, the fresh-overlay suite
  and the Pi 4 update suite passed.
* Full public HaGeZi Multi PRO + TIF Mini pattern lists require **4 GB RAM**
  (dynamic heap; fresh overlay used 4096 MiB).
* The VM image remains factory-reset with no SSH server, no cloud-init, no
  build user and root locked; the RPi image's optional Root-SSH mode is
  separate (enabled in the 4.2.0 image and verified via the throwaway chroot
  SSH login test; Root-SSH also remained active on the Pi 4 hardware device
  after its update). The new 4.2.0 RPi image has no hardware boot yet, and its
  base OS remains un-updated (`EBLOCKER_RPI_APT_UPGRADE=none`, 209 available
  base updates/0 eBlocker updates).
* Pi 4 hardware note: one transient Squid boot race after the automatic reboot
  recovered by systemd restart (final `active (running)`, `NRestarts=0`);
  kernel and non-eBlocker packages stayed unchanged.
