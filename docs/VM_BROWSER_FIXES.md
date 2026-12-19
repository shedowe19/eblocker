# VM Browser Findings: Fixes and Verification

Date: 2026-12-18. Status: fixed and verified on a disposable KVM clone.
This document records the fixes for browser findings F2, F3 and F5 from
[VM_BROWSER_VERIFICATION.md](VM_BROWSER_VERIFICATION.md), the verification of
F4 with the lifecycle backend package
`eblocker-icapserver_4.1.2.20261218140826_all.deb`, and the remaining F6
follow-ups. Only `eblocker-ui` was changed by this track; no backend code and
no shared documentation was modified here. Final integration note: the latest
clean build `4.1.2.20261218170058` combines these UI fixes with local license,
backup v7/F4, jdeb/APT and UI-F6 changes and was installed on the persistent
main VM via APT; the E2E suite (21/21) and focused license/update UI checks
(18/18) passed there (see [VM_VERIFICATION.md](VM_VERIFICATION.md) §6,
`LOCAL_LICENSE.md`, `APT_SERVER.md` and `CHANGELOG.md`). The lab evidence below
used the per-track UI package `4.1.2.20261218142321` and backend package
`4.1.2.20261218140826`.

> **Update (final integration):** F6 mobile polish (advice heading wrap,
> settings toolbar ellipsis, small touch targets, CLS observation) and the
> backup-dialog contract alignment were fixed and verified in
> [VM_UI_F6_FIXES.md](VM_UI_F6_FIXES.md) (mobile CLS 0.1146→0, clipped titles
> 4→0, small targets 71→0, 48/48 visual targets; final clone backup-flow
> checks 37/37). The original F6 follow-up notes below are preserved as
> historical context only.

## 1. Scope, packages and lab

* **UI changes:** `eblocker-ui/src-vue/...` and `eblocker-ui/src/locale/...`
  (see §5), plus 9 new Vitest cases and this document.
* **New UI package:**
  `/tmp/opencode/eblocker/eblocker-ui/target/eblocker-ui_4.1.2.20261218142321_all.deb`
  (2,762,272 bytes, SHA-256
  `f2b9e77c23826556bdd3fa3bd329b8b35918ff19b98b0a652f83f4d64dc01b3b`).
  Built with
  `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -B -ntp -DskipTests -pl eblocker-ui -am package`
  (the Maven frontend plugin ran `npm ci --no-audit --no-fund` and
  `npm run build:vue`; log in `evidence/ui-fix/ui-package-build.log`).
* **Backend package used for F4/F1 verification:**
  `/tmp/opencode/eblocker/eblocker-icapserver/target/eblocker-icapserver_4.1.2.20261218140826_all.deb`
  (SHA-256
  `5a41a19609b5ad043e0c964838b117879e41409bf8c1b6e6c26a9afcadcbf8c9`),
  installed unchanged together with the new UI package on a fresh overlay of
  `/var/lib/eblocker-vm/disks/baseline-eblocker-vm.qcow2`
  (`LABDIR=/var/lib/eblocker-vm/labs/browser-fix`, SSH 22223, HTTP 23210,
  HTTPS 23653, MAC `52:54:00:eb:20:03`). Both package checksums are in
  `evidence/ui-fix/package-sha256.txt` and `package-install.log`.
* **Host tunnel / browser:** SSH tunnel `13300 -> 3000`, `13743 -> 3443`,
  `3001 -> 3001`; Playwright 1.61.1 with system Chrome 159 and browser locale
  `de-DE`; `X-Forwarded-For` scoped to eBlocker origins as before.
* **Evidence:** `/var/lib/eblocker-vm/evidence/ui-fix/` (JSON, logs,
  screenshots, scripts; all screenshots were inspected). The earlier
  before-state evidence remains under `/var/lib/eblocker-vm/evidence/ui/`.

## 2. F2 — Cross-site iframe Pause handoff

### Cause

The Controlbar wrote the pause JWT into its own `localStorage` and opened
`/dashboard/#!/action/pause` as a top-level popup. When the Controlbar runs as
a cross-site iframe (the normal inlay case), Chromium storage partitioning
gives the iframe a separate `localStorage` partition; the top-level dashboard
popup cannot read it, so the pause request was skipped and the device stayed
unpaused (`pausing=0`). Same-site/top-level runs worked only because the
partition happened to be shared.

### Fix

