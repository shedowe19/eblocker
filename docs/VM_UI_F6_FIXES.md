# VM UI F6 Polish and Backup Dialog Contract Alignment

Date: 2026-12-18. Status: Part A (F6) and Part B (backup dialog UI contract)
implemented and verified in `eblocker-ui` on a disposable KVM clone.

> **Final integration note:** the latest clean build
> `4.1.2.20261218170058` combines these UI changes with cloud-free local
> FAMLFT license UI, backup-v7/F4 and local-APT/jdeb fixes. It was verified
> live on a fresh KVM clone (local-license UI 18/18 EN + 18/18 DE, v7 backup
> dialog 15/15) and installed on the persistent main VM via APT (E2E 21/21,
> focused license/update UI 18/18; see [LOCAL_LICENSE.md](LOCAL_LICENSE.md),
> [VM_BACKUP_SECURITY_FIXES.md](VM_BACKUP_SECURITY_FIXES.md) §6,
> [APT_SERVER.md](APT_SERVER.md) and `evidence/final-all/`). Current totals:
> backend 2314 tests, certificate-validator 73, UI 462 Vitest tests in 35
> files. Earlier integration stage `4.1.2.20261218161713` (v6 backup
> authentication/F5/F6) had 37/37 UI backup-flow checks. The per-track
> evidence below used intermediate UI package `4.1.2.20261218160601` and
> backend `4.1.2.20261218144426`.

This document covers two follow-up tracks in `eblocker-ui`:

* **Part A — F6 mobile polish** from `docs/VM_BROWSER_FIXES.md` §6 and
  `docs/VM_BROWSER_VERIFICATION.md` F6 (advice heading wrap, mobile settings
  header truncation, touch targets below 32 px, advice mobile CLS).
* **Part B — backup dialog UI contract alignment** for the password-based
  authenticated backup format v6 and unsigned legacy backups, based on the
  backend contract implemented in parallel in `eblocker-icapserver`.

Only `eblocker-ui/**` and this new document were changed by this track. The
parallel `eblocker-icapserver` working-tree changes were not modified. No
commits or pushes were made. Evidence is under
`/var/lib/eblocker-vm/evidence/ui-f6/`.

## 1. Packages, lab and browser setup

* **New UI package (after, intermediate per-track build; superseded by final
  `4.1.2.20261218161713`):**
  `/tmp/opencode/eblocker/eblocker-ui/target/eblocker-ui_4.1.2.20261218160601_all.deb`
  (2,766,328 bytes, SHA-256
  `cf9a71be3d80f0eee94d83a87dbaadef10150330a5d8c3f2190d3e3122c92148`).
  Built with
  `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -B -ntp -DskipTests -pl eblocker-ui -am package`
  (log: `evidence/ui-f6/logs/ui-package-build.log`).
* **Before/baseline UI package:** `eblocker-ui_4.1.2.20261218144426_all.deb`
  (SHA-256 `2d5a0427817f2a9e2288d6a9438efddcdecdf6f721539950360993fbc3161982`),
  installed first on a fresh overlay of
  `/var/lib/eblocker-vm/disks/baseline-eblocker-vm.qcow2` for the before
  measurements.
* **Backend package (installed unchanged, not modified by this track):**
  `/tmp/opencode/eblocker/eblocker-icapserver/target/eblocker-icapserver_4.1.2.20261218144426_all.deb`
  (SHA-256 `72cbcc08cfac183bb57b33bb409252f1a69d60d6a890584733d4bcf26d3f1df2`).
* **Lab clone:** `/var/lib/eblocker-vm/labs/ui-f6` (qcow2 overlay from the
  baseline disk), SSH 22224, host forwards 23211/23654, MAC
  `52:54:00:eb:20:04`, local tunnel ports 13301/13744/3002 plus 3001 for the
  dashboard SSL self-test. The main VM `eblocker-vm` and Docker container
  `eblocker-test-device` were only read (status) and were not stopped,
  restarted or re-provisioned.
* **Browser harness:** Playwright 1.61.1 with system Chrome
  (`/root/.local/bin/chrome-no-sandbox`), locale `de-DE`, desktop
  1280×900 and mobile 390×844 (and a narrow 320×700 check), X-Forwarded-For
  scoped to eBlocker origins on the loopback tunnel.
