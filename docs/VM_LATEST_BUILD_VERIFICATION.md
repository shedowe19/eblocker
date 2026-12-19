# eBlocker VM Latest Build Verification (`4.1.2.20261219185039`)

Date: 2026-12-19. This document summarizes the verification of the latest
dependency-upgraded build and the rebuilt distributable VM image.

## Build and artifacts

| Item | Value |
| --- | --- |
| Main/backend/UI packages | `4.1.2.20261219185039` (icapserver, ui, baseconfig, certificate-validator) |
| Lists package | `eblocker-lists 3.1.0~daily+20261219185451` |
| Cryptography | `eblocker-crypto 2.9.8` (Jackson 20 MB cache fix) |
| External packages | `eblocker-squid 7.2-2`, `eblocker-squid-common 7.2-2`, `eblocker-coredns 0.9-3`, `eblocker-network-tools 2.4.4` |
| Git commit (main) | `42f06eb` (`deps: upgrade backend and UI majors to latest stable`), release workflow run `50525794651`, verify run `50525792766` |
| APT repository | `https://10.0.17.138/eblocker` synchronized from GitHub release `v4.1.2`, signature verified, 9 packages |
| VM image (qcow2) | `eblocker-vm-4.1.2.20261219185039-amd64.qcow2`, 1,347,682,304 B, SHA-256 `ac523db35aa1a2086d6c9dee7516ea1b00ff311cd515aaeb9aea5058d9458d72` |
| VM image (VDI) | 3,024,130,560 B, SHA-256 `5bfe815083498bfeb19ee60d8797505c4a8ea1ec793ac992eb4febf8caf432fc` |
| VM image (VMDK) | 1,316,190,720 B, SHA-256 `605137f95e21b24fa730285ad2807913f7c27240ff38391df4de680c82efcb97` |

Artifact checks: `sha256sum -c SHA256SUMS` and `qemu-img check` pass for all
three formats; 9 GiB virtual disk, standalone images with no backing file.
Artifacts are in `/var/lib/eblocker-vm/images/` and the latest qcow2 plus
`SHA256SUMS` is copied to the chat context folder; `artifacts/SHA256SUMS`
matches.

## Dependency upgrade (all to latest stable)

* Backend: JUnit Jupiter 6.1.3, `jaxb-impl` 4.0.10 and `jaxws-ri` 4.0.5
  (Jakarta; `javax.xml.ws.Holder` migrated to `jakarta.xml.ws.Holder` in 9
  tests, `jakarta.xml.ws-api` 4.0.3 test dependency), MockServer 9.4.1,
  Syntaxe 1.0, `plexus-utils` 4.3.0, `sonar-maven-plugin` 5.9.0.7382,
  `maven-project-info-reports-plugin` 3.9.0, Netty 4.2.22.Final with aligned
  `netty-tcnative` 2.0.87.Final classifiers.
* UI: Vue 3.5.48, `@types/node` 26.6.12, `playwright-core` 1.66.1,
  TypeScript 7.1.2 (`@typescript/native`) with the TypeScript 6.0.2 API
  package (`npm:@typescript/typescript6`) required by `vue-tsc` 3.4.3;
  `npm outdated` empty, `npm audit` 0 vulnerabilities.
* Local checks: `mvn verify` 2315 backend tests + 73 certificate-validator
  tests, UI 462 Vitest tests, typecheck + build of all five SPAs,
  `eblocker-lists` compiles against icapserver 4.1.2.
* GitHub Actions: `Verify` run `50525792766` green (9m11s); `Release packages`
  run `50525794651` green, updated `v4.1.2` release (9 `.deb` assets +
  `SHA256SUMS`, old assets replaced, release marked latest); APT sync cron
  picked it up.

## Test evidence

Root: `/var/lib/eblocker-vm/evidence/new-build-4.1.2.20261219185039/`.

### A. First boot, UI, Playwright, visual and reboots (`ui/`)

Fresh disposable overlay from the qcow2 image, QGA-controlled, 2 vCPU/2 GiB,
with guest relay so `X-Forwarded-For` is trusted from loopback.

