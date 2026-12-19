# ADR-0005: AngularJS 1.8 legacy UI with migration toward Vue 3/Vite/TypeScript

* **Status:** Accepted and **implemented** — all five SPAs (`setup`, `advice`, `controlbar`, `dashboard`, `settings`) are Vue 3 + Vite + TS; legacy AngularJS/Gulp/Browserify/Karma stack removed (462 Vitest tests in 35 files, Playwright smoke/E2E suite 21/21, KVM browser/iframe verification with fixes, UI-F6 polish, local-license UI and backup-dialog alignment).
* **Date:** 2026-12-18
* **Related:** `docs/UI_MIGRATION.md`, `docs/SECURITY_AUDIT.md`, `eblocker-ui/package.json`, `eblocker-ui/gulp.config.js`

## Context

The UI consists of AngularJS 1.8 SPAs built with Gulp 4, Browserify,
Babel, and Angular Material 1.1: `dashboard`, `settings` (admin console,
the largest), `setup`, `controlbar`, and `advice`. The unused `sample` SPA
was removed in the modernization branch, AngularJS was updated to 1.8.3,
and safe dependencies, URL token handling and `postMessage` targets were
cleaned up. Unit tests use Karma/Jasmine. AngularJS 1.x is end-of-life and
the dependency tree still carries a large security-audit backlog (`npm
audit`: 209 advisories before cleanup, 176 after; production findings
remain in AngularJS-ecosystem packages; see `docs/SECURITY_AUDIT.md`).

The UI talks to the backend exclusively over the REST API (mostly
`/api/adminconsole/*`, `/api/dashboard/*`, `/api/controlbar/*`,
`/api/advice/*`, static assets). The UI build is packaged into the
`eblocker-ui` Debian package (`/opt/eblocker-icap/htdocs`).

## Decision

1. **Short term:** keep the existing AngularJS SPAs working on Node 24 and
   the current backend contract while applying security prerequisites
   (CSP/header compatibility, dependency triage, test coverage in CI). No
   big-bang UI rewrite in phase 1.
2. **Direction:** replace the AngularJS SPAs with **Vue 3 + Vite +
   TypeScript**, migrating **SPA by SPA** (recommended order:
   `controlbar` or `setup` first for a small end-to-end slice, then
   `dashboard`, `advice`, and finally `settings`, with shared API
   clients/types and a shared design-system layer.
3. New UI code must not add AngularJS dependencies or patterns; new
   features on legacy SPAs should stay minimal until the target SPA is
   migrated.
4. Migration gates: REST contract tests, authentication/JWT/CSRF/CSP
   behavior, CSP no-unsafe-inline readiness, translation parity (EN/DE),
   accessibility checks, packaging into `eblocker-ui` `.deb`, and removal of
   Bower/Gulp/Browserify when the last SPA is migrated.
5. Keep the `/api/...` paths and `appContext` header semantics unless a
   versioned API change is explicitly agreed with the backend.

## Consequences

* The legacy UI remains a known risk until migrated; security fixes must be
  backported or mitigated at the HTTP header/reverse-proxy level in the
  meantime.
* SPA-by-SPA migration requires route/iframe isolation: `setup` embeds the
  control bar in an iframe, and pages communicate via `postMessage`; those
  boundaries must be preserved or redesigned deliberately.
* Vue 3/Vite/TypeScript adds a modern toolchain (Node 24 already available)
  and enables tree-shaking, typed API clients, and a smaller production
  dependency surface.
* Detailed priorities and prerequisites are in [UI_MIGRATION.md](../UI_MIGRATION.md).

## Alternatives considered

* **Incremental AngularJS dependency upgrades only** — rejected as the
  long-term direction: AngularJS 1.8 is EOL and key dependencies (Angular
  Material 1.1, angular-bootstrap 0.12) are unmaintained.
* **React or Svelte** — viable technically; Vue 3 was chosen for the
  planned migration because it maps directly onto the existing template/
  component structure and has a straightforward incremental path from
  AngularJS templates.
* **Full rewrite in one release** — rejected: too risky for an appliance UI
  with many admin workflows and only partial end-to-end tests.

## Verification / open items

* Decision implemented: all five SPAs are Vue 3 + Vite + TS; 462 Vitest
  tests in 35 files, `typecheck:vue`, Vite builds and `npm audit` (0
  findings) pass; Playwright smoke/E2E 21/21 passes on the Bookworm test
  device and final main VM.
* Visual/iframe/first-run verification and fixes (pause handoff, offline
  fallback license, blocked-page layout, first-run network state) are recorded
  in `docs/VM_BROWSER_VERIFICATION.md` and `docs/VM_BROWSER_FIXES.md`; UI-F6
  mobile polish and backup-dialog alignment in `docs/VM_UI_F6_FIXES.md` and
  `docs/VM_BACKUP_SECURITY_FIXES.md`; local-license and backup-v7 UI in
  `docs/LOCAL_LICENSE.md` and `docs/adr/0017-backup-v7-aead-and-f4.md`
  (18/18 EN and 18/18 DE license UI checks, 15/15 v7 backup-dialog checks).
* Track `npm audit` and dependency updates in `docs/SECURITY_AUDIT.md`;
  GitHub Actions CI wiring for the E2E suite remains to verify.
