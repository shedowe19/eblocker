# GitHub Repository, Actions and Releases

Date: 2027-01-02 (4.7.0 release preparation on `release/4.7.0`, base main
`ee5e71ae`, version bump `4.6.14` → `4.7.0`; published snapshot remains
`v4.6.14`; no new 4.7.0 VM/RPi images, latest VM 4.6.4, latest RPi 4.6.8;
previous: 2026-12-31 updated: 4.6.14 final hotfix release `v4.6.14`, tag object
`55d1fb47…` → merge `f033ec54`, Release ID `505269868`, 42 assets,
249,449,142 B, SHA256SUMS `cd181d67…ea1b`, `Release packages` run
`52953828081` success Attempt 1, 12m06s, APT sync `v4.6.14` with 505 checks
OK, VM106 live **65/65 PASS** with DEFECT-1 fixed live; 4.6.13 final release
`v4.6.13`, tag object `d7849c74…` → merge `1b4644b5`, Release ID `505189937`,
42 assets, 249,468,388 B, SHA256SUMS `52c01c57…5678`, `Release packages` run
`52942846949` success Attempt 1, 12m15s, APT sync `v4.6.13` 505 checks OK
attempt 1 in 20 s, VM106 live **61/65 PASS** with 4 FAIL = DEFECT-1 device
export fixed in 4.6.14; project version `4.7.0` (prep); no new
4.6.14/4.6.13/4.6.12 or 4.7.0 images; 4.7.0 prep and 4.6.13/4.6.12 prep history and 4.6.11, 4.6.10,
4.6.9, 4.6.8, 4.6.7, 4.6.6, 4.6.5, 4.6.4 historical).
The eBlocker monorepo
is hosted as a public GitHub repository:

* Repository: `https://github.com/shedowe19/eblocker` (`origin`)
* Branch: `main`

All build inputs live in this repository: the modernized main project at the
root plus all 25 former sibling repositories under `subprojects/`. No GitHub
Packages credentials, `settings.xml`, PAT, private license files or generated
list data are required to build.

## Self-contained builds

The upstream build relied on prebuilt `org.eblocker` artifacts from GitHub
Packages and a `settings.xml` with a token. In this monorepo these artifacts
are built from source first:

| Artifact | Built from | Built by |
| --- | --- | --- |
| `org.eblocker:eblocker-top:2.4.20` | `subprojects/eblocker-top` | `workflows/eblocker/build-dependencies.sh` |
| `org.eblocker:netty-icap:2.1.5` | `subprojects/netty-icap` | `workflows/eblocker/build-dependencies.sh` |
| `org.eblocker:eblocker-crypto:2.9.8` | `subprojects/eblocker-crypto` | `workflows/eblocker/build-dependencies.sh` |
| `org.eblocker:eblocker-registration-api:2.7.9` | `subprojects/eblocker-registration-api` | `workflows/eblocker/build-dependencies.sh` |
| App packages (`4.7.0.<timestamp>`) | repository root; includes statically cross-built `eblocker-tls-forwarder` and `eblocker-quic-proxy` `amd64`/`arm64` Go binaries | `workflows/eblocker/build-eblocker-packages.sh` |
| `eblocker-lists` (`3.1.0~daily+<timestamp>`) | `subprojects/eblocker-lists` | `workflows/lists/build-eblocker-lists-deb.sh` |
| `eblocker-coredns` (`amd64`/`arm64`), `eblocker-network-tools`, `eblocker-squid`, `eblocker-squid-common` | `subprojects/*` | `workflows/eblocker/build-external-packages.sh` (CI: native `amd64` on `ubuntu-latest`, native `arm64` on `ubuntu-24.04-arm`) |
| `eblocker-network-tools`, `eblocker-squid` (`arm64`) | `subprojects/*` | `workflows/eblocker/build-external-arm64.sh` (local QEMU fallback; CI no longer uses it) |

Notes:

* The old `.mvn/maven.config` files that pointed to excluded `settings.xml`
  files were removed from the subprojects. Maven settings are optional
  (`EBLOCKER_MAVEN_SETTINGS`, gitignored local `settings.xml`, or none).
* `subprojects/eblocker-lists` now depends on `eblocker-icapserver:4.7.0`
  (built from this repository) instead of the historical `3.1.0` artifact.
  The lists sources were adapted for the current dependencies (JAXB
  dependencies, SLF4J 2 / Log4j 2.26.1, `commons-lang3`, public
  `HostnameFilter`/`HashingFilter` constructors) and write atomic temp files
  next to their target to avoid cross-device rename failures.
* `workflows/eblocker/build-eblocker-packages.sh` runs the root `install`
  phase, so `eblocker-icapserver:4.7.0` is available to the lists builder.
  For CI/release set `EBLOCKER_DEB_OUTPUT_DIR=<dir>` and
  `EBLOCKER_SKIP_APT_PUBLISH=1`.
* Native packages must be built on Debian 12 (bookworm) for glibc
  compatibility; `eblocker-coredns` 0.9-14 is a static Go binary (Go >= 1.27.5,
  runtime dependencies `unbound`, `unbound-anchor` and `dns-root-data`) and is
  cross-built for `amd64` and `arm64` on the host. The release workflow builds
  amd64 network-tools/squid natively on `ubuntu-latest` and arm64
  network-tools/squid natively on `ubuntu-24.04-arm`, both in a
  `debian:bookworm` container (`workflows/eblocker/build-external-packages.sh`
  with `ARCH=amd64`/`ARCH=arm64`). GitHub-hosted private-repository runners
  only provide 2 vCPU/8 GB; a full Squid build plus `make check` under
  `qemu-user` would take many hours there, so the CI no longer emulates arm64.
  `workflows/eblocker/build-external-arm64.sh` remains available for local
  QEMU-based arm64 builds on hosts without an arm64 machine.
* The local `tools/apt-server/refresh-eblocker-lists.sh` remains available for
  manual/local list builds but requires the current `eblocker-icapserver:4.7.0`
  in `~/.m2` (run `workflows/eblocker/build-eblocker-packages.sh` or
  `mvn -DskipTests -pl eblocker-icapserver -am install` first).

## GitHub Actions workflows

| Workflow | Trigger | Purpose |
| --- | --- | --- |
| `.github/workflows/verify.yml` | push/PR to `main`/`master`/`develop`/`release/**` | pins Go 1.27.5 via `actions/setup-go` (explicit `go-version`, matching the `go 1.27.5` directive in all three Go modules), runs the C DHCP parser tests, `go test ./...` for `eblocker-tls-forwarder`, `eblocker-quic-proxy` and `tools/license-server` and `go test ./... -count=1` for `eblocker-coredns`, runs the shell CI helper tests (`tests/ci/test-release-assets.sh`, `test-coredns-version.sh`, `test-squid-boot-race.sh`, `test-quic-proxy-unit.sh`, `test-security-hardening.sh`, `test-developer-scripts.sh`), builds the subproject Maven dependencies, runs `mvn verify` (backend/UI tests, cross-builds amd64+arm64 TLS forwarder and QUIC proxy binaries into the icapserver package), verifies the package contents, compiles `eblocker-lists` against the current icapserver, and writes a compact test summary to the job summary (no workflow artifacts are uploaded) |
| `.github/workflows/release.yml` | push of tags `v*`, manual `workflow_dispatch` | builds amd64+arm64 release assets: the four app packages, `eblocker-lists` with fresh lists and `eblocker-squid-common` (`all`), `eblocker-coredns` (`amd64`/`arm64`), `eblocker-network-tools`/`eblocker-squid` (`7.8-1+eblocker4`) for `amd64` (native `ubuntu-latest`) and `arm64` (native `ubuntu-24.04-arm`) in a Debian 12 container with cached native `.deb` results, plus the 29 Debian Bookworm security backport packages (Unbound 1.26.3, Tor 0.4.9.18, OpenSSH 10.7p2, amd64+arm64) built/verified in disposable containers on native runners (`amd64` on `ubuntu-latest`, `arm64` on `ubuntu-24.04-arm`, no QEMU); transfers each build leg's `.deb` files via GitHub Actions artifacts (`app-lists`, `coredns`, `backports-amd64`/`arm64`, `native-amd64`/`arm64`, 7-day retention), downloads all artifacts in `publish`, verifies 41 `.deb` assets (7 `all` / 17 `amd64` / 17 `arm64`), creates `SHA256SUMS`, writes a release summary, creates/updates the target GitHub release when a tag is set (otherwise dry run), and then deletes all remaining `lists-*` releases and tags; no staging release/tag or separate cleanup job is used |
| `.github/workflows/lists-release.yml` | daily `00:00 UTC` schedule, manual `workflow_dispatch` | builds `eblocker-lists` with fresh upstream lists, publishes a `lists-<UTC timestamp>` release marked as latest, then deletes all older `lists-*` releases and tags so only the new release remains |

The former `deployPackage.yml` (which expected a manually published release
with a tag equal to the POM version and deployed Maven artifacts to GitHub
Packages) was removed; `release.yml` replaces it and needs no package token.

The former `codeql.yml`, `dependency-review.yml` and `osv-scanner.yml`
workflows were removed while the repository was private because they require
GitHub code scanning / dependency review, which were not available without
GitHub Advanced Security. They failed on every push and pull request for that
reason. Now that the repository is public, those security scans can be added
again.

Dependabot (`.github/dependabot.yml`) checks Maven, npm (`eblocker-ui`) and
GitHub Actions weekly. Only minor and patch updates are proposed automatically
and minor/patch updates are grouped into one pull request per ecosystem with
an open-PR limit of 3; major updates stay manual. The previously deferred
majors are now applied: JUnit Jupiter 6.1.3, Jakarta JAXB/JAX-WS 4
(`jaxb-impl` 4.0.10, `jaxws-ri` 4.0.5 with `jakarta.xml.ws.Holder`),
MockServer 9.4.1, Syntaxe 1.0, plexus-utils 4.3.0, and TypeScript 7.1.2
(installed as `@typescript/native` alongside the `@typescript/typescript6`
compatibility package that `vue-tsc` still requires for the TypeScript 6
programmatic API).

### Release assets

`release.yml` publishes 41 packages together with `SHA256SUMS`: the 12
eBlocker packages and 29 Debian Bookworm security backport packages. The
published 4.6.14 hotfix release uses the 41-package layout with CoreDNS
`0.9-13`, OpenSSH `1:10.7p2-1+deb12u0.eblocker1`, app packages
`4.6.14.20261231111111` and lists `3.1.0~daily+20261231111233`; the
published release set is `v4.6.14` (Release ID `505269868`, tag `v4.6.14`
object `55d1fb47…` → merge `f033ec54`, workflow `52953828081` success
12m06s, 42 assets = 41 `.deb` + `SHA256SUMS`, 249,449,142 B, `SHA256SUMS`
`cd181d67…ea1b`, 41/41 OK, APT sync 505 checks OK attempt 1 in 19 s, VM106
live 65/65 PASS, DEFECT-1 fixed live). The 4.7.0 release preparation moves
the release asset set to CoreDNS `0.9-14` (`strictrefuse` and windowed cache
bins) with project version `4.7.0`; no 4.7.0 assets are built in preparation.
The historical 4.6.13 release set is
`v4.6.13` (Release ID `505189937`, tag `v4.6.13` object `d7849c74…` → merge
`1b4644b5`, workflow `52942846949` success 12m15s, 42 assets, 249,468,388 B,
`SHA256SUMS` `52c01c57…5678`, 41/41 OK, APT sync 505 checks OK attempt 1 in
20 s, VM106 live 61/65 PASS with DEFECT-1 device export fixed in 4.6.14);
the historical 4.6.12 release set is `v4.6.12` (Release ID `505019748`, 42
assets, 249,346,108 B, `SHA256SUMS` `6a646b54…835c`, 41/41 OK, APT 505
checks, VM106 63/63 PASS); the historical
4.6.11 release set is `v4.6.11` (app packages `4.6.11.20261231043649`,
249,332,422 B, `SHA256SUMS` `a51e27d3…6113`, 41/41 OK); the historical
4.6.10 release set is `v4.6.10` (app packages `4.6.10.20261230164612`,
248,829,532 B, `SHA256SUMS` `9f7c4ebe…2959a`, 41/41 OK); the historical
4.6.9 release set as `v4.6.9`,
4.6.8 as `v4.6.8`, 4.6.7 as `v4.6.7`, 4.6.6 as `v4.6.6`, 4.6.5 as `v4.6.5`,
4.6.4 as `v4.6.4`, 4.6.3 as `v4.6.3`, each with 42 assets):

* `eblocker-baseconfig_<version>_all.deb`
* `eblocker-certificate-validator_<version>_all.deb`
* `eblocker-icapserver_<version>_all.deb`
* `eblocker-ui_<version>_all.deb`
* `eblocker-lists_3.1.0~daily+<timestamp>_all.deb`
* `eblocker-squid-common_7.8-1+eblocker4_all.deb`
* `eblocker-coredns_0.9-14_amd64.deb` / `_arm64.deb`
* `eblocker-network-tools_2.4.5_amd64.deb` / `_arm64.deb`
* `eblocker-squid_7.8-1+eblocker4_amd64.deb` / `_arm64.deb`
* Backports (Unbound `1.26.3-0+deb12u0.eblocker1`): `unbound`,
  `unbound-anchor`, `unbound-host`, `libunbound8`, `libunbound-dev`,
  `python3-unbound` for amd64 and arm64
* Backports (Tor `0.4.9.18-1+deb12u0.eblocker1`, OpenSSH
  `1:10.7p2-1+deb12u0.eblocker1`): `tor` and the seven OpenSSH packages
  (`openssh-client`, `openssh-common`, `openssh-server`,
  `openssh-sftp-server`, `openssh-tests`, `ssh`, `ssh-askpass-gnome`) for
  amd64 and arm64, plus `tor-geoipdb` (`all`). Debian filenames omit the
  OpenSSH epoch (`openssh-client_10.7p2-1+deb12u0.eblocker1_amd64.deb`)
  while control metadata retains `1:`.

The build jobs run in parallel without a separate prepare job:

* `app` pins Go 1.27.5 via `actions/setup-go` (caching the
  forwarder modules' `go.sum` files), runs the `eblocker-tls-forwarder` and
  `eblocker-quic-proxy` Go tests through
  `workflows/eblocker/build-eblocker-packages.sh`, builds the four
  application packages and `eblocker-lists` (`Architecture: all`), and
  verifies that `eblocker-icapserver` contains the static `amd64`/`arm64`
  TLS forwarder and QUIC proxy binaries, dispatchers and systemd units.
  Maven cross-builds both binaries from `eblocker-tls-forwarder/` and
  `eblocker-quic-proxy/` during `prepare-package` (Go >= 1.27.5,
  `CGO_ENABLED=0`).
* `coredns` pins Go 1.27.5 via `actions/setup-go` and builds
  `eblocker-coredns` (CoreDNS 1.15.0) for `amd64` and `arm64` on the host
  (`ARCH=amd64` and `ARCH=arm64`, with `make clean` between runs).
* `backports` is a matrix job (`fail-fast: false`) with `amd64` on
  `ubuntu-latest` and `arm64` natively on `ubuntu-24.04-arm` (no QEMU). It
  installs only the host packaging tools (`ca-certificates`, `curl`,
  `dpkg-dev`, `patch`), builds the Debian Bookworm backport packages per leg
  with `workflows/backports/build-bookworm-backports.sh --arch <arch>
  --package all` (15 `.deb` files each: 14 arch-specific plus `tor-geoipdb`
  as `Architecture: all`), and verifies them in disposable `debian:bookworm`
  containers with `workflows/backports/verify-bookworm-backports.sh --arch
  <arch>`. The `amd64` leg uploads all 15 `.deb` files as artifact
  `backports-amd64`; the `arm64` leg uploads only its 14 arch-specific
  packages (excluding `Architecture: all`) as artifact `backports-arm64` to
  avoid duplicate packages, contributing 29 backport `.deb` files in total.
* `native` is a matrix job that builds `eblocker-network-tools`,
  `eblocker-squid` and the single `Architecture: all` `eblocker-squid-common`
  in a Debian 12 (`debian:bookworm`) container: `amd64` on `ubuntu-latest`
  (including `eblocker-squid-common`) and `arm64` natively on
  `ubuntu-24.04-arm` (it removes `eblocker-squid-common_*_all.deb` before
  verification/upload because the `all` package comes from the `amd64` job).
  Both matrix legs install the same Build-Depends via `mk-build-deps` and call
  `workflows/eblocker/build-external-packages.sh` with
  `EBLOCKER_EXTERNAL_PACKAGES='network-tools squid'` and
  `ARCH=<matrix.arch>`; the full Squid test suite (`make check`) still runs on
  every cache miss. The Debian container installs `git`, `zstd` and
  `ca-certificates` (no `gh`/GitHub CLI is needed anymore); each leg uploads
  its validated `.deb` set as artifact `native-<arch>` (`native-amd64` has 3
  packages including `eblocker-squid-common`, `native-arm64` has 2).
* Native package caching: each matrix leg restores `release-assets` with
  `actions/cache/restore@v6` under the key
  `native-debs-<arch>-<sha256 of all files under subprojects/eblocker-network-tools
  and subprojects/eblocker-squid plus workflows/eblocker/build-external-packages.sh>-v1`.
  The key is computed in a shell step inside the container (`hashFiles()` is
  evaluated on the runner outside container jobs and cannot see the mounted
  workspace). On a cache hit the dependency-install and build steps are skipped (the
  verification and upload steps still validate the restored `.deb` set and
  upload it as the `native-<arch>` Actions artifact); on a miss the packages
  are built and saved with `actions/cache/save@v6` under the same key. Any source
  or build-script change produces a new key and therefore a full rebuild with
  tests. The fresh-list `eblocker-lists` package is intentionally never cached.
  Maven, npm and Go dependency caches remain enabled for the `app` and
  `coredns` jobs. Actions caches have a separate 10 GB quota and are not
  workflow artifacts.

#### Actions artifact job transfer and dry run

`release.yml` uses `actions/upload-artifact@v7` and
`actions/download-artifact@v8` (current major versions, 7-day artifact
retention) to transfer the built packages from parallel build jobs to
`publish`. No temporary staging draft release, staging tag, `prepare` job or
`cleanup` job is used.

* Permissions are least-privilege: top-level `contents: read`; build jobs
  (`app`, `coredns`, `backports`, both `native` matrix legs) only inherit
  `contents: read` for checkout and upload artifacts via the workflow runtime
  token; only `publish` has `contents: write` (release creation/update) and
  `actions: read` (artifact download metadata).
* `app` uploads its 5 `.deb` files (4 app packages + `eblocker-lists`) as
  artifact `app-lists`; `coredns` uploads the 2 `eblocker-coredns` packages as
  `coredns`; `backports` uploads 15 `.deb` files as `backports-amd64` and 14
  arch-specific files as `backports-arm64` (`tor-geoipdb` all is owned by
  amd64); `native` uploads 3 `.deb` files as `native-amd64` (including
  `eblocker-squid-common` all) and 2 as `native-arm64`. All uploads use
  `if-no-files-found: error`, `retention-days: 7` and regular `*.deb` paths.
  Build/verification output stays visible in the Actions job logs; no log
  files are uploaded as artifacts.
* `publish` (`needs: app, coredns, backports, native`) resolves and validates
  the target release tag (`GITHUB_REF_NAME` for a tag push, optional
  `inputs.release_tag` for `workflow_dispatch`; empty = dry run) and downloads
  all workflow artifacts with `actions/download-artifact@v8`
  (`merge-multiple: true`, `path: release-assets`). It runs
  `workflows/ci/verify-release-assets.sh` on the merged directory, preserving
  the strict validation: exactly **41** `.deb` files: 7 `_all.deb`
  (`eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver`, `eblocker-ui`, `eblocker-lists`,
  `eblocker-squid-common`, `tor-geoipdb`), 17 `_amd64.deb` and 17 `_arm64.deb`
  (three eBlocker native packages plus 14 backport pair packages: `unbound`,
  `unbound-anchor`, `unbound-host`, `libunbound8`, `libunbound-dev`,
  `python3-unbound`, `tor`, `openssh-client`, `openssh-common`,
  `openssh-server`, `openssh-sftp-server`, `openssh-tests`, `ssh`,
  `ssh-askpass-gnome`), one asset per package prefix, no duplicate
  package/architecture pairs, canonical filename/control match (epoch omitted
  from filename, retained in control) and no unexpected files or
  subdirectories. The script also restores the canonical
  `eblocker-lists_3.1.0~daily+...` filename if an alias with `.` instead of
  `~` is present, then writes a fresh `SHA256SUMS` and prints it to the job
  log. The publish job writes the asset/version/SHA-256 table and
  target/dry-run status to `GITHUB_STEP_SUMMARY`.
* If `target_tag` is set, `publish` creates or updates that release as before:
  existing `*.deb`/`SHA256SUMS` assets are removed on update, the complete
  41-package bundle plus `SHA256SUMS` is uploaded, and `--latest` is set (on
  update via `gh release edit --latest`, on create via `--latest`). After
  successful publication/update, the job deletes all remaining `lists-*`
  releases and tags (`gh release delete --yes --cleanup-tag`); the target
  release and all non-`lists-*` (`v*`) releases are left untouched. If
  `target_tag` is empty (manual dispatch with empty `release_tag`), it skips
  publication and the lists cleanup: the dry run still builds all packages,
  transfers them via the Actions artifacts, strictly verifies the 41-package
  set and prints the checksums in the job log; it creates no release and no
  tag.
* The Actions artifacts are kept for 7 days (short retention) and can be
  downloaded from the workflow run page; GitHub Release assets remain separate
  and are unaffected by artifact retention. The workflow never publishes a
  release or pushes a tag except for an explicit tag push `v*` or a non-empty
  `workflow_dispatch` `release_tag`.

#### Final 4.6.14 hotfix release (published snapshot; tag `v4.6.14` → `f033ec54`; released 2026-12-31)

Release `v4.6.14` (annotated tag object
`55d1fb475b81d7fbcc82dcb53e3d6e6303ce2ff5` dereferencing to merge commit
`f033ec54f43eca989fad1c65bb933e8e43154b48`, `Merge pull request #79`; parents
`3da3eaf6` + `e655ffe0`; export-fix PR #78 `0878e9ee`/merge `3da3eaf6`;
prep PR #79 `e655ffe0`/merge `f033ec54`; PR Verify `52950937247` success,
main Verify `52952316092` success Attempt 1; PR #78 PR Verify `52948492753`
success 4m31s, main Verify `52949209945` success 5m09s) is the latest
published release: GitHub Release ID `505269868`, title `eBlocker v4.6.14`,
latest, not draft/prerelease, created 2026-12-31T11:09:37Z, published
2026-12-31T11:21:41Z, **42 assets** (41 `.deb` + `SHA256SUMS`, total
249,449,142 B; `SHA256SUMS` 4,690 B SHA-256
`cd181d67f5f989b866dc7905da4c41c133e52e544f8b2d5d4f7a76214199ea1b`,
41/41 OK; DE/EN release notes 22,545 B, body replaced the workflow
auto-notes after publish with release ID/assets/timestamps unchanged, Full
Changelog `v4.6.13...v4.6.14`). `Release packages` workflow run `52953828081`
(`completed/success`, Attempt 1, 2026-12-31T11:09:40Z–11:21:46Z, 12m06s, all
seven jobs green including `Publish release assets`, triggered by push of
tag `v4.6.14`) built and published it. Canonical package set
`/var/lib/eblocker-vm/final-release-4.6.14/` (41 `.deb` + `SHA256SUMS`,
41/41 OK): app/UI/baseconfig/certificate-validator
`4.6.14.20261231111111`, lists `3.1.0~daily+20261231111233` (fresh mirror
build, 104 files, HaGeZi 5,613,722 / 2,808,399 B), CoreDNS `0.9-13`
unchanged (with `cachestats`), OpenSSH `1:10.7p2-1+deb12u0.eblocker1` (14
packages), Squid/-common `7.8-1+eblocker4`, network-tools `2.4.5`, 29
backports. After `v4.6.14` publish **0 `lists-*` releases and tags** remain
and **25 `v*` releases** exist (24 prior + v4.6.14), `v4.6.14` latest.
Content: device export hotfix (PR #78; raw `.noSerialization()` response,
non-conflicting `type` parameter `?type=csv|tsv|xlsx`, default CSV, unknown
400, strict `Format.fromString`, UI `?type=`, docs and 4.6.13 splash URL
text, real HTTP `DeviceExportHttpIntegrationTest`); all 4.6.13 contents
retained (CalimerO76 backlog PRs #65/#67/#69/#70/#72/#74, README #73,
CoreDNS `0.9-13` with `cachestats`, 4.6.12 docs finalization #71, 4.6.12
boot-time guard PR #62, 4.6.11 Developer Mode/license service); DE/EN
release notes 3 highlights linking `v4.6.14`. APT sync state
`tag=v4.6.14`/`requested_release=v4.6.14` (42 assets, 41 packages):
source/pool/canonical 41/41 byte-identical, 0 old entries, 24 stanzas/arch
(7 `all` + 17 arch-specific), **505 checks OK / 0 failures**, gpgv exit 0,
attempt 1 exit 0 in 19 s, 13 production key/APT source files,
`eblocker-apt.gpg` and the 4.6.13 canonical set (42/42) unchanged;
internal/LAN/external via public IP/SNI `37.221.92.10` HTTP 200
`verify=0` with 24 stanzas, 4× `Version: 4.6.14.20261231111111`, CoreDNS
`0.9-13`, lists `3.1.0~daily+20261231111233`, external `InRelease` gpgv exit
0; APT simulation `apt-get update` exit 0, 24/24 checks, install simulation
exit 0 (`0 upgraded, 234 newly installed`, 0 errors). Final VM106 live
verification with released packages: **65/65 PASS, 0 FAIL**
(`/var/lib/eblocker-vm/evidence/4.6.14/vm106-final/REPORT.md`):
Before-Baseline & APT Upgrade/Reboot 14/14 (exact 4.6.13 baseline before; 5
upgrades = four app packages `4.6.14.20261231111111` + lists
`3.1.0~daily+20261231111233`, 0 new/removed, CoreDNS stays `0.9-13` not in
APT history, binary SHA unchanged `a0987488…c976`, Corefile unchanged
`a4bf2a48…eb0c`, dpkg-list SHA `e9ed2a7f…5542`); Guard/Inactive Posture &
License Domain 8/8; **DEFECT-1 Export Fix Proof & 4.6.13 Feature Sanity
15/15** (CSV 200 `text/csv; charset=UTF-8` `devices.csv` 4,537 B, 19-column
header + 16×19 rows lossless vs devices API incl. 13 multi-IP devices, IPv6
order, comma vendor; TSV 200 `devices.tsv` 4,533 B 17×19 identical; XLSX 200
OOXML `devices.xlsx` 4,669 B valid ZIP/openpyxl sheet `Devices` 17×19;
default 200 CSV; `type=pdf` 400; old `format=csv` 400; no auth 401; POST
405; search/columns/page leave full 16-device export; UI CSV/TSV/XLSX
buttons downloaded real `devices.csv` 4,537 B / `devices.tsv` 4,533 B /
`devices.xlsx` 4,669 B without error notifications, search "OpenClaw" 1 row
shown but full 16 devices exported; 4.6.13 sanity: DNS cache info 200 + UI
flush, central rules `[]`/preview + tab, quick-help "percentage", events
search 100→78 + pagination, core smoke 7/7); UI 4.6.14/Message Center/Core
Smoke 11/11 (Splash EN+DE 3 highlights incl. DEFECT-1 hotfix, link
`v4.6.14`); Functional Regression 9/9; Final Cleanup & Verification 8/8
(final boot `b51eee1f-3275-4db4-bfb5-7b26053d8b4f`, counts 16/18/8/19/14/7,
`/etc/hosts` `5c2f3d2b…0616` and Corefile `a4bf2a48…eb0c` byte-identical,
both shadow root fields `!`, `apt list --upgradable` empty, 0 failed units,
10 core services `NRestarts=0`, 0 App/Journal ERROR, temp/PVE/host routes
clean; harness notes transparent: dynamic "Last online" cell, unique-ID
count, first runs preserved). **No new 4.6.14 VM/RPi images** (latest VM
image 4.6.4, latest RPi image 4.6.8; Pi off/not on site; `images/SHA256SUMS`
12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS` 4 lines, context
`SHA256SUMS` 4/4 unchanged; no 4.6.14 image entries). Prep checks at
release: Maven 3251 icapserver tests (0 failures/errors, 7 skipped) incl.
`DeviceExportHttpIntegrationTest` + 86 certificate-validator + baseconfig 0,
Vitest 760/760 in 60 files, vue-tsc + five SPAs, Go license-server 129 PASS
lines/`go vet`, CoreDNS Go tests 6 packages, CI release-assets 7/7,
developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid
boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8, shellcheck 0, config-reference
426 keys, markdown 74 files/313 links/0 missing; secret scan 0. PR #77 is
not merged and not part of 4.6.13/4.6.14. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md`.

#### Final 4.6.13 release (historical; released as v4.6.13; superseded by 4.6.14 hotfix; published 2026-12-31)

Release `v4.6.13` (annotated tag object `d7849c74…` dereferencing to merge
commit `1b4644b5aeb15c7719c2875dc47d19f340a41407`, `Merge pull request #76`;
prep PR #75 `release: prepare eBlockerOS 4.6.13`, commits `f70bae49`/`cf9a7265`,
merge `6b5f30fa`; CoreDNS `0.9-13` bump PR #76 `ad4d12b4`/merge `1b4644b5`;
PR Verify `52937937174` success, main Verify `52939496082` success Attempt
1; PR #76 PR Verify `52941302853` success, main Verify `52941985537` success
Attempt 1) was published as GitHub Release ID `505189937`, title
`eBlocker v4.6.13`, latest at the time, not draft/prerelease, published
2026-12-31, **42 assets** (41 `.deb` + `SHA256SUMS`, total 249,468,388 B;
`SHA256SUMS` 4,690 B SHA-256
`52c01c57aa3313967bfe80699a290d0879e580deb55d9415a6915578727e5678`,
41/41 OK; DE/EN release notes 35,388 B, Full Changelog
`v4.6.12...v4.6.13`). `Release packages` workflow run `52942846949`
(`completed/success`, Attempt 1, 12m15s, all seven jobs green) built and
published it. Canonical package set `/var/lib/eblocker-vm/final-release-4.6.13/`
(41 `.deb` + `SHA256SUMS`, 41/41 OK): app/UI/baseconfig/certificate-validator
`4.6.13.20261231095159`, lists `3.1.0~daily+20261231095310` (fresh mirror
lists, HaGeZi 5,613,722 / 2,808,399 B), **CoreDNS `0.9-13`** (new
`cachestats` plugin, `-plugins` lists `cachestats`; bumped because PR #70
added the plugin while the version was still `0.9-12`; `configupdater` now
writes `cachestats` before `cache`), OpenSSH `1:10.7p2-1+deb12u0.eblocker1`
(14 packages), Squid/-common `7.8-1+eblocker4`, network-tools `2.4.5`, 29
backports. After `v4.6.13` publish **0 `lists-*` releases and tags** remain
and **24 `v*` releases** exist (23 prior + v4.6.13); lists pruning (PR #68)
was already active for 4.6.12. Content: CalimerO76 backlog PRs
#65/merge `68139679`, #67/merge `5b619518`, #69/merge `c425cc9c`, #70/merge
`d0fa43ab`, #72/merge `4bd0e0ca`, #74/merge `c16376ee`; README rewrite
PR #73/merge `4401dddc`; 4.6.12 docs finalization PR #71/merge `0a01c286`;
all 4.6.12 contents retained (boot-time guard PR #62/merge `750bec2c`,
4.6.11 Developer Mode/license service PR #58/merge `2fbe6af4`, license-domain
PR #60/merge `3fd859b0`); the HaGeZi mirror hotfix PR #66 (from the first
4.6.12 release attempt `52912607028` failure on upstream HTTP 404) remains
included; DE/EN release notes 4 highlights linking `v4.6.13`. APT sync
state `tag=v4.6.13`/`requested_release=v4.6.13` (42 assets, 41 packages):
source/pool/canonical 41/41 byte-identical, 0 old entries, 24 stanzas/arch,
**505 checks OK / 0 failures**, gpgv exit 0, attempt 1 exit 0 in 20 s, 13
key/APT source files and the 4.6.12 canonical set unchanged; external via
`37.221.92.10` `InRelease` HTTP 200 `verify=0` + gpgv 0, `Packages` HTTP
200 `verify=0` with 4× `4.6.13.20261231095159`, CoreDNS `0.9-13`, lists
`3.1.0~daily+20261231095310`; simulation 24/24. Final VM106 live
verification with released packages: **61/65 PASS, 4 FAIL = DEFECT-1 device
export** (`/var/lib/eblocker-vm/evidence/4.6.13/vm106-final/REPORT.md`):
Before/APT/Reboot 14/14 (exact 4.6.12 baseline before; 6 upgrades = four
app packages + lists + **CoreDNS `0.9-12 → 0.9-13`**, 0 new/removed;
CoreDNS binary SHA `a0987488…c976`, `-plugins` lists `cachestats`; Corefile
`cachestats` line 13 before `cache` line 14 → `a4bf2a48…eb0c`; dpkg-list
SHA `59a0b727…b5f9`); Guard/Posture/License 8/8; New 4.6.13 Features 11/15
(DNS cache info PASS, central rules PASS, device export 4 FAIL =
DEFECT-1); UI 4.6.13 11/11 (Splash EN+DE 4 highlights + link `v4.6.13`,
Message Center, quick-help, events search 100→78 + pagination, columns
chooser + export buttons, core smoke 7/7); Functional Regression 9/9; Final
8/8 (VM stays on 4.6.13; final boot
`a1ec2b86-4076-45e7-a5f5-5f83f9da8c2f`, counts 16/18/8/19/14/7,
`/etc/hosts` `5c2f3d2b…0616`, Corefile `a4bf2a48…eb0c`, both shadow root
fields `!`, `apt list --upgradable` empty, 0 failed units, 10 core services
`NRestarts=0`, 0 App/Journal ERROR). **DEFECT-1 (fixed in 4.6.14):** GET
`/api/adminconsole/devices/export?format=csv|tsv|xlsx` → HTTP 400
`Requested representation format not supported: … Supported formats: json`;
without `format` → HTTP 500 `Document nesting depth (1001) exceeds
maximum`; UI CSV click 400 + error; root cause `Request.parseQueryString()`
copied `format` into headers, `WebServer.negotiateResponseMediaType()`
reserves `format`, route lacked `.noSerialization()` so ByteBuf was
Jackson-serialized; unit tests mocked fetch. **No new 4.6.13 VM/RPi images**
(latest VM image 4.6.4, latest RPi image 4.6.8; Pi off/not on site; no 4.6.13
image entries). Prep checks at release: Maven 3247 icapserver tests (0
failures/errors, 7 skipped, incl. `DeveloperBootGuardPackagingTest`/Calimer
tests) + 86 certificate-validator + baseconfig 0, Vitest 760/760 in 60
files, typecheck/five SPAs, Go license-server 129 PASS lines, CoreDNS Go
tests 6 packages, CI release-assets 7/7, developer-scripts 35/35,
security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC 6/6, helpers
8/8 + 8/8, shellcheck 0, config-reference 426 keys, markdown 313 links/0
missing. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913,release-apt,vm106-final,docs-final}/REPORT.md`.

#### 4.7.0 preparation (current preparation; unpublished; published snapshot remains `v4.6.14`; no release workflow, tag, GitHub Release or APT sync in prep)

The `release/4.7.0` preparation is based on `main` `ee5e71ae` and bumps the
project version `4.6.14` → **`4.7.0`** (POMs root/parent/baseconfig/
certificate-validator/icapserver/ui, UI `package.json`/`package-lock.json`,
`eblocker-lists` dependency on `eblocker-icapserver:4.7.0`). It is a feature
and hardening release: Tor strict mode (#92), Personal Firewall decision
transparency (#97), Doctor/device analysis (#98/#99), Developer statistics
hub and windowed DNS cache (#95/#96, CoreDNS `0.9-14` `strictrefuse`/
`dns_cache_bins`), WireGuard phases 1–4 (#93/#107), updater overhaul (#80),
diagnostics privacy (#102/#103), history archive/USB-verified factory reset
(#109/#134), HTTPS exception suggestions and v7 backup (#101), plus the
final hardening follow-ups (#205–#214) and Dependabot bumps (Maven Wrapper
`3.4.1`, enforcer `3.8.0`, zxing `3.6.0`, vite `8.4.6`, vue-tsc `3.4.5`).
DE/EN release notes/splash/message center target `4.7.0` (`v4.7.0`) with 3
highlights and link `https://github.com/shedowe19/eblocker/releases/tag/v4.7.0`,
Full Changelog `https://github.com/shedowe19/eblocker/compare/v4.6.14...v4.7.0`,
history 4.6.14/.../4.6.1; UI tests/fixtures updated with negative assertions
against stale 4.6.14 titles/links (suite **105 files / 1382 tests**).
Current-version references updated in `.github/ISSUE_TEMPLATE/bug_report.yml`,
`.github/workflows/release.yml`, `tests/ci/test-release-assets.sh` app fixture
`4.7.0.20270102000000`, `tests/ci/test-quic-proxy-unit.sh` comment,
`tools/vm/build-vm-image.sh` log text, workflow docs/scripts,
`subprojects/README.md`, `eblocker-icapserver/readme.md`, README/SECURITY/
artifacts/docs preparation updates. Prep checks: Maven 4682 icapserver tests
(0 failures/errors, 7 skipped) + 86 certificate-validator + baseconfig 0; UI
Vitest 105 files / 1382 tests, vue-tsc + five SPAs; Go license-server and
CoreDNS Go tests (6 packages); CI shell/helper suites incl.
`test-dhcp-log-hardening` 33 PASS; config reference 457 keys; VM106
follow-up live QA PASS with exact released 4.6.14 baseline restored. **No
new 4.7.0 VM/RPi images** (latest VM 4.6.4, latest RPi 4.6.8; Pi off/not on
site; no user image decision requested); no package/image build, release
workflow, tag, GitHub Release or APT sync in preparation; the published
snapshot remains `v4.6.14` (Release ID `505269868`, tag `v4.6.14` →
`f033ec54`). Evidence: `/var/lib/eblocker-vm/evidence/4.7.0/prep/`,
`/var/lib/eblocker-vm/evidence/qa-followups-final-vm106/REPORT.md`.

#### 4.6.14 preparation (historical preparation; final 4.6.14 release above; 47 files, +989/−594)

The `release/4.6.14` preparation is based on `origin/main` `3da3eaf6`
(Merge PR #78 `fix/device-export`, feature commit `0878e9ee`) and bumps the
project version to **`4.6.14`** (POMs root/parent/baseconfig/
certificate-validator/icapserver/ui, UI `package.json`/`package-lock.json`,
`eblocker-lists` dependency on `eblocker-icapserver:4.6.14`). It is a hotfix
for the 4.6.13 device-export regression (DEFECT-1): the export route is
registered with `.noSerialization()` (raw CSV/TSV/XLSX response) and reads
the non-conflicting `type` query parameter (`?type=csv|tsv|xlsx`, default
CSV, unknown -> HTTP 400; the HTTP server reserves `format` for media-type
negotiation), with strict `Format.fromString`, UI buttons using `?type=`,
updated docs and real HTTP `DeviceExportHttpIntegrationTest`. All 4.6.13
contents targeted by the 4.6.13 release remain included (CalimerO76 backlog
PRs #65/#67/#69/#70/#72/#74, README #73, 4.6.12 docs finalization #71,
CoreDNS `0.9-13` with `cachestats`). DE/EN release notes/splash/message
center target `4.6.14` (`v4.6.14`) with 3 highlights and 4.6.13/.../4.6.1
history. Prep commit `e655ffe0` (merge `f033ec54`; 47 files, +989/−594; PR
Verify `52950937247` success, main Verify `52952316092` success Attempt 1).
Prep checks: Maven 3251 icapserver tests (0 failures/errors, 7 skipped) + 86
certificate-validator tests + baseconfig 0, Vitest 760/760 in 60 files,
vue-tsc + five SPAs, Go license-server 129 PASS lines/`go vet`, CoreDNS Go
tests 6 packages, CI release-assets 7/7, developer-scripts 35/35,
security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC unit 6/6,
helpers 8/8 + 8/8, shellcheck 0 warnings, config-reference 426 keys,
markdown 74 files/313 links/0 missing, diff-check clean, secret scan 0. **No
new 4.6.14 VM/RPi images** (latest VM 4.6.4, latest RPi 4.6.8; Pi off/not
on site); no package/image build, release workflow, tag, GitHub release or
APT sync in prep; at prep time the published snapshot remained `v4.6.13`;
the final 4.6.14 release followed as described above. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.14/prep/REPORT.md`.

#### 4.6.13 preparation (historical preparation; final 4.6.13 release above; superseded by 4.6.14)

The `release/4.6.13` preparation is based on `origin/main` `c16376ee`
(Merge PR #74 `fix/calimer-3-ui-bugs`; includes PR #65/merge `68139679`,
PR #67/merge `5b619518`, PR #69/merge `c425cc9c`, PR #70/merge `d0fa43ab`,
PR #72/merge `4bd0e0ca`, 4.6.12 docs finalization PR #71/merge `0a01c286`
and the main README rewrite PR #73/merge `4401dddc`). It bumps the project
version to **`4.6.13`** (POMs root/parent/baseconfig/certificate-validator/
icapserver/ui, UI `package.json`/`package-lock.json`, `eblocker-lists`
dependency on `eblocker-icapserver:4.6.13`), also bumps `eblocker-coredns`
`0.9-12` -> `0.9-13` (Debian changelog `cachestats` plugin rebuild; CI
version fixtures and RPi expected version updated; later PR #76), and
prepares the CalimerO76 backlog contents: firewall/DNS/device-switch fixes,
backend data-quality fixes, backup/restore/factory-reset security incl.
reset gating and REST-01/02/03, UI features (device columns/export, personal
firewall recording, partially-blocked explanation, CoreDNS `cachestats` +
DNS cache info, events filter/pagination, embedded IPv6 section, 25
quick-help answers), central domain rules (device/user-list scope,
normalized preview, conflicts/protection requirements, atomic apply,
undo/restore, precedence over local rules, malware/parental never bypassed,
not yet in backup) and UI/table/navigation/a11y fixes (PR #74). All 4.6.12
contents are retained. DE/EN release notes/splash/message center target
`4.6.13` (`v4.6.13`) with 4 highlights and 4.6.12/.../4.6.1 history. Prep
PR #75 commits `f70bae49`/`cf9a7265`, merge `6b5f30fa`; PR Verify
`52937937174` success, main Verify `52939496082` success Attempt 1. Prep
checks: Maven 3247 icapserver tests (0 failures/errors, 7 skipped) + 86
certificate-validator tests + baseconfig 0, Vitest 760/760 in 60 files,
typecheck/five SPAs, Go license-server 129 PASS lines/`go vet`, CoreDNS Go
tests 6 packages, CI release-assets 7/7, developer-scripts 35/35,
security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC unit 6/6,
helpers 8/8 + 8/8, shellcheck 0 warnings, config-reference 426 keys,
markdown links 0 missing. **No new 4.6.13 VM/RPi images** (latest VM 4.6.4,
latest RPi 4.6.8; Pi off/not on site); no package/image build, release
workflow, tag, GitHub release or APT sync in prep; at prep time the
published snapshot remained `v4.6.12`; the final 4.6.13 release followed as
described above. The first 4.6.12 release build failure on upstream HaGeZi
HTTP 404 had been fixed by PR #66 (official mirror) before 4.6.13.
Evidence: `/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913}/REPORT.md`.

#### Final 4.6.12 release (historical for 4.6.13/4.6.14; published 2026-12-31)

Release `v4.6.12` (annotated tag object
`5f4749ae316f9326600c32786ff99190888f4367` dereferencing to merge commit
`e475fbdbff95d90805f0a883c170913a6362c693`, `Merge pull request #68`; parents
`cb3fea07` + `c1fb8b43`; prep PR #64 `1b0c7950`/merge `1a0a0d88`; hotfix
PR #66 `683a3c65`/merge `cb3fea07`; cleanup PR #68 `c1fb8b43`/merge
`e475fbdb`) is the latest published release: GitHub Release ID `505019748`,
title `eBlocker v4.6.12`, published 2026-12-31T06:56:15Z as latest, not
draft/prerelease, **42 assets** (41 `.deb` + `SHA256SUMS`, total
249,346,108 B; `SHA256SUMS` 4,690 B SHA-256
`6a646b54c09861fe87060dbc0e9c322aa4054c8091155f0e08f011b93b11835c`,
41/41 OK; release notes 28,731 B, Full Changelog `v4.6.11...v4.6.12`).
`Release packages` workflow run `52918479932` (`completed/success`, Attempt
1, 2026-12-31T06:48:04Z–06:56:22Z, 8m18s, all seven jobs green including
`Publish release assets`, triggered by push of tag `v4.6.12`) built and
published it. **First attempt failed:** run `52912607028` (12m38s) failed in
`Build eblocker-lists package with fresh lists` because upstream
`https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/pro.txt`
returned HTTP 404 (all five HaGeZi wildcard parental-control URLs also 404);
the other five build jobs were green, publish was skipped, no release was
created, no APT sync ran, and the old tag object `979c3bbe` on `1a0a0d88`
was deleted before any release existed. Hotfix PR #66 switched 7 HaGeZi URLs
to `https://hagezi-mirror.dnsbunker.org/...` (all 7 HTTP 200; pro.txt
5,609,993 B; lists package built fresh with 110 files, `hagezi-pro.txt_src`
5,609,993 B, `hagezi-tif-mini.txt_src` 2,782,999 B; PR Verify `52915468979`,
main Verify `52916100047` Attempt 2 after known flake; alternatives GitLab
raw 429, Codeberg unreachable, jsDelivr stale). Cleanup PR #68 prunes older
`lists-*` releases/tags on lists publish and all remaining `lists-*`
releases/tags after a product release (`v*`/target untouched, dry runs skip;
`test-release-assets.sh` 7/7; PR Verify `52916979378`, main Verify
`52917675694` Attempt 1); after `v4.6.12` publish **0 `lists-*` releases**
remain and **23 `v*` releases** exist (22 prior + v4.6.12). Canonical package
set `/var/lib/eblocker-vm/final-release-4.6.12/` (41 `.deb` + `SHA256SUMS`,
41/41 OK): app/UI/baseconfig/certificate-validator
`4.6.12.20261231064930`, lists `3.1.0~daily+20261231065039`, CoreDNS
`0.9-12`, OpenSSH `1:10.7p2-1+deb12u0.eblocker1` (14 packages), Squid
`7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports versions-equal to
4.6.11. APT sync state `tag=v4.6.12`/`requested_release=v4.6.12` (42
assets, 41 packages): source/pool/canonical 41/41 byte-identical, 0 old
entries, 24 stanzas/arch, **505 checks OK**, 0 failures, attempt 1 exit 0
in 19 s, gpgv/13 key/source files/`eblocker-apt.gpg`/4.6.11 canonical set
unchanged; external via `37.221.92.10` HTTP 200 `verify=0` with 24
stanzas/app `4.6.12.20261231064930`/lists `3.1.0~daily+20261231065039` and
`InRelease` gpgv exit 0, LAN/internal HTTP 200, simulation 24/24 with 234
newly installed. Final VM106 live verification with released packages:
**63/63 PASS, 0 FAIL** (Before-Baseline & APT Upgrade/Reboot 13/13;
Default Posture & License Domain 8/8; Tamper Test Inactive 3/3; Fail-Closed
Token Cases 4/4; Active Positive Test & Deactivation Hash Removal 7/7
including shadow root fields exactly `!`; UI 4.6.12/Message Center/Core
Smoke 11/11 raw default 3/3, Splash 3/3, Message Center 1/1, core smoke
7/7; Functional Regression 9/9; Final Cleanup & Verification 8/8; final
boot ID `60f5994d-3be9-4197-9e06-677876d2e38d`, dpkg-list SHA
`b124b18d…624f`, counts 16/18/8/19/14/7, Corefile `4ed8ecaa…44f8` and
`/etc/hosts` `5c2f3d2b…0616` byte-identical, modes OFF/false/OFF, 0 failed
units, 10 core services `NRestarts=0`, 0 App/Journal ERROR; defects none;
observations: before boot `c4d1761c…` exact 4.6.11 baseline/stale lists
candidate refreshed in step 2, 4.6.12 guard removes empty
`/etc/ssh/eblocker-developer` dir, harness-only corrections documented).
**No new 4.6.12 VM/RPi images** (latest VM image 4.6.4, latest RPi image
4.6.8; Pi off/not on site; `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS`
7/7, `artifacts/SHA256SUMS` 4 lines, context `SHA256SUMS` 4/4 unchanged; no
4.6.12 image entries). Prep checks at release: Maven 3176 icapserver tests
(0 failures/errors, 7 skipped) incl. `DeveloperBootGuardPackagingTest` 4
tests + 86 certificate-validator + baseconfig 0, Vitest 695/695 in 52
files, typecheck/five SPAs, Go license-server 129 PASS lines, CI
release-assets 7/7, developer-scripts 35/35, security-hardening 9/9, CoreDNS
4/4, Squid 8/8, QUIC 6/6, helpers 8/8 + 8/8, shellcheck 0,
config-reference 426 keys, markdown links 0 missing. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-hotfix/hagezi,release-apt,vm106-final,docs-final}/REPORT.md`
and `/var/lib/eblocker-vm/evidence/lists-release-cleanup/REPORT.md`.

#### 4.6.12 preparation (historical; final 4.6.12 release above; superseded for 4.6.13/4.6.14)

The `release/4.6.12` preparation is based on `origin/main` `34b058c0`
(Merge PR #63 `docs/4.6.11`; includes the boot-time Developer-Mode guard
merge `750bec2c`, PR #62, feature commit `3548c364`). It bumps the project
version to **`4.6.12`** (POMs root/parent/baseconfig/certificate-validator/
icapserver/ui, UI `package.json`/`package-lock.json`, `eblocker-lists`
dependency on `eblocker-icapserver:4.6.12`) and prepares the boot-time guard
`eblocker-developer-guard.service` (`Type=oneshot`,
`DefaultDependencies=no`, `After=local-fs.target
systemd-remount-fs.service`, `Before=sysinit.target ssh.service
ssh.socket`, `WantedBy=sysinit.target`, root outside the icapserver
sandbox) + `developer_boot_guard`/`developer_shadow_lock`: offline
`activation.json` verification with packaged root-owned
`developer-signing-public.pem` and `deviceId` (raw base64url
`eb1.<payload>.<signature>`, `v=1`, `kid=1`, non-empty `jti`, 64-byte
Ed25519 via `openssl pkeyutl -verify -rawin`), fail-closed lockdown
removing the root password hash from `/etc/shadow` and `/etc/shadow-`
(atomic `!`, owner/mode preserved), root/developer SSH keys/drop-in and
SSH stop/disable, active token no-op, hash-removing `developer_root_lock`
on deactivation/factory reset, known limit boot-time + manual unit start.
All 4.6.11 contents (Developer Mode/license service PR #58/merge `2fbe6af4`,
license-domain follow-up PR #60/merge `3fd859b0`) are retained. DE/EN
release notes/splash/message center target `4.6.12` (`v4.6.12`) with 3
highlights and 4.6.11 history. VM106 live verification of the guard (dev
build `4.6.11~dev20261231`) passed **33/33 PASS, 0 FAIL** with exact rollback
to the released 4.6.11 baseline. Prep checks: Maven `3176 icapserver tests
(0 failures/errors, 7 skipped) incl. DeveloperBootGuardPackagingTest (4
tests), 86 certificate-validator tests, baseconfig 0 tests`, Vitest 695/695
in 52 files, typecheck/five SPAs, Go license-server 129 PASS lines/`go vet`,
CI release-assets 6/6, developer-scripts 35/35, security-hardening 9/9,
CoreDNS 4/4, Squid boot-race 8/8, QUIC unit 6/6, helpers 8/8 + 8/8,
shellcheck 0 warnings, config-reference 426 keys, markdown links 0
missing. **No new 4.6.12 VM/RPi images** (latest VM 4.6.4, latest RPi
4.6.8; Pi off/not on site); no package/image build, release workflow, tag,
GitHub release or APT sync were performed in this prep step; at that time
the published snapshot remained `v4.6.11`. **The final 4.6.12 release
followed as the current published snapshot above** (tag `v4.6.12`, Release
ID `505019748`, 42 assets, APT 505 checks, VM106 63/63 PASS). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-hotfix/hagezi,release-apt,vm106-final,docs-final}/REPORT.md`
and `/var/lib/eblocker-vm/evidence/lists-release-cleanup/REPORT.md`.

#### Final 4.6.11 release (historical; superseded by 4.6.12/4.6.13/4.6.14; published 2026-12-31)

Release `v4.6.11` (annotated tag object
`494d79dfd3c57eaa84c541013a65789878232f16` dereferencing to merge commit
`204299e70309e2294184e40b941e6bff2424efd5`, parents `3fd859b0` +
`0d2cdcb8`, PR #61; prep commit `0d2cdcb8`; PR Verify run `52899775207`
success Attempt 1, main Verify run `52901017236` success Attempt 1) is the
latest published release: GitHub Release ID `504918617`, title
`eBlocker v4.6.11`, published 2026-12-31T04:45:51Z as latest, not
draft/prerelease, **42 assets** (41 `.deb` + `SHA256SUMS`, total
249,332,422 B; `SHA256SUMS` 4,690 B SHA-256
`a51e27d38cb5385039fc262cb07992ef905cbe56795350d83834fe18ffe26113`,
41/41 OK; release notes 29,099 B, Full Changelog `v4.6.10...v4.6.11`). The
Actions-artifact `Release packages` workflow run `52902391039`
(`completed/success`, Attempt 1, 2026-12-31T04:35:37Z–04:45:54Z, 10m17s,
all seven jobs green including `Publish release assets`, triggered by push
of tag `v4.6.11`) built and published it. Canonical package set
`/var/lib/eblocker-vm/final-release-4.6.11/` (41 `.deb` + `SHA256SUMS`,
41/41 OK): app/UI/baseconfig/certificate-validator
`4.6.11.20261231043649`, lists `3.1.0~daily+20261231043748`, CoreDNS
`0.9-12`, OpenSSH `1:10.7p2-1+deb12u0.eblocker1` (14 packages), Squid
`7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports versions-equal to
4.6.10. APT sync state `tag=v4.6.11`/`requested_release=v4.6.11` (42
assets, 41 packages): source/pool/canonical 41/41 byte-identical, 0 old
entries, 24 stanzas/arch, **505 checks OK**, 0 failures, attempt 1 exit 0
in 19 s, gpgv/13 key/source files/`eblocker-apt.gpg`/`final-release-4.6.10`
unchanged; external via `37.221.92.10` HTTP 200 `verify=0` bytes identical
with 24 stanzas/app `4.6.11.20261231043649` and `InRelease` gpgv exit 0,
LAN/internal HTTP 200, simulation 24/24 with 234 newly installed. Final
VM106 live verification with released packages: **72/72 PASS, 0 FAIL**
(Upgrade & Baseline 17/17; Default Posture & License Domain 8/8; Developer
Mode Activation/Features/Teardown 16/16; UI 4.6.11 11/11; Functional
Regression 9/9; Final Cleanup & Verification 11/11; 5 upgrades + 2 expected
new `openssh-server`/`openssh-sftp-server` from baseconfig Depends, 0
removals; final boot ID `1f1c2e60-7f48-4ef8-991d-e4e30c7ff6c0`, counts
16/18/8/19/14/7, Corefile `4ed8ecaa…44f8` and `/etc/hosts` `5c2f3d2b…0616`
byte-identical, 0 failed units, 10 core services `NRestarts=0`, 0
App/Journal ERROR; non-blocking 4 transient Squid journal ERROR during
regression mode toggle, final clean boot 0). **No new 4.6.11 VM/RPi images**
(latest VM image 4.6.4, latest RPi image 4.6.8; Pi off/not on site;
`images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS`
4 lines, context `SHA256SUMS` 4/4 unchanged; no 4.6.11 image entries).
Evidence:
`/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.
At 4.6.11 finalization main additionally carried the merged 4.6.12
boot-time Developer-Mode guard (PR #62 `feat(developer-mode): boot-time
root/SSH lockdown guard`, commit `3548c364`, merge `750bec2c`; CI Attempt 1
hit the known `tests/ci/test-squid-boot-race.sh` timing flake, Attempt 2
success; `DeveloperBootGuardPackagingTest` 4 tests, 3176 icapserver tests;
now part of the 4.6.12 release above with VM106 final 63/63).

#### 4.6.11 preparation (historical; final release above)

The `release/4.6.11` preparation is based on `origin/main` `3fd859b0`
(Merge PR #60 `fix/license-domain-url`, commit `fbcdb70a`; PR #58
`feat/developer-mode` merge `2fbe6af4`, parents `3bf8aa9c` + `7054dbe6`).
It bumps the project version to **`4.6.11`** (POMs root/parent/baseconfig/
certificate-validator/icapserver/ui, UI `package.json`/`package-lock.json`,
`eblocker-lists` dependency on `eblocker-icapserver:4.6.12`) and adds
Developer Mode plus the license service: Go `tools/license-server` (wired
into `verify.yml` Go tests), container `eblocker-license-server` on APT host
`10.0.17.83:18091`, standard license `FAMLFT` `WOL,BAS,PRO,FAM`, rotating
8-character developer key (HMAC-SHA256 current+previous 60 s step) on a
bcrypt-protected rate-limited admin page (`HttpOnly; Secure;
SameSite=Strict` cookie, no external assets), Ed25519-signed device-bound
activation token without expiry (`POST /license/api/v1/developer/activate`,
`GET /license/healthz`), no device registry/heartbeat/statistics/server-side
deactivation, fail-closed `DOCKER-USER` firewall allowing TCP 18091 only
from ShieldPM `10.0.17.138`; device activation stores `activation.json`
`0600` in `0700` under `/opt/eblocker-icap/developer`, verified offline,
survives reboots/updates, full teardown on deactivate/invalid token/factory
reset; Developer page tabs (Access, Logs & Debug, Services, Certificates,
Tools incl. DNS/system), allowlisted `developer_*` helpers via
`script_wrapper`, default SSH off/root locked/no host keys, browser web
console fixed 100x30 `/bin/login` PTY over Jetty WebSocket with one-time 30 s
ticket and 15 min idle. License-domain follow-up (PR #60): TLS-only ShieldPM
`location /license/` on the `10.0.17.138` and `apt-eblocker.clawsucht.eu`
vhosts, canonical external `https://apt-eblocker.clawsucht.eu/license/`,
`GET /license/` -> `302` `/license/admin`, LAN IP internal test/diagnostic
fallback only, temporary `/etc/hosts` entry `10.0.17.138
apt-eblocker.clawsucht.eu` for internal tests restored afterwards. Package
baselines unchanged: CoreDNS `0.9-12`, OpenSSH
`1:10.7p2-1+deb12u0.eblocker1` (14 packages), Squid/-common
`7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports. DE/EN release notes
link `v4.6.11` (`v4.6.10...v4.6.11`) with 3 highlights and history note for
4.6.10/.../4.6.1. Prep checks: Vitest 695/695 in 52 files, typecheck/five
SPAs, Maven `3172 icapserver tests (0 failures/errors, 7 skipped), 86 certificate-validator tests, baseconfig 0 tests`, Go license-server `go test ./...`/`go vet ./...`,
CI release-assets 6/6, developer-scripts 24/24, security-hardening 9/9,
CoreDNS 4/4, Squid boot-race 8/8, QUIC unit 6/6, helpers 8/8 + 8/8. **No new
4.6.11 VM/RPi images** (latest VM 4.6.4, latest RPi 4.6.8; Pi off/not on
site); no tag/push/GitHub release/package build/APT sync in this prep;
at preparation time the published snapshot remained `v4.6.10`. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.11/prep/REPORT.md`.

#### Final 4.6.10 release (historical; superseded by final 4.6.11 release)

Release `v4.6.10` (annotated tag object
`186880e995b0bedd0ba700d608de80328b3cf588` dereferencing to merge commit
`89321ba0993afc8ca6914d00a455ad256bb88589`, parents `4335b3b1` +
`35f2b235`, `main` = `89321ba0`) is the latest published release: GitHub
Release ID `504233110`, title `eBlocker v4.6.10`, published
2026-12-30T16:53:29Z as latest, not draft/prerelease, **42 assets** (41
`.deb` + `SHA256SUMS`, total 248,829,532 B; `SHA256SUMS` 4,690 B SHA-256
`9f7c4ebe659896a58ff47211c2f4f179598923fd65afed83d17e0ee42482959a`,
41/41 OK; notes 5,900 B, Full Changelog `v4.6.9...v4.6.10`). The
Actions-artifact `Release packages` workflow run `52794273972`
(`completed/success`, Attempt 1, 2026-12-30T16:42:07Z–16:53:33Z) built and
published it through all seven jobs including `Publish release assets`.
Canonical package set `/var/lib/eblocker-vm/final-release-4.6.10/` (41
`.deb` + `SHA256SUMS`, 41/41 OK): app/UI/baseconfig/certificate-validator
`4.6.10.20261230164612`, lists `3.1.0~daily+20261230164949`, CoreDNS
`0.9-12`, OpenSSH `1:10.7p2-1+deb12u0.eblocker1` (14 packages), Squid
`7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports. APT sync state
`tag=v4.6.10`/`requested_release=v4.6.10` (42 assets, 41 packages):
source/pool 41/41 byte-identical, 0 old entries, 24 stanzas/arch, **505
checks OK**, attempt 1 in 22 s, gpgv/keys/sources and TLS/simulation
green. Final VM106 live verification with released packages: **285/285
PASS, 0 FAIL** + 20/20 read-only final check (8 version upgrades + 1
same-version Squid reinstall = 9 APT entries, 0 new/removed, 3 reboots
24.2/24.2/24.0 s, 0 failed units, 10 core services `NRestarts=0`, CoreDNS
live binary equal to release, no sshd/port 22; categories: Upgrade/Baseline
21/21, Hardening/OpenSSH/Version-Hiding 34/34, DNS over TCP/53 + Localzones
22/22, network 57/57, UI 120/120 incl. E2E 22/22, cleanup/read-only 31/31;
baseline 16/18/8/19/14/7, Corefile `0451fb70…fc9f` exact, 0 app/journal
ERROR in final boot). **No new 4.6.10 VM/RPi images** (latest VM image
4.6.4, latest RPi image 4.6.8; Pi off/not on site, no Pi verification;
`images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS`
4 lines, context `SHA256SUMS` 4/4 unchanged; no 4.6.10 image entries).
Historical prep detail follows; evidence:
`/var/lib/eblocker-vm/evidence/4.6.10/{prep,release-apt,vm106-final,docs-final}/REPORT.md`
and `/var/lib/eblocker-vm/evidence/security-hardening-4610/`.

The `release/4.6.10` preparation is based on `origin/main` `4335b3b1`
(Merge PR #56 `feat/security-hardening-4610`; parents `5d2980d5` +
`c9cf88a1`; commits `0098e03d`, `11a81e2d`, `0c0fd626`, merge `c9cf88a1`).
It bumps the project version to **`4.6.10`** (POMs root/parent/baseconfig/
certificate-validator/icapserver/ui, UI package/lock, `eblocker-lists`
dependency on `eblocker-icapserver:4.6.10`), sets `eblocker-coredns` to
**`0.9-12`** (hardened unit + Unbound drop-in/hide-identity/version in
0.9-11, clean VM106-retest rebuild 0.9-12 without code changes, localzones
retained) and the OpenSSH backport to
**`1:10.7p2-1+deb12u0.eblocker1`** (14 amd64/arm64 packages, pinned
Debian-sid `openssh_10.7p2-1` sources); Squid/-common stay
`7.8-1+eblocker4`, network-tools `2.4.5`, and the 29 backports keep their
count with the OpenSSH version updated. Content: PR #56 security hardening
(ICAP loopback `icapBindAddress=127.0.0.1`, systemd profiles with documented
NNP-neutral `icapserver`/`script_wrapper` exception, `squid_reconfigure`
using `systemctl is-active/reload` + pidfile/service fallback, Squid
`httpd_suppress_version_string on`/`Server` deny and Unbound
`hide-identity`/`hide-version`, sysctl hardening; initial dev build failed
VM106 H1/H2/H3, fixed by `11a81e2d`, retest **140/140 PASS**) and OpenSSH
10.7p2 (VM106 **41/41 PASS**, only client/common, no sshd/port 22, rollback
to 10.6p2 PASS). DNS over TCP/53 for clients is merged from
`feat/dns-tcp-53-4610` (commits `d471cc9f`, `636c7869`, `aa645d9a`): NAT
mirrors UDP/53 to TCP/53 IPv4+IPv6, TC-bit/client retry and filter over TCP
work again, upstream TCP fallback stays separate, `/stats` only counts
localzones-plugin answers; VM106 dev **74/74 PASS**, rollback 4.6.9 clean
(limits: dynamic IPv6 host rules, `::1:53` boundary, tun33/Tor/VPN views
not live-tested). PR #56 CI was success on Attempt 2 (Attempt 1 hit the
known timing flake `tests/ci/test-squid-boot-race.sh` “wait helper timed out
too early (456 ms)”; rerun green, test not weakened). DE/EN release notes
link `v4.6.10` (`v4.6.9...v4.6.10`) with four highlights (security
hardening, OpenSSH 10.7p2, DNS over TCP/53, CoreDNS 0.9-12) and retain
4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents. Prep
checks: UI 608/608 in 48 files, typecheck/five SPAs, Maven 3028 icapserver
tests (7 skipped) + 86 certificate-validator, Go 110 PASS/build/race/vet, CI security-hardening/
release-assets/CoreDNS/Squid/QUIC, APT/updater/shell/YAML/link checks.
**No new 4.6.10 VM/RPi images** (latest VM image 4.6.4, latest RPi image
4.6.8; Pi off/not on site); out of scope: Debian Bookworm OpenSSL
(2026-01-26)/sudo/glibc/polkit fixes, RPi kernel 6.12.25 separately,
long-term `script_wrapper` helper split, H4 explicit forward proxy 3128
pre-existing intercept behavior. The preparation step itself performed no
push/tag/GitHub release/package build/APT sync/VM106/Pi change; the final
release, APT sync and VM106 verification followed as recorded above.
Evidence: `/var/lib/eblocker-vm/evidence/4.6.10/prep/REPORT.md` and
`/var/lib/eblocker-vm/evidence/security-hardening-4610/`.

#### Final 4.6.9 release (historical; published 2026-12-30; superseded by final 4.6.10 release)

Release `v4.6.9` (annotated tag object
`3b0a461b41d2d6dfa26bf3dd583ec2b26420fb06` dereferencing to merge commit
`8faeb36a115d472677273efdb96063d7ca20d82e`, parents `dd572fe5` +
`9147994a`, `main` = `8faeb36a`; Main Verify run `52702492857`
`completed/success` Attempt 1) is the latest published release: GitHub
Release ID `503581064`, title `eBlocker v4.6.9`, published
2026-12-30T07:36:28Z as latest, not draft/prerelease, **42 assets** (41
`.deb` + `SHA256SUMS`, total 248,211,496 B; notes 4,290 B, Full Changelog
`v4.6.8...v4.6.9`). The Actions-artifact `Release packages` workflow run
`52702502351` (`completed/success`, Attempt 1, 2026-12-30T07:23:13Z–
07:36:31Z) built and published it through all jobs including `Publish
release assets`. Canonical package set
`/var/lib/eblocker-vm/final-release-4.6.9/` (41 `.deb` + `SHA256SUMS`,
4,686 B, SHA-256
`a1bde57e8beb74ed4628340603dba520eb023832a8194236d6e39aa9c9d07c70`,
41/41 OK): app/UI/baseconfig/certificate-validator
`4.6.9.20261230072516`, lists `3.1.0~daily+20261230072917`, CoreDNS
`0.9-10` (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3, `localzones`
markers), Squid/-common `7.8-1+eblocker4`, network-tools `2.4.5`, 29
backports versions-equal. Content checks confirmed UI/JAR 4.6.9 and local
DNS zone markers, Dependabot #52 (Maven Wrapper 3.4.0/Maven 3.10.3, xz
1.13) and #53 (brotli 1.2.7 in TLS-forwarder binaries), and CI scripts
`coredns-version` 5/5, `release-assets` 6/6, `squid-boot-race` 7/7,
`quic-proxy-unit` 6/6. APT sync state `tag=v4.6.9`,
`requested_release=v4.6.9` (42 assets, 41 packages): source/pool 41/41
byte-identical, 0 old entries, 24 stanzas/arch, **502 checks OK**, gpgv/keys
13/13 unchanged, LAN-CA/ZeroSSL 5/5 HTTP 200 `verify=0`, Docker simulation
24/24; APT server container restored non-destructively with persistent
`nginx.conf` path (legacy container removed on user request). Final VM106
live verification with released packages: **245/245 PASS** + 15/15
read-only final check (6 upgrades, 2 reboots 25.8/24.2 s, 0 failed units,
10 services `NRestarts=0`, CoreDNS live binary = release
`626a69ee…8929`, QUIC UDP 3140, no sshd; regression 191/191, local DNS
zones 54/54; baseline 16/18/8/19/14/7; Corefile `0451fb70…fc9f` exact, only
new optional `localDnsZones=[]`). **No Pi verification** (off/not on site)
and **no new 4.6.9 VM/RPi images** (latest VM image 4.6.4, latest RPi
image 4.6.8; manifests/context unchanged 12/12, 7/7, 4/4). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.9/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.

The `release/4.6.9` preparation was based on `origin/main` `dd572fe5`
(`Merge pull request #54 from shedowe19/feat/local-dns-zones-ui`; contains
Dependabot PR #52 merge `93240c05`/commit `c8bf2dfe` and PR #53 merge
`2d4c27b0`/commit `94c8fa38`). PR #54 contains `301faa92` (CoreDNS
`localzones` plugin), `c8a1254a` (backend API/validation/backup/diagnostics),
`7eb0cd12` (`DnsBackupProvider` status re-apply fix and 401 app-context
alignment), `d605dbe5` (UI page), `7ea57cbe` (localized `lastError`, zone
display without trailing dot), `3e8fc920` (CoreDNS 0.9-10 CI fixtures/
defaults) and merge `bb20feaa`. It adds per-zone local DNS forwarding with
internal-target validation (`LOCAL_ZONE_*` codes), `DnsServerConfig.
localDnsZones`, admin API `/api/adminconsole/dns/config/local-zones`
GET/PUT, POST `.../test`, GET `.../stats` (Redis counters without device
names), GET `.../router`, backup validation, CoreDNS plugin ordering
(hosts→filterstats→domainfilter→template→localzones→cache→resolverstats→
forward), AD-bit clearing, per-rule/profile TTL cache/invalidation, Tor/VPN
`REFUSED` without permission, atomic Corefile reload/rollback and UI tab
`#!/dns/localzones` (DE/EN, six warnings, diagnostics, inline 13-type test,
confirmed DHCP-router suggestion, dark/mobile/a11y). Dependabot #52 updates
the Maven Wrapper and `org.tukaani:xz` to 1.13; #53 updates
`github.com/andybalholm/brotli` to 1.2.7. It bumps the project version to
`4.6.9` (POMs, UI package/lock, `eblocker-lists` dependency on
`eblocker-icapserver:4.6.9`) and **`eblocker-coredns` to `0.9-10`** (CoreDNS
1.15.0 / Go 1.27.5 / go-redis 9.6.3; Debian changelog top, RPi default,
CI fixtures/checks), while Squid/-common `7.8-1+eblocker4`, network-tools
`2.4.5` and the 29 backports stay unchanged; DE/EN splash/message-center
notes link `v4.6.9` and retain 4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/
4.6.1 contents. Local verification: UI 608/608 in 48 files, typecheck/five
SPAs PASS, Maven 3016 icapserver (7 skipped) + 86 certificate-validator, Go
109/109, CI helpers/APT/updater/shell/YAML/link checks (full log/report under
`/var/lib/eblocker-vm/evidence/4.6.9/prep/`). Feature/live evidence:
`/var/lib/eblocker-vm/evidence/local-dns-zones/` (VM106 dev-build
backend/API/DNS 11/12 with only the 403→401 contract alignment fixed, UI live
21/21, E2E via UI rule 8/8, persistence PASS, rollback 4.6.8 10/10). Known
platform-wide follow-ups (not 4.6.9 fixes): full backup import with
`includeKeys=true` loses the HTTP response through the pre-existing
SSL-context rebind (import completes; `includeKeys=false` HTTP 200) and
`UsersBackupProvider`/`importDevices` side effects (duplicate system users,
cleared device IPs). **No new 4.6.9 VM/RPi images** (latest VM image 4.6.4,
latest RPi image 4.6.8); Pi is unavailable and final VM106 live verification
with released packages passed **245/245** + 15/15 final check. CI note: main
Verify run `52694464896` on `2d4c27b0` failed in Attempt 1 at the known timing
flake `tests/ci/test-squid-boot-race.sh` (“wait helper timed out too early
489 ms”); Attempt 2 succeeded and PR #54 Verify `52698176498` succeeded (test
not weakened). The preparation step itself performed no push/tag/GitHub
release/package build/APT sync and changed no VM106/Pi; the final release
`v4.6.9`, APT sync and live verification followed as recorded above.
Evidence:
`/var/lib/eblocker-vm/evidence/4.6.9/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.

#### Validated Actions-artifact release (4.6.8, 2026-12-25; historical; superseded by 4.6.9)

Release `v4.6.8` (annotated tag object
`038d8a593943d21390bcff25b053cde9c670aceb` dereferencing to merge commit
`6fa2bc9f2ce6449804311a856a87987f3e57c856`, the `release/4.6.8` merge into
`main`; GitHub Release ID `496842622`, published latest on
2026-12-25T02:26:13Z, not draft/prerelease, 42 assets) was built and
published end-to-end by the Actions-artifact `Release packages` workflow:

* **Release run `51707922564`** (`Release packages`, tag `v4.6.8`; URL
  https://github.com/shedowe19/eblocker/actions/runs/51707922564) is
  `completed/success` (2026-12-25T02:15:54Z–02:26:18Z, Attempt 1) through all
  jobs and steps, including `Build app and lists packages`, `Build
  eblocker-coredns (amd64 + arm64)`, both native `network-tools`/Squid jobs,
  both Debian 12 security backports jobs and `Publish release assets`. Build
  legs uploaded short-lived Actions artifacts (7-day retention); `publish`
  validated exactly **41 `.deb`** (7 `all`, 17 `amd64`, 17 `arm64`) and
  published the release with `SHA256SUMS` (4,684 B, SHA-256
  `9a77a219c8e3a6b96320faf65503f7308e4177fb22c3069ec1726df645d4b6c9`;
  `sha256sum -c` 41/41 OK; 42 assets total 247,549,044 B). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.8/release-apt/REPORT.md`.
