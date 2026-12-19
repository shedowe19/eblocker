# VM Browser, iframe and First-Run Verification

Date: 2026-12-18. Status: completed on a disposable KVM clone with findings.
This document records the visual browser review, interactive Controlbar/iframe
checks and first-run activation-wizard verification on the KVM verification VM
described in [VM_VERIFICATION.md](VM_VERIFICATION.md). It complements the
automated smoke suite in [`eblocker-ui/e2e/`](../eblocker-ui/e2e/README.md) and
the packaging checks in [ON_DEVICE_VERIFICATION.md](ON_DEVICE_VERIFICATION.md)
§7. No product or test code was changed by this track (only this document
and `tools/vm/visual-check.mjs` were added), and no findings below were fixed.
Other tracks made uncommitted working-tree changes during this session; they
were not part of the installed `20261218082506` baseline packages tested here
and were neither used nor evaluated.

> **Update (final integration):** F1 (lifecycle truststore/first boot), F2
> (cross-site iframe Pause handoff), F3 (offline fallback license display),
> F4 (post-factory-reset network state) and F5 (blocked-page search gap) were
> fixed and verified in [VM_BROWSER_FIXES.md](VM_BROWSER_FIXES.md). F6 mobile
> cosmetic/accessibility polish was fixed and verified in
> [VM_UI_F6_FIXES.md](VM_UI_F6_FIXES.md) (mobile CLS 0, clipped titles 0,
> small targets 71→0), and F3/F5/F6 backup/session findings in
> [VM_BACKUP_SECURITY_FIXES.md](VM_BACKUP_SECURITY_FIXES.md); the final
> integrated package is `4.1.2.20261218170058` (see
> [VM_VERIFICATION.md](VM_VERIFICATION.md) §6). Original observations are
> preserved below.

## 1. Lab environment and method

* **Lab clone:** qcow2 overlay at `/var/lib/eblocker-vm/labs/browser/disk.qcow2`
  on the read-only baseline
  `/var/lib/eblocker-vm/disks/baseline-eblocker-vm.qcow2`, started with
  `tools/vm/eblocker-vm.sh` overrides
  (`EBLOCKER_VM_DIR=/var/lib/eblocker-vm/labs/browser`,
  `EBLOCKER_VM_SSH_PORT=22222`, `EBLOCKER_VM_HTTP_PORT=23200`,
  `EBLOCKER_VM_HTTPS_PORT=23643`, `EBLOCKER_VM_MAC=52:54:00:eb:20:02`,
  `EBLOCKER_VM_CPUS=2`). The main VM `eblocker-vm` and the Docker container
  `eblocker-test-device` were not touched.
* **Baseline state:** Debian 12, eBlocker 4.1.2.20261218082506, `FAMLFT`
  offline fallback license (`registrationState=OK_UNREGISTERED`,
  `setupRequired=false`), HTTPS/CA active, admin password disabled, token
  epoch 2, device `VM Test Device` (`device:a1b2c3d4e5f7`, `10.0.2.50`,
  `sslEnabled=true`), UI language `en`, timezone `Europe/Berlin`.
  Browser locale was `de-DE`; the baseline VM setting is English, so the
  baseline UI renders in English unless noted. The activation wizard switched
  the language to German in the first-run test.
* **Access:** `ssh -N -L 127.0.0.1:13200:127.0.0.1:3000
  -L 127.0.0.1:13643:127.0.0.1:3443 -L 127.0.0.1:3001:127.0.0.1:3001
  eblocker@127.0.0.1 -p 22222` plus Chromium host-resolver rules
  `MAP eblocker.box 127.0.0.1`. `X-Forwarded-For: 10.0.2.50` was attached
  only to eBlocker origins (`route.continue`), not globally: the dashboard SSL
  self-test requests `https://<appliance>:3001/device:<id>` cross-origin, and
  a global custom header triggers a CORS preflight that port 3001 rejects.
* **Browser tooling:** `playwright-core` 1.61.1 from
  `eblocker-ui/node_modules`, system Chrome via
  `/root/.local/bin/chrome-no-sandbox` (Google Chrome 159.0.8154.58,
  `--no-sandbox`, no browser download), Node.js v24.24.0.
* **Evidence:** host-local under `/var/lib/eblocker-vm/evidence/ui/`:
  * `baseline-visual.json`, `baseline-visual-run.log` and
    `screenshots/baseline/{http,https}/{desktop,mobile}/` (48 targets),
  * `interactive-iframe.json`, `interactive-iframe-run.log` and
    `screenshots/interactive/{http,https}/`,
  * `pause-handoff.json` and `screenshots/pause-handoff/`,
  * `blocked-pages.json`, `blocked-pages-run.log`,
    `blocked-search-gap-measurement.txt` and `screenshots/blocked/`,
  * `factory-reset-ui.json`, `setup-flow.json`, `setup-postcheck.json`,
    `setup-flow-run.log`, `reset-blocker-journal.txt`,
    `reset-blocker-recovery.log` and `screenshots/setup/`,
  * `baseline-state.json`, and copy of all test scripts in `scripts/`.
