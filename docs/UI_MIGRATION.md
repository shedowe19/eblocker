# UI Migration Plan: AngularJS 1.8 → Vue 3 + Vite + TypeScript

* **Status:** **Completed** — all five SPAs (`setup`, `advice`, `controlbar`, `dashboard`, `settings`) are Vue 3 + Vite + TypeScript under `eblocker-ui/src-vue/`, build to `build/<spa>`; legacy AngularJS/Angular Material/Gulp/Browserify/Babel/Karma/jQuery/Express stack removed. **4.7.0 release preparation (2027-01-02; base main `ee5e71ae`; version bump `4.6.14` → `4.7.0`; published snapshot remains `v4.6.14`; no new 4.7.0 images)** updates the DE/EN release-notes/splash/message-center content to `4.7.0`/`v4.7.0` with three highlights (Tor strict mode, Personal Firewall decision transparency/Doctor/device analysis/statistics hub, WireGuard/updater/diagnostics privacy/history/HTTPS exceptions; published snapshot remains `v4.6.14` and no new images), keeps the 4.6.14/.../4.6.1 history note and updates the Vitest fixtures/assertions (`controlbar-helpers`, `controlbar-messages-pause`, `settings-app-auth`, `settings-i18n`, `ui-style-regressions`) with negative assertions against stale 4.6.14 current titles/links; suite **105 files / 1382 tests**, typecheck/five SPAs PASS. Evidence `/var/lib/eblocker-vm/evidence/4.7.0/prep/`. **4.6.14 final hotfix release (published snapshot; 2026-12-31, tag `v4.6.14` object `55d1fb47…` → merge `f033ec54`, Release ID `505269868`, 42 assets, 41/41 OK, APT 505 checks, VM106 **65/65 PASS**)** updates the DE/EN release-notes/splash/message-center content to `4.6.14`/`v4.6.14` with three highlights (hotfix device list export over the real HTTP server with non-conflicting `type` parameter and real HTTP integration tests; all 4.6.13 contents retained incl. Calimer fixes/features, README and CoreDNS `0.9-13`; no new 4.6.14 images and follow-ups), keeps the 4.6.13/.../4.6.1 history note and updates the Vitest fixtures/assertions (`controlbar-helpers`, `controlbar-messages-pause`, `settings-app-auth`, `settings-i18n`, `ui-style-regressions`) with negative assertions against stale 4.6.13 current titles/links; suite remains **760 Vitest tests in 60 files**, typecheck/five SPAs PASS, VM106 UI 4.6.14 11/11 (Splash EN+DE 4.6.14 3 highlights/link `v4.6.14`, Message Center 4.6.14, core smoke 7/7); evidence `/var/lib/eblocker-vm/evidence/4.6.14/{prep,vm106-final}/REPORT.md`. **4.6.13 final release (historical; released as v4.6.13; tag `v4.6.13` object `d7849c74…` → merge `1b4644b5`, Release ID `505189937`, 42 assets, 41/41 OK, APT 505 checks, VM106 **61/65 PASS** with 4 FAIL = DEFECT-1 device export fixed in 4.6.14)** (release/4.6.13 based on `main` `c16376ee`) updates the DE/EN release-notes/splash/message-center content to `4.6.13`/`v4.6.13` with four highlights (firewall/DNS/device-switch + backend data quality; backup/restore/reset security + central domain rules; UI features and fixes; all 4.6.12 contents retained, new README, verification, no new 4.6.13 images and follow-ups), keeps the 4.6.12/.../4.6.1 history note, renders `LI_4` in `SplashView.vue` when present (used for the fourth highlight), and updates the Vitest fixtures/assertions (`controlbar-helpers`, `controlbar-messages-pause`, `settings-app-auth`, `settings-i18n`, `ui-style-regressions`) with negative assertions against stale 4.6.12 current titles/links; suite remains **760 Vitest tests in 60 files**, typecheck/five SPAs PASS, VM106 UI 4.6.13 11/11 (Splash EN+DE 4.6.13 4 highlights/link `v4.6.13`, Message Center, quick-help "percentage", events search 100→78 + pagination, core smoke 7/7); evidence `/var/lib/eblocker-vm/evidence/4.6.13/{prep,vm106-final}/REPORT.md`. **4.6.12 final release (historical for 4.6.13/4.6.14)** (2026-12-31, tag `v4.6.12` object `5f4749ae…` → merge `e475fbdb`, Release ID `505019748`, 42 assets, 41/41 OK, APT 505 checks, VM106 **63/63 PASS**) updates the DE/EN release-notes/splash/message-center content to `4.6.12`/`v4.6.12` with three highlights (boot-time Developer Mode guard verification/lockdown incl. root hash removal in `/etc/shadow` and `/etc/shadow-`, fail-closed cases and unchanged active Developer Mode; VM106 live verification incl. tamper/fail-closed/active/deactivation and boot-time limit; all 4.6.11 contents retained, tests, no new 4.6.12 images, follow-ups), keeps the 4.6.11/.../4.6.1 history note, and updates the Vitest fixtures/assertions (`controlbar-helpers`, `controlbar-messages-pause`, `settings-app-auth`, `settings-i18n`, `ui-style-regressions`) with negative assertions against stale 4.6.11 current titles/links; suite remains **695 Vitest tests in 52 files**, typecheck/five SPAs PASS, VM106 UI 4.6.12 11/11 (Splash EN+DE 4.6.12 with 3 highlights/link `v4.6.12`, Message Center 4.6.12, core smoke 7/7), evidence `/var/lib/eblocker-vm/evidence/4.6.12/{prep,vm106-final}/REPORT.md`. **4.6.11 final release (historical; superseded by 4.6.12/4.6.13/4.6.14)** (2026-12-31, tag `v4.6.11` → merge `204299e7`, Release ID `504918617`, 42 assets, canonical 41/41 OK, APT 505 checks, VM106 **72/72 PASS**) updates the DE/EN release-notes/splash/message-center content to `4.6.11`/`v4.6.11` with three highlights (Developer Mode activation/license service/Ed25519 token; Developer page tabs + fixed 100x30 Jetty WebSocket web console; license admin canonical external URL `https://apt-eblocker.clawsucht.eu/license/` with `302` -> `/license/admin`, LAN fallback only, temporary `/etc/hosts`), keeps the 4.6.10/.../4.6.1 history note, renders `LI_4` in `SplashView.vue` only when present (`i18n.has`), and updates the Vitest fixtures/assertions (`controlbar-helpers`, `controlbar-messages-pause`, `settings-app-auth`, `settings-i18n`, `ui-style-regressions`); suite **695 Vitest tests in 52 files** (including Developer Mode tests from PR #58), typecheck/five SPAs PASS, VM106 UI 4.6.11 11/11 (Splash EN/DE 4.6.11 with 3 highlights/link `v4.6.11`, Message Center 4.6.11, core smoke 7/7), evidence `/var/lib/eblocker-vm/evidence/4.6.11/{prep,vm106-final}/REPORT.md`. **4.6.10 final release** (2026-12-30, tag `v4.6.10` → merge `89321ba0`, Release ID `504233110`, 42 assets, canonical 41/41 OK, APT 505 checks, VM106 **285/285 PASS**) updates the DE/EN release-notes/splash/message-center content (four highlights: security hardening, OpenSSH 10.7p2, DNS over TCP/53, CoreDNS 0.9-12; history 4.6.9/…, no new images), renders `LI_4` in `SplashView.vue`, updates version metadata (`4.6.10`) and the related Vitest fixtures/assertions; the suite remains **608 Vitest tests in 48 files**. The local DNS zones diagnostics hint (DE/EN) now states that `/stats` only counts queries answered by the `localzones` plugin and not connections refused before CoreDNS. Tests: **608 Vitest tests in 48 files** plus **22 Playwright smoke/E2E tests** in the 4.6.10 suite (`eblocker-ui/e2e/`, 22 pass/0 fail/0 skip on final VM106 for 4.6.10 and 4.6.9; 21 tests on the older Bookworm test device); final VM106 UI regression **120/120** (Splash 2/2, Message-Center 1/1, Branding/Legal/Help 14/14, badge `6,34:1` 2/2, Dark 14/14, status filter 19/19 + fixture/cleanup 2/2, nav 42/42, update 2/2, E2E 22/22), evidence `/var/lib/eblocker-vm/evidence/4.6.10/vm106-final/REPORT.md`; visual/iframe/first-run verification and fixes are in [VM_BROWSER_VERIFICATION.md](VM_BROWSER_VERIFICATION.md) / [VM_BROWSER_FIXES.md](VM_BROWSER_FIXES.md), UI-F6 mobile polish/local-license UI and backup-dialog alignment in [VM_UI_F6_FIXES.md](VM_UI_F6_FIXES.md) and [LOCAL_LICENSE.md](LOCAL_LICENSE.md), and authenticated backup v6/v7/F4/F5/F6 in [VM_BACKUP_SECURITY_FIXES.md](VM_BACKUP_SECURITY_FIXES.md); Maven runs `npm ci` + Vite build; all SPAs served with strict CSP.
* **Related ADRs:** [ADR-0005](adr/0005-angularjs-legacy-ui-vue-migration.md),
  [ADR-0008](adr/0008-security-baseline-and-password-reset-boot-proof.md).
* **Scope:** `eblocker-ui` (all AngularJS SPAs) and the small backend changes
  needed to serve the migrated bundles without changing the REST API.

## 1. Current state

* **Framework:** Vue 3.5 + Vite 8 + TypeScript 7.1 (`@typescript/native`, with the `@typescript/typescript6` API under the `typescript` alias for `vue-tsc`) + Vitest 5 across all SPAs; runtime npm dependencies limited to `vue` and `moment`; Chart.js 4 for dashboard charts; self-contained CSS per app (orange/dark eBlocker design). Legacy AngularJS 1.8, Angular Material, ui-router, angular-translate, jQuery, Gulp, Browserify, Babel 6, Karma/Jasmine, Bower and the dev Express server are removed.
* **Build/test:** Vite builds per SPA into `build/{setup,advice,controlbar,dashboard,settings}` (`npm run build:vue`); `src/img` copied to `build/img` by `vite.static-assets.mts`; locales imported from `src/locale`. `npm ci` + `npm test` (Vitest/jsdom, current suite 1382 tests in 105 files for 4.7.0 preparation; 4.6.14: 760/60; 4.6.13: 760/60; 4.6.12: 695/52; 4.6.11: 695/52; 4.6.10: 608 tests in 48 files) + `npm run typecheck:vue`; Playwright smoke/E2E (`npm run test:e2e` / `test:e2e:test-device`, `playwright-core`, no browser download) lives in `eblocker-ui/e2e/`; Maven runs `npm ci` and `npm run build:vue` only.
* **SPAs:**

  | SPA | Stack | Location | Tests | Notes |
  | --- | --- | --- | --- | --- |
  | `settings` (admin console) | **Vue 3 + Vite + TS (migrated)** | `src-vue/settings` | Vitest (full UI suite 1382 tests in 105 files for 4.7.0 preparation; 4.6.14: 760/60; 4.6.13: 760/60; 4.6.12: 695/52; 4.6.11: 695/52; 4.6.10: 608/48) | All admin routes/groups: auth/login/logout/reset (boot-gated), activation/license with Developer Mode card (PR #58: activate/deactivate against license service, status), new Developer page tabs Access/Logs & Debug/Services/Certificates/Tools incl. DNS/system tools and browser web console (fixed 100x30 PTY over Jetty WebSocket with one-time ticket; route/state added in `src-vue/settings`), home/update/about/legal, system (password, diagnostics, events, backup, reset, status, tasks, time/language), devices, users/parental control, filters/analysis/manual recording, SSL/trusted apps/domains, Tor/VPN, DNS (including the 4.6.9 tab “Lokale DNS-Zonen” / “Local DNS zones”, route `#!/dns/localzones`, state `dnslocalzones`, rule editor, six warnings, diagnostics with 4.6.10 scope hint, inline 13-type test and confirmed DHCP-router takeover), network, mobile/OpenVPN, doctor, splash/standby/pending/print; in-memory JWT (re-auth on reload), authenticated blob downloads, safe rich text, no token URLs. |
  | `dashboard` | **Vue 3 + Vite + TS (migrated)** | `src-vue/dashboard` | Vitest 88 | All 20 cards, drag/columns/collapse/polling, ADMINDASHBOARD login/logout/renewal, device selection/remote dashboard, `/mobileSetup`/`/httpsguide` wizards, `/blocked/...`/redirect pages, actions/console/logout, Chart.js 4 rendering, in-memory JWT (admin re-auth on reload), hardened iframes/RichText. |
  | `controlbar` | **Vue 3 + Vite + TS (migrated)** | `src-vue/controlbar` | Vitest | Overlay/iframe UI with menus for filtering, anonymization, cloaking, user/PIN, pause, SSL checks, messages, online time, dashboard/settings links; hardened postMessage close, 13 entries, dialogs, responsive CSS. Tracker and Ads menu domain rows are accessible expandable buttons (PR #48) showing the exact blocked requests/URLs per domain (path/query/fragment, keyboard Enter/Space, long-URL wrapping, dark/light, DE/EN labels; UI-only, no backend change). PR #49 formats those blocked URLs (`blockedUrlFormat.ts` + `BlockedUrlParams.vue`): origin/path prominent, parameter rows and fragments separate, URL decoding per component/parameter and nested values such as `ddforward` up to two levels, values over 120 characters shortened with the full masked value in `title`; sensitive parameter names, JWT-like values, long hex/Base64 tokens, path tokens, credentials and fragments are masked as `••••` before rendering so raw tokens never reach the DOM, `title` or `aria` (no new i18n keys; PR #54 local DNS zones UI brings the suite to 608 tests in 48 files; final 4.6.9 VM106 evidence `/var/lib/eblocker-vm/evidence/4.6.9/vm106-final/REPORT.md` and `/var/lib/eblocker-vm/evidence/local-dns-zones/`). 4.6.10 final release updates release/patch messages and fixtures (`controlbar-helpers`, `controlbar-messages-pause`, `settings-app-auth`, `settings-i18n`, `ui-style-regressions`) to `4.6.10`/`v4.6.10`, extended assertions for hardening/OpenSSH/DNS over TCP/53/CoreDNS/history/no images; still 608 tests in 48 files. Evidence `/var/lib/eblocker-vm/evidence/4.6.10/prep/REPORT.md` and `/var/lib/eblocker-vm/evidence/4.6.10/vm106-final/REPORT.md`. 4.6.11 preparation updates release/patch messages and fixtures to `4.6.11`/`v4.6.11` (3 highlights + history, negative assertions against stale 4.6.10 titles/links; SplashView renders LI_4 only when present); suite 695 tests in 52 files; evidence `/var/lib/eblocker-vm/evidence/4.6.11/prep/REPORT.md`. 4.6.14 final hotfix release updates release/patch messages and fixtures to `4.6.14`/`v4.6.14` (3 highlights: device export hotfix via real HTTP/`type` param/real HTTP tests; all 4.6.13 contents retained; no new images/follow-ups; negative assertions against stale 4.6.13 titles/links); suite 760 tests in 60 files; VM106 UI 4.6.14 11/11 (Splash EN+DE 4.6.14, Message Center 4.6.14, core smoke 7/7); evidence `/var/lib/eblocker-vm/evidence/4.6.14/{prep,vm106-final}/REPORT.md`. 4.6.13 final release updates release/patch messages and fixtures to `4.6.13`/`v4.6.13` (4 highlights: firewall/DNS/device-switch + backend data quality, backup/restore/reset security + central domain rules, UI features/fixes, all 4.6.12 retained/new README/no images/follow-ups; negative assertions against stale 4.6.12 titles/links); suite 760 tests in 60 files; VM106 UI 4.6.13 11/11 (Splash EN+DE 4.6.13, Message Center, quick-help, events, core smoke 7/7); evidence `/var/lib/eblocker-vm/evidence/4.6.13/{prep,vm106-final}/REPORT.md`. 4.6.12 final release updates release/patch messages and fixtures to `4.6.12`/`v4.6.12` (3 highlights for boot guard/VM106 live/no new images + 4.6.11 history, negative assertions against stale 4.6.11 titles/links); suite remains 695 tests in 52 files; VM106 UI 4.6.12 11/11 (Splash EN+DE 4.6.12, Message Center 4.6.12, core smoke 7/7); evidence `/var/lib/eblocker-vm/evidence/4.6.12/{prep,vm106-final}/REPORT.md`. |
  | `setup` | **Vue 3 + Vite + TS (pilot done)** | `src-vue/setup` | Vitest | First-run/activation wizard (network status, device status, license status); embeds controlbar iframe with origin/source-checked messages. |
  | `advice` | **Vue 3 + Vite + TS (pilot done)** | `src-vue/advice` | Vitest | Welcome/reminder overlays opened from injected content; countdown, license reminder, postMessage close with hardened target origin. |
  | `shared` | Vue/TS | `src-vue/shared` | Vitest | Typed API/session (in-memory JWT, blob download), i18n, hash routing, idle/system status, dates, postMessage hardening, notifications, pause handoff, filter types, base CSS, download helper. |

* **Serving:** backend `StaticFileController` serves `documentRoot`
  (`/opt/eblocker-icap/htdocs` on appliances; `eblocker-ui/build` in dev),
  redirects `/` → `/settings/`, `console` → `/dashboard/#!/console`,
  `https://…/https` → `/dashboard/#!/httpsguide`. The SPAs use hash-bang
  routes (`#!/...`) and fetch APIs under `/api/adminconsole/...`,
  `/api/dashboard/...`, `/api/controlbar/...`, `/api/advice/...`, etc.
* **Auth:** each SPA obtains a JWT (`/api/token/{appContext}` or
  `/api/adminconsole/authentication/token/{appContext}`) and sends
  `Authorization: Bearer …` plus an `appContext` header on login/token
  calls. All five SPAs keep tokens in memory only (settings/dashboard admin
  sessions re-authenticate after reload); `localStorage` holds only the
  one-time 60s dashboard pause handoff. Tokens are never placed in download
  URLs (diagnostics, recorder CSV, config backup, OpenVPN configs use
  `Authorization` + blob downloads; the legacy URL-generating endpoint was
  removed). `postMessage` targets are narrowed and origin/source validated
  in setup/controlbar-inlay.
* **i18n:** JSON files `lang-{settings,dashboard,setup,controlbar,advice,shared}-{en,de}.json`
  (EN/DE parity required; `lang-sample-*` was removed with the sample SPA).
* **Licensing:** `package.json`/`bower.json` previously declared `UNLICENSED`
  and `1.6.0-SNAPSHOT`; the modernization branch sets `EUPL-1.2` and
  `4.7.0` release preparation (published release `v4.6.14`; lockfile updated; legacy `bower.json` removed).

## 2. Goals and non-goals

**Goals**

1. Retire AngularJS 1.8, Angular Material 1.1, Bower/Gulp/Browserify from
   the shipped UI by migrating each SPA to Vue 3 + Vite + TypeScript.
2. Reduce production dependency risk (`npm audit` after migration: **0
   findings** via npm `overrides` for the dev/test chain
   `editorconfig 4.0.3`/`glob 15.0.8`/`minimatch 11.0.18`; legacy stack 209
   baseline removed) and enable modern CSP without `unsafe-eval` (done for
   all five Vue SPAs).
3. Preserve all existing backend REST APIs, deep links/workflows, EN/DE
   translations, and appliance packaging (`eblocker-ui` `.deb` to
   `/opt/eblocker-icap/htdocs`).
4. Establish automated tests suitable for a component/SPA migration (unit,
   API contract, browser E2E smoke, accessibility checks).

**Non-goals (this plan)**

* Backend API redesign or framework migration (Guice stays; RestExpress has been replaced by Jetty 12 + in-house HTTP layer in this branch, see ADR-0009).
* Visual redesign beyond replacing Angular Material components with a
  consistent Vue component library/tokens (can be incremental).
* Rewriting the injected control-bar inlay script inside
  `eblocker-icapserver/src/main/resources/html-inlays` (separate,
  security-sensitive asset — track separately).

## 3. Prerequisites (do these before migrating SPAs)

### 3.1 Test and contract prerequisites

1. **API inventory and contract tests:** enumerate every endpoint used by
   each SPA (`PATH` constants under `src/*/app/service`), checkpoint
   request/response shapes with backend integration/mock tests. Backend
   tests currently use JUnit 5/Mockito; add contract fixtures for UI-critical
   endpoints (auth, devices, filters, SSL, Tor/VPN, registration, backup,
   diagnostics, updates, parental control).
2. **Browser E2E harness:** **implemented** as Playwright smoke/E2E
   (`eblocker-ui/e2e/`, `playwright-core`, 22 tests in the 4.6.9 suite;
   21 on the older test device; run against `eblocker-test-device` via
   `npm run test:e2e:test-device`). Covers all five
   SPAs over HTTP/HTTPS (assets, titles, rendered content, console/page
   errors), strict CSP/security headers/HSTS, JWT `tv`/revocation, token
   context boundaries, dashboard metadata narrowing, and authenticated admin
   pages (license, devices with `Test Device`, filter, system, system status,
   logged in with no-password bootstrap). Still manual/CI follow-ups:
   interactive setup/controlbar iframe messaging flows, CRUD mutations,
   blocked/redirect pages, and wiring the suite into CI with a seeded
   backend/test device.
3. **CI on Node 24:** keep `node -v` 24.24.x in UI CI; replace legacy
   Karma-only gate with unit tests (Vitest/Jest for Vue) + E2E smoke as
   SPAs migrate. Ensure `CHROME_BIN`/headless Chromium is available.
4. **Characterization tests for existing JS:** keep Karma specs passing
   while AngularJS remains; port specs per SPA as behavior tests before
   deleting Angular code. Increase coverage on shared services (security,
   language, system, device, filter) first.

### 3.2 Security prerequisites

1. **HTTP header baseline from backend** (ADR-0008/SEC-03): **implemented** —
   shared `SecurityHeaders` adds `X-Content-Type-Options: nosniff`,
   `X-Frame-Options: SAMEORIGIN` (omitted for framed `controlbar/` and
   `advice/` paths), `Referrer-Policy: same-origin`, `Permissions-Policy`,
   HTTPS-only HSTS and strict per-SPA CSP (`frame-ancestors 'self'`, `*` for
   embedded advice/controlbar) on static and API responses. Verified for all
   five Vue SPAs over HTTP/HTTPS on the Bookworm test device, by the
   Playwright smoke/E2E suite and on the KVM browser lab (`VM_BROWSER_*`
   documents; hashed Vite assets, no inline scripts; Vite dev server must not
   be used in production). Mobile cosmetic/accessibility follow-ups remain in
   `VM_BROWSER_FIXES.md` §6.
2. **Token storage and lifecycle:** **implemented** — in-memory store per
   SPA with explicit re-auth/renew on reload; tokens are never persisted
   except the one-time 60s dashboard pause handoff. Backend JWT signing key
   persists at `/opt/eblocker-icap/keys/jwt-signing.key` (tokens survive
   restart), and server-side revocation (`token_revocation_epoch`, claim
   `tv`) invalidates user-session tokens after credential changes; handle
   401 by re-running the token/renew/login flow.
3. **`postMessage` hardening:** replace `postMessage(data, '*')` with
   explicit `targetOrigin` (e.g. `window.location.origin`) and validate
   `event.origin`/`event.source` on receivers; do not remove the setup ↔
   controlbar iframe contract without a replacement test.
4. **XSS review:** AngularJS `ng-bind-html`/translation HTML and injected
   templates need audit; Vue migration must avoid `v-html` with untrusted
   data, add a sanitizer policy, and add CSP.
5. **Dependency hygiene:** refresh lockfile on Node 24; triage prod
   advisories (`npm audit --omit=dev`) for anything reachable; replace
   unmaintained libs (`moment` → `Intl`/`date-fns`, `chart.js` →
   current Chart.js/ECharts, `ng-idle` → simple visibility/idle composable,
   `jQuery`/`jQuery UI` → Vue components). Pin and review licenses
   (EUPL compatibility).
6. **CSRF/clickjacking:** API uses bearer tokens (not cookies), so CSRF is
   limited, but verify no cookie-auth endpoints exist and frame-ancestors
   permits only intended same-origin/controlbar embedding; controlbar
   injection on third-party pages is via injected script/DOM, not iframe,
   and must keep CSP nonce handling (`InsertToolbarProcessor`).
7. **Remove license metadata drift:** set `license` to `EUPL-1.2` and align
   version in `package.json`/`bower.json` (bower removed eventually).

### 3.3 Build/packaging prerequisites

1. **Toolchain decision:** Vue 3 + Vite + TypeScript + Vue Router +
   Pinia (or lightweight composables); pick one component library compatible
   with the eBlocker theme (e.g. Vuetify 3 or custom design tokens). Bundle
   with `base` per SPA so assets resolve under `/settings/`, `/dashboard/`,
   etc., and keep hash routing (`createWebHashHistory`) initially to
   preserve `#!/...` deep links; later migrate to history routing with
   backend fallback redirects.
2. **Multi-SPA output layout:** keep `eblocker-ui/build/{settings,dashboard,setup,controlbar,advice}/index.html`
   and `/img`, `/locale` paths compatible with `StaticFileController` and
   `eblocker-ui` Debian packaging (currently `src>/build` → `/opt/eblocker-icap/htdocs`).
   Avoid changing backend URLs during migration; add aliases/redirects only
   if a path changes.
3. **Shared packages:** create `eblocker-ui/packages/api-client` (typed
   endpoints/DTOs), `packages/auth`, `packages/i18n` (load existing
   translation JSON keys; enforce EN/DE key parity in CI), `packages/ui`
   (theme/components/icons). Avoid duplicating API paths in each SPA.
4. **Maven integration:** update `eblocker-ui/pom.xml` frontend build from
   `npm ci && gulp build --quickrun` to `npm ci && npm run build` (Vite),
   keeping Node 24 download, `quickrun` semantics (skip tests/minify off),
   and `.deb` packaging. Remove Bower/Gulp/Browserify once last SPA is off
   AngularJS.
5. **Translations:** keep locale file names/keys compatible during
   transition; new Vue i18n loads the same or converted JSON. CI check for
   missing DE/EN keys and unused keys.

## 4. Prioritized SPA migration order

Scoring considers size, risk, dependency on shared services, and value as a
pilot.

| Priority | SPA | Size / risk | Why this order |
| --- | --- | --- | --- |
| 0 | **Shared tooling + pilot (`advice`, `setup`) — DONE** | Small SPAs; low/medium risk | Implemented in `src-vue/`: shared typed API/session/i18n/routing/idle/system utilities, Vite configs, 62 Vitest tests, Gulp/Maven/deb integration. `setup` keeps the controlbar iframe contract; `advice` keeps welcome/reminder workflows. |
| 1 | **`controlbar` — DONE** | Small SPA (15 specs), high security sensitivity (iframe/postMessage, per-site actions, JWT in memory) | Migrated in `src-vue/controlbar` (62 new Vitest tests at migration; legacy controlbar sources removed; Karma now 233 tests). Security fixes: scoped listeners, no HTML injection, proper promise rejection/cache reset, hardened postMessage; interactive iframe/Pause verification and cross-site handoff fix documented in `VM_BROWSER_VERIFICATION.md` / `VM_BROWSER_FIXES.md`. |
| 2 | **`dashboard` — DONE** | Medium (~1.1 MB, 20 specs, 20 cards) | Migrated in `src-vue/dashboard`: all routes/cards/wizards/blocker/redirect pages, auth/dialogs/i18n/charts, 88 new Vitest tests (212 total at migration); legacy dashboard removed, Karma now 143 tests; visual/blocked-page verification and gap fix in `VM_BROWSER_*`. |
| 3 | **`settings` — DONE** | Largest (~26.7k LOC, 204 JS files, 229 templates) | Migrated in `src-vue/settings`: 63 views, 39 dialogs, router/guards/auth/login/reset, all route groups; 220 settings Vitest tests at migration (full suite now 462 tests in 35 files with shared/activation/browser-fix/UI-F6/backup-dialog/local-license tests), in-memory JWT, authenticated downloads, safe rich text, CSP added server-side. Legacy `src/settings` removed. |
| 4 | **Cleanup — DONE** | — | All AngularJS sources/shared/styles/server, Gulp/Browserify/Babel/Karma/JSHint/JSCS configs and npm dependencies removed; Maven UI build simplified to `npm ci` + `npm run build:vue`; `package-lock.json` updated (462 Vitest tests in 35 files, no Karma); `npm audit`: 0 findings (dev/test chain pinned via `overrides`); Playwright smoke/E2E suite added (`eblocker-ui/e2e/`, 21 tests green on test device and final main VM); visual/iframe/first-run verification and browser fixes documented in `VM_BROWSER_VERIFICATION.md` / `VM_BROWSER_FIXES.md`, UI-F6/local license/backup dialogs in `VM_UI_F6_FIXES.md` / `LOCAL_LICENSE.md` / `VM_BACKUP_SECURITY_FIXES.md`. |

### Per-SPA migration workflow

For each SPA:

1. **Inventory:** list routes, controllers/components, services/API calls,
   events/`postMessage`, localStorage/sessionStorage usage, translations,
   and tests. Write a short migration note in `docs/` or the PR.
2. **Behavior tests first:** snapshot current behavior with E2E/contract
   tests against the AngularJS SPA (before changing it); add missing backend
   contract tests.
3. **Scaffold Vue app** in `eblocker-ui` with Vite config for that entry,
   TypeScript strict mode, typed API client, auth composable, i18n loader,
   theme.
4. **Strangle/parallel serve:** build both or route the SPA entry to the new
   bundle behind a flag/path while preserving URLs, auth context
   (`appContext`), and static asset paths. Because SPAs are independent
   HTML entry points, cutover can be per-SPA (and per-route for
   `settings` via hash-route dispatch or a nested build).
5. **Parity checklist:** every route/action works; EN/DE strings complete;
   responsive/phone layout; keyboard/focus and ARIA basics; error/loading/
   empty states; token expiry/restart re-auth; no wildcard `postMessage`;
   CSP passes with no console violations; no sensitive data in
   localStorage/logs.
6. **Remove old SPA** once E2E + manual smoke pass; delete obsolete specs,
   imports, translations keys only after confirming no other SPA uses them;
   update Maven build and package size.

## 5. Testing strategy

| Layer | Tooling | Scope |
| --- | --- | --- |
| Unit/component | Vitest + Vue Test Utils (new); existing Karma/Jasmine while AngularJS remains | Composables, stores, components, i18n, auth logic. |
| API contract | Backend JUnit tests + recorded/mock fixtures; MSW or similar in UI tests | Request/response shapes for `/api/adminconsole/*`, `/api/dashboard/*`, `/api/controlbar/*`, `/api/advice/*`, `/api/token/*`. |
| E2E smoke | Playwright smoke/E2E suite (`eblocker-ui/e2e/`, `playwright-core`, 22 tests in final 4.6.9 VM106 verification, 22 pass/0 fail/0 skip; 21 tests on the older test device/final main VM; CI wiring pending) | Five SPAs HTTP/HTTPS, headers/CSP/HSTS, auth/revocation/context, dashboard narrowing, admin license/devices/filter/system/status pages; visual/iframe/first-run flows verified on KVM browser lab (`VM_BROWSER_*`); UI-F6 mobile polish and backup-dialog/backup-flow checks verified in `VM_UI_F6_FIXES.md` and `VM_BACKUP_SECURITY_FIXES.md` §5.2. |
| Accessibility | axe-core in E2E/component tests; manual keyboard pass | WCAG 2.2 AA basics: labels, focus order, contrast, dialogs, tables. |
| Security checks | CSP/header smoke tests (`curl -I`, browser console); `npm audit`; secret scan; `postMessage` origin tests | Headers (SEC-03), tokens not persisted in localStorage, no wildcard messaging, no untrusted `v-html`. |
| Visual/responsive | Screenshot snapshots where practical; manual matrix | Desktop + mobile widths; existing CSS breakpoints. |

## 6. Risks and mitigations

| Risk | Impact | Mitigation |
| --- | --- | --- |
| API drift during migration | Broken views across SPAs | Contract tests/fixtures; change backend API only with client updates; keep typed client generated/checked in CI. |
| Auth regression (JWT contexts, `appContext` header, token renewal) | Lockout/admin console unusable | Shared auth package with unit/E2E tests; verify against `SecurityProcessor`/`DashboardAuthorizationProcessor` rules; no token in localStorage. |
| CSP breaks AngularJS or control bar injection | Blank pages or missing toolbar | Stage CSP (`Content-Security-Policy-Report-Only` first in dev), test both legacy AngularJS and injected controlbar; tighten per SPA as migrated. |
| `postMessage` / iframe contract breakage (setup ↔ controlbar, advice) | Setup wizard/controlbar fails | Document message schema, use typed wrapper, origin/source checks, E2E tests. |
| Packaging/paths change break appliances | 404 assets after `.deb` update | Keep output paths identical (`build/<spa>`), test built `.deb` in VM/simulator via `StaticFileController` redirects. |
| Scope creep in `settings` | Migration stalls | Route-by-route delivery; reuse shared components; no visual redesign unless required. |
| Loss of translations/accessibility | Regression in DE/EN and a11y | i18n key parity check, axe tests, manual review. |
| Dependency supply chain | New toolchain introduces vulnerabilities | Pin lockfile, `npm ci`, audit in CI, minimal dependencies, review licenses. |

## 7. Rough delivery slices (indicative, not estimates)

1. **Foundation + pilot (`advice`, `setup`) — DONE:** API inventory, Vite
   workspace, shared packages, typed API/session/i18n, 62 Vitest tests,
   Gulp/Maven/deb integration.
2. **Controlbar — DONE:** Vue 3/Vite/TS migration with parity checklist,
   62 additional Vitest tests (124 total), legacy sources removed, Karma
   reduced to 233 tests; messaging/auth hardening and CSP-compatible build;
   PR #48 adds accessible expandable Tracker/Ads domain rows with exact
   blocked URLs (UI-only, no backend change); PR #49 adds readable/decoded/
   structured blocked-URL rendering with masking of sensitive parameters,
   JWT-like and long tokens, path tokens, credentials and fragments before
   rendering (raw tokens never reach DOM/title/aria; no new i18n keys;
   UI 597 tests in 47 files at PR #49, browser evidence
   4.6.8/controlbar-url-display); PR #54 adds the settings local DNS zones
   tab/route `#!/dns/localzones` with rule editor, validation, six warnings,
   diagnostics, inline 13-type test and confirmed DHCP-router suggestion
   (UI suite now 608 tests in 48 files; final 4.6.9 VM106 verification:
   local DNS zones UI 22/22 + E2E 8/8, regression UI 118/118, total 245/245
   PASS + 15/15 final check; evidence
   `/var/lib/eblocker-vm/evidence/4.6.9/vm106-final/REPORT.md`).
3. **Dashboard — DONE:** `src-vue/dashboard` with all cards/routes/wizards/
   blocker pages, 88 Vitest tests (212 total), legacy sources removed,
   Karma reduced to 143 tests; dashboard CSP added server-side.
4. **Settings — DONE:** `src-vue/settings` with all route groups, 220
   settings Vitest tests at migration plus activation-fallback and
   browser-fix/UI-F6/backup-dialog/local-license/DNS-local-zones regressions
   (current total: 608 tests in 48 files), legacy sources removed.
5. **Cleanup — DONE:** AngularJS/Gulp/Browserify/Karma removed, Maven UI
   build simplified to `npm ci` + Vite, `package-lock`/audit updated,
   docs/README/CHANGELOG updated, Playwright smoke/E2E suite added (21 tests
   green on the test device and final main VM), visual/iframe/first-run
   verification and fixes in `VM_BROWSER_*`, UI-F6 mobile polish in
   `VM_UI_F6_FIXES.md`, cloud-free local license UI in `LOCAL_LICENSE.md` and
   authenticated backup v6/v7/F4/F5/F6 in `VM_BACKUP_SECURITY_FIXES.md`;
   remaining: CI wiring.

## 8. Exit criteria

* No AngularJS/Angular Material/Bower/Gulp/Browserify in shipped UI
  dependencies/build; `npm audit` reports 0 findings (dev/test chain pinned
  via `overrides`; keep tracking upstream updates via Dependabot).
* All five SPAs built by Vite/TS, served with strict CSP, and packaged in
  `eblocker-ui` `.deb`; documentRoot paths and redirects unchanged.
* E2E smoke (Playwright suite implemented, 21/21 passing on test device and
  final main VM), contract tests, accessibility checks, and CSP/header tests
  pass locally; visual/iframe/first-run verification completed on the KVM
  browser lab with F2/F3/F5 and UI-F6 fixed (`VM_BROWSER_FIXES.md`,
  `VM_UI_F6_FIXES.md`); CI wiring on Node 24 remains to verify.
* JWTs not persisted in `localStorage`; wildcard `postMessage` removed;
  final header set recorded in `docs/SECURITY_AUDIT.md`.
* EN/DE translation parity verified; feature parity confirmed by manual
  smoke on desktop and mobile.