* **Release content:** app/UI/baseconfig/certificate-validator
  `4.6.8.20261225021754`, lists `3.1.0~daily+20261225022134` (GitHub hosts
  `3.1.0.daily+...` due to `~` normalization; canonicalized in
  `final-release-4.6.8/`), CoreDNS `0.9-9` amd64/arm64 rebuilt same version
  by the workflow (CoreDNS 1.15.0/Go 1.27.5/go-redis 9.6.3), network-tools
  `2.4.5` amd64/arm64, Squid/Squid-common `7.8-1+eblocker4`, 29 backports
  versions-equal to 4.6.7/4.6.6 and byte-identical to 4.6.4. Release notes
  were set (`eBlockerOS 4.6.8 – Shedowe Edition`, Full Changelog
  `v4.6.7...v4.6.8`, link `v4.6.8`, 3,618 B) with `gh release edit`; asset
  count/IDs/sizes/digests remained unchanged. Canonical package set
  `/var/lib/eblocker-vm/final-release-4.6.8/` (41 `.deb` + `SHA256SUMS`,
  41/41 OK). APT sync of `v4.6.8`: 41/41 `.deb` byte-identical between
  release, canonical set, source and pool; 24 stanzas per architecture,
  **502 checks OK**, 0 old entries, `gpgv` key
  `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA + ZeroSSL HTTP 200
  `verify=0`; attempt 1 had a CDN timeout, cron completed v4.6.8 and
  explicit attempt 3 set state `tag=v4.6.8`, `requested_release=v4.6.8`.
  Details in [APT_SERVER.md](APT_SERVER.md) and
  `/var/lib/eblocker-vm/evidence/4.6.8/release-apt/REPORT.md`.
* **Prep/local verification:** 597 UI tests in 47 files, typecheck, all five
  SPAs, Maven **2964 icapserver (7 skipped) + 86 certificate-validator =
  3050**, CI helper tests (release assets 6/6, CoreDNS 4/4, Squid 7/7, QUIC
  unit 6/6, summarize 8/8, unittest 8/8), APT tests, Go tests incl. race/vet,
  RPi auto-expand loop test and `git diff --check`
  (`/var/lib/eblocker-vm/evidence/4.6.8/prep/REPORT.md`). Feature evidence:
  `controlbar-url-display/REPORT.md` (PR #49) and
  `squid-missing-ct/REPORT.md` (PR #50). Live verification: VM 106
  **42/42 PASS** (Squid ACL fix 31/31 final / 32/32 dedicated, Controlbar
  49/49, archive 57/57, QUIC download 12/12, QUIC live 14/14, smoke 6/6,
  Missing-CA 18/18, E2E 20/1/0), Pi 4 **304/304 PASS** + E2E 20/1/0
  (Controlbar live 35/35, Squid ACL 32/32), RPi image **556 OK/0 FAIL** +
  auto-expand loop PASS (`evidence/4.6.8/{vm106-final,rpi-final,rpi-image-final}/REPORT.md`).
* **VM image:** **no 4.6.8 VM image was built** – stopped/deferred on
  explicit user instruction ("Bitte erstmal kein VM image build");
  `images/SHA256SUMS` remains unchanged 12 entries (VM 4.6.4/4.6.3/4.6.2/
  4.6.0), current VM image remains 4.6.4. A new 4.6.8 RPi image was built
  (`eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`, 1,070,427,660 B,
  SHA-256 `2920f1a6…63090`, standard kernel 6.12.25, no hardware boot);
  `rpi/SHA256SUMS` 7/7 OK.
* **Post-release state/open points:** Dependabot API reports one open
  low-severity alert (#71, `environment-simulator` go-redis; `main` pins
  v9.7.3, GitHub rescan/auto-close pending, not dismissed), 27 legacy alerts
  dismissed `not_used`, PR #37-fixed alerts auto-closed except #71; no
  Dependabot PR is open. Open follow-ups: 4.6.8 VM image deferred by user;
  RPi standard-kernel/base-OS `dist-upgrade` manual; global IPv6 E2E and
  Windows-PC tests external/manual; Squid template expansion stays in
  `icapserver`/`squid_reconfigure`; RPi hardware boot deferred (B8); QUIC
  tunnel/WebTransport limits documented; trademark/legal review operator
  point; Splash-Outro donation link remains. Docs/artifacts/context evidence:
  `/var/lib/eblocker-vm/evidence/4.6.8/docs-final/REPORT.md`.

#### 4.6.8 release preparation (historical; final release above)

The `release/4.6.8` preparation (base `main` `631fb156` = Merge PR #50;
contains PR #49) contains PR #49 (`9f06212c`; commits `eeaff768`, `f9c39dcb`,
`d0cbb250`): the Controlbar formats blocked request URLs readably, decoded
and structured (`eblocker-ui/src-vue/controlbar/utils/blockedUrlFormat.ts`,
`BlockedUrlParams.vue`, `FiltersMenu.vue`, `controlbar.css`): origin/path
prominent, parameter rows and fragments separate, URL decoding per
component/parameter, nested URL-encoded values such as `ddforward` decoded up
to two levels, values over 120 characters shortened with the full masked
value in `title`, and sensitive parameter names, JWT-like values, long
hex/Base64 tokens, path tokens, credentials and fragments masked as `••••`
before rendering so raw tokens never reach the DOM, `title`, `aria` or
screenshots; no new i18n keys; UI **597 tests in 47 files**, typecheck, five
SPAs and browser evidence (Light/EN, Dark/DE, Ads, no token leak, 0 errors).
PR #50 (`631fb156`; commit `db53299c`): the Squid `missing_content_type` ACL
in `squid.static` was quoted (`rep_mime_type "^$"`), which Squid 7.8 treated
as a file path (`Can not open file ^$ for reading`, empty ACL); no-Content-Type
responses therefore bypassed the download-protection gate on the Squid
RESPMOD fallback (e.g. `/no-ct/eicar`, `/no-ct/eicar.bin`). The unquoted
`rep_mime_type ^$` now matches missing/empty Content-Type; `download_response
any-of` and the dynamic allow stay unchanged (`STANDARD`/`STRICT` only,
`OFF` HTML-only); JUnit `SquidStaticConfigTest`/`SquidConfigControllerTest`
(incl. `downloadGateTogglesForStandardAndStrictAndStaysOffInOffMode`), Maven
**2964 icapserver tests (7 skipped) + 86 certvalidator**, and VM106 live
before/after **32/32 checks** (28 requests: `/no-ct/eicar`,
`/no-ct/eicar.bin`, `/no-ct/eicar.com`, `text/plain`, octet-stream,
attachment, `.com`, EICAR ZIP and `secure.eicar.org/eicar.com` blocked;
harmless downloads/8 MiB+ video unchanged; `OFF` HTML-only; baseline
restored, Pi unchanged). It bumps the project version to `4.6.8`
(`4.6.8.<timestamp>` app packages, `eblocker-lists` dependency
`eblocker-icapserver:4.6.8`), keeps Squid/-common `7.8-1+eblocker4`,
CoreDNS `0.9-9` (the release workflow reads it from the Debian changelog),
network-tools `2.4.5` and the 29 backports unchanged, and updates DE/EN
release notes/splash/message center to link `v4.6.8` (Full-Changelog
`v4.6.7...v4.6.8`) with PR #49, PR #50 and the history note that 4.6.7
(download gate, Controlbar details), 4.6.6 (WebSocket/WebTransport handshake
fix) and 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included. CI/local
fixtures and VM/RPi defaults use `4.6.8`/`7.8-1+eblocker4`/`0.9-9`;
`verify-release-assets.sh` still enforces the CoreDNS changelog version and
the 41-package asset set. That prep step did not run a workflow, tag/release,
package build, APT sync or change VM106/Pi. Open follow-ups remain: RPi
standard-kernel/base-OS updates manual, real global IPv6 E2E and Windows PC
testing external/manual, Dependabot alert #71 rescan pending (`main` already
pins go-redis 9.7.3), Squid template expansion stays in `icapserver`/
`squid_reconfigure`, hardware boot of a new RPi image is deferred (B8), and
QUIC tunnel payload/WebTransport limits remain documented limits. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.8/prep/REPORT.md`,
`/var/lib/eblocker-vm/evidence/4.6.8/controlbar-url-display/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.6.8/squid-missing-ct/REPORT.md`.