* **Evidence scripts:** `evidence/ui-f6/scripts/` contains the before/after
  probes (`f6-probe.mjs`, `cls-probe.mjs`, `f6-extra-probe.mjs`) and copies of
  the regression scripts (`visual-check.mjs`, `iframe-check.mjs`,
  `pause-check.mjs`, `blocked-check.mjs`, `f3-license-check.mjs`,
  `measure-gap.mjs`). Package checksums are in
  `evidence/ui-f6/package-sha256.txt`.

## 2. Part A — F6 mobile polish

### 2.1 Advice mobile heading and CLS

**Root cause of the heading wrap and CLS.** Two related layout issues were
reproduced and measured with `scripts/cls-probe.mjs`
(`json/cls-probe-before-mobile.json`):

* On 390 px mobile the title row had only ~137 px left for ` - Welcome` at
  30 px after the 179 px logo, so `-` and `Welcome` broke onto separate visual
  lines (`eBlocker 4 -` / `Welcome`).
* CLS was **not** caused by the first-run notification toast (the toast is
  fixed and was inserted afterwards at ~93 ms). The actual shift was at
  ~91 ms: the advice logo `<img>` had no intrinsic dimensions until its SVG
  loaded (`rect width=0, height=40` at insertion at ~81 ms). When the SVG
  arrived, the logo took 179 px, the title rewrapped, the frame grew from
  461 px to 487 px and the vertically centred `.advice-parent` moved from
  `y=192` to `y=179`. That single shift produced CLS **0.1146** on mobile
  (desktop was already 0).

**Fix (`advice/components/WelcomeView.vue`, `advice/styles/advice.css`):**

* Added explicit logo dimensions `width="179" height="40"` matching the SVG
  aspect ratio (`282.832 × 63.2`), so the browser reserves the logo width
  before the SVG arrives. This removed the layout shift on both mobile and
  desktop without changing the final desktop appearance.
* Mobile (`max-width: 599px`): logo height 32 px, title size
  `clamp(18px, 5.6vw, 22px)` with `line-height: 1.2`, margin reset and
  `white-space: nowrap`; the title stays on one line at 390 px and 320 px
  without overflow. Desktop keeps the original 40 px logo and 30 px title.
* The advice notification close button gets a 44×44 px hit area on mobile/coarse
  pointers (visible icon stays 20 px); notification padding was tightened to
  keep the banner compact.

**Measured result:**

| Metric | Before (390×844) | After (390×844) |
| --- | --- | --- |
| Advice title line boxes | 2 | **1** |
| Logo width at insertion | 0 px → 179 px after load | 143 px reserved immediately (32 px high) |
| Advice mobile CLS | **0.1146** (shift at 91 ms, `.advice-parent`) | **0** (no layout-shift entries) |
| Advice small targets | 1 (`notification-close` 28×28) | **0** (close button 44×44) |
| Horizontal overflow | none | none |

Screenshots: `screenshots/before-f6/http/mobile/advice.png` →
`screenshots/after-f6/http/mobile/advice.png`; detailed traces in
`json/cls-probe-before-mobile.json` and `json/cls-probe-after-mobile.json`
(desktop after: `json/cls-probe-after-desktop.json`, CLS 0).

### 2.2 Mobile settings header truncation

**Root cause.** On 390 px the logged-in mobile toolbar rendered the hamburger
button plus the bold `eBlocker 4` brand text (113 px) and two 44 px action
buttons. Only 103 px remained for `License & Update` (139 px at 1.1 rem), so
the `white-space: nowrap; overflow: hidden; text-overflow: ellipsis` title was
truncated. The same title is shown by both `settings` and `admin-license`, on
HTTP and HTTPS (4 clipped elements in the before matrix).

**Fix (`settings/components/Toolbar.vue`, `settings/styles/settings.css`):**

* On mobile (≤599 px) the brand text is replaced by the compact eBlocker
  shield icon (existing `/img/eBlocker_icon_white.svg`, 35 px), keeping the
  brand visible while freeing the header width. Desktop (≥1280 px) and tablet
  (600–1279 px) behavior is unchanged.
