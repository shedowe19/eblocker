# Design: Diagnostics Report Privacy Profiles and Anonymization Verification (#102 / #103)

Date: 2026-12-31
Status: Draft for approval
Issues: #102 (privacy profiles, file list and preview before download), #103 (anonymization verification in the extracted archive)
Base: `main` = `202701ce` (4.6.14 + PR #104)
Related: `docs/RUNBOOK.md` §7, `docs/DATA_FLOW.md` §10 "Diagnostics bundle"

## Intent and why

The diagnostics report is eBlockerOS's main troubleshooting artifact. Today one
click on "Generate Report" runs a collect script and silently downloads a ZIP
that can contain the admin's client IP, the full network configuration, device
inventory, DHCP leases, registration status, firewall rules, `/etc/eblocker-device.properties`
and up to 10,000 raw journal lines. The only privacy control is a sentence in
the UI that the report "may contain private data" — the user cannot see what
is inside before it lands on disk, and cannot choose a reduced or anonymized
variant.

The reporter's NG concept separates two concerns that are currently conflated:
**scope** (which data is collected) and **anonymization** (how identifying
values are replaced). Issue #102 asks for three presets built on that split —
Kurzbericht (default), Support with consistent replacement names, and a local
detail analysis with an explicit warning — plus a file list and preview before
any download. Issue #103 is the integration gate: synthetic markers for IPv4,
IPv6, MAC, names, DNS targets, URLs and free-text logs must be absent from the
extracted archives of all profiles, and tokens, credentials and private keys
must be excluded in every mode — including the local detail analysis.

This document is design-only. No product code is changed by the PR that
introduces it.

## Goals

- Make **Kurzbericht** the default: minimal scope, aggregate (non-identifying)
  output, suitable for forum posts.
- Offer **Support**: extended scope with consistent per-report replacement names
  (`device-1`, `ip-1`, `host-1`, …) across all entries, still never containing
  secrets.
- Keep **Lokale Detailanalyse** available for deep local debugging with an
  explicit warning; full raw data except secrets, never auto-uploaded.
- Show **file list, size, profile, redaction summary and safe preview snippets**
  before download; download only on explicit confirmation; cancel is free and
  leaves nothing behind.
- Implement scope and anonymization as **orthogonal axes** so profiles are
  presets, not special-cased code paths.
- Guarantee **secret exclusion in every profile** (tokens, passwords, bearer
  tokens, JWTs, private keys, VPN/system secrets) with a fail-closed guard.
- Verify all of this with an **independent marker scanner** over the extracted
  ZIP of every profile in CI, plus preview-scan and secret-pattern checks
  (#103).
- Preserve the current guarantees: local generation only, admin-authenticated
  endpoints, no telemetry, no automatic transmission to eBlocker or anywhere
  else.

## Non-goals

- No upload, transfer or support-ticket integration of any kind. "Support"
  names a profile, not a transmission channel.
- No change to which logs the system writes or to log retention generally.
- No client-side redaction as the security boundary; the browser only renders
  what the server already redacted (client-side redaction would be bypassable
  and untestable from the archive scan).
- No redesign of the Doctor, Events page, backup or Developer tools; this
  design only adds an optional link later if the maintainer wants one.
- No "customer data" or legal-basis assessment; the profiles are technical
  data-minimization controls. Whether a user may share a Support report with a
  third party stays their decision.
- No NG concept document exists in the repository; this design proposes the
  concrete profile semantics and lists what must be confirmed (see Open
  questions).

## Current state (verified on `main` `202701ce`)

### Generation and download path

1. UI `DiagnosticsPage.vue` renders one button. Click → `createDiagnosticsReport()`
   (`eblocker-ui/src-vue/settings/components/pages/DiagnosticsPage.vue:29-60`)
   immediately calls `ctx.diagnostics.startReportGeneration()` and polls
   `getReportStatus()` every second; on `FINISHED` it calls `downloadReport()`
   automatically (`:44-46`), which downloads via
   `ctx.fileDownload.download(ctx.diagnostics.downloadPath, 'diagnostics-report.zip')`
   (`:24-27`). There is no profile selection, no file list, no preview, no
   confirmation and no cancel.
2. UI service `DiagnosticsService` (`eblocker-ui/src-vue/settings/services/system.ts:27-28,102-123`)
   defines `POST /api/adminconsole/diagnostics/report`,
   `GET /api/adminconsole/diagnostics/report` (status) and
   `GET /api/adminconsole/diagnostics/download` (ZIP).
3. Routes are registered in the admin console block
   (`eblocker-icapserver/src/main/java/org/eblocker/server/http/server/EblockerHttpsServer.java:1690-1704`),
   i.e. under admin console JWT authentication. There is no CSRF token scheme
   in this codebase (grep for `csrf`/`xsrf` in backend and settings UI is
   empty); requests carry the admin bearer token.
4. Controller `DiagnosticsReportController` passes
   `request.getRemoteAddress().getAddress().getHostAddress()` — the admin's
   client IP — into `startGeneration` (`DiagnosticsReportController.java:46-48`),
   returns the ZIP (`:51-63`) and the status enum (`:66-68`).
5. `DiagnosticsReportService` (`DiagnosticsReportService.java`):
   - single global `state` and a single output file
     (`diagnostics.report.file = eblocker-diagnostics-report.zip`, written under
     `tmpDir`, `:70,82`; config in
     `eblocker-icapserver/src/main/resources/configuration.properties:420-421`);
   - `startGeneration` refuses a second start while `PENDING`, creates an
     unmanaged temp directory `Files.createTempDirectory(null)` (`:102`), runs
     the report script with the **system token** and the **client IP**
     (`:125-138`), zips the script output plus `eblocker-system.log`,
     `events.log`, the Netty pool dump and `custom-list-diagnostics.tsv`
     (`:140-157`), then deletes the temp directory in `finally` (`:115-121`).
     The ZIP remains on disk until the next generation (`:101`).
   - `getCustomListDiagnostics()` (`:165-237`) already avoids exporting list
     content and file paths, but writes list **names**, update errors and
     **source host** (`URI.getHost()`, `:210-226`).
   - On read errors `addFile` writes the local file path and exception text into
     the ZIP entry (`:274-285`).
6. `scripts/diagnostics-report` (packaged at
   `eblocker-icapserver/src/main/package/scripts/diagnostics-report`, 271 lines)
   collects everything listed below and `chown`s the output to `icapd` (`:271`).

### Archive layout and sensitive content

All script entries land under `eblocker-diagnostics-report/` (prefix defined at
`DiagnosticsReportService.java:50-54`). Verified content (script lines from
`scripts/diagnostics-report`; Java lines from `DiagnosticsReportService.java`):

| Entry (under prefix) | Source | Sensitive content present today |
|---|---|---|
| `eblocker-status.log` | script `:31-238` | Date/uptime, **admin client IP** (`Created by: $CLIENT_IP`, `:38`), `systemctl status` lines, meminfo/df/timezone, network state, **`ifconfig eth0`** (`:77`), **`ip a`** (interface MACs, IPv4/IPv6 incl. link-local/EUI-64, `:79`), **`ip route`/`ip -6 route`** (`:82,85`), **last DHCP event** (`:88`), **gateway** (`:90`), **`/etc/resolv.conf` DNS servers/search domains** (`:74,92`), traceroute hops (`:95`), **network + IPv6 config JSON** (`/api/adminconsole/network`, `/network/ip6`, `:70-71,98-100`), updates status, **registration status** (`/registration`: state, `deviceId`, `deviceName`, license type/dates, `deviceRegisteredBy`, product info; `:111-116`), TLS enabled/root CA validity (`:123-129`), **anonymization settings**, Tor exit countries, DNT (`:144-160`), **`/etc/eblocker-device.properties`** (device identity/serial, `:169`), **`ls -lR /etc/openvpn/`** (`:174`), task stats/log JSON (`:177-182`), Squid/TLS-forwarder/QUIC/certvalidator/CoreDNS unit status (`:187,221-238`). |
| `devices.json` | script `:132-133` (`GET /devices`) | Device list: IDs (contain MAC), names, vendors, IPv4/IPv6 addresses, MAC, assigned/operating users, online state. |
| `dns-settings.json` | script `:136` (`redis-cli get DnsServerConfig`) | Resolver configs and names, `resolverConfigNameByIp`, local DNS records and zones, **filtered peers**, `accessDeniedIp`, VPN subnet. |
| `dns-state.json` | script `:137` (`EblockerDnsServerState`) | `enabled`, `resolverByDeviceId` map (device IDs → resolver). |
| `iptables.txt`, `ip6tables.txt` | script `:163-164` | Firewall rules with LAN IPs, MACs, subnets, interface names. |
| `last.txt` | script `:260` (`last -10`) | Local login **usernames**, TTYs and source IPs. |
| `dhcpd.leases` | script `:269` (copied) | Lease MAC, IP, hostname, client identifier. |
| `journal_catalog.log` | script `:241-242` | Last **10,000 journal lines**; free text with client IPs, device names, DNS names, URLs, MACs, kernel ifconfig/ARP lines. |
| `filter-runtime-status.txt`, `filter-service-warnings.log`, `dns-service-errors.log`, `known-filter-failures.log`, `known-application-failures.log` | script `:190-218` | Free-text excerpts (PID/JVM flags, service states, warning/error lines up to 2,000/1,000 lines) that can embed device names, domains, IPs. |
| `openvpn.log`, `certificate-validator.log`, update install/recover logs | script `:263-268` | Free-text logs; OpenVPN log can contain client names and connection endpoints. |
| `apt/term.log*`, `apt/history.log*`, `sysstat/sa??` | script `:245-257` | Package history, command lines, binary sysstat counters. |
| `network-packet-info.log` | script `:103` | Kernel counter names/values (low risk, no addresses expected). |
| `tasks-stats.json`, `tasks-log.json` | script `:177-182` | Task names, timings, error messages (may include URLs/domains). |
| `eblocker-system.log` | Java `:143` from `diagnostics.logfile.system` | Application log, free text: client IPs, device names, domains, URLs, MACs, tokens occasionally. |
| `events.log` | Java `:144,159-163` (`Event.toString()`, `Event.java:78-81`) | Event type, timestamp, **event details map** (usernames, file names, IPs in some events). |
| `netty-pool.txt` | Java `:145` | JVM allocator statistics (no personal data). |
| `custom-list-diagnostics.tsv` | Java `:146-154,165-237` | List counts/findings, **list names**, update errors, **source host**. |
| (none today) | — | No manifest, no README, no per-entry redaction metadata. |

### Sensitive data classes and where they appear

- **Admin client IP**: `eblocker-status.log` header (`scripts/diagnostics-report:38`),
  passed from `DiagnosticsReportController.java:47`.
- **IPv4/IPv6**: interface/route sections (`:69-100`), devices, DNS, iptables,
  DHCP leases, journal, `last.txt`, system/filter logs, events.
- **MAC / BSSID**: `ip a`, `iptables`, `dhcpd.leases`, devices, journal,
  device IDs in `dns-state.json`.
- **Hostnames / device names / domains / DNS targets**: devices, DNS config,
  DHCP leases, journal, logs, custom list source hosts.
- **SSID/BSSID**: not collected by the script today, but free-text logs
  (`wpa_supplicant`/NetworkManager lines in journal) and future report modules
  can contain them; #103 requires markers for them.
- **URLs / browsing-related domains**: journal and logs (Squid/DNS/ICAP
  warnings), events.
- **Usernames**: `last.txt`, device users, journal, apt logs.
- **Identifiers**: registration `deviceId`/`deviceName`/`deviceRegisteredBy`,
  serial/identity in `/etc/eblocker-device.properties`, device IDs, OpenVPN
  file names, custom list names.
- **Secrets**: the script receives a **system JWT** as argument 2
  (`scripts/diagnostics-report:26`, `DiagnosticsReportService.java:129`) and
  never writes it; no keys are copied today (`/etc/openvpn` is only listed).
  Logs can nevertheless contain bearer tokens, passwords, private keys or
  pre-shared keys from misconfigured services; those must be excluded in
  every profile.

### Tests today

- `DiagnosticsReportServiceTest.java:174-212` checks generation and that eight
  ZIP entries are created; `:89-166` checks that custom-list diagnostics omit
  list content; `:279-290` contains a text-only `readZipFile` helper.
- `DiagnosticsReportControllerTest.java:58-62` asserts the client IP is passed
  through.
- No test covers anonymization, profile scoping, preview, secret exclusion, or
  scans an extracted archive. No UI tests exist for `DiagnosticsPage.vue`.

### Current privacy posture

- No automatic upload or telemetry exists (`docs/DATA_FLOW.md:817-830`).
  Download is local, admin-authenticated, on demand.
- Default profile effectively equals "Lokale Detailanalyse" (raw), and it is
  downloaded with no preview.
- The only warning is static UI copy
  (`ADMINCONSOLE.REPORT.EXPLAIN_PART2` in `eblocker-ui/src/locale/lang-settings-en.json`).
- No redaction/anonymization utility exists for report content
  (`HostnameSanitizer.java` only sanitizes DHCP hostnames for display;
  `DeviceExportService.java` is a separate device CSV/XLSX export).

### Gaps versus #102 / #103 acceptance

| Acceptance item | Status on `main` | Gap |
|---|---|---|
| Kurzbericht as default | absent | No profile model; raw full report is generated |
| Support with consistent replacement names | absent | No anonymizer, no pseudonym registry |
| Local detail analysis with warning | absent | Raw report exists but has no warning or profile framing |
| File list and preview before download | absent | Auto-download on `FINISHED` (`DiagnosticsPage.vue:44-46`) |
| No automatic transmission | already satisfied | Must stay satisfied (tests + no new endpoints) |
| IPv6 in free text, interface output, owner fields (#103) | absent | No redaction at all |
| Markers for IPv4/IPv6/MAC/names/DNS/URLs/free logs in all profiles | absent | No fixtures, no harness |
| Tokens/credentials/private keys excluded in every mode | not guaranteed | Raw logs are copied verbatim |
| Automated scan of extracted ZIP | absent | `readZipFile` only; no marker scan |

### The missing "NG-Konzept"

The issue says "Das NG-Konzept trennt Umfang und Anonymisierung." No such
document is in the repository (`docs/`, `evidence/`, git history searched by
triage). Its separation of scope and anonymization is adopted here as the
two-axis model; everything else about it — exact profile names, which sections
each profile may include, the redaction rules for IPv4/IPv6, UI wording, and
whether "Support" includes log excerpts — must be confirmed or supplied by the
reporter. Until then this document is the concrete proposal. See Open questions
1–5 and 13.

## Privacy profile design (#102)

### Two orthogonal axes, three presets

```
Scope (Umfang)                 Anonymization (Anonymisierung)
  MINIMAL   health + version + counts      AGGREGATE     counts/booleans only, no identifiers
  EXTENDED  + inventory, network summary,  PSEUDONYMIZE  consistent replacement tokens (ip-1, host-1, …)
            curated logs                   NONE          raw, local only
  FULL      everything the script collects
```

Profiles are named presets over `(scope, anonymization)`:

| Profile (ID) | Scope | Anonymization | Default | User promise |
|---|---|---|---|---|
| **Kurzbericht** (`SHORT`) | `MINIMAL` | `AGGREGATE` | yes | No personal identifiers, no raw logs; safe for public forum posts. |
| **Support** (`SUPPORT`) | `EXTENDED` | `PSEUDONYMIZE` | no | Consistent replacement names across all entries; no secrets; for sharing with supporters. |
| **Lokale Detailanalyse** (`DETAIL`) | `FULL` | `NONE` (+ secret guard) | no | Raw diagnostic data, **stays local**, explicit warning before generation and download. |

`SecretGuard` (see below) runs in **all** three modes, including `DETAIL`, and
overrides the anonymization axis: tokens, credentials and private keys are
never written to any archive.

### Per-profile inclusion matrix

Legend: **raw** = full content; **redacted** = field-aware + free-text
redaction with consistent tokens; **summary** = allowed aggregate facts only
(no identifiers); **withheld** = entry omitted and listed as withheld in the
manifest; **secret-guarded** = secret material removed even when the rest is
raw.

| Section / entry | SHORT (Kurzbericht) | SUPPORT (Support) | DETAIL (Lokale Detailanalyse) |
|---|---|---|---|
| `README.txt`, `manifest.json` (new) | included (no identifiers) | included | included |
| Header/version/uptime/timezone in `eblocker-status.log` | date (day precision), eBlockerOS version, uptime, timezone | full with client IP → `client-1` | raw (client IP kept) |
| Service/unit states (`systemctl status`, unit statuses) | summary: active/inactive per unit, restart counts | redacted (no PII expected; verify) | raw |
| System (meminfo, df, timezone) | summary: memory total/available, disk usage % | full | raw |
| Network interfaces (`ifconfig`, `ip a`) | withheld; summary booleans (link up, IPv4/IPv6 present) | redacted (`ip-1`, `ip6-1`, `mac-1`, interface names kept) | raw |
| Routes (`ip route`, `ip -6 route`), gateway | withheld; summary ("1 default route v4/v6") | redacted (`net-1`, `gw-1`) | raw |
| `/etc/resolv.conf`, DNS server addresses | withheld | redacted (`dns-1`, search domains → `host-1`) | raw |
| Network state / `/network`, `/network/ip6` JSON | withheld; summary (automatic/expert, DHCP yes/no) | redacted structured fields | raw |
| Traceroute | withheld | redacted hop addresses (`ip-1`) | raw |
| Last DHCP event, `dhcpd.leases` | withheld | redacted (`mac-1`, `ip-1`, `host-1`) | raw |
| Registration/license status | summary: registration state, license type, local mode flag | redacted (`devid-1`, `device-1`, `user-1` for registeredBy; product name kept) | raw |
| `devices.json` | summary: counts (total, enabled, paused, online) | redacted per field (`device-1`, `host-1`, `mac-1`, `ip-1`/`ip6-1`, `user-1`, `serial-1`; vendor/IPv6-enabled flags kept) | raw |
| `dns-settings.json`, `dns-state.json` | summary: resolver count, local record/zone counts, filtering enabled | redacted (resolver names → `resolver-1`, IPs, domains, peers → `mac-1`/`ip-1`, `devid-1`) | raw |
| `iptables.txt`, `ip6tables.txt` | withheld; summary: rule/chain counts | redacted addresses/MACs/iface policy (`net-1`, `ip-1`, `mac-1`) | raw |
| `/etc/eblocker-device.properties` | withheld; summary: arch/board/case/wifi flags, serial availability | redacted (serial → `serial-1`, identity fields → `devid-1`) | raw |
| `/etc/openvpn/` listing | withheld; summary: file count | redacted file names (`file-1`), no contents ever | raw listing (no key contents) |
| Task stats/log, events log | summary: counts per event type; task success/failure counts | redacted lines (no event details or redacted details) | raw |
| `network-packet-info.log`, `netty-pool.txt` | included (no PII) | included | included |
| Custom-list diagnostics TSV | summary: counts per finding only | redacted (`list-1`, source host → `host-1`; counts kept) | raw (as today, no list content) |
| `eblocker-system.log` | withheld; summary: line count, error/warn count | curated excerpts (last 500 lines + all WARN/ERROR up to cap), redacted line-by-line | raw, secret-guarded |
| `journal_catalog.log` | withheld | curated excerpts (same caps), redacted | raw, secret-guarded |
| `filter-service-warnings.log`, `dns-service-errors.log`, `known-*.log`, `filter-runtime-status.txt` | withheld; summary: entry counts | curated excerpts (caps), redacted | raw, secret-guarded |
| `openvpn.log`, `certificate-validator.log`, update logs, apt logs, `last.txt`, sysstat | withheld | `last.txt`/openvpn/certvalidator/update logs redacted + capped; apt logs redacted; sysstat withheld (binary, low value) | raw, secret-guarded |
| Preview snippets (`GET .../preview`) | safe, pre-redacted subset | safe, pre-redacted subset | safe subset + warning text; **never raw** |

"Curated log excerpts" = deterministic selection (tail + severity filter) with
a hard per-file line cap (proposal: 500 lines, 64 KiB per tag category) so a
Support archive stays mailable. Caps and selection are recorded in the
manifest. If the post-redaction self-check fails for a curated file, the file
is withheld and flagged (fail-closed).

### Selection UI and defaults

- Default selection is **Kurzbericht** on every visit (not persisted across
  sessions; no "remember my last profile" by default). If persisted at all,
  Detail must never become the default silently — proposal: do not persist.
- Three radio cards with title, one-line scope summary and "includes/excludes"
  bullets; `DETAIL` carries a persistent warning box and requires checking
  "Ich verstehe, dass die Detailanalyse Rohdaten enthält" before "Bericht
  erstellen" is enabled.
- Button label: "Bericht erstellen" (SHORT/SUPPORT) / "Detailanalyse erstellen"
  (DETAIL). A new step always starts with `SHORT`.
- Nothing is generated before the user chooses and clicks Create; nothing is
  downloaded before the preview step is confirmed.

### Preview and file list before download

Flow (single page, three states; no modal required, but a dialog is acceptable
if the existing settings pattern prefers one):

```
[1] Profile step           [2] Generating / Preview step            [3] Save
 ┌──────────────────────┐   ┌─────────────────────────────────────┐  ┌──────────────┐
 │ (•) Kurzbericht  [Default] │   │ Kurzbericht · 214 KB · 9 Dateien    │  │ Datei        │
 │ ( ) Support               │   │ Warnung/Redaktionshinweis: …        │  │ speichern    │
 │ ( ) Lokale Detailanalyse  │   │ Dateiliste (Name, Größe, Status)    │  └──────────────┘
 │     ⚠ Warnung … [ ] verstanden │   │ Vorschau (gekürzt, bereits redigiert)│
 │ [ Bericht erstellen ]     │   │ [ Abbrechen ] [ ZIP herunterladen ] │
 └──────────────────────┘   └─────────────────────────────────────┘
```

1. **Profile step** — radio selection, short scope description, per-profile
   "enthalten / nicht enthalten" bullets, warning + acknowledgement checkbox
   for `DETAIL`.
2. **Generation** — `POST /report {profile}`; progress indicator; server-side
   timeouts surfaced with retry; cancel discards.
3. **Preview step** — always shown before download:
   - header: profile, scope, archive size, entry count, generation timestamp,
     `manifestSha256`;
   - **redaction summary**: counts per class (e.g. "12 IPv4, 4 IPv6, 3 MACs,
     7 hostnames, 2 URLs replaced; 3 log entries withheld; 0 secrets found");
     for `DETAIL`: number of secret-excluded spans plus the raw-data warning;
   - **file list**: entry path, size, status (`included`, `redacted`,
     `summary`, `withheld`), redaction counts if any; withheld entries shown
     with reason (never with withheld content);
   - **preview snippets**: 3–6 short, server-generated snippets from the
     *already redacted* archive (header of `eblocker-status.log`, a manifest
     excerpt, one devices-count block, one sample redacted log line, one
     `device-1`/`ip-1` sample); each truncated (≤ 20 lines / 2 KiB) and
     guaranteed to come from the post-redaction buffer, never from raw data;
   - actions: **"ZIP herunterladen"** (explicit confirm) and **"Abbrechen"**.
     Download is plain browser save via the existing
     `ctx.fileDownload.download()` (`FileDownloadService.ts:87`); no upload
     control, no share link, no auto-download timer.
   - Closing/leaving the page cancels the job and deletes the artifact.
4. **After download** the server deletes the artifact immediately after the
   response completes (and in any case on expiry or next generation).

Accessibility/mobile: native radio inputs with fieldset/legend; warning box
`role="alert"`; download button is a normal button with accessible name; file
list is a real `<table>` with `<caption>` and scope headers; preview snippets
in `<pre>` with `aria-label`; focus moves to the preview heading when step 3
appears; errors use the existing notice pattern; layout stacks to one column
below the existing narrow-view breakpoint; no color-only status (text labels).

### Redaction and anonymization engine

Runs **server-side** in `DiagnosticsReportService` while assembling the
archive, after the collect script finishes and before entries are written to
the ZIP. The raw script output directory stays ephemeral (deleted in `finally`,
as today, `DiagnosticsReportService.java:115-121`); only the selected profile's
output is zipped. No raw content for `SHORT`/`SUPPORT` is persisted, logged or
returned by the preview endpoint.

**Pipeline order (all profiles):**

1. **SecretGuard pass (always, even DETAIL).** Multi-line PEM/OpenVPN key blocks
   (`-----BEGIN … PRIVATE KEY-----`, static key blocks), `Authorization: Bearer …`,
   JWT-shaped strings (`eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+`),
   `password=`, `passwd=`, `token=`, `api_key=`, `psk=`, `secret=`, WiFi PSK
   fields, the run's system token (known in-process; literal match), license
   keys/device registration secrets if present, and any entry identified as key
   material by file name (`*.key`, `*.pem`, `*.p12`, `*-key.txt`). Matches are
   replaced with `[excluded-secret]`; affected lines in curated logs are dropped
   and counted. Entries that are entirely key material are withheld in every
   profile. The guard keeps no copy of matched text.
2. **Scope filter.** `SectionPlanner` maps every archive entry (and structured
   sub-tree) to a section ID from a fixed registry (table above). Entries not in
   the registry are **withheld** in `SHORT`/`SUPPORT` (fail-closed; e.g. a new
   script output added later) and passed raw (secret-guarded) in `DETAIL`, with
   an "unclassified" flag in the manifest. This makes new report modules
   reviewable rather than silently leaking.
3. **Structured-field redaction** (`devices.json`, `dns-settings.json`,
   `dns-state.json`, `tasks-*.json`, registration JSON, device properties).
   Each schema has a field → class table (identifier, quasi-identifier,
   non-personal, secret). `SHORT` emits only whitelisted aggregate counters;
   `SUPPORT` replaces classified values with tokens; unknown fields are dropped
   and counted; `DETAIL` keeps values except secret-classified ones.
4. **Free-text redaction** (`SUPPORT`, and text entries of `SHORT` still need
   the scan pass before summaries are derived). Fixed-order passes over the
   text, followed by a second verification pass; any hit in the verification
   pass marks the file `withheld` (fail-closed):
   1. URLs — `scheme://[userinfo@]host[:port]/path[?query][#frag]`; whole URL →
      `url-N` (query/fragment/userinfo never emitted);
   2. bracketed IPv6 with optional port, then unbracketed IPv6; canonicalize
      via `InetAddress`/RFC 5952 (lowercase, compressed); strip and redact
      `%zone` (EUI-64/interface names); handle IPv4-mapped
      (`::ffff:192.0.2.1`) and NAT64 (`64:ff9b::/96`) forms; `::` and `::1`
      stay literal; everything else → `ip6-N`;
   3. IPv4 (dotted quad) → `ip-N`; broadcast/netmask-only values
      (`255.255.255.0`, `0.0.0.0`, `127.0.0.1`) stay literal; network grouping
      optional (`net-N`, see Open questions 4);
   4. MAC (`aa:bb:cc:dd:ee:ff`, `aa-bb-…`, Cisco `aabb.ccdd.eeff`) → `mac-N`
      (case-insensitive canonical key); BSSID → `bssid-N`;
   5. e-mail addresses → `email-N` (added class; usernames in logs);
   6. device/host names, FQDNs and DNS targets → `host-N` (lowercase,
      trailing-dot normalized); exact strings already registered as device names
      map to their `device-N`; SSID strings → `ssid-N`;
   7. usernames (`last` output, `user=`, home paths `/home/<name>`,
      `for user <name>`, journal `USER=`/`UID` context) → `user-N`;
   8. serial numbers, device IDs, registration identifiers matching
      known-format/length rules → `serial-N` / `devid-N` (structured fields
      are authoritative; free-text hits use the same registry);
   9. `SecretGuard` re-run as verification.
5. **Consistent pseudonyms.** One `RedactionContext` per report holds a
   registry `(category, canonicalValue) → token`. Tokens are `category-N` with
   counters in first-appearance order across the archive (deterministic given
   source order), so `device-1` or `ip-1` means the same value in
   `eblocker-status.log`, `devices.json`, `journal_catalog.log` and
   `events.log`. No hash of the raw value is emitted (counters avoid
   dictionary matching); no reversible mapping is written to the ZIP, log or
   manifest; the registry may exist only in memory for the job and is dropped
   on completion/cancel.
6. **Locale/case details.** Case-insensitive matching for hex/domains;
   Unicode NFC before matching; IDN domains are matched in punycode and
   Unicode form (limitation: see Risks).
7. **Manifest + README.** Written last: `manifest.json` with schema version,
   profile, scope, anonymization mode, report ID (random), generation time,
   section list with status/counts/bytes/SHA-256, withheld entries + reason
   category, total redaction counts, `manifestSha256`; `README.txt` with a
   human-readable profile explanation and the reminder that `DETAIL` is raw and
   local. Neither contains original values or token mappings.

**Secret exclusion is not optional in `DETAIL`.** `DETAIL` differs from
`SUPPORT` by scope and absence of pseudonymization; token/key/password
patterns are still removed and counted. The warning states this explicitly
("Zugangsdaten und Schlüssel werden auch in der Detailanalyse entfernt").

**Safety properties**

- **Server-side only**: preview and download serve already-processed data.
- **No secrets or raw data in logs**: service logs only profile, job ID,
  counts, durations, errors (no entry contents, no client IP for `SHORT`/
  `SUPPORT` logs). `STATUS` log keeps the existing "Created diagnostics report"
  message. Temp files are created under the existing `tmpDir` with restrictive
  permissions (proposal `0600` directory/file) and deleted on completion,
  after download, on cancel, and on expiry.
- **Archive integrity**: `ZipOutputStream` writes standard CRC-32 per entry;
  the manifest records per-entry SHA-256; the scanner verifies both.
- **Auth**: endpoints stay in the admin console JWT context
  (`EblockerHttpsServer.java:1690-1704`); no new unauthenticated route, no
  static file serving of the artifact. One job slot per device as today; the
  `jobId` nonce in preview/download prevents serving a stale or mismatched
  profile. Proposal: 15-minute expiry; download only once; `DELETE` cancels.
- **No telemetry/upload**: no network calls in the new code paths; verified by
  test (no outbound connections in service test) and by the E2E check that no
  request occurs before confirmation.
- **Backwards compatibility**: old `POST /report` without a JSON body defaults
  to `SHORT`; the bundled UI no longer auto-downloads. The download endpoint
  rejects requests without a matching finished `jobId` once the new flow ships
  (or falls back to the current job for one release; see Open questions 11).

### Data model / API sketches

```java
enum DiagnosticsProfile { SHORT, SUPPORT, DETAIL }
enum DiagnosticsScope { MINIMAL, EXTENDED, FULL }
enum AnonymizationMode { AGGREGATE, PSEUDONYMIZE, NONE }

record DiagnosticsManifest(
    int schemaVersion, String reportId, DiagnosticsProfile profile,
    DiagnosticsScope scope, AnonymizationMode anonymization,
    Instant generatedAt, String manifestSha256,
    List<SectionStatus> sections, Map<String, Integer> redactionCounts,
    List<WithheldEntry> withheld);

record SectionStatus(String id, String title, String entryPath, long bytes,
    Status status /* INCLUDED, REDACTED, SUMMARY, WITHHELD, UNCLASSIFIED */,
    String sha256, Map<String, Integer> redactions, int withheldCount);

record PreviewResponse(String jobId, DiagnosticsProfile profile, String state,
    long sizeBytes, int fileCount, DiagnosticsManifest manifest,
    List<PreviewSnippet> snippets, List<String> warnings);
```

```
POST   /api/adminconsole/diagnostics/report        body {"profile":"SHORT"} -> 202 {jobId, profile, state}
GET    /api/adminconsole/diagnostics/report        -> {jobId, profile, state, error?}
GET    /api/adminconsole/diagnostics/preview       -> PreviewResponse (only when FINISHED; never raw)
GET    /api/adminconsole/diagnostics/download?jobId=... -> application/zip + Content-Disposition
DELETE /api/adminconsole/diagnostics/report        -> 204 (cancel, delete artifact)
```

`GET /api/adminconsole/diagnostics/download` without `jobId` returns 404/409
after the transition; it no longer exists as a "download whatever was last
generated" shortcut for the new UI. `DiagnosticsService` in
`services/system.ts` gains `startReportGeneration(profile)`,
`getPreview()`, `cancelReport()` and keeps `getReportStatus()`.

## Verification design (#103)

Goal: prove, on the **extracted archive** of every profile, that no synthetic
identifier survives redaction and that no secret survives any profile —
including `DETAIL` — and that preview responses never expose raw markers.

### Synthetic fixture and marker scheme

Fixtures are generated (not committed as raw logs with realistic data) by a
test fixture builder that mimics the collect script: a directory tree with the
same entry names as `scripts/diagnostics-report` plus the Java-added entries
and structured JSON documents. Every identifier uses the unique prefix
`EBMARK` (no collision with production data) embedded in realistic contexts.

| Class | Fixture values (examples) | Where planted |
|---|---|---|
| Admin client IP | `192.0.2.250` | script argument 3 / `eblocker-status.log` header |
| IPv4 | `203.0.113.17`, `198.51.100.23`, `10.77.88.99` | `ip a`/`ip route`, devices, DNS, iptables, leases, journal, logs, events, `last.txt`, owner fields |
| IPv6 (forms) | `2001:db8:102:304::5a`; full `2001:0db8:0102:0304:0000:0000:0000:005a`; uppercase; `[2001:db8:102:304::5a]:443`; `fe80::1%eth0`; mapped `::ffff:203.0.113.17`; `2001:db8:102:304::5a/64` | interface output, routes, devices, DNS, iptables, journal free text, owner fields, URLs |
| MAC / BSSID | `02:1a:2b:3c:4d:5e`, `02-1A-2B-3C-4D-5E`, `021a.2b3c.4d5e`; BSSID `02:aa:bb:cc:dd:ee` | `ip a`, iptables, leases, devices, journal |
| Names | `EBMARK-Device-Laptop-Alice`, `EBMARK-laptop-alice`, `EBMARK-User-Bob`, `EBMARK-List-Name`, SSID `EBMARK-WLAN-7` | devices, leases, journal, logs, `last.txt`, custom lists |
| DNS targets / URLs | `EBMARK-target.example`, `EBMARK-dns-search.example`, `https://EBMARK-url.example/EBMARK-path?q=EBMARK-query` | DNS config/state, `resolv.conf`, logs, journal, events |
| Identifiers | serial `EBMARK-SERIAL-001`, device ID `EBMARK-DEV-001`, registered-by `EBMARK-REGISTRAR`, source host `EBMARK-list-source.example` | device properties, registration JSON, devices, custom lists |
| Free logs | lines combining the above in syslog/journal/Squid/ICAP/OpenVPN/DHCP formats | every log entry and curated excerpt |
| Secrets (must vanish in **all** profiles) | `EBMARK-PASSWORD-9f3a`, `Authorization: Bearer EBMARK-BEARER-TOKEN`, JWT `eyJ…EBMARKJWT…`, PEM block with `EBMARK-PRIVATE-KEY-MATERIAL`, `EBMARK-PSK-7`, `EBMARK-LICENSE-KEY-2`, run system token `EBMARK-SYSTEM-TOKEN`, `password=EBMARK-PW`, `-----BEGIN OPENVPN STATIC KEY-----` | system log, journal, OpenVPN log, events details, a fake `.key` entry, registration JSON, script arg 2 |

Use TEST-NET/documentation ranges and locally administered MACs; no real
customer data. Fixtures also include **legitimate non-sensitive remnants**
that must survive or be handled by the allowlist: version strings
(`eBlockerOS 4.6.14`), architecture names, unit names, public
documentation hosts if the profile keeps them (`my.eblocker.org`),
`netty-pool.txt` content, finding labels (`UNIVERSAL_RULE`). The allowlist is
exact-string + entry-scoped and contains no `EBMARK` value.

### Harness

1. **Fixture builder** (JUnit test utility): constructs the raw output tree and
   structured JSON, mocks `ScriptRunner` to copy it into the temp dir, mocks
   `EventService`/`DataSource` with marker-bearing events/lists, and supplies
   the system token `EBMARK-SYSTEM-TOKEN`.
2. **Production path under test**: `DiagnosticsReportService` with the new
   profile parameter runs collect → redact → zip; tests write each produced ZIP
   to `target/diagnostics-anonymization/<profile>.zip` for the independent
   scanner and inspect `getPreview()` responses.
3. **Independent scanner** `tools/diagnostics-anonymization-scan/scan_archive.py`
   (Python stdlib only, no product code imported):
   - extracts the ZIP with zip-slip and size guards into a temp dir;
   - scans **every extracted file byte-wise** (binary included, decoded as
     UTF-8 with replacement and as Latin-1 fallback for line context) for:
     forbidden marker regexes (`EBMARK`, plus per-class literals from a rules
     JSON file) and secret patterns (PEM headers, `Bearer `, JWT shape,
     `password=`/`psk=`/`secret=` with `EBMARK`, known key file names);
   - verifies `manifest.json` structure, per-entry SHA-256 and CRC, and that
     every entry is registered in the section registry;
   - outputs JSON + Markdown: per profile, entry count, bytes, markers found
     per class (must be 0), secret patterns found (must be 0), allowlisted
     remnants, withheld list, verdict.
   - The same scanner is used on a **preview dump** (`target/.../preview-<profile>.json`)
     and on the downloaded archive in live verification.
4. **In-JVM mirror** (`MarkerLeakScanner` in test sources, rules loaded from
   the same `rules.json`) runs inside JUnit so the Maven build fails without
   needing Python; the Python scanner is the independent second implementation
   in CI/evidence. Rule file is the single source for marker literals and
   secret patterns.

### Test plan

- **JUnit — fixtures × profiles × classes**:
  `DiagnosticsAnonymizationProfileTest` parameterized over `SHORT`, `SUPPORT`,
  `DETAIL`: zero `EBMARK` occurrences after extraction (all classes, all
  textual forms including IPv6 compressed/full/uppercase/bracketed/zone/mapped
  and IPv4-in-IPv6); zero secret-pattern hits in every profile including
  `DETAIL`; `SHORT` contains no entry that is withheld by matrix and no raw
  identifiers in summaries; `SUPPORT` token consistency (`ip-1` in
  `devices.json` equals `ip-1` in `journal_catalog.log` for the same value;
  different values get different tokens; `device-1` stable across entries);
  withheld-entry manifest correctness; fail-closed on an unclassified new
  entry in `SHORT`/`SUPPORT`.
- **JUnit — preview/scan**: preview JSON for each profile is scanned with the
  same rules (zero markers, zero secrets); preview never contains withheld
  content; download-before-preview is not possible via API (`jobId` required,
  wrong/expired `jobId` → 404/409); artifact deleted after download, cancel
  and expiry.
- **JUnit — regressions**: existing `DiagnosticsReportServiceTest` and
  `DiagnosticsReportControllerTest` adapted (profile argument, manifest
  entries, default `SHORT` for body-less POST), custom-list privacy test stays
  green.
- **Vitest** (`eblocker-ui/src-vue/__tests__/settings-diagnostics-privacy.spec.ts`):
  `SHORT` preselected, `DETAIL` requires acknowledgement and shows warning,
  Create posts the selected profile, no download occurs on `FINISHED` before
  confirmation, preview renders file list/redaction summary/withheld rows,
  Download calls `downloadPath` with `jobId`, Cancel calls cancel and resets
  state, error handling and i18n EN/DE parity.
- **E2E / live (VM106, Playwright + curl)**: for each profile generate through
  the UI, verify no `/download` request before confirmation, save the ZIP,
  unzip, run `scan_archive.py --rules … --profile …` → verdict PASS; verify
  `DETAIL` warning text and acknowledgment gating; verify buttons/links work
  with keyboard only and at mobile width.
- **CI** (`.github/workflows/verify.yml`, after the Maven step): run the
  fixture export (`mvn -B -ntp -pl eblocker-icapserver -Dtest=DiagnosticsAnonymizationProfileTest -Ddiagnostics.export.dir=target/diagnostics-anonymization test`),
  then run `python3 tools/diagnostics-anonymization-scan/scan_archive.py` over
  every profile archive and preview dump; fail the job on any marker/secret hit
  or manifest/CRC mismatch; upload the JSON/Markdown report as an artifact.
  `shellcheck` continues to cover `scripts/diagnostics-report`.

### Acceptance evidence

`evidence/design-issues/privacy-diagnostics-102-103/REPORT.md` (implementation
phase) records per profile: archive SHA-256, entry count/bytes, marker hits per
class (0), secret-pattern hits (0), preview-scan result, withheld entries and
counts, scanner version and rules hash, CI job link, and a manual UI check
screenshot list. The machine-readable JSON from the scanner is attached
alongside.

## Phased implementation plan and effort

| Phase | Content | Depends on | Effort |
|---|---|---|---|
| **P0** | Approve this design; obtain/confirm NG concept details; clarify open questions 1–5 | — | 0.5–1 d review |
| **P1** | Profile/scope/anonymization model, section registry, manifest + README, jobId/expiry/cancel, preview API, preview UI step + confirmation, default `SHORT`, SecretGuard (so `DETAIL` is already safer before P2), API/UI tests | P0 | M (5–7 d) |
| **P2** | Redaction engine for `SHORT`/`SUPPORT`: structured schemas, free-text passes (URL, IPv6, IPv4, MAC, hosts, users, IDs, SSID), pseudonym registry, secret guard, fail-closed verification, unit tests per class | P1 | L (8–12 d) |
| **P3** | `DETAIL` warnings/acknowledgement, curated log selection+caps, cleanup/temp permissions, expiry/delete-after-download, a11y/mobile polish, i18n EN/DE, docs (`RUNBOOK.md` §7, `DATA_FLOW.md`, `configuration-reference` if new keys) | P2 | M (3–5 d) |
| **P4 (#103)** | Fixture builder, rules JSON, in-JVM scanner + Python scanner, JUnit matrix, Vitest, CI step, live VM evidence + `REPORT.md` | P1–P3 (fixtures/scanner can be built in parallel from P1) | M–L (5–7 d) |

Sequencing: P1+P4 fixture/scanner skeleton can start in parallel after P0;
P2 and P4's scanner rules co-evolve; P3 completes the UI contract. Total
roughly 21–30 developer days. A thin vertical slice (SHORT end-to-end with
preview + scanner for one marker class) should land first to de-risk P2.

## Risks, trade-offs, limitations

- **Free-text redaction is never perfect.** Logs contain arbitrary formats
  (hex dumps, base64 blobs, hostnames split across lines, IPv6 in unusual
  notations, localized messages). Mitigations: `SHORT` ships no logs;
  `SUPPORT` uses fail-closed verification (any regex hit in the second pass
  withholds the file), capped curated excerpts, and only logs from known
  services; `DETAIL` is explicitly raw and local. Residual risk in `SUPPORT`
  for identifiers that do not match any pattern (e.g. a bare surname) remains
  and must be stated in the UI/README.
- **Structural re-identification.** Even pseudonymized reports reveal counts,
  versions, list categories and timing. `SHORT` reduces this to aggregate
  counts; `SUPPORT` is intended for trusted supporters, not public posting.
- **Scope filter vs. future report modules.** A new script output defaults to
  withheld in `SHORT`/`SUPPORT` (fail-closed) and "unclassified" in `DETAIL`,
  which may initially reduce support value until the section registry and
  fixture are extended. This is deliberate.
- **Token consistency vs. readability.** Counter tokens (`ip-1`) preserve
  equality but not subnet topology; optional `net-N` grouping is left to the
  maintainer (Open question 4).
- **`DETAIL` is still sensitive.** SecretGuard removes keys/tokens/passwords,
  but the rest is raw by design; the warning and local-only promise are the
  control. The UI must never auto-download `DETAIL`, and no upload exists.
- **API change.** Removing the body-less "download last report" shortcut and
  requiring preview/confirmation changes the contract; external scripts (if
  any) break. Default-`SHORT` on body-less POST and a documented transition
  mitigate this.
- **Performance.** Redaction runs single-pass regex and JSON transforms over
  ≤ 10,000 journal lines; acceptable for a low-priority executor. Large
  sysstat/binary entries are withheld in `SHORT`/`SUPPORT` rather than scanned.
- **No CSRF scheme in the codebase.** New endpoints stay bearer-token-only
  like the rest of the admin console; no new weakness class is introduced.
- **Not legal advice / no transmission.** This design does not decide whether
  sharing a Support report with a third party is lawful; it only minimizes
  what a profile contains.

## Open questions and decisions for the maintainer

1. **NG concept:** Please obtain the referenced NG concept from the reporter
   (CalimerO78) — link/document, exact profile names, intended scope per
   profile, redaction rules, UI mockups. This design is the proposal until it
   arrives; confirm or amend the `(scope, anonymization)` preset table.
2. **Profile labels:** Are "Kurzbericht", "Support", "Lokale Detailanalyse" the
   final UI labels (EN: "Short report", "Support", "Local detail analysis")?
3. **Support logs:** Should `SUPPORT` include capped, redacted log excerpts
   (proposal: yes, 500 lines/file) or exclude logs entirely like `SHORT`?
4. **Network topology:** Should pseudonymized IPv4/IPv6 preserve subnet
   grouping (`net-1` + host index) or use flat per-address tokens only?
5. **Kurzbericht content:** Are device counts and finding counts acceptable,
   or should `SHORT` contain no inventory numbers at all?
6. **Detail profile scope:** Besides always-on secret exclusion, should
   `DETAIL` also hide the admin client IP or registration identifiers? (Current
   proposal: no, raw except secrets, with warning.)
7. **Artifact retention:** Confirm deleting the generated ZIP after download,
   cancel and a 15-minute expiry (replacing the current "stays until next
   generation" behavior).
8. **Archive additions:** OK to add `README.txt` and `manifest.json` inside the
   prefix (changes the archive layout support tooling sees)?
9. **Custom lists:** In `SUPPORT`, should list names and source hosts be
   pseudonymized (proposal) or kept read-only since they are user-chosen?
10. **Classification calls:** Confirm treating device serial, registration
    `deviceId`/`registeredBy`, OpenVPN file names, SSID/BSSID, usernames and
    e-mail addresses as identifiers (pseudonymized in `SUPPORT`, withheld in
    `SHORT`), and vendor/product/arch/timezone as non-personal.
11. **API compatibility:** Is it acceptable to drop the body-less download
    shortcut, or is a one-release fallback needed for existing scripts?
12. **Verification ownership:** Should the `#103` marker scan also be required
    on live VM downloads (proposal: yes for acceptance evidence once, CI on
    fixtures permanently)? Who owns fixture updates when report modules change?
13. **Client vs. server redaction:** Confirm server-side redaction in the
    service (proposal) rather than a client-side pre-processing step; the
    archive scan and preview guarantee depend on it.

## Maintainer decisions (2026-12-31)

- **Q1 NG concept:** the proposed `(scope, anonymization)` preset table is
  confirmed as the working basis; the NG concept is requested from the reporter
  in parallel and the profiles are reconciled if/when it arrives.
- **Q3 Support logs:** `SUPPORT` includes capped, redacted log excerpts (up to
  500 lines per file); secrets remain excluded in every profile.
- **Q4 Network topology:** pseudonymized IPv4/IPv6 preserve subnet grouping
  (`net-1` plus host index `host-n`).
- The remaining questions stay open with the defaults proposed above.

## Checks run for this design PR

- `git diff --check` clean; only files under `docs/superpowers/specs/` and the
  evidence directory changed; no product code, tests, UI, or scripts modified.
- Relative links in this document resolve (`docs/RUNBOOK.md`,
  `docs/DATA_FLOW.md`, source paths relative to the repository root).
- Line references verified against `main` = `202701ce` on 2026-12-31.
