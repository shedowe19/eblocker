# Subprojects

All sibling eBlocker repositories are vendored here as source snapshots
(tracked files only, no `.git`, `target/`, `node_modules/` or generated list
data) so the whole eBlocker project lives in one repository.

| Directory | Upstream repository | Branch | Imported commit | Notes |
| --- | --- | --- | --- | --- |
| `eblocker-lists/` | https://github.com/eblocker/eblocker-lists.git | develop | `89ccf20d12` | Filter/list package builder (EasyList, parental-control, malware, CAs, scriptlets). Generated `lists_src/` and `lists/` are build outputs and stay untracked; build with `tools/apt-server/refresh-eblocker-lists.sh`. Local Maven `settings.xml` with GitHub tokens excluded. |
| `eblocker-crypto/` | https://github.com/eblocker/eblocker-crypto.git | develop | `fe4bb98844` | Local commit `fe4bb98` (version 2.9.8): `JSONCryptoHandler` maxStringLength fix for >20 MB encrypted caches + regression test. `settings.xml` excluded. |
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
| `RestExpress/` | https://github.com/eblocker/RestExpress.git | eblocker | `3f3ca4b3d9` | Legacy HTTP framework fork (no longer used after ADR-0009). `settings.xml` excluded. |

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

* Root main project: `mvn -o -B -DskipTests clean package` (JDK 21) or
  `workflows/eblocker/build-eblocker-packages.sh`.
* `eblocker-crypto` 2.9.8 must be installed locally before building the root
  project (`mvn -o -B -DskipTests install` in `subprojects/eblocker-crypto`); the
  build script does this automatically.
* `eblocker-lists`: `tools/apt-server/refresh-eblocker-lists.sh` builds and
  publishes the list package (uses `subprojects/eblocker-lists` by default).
* Optional Maven offline mode requires the local `~/.m2` cache to contain the
  upstream GitHub Packages artifacts (`eblocker-icapserver:3.1.0` for lists,
  etc.); with network/credentials use a local `settings.xml`.