* **Reusable helper:** [`tools/vm/visual-check.mjs`](../tools/vm/visual-check.mjs)
  performs the read-only visual matrix (screenshots, console/page errors,
  failed requests, CSP violations, layout shifts, overflow/clipping hints and
  dashboard scroll captures). The remaining scenario scripts are kept under
  `/var/lib/eblocker-vm/evidence/ui/scripts/` for reproduction.

## 2. Results summary

| Area | Result | Evidence |
| --- | --- | --- |
| Five SPAs + read-only admin pages, HTTP/HTTPS × desktop/mobile | **Passed:** 48/48 targets loaded (HTTP 200), no horizontal page overflow, no broken images, zero console/page/CSP errors and zero failed requests in the final baseline pass | `json/baseline-visual.json`, `screenshots/baseline/` |
| Visual defects / UX findings | **Findings:** empty license on `/setup/` for fallback state, "Without activation" on admin license page, mobile touch-target/truncation/advice-wrap polish, blocked search widget below fold (see §7) | screenshots listed per finding |
| Controlbar standalone + mobile pagination | **Passed:** menus, hover tooltip, keyboard focus ring, messages dialog, pause dialog, popup links and 9-page mobile pagination (HTTP and HTTPS) | `json/interactive-iframe.json` (`standalone`, `mobile`) |
| Controlbar iframe (`controlbar-inlay.js`) | **Mostly passed, 1 product defect:** open/close, `close-eblocker-overlay[-left\|-right]` postMessage validation, forged-message rejection, generic overlay close and HTTP pause flow pass; cross-site HTTPS pause handoff fails (2/79 checks), reproduced for cross-site HTTP as well | `json/interactive-iframe.json`, `json/pause-handoff.json`, `screenshots/interactive/`, `screenshots/pause-handoff/` |
| Top-level / same-origin Pause handoff | **Passed:** standalone `/controlbar/` pauses the device, dashboard shows the paused card, Stop clears the backend pause | `json/pause-handoff.json` (`topLevel`) |
| First-run setup after factory reset | **Blocked as shipped, passed with documented workaround:** UI factory reset succeeds, but the rebooted clone cannot start `icapserver` because the reset deletes the per-install registration truststore (critical finding). After recreating it with the shipped migration script and applying VM-specific DNS workarounds, the activation wizard completes offline fallback end-to-end | `json/factory-reset-ui.json`, `reset-blocker-journal.txt`, `reset-blocker-recovery.log`, `json/setup-flow.json`, `screenshots/setup/` |
| Advice, Dashboard, blocked pages | **Passed with sample blocker URLs:** Dashboard for `VM Test Device` with real data; blocked ads/malware/whitelisted/access-denied pages rendered (12 targets), search-engine iframe allowed and loaded; blocked-domain search block layout defect found | `json/blocked-pages.json`, `screenshots/blocked/` |

## 3. Baseline visual browser check

All five SPAs and seven read-only admin routes were captured at 1280×900 and
390×844 over HTTP and HTTPS:

* SPAs: `/setup/`, `/advice/`, `/controlbar/`, `/dashboard/`, `/settings/`.
* Admin routes: `#!/home/license`, `#!/devices/list` (shows `VM Test Device`,
  `Device (No. 1)`, `Device (No. 2)`, `eBlocker VM`), `#!/filter`,
  `#!/system`, `#!/system/status` (Reboot/Shutdown tab), `#!/system/backup`
  (no button clicked) and `#!/system/reset` (no reset clicked).
* The one-time release-notes splash was captured
  (`*-release-notes.png`) and dismissed without changing backend state; the
  first-visit dashboard bookmark dialog was captured
  (`dashboard-welcome.png`) and dismissed. The dashboard scrolls inside
  `.dashboard-app-screen`; `dashboard-scroll-2/3.png` (desktop) and
  `dashboard-scroll-2.png` (mobile) capture the lower cards.
* **Automated baseline checks (final pass):** 48/48 targets OK, all navigation
  responses 200, `horizontalOverflow=false` and `overflowElementCount=0`
  everywhere, no broken images, no same-origin HTTP errors, no failed
  requests, no page errors, no CSP violations and no console errors. CLS is
  0–0.0011 on desktop and 0–0.0063 on mobile (maximum on `/setup/` mobile).
  Dashboard pages contain zero iframes; `/settings/` contains zero iframes
  (only `/setup/` embeds the controlbar iframe, plus the external search
  iframe on the blocked-domain route, tested in §6).
* **Screenshots:** `/var/lib/eblocker-vm/evidence/ui/screenshots/baseline/`
  (`http|https` → `desktop|mobile` → `<target>.png`, `-full.png`,
  `dashboard-welcome.png`, `dashboard-scroll-*.png`, `*-release-notes.png`).

### 3.1 Visual observations and defects

