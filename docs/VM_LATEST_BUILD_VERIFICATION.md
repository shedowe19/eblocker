# eBlocker VM Latest Build Verification (`4.1.2.20261221033032`)

Date: 2026-12-21. This document summarizes build `4.1.2.20261221033032` with
the hardening PRs and issue fixes since `4.1.2.20261220045224`, the multiarch
release `v4.1.2`, the rebuilt distributable VM image, the VM 106 update
verification and the completed fresh-overlay verification of the new VM image
(**PASS**; evidence
`/var/lib/eblocker-vm/evidence/new-build-4.1.2.20261221033032/fresh-overlay/REPORT.md`).

## Build and artifacts

| Item | Value |
| --- | --- |
| Main/backend/UI packages | `4.1.2.20261221033032` (icapserver, ui, baseconfig, certificate-validator) |
| Lists package | `eblocker-lists 3.1.0~daily+20261221033125` |
| External packages | `eblocker-squid 7.2-2` (amd64+arm64), `eblocker-squid-common 7.2-2` (`all`), `eblocker-coredns 0.9-4` (amd64+arm64), `eblocker-network-tools 2.4.4` (amd64+arm64) — 12 `.deb` release assets (6 `all` + 6 native) |
| Git tag / release workflow | `v4.1.2`; multiarch release workflow automation commit `697f08cf` builds amd64+arm64 packages |
| GitHub runs | `Verify` `50734446715` green; GitHub release `v4.1.2` updated with 12 `.deb` assets + `SHA256SUMS` |
| APT repository | Signed multiarch repository `https://10.0.17.138/eblocker`: `binary-amd64` and `binary-arm64` with 9 packages each (`Architectures: amd64 arm64`); local CA, ZeroSSL `--resolve` and public endpoint returned HTTP 200 / `verify=0` before and after reboot |
| VM image (qcow2) | `eblocker-vm-4.1.2.20261221033032-amd64.qcow2`, 1,335,164,928 B (1.24 GiB), SHA-256 `e78ab15b0d11fc4606f2abbbc6b5d3311152681897fe0894722d015c1c190f13` |
| VM image (VDI) | `eblocker-vm-4.1.2.20261221033032-amd64.vdi`, 3,144,716,800 B (2.93 GiB), SHA-256 `cf7f5f6fc2e9a61817716e31eca32b7eb705c25103112f0f949b914d920a4f81` |
| VM image (VMDK) | `eblocker-vm-4.1.2.20261221033032-amd64.vmdk`, 1,302,155,776 B (1.21 GiB), SHA-256 `568a28305307c9d70ef82736751360ee79b98c32935cee31807908027ddcfdc8` |
| Related RPi image (same build) | `eblocker-rpi-4.1.2.20261221033032-arm64.img.xz`, 1,041,176,020 B (992.9 MiB), SHA-256 `078fae82b9faf5b7ad0d4548c634fc5a130e6586c751ecaa584e46f65fcc9509` (see [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md)) |

Artifact checks: `sha256sum -c SHA256SUMS` and `qemu-img check` pass for all
three VM formats; 9 GiB virtual disk, standalone images with no backing file.
Artifacts are in `/var/lib/eblocker-vm/images/`; `artifacts/README.md` and
`artifacts/SHA256SUMS` list the new VM images plus the RPi image (4 checksum
lines). The previous `20261220045224` image is superseded and removed; only
the base image (+ build helper), the latest build, `SHA256SUMS` and `rpi/` are
kept in `/var/lib/eblocker-vm/images/`.

Verification evidence: VM 106 update verification is in
`/var/lib/eblocker-vm/evidence/new-build-4.1.2.20261221033032/vm106/REPORT.md`;
fresh-overlay verification (PASS) is in
`/var/lib/eblocker-vm/evidence/new-build-4.1.2.20261221033032/fresh-overlay/REPORT.md`.

## Changes included since `4.1.2.20261220045224`

