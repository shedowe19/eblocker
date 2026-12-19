# eBlocker UI

## Requirements

- Node.js 24 (the Maven build uses Node.js 24.24.0)
- npm (included with Node.js)

## Application structure

All frontends are Vue 3 + TypeScript single-page applications built with Vite:

- `src-vue/setup` — setup page (`build/setup/`)
- `src-vue/advice` — controlbar advice overlay (`build/advice/`)
- `src-vue/controlbar` — controlbar (`build/controlbar/`)
- `src-vue/dashboard` — dashboard (`build/dashboard/`)
- `src-vue/settings` — admin console / settings (`build/settings/`)

The legacy AngularJS settings application, shared AngularJS code, Gulp/Karma
toolchain and development mock server have been removed. Shared static images
are copied from `src/img/` to `build/img/` by every Vite build. All locale JSON
files live in `src/locale/` and are imported directly by the Vite builds.

`src-vue/shared` contains the shared Vue/TypeScript utilities (API client,
in-memory session token handling, i18n formatter, routing, idle watcher,
system status service, postMessage hardening, date formatting and styles).

The dashboard and the settings admin console keep their JWT only in memory.
A login is therefore not persisted across a page reload: after reloading the
dashboard, admin actions require logging in again via the device menu; after
reloading the settings admin console, the login dialog is shown again when the
backend reports that a password is required.

## Install dependencies

Run `npm ci` in `eblocker-ui` to install the exact dependency versions from
`package-lock.json` (use `--no-audit --no-fund` to reduce noise).

## Development

Build all Vue apps into `build/`:

    npm run build:vue

The individual builds are available as `npm run build:vue:setup`,
`npm run build:vue:advice`, `npm run build:vue:controlbar`,
`npm run build:vue:dashboard` and `npm run build:vue:settings`. Each build
cleans only its own output directory and refreshes `build/img/`, so the builds
can run in any order without removing the other apps.

Vite dev servers can be started with:

    npm run dev:vue:setup
    npm run dev:vue:advice
    npm run dev:vue:controlbar
    npm run dev:vue:dashboard
    npm run dev:vue:settings

The dev servers serve their single-page app at their own origin; API calls
(`/api/...`, `/devices`, ...) still target the server origin and need a running
eBlocker backend/reverse proxy for real data.

Type-check the Vue/TypeScript sources with:

    npm run typecheck:vue

If you run the Icapserver as described in the [eblocker README](../README.md),
you should be able to access the UI at [localhost:3000](http://localhost:3000/).

## Tests

Run the Vitest unit/component tests with:

    npm run test:vue

`npm test` is an alias for `npm run test:vue`. The current suite has
**462 tests in 35 files** (including the pause-handoff/iframe, offline/local
license, UI-F6 polish, backup-dialog and backup-v7 regressions);
`npm run typecheck:vue` and `npm audit` are clean (0 vulnerabilities).

The Playwright browser smoke/E2E suite in `e2e/` checks all five SPAs,
security headers/CSP/HSTS, auth/token behavior and authenticated admin pages
against a running eBlocker (21 tests, also passing on the final main VM). It
uses `playwright-core` with a system Chromium/Chrome (no browser download):
`npm run test:e2e:test-device` for the running `eblocker-test-device`
container, or `npm run test:e2e` with `E2E_BASE_URL`/`E2E_HTTPS_URL` for
other targets. See [`e2e/README.md`](e2e/README.md). UI-F6 mobile
polish/touch-target fixes and backup-dialog alignment are documented in
[`docs/VM_UI_F6_FIXES.md`](../docs/VM_UI_F6_FIXES.md); cloud-free local
license UI is documented in [`docs/LOCAL_LICENSE.md`](../docs/LOCAL_LICENSE.md);
authenticated backup v6/v7/F4/F5/F6 live verification is in
[`docs/VM_BACKUP_SECURITY_FIXES.md`](../docs/VM_BACKUP_SECURITY_FIXES.md).

## Build package

Build the UI package with Maven:

    ./mvnw -pl eblocker-ui -am -DskipTests package

The Maven build installs Node.js 24.24.0 with `frontend-maven-plugin`, runs
`npm ci --no-audit --no-fund` and then `npm run build:vue` for all five Vue
apps. The outputs are packaged together with the shared images under
`/opt/eblocker-icap/htdocs` in the `.deb` package created in `eblocker-ui/target`.
