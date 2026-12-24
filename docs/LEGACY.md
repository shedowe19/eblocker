# Legacy Components

Date: 2026-12-24
Related: ADR-0009 (`docs/adr/0009-replace-restexpress-with-jetty-12.md`),
`docs/MONOREPO.md`, `subprojects/README.md`.

The vendored source snapshots under `subprojects/` are kept in-tree for
historical and reference purposes. The components below are **archived legacy**
code: they are not part of the root Maven reactor, the dependency install in
`workflows/eblocker/build-dependencies.sh`, the package build scripts, the
GitHub Actions build/release workflows, or the VM/Raspberry Pi package sets.
No dependency fixes, releases, or maintenance are planned for them.

## RestExpress (archived)

* Path: `subprojects/RestExpress/`
* Status: replaced by embedded Jetty 12 and the in-house HTTP layer; see
  ADR-0009. RestExpress is no longer in the build or `target/lib`.
* The historical fork remains in-tree as reference only. Its open Dependabot
  PRs #29–#31 were closed as legacy, and its alerts (jackson-databind,
  junit, gson) were dismissed as `not_used`.
* Do not bump its dependencies without reviving and re-integrating the module.

## Ruby components (archived)

* `subprojects/eblocker-dns/`
* `subprojects/eblocker-led/`
* `subprojects/eblocker-async-redis/`
* `subprojects/async-io/`
* `subprojects/process-daemon/`
* `subprojects/async-dns/`

These Ruby source snapshots are not built or packaged by any current workflow,
root POM, or package script; there is no Ruby/Bundler step in the eBlocker
build or release paths. Their gemspec dependency alerts (bundler, rake) were
dismissed as `not_used`. No dependency fixes are planned.

## Other unbuilt reference snapshots

The following subprojects are likewise not built or shipped as eBlocker
release packages by the current workflows and receive no dependency fixes:
`eblocker-apps`, `eblocker-build`, `eblocker-bootstrap`, `eblocker-docs`,
`eblocker-dyndns`, `help`, `eblocker.github.io`, `ddg-tr-as-easylist`, and
the older `squid` mirror. They remain available as source/reference material.

`subprojects/eblocker-environment-simulator/` is maintained development
tooling (not a release artifact); its Go dependency is kept up to date.

## Stale dependency-management entries removed

`eblocker-parent` and `subprojects/eblocker-top` still listed unused managed
entries for Cling 2.1.2 (replaced by jUPnP 4 per ADR-0011) and
`commons-lang:commons-lang` 2.6 (active code uses `commons-lang3`). No active
module declared or imported them (verified by POM/import grep and Maven
dependency trees), so those entries and their version properties were removed
from both POMs rather than bumping unmaintained libraries. The corresponding
Dependabot alerts are resolved by the removal.

## Dependabot scope

`.github/dependabot.yml` excludes the archived Maven/Ruby paths above from
version-update scans. GitHub dependency-graph security alerts still exist for
manifests in those paths; they are managed by dismissing legacy alerts with
reason `not_used` rather than bumping archived code.
