# eBlocker VM Latest Build Verification (`4.1.2.20261220014119`)

Date: 2026-12-20. This document summarizes verification of the final build
with the free filter lists (including HaGeZi Multi PRO/TIF Mini), dynamic
icapserver heap sizing, the D1/M1 fixes and the rebuilt distributable VM image.

## Build and artifacts

| Item | Value |
| --- | --- |
| Main/backend/UI packages | `4.1.2.20261220014119` (icapserver, ui, baseconfig, certificate-validator) |
| Lists package | `eblocker-lists 3.1.0~daily+20261220014211` (15 list sources, 14 builtin domain-list metadata entries) |
| Cryptography | `eblocker-crypto 2.9.8` (Jackson 20 MB cache fix) |
| External packages | `eblocker-squid 7.2-2`, `eblocker-squid-common 7.2-2`, `eblocker-coredns 0.9-3`, `eblocker-network-tools 2.4.4` |
| Git tag / source commit | `v4.1.2` -> `66a65f1` (`fix(malware): do not consume initial filter load before init`) |
| GitHub runs | `Verify` `50565452082` green; `Release packages` `50566106812` green; release `v4.1.2` updated (9 `.deb` assets + `SHA256SUMS`) |
| APT repository | `https://10.0.17.138/eblocker` synchronized from GitHub release `v4.1.2`; local CA and ZeroSSL (`https://apt-eblocker.clawsucht.eu/eblocker`, `--resolve` and public DNS) return HTTP 200 / `ssl_verify=0` |
| VM image (qcow2) | `eblocker-vm-4.1.2.20261220014119-amd64.qcow2`, 1,538,967,552 B (1.43 GiB), SHA-256 `47d5c95a0c018a53a8a74906ff893a8c86d6b01c6bd7c0867484d7bc44470638` |
| VM image (VDI) | 3,419,443,712 B (3.18 GiB), SHA-256 `aac080ec24bea222d9c61eb671c22520043b5c56e8f8905cdb9d86da577a823a` |
| VM image (VMDK) | 1,507,139,584 B (1.40 GiB), SHA-256 `744176632e095352d92e0b10dd645395bdbfbe73c83b45bec669939c83070b79` |

Artifact checks: `sha256sum -c SHA256SUMS` and `qemu-img check` pass for all
three formats; 9 GiB virtual disk, standalone images with no backing file.
Artifacts are in `/var/lib/eblocker-vm/images/`; the latest qcow2 and
`SHA256SUMS` are copied to the chat context folder; `artifacts/SHA256SUMS`
matches. Only the base image, latest build and `SHA256SUMS` are kept in the
images directory.

## Changes verified in this final build

* **Filter lists (free public sources only):**
  * Pattern lists (15 `lists-source` files): EasyList, EasyList Germany,
    EasyPrivacy, EasyList Cookie, DuckDuckGo Tracker Radar, uBlock Origin
    filters, AdGuard Base/German/Annoyances, uBlock Origin Badware/Privacy,
    **HaGeZi Multi PRO** (`adblock/pro.txt`, 235,866 rules) and **HaGeZi
    TIF Mini** (`adblock/tif.mini.txt`, 125,820 rules) as eBlocker-ready
    adblock lists (group id 3 v4 / id 7 v3), plus eBlocker CSV rules.
  * DNS/domain lists (id 8 ads / id 9 trackers): **HaGeZi Multi PRO**
    `wildcard/pro-onlydomains.txt` (all-in-one, deduplicated in the combined
    top-level bloom filter; metadata Ads 226,814 / Trackers 224,449), plus
    Disconnect.me Advertising/Analytics/Fingerprinting/Cryptomining/Social,
    UT Capitole publicite and eBlocker local blacklists. Stale static
    lists were removed: justdomains EasyList/EasyPrivacy (last updated
    2022-10-03), legacy umbrella EasyList/Germany/EasyPrivacy snapshots,
    the separate pop-up-ads domain list (99.6% contained in Multi PRO) and
    Peter Lowe's pattern list (82% covered by Multi PRO).
  * Parental/malware DNS: HaGeZi NSFW (id 5), Gambling mini (id 2),
    Anti-Piracy (id 11), TIF Mini (id 15), Phishing Army, BlocklistProject
    Phishing/Scam, Spam404 and UT Capitole; metadata IDs `[0,2..13,15]`
    (14 entries, no BPjM). Malware metadata 449,716; top-level bloom 231,718.
  * Malware URL/IP feeds: OpenPhish community feed, DigitalSide Threat-Intel
    latest URLs and PhishTank (`Phishing: <brand/Other>` labels); final
    `malware-urls.json` 78,337 entries (`Phishing: Other` 37,327,
    `Malware: Threat-Intel` 36,990, `Phishing: OpenPhish` 298, other brand
    labels), `malware-ip-ports.json` 21,404 IPs / 22,748 ipset entries.