1. **`/setup/` shows an empty eBlocker license for the active offline fallback
   license (probable product bug, see F3).** Baseline screenshot:
   `screenshots/baseline/http/desktop/setup.png` (also HTTPS/mobile): the row
   reads `eBlocker license:` with no value even though
   `/registration` returns `registrationState=OK_UNREGISTERED` and
   `productInfo.productId=FAMLFT` with `WOL,BAS,PRO,FAM`. Admin
   `#!/home/license` (`admin-license.png`) shows `License Type: eBlocker
   Family` but `Activation Status: Without activation`, `Activated on: -`,
   `Valid until: -`. After the offline-fallback wizard completed on the reset
   clone the same state is shown in German
   (`screenshots/setup/setup-after-wizard-fallback.png`,
   `wizard-10-end.png`: `Aktivierungsstatus: Ohne Aktivierung` and
   `eBlocker-Lizenz:` empty). Before registration (`registrationState=NEW`,
   `setup-first-run-desktop.png`) `/setup/` correctly shows a red warning icon
   and `ACTIVATE LICENSE`.
2. **Advice mobile title wrapping (minor visual, F6).**
   `screenshots/baseline/http/mobile/advice.png`: the heading
   `eBlocker 4 - Welcome` breaks so that the dash sits alone at the right of
   line 1 and `Welcome` starts line 2. The desktop version is clean.
3. **Mobile header truncation and touch targets (minor accessibility polish,
   F6).** The settings top bar truncates `License & Update` to
   `eBlocker 4 License & ...` (`admin-license.png`, and
   `settings.png` in the same folder; scroll title truncation is caught as
   `h2.settings-toolbar-title [License & Update]`), and release notes truncate
   `eBlockerO...` on 390 px. Counts below 32 px height/width from the JSON:
   advice notification close 28×28, controlbar pagination buttons 24×24,
   dashboard dropdown toggles 28×28 and 24 px-high card title toggle buttons
   (16–17 mobile targets), admin Help buttons 66×30 (one per admin page),
   device-row icon button 28×24. Admin mobile screens otherwise stack and wrap
   cleanly, including System tabs, Backup and Reset panels.
4. **Dashboard observations (not defects).** With zero statistics the device
   chart shows a grey ring placeholder (`dashboard.png`); on mobile the shell
   intentionally uses an orange background between collapsed card rows
   (`screenshots/baseline/http/mobile/dashboard.png`). The dashboard reflects
   `ControlBar position: Left` after the interactive close-left test persisted
   `iconPosition=LEFT` on the clone (`baseline-state.json`); this is real
   persisted state, not a layout bug. Two info messages are shown (System
   events, release notes).
5. **Port 3001 SSL self-test is an environment dependency, not a product
   bug.** The dashboard requests `https://<appliance>:3001/device:<id>`
   (Guest: Java listener on `*:3001`, reachable inside the guest with HTTP 200
   and verified by `curl`). Without forwarding host port 3001 to the guest,
   the browser gets `ERR_CONNECTION_REFUSED`, the dashboard logs one console
   error and the HTTPS support card reports `Certificate available: !` with an
   alert message (`baseline-visual-without-ssl-test-port.json` and log).
   With the 3001 tunnel, the request succeeds and the final baseline is clean
   (`Certificate available:` green check, zero console errors). A global
   `X-Forwarded-For` header also breaks this request via CORS preflight; the
   helper scopes XFF to the eBlocker origins only.
6. `/settings/` first load shows the release-notes splash; after dismissal it
   lands on `#!/home/license` (earlier `settings.png` variants showing the
   splash are preserved per target as `settings-release-notes.png`).

## 4. Controlbar and iframe interaction checks

### 4.1 Contract found in code

* Only **`/setup/`** embeds the Controlbar (`#iframe-for-controlbar`,
  `src="../controlbar/index.html#!/null"`); `/dashboard/` and `/settings/` do
  not embed a Controlbar iframe. The Controlbar injected into arbitrary web
  pages is the ICAP inlay (`html-inlays/controlbar-inlay.js` creating
  `#eblocker-overlay-iframe`).
* The only parent/child `postMessage` protocol implemented is overlay close:
  `close-eblocker-overlay` (generic / current icon) and
  `close-eblocker-overlay-left|right`. There are no resize or status
  messages between parent and iframe. The parent checks `event.origin` and
  `event.source` (`shouldAcceptControlbarMessage` in the shared
  `post-message.ts`; `isFromControlbarIframe` in the inlay). The iframe sends
  to `parent` origin when readable, otherwise to the document referrer origin
  or `*` fallback (documented for third-party pages that strip the referrer).
* Responsive pagination in `ControlbarToolbar` shows all 9 entries at 1280 px
  and one entry per page at 390 px (9 pages).

### 4.2 Standalone Controlbar (`/controlbar/`, HTTP and HTTPS)

Both protocols passed all standalone checks (`20/20` each):

* Toolbar renders `Dashboard, Trackers, Ads, IP-Anon, Cloaking, Pause,
  Messages, Settings, Help`; no broken images; no horizontal overflow. Height
  50 px inside the 100 px frame; entries are 88×50 px buttons.
* Hover tooltip appears after the intentional 0.5 s CSS delay
  (`Opens the dashboard for this device`), keyboard Tab focus on Settings
  shows a visible 3 px outline, dropdown menus open/close with
  `aria-expanded` updates (`controlbar-menu-trackers|ads|ip-anon|cloaking.png`),
  and the Messages dialog opens with 2 messages and closes
  (`controlbar-messages-dialog.png`).
* Pause opens the confirmation dialog with link
  `/dashboard/#!/action/pause` and can be cancelled
  (`controlbar-pause-dialog.png`).
