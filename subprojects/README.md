# Subprojects

All 25 sibling eBlocker repositories are vendored here as source snapshots
(tracked files only, no `.git`, `target/` or `node_modules/`) so the whole
eBlocker project lives in one repository. Generated outputs of
`eblocker-lists/` stay excluded; `ddg-tr-as-easylist/` is imported in full
because its generated EasyList files are the repository's tracked content.

| Directory | Upstream repository | Branch | Imported commit | Notes |
| --- | --- | --- | --- | --- |
| `eblocker-lists/` | https://github.com/eblocker/eblocker-lists.git | develop | `89ccf20d12` | Filter/list package builder (EasyList, parental-control, malware, CAs, scriptlets). Generated `lists_src/` and `lists/` are build outputs and stay untracked; build with `tools/apt-server/refresh-eblocker-lists.sh`. Local Maven `settings.xml` with GitHub tokens excluded. |
| `eblocker-crypto/` | https://github.com/eblocker/eblocker-crypto.git | develop | `fe4bb98844` | Local changes (version 2.9.8, baseline local commit `fe4bb98`): `JSONCryptoHandler` maxStringLength fix for >20 MB encrypted caches; `PKI.getSubjectDN` caps the CN at 64 characters for long SNI hostnames while SAN retains the full name; regression tests added. `settings.xml` excluded. |
| `eblocker-top/` | https://github.com/eblocker/eblocker-top.git | develop | `dae741ad23` | Parent POM/dependency management. |
| `eblocker-registration-api/` | https://github.com/eblocker/eblocker-registration-api.git | develop | `0a1eb8cae1` | Registration/license API library. `settings.xml` excluded. |
| `eblocker-network-tools/` | https://github.com/eblocker/eblocker-network-tools.git | develop | `820a2000ca` | C tools (`arpread`/`arpwrite`, network helpers), Debian package source. |
| `eblocker-dyndns/` | https://github.com/eblocker/eblocker-dyndns.git | develop | `6badf63680` | eBlocker Mobile DynDNS. |
| `eblocker-bootstrap/` | https://github.com/eblocker/eblocker-bootstrap.git | develop | `ac7b0ffe90` | Debian bootstrap package sources. |
| `eblocker-build/` | https://github.com/eblocker/eblocker-build.git | main | `e7b889751d` | Image build assets (VM Ansible playbooks, Tor build scripts). Upstream-tracked private `license.key`/`license.cert` under `eblocker-vm/files/` were intentionally **not** imported; supply your own license files when running that playbook. |
| `eblocker-environment-simulator/` | https://github.com/eblocker/eblocker-environment-simulator.git | main | `f0fc307409` | Development simulator for eBlocker environment/Redis. |
| `eblocker-apps/` | https://github.com/eblocker/eblocker-apps.git | develop | `1ca5e5b538` | Mobile app sources. |
| `eblocker-docs/` | https://github.com/eblocker/eblocker-docs.git | master | `c8548903a7` | Upstream developer documentation. The in-tree `docs/` at the root is the modernized/new documentation set. |
| `help/` | https://github.com/eblocker/help.git | master | `2756d3f163` | Help/FAQ content sources. |
| `netty-icap/` | https://github.com/eblocker/netty-icap.git | master | `1dcfc33699` | ICAP protocol Netty fork. `settings.xml` excluded. |
| `RestExpress/` | https://github.com/eblocker/RestExpress.git | eblocker | `3f3ca4b3d9` | Archived legacy HTTP framework fork (no longer used after ADR-0009; see `docs/LEGACY.md`). `settings.xml` excluded. |
| `eblocker-coredns/` | https://github.com/eblocker/eblocker-coredns.git | develop | `5d5fc03db7` | Go DNS server. |
| `eblocker-squid/` | https://github.com/eblocker/eblocker-squid.git | eblocker/develop | `4e6eed57df` | Maintained Squid fork with Debian packaging (7.8-1+eblocker4, based on Squid 7.8). |
| `squid/` | https://github.com/eblocker/squid.git | eblocker/develop | `699f7aef2e` | Older Squid fork/upstream mirror (4.6). |
| `eblocker-dns/` | https://github.com/eblocker/eblocker-dns.git | develop | `fa0e85399e` | Archived legacy Ruby DNS component (see `docs/LEGACY.md`). |
| `eblocker-led/` | https://github.com/eblocker/eblocker-led.git | develop | `75863e8238` | Archived legacy Ruby LED component (see `docs/LEGACY.md`). |
| `async-dns/` | https://github.com/eblocker/async-dns.git | eblocker | `b6fc6d2c04` | Archived legacy Ruby async DNS library (see `docs/LEGACY.md`). |
| `async-io/` | https://github.com/eblocker/async-io.git | eblocker | `f0944e4def` | Archived legacy Ruby async I/O library (see `docs/LEGACY.md`). |
| `eblocker-async-redis/` | https://github.com/eblocker/eblocker-async-redis.git | develop | `28b3ce3588` | Archived legacy Ruby async Redis library (see `docs/LEGACY.md`). |
| `process-daemon/` | https://github.com/eblocker/process-daemon.git | eblocker | `2e7d13db4b` | Archived legacy Ruby process daemon/library (see `docs/LEGACY.md`). |
| `eblocker.github.io/` | https://github.com/eblocker/eblocker.github.io.git | master | `3778cb332e` | eBlocker website. |
| `ddg-tr-as-easylist/` | https://github.com/eblocker/ddg-tr-as-easylist.git | master | `cdafc57755` | Generated DuckDuckGo Tracker Radar EasyList data (~197 MB), imported in full. |

All 25 sibling repositories of the eblocker GitHub organisation are now
imported under `subprojects/`.

## Excluded credentials/secrets

* `settings.xml` files from individual subprojects are not included (they
  contained GitHub Packages credentials in the upstream checkouts). Use the
  repository root `settings.xml.example` / a local gitignored `settings.xml`
  or `EBLOCKER_MAVEN_SETTINGS` for Maven builds.
* `subprojects/eblocker-build/eblocker-vm/files/license.key` and
  `license.cert` are private license material and were not imported.
* Sample/test keys under `eblocker-crypto/src/test/resources/` are upstream
  test fixtures, not production secrets.

## Build notes

* Self-contained dependency install: `workflows/eblocker/build-dependencies.sh`
  builds and installs `eblocker-top`, `netty-icap`, `eblocker-crypto` 2.9.8 and
  `eblocker-registration-api` from `subprojects/` into the local Maven
  repository. No GitHub Packages token or `settings.xml` is needed.
* Root main project: `mvn -B -DskipTests clean install` (JDK 21) or
  `workflows/eblocker/build-eblocker-packages.sh` (runs the dependency install
  and the root install automatically).
* `eblocker-lists` now depends on `eblocker-icapserver:4.6.13` built from the
  root reactor (not the historical `3.1.0` artifact). Build it after a root
  `install` with `workflows/lists/build-eblocker-lists-deb.sh` (CI/daily
  release) or `tools/apt-server/refresh-eblocker-lists.sh` (local APT publish).
* Native external packages are built with
  `workflows/eblocker/build-external-packages.sh` (coredns needs Go >= 1.27.5;
  network-tools and squid must be built on Debian 12/bookworm).
* Maven settings are optional (`EBLOCKER_MAVEN_SETTINGS`, gitignored local
  `settings.xml`, or none); the old `.mvn/maven.config` files referencing
  missing `settings.xml` files were removed.
* `ddg-tr-as-easylist/` is imported in full (~197 MB of generated EasyList
  data); see `docs/MONOREPO.md`.