* On mobile the title no longer uses ellipsis clipping: `white-space: normal`,
  `overflow: visible`, `text-overflow: clip`, `overflow-wrap: anywhere`,
  `line-height: 1.15`. Normal titles fit on one line in the widened heading;
  exceptionally long titles wrap instead of being cut off. Desktop rules are
  untouched.

**Measured result (mobile 390×844, HTTP probe):**

| Metric | Before | After |
| --- | --- | --- |
| `settings` / `admin-license` clipped titles | 1 each (4 across HTTP+HTTPS) | **0** |
| Title client width / scroll width (`License & Update`) | 103 / 139 px | **185 / 185 px** |
| Title white-space / overflow | `nowrap` / `hidden` + ellipsis | `normal` / `visible` + clip |
| Full visual matrix clipped mobile | **4** | **0** |

Screenshots: `screenshots/before-f6/http/mobile/settings.png` →
`screenshots/after-f6/http/mobile/settings.png` (and the `ui-f6` matrix
screenshots under `screenshots/ui-f6/`).

### 2.3 Touch targets below 32 px

All fixes use `@media (max-width: 599px), (pointer: coarse)` so desktop
pointer layouts stay unchanged, while visible icons remain compact:

| Target | Before | After | Implementation |
| --- | --- | --- | --- |
| Controlbar pagination arrows | 24×24 | **44×44** | Button enlarged, visual icon still 24 px; centre kept (`top: 3px`, `left/right: 55px`) |
| Advice notification close | 28×28 | **44×44** | Button 44×44, 20 px icon centred |
| Dashboard dropdown toggles (header/device, menu) | 28×28 | **44×44** | Button 44×44, 24 px icon centred |
| Dashboard card title expand/collapse toggles (14 cards) | height 24 | **height 44** | Button min-height 44; card header padding reduced (4 px vertical) so overall header stays 52 px |
| Dashboard notification close | 24/28 | **44×44** | Mobile rule for `.notification-close` |
| Dashboard HTTPS "load dashboard via HTTP" link | 159×16 | **min-height 44** | Inline-flex link with 44 px hit area |
| Settings Help buttons | 66×30 | **66×44** | `min-height: 44px` |
| Settings icon edit buttons (devices etc.) | 28×24 | **44×44** | `min-width/min-height: 44px` |
| Settings notification close | 18×18 icon (small hit box) | **44×44** | Mobile rule for `.settings-notification-region .notification-close` |
| Controlbar notification close | 28×28 | **44×44** | Mobile rule for `.notification-close` |

**Measured result (mobile probe, `json/f6-after.json`):**

* Controlbar nav buttons: `rect 44×44` (`x=105`/`253`, icon still 24×24 at
  `x=263`), visible positioning matches the previous screenshot centre.
* Dashboard dropdown toggles: 44×44 (`x=242.19` and `x=334`); card title
  toggle height 44 while header total remains 52 px.
* Settings Help button: 66×44; settings icon button: 44×44.
* `smallTargets` on mobile (HTTP probe): advice 1→0, controlbar 2→0,
  dashboard 16→0, settings/admin pages 15→0; full HTTP+HTTPS matrix:
  **71 → 0** remaining small targets (desktop remains 0).

Screenshots: `screenshots/before-f6/http/mobile/{advice,controlbar,dashboard,settings}.png`
vs. `screenshots/after-f6/http/mobile/...` and the full `ui-f6` matrix
screenshots.

### 2.4 F6 test coverage

* `advice-app.spec.ts` now asserts the reserved logo dimensions
  (`width="179" height="40"`) so the CLS fix cannot regress silently.
* CSS/media-query behavior is verified by the browser probes and the full
  visual matrix (jsdom does not apply CSS layout); all existing advice,
  controlbar, dashboard and settings interaction tests remain green.
* After metrics summary: `json/f6-before-after-summary.json`,
  `json/f6-before.json`, `json/f6-after.json`, `json/ui-f6-visual.json`.

## 3. Part B — Backup dialog UI contract alignment

### 3.1 Backend contract implemented by the parallel session

The UI aligns with the backend working-tree contract (read-only reference for
this track):

