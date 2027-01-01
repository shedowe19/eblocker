# Design: Diagnostics, Statistics Hub and Temporary Device Analysis (#92, #95, #98, #99)

Date: 2026-12-31
Status: Draft for approval
Scope: design only — no product code in this change
Related: #96 (DNS time comparison), #97 (PF recorder drill-down), #101 (HTTPS exceptions), #102/#103 (diagnostics report privacy/QA), [Developer Mode design](2026-12-30-developer-mode-license-service-design.md)

## Intent and why

Four open issues from the same reporter describe one missing capability: the
admin console can configure eBlocker and show isolated snapshots, but it cannot
explain **what happened to one device over a period of time**.

| Issue | Ask in one sentence |
|---|---|
| **#92** Tor-Doktor | Make Tor bootstrap, exit choice, latency, last disturbance, DNS path and leak behaviour visible per device, incl. IPv4/IPv6 and strict-mode abort. |
| **#95** Developer statistics | One navigation for Übersicht, Geräte, DNS/Resolver, Firewall, HTTPS, VPN/Tor, System/Updates with shared range/device filter, comparison, unit, capture start and since-boot distinction. |
| **#98** Doctor active tools | Central Doctor for all diagnostic/analysis tools, entries from statistics, open with device+range, show running/end/cancel and return to the previous filter state. |
| **#99** Temporary device analysis | Playback marker plus time-limited per-device event sequence (DNS/CNAME/resolver, IPv4/IPv6, TLS, QUIC/TCP, aborts, decisions with rule+list), missing-measurement markers, bounded exception with expiry and before/after comparison, no content. |

Triage evidence (`/var/lib/eblocker-vm/evidence/issues-triage/part1.md`,
`part2.md`) shows none of the four exists on `main` (`202701ce`). All four
need the same three missing pieces: an analysis context (range + device +
comparison), an event/recorder layer and a tool-run lifecycle. This design
defines that **shared foundation first**, then four thin feature layers.

## Goals

- One canonical **analysis context** (range, comparison, unit, device, return
  target) surviving tab switches, stats→Doctor hand-off, back/forward, reload
  and deep links.