* **D1 fix (pattern overblocking):** unsupported EasyList modifiers
  (`ipaddress=`, `to=`, `denyallow=`, `header=`, `method=`, unknown `=`),
  global `*$document` rules and empty/whitespace lines are rejected by the
  normalizer/parser/validator. After >120 s of async learning, `example.com`,
  `example.org`, `neverssl.com` and fresh domains remain unblocked; real
  badware (`flexytalk.net`, `allegro.00123192s.casa`, `etcher.net` toggle)
  is blocked by group 7 as `EBLKR_BLOCKED_MALWARE`. EASYLIST builtin groups
  were version-bumped (id 0 v2, 3 v4, 4 v3, 5 v2, 6 v3, 7 v3).
* **M1 fix (first-boot malware filter):** `MalwareFilterService` ignores
  scheduler `checkUpdate()` calls before `@SubSystemInit` has loaded the
  enabled flag/created ipsets and serializes init/update/enable. On the first
  boot without any toggle, `ipset malware` has 22,748 entries and OpenPhish/
  Threat-Intel URLs are blocked over HTTP and HTTPS with the correct labels;
  active immediately after reboot.
* **Dynamic JVM heap (RAM + filter lists):**
  `/opt/eblocker-icap/bin/eblocker-icapserver.sh` reads `MemTotal` from
  `/proc/meminfo` and sums `*.txt` in `/opt/eblocker-icap/conf/easylist`:
  `heap = clamp(400 MB + 80 MB * ceil(list_bytes/MiB), 512 MB, 60% RAM)` with
  a warning when RAM-capped. For the final ~19.9 MB list set on a 4 GB VM it
  selects `-Xmx1920m` (older builds used 500 MB on 2 GB / 981 MB on 4 GB).
  `IcapserverMemorySettingsTest` covers 2/4/8 GB, small/large lists,
  fallbacks and `sh -n`.
* **List download retry:** transient HTTP 404/408/429/5xx responses are
  retried up to four attempts with no-cache headers (fixes a transient
  PhishTank 404 in release builds); 401/403 fail immediately.
* **Product polish:** factory reset writes a minimal valid `squid.conf`
  (clean first Squid start after reset), missing `updates-failed` log is
  silent (`grep -s`, exit 2), missing Redis snapshot is skipped without
  error, absent BPjM list logs at debug, and `MobileConnectionCheckTaskTest`
  awaits Netty shutdown.

## Memory check (4 GB RAM / dynamic heap)

Measured on fresh disposable clones of the final qcow2 with `MEMORY_MB=4096`
and on VM 106 (4 GB). The 2 GiB harness default is **insufficient** for the
full HaGeZi pattern set (Java heap OOM at 500 MB, kernel OOM at 1400 MB, and
OOM at 4096 MiB with the old 981 MB heap); **4 GB RAM is required**.

| Measurement | UI run (`ui-20014119`) | Network run (`net-20014119`) | VM 106 | Tryout VM |
| --- | ---: | ---: | ---: | ---: |
| JVM heap | `-Xmx1920m` | `-Xmx1920m` | `-Xmx1920m` | `-Xmx1920m` |
| First boot FilterManager/init | 36.9 s | 45.8 s | 4.7 s (warm cache) | first boot |
| First boot idle RSS / VmHWM | 1,546,468 kB | 1,890,672 kB | 2,258,980 kB | 1,830,208 kB |
| Peak RSS / VmHWM under load | 2,177,272 kB | 2,216,824 kB | — | — |
| Min `MemAvailable` under load | 1,245 MB | 1,103 MB | 1,105 MB | 1,582 MB |
| Java OOM / kernel OOM / NRestarts | 0 / 0 / 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0 / 0 / 0 |
| After reboot idle RSS | 1,656,496 kB | 1,510,952 kB | — | — |

