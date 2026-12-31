# Design: WireGuard Lite and Full as a Developer Mode experiment (#93)

Date: 2026-12-31
Status: Draft for maintainer review (design/spike, no product code)
Issue: <https://github.com/shedowe19/eblocker/issues/93>
Related: [#94](https://github.com/shedowe19/eblocker/issues/94) (WireGuard backup format migration)
Baseline: `main` at `202701ce` (4.6.14 + PR #104)
Template: [Developer Mode design](2026-12-30-developer-mode-license-service-design.md), [Developer Mode operations](../../DEVELOPER_MODE.md)

## Intent and why

eBlockerOS 4.6.14 ships OpenVPN in two roles (eBlocker Mobile server, VPN
Connect outgoing client) and Tor, but no WireGuard. The maintainer's WireGuard
work lives on the fork `CalimerO78/eblocker` (`codex/wireguard-41-lite`,
`codex/wireguard-41-full`, `feature/wireguard`) on the eBlocker 4.1 /
Bookworm line, not on this repository.

Issue #93 asks to reconcile that work with `main`, make WireGuard Lite and
Full trialable in the **Developer menu**, keep experiment modes `Aus`/`Lite`/
`Full` separate from per-peer routing modes `LAN_ONLY`/`CUSTOM`/`FULL_TUNNEL`,
distinguish **server** from **outgoing provider** mode, and verify external
connections, IPv6, DNS, return path and throughput before any switch. It also
notes that `FULL_TUNNEL` in the comparison state contains only the IPv4
default route.

This document records spike findings, proposes a developer-only design for
both levels and lists decisions for the maintainer. It implements nothing.

## Goals

- Add a **Developer page tab** (Vue 3 settings app) with an experiment switch
  `Aus` / `Lite` / `Full`, usable only while Developer Mode is active
  (`DeveloperModeService.isActive()`).
- Port the proven server-side parts of the fork (data model, provisioning,
  root helper, firewall ordering, route-policy semantics, tests as spec) to
  current `main` APIs; keep the experiment **server-only**.
- Preserve the default posture: no `wg0`, no UDP/51820 listener, no firewall
  entries when Developer Mode is inactive or the mode is `Aus`.
- Fail closed on Developer Mode deactivation, invalid token at boot, factory
  reset and backup restore until #94 exists.
- Precede every switch with a preflight report and provide exact rollback;
  never log keys, client configs, QR payloads, tokens or backup passwords.

## Non-goals

- No outgoing provider mode (VPN Connect-like WireGuard client), no changes
  to Mobile/VPN Connect pages, no production WireGuard UI outside Developer.
- No IPv6 `::/0`, no DNS directive/push, no IPv6 firewall/NAT for `wg0`, no
  kill-switch claim in the first increments.
- No backup provider in the first increment (#94); restore/factory reset
  forces `Aus` and wipes state until then.
- No Device/User authorization schema (`wireGuardEnabled`) unless wanted in
  phase 3; no new images; no Raspberry Pi work (Pi off, kernel unverified).
- No product code, tests or UI changes in this design PR.

## Constraints and building blocks on `main`

| Area | Current state on `main` (`202701ce`) | Reference |
| --- | --- | --- |
| Developer Mode | Signed token, `isActive()`, teardown listeners, Developer controller `requireActive()` → 403 | `eblocker-icapserver/src/main/java/org/eblocker/server/http/service/DeveloperModeService.java:138`; `.../controller/impl/DeveloperControllerImpl.java:406` |
| Developer routes/UI | `/api/adminconsole/developer/*`; Developer page tabs `access, logs, services, certificates, tools`, nav shown only when active | `.../http/server/EblockerHttpsServer.java:1123`; `eblocker-ui/src-vue/settings/components/pages/DeveloperPage.vue:11`; `.../settings/states.ts:741-754, 1035-1037` |
| Privileged helpers | Setuid-root `script_wrapper` executes only `/opt/eblocker-icap/scripts/*` as root; scripts validate arguments | `subprojects/eblocker-network-tools/script_wrapper.c:32-37` |
| systemd hardening | `ProtectSystem=strict`, `PrivateTmp=true`, `NoNewPrivileges=false`; `ReadWritePaths` has `/etc/openvpn`, `/etc/ssh` but **not `/etc/wireguard`** | `eblocker-icapserver/src/main/package/systemd/icapserver.service:31,52` |
| Firewall | Generated in Java (`TableGeneratorIp4`, `TableGeneratorIp6`), applied by `NetworkStateMachine.updateFirewall()`; IPv4 VPN client policy marks via `vpn-router` chain | `.../common/network/NetworkStateMachine.java:104`; `.../unix/firewall/TableGeneratorIp4.java:382-435` |
| OpenVPN | Server state in DataSource, Mobile server + outgoing VPN Connect client | `.../http/service/OpenVpnServerService.java:300-301`; `.../common/data/DataSource.java:478-480` |
| Backup | Current version **7** (AES-256-GCM + HMAC, password required), `CURRENT_ENTRY_NAMES`, providers via factory; no `prepareImport`/`finishImport` hooks in base class | `.../http/service/ConfigurationBackupService.java:110-130`; `.../http/backup/BackupProvider.java:41-70` |
| Packaging | `Depends:` includes `openvpn`, **no `wireguard-tools`**; VM base is Debian 12 | `eblocker-icapserver/src/deb/control/control:8`; `tools/vm/build-vm-image.sh:36` |
| Frontend | Vue 3 + TypeScript settings app, i18n `eblocker-ui/src/locale/lang-settings-{de,en}.json`, Vitest | `eblocker-ui/src-vue/settings/` |
| Factory reset | Removes `/opt/eblocker-icap/developer` | `.../package/scripts/factory_reset:121` |
| Config | Generated reference `docs/configuration-reference.md` checked by `tools/generate-config-reference.py --check` | `docs/configuration-reference.md` |

## Spike findings: the maintainer's WireGuard branches

### Branch inventory

Inspected via a temporary bare clone of `https://github.com/CalimerO78/eblocker.git`
and `git fetch` of `shedowe19/eblocker` `main`; see
`/var/lib/eblocker-vm/evidence/design-issues/wireguard-93/branch-meta.txt`.

| Branch | Head | Based on | POM version | Content |
| --- | --- | --- | --- | --- |
| `feature/wireguard` | `d9cf4b55` (2026-11-15, CalimerO78) | fork `develop` `25d9c97d` + 116 commits (incl. Bookworm merge) | 4.0.3 | WireGuard PR 453: 24 WG commits from `b620fc7c` (WG) to `d9cf4b55` (WG-08…WG-13J3) |
| `codex/wireguard-41-full` | `3e5756fd` (2026-11-20, Codex local build) | `feature/wireguard` + 4.1 content/SystemInfo branch + local build provenance commits | `4.1.0+wgfull` | "Full": PR 453 on 4.1 content branch, routing API registered, full UI |
| `codex/wireguard-41-lite` | `562b3743` (2026-11-20, Codex local build) | `codex/wireguard-41-full` at `9f9311de` + 7 lite commits | `4.1.0+wglite3` | "Lite": Full minus routing API registration and routing UI, compact VPN diagnostics |

Key history fact: the fork and `shedowe19/eblocker` have **unrelated git
histories**. Upstream `main` root is `b101a037`; fork root is `bf0c26b0`;
`git merge-base upstream-main <fork branch>` is empty for all three branches.
The fork is an eBlocker 4.1 codebase (AngularJS `eblocker-ui/src`, RestExpress
`org.restexpress.Request`/`Response` in new controllers, backup version 6,
minimal systemd unit), while `main` is 4.6.14 (Vue 3 `eblocker-ui/src-vue`,
in-house `org.eblocker.server.http.web.Request`/`Response`, backup version 7,
hardened systemd unit). **Cherry-pick or merge is not possible; the work must
be ported.**

### What exists in the fork (server role only)

WireGuard in the fork makes **eBlocker a WireGuard server** (replacement for
eBlocker Mobile): `wg0` on UDP/51820, peer subnet `10.13.13.0/24`, generated
client configs/QR codes. There is **no outgoing provider/client mode**
(comparable to VPN Connect) anywhere in the branches.

Inventory on `feature/wireguard` (72 WireGuard-named files, 17,880 lines):
33 Java main files (5,285 lines), 25 test files (7,362 lines), 10 UI files
(4,302 lines), root script `wireguard-server-control` (479 lines), 3 docs
(452 lines). Plus integration edits outside those files:
`TableGeneratorIp4`, `NetworkServices*`, `NetworkStateMachine`,
`FirewallConfigurationIp4`, `DataSource`/`JedisDataSource`, `Device`,
`UserModule`/converter, `UsersBackupProvider`,
`ConfigurationBackupService`, `EblockerHttpsServer`, deb `control`/`postinst`.

| Component | Fork location (`feature/wireguard`) | Behaviour | Port implication |
| --- | --- | --- | --- |
| Data model | `.../common/data/wireguard/WireGuardPeer.java:9-36`, `WireGuardEndpointConfig.java:9-30`, `WireGuardTunnelMode.java:8-12`, `WireGuardEndpointType.java:8-12` | Peer: id, name, `privateKey`/`publicKey`/`presharedKey` (`@JsonEncrypt` on private/preshared, lines 66-76), tunnel address `allowedIp` (`10.13.13.x/32`), optional `deviceId`, `allowLanAccess`, `tunnelMode` default `FULL_TUNNEL`, `customAllowedIps`. Endpoint: `FIXED_IP`, `DYN_DNS`, `EBLOCKER_DYN_DNS` + host; port fixed 51820 (comment lines 5-7) | Port classes/package; main has `JsonEncrypt`/`JsonEncryptionModule` (`ObjectMapperProvider.java:27`) |
| Server lifecycle | `.../http/service/WireGuardServerService.java:44-139` | `enable()`: reconcile peers → start → persist state (rollback stop on failure) → `updateFirewall()`; `disable()` analog; `@SubSystemInit init()` restores enabled server at boot | Must add Developer Mode + experiment-mode gate; otherwise fails open |
| Peers/routing | `WireGuardPeerService.java:26-28,89-140,320-360`; `WireGuardClientRouteResolver.java:20,47-60`; `WireGuardFirewallContractLanRouteProvider.java`; `WireGuardCustomRouteValidator.java:24-25` | Allocates lowest free `.2`–`.254/32`; keys via `/usr/bin/wg genkey/pubkey/genpsk`; create/delete/LAN/routing with runtime rollback. Resolver: `FULL_TUNNEL` → `0.0.0.0/0` only, `LAN_ONLY` → static private/link-local CIDRs, `CUSTOM` → validated CIDRs (≤64 entries, ≤4096 chars, canonical/dedup). Routing changes do not sync runtime/firewall (client config only) | Reuse rules; expose routing only in Full |
| Client config | `WireGuardClientConfigurationService.java:30-44,100-151` | Renders `[Interface]`/`[Peer]`, `AllowedIPs` from resolver, `Endpoint = host:51820`, `PersistentKeepalive = 25`; QR PNG (ZXing 360×360). Contract comment: no IPv6 AllowedIPs, no `DNS` directive until verified on `wg0`, no placeholder endpoint, no fallback to OpenVPN state | Reuse; add response hardening (`Cache-Control: no-store`) and stricter name length |
| Root helper | `src/main/package/scripts/wireguard-server-control` | `init/start/stop/restart/apply-peers/export-private-key/import-private-key/clear-private-key/public-key/status-json`; `wg0`, `/etc/wireguard/wg0.{conf,key,pub}` (lines 5-7), `wg-quick@wg0.service` (line 16), `/usr/bin/wg`, `wg-quick`; `10.13.13.1/24`, port 51820; key transfer file validation (owner `icapd`, regular file, link count 1, lines 186-220); idempotent `cmp` before restart; status JSON with public-key telemetry | Port nearly verbatim; fix `/tmp` vs `/opt/eblocker-icap/tmp` inconsistency; add `/etc/wireguard` to writable paths |
| Peer sync | `WireGuardPeerSyncService.java:23,73-107,140-170` | Writes `[Peer]` blocks to hard-coded `/tmp/eblocker-wireguard-peers-*.conf` (0600), runs helper `apply-peers`; helper replaces peer section atomically and restarts `wg-quick@wg0` only when changed/active | Main has `PrivateTmp=true`; helper runs as child in same namespace, so `/tmp` works, but `@Named("tmpDir")` (`/opt/eblocker-icap/tmp`) is cleaner |
| Firewall | `.../unix/firewall/TableGeneratorIp4.java:37-41,220-310,497-563`; `NetworkStateMachine.java:104-136`; `NetworkServices*.java`; `FirewallConfigurationIp4.java` | Constants `wg0`, `10.13.13.0/24`, `51820`; source NAT for full-tunnel clients (line 220); allow UDP 51820 before generic server restrictions (262+); per-peer LAN access rules with safe default deny (288-310); `setWireGuardPeers`/`setWireGuardServerEnabled`; IPv6 generator untouched | Port IPv4 rules and `enableFirewall` signature change; no IPv6 rules |
| Authorization | `WireGuardAuthorizationService.java:11-18,131-208`; `WireGuardAuthorizedRuntimePeerSelector.java`; Device.java:88; UserModule.java:40; `UsersBackupProvider` | Global → (device grant OR assigned user grant); transient operating user ignored; unbound admin peers remain eligible; denied peers are excluded from `wg0` and firewall | Touches Device/UserModule schema + backup; defer to phase 3 |
| API | `EblockerHttpsServer.java:1461-1538` (routes), `WireGuardServerControllerImpl.java`, `WireGuardDashboardControllerImpl.java`, `WireGuardServerController.java:1-84` | `/api/adminconsole/wireguard/*`: status, enable, disable, peers, device peer, lanAccess, routing, endpoint, clientConfig, qrcode, authorization; dashboard peer/status/config; RestExpress `Request/Response` | Rewrite controller signatures to main `http.web.Request/Response`; place under developer prefix |
| Backup | `WireGuardBackupProvider.java:36-37,80-130`; fork `ConfigurationBackupService.java:56-57` | Adds **version 6** (`VERSION_6_WITH_WIREGUARD = CURRENT_VERSION`), entry `eblocker-config/wireGuard.json`: enabled intent, endpoint, peers (private/preshared `@JsonEncrypt`), peer ID sequence, server private key; no password → secrets omitted + WG disabled (`NO_PASSWORD_WIREGUARD_NOT_IMPORTED`); adds `prepareImport`/`finishImport` hooks | Main is version 7 with different crypto and `CURRENT_ENTRY_NAMES`; see #94 |
| UI | `eblocker-ui/src/settings/app/components/wireguard/wireguard-status.component.{js,html}` (Full 1,208/595 lines), `.../service/vpn/WireGuardService.js`, `.../dashboard/app/service/vpn/WireGuardDashboardService.js`, `.../devices/vpnAccess/`, `.../users/user-wireguard-access.component.*`, route `mobilewireguard` (`routeConfig.js:1062-1069`) | AngularJS settings page under VPN Home, dashboard card, device/user access UI; QR + config download; delete/regenerate peers | Rebuild in Vue 3 as a Developer tab; do not port AngularJS |
| Packaging | `eblocker-icapserver/src/deb/control/control:8` | Only adds `wireguard-tools` to `Depends`; no `wireguard-go`, no kernel module package; relies on in-kernel WireGuard + `wg-quick` | Add dependency on main, verify APT repo/pin and kernel module |
| Docs | `docs/WIREGUARD_TUNNEL_MODES.md` (300), `WIREGUARD_BACKUP_RESTORE.md` (125), `WIREGUARD_RUNTIME_PEER_PROJECTION.md` (27) | Design rationales, migration principles, backup contract | Use as reference; do not copy as product docs |

Commits: 24 WireGuard commits on `feature/wireguard` (authors
`eBlocker WireGuard Dev`, `CalimerO78`), starting with `b620fc7c` (72 files,
+11,807 lines) and ending with `c32bc2b0`/`d9cf4b55` locale trims. Full adds
5 integration/build commits (`38697dd6`, `9f9311de`, `196d6dba`, `a172862e`,
`3e5756fd`); Lite adds 7 commits (`cf21b66f`…`562b3743`). No `TODO`/`FIXME`
markers in the WireGuard code; new backend files carry no copyright headers;
the reused AngularJS frontend files keep their EUPL headers.

### Lite vs Full — exact differences

"Lite" is **not a different data plane**. Backend services, firewall, script,
backup provider and most tests are identical; Lite is a reduced API/UI
surface.

| Aspect | Lite (`codex/wireguard-41-lite`) | Full (`codex/wireguard-41-full`) |
| --- | --- | --- |
| Per-peer routing API | **Not registered**: `PUT /api/adminconsole/wireguard/peers/{id}/routing` is removed from `EblockerHttpsServer` (diff against full removes the 4 route lines; backend impl method still compiles but is unreachable) | Registered at `EblockerHttpsServer.java:1539-1541` (`setRouting`) |
| Per-peer routing UI | Removed: no routing editor, no `setRouting` in `WireGuardService.js`; component shrunk by ~765 lines (js 1,036 / html 272 vs 1,208 / 595) | Routing editor with `FULL_TUNNEL` / `LAN_ONLY` / `CUSTOM` and custom CIDR field (`wireguard-status.component.js:154-175`, html 501+) |
| Access UI | "VPN access" tab hidden (`devicesvpnaccess` → `ignoreTab: true`, `/devices/vpn-access` redirect); mobile `tests`/`dyndns` tabs replaced | Access tab, tests, DynDNS tabs present |
| Diagnostics | Compact VPN Home overview (OpenVPN/WireGuard/DynDNS/certificate state via existing endpoints) + VPN log reader (only when dedicated log files exist) | 4.1 SystemInfo from the content branch |
| Version / tags | `4.1.0+wglite3`, tags `wg41-lite-*` | `4.1.0+wgfull`, tag `wg41-full-lab-20261120` |
| Same as Full | Server runtime, peer provisioning with device access switch, endpoint config, client config/QR, firewall, authorization backend, backup v6 | — |

This matches the issue note "Nur Full registriert die Routing-API pro Peer."

### Routing modes in the fork (definitions)

`WireGuardTunnelMode` (`WireGuardTunnelMode.java:8-12`) is persisted per peer
and resolved by `WireGuardClientRouteResolver` into the **client's**
`AllowedIPs` in the generated config; it does not change server routing,
firewall or `allowLanAccess`.

- `FULL_TUNNEL`: returns only `0.0.0.0/0`
  (`WireGuardClientRouteResolver.java:20,47-50`). **No `::/0`, no `DNS`
  directive** (`WireGuardClientConfigurationService.java:30-34`).
- `LAN_ONLY`: static list `192.168.0.0/16`, `172.16.0.0/12`, `10.0.0.0/8`,
  `169.254.0.0/16` via `WireGuardFirewallContractLanRouteProvider` /
  `NetworkUtils` constants; documented as an interim provider, not the actual
  local subnet set (`docs/WIREGUARD_TUNNEL_MODES.md:51-77`).
- `CUSTOM`: at least one IPv4 CIDR, canonical network form, stable-order
  dedup, no null/empty, max 64 entries, max 4,096 input characters
  (`WireGuardCustomRouteValidator.java:24-25,30-82`; `Ipv4Cidr` supports /0–/32).
- `tunnelMode` missing/null defaults to `FULL_TUNNEL` (migration rule,
  `docs/WIREGUARD_TUNNEL_MODES.md:29-31`). `allowLanAccess` is orthogonal
  server firewall policy.

None of these modes exist on `main` (grep for `LAN_ONLY`, `FULL_TUNNEL`,
`tunnelMode` returns no hits).

### Problems, gaps and risks found

1. **Server-only, no outgoing provider.** Nothing in the fork lets eBlocker
   connect to an external WireGuard endpoint. Main's outgoing provider is
   OpenVPN VPN Connect (`VpnConnectPage.vue`) with policy marks in
   `TableGeneratorIp4.java:382-435`; a WireGuard provider needs its own
   profile model, `fwmark`/policy routing, DNS handling and kill switch.
2. **Unrelated history + 4.1 base.** No merge-base with `main`; controllers
   use `org.restexpress.Request/Response` (fork
   `WireGuardServerControllerImpl.java:25-26`) vs `org.eblocker.server.http.web.Request/Response`;
   AngularJS vs Vue 3; backup v6 vs v7. Port, don't cherry-pick.
3. **Backup format conflict (#94).** Fork sets `CURRENT_VERSION = 6` and adds
   `prepareImport()`/`finishImport()` hooks; main is version 7
   (PBKDF2/AES-GCM/HMAC, `CURRENT_ENTRY_NAMES`,
   `ConfigurationBackupService.java:110-130`) and its `BackupProvider` has no
   import hooks. Fork's backup doc says key transfer uses `/tmp/...` while
   `wireguard-server-control:10,190` uses `/opt/eblocker-icap/tmp` — fix when
   porting.
4. **systemd/helper mismatch on main.** `icapserver.service` has
   `ProtectSystem=strict`, `PrivateTmp=true`, and `ReadWritePaths` lacks
   `/etc/wireguard` (line 52); the helper runs in icapd's namespace via
   `script_wrapper`, so it cannot write `/etc/wireguard/wg0.*` unless the path
   is added or a transient `systemd-run` unit is used. `wg-quick@wg0.service`
   itself runs outside the sandbox via PID 1.
5. **Packaging/kernel assumptions.** Fork only adds `wireguard-tools` to
   `control`; in-kernel `wireguard` (Debian 12 generic kernel) is assumed.
   Main lacks the dependency; APT repo/pin and `modprobe wireguard` on VM106
   are unverified; Pi kernel untested (Pi off); no `wireguard-go` fallback.
6. **IPv4-only, no DNS, no kill switch.** No `::/0`, no IPv6 firewall/NAT
   (`TableGeneratorIp6` untouched), no DNS directive; a client with native
   IPv6 can bypass the tunnel and DNS resolves outside it. Fork docs state
   this (`docs/WIREGUARD_TUNNEL_MODES.md:13-14`); UI must not imply otherwise.
7. **Fixed parameters / behaviour.** UDP/51820, `10.13.13.0/24`, server `.1`,
   peers `.2-.254`, no configurable port (`WireGuardEndpointConfig.java:5-7`);
   `allowedIp` is the peer tunnel address, not a route list. `apply-peers`
   restarts `wg-quick@wg0` on every peer change (`wg syncconf` later);
   `normalizeName` has no max length (`WireGuardPeerService.java:477-483`);
   `CUSTOM` accepts `0.0.0.0/0` (effectively full tunnel).
8. **Boot/teardown not Developer-gated.** `WireGuardServerService.init()`
   restores an enabled server at boot unconditionally
   (`WireGuardServerService.java:44-49`); porting requires gating on
   `DeveloperModeService.isActive()` and the persisted experiment mode.
9. **Authorization blast radius.** Fork adds `wireGuardEnabled` to `Device`
   (`Device.java:88`) and `UserModule` (`UserModule.java:40`) and touches
   `UsersBackupProvider`/`UserModuleConverter`; deferrable for an experiment.
10. **Key handling.** Peer private/preshared keys persist via `@JsonEncrypt`;
    server key in `/etc/wireguard/wg0.key` (root 0600); helper validates
    transfer files (regular, owner `icapd`, link count 1, lines 186-220) and
    never takes keys in argv. Rendered config/QR intentionally contain the
    peer private key: `no-store`, never logged.
11. **Tests and headers.** 25 WG test files (7,362 lines, incl.
    `WireGuardRoutingApiTest` with 8 tests, firewall, backup, lifecycle and
    resolver tests) are a behavioural spec; they were not executed in this
    spike and must be ported to JUnit 5. New fork backend files have no
    copyright headers; reused AngularJS UI files keep EUPL headers and must
    not be copied into new Vue files.

### Comparison and recommendation

| Option | Base | Verdict |
| --- | --- | --- |
| Merge/cherry-pick fork branches | `codex/wireguard-41-{lite,full}` | **No** — unrelated history, 4.1 AngularJS UI, RestExpress controllers, backup v6, no Developer gating |
| Port Full first | Full + routing API + authorization + UI | **No** — largest blast radius, harder rollback, unneeded for a first probe |
| Port Lite first, then Full routing | Server code/helper/firewall/tests from fork, rewritten on main APIs and Vue 3 | **Recommended** — smallest useful experiment; Full adds routing API/editor in a second step behind the same switch |
| Rebuild from scratch | New `wg-quick` wrapper | **No** — fork already encodes key-transfer, idempotence, firewall ordering and route-policy lessons |

Recommended approach: **port the server-side WireGuard feature incrementally
into `main`**. First developer-only increment = Lite (server role, IPv4 full
tunnel only, no routing API, no Device/User schema, no backup, no DNS/IPv6
promise). Second increment = Full (per-peer routing API + `LAN_ONLY`/`CUSTOM`
+ routing editor + telemetry). Outgoing provider mode stays out of scope.

## Proposed design

### Roles and terminology

| Term | Meaning | State owner |
| --- | --- | --- |
| Experiment mode `AUS` / `LITE` / `FULL` | Capability level of the Developer-mode experiment; `AUS` is the default and fully off | Experiment state file (below) |
| Role `SERVER` | eBlocker hosts `wg0`; remote clients connect to it | Only role in this experiment |
| Role `PROVIDER` (outgoing) | eBlocker connects to an external WireGuard endpoint | **Not implemented**; separate future service/API, must not reuse server peers |
| Routing mode `FULL_TUNNEL` / `LAN_ONLY` / `CUSTOM` | Per-peer `AllowedIPs` policy in the generated client config; only exposed in `FULL` | `WireGuardPeer.tunnelMode` |
| `allowLanAccess` | Per-peer server firewall grant for private/LAN destinations; independent of routing mode | `WireGuardPeer.allowLanAccess` |

`AUS/LITE/FULL` and `LAN_ONLY/CUSTOM/FULL_TUNNEL` are different axes and must
never be conflated in UI labels, API fields or persistence.

### State machine

Transitions: `AUS ⇄ LITE ⇄ FULL` (preflight required for `AUS → LITE/FULL`);
any → `AUS` via switch/reset; forced teardown + wipe on Developer Mode off,
invalid token at boot, factory reset or backup restore until #94.

| State | `wg0` / UDP 51820 | Firewall entries | Routing API (`PUT .../peers/{id}/routing`) | Client config routing | Persisted data |
| --- | --- | --- | --- | --- | --- |
| `AUS` (default) | stopped, no listener, no `wg0` | none (firewall regenerated) | unavailable (404) | not served (409) | peers/endpoint may remain; server key may remain (0600) |
| `LITE` | running (after enable) | wg NAT/allow/per-peer LAN rules | **unregistered/unavailable (404)** — Lite parity | always `0.0.0.0/0` (IPv4 only), regardless of stored routing mode | peers/endpoint active |
| `FULL` | running | same as Lite | available; validates/persists policy | resolver: `FULL_TUNNEL` `0.0.0.0/0`, `LAN_ONLY` private CIDRs, `CUSTOM` validated | peers/endpoint + routing policy |

Rules: transitions are serialized and run preflight first (hard failure =
no state change). `LITE → FULL` needs no runtime restart and validates stored
policy (invalid legacy values read as `FULL_TUNNEL`). `FULL → LITE` makes the
routing API 404 and renders IPv4 `FULL_TUNNEL`; stored policy is kept inactive
or reset (Q4). Any → `AUS`: stop `wg-quick@wg0`, delete runtime `wg0.conf`
(keys stay until wipe), refresh firewall via `NetworkStateMachine.updateFirewall()`;
persisted peers/endpoint/mode stay for re-enable. Forced teardown: `AUS` +
stop, remove `/etc/wireguard/wg0.{conf,key,pub}`, delete DataSource peers/
endpoint/server state/id sequence, delete experiment file, refresh firewall,
clean helper temp files. `wg-quick@wg0.service` is never `systemctl enable`d;
the backend owns start/stop. `WireGuardServerService.init()` starts only when
`developerModeService.isActive()` and state != `AUS`, otherwise stops stale
`wg0`; extending `developer_boot_guard` to stop `wg0` on inactive boot is an
optional hardening.

### Gating and API surface

All new endpoints live under `/api/adminconsole/developer/wireguard/*` and
call `requireActive()` (403 when Developer Mode is inactive), mirroring
`DeveloperControllerImpl.requireActive()` (`DeveloperControllerImpl.java:406`).
The developer prefix keeps the experiment from looking like a supported
public API; if WireGuard is ever promoted, a stable
`/api/adminconsole/wireguard/*` path can replace it.

| Method/path (under `/api/adminconsole/developer/wireguard`) | Mode | Purpose |
| --- | --- | --- |
| `GET /status` | any (active) | Mode, runtime (`service`, `wg`, peers, error), server public key, capabilities (`routingApi: mode == FULL`), peer telemetry (public key, latest handshake, rx/tx bytes) — no private/preshared keys |
| `PUT /mode` `{mode}` | any | Transition `AUS/LITE/FULL`; runs preflight; returns status or 409 with check results |
| `GET /preflight?targetMode=` | any | Read-only check report (external connectivity, IPv4/IPv6, DNS, return path, throughput, OpenVPN server state, kernel module, `/etc/wireguard` state) |
| `GET/PUT /endpoint` | Lite/Full | Endpoint type/host (`FIXED_IP`, `DYN_DNS`, `EBLOCKER_DYN_DNS`); port fixed 51820 |
| `GET/POST /peers` | Lite/Full | List secret-free peer views / create peer (server generates keys and address) |
| `DELETE /peers/{id}` | Lite/Full | Delete peer (runtime revoked before persisted delete) |
| `PUT /peers/{id}/lan-access` | Lite/Full | Toggle `allowLanAccess` (firewall policy) |
| `GET /peers/{id}/client-config` | Lite/Full | Render client config (contains peer private key); `Cache-Control: no-store` |
| `GET /peers/{id}/qrcode` | Lite/Full | QR PNG of the same config; `Cache-Control: no-store` |
| `PUT /peers/{id}/routing` | **Full only** | `{tunnelMode, customAllowedIps}`; returns 404 unless mode == `FULL` |
| `POST /reset` | any | Explicit wipe of WireGuard config/peers/keys (confirmation in UI) |

Important nuance: in the fork, Lite is a separate build with the routing route
removed at compile/registration time. On `main` one binary hosts all modes,
so the route is registered statically and the controller returns **404**
when mode != `FULL`, giving the same observable behaviour as "not
registered". `GET /status.capabilities.routingApi` tells the UI which
controls to render.

### Config model, validation and provisioning

Persistence proposal:

- **Experiment mode** (`AUS|LITE|FULL`) in
  `/opt/eblocker-icap/developer/wireguard-experiment.json` (`0600`, dir
  `0700`, atomic replace), next to `activation.json`; removed by
  `factory_reset` (`factory_reset:121`) and Developer teardown.
- **Peers, endpoint, server-enabled intent** in the existing DataSource
  (Redis) using fork model classes, with `@JsonEncrypt` on private/preshared
  keys (main already has `JsonEncryptionModule`). This keeps the path open
  for the #94 backup provider and fork-style ID sequences.
- **Server identity/runtime** in `/etc/wireguard/wg0.key`, `wg0.pub`,
  `wg0.conf` (root-only dir `0700`, files `0600`), generated and used only
  by the root helper.

Model and validation:

| Item | Rule (from fork, to be enforced server-side) |
| --- | --- |
| Server interface | `wg0`, address `10.13.13.1/24`, listen UDP 51820, `/etc/wireguard/wg0.conf`; no `SaveConfig`, no `DNS`, no `PostUp`/`PostDown` (firewall comes from eBlocker) |
| Server key | Generated by helper `wg genkey` (never in argv), public key derived; transfer for backup only via validated owner-`icapd` file under `/opt/eblocker-icap/tmp` |
| Peer keys | `wg genkey` / `pubkey` / `genpsk` via `/usr/bin/wg` as `icapd`; regex `^[A-Za-z0-9+/]{43}=$` on all keys |
| Peer address | Lowest free `10.13.13.2`–`10.13.13.254` `/32`; allocator sequence persisted; no reuse surprises after restore (#94) |
| Peer name | Trimmed; non-empty; add max length (e.g., 64) and reject control characters (fork has no max, `WireGuardPeerService.java:477-483`) |
| `deviceId` | Optional; single peer per device if binding is used (phase 3) |
| `allowLanAccess` | Boolean, default `false` |
| `tunnelMode` | `FULL_TUNNEL` default; missing/null → `FULL_TUNNEL`; invalid input → 400 |
| `customAllowedIps` | IPv4 CIDRs only, canonical network form, stable-order dedup, ≤64 entries, ≤4,096 input chars, at least one for CUSTOM; empty for other modes |
| Endpoint | `FIXED_IP`/`DYN_DNS` require valid IPv4 or DNS name (no scheme, port, path); `EBLOCKER_DYN_DNS` uses existing `DynDnsService` hostname and requires DynDNS enabled; port fixed 51820 |
| MTU | Not configurable in experiment; document wg-quick default 1420 and how to test (open question Q6) |
| Client config | `Address = <peer>/32`, `PersistentKeepalive = 25`, `AllowedIPs` from Lite rule or Full resolver, `Endpoint = <host>:51820`; no `DNS` line; no `::/0` |

Provisioning flow: create peer → allocate address → generate keys → persist →
sync runtime peers (`apply-peers` helper) → refresh firewall → return
secret-free view. Failed runtime sync rolls back persisted peer and
re-syncs previous peers/firewall (fork pattern). Delete reverses order:
revoke runtime first, then delete persisted entry, refresh firewall.
Client config/QR is generated on demand from persisted peer + endpoint +
server public key; no placeholder endpoint, no fallback to OpenVPN endpoint
state (fork contract `WireGuardClientConfigurationService.java:30-44`).

### Routing, DNS, IPv6 and kill switch

- **Server data plane:** kernel WireGuard `wg0` via `wg-quick@wg0.service`;
  eBlocker's `TableGeneratorIp4` (not wg-quick hooks) owns NAT/allow/LAN
  rules: UDP 51820 allow before generic server-mode restrictions, masquerade
  for `10.13.13.0/24` to WAN, forwarding only for active/authorized peers,
  per-peer `allowLanAccess` rules with default deny
  (`TableGeneratorIp4.java:220-310`).
- **Client route policy:** `tunnelMode` only changes `AllowedIPs` in the
  downloaded config; it never changes server routing or firewall.
  `LAN_ONLY` keeps the documented static private/link-local set (do not
  silently redefine it; a real local-subnet provider would need a migration
  or new mode per fork's migration principle).
- **DNS:** no `DNS` directive in Lite/Full first increment; the client uses
  its own resolver, so eBlocker DNS filtering does not apply to tunneled
  DNS until a DNS push is designed and verified. UI and docs show this
  warning; phase 4 adds `DNS = 10.13.13.1` only after `eblocker-coredns`
  listens on `wg0` and firewall rules for UDP/TCP 53 from `10.13.13.0/24`
  are verified end-to-end (including leak test).
- **IPv6:** `FULL_TUNNEL` contains **only `0.0.0.0/0`**; there is no `::/0`,
  no IPv6 address on `wg0`, and no IPv6 firewall/NAT rules. A client with
  native IPv6 therefore has an IPv6 path outside the tunnel (leak/bypass of
  eBlocker filtering). First increments must state this prominently in the
  Developer tab and preflight; do not add `::/0` until IPv6 firewall/NAT/
  DNS is designed and tested, and do not silently change `FULL_TUNNEL`
  semantics — introduce an explicit IPv6 full-tunnel mode/policy later
  (phase 4).
- **Kill switch:** none server-side; a full tunnel is a routing instruction,
  not enforcement. For the future outgoing provider mode, eBlocker-side
  kill switch requires policy routing/`fwmark` plus fail-closed drop rules
  (similar to `vpn-router` marks and the OpenVPN client leak guard at
  `TableGeneratorIp4.java:352,382-435`). Out of scope here.
- **Policy routing/fwmark:** not needed for SERVER mode (kernel routes
  `10.13.13.0/24` via `wg0`, WAN NAT via eBlocker firewall); required only
  for PROVIDER mode.

### Coexistence with OpenVPN and Tor

- **OpenVPN server (eBlocker Mobile):** both servers alter firewall rules
  and VPN access. Fork has no exclusion check. Recommendation: **hard gate**
  — switching to `LITE`/`FULL` fails (409 `openvpn_server_active`) while
  `dataSource.getOpenVpnServerState()` is true; the UI explains that Mobile
  must be disabled first. This avoids untested dual-server firewall states.
- **OpenVPN client (VPN Connect/outgoing profiles):** independent data plane
  (client `tun33` + policy marks); WireGuard server can coexist, but show a
  warning if active VPN Connect profiles exist; not blocked. No route/mark
  overlap because server mode uses no fwmark.
- **Tor:** transparent proxy, unrelated to inbound UDP/51820; no conflict,
  no gating.
- Normal Mobile/VPN Connect pages, menus and eBlocker Mobile behavior stay
  untouched in this experiment.

### Developer menu UI and status

New tab `wireguard` in `DeveloperPage.vue`
(`TABS = ['access', 'logs', 'services', 'certificates', 'tools']` at line 11
becomes `…, 'wireguard'`), only reachable through the existing Developer page
(which is hidden unless Developer Mode is active, `states.ts:1035-1037`).
i18n keys `ADMINCONSOLE.DEVELOPER.WIREGUARD.*` in DE/EN with parity tests.

Tab content:

1. **Experiment state**: segmented control `Aus` / `Lite` / `Full` with
   short description, **Preflight** panel (check rows: pass/warn/fail +
   measured values), warnings (IPv4-only, no DNS push, no kill switch,
   experimental), `Apply` with confirmation; status line (mode, `wg0`,
   service, peer count, error).
2. **Server endpoint**: type + host, server public key (public only),
   UDP 51820 info.
3. **Peers** (Lite + Full): table (name, tunnel address, bound device if
   any, latest handshake, rx/tx), create/delete, QR + config download,
   `allowLanAccess` switch.
4. **Routing** (Full only, hidden when `capabilities.routingApi` is false):
   per-peer mode select `FULL_TUNNEL` / `LAN_ONLY` / `CUSTOM` + custom CIDR
   textarea, warning when `LAN_ONLY` and `allowLanAccess` is off.
5. **Danger zone**: `Reset WireGuard data` with confirmation; link to
   existing Developer logs tab.

### Activation, deactivation and rollback

- **Apply LITE/FULL:** run preflight (hard failures block, warnings require
  explicit confirmation), persist mode, ensure server key/config via helper
  `init`, sync peers, `systemctl start wg-quick@wg0.service` (helper),
  `NetworkStateMachine.updateFirewall()`, verify `wg show wg0` + listener +
  firewall, return status. If any step fails: helper stop, remove runtime
  `wg0.conf`, refresh firewall, restore previous mode (or `AUS`), report
  error; never leave half-started runtime or stale firewall rules.
- **Switch to AUS:** helper `stop`, remove runtime `wg0.conf` (keep keys/
  peers), refresh firewall, verify no `wg0` and no UDP/51820 listener.
- **Developer Mode deactivation** (`DeveloperModeService` teardown listener,
  line 138): forced full teardown + wipe (mode file, DataSource peers/
  endpoint/state/id sequence, `/etc/wireguard/wg0.{conf,key,pub}`, temp
  files), refresh firewall. Same on invalid/mismatched activation token at
  startup and on `factory_reset`.
- **Boot:** never start before Java gate; if Developer Mode inactive, stop
  stale `wg0`, ensure firewall has no WG rules.
- **Backup restore until #94:** restore path forces teardown (`AUS` + wipe)
  so restored devices/users never meet stale peers; exact hook is a builder
  detail (e.g., call from `RestoreFromBackupService`/import completion or a
  started listener).
- **Explicit Reset:** stop, wipe keys/peers/endpoint/mode, refresh firewall.

### Backup and restore dependency (#94)

Fork's provider (`WireGuardBackupProvider`, backup version 6) is a good
semantic reference but cannot be copied onto main's version 7. #94 must
decide:

- new backup version (e.g., 8) with provider appended to
  `CURRENT_ENTRY_NAMES` and version-specific crypto labels/attributes
  (`ConfigurationBackupService.java:110-130,192-232`);
- `eblocker-config/wireGuard.json` containing experiment/server enabled
  intent, endpoint, peers (private/preshared encrypted with backup password),
  peer ID sequence, server identity; never plaintext secrets; missing
  password → omit WireGuard data and leave experiment `AUS` with
  `NO_PASSWORD_WIREGUARD_NOT_IMPORTED`;
- import lifecycle hooks (fork added `prepareImport`/`finishImport` to
  `BackupProvider`): quiesce runtime to `AUS` before any provider mutates
  state, restore semantic state, re-enable only after all providers succeed;
  failure leaves experiment `AUS`;
- restore server private key via validated owner-`icapd` transfer file under
  `/opt/eblocker-icap/tmp` (fix fork doc's `/tmp` wording), derive public key
  and regenerate `wg0.conf` via helper;
- roundtrip test: server public key unchanged, peer IDs/addresses/keys
  usable, routing/LAN policy intact, `wg0` peer set + firewall consistent,
  OpenVPN unaffected.

Until #94 lands, backup export omits WireGuard and restore/factory reset
forces `AUS` + wipe.

### Packaging, dependencies, systemd and hardening

- Add `wireguard-tools` to `eblocker-icapserver/src/deb/control/control`
  `Depends` (line 8 has `openvpn`, no WG); verify APT repo/pin availability
  (Debian 12) on VM106 — no new image needed if APT install works. Rely on
  the in-kernel `wireguard` module (Debian 12 generic cloud kernel); preflight
  checks `/sys/module/wireguard` (or helper `modprobe -n wireguard`) and fails
  clearly if missing. No `wireguard-go` fallback in this experiment.
- Config keys (`configuration.properties` + regenerated
  `docs/configuration-reference.md`): `wireguard.command = /usr/bin/wg`,
  `wireguard.server.command = wireguard-server-control` (fork
  `configuration.properties:498-500`); port fixed in code.
- Install `wireguard-server-control` root-owned `0755` in
  `/opt/eblocker-icap/scripts/`, invoked only via `script_wrapper`
  (`script_wrapper.c:32-37`); strict argument allowlist, no shell
  interpolation, keys via stdin/files, no `set -x`.
- **systemd:** add `/etc/wireguard` to `ReadWritePaths` in
  `icapserver.service:52` so the helper can write `wg0.*` under
  `ProtectSystem=strict`; keep `NoNewPrivileges=false`. Alternatively use
  transient `systemd-run` units (as for root password); prefer the explicit
  path. Prefer `@Named("tmpDir")` `/opt/eblocker-icap/tmp` over fork's
  hard-coded `/tmp` (`WireGuardPeerSyncService.java:23`), since main sets
  `PrivateTmp=true`.
- `wg-quick@wg0.service` is never enabled at boot and never uses
  `SaveConfig`; the helper starts/stops it and eBlocker's firewall generator
  owns all rules, refreshed after each start/stop.
- Logging: Java `WireGuard*` logs peer id/name/counts only, never keys,
  config bodies or QR bytes; helper prints status JSON only (public keys,
  counters, errors) and never private/preshared key content; `wg` error
  output that might echo stdin is not logged verbatim; no secrets in
  evidence or diagnostics.

### Safety and verification

#### Pre-switch checks

Displayed in the Developer tab and required before `Aus → Lite/Full` and
`Lite ↔ Full` (hard failures block; warnings need explicit confirmation).
The same checks are re-run after the switch for verification.

| Check | Method | Pass / warn criterion |
| --- | --- | --- |
| Developer Mode | `GET /developer/status` (`isActive`) | must be active; otherwise 403 |
| OpenVPN server | `dataSource.getOpenVpnServerState()` | must be off (hard block, 409); VPN Connect profiles active → warning |
| Baseline external connections | existing Developer tools (`ping`/`traceroute`/`dns` helpers, `developer_diag`) and current peer/OpenVPN status | WAN IPv4 reachable and DNS resolving before switch; record status |
| IPv4/IPv6 | helper/system read: `ip -4 route`, `ip -6 route`, addresses; check no existing `wg0` | no stale `wg0`; if IPv6 is active/present, warn "IPv4-only tunnel, IPv6 may bypass" |
| DNS | query eBlocker resolver from LAN/device (`dig`/`developer_diag dns`), check `eblocker-coredns` state | baseline DNS resolves; warn that no DNS is pushed to peers |
| Return path / endpoint reachability | endpoint host resolves to device WAN IP (or DynDNS hostname available), UDP 51820 not in use (`ss -lunp`), firewall baseline | endpoint configured and resolvable; port free; after start: `wg show wg0` latest-handshake + rx/tx > 0 from real client and ping `10.13.13.1` |
| Throughput baseline | timed download from a LAN host/direct WAN and, if a peer already exists, through the tunnel (e.g., `curl -o /dev/null -w '%{speed_download}'`; `iperf3` only if already present, no new package) | record baseline; after switch compare within tolerance (e.g., ≥50% of direct baseline on LAN test) and report; regression blocks promotion |
| Prerequisites | kernel module available (`/sys/module/wireguard` or helper check), `/etc/wireguard` absent/clean, `wireguard-tools` installed, disk space in `/opt/eblocker-icap/tmp` | all pass; otherwise clear error |

#### Switch, verification and rollback flow

1. `GET /preflight?targetMode=…` — hard checks pass; warnings confirmed.
2. `PUT /mode {mode}` — persist, helper `init`, sync peers, start `wg0`,
   refresh firewall.
3. Verify: `wg show wg0` (listening, peers, handshake), `ss -lunp` shows UDP
   51820, `ip route` has `10.13.13.0/24 dev wg0`, firewall has NAT/allow/LAN
   rules, `NetworkStateMachine` state consistent; from a real client:
   import config, handshake, ping `10.13.13.1`, IPv4 egress, DNS behavior,
   IPv6 leak observation, return traffic, throughput; from device: peer
   counters and logs without secrets.
4. Rollback: `PUT /mode {previousMode}` (or `AUS`) → helper stop, remove
   runtime `wg0.conf` if AUS, refresh firewall, verify `wg0` gone and UDP
   51820 closed, client direct connectivity and DNS restored. Full wipe via
   `POST /reset` or Developer Mode deactivation. Record evidence (counters,
   config without keys, command outputs), never keys.

#### Failure handling

- Preflight hard failure: no state change, 409 with failing check ids.
- Helper/runtime failure during apply: stop `wg0`, remove runtime config,
  refresh firewall, restore previous persisted mode, return error.
- Boot failure: runtime stays down, mode/status shows error, no restart loop
  beyond existing retry policy; next successful start re-applies.
- Peer sync/persist failure: rollback runtime and persisted state as fork
  does; firewall refreshed even on failure.
- Concurrent requests serialized; idempotent re-apply (`cmp` in helper) avoids
  unnecessary `wg-quick` restarts.

#### Security review points

- Default posture unchanged; experiment routes 403 without Developer Mode and
  `AUS` runtime is absent; no static route leaks.
- Secret handling: private/preshared keys encrypted at rest, server key root
  0600, helper validates transfer files (regular, owner `icapd`, link count
  1), no keys in argv/env/URLs, config/QR responses `no-store`, no keys in
  logs/diagnostics/evidence.
- Input validation server-side below controller boundary (CUSTOM CIDRs,
  endpoint host, names, peer ids); no shell interpolation with user input.
- systemd hardening: add only `/etc/wireguard` to writable paths; keep
  `ProtectSystem=strict`, `PrivateTmp=true`; helper runs via `script_wrapper`
  allowlist; `wg-quick@wg0` lifecycle owned by backend and never enabled.
- Fail-closed lifecycle: Developer deactivation, invalid token, factory
  reset, backup restore and boot without Developer Mode all stop runtime,
  clear firewall and wipe state as specified.
- Privacy/leaks: UI warns IPv4-only, no DNS push, no kill switch; preflight
  records IPv6/DNS/throughput; no packet capture; no traffic inspection by
  the experiment itself.
- Never log: WireGuard server/peer private keys, preshared keys, rendered
  client configs/QR payloads, backup passwords, developer activation keys/
  tokens, admin JWTs, key transfer file contents. Public keys and handshake/
  byte counters are acceptable in status API/debug logs.

## Phased implementation plan

Estimates are rough engineering days for one developer, including tests and
VM106 verification; no implementation has started.

| Phase | Scope / tasks | Estimate | Acceptance tests |
| --- | --- | --- | --- |
| 0. Spike (this PR) | Branch inventory, Lite/Full diff, port map, design, open questions | done (0.5–1 d) | Evidence files, doc review, links/diff checks |
| 1. Proto Lite (developer-only) | Port data model + DataSource persistence; helper script + `wireguard-tools` dependency + `/etc/wireguard` writable path; IPv4 firewall/routing integration; `WireGuardServerService`/PeerService/ClientConfigurationService gated by Developer Mode + mode file; developer API (`status`, `mode`, `preflight`, `endpoint`, `peers`, `lan-access`, `client-config`, `qrcode`, `reset`); Vue 3 Developer tab (mode switch, warnings, endpoint, peers/QR); teardown listener + boot gate + restore/Factory reset wiring; DE/EN i18n; JUnit/Vitest tests; docs | 4–6 d | `AUS→LITE` preflight passes; `wg0` up, UDP/51820 open, NAT/LAN rules present; real client handshake + IPv4 full tunnel + return path; `LITE` routing API returns 404; Developer deactivation stops `wg0`, removes firewall/keys/peers; reboot without Developer Mode leaves no `wg0`; OpenVPN server active blocks with 409; no keys in logs; suite + VM106 |
| 2. Full routing | `LAN_ONLY`/`CUSTOM`/`FULL_TUNNEL` validator/resolver (port + `Ipv4Cidr`); `PUT .../peers/{id}/routing` active only in `FULL` (404 otherwise); routing editor in Developer tab; LAN_ONLY warning; config rendering per mode; tests incl. routing API, resolver, validator, migration defaults | 2–4 d | `FULL` exposes routing API; `LITE` 404 and UI hidden; generated `AllowedIPs` match mode (`FULL_TUNNEL` only `0.0.0.0/0`); invalid CUSTOM → 400; routing change doesn't restart `wg0`; real client tests for LAN_ONLY/CUSTOM; downgrade to LITE behaves as documented |
| 3. Hardening / parity (optional) | Device/user authorization (`wireGuardEnabled` on Device/UserModule, selector, UsersBackupProvider/converter), telemetry/diagnostics UI, throughput check tuning, peer name limits, `wg syncconf` evaluation; boot guard extension | 2–3 d | Denied bound peer absent from `wg0` and firewall; status telemetry accurate; authorization tests; no regressions on device/user export/import |
| 4. IPv6/DNS/provider/#94 (separate issues) | IPv6 firewall/NAT + explicit IPv6 tunnel policy; DNS push after `wg0` resolver verification + leak test; outgoing provider design (`fwmark`, kill switch); backup provider v8 + import hooks (#94) | 4–6 d+ | IPv6 leak-free or explicit mode; DNS through tunnel filtered; backup roundtrip preserves server key/peers/policy; OpenVPN unaffected; provider proto if chartered |

**First developer-only increment:** Phase 1 (Lite, server-only, IPv4
`FULL_TUNNEL`, no routing API, no Device/User schema, no backup provider, no
IPv6/DNS promise). Phase 2 completes "Lite and Full" in the Developer menu.
If the maintainer wants both modes selectable from day one, Phase 1+2 can be
combined (~7–10 d) with `FULL` shipped once routing API/editor tests pass.

## Open questions / decisions for the maintainer

1. **Reuse vs rebuild:** port the fork's server backend/helper/firewall/tests
   to `main` (recommended) vs rebase/cherry-pick the 4.1 branches?
2. **Lite first vs Lite+Full together:** Phase 1 then Phase 2 (recommended),
   or both modes in the first experiment build?
3. **Server-only scope:** confirm no outgoing provider mode here; provider
   mode gets its own design later.
4. **Routing API in single binary:** static route returning 404 unless `FULL`
   (recommended) vs 409; and `FULL → LITE` renders IPv4 `FULL_TUNNEL` while
   keeping stored policy (recommended) vs rejecting non-full-tunnel peers?
5. **IPv6 scope:** warning-only IPv4 `FULL_TUNNEL` first (recommended) vs
   blocking Full unless IPv6 is disabled; explicit IPv6 tunnel only after
   firewall/NAT design.
6. **DNS/MTU:** confirm no DNS directive and default MTU first; is a manual
   MTU field needed?
7. **Authorization:** defer Device/User `wireGuardEnabled` schema and
   `UsersBackupProvider` changes to Phase 3 (recommended) vs parity now?
8. **Persistence:** DataSource for peers/endpoint + developer file for mode
   (recommended) vs all state under `/opt/eblocker-icap/developer/wireguard/`?
9. **OpenVPN coexistence:** hard-block while eBlocker Mobile (OpenVPN server)
   is on (recommended) vs warn; active VPN Connect profiles block or warn?
10. **Backup (#94):** defer provider so restore/factory reset forces `AUS` +
    wipe (recommended) vs gate the experiment on #94?
11. **Packaging/systemd:** approve `wireguard-tools` dependency,
    `/etc/wireguard` in `ReadWritePaths`, kernel-module-only and no Pi test?
12. **API namespace:** `/api/adminconsole/developer/wireguard/*` (recommended)
    vs reusing fork paths `/api/adminconsole/wireguard/*`?
13. **Teardown destructiveness:** Developer deactivation wipes peers, server
    keys and mode file (recommended fail-closed) vs keeps config disabled?

## Spike evidence and reproduction

Evidence: `/var/lib/eblocker-vm/evidence/design-issues/wireguard-93/`
(`REPORT.md`, `branch-meta.txt`, `wg-file-inventory.txt`,
`wg-commit-inventory.txt`, `main-vs-fork-notes.txt`). No fork files were
modified, no remotes/refs were added to the working repository, no secrets
were collected, and the temporary clone under `/tmp/opencode/wg93` was
removed after evidence capture.