#### 4.6.7 release preparation and final release (historical; published)

The `release/4.6.7` preparation (base `main` `212e721c` = Merge PR #48;
contains PR #47) contains PR #47 (`72599a33`, `01f01956`): download protection now gates
responses through Squid RESPMOD even without a `Content-Type` header, with
`text/plain`, `Content-Disposition: attachment` and dangerous/archive/
document URL suffixes (`squid.static` ACLs `missing_content_type`,
`content_disposition_attachment`, `download_extension` and
`download_response`; dynamic `adaptation_access ... allow download_response`
only while download protection is `STANDARD`/`STRICT`; `OFF` stays
HTML-only; `text/plain` and download content-type aliases in Squid
mimetypes; mode changes rewrite `squid.conf` and reload Squid).
`eblocker-quic-proxy` matches the candidate set over QUIC/HTTP3
(missing/empty `Content-Type`, `text/plain`, download/archive/document/
dangerous MIME types, `Content-Disposition: attachment`, dangerous/archive/
document URL suffixes; bounded by `-max-icap-body`, large media streaming,
ICAP errors fail closed, tunnel/CONNECT paths unchanged). EICAR test files
including real `secure.eicar.org/eicar.com`, archives and documents are
inspected. It bumps the project version to `4.6.7` (`4.6.7.<timestamp>` app
packages, `eblocker-lists` dependency `eblocker-icapserver:4.6.7`), keeps
Squid/-common `7.8-1+eblocker4`, CoreDNS `0.9-9` (no CoreDNS change; the
release workflow reads it from the Debian changelog), network-tools `2.4.5`
and the 29 backports unchanged, and updates DE/EN release notes/splash/
message center to link `v4.6.7` (Full-Changelog `v4.6.6...v4.6.7`) with the
download-protection fix and PR #48 (accessible Controlbar Tracker/Ads
domain rows expanding to exact blocked request URLs, keyboard, dark/light;
UI-only, no backend change) and no further changes; all
4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included. CI/local fixtures and VM/RPi
defaults use `4.6.7`/`7.8-1+eblocker4`/`0.9-9`; `verify-release-assets.sh`
still enforces the CoreDNS changelog version and the 41-package asset set.
That prep step did not run a workflow, tag/release, package build, APT
sync or change VM106/Pi. Open follow-ups remain: RPi standard-kernel/
base-OS updates manual, real global IPv6 E2E and Windows PC testing
external/manual, Dependabot alert #71 rescan pending (`main` already pins
go-redis 9.7.3), Squid template expansion stays in `icapserver`/
`squid_reconfigure`, hardware boot of a new RPi image is deferred (B8), and
QUIC tunnel payload/WebTransport limits remain documented limits. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.7/prep/REPORT.md`,
`/var/lib/eblocker-vm/evidence/4.6.7/download-gating/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.6.7/controlbar-details/REPORT.md`.

**Final release followed:** tag `v4.6.7` (annotated tag object
`646449750b1a80c45810b2a658519f54e32e78b8`) on merge
`cc1e60f3c3260fa8bfd08d4a9cf35c043b4239ad`; GitHub Release ID `496773484`,
42 assets = 41 `.deb` + `SHA256SUMS` (`9ab47e57…`), Release packages run
`51695314761` `success`; app/UI/baseconfig/certificate-validator
`4.6.7.20261225003923`, lists `3.1.0~daily+20261225004323`, CoreDNS
`0.9-9`, Squid/-common `7.8-1+eblocker4`, network-tools `2.4.5`, 29
backports; APT sync 502 checks (41/41 byte-identical). VM106 final passed
42/43 (the single FAIL was the quoted `missing_content_type` ACL, fixed by
PR #50 in 4.6.8), Pi 4 live passed 289/289 + E2E 20/1/0; no 4.6.7 VM or RPi
image was built. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.7/{prep,release-apt,vm106-final,rpi-final,download-gating,controlbar-details}/REPORT.md`.