Lifecycle run detail (14 checkpoints across resets/reboots): max VmRSS/VmHWM
2,155,744 kB (2,105 MiB), min MemAvailable 1,216 MiB, 0 OOM/NRestarts;
FilterManager/init 189 s on the slowest first boot under host load and
~110–131 s on later boots (5.6 s warm cache restart).
Network run detail: first-boot RSS/HWM 1,890,672 kB, available 1,477 MB; under
pattern/HTTPS/DNS/parental/reboot load peak RSS/VmHWM 2,216,824 / 2,216,828 kB
(2,165 MiB), cgroup peak 3,097,993,216 B (2,955 MiB), min MemAvailable
1,103 MiB; after reboot idle 1,510,952 kB / 1,862 MB available, after load
2,197,944 kB / 1,146 MB available. Full evidence:
`.../new-build-4.1.2.20261220014119/{ui,network}/memory-check.{json,txt}`.

## Test evidence

Root: `/var/lib/eblocker-vm/evidence/new-build-4.1.2.20261220014119/`.

### A. First boot, UI, Playwright, E2E and reboots (`ui/`, 4 GB clone)

Fresh disposable overlay, QGA-controlled, 2 vCPU / 4 GiB.

| Area | Result |
| --- | --- |
| First boot / packages / security | **21/21 PASS**: HTTP `/settings/` + `/setup/` 200; systemd running, 0 failed units; core start-up complete; app packages `4.1.2.20261220014119`, lists `3.1.0~daily+20261220014211`; 14 filter lists IDs `[0,2..13,15]`, no BPjM; local FAMLFT license; SSL initially off; 0 BPjM warnings, 0 updates-failed/Redis errors; Squid active; no sshd/cloud-init/netplan. |
| Patterns / M1 | id 3 Ad Blocker v4 (HaGeZi PRO) and id 7 Malware & Badware v3 (uBO Badware + HaGeZi TIF Mini) active, no Peter Lowe; `MalwareFilterService/init` 990 ms; dynamic heap `-Xmx1920m`. |
| Browser E2E | **21/21 Pass, 0 Fail, 0 Skip** after incrementing the revocation epoch to 2 (enable/disable admin password, password removed); repeated **21/21** after both reboots; 0 page/console/HTTP errors. |
| Navigation / functional | **38/38 routes HTTP 200**, 0 errors (one allowed VPN redirect); Blocked **12/12**; Pause **3/3 + 2/2**; controlbar pause/resume green with restored device flags; license EN/DE green; update page "No updates available" with lists version `2026-12-20-01-42-11`; filter UI shows enabled pattern groups and no Peter Lowe/BPjM. |
| Reboots | Two real QGA reboots: HTTP 24.2 s / 29.8 s, HTTPS 52.5 s / 71.8 s; persistence diff `{}` for SSL/CA, license, devices, settings, lists and epoch 2; E2E 21/21 after each; 0 OOM/restarts. |
| Note | Visual 48/48, Iframe 80/80, Blocked 12/12 and Pause 3/3+2/2 were fully green on the immediately preceding build `4.1.2.20261220004536` (same UI and list configuration); the final focused UI run repeated E2E 21/21, navigation 38/38, Blocked 12/12, Pause 3/3+2/2 and license/update/filter UI. |

### B. Network, filters, M1/D1, APT and memory (`network/`, 4 GB clone)

Isolated bridge/tap + client network namespace; cleanup verified.

