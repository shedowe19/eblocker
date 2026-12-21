# GitHub Repository, Actions and Releases

Date: 2026-12-19. The eBlocker monorepo is hosted as a private GitHub
repository:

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
| App packages (`4.1.2.<timestamp>`) | repository root | `workflows/eblocker/build-eblocker-packages.sh` |
| `eblocker-lists` (`3.1.0~daily+<timestamp>`) | `subprojects/eblocker-lists` | `workflows/lists/build-eblocker-lists-deb.sh` |
| `eblocker-coredns`, `eblocker-network-tools`, `eblocker-squid`, `eblocker-squid-common` | `subprojects/*` | `workflows/eblocker/build-external-packages.sh` |

Notes:

* The old `.mvn/maven.config` files that pointed to excluded `settings.xml`
  files were removed from the subprojects. Maven settings are optional
  (`EBLOCKER_MAVEN_SETTINGS`, gitignored local `settings.xml`, or none).
* `subprojects/eblocker-lists` now depends on `eblocker-icapserver:4.1.2`
  (built from this repository) instead of the historical `3.1.0` artifact.
  The lists sources were adapted for the current dependencies (JAXB
  dependencies, SLF4J 2 / Log4j 2.26.1, `commons-lang3`, public
  `HostnameFilter`/`HashingFilter` constructors) and write atomic temp files
  next to their target to avoid cross-device rename failures.
* `workflows/eblocker/build-eblocker-packages.sh` runs the root `install`
  phase, so `eblocker-icapserver:4.1.2` is available to the lists builder.
  For CI/release set `EBLOCKER_DEB_OUTPUT_DIR=<dir>` and
  `EBLOCKER_SKIP_APT_PUBLISH=1`.
* Native packages must be built on Debian 12 (bookworm) for glibc
  compatibility; `eblocker-coredns` is a static Go binary. The release
  workflow builds them in a `debian:bookworm` container.
* The local `tools/apt-server/refresh-eblocker-lists.sh` remains available for
  manual/local list builds but requires the current `eblocker-icapserver:4.1.2`
  in `~/.m2` (run `workflows/eblocker/build-eblocker-packages.sh` or
  `mvn -DskipTests -pl eblocker-icapserver -am install` first).

## GitHub Actions workflows

| Workflow | Trigger | Purpose |
| --- | --- | --- |
| `.github/workflows/verify.yml` | push/PR to `main`/`master`/`develop`/`release/**` | builds the subproject Maven dependencies, runs `mvn verify` (backend/UI tests), compiles `eblocker-lists` against the current icapserver, uploads test reports and app `.deb`s |
| `.github/workflows/release.yml` | push of tags `v*`, manual `workflow_dispatch` | builds the four app packages, `eblocker-lists` with fresh lists, `eblocker-coredns`, `eblocker-network-tools`, `eblocker-squid` and `eblocker-squid-common`; creates `SHA256SUMS`; creates/updates a GitHub release |
| `.github/workflows/lists-release.yml` | daily `00:00 UTC` schedule, manual `workflow_dispatch` | builds `eblocker-lists` with fresh upstream lists and publishes a `lists-<UTC timestamp>` release marked as latest |

The former `deployPackage.yml` (which expected a manually published release
with a tag equal to the POM version and deployed Maven artifacts to GitHub
Packages) was removed; `release.yml` replaces it and needs no package token.

The former `codeql.yml`, `dependency-review.yml` and `osv-scanner.yml`
workflows were removed because they require GitHub code scanning / dependency
review, which are not available for this private repository without GitHub
Advanced Security. They failed on every push and pull request for that reason.
If the repository is made public or GitHub Advanced Security is enabled, those
security scans can be added again.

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

`release.yml` publishes these assets together with `SHA256SUMS` (in this
repository state the workflow still builds the native packages for amd64
only; arm64 package builds are a separate workflow follow-up):

* `eblocker-baseconfig_4.1.2.<timestamp>_all.deb`
* `eblocker-certificate-validator_4.1.2.<timestamp>_all.deb`
* `eblocker-icapserver_4.1.2.<timestamp>_all.deb`
* `eblocker-ui_4.1.2.<timestamp>_all.deb`
* `eblocker-lists_3.1.0~daily+<timestamp>_all.deb`
* `eblocker-coredns_0.9-4_amd64.deb`
* `eblocker-network-tools_2.4.4_amd64.deb`
* `eblocker-squid_7.2-2_amd64.deb`
* `eblocker-squid-common_7.2-2_all.deb`

The APT server/sync tooling is multiarch-ready (`all`, `amd64`, `arm64`) and
supports same-named packages for both architectures in one release. Once the
arm64 package build is added to the release workflow (separate task), the
expected native counterparts are:

* `eblocker-coredns_0.9-4_arm64.deb`
* `eblocker-network-tools_2.4.4_arm64.deb`
* `eblocker-squid_7.2-2_arm64.deb`

The application packages and `eblocker-squid-common_7.2-2_all.deb` remain
`Architecture: all` and are included in both `binary-amd64` and `binary-arm64`
indexes.

`lists-release.yml` publishes only `eblocker-lists_3.1.0~daily+<timestamp>_all.deb`
plus `SHA256SUMS`.

### Triggering a release manually

```bash
# version tag -> builds everything and creates release v4.1.2
git tag v4.1.2
git push origin v4.1.2

# or from GitHub CLI: build all packages and publish under a chosen tag
gh workflow run release.yml --repo shedowe19/eblocker -f release_tag=v4.1.2

# build all packages without creating a release (artifacts only)
gh workflow run release.yml --repo shedowe19/eblocker

# trigger the daily lists release immediately
gh workflow run lists-release.yml --repo shedowe19/eblocker
```

Release packages use the Maven build timestamp (`4.1.2.<UTC timestamp>`) and
the build tag is kept independent of that timestamp. When the workflow updates
an existing release tag it currently deletes the old `*.deb`/`SHA256SUMS` assets
from that release; once arm64 assets are added, the workflow must keep/upload
both architecture variants and only avoid duplicate builds of the same
`(package, architecture)` pair. GitHub normalizes the `~` in the lists package
filename to `.` in release asset names (`3.1.0.daily+...`); `SHA256SUMS` still
lists the canonical `3.1.0~daily+...` name and
`tools/apt-server/sync-github-releases.sh` maps the asset back to the canonical
filename before verification and publishing.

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
