# eBlocker Ecosystem (26 Repositories)

Overview of the repositories in the [eblocker GitHub organization](https://github.com/eblocker/)
observed during the December 2026 modernization analysis. Some repositories
were inspected as local checkouts; others only from repository metadata
(description, last push, default branch, license). "Version" means the
project version found in the local checkout or POM/package metadata; it is
not a claim about the latest release tag on GitHub.

## 1. Repository inventory

### Core backend, UI and services

| Repository | Role | Observed state | Notes |
| --- | --- | --- | --- |
| [`eblocker`](https://github.com/eblocker/eblocker) | Main repository: backend (`eblocker-icapserver`), certificate validator, base config, Vue 3 UI (all five SPAs), Debian packaging. | Version `4.7.0` (release preparation on `release/4.7.0`, base main `ee5e71ae`, version bump `4.6.14` → `4.7.0`; published snapshot remains `v4.6.14`): Tor strict mode, Personal Firewall decision transparency, Doctor/device analysis, statistics hub/windowed DNS cache, WireGuard phases 1–4, updater overhaul, diagnostics privacy, history archive/USB-verified reset, HTTPS exceptions/v7 backup, CoreDNS `0.9-14`, config reference 457 keys, Maven 4682 icapserver tests + UI 105 files/1382 tests, no new 4.7.0 images (latest VM 4.6.4, latest RPi 4.6.8); 4.6.14 release (previous/historical; tag `v4.6.14` object `55d1fb47…` → merge `f033ec54`, Release ID `505269868`, 42 assets = 41 `.deb` + `SHA256SUMS`, 249,449,142 B, `Release packages` run `52953828081` success Attempt 1 12m06s, canonical 41/41 OK, APT sync 505 checks OK, VM106 live **65/65 PASS** (DEFECT-1 fixed live); 4.6.14 adds PR #78/commit `0878e9ee`/merge `3da3eaf6` (device export over real HTTP via `?type=` param, raw response, real HTTP tests; prep PR #79 `e655ffe0`/merge `f033ec54`, Maven 3251 icapserver tests, Vitest 760/760 in 60 files, CoreDNS 0.9-13 with cachestats, no new images); 4.6.13 release (historical; tag `v4.6.13` object `d7849c74…` → merge `1b4644b5`, Release ID `505189937`, 42 assets, 249,468,388 B, workflow `52942846949` success 12m15s, prep PR #75 `f70bae49`/`cf9a7265`/merge `6b5f30fa`, CoreDNS `0.9-13` bump PR #76 `ad4d12b4`/merge `1b4644b5`, canonical 41/41 OK, APT 505 checks, VM106 live 61/65 PASS with 4 FAIL = DEFECT-1 device export fixed in 4.6.14) adds CalimerO76 backlog PRs #65/merge `68139679`, #67/merge `5b619518`, #69/merge `c425cc9c`, #70/merge `d0fa43ab`, #72/merge `4bd0e0ca`, #74/merge `c16376ee`, README rewrite PR #73/merge `4401dddc`, docs finalization #71/merge `0a01c286`; prep tests Maven 3247 icapserver, Vitest 760/760 in 60 files, CoreDNS 0.9-13 rebuild (cachestats); no new 4.6.13/4.6.14 images; historical: 4.6.12 release `v4.6.12` (tag `v4.6.12` object `5f4749ae…` → merge `e475fbdb`, Release ID `505019748`, 42 assets, APT 505 checks, VM106 63/63 PASS; first release attempt `52912607028` failed on upstream HaGeZi HTTP 404, fixed by PR #66 official mirror `hagezi-mirror.dnsbunker.org`, lists retention cleanup PR #68 pruned old `lists-*` releases); POMs; `eblocker-coredns` package `0.9-13` (OpenSSH backport `1:10.7p2-1+deb12u0.eblocker1`), PR #56 security hardening/OpenSSH 10.7p2, DNS over TCP/53 client fix; PR #58 developer mode/merge `2fbe6af4` adds `tools/license-server` + Developer Mode/Ed25519 device-bound token/web console, PR #60 license-domain follow-up/merge `3fd859b0` adds canonical `https://apt-eblocker.clawsucht.eu/license/` with `302` -> `/license/admin`, LAN fallback only, temporary `/etc/hosts` for internal tests; PR #62 boot-time guard/merge `750bec2c`/commit `3548c364` adds offline `activation.json` verification, fail-closed root/SSH lockdown with root hash removed from `/etc/shadow` and `/etc/shadow-`, hash-removing `developer_root_lock`; 4.6.11 was the older release (merge `204299e7`, Release ID `504918617`, VM106 72/72 PASS); 4.6.10 older still (merge `89321ba0`, Release ID `504233110`, VM106 285/285); branch `modernization/phase-1` builds with JDK 21 targeting Java 17 bytecode/runtime, Node 24, Maven Wrapper, jdeb 1.15, keys 0750/2750 group model, full Vue 3/Vite UI, Jetty 12 HTTP layer, JUnit 5, token revocation, PAT removal. | Default branch `develop`; most active repo. |
| [`eblocker-top`](https://github.com/eblocker/eblocker-top) | Parent POM for the Java libraries: dependency/plugin versions, build defaults. | `2.4.20` (parent of `eblocker-crypto`, `eblocker-registration-api`; no longer parent of `eblocker-parent` after main repo consolidated its build POM for JUnit 5). | Active (pushed Dec 2026); shared versions must be synced manually with main repo parent. |
| [`eblocker-crypto`](https://github.com/eblocker/eblocker-crypto) | PKI and crypto utilities (keystores, certificates, `CryptoService` used for backups). | `2.9.7`; parent `eblocker-top:2.4.20`. | Pinned in `eblocker-parent`. Release commit "Release 2.9.7 with eblocker-top 2.4.20" (Jul 2026). |
| [`eblocker-registration-api`](https://github.com/eblocker/eblocker-registration-api) | DTO/API library for the eBlocker license server (`DeviceRegistrationRequest/Response`, `ProductInfo`, `TosContainer`, mobile/DynDNS DTOs). | `2.7.9`; parent `eblocker-top:2.4.20`. | Pinned in `eblocker-parent`; release commit Jul 2026. |
| [`netty-icap`](https://github.com/eblocker/netty-icap) | Fork of netty-icap: ICAP protocol codec/handlers on Netty. | `2.1.5` (Apache-2.0 fork). | Pinned in `eblocker-icapserver`; last push Dec 2023. Low activity. |
| [`RestExpress`](https://github.com/eblocker/RestExpress) | Historical fork of RestExpress (Netty HTTP microservice framework). | `0.12.2` in GitHub Packages; no longer used by `eblocker` after ADR-0009 (Jetty 12 cutover). | Candidate for archival; metadata last push Jan 2024. |
| `eblocker-certificate-validator` *(not a separate repo)* | *(Module inside `eblocker`, not a repository.)* | — | Listed here to avoid confusion: the validator lives in the `eblocker` repository under `eblocker-certificate-validator/`. |
| [`eblocker-coredns`](https://github.com/eblocker/eblocker-coredns) | eBlocker DNS server based on CoreDNS (Go). | Monorepo snapshot `subprojects/eblocker-coredns`, package `0.9-14` (4.7.0 preparation: adds `strictrefuse` view for Tor strict mode and windowed `dns_cache_bins`; 4.6.13 and 4.6.14 releases shipped `0.9-13`; `0.9-12` historical; CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3); 4.6.9 added the `localzones` plugin; 4.6.10/4.6.11 include the hardened service unit/Unbound drop-in, Unbound hide-identity/version and the clean 0.9-12 VM106-retest rebuild (verified live on VM106; 4.6.11 VM106 72/72 PASS, 4.6.12 final VM106 63/63 PASS); 4.6.13 adds the `cachestats` plugin (Redis `dns_cache_stats`) plus resolver/filter statistics and local-zone cache fixes (Go tests 6 packages PASS) and bumps the package version `0.9-12` -> `0.9-13` (PR #76) so upgraded systems install the rebuilt binary (4.6.13 VM106: `0.9-12 → 0.9-13` upgrade, binary SHA `a0987488…c976`, `-plugins` lists `cachestats`, Corefile `cachestats` before `cache`; 4.6.14 keeps `0.9-13` unchanged, VM106 65/65 PASS). | Runs as `eblocker-coredns` on port 5300; consumes Redis config and domain-blocking service 7777; verified by Go tests and VM106 local-zone/hardening evidence. |
| [`eblocker-dyndns`](https://github.com/eblocker/eblocker-dyndns) | CoreDNS plugin for eBlocker Mobile DynDNS; reads IP/hostnames from Redis. | Local checkout last commit Aug 2024 ("Set port to 5300"). | Small Go plugin; answers `A`/`AAAA` from Redis keys, `NXDOMAIN` otherwise. |
| [`eblocker-lists`](https://github.com/eblocker/eblocker-lists) | Builds filter list package: pattern lists, domain/parental-control/malware lists, app modules, search engines, intermediate CAs, scriptlets. | `3.1.0` (monorepo `subprojects/eblocker-lists` now depends on `eblocker-icapserver:4.7.0`, fixed Jackson 2.12.1/old deps); local checkout last commit Oct 2026. | **Version drift:** `configuration.properties` still has `eblocker-lists.pinning.version = 2.1.0`; needs alignment check. |
| [`eblocker-network-tools`](https://github.com/eblocker/eblocker-network-tools) | C tools: ARP read/write, DHCP discovery, IPv6 neighbor discovery, interacting through Redis pub/sub. | Version `2.4.5` (local monorepo snapshot adds DHCP option 12 host name publishing; based on commit Aug 2025). | Separate Debian package; required runtime dependency (`eblocker-network-tools`). |
| [`eblocker-squid`](https://github.com/eblocker/eblocker-squid) | Debian Squid sources imported from Debian Squid team with eBlocker modifications. | GPL-2.0; metadata last push Oct 2025; not locally checked out. | Likely the maintained Squid fork; verify which repo image builds use (see ADR-0006). |
| [`squid`](https://github.com/eblocker/squid) | Older fork of Squid. | GPL-2.0; metadata last push Feb 2025; not locally checked out. | Legacy/duplicate candidate; `eblocker-docs/BuildPackages.md` still references `eblocker/squid`. Archive/redirect proposal. |
| [`eblocker-led`](https://github.com/eblocker/eblocker-led) | Controls RGB LED via SPI (Ruby). | Metadata last push Jul 2020; not locally checked out. | Backend config contacts LED service on localhost:9000. Low activity; legacy candidate. |
| [`eblocker-apps`](https://github.com/eblocker/eblocker-apps) | iOS Swift app (Bonjour discovery, status/dashboard links). | Local checkout last commit Jun 2020 (README lists Android port as TODO); metadata last push Dec 2025. | Separate mobile client; maintenance status to confirm. |
| [`eblocker-environment-simulator`](https://github.com/eblocker/eblocker-environment-simulator) | Go simulator for `script_wrapper` and Redis channel programs; enables backend development on a normal workstation. | Local checkout May 2026 (EUPL added). | Dev tooling; useful replacement for the `script_wrapper` stub. |
| [`eblocker-bootstrap`](https://github.com/eblocker/eblocker-bootstrap) | Debian bootstrap package: initial network config, apt repos (`apt.eblocker.org`), license client cert config, `icapd` user. | Version `1.0.0`; local checkout Aug 2025; profiles for `bookworm` (raspios/amd64, stage/test). | Builds architecture-specific bootstrap `.deb`. |
| [`eblocker-build`](https://github.com/eblocker/eblocker-build) | Image build assets: eBlocker VM (Ansible), Tor builds for Bookworm/Buster. | Local checkout Nov 2026 ("Update Tor on Buster to 0.4.9.16"). | Image/build repo; eBlocker VM installs `eblocker-baseconfig`, `eblocker-lists`, etc. |
| [`eblocker-docs`](https://github.com/eblocker/eblocker-docs) | Developer documentation (published at developer.eblocker.org). | Local checkout Sep 2026. | Some pages are outdated (Buster/BuildPackages, no explicit license metadata). Overlaps with new `docs/`; keep as ecosystem reference. |
| [`help`](https://github.com/eblocker/help) | FAQ/knowledge-base sources and static HTML/WordPress export tooling (Ruby). | Local checkout Aug 2022; metadata last push Aug 2022. | Legacy content pipeline candidate; help site content may be generated elsewhere. |

### Ruby DNS stack (legacy)

| Repository | Role | Observed state | Notes |
| --- | --- | --- | --- |
| [`eblocker-dns`](https://github.com/eblocker/eblocker-dns) | Previous Ruby eBlocker DNS server (before CoreDNS). | Metadata last push Jul 2024. | Superseded by `eblocker-coredns`/`eblocker-dyndns`; legacy/archive candidate unless still used by older images. |
| [`async-dns`](https://github.com/eblocker/async-dns) | Fork: asynchronous DNS resolver/server in Ruby. | Fork; metadata last push May 2024. | Dependency of legacy Ruby DNS stack. |
| [`async-io`](https://github.com/eblocker/async-io) | Fork: concurrent native Ruby IO/socket wrappers. | Fork; last push Feb 2020. | Legacy Ruby dependency. |
| [`eblocker-async-redis`](https://github.com/eblocker/eblocker-async-redis) | Async-io based Redis connector (Ruby). | Last push Feb 2020. | Legacy Ruby dependency. |
| [`process-daemon`](https://github.com/eblocker/process-daemon) | Fork: Ruby daemon helper class. | Fork; last push Feb 2020. | Legacy Ruby dependency. |
| [`eblocker.github.io`](https://github.com/eblocker/eblocker.github.io) | Old organization home page (HTML). | Last push Jun 2019. | Legacy; archive candidate. |

### Data/list support

| Repository | Role | Observed state | Notes |
| --- | --- | --- | --- |
| [`ddg-tr-as-easylist`](https://github.com/eblocker/ddg-tr-as-easylist) | Fork converting DuckDuckGo Tracker Radar into EasyList format for tracking lists. | Fork; metadata last push Jan 2025; license `NOASSERTION` in metadata. | Used as data source for filter lists (`eblocker-docs` references filter id 5 for DDG filter); verify license/provenance before distribution. |

Count check (excluding the noted non-repo module row): 26 repositories
total: 5 legacy Ruby stack repositories + 1 old home page + 1 DDG list fork
+ 19 core/tooling repositories (counting both Squid forks, `help`, and
`eblocker-apps`).

## 2. Dependency and pinning map

```
eblocker-parent 4.7.0 (eblocker, self-contained since JUnit 5 migration; 4.7.0 release preparation)
  ├── eblocker-icapserver 4.7.0
  │     ├── eblocker-crypto 2.9.7   (parent: eblocker-top 2.4.20)
  │     ├── eblocker-registration-api 2.7.9 (parent: eblocker-top 2.4.20)
  │     └── netty-icap 2.1.5
  ├── eblocker-certificate-validator 4.7.0 (uses eblocker-crypto; icapserver test-only)
  ├── eblocker-baseconfig 4.7.0
  └── eblocker-ui 4.7.0 (npm package version 4.7.0)
tools/license-server (standalone Go license service on the APT host, 4.6.11; included in 4.6.12, 4.6.13, 4.6.14 and 4.7.0)

Runtime packages (not Maven-pinned here):
  eblocker-squid (Squid fork), eblocker-coredns (0.9-14), eblocker-network-tools,
  eblocker-lists, eblocker-dyndns, eblocker-led, eblocker-bootstrap,
  eblocker-network-tools, tor, redis, openvpn, squid...
```

Observed pinning/drift issues **[verified in local checkouts/metadata]**:

* **Main vs. published library versions:** main (4.7.0 release preparation; published release `v4.6.14`) is `4.7.0` while
  `eblocker-crypto` is `2.9.7` and `eblocker-registration-api` is `2.7.9`,
  both built against `eblocker-top:2.4.20`. Independent version lines are
  expected; since `eblocker-parent` is self-contained, shared version/plugin
  updates from `eblocker-top` must be synced manually into the main repo.
* **`eblocker-lists` drift:** repo version `3.1.0` (application dependency
  `eblocker-icapserver:4.7.0` from the root reactor), hardcoded Jackson
  `2.12.1` and other older dependencies; main config has
  `eblocker-lists.pinning.version = 2.1.0` and `pin-eblocker-lists` /
  `unpin-eblocker-lists` scripts reference `01-eblocker-lists`. The exact
  apt-pin file creation/version is **[to verify]** (scripts move a file from
  `$(dirname $(mktemp -u))`, likely `/tmp`, into
  `/etc/apt/preferences.d/`; packaging/other tooling may create it).
* **UI package metadata:** `eblocker-ui/package.json` declares
  `"license": "EUPL-1.2"` and version `4.7.0`, matching the Maven version;
  legacy `bower.json` was removed during the Vue 3 migration.
* **Squid duplication:** `eblocker-squid` (active newer fork, Debian import)
  vs `squid` (older fork); docs still point to `squid`. Pick one as canonical.
* **Legacy forks:** `netty-icap`, `RestExpress` (now unused after the Jetty 12
  cutover), `async-dns`, `async-io`, `process-daemon` are forks with low/no
  recent activity; their upstream patch sets are not described in this repo.
  Document patches and review security maintenance (ADR-0003/0009).

## 3. Legacy / archive candidates

Proposals only — maintainers should confirm before archiving anything:

| Candidate | Rationale | Caution |
| --- | --- | --- |
| `eblocker-dns`, `async-dns`, `async-io`, `eblocker-async-redis`, `process-daemon` | Superseded Ruby DNS stack; eBlocker uses `eblocker-coredns` + `eblocker-dyndns` | Check whether older supported appliance images (Buster) still ship them. |
| `squid` | Duplicate older Squid fork | Confirm `eblocker-build`/package pipelines switched to `eblocker-squid`. |
| `eblocker.github.io` | Old static home page from 2019 | Low impact; archive with note. |
| `help` | 2022 knowledge base pipeline; current support content likely maintained elsewhere | Verify content pipeline before archiving. |
| `eblocker-led` | Last activity 2020; device LED service | Check whether current hardware still uses it (backend config expects port 9000). |
| `eblocker-apps` | iOS app last commit 2020 locally (metadata push 2025); Android TODO | App store presence may still matter; verify before archiving. |
| `eblocker-certificate-validator` (not a repo) | — | Lives inside `eblocker`; no action. |

## 4. Ecosystem observations for modernization

* Only `eblocker`, `eblocker-parent`/`eblocker-top` and its libraries are
  built from this repository; Debian/VM images combine packages from many
  repos. Reproducible image builds need explicit commit/version pins for
  `eblocker-squid`, `eblocker-coredns`, `eblocker-network-tools`,
  `eblocker-lists`, `eblocker-dyndns` and `eblocker-led`.
* Multiple repos still target Debian Buster/Java 11 in docs/build scripts
  (`eblocker-docs/BuildPackages.md`, `eblocker-build` Tor targets); the
  appliance target is Debian Bookworm (bootstrap profiles), so docs/build
  scripts need a separate pass.
* `eblocker-docs` docs are older than this repository's new `docs/` set;
  this repo's docs are the source of truth for the main backend/UI and
  cross-reference ecosystem repos where verification was not possible here.
