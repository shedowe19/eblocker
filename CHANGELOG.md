# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to a version scheme based on the Maven project
version (current release `4.6.14`; the historical `4.6.13`, `4.6.12`, `4.6.11`, `4.6.10`, `4.6.9`, `4.6.8`, `4.6.7`, `4.6.6`, `4.6.5`, `4.6.4`, `4.6.3`, `4.6.2`, `4.6.1`,
`4.6.0`, `4.5.2`, `4.5.1`, `4.5.0`, `4.4.1`, `4.4.0`, `4.3.2`, `4.3.1`,
`4.3.0`, `4.2.0` and `4.1.2` releases are retained below).
The project is licensed under EUPL-1.2 (see `LICENSE.md`).

## [Unreleased]

- **DHCP log: root-only write path and safe diagnostics reads (#213):**
  the dhclient exit hook `updateIP` no longer shell-redirects
  `/var/log/eblocker/lastreceived_dhcp_ip.log` into icapd-owned
  `/var/log/eblocker`; it writes through the new `eblocker-dhcp-log` helper
  (`O_NOFOLLOW|O_NONBLOCK`, `fstat` on the opened descriptor validating
  regular/single-link/root-owned, fd-based truncate/write, no path re-open)
  into the packaged root-only `0700 root:root` `/var/log/eblocker-dhcp`
  directory (jdeb directory entry, `/lib/tmpfiles.d/eblocker-dhcp.conf`,
  baseconfig postinst ensure, safe missing-dir creation). `eblocker-baseconfig`
  postinst migrates legacy root-owned regular DHCP logs race-safely
  (post-move revalidation inside the root-only dir, rejects symlinks/FIFOs/
  hardlinks/foreign entries without following) and reliably upgrades existing
  installations whose old stock `updateIP` conffile was kept by
  `--force-confold`: exact known legacy stock content is replaced atomically
  with the packaged hardened hook and backed up to
  `/etc/dhcp/updateIP.legacy-stock.bak`, while locally modified conffiles are
  preserved with a warning and the hardened stock stays available at
  `/opt/eblocker-baseconfig/share/updateIP`/`.dpkg-dist`. `diagnostics-report`
  now reads the DHCP log (new path with validated legacy fallback),
  `/var/log/eblocker/eblocker-system.log*` (written by `icapd` log4j2 in its
  still-writable `0750` log dir), updater/system/certvalidator/openvpn/DHCP/
  sysstat/apt logs and the TLS certificate through the new `log-read-safe`
  helper (`O_NOFOLLOW` + `fstat` regular/single-link/owner validation,
  fd-based read/copy, root-only temp copies for `zgrep`), rejecting planted
  symlinks/FIFOs/hardlinks without losing normal diagnostics output or
  redaction semantics; `developer_logs` now copies the `icapd`-owned system
  log through the same helper before tailing it. `diagnostics-report` also
  validates its argv/output directory strictly (`diag-raw-*` 0700 dir under
  `/opt/eblocker-icap/tmp`, canonical path/owner/mode; arbitrary/symlinked/
  traversal/foreign paths and extra args rejected) and stages all root output
  in a private root-only `mktemp -d`, then publishes via new
  `log-read-safe publish-tree` using dir-fd `O_NOFOLLOW`/`O_EXCL`, refusing to
  overwrite existing entries and chowning only newly created files/dirs (the
  blanket recursive `chown` is removed); system-log copies are capped at
  16 MiB/file and 64 MiB total (oversized logs skipped with warning), and the
  locally-modified `updateIP` conffile warning explicitly notes the remaining
  legacy insecure path until merged. Added adversarial
  symlink/FIFO/TOCTOU/race tests, output-dir/publish/chown regression tests,
  legacy log and conffile migration tests (stock upgrade, backup, modified
  conffile preservation), diagnostics functional checks, packaged deb checks,
  docs updates; no configuration key is added (reference remains 457).
- **Updater: close stat-then-open TOCTOU for root-written logs (#207):**
  all root-written updater/reboot/recovery logs now live in the packaged
  root-only `0700 root:root` `/var/log/eblocker-updater` directory (systemd
  `LogsDirectory=eblocker-updater`/`LogsDirectoryMode=0700`, deb directory and
  postinst ensure) outside icapd-owned `/var/log/eblocker`, so icapd can no
  longer plant symlinks/FIFOs for systemd `append:` logs or race log
  replacement. `truncate_updater_logs()` opens each log once with
  `O_NOFOLLOW|O_NONBLOCK`, validates regular/single-link/owner via `fstat` and
  truncates the descriptor (symlink/FIFO/foreign/hardlink safe); a new
  `updater-log-run` helper does the same for shell append/truncate paths
  (`updates-download-start`, `updates-recovery-start`, recovery/service
  wrappers). Consumers `updates-failed`, `updates-running-info` and
  `diagnostics-report` read the new directory and refuse unsafe log paths;
  `recover-eblocker-updates.sh` clears the new error log. Postinst migrates
  existing regular single-link root-owned logs from `/var/log/eblocker`,
  revalidates each moved entry inside the root-only dir before chown/chmod and
  rejects/removes raced symlinks/directories without following links; no
  diagnostics content is lost and no configuration key is added (reference
  remains 457). Added adversarial symlink/FIFO/foreign/hardlink/directory
  tests, migration symlink/dir swap-race tests, consumer/path tests, packaged
  deb/unit checks and docs updates.
- **Statistics: purge legacy `recorded_domains` on device delete/reset (#205 QA N1):**
  annotate `DomainRequestRecorder` as
  `@SubSystemService(EVENT_LISTENER, initPriority=6, allowUninitializedCalls=true)`
  so the production subsystem scanner runs its idempotent `@SubSystemInit init()`
  after `DeviceService`/`FilterDecisionRecorder` and before
  `DeviceEventSinkServer`, registering a delete/reset listener that validates and
  normalizes `device:<mac>`/hardware-address ids and purges all legacy
  `recorded_domains:device:<mac>:*` hour bins (Redis SCAN/pipeline DEL, history
  archive and in-memory current bin) without touching other devices or
  non-device keys; failures are logged fail-open. A per-device purge generation
  (incremented on delete/reset/developer purge, checked under the recorder
  monitor alongside the `DeviceService` recordability guard) rejects in-flight
  writes that pass the guard before a purge; `DomainRecordingService` queue
  entries capture that generation at enqueue time so queued pre-purge entries
  are dropped even after a same-MAC re-add (post-purge requests record
  normally). Device reset purges legacy history too (reset recreates the same id
  with defaults; matches `pf:decisions` #204 semantics; dashboard view reset
  #109 stays view-only). Added real-Redis listener/mapping/startup tests and
  explicit `EblockerModule` binding test; no config/API/UI changes (reference
  stays 457).
- **HTTPS exception v7 backup: drop oversized audit IDs with partial-import warning (#206):**
  audit entries with `id` > 128 or `targetId` > 300 characters are now
  dropped per entry (releasing any already-registered duplicate ID) and
  counted toward `SSL_EXCEPTIONS_PARTIALLY_IMPORTED` during verify and
  restore instead of aborting with HTTP 400; valid neighboring entries and
  strict validation of all other fields are unchanged. No configuration keys
  added (reference remains 457).
- **PF decisions: wire `FilterDecisionRecorder` subsystem init for device-delete/reset purge (#200 QA F1):**
  annotate `FilterDecisionRecorder` as
  `@SubSystemService(EVENT_LISTENER, initPriority=5, allowUninitializedCalls=true)`
  so the production subsystem scanner actually runs its `@SubSystemInit init()`
  after `DeviceService` (priority 0) and before `DeviceEventSinkServer`
  (priority 15); init is now idempotent (single listener registration) and
  purges `pf:decisions:{deviceId}`/`:meta`/index on both device delete and
  device reset. Added production startup-scanner/index wiring test plus
  real-Redis delete/reset listener purge assertions; no config/API/UI changes
  (reference stays 457).
- **HTTPS exception stores in v7 configuration backups (#101 follow-up):**
  v7 exports now include `eblocker-config/sslExceptions.json` (format
  `shedowe-ssl-exceptions-backup-v1`, schema 1; missing/zero schema and null
  lists default tolerantly, future/negative schema rejected) covering exact
  exceptions, temporary test exceptions, suggestion dismissals and the last 50
  audit entries (24 h undo expiry, undone state and `before` snapshots
  preserved). Hosts, labels, device IDs, actor refs, dismissal keys and audit
  snapshots are encrypted per value with the backup password (`@JsonEncrypt` +
  AES-256-GCM); only allowlisted metadata is exported and Squid ACL
  artifacts/secrets are never included. Restore validates hosts/IPs/scopes/
  device IDs and undo `before` snapshots strictly, bounds timestamps against
  trusted restore time (temporary lifetime max 60 min, audit undo window max
  24 h, future/missing/overlong timestamps clamped/expired), clamps durations
  and caps (20 active temp, 64 distinct active hosts, 100 inactive temp, 50
  audit, 1000 exact, 1000 dismissals, 256 device IDs, bounded IDs/text;
  expired ACTIVE entries marked `EXPIRED`; missing existing device IDs
  preserved like live stores; malformed device IDs filtered with warning),
  replaces all stores atomically (save/artifact failure rolls back stores and
  ACLs), regenerates Squid exact/temp artifacts and requests a reload;
  invalid/foreign/over-cap/filtered/pruned entries are reported with
  `SSL_EXCEPTIONS_PARTIALLY_IMPORTED`, while fresh valid exports read one
  consistent snapshot without stale inactive entries and verify cleanly
  (including factory-reset verification). `includeKeys=false` warns
  `NO_PASSWORD_SSL_EXCEPTIONS_NOT_IMPORTED` and leaves existing exceptions
  untouched; older v7 backups without the entry remain readable and leave
  existing HTTPS exceptions untouched. Added provider and configuration-backup
  roundtrip/cap/legacy/undo/timestamp-PoC/atomic-save regression tests, updated
  backup docs; no configuration keys added (reference remains 457).
- **PF decisions: TLS/QUIC connection context, allow provenance and P4.2 sink/docs alignment (#97):**
  P4.2 local sink events from `eblocker-tls-forwarder` (`TLS_HANDSHAKE`) and
  `eblocker-quic-proxy` (`QUIC` and inner `TLS_HANDSHAKE`) now feed
  `FilterDecisionRecorder` for enabled devices with
  `domainRecordingEnabled=true`, independent of an active `DEVICE_ANALYSIS`
  run (run-scoped #99 events remain unchanged and both coexist without
  duplicates). Rows are metadata-only connection context: optional
  `kind:"connection"` (v1-compatible, omitted on normal rows), layer
  `TLS`/`QUIC`, source `sink-tls`/`sink-quic`, rule type `none`, normalized
  decision `allowed` for `ok|allowed` and `blocked` for
  `blocked|failed|timeout|error|unsupported`; no port, transport, latency,
  client IP or content. The 0600 registration file now publishes the union
  of active-run and recording-enabled device ids (ids only) and refreshes on
  device changes; Go services stay inert while it is empty. `DecisionQueryService`
  excludes connection rows from `summary` attempts/allowed/blocked/targets and
  partial/stageMix math, exposes them as context rows only for exact
  target/layer queries, and reports honest TLS/QUIC `coverage.layers`
  (`measured` with events, `missing`/`no_data` when sink heartbeat is fresh,
  `missing`/`not_instrumented` only when unavailable). Pattern pass provenance
  now tags temporary exceptions (`exception` + id), central ALLOW (`central`
  + id/domain/scope), and local custom whitelist passes (`whitelist`, list
  id/name where available), keeping honest `none` for unknown context,
  page-context domain-whitelist passes without a per-request category/causal
  signal, and unchanged #99 run events; HTTPS-exception provenance remains
  unobserved because Squid splices before ICAP. Sink ingest re-validates
  device enabled/recording/existence for queued batches; recorder purge
  generation/existence guard prevents post-purge deleted-device key
  recreation; sender/pre-queue drops for recording-only devices feed
  recorder metadata/`dropped`/`truncated`; connection rows share per-device
  caps and scan budget with decision rows (documented tradeoff, visible
  drops/truncation). P4.2 docs/config-reference comments updated (key count
  stays 457); no new config keys.
- **WireGuard review nits (provider/phase-4):** remove unused
  `WireGuardProviderDevicesRequest`/`WireGuardProviderEnabledRequest` model
  classes and wildcard imports in WireGuard tests; pass
  `vpn.iproute2.rttables.offset` to `wireguard_provider_routes` via
  `--offset <n>` (helper validates bounds and rejects route/table ids
  colliding with reserved 253/254/255; `RoutingController` skips colliding
  ids on allocation and cleanup skips reserved 253/254/255 for both mapped
  `wireguard<id>` names (flushed by numeric id) and the numeric sweep);
  add provider boot-restore cleanup test with a persisted runtime route id
  and ERROR-state `endpointResolvedIp` refresh/clear test; provider
  `GET /status.serverMode` now reports `transitioning` during a reserved/
  in-progress server transition; boot server restore failures refresh DNS
  peer mappings (both IPv6-prerequisite and start-failure paths); a clean
  provider race loss in server mode apply no longer records
  `lastError=apply_failed`; Phase-4 UI clears endpoint/peers/gated loading
  flags when leaving gated state and keeps gated loading sequenced so an
  older pending load cannot clear the newest load's lock; docs/changelog
  wording now matches endpoint save applying the authoritative PUT response
  (while other mutations await a fresh load).
- **Follow-up hardening: bounded event persistence drain, safe updater log truncation, jump id invariant and reboot preemption marker cleanup (#184/#187/#191/#193):**
  `DeviceEventRecorder` now limits one active persistence request to a bounded
  number of append batches and reschedules remaining unpersisted events through
  the normal active-persistence queue, so sustained event streams cannot hold
  the worker/write lock and starve final snapshots, markers or removal; new
  tests cover multi-byte UTF-8 byte caps, single events above the byte cap,
  mid-drain append failure retry/order and sustained-arrival fairness.
  `truncate_updater_logs` skips symlinked, non-regular and foreign-owned log
  paths fail-safe (normal logs still truncate per run), `eblocker-updater.service`
  sets `UMask=0077`, and packaged helper/logging/unit tests assert the
  behavior. `BlockerService` resolves `MALWARE_URL` only to the built-in
  Blocker API id exposed by `getBlockers()` (no dangling definition ids), and
  `eblocker-reboot.sh` clears an unconsumed `/run/eblocker-updater-reboot-now`
  marker on early/disabled-wait exits while preserving wait preemption.
  No configuration key changes (reference remains 457).
- **UI: render TLS/QUIC connection context rows in PF decisions (#97):**
  `firewallDecisions.ts` strictly maps optional `items[].kind` (`connection`
  only; malformed items are dropped safely) and `DecisionBreakdownPanel`
  renders TLS/QUIC connection context rows distinctly in the table and mobile
  cards: "Verbindung"/"Connection" chip, honest outcome wording ("Verbindung
  erlaubt"/"Verbindung blockiert oder fehlgeschlagen") instead of rule-block
  labels, list "—"/rule "Verbindungsergebnis, keine Sperrregel", honest
  target-class context when `targetClass` is absent, and no rule-jump or
  central-list handoff actions. A context note (shown for connection rows or
  TLS/QUIC layer selection) explains they are context only and not counted in
  decision/target/partial totals; coverage layers display
  `measured`/`no_data`/`not_instrumented` honestly. Connection chips/badges and
  context notes wrap at word boundaries (no mid-word breaks in the 1280 table)
  and use semantic light/dark soft status tokens with adequate contrast in
  both themes. Summary counts and legacy aggregate labels stay unchanged.
  Tests cover DTO mapping, table/cards, pagination, coverage labels, DE/EN and
  Statistics/Device integration; docs updated. No backend or configuration
  changes (reference stays 457 keys).
- **Tor strict mode: fail-closed apply when resolver normalization fails in OUTAGE/UNKNOWN (#173 follow-up):**
  `TorStrictModeService` now applies the fail-closed firewall snapshot
  (OUTAGE/UNKNOWN drop rules), DNS blocked REFUSED view and Go state file
  even when resolver normalization/verification fails (e.g. externally
  changed resolver plus Redis/write failure), instead of aborting before
  `updateFirewall()` and leaving stale ACTIVE rules. `enforced` stays false
  (`enforcement_pending` for `resolver_not_tor`, `enforcement_failed` for
  write failures), retries continue (failed applies no longer skip because
  an old applied signature matches) and recovery to ACTIVE still requires
  normalization and verification before `enforced=true`. Added active→outage
  resolver write/verification failure and recovery tests; updated RUNBOOK/
  DEVELOPER_MODE strict-mode wording. No config/API changes (reference stays
  457).
- **Updater: reject/defer recovery while reboot gate is pending/active (#189 L-2 follow-up):**
  `POST /api/adminconsole/updates/status {"recovering":true}` returns HTTP
  409 `adminconsole.updates.error.recoveryBlockedByPendingReboot` when a
  reboot is pending or the gate is waiting/draining/restarting/rebooting;
  recovery remains available without a pending gate.
  `recover-eblocker-updates.sh` independently fails closed before `dpkg`
  when the pending state/flag exists, `eblocker-reboot.service` is active,
  the reboot gate lock is held or another updater is live, and with no gate
  pending it routes the safety reboot through the gated manual
  (`automatic=0`) `eblocker-reboot.sh` drain/reboot path instead of a direct
  `systemctl reboot`. Added controller/HTTP and shell tests (including drain
  order and blocked pending/active cases); updated RUNBOOK/DEVELOPER_MODE.
- **Docs: Tor transport probe wording, loopback HTTPTunnelPort and config-key count:**
  corrected `torTcpEgressProbe` descriptions to the local loopback-only
  HTTPTunnelPort CONNECT probe (`127.0.0.1:12347`, unauthenticated local Tor
  listener, no external ICAP client, no payload, honest blocked/failed
  limits; TransPort 12346 resets direct CONNECT), documented the
  loopback-only caveat in README/DATA_FLOW/GLOSSARY/RUNBOOK/DEVELOPER_MODE,
  and updated stale configuration-reference counts from 449 to 457 keys.
- **History/USB cleanup hardening (#134 QA/review follow-ups):**
  prepare/check/commit now remove stale encrypted `.cfg` files from
  aborted/retried preparations and interrupted `.partial` files for strict,
  bounded regular non-symlink history names only (ignoring symlinks/dirs,
  keeping the active proof `.cfg` until the verified commit, which now deletes
  the proof only after archive read-back). `selectArchive` and stale-file scans
  are capped at 200,000 USB entries. Failed restore validation/projection
  discards the newly restored root-only staging under
  `/var/lib/eblocker-restored` via verified no-follow handles before returning
  409 `history_failed`. `history_usb finalize` touches `finalized` on early
  failure exits only inside the `eblocker-history-reset.service` cgroup so the
  reset lock holder cannot stay blocked, and `stopped_check` accepting
  `inactive`/`failed` (SIGTERM exit 143) is documented as intentional.
- **UI polish: PF jump deep links, update actions and hash deep-link reload (#97/#186/#190/#134):**
  FilterDetails Back preserves the jump query (including from static overview
  rows with table data) and reports an existing list with malformed
  type/category honestly instead of as missing; the eager load-time search
  haystack warm-up is removed (lazy cached matching retained). When the
  blockers API exposes no list content (built-in/URL-backed lists), the
  content-match row shows a localized "content matching unavailable" note
  instead of a misleading no-entry-match note. The reboot action ignores a
  POST resolved after unmount (no refresh or 20 s confirmation timer is armed)
  and UpdatePage queues a forced post-request status refresh that arrives
  while a full status load is in flight without overwriting unsaved quiet
  settings. Full-page reloads now keep valid hash deep links (filter
  overview/details and decision handoff queries, including through login and
  the one-time splash screen) instead of resetting to `#!/`. Updated
  `docs/RUNBOOK.md` (non-negative `jump.listId` including 0) and
  `docs/DEVELOPER_MODE.md`/`docs/RUNBOOK.md` config-reference key count
  (457). No backend or configuration changes.
- **UI polish: device analysis preparing state and Tor strict status retry (#175/#176 follow-ups):**
  suppress the top-level dropped-events banner while a device analysis is
  still preparing (pre-roll drops stay visible in the preparing progress
  instead), use preparing-specific wording for the tool-card active note,
  run-card progress and the start notification, rephrase the pre-roll
  summary note to avoid pluralization errors at count 1, treat only an
  explicit `preRollSupported: false` as unsupported across the tool card,
  run card and summary panel, expose static preparing banners as
  `role="note"` so only the sr-only live region announces the transition,
  and keep the device strict Tor status neutral while a failing status retry
  is in flight instead of briefly flickering to "Enabled". No backend or
  configuration changes.
- **Personal firewall decision filter-list jump: custom/other list deep links (#97, VM106 QA follow-up):**
  `filterList` decision jumps resolve the non-negative `/api/blockers/`
  Blocker API list id (including id `0` for the first built-in blocker; ids
  are parsed/serialized as non-negative integers, rejecting negative,
  non-numeric and malformed values while treating empty/missing as absent)
  and, for lists without a static overview row (e.g. `DOMAIN`/`CUSTOM`,
  `DOMAIN`/`PARENTAL_CONTROL`), show a matched notice with an "Open list"
  action instead of a false missing notice and open `filterdetails` directly
  with a synthesized type/category/localized-name entry and
  `type`/`category`/`listId`/`q`/`highlight` query. `FilterDetailsPage` is
  self-sufficient when opened from a direct or hash-refreshed deep link
  without the in-memory `entry` param: it rebuilds the type/category context
  from the query, loads `GET /api/blockers/?type=…&category=…`, finds and
  highlights the list by id, prefills search, shows content matches and keeps
  honest missing-list/load-error notices; static category jumps still
  highlight the overview row and open details with prefilled search. Targets
  and search terms are echoed as provided without leading-dot rewriting; new
  DE/EN strings live under `ADMINCONSOLE.FILTER_OVERVIEW.DEEPLINK.*`. No
  backend/Java or configuration changes (reference stays 457).
- **PF decisions: resolve filter-list jump ids to Blocker API ids and normalize leading-dot targets (#97, VM106 QA findings 1–2):**
  `DecisionQueryService` now resolves `jump.listId` for `filterList` jumps to
  the Blocker API id exposed by `/api/blockers/`, computed at read time via
  `BlockerService` (`ExternalDefinition`-backed lists use the definition id;
  built-in domain/pattern/malware/content lists use the process-local
  `BlockerIdTypeIdCache` pseudo id assigned consistently with
  `BlockerService.getBlockers()`; unknown/unexposed lists omit the jump).
  Stored `event.rule.listId` and API `rule.listId` keep the underlying
  filter-list reference. `DeviceEventSanitizer.normalizeDomain` strips leading
  dots in addition to trailing dots, so `HostnameFilter` matched `.domain`
  values become normalized targets (`list-alpha.example`) in
  `FilterDecisionEvent`, persistent decision rows and #99 device events;
  legacy persisted dotted rows normalize on
  deserialization and exact-target filters match them. Added unit coverage
  for `BlockerService`/`BlockerIdTypeIdCache` id resolution against
  `getBlockers()`, `DecisionQueryService` jump and target filtering,
  sanitizer/schema/recorder and hook paths. Updated `docs/DEVELOPER_MODE.md`
  and `docs/RUNBOOK.md`; no UI or configuration changes (reference remains 457
  keys).

- **UI follow-ups: localized history errors and PF rule-jump handoff polish (#134/#97):**
  map the backend history error keys `historyUnavailable`/`historyProtected`
  to localized `HISTORY_UNAVAILABLE`/`HISTORY_PROTECTED` messages instead of
  the generic `UNKNOWN` fallback. The rule-jump handoff now carries
  `source=decisions` in the route query so reloaded/bookmarked URLs keep the
  decision prefill note instead of the HTTPS note, and editing domain, action,
  subdomains, scope or target user after a preview invalidates the preview and
  confirm state until a fresh preview is run. Filter details caches lowercased
  search haystacks and per-list content lines, shows an error with retry when
  the deep-linked list load fails instead of staying in `loading`, disabled
  decision jump buttons keep their visible label as accessible name with the
  reason referenced via `aria-describedby`, unknown API jump kinds map to the
  honest unknown-target reason, and outdated PR3 residuals are removed from
  `docs/DEVELOPER_MODE.md`. No backend or configuration changes.

- **Updater: preserve updater logs on service stop (issue #80, F1 follow-up):**
  `eblocker-updater.service` now uses `StandardOutput=append:` /
  `StandardError=append:` instead of `truncate:`. systemd re-opens the unit's
  stdio files for `ExecStopPost=/bin/rm -f /run/eblocker-updater-running`, so
  the old `truncate:` mode wiped both
  `/var/log/eblocker/install-eblocker-updates*.log` files to 0 bytes on every
  service stop (reported as finding F1 in #80 VM106 QA). The install script now
  calls `truncate_updater_logs` once at startup before its first log line,
  preserving per-run bounded logs and latest-attempt `updates-failed` error
  detection; `ExecStopPost` marker cleanup and PID/cmdline/
  owner/mode-validated stale-marker handling are unchanged. Added
  `test-updater-logging.sh` (unit static assertions plus a systemd
  truncate/append open-semantics simulation mirroring the QA repro, stop-time
  marker cleanup and startup truncation), updated
  `test-install-eblocker-updates.sh`/CI wiring and RUNBOOK log/marker notes.
  No `configuration.properties` changes (reference stays 457); no UI changes.

- **Updater: start reboot gate non-blocking from `updates-start` (issue #80, follow-up):**
  `updates-start` now starts `eblocker-reboot.service` with `systemctl
  --no-block` in the pending-reboot branch so `POST
  /api/adminconsole/updates/status {"updating":true}` returns immediately
  while the oneshot gate continues its quiet wait/drain; the UI can refresh
  live status instead of hitting its 20 s timeout and showing a false error.
  The reboot-now marker, `|| true` error handling, quiet-wait/drain gating
  and lock behavior are unchanged. Shell tests assert the non-blocking
  invocation (with a fake systemctl that would block on a synchronous start)
  and RUNBOOK wording is updated.

- **Update menu: announce pending reboot and drain state, offer immediate reboot (issue #80, UI follow-up):**
  the Update page shows a persistent pending-reboot banner with localized
  reason classes from `rebootReason` (safe fallback for unknown sanitized
  tokens), the latest `rebootScheduledAt` deadline formatted in the browser
  locale/timezone with a live countdown, and an honest quiet-window/bounded
  drain explanation; while `rebootPending` is true normal “Update now” and the
  automatic-updates toggle are disabled with explanatory hints. `UpdatePage`
  and `UpdatingView` map `drainState` (`waiting`, `draining`, `restarting`,
  `rebooting`; unknown/transient states return to `idle`) with priority over
  normal update/quiet-wait text, keep polling, and hold the updating view
  while a reboot is pending. Both views offer “Reboot now” / “Jetzt neu
  starten” behind an accessible confirmation dialog warning that active
  streams and connections may be interrupted; the action reuses
  `POST /api/adminconsole/updates/status {"updating":true}` (with a pending
  reboot `updates-start` only signals/starts the reboot gate non-blocking,
  never apt/dpkg) with pending/disabled state, error + retry and no
  double-trigger. Existing
  quiet-network settings and “Install now” behavior are preserved when no
  reboot is pending. `UpdatingView` polls `GET
  /api/adminconsole/updates/status` every 2 s while mounted and refreshes
  immediately after a reboot request so live `drainState`/`rebootPending`
  state is not frozen by the `/systemstatus` cache once the updater stops;
  overlapping poll responses are sequence-guarded, the reboot action is
  disabled with an explanation during checking/downloading/recovering, and an
  unconfirmed request clears to a retryable error after 20 s. Adds DE/EN
  strings, Vitest component/service tests, browser checks at 1280 (EN) and
  390 (DE), and RUNBOOK/DEVELOPER_MODE notes; no backend/Java changes.

- **Updater: PR #184 review/security hardening (issue #80, part 3 follow-up):**
  fixed Maven resource filtering corrupting `${file}` in packaged
  `updater-common.sh` (state writes now work from the built deb and a
  packaged-deb content/execution check verifies extracted helpers); hardened
  `/run/eblocker-updater-reboot.lock` to mode 0600 root/current-user with
  owner/mode/symlink validation, fail-closed errors and `UMask=0077`;
  separated `/run/eblocker-updater-reboot-now` preemption from the installer
  marker and blocked `updates-start`/`updates-start-automatic` from starting
  apt/dpkg while reboot is pending (manual request starts/forces the gated
  reboot only), with updater-active checks and rollback/restart of previously
  active Squid/TLS/QUIC frontends on abort/reboot-command failure; made
  updater-active markers PID/cmdline/owner validated with stale cleanup,
  signal traps and `ExecStopPost`, and removed the pre-#184
  `systemctl status` staging fallback so first upgrade restarts icapserver
  immediately; raised reboot unit timeout to 90000 s, bounded
  `run_bounded` fallback with TERM→KILL, stripped multiarch suffixes in
  reboot classification, handled `DateTimeException` and empty runtime status
  when no reboot is pending, and updated RUNBOOK/DEVELOPER_MODE/tests.

- **Updater: restart bundling, reboot gating and connection drain (issue #80, part 3):**
  maintainer scripts of `eblocker-icapserver`, `eblocker-baseconfig`,
  `eblocker-certificate-validator` and `eblocker-squid` now detect an active
  updater run (`/run/eblocker-updater-running`, legacy automatic marker or
  `EBLOCKER_UPDATER_RUNNING=1`) and stage canonical unit names in the
  root-owned mode-0600 `/run/eblocker-updater-restart-needed` file instead of
  restarting services mid-install (atomic/deduped, allow-listed tokens;
  `daemon-reload`/enables and dpkg repairs unchanged). After installation,
  `install-eblocker-updates.sh` classifies reboot need explicitly (Debian
  `/run/reboot-required[.pkgs]` contract plus kernel/libc/systemd/base-OS
  package classes) and no longer touches `/run/reboot-required` for pure
  eBlocker package/UI/list updates; pending reboots are coalesced in
  `/run/eblocker-updater-reboot-pending`. Without a pending reboot, a new
  controlled phase (`updater-restart-services.sh`) performs a final bounded
  quiet wait for automatic core restarts and drains connections before
  restarting staged units once in fixed order (graceful Squid stop with
  `shutdown_lifetime 10 seconds`, TLS/QUIC stop after Squid drain, icapserver
  within its 30 s stop timeout, `EBLOCKER_UPDATE_DRAIN_SECONDS` bound 1..300
  default 15, timeouts/failures logged and non-fatal). `eblocker-reboot.sh`
  replaces the immediate `systemctl reboot` in `eblocker-reboot.service`: it
  acquires a lock, coalesces reasons, announces/logs the pending reboot and
  latest deadline, waits for a bounded quiet-traffic window (same heuristic
  and manual override/preemption), drains connections, and clears
  `/run/eblocker-updater-reboot-pending` and `/run/reboot-required[.pkgs]`
  only after `systemctl reboot` succeeds; failures keep flags pending.
  `recover-eblocker-updates.sh` keeps its forced safety reboot while marking
  the updater active during `dpkg --configure -a`. Additive status API fields
  `rebootPending`, `rebootScheduledAt`, `rebootReason` and `drainState`
  (backend only; update-menu UI remains a separate frontend PR). Added
  deterministic shell suites `test-restart-bundling.sh` and extended
  static/quiet tests + Java `UpdaterRuntimeStateTest`/status tests; docs and
  packaging checks updated. No `configuration.properties` key changes
  (reference stays 457), no UI/CoreDNS file changes.

- **Updater: download/install separation and configurable quiet deferral (issue #80, part 2):**
  `install-eblocker-updates.sh` now downloads package files with
  `apt-get -y --download-only dist-upgrade` after `apt-get update` and the
  plan/removal guard, before waiting for a quiet installation window; download
  traffic is not deferred and a download failure aborts without installing.
  Automatic updates then wait as before (no apt lock held), re-check the plan
  and re-download if it changed, and install from cached packages with
  `--no-download` plus `--force-confdef/--force-confold`. Empty and list-only
  plans never wait; manual updates still install immediately. Quiet-update
  settings (`quietUpdateEnabled`, `quietUpdateMaxWait`, `quietUpdateWindow`,
  `quietUpdateInterval`, `quietUpdateThresholdKib`, defaults 1/900/30/5/8
  matching the script) are now part of `AutomaticUpdaterConfiguration`,
  persisted in Redis, exposed additively via the update status/config API
  (missing fields preserve existing values) and written atomically to
  `/opt/eblocker-icap/updater/settings.conf` (`0644`, packaged `0750 icapd:icapd`
  directory) by `QuietUpdateSettingsStore`. The root updater reads the file
  with a strict whitelist parser (regular files only, max 4 KiB, bounded
  integers, no shell sourcing); precedence is built-in defaults <
  `/etc/default/eblocker-updater` (unchanged dpkg conffile) < managed file
  (present only after explicit API configuration). Explicit immediate
  installation while an automatic run is waiting is supported end-to-end:
  `POST /api/adminconsole/updates/status {"updating":true}` in state
  `UPDATING` calls the new `SystemUpdater.requestImmediateUpdate()`, which
  runs `updates-start` to touch `/run/eblocker-updater-now` and preempts the
  wait at the next sample. Extended deterministic updater tests (download
  ordering/lock/plan-change/download-failure, managed-settings parser and
  runtime override) and Java tests for configuration, storage, controller and
  preemption; docs updated. No configuration.properties keys change
  (reference stays 457); update-menu UI and restart bundling are covered by
  follow-up PRs.

- **Update menu: configure quiet-network installation and start immediate install (issue #80, UI follow-up):**
  The Update page now exposes the quiet-update settings (enable/disable,
  maximum wait, quiet window, sample interval and traffic threshold in
  KiB/s, bounds 1–86400) loaded from the effective status values and saved via
  `automaticUpdatesConfig` while preserving the existing automatic-update time
  window (begin/end). Invalid inputs are blocked with accessible inline errors
  before any request; failed saves show an alert and roll back the draft to the
  last persisted values. Automatic-update configuration controls (toggle,
  set-time dialog and quiet form) are gated on a successful status load: a
  failed or pending initial status request disables them, shows an error with
  retry, and never posts default values over persisted settings. The existing
  automatic-update toggle and set-time dialog semantics remain unchanged
  (time-only posts keep persisted quiet values). The Updating view now shows
  an “Install now” / “Jetzt installieren” action while
  an automatic update is waiting for a quiet network (`waitingForQuietNetwork`);
  it posts `{updating:true}` to preempt the wait, disables the button while
  pending, reports errors inline, keeps polling, and is not shown for
  downloading/checking/recovery or other states. Adds DE/EN strings, Vitest
  component/service tests and browser checks at 1280 (EN) and 390 (DE).

- **History archive, protected cleanup and USB-verified factory reset (#109 / PR #134):**
  device history is preserved outside Redis under `/var/lib/eblocker-history`
  (firewall bins, HTTPS failures, events, filter counters, resolver overflow
  and confirmed cache windows; rotating 1/6/12/24 h and 1/7/30 day segments,
  storage reserve warning, no automatic deletion). The legacy destructive
  routes for events, HTTPS failures and total/device blocked-domain stats
  return HTTP 403; clearing is only available in Developer Mode → Tools with
  admin password and explicit confirmation. Factory reset requires active
  Developer Mode, a password-protected administrator account, a verified
  current V7 export and re-entered backup password/confirmation; a root
  `history_usb` helper encrypts configuration and history to USB
  (EBH1/AES-GCM), verifies read-back and stops writers in order before reset,
  while direct legacy/USB-marker launch of `factory_reset` exits 77. Restored
  USB history is imported separately under `/var/lib/eblocker-restored` and
  counted apart from live data (`HistoryStatistics`, offline
  `HistoryRecovery`). Recording files move to
  `/var/lib/eblocker-history-capture/current/...` and `recording_start`
  receives time/size limits; the configuration reference is regenerated
  (457 keys). Adds history/USB/controller/CoreDNS regression tests; the
  dashboard display-only reset from #111 is unchanged. Restore/import
  directories `/var/lib/eblocker-restored` (`0700 root:root`) and
  `/var/lib/eblocker-history-imports` (`0750 root:icapd`) are provisioned by
  `/lib/tmpfiles.d/eblocker-history.conf`; root helpers verify owner/mode and
  use no-follow secure directory handles, the helper lock is held through
  finalize with a pinned `HISTORY_PROOF_ID`, restore enforces byte/entry caps
  and cleans stale stages, password/key buffers are wiped, and archive
  selection ignores symlinks/oversized files (`nosuid,nodev,noexec` USB mount).
  CI now runs `tests/recording/history.sh` and `history_usb_media.sh` plus
  packaging assertions via `tests/ci/test-history-usb.sh`.

- **Personal firewall decision rule jump and scope-confirmed handoff (#97, PR3):**
  decision rows now offer fixed-route actions derived from the server `jump`
  descriptor (never raw URLs): `filterList` opens `filteroverview` with
  `listId`/`highlight`/`q`, where the matching category row is highlighted and
  scrolled into view and `filterdetails` opens with the search prefilled and
  the referenced list highlighted (honest missing-list/load-error notices and
  matching content lines or an explicit no-content-match note); `centralRule`
  opens the device Rules tab with the domain highlighted; `httpsException`
  opens the HTTPS exceptions page with the host highlighted; `deviceAnalysis`
  opens the Doctor device-analysis tool view for the device (or the run view
  for `runId` descriptors after checking run availability) and disabled states
  for removed/disabled/not-loaded/lookup-failed/unknown jumps show a visible
  reason/tooltip. The `#99` device-analysis timeline uses the same shared
  filter-list jump helper. “In zentrale Liste übernehmen” / “Take over into
  central list” prefills the existing Rules tab with the target domain and
  the inverse suggested action (blocked → ALLOW, allowed → BLOCK), both
  actions and explicit `DEVICE`/`USER` scope selection remain in the existing
  form; preview now displays the scope explicitly and the confirm button names
  the concrete device or user (e.g. “Confirm as device rule for …”), still
  requiring preview + explicit confirmation/`confirmConflict` with no direct
  write endpoint from the breakdown. PATTERN rows optionally link to the
  existing HTTPS exact-host exception flow; device names in the all-device
  statistics view link to the device personal-firewall tab. Also hardens the
  PR #185 client mapping (rejects malformed payload types, maps non-`ApiError`
  failures to UNKNOWN instead of NETWORK), extends 44 px touch targets to the
  new device/statistics controls, gives the decision panel an accessible name
  and visible focus indicator, and removes hard-coded 24 h/storage-only
  wording. Adds `filter-overview-deeplink.spec.ts`,
  `devices-rules-prefill.spec.ts` plus rule-jump/route tests. No new backend
  endpoints or config keys (reference stays 457).

- **Personal firewall decision breakdown UI (#97, PR2):** shared read-only
  `DecisionBreakdownPanel` shows individual firewall decisions with time,
  target/layer, device, decision, resolved list/rule and honest rule states
  in Statistics → Firewall (inline "Aufschlüsseln" drill-down using the
  current toolbar range/device context and Developer-Mode statistics
  endpoint) and Device details → Personal firewall (admin device endpoint
  without Developer Mode, window selector 15m/1h/6h/24h/custom,
  "Aufschlüsseln" actions from summary/domain rows, no fetch while recording
  is off). Adds summary counts (decisions/checks, allowed, blocked, targets,
  partial/stage-mix targets), partial classification badges/reasons
  (`mixedTime`/`mixedDevices`) with explanation that no page-level partial
  loading is claimed, stage-mix explanation, filters (target
  classification/decision/layer/exact hostname validation), cursor "Mehr
  laden", loading skeleton, error/retry preserving old rows, coverage
  `decisionStart`, retention/dropped/scan-truncated/source-unavailable/
  no-data/recording-off notices and honest TLS/QUIC `not_instrumented`
  layer states. Legacy `domains`/`windowDomains`/recording aggregates remain
  separately labelled and are not mixed with decision counts. Adds strict
  client DTO/query service mapping with DE/EN error messages, semantic table
  with caption/`th scope` on desktop and stacked cards at 390 px, complete
  DE/EN strings (`ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.*`,
  `ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DECISIONS.*`), Vitest unit and
  integration coverage, and browser evidence. No rule-jump or central-list
  actions yet (PR3), no backend/config keys changed (reference stays 457).

- **Personal firewall decision breakdown backend (#97, PR1):** adds an
  always-on, bounded, metadata-only `FilterDecisionRecorder`/store under
  `pf:decisions:*` (24 h retention via `domainRecorder.binLifetimeInSeconds`,
  5,000 events / ~2 MiB per device, drop-oldest with visible dropped count,
  fail-open async queue, device-delete purge; untouched by Developer Mode
  deactivation and dashboard view reset) gated by `domainRecordingEnabled`.
  Records per-check `FilterDecisionEvent` schema v1 (ts, device, normalized
  target, layer DNS/ACL/PATTERN/TLS/QUIC, decision, rule/list provenance,
  central scope; no paths/headers/bodies/secrets) from DNS/ACL,
  pattern-blocker and temporary-exception/central-override hooks, sharing
  `DeviceEventRule`/sanitizer and fixing the DNS list target-as-rule-id
  provenance. Adds shared `RuleReferenceResolver` (extracted from #99
  `resolveRule`, adding central/exception/HTTPS-exception resolution) and
  read-only `DecisionQueryService` with window/retention clamp, scan budget,
  honest `mixedTime`/`mixedDevices` partial classification (stage mix
  explanation not partial), cursor pagination and jump descriptors. New
  admin endpoints `GET /api/adminconsole/developer/statistics/firewall/decisions`
  (Developer-Mode gated) and `GET /api/adminconsole/device-recorder/{deviceId}/decisions`
  (admin JWT, no Developer Mode), both `Cache-Control: no-store` and strict
  query validation. Central rule provenance carries exact central rule id +
  scope and the resolver verifies exact id/scope (no masking by same-domain
  other-scope rules); persisted epoch is restored on restart after purge;
  hook/recorder failures are isolated per recorder; #99 uses the extended
  resolver states; malformed device path ids return 400. Legacy aggregate
  counters, `windowDomains` and #99 run-scoped events/storage are unchanged;
  no config keys added (reference stays 457). UI, TLS/QUIC sink rows and
  scope-confirmed rule deep-links follow in PR2/PR3; docs updated in
  `DEVELOPER_MODE.md`/`RUNBOOK.md`.

- **Personal firewall dashboard clear keeps recordings (#109 / PR #111):**
  clearing the device firewall card on the dashboard (`DELETE
  /api/dashboard/domain/recorder/{deviceId}`) now clears only that device's
  dashboard view; recorded bins, full per-domain counters and statistics are
  retained, and new requests after a clear are counted as new in the dashboard
  while admin/export totals keep the full history. The dashboard label is now
  "Nur Anzeige leeren" / "Clear display only". The legacy adminconsole
  `DELETE /api/adminconsole/device-recorder/{deviceId}` shares the same
  view-clear operation and no longer deletes recordings; history purge is
  deferred to an admin-authorized follow-up. Redis bin persistence writes
  value and expiry atomically (`SET ... PXAT`), and failed persistence leaves
  both views unchanged. Adds recorder/controller/data-source regression tests;
  no config-key, authorization or rule changes (reference stays 457).

- **Device probe ingress firewall path (#92 F5):** fixed device-bound helper
  probes bypassing interface-scoped eBlocker rules on the root-helper veth
  `ebtorp0`: firewall generation now emits strict-device-scoped probe-ingress
  NAT rules (eBlocker DNS UDP/TCP 53 -> CoreDNS local port and IPv4 TCP ->
  Tor DNAT; IPv6 strict DNS redirect) plus fail-closed filter rules that
  accept only those redirected local DNS/Tor ports for known strict-device
  source IPs and drop/reject all other `ebtorp0` input/forward traffic (also
  without strict devices). This makes `device_dns` reach eBlocker CoreDNS
  through the real firewall path (genuine answer/REFUSED/timeout instead of
  `send_failed`), keeps `device_tcp` on the device's Tor path in strict
  ACTIVE and blocked in OUTAGE, and never opens a blanket interface bypass.
  Adds IPv4/IPv6 simulator tests for strict/non-strict sources, active/outage
  routing and fail-closed ingress, IPv4 golden config updates, and a root
  iptables/netns helper smoke (`tests/ci/test-tor-probe-ingress.sh`, wired
  into CI) verifying real ebtorp0 DNS/Tor DNAT and outage blocking. No config
  keys/API/UI changes (reference stays 457).

- **Tor probe watchdog ownership guard (#92 follow-up):** fixed the stale
  watchdog race after a SIGKILLed helper: helper commands serialize on a
  0600 `/run/eblocker-tor-probe.lock` (fd closed in the watchdog and probe
  child process tree) and bump a 0600 `/run/eblocker-tor-probe.owner` runtime
  generation on `setup`/`probe`/`teardown`; watchdog cleanup only runs when
  it can acquire the command lock non-blockingly and its probe generation
  still matches, so a stale watchdog exits without killing/deleting a freshly
  started holder/veth/route/state while dead-probe residue (including stale
  out files) is still cleaned when no newer helper owns the runtime. Adds
  root smoke `tests/ci/test-tor-probe-watchdog.sh` (new setup+probe survives
  the 1 s window, new setup without active probe survives, stale residue
  cleanup) and packaging assertions; no config keys/UI/API changes (reference
  stays 457).

- **PR #178 review follow-ups (QA fixes):** reserved loopback port `12347`
  parity across CoreDNS `localzones`, UI local-DNS validator and
  ARCHITECTURE docs (Go/UI tests assert `127.0.0.1:12347` rejected); helper
  watchdog/parent-death cleanup now also kills the holder, removes veth/
  netns/state/pid file and setup PID-file write failure cleans the started
  holder; `TorControlClient` interleaved-event-skip loops are bounded
  (`MAX_SKIPPED_EVENTS=64`, overflow -> `protocol_error`) with raw-protocol
  test; docs corrected to actual `unshare -Un` + uid/gid map holder and
  pidfile/nsenter cleanup semantics; loopback-only unauthenticated Tor
  HTTPTunnelPort 12347 note added to RUNBOOK/DEVELOPER_MODE.

- **VM106 QA fixes (F1–F4):** F1 `TorControlClient` now consumes the trailing
  same-code final status line (`250 OK`/`650 OK`) after `+` data blocks on
  commands and events, validates multiline continuation codes/terminators
  and rejects malformed/truncated replies (`protocol_error`/`eof`); raw
  byte-level control-server tests cover realistic `GETINFO circuit-status`
  (data + `.` + `250 OK`) followed by sequential commands, multiline/data/
  error forms, interleaved events and malformed/truncated cases (fixes
  persistent-connection desync/Recv-Q leftovers, false strict OUTAGE flapping
  and strict-abort `restore_failed`). F2 device probe helper no longer uses
  `ip netns add`/`/run/netns` mount propagation: `setup` starts a long-lived
  `unshare -n` holder (fallback `unshare -Un` with non-root uid/gid map
  `0 65534 1`) and probes/configures via
  `nsenter -t <pid> [-U] -n` with pid file `/run/eblocker-tor-probe.netns`,
  preserving UID/source/destination allowlists, ports 53/443, route/neighbor
  conflict checks, watchdog/trap cleanup and adding startup/teardown stale
  cleanup; works under `icapserver.service` without CAP_SYS_ADMIN and cleans
  stale veth/holder/routes after kill -9/restart; allowlist is written by
  icapd in `prepare()` before Tor interrupt/helper use. F3 `tor_transport`
  now uses Tor's loopback `HTTPTunnelPort 127.0.0.1:12347` (added to
  `torrc.template`; Tor TransPort 12346 only handles NAT original-destination
  connections and resets direct HTTP CONNECT); classifies 2xx `over_tor`,
  refused/non-2xx/timeout `blocked`, reset/EOF/malformed `failed`; tests incl.
  Tor HTTP/1.0 200 response, reset/EOF, 501/502/timeout; reserved loopback
  port and docs updated. F4 `eblocker-coredns` Debian package bumped to
  `0.9-14` (changelog, Makefile source deps incl. `strictrefuse`/`cachestats`,
  RPi expected version and CI version/release-asset fixtures) so APT ships the
  strictrefuse view and windowed `dns_cache_bins`; docs note 0.9-14
  requirement. No new config keys (457), no UI changes.

- **Tor strict mode probes review fixes (PR #177 / #92 slice B):** F1 local
  send/no-route outcomes (`send_failed`/`no_route`), SERVFAIL and unexpected
  DNS replies map to `failed` device rows and never count as valid blocked
  evidence (only observed `blocked/timeout` or `blocked/refused` passes the
  verifier); probes serialized via JVM lock + helper `flock`, cleanup no
  longer deletes the shared netns default route. F2 endpoint IPv4/IPv6
  literals and eBlocker addresses are pre-resolved/snapshotted before
  `SETCONF DisableNetwork=1`; endpoint lookup failure fails closed
  (`failed/endpoint_unresolved`) instead of silently setting
  `ipv6Unsupported` (only genuinely absent IPv6/AAAA marks unsupported). F3
  helper refuses to overwrite pre-existing host route/neighbor
  (`source_route_conflict`/`source_neighbor_conflict`), minimizes the
  temporary `/32`/`/128` route window, removes route/neigh/state before
  returning, uses EXIT/INT/TERM/HUP traps + parent-death/SIGKILL watchdog
  (`/run/eblocker-tor-probe.state`) and startup/teardown stale cleanup. F4
  DNS probe uses connected UDP, validates transaction ID/QR/source/question
  and maps non-A/AAAA/unexpected replies to `unexpected_answer`/`unexpected_response`
  (failed). F5 helper requires real UID root/icapd, source IP from strict
  state file, destination allowlist `/opt/eblocker-icap/network/tor-probe-targets.json`
  (written 0600 by icapd) and fixed DNS/TCP ports 53/443. F6 setup failures
  are retried (not sticky), status-null `TOR_PROBE` fallback reports real
  `torTcpEgressProbe`, tiny-budget `tor_transport` no longer clamps up to
  250 ms, and `iproute2`/`python3`/route-residual semantics are documented.
  Tests cover no_route/EADDRNOTAVAIL/non-A/AAAA/wrong-tid/wrong-question,
  cold-resolution failure, route conflict, allowlist failure, retry/fallback.
  No new config keys (reference stays 457); no UI diff.

- **Tor strict mode probes (PR #173 follow-up / #92 slice B):** local Tor TCP
  egress probe `torTcpEgressProbe` (`method:"tor_transport"`,
  `scope:"tor_path"`, HTTP CONNECT to `ipv4.eblocker.org:443` via
  `127.0.0.1:tor.port`; 2xx `over_tor`, refused/501/502/timeout `blocked`, no
  payload; capability true only when TransPort is configured/wired). New
  packaged root helper `/opt/eblocker-icap/scripts/eblocker-tor-probe`
  (`setup` creates holder netns + veth pair without host IP and
  self-tests; `probe-v4`/`probe-v6` inject packets with the device source IP
  via temporary host route/permanent neighbor and print one-line JSON
  results; `teardown`; strict argument validation, bounded timeouts, cleanup
  on error, no packet capture) invoked lazily through `ScriptRunner`/sudo
  wrapper; `deviceBoundLeakProbe` flips only after setup+self-test success
  (otherwise false + note `device_bound_probe_unavailable` + `unsupported`
  rows `probe_helper_unavailable`). Strict-abort adds device-scope rows
  (`device_dns` UDP/53 to eBlocker for `ipv4.eblocker.org` A /
  `ipv6.eblocker.org` AAAA and `device_tcp` TCP/443 to endpoint literals),
  requires real device IPv4 DNS+TCP evidence and no direct answer (IPv6
  unsupported flagged `ipv6Unsupported:true`), adds result token
  `device_probe_unavailable`, reports `strictAbort.deviceBoundLeakProbe`
  truthfully, tears down the helper on shutdown/abort and still restores Tor
  on helper timeout/crash. Status/`TOR_PROBE` capabilities and notes reflect
  real readiness; `probes_host_scope_only` is dropped once device probes are
  ready. Tests cover TransPort classification, helper invocation/validation/
  timeout/malformed/unavailable, device row mapping, verifier matrix, HTTP
  result/capabilities and packaging/executable/whitelist; no new config keys
  (reference stays 457); UI labels remain slice C.

- **Tor strict mode UI (slice C, #92):** device details now offer a "Strict
  Tor mode" toggle (only for Tor-routed devices or a stored strict flag;
  disabled when the device is not eligible) sending `PUT
  /api/adminconsole/tor/strict/{deviceId}` with strict JSON
  `{enabled:true,confirm:true}` after a Q1 confirmation dialog (IPv6/QUIC
  always blocked, outage blocks all device traffic incl. LAN/admin except
  DNS to eBlocker, remote/admin lockout and recovery, Tor/VPN-off clears
  strict mode, fail-closed) and `{enabled:false}` immediately without a
  dialog; stable 400/403/404/413/401/network error tokens are localized,
  failures roll back the toggle, the card shows enabled/enforced/outage/
  pending state from the Doctor Tor status, and turning Tor or VPN off
  clears the flag locally with a notice. Doctor Tor strict-mode card renders
  the real state badge, active blocks, pending/failed/disabled reasons,
  outage/unknown warnings and timestamps/generation (no stale deferred
  wording); statistics Tor card mirrors the state read-only. `TOR_PROBE`
  UI handles additive slice-B fields/tokens (`strict_mode_not_enabled`,
  `strict_enforcement_not_applied`, `device_probe_unavailable`,
  `restore_unverified`, device-scope rows `device_dns`/`device_tcp`,
  `tor_transport`, `directAnswer`, `strictState`, `strictRestoreVerified`,
  `ipv6Unsupported`, `deviceBoundLeakProbe`, capabilities list, passed
  badge only when passed) and updated strict-abort confirmation text
  covering strict preconditions, global interrupt and strict devices
  blocking during the check; DE/EN parity, Vitest specs and mocked
  Playwright evidence updated.
- **Device analysis UI follow-up for preparing phase, pre-roll and PF exception
  coverage (#99):** the Doctor device-analysis UI now renders `PENDING` runs
  as “Preparing”/“Wird vorbereitet” with an honest countdown from `endsAt`
  (no null-`startedAt` assumptions), an explanatory preparing banner/pending
  summary and timeline placeholders (no false no-measurement/error state while
  preparing), working End/Cancel during preparing, seamless polling
  `PENDING→RUNNING` transition, and an honest ended-before-running empty
  result. Pre-roll metadata is shown truthfully: stale
  `preRollSupported:false`/“sync_start_no_preparing_phase”/“Vorlauf nicht
  verfügbar” texts are removed; descriptor/summary/run-result show
  `preRollSeconds`/`preRollMaxEvents` and `preRollEventCount`/`preRollDropped`
  with wording that the ring only covers events captured during the short
  preparing phase (not a guaranteed pre-start capture) and retroactive markers
  reach back only over captured events. The exception dialog lists covered
  layers from `exceptionLayers` (`dns`, `pattern`, `https`, `pf`), shows exact
  target/device, ~10 s Squid ACL/DNS TTL lag and non-overridden protected-layer
  caveats, and shows a deferred-layer warning only when
  `exceptionDeferredLayers` is non-empty (`[]` = no warning). DE/EN locales,
  Vitest specs (preparing lifecycle, pre-roll counts/stale removal, exception
  coverage) and mocked Playwright evidence updated; no backend changes.
- **Tor strict mode round-2 review fixes (PR #173 / #92):** resolver
  invariant now uses the effective resolver (assigned per-device override ??
  global default resolver) consistently in normalization, verification,
  applied signature and live enforcement, so global default resolver `tor`
  without an override enforces normally without a pending/re-apply loop;
  resolver normalization/validation runs before the IPv4/IPv6 firewall apply
  so resolver failures do not regenerate firewall rules on retry. Added an
  ACTIVE-only IPv4 DHCP client exception before the strict MAC DROP (UDP
  source port 68 → destination port 67 from 0.0.0.0 to 255.255.255.255,
  subnet broadcast, eBlocker or gateway; OUTAGE keeps drop-all) with golden
  rules/simulator tests; `Rule`/`Simulator` gained minimal source-port
  matching. Removed a vacuous verifier test assertion (now asserts SETCONF
  and restore). Documented MAC-randomization/new-device identity and the
  CoreDNS unlisted-client/firewall-primary reload-lag residual plus DHCP
  tradeoff in RUNBOOK/DEVELOPER_MODE; contract/design/REPORT updated. No new
  config keys (reference stays 457).
- **Tor strict mode security review fixes (PR #173 / #92):** fail-closed
  identity model tightened: IPv6 DNS-to-eBlocker mangle exceptions are
  IP-keyed to the device's known IPv6 addresses (same set as
  `StrictTorBlockedIps`/resolver mapping); MAC rules remain only for
  destination-restricted ICMPv6 ND/RS/NA (link-local, `ff02::/16`,
  eBlocker) and the MAC DROP. IPv4 adds strict-device `-m mac --mac-source`
  DROP rules in `TOR-STRICT` (all states, incl. LAN/admin; no MAC DNS) so
  secondary/spoofed IPv4 cannot escape Tor routing, while known IPv4 rules
  remain for slice-B probes. `TorStrictModeService` enforces and verifies
  the device resolver `tor` invariant before recording applied (live
  `isEnforcedFor` also requires it; mismatch keeps `enforcement_pending`),
  reconciles on device IP changes, cleans stale blocked DNS/state-file
  artifacts on boot/failed-disable restart, and fails apply rather than
  silently skipping null firewall/DNS/Squid/state-file layers; snapshot
  excludes gateway/eBlocker IPs like MACs. Squid reload outcome is tracked
  (`UNKNOWN/SUCCESS/FAILED`) and strict apply forces a verified synchronous
  reload when ACL changed or last reload unknown/failed. `TOR_PROBE`
  strict-abort now resolves the target device and no-ops without touching
  Tor unless strict is enabled, enforced and global state `ACTIVE`
  (`strict_mode_not_enabled` / `strict_enforcement_not_applied`), cannot
  pass if enforcement is lost during/after the probe, and
  `strictRestoreVerified` checks applied ACTIVE + enforced state (not only
  health state); legacy service-less verifier unit wiring unchanged.
  Minimal DE/EN i18n keys/mappings added so the existing Doctor Tor card
  shows the new strict mode reason/note/probe tokens honestly (no redesign;
  full slice-C UI remains separate). New tests: IPv4/IPv6 golden firewall
  rules (IP-keyed DNS, MAC drops, ND destination scope), unlisted IPv6
  firewall simulation, restore resolver normalization/pending, device IP
  change reconcile, stale artifact cleanup after failed disable/restart,
  null-layer failure, Squid failed-async-reload forced reload, strict-abort
  no-op/precondition/applied-state matrix, endpoint 413, UI i18n mapping
  spec. No new config keys (reference stays 457).
- **Tor strict mode enforcement (#92 remainder, slice A):** per-device opt-in
  fail-closed strict Tor mode (`Device.torStrictMode`, default false, Redis
  persistence, v7/legacy backup and redaction allowlist, generic device PUT
  preserves value; cleared by `AnonymousService.disableTor`/`enableVpn`,
  provider assignment and Tor/VPN switches; device disable keeps flag
  inactive). New confirm-gated admin endpoint
  `PUT /api/adminconsole/tor/strict/{deviceId}` (strict JSON
  `{enabled,confirm}`; stable 400 tokens `confirmationRequired`/`notRouted`/
  `deviceDisabled`, 404 unknown device, content-free AUDIT; enable
  normalises resolver to `tor`). `TorStrictModeService` health state machine
  (`UNKNOWN` boot fail-closed, first failure → `OUTAGE`, recovery after
  `tor.strict.recovery.stable-polls` healthy polls, `tor.strict.poll.seconds`
  poll, event triggers, explicit evaluate) applies mangle `TOR-STRICT` chain
  first in IPv4/IPv6 `PREROUTING` (ACTIVE drops UDP/443 only; OUTAGE/UNKNOWN
  allows DNS to eBlocker then drops all incl. LAN/admin; IPv6 always blocks
  except DNS to eBlocker and ICMPv6 ND/RS/NA), synchronous DNS blocked
  `REFUSED` view (`DnsServerConfig.strictTorBlockedIps`, CoreDNS
  `strictrefuse` keeping hosts/local zones), Squid ACL sync/reload, atomic
  `0644` Go state file `/opt/eblocker-icap/network/tor-strict.state`, then
  enforced/generation; failures retain safe rules + bounded retry and
  content-free AUDIT. QUIC proxy rejects strict client IPs at handshake and
  TLS forwarder rejects strict device headers via state file (firewall
  primary, ~1 s mtime cache, missing/invalid warn only), Java TLS-forwarder
  excludes strict devices. Status `strictMode` fills real
  supported/available/enabled/enforced/failClosed/state/reason/outageSince/
  lastTransitionAt/appliedAt/generation/blocks, `plannedBlocks=[]`,
  `capabilities.strictModeEnforcement=true`; `TOR_PROBE strict-abort` takes
  `strictModeEnforced` from the real service and adds additive
  `strictState`/`strictRestoreVerified`/`deviceBoundLeakProbe:false` plus
  `restore_unverified` when strict recovery cannot be confirmed within the
  bounded ≤10 s restore wait; `deviceBoundLeakProbe`/`torTcpEgressProbe`
  remain false. Device delete/reset and backup restore reconcile the strict
  set; Redis `tor:strict:state` is informational only. New config keys
  `tor.strict.poll.seconds=2` and `tor.strict.recovery.stable-polls=3`
  (reference now 457 keys). Full strict-mode device toggle/redesigned UI remains slice C; minimal DE/EN token-compat i18n was added in the review-fix commit.
- **Device analysis pre-roll review follow-ups (#99, PR #172 review):**
  `endRun` now accepts a `PENDING`/preparing `DEVICE_ANALYSIS` run
  (`POST /runs/{id}/end` → `COMPLETED` with honest empty/truncated result:
  `startedAt:null`, `eventCount:0`, `preRollEventCount:0`, honest
  `preRollDropped`; pre-roll capture released, preparing handoff cleared,
  runner `onEnd` invoked, audit `END`; late async preparation completion is a
  no-op; `cancelRun` remains `CANCELLED`). Wording/docs/contract corrected to
  state honestly that preparing is the short async capture-arming handoff
  (typically milliseconds in production; deterministic tests can hold it), the
  2 min/500-event ring is a bounded retention window over events actually
  captured while `PENDING` (not a guaranteed 2-minute pre-start capture), and
  retroactive markers reach back up to `preRollSeconds` only over captured
  events. `analysis.run.preRollSeconds <= 0` now uses the 120 s default
  (consistent with other clamps; config reference stays 455 keys) instead of
  producing a 1 s preparing timeout with `preRollSupported:true`. Tests:
  service/HTTP end-during-PENDING and cancel-during-PENDING with late
  preparation, preRollSeconds=0 clamp assertions.

- **Device analysis PF exception closure (#99):** the temporary exception
  contract now declares the PF (Personal Firewall) layer as covered:
  `DEVICE_ANALYSIS` descriptor `exceptionLayers` is
  `["dns","pattern","https","pf"]` and `exceptionDeferredLayers` is `[]`; no
  runtime/firewall change is needed because eBlocker PF domain blocking and
  recording is served by the already-covered `DomainBlockingService.isBlocked`
  (CoreDNS `domainfilter`, Squid external ACL helper, access-denied handler)
  and `TemporaryExceptionProcessor` (pattern, SSL-bumped HTTPS and
  QUIC-via-ICAP), with PF recording showing allowed during the exception.
  Exact normalized target on the run's device only (no subdomains/CNAME
  expansion/IP allowlist); no kernel per-domain packet rule, firewall
  rules/ipsets, lists, profiles or whitelists change. Documented caveats:
  Squid external ACL helper cache (`ttl=10 negative_ttl=10`) and blocked DNS
  TTL 10 s can add up to ~10 s activation/expiry latency; malware
  URL/pattern, BPJM, parental-control access restrictions, HTTPS Shield
  content/download protection, provider QUIC block, Tor/private routing and
  strict Tor outage rules (#92) are not overridden. Added regression tests
  for real `DomainBlockingService`/domain filter, Squid ACL `RequestHandler`
  (DNS/HTTP/SNI), access-denied path/access restrictions, pattern/HTTP/HTTPS/
  QUIC-via-ICAP `TemporaryExceptionProcessor` + PF recording, malware/BPJM/
  HTTPS-Shield negative paths, processor ordering, and descriptor HTTP/
  contract fields; existing exception/banner/expiry response fields and
  config/Redis key counts (455) unchanged; no UI diff.

- **Device analysis preparing phase and 2 min / 500-event pre-roll buffer
  (#99, P4.1 gap):** `DEVICE_ANALYSIS` now starts two-phase when its runner
  supports preparation (production `DeviceAnalysisService`): the run is
  created `PENDING` with additive `createdAt` and `startedAt:null`, device
  capture/pre-roll is armed, and the run transitions to `RUNNING` (setting
  `startedAt`) only when async capture preparation completes via
  `PreparableDiagnosticToolRunner.PreparationControl.complete()`. Requested
  durations (`300|600|900|1800` s) and 409 conflict semantics are unchanged;
  preparing counts against the requested duration (`endsAt = createdAt +
  duration`, total active time ≤30 min) and is bounded by
  `min(duration, analysis.run.preRollSeconds)`, failing the run with
  `error.timeout` on expiry or the supplied error key on preparation
  failure. While `PENDING`, hooks/local sinks for the device (and markers
  added during preparing) append metadata-only candidates into a bounded
  in-memory per-device pre-roll ring (`analysis.run.preRollSeconds` default
  120 s; values <=0 use default 120; `analysis.run.preRollMaxEvents` default
  500, event byte cap; oldest evicted, time-window/oversize/sink drops counted
  honestly in `preRollDropped`, never persisted before merge). The preparing
  phase is the short async capture-arming handoff (typically milliseconds in
  production; tests can hold it); the ring is a bounded retention window over
  actually captured events, not a guaranteed 2-minute pre-start capture. On `PENDING → RUNNING`
  retained candidates merge into the run event sequence with monotonic
  `seq`/`runId` and preserved timestamps (`ts < startedAt` allowed inside
  the pre-roll window), then obey the normal 5,000-event/2 MiB ring and
  async Redis persistence caps; schema v1/no-content allowlist unchanged.
  Timeline/summary/comparison/export include merged pre-roll events;
  retroactive markers inside `startedAt - preRollSeconds` align with them
  (comparison windows use the pre-roll floor) while outside markers still
  return 400 `invalidMarker`. Descriptor/summary/result expose
  `preRollSupported:true`, `preRollReason:null`; summary/result add
  `preRollEventCount`/`preRollDropped` (summary/result also expose seconds/
  max) and progress reports buffered candidates while preparing. Pre-roll
  state is discarded on cancel, fail, timeout, delete, Developer Mode
  deactivation and restart recovery (`INTERRUPTED`) without persisting
  candidates for runs that never reached `RUNNING`. No new config keys
  (reference stays 455; pre-roll comments updated) or Redis keys. Tests:
  recorder ring/cap/2-min window/per-device isolation/cleanup, service-level
  PENDING→RUNNING merge with pre-roll events and markers, timeouts/failures/
  cancel/delete/deactivation/restart, marker alignment in timeline/summary/
  comparison, HTTP PENDING pre-roll flow, descriptor/summary/result fields.


- **Windowed DNS cache statistics UI (#96):** the Developer-Mode Statistics
  hub DNS subtab now renders the additive `cache.windowCounters` model:
  window and comparison hits/misses/lookups/hit rate with deltas only when
  both windows have measured data, hit rates only with a known denominator
  (`missing`/`no_denominator` otherwise), bin resolution/flush/retention
  metadata (1-minute bins, 5 s flush, 24 h retention), coverage/bin-range
  details, and explicit markers for `boundary_partial`, `coverage_partial`,
  `retention_truncated`, empty `no_data`, `source_unavailable` and the
  legacy/old-CoreDNS fallback (`no_time_bins`/`no_time_dimension`). The
  legacy cumulative cache snapshot and since-boot items stay visible and
  are relabelled when windowed values are present; the previous
  unconditional no-time-dimension wording is replaced by the honest
  old-CoreDNS fallback note. Adds DE/EN i18n keys (parity), reason/source
  labels (`no_time_bins`, `boundary_partial`, `coverage_partial`,
  `retention_truncated`, `dns.cache.window`), Vitest coverage for all
  cache-window states, and Playwright mocked DNS evidence (EN 1280, DE 390).
- **Windowed DNS cache hits/misses and hit rate (#96):** CoreDNS
  `cachestats` now accumulates unpublished hit/miss deltas per UTC minute
  bin in memory and flushes them every 5 s to the additive Redis hash
  `dns_cache_bins` (`<binStartEpochMillis>:hits`/`:misses`; bins retained for
  at least 24 h + one bin, once-per-minute trim, 26 h TTL refreshed on
  writes; bounded pending map; legacy `dns_cache_stats` flush/reset/restart
  semantics unchanged, and confirmed cache flushes keep already published
  history bins while discarding only unpublished deltas — ≤5 s loss on
  crash/restart/Redis error is exposed via `flushIntervalSeconds:5` and a
  `coverageNote`). The statistics hub reads `dns_cache_bins` in
  `JedisDnsDataSource` with bounded HSCAN/defensive parsing and fail-open
  error handling, and fills the additive `cache.windowCounters` contract
  when bins exist: `windowScoped:true`, window + comparison `hits`/`misses`/
  `totalLookups`/`hitRate` clipped to `[from,to]`/compare bounds (1-minute
  bin overlap, edge-crossing bins flagged `boundaryBins`/`boundaryPartial`),
  hit rate only with denominator > 0 (`missing`/`no_denominator` otherwise),
  comparison objects for totals/hits/misses/hit rate following existing
  delta/deltaPercent rules, and explicit markers for coverage
  (`firstBin`/`lastBin`/`coveredFrom`/`coveredTo`/`coveragePartial`),
  retention (`retentionSeconds:86400`/`retentionTruncated`), empty windows
  (`missing/no_data`, `insufficientData/no_data`), Redis read failure
  (`missing/source_unavailable`, `windowScoped:false`) and legacy/old
  CoreDNS fallback (`windowScoped:false`, `no_time_dimension` plus
  `binsStatus:"missing"`/`binsReason:"no_time_bins"`, comparison
  `insufficientData/not_window_scoped`). Legacy cache snapshot fields and
  `sinceBoot` restarts/flushes/lastRestart/lastFlush stay byte-compatible;
  no new config keys (reference stays 455); the DNS subtab UI rendering is
  covered by the UI follow-up entry above. Tests: Go
  cachestats bin accumulation/flush/reset/restart/retention/bounds/clock/
  Redis-error/concurrency tests + `go vet`/`go test`; Java
  `JedisDnsDataSource`/`DnsStatisticsService`/hub window clipping/comparison/
  hit-rate/legacy/error tests and HTTP JSON contract test; docs
  (`DEVELOPER_MODE`, `RUNBOOK`, CoreDNS plugin README) updated; ten
  pre-existing diagnostics run tests move their fixed 2027-01-01 fixture
  clock to 2030-01-01 (test-only) so their 1 h Redis TTL no longer expires
  against wall-clock time in CI.
- **QUIC event decision accuracy fix (#99, F-Q1, VM106 live QA):**
  `eblocker-quic-proxy` no longer labels every ICAP REQMOD prepared/modified
  response as `blocked`. A normal allowed HTTP/3 GET fulfilled by
  `UpstreamTlsForwarderProcessor` (ICAP prepared 200 origin response in
  default config `tls.forwarder.enabled=true`) now emits `QUIC` decision
  `allowed`, while genuine eBlocker block/redirect/no-content substitutes
  (307 to `about:blank`, 303 block/redirect without Content-Type, 204
  no-content with `Access-Control-Allow-Origin: *`, empty blocked
  iframe/stylesheet substitutes, and the eBlocker one-pixel block SVG) still
  emit `blocked`; ICAP 204 streaming fallback stays `allowed` and ICAP/upstream
  failures stay `error`. Classification is instrumentation-only (client
  response bytes/headers/status unchanged), inspects status/headers/body only
  in memory and never copies paths/headers/body/certs into events or logs;
  allowlist unchanged, no new config keys (reference stays 455), no Java/UI
  changes. Tests: classifier unit table plus fake-ICAP e2e prepared-200 allow
  vs prepared-200 block vs 204 stream with exactly one QUIC event per request
  and no content leaks; Go suite + `-race` clean.
- **Device analysis UI source labels (VM106 QA F-UI1, #99):** map the P4.2
  event-sink sources `tls-forwarder` and `quic-proxy` to localized source
  labels (`TLS_FORWARDER`: "TLS forwarder"/"TLS-Forwarder",
  `QUIC_PROXY`: "QUIC proxy"/"QUIC-Proxy") in the Device Analysis timeline
  instead of falling back to "unknown (…)". All real backend event sources
  (`request-handler`, `pattern`, `icap`, `tor-probe`, `run-api`,
  `tls-forwarder`, `quic-proxy`) are mapped with the localized unknown
  fallback kept for genuinely unknown sources; backend source-literal scan
  and rendering tests added; DE/EN parity 5739/5739.
- **Device analysis P4.2 instrumentation (#99, local TLS/QUIC event sinks):**
  `eblocker-tls-forwarder` and `eblocker-quic-proxy` now emit metadata-only
  `TLS_HANDSHAKE` and `QUIC` events for active `DEVICE_ANALYSIS` runs to
  icapserver over a local icapserver-owned Unix domain stream socket
  (`analysis.eventSink.socketPath`, default
  `/run/eblocker-icap/device-events.sock`, mode 0600 `icapd:icapd`, no TCP
  port/HTTP route/token; strict trust-boundary validation of version/source/
  stage/transport/decision/host/timestamps/size/rate with unknown or
  content-like fields rejected and payload data never logged). TLS-forwarder
  emits `TLS_HANDSHAKE` (`ok|failed|timeout|blocked`, host-only SNI,
  port/transport/latencyMs, `source:"tls-forwarder"`) for upstream uTLS
  handshake attempts, attributed via the local `X-eBlocker-Device-Id` header
  set by `UpstreamTlsForwarderProcessor` and scrubbed before upstream
  requests (client-spoofed header rejected); QUIC-proxy emits `QUIC`
  (`allowed|blocked|error|unsupported`, host-only SNI, port 443,
  transport `quic`, latencyMs) for HTTP/3 policy outcomes and inner
  `TLS_HANDSHAKE` (`ok|failed|blocked`) for QUIC TLS handshake results
  (`source:"quic-proxy"`), with client IP resolved to the device at ingest
  and never persisted/logged/audited/Redis. Both sinks use a bounded
  non-blocking 256-event queue with visible drop/failure counters and short
  timeouts (fail-open in proxy hot paths), batch up to 16 events per
  device/client, report sender-dropped counts, and stay inert without
  capture via an atomic 0600 active-run registration file
  (`analysis.eventSink.statePath`, default
  `/run/eblocker-icap/device-analysis-active.json`, device ids only,
  refreshed every 2 s/removed on run end/cancel/expire/remove/clear/Developer
  Mode deactivation/shutdown) plus content-free heartbeats. Icapserver
  validates/re-ingests only for the active run's device via a bounded queue
  (1024) into the existing single-worker recorder; ingest/sender drops are
  accounted in run `dropped` (progress/summary/SYSTEM marker), preserving
  seq ordering/final snapshots/markers. Availability semantics: `measured`
  with real events, `no_data` while the stage source heartbeat is fresh
  (tls-forwarder for `TLS_HANDSHAKE`, quic-proxy for `QUIC`),
  `not_instrumented` when that source is not registered (service down/not
  started);
  `TLS_HANDSHAKE`/`QUIC` timeline groups now include `connections` entries
  with `stage`/`decision`, summary counts/sources reflect conditional
  availability, and comparison exposes measured `tls`/`quic` metrics when
  instrumented or present (still missing/not_instrumented otherwise).
  `DNS_CNAME` remains honestly `not_instrumented` (per-query CNAME/resolver
  attribution is not observable in icapserver's resolver path without
  packet capture; no resolver values fabricated); no content fields, URL
  paths/queries, headers, cookies, bodies, payloads, keys/certificates or
  stored client IPs; event schema v1 unchanged. Two new configuration keys
  (config reference **455 keys**), no new Redis keys/ports; tests in both Go
  modules (metadata-only, sanitization/no-content, gating/inert, heartbeat,
  overflow/non-blocking, absent sink, shutdown, device/client attribution,
  e2e QUIC/TLS events) and icapserver (strict validator, real Unix-socket
  e2e ingest, gating, drop accounting, lifecycle, availability/timeline/
  summary/comparison, device-header scrub); docs (`DEVELOPER_MODE`,
  `RUNBOOK`, evidence contract) updated. Remaining deferrals: `DNS_CNAME`/
  per-query resolver attribution, Vue Device Analysis UI, opt-in report export.
- **P4.2 review round 1 fixes (PR #167):** F1 provision the default runtime
  directory in production using systemd `RuntimeDirectory=eblocker-icap` +
  `RuntimeDirectoryMode=0700` on `icapserver.service` (packaging test asserts
  unit + default config paths), and surface sink startup failures via a
  `startupFailures` counter plus warning log instead of a silent disable;
  F2 never chmod existing/shared parent directories (only a leaf directory
  created by the sink gets 0700; socket/state files stay 0600; tests cover
  shared 0755 parent vs created dedicated dir and startup failure); F3
  deduplicate rejected QUIC handshake `TLS_HANDSHAKE` events so each
  handshake outcome emits exactly one event (ClientHello rejection marker
  consumed by the ConnContext close path; e2e tests for rejected/allowed/
  failed paths); F4 track sink registration per service/stage (`TLS_HANDSHAKE`
  requires tls-forwarder heartbeat, `QUIC` requires quic-proxy; quic-proxy
  inner TLS events still measured when present) with updated tests/docs; F5
  null-recorder events fallback uses registered sink heartbeats; F6 remove
  unused `fallback` QUIC decision from allowlists/docs; F7 pre-existing
  tls-forwarder `-race` test note unchanged. Config reference stays 455 keys.
- **Tor status `exitNodes.actual.reason` for non-routed/disabled devices (QA DEFECT-01, #92):** `TorStatusService` now keeps the intended actual-exit reason for devices that are not Tor-routed/disabled (`tor_disabled`, `not_routed`, `device_disabled`) and for routed devices with an unreachable control connection (`control_unavailable`); previously the reason was written onto `response.exitNodes.actual` and then overwritten by the fresh empty `ActualExit` object, producing `actual:{}` in the API. Configured exit-country intent (`configuredCountries`/`configuredSource` from the Tor controller) is still shown for non-Tor devices, no actual circuit/relay/country is fabricated, mismatch stays `null`, and existing state warnings (`tor_disabled`, `device_not_routed_through_tor`, `device_disabled`) remain unchanged. No new label/error keys (existing UI DE/EN `EXIT_REASON` keys cover these reasons), no UI/config changes (config reference stays 453 keys); unit and HTTP regression tests added for routed/unavailable/non-routed/disabled devices.
- **Tor-Doktor UI (#92, PR follow-up):** the Doctor's `Tor` view is now a real
  per-device read model view instead of a placeholder: device selector/context
  inherited from URL/statistics, `GET /api/adminconsole/doctor/tor/status?deviceId=…`
  with manual refresh, refresh-on-focus after the server cache TTL, stale-data
  clearing on device switch and no default polling; honest device states
  (routed/`tor_disabled`/`not_routed`/`device_disabled` never shown as a
  misleading 0 %), bootstrap tag/percentage + circuit-established, configured
  exit countries vs actual exit relay/country with mismatch/unknown warnings
  and a link to the Tor page, last probe latency or "not measured yet", newest
  disturbance/reconnect failure or "no disturbance since …", per-device DNS
  path chain with resolver/strict flags and mismatch warnings, strict-mode
  status with honest `strict_mode_not_enforced` labelling, capabilities and
  notes (TLS/QUIC bypass, IPv6, host-scope probes). `TOR_PROBE` is rendered as
  a real Doctor tool (available, abort supported, dynamic `mode`/`confirm`
  param fields): path check (`path`) and confirmation-gated strict-mode abort
  check (`strict-abort`, required risk checkbox in the start dialog explaining
  the global Tor interrupt, 30 s bound, automatic restore and that saved Tor
  settings are never edited), structured result view for IPv4/IPv6 rows
  (`over_tor`/`direct`/`blocked`/`unsupported`/`failed`), global
  `interruptScope`, restore verified/failed states with abort-guard notice,
  `strict_mode_not_enforced` banner, TLS/QUIC bypass note, device context,
  TOR stage summary and Tor-view deep link — no generic JSON or raw tokens;
  409 `conflictActiveTorProbe` maps to its reason/active run. The statistics
  VPN/Tor subtab gains a live read-only Tor status card fed by the F4 endpoint
  (device-filter select/unsupported/gated/loading/error/403/401 states,
  refresh, Tor-Doktor and Tor-page links) plus a Tor-Doktor link from the
  panel. DE/EN parity (5137 → 5472 keys each), accessible sections/progressbar,
  tables with responsive columns, reduced-motion rules, Vitest specs (4 new
  files) and Playwright EN 1280/DE 390 evidence; frontend-only, no backend
  changes or new runtime dependencies.
- **Temporary device analysis UI (#99, P4):** Doctor `DEVICE_ANALYSIS` tool card
  is now real (availability from `/tools`, device required, durations
  5/10/15/30 min default 10, descriptor privacy/not-recorded/visibility/
  retention notes, honest `preRollSupported:false` note; placeholder handling
  remains generic only). New device-analysis workspace opened from the tool
  card, active/recent run cards or deep link (`/doctor?view=device-analysis&
  runId=…`) with F1 `device-analysis` context in URL + sessionStorage:
  prominent "Mark playback start"/"Wiedergabestart markieren" marker button,
  adjustable timeline focus window (default −30 s … +90 s), grouped
  "Vorgänge" timeline with CNAME/answer/connection correlation, read-time
  rule/list resolution (honest indexed/disabled/removed/not-loaded states,
  removed list shows ids + "Liste nicht mehr vorhanden", filter-list link
  when resolvable), markers add (now/retroactive)/rename/remove/reference
  with first-marker reference and context sync, explicit missing-measurement
  rows (`not_instrumented`, `device_not_routed`, `no_data`, `dropped`),
  summary with per-stage counts, dropped count, first issue/error/block after
  reference marker and `noMeasurement` empty state, bounded single-target
  temporary exception dialog (1/5/10/15 min default 5, capped at 30 min and
  run `endsAt`, privacy/no-persistent-change wording), active exception
  banner with countdown/end/expiry refresh and clear 409 second-exception
  messages, descriptive before/after comparison panel (decisions, DNS
  answers, IPv4/IPv6, TCP, TLS/QUIC missing, aborts, latency; deltas,
  insufficient-data and missing labels, before/during windows, split/before
  controls, refresh on exception/marker changes), bounded authenticated
  Bearer blob JSON download (no raw API anchors), delete analysis action with
  confirmation and 400 invalidTool/409/404 handling, active events polling
  without overlapping requests, statistics overview/devices/firewall
  "Geräteanalyse"/"Device analysis" entries with device+context+`returnTo`,
  DE/EN parity (5737 keys each) with extended non-vacuous backend
  labelKey/descriptor/error key scans, accessible dialogs (focus trap/
  restore), aria-live state announcements (countdowns aria-hidden), responsive
  layout/CSS; Vitest + mocked-API Playwright evidence (EN 1280, DE 390).
- **Temporary device analysis backend (#99, P4):** `DEVICE_ANALYSIS` is now
  a real run on the F3 lifecycle (descriptor available, Developer Mode,
  device required, durations 5/10/15/30 min default 10 max 30, one per
  device/max concurrency 409, start-confirmation metadata); capture flows
  through existing P0.5 recorder hooks for that device only with `EXCEPTION`
  now instrumented by the run API, `TOR` measured when P3 Tor-Doktor summary
  events exist and otherwise honestly missing
  (`device_not_routed`/`not_instrumented`), `DNS_CNAME`/`TLS_HANDSHAKE`/
  `QUIC` honestly missing, pre-roll
  buffer documented as not implementable with synchronous start
  (`preRollSupported:false`); grouped "Vorgänge" timeline/summary with
  read-time list/rule resolution and removed markers, marker
  rename/remove/reference (content-free), bounded single-target temporary
  exception (1/5/10/15/30 min, default 5, clamped to run end, lazy +
  scheduler + lifecycle expiry, DNS/pattern/HTTPS override before normal
  decision covering DNS/pattern/PF/HTTPS via the existing hooks, no
  persistence), before/after comparison with
  insufficient-data/missing markers, bounded authenticated JSON download,
  manual `DELETE /runs/{id}`, no-content/allowlist tests, docs/contract
  updates; no new config/Redis keys (P4 adds none; reference was 453 including merged P3 Tor keys; P4.2 above adds two keys, now 455). Review round 1
  fixes: honest read-time rule resolution against real `FilterManager`
  (indexed ADS/TRACKER_BLOCKER/MALWARE lists are not falsely reported
  removed; disabled/deleted-rule/removed-list states distinguished), manual
  `DELETE /runs/{id}` restricted to `DEVICE_ANALYSIS` (other active tools
  rejected with `400 invalidTool` and left running; active device analysis
  cancels/cleans up before removal), comparison marker windows clamped to
  run start/end/now and rule-resolution cache keyed without seq. Also fixed
  a race in `DeviceEventRecorder` persistence queue accounting: the worker
  now polls under the queue lock and enqueue wakes it, so final snapshots
  cannot be left queued while `flush()` observes zero pending tasks
  (CI flake in `finalSnapshotQueueDropIsVisibleInRunProgressAndEventsResponse`).
- **Tor-Doktor backend P3 review round 2 fixes (PR #163):** abort-guard recovery is now ownership-aware (`GuardEntry.ownerInstanceId` + active-run tracking): the periodic `TorAbortGuardRecovery` skips guards owned by an active strict-abort run of the current process (`SKIPPED_ACTIVE`; never restores/clears/audits mid-probe) and recovers only stale guards from previous process instances or inactive/expired runs; `TorStrictAbortVerifier` releases the active-run marker after restore. Recovery restarts on Developer Mode reactivation (`DeveloperModeService.addActivationListener`) and `TorDisturbanceMonitor.shutdown()` is wired into production `BackgroundServices.shutdown()`. Malformed guard entries are no longer TTL-refreshed forever: retried at most 3 times, then discarded with best-effort default reset and content-free audit `event=tor_abort_guard_malformed_removed`. `TorControlClient` enforces the remaining monotonic deadline per connect/auth/read/retry stage (not per command), restore uses its own bounded 15 s restore deadline (documented precisely: probe budget + restore budget, restore before strict-slot release), and duplicate/misplaced Javadoc fixed. Tests added/updated for active-probe recovery exclusion, deactivation→reactivation recovery, malformed-guard bound, ownership/store recovery and stage deadlines; config reference unchanged at 453 keys.
- **Tor-Doktor backend P3 review round 1 fixes (PR #163):** parse real Tor v3 `ns/id` router-status `r` lines (IPv4 token after digest/date/time, validated as IP literal; whitespace-tolerant) and real `circuit-status` `BUILD_FLAGS=`/`PURPOSE=`/`TIME_CREATED=` tokens so exit relay IP/country/mismatch works against real Tor; add realistic-format regression tests. Strict-mode abort restore is now attempted after every SETCONF attempt, including SETCONF-OK-but-GETCONF-verification-failure and reply-lost-but-applied, with `restored`/`restoreVerified` true only after GETCONF matches the previous runtime value and the Redis guard cleared only after verified restore; failed/ambiguous restores keep the guard and a periodic bounded-backoff recovery loop (`TorAbortGuardRecovery`, guard TTL 24 h refreshed while retrying, stops on shutdown/Developer Mode deactivation, content-free AUDIT line on recovery) replaces the one-shot startup attempt. Tor DNS path now uses only the effective per-device resolver (explicit non-Tor override no longer labelled Tor when the default resolver is `tor`); dead EblockerDnsServer helpers removed. `TorControlClient` reads lines via a bounded byte reader (over-long lines rejected while reading, 4 MiB data-reply cap), tightens `getInfoValue` key=value matching, and supports a non-extendable monotonic deadline (`withDeadlineNanos`) that caps connect/read/retry budgets; TOR_PROBE enforces a hard deadline across probe/restore, clamps DNS/TCP probe timeouts to the remaining budget, restores before releasing the strict slot, and includes `device{id,usesTor,state}` context/`device_not_using_tor` plus `strictAbort.interruptScope:"global"`/`strict_abort_interrupts_tor_globally` note. Tests added for all review probes; config reference unchanged at 453 keys.
- **Doctor active tools UI review fixes (#98, PR #162):** fixed "To manual
  recording" navigating to the real `manualrecording` state; result links
  (`status`/`preview`/recording `status`/`result`) and report download now use
  the authenticated API/file-download path instead of raw API anchors or
  `window.location.href` (with bounded inline output and translated 401/
  unavailable errors); the active-run poller retries with bounded backoff
  and re-arms after initial/visibility failures (errors surfaced outside the
  Recordings view with retry); run origin URLs are sanitised to the backend
  query allowlist (including nested `returnTo`) while the UI back button
  restores the full prior URL; report job states are localized.
- **Doctor active tools UI (#98):** the Doctor now has a device/range
  context header (inherited from analysis context/URL) and views
  `Diagnose`, `Werkzeuge` (registry cards from `/tools` with gating,
  capabilities, param forms and honest disabled placeholders for
  `TOR_PROBE` #92 and `DEVICE_ANALYSIS` #99), `Aufzeichnungen` (active and
  recent runs with countdown, progress, state badges, end/cancel/stop-all,
  retention/expiry, result banners for aborted/truncated/limit/external/
  superseded/expired/placeholder states and bounded output/report/recording
  results) and `Tor` (placeholder note, no dead actions). Start actions use
  a confirmation dialog with tool/device/range/privacy+retention note and
  handle 403 developer-inactive/409 conflicts with `activeRunId`; active
  runs are polled every 2 s only while active runs exist (paused when the
  tab is hidden) with a compact "Aufzeichnung läuft · endet …" indicator on
  the Doctor header and statistics pages. Statistics panels (overview KPIs,
  device rows, DNS, firewall, HTTPS, VPN/Tor, system) and existing
  recording/diagnostics pages link via "Im Doktor öffnen" with context and
  validated `returnTo`; the Doctor restores the exact prior statistics URL
  ("Zurück zu …"), falls back to statistics/dashboard, and records `RETURN`
  for run origins. Existing manual recording, PF recording, SSL recording,
  diagnostics report and diagnosis flows stay unchanged; new DE/EN strings
  with parity; frontend-only, no new runtime dependencies.
- **Tor-Doktor backend P3 (#92):** additive backend increment on top of P0/P0.5/P1/P1.5/P2 with no Tor routing changes and no changes to saved Tor settings. Adds `TorControlClient` on the existing control port/cookie authentication with control-spec framing (multi-line `250-`/`250+`/`250 `, data replies, asynchronous `650` events), serialised shared request connection, timeouts/reconnect and a persistent `SETEVENTS STATUS_CLIENT NOTICE WARN ERR` connection; typed commands `GETINFO status/bootstrap-phase`, `status/circuit-established`, `circuit-status`, `stream-status`, `traffic/read`, `traffic/written`, `GETCONF ExitNodes StrictNodes`, `ns/id/<fingerprint>` plus runtime-only `SETCONF`/`RESETCONF`/`SIGNAL`/`CLOSECIRCUIT`; bounded Redis disturbance ring `tor:status:events` (last 20, TTL 24 h, sanitized/no secrets, `sinceRestart`/`retained` labelling); local Tor GeoIP database lookup (`/usr/share/tor/geoip`/`geoip6`, no external lookup) for exit relay/country mismatch/unknown warnings; new cached read model `GET /api/adminconsole/doctor/tor/status?deviceId=…` (admin JWT, strict single-device query validation, honest disabled/not-routed states never a misleading 0 %, bootstrap/circuit/control state, configured vs actual exit countries, last probe latency or not measured, newest disturbance/reconnect failure, per-device DNS path chain with mismatch warnings and strict flags, per-device strict-mode capability status, device filter/context); real `TOR_PROBE` tool replacing the P2 placeholder descriptor (`availability:"available"`, developerMode gating, 30 s timeout, `mode` `path|strict-abort` with boolean `confirm:true` required for strict-abort, single strict slot 409 `conflictActiveTorProbe`): host/Tor-path probe rows for IPv4/IPv6 (`over_tor|direct|blocked|unsupported|failed`, eBlocker-owned endpoints only, explicit scope/capability markers for unavailable device-bound/Tor-TCP probes), TLS/QUIC bypass note, confirmation-gated strict-mode abort check that interrupts Tor runtime path via `SETCONF DisableNetwork=1`, probes IPv4/IPv6 (any Tor-path answer reported as unexpected direct answer; errors as blocked), always restores the exact previous runtime value in a finally guard with `GETCONF` verification and a 120 s Redis crash-recovery guard `tor:status:abort-guard`, never edits torrc/Redis exit settings, reports `strict_mode_not_enforced` honestly while fail-closed routing enforcement stays deferred, keeps terminal state/partial result on timeout/cancel/end/expire, stores result in existing run metadata plus content-free `TOR` summary event (`DeviceEventRecorder.recordTorSummary`, TOR availability now `no_data`/`measured`) and content-free audit; reserved alias `POST /api/adminconsole/doctor/tools/tor-probe` registered before the static catch-all; four new config keys (`tor.status.cache.seconds`, `tor.geoip.v4.file`, `tor.geoip.v6.file`, `tor.probe.timeout.millis`; config reference now 453 keys); docs (`DEVELOPER_MODE`, `RUNBOOK`, evidence `api-contract.md`), tests (control framing/serialisation/timeouts/reconnect/async events against a fake Tor control server, local GeoIP, Redis ring cap/TTL, path classification, read model mapping/caching, strict-abort state machine incl. restore on timeout/cancel/failure, guard recovery, TOR_PROBE run lifecycle/timeout/audit/TOR event, HTTP status/alias routes); Doctor Tor UI, VPN/Tor live hub telemetry, fail-closed strict-mode routing enforcement and device-bound leak probes remain deferred.
- **Doctor active tools P2 review round 2 fixes (PR #161):** restart
  interrupt recovery now detects a detached manual recording process on the
  fresh `RecordingService` via `recording_status` and stops it
  (`recording_stop`, result `orphanCleanup:true`) instead of skipping as
  already stopped; Doctor manual run `onSync` now enforces recording
  time/size limits itself (`RecordingService.enforceRecordingLimit`, no
  legacy `/recording/status` polling dependency) and transitions to
  COMPLETED/stopped with `stopReason:"limit"`/`limitReached`/`limitReason`;
  manual start and identity binding are atomic via
  `RecordingService.startRecording(request)` returning the bound
  `RecordingSnapshot`; tests added for restart-orphan recovery, size/time
  limits without legacy polling, concurrent `stopRecordingIfMatches`, and
  atomic start; docs/contract updated. No new config/Redis keys.
- **Doctor active tools P2 review fixes (PR #161):** fix production
  DIAGNOSTICS_REPORT failure — `DiagnosticsReportService` now passes an
  explicit empty client-address argument to the report script when the
  client address is null (Doctor tool runs record no client IP; manifest/
  redaction stay null-safe), with a new test using the real
  `DiagnosticsReportService` + real `ScriptRunnerUnix` path; helper exit code
  124 (GNU timeout) now deterministically maps to `timedOut:true` / FAILED
  `adminconsole.diagnostics.error.timeout` with partial output preserved
  (Java wait timeout also covered); manual recording runs are bound to the
  opaque `RecordingService` recording identity (`getRecordingSnapshot` /
  `stopRecordingIfMatches`) so stops are job-scoped, external/legacy stops
  or newer recordings reconcile a RUNNING run to COMPLETED/`stoppedExternally`
  without killing the newer recording (old expiry/cancel skip stopping with
  `stopSkipped:true`, `ownership_mismatch`, `otherRecordingActive:true`);
  cancelled DNS runs now report `success:false`, end-vs-completion races
  keep `aborted`/`abortReason`/`success` consistent, and
  `destroyProcessTree` closes the descendants stream. Tests/docs/contract
  updated; no new config/Redis keys.
- **Doctor active tools backend P2 (#98):** additive, backwards-compatible
  F3 execution/state backing for the #98 Doctor inventory while keeping P0
  endpoints/fields/error codes stable, all 11 descriptors, per-tool gating,
  concurrency 409, content-free audit, strict JSON/413 and relative
  origin/returnTo validation; no new config or Redis keys (config reference
  stays 449 keys). Real async runs for `PING`/`TRACEROUTE`/`DNS_QUERY` reuse
  the existing developer helpers (strict host/DNS validation, no shell,
  effective duration 15/60/10 s timeout, 64 KiB output cap + truncation,
  process abort with explicit `abortSupported` marker and
  `abortUnavailable`/"Abbruch nicht verfügbar" fields for DNS),
  `SYSTEM_INFO` snapshot linked to System/Updates, `DOCTOR_DIAGNOSIS` via
  existing `runDiagnosis()`, `DIAGNOSTICS_REPORT` run with status/download
  links and safe job-scoped `cancelIfJob`, `MANUAL_RECORDING` adapter on the
  shared singleton `RecordingService` (time/size limits, end/cancel/expire
  stop, single-active rule preserved), per-device `PF_DOMAIN_RECORDING`
  active-state adapter with stop and explicit unbounded
  `runsUntilDisabled`/`until_disabled` flag (expiry leaves the legacy toggle
  on), and read-only `SSL_ERROR_RECORDING` state snapshot (toggle stays on
  existing endpoint). Descriptors and runs expose additive capability/
  metadata/result-link fields (`availability`, `availabilityReason`,
  `endSupported`, `abortSupported`, `runsUntilDisabled`, `resultAvailable`,
  `resultLinks`); `TOR_PROBE` (#92) and `DEVICE_ANALYSIS` (#99) remain
  honest placeholders (`availability:"placeholder"` with issue reasons, no
  fabricated results). Adds content-free `POST /runs/{id}/return` audit
  action (`RETURN`), error keys
  `adminconsole.diagnostics.error.timeout` and
  `...conflictActiveDiagnosticsReport`; tests (command/snapshot/report/
  recording/PF runners, contract, HTTP P2, controlled helper, report cancel)
  and docs (`DEVELOPER_MODE`, `RUNBOOK`, evidence `api-contract.md`).
- **Developer statistics hub frontend P1.5 (#96):** consumes the additive
  backend P1.5 fields in the existing hub panels without changing legacy
  fields: DNS/Resolver renders `resolvers[].timeouts`/`nameservers[].timeouts`
  (count/total/rate, `no_denominator`, compare counts/rates and comparison
  markers), per-point `total`/`timeoutRatePercent` columns and aligned
  `compareSeries[]` charts/tables with `compareSeriesId` matching (legacy
  `comparePoints` fallback kept); the DNS cache snapshot stays visible while
  `cache.windowScoped:false`/`windowCounters` render the honest
  "Fensterwerte nicht verfügbar: Cache-Statistik ohne Zeitdimension" note,
  and the old #96 follow-up note is removed. Firewall renders additive
  `windowDomains` (bin resolution, window/coverage/boundary markers,
  `partial`/`bin_resolution`/`source_unavailable`/`no_data` states, unique
  domain summary and top domains) clearly separated from legacy
  full-recording blocks, making clear it is not per-request resolution and
  has no comparison yet (#97). HTTPS charts the envelope `https.failures`
  series (window + compare buckets for count/certError/tlsReset/other) with
  text summaries, tables and untimed/truncated/device-filter/source-
  unavailable/empty markers while legacy failure fields stay unchanged.
  Adds DE/EN locale keys for the new UI states (exact parity), extends
  `statistics-i18n.spec.ts` with the full backend labelKey set, adds P1.5
  panel state/legacy-fallback tests and mocked Playwright EN 1280/DE 390
  evidence.
- **Developer statistics hub P1.5 review fixes (PR #159):** `DomainRequestRecorder.getRecordedDomainBins` now returns detached deep copies (current bin copied under the recorder monitor; persisted bins fetched outside the monitor so slow Redis reads cannot block `recordRequest`; bounded rotation race documented), eliminating concurrent-modification/500 risks while firewall reads recorder bins; adds snapshot/concurrency/slow-I/O tests and verifies the review race probe (0 CMEs). HTTPS `https.failures` bucketing is now one-pass O(occurrences + buckets) with a brute-force equivalence test. DNS timeout `rateReason` uses `no_data`/`source_unavailable` when the source is unavailable and only `no_denominator` when data is available with total 0; compare series ids use the collision-proof `dns.compare.<resolver>.<nameServer>` namespace; firewall `windowDomains` with a null recorder aligns with legacy `source_unavailable`; `api-contract.md`/docs updated.
- **Developer statistics hub P1.5 / #96 DNS, cache, firewall and HTTPS
  windowed aggregates backend:** additive, backwards-compatible extension
  of the P1 hub responses (all existing fields/ids/statuses stay stable; no
  new config/Redis keys; config reference remains 449 keys; no CoreDNS/Go
  changes). DNS adds per-resolver and per-nameserver `timeouts` breakdown
  (window count/total/rate with no-denominator marker, compare
  count/total/rate and timeout/rate comparison markers mirroring compare
  failures/bucket limits), per-point `total`/`timeoutRatePercent`, and
  top-level aligned `compareSeries[]` per nameserver (`scope:"compare"`,
  compare bounds, ≤240 points, `windowSeriesId`/`compareSeriesId`).
  DNS cache window scoping is honestly marked unavailable
  (`cache.windowScoped:false`, `windowScopedReason:"no_time_dimension"`,
  `cache.windowCounters` with `missing`/`no_time_dimension` and comparison
  markers) because CoreDNS cachestats stores one cumulative window in the
  `dns_cache_stats` hash without time bins; legacy snapshot fields and
  since-boot restarts/flushes remain unchanged. Firewall adds
  `windowDomains` aggregated from recorder timestamped bins (unique-domain
  summary/top domains, `partial`/`bin_resolution`, resolution/coverage/
  boundary markers, source `domain.recorder.window`) while legacy
  `domains`/`topDomains` stay `partial`/`no_time_resolution` until #97; new
  `DomainRequestRecorder.getRecordedDomainBins`. HTTPS populates `series`
  with `https.failures` buckets (count + certError/tlsReset/other,
  window/compare clipped ≤240 points) from stored occurrence timestamps,
  propagating untimed/truncated/device-filter markers and
  source-unavailable/empty markers. Adds `StatisticsP15Test` (7 tests),
  extends `DomainRequestRecorderTest` (bins test) and HTTP JSON assertions;
  docs (`DEVELOPER_MODE`, `RUNBOOK`) and evidence `api-contract.md` updated.
- **Developer statistics hub frontend P1 round 1 review fixes (PR #158):**
  uses the current hash query as the single source of truth for
  `?tab=statistics&…` hydration and tab switches so cleared device filters
  and custom ranges replaced by presets are not resurrected from stale
  `router.current.query` after reload/deep-link while unrelated query params
  are preserved; renders the served `compareFrom`/`compareTo` comparison
  window echo in the toolbar and panel notices with clear none/unavailable
  labels; adds the missing
  `ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.SERIES.QUERIES` labelKey plus
  a test scanning every backend statistics labelKey against both locales;
  clears stale panel data on context changes and when a new request fails,
  deduplicates Tor missing telemetry entries, localizes Exit status/ms
  labels, refreshes only the active panel on window focus, and adds
  mobile filter-sheet focus trap/focus restore and custom-range error
  `aria-describedby` wiring.
- **Developer statistics hub frontend P1 (issue #95):** adds the sixth
  Developer Mode tab `statistics` with seven URL-state sub-tabs (Übersicht,
  Geräte, DNS/Resolver, Firewall, HTTPS, VPN/Tor, System/Updates), a shared
  `AnalysisToolbar` (Zeitraum presets/custom ISO range, Vergleich, Einheit,
  Gerät, Zurücksetzen, mobile filter sheet), F1 `analysisContext` hydration
  from URL query with `history.replaceState` + per-scope sessionStorage copy
  and unsupported-field "nicht verfügbar" markers, and typed fetch for all
  seven backend endpoints with parallel panel loading, AbortController
  cancellation on context change, per-panel loading/error/empty/retry states,
  manual refresh + refresh on focus (no polling), and developer-mode 403 →
  inactive handling. Panels render envelope echo (`Erfassung ab`, effective
  window, timezone, clamp), source status/reasons, comparison
  delta/percent/insufficient/unavailable markers, device-filter partial/
  unfiltered markers, snapshot limitations, separate "Seit Neustart" strips,
  inline SVG charts with text summaries/tables, and only links to existing
  routes (device details/PF recording, SSL fails/exceptions, Tor, VPN,
  stats sub-tabs); Tor-Doctor (#92), device analysis (#99), and DNS
  comparison extensions (#96) are noted as follow-ups. Adds Vitest coverage
  for the service, toolbar, all panels and DeveloperPage integration; DE/EN
  locale parity preserved.
- **Developer statistics hub backend P1 round 3 review fixes (PR #157):**
  `filter.stats.days` retention is mirrored raw without clamping (matching
  `FilterStatisticsService.deleteOldCounters`) so configured `0`/negative
  values place the cutoff at start of today/future and device-filtered
  since-boot filter totals always use the partial/global fallback markers
  instead of marking a truncated retained subset as `measured`; when
  `totalStats.begin` is null, since-boot items use the boot reference/kind
  (`bootTime`, `boot`) instead of a null `lastReset` reference. Adds
  regression tests for raw retention `0`, `-1`, `1` and default `7` days
  (measured boundary vs fallback) and null-reset reference for firewall and
  overview; docs and api-contract updated.
- **Developer statistics hub backend P1 round 2 review fixes (PR #157):**
  device-filtered since-boot filter totals are now retention-aware: the
  per-device recomputation from `lastReset` is only reported
  `measured`/`lastReset` when `lastReset` lies within the
  `filter.stats.days` retention cutoff (start of day minus retention days,
  mirroring counter pruning); if `lastReset` predates the cutoff (or the scan
  fails/no device IP exists), the retained subset is never shown as measured
  — global totals remain with `partial`/`device_filter_partial`,
  `filter.total` partial, and `deviceFilter.partial:true`,
  `precision:"partial"`, `unfilteredFields` for
  `sinceBoot:firewall.total.queries|blocked` (same for the overview
  since-boot strip). Overview DNS KPI comparisons (`dns.queries`,
  `dns.timeouts`) now propagate resolver compare-source failures/limitations
  (`unavailable/source_unavailable` or `unavailable/no_time_resolution`) to
  match the DNS endpoint instead of reporting `insufficientData/no_data`.
  Adds a DST `sameTimeLastWeek` (25 h compare across spring-forward,
  231/240 points at 375 s) test to `StatisticsDnsWindowTest`, plus retention
  cutoff/boundary and overview compare-failure regression tests; docs and
  api-contract wording aligned.
- **Developer statistics hub backend P1 round 1 review fixes (PR #157):**
  DNS resolver buckets are now end-bounded and clipped to the requested
  window/compare windows: final buckets crossing a window end get clipped
  labels and exact aggregate-difference counts (latency/rating omitted on the
  clipped point; unavailable exact clipping reports
  `partial`/`no_time_resolution`), and effective bucket seconds consider the
  longer of current/comparison windows (DST `sameTime*`) so every series and
  compare series stays within 240 points; tests cover 15m/hour, 1h/day,
  6h/day, 15m auto, custom unaligned ranges, boundary events, DST
  sameTimeYesterday and sameTimeLastWeek. Firewall/overview domain totals and
  since-boot recording counters now aggregate per unique domain via the same
  `DomainAggregate` statuses as top domains (`domains.total == totalDomains`;
  mixed DNS blocked/allowed across devices is `partiallyBlocked`). Overview
  `dns.resolver` source/KPI status now uses the same resolver-status
  aggregation as the DNS endpoint (measured plus missing/partial resolver →
  `partial`/`partial_sources`; device filter overrides non-missing reason with
  `unsupported_device_filter`). Firewall/overview since-boot filter totals
  are device-filtered over `[lastReset, now)` using device IPs when possible;
  fallback global totals are marked `partial`/`device_filter_partial` with
  `deviceFilter.partial:true`, `precision:"partial"` and
  `deviceFilter.unfilteredFields`; filter series points are clipped to the
  requested bounds. VPN profile truncation uses a dedicated
  `vpnProfilesTruncated` flag; DNS empty-window comparison returns
  `insufficientData`/`no_data`; `TorController.hasControlConnection` is
  `volatile`. New tests: `StatisticsDnsWindowTest` (7) plus 6 regression
  tests in `StatisticsHubServiceTest` (targeted 46 tests / 0F / 0E); full
  backend and UI suites rerun, config reference unchanged (449 keys).
- **Developer statistics hub backend P1 (issue #95):** adds read-only
  admin-console endpoints
  `GET /api/adminconsole/developer/statistics/{overview,devices,dns,firewall,https,vpn-tor,system}`
  registered before the static GET catch-all, gated by admin-console JWT and
  active Developer Mode (`403 adminconsole.developer.error.inactive`), using
  the shared F1 `AnalysisWindow` context (flat
  `preset|from|to|compare|unit|deviceId` query, clamping, comparison window,
  buckets, timezone, device validation) and echoing the effective context +
  `sources:[{id,status,reason,captureStart}]` in every envelope. All subtabs
  aggregate existing services only (DNS resolver/cache stats, filter
  statistics, domain recorder, SSL failures, Tor/VPN status, system info,
  service states, update status, recent events) with explicit
  `measured|partial|missing` sources and reasons
  (`no_data|source_unavailable|no_time_resolution|not_instrumented|not_window_scoped|unsupported_device_filter|device_filter_partial|window_too_short|missing_timestamps|occurrences_truncated|no_denominator`),
  comparison deltas only when both windows have data (else
  `insufficientData`/`unavailable` markers), a separate `scope:"sinceBoot"`
  strip with references, honest partial/unsupported device filter handling,
  bounded responses (≤240 points/series, bounded lists) and an in-process
  10 s/64-entry LRU response cache keyed by endpoint + canonical context
  query. Strict query validation rejects unknown/duplicate/control/malformed
  query input (`400 adminconsole.statistics.error.invalidRequest`, F1
  `invalidContext|invalidDevice|rangeUnavailable`) and oversized query/body
  (`413 adminconsole.statistics.error.requestTooLarge`) with no raw
  Jackson/500s; GET only. Adds unit/service/cache/controller/HTTP regression
  tests (embedded Jetty with real auth/gating, route ordering, JSON shapes),
  docs in `docs/DEVELOPER_MODE.md` and `docs/RUNBOOK.md`, and no new config
  or Redis keys (configuration reference remains 449 keys); no UI changes in
  this PR (Vue hub shell and P1.5 #96/P3 F4 extensions follow, contract in
  implementation evidence `api-contract.md`).
- **Diagnostics P0.5 device event recorder backend (F2, #97/#99):** adds
  `DeviceEventRecorder` (`common.recorder`) with immutable schema v1
  metadata-only events (allowlisted fields only: no URL paths/queries,
  headers, cookies, auth data, bodies, TLS contents or packet captures),
  stages `DNS_QUERY, DNS_CNAME, DNS_ANSWER, FILTER_DECISION, CONNECT_TCP,
  TLS_HANDSHAKE, QUIC, ABORT, TOR, PLAYBACK_MARKER, EXCEPTION, SYSTEM` and
  availability values `measured, not_instrumented, no_data, dropped, expired,
  privacy_disabled`. icapserver hooks in `RequestHandler` (DNS query, filter
  decision with profile/list/target, abort), `PatternBlockerUtils` (pattern
  filter decision with rule/list/profile, abort; aggregate counters
  unchanged) and `TransactionHandler` (connect and actual/decided abort
  metadata: applied block/redirect/no-content markers on transactions,
  malware/BPJM policy redirects, explicit BLOCK/REDIRECT/ASK decisions and
  processor exceptions emit abort; allowed/forwarded HTTPS including
  tls-forwarder responses is not misclassified as abort; ignored NO_CONTENT
  on allowed requests is not abort; no fabricated TLS outcome) bind only to
  the active `DEVICE_ANALYSIS` run of the same device, are inert without a
  run and fail open without content logging. Active runs use a bounded in-memory ring
  (5000 events / 2 MiB defaults, clamped 20000/64 MiB) asynchronously
  persisted with coalesced per-run batches on a single worker via pipelined
  Redis `RPUSH`/`LTRIM`/`PEXPIREAT` to `analysis:run:{id}:events` (TTL synced
  to run `expiresAt`); persistence queue is bounded (default 256/cap 4096)
  with drop counter (active requests dropped first; dropped final
  snapshots/markers counted into run `dropped` progress/API counters), final
  snapshots use pipelined replace, and `flush()` runs outside the run service
  lock; active-run event polls read memory without flushing Redis. Markers
  append `PLAYBACK_MARKER` events for `DEVICE_ANALYSIS` only and are ordered
  with run lifecycle/final snapshots (active markers recorded under the run
  service lock; finished markers queued after pending final snapshots); other
  tools return empty event pages/progress. Overflow drops oldest events and
  reports `dropped` counts/availability marker; oversized events are not
  persisted. Schema v1 accepts only `v=1` and bounds `latencyMs`; the 2 min/500
  pre-roll buffer is reserved for P4's preparing phase (no dead pre-roll code
  in P0.5). Implements
  `GET /api/adminconsole/diagnostic-tools/runs/{id}/events`
  (`afterSeq&stage&domain&limit`, strict 400 validation including duplicate
  query keys and signed numbers, ordered paging, context/events/availability/
  nextAfterSeq/hasMore/dropped envelope, 401/403/404/past-TTL semantics, route
  registered before static catch-all) and reports `not_instrumented` markers
  for `DNS_CNAME`, `QUIC`, `TLS_HANDSHAKE`, `TOR` and `EXCEPTION` per Q7.
  Cleanup removes buffers/events on run removal/TTL/expiry/cancel/interrupt/
  deactivation (only `analysis:*` keys) and startup purges orphan run
  sub-keys; no new config keys (reference remains 449 keys); docs updated in
  `docs/DEVELOPER_MODE.md` and `docs/RUNBOOK.md`; no UI/Tor/P4.2 sinks.
- **Diagnostics/statistics/device-analysis P0 foundation completion backend
  (issues #92/#95/#98/#99):** extends the F1/F3 foundation with the P0
  backend contract and hardening. `AnalysisWindow` now accepts the nested
  JSON contract `{range:{from,to,preset}, compare, unit, deviceId, marker?}`
  (plus legacy query params), validates `marker` (`markerAt`/`markerLabel`)
  without using it yet, echoes `sources:[{id,status,reason,captureStart}]`,
  documents capture-start/boot-time/timezone semantics and adds
  `resolveSinceBoot()` for `scope=sinceBoot`. `DiagnosticToolRegistry`
  exposes the 11-tool design §#98 descriptor inventory (doctor diagnosis,
  ping, traceroute, DNS query, system info, diagnostics report, manual
  recording, PF domain recording, SSL error recording, Tor probe, device
  analysis) with default/max duration and gating metadata. Run model
  adds `maxDuration`, `error` and `result` placeholder; start accepts
  optional `durationSeconds` (bounded by descriptor max), enforces one
  `DEVICE_ANALYSIS` per device, one manual recording and configurable
  concurrency, and returns 404 for unknown tools. Adds bounded playback
  markers (`POST/GET /runs/{id}/markers`, `{at?,label?}`, 2 min pre-roll for
  device analysis, ≤20 default/cap 100, Redis `analysis:run:{id}:markers`,
  audit action `MARKER`), a bounded Redis audit log (`analysis:audit`,
  default 200 entries/24 h, actions start/end/cancel/marker/probe/failed/
  expire/interrupt, no content/labels/URLs/domains/client IP) with
  `GET /api/adminconsole/diagnostic-tools/audit`, and per-tool gating
  (registry admin-only; developerMode tools 403
  `adminconsole.developer.error.inactive` for start and existing
  developer-tool run operations; everyone tools allowed for admins;
  audit requires active Developer Mode). JSON POST endpoints now parse strict
  object bodies with a 64 KiB limit (malformed/wrong-type/trailing/non-object
  → 400 stable keys, oversized → 413, no raw Jackson/500) and route
  registration precedes the static catch-all. Cleanup on Developer Mode
  deactivation now removes all `analysis:*` keys (including markers, reserved
  `:events` and audit) while leaving unrelated Redis keys untouched; factory
  reset continues to wipe Redis. Adds HTTP-level embedded Jetty regression
  tests plus expanded unit tests; config adds 7 keys
  (`analysis.run.maxMarkers`, `analysis.run.preRollSeconds`,
  `analysis.run.maxEvents`, `analysis.run.maxEventBytes`,
  `analysis.run.preRollMaxEvents`, `analysis.audit.maxEntries`,
  `analysis.audit.ttlSeconds`; reference now 449 keys); docs updated in
  `docs/DEVELOPER_MODE.md` and `docs/RUNBOOK.md`; no UI changes. Review
  round 1 fixes: per-tool start gating is re-checked atomically under the
  service lock with creation/persistence and deactivation cleanup (a
  concurrent start after deactivation returns 403 with no run/START audit;
  run accessors/audit/list filtering fail closed); active runs past `endsAt`
  lazily expire in `listMarkers` and all accessors consistently; runs past
  `expiresAt` TTL return 404 and are removed on `getRun`/`end`/`cancel`/
  markers/list even if Redis still holds them; removed the unapproved
  `UPDATE_CHECK` 12th tool so the registry matches design §#98 (11 tools);
  strict JSON now rejects unknown top-level/origin/marker fields and
  duplicate keys; `origin.url` query keys/context values are allowlisted and
  validated; audit actor for admin-console requests is explicitly
  `admin`/`adminconsole` (never a managed-device session); invalid/null
  timezone falls back to UTC; corrupt unknown-tool runs fail closed while
  Developer Mode is inactive; restored PENDING startup-recovery coverage.
- **WireGuard API JSON strictness follow-up (PR #152 review nits):**
  `PUT /mode`, `PUT /endpoint` and `PUT /peers/{id}/routing` now parse
  strict JSON object bodies: malformed JSON, trailing tokens and non-object
  bodies return 400 `invalidRequest` or `wireguardInvalidEndpoint`, and JSON
  conversion failures map to those keys or existing field validation keys
  with no raw Jackson text/500. Provider
  `POST`/`PUT /provider/profiles` reject trailing tokens in profile JSON;
  provider `PUT /profiles/{id}/routing|devices|enabled` now require strict
  JSON objects with typed fields (malformed/trailing/non-object/wrong-type
  bodies return 400 `wireguardProviderInvalidRequest`; valid requests and
  business validation unchanged; `POST /profiles/import` keeps its
  `text/plain` contract). Removed unused `WireGuardPeerCreateRequest`/
  `WireGuardPeerDeviceRequest` classes and test imports; corrected Phase 3c
  backup docs (enabled-profile intent; `activeProfileId`/`runtimeState` not
  exported) and fail-closed reconciliation wording.

- **HTTPS suggested exceptions UI (#101 P4–P7):**
  turns Communication Failures into decision rows with exact-host/IP
  badges, structured devices (HTTPS inspection/error recording flags),
  mapped reasons with raw-error toggle, 7-day frequency/first/last,
  relative+absolute last occurrence, existing-rule chips (exact, legacy
  app/trusted website, central/local DNS allow) and effect summary; app
  rows gain the same metadata, per-row trust with undo and details while
  bulk edit stays. Adds test-once dialog (5/10/15 min default 10,
  suggestion device scope plus explicit all devices, live preview
  warnings/no-IP blocking, retry copy, temporary create/stop, visual
  countdown and `aria-live` start/1-minute/expiry announcements,
  new-failure hint), permanent exact-host dialog (optional label, preview
  warnings, conflict handling), legacy app/website dialogs behind an
  explicit subdomain-coverage warning (also for bulk legacy actions, which
  are labelled as legacy trusted-app/trusted-website actions), server-side
  hide/unhide with a hidden-suggestions section, rule-open deep links, undo
  toast and panel undo reconciled from API (stale-response guards incl.
  clear-recordings/recording-toggle epoch invalidation; derived undo only
  from a successful refresh containing the new audit; app-trust undo bounded
  to the toast and state-revalidated with conflict refresh; 409
  `UNDO_CONFLICT` reload + localized message), DNS-allow deep link into
  device details
  Rules tab with prefilled `domain`/`action=ALLOW`/`includeSubdomains=false`
  and device (never auto-applied), and a new "HTTPS exceptions" tab
  (`#!/https/exceptions`) listing active temporary/permanent exact
  exceptions, delete confirmation, remaining time and last-50/24h audit
  with undo (recording-disabled entries shown as not undoable). Persistent
  wording callout distinguishes HTTPS exceptions from DNS allow, bulk legacy
  actions carry legacy labels, help topic/template text updated, all new
  strings DE/EN with parity,
  recording-off refreshes revoked temp tests while "Delete all
  recordings" keeps exceptions/dismissals/audit; no backend changes.
- **HTTPS suggested exceptions backend (#101 P4–P6):**
  `GET /api/adminconsole/ssl/errors` keeps the legacy `domains`/`modules` maps
  and adds per-domain/module suggestion metadata (normalized host/IP kind,
  structured devices, mapped `errors` (`CERT_ERROR`/`TLS_RESET`/`OTHER`) plus
  `rawErrors`, occurrence list/count/first/last with 7-day window,
  `existingRules` for `HTTPS_EXACT`, `HTTPS_TRUSTED_WEBSITE`, `HTTPS_APP`,
  `DNS_CENTRAL_ALLOW`, `DNS_LOCAL_ALLOW`, active temp test, server-side
  dismissals); `FailedConnection` gains `totalCount`/`firstOccurrence` with
  backwards-compatible JSON defaults and occurrence-preserving merges.
  Adds DataSource-backed stores and adminconsole endpoints under
  `/api/adminconsole/ssl/exceptions` (temporary per-device/all-device test
  exceptions 1–60 min default 10, max 20 active; idempotent exact-host/IP
  exceptions; suggestion dismiss/undismiss; 24h/last-50 audit with
  conflict-checked undo; preview including CentralDomainRuleService DNS-allow
  preview). `SslExceptionService` sweeps expiry at startup and every 10s,
  revokes active temp exceptions with `RECORDING_DISABLED` audit when
  recording is turned off, refreshes per-device addresses on device changes,
  and writes anchored exact-host/IP and temp include ACL artifacts atomically.
  `squid.ssl.template` adds exact-host/IP splice ACLs after the legacy
  whitelist pairs before `ssl_bump bump` and includes
  `/etc/squid/ssl-temp-exceptions.conf`; `squid_reconfigure` copies/prunes
  the new artifacts and `factory_reset` cleans them. Review follow-ups expose
  suggestion `occurrenceCount` (plus legacy `totalCount`), make all expiry
  observation paths rewrite ACL artifacts/reload immediately, keep exact/temp
  IDs monotonic across audit history, roll back state and restore ACL files on
  artifact write failure (`500 SSL_EXCEPTION_ARTIFACT_FAILED`), persist
  scheduled inactive pruning and add duplicate/dismissal undo conflict checks.
  No UI changes; Vue follow-up consumes `api-contract.md`.


- **WireGuard Phase 4 API error hardening (VM106 QA F1/F2):**
  `PUT /authorization/devices/{deviceId}`, `PUT /authorization/users/{userId}`
  and `PUT /peers/{id}/lan-access` now require a strict JSON boolean body;
  malformed JSON, `null`, objects/arrays/strings/numbers and trailing-token
  bodies return HTTP 400 with stable error keys (`wireguardInvalidAuthorization`
  or `invalidRequest`) and never leak raw Jackson/deserialization text.
  `PUT /peers/{id}/device` strictly requires a JSON object with a string or
  null `deviceId` (400 `wireguardInvalidDevice` otherwise). `POST /peers`
  validates JSON body types and now maps invalid/unknown `deviceId` to 400
  `wireguardInvalidDevice` (instead of `wireguardInvalidPeerName`), maps
  already-bound devices to 409 `wireguardPeerUpdateFailed`, and keeps
  `wireguardInvalidPeerName` for name errors; malformed create bodies return
  400 `invalidRequest`. Added controller, service and real-HTTP regression
  tests for all invalid body shapes and valid binding/creation paths.
  No new locale keys (existing EN/DE keys reused).
- **WireGuard Phase 4 UI: peer device binding, authorization display and device/user grant panel (Developer → WireGuard → Server):**
  adds an optional device binding selector to the server peer create form
  (`POST /peers {name, deviceId}`; unbound create unchanged) and **Bound
  device** / **Authorization** columns to the peers table showing the bound
  device name+id (or unbound admin peer), assigned user (system users marked),
  authorized/denied chip with symbol and localized `authorizationReason`
  (`UNBOUND`, `ALLOWED*`, `DEVICE_DISABLED`, `DEVICE_NOT_FOUND`,
  `USER_*`) plus a visible explanation on denied rows. Each peer gets a
  binding selector with **Bind device / Change binding / Unbind** actions
  (`PUT /peers/{id}/device` with `{"deviceId":"device:..."}` or
  `{"deviceId":null}`) protected by confirmation dialogs (unbind warns that
  unbound admin peers remain eligible); devices already bound to another peer
  are disabled, drafts revert on errors and peers/status/binding drafts are
  reconciled from the API (no optimistic state). Status adds
  `authorizedPeerCount`/`deniedPeerCount` with a denied-peers warning and
  localized `authorization_reconcile_failed`/fail-closed AUS warning banner
  (retry by re-applying Lite/Full); preflight localizes the `authorization`
  check and renders `allowed/unbound/denied` details with a confirmable WARN
  warning. Adds an **Authorization** panel (available while Developer Mode is
  active, including AUS) with global runtime state/prerequisite/off warning,
  per-device grant toggles from `GET /authorization/devices`
  (`PUT /authorization/devices/{deviceId}`) with assigned user, effective
  Allow/Deny and localized reasons for all reasons, and per-user grants from
  the existing users API (`PUT /authorization/users/{userId}` -> boolean)
  with real-user toggles and disabled system-user toggles/note (backend
  `wireguardUserSystemNotAllowed` mapped); toggles are non-optimistic,
  reconciled from API responses + overview/status/peers refreshes and include
  loading, empty, load-error/offline and action-error retry/reload states,
  including fail-closed `wireguardAuthorizationFailed` reconciliation.
  Resource loads use per-resource request epochs (latest request wins,
  including endpoint) and every mutation invalidates older GETs before
  applying its response; peer create/delete, peer binding, LAN toggle,
  routing save, device/user grants, mode apply and reset await a fresh
  post-mutation load, while endpoint save bumps the endpoint epoch and
  applies the authoritative PUT response directly (no post-save GET), so
  stale in-flight refresh responses cannot overwrite a newer change; the
  global runtime state shows a
  loading/unknown placeholder until the first overview resolves, and
  ambiguous offline binding failures reconcile committed state from the API.
  Adds
  EN/DE copy for all new labels/reasons/errors/dialogs (95 keys per locale,
  parity), localizable error keys (`wireguardInvalidDevice`,
  `wireguardDeviceNotFound`, `wireguardInvalidAuthorization`,
  `wireguardUserNotFound`, `wireguardUserSystemNotAllowed`,
  `wireguardAuthorizationFailed`), aria-labels/44 px targets/scrollable tables
  with no overflow at 1280/390, Vitest service+component coverage and a
  mocked-API Playwright check (EN 1280, DE 390). No backend changes.
- **WireGuard provider live QA fixes (VM106 D1–D5):**
  provider GET routes (`status`, `profiles`, profile, `routing`, `preflight`,
  `client-config`, `qrcode`) are registered from `setUpRoutes()` before the
  static-file catch-all so they return JSON/PNG instead of an empty 404 while
  keeping Developer Mode/authentication gating and POST/PUT/DELETE behavior;
  the firewall delta applier (`apply_firewall_configuration`) now handles
  `iptables-restore` user-chain declarations (`:provider-guard -`, creating or
  flushing the chain) and chain diffs remove jumps before flushing/deleting
  chains (`-F`/`-X`), so `killSwitch=true` provider profiles enable, guard in
  STARTING/DEGRADED/ERROR, and clear cleanly on CONNECTED/disable for IPv4 and
  IPv6; provider status refreshes `endpointHost`/`endpointPort`/
  `endpointResolvedIp` after profile switches and DEGRADED recovery; installed
  `/etc/squid/wireguard-provider-*.acl` copies left by root `squid_reconfigure`
  are pruned on reload (switch, disable, reset, teardown) instead of failing
  with `AccessDeniedException`; HTTPS certificate/CA refresh during v7 backup
  import updates the running connector's `SSLContext` in place instead of
  unbinding/rebinding it, so full `includeKeys=true` imports return their HTTP
  200 result/warnings response after commit; review follow-ups refresh the
  runtime endpoint after active peer `syncConf` edits and device updates, make
  firewall delta retries/removals idempotent even with existing provider-guard
  jumps, and never prune installed Squid ACLs when the ACL source directory is
  missing, unreadable or cannot be listed.

- **WireGuard Phase 4 backend: server peer device/user authorization, DNS mapping polish, boot guard and sync hardening:**
  adds independent `wireGuardEnabled` grants on `Device` (Redis
  `wireGuardEnabled`, default off for legacy data) and `UserModule`
  (default off), with effective policy global WireGuard runtime ->
  (device grant OR assigned real-user grant; transient operating user
  ignored, built-in system users device-grant only, missing/foreign
  users/devices fail closed, generic device enabled/paused orthogonal).
  Peers can be bound with optional `POST /peers` `deviceId` or
  `PUT /peers/{id}/device` (`null` unbinds; one peer per device); unbound
  legacy/admin peers stay eligible. Denied bound peers are filtered from
  `wg0` runtime AllowedIPs (`wg syncconf` used for peer-only helper
  updates without interface flap), IPv4+IPv6 firewall peer rules and
  per-device DNS mapping; authorization/binding changes reconcile
  runtime/firewall/DNS and stop `wg0` fail-closed if reconciliation fails.
  Adds Developer-gated authorization endpoints
  (`GET /authorization/devices`, `GET/PUT /authorization/devices/{deviceId}`,
  `PUT /authorization/users/{userId}`), peer view `authorized`/
  `authorizationReason`/`assignedUserId`, status
  `authorizedPeerCount`/`deniedPeerCount`, and preflight `authorization`
  check. `EblockerDnsServer` maps IPv6 peer `/128` only in active Full
  with matching persisted server ULA, applies default fallback for bound
  devices without explicit filter sets, omits missing/denied binds, and
  clears peer mappings on revoke/delete/Lite downgrade/server disable/
  teardown/restore. `UsersBackupProvider`/v7 backups preserve
  `wireGuardEnabled` on devices/users (old archives load false: unbound
  peers stay active, bound peers fail closed until granted); device
  CSV/TSV/XLSX export adds `WireGuard enabled`. `developer_boot_guard`
  now stops/downs `wg0` and `wg1` first, reports unit/provider/link
  failures truthfully and only then removes runtime configs/helper transfer
  files when Developer Mode is inactive at boot. Server start/restore/switch
  holds the shared peer lock, re-checks the authorization peer signature
  after `serverState=true` and re-settles firewall/DNS if the signature
  changed during settle so a revocation racing activation cannot leave a
  denied peer in `wg0`; generic device assigned-user/delete/reset policy
  mutations are serialized on the same peer monitor and deferred
  fail-closed transitions run after releasing it. LITE<->FULL switches
  reconcile target-mode peers before writing the interface config so
  Address/MTU/ULA changes restart `wg-quick@wg0` (`wg syncconf` only for
  peer-only changes). Authorization **and peer-binding** reconciliation
  failures (including stop-helper failure) transition consistently to
  `AUS`/disabled with `lastError=authorization_reconcile_failed` and allow
  same-mode re-apply/provider use. DE/EN locale keys added for authorization
  errors/check; backend-only, Vue selectors follow in a separate frontend
  step.
- **Diagnostics report: fix SUPPORT status-log withholding from JVM property FQDN false positives (DEFECT-05):**
  FQDN/host residual detection now shares one candidate rule between the free-text
  redactor and the independent residual scanner: JVM `-D` dotted system-property
  names (e.g. `-Djdk.lang.Process.launchMechanism=FORK`,
  `-Dio.netty.allocator.numDirectArenas=8`, `-Dio.netty.allocator.numHeapArenas=8`,
  `-Djava.net.preferIPv4Stack=true`, `-Dlog4j2.configurationFile=...`, quoted, or
  space-separated `-D name=value` only when followed by `=`) and dotted tokens
  whose final label is an internal camelCase/PascalCase compound (uppercase after
  index 0, e.g. `launchMechanism`, `numDirectArenas`,
  `AsyncLoggerContextSelector`, `ProcessImpl`) are not treated as FQDN/host
  residuals, so SUPPORT includes `eblocker-status.log` as REDACTED instead of
  withholding it as `verification_failed`. ALL-CAPS and simple Capitalized
  TLD-style labels (`COM`, `Com`, `Example`, `Local`, `Network`, `Lan`) and
  special-use suffixes (`LocalDomain`/`localdomain`, matched case-insensitively)
  remain host-like: mixed-case real FQDNs (`Evil.Example.Com`,
  `printer.LocalDomain`, `host=Server.Example.Com`, `-Dhost=Server.Local`,
  `EBMARK-target.Example.Com`), lowercase/ALL-CAPS hosts,
  `.localdomain`/`.network`/`.com`/`.lan`, digit/hyphen labels, values after `=`
  (`host=server.example.com`, `-Dhost=evil.example.com`), hostnames preceded by
  `-`/`_` (`-pc.lan`) and standalone `-D <host>` are still detected, redacted and
  verified. Simple Capitalized class-like tokens without internal uppercase (e.g.
  `Preconditions`) may be over-redacted fail-safe. The FQDN pattern accepts full
  63-character DNS labels and no longer matches a dotted prefix before a longer
  label; timestamp/numeric masking and SHORT/DETAIL profiles are unchanged.
- **Diagnostics report: fix SUPPORT over-withholding from generic labels (DEFECT-04):**
  non-identifying generic directory/resolver labels (`client`/`server` from
  OpenVPN listings, `dhcp`/`tor` and other generic resolver/config names)
  are no longer registered as identifying known values, including built-in
  resolver/transport/protocol/mode/provider labels (`custom`, `secure`, `dot`,
  `doh`, `plain`, `tcp`, `udp`, `round_robin`, `random`, `doh3`,
  `dns-over-tls`, `dns-over-https`, `cloudflare`, `quad9`) so raw-copied
  structured fields (secureDns transport/modes, resolver protocol, device
  vendor, custom-list `category=CUSTOM`) no longer withhold `dns-settings.json`,
  `devices.json` or `custom-list-diagnostics.tsv` (real identities named any of
  these labels, such as `guest`/`admin`, `client`, `custom` or `doh`, remain
  redacted and verified via the upgrade rule), and known-value residual
  verification now uses token/word
  boundaries consistent with the redactor instead of raw substring matching,
  so ordinary words/keys (`nameservers`, `monitor`, `factor`, `torrent`) no
  longer trigger `known_value` residuals and withhold `devices.json`,
  `dns-settings.json`, `eblocker-status.log`, `eblocker-system.log`,
  `events.log`, `tasks-log.json`, `journal_catalog.log`, apt/update logs and
  related sections as `verification_failed`. True leaks (discovered
  identities followed/preceded by punctuation/underscore/hyphen, short
  generic identities and an unredacted OS hostname) are still caught
  fail-closed.
- **WireGuard Phase 3c backend: v7 backup/restore + #94 format hardening:**
  explicit archive format detection replaces version-number heuristics:
  Classic `VERSION_6_WITH_WIREGUARD` (`eblocker-config/wireGuard.json`) is
  rejected with a localized unsupported-format error
  (`adminconsole.config_backup.error.unsupported_format`, EN/DE
  `UNSUPPORTED_FORMAT`), as are unknown v6/v7 formats without authentication
  metadata, foreign/extra entries (`wireGuard.json` in Shedowe v6/v7,
  `wireGuardState.json` in v5/v6), duplicate and out-of-order entries;
  Shedowe v1–v5, v6 signed and v7 encrypted archives (incl. older v7 without
  the WireGuard entry) stay readable. Import now runs a full dry-run
  validation pass over all providers/entries before the restore teardown
  hook or any mutation, so rejected/corrupt archives cannot partially
  delete or import data. v7 adds
  `eblocker-config/wireGuardState.json` (format
  `shedowe-wireguard-backup-v1`) with server state (mode, endpoint,
  private/public key, ULA `/64`, peers with keys/IPv6/routing/LAN/deviceId
  and ID sequence) and provider state (all profiles incl. keys, addresses,
  DNS servers/`dnsMode`/`acceptDnsLeak`, MTU, routing mode/custom CIDRs,
  killSwitch, deviceIds, peers, persisted enabled-profile intent
  (`enabledProfileId`; runtime-only `activeProfileId`/`runtimeState` are not
  exported), ID sequence); all
  server/peer/provider private and preshared keys are encrypted via
  `@JsonEncrypt`/AES-256-GCM, export without `CryptoService` fails closed,
  and raw archives contain no plaintext keys. Restore quiesces/tears down
  `wg0`/`wg1`, helper state, tables/rules/guard/resolvers/Squid
  ACLs/firewall before applying, validates profiles/keys/CIDRs/device
  conflicts (Tor/VPN Connect)/device existence and server↔provider
  exclusivity before mutation, preserves peer/profile IDs and sequences
  (revoked/deleted peers stay absent, IDs not reused), restores
  assignments, and restarts runtime only with Developer Mode active (server
  FULL keeps IPv6 boot fail-closed; provider starts enabled profile over
  consistent routes/guard/firewall); start failures leave server `AUS` or
  provider disabled with no stale state. `includeKeys=false`/passwordless
  import omits both blocks with `NO_PASSWORD_WIREGUARD_NOT_IMPORTED` and
  `NO_PASSWORD_WIREGUARD_PROVIDER_NOT_IMPORTED` (new `BackupWarning` IDs +
  EN/DE locale keys) and leaves WireGuard torn down. WireGuard helper gains
  `import-ula` for restoring the backed-up ULA; `DataSource` gains
  `getIdSequence`. Docs `RUNBOOK.md` §4, `DEVELOPER_MODE.md`, tests
  (format matrix/atomic rejection, server/provider backup services,
  encrypted v7 roundtrip/plaintext scans, provider/backup-provider tests,
  controller error mapping) updated. VM106 live E2E and UI warning mapping
  remain separate QA/front-end follow-ups.
- **Diagnostics P3 UI follow-up (PR #139 review nits / PR #142 warnings):**
  localizes the two new SUPPORT hostname warnings (unresolved local OS
  hostname and unresolved short hostname label) in EN/DE with escaped
  verbatim fallback for unknown warnings; makes
  `ADMINCONSOLE.REPORT.PREVIEW.TABLE_SCROLL_ARIA` count-aware
  singular/plural in EN/DE; clarifies that manifest schema v2 curation
  fields are accepted by UI types but not displayed.
  `settings-diagnostics-privacy` tests cover EN/DE hostname warnings,
  unknown fallback and 1-vs-many table labels; RUNBOOK §7 updated.
  UI/locales/tests/docs only; no backend changes.
- **WireGuard Phase 3b Provider Vue UI (Developer → WireGuard → Provider):**
  adds the outgoing provider sub-tab alongside the unchanged server
  experiment controls (`Server (incoming)` / `Provider (outgoing)`,
  keyboard-navigable, Developer Mode gated with no provider calls while
  inactive). Backend-driven only (no optimistic state): live status panel
  (`GET /provider/status`, 5 s polling + manual refresh) with state chip,
  active profile, `wg1` IPv4/IPv6 addresses, endpoint host/resolved IP:port,
  handshake age, rx/tx, `guardActive`, `killSwitchActive`,
  `killSwitchConfigured`, `ipv6Blocked`, DNS mode/`dnsResolverAttached`,
  assigned device names, retry attempt/countdown, localized `lastError`,
  `serverMode`, helper/capabilities and warnings for `DEGRADED`/
  `SWITCHING`/`ERROR`/retry, `ipv6Blocked` fail-closed IPv6,
  `killSwitch=false` fail-open fallback, active guard and non-`AUS` server
  mode; secret-free profile cards with peer table; create/edit form with
  client-side address/DNS/MTU/route/peer validation mirroring the backend,
  `************` mask/keep and `clearPresharedKey` semantics, explicit
  `acceptDnsLeak` confirmation; wg-quick `.conf` paste/file import (≤64 KiB)
  with secret-free preview, line-numbered localized errors/warnings and
  explicit commit (`?commit=true`); enable/switch always run preflight first
  (blocked checks prevent PUT; warnings and switches require explicit
  confirmation; blocked/rollback errors localize `wireguard_server_active`,
  `handshake_failed` reasons incl. `profile_switch_failed`,
  `profile_invalid` reasons incl. `ipv6_address_required`/DNS leak/
  preflight checks, `device_conflict`, `confirmation_required`); disable
  fail-open confirm; delete confirm (active profile teardown); per-profile
  devices panel (`PUT /profiles/{id}/devices`) with `409 device_conflict`
  list and explicit `force=true` confirmation; preflight panel with all
  backend check ids (incl. `dns_leak_risk`, `ipv6_*`, `dns_runtime` values)
  and PASS/WARN/FAIL labels; sensitive export warning + Blob download for
  client config and PNG QR modal (filename from `Content-Disposition`,
  focus/Escape/close, Object-URL revoke, `no-store`); regenerate key pair
  (confirm, peers) and reset provider danger zone confirm; loading/empty/
  offline/error states with retry; EN/DE locale parity for all new
  `ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.*`/`SUBTAB.*` keys and server
  `CONFLICT.WIREGUARD_PROVIDER_ACTIVE`; Vitest service/component/i18n tests
  (adds 37 provider UI tests; full UI suite 74 files/964 tests), `vue-tsc` clean,
  settings SPA build clean, mocked-API Playwright check (EN 1280, DE 390)
  with screenshots; docs `DEVELOPER_MODE.md`/`RUNBOOK.md` updated. No
  backend changes; no live VM106 provider run (UI verified against the
  mocked backend contract at `e0938662`). Note `WireGuardProviderProfileView`
  carries `hasPrivateKey`/`hasPresharedKey`; secrets are never rendered and
  normalization strips any unexpected key fields.


- **Diagnostics report: redact local OS hostname in SUPPORT (DEFECT-02):**
  the local system hostname (e.g. syslog/journal prefix) is read from
  `/etc/hostname` with `/proc/sys/kernel/hostname` fallback through an
  injectable, testable source and validated: BOM/trailing dot stripped;
  underscores allowed; empty, <2/>253 chars, invalid syntax, IP literals and
  `localhost`/`localhost.localdomain`/`localdomain`/`local`/`ip6-localhost`/
  `ip6-loopback`/generic values are ignored; non-ASCII/IDN input is rejected
  fail-safe and an unresolved hostname produces an explicit SUPPORT warning
  (`SUPPORT could not determine the local OS hostname ...`) instead of silent
  blind redaction. For a dotted FQDN hostname (`vmhost.example.test`) both the
  full FQDN and its validated short label (`vmhost`) are registered (a dotted
  FQDN with an unresolved 1-char/localhost-like short label emits an explicit
  short-label SUPPORT warning). The OS hostname is registered before other
  identities and token allocation (including `net-N`/`net-N-host-M`) avoids
  raw token-shaped values (`host-1`, `device-1`, `client-1`, `gw-1`, `net-1`,
  `net-1-host-1`, ...), preventing pseudonym merges and `verification_failed`
  for token-shaped hostnames (covered by a regression matrix); the
  emitted-token skip no longer hides strict OS
  hostname values in redactor/verifier. Registered as known HOST identities
  with strict token boundaries (`[A-Za-z0-9_-]` excluded; whitespace, `:`, `,`,
  `.`, parentheses, `/`, EOL still redact), consistent `host-N` tokens/counters;
  substring words (`my-host`, `host_extra`, `host2`) and service names
  (`eblocker-icap.service` for hostname `eblocker`) are not rewritten; the
  independent verifier checks full+short OS hostname with strict boundary so an
  unredacted prefix fails closed. SHORT stays aggregate-only, DETAIL stays raw
  by design; non-personal syslog service/process names stay literal. Generic
  short hostnames (e.g. `dev`) can over-redact standalone words/paths (e.g.
  `/dev/sda` → `/host-N/sda`) — fail-safe, documented in RUNBOOK. Adds
  validation/fallback/FQDN-short/underscore/token-collision/verifier/SHORT/
  DETAIL tests plus P4 fixture coverage.
- **Diagnostics P4 scanner: fix `bearer_credential` prose false positives (DEFECT-03):**
  `rules.json` no longer flags ordinary prose such as `Basic authentication.`,
  `Basic configuration.`, `Bearer documentation.` or `Basic /usr/share/eblocker/config`:
  `bearer_credential` requires a non-path token start, ≥12 chars, genuine
  case-sensitive entropy (digit or symbol other than hyphen, or ≥2 uppercase
  letters; pure lowercase/hyphenated words are not treated as tokens), and
  excludes prose words only when not continued by credential characters (so
  `Bearer token-abc...`/`auth-token-...` still match) plus sentence-ending
  periods. `authorization_bearer` keeps real header credentials with the same
  prose-continuation rule; `credential_assignment_unredacted` is restored to
  flag weak/default assignments too (`password=changeme`, `API_KEY=example`,
  `secret=value`). JVM `MarkerLeakScanner` loads the same rules; Python and
  JVM prose/positive-credential tests added, P4 profile matrix/export scanner
  passes for SHORT/SUPPORT/DETAIL including DETAIL prose lines.
- **WireGuard Phase 3b provider round-2 review fixes (PR #141):** fixes
  N1–N6. IPv6 guard OUTPUT now filters out IPv4 DNS literals (IPv6 generator
  emits only IPv6 DNS destinations; mixed v4/v6 PROFILE DNS no longer renders
  invalid ip6tables rules/firewall_failed/stale IPv6 rules) and guard DNS
  drops are scoped to UDP/TCP port 53 in both families so non-DNS eBlocker
  traffic to the same IP stays reachable. `vpn_policy_reconfigure` now
  deletes only fwmark rules for the table prefix, preserving provider DNS
  destination rules across route reconciliation (A→B switch cleanup/start and
  VPN Connect route changes); `RoutingController` also clears stale DNS rules
  by explicit route id and `wireguard_provider_routes cleanup_dns_rules`
  restricts deletion to `lookup wireguard<id>` rules in the provider
  priority range. IPv6 QUIC rejection now returns local/on-link/LAN/ULA/
  link-local destinations before rejecting external UDP/443 (parity with
  IPv4 LAN QUIC). `killSwitchConfigured` is derived from the active profile
  (not the A/B guard-needed OR in SWITCHING/double-failure ERROR);
  `guardActive`/`killSwitchActive` still report enforced guard.
  `validate_ipv6_literal` rejects unspecified/loopback DNS literals (`::`/
  `::1`). Adds regression tests: mixed-DNS IPv6 guard render/no-IPv4 rule
  and port-scope tests, real-script `wireguard_provider_routes` +
  `vpn_policy_reconfigure` fake-ip stateful integration sequence covering
  route create/delete, switch-like clear and VPN Connect changes, IPv6 LAN
  QUIC acceptance, N5 status derivation, N6 cleanup table restriction and
  script `::` rejection; docs/RUNBOOK/CHANGELOG/PR body/REPORT corrected.

- **WireGuard Phase 3b provider review fixes (PR #141):** fixes independent
  review B1/H1–H3/M1–M3 and nits. DNS `PROFILE` tunnel routing no longer
  relies on CoreDNS-ignored `bind_host`: destination policy rules
  (`ip -4 rule to <dns>/32` / `ip -6 rule to <dns>/128 lookup <numeric table>`,
  deterministic priorities 1000+id*8+slot) route CoreDNS queries to profile
  DNS servers via the provider table, are refreshed on enable/edits/degraded
  paths and cleared by `wireguard_provider_routes dns-set|dns-clear|clear|
  cleanup` on disable/fail-open/switch/teardown; mixed dual-stack DNS maps
  selected device IPv6 addresses to `wgprovider-<id>-v6` so CoreDNS renders
  and uses both views (provider resolver configs no longer store misleading
  `bind_host` options); guard OUTPUT drops profile DNS server destinations
  fail-closed. `ipv6Blocked` also drops marked eBlocker/Squid IPv6 egress in
  filter OUTPUT while guard is inactive. QUIC/HTTP3 (UDP/443) for
  provider-selected devices (IPv4 + IPv6 MAC/IP) is no longer redirected to
  the unmarked QUIC proxy and is rejected in FORWARD in tunnel/guard/
  `ipv6Blocked` states so clients fall back to TCP/Squid (unselected devices
  unchanged; documented as firewall block/fallback). Dual-stack `FULL_TUNNEL`
  mangle returns for LAN prefixes, eBlocker addresses, loopback, link-local
  and multicast before marking device and tunnel-address DNS traffic
  (on-link LAN IPv6 stays local). Re-enabling an `ERROR`-with-route profile
  reuses/clears the held route and stale table/Squid state instead of
  leaking a new fwmark/table/rule. Double-failure switch ERROR with
  `killSwitch=false` restores the default resolver, removes provider resolver
  config and clears table/DNS rules (no dead tunnel resolver). Runtime-owned
  `DEGRADED`/`ERROR` profile edits refresh device DNS mappings, resolver
  registration/removal, table routes and DNS destination rules. Adds status
  `killSwitchConfigured` (configured flag; `killSwitchActive` remains
  currently-enforced guard), corrects parser message, docs/RUNBOOK/locale
  wording to the implemented mechanisms, and canonical mixed IPv6 helper host
  validation (rejects expanded `::`/`::1`). Adds regression tests: DNS
  destination rule script/routing/service tests, CoreDNS dual-stack view Go
  test, IPv6 marked OUTPUT/QUIC/LAN-return firewall tests, ERROR retry route
  reuse, fail-open double-failure DNS cleanup, DEGRADED/ERROR edit refresh.

- **WireGuard Phase 3b outgoing provider backend (dual-stack, DNS, kill switch, profile switching):**
  completes the developer provider backend (no Vue UI). **Dual-stack IPv6:**
  profile IPv6 addresses/`::/0`/LAN_ONLY/CUSTOM routes are applied via the
  helper (`ip address add` `/32`/`/128`, mixed `AllowedIPs`) and
  `wireguard_provider_routes` (`ip -4`/`ip -6` numeric tables), with
  `TableGeneratorIp6` provider marks, NAT66 `MASQUERADE -o wg1`, `nat OUTPUT
  -o wg1 -j ACCEPT`, IPv6 `provider-guard` and IPv6 preflight gates
  (`ipv6_feature`, `ipv6_forwarding`, `ipv6_nat66`, `ipv6_dns`,
  `ipv6_readiness`); IPv4-only `FULL_TUNNEL` on IPv6-capable networks drops
  selected devices' public IPv6 in ip6tables INPUT/FORWARD and reports
  `ipv6Blocked=true`; enable-time `ipv6_runtime_deferred` and import parser
  code became `ipv6_address_required` where IPv6 AllowedIPs lack an IPv6
  tunnel address. **DNS modes/leak validation:** `EblockerDnsServer` gains
  `wgprovider-<id>` (+ `wgprovider-<id>-v6` for mixed dual-stack DNS) bound
  to the wg1 tunnel address(es), per-device resolver mapping, default
  resolver restoration on disable/fail-open/teardown, resolver attachment
  only after `CONNECTED`, `dns_leak_risk` preflight semantics
  (`FULL_TUNNEL`+`killSwitch`+`DEFAULT` without `acceptDnsLeak=true` hard
  fail; CUSTOM/LAN_ONLY DNS outside CIDRs warn `dns_server_not_routed`) and
  truthful `dnsResolverAttached`/`dnsMode` status. **Health/kill switch:**
  injectable-clock/scheduler health monitor marks `DEGRADED` on stale
  keepalive handshake (>180 s) or missing `wg1`, retries with 5→10→20→40→60 s
  backoff while enabled, keeps guard FORWARD + marked OUTPUT drop
  (Squid HTTP(S) and tunnel-bound DNS fail closed) and tunnel resolver when
  `killSwitch=true`, removes marks/routes/guard/Squid ACL and restores the
  default resolver when `killSwitch=false`, recovers to `CONNECTED` on a
  fresh handshake and reports `guardActive`/`killSwitchActive`/retry
  fields truthfully; explicit disable stays intentional fail-open.
  **Profile switching:** enabling B while A is active enters `SWITCHING`
  with guard for A/B devices when either killSwitch applies, verifies B
  handshake before installing B marks/routes/firewall/Squid/DNS, removes A
  runtime/route/ACL/resolver, and restores A on failure (`profile_switch_failed`)
  or keeps ERROR guard if restore fails; `409 profile_active` is removed.
  Server↔provider race-safe mutual exclusion retained. Adds config keys
  `wireguard.provider.start.timeout.seconds`,
  `wireguard.provider.handshake.timeout.seconds`,
  `wireguard.provider.status.interval.seconds` (config reference 439 keys),
  EN/DE check copy, docs/RUNBOOK updates, and JUnit/shell tests for IPv6
  firewall/NAT66/guard/block, DNS resolver modes/bind hosts, DEGRADED/retry/
  kill-switch, A→B switch/rollback and helper dual-stack validation.
  Capabilities report `phase: "3b"` with all provider backend flags true and
  `deferred: []`. Out of scope/deferred: Provider Vue UI, Phase 3c (#94
  backup contract + VM106 E2E/live drill), Phase 4; no live VM106 run.

- **Diagnostics report: fractional manifest timestamps no longer fail verification (DEFECT-01):**
  every real report job previously ended `FAILED / generation_failed` because
  `generatedAt` is formatted with `ISO_INSTANT` (fractional seconds on a real
  clock, e.g. `2026-12-31T18:36:46.123581517Z`) and the independent residual
  FQDN detector misread the `.123Z`/`.123456789Z` fragment as a hostname, so
  generated-manifest verification threw `Generated diagnostics manifest failed
  safety verification`. The verifier now masks RFC3339/ISO-8601 timestamp spans
  (any fractional digits, `Z` or `±HH:MM` offsets, space or `T` separator) before
  FQDN scanning and rejects pure-numeric / numeric+`Z` last labels as TLD-like
  fragments; real FQDNs/hostnames (including `.localdomain`, digit-containing
  last labels and hosts after `/`) are still detected. The shared free-text
  FQDN heuristic uses the same rule so timestamps in logs are not over-redacted.
  Adds regression tests for timestamp variants, positive host leaks, realistic
  generated metadata (semver, sizes, tokens, UUIDs, IP literals), fractional
  clocks in service and P4 fixture tests across SHORT/SUPPORT/DETAIL, and a
  Python scanner fractional-`generatedAt` test. Manifest timestamp format is
  unchanged (timestamps are legitimate data).
- **WireGuard Phase 3a provider round-2 review fixes (PR #138):** restores
  race-safe server↔provider mutual exclusion without reintroducing the ABBA
  deadlock: the server publishes a volatile transition reservation before
  preflight and re-checks provider activity before `wg0` start; the provider
  re-checks the server mode/reservation after preflight before persisting
  `enabled=true`/starting `wg1`, so exactly one side wins (loser gets 409
  `wireguard_provider_active`/`wireguard_server_active`); deadlock and
  race tests are barrier/latch-based (no sleep reliance). Provider policy
  rule/table cleanup now works on real iproute2: rules are deleted by
  deterministic priority (`vpn_policy_reconfigure --delete-prefs offset id`)
  and `wireguard_provider_routes` uses/flushes numeric table ids
  (101–354 skipping rt_tables-mapped ids such as `openvpn<id>`) instead of
  unreachable names. Imports reject any IPv6 `AllowedIPs` CIDR (including
  dual-stack `LAN_ONLY`) when `Address` has no IPv6 address
  (`ipv6_runtime_deferred`). ERROR-with-guard runtime now follows device
  edits, provider→provider `force` reassignment, routing edits and renames
  (guard inputs/CIDRs/ACL/name updated without tunnel restart); a failed
  `syncConf` after rename reverts both DB and runtime name. Fake-`ip`
  unknown-table-name tests and repeated win/lose concurrency tests added.
  Still Phase 3a only; 3b/3c scope unchanged.

- **WireGuard Phase 3a provider review fixes (PR #138):** fixes independent
  review findings: `squid_reconfigure` now copies `wireguard-provider-*.acl`
  alongside `vpn*.acl` into `/etc/squid` (and Java/factory reset clean the
  installed copy on disable/reset/teardown) so the provider ACL and
  `tcp_outgoing_mark` actually load; server mode is read as a volatile
  snapshot (server→provider lock order only, server provider-active check
  fails closed) removing the ABBA deadlock; disabling an inactive provider
  profile no longer tears down the active tunnel/route/ACL; provider→provider
  `force` device reassignment refreshes the source active profile's Squid
  ACL; deleting the last provider route and boot restore clean stale
  `wireguard<id>` policy rules/tables (cleanup sweeps the shared id pool);
  a failed double restart keeps the previous profile's device ids/CIDRs in
  `ERROR` so `guardActive=true` is truthful (documented: 3a guard covers only
  IPv4 `FORWARD`, Squid HTTP(S) and eBlocker DNS still use WAN); masked
  `presharedKey` without an existing PSK is rejected; importing `::/0`
  without an IPv6 `Address` is rejected (`ipv6_runtime_deferred`); helper
  validates args before installing its cleanup trap and transfer files are
  created 0600 before writing secrets; active renames update status. Adds
  regression tests and docs/RUNBOOK caveats; still Phase 3a scope only.

- **WireGuard Phase 3a outgoing provider core (IPv4, backend):** adds
  developer-gated provider profiles (`WireGuardProviderProfile`/`Peer`,
  DataSource persistence with `@JsonEncrypt` keys, strict 64 KiB JSON model
  validation/canonicalization and secret masking/`clearPresharedKey`), a
  strict wg-quick `.conf` importer (rejects hooks/unknown keys/non-host
  addresses/differing peer AllowedIPs, `ListenPort` warning, secret-free
  preview + commit) and the root helper `wireguard-provider-control`
  (`up/down/syncconf/status-json/delete/genkey`, owner-`icapd` transfer
  files, `wg1.conf` 0600, direct `ip`/`wg` without wg-quick). Adds the
  `WireGuardProviderService` IPv4 state machine (serialized enable,
  preflight, first-handshake ≤15 s verification + rollback, disable as
  intentional fail-open, delete/reset/teardown/boot cleanup), shared fwmark
  allocation and `wireguard<id>` policy tables/rules (`RoutingController`,
  `vpn_policy_reconfigure`, `wireguard_provider_routes`), `TableGeneratorIp4`
  provider marks/OUTPUT mark/`MASQUERADE -o wg1`/`OUTPUT accept`/early
  `provider-guard` chain, Squid provider ACL + `tcp_outgoing_mark`, device
  assignment with Tor/VPN Connect conflict confirmation (`force`) and
  bidirectional server/provider exclusion (`409 wireguard_server_active` /
  `409 wireguard_provider_active`), and the developer API under
  `/api/adminconsole/developer/wireguard/provider/*` (status, profiles,
  import, keypair, routing, devices, enabled, preflight, reset,
  client-config/qrcode with `Cache-Control: no-store`). Phase 3b/3c remain
  deferred and are reported truthfully via status capabilities: IPv6
  provider runtime and fail-closed IPv6 block, DNS resolver modes/leak
  validation/`acceptDnsLeak`, `DEGRADED`/retry/kill-switch policy, profile
  switching `SWITCHING` rollback, #94 backup contract, VM106 E2E and Vue UI.
  Adds `wireguard.provider.command`,
  `wireguard.provider.routes.command` and
  `vpn.iproute2.rttables.provider.prefix` configuration keys, DE/EN locale
  keys and docs. No live VM106 verification in this PR.

- **Diagnostics P3 UI polish (issues #102/#103):** the diagnostics preview now
  localizes every P2 backend warning sentence in DE/EN — including the new
  SUPPORT token/curated-log and post-redaction verification-failed warnings —
  with correct singular/plural forms; unrecognized warnings render verbatim
  as escaped plain text. The redaction summary handles all backend counter
  classes (`url`, `ipv6`, `ipv4`, `net`, `mac`, `bssid`, `email`, `host`,
  `device`, `user`, `ssid`, `serial`, `devid`, `client`, `gateway`, `dns`,
  `resolver`, `list`, `file`, `fields_dropped`) plus `gw`/`ip`/`ip6`/`network`
  aliases in a stable order with DE/EN labels and a raw-key fallback for
  unknown classes. Manifest schema v2 UI types accept optional section
  curation fields (`originalLines`, `includedLines`, `lineLimit`, `curation`;
  not displayed) and `withheld.sectionId`; `verification_failed` and
  unknown withheld reasons are shown textually without ever rendering withheld
  content. Accessibility/mobile polish adds a focusable labelled table scroll
  region, visible focus outlines for preview/done/error headings and ≥44px
  acknowledgement targets on coarse pointers. `settings-diagnostics-privacy`
  tests cover all classes/warnings/schema v2/fallbacks and RUNBOOK §7 is
  updated; no backend changes.
- **Diagnostics anonymization verification harness (issue #103, P4):** adds a
  generated synthetic fixture (`DiagnosticsAnonymizationFixture`, TEST-NET +
  `EBMARK` markers only, no realistic logs/keys), a parameterized
  `DiagnosticsAnonymizationProfileTest` over `SHORT`/`SUPPORT`/`DETAIL`, and
  an in-JVM `MarkerLeakScanner` that both load the single rule file
  `tools/diagnostics-anonymization-scan/rules.json`. The independent
  stdlib-only Python scanner `tools/diagnostics-anonymization-scan/scan_archive.py`
  enforces zip-slip/size guards, byte-wise UTF-8/Latin-1 marker and
  secret-pattern scans, key-file-name checks, manifest schema v2 structure,
  per-entry SHA-256/CRC and section-registry verification, preview-dump
  scanning, and writes JSON + Markdown per-profile reports (non-zero exit on
  any hit/mismatch); Python `unittest` self-tests cover zip-slip, CRC and
  manifest tamper detection. The matrix proves zero marker/secret hits in
  `SHORT`/`SUPPORT` archives and every preview dump, zero secret/key-material
  hits in `DETAIL` (which remains raw PII by design; its README/manifest/no-PII
  entries and entry names are still marker-scanned), SHORT aggregate-only
  summaries, SUPPORT token consistency (`device-1`, `net-N-host-M`), withheld
  manifest correctness, fail-closed unclassified entries, `jobId`-gated
  one-time download and artifact deletion after download/cancel/expiry, and
  exports archives + previews under
  `eblocker-icapserver/target/diagnostics-anonymization` when
  `-Ddiagnostics.export.dir=...` is set. Per-literal fixture/rule coverage
  (full/uppercase/compressed IPv6 forms and all seeded network literals),
  negative leak probes and a key-file-name hit self-test guard against
  scanner-coverage gaps; reports distinguish enforced hits from raw
  informational `DETAIL` occurrences. CI runs fixture export + scanner
  after Maven and uploads the JSON/Markdown scan report; `RUNBOOK.md` §7 and
  `DATA_FLOW.md` document the harness/scanner usage (`docs/DEVELOPER_MODE.md`
  unchanged; no UI code changed).
- **WireGuard Phase 2b Developer UI (Vue, issues #93/#107):** the Developer
  WireGuard tab now matches the Phase 2b backend. FULL shows the dual-stack
  facts (MTU 1280, `dnsPushed=true`, DNS servers `<ula>::1, 10.13.13.1`, ULA
  prefix, server `<ula>::1`, IPv6 tunnel/DNS push/routing capabilities) with
  a truthful no-RDNSS/DHCPv6/RA note; LITE stays IPv4-only (MTU 1420, no DNS
  push, IPv6 leak warning) and AUS gating is unchanged. All Phase 2a copy
  claiming IPv6/DNS deferral is removed. Preflight localizes `ipv6_ula`,
  `ipv6_mtu` and `dns_resolver`, blocks FULL on any hard-gate FAIL, keeps the
  warning confirmation flow and falls back gracefully for legacy check ids.
  The per-peer routing editor accepts IPv4-only, mixed and IPv6-only CUSTOM
  lists (including `::/0`) with backend-mirroring validation and displays
  dual-stack resolved AllowedIPs (`0.0.0.0/0, ::/0`; LAN_ONLY adds
  `fc00::/7`, `fe80::/10`); the LAN_ONLY warning rule is unchanged. Peer
  views show `allowedIp6` and creation announces the `/128`; the endpoint
  editor accepts IPv4, bare/bracketed IPv6 and DNS names with backend
  normalization; `ipv6_prerequisites_missing` and
  `wireguardIpv6PrerequisitesMissing` map to EN/DE messages. Client-config/QR
  download behavior is unchanged and no longer described as IPv4-only in
  Full. DE/EN parity, a11y/mobile and Vitest/Playwright checks extended; no
  backend changes, provider UI, #94 backup or live VM106 IPv6 matrix.

- **Diagnostics P2 follow-up (review #135 fixes):** known discovered
  device/host/SSID/user/identifier values are now replaced and verified even
  when adjacent to `.` `:` `_` `-` punctuation or when they are short/generic
  names (e.g. `guest`, `admin`); FQDN handling covers `.localdomain`, real
  TLDs such as `.network`/`.zip`, digit-containing and numeric last labels,
  and hostnames after `/`; unquoted `SSID <name>` is redacted; malformed or
  deeply nested structured JSON/TSV entries (devices, DNS, tasks, custom
  lists) are withheld fail-closed with `verification_failed` instead of
  free-text fallback; post-redaction verification now uses an independent
  scanner (raw-substring known-value search outside emitted tokens plus
  separately defined PII detectors) and counter/token state rollback is
  atomic; structured CIDR addresses and trailing-dot hostnames use the same
  address/host tokens as free text. Regression/probe tests and docs updated.
- **Diagnostics: redaction/anonymization engine for Short report and Support (issues #102/#103, P2 backend):**
  `SHORT` and `SUPPORT` now emit real redacted/pseudonymized reports instead
  of fail-closed `pending_redaction` withholding. Adds a server-side
  redaction engine with structured JSON/TSV field sanitizers (unknown fields
  dropped and counted) and ordered free-text passes for URLs, IPv6 (compressed,
  expanded, mixed-case, bracketed, zone, IPv4-mapped, NAT64, CIDR), IPv4,
  MAC/BSSID, e-mail, SSIDs, hostnames/FQDNs, usernames and registration/device
  identifiers. One in-memory registry per report gives deterministic,
  first-appearance-consistent tokens (`device-1`, `host-1`, `user-1`, ...;
  IPv4/IPv6 subnet grouping per Q4 as `net-N-host-M`, network/CIDR addresses
  as `net-N/prefix`; admin client/gateway/DNS roles as `client-1`/`gw-1`/
  `dns-1`; literals such as `127.0.0.1`, `255.255.255.0`, `::`, `::1` kept).
  `SHORT` emits real summaries for status, DNS, tasks, devices, firewall,
  events, custom lists and logs; `SUPPORT` includes all known redacted
  sections (status, devices, DNS, firewall, DHCP leases, device properties,
  registration, tasks, events, custom lists, logs) while withholding sysstat,
  non-text apt archives, key material and unknown entries. Support logs are
  curated to at most 500 lines per file (Q3: tail, plus WARN/ERROR lines for
  system log/journal up to the same cap; secret-touched lines dropped and
  counted) with curation metadata (`originalLines`, `includedLines`,
  `lineLimit`, `curation`) in manifest sections. Post-redaction verification
  re-runs SecretGuard and scans for residual PII patterns and known collected
  values; failing sections are withheld as `verification_failed` fail-closed
  without content/counters, and generated README/manifest/snippets are
  verified too. Manifest schema version bumps to 2, adds the `net` and
  `fields_dropped` counters and all class counters (zeros included);
  README/pseudonym/verification/curation docs updated; DE/EN locale keys
  added for new redaction classes, `WITHHELD_REASON.VERIFICATION_FAILED` and
  new server warnings (SUPPORT copy updated; two new warning sentences render
  verbatim until a UI touch-up). SecretGuard additionally covers
  device/license credentials and Basic auth. P3 detail polish/cleanup and P4
  (#103 scanner/CI harness) remain follow-ups.

- **WireGuard Phase 2b Full IPv6 tunnel + DNS push backend (issues #93/#107):**
  Full now runs the dual-stack server: per-install ULA `/64` in
  `/etc/wireguard/wg0.ip6` (`fd00::/8`, helper-generated once, canonical
  validation, no LAN-prefix overlap), server `<ula>::1/64`, deterministic
  per-peer `allowedIp6` (`<ula>::n/128` matching `10.13.13.n/32`), dual-stack
  `wg0` config with `MTU = 1280` and helper `ipv4|dual` modes, `accept_ra=0`
  /`autoconf=0`/`use_tempaddr=0`, and backfill of existing Full peers.
  Full preflight hard-gates IPv6 feature, global IPv6 on eth0, IPv6
  forwarding, ip6tables NAT66, enabled/reachable eBlocker DNS and valid ULA
  (replacing the confirmable `ipv6_tunnel_deferred` warning); Lite remains
  IPv4-only with the IPv6 leak warning. `LITE ↔ FULL` re-syncs runtime
  peers/interface (brief helper restart); Full boot without prerequisites
  fails closed (`ipv6_prerequisites_missing`, keys/ULA kept); downgrade to
  Lite removes IPv6 runtime/firewall state while keeping stored IPv6/routing
  fields inactive. Client configs in Full render IPv6 Address/AllowedIPs
  (`0.0.0.0/0, ::/0`; `LAN_ONLY` `fc00::/7, fe80::/10`; mixed/IPv6-only
  `CUSTOM` now valid), `MTU = 1280` and `DNS = <ula>::1, 10.13.13.1` for
  `FULL_TUNNEL` only while DNS is enabled; Lite renders IPv4 only with no
  DNS/MTU/IPv6. Endpoint validation/rendering supports IPv6 literals
  (`[addr]:51820`, bracketed or bare input normalized). Firewall:
  `TableGeneratorIp4` adds wg0 DNS DNAT to `10.13.13.1:5300`;
  `TableGeneratorIp6` adds Full-only wg0 DNS DNAT to `<ula>::1:5300`, NAT66
  `-s <ula>::/64 -o eth0` MASQUERADE, UDP/51820 INPUT allow with TCP/51820
  rejected, FORWARD whitelist (`2000::/3` per peer, `allowLanAccess`
  `fc00::/7`/`fe80::/10`, default reject; invalid ULA fails closed) after
  DoT/DoQ rejects; Lite/AUS leave ip6tables without WG rules. DNS per-device
  mapping (`EblockerDnsServer`) registers bound peer IPv4+IPv6 addresses for
  the device resolver/filter sets and includes unbound peers in the default
  filtered peer set, refreshed on peer changes/wipe. Status exposes
  `mtu`/`dnsPushed`/`dnsServers`/`ipv6.prefix` and
  `capabilities.ipv6Tunnel/dnsPush` (FULL), persists ULA/IPv6 state in
  DataSource and wipes it on reset/deactivation/factory reset/restore; DE/EN
  check labels and docs updated. Backend-only change (the Vue 2b UI is the
  separate entry above); no provider, #94 backup provider or Device/User
  authorization; live IPv6/NAT66/CoreDNS/MTU matrix is QA scope.

- **Backup restore: system users with custom profiles (issue #129):** importing a
  v7 backup no longer fails with HTTP 500 `adminconsole.config_backup.error.import_failure`
  when a system/built-in user (e.g. `Parent/Eltern`) is assigned to a custom
  profile, or when a non-system user is still assigned to an online device.
  Restore now detaches non-system users from remaining devices (temporarily
  updating device user references) before deleting users, resets system users
  referencing custom profiles to a built-in profile before deleting those
  profiles, restores system users with their backed-up profile mapping
  (including built-in default profile updates), and removes obsolete system
  users after devices reference the restored users. Backup contents are
  validated before any mutation; no device is deleted before users and
  profiles have been restored, and complete device creation/update/deletion
  only runs after user/profile restore succeeded, so the previous device loss
  (devices already deleted before the failure) is avoided. The Redis-backed
  data store has no cross-entity transaction: unexpected storage failures
  during user/profile replacement can still leave user/profile state partially
  restored and device user references detached, but no device is deleted.
  Adds regression tests for the online-device/user case, the system-user custom
  profile roundtrip with built-in profile updates, and invalid-backup safety.
- **WireGuard Developer API controller injection fix:** `WireGuardServerController`
  is now injected into its proxy controller at startup like the other REST
  controllers, so all `/api/adminconsole/developer/wireguard/*` routes (Phase 1
  status/mode/preflight/endpoint/peers/client-config/qrcode/reset and Phase 2a
  per-peer routing) reach the real controller. Previously every route returned
  HTTP 503 `Controller method … not yet available` in installed builds, and
  the Developer WireGuard tab was redirected to standby. Adds a regression
  test that checks every controller wrapped in `EblockerModule` receives an
  implementation from `EblockerServerApp.doInjectRESTController()` and
  verifies HTTP-level WireGuard route dispatch returns 403 instead of 503
  when Developer Mode is inactive.
- **Diagnostics: report profiles and preview before download (issues #102/#103, P1 UI):**
  the diagnostics page now defaults to the **Short report** (Kurzbericht)
  profile on every visit and offers Support and Local detail analysis as
  native radio cards with included/not-included summaries; the local detail
  analysis shows a persistent raw-data warning and requires an explicit
  acknowledgement before generation. Creating a report (`POST
  /api/adminconsole/diagnostics/report` with `{profile}`) shows a progress
  state with cancel (`DELETE`) and polls the status until `FINISHED`, then
  loads the server-redacted preview (`GET .../preview`) with profile/scope,
  archive size, entry count, timestamp, copyable `manifestSha256`, redaction
  counts, withheld count, secret-excluded count, a captioned file table
  (path, size, text status, redactions, withheld reason), plain-text `<pre>`
  snippets and warnings. Downloads happen only after an explicit confirmation
  dialog via `GET .../download?jobId=...` (one-time artifact), never
  automatically; cancelling or leaving the page deletes the job and discards
  preview data, and a new report always starts with Short report. Profile
  selection is not persisted and there are no upload or share controls.
  DE/EN strings added.
- **WireGuard Phase 2a Full mode and routing editor UI (issues #93/#107):**
  the Developer WireGuard tab now supports `AUS`/`LITE`/`FULL` with the
  existing preflight/confirmation flow (`FULL` runs the FULL preflight,
  confirms warnings and sends `confirmWarnings=true`; `FULL -> LITE` and
  `FULL -> AUS` use dedicated confirmations; `wireguardModeSwitchFailed` and
  invalid-mode errors show a mapped error and reconcile status with no
  optimistic state). Status shows FULL distinctly with Phase 2a
  facts/capabilities (API phase 2, MTU 1420, DNS not pushed, empty DNS
  servers, IPv6 tunnel and DNS push deferred to Phase 2b, `routingApi`).
  A FULL-only per-peer routing editor (hidden when `capabilities.routingApi`
  is false; LITE shows a hint) offers `FULL_TUNNEL` / `LAN_ONLY` / `CUSTOM`
  with a multiline IPv4/IPv6 CIDR textarea whose UX validation mirrors the
  backend (canonical form, dedup, <=64 entries, <=4096 chars, >=1 IPv4 CIDR
  in 2a), maps `wireguardInvalidTunnelMode` / `wireguardInvalidCustomRoutes`
  / offline errors, keeps drafts on failure with retry and no optimistic
  state, shows `resolvedAllowedIps`, warns for `LAN_ONLY` without
  `allowLanAccess`, explains IPv6 inertness and that routing changes do not
  restart `wg0`. `IPV6_TUNNEL_DEFERRED` preflight check localized; DE/EN
  parity incl. placeholders; AUS gating unchanged. A persisted FULL mode
  that is not running (`enabled:false`, e.g. `boot_start_failed`) is shown
  as "Full mode is selected, but not running" rather than active, and
  FULL→LITE uses the normal LITE preflight/confirmation flow with
  `confirmWarnings=true` instead of the running-only downgrade fast path;
  routing saves in flight lock mode controls and late results/errors after
  a mode change are ignored; the preflight target note follows the
  displayed report until re-run. No Phase 2b/3 controls (no DNS push
  toggle, MTU 1280 or provider tab).
- **WireGuard Phase 1 Server Lite backend/helper/firewall/API (issues #93/#107):**
  developer-only WireGuard server experiment (`AUS` / `LITE`, IPv4-only) with
  a persisted experiment mode file, peers/endpoint in the DataSource
  (`@JsonEncrypt` for peer private/preshared keys), root helper
  `wireguard-server-control` (key/peer transfer-file validation under
  `/opt/eblocker-icap/tmp`, `/etc/wireguard` 0700/0600, status JSON with
  module/tool flags, no key logging), `wireguard-tools` dependency, systemd
  `/etc/wireguard` writable path and factory-reset/backup-restore/Developer
  Mode teardown gates. IPv4 firewall integration adds UDP/51820 INPUT allow,
  NAT44 for `10.13.13.0/24` independent of masquerade, per-peer
  `allowLanAccess` rules with canonical address validation and safe default
  deny; IPv6 generators get no WireGuard rules in Lite. Developer API under
  `/api/adminconsole/developer/wireguard` (`status`, `mode`, `preflight`,
  `endpoint`, `peers`, `lan-access`, `client-config`/`qrcode` with
  `Cache-Control: no-store`, `reset`; routing returns 404 in Lite) is
  admin-authenticated and requires active Developer Mode; preflight/status
  surface IPv6 facts and the Lite IPv6 leak warning; OpenVPN Mobile active
  blocks enabling with 409 `openvpn_server_active`; AUS rejects
  endpoint/peer/LAN/client-config/qrcode with 409 `wireguardModeInactive`;
  start/disable/teardown roll back on failures (including firewall apply
  failures propagated through `NetworkStateMachine.updateFirewall`) and
  Developer Mode deactivation is re-checked under the transition lock.
  Phase 1 excludes per-peer routing (`FULL`), IPv6 tunnel/DNS, provider mode,
  #94 backup and Device/User authorization.
- **WireGuard Phase 2a Full mode IPv4 routing backend (issues #93/#107):**
  experiment mode `FULL` is now supported (`AUS ⇄ LITE ⇄ FULL`) on the same
  IPv4 `wg0` runtime as Lite; `FULL` exposes the per-peer routing API
  `PUT /api/adminconsole/developer/wireguard/peers/{id}/routing`
  (`FULL_TUNNEL` / `LAN_ONLY` / `CUSTOM`) and returns 404 in `LITE`/`AUS`.
  Adds `Ipv4Cidr`/`Ipv6Cidr` value objects, `WireGuardCustomRouteValidator`
  (mixed canonical IPv4/IPv6 CIDRs, stable-order dedup, `::/0` accepted,
  ≤64 entries, ≤4096 input chars, at least one IPv4 CIDR in 2a) and
  `WireGuardClientRouteResolver` (FULL_TUNNEL `0.0.0.0/0`, LAN_ONLY static
  private/link-local set, CUSTOM IPv4 routes, invalid legacy policies fall
  back to FULL_TUNNEL; IPv6 route parts prepared and inert until 2b).
  Routing changes persist only client policy and never restart `wg0`, sync
  server peers or refresh the firewall; `FULL -> LITE` switches modes
  without restart, keeps stored policies inactive and renders
  `0.0.0.0/0`. Peer views expose `resolvedAllowedIps`; status exposes
  `capabilities.routingApi` (FULL only), `phase:2`, `mtu:1420`,
  `dnsPushed:false`, `dnsServers:[]`; preflight adds
  `ipv6_tunnel_deferred` (`WARN`, confirmable) and keeps IPv6 checks
  read-only; boot/teardown/rollback/OpenVPN conflict/Developer gating and
  IPv4 firewall semantics match Phase 1 (no IPv6 WG rules). New DE/EN
  locale keys for `wireguardInvalidTunnelMode`,
  `wireguardInvalidCustomRoutes`, `wireguardModeSwitchFailed` and
  `IPV6_TUNNEL_DEFERRED`. Phase 2a excludes the Vue Full/routing editor
  (follow-up), IPv6 tunnel/ULA/NAT66/DNS push (2b), provider (3), #94 backup
  and Device/User authorization.
- **WireGuard Phase 1 Server Lite Developer UI (issues #93/#107):** new
  **WireGuard** tab in the developer-only Developer page
  (`DeveloperWireGuardTab.vue`), gated by Developer Mode with a dedicated
  inactive state (no API calls while inactive and a gating alert on 403).
  The tab covers the IPv4-only Lite experiment: `AUS` / `LITE` mode switch
  with a preflight panel (read-only checks incl. IPv6 facts, textual
  PASS/WARN/FAIL labels, re-run, blocked/conflict handling), explicit
  confirmation dialogs with a persistent IPv6 leak warning, 409 mode
  conflicts (e.g. OpenVPN Mobile active) shown without optimistic state,
  server endpoint editor (`FIXED_IP` / `DYN_DNS` / `EBLOCKER_DYN_DNS`,
  fixed UDP 51820), peer list with public key, handshake/RX/TX telemetry,
  create/delete with confirmation, per-peer LAN access toggle, and AUS
  gating aligned with the API: while the experiment is Off (AUS) the gated
  endpoint/peer/LAN/config/QR endpoints are not called and a hint asks to
  enable Lite first (stale 409 `wireguardModeInactive` responses are reconciled via status refresh),
  on-demand client-config blob download (`wireguard-<id>.conf`) and QR code
  display with a private-key warning, focus handling and object-URL
  revocation (never logged or kept in state/DOM), and a confirmed
  reset/teardown danger zone. Loading, empty, error/retry, offline and
  unavailable states cover status, preflight, endpoint, peers and reset.
  No routing editor, IPv6 tunnel/DNS controls, provider sub-tab, device
  authorization, backup or dashboard card in Phase 1. DE/EN strings added
  with parity.
- **Diagnostics report privacy profiles, preview flow and SecretGuard backend
  (issue #102/#103, P1):** diagnostics reports now support three
  scope/anonymization presets (`SHORT` default = `MINIMAL`/`AGGREGATE`,
  `SUPPORT` = `EXTENDED`/`PSEUDONYMIZE`, `DETAIL` = `FULL`/`NONE` plus
  always-on SecretGuard) with a fixed section registry that withholds
  unknown entries fail-closed in `SHORT`/`SUPPORT`. The backend runs jobs
  with an unguessable `jobId` in a single slot, 15-minute expiry, restrictive
  temp permissions (`0700` dirs / `0600` files under `tmpDir`), one-time
  download deletion, cancel (`DELETE`), and exposes
  `GET /api/adminconsole/diagnostics/preview` returning a safe manifest
  (`sections` statuses/SHA-256, withheld entries + reasons, redaction counts,
  `manifestSha256`), warnings and snippets (≤20 lines/2 KiB, never raw)
  before download. `POST /report` accepts `{"profile":"…"}` (`202`; old
  body-less POST defaults to `SHORT`; invalid profile `400`) and
  `GET /download?jobId=…` returns `application/zip` only for the matching
  finished job (`404`/`409` otherwise; no "download last report" shortcut).
  Archives gain `README.txt` and `manifest.json`. `SecretGuard` removes PEM/
  static key blocks, Bearer tokens, JWTs, credential/PSK/license fields, the
  system token and key-material files (`*.key`, `*.pem`, `*.p12`,
  `*-key.txt`) in every profile including `DETAIL`. In this P1 backend phase
  `SHORT`/`SUPPORT` fail closed: sections pending the P2 redaction engine are
  withheld (`pending_redaction`/`withheld`), `SHORT` emits only safe
  aggregate summaries where trivially available (devices, firewall,
  custom-list findings, events, log counts) plus `network-packet-info.log`
  and `netty-pool.txt`; `DETAIL` includes raw non-secret entries and marks
  unknown entries `UNCLASSIFIED`. Admin JWT authentication is unchanged; no
  upload/telemetry or new unauthenticated/static routes. Tests cover the
  profile/preset model, section registry, SecretGuard classes, job lifecycle
  (conflict/cancel/expiry/one-time download/wrong jobId), fail-closed
  archives, preview safety, manifest/zip integrity, log hygiene and route
  authorization. UI preview step follows in the parallel frontend PR.
- **Backup: encrypt OpenVPN client configuration in v7 archives (issue #121):**
  the v7 backup password now protects the complete OpenVPN client
  configuration (`OpenVpnClientBackup.configuration` with `@JsonEncrypt`:
  `sourceConfig`, parsed `userOptions` and `inlinedContentByName`) in
  addition to login passwords and external profile files, using the existing
  AES-256-GCM per-value encryption inside the HMAC-authenticated archive.
  Export refuses to run without an encryption service, and plaintext
  configuration objects from older v5/v6/v7 archives remain importable
  because the crypto deserializer falls back to normal parsing for
  non-ciphertext object values. `includeKeys=false` still requires the
  password, verifies the archive and skips the OpenVPN client provider with
  the existing `NO_PASSWORD_OPENVPN_CLIENTS_NOT_IMPORTED` warning without
  parsing encrypted payloads. Help center, page help, DE/EN locale texts and
  `RUNBOOK.md` §4/§9 now state accurately which values are encrypted and
  which settings remain plaintext JSON; DE/EN UI tests updated.
- **Help: contextual right-side overlay on every page (issue #89):** built-in
  help now opens as a right-anchored drawer (`min(560px, 92vw)`, full height,
  slide-in 200 ms / backdrop fade 150 ms, disabled for
  `prefers-reduced-motion`) on desktop and fullscreen with safe-area insets
  on phones, backed by a reusable `SideOverlay` (fixed overlay + backdrop,
  `role="dialog"`, `aria-modal`, focus trap, Escape/backdrop/close,
  focus return and scroll lock with scrollbar-gutter compensation). The page
  stays mounted as a sibling, so search filters, forms and scroll position
  survive opening and closing; a route change closes the overlay without
  restoring the old scroll offset. The toolbar gains a visible `?` button
  (“Hilfe zu dieser Seite” / “Help for this page”) on all content pages; the
  hamburger menu item opens the same overlay and the button is hidden on
  auth/system-flow routes. New `helpContext.ts` maps every route to a help
  topic (unknown content routes fall back to `overview`; auth/system routes
  return `null`), with the page label shown as “Hilfe zu …”. The overlay
  starts on the route topic, keeps an internal topic history with a “Zurück”
  button (hidden at the route topic), clears search when switching topics,
  keeps search, quick answers, sidebar, related topics and the offline hint,
  announces result counts/article headings with `aria-live="polite"`, focuses
  the heading on open and exposes a mobile “Themen” disclosure. Inline help
  icons (and inline help buttons) now open this contextual overlay for their
  mapped topic, keeping the legacy rich-text dialog only as an unmapped
  fallback. DE/EN strings added.
- **Devices: saved list views and compact toolbar (issue #87):** the device
  list toolbar now groups a view selector (presets Compact, Network, Family
  for FAM licences, All and a single editable Custom view with an optional
  name of up to 40 characters, default “Benutzerdefiniert”), a Columns panel
  with the nine column checkboxes, search, an Export dropdown (CSV/TSV/XLSX),
  Refresh and Edit. Views are stored per browser in
  `eblocker.settings.devices.views.v2` (`{version:2, activeView, draft,
  custom:{name, columns}}`); existing `columns.v1` choices are migrated once
  (subset → Custom, all-true/absent/malformed → All) and the legacy key is
  kept. Toggling a column in a built-in view switches to Custom without
  mutating presets, unsaved changes are marked “Nicht gespeichert”, switching
  away asks before discarding, and Escape/outside click restore the snapshot
  taken on open with focus returning to the trigger. “Speichern”, “Verwerfen”
  and “Standard wiederherstellen” (All + default Custom columns) sit in the
  Columns panel, with a polite live-region confirmation after saving. The
  identifier rule now counts the device name alongside IPv4/IPv6: the last
  visible identifier is `aria-disabled` with a tooltip, while both IP columns
  may be hidden when the name is visible (the mobile fallback remains).
  Menus and checkboxes support arrow-key/Enter/Space/Escape operation, panels
  scroll internally (`max-height: min(70dvh, 520px)`), touch targets are
  ≥44 px on phones, and Export stays available and always exports all devices
  regardless of search, view, columns or edit mode. DE/EN strings added.
- **Help: backup scope, paths, certificates/password and restore explained
  (issue #90):** the System → Backup page help and the inline help-center
  topic “Backup and restore” (DE/EN) now replace the obsolete HTTPS
  trusted-apps one-liner with the actual scope: every current v7 export
  contains the complete configuration with no per-area selection (HTTPS
  CA/renewal CA, enabled state and trusted apps/websites; users, profiles,
  device records incl. saved IP addresses/online status/last-seen and device
  settings, dashboard, custom domain filters and custom parental-control
  lists; blockers, user-defined blockers, element-hiding rules, HTTPS Shield
  and VirusTotal API key; Tor exit countries; eBlocker Mobile OpenVPN server
  and VPN client profiles; registration/licence data when present; DNS incl.
  resolvers, local records and local zones; general settings incl. admin
  password hash; network incl. IPv6 router advertisements and privacy
  extensions). Documented exclusions (central domain rules, local licence
  entitlement, runtime data/caches/recordings) and that saved device IPs are
  stored in the backup but not applied on restore (devices are rediscovered).
  Describes both paths (file download/import and FAT32/exFAT USB stick with
  `eblocker-config.eblcfg`, removal prompt and fresh-install boot restore
  without automatic unmount), the backup password as the only password for
  certificates/selected secrets (no separate certificate password; mandatory
  for v6/v7 even when `includeKeys=false`; not the admin password;
  unrecoverable), that v7 authenticates the whole archive but encrypts only
  selected secrets (most other settings are plaintext JSON, documented as
  known limitation),
  restore/reboot/re-login and passwordless-backup semantics, supported
  versions (v7 current, v6 readable, legacy v1–v5 with warning + explicit
  confirmation and per-version scope), and factory-reset verification
  requirements. Added DE/EN page-help paragraphs P2/P3, clarified the
  include-keys label and added the missing DE/EN
  `NO_PASSWORD_CONSOLE_PASSWORD_NOT_IMPORTED` warning text; recorded the
  user-facing scope in `docs/RUNBOOK.md`. Added Vitest coverage for the DE/EN
  scope, version and page-help text. Verification: Vitest 794/794 in 67
  files, `vue-tsc`, settings SPA build; DE/EN locale parity 3179/3179 keys,
  JSON parse and markdown links clean.
- **Diagnostics/statistics/device analysis foundation (P0, issues #92/#95/#98/#99):**
  landed the shared analysis-context and diagnostic-run foundation from the
  diagnostics design without exposing the hub UI, recorder, Tor probes or
  device-analysis execution yet. Backend `AnalysisWindow` resolves presets
  `15m|1h|6h|24h|7d` or custom `from`/`to`, comparisons
  `none|previous|sameTimeYesterday|sameTimeLastWeek`, units
  `auto|minute|hour|day` with `bucketSeconds >= range/240` for `auto`, clamps
  to capture start/now, validates `deviceId` and returns the context echo
  (`from`, `to`, `compareFrom`, `compareTo`, `bucketSeconds`, `timezone`,
  `deviceId`, `captureStart`, `bootTime`, `scope`). `DiagnosticToolRegistry`
  registers `DEVICE_ANALYSIS` (30 min, one per device) and `TOR_PROBE`
  (60 s) as `developerMode`-gated descriptors with cancel support.
  `DiagnosticRunService` implements `PENDING -> RUNNING ->
  COMPLETED|FAILED|CANCELLED|EXPIRED|INTERRUPTED`, `run-…` ids, at most two
  concurrent active runs (configurable), one `DEVICE_ANALYSIS` per device,
  HTTP `409` with active run id, Redis keys `analysis:run:{id}` and index
  `analysis:runs`, 1 h finished-run TTL (configurable, max 24 h), startup
  interruption recovery, scheduled cleanup, Developer Mode deactivation
  cleanup and audit lines (start/end/cancel with admin actor ids, tool,
  device, run id; no content, origin URL or client IP). New admin endpoints
  under `/api/adminconsole/diagnostic-tools/{tools,runs,runs/{id},...}`
  require an authenticated admin session and active Developer Mode;
  `origin.url`/`returnTo` must be relative without scheme, host or `..`.
  Frontend adds the plain Vue 3.5 `analysisContext` store
  (`settings/services/analysisContext.ts`) with URL/`RouteMatch.query`
  hydration, `history.replaceState` mirroring, per-scope `sessionStorage`
  (`statistics`, `doctor`, `device-analysis`), explicit reset, preserved
  unsupported URL fields marked "nicht verfügbar", safe `returnTo`
  validation and `openInDoctor(tool, context)` deep links without
  auto-start. Still out of scope for later phases: hub UI, event recorder,
  Tor status/probes, device-analysis UI/execution, temporary exceptions and
  report changes.
- **Device list: mobile identifier and independent IP columns (#88):** the name
  column now counts as a device identifier, so both IP columns can be hidden
  on desktop while the name stays visible; hiding the last remaining of name,
  IPv4 and IPv6 is still prevented and selections without any identifier fall
  back to showing the name. On small screens the name is always visible, or a
  readable fallback identifier (name, vendor with address, hostname, MAC or
  device id) is shown when the name column is hidden.
- **HTTPS communication failures: paginated, sortable tables (#100):** both the
  suggested trusted apps and suggested trusted websites tables filter and sort
  across all recorded entries before showing 15 rows per page by default, with
  15/30/50/100 row choices, a hit-count range, previous/next paging and a
  sticky header inside the scrollable table. Both searches remain independent
  and reset their table to page 1; bulk selection and actions only consider
  checked targets visible on the current page, preserving the confirmed-save
  and retry behavior for suggested apps. The tables also show an empty row
  when no entries match.
- **DNS: resolver statistics in context and mobile server metrics (#85):** the
  "Open resolver statistics" action on the DNS status page now scrolls to and
  focuses the existing inline resolver statistics heading (respecting reduced
  motion) instead of navigating to the server list. The DNS server list keeps
  all measurements on small screens: response time and reliability are no
  longer hidden at 390 px, and compact mobile cards replace the table below
  600 px without horizontal page scrolling.
- **Parental controls – fragFINN list labelled as search-helper whitelist
  (#91):** filter list ID 10 (`fragfinn`) and built-in profile 7 no longer
  claim a curated positive list of ~12,000 child-friendly pages. List name,
  descriptions, profile name/description, dashboard labels, bundled help and
  legacy help articles (DE/EN) now state that only the five technical search
  helper domains (`cse.google.com`, `googleapis.com`, `www.googleapis.com`,
  `www.google.com`, `duckduckgo.com`) are whitelisted; unknown targets and
  direct access to other sites stay blocked. IDs, profile binding and the
  shipped whitelist are unchanged; the unused legacy `FragFinnProvider` feed
  integration stays unconfigured because the former XML feed returns HTTP 404
  and no rights-cleared export is available. Added list-config,
  blocking-service, migration-ID and locale/help consistency tests.
- **Dashboard – SSL background check without CA (#86):** the HTTPS card
  only runs the background certificate test when a device and at least one
  CA certificate with a valid serial number are available, checks the
  current and renewal CA separately, and never posts `/ssl/test/undefined`.
  The dashboard SSL status only sets `executeSslBackgroundCheck` when a CA
  certificate exists, and `POST /ssl/test/{serialNumber}` now rejects
  missing, empty, `undefined`, malformed or non-positive serial numbers
  with HTTP 400 instead of 500. Added controller and dashboard/Vitest
  regression tests for zero, one and two CAs and invalid serial headers.
- **Updater: automatic updates deferred during sustained traffic (issue #80):**
  automatic/timer-triggered updates (`updates-start-automatic` marker) now wait
  for a quiet receive period before installing: 5 s samples from
  `/proc/net/dev` over non-virtual interfaces (loopback, veth/docker/br-/tun/
  tap/wg/tailscale/virbr/cni/flannel/kube/podman/dummy/zt excluded), active
  traffic >= 8 KiB/s (default `EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=8`, 64
  kbit/s, covering typical 128–192 kbit/s audio streams) resets a 30 s quiet
  window, bounded to 900 s max wait; counter decrease resets the window and
  missing counters/empty/list-only plans proceed immediately. Manual UI/API
  updates use `updates-start` (clear the marker) and install immediately
  without waiting. Environment settings live in
  `/etc/default/eblocker-updater` (`EnvironmentFile=-/etc/default/eblocker-updater`):
  `EBLOCKER_QUIET_UPDATE`, `EBLOCKER_QUIET_UPDATE_MAX_WAIT`,
  `EBLOCKER_QUIET_UPDATE_WINDOW`, `EBLOCKER_QUIET_UPDATE_INTERVAL`,
  `EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB`. All env values are bounded to
  `1..86400` with overflow-safe validation/fallback. `DebianUpdater` captures
  all `Update:` status lines and install progress lines; the Updating view
  derives the wait state from the ordered lines: it shows a localized waiting
  status plus reason only while waiting and restores install progress once a
  proceed/limit/manual/install line follows (no sticky wait state). A running
  automatic wait can be preempted by a manual `updates-start` via
  `/run/eblocker-updater-now` (checked each sample). The automatic marker is
  consumed before `apt-get update`/plan simulation and cleaned up on failure
  paths. `/etc/default/eblocker-updater` is shipped as a dpkg conffile so
  admin edits survive package upgrades. The removal guard logs the full plan
  on refusal. Tests: deterministic fake-clock `test-quiet-network.sh` (23
  scenarios incl. parser fixtures, threshold boundaries, rollover,
  late/missing counters, sleep failure, list/empty plans, manual
  bypass/preemption, disabled opt-out, overflow env, marker cleanup on
  failure, 100× repeat) and extended `test-install-eblocker-updates.sh`
  (incl. jdeb conffile config), both run by `verify.yml` whose package check
  also verifies the deb `conffiles`; documented in `docs/RUNBOOK.md`,
  `tests/README.md` and `docs/configuration-reference.md` (427 keys).
- **Backup/restore and factory-reset follow-ups (PR #77; commits `608afe95`,
  `872d7a89`, `95387612`, `1002630b`, `6f4a8361`, `decb6a9c` and review-fix
  commits):**
  - **Factory reset proof:** export verification allows only the informational
    `LICENSE_LOCAL_ONLY_NOT_BACKED_UP` notice; all other export warnings still
    block. Blockers are fingerprinted without volatile refresh metadata
    (`lastUpdate`, `updateStatus`), so running/failed list refreshes do not
    block reset while `enabled`, rules, contents and settings still do.
    Cancelling the reset/dialog or changing the selected file revokes the
    server-side one-time token via `POST
    /api/adminconsole/factoryreset/cancel` (unused tokens also expire after
    five minutes).
  - **Network backup/restore:** `NetworkConfiguration` carries
    `privacyExtensionsEnabled` (export/restore; legacy archives preserve the
    target value), automatic backups without a gateway preserve the target
    gateway, and `apply_network_configuration` validates the staged resolver
    (IPv4/IPv6 nameserver lines, empty list) before touching
    `/etc/network/interfaces`, updates the existing `/etc/resolv.conf` in place
    under `ProtectSystem=strict` with verified rollback, owner/mode restore and
    safe creation of a missing target, and never writes `nameserver null`.
  - **USB restore UI:** drive-status errors are retried instead of treating the
    drive as removed, import completion survives re-login (including blocked
    `sessionStorage`), and the public CA certificate endpoints return the CA
    during pending device rediscovery without auto-enabling SSL for unknown
    clients; unexpected session errors still propagate.
  - **Tests/docs:** sandboxed CI regression test for
    `apply_network_configuration` (`tests/ci/test-apply-network-configuration.sh`),
    additional backend/UI tests for IPv6/null resolver input, blocker refresh
    fingerprinting, reset token revocation and CA download, plus
    `docs/RUNBOOK.md` and `docs/LOCAL_LICENSE.md` updates.
- **HTTPS exception apps – visible selection and confirmed saving (PR #104;
  commits `c4df2360`, `054bbd6a`):** the bulk activation action on the HTTPS
  exceptions page (`SslFailsPage`) now only includes visible, checked and
  still inactive apps from the current filtered list, leaving hidden or
  already-enabled entries untouched. Saving waits for the per-app PUT
  confirmation before marking an app enabled, reports failures through
  localized error notifications, keeps failed entries selected for retry, and
  ignores repeated clicks while a save is in progress. Added Vitest regression
  tests for the filtered-selection and failure/retry behavior.

## [4.6.14] - 2026-12-31

- **Hotfix – device list export over the real HTTP server (4.6.13 regression
  DEFECT-1; PR #78, feature commit `0878e9ee`, merge
  `3da3eaf69ecaac2ae64a1a9428bad10283d11ec3`; PR Verify `52948492753` success,
  main Verify `52949209945` success):** `GET
  /api/adminconsole/devices/export?type=csv|tsv|xlsx` (and without `type`,
  default CSV) works again over the real HTTP interface for all three formats.
  **Root cause:** `Request.parseQueryString()` copied every query parameter
  into request headers and `WebServer.negotiateResponseMediaType()` reserves
  the `format` header/parameter, rejecting non-`json` values with HTTP 400
  before the controller ran; the export route was also registered without
  `.noSerialization()`, so even without `format` the returned Netty `ByteBuf`
  was passed to Jackson and failed with HTTP 500 (document nesting depth
  exceeded). PR #70 unit tests had mocked the request/fetch layer and missed
  both. **Fix:** the route now uses `.noSerialization()` (raw response like
  the other download routes) and the export format uses the non-conflicting
  `type` query parameter (`type=csv|tsv|xlsx`, blank/absent defaults to CSV,
  unknown values return HTTP 400 via strict `DeviceExportService.Format.fromString`);
  `Content-Type`, `Content-Disposition`, `Pragma` and `Expires` headers are
  returned unchanged. The Settings device list CSV/TSV/XLSX buttons call
  `?type=`; docs (`docs/DATA_FLOW.md`, `docs/RUNBOOK.md`) and the 4.6.13
  splash release-note URL text were updated. Added
  `DeviceExportHttpIntegrationTest` against the real `EblockerHttpsServer`
  route table/Jetty `SecurityProcessor` proving over HTTP: CSV 200
  `text/csv; charset=UTF-8` 873 B with lossless rows (multi-IP, quotes,
  tabs/ampersands, `<`/`>`, formula-like text), TSV 200, XLSX 200 valid OOXML
  3,081 B workbook (verified with openpyxl), default 200 CSV, `format=csv`
  400, `type=pdf` 400, no auth 401, wrong context 401, POST 405, independent
  of `search`/`page`/`columns`. VM106 live verification of 4.6.13 had passed
  61/65 checks with this DEFECT-1 (device export HTTP 400/500) and the fix is
  the 4.6.14 hotfix scope. Tests after #78: Maven icapserver 3251 run (0
  failures/errors, 7 skipped), certificate-validator 86, baseconfig 0;
  Vitest 760/760 in 60 files; vue-tsc and five SPA builds PASS. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.14/device-export-fix/REPORT.md`.
- **Release prep (this commit):** version bumped `4.6.13 -> 4.6.14` (POMs
  root/parent/baseconfig/certificate-validator/icapserver/ui, UI
  `package.json`/`package-lock.json`, `eblocker-lists` dependency on
  `eblocker-icapserver:4.6.14`); current-version references updated in
  `.github/ISSUE_TEMPLATE/bug_report.yml`, `.github/workflows/release.yml`,
  `tests/ci/test-release-assets.sh` app fixture
  `4.6.14.20261231000000`, `tests/ci/test-quic-proxy-unit.sh` comment,
  `tools/vm/build-vm-image.sh` log text,
  `workflows/eblocker/build-dependencies.sh`/`build-eblocker-packages.sh`,
  `workflows/lists/build-eblocker-lists-deb.sh`, `workflows/README.md`,
  `workflows/backports/README.md`, `subprojects/README.md`,
  `eblocker-icapserver/readme.md`, `README.md` current-release references
  (303-line For users/For developers structure preserved; historical
  references and third-party versions unchanged). DE/EN release
  notes/menu/toolbar/message-center texts target eBlockerOS `4.6.14` (link
  `https://github.com/shedowe19/eblocker/releases/tag/v4.6.14`, Full
  Changelog `v4.6.13...v4.6.14`
  (`https://github.com/shedowe19/eblocker/compare/v4.6.13...v4.6.14`)) with
  3 highlights (hotfix device export via real HTTP with non-conflicting
  `type` parameter and real HTTP integration tests; all 4.6.13 contents
  retained — Calimer fixes/features, README rewrite, CoreDNS `0.9-13` with
  `cachestats`; no new 4.6.14 VM/RPi images and known follow-ups) and
  message-center release/patch texts (`New in eBlockerOS 4.6.14` / `Neu in
  eBlockerOS 4.6.14`), retaining 4.6.13/4.6.12/.../4.6.1 history. `SplashView`
  renders `LI_4` when present (3 highlights used for this hotfix). UI
  tests/fixtures (`controlbar-helpers.ts`, `controlbar-messages-pause.spec.ts`,
  `settings-app-auth.spec.ts`, `settings-i18n.spec.ts`,
  `ui-style-regressions.spec.ts`) updated to `4.6.14`/`v4.6.14` with negative
  assertions against stale 4.6.13 current titles/links/intro texts; suite
  remains **760/760 in 60 files**; nothing removed or weakened. Prep checks:
  Maven full reactor 3251 icapserver tests (0 failures/errors, 7 skipped) +
  86 certificate-validator + baseconfig 0; Vitest 760/760 in 60 files;
  typecheck + five SPAs; Go license-server 129 PASS lines + `go vet`; CoreDNS
  Go tests 6 packages; CI release-assets 7/7, developer-scripts 35/35,
  security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC 6/6, helpers
  8/8 + 8/8; shellcheck 0 warnings, config-reference 426 keys, markdown
  relative links 0 missing; `git diff --check` clean. Documentation updated
  for 4.6.14 preparation (`README.md`, `SECURITY.md`, `artifacts/README.md`,
  `docs/{MONOREPO,VM_IMAGE,RASPBERRY_PI_IMAGE,APT_SERVER,GITHUB_ACTIONS,ARCHITECTURE,DATA_FLOW,DEVELOPER_MODE,ECOSYSTEM,README,RUNBOOK,UI_MIGRATION,VM_LATEST_BUILD_VERIFICATION}.md`);
  4.6.13 prep blocks remain history and the published snapshot remains
  `v4.6.13` (Release ID `505189937`, tag `v4.6.13` → `1b4644b5`, workflow
  `52942846949` success 12m15s, 42 assets, SHA256SUMS
  `52c01c57…5678`, APT sync `v4.6.13` 505 checks OK, VM106 live 61/65 PASS
  with DEFECT-1 fixed by this 4.6.14 hotfix; at preparation time; the final
  4.6.14 release followed as described below). **No new 4.6.14 VM/RPi images** (user decision
  "Veröffentliche 4.6.14 als Hotfix ohne neue Images" / "Ja, 4.6.14 ohne neue
  Images (empfohlen)"): last VM image remains 4.6.4, last RPi image remains
  4.6.8; Pi off/not on site; manifests/context unchanged. No package/image
  build, release workflow, tag, GitHub release or APT sync in prep. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.14/prep/REPORT.md`. Open follow-ups
  (not 4.6.14 blockers): central domain rules not yet part of the
  configuration backup, APP-01 VM image window mapping unproven,
  developer-mode accessibility reachability open, CI timing flake
  `tests/ci/test-squid-boot-race.sh`, Debian Bookworm OpenSSL (announced
  2026-01-26)/sudo/glibc/polkit, RPi kernel 6.12.25 separately, long-term
  `script_wrapper` helper split, F2 backup import `includeKeys=true`
  SSL-context rebind and F3 `UsersBackupProvider`/`importDevices` side
  effects, H4 explicit forward proxy 3128, npm 5 moderate dev-chain
  advisories (`npm audit --omit=dev`: 0), operator custody of license signing
  key/rotation secret/admin password hash, and the guard's boot-time limit.

- **Final release `v4.6.14` (2026-12-31; hotfix for the 4.6.13 DEFECT-1
  device-export regression; annotated tag object
  `55d1fb475b81d7fbcc82dcb53e3d6e6303ce2ff5` → commit
  `f033ec54f43eca989fad1c65bb933e8e43154b48`, `Merge pull request #79`):**
  - **Git history:** export-fix PR #78 (`0878e9ee`, merge
    `3da3eaf69ecaac2ae64a1a9428bad10283d11ec3`; PR Verify `52948492753`
    success 4m31s, main Verify `52949209945` success 5m09s), prep PR #79
    (`release: prepare eBlockerOS 4.6.14`, commit `e655ffe0`, merge
    `f033ec54`; 47 files, +989/−594; PR Verify `52950937247` success, main
    Verify `52952316092` success Attempt 1). `v4.6.14` tagged on `f033ec54`.
  - **Release workflow and GitHub release:** `Release packages` run
    `52953828081` (`push` of tag `v4.6.14`, 2026-12-31T11:09:40Z–11:21:46Z,
    12m06s, Attempt 1, all 7 jobs green). GitHub Release ID `505269868`,
    title `eBlocker v4.6.14`, latest, not draft/prerelease, created
    `2026-12-31T11:09:37Z`, published `2026-12-31T11:21:41Z`, **42 assets**
    = 41 `.deb` + `SHA256SUMS` (total **249,449,142 B**); `SHA256SUMS` 4,690
    B SHA-256
    `cd181d67f5f989b866dc7905da4c41c133e52e544f8b2d5d4f7a76214199ea1b`,
    `sha256sum -c` 41/41 OK; DE/EN release notes 22,545 B (body replaced the
    workflow auto-notes after publish; release ID/assets/timestamps
    unchanged), Full Changelog `v4.6.13...v4.6.14`; canonical set
    `/var/lib/eblocker-vm/final-release-4.6.14/`. Packages: app/UI/
    baseconfig/certificate-validator `4.6.14.20261231111111`; lists
    `3.1.0~daily+20261231111233` (fresh mirror build, 104 files,
    `hagezi-pro.txt_src` 5,613,722 B / `hagezi-tif-mini.txt_src` 2,808,399
    B); CoreDNS `0.9-13` unchanged (with `cachestats`); Squid/-common
    `7.8-1+eblocker4`; network-tools `2.4.5`; 29 backports. Release counts
    after publish: 0 `lists-*`, **25 `v*`** releases (`v4.6.14` latest).
  - **APT sync:** `EBLOCKER_GITHUB_RELEASE=v4.6.14` state `tag=v4.6.14`/
    `requested_release=v4.6.14`, 42 assets/41 packages, publish exit 0 in
    19 s; source/pool/canonical 41/41 byte-identical, 0 old entries, 24
    stanzas per architecture, **505 checks OK / 0 failures**, gpgv exit 0,
    simulation 24/24 (candidate `eblocker-coredns 0.9-13`, apps
    `4.6.14.20261231111111`, lists current; `0 upgraded, 234 newly
    installed`, 0 errors); internal/LAN/external via public IP/SNI
    `37.221.92.10` HTTP 200 `verify=0`, external `InRelease` gpgv exit 0,
    external `Packages` 24 stanzas with 4× `4.6.14.20261231111111`, CoreDNS
    `0.9-13`, lists `3.1.0~daily+20261231111233`; 13 production key/APT
    source files, `eblocker-apt.gpg` and the 4.6.13 canonical set (42/42)
    unchanged.
  - **Final live verification on VM106 (released packages): 65/65 PASS, 0
    FAIL** (`/var/lib/eblocker-vm/evidence/4.6.14/vm106-final/REPORT.md`);
    DEFECT-1 verified fixed live. Categories: Before-Baseline & APT
    Upgrade/Reboot 14/14 (exact 4.6.13 baseline before; 5 upgrades = four
    app packages `4.6.14.20261231111111` + lists
    `3.1.0~daily+20261231111233`, 0 new/removed; CoreDNS stays `0.9-13`
    not in APT history, binary SHA unchanged `a0987488…c976`, Corefile
    unchanged `a4bf2a48…eb0c`, new dpkg-list SHA `e9ed2a7f…5542`);
    Guard/Inactive Posture & License Domain 8/8; **DEFECT-1 Export Fix
    Proof & 4.6.13 Feature Sanity 15/15** (`?type=csv` 200 `text/csv;
    charset=UTF-8` `devices.csv` 4,537 B, 19-column header + 16×19 rows
    lossless vs devices API incl. 13 multi-IP devices, IPv6 order, comma
    vendor; `?type=tsv` 200 `devices.tsv` 4,533 B 17×19 identical; `?type=xlsx`
    200 OOXML `devices.xlsx` 4,669 B valid ZIP/openpyxl sheet `Devices`
    17×19; default 200 CSV; `type=pdf` 400; old `format=csv` 400; no auth
    401; POST 405; search/columns/page parameters leave the full
    16-device export; UI CSV/TSV/XLSX buttons downloaded real `devices.csv`
    4,537 B / `devices.tsv` 4,533 B / `devices.xlsx` 4,669 B without
    errors and exported all 16 devices with active search "OpenClaw";
    4.6.13 sanity: DNS cache info 200 + UI flush, central rules
    `[]`/preview + tab, quick-help "percentage", events search 100→78 +
    pagination, core smoke 7/7); UI 4.6.14/Message Center/Core Smoke 11/11
    (Splash EN+DE 3 highlights incl. DEFECT-1 hotfix, link `v4.6.14`);
    Functional Regression 9/9; Final Cleanup & Verification 8/8 (final boot
    `b51eee1f-3275-4db4-bfb5-7b26053d8b4f`, dpkg-list SHA
    `e9ed2a7f…5542`, counts 16/18/8/19/14/7, `/etc/hosts`
    `5c2f3d2b…0616` and Corefile `a4bf2a48…eb0c` byte-identical, both
    shadow root fields `!`, `apt list --upgradable` empty, 0 failed units,
    10 core services `NRestarts=0`, 0 App/Journal ERROR, temp/PVE/host
    routes clean). Harness notes documented transparently (dynamic "Last
    online" cell, unique-ID count, first runs preserved).
  - **No new 4.6.14 VM/RPi images** (latest VM 4.6.4, latest RPi 4.6.8; Pi
    off/not on site; manifests/context and `artifacts/SHA256SUMS`
    unchanged). Prep checks at release: Maven 3251 icapserver tests (0
    failures/errors, 7 skipped) incl. `DeviceExportHttpIntegrationTest` +
    86 certificate-validator + baseconfig 0; Vitest 760/760 in 60 files;
    vue-tsc + five SPAs; Go license-server 129 PASS lines + `go vet`;
    CoreDNS Go tests 6 packages; CI release-assets 7/7, developer-scripts
    35/35, security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC
    6/6, helpers 8/8 + 8/8; shellcheck 0, config-reference 426 keys,
    markdown 74 files/313 links/0 missing; secret scan 0. Evidence:
    `/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md`.
    Follow-ups (not 4.6.14 blockers): central domain rules not yet part of
    the configuration backup, APP-01 VM image window mapping unproven,
    developer-mode accessibility reachability open, CI timing flake
    `tests/ci/test-squid-boot-race.sh`, Debian Bookworm OpenSSL
    (announced 2026-01-26)/sudo/glibc/polkit, RPi kernel 6.12.25
    separately, long-term `script_wrapper` helper split, F2 backup import
    `includeKeys=true` SSL-context rebind and F3 `UsersBackupProvider`/
    `importDevices` side effects, H4 explicit forward proxy 3128, npm 5
    moderate dev-chain advisories (`npm audit --omit=dev`: 0), operator
    custody of license signing key/rotation secret/admin password hash, and
    the guard's boot-time limit.

## [4.6.13] - 2026-12-31

> Note: 4.6.13 introduced a device-export regression (DEFECT-1), fixed in
> 4.6.14 (PR #78, merge `3da3eaf6`, Release ID `505269868`).

- **Firewall rules, DNS cache and device switch fixes (4.6.10 backlog item 1/4;
  PR #65, feature commit `e2512870`, merge
  `68139679090cdfa8c56abf9ea2661aa860bad029`):** the device firewall ignores
  stale recorded-domain/filter responses after switching devices, clears the
  selection and scopes responses to the current device and request; failed
  block/passlist saves no longer leak into later requests and errors are shown
  inline, while switching a rule removes the opposite entry atomically after
  confirmation; DNS cache flush only locks the button during the request,
  surfaces errors and reports "Cache flush requested" (`Leerung angefordert`)
  until the DNS service confirms; local DNS record create/delete failures no
  longer leak into the next save and duplicate checks trim whitespace;
  `RecordedDomainCounter` keeps the last DNS blocked state when merging
  pattern-only bins (`count == 0`). Frontend and backend regression tests
  added. PR Verify `52926711055` success Attempt 1.
- **Backend quality fixes and regression tests (4.6.10 backlog item 2/4; PR
  #67, feature commit `e3466162`, merge
  `5b619518d30196aace91a9a2ec2ea1d57f075d28`):**
  - Transaction recorder keeps the running device and limits on rejected
    second starts, counts recorded bytes, and stops with a persistent stop
    reason when the size limit is reached; the analysis UI keeps the running
    settings when a start is rejected.
  - Parental-control usage accounts real elapsed time across the DST
    fall-back overlap (including the repeated hour) and safely splits running
    intervals across midnight.
  - Device cleanup re-checks activity immediately before deleting, treats
    repeated deletion idempotently, reports rejected deletions to the UI, and
    no longer deletes the stored eBlocker device during device list reads.
  - DNS resolver statistics use the true middle value for odd samples, keep
    IPv6 resolver addresses complete, and compute custom interval windows over
    the requested period; filter statistics keep all counters across the DST
    boundary, discard buffered pre-reset counters, and show the backend total
    blocked percentage when categories are omitted.
  - Local DNS zone cache no longer reports failed cached response delivery as
    a hit and replaces existing keys in a full cache without evicting another
    entry; CoreDNS background stats tests wait for flush completion; EasyList
    rule/context regression coverage and certificate/blocklist expiry checks
    were reviewed. CoreDNS Go tests all 6 packages PASS (`localzones`,
    `resolverstats`, `domainfilter`, `filterstats`, `cachestats`, root).
  - PR Verify `52927705315`: Attempts 1 and 2 failed only in the known
    `tests/ci/test-squid-boot-race.sh` timing flake; Attempt 3 success
    unchanged (test not weakened).
- **System reset, backup/restore and network restore fixes (4.6.10 backlog
  item 4a; PR #69, feature commit `7f0e87dd`, merge
  `c425cc9cb66260ac725082f34a5ef08a1905f81b`):**
  - **Factory reset gating:** `POST /api/adminconsole/factoryreset/verify`
    verifies the externally stored export (mandatory password, full v7 keys
    and certificate/private-key decryption, exact 11-module completeness,
    archive digest matching the last complete export and unchanged
    live-configuration fingerprint) and issues a short-lived one-time proof
    token; `POST /api/adminconsole/factoryreset` requires that token and
    re-checks the configuration fingerprint. Missing/stale/mismatched/
    incomplete exports, changed configuration and missing tokens are rejected
    with HTTP 400 error keys. The reset UI now requires selecting the current
    `.eblcfg` and entering its password before reset; removing/aborting it
    clears the proof. License-server links/hints were removed from the reset
    page and help; local-license mode shows local-only help without a
    license-server release hint.
  - **Backup completeness and license reporting (REST-01/02/03):**
    `NetworkBackupProvider` restores the general network configuration on
    normal imports via `NetworkStateMachine.updateConfiguration`;
    `NetworkConfiguration` carries `routerAdvertisementsEnabled`
    (persisted/restored in normal and USB start-restore paths; legacy backups
    without the field keep the setting). Registration/local-license exports
    report the actual state (`OK_UNREGISTERED` in local mode, no credentials)
    plus `localLicense`/`registrationBackedUp` flags, and export warnings
    distinguish local entitlement from actually backed-up cloud registration.
  - **Post-import session and USB completion:** `ConfigBackupImportResult`
    reports `sessionInvalidated`; the import dialog and USB restore view
    preserve completion across the mandatory re-login (workflow state +
    non-secret session marker) and return to the reboot/completion step
    instead of asking for the password twice. `GET
    /api/adminconsole/restore/status` exposes `importCompleted`/warnings; the
    restore view offers Cancel on completion and TLS/Firefox certificate
    downloads return 404 instead of 500 when CA/renewal CA is absent. The
    transient certificate-fetch 500 after CA-import remains related to the
    known F2 SSL-context rebind follow-up.
  - **Squid first-boot guard:** `SquidConfigController` no longer schedules a
    Squid reload from network events before the first prepared
    `squid-eblocker.conf` was written and writes it during `init()` if
    needed, avoiding the transient `squid_reconfigure` missing-config message
    on first boot after factory reset.
  - **Tests:** added/updated backend and Vitest regression tests for reset
    proof gating, network/IPv6 restore, license export warnings, session
    invalidation, USB restore completion, certificate null guards and Squid
    reload gating. PR Verify `52929232559` success Attempt 1.
- **UI/API features — device list, personal firewall, DNS cache, events,
  network, help (4.6.10 backlog item 4b; PR #70, feature commit `b4100b25`,
  merge `d0fa43ab41d1aafab54ae5070f4de832cd78a7bf`):**
  - **Device list:** persisted column selection (IPv4/IPv6 independently,
    device name, hostname, manufacturer, user, profile, activation, online
    status), restore defaults and a guaranteed visible IP identifier. Backend
    export `GET /api/adminconsole/devices/export?format=csv|tsv|xlsx` (all
    devices, full data, multiple IPs and special characters lossless, minimal
    valid OOXML XLSX writer) and UI export buttons independent of
    search/columns/page.
  - **Personal firewall recording:** new device-details tab reads `GET
    /api/adminconsole/device-recorder/{deviceId}` with time range, refresh,
    domain, status, DNS count, separate pattern counters, states for
    off/empty/forbidden/load error, search/filter preserved on refresh and no
    automatic recording start on open. Admin recording endpoint added with
    tests.
  - **"Partially blocked":** dashboard explanation with the 10 DNS / 8
    pattern (3 blocked, 5 allowed) example, no counter addition, separate
    last DNS status, causes only when data exists, and expandable long domain
    buttons for touch devices.
  - **DNS cache:** CoreDNS `cachestats` plugin counts cache hits/misses in
    Redis `dns_cache_stats`; confirmed flush/restart/time-window markers and
    `GET /api/adminconsole/dns/cache/info`; DNS status page shows
    cache/resolver/local-zone info separately with "No data"/"Keine Daten"
    when no lookups exist. The `eblocker-coredns` package version is bumped
    from `0.9-12` to `0.9-13` (rebuilt for 4.6.13) so `apt upgrade` from
    4.6.12 installs the binary containing `cachestats`; Go tests for
    `cachestats` and Corefile generation.
  - **System -> Events:** default 15 rows, 10/15/25/50/100 page sizes, live
    date/time/message filter across all loaded rows with hit count,
    pagination, removal scope warning, removal checkboxes removed and delete
    disabled while searching.
  - **Network:** IPv6 embedded under the first network section, IPv6 tab
    removed, legacy `#!/network/networksettingsip6` links focus the IPv6
    section, one IPv6 read on open.
  - **Help:** 25 German/English quick answers in 11 offline help topics with
    body search, auto-expanded match and touch-friendly wrapping.
  - Tests: Vitest specs for all features, JUnit 5 tests for export/PF
    recording/DNS cache, Go CoreDNS tests; documented in `docs/RUNBOOK.md`.
    PR Verify `52930553478` success Attempt 1.
- **Central domain rules from device details (4.6.10 backlog item 4c; PR #72,
  feature commit `20ff848c`, merge
  `4bd0e0caf8e1c88a3be6742a1c062b69b491ea65`):** added a "Central rules" tab
  to the device details page (Settings -> Devices -> device) to allow or
  block a domain centrally for the selected device or for all devices of a
  selected user (user list). Before confirmation a server-side preview shows
  the exact normalized domain (IDN/punycode, lowercase, optional
  subdomains), all affected devices, existing opposite/overlapping central
  rules and local user-list counter-rules, plus protection requirements
  (central precedence over local allow/block lists and pattern whitelists,
  malware/parental-control protection remaining active, per-device
  disabled/paused/HTTPS warnings). New persistent store
  `CentralDomainRulesConfig` (Redis key `CentralDomainRulesConfig`) with
  admin API `GET/POST /api/adminconsole/centraldomainrules`, `POST
  /api/adminconsole/centraldomainrules/preview`, `DELETE
  /api/adminconsole/centraldomainrules/{id}` and `POST
  /api/adminconsole/centraldomainrules/{id}/undo`. Applying is atomic:
  duplicate rules are rejected, opposite central rules require explicit
  confirmation and are replaced atomically with an undo snapshot; undo
  restores replaced rules, removal deletes own rules. Central rules are
  enforced in `DomainBlockingService` (also without PRO and independent of
  the local filter mode) and in the URL pattern whitelist processor, while
  malware and parental-control filters are never bypassed. UI handles stale
  device switches and failed writes without stale preview/success state.
  Tests: new JUnit 5 suites for normalization/preview/conflicts/atomic
  apply/undo/user-list fan-out/precedence/controller and
  DomainBlockingService/processor tests; new Vitest suite for
  preview/list/conflict/cancel/apply/undo/remove/error/stale-switch paths.
  Integration note: `DevicesDetailsPage.vue` keeps both the personal-firewall
  and central-rules tabs; local/device-firewall tests remain intact. PR
  Verify `52931651660` success Attempt 1; final main Verify after #72
  `52932398546` required one rerun (Attempt 2 success) because of the known
  `test-squid-boot-race.sh` timing flake.
- **Settings and dashboard UI fixes (4.6.10 follow-up; PR #74, feature commit
  `53073aa4`, merge `c16376ee979a477d4f82ed9f345ce0a947a652f5`):**
  - Device list sorts by activation independent of online state, makes every
    sortable header cell a full-size touch/keyboard target with visible sort
    direction, sorts IPv6 addresses numerically, shows unique fallback
    addresses for unnamed devices, localizes relative last-seen times, names
    the failed activation/deactivation action and marks stale data after load
    errors with a reload action.
  - Local device names, events, trusted apps and trusted websites tables are
    sortable (text/date/address, both directions, combined with search).
  - Settings sidebar is sticky below the toolbar at >=1280 px with its own
    scroll area while keeping the collapsible mobile drawer below 1280 px.
  - Users/profiles: cancelled or failed assignments no longer appear saved,
    unknown profiles/device assignments are marked unresolved, device removal
    waits for the update result, false duplicate-name errors are avoided and
    untranslated filter lists fall back to English.
  - Analysis tool: search hit count matches visible rows, local table clearing
    is labeled explicitly and simulation mode is reset when leaving the page.
  - HTTPS shield and error recording: notifications name the affected setting,
    stale responses cannot revert a later confirmed toggle, single IP addresses
    are displayed consistently and manual recording recommendations refresh.
  - Accessibility/localization: German accessible names for dashboard cards,
    dialogs and notifications; shutdown and restart toolbar titles are
    distinguished in English and German.
  - Import transition: `GET /api/dashboard/operatinguser/devices` returns an
    empty list instead of HTTP 500 when the current device is not yet known
    after a configuration import (rediscovery before/after reboot still
    required).
  - Tests: Vitest suite grew from 736 to **760/760 in 60 files**; backend
    `DeviceControllerImplTest`. PR Verify `52934256224` success Attempt 1;
    main Verify `52935040765` success Attempt 1.
- **Documentation finalization and README rewrite:** PR #71 (commit
  `28aace9b`, merge `0a01c286`) finalized the 4.6.12 release, artifact and
  verification records; PR #73 (commit `fa68e6fe`, merge `4401dddc`)
  restructured the main `README.md` into the new 303-line two-audience
  document (For users: install/update, Developer Mode, help; For developers:
  repository layout, tech stack, build/test, local development, releases/CI),
  keeping the CI-required strings (`DEVELOPER_MODE.md`,
  `https://apt-eblocker.clawsucht.eu/license/`, `/license/admin`,
  `/etc/hosts`).
- **Integration notes:** all Calimer backlog PRs were merged in order
  #65 -> #67 -> #69 -> #70 -> #72 -> #74 via
  `integration/calimer-backlog`; conflicts were resolved semantically
  (`CHANGELOG.md`, `DnsController`/`DnsService`/`DnsControllerImplTest`,
  `DnsStatusPage.vue` keeping #65 flush contract plus #70 cache info,
  `DevicesDetailsPage.vue` keeping both tabs, `DevicesListPage.vue`
  combining columns/export with sortable headers, `EventsPage.vue` combining
  filter/pagination with sorting, locale `ADMINCONSOLE.DEVICES_LIST.NOTIFICATION`
  merged without duplicates, `DeviceControllerImpl` imports/guards). The
  final `origin/main` before prep is `c16376ee` with Verify
  `52935040765` success and no open PRs. No product defects were reported by
  the integration checks; no VM106 live/dev-build verification of 4.6.13 was
  performed in this preparation (out of scope), so VM106 facts remain the
  4.6.12 live 63/63 and prep guard 33/33 evidence.
- **Release prep (this commit):** version bumped `4.6.12 -> 4.6.13` (POMs
  root/parent/baseconfig/certificate-validator/icapserver/ui, UI
  `package.json`/`package-lock.json`, `eblocker-lists` dependency on
  `eblocker-icapserver:4.6.13`); current-version references updated in
  `.github/ISSUE_TEMPLATE/bug_report.yml`, `.github/workflows/release.yml`,
  `tests/ci/test-release-assets.sh` app fixture
  `4.6.13.20261231000000`, `tests/ci/test-quic-proxy-unit.sh` comment,
  `tools/vm/build-vm-image.sh` log text,
  `workflows/eblocker/build-dependencies.sh`/`build-eblocker-packages.sh`,
  `workflows/lists/build-eblocker-lists-deb.sh`, `workflows/README.md`,
  `workflows/backports/README.md`, `subprojects/README.md`,
  `eblocker-icapserver/readme.md`, `README.md` current-release references
  (the new 303-line two-audience structure is preserved; historical
  references and third-party versions such as `java-jwt=4.6.2` unchanged).
  DE/EN release-notes/menu/toolbar/message-center texts target eBlockerOS
  `4.6.13` (link
  `https://github.com/shedowe19/eblocker/releases/tag/v4.6.13`, Full
  Changelog `v4.6.12...v4.6.13`
  (`https://github.com/shedowe19/eblocker/compare/v4.6.12...v4.6.13`)) with
  4 highlights (firewall/DNS/device-switch + backend data quality;
  backup/restore/reset security + central domain rules; UI features and
  fixes; all 4.6.12 contents retained, new README, verification, no new
  4.6.13 images and follow-ups) and the message-center release/patch texts
  (`New in eBlockerOS 4.6.13` / `Neu in eBlockerOS 4.6.13`), retaining all
  4.6.12 contents (boot-time Developer Mode guard PR #62/merge `750bec2c`,
  Developer Mode and license service PR #58/merge `2fbe6af4`,
  license-domain follow-up PR #60/merge `3fd859b0`) and 4.6.11/.../4.6.1
  history. `SplashView.vue` renders `LI_4` when present (verified used for
  the fourth highlight). UI tests/fixtures (`controlbar-helpers.ts`,
  `controlbar-messages-pause.spec.ts`, `settings-app-auth.spec.ts`,
  `settings-i18n.spec.ts`, `ui-style-regressions.spec.ts`) updated to
  `4.6.13`/`v4.6.13` and the new contents with negative assertions against
  stale 4.6.12 current titles/links/intro texts; suite remains **760/760 in
  60 files**; nothing removed or weakened. Prep checks: Maven full reactor
  3247 icapserver tests (0 failures/errors, 7 skipped) + 86
  certificate-validator tests + baseconfig 0; Vitest 760/760 in 60 files;
  typecheck + five SPAs; Go license-server 129 PASS lines + `go vet`;
  CoreDNS Go tests 6 packages; `eblocker-coredns` package bumped `0.9-12`
  -> `0.9-13` (rebuilt with `cachestats`; local dpkg build verified); CI
  release-assets 7/7, developer-scripts
  35/35, security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC 6/6,
  helpers 8/8 + 8/8; shellcheck 0 warnings, config-reference 426 keys,
  markdown relative links 0 missing; `git diff --check` clean.
  Documentation updated for 4.6.13 preparation (`README.md`, `SECURITY.md`,
  `artifacts/README.md`,
  `docs/{MONOREPO,VM_IMAGE,RASPBERRY_PI_IMAGE,APT_SERVER,GITHUB_ACTIONS,ARCHITECTURE,DATA_FLOW,DEVELOPER_MODE,ECOSYSTEM,README,RUNBOOK,UI_MIGRATION,VM_LATEST_BUILD_VERIFICATION}.md`);
  4.6.12 sections remain as history and at preparation time the published
  snapshot remained `v4.6.12` (APT and GitHub release); the final 4.6.13
  release followed as described below. **No new 4.6.13 VM/RPi images**
  (user decision "Veröffentliche 4.6.13 ohne neue Images"): last VM image
  remains 4.6.4, last RPi image remains 4.6.8; Pi off/not on site;
  manifests/context unchanged. No package/image build, release workflow, tag,
  GitHub release or APT sync in prep. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.13/prep/REPORT.md`. Open follow-ups
  (not 4.6.13 blockers): central domain rules not yet part of the
  configuration backup, APP-01 VM image window mapping unproven,
  developer-mode accessibility reachability open, Debian Bookworm OpenSSL
  (announced 2026-01-26)/sudo/glibc/polkit, RPi kernel 6.12.25 separately,
  long-term `script_wrapper` helper split, CI timing flake
  `tests/ci/test-squid-boot-race.sh`, F2 backup import `includeKeys=true`
  SSL-context rebind and F3 `UsersBackupProvider`/`importDevices` side
  effects, H4 explicit forward proxy 3128, npm 5 moderate dev-chain
  advisories (`npm audit --omit=dev`: 0), operator custody of license signing
  key/rotation secret/admin password hash, and the guard's boot-time limit.

- **Final release `v4.6.13` (2026-12-31; annotated tag object
  `d7849c74` → commit `1b4644b5aeb15c7719c2875dc47d19f340a41407`, `Merge pull
  request #76`):**
  - **Git history:** prep PR #75 (`release: prepare eBlockerOS 4.6.13`,
    commits `f70bae49`/`cf9a7265`, merge `6b5f30fa`; PR Verify `52937937174`
    success, main Verify `52939496082` success Attempt 1); CoreDNS `0.9-13`
    bump PR #76 (`fix(coredns): bump eblocker-coredns to 0.9-13 for
    cachestats rebuild`, commit `ad4d12b4`, merge `1b4644b5`; PR Verify
    `52941302853` success, main Verify `52941985537` success Attempt 1);
    annotated tag `v4.6.13` on `1b4644b5`.
  - **Release workflow and GitHub release:** `Release packages` run
    `52942846949` (`push` of tag `v4.6.13`) completed/success Attempt 1,
    12m15s, all 7 jobs green. GitHub Release ID `505189937`, title
    `eBlocker v4.6.13`, latest at the time, not draft/prerelease, published
    `2026-12-31`, **42 assets** = 41 `.deb` + `SHA256SUMS` (total
    249,468,388 B); `SHA256SUMS` 4,690 B SHA-256
    `52c01c57aa3313967bfe80699a290d0879e580deb55d9415a6915578727e5678`,
    `sha256sum -c` 41/41 OK; DE/EN release notes 35,388 B, Full Changelog
    `v4.6.12...v4.6.13`; canonical set
    `/var/lib/eblocker-vm/final-release-4.6.13/`. Packages: app/UI/
    baseconfig/certificate-validator `4.6.13.20261231095159`; lists
    `3.1.0~daily+20261231095310` (fresh mirror lists; `hagezi-pro.txt_src`
    5,613,722 B / `hagezi-tif-mini.txt_src` 2,808,399 B); CoreDNS
    **`0.9-13`** (new `cachestats` plugin, `-plugins` lists `cachestats`;
    bumped because PR #70 added the plugin while the version was still
    `0.9-12`; `configupdater` now writes `cachestats` before `cache`);
    Squid/-common `7.8-1+eblocker4`; network-tools `2.4.5`; 29 backports.
    Release counts after publish: 0 `lists-*`, **24 `v*`** releases.
  - **APT sync:** `EBLOCKER_GITHUB_RELEASE=v4.6.13` state `tag=v4.6.13`/
    `requested_release=v4.6.13`, 42 assets/41 packages, publish exit 0 in
    20 s; source/pool/canonical 41/41 byte-identical, 0 old entries, 24
    stanzas per architecture, **505 checks OK / 0 failures**, gpgv exit 0,
    simulation 24/24 (candidate `eblocker-coredns 0.9-13`, apps
    `4.6.13.20261231095159`, lists current); external via public IP/SNI
    `37.221.92.10` `InRelease` HTTP 200 `verify=0` + gpgv 0, `Packages`
    HTTP 200 `verify=0` with 4× app version `4.6.13.20261231095159`,
    CoreDNS `0.9-13`, lists `3.1.0~daily+20261231095310`; 13 production
    key/APT source files and the 4.6.12 canonical set unchanged.
  - **Final live verification on VM106 (released packages): 61/65 PASS, 4
    FAIL = DEFECT-1 device export broken**
    (`/var/lib/eblocker-vm/evidence/4.6.13/vm106-final/REPORT.md`):
    Before-Baseline & APT Upgrade/Reboot 14/14 (exact 4.6.12 baseline
    before; **6 upgrades** = four app packages `4.6.13.20261231095159` +
    lists `3.1.0~daily+20261231095310` + **CoreDNS `0.9-12 → 0.9-13`**, 0
    new/removed; CoreDNS binary SHA `a0987488…c976`, `-plugins` lists
    `cachestats`; Corefile now has `cachestats` line 13 before `cache` line
    14, new hash `a4bf2a487ea0f2c61a6e2721b10d6df7b849d9b9a08e8a15c576a0f7730ceb0c`;
    dpkg-list SHA `59a0b727…b5f9`); Guard/Inactive Posture & License Domain
    8/8 (guard enabled/ordered/exit 0, `activation-missing` → `lockdown
    enforced`; both shadow root fields `!`, root L; SSH off/port 22 closed;
    developer inactive/default `serverUrl`, 19/19 protected endpoints 403;
    UI License card inactive/no Developer nav 3/3; domain healthz 200,
    `/license/` 302, admin 200 verify=0); **New 4.6.13 Features 11/15**
    (DNS cache info PASS: `/dns/cache/info` 200 `available=true` with
    rising counters + Redis `dns_cache_stats` + UI cache card/flush 200
    "Cache flush requested"; central rules PASS: list `[]`, preview
    `Example.Test.` → `example.test` with affectedDevices/conflicts/
    protectionRequirements, apply → undo/delete leave `[]`, UI tab +
    preview; **device export 4 FAIL = DEFECT-1**); UI 4.6.13/Message
    Center/Core Smoke 11/11 (Splash EN+DE 4 highlights + link `v4.6.13`,
    Message Center, quick-help "percentage", events search 100→78 +
    pagination, columns chooser + export buttons visible, core smoke 7/7,
    no Developer nav); Functional Regression 9/9; Final Cleanup &
    Verification 8/8 (VM stays on 4.6.13; final boot
    `a1ec2b86-4076-45e7-a5f5-5f83f9da8c2f`, counts 16/18/8/19/14/7,
    `/etc/hosts` `5c2f3d2b…0616` byte-identical, Corefile
    `a4bf2a48…eb0c`, both shadow root fields `!`, `apt list --upgradable`
    empty, 0 failed units, 10 core services `NRestarts=0`, 0 App/Journal
    ERROR). **DEFECT-1 (fixed in 4.6.14):** `GET
    /api/adminconsole/devices/export?format=csv|tsv|xlsx` returned HTTP 400
    `Requested representation format not supported: … Supported formats:
    json`; without `format` HTTP 500 `Document nesting depth (1001) exceeds
    maximum`; UI CSV click 400 + error. Root cause:
    `Request.parseQueryString()` copied `format` into headers,
    `WebServer.negotiateResponseMediaType()` reserves `format` and rejects
    non-json; the route lacked `.noSerialization()` so the ByteBuf was
    passed to Jackson; unit tests had mocked the fetch layer.
  - **No new 4.6.13 VM/RPi images** (latest VM 4.6.4, latest RPi 4.6.8; Pi
    off/not on site; manifests/context and `artifacts/SHA256SUMS`
    unchanged). Prep checks at release: Maven 3247 icapserver tests (7
    skipped, incl. `DeveloperBootGuardPackagingTest`/Calimer tests) + 86
    certificate-validator + baseconfig 0; Vitest 760/760 in 60 files; Go
    license-server 129 PASS lines; CoreDNS Go tests 6 packages; CI
    release-assets 7/7, developer-scripts 35/35, security-hardening 9/9,
    CoreDNS 4/4, Squid boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8;
    shellcheck 0, config-reference 426 keys, markdown 313 links/0 missing.
    Evidence:
    `/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913,release-apt,vm106-final,docs-final}/REPORT.md`.

## [4.6.12] - 2026-12-31

- **Hotfix — HaGeZi list downloads (PR #66, commit `683a3c65`, merge
  `cb3fea07`; first release attempt failed):** the first `v4.6.12` release
  workflow run `52912607028` (`Release packages`, 12m38s) failed in
  `Build eblocker-lists package with fresh lists` because
  `https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/pro.txt`
  returned HTTP 404 (upstream repository/account unavailable; all five HaGeZi
  wildcard parental-control URLs also 404); the other five build jobs were
  green, `Publish release assets` was skipped, no GitHub release was created
  and no APT sync ran (state stayed `lists-20261231-045434`). The attempted
  tag object `979c3bbe` on `1a0a0d88` was deleted before any release existed.
  The hotfix switched the two pattern-list URLs (`hagezi-pro`,
  `hagezi-tif-mini`) in
  `subprojects/eblocker-lists/src/main/resources/lists.properties` and the
  five HaGeZi parental-control URLs in
  `subprojects/eblocker-lists/src/main/resources/parentalcontrol-filter-config.json`
  from `https://raw.githubusercontent.com/hagezi/dns-blocklists/main/...`
  to the official HaGeZi mirror `https://hagezi-mirror.dnsbunker.org/...`
  using the same paths (all 7 paths HTTP 200; `adblock/pro.txt` 5,609,993 B,
  `adblock/tif.mini.txt` 2,782,999 B; built lists package 110 files with
  `hagezi-pro.txt_src` 5,609,993 B and `hagezi-tif-mini.txt_src` 2,782,999
  B). Updated the `PublicListConfigurationTest` URL assertions accordingly.
  Alternatives checked: GitLab raw 429, Codeberg unreachable, jsDelivr cached
  stale. PR Verify success; main Verify `52916100047` Attempt 2 success after
  the known `test-squid-boot-race.sh` flake rerun.

- **Lists release retention (PR #68, commit `c1fb8b43`, merge `e475fbdb`):**
  `.github/workflows/lists-release.yml` now deletes older `lists-*` releases
  and tags after publishing a new daily lists release (keeping only the new
  release; paginated `gh release list --limit 1000 --json tagName`, skips the
  current tag, `--cleanup-tag`), and `.github/workflows/release.yml` deletes
  all remaining `lists-*` releases and tags after a product release has been
  published/updated (only when `target_tag` is non-empty; dry runs skip; `v*`
  releases are never touched and the target release is skipped). Added
  workflow assertions in `tests/ci/test-release-assets.sh` (7/7), documented
  the retention in `docs/GITHUB_ACTIONS.md` and `docs/APT_SERVER.md`, and
  removed the 12 older `lists-*` releases/tags in a one-time cleanup (kept
  `lists-20261231-045434`; 22 `v*` releases untouched). PR Verify
  `52916979378` success; main Verify `52917675694` success Attempt 1. After
  the final `v4.6.12` release publish, 0 `lists-*` releases remain and 23
  `v*` releases exist (22 prior + `v4.6.12`).


- **Developer Mode boot-time guard (PR #62, merge `750bec2c`; feature commit
  `3548c364`; based on `origin/main` `34b058c0`, merge PR #63
  `docs/4.6.11`):**
  - **Service and packaging:** new `eblocker-developer-guard.service`
    (`Type=oneshot`, `DefaultDependencies=no`, `After=local-fs.target
    systemd-remount-fs.service`, `Before=sysinit.target ssh.service
    ssh.socket`, `WantedBy=sysinit.target`) runs
    `/opt/eblocker-icap/scripts/developer_boot_guard` as root on every boot,
    outside the icapserver sandbox, before sysinit/SSH, independent of the
    Java process and network; packaged in `eblocker-icapserver` (unit,
    `developer_boot_guard`, `developer_shadow_lock`, root-owned
    `developer-signing-public.pem` `0644 root:root`) and enabled by
    `eblocker-icapserver.postinst` (disabled on `postrm`) and
    `eblocker-baseconfig.postinst`.
  - **Offline verification:** verifies
    `/opt/eblocker-icap/developer/activation.json` offline with the packaged
    root-owned `/opt/eblocker-icap/scripts/developer-signing-public.pem` and
    the `deviceId` from
    `/opt/eblocker-icap/registration/registration.properties` using the same
    rules as `DeveloperTokenVerifier` (raw base64url
    `eb1.<payload>.<signature>`, Ed25519 via
    `openssl pkeyutl -verify -rawin`, `v=1`, `kid=1`, non-empty `jti`,
    64-byte signature, device id match, no expiry); honors validated
    absolute `developer.mode.state.dir` / `registration.properties`
    overrides. Missing, unreadable, malformed or invalid state, missing
    device id or public key, wrong device, bad signature, unknown `kid`,
    tampered token, `v2`, missing `jti`, or missing `python3`/`openssl` fails
    closed; the bash wrapper still locks down if `python3`/`openssl` are
    unavailable. The `--root DIR` test/offline option is rejected when
    installed under `/opt/eblocker-icap/scripts`.
  - **Lockdown and active behavior:** when not validly activated, removes the
    root password hash entirely from `/etc/shadow` and `/etc/shadow-` via the
    new `developer_shadow_lock` helper (atomic rewrite of the root field to
    `!`, owner/mode preserved, other users untouched, verified after write)
    instead of only prefixing `!` with `passwd -l`, removes
    `/root/.ssh/authorized_keys{,2}`, the developer SSH drop-in and
    `/etc/ssh/eblocker-developer/authorized_keys*`, runs `systemctl disable
    --now ssh.service ssh.socket` and removes enable links; exit 0 on no-op
    or successful lockdown, nonzero if enforcement failed. A valid token for
    the device logs that activation is valid for this device and leaves
    root/SSH unchanged. Known limit: the guard runs at boot time and on
    manual unit start; runtime `systemctl start ssh` as root while inactive
    is corrected only at the next boot.
  - **Deactivation/factory reset:** `developer_root_lock` now uses
    `developer_shadow_lock` (hash-removing, transient `systemd-run --wait`
    outside the sandbox or direct fallback; optional `--direct`/`--root`,
    installed `--root` rejected) and removes `/root/.ssh/authorized_keys{,2}`;
    `DeveloperPrivilegedService.teardown()` uses it on deactivation/API.
  - **Tests:** Maven full reactor `3176 icapserver tests (0 failures/errors,
    7 skipped)` including new `DeveloperBootGuardPackagingTest` (4 tests),
    `86 certificate-validator tests`, baseconfig 0;
    `tests/ci/test-developer-scripts.sh` **35/35** (real Ed25519 signing,
    temp roots, fake systemctl, valid/missing/malformed/invalid/wrong-device/
    unknown-kid/other-key/tampered/v2/no-jti/missing-device/
    missing-public-key/missing-python3/missing-openssl cases, state-dir
    override, unit/ordering, `systemd-analyze`, packaging/docs);
    `test-security-hardening.sh` 9/9, `test-release-assets.sh` 6/6,
    `test-coredns-version.sh` 4/4, `test-squid-boot-race.sh` 8/8,
    `test-quic-proxy-unit.sh` 6/6, helpers 8/8 + 8/8; Vitest 695/695 in 52
    files; Go license-server 129 PASS lines and `go vet`; shellcheck 0
    warnings, config-reference 426 keys, markdown links 0 missing. Docs
    updated in `docs/DEVELOPER_MODE.md`, `docs/RUNBOOK.md`, `README.md`,
    `SECURITY.md`, `docs/ARCHITECTURE.md`, `docs/DATA_FLOW.md` and
    `.github/workflows/verify.yml` package-content checks.
  - **Live verification on VM106:** dev build `4.6.11~dev20261231` from
    `750bec2c` installed via dpkg/QGA and verified **33/33 PASS, 0 FAIL**
    (`/var/lib/eblocker-vm/evidence/developer-startup-guard/vm106/REPORT.md`):
    install/reboot 11/11 (unit enabled/ordered, exit 0, `activation-missing`
    -> `lockdown enforced`), default inactive posture and tamper 6/6 (root
    password + drop-in + keys + SSH active port 22 -> reboot -> both shadow
    root fields `!`, root L, SSH off/port 22 closed, drop-in/keys removed),
    fail-closed token cases 4/4 (malformed JSON, unknown `kid`, bad
    signature), active positive and deactivation 7/7 (valid token across
    reboot keeps root P, SSH and key unchanged; deactivation removes
    token/keys/drop-in/debug and locks root via hash-removing helper; reboot
    confirms), rollback 5/5 (explicit APT downgrade to released 4.6.11,
    guard unit/scripts/pubkey removed, exact 4.6.11 baseline restored:
    dpkg-list SHA `07375489…1f29`, counts 16/18/8/19/14/7, hosts/Corefile
    byte-identical, 0 failed units, 10 core services `NRestarts=0`, 0
    App/Journal ERROR). No product defects found; harness-only expectation
    fixes documented.
  - **Included 4.6.11 contents (unchanged):** Developer Mode and license
    service (PR #58, merge `2fbe6af4`: `tools/license-server`, standard
    license `FAMLFT`, rotating 8-character developer key, Ed25519
    device-bound token `activation.json` `0600` in `0700`, Developer page,
    web console, default SSH lockdown/teardown) and the license-domain
    follow-up (PR #60, merge `3fd859b0`: canonical external
    `https://apt-eblocker.clawsucht.eu/license/`, `GET /license/` `302` to
    `/license/admin`, LAN IP fallback only, temporary `/etc/hosts` for
    internal tests), plus 4.6.10 and older history.
  - **Release prep (this commit):** version bumped `4.6.11 -> 4.6.12` (POMs
    root/parent/baseconfig/certificate-validator/icapserver/ui, UI
    `package.json`/`package-lock.json`, `eblocker-lists` dependency on
    `eblocker-icapserver:4.6.12`); current-version references updated in
    `.github/ISSUE_TEMPLATE/bug_report.yml`, `.github/workflows/release.yml`,
    `tests/ci/test-release-assets.sh` app fixture
    `4.6.12.20261231000000`, `test-quic-proxy-unit.sh` comment,
    `tools/vm/build-vm-image.sh` log text,
    `workflows/eblocker/build-dependencies.sh`/`build-eblocker-packages.sh`,
    `workflows/lists/build-eblocker-lists-deb.sh`, `workflows/README.md`,
    `workflows/backports/README.md`, `subprojects/README.md`,
    `eblocker-icapserver/readme.md`. DE/EN release-notes/menu/controlbar
    messages target eBlockerOS `4.6.12` (link
    `https://github.com/shedowe19/eblocker/releases/tag/v4.6.12`) with 3
    highlights (boot-time guard verification/lockdown incl. root hash removal
    in `/etc/shadow` and `/etc/shadow-`, fail-closed cases and unchanged
    active Developer Mode; VM106 live 33/33 incl. tamper/fail-closed/active/
    deactivation/rollback and boot-time limit; all 4.6.11 contents retained,
    tests, no new 4.6.12 images, follow-ups), retaining all 4.6.11 contents
    and history. Full-Changelog: `v4.6.11...v4.6.12`
    (`https://github.com/shedowe19/eblocker/compare/v4.6.11...v4.6.12`). UI
    tests/fixtures (`controlbar-helpers.ts`,
    `controlbar-messages-pause.spec.ts`, `settings-app-auth.spec.ts`,
    `settings-i18n.spec.ts`, `ui-style-regressions.spec.ts`) updated to
    `4.6.12`/`v4.6.12` and the new contents with negative assertions against
    stale 4.6.11 current titles/links; suite 695/695 in 52 files. Prep
    checks: Maven full reactor 3176 icapserver (0 failures/errors, 7 skipped)
    + 86 certificate-validator + baseconfig 0; Vitest 695/695 in 52 files;
    typecheck + five SPAs; Go license-server 129 PASS lines + `go vet`; CI
    release-assets 6/6, developer-scripts 35/35, security-hardening 9/9,
    CoreDNS 4/4, Squid boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8;
    shellcheck 0, config-reference 426 keys, markdown 0 missing.
    Documentation updated for 4.6.12 preparation (`README.md`, `SECURITY.md`,
    `artifacts/README.md`,
    `docs/{MONOREPO,VM_IMAGE,RASPBERRY_PI_IMAGE,APT_SERVER,GITHUB_ACTIONS,ARCHITECTURE,DATA_FLOW,DEVELOPER_MODE,ECOSYSTEM,README,RUNBOOK,UI_MIGRATION,VM_LATEST_BUILD_VERIFICATION}.md`);
    at preparation time the published snapshots remained `v4.6.11` (APT and
    GitHub release); the final 4.6.12 release followed as described above and
    4.6.11 history is preserved. **No new 4.6.12 VM/RPi images** (user decision
    "Ja, 4.6.12 ohne neue Images (empfohlen)"): last VM image remains 4.6.4,
    last RPi image remains 4.6.8; Pi off/not on site; manifests/context
    unchanged. No package/image build, release workflow, tag, GitHub release
    or APT sync in prep. Evidence:
    `/var/lib/eblocker-vm/evidence/4.6.12/prep/REPORT.md`. Open follow-ups
    (not 4.6.12 blockers): Debian Bookworm OpenSSL (announced 2026-01-26)/
    sudo/glibc/polkit, RPi kernel 6.12.25 separately, long-term
    `script_wrapper` helper split, CI timing flake
    `tests/ci/test-squid-boot-race.sh`, F2/F3 backup-import follow-ups, H4
    explicit forward proxy 3128, npm 5 moderate dev-chain advisories (`npm
    audit --omit=dev`: 0), operator custody of license signing key/rotation
    secret/admin password hash, and the guard's boot-time limit (runtime root
    SSH start while inactive corrected only at next boot; invalid activation
    state not auto-deleted by a running icapserver).

- **Final release `v4.6.12` (2026-12-31; tag object
  `5f4749ae316f9326600c32786ff99190888f4367` → commit
  `e475fbdbff95d90805f0a883c170913a6362c693`, `Merge pull request #68`):**
  - **Git history:** prep PR #64 (`release: prepare eBlockerOS 4.6.12`,
    commit `1b0c7950`, merge `1a0a0d886e60a0a975ae417f4433dcfc740039d1`;
    PR Verify `52910086215` Attempt 2 success after the known
    `test-squid-boot-race.sh` flake; main Verify `52911237769` Attempt 1),
    hotfix PR #66 (`683a3c65`, merge `cb3fea07`), lists cleanup PR #68
    (`c1fb8b43`, merge `e475fbdb`); annotated tag `v4.6.12` created on
    `e475fbdb` after the failed first attempt (old tag object `979c3bbe` on
    `1a0a0d88` deleted before any release existed).
  - **Release workflow and GitHub release:** `Release packages` run
    `52918479932` (`push` of tag `v4.6.12`) completed/success Attempt 1,
    2026-12-31T06:48:04Z–06:56:22Z, 8m18s, all 7 jobs green (app/lists build
    with mirror list successful, 5 other build jobs, publish). GitHub Release
    ID `505019748`, title `eBlocker v4.6.12`, latest, not draft/prerelease,
    created `2026-12-31T06:48:01Z`, published `2026-12-31T06:56:15Z`, **42
    assets** = 41 `.deb` + `SHA256SUMS` (total 249,346,108 B);
    `SHA256SUMS` 4,690 B SHA-256
    `6a646b54c09861fe87060dbc0e9c322aa4054c8091155f0e08f011b93b11835c`,
    `sha256sum -c` 41/41 OK; DE/EN release notes 28,731 B, Full Changelog
    `v4.6.11...v4.6.12`; canonical set
    `/var/lib/eblocker-vm/final-release-4.6.12/`. Packages: app/UI/
    baseconfig/certificate-validator `4.6.12.20261231064930`; lists
    `3.1.0~daily+20261231065039`; CoreDNS `0.9-12`; OpenSSH 14 packages
    `1:10.7p2-1+deb12u0.eblocker1`; Squid/-common `7.8-1+eblocker4`;
    network-tools `2.4.5`; 29 backports versions-equal to 4.6.11.
  - **APT sync:** `EBLOCKER_GITHUB_RELEASE=v4.6.12` state `tag=v4.6.12`/
    `requested_release=v4.6.12`, 42 assets/41 packages, publish exit 0,
    attempt 1 in 19 s; source/pool/canonical 41/41 byte-identical, 0 old
    entries, 24 stanzas per architecture, **505 checks OK**, gpgv exit 0,
    simulation 24/24 (234 Inst, 0 failures); external via public IP/SNI
    `37.221.92.10` HTTP 200 `verify=0` with 24 stanzas, `Version:
    4.6.12.20261231064930` for icapserver/baseconfig/UI/cert-validator and
    lists `3.1.0~daily+20261231065039`, external `InRelease` gpgv exit 0;
    LAN/internal HTTP 200; 13 production key/APT source files,
    `eblocker-apt.gpg` and the 4.6.11 canonical set (42/42) unchanged;
    non-issues: optional Jina `Release` fetch HTTP 422 (octet-stream; direct
    endpoint 200), source `SHA256SUMS` vs asset line order only (same 41
    entries, both 41/41 OK).
  - **Final live verification on VM106 (released packages): 63/63 PASS, 0
    FAIL** (`/var/lib/eblocker-vm/evidence/4.6.12/vm106-final/REPORT.md`):
    Before-Baseline & APT Upgrade/Reboot 13/13 (exact 4.6.11 baseline before;
    APT update via `https://10.0.17.138/eblocker stable` RC 0, 5 upgrades =
    four app packages `4.6.12.20261231064930` + lists
    `3.1.0~daily+20261231065039`, 0 new/removed, no manual debs,
    CoreDNS/OpenSSH/Squid/network-tools unchanged, reboot + 4.6.12 baseline);
    Default Posture & License Domain 8/8 (guard unit enabled/ordered,
    `activation-missing` → `lockdown enforced`, exit 0; both shadow root
    fields exactly `!` (4.6.11 locked `!`-prefixed hash len 74 and
    `/etc/shadow-` hash len 73 → len 1, 0640 0:42), root L, SSH
    disabled/stopped, port 22 closed, no drop-ins/keys; developer inactive,
    default `serverUrl=https://apt-eblocker.clawsucht.eu/license`, 19/19
    protected endpoints 403, UI License card inactive/no Developer nav 3/3);
    Tamper Test Inactive 3/3 (root password via `chpasswd` + root/dev keys +
    drop-in + SSH port 22 → reboot → both shadow root fields `!`, root L, SSH
    disabled/stopped, port 22 closed/refused, drop-in/keys removed, exit 0);
    Fail-Closed Token Cases 4/4 (malformed JSON `activation-invalid`, unknown
    kid `token-key`, bad signature `token-signature` each lockdown both
    shadow files/SSH/port 22/drop-in/keys, exit 0, no valid token left);
    Active Positive Test & Deactivation Hash Removal 7/7 (activation across
    reboot leaves root P, SSH active/port 22, drop-in/keys and token
    byte-identical, guard log `activation is valid ... leaving root/SSH
    unchanged`; deactivation removes token/debug/SSH/drop-in/keys, root L
    and both shadow root fields `!` via hash-removing helper, reboot
    confirms); UI 4.6.12/Message Center/Core Smoke 11/11 (raw UI default
    3/3, Splash EN+DE 4.6.12 3/3 with 3 highlights/link `v4.6.12`, Message
    Center 1/1, core smoke 7/7); Functional Regression 9/9 (DNS
    UDP/TCP/5300 `example.com`, localzones+cleanup, HTTP/HTTPS 200,
    QUIC/HTTP/3 200 verify=0 via 3140, TLSF/Cert/ICAP active, EICAR
    `/no-ct/eicar` + `/download/eicar.bin` blocked without EICAR bytes,
    harmless download byte-identical, modes OFF/false/OFF); Final Cleanup &
    Verification 8/8 (final boot
    `60f5994d-3be9-4197-9e06-677876d2e38d`, 4.6.12 packages, dpkg-list SHA
    `b124b18d…624f`, `apt list --upgradable` empty, counts 16/18/8/19/14/7,
    Corefile `4ed8ecaa…44f8` and `/etc/hosts` `5c2f3d2b…0616`
    byte-identical, modes OFF/false/OFF, both shadow root fields `!`, no
    token/debug/drop-ins/keys, 0 failed units, 10 core services
    `NRestarts=0`, 0 App/Journal ERROR, temp/PVE/host routes cleaned).
    Defects: none; observations: before boot `c4d1761c…` was the exact 4.6.11
    baseline (stale lists candidate refreshed in step 2), the 4.6.12 guard
    removes the empty `/etc/ssh/eblocker-developer` directory, harness-only
    expectation corrections documented.
  - **No new 4.6.12 VM/RPi images** (latest VM 4.6.4, latest RPi 4.6.8; Pi
    off/not on site; manifests/context unchanged; `artifacts/SHA256SUMS` 4
    lines, `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, context
    `SHA256SUMS` 4/4). Prep checks at release: Maven 3176 icapserver tests (7
    skipped) incl. `DeveloperBootGuardPackagingTest` 4 tests + 86
    certificate-validator + baseconfig 0; Vitest 695/695 in 52 files;
    typecheck/five SPAs; Go license-server 129 PASS lines + `go vet`; CI
    release-assets 7/7 (after PR #68), developer-scripts 35/35,
    security-hardening 9/9, CoreDNS 4/4, Squid 8/8, QUIC 6/6, helpers 8/8 +
    8/8; shellcheck 0, config-reference 426 keys, markdown links 0 missing.
    Evidence:
    `/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-hotfix/hagezi,release-apt,vm106-final,docs-final}/REPORT.md`
    and `/var/lib/eblocker-vm/evidence/lists-release-cleanup/REPORT.md`.
    Follow-ups (not 4.6.12 blockers): guard boot-time/manual-unit limit
    (runtime root `systemctl start ssh` while inactive corrected only at the
    next boot; invalid activation state not auto-deleted by a running
    icapserver); Debian Bookworm OpenSSL (announced 2026-01-26)/sudo/glibc/
    polkit fixes; RPi kernel 6.12.25 separately; long-term `script_wrapper`
    helper split; CI timing flake `tests/ci/test-squid-boot-race.sh`; F2/F3
    backup-import follow-ups; H4 explicit forward proxy 3128; npm 5 moderate
    dev-chain advisories (`npm audit --omit=dev`: 0); operator custody of
    license signing key/rotation secret/admin password hash;
    trademark/legal review.

## [4.6.11] - 2026-12-31

- **Developer Mode and license service (PR #58, merge `2fbe6af4`; parents
  `3bf8aa9c` + `7054dbe6`) and license-domain follow-up (PR #60, merge
  `3fd859b0`; parents `2fbe6af4` + `fbcdb70a`), based on `origin/main`
  `3fd859b0`:**
  - **License service on the APT host:** standalone Go module
    `tools/license-server` (container `eblocker-license-server`, host port
    `10.0.17.83:18091`, state `/var/lib/eblocker-license/`) holds the standard
    license (`FAMLFT`, features `WOL,BAS,PRO,FAM`), shows a rotating
    8-character developer key (HMAC-SHA256 current+previous 60 s time step,
    unambiguous alphabet) on a bcrypt-protected, rate-limited admin page with
    `HttpOnly; Secure; SameSite=Strict` session cookie and no external assets,
    and issues Ed25519-signed, device-bound activation tokens without expiry
    (`POST /license/api/v1/developer/activate`, `GET /license/healthz`).
    `setup-server.sh --init` initializes state/keys without overwriting
    existing files or silently regenerating a missing signing key, applies
    idempotent `DOCKER-USER` rules allowing TCP `18091` only from ShieldPM
    (`10.0.17.138`), and trusts forwarding headers only from that proxy. No
    device registry, statistics, heartbeat or server-side deactivation exists.
    `workflows/proxmox/configure-shieldpm-license.sh` adds TLS-only
    `location /license/` proxying to both the `10.0.17.138` and
    `apt-eblocker.clawsucht.eu` vhosts with backups, `nginx -t` rollback and
    idempotent updates. `GET /license/` redirects (`302`) to
    `/license/admin`; canonical external access is
    `https://apt-eblocker.clawsucht.eu/license/` (same domain as APT
    updates), while LAN-IP URLs are internal test/diagnostic fallbacks only.
    Internal tests where OPNsense does not resolve or hairpin the domain use
    a temporary `/etc/hosts` entry (`10.0.17.138 apt-eblocker.clawsucht.eu`)
    and restore it afterwards.
  - **Device activation and tools:** config keys
    `developer.license.server.url` (default
    `https://apt-eblocker.clawsucht.eu/license`) and
    `developer.mode.state.dir` (default `/opt/eblocker-icap/developer`);
    `DeveloperModeService`/`DeveloperActivationClient` verify tokens offline
    with the embedded Ed25519 public key and device UUID, persist activation in
    `activation.json` (`0600` in `0700` dir; survives reboots/updates) and
    tear down all privileged state on deactivate/invalid token/factory reset.
    Admin console REST API and settings UI add activation/deactivation on the
    License page plus a Developer page and xterm.js web console: root password
    (stdin only, min 8), SSH toggle/status, authorized keys
    (`/etc/ssh/eblocker-developer/authorized_keys`), live logs (allowlisted
    sources, 50-500 lines), per-service debug switches (Squid, Unbound,
    ICAP log4j2, TLS forwarder `EBLOCKER_TLS_FORWARDER_VERBOSE=1`/`-verbose`,
    QUIC proxy `EBLOCKER_QUIC_PROXY_VERBOSE=1`/`-verbose` minimal
    request/connection logs without payloads or query strings),
    allowlisted service restarts, eBlocker CA details/download/regenerate/
    cache clear, ping/traceroute/DNS/system tools, and a one-time-ticket
    fixed 100x30 `/bin/login` web console (15 min idle timeout). Privileged
    actions use strict allowlisted `developer_*` helper scripts via
    `script_wrapper`; `icapserver.service` adds only `/etc/ssh`, `/etc/unbound`
    and `/etc/systemd/system` to `ReadWritePaths`, keeping `/etc` and
    `/etc/shadow` read-only by running `chpasswd`/`passwd -l root` in
    transient `systemd-run` units outside the sandbox.
  - **Packaging, images and factory reset:** `eblocker-baseconfig` depends on
    `openssh-server` (10.7p2 from the eBlocker APT repo) and its postinst stops
    and disables `ssh.service`/`ssh.socket` unless an active Developer Mode
    drop-in or VM image build marker is present; `tools/vm/build-vm-image.sh`
    keeps `openssh-server`/`openssh-sftp-server` installed but disabled, stops
    any listener, removes `/etc/ssh/ssh_host_*` and cloud-init/developer
    drop-ins, removes the build user, locks root and verifies installed/
    disabled/no-host-keys/locked-root offline; `factory_reset` removes
    `/opt/eblocker-icap/developer/`, disables/stops SSH, removes the developer
    drop-in, allowed-keys directory and `/root/.ssh/authorized_keys`, locks
    root, removes Unbound/TLS-forwarder/QUIC-proxy debug drop-ins and runs
    `systemctl daemon-reload` while keeping device SSH host keys. Because a
    UI-triggered reset runs inside the `icapserver.service` sandbox
    (`ProtectSystem=strict`, `ProtectHome=true`), root locking and legacy
    `/root/.ssh/authorized_keys` removal go through `developer_root_lock`
    (transient `systemd-run --wait` units outside the sandbox, direct fallback
    in image-build chroots) and failures abort the reset instead of being
    ignored. `tools/rpi/build-rpi-image.sh` now includes the pinned OpenSSH
    backport packages in both modes and keeps the default RPi image consistent
    with the VM image (`openssh-server` installed, `ssh.service`/`ssh.socket`
    disabled and unmasked, no port-22 units enabled, no host keys, root locked;
    root-SSH mode remains an explicit opt-in).
  - **CI and docs:** `.github/workflows/verify.yml` adds
    `tools/license-server` Go tests (Go 1.27.5) and
    `tests/ci/test-developer-scripts.sh` (extended with sandbox, packaging,
    factory-reset, image-build, CI and docs checks);
    `docs/configuration-reference.md` regenerated with 426 keys; new
    `docs/DEVELOPER_MODE.md`; `docs/APT_SERVER.md`,
    `workflows/proxmox/README.md`, `README.md`, `docs/README.md` and
    `docs/VM_IMAGE.md` updated. No release tag, image build or package build
    was performed as part of this change.
  - **License-domain follow-up (PR #60, merge `3fd859b0`, commit
    `fbcdb70a`):** `GET /license/` now redirects (`302`) to `/license/admin`;
    canonical external access is
    `https://apt-eblocker.clawsucht.eu/license/` (same domain as APT
    updates), while LAN-IP URLs are internal test/diagnostic fallbacks only;
    internal tests where OPNsense does not resolve/hairpin the domain use a
    temporary `/etc/hosts` entry (`10.0.17.138
    apt-eblocker.clawsucht.eu`) restored afterwards; documented in
    `docs/DEVELOPER_MODE.md`, `tools/license-server/README.md`,
    `docs/APT_SERVER.md` and `workflows/proxmox/README.md`.
  - **Release preparation, verification and history (2026-12-31; historical preparation, final release below):** project
    version bumped 4.6.10 -> 4.6.11 (POMs root/parent/baseconfig/
    certificate-validator/icapserver/ui, `eblocker-ui/package.json`/
    `package-lock.json`, `eblocker-lists` dependency
    `eblocker-icapserver:4.6.11`); current-version references updated in
    scripts/CI fixtures/workflow examples/build scripts/issue template/log
    strings/docs (`tests/ci/test-release-assets.sh` app fixture
    `4.6.11.20261231000000`, `test-quic-proxy-unit.sh` comment,
    `tools/vm/build-vm-image.sh`, `workflows/eblocker/build-*.sh`,
    `workflows/lists/build-eblocker-lists-deb.sh`, `workflows/README.md`,
    `subprojects/README.md`, `eblocker-icapserver/readme.md`,
    `.github/ISSUE_TEMPLATE/bug_report.yml`, `.github/workflows/release.yml`);
    historical 4.6.10 and older references/sections preserved. DE/EN splash/
    release-notes/menu/controlbar messages target eBlockerOS `4.6.11` (link
    `https://github.com/shedowe19/eblocker/releases/tag/v4.6.11`) with 3
    highlights (Developer Mode activation against the license service with
    standard license, rotating 8-character developer key and Ed25519
    device-bound token `0600` without expiry; Developer page tabs Access/
    Logs & Debug/Services/Certificates/Tools incl. DNS/system and fixed
    100x30 `/bin/login` PTY web console over Jetty WebSocket with one-time
    ticket; license admin canonical external
    `https://apt-eblocker.clawsucht.eu/license/` with `302` ->
    `/license/admin`, LAN IP internal test fallback only, temporary
    `/etc/hosts` entry) and history note retaining all 4.6.10 and older
    contents. Full-Changelog: `v4.6.10...v4.6.11`
    (`https://github.com/shedowe19/eblocker/compare/v4.6.10...v4.6.11`).
    UI tests/fixtures (`controlbar-helpers`, `controlbar-messages-pause`,
    `settings-app-auth`, `settings-i18n`, `ui-style-regressions`) expect
    `4.6.11`/`v4.6.11` and the new contents with negative assertions against
    stale 4.6.10 current titles/links; `SplashView.vue` renders `LI_4` only
    when present (`i18n.has`). Tests/checks actually run on the prep branch:
    Maven full reactor `./mvnw -B -ntp test` PASS — **3172 icapserver tests
    (0 failures/errors, 7 skipped)** (delta +144 vs 4.6.10 from the 13 new
    Developer Mode test classes), **86 certificate-validator tests**,
    baseconfig 0 tests; Vitest **695/695 tests in 52 files** (delta +87 tests/
    4 files from Developer Mode UI tests), typecheck/five SPA builds PASS; Go
    license-server `go test ./...` PASS (44 top-level tests + 85 subtests =
    129 PASS lines, 0 fail/skip) and `go vet ./...` PASS; CI scripts:
    `test-release-assets.sh` 6/6, `test-developer-scripts.sh` 24/24,
    `test-security-hardening.sh` 9/9, `test-coredns-version.sh` 4/4,
    `test-squid-boot-race.sh` 8/8, `test-quic-proxy-unit.sh` 6/6, CI helper
    tests 8/8 + 8/8. Documentation updated for 4.6.11 preparation
    (`docs/MONOREPO.md`, `docs/VM_IMAGE.md`, `docs/RASPBERRY_PI_IMAGE.md`,
    `docs/APT_SERVER.md` [published snapshot at preparation time v4.6.10],
    `docs/GITHUB_ACTIONS.md`, `docs/ARCHITECTURE.md`, `SECURITY.md`,
    `docs/DATA_FLOW.md`, `docs/UI_MIGRATION.md`, `docs/RUNBOOK.md`,
    `docs/ECOSYSTEM.md`, `docs/README.md`, `README.md`,
    `artifacts/README.md`, `docs/DEVELOPER_MODE.md` example) with 4.6.10 and
    older history preserved. **No new 4.6.11 VM/RPi images** (user decision
    "no new images"): latest VM image remains `4.6.4.20261224160745`, latest
    RPi image remains `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`; Pi is
    off/not on site; manifests/context unchanged. Open follow-ups: Debian
    Bookworm OpenSSL (announced 2026-01-26)/sudo/glibc/polkit fixes; RPi
    kernel 6.12.25 separately; long-term `script_wrapper` helper split; CI
    timing flake `tests/ci/test-squid-boot-race.sh`; F2 backup import
    `includeKeys=true` SSL-context rebind and F3
    `UsersBackupProvider`/`importDevices` side effects; H4 explicit forward
    proxy 3128 pre-existing intercept behavior; npm 5 moderate dev-chain
    advisories (`npm audit --omit=dev`: 0); operator custody/backup of the
    license signing key, rotation secret and admin password hash (losing the
    key only affects new tokens). Prep evidence:
    `/var/lib/eblocker-vm/evidence/4.6.11/prep/REPORT.md`. No release tag,
    GitHub release, image/package build, APT sync, VM106/Pi change or secret
    was part of this preparation commit; at preparation time the published
    release remained `v4.6.10`.

  - **Final 4.6.11 release (2026-12-31):** annotated tag `v4.6.11` uses
    tag object `494d79dfd3c57eaa84c541013a65789878232f16` (`eBlockerOS
    4.6.11`) dereferencing to merge commit
    `204299e70309e2294184e40b941e6bff2424efd5` (PR #61; parents `3fd859b0` +
    `0d2cdcb8`; prep commit `0d2cdcb8`, PR Verify run `52899775207` success
    Attempt 1, main Verify run `52901017236` success Attempt 1). GitHub
    Release ID `504918617` (`eBlocker v4.6.11`, latest, `draft=false`,
    `prerelease=false`, published 2026-12-31T04:45:51Z) has **42 assets**
    (41 `.deb` + `SHA256SUMS`, total 249,332,422 B) and 29,099 B DE/EN
    release notes (Full Changelog `v4.6.10...v4.6.11`); `Release packages`
    run `52902391039` (`completed/success`, Attempt 1,
    2026-12-31T04:35:37Z–04:45:54Z, 10m17s, all 7 jobs green). Canonical
    package set `/var/lib/eblocker-vm/final-release-4.6.11/` (41 `.deb` +
    `SHA256SUMS` 4,690 B, SHA-256
    `a51e27d38cb5385039fc262cb07992ef905cbe56795350d83834fe18ffe26113`,
    41/41 OK): app/UI/baseconfig/certificate-validator
    `4.6.11.20261231043649`; `eblocker-lists
    3.1.0~daily+20261231043748`; `eblocker-coredns 0.9-12` (CoreDNS 1.15.0 /
    Go 1.27.5 / go-redis 9.6.3, static, `localzones`); 14 OpenSSH packages
    `1:10.7p2-1+deb12u0.eblocker1`; `eblocker-squid`/`-common
    7.8-1+eblocker4`; `eblocker-network-tools 2.4.5`; 29 backports
    versions-equal to 4.6.10. Content checks confirmed UI 4.6.11 and the 3
    highlights with 0 stale current 4.6.10 titles/links, JAR 4.6.11 with
    Developer Mode/license-domain code, CI fixtures 4.6.11.
    **APT sync:** `EBLOCKER_GITHUB_RELEASE=v4.6.11` attempt 1 exit 0 in
    19 s (`2026-12-31T04:47:23Z–04:47:42Z`); state
    `/var/lib/eblocker-apt/sync/last-sync.json` has `tag=v4.6.11`,
    `requested_release=v4.6.11`, 42 assets/41 packages; source
    `/var/lib/eblocker-vm/debs` and pool
    `/var/lib/eblocker-apt/repo/pool/main` are 41/41 byte-identical to
    `final-release-4.6.11`, 0 old packages/entries, 24 stanzas per
    architecture (7 `all` + 17 each), **505 checks OK / 0 failures**; gpgv
    `InRelease`/`Release.gpg` OK, `eblocker-apt.gpg` SHA-256 unchanged, 13
    production key/APT source files unchanged, `final-release-4.6.10`
    unchanged. APT simulation: `apt-get update` exit 0, 24/24 harness checks
    true, 12 candidates correct, install simulation exit 0 (`0 upgraded, 234
    newly installed`). External via public IP/SNI `37.221.92.10`:
    `https://apt-eblocker.clawsucht.eu/eblocker/` HTTP 200 `verify=0`,
    bytes identical, external `Packages` 24 stanzas with app
    `4.6.11.20261231043649`, external `InRelease` gpgv exit 0; LAN
    `https://10.0.17.138/eblocker` and
    `http://10.0.17.83:18090/eblocker` HTTP 200. Notes: source `SHA256SUMS`
    differs from the release asset only in line order (same 41 entries, both
    41/41 OK); hosted `eblocker-lists` uses `.daily+` alias, canonical
    `~daily+` restored in metadata; optional `r.jina.ai` Release fetch
    returned HTTP 422 (`application/octet-stream`, direct endpoint HTTP
    200) — non-issue.
    **Final VM106 live verification (released 4.6.11 packages):** VM106
    passed **72/72 checks, 0 FAIL** (categories: Upgrade & Baseline 4.6.11
    17/17; Default Posture & License Domain 8/8; Developer Mode
    Activation/Features/Teardown 16/16; UI 4.6.11 11/11; Functional
    Regression 9/9; Final Cleanup & Verification 11/11; raw UI subchecks
    default 3/3, activation 7/7, deactivation 5/5): APT update 4.6.10 →
    4.6.11 via `https://10.0.17.138/eblocker stable`: 5 upgrades (four app
    packages `4.6.11.20261231043649`, lists
    `3.1.0~daily+20261231043748`) + 2 expected newly installed
    `openssh-server`/`openssh-sftp-server`
    (`1:10.7p2-1+deb12u0.eblocker1`, baseconfig Depends), 0 removals;
    reboot; CoreDNS `0.9-12`/Squid `7.8-1+eblocker4`/network-tools `2.4.5`
    unchanged; final `openssh-server` installed but SSH disabled/stopped/
    port 22 closed/root locked (`passwd -S root` L). Default posture:
    inactive, default `serverUrl =
    https://apt-eblocker.clawsucht.eu/license` (no
    `configuration.properties` override), 19/19 protected developer
    endpoints 403, UI License page Developer card inactive (key input +
    Activate) with no Developer nav entry. Activation via default domain in
    UI (baseline `/etc/hosts` already had `10.0.17.138
    apt-eblocker.clawsucht.eu`, hash `5c2f3d2b…0616` byte-identical): token
    `0600` in `0700`, Ed25519 valid, claims `v=1`/`kid=1`/device-bound;
    reboot → token byte-identical, same `activatedAt`, 0 errors, 10 services
    `NRestarts=0`; domain endpoints 200 (`healthz`), 302 (`/license/` →
    `/license/admin`), 200 (admin) with system CA verify=0. Developer
    features/teardown: root password via API (never logged), SSH key +
    enable (drop-in/authorized_keys/port 22/`ssh.service` active) → key
    removed via API + disable (drop-in gone/port 22 closed), console ticket
    200 (64-hex, 30 s, no session), debug on→off (all off, drop-ins gone);
    UI confirm deactivation → inactive, token/keys/drop-ins/debug gone, root
    L, SSH off, 19/19 403, Developer nav gone. UI: Splash EN+DE 4.6.11 (3
    highlights, link `v4.6.11`), Message Center 4.6.11, core UI smoke 7/7.
    Regression 9/9: DNS UDP/TCP/5300, localzones + cleanup, HTTP/HTTPS 200
    example.com, QUIC/HTTP3 200 `verify=0` via 3140, TLSF/Cert/ICAP active,
    EICAR `/no-ct/eicar` and `/download/eicar.bin` blocked without EICAR
    bytes, harmless download byte-identical, modes restored OFF/false/OFF.
    Final state: boot ID `1f1c2e60-7f48-4ef8-991d-e4e30c7ff6c0`; VM106
    remains on released 4.6.11 packages (no rollback); dpkg-list SHA
    `07375489…1f29`; `apt list --upgradable` empty; counts 16/18/8/19/14/7;
    Corefile `4ed8ecaa…44f8` and `/etc/hosts` `5c2f3d2b…0616`
    byte-identical; modes OFF/false/OFF; developer dir empty, no
    token/debug/drop-ins/keys; 0 failed units, 10 core services
    `NRestarts=0`, 0 App/Journal ERROR in final boot; temp/PVE/host routes
    cleaned; repo clean. Defects: none in 4.6.11 scope; harness-only
    first-run parser/comparison fixes (02/06/13) preserved in
    `logs/*-first-run.json`, re-evaluated read-only, no checks weakened.
    Non-blocking note: 4 transient Squid journal ERROR during regression
    mode toggling (service active, `NRestarts=0`), final clean boot 0
    errors. **No new 4.6.11 VM/RPi images** (latest VM image 4.6.4, latest
    RPi image 4.6.8; Pi off/not on site); context/manifests unchanged.
    Evidence:
    `/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.
    Post-release follow-ups (not 4.6.11 blockers): Debian Bookworm OpenSSL
    (announced 2026-01-26)/sudo/glibc/polkit, RPi kernel 6.12.25 separately,
    long-term `script_wrapper` helper split, CI timing flake
    `tests/ci/test-squid-boot-race.sh`, F2/F3 backup-import follow-ups, H4
    explicit forward proxy 3128, npm 5 moderate dev-chain advisories (`npm
    audit --omit=dev`: 0), operator custody/backup of license signing key,
    rotation secret and admin password hash, trademark/legal review.
    `[4.6.12]` above contains the merged 4.6.12 boot-time Developer-Mode
    guard (PR #62, merge `750bec2c`, commit `3548c364`;
    `DeveloperBootGuardPackagingTest` 4 tests, main now 3176 icapserver
    tests).

## [4.6.10] - 2026-12-30

- **Security hardening and OpenSSH 10.7p2 backport (PR #56, merge `4335b3b1`;
  parents `5d2980d5` + `c9cf88a1`; commits `0098e03d` security hardening,
  `11a81e2d` VM106 fix round H1–H3, `0c0fd626` OpenSSH 10.7p2 backport,
  merge `c9cf88a1`):**
  - **ICAP loopback binding (H1-related):**
    `eblocker-icapserver/src/main/resources/configuration.properties` adds
    `icapBindAddress = 127.0.0.1`; `EblockerIcapServer` injects the property,
    falls back to `127.0.0.1` for null/blank values and binds explicitly to
    `new InetSocketAddress(bindAddress, port)` instead of the wildcard
    address. There are no external ICAP clients: Squid, `eblocker-quic-proxy`
    and `eblocker-tls-forwarder` consume ICAP locally. The generated firewall
    has no port-1344 allow rule and loopback binding makes 1344 unreachable
    from `eth0`. JUnit `EblockerIcapServerTest.bindsToLoopbackByDefault` and
    `SecurityHardeningPackagingTest` guard property/fallback behavior and the
    absence of a `0.0.0.0` default; `docs/configuration-reference.md` is
    regenerated (424 keys) and `docs/ARCHITECTURE.md` documents the loopback
    endpoint.
  - **Systemd hardening of the five core services:** `eblocker-coredns`,
    `certvalidator`, `squid` (source unit plus an `eblocker-baseconfig`
    drop-in at `/etc/systemd/system/squid.service.d/90-eblocker-hardening.conf`)
    and `unbound` (drop-in `/usr/lib/systemd/system/unbound.service.d/eblocker-hardening.conf`
    shipped by `eblocker-coredns`) run with `NoNewPrivileges=true`,
    `ProtectSystem=strict` (`squid`: `full`), `ProtectHome=true`,
    `PrivateTmp=true`, `ProtectKernelTunables/Modules=true`,
    `ProtectControlGroups/Clock/Hostname=true`,
    `RestrictNamespaces/Realtime/SUIDSGID=true`, `LockPersonality=true`,
    restricted `RestrictAddressFamilies`, minimal `CapabilityBoundingSet`,
    empty `AmbientCapabilities` and explicit `ReadWritePaths`.
    `icapserver` uses the documented NNP-neutral profile
    (`NoNewPrivileges=false`, `ProtectSystem=strict`, `ProtectHome=true`,
    `PrivateTmp=true`, `ProtectControlGroups=true`, 12 minimal capabilities
    and explicit `ReadWritePaths`) because the backend invokes setuid-root
    `/opt/eblocker-network/bin/script_wrapper` helpers and systemd 252
    implicitly applies `PR_SET_NO_NEW_PRIVS` for the stricter directives
    (`ProtectKernelTunables/Modules`, `ProtectClock`, `ProtectHostname`,
    `RestrictAddressFamilies`, `RestrictNamespaces`, `RestrictRealtime`,
    `RestrictSUIDSGID`, `LockPersonality`); those nine directives are
    intentionally absent from `icapserver.service` and guarded by tests.
    Helper-script compatibility: `enable_ip6` restarts `systemd-sysctl.service`
    (host unit) with `sysctl -p` fallback, `ipset-check-support` treats
    `modprobe` as best-effort and verifies autoload via a temporary ipset, and
    `updates-recovery-start` launches `dpkg --configure -a` in a transient
    `systemd-run` unit outside the ICAP sandbox with direct fallback. JUnit
    `SecurityHardeningPackagingTest` (9 tests) and
    `tests/ci/test-security-hardening.sh` (9 checks, wired into
    `.github/workflows/verify.yml`) guard the units/drop-ins/scripts; Squid
    parsing (`squid -k parse`), Unbound `unbound-checkconf`/start/CHAOS
    hiding, `systemd-analyze verify` (all five units) and systemd-run
    NNP/setuid behavior were verified in throwaway Bookworm containers.
  - **Squid reload under restricted capabilities (H2-related):**
    `squid_reconfigure` no longer uses `pidof`/procfs process matching;
    it checks `systemctl is-active --quiet squid.service` and reloads via
    `systemctl reload squid.service`, with `/run/squid.pid` + `service squid
    reload` as fallback and `service squid start` if not running. Mode-switch
    reloads (download gate STANDARD↔OFF) reload Squid without restart under
    the restricted capability set.
  - **Version hiding (H3-related):** `squid.static` enables
    `httpd_suppress_version_string on` and `reply_header_access Server deny
    all` (`via off` remains; `X-Cache`/`Via`/`X-Squid-Error` etc. remain
    denied); `eblocker-dnssec.conf` enables Unbound `hide-identity: yes` and
    `hide-version: yes`. Guarded by `SquidStaticConfigTest`,
    `TestUnboundConfigHidesIdentityAndVersion`, JUnit and CI checks.
  - **sysctl hardening:** `eblocker-baseconfig` installs
    `/etc/sysctl.d/90-eblocker-hardening.conf` with
    `kernel.kptr_restrict = 1`, `kernel.yama.ptrace_scope = 1`,
    `kernel.kexec_load_disabled = 1`, `net.core.bpf_jit_harden = 2` and a
    documented comment only for `net.ipv4.conf.all.rp_filter` (remains `0`
    for the transparent proxy/router). `postinst` applies the file with
    `sysctl -p` (`|| true`), runs `systemctl daemon-reload` and
    `systemctl try-restart squid.service` for the drop-in.
  - **Dev-build verification (including fix round):** the first hardening dev
    build failed on VM106 in H1 (`icapserver` did not start), H2 (Squid
    reload) and H3 (Server header); commit `11a81e2d` fixed all three and is
    part of this release, not an open issue. The final Build2 retest passed
    **140/140 checks**: H1 7/7 (`NoNewPrivs: 0`, listener only
    `127.0.0.1:1344`, Admin/UI 200, no override), H2 4/4 (download
    STANDARD↔OFF reload increments, PID unchanged, gate effective, 10/10
    EICAR fallback cases blocked, network smoke 26/26), H3 5/5 + header audit
    2/2 (403 and normal traffic without Server/Via/version), ICAP bind 4/4,
    systemd units 10/10, sysctl 2/2, consumers 26/26 + 5/5 + 18/18 + 6/6,
    DNS/local-zones/UI/DoT regression PASS and rollback to 4.6.9 PASS
    (baseline restored, no residues). Evidence:
    `/var/lib/eblocker-vm/evidence/security-hardening-4610/vm106-hardening-retest/REPORT.md`
    and `.../REPORT-hardening.md`; security audit basis
    `/var/lib/eblocker-vm/evidence/security-check-2026-12/`.
  - **OpenSSH 10.7p2 Bookworm backport:** `workflows/backports/build-bookworm-backports.sh`
    pins Debian-sid `openssh_10.7p2-1.dsc`, `openssh_10.7p2.orig.tar.xz` and
    `openssh_10.7p2-1.debian.tar.xz` SHA-256 checksums; the Bookworm patch
    updates the changelog/control lines (`libselinux1-dev`, no
    `libwtmpdb-dev`/`--with-wtmpdb`, `/lib/systemd/system`), verification
    expects `OpenSSH_10.7p2`, and README/CI/release-asset/APT-sync/image/
    publish references are updated. 14 `.deb` packages (7 amd64 + 7 arm64:
    client, common, server, sftp-server, tests, ssh, askpass-gnome) carry
    version **`1:10.7p2-1+deb12u0.eblocker1`**. Container verification
    passed on both architectures and VM106 verified **41/41 checks** (only
    `openssh-client`/`openssh-common`, no sshd/port 22, `ssh -V` =
    `OpenSSH_10.7p2 Debian-1+deb12u0.eblocker1, OpenSSL 3.0.22 25 Aug 2026`,
    eBlocker smoke 4/4, rollback to 10.6p2 13/13 + final 13/13 PASS). Evidence:
    `/var/lib/eblocker-vm/evidence/security-hardening-4610/REPORT-openssh107.md`
    and `.../vm106-openssh107/REPORT.md`.
  - **CoreDNS 0.9-12:** `0.9-11` added the hardened `eblocker-coredns.service`,
    the Unbound hardening drop-in and `hide-identity`/`hide-version`;
    `0.9-12` is a clean package rebuild for the VM106 retest without code
    changes (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3). The `localzones`
    plugin from 4.6.9 is retained; `tests/ci/test-coredns-version.sh`,
    `test-release-assets.sh`, `tools/rpi/build-rpi-image.sh` and
    `workflows/eblocker/build-external-packages.sh` expect 0.9-12 and its
    packaged unit/drop-in/DNSSEC config.
- **DNS over TCP/53 for clients (field-test feedback 4.6.9; commits
  `d471cc9f`, `636c7869`, `aa645d9a`):**
  - **Firewall/NAT:** `Rule.dnsTcp()` and `TableGeneratorIp4`/
    `TableGeneratorIp6` now mirror every UDP/53 DNS redirect to **TCP/53** in
    addition to UDP/53 to CoreDNS `:5300` (IPv4 and IPv6): direct queries to
    the eBlocker IP, generic `eth0`/mobile VPN clients when the DNS firewall
    is enabled, loopback OUTPUT `127.0.0.1:53 → 5300` and IPv6 MAC/IP
    redirects. Previously the generated NAT matched only UDP/53
    (pre-existing UDP-only DNAT, not a 4.6.9 regression; `Rule.dns()` was
    `udp().destinationPort(53)`), so direct client TCP/53 was refused and
    clients could not retry truncated answers over TCP. Tor DNSPort (`9053`)
    stays UDP-only when the DNS firewall is disabled; DoT/DoQ port 853
    blocking and the filter tables remain unchanged. `RuleTest`,
    `TableGeneratorIp4/6Test` and iptables golden files were updated.
  - **CoreDNS behavior:** CoreDNS already listens on TCP+UDP 5300; views,
    `domainfilter`/`filterstats`, `hosts`, blocklists, `localzones`, cache
    and `forward` apply over TCP. Direct client TCP/53 queries and the
    client's TC-bit retry after a large UDP answer work again. **Upstream TCP
    fallback** (`localzones` on TC or for TCP clients; `forward`
    UDP-with-TCP fallback) already existed before 4.6.10 and is separate from
    the client TCP/53 path. New Go integration test `636c7869` covers the
    filtered view (`domainfilter` + `localzones` + cache) and upstream TCP
    over TCP.
  - **Diagnostics, docs and UI:** `localzones` `/stats` counters only include
    queries answered by the plugin; connections refused before CoreDNS (for
    example an unreachable DNS port or refused TCP connection) are not counted
    as hits or errors (unchanged error counters do not prove transport
    reachability). `docs/ARCHITECTURE.md`, `docs/DATA_FLOW.md`,
    `docs/DNS_SECURE_MODES.md` and `docs/RUNBOOK.md` distinguish client
    TCP/53 transport from upstream TCP fallback; the DE/EN localzones
    diagnostics hint was updated (`aa645d9a`).
  - **Verification and limits:** VM106 dev build
    (`4.6.10~dev20261230...`) passed **74/74 checks** (NAT IPv4 +3 / IPv6 +30
    TCP/53 rules, UDP/TCP parity, direct/generic IPv6 MAC/IP redirects, TCP/53
    UDP parity, TC-bit/client TCP retry/upstream TCP, filter/blocklist over
    TCP, `/stats` refused-connection scope, UI hint) with clean rollback to
    4.6.9 (0 TCP/53 rules, TCP/53 refused again, baseline exact). Evidence:
    `/var/lib/eblocker-vm/evidence/dns-tcp-feedback-4610/vm106-dev/REPORT.md`,
    `ACCEPTANCE_TESTS.md`, `CONTRACT_ADDENDUM.md`, `live/live_results.json`.
    Limits: IPv6 host rules are added dynamically by eBlocker (observed
    31/31 UDP/TCP after IPv6 tests); `::1:53` still has no IPv6 loopback
    OUTPUT rule (existing UDP boundary; `::1:5300` works); `tun33` and
    Tor/VPN views were not live-tested (covered by unit/golden/Go tests);
    live VM106 coverage used direct eBlocker IP and generic `eth0`.
    Tests: Java **3028 tests (0 failures/errors, 7 skipped)** + 86
    certificate-validator, Go **110 PASS**, UI **608/608 in 48 files**.
- **Known follow-ups / out of scope (not 4.6.10 blockers):** Debian Bookworm
  fixes for OpenSSL (upstream fix announced for 2026-01-26), sudo,
  glibc and polkit remain pending; the RPi image stays on kernel 6.12.25
  and is tracked separately; a long-term split of the `script_wrapper`
  helpers to allow stricter `icapserver` sandboxing remains future work;
  the known timing flake `tests/ci/test-squid-boot-race.sh` failed PR #56
  CI Attempt 1 (“wait helper timed out too early (456 ms)”), Attempt 2/rerun
  was green and the test was not weakened; H4 (explicit forward proxy on
  port 3128) is pre-existing intercept behavior and was not changed. DNS
  over TCP/53 limits: dynamic IPv6 host rules, existing `::1:53` IPv6
  loopback boundary, `tun33`/Tor/VPN views covered by unit/golden/Go tests
  but not live-tested.
- **History note and package versions:** all 4.6.9 contents (local DNS
  zones with per-zone forwarding, CoreDNS `localzones` plugin, admin API,
  backup validation, diagnostics and “Lokale DNS-Zonen” UI tab), 4.6.8
  (Controlbar readable/decoded/masked blocked URLs, Squid
  `missing_content_type` ACL fix), 4.6.7 (download gate through Squid
  RESPMOD/QUIC, Controlbar blocked-request details), 4.6.6
  (WebSocket/WebTransport handshake fix) and 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1
  contents remain included. `eblocker-squid`/`eblocker-squid-common` stay
  `7.8-1+eblocker4`, `eblocker-network-tools` stays `2.4.5`, the 29 Debian
  Bookworm security backports keep their count with the OpenSSH version
  updated to 10.7p2, and `eblocker-lists` stays
  `3.1.0~daily+…`. **No new 4.6.10 VM/RPi images are built**
  (user decision carried forward): the latest VM image remains
  `4.6.4.20261224160745`, the latest RPi image remains
  `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`; Pi is off/not on site.
- **Version, release notes, splash and message center:** application POMs
  (root, parent, baseconfig, certificate-validator, icapserver, ui),
  `eblocker-ui/package.json`/`package-lock.json`, the `eblocker-lists`
  dependency on `eblocker-icapserver:4.6.10` and current-version
  docs/scripts/CI fixtures are bumped to **`4.6.10`** (`eblocker-parent`
  `java-jwt` remains `4.6.2`). DE/EN splash, release-notes menu/toolbar and
  controlbar release/patch messages target eBlockerOS `4.6.10` (link
  `v4.6.10`) with the four highlights (security hardening/ICAP
  loopback/systemd/Squid reload/header hiding/sysctl including the H1–H3
  fix round; OpenSSH 10.7p2 backport; DNS over TCP/53 for clients incl.
  client TCP/53/TC-bit retry, filter over TCP, separate upstream TCP
  fallback and diagnostics scope; CoreDNS 0.9-12, verification and retained
  history/no new images/follow-ups) and the history note preserving
  4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents.
  Full-Changelog: `v4.6.9...v4.6.10`
  (`https://github.com/shedowe19/eblocker/compare/v4.6.9...v4.6.10`).
  UI tests/fixtures (`controlbar-helpers`, `controlbar-messages-pause`,
  `settings-app-auth`, `settings-i18n`, `ui-style-regressions`) expect
  `4.6.10`/`v4.6.10` and the new contents; old 4.6.9 titles/links are no
  longer expected as current; assertions were extended, none removed.
- **Documentation:** `README.md`, `CHANGELOG.md`, `SECURITY.md`,
  `docs/MONOREPO.md`, `docs/VM_IMAGE.md`, `docs/RASPBERRY_PI_IMAGE.md`,
  `docs/APT_SERVER.md`, `docs/GITHUB_ACTIONS.md`, `docs/ARCHITECTURE.md`,
  `docs/DATA_FLOW.md`, `docs/UI_MIGRATION.md`, `docs/RUNBOOK.md`,
  `docs/ECOSYSTEM.md`, `docs/DNS_SECURE_MODES.md`, `docs/README.md`,
  `artifacts/README.md`, `.github/ISSUE_TEMPLATE/bug_report.yml`,
  `.github/workflows/release.yml`, `workflows/README.md`,
  `workflows/backports/README.md`, workflow build scripts,
  `subprojects/README.md`, `eblocker-icapserver/readme.md` and tool
  defaults updated for 4.6.10 preparation; DNS over TCP/53 merged from
  `feat/dns-tcp-53-4610` with ARCHITECTURE/DATA_FLOW/DNS_SECURE_MODES/
  RUNBOOK/UI hint updates; 4.6.9 final-release records and
  4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3 history preserved.
- **Tests/checks after bump:** see
  `/var/lib/eblocker-vm/evidence/4.6.10/prep/REPORT.md` for final prep
  commit results (UI 608/608 in 48 files, typecheck/build five SPAs, Maven
  3028 icapserver tests incl. 7 skipped + 86 certificate-validator, Go
  110 CoreDNS PASS lines and build/race/vet, CI helper/APT/updater/shell/
  YAML/link checks, including security-hardening, OpenSSH 10.7p2 and DNS
  over TCP/53 fixtures/tests).
- **Preparation step (historical):** no package/image build, APT
  sync/publication, push, tag, GitHub release, VM106/Pi change or forced
  push was performed in the preparation step itself. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.10/prep/REPORT.md`. The final release,
  APT sync and live verification followed as recorded below.
- **Final 4.6.10 release (2026-12-30):** release `v4.6.10` uses annotated
  tag object `186880e995b0bedd0ba700d608de80328b3cf588` (`eBlockerOS 4.6.10`)
  dereferencing to merge commit `89321ba0993afc8ca6914d00a455ad256bb88589`
  (parents `4335b3b1` + `35f2b235`; `main` = `89321ba0`). GitHub Release ID
  `504233110` (`eBlocker v4.6.10`, latest, `draft=false`,
  `prerelease=false`, published 2026-12-30T16:53:29Z) has **42 assets**
  (41 `.deb` + `SHA256SUMS`, 248,829,532 B) and 5,900 B release notes
  (Full Changelog `v4.6.9...v4.6.10`); `Release packages` run
  `52794273972` completed `success` Attempt 1 (16:42:07Z–16:53:33Z, all
  seven build/publish jobs green). Canonical package set
  `/var/lib/eblocker-vm/final-release-4.6.10/` (41 `.deb` + `SHA256SUMS`
  4,690 B, SHA-256
  `9f7c4ebe659896a58ff47211c2f4f179598923fd65afed83d17e0ee42482959a`,
  41/41 OK): app/UI/baseconfig/certificate-validator
  `4.6.10.20261230164612`; `eblocker-lists 3.1.0~daily+20261230164949`;
  `eblocker-coredns 0.9-12` (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3,
  static, `localzones` markers); 14 OpenSSH packages
  `1:10.7p2-1+deb12u0.eblocker1` (no 10.6p2); `eblocker-squid`/`-common
  7.8-1+eblocker4`; `eblocker-network-tools 2.4.5`; 29 backports. Content
  checks confirmed UI 4.6.10 and the four highlights (security hardening,
  OpenSSH 10.7p2, DNS over TCP/53, CoreDNS 0.9-12/verified) with 0 old
  current 4.6.9 titles/links; JAR 4.6.10 with `Rule.dnsTcp`/
  `TableGeneratorIp4`/`TableGeneratorIp6` and `icapBindAddress=127.0.0.1`;
  hardening sysctl, Squid drop-in, systemd profiles, version hiding and
  Squid ACL; OpenSSH 10.7p2 without 10.6p2 markers; CoreDNS 0.9-12 with
  Unbound drop-in/`hide-identity`/`hide-version`/`localzones`; CI
  `release-assets` 6/6, `coredns-version` 5/5, `squid-boot-race` 8/8,
  `quic-proxy-unit` 6/6 and `security-hardening` 9/9.
- **APT sync `v4.6.10`:** state `/var/lib/eblocker-apt/sync/last-sync.json`
  has `tag=v4.6.10`, `requested_release=v4.6.10`, 42 assets and 41 packages
  (`SHA256SUMS` asset ID `972879990`, hash `9f7c4ebe…`); source
  `/var/lib/eblocker-vm/debs` and pool
  `/var/lib/eblocker-apt/repo/pool/main` are 41/41 byte-identical to
  `final-release-4.6.10` with 0 old packages/entries; 24 stanzas per
  architecture, **505 checks OK / 0 failures**, `gpgv`/keyring and 13
  production key/source files unchanged, LAN-CA and ZeroSSL endpoints 5/5
  HTTP 200 `verify=0` and byte-identical, Docker `apt-get update`/install
  simulation **24/24**. Sync attempt 1 succeeded
  (16:54:45Z–16:55:07Z, 22 s, Exit 0); container `eblocker-apt-server`
  was already healthy (no recreate/repair).
- **Final VM106 live verification (released 4.6.10 packages):** VM 106
  passed **285/285 checks, 0 FAIL**
  (`/var/lib/eblocker-vm/evidence/4.6.10/vm106-final/REPORT.md`):
  Upgrade/Baseline 21/21 (8 version upgrades: four app packages
  `4.6.10.20261230164612`, CoreDNS `0.9-12`, lists
  `3.1.0~daily+20261230164949`, `openssh-client`/`openssh-common`
  `1:10.7p2-1+deb12u0.eblocker1`; 1 same-version reinstall
  `eblocker-squid 7.8-1+eblocker4` = 9 APT entries; 0 new installs/
  removals; reboots 24.2/24.2/24.0 s, final boot ID
  `792c118c-5e6a-4065-82d9-5e9402175b53`), Hardening/OpenSSH/Version-Hiding
  34/34 (ICAP only `127.0.0.1:1344` with `NoNewPrivs=0`, five units, sysctl
  `1,1,1,2,0`, Squid/Unbound hiding, header audit, NAT mirroring IPv4 3/3 +
  IPv6 31/31, OpenSSH 10.7p2, no sshd/port 22), DNS over TCP/53 + Localzones
  22/22 (IPv4+IPv6 UDP/TCP/DNSSEC, localzones, TC/client TCP retry/upstream
  TCP, `/stats` scope, domain filter over TCP, generic `eth0`), network
  regression 57/57 (Squid/TLS/Brotli 26/26, HTTP/HTTPS ICAP 5/5, QUIC
  Missing-CA 18/18, HTTP/3 smoke 6/6, cleanup 2/2), UI regression 120/120
  (Splash 2/2, Message-Center 1/1, Branding/Legal/Help 14/14, badge
  `6,34:1` 2/2, Dark 14/14, status filter 19/19 + fixture/cleanup 2/2, nav
  42/42, update 2/2, E2E 22/22) and final cleanup/read-only check 31/31
  (cleanup 11/11, read-only final check 20/20; baseline
  16/18/8/19/14/7, Corefile `0451fb70…fc9f`, 0 failed units, 10 core
  services `NRestarts=0`, `apt list --upgradable` empty, 0 app/journal
  ERROR in the final boot). Transparent deviations: 9 APT entries are 8
  version changes plus the Squid same-version reinstall; missing
  baseconfig conffiles were restored with
  `apt-get install --reinstall --force-confmiss eblocker-baseconfig`;
  an earlier boot had 6 harness-caused app-404 ERROR lines (endpoints
  corrected, final boot 0 ERROR). **No Pi verification** (Pi off/not on
  site).
- **Artefacts/images/context for 4.6.10:** no new 4.6.10 VM or RPi image
  was built; the latest VM image remains `4.6.4.20261224160745` and the
  latest RPi image remains
  `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`. `images/SHA256SUMS`
  12/12 OK, `rpi/SHA256SUMS` 7/7 OK, `artifacts/SHA256SUMS` remains
  4 lines (3 VM 4.6.4 + 1 RPi 4.6.8) and the chat context folder
  `SHA256SUMS` 4/4 OK with VM 4.6.4, legacy VM 4.2.0, RPi 4.6.8 and
  legacy RPi 4.2.0; no 4.6.10 image entries; product images and context
  files byte-identical before/after (read-only checked). Finalization
  evidence: `/var/lib/eblocker-vm/evidence/4.6.10/docs-final/REPORT.md`.
- **Post-release follow-ups (not 4.6.10 blockers):** Debian Bookworm
  OpenSSL (upstream fix announced 2026-01-26)/sudo/glibc/polkit fixes; RPi
  kernel 6.12.25 separately; long-term `script_wrapper` helper split; CI
  timing flake `tests/ci/test-squid-boot-race.sh` (PR #56 Attempt 1, rerun
  green, not weakened); H4 explicit forward proxy 3128 pre-existing
  intercept behavior; F2 backup import `includeKeys=true` SSL-context
  rebind/HTTP-response loss and F3 `UsersBackupProvider`/`importDevices`
  side effects; RPi kernel/base-OS manual update; global IPv6 E2E external;
  Windows-PC test manual; Squid template expansion in
  `icapserver`/`squid_reconfigure`; RPi hardware boot B8 deferred; QUIC
  tunnel/WebTransport limits documented; Dependabot #71 (low, go-redis in
  environment-simulator, rescan pending) and #121 (medium, `minimatch`);
  npm 5 moderate dev-chain advisories (`npm audit --omit=dev`: 0);
  trademark/legal review operator point; DNS over TCP/53 limits (dynamic
  IPv6 host rules, `::1:53` loopback boundary, `tun33`/Tor/VPN views not
  live-tested, Tor DNSPort 9053 UDP-only, `/stats` scope).

## [4.6.9] - 2026-12-30

- **Local DNS zones with per-zone forwarding (PR #54, merge `dd572fe5`;
  commits `301faa92`, `c8a1254a`, `7eb0cd12`, `d605dbe5`, `7ea57cbe`,
  `3e8fc920`, `bb20feaa`):**
  - **Configuration and validation:** `DnsServerConfig` gains the optional
    `localDnsZones` list (empty by default; old configurations and backups
    remain compatible). A rule contains `enabled`, `zone`, `targetAddress`
    (IPv4/IPv6), `port` (default 53), optional `description`,
    `interfaceName` for IPv6 link-local targets and explicit `allowTor`/
    `allowVpn` permissions. Zones are normalized to lowercase with one
    trailing dot; duplicate rules are rejected case-insensitively (including
    disabled rules). Only internal targets are accepted: RFC1918 IPv4,
    IPv6 ULA (`fc00::/7`), IPv6 link-local (`fe80::/10`, interface required)
    and loopback (`127/8`, `::1`) without reserved eBlocker service ports
    (53, 80, 443, 1194, 1344, 3000–3004, 3128, 3130, 3132, 3140, 3443, 5300,
    5354, 5355, 5360–5415, 6379, 7443, 7777, 9000, 9051, 9053, 12346).
    Public, documentation/CGNAT/multicast/broadcast/unspecified, own eBlocker
    addresses, invalid ports/interfaces and control characters are rejected
    with clear `LOCAL_ZONE_*` error codes. `description` is never written to
    the Corefile; the Go plugin validates all tokens again.
  - **CoreDNS 0.9-10 (`localzones` plugin):** `eblocker-coredns` adds the new
    plugin in the chain **hosts → filterstats → domainfilter → template →
    localzones → cache → resolverstats → forward**. The longest matching zone
    wins and covers the zone apex plus real subdomains (not lookalikes such as
    `fritz.box.example.org`). Exact `hosts` records keep precedence; blocks,
    parental controls and access rules remain effective; all record types are
    forwarded over UDP/TCP and IPv4/IPv6 with TCP fallback for truncated (TC)
    answers. NXDOMAIN/NODATA are preserved; bounded retries end in SERVFAIL
    without leaking to the global forwarder, including after timeout or
    negative cache; the AD bit is cleared for all local answers (also cache
    hits and merged CNAMEs). An external CNAME target is re-checked by the
    profile filter and resolved through the regular view chain. Positive and
    negative answers use a per-rule/profile TTL cache; invalid configuration,
    target or enable changes invalidate it via the synchronous Corefile
    reload. Tor/VPN views receive local `REFUSED` without any upstream contact
    unless `allowTor`/`allowVpn` is granted. Corefile and hosts updates are
    atomic with rollback on invalid config/reload failure; with no active
    rules the Corefile remains byte-identical to the previous output. Limits:
    128 concurrent requests per rule, CNAME depth 4 and loop detection.
  - **Admin API, backup and diagnostics:** admin-console-only endpoints
    `GET/PUT /api/adminconsole/dns/config/local-zones`, `POST
    .../local-zones/test` (direct target query with UDP/TCP fallback, 2 s
    timeout, no secrets), `GET .../local-zones/stats` (aggregated per-zone
    Redis counters `hits`/`errors`/`latency`/`last_error` without query names,
    client addresses or device names; cleared on rule changes) and `GET
    .../local-zones/router` (DHCP router suggestion, re-read and re-validated
    on every call). A wrong app context is rejected platform-consistently with
    HTTP 401 `error.token.invalidContext` (no product-code change; route
    security tests extended). `DnsBackup` includes `localDnsZones`, old
    backups restore an empty list, and verify/import validate with the same
    validator. `DnsBackupProvider` now calls `dnsService.setStatus()` only when
    the enabled state actually changes, avoiding the network re-apply that
    previously closed the HTTP connection during backup import; resolvers,
    local records and local zones are always restored/applied.
  - **UI:** new DNS firewall tab “Lokale DNS-Zonen” / “Local DNS zones”
    (`#!/dns/localzones`, state `dnslocalzones`, admin-console context, shown
    with DNS firewall and BAS license) with rule editor (enabled, zone,
    target, port, description, IPv6 link-local interface, `allowTor`,
    `allowVpn`), local validation with the backend error codes, six warning
    notices, diagnostics with refresh, inline test function for 13 record
    types (A, AAAA, SOA, SRV, TXT, CNAME, MX, NS, PTR, CAA, SVCB, HTTPS, ANY),
    DHCP-router takeover only after explicit confirmation (creates an unsaved
    rule with target/port only) and localized `lastError` mapping including
    `upstream failure`; zones are displayed without the trailing dot while the
    backend normal form is sent. DE/EN labels, dark mode, mobile layout
    (single column below 760 px) and accessible labels/ARIA (`aria-expanded`/
    `aria-controls`, `role=alert`/`status`/`region`, keyboard Enter/Space).
  - **Feature evidence:** Go **109/109 PASS** (0 failed/skipped), JUnit 5
    **3016 icapserver tests (7 skipped, 0 failures/errors)** plus 86
    certificate-validator tests, Vitest **608/608 in 48 files**, typecheck and
    five SPAs PASS. VM106 dev-build live backend/API/DNS **11/12** (the only
    point was the 403→401 app-context contract alignment, fixed to the
    platform-consistent 401), UI live **21/21**, E2E via UI-configured rule
    **8/8**, reboot/update persistence **PASS**, rollback to 4.6.8 **10/10**
    (41/41 release debs verified, 16 packages rolled back, Corefile/config/
    state/API/UI exact, new endpoints 404 again). Evidence:
    `/var/lib/eblocker-vm/evidence/local-dns-zones/{backend,ui,live-backend,live-full}/REPORT.md`.
- **Dependabot dependency updates (PR #52 and PR #53):**
  - PR #52 (merge `93240c05`; commit `c8bf2dfe`) updates the Maven Wrapper
    and `org.tukaani:xz` from 1.12 to 1.13 (`eblocker-parent/pom.xml`,
    `.mvn/wrapper/maven-wrapper.properties`, `mvnw`, `mvnw.cmd`);
    `.mvn/wrapper` now uses wrapper 3.4.0 / Maven 3.10.3.
  - PR #53 (merge `2d4c27b0`; commit `94c8fa38`) bumps
    `github.com/andybalholm/brotli` from 1.0.6 to 1.2.7 in
    `eblocker-tls-forwarder/go.mod` and `go.sum`.
- **Known platform-wide follow-ups (not fixed in 4.6.9, observed in live
  verification):** (1) a full configuration backup import with
  `includeKeys=true` still loses the HTTP response because the pre-existing
  `HttpsKeysBackupProvider` → `SslService` → `SSLContextHandler` →
  `EblockerHttpsServer.updateSSLContext()` rebind closes the active HTTPS
  connection; the import completes asynchronously and the zone rule is
  active, while `includeKeys=false` returns HTTP 200; (2) `UsersBackupProvider`
  and `importDevices` cause pre-existing full-import side effects (two unused
  duplicate system users, cleared device IPs, renumbered user/profile IDs).
  Neither affects the dedicated DNS backup round-trip; both remain separate
  follow-ups.
- **History note for users of older versions:** 4.6.8 contained PR #49
  (Controlbar blocked requests readable/decoded/structured/masked, nested
  `ddforward` up to two levels, full masked titles, no new i18n keys; UI
  597 tests in 47 files) and PR #50 (Squid `missing_content_type` ACL quoted
  `^$` interpreted as file path/empty ACL, fixed to unquoted `^$`;
  `STANDARD`/`STRICT` dynamic gate, `OFF` HTML-only; Maven 2964+86, VM106
  live 32/32). 4.6.7 contained PR #47 (download protection gate through Squid
  RESPMOD and QUIC/HTTP3 parity) and PR #48 (Controlbar blocked-request
  details). 4.6.6 contained PR #46 (WebSocket/WebTransport handshake fix).
  All 4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain
  included. Package versions: `eblocker-coredns` **`0.9-10`** (CoreDNS
  1.15.0 / Go 1.27.5 / go-redis 9.6.3); `eblocker-squid`/`-common`
  **`7.8-1+eblocker4`** unchanged; `eblocker-network-tools` `2.4.5` and the
  29 Debian Bookworm security backports unchanged. **No new 4.6.9 VM/RPi
  images are built** (user decision): the latest VM image remains
  `4.6.4.20261224160745`, the latest RPi image remains
  `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`. Pi is not available for
  live verification; final VM106 live verification with the released 4.6.9
  packages passed **245/245** checks plus a 15/15 read-only final check.
- **Version, release notes, splash and message center:** application POMs
  (root, parent, baseconfig, certificate-validator, icapserver, ui),
  `eblocker-ui/package.json`/`package-lock.json`, the `eblocker-lists`
  dependency on `eblocker-icapserver:4.6.9` and current-version
  docs/scripts/CI fixtures are bumped to **`4.6.9`** (`eblocker-parent`
  `java-jwt` remains `4.6.2`). DE/EN splash, release-notes menu/toolbar and
  controlbar release/patch messages target eBlockerOS `4.6.9` (link
  `v4.6.9`) and describe local DNS zones/CoreDNS 0.9-10, Dependabot
  #52/#53, verification results, known follow-ups, no new images and the
  retained 4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents.
  Full-Changelog: `v4.6.8...v4.6.9`
  (`https://github.com/shedowe19/eblocker/compare/v4.6.8...v4.6.9`).
  UI tests/fixtures (`controlbar-helpers`, `controlbar-messages-pause`,
  `settings-app-auth`, `settings-i18n`, `ui-style-regressions`) expect
  `4.6.9`/`v4.6.9` and the new contents; old 4.6.8 titles/links are no
  longer expected as current; assertions were extended, none removed.
- **Documentation:** `README.md`, `CHANGELOG.md`, `SECURITY.md`,
  `docs/MONOREPO.md`, `docs/VM_IMAGE.md`, `docs/RASPBERRY_PI_IMAGE.md`,
  `docs/APT_SERVER.md`, `docs/GITHUB_ACTIONS.md`, `docs/ARCHITECTURE.md`,
  `docs/DATA_FLOW.md`, `docs/UI_MIGRATION.md`, `docs/RUNBOOK.md`,
  `docs/ECOSYSTEM.md`, `docs/README.md`, `artifacts/README.md`,
  `.github/ISSUE_TEMPLATE/bug_report.yml`,
  `.github/workflows/release.yml`, `workflows/README.md`,
  `workflows/backports/README.md`, workflow build scripts,
  `subprojects/README.md`, `eblocker-icapserver/readme.md` and tool
  defaults updated for 4.6.9 preparation and final release; 4.6.8
  final-release records and 4.6.7/4.6.6/4.6.5/4.6.4/4.6.3 history preserved.
- **CI flake note (follow-up, test not weakened):** main Verify run
  `52694464896` on `2d4c27b0` failed in Attempt 1 at the known timing flake
  `tests/ci/test-squid-boot-race.sh` (“wait helper timed out too early
  489 ms”); Attempt 2 succeeded and PR #54 Verify run `52698176498`
  succeeded. The test remains at its existing timing thresholds.
- **Tests/checks after bump:** see the evidence report
  `/var/lib/eblocker-vm/evidence/4.6.9/prep/REPORT.md` for the final prep
  commit results (UI 608/608 in 48 files, typecheck/build five SPAs, Maven
  3016 icapserver tests incl. 7 skipped + 86 certificate-validator, Go
  109/109 and build/race/vet, CI helper/APT/updater/shell/YAML/link checks).
- **Preparation step (historical):** no package/image build, APT
  sync/publication, push, tag, GitHub release, VM106/Pi change or forced
  push was performed in the preparation step itself. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.9/prep/REPORT.md`. The final release,
  APT sync and live verification followed as recorded below.
- **Final 4.6.9 release (2026-12-30):** release `v4.6.9` uses annotated tag
  object `3b0a461b41d2d6dfa26bf3dd583ec2b26420fb06` dereferencing to merge
  commit `8faeb36a115d472677273efdb96063d7ca20d82e` (parents `dd572fe5` +
  `9147994a`; `main` = `8faeb36a`); main Verify run `52702492857` passed
  (`completed/success`, Attempt 1). GitHub Release ID `503581064`
  (`eBlocker v4.6.9`, latest, `draft=false`, `prerelease=false`, published
  2026-12-30T07:36:28Z) has **42 assets** (41 `.deb` + `SHA256SUMS`,
  248,211,496 B) and 4,290 B release notes (Full Changelog
  `v4.6.8...v4.6.9`); `Release packages` run `52702502351` completed
  `success` Attempt 1 (07:23:13Z–07:36:31Z). Canonical package set
  `/var/lib/eblocker-vm/final-release-4.6.9/` (41 `.deb` + `SHA256SUMS`
  4,686 B, SHA-256
  `a1bde57e8beb74ed4628340603dba520eb023832a8194236d6e39aa9c9d07c70`,
  41/41 OK): app/UI/baseconfig/certificate-validator
  `4.6.9.20261230072516`; `eblocker-lists 3.1.0~daily+20261230072917`;
  `eblocker-coredns 0.9-10` (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3,
  static, `localzones` markers); `eblocker-squid`/`-common 7.8-1+eblocker4`;
  `eblocker-network-tools 2.4.5`; 29 backports versions-equal. Content
  checks confirmed UI/JAR 4.6.9 and local-zone markers, Dependabot #52
  (Maven Wrapper 3.4.0/Maven 3.10.3, `xz-1.13.jar`, `xz-1.12` removed) and
  #53 (`brotli v1.2.7` in TLS-forwarder binaries), plus CI scripts
  `coredns-version` 5/5, `release-assets` 6/6, `squid-boot-race` 7/7 and
  `quic-proxy-unit` 6/6.
- **APT sync `v4.6.9`:** state `/var/lib/eblocker-apt/sync/last-sync.json`
  has `tag=v4.6.9`, `requested_release=v4.6.9`, 42 assets and 41 packages;
  source `/var/lib/eblocker-vm/debs` and pool
  `/var/lib/eblocker-apt/repo/pool/main` are 41/41 byte-identical to
  `final-release-4.6.9` with 0 old packages/entries; 24 stanzas per
  architecture, **502 checks OK / 0 failures**, `gpgv`/keyring and 13
  production key/source files unchanged, LAN-CA and ZeroSSL endpoints
  5/5 HTTP 200 `verify=0` and byte-identical, Docker `apt-get update`/
  install simulation **24/24**. Sync attempt 1 succeeded
  (07:39:44Z–07:40:03Z, Exit 0). The APT server container had been stopped
  since 2026-12-27 because its temporary `/tmp` nginx bind-mount source was
  missing; it was recreated non-destructively with the persistent
  `nginx.conf` path (healthy), without changing keys, sources, metadata or
  signatures; the stopped legacy container
  `eblocker-apt-server-broken-20261230` was removed on user request on
  2026-12-30.
- **Final VM106 live verification (released 4.6.9 packages):** VM 106
  passed **245/245 checks, 0 FAIL** plus a 15/15 read-only final check
  (`/var/lib/eblocker-vm/evidence/4.6.9/vm106-final/REPORT.md`):
  6 upgrades (four app packages `4.6.9.20261230072516`, CoreDNS `0.9-10`,
  lists `3.1.0~daily+20261230072917`), 0 new installs/removals, 2 reboots
  (upgrade 25.8 s, persistence 24.2 s), 0 failed units, 10 core services
  `NRestarts=0`, Squid `wait-for-certvalidator` status=0, CoreDNS live
  binary equal to the release binary (`626a69ee…8929`) with `localzones`
  markers, QUIC UDP 3140 and no sshd. Regression/baseline **191/191**
  (DNS/filter 4/4, UI **118/118** including E2E 22/22 with 0 fail/0 skip,
  network 52/52 incl. Squid/TLS/Brotli 26/26, QUIC Missing-CA 18/18 and
  smoke 6/6) and local DNS zones **54/54** (UI **22/22** DE/EN, warnings,
  dark/mobile/a11y, validation, inline A/AAAA/TXT/SRV/large/NODATA/NXDOMAIN/
  timeout/unreachable tests, diagnostics, confirmed router suggestion,
  disable/re-enable and target switch; E2E 8/8 exact answers/TTLs, apex,
  counters 0, Tor/VPN REFUSED, blocklist `169.254.93.109`, AD=0; privacy
  3/3; backup/reboot/F2/F3 14/14). Final baseline: 16 devices / 18 users /
  8 profiles / 19 blockers / 14 filter lists / 7 patterns; Corefile
  `0451fb70…fc9f` exact; `DnsServerConfig`/state/resolver/records exact
  (only new optional `localDnsZones=[]`), hosts/CA/SSL exact, no residues/
  dev packages. Only drift: user/profile IDs renumbered by the known F3
  full import (counts, assignments and device-IP sets restored). Known F2
  (`includeKeys=true`: `RemoteDisconnected` after 0.045 s, asynchronous
  import completes; `includeKeys=false` HTTP 200 in 0.30 s) and F3
  (`UsersBackupProvider`/`importDevices` side effects) remain platform-wide
  follow-ups, not 4.6.9 regressions. **No Pi verification** (Pi off/not on
  site).
- **Artefacts/images/context for 4.6.9:** no new 4.6.9 VM or RPi image was
  built (user decision); the latest VM image remains
  `4.6.4.20261224160745` and the latest RPi image remains
  `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz`. `images/SHA256SUMS`
  12/12 OK, `rpi/SHA256SUMS` 7/7 OK, `artifacts/SHA256SUMS` remains 4 lines
  (3 VM 4.6.4 + 1 RPi 4.6.8) and the chat context folder `SHA256SUMS` 4/4
  OK with VM 4.6.4, legacy VM 4.2.0, RPi 4.6.8 and legacy RPi 4.2.0; no
  4.6.9 image entries; product images and context files byte-identical
  before/after (read-only checked). Finalization evidence:
  `/var/lib/eblocker-vm/evidence/4.6.9/docs-final/REPORT.md`.
- **Post-release follow-ups (not 4.6.9 blockers):** F2 backup import
  `includeKeys=true` SSL-context rebind/HTTP-response loss; F3
  `UsersBackupProvider`/`importDevices` side effects; CI timing flake
  `tests/ci/test-squid-boot-race.sh` (main Verify `52694464896` Attempt 1,
  rerun success); transient CoreDNS Go test port conflict (`:50234`, rerun
  PASS); Dependabot open alerts #71 (low, go-redis in environment-simulator,
  rescan pending, not dismissed) and #121 (medium, `minimatch` in
  `eblocker-ui/package-lock.json`, CVE-2026-162207, opened 2026-12-30,
  not dismissed; no open PRs at finalization); RPi kernel/base-OS manual
  update; global IPv6 E2E external; Windows-PC test manual; Squid template
  expansion remains in `icapserver`/`squid_reconfigure`; RPi hardware boot
  B8 deferred; QUIC tunnel/WebTransport limits documented; npm 3 moderate
  dev-chain advisories (`npm audit --omit=dev`: 0); trademark/legal review
  remains an operator point.

## [4.6.8] - 2026-12-25

- **Controlbar: blocked requests readable, decoded, structured and masked
  (PR #49, `9f06212c`; commits `eeaff768`, `f9c39dcb`, `d0cbb250`):**
  - **Before:** the 4.6.7 Controlbar detail view rendered each blocked
    request as one raw URL string; long RUM/tracking URLs produced an
    unreadable multi-line dump and query tokens (for example `dd-api-key=…`)
    appeared in clear text in the DOM.
  - **Formatter:** the new `eblocker-ui/src-vue/controlbar/utils/blockedUrlFormat.ts`
    parses absolute, relative, scheme-less, protocol-relative and malformed
    URLs gracefully and separates scheme/host/port/origin, path, query and
    fragment before decoding. URL encoding is decoded per component and
    parameter (`decodeURIComponent`, invalid sequences fall back to the raw
    value), and nested URL-encoded values such as `ddforward` are decoded and
    rendered recursively up to two levels while preserving encoded separators
    (`%26`, `%3F`, `%23`) inside values.
  - **Rendering:** the new recursive `BlockedUrlParams.vue` component and the
    updated `FiltersMenu.vue`/`controlbar.css` show origin and path
    prominently, parameter rows (`name = value`), nested paths/parameters and
    fragments separately. Values over 120 characters are shortened with `…`
    for display while `fullValue`/`fullPath`/`fullText` keep the complete
    **masked** value in the `title`; long values wrap via
    `overflow-wrap: anywhere`/`word-break: break-word` without horizontal
    overflow in the 280px menu container. Existing DE/EN labels and
    accordion buttons are reused; no new i18n keys are required.
  - **Masking before rendering:** sensitive parameter names are matched
    case-insensitively with `_`/`-`/style normalization, including `api-key`,
    `apikey`, `api_key`, `dd-api-key`, `key`, `token`, `access_token`,
    `refresh_token`, `id_token`, `auth`, `authorization`, `session`,
    `session_id`, `sid`, `secret`, `client_secret`, `password`, `passwd`,
    `pwd`, `signature`, `sig`, `jwt`, `bearer`, `code`, `cookie`, `csrf`,
    `nonce`, `credential` and similar names. JWT-like values (`eyJ…` with
    dots), `Bearer …` values and long opaque hex/Base64/Base64URL tokens
    (at least 40 characters) are masked even under unknown parameter names.
    Nested parameters (inside `ddforward`), token-like path segments,
    credentials in the origin and fragment values/parameters are masked as
    `••••` as well; non-sensitive values such as `ddsource=browser` and the
    path `/_private/browser/rum` remain readable. Raw tokens never reach the
    DOM, `title`, `aria` or screenshots; the formatter output is already
    masked before rendering.
  - **Tests and browser evidence:** `npm run test:vue` **47 files / 597
    tests** including the new `controlbar-blocked-url.spec.ts` (10 tests:
    parsing/decoding, invalid encoding, nested `ddforward` including masking,
    max. two nesting levels, sensitive names/case variants, non-sensitive
    values, JWT/long hex/Base64/Base64URL tokens, truncation with full masked
    title, path tokens/credentials, fragments, relative/scheme-less/
    protocol-relative/malformed/empty URLs) and extended
    `controlbar-menus.spec.ts` (RUM fixture checks nested rendering, masking,
    truncation/title and asserts that neither raw nor URL-encoded JWT or long
    token appears in the rendered DOM/text/title); existing suites remain
    green. `typecheck:vue` and `build:vue` (five SPAs) PASS. Playwright
    browser evidence (Light/EN, Dark/DE, Ads menu, keyboard Enter/Space,
    menu width 270px without horizontal overflow, `tokenLeak: false`, 0
    console/page errors, screenshots/DOM excerpts) is under
    `/var/lib/eblocker-vm/evidence/4.6.8/controlbar-url-display/REPORT.md`.
- **Squid `missing_content_type` ACL fixed (PR #50, `631fb156`; commit
  `db53299c`):**
  - **Root cause:** `squid.static` contained
    `acl missing_content_type rep_mime_type "^$"`. Squid 7.8 treats a
    double-quoted argument of a regex ACL such as `rep_mime_type` as a file
    path; `squid -k parse` logged `ERROR: Can not open file ^$ for reading`
    and `WARNING: empty ACL: acl missing_content_type rep_mime_type "^$"`.
    The ACL never matched, so responses without `Content-Type` (and without
    another `download_response` attribute such as a dangerous extension or
    `Content-Disposition: attachment`) could bypass the download-protection
    gate on the Squid RESPMOD fallback path (TLS forwarder stopped), for
    example `/no-ct/eicar` and `/no-ct/eicar.bin`; `/no-ct/eicar.com` was
    only blocked by the `.com` extension rule. Reproduced live on VM106
    before the fix.
  - **Fix:** drop the quotes in
    `eblocker-icapserver/src/main/package/conf/squid.static` so Squid parses
    the unquoted regex `acl missing_content_type rep_mime_type ^$` (matching
    missing or empty `Content-Type`), with an explanatory comment about the
    quoting trap. `download_response any-of missing_content_type
    content_disposition_attachment download_extension` and the dynamic
    `adaptation_access eblocker_respmod allow download_response` gate remain
    unchanged: appended only for Download Protection `STANDARD`/`STRICT`,
    `OFF` stays HTML-only. No controller code change was needed.
  - **Tests and live verification:** `SquidStaticConfigTest` now requires the
    unquoted `acl missing_content_type rep_mime_type ^$` and forbids the
    quoted path trap; `SquidConfigControllerTest` adds guards plus the JUnit 5
    test `downloadGateTogglesForStandardAndStrictAndStaysOffInOffMode`
    (`OFF` → `STANDARD`/`STRICT` → `OFF`). Maven: **2964
    `eblocker-icapserver` tests (7 skipped) + 86
    `eblocker-certificate-validator` tests = 3050**, 0 failures/errors.
    VM106 live before/after: before the fix `/no-ct/eicar` and
    `/no-ct/eicar.bin` were delivered (200, 68 B EICAR) and `squid -k parse`
    reported the empty ACL; after the fix `squid -k parse` RC 0 with 0
    errors and 0 empty-ACL warnings, **32/32 live checks** on 28 requests:
    `/no-ct/eicar`, `/no-ct/eicar.bin`, `/no-ct/eicar.com`, `text/plain`,
    `application/octet-stream`, `Content-Disposition: attachment`, `.com`,
    EICAR ZIP and real `https://secure.eicar.org/eicar.com` blocked; harmless
    txt/PDF/ZIP and the 8 MiB+ video unchanged; HTML-only `OFF` gate still
    delivers no-CT files and removes the dynamic rule; baseline exactly
    restored, Pi unchanged. Evidence:
    `/var/lib/eblocker-vm/evidence/4.6.8/squid-missing-ct/REPORT.md`.
- **History note for users of older versions:** 4.6.7 contained PR #47
  (download protection gate through Squid RESPMOD and QUIC/HTTP3 parity for
  missing Content-Type, `text/plain`, `Content-Disposition: attachment` and
  dangerous/archive/document URL suffixes, with dynamic `STANDARD`/`STRICT`
  gate and `OFF` HTML-only) and PR #48 (Controlbar Tracker/Ads domain rows
  expanding to exact blocked requests/URLs). 4.6.6 contained PR #46
  (WebSocket/WebTransport handshake fix through real eBlocker ICAP).
  The 4.6.7 release baseline remains app/UI/baseconfig/certificate-validator
  `4.6.7.20261225003923`, lists `3.1.0~daily+20261225004323`, Squid/-common
  `7.8-1+eblocker4`, CoreDNS `0.9-9`, network-tools `2.4.5` and 29 backports
  (tag `v4.6.7`, GitHub Release ID `496773484`, 42 assets, APT sync 502
  checks); no 4.6.5, 4.6.6 or 4.6.7 VM/RPi image was built, so the latest
  built images before 4.6.8 remain 4.6.4. For 4.6.8 a new RPi image was
  built; **no 4.6.8 VM image was built** (explicitly deferred by the user:
  "Bitte erstmal kein VM image build"), so the current VM image remains
  4.6.4. Retention keeps VM 4.6.4/4.6.3/4.6.2/4.6.0 and RPi
  4.6.8/4.6.4/4.6.3/4.6.2/4.6.0/4.5.2/4.2.0. All
  4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included.
- **Package versions:** no Squid, CoreDNS, network-tools or backport bump in
  4.6.8. `eblocker-squid`/`eblocker-squid-common` stay **`7.8-1+eblocker4`**,
  `eblocker-coredns` stays **`0.9-9`** (CoreDNS 1.15.0 / Go 1.27.5 /
  go-redis 9.6.3), `eblocker-network-tools` stays `2.4.5` and the 29 Debian
  Bookworm security backports stay versions-equal.
- **Version, release notes, splash and message center:** application POMs
  (root, parent, baseconfig, certificate-validator, icapserver, ui),
  `eblocker-ui/package.json`/`package-lock.json`, the `eblocker-lists`
  dependency on `eblocker-icapserver:4.6.8` and current-version
  docs/scripts/CI fixtures are bumped to **`4.6.8`** (`eblocker-parent`
  `java-jwt` dependency remains `4.6.2`). DE/EN splash screen,
  release-notes menu/toolbar and controlbar release/patch messages target
  eBlockerOS `4.6.8` (link `v4.6.8`) and describe the readable/decoded/
  structured/masked Controlbar URLs (sensitive parameters, JWT-like values,
  long hex/Base64 tokens, path tokens, credentials and fragments masked as
  `••••` before rendering; values over 120 characters shortened with the full
  masked value in the title; nested `ddforward` up to two levels; no new
  i18n keys) and the Squid `missing_content_type` ACL fix (quoted `^$` was a
  file path/empty ACL; unquoted `^$` now blocks no-Content-Type responses in
  the Squid RESPMOD fallback while `OFF` stays HTML-only), plus a short
  history note that 4.6.7 (download gate, Controlbar details) and 4.6.6
  (WebSocket/WebTransport handshake fix) and older contents remain included.
  Release notes use Full-Changelog `v4.6.7...v4.6.8`
  (`https://github.com/shedowe19/eblocker/compare/v4.6.7...v4.6.8`). UI
  tests/fixtures (`controlbar-helpers`, `controlbar-messages-pause`,
  `settings-app-auth`, `settings-i18n`, `ui-style-regressions`) expect
  `4.6.8`/`v4.6.8` and the new contents; old 4.6.7 titles/links are no
  longer expected as current.
- **Documentation:** `README.md`, `docs/VM_IMAGE.md`,
  `docs/RASPBERRY_PI_IMAGE.md`, `docs/APT_SERVER.md`,
  `docs/GITHUB_ACTIONS.md`, `docs/MONOREPO.md`, `docs/ARCHITECTURE.md`,
  `docs/DATA_FLOW.md`, `docs/ECOSYSTEM.md`, `docs/README.md`,
  `docs/UI_MIGRATION.md`, `docs/RUNBOOK.md`, `SECURITY.md`,
  `artifacts/README.md`, `.github/workflows/release.yml`,
  `.github/ISSUE_TEMPLATE/bug_report.yml`, `subprojects/README.md`,
  `workflows/README.md`, `workflows/backports/README.md`, workflow build
  scripts, `eblocker-icapserver/readme.md` and tool defaults updated for
  the 4.6.8 preparation; 4.6.7 final-release records and 4.6.6/4.6.5/4.6.4/
  4.6.3 release/image/APT history remain preserved. Open follow-ups remain:
  RPi kernel/base-OS updates manual, real global IPv6 E2E and Windows PC
  privacy-address tests external/manual, Dependabot alert #71 rescan pending
  (`main` already pins go-redis 9.7.3), Squid template expansion stays in
  `icapserver`/`squid_reconfigure`, hardware boot of a new RPi image is
  deferred (B8), and QUIC tunnel payload/WebTransport limits remain
  documented limits.
- **Tests/checks after bump (JDK 21.0.13.1, Node v24.24.0, npm 11.21.3,
  Maven Wrapper, Go 1.27.5):** UI `npm ci` (0 vulnerabilities), `npm run
  test:vue` **47/47 files, 597/597 tests**, `typecheck:vue` and `build:vue`
  (all five SPAs: setup, advice, controlbar, dashboard, settings) PASS.
  Backend reactor `./mvnw -B -ntp -pl
  eblocker-icapserver,eblocker-certificate-validator -am test`: **3050
  tests, 0 failures/errors, 7 skipped** (2964 `eblocker-icapserver` incl. 7
  skipped + 86 `eblocker-certificate-validator`), `BUILD SUCCESS`. CI
  helpers: `test-release-assets.sh` **6/6**, `test-coredns-version.sh`
  **4/4** (source/default checks; optional deb check skipped without built
  packages), `test-squid-boot-race.sh` **7/7**, `test-quic-proxy-unit.sh`
  **6/6**, summarize **8/8**, unittest **8/8**. APT multiarch publish
  **5/5**, APT sync **10/10** (production APT/keys/source unchanged),
  updater install script test PASS. Go `test ./... -count=1` + `build
  ./...` with Go 1.27.5 for `eblocker-coredns` (4 packages),
  `eblocker-tls-forwarder` and `eblocker-quic-proxy` (incl. race/vet) PASS.
  `tests/rpi/test-expand-root.sh` against the existing 4.6.4 RPi image
  (read-only source, +4 GiB disposable copy): **ALL CHECKS PASSED**,
  source image SHA-256 before==after, workdir removed. `shellcheck` on
  changed scripts RC 0, `bash -n` on all tracked `.sh`, YAML parse
  (`.github` YAML files), relative Markdown links (0 missing) and
  `git diff --check` PASS. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.8/prep/REPORT.md`.
- **No package/image build for 4.6.8 prep:** no packages, 41-package set,
  image, APT sync/publication, push, tag, GitHub release, VM106/Pi change
  or forced push was performed. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.8/prep/REPORT.md`.
- **Final 4.6.8 release, packages and APT:** Release `v4.6.8` was published
  on GitHub (annotated tag object
  `038d8a593943d21390bcff25b053cde9c670aceb` dereferencing to merge commit
  `6fa2bc9f2ce6449804311a856a87987f3e57c856`, `Merge branch 'release/4.6.8'
  into main`; GitHub Release ID `496842622`, title `eBlocker v4.6.8`,
  published latest on 2026-12-25T02:26:13Z, `draft=false`,
  `prerelease=false`). The `Release packages` workflow run `51707922564`
  (`completed/success`, 2026-12-25T02:15:54Z–02:26:18Z, Attempt 1) built
  and published the release using GitHub Actions artifact transfer (7-day
  retention). The release carries **42 assets** = 41 `.deb` files +
  `SHA256SUMS` (4,684 B, SHA-256
  `9a77a219c8e3a6b96320faf65503f7308e4177fb22c3069ec1726df645d4b6c9`;
  `sha256sum -c` **41/41 OK**; 42 assets total 247,549,044 B); release notes
  (`eBlockerOS 4.6.8 – Shedowe Edition`, Full Changelog
  `v4.6.7...v4.6.8`, link `v4.6.8`, 3,618 B) were set with
  `gh release edit` without changing asset count, IDs, sizes or digests.
  Package versions: `eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver`, `eblocker-ui` **`4.6.8.20261225021754`** (`all`);
  `eblocker-lists` **`3.1.0~daily+20261225022134`** (`all`; GitHub hosts the
  `.daily+` filename, canonicalized in `final-release-4.6.8/`); CoreDNS
  **`0.9-9`** amd64/arm64 rebuilt by the workflow (CoreDNS 1.15.0 / Go
  1.27.5 / go-redis 9.6.3); `eblocker-network-tools` `2.4.5`;
  `eblocker-squid`/`eblocker-squid-common` `7.8-1+eblocker4`; 29 Debian
  Bookworm security backports versions-equal to 4.6.7/4.6.6 and
  byte-identical to 4.6.4. The canonical 41-package set is
  `/var/lib/eblocker-vm/final-release-4.6.8/` (41 `.deb` + `SHA256SUMS`,
  41/41 OK). The APT sync of `v4.6.8` populated the signed multiarch
  repository (`binary-amd64`/`binary-arm64`, 24 stanzas each, 41 unique
  pool `.deb` files byte-identical to `final-release-4.6.8`, `DEBS=41
  MISMATCHES=0`, **502 checks OK**, 0 old 4.6.7/…/`eblocker3`/old-lists
  entries; `InRelease` 2,982 B SHA-256 `16ddd1ed…3321`, `Release` 2,100 B
  `e02fcad6…09b`, `Packages` amd64 25,291 B `7aca4d56…0164`, arm64 25,260 B
  `275c3b74…afd1`; `gpgv` key `28196AD226A85F18512B06D26C9CD2931A932182`,
  LAN-CA and ZeroSSL HTTP 200 `verify=0` with identical bytes; `apt-get
  update`/install simulation PASS with 234 newly installed in simulation).
  Sync notes: attempt 1 hit a GitHub CDN trickle timeout before writing;
  the periodic cron sync completed `v4.6.8` with default `latest`, attempt 2
  confirmed `already up to date`, and explicit attempt 3 with
  `EBLOCKER_GITHUB_RELEASE=v4.6.8` (02:32:15–02:32:46 UTC, Exit 0) set state
  `tag=v4.6.8`, `requested_release=v4.6.8`; source `SHA256SUMS` hash
  `a1e4a1ce…` has the
  same 41 entries in a different line order (both 41/41 OK). Details in
  [docs/APT_SERVER.md](docs/APT_SERVER.md) and evidence
  `/var/lib/eblocker-vm/evidence/4.6.8/release-apt/REPORT.md`.
- **Final 4.6.8 VM 106 and Pi 4 verification:** Proxmox VM 106
  (`10.0.17.90`) was updated via APT from `4.6.7.20261225003923` to
  `4.6.8.20261225021754` with exactly 5 upgrades (four app packages + lists
  `3.1.0~daily+20261225022134`; 0 new installs/removals, no Debian security
  side effects), two explicit reboots (23.7 s / 24.2 s), Squid
  `NRestarts=0`, 0 failed units, 0 boot-race lines, and passed **42/42
  checks PASS, 0 FAIL**: Squid `missing_content_type` ACL fix **31/31** in
  the final verification (dedicated fix run **32/32** on 28 requests incl.
  `/no-ct/eicar`, `/no-ct/eicar.bin`, `/no-ct/eicar.com`, text/plain,
  octet-stream, attachment, `.com`, EICAR ZIP and real
  `secure.eicar.org/eicar.com` blocked; harmless downloads/8 MiB+ video
  unchanged; `OFF` HTML-only; 4.6.7 FAIL closed), Controlbar URL display
  **49/49** live, archive protection **57/57**, QUIC download **12/12**,
  QUIC live **14/14**, QUIC smoke **6/6**, QUIC Missing-CA/PathChanged
  **18/18**, badge contrast **6.34:1**, branding/About/Legal/HelpCenter
  **14/14**, Splash/Message-Center 4.6.8, status filter **19/19**, dark mode
  **14/14**, navigation **42/42**, E2E **20 pass/1 skip/0 fail**, GitHub-CORS
  **20/20** + browser **56/56**, PR #492 **16/16** + **12/12**, ZIP **9/9**,
  Twitch **4/4**, HTTPS Shield **4/4**, filter smoke **52/52** + C516
  **10/10**, Secure DNS **8/8**, hostname DoT/DoH **8/8**, Backup v7, APT
  host+guest, API smoke **22/22**; baseline 15 devices/17 users/8
  profiles/19 blockers/14 filterlists/7 patterns, cleanup `OFF/false/OFF`;
  live CoreDNS remains the 4.6.4 0.9-9 binary `a42f3e5a…` because APT did not
  reinstall the same version (4.6.8 0.9-9 package rebuilt, same CoreDNS
  1.15.0/Go 1.27.5/go-redis 9.6.3); evidence
  `/var/lib/eblocker-vm/evidence/4.6.8/vm106-final/REPORT.md`. The Pi 4 was
  updated in place via APT from `4.6.7.20261225003923` with exactly 5
  upgrades (four app packages + lists; Squid/CoreDNS/network-tools/backports
  unchanged), two planned reboots with Squid autostart `NRestarts=0`,
  Controlbar URL display live **35/35**, Squid ACL fix **32/32** (VM106
  reference live markers/checks on Pi), badge contrast **6.34:1** (page
  badges 5.04:1/6.99:1), Splash/Message-Center 4.6.8, Dark **14/14**,
  Statusfilter **19/19**, navigation **42/42**, CoreDNS **14/14**, Secure
  DNS **6/6**, port 853/ICAP **6/6**, filter **17/17**, Backup v7 **9/9**,
  APT **6/6**, PR #492 **17/17**, GitHub-CORS curl **8/8** + browser
  **6/6**; passed **304/304 checks PASS, 0 FAIL** (83/83 system/baseline +
  221/221 feature) plus E2E **20 pass/1 skip/0 fail**; baseline **13 devices/
  15 users/8 profiles/14 filterlists/19 blockers/7 patterns** incl. real
  device Shedowe-WLP/User 169, hash before==after
  `80906abc22daf0028129fd0786c122e887147e640ded366d7e69f4fc29aa5e73`,
  kernel `6.18.70-v8+` and root 235G unchanged; two initial FAILs were test
  script bugs (APT-history block extraction, Squid parse RC evidence file)
  corrected without weakening; during the APT upgrade in the old boot the
  old quoted Squid config still emitted transitional ACL errors until the
  new config was generated (03:46:23), then both reboots and final had 0
  ACL errors; evidence
  `/var/lib/eblocker-vm/evidence/4.6.8/rpi-final/REPORT.md`.
- **Final 4.6.8 RPi image, deferred VM image, retention and context:** RPi
  image `eblocker-rpi-4.6.8.20261225021754-arm64.img.xz` 1,070,427,660 B
  (1,020.8 MiB compressed; raw 7,054,819,328 B / 6,728.0 MiB, raw SHA-256
  `d90dd032c4cfee2c0c7428cc5922a6644ef9c109d5b827b3c4de19a64e2c4a5c`) SHA-256
  `2920f1a6c1965dd543aa23f4917a21be8a992b32767fcc4d4c79f74bf5463090`;
  offline/chroot **556 OK, 0 FAIL** in the corrected second run after 4
  script expectation fixes (intro closing punctuation, current
  `HttpsShieldArchiveScanner` instead of legacy `HttpsShieldZipScanner`;
  no assertions weakened), standard kernel `6.12.25+rpt-rpi-v8`/`-2712`,
  auto-expand installed/enabled and mounted-image loop test `ALL CHECKS
  PASSED`, built with the unchanged repository script, no hardware boot;
  evidence `/var/lib/eblocker-vm/evidence/4.6.8/rpi-image-final/REPORT.md`.
  **No 4.6.8 VM image was built:** the VM image build was stopped on
  explicit user instruction ("Bitte erstmal kein VM image build") and
  deferred; `/var/lib/eblocker-vm/images/SHA256SUMS` remains unchanged at
  12 entries (4.6.4 + 4.6.3 + 4.6.2 + 4.6.0, 12/12 OK), no 4.6.8 VM entries
  exist in product manifests or `artifacts/SHA256SUMS`, and the current VM
  image remains `4.6.4.20261224160745` (VM 4.6.8 features verified live on
  VM106 instead of a new fresh-overlay run). `rpi/SHA256SUMS` is 7/7 OK
  (4.6.8 + 4.6.4 + 4.6.3 + 4.6.2 + 4.6.0 + 4.5.2 + 4.2.0); 4.6.5/4.6.6/4.6.7
  had no own images. The context folder was updated to the 4.6.8 RPi image
  and the retained 4.6.4 VM qcow2, legacy 4.2.0 VM qcow2 and legacy 4.2.0
  RPi image with a matching 4-line `SHA256SUMS` (`sha256sum -c` 4/4 OK); the
  superseded RPi 4.6.4 context copy was removed; `Corefile`,
  `eblocker-monorepo/`, `status` and `trufflehog.*` were untouched; product
  images were read-only verified and unchanged. Documentation/artifacts
  updated: `CHANGELOG.md`, `artifacts/README.md`, `artifacts/SHA256SUMS`,
  `docs/README.md`, `docs/APT_SERVER.md`, `docs/GITHUB_ACTIONS.md`,
  `docs/MONOREPO.md`, `docs/RASPBERRY_PI_IMAGE.md`, `docs/VM_IMAGE.md`,
  `docs/VM_LATEST_BUILD_VERIFICATION.md`; evidence
  `/var/lib/eblocker-vm/evidence/4.6.8/docs-final/REPORT.md`.
- **Dependabot state at 4.6.8 finalization:** GitHub API reports **one open
  low-severity alert** (#71, `github.com/redis/go-redis/v9` in
  `subprojects/eblocker-environment-simulator/go.mod`; `main` already pins
  `v9.7.3`, GitHub dependency-graph rescan/auto-close pending, **not
  dismissed**), 27 legacy alerts dismissed `not_used`, and the PR #37-fixed
  alerts auto-closed as `fixed` except #71; no Dependabot PR is open.

## [4.6.7] - 2026-12-25

- **Download protection gating through Squid RESPMOD and QUIC/HTTP3 parity
  fixed (PR #47, `d43e62d4`; fixes `72599a33`, `01f01956`):**
  - **Root cause:** responses without a `Content-Type` header (for example
    the real `https://secure.eicar.org/eicar.com`: HTTP 200, 68 bytes, no
    `Content-Type`), `text/plain` responses, responses with
    `Content-Disposition: attachment` and unlisted types, and responses
    with dangerous URL extensions did not reach ICAP RESPMOD through
    Squid; `eblocker-quic-proxy` only called RESPMOD for HTML responses.
    The download-protection response processor (EICAR signature in
    `STANDARD`, archive/document scanners, optional ClamAV/VirusTotal) was
    therefore never invoked for these downloads. Reproduced live on VM106
    before the fix (all EICAR variants delivered with HTTP 200).
  - **`eblocker-icapserver` fix:** `squid.static` defines
    `missing_content_type` (`rep_mime_type "^$"`),
    `content_disposition_attachment`,
    `download_extension` (dangerous/archive/document URL suffixes) and the
    combined `download_response` `any-of` ACL. `SquidConfigController`
    adds `text/plain`, `binary/octet-stream`, `application/x-download`,
    `application/force-download` and `application/download` to the
    download-protection MIME types, appends the dynamic
    `adaptation_access eblocker_respmod allow download_response` rule only
    while download protection is `STANDARD`/`STRICT`, and rewrites
    `/etc/squid/mimetypes` and `squid.conf` on mode changes (Squid
    reload). With mode `OFF` the gate remains HTML-only.
  - **`eblocker-quic-proxy` fix:** QUIC/HTTP3 RESPMOD now covers
    missing/empty `Content-Type`, `text/plain`, download/archive/document/
    dangerous MIME types, `Content-Disposition: attachment` and dangerous/
    archive/document URL suffixes in addition to HTML; request bodies and
    unknown-length response candidates are bounded by `-max-icap-body`
    (the buffered prefix is preserved when falling back to streaming),
    known oversized responses and large media streams continue to stream,
    ICAP errors fail closed with `502` and tunnel/CONNECT paths are
    unchanged. The proxy README documents the candidate set and limits.
  - **Tests and live verification:** Go `test ./... -count=1`, `build
    ./...`, `test -race` and `vet` PASS with **73 top-level tests** (five
    new candidate/EICAR/streaming/fail-closed tests); Maven `clean verify`
    PASS with **2963 `eblocker-icapserver` tests (7 skipped) + 86
    `eblocker-certificate-validator` tests**, including
    `SquidConfigControllerTest`, `SquidStaticConfigTest` and
    `HttpsShieldDownloadProtectionResponseProcessorTest`; CI helper
    `test-quic-proxy-unit.sh` **6/6** PASS. VM106 live verification:
    Squid harness **24/24** checks (all EICAR variants including real
    `secure.eicar.org/eicar.com` blocked, harmless txt/PDF/ZIP/no-CT and
    large 8 MiB+ video unchanged, `OFF` gate removed), QUIC downloads
    **12/12**, QUIC smoke **6/6**, QUIC regression **14/14**, baseline
    restored; Pi unchanged. Evidence:
    `/var/lib/eblocker-vm/evidence/4.6.7/download-gating/REPORT.md`.
- **Controlbar: exact blocked request URLs per domain (PR #48, `212e721c`;
  features `440f9d2d`, test fix `bf1dedcf`):**
  - **Tracker and Ads menus:** domain rows in the Controlbar Tracker and
    Ads menus are now accessible expandable buttons (`aria-expanded`/
    `aria-controls`, chevron, click and keyboard `Enter`/`Space`, focus
    styling) that show the exact blocked requests per domain, including
    full URLs with path, query and fragment. Long URLs wrap/scroll, each
    detail entry carries the full URL as `title`, multiple domains expand
    independently, and dark/light styling uses the existing CSS variables.
    DE/EN labels `BLOCKED_REQUESTS` and `SHOW_BLOCKED_REQUESTS` are key-parity
    tested; the `PLUG_AND_PLAY_NO_SSL` branch is unchanged.
  - **UI data model only (no backend change):** `FilterService.processUrls()`
    now groups domain → `urls: string[]` (`countBlocked = urls.length`) and
    keeps the complete URLs already returned by
    `/api/filter/blockedTrackings/{contextId}` and
    `/api/filter/blockedAds/{contextId}` via the unchanged `PageContext`
    backend (which already stores full `transaction.getUrl()` values);
    malformed/empty/non-string entries are handled gracefully.
  - **Test fix:** `settings-branding-help.spec.ts` asserts the HelpCenter
    `onClose` listener spy instead of `wrapper.emitted('close')` (Vue Test
    Utils 2.6/Vite-ESM incompatibility); close-button and Escape assertions
    remain equally strict. UI suite **46 files / 586 tests**, typecheck and
    all five SPAs PASS. Evidence:
    `/var/lib/eblocker-vm/evidence/4.6.7/controlbar-details/REPORT.md`.
- **Package versions:** no Squid, CoreDNS, network-tools or backport bump in
  4.6.7. `eblocker-squid`/`eblocker-squid-common` stay **`7.8-1+eblocker4`**,
  `eblocker-coredns` stays **`0.9-9`** (CoreDNS 1.15.0 / Go 1.27.5 /
  go-redis 9.6.3), `eblocker-network-tools` stays `2.4.5` and the 29 Debian
  Bookworm security backports stay versions-equal. The 4.6.6 release baseline
  remains app/UI/baseconfig/certificate-validator
  `4.6.6.20261224231230` and `eblocker-lists
  3.1.0~daily+20261224231603` (4.6.6 contained PR #46, the
  WebSocket/WebTransport handshake fix).
- **Version, release notes, splash and message center:** application POMs
  (root, parent, baseconfig, certificate-validator, icapserver, ui),
  `eblocker-ui/package.json`/`package-lock.json`, the `eblocker-lists`
  dependency on `eblocker-icapserver:4.6.7` and current-version
  docs/scripts/CI fixtures are bumped to **`4.6.7`** (`eblocker-parent`
  `java-jwt` dependency remains `4.6.2`). DE/EN splash screen,
  release-notes menu/toolbar and controlbar release/patch messages target
  eBlockerOS `4.6.7` (link `v4.6.7`) and describe the download-protection
  fix (downloads without Content-Type, `text/plain`, Content-Disposition
  attachments, dangerous URL extensions and QUIC/HTTP3 downloads are now
  inspected; EICAR test file, archives and documents; fixed in
  `eblocker-icapserver` and `eblocker-quic-proxy`) plus the Controlbar
  feature (in the Tracker/Ads menus, clicking a domain shows the exact
  blocked requests/URLs with keyboard support and dark/light styling;
  UI-only, no backend change), with no further changes and all
  4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents retained. Release
  notes use Full-Changelog `v4.6.6...v4.6.7`
  (`https://github.com/shedowe19/eblocker/compare/v4.6.6...v4.6.7`). UI
  tests/fixtures (`controlbar-helpers`, `controlbar-messages-pause`,
  `settings-app-auth`, `settings-i18n`, `ui-style-regressions`) expect
  `4.6.7`/`v4.6.7` and the new contents; old 4.6.6 titles/links are no
  longer expected as current.
- **Documentation:** `README.md` (UI module note), `docs/VM_IMAGE.md`, `docs/RASPBERRY_PI_IMAGE.md`,
  `docs/APT_SERVER.md`, `docs/GITHUB_ACTIONS.md`, `docs/MONOREPO.md`,
  `docs/ARCHITECTURE.md`, `docs/DATA_FLOW.md`, `docs/ECOSYSTEM.md`,
  `docs/README.md`, `docs/UI_MIGRATION.md`, `docs/RUNBOOK.md`,
  `SECURITY.md`, `artifacts/README.md`, `.github/workflows/release.yml`,
  `.github/ISSUE_TEMPLATE/bug_report.yml`, `subprojects/README.md`,
  `workflows/README.md`, `workflows/backports/README.md`, workflow build
  scripts, `eblocker-icapserver/readme.md` and tool defaults updated for
  the 4.6.7 preparation; the 4.6.6 final release baseline, 4.6.5/4.6.4/
  4.6.3 release/image/APT records and earlier history remain preserved.
  Open follow-ups are unchanged: RPi kernel/base-OS updates remain manual,
  real global IPv6 E2E and a Windows PC privacy-address test remain
  external/manual, Dependabot rescan of alert #71 is pending (`main`
  already pins go-redis 9.7.3), Squid template expansion stays in
  `icapserver`/`squid_reconfigure`, hardware boot of a new RPi image is
  deferred (B8), and QUIC tunnel payload/WebTransport limits remain
  documented limits.
- **Tests/checks after bump (JDK 21.0.13.1, Node v24.24.0, npm 11.21.3,
  Maven Wrapper, Go 1.27.5):** UI `npm ci` (0 vulnerabilities), `npm run
  test:vue` **46/46 files, 586/586 tests** (including PR #48 Controlbar
  detail tests and the HelpCenter listener test fix), `typecheck:vue` and
  `build:vue` (all five SPAs: setup, advice, controlbar, dashboard,
  settings) PASS.
  Backend reactor `./mvnw -B -ntp -pl
  eblocker-icapserver,eblocker-certificate-validator -am test` (VirusTotal
  env unset): **3049 tests, 0 failures/errors, 7 skipped** (2963
  `eblocker-icapserver` incl. 7 skipped + 86
  `eblocker-certificate-validator`), `BUILD SUCCESS`. CI helpers:
  `test-release-assets.sh` **6/6**, `test-coredns-version.sh` **4/4**
  (source/default checks; optional deb check skipped without built
  packages), `test-squid-boot-race.sh` **7/7**, `test-quic-proxy-unit.sh`
  **6/6**, summarize **8/8**, unittest **8/8**. APT multiarch publish
  **5/5**, APT sync **10/10** (production APT/keys/source unchanged),
  updater install script test PASS. Go `test ./... -count=1` + `build
  ./...` with Go 1.27.5 for `eblocker-coredns` (4 packages),
  `eblocker-tls-forwarder` and `eblocker-quic-proxy` (incl. new
  download-candidate/EICAR/streaming/fail-closed tests and race/vet) PASS.
  `tests/rpi/test-expand-root.sh` against the existing 4.6.4 RPi image
  (read-only source, +4 GiB disposable copy): **ALL CHECKS PASSED**,
  source image SHA-256 before==after, workdir removed. `shellcheck` on
  changed scripts RC 0, `bash -n` on all tracked `.sh`, YAML parse
  (`.github` YAML files), relative Markdown links (0 missing) and
  `git diff --check` PASS. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.7/prep/REPORT.md`.
- **No package/image build for 4.6.7 prep:** no packages, 41-package set
  or image were built; no push, tag, GitHub release, APT
  sync/publication, VM106/Pi change or forced push was performed. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.7/prep/REPORT.md`.

## [4.6.6] - 2026-12-25

- **WebSocket/WebTransport handshake through real eBlocker ICAP fixed (PR #46,
  `3ad9284e`; fixes `6bb07287`, `73cf2044`):**
  - **Root cause:** allowed WebSocket/WebTransport Extended CONNECT handshakes
    were accepted by `eblocker-quic-proxy`, but the tunnel closed immediately
    after the handshake. The empty CONNECT/HTTP-200 upgrade handshake response
    passed through `DecompressProcessor` (which created empty content),
    `CompressProcessor` (which rewrote it with `Content-Length: 0`) and
    `AbstractTransaction.setResponse()` (which marked headers/content
    changed), so `IcapResponseHandler` returned ICAP `200 OK` +
    `Content-Length: 0` instead of `204 No Content`. The proxy interpreted
    the ICAP `200` as a policy replacement response and ended the tunnel.
    This was reproduced live on VM106 with the real 4.6.5 ICAP and JUnit 5
    `UpgradeHandshakeRespmodTest` (RED before the fix).
  - **`eblocker-icapserver` fix:** `CompressProcessor` no longer rewrites
    unchanged empty CONNECT/HTTP-200 upgrade handshake responses
    (`content.length()==0`, `response.content().readableBytes()==0`,
    status `200`, request method `CONNECT`); the transaction stays unchanged
    and `IcapResponseHandler` returns `204 No Content`. Non-empty responses
    keep the existing processing and `200` replacement path.
    `UpgradeHandshakeRespmodTest` (2 JUnit 5 tests) covers the full
    `DecompressProcessor` → `CompressProcessor` → `IcapResponseHandler`
    chain with an embedded channel.
  - **`eblocker-quic-proxy` resilience and log hygiene:** the proxy now
    accepts an ICAP `200` RESPMOD response as unchanged only when status,
    body and all end-to-end headers exactly match the sent handshake
    response (ignoring the normalized `Content-Length` for an empty body);
    any status/body/header deviation remains a fail-closed policy
    replacement and prevents the tunnel. Normal client/peer tunnel closes
    and deadlines (`io.EOF`, `net.ErrClosed`, `io.ErrClosedPipe`, context
    cancellation/deadline, QUIC stream/application close) are no longer
    logged as `failed` errors, while genuine errors still are. The QUIC
    proxy README documents the RESPMOD handshake semantics. Go tests
    `TestEquivalentTunnelResponse`, `TestIsBenignTunnelClose` and the
    WebSocket/WebTransport E2E tests with realistic ICAP `200` +
    `Content-Length: 0` + `null-body` mocks cover the fix; existing
    block/policy/fail-closed tests remain unchanged.
  - **Verification:** Go **68 top-level tests / 141 test events PASS**
    (race and vet PASS); Maven `clean verify` green with **2960
    `eblocker-icapserver` tests (7 skipped) + 86
    `eblocker-certificate-validator` tests**; VM106 live smoke **6/6 PASS**
    including WebSocket echo through the real eBlocker ICAP, QUIC
    regression **14/14 PASS** with the baseline fully restored. Evidence:
    `/var/lib/eblocker-vm/evidence/4.6.6/quic-ws-fix/REPORT.md`.
- **Package versions:** no Squid, CoreDNS, network-tools or backport bump in
  4.6.6. `eblocker-squid`/`eblocker-squid-common` stay **`7.8-1+eblocker4`**,
  `eblocker-coredns` stays **`0.9-9`** (CoreDNS 1.15.0 / Go 1.27.5 /
  go-redis 9.6.3), `eblocker-network-tools` stays `2.4.5` and the 29 Debian
  Bookworm security backports stay versions-equal. The 4.6.5 release baseline
  remains app/UI/baseconfig/certificate-validator
  `4.6.5.20261224213254` and `eblocker-lists 3.1.0~daily+20261224213613`.
- **Version, release notes, splash and message center:** application POMs
  (root, parent, baseconfig, certificate-validator, icapserver, ui),
  `eblocker-ui/package.json`/`package-lock.json`, the `eblocker-lists`
  dependency on `eblocker-icapserver:4.6.6` and current-version
  docs/scripts/CI fixtures are bumped to **`4.6.6`** (`eblocker-parent`
  `java-jwt` dependency remains `4.6.2`). DE/EN splash screen,
  release-notes menu/toolbar and controlbar release/patch messages target
  eBlockerOS `4.6.6` (link `v4.6.6`) and describe the WebSocket/WebTransport
  handshake fix: tunnels now work live instead of closing after the
  handshake, fixed in `eblocker-icapserver` and `eblocker-quic-proxy`, with
  no further changes and all 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents
  retained. Release notes use Full-Changelog `v4.6.5...v4.6.6`
  (`https://github.com/shedowe19/eblocker/compare/v4.6.5...v4.6.6`). UI
  tests/fixtures (`controlbar-helpers`, `controlbar-messages-pause`,
  `settings-app-auth`, `settings-i18n`, `ui-style-regressions`) expect
  `4.6.6`/`v4.6.6` and the new contents; old 4.6.5 titles/links are no
  longer expected as current.
- **Documentation:** `docs/VM_IMAGE.md`, `docs/RASPBERRY_PI_IMAGE.md`,
  `docs/APT_SERVER.md`, `docs/GITHUB_ACTIONS.md`, `docs/MONOREPO.md`,
  `docs/ARCHITECTURE.md`, `docs/DATA_FLOW.md`, `docs/ECOSYSTEM.md`,
  `docs/README.md`, `docs/UI_MIGRATION.md`, `docs/RUNBOOK.md`,
  `SECURITY.md`, `artifacts/README.md`, `.github/workflows/release.yml`,
  `.github/ISSUE_TEMPLATE/bug_report.yml`, `subprojects/README.md`,
  `workflows/README.md`, `workflows/backports/README.md`, workflow build
  scripts, `eblocker-icapserver/readme.md` and tool defaults updated for
  the 4.6.6 preparation; the 4.6.5 release baseline, 4.6.5/4.6.4/4.6.3
  release/image/APT records and earlier history remain preserved. Open
  follow-ups are unchanged: RPi kernel/base-OS updates remain manual, real
  global IPv6 E2E and a Windows PC privacy-address test remain
  external/manual, Dependabot rescan of alert #71 is pending (`main`
  already pins go-redis 9.7.3), Squid template expansion stays in
  `icapserver`/`squid_reconfigure`, and hardware boot of a new RPi image
  is deferred (B8).
- **Tests/checks after bump (JDK 21.0.13.1, Node v24.24.0, npm 11.21.3,
  Maven Wrapper, Go 1.27.5):** UI `npm ci` (0 vulnerabilities), `npm run
  test:vue` **46/46 files, 578/578 tests**, `typecheck:vue` and `build:vue`
  (all five SPAs: setup, advice, controlbar, dashboard, settings) PASS.
  Backend reactor `./mvnw -B -ntp -pl
  eblocker-icapserver,eblocker-certificate-validator -am test` (VirusTotal
  env unset): **3046 tests, 0 failures/errors, 7 skipped** (2960
  `eblocker-icapserver` incl. 7 skipped + 86
  `eblocker-certificate-validator`), `BUILD SUCCESS`. CI helpers:
  `test-release-assets.sh` **6/6**, `test-coredns-version.sh` **4/4**
  (source/default checks; optional deb check skipped without built
  packages), `test-squid-boot-race.sh` **7/7**, `test-quic-proxy-unit.sh`
  **6/6**, summarize **8/8**, unittest **8/8**. APT multiarch publish
  **5/5**, APT sync **10/10** (production APT/keys/source unchanged),
  updater install script test PASS. Go `test ./... -count=1` + `build
  ./...` with Go 1.27.5 for `eblocker-coredns` (4 packages),
  `eblocker-tls-forwarder` and `eblocker-quic-proxy` (incl.
  `TestEquivalentTunnelResponse`/`TestIsBenignTunnelClose` and the E2E
  handshake tests) PASS. `tests/rpi/test-expand-root.sh` against the
  existing 4.6.4 RPi image (read-only source, +4 GiB disposable copy):
  **ALL CHECKS PASSED**, source image SHA-256 before==after, workdir
  removed. `shellcheck` on changed scripts RC 0, `bash -n` on all tracked
  `.sh`, YAML parse (`.github` YAML files), relative Markdown links
  (0 missing) and `git diff --check` PASS. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.6/prep/REPORT.md`.
- **No package/image build for 4.6.6 prep:** no packages, 41-package set
  or image were built; no push, tag, GitHub release, APT
  sync/publication, VM106/Pi change or forced push was performed. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.6/prep/REPORT.md`.

## [4.6.5] - 2026-12-25

- **Squid first-boot timeout hardened (PR #42, `0c60ea5d`):**
  `subprojects/eblocker-squid/debian/eblocker-wait-certvalidator` raises the
  default `EBLOCKER_CERTVALIDATOR_TIMEOUT` from 60 s to **240 s** (still
  bounded, deadline-based, exit 1 with diagnostics on timeout, exit 2 on
  invalid configuration), and `squid.service` (both the packaged unit and
  `tools/systemd/squid.service`, byte-identical) sets
  **`TimeoutStartSec=300s`** so systemd's `Type=notify` start timeout covers
  the full helper wait plus `squid -z` and Squid startup (the 90 s default
  would otherwise kill the unit before the helper timeout). Slow Java
  certvalidator cold starts (observed ~68 s to bind port 7443, 70–120 s on
  slower hosts) therefore start Squid on the first attempt without a
  needless `Restart=on-failure` cycle; the 4.6.4 fresh-install start guard
  and 4.6.1 `Requires`/`After=certvalidator` ordering remain. Package bump:
  `eblocker-squid`/`eblocker-squid-common` **`7.8-1+eblocker4`** (Debian
  changelog above `7.8-1+eblocker3`); VM/RPi build defaults, CI/APT
  fixtures and docs updated. Verification: `tests/ci/test-squid-boot-race.sh`
  **7/7 PASS** (helper default >= 240 s, `TimeoutStartSec` >= helper + 30 s),
  Squid testsuite **122/122 PASS**, package content check (unit/helper
  byte-identical, `squid -v` 7.8, `squid -k parse` RC 0), and a real KVM
  cold-boot test with a test-only 90 s certvalidator delay: Squid
  `Starting` → `Started` in 113 s, **1 start attempt, `NRestarts=0`**, 0
  failed units, listeners 3128/3130/3132/7443; normal cold boot after
  removing the delay started in 21 s with `NRestarts=0`. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.5/squid-firstboot-timeout/REPORT.md`.
- **IPv6 fixes (PR #43, `cd600e67`):**
  - **NDP/ICAP session race:** new `NeighborTable`/`LinuxNeighborTable`
    (`ip -6 -o neigh show to <ip> dev eth0`, 1.5 s process timeout, no
    shell, IPv6 only, INCOMPLETE/FAILED rejected, MAC normalised) and
    `NeighborDeviceResolver` (kernel neighbor entry → MAC → existing device
    `device:<12hex>`, no auto-create, gateway/eBlocker MAC excluded,
    `DeviceIpUpdater.refresh()` for the existing learning/firewall/ACL
    path, 64 striped locks). `SessionStore.getSession()` and
    `isDeviceDisabled()` use the resolver, so the first HTTP/HTTPS request
    from a fresh IPv6 privacy address is filtered even when the
    asynchronous `arpread`/Redis/NDP listener has not caught up; unknown
    non-existing devices keep the existing fail-open behavior (PR #502).
    Guice binding added in `EblockerModule`. Live VM106 verification with
    `arpread` stopped: old 4.6.4 code served `ORIGIN_CONTENT_465`
    fail-open; new code returned the eBlocker block page (HTTP 527 B
    `image/svg+xml`) for fresh HTTP and HTTPS addresses, learned the
    device IP, and the origin received no GET.
  - **Certvalidator CRL/OCSP address fallback:** `UrlSecurityPolicy`
    gains `resolveAllowed(URL)` (resolve + full validation, rejecting any
    private/disallowed address); `DefaultHttpUrlConnectionBuilder`
    resolves/validates once, deduplicates addresses and tries **IPv4
    first** followed by the remaining validated addresses. Each attempt
    rewrites the URL to the validated IP literal, preserves the `Host`
    header (original host + port) and HTTPS SNI plus JSSE endpoint
    identification on the original hostname; `SSLException` fails fast
    without trying other addresses; single-address hosts keep the old
    path. `sun.net.http.allowRestrictedHeaders=true` is set in
    `CertificateValidatorApp` and the builder, and a Surefire system
    property covers tests. `certvalidator.service` now has
    `After=eblocker-coredns.service` and `Wants=eblocker-coredns.service`
    so the validator does not start before local DNS `127.0.0.1`.
    Verification: `DefaultHttpUrlConnectionBuilderTest` 10 tests (multi-
    address fallback, Host header, IPv4-first/dedupe, redirects/timeouts/
    policy), `UrlSecurityPolicyTest` 8 tests, host TLS lab (SNI `multi.test`
    and `Host: multi.test:18443`, wrong hostname fails fast), VM106 Java 17
    fallback (`200 crl-ok`, `Host: crl.test:18096`), package check of the
    certvalidator unit/JAR. Full reactor: icapserver 2934 tests + 86
    certvalidator (0 failures/errors, 7 skipped); 22 new JUnit 5 tests (17
    icapserver, 5 certvalidator). Evidence:
    `/var/lib/eblocker-vm/evidence/4.6.5/ipv6/REPORT.md`.
- **QUIC/HTTP3 MITM expansion (PR #44, `c2ad5304`):**
  - **WebSocket (RFC 9220/8441) and WebTransport (RFC 9221/9297)** Extended
    CONNECT tunnels are accepted, filtered through **ICAP REQMOD** and
    their handshake response through **ICAP RESPMOD**. WebSocket requests
    are bridged to an upstream TLS/HTTP1.1 upgrade (fresh
    `Sec-WebSocket-Key`, `101`/`Upgrade`/`Connection`/
    `Sec-WebSocket-Accept` validated, mapped to HTTP/3 `200`) and then
    streamed bidirectionally with idle deadlines. WebTransport uses
    **webtransport-go v0.12.0** (matching quic-go v0.61.0) for the upstream
    QUIC/HTTP3 session, bridges client/upstream bidi/uni streams and
    datagrams, forwards `WT-Available-Protocols`/`WT-Protocol`, and applies
    stream/datagram/flow-control/idle limits
    (`-max-tunnel-streams` 64, `-max-tunnel-datagram-size` 1200,
    `-tunnel-idle-timeout` 2m). Generic CONNECT/MASQUE (`connect-udp`,
    `connect-ip`, ...) remains rejected with `405 Method Not Allowed`
    before ICAP/upstream (no unfiltered tunnel). Host/SNI consistency and
    fail-closed `502` on ICAP errors apply to modified/tunnel requests;
    logs contain no URLs, queries, headers, cookies, tokens or bodies.
  - **0-RTT:** QUIC listener uses `Allow0RTT=true`; requests arriving
    before handshake completion (`!r.TLS.HandshakeComplete`) are rejected
    with **`425 Too Early`** without ICAP/upstream contact, and the same
    connection works normally afterwards.
  - **ECH / SNI-less ClientHello:** ECH keys are generated/cached per
    outer SNI (LRU 256, TTL 1 h, X25519/HKDF-SHA256/AES-128-GCM);
    unknown origin ECH configuration triggers an RFC 9849 ECH rejection
    with **`retry_configs`** (no hard handshake failure); following the
    retry decrypts the inner ClientHello and terminates with the inner
    SNI. Legacy ECH (`0xff50`) and SNI-less/invalid ClientHello stay
    rejected with rate-limited category-only logging (no fail-open).
  - **Integration/tooling:** `UpstreamTlsForwarderProcessor` skips
    `CONNECT` (including Extended CONNECT) to avoid self-dialing; static
    `amd64`/`arm64` QUIC proxy binaries rebuilt (`ldd`: not dynamic),
    packaging hashes verified; Go tests **64 top-level/131 events PASS**
    (race/vet PASS, 74.4 % coverage), `tests/ci/test-quic-proxy-unit.sh`
    **6/6** (new go.mod/README contract check), targeted Java tests
    17/17, `mvn verify` green (icapserver 2917 + certvalidator 81 at that
    branch point). Evidence:
    `/var/lib/eblocker-vm/evidence/4.6.5/quic/REPORT.md`.
- **HTTPS download and archive protection deepened (PR #45, `f89a1b5b`):**
  `HttpsShieldArchiveScanner` replaces the ZIP-only `HttpsShieldZipScanner`
  and inspects archive/document containers in memory (no extraction to
  disk):
  - **Formats:** ZIP, **RAR4/RAR5** (junrar 8.1.2, encrypted
    headers/entries detected, dictionary limit 64 MiB), **7z** (Apache
    Commons Compress 1.28.0 `SevenZFile`, encrypted header/content
    detected), **TAR** (PAX/GNU long names, plain and gzip/bzip2/xz
    compressed), **GZIP** (concatenated members and original `FNAME`),
    **BZIP2** and **XZ** (`org.tukaani:xz` 1.12); nested archives are
    followed recursively up to **depth 3** across formats.
  - **Document containers:** OOXML (`docx/docm/xlsx/xlsm/pptx/pptm`,
    templates), ODF and EPUB remain classified as documents but are
    deep-scanned as ZIP containers: macro binaries (`vbaProject.bin`),
    `embeddings/*`, media, ODF Basic macro XML, scripts, embedded
    binaries, nested archives, traversal, duplicates/overlap and limits;
    OOXML XML text parts keep the document-text exemption; normal
    documents pass STANDARD and STRICT.
  - **Limits/robustness:** 512 entries per archive, 8 MiB decompressed
    per entry/total (streaming, header sizes not trusted), compression
    ratio 100:1 (minimum 64 KiB), compressed-stream cap `8 MiB + 4 MiB`,
    **5 s** wall-clock scan budget, 7z/LZMA/xz memory limit 64 MiB,
    path traversal/absolute paths/NUL, duplicate names, ZIP
    central-directory/local-header overlap (ZIP quine), TAR truncation,
    encrypted/corrupt/unsupported archives. Clearly malicious content
    (EICAR, PE/ELF/Mach-O magic, PowerShell encoded commands, ClamAV
    positive, dangerous double/hidden extensions) blocks in both modes;
    structural anomalies fail open in **STANDARD** and block in
    **STRICT**; limits always stop the scan; optional ClamAV is capped at
    32 entry scans.
  - **Squid MIME forwarding fix:** `SquidConfigController` adds
    download/archive/document/dangerous MIME types to
    `/etc/squid/mimetypes` (backing the `rep_mime_type` ACL for ICAP
    RESPMOD) and reloads Squid when download protection is `STANDARD` or
    `STRICT`; mode `OFF` keeps the `text/html`/`text/xhtml` default.
  - **Dependencies/tests:** `commons-compress` 1.28.0, `org.tukaani:xz`
    1.12 and `com.github.junrar:junrar` 8.1.2 pinned centrally in
    `eblocker-parent` and added to `eblocker-icapserver`; OSV queries
    returned no known vulnerabilities. New JUnit 5 tests
    (`HttpsShieldArchiveScannerTest` 18,
    `HttpsShieldArchiveDownloadProtectionTest` 5,
    `SquidConfigControllerTest.downloadProtectionMimeTypesTest`, self-
    generated RAR/7z fixtures); full `eblocker-icapserver` suite **2958
    tests, 0 failures/errors, 7 skipped**. VM106 live HTTPS test with real
    Squid/ICAP: **56/56 checks PASS**, 38 requests (STANDARD vs STRICT
    semantics, harmless documents pass, MIME ACL proven), baseline fully
    restored. Evidence:
    `/var/lib/eblocker-vm/evidence/4.6.5/archive/REPORT.md`.
- **Dependency updates (PR #39 `f383d8f1`, PR #40 `32125660`):**
  `eblocker-ui` npm minor/patch group bumps Vite **8.4.4 → 8.4.5** and
  vue-tsc **3.4.3 → 3.4.4** (`package.json`/`package-lock.json`);
  `eblocker-parent` bumps `maven-source-plugin` **3.4.0 → 3.5.0**. Both
  Dependabot PRs are merged in `main` before 4.6.5.
- **Package versions:** `eblocker-squid`/`eblocker-squid-common` are
  **`7.8-1+eblocker4`** (first-boot timeout hardening; replaces
  `7.8-1+eblocker3`); `eblocker-coredns` stays **`0.9-9`** (no CoreDNS
  change in 4.6.5; `verify-release-assets.sh` keeps reading the version
  from the Debian changelog), `eblocker-network-tools` stays `2.4.5` and
  the 29 Debian Bookworm security backports are unchanged. VM/RPi build
  defaults, `tests/ci/test-squid-boot-race.sh`,
  `test-release-assets.sh`, `tests/apt-sync/test-publish-multiarch.sh`
  and docs use `7.8-1+eblocker4`.
- **Version, release notes, splash and message center:** application POMs
  (root, parent, baseconfig, certificate-validator, icapserver, ui),
  `eblocker-ui/package.json`/`package-lock.json`, the `eblocker-lists`
  dependency on `eblocker-icapserver:4.6.5` and current-version
  docs/scripts/CI fixtures are bumped to **`4.6.5`**
  (`eblocker-parent` `java-jwt` dependency remains `4.6.2`). DE/EN splash
  screen, release-notes menu/toolbar and controlbar release/patch
  messages target eBlockerOS `4.6.5` (link `v4.6.5`) and describe the
  Squid timeout hardening, IPv6 fixes (NDP/ICAP race, certvalidator
  CRL/OCSP fallback, coreDNS ordering), QUIC/HTTP3 expansion, archive
  protection and dependency updates, while all 4.6.4 (build
  hardening/start races, CoreDNS 0.9-9/Squid 7.8-1+eblocker3, legacy
  cleanup), 4.6.3 (toolbar badge contrast 6.34:1, RPi root auto-expand),
  4.6.2 (Shedowe Edition, About/Legal, offline help) and 4.6.1 fixes
  remain included. UI tests/fixtures (`controlbar-helpers`,
  `controlbar-messages-pause`, `settings-app-auth`, `settings-i18n`,
  `ui-style-regressions`) expect `4.6.5`/`v4.6.5` and the new contents;
  old 4.6.4 titles/links are no longer expected as current.
- **Documentation:** `docs/VM_IMAGE.md`, `docs/RASPBERRY_PI_IMAGE.md`,
  `docs/APT_SERVER.md`, `docs/GITHUB_ACTIONS.md`, `docs/MONOREPO.md`,
  `docs/ARCHITECTURE.md`, `docs/DATA_FLOW.md`, `docs/ECOSYSTEM.md`,
  `docs/README.md`, `docs/UI_MIGRATION.md`, `docs/RUNBOOK.md`,
  `SECURITY.md`, `artifacts/README.md`, `.github/workflows/release.yml`,
  `.github/ISSUE_TEMPLATE/bug_report.yml`, `subprojects/README.md`,
  `workflows/README.md`, `workflows/backports/README.md`, workflow build
  scripts, `eblocker-icapserver/readme.md`, the root README tools link and
  tool scripts/defaults updated for the 4.6.5 preparation and
  `7.8-1+eblocker4`; 4.6.4
  release/image/APT records remain preserved as history. Open follow-ups:
  RPi kernel/base-OS updates remain manual, real global IPv6 E2E and a
  Windows PC privacy-address test remain external/manual, Dependabot
  rescan of alert #71 is pending (main already pins go-redis 9.7.3),
  Dependabot PRs #39/#40 are now merged, Squid template expansion stays
  in `icapserver`/`squid_reconfigure`, and hardware boot of a 4.6.5 RPi
  image is deferred (B8).
- **Tests/checks after bump (JDK 21.0.13.1, Node v24.24.0, npm 11.21.3,
  Maven Wrapper, Go 1.27.5):** UI `npm ci` (0 vulnerabilities), `npm run
  test:vue` **46/46 files, 578/578 tests**, `typecheck:vue` and `build:vue`
  (all five SPAs: setup, advice, controlbar, dashboard, settings) PASS.
  Backend full reactor `./mvnw -B -ntp -pl
  eblocker-icapserver,eblocker-certificate-validator -am test` (VirusTotal
  env unset): **3044 tests, 0 failures/errors, 7 skipped** (2958
  `eblocker-icapserver` incl. 7 skipped + 86
  `eblocker-certificate-validator`), `BUILD SUCCESS`. CI helpers:
  `test-release-assets.sh` **6/6**, `test-coredns-version.sh` **4/4**
  (source/default checks; no 0.9-9/4.6.5 `.deb` built so optional deb check
  skipped), `test-squid-boot-race.sh` **7/7**, `test-quic-proxy-unit.sh`
  **6/6**, summarize **8/8**, unittest **8/8**. APT multiarch publish **5/5**,
  APT sync **10/10** (production APT/keys/source unchanged), updater install
  script test PASS. Go `test ./... -count=1` + `build ./...` with Go 1.27.5
  for `eblocker-coredns` (4 packages), `eblocker-tls-forwarder` and
  `eblocker-quic-proxy` (incl. `webtransport-go v0.12.0`) PASS.
  `tests/rpi/test-expand-root.sh` against the existing 4.6.4 RPi image
  (read-only source, +4 GiB disposable copy): **ALL CHECKS PASSED**, p2
  `12,713,984 → 21,102,592` sectors, p1/MBR/disk ID unchanged, run 2/3
  idempotent, `e2fsck`/`fsck.vfat` clean, source image SHA-256 before==after
  `b025528d…6617`, workdir removed. `shellcheck` on changed scripts RC 0,
  `bash -n` (81 tracked `.sh`), YAML parse (6 `.github` YAML files), relative
  Markdown links (0 missing) and `git diff --check` PASS. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.5/prep/REPORT.md`.
- **No package/image build for 4.6.5 prep:** no packages, 41-package set
  or image were built; no push, tag, GitHub release, APT
  sync/publication, VM106/Pi change or forced push was performed. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.5/prep/REPORT.md`.

## [4.6.4] - 2026-12-24

- **Build-script hardening and first-start races fixed (PR #38, `01ed8610`):**
  `fix/build-hardening` (`9010a32d`, docs `bb6b0dfe`, merged via `01ed8610`)
  is included. `tools/vm/build-vm-image.sh` now waits for cloud-init
  `status: done`, uses `ServerAliveInterval=5`/`ServerAliveCountMax=6` and
  `timeout 15` SSH probes, applies `apt-get -y dist-upgrade` so the OpenSSH
  backports are not held back, uses build-only `/usr/sbin/policy-rc.d`
  (only `squid.service` → 101, removed after install), documents/logs
  `TMPDIR` (staging seed, SSH key and qcow2/VDI/VMDK; <6 GiB warning) and
  no longer requires a live QUIC listener/UDP `:3140` before CA creation:
  binaries, service/path units, CA conditions and enable symlinks are
  verified, and the offline disk check covers `eblocker-quic-proxy.path`,
  `Unit=` and CA conditions; the dynamic version guard from
  `eblocker-parent/pom.xml` is retained.
  `tools/rpi/build-rpi-image.sh` uses case-insensitive `grep -qix` for the
  four OpenSSH-10.6 `sshd -T` checks (`port 22`, `permitrootlogin yes`,
  `passwordauthentication yes`, `usepam yes`) and verifies/enables the QUIC
  path unit in package and final verification. `eblocker-quic-proxy.service`
  gains `ConditionPathExists=/opt/eblocker-icap/keys/ssl/eblocker.cert` and
  `.../eblocker.key`; new `eblocker-quic-proxy.path` uses `PathChanged=` on
  both real CA paths and `Unit=eblocker-quic-proxy.service`
  (`WantedBy=multi-user.target`), enabled/activated by `postinst`, stopped
  by `prerm`/`factory_reset` and disabled by `postrm`. Without CA files the
  service is skipped cleanly (inactive/condition, no restart loop, no
  Missing-CA journal flood, no UDP listener); after `ssl-enable` creates
  both files the path watcher starts it automatically, manual stop is not
  overridden while files are unchanged, and a persisted CA starts directly
  on boot. `eblocker-squid` packaging uses
  `dh_installsystemd -peblocker-squid --name=squid --no-start`; its
  `postinst` writes a minimal `http_port 3128` placeholder config instead
  of Debian's `default.conf` when `/etc/squid/squid.conf` is missing and
  runs `deb-systemd-invoke restart squid.service` only on `configure` when
  systemd is running and `/opt/eblocker-icap/keys/keystore-secrets.properties`
  already exists, removing the fresh-install deadlock (certvalidator:7443
  vs. keystore secrets created by the later icapserver postinst); the 4.6.1
  `Requires=`/`After=certvalidator`, `wait-for-certvalidator` (60 s) and
  `Restart=on-failure`/`RestartSec=5s` are retained, and full template
  expansion in `eblocker-squid.postinst` remains intentionally in
  `icapserver`/`squid_reconfigure` (owned fragments/dynamic state). Build
  script `policy-rc.d` remains as defense in depth. Tests/docs:
  `QuicProxyPackagingTest`, `tests/ci/test-squid-boot-race.sh` (6/6), new
  `tests/ci/test-quic-proxy-unit.sh` (5/5 incl. optional systemd runtime
  check), verify/release workflow path-unit checks, `docs/VM_IMAGE.md`,
  `docs/RASPBERRY_PI_IMAGE.md`, `docs/GITHUB_ACTIONS.md`, `tests/README.md`;
  no VM/RPi image was built by prep, so the runtime behavior on a fresh
  image remains to be confirmed by the release run.
- **CoreDNS 0.9-9 and Squid 7.8-1+eblocker3 package bumps:**
  `subprojects/eblocker-coredns/debian/changelog` adds `0.9-9` above
  `0.9-8` (rebuilt with go-redis 9.6.3, CoreDNS 1.15.0 / Go 1.27.5) so APT
  replaces 0.9-8 installations; defaults/fixtures/docs are updated
  (`tests/ci/test-coredns-version.sh` expects 0.9-9 above 0.9-8,
  `tests/ci/test-release-assets.sh` defaults to 0.9-9 with stale-0.9-8
  rejection, `tools/rpi/build-rpi-image.sh` default 0.9-9, the release
  verification script enforces the Debian changelog version).
  `subprojects/eblocker-squid/debian/changelog` adds `7.8-1+eblocker3`
  above `7.8-1+eblocker2` for the fresh-install start guard/postinst
  hardening; VM/RPi defaults, CI/APT fixtures and docs are updated
  (`tests/ci/test-squid-boot-race.sh`, `test-release-assets.sh`,
  `test-publish-multiarch.sh`, `tools/{vm,rpi}/build-*-image.sh`). The
  release workflow builds both Squid and CoreDNS from `subprojects/*` and
  picks the new versions dynamically from the Debian changelogs.
- **Dependency updates since 4.6.3 (PRs #15–#23/#25/#27/#28/#34/#35):**
  `subprojects/eblocker-dyndns`: CoreDNS 1.11.3 → 1.14.7 (with Caddy
  pseudo-version, miekg/dns 1.1.72, quic-go 0.61.0), gRPC 1.63.2 → 1.83.2,
  x/net 0.23.0 → 0.55.0 then 0.58.0, x/crypto → 0.55.0, go-redis 9.6.1 →
  9.6.3; `eblocker-tls-forwarder`: klauspost/compress 1.17.4 → 1.21.0;
  `subprojects/eblocker-coredns`: go-redis 9.6.1 → 9.6.3; `netty-icap`:
  ant 1.8.2 → 1.10.11 (2 plugin deps), junit 4.8.1 → 4.13.1, and all four
  Netty modules aligned on 4.1.137.Final (netty-buffer 4.1.84 → 4.1.137,
  netty-common 4.1.84 → 4.1.118 → 4.1.137, handler/codec-http already
  4.1.137); `eblocker-top`: jackson-core/-databind 2.22.1 → 2.22.3
  (#17, duplicate #20 no-op) and guava 33.2.1-jre → 33.7.2-jre. PRs #24
  and #26 were closed as superseded; #32/#33 were superseded by #34.
  Verified in PR triage: build-dependencies BUILD SUCCESS, netty-icap 219
  tests (2 skipped), crypto 56, registration-api 22, dyndns Go
  tests/build/tidy for all merged PRs.
- **Legacy cleanup (PR #37, `b611b1f7`):** RestExpress and the six Ruby
  components are archived as legacy in new `docs/LEGACY.md` (ADR-0009/
  ADR-0011); `docs/MONOREPO.md`, `subprojects/README.md` mark them and
  `.github/dependabot.yml` excludes their Maven/Ruby paths (7 exclude
  paths). RestExpress PRs #29–#31 were closed with reference to ADR-0009/
  `docs/LEGACY.md`/PR #37 (not merged); 27 legacy Dependabot alerts
  (14 RestExpress, 13 Ruby) were dismissed as `not_used`; 6 active alerts
  were fixed in code (Guava 33.8.0-jre in `subprojects/eblocker-lists`,
  go-redis 9.7.3 in `subprojects/eblocker-environment-simulator`, unused
  `cling-core`/`cling-support` 2.1.2 and `commons-lang` 2.6 entries plus
  properties removed from `eblocker-parent` and `eblocker-top`); five of the
  six active alerts auto-closed as `fixed` after the merge, while the low
  `environment-simulator` go-redis alert (#71) remains open pending GitHub's
  dependency-graph rescan even though `main` already pins `9.7.3` (not
  dismissed). `eblocker-lists` `mvn test`
  showed 112/114 passing with 2 pre-existing failures
  (`EasyListNormalizationIntegrationTest.testValidatorNormalizesAndDropsRules`,
  `EasyListDomainProviderTest.createFilter`) reproduced identically on
  baseline `7b632a97`; not caused by this change, tests were not
  weakened/skipped and are documented as baseline in the legacy report.
- **Version, release notes, splash and message center:** application POMs
  (root, parent, baseconfig, certificate-validator, icapserver, ui),
  `eblocker-ui/package.json`/`package-lock.json`, the `eblocker-lists`
  dependency and current-version docs/scripts/CI fixtures are bumped to
  `4.6.4` (`eblocker-parent` `java-jwt` dependency remains `4.6.2`). DE/EN
  splash screen, release-notes link/menu label and controlbar message-center
  release/patch messages target eBlockerOS `4.6.4` (link `v4.6.4`) and
  describe the build hardening/start races, CoreDNS 0.9-9/Squid
  7.8-1+eblocker3/dependency updates, legacy cleanup and retained 4.6.3
  contents (toolbar badge contrast 6.34:1, RPi root auto-expand), 4.6.2
  contents and 4.6.1 fixes. All 4.6.3/4.6.2/4.6.1/4.6.0/4.5.x history and
  CHANGELOG entries are preserved.
- **Tests after bump (JDK 21.0.13.1, Node 24.24.0, npm 11.21.3, Maven,
  Go 1.27.5):** `npm ci` (127 packages, 0 vulnerabilities), `npm run
  test:vue` (**46/46 files, 578/578 tests**), `npm run typecheck:vue` and
  `npm run build:vue` (all five SPAs: setup, advice, controlbar, dashboard,
  settings) pass. Full Maven reactor test (`./mvnw -B -ntp -pl
  eblocker-icapserver,eblocker-certificate-validator -am test`, VirusTotal
  env unset): **2998 tests, 0 failures/errors, 7 skipped** (2917 in
  `eblocker-icapserver` incl. 7 skipped, 81 in
  `eblocker-certificate-validator`; `BUILD SUCCESS`). CI helpers:
  `test-release-assets.sh` **6/6**, `test-coredns-version.sh` **4/4**
  (source/default checks; no 0.9-9 `.deb` was built, so the optional deb
  check was skipped), `test-squid-boot-race.sh` **6/6**,
  `test-quic-proxy-unit.sh` **5/5** (incl. systemd runtime check),
  summarize **8/8**, unittest **8/8**. APT multiarch publish **5/5**, APT
  sync **10/10** (production APT/keys/source unchanged), updater install
  script test PASS, Go tests/build for `eblocker-coredns` (4 packages),
  `eblocker-tls-forwarder` and `eblocker-quic-proxy` PASS,
  `tests/rpi/test-expand-root.sh` against the existing 4.6.3 RPi image
  (read-only, +4 GiB copy) **ALL CHECKS PASSED**, shellcheck on
  changed/relevant scripts (12 pre-existing warnings in the unchanged
  `eblocker-squid.postinst`, no new warnings), `bash -n` (81 tracked
  scripts), YAML parse (6 `.github` YAML files), relative Markdown links
  (0 missing) and `git diff --check` pass.
- **No package/image build for 4.6.4 prep:** no local packages, 41-package
  set or image were built; the release build runs via GitHub Actions from
  the tagged commit. No push, tag, GitHub release, APT sync/publication,
  image build or VM106/Pi change was performed by this prep step. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.4/prep/REPORT.md`.
- **Final 4.6.4 release, packages and APT:** Release `v4.6.4` was published
  on GitHub (annotated tag object
  `c1badf71a7c58129cc1c4e9b16db003fd16e8d04` dereferencing to commit
  `5cbb403aab61b44d3ce02fd26c7995643e10e49e`, the `Merge branch
  'release/4.6.4' into main` merge commit; `main` at `5cbb403a`; GitHub
  Release ID `496343035`, title `eBlocker v4.6.4`, published latest on
  2026-12-24T16:18:40Z, `draft=false`, `prerelease=false`). The
  `Release packages` workflow run `51621167443` (`completed/success`,
  2026-12-24T16:06:07Z–16:18:45Z) built and published the release using
  GitHub Actions artifact transfer (7-day retention). The release carries
  **42 assets** = 41 `.deb` files + `SHA256SUMS` (4,684 B, SHA-256
  `ce57a8f2cb4e7087c08e0aa45e04b3de7439c78bf60d254c4df5a01b51b7811f`;
  `sha256sum -c` **41/41 OK**; 42 assets total 245,944,280 B); the release
  notes (`eBlockerOS 4.6.4 – Shedowe Edition`, Full Changelog
  `v4.6.3...v4.6.4`, link `v4.6.4`) were set with `gh release edit` without
  changing asset count, IDs, sizes or digests. Package versions:
  `eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver`, `eblocker-ui` **`4.6.4.20261224160745`** (`all`);
  `eblocker-lists` **`3.1.0~daily+20261224161043`** (`all`; GitHub hosts the
  asset filename with `.daily+` because of `~` normalization, canonicalized
  in `final-release-4.6.4/`); `eblocker-coredns` **`0.9-9`** amd64/arm64
  rebuilt by the workflow (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3);
  `eblocker-network-tools` **`2.4.5`** amd64/arm64 (byte-identical to 4.6.3
  and 4.6.2); `eblocker-squid`/`eblocker-squid-common` **`7.8-1+eblocker3`**
  amd64/arm64/all; 29 Debian Bookworm security backport packages (Unbound
  `1.26.3-0+deb12u0.eblocker1`, Tor `0.4.9.18-1+deb12u0.eblocker1`, OpenSSH
  `1:10.6p2-1+deb12u0.eblocker1`; versions equal to 4.6.3 and 4.6.2, 29/29
  byte-identical to 4.6.3 and 24/29 byte-identical to 4.6.2). The canonical
  41-package set is `/var/lib/eblocker-vm/final-release-4.6.4/` (41 `.deb` +
  `SHA256SUMS`, 41/41 OK). The APT sync of `v4.6.4` populated the signed
  multiarch repository (`binary-amd64`/`binary-arm64`, 24 stanzas each = 7
  `all` + 17 arch-specific, 41 unique pool `.deb` files byte-identical to
  `final-release-4.6.4`, `DEBS=41 MISMATCHES=0`, **553 checks OK**, 0 old
  4.6.3 entries; `InRelease` 2,982 B SHA-256
  `0944bcb94061daf1ac3c0d005a61c5962ad3b782a9a5475c189df2a7bc38e295`,
  `Release` 2,100 B
  `ec16ca3237928de15bd930ce35c9124683a2de6d6ed8668781ea30c82b014fa1`,
  `Packages` amd64 25,291 B
  `c6fa152fa48c96d0e63e9439de075638b8ec0adff4597d711d727d7ab768e34c`,
  arm64 25,260 B
  `ed0d57bd3b96bda87783d4ec2f109dce4886226874b2d4c60e6ad329655d90d5`;
  `gpgv` key `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA and
  ZeroSSL endpoints HTTP 200 `verify=0` with identical bytes; `apt-get
  update` and install simulation PASS, 234 newly installed in simulation).
  The sync-regenerated source `SHA256SUMS` has the same 41 entries in a
  different line order (SHA-256
  `2c3d2a706d8f31a9a7af84e18a146800801fa90d26298d464a411d7e921301e7`;
  sorted identical to the release asset, both 41/41 OK). Details in
  [docs/APT_SERVER.md](docs/APT_SERVER.md) and evidence
  `/var/lib/eblocker-vm/evidence/4.6.4/release-apt/REPORT.md`.
- **Final 4.6.4 VM 106 and Pi 4 verification:** Proxmox VM 106
  (`10.0.17.90`) was updated via APT from `4.6.3.20261224050112` to
  `4.6.4.20261224160745` with exactly 9 upgrades (eight eBlocker packages:
  app/UI/baseconfig/certvalidator, lists `3.1.0~daily+20261224161043`,
  CoreDNS `0.9-9`, Squid/-common `7.8-1+eblocker3`; plus Debian-Security
  `libc-ares2` `1.18.1-3 → 1.18.1-3+deb12u1`), 0 new installs/removals,
  explicit reboot downtime **25.3 s**, 0 failed units, 0 Squid boot-race
  lines, and passed **43/43 checks PASS, 0 FAIL**: QUIC Path-Unit/Missing-CA
  test **18/18** (automatic start via `PathChanged`/Condition in <1 s after
  CA return, no restart loop/Journal flood), Squid/CoreDNS autostart,
  toolbar badge contrast **6.34:1** light+dark (`--eb-accent-hover=#a83c00`),
  Shedowe branding/About/Legal/HelpCenter **14/14**, Splash/Message-Center
  4.6.4, status filter **19/19**, dark mode **14/14** (min. contrast 4.71:1,
  badge 6.34:1 in all 4 settings scenarios), GitHub-CORS protocol **20/20**
  + browser **56/56** (42 top-level + 14 dynamic chunks, 0 CORS/script
  errors), PR #492 API **16/16** + UI/picker **12/12**, HTTPS Shield
  **4/4** (89 requests), 4.4.1 fixes **5/5** (36), ZIP **9/9**, Twitch
  **4/4**, QUIC/HTTP3 **14/14**, ICAP/TLS **8/8**, filter smoke **52/52** +
  C516 **10/10**, domain format **10/10**, CoreDNS NXDOMAIN **3/3**, port
  853 **3/3**, Secure DNS **8/8**, hostname DoT/DoH **8/8**, navigation
  **42/42**, E2E **20 pass/1 skip/0 fail**, Backup v7, APT host+guest, API
  smoke **22/22**; cleanup `OFF/false/OFF`, baseline 15 devices/17 users/8
  profiles/19 blockers/14 filterlists/7 patterns; evidence
  `/var/lib/eblocker-vm/evidence/4.6.4/vm106-final/REPORT.md`. The Pi 4 was
  updated in place via APT from `4.6.3.20261224050112` with exactly 9 upgrades
  (the same eight eBlocker packages plus `libc-ares2`), two planned reboots
  (automatic Squid start via `wait-for-certvalidator` status 0, 10 core
  services active/running/enabled, `NRestarts=0`, 0 boot-race lines), and
  passed **258/258 checks PASS, 0 FAIL** plus E2E **20 pass/1 skip/0 fail**:
  badge contrast **6.34:1** light+dark, branding/About/Legal/HelpCenter
  **14/14**, dark mode **14/14** (min. contrast 4.71:1), status filter
  **19/19**, Splash/Message-Center 4.6.4, navigation **42/42**, CoreDNS
  **14/14**, Secure DNS **6/6**, port 853/ICAP **6/6** (300/300 OPTIONS),
  filter smoke **17/17**, Backup v7 **9/9**, APT **6/6**, PR #492 **17/17**,
  GitHub-CORS curl **8/8** + browser **6/6** (42/42 initial + 14/14 dynamic
  chunks, 0 CORS errors); QUIC proxy active/running/enabled, triggered by
  `eblocker-quic-proxy.path`, UDP `:3140`; baseline **13 devices/15 users/8
  profiles/14 filterlists/19 blockers/7 patterns** (the real LAN device
  `Shedowe-WLP`/User 169 was added since 4.6.3 and preserved; normalized
  baseline hash before==after
  `80906abc22daf0028129fd0786c122e887147e640ded366d7e69f4fc29aa5e73`),
  `STANDARD/true/STANDARD`, S26 `sslEnabled=false`, Ugreen sole
  `sslEnabled=true`, kernel **`6.18.70-v8+`** and root partition **235G**
  (`/dev/mmcblk0p2` 255,324,061,696 B) unchanged; test device/user removed,
  VT key file intact; evidence
  `/var/lib/eblocker-vm/evidence/4.6.4/rpi-final/REPORT.md`.
- **Final 4.6.4 VM and RPi images, verification and retention:** VM images
  `eblocker-vm-4.6.4.20261224160745-amd64.qcow2` 1,427,724,800 B SHA-256
  `dcb7f34840c473af71e6c76edaf6790dea7429700f94cd58c4d5df4234a065aa`;
  VDI `...vdi` 3,405,812,224 B
  `d92069b64280f1693f8942557b7defe74163ec4febade622561b2dc2784efc00`;
  VMDK `...vmdk` 1,391,690,240 B
  `ec8e9087167c549edba864ca5a07c6ffb0d6c7685e3a31d5b0adfa26dc2e54d1`
  (9 GiB virtual disk `9,663,676,416` B, standalone, `qemu-img check` OK;
  `images/SHA256SUMS` 12 entries = 4.6.4 + retained 4.6.3 + 4.6.2 + 4.6.0,
  12/12 OK). Fresh-overlay verification **PASS, 765/765 checks, 0 FAIL**
  (Run 2 canonical; firstboot 21/21 pre + 20/20 post, guest-state 140/140
  pre + 143/143 post/final, **408 packages**, kernel
  `6.1.0-59-cloud-amd64`, 0 failed units/0 OOM, hardening 15/15 pre +
  17/17 post/final, system suite 47/47 pre/post, UI 61/61 pre + 63/63 post,
  real reboot/persistence and cleanup; build with unchanged repo script
  including PR #38, only post-build `SHA256SUMS` retention merge by hand;
  Run 1 Squid first-boot 60 s helper timeout transparently archived,
  systemd auto-restart recovered, Run 2 clean; evidence
  `/var/lib/eblocker-vm/evidence/4.6.4/vm-image-final/REPORT.md`). RPi
  image `eblocker-rpi-4.6.4.20261224160745-arm64.img.xz` 1,067,259,988 B
  (1,017.8 MiB compressed; raw 7,054,819,328 B / 6,728.0 MiB, raw SHA-256
  `ff822708b2e370907ad6bd01a5d5335a9aac43a16d4e59dfafab576a13e0790d`) SHA-256
  `b025528d9d67560108e76d32526faf6fb6aadcdb1fc435bccedda31e2db06617`;
  offline/chroot **500 OK, 0 FAIL** (version-adjusted 4.6.3 checks plus new
  4.6.4 QUIC CA-gating/Path-Unit, Squid unit/postinst/placeholder config,
  42-asset and 6-line retention checks; no hardware boot of the new image
  file). Auto-expand is installed and enabled in the fresh 4.6.4 image
  (script/unit byte-identical to repo, marker absent) and the mounted-image
  loop test passed (`ALL CHECKS PASSED`: p2 12,713,984 → 21,102,592 sectors
  on the +4 GiB copy, p1/MBR/Disk-ID unchanged, idempotence runs 2/3, FSCK
  clean). Kernel in the image remains `6.12.25+rpt-rpi-v8`/`-2712`
  (`linux-image-rpi-v8 1:6.12.25-1+rpt1`, `EBLOCKER_RPI_APT_UPGRADE=none`;
  target `6.12.119` not included; 210 pending base upgrades in chroot
  simulation: 19 kernel/Raspi, 0 eBlocker, 1 `ssh` metapackage); built with
  the unchanged repository script (OpenSSH-10.6 `grep -qix` fix and QUIC
  path-unit checks included, no temporary copy/patch). Retention: VM 4.6.4
  + 4.6.3 + 4.6.2 + 4.6.0 + legacy 4.2.0 (4.5.2 VM removed after 4.6.0),
  RPi 4.6.4 + 4.6.3 + 4.6.2 + 4.6.0 + 4.5.2 + 4.2.0 (`rpi/SHA256SUMS` 6
  lines, 6/6 OK). The context folder was updated to the 4.6.4 VM qcow2,
  retained 4.2.0 VM qcow2, 4.6.4 RPi image, retained 4.2.0 RPi image and a
  matching 4-line `SHA256SUMS` (`sha256sum -c` 4/4 OK); the superseded 4.6.3
  context copies were removed (`Corefile`, `eblocker-monorepo/`, `status`
  and `trufflehog.*` untouched; product images read-only verified and
  unchanged). Documentation/artifacts updated: `CHANGELOG.md`,
  `artifacts/README.md`, `artifacts/SHA256SUMS`, `docs/README.md`,
  `docs/APT_SERVER.md`, `docs/GITHUB_ACTIONS.md`, `docs/MONOREPO.md`,
  `docs/RASPBERRY_PI_IMAGE.md`, `docs/VM_IMAGE.md`,
  `docs/VM_LATEST_BUILD_VERIFICATION.md`; evidence
  `/var/lib/eblocker-vm/evidence/4.6.4/docs-final/REPORT.md`.
- **Dependabot state at 4.6.4 finalization:** GitHub API reports 27 dismissed
  (`not_used`) legacy alerts, five of the six PR #37-fixed alerts
  auto-closed as `fixed`, and **one open low-severity alert** (#71,
  `github.com/redis/go-redis/v9` in
  `subprojects/eblocker-environment-simulator/go.mod`); `main` already pins
  `v9.7.3`, GitHub's dependency-graph rescan/auto-close is still pending and
  the alert was not dismissed. Dependabot PRs #39 (npm minor/patch group in
  `eblocker-ui`) and #40 (`maven-source-plugin` 3.4.0 → 3.5.0) remain open
  and are not part of 4.6.4.

## [4.6.3] - 2026-12-24

- **Toolbar edition badge contrast fixed (WCAG AA):** `fix/badge-contrast`
  (`05964f2d`) is merged into the release. The `Shedowe Edition` toolbar badge
  now uses `var(--eb-accent-hover,#a83c00)` and reaches a contrast ratio of
  **6.34:1** (previously 3.80:1), meeting WCAG AA. The new regression test
  `eblocker-ui/src-vue/__tests__/settings-badge-contrast.spec.ts` protects the
  token/value and contrast; the Vue suite now runs 46 files / 578 tests.
- **Raspberry Pi root auto-expand on first boot:** `feat/rpi-auto-expand`
  (`41110cb3`) is merged into the release. New Raspberry Pi images install and
  enable `tools/rpi/eblocker-expand-root` and
  `tools/rpi/eblocker-expand-root.service`; on first boot the service grows
  root partition p2 and its ext4 filesystem to the full SD card, validates
  that the MBR disk identifier and p1/boot stay unchanged, writes an
  idempotence marker and retries on error without blocking boot. The standard
  Linux kernel remains unchanged and no `dist-upgrade` is performed. The build
  script integration/verification, documentation and
  `tests/rpi/test-expand-root.sh` loop-image regression test are included.
  Existing 4.6.2/older flashed images and APT updates do not gain the
  auto-expand unit automatically.
- **Version, release notes, splash and message center:** the application POMs
  (root, parent, baseconfig, certificate-validator, icapserver, ui),
  `eblocker-ui/package.json`/`package-lock.json`, the `eblocker-lists`
  dependency and current-version docs/scripts/CI fixtures are bumped to
  `4.6.3` (the `eblocker-parent` `java-jwt` dependency remains `4.6.2`). DE/EN
  splash screen, release-notes link/menu label and controlbar message-center
  release/patch messages target eBlockerOS `4.6.3` (link `v4.6.3`) and
  describe the toolbar badge contrast fix and Raspberry Pi first-boot root
  auto-expand, while noting that all 4.6.2 contents (Shedowe Edition, About
  eBlocker and Legal notices without donation links, integrated offline help)
  and 4.6.1 fixes remain included. All 4.6.2/4.6.1/4.6.0/4.5.x history and
  CHANGELOG entries are preserved.
- **Tests after bump (JDK 21, Node 24.24.0, npm 11.21.3, Maven, Go 1.27.5):**
  `npm ci` (127 packages, 0 vulnerabilities), `npm run test:vue`
  (**46/46 files, 578/578 tests**), `npm run typecheck:vue` and
  `npm run build:vue` (all five SPAs: setup, advice, controlbar, dashboard,
  settings) pass. Full Maven reactor test (`./mvnw -B -ntp -pl
  eblocker-icapserver,eblocker-certificate-validator -am test`, VirusTotal
  env unset): **2997 tests, 0 failures/errors, 7 skipped** (2916 in
  `eblocker-icapserver` incl. 7 skipped, 81 in
  `eblocker-certificate-validator`; `BUILD SUCCESS`). CI helpers
  (`test-release-assets.sh` **6/6**, `test-coredns-version.sh` **4/4** /
  **5/5** with the unchanged CoreDNS 0.9-8 packages, `test-squid-boot-race.sh`
  **5/5**, summarize **8/8**, unittest **8/8**), APT multiarch publish
  (**5/5**), APT sync (**10/10**), `tests/rpi/test-expand-root.sh` (**ALL
  CHECKS PASSED**), shellcheck on changed/relevant scripts, `bash -n` (80
  scripts), YAML parse checks and `git diff --check` pass.
- **No package build for 4.6.3 prep:** unlike the 4.6.2 prep, no local
  packages, canonical 41-package set or image were built. The release build
  runs via GitHub Actions from the tagged commit. No push, tag, GitHub
  release, APT sync/publication, image build or VM106/Pi change was performed
  by this prep step. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.3/prep/REPORT.md`.
- **Final 4.6.3 release, packages and APT:** Release `v4.6.3` was published
  on GitHub (annotated tag object
  `52c7404f86a3115a9bf8ba8935381ab445b5c740` dereferencing to commit
  `1631feed02668114c978ae0c7b1d4a39ec864368`, the `Merge branch
  'release/4.6.3' into main` merge commit; `main` at `1631feed`; GitHub
  Release ID `495652027`, published latest on 2026-12-24T05:10:46Z, not
  draft/prerelease). The `Release packages` workflow run `51513654821`
  (`completed/success` through all jobs including Publish release assets)
  built and published the release using GitHub Actions artifact transfer
  (7-day artifact retention). The release carries **42 assets** = 41 `.deb`
  files + `SHA256SUMS` (4,684 B, SHA-256
  `72e35abccce1a7a082269f872460d8a2249ca33feaeaf6601a1888e5ebfb8efa`;
  `sha256sum -c` **41/41 OK**; 42 assets total 245,848,876 B); the
  release notes (`eBlockerOS 4.6.3 – Shedowe Edition`, Full Changelog
  `v4.6.2...v4.6.3`, link `v4.6.3`) were set with `gh release edit` without
  changing asset count, IDs, sizes or digests. Package versions:
  `eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver`, `eblocker-ui` **`4.6.3.20261224050112`** (`all`);
  `eblocker-lists` **`3.1.0~daily+20261224050524`** (`all`; GitHub hosts the
  asset filename with `.daily+` because of `~` normalization, canonicalized
  in `final-release-4.6.3/`); `eblocker-coredns` **`0.9-8`** amd64/arm64
  rebuilt by the workflow (CoreDNS 1.15.0 / Go 1.27.5);
  `eblocker-network-tools` **`2.4.5`** amd64/arm64 (byte-identical to 4.6.2);
  `eblocker-squid`/`eblocker-squid-common` **`7.8-1+eblocker2`**
  amd64/arm64/all (rebuilt at the same version); 29 Debian Bookworm security
  backport packages (Unbound `1.26.3-0+deb12u0.eblocker1`, Tor
  `0.4.9.18-1+deb12u0.eblocker1`, OpenSSH
  `1:10.6p2-1+deb12u0.eblocker1`; 24/29 byte-identical to 4.6.2, 5/29
  rebuilt at the same version: tor amd64/arm64, tor-geoipdb,
  openssh-tests amd64/arm64). The canonical 41-package set is
  `/var/lib/eblocker-vm/final-release-4.6.3/` (41 `.deb` + `SHA256SUMS`,
  41/41 OK). The APT sync of `v4.6.3` populated the signed multiarch
  repository (`binary-amd64`/`binary-arm64`, 24 stanzas each = 7 `all` + 17
  arch-specific, 41 unique pool `.deb` files byte-identical to
  `final-release-4.6.3`, `DEBS=41 MISMATCHES=0`, **614 checks OK**, 0 old
  4.6.2 entries; `InRelease` 2,982 B SHA-256
  `d601e05ffe8c35ed497dcba086d9b2378139136f602dc16ad2d76bd96140e4a1`,
  `Release` 2,100 B
  `8805007ef74edb652e3d1aa44242ae4e1c2df3af06b239c64c6c2ceb9adcb1af`,
  `Packages` amd64 25,291 B
  `dc0cf1516938c16bccb58c5dd2904b108039bcee19199b1f5bd37c69cf7d13e4`,
  arm64 25,260 B
  `a3d9d70bb22309fd63046b7183770c3b16e6bd61b96f4526d6ddeaed6236c927`;
  `gpgv` key `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA and
  ZeroSSL endpoints HTTP 200 `verify=0` with identical bytes; `apt-get
  update` and install simulation PASS, 234 newly installed in simulation).
  The sync-regenerated source `SHA256SUMS` has the same 41 entries in a
  different line order (SHA-256
  `7105759f6f3a8aa2191ab4249bdb41f6e209a963988953f92ec0618371479838`;
  sorted identical to the release asset, both 41/41 OK). Details in
  [docs/APT_SERVER.md](docs/APT_SERVER.md) and evidence
  `/var/lib/eblocker-vm/evidence/4.6.3/release-apt/REPORT.md`.
- **Final 4.6.3 VM 106 and Pi 4 verification:** Proxmox VM 106
  (`10.0.17.90`) was updated via APT from `4.6.2.20261223222240` to
  `4.6.3.20261224050112` with exactly 5 upgrades (four app packages + lists
  `3.1.0~daily+20261224050524`), 0 new installs/removals, explicit reboot
  downtime **26.2 s**, 0 failed units, 0 Squid boot-race lines, and passed
  **41/41 checks PASS, 0 FAIL**: Squid/CoreDNS autostart, toolbar badge
  contrast **6.34:1** light+dark (`--eb-accent-hover=#a83c00`), Shedowe
  branding/About/Legal/HelpCenter **14/14**, Splash/Message-Center 4.6.3,
  status filter **19/19**, dark mode **14/14** (min. contrast 4.71:1,
  badge 6.34:1 in all 4 settings scenarios), GitHub-CORS protocol **20/20**
  + browser **56/56** (42 top-level + 14 dynamic chunks, 0 CORS/script
  errors), PR #492 API **16/16** + UI/picker **12/12**, HTTPS Shield
  **4/4** (89 requests), 4.4.1 fixes **5/5** (36), ZIP **9/9**, Twitch
  **4/4**, QUIC/HTTP3 **14/14**, ICAP/TLS **8/8**, filter smoke **52/52** +
  C516 **10/10**, domain format **10/10**, CoreDNS NXDOMAIN **3/3**, port
  853 **3/3**, Secure DNS **8/8**, hostname DoT/DoH **8/8**, navigation
  **42/42**, E2E **20 pass/1 skip/0 fail**, Backup v7, APT host+guest, API
  smoke **22/22**; cleanup `OFF/false/OFF`, baseline 15 devices/17 users/8
  profiles/19 blockers/14 filterlists/7 patterns; live CoreDNS package
  `0.9-8` (CoreDNS-1.15.0/go1.27.5; the 4.6.3 canonical package is rebuilt
  at the same version); Squid 7.8 FTP deny HTTP 403; evidence
  `/var/lib/eblocker-vm/evidence/4.6.3/vm106-final/REPORT.md`. Transparent
  note: during the APT upgrade restart the certvalidator restart produced
  one-time Squid helper crash lines in the old boot; Squid recovered
  automatically and after the explicit reboot/final there were 0 boot-race
  lines. The Pi 4 was updated in place via APT from
  `4.6.2.20261223222240` with exactly 5 upgrades, two planned reboots
  (automatic Squid start via `wait-for-certvalidator` status 0, 10 core
  services active/running/enabled, `NRestarts=0`), and passed **250/250
  checks PASS, 0 FAIL** plus E2E **20 pass/1 skip/0 fail**: badge contrast
  **6.34:1** light+dark, branding/About/Legal/HelpCenter **14/14**, dark
  mode **14/14** (min. contrast 4.71:1), status filter **19/19**,
  Splash/Message-Center 4.6.3, navigation **42/42**, CoreDNS **14/14**,
  Secure DNS **6/6**, port 853/ICAP **6/6** (300/300 OPTIONS), filter smoke
  **17/17**, Backup v7 **9/9**, APT **6/6**, PR #492 **17/17**, GitHub-CORS
  curl **8/8** + browser **6/6** (42/42 initial + 14/14 dynamic chunks, 0
  CORS errors); baseline 12 devices/14 users/8 profiles/14 filterlists/19
  blockers/7 patterns, `STANDARD/true/STANDARD`, S26 `sslEnabled=false`,
  Ugreen sole `sslEnabled=true`, kernel **`6.18.70-v8+`** and root
  partition **235G** (`/dev/mmcblk0p2` 255,324,061,696 B) unchanged; test
  device/user removed, VT key file intact; evidence
  `/var/lib/eblocker-vm/evidence/4.6.3/rpi-final/REPORT.md`.
- **Final 4.6.3 VM and RPi images, verification and retention:** VM images
  `eblocker-vm-4.6.3.20261224050112-amd64.qcow2` 1,342,570,496 B SHA-256
  `6e0bcbd7b771b6b9d3ef418174d81bcdf41272d2c66327633dfe29565c2042bb`;
  VDI `...vdi` 3,145,765,376 B
  `166e5882f6ac4e339e360ec1ba6d9f45a08ba090b80a2417ef718b7a21cc201b`;
  VMDK `...vmdk` 1,308,200,448 B
  `70a306f9a46a00cd1e65336b8b37bcdf56fc28754599c9c963ff33aeb88b33e6`
  (9 GiB virtual disk `9,663,676,416` B, standalone, `qemu-img check` OK;
  `images/SHA256SUMS` 9 entries = 4.6.3 + retained 4.6.2 + retained 4.6.0,
  9/9 OK). Fresh-overlay verification **PASS, 694/694 checks, 0 FAIL**
  (firstboot 21/21 pre + 20/20 post, guest-state 132/132 pre + 138/138
  post/final, **408 packages**, kernel `6.1.0-59-cloud-amd64`, 0 failed
  units/0 OOM, services incl. `eblocker-quic-proxy`, Squid 7.8
  `7.8-1+eblocker2` with active `acl ipv4clients src ipv4`/0 `0.0.0.0/0`
  warnings, CoreDNS `0.9-8` 1.15.0/go1.27.5, no `sshd`, lists
  `20261224050524`; UI 4.6.3 Shedowe/About/Legal/HelpCenter, badge 6.34:1,
  Splash/Message-Center, nav 42/42, Update UI; HTTPS Shield/system suite
  46/46, UI branding 14/14, badge 2/2, API smoke 23/23, real reboot and
  persistence, cleanup PASS; build attempts 1/2 failed in the test harness
  (SSH keepalive drop, host `/tmp` full during VDI conversion), attempt 3
  succeeded with temporary external `tools/vm/build-vm-image.sh` copy (repo
  unchanged; patch
  `/var/lib/eblocker-vm/evidence/4.6.3/vm-image-final/build/vm-build-script-4.6.3-temp.patch`);
  evidence `/var/lib/eblocker-vm/evidence/4.6.3/vm-image-final/REPORT.md`).
  RPi image `eblocker-rpi-4.6.3.20261224050112-arm64.img.xz`
  1,068,421,852 B (1,018.9 MiB compressed; raw 7,054,819,328 B / 6,728.0
  MiB, raw SHA-256
  `5f9b1feaa23ea5e15b12ccf428e2b74425d06f6f08ebcb8c718a66cfbcca1d12`) SHA-256
  `f337e58bf720012b788faf41bbeb544ba983d7cea80058c3f3d11efdd36d8a3a`;
  offline/chroot **465 OK, 0 FAIL** (version-adjusted 4.6.2 checks plus
  4.6.3 UI/badge/About/Legal/Help/Splash/Message-Center and auto-expand
  checks; no hardware boot of the new image file). Auto-expand is installed
  and enabled in the fresh 4.6.3 image (script/unit byte-identical to repo,
  marker absent) and the mounted-image loop test `tests/rpi/test-expand-root.sh`
  passed (`ALL CHECKS PASSED`: p2 12,713,984 → 21,102,592 sectors on the
  +4 GiB copy, p1/MBR/Disk-ID unchanged, idempotence runs 2/3, FSCK clean).
  Kernel in the image remains `6.12.25+rpt-rpi-v8`/`-2712`
  (`linux-image-rpi-v8 1:6.12.25-1+rpt1`, `EBLOCKER_RPI_APT_UPGRADE=none`;
  target `6.12.119` not included; 210 pending base upgrades in chroot
  simulation: 19 kernel/Raspi, 0 eBlocker, 1 `ssh` metapackage); the
  unchanged build script's OpenSSH 10.6 `sshd -T` Mixed-Case check required
  a temporary external copy with four `grep -qx`→`grep -qix` changes (repo
  clean; patch under `evidence/4.6.3/rpi-image-final/logs/`). Retention:
  VM 4.6.3 + 4.6.2 + 4.6.0 + legacy 4.2.0 (4.5.2 VM removed after 4.6.0),
  RPi 4.6.3 + 4.6.2 + 4.6.0 + 4.5.2 + 4.2.0 (`rpi/SHA256SUMS` 5 lines, 5/5
  OK). The context folder was updated to the 4.6.3 VM qcow2, retained 4.2.0
  VM qcow2, 4.6.3 RPi image, retained 4.2.0 RPi image and a matching 4-line
  `SHA256SUMS` (`sha256sum -c` 4/4 OK); the superseded 4.5.2 context copies
  were removed (`Corefile`, `eblocker-monorepo/`, `status` and
  `trufflehog.*` untouched; product images read-only verified and
  unchanged). Documentation/artifacts updated: `CHANGELOG.md`,
  `artifacts/README.md`, `artifacts/SHA256SUMS`, `docs/APT_SERVER.md`,
  `docs/GITHUB_ACTIONS.md`, `docs/MONOREPO.md`,
  `docs/RASPBERRY_PI_IMAGE.md`, `docs/VM_IMAGE.md`,
  `docs/VM_LATEST_BUILD_VERIFICATION.md`; evidence
  `/var/lib/eblocker-vm/evidence/4.6.3/docs-final/REPORT.md`.
- **Post-release maintenance on `main` (not part of 4.6.3):** after the
  release, dependency PRs #15–#23, #25, #27, #28, #34 and #35 were merged
  into `main` (final `main` `5d2ff80d`; #34 `klauspost/compress` 1.21.0 and
  `go-redis` 9.6.3, #35 Netty alignment 4.1.137.Final); #24, #26, #32 and
  #33 were closed as superseded, #29–#31 (RestExpress legacy) remain open.
  Verify run `51523964155` on `5d2ff80d` succeeded on Attempt 2. Follow-up
  for the next release: bump the `eblocker-coredns` package version from
  `0.9-8` to `0.9-9`; see `/var/lib/eblocker-vm/evidence/pr-triage/REPORT.md`.

## [4.6.2] - 2026-12-23

- **Shedowe Edition branding and independence disclaimer:** `feat/branding-help`
  (`096d4187`) is merged into the release. The central `BRANDING.edition`
  constant (`Shedowe Edition`) identifies the fork with an edition badge in
  the settings toolbar and in the About/Legal pages, a clear disclaimer that
  this is an independent fork not affiliated with, operated, supported or
  endorsed by eBlocker Open Source GmbH, and the preserved trademark notice
  (existing eBlocker names/logos are used only to describe the fork's origin).
  The Legal page carries the EUPL 1.2 modification notice dated 23 December
  2026 and keeps the original copyright notices. The DPMA/EUIPO trademark
  register check and legal assessment of the fork's trademark/branding usage
  remain open operator items.
- **About eBlocker and Legal pages rewritten without donation links:** both
  pages are new end-user-oriented DE/EN screens covering eBlockerOS and its
  actual core features, deployment options, open-source/licence/trademark
  information and help entries. Donation buttons, donation appeals and
  donation locale keys were removed from About/Legal, and the sidebar
  donation CTA (`eBlocker unterstützen`/`Support eBlocker`) was removed.
  Other help entries outside the settings app were not changed.
- **Integrated offline help:** the toolbar Help button opens an inline help
  center directly in the UI (4 categories, 15 topics, token search, category/
  topic navigation, related topics, DE/EN) without external documentation
  links, popups or iframes; `ConsoleService.goToStaticHelp` and the external
  help URL locale key were removed. Existing `HelpIcon`/`HelpInline` dialogs
  continue to work.
- **Version, release notes, splash and message center:** the application
  POMs (root, parent, baseconfig, certificate-validator, icapserver, ui),
  `eblocker-ui/package.json`/`package-lock.json`, the `eblocker-lists`
  dependency and current-version docs/scripts/CI fixtures are bumped to
  `4.6.2`. DE/EN splash screen, release-notes link/menu label and controlbar
  message-center release/patch messages target eBlockerOS `4.6.2` (link
  `v4.6.2`) and describe Shedowe Edition, the rewritten About/Legal pages
  without donation links and the integrated offline help while noting that
  all 4.6.1 fixes and earlier features remain included. All 4.6.1/4.6.0/4.5.x
  history and CHANGELOG entries are preserved.
- **Tests after bump (JDK 21, Node 24.24.0, npm 11.21.3, Maven, Go 1.27.5):**
  `npm ci` (127 packages, 0 vulnerabilities), `npm run test:vue`
  (**45/45 files, 574/574 tests**), `npm run typecheck:vue` and
  `npm run build:vue` (all five SPAs) pass. Full Maven reactor test
  (`mvnw -B -ntp -pl eblocker-icapserver,eblocker-certificate-validator -am
  test`, VirusTotal env unset): **2997 tests, 0 failures/errors** (2916 in
  `eblocker-icapserver` incl. 7 skipped, 81 in
  `eblocker-certificate-validator`; `BUILD SUCCESS`). CI helpers
  (`test-release-assets.sh` **6/6**, `test-coredns-version.sh` **5/5**,
  `test-squid-boot-race.sh` **5/5**, summarize **8/8**, unittest **8/8**),
  APT multiarch publish (**5/5**) and APT sync (**10/10**), shellcheck,
  `bash -n`, YAML and `git diff --check` pass.
- **Local canonical 4.6.2 package build (not published):** 41 `.deb` files
  plus `SHA256SUMS` (4,684 B, SHA-256
  `59e4b9e086c5714e3e4a9606bd604055d2df11a122cdd24d3d4f1a0664d20288`,
  `sha256sum -c` 41/41 OK; 7 `all`, 17 `amd64`, 17 `arm64`;
  **244,491,906 B** `.deb` total) in
  `/var/lib/eblocker-vm/final-release-4.6.2/`: the four app packages built
  locally as `4.6.2.20261223222240` (JDK 21/Node 24, with 4.6.2 splash/
  message/link/Shedowe markers and no old 4.6.1 title); `eblocker-lists
  3.1.0~daily+20261223165157` reused unchanged from the verified 4.6.1 set
  (originally verified in the 4.6.0 set); `eblocker-coredns 0.9-8`
  amd64/arm64 reused unchanged from the corrected 4.6.1 packages (Go 1.27.5,
  CoreDNS 1.15.0, unit guard); `eblocker-squid`/`eblocker-squid-common
  7.8-1+eblocker2` reused unchanged from the verified 4.6.1 set;
  `eblocker-network-tools 2.4.5` and the 29 Unbound/Tor/OpenSSH backports
  reused unchanged (37 reused packages hash-identical to 4.6.1).
  `workflows/ci/verify-release-assets.sh` passed on the 41-package directory
  (41/41) and `sha256sum -c` passed 41/41;
  `/var/lib/eblocker-vm/final-release-4.6.1/` is unchanged. Evidence/logs:
  `/var/lib/eblocker-vm/evidence/4.6.2/prep/REPORT.md`. No push, tag, GitHub
  release, APT sync/publication, image build or VM106/Pi change.

## [4.6.1] - 2026-12-23

- **Squid boot-race fix and package bump `7.8-1+eblocker2`:** the installed
  `squid.service` now has `Requires=`/`After=certvalidator.service`, runs a
  packaged `/usr/lib/eblocker-squid/wait-for-certvalidator` probe in
  `ExecStartPre` until `127.0.0.1:7443` accepts connections (up to 60 s),
  uses `Restart=on-failure` with `RestartSec=5s` and `KillMode=control-group`.
  This prevents Squid's `ssl_crt_validator` `nc` helpers from exiting in a
  rapid crash loop while the `Type=simple` certvalidator JVM is still loading
  caches and binding port 7443 during boot. `subprojects/eblocker-squid/debian`
  gets the `7.8-1+eblocker2` changelog entry, installs the helper via
  `debian/rules`/`eblocker-squid.install`, keeps `debian/eblocker-squid.service`
  in sync with `tools/systemd/squid.service`, and bumps all current
  version/default references (docs, RPi/VM build defaults, release/APT test
  fixtures). Regression tests cover packaging wiring, unit ordering and
  restart policy, config port coupling and the wait helper readiness/timeout
  behavior.
- **CoreDNS package version bump `0.9-8`:** `eblocker-coredns` is bumped from
  `0.9-7` to `0.9-8` (same CoreDNS 1.15.0 / Go 1.27.5 binaries) so normal APT
  upgrades replace 4.6.0 installations instead of silently treating the rebuilt
  package as a same-version reinstall. `workflows/ci/verify-release-assets.sh`
  rejects an `eblocker-coredns` package whose version differs from the top
  Debian changelog entry; tests, the RPi build default and current docs expect
  `0.9-8`.
- **Version, release notes, splash and message center:** the application
  POMs (root, parent, baseconfig, certificate-validator, icapserver, ui),
  `eblocker-ui/package.json`/`package-lock.json`, the
  `eblocker-lists` dependency and current-version docs/scripts/CI fixtures are
  bumped to `4.6.1`. DE/EN splash screen, release-notes link/menu label and
  controlbar message-center release/patch messages target eBlockerOS `4.6.1`
  (link `v4.6.1`) and describe the Squid boot-race fix and CoreDNS `0.9-8`
  package bump while noting that the 4.6.0 features remain included. All
  4.6.0/4.5.x history, release notes and CHANGELOG entries are preserved.
- **Tests after bump (JDK 21, Node 24.24.0, npm 11.21.3, Maven 3.10.3, Go
  1.27.5):** `npm ci` (127 packages, 0 vulnerabilities), `npm run test:vue`
  (**44/44 files, 568/568 tests**), `npm run typecheck:vue` and
  `npm run build:vue` (all five SPAs) pass. Full Maven reactor test
  (`mvn -B -ntp -pl eblocker-icapserver,eblocker-certificate-validator -am
  test`, VirusTotal env unset): **2997 tests, 0 failures, 0 errors, 7
  skipped** (2916 in `eblocker-icapserver`, 81 in
  `eblocker-certificate-validator`; `BUILD SUCCESS`). CI helpers
  (`test-release-assets.sh` **6/6**, `test-coredns-version.sh` **5/5**,
  `test-squid-boot-race.sh` **5/5**, summarize **8/8**), APT multiarch publish
  (**5/5**) and APT sync (**10/10**) pass; `git diff --check` passes.
- **Local canonical 4.6.1 package build (not published):** 41 `.deb` files
  plus `SHA256SUMS` (4,684 B, SHA-256
  `c2306b6338dd61a0b4a7a9e2a47a54d00fb7b3d4f3bb4c7e413005a21aa6e381`,
  `sha256sum -c` 41/41 OK) in
  `/var/lib/eblocker-vm/final-release-4.6.1/`, totaling **244,490,372 B**
  (7 `all`, 17 `amd64`, 17 `arm64`): four application packages built locally
  as `4.6.1.20261223204350` (with 4.6.1 splash/message/link markers and no
  old 4.6.0 title); `eblocker-lists 3.1.0~daily+20261223165157` reused
  unchanged from the verified 4.6.0 set; `eblocker-coredns 0.9-8`
  amd64/arm64 (Go 1.27.5, CoreDNS 1.15.0); `eblocker-squid 7.8-1+eblocker2`
  amd64 and `eblocker-squid-common 7.8-1+eblocker2` built locally in Debian
  12 Docker with the new unit/wait helper; `eblocker-squid` arm64 repackaged
  from the verified `7.8-1+eblocker1` arm64 package with new unit/helper,
  control/changelog/md5sums and all 38 binary hashes identical to
  `eblocker1`; `eblocker-network-tools 2.4.5` and the 29
  Unbound/Tor/OpenSSH backports reused unchanged from the verified 4.6.0
  set. `workflows/ci/verify-release-assets.sh` passed on the actual directory
  (41/41) and `sha256sum -c` passed 41/41; `qemu-user` arm64
  `squid -v`/`-k parse` RC 0 and FTP-deny smoke passed.
  Evidence/logs: `/var/lib/eblocker-vm/evidence/4.6.1/prep/REPORT.md`.
  No push, tag, GitHub release, APT sync/publication, image build or
  Pi/VM106 change was performed; no secrets were processed.

## [4.6.0] - 2026-12-23

- **Security package updates and 41-package release set:**
  - **Go/CoreDNS:** Go toolchain pinned to **1.27.5** in all three shipped Go
    modules and CI; `golang.org/x/net` **0.65.0**, `golang.org/x/crypto`
    **0.62.0**, `x/sys` 0.51.0 and `x/text` 0.45.0 updated for
    `eblocker-tls-forwarder`, `eblocker-quic-proxy` and
    `subprojects/eblocker-coredns`; `quic-go` remains deliberately v0.61.0 in
    the QUIC proxy (v0.67.0 fails the existing E2E tests). CoreDNS updated from
    1.14.7 to **1.15.0** and rebuilt as `eblocker-coredns 0.9-7` for amd64 and
    arm64 with Go 1.27.5.
  - **Squid 7.8 and FTP deny:** interim FTP gateway mitigation (port 21 removed
    from `Safe_ports`, `acl ftp_proto proto FTP` denied before all allow rules,
    guard tests for no `cache_peer`/`icp_port` and `cache deny all`), plus the
    rebased `subprojects/eblocker-squid` on Squid **7.8** (`7.8-1+eblocker1`,
    dropped upstream patch 0008, ported eBlocker certificate/logging/ACL/error
    changes). amd64 and arm64 packages built and verified: `squid -k parse`
    RC 0, FTP-deny smoke 403 `ERR_ACCESS_DENIED`, Squid test suite **122/122
    PASS** on both architectures (arm64 under qemu-user binfmt); the former
    local arm64 blocker is resolved.
  - **Debian Bookworm security backports:** pinned source rebuilds of Unbound
    **1.26.3** (`1.26.3-0+deb12u0.eblocker1`), Tor **0.4.9.18**
    (`0.4.9.18-1+deb12u0.eblocker1`) and OpenSSH **10.6p2**
    (`1:10.6p2-1+deb12u0.eblocker1`) for amd64/arm64, with build/verify
    scripts and patches under `workflows/backports/` (29 `.deb` packages).
  - **Release/APT/image integration:** `release.yml` builds/verifies/uploads
    the 29 backport packages in a dedicated `backports` job; `publish` and
    `cleanup` depend on it. `workflows/ci/verify-release-assets.sh` validates
    exactly **41** packages (7 `all`, 17 `amd64`, 17 `arm64`) including
    `eblocker-squid 7.8-1+eblocker1` and OpenSSH epoch handling; APT publish
    and GitHub release sync handle Debian epochs and merge by
    `(package, architecture)`. `tools/vm/build-vm-image.sh` and
    `tools/rpi/build-rpi-image.sh` select/verify the exact Squid/Unbound/Tor
    versions (OpenSSH backport only in RPi root-SSH mode; OpenSSH remains
    purged from the finalized VM image). Docs updated for the 41-package set;
    no sync, publish, image build or VM106/Pi change was performed.
- **PR #492: content lists, element picker and Scriptlets 2.0 (merged in
  `fcd7697a`, branch `feat/pr492-vue-ui` @ `cef55f7e`):** backend and Vue UI
  support for custom content lists (manual entry or download URL, `easylist`
  format, per-list switches), custom element-hiding rules with a ControlBar
  element picker (domain-scoped preview/check/apply, duplicate handling,
  parent/underneath selection, large-area confirmation, localized UI), and
  Scriptlets 2.0 with a pinned uBlock scriptlet set plus fallback aliases.
  Includes blocking/list validation and persistence updates, CSP/post-message/
  routing hardening, backup/restore fields, the new
  `ElementHidingRulesDialog`/`PickerSaveView`/`PickerEntry` UI components and
  user/help documentation (`docs/CONTENT_BLOCKER_PICKER_{DE,EN}.md`).
- **Retained 4.5.2 features:** Personal Device Firewall status filter
  (All/Allowed/Partially blocked/Blocked with facets/search/selection), dark
  mode (Light/Dark/System) across all five Vue SPAs with `/theme-init.js`, and
  the first-party GitHub asset CORS exception in HTTPS Shield all remain
  included.
- **Version, release notes, splash and message center:** POMs (root, parent,
  baseconfig, certificate-validator, icapserver, ui),
  `eblocker-ui/package.json`/`package-lock.json`, the `eblocker-lists`
  dependency, current-version references in docs/scripts/CI fixtures and the
  CI release-assets test are bumped to `4.6.0`. DE/EN splash screen,
  release-notes link/menu label and controlbar message-center release/patch
  messages plus UI tests now target eBlockerOS `4.6.0` (link `v4.6.0`) and
  describe the security updates, PR #492 features and retained 4.5.2
  features. All 4.5.2/4.5.1 release notes, CHANGELOG history and feature texts
  remain preserved.
- **Combined verification (JDK 21, Node 24.24.0, npm 11.21.3, Maven 3.9.9,
  Go 1.27.5):** `npm ci` (127 packages, 0 vulnerabilities), `npm run test:vue`
  (**44/44 files, 568/568 tests**), `npm run typecheck:vue` and
  `npm run build:vue` (all five SPAs) pass. Full Maven reactor test
  (`mvn -B -ntp -pl eblocker-icapserver,eblocker-certificate-validator -am
  test`, VirusTotal env unset): **2992 tests, 0 failures, 0 errors, 7
  skipped** (2911 in `eblocker-icapserver`, 81 in
  `eblocker-certificate-validator`; `BUILD SUCCESS`). CI helper checks
  (**8 Python + 8 report tests**), release-asset shell tests (**5/5**), APT
  multiarch publish (**5/5**) and APT sync (**10/10**) pass; `git diff
  --check` passes.
- **Local canonical 4.6.0 package build (not published):** 41 `.deb` files
  plus `SHA256SUMS` (4,684 B, SHA-256
  `f40d685bb86164ef1eecb80aebd57ed2cdd41378ad6a991aab0b10ac0981b45f`,
  `sha256sum -c` 41/41 OK) in
  `/var/lib/eblocker-vm/final-release-4.6.0/`, totaling **244,489,292 B**:
  four application packages built locally as `4.6.0.20261223165120`; fresh
  `eblocker-lists` `3.1.0~daily+20261223165157` (56 scriptlet files);
  `eblocker-coredns 0.9-7` built locally for amd64/arm64 (Go 1.27.5, CoreDNS
  1.15.0); `eblocker-network-tools 2.4.5` built locally in Debian 12
  containers for amd64/arm64; `eblocker-squid`/`eblocker-squid-common`
  `7.8-1+eblocker1` (amd64/arm64/all) taken unchanged from the verified
  `/var/lib/eblocker-vm/evidence/package-updates/squid/packages/` set; the 29
  Unbound/Tor/OpenSSH backports taken unchanged from the verified
  `/var/lib/eblocker-vm/evidence/package-updates/backports/packages/` set
  (manifest/SHA-256 verified). Validator passed on the actual 41-package
  directory; packaged content checks confirm 4.6.0 splash/message/link
  markers, no old 4.5.2/4.5.1 splash titles, `Implementation-Version: 4.6.0`,
  PR #492 classes, Go 1.27.5/x-net 0.65.0/x-crypto 0.62.0/quic-go 0.61.0 in
  the embedded binaries, CoreDNS 1.15.0, and the `squid.static` FTP deny.
  Evidence/logs: `/var/lib/eblocker-vm/evidence/4.6.0/final-prep/REPORT.md`.
  No push, tag, GitHub release, APT sync/publication, image build or
  Pi/VM106 change was performed; no secrets were processed.

## [4.5.2] - 2026-12-23

- **Personal Device Firewall status filter (feature commit `4a87a17b`,
  merged in `0181ed7d`):** the recorded-domain card can now filter by
  **All**, **Allowed**, **Partially blocked** and **Blocked**, using the same
  status derivation as the existing icons and legend. Facet counters are
  computed over all recorded domains; the status filter combines with the
  text search (AND), resets with Refresh/Reset, and shows a localized empty
  state when no domains match. Selection survives filter/search changes and
  a visible selection summary (`aria-live`) keeps bulk apply actions
  transparent even when selected rows are hidden; `applyChanges()` now acts
  on all selected recorded domains and the search input syncs external
  clears. Native radio/fieldset semantics, keyboard focus styling,
  localized labels/titles and mobile wrapping are covered by 12 new Vitest
  cases.
- **Persistent light/dark/system theme across all five Vue SPAs (feature
  commit `10ada35f`, merged in `3e89bac6`):** Settings and Dashboard provide
  a shared accessible `ThemeSwitcher` (Light, Dark, System; default System),
  and the chosen preference is persisted host-wide via the
  `eblocker-theme` cookie with a `localStorage` fallback and cross-port/focus
  synchronization. A CSP-compatible same-origin `/theme-init.js` applies
  `data-theme`, `data-theme-preference` and `color-scheme` before first paint
  in Setup, Advice, Controlbar, Dashboard and Settings; shared semantic
  tokens and per-SPA overrides cover cards, forms, tables, dialogs, charts,
  status colors, icons and scrollbars. A follow-up integration commit
  `d93ba19e` moves the new device-firewall filter and selection styles onto
  the shared surface/border/text/focus tokens so they remain legible in both
  themes. Covered by 23 new theme/theme-UI tests and browser evidence under
  `/var/lib/eblocker-vm/evidence/dark-mode/`.
- **GitHub first-party asset CORS fix in HTTPS Shield (fix commit
  `6bf28321`, merged in `c398b305`):** `HttpsShieldSupport` adds a narrow
  `FIRST_PARTY_ASSET_HOSTS` mapping (`github.com` including `*.github.com`
  subdomains to exact host `github.githubassets.com`) and
  `HttpsShieldRequestProcessor` allows a blocked third-party script only when
  it is an HTTPS `SCRIPT` request to that exact asset host with a valid HTTPS
  `Referer` and/or `Origin` from the allowed GitHub page domain; missing,
  mismatched, invalid or spoofed values fail closed. Other third-party
  scripts remain blocked, and STRICT cookie/fingerprint handling and the
  Twitch exception are unchanged. Focused `HttpsShieldRequestProcessorTest`/
  `HttpsShieldSupportTest` plus the full `HttpsShield*Test` suite
  (129 tests, 1 skipped live test) pass.
- **Version, release notes, splash and message center:** POMs (root, parent,
  baseconfig, certificate-validator, icapserver, ui), `eblocker-ui/package.json`
  and `package-lock.json`, the `eblocker-lists` dependency, current-version
  references in docs/scripts/CI fixtures and the CI release-assets test are
  bumped to `4.5.2`. DE/EN splash screen, release-notes link/menu label,
  controlbar message-center release and patch messages, and UI tests now
  target eBlockerOS `4.5.2` and describe the three features above. All 4.5.1
  release notes, CHANGELOG history and existing 4.5.1 feature texts remain
  preserved. External packages remain network-tools `2.4.5`, CoreDNS `0.9-7`,
  Squid/Squid-common `7.2-2`.
- **Combined verification:** on the merged tree with JDK 21, `npm ci`,
  `npm run test:vue` (**42/42 files, 555/555 tests**, including the 12 device
  filter and 23 theme tests) and `git diff --check` pass both before and after
  the version bump; `npm run typecheck:vue` and `npm run build:vue` (all five
  SPAs) pass. Full Maven reactor test
  (`mvn -B -ntp -pl eblocker-icapserver,eblocker-certificate-validator -am
  test`, VirusTotal live env unset): **2966 tests, 0 failures, 0 errors, 7
  skipped** (2885 in `eblocker-icapserver`, 468 classes; 81 in
  `eblocker-certificate-validator`, 18 classes); focused `HttpsShield*Test`
  after the version bump: **129 tests, 0 failures, 0 errors, 1 skipped**;
  CI helper checks pass (8 Python + 5 release-asset shell + 8 report tests).
- **Local pre-release package build (not published):** app/baseconfig/
  certificate-validator/icapserver/UI packages built as
  `4.5.2.20261223150925`; fresh `eblocker-lists` built as
  `3.1.0~daily+20261223151748`; the seven unchanged external `.deb` files
  (`eblocker-network-tools 2.4.5`, `eblocker-coredns 0.9-7`,
  `eblocker-squid`/`eblocker-squid-common 7.2-2`) are byte-identical to
  4.5.1. The canonical 12-package set in
  `/var/lib/eblocker-vm/final-release-4.5.2/` plus `SHA256SUMS` (1,283 B,
  SHA-256 `db797f4b375748b92b4f129c5d414f5573fcb32375109bd67482e595faef392b`,
  `sha256sum -c` 12/12 OK) totals 225,758,124 bytes; packaged UI/icapserver
  content checks confirm 4.5.2 splash/message/link markers, `theme-init.js`,
  GitHub markers and `Implementation-Version: 4.5.2`. Evidence/logs:
  `/var/lib/eblocker-vm/evidence/4.5.2/prep/REPORT.md`. No push, tag, GitHub
  release or APT publication was performed; no Pi or VM106 changes.

- **Final 4.5.2 release, packages and APT:** Release `v4.5.2` was published
  on GitHub (annotated tag object `9ffd94a154107c152362dd3e32c1e24af9c60c34`
  dereferencing to commit `3c3b23214cb3f09c322ad7d4e018f106ee1b6ae9`; `main`
  at `3c3b2321`; published latest on 2026-12-23T15:55:30Z, not
  draft/prerelease) by the artifact-free `Release packages` workflow via a
  temporary staging draft release and final cleanup. Run `51367523210`
  **attempt 3** (`Release packages`, tag `v4.5.2`) was
  `completed/success` through all 7 jobs including Publish and Cleanup;
  Verify run `51367523103` (`Build and verify` on `main` at `3c3b2321`) was
  `completed/success` (all steps incl. Go tests and icapserver package
  content check). Both runs created/used no Actions artifacts
  (`total_count=0`); staging draft/tag `staging-51367523210-3` is absent
  after cleanup. Attempt 1 failed in the lists build with a data-dependent
  `java.nio.BufferOverflowException` in
  `SingleFileFilter.initStorageFileFromStreamWriteDomains` (fixed 1024-byte
  buffer, transient upstream list data; no code change); attempt 2
  (`gh run rerun --failed`) rebuilt successfully but failed upload because
  GitHub reused the already-deleted attempt-1 staging output; full rerun
  attempt 3 succeeded end-to-end. The release has **13 assets** (12 `.deb` +
  `SHA256SUMS`, 1,283 bytes, SHA-256
  `1fc3029585f70219288f5be017ba6a6e077aade57101db72de05967c54aacbc3`;
  `sha256sum -c` 12/12 OK, 12 debs 225,777,236 bytes):
  app/UI/baseconfig/certificate-validator `4.5.2.20261223155000`,
  `eblocker-lists 3.1.0~daily+20261223155209` (GitHub normalized `~` to `.`
  in the hosted asset name, canonicalized in `final-release-4.5.2/`),
  `eblocker-network-tools 2.4.5` amd64/arm64, `eblocker-coredns 0.9-7`
  amd64/arm64 (rebuilt by the workflow at the same version, new hashes),
  `eblocker-squid 7.2-2` amd64/arm64 and `eblocker-squid-common 7.2-2` all
  (network-tools/squid/squid-common byte-identical to 4.5.1). Workflow
  package checks confirmed UI `eBlockerOS 4.5.2`/`releases/tag/v4.5.2`,
  `theme-init.js` and GitHub asset markers (0 old 4.5.1 titles), icapserver
  `Implementation-Version: 4.5.2` with `HttpsShieldSupport`/
  `HttpsShieldRequestProcessor`, TLS-forwarder/QUIC-proxy binaries/units and
  Squid template active `acl ipv4clients src ipv4`. The prep prebuild
  (`4.5.2.20261223150925` / lists `20261223151748`) is retained under
  `/var/lib/eblocker-vm/final-release-4.5.2-local-prebuild/`. Manual APT
  sync of `v4.5.2` (`EBLOCKER_GITHUB_RELEASE=v4.5.2`) ran
  2026-12-23T15:57:15Z–15:57:26Z: 13 assets matching GitHub,
  `binary-amd64`/`binary-arm64` with **9 packages each**, 12 pool `.deb`
  files byte-identical to `final-release-4.5.2`, old 4.5.1 app/lists packages
  replaced and absent from `/var/lib/eblocker-vm/debs` and the pool (the
  sync-regenerated `SOURCE_DIR/SHA256SUMS` has identical 12 hashes with
  different line order for squid-common/squid), `gpgv` verifies `InRelease`
  and `Release.gpg`/`Release` with key
  `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA and ZeroSSL HTTP 200
  `verify=0` with identical bytes to the local repository (`InRelease`
  SHA-256
  `61f337ac63a9996f0480ae56561f3291efa927f9644844c669b182256ca09612`,
  `Release`
  `323968cf953436010258f56b2799f00967270e30bd993d6c672c1eca0fa9f62e`,
  `Packages` amd64 `956397fe3002fda684f57113d0b2c7a93aedff3c66672ef51bb75bbda9eb455a`
  / arm64 `38e99492a2f65d19c9046398037bc9ee8c3da2f7e5df836cca27a7341e4314f2`);
  details in [docs/APT_SERVER.md](docs/APT_SERVER.md), evidence
  `/var/lib/eblocker-vm/evidence/4.5.2/apt-sync/REPORT.md`.
- **CI verify and local verification (4.5.2):** Verify run `51367523103`
  was green (all steps and post-steps including Go tests and icapserver
  package content check; reports in job summary/logs, no Actions artifacts).
  Prep/local verification recorded **2966** Java tests (2885
  `eblocker-icapserver` incl. 7 skipped + 81 `eblocker-certificate-validator`;
  0 failures/errors), focused `HttpsShield*Test` 129 tests/1 skipped, UI
  **555** tests in **42** files, typecheck and all five SPAs built, Go tests
  for TLS forwarder and QUIC proxy in package build, and CI helper tests
  8+5+8; evidence `/var/lib/eblocker-vm/evidence/4.5.2/prep/REPORT.md`.

- **Final 4.5.2 VM 106 and Pi 4 verification:** Proxmox VM 106
  (`10.0.17.90`) was updated via UI updater/APT from `4.5.1.20261223032248`
  with exactly 5 upgrades (four app packages `4.5.2.20261223155000` + lists
  `3.1.0~daily+20261223155209`), auto-reboot downtime **25.6 s**, explicit
  reboot **26.1 s**, 0 failed units, Squid ACL active with 0 warnings;
  overall **47/48 checks PASS, 1 FAIL**: status filter **19/19** browser
  checks, dark mode **14/14** (8 scenarios, min. contrast 4.71:1, 0 flash,
  cross-port persistence, system mode), GitHub-CORS protocol matrix
  **11/11** PASS, regressions pre+post (HTTPS Shield 4/4/89 requests, 4.4.1
  fixes 5/5/36 requests, ZIP 9/9, Twitch 4/4, QUIC 14/14, ICAP/TLS 8/8,
  filter 52/52 + C516 10/10, domain format 10/10, CoreDNS 3/3, port 853
  3/3, Secure DNS 8/8, hostname DoT/DoH 8/8, UI nav 42/42, E2E 20 pass/
  1 skip/0 fail, Backup v7, APT, API smoke 22/22), cleanup
  `OFF/false/OFF`, baseline 15 devices/17 users/8 profiles/19 blockers/
  14 filterlists/7 patterns. **The 1 FAIL is the real GitHub browser test:**
  42 top-level `githubassets` scripts load but **52 dynamic module chunks
  remain blocked with 52 CORS errors** (asset-host Referer vs GitHub Origin;
  `isFirstPartyAssetScriptRequest` rejects the asset Referer), so the browser
  requirement is not fully met; evidence
  `/var/lib/eblocker-vm/evidence/4.5.2/vm106-final/REPORT.md`. The Pi 4 was
  updated in place via APT with exactly 5 upgrades, rebooted with 0 failed
  units and 10 core services, and passed **86/86** checks: status filter and
  dark mode live (settings+dashboard, min. contrast 4.54:1, 0 errors, no
  flash), GitHub-CORS **partially** effective (42/42 initial scripts 200 with
  ACAO `*`, third-party/wrong Referer 307, but **49 dynamic `import()` chunks
  blocked with 49 CORS errors**), HTTPS Shield UI/API + VT key status
  `KEY_FILE`, CoreDNS 14/14, Secure DNS 8/8, port 853/ICAP 6/6, filter smoke
  16/16, Backup v7 9/9, APT 6/6, Squid IPv6 ACL active; baseline
  `STANDARD/true/STANDARD`, 12 devices/14 users/8 profiles/14 filterlists/
  19 blockers/7 patterns, S26 `sslEnabled=false`, Ugreen sole
  `sslEnabled=true`; kernel after reboot `6.18.70-v8+` (the boot partition
  already contained that kernel before the task; the 5 APT upgrades
  contained no kernel/firmware package, not rolled back); Squid boot
  transient `ssl_crt_validator helpers are crashing too rapidly` recovered
  automatically; evidence
  `/var/lib/eblocker-vm/evidence/4.5.2/rpi-final/REPORT.md`.

- **Final 4.5.2 VM and RPi images, verification and retention:** VM images
  `eblocker-vm-4.5.2.20261223155000-amd64.qcow2` 1,350,565,888 B SHA-256
  `7180f715f9967061d30e990a91806f07b3eed65823904d05fa8faafcf91ddd3b`;
  VDI `...vdi` 3,149,959,680 B
  `b1278138c1f15c0397d00e568cad90974737baa7c90c29a39cb8f1b166a9851d`;
  VMDK `...vmdk` 1,316,678,144 B
  `a7ee6456cc0c3ba1d41375a68b4877f74f8bbe25cad1f03eb54a232f084b9a6b`
  (9 GiB virtual, standalone, `qemu-img check` OK). Fresh-overlay verification
  **PASS** (firstboot 21/21 pre and 20/20 post, guest-state invariants
  160/160 pre and 161/161 post/final, **411** packages, 0 failed units, 0 OOM;
  services incl. `eblocker-quic-proxy`; Squid `acl ipv4clients src ipv4`
  active/0 `0.0.0.0/0` warnings; status filter API/UI PASS, dark mode all
  5 SPAs PASS, GitHub-CORS protocol PASS with VM106 browser open point above;
  HTTPS Shield live 18/18 (58 requests) incl. ZIP/Twitch/4.4.1/GitHub-CORS,
  QUIC/HTTP3 14/14, Backup v7 15/15, Secure DNS 8/8, ICAP OPTIONS 300/300,
  E2E 20 pass/1 skip/0 fail, real reboot/persistence, cleanup; build with
  temporary external `tools/vm/build-vm-image.sh` copy, patch in
  `/var/lib/eblocker-vm/evidence/4.5.2/vm-image-final/build/vm-build-script-4.5.2-temp.patch`,
  repo unchanged; 61 Missing-CA start attempts pre-SSL then clean start;
  evidence `/var/lib/eblocker-vm/evidence/4.5.2/vm-image-final/REPORT.md`).
  RPi image `eblocker-rpi-4.5.2.20261223155000-arm64.img.xz` 1,056,824,680 B
  (1,007.9 MiB compressed; raw 7,054,819,328 B / 6,728.0 MiB, raw SHA-256
  `4ea166996b263174e4dc1e59f035ef12e525e65b9c46a7c3fc133213252560b5`) SHA-256
  `0b2db212c26fc2a3cfee78670e23fce4cdf06b2a924d40751c200ec1b81ed982`;
  offline/chroot **312 OK, 0 FAIL** (all 4.5.1 checks version-adjusted plus
  4.5.2 UI/title/URL/highlights/status-filter/dark-mode/GitHub-CORS/
  theme-init/JAR-GitHub-CORS checks and kernel-fallback evidence; no hardware
  boot of the new file). **Open RPi kernel point:** final image built with
  `EBLOCKER_RPI_APT_UPGRADE=none` and keeps kernel
  `6.12.25+rpt-rpi-v8`/`-2712`; `dist-upgrade` is blocked by
  `/etc/resolv.conf` set to `127.0.0.1` before the final apt update (no-op)
  and, with a temporary DNS forwarder, EXDEV on the bind-mounted
  `/usr/bin/systemctl` during systemd upgrade; target `6.12.119` remains
  open for a follow-up release (209 pending base updates, 19 kernel/Raspi,
  0 eBlocker). The superseded 4.5.1 VM artifacts were removed and 4.2.0 VM
  images retained; RPi retention is 4.5.2 + 4.5.1 + 4.2.0, 4.5.0 removed
  (`rpi/SHA256SUMS` 3 lines). The context folder was updated to the 4.5.2 VM
  qcow2, retained 4.2.0 VM qcow2, 4.5.2 RPi image, retained 4.2.0 RPi image
  and a matching 4-line `SHA256SUMS` (`sha256sum -c` 4/4 OK); superseded
  4.5.1 context copies were removed (the RPi 4.5.1 image remains only under
  `/var/lib/eblocker-vm/images/rpi/`). Documentation/artifacts updated:
  `CHANGELOG.md`, `artifacts/README.md`, `artifacts/SHA256SUMS`,
  `docs/APT_SERVER.md`, `docs/VM_IMAGE.md`,
  `docs/VM_LATEST_BUILD_VERIFICATION.md`, `docs/MONOREPO.md`,
  `docs/RASPBERRY_PI_IMAGE.md`, `docs/GITHUB_ACTIONS.md`.

## [4.5.1] - 2026-12-23

- **VirusTotal API key configurable in the eBlocker admin UI (feature commit
  `f0f3980c`):** HTTPS Shield > Download Protection now lets administrators
  store and remove a VirusTotal API v3 key without editing configuration files
  or restarting `icapd`.
  - **API and validation:** admin-console endpoints
    `GET`/`PUT`/`DELETE /api/adminconsole/https-shield/virustotal-key`; `PUT`
    accepts a JSON object `{"apiKey":"..."}`, trims input, requires 16–128
    characters from letters, digits, `.`, `_` and `-`, and rejects invalid
    input with helpful HTTP 400 responses that never echo the submitted value.
    All responses return only `{"configured": <boolean>, "source": <enum>}`
    (`UI`, `SYSTEM_PROPERTY`, `ENVIRONMENT`, `KEY_FILE`, `NONE`); the key and
    key fragments are never returned by the API.
  - **Storage and precedence:** the validated key is stored in the Redis
    `DataSource` under `https_shield_virustotal_api_key` and survives reboots.
    The resolver orders **UI > system property
    (`eblocker.httpsShield.virustotal.apiKey`) > environment variable
    (`EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_API_KEY`) > key file**
    (`eblocker.httpsShield.virustotal.keyFile` /
    `EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_KEY_FILE`, default
    `/opt/eblocker-icap/keys/virustotal.key`); deleting the UI key falls back
    to the existing chain. The resolver/result `toString()` never contains the
    key.
  - **Dynamic reload and scanner:** `FeatureServicePublisher` publishes the
    existing `FeatureService` reload on save/delete, `FeatureServiceSubscriber`
    refreshes the cached value, and `HttpsShieldVirusTotalScanner` reads the
    effective key dynamically via `HttpsShieldDownloadProtectionResponseProcessor`
    with no restart. SHA-256-only lookups, no file uploads, fail-open
    `UNAVAILABLE` behaviour, the 4/min rate budget and the in-memory LRU cache
    remain unchanged; the cache is cleared when the effective key changes. The
    key is never logged.
  - **Backup/restore:** `BlockersBackup` carries the UI key encrypted via the
    existing v7 `CryptoService`/`@JsonEncrypt` convention. Export omits the key
    instead of writing plaintext when no `CryptoService` is available; restore
    without a decryption password/`includeKeys` skips it with the new
    `NO_PASSWORD_VIRUSTOTAL_API_KEY_NOT_IMPORTED` warning.
  - **UI and i18n:** `HttpsShieldPage` adds an unpopulated password field
    (`autocomplete="new-password"`, accessible label/help/error/status), shows
    configured state and source with load/retry, and provides save/remove
    feedback with a remove confirmation. The key is never shown after saving
    or reloading. EN/DE texts are complete (locale key parity preserved).
  - **Splash/Release-Notes/Message-Center:** DE/EN splash title, intro,
    highlights and release-notes link now target eBlockerOS 4.5.1 and GitHub
    release `v4.5.1`; the new VirusTotal key highlight is shown alongside the
    retained 4.5.0 QUIC/HTTP3-MITM and the updated IPv6/MAC Squid `macssl`
    highlight describing the 4.5.1 IPv6 HTTPS filtering fix. Message-Center
    release-notes content (including the patch-release path used for
    4.5.0 → 4.5.1 upgrades) and both release-notes URLs are updated to 4.5.1.
    UI tests/fixtures were updated, including a new patch-message rendering
    test and assertions for the IPv6 ACL fix; no tests were removed or
    weakened.
- **Windows-PC IPv6 HTTPS filtering on the Squid MAC-bump port 3132 fixed
  (fix commit `6ec212ef`, cherry-picked as `2a88a6b2`):** IPv6
  temporary-address traffic from SSL-enabled devices is MAC-redirected to
  Squid port 3132 (`name=macssl`), but the template contained
  `acl ipv4clients src 0.0.0.0/0`. Squid interprets the legacy form
  `0.0.0.0/0` as `all` including IPv6 (journal warning: `'0.0.0.0/0' needs to
  be replaced by the term 'all'`), so `ssl_bump splice macsslport
  ipv4clients` spliced every IPv6 connection on 3132 uninspected instead of
  bumping it. HTTPS content/media/download filtering was therefore bypassed
  for Windows PCs with IPv6 enabled, while IPv4 on port 3130 worked. The fix
  changes the ACL to `acl ipv4clients src ipv4`: only direct IPv4 connections
  on 3132 are spliced; IPv6 clients reach the default `ssl_bump bump` and are
  filtered through ICAP/HTTPS Shield. New regression test
  `SquidStaticConfigTest.macSslPortSplicesOnlyIpv4Clients` requires
  `src ipv4`, forbids `0.0.0.0/0` and checks the
  `ssl_bump splice macsslport ipv4clients` rule. Live evidence (Pi read-only
  diagnosis and VM106 before/after reproduction: raw origin/splice before,
  eBlocker certificate + ICAP/bump after) is in
  `/var/lib/eblocker-vm/evidence/windows-youtube/REPORT.md`. Architecture/port
  and data-flow notes in `docs/ARCHITECTURE.md`, `docs/DATA_FLOW.md` and
  `eblocker-icapserver/readme.md` were updated. **Limits/notes:** direct IPv4
  connections on 3132 remain intentionally spliced; unrelated
  certificate-validator CRL retrieval failures and DoH endpoints are separate
  issues documented in the evidence report.
- **Version, docs and release preparation (commits `ae2a5456`, `54c0cefc`,
  `545885e0` and this verification commit):** POMs (root/parent/baseconfig/certificate-validator/
  icapserver/ui), `eblocker-ui/package.json` + `package-lock.json`,
  `subprojects/eblocker-lists` dependency `eblocker-icapserver:4.5.1`, current
  version references in docs/scripts/CI/release examples, and
  `tests/ci/test-release-assets.sh` are updated to 4.5.1. External versions
  network-tools `2.4.5`, CoreDNS `0.9-7` and Squid `7.2-2` are unchanged.
  Historical 4.5.0/4.4.1/4.4.0/4.3.x release records, image/package hashes,
  `artifacts/` and all `[4.5.0]`/older CHANGELOG sections are preserved.
  `docs/DATA_FLOW.md`, `docs/ARCHITECTURE.md` and `eblocker-icapserver/readme.md`
  document the admin-UI key storage, precedence, dynamic reload, API
  status-only contract, encrypted backup behaviour and the IPv6 MAC-SSL-port
  bump/filter path. No push, tag, GitHub release or publication was performed
  for this preparation.
- **Local verification (4.5.1):** on branch `release/4.5.1`
  (`mvn -B -ntp -pl eblocker-icapserver,eblocker-certificate-validator -am
  test`, VirusTotal env vars unset): **2960 Java tests, 0 failures, 0 errors,
  7 skipped** — 2879 tests in `eblocker-icapserver` (468 classes; 7 pre-existing
  skipped incl. the opt-in live VirusTotal test, no live API calls) and 81 tests
  in `eblocker-certificate-validator` (18 classes); focused
  `SquidStaticConfigTest`: 3/3 passed incl.
  `macSslPortSplicesOnlyIpv4Clients`; `npm run test:vue`: **39 files, 520 tests
  passed**; `npm run typecheck:vue` exit 0; `npm run build:vue:settings` exit 0;
  CI helper tests: `python3 -m unittest discover -s tests/ci -v` 8 tests OK,
  `bash tests/ci/test-release-assets.sh` 5/5 passed, `python3
  tests/ci/test_summarize_test_reports.py` 8 tests OK; `git diff --check`
  clean. Local pre-release package build from commit `545885e0` (not
  published): `workflows/eblocker/build-eblocker-packages.sh` exit 0 (Go tests
  for `eblocker-tls-forwarder` and `eblocker-quic-proxy` passed) produced
  `eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver` and `eblocker-ui` **`4.5.1.20261223031703`**;
  `workflows/lists/build-eblocker-lists-deb.sh` produced `eblocker-lists
  3.1.0~daily+20261223031728`; unchanged external packages (`network-tools
  2.4.5`, `coredns 0.9-7`, `squid`/`squid-common 7.2-2`) were verified from
  the 4.5.0 release (source diff empty and `SHA256SUMS` OK) and added; the
  12-package set (225,686,868 bytes) plus `SHA256SUMS` passed `sha256sum -c`
  (12/12 OK) and package content checks (UI 4.5.1 texts/link and IPv6 HTTPS
  filtering highlight, no old 4.5.0 splash/link; icapserver
  `Implementation-Version: 4.5.1`, new resolver/scanner classes, and
  packaged `squid.ssl.template` with active ACL `acl ipv4clients src ipv4`,
  no active `0.0.0.0/0` ACL rule).
- **Final 4.5.1 release, packages and APT:** Release `v4.5.1` was published
  on GitHub (annotated tag object `adb971c9f0cb56834ef8ac792d9c55f9bc2c5518`
  dereferencing to commit `913b6ddea00c937d27e84cbf295a32079e0ae5a7`; `main`
  at `913b6dde`; published latest on 2026-12-23T03:38:51Z, not
  draft/prerelease) by the artifact-free `Release packages` workflow via a
  temporary staging draft release and final cleanup. Run `51236568317`
  (`Release packages`, tag `v4.5.1`) was `completed/success` through all
  7 jobs including Publish and Cleanup; Verify run `51236565812`
  (`Build and verify` on `main` at `913b6dde`) was `completed/success`
  (all steps incl. Go tests and icapserver package content check). Both
  runs used/created no Actions artifacts (`total_count=0`); the staging
  draft/tag `staging-51236568317-1` is absent after cleanup (the cleanup
  step log contains the same expected already-deleted-draft retry warning
  with `PUBLISH_RESULT=success`; no manual cleanup needed). The release
  has **13 assets** (12 `.deb` + `SHA256SUMS`, 1,283 bytes, SHA-256
  `ea82ba0b38cddbaa4b4698d3c54545cc5ec0e3c2a754c4c16973bd8a435fdbd4`;
  `sha256sum -c` 12/12 OK): app/UI/baseconfig/certificate-validator
  `4.5.1.20261223032248`, `eblocker-lists
  3.1.0~daily+20261223032737` (GitHub normalized `~` to `.` in the hosted
  asset name, canonicalized in `final-release-4.5.1/`),
  `eblocker-network-tools 2.4.5` amd64/arm64, `eblocker-coredns 0.9-7`
  amd64/arm64 (rebuilt by the workflow at the same version, new hashes),
  `eblocker-squid 7.2-2` amd64/arm64 and `eblocker-squid-common 7.2-2`
  all (`network-tools`, `squid` and `squid-common` are byte-identical to
  4.5.0). Package content spot checks confirmed the packaged
  `squid.ssl.template` (2,431 bytes, SHA-256
  `636ce4bd527d58b7ce30824faf89253b976cafba85c2d81d98fd8e7dc747d860`)
  with active line `acl ipv4clients src ipv4` (1 active occurrence, 0
  active `acl ipv4clients src 0.0.0.0/0` rules) and
  `ssl_bump splice macsslport ipv4clients`, the icapserver JAR
  (`2,864,659` bytes, SHA-256
  `93790adb6af60849971c1309b9b5ddccb2ed5a479c3e3c9c78ec63de40603ef3`,
  `Implementation-Version: 4.5.1`, `HttpsShieldVirusTotalKeyResolver`/
  `HttpsShieldVirusTotalScanner`), TLS-forwarder/QUIC-proxy binaries and
  units, UI 4.5.1 splash/release/VT-key/IPv6-fix markers (0 old 4.5.0/
  4.4.1 markers) and fresh lists sources. Manual APT sync of `v4.5.1`
  (`EBLOCKER_GITHUB_RELEASE=v4.5.1`) ran 2026-12-23T03:39:48Z–03:39:57Z:
  state 13 assets matching GitHub, `binary-amd64`/`binary-arm64` with
  **9 packages each**, 12 pool `.deb` files byte-identical to
  `final-release-4.5.1`, old 4.5.0 app/lists packages replaced and absent
  from `/var/lib/eblocker-vm/debs` and the pool (regenerated `SHA256SUMS`
  has identical 12 hashes with different line order for
  squid-common/squid), `gpgv` verifies `InRelease` and
  `Release.gpg`/`Release` with key
  `28196AD226A85F18512B06D26C9CD2931A932182` (key ID
  `6C9CD2931A932182`; `InRelease` date `Wed, 23 Dec 2026 03:39:56
  +0000`), both LAN-CA (`https://10.0.17.138/eblocker`) and ZeroSSL
  (`https://apt-eblocker.clawsucht.eu/eblocker`, fetched with SNI/Host
  against local edge `10.0.17.138`) return HTTP 200 / `verify=0` with
  identical bytes to the local repository (`InRelease` SHA-256
  `74797a6cd486be1b5b92061a4651094536c5b6a587df7c6a1d1b90e6921a54e9`,
  `Release` `f8b5c717a20ba7c76703bd5213f24c87121c3c08bc24bcb7d5e5adbe7e9f857b`,
  `Packages` amd64 `25b6f4024facbdb98c7f7f69a372d556b6f9d0b2a6382f4f8ff76619da656485`
  / arm64 `85ed5948c0caa73248aaa75d7024b4833f7b1e8f3453bc1a29facf7a4b97df25`,
  public keyring
  `69eb9810f994928662f01e0742385b40b53228c102f59c93ed4e585749d1fcaa`);
  details in `docs/APT_SERVER.md`, evidence
  `/var/lib/eblocker-vm/evidence/4.5.1/apt-sync/REPORT.md`.
- **Final 4.5.1 VM 106 and Pi 4 verification:** Proxmox VM 106 (`10.0.17.90`)
  was updated via UI updater/APT from `4.5.0.20261222192856` with exactly
  5 upgrades (four app packages `4.5.1.20261223032248` + lists
  `3.1.0~daily+20261223032737`; network-tools 2.4.5, CoreDNS 0.9-7 and
  Squid/-common 7.2-2 unchanged), auto-reboot 25.4 s downtime, explicit
  reboot 25.6 s, 0 failed units and passed **55/55** checks (0 FAIL):
  ZIP scan **9/9**, QUIC/HTTP3-MITM **14/14** (11 requests),
  Twitch **4/4**, HTTPS Shield **4/4** (89 requests), 4.4.1 fixes **5/5**
  (36 requests), VirusTotal key UI/backend/fallback live PASS (UI
  save/delete, backend 8/8, fallback 2/2; synthetic key only, never in
  evidence; no `icapd` restart during the final key cycle), Squid ACL fix
  active with 0 ACL warnings after the explicit reboot, CoreDNS/port 853/
  Secure DNS/hostname/ICAP/TLS-forwarder regressions, filter smoke
  **52/52**, domain format **10/10**, Backup v7, APT, UI/E2E
  **20 pass / 1 skip / 0 fail**, navigation **42/42**; final cleanup
  OFF/false/OFF, baseline 15 devices/17 users/8 profiles/19 blockers/
  14 filterlists/7 patterns (evidence
  `/var/lib/eblocker-vm/evidence/4.5.1/vm106-final/REPORT.md`). The Pi 4
  was updated in place via APT with exactly 5 upgrades (4 app + lists),
  rebooted with 0 failed units and 10 core services active; it passed
  **101/101** checks (Squid ACL fix active in `/etc/squid/squid.conf` and
  template, 0 old warnings after last reload, Ugreen-PC IPv6 traffic on
  3132 observed with rising counters; VirusTotal key UI lifecycle
  **26/26 PASS** `KEY_FILE → UI → KEY_FILE`, no `icapd` restart, no key
  leak, real key file unchanged `0600 icapd:icapd` 64 B; 4.5.1 Splash/
  Message-Center, HTTPS Shield UI/API, CoreDNS **14/14**, E2E
  **20 pass / 1 skip / 0 fail**, Backup v7, APT; final cleanup and
  baseline 12 devices/14 users/8 profiles/14 filterlists/19 blockers/
  7 patterns, `STANDARD/true/STANDARD`, S26 `sslEnabled=false`, Ugreen
  sole `sslEnabled=true`; evidence
  `/var/lib/eblocker-vm/evidence/4.5.1/rpi-final/REPORT.md`).
- **Final 4.5.1 VM and RPi images, verification and retention:** VM images
  `eblocker-vm-4.5.1.20261223032248-amd64.qcow2` 1,279,127,552 B SHA-256
  `d48d4a39d9f0bdfe9c655447ebe52c3facd48b6b042922f945e9c49c87a633a7`;
  VDI `eblocker-vm-4.5.1.20261223032248-amd64.vdi` 2,967,507,456 B
  `3541390a5ca83b26767b187a9e61afd659099e729a13d4d14e500df272ddfa6b`;
  VMDK `eblocker-vm-4.5.1.20261223032248-amd64.vmdk` 1,245,116,928 B
  `0493aaa230c3d36d641a2e5b49e2b02475710af0d846a79369020d913c0ace82`
  (9 GiB virtual, standalone, `qemu-img check` OK). Fresh-overlay
  verification **PASS** (firstboot 21/21 pre-reboot and 20/20 post-reboot,
  guest-state invariants 123/123 pre/pre-reboot and 127/127 post/final,
  0 failed units, 0 OOM; services incl. `eblocker-quic-proxy`; Squid
  `acl ipv4clients src ipv4` active/no `0.0.0.0/0` warning; QUIC/HTTP3-MITM
  14/14, ZIP 9/9, Twitch 4/4, HTTPS Shield 4/4 and 4.4.1 fixes 5/5,
  VirusTotal key API 12/12 and UI PASS/persisted across reboot then
  removed, Secure DNS 7/7, TLS-forwarder 15/15, CoreDNS 6/6, port 853 5/5,
  Backup v7 13/13, filter smoke 15/15, ICAP OPTIONS 300/300, E2E 20 pass/
  1 skip/0 fail, real reboot/persistence, final cleanup and unchanged base
  image; the image build used a temporary external copy of
  `tools/vm/build-vm-image.sh` due to known build-harness races, patch
  `/var/lib/eblocker-vm/evidence/4.5.1/vm-image-final/build/vm-build-script-4.5.1-temp.patch`,
  repo unchanged; evidence
  `/var/lib/eblocker-vm/evidence/4.5.1/vm-image-final/REPORT.md`). RPi
  image `eblocker-rpi-4.5.1.20261223032248-arm64.img.xz` 1,059,094,816 B
  (1,010.0 MiB compressed; 7,054,819,328 B / 6,728.0 MiB raw, raw SHA-256
  `e0274db0aaeec293c2996f9e548f649482ea6a1e6f2d887265ead160d15c8aca`)
  SHA-256
  `c887f601a2d1b8f79a26dce2beadfa7b1eafcf0fe5474e6cccf4e22e5e9ed6e3`;
  offline/chroot **258/258 OK, 0 failures** (237 prior checks + 21 new
  4.5.1 checks incl. VT key UI/jar/route, Squid `ipv4clients src ipv4`,
  template hash, UI 4.5.1, no 64-hex secrets in jar; no hardware boot of
  the new image file; evidence
  `/var/lib/eblocker-vm/evidence/4.5.1/rpi-image-final/REPORT.md`). The
  superseded 4.5.0 VM artifacts were removed and 4.2.0 VM images
  retained; RPi 4.5.0 and 4.2.0 retained, 4.4.1 removed
  (`rpi/SHA256SUMS` 2 lines: 4.5.1 + 4.5.0). The context folder was
  updated to the 4.5.1 VM qcow2, retained 4.2.0 VM qcow2, 4.5.1 RPi image,
  retained 4.2.0 RPi image and a matching 4-line `SHA256SUMS`
  (`sha256sum -c` 4/4 OK); superseded 4.5.0 context copies were removed
  (the 4.5.0 RPi image remains only under
  `/var/lib/eblocker-vm/images/rpi/`). Documentation/artifacts updated:
  `CHANGELOG.md`, `artifacts/README.md`, `artifacts/SHA256SUMS`,
  `docs/APT_SERVER.md`, `docs/VM_IMAGE.md`,
  `docs/VM_LATEST_BUILD_VERIFICATION.md`, `docs/MONOREPO.md`,
  `docs/RASPBERRY_PI_IMAGE.md`, `docs/GITHUB_ACTIONS.md`.
- **CI verify and known limits/notes (4.5.1):** Verify run `51236565812`
  (`Build and verify` on `main` at `913b6dde`) was green (all steps and
  post-steps including Go tests and icapserver package content check;
  reports in job summary/logs, no Actions artifacts). Local verification
  recorded above: 2960 Java tests (2879 `eblocker-icapserver` incl. 7
  skipped pre-existing tests + 81 `eblocker-certificate-validator`,
  0 failures/errors), `SquidStaticConfigTest` 3/3, UI 520 tests in 39
  files, typecheck/settings build and CI helper 8+5+8. Known
  limits/notes: the Squid IPv6 ACL fix is persistent in template/config,
  but after the in-place 4.5.0 → 4.5.1 update Squid starts once with the
  old generated `squid.conf` (`0.0.0.0/0` ACL, 28 journal lines on VM106)
  until `icapserver` regenerates and reloads it (~12 s; 0 warnings after
  reload and after the explicit reboot; postinst/start-order hardening is
  a possible follow-up). IPv6 live scope on VM106 was a MAC-DNAT/3132
  probe with eBlocker-CA bump certificate (dummy origin answered 503;
  full before/after reproduction in
  `/var/lib/eblocker-vm/evidence/windows-youtube/REPORT.md`); on the Pi
  Ugreen-PC IPv6 connections to 3132 and rising counters were observed
  read-only (`access_log none`, so no explicit Bump log line) and the
  real Windows-PC IPv6 live test remains pending with the user, no
  packet captures. VirusTotal on VM106 used only a synthetic key
  (never in evidence; HTTP 401 `WrongCredentialsError`, fail-open
  `UNAVAILABLE`, clean download stays HTTP 200); on the Pi the existing
  real key file remained unchanged (`0600 icapd:icapd`, 64 B) and the UI
  key lifecycle restored `KEY_FILE`, but no clean-download live test was
  run on the Pi; no real API key/malware test in the VM image, no upload,
  no real Twitch app/Windows PC/public accounts tested. OpenPhish daily
  list drift required updating the M1 fixture to
  `tara-facebook.blogspot.com` (block + phishing label assertion
  unchanged); AutoTrust baseline retained the pre-existing `origin.test`
  entries (11/28); Squid boot race `ssl_crt_validator helpers are
  crashing too rapidly` (15 lines on VM106 per boot) recovered
  automatically with 0 failed units; Ugreen device name is currently
  `DESKTOP-79FDB99` (DHCP), S26 was externally briefly `sslEnabled=true`
  and reset to baseline `false`; the new RPi image file was not booted
  on hardware. Pre-existing unrelated certificate-validator CRL retrieval
  failures, DoH endpoints and direct IPv4 splice on 3132 remain
  separate/documented limits; earlier 4.5.0 limits (QUIC SNI-only, ZIP
  scope, etc.) remain in effect. The VM image build used a temporary
  external copy of `tools/vm/build-vm-image.sh` (patch in
  `/var/lib/eblocker-vm/evidence/4.5.1/vm-image-final/build/vm-build-script-4.5.1-temp.patch`,
  repo unchanged; follow-ups in `docs/VM_IMAGE.md`).

## [4.5.0] - 2026-12-22

- **QUIC/HTTP3-MITM proxy for UDP/443 (commits `b7e6ecc8`, `1fba05fe`,
  merged in `a8bac85d`):** HTTP/3 traffic from SSL-enabled devices previously
  bypassed TLS bumping (4.4.1 rejected UDP/443, so browsers/Apps fell back to
  TCP/443 only if they honored the reject). The new Go daemon
  `eblocker-quic-proxy` (`eblocker-quic-proxy/`, HTTP/3 server on UDP `:3140`,
  dual-stack, `quic.proxy.port=3140`) terminates QUIC with dynamic leaf
  certificates issued from the eBlocker CA (SNI-bound, short-lived, cached,
  validated CA/key pair and atomic reload), sends REQMOD (and optional
  `-resmod=true` RESPMOD) to ICAP `127.0.0.1:1344` with `X-Client-IP`, and
  falls back to the TLS upstream only when ICAP returns 204; ICAP errors fail
  closed with `502`. IPv4/IPv6 firewall NAT redirects UDP/443 of SSL-enabled
  devices to local port `3140` instead of the previous FORWARD reject;
  disabled devices, local/private traffic, parental-control and Tor priorities
  remain intact, and non-SSL devices are unchanged. Packaging adds the
  dispatcher, static `amd64`/`arm64` binaries, hardened
  `eblocker-quic-proxy.service` (after `icapserver`, `GOMEMLIMIT=128MiB`,
  memory caps), postinst/prerm/postrm lifecycle, diagnostics/factory-reset,
  Maven/CI/build integration and VM/RPi image verification. **Limits/Risks:**
  HTTP/3 only via SNI (connections without SNI are rejected); ECH is rejected
  (no inner SNI inspection); no WebTransport (QUIC datagrams disabled), no
  WebSocket/CONNECT/Upgrade over HTTP/3 (405/400) and no 0-RTT
  (`Allow0RTT=false`); ICAP 204 fallback is intentionally unfiltered (streaming,
  large bodies, disabled processors, excluded/local targets); request bodies
  are capped by `-max-icap-body` (default 16 MiB, larger uploads get 413);
  ICAP session/device mapping remains IP-based and the first request of a
  brand-new IPv6 temporary address can still race NDP learning; live
  verification used local test servers/clients, not real public QUIC sites.
- **MAC-based IPv6 firewall rules and Squid `macssl` port 3132 (commits
  `fd18cf17`, `1407052f`):** modern Windows/Android clients use rotating IPv6
  privacy/temporary addresses that eBlocker only learns after NDP; until then
  no per-IP IPv6 rule matched and TCP/UDP 443 traffic was forwarded unfiltered
  (Windows PC YouTube/HTTPS bypass). The IPv6 firewall now installs MAC-based
  rules before per-IP rules for enabled/SSL-enabled LAN devices (IPv4 rules
  unchanged; disabled MACs and Tor/parental-control priorities remain in
  place), redirecting TCP/443 and UDP/443 for untracked temporary addresses.
  Squid's `squid.ssl.template` gains a dedicated `https_port 3132 name=macssl`
  with matching ACLs/splices, `proxyHTTPSMacPort=3132` and an INPUT-3132
  protection rule so MAC-redirected IPv6 HTTPS is bumped on the dedicated
  port while IPv4/IP fallback stays on `3130`. **Limits/Risks:** ICAP
  session/device mapping stays IP-based, so the very first request from a new
  IPv6 temporary address before eBlocker learns it can still race/fail open
  (ICAP-session-IP race); the MAC rules protect the firewall path only.
  VM106 has link-local IPv6 only, so IPv6 MAC rules were verified via live
  `ip6tables`/unit tests/fixtures rather than an end-to-end IPv6 internet
  test.
- **Recursive ZIP archive inspection in HTTPS download protection (commit
  `a41e6f35`):** the existing raw EICAR scan missed deflated and nested ZIP
  entries (and stored ZIP fixtures could slip through depending on the
  transport path). The new `HttpsShieldZipScanner` inspects ZIP archives
  in-memory (`java.util.zip.ZipInputStream`, no disk extraction/Zip-Slip) by
  magic/Content-Type/`.zip` filename, recursively up to 3 archive levels,
  and checks EICAR, PE/ELF/Mach-O magic, PowerShell encoded commands, optional
  ClamAV (raw scan plus up to 32 entry scans), double/hidden extensions in
  STANDARD/STRICT and simple dangerous extensions only in STRICT. Resource
  limits: 512 entries per archive, 8 MiB per entry and total decompressed
  budget (`maxScanBytes`), 100:1 compression ratio with a 64 KiB floor, and
  EOCD truncation checks. Encrypted/corrupt/limit-exceeded archives fail open
  in STANDARD and are blocked (`encrypted archive` / `corrupt or unsupported
  archive` / `archive scan limit exceeded`) in STRICT; OOXML/ODF/EPUB and
  rendered HTML pages are deliberately not treated as ZIP archives.
  **Limits/Risks:** only ZIP is inspected recursively (RAR/7z/TAR/GZIP keep
  raw/name/ClamAV checks); responses over the 8 MiB scan limit are not
  archive-scanned; STANDARD's fail-open policy can hide malware in
  corrupt/encrypted/oversized archives; only the first 32 archive entries are
  additionally scanned by ClamAV; malformed archives are rejected in STRICT
  by design.
- **Optional VirusTotal hash lookup (commit `bb852b7d`):** download protection
  can additionally query VirusTotal API v3
  (`GET https://www.virustotal.com/api/v3/files/{sha256}`) for buffered,
  non-HTML download candidates after local checks did not already block.
  Only the SHA-256 hash is sent; files are **never uploaded**. The feature is
  opt-in: without an API key (property
  `eblocker.httpsShield.virustotal.apiKey`, environment
  `EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_API_KEY`, or key file
  `eblocker.httpsShield.virustotal.keyFile` /
  `EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_KEY_FILE`, default
  `/opt/eblocker-icap/keys/virustotal.key`, recommended mode `0600`) no
  request is made; the key is never logged. Defaults: timeout 4000 ms
  (capped 30 s), request budget 4/minute (sliding window), in-memory LRU
  cache of 512 entries (`CLEAN`/`INFECTED` 1 h, unknown/404 5 min); any
  auth/quota/HTTP/timeout/network/parse error fails open as `UNAVAILABLE`;
  only `malicious > 0` blocks with reason `VirusTotal`. Rendered HTML,
  OFF/excluded transactions, oversized responses and locally blocked
  downloads are never sent; UI DE/EN and docs/configuration reference are
  updated. **Limits/Risks:** no API key is provisioned on devices/images by
  this release; unknown hashes remain `UNAVAILABLE` (no upload by design);
  `suspicious` counts do not block; cache/rate budget are per-process and
  not persisted; when enabled VirusTotal sees eBlocker's IP, request timing
  and the downloaded content hash; the live API test is opt-in and skipped in
  normal unit runs (no real API calls without a key).
- **Twitch stream crash fix for native clients (commit `9717bce8`):** native
  Twitch IVS clients (Android `libplayercore.so` via OkHttp) crashed with an
  NPE when eBlocker answered a blocked request (for example
  `player.stats.live-video.net`) with `307 Location: about:blank`; the
  redirect parser cannot handle the non-HTTP `about:blank` URL. In
  `AbstractTransaction.block()`, browser requests with `Sec-Fetch-Dest` or
  `X-Requested-With: XMLHttpRequest` keep the previous responses (307
  `about:blank` for subresources/fetch/HEAD, empty frame/CSS/1-pixel-SVG
  responses), while requests without fetch metadata now receive the previous
  harmless `200 OK` 1-pixel-SVG dummy response instead of 307. The blocked
  request stays blocked; filter decisions, HTTPS Shield, media adblock and
  certificate handling are unchanged. **Limits/Risks:** native/legacy clients
  that artificially send `Sec-Fetch-Dest` or `X-Requested-With` still receive
  the 307 path; the analytics request remains blocked (dummy response);
  live Twitch app verification on a device after deployment remains a
  follow-up, and the separate Twitch HLS stitched-ad rewriter behavior is
  unchanged (not the crash cause).
- **Configuration, version and build fixes:** `quic.proxy.port=3140` and
  `proxyHTTPSMacPort=3132` bring the generated configuration reference to
  **423 keys** (`docs/configuration-reference.md`, `eblocker-icapserver` and
  docs updated). Project/POM/UI/lists metadata is bumped to `4.5.0`
  (external versions network-tools `2.4.5`, CoreDNS `0.9-7`, Squid `7.2-2`
  unchanged). `tools/vm/build-vm-image.sh` no longer hard-codes the stale
  `^4.4.0` version guard: it derives the accepted
  `^<project-version>.[0-9]{14}$` pattern from `eblocker-parent/pom.xml`
  (currently `^4.5.0.[0-9]{14}$`) and reports the expected pattern on
  mismatch; `tools/rpi/build-rpi-image.sh` already used the generic
  `^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]{14}$` pattern. Historical 4.4.1/4.4.0/4.3.x
  release records and artifacts are preserved.
- **Pre-release/local verification (4.5.0):** pre-release combined candidate
  live verification on VM106: **20/20 PASS** (QUIC/HTTP3-MITM 14/14 including
  filter block, media adblock, dynamic CA leaf and `X-Client-IP`; ZIP live
  9/9; clean restore to 4.4.1). Local release-build verification:
  `make -C eblocker-quic-proxy test && make all` green (47 test functions /
  100 test events, static amd64/arm64 binaries);
  `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 mvn -B -ntp clean
  verify` green with **2940 Java tests** (2859 `eblocker-icapserver` + 81
  `eblocker-certificate-validator`; 0 failures, 0 errors, 7 skipped including
  the opt-in live VirusTotal test; no live VirusTotal calls without key);
  `npm run test:vue` green (39 files, **513 tests**) and
  `npm run typecheck:vue` clean; `make -C subprojects/eblocker-network-tools
  test` green (12/12); CI helper tests green (`python3 -m unittest discover
  -s tests/ci` 8 tests, `bash tests/ci/test-release-assets.sh` 5 tests);
  `python3 tests/ci/test_summarize_test_reports.py` green; `git diff --check`
  clean.
- **Final 4.5.0 release, packages and APT:** Release `v4.5.0` was published
  on GitHub (annotated tag `v4.5.0` on commit
  `4ada91457a7b2a6b026cb571a531d82cf6c50ceb`; `main` at `4ada9145`; published
  latest on 2026-12-22T19:43:43Z, not draft/prerelease) by the artifact-free
  `Release packages` workflow via a temporary staging draft release and
  final cleanup. Run `51148696374` was `completed/success` through all jobs
  including Publish and Cleanup; Verify run `51148694216` was
  `completed/success`; both runs used/created no Actions artifacts
  (`total_count=0`), and the staging draft/tag `staging-51148696374-1` is
  absent after cleanup. The release has **13 assets** (12 `.deb` +
  `SHA256SUMS`, 1,283 bytes, SHA-256
  `8995355603e1c4fcc4c4448df7e5319ad6f5c13ca8787f6307542cc55fafc4c5`;
  `sha256sum -c` 12/12 OK): app/UI/baseconfig/certificate-validator
  `4.5.0.20261222192856`, `eblocker-lists
  3.1.0~daily+20261222193309` (GitHub normalized `~` to `.` in the hosted
  asset name, canonicalized in `final-release-4.5.0/`),
  `eblocker-network-tools 2.4.5` amd64/arm64, `eblocker-coredns 0.9-7`
  amd64/arm64 (rebuilt by the workflow at the same version, new hashes;
  `network-tools`, `squid` and `squid-common` are byte-identical to 4.4.1),
  `eblocker-squid` `7.2-2` amd64/arm64 and `eblocker-squid-common 7.2-2`
  all. Manual APT sync of `v4.5.0` (19:44:55–19:45:06Z,
  `EBLOCKER_GITHUB_RELEASE=v4.5.0`) succeeded: state 13 assets matching
  GitHub, `binary-amd64`/`binary-arm64` with 9 packages each, 12 pool `.deb`
  files byte-identical to the release, old 4.4.1 app/lists packages replaced
  and absent from `/var/lib/eblocker-vm/debs` and the pool
  (`/var/lib/eblocker-vm/debs` holds the 12 packages + regenerated
  `SHA256SUMS`, same hashes with different line order for
  squid-common/squid), `gpgv` verifies `InRelease` and
  `Release.gpg`/`Release` with key
  `28196AD226A85F18512B06D26C9CD2931A932182` (key ID
  `6C9CD2931A932182`), and both LAN-CA
  (`https://10.0.17.138/eblocker`) and ZeroSSL
  (`https://apt-eblocker.clawsucht.eu/eblocker`) return HTTP 200 /
  `ssl_verify_result=0` with identical bytes to the local repository
  (`InRelease` SHA-256 `cfa506b7…e428d`, `Packages` amd64 `7ffee763…9b95`
  / arm64 `d8c68843…4bdb`, `Release` `40f8935c…f12b`, public keyring
  `69eb9810…1fcaa`); details in `docs/APT_SERVER.md`, evidence
  `/var/lib/eblocker-vm/evidence/4.5.0/apt-sync/REPORT.md`.
- **Final 4.5.0 VM 106 and Pi 4 verification:** Proxmox VM 106 (`10.0.17.90`)
  was updated via UI updater/APT from 4.4.1 with exactly 5 upgrades (four app
  packages + lists; CoreDNS 0.9-7, network-tools 2.4.5 and Squid 7.2-2
  versions unchanged), auto-reboot 24.0 s, explicit reboot 26.5 s, 0 failed
  units, 0 OOM, and passed **55/55** checks: `eblocker-quic-proxy` active
  with `NRestarts=0` (UDP `:3140`), Squid listeners 3130+3132
  (`macssl`, `squid -k parse` RC=0), IPv4 TCP/443→3130 and UDP/443→3140 NAT
  with no FORWARD UDP/443 rejects, IPv6 MAC rules (TCP/443→3132,
  UDP/443→3140) and INPUT-3132 protection, QUIC/HTTP3-MITM **14/14** (11
  requests, dynamic CA leaves, filter/content blocks, media adblock,
  `X-Client-IP` ICAP, no-SNI/ECH/421 cases), ZIP archive scan **9/9**,
  Twitch native/legacy fix **4/4**, optional VirusTotal **7/7** (temporary
  key file `0600`, key never logged and removed afterwards), HTTPS Shield
  regression **4/4** and 4.4.1 fixes **5/5**, CoreDNS, port 853, Secure DNS,
  hostname DNS, ICAP/TLS-forwarder, filter smoke **52/52**, domain format
  **10/10**, Backup v7, APT, UI/E2E **20 pass / 1 skip / 0 fail** and
  navigation **42/42**; final cleanup OFF/false/OFF and 15 devices/17 users
  (evidence `/var/lib/eblocker-vm/evidence/4.5.0/vm106-final/REPORT.md`).
  The Pi 4 was updated in place via APT with exactly 5 upgrades and rebooted
  with 0 failed units, 0 OOM and 10 core services active including
  `eblocker-quic-proxy`; it passed **131/131** checks (Squid `macssl`
  3132, IPv4/IPv6 MAC firewall rules, Twitch native 200 dummy response, ZIP
  STANDARD and STRICT, VirusTotal key securely provisioned at
  `/opt/eblocker-icap/keys/virustotal.key` with `0600 icapd:icapd` and valid
  API key accepted, clean candidate not blocked, key never logged and left
  in place, CoreDNS 14/14, Secure DNS 8/8, port 853, ICAP `OPTIONS`
  < 20 ms, filter 16/16, UI navigation 41/41, E2E 20/1/0, active page smoke
  7/7, Backup v7 8/8, APT LAN-CA/ZeroSSL; temporary test device/user
  removed, 12 existing devices preserved, S26 `sslEnabled=false`, Ugreen
  sole `sslEnabled=true`, baseline `STANDARD/true/STANDARD` and
  `ssl_enabled=true`; evidence
  `/var/lib/eblocker-vm/evidence/4.5.0/rpi-final/REPORT.md`).
- **Final 4.5.0 VM and RPi images, verification and retention:** VM images
  `eblocker-vm-4.5.0.20261222192856-amd64.qcow2` 1,356,201,984 B SHA-256
  `deb83781abf7289e0ca6d8b22541d77544231211d21eb9f4df06ac9aa9a4b7b6`;
  VDI `eblocker-vm-4.5.0.20261222192856-amd64.vdi` 3,169,882,624 B
  `8d446af1e0f9ec8edadf0651bd92490cc610fbdb88eed152f25654f70bda7277`;
  VMDK `eblocker-vm-4.5.0.20261222192856-amd64.vmdk` 1,322,249,216 B
  `8ca94b149c6652d3ec140bd1b3e0e1c2d0dc229f9c9d7a5147b9ad23ea897ebb`
  (9 GiB virtual, standalone, `qemu-img check` OK). Fresh-overlay
  verification **PASS** (21/21 first boot, 20/20 post-reboot, guest-state
  invariants 99/99 pre/pre-reboot/post and 100/100 final, 0 failed units,
  0 OOM; services incl. `eblocker-quic-proxy`; QUIC/HTTP3-MITM 14/14, ZIP
  9/9, Twitch 9/9, VirusTotal disabled/no-key 2/2, MAC/Squid firewall 7/7,
  HTTPS Shield 48/48 and 4.4.1-fix 48/48 pre and post, Shield API defaults
  `OFF/false/OFF` and 14/14 invalid requests HTTP 400, CoreDNS 6/6, port
  853 4/4, Secure DNS 14/14, TLS-forwarder 15/15, filter smoke 15/15, ICAP
  OPTIONS 300/300, Backup v7 12/12, UI 42/42 routes + 6/6 functional, E2E
  20 pass/1 skip/0 fail, real reboot/persistence, final cleanup and
  unchanged base image; evidence
  `/var/lib/eblocker-vm/evidence/4.5.0/vm-image-final/REPORT.md`). RPi
  image `eblocker-rpi-4.5.0.20261222192856-arm64.img.xz` 1,067,177,552 B
  (1,017.7 MiB compressed; 7,054,819,328 B / 6,728.0 MiB raw, raw SHA-256
  `c48b4f4c…6d2cd`) SHA-256
  `71c6add352431ce0a57c2ba19a40208822fe6b646a3d109a56a02342cb5eb25b`;
  offline/chroot **237/237** OK (225 prior checks + 12 new 4.5.0 checks;
  no hardware boot of the new image file; evidence
  `/var/lib/eblocker-vm/evidence/4.5.0/rpi-image-final/REPORT.md`). The
  superseded 4.4.1 VM artifacts were removed and 4.2.0 VM images retained;
  RPi 4.5.0, 4.4.1 and 4.2.0 are retained, 4.4.0 was removed
  (`rpi/SHA256SUMS` 2 lines: 4.5.0 + 4.4.1). The context folder was updated
  to the 4.5.0 VM qcow2, retained 4.2.0 VM qcow2, 4.5.0 RPi image, retained
  4.2.0 RPi image and a matching 4-line `SHA256SUMS` (`sha256sum -c` OK);
  superseded context copies of the 4.4.1 VM qcow2 and RPi 4.4.1 image were
  removed (the 4.4.1 RPi image remains only under
  `/var/lib/eblocker-vm/images/rpi/`). Documentation/artifacts updated:
  `CHANGELOG.md`, `artifacts/README.md`, `artifacts/SHA256SUMS`,
  `docs/APT_SERVER.md`, `docs/VM_IMAGE.md`,
  `docs/VM_LATEST_BUILD_VERIFICATION.md`, `docs/MONOREPO.md`,
  `docs/RASPBERRY_PI_IMAGE.md` and `docs/GITHUB_ACTIONS.md`.
- **CI verify and known limits/fixes (4.5.0):** Verify run `51148694216`
  (`Build and verify` on `main` at `4ada9145`) was green (all steps and
  post-steps including the Go QUIC proxy test and the icapserver package
  content check); release-build verification records 2940 Java tests (2859
  `eblocker-icapserver` incl. 1 opt-in skipped live VirusTotal test + 81
  `eblocker-certificate-validator`, 0 failures/errors, 7 skipped total), Go
  QUIC proxy 47 test functions / 100 test+subtest events, UI 513 tests in
  39 files, typecheck, C 12/12 and CI helper tests 8+5 (+8 summarize-test
  checks); results are in the job summary/logs without Actions artifacts.
  Known limits: QUIC/HTTP3 is SNI-only (no-SNI/ECH rejected), no
  WebTransport/WebSocket/CONNECT/Upgrade/0-RTT; ICAP-204 fallback is
  unfiltered and request bodies are capped at 16 MiB (413 above), ICAP
  session/device mapping stays IP-based (first request from a brand-new IPv6
  temporary address can race NDP learning); ZIP scanning is recursive for
  ZIP only (RAR/7z/TAR/GZIP raw checks, 8 MiB limit, STANDARD fail-open for
  corrupt/encrypted/oversized archives, ClamAV cap 32 entries, OOXML/ODF/
  EPUB and rendered HTML not archive-inspected); VirusTotal is opt-in (no
  key provisioned in the VM image; Pi key was provisioned separately, only
  SHA-256 hashes sent, unknown hashes `UNAVAILABLE`, only `malicious > 0`
  blocks, cache/rate budget per process, exposed eBlocker IP/timing/hash
  when enabled); Twitch fix verified via native/legacy HTTP response checks,
  not a real Twitch app, and HLS rewriter is unchanged; the fresh VM image
  starts `eblocker-quic-proxy` before SSL/CA creation with 10 automatic
  restarts (0 failed units) until SSL is enabled/restarted, clean after
  reboot with persisted CA; the 4.5.0 VM build guard is fixed dynamically
  from the POM, while the final 4.5.0 image build used a temporary external
  copy of `tools/vm/build-vm-image.sh` with harness fixes for SSH hang and
  pre-finalization QUIC listener verification races (patch in
  `/var/lib/eblocker-vm/evidence/4.5.0/vm-image-final/build/vm-build-script-4.5.0-temp.patch`,
  repo unchanged; follow-ups documented in `docs/VM_IMAGE.md`).

## [4.4.1] - 2026-12-22

- **Twitch auth KPSDK exemption in the HTTPS content blocker (commits
  `b16b1265`, `d798f6e6`):** Twitch's WebView auth portal loads its Kasada
  KPSDK script and follow-up requests from `k.twitchcdn.net`, which the 4.4.0
  third-party content blocker classified as `SCRIPT`/`XHR_FETCH`/`FRAME` and
  blocked in `STANDARD`/`STRICT`; the missing `window.KPSDK` broke the passport
  integrity chain (`5025`). `HttpsShieldRequestProcessor` now skips
  `transaction.block()` only when `HttpsShieldSupport.isTwitchAuthKpsdkRequest`
  proves all of: HTTPS target on exactly `k.twitchcdn.net`
  (default/443 port, no userinfo), raw path
  `/<uuid>/<uuid>/(p.js|ips.js|mfc|fp|tl)` with kind pairs `SCRIPT`
  `p.js`/`ips.js`, `XHR_FETCH` `mfc`/`tl`, `FRAME` `fp`, and an HTTPS
  `Referer` on `m.twitch.tv` or `passport.twitch.tv` either with the full auth
  path `/wv/auth/login` or `/wv/auth/signup` (query allowed) or the
  origin-only `/`/empty path without query that Chromium sends for
  cross-origin subresources; an optional non-`null` `Origin` must be
  origin-only and match the referrer host. Everything else fails closed,
  including `www.twitch.tv`, subdomains/suffix/userinfo tricks, other
  `k.twitchcdn.net` paths/kinds and conflicting origins. Header and cookie
  rules are unchanged (fingerprinting headers are still removed and `STRICT`
  still removes third-party cookies/headers); there is no general WebView/UA
  exemption. **Limits:** Arkose captcha scripts/frames from
  `api.arkoselabs.com`/`client-api.arkoselabs.com` remain blocked, so a Twitch
  Arkose challenge can still fail; the exemption is tied to the observed KPSDK
  path pattern and returns fail-closed if Twitch changes the UUID/file layout
  (pattern must be maintained with provider changes).
- **Repeated TLS reset evidence in AutoTrustApp (commit `698eb83e`):**
  `SquidWarningService` aggregated failures per domain and persisted only
  `lastOccurrence`, while `AutoTrustAppService.pendingDomains` deduplicated
  timestamps in a `TreeSet<Instant>`; repeated `CONNECTION_RESET` /
  `SSL_ERROR_SYSCALL` errors within one polling interval or second therefore
  collapsed into one occurrence and kept the host pending. `FailedConnection`
  now carries up to 32 individual `occurrences` (backward-compatible fallback
  to `[lastOccurrence]` for old Redis entries), `SquidWarningService` appends
  each polled entry and keeps occurrences in `clearFailedConnections`, and
  `AutoTrustAppService` uses `Occurrence(instant, duplicateIndex)` tokens for
  repeated `CONNECTION_RESET`/`SSL_ERROR_SYSCALL` entries only. Existing
  thresholds and guards are unchanged: 2 occurrences within 30 minutes
  (`api.` immediate, `www.` 3, certificate errors immediate), device
  `enabled && sslEnabled`, `tooOld`, `isBlocked`/pattern guard,
  `SuccessfulSSLDomains`, explicit exclusions and purge behavior. **Limits:**
  a single TLS reset remains pending until a second reset occurs within the
  30-minute window; reset/syscall is not definitive certificate-pinning
  evidence; the global success bloom filter and the disabled built-in Twitch
  module #76 are unchanged.
- **Tracking-link loop and EICAR false positive in HTTPS download protection
  (commit `4d0b92d9`):** the 4.4.0 download protection scanned rendered HTML
  pages for the EICAR substring, so an antivirus vendor page mentioning
  `EICAR-STANDARD-ANTIVIRUS-TEST-FILE` was blocked as an infected download;
  after clicking Continue, `ForwardDecisionProcessor` returned `false` on
  `PASS` without setting `Decision.PASS`, so the response phase re-blocked the
  page and generated a new warning UUID each time (tracking-link loop).
  Rendered HTML responses (HTML Content-Type without
  `Content-Disposition: attachment`) are now excluded from the EICAR scan
  while HTML attachments and non-HTML content remain scanned; PE/ELF/Mach-O,
  PowerShell, ClamAV, extension and phishing checks are unchanged.
  `ForwardDecisionProcessor` now sets `transaction.setDecision(Decision.PASS)`
  and continues the pipeline on `PASS`, so filters and response-phase HTTPS
  shield processors honor the user's one-time approval. **Limits:** rendered
  HTML containing the actual EICAR test string is no longer scanned as a
  download (attachments still are); blocked top-level download responses still
  use the tracking-link `BlockOptions` warning copy (UX follow-up); on
  separate ICAP RESP MOD transactions (for example plain-HTTP/fallback paths)
  the transaction decision can still be lost and would need a session-based
  response approval follow-up.
- **Tests (4.4.1):** `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 mvn -B
  -ntp verify` passes with 2889 tests (2808 in `eblocker-icapserver` + 81 in
  `eblocker-certificate-validator`; 0 failures, 0 errors, 6 pre-existing
  skipped); UI tests pass (39 files, 513 tests) with a clean `npm run
  typecheck:vue`; C tests `make -C subprojects/eblocker-network-tools test`
  pass 12/12; CI helper tests pass (`python3 -m unittest discover -s tests/ci`
  8 tests, `bash tests/ci/test-release-assets.sh` 5 tests).
- **Final 4.4.1 release, packages and APT:** Release `v4.4.1` was published
  on GitHub (annotated tag `v4.4.1` on commit
  `3082f6fdb751d2aea37920bfc7a1710e2d5f4a5a`; `main` at `3082f6fd`) by the
  artifact-free `Release packages` workflow via a temporary staging draft
  release and final cleanup; run `51124538413` was green through all jobs
  including Publish and Cleanup, and Verify run `51124528360` was green; both
  runs used/created no Actions artifacts (`total_count=0`). The release has
  13 assets (12 `.deb` + `SHA256SUMS`): app/UI/baseconfig/certificate-validator
  `4.4.1.20261222173649`, `eblocker-lists
  3.1.0~daily+20261222174054`, `eblocker-network-tools 2.4.5` amd64/arm64,
  `eblocker-coredns 0.9-7` amd64/arm64 (rebuilt by the workflow; same version,
  new hashes), `eblocker-squid` `7.2-2` amd64/arm64 and
  `eblocker-squid-common 7.2-2` all. APT sync of `v4.4.1` succeeded
  (`binary-amd64`/`binary-arm64`, 9 packages each, 12 pool `.deb` files
  byte-identical to the release, old 4.4.0 app packages replaced, `gpgv` key
  `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA and ZeroSSL verified);
  `/var/lib/eblocker-vm/debs` holds the 12 packages + `SHA256SUMS`.
- **Final 4.4.1 VM 106 and Pi 4 verification:** Proxmox VM 106 (`10.0.17.90`)
  was updated via UI updater/APT with exactly 5 upgrades (four app packages +
  lists; CoreDNS 0.9-7, network-tools 2.4.5 and Squid 7.2-2 versions
  unchanged), auto-reboot 25.3 s, explicit reboot 24.9 s, 0 failed units and 0
  restarts, and passed **60/60** checks: Twitch KPSDK exemption (STANDARD and
  STRICT, allowed exact `k.twitchcdn.net` auth requests, negative cases
  blocked, header/cookie rules unchanged), rendered-HTML EICAR exemption with
  HTML attachments/binary EICAR still blocked, ForwardDecision PASS live flow
  without tracking-link loop (one-time approval), AutoTrustApp repeated TLS
  resets counted/whitelisted with single-reset pending and blocked-domain
  guard, plus CoreDNS, port 853, Secure DNS, hostname, ICAP/TLS-forwarder,
  filter 52/52, domain format 10/10, Backup v7, APT, UI/E2E 20/1/0 and
  navigation 42/42 regressions; final cleanup OFF/false/OFF, 15 devices/17
  users, test harness removed (evidence
  `/var/lib/eblocker-vm/evidence/4.4.1/vm106-final/REPORT.md`). The Pi 4 was
  updated in place via APT with exactly 5 upgrades and rebooted with 0 failed
  units and 9 core services active; it passed **134/134** checks (Twitch
  direct-ICAP 28/28 and header/cookie live, EICAR HTML/attachment and live
  HTTP 4/4, AutoTrust Pi evidence plus VM106 live reference, CoreDNS 14/14,
  Secure DNS 8/8, port 853, ICAP < 20 ms, filter 16/16, UI navigation 41/41,
  E2E 20/1/0, Backup v7 8/8, APT LAN-CA/ZeroSSL); test device/user removed,
  12 existing devices preserved, S26 `sslEnabled=false`, Ugreen sole
  `sslEnabled=true` device, baseline `STANDARD/true/STANDARD` restored
  (evidence `/var/lib/eblocker-vm/evidence/4.4.1/rpi-final/REPORT.md`).
- **Final 4.4.1 VM and RPi images, verification and retention:** VM images
  `eblocker-vm-4.4.1.20261222173649-amd64.qcow2` 1,353,449,472 B SHA-256
  `474c4d11b2863e12ae9b19ec8bef68f5254f149e0e9363e33f1f7ad1e56280c3`;
  VDI `eblocker-vm-4.4.1.20261222173649-amd64.vdi` 3,176,174,080 B
  `a7a135c8d2ca627ef397ec60f8c2aae6d07ddb991b7f1edcb859ea3f250d58c6`;
  VMDK `eblocker-vm-4.4.1.20261222173649-amd64.vmdk` 1,319,833,600 B
  `5a6f3954c3694fdfa458118abc9d6fc508b933e570e1bae7d834a767ae1e7a6e`
  (9 GiB virtual, standalone, `qemu-img check` OK). Fresh-overlay verification
  **PASS** (21/21 first boot, 20/20 post-reboot, guest checks 78/78/78 and
  79/79 final, 0 failed units, 0 OOM; HTTPS Shield 48/48 checks pre and post
  including 4.4.1 Twitch KPSDK, rendered-HTML EICAR/attachment, ForwardDecision
  PASS and AutoTrustApp repeated-reset guards; Shield API defaults
  `OFF/false/OFF` and 14/14 invalid requests HTTP 400; ICAP OPTIONS 300/300,
  filter smoke 15/15, Secure DNS 14/14, TLS forwarder 15/15, Backup v7 12/12,
  UI 42/42 routes + 6/6 functional, E2E 20 pass/1 skip/0 fail, real
  reboot/persistence; evidence
  `/var/lib/eblocker-vm/evidence/4.4.1/vm-image-final/REPORT.md`). RPi image
  `eblocker-rpi-4.4.1.20261222173649-arm64.img.xz` 1,047,362,372 B
  (7,054,819,328 B uncompressed) SHA-256
  `b3f4962f630a09c827db88abf035b5c07886e4c93a4f7e126c25dc805f761296`;
  offline/chroot **225/225** OK. Superseded 4.4.0 VM artifacts were removed
  and 4.2.0 VM images retained; RPi 4.4.1, 4.4.0 and 4.2.0 are retained,
  4.3.2 was removed (`rpi/SHA256SUMS` 2 lines: 4.4.1 + 4.4.0). The context
  folder now holds the 4.4.1 VM qcow2, retained 4.2.0 VM qcow2, 4.4.1 RPi
  image, retained 4.2.0 RPi image and a matching 4-line `SHA256SUMS`
  (`sha256sum -c` OK); superseded context copies of the 4.4.0 VM qcow2 and
  RPi 4.4.0 image were removed (the 4.4.0 RPi image remains only under
  `/var/lib/eblocker-vm/images/rpi/`). Documentation/artifacts updated:
  `CHANGELOG.md`, `artifacts/README.md`, `artifacts/SHA256SUMS`,
  `docs/APT_SERVER.md`, `docs/VM_IMAGE.md`,
  `docs/VM_LATEST_BUILD_VERIFICATION.md`, `docs/MONOREPO.md`,
  `docs/RASPBERRY_PI_IMAGE.md` and `docs/GITHUB_ACTIONS.md`.
- **Verify run and artifact-free CI (4.4.1):** Verify run `51124528360`
  (`Build and verify` on `main` at `3082f6fd`) was green; the release-build
  verification records 2889 Java tests (2808 `eblocker-icapserver` + 81
  `eblocker-certificate-validator`; 0 failures, 0 errors, 6 pre-existing
  skipped), UI 513 tests in 39 files, clean typecheck, C 12/12 and CI helper
  tests 8+5. Results are published in the job summary/logs (optional
  `EBLOCKER_CI_REPORT_DIR`) without Actions artifacts; GitHub Release assets
  use a separate storage pool from Actions artifacts.

## [4.4.0] - 2026-12-22

- **Network-wide HTTPS content/header blocker (commits `c79140f6`, `766e5605`,
  `213defe8`, `0137b661`):** new global `HttpsShieldMode` (`OFF`, `STANDARD`,
  `STRICT`; default `OFF`, Redis key `https_shield_mode`, additive
  backup/restore that keeps existing settings when the field is absent) and
  API `GET/PUT /api/adminconsole/https-shield/content-blocker`
  (`{"mode":"OFF|STANDARD|STRICT"}`, HTTP 400 on invalid input). `STANDARD`
  blocks third-party scripts and removes fingerprinting headers (`Sec-CH-UA*`,
  `Device-Memory`, `Downlink`, `ECT`, `RTT`, `Save-Data`, `Viewport-Width`,
  `Width`); `STRICT` additionally blocks third-party iframes/frames/XHR/fetch
  and removes third-party `Cookie`/`Set-Cookie` headers from subresources.
  Existing filters, whitelists and top-level document navigation remain
  untouched; third-party detection fails open without context. UI: HTTPS
  settings page `HttpsShieldPage` (`#!/https/shield`) with OFF/STANDARD/STRICT
  selector and DE/EN copy. Requires HTTPS support and the eBlocker certificate
  for HTTPS traffic.
- **Experimental YouTube/Twitch and same-domain ad blocking (commits
  `4fb8f8e1`, `921c0ea1`):** new global boolean
  `https_shield_media_adblock_enabled` (default `false`, additive
  backup/restore) and API `GET/PUT
  /api/adminconsole/https-shield/media-adblock` (`{"enabled":true|false}`,
  HTTP 400 on invalid input). Blocks known YouTube/YouTube-nocookie/YouTubei
  and Twitch ad/telemetry endpoints, removes ad fields from YouTube player
  JSON (`adPlacements`, `playerAds`, `adSlots`, `adBreakHeartbeatParams`,
  `adParams`) and rewrites marked Twitch HLS stitched-ad playlists.
  Experimental best-effort: arms race with providers; server-side ad
  insertion, DRM, pinned apps, QUIC/HTTP3 or unpinned/non-bumped HTTPS are not
  covered; normal video/player/API paths are intentionally not blocked and
  Twitch playlists without explicit markers are not rewritten. UI: toggle in
  `HttpsShieldPage` with DE/EN warning; requires HTTPS support and the
  eBlocker certificate for HTTPS traffic.
- **HTTPS download and content protection (commit `d5623f90`):** new global
  `HttpsShieldDownloadProtectionMode` (`OFF`, `STANDARD`, `STRICT`; default
  `OFF`, Redis key `https_shield_download_protection_mode`, additive
  backup/restore) and API `GET/PUT
  /api/adminconsole/https-shield/download-protection`
  (`{"mode":"OFF|STANDARD|STRICT"}`, HTTP 400 on invalid input). `STANDARD`
  blocks EICAR markers, disguised executable magic bytes (PE/ELF/Mach-O),
  dangerous PowerShell encoded commands, suspicious double/hidden extensions
  and optional ClamAV `INFECTED` results; `STRICT` additionally blocks risky
  executable/installer/script downloads by extension, Content-Type or magic
  and cross-domain HTML password forms (phishing). Content scan limit is
  8 MiB (only HTTP 200 responses; larger downloads skip content scanning but
  `STRICT` extension/type rules still apply); ClamAV is optional
  (`eblocker.httpsShield.clamav.command` or
  `EBLOCKER_HTTPS_SHIELD_CLAMAV_COMMAND`, else `clamdscan`/`clamscan` on
  PATH, 5 s timeout, no mandatory dependency). Blocking uses
  `transaction.block()` without modifying content; legitimate cross-domain
  password forms (SSO/OAuth) and downloads can trigger false positives,
  especially in `STRICT`. UI: OFF/STANDARD/STRICT selector in
  `HttpsShieldPage` with DE/EN copy; requires HTTPS support and the eBlocker
  certificate for HTTPS traffic. All three switches are global and default to
  OFF.
- **Tests (4.4.0):** `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 mvn -B
  -ntp verify` passes with 2871 tests (2790 in `eblocker-icapserver` + 81 in
  `eblocker-certificate-validator`; 0 failures, 0 errors, 6 pre-existing
  skipped); UI tests pass (39 files, 513 tests) with a clean `npm run
  typecheck:vue`; C tests `make -C subprojects/eblocker-network-tools test`
  pass 12/12; CI helper tests pass (`python3 -m unittest discover -s tests/ci`
  8 tests, `bash tests/ci/test-release-assets.sh` 5 tests).
- **CI (4.4.0, commits `36ec9ef1`, `a82dc12b`, `0b6afd72`):** workflows are
  artifact-free (`verify.yml` writes compact test reports to the job summary;
  `release.yml` transfers packages through a temporary staging draft release
  and deletes it afterwards); no `upload-artifact`/`download-artifact` actions
  are used.
- **Final 4.4.0 release, packages and APT:** Release `v4.4.0` was published
  on GitHub (tag `v4.4.0` on `312f40e8`; `main` at `312f40e8`) by the new
  artifact-free `Release packages` workflow via a temporary staging draft
  release and final cleanup; run `50982553719` was green through Publish and
  Cleanup and used no Actions artifacts. The release carries 12 `.deb` assets
  + `SHA256SUMS`: app/UI/baseconfig/certificate-validator
  `4.4.0.20261222054000`, `eblocker-lists 3.1.0~daily+20261222054534`,
  `eblocker-network-tools 2.4.5` amd64/arm64, `eblocker-coredns 0.9-7`
  amd64/arm64 and `eblocker-squid`/`-common 7.2-2`. APT sync of `v4.4.0`
  succeeded (`binary-amd64`/`binary-arm64`, 9 packages each, `gpgv` key
  `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA and ZeroSSL verified);
  `/var/lib/eblocker-vm/debs` holds the 12 packages + `SHA256SUMS`.
- **Final 4.4.0 VM and RPi images, verification and retention:** VM images
  `eblocker-vm-4.4.0.20261222054000-amd64.qcow2` 1,299,972,096 B SHA-256
  `3c14cd51d920556b449f536d6bc4a885c96fed33df7baa4543c38528243f25e7`;
  VDI `eblocker-vm-4.4.0.20261222054000-amd64.vdi` 3,071,316,480 B
  `ef2ae173903e6cbacd232b0cab062f0135288d99214cbf1da092bfb0bd28499b`;
  VMDK `eblocker-vm-4.4.0.20261222054000-amd64.vmdk` 1,265,033,728 B
  `55284e9a414cfd22f1cd6d098cf2fe34cbbc4714dd91f2a7fb998dea8bdf341b`.
  Fresh-overlay verification **PASS** (21/21 first boot, 20/20 post-reboot,
  guest checks 78/78 pre/post and 79/79 final, 0 failed units, 0 OOM; HTTPS
  Shield API validation 14/14 and 48/48 live HTTPS content/header,
  media-adblock and download-protection checks pre and post via real
  Squid/ICAP/TLS-forwarder; ICAP OPTIONS 300/300, filter smoke 15/15, Secure
  DNS 14/14, TLS forwarder 15/15, Backup v7 12/12, UI 42/42 routes + 6/6
  functional, E2E 20 pass/1 skip/0 fail, real reboot/persistence; evidence
  `/var/lib/eblocker-vm/evidence/4.4.0/vm-image-final/REPORT.md`).
  RPi image `eblocker-rpi-4.4.0.20261222054000-arm64.img.xz` 1,061,158,412 B
  SHA-256 `04469cc29273a305c5aa1ab821e2e1fd95b318a888b5c618abd3e7508c5d1713`;
  offline/chroot **210/210** OK. VM 106 updated and verified **55/55**
  (5 package update, live tests of all three HTTPS Shield features over real
  HTTPS bump/CA, regression, 0 failed units; evidence
  `/var/lib/eblocker-vm/evidence/4.4.0/vm106-final/REPORT.md`). Pi 4 updated
  and verified **74/74** (5 package update, features 1-3 via direct ICAP
  19/19, HTTP/ICAP 11/11, HTTPS bump/CA 6/6, CoreDNS 14/14, Secure DNS 8/8,
  filter 16/16, ICAP < 20 ms, UI/E2E 20 pass/1 skip/0 fail, Backup v7;
  test device removed and 12 existing devices incl. S26 preserved). The Pi
  features were activated and left active: `content-blocker=STANDARD`,
  `media-adblock=true`, `download-protection=STANDARD` (API+Redis+UI; active
  smokes 4/4, pages 7/7, E2E 20/1/0). Superseded 4.3.2 VM artifacts were
  removed and 4.2.0 VM images retained; RPi 4.3.1 was removed while 4.3.2
  and 4.2.0 were retained (`rpi/SHA256SUMS` 2 lines: 4.4.0 + 4.3.2). The
  context folder now holds the 4.4.0 VM qcow2, the retained 4.2.0 VM qcow2,
  the 4.4.0 RPi image, the retained 4.2.0 RPi image and a matching 4-line
  `SHA256SUMS` (`sha256sum -c` OK); superseded context copies 4.3.2 qcow2
  and RPi 4.3.1 were removed. Documentation/artifacts updated: `CHANGELOG.md`,
  `artifacts/README.md`, `artifacts/SHA256SUMS`, `docs/APT_SERVER.md`,
  `docs/VM_IMAGE.md`, `docs/VM_LATEST_BUILD_VERIFICATION.md`,
  `docs/MONOREPO.md`, `docs/RASPBERRY_PI_IMAGE.md` and
  `docs/GITHUB_ACTIONS.md`.
- **Verify runs and artifact-free CI:** Verify runs `50977625373` (CI
  workflow conversion), `50979680382` (HTTPS Shield features) and
  `50982550750` (release 4.4.0) were green with 2871 Java tests (2790
  icapserver + 81 certificate-validator), UI 513 tests in 39 files,
  typecheck, C 12/12 and CI helper tests 8+5; reports are published as job
  summaries/logs (optional `EBLOCKER_CI_REPORT_DIR`) with no Actions
  artifacts, and release assets use separate GitHub Release storage.

## [4.3.2] - 2026-12-22

- **Automatic device names from DHCP host names (commits `cfe6c863`,
  `ddfdb37d`, `eblocker-network-tools` 2.4.5):** `arp_read` now parses DHCP
  option 12 client host names (with option-overload handling and bounds
  checks) and publishes them hex-encoded as a third token on Redis `dhcp:in`.
  The backend decodes and sanitizes the host name (UTF-8 validation, control
  characters removed, whitespace collapsed, max. 64 characters), caches names
  for devices that do not exist yet (`PendingDeviceNames`), and names new
  devices like their router DHCP host name, making the name unique with a
  `(2)`, `(3)`, ... suffix if needed. Existing devices whose name is still
  automatically generated (`Device (No. N)`, `Gerät (No. N)` or
  `<vendor> (No. N)`) are renamed when a DHCP host name arrives; manual names
  and names already assigned from DHCP stay protected. `Device.nameSource`
  (`DEFAULT`, `DHCP`, `MANUAL`) is persisted and handled by device creation,
  controller updates and backup/restore. The `eblocker-network-tools` package
  version is bumped to `2.4.5`.
- **Tests (4.3.2):** C unit tests for the DHCP option parser pass 12/12
  (`make -C subprojects/eblocker-network-tools test`); Maven tests pass with
  2686 tests in `eblocker-icapserver` (0 failures, 0 errors, 6 pre-existing
  skipped) and 81 in `eblocker-certificate-validator` (0 failures, 0 errors);
  UI tests pass (38 files, 503 tests) with a clean `npm run typecheck:vue`;
  `arp_read` and the Debian packages build for amd64 and arm64.
- **Final 4.3.2 release, images and verification:** Release `v4.3.2` was
  published on GitHub (tag `v4.3.2` on `013685ea`; 12 `.deb` assets +
  `SHA256SUMS`: app/UI/baseconfig/certificate-validator
  `4.3.2.20261222033311`, `eblocker-lists 3.1.0~daily+20261222033336`,
  `eblocker-network-tools 2.4.5` amd64/arm64, `eblocker-coredns 0.9-7`,
  `eblocker-squid`/`-common 7.2-2`) and synchronized into the signed
  multiarch APT repository (`binary-amd64`/`binary-arm64`, 9 packages each,
  `gpgv` key `28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA and ZeroSSL
  verified); assets were built locally because GitHub Actions artifact
  uploads hit the storage quota (`Verify` run `50965371365` tests green
  including 12/12 C parser tests; `Release packages` run `50965373777`
  upload failed, Publish skipped). VM images
  `eblocker-vm-4.3.2.20261222033311-amd64.qcow2` 1,345,847,296 B SHA-256
  `66973b779d62d5db78f79d814a53843ef5c83926ae31433723d86bf046f755ac`;
  VDI `eblocker-vm-4.3.2.20261222033311-amd64.vdi` 3,144,716,800 B
  `4ada3774035da7b05357e9ce251d54e91d628249e51869e6d9f73cb612390fd9`;
  VMDK `eblocker-vm-4.3.2.20261222033311-amd64.vmdk` 1,312,660,992 B
  `056346699e293615be306416710f8e898a56c1cc190934fd1c32753c220db52b`.
  Fresh 4 GB overlay **PASS** (21/21 first boot, 20/20 post-reboot, 0 failed
  units, 0 OOM; DHCP device naming including Pending/Duplicate/Manual
  protection and reboot persistence; CoreDNS 0.9-7 NXDOMAIN for canary and
  all 26 provider domains; IPv4/IPv6 port-853 REJECT rules in INPUT/FORWARD;
  hostname DoT/DoH with bootstrap resolver live; Secure DNS 12/12 + live;
  UI 4.3.2 splash/Message-Center; ICAP OPTIONS 300/300; TLS forwarder
  200/400; filter smoke 15/15; Backup v7; evidence
  `/var/lib/eblocker-vm/evidence/4.3.2/vm-image-final/REPORT.md`).
  RPi image `eblocker-rpi-4.3.2.20261222033311-arm64.img.xz` 1,063,147,576 B
  SHA-256 `50b81aa5747a7abb5f25a764bdc9ae4dadf5a3e83c6971a7179b6c174e2e6c92`;
  offline/chroot **204/204** OK; Pi 4 updated and verified **62/62** (real
  external DHCP rename of S26 Ultra `9C:83:06:F4:EB:24` from `Samsung
  Electronics Co.,Ltd (No. 2)` to `S26-Ultra-von-Dominik`/`nameSource=DHCP`,
  synthetic DHCP test 5/5, CoreDNS 14/14, Secure DNS 8/8, filter smoke 16/16,
  ICAP final series < 20 ms, UI/E2E 20 pass/1 skip/0 fail, backup v7; evidence
  `/var/lib/eblocker-vm/evidence/4.3.2/rpi-final/REPORT.md`). VM 106 updated
  and verified **50/50** (C `arp_read` synthetic DHCP test, Java
  Pending/Rename/Manual protection, reboot persistence; evidence
  `/var/lib/eblocker-vm/evidence/4.3.2/vm106-final/REPORT.md`). Superseded
  4.3.1 VM images (qcow2/vdi/vmdk + context copy) were removed and 4.2.0 VM
  images retained; RPi 4.3.1 and 4.2.0 images were retained alongside 4.3.2
  (`rpi/SHA256SUMS` 2 lines: 4.3.2 + 4.3.1). `artifacts/README.md`,
  `artifacts/SHA256SUMS`, `docs/VM_IMAGE.md`,
  `docs/VM_LATEST_BUILD_VERIFICATION.md`, `docs/MONOREPO.md`,
  `docs/RASPBERRY_PI_IMAGE.md` and `docs/APT_SERVER.md` updated.
- **UI release/splash message on eBlockerOS 4.3.2 (2026-12-22):** updated the
  settings splash screen (card/toolbar/menu, DE/EN), intro and three
  highlights (automatic device names from DHCP host names for new devices,
  renaming existing automatically generated names while protecting manual
  names, and network-tools 2.4.5) plus the controlbar message-center
  release-notes content and both release-notes links to GitHub release
  `https://github.com/shedowe19/eblocker/releases/tag/v4.3.2`; UI test
  expectations updated accordingly.

## [4.3.1] - 2026-12-21

- **DNS hardening – Firefox DoH canary and DoH/DoT provider blocking
  (upstream #133, `eblocker-coredns` 0.9-7):** CoreDNS now answers
  `use-application-dns.net` (including subdomains) and a documented,
  curated list of DoH/DoT provider domains (e.g. `cloudflare-dns.com`,
  `mozilla.cloudflare-dns.com`, `chrome.cloudflare-dns.com`, `dns.google`,
  `dns.google.com`, `dns.quad9.net`, `dns11.quad9.net`, `doh.opendns.com`,
  `dns.nextdns.io`, `doh.dns.sb`, `dns.adguard-dns.com`,
  `doh.cleanbrowsing.org`, `dns.mullvad.net`, `doh.mullvad.net`,
  `doh.dns0.eu`, `dns.dns0.eu`, `dns.comss.one`) with NXDOMAIN for all
  query types and classes, preventing browsers and OSes from bootstrapping
  DoH/DoT around eBlocker. IP-based Secure DNS upstreams remain unaffected.
  The CoreDNS package version is bumped to 0.9-7.
- **Firewall – block client DoT/DoQ on port 853:** IPv4 and IPv6 filter
  tables reject forwarded and input client traffic to TCP port 853 with a
  TCP reset and to UDP port 853 with ICMP port unreachable in the FORWARD
  and INPUT chains. eBlocker's own outgoing DoT/DoH connections (OUTPUT,
  e.g. Secure DNS upstreams to `1.1.1.1:853`) remain allowed.
- **DNS firewall diagnostics:** the dashboard connection test now explains
  a failed DNS firewall check with separate hints for cached DNS responses
  (clear cache and repeat), browser Secure DNS/DoH (disable in Edge, Chrome
  or Firefox / use system default) and DoT/Private DNS/VPN bypass, and
  expands the explanation automatically. The DNS Firewall settings page
  notes UDP/53 redirection, port 853 blocking, Firefox's automatic canary
  handling and the manual Chrome/Edge Secure DNS opt-out.
- **Secure DNS – hostname-based DoT/DoH upstreams:** DoT servers may now use
  hostnames in addition to IP literals (`HOSTNAME|TLS-NAME` or `HOSTNAME`
  for DoT; `https://HOSTNAME/dns-query|TLS-NAME` or
  `https://HOSTNAME/dns-query` for DoH, e.g. Control D
  `suinku6xnj.dns.controld.com|dns.controld.com` or the bootstrap-IP form
  `76.76.2.22|suinku6xnj.dns.controld.com`). Hostnames are resolved by
  CoreDNS through explicit bootstrap `resolver` IPs taken from the configured
  plain DNS resolvers (no `127.0.0.1` loop); if no usable bootstrap resolver
  exists, configuration generation fails with a clear error and keeps the
  existing Corefile. IP-based entries stay unchanged. DoH remains restricted
  to the standard `/dns-query` path (providers with custom paths such as
  Control D must use their DoT hostname or a bootstrap IP). Backend, Vue
  dialog validation/hints and CoreDNS configuration were updated
  consistently, including DE/EN texts.
- **Final 4.3.1 images and verification:** VM image
  `eblocker-vm-4.3.1.20261221225203-amd64.qcow2` 1,309,278,208 B SHA-256
  `9974ab0150a6d61b3731d87b3afdabe1f1a275a15635f1607624a25ac57231ec`;
  VDI 3,056,636,416 B `5ca60decfb7ba794029f99ca99836d57f6291f3bdf769f57075b780f5cb503b3`;
  VMDK 1,275,387,392 B `f5acfbe6f495e301f325ca81f4a5712aa1ef9a4c50ec21348adde955419d3306`.
  Fresh 4 GB overlay **PASS** (21/21 first boot, 20/20 post-reboot, 0 failed
  units; CoreDNS 0.9-7 NXDOMAIN for canary and all 26 provider domains while
  normal DNS works; IPv4/IPv6 port-853 REJECT rules in INPUT/FORWARD with
  free OUTPUT; hostname DoT/DoH configs with bootstrap `resolver` live;
  Secure DNS 12/12; UI 4.3.1 splash/diagnostics; ERR_ICAP_FAILURE template;
  ICAP OPTIONS 300/300 pre/post with 32 transactor threads; TLS forwarder
  200/400; filter smoke 15/15; reboot/persistence; 0 OOM; evidence
  `/var/lib/eblocker-vm/evidence/4.3.1/vm-image-final/REPORT.md`).
  RPi image `eblocker-rpi-4.3.1.20261221225203-arm64.img.xz` 1,065,485,364 B
  SHA-256 `5f1bff94a9a71a667dfe854a6d24acff9d6407511c0d65f53f25821f9a7eb5c4`;
  offline/chroot 192/192 OK; Pi 4 updated and verified 51/51 (canary/DoH
  NXDOMAIN 14/14, port-853 block, hostname DoT/DoH config with bootstrap
  Corefile, Secure DNS 8/8, ICAP < 20 ms, filter 16/16, UI 4.3.1/E2E, backup
  v7; evidence `/var/lib/eblocker-vm/evidence/4.3.1/rpi-final/REPORT.md`).
  VM 106 updated and verified 45/45 (live DoT/DoH hostname end-to-end with
  an IPv4-only hostname, invalid hostname configs rejected 11/11, Secure
  DNS/Filter/E2E/backup/APT smoke; evidence
  `/var/lib/eblocker-vm/evidence/4.3.1/vm106-final/REPORT.md`). Superseded
  4.3.0 images (VM and RPi) were removed, 4.2.0 images retained;
  `artifacts/README.md`, `artifacts/SHA256SUMS`, `docs/VM_IMAGE.md`,
  `docs/VM_LATEST_BUILD_VERIFICATION.md`, `docs/MONOREPO.md`,
  `docs/RASPBERRY_PI_IMAGE.md` and `docs/APT_SERVER.md` updated.
- **UI release/splash message on eBlockerOS 4.3.1 (2026-12-21):** updated the
  settings splash screen (card/toolbar/menu, DE/EN), intro and three
  highlights (DoH/DoT protection with Firefox DoH canary, 26 provider domains
  and port 853 blocking, DNS diagnostics for cache/Secure DNS/DoT/Private
  DNS/VPN, CoreDNS 0.9-7 canary/DoH blocking with DNSSEC/DoT/DoH and all
  4.3.0 features) plus the controlbar message-center release-notes content
  and both release-notes links to GitHub release
  `https://github.com/shedowe19/eblocker/releases/tag/v4.3.1`; UI test
  expectations updated accordingly.

## [4.3.0] - 2026-12-21

- **Upstream TLS/HTTP2 forwarder (PR #522):** added the static Go
  `eblocker-tls-forwarder` daemon (Chrome uTLS, TLS GREASE, HTTP/2 with
  HTTP/1.1 fallback), its `UpstreamTlsForwarderProcessor` REQMOD integration
  that runs the standard RESPMOD filtering pipeline on forwarded responses,
  and the `tls.forwarder.enabled`/`url`/`max.body.bytes` configuration.
  `eblocker-icapserver` now cross-builds and embeds static `amd64` and
  `arm64` binaries plus the `eblocker-tls-forwarder` dispatcher; the
  `eblocker-tls-forwarder.service` unit runs as `icapd`, is ordered before
  Squid, listens only on `127.0.0.1:3129`, is memory-bounded for coexistence
  with the dynamic JVM heap, and is enabled/restarted by package `postinst`
  on install/upgrade (and verified in VM/RPi image builds). `squid.static`
  REQMOD methods now include `HEAD PUT DELETE PATCH OPTIONS`; Go tests and
  package-content checks run in Verify/Release CI.
- **CoreDNS DNSSEC and secure DNS (upstream #8, package 0.9-6):** added
  configurable DNSSEC validation via loopback Unbound, DoT/DoH upstreams with
  independent ordered multi-server lists and IPv4/IPv6 endpoints, a shared
  upstream aggregator and per-server resolver stats labels. The package now
  depends on `unbound`, `unbound-anchor` and `dns-root-data` and ships
  `/etc/unbound/unbound.conf.d/eblocker-dnssec.conf`; VM/RPi image builds
  verify the dependencies, config and Unbound service.
- **CoreDNS 0.9-6 `unbound-resolvconf` fix and Secure DNS validation:** the
  `eblocker-coredns` package `postinst` now writes `RESOLVCONF=false` to
  `/etc/default/unbound`, removes a stale
  `/etc/systemd/system/unbound.service.wants/unbound-resolvconf.service`
  link, masks `unbound-resolvconf.service` and reloads systemd (with
  `command -v systemctl` guards). This prevents the failed helper unit and
  degraded systemd on Debian 12 installs/upgrades where eBlocker manages
  `/etc/resolv.conf` itself and the `resolvconf` package is absent. Invalid
  Secure DNS resolver configurations now return HTTP 400 with the validation
  message instead of HTTP 500 and leave the stored configuration unchanged.
- **Secure DNS modes (PR #493):** added DNSSEC, DoT and DoH configuration in
  the backend and Vue 3 settings UI with independent ordered server lists,
  legacy configuration compatibility, validation rules, DNSSEC/DoT/DoH
  status display and secure-DNS tabs while another DNS mode is active.
- **Modern network filter engine (PR #517):** added EasyList preprocessing
  and include expansion, indexed URL and query-parameter matching,
  content-type/exclusion handling and uBlock/EasyList parity tests.
- **Cosmetic filtering and scriptlets (PR #518):** added the domain-based
  cosmetic index, HTML injection/CSP integration and expanded scriptlet
  handling.
- **Pi-hole/AdGuard domain rule parity (PR #521):** added domain rule-set
  compiler/parser/filter support for `AUTO`, `EASYLIST`, `REGEX`, `DNSMASQ`,
  `UNBOUND` and `RPZ` lists, `!#include` expansion for domain EASYLIST/AUTO
  lists with depth/include/byte limits, Vue 3 filter dialog/format-list
  support and DNS/SNI domain blocking parity.
- **Integration hardening and tests (4.3.0):** combined the #517
  EasyList-pattern include path with the #521 domain EASYLIST/AUTO include
  path in `UpdateTask`, keeping per-type byte limits and fail-closed
  staging/rollback, and added integration tests for both include paths,
  domain include limits/failure handling and combined domain/pattern
  behavior. VM/RPi image builders verify the TLS forwarder and the
  Unbound/DNSSEC dependencies, packaged validator config and Unbound service;
  Verify CI runs the CoreDNS Go tests alongside the TLS forwarder tests, and
  the EN/DE settings locales keep the #493 secure-DNS keys together with the
  new filter format keys.
- **UI release/splash message on eBlockerOS 4.3.0 (2026-12-21):** updated the
  settings splash screen (card/toolbar/menu, DE/EN), intro and three
  highlights (secure DNS with Unbound/DNSSEC/DoT/DoH, modern network/cosmetic/
  scriptlet and domain-rule filters, uTLS/HTTP2 TLS forwarder and Vue 3 UI)
  plus the controlbar message-center release-notes content and both
  release-notes links to GitHub release
  `https://github.com/shedowe19/eblocker/releases/tag/v4.3.0`; UI test
  expectations updated accordingly.
- **Release CI acceleration (4.3.0):** the arm64 `eblocker-network-tools`/
  `eblocker-squid` packages are now built natively on a GitHub
  `ubuntu-24.04-arm` runner inside a Debian 12 container (matching the amd64
  job; the `qemu-user` chroot script remains a local fallback), replacing the
  hours-long emulated build. Compiled native `.deb` results are restored/saved
  with `actions/cache@v6`, keyed by the hash of
  `subprojects/eblocker-network-tools/**`, `subprojects/eblocker-squid/**`
  and `workflows/eblocker/build-external-packages.sh`, so unchanged native
  sources skip the build while any change triggers a fresh build with tests.
- **VM image build fix:** VM finalization now writes
  `/etc/default/unbound` with `RESOLVCONF=false`, disables the Debian
  `unbound-resolvconf.service` helper and verifies offline that it is not
  enabled and the default is present. Without this, the first boot of the
  fresh 4.3.0 image ended degraded with a failed `unbound-resolvconf.service`
  because the helper invokes the systemd-resolved `/sbin/resolvconf`
  compatibility symlink even though eBlocker manages `/etc/resolv.conf`
  itself and the `resolvconf` package is not installed.

- **Final VM and RPi images (`4.3.0.20261221195124`):** built from the signed
  multiarch APT repository and verified on fresh/disposable environments
  (**PASS**). VM image qcow2 1,349,660,160 B SHA-256
  `04400d87e058320c5e979142b4e91fc031a86b5363595bcb2d3e60f1e92a125b`;
  VDI 3,219,165,696 B `2885fa5c84be69379af737573f7ce75d6969662cc87102459e2c9bcbba847927`;
  VMDK 1,314,848,768 B `0a0500a95b319e8359eac0b2a5562f2c1743eb30836d750b41fff4d7b1c7cb0c`;
  fresh 4 GB overlay first boot 21/21, post-reboot 20/20, 0 failed units,
  UI/API smoke 41/41 routes + 6/6 functional, UI style and `ERR_ICAP_FAILURE`
  checks, ICAP OPTIONS 100/100 (p95 <= 15 ms, 32 dedicated transactor
  threads), Secure DNS 8/8, TLS-forwarder live 200/400, filter smoke 15/15
  pre/post, reboot/persistence, 0 OOM (evidence
  `/var/lib/eblocker-vm/evidence/4.3.0/vm-image-final/REPORT.md`).
  RPi image `eblocker-rpi-4.3.0.20261221195124-arm64.img.xz` 1,037,255,484 B
  SHA-256 `df26483a251fe650fdf81fae804bf6f9acfc0f41cbbdf08de5b12cc90ff91134`;
  offline/chroot verification 188/188 OK; Pi 4 hardware updated to the final
  build and verified 62/62 (0 failed units, TLS forwarder active, ICAP OPTIONS
  < 20 ms during 4 parallel SSE streams, no blocked threads/CLOSE-WAIT,
  Secure DNS 8/8, filter smoke 16/16, UI/E2E, backup v7; evidence
  `/var/lib/eblocker-vm/evidence/4.3.0/rpi-final/REPORT.md`). VM 106 final
  update verified 35/35 checks including live ICAP/TLS-forwarder concurrency
  (4 parallel slow HTTPS requests), UI style/error-page checks, blocker
  activation without timeout and full smoke (evidence
  `/var/lib/eblocker-vm/evidence/4.3.0/vm106-final/REPORT.md`). Superseded
  intermediate images (`4.3.0.20261221173231` VM/RPi, `4.3.0.20261221161218`
  VM) were removed and `4.2.0` images retained; `artifacts/README.md`,
  `artifacts/SHA256SUMS`, `docs/VM_IMAGE.md`,
  `docs/VM_LATEST_BUILD_VERIFICATION.md`, `docs/MONOREPO.md`,
  `docs/RASPBERRY_PI_IMAGE.md` and `docs/APT_SERVER.md` updated.
- **UI style and status-screen fixes (4.3.0):** repaired regressions from the
  Vue 3 migration: added missing `.eb-spinner-small`/`.eb-spinner-tiny`
  styles (spinners no longer overflow orange headers on boot/update/shutdown
  screens), removed double padding in `SystemPendingView` so card headers are
  flush, sized the blocker status icon (`.settings-filter-status-image`
  56x56 instead of a giant SVG) and status dots, normalized dialog titles and
  actions/backdrops, restored missing styles (Splash highlight list, EULA
  scroll box, hint boxes, tables, dashboard/controlbar/advice details) and
  fixed overlay z-indexes. The Squid `ERR_ICAP_FAILURE` error page was
  redesigned (responsive, self-contained, dark-mode capable, helpful restart/
  update hint; Squid placeholders kept). Blocker create/update/delete and
  reload requests now use a 180s timeout instead of the 10s default, avoiding
  false `0 - timeout` notifications while large lists are activated.
- **ICAP/TLS-forwarder hang fix (4.3.0):** ICAP transaction processing now
  runs on a dedicated `DefaultEventExecutorGroup` (32 daemon threads) instead
  of the Netty NIO event loops, with orderly shutdown. The upstream TLS
  forwarder no longer reads response bodies via an unbounded `InputStream`:
  a bounded `BodySubscriber` enforces `maxBodyBytes` and a configurable body
  timeout (default 12s), cancels the subscription on overflow/timeout and
  falls back to Squid immediately for streaming content types (SSE, gRPC,
  NDJSON, etc.), status 101, proxy errors or oversized `Content-Length`.
  This prevents stalled upstream responses from blocking all ICAP threads
  (which previously led to Squid marking ICAP as down and frequent
  `ERR_ICAP_FAILURE` pages).
## [4.2.0] - 2026-12-21

Release overview / highlights:

- **Modernization:** JDK 21 build toolchain emitting Java 17 bytecode for
  Debian Bookworm (OpenJDK 17 runtime), Jetty 12 HTTP stack, full Vue 3 +
  Vite + TypeScript UI (setup, advice, controlbar, dashboard, settings;
  AngularJS/Gulp/Karma removed), Maven Wrapper 3.9.9, self-contained
  subproject Maven builds, current dependency stack (JUnit 6, Mockito,
  Netty 4.2, Log4j 2.26.1, Jackson 2.23, BouncyCastle 1.87, Guava 33.8,
  etc.) and Node 24 frontend build.
- **Security and backup hardening:** cloud-free local FAMLFT license mode,
  authenticated encrypted backups v6/v7 (AES-256-GCM/random salt, F4
  passwordless-backup/token revocation semantics), per-install
  keystore/truststore secrets, PBKDF2-HMAC-SHA256 password/PIN hashing,
  boot-gated password reset, JWT signing key/revocation epoch, trusted-proxy
  XFF, Tor cookie auth, security headers/CSP and SEC fixes; the updater now
  handles dpkg conffile prompts non-interactively
  (`--force-confdef`/`--force-confold`).
- **Free filter lists and filtering:** HaGeZi, EasyList, EasyPrivacy,
  AdGuard, uBlock, Disconnect.me, Phishing Army, Spam404, PhishTank,
  OpenPhish and Threat-Intel sources; API-key filters (BPjM, MalwarePatrol,
  URLhaus) removed; dynamic JVM heap sizing and pattern/custom-list/parser
  hardening.
- **Robustness/upstream hardening:** PRs #495–#516 (including #501
  disabled-device isolation, #510 packaging filter-cache invalidation, #512
  certvalidator CRL bounds, #513 PNA/blocked counters, #516 subresource
  blocking with `307 about:blank`), plus issue fixes/tests #399 (CoreDNS
  HTTPS/SVCB suppression), #405 (memory polling/learning queue), #410
  (system parameters API/UI), #411 (device sort persistence), #414 (DNS
  reachability test), #445 (unique filter-list names), #104/#393 tests.
- **Multiarch release and artifacts:** amd64+arm64 Debian packages and
  release workflow for `eblocker-coredns` `0.9-4`, `eblocker-network-tools`
  `2.4.4` and `eblocker-squid` `7.2-2` plus `eblocker-squid-common` `7.2-2`
  (`all`); signed multiarch APT repository (`binary-amd64`+`binary-arm64`);
  distributable VM image fresh-overlay verification PASS and Raspberry Pi
  Bookworm ARM64 image (Root-SSH optional, USB-Ethernet `eth0` mapping; Pi 4
  update to 4.2.0 passed 20/20 including the long-CN live test).
- **UI updater conffile fix:** non-interactive `dist-upgrade` keeps existing
  conffiles, preventing aborts at prompts such as `initramfs.conf` during
  base-OS upgrades.

**Final release state (2026-12-21):**

- **GitHub release `v4.2.0` (latest):** tag `v4.2.0` on source commit
  `0c852d6f`; release assets replaced with 12 `.deb` files for the final app
  build `4.2.0.20261221103325` + `SHA256SUMS`: application packages
  `4.2.0.20261221103325` (baseconfig, certificate-validator, icapserver, ui;
  `all`), `eblocker-lists 3.1.0~daily+20261221033125` (`all`),
  `eblocker-coredns 0.9-4` (amd64/arm64), `eblocker-network-tools 2.4.4`
  (amd64/arm64), `eblocker-squid 7.2-2` (amd64/arm64), `eblocker-squid-common
  7.2-2` (`all`). Signed multiarch APT repository synchronized
  (`binary-amd64` + `binary-arm64`, 9 packages each, app version
  `4.2.0.20261221103325`). GitHub `Verify` runs `50755170994` (`4a39bf9b`),
  `50768383300` (`0c852d6f`), `50773706677` (`b27e250b`) and `50781302841`
  (`b1508685`) are green.
- **VM image `4.2.0.20261221103325`:**
  `eblocker-vm-4.2.0.20261221103325-amd64.qcow2` 1,334,312,960 B, SHA-256
  `f086640fd227ca3926b43a8323d5c5556f08a0119db42d075d5ec38bfaf1e1b5`;
  VDI 3,128,988,160 B, SHA-256
  `7487aa9d891147805b44949196b8752fee809d1226b4eea9d582d3a15529dd1e`;
  VMDK 1,301,050,880 B, SHA-256
  `d8c13c84d402e6f8e7fde719e0ec3756055e16c5ef4802b004d38f981cf169f1`.
  Built and checked with `qemu-img check`; old `4.2.0.20261221091835` and
  `4.1.2` VM/RPi images were removed; checksums are in
  `artifacts/SHA256SUMS`. Fresh-overlay verification **PASS** applies to
  build `4.2.0.20261221091835` (first boot 21/21 pre / 20/20 post, E2E 21/21,
  navigation 38/38, blocked 12/12, features #399/#410/#411/#414/#445/#516/#513,
  SafeRichText, license/update EN/DE, Backup v7, APT/TLS, network M1 4/4,
  D1 24/24, Pattern 14/14, #516 10/10, PnP-DNS 7/7, Pause 13/13, reboot
  persistence, 0 failed units/OOM/restarts; evidence
  `/var/lib/eblocker-vm/evidence/new-build-4.2.0.20261221091835/fresh-overlay/REPORT.md`).
  Build `103325` changes only the Splash-/Release-Notes locales/tests (UI
  package), was verified on Pi 4 (23/23) and by UI tests/Verify, and was
  **not** re-run through a complete fresh-overlay test.
- **Raspberry Pi image and Pi 4 hardware:**
  `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` 1,047,816,224 B, SHA-256
  `bc76e37136e9e461ecf025411dc476539e18e9aba4d24a3f7eac6e855e027d67`
  (base Raspberry Pi OS unchanged, SHA-256
  `62d025b9bc7ca0e1facfec74ae56ac13978b6745c58177f081d39fbb8041ed45`);
  Root-SSH mode and USB-Ethernet `eth0` mapping; build/chroot/offline
  verification and build SSH login test passed, no hardware boot of the new
  103325 image file, 209 base-OS updates not installed. Evidence directory:
  `/var/lib/eblocker-vm/evidence/pi-rpi-4.2.0.20261221103325/`.
  Pi 4 hardware: earlier boot with `4.1.2.20261221033032` passed 47/47;
  update `4.1.2.20261221075437 -> 4.2.0.20261221091835` passed **20/20**
  including live long-CN HTTPS (CN 64, full SAN); update
  `4.2.0.20261221091835 -> 4.2.0.20261221103325` via UI updater passed
  **23/23** including Splash/Release-Notes DE/EN (title
  `eBlockerOS Release 4.2.0`, menu/intro/highlights 4.2.0, SafeRichText
  `strong` tags, link `https://github.com/shedowe19/eblocker/releases/tag/v4.2.0`,
  no old 4.1/release-notes-4-1 texts), navigation 38/38, E2E 20/1/0, Backup
  v7, USB/SSL/SSH/timer; evidence
  `/var/lib/eblocker-vm/evidence/pi4-4.2.0.20261221103325/REPORT.md`.
  Tryout VM was switched to `4.2.0.20261221103325`.
- **Fixes included:** version bump `8df49b4f`; updater conffile fix
  `4a39bf9b`; long-CN fix `0c852d6f` (`PKI.getSubjectDN` CN ≤ 64, SAN full);
  image build fixes `b27e250b` (RPi `update_initramfs=no`/restore, VM stop
  `icapserver`/`certvalidator` before secret deletion); Splash-/Release-Notes
  update `b1508685` (eBlockerOS 4.2.0 DE/EN, GitHub release link).
  Proxmox VM 106 was not updated to 4.2.0 and last ran
  `4.1.2.20261221075437`.

Modernization/phase-1 work on the backend, UI build, security baseline, and
documentation. Implemented and verified items are recorded below; remaining
external limitations are listed in `docs/SECURITY_AUDIT.md`.

### Added

- Maven Wrapper (`mvnw`, `mvnw.cmd`, `.mvn/wrapper/maven-wrapper.properties`
  with Maven 3.9.9).
- `settings.xml.example` for GitHub Packages authentication via
  `GITHUB_ACTOR`/`GITHUB_TOKEN`; `settings.xml` is now gitignored.
- CI/security automation: `verify.yml` (self-contained Maven/UI build and
  tests), `release.yml` (builds all Debian packages and publishes GitHub
  release assets with `SHA256SUMS`), `lists-release.yml` (daily free filter
  lists release), and `dependabot.yml` (grouped weekly minor/patch updates,
  majors manual). The former `deployPackage.yml`, `codeql.yml`,
  `dependency-review.yml` and `osv-scanner.yml` workflows were removed
  because they required GitHub Advanced Security/code scanning on this
  private repository; they can be re-added if the repository becomes public
  or GHAS is enabled.
- Security regression tests for boot-gated password reset, PBKDF2 hash
  upgrade, trusted-proxy XFF resolution, token log redaction, decompression
  limits, static security headers, recorder route authorization, and
  certificate validator URL/response-size/cache hardening.
- Documentation set under `docs/`:
  - `ARCHITECTURE.md` (modules, ports, request flows, data stores,
    verified-vs-to-verify markers);
  - `DATA_FLOW.md` (external services/privacy/egress inventory and stored
    data);
  - `RUNBOOK.md` (services, logs, Redis/migrations, backup/restore, updates,
    factory reset, diagnostics, troubleshooting, permissions);
  - `GLOSSARY.md` (EN/DE domain glossary with code identifiers);
  - `ECOSYSTEM.md` (26-repository organization overview);
  - `configuration-reference.md` generated from `configuration.properties`
    (418 keys in the current tree) with `tools/generate-config-reference.py`
    (redacts credential values; supports `--check`);
  - `ON_DEVICE_VERIFICATION.md` — `.deb` install/runtime checks on a Debian
    Bookworm systemd test device, issues found/fixed, and the created test
    device;
  - `VM_VERIFICATION.md` and `tools/vm/eblocker-vm.sh` — persistent KVM Debian
    Bookworm verification VM with real `eblocker-network-tools` 2.4.4,
    `eblocker-coredns` 0.9-3 and `eblocker-squid` 7.2-2 packages, helper
    start/stop/status/SSH/console commands, offline fallback license and HTTPS
    setup, and Playwright E2E results (21/21); final integrated package state
    and completed verification summary;
  - `VM_IMAGE.md`, `VM_LATEST_BUILD_VERIFICATION.md` and
    `tools/vm/build-vm-image.sh` — reproducible distributable eBlocker KVM
    image build from Debian 12 `genericcloud` and the local signed APT
    repository: temporary cloud-init build VM, cloud-init/netplan/SSH purge,
    final HTTPS APT source (`https://10.0.17.138/eblocker` with local CA; the
    ZeroSSL `apt-eblocker.clawsucht.eu` endpoint also remains functional),
    first-boot keystore-secret unit (no baked-in keystore/JWT/SSL secrets),
    cleanup and factory reset, qcow2/VDI/VMDK conversion, `qemu-img check`
    and `SHA256SUMS`. Latest built images:
    `eblocker-vm-4.2.0.20261221103325-amd64.{qcow2,vdi,vmdk}` (Splash update
    `b1508685`; see `docs/VM_LATEST_BUILD_VERIFICATION.md` and
    `artifacts/README.md` for artifacts and verification evidence);
  - `VM_LIFECYCLE_VERIFICATION.md`/`VM_LIFECYCLE_FIXES.md`,
    `VM_UPNP_VERIFICATION.md`/`VM_UPNP_FIXES.md`,
    `VM_BROWSER_VERIFICATION.md`/`VM_BROWSER_FIXES.md`,
    `VM_UI_F6_FIXES.md`, `VM_BACKUP_SECURITY_FIXES.md` and
    `tools/vm/upnp-lab.sh`, `tools/vm/visual-check.mjs` — KVM lifecycle
    (backup/restore, factory reset, password reset, PBKDF2), authenticated
    backup security v6/F5/F6, TAP/bridge router UPnP + LAN-client lab and
    browser/iframe/first-run/UI-F6 verification, findings, fixes and residual
    follow-ups;
  - `LOCAL_LICENSE.md` (cloud-free local FAMLFT license default, cloud
    opt-in, UI behavior, verification) and `APT_SERVER.md` (self-hosted
    signed APT repository, gpgv, jdeb version alignment, APT upgrade
    verification);
  - `SECURITY_AUDIT.md` (fixed/partial/remaining findings, no secret
    values) and `UI_MIGRATION.md` (Vue 3/Vite/TypeScript plan);
  - ADRs `0000`–`0017` covering EUPL/Squid boundary, Guice lifecycle,
    RestExpress/ICAP/Jetty stack, Redis/migrations, AngularJS→Vue direction,
    Squid fork cadence, Maven auth/no committed secrets, security baseline,
    dashboard ownership/keystore secrets, Cling/jUPnP and MapDB migration,
    token revocation/Java 17 runtime, removal of legacy keystore passwords,
    authenticated configuration backups v6 (ADR-0015), cloud-free local
    license/self-hosted APT (ADR-0016), and backup v7/F4 (ADR-0017).
- **Filter lists in the distributable VM image and automatic refresh
  (2026-12-19):** `eblocker-lists` ships free public lists only. The former
  API-key/proprietary filters (BPjM, MalwarePatrol, URLhaus) and the unused
  SquidBlacklist credential provider were removed from the active build and
  package (14 builtin parental-control/ads/trackers/malware metadata entries,
  no BPjM filter files). Added pattern lists: EasyList, EasyPrivacy, EasyList
  Germany, Fanboy Cookie Monster, DuckDuckGo Tracker Radar, uBlock Origin
  filters plus AdGuard Base, AdGuard German, AdGuard Annoyances, uBlock Origin
  Badware risks (new builtin pattern group id 7 "Malware & Badware",
  category MALWARE) and Privacy. HaGeZi lists are integrated in their
  eBlocker-ready formats: Multi PRO and TIF Mini adblock lists as pattern
  lists (groups id 3 and id 7) and Multi PRO onlydomains in the DNS
  ads/trackers lists; HaGeZi NSFW, Gambling mini, Anti-Piracy and TIF Mini
  cover the parental/malware DNS lists. Added free DNS/domain sources:
  Phishing Army, BlocklistProject (phishing, scam), Spam404, Disconnect.me
  (Advertising in ads; Analytics, FingerprintingInvasive/General,
  Cryptomining and Social in trackers), public PhishTank, and free malware
  URL feeds OpenPhish and DigitalSide Threat-Intel
  (`malware-urls.json` ~78k entries). The stale static justdomains lists
  (last updated 2022), legacy umbrella snapshots, the separate pop-up-ads
  domain list (99.6% contained in Multi PRO) and Peter Lowe's list (82%
  covered by Multi PRO) were removed. Current build
  `4.1.2.20261221033032` with lists
  `eblocker-lists 3.1.0~daily+20261221033125`. The local signed APT repository
  syncs the latest GitHub release automatically every 15 minutes
  (`tools/apt-server/sync-github-releases.sh`), and a daily GitHub Actions
  `lists-release.yml` workflow builds and publishes fresh lists. The rebuilt
  VM image (`eblocker-vm-4.1.2.20261221033032-amd64.{qcow2,vdi,vmdk}`) uses
  `https://10.0.17.138/eblocker` (local CA, no public-DNS/OPNsense hairpin),
  while the ZeroSSL `https://apt-eblocker.clawsucht.eu/eblocker` path remains
  verified as well. See `docs/VM_IMAGE.md`, `docs/VM_LATEST_BUILD_VERIFICATION.md`,
  `docs/APT_SERVER.md` and `workflows/lists/README.md`.
- Community files: `CONTRIBUTING.md`, `SECURITY.md`, issue templates
  (`.github/ISSUE_TEMPLATE/bug_report.yml`,
  `feature_request.yml`), `.github/PULL_REQUEST_TEMPLATE.md`, and a
  commented `.github/CODEOWNERS` placeholder.
- Expanded `eblocker-icapserver/readme.md` module documentation.
- New configuration keys `http.trusted.proxies` (trusted reverse proxies for
  `X-Forwarded-For`), `icap.decompression.max.bytes` (decompressed response
  size limit, default 32 MiB), and `registration.cloud.enabled` (default
  `false`: cloud-free local FAMLFT license mode; explicit `true` restores
  cloud registration/licensing). Configuration reference now has 418 keys.
- Self-hosted signed APT repository tooling `tools/apt-server/`
  (`setup-server.sh`, `publish.sh`, `configure-client.sh`; RSA-4096 signing
  key outside the repo, container `eblocker-apt-server` on
  `127.0.0.1:18090`, gpgv-verified `InRelease`/`Release.gpg`, sha256-checked
  pool). `docs/APT_SERVER.md`.
- **Raspberry Pi image: optional root SSH login and USB Ethernet (2026-12-21):**
  `tools/rpi/build-rpi-image.sh` accepts optional
  `EBLOCKER_RPI_ROOT_PASSWORD`. When non-empty, `openssh-server` stays
  installed, `/etc/ssh/sshd_config` and
  `/etc/ssh/sshd_config.d/10-eblocker-root.conf` enable `PermitRootLogin yes`,
  `PasswordAuthentication yes` and `UsePAM yes`, `ssh.service` is enabled
  (port 22, `ssh.socket` disabled), root is unlocked and the password is
  written via `chpasswd` stdin after factory reset/post-reset cleanup (never
  logged, in argv, files or evidence), `/etc/ssh/ssh_host_*` are removed during
  finalization and the enabled `eblocker-firstboot-sshkeys.service` runs
  `ssh-keygen -A` on first boot; empty keeps the default locked-root/no-SSH
  image. `firmware-realtek`/`iproute2` and the new executable
  `tools/rpi/eblocker-usb-ethernet` plus enabled
  `eblocker-usb-ethernet.service` map USB Ethernet adapters to `eth0` at boot
  (boot-time sysfs detection excluding onboard `smsc95xx`/`lan78xx`, bounded
  udev wait, onboard `eth0` swapped to the adapter's old name and left down,
  rollback on errors); verification checks firmware/modules/no blacklists and
  the unit/helper, and root SSH mode checks `sshd -t`/`-T`, active root shadow
  hash and no baked-in host keys. `docs/RASPBERRY_PI_IMAGE.md` documents the
  mode, security notes and USB Ethernet/hotplug limits. The script changes
  were verified with `bash -n`, `shellcheck`, `--help`/`--check`,
  fake-sysfs/mock-ip host tests and `git diff --check`; the final image build
  using this mode is recorded in the Raspberry Pi final image entry below.
- **Multiarch release workflow (amd64 + arm64, 2026-12-21):**
  `.github/workflows/release.yml` now builds and publishes native packages for
  both architectures: the `coredns` job builds `eblocker-coredns` `amd64` and
  `arm64` on the host (Go version from `subprojects/eblocker-coredns/go.mod`,
  `make clean` between runs), the existing `native` job builds the amd64
  `eblocker-network-tools`/`eblocker-squid` packages plus the single
  `Architecture: all` `eblocker-squid-common` package in a Debian 12
  container, and the new `native-arm64` job (timeout 360 minutes) runs
  `workflows/eblocker/build-external-arm64.sh` on `ubuntu-latest` to build
  arm64 `eblocker-network-tools` and `eblocker-squid` in a temporary Debian 12
  bookworm arm64 chroot via `qemu-debootstrap`/`qemu-user`/`binfmt_misc`,
  installing Build-Depends with `mk-build-deps` and copying only the `_arm64`
  `.deb` files. The helper checks root/tools/keyring/binfmt, sets up
  `policy-rc.d`, APT timeouts and `resolv.conf`, mounts
  `/proc`/`/sys`/`/dev`/`/dev/pts`, uses a curl-backed wget shim for
  debootstrap, cleans up the chroot via trap, supports `--help`/`--check` and
  verifies `Package`/`Version`/`Architecture: arm64` and canonical filenames.
  The publish job now waits for `native-arm64`, requires exactly 12 `.deb`
  assets (six `_all` packages and both `amd64`/`arm64` variants of coredns,
  network-tools and squid), rejects duplicate package/architecture pairs and
  unexpected files, writes `SHA256SUMS` and publishes the combined amd64+arm64
  release bundle (updating existing releases with the full set; no duplicate
  `eblocker-squid-common`). `docs/GITHUB_ACTIONS.md`, `docs/APT_SERVER.md` and
  `workflows/README.md` document the jobs, arm64 chroot method, expected Squid
  duration/360-minute timeout and local helper usage. Initially verified
  locally with `bash -n`, `shellcheck`, YAML parsing and helper
  `--help`/`--check` (no workflow run in that batch); the follow-up GitHub
  Actions release run succeeded: `Verify` run `50734446715` green, release
  `v4.1.2` published 12 `.deb` assets + `SHA256SUMS`, and the signed APT
  repository now has `binary-amd64` and `binary-arm64` indexes with 9 packages
  each (`Architectures: amd64 arm64`).
- **Raspberry Pi / ARM64 image build tooling (2026-12-21):**
  `tools/rpi/build-rpi-image.sh` builds a Raspberry Pi Imager compatible
  eBlocker image (`eblocker-rpi-<icapserver-version>-arm64.img.xz` +
  `SHA256SUMS`) from Raspberry Pi OS Lite 64-bit Bookworm (2025-05-13,
  SHA-256 `62d025b9bc7ca0e1facfec74ae56ac13978b6745c58177f081d39fbb8041ed45`).
  The script uses a `qemu-user` arm64 chroot with safe systemctl/sysctl/power
  wrappers, installs the `Architecture: all` application packages plus
  arm64-native `eblocker-coredns` `0.9-4`, `eblocker-network-tools` `2.4.4`
  and `eblocker-squid` `7.2-2` (never amd64 fallback; missing packages abort),
  reshapes networking to `ifupdown`/`eth0` with the eBlocker link-local
  aliases, installs the local APT LAN CA/keyring and final HTTPS source,
  configures the first-boot keystore and lists-version units, runs the real
  `factory_reset` offline with an intercepted no-op `poweroff`, verifies the
  image tree, checks ext4/FAT32 offline, compresses with `xz` and writes
  checksums; the base `.img.xz` is never modified. `docs/RASPBERRY_PI_IMAGE.md`
  documents prerequisites, build flow, output/Imager usage, verification and
  limits. Phase-1 mechanics were verified in the workspace; the final
  production image build was subsequently completed and verified with the real
  arm64 packages and multiarch APT index (see final image entry below). The
  GitHub release workflow arm64 package build was added in the follow-up
  multiarch release workflow entry above.
- **Raspberry Pi final image (2026-12-21, build `4.1.2.20261221033032`):**
  final distributable image
  `/var/lib/eblocker-vm/images/rpi/eblocker-rpi-4.1.2.20261221033032-arm64.img.xz`
  (`1,041,176,020` bytes / 992.9 MiB), SHA-256
  `078fae82b9faf5b7ad0d4548c634fc5a130e6586c751ecaa584e46f65fcc9509`
  (`SHA256SUMS` verified); base Raspberry Pi OS Lite 64-bit Bookworm
  2025-05-13 unchanged (`62d025b9bc7ca0e1facfec74ae56ac13978b6745c58177f081d39fbb8041ed45`).
  Contains the 9 eBlocker packages: application/UI/baseconfig/certificate
  validator `4.1.2.20261221033032`, `eblocker-lists`
  `3.1.0~daily+20261221033125`, `eblocker-squid-common` `7.2-2` (`all`), plus
  arm64-native `eblocker-squid` `7.2-2`, `eblocker-coredns` `0.9-4` and
  `eblocker-network-tools` `2.4.4`; no amd64. Built with root SSH mode active
  via `EBLOCKER_RPI_ROOT_PASSWORD` (password not documented/stored): active root
  shadow hash, `sshd_config`/`10-eblocker-root.conf` with
  `PermitRootLogin yes`/`PasswordAuthentication yes`/`UsePAM yes` and port 22,
  `ssh.service` enabled, `ssh.socket` disabled,
  `eblocker-firstboot-sshkeys.service` enabled, no host keys in the image; real
  SSH login test in a throwaway chroot copy succeeded (correct password
  accepted, wrong rejected). USB Ethernet includes `firmware-realtek`
  (`rtl8153a-2.fw`), USB net modules for both kernels, no blacklists,
  `/usr/lib/eblocker/eblocker-usb-ethernet` + enabled
  `eblocker-usb-ethernet.service` (USB NIC becomes `eth0`, onboard becomes
  `eth1`, Pi Zero automatic; hotplug limits documented). Verification 0 errors;
  `e2fsck`/`fsck.vfat`/`xz -t`/`sha256sum` OK; chroot APT: 9 eBlocker
  installed == candidate, 209 base OS updates available (0 eBlocker) not
  applied; no hardware boot. Evidence:
  `/var/lib/eblocker-vm/evidence/hardening-20261221/rpi/final-root-ssh/REPORT.md`;
  docs `docs/RASPBERRY_PI_IMAGE.md`.
- **Raspberry Pi 4 hardware verification (2026-12-21):** the final image
  (build `4.1.2.20261221033032`) passed **47/47** target checks on a Raspberry
  Pi 4 Model B Rev. 1.4 (8 GB, arm64, kernel `6.12.25+rpt-rpi-v8`): Realtek
  `r8152` USB 2.5GbE adapter became `eth0` (`192.168.50.131/24`) with onboard
  `bcmgenet` on `eth1` down and `eblocker-usb-ethernet.service` active; root
  SSH password login worked with first-boot host keys; HTTPS/SSL via API
  (Root-CA fingerprint documented in the report, certificate SAN
  `192.168.50.131`, 5 SPAs HTTP+HTTPS 200); UI navigation 38/38, E2E 20/1/0,
  license/update EN/DE (209 base/0 eBlocker updates), #410/#414/#411/#445,
  Pause/Resume, SafeRichText; ICAP matrix #516 10/10, M1 4/4, D1 8/8, Pattern
  14/14 and CoreDNS HTTPS/SVCB NOERROR without `alpn=h3` before/after reboot;
  backup v7 and APT installed==candidate; real reboot SSH 44.5 s, HTTP/HTTPS
  143.5 s, persistence complete, 0 failed/NRestarts/OOM. No real LAN-client
  traffic/other Pi models tested (limits in the report). Evidence:
  `/var/lib/eblocker-vm/evidence/pi4-4.1.2.20261221033032/REPORT.md`.
- **VM image, APT and multiarch release — build `4.1.2.20261221033032`
  (2026-12-21):** new `eblocker-vm-4.1.2.20261221033032-amd64.{qcow2,vdi,vmdk}`
  images (9 GiB virtual, `qemu-img check` and `sha256sum -c` OK): qcow2
  `1,335,164,928` B SHA-256 `e78ab15b0d11fc4606f2abbbc6b5d3311152681897fe0894722d015c1c190f13`,
  VDI `3,144,716,800` B `cf7f5f6fc2e9a61817716e31eca32b7eb705c25103112f0f949b914d920a4f81`,
  VMDK `1,302,155,776` B `568a28305307c9d70ef82736751360ee79b98c32935cee31807908027ddcfdc8`;
  lists `3.1.0~daily+20261221033125`, `eblocker-coredns` `0.9-4`; includes the
  hardening PRs #495–#516 and issue fixes/tests #399, #410, #414, #411, #445,
  #405, #104, #393. VM 106 update verification passed **78/78** checks
  (UI updater, reboot 27.0 s, CoreDNS #399, system parameters #410, DNS test
  #414, sort #411, unique names #445, #516, UI 38/38, E2E 20/1/0, M1 4/4,
  D1 24/24, Pattern 14/14, backup v7, APT; evidence
  `/var/lib/eblocker-vm/evidence/new-build-4.1.2.20261221033032/vm106/REPORT.md`).
  Fresh-overlay verification completed **PASS** on a 4 GB overlay: 21/21
  first boot, 20/20 post-reboot, E2E 21/21 before/after reboot, navigation
  38/38, blocked 12/12, functional 6/6, M1 4/4, D1 24/24, Pattern 14/14,
  #516 10/10 before/after reboot, backup v7 PASS, APT installed==candidate and
  empty dist-upgrade, real reboot (QGA 23.3 s, HTTP 79.1 s, HTTPS 126.6 s,
  core ready 127.0 s), 0 failed units/OOM/NRestarts; evidence
  `/var/lib/eblocker-vm/evidence/new-build-4.1.2.20261221033032/fresh-overlay/REPORT.md`.
  The multiarch release assets and signed APT repository sync for this build
  are recorded in the multiarch release workflow entry above; previous
  `20261220045224` images were removed.
  See `docs/VM_IMAGE.md`, `docs/VM_LATEST_BUILD_VERIFICATION.md`,
  `docs/APT_SERVER.md` and `artifacts/README.md`.

### Changed

- **UI release/splash message on eBlockerOS 4.2.0 (2026-12-21):**
  Settings splash screen (card/toolbar/menu, DE/EN) and the controlbar
  message-center release-notes message now show the eBlockerOS 4.2.0
  highlights (`lang-settings-de/en.json`, `lang-shared-de/en.json`); both
  release-notes links point to the GitHub release
  `https://github.com/shedowe19/eblocker/releases/tag/v4.2.0`. UI tests were
  updated accordingly (`settings-app-auth.spec.ts`,
  `controlbar-messages-pause.spec.ts`); app packages were rebuilt as
  `4.2.0.20261221103325`, and GitHub release `v4.2.0` assets and the
  multiarch APT repository were updated. Verified on Pi 4 (`091835 -> 103325`,
  23/23) and by UI tests/Verify `50781302841`.
- **Multiarch APT tooling (amd64 + arm64, 2026-12-21):**
  `tools/apt-server/publish.sh` accepts space- or comma-separated
  `EBLOCKER_APT_ARCH` (default `amd64 arm64`; single-architecture values keep
  the previous behavior), builds `dists/stable/main/binary-amd64/Packages` and
  `binary-arm64/Packages` (+ `Packages.gz`) with `Architecture: all` packages
  in every index, validates per-index duplicates, pool/index coverage and
  `Release` `Architectures`, keeps existing signing/`gpgv`/fingerprint behavior
  and `EBLOCKER_APT_KEEP_OLD`. `tools/apt-server/sync-github-releases.sh` now
  accepts `all|amd64|arm64` assets, rejects duplicate
  `(package, architecture)` pairs, merges by `(package, architecture)` so
  same-named amd64/arm64 packages coexist and lists-only releases keep native
  packages, verifies SHA-256 for all assets including the `~` -> `.` alias, and
  writes state schema 2 with `architecture` per package (schema 1 is read
  backward-compatibly). `setup-server.sh` defaults to `amd64 arm64`;
  `install-github-sync-cron.sh` records `EBLOCKER_APT_ARCH` in the sync config.
  Tests cover multiarch publish and sync. The follow-up release workflow builds
  `eblocker-coredns` `0.9-4`, `eblocker-network-tools` `2.4.4`,
  `eblocker-squid` `7.2-2` (amd64 and arm64) and `eblocker-squid-common`
  `7.2-2` plus the application packages as `Architecture: all` (see the
  multiarch release workflow entry above).
- **Major dependency refresh (2026-12-19):** JUnit Jupiter `5.14.5 -> 6.1.3`,
  Jakarta `jaxb-impl` `2.3.9 -> 4.0.10`, Jakarta `jaxws-ri`
  `2.3.7 -> 4.0.5` with `javax.xml.ws.Holder -> jakarta.xml.ws.Holder` in
  nine tests, Syntaxe `0.4.10 -> 1.0`, MockServer
  `5.15.0 -> 9.4.1` (and the standalone `eblocker-lists` test dependency
  `3.10.4 -> 9.4.1` to match Netty 4.2), plexus-utils `3.7.0 -> 4.3.0`,
  sonar-maven-plugin `3.11.0.3922 -> 5.9.0.7382`,
  maven-project-info-reports-plugin `2.9 -> 3.9.0`, and aligned
  netty-tcnative classifier dependencies to `2.0.87.Final`. UI:
  vue `3.5.47 -> 3.5.48`, `@types/node` `24.19.5 -> 26.6.12`,
  playwright-core `1.61.1 -> 1.66.1`, TypeScript `7.1.2`
  (`@typescript/native` alias, with `@typescript/typescript6` under the
  `typescript` alias because vue-tsc 3.4.3 still needs the TypeScript 6
  API); removed deprecated `baseUrl` from `tsconfig.json` and declared
  `moment/locale/*`. `SettingsServiceTest` pins `Locale.US` for its
  locale-display assertion. Full backend suite: 2317 tests, 0 failures,
  6 skipped; certificate-validator: 73 tests, 0 failures; UI typecheck,
  462 Vitest tests, build and `npm audit` (0 vulnerabilities) pass;
  `eblocker-lists` compiles and its 109 unit tests pass.
- **Build/runtime target:** JDK 21 build/test toolchain with Java 17
  bytecode (`java.release=17` in `eblocker-parent`), because the Debian
  Bookworm packages run on OpenJDK 17 via `default-jre-headless`; `unzip`
  added as an `eblocker-icapserver` package dependency for the postinst
  registration-truststore migration. Node `v24.24.0` and
  `frontend-maven-plugin` 2.0.2 with `npm ci --no-audit --no-fund` (UI),
  jdeb 1.15, exec-maven-plugin 3.8.0, updated Maven plugin/dependency
  versions (SLF4J 2.0.20, Log4j SLF4J 2 binding, Jackson 2.23.x,
  BouncyCastle 1.87, Guava 33.8, JUnit 5.14/Mockito 5.25, etc.).
- **Backend dependency upgrades:** Netty `4.1.84.Final -> 4.1.142.Final`
  (with aligned tcnative test deps), java-jwt `2.2.0 -> 4.6.2`, Guice
  `5.0.1 -> 7.0.0` with `javax.inject -> jakarta.inject`, Jersey
  `2.26 -> 4.0.3` with `javax.ws.rs -> jakarta.ws.rs`, Jedis
  `2.9.0 -> 8.1.0` + jedis-mock `1.1.15 -> 1.1.22`, and
  `DatatypeConverter` replaced by JDK `HexFormat` (direct `jaxb-impl`
  dependency removed). Full backend suite after second wave: 2124 tests,
  0 failures, 6 skipped; cert-validator: 65 tests green.
- **HTTP server / RestExpress removed:** replaced the `org.eblocker:restexpress`
  fork with embedded Jetty `12.1.16` and the in-house
  `org.eblocker.server.http.web` layer (Request/Response/Route/WebServer,
  preprocessors/postprocessors, JSON serializer, exception mapping, 404/405,
  413 limit, raw responses, dynamic HTTPS connector add/swap/remove). All
  controllers/processors were migrated to the new API with preserved
  behavior; 27 new HTTP-layer tests. Full backend suite: **2151 tests,
  0 failures, 6 skipped**; `eblocker-icapserver/target/lib` contains no
  RestExpress jars. ADR-0009.
- **Security wave 3:** persistent JWT signing key at
  `/opt/eblocker-icap/keys/jwt-signing.key` (0600, generated on first start,
  corrupt file rotates, unwritable path falls back to ephemeral key); Tor
  control switched from a static password literal to Debian cookie auth
  (`CookieAuthentication 1`, `/run/tor-instances/eblocker/control.authcookie`,
  `icapd` added to `_tor-eblocker` group); HTTP security headers
  (`Permissions-Policy`, `nosniff`, HTTPS-only HSTS, Referrer-Policy) on
  static/API responses and strict CSP for Vue `/setup/`, `/advice/` and `/controlbar/`;
  dashboard route ownership flags extended to all `{deviceId}`/`{userId}`
  routes with JSON-body/`"me"` handling (9 additional routes protected).
  ADR-0010. Final backend suite after wave 3/libs: **2172 tests, 0 failures,
  6 skipped**; Vue: 124 Vitest tests; legacy Karma: 233 tests. After wave 4:
  backend **2217 tests** (0 failures, 6 skipped), certificate-validator
  **70 tests**, dashboard migration Vue **212 tests** (22 files), Karma
  **143 tests**.
- **Settings migration & AngularJS removal:** `settings` admin console migrated
  from AngularJS to Vue 3 + Vite + TypeScript (`src-vue/settings`: 63 views,
  39 dialogs, all auth/login/logout/reset, activation/license, system,
  devices, users/parental control, filters, SSL/trusted apps, Tor/VPN, DNS,
  network, mobile/OpenVPN, doctor, splash/standby/pending/print routes; 220
  new Vitest tests, 432 total). Legacy `settings`/shared AngularJS sources,
  Gulp/Browserify/Babel/Karma/JSHint/JSCS configs and AngularJS/jQuery/
  Express dependencies removed; `eblocker-ui/pom.xml` simplified to `npm ci`
  + `npm run build:vue`; static image copy step added. Settings downloads use
  Authorization headers (no JWT in URLs); settings CSP added server-side.
  `npm audit`: **0 findings** via npm `overrides` (editorconfig 4.0.3,
  glob 15.0.8, minimatch 11.0.18; legacy 209 findings eliminated, remaining
  5 moderate dev-chain findings resolved). Legacy OpenVPN `generateDownloadUrl`
  endpoint (JWT in query) removed; dashboard now downloads configs via
  `downloadClientConf` with Authorization header + blob download.
- **Security wave 6:** server-side JWT revocation epoch persisted in Redis
  (`token_revocation_epoch`, claim `tv`, `TokenRevocationService`) triggered
  by admin password set/remove/reset completion and backup restore of a
  password hash; legacy tokens without `tv` are rejected after revocation.
  `AppContext.CONSOLE` restricted to `adminconsole.*`, `admindashboard.*` and
  `dashboard.*` routes. Dashboard metadata narrowed: `/api/dashboard/users`
  hides `birthday`; VPN profiles are sanitized for non-admin contexts and
  `DASHBOARD` VPN status hides mapped port/external address/port-forwarding
  mode; per-profile VPN device lists/errors are filtered for dashboard
  tokens. System and Squid-error tokens remain exempt from revocation.
  Backend suite: **2241 tests, 0 failures, 6 skipped**; certificate-validator
  **70 tests**; UI **432 Vitest tests**; `npm audit` 0. ADR-0013.
- **On-device verification (Debian Bookworm):** packaged `.deb`s installed
  and upgraded/reinstalled in a systemd test container with Redis, Tor,
  environment simulator and dummy ecosystem packages; created and renamed a
  simulated test device (ARP pub/sub), enabled CA/HTTPS, verified services,
  SPA assets/headers/HSTS, JWT persistence across restart, token revocation
  in Redis, dashboard narrowing, keystore permissions, MapDB stats and Tor
  cookie connection. Found and fixed three integration defects: Java 21
  bytecode on Bookworm Java 17 (`java.release=17`, runtime dependency
  `default-jre-headless`), missing `unzip` dependency for truststore
  migration, and quoted Tor cookie authentication
  (`AUTHENTICATE "<hex>"` → unquoted `AUTHENTICATE <hex>`). Details in
  `docs/ON_DEVICE_VERIFICATION.md`.
- **JUnit 4 → JUnit 5 migration:** converted 344 backend test files to JUnit 5
  Jupiter (145 `expected` exceptions → `assertThrows`, timeouts → `@Timeout`,
  ExpectedException/TemporaryFolder rules → `assertThrows`/`@TempDir`, Mockito
  runners → `MockitoExtension`, message-first assertions reordered, etc.).
  Removed JUnit 4/Vintage from POMs and Surefire config; `eblocker-parent`
  consolidated the inherited build settings from `eblocker-top:2.4.20`
  directly (self-contained parent, since Maven cannot remove the inherited
  vintage plugin dependency). No tests dropped/skipped: backend **2217 tests,
  0 failures, 6 skipped**; certificate-validator **70 tests, 0 failures**;
  JUnit 4 API references in backend tests: 0.
- **Dependency replacements:** Cling `2.1.2` → jUPnP `4.0.0`
  (`org.jupnp`, `org.jupnp.support`, `org.jupnp.transport.jetty12` aligned
  with Jetty 12.1.16); MapDB `1.0.9` → MapDB `3.1.0` for blocked-domain
  statistics (legacy MapDB 1 file is recreated fresh once, resetting stats;
  loader/service API migrated and tested). No Cling or MapDB 1.0.9 jars
  remain. ADR-0011.
- **UI cleanup/updates:** AngularJS 1.8.3, angular-translate 2.19.1,
  express 4.22.3, body-parser 1.20.6, morgan 1.12.1, serve-favicon 2.5.1,
  ajv 8.20.0, moment 2.31.0, jQuery 3.8.0, jQuery UI 1.14.2, lodash 4.18.1;
  removed `angular-bootstrap`, Bower files, unused devDependencies and the
  unused `sample` SPA; `package.json` now EUPL-1.2 / version 4.2.0; legacy
  Karma suite 299 tests green; `npm audit` reduced from 209 to 176/177
  findings (remaining in legacy dev toolchain/AngularJS ecosystem).
- **Vue 3/Vite pilot:** `setup` and `advice` SPAs migrated from AngularJS to
  Vue 3 + Vite + TypeScript (`eblocker-ui/src-vue/`) with shared typed API/
  session, i18n formatter, hash routing, idle/system-status and hardened
  postMessage utilities; Vite builds integrated into Gulp/Maven/`.deb`
  (`build/setup`, `build/advice`); legacy setup/advice sources removed;
  62 Vitest tests added, legacy Karma suite reduced to 293 tests. `npm test`
  runs Vitest then Karma; Maven runs Gulp then `npm run build:vue`.
- **Controlbar migration:** `controlbar` SPA migrated from AngularJS to
  Vue 3 + Vite + TypeScript (`eblocker-ui/src-vue/controlbar/`) with parity
  for all 13 entries/menus/dialogs, pagination/online-time logic, Tor/VPN
  flows, PIN/user handling, pause handoff, messages, hardened postMessage
  close and responsive CSS; 62 new Vitest tests (124 total across Vue apps),
  legacy controlbar sources removed and Karma reduced to 233 tests. Legacy
  bugs fixed (scoped document listeners, promise rejection/cache clearing,
  NO_SSL persistence, guard clauses, `noopener noreferrer`, focus/keyboard
  dialogs). Vite build/Maven/deb integration includes `build/controlbar`.
- **Dashboard migration:** `dashboard` SPA migrated from AngularJS to Vue 3
  + Vite + TypeScript (`eblocker-ui/src-vue/dashboard/`) with all routes
  (`/main`, remote `/main/:deviceId`, `/console`, `/action`, `/mobileSetup`,
  `/httpsguide`, `/logout`, `/redirect/...`, `/blocked/...` and subviews),
  all 20 cards incl. drag/columns/collapse/polling, ADMINDASHBOARD
  login/logout/renewal, device selection/remote handling, issue dialogs,
  wizards, blocker/redirect pages, Chart.js 4 rendering, i18n EN/DE,
  in-memory JWT (admin re-auth after reload), sanitized rich text/validated
  iframes and dashboard CSP. 88 new Vitest tests (212 total); legacy
  dashboard sources removed and Karma reduced to 143 tests.
- **Security wave 4:** dashboard profile/global ownership checks
  (`DashboardAccessService`, `VERIFY_PROFILE_ID`/`VERIFY_PROFILE_UPDATE`,
  requesting-device/Tor/SSL/parent-child flags, `DENY_CHILD_ACCESS` enforced,
  global VPN status set/delete and total-stats delete moved to
  `admindashboard.*`, `/summary/whitelist/*` moved from public to dashboard,
  renewal-route name fix); per-install keystore secrets
  (`keystore-secrets.properties` 0640 `icapd:proxy`, postinst
  `migrate-keystore-secrets` rekeys JKS transactionally with keytool env
  passwords, registration truststore rekeyed copy, CA backup PEM
  export/legacy JKS import). ADR-0012.
- **Legacy keystore passwords removed from shipped config/runtime:** removed
  `ca.keystore.password`, `icapserver.keystore.password`,
  `parentalControl.redirect.keyStore.password`,
  `registration.truststore.password` from `configuration.properties` and
  `validator.pin.trustStore.password` from
  `certificate-validator.properties` (417 config keys); `KeystoreSecrets` in
  both modules, `ConfigurableModule` and `CertificateValidatorApp` now require
  a valid complete `keystore-secrets.properties`/migrated truststore and fail
  with an actionable error instead of falling back to shared passwords.
  `migrate-keystore-secrets` retains migration-only legacy constants to rekey
  pre-existing JKS files transactionally, persists secrets before JKS
  replacement (crash-safe/idempotent, per-group rollback, no secrets in
  argv/logs, non-zero exit on incomplete groups); dev helper
  `tools/setup-dev-keystore-secrets.sh` and README local-dev setup documented.
  Old raw-JKS HTTPS-key backups require explicit local
  `ca.keystore.legacy.password`. Backend suite: **2247 tests, 0 failures,
  6 skipped**; certificate-validator **73 tests** (70 baseline + 3 new),
  0 failures. Verified on Bookworm container: fresh install, legacy-JKS
  upgrade state and idempotent reinstall. ADR-0014.
- **Playwright browser smoke/E2E suite:** new `eblocker-ui/e2e/` suite using
  `playwright-core` (no browser download) with `npm run test:e2e` and
  `npm run test:e2e:test-device` (enters the Docker network namespace for
  `X-Forwarded-For` device attribution and SNI). 21 tests cover all five SPAs
  over HTTP and HTTPS (assets, titles, rendered content, no console/page
  errors), strict CSP/security headers/HSTS, JWT `tv`/revocation, token
  context boundaries, dashboard metadata narrowing and authenticated admin
  pages (license, devices with `Test Device`, filter, system, system status).
  Run against `eblocker-test-device`: **21/21 passed**.
- **Test-device license activation and offline fallback fix:** activated the
  built-in offline fallback license on `eblocker-test-device` (`FAMLFT`,
  features `WOL/BAS/PRO/FAM`; `setupRequired=false`, admin password disabled,
  token epoch 2, test device preserved) using a temporary `my.eblocker.org`
  host override and `POST /api/adminconsole/registration`
  (`fallbackRegistration:true`); hosts restored afterwards. Admin pages were
  verified in German with zero browser errors. Fixed the settings activation
  wizard to send the backend's `fallbackRegistration` JSON field instead of
  `fallback`; added 2 Vitest tests (settings activation) -> **434 at that
  stage, 443 tests in 34 files at the next stage; final suite 454 tests in
  35 files**, `typecheck:vue` and `build:vue` green, `npm audit` 0.
- **UI security/a11y:** pause JWT removed from dashboard URLs (one-time
  localStorage handoff), diagnostics/recorder downloads use authenticated
  `$http` blob downloads, `postMessage` targets narrowed (and setup/
  controlbar-inlay validate origin/source), zoom-blocking viewport settings
  removed, image `alt` text and explicit button types added.
- CI Verify workflow runs on JDK 21 + Node 24 with `./mvnw`, copies
  `settings.xml.example` and uses `GITHUB_TOKEN` (`MAVEN_GITHUB_TOKEN`
  fallback); release workflow validates tag vs POM version, collects `.deb`
  assets, generates CycloneDX SBOM + SHA256SUMS, attests provenance, deploys
  Maven artifacts and uploads release assets *(verify workflow runs)*.
- README rewritten for prerequisites, Maven GitHub Packages auth, backend +
  UI build/test commands, Debian Bookworm/`CHROME_BIN` notes, local dev
  setup, and updated troubleshooting/reset recipes.
- `eblocker-icapserver` packaging: binary resources (e.g. `*.jks`) copied
  with ISO-8859-1 filtering; obsolete/broken dependency declarations removed
  as part of the Java 21 update; `icapserver`/`certvalidator` service units
  add explicit start/stop timeouts.
- Debian maintainer scripts hardened (`set -e`, idempotent user/group,
  dpkg-divert and logrotate setup, `systemctl daemon-reload`, iptables rules
  backup, guarded redis-cli calls).
- **KVM verification lifecycle/UPnP/browser findings and fixes:** verification
  on disposable clones and dedicated labs (evidence under
  `/var/lib/eblocker-vm/evidence/{lifecycle,lifecycle-fix,upnp,upnp-fix,ui,ui-fix,final}/`)
  found and closed:
  - factory-reset recovery F1/F2/F7 (`factory_reset` preserving
    `registration-truststore.jks` via `clear-ssl-keystores`; `0644` network
    files in `apply_network_configuration`/`DnsConfiguration`/reset; robust
    advised-nameserver fallback to gateway/`127.0.0.1`; serial-console reset
    markers);
  - UPnP rejected-delete identity check, `WARN` failure logging and
    `UserService` listener `CopyOnWriteArrayList` race;
  - UI F2 cross-site iframe Pause handoff via origin/source-checked
    `postMessage`, F3 offline fallback license display (`OK_UNREGISTERED`/
    `FAMLFT`) and F5 blocked-page search gap;
  - backup/restore round-trip, password reset across a real reboot and
    PBKDF2 latency on throttled 1-vCPU clones were verified; residual
    findings F3 (unsigned backup), F4 (existing passwordless-restore
    semantics), F5 (backup API 500s) and F6 (session 500 unknown device IP)
    and UI mobile F6 polish were documented at that stage; F3/F5/F6/UI-F6
    were fixed in later integration and F4/SEC-30 in backup v7 (ADR-0017).
  Suites at that stage: **2255 backend tests, 0 failures, 6 skipped**;
  certificate-validator: **73 tests, 0 failures**; UI: **443 Vitest tests in
  34 files** (typecheck, build, `npm audit` 0); Playwright E2E: **21/21**;
  final integrated build: 2283 backend / 454 UI in 35 files.
- **First integration build and main-VM upgrade (superseded by
  `4.1.2.20261218161713`):** clean package build
  `4.1.2.20261218144426` produced all four app `.deb`s (Java 17 class major
  61; `eblocker-icapserver` 50,158,052 bytes, SHA-256
  `72cbcc08…f1df2`; UI bundle contains pause/offline-license/blocked-page
  fixes). The four app packages and updated `/var/lib/eblocker-vm/debs/SHA256SUMS`
  were copied to the VM host; the persistent main VM was upgraded via
  `apt-get install --reinstall` with all 10 units active/0 failed, HTTP/HTTPS
  `/settings/` 200, `setupRequired=false`, fallback `FAMLFT`, admin password
  disabled, token epoch 2, `VM Test Device` preserved, and
  keystore-secrets/JKS/CA/JWT/systemkey hashes unchanged. Playwright E2E
  passed **21/21** against the updated main VM and a focused Playwright
  fallback-license check on `/setup/` and `/settings/#!/home/license` passed
  with no console/page/asset errors. Evidence:
  `/var/lib/eblocker-vm/evidence/final/`.
- **Final integrated build with authenticated backups and UI-F6:**
  clean package build `4.1.2.20261218161713` (Java 17 class major 61) combines
  the backup-security backend fixes (F3/F5/F6) with UI-F6 mobile polish and
  backup-dialog changes; all four app `.deb`s and `/var/lib/eblocker-vm/debs/SHA256SUMS`
  were updated. Suites: **2283 backend tests** (0 failures, 6 skipped),
  **73 certificate-validator tests**, **454 UI Vitest tests in 35 files**
  (typecheck, build, `npm audit` 0), **Playwright E2E 21/21**. Live clone
  verification: **65/65 API checks** and **37/37 Playwright UI checks**
  (export password, v6 password mandatory with `includeKeys=false`, valid v6
  restore, tampered v6 EN/DE integrity message, legacy warning/confirmation/
  verify, F6 unknown-IP executeReset 401 and enable/disable 200). The
  persistent main VM was upgraded via `apt-get install --reinstall` without
  stopping/re-provisioning: all 10 units active/0 failed, HTTP/HTTPS
  `/settings/` and `/setup/` 200, `setupRequired=false`, fallback `FAMLFT`,
  admin password disabled, token epoch 2, `VM Test Device` preserved,
  secrets/JKS/CA/JWT/license hashes unchanged, 20 new UI assets (combined
  SHA-256 `283ce93e4498bb2c105b79bd25397fafb7458043b4e6143b11341401b3d141a6`),
  E2E **21/21** and focused fallback-license check passed. Evidence:
  `/var/lib/eblocker-vm/evidence/{backup-security,final-open-points}/`; docs
  `VM_BACKUP_SECURITY_FIXES.md`, `VM_UI_F6_FIXES.md`, ADR-0015.
- **Final integration with cloud-free local license, backup v7/F4 and local
  APT:** final clean build `4.1.2.20261218170058` (Java 17 class major 61)
  combines local FAMLFT license mode, backup format v7/F4 restore semantics,
  UI local-license/local-update changes, jdeb version alignment and UI-F6.
  jdeb control `Version` now equals filename version and APT version for all
  four app `.deb`s (`4.1.2.20261218170058`; `publish.sh` validates metadata
  instead of rewriting versions). The four packages and updated
  `/var/lib/eblocker-vm/debs/SHA256SUMS` were published via
  `tools/apt-server/publish.sh` (gpgv-verified, pool bytes match SHA256SUMS,
  container healthy on 18090, port 18080 free). The persistent main VM was
  upgraded with normal APT (`apt-get update && apt-get install -y` of the four
  packages, exit 0): installed versions `4.1.2.20261218170058`, all 10 units
  active/0 failed, HTTP/HTTPS `/settings/` and `/setup/` 200,
  `setupRequired=false`, localMode true, `OK_UNREGISTERED`/`FAMLFT`, update
  status enabled, password disabled, token epoch 2, `VM Test Device`
  preserved, keystore-secrets/JKS/CA/JWT/license hashes unchanged;
  `apt-get --just-print dist-upgrade` 0 upgraded. Suites: **2314 backend
  tests** (0 failures, 6 skipped), **73 certificate-validator tests**, **462
  UI Vitest tests in 35 files** (typecheck/build, `npm audit` 0), **Playwright
  E2E 21/21**, focused main-VM license/update UI 18/18. Fresh KVM clone:
  cloud domains mapped to `127.0.0.1` + registration/ProductInfo/license
  files removed -> auto-provisioned `OK_UNREGISTERED`/`FAMLFT`/localMode,
  no cloud/license-server journal entries, no license files recreated, UI
  18/18 EN + 18/18 DE, v7/F4 API 63/63 and v7 backup UI 15/15, APT client
  configure/download (SHA-256 match)/upgrade/idempotent dist-upgrade. Evidence:
  `/var/lib/eblocker-vm/evidence/final-all/`; docs `LOCAL_LICENSE.md`,
  `APT_SERVER.md`, ADR-0016/0017.
- **UI-driven update flow verified end-to-end (test-only build):** a clean
  build from unchanged HEAD `c0ee3e62` produced test packages
  `4.1.2.20261218172423` (class major 61, control versions == filenames), which
  were temporarily published with the 4 external packages to the local APT
  repository (candidates 172423, gpgv OK). On a fresh KVM clone at installed
  `4.1.2.20261218170058`, the Settings update page (`/settings/#!/home/update`)
  showed OS 4.1.2, local license and automatic updates enabled; **Check now**
  returned the four updateable app packages (`eblocker-baseconfig`,
  `-certificate-validator`, `-icapserver`, `-ui`) and UI showed **Update now** +
  `4 updates available`; confirming **Start update** started
  `eblocker-updater.service`, whose logs show `apt-get update` from
  `http://10.0.2.2:18090/eblocker` and `dist-upgrade` upgrading all four
  packages (install log 3706 bytes, errors log 0 bytes). The icapserver
  postinst created `/run/reboot-required`; `eblocker-reboot.service` rebooted
  the VM (boot ID `2811481d…` → `6a56c962…`, HTTP downtime 25.73 s). After
  reboot all four packages were `4.1.2.20261218172423`, `--just-print
  dist-upgrade` reported 0 upgraded, `/run/reboot-required` was absent,
  `eblocker-updater`/`eblocker-reboot` inactive, all other units active/0
  failed, HTTP/HTTPS 200, local license/`OK_UNREGISTERED`/`FAMLFT`/localMode
  and `VM Test Device` preserved, passwordRequired=false, epoch 2, all
  secret/JKS/CA/JWT/truststore hashes byte-identical, icapserver journal clean
  of errors/warnings/cloud calls; post-reboot UI **Check now** showed
  `No updates available` (16/16 checks, no console/CSP/page errors) and clone
  Playwright E2E passed 21/21. The APT repository was reset to
  `/var/lib/eblocker-vm/debs` (final candidates `4.1.2.20261218170058`, 8
  packages, gpgv OK, pool matches SHA256SUMS); main VM `apt-get update` +
  `--just-print dist-upgrade` reported 0 upgraded with state/units unchanged.
  Clone, overlay, tunnel and `/var/lib/eblocker-vm/update-test` were removed;
  evidence `/var/lib/eblocker-vm/evidence/update-flow/`. The test build is not
  a release; final remains `4.1.2.20261218170058` (tests 2314/73/462/21).
- **Local APT server directory listing:** added persistent
  `tools/apt-server/nginx.conf` (mounted read-only at
  `/etc/nginx/conf.d/default.conf` by `setup-server.sh`; validated/readable
  check, `EBLOCKER_APT_NGINX_CONF` override). Root `/` returns `302 /eblocker/`
  and `/eblocker` returns `301 /eblocker/`; `/eblocker/` serves an HTML
  autoindex listing (`charset utf-8`, `autoindex_exact_size off`,
  `autoindex_localtime on`, `absolute_redirect off` for correct relative
  redirects behind ports/reverse proxies) with `dists/`, `pool/`,
  `eblocker-apt.asc`, `eblocker-apt.gpg`; all other paths return 404 (no
  "Welcome to nginx" page, nothing outside the repository exposed). Verified
  direct on `127.0.0.1:18090` and `10.0.17.83:18090`, via reverse proxy
  `https://apt-eblocker.clawsucht.eu/` (temporary `/etc/hosts` entry,
  removed afterwards) including isolated `apt-get update`/simulated install of
  `eblocker-ui 4.1.2.20261218170058`, on the main VM (`InRelease` 200,
  `apt-get update`, candidate/installed final, 0 dist-upgrade), and by a
  repeated idempotent `setup-server.sh` run (`0.0.0.0:18090`, healthy, repo
  unchanged: 8 packages, gpgv OK, candidates `4.1.2.20261218170058`). Evidence:
  `/var/lib/eblocker-vm/evidence/apt-server/26`–`34-*`.

### Fixed

- **HTTPS certificate generation for long hostnames (2026-12-21):**
  `PKI.getSubjectDN` now caps the subject commonName at the RFC 5280
  `ub-common-name` limit of 64 characters (BouncyCastle counts UTF-16 code
  units; truncation avoids splitting surrogate pairs), while the SAN
  extension retains the full hostname. This prevents
  `IllegalArgumentException: commonName length ... exceeds RFC 5280
  ub-common-name (64)` and TLS handshake failures for SNI names longer than
  64 characters (observed on Raspberry Pi 4 for
  `86aa...minerva.devices.a2z.com`); `eblocker-crypto` remains version
  `2.9.8` with new regression tests in `PKITest` and
  `GeneratingKeyManagerTest`.
- **Image builds with 4.2.0 (2026-12-21):**
  - `tools/rpi/build-rpi-image.sh` temporarily sets
    `update_initramfs=no` in the chroot's
    `/etc/initramfs-tools/update-initramfs.conf` during package
    installation/upgrades (qemu-user `mkinitramfs` with `MODULES=dep` cannot
    determine the root block device), restores the stock
    `update_initramfs=yes` file before finalization, and verifies that the
    final image has `update_initramfs=yes`, an empty
    `/etc/initramfs-tools/conf.d` and no wrapper residue; the base initramfs
    files remain unchanged.
  - `tools/vm/build-vm-image.sh` stops `icapserver` and `certvalidator` and
    waits for them to become inactive before removing the per-install
    keystore/JWT secrets in finalization, preventing a still-starting
    `icapserver` from recreating `jwt-signing.key` after cleanup and leaking
    it into the finalized image; the offline absence check remains enforced.
- **eBlocker updater non-interactive conffile handling (2026-12-21):**
  `eblocker-icapserver/src/main/package/bin/install-eblocker-updates.sh` now
  runs the real `apt-get -y dist-upgrade` with
  `-o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold`
  (same options as the image builds and `recover-eblocker-updates.sh`),
  preventing an aborted unattended base-OS update at a dpkg conffile prompt
  (observed on the Pi 4 with 209 base updates at `initramfs.conf`). The guard
  refusing removal of `eblocker-icapserver`/`eblocker-ui` remains before the
  upgrade; `updates-check.sh` (`--just-print`) and `updates-download.sh`
  (`--download-only`) do not unpack/configure and are unchanged. Regression
  test: `tests/updater/test-install-eblocker-updates.sh`; documented in
  `docs/RUNBOOK.md`.
- **Upstream issue/PR backlog and UI HTML rendering (2026-12-20, build
  `4.1.2.20261220045224`):**
  - Custom-list hardening (PRs #471–#476): EasyList option/empty/wildcard
    guards, host/ACL/URL parser validation, `BlockerListValidator`, staged
    fail-closed updates with size caps and rollback, serialized update tasks,
    and custom pattern format changes with cache/metadata rollback.
  - Network/filter/proxy fixes: conditional Squid reloads for unchanged
    device/SSL ACLs (#467/#468, PRs #477/#478), JDK spawn-helper FORK flag
    (#459, PR #480), ARP spoofing suppressed before registration (#455),
    IPv6 disabled-device MAC bypass (#484, PR #485), CA cache clear on SSL
    init after CA rollover (#402), IPv4/IPv6 activity pruning separated
    (#336), disabled/unknown-session fail-open (#502, PR #502), null-MAC
    guards (PR #508), ICAP connect/I/O timeouts (PR #494 partial, no
    fail-open bypass), zstd stripping for HTML (#401, selective PR #515),
    32 MiB ICAP/decompression limits (#342), CSP rules from custom pattern
    lists (#169), scriptlet name validation/failure isolation (PR #492
    guards), request/transaction error isolation (PR #503 core), queue-loop
    resilience (PR #496), Redis pub/sub/Zeroconf guards (PR #498), streaming
    HTTP downloads/timeouts (PR #500), HTTPS CA-installation detection
    (PR #514), custom-list/runtime diagnostics (PR #479), warning-page list
    attribution (PR #486 + Vue UI).
  - UI/state fixes: user custom-domain filter cleanup (#423), ATA reset
    (#279), trusted-app conflict message and details reset (#255/#457), DHCP
    multi-IPv4 warning (#422), IPv6 DNS server dialog (#322), IPv6 dashboard
    warning (#365), WebRTC indirect token replacement (#243), OPTIONS 405
    log suppression (#295), auto-login redirect after idle timeout (#415
    partial), Mobile backup DynDNS host restore (#482/PR #482), manual
    recording temp-rule payload/DTO (#371), dashboard error view for unknown
    client IP (#406), and safe `SafeRichText` rendering of all HTML-bearing
    settings translations and help dialogs (About/License, HTTPS status/
    failures, update/backup/shutdown/standby dialogs) without `v-html`.
  - Release `v4.1.2` rebuilt (tag -> `dd85d5b`), GitHub release assets and
    signed APT repo synchronized (both local-CA `https://10.0.17.138` and
    ZeroSSL `apt-eblocker.clawsucht.eu` paths 200/verified), and new VM image
    `4.1.2.20261220045224` built and verified on a fresh 4 GB overlay
    (21/21 first boot, E2E 21/21 before/after reboot, 38/38 routes, 12/12
    blocked pages, HTML rendering fix, APT/TLS, memory, 0 OOM).
- **Malware/tracker pattern overblocking (D1):** `EasyListLineNormalizer`
  now rejects rules with modifiers the eBlocker parser cannot evaluate
  (`ipaddress=`, `to=`, `denyallow=`, `header=`, `method=`, unknown `=`
  options) and patternless/global `*$document` rules; the parser/normalizer
  and list validator ignore empty/whitespace lines. Previously uBlock
  Badware/Privacy rules like `*$doc,ipaddress=...` or blank lines became
  match-all document/contains filters and caused the async learner to block
  normal sites as malware/trackers after ~90-120 s. EASYLIST built-in
  pattern groups were version-bumped (id 0 v2, 3 v4, 4 v3, 5 v2, 6 v3,
  7 v3) so existing caches reload. The absent BPjM list is now logged at
  debug instead of warn.
- **Dynamic icapserver heap (RAM + filter lists):**
  `/opt/eblocker-icap/bin/eblocker-icapserver.sh` now derives the JVM heap
  from `/proc/meminfo` and the total size of the pattern lists in
  `/opt/eblocker-icap/conf/easylist/*.txt`:
  `max(512 MB, 400 MB + 80 MB per list MB)`, capped at 60% of RAM with a
  warning. The full public list set (~19 MB, incl. HaGeZi Multi PRO and
  TIF Mini) gets 1920 MB on a 4 GB system instead of the previous 981 MB;
  the 2 GiB harness default is below the memory requirement of this full
  list set (kernel/Java OOM), so verification uses 4 GB VM memory (VM 106
  already has 4 GB). Memory check on a fresh 4 GB overlay: 0 Java/kernel
  OOM, 0 restarts, peak RSS ~2.2 GB, >=1.1 GB MemAvailable under load. `IcapserverMemorySettingsTest` covers 2/4/8 GB,
  small/large lists, fallbacks and JVM options.
- **First-boot malware filter init (M1):** `MalwareFilterService` now ignores
  `checkUpdate()` calls from the update scheduler before `@SubSystemInit`
  has loaded the enabled flag and created the ipsets, and serializes
  init/update/enable operations. Previously the scheduler could consume the
  initial update while `enabled` was still false, leaving the malware URL
  map and ipset empty on first boot until a manual toggle.
- **Resilient list downloads:** `DefaultHttpClient` retries transient HTTP
  statuses (404, 408, 429, 5xx) up to four attempts with backoff and sends
  `Cache-Control: no-cache`/`Pragma: no-cache`, so a transient PhishTank 404
  no longer fails a fresh list/release build; 401/403 still fail immediately.
- **CI flake `MobileConnectionCheckTaskTest`:** tear down now awaits the Netty
  event-loop shutdown futures so the next test no longer binds the fixed
  TCP/UDP port while the previous listener is still closing (intermittent
  `SocketException: Connection reset` in `testConnectionTestFailure`).
- **Large encrypted filter caches failed to load with Jackson 2.16:**
  `eblocker-crypto 2.9.8` (dependency bump in `eblocker-parent`; local
  `eblocker-crypto` commit `fe4bb98`) configures
  `JSONCryptoHandler`'s mapper with a raised
  `StreamReadConstraints.maxStringLength`, so encrypted EasyList/EasyPrivacy
  filter caches (>20 MB base64 `v` string, e.g. 43 MB/39 MB) decrypt and load
  instead of logging `failed to load` with `StreamConstraintsException` and
  re-parsing all lists for ~2 minutes on every boot. Verified with a new
  >20 MB payload test in `JSONCryptoHandlerTest` (crypto 54 tests),
  `FilterManagerTest` (8 tests) and on-image cache reload (0 `failed to
  load`, `FilterManager/init` ~1.7 s cache load on VM 106 / 27.6 s on the
  3 GiB QEMU image test).

- Removed committed Maven `settings.xml` with PAT and `.mvn/maven.config`
  (`-s settings.xml`); credentials are supplied via environment variables
  and `settings.xml.example`. **Operational follow-up:** revoke the old PAT
  and consider history cleanup (see ADR-0007 / SECURITY.md).
- Hardened `/opt/eblocker-icap/keys` packaging: top-level 0750
  `icapd:proxy`, `keys/ssl` 2750 setgid `icapd:proxy`, `keys/mobile*` 0700
  `icapd:icapd`, direct secret files normalized to 0600 by postinst;
  `icapserver` `UMask=0027`, `certvalidator` `UMask=0077`; `certvalidatord`
  added to `proxy` (Squid/certvalidator access verified in package layout;
  verify on real appliance after upgrade).
- `/recorder/results/csv` now requires an admin-console token instead of
  being publicly routed.
- Static UI responses now include `X-Content-Type-Options: nosniff` and
  `X-Frame-Options: SAMEORIGIN` (omitted for framed `controlbar/` and
  `advice/` paths); `Referrer-Policy: same-origin` retained.
- Certificate validator: SSRF-safe OCSP/CRL URL policy (HTTP(S) + public
  addresses only, private ranges rejected), redirects disabled, bounded CRL
  16 MiB / OCSP 1 MiB responses, and validation cache keyed by the full
  certificate chain.
- Tor control cookie authentication now sends unquoted `AUTHENTICATE <hex>`
  (previously quoted hex was rejected by Tor with `515 Wrong length on
  authentication cookie`); verified on a packaged Bookworm device.
- Packaged services run on Debian Bookworm's OpenJDK 17: bytecode compiles
  with `--release 17` (build toolchain remains JDK 21), packages depend on
  `default-jre-headless`, and `unzip` is declared for the postinst
  registration-truststore migration.
- Bearer tokens issued before an admin password change, reset or password
  restore are rejected (`401 error.token.invalid`) via a persisted Redis
  revocation epoch (`tv` claim).
- Factory reset no longer deletes the per-install
  `registration-truststore.jks`; `/etc/resolv.conf`/`/etc/network/interfaces`
  are restored/installed `0644`; an unreadable/empty nameserver list falls
  back to the gateway or `127.0.0.1` instead of `IndexOutOfBoundsException`;
  reset progress is visible on serial consoles (F1/F2/F7).
- UPnP `DeletePortMapping` failures are no longer treated as success due to
  object identity comparison, are logged at `WARN`, and `UserService`
  listener notifications no longer risk `ConcurrentModificationException`.
- UI cross-site iframe Pause handoff works with partitioned storage via a
  same-origin `postMessage` handshake; offline fallback `OK_UNREGISTERED`/
  `FAMLFT` licenses render correctly in setup/admin (EN/DE); blocked-page
  search sits below the card without the large empty gap (UI F2/F3/F5).
- **Backup API error handling (F5):** export requires a non-empty password
  and `passwordRequired=true`; malformed/empty/truncated uploads,
  unsupported versions, bad/missing passwords, integrity failures and
  unsigned legacy archives map to HTTP 400 with specific error keys instead
  of HTTP 500; real I/O errors remain 500.
- **Unknown device-IP session handling (F6):** password reset/execute and
  enable/disable use the HTTP request IP via
  `ControllerUtils.getRequestIPAddress` instead of throwing for unknown
  session/device IPs after a restore cleared device IPs; `SecurityService`
  rate-limit/event handling is null-safe.
- **UI-F6 mobile polish and backup-dialog contract:** advice mobile heading
  wrap, settings header wrapping, 44 px touch targets and mobile CLS
  (0.1146→0, clipped titles 4→0, small targets 71→0); export dialogs always
  require a verified password; signed (v6/v7) import keeps the password
  mandatory even with `includeKeys=false`; legacy backups show a
  warning/confirmation before `allowUnsigned=true`; new EN/DE messages for
  `password_required`, `invalid_password`, `integrity_failed` and
  `unsigned_backup`.
- **Cloud-free local FAMLFT license and updates without cloud/license
  certificate:** default `registration.cloud.enabled=false`,
  `LocalLicenseService`/controller auto-provision `OK_UNREGISTERED` +
  `ProductInfo` `FAMLFT` (`WOL,BAS,PRO,FAM`) with `setupRequired=false` and
  no cloud registration/TOS/product/availability/upgrade/upsell/revocation
  calls; `DeviceRegistrationLicenseStateImpl.checkCertificate()` returns OK
  locally; `DebianUpdater` accepts `OK_UNREGISTERED`/runs without
  `license.{cert,key}`; update scripts guard missing license files (and pass
  shellcheck); UI shows local license (LicensePage/Setup LicenseStatus/
  ActivationView/UpdatePage/NotLicensedView) without activation, reset or
  upsell actions. Verified on fresh clone with cloud domains mapped to
  `127.0.0.1` and main VM via APT (ADR-0016).
- **Backup v7/F4 and UI:** export format v7 uses random-salt
  PBKDF2-HmacSHA256 (120,000 iterations, 32-byte salt) with domain-separated
  auth/encryption keys, AES-256-GCM per value (12-byte IV, 128-bit tag) and
  manifest-bound `Backup-Auth-*`/`Backup-Encryption-*` metadata; v6 remains
  readable, legacy v1–v5 still needs explicit `allowUnsigned=true`.
  Passwordless-backup restore now deletes the current admin password and
  always revokes tokens (epoch advances); v7 export/verify/import and error
  messages verified in API/UI (63/63 API + 15/15 Playwright checks; ADR-0017).
- **jdeb control versions aligned with build-qualified filenames:**
  `eblocker-parent` defines `build.timestamp=${maven.build.timestamp}` and all
  four control templates use `Version: [[version]].[[build.timestamp]]`;
  clean builds produce `dpkg-deb -f Version` == filename version ==
  `4.1.2.<timestamp>`. `publish.sh` validates this invariant and no longer
  rewrites `Packages` versions; `eblocker-icapserver` dependency
  `eblocker-certificate-validator (>= 1.10)` still satisfied.

### Security

- **Password reset boot proof:** reset tokens now store the kernel boot ID
  (`BootIdProvider`, `/proc/sys/kernel/random/boot_id`); `executeReset`
  rejects same-boot or legacy/no-boot-ID tokens with
  `error.password.reset.reboot.required` until the device has rebooted.
  Auto-update pause/restore, 15-minute expiry and `cancelReset` behavior are
  preserved. *Caveat:* fallback boot ID is a process-start UUID when the
  kernel file is unreadable, so a service restart could satisfy the check on
  such systems *(verify on target hardware)*.
- **Password/PIN hashing upgraded:** PBKDF2-HMAC-SHA256 with 600,000
  iterations, 32-byte salt/key, versioned encoding and constant-time
  comparison; legacy PBKDF2-HMAC-SHA1 (3 iterations) hashes still verify and
  are transparently rehashed after successful admin login or PIN check
  *(verify login/PIN latency on slow hardware)*.
- **Authenticated configuration backups (v6, F3):** backup format v6 adds
  `Backup-Auth-*` manifest metadata and an HMAC-SHA256 over canonical
  manifest attributes plus all archive entries in order, using a key derived
  with PBKDF2WithHmacSHA256 (120,000 iterations, random 32-byte salt) and a
  key-check to distinguish wrong password from tampering. Verification runs
  before any provider; tampered entries/manifest return 400
  `integrity_failed`, wrong/missing password returns 400
  `invalid_password`/`password_required`; v6 always requires a password
  (also with `includeKeys=false`, which skips key providers via `null`
  `CryptoService` and preserves key/CA hashes). Legacy v1–v5 backups are
  rejected by default (`unsigned_backup`) and accepted only with explicit
  `allowUnsigned=true` (WARN log + UI confirmation); legacy archives carrying
  auth attributes are rejected (`integrity_failed`). Design: ADR-0015,
  `VM_BACKUP_SECURITY_FIXES.md`. (SEC-30 and F4, open at the v6 stage, are
  fixed in backup v7/F4 below.)
- **Backup format v7 and F4 restore semantics (SEC-30/SEC-24):** export now
  writes `eBlocker-Backup-Version: 7` with `Backup-Auth-*` (HmacSHA256,
  PBKDF2WithHmacSHA256, 120,000 iterations, random 32-byte salt, 32-byte MAC,
  key-check) and `Backup-Encryption-*` (`AES-256-GCM`, same KDF/iterations/
  salt) metadata; `BackupCryptoService` encrypts each provider value with a
  fresh 12-byte IV and 128-bit GCM tag; HMAC covers canonical manifest
  including encryption metadata and all entries; auth/encryption keys are
  domain-separated HMAC-SHA256 outputs. v6 archives remain readable via the
  v6/CryptoService path; legacy v1–v5 requires explicit `allowUnsigned=true`.
  `GeneralSettingsBackupProvider.restoreBackup()` deletes the console
  password when the backup has no password hash and calls `revokeAll()`
  unconditionally, so restoring a passwordless backup clears the admin
  password and invalidates all tokens (live clone epoch 3→4→5, password
  cleared, old token 401, fresh token tv=5). Design: ADR-0017,
  `VM_BACKUP_SECURITY_FIXES.md` §6.
- **Cloud registration/license dependency removed in default mode
  (SEC-31):** local FAMLFT mode is default (`registration.cloud.enabled=false`),
  auto-provisions fresh/reset devices, skips all cloud registration/TOS/
  product/availability/upgrade/upsell/revocation calls and license-certificate
  checks, allows updates without `license.{cert,key}`, and adds the signed
  local APT repository (no license certificate; `InRelease` gpgv-verified).
  Explicit cloud opt-in remains; Mobile/DynDNS/Doctor are the only remaining
  cloud touchpoints. Design: ADR-0016, `LOCAL_LICENSE.md`, `APT_SERVER.md`.
- **Client-IP spoofing fixed:** `X-Forwarded-For` is honored only when the
  direct peer is in `http.trusted.proxies` (default `127.0.0.0/8, ::1`);
  otherwise the socket address is used. Covers login penalty, dashboard
  authorization and audit IPs.
- **Token log leakage fixed:** `SecurityProcessor` no longer logs
  `Authorization` header values at debug level.
- **Decompression DoS bounded:** ICAP response decompression is capped by
  `icap.decompression.max.bytes` (default 16 MiB).
- **Remaining risk tracked in `docs/SECURITY_AUDIT.md`:** legacy raw-JKS
  backup restore requiring explicit local legacy password, legacy
  `allowUnsigned=true` opt-in for unauthenticated v1–v5 backups, explicit cloud
  opt-in and remaining cloud touchpoints Mobile/DynDNS/Doctor, legacy
  long-lived Squid-error/system tokens (exempt from revocation), accepted
  global dashboard metadata, production APT transport/key protection, fork
  maintenance, and diagnostics privacy. F3/F4/F5/F6, UI-F6, SEC-30 (v7
  AES-256-GCM/random-salt KDF) and SEC-31 (cloud-free local license/APT) were
  fixed and live-verified (SEC-23/24/25/26/29/30/31); only external
  CI/hardware/PAT/full-UI-updater items remain. **No secret values are
  included in this changelog or docs.**

### Removed

- Committed `settings.xml` and `.mvn/maven.config` from the repository tree
  (old PAT must be revoked externally).
- API-key/proprietary filter integrations BPjM (list id 14, `bpjm.properties`,
  `download-bpjm` build step, `*.ebpjm` packaging), MalwarePatrol (list id 15,
  downloader/provider registration) and URLhaus from the active `eblocker-lists`
  build; unused `squidblacklists.properties` credential provider. Legacy source
  classes/tests remain dormant where not removed.
- Removed obsolete `deployPackage.yml`, `codeql.yml`, `dependency-review.yml`
  and `osv-scanner.yml` GitHub workflows (replaced by self-contained
  `verify.yml`/`release.yml`/`lists-release.yml`; GHAS-only scans can be
  restored if available).

## [4.1.2] — baseline

Baseline release state before the modernization/phase-1 work (as recorded
in the Maven POMs and `README.md`/docs at the start of this effort). Earlier
release history is not reconstructed in this file.

- Java 11 / Node 16 / jdeb 1.3 build baseline; backend + UI + certificate
  validator + baseconfig modules at version `4.1.2`.
- UI: AngularJS 1.8.2 SPAs (dashboard, settings, setup, controlbar, advice,
  sample) with Gulp/Browserify/Karma.
- Existing documentation: root `README.md`, `eblocker-ui/README.md`,
  minimal `eblocker-icapserver/readme.md`, `LICENSE.md` (EUPL-1.2).
- Existing CI workflows (`verify.yml`, `deployPackage.yml`) built on Java
  11; prior `settings.xml`/`.mvn/maven.config` contained committed
  credentials (removed in 4.2.0).