* `shared/utils/pause-handoff.ts`
  * Keeps the existing `writePauseHandoff` / `consumePauseHandoff`
    `localStorage` fallback for same-window and same-site/top-level flows.
  * Adds a short-lived handshake protocol:
    `eblocker-pause-handoff-request` / `eblocker-pause-handoff` with a
    `requestId`, `token`, `expiresAt` (60 s TTL) and a 2 s handshake timeout.
  * `parsePauseHandoffRequest` / `parsePauseHandoffResponse` enforce
    `event.origin === own origin`, `event.source === expected window`,
    matching `requestId`, non-empty token and `expiresAt >= now`.
  * `requestPauseHandoffFromOpener(win)` lets the dashboard popup ask its
    opener and waits for a valid response; it resolves `null` on missing
    opener, wrong origin/source, expired token or timeout.
* `controlbar/services/ConsoleService.ts`
  * `preparePauseNavigation()` stores the in-memory pending handoff in
    addition to the `localStorage` fallback.
  * `openPausePopup(windowName, url)` opens the popup explicitly, remembers
    the returned `WindowProxy`, and answers a valid request from exactly that
    window once, sending the token to the Controlbar's own origin. The pending
    handoff is consumed before sending; `dispose()` removes the listener.
  * `goToPausedDashboard(true)` (same window) still writes the `localStorage`
    handoff and navigates in place; `goToPausedDashboard(false)` registers the
    popup via `openPausePopup`.
* `controlbar/components/dialogs/PauseConfirmationDialog.vue` opens the popup
  via `openPausePopup('eblocker.dashboard', dashboardPauseUrl)` on a plain
  left click and prevents the duplicate anchor navigation; the anchor
  (`href`, `target`) remains for accessibility and modified clicks.
* `dashboard/App.vue` first consumes the `localStorage` handoff; only if it is
  absent/expired does it call `requestPauseHandoffFromOpener(window)`. After a
  valid handoff it posts `/api/device/pause` with the temporary token and
  navigates to `#!/main?anchor=PAUSE`; otherwise it falls back to `#!/main`.
* **No token in URLs:** the token is only in an in-memory handoff object and
  a same-origin `postMessage`; popup URLs remain `/dashboard/#!/action/pause`
  and later `#!/main?anchor=PAUSE`. No query/fragment/history entry contains
  it.

### Tests added

* `controlbar-services.spec.ts`: delivers the handoff only to the registered
  popup from the matching origin/source, rejects wrong origin/source, consumes
  once, rejects expired handoffs and stops answering after `dispose()`.
* `controlbar-messages-pause.spec.ts`: dialog click opens the registered
  popup and answers a valid handshake; wrong-origin requests are ignored.
* `dashboard-action-console.spec.ts`: requests a handoff from the opener when
  storage is empty, ignores wrong origin/source, accepts the matching
  response and pauses with the handshake token; expired response and timeout
  do not pause and open `#!/main`.

### VM verification (new UI package)

* `evidence/ui-fix/json/interactive-iframe.json`: **80/80 checks passed**
  (previously 77/79 with two cross-site HTTPS failures). Breakdown:
  standalone desktop HTTP/HTTPS 20/20 each, mobile pagination 4/4 each, HTTP
  inlay 16/16, HTTPS inlay 16/16. Inlay console/page/failed-request lists are
  empty.
* `evidence/ui-fix/json/pause-handoff.json`: top-level controlbar Pause 3/3
  checks, cross-site HTTP inlay **2/2 passed** (previously 0/2):
  * iframe handoff present in its partitioned storage, popup URL
    `http://127.0.0.1:13300/dashboard/#!/main?anchor=PAUSE`,
  * backend `GET /api/device/pause/device:a1b2c3d4e5f7` reports
    `pausing=297` after Pause,
  * dashboard shows `eBlocker paused for: … STOP PAUSE`,
  * Stop returns backend `pausing=0`, popup text returns
    `PAUSE EBLOCKER FOR THIS DEVICE`.
* HTTPS inlay popup: `https://eblocker.box:13743/dashboard/#!/main?anchor=PAUSE`,
  `pausedText = eBlocker paused for: - 5 MIN 4:58 + 5 MIN STOP PAUSE`,
  `pausing=297` before Stop, `pausing=0` after Stop.
* Screenshots: `screenshots/interactive/http|https/inlay-*.png`,
  `dashboard-paused-from-controlbar.png`, `dashboard-after-unpause.png`;
  `screenshots/pause-handoff/top-level-paused-dashboard.png`,
  `cross-site-dashboard-without-pause.png` (legacy filename; now shows the
  paused card).