* Backup format v6 is authenticated with a password-derived HMAC. Export
  requires a non-empty password; the response reference has
  `passwordRequired=true, signed=true`.
* Upload returns `{ fileReference, passwordRequired, signed }`; v6 has
  `passwordRequired=true, signed=true`, legacy v1–v5 has `signed=false` with
  `passwordRequired` taken from the manifest.
* Verify/import requests send `{ fileReference, password, includeKeys,
  allowUnsigned, clientFileName }`. For v6 a non-empty password is always
  required (even with `includeKeys=false`); `includeKeys` controls key/secret
  restore (default true). Legacy unsigned archives are only accepted with
  `allowUnsigned=true`, otherwise the backend returns
  `adminconsole.config_backup.error.unsigned_backup`.
* Backend error codes mapped by the UI:
  `password_required`, `unsigned_backup`, `integrity_failed`,
  `invalid_password`, `corrupted`, `unsupported_version`, `verification_failure`,
  `import_failure`, etc. The local restore-from-USB endpoints accept
  `RestoreBackupCredentials` with `password`, `includeKeys`, `allowUnsigned`.

### 3.2 UI changes

* **`settings/services/system.ts`**
  * Added `ConfigBackupReference`, `ConfigBackupExportResult`,
    `ConfigBackupImportRequest`, `ConfigBackupVerifyResult`,
    `RestoreBackupCredentials` and `configBackupErrorKey()` (normalizes
    lower/upper-case backend codes to `ADMINCONSOLE.CONFIG_BACKUP.ERROR.*` and
    falls back to a generic locale key).
  * `ConfigBackupService.exportConfig(password)` now always sends
    `{ passwordRequired: true, password }` and rejects an empty/whitespace
    password locally with `ADMINCONSOLE.CONFIG_BACKUP.ERROR.PASSWORD_REQUIRED`.
  * `verifyConfig` / `importConfig` take a typed request and always send
    `fileReference`, `password`, `includeKeys`, `allowUnsigned`, and
    `clientFileName`.
  * `RestoreFromBackupService.verifyConfig` / `importConfig` take
    `RestoreBackupCredentials` and send `password`, `includeKeys`,
    `allowUnsigned` (defaults: includeKeys true, allowUnsigned false).
* **`ConfigBackupExportDialog.vue` and `ConfigBackupExportToDriveDialog.vue`**
  * Removed the dead `includeKeys=false` path in the export dialog: both
    dialogs always show the two password fields and require a non-empty
    password with matching confirmation, then call `exportConfig(password)`
    (which sends `passwordRequired=true`).
  * Catch and display `password_required` and other backend codes through the
    normalizer (`ERROR.PASSWORD_REQUIRED` and friends); export result
    references are validated before download/write.
* **`ConfigBackupImportDialog.vue`**
  * Reads `signed` and `passwordRequired` from the upload response;
    `includeKeys` defaults to true on every upload and its flag is always sent.
  * **Signed v6:** password field is always visible and mandatory regardless of
    the `includeKeys` checkbox; unchecking `includeKeys` keeps the password
    and shows the skip warning, skips key restore via `includeKeys=false`, and
    never clears the password. Password is always sent.
  * **Legacy (`signed=false`):** shows a prominent warning banner (EN/DE) that
    the old backup is not cryptographically authenticated plus an explicit
    confirmation checkbox; the Verify button is disabled and the action guards
    until confirmed, then `allowUnsigned=true` is sent for both verify and
    import. Legacy backups without a password requirement keep the password
    optional when `includeKeys` is checked; legacy manifests with
    `passwordRequired=true` require the password when keys are included.
  * Error handling shows localized messages for `password_required`,
    `unsigned_backup`, `integrity_failed`, `invalid_password` (with retry
    guidance), `corrupted`, `unsupported_version`, `verification_failure`,
    `import_failure` and unknown codes mapped to the step fallback. An
    `unsigned_backup` rejection also reveals the legacy warning/confirmation.