* Dashboard and Settings links open popup windows that load the real dashboard
  (VM Test Device, Pause card) and `eBlocker Settings` with no console errors;
  Help opens `https://eblocker.org/en/docs/` (`Docs Archiv`). In the
  host-tunnel setup the backend reports console URL `http://10.0.2.15:3000`
  (or `https://10.0.2.15:3443`); the test re-routes those popup requests to
  the loopback tunnel while keeping the original browser origin. The `/`
  console URL 301-redirects to `/settings/`; Chromium does not apply
  `context.route` to synthetic redirects from `route.fulfill`, so the harness
  flattens that one redirect and injects `<base href="/settings/">` — this is
  a harness adaptation, not product behavior.
* Mobile (390×844) has no horizontal overflow; pagination exposes all 9
  entries one per page (`controlbar-mobile-page-1..9.png`); Trackers and
  IP-Anon menus are 270 px wide, fully inside the viewport, no clipping
  (`controlbar-mobile-menu-*.png`).

### 4.3 Real `controlbar-inlay.js` in a third-party page harness

The shipped `controlbar-inlay.xhtml`, CSS and unminified `controlbar-inlay.js`
were placeholder-substituted into a synthetic parent page on a different
origin from the Controlbar SPA (loopback parent on a different port, avoiding
Chromium Local Network Access on loopback-only forwarded targets; the proxy-only
`POST /pagecontext/.../top` returned 204 in the fixture). Both HTTP and HTTPS
ran against the real VM.

* **HTTP inlay:** 16/16 checks passed. Opens via the eBlocker icon, iframe fills
  the 1280×900 viewport, entries render, right close sends
  `close-eblocker-overlay-right` with the exact Controlbar origin and
  `event.source === iframe.contentWindow`; left close sends
  `close-eblocker-overlay-left` and moves the icon left; backdrop click sends
  generic `close-eblocker-overlay`. A message posted by the parent itself and
  a message from a decoy iframe are both ignored (overlay stays open, sender
  captured as `fromOverlayIframe: false`).
* **Pause → dashboard handoff (HTTP harness, same-site loopback parent):** the
  Pause dialog opens, clicking `ACTIVATE PAUSE` sends the delayed generic close
  message, the parent closes the overlay, and the dashboard popup reaches
  `#!/main?anchor=PAUSE`, shows `eBlocker paused for: … STOP PAUSE`, backend
  `GET /api/device/pause/device:a1b2c3d4e5f7` reports `pausing≈297`, and Stop
  returns `pausing: 0` (`dashboard-paused-from-controlbar.png`,
  `dashboard-after-unpause.png`). The dashboard popup has no console errors
  once the port 3001 route and scoped XFF are used.
* **HTTPS inlay:** 13/15 checks passed (all open/close/postMessage/forgery
  checks pass). The two Pause checks fail — see F2 and
  `json/pause-handoff.json`: with a true cross-site parent
  (`http://localhost:13201` vs iframe `http://127.0.0.1:13200`) the same
  failure occurs over HTTP: the handoff token is present in the iframe's
  `localStorage`, but the dashboard popup opens `#!/main` and the backend
  pause stays `0`.
* **Top-level Pause works:** opening `/controlbar/` directly (not in a
  cross-site iframe) and choosing Pause → `ACTIVATE PAUSE` opens
  `#!/main?anchor=PAUSE`, shows the paused card, sets backend pause
  (`pausing: 297`), and Stop clears it (`pausing: 0`) — 3/3 checks pass in
  `json/pause-handoff.json` (`top-level-paused-dashboard.png`).

### 4.4 Setup page Controlbar iframe

* On the first-run `/setup/` page (before wizard completion) the iframe opens
  and shows `Dashboard Settings Help Activation`; with an unknown client IP
  (`X-Forwarded-For: 10.0.2.50`, wiped by reset and not rediscovered in
  slirp) `/api/controlbar/device`, `/api/controlbar/ssl/status` and
  `/api/messages` return HTTP 500 (`Can not retrieve a session for an unknown
  device`) and log console errors. With a known device (`10.0.2.2`) after the
  wizard, the iframe loads the full German toolbar cleanly
  (`setup-controlbar-open-known-device.png`, `setup-postcheck.json`).
* The parent setup toggle button overlays the iframe's close icons (at the
  close-button center `document.elementFromPoint` returns the setup image with
  `alt="Toggle eBlocker control bar"`). Pointer clicks therefore hit the
  parent toggle and close the iframe (pass); focusing the iframe close button
  and pressing Enter runs the postMessage path and closes the iframe via the
  setup listener (pass). Not a functional blocker, but duplicate close controls
  overlap.

## 5. First-run setup wizard and factory reset

### 5.1 Factory reset via the UI and critical boot blocker (F1)

* `json/factory-reset-ui.json`: on the baseline clone, opened
  `/settings/#!/system/reset` (read-only screenshot `reset-01-page.png`),
  clicked `FACTORY RESET`, confirmed `Confirm factory reset` /
  `RESET EBLOCKER, DELETE ALL DATA` (`reset-02-confirm-dialog.png`), and
  `GET /api/adminconsole/factoryreset` returned HTTP 200. UI moved to
  `#!/factoryreset` (`reset-03-progress.png`) and the VM powered off about
  16 s later.