* Logs: `interactive-iframe-run.log`, `pause-check-run.log`.

## 3. F3 — Offline fallback license display

### Cause

The backend returns `registrationState=OK_UNREGISTERED` with `productInfo`
(`FAMLFT`, features `WOL,BAS,PRO,FAM`) for the offline fallback license. The
setup page only rendered `NEW` and `OK` (empty row for `OK_UNREGISTERED`), the
admin license page mapped `OK_UNREGISTERED` to `Without activation` /
`Ohne Aktivierung` and rendered missing dates/registration fields as `-`.

### Fix

* `setup/components/LicenseStatus.vue` + `setup/styles/setup.css`: treat
  `OK_UNREGISTERED` as a registered license; render the product name
  (`eBlocker Family Lifetime`) plus `(Offline activation)` /
  `(Offline-Aktivierung)` with a small fallback style; only show a valid-until
  date when present. `setup` locale files gained
  `LICENSE_STATUS.FALLBACK` (`Offline activation` / `Offline-Aktivierung`)
  and `LICENSE_STATUS.OK` for a missing product name.
* `settings/components/pages/LicensePage.vue`:
  * `OK_UNREGISTERED` maps to `Offline activated` / `Offline aktiviert`
    (`lang-settings-en/de.json`).
  * For fallback licenses, add `Product` (`Produkt`) and `Licensed features`
    (`Lizenzierte Funktionen`) rows with the full product name and feature
    list (`WOL, BAS, PRO, FAM`).
  * Missing date/registration/device values are omitted instead of showing
    `-`; existing dates and lifetime display for normal `OK` licenses are
    unchanged. `UpdatePage` uses the same state key and shows the corrected
    status too.
* `RegistrationService` implementations in settings, dashboard, controlbar
  and advice already set `isRegistered=true` for `OK` and `OK_UNREGISTERED`;
  this semantics was kept consistent (verified in the existing service code
  and tests; no change needed).

### Tests added

* `setup-app.spec.ts`: `OK_UNREGISTERED` + `FAMLFT` shows product name and
  `Offline activation` (and no `Activate license`/empty row), plus the German
  `Offline-Aktivierung` variant.
* `settings-app-routes.spec.ts`: admin license page with `OK_UNREGISTERED` +
  `FAMLFT` shows `eBlocker Family`, `Offline activated`, full product name,
  features, device name, no `Without activation`, no `-` placeholders and no
  empty date rows; German `Offline aktiviert` variant.

### VM verification (new UI package)

* `evidence/ui-fix/json/f3-license-check.json`: **10/10 checks passed**
  (setup and admin license, desktop/mobile).
  * `/setup/` row: `eBlocker license: eBlocker Family Lifetime (Offline activation)`
    (`screenshots/licenses/setup-fallback-desktop.png`,
    `setup-fallback-mobile.png`).
  * `/settings/#!/home/license`: labels `License Type`, `Activation Status`,
    `Product`, `Licensed features`, `Device Name`; values `eBlocker Family`,
    `Offline activated`, `eBlocker Family Lifetime (Cube)`, `WOL, BAS, PRO, FAM`,
    `eBlocker VM`; no dash/empty values; zero console errors
    (`admin-license-fallback-desktop.png`, mobile variant).
  * After the offline-fallback wizard (German):
    `eBlocker-Lizenz: eBlocker Family Lifetime (Offline-Aktivierung)`
    (`screenshots/setup/setup-after-wizard-fallback.png`), admin shows
    `Aktivierungsstatus: Offline aktiviert`, `Produkt`, `Lizenzierte
    Funktionen`, `Gerätename: eBlocker Browser Lab` (`wizard-10-end.png`).
* Log: `f3-license-check.log`; `setup-postcheck.json`.

## 4. F5 — Blocked-domain search block below the fold

### Cause

`.dashboard-wizard-page` had `min-height: 100%` inside the dashboard scroll
container. On the blocked-domain AccessDenied route, the sibling
`.access-denied-search` block therefore started after a full-height wizard
container, leaving 526 px (desktop) / 364 px (mobile) of empty space and
pushing the search block out of the initial viewport.

### Fix

`dashboard/styles/dashboard.css`: removed `min-height: 100%` from
`.dashboard-wizard-page`; added
`.dashboard-wizard-page:has(+ .access-denied-search) { padding-bottom: 16px; }`
so the search block follows the card with the same compact spacing used
between cards. Other wizard/blocker pages keep their top-aligned layout.