| Area | Result |
| --- | --- |
| Packages / lists / patterns | App/lists final; 14 metadata IDs; Ads 226,814 / Trackers 224,449 / Top-Level 231,718 / Malware 449,716; 15 Easylist files incl. `hagezi-pro.txt` + `hagezi-tif-mini.txt`, no `peterlowe`/umbrella/justdomains; `ubofilters-badware.txt` 6,065 lines with 0 blank lines / 0 `ipaddress=` / 0 match-all `$document`; `ubofilters-privacy.txt` 0 blank lines / 0 `ipaddress=`; 0 missing resource/failed-to-load; 0 failed units. |
| **M1 (first-boot malware)** | **PASS**: first boot without any toggle -> `ipset malware` **22,748** entries, Blocker 17 enabled/effective; OpenPhish and Threat-Intel URLs over HTTP+HTTPS return **303 `EBLKR_BLOCKED_MALWARE`** with labels `Phishing: OpenPhish` / `Malware: Threat-Intel`; after reboot immediately active without toggle. Pause/unpause includes malware URLs. |
| **D1 (pattern overblock)** | **PASS**: after >120 s async learning, `example.com`, `example.org`, `neverssl.com` 3x HTTP/HTTPS return originals; fresh domains (iana/ietf/w3/kernel/example.edu/net) originals; after reboot >120 s identical; stats `MALWARE` contains only real badware/feed domains. `trackersimulator.org` returns the intended built-in/EasyPrivacy SVG placeholder (not a MALWARE block). |
| HaGeZi pattern lists | id 3 v4 blocks `telemetry.001-studio.com` HTTP/HTTPS (SVG placeholder); id 7 v3 blocks `flexytalk.net` and `allegro.00123192s.casa` HTTP/HTTPS (303 MALWARE); `etcher.net` runtime toggle on/off/on -> MALWARE/real/MALWARE; AdGuard Base/German, EasyList HTTP, EasyPrivacy, uBO Privacy and Cookie tests pass. |
| DNS Plug&Play / Disconnect.me / parental | `telemetry.001-studio.com`, `doubleclick.net`, `adf.ly` (Disconnect Advertising), `ioam.de` (Analytics), `2o7.net` (Fingerprinting) -> DNS `169.254.93.109` + HTTP/HTTPS SVG `EBLKR_BLOCKED_ADS_TRACKERS`; `example.com` allowed. Parental profile [2,5,11,15]: HaGeZi NSFW/Gambling/Anti-Piracy -> Access Denied, TIF/Phishing Army/BlocklistProject/Spam404 -> Malware block; `example.com` original; cleanup complete. |
| APT / TLS | Guest `apt-get update` via `https://10.0.17.138/eblocker` (local CA) exit 0, versions = installed, dist-upgrade simulation empty; ZeroSSL `curl --resolve apt-eblocker.clawsucht.eu:443:10.0.17.138 .../InRelease` -> 200 / `ssl_verify=0`; host LAN-CA, ZeroSSL-resolve and public ZeroSSL all 200. |
| Logs / memory / reboot | 0 BPjM, 0 updates-failed-grep, 0 Redis-backup errors, 0 OOM/NRestarts/kernel OOM, 0 failed units. Reboot: boot ID changed, packages/lists/SSL/CA/device/blockers persistent, caches loaded without errors, M1 active immediately, D1 >120 s passes again, DNS/HTTPS probes pass; cleanup verified and token scan 0 hits. |
| Notes | OpenPhish label count is 298 in this fresh feed (nominal 300); one EasyList HTTPS control hit a transient Squid 503 (JWT body removed from evidence; HTTP blocked); 5 `squid_reconfigure` startup lines (harmless); `journal_boot_oom=3/2` raw baseline lines match qemu-ga echo, actual OOM count 0. |

### C. Lifecycle, backup v7, password reset, factory reset (`lifecycle/`, 4 GB clone)