| Area | Result |
| --- | --- |
| First boot / packages / security | **21/21 checks PASS**: HTTP `/settings/` and `/setup/` 200; systemd running, 0 failed units; core start-up complete; all 4 app packages `4.1.2.20261219185039`, `eblocker-lists 3.1.0~daily+20261219185451`; no sshd/cloud-init/netplan, root locked, key permissions correct; local FAMLFT license (`setupRequired=false`, `localMode=true`); 15 filter lists, `listsPacketVersion=20261219185451`; SSL initially off; APT `10.0.17.138` with local CA, `apt-get update` OK; `libexpat1 2.5.0-1+deb12u6`, no pending upgrades. |
| SSL / HTTPS | SSL and certificates enabled; all 5 SPAs return 200 over HTTPS with SNI `eblocker.box`; HTTP serves 200 directly; Root CA API and certificate file match; TLS SAN includes `IP:10.0.2.15`, `eblocker.box`, controlbar/dnscheck names. IP-literal HTTPS returns expected Jetty `400 Invalid SNI` (not in SAN). |
| Playwright E2E (`eblocker-ui/e2e`) | **20 pass, 0 fail, 1 skip** — identical on three runs (initial, after reboot 1, after reboot 2). The skip is by design: stale-`tv` revocation test requires epoch > 0; fresh image epoch is 0. Console/page/HTTP errors: 0. |
| Navigation (38 routes) | **38/38 HTTP 200**, 0 console/page/HTTP/request errors, 0 overflow. One allowed hash redirect: `#!/anonymization/vpn/details` → `#!/anonymization/vpn`. |
| Admin / functional / license | `ui-functional` 5/6; the single miss is a fixed 5 s wait in the generic script while CHECK NOW takes ~10 s; a polled re-check passes cleanly (`No updates available`, `updatesAvailable=false`, `updateablePackages=[]`), audio/console errors 0. License page EN/DE PASS (local license active, product FAMLFT, features WOL/BAS/PRO/FAM, no activation/upsell controls). Controlbar pause/resume PASS (`paused=true/enabled=false` → STOP PAUSE → `paused=false/enabled=true`), device flags restored. |
| Visual matrix | **48/48 targets ok** (5 SPAs + admin pages × desktop/mobile × HTTP/HTTPS), 0 console/CSP/page/HTTP/request errors, 0 overflow, 0 broken images, 0 clipped text; 138 baseline screenshots + total 224 PNGs. |
| Blocked pages / iframe / pause | Blocked pages **12/12**, iframe checks **80/80**, pause **top-level 3/3** and **cross-site 2/2**, all with 0 console errors; test device state restored. |
| Update page / lists | UI shows `Blocker Lists Version 2026-12-19-18-54-51` matching API `20261219185451`; CHECK NOW completes with "No updates available" (image equals APT state); automatic updates active. |
| Reboot persistence | Two real reboots: boot ID changed each time; HTTP 200 after 28.5 s / 24.5 s, HTTPS after 44.8 s / 37.1 s, core ready 45.0 s / 37.4 s (incl. relay restart); 0 failed units, 0 `failed to load` cache errors; SSL/CA, license, device, settings, filter lists unchanged; E2E repeated 20 pass/0 fail/1 skip after each boot. |

### B. Network and filtering (`network/`)

Isolated bridge/tap + client network namespace; client recognized as device in
automatic mode; test user/profile/device/custom filters cleaned up afterwards.

| Area | Result |
| --- | --- |
| System / lists / APT | PASS: packages as above, crypto 2.9.8 jar only, 0 failed units, lists 161 MB + 8 EasyList files + 146 MB cache, 15 filter lists, `listsPacketVersion=20261219185451`, malware ipset 5 entries, 0 `missing filter resource` / `failed to load`; APT update via `10.0.17.138` OK, dist-upgrade simulation empty. |
| DNS Plug & Play | PASS for listed ad/tracker domains (`doubleclick.net`, `google-analytics.com`, `googletagmanager.com` → `169.254.93.109`), `example.com` real A records. Note: `trackersimulator.org` is not in the Plug&Play DNS ad/tracker list and pattern filters are disabled in Plug&Play mode, so it resolves normally in Plug&Play; it is blocked in SSL/Advanced mode. |
| Transparent HTTP/HTTPS | PASS: ad/tracker domains return eBlocker block placeholders (`EBLKR_BLOCKED_ADS_TRACKERS`), `example.com` real 200; HTTPS with eBlocker CA works, blocks `trackersimulator.org` via placeholder, `example.com` 200 original. Note: top-level `https://google-analytics.com/` returns its real 301 in Advanced/SSL mode because EasyPrivacy only blocks its script/xhr subresources (list semantics, not a regression); `www.google-analytics.com/analytics.js` is blocked. |
| EasyList/EasyPrivacy/Cookie/uBO + custom | PASS: EasyList/EasyPrivacy representative domains blocked, `example.com` allowed; cookie/uBO content filters are disabled by default and worked when temporarily enabled; custom-domain filter blocks DNS + HTTP/HTTPS and is removed cleanly. |
| Parental control + Video ID 7 | PASS: temporary profile (blacklists 5 and 7) blocked `pornhub.com` and video-list domain `voe.sx` via DNS (`169.254.93.109`) and HTTP/HTTPS placeholder `EBLKR_ACCESS_DENIED`; `example.com` allowed; cleanup restored user/device and domains resolve normally again. |
| Malware | PASS: dynamically chosen malware URL (`qr-codes.io/RJt2By`) redirected to `EBLKR_BLOCKED_MALWARE` over HTTP and HTTPS; pattern stats `MALWARE: 2`; ipset 5 entries; 0 failed malware updates. DNS itself returns real A records for malware domains (URL/IP sets are enforced by the proxy/pattern blocker). |
| Pause / bypass | PASS: pause 600 s → requests pass (real 302/301), DNS real; unpause → blocked again; state restored. |
| Lists refresh / reboot | PASS: `systemctl restart eblocker-lists-version` exit 0; no newer APT candidate (image == APT), so update-install flow tested separately on VM 106; reboot changed boot ID, 0 failed units, lists/SSL/device persistent, DNS/HTTPS filtering re-verified; bridge/tap/netns/iptables cleanly removed. |