### Verification

Measurement (`blocked-check`/`measure-gap` scripts, output in
`evidence/ui-fix/blocked-search-gap-measurement.txt`; before values from
`evidence/ui/screenshots/blocked` + `ui/blocked-search-gap-measurement.txt`):

| Viewport | Before gap | After gap | After search top/bottom | After scrollHeight vs clientHeight |
| --- | --- | --- | --- | --- |
| Desktop 1280×900 | 526 px (search top 900, off-screen) | **16 px** | 389.9 / 674.5 | 834 / 834 (no scroll needed) |
| Mobile 390×844 | 364 px (search top 844, off-screen) | **16 px** | 495.9 / 780.4 | 778 / 778 (no scroll needed) |

* `evidence/ui-fix/json/blocked-pages.json`: **12/12 blocked targets OK**
  (desktop/mobile, HTTP/HTTPS), `horizontalOverflow=false`,
  `brokenImages=[]`, `clipped=[]`, no page errors/CSP violations; the
  DuckDuckGo iframe is present on all three `access-denied-domain` targets.
* After screenshots: `screenshots/blocked/http/desktop/access-denied-domain.png`
  and `.../mobile/access-denied-domain.png` now show the search block directly
  under the denial card; before screenshots remain in
  `evidence/ui/screenshots/blocked/...` (scrolled variants showed the old
  gap). Log: `blocked-pages-run.log`.
* No Vitest case was added for the CSS layout; the browser measurement and
  12-target check are the regression evidence.

## 5. F4 — Post-factory-reset network state (new backend package)

**Status: fixed by lifecycle backend package `20261218140826`; no backend
change was made by this track.**

### Procedure and evidence

1. Installed `eblocker-icapserver_4.1.2.20261218140826_all.deb` and the new
   UI package on the fresh baseline clone (`package-install.log`; all services
   active after install).
2. Triggered factory reset through the real UI
   (`screenshots/setup/reset-01-page.png`, `reset-02-confirm-dialog.png`,
   `reset-03-progress.png`; `json/factory-reset-ui.json`: HTTP 200, UI shows
   `eBlocker System Status`, VM powered off after ~20 s).
3. **First boot after reset without any truststore workaround**
   (`f4-boot-probe.txt`):
   * active: `icapserver`, `squid`, `eblocker-coredns`, `certvalidator`,
     `redis-server`, `arpread`, `arpwrite`; `systemctl --failed` empty;
   * `/opt/eblocker-icap/keys/ssl/registration-truststore.jks` preserved
     (1884 bytes; no `migrate-keystore-secrets` was run);
   * `/etc/resolv.conf` is `nameserver 127.0.0.1`, DNS resolves
     `example.com`, guest `curl https://www.google.com/` returns 200;
   * `/setup/` returns HTTP 200; `setupRequired=true`,
     `registrationState=NEW`, `registrationAvailable=true`;
   * `journalctl -u icapserver -b` matches for `KeystoreSecrets`,
     `IndexOutOfBounds`, `Index: 0` or `resolv.conf`: **0**.
   This confirms F1 (truststore/boot) is fixed in the new backend package.
4. After backing up `/etc/hosts` on the clone, mapped
   `127.0.0.1 my.eblocker.org` and restarted `icapserver` (the offline
   fallback mapping is still needed); `setup/info` became
   `{"setupRequired":true,"registrationAvailable":false}` while internet
   access remained available (`curl google=200`). No iptables DNS or
   resolv.conf workaround was needed.
5. **F4 endpoints after reset** (`f4-reset-state.json`, captured through the
   tunnel with `X-Forwarded-For: 10.0.2.50`):
   * `GET /network/setupPageInfo` → **200**
     `{"automatic":true,"ipAddress":"10.0.2.15","gateway":"10.0.2.2","userIpAddress":"10.0.2.50","globalIp6AddressAvailable":false}`
   * `GET /api/adminconsole/network/setupPageInfo` → **200** (same values)
   * `GET /api/adminconsole/network` → **200** with `automatic:true`,
     `ipAddress:10.0.2.15`, `gateway:10.0.2.2`, `advisedNameServer:10.0.2.15`,
     mask `255.255.255.0`, DNS servers `8.8.8.8`/`1.1.1.1`.
   * `/setup/` screenshot (`screenshots/setup/setup-first-run-desktop.png`)
     shows `Operation mode: Plug-and-Play (automatic)`, eBlocker address
     `10.0.2.15`, gateway `10.0.2.2`, client address (`10.0.2.2` with known
     device XFF; `10.0.2.50` via API) and `ACTIVATE LICENSE`; the setup page
     console/bad-response lists are empty (`json/setup-flow.json`
     `setupDesktop.console`) — no `Unable to get network status`, no
     `Individual settings`.