* **`RestoreFromBackupView.vue`**
  * Password field is always visible and is no longer cleared when
    `includeKeys` is unchecked; `includeKeys` defaults to true and both
    `includeKeys` and `allowUnsigned` are sent to the restore endpoints.
  * Since the restore-from-USB endpoint exposes only `isBackupAvailable`
    (boolean), legacy detection is error-driven: an `unsigned_backup` response
    shows the legacy warning + confirmation checkbox, disables Verify until
    confirmed, and retries with `allowUnsigned=true`; `password_required` marks
    the password mandatory for subsequent submissions. All contract errors are
    shown inline with localized messages instead of raw keys.
* **`locale/lang-settings-{en,de}.json`**
  * Added EN/DE keys for `ERROR.PASSWORD_REQUIRED`, `ERROR.UNSIGNED_BACKUP`,
    `ERROR.INTEGRITY_FAILED`, `ERROR.INVALID_PASSWORD`, `LEGACY.WARNING`,
    `LEGACY.CONFIRM`, `LEGACY.CONFIRM_REQUIRED`,
    `INCLUDE_KEYS.WARNING_SKIPPED`; updated password-required/export wording.
  * EN/DE key parity is enforced by the existing `settings-i18n.spec.ts` test.

### 3.3 Contract tests

* `settings-core-services.spec.ts`: updated export/verify/import/restore
  request-shape assertions, local empty-password rejection, and a new test
  mapping `password_required`, `integrity_failed`, `unsigned_backup` and
  `invalid_password` to upper-case UI keys.
* `settings-dialogs.spec.ts`: export validation (no includeKeys checkbox),
  `password_required` errors in both export dialogs, signed v6 upload/verify/
  import/reboot, v6 mandatory password with `includeKeys=false` and
  `includeKeys=false` flag, legacy warning + confirmation + `allowUnsigned=true`
  with optional password, legacy `passwordRequired=true` validation,
  `integrity_failed`/`corrupted`/`password_required`/`invalid_password`
  handling, and German legacy strings.
* New `settings-backup-view.spec.ts` (4 tests): v6 flags and password
  retention, `password_required` + local validation, legacy unsigned warning/
  confirmation/`allowUnsigned=true`, and invalid_password/integrity_failed/
  corrupted display.
* Existing `settings-app-*`, `settings-dialogs`, `settings-core-services`,
  `settings-i18n` tests remain green (no tests removed or weakened).

Live backend/VM verification of the backup flow was completed in the
integration session on a fresh KVM clone with the final backend/UI packages:
37/37 UI backup-flow checks passed (export password required, v6 password
mandatory even with `includeKeys=false`, valid v6 verify/import, EN/DE
integrity error for tampered v6, legacy warning + confirmation + verify, no
page/CSP/asset/unexpected console errors). Evidence:
`/var/lib/eblocker-vm/evidence/backup-security/04-ui-backup-flow.json` and
`ui/*.png`; see [VM_BACKUP_SECURITY_FIXES.md](VM_BACKUP_SECURITY_FIXES.md) §5.2.

## 4. Verification summary