* **After reboot the clone was not usable:** `icapserver.service` entered a
  crash/restart loop; `squid.service` was failed; HTTP 3000 and HTTPS 3443 were
  closed. `journalctl -u icapserver` repeatedly reported:
  `KeystoreSecrets$KeystoreSecretsException: Per-install registration truststore
  /opt/eblocker-icap/keys/ssl/registration-truststore.jks does not exist ...
  Run /opt/eblocker-icap/scripts/migrate-keystore-secrets as root ...`
  (`reset-blocker-journal.txt`). `/opt/eblocker-icap/keys/ssl/` was empty
  after reset. The reset script removes all files under
  `/opt/eblocker-icap/keys/ssl/*`, including `registration-truststore.jks`
  created by the package postinst, while the runtime no longer has the legacy
  fallback (ADR-0014). No boot-time step recreates it.
* **Documented clone workaround (not a product fix):** ran the shipped
  recovery script `sudo -n /opt/eblocker-icap/scripts/migrate-keystore-secrets`
  (exit 0; `reset-blocker-recovery.log`), which recreated
  `registration-truststore.jks` (1884 bytes, `0640 icapd:proxy`). After
  `systemctl restart icapserver`, HTTP 3000 returned 200, admin API answered,
  and `setup/info` reported `setupRequired=true`, `registrationState=NEW`,
  `registrationAvailable=true`. Squid remained failed in this state. HTTPS
  3443 was absent because the reset removed SSL keys (expected).
* **VM-specific workarounds to reach the offline-fallback branch:** after
  reset the VM's `/etc/resolv.conf` was `8.8.8.8/1.1.1.1` (blocked by QEMU
  slirp), and the DNS `OUTPUT` redirect to CoreDNS:5300 was missing, so
  internet targets failed and the availability check kept
  `registrationAvailable=true`. On the clone only, `/etc/hosts` got a
  temporary `127.0.0.1 my.eblocker.org`, `/etc/resolv.conf` was set to
  `nameserver 127.0.0.1`, and a temporary iptables NAT rule redirected
  UDP/TCP 53 on loopback to `127.0.0.1:5300` (CoreDNS resolved
  `example.com`/`eblocker.org`; `curl https://www.google.com/` returned 200).
  After restarting icapserver, `setup/info` reported
  `registrationAvailable=false`. This reproduces the §7 "internet works, eBlocker service down"
  condition; it is not a product code change.

### 5.2 First-run pages before activation

* `/setup/` (`setup-first-run-desktop.png`, `setup-first-run-mobile.png`):
  renders in English with `eBlocker is online`, `Network protection`,
  `Internet access` green checks, `eBlocker license: [red !] ACTIVATE
  LICENSE`, and dashboard/settings links. Two issues: (a) `Operation mode:
  Individual settings`, `eBlocker address:`, `Gateway address:` and
  `Address of this device:` are blank because `GET /network/setupPageInfo`
  returns HTTP 500 `"Index: 0"` and the page logs `Unable to get network
  status` (F4; `/api/adminconsole/network` also returns 500 `"Index: 0"` after
  the wizard); (b) no horizontal overflow on desktop or 390 px mobile.
* `/setup/` after the wizard (`setup-after-wizard-fallback.png`, German UI):
  network rows remain blank and `eBlocker-Lizenz:` is empty despite active
  `FAMLFT` (F3/F4).

### 5.3 Activation wizard (German) on `/settings/`

`json/setup-flow.json` and `screenshots/setup/wizard-*.png`:

1. **Start:** `/settings/` redirects to the activation wizard (one-time
   release-notes splash dismissed if present). Started in English
   (`Activation Assistant`, `Welcome to eBlocker!`) because the reset VM
   language is `en`; `wizard-01-welcome.png`. *Note:* the single failed
   `activation-wizard-reached` check in `setup-flow.json` is a test-regex
   false negative (regex only matched the German `Aktivierungsassistent`; the
   recorded `steps.start.text` clearly shows the wizard). The evidence copy of
   `scripts/setup-flow.mjs` has the regex corrected for future runs.
2. **Language:** clicked `Deutsch`; page switched to
   `Aktivierungsassistent` / `Willkommen bei eBlocker!`, all tabs and buttons
   German, confirmation toast `Sprache wurde gesetzt.`
   (`wizard-02-welcome-german.png`). No layout issues.
3. **TOS / offline fallback:** `wizard-03-tos-offline.png` shows
   `Der eBlocker-Aktivierungsdienst ist nicht erreichbar. Du kannst ohne
   Aktivierung fortfahren.`; the EULA checkbox is disabled, `WEITER` is
   disabled, and the fallback checkbox `Ohne Aktivierung fortfahren.` is
   enabled. Checking it enables `WEITER` and unlocks the `Zeitzone` tab
   (`wizard-04-tos-offline-checked.png`). The EULA checkbox remains visible
   but disabled.
4. **Timezone:** Europe / Berlin preselected; `WEITER` enabled after
   `ZEITZONE WÄHLEN` (`wizard-05-timezone.png`; selects loaded 14 regions and
   62 cities). No overflow.
