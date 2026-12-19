# Contributing to eBlocker

Thank you for helping improve eBlocker. This repository contains the Java
backend/ICAP server, TLS certificate validator, Debian base configuration,
and the Vue 3 UI. The wider ecosystem lives in the
[eblocker organization](https://github.com/eblocker); see
[docs/ECOSYSTEM.md](docs/ECOSYSTEM.md).

## Development setup

Follow [README.md](README.md) to install prerequisites (JDK 21 for the build
toolchain targeting Java 17 bytecode, Maven Wrapper `./mvnw`, Node 24 for UI
work, Redis)
and configure Maven authentication for GitHub Packages with
[`settings.xml.example`](settings.xml.example) and the
`GITHUB_ACTOR`/`GITHUB_TOKEN` environment variables.

**Never commit credentials** or a real `settings.xml`; see
[SECURITY.md](SECURITY.md).

## Branch and pull-request policy

* The main development branch is `develop` (observed default branch of the
  upstream repository). Open pull requests against `develop` unless
  maintainers ask for a different target or a release branch.
* Create a topic branch per change (e.g. `fix/...`, `docs/...`,
  `feature/...`). Keep pull requests focused on one logical change; split
  refactorings from behavior changes and avoid unrelated formatting churn.
* Do not push directly to `develop` or release branches. Do not merge your
  own unreviewed PR unless you are a maintainer following the project's
  merge policy.
* Large/risky changes (schema migrations, authentication, network/firewall
  scripts, build/CI, licence changes) should start with an issue or draft PR
  and, where appropriate, an ADR in [docs/adr/](docs/adr/).

## Commits and pull requests

* Write commit messages in the imperative present tense
  (`Fix ICAP response for ...`, `Add ...`), with a short subject and, when
  useful, a body explaining **why** and how the change was verified. No
  strict commit-message prefix format is currently mandated; follow the
  surrounding git history.
* Reference related issues in the PR description (and commit body where
  helpful): `Fixes #123`, `Refs #456`.
* Fill in the pull-request template, including tests run and any security
  or configuration impact.
* Keep changes consistent with the existing code style (`.editorconfig`: 4
  spaces, UTF-8, trimmed trailing whitespace). Do not reformat untouched
  files.

## Licensing of contributions and EUPL headers

The repository is licensed under the **EUPL-1.2** (see
[LICENSE.md](LICENSE.md)). By submitting a contribution you agree it is
provided under the same licence.

* New source files (Java, JavaScript, shell scripts, etc.) must include the
  EUPL-1.2 header used by the surrounding files in that module, with the
  current year and the appropriate copyright holder (existing files show
  both `eBlocker Open Source UG (haftungsbeschraenkt)` and
  `eBlocker Open Source GmbH` styles; match the module's recent files and
  do not misstate your employer/ownership).
* Do not remove or alter existing copyright/licence notices.
* No CLA or DCO sign-off is currently required by this repository. If
  maintainers introduce one, it will be documented here and in the PR
  template; do not assume a sign-off is mandatory until then.
* New third-party dependencies must have licences compatible with EUPL-1.2
  distribution. Call out new dependencies in the PR description.

Example header (copy the exact block from a neighboring file and adjust the
year/holder):

```java
/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
```

## Tests and verification

Run the relevant checks before opening a PR (see [README.md](README.md) for
full commands):

```sh
./mvnw clean test                       # all Maven modules (includes UI tests)
./mvnw -pl eblocker-icapserver -am test # backend only
./mvnw -pl eblocker-ui -am test         # UI via Maven (Node 24 + Chrome)
```

* **Backend changes:** add or update JUnit 5 (Jupiter) tests (Mockito is
  available) for new or changed behavior; JUnit 4/Vintage is no longer used.
  Tests that touch Redis use `jedis-mock` or dedicated test helpers; avoid
  requiring a live appliance.
* **UI changes:** add/update Vitest tests (`src-vue/__tests__/`). For
  direct Node 24 work: `cd eblocker-ui && npm ci && npm test` (also
  `npm run typecheck:vue` and `npm run build:vue`).
* **Scripts/network/config changes:** verify shell syntax (`sh -n`/`bash -n`)
  and document hardware/systemd prerequisites. Changes to network/firewall,
  updater, reset, or `script_wrapper` interactions need explicit manual
  verification notes in the PR.
* **Security-sensitive changes** (authentication, JWT, password reset,
  headers, TLS/keys, permissions, update/registration endpoints) need
  tests plus a short threat/risk note and reviewer with security context.
* If a test cannot run in your environment, say so and why; do not delete
  or skip failing tests without maintainer agreement.

## Documentation expectations

* Keep documentation and behavior in sync:
  * user/developer steps and prerequisites: [README.md](README.md);
  * architecture/flows/ports: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md);
  * external destinations/privacy: [docs/DATA_FLOW.md](docs/DATA_FLOW.md);
  * operations/recovery: [docs/RUNBOOK.md](docs/RUNBOOK.md);
  * security status: [docs/SECURITY_AUDIT.md](docs/SECURITY_AUDIT.md);
  * decisions: ADRs in [docs/adr/](docs/adr/) (use the template);
  * domain terms: [docs/GLOSSARY.md](docs/GLOSSARY.md);
  * ecosystem repos: [docs/ECOSYSTEM.md](docs/ECOSYSTEM.md).
* **Configuration changes:** if you add/change keys in
  `eblocker-icapserver/src/main/resources/configuration.properties`, rerun
  `python3 tools/generate-config-reference.py` and commit the updated
  [docs/configuration-reference.md](docs/configuration-reference.md).
  `python3 tools/generate-config-reference.py --check` verifies freshness.
  Description comments should be placed directly above the key; credential
  values are redacted automatically, but do not add real secrets.
* **Visible changes:** add an entry under `[Unreleased]` in
  [CHANGELOG.md](CHANGELOG.md) following Keep a Changelog categories.
* Mark anything you could not verify (hardware, external repo, concurrent
  work) explicitly as "to verify" instead of asserting it.
* Keep English documentation concise and practical; existing docs are in
  English. German UI/localization changes should update both EN and DE
  locale files.

## Reporting bugs and security issues

* Bugs/features: use the GitHub issue templates in
  `.github/ISSUE_TEMPLATE/`.
* **Vulnerabilities: do not open a public issue.** Follow
  [SECURITY.md](SECURITY.md) for private disclosure via GitHub Security
  Advisories.
* When attaching logs or diagnostics, remove secrets and personal data
  (device names, MAC/IP addresses, license keys, tokens, diagnostics
  bundles; see [docs/RUNBOOK.md](docs/RUNBOOK.md) §7).
