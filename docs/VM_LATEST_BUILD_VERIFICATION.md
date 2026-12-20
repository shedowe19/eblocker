# eBlocker VM Latest Build Verification (`4.1.2.20261220045224`)

Date: 2026-12-20. This document summarizes the release build with all
Package A/B upstream fixes, the safe HTML-rendering fix for settings
translations, and the rebuilt distributable VM image.

## Build and artifacts

| Item | Value |
| --- | --- |
| Main/backend/UI packages | `4.1.2.20261220045224` (icapserver, ui, baseconfig, certificate-validator) |
| Lists package | `eblocker-lists 3.1.0~daily+20261220045319` |
| External packages | `eblocker-squid 7.2-2`, `eblocker-squid-common 7.2-2`, `eblocker-coredns 0.9-3`, `eblocker-network-tools 2.4.4` |
| Git tag / source commit | `v4.1.2` -> `dd85d5b` (`fix(ui): render HTML-bearing translations safely in settings`) |
| GitHub runs | `Verify` `50582826517` green; `Release packages` `50582826032` green; release `v4.1.2` updated (9 `.deb` assets + `SHA256SUMS`) |
| APT repository | `https://10.0.17.138/eblocker` synchronized from release `v4.1.2`; local CA, ZeroSSL `--resolve` and public ZeroSSL endpoint all HTTP 200 / `ssl_verify=0` |
| VM image (qcow2) | `eblocker-vm-4.1.2.20261220045224-amd64.qcow2`, 1,253,441,536 B (1.17 GiB), SHA-256 `4a4b91a36da58f61ec69d8b4065c7c15d5b2618bd9379c6a50be9a54db9f9f6e` |
| VM image (VDI) | `2,938,147,328 B` (2.74 GiB), SHA-256 `619f126018c37555927028b3f8377b2932fe1145ae6cbce1ebbaf812470aaafa` |
| VM image (VMDK) | `1,221,143,552 B` (1.14 GiB), SHA-256 `95d5d2101673958ceb575fb4e7145290dd3239b6b3b5a8d774a6857bb5781500` |

Artifact checks: `sha256sum -c SHA256SUMS` and `qemu-img check` pass for all
three formats; 9 GiB virtual disk, standalone images with no backing file.
Artifacts are in `/var/lib/eblocker-vm/images/`; the latest qcow2 and
`SHA256SUMS` are copied to the chat context folder; `artifacts/SHA256SUMS`
matches. Only the base image, latest build and `SHA256SUMS` are kept in the
images directory. During the image build, `TMPDIR=/var/lib/eblocker-vm/tmp`
was used because `/tmp` on the build host is a 12 GiB tmpfs and the first
VMDK conversion attempt ran out of space.

## Changes included since `4.1.2.20261220014119`