5. **Device name:** filled `eBlocker Browser Lab` (`wizard-06-device.png`,
   `wizard-07-device-filled.png`); submitting triggers offline fallback
   registration from `submitDeviceForm` (`fallbackRegistration=true`), skipping
   the auto-enable and license-key tabs and going directly to the finish
   wizard (no password step exists in this wizard; the admin password remains
   disabled, `passwordRequired=false`).
6. **Finish:** `Fertig! Herzlichen Glückwunsch! Dein eBlocker wurde erfolgreich
   aktiviert.` (`wizard-08-after-register.png`). Clicking `WEITER` shows
   `Dein eBlocker ist auf dem neuesten Stand! Es gibt zur Zeit keine
   Aktualisierungen.` (`wizard-09-finish-step-0.png`); clicking
   `EBLOCKER JETZT NUTZEN!` shows the German release-notes splash
   (`wizard-09-finish-step-1.png`); `OK` lands on the German admin
   `Lizenz & Aktualisierung` page (`wizard-09-finish-step-2.png`,
   `wizard-10-end.png`).
7. **State after wizard:** `setup/info` → `setupRequired=false`,
   `registrationAvailable=false`; `/api/adminconsole/registration` →
   `registrationState=OK_UNREGISTERED`, `deviceName=eBlocker Browser Lab`,
   `productInfo=FAMLFT` (`WOL,BAS,PRO,FAM`); `/api/settings` → `de`,
   `country=DE`, `timezone=Europe/Berlin`, `clock24=true`. License page shows
   `Lizenztyp: eBlocker Family`, `Aktivierungsstatus: Ohne Aktivierung`,
   `Aktiviert für: -`, `Gültig bis: -`, `Gerätename: eBlocker Browser Lab`
   (F3). Admin password remains disabled (`passwordRequired=false`).
8. **Wizard console/errors:** `setup-flow.json` `wizard.console` contains
   handled HTTP 500 responses for `/api/adminconsole/tos` (twice, before/after
   the language switch) and `/api/adminconsole/updates/check`; the UI caught
   them and continued through the offline fallback and the update-check finish
   screen (`Es gibt zur Zeit keine Aktualisierungen`). There are no unhandled
   page errors, CSP violations or failed requests in the wizard. The
   `/setup/` page separately logs `/network/setupPageInfo` 500 (F4) and, with
   an unknown client IP, the Controlbar endpoint 500s described in §4.4 (O2).

## 6. Advice, Dashboard and blocked pages

* **Advice:** `/advice/` first-run welcome dialog with real device/user data
  (`screenshots/baseline/http/desktop/advice.png`, mobile variant; the toast
  `This notice will not be shown again on this device` appears because the
  `Do not show again for this device` checkbox is pre-checked and its change
  handler persists the flag on mount). No console errors or overflow; mobile
  title wrap is F6.
* **Dashboard:** `/dashboard/` with `X-Forwarded-For: 10.0.2.50` shows
  `Dashboard for VM Test Device`, real network values (eBlocker `10.0.2.15`,
  gateway `10.0.2.2`, device `10.0.2.50`), HTTPS support green with
  `Certificate available`, real messages count (2 info), statistics at 0
  because no traffic/list data, cards for Pause, Settings, ControlBar,
  Anonymization, Trackers and Ads, etc. (`screenshots/baseline/http|https/
  desktop/dashboard.png`, `dashboard-scroll-*.png`, mobile variants). No
  console errors with the 3001 tunnel.
* **Blocked pages:** production filter lists are absent on the VM (only
  `appModules.json` and `parentalcontrol-search-engines.json` exist; malware/
  parental-control lists are `[]`), so blocked states were opened directly via
  dashboard routes with realistic query parameters while all APIs and data
  (users/profiles/search-engine configuration/custom domain filter) came from
  the real VM (`json/blocked-pages.json`, `screenshots/blocked/`):
  * `/dashboard/#!/blocked/EBLKR_BLOCKED_ADS_TRACKERS?target=https%3A%2F%2F
    www.example.com%2Farticle&domain=doubleclick.net&category=ADS` →
    `Ad detected!`, target and `doubleclick.net` shown, buttons `BACK`,
    `PAUSE EBLOCKER AND CONTINUE`, `RETRY` (`blocked-ads-trackers.png`,
    desktop and mobile, HTTP and HTTPS desktop).
  * `EBLKR_BLOCKED_MALWARE?target=https://malware.example/file&malware=
    malware.example,bad.example` → title and malware list shown
    (`blocked-malware.png`).
  * `EBLKR_BLOCKED_WHITELISTED?target=https://example.org/` → blocked page
    with Back/Retry (`blocked-whitelisted.png`).
  * `EBLKR_ACCESS_DENIED?target=https://www.example.com/&restrictions=
    TIME_FRAME&profileId=3&userId=102` → `Access has been denied`,
    `Protection settings of user Parent/Eltern are active for this device.`,
    `Internet access is not allowed at this time.` (`access-denied-time.png`).
  * `EBLKR_ACCESS_DENIED?target=https://www.example.com/&domain=
    doubleclick.net&profileId=3&userId=102` → access denied with user
    `Parent/Eltern`, search block `DuckDuckGo` / `Search with DuckDuckGo to be
    on the safe side:` and iframe
    `https://duckduckgo.com/search.html?width=400&duck=yes&prefill=Search
    DuckDuckGo&kp=1` (668×200 desktop, 358×200 mobile; dashboard CSP
    `frame-src ... https:` allows it; the iframe loaded external content).
  * All 12 blocked targets returned 200, no horizontal overflow, no broken
    images, no clipped text, no CSP violations and no failed requests. The one
    console error on the three `access-denied-domain` targets is emitted by
    the third-party DuckDuckGo iframe itself (`Permissions policy violation:
    unload is not allowed in this document.`), not by eBlocker code.
  * **Layout defect (F5):** the search block is outside the initial viewport
    with a large blank gap. Measurements: desktop card bottom 374 px,
    `.dashboard-wizard-page` bottom 900 px, `.access-denied-search` top 900 px
    → **526 px gap** (scrollHeight 1143 vs clientHeight 834); mobile card bottom
    480 px, wizard page bottom 844 px, search top 844 px → **364 px gap**
    (scrollHeight 1087 vs 778). `access-denied-domain.png` shows no search
    block; `access-denied-domain-scrolled.png` shows it after scrolling past
    the blank area (`blocked-search-gap-measurement.txt`).
  * The blank line after `The restriction has been triggered by the following
    settings:` in the synthetic domain-block URL is because the URL had no
    `listId` and `/api/dashboard/filterlists` returns `[]` on this VM (no list
    catalog); it is a sample-data limitation, not counted as a product bug.

