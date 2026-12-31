# Design: Device list views, contextual help overlay and HTTPS exception guidance (#87, #89, #101)

Date: 2026-12-31
Status: Draft for approval (design only — no product code in this change)
Scope: issues #87, #89, #101 against `main` = `202701ce` (4.6.14 + PR #104)
Related: #88 (identifier rule), #84 (export, done), #90 (help content), #72
(central domain rules), #82/#83/#104 (HTTPS suggestions fixes), #100 (pagination)

## 1. Intent and why

Three CalimerO78 issues target settings pages that grew by accretion: the
device list renders nine column checkboxes inline and stores one flat
selection; help is a centred modal whose 15 offline topics always open at
"overview"; the HTTPS failures page can add apps/websites to exception lists
but shows no reason, frequency, scope or effect, and offers no way to try or
undo. This document defines:

1. **#87** — saved device-list views (Kompakt, Netzwerk, Familie, Alle,
   Benutzerdefiniert), a compact toolbar (Ansichten, Spalten, Suche, Export)
   and a versioned localStorage model migrating `v1`.
2. **#89** — a right-side contextual help drawer opened from a visible,
   route-aware help button in the shared shell, reusing existing topics,
   search and quick answers; fullscreen on mobile; focus, forms, scroll and
   filters preserved.
3. **#101** — decision-support rows for suggested HTTPS exceptions (device,
   exact host, reason, frequency, timestamp, existing rule, effect) with
   test-once, time-limited/per-device allow, hide, open rule, undo/revoke, an
   explicit HTTPS-exception vs DNS-allow distinction and no blanket subdomain
   allow.

All three are UI/UX plus supporting API designs sharing one disclosure
pattern, one right-side overlay frame, one undo/audit convention and DE/EN
strings with parity tests.

## 2. Current state and gaps

Conventions: UI paths relative to `eblocker-ui/src-vue/settings/`; backend paths
relative to `eblocker-icapserver/src/main/java/org/eblocker/server/`; line
numbers = `main` `202701ce`.

### 2.1 #87 — Device list: column menu with saved views

- `components/pages/DevicesListPage.vue:14-41`: nine column keys (`ipv4, ipv6,
  name, hostname, manufacturer, user, profile, activation, online`), all
  default `true`; `family` (`:28`, `hasProductKey('FAM')`) only feeds user-name
  precomputation (`:349-352`).
- `:30,54-92`: single localStorage key `eblocker.settings.devices.columns.v1`
  holding a flat boolean map; `normalizeColumns` (`:54-68`) forces `ipv4=true`
  when both IPs are off; `isLastVisibleIdentifier` (`:94-100`) counts only
  `ipv4`/`ipv6`; `toggleColumn`/`onColumnChange` `:102-117`;
  `restoreDefaultColumns` `:119-122`.
- Template `:504-547`: action bar (Refresh, CSV/TSV/XLSX export, search, Edit)
  plus nine inline checkboxes and "Restore defaults". Headers/cells toggle
  with `v-if="columns.*"` (`:554-610`, `:635-694`); `lastSeen`
  (`:596-601`, `:688`) is fixed. IPv4/IPv6/hostname/manufacturer/user/profile/
  `lastSeen` carry `hide-sm`; `.hide-sm` hides at ≤599 px
  (`styles/settings.css:1787`).
- `:397-410`: export via `/api/adminconsole/devices/export?type=`,
  server-side and independent of search/columns
  (`__tests__/settings-devices-columns-export.spec.ts:166-206`).
- `:124-150,315-341`: sortable full-cell headers with `aria-sort`; sort state
  in memory only (`services/devices.ts:223-228`). Tests:
  `settings-devices-columns-export.spec.ts:97-165`.