* **Hardening PRs #495–#516:** FatalErrorHandler/process-stream/queue/pubsub/
  HTTP streaming robustness and watchdogs (#495, #497, #496, #498, #500, #503,
  #504, #505), per-packet listener/error isolation (#499), disabled-device
  isolation (#501), filter-list streaming/lifecycle hardening (#506), packaging
  filter-cache invalidation (#510), certvalidator CRL cache bounds (#512),
  blocked-counter stabilization and Chrome PNA (#513), blocked-subresource
  `307 about:blank` handling and AutoTrustApp hardening (#516).
* **Issue fixes and regression coverage:** #399 CoreDNS HTTPS/SVCB h3
  advertisement suppression, #405 filter-list content polling removal and
  bounded learning queue, #410 system parameters API/UI, #411 device-table sort
  persistence, #414 custom DNS resolver reachability test, #445 unique custom
  filter-list names (`409`), #104 custom-domain update with DNS firewall
  disabled test, #393 26 KB/1 MB configuration backup upload limit tests.

## VM 106 update verification (78/78 checks)

Source: `/var/lib/eblocker-vm/evidence/new-build-4.1.2.20261221033032/vm106/REPORT.md`
(`after/api-regression.json`). VM 106 (`eblocker-vm`, `10.0.17.90`) was updated
from `4.1.2.20261220045224` / lists `3.1.0~daily+20261220045319` / CoreDNS
`0.9-3` to build `4.1.2.20261221033032` / lists `3.1.0~daily+20261221033125` /
CoreDNS `0.9-4`:

| Area | Result |
| --- | --- |
| UI updater | **PASS** — `CHECK NOW` found 6 updates (4 app packages + lists + CoreDNS); `UPDATE NOW` → `START UPDATE` ran 03:52:43–03:52:58 UTC with one downtime event; final status `updatesAvailable=false`, `lastUpdateAttemptFailed=false`, `updateablePackages=[]`, `listsPacketVersion=20261221033125` |
| Packages / services | **PASS** — all 9 package versions match the target build after update, reboot and final check; systemd running, 0 failed units, `icapserver`/`coredns` `NRestarts=0`, `ExecMainStatus=0`, startup complete; 0 OOM / failed-to-load / Redis-backup errors |
| CoreDNS #399 | **PASS** — Corefile has `template IN HTTPS { rcode NOERROR }` and `template IN SVCB { rcode NOERROR }` before `cache 30`; host+guest `dig` for `example.com HTTPS/SVCB` returns `NOERROR` with 0 answers and no `alpn=h3`; normal `A` resolution works |
| System parameters #410 | **PASS** — system-status parameters API returns CPU load/memory/swap/root disk/uptime/cores/arch/OS/kernel/hardware model; settings page cards/refresh/5 s polling (EN/DE) verified, polling stops on leave; VM `cpuTemperatureCelsius` is `n/a` as expected |
| DNS test #414 | **PASS** — resolver test API valid `10.0.17.254`/`1.1.1.1` → reachable, `192.0.2.1` → timeout, invalid addresses → HTTP 400; UI validation/add/cancel flow leaves real DNS config unchanged |
| Device sort #411, unique names #445 | **PASS** — sortable device headers with `aria-sort`, details/back keeps sort; builtin/duplicate/case-insensitive custom filter-list names return `409`, dialogs show errors and no test entries remain |
| Blocked subresources #516 | **PASS** — HEAD/GET XHR/image/script → `307 about:blank` with `Cache-Control: no-store`, empty iframe/style/document/surrogate behavior correct; 10/10 before and after reboot |
| Network/filtering | **PASS** — M1 4/4, D1 24/24, Pattern 14/14 before and after reboot; PnP DNS/HTTP/HTTPS, parental control (DNS/HTTP), pause/unpause and cookie-blocker checks restored cleanly |
| UI / E2E | **PASS** — navigation 38/38 routes (pre/post reboot, 0 errors); license/update EN/DE and post-reboot status OK; E2E **20 pass / 1 skip / 0 fail** (skip is the documented `tv` epoch-0 legacy token case); UI assets match target debs |
| Backup / APT | **PASS** — backup v7 export+verify before/after tests (true password 200 `warnings=[]`, wrong password 400 `invalid_password`, no import, `.eblcfg` removed); guest `apt-get update` exit 0, Squid parse OK, host Local-CA/ZeroSSL `200 verify=0` before/after reboot |
| Reboot / persistence | **PASS** — QGA reboot, HTTP/HTTPS back after **27.0 s**; boot ID changed; packages/lists/CoreDNS/patterns/ipset 22,748/Redis/PubSub/logs/functions persisted |

Known deviations from the VM 106 report (externally caused, no target change):
the shared APT pool was refreshed by a parallel RPi build to a newer
`eblocker-lists` (`20261221034812`), so the dist-upgrade simulation shows one
lists upgrade while the target lists package `20261221033125` remains
installed; Java heap is `-Xmx2000m` because the non-referenced legacy
`peterlowe.txt` remains in `easylist`; OpenPhish rotated one sample URL. See
the VM 106 report for the full deviation list and cleanup state.

## Fresh overlay verification (PASS)

Evidence: `/var/lib/eblocker-vm/evidence/new-build-4.1.2.20261221033032/fresh-overlay/REPORT.md`
(disposable overlay `ui-21033032`, 4096 MiB RAM, 2 vCPU, base image read-only,
overlay/VM removed afterwards; base-xz unchanged). Result: **PASS**; all
requested checks green with the notes/limits below.

| Area | Result |
| --- | --- |
| First boot / packages / runtime | **21/21** first-boot checks and **20/20** post-reboot (`--allow-ssl-enabled`); app packages `4.1.2.20261221033032`, `eblocker-lists 3.1.0~daily+20261221033125`, CoreDNS `0.9-4`, Squid `7.2-2`, network-tools `2.4.4`; systemd `running`, **0 failed units**; Java `-Xmx1920m` + `FORK` + `ExitOnOutOfMemoryError`, no `peterlowe.txt`; `ipset malware` **22,748** entries; Redis subscribers **1/1/1**; no OOM/restarts (`NRestarts=0`, `ExecMainStatus=0`); root locked/no sshd/cloud-init/build user |
| E2E / navigation / UI | E2E **21/21** before and after reboot (token epoch `0→1→2`), navigation **38/38** before/after reboot, blocked pages **12/12**, Controlbar Pause/Resume PASS; functional pages **6/6** including update page `No updates available` and lists version `2026-12-21-03-31-25`; license EN/DE and SafeRichText EN/DE PASS |
| New features | **#399** HTTPS/SVCB `NOERROR`, 0 answers, no `alpn=h3`; **#410** system-parameters API+UI (polling stops on leave); **#411** `aria-sort`/persistence; **#414** reachable/timeout/HTTP 400; **#445** duplicate names `409`; **#516** blocked subresources **10/10**; **#513** PNA header present, `OPTIONS` returns `405 Allow: GET` |
| Network / filters | Guest loopback `10.0.2.50/32` + Squid proxy `8080`: M1 **4/4**, D1 **24/24**, Pattern **14/14**, #516 **10/10** before and after reboot; PnP DNS **7/7**; Pause/Unpause **13/13**; no host routes via `10.0.17.90` |
| Backup / APT / TLS | Backup v7 export/download/upload/verify before and after reboot PASS (no restore; `.eblcfg` deleted); guest `apt-get update` OK, all 9 packages `Installed == Candidate`, dist-upgrade simulation empty, `squid -k parse` OK; host Local-CA and ZeroSSL (`--resolve` + public) `200 verify=0` |
| Real reboot / persistence | Boot ID `1bbc57a5…` → `c0b3f90e…`; QGA ready **23.3 s**, HTTP **79.1 s**, HTTPS **126.6 s**, systemd/core ready **127.0 s**; packages, lists, CoreDNS template, patterns, ipset, Redis, pub/sub, keys/SSL (`ssl/status=true`, keys identical), update status, UI/E2E and network checks persistent; 0 failed units/OOM/NRestarts |

Notes/limits (see the report for details): early journal OOM probes had a
`qemu-ga` self-match artifact, corrected kernel/icapserver OOM count is **0**;
reboot timings are slower on the shared host with other VMs running; PnP
HTTP/HTTPS was not representative via the explicit Squid proxy (real client
routing over TAP/bridge was not covered); `OPTIONS /filter/badge/...` returns
`405 Allow: GET`; back-to-back `CHECK NOW` hit the 60 s rate limit once.
**Not covered:** real LAN/TAP/bridge client routing, UPnP/router, Mobile/VPN/Tor
egress, cloud registration, destructive update installation, backup restore,
password reset/factory reset/lifecycle, and ARM64/RPi execution (amd64 fresh
overlay only; Pi 4 is separate). No secrets in evidence; overlay was stopped and
deleted, base image hash unchanged.

## Automated tests, CI and release

* GitHub Actions `Verify` run `50734446715` is green.
* GitHub release `v4.1.2` carries the multiarch asset set: 12 `.deb` files
  (6 `all` + amd64/arm64 each for coredns `0.9-4`, network-tools `2.4.4`,
  squid `7.2-2`) plus `SHA256SUMS`; the automated release workflow in
  `.github/workflows/release.yml` builds both architectures (`697f08cf`).
* `/var/lib/eblocker-apt/repo` publishes signed `binary-amd64` and
  `binary-arm64` indexes with 9 packages each; `/var/lib/eblocker-vm/debs`
  contains the 12 matching `.deb` files and `SHA256SUMS`.
* The final Raspberry Pi image with Root/SSH + USB-Ethernet was built from the
  same release state; see [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md) and
  `/var/lib/eblocker-vm/evidence/hardening-20261221/rpi/final-root-ssh/REPORT.md`.

## Notes and remaining limits

* Fresh-overlay verification of the new VM image completed **PASS** (see
  section above and `.../fresh-overlay/REPORT.md`); it covered first boot,
  post-reboot persistence, UI/E2E, new features, proxy-path network/filter
  checks, backup v7, APT/TLS and a real reboot. Real LAN/TAP/bridge routing,
  UPnP, Mobile/VPN/Tor egress, cloud, destructive updates/restore/factory reset
  and ARM64/RPi execution remain out of scope for this fresh-overlay run.
* VM 106 verification covers update/reboot/packages/network/UI/E2E/backup/APT
  (78/78 checks). The full 426-check lifecycle suite and the isolated
  bridge/tap network namespace suite were last executed on build
  `4.1.2.20261220014119` and were not re-run in their entirety for this
  incremental build; related unit/integration tests, the VM 106 suite and the
  fresh-overlay suite above passed.
* Full public HaGeZi Multi PRO + TIF Mini pattern lists require **4 GB RAM**
  (dynamic heap; VM 106 already has 4 GB).
* The VM image remains factory-reset with no SSH server, no cloud-init, no
  build user and root locked; the RPi image's optional root SSH mode is
  separate and does not apply to the VM image. See the VM 106 report for
  known environment states (for example host truststore without APT LAN CA,
  requiring explicit `--cacert` for the local CA check).