- One **bounded event layer** recording metadata per device (no content) with
  missing-measurement markers and hard size/time/retention caps (#97, #92,
  #99).
- One **run lifecycle** (start, progress, end, cancel, expiry, conflict,
  return) with a tool registry (#98, shared by #99 and #92 probes).
- A **Tor status source** per device on the existing control port plus
  bounded, local-only probes.
- Seven Developer statistics subtabs reusing existing data; new endpoints
  only where window, device or comparison parameters are missing.
- Explicit privacy/security: Developer Mode gating for new diagnostics, no
  content recording, automatic expiry for runs and exceptions, no new
  listeners.

## Non-goals / anti-goals

- No packet capture, HAR export, TLS interception or payload/body/header/
  URL-path recording in the analysis layer.
- No change to regular statistics pages beyond an "open in Doctor" entry; no
  Dashboard replacement. Existing recordings (manual, SSL errors, PF) are not
  rewritten in phase 1, only integrated via run metadata and deep links.
- No automatic cause verdict or auto playback-start detection in v1.
- No persistent rule/list edits from a temporary exception; no external
  GeoIP/leak-check services, no telemetry upload.
- No product code, tests, UI or i18n changes in *this* change (design only).
- No WireGuard (#93/#94) or VPN redesign; only a VPN/Tor summary view.

## Current state on `main` (`202701ce`)

### #92 Tor-Doktor — only global DNS-over-Tor hints

- Doctor runs a fixed check list synchronously: `DoctorService.runDiagnosis()`
  (`DoctorService.java:162-202`), one endpoint
  `/api/adminconsole/doctor/diagnosis` (`EblockerHttpsServer.java:2048`,
  `DoctorController.java:25-27`). Tor appears only as two global hints when
  the default DNS resolver is `"tor"` (`DoctorService.java:193-196`,
  `usesDnsOverTor()` `:375-378`).
- `TorController` connects to control port 9051 with cookie auth
  (`TorController.java:43-60`, `:119-145`), reconnects (`:171-197`) and only
  sends `signal newnym` / `signal reload` (`:69-71`, `:240-258`): no
  `GETINFO`, no event subscription, no multi-line reply parser, unsynchronised
  `sendCommand`. `torrc.template:1-18` has `ControlPort 9051`, cookie auth,
  `TransPort` on `0.0.0.0:12346` and `[::]:12346`, `DNSPort 9053` (v4+v6),
  `SocksTimeout 30`, and `ExitNodes`/`StrictNodes 1` only with countries.
- Per-device state is two booleans, `useAnonymizationService` and
  `routeThroughTor` (`Device.java:40-41`, `:240-257`); there is **no strict
  mode**. Tor routing reaches Squid (`SquidAclModule.java:66-71`), firewall IP
  sets (`IpAddressFilter.java:103-115`) and DNS
  (`TorController.java:303-310`). TLS/QUIC forwarding explicitly bypasses Tor
  devices (`UpstreamTlsForwarderProcessor.java:327`, `:305-315`).
- UI: `TorPage.vue:103-135` selects exit countries; `DoctorPage.vue:77-89`,
  `:103-131` renders a severity table — no bootstrap, exit, latency,
  disturbance or path view.

### #95 Developer statistics — five tabs, statistics scattered

- `DeveloperPage.vue:11` has `TABS = ['access','logs','services',
  'certificates','tools']`; route `developer` (`states.ts:737-749`), shown
  only in Developer Mode (`states.ts:1035-1037`, `App.vue:219`/`:504`);
  backend `developer/*` calls `requireActive()`
  (`DeveloperControllerImpl.java:406-410`).
- Statistics are spread over Dashboard cards, `FilterOverviewPage`,
  `DnsStatusPage.vue` (one 24 h snapshot at `:173`, cache card `:440-536`),
  `SslFailsPage.vue`, `EventsPage.vue`, `StatusPage.vue`, `UpdatePage.vue`,
  Tor and VPN pages — with no shared range, device filter, comparison or unit.
- Existing backend data: DNS per-resolver time series
  `DnsStatisticsService.getResolverStatistics(resolver, start, interval,
  unit)` (`DnsStatisticsService.java:97-118`), retention `:68-71`, route
  `/dns/stats` (`EblockerHttpsServer.java:1577-1579`), cache info
  `/dns/cache/info` (`:1561-1563`), unused by the UI; filter statistics
  `/api/filter/stats/device/{deviceId}` and `/api/filter/totalStats`
  (`:2454-2464`, `FilterStatisticsControllerImpl.java:64-83`); events
  `/api/adminconsole/events` (`:1681-1686`, global/device-less,
  `EventService.java:40-58`); updates `:1251-1263`, system status `:1033`,
  developer tools/system `:1125-1200`, SSL error recording `:1467-1473`,
  diagnostics `:1691-1701`, device recorder `:1410-1414`, manual recording
  `:1874-1880`.
- Missing: statistics tab/subtab shell, shared toolbar, comparison, unit,
  capture start, since-boot separation, device filter, windowed admin
  endpoints for dashboard-scoped sources.

### #98 Doctor active tools — one diagnosis button, tools elsewhere

- `DoctorPage.vue:77-89` calls `runDiagnosis()`; the table (`:103-131`) is
  static. `DoctorService` has no runs, tools, cancel or history.
- Tools elsewhere with incompatible lifecycles: ping/traceroute/DNS/system
  info (`DeveloperToolsTab.vue:200-390`, `DeveloperController.java:50-56`,
  `requireActive()`); manual recording
  (`ManualRecordingPage.vue:15-20`, `:167-184`; `RecordingService.java:83-158`,
  time+size limit, single active recording `:93-96`); PF domain recording
  (`DevicePersonalFirewall.vue:135-189`, `:196-212`;
  `DomainRecorderControllerImpl.java:50-80`, counters only, no end/limit);
  SSL error recording (`SslFailsPage.vue:70-87`, global toggle); diagnostics
  report (`DiagnosticsPage.vue:24-60`, start/poll/download, no cancel);
  Events, Status and Doctor diagnosis. Missing: tool registry, device+range
  hand-off, active-run visibility, end/cancel, return to previous filter
  state, concurrency limits.

### #99 Temporary device analysis — nothing exists

- PF recording stores only aggregate counters (`RecordedDomainCounter.java:
  24-60`: count, patternPassed, patternBlocked, last blocked state; **no
  timestamp, no rule/list**); `DomainRecordingService.java:70-74` logs only
  `deviceId, hostname, blocked, patternRequest`. 1 h bins expire
  (`DomainRequestRecorder.java:34-40`, `:58-71`) and merge into counters on
  read (`:84-99`); recording start/end exist per device (`:112-140`).
- The decision already carries `profileId`, `listId`, `userId`, `target`
  (`DomainBlockingService.java:675-690`) and is used on the blocked path
  (`RequestHandler.java:102-107`), but never recorded as an event; pattern
  requests log booleans only (`PatternBlockerUtils.java:61-66`).
- Manual recording (URLs/IPs for app definitions,
  `RecordingService.java:83-158`) is not a per-device timeline and URLs may
  contain paths/queries, so it must not feed the analysis layer. SSL failures
  are suggestions, Events are global; there is no per-query CNAME chain,
  resolver attribution, TCP/TLS/QUIC handshake or abort event source. TLS
  forwarder and QUIC proxy are separate services with debug flags
  (`DeveloperDebugSettings.java`), not event sinks. Missing in full:
  playback marker, bounded window, correlated timeline, rule+list per
  decision, missing-measurement markers, bounded exception with expiry,
  before/after comparison, no-content guarantee.

## Shared foundation

All four features build on five contracts. Implementation phases in the plan
below follow this order.

### F1 — Analysis context (time range, device, comparison, unit, capture start)

A serialisable context shared by URL, frontend store and backend requests:

```json
{ "range": { "from": "2026-12-31T09:00:00Z", "to": "2026-12-31T10:00:00Z", "preset": "1h" },
  "compare": "previous", "unit": "auto", "deviceId": "a1b2c3d4-...",
  "marker": { "at": "2026-12-31T09:42:10Z", "label": "Wiedergabestart" } }
```

- **Fields:** presets `15m|1h|6h|24h|7d` or custom `from`/`to`; `compare`
  `none|previous|sameTimeYesterday|sameTimeLastWeek` (default `previous`
  where supported); `unit` `auto|minute|hour|day` (server returns effective
  `bucketSeconds`); `deviceId` omitted/`all` or one device (v1);
  `marker` for #99 only.
- **State lives in the URL** (`?tab=statistics&view=dns&preset=1h&…`); the
  settings router already parses query strings into `RouteMatch.query`
  (`router.ts`). Reactive store `services/analysisContext.ts` (plain Vue 3.5,
  no Pinia) hydrates from the URL, mirrors with `history.replaceState` and
  keeps a `sessionStorage` copy per scope (`statistics`, `doctor`,
  `device-analysis`) for Back/reload. Subtab/page switches keep the context;
  reset is explicit; unsupported fields stay in the URL and show "nicht
  verfügbar".
- **Server echo:** every new endpoint returns the effective context (`from`,
  `to`, `compareFrom`, `compareTo`, `bucketSeconds`, `timezone`, `deviceId`,
  `captureStart`, `bootTime`, `sources: [{id, status, reason, captureStart}]`).
  Times are clamped to `captureStart`/retention; the UI shows "Erfassung ab …"
  and "keine Daten vor …" instead of an unexplained empty chart.
- **Since-boot vs window:** values carry `scope: "window" | "sinceBoot"`.
  Since-boot counters (cache restarts/last restart, filter total stats,
  uptime, Tor error ring) appear in a separate "Seit Neustart" block with
  reference time, never inside a series and never in comparison deltas;
  device reboot vs icapserver restart is labelled explicitly (question 13).
- **Backend helper:** `AnalysisWindow` resolves the range, clamps to
  retention, computes the comparison window, picks `bucketSeconds >=
  range/240` for `auto` and validates `deviceId`. New endpoints use it;
  existing contracts stay. **#96** adopts the same context/helper for its DNS
  endpoint, which the hub's DNS subtab consumes.

### F2 — Bounded event layer (metadata only, no content)

New `DeviceEventRecorder` (icapserver, `common.recorder`) that #97 extends
and #92/#99 consume. It complements the existing aggregate bins and does not
replace them in the first step.

**Event record** (immutable, schema-versioned, allowlisted fields only):

```json
{
  "v": 1, "seq": 1042, "ts": "2026-12-31T09:42:10.412Z", "runId": "da-7f3c…", "deviceId": "a1b2…",
  "stage": "FILTER_DECISION", "domain": "music.amazon.de", "qtype": "A", "cname": null,
  "resolver": { "id": "tor", "proto": "dns" }, "ipVersion": 4, "answers": ["203.0.113.10"],
  "port": 443, "transport": "tcp", "latencyMs": 41, "decision": "blocked",
  "rule": { "type": "pattern", "ruleId": "…", "listId": 7, "listName": "…", "profileId": 3 },
  "source": "dns", "availability": "measured"
}
```

- **Stages:** `DNS_QUERY`, `DNS_CNAME`, `DNS_ANSWER`, `FILTER_DECISION`,
  `CONNECT_TCP`, `TLS_HANDSHAKE`, `QUIC`, `ABORT`, `TOR`, `PLAYBACK_MARKER`,
  `EXCEPTION`, `SYSTEM`. Every stage a run expects appears either with
  events or with a missing marker (`availability: measured |
  not_instrumented | no_data | dropped | expired | privacy_disabled`).
- **Forbidden by schema:** URL paths/queries, HTTP headers, cookies, auth
  data, bodies, TLS payloads/keys/certificate contents, DNS payloads beyond
  qname/qtype/answers, packet captures. The type has no field for them and
  hooks receive only metadata; domains/IPs are still personal data under the
  retention rules below.
- **Hooks (v1, inside icapserver):** DNS/filter in `RequestHandler`
  (`RequestHandler.java:102-107`) and `PatternBlockerUtils.java:61-66` emit
  `DNS_QUERY`, `FILTER_DECISION` (with `profileId`, `listId`, `ruleId`,
  `target` from `DomainBlockingService.Decision`, `:675-690`) and `ABORT`;
  transaction/session context emits `CONNECT_TCP`, `TLS_HANDSHAKE`, `ABORT`
  where icapserver sees the outcome; F4 emits `TOR`; the run API writes
  `PLAYBACK_MARKER`/`EXCEPTION`. `TLS_FORWARDER`/`QUIC_PROXY` have no event
  sink today, so v1 marks `QUIC` and detailed TLS handshake stages
  `not_instrumented` (open question 7).
- **Storage:** active runs keep a bounded in-memory ring (default 5,000
  events / 2 MB per run) and persist asynchronously to Redis through a
  single-thread queue (pattern: `DomainRecordingService.java:51-68`):
  `analysis:run:{id}`, `analysis:run:{id}:events` (list, `LTRIM`, TTL),
  `analysis:run:{id}:markers`, index `analysis:runs`. Overflow drops the
  oldest events and stores a `dropped` marker with count — never silent.
  A 2 min / 500 event pre-roll buffer exists only while a device analysis is
  in "preparing" state.
- **Retention/cleanup:** finished runs keep events for a configurable TTL
  (proposal 1 h default, max 24 h) via Redis TTL + scheduled cleanup
  (pattern `DnsStatisticsService.java:68-71`). Startup marks `RUNNING` runs
  as `INTERRUPTED`; factory reset removes all `analysis:*` keys.
- **Interfaces:** #97 uses the same `FILTER_DECISION` event for its PF
  drill-down and keeps the aggregate counters for the device card (its
  recorder extension should land before or with #99); #96 aggregates
  resolver events and is not replaced by the per-query hooks.

### F3 — Diagnostic run lifecycle and tool registry

A single lifecycle for tools in the Doctor (#98), used by #92 probes and
#99's device analysis.

```json
{ "id": "run-…", "tool": "DEVICE_ANALYSIS", "state": "RUNNING", "deviceId": "a1b2…",
  "startedAt": "…", "endsAt": "2026-12-31T09:52:00Z", "finishedAt": null,
  "progress": { "events": 812, "dropped": 0 }, "context": { "from": "…", "to": "…", "deviceId": "a1b2…" },
  "origin": { "view": "statistics:dns", "url": "/developer?tab=statistics&view=dns&preset=1h&deviceId=…" },
  "expiresAt": "2026-12-31T10:52:00Z" }
```

- **States:** `PENDING → RUNNING → COMPLETED | FAILED | CANCELLED | EXPIRED |
  INTERRUPTED`. "Beenden" → `COMPLETED`; timer → `EXPIRED` (result kept);
  "Abbrechen" → `CANCELLED` (resources released, truncated result kept with
  banner until TTL). Every run has `maxDuration`; no unbounded runs.
- **Registry:** `DiagnosticToolRegistry` descriptors: id, i18n keys,
  `deviceRequired`, context fields, gating (`everyone`/`developerMode`),
  `maxDuration`, result type, cancel support.
- **Rules:** one `DEVICE_ANALYSIS` per device, one manual recording (existing,
  `RecordingService.java:93-96`), ≤ 2 concurrent runs (configurable).
  Conflict → 409 with active run id; no queue in v1. Runs are server-side
  and survive navigation/reload; UI polls every 2 s for active runs (no
  websockets).
- **Audit:** start/end/cancel/marker/exception/probe logged with admin
  session/user, tool, device and run id — no content, no client IP.
- **Return-to-filter:** opening from statistics passes `returnTo=<relative
  route incl. query>` (validated: relative, no scheme/host/`..`) and copies
  the context. Since views read context from the URL, "Zurück" restores the
  exact prior view; `origin` is stored on the run for reload. Deep link
  `/doctor?view=tools&tool=device-analysis&preset=1h&deviceId=…&returnTo=…`
  uses one helper `openInDoctor(tool, context)` and never auto-starts.

### F4 — Tor status source (backend)

Extends `TorController` without changing Tor's routing behaviour yet.

- **Control client:** new `TorControlClient` on the existing cookie auth and
  port (`TorController.java:119-161`) with proper control-protocol framing
  (multi-line `250-`/`250+`/`250 `, `650` replies, serialised requests on
  the shared connection). Commands: `GETINFO status/bootstrap-phase`,
  `status/circuit-established`, `circuit-status`, `stream-status`,
  `traffic/read`, `traffic/written`, `GETCONF ExitNodes StrictNodes`,
  `ns/id/<fingerprint>`, plus a persistent connection with `SETEVENTS
  STATUS_CLIENT NOTICE WARN ERR` for a bounded disturbance ring.
- **Signals:** bootstrap progress; configured exit countries
  (`TorController.java:240-242`) versus actual exit relay/country from a
  **local** GeoIP database (no external lookup); latency from a bounded
  probe; last disturbance from the event ring plus last control reconnect
  failure; DNS path below.
- **Per-device mapping:** a device uses Tor iff `isEnabled() &&
  isUseAnonymizationService() && isRoutedThroughTor()` (as
  `SquidAclModule.java:70`, `IpAddressFilter.java:103-115`); DNS uses Tor
  when mapped to the Tor resolver (`TorController.java:303-310`) or the
  default resolver is `tor` (`DoctorService.java:375-378`). The DNS path is
  `device → eBlocker DNS (resolver) → Tor DNSPort 9053 → exit`, or
  `→ upstream resolver (not Tor)`, or "not routed through Tor"; mixed
  states are flagged as a DNS-path mismatch.
- **Leak probes (IPv4/IPv6):** host-side probes against eBlocker-owned
  endpoints (`ipv4.eblocker.org`/`ipv6.eblocker.org`, already used at
  `DoctorService.java:114-116`) bound to the device's Tor path and resolver,
  per family: over Tor (exit X) / direct egress / blocked / not supported /
  failed. Tor does not generally carry arbitrary IPv6 exits, so IPv6 is
  tested explicitly and fail-closed under strict mode rather than assumed
  safe.
- **Strict mode (new option):** today only `StrictNodes 1` exists
  (`torrc.template:15`) for exit selection; there is no fail-closed option.
  An opt-in strict mode (device or global — question 1) blocks
  DNS/TCP/UDP/TLS/QUIC for the device when the Tor path is unavailable
  instead of falling back to direct egress; QUIC/UDP cannot traverse Tor,
  and the TLS-forwarder bypass (`UpstreamTlsForwarderProcessor.java:327`)
  must keep traffic on the Tor path. The confirmation-gated abort check
  interrupts the Tor path and verifies that IPv4/IPv6 probes **fail without
  a direct answer**, then restores state and never edits saved Tor settings.
- **Caching:** status cached in memory a few seconds; disturbance ring in
  Redis (`tor:status:events`, last 20, TTL 24 h), labelled "seit Neustart"
  when it starts with the icapserver process.

### F5 — Interfaces and dependencies

| Design | Uses from here | Provides to it |
|---|---|---|
| **#96** DNS comparison | F1 context + `AnalysisWindow`; F2 per-query hooks are independent | Windowed, per-resolver comparison endpoint and UI model consumed by the hub's DNS subtab |
| **#97** PF drill-down | F2 event record incl. rule/list and bounded storage | `FILTER_DECISION` events and recorder hooks; aggregate counters stay |
| **#101** HTTPS exceptions | Shared "bounded exception" UI/audit pattern (not code) | Expiry/override conventions for the #99 exception if both land |
| **#102/#103** diagnostics report | Explicit opt-in only: device-analysis results are **not** included in report ZIPs by default | Privacy profile fields if a report ever includes run metadata |
| **#92** Tor-Doktor | F1 context, F3 runs/probes, F4 Tor source | Tor read model used by the hub's VPN/Tor subtab |
| **#98** Doctor tools | F1, F3, F4 probe runs | Entry points, running/end/cancel and return-to-filter for all tools |
| **#99** device analysis | F1, F2, F3, F4; #97 recorder | Timeline, marker, missing markers, bounded exception, before/after |

## #92 — Tor-Doktor design

### UI in Doctor

The Doctor gets a device context bar (device selector, inherited from F1 when
arriving from statistics) and a "Tor" view (or Tor card when the selected
device uses Tor):

- **Aufbaufortschritt:** bootstrap tag/percentage (`status/bootstrap-phase`)
  and `status/circuit-established`; devices not routed through Tor or with
  disabled Tor are stated instead of a misleading 0 %.
- **Exit-Länderauswahl:** configured countries (`getCurrentExitNodeCountries()`)
  vs actual exit country of the current circuit, warning on mismatch/unknown;
  link to the Tor page for changing the selection.
- **Latenz:** last probe latency (ms, timestamp, target) plus circuit build/
  bootstrap duration where available; "noch nicht gemessen" before.
- **Letzte Störung:** newest Tor `STATUS_*` warn/err/notice event or last
  control-port reconnect failure; "keine Störung seit <Start>" otherwise.
- **DNS-Pfad:** F4 chain per device with mismatch warnings.
- **Pfadprüfung:** IPv4/IPv6 rows (over Tor / direct / blocked / unsupported /
  failed), TLS/QUIC bypass note, strict-mode status and a confirmation-gated
  "Strikten Modus prüfen (Abbruch)": Tor interrupted → IPv4 and IPv6 must
  fail with no direct traffic; state is restored and the result stored as a
  `TOR` event/run summary.

Every row shows measurement time and source; missing data is named ("Tor-
Steuerport nicht erreichbar", "Exit-Land unbekannt (keine lokale GeoIP)",
"IPv6 nicht über Tor"). "Jetzt prüfen" starts a bounded `TOR_PROBE` run
(≤ 30 s) via F3; leak/abort probes are gated by Developer Mode.

### Acceptance mapping (#92)

| Criterion | Design |
|---|---|
| Aufbaufortschritt anzeigen | `status/bootstrap-phase` + `status/circuit-established` in the Tor card |
| Exit-Länderauswahl anzeigen | configured countries vs actual exit country (local GeoIP), warning on mismatch |
| Latenz anzeigen | bounded probe latency + circuit build time, timestamped |
| Letzte Störung anzeigen | Tor event ring + control reconnect errors, labelled since-boot |
| DNS-Pfad anzeigen | per-device chain incl. resolver, Tor DNSPort, mismatch flags |
| IPv4/IPv6 prüfen | per-family host-side path probes with explicit outcomes |
| Abbruch im strikten Modus auf unbeabsichtigten Direktverkehr prüfen | fail-closed strict mode + confirmation-gated abort check requiring no direct answer |

Open points: strict mode, probe/GeoIP, control integration, audience —
questions 1–3, 10, 12.

## #95 — Developer statistics hub design

### Information architecture

`DeveloperPage.vue` gets a sixth tab `statistics`
(`ADMINCONSOLE.DEVELOPER.TABS.STATISTICS`). Inside it, sub-tabs:

```
[Übersicht] [Geräte] [DNS/Resolver] [Firewall] [HTTPS] [VPN/Tor] [System/Updates]
Zeitraum [1 h ▾]  Vergleich [Vorperiode ▾]  Einheit [Auto ▾]  Gerät [Alle ▾]  [Zurücksetzen]
Erfassung ab 30.12. 14:02 · Zeitzone Europe/Berlin
```

- Tab/subtab/context live in the URL (`tab=statistics&view=dns&preset=1h&…`);
  the shared `AnalysisToolbar.vue` is bound to F1, so subtab switches keep
  all toolbar fields.
- The tab and all new backend endpoints require active Developer Mode
  (`requireActive()`, `DeveloperControllerImpl.java:406-410`); deactivation
  while open shows the inactive state and requests return 403. Existing pages
  keep their access. Each panel shows "Erfassung ab …" and an empty-state
  explanation for ranges before capture.

### Subtabs and data sources

| Subtab | Content | Source / reuse | New work |
|---|---|---|---|
| **Übersicht** | KPI cards: DNS queries/timeouts, blocked/allowed, partially blocked, HTTPS errors, Tor state, update/system state; each with window value, comparison delta, unit, capture start, link to subtab/Doctor; separate "Seit Neustart" strip | Existing services + the subtab endpoints below | Aggregation endpoint `…/statistics/overview` |
| **Geräte** | Per-device table: requests, blocked, partially blocked, last seen, PF recording state, Tor/VPN routing, link to device details and device analysis | `FilterStatisticsService` (device IPs), `DeviceService`, `DomainRequestRecorder` start/end, Tor flags | `…/statistics/devices` (admin-scoped, windowed, all devices) |
| **DNS/Resolver** | Per-resolver time series (valid/invalid/timeout/error, median, rating), cache hits/misses/hitrate, window, last flush, restarts, comparison, capture start; cache counters split window vs since-boot | **#96**: `DnsStatisticsService.getResolverStatistics(resolver, start, interval, unit)` (`:97-118`), `getCacheInfo()` | #96 endpoint with `from/to/compare/unit`; hub consumes it |
| **Firewall** | Totals per device/domain (allowed/blocked/partially blocked), top domains, recording state + capture start, drill-down to PF recording and device analysis; since-boot totals separately | `DomainRequestRecorder` (`getRecordingStart/End`), `DomainBlockingService` logs; #97 events when available | `…/statistics/firewall`; falls back to counters + clear "no time resolution yet" note before #97 |
| **HTTPS** | SSL failure domains/apps in window, error categories, recording toggle state, link to SslFailsPage/HTTPS exceptions (#101); snapshot vs window limitation marked | SSL failures/suggestions (`SslFailsPage` data), SSL recording endpoints | `…/statistics/https` windowed aggregate by `lastOccurrence`/error time; fields without timestamps flagged |
| **VPN/Tor** | Tor state (bootstrap, exit, latency, last disturbance, DNS path), routed devices, VPN profiles/active VPN routing, links to Tor page/Tor-Doktor | F4 Tor status; existing VPN status services | `…/statistics/vpn-tor` |
| **System/Updates** | Uptime, load, memory, disk, interfaces/routes, service states, update status + last update time, recent events; snapshot/uptime counters marked as since-boot | `DeveloperSystemInfo.collect()`, updates `/updates/status`, `DeveloperServicesTab` service state, events | `…/statistics/system`; no time series, comparison shown as "nicht verfügbar" |

### Shared toolbar semantics

- **Time range:** presets + custom from/to (ISO with timezone); server
  clamps to `captureStart`/retention and echoes the effective window;
  "Erfassung ab" is always visible.
- **Comparison:** `Vorperiode` (default), `Gleicher Zeitraum gestern`,
  `Gleiche Woche zuvor`, `Kein Vergleich`; absolute/percent deltas only when
  both windows have data, otherwise "zu wenige Daten".
- **Unit:** `Auto`, `Minute`, `Stunde`, `Tag`; values labelled per bucket or
  total (e.g. "Anfragen/Stunde"); server returns `bucketSeconds`.
- **Device filter:** `Alle Geräte` + device list (name, IP), preserved in URL
  and across subtabs/tools; unsupported views disable it with a tooltip.
- **Since-boot vs window:** separate "Zeitraum" values (compared) and "Seit
  Neustart" strip/blocks with `bootTime`; API marks `scope`; never mixed.

### Performance, caching, responsive

- Bucketed server-side aggregation (≤ ~240 points per series); in-memory
  response cache 5–15 s per (endpoint, context); UI cancels stale requests
  on context change and loads panels in parallel with per-panel states.
- No polling by default: "Aktualisieren", refresh on focus, separate live
  badge for active runs (F3).
- Responsive: toolbar collapses to a "Filter" sheet, subtabs scroll
  horizontally, tables use existing responsive patterns
  (`settings-table-scroll`, `hide-sm`), charts have text summaries.

### Acceptance mapping (#95)

| Criterion | Design |
|---|---|
| Übersicht, Geräte, DNS/Resolver, Firewall, HTTPS, VPN/Tor, System/Updates unter gemeinsamer Navigation | sixth Developer tab with seven sub-tabs in URL state |
| Zeitraumwahl und Gerätefilter beim Wechsel erhalten | F1 store + URL toolbar shared by all sub-tabs |
| Vergleichszeitraum, Einheit und Erfassungsbeginn zeigen | toolbar controls + envelope echo (`compareFrom/To`, `bucketSeconds`, `captureStart`) |
| Zähler seit Neustart von Zeitraumwerten unterscheiden | `scope` field, separate "Seit Neustart" blocks, excluded from deltas |

Open points: hub vs Dashboard scope, multi-device filter, default
comparison — question 9. #96 and #97 data contracts are dependencies.

## #98 — Doctor active tools design

### Structure

`DoctorPage.vue` gets a device/context header and views `Diagnose` (existing
table), `Werkzeuge` (registry), `Aufzeichnungen` (active + recent runs) and
`Tor` (#92). Statistics pages keep "Im Doktor öffnen" entries that pass the
current device+range context and `returnTo`.

### Tool inventory and registry

| Tool | Today | Doctor integration | Gating | Max duration | End / cancel |
|---|---|---|---|---|---|
| Doctor diagnosis | `DoctorService.runDiagnosis()` | existing view; optional "recent run" entry | everyone | instant (30 s timeout) | n/a |
| Ping / Traceroute / DNS query | `DeveloperToolsTab.vue:200-390` | run entries with bounded output and target prefill from device/domain where known | developerMode | 15 s / 60 s / 10 s | timeout; process abort if supported, otherwise marked "Abbruch nicht verfügbar" |
| System info | `DeveloperToolsTab` | snapshot card linked to System/Updates | developerMode | instant | n/a |
| Diagnostics report | `DiagnosticsPage.vue` | run with status + download link | everyone (as today) | 120 s | cancel added to the report service |
| Manual recording | `ManualRecordingPage.vue` | active-state card + start deep link; adopted as run with existing time/size limits | everyone | user 5/10/… min | Beenden, Abbrechen |
| PF domain recording | `DevicePersonalFirewall.vue:135-212` | active-state card per device (unbounded toggle today; flagged as "läuft bis ausgeschaltet") | everyone | none today; bounded via #99 | stop |
| SSL error recording | `SslFailsPage.vue:70-87` | state card (global toggle) | everyone | none | toggle off |
| Tor status / Tor probe (#92) | new | Tor view + `TOR_PROBE` run | status: everyone for Tor devices; probe/abort test: developerMode | 30 s | timeout; auto-restore |
| Device analysis (#99) | new | start card, running view, result timeline | developerMode (proposal) | 10 min default, 30 min max | Beenden, Abbrechen, auto-expiry |

### Running state, end, cancel, return

- **Active runs** appear at the top of the Doctor and in `Aufzeichnungen`:
  tool, device, start, countdown to `endsAt`, state, progress (events,
  dropped), origin, "Beenden"/"Abbrechen"/"Ergebnis öffnen". A compact
  indicator shows on the Doctor header and on origin statistics pages
  ("Aufzeichnung läuft · endet 14:32").
- **End** stops collection and keeps the result (`COMPLETED`/`EXPIRED`);
  **Cancel** stops immediately (`CANCELLED`), result kept with "abgebrochen,
  unvollständig" banner until retention. Completion shows a toast with link.
- **Return:** "Zurück zu <origin>" uses `returnTo` with the exact prior URL;
  range, comparison, unit, device and page filters are restored from it. An
  invalid/missing origin falls back to Developer statistics/Dashboard.
- **Deep link from statistics** never auto-starts: the start card shows
  tool, device, inherited range (editable where supported) and the privacy/
  retention note until the user confirms.
- **Concurrency/audit:** F3 limits and server-side Developer Mode checks
  apply; start/end/cancel/return are audit-logged without event content;
  ping/traceroute/DNS output is size-bounded.

### Acceptance mapping (#98)

| Criterion | Design |
|---|---|
| Alle aktiven Diagnose-/Analysewerkzeuge im Doktor zusammenführen | `Werkzeuge` view backed by registry; inventory table above |
| Statistikseiten behalten passende Einstiege | "Im Doktor öffnen" buttons with context; existing pages stay |
| Werkzeug aus Statistik mit Gerät und Zeitraum öffnen | `openInDoctor(tool, context)` deep link + start card with inherited context |
| Laufende Aufzeichnung, Ende und Abbruch sichtbar | active-run list/indicator, countdown, Beenden/Abbrechen, result banner |
| Zurück zum bisherigen Filterzustand | `returnTo` URL + URL-driven analysis context; run `origin` survives reload |

Open points: 409 vs queue, migrating manual recording/diagnostics report
APIs — question 11.

## #99 — Temporary device analysis design

### Flow and marker

1. **Start:** Doctor → Werkzeuge → "Befristete Geräteanalyse" (or from a
   statistics row/panel with device+range prefilled). Start card: device
   (required), duration 5/10/15/30 min (default 10, max 30), pre-roll 2 min,
   privacy note ("Domains, IP-Adressen, Resolver, Entscheidungen und
   Zeitpunkte — keine Inhalte, keine URLs-Pfade, keine Header, keine
   Paketmitschnitte"), retention note, start.
2. **Preparing/RUNNING:** pre-roll buffer active, "Aufzeichnung läuft"
   banner and countdown.
3. **Playback start marker:** a prominent "Wiedergabestart markieren"
   button writes a `PLAYBACK_MARKER` at the current time and focuses the
   timeline around it (default −30 s … +90 s, adjustable). Markers can be
   added/renamed/removed retroactively inside the retained run; the first
   marker is the reference split unless changed.
4. **Reproduce & observe, then end:** "Beenden" or timer expiry
   (`EXPIRED`) keeps the result until retention; "Abbrechen" stops and keeps
   a truncated, labelled result. Summary: counts per stage, first
   error/abort/block after the marker, missing measurements, exception
   comparison, optional JSON download (question 8) — no upload, not in the
   diagnostics report.

### Event stages and correlation

- **Stages:** DNS query, CNAME chain, resolver, answers split by IPv4/IPv6,
  filter decision with `ruleId`/`listId`/`profileId`/target and resolved
  list name, TCP connect (port 80/443/other), TLS handshake outcome where
  visible, QUIC attempt/fallback/result (`not_instrumented` until the QUIC
  proxy emits events), abort reasons (timeout, reset, `SocksTimeout`,
  ICAP/Squid error, policy abort), Tor state changes.
- **Correlation:** events are grouped into "Vorgänge" by device + domain +
  time proximity (default 2 s), ordered by `seq`/`ts`; CNAME chains nest
  under the queried name; answers and connections attach by IP/time. The UI
  states facts and correlations, never a cause verdict.
- **Rule and list:** the event stores ids; names are resolved at read time
  (no duplicated list content). A rule click opens the existing rule/list
  view; if removed, the event shows ids and "Liste nicht mehr vorhanden".

### Missing measurements

The run response carries `sources`:

```json
"sources": [
  { "stage": "DNS_QUERY", "status": "measured" },
  { "stage": "DNS_CNAME", "status": "missing", "reason": "not_instrumented" },
  { "stage": "TLS_HANDSHAKE", "status": "measured" },
  { "stage": "QUIC", "status": "missing", "reason": "not_instrumented" },
  { "stage": "ABORT", "status": "measured" },
  { "stage": "TOR", "status": "missing", "reason": "device_not_routed" }
]
```

Missing stages render as labelled rows ("Keine Messung: QUIC — Quelle nicht
instrumentiert") in timeline and summary; `dropped` reports the exact count;
no traffic is "keine Messung im Zeitraum", not an error.

### Bounded exception with expiry and before/after comparison

Interpretation: during a run the user may temporarily exempt **one target
for this device** from the decision that appears to interfere (DNS, pattern,
PF or HTTPS, chosen from the blocked event) to test whether playback
changes. If a privacy exception was meant, only the entry point changes.

**Decision note (2027-01-01):** "PF" in this design means eBlocker Personal
Firewall domain blocking/recording (CoreDNS `domainfilter`, Squid ACL
helper, access-denied handler, pattern/HTTPS/QUIC ICAP), not a kernel
per-domain packet filter. PF is served by the same
`DomainBlockingService.isBlocked` + `TemporaryExceptionProcessor` hooks;
descriptor `exceptionLayers` is `["dns","pattern","https","pf"]` with
`exceptionDeferredLayers:[]` and no firewall state/rules change. Exact
normalized target/device only; malware/BPJM, parental-control access
restrictions, HTTPS Shield content/download protection, provider QUIC block
and strict Tor outage rules are not overridden; Squid ACL helper
(`ttl=10 negative_ttl=10`) and DNS blocked-TTL caches add up to ~10 s
activation/expiry lag.

- **Scope/expiry:** one exception per run, one device, one target, created
  from a concrete timeline event with confirmation; 1/5/10/15 min (default
  5), hard cap 30 min and never beyond the run's `endsAt`; automatic expiry
  (scheduler + lazy check) and on run end/cancel, icapserver restart,
  Developer Mode deactivation and factory reset.
- **Mechanism:** temporary override evaluated before the normal decision
  for that device/target only; it never edits lists, profiles, rules or
  whitelists and leaves no persistent change. Visible banner ("Ausnahme
  aktiv für music.amazon.de auf Wohnzimmer-Alexa, endet 09:47") with
  "Ausnahme beenden"; creation/expiry audited; a second concurrent
  exception is rejected.
- **Before/after comparison:** split at exception activation/marker;
  compare "vorher" (e.g. 60 s before) and "während" per stage: decisions,
  DNS answers, IPv4/IPv6, TCP/TLS/QUIC outcomes, aborts, latency. Shows
  counts/deltas, "zu wenige Messwerte" when a side has too few samples and
  "keine Messung" for missing sources; descriptive, not causal proof.

### Retention, size caps, no content, privacy

- Active run: ≤ 30 min, ring 5,000 events / 2 MB, pre-roll 2 min / 500
  events; overflow drops oldest and records the count. Finished runs:
  retention 1 h default (max 24 h), then deleted; manual "Analyse löschen".
- One device analysis at a time; admin sessions only; no automatic export or
  upload. No content recording is enforced by schema (F2) and tests; the
  existing manual recording page is never a data source.
- Proposed gating: Developer Mode for the whole tool. Start confirmation
  states what is recorded, what is not, who can see it and when it is
  deleted. Running banner in Doctor/statistics and "Alles stoppen" stops
  the run and removes active exceptions. No external lookups, no telemetry,
  no client IP in new audit records.

### Acceptance mapping (#99)

| Criterion | Design |
|---|---|
| Wiedergabestart markieren | `PLAYBACK_MARKER` button (retroactive inside retention), timeline focus |
| Zeitlich begrenzte Ereignisfolge je Gerät | F3 run with `deviceId`, max 30 min, pre-roll, persisted before TTL |
| DNS, CNAME, Resolver, IPv4/IPv6, TLS, QUIC/TCP, Abbrüche, Filterentscheidungen mit Regel und Liste zeitlich zuordnen | F2 stages + rule/list/profile on decision + ordered "Vorgänge" timeline; unmeasured stages marked |
| Fehlende Messungen kennzeichnen | `sources` + per-stage `availability`/reason, explicit UI rows and counts |
| Eng begrenzte Ausnahme mit Ablauf und Vorher-Nachher-Vergleich | single-device/target override, ≤30 min and ≤ run end, auto-expiry, before/after table with insufficient-data text |
| Keine Inhaltsaufzeichnung | allowlist event schema, metadata-only hooks, no payload/URL path/headers, schema tests |

Open points: exception semantics, gating/consent, marker automation,
instrumentation scope, export — questions 4–8.

## Data model and API sketches

### Endpoints

| Method & path | Purpose | Gating |
|---|---|---|
| `GET …/developer/statistics/{overview,devices,dns,firewall,https,vpn-tor,system}?from&to&compare&unit&deviceId` | hub subtabs, envelope with context echo | developerMode |
| `GET …/doctor/tor/status?deviceId=…` | Tor read model (F4) | admin, existing device |
| `GET …/diagnostic-tools/tools` | registry descriptors | admin |
| `GET …/diagnostic-tools/runs?active=true`, `POST …/runs` | active/recent runs; start `{tool, deviceId, params, origin}` | per tool (F3) |
| `GET …/runs/{id}`, `POST …/runs/{id}/end`, `POST …/runs/{id}/cancel` | state/summary; "Beenden"; "Abbrechen" | admin |
| `POST …/runs/{id}/markers`, `GET …/runs/{id}/events?afterSeq&stage&domain` | playback markers; ordered/paged events | admin |
| `GET …/runs/{id}/comparison` | before/after table | admin |
| `POST …/runs/{id}/exceptions`, `DELETE …/exceptions/{exceptionId}` | create/end exception `{target, eventSeq, durationSeconds}` | admin |
| `POST …/doctor/tools/tor-probe` (or tool run `TOR_PROBE`) | leak/abort probe | developerMode |

All new paths sit under `/api/adminconsole/…` and reuse `EblockerHttpsServer`
route registration and auth. Existing routes (`/doctor/diagnosis`,
`/dns/stats`, `/dns/cache/info`, `/api/filter/...`,
`/device-recorder/{deviceId}`, `/recording/*`, `/ssl/errors/recording`,
`/updates/status`, `/developer/*`) keep their contracts.

### Envelope example

```json
{
  "context": {
    "from": "2026-12-31T09:00:00Z", "to": "2026-12-31T10:00:00Z",
    "compareFrom": "2026-12-31T08:00:00Z", "compareTo": "2026-12-31T09:00:00Z",
    "bucketSeconds": 900, "timezone": "Europe/Berlin", "deviceId": null,
    "captureStart": "2026-12-30T14:02:00Z", "bootTime": "2026-12-28T03:11:00Z", "scope": "window"
  },
  "sources": [
    { "id": "dns", "status": "measured", "captureStart": "2026-12-30T14:02:00Z" },
    { "id": "quic", "status": "missing", "reason": "not_instrumented" }
  ],
  "series": [],
  "sinceBoot": [{ "id": "dns.cache.restarts", "value": 2, "scope": "sinceBoot", "reference": "2026-12-28T03:11:00Z" }]
}
```

### Storage and cleanup summary

| Data | Store | Cap | Lifetime |
|---|---|---|---|
| Active run events | in-memory ring + Redis list `analysis:run:{id}:events` | 5,000 events / 2 MB (configurable) | run TTL |
| Run metadata | Redis `analysis:run:{id}` + index `analysis:runs` | 2 concurrent active runs | 1 h after finish default (max 24 h) |
| Markers/exceptions | Redis hash/list under the run key | markers ≤ 20, exception 1 | ≤ run TTL, exception ≤ 30 min |
| Pre-roll buffer | in-memory per preparing run | 2 min / 500 events | only while preparing/running |
| Tor last disturbances | Redis ring `tor:status:events` | 20 events | 24 h |
| Existing aggregate bins | unchanged (`DomainRequestRecorder`) | existing config | existing expiry |

Cleanup: Redis TTLs + scheduled job; startup marks interrupted runs; factory
reset and Developer Mode deactivation clean active runs/exceptions/markers.
No migration of existing Redis data; new keys are separate.

## UI/UX sketches

### Doctor with tools and Tor

```
Doctor  Gerät: [Wohnzimmer-Alexa ▾]  Zeitraum: [1 h ▾]  Vergleich: [Vorperiode ▾]
[Diagnose] [Werkzeuge] [Aufzeichnungen (1)] [Tor]
● Aufzeichnung läuft: Befristete Geräteanalyse · Wohnzimmer-Alexa · endet 09:52
  [Beenden] [Abbrechen] [Ergebnis öffnen]     Zurück zu: DNS/Resolver (1 h, Alexa)
Werkzeuge: Befristete Geräteanalyse [Starten…] · Tor-Status/Pfadprüfung [Öffnen] [Jetzt prüfen]
           Manuelles Aufzeichnen [Öffnen] · Diagnosebericht [Erzeugen] · …
```

### Statistics hub

```
Developer ▸ Statistiken      (nur bei aktivem Developer Mode sichtbar)
[Übersicht] [Geräte] [DNS/Resolver] [Firewall] [HTTPS] [VPN/Tor] [System/Updates]
Zeitraum [24 h ▾] Vergleich [Vorperiode ▾] Einheit [Auto ▾] Gerät [Alle ▾]  [Zurücksetzen]
Erfassung ab 30.12. 14:02 · Daten bis 31.12. 10:00
┌ DNS/Resolver ──────────────────────────────────────────────────────────────────────┐
│ Resolver   Anfragen   Timeouts   Median   Vergleich   [Im Doktor analysieren]       │
│ unbound    12.418     4 (0,03 %) 18 ms    ▼ 12 %                                    │
│ tor        1.204      31 (2,6 %)  412 ms   ▲ 31 %                                   │
├ Seit Neustart (28.12. 03:11) ──────────────────────────────────────────────────────┤
│ Cache: 2 Neustarts · letzter Flush 09:12                                            │
```

### Device analysis running view

```
Befristete Geräteanalyse · Wohnzimmer-Alexa            endet in 06:42   [Beenden] [Abbrechen]
[ ▶ Wiedergabestart markieren ]      Marker: 09:42:10   Zeitfenster: [−30 s … +90 s ▾]
Zeit        DNS                 Filter                        IPv4/IPv6      TCP/TLS  QUIC   Abbruch
09:42:09.8  music.amazon.de     erlaubt                       A 203.0.113.10 TCP ok   nicht  —
09:42:09.9    └ CNAME …         —                             AAAA —         TLS ok   nicht  —
09:42:10.0  ★ Wiedergabestart
09:42:10.3  audio…amazon.com    blockiert (Liste 7, Regel …) [Für Gerät 5 min erlauben]
09:42:10.4  —                   —                             —              —        nicht  Timeout
⚠ Keine Messung: CNAME-Kette (Quelle nicht instrumentiert) · QUIC (Proxy nicht angebunden)
Ausnahme aktiv: music.amazon.de · noch 04:12  [Ausnahme beenden]     [Analyse löschen]
```

### Flow: statistics → tool → back

```
DNS/Resolver (1 h, Vergleich Vorperiode, Alexa)
  └─ „Im Doktor analysieren“ → /doctor?view=tools&tool=device-analysis&preset=1h
        &deviceId=alexa&returnTo=%2Fdeveloper%3Ftab%3Dstatistics%26view%3Ddns%26preset%3D1h…
        ├─ Start-Karte (Gerät + Zeitraum übernommen) → [Starten] → läuft … [Wiedergabestart] … [Beenden]
        └─ „Zurück zu DNS/Resolver“ → exakt vorherige URL (Filterzustand wiederhergestellt)
```

## Security and privacy

- **Gating:** new statistics endpoints, device analysis, Tor probes and the
  abort test require an authenticated admin session **and** active Developer
  Mode (`DeveloperModeService.isActive()`), enforced server-side like
  `DeveloperControllerImpl.java:406-410`. Read-only Tor status is available
  to admins for Tor-routed devices.
- **Data minimisation:** allowlisted event schema; no URL path/query,
  headers, cookies, bodies, TLS contents or packet captures. Domains/IPs
  live only for the TTL, are shown with a running banner, deletable
  immediately, removed on factory reset and Developer Mode deactivation.
  Origin URLs carry only view/context parameters, never domains/targets.
- **Exception safety:** one device + one target, never edits persistent
  rules/lists, always expires (≤ 30 min, ≤ run end), visible, removable,
  auto-removed on restart/deactivation/reset.
- **Strict-mode safety:** opt-in, clearly labelled, defaults unchanged;
  abort test confirmation-gated, single concurrency slot, restores Tor
  state even on failure and states exactly what was tested.
- **Probes:** only eBlocker-owned endpoints, local GeoIP database, no
  external leak-check services, no user destination data leaves the device.
- **Transport/auth/limits:** existing Jetty HTTPS API, JWT/session auth and
  CSRF conventions (`EblockerHttpsServer`); no new listeners or ports;
  mutating calls are POST/DELETE under `adminconsole.`. Concurrency caps,
  event/size caps, bounded ping/traceroute/DNS output, request timeouts,
  409 on conflicts, audit without content or client IP.
- **Diagnostics report (#102/#103):** device-analysis data is not included
  in report ZIPs unless explicitly selected in a future privacy profile; no
  secrets or content in any new log line.

## Test strategy

- **Backend JUnit:** `AnalysisWindow` presets/clamping/buckets; recorder
  allowlist (a request with secret path, query, header and cookie yields
  events without any of them), ring cap/drop markers, TTL/cleanup,
  interrupted-run recovery; run transitions (start/end/cancel/expire/409/
  limits); exception expiry/scope/non-persistence; Tor control parser
  fixtures (`250-`/`250+`/`250 `/`650`, bootstrap/circuit/stream/status),
  per-device Tor/DNS path, probe classification, local GeoIP, strict mode;
  statistics with 0/partial/full data and since-boot separation; Developer
  Mode 403 and audit entries.
- **Frontend Vitest:** `analysisContext` URL serialisation/hydration/back
  restore; toolbar retention across subtabs; hub panels with
  loading/empty/error/missing states and comparison math; Doctor registry,
  run polling with fake timers, end/cancel, countdown, auto-expiry toast,
  `returnTo` validation (reject absolute/external); timeline ordering, CNAME
  nesting, rule/list display, missing rows, retroactive marker, exception
  banner/countdown, comparison with insufficient-data text; keyboard/focus
  and accessible names.
- **E2E (Playwright harness):** stats → open tool with device+range → start
  → marker → end → back restores exact filter state; Developer Mode off
  hides tab and blocks endpoints; exception expires; run auto-expires;
  no-content check via API responses; mobile viewport toolbar/timeline.
- **Performance/soak:** 10k-event aggregation/paging, bounded memory with
  full ring, 30 min capture with 2 s polling, hub response with cached/
  uncached data, no Redis growth after TTL.
- **Device/VM manual check:** real Tor bootstrap/exit/latency/disturbance;
  stop Tor for disturbance + strict abort result and verify no direct egress
  via packet counters; IPv6 probe; QUIC fallback with Alexa/Amazon Music
  traffic; rule/list attribution; missing-stage reporting.

## Phased implementation plan

Estimates in developer-days (one dev), excluding review; phases ship
separately behind existing Developer Mode gating.

| Phase | Content | Effort | Depends on |
|---|---|---|---|
| **P0 Foundation** | F1 `AnalysisWindow` + `analysisContext` store/URL sync; F3 run model, registry skeleton, endpoints, audit, limits, cleanup | 3–4 d | — |
| **P0.5 Recorder (#97)** | F2 `DeviceEventRecorder` + `RequestHandler`/pattern hooks with rule+list; #97 drill-down consumes it | 3–4 d (shared with #97) | P0 |
| **P1 Hub shell (#95)** | `statistics` tab, subtab shell, shared toolbar/URL state; System/Updates, Geräte, Übersicht on existing data; VPN/Tor read-only | 4–5 d | P0 |
| **P1.5 DNS (#96)** | Windowed/comparison endpoint on `DnsStatisticsService`; DNS subtab + since-boot cache split; Firewall/HTTPS windowed aggregates | 3–4 d | P1, #96 |
| **P2 Doctor tools (#98)** | Doctor views, registry UI, active-run indicator, end/cancel, stats deep links + `returnTo`, wrap diagnosis/system info/report/manual recording/PF/SSL; dev tools as runs | 5–6 d | P0, P1 |
| **P3 Tor-Doktor (#92)** | `TorControlClient`, telemetry ring, Tor/DNS path, IPv4/IPv6 probes, GeoIP, strict mode + abort test, Tor view, live VPN/Tor hub data | 6–9 d | P0, F4, P2; strict-mode decision |
| **P4 Device analysis (#99) 1** | Start card, pre-roll, marker, timeline (DNS/CNAME where available/resolver/IP/filter/TCP/TLS/abort), rule+list, missing markers, end/cancel/expiry, retention | 5–7 d | P0.5, P2 |
| **P4 Device analysis (#99) 2** | Bounded exception + expiry + before/after; TLS-forwarder/QUIC-proxy event sink (CNAME/QUIC/TLS detail; firmly planned by maintainer decision 2026-12-31) | 4–6 d | P4.1, question 7 |
| **P5 Polish/docs** | i18n DE/EN, help topics, responsive/a11y, performance drills | 2–3 d | P1–P4 |

Total rough: **35–48 dev-days**; usable increments ship after P0+P1 (hub
shell), P2 (tools/return), P3 (Tor view) and P4.1 (base device analysis).
Highest risk: P3 (strict mode/leak probes) and P4.2 (forwarder
instrumentation, exception mechanism) — confirm open questions first.

## Risks and trade-offs

- **Cause remains open:** with QUIC/TLS/CNAME uninstrumented, the timeline
  may show "no measurement" exactly where Alexa/Amazon Music fails; honest
  marking is required, full usefulness needs forwarder events (extra work in
  Go/Java services; log parsing is the brittle alternative).
- **Foundation creep:** F1–F4 touch code shared with #96/#97; small
  contracts (one context, one event schema, one run model) prevent five
  special solutions; `v: 1` allows evolution.
- **In-memory buffers:** fast and bounded, but an icapserver restart loses
  active events; runs are visibly marked interrupted, Redis keeps metadata
  and finished events within TTL.
- **Strict mode is a behaviour change:** fail-closed Tor can break device
  connectivity (IPv6/QUIC). Opt-in, explicit UI, restore on failure and a
  confirmation-gated abort test limit the risk.
- **Temporary exception can look like a fix:** short-lived diagnostic probe,
  one device+target, banner-labelled, never persisted; a real rule change
  remains a separate user decision.
- **Developer Mode gating:** regular admins cannot use the hub or device
  analysis (#95 is a developer-menu feature); read-only Tor status stays.
- **Performance:** hub aggregates server-side; full-scan sources are capped
  by bucket count, cached briefly and marked approximate where timestamps
  are missing.
- **URL state:** long `returnTo` URLs, relative validation only, no targets
  or domains in query parameters.
- **IPv6 + Tor:** Tor generally provides no arbitrary IPv6 exits; the design
  reports this and blocks IPv6 under strict mode instead of implying
  anonymity.

## Open questions / decisions for maintainer

Top 3 for the next round: **Q1 (strict mode)**, **Q4 (temporary exception)**,
**Q7 (instrumentation scope)**.

1. **Strict mode (#92):** per device, group or global? Is fail-closed
   "block all traffic incl. LAN/admin except DNS-to-eBlocker" acceptable
   when Tor is unavailable? Block IPv6 and QUIC by default in strict mode?
2. **Tor latency probe / GeoIP (#92):** on-demand or periodic probe against
   an eBlocker-owned endpoint? Which local GeoIP database is acceptable, and
   who updates it?
3. **Tor control integration (#92):** persistent `SETEVENTS` connection plus
   synchronised `GETINFO` — acceptable? Localhost `SocksPort` in
   `torrc.template` for probes, or probes via TransPort/HTTP?
4. **Temporary exception (#99):** confirm "temporarily allow one blocked
   target on one device to test causality" (vs a privacy exception). Which
   layers (DNS/pattern, PF, HTTPS), duration (5 min default, 30 min cap),
   always ending with the run?
5. **Device analysis gating (#99):** Developer Mode only (proposal) or all
   admins? Is the start confirmation sufficient as consent/notice for
   device users?
6. **Marker automation (#99):** manual "Wiedergabestart" marker with
   retroactive placement inside the 2-min pre-roll enough for v1, or is
   automatic detection required?
7. **Instrumentation scope (#99):** should v1 touch `eblocker-tls-forwarder`
   and `eblocker-quic-proxy` (structured local event sink), or ship with
   those stages "nicht gemessen"? Is per-query CNAME/resolver attribution
   available from the resolver path?
8. **Export/retention (#99):** 1 h default retention (max 24 h) and manual
   delete okay? JSON download allowed? Ever opt-in in the report (#102)?
9. **Hub scope (#95):** replace or only link Dashboard statistics? Single or
   multi-device filter? `previous` as default comparison, and which subtabs
   may show "nicht verfügbar"?
10. **Tor-Doktor audience (#92):** read-only status for all admins on Tor
    devices, probes/abort test only in Developer Mode — confirm.
11. **Run conflicts (#98):** 409 with active run id instead of a queue?
    Migrate manual recording/report to the run model or wrap read-only?
12. **Tor bypass path (#92):** TLS forwarder/QUIC proxy bypass Tor devices
    today (`UpstreamTlsForwarderProcessor.java:327`). Document "TCP via
    TransPort/Squid only, TLS/QUIC not inspected", or route Tor devices
    through the forwarders too?
13. **"Seit Neustart" (#95):** which counters, and device boot or icapserver
    restart? Both timestamps are in the envelope.
14. **Terminology/i18n:** confirm "Doktor", "Werkzeuge", "Aufzeichnungen",
    "Wiedergabestart markieren", "Strikter Modus", "Seit Neustart" + English
    labels before implementation.

## Maintainer decisions (2026-12-31)

The maintainer answered the top three open questions; the remaining questions
stay open with the defaults proposed above.

- **Q1 Strict mode (#92):** per device, opt-in, fail-closed. On Tor outage all
  traffic of the device is blocked, including LAN/admin traffic, except DNS to
  the eBlocker; IPv6 and QUIC are blocked by default in strict mode.
- **Q4 Temporary exception (#99):** one blocked target on one device, default
  5 minutes (maximum 30 minutes), ends automatically with the run; applies to
  the DNS/pattern, PF and HTTPS layers, banner-labelled, never persisted.
- **Q7 Instrumentation scope (#99):** v1 ships with existing sources; CNAME,
  QUIC and TLS stages are marked `not_instrumented`. The P4.2 event sink in
  `eblocker-tls-forwarder` and `eblocker-quic-proxy` is firmly planned (no
  longer optional) and follows directly after P4.1.

## References

- Triage evidence: `/var/lib/eblocker-vm/evidence/issues-triage/part1.md`
  (#92), `part2.md` (#95, #98, #99); issue bodies in `/tmp/opencode/issue-{92,95,98,99}.txt`.
- Code references inline (`file:line`) are against `main` `202701ce`.
- Related design: [Developer Mode and License Service](2026-12-30-developer-mode-license-service-design.md).