* **Custom-list / parser hardening (upstream PRs #471–#476, issues #465/#466/#212):**
  EasyList/uBlock option and empty/wildcard rule guards, host/ACL/URL parser
  validation, staged fail-closed custom-list updates with size limits and
  rollback, serialized update tasks, format changes with cache metadata
  rollback.
* **Squid/network/update fixes:** conditional Squid reloads for unchanged
  device/SSL ACLs (#467/#468, PRs #477/#478), JDK spawn-helper FORK flag
  (#459, PR #480), ARP-spoofing suppression before registration (#455),
  IPv6 MAC bypass for disabled devices (#484, PR #485), CA cache clear on
  SSL init after CA rollover (#402), IPv4/IPv6 activity pruning separation
  (#336), disabled/unknown device session fail-open (#502), ICAP timeouts
  (PR #494 partial; no fail-open bypass), null-MAC guards (PR #508).
* **Filter/ICAP/robustness:** zstd stripping for HTML requests (#401,
  selective PR #515), ICAP aggregation/decompression 32 MiB (#342), CSP
  rules from custom pattern lists (#169), scriptlet path-traversal guard
  and failure isolation (PR #492 partial), request/transaction error
  isolation (PR #503 core), background queue-loop resilience (PR #496),
  Redis pub/sub reconnect/disconnect and Zeroconf guards (PR #498),
  streaming HTTP downloads/timeouts and blocker task isolation (PR #500),
  HTTPS CA-installation detection (PR #514), diagnostics custom-list/runtime
  evidence (PR #479), warning-page list attribution (PR #486), dynamic heap
  sizing and full free HaGeZi filter set from the preceding build.
* **Settings/UI fixes:** user deletion cleanup (#423), user custom list
  reset (#279), trusted-app conflict message/reset (#255/#457), DHCP
  multiple-IPv4 warning (#422), IPv6 DNS server dialog (#322), IPv6
  dashboard warning (#365), WebRTC indirect token replacement (#243),
  OPTIONS 405 log suppression (#295), auto-login redirect after idle timeout
  (#415 partial), local Mobile backup/DynDNS host restore (#482 + PR #482),
  manual recording temp-rule payload/DTO (#371), dashboard unknown-device
  error view (#406), safe rich-text rendering of all HTML-bearing settings
  translations (About/License, HTTPS status/failures, update/backup/shutdown/
  standby dialogs and help dialogs) via `SafeRichText` VNodes (no `v-html`).

## Fresh overlay verification (`ui-20045224`, 4 GB RAM, base port 25400)

Evidence root: `/var/lib/eblocker-vm/evidence/new-build-4.1.2.20261220045224/`
(`REPORT.md`, `VM_IMAGE_BUILD.log`, `ui/`).

| Area | Result |
| --- | --- |
| First boot / packages / security | **21/21 PASS**: systemd running, 0 failed units, core startup complete, app packages `4.1.2.20261220045224`, lists `3.1.0~daily+20261220045319`, local FAMLFT license, no sshd/cloud-init/netplan/build user, root locked, no authorized keys, eth0 DHCP, first-boot keystore unit active; 0 failed-to-load. |
| Runtime / memory | Dynamic heap `-Xmx1920m`; `ipset malware` 22,748 entries; `hagezi-pro.txt` and `hagezi-tif-mini.txt` present; Redis `arp:in`, `ip6:in`, `features:in` each 1 subscriber; `NRestarts=0`; 0 OOM; 0 BPjM / updates-failed / Redis-backup errors. Pre-reboot RSS 1,618,736 kB / VmHWM 1,959,192 kB, available 1,608 MB; post-reboot RSS/VmHWM 1,470,348 kB, available 1,818 MB. |
| Browser E2E | **21/21 Pass, 0 Fail, 0 Skip** after epoch cycle `0 -> 1 -> 2`; repeated **21/21** after real reboot; 0 page/console/HTTP errors. |
| Navigation / blocked / pause | **38/38 routes HTTP 200**, no console/page/request errors (one expected VPN route redirect to parent without VPN profiles); **Blocked 12/12 PASS**; Controlbar Pause/Resume PASS; license, devices, HTTPS status and network-page checks PASS. |
| Update check | API `updatesAvailable=false`, `updateablePackages=[]`; UI shows “No updates available” after the complete 4×2 s status polling window (verified with extended Playwright polling; the harness’s fixed 5 s screenshot is shorter than the UI polling interval). |
| HTML-rendering fix | Verified in real Chromium: About page renders `<b>non-profit project</b>`, `<b>not a large company</b>` and donation bold text as elements; HTTPS status renders bold info items; HTTPS failures renders all `<br>` breaks; help dialog renders bold/link formatting. No raw `<b>/<br>/<a>` text in any checked page; screenshots and JSON under `ui/html-check/`. |
| Reboot | Real QGA reboot: HTTP 200 after 35.9 s, HTTPS after 74.6 s; systemd running/core complete/0 failed after 74.9 s; 20/20 post-reboot firstboot checks (SSL enabled allowed); E2E 21/21; packages/keys/epoch persist; 0 OOM/restarts. |
| APT / TLS | Guest `apt-get update` exit 0; installed = candidate `4.1.2.20261220045224` / lists `3.1.0~daily+20261220045319`; dist-upgrade simulation empty; guest LAN-CA and ZeroSSL (`--resolve` and public) all 200 / `verify=0`; `squid -k parse` accepts `icap_connect_timeout 3 seconds` and `icap_io_timeout 5 seconds`. |

## Automated tests and CI

* `./mvnw -B -ntp verify`: **BUILD SUCCESS**; ICAP server **2475 tests**
  (6 existing skipped), Certificate Validator **73 tests**, 0 failures.
* UI: **36 test files / 477 tests** passed; `vue-tsc` typecheck passed;
  Vue production builds passed.
* GitHub `Verify` (`50582826517`) green on `dd85d5b`; `Release packages`
  (`50582826032`) green, including the native Squid/network-tools build.

## Notes and remaining limits

* The full 426-check lifecycle suite (backup v7, password reset, factory
  reset, key persistence) and the separate isolated bridge/tap network
  namespace suite were last executed on build `4.1.2.20261220014119`; they
  were not re-run in their entirety for this incremental build. All related
  unit/integration tests passed in the 2475-test CI run, and this build was
  verified on a fresh overlay with first boot, E2E before/after reboot,
  navigation, blocked pages, pause, HTML rendering, APT/TLS and memory checks.
* Full HaGeZi Multi PRO + TIF Mini pattern lists require **4 GB RAM**
  (dynamic heap → `-Xmx1920m`); 2 GiB is insufficient.
* Main VM `eblocker-vm` (VM 106), `eblocker-test-device`, the old tryout VM
  and the APT container were kept running; VM 106 was not forcibly upgraded.