## 7. Findings register

| ID | Severity | Classification | Finding | Evidence / repro |
| --- | --- | --- | --- | --- |
| F1 | Critical | Probable product bug (factory reset packaging/integration) | After UI factory reset, `icapserver` crash-loops because `factory_reset` deletes `/opt/eblocker-icap/keys/ssl/*` including `registration-truststore.jks`; postinst migration is not rerun on boot and runtime has no legacy fallback. HTTPS UI never comes up; Squid remains failed. | `reset-blocker-journal.txt`, `reset-blocker-recovery.log`, `json/factory-reset-ui.json`. Repro: `/settings/#!/system/reset` → confirm on clone → wait for poweroff → boot → `journalctl -u icapserver`. Workaround: run `/opt/eblocker-icap/scripts/migrate-keystore-secrets` as root and restart `icapserver`. |
| F2 | High | Probable product bug (storage partitioning) | Pause initiated from the Controlbar embedded as a **cross-site iframe** does not pause the device: `preparePauseNavigation()` writes the JWT handoff to the iframe's partitioned `localStorage`; the top-level dashboard popup cannot read it and opens `#!/main` with `pausing=0`. Reproduced over HTTPS and cross-site HTTP (parent `localhost` vs iframe `127.0.0.1`); top-level/same-site runs work. | `json/interactive-iframe.json` (`inlay/https` 2 failed checks), `json/pause-handoff.json` (`crossSiteHttp`, `topLevel`), `screenshots/pause-handoff/cross-site-dashboard-without-pause.png`. Repro: third-party page on a different site + real inlay iframe → Pause → `ACTIVATE PAUSE`; compare iframe `localStorage.eblocker.dashboard.pauseHandoff='present'` with dashboard `#!/main`, `pausing=0`. |
| F3 | Medium | Probable product bug (offline fallback UI) | `/setup/` renders an empty license row when `registrationState=OK_UNREGISTERED` (FAMLFT active); admin license page shows `Without activation` / `Ohne Aktivierung` and `-` dates for the active fallback license. | `screenshots/baseline/http/desktop/setup.png`, `admin-license.png`, `screenshots/setup/setup-after-wizard-fallback.png`, `wizard-10-end.png`, `baseline-state.json`, `setup-flow.json` (`stateEnd`). Repro: with FAMLFT fallback active open `/setup/` and `/settings/#!/home/license`. |
| F4 | Medium | Probable product bug / reset network state (needs triage) | After factory reset (and after the F1 workaround), `/network/setupPageInfo` and `/api/adminconsole/network` return HTTP 500 `"Index: 0"`; `/setup/` shows `Individual settings` and blank eBlocker/Gateway/client addresses, with `Unable to get network status` in console. | `json/setup-flow.json` `setupDesktop.console`, `screenshots/setup/setup-first-run-desktop.png`, `setup-after-wizard-fallback.png`; curl after setup: `/network/setupPageInfo` 500 `"Index: 0"`. Baseline before reset returned 200 with automatic mode. |
| F5 | Medium | Probable product bug (layout) | Search-engine block on the blocked-domain page is pushed below the viewport by `.dashboard-wizard-page { min-height: 100% }`, leaving 526 px (desktop) / 364 px (mobile) blank gap between the denial card and the search UI. | `blocked-search-gap-measurement.txt`, `screenshots/blocked/http/desktop/access-denied-domain*.png`, `screenshots/blocked/http/mobile/access-denied-domain*.png`, `json/blocked-pages.json`. |
| F6 | Low | Visual/accessibility polish | Advice mobile heading wraps awkwardly (`eBlocker 4 -` / `Welcome`); mobile settings header titles truncate with ellipsis; several mobile touch targets are under 32 px (24×24 pagination, 28×28 toast/dropdown toggles, 24 px card title toggles, 30 px-high Help button). | `screenshots/baseline/http/mobile/advice.png`, `admin-license.png`, `json/baseline-visual.json` (`metrics.smallTargets`, `clippedText`). |
| O1 | Info | Harness/environment limitation | Host-tunneled Controlbar popups receive console URL `10.0.2.15:3000/3443` (not reachable from host); popup tests forward it to the loopback tunnel and flatten the `/`→`/settings/` redirect because Chromium does not route synthetic `route.fulfill` redirects. | `interactive-iframe.json` `consoleUrlRewrites`; `tools/vm/visual-check.mjs` XFF scoping. |
| O2 | Info | Environment limitation | Unknown client IP after reset (synthetic XFF `10.0.2.50` not in device list; slirp does not ARP-discover it) causes `/api/controlbar/device`, `/api/controlbar/ssl/status`, `/api/messages` 500s inside the setup Controlbar iframe; with known device `10.0.2.2` the full toolbar loads without controlbar errors. Setup toggle overlays the iframe close icons; pointer clicks close via parent toggle, keyboard activates iframe postMessage. | `json/setup-flow.json` `setupDesktop`, `json/setup-postcheck.json`, `screenshots/setup/setup-controlbar-open-known-device.png`. |
| O3 | Info | Test-script false negative | `setup-flow.json` `activation-wizard-reached` failed only because the check regex expected German while the first wizard screen was English; recorded text is the activation wizard. Evidence copy of `scripts/setup-flow.mjs` accepts both labels. | `json/setup-flow.json` `steps.start.text`. |
| O4 | Info | Offline-test environment | In the offline-fallback wizard, `/api/adminconsole/tos` and `/api/adminconsole/updates/check` return HTTP 500 and are logged as handled console errors; the wizard still offers the fallback branch and shows "no updates". | `json/setup-flow.json` `wizard.console`. |