### C. Lifecycle, backup v7, password reset, factory reset (`lifecycle/`)

| Area | Result |
| --- | --- |
| Preparation / first boot | **21/21 PASS** |
| Backup v7 API | **111/111 PASS** — export/verify/wrong/missing/empty passwords, tamper/integrity failures, includeKeys false/true, restore round-trip, token epoch behavior, local license preserved, key permissions |
| Backup v7 UI | **15/15 PASS** |
| Password reset over real reboot | **66/66 PASS** — old tokens invalid after reset, execute only after reboot, replay rejected |
| Factory reset + key persistence | **81/81 PASS** — serial markers, VM power off, reboot: automatic local FAMLFT license (no activation wizard), SSL off, admin password cleared, Redis/custom state cleared, lists version restored; `keystore-secrets.properties`, `jwt-signing.key`, `registration-truststore.jks` preserved byte-identically with permissions; `systemkey.properties` regenerated; 0 failed units; `/setup/` 200; second reboot clean |
| Key persistence over restart/reboot | **62/62 PASS** |
| **Total primary checks** | **356/356 PASS, 0 FAIL** |

Observations (non-blocking): after factory reset the first boot briefly starts
Squid before icapserver signs its certificate, then `squid_reconfigure`
recovers (~39 s later) and all units are active; a new `registration.properties`
is created for the automatic local license; the harness SSL helper probes
HTTPS via IP literal which correctly returns `400 Invalid SNI` (use SNI
`eblocker.box`); v7 restore resets device IPs as documented in the lifecycle
report.

### D. Proxmox VM 106 remote update and regression (`vm106/`)

VM 106 (`eblocker-vm`, 10.0.17.90) was updated through the built-in UI updater
from `4.1.2.20261219154847` / lists `3.1.0~daily+20261219152326` to
`4.1.2.20261219185039` / lists `3.1.0~daily+20261219185451`.

| Area | Result |
| --- | --- |
| Update via UI | PASS — UI `/settings/#!/home/update` → UPDATE NOW → dialog → START UPDATE at 19:38:17Z; updater installed all 5 packages (`eblocker-ui`, `eblocker-baseconfig`, `eblocker-icapserver`, `eblocker-certificate-validator` `4.1.2.20261219185039`, lists `3.1.0~daily+20261219185451`); automatic updater restart, HTTPS/API downtime ~22.3 s; complete at 19:38:53Z (40.8 s to stable confirmation), no manual reboot needed. |
| Build verification | PASS — all 5 SPA `index.html` and all 10 JS/CSS assets SHA-256 identical to `eblocker-ui_4.1.2.20261219185039_all.deb`; updater timeline confirms package versions. |
| API regression | PASS — `api-regression.json` 33/33 and `final-api-check.json` 13/13: updating/checking/updatesAvailable=false, `lastUpdateAttemptFailed=false`, `listsPacketVersion=20261219185451`; local license FAMLFT/OK_UNREGISTERED; SSL true with unchanged Root-CA fingerprint; 15 filter lists incl. video ID 7; 15 devices unchanged; system RUNNING, no warnings. |
| Backup v7 | PASS — export 200 (11,810 bytes, schema 48, 12 entries), verify with correct password 200 `warnings=[]`, wrong password 400 `invalid_password`; export/verify only (no import/restore on VM 106); temporary backup/password removed. |
| UI regression | PASS — 38/38 navigation routes with 0 console/page/HTTP/asset errors; license EN/DE local license; CHECK NOW → "No updates available", lists version `2026-12-19-18-54-51`; HTTPS/network/devices/filter pages load; controlbar pause/resume PASS with device flags restored. |
| Limits | Repo E2E suite not forced on VM 106 (its 10.0.17.83 device is the host, not the test-device netns/Test Device); no QGA/SSH on VM 106, so no dpkg/boot-ID checks there; destructive tests were performed only on disposable clones. |

## User-facing test VM

The local QEMU test VM `eblocker-tryout` was recreated from the new qcow2 image
(overlay `/var/lib/eblocker-vm/disks/eblocker-tryout.qcow2` backed by the
`4.1.2.20261219185039` image), runs with QGA and is reachable at
`http://127.0.0.1:23444/` and (after enabling SSL) `https://127.0.0.1:23445/`.
The previous overlay (built from `20261218170058` with a missing backing file)
is archived as `/var/lib/eblocker-vm/disks/eblocker-tryout-old-20261218170058.qcow2`.