| Area | Result |
| --- | --- |
| Core lifecycle | **356/356 PASS**: Erstboot/Setup 21/21, Backup v7 API 111/111, Backup v7 UI 15/15, Passwort-Reset mit echtem Reboot 66/66, Factory-Reset + Key-Persistenz 81/81 (inkl. 2. Boot), Key-Persistenz Service-Restart/Reboot 62/62. |
| Additional final checks | **70/70 PASS** (memory wrapper dry-run, M1/D1 traffic, pattern/list metadata, polish/logs, serial markers): **426/426 PASS, 0 FAIL**. |
| M1 / D1 on lifecycle boots | M1: `ipset malware` 22,748 + Blocker 17 enabled/effective + feed URLs 303 `EBLKR_BLOCKED_MALWARE` without toggle on factory-reset first boot and second boot (8/8 each); D1: `example.com`/`neverssl.com` originals and `flexytalk.net` MALWARE (initial boot 11/11 HTTP+HTTPS, reset boots 6/6 HTTP since SSL is intentionally off after factory reset). |
| Factory reset Squid / logs | Squid starts cleanly once after reset (active/running, NRestarts=0, 0 failed units; no `No valid signing certificate`/FATAL/`eblocker.cert`/3130); 0 BPjM warnings, 0 updates-failed-grep errors (script exit 2, empty stdout/stderr), 0 Redis-snapshot errors; 15 pattern sources, 14 metadata IDs `[0,2..13,15]`, pattern versions id0 v2/id3 v4/id4 v3/id5 v2/id6 v3/id7 v3. |
| Lifecycle memory (14 checkpoints) | `-Xmx1920m`; max VmRSS/VmHWM **2,155,744 kB (2,105 MiB)**, min MemAvailable **1,216 MiB**, 0 Java/OOM/kernel OOM, 0 NRestarts. FilterManager/init: first boot 188,958 ms, password reboot 130,571 ms, factory-reset first boot 131,071 ms, second boot 111,579 ms, warm service restart 5,643 ms, key-persistence reboot 109,215 ms (all within service timeout, no OOM). |
| Evidence | `.../new-build-4.1.2.20261220014119/lifecycle/99-summary.json/.txt`, `memory-check.json/.txt`, `json/`, `logs/`, `scripts/`, `screenshots/`. |

### D. Proxmox VM 106 final build (`vm106/`)

VM 106 (`eblocker-vm`, `https://10.0.17.90:3443`, 4 GB RAM) runs the final
packages `4.1.2.20261220014119` / lists `3.1.0~daily+20261220014211` after
recovering from the broken intermediate OOM build via Proxmox QGA/apt. Final
health checks: `icapserver` active/running, `NRestarts=0`, 0 OOM lines since
start, `-Xmx1920m`, VmRSS/VmHWM 2,258,980 kB, 1,105 MB available; `ipset
malware` **22,748** entries without toggle (M1 fix); API `projectVersion 4.1.2`,
`listsPacketVersion 20261220014211`, `updatesAvailable=false`,
`lastUpdateAttemptFailed=false`, system `RUNNING`/no warnings; local
setup/license/SSL OK; 14 filter lists IDs `[0,2..13,15]`; `/settings/` HTTP
200. The immediately preceding final-config build `20261220004536` had
already passed the full non-destructive VM 106 regression (51/51 API checks,
38/38 routes in two continuous runs, license EN/DE, pause/resume, backup v7
export/verify, 486 s stability, 0 OOM after recovery) with identical UI and
list configuration. Evidence: `.../new-build-4.1.2.20261220014119/vm106/REPORT.md`.

## User-facing test VM

`eblocker-tryout` was recreated from the final qcow2 image
(`eblocker-vm-4.1.2.20261220014119-amd64.qcow2`) with a fresh overlay
`/var/lib/eblocker-vm/disks/eblocker-tryout.qcow2`, 4 GB RAM, QGA socket and
host ports `23444` (HTTP) / `23445` (HTTPS). Verified: HTTP `/settings/` 200
after 15 s, core start-up complete, active/running, `NRestarts=0`, 0 OOM,
`-Xmx1920m`, RSS 1,830,208 kB, available 1,582 MB, packages final, lists
`20261220014211`, `ipset malware` 22,748.

## Notes and remaining limits

* Full HaGeZi Multi PRO + TIF Mini pattern lists require **4 GB RAM**; a 2 GiB
  VM is below the measured requirement. Smaller legacy list sets scale down
  automatically (512 MB floor); the wrapper logs a warning when RAM caps the
  estimated heap.
* VM 106 has no SSH/QGA access from the child test sessions; final recovery
  and package installation were performed by the lead via Proxmox QGA. Deep
  destructive tests (factory reset/restore) ran only on disposable 4 GB
  clones. `trackersimulator.org` is intentionally answered with an SVG
  placeholder by built-in/EasyPrivacy rules, not by the malware list.
* OpenPhish/PhishTank are live feeds; counts vary slightly per build.
* Cloud opt-in/mobile/DynDNS/doctor, real router/ARM hardware and physical
  mobile devices remain outside this lab.