#### 4.6.6 release preparation and final release (historical; published)

The `release/4.6.6` preparation (base `main` `3ad9284e` = Merge PR #46)
contains PR #46 (`6bb07287`, `73cf2044`): WebSocket/WebTransport handshakes
through the real eBlocker ICAP were fixed in `eblocker-icapserver` (unchanged
empty CONNECT/HTTP-200 upgrade responses again return `204 No Content`
instead of `200` + `Content-Length: 0`; non-empty responses keep their `200`
replacement path) and `eblocker-quic-proxy` (an equivalent ICAP `200`
response is accepted as unchanged only when status, body and all end-to-end
headers exactly match the submitted handshake; any deviation remains a
fail-closed policy replacement; normal client/peer tunnel closes and
deadlines are no longer logged as errors). It bumps the project version to
`4.6.6` (`4.6.6.<timestamp>` app packages, `eblocker-lists` dependency
`eblocker-icapserver:4.6.6`), keeps Squid/-common `7.8-1+eblocker4`, CoreDNS
`0.9-9` (no CoreDNS change; the release workflow reads it from the Debian
changelog), network-tools `2.4.5` and the 29 backports unchanged, and
updates DE/EN release notes/splash/message center to link `v4.6.6`
(Full-Changelog `v4.6.5...v4.6.6`) with the handshake fix and no further
changes; all 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included.
CI/local fixtures and VM/RPi defaults use `4.6.6`/`7.8-1+eblocker4`;
`verify-release-assets.sh` still enforces the CoreDNS changelog version and
the 41-package asset set. That prep step did not run a workflow,
tag/release, package build, APT sync or change VM106/Pi. Open follow-ups
remain: RPi standard-kernel/base-OS updates manual, real global IPv6 E2E and
Windows PC testing external/manual, Dependabot alert #71 rescan pending
(`main` already pins go-redis 9.7.3), Squid template expansion stays in
`icapserver`/`squid_reconfigure`, and hardware boot of a new RPi image is
deferred (B8). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.6/prep/REPORT.md`.

**Final release followed:** tag `v4.6.6` (annotated tag object
`7c60b09aa65bc493c5da241c2e7576794a621406`) on merge
`d23a77b721b39b45499a2e71215e90e8dc720573`; GitHub Release ID `496713417`,
42 assets = 41 `.deb` + `SHA256SUMS` (`391c960b…`), Release packages run
`51684008394` `success`; app/UI/baseconfig/certificate-validator
`4.6.6.20261224231230`, lists `3.1.0~daily+20261224231603`, CoreDNS
`0.9-9`, Squid/-common `7.8-1+eblocker4`, network-tools `2.4.5`, 29
backports; APT sync 502 checks (41/41 byte-identical); PR #46 was verified
by JUnit 5/Go tests and a temporary VM106 live swap with baseline restored.
No 4.6.6 images were built. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.6/{prep,release-apt,quic-ws-fix}/REPORT.md`.

#### 4.6.5 release preparation and final release (historical; published)

The `release/4.6.5` preparation (base `main` `f89a1b5b`, merge of PR #45)
includes PR #39 (`f383d8f1`, npm minor/patch group: Vite 8.4.5, vue-tsc
3.4.4), PR #40 (`32125660`, maven-source-plugin 3.5.0), PR #42 (`0c60ea5d`,
Squid first-boot timeout hardening: wait-for-certvalidator 240 s,
`TimeoutStartSec=300s`, package `eblocker-squid`/`eblocker-squid-common
7.8-1+eblocker4`), PR #43 (`cd600e67`, IPv6 NDP/ICAP session race via
kernel neighbor table + DeviceIpUpdater/SessionStore, certvalidator
CRL/OCSP address fallback IPv4-first, start after eblocker-coredns), PR #44
(`c2ad5304`, QUIC/HTTP3 WebSocket/WebTransport Extended CONNECT via ICAP,
0-RTT rejection 425, ECH retry_configs, webtransport-go v0.12.0, rebuilt
static binaries) and PR #45 (`f89a1b5b`, HttpsShieldArchiveScanner for
ZIP/RAR4-5/7z/TAR/GZIP/BZIP2/XZ, nested depth 3, OOXML/ODF/EPUB,
STANDARD/STRICT limits, Squid MIME forwarding, new Java dependencies
commons-compress 1.28.0, xz 1.12, junrar 8.1.2). It bumps the project
version to `4.6.5` (`4.6.5.<timestamp>` app packages, `eblocker-lists`
dependency `eblocker-icapserver:4.6.5`), sets Squid/-common to
`7.8-1+eblocker4`, keeps CoreDNS `0.9-9` (no CoreDNS change; release
workflow reads it from the Debian changelog), network-tools `2.4.5` and the
29 backports unchanged, and updates DE/EN release notes/splash/message
center to link `v4.6.5`. CI/local fixtures and VM/RPi defaults are updated
for `4.6.5`/`7.8-1+eblocker4`; `verify-release-assets.sh` still enforces
the CoreDNS changelog version and the 41-package asset set. That prep step
did not run a workflow, tag/release, package build, APT sync or change
VM106/Pi. Dependabot PRs #39/#40 are merged; the low-severity alert #71
(`environment-simulator` go-redis; `main` already pins 9.7.3, rescan
pending) remains open and was not dismissed. Open follow-ups: RPi
standard-kernel/base-OS updates remain manual, real global IPv6 E2E and
Windows PC testing remain external/manual, Squid template expansion stays
in `icapserver`/`squid_reconfigure`, and hardware boot of a new RPi image is
deferred (B8). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.5/prep/REPORT.md`.

**Final release followed:** tag `v4.6.5` (annotated tag object
`82b8e23b614f7fba176935f19e9efa11bceb8d21`) on merge
`1c568fda9584b6efa29029be4783542ee7a458be`; GitHub Release ID `496638353`,
42 assets = 41 `.deb` + `SHA256SUMS`, Release packages run `51670489970`
`success`; app/UI/baseconfig/certificate-validator
`4.6.5.20261224213254`, lists `3.1.0~daily+20261224213613`, CoreDNS
`0.9-9`, Squid/-common `7.8-1+eblocker4`, network-tools `2.4.5`, 29
backports; APT sync 502 checks; VM106/Pi live verification followed (the
single 4.6.5 VM106 WebSocket tunnel failure is fixed by PR #46 in 4.6.6).
No 4.6.5 images were built. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.5/{prep,release-apt}/REPORT.md`.