6. Ran the activation wizard end-to-end with the new UI package
   (`json/setup-flow.json`, `screenshots/setup/wizard-*.png`): English start
   → German language → offline fallback checkbox (`Ohne Aktivierung
   fortfahren.`) → Europe/Berlin → device name `eBlocker Browser Lab` →
   finish/update check → German admin. All 4 wizard checks pass:
   `setupRequired=false`, `registrationAvailable=false`,
   `registrationState=OK_UNREGISTERED`, `FAMLFT`, device name and German
   locale/timezone persisted. Post-wizard `f4-post-wizard-state.json` shows
   all three network endpoints still **200** with the same sane values and
   `automatic:true`; `f4-post-wizard-journal.txt` shows all five services
   active, no failed units, and 0 matches for the old error patterns.
7. `setup-postcheck.json`: `/setup/` after wizard shows the fallback license
   `eBlocker Family Lifetime (Offline-Aktivierung)` and populated network
   values; controlbar iframe closes via keyboard postMessage and parent
   toggle (2/2 checks), console errors/bad responses empty. The only
   `setupDesktop.error` in `setup-flow.json` is the old harness script trying
   to pointer-click the iframe close icon that is overlapped by the setup
   parent toggle (known O2 from the previous report); all checks passed and
   the postcheck covers closing both ways.

## 6. F6 — Status (follow-up, not changed in this track; fixed later)

> **Final status:** fixed in [VM_UI_F6_FIXES.md](VM_UI_F6_FIXES.md) and
> verified with the final package `4.1.2.20261218161713` (mobile CLS 0,
> clipped titles 0, small targets 0, 48/48 visual targets, 37/37 backup-flow
> checks). The text below preserves the original per-track follow-up list.

F6 was optional in this fix batch and was left unchanged to keep the UI diff
focused and avoid cosmetic risk. Remaining follow-ups from
`VM_BROWSER_VERIFICATION.md`:

* Advice mobile heading wrap (`eBlocker 4 -` / `Welcome`), visible in
  `evidence/ui-fix/screenshots/baseline-fix/http/mobile/advice.png`.
* Mobile settings header ellipsis; the new regression matrix still reports
  4 clipped toolbar-title elements (`clippedMobile=4`, same class as before).
* Touch targets below 32 px: controlbar pagination 24×24, advice/dashboard
  toast and dropdown toggles 28×28, dashboard card title toggles 24 px high,
  settings Help buttons 30 px high (see `baseline-fix-visual.json` metrics).
* Observation only: the advice mobile pass recorded CLS 0.1146 from the
  first-run notification/toast shifting `.advice-parent`; advice CSS/JS was
  not touched by this fix set. Desktop CLS remains ≤0.0011 and setup mobile
  ≤0.0069.

## 7. UI verification and package

| Check | Result | Log |
| --- | --- | --- |
| `npm run typecheck:vue` | exit 0 | `evidence/ui-fix/ui-typecheck.log` |
| `npm run test:vue` | **34 files, 443 tests passed** (434 before + 9 new: 2 controlbar services, 1 controlbar pause component, 2 dashboard pause, 2 setup license, 2 admin license) | `ui-tests.log` |
| `npm run build:vue` | exit 0 (all five SPAs built; Vite chunk-size warnings only) | `ui-build.log` |
| `npm audit --audit-level=low` | `found 0 vulnerabilities` (exit 0) | `ui-npm-audit.log` |
| Maven UI package | `BUILD SUCCESS`; `npm ci --no-audit --no-fund` + `build:vue` + `jdeb` | `ui-package-build.log` |
| UI package | `eblocker-ui_4.1.2.20261218142321_all.deb`, 2,762,272 bytes, SHA-256 `f2b9e77c23826556bdd3fa3bd329b8b35918ff19b98b0a652f83f4d64dc01b3b` | `package-sha256.txt` |
| Full visual regression on new UI package | **48/48 targets OK**, 0 console/page/CSP errors, 0 failed requests, 0 horizontal overflow, 0 broken images | `json/baseline-fix-visual.json`, `baseline-fix-visual-run.log`, `screenshots/baseline-fix/` |