No product code, existing tests or shared docs were changed by this track;
F1–F6 remained open at the time of this baseline verification. Final status:
F1/F4 (lifecycle/browser) fixed in `VM_LIFECYCLE_FIXES.md`, F2/F3/F5 fixed in
`VM_BROWSER_FIXES.md`, F6 fixed in `VM_UI_F6_FIXES.md`; all re-verified on
fresh clones and installed on the persistent main VM as final package
`4.1.2.20261218170058` (see `VM_VERIFICATION.md` §6). F1 and F4 were observed
with the installed baseline packages (`20261218082506`).

## 8. Reproduction

1. Create and start the lab clone (environment overrides as in §1) and open
   the SSH tunnel including port 3001.
2. Run the read-only visual matrix (`48` targets):
   ```sh
   VISUAL_HTTP_BASE=http://127.0.0.1:13200 \
   VISUAL_HTTPS_BASE=https://eblocker.box:13643 \
   VISUAL_OUT=/var/lib/eblocker-vm/evidence/ui \
   node tools/vm/visual-check.mjs
   ```
3. Run the interactive Controlbar/inlay suite (needs the port 3001 tunnel;
   resets device pause and pause-dialog flags before/after):
   `node /var/lib/eblocker-vm/evidence/ui/scripts/iframe-check.mjs`.
   For the isolated cross-site vs top-level Pause proof:
   `node .../scripts/pause-check.mjs`.
4. Run the blocked-page and search-iframe checks:
   `node .../scripts/blocked-check.mjs` (and `measure-gap.mjs` for the gap
   values).
5. For the first-run test, trigger
   `node .../scripts/factory-reset-ui.mjs`, wait for poweroff and restart the
   clone. As shipped, expect F1 (`journalctl -u icapserver`). Apply the
   documented clone workarounds (`migrate-keystore-secrets`, temporary
   `my.eblocker.org` hosts mapping, resolver/53 redirect so the offline
   fallback branch is reached), then run
   `node .../scripts/setup-flow.mjs` and `setup-postcheck.mjs`.
6. Stop the clone with the helper overrides and remove the overlay/lab
   directory; keep the evidence directory.

## 9. Cleanup and isolation

* Lab clone stopped via the helper overrides; `LABDIR`
  (`/var/lib/eblocker-vm/labs/browser`, including `disk.qcow2`, run/log files
  and SSH `known_hosts`) was removed; all SSH tunnels were closed.
* `/etc/hosts`, `/etc/resolv.conf` and the iptables DNS redirect existed only
  inside the lab clone and were discarded with its overlay. No host
  namespaces, iptables rules, UPnP state or ports were left behind.
* The main VM `eblocker-vm` (pid 968969, ports 22022/23000/23443) and Docker
  container `eblocker-test-device` were verified running and untouched; the
  main VM's baseline disk was not modified.
* Evidence remains under `/var/lib/eblocker-vm/evidence/ui/` and contains no
  passwords, tokens or keys.
* Git working tree note: at the end of the session `git status` also showed
  uncommitted product/test changes from other concurrent tracks (network
  services, `apply_network_configuration`, `factory_reset`, new lifecycle/UPnP
  docs and scripts); this track did not modify or revert them. Its only new
  repository files are `docs/VM_BROWSER_VERIFICATION.md` and
  `tools/vm/visual-check.mjs`.