#### Validated Actions-artifact release (4.6.4, 2026-12-24, historical)

Release `v4.6.4` (annotated tag object
`c1badf71a7c58129cc1c4e9b16db003fd16e8d04` dereferencing to commit
`5cbb403aab61b44d3ce02fd26c7995643e10e49e`, the `release/4.6.4` merge into
`main`; GitHub Release ID `496343035`, published latest on
2026-12-24T16:18:40Z, not draft/prerelease, 42 assets) was built and
published end-to-end by the Actions-artifact `Release packages` workflow:

* **Release run `51621167443`** (`Release packages`, tag `v4.6.4`; URL
  https://github.com/shedowe19/eblocker/actions/runs/51621167443) is
  `completed/success` (2026-12-24T16:06:07Z–16:18:45Z) through all jobs and
  steps, including `Build app and lists packages`, `Build eblocker-coredns
  (amd64 + arm64)`, the native `amd64`/`arm64` network-tools/squid jobs,
  both Debian 12 security backports jobs and `Publish release assets`. The
  build legs uploaded their packages as short-lived Actions artifacts
  (`app-lists`, `coredns`, `native-amd64`, `native-arm64`, `backports-amd64`,
  `backports-arm64`; 7-day retention); `publish` downloaded, validated
  exactly **41 `.deb`** (7 `all`, 17 `amd64`, 17 `arm64`) and published the
  release with `SHA256SUMS` (4,684 B, SHA-256
  `ce57a8f2cb4e7087c08e0aa45e04b3de7439c78bf60d254c4df5a01b51b7811f`;
  `sha256sum -c` 41/41 OK; 42 assets total 245,944,280 B). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.4/release-apt/REPORT.md`.
* **Release content:** app/UI/baseconfig/certificate-validator
  `4.6.4.20261224160745`, lists `3.1.0~daily+20261224161043` (GitHub hosts
  `3.1.0.daily+...` due to `~` normalization; canonicalized in
  `final-release-4.6.4/`), CoreDNS `0.9-9` amd64/arm64 rebuilt by the
  workflow (CoreDNS 1.15.0/Go 1.27.5/go-redis 9.6.3), network-tools `2.4.5`
  amd64/arm64, Squid/Squid-common `7.8-1+eblocker3`, 29 backports (Unbound
  1.26.3, Tor 0.4.9.18, OpenSSH 10.6p2; versions equal to 4.6.3/4.6.2, 29/29
  byte-identical to 4.6.3, 24/29 byte-identical to 4.6.2). Release notes
  were set (`eBlockerOS 4.6.4 – Shedowe Edition`, Full Changelog
  `v4.6.3...v4.6.4`, link `v4.6.4`) with `gh release edit`; asset
  count/IDs/sizes/digests remained unchanged (body 2,558 B equals
  `release-notes.md`). Canonical package set
  `/var/lib/eblocker-vm/final-release-4.6.4/` (41 `.deb` + `SHA256SUMS`,
  41/41 OK). APT sync of `v4.6.4`: 41/41 `.deb` byte-identical between
  release, canonical set, source and pool; 24 stanzas per architecture,
  **553 checks OK**, 0 old 4.6.3 entries, `gpgv` key
  `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA + ZeroSSL HTTP 200
  `verify=0`; details in [APT_SERVER.md](APT_SERVER.md) and
  `/var/lib/eblocker-vm/evidence/4.6.4/release-apt/REPORT.md`.
* **Prep/local verification:** 2998 Java tests (2917 icapserver incl. 7
  skipped + 81 certificate-validator; 0 failures), UI 578 tests in 46 files,
  typecheck, all five SPAs, CI helper tests (release assets 6/6, CoreDNS
  4/4/5/5, Squid 6/6, QUIC unit 5/5, summarize 8/8, unittest 8/8), APT
  tests, Go tests, `tests/rpi/test-expand-root.sh` and `git diff --check`
  (`/var/lib/eblocker-vm/evidence/4.6.4/prep/REPORT.md`). Legacy cleanup
  evidence `/var/lib/eblocker-vm/evidence/4.6.4/legacy-deps/REPORT.md`;
  hardening evidence `/var/lib/eblocker-vm/evidence/4.6.4/hardening/REPORT.md`.
  VM 106 live **43/43 PASS**, Pi 4 live **258/258 PASS** + E2E 20/1/0, RPi
  image **500 OK/0 FAIL**, VM image **765/765 PASS**
  (`evidence/4.6.4/{vm106-final,rpi-final,rpi-image-final,vm-image-final}/REPORT.md`).
* **Post-release state and open points:** GitHub Dependabot API reports one
  open low-severity alert (#71, `github.com/redis/go-redis/v9` in
  `subprojects/eblocker-environment-simulator/go.mod`; `main` already pins
  v9.7.3, GitHub rescan/auto-close pending, not dismissed), 27 dismissed
  `not_used` legacy alerts and five of the six PR #37-fixed alerts
  auto-closed as `fixed`; Dependabot PRs #39 (npm minor/patch group) and #40
  (`maven-source-plugin` 3.4.0 → 3.5.0) were open at 4.6.4 release time and
  merged later for 4.6.5. Open follow-ups at 4.6.4 release time: RPi standard-kernel/base-OS `dist-upgrade` remains
  manual (`6.12.25` standard kernel kept), Squid template expansion stays in
  `icapserver`/`squid_reconfigure`, IPv6 end-to-end testing remains external,
  trademark/legal review remains an operator point, and the historical
  splash-outro donation link remains. Docs/artifacts/context evidence:
  `/var/lib/eblocker-vm/evidence/4.6.4/docs-final/REPORT.md`.

#### Validated Actions-artifact release (4.6.3, 2026-12-24, historical)

Release `v4.6.3` (annotated tag object
`52c7404f86a3115a9bf8ba8935381ab445b5c740` dereferencing to commit
`1631feed02668114c978ae0c7b1d4a39ec864368`, the `release/4.6.3` merge into
`main`; GitHub Release ID `495652027`, published latest on
2026-12-24T05:10:46Z, not draft/prerelease) was built and published end-to-end
by the Actions-artifact `Release packages` workflow:

* **Release run `51513654821`** (`Release packages`, tag `v4.6.3`; URL
  https://github.com/shedowe19/eblocker/actions/runs/51513654821) is
  `completed/success` through all jobs and steps, including
  `Build app and lists packages`, `Build eblocker-coredns (amd64 + arm64)`,
  `Build amd64/arm64 network-tools and squid (Debian 12)`, both
  `Build Debian 12 security backports (amd64/arm64)` jobs and
  `Publish release assets` (`Verify package set and create SHA256SUMS`,
  `Publish or update target release`, `Write release summary`). The build
  legs uploaded their packages as short-lived Actions artifacts
  (`app-lists`, `coredns`, `native-amd64`, `native-arm64`,
  `backports-amd64`, `backports-arm64`; 7-day retention); `publish`
  downloaded, validated exactly **41 `.deb`** (7 `all`, 17 `amd64`, 17
  `arm64`) and published the release with `SHA256SUMS` (4,684 B, SHA-256
  `72e35abccce1a7a082269f872460d8a2249ca33feaeaf6601a1888e5ebfb8efa`;
  `sha256sum -c` 41/41 OK; 42 assets total 245,848,876 B). Job log:
  `/var/lib/eblocker-vm/evidence/4.6.3/release-actions/gh-run-watch-51513654821.log`.
* **Release content:** app/UI/baseconfig/certificate-validator
  `4.6.3.20261224050112`, lists `3.1.0~daily+20261224050524` (GitHub hosts
  `3.1.0.daily+...` due to `~` normalization; canonicalized in
  `final-release-4.6.3/`), CoreDNS `0.9-8` amd64/arm64 rebuilt by the
  workflow (CoreDNS 1.15.0/Go 1.27.5), network-tools `2.4.5` amd64/arm64,
  Squid/Squid-common `7.8-1+eblocker2`, 29 backports (Unbound 1.26.3, Tor
  0.4.9.18, OpenSSH 10.6p2; 24/29 byte-identical to 4.6.2, 5/29 rebuilt at
  the same version). Release notes were set (`eBlockerOS 4.6.3 – Shedowe
  Edition`, Full Changelog `v4.6.2...v4.6.3`, link `v4.6.3`) with
  `gh release edit`; asset count/IDs/sizes/digests remained unchanged.
  Canonical package set `/var/lib/eblocker-vm/final-release-4.6.3/` (41
  `.deb` + `SHA256SUMS`, 41/41 OK). APT sync of `v4.6.3`: 41/41 `.deb`
  byte-identical between release, canonical set, source and pool; 24
  stanzas per architecture, **614 checks OK**, 0 old 4.6.2 entries, `gpgv`
  key `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA + ZeroSSL HTTP 200
  `verify=0`; details in [APT_SERVER.md](APT_SERVER.md) and
  `/var/lib/eblocker-vm/evidence/4.6.3/release-apt/REPORT.md`.
* **Prep/local verification:** 2997 Java tests (2916 icapserver incl. 7
  skipped + 81 certificate-validator; 0 failures), UI 578 tests in 46 files,
  typecheck, all five SPAs, CI helper tests (release assets 6/6, CoreDNS
  4/4/5/5, Squid boot race 5/5, summarize 8/8, unittest 8/8), APT tests,
  `tests/rpi/test-expand-root.sh` and `git diff --check`
  (`/var/lib/eblocker-vm/evidence/4.6.3/prep/REPORT.md`). VM 106 live
  **41/41 PASS**, Pi 4 live **250/250 PASS**, RPi image **465 OK/0 FAIL**,
  VM image **694/694 PASS** (`evidence/4.6.3/{vm106-final,rpi-final,rpi-image-final,vm-image-final}/REPORT.md`).
* **Post-release `main` (not part of 4.6.3):** after the release, dependency
  PRs #15–#23, #25, #27, #28, #34 and #35 were merged into `main` (final
  `main` `5d2ff80d77afe3c7f7a6ae8616fefc8ae4d26db5`; #34 bumps
  `klauspost/compress` to 1.21.0 in `eblocker-tls-forwarder` and
  `go-redis` to 9.6.3 in `subprojects/eblocker-coredns`; #35 aligns Netty
  in `subprojects/netty-icap` on 4.1.137.Final); #24, #26, #32 and #33 were
  closed as superseded, #29–#31 (RestExpress legacy) remain open. Verify run
  `51523964155` on `5d2ff80d` succeeded on Attempt 2 (Attempt 1 failed on
  the unrelated `AccessDeniedServiceTest.testCaChange` port-rebind flake in
  `eblocker-icapserver`). Follow-up for the next release: bump the
  `eblocker-coredns` package version from `0.9-8` to `0.9-9`; see
  `/var/lib/eblocker-vm/evidence/pr-triage/REPORT.md`. This follow-up is
  done in the 4.6.4 preparation (`0.9-9`, with go-redis 9.6.3), together
  with the Squid `7.8-1+eblocker3` package bump for the fresh-install start
  guard from PR #38.

#### 4.6.4 release preparation (historical; release above)

The `release/4.6.4` preparation (base `main` `01ed8610`, merge of PR #38;
includes PR #37 `b611b1f7` and PR #38 `9010a32d`/`bb6b0dfe`) bumped the app
version to `4.6.4`, `eblocker-coredns` to `0.9-9` (go-redis 9.6.3;
CoreDNS 1.15.0 / Go 1.27.5) and `eblocker-squid`/`eblocker-squid-common` to
`7.8-1+eblocker3` (fresh-install start guard; 4.6.1 `wait-for-certvalidator`
retained), with DE/EN release notes/splash/message center linking `v4.6.4`,
the post-release dependency updates and the PR #37/#38 changes. The
`release.yml` build legs read the CoreDNS and Squid package versions
dynamically from the Debian changelogs and `verify-release-assets.sh`
enforces the CoreDNS changelog version; CI/local fixtures and the VM/RPi
build defaults are updated for `0.9-9`/`7.8-1+eblocker3`. That prep step did
not run a workflow, tag/release, package build, APT sync or change
VM106/Pi; the final release ran above. Evidence
`/var/lib/eblocker-vm/evidence/4.6.4/prep/REPORT.md`.

#### Validated Actions-artifact dry run (4.6.2, 2026-12-24)

The Actions-artifact workflow was validated by dry run `51511615675`
(`Release packages`, `workflow_dispatch` on `feat/release-actions-artifacts`
head `9ca20019`, empty `release_tag`;
https://github.com/shedowe19/eblocker/actions/runs/51511615675). It completed
`success` in about 12m40s; all jobs and steps are green, with only the
intended `Publish or update target release` step skipped:

* `Build app and lists packages`: success, 5 `.deb` files uploaded as
  `app-lists`.
* `Build eblocker-coredns (amd64 + arm64)`: success, 2 `.deb` files uploaded as
  `coredns`; `All 5 CoreDNS version tests passed`.
* `Build Debian 12 security backports (arm64)` / `(amd64)`: success, 14/15
  `.deb` files uploaded as `backports-arm64` / `backports-amd64`; Unbound, Tor
  and OpenSSH built and verified in disposable containers.
* `Build arm64/amd64 network-tools and squid (Debian 12)`: success, 2/3 `.deb`
  files uploaded as `native-arm64` / `native-amd64`; the new Squid 7.8 source
  hash was a cache miss, both legs built from source (including Squid
  `make check`) and saved the cache under
  `native-debs-<arch>-<hash>-v1`; arm64 removed `eblocker-squid-common`.
* `Publish release assets`: success; downloaded all **6** artifacts
  (`Total of 6 artifact(s) downloaded`), verified exactly **41** `.deb`
  packages (7 `all`, 17 `amd64`, 17 `arm64`) including canonical names and
  unexpected-file checks, generated `SHA256SUMS` (41 entries printed in the
  job log), wrote the dry-run summary, and skipped publication.

Actions artifact API check: `app-lists` 207,914,846 B, `coredns` 13,314,565 B,
`backports-amd64` 10,983,509 B, `backports-arm64` 7,660,249 B, `native-amd64`
3,329,208 B, `native-arm64` 2,681,066 B; all expire 7 days after creation
(2026-12-31). No staging draft/tag was created (`staging-*` tags and releases
absent); at the time of the dry run no `v4.6.3` tag/release existed yet (it
was published later the same day by release run `51513654821`), and no
existing release was modified by the dry run (the only release-list change
during the run was the daily scheduled `lists-20261224-044652` lists
release). Evidence is under
`/var/lib/eblocker-vm/evidence/release-actions/`.

The first dry-run attempt `51510461498` (head `a753c142`) failed in
`Verify eblocker-coredns packages` because `tests/ci/test-coredns-version.sh`
used a hard-coded `/tmp/opencode` temp path that does not exist on GitHub
runners; commit `9ca20019` switched all CI test temp dirs (`tests/ci/*`,
`tests/apt-sync/*`) to `${TMPDIR:-/tmp}`.

#### Validated artifact-free runs (4.5.2, historical)

Historical note: this release was published before the 2026-12-24 switch to
GitHub Actions artifacts; the staging-draft transfer and cleanup described
here are no longer part of `release.yml`.

The artifact-free workflows were validated end-to-end for release 4.5.2
(annotated tag object `9ffd94a154107c152362dd3e32c1e24af9c60c34` on commit
`3c3b23214cb3f09c322ad7d4e018f106ee1b6ae9`; `main` at `3c3b2321`; published
2026-12-23T15:55:30Z as latest, not a draft/prerelease):

* Verify run `51367523103` (`Verify`, `Build and verify` job on `main`;
  https://github.com/shedowe19/eblocker/actions/runs/51367523103) is
  `completed/success`: all steps green, including C DHCP parser, Go tests for
  `eblocker-tls-forwarder`, `eblocker-quic-proxy` and `eblocker-coredns`,
  Maven build/verify, icapserver package content check, lists compile and
  test-report summary. Prep/local verification records **2966** Java tests
  (2885 `eblocker-icapserver` incl. 7 skipped + 81
  `eblocker-certificate-validator`; 0 failures/errors), `HttpsShield*Test`
  129 tests/1 skipped, UI **555** tests in **42** files, clean typecheck/all
  five SPAs, Go package-build tests and CI helper tests **8+5+8**. Reports are
  in the job summary/logs (optional `EBLOCKER_CI_REPORT_DIR`); no Actions
  artifacts are uploaded/downloaded.
* Release run `51367523210` **attempt 3** (`Release packages`, tag `v4.5.2`,
  head `3c3b2321`) is `completed/success` through all 7 jobs: Prepare staging
  release, Build eblocker-coredns, Build app and lists packages, Build amd64
  and arm64 network-tools and squid, Publish release assets and Clean up
  staging release. The 13 release assets are 12 `.deb` files + `SHA256SUMS`
  (app/UI/baseconfig/certificate-validator `4.5.2.20261223155000`, lists
  `3.1.0~daily+20261223155209`, network-tools `2.4.5` amd64/arm64, CoreDNS
  `0.9-7` amd64/arm64 rebuilt by the workflow, Squid `7.2-2` amd64/arm64 and
  Squid-common `7.2-2` all). They were transferred via the temporary staging
  draft release `staging-51367523210-3`, strictly verified, published with
  `SHA256SUMS` (1,283 bytes, SHA-256
  `1fc3029585f70219288f5be017ba6a6e077aade57101db72de05967c54aacbc3`), and
  the staging draft/tag was deleted by Cleanup (post-run checks show no
  staging draft/tag; the known cleanup warning is harmless). Both runs report
  `total_count=0` Actions artifacts.
* **Retry notes (same run ID 51367523210):** attempt 1 failed in the lists
  build with a data-dependent `java.nio.BufferOverflowException` in
  `SingleFileFilter.initStorageFileFromStreamWriteDomains` (fixed 1024-byte
  buffer; transient upstream list data, no code change); attempt 2
  (`gh run rerun --failed`) built but failed upload because GitHub reused the
  already-deleted `staging-51367523210-1` output; attempt 3 (full rerun)
  succeeded end-to-end. For a failed workflow whose staging draft was already
  cleaned up, prefer a full rerun (`gh run rerun <id>`) or
  `workflow_dispatch` over `--failed`.
* GitHub run/release and artifact checks are under
  `/var/lib/eblocker-vm/evidence/4.5.2/apt-sync/`
  (`run-release-51367523210.json`, `run-verify-51367523103.json`,
  `run-release-failed-attempt1.log`, `run-release-failed-attempt2.log`,
  `runs-summary.txt`, `actions-artifacts-check.txt`,
  `staging-cleanup-check.txt`, `release-v4.5.2.json`, `retry-notes.txt`).
  The release assets were synced into the signed multiarch APT repository
  (9 packages per architecture, 12 pool `.deb` files, `gpgv` key
  `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA + ZeroSSL HTTP 200
  `verify=0`; see `docs/APT_SERVER.md`). GitHub Release assets are stored in
  a separate storage pool from Actions artifacts.

#### Validated artifact-free runs (4.5.1, historical)

The artifact-free workflows were validated end-to-end for release 4.5.1
(annotated tag object `adb971c9f0cb56834ef8ac792d9c55f9bc2c5518` on commit
`913b6ddea00c937d27e84cbf295a32079e0ae5a7`; `main` at `913b6dde`; published
2026-12-23T03:38:51Z as latest, not a draft/prerelease):

* Verify run `51236565812` (`Verify`, `Build and verify` job on `main` @
  `913b6dde`: https://github.com/shedowe19/eblocker/actions/runs/51236565812/job/158262498629)
  is `completed/success`: all steps and post-steps green, including
  `Test eblocker-tls-forwarder (Go)`, `Test eblocker-quic-proxy (Go)`,
  `Build and verify with Maven` and `Verify eblocker-icapserver package
  contains TLS forwarder and QUIC proxy`. Local verification (commit
  `913b6dde`) records **2960** Java tests (2879 `eblocker-icapserver` incl. 7
  pre-existing skipped tests + 81 `eblocker-certificate-validator`; 0
  failures, 0 errors), `SquidStaticConfigTest` **3/3**, UI **520** tests in
  **39** files, clean typecheck, settings build and CI helper tests **8+5+8**
  (`python3 -m unittest discover -s tests/ci`, `bash
  tests/ci/test-release-assets.sh`, `python3
  tests/ci/test_summarize_test_reports.py`). The compact report is available
  in the job summary/logs (optional `EBLOCKER_CI_REPORT_DIR`); no Actions
  artifacts are uploaded or downloaded.
* Release run `51236568317` (`Release packages`, tag `v4.5.1`, head
  `913b6dde`) is `completed/success` through all 7 jobs: Prepare staging
  release, Build amd64 network-tools and squid (Debian 12), Build arm64
  network-tools and squid (Debian 12), Build app and lists packages, Build
  eblocker-coredns (amd64 + arm64), Publish release assets and Clean up
  staging release. The 13 release assets are 12 `.deb` files + `SHA256SUMS`
  (app/UI/baseconfig/certificate-validator `4.5.1.20261223032248`, lists
  `3.1.0~daily+20261223032737`, network-tools `2.4.5` amd64/arm64, CoreDNS
  `0.9-7` amd64/arm64 rebuilt by the workflow, Squid `7.2-2` amd64/arm64 and
  Squid-common `7.2-2` all). They were transferred through the temporary
  staging draft release `staging-51236568317-1`, strictly verified, published
  with `SHA256SUMS` (1,283 bytes, SHA-256
  `ea82ba0b38cddbaa4b4698d3c54545cc5ec0e3c2a754c4c16973bd8a435fdbd4`), and
  the staging draft/tag was deleted by Cleanup (post-run checks: `release
  not found` and no staging tag refs; the cleanup step warning was the
  expected already-deleted draft retry with `PUBLISH_RESULT=success`). Both
  runs report `total_count=0` Actions artifacts; no Actions artifacts were
  used/needed.
* The helper validation covers `python3 -m unittest discover -s tests/ci`
  (8 tests), `bash tests/ci/test-release-assets.sh` (5 tests) and
  `python3 tests/ci/test_summarize_test_reports.py` (8 tests); GitHub
  run/release and artifact checks are under
  `/var/lib/eblocker-vm/evidence/4.5.1/apt-sync/`
  (`run-release-51236568317.json`, `run-verify-51236565812.json`,
  `runs-summary.txt`, `actions-artifacts-check.txt`,
  `staging-cleanup-check.txt`, `release-v4.5.1.json`). The earlier 4.5.0
  runs remain documented below as historical records; 4.4.1 runs follow
  below and 4.4.0 mock dry-run/publish/cleanup checks remain under
  `/var/lib/eblocker-vm/evidence/4.4.0/ci-reports/`.
* GitHub Release assets are stored in a separate storage pool from GitHub
  Actions artifacts, so the former Actions artifact quota does not affect
  Verify or Release; the temporary staging release is deleted by Cleanup and
  the published 13 assets remain on the release. The release assets were
  synced into the signed multiarch APT repository (9 packages per
  architecture, 12 pool `.deb` files, `gpgv` key
  `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA + ZeroSSL verified; see
  `docs/APT_SERVER.md`).

#### Validated artifact-free runs (4.5.0, historical)

The artifact-free workflows were validated end-to-end for release 4.5.0
(annotated tag `v4.5.0` on `main` @ `4ada91457a7b2a6b026cb571a531d82cf6c50ceb`,
published 2026-12-22T19:43:43Z as latest, not a draft/prerelease):

* Verify run `51148694216` (`Verify`, `Build and verify` job on `main` @
  `4ada9145`: https://github.com/shedowe19/eblocker/actions/runs/51148694216/job/157963121863)
  is `completed/success`: all steps 1–14 and post-steps green, including
  `Test eblocker-quic-proxy (Go)` and `Verify eblocker-icapserver package
  contains TLS forwarder and QUIC proxy`. Release-build verification records
  **2940** Java tests (2859 `eblocker-icapserver` incl. 1 opt-in skipped live
  VirusTotal test + 81 `eblocker-certificate-validator`; 0 failures, 0
  errors, 7 skipped total), Go QUIC proxy **47** test functions / **100**
  test+subtest events, UI **513** tests in **39** files, clean typecheck, C
  **12/12**, CI helper tests **8+5** and summarize-test **8** checks. The
  compact report is available in the job summary/logs (optional
  `EBLOCKER_CI_REPORT_DIR`); no Actions artifacts are uploaded or downloaded.
* Release run `51148696374` (`Release packages`, tag `v4.5.0`, head
  `4ada9145`) is `completed/success` through all jobs: Prepare staging
  release, Build arm64 network-tools and squid (Debian 12), Build app and
  lists packages, Build amd64 network-tools and squid (Debian 12), Build
  eblocker-coredns (amd64 + arm64), Publish release assets and Clean up
  staging release. The 13 release assets are 12 `.deb` files + `SHA256SUMS`
  (app/UI/baseconfig/certificate-validator `4.5.0.20261222192856`, lists
  `3.1.0~daily+20261222193309`, network-tools `2.4.5` amd64/arm64, CoreDNS
  `0.9-7` amd64/arm64 rebuilt by the workflow, Squid `7.2-2` amd64/arm64 and
  Squid-common `7.2-2` all). They were transferred through the temporary
  staging draft release `staging-51148696374-1`, strictly verified, published
  with `SHA256SUMS` (1,283 bytes, SHA-256
  `8995355603e1c4fcc4c4448df7e5319ad6f5c13ca8787f6307542cc55fafc4c5`), and
  the staging draft/tag was deleted by Cleanup (post-run checks: `release
  not found` and no staging tag refs; the cleanup step warning was the
  expected already-deleted draft retry with `PUBLISH_RESULT=success`). Both
  runs report `total_count=0` Actions artifacts; no Actions artifacts were
  used/needed.
* The helper validation covers `python3 -m unittest discover -s tests/ci`
  (8 tests), `bash tests/ci/test-release-assets.sh` (5 tests) and
  `python3 tests/ci/test_summarize_test_reports.py` (8 tests); local
  release-build evidence is under
  `/var/lib/eblocker-vm/evidence/4.5.0/release-build/`; GitHub run/release
  and artifact checks are under
  `/var/lib/eblocker-vm/evidence/4.5.0/apt-sync/` (`run-release-51148696374.json`,
  `run-verify-51148694216.json`, `runs-summary.txt`,
  `actions-artifacts-check.txt`, `staging-cleanup-check.txt`,
  `release-v4.5.0.json`). The earlier 4.4.1 runs remain documented below as
  historical records; 4.4.0 mock dry-run/publish/cleanup checks remain under
  `/var/lib/eblocker-vm/evidence/4.4.0/ci-reports/`.
* GitHub Release assets are stored in a separate storage pool from GitHub
  Actions artifacts, so the former Actions artifact quota does not affect
  Verify or Release; the temporary staging release is deleted by Cleanup and
  the published 13 assets remain on the release. The release assets were
  synced into the signed multiarch APT repository (9 packages per
  architecture, 12 pool `.deb` files, `gpgv` key
  `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA + ZeroSSL verified; see
  `docs/APT_SERVER.md`).

#### Validated artifact-free runs (4.4.1, historical)

The artifact-free workflows were validated end-to-end for release 4.4.1
(annotated tag `v4.4.1` on `main` @ `3082f6fdb751d2aea37920bfc7a1710e2d5f4a5a`,
published 2026-12-22T17:50:57Z as latest, not a draft/prerelease):

* Verify run `51124528360` (`Verify`, `Build and verify` job on `main` @
  `3082f6fd`) is `completed/success`: all steps 1–13 and post-steps green
  (C DHCP parser, Go `eblocker-tls-forwarder` and CoreDNS tests, Maven
  verify, TLS-forwarder package check, lists compile, test-report summary).
  The release-build verification records **2889** Java tests (2808
  `eblocker-icapserver` + 81 `eblocker-certificate-validator`; 0 failures,
  0 errors, 6 pre-existing skipped), UI **513** tests in **39** files, clean
  typecheck, C **12/12** and CI helper tests **8+5**. The compact report is
  available in the job summary/logs (optional `EBLOCKER_CI_REPORT_DIR`); no
  Actions artifacts are uploaded or downloaded.
* Release run `51124538413` (`Release packages`, tag `v4.4.1`, head
  `3082f6fd`) is `completed/success` through all jobs: Prepare staging
  release, Build app and lists packages, Build eblocker-coredns
  (amd64 + arm64), Build amd64 network-tools and squid (Debian 12), Build
  arm64 network-tools and squid (Debian 12), Publish release assets and Clean
  up staging release. The 13 release assets are 12 `.deb` files + `SHA256SUMS`
  (app/UI/baseconfig/certificate-validator `4.4.1.20261222173649`, lists
  `3.1.0~daily+20261222174054`, network-tools `2.4.5` amd64/arm64, CoreDNS
  `0.9-7` amd64/arm64 rebuilt by the workflow, Squid `7.2-2` amd64/arm64 and
  Squid-common `7.2-2` all). They were transferred through the temporary
  staging draft release `staging-51124538413-1`, strictly verified, published
  with `SHA256SUMS`, and the staging draft/tag was deleted by Cleanup
  (post-run checks: `release not found` and no staging tag refs; the cleanup
  step warning was the expected already-deleted draft retry with
  `PUBLISH_RESULT=success`). Both runs report `total_count=0` Actions
  artifacts.
* The helper validation covers `python3 -m unittest discover -s tests/ci`
  (8 tests) and `bash tests/ci/test-release-assets.sh` (5 tests); local
  release-build evidence is under
  `/var/lib/eblocker-vm/evidence/4.4.1/release-build/`; GitHub run/release
  and artifact checks are under
  `/var/lib/eblocker-vm/evidence/4.4.1/apt-sync/` (`run-release-51124538413.json`,
  `run-verify-51124528360.json`, `runs-summary.txt`,
  `actions-artifacts-check.txt`, `staging-cleanup-check.txt`,
  `release-v4.4.1.json`). The earlier 4.4.0 mock
  dry-run/publish/cleanup checks remain under
  `/var/lib/eblocker-vm/evidence/4.4.0/ci-reports/`.
* GitHub Release assets are stored in a separate storage pool from GitHub
  Actions artifacts, so the former Actions artifact quota does not affect
  Verify or Release; the temporary staging release is deleted by Cleanup and
  the published 13 assets remain on the release. The release assets were
  synced into the signed multiarch APT repository (9 packages per
  architecture, `gpgv` key
  `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA + ZeroSSL verified; see
  `docs/APT_SERVER.md`).

#### Validated artifact-free runs (4.4.0, historical)

The artifact-free workflows were validated end-to-end for release 4.4.0
(tag `v4.4.0` on `main` @ `312f40e8`):

* Verify runs `50977625373` (CI workflow conversion), `50979680382` (HTTPS
  Shield features) and `50982550750` (release 4.4.0) are green: 2871 Java
  tests (2790 icapserver + 81 certificate-validator), UI 513 tests in 39
  files, typecheck, C 12/12 and CI helper tests 8+5. Results are available in
  the job summary and logs (optional `EBLOCKER_CI_REPORT_DIR`); no Actions
  artifacts are uploaded or downloaded.
* Release run `50982553719` (`Release packages`, tag `v4.4.0`) is fully
  green including `Publish` and `Cleanup`: the 12 `.deb` assets were
  transferred through the temporary staging draft release, verified,
  published with `SHA256SUMS` (app/UI/baseconfig/certificate-validator
  `4.4.0.20261222054000`, lists `3.1.0~daily+20261222054534`,
  network-tools `2.4.5`, CoreDNS `0.9-7`, Squid `7.2-2`), and the staging
  draft/tag was deleted; no Actions artifacts or staging release remain.
* The helper validation covers `python3 -m unittest discover -s tests/ci`
  (8 tests) and `bash tests/ci/test-release-assets.sh` (5 tests); mock
  dry-run/publish/cleanup checks are recorded under
  `/var/lib/eblocker-vm/evidence/4.4.0/ci-reports/`.
* Release assets are stored as GitHub Release assets (separate from the
  Actions artifact quota) and were synced into the signed multiarch APT
  repository; see `docs/APT_SERVER.md`.

The APT server/sync tooling is multiarch-ready (`all`, `amd64`, `arm64`) and
supports same-named packages for both architectures in one release; the
release workflow now publishes both variants. The application packages and
`eblocker-squid-common_7.2-2_all.deb` remain `Architecture: all` and are
included in both `binary-amd64` and `binary-arm64` indexes.

Expected durations: `eblocker-coredns` takes under a minute per architecture
and `eblocker-network-tools` well under a minute. Native `eblocker-squid`
(including `make check`) is expected to take roughly 10–20 minutes on each
matrix runner (private-repository `ubuntu-latest`/`ubuntu-24.04-arm` runners
have 2 vCPU/8 GB; the job timeout is 90 minutes per leg), and a cache hit
takes only the download/verify/upload steps (under a minute). For comparison,
the same Squid build took about 57 minutes on a 16-core host under
`qemu-user`. The native-matrix + cache workflow change was validated by the
4.4.0 release run `50982553719`, again by the 4.4.1 release run
`51124538413`, again by the 4.5.0 release run `51148696374`, and again by
the 4.5.1 release run `51236568317` (all jobs green including Publish and
Cleanup); earlier local verification covered the ARM64 packages and the QEMU
fallback script.

`lists-release.yml` publishes only `eblocker-lists_3.1.0~daily+<timestamp>_all.deb`
plus `SHA256SUMS`. **Lists release retention:** each run keeps only its new
`lists-*` release: after publishing it deletes every older `lists-*` release
and tag (`gh release delete --yes --cleanup-tag`), never touching non-`lists-*`
releases. A product release (`release.yml`) includes a fresh `eblocker-lists`
package in its own asset set, so its `publish` job deletes all remaining
`lists-*` releases and tags after creating/updating the product release; `v*`
releases, including the target release, are never touched. Cleanup failures
fail the publish job visibly after the new release has been published.

### Building the arm64 native packages locally

`workflows/eblocker/build-external-arm64.sh` is also usable directly. On a
Debian/Ubuntu host install `qemu-user-static`, or on newer Ubuntu releases
`qemu-user-binfmt` / `qemu-user-binfmt-hwe` (provides `qemu-aarch64` and the
binfmt registration without `qemu-debootstrap`), plus `binfmt-support`,
`debootstrap`, `fakeroot`, `debian-archive-keyring`, `gpgv` and `curl`, then:

```bash
# verify prerequisites only (root, tools, Debian keyring, qemu-aarch64 binfmt)
sudo workflows/eblocker/build-external-arm64.sh --check

# build eblocker-network-tools and eblocker-squid arm64 into a staging dir
sudo env EBLOCKER_DEB_OUTPUT_DIR=/tmp/eblocker-arm64-debs \
  workflows/eblocker/build-external-arm64.sh

# show options and environment variables
workflows/eblocker/build-external-arm64.sh --help
```

The helper requires root for the temporary chroot mounts, creates the chroot
under `$TMPDIR`, removes it on exit via a trap (set
`EBLOCKER_ARM64_KEEP_WORK_DIR=1` to keep it for debugging), and validates
`Package`/`Version`/`Architecture: arm64` and the canonical `.deb` filename
before copying. It does not modify tracked repository files or host packages.
The coredns arm64 package is built separately with Go:

```bash
ARCH=arm64 EBLOCKER_EXTERNAL_PACKAGES=coredns \
  EBLOCKER_DEB_OUTPUT_DIR=/tmp/eblocker-arm64-debs \
  workflows/eblocker/build-external-packages.sh
```

### Triggering a release manually

```bash
# version tag -> builds everything and creates release v4.6.14
git tag v4.6.14
git push origin v4.6.14

# or from GitHub CLI: build all packages and publish under a chosen tag
gh workflow run release.yml --repo shedowe19/eblocker -f release_tag=v4.6.14

# dry run: build all packages, transfer them via Actions artifacts and verify
# them, publish no release and create no tag
gh workflow run release.yml --repo shedowe19/eblocker -f release_tag=

# trigger the daily lists release immediately
gh workflow run lists-release.yml --repo shedowe19/eblocker
```

A dry run with empty `release_tag` builds all 41 packages, uploads them as six
short-lived Actions artifacts (retention 7 days), verifies them in `publish`
and creates no release and no tag (no staging draft/tag is involved anymore).
It does not create or update a target release; the workflow artifacts expire
after 7 days.

Release packages use the Maven build timestamp (`4.6.14.<UTC timestamp>`) and
the build tag is kept independent of that timestamp. When the workflow updates
an existing release tag it deletes the old `*.deb`/`SHA256SUMS` assets from that
release and uploads the complete new 41-package release set for both
architectures together with `SHA256SUMS`. Each job builds each
`(package, architecture)` pair once; `eblocker-squid-common` (`all`) is built
only by the amd64 native job and is not duplicated by the arm64 job. GitHub
normalizes the `~` in the lists package filename to `.` in release asset names
(`3.1.0.daily+...`); `verify-release-assets.sh` restores the canonical
filename if an alias is present, `SHA256SUMS` still lists the canonical
`3.1.0~daily+...` name, and `tools/apt-server/sync-github-releases.sh` maps
the final release asset back to the canonical filename before verification and
publishing.

### Verify test reports and self-hosted runners

`verify.yml` no longer uploads test reports or Debian packages as workflow
artifacts. Its final `Summarize test reports` step (`if: always()`, so it also
runs after a failed C/Go/Maven step) invokes
`workflows/ci/summarize-test-reports.py` (Python 3 standard library only):

* It parses all `**/target/surefire-reports/*.xml` and
  `**/target/failsafe-reports/*.xml` files per module, tolerating missing,
  empty or malformed XML files, and writes a compact Markdown report with
  Tests/Failures/Errors/Skipped per module, an overall total, and a capped
  list of failed/errored tests (`Class#method` plus shortened message).
  HTML/Markdown special characters are escaped. Full details and stack traces
  remain in the job log, and the summary says so.
* C and Go test steps tee their output to `/tmp/ci-reports/*.log` and write
  the exit code to a matching `.exit` file (`set -o pipefail` keeps the
  failing pipeline exit status). The summary lists PASS/FAIL/UNKNOWN for those
  logs; the same steps still fail the job on test failures. The summary step
  itself never masks an earlier failure.
* Maven's UI tests (Vitest) do not emit Surefire/Failsafe XML; the summary
  points to the Maven job log for those results.
* Optional local evidence copy: if `EBLOCKER_CI_REPORT_DIR` is set to a
  writable directory, the script copies the XML reports (preserving their
  relative paths), `summary.md` and the same summary there. In `verify.yml`
  it is wired to the repository variable `vars.EBLOCKER_CI_REPORT_DIR`, which
  defaults to empty: on GitHub-hosted runners this is a no-op. Set the
  repository (or organization) variable to a path on a self-hosted runner
  volume to keep local reports; an unwritable path only produces a warning and
  a summary note.

Self-hosted runners only provide compute and network for this setup; the
`verify.yml` workflow no longer depends on Actions artifacts (`release.yml`
transfers its packages via short-lived Actions artifacts on GitHub-hosted
runners). Never route fork pull
requests or other untrusted code to a self-hosted runner (`pull_request` /
`pull_request_target` from forks can execute arbitrary code on the host);
restrict self-hosted use to trusted branches/private repository events according
to repository policy, and keep `EBLOCKER_CI_REPORT_DIR` free of secrets.

## APT server release sync

`tools/apt-server/sync-github-releases.sh` downloads the `SHA256SUMS` and
`*.deb` assets of the latest GitHub release (or a specific tag), verifies
hashes and package metadata, merges packages by `(package, architecture)` into
`/var/lib/eblocker-vm/debs` (other architectures of the same package and
packages absent from the release stay in place) and republishes the signed APT
repository via `publish.sh` with multiarch indexes (default
`EBLOCKER_APT_ARCH="amd64 arm64"`). A `lists-release.yml` release therefore
replaces only `eblocker-lists_..._all.deb` while existing amd64/arm64 native
packages remain published.

For a private repository, provide a token with read access to the repository
in a root-only env file:

```bash
sudo install -m 0600 -o root -g root /dev/null /etc/eblocker-github-sync.env
# e.g. from the existing gh CLI session on the APT host:
gh auth token | sudo tee /etc/eblocker-github-sync.env >/dev/null
sudo chmod 0600 /etc/eblocker-github-sync.env
sudo sed -i '1s/^/GITHUB_TOKEN=/' /etc/eblocker-github-sync.env
```

Install the 15-minute cron job; this also writes the repository name and
`EBLOCKER_APT_ARCH` (default `amd64 arm64`) to `/etc/eblocker-github-sync.conf`
(mode 0600) without any token:

```bash
sudo EBLOCKER_GITHUB_REPO=shedowe19/eblocker \
  tools/apt-server/install-github-sync-cron.sh
```

The OAuth token from the existing `gh` login is not a newly created PAT; if
preferred, use a fine-grained read-only token instead. Never commit tokens to
the repository. When `lists-release.yml` is active, the local
`eblocker-lists-refresh` cron job (`tools/apt-server/install-lists-cron.sh`)
can be removed because the daily GitHub release is synced automatically:

```bash
sudo rm -f /etc/cron.d/eblocker-lists-refresh
```

See `docs/APT_SERVER.md` (section "GitHub release sync") for all options,
dry-run, state files and security notes.

The distributable VM image build (`tools/vm/build-vm-image.sh`) still runs
locally on a KVM-capable host with the signed APT server; it is not part of
the GitHub Actions release workflow.