## 8. Evidence map and reproduction

* `evidence/ui-fix/json/interactive-iframe.json` — 80 checks (F2).
* `evidence/ui-fix/json/pause-handoff.json` — top-level vs cross-site Pause (F2).
* `evidence/ui-fix/json/f3-license-check.json` — setup/admin fallback license (F3).
* `evidence/ui-fix/json/blocked-pages.json`,
  `blocked-search-gap-measurement.txt` — before/after gap and 12 targets (F5).
* `evidence/ui-fix/json/factory-reset-ui.json`, `f4-boot-probe.txt`,
  `f4-reset-state.json`, `f4-post-wizard-state.json`,
  `f4-post-wizard-journal.txt`, `json/setup-flow.json`,
  `json/setup-postcheck.json` — reset/F1/F4/wizard evidence.
* `evidence/ui-fix/json/baseline-fix-visual.json` — 48-target regression.
* `evidence/ui-fix/screenshots/{baseline-fix,interactive,blocked,licenses,setup,pause-handoff}/`.
* `evidence/ui-fix/scripts/` — exact browser scripts used (adapted only for
  lab ports/output paths; `setup-flow.mjs` has the English-start regex fix).

Reproduction commands (lab clone with the two packages and tunnel active):

```sh
CHECK_HTTP_BASE=http://127.0.0.1:13300 CHECK_HTTPS_BASE=https://eblocker.box:13743 \
CHECK_OUT=/var/lib/eblocker-vm/evidence/ui-fix \
node /var/lib/eblocker-vm/evidence/ui-fix/scripts/pause-check.mjs
CHECK_HTTP_BASE=http://127.0.0.1:13300 CHECK_HTTPS_BASE=https://eblocker.box:13743 \
CHECK_OUT=/var/lib/eblocker-vm/evidence/ui-fix \
node /var/lib/eblocker-vm/evidence/ui-fix/scripts/iframe-check.mjs
CHECK_HTTP_BASE=http://127.0.0.1:13300 CHECK_OUT=/var/lib/eblocker-vm/evidence/ui-fix \
node /var/lib/eblocker-vm/evidence/ui-fix/scripts/f3-license-check.mjs
CHECK_HTTP_BASE=http://127.0.0.1:13300 CHECK_HTTPS_BASE=https://eblocker.box:13743 \
CHECK_OUT=/var/lib/eblocker-vm/evidence/ui-fix \
node /var/lib/eblocker-vm/evidence/ui-fix/scripts/blocked-check.mjs
CHECK_HTTP_BASE=http://127.0.0.1:13300 \
node /var/lib/eblocker-vm/evidence/ui-fix/scripts/measure-gap.mjs
```

For the factory-reset run, trigger `factory-reset-ui.mjs`, wait for poweroff,
start the clone again (no truststore workaround), map `my.eblocker.org` to
`127.0.0.1` for the offline fallback, then run `setup-flow.mjs` and
`setup-postcheck.mjs` with `CHECK_HTTP_BASE=http://127.0.0.1:13300`,
`CHECK_XFF=10.0.2.2`, `CHECK_OUT=/var/lib/eblocker-vm/evidence/ui-fix`.

## 9. Cleanup and remaining points

* The clone was stopped via the helper overrides, `LABDIR`
  (`/var/lib/eblocker-vm/labs/browser-fix`) was removed, and all SSH tunnels
  were closed. No host ports, namespaces, iptables or UPnP state remain from
  this track.
* Main VM `eblocker-vm` (pid 968969; 22022/23000/23443) and Docker container
  `eblocker-test-device` were verified running and untouched. Evidence and
  packages remain on the host; no secrets are stored in this document or the
  evidence logs.
* Remaining open items: F6 cosmetic/accessibility follow-ups were fixed in
  [VM_UI_F6_FIXES.md](VM_UI_F6_FIXES.md); modified clicks (Ctrl/Cmd/Shift) on
  the Pause confirmation link keep the browser default anchor behavior and
  therefore rely on the same-site `localStorage` fallback rather than the
  explicit popup handshake. Backend F1/F4 lifecycle fixes and F3/F5/F6
  backup/session fixes were outside this track's diff; see
  [VM_LIFECYCLE_FIXES.md](VM_LIFECYCLE_FIXES.md) and
  [VM_BACKUP_SECURITY_FIXES.md](VM_BACKUP_SECURITY_FIXES.md).
