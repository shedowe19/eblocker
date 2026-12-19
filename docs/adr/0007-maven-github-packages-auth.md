# ADR-0007: Maven GitHub Packages authentication without committed secrets

* **Status:** Accepted (implemented in the modernization branch, including CI workflows; old PAT revocation/history cleanup is an operational follow-up)
* **Date:** 2026-12-18
* **Related:** `settings.xml.example`, `eblocker-parent/pom.xml`, `eblocker-icapserver/pom.xml`, `.gitignore`, `.mvn/wrapper/maven-wrapper.properties`, `.github/workflows/*`

## Context

The build resolves `org.eblocker` artifacts (`eblocker-top`,
`eblocker-crypto`, `eblocker-registration-api`, `netty-icap`,
`netty-icap`) from GitHub Packages (`https://maven.pkg.github.com/eblocker/...`). The RestExpress fork was removed from the build in ADR-0009.
Previously the repository committed a `settings.xml` (referenced by
`.mvn/maven.config` with `-s settings.xml`) containing a personal access
token (PAT) in plain text. That is a credential leak: anyone with repository
history access can reuse the token, and forks/clones copy it.

## Decision

1. **No credentials or `settings.xml` are committed.** `.gitignore` ignores
   `settings.xml`; the repo provides `settings.xml.example`.
2. Developers copy `settings.xml.example` to `~/.m2/settings.xml` (or pass
   `-s`) and export `GITHUB_ACTOR` and `GITHUB_TOKEN` in their environment.
   The example defines server IDs `eblocker-top`, `netty-icap`, and
   `eblocker`, matching the POM repository/distribution IDs, with
   `${env.GITHUB_ACTOR}` / `${env.GITHUB_TOKEN}` placeholders.
3. CI uses `GITHUB_TOKEN` from the workflow context (with
   `packages: read` / `packages: write` as appropriate) rather than a
   long-lived PAT.
4. The Maven Wrapper (`./mvnw`, Maven 3.9.9) is the supported build entry
   point; no repo-local `-s settings.xml` default is configured.
5. Because removing the file from the working tree does not remove it from
   git history, the previously committed PAT **must be revoked/rotated** by
   its owner, and maintainers should decide whether to purge history
   (filter-repo) if the repository is public.

## Consequences

* Fresh clones do not contain credentials; builds fail with 401/403 until
  the developer configures authentication, which is expected and documented
  in the README.
* Tokens can be rotated per user without touching the repository.
* `.github/workflows/verify.yml` and `deployPackage.yml` now copy
  `settings.xml.example` to `$HOME/.m2/settings.xml` in the runner and export
  `GITHUB_ACTOR`/`GITHUB_TOKEN` (`MAVEN_GITHUB_TOKEN || secrets.GITHUB_TOKEN`
  for verification, `secrets.GITHUB_TOKEN` for release publishing), with
  least-privilege `permissions:` blocks. If organization packages cannot be
  read with the workflow token, configure a `MAVEN_GITHUB_TOKEN` repository
  secret with only `read:packages`.
* Old commits still contain the leaked token until revoked; revocation is
  the only effective remediation.

## Alternatives considered

* **Keep `settings.xml` with placeholders only** — rejected: still collides
  with developer config and encourages committing local files; a separate
  example file is cleaner.
* **Use `maven-settings` env only in POM** — GitHub Packages Maven auth
  still needs server credentials in settings; env substitution in
  `settings.xml.example` is the standard approach.
* **Vendor all `org.eblocker` dependency jars** — rejected: duplicates
  source and breaks release flow.

## Verification / open items

* `settings.xml` is absent from the tracked tree and `.mvn/maven.config` no
  longer forces `-s settings.xml` (deleted; wrapper config only).
* Verify the updated CI workflows pass on GitHub Actions (build/tests on
  Java 21/Node 24, release deploy/attestation) and contain no PAT; inspect
  workflow runs after push.
* Operational action outside this repo: confirm the leaked PAT was revoked;
  decide on git history rewrite (must be coordinated, disruptive).