- **Missing**: presets, custom view save/name, view indicator, compact
  toolbar, versioned schema; `name` is not an identifier (#88).
- **Do not regress**: export independence and `?type=` filenames (#84);
  sortable headers and mobile labels (#74/#70); identifier rule (#88).

### 2.2 #89 — Help: contextual overlay from the right on every page

- `components/HelpCenter.vue:34-40`: optional `initialTopic` (default
  `overview`) is never passed by `App.vue:697`. Content (`:39-113`): 15 topics
  in 4 categories (`helpTopics.ts`), 25 quick answers (`quickAnswers.ts`),
  weighted search, sidebar, quick answers (`:224-233`), related topics
  (`:247-260`).
- Centred dialog: `HelpCenter.vue:117-121` in `DialogFrame`
  (`components/dialogs/DialogFrame.vue:44-107`: Escape, Tab trap, focus
  save/restore, backdrop click, `role="dialog" aria-modal="true"`). CSS:
  `.settings-help-center-dialog { max-width: 980px }`, `.settings-help-center
  { max-height: min(86vh, 840px) }` (`settings.css:2080-2091`); at ≤599 px
  only `max-width: calc(100vw - 16px)` (`:2501-2503`) — not fullscreen.
- Entry points: toolbar hamburger menu (`Toolbar.vue:152-156`, `App.vue:306,
  402-404`) and 32 inline `<HelpIcon>` usages in 30 components;
  `HelpIcon.vue:36-42` opens a legacy `dialogService.information` dialog from
  `helpContent.ts` (41 templates, incl. `ssl/fails/...` at `:333`). HelpCenter
  is a sibling of the page (`App.vue:685-697`), so the page stays mounted.
  Tests: `settings-branding-help.spec.ts:43-154`,
  `settings-quick-answers.spec.ts`.
- **Missing**: right-side drawer, route→topic context, back button, true mobile
  fullscreen, scroll lock preserving position, one visible help button,
  template→topic unification, focus-return/state tests.

### 2.3 #101 — HTTPS: test and revoke suggested exceptions

- `SslFailsPage.vue:15-27` state; `:49-64` loads recording flag, trusted apps
  and `ctx.sslSuggestions.loadSuggestions()`; `:92-99` search; `:121-138` bulk
  "App vertrauen" (visible checked rows only); `:170-232` bulk "Neue App",
  "Zu bestehender App", "Zur Ausnahmeliste" (opens
  `components/dialogs/TrustedDomainDialog.vue`, saving an SSL whitelist module
  via `ssl.parseAndSave`). Template `:264-316`/`:318-376` rows show devices,
  domains, last seen, status; `enabledModule`/`enabledWhitelist` are only set
  optimistically in the browser (`:155-168`), not by the backend.
  `services/ssl.ts:384-451` joins `/ssl/errors` with trusted apps and devices,
  flattens device names to a string, converts `lastOccurrence` to ms; no
  errors, counts or existing rules.
- Backend pipeline:
  - `common/squid/FailedConnection.java:29-92`: `deviceIds, domains, errors,
    lastOccurrence, occurrences` (cap 32; falls back to `[lastOccurrence]`).
  - `common/squid/SquidWarningService.java:264-304` aggregates log entries
    (SNI/certificate names/host) and occurrences; `:313-318` drops entries
    older than 7 days (`configuration.properties:112`; poll 10 s `:240`;
    ignored error `ssl:5:unexpected-eof` `:113`).
  - `FailedConnectionSuggestionService.java:55-162`: filters enabled devices
    with `sslEnabled && sslRecordErrorsEnabled` (`:142-155`), maps app modules
    (`UrlUtils.isSameDomain`, `:157-162`), adds the auto-trust app when
    disabled (`:89-101`), emits exact domain+deviceIds (`:103-117`) and merges
    per domain (`:119-133`) — **the merge drops `occurrences`**; modules exclude
    enabled/hidden (`:135-140`).
  - `http/ssl/Suggestions.java:23-38` only returns `domains`/`modules` maps;
    `http/controller/impl/SSLControllerImpl.java:547-555` exposes
    `GET/DELETE /api/adminconsole/ssl/errors`.
- HTTPS exceptions today: trusted apps/websites are `AppWhitelistModule`s
  (9998 user-defined single entries, 9997 auto-trust;
  `configuration.properties:427-430`). `SSLWhitelistService.java:100-121`
  adds/removes domains on the user module; `:123-175` writes Squid's
  `ssldomainwhitelist` with a **leading dot for every domain** (matches all
  subdomains), drops redundant subdomains and blacklisted domains; `:177-203`
  writes `ipwhitelist`. Squid: `squid.ssl.template:24-25` (`acl sslwhitelist
  ssl::server_name ...`), `:37-46` order (splice ipwhitelist → peek step1 →
  localhost/macsslport/disabled/testports → sslwhitelist with parentalcontrol/
  blacklist overrides → default bump); `squid.static:32,35-38`
  (`parentalcontrolfilter`, external `domainblacklisthelper` via
  `squid-helper-connection`, `disabledClients`). Routes:
  `EblockerHttpsServer.java:1455-1517` (ssl/trusted), `:2562-2581` (central
  rules). `AutoTrustAppService.java:95-148` maps known errors (`KnownError`).
- DNS allow is separate: central domain rules (`CentralDomainRuleService.java`:
  `ALLOW|BLOCK`, `includeSubdomains`, scope `DEVICE|USER`, preview/conflicts/
  protection requirements, undo history; UI `DevicesDetailsPage.vue:1471+`,
  `services/centralDomainRules.ts:102-126`), local allow/block lists
  (`CustomDomainFilterConfig`), per-user page whitelists
  (`DomainWhiteListControllerImpl.java:63-144`); none affects TLS.
- Tests: `settings-ssl-suggestions.spec.ts:35-83` (visible selection, retry,
  single-flight), `settings-domain-services.spec.ts:959`; backend
  `FailedConnectionSuggestionServiceTest`, `SSLWhitelistServiceTest`,
  `SquidWarningServiceTest`, `AutoTrustAppServiceTest`,
  `CentralDomainRuleServiceTest`. **Missing**: reason mapping, frequency/first/
  last, structured devices, existing rules, effect preview; test-once/time-
  limited, per-device, hide, open-rule, undo/revoke; temp exception store/
  scheduler, exact-host store, per-device ACL, audit, dismissals; explicit
  HTTPS vs DNS wording; exact-host-only semantics. #100 pagination (15 rows).

## 3. Design #87 — Device list views, compact toolbar

### 3.1 View presets (exact column sets)

Columns: `ipv4, ipv6, name, hostname, manufacturer, user, profile, activation,
online`. `icon`, `current` (star) and `lastSeen` stay fixed columns as today.

| View id | DE / EN | ipv4 | ipv6 | name | hostname | manufact. | user | profile | activation | online |
|---|---|---|---|---|---|---|---|---|---|---|
| `compact` | Kompakt / Compact | ✓ | – | ✓ | – | – | – | – | – | ✓ |
| `network` | Netzwerk / Network | ✓ | ✓ | ✓ | ✓ | ✓ | – | – | – | ✓ |
| `family` | Familie / Family | – | – | ✓ | – | – | ✓ | ✓ | ✓ | ✓ |
| `all` | Alle / All | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| `custom` | Benutzerdefiniert / Custom | saved custom map | | | | | | | | |

- `family` is selectable only when `family === true` (`FAM`); otherwise hidden
  from the menu (Q1). Every preset enables `name` (needed at ≤599 px, §3.4);
  `compact`/`family` rely on `hide-sm` to drop IPv4/IPv6 on mobile. "Standard
  wiederherstellen" becomes `all` and resets the custom slot to
  `DEFAULT_COLUMNS` (keeps the hostname-returns expectation).

### 3.2 Persistence model (localStorage, schema v2)

Recommendation: **per-browser localStorage**, no server API. Views are a
display preference; sorting/table preferences are already client-local and
export/data stay server-authoritative. New key:
`eblocker.settings.devices.views.v2` (v1 key stays untouched and is only read
during migration):

```json
{ "version": 2, "activeView": "compact",
  "draft": { "ipv4": false, "ipv6": false, "name": true, "hostname": false,
             "manufacturer": false, "user": false, "profile": false,
             "activation": false, "online": true },
  "custom": { "name": "Benutzerdefiniert",
              "columns": { "ipv4": true, "ipv6": false, "name": true,
                           "hostname": true, "manufacturer": false,
                           "user": false, "profile": false,
                           "activation": false, "online": true } } }
```

- `activeView` ∈ `compact|network|family|all|custom`; unknown → `all`;
  `family` without `FAM` at load → `all`. `draft` holds the applied (possibly
  unsaved) map so reloads do not silently drop visible edits; `dirty`
  (`activeView === 'custom'` and `draft ≠ custom.columns`) drives the
  "Nicht gespeichert" indicator. For built-in views the preset map wins over
  `draft`. `columnCount()` (`DevicesListPage.vue:301-313`) derives from `draft`.
- Toggling any column while a built-in view is active switches to
  `activeView='custom'` with `draft = preset columns + toggle`; presets are
  never mutated. Selecting a view sets `activeView` and `draft = view columns`.
- Storage failures keep the selection in memory for the session (`:84-92`).
- **Migration**: valid `views.v2` → normalize and use; else read v1, normalize
  with the identifier rule; if it differs from all-true → `custom.columns = v1`,
  `activeView='custom'`, `draft = v1`; else `activeView='all'`, custom =
  defaults; malformed/wrong types → `all` without throwing. Write v2 once; do
  not delete v1 yet.

### 3.3 Compact toolbar and column panel

```
Desktop ≥ 900 px
┌──────────────────────────────────────────────────────────────────────────────────┐
│ [Ansichten: Kompakt ▾] [Spalten ▾] [Suche: ____________] [Export ▾] [↻] [✎]    │
│  Ansichten-Menü: ○ Kompakt ● Netzwerk … Benutzerdefiniert (• ungespeichert)      │
│  Spalten-Panel:  ☑ Gerätename ☑ IPv4 ☐ IPv6 … [Speichern] [Verwerfen] [Std.]    │
└──────────────────────────────────────────────────────────────────────────────────┘
Mobile ≤ 600 px: [Ansichten ▾] [Spalten] [Export ▾] [↻] [✎] / [ Suche ___________ ]
```

- **Ansichten**: disclosure (`aria-haspopup="menu"`, `aria-expanded`) with
  radio items (`role="menuitemradio"`, `aria-checked`) for the five views,
  "Aktuelle Auswahl speichern", and dot + "Nicht gespeichert" when dirty.
  Selecting another view while dirty asks before discarding unsaved columns.
- **Spalten**: non-modal panel (`role="group"`, `aria-label="Sichtbare
  Spalten"`) with the nine checkboxes (keep `data-column`/label keys):
  "Ansicht speichern" (`custom.columns = draft`, optional inline name ≤40
  chars default "Benutzerdefiniert", `activeView='custom'`, clear dirty),
  "Verwerfen" (restore `draft` to persisted columns of `activeView`),
  "Standard wiederherstellen" (`all` + custom = `DEFAULT_COLUMNS`).
- **Suche**: existing `#device-search` moved into the toolbar; filter semantics
  unchanged (`:186-194`). **Filter**: none exists today; reserve a Filter
  button only when a real filter ships (candidate Aktiv/Online/Offline or
  Anwender/Profil — Q1); no fake control.
- **Export**: dropdown CSV/TSV/XLSX (keep `.settings-devices-export-button` or
  update tests); always enabled while not exporting, regardless of search,
  view, columns or edit mode; copy states all devices are exported. Download
  logic/URL unchanged (`:397-410`). Refresh/Edit keep their functions
  (`:507-531`); edit mode hides Ansichten/Spalten, shows Remove; controls
  disable while loading/exporting.

### 3.4 Identifier invariant (with #88)

- Identifier columns: `name`, `ipv4`, `ipv6` (`identifier: true` extended to
  `name`). Normalization (load/migrate/save/preset apply) forces `name = true`
  when no identifier is visible, replacing the IP-only rule at
  `DevicesListPage.vue:64-66` and letting both IPs be off while name is
  visible (#88 desktop rule). A checkbox is `aria-disabled` + tooltip
  ("Mindestens eine Kennung muss sichtbar bleiben") when unchecking it would
  remove the last identifier.
- All presets keep `name = true`. A custom view with only IPs is valid on
  desktop; at ≤599 px the #88 template renders name/fallback in the name cell
  so rows are never empty.

### 3.5 Interaction, a11y, mobile, tests

- Keyboard: Enter/Space toggles; arrows move through menu items/checkboxes;
  Escape closes the panel, restores the snapshot taken on open and returns
  focus to its trigger; outside click closes the same way; Tab moves naturally
  (non-modal, no trap). Touch targets ≥44 px at ≤599 px/coarse; panels
  anchored to the trigger, `max-height: min(70dvh, 520px)`, internal scroll;
  `aria-live` confirmation after save; the checkbox panel is a form group, not
  `role=menu`.
- Vitest: update `settings-devices-columns-export.spec.ts`; add
  `settings-devices-views.spec.ts` covering preset sets, persistence/remount,
  preset→custom dirty switch, save/discard/reset, v1→v2 migration
  (all-true/subset/malformed), identifier guard incl. `name`, export
  independence with active view/search, Escape focus return, localStorage
  throwing. UX acceptance at 390/1280 px: toolbar fits without page horizontal
  scroll; export still includes all devices.

## 4. Design #89 — Contextual help overlay from the right

### 4.1 Overlay component and layout

- New `components/HelpOverlay.vue` replaces the centred `HelpCenter` shell;
  extract content to `components/HelpContent.vue` or a `useHelpCenter`
  composable so existing content tests mount directly. New shared
  `components/SideOverlay.vue` (or `DialogFrame` `placement="right"`): fixed
  overlay with backdrop, focus trap, Escape, focus return and scroll lock.
- **Overlay, not push** (no page reflow). Desktop ≥600 px: right-anchored
  panel, `width: min(560px, 92vw)`, `height: 100dvh`, surface + left
  border/shadow, backdrop `var(--eb-overlay-backdrop, rgba(0,0,0,.55))`
  (`settings.css:942`). Mobile ≤599 px: fullscreen (`inset: 0`, `100vw`,
  `100dvh`, no radius, `env(safe-area-inset-*)`, close ≥44 px). Motion: slide
  `translateX(100% → 0)` 200 ms ease-out, backdrop fade 150 ms;
  `prefers-reduced-motion: reduce` makes it instant; exit animation optional
  in v1 (immediate close keeps focus-return timing simple).

```
Desktop ≥ 600 px                                  Mobile ≤ 599 px
┌─────────────────────────┬──────────────────┐  ┌──────────────────────┐
│ Settings page (mounted) │ ░ Help drawer ░  │  │ ░ Help fullscreen ░  │
│ forms/scroll/filters    │ ← Zurück     ✕   │  │ ← Zurück        ✕    │
│ untouched               │ Hilfe zu: Geräte │  │ Hilfe zu: Geräte     │
│                         │ [Themen] [Suche] │  │ [Themen ▾] [Suche]   │
│                         │ Artikel + Kurz-  │  │ Artikel + Kurz-      │
│                         │ antworten        │  │ antworten            │
└─────────────────────────┴──────────────────┘  └──────────────────────┘
```

- **Dismissal**: Escape always closes (even from the search field, per
  acceptance); backdrop click and close button close; "Zurück" navigates topic
  history only. Overlay `z-index` stays below modal dialogs (`z-index: 100`,
  `settings.css:933-946`). If the route changes while open, close the overlay.
- **Scroll lock / state**: save `window.scrollY`, set `overflow: hidden` on
  `document.documentElement` plus `scrollbar-gutter: stable` (or padding
  compensation); on close restore overflow and `window.scrollTo(0, savedY)`
  when still on the same route. The page component stays mounted as a sibling
  (`App.vue:685-697`); do not route for help; no `ViewChain` key changes, so
  forms, filters and recordings survive.

### 4.2 Route → topic mapping and visible help button

Add a **dedicated visible help button** in `settings-toolbar-actions`
(`Toolbar.vue:130-163`): `?` icon button with `:title`/`:aria-label` "Hilfe zu
dieser Seite"/"Help for this page", visible on every content page (not only in
the hamburger menu). Keep the menu item (`:152-156`) calling the same
`ctx.openHelp()`; hide the button on non-content routes. `ctx.openHelp()`
computes `initialTopic = resolveHelpTopic(activeStateName)`; inline `HelpIcon`s
later call `ctx.openHelp({ topic: resolveHelpTopicForTemplate(template) })`
(legacy dialog only as unmapped fallback). New `helpContext.ts` exports
`resolveHelpTopic(stateName)`, `resolveHelpTopicForTemplate(templateKey)` and
`helpContextLabelKey(stateName)`; unknown content routes fall back to
`overview`, auth/system-flow routes return `null` (button hidden).

| State(s) | Topic |
|---|---|
| `home` | `overview` |
| `license` | `license` |
| `update` | `updates` |
| `about`, `legal` | `edition` |
| `parentalcontrol`, `parentalcontrolstate`, `users`, `userdetails`, `blacklists`, `whitelists`, `blacklistdetails`, `whitelistdetails` | `parental` |
| `devices`, `devicesstate`, `deviceslist`, `devicesdiscovery`, `devicedetails` | `devices` |
| `https`, `sslstate`, `sslstatus`, `sslcertificate`, `sslfails`, `manualrecording`, `httpsShield` | `https` |
| `trustedapps`, `trustedappsdetails`, `trusteddomains` | `trusted` |
| `anonymization`, `anonymizationstate`, `tor`, `vpnconnect`, `vpnconnectdetails` | `tor` |
| `dns`, `dnsstate`, `dnsstatus`, `dnsserver`, `dnssecserver`, `dnsdotserver`, `dnsdohserver`, `dnslocal`, `dnslocalzones` | `dns` |
| `filter`, `filterstate`, `filteroverview`, `filterdetails`, `advancedsettings`, `filteranalysis`, `analysisdetails` | `blocker` |
| `system`, `backup`, `reset` | `backup` |
| `adminpassword`, `timeandlanguage` | `overview` |
| `diagnostics`, `events`, `status`, `tasks`, `doctor`, `developer`, `developerconsole` | `troubleshooting` |
| `network`, `networksettings`, `networksettingsip6`, `networkassistent` | `troubleshooting` |
| `mobile`, `vpnHomeWizard` | `mobile` |
| other content route under `main` | `overview` (fallback) |
| `auth`, `login`, `logout`, `resetpassword`, `activation`, `activationfinish`, `splashscreen`, `booting`, `updating`, `shutdown`, `print`, `standby`, `factoryResetScreen`, `restoreFromBackup`, `nolicense`, `systempending`, `expired`, `openSourceLicenses*` | `null` (no button) |

State names verified against `states.ts`; a mapping test fails on renames.

### 4.3 Content interactions

- **Initial view / back**: route topic selected on open; sidebar/related/search
  selection pushes the previous topic on an internal history stack, "Zurück"
  pops (disabled/hidden at the route topic); Escape closes (does not go back);
  reopening resets to the route topic; switching topics clears search.
- **Search / quick answers**: reuse `HelpCenter.vue:44-70,140-164,195-217`
  unchanged (quick answers stay in the search index; ranking unchanged).
  Initial focus goes to the panel heading (`tabindex="-1"`) so screen readers
  announce "Hilfe – Hilfe zu {Seite}"; Tab reaches Zurück, Schließen, Suche.
  Sidebar, results, related links and `<details>` quick answers (`:224-233`)
  keep their behaviour; `aria-live="polite"` only on result count/article
  heading.
- **Mobile**: fullscreen; sidebar becomes an accessible "Themen" disclosure
  (`aria-expanded`); back/close/search stay in the sticky header; article
  scrolls; offline hint may collapse.

### 4.4 Semantics, focus and tests

- `SideOverlay`: `role="dialog"`, `aria-modal="true"`, `aria-labelledby` on
  the title; focus trap reused from `DialogFrame.vue:52-70`; focus title on
  open; store `document.activeElement` and restore it on close if still in the
  DOM (toolbar button or inline `HelpIcon`), else the toolbar help button;
  Escape/backdrop/close all call `close`. Do not set the page `inert` in v1
  (avoids breaking `DialogHost` layers).
- Tests: `helpContext.spec.ts` — every content state maps to a valid topic or
  explicit null, every mapped id exists in `helpTopics.ts`; overlay tests for
  initial topic, back history, search, quick answers, Escape/backdrop/close,
  ARIA, focus return to opener; App integration — toolbar help button visible
  on `#!/devices/list`, opens "Geräteliste" topic, search + scroll preserved
  across open/close, focus returns to button, hidden on `#!/auth`. E2E/manual
  at 390 px: fullscreen, background does not scroll, scroll restored,
  reduced-motion drops the slide.

## 5. Design #101 — HTTPS suggested exceptions: test, scope, hide, undo

### 5.1 Concepts and wording

| | **HTTPS exception** (TLS bypass) | **DNS allow** (domain filter exception) |
|---|---|---|
| Changes | Squid splices TLS instead of bumping (`ssl_bump splice`); no inspection/re-signing | Central domain rule `ALLOW` / local allowlist |
| Fixes | Certificate warnings / TLS resets from HTTPS inspection (pinning, cert checks) | Domains blocked by filter lists (malware/parental protection stay active) |
| Does not fix | DNS/filter blocking of the host | TLS inspection errors (inspection stays on) |
| Scope | **Exact host only**, per device(s) or all devices, temp or persistent | Device/user-scoped domain rule, `includeSubdomains=false` default, preview/conflicts |
| Stored | New exact-host HTTPS exception stores (this design) | `CentralDomainRuleService` |

Rename "Zur Ausnahmeliste hinzufügen" to "HTTPS-Ausnahme erlauben" and add a
persistent callout: "Eine HTTPS-Ausnahme beendet nur die TLS-Prüfung für genau
diese Domain. Sie hebt keine DNS- oder Filter-Sperre auf – dafür ist eine
DNS-Freigabe nötig. Umgekehrt behebt eine DNS-Freigabe keine
Zertifikatswarnung." New DE/EN keys under `ADMINCONSOLE.SSL_FAILS.*`.

### 5.2 Information architecture on SslFailsPage (#100-compatible)

Keep recording switch, both tables, bulk edit and "Delete all recordings".
Domain rows become **expandable decision rows** fit for #100's pagination:

```
┌──────────────────────────────────────────────────────────────────────────────┐
│ ▸ api.example-app.com  Geräte: 2 (Laptop, Phone)  Grund: TLS-Reset           │
│   [exakt]              Häufigkeit: 12× / 7 Tage    (Pinning vermutet)        │
│                        Zuletzt: vor 4 Min.  Regel: keine  [Aktionen ▾]       │
├─ expanded ───────────────────────────────────────────────────────────────────┤
│ Domain (exakt): api.example-app.com   Keine Subdomains · Geräte: Laptop      │
│ (HTTPS-Prüfung aktiv), Phone (HTTPS-Prüfung aktiv) · Grund: TLS-Verbindung   │
│ zurückgesetzt [Rohmeldung ▾] · Häufigkeit: 12 seit 24.12.2026 10:12          │
│ Zuletzt: 31.12.2026 11:58 · Regel: keine / [Regel öffnen]                    │
│ Wirkung: keine TLS-Prüfung für api.example-app.com auf Laptop/Phone, 10 Min. │
│ Filter bleiben aktiv, keine Subdomains.                                      │
│ [Einmal testen (10 Min.)] [Dauerhaft erlauben ▾] [DNS-Freigabe…] [Mehr ▾]    │
└──────────────────────────────────────────────────────────────────────────────┘
```

Required row fields (acceptance: Gerät, Domain, Grund, Häufigkeit, Zeitpunkt,
Regel, Wirkung):

- **Domain**: exact host (or IP) badge, normalized lowercase IDN ASCII.
  **Gerät**: structured `devices: [{id, name, sslEnabled,
  sslRecordErrorsEnabled}]`, full list in the expanded panel.
- **Grund**: mapped from `KnownError` (`AutoTrustAppService.java:95-148`):
  `CERT_ERROR` (self-signed/untrusted/unknown CA/cert unknown/domain
  mismatch), `TLS_RESET` (`CONNECTION_RESET`/`SSL_ERROR_SYSCALL`, typical for
  app pinning), `OTHER`; raw Squid strings behind a toggle; phrased as hint.
- **Häufigkeit**: `occurrenceCount` + first/last in the 7-day window; "≥ 32"
  when capped or `totalCount` if added. **Zeitpunkt**: localized relative +
  absolute from `lastOccurrence`; first occurrence in panel.
- **Regel**: backend-computed `existingRules[]`: `HTTPS_EXACT`,
  `HTTPS_TRUSTED_WEBSITE`/`HTTPS_APP` (id/name/enabled/hidden),
  `DNS_CENTRAL_ALLOW` (id/scope/includeSubdomains/open target),
  `DNS_LOCAL_ALLOW`; enabled matches only; replaces optimistic flags.
- **Wirkung**: per-action preview — exact host, no subdomains, affected
  devices, duration, what stays active (DNS/filter, parental control, malware,
  other hosts), warnings when HTTPS inspection is off or a device has no known
  IP for per-device scope.

App rows keep columns and gain structured devices, reason, frequency, last
seen, existing rule, per-row "App vertrauen" (+ undo), "Details"; bulk edit
stays for #82/#83/#104.

### 5.3 Actions

1. **Einmal testen**: confirm dialog (duration 5/10/15 min, default 10; device
   scope preselected from the suggestion, explicit "Alle Geräte" option;
   effect summary). `POST .../ssl/exceptions/temporary` creates a server-side
   exact-host temporary exception. Copy states eBlocker cannot replay the
   app's TLS connection: the admin retries the app on the selected device while
   the window is active. Row/panel shows remaining time and "Beenden &
   widerrufen"; auto-expiry reverts it. New failures for the same host during
   the window hint "Weitere Fehlschläge während des Tests – ggf. anderer Host/
   Subdomain"; none → suggest keeping it. Countdown is visual; `aria-live`
   announces start, 1 minute left and expiry only.
2. **Dauerhaft erlauben**: "Nur genaue Domain (empfohlen)" (`POST
   .../ssl/exceptions/exact`, label optional, returns `auditId`); "Zu
   bestehender App" / "Neue App" / "Vertrauenswürdige Website (bisheriges
   Verhalten)" via existing dialogs (`openAddDomainToApp`, `openTrustedAppAdd`,
   `openTrustedDomainAddEdit`) with preview warning when a module entry covers
   subdomains (Squid prefix `.`); app suggestion "App vertrauen" toggles
   `toggleAppModule` with undo. No silent expansion.
3. **DNS-Freigabe…**: secondary deep link to `devicedetails` → tab `rules`
   with `domain`, `action=ALLOW`, `includeSubdomains=false`, suggestion device
   preselected, reusing preview/confirm (`DevicesDetailsPage.vue:1471+`, needs
   initial-tab/prefill params). Never auto-executed from a TLS failure.
4. **Ausblenden**: server-side dismissal keyed by host or `module:<id>` with
   `dismissedAt`; hidden while `dismissedAt >= lastOccurrence` (reappears on
   newer failure); "Ausgeblendete Vorschläge (N)" offers "Einblenden"
   (`DELETE .../dismiss`). Changes no filter/TLS config.
5. **Regel öffnen**: deep link from the rule chip to the owning rule: new
   "HTTPS-Ausnahmen" section, Trusted Websites/Apps detail (`highlight=<host>`
   /`ruleId`), or device rules tab for DNS rules. Disabled without
   `existingRules`.
6. **Rückgängig / Widerrufen**: every mutation returns `auditId`; undo toast
   ("Gespeichert · Rückgängig", ~8 s) and panel "Rückgängig" for the latest
   action. `POST .../exceptions/undo/{auditId}` reverts only if unchanged
   (module state/added hosts/exact entry present), else `409 UNDO_CONFLICT` +
   UI refresh. Temp exceptions revoke via `DELETE .../temporary/{id}` (marks
   REVOKED, removes ACL; idempotent).
7. **Alle Aufzeichnungen löschen** only clears recorded failures, never active
   exceptions, dismissals or audit. Recording off revokes active temp
   exceptions (audit `RECORDING_DISABLED`).

### 5.4 Data model and API

**Suggestion payload** — additive to `GET /api/adminconsole/ssl/errors`,
keeping `domains`/`modules` maps and legacy fields for old clients/tests:

```json
{ "domains": { "api.example-app.com": {
    "domain": "api.example-app.com", "kind": "HOST", "deviceIds": ["d1","d2"],
    "devices": [{"id":"d1","name":"Laptop","sslEnabled":true,"sslRecordErrorsEnabled":true}],
    "errors": ["TLS_RESET"], "rawErrors": ["SQUID_TLS_ERR_ACCEPT+…"],
    "occurrenceCount": 12, "occurrences": [1767000000000],
    "firstOccurrence": 1766200000, "lastOccurrence": 1767163000, "windowDays": 7,
    "existingRules": [{"type":"HTTPS_APP","id":12,"name":"Example App",
      "enabled":true,"includesSubdomains":true,
      "openTarget":{"state":"trustedappsdetails","id":12}}],
    "activeTest": {"id":"tmp-7","expiresAt":1767163600,"deviceIds":["d1"]},
    "dismissed": false } },
  "modules": { "12": {"id":12,"name":"Example App","enabled":false,
    "devices":[],"errors":["CERT_ERROR"],"occurrenceCount":3,"occurrences":[],
    "lastOccurrence":1767163000,"existingRules":[]} } }
```

`FailedConnection` gains optional `totalCount` and `firstOccurrence` (missing
JSON defaults to `occurrences.size()` / `lastOccurrence`, so persisted entities
load unchanged). `mergeFailedConnections` (`FailedConnectionSuggestionService
.java:119-133`) preserves/merges occurrences (sorted, cap 32) and totals; a
read-only composer adds devices, error codes, `existingRules` (app modules,
exact store, `CentralDomainRuleService`, dismissals, active tests).

**New stores** (`DataSource`-backed, bounded, Jackson-safe defaults; audit
retains last 50 entries / 24 h undo window; host + device IDs only, no URLs or
secrets):

```java
SslExactException { id, host, label, createdBy, createdAt, enabled, auditId }
SslTempException  { id, host, scope: ALL_DEVICES|DEVICES, deviceIds, createdAt,
                    expiresAt, state: ACTIVE|EXPIRED|REVOKED, source, createdBy,
                    revokedAt, auditId }
SslSuggestionDismissal { key /* host | module:<id> */, dismissedAt }
SslExceptionAuditEntry { id, action /* TEMP_*, EXACT_*, APP_*, TRUSTED_DOMAIN_ADD,
                    DISMISS */, targetId, host, deviceIds, createdAt, actorRef,
                    before, undone, undoneAt, expiresAt }
```

**Endpoints** (registered next to `EblockerHttpsServer.java:1455-1514`, all in
the `adminconsole.` JWT context, mutations never via GET):

| Method & path | Body / effect |
|---|---|
| `GET /api/adminconsole/ssl/exceptions` | active temp + exact exceptions, recent audit |
| `POST /api/adminconsole/ssl/exceptions/temporary` | `{host, deviceIds? (omit = all), durationMinutes (1..60, default 10)}` → `{exception, auditId, effect}`; ≤20 active |
| `DELETE /api/adminconsole/ssl/exceptions/temporary/{id}` | revoke; 200/204, 404/410 if gone |
| `POST /api/adminconsole/ssl/exceptions/exact` | `{host, label?}` → `{exception, auditId}`; idempotent |
| `DELETE /api/adminconsole/ssl/exceptions/exact/{id}` | remove + audit |
| `POST /api/adminconsole/ssl/suggestions/dismiss` | `{key}` → 204 |
| `DELETE /api/adminconsole/ssl/suggestions/dismiss?key=` | unhide |
| `POST /api/adminconsole/ssl/exceptions/undo/{auditId}` | revert if unchanged; 200/404/409 `UNDO_CONFLICT` |
| `POST /api/adminconsole/ssl/exceptions/preview` | `{action: TEMP\|EXACT\|DNS_ALLOW, host, deviceIds?, durationMinutes?}` → `{effect, affectedDevices, warnings[], conflicts[]}`; DNS_ALLOW delegates to `CentralDomainRuleService` preview |

Validation reuses `CentralDomainRuleService.normalizeDomain` semantics: trim,
reject scheme/path/query/`@`/`:`/`*`/leading dot/empty labels, IDN to ASCII
lowercase, ≤253 chars, no bare TLD; IP literals only as `kind=IP` exact entries
(no CIDR, separate `dst` ACL); device IDs must exist; duration clamped 1..60;
label ≤60 chars; body limits; unknown JSON ignored.

**Squid enforcement (server-side expiry, exact host, per-device):**

- `SslExceptionService` owns both stores, runs an expiry sweep at startup and
  every 10 s on the existing low-priority executor using server `Clock`, then
  regenerates ACL artifacts and triggers the existing Squid config/reload path
  (same as `SSLWhitelistService`/`AppModuleService`). Expired/revoked entries
  are never written.
- Exactness: new ACL file `/etc/squid/sslexactexceptions` with anchored regex
  lines (`^api\.example-app\.com$`), referenced as
  `acl sslexactexceptions ssl::server_name_regex ...` in `squid.ssl.template`;
  no leading dot, no wildcard. IP entries use a separate exact `dst` ACL
  (`sslexactips`), not CIDR-capable `ipwhitelist`. Splice lines go right after
  the existing `sslwhitelist` lines (`squid.ssl.template:44-45`) and before
  `ssl_bump bump`, mirroring the `!parentalcontrolfilter` /
  `parentalcontrolfilter !domainblacklist` pairs so parental/malware still win.
- Temp exceptions: generated include `/etc/squid/ssl-temp-exceptions.conf`
  included before the default bump. Per entry: `acl ssl_tmp_host_<n>
  ssl::server_name_regex "<file>"` (anchored `^host$`); for `scope=DEVICES`,
  `acl ssl_tmp_dev_<n> src "<file>"` with the devices' current IPv4/IPv6
  addresses (refreshed on device change); splice lines combine both.
  `ALL_DEVICES` uses only the host ACL. Caps: ≤20 active temp, ≤64 hosts,
  atomic rewrites. Entries are excluded from `domainblacklist` and never
  modify `AppWhitelistModule` data (auto-trust safe).
- IPv6 caveat: per-device `src` needs known addresses; IPv6 clients on the
  MAC-bump port 3132 (`squid.ssl.template:13-16`) without a known address
  cannot match. Preview warns when a selected device has no current IP and the
  UI offers "Alle Geräte" (explicit confirm) or disables per-device test.
  Fallback if insufficient: extend `squid-helper-connection` (external ACL
  already gets `%SRC` and SNI, `squid.static:35`) to check `(device, host,
  expiry)` server-side; phase D option, not v1.

### 5.5 Security and privacy

- An HTTPS exception is not a certificate trust change: the app reaches the
  real server and eBlocker stops intercepting. URL-pattern ad/tracker filtering
  no longer applies to that exact host; DNS filtering and parental control/
  malware stay. Preview/copy state this plainly; no "trust all"/wildcards.
- Least privilege: "Einmal testen" preselects only the devices where failures
  occurred; all-device scope is explicit; TTL default 10 min, cap 60; expiry
  enforced server-side (scheduler + startup purge), never client-only; bounded
  entries limit ACL/config churn.
- No blanket subdomain allow: new exact/permanent/temp paths use anchored
  regex/`dst` ACLs and never write `.host`. Legacy app modules/trusted websites
  keep existing subdomain behaviour, but suggestion flows preview it and
  default to exact.
- Audit/dismissal data stays admin-context only (host, device IDs, action,
  timestamps, opaque actor ref; no secrets/paths/URLs). Mutations use admin
  JWT, are non-GET, validate inputs and deduplicate active temp entries per
  (host, scope).
- Auto-trust (9997) and trusted apps (9998/built-ins) are untouched and shown
  in `existingRules`. Recording-off clears failures and revokes temp tests;
  `clearErrors` leaves exceptions/audit intact. Row actions disable while
  saving; bulk selection stays visible/page-limited; failed saves remain
  retryable (#82/#83/#104, #100); "delete all" keeps confirmation.

## 6. Cross-issue UX consistency

- **Disclosure/popover pattern** (#87 toolbar menus, #89 mobile topics):
  `aria-expanded`/`aria-controls`, Escape + outside click close and restore
  focus, arrow keys in `role=menu` lists, non-modal panels without trap,
  modal overlay with trap. **Overlay frame**: `SideOverlay` below modal dialogs
  (`z-index: 100`), same backdrop token, reduced motion, 44 px targets,
  `100dvh` with `100vh` fallback.
- **Undo toast** (#101, reusable for #87 save): `role="status"`, inline action,
  auto-dismiss without stealing focus, backed by server `auditId`.
- **i18n DE/EN parity**: new namespaces `ADMINCONSOLE.DEVICES_LIST.VIEWS.*`,
  `ADMINCONSOLE.HELP_CENTER.CONTEXT_*`, `ADMINCONSOLE.TOOLBAR.HELP_PAGE`
  ("Hilfe zu dieser Seite"/"Help for this page"), `ADMINCONSOLE.SSL_FAILS.*`
  (reason codes, plural frequency, rule types, actions, effects/warnings,
  callout). Use existing `{count, select, …}` style and extend parity tests.
- **WCAG 2.2 AA**: 4.5:1 contrast with existing `--eb-*` tokens, 2 px
  focus-visible outlines, labels for inputs, `aria-sort` untouched,
  `role=status`/`alert`, no traps in popovers, Escape in menus/overlay,
  targets ≥24×24 px (44 px touch), reduced motion, text (not colour alone)
  for dirty/countdown. **Dark mode**: reuse `--settings-surface`,
  `--settings-border`, `--settings-accent`, `--eb-overlay-backdrop`,
  `--eb-text-*`; check drawer, menus, panels in both themes.
- **Error/empty/loading**: busy spinners disable mutations; errors use
  notifications with retry; empty states explain next steps; placeholders
  keep table height stable.

## 7. Phased implementation plan and effort

| Phase | Content | Effort |
|---|---|---|
| **P1 — #87** | Presets + `views.v2` store/migration + toolbar (Ansichten, Spalten, Suche, Export) + identifier rule with #88 + tests | M (1.5–2 d) |
| **P2 — #89 A** | `SideOverlay`, `HelpOverlay` extraction, route mapping, toolbar help button, focus/scroll lock, mobile fullscreen, tests | M (1.5–2 d) |
| **P3 — #89 B** | Migrate inline `HelpIcon` to contextual overlay, context labels, content updates for new topics, E2E | S (0.5–1 d) |
| **P4 — #101 A** | Suggestion metadata (occurrences/total/errors/devices/existingRules), dismiss store + UI, decision rows + preview, distinction copy, open-rule deep links | M (1–2 d) |
| **P5 — #101 B** | Exact-host store + Squid ACL + audit/undo endpoint + UI (permanent exact, undo toasts, app trust undo) | M (1.5–2.5 d) |
| **P6 — #101 C** | Temp exceptions (store, scheduler, per-device ACL include, preview, "Einmal testen" UI with countdown/revoke, recording-off cleanup) | M–L (2–3 d) |
| **P7 — #101 D** | DNS-Freigabe deep link + central-rule prefill, config reference/docs/help updates, E2E + VM verification | S–M (1 d) |

Total: #87 **M (~1.5–2 d)**, #89 **M–L (~2–3.5 d)**, #101 **M–L (~4–7 d)**.
P1/P2 and P4 can run in parallel; P5–P7 share `SslFailsPage.vue`/SSL backend
and are sequential. Coordinate with #100 (same page) and #88 (column logic):
land #88 first or fold the identifier change into P1.

## 8. Test strategy

- **Vitest**: device views/migration/identifier/export; help context mapping/
  overlay/focus/scroll/state preservation; SslFailsPage decision rows/actions/
  undo/dismiss/countdown; update existing specs only where selectors or legacy
  dialog expectations change; keep i18n parity tests; mount at 390/1280 px.
- **JUnit 5**: `FailedConnectionSuggestionServiceTest` (occurrences preserved,
  totals/first, existingRules, dismissals, structured devices, error mapping);
  new `SslExceptionServiceTest` (host validation, duration clamp, device
  validation, expiry with injected `Clock`, persistence, startup purge,
  revoke, caps); ACL generator tests (anchored regex, no leading dot,
  per-device src file, include placement, parental/blacklist overrides,
  blacklist removal, atomic rewrite); controller tests (JWT context,
  400/404/409, undo conflict, idempotent delete, no GET mutations).
- **Integration / VM**: pinned app failing on a test device → "Einmal testen"
  for that device only: exact host spliced, a subdomain still bumped, another
  device unchanged; after TTL the ACL line disappears without manual reload;
  revoke immediate; permanent exact exception survives reboot and auto-trust
  reset; DNS allow leaves TLS failures unchanged; check Squid evidence/audit;
  no secrets in logs. **A11y/visual**: keyboard walkthrough, axe scan on
  SslFailsPage/help overlay/devices toolbar, contrast light/dark, 200 % zoom,
  reduced motion, 390/768/1280 px screenshots. **Gates**: existing device/
  export (#84), SSL suggestion (#82/#83/#104), help tests, `git diff --check`,
  no new copyright headers, valid links.

## 9. Risks and mitigations

1. **Squid config churn / ACL order**: bounded temp entries, debounced reloads,
   include before default bump, generator tests + VM check. **Exact-host
   matching**: anchored `ssl::server_name_regex` instead of relying on
   file-entry dot semantics; verify Squid 7.1 reload/performance.
2. **Per-device IPv6 / MAC-bump port**: `src` needs known addresses; warn or
   block per-device test without an IP; documented helper fallback.
3. **Trusted apps/subdomain mismatch**: legacy modules intentionally cover
   subdomains; don't route new suggestion actions through them silently;
   preview legacy effect; default to exact store.
4. **"Einmal testen" expectation gap**: no active probe; copy says the user
   retries the app, expiry is automatic.
5. **localStorage divergence (#87)**: per browser/admin by design; migration
   one-way, v1 kept for rollback.
6. **Same-file conflicts**: #87/#88/#100/#101 touch `DevicesListPage.vue`,
   `SslFailsPage.vue`, `settings.css`, `ssl.ts` and the SSL spec; sequence
   phases, keep commits small.
7. **Focus/scroll regressions (#89)**: reuse `DialogFrame` trap in
   `SideOverlay`; exact scroll restore; test route change while open and
   overlay/dialog stacking. **Undo races**: server `409 UNDO_CONFLICT`;
   bounded audit.
8. **Terminology**: "Ausnahmeliste" currently means SSL whitelist; UI/help
   copy must consistently say "HTTPS-Ausnahme" vs "DNS-Freigabe" (#90).

## 10. Open questions / decisions for the maintainer

1. **#87 persistence**: per-browser localStorage (`views.v2`) vs server profile?
   (Rec: localStorage, no backend endpoint.) **Filter**: add real filters
   (Aktiv/Online/Anwender/Profil) now or search enough and Filter slot later?
   (Rec: ship search + views + columns + export; filter follow-up.) **Familie
   without FAM**: hide (rec) or disabled with license hint? **Custom views**:
   one "Benutzerdefiniert" slot (rec) or multiple? **Presets**: sign off §3.1.
2. **#89 drawer**: 560 px overlay (rec) vs push; close on route change while
   open? (Rec: close.) **Legacy help**: migrate all 32 `HelpIcon`s in P3 or keep
   dialogs until #90? (Rec: migrate entry point, keep templates as fallback.)
3. **#101 "Einmal testen"**: client-observed test (temp exception + user retries
   app; rec, only realistic option) or active TLS probe from eBlocker (not
   representative for pinning)?
4. **#101 temp TTL/scope**: 10 min default, 5/10/15 choices, cap 60 (rec)? For
   per-device scope, accept the IPv6/known-IP limitation with warning or fund
   the external-ACL helper in phase D?
5. **#101 exact-host store vs trusted websites**: new exact-host store (rec,
   keeps "no blanket subdomain allow") while legacy apps/websites stay
   unchanged? On the Trusted Websites page or its own section?
6. **#101 dismissal scope**: server-side, global across admins, expires on new
   occurrence (rec) or per browser? **Undo**: 24 h / last 50 with server
   conflict check (rec), also covering legacy dialogs? **DNS-Freigabe**: deep
   link into central-rule preview (rec) or inline dialog on SslFailsPage?

**Top 3 to decide first**: Q1 (localStorage), Q3 (test semantics), Q5
(exact-host store vs legacy trusted websites).

## 11. Sources checked

- `main` `202701ce`; issues #87/#89/#101; triage `part1.md`/`part2.md` in the
  evidence directory. UI files: `DevicesListPage.vue`, `SslFailsPage.vue`,
  `TrustedDomainsPage.vue`, `DevicesDetailsPage.vue`, `HelpCenter.vue`,
  `HelpIcon.vue`, `Toolbar.vue`, `MainView.vue`, `ViewChain.vue`,
  `DialogFrame.vue`, `TrustedDomainDialog.vue`, `App.vue`, `states.ts`,
  `router.ts`, `helpTopics.ts`, `quickAnswers.ts`, `helpContent.ts`,
  `services/{ssl,centralDomainRules,devices}.ts`, `styles/settings.css`,
  `lang-settings-{de,en}.json` and the specs above.
- Backend: `FailedConnection`, `SquidWarningService`,
  `FailedConnectionSuggestionService`, `Suggestions`, `SSLWhitelistService`,
  `SSLControllerImpl`, `EblockerHttpsServer`, `AppWhitelistModule`,
  `AppModuleService`, `AutoTrustAppService`, `CentralDomainRuleService`,
  `CustomDomainFilterConfig`, `DomainWhiteListControllerImpl`,
  `squid.ssl.template`, `squid.static`, `configuration.properties`; tests
  `FailedConnectionSuggestionServiceTest`, `SSLWhitelistServiceTest`,
  `SquidWarningServiceTest`, `AutoTrustAppServiceTest` and
  `CentralDomainRuleServiceTest`.
- Docs: [ARCHITECTURE.md](../../ARCHITECTURE.md),
  [configuration-reference.md](../../configuration-reference.md),
  [DEVELOPER_MODE.md](../../DEVELOPER_MODE.md) and
  [developer-mode design](2026-12-30-developer-mode-license-service-design.md).

## 12. Maintainer decisions (2026-12-31)

- **Q1 (#87 persistence):** per-browser `localStorage` `views.v2` with migration
  from `columns.v1`; no backend endpoint.
- **Q3 (#101 "Einmal testen"):** client-observed — temporary exception, user
  retries the action in the app, eBlocker observes the next attempt; no active
  TLS probe from the eBlocker.
- **Q5 (#101 exact-host store):** new exact-host store for time-limited and
  per-device HTTPS exceptions; legacy apps / trusted websites stay unchanged
  and are shown explicitly when selected (no blanket subdomain allow).
- The remaining questions stay open with the defaults proposed above.
