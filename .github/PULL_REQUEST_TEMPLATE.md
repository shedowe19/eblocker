## Summary

Describe what this PR changes and why. Link related issues (`Fixes #...`,
`Refs #...`) and ADRs/docs if applicable.

## Type of change

- [ ] Bug fix
- [ ] New feature / enhancement
- [ ] Security hardening
- [ ] Refactoring / cleanup (no behavior change)
- [ ] Build / packaging / CI
- [ ] Documentation only
- [ ] Breaking change (describe migration/compatibility below)

## How has this been tested?

List commands run and results, and any manual/appliance tests. Be explicit
about what could not be verified and why.

- [ ] `./mvnw clean test` (or relevant module tests, e.g.
      `./mvnw -pl eblocker-icapserver -am test`)
- [ ] UI tests (`./mvnw -pl eblocker-ui -am test` or
      `cd eblocker-ui && npm ci && npm test`; `CHROME_BIN` set if needed)
- [ ] Package build (`./mvnw ... package`) / manual smoke test (describe)
- [ ] Not applicable / explain:

## Checklist

- [ ] Change is focused on one logical topic and follows `.editorconfig` /
      existing code style.
- [ ] New source files include the EUPL-1.2 header matching surrounding
      files (see `CONTRIBUTING.md`); existing copyright/licence notices are
      preserved.
- [ ] No credentials, tokens, private keys, `settings.xml`, real
      registration data, or personal data are included in code, logs,
      screenshots, or docs.
- [ ] Tests were added or updated for behavior changes; no failing/skipped
      tests were hidden without explanation.
- [ ] Documentation is updated where behavior/build steps changed
      (`README.md`, `docs/ARCHITECTURE.md`, `docs/RUNBOOK.md`,
      `docs/DATA_FLOW.md`, `docs/SECURITY_AUDIT.md`, `docs/UI_MIGRATION.md`,
      module README).
- [ ] If `configuration.properties` changed:
      `python3 tools/generate-config-reference.py` was run and
      `docs/configuration-reference.md` is updated
      (`--check` passes).
- [ ] `CHANGELOG.md` has an entry under `[Unreleased]` for user-visible,
      security, build, or documentation changes.
- [ ] Security impact considered (auth/JWT, reset flow, headers,
      permissions/keys, update/registration endpoints, network scripts,
      dependencies); new security-sensitive behavior has tests and a risk
      note. Remaining risks are recorded in `docs/SECURITY_AUDIT.md` rather
      than left implicit.
- [ ] Any unverified/external-repo claim is marked "to verify".

## Breaking changes / deployment notes

Describe any API, persistence/Redis migration, packaging, configuration,
permission, or compatibility impact and required upgrade steps.