| Check | Result | Evidence |
| --- | --- | --- |
| `npm run typecheck:vue` | exit 0 | `logs/ui-typecheck.log` |
| `npm run test:vue` | **35 files, 454 tests passed** (was 34/443; +11 tests: 1 service, 6 dialog, 4 restore view; no tests removed) | `logs/ui-tests.log` |
| `npm run build:vue` | exit 0 (Vite chunk-size warnings only) | `logs/ui-build.log` |
| `npm audit --audit-level=low` | `found 0 vulnerabilities` (exit 0) | `logs/ui-npm-audit.log` |
| Maven UI package | `BUILD SUCCESS`; package `eblocker-ui_4.1.2.20261218160601_all.deb`, 2,766,328 bytes, SHA-256 `cf9a71be3d80f0eee94d83a87dbaadef10150330a5d8c3f2190d3e3122c92148` | `logs/ui-package-build.log`, `package-sha256.txt` |
| Full visual regression (after package) | **48/48 targets OK**, 0 console/page/CSP errors, 0 failed requests, 0 horizontal overflow, 0 broken images, clipped desktop/mobile **0/0**, small targets desktop/mobile **0/0**, max CLS **0.0069** (advice mobile 0) | `json/ui-f6-visual.json`, `logs/regression-run.log`, `screenshots/ui-f6/` |
| Interactive iframe/controlbar suite | **80/80 checks passed**: standalone desktop 20/20 HTTP + 20/20 HTTPS, mobile pagination 4/4 each, inlay 16/16 each; no inlay console/page/CSP errors | `json/interactive-iframe.json`, `logs/regression-run.log` |
| Pause handoff (top-level + cross-site) | Top-level **3/3**; cross-site HTTP **2/2** (`pausing=297` → stop `0`, popup `#!/main?anchor=PAUSE`, handoff present) | `json/pause-handoff.json`, `logs/regression-run.log` |
| F3 license fallback | **10/10 checks passed** (setup/admin, desktop/mobile); setup row `eBlocker license: eBlocker Family Lifetime (Offline activation)`; admin values `eBlocker Family`, `Offline activated`, `eBlocker Family Lifetime (Cube)`, `WOL, BAS, PRO, FAM`, `eBlocker VM`; no dash placeholders/hidden labels | `json/f3-license-check.json`, `logs/regression-run.log` |
| F5 blocked pages | **12/12 targets OK**, 0 horizontal overflow, 0 clipped elements, 0 broken images, 0 app/CSP errors; the embedded third-party DuckDuckGo iframe emits its known `Permissions policy violation: unload` console message on the 3 `access-denied-domain` targets (same as before, not from eBlocker UI) | `json/blocked-pages.json`, `screenshots/blocked/`, `logs/regression-run.log` |
| F5 gap measurement | **16 px** desktop and **16 px** mobile (before 526/364 px); search top/bottom 389.94/674.47 desktop, 495.89/780.42 mobile; `scrollHeight == clientHeight` (834/834, 778/778) | `blocked-search-gap-measurement.txt`, `logs/regression-run.log` |
| Narrow 320 px probe | Advice heading 1 line (no overflow); settings title wraps to 2 lines (40 px high, client = scroll = 115 px) without ellipsis/overflow; dashboard no horizontal overflow; screenshots under `screenshots/after-f6/narrow320/` | `json/f6-extra-probe.json`, `logs/f6-extra-probe.log` |
| Touch-target measurement (390 px) | Advice close 44×44; settings compact icon 35×35 with brand text hidden; HTTPS "load dashboard via HTTP" link 159×44 | `json/f6-extra-probe.json`, `json/f6-after.json` |

## 5. Cleanup and remaining points

* The clone was stopped via the helper overrides, `LABDIR`
  (`/var/lib/eblocker-vm/labs/ui-f6`) was removed and the temporary env file
  was deleted. Both SSH tunnels exited; lab ports
  `22224/23211/23654/13301/13744/3002/3001` are free and no `ssh -N` tunnels
  remain (`logs/cleanup.log`).
* Main VM `eblocker-vm` is unchanged (pid 968969, ports
  `22022/23000/23443` listening) and Docker container `eblocker-test-device`
  is still running (`Up 9 hours`); neither was stopped, restarted or
  re-provisioned. Evidence remains under
  `/var/lib/eblocker-vm/evidence/ui-f6/` (14 MB).
* The parallel `eblocker-icapserver` working-tree changes visible in
  `git status` belong to the backend session and were only read for the
  read-only DTO compatibility check; this track changed only
  `eblocker-ui/**` and added `docs/VM_UI_F6_FIXES.md`. No commits or pushes
  were made.

* Remaining notes:
  * The legacy warning in `RestoreFromBackupView` is shown after the backend
    rejects an unsigned archive because `isBackupAvailable` is only a boolean;
    this still guarantees explicit confirmation before `allowUnsigned=true` is
    sent. The upload-based `ConfigBackupImportDialog` already knows `signed`
    from the upload response and shows the warning before the first attempt.
  * F6 touch-target and mobile header/title rules are scoped to
    `max-width: 599px` / `(pointer: coarse)`; desktop (1280×900) screenshots and
    metrics remain unchanged.
  * Live backup export/upload/verify/import against the final backend was
    verified on a fresh KVM clone in the integration session (see §3.3 and
    `VM_BACKUP_SECURITY_FIXES.md` §5.2); the clone and its lab directory were
    removed afterwards.
