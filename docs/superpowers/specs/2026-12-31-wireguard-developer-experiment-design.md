# Design: WireGuard Lite and Full as a Developer Mode experiment (#93)

Date: 2026-12-31
Revised: 2026-12-31 (round 2: maintainer decisions recorded; IPv6 tunnel designed)
Status: Draft for maintainer review (design/spike, no product code)
Issue: <https://github.com/shedowe19/eblocker/issues/93>
Related: [#94](https://github.com/shedowe19/eblocker/issues/94) (WireGuard backup format migration)
Baseline: `main` at `202701ce` (4.6.14 + PR #104); fork branches re-inspected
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

Maintainer decisions of 2026-12-31 (see [Maintainer decisions](#maintainer-decisions-2026-12-31)):
**Lite first** (Phase 1, then Full); **IPv6 tunnel designed immediately**
(not warning-only, so Full becomes a real dual-stack tunnel with IPv6
routing, firewall/NAT, DNS and leak protection); server-only vs outgoing
provider **pending** a digest card. Sections below update the round-1 design
accordingly.

## Goals

- Add a **Developer page tab** (Vue 3 settings app) with an experiment switch
  `Aus` / `Lite` / `Full`, usable only while Developer Mode is active
  (`DeveloperModeService.isActive()`).
- Port the proven server-side IPv4 parts of the fork (data model, provisioning,
  root helper, firewall ordering, route-policy semantics, tests as spec) to
  current `main` APIs; keep the experiment **server-only**.
- **Full is dual-stack:** per-peer IPv6 ULA addresses, `::/0` in
  `FULL_TUNNEL`, IPv6 forwarding/NAT66, ip6tables peer policy, pushed DNS and
  fail-closed leak handling, designed now and implemented in Phase 2b.
- Preserve the default posture: no `wg0`, no UDP/51820 listener, no IPv4/IPv6
  firewall entries when Developer Mode is inactive or the mode is `Aus`.
- Fail closed on Developer Mode deactivation, invalid token at boot, factory
  reset and backup restore until #94 exists.
- Precede every switch with a preflight report and provide exact rollback;
  never log keys, client configs, QR payloads, tokens or backup passwords.

## Non-goals

- No outgoing provider mode (VPN Connect-like WireGuard client), no changes
  to Mobile/VPN Connect pages, no production WireGuard UI outside Developer.
- **Lite** stays an IPv4-only prototype (no IPv6 address/`::/0`/DNS; explicit
  IPv6 leak warning until Full). No routed-prefix/NPTv6 or DHCPv6-PD design in
  the first Full increment (ULA + NAT66 is the proposed default); no Squid/ICAP
  transparent proxy interception of tunnel peers (parity with fork IPv4).
- No client-side kill-switch implementation we can enforce from the server;
  Full gives route/DNS/leak guardrails and honest warnings, client OS/app
  firewalls remain responsible (provider mode would add eBlocker-side marks).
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
| Firewall | Generated in Java (`TableGeneratorIp4`, `TableGeneratorIp6`), written to `/opt/eblocker-icap/network/firewall.ip6.conf[.delta]` and applied via `apply_firewall_configuration IPv4\|IPv6` (`iptables-restore`/`ip6tables-restore`, not nft); IPv4/6 VPN client marks via `vpn-router` chain | `.../common/network/NetworkStateMachine.java:103-106`; `.../unix/NetworkServicesUnix.java:214-237`; `.../package/scripts/apply_firewall_configuration`; `.../unix/firewall/TableGeneratorIp4.java:382-435` |
| IPv6 routing / RA | `features.enable.ip6 = true`; `enable_ip6` sets `all/eth0.accept_ra=2`, `forwarding=1`, `use_tempaddr` (or 0 when disabled) via `systemd-sysctl`; `Ip6RouterAdvertiser` sends unicast RA to enabled LAN devices with RDNSS (eBlocker link-local), SLLA, MTU, no PIO; deprecation RA to disabled devices; no DHCPv6/radvd server; `Ip6PrefixMonitor` tracks non-link-local prefixes | `.../resources/configuration.properties:513`; `.../package/scripts/enable_ip6:22-48`; `.../network/Ip6RouterAdvertiser.java:57-104`; `.../network/icmpv6/RouterAdvertisementFactory.java:95-104`; `.../network/Ip6PrefixMonitor.java:57-75` |
| IPv6 firewall | `FirewallConfigurationIp6` sets eBlocker link-local + current prefixes on `TableGeneratorIp6`; DNS/proxy/Tor redirects use `ownIpAddress` (eth0 link-local) and `standardInput`/`eth0`; NAT66 masquerade only for enabled LAN devices; Mobile/VPN helpers are TODO stubs returning false/eth0 | `.../unix/FirewallConfigurationIp6.java:64-66`; `.../unix/firewall/TableGeneratorIp6.java:75-234,250-280,338-350` |
| DNS | No listener on port 53; CoreDNS `.:5300` UDP+TCP wildcard (no bind); eblocker-dns Ruby also binds `[[:udp, '::', 5300]]`; ip6tables redirects enabled-device UDP/TCP 53 to 5300; DoT/DoQ 853 rejected; per-device resolver map keyed by `Device.ipAddresses`; LAN IPv6 DNS via RA RDNSS (eBlocker link-local) | [Architecture](../../ARCHITECTURE.md) lines 780-830; `.../unix/EblockerDnsServer.java:129,189,223,719-742`; `subprojects/eblocker-dns/lib/eblocker/dns.rb:39`; `subprojects/eblocker-coredns/configupdater.go:41` |
| OpenVPN | Server state in DataSource, Mobile server + outgoing VPN Connect client; VPN Connect has IPv6 policy routing scripts, **Mobile IPv6 is incomplete** (no `server-ipv6`, IPv6 firewall mobile helpers are TODO) | `.../http/service/OpenVpnServerService.java:300-301`; `.../common/data/DataSource.java:478-480`; `.../network/unix/firewall/TableGeneratorIp6.java:338-350`; `.../package/scripts/vpn_policy_reconfigure`, `openvpn_setclientroute_ip6` |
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
| Firewall | `.../unix/firewall/TableGeneratorIp4.java:37-41,220-310,497-563`; `NetworkStateMachine.java:104-136`; `NetworkServices*.java`; `FirewallConfigurationIp4.java` | Constants `wg0`, `10.13.13.0/24`, `51820`; source NAT for full-tunnel clients (line 220); allow UDP 51820 before generic server restrictions (262+); per-peer LAN access rules with safe default deny (288-310); `setWireGuardPeers`/`setWireGuardServerEnabled`; IPv6 generator untouched | Port IPv4 rules and `enableFirewall` signature change; IPv6 rules are net-new (Phase 2b, below) |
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

### IPv6 and DNS current state (verified facts, assumptions, unknowns)

**Verified on `main` (`202701ce`):**

- **Feature gate and forwarding:** `features.enable.ip6 = true`
  (`configuration.properties:513`); `enable_ip6` sets
  `net.ipv6.conf.all/eth0.accept_ra=2`, `forwarding=1`, `use_tempaddr` when
  enabled and all `0` when disabled, applied via `systemd-sysctl`
  (`enable_ip6:22-48`). `NetworkStateMachine.initialize()` runs
  `updateIp6State()`, `enableFirewall(...)` and registers an
  `Ip6PrefixMonitor` listener that refreshes the firewall on prefix change
  (`NetworkStateMachine.java:103-106`).
- **IPv6 firewall:** IPv6 rules are generated by `TableGeneratorIp6` and
  applied with `ip6tables-restore` (`apply_firewall_configuration IPv6`,
  called from `NetworkServicesUnix.java:224-225`).
  `FirewallConfigurationIp6` sets `ownIpAddress` = eBlocker eth0 link-local
  and the current non-link-local prefixes (`FirewallConfigurationIp6.java:64-66`).
  `TableGeneratorIp6` does: DNS redirect to `ownIpAddress:5300` (lines 75-78),
  enabled-device DNS redirect to 5300 via MAC first/IP fallback (107-120),
  HTTP/HTTPS/HTTP3 Squid redirect to `selectTargetIp()` = eth0 link-local
  (138-181), Tor redirects (195-212), NAT66 masquerade only for enabled LAN
  devices' public/ULA source addresses (229-234), DoT/DoQ 853 reject
  (250-255), Tor forward reject (258-261), IPv6 block for active VPN Connect
  profiles without `gatewayIp6` (274-280), OpenVPN client `vpn-router` marks
  (312-323). `selectTargetIp(ip)`, `autoInputForSource`,
  `isMobileClient` and `mobileVpnServerActive` are **TODO stubs** returning
  eth0/false (338-350), so IPv6 mobile/VPN server peers are not modeled.
- **RA/SLAAC:** no radvd/DHCPv6 server; `Ip6RouterAdvertiser` sends unicast
  RAs to enabled LAN devices and deprecation RAs (lifetime 0) to disabled
  devices (`Ip6RouterAdvertiser.java:57-104`); RA options are SLLA, RDNSS =
  eBlocker link-local, MTU — **no Prefix Information Option**
  (`RouterAdvertisementFactory.java:95-104`). The IPv6 settings UI exposes
  `routerAdvertisementsEnabled` / `privacyExtensionsEnabled` and warns about
  IPv6 leaks when RA is off (`NetworkIp6Configuration.java:23-30`;
  `NetworkSettingsIp6Page.vue:19-21`).
- **DNS:** eBlocker has no listener on 53; CoreDNS `.:5300` listens UDP+TCP
  on wildcard (no `bind`); `eblocker-dns` binds `::`:5300; LAN IPv6 DNS is
  RDNSS (link-local) plus ip6tables redirect to 5300; DoT/DoQ 853 rejected
  ([Architecture](../../ARCHITECTURE.md) lines 780-830;
  `subprojects/eblocker-coredns/configupdater.go:41`;
  `subprojects/eblocker-dns/lib/eblocker/dns.rb:39`). Per-device resolver
  mapping and `filteredPeers` are keyed by `Device.ipAddresses`
  (`EblockerDnsServer.java:649,719-742`). `::1:53` still has no IPv6 loopback
  rule (documented limit, Architecture line 819).
- **OpenVPN Mobile IPv6:** no IPv6 server config in OpenVPN Mobile; IPv6
  firewall Mobile helpers are TODO (above), so there is no existing mobile
  IPv6 path to copy. VPN Connect uses explicit IPv6 policy routing
  (`vpn_policy_reconfigure`, `openvpn_setclientroute_ip6`).

**Verified in the fork (re-cloned 2026-12-31):** all three branches are
IPv4-only for WireGuard: `docs/WIREGUARD_TUNNEL_MODES.md:13-14` states "WG-10
is IPv4-only. There is no `::/0` route and no DNS directive";
`WireGuardClientConfigurationService.java:31` says "no IPv6 AllowedIPs";
`wireguard-server-control` writes only `Address = 10.13.13.1/24` (lines
67-68); `WireGuardPeerService` allocates only `10.13.13.2-254/32`;
`TableGeneratorIp6` in the fork has **no WireGuard references**. The IPv6
tunnel is therefore net-new design, not a port.

**Assumptions / unknowns to verify (not yet tested):**

- eBlocker has IPv6 enabled, kernel IPv6 forwarding, `ip6tables` (with NAT
  table/`MASQUERADE` and DNAT for IPv6), and a **global IPv6 address on
  eth0** from the ISP (SLAAC /64, no prefix delegation). Existing NAT66
  masquerade rules in `TableGeneratorIp6` suggest NAT66 works, but VM106
  live behavior is unverified.
- CoreDNS on `:5300` accepts queries arriving on the wg0 ULA address in both
  UDP and TCP (`net.ipv6.bindv6only=0`); verify with `ss -lunp6` and `dig`.
- Client WireGuard apps honor `DNS =` and `AllowedIPs = ::/0` consistently
  (Linux/Android/iOS/Windows differ in DNS handling); to be covered by the
  verification matrix.
- Debian 12 VM106 has the in-kernel `wireguard` module and IPv6 forwarding;
  Raspberry Pi kernel remains untested (Pi off).
- `Ip6PrefixMonitor`/`NetworkInterfaceWrapper` stays eth0-scoped once `wg0`
  carries a ULA, so the tunnel prefix is never treated as a LAN prefix or
  pushed into the LAN `local-redirects` chain; verify in implementation.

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
| IPv6 / DNS | IPv4-only: no IPv6 address/`::/0`, no `DNS` directive, no WireGuard rules in `TableGeneratorIp6` (fork-wide) | IPv4-only in the fork too (`FULL_TUNNEL` = `0.0.0.0/0` only, no `DNS`); **main Full adds IPv6 tunnel + DNS per the 2026-12-31 decision** |
| Version / tags | `4.1.0+wglite3`, tags `wg41-lite-*` | `4.1.0+wgfull`, tag `wg41-full-lab-20261120` |
| Same as Full | Server IPv4 runtime, peer provisioning with device access switch, endpoint config, client config/QR, IPv4 firewall, authorization backend, backup v6 | — |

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

**IPv6 extension decided on 2026-12-31 (main Full):** the fork definitions
above describe the 4.1 comparison state. On `main`, Full becomes dual-stack
via the IPv6 tunnel design below:

- `FULL_TUNNEL` → `0.0.0.0/0, ::/0` (dual-stack) when Full's IPv6 tunnel is
  active; Lite keeps IPv4-only `0.0.0.0/0`.
- `LAN_ONLY` → IPv4 private/link-local CIDRs plus `fc00::/7` (ULA) and
  `fe80::/10` (link-local); never `2000::/3`.
- `CUSTOM` → validated canonical IPv4 **and** IPv6 CIDRs in one list
  (shared cap 64 entries / 4,096 input chars), mixed families allowed;
  `::/0` is accepted like `0.0.0.0/0` (explicit full IPv6 route).
- DNS is pushed only for `FULL_TUNNEL` in Full (see DNS design); `LAN_ONLY`
  and `CUSTOM` omit automatic DNS unless their routes cover the resolver.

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
   IPv6 adds unverified prerequisites: `features.enable.ip6=true`, global
   IPv6 on eth0, IPv6 forwarding, `ip6tables` NAT66/DNAT support.
6. **IPv6-only in fork, no DNS directive.** Fork is IPv4-only (no `::/0`, no
   IPv6 firewall, no `DNS`), so a dual-stack client can bypass the tunnel and
   resolve outside it. Main's IPv6 `TableGeneratorIp6` has TODO stubs for
   mobile/VPN peers (`isMobileClient`/`mobileVpnServerActive` false,
   `autoInputForSource` eth0-only, lines 338-350), no DHCPv6/radv/PIO, and
   per-device DNS mapping keyed by Device IPs; none of this can be copied
   from OpenVPN Mobile. The 2026-12-31 decision makes the IPv6 tunnel + DNS
   part of Full (designed below) rather than warning-only.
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

Recommended approach: **port the server-side IPv4 WireGuard feature
incrementally into `main` and build the IPv6/DNS tunnel as net-new Phase 2b
work**. First developer-only increment = Lite (server role, IPv4 full tunnel
only, no routing API, no Device/User schema, no backup, no DNS/IPv6 promise).
Second increment = Full (per-peer routing API + `LAN_ONLY`/`CUSTOM` +
routing editor + telemetry + dual-stack IPv6 tunnel, NAT66 and DNS push).
Outgoing provider mode stays out of scope (Q3 pending).

## Proposed design

### Roles and terminology

| Term | Meaning | State owner |
| --- | --- | --- |
| Experiment mode `AUS` / `LITE` / `FULL` | Capability level of the Developer-mode experiment; `AUS` is the default and fully off | Experiment state file (below) |
| Role `SERVER` | eBlocker hosts `wg0`; remote clients connect to it | Only role in this experiment |
| Role `PROVIDER` (outgoing) | eBlocker connects to an external WireGuard endpoint | **Not implemented**; separate future service/API, must not reuse server peers (Q3 pending) |
| `IPv6 tunnel` | ULA prefix on `wg0`, per-peer `/128`, `::/0`/LAN_ONLY/CUSTOM IPv6 routes, NAT66 and ip6tables policy; part of `FULL` (Phase 2b) | Server config + `WireGuardPeer.allowedIp6` |
| Routing mode `FULL_TUNNEL` / `LAN_ONLY` / `CUSTOM` | Per-peer `AllowedIPs` policy in the generated client config; exposed only in `FULL`; dual-stack in Full, IPv4-only in Lite | `WireGuardPeer.tunnelMode` |
| `allowLanAccess` | Per-peer server firewall grant for private/LAN destinations (IPv4 RFC1918 + IPv6 `fc00::/7`, `fe80::/10`); independent of routing mode | `WireGuardPeer.allowLanAccess` |

`AUS/LITE/FULL`, `LAN_ONLY/CUSTOM/FULL_TUNNEL` and IPv4/IPv6 are different
axes and must never be conflated in UI labels, API fields or persistence.

### State machine

Transitions: `AUS ⇄ LITE ⇄ FULL` (preflight required for `AUS → LITE/FULL`);
any → `AUS` via switch/reset; forced teardown + wipe on Developer Mode off,
invalid token at boot, factory reset or backup restore until #94.

| State | `wg0` / UDP 51820 | Firewall entries | Routing API (`PUT .../peers/{id}/routing`) | Client config | Persisted data |
| --- | --- | --- | --- | --- | --- |
| `AUS` (default) | stopped, no listener, no `wg0` | none (IPv4 + IPv6 firewall regenerated) | unavailable (404) | not served (409) | peers/endpoint/ULA may remain; server keys may remain (0600) |
| `LITE` | IPv4-only (`wg0`, 10.13.13.1/24) | IPv4 WG NAT/allow/LAN rules; **no WG rules in ip6tables** | **unregistered/unavailable (404)** — Lite parity | IPv4 only: `0.0.0.0/0`, no `DNS`, no IPv6 address (leak warning shown) | peers/endpoint active |
| `FULL` | dual-stack (`wg0`, 10.13.13.1/24 + ULA `::1/64`) | IPv4 WG rules + IPv6 wg0 DNS DNAT, NAT66, peer FORWARD/LAN policy | available; validates/persists dual-stack policy | resolver v4+v6: `FULL_TUNNEL` `0.0.0.0/0, ::/0` + `DNS`; `LAN_ONLY` private/ULA/LL; `CUSTOM` mixed CIDRs | peers/endpoint + routing + ULA prefix + DNS/MTU settings |

Rules: transitions are serialized and run preflight first (hard failure =
no state change). **`LITE → FULL` requires the IPv6 preflight** (IPv6 feature
enabled, global IPv6 on eth0, forwarding, ip6tables NAT66, DNS enabled),
generates/ensures the ULA prefix and per-peer `/128`, re-syncs runtime peers
(a brief `wg-quick` restart to add IPv6 addresses/AllowedIPs) and refreshes
the IPv6 firewall; stored policy is validated (invalid legacy values read as
`FULL_TUNNEL`). `FULL → LITE` makes the routing API 404, removes IPv6
addresses/AllowedIPs from rendered configs and runtime peers, removes WG
rules/NAT66 from ip6tables and restores the IPv4-only warning; stored IPv6
fields are kept inactive or cleared (Q4). `AUS → FULL` runs both preflights.
Any → `AUS`: stop `wg-quick@wg0`, delete runtime `wg0.conf` (keys/ULA stay
until wipe), refresh IPv4+IPv6 firewall via `NetworkStateMachine.updateFirewall()`;
persisted peers/endpoint/mode stay for re-enable. Forced teardown: `AUS` +
stop, remove `/etc/wireguard/wg0.{conf,key,pub,ip6}`, delete DataSource peers/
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
| `GET /status` | any (active) | Mode, runtime (`service`, `wg`, peers, error), server public key, IPv6 status (`available`, `featureEnabled`, `globalAddressPresent`, `prefix`, `dnsPushed`, `routingApi`), capabilities (`routingApi: mode == FULL`), peer telemetry (public key, latest handshake, rx/tx) — no private/preshared keys |
| `PUT /mode` `{mode}` | any | Transition `AUS/LITE/FULL`; runs IPv4 + (for Full) IPv6/DNS preflight; returns status or 409 with check results |
| `GET /preflight?targetMode=` | any | Read-only check report: external connectivity, IPv4, IPv6 feature/global address/forwarding/ip6tables NAT66, DNS enabled + resolver reachability, return path, throughput, OpenVPN server state, kernel module, ULA/`/etc/wireguard` state |
| `GET/PUT /endpoint` | Lite/Full | Endpoint type/host (`FIXED_IP`, `DYN_DNS`, `EBLOCKER_DYN_DNS`); IPv4 or bracketed IPv6 literal; port fixed 51820 |
| `GET/POST /peers` | Lite/Full | List secret-free peer views (incl. `allowedIp6` in Full) / create peer (server generates keys and IPv4 + IPv6 ULA address) |
| `DELETE /peers/{id}` | Lite/Full | Delete peer (runtime revoked before persisted delete) |
| `PUT /peers/{id}/lan-access` | Lite/Full | Toggle `allowLanAccess` (IPv4 + IPv6 firewall policy, Full) |
| `GET /peers/{id}/client-config` | Lite/Full | Render client config (contains peer private key); Full Full-tunnel includes IPv6 address, `::/0` and `DNS`; `Cache-Control: no-store` |
| `GET /peers/{id}/qrcode` | Lite/Full | QR PNG of the same config; `Cache-Control: no-store` |
| `PUT /peers/{id}/routing` | **Full only** | `{tunnelMode, customAllowedIps}` (mixed IPv4/IPv6 CIDRs); returns 404 unless mode == `FULL` |
| `POST /reset` | any | Explicit wipe of WireGuard config/peers/keys/ULA (confirmation in UI) |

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
  `wg0.conf`, `wg0.ip6` (root-only dir `0700`, files `0600`), generated and
  used only by the root helper. `wg0.ip6` stores the per-install ULA `/64`
  prefix (RFC 4193, `fd00::/8`, random 40-bit global ID), never regenerated
  on restart and preserved by backup #94.

Model and validation:

| Item | Rule (from fork; IPv6 additions per 2026-12-31 decision) |
| --- | --- |
| Server interface | `wg0`, `10.13.13.1/24`, listen UDP 51820; `Address = 10.13.13.1/24, <ula>::1/64` in Full; `/etc/wireguard/wg0.conf`; no `SaveConfig`, no `DNS`, no `PostUp`/`PostDown` (firewall comes from eBlocker) |
| Server key / ULA | `wg genkey` (never argv); ULA `/64` from `fd00::/8` generated once from `/dev/urandom` by helper, persisted `wg0.ip6`, validated `fc00::/7` /64, no overlap with LAN prefixes; server `<ula>::1` |
| Peer keys | `wg genkey` / `pubkey` / `genpsk` via `/usr/bin/wg` as `icapd`; regex `^[A-Za-z0-9+/]{43}=$` on all keys |
| Peer address | IPv4 lowest free `10.13.13.2`–`.254` `/32`; IPv6 `<ula>::<n>/128` using the same host number `n` (2–254, 1 = server); both persisted (`allowedIp`, `allowedIp6`); allocator sequence persisted |
| Peer name | Trimmed; non-empty; add max length (e.g., 64) and reject control characters (fork has no max, `WireGuardPeerService.java:477-483`) |
| `deviceId` | Optional; single peer per device if binding is used (phase 3); bound peers register `allowedIp` + `allowedIp6` for DNS mapping |
| `allowLanAccess` | Boolean, default `false`; IPv6 grants `fc00::/7` + `fe80::/10` in Full |
| `tunnelMode` | `FULL_TUNNEL` default; missing/null → `FULL_TUNNEL`; invalid input → 400 |
| `customAllowedIps` | IPv4 **and IPv6** CIDRs, canonical network form, stable-order dedup, ≤64 entries / ≤4,096 input chars total, at least one for CUSTOM; empty for other modes; IPv6 parser /0–/128 (`Ip6Utils.isIp6Range` pattern is not enough for canonicalization — add IPv6 CIDR value object) |
| Endpoint | `FIXED_IP`/`DYN_DNS` require valid IPv4/IPv6 literal or DNS name (no scheme, port, path); `EBLOCKER_DYN_DNS` uses existing `DynDnsService`; port fixed 51820; IPv6 endpoint rendered `[addr]:51820` and needs UDP 51820 allow in ip6tables |
| IPv6 tunnel availability | Full preflight: `features.enable.ip6=true`, global IPv6 on eth0, IPv6 forwarding, `ip6tables` NAT66, DNS enabled; missing prerequisites block Full (no leaky IPv4-only fallback) |
| MTU | Lite: wg default 1420 (IPv4). Full dual-stack: propose **1280** (IPv6 minimum, avoids outer IPv6/PPPoE fragmentation); not user-configurable first, verify throughput/PMTU (Q6) |
| DNS | `DNS = <ula>::1, 10.13.13.1` appended to client config for Full `FULL_TUNNEL` only when DNS preflight passes; Lite/LAN_ONLY/CUSTOM omit |
| Client config | `Address = <ipv4>/32[, <ula>::N/128]`, `PersistentKeepalive = 25`, `AllowedIPs` from Lite rule or Full dual-stack resolver, `Endpoint = <host>:51820`; IPv6 address/`::/0`/`DNS` only in Full |

Provisioning flow: create peer → allocate IPv4 + IPv6 address (Full) →
generate keys → persist → sync runtime peers (`apply-peers` helper, wg0
`AllowedIPs` contains both `/32` and `/128`) → refresh firewall (v4 + v6) →
return secret-free view. Failed runtime sync rolls back persisted peer and
re-syncs previous peers/firewall (fork pattern). Delete reverses order:
revoke runtime first, then delete persisted entry, refresh firewall.
Client config/QR is generated on demand from persisted peer + endpoint +
server public key; no placeholder endpoint, no fallback to OpenVPN endpoint
state (fork contract `WireGuardClientConfigurationService.java:30-44`).

### Routing, DNS, IPv6 tunnel and kill switch

#### Server data plane (IPv4 + IPv6)

- Kernel WireGuard `wg0` via `wg-quick@wg0.service`; eBlocker's firewall
  generators (not wg-quick hooks) own NAT/allow/LAN rules. IPv4 follows the
  fork (`TableGeneratorIp4.java:220-310`): UDP 51820 allow before generic
  server-mode restrictions, NAT44 masquerade for `10.13.13.0/24` out eth0
  independent of `masqueradeEnabled`, forwarding for active/authorized peers
  only, per-peer `allowLanAccess` rules with default deny, no Squid/Tor/DNS
  redirect for `wg0` in the fork.
- Extend `enableFirewall` state/signature with WireGuard server flag, active
  peer addresses and `allowLanAccess` (both families) through
  `NetworkServices`/`NetworkServicesBase`/`NetworkServicesUnix`/
  `FirewallConfigurationIp4`/`FirewallConfigurationIp6` and both table
  generators; refresh both `iptables` and `ip6tables` configs on every peer,
  LAN, mode or start/stop change (`apply_firewall_configuration IPv4|IPv6`).
- `TableGeneratorIp6` gets explicit `wg0` handling instead of reusing its
  LAN/Mobile stubs (`isMobileClient`/`mobileVpnServerActive` are TODO false,
  `autoInputForSource` hardcodes eth0, lines 338-350); no `wg0` packet enters
  the eth0 `local-redirects`/Squid chain.

#### IPv6 tunnel design (maintainer decision 2026-12-31)

**Address/prefix model (ULA + NAT66 by default):**

- Per-install ULA `/64` from RFC 4193 local space `fd00::/8`: random 40-bit
  global ID + `/64` (e.g. `fd12:3456:789a:1::/64`), generated once by the
  root helper from `/dev/urandom`, persisted in `/etc/wireguard/wg0.ip6`
  (`0600`), never regenerated on restart and preserved by backup (#94).
  Validate ULA (`fc00::/7`, `fd` set), `/64`, no overlap with eBlocker LAN
  prefixes (`Ip6PrefixMonitor`).
- Server tunnel address `<ula>::1/64` on `wg0`; each peer gets
  `<ula>::<n>/128` with the same host number `n` as its IPv4 address
  (`10.13.13.n/32` → `<ula>::n/128`, n = 2–254, `.1` = server), persisted as
  `WireGuardPeer.allowedIp6`. Dual-stack peers carry both `/32` and `/128` in
  `wg0` `[Peer] AllowedIPs`; client `Address` = `<v4>/32, <ula>::n/128`.
- **ULA inside the tunnel, NAT66 on egress** (no prefix delegation from the
  ISP, no GUA on `wg0`). eBlocker fans out from its own eth0 source address
  to WAN; LAN hosts see eBlocker's address too (return path works without
  advertising the ULA prefix to LAN). A later routed-prefix/NPTv6 option is
  out of first Full (Q14).
- **Hard prerequisite:** eBlocker must have a global IPv6 address on eth0
  (SLAAC /64) and IPv6 feature/forwarding enabled; otherwise Full is blocked
  in preflight (no leaky IPv4-only fallback). No DHCPv6 server or prefix
  delegation is added.

**Routing / forwarding / NDP / MTU:**

- IPv6 forwarding is already enabled by `enable_ip6` (`all/eth0.forwarding=1`
  when `features.enable.ip6=true`, `configuration.properties:513`); Full
  preflight verifies it. `wg0` gets `accept_ra=0`, `autoconf=0`,
  `use_tempaddr=0` (helper/sysctl hardening); no RA/PIO/DHCPv6 is sent into
  the tunnel — WireGuard is L3, peer addresses are static in the client
  config. LAN RA/RDNSS/deprecation behaviour (`Ip6RouterAdvertiser`) is
  unchanged; LAN clients are never routed into `wg0`.
- Data path: client source `<ula>::n` → `wg0` → FORWARD allow (below) →
  POSTROUTING `MASQUERADE` to eth0 (global IPv6 for WAN, eBlocker LAN address
  for LAN) → conntrack reverses replies to `wg0`. `ip -6 route` gets the
  connected `<ula>::/64 dev wg0` route from `wg-quick`; **no `ip -6 rule` /
  fwmark** is needed for SERVER mode. `ip6tables` (iptables-restore), not
  nftables, matches the existing firewall pipeline.
- MTU/PMTU: Lite keeps wg default 1420 (IPv4). Full dual-stack uses **MTU
  1280** on `wg0` and in the client config (IPv6 minimum; outer IPv6+UDP+WG
  overhead is 80 bytes and PPPoE WAN is 1492); ICMPv6 Packet Too Big
  (type 2) must not be dropped in INPUT/FORWARD; verify with
  `ping -6 -M do -s 1232`, `tracepath6`, TCP transfer and throughput;
  optional TCP MSS clamp for `wg0` if PMTU proves unreliable. No manual MTU
  field in the first Full increment (Q6).

**Firewall / NAT66 (ip6tables):**

- Extend `TableGeneratorIp6` with WireGuard state: `wg0` input, server
  `<ula>::1`, ULA `/64`, authorized peer `/128` set, per-peer
  `allowLanAccess` IPv6 set (validated canonical addresses only, mirroring
  the fork IPv4 `setWireGuardPeers` validation). `TableGeneratorIp4` gets
  the matching `wg0` DNS redirect and keeps fork IPv4 NAT/forward/LAN rules;
  both add UDP 51820 INPUT allow on eth0 when the server is active.
- **NAT PREROUTING (`-i wg0`):** DNS UDP/TCP 53 to `<ula>::1` →
  `DNAT <ula>::1:5300` (always); when the DNS firewall is enabled, all
  `wg0` DNS (UDP/TCP 53) is redirected to `<ula>::1:5300` (IPv4 analog
  `10.13.13.1:5300`). Do not jump `wg0` into the eth0 `local-redirects`
  chain, Tor redirects, malware redirects or Squid/HTTP(S)/HTTP3 ports —
  tunnel peers get routed/NAT + DNS only (parity with fork IPv4).
- **NAT POSTROUTING:** `-s <ula>::/64 -o eth0 -j MASQUERADE` (and IPv4
  `-s 10.13.13.0/24 -o eth0 -j MASQUERADE`) whenever the WireGuard server
  is active, independent of `masqueradeEnabled`/PLUG_AND_PLAY (as fork IPv4).
- **FILTER INPUT:** allow UDP 51820 on eth0 in both families before generic
  server-mode restrictions (TCP/51820 stays closed); allow DNS to local 5300
  via default accept; existing DoT/DoQ 853 rejects stay ahead of any allow;
  OUTPUT already drops ICMPv6 REDIRECT.
- **FILTER FORWARD (`-i wg0`):** whitelist order, after existing DoT/DoQ
  rejects: for each authorized peer allow `-s <peer>/128 -o eth0 -d 2000::/3`;
  if `allowLanAccess`, allow `-d fc00::/7` (ULA) and `-d fe80::/10`
  (link-local); then **reject all remaining `-i wg0` forwarding** (covers
  `ff00::/8`, `::/128`, non-global ranges). WireGuard cryptokey routing
  already enforces the peer source prefix. IPv4 keeps the fork rules
  (allow WAN, allow RFC1918/link-local only with `allowLanAccess`, reject
  otherwise). `allowLanAccess` is never implied by `LAN_ONLY`.
- **Leak/fail-closed:** WG rules exist only while Full/active/authorized;
  `AUS`, Developer deactivation, boot without Developer Mode and failed start
  remove NAT66/DNS/FORWARD rules and stop `wg0`, so no stale IPv6 forwarding
  survives. No RA is sent into `wg0`; LAN IPv6 RA/deprecation is untouched.

**DNS (now in scope for Full):**

- Full preflight requires the eBlocker DNS server enabled and reachable.
  Full `FULL_TUNNEL` client configs get `DNS = <ula>::1, 10.13.13.1`
  (IPv6 first). Lite, `LAN_ONLY` and `CUSTOM` omit automatic DNS; UI warns
  if custom routes cover/omit the resolver.
- WireGuard is L3: DNS is pushed via the client config `DNS =` directive
  (wg-quick/OS writes client resolv.conf; Android/iOS VPN DNS), **not** via
  RDNSS/RA or DHCPv6 (none inside `wg0`). eBlocker's own `/etc/resolv.conf`
  and LAN RDNSS are unchanged.
- `wg0` DNS UDP/TCP 53 is DNATed to local CoreDNS `:5300` (wildcard dual-stack
  listener, verified architecture fact) for both families; DoT/DoQ 853 are
  rejected by existing INPUT/FORWARD rules; DNS-over-HTTPS on 443 is not
  port-blocked (residual risk documented, same as LAN).
- Per-device DNS policy: `EblockerDnsServer` maps resolver config and
  `filteredPeers` by `Device.ipAddresses`. Bound peers must register their
  `allowedIp` and `allowedIp6` in that mapping (or a dedicated peer-address
  map consumed by `EblockerDnsServer`) so per-device resolvers/filtering
  apply; unbound peers must be included in the default filtered peer set.
  This is Phase 2b scope; without it tunnel DNS would bypass filtering.

**Client configuration examples:**

```ini
# Full, FULL_TUNNEL (dual-stack, current main design)
[Interface]
PrivateKey = <peer-private>
Address = 10.13.13.2/32, fd12:3456:789a:1::2/128
DNS = fd12:3456:789a:1::1, 10.13.13.1
MTU = 1280

[Peer]
PublicKey = <server-public>
PresharedKey = <peer-psk>
Endpoint = vpn.example.net:51820
AllowedIPs = 0.0.0.0/0, ::/0
PersistentKeepalive = 25
```

```ini
# Full, LAN_ONLY (no automatic DNS; client still needs Address/DNS from [Interface] above if desired)
AllowedIPs = 10.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16, 169.254.0.0/16, fc00::/7, fe80::/10
```

```ini
# Lite, FULL_TUNNEL (IPv4 only, no DNS, no IPv6 address -> IPv6 leak warning)
Address = 10.13.13.2/32
AllowedIPs = 0.0.0.0/0
```

#### Leak protection, kill switch and policy routing

- **No server-enforced kill switch:** `AllowedIPs = ::/0` and `DNS =` are
  routing/DNS instructions that hold while the tunnel is up. If the client
  tunnel goes down, the client OS may fall back to native IPv6/DNS; only a
  client-side firewall/kill-switch prevents that. Full UI must say this and
  preflight flags IPv6 leak risk; Lite is explicitly IPv4-only and warns.
- **Server-side fail-closed guardrails:** no WG rules or NAT66 when
  inactive/AUS; `allowLanAccess` default false; `wg0` source prefixes
  enforced by WireGuard; DoT/DoQ reject; DNS redirect on `wg0`; no RA/PIO
  into `wg0`; no LAN→WG routing; boot/deactivation teardown removes IPv6
  rules and ULA.
- **Policy routing/fwmark:** not needed for SERVER mode (kernel routes
  `<ula>::/64`/`10.13.13.0/24` via `wg0`, NAT via eBlocker firewall). Future
  PROVIDER mode (Q3 pending) would reuse the OpenVPN-style `fwmark`/
  policy-routing pattern for IPv4 and IPv6 (`vpn_policy_reconfigure`,
  `openvpn_setclientroute_ip6`, `TableGeneratorIp6` `vpn-router`) plus
  fail-closed drop rules for a kill switch; out of scope here.

### Coexistence with OpenVPN and Tor

- **OpenVPN server (eBlocker Mobile):** both servers alter firewall rules
  and VPN access. Fork has no exclusion check. Recommendation: **hard gate**
  — switching to `LITE`/`FULL` fails (409 `openvpn_server_active`) while
  `dataSource.getOpenVpnServerState()` is true; the UI explains that Mobile
  must be disabled first. This also avoids mixing with Mobile's unfinished
  IPv6 path (`TableGeneratorIp6` mobile helpers are TODO).
- **OpenVPN client (VPN Connect/outgoing profiles):** independent data plane
  (`tun33` + IPv4/IPv6 policy marks); WireGuard server can coexist, but show
  a warning if active VPN Connect profiles exist; not blocked. No route/mark
  overlap because server mode uses no fwmark; WG NAT66 and VPN Connect `ip -6
  rule` marks are separate (test LAN IPv6 devices on VPN Connect while Full
  runs).
- **Tor:** transparent proxy, unrelated to inbound UDP/51820; no conflict,
  no gating. `wg0` peers are not sent to Tor redirects (parity with fork).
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
   short description, **Preflight** panel (rows: pass/warn/fail + measured
   values, incl. IPv6 feature/global address/forwarding/ip6tables NAT66, DNS
   enabled, ULA, MTU), warnings (Lite: IPv4-only + IPv6 leak; Full: IPv6
   via NAT66 + DNS pushed + no client kill switch; experimental), `Apply`
   with confirmation; status line (mode, `wg0` v4/v6 addresses, prefix,
   service, peer count, DNS push state, error).
2. **Server endpoint**: type + host (IPv4/IPv6/DNS), server public key
   (public only), UDP 51820 info (v4/v6 INPUT allow).
3. **Peers** (Lite + Full): table (name, IPv4 address, IPv6 address in
   Full, bound device, latest handshake, rx/tx), create/delete, QR + config
   download, `allowLanAccess` switch (grants RFC1918 + ULA/link-local in Full).
4. **Routing** (Full only, hidden when `capabilities.routingApi` is false):
   per-peer mode select `FULL_TUNNEL` / `LAN_ONLY` / `CUSTOM` + mixed
   IPv4/IPv6 CIDR textarea with resolved `AllowedIPs` preview (v4 + v6),
   warning when `LAN_ONLY` and `allowLanAccess` is off, note that DNS is
   pushed only for `FULL_TUNNEL`.
5. **IPv6 / DNS panel** (Full): ULA prefix, server `<ula>::1`, global IPv6
   availability, DNS push `DNS = <ula>::1, 10.13.13.1`, MTU 1280, NAT66
   status; explanation that no RDNSS/DHCPv6/RA is used inside the tunnel.
6. **Danger zone**: `Reset WireGuard data` with confirmation (wipes ULA,
   keys, peers, DNS/MTU settings); link to existing Developer logs tab.

### Activation, deactivation and rollback

- **Apply LITE:** run IPv4 preflight (hard failures block, warnings require
  explicit confirmation, incl. IPv6-enabled-on-LAN warning), persist mode,
  ensure server key/config via helper `init`, sync peers, start
  `wg-quick@wg0.service` (helper), `NetworkStateMachine.updateFirewall()`,
  verify `wg show wg0` + UDP 51820 + IPv4 firewall, return status.
- **Apply FULL:** run IPv4 + **IPv6/DNS preflight** (IPv6 feature, global
  IPv6, forwarding, `ip6tables` NAT66, DNS enabled, ULA/MTU); ensure server
  key + ULA (`init`), allocate/validate `allowedIp6`, sync peers (wg0 gets
  IPv6 addresses/AllowedIPs), start/restart `wg-quick@wg0.service`, upgrade
  to MTU 1280, refresh IPv4+IPv6 firewall, verify `wg show`, `ip -6 addr`/
  `route`, `ip6tables` NAT66/DNS/FORWARD counters, DNS resolution via pushed
  resolver, then status. If any IPv6/DNS step fails: helper stop, remove
  runtime `wg0.conf`, refresh both firewalls, restore previous mode (or
  `AUS`), report error; never leave `wg0` up without its IPv6 rules or vice
  versa.
- **Switch LITE ↔ FULL:** `LITE → FULL` runs IPv6 preflight, generates ULA if
  missing, re-syncs peers and refreshes ip6tables (brief reconnect);
  `FULL → LITE` removes IPv6 address/AllowedIPs from runtime and rendered
  config, removes WG/WG-NAT66 rules from ip6tables and DNS push, refreshes
  firewall, restores IPv4-only warning.
- **Switch to AUS:** helper `stop`, remove runtime `wg0.conf` (keep keys/
  peers/ULA), refresh IPv4+IPv6 firewall, verify no `wg0`, no UDP/51820
  listener, no `wg0`/NAT66 rules in ip6tables.
- **Developer Mode deactivation** (`DeveloperModeService` teardown listener,
  line 138): forced full teardown + wipe (mode file, DataSource peers/
  endpoint/state/id sequence, `/etc/wireguard/wg0.{conf,key,pub,ip6}`, temp
  files, role/ULA), refresh IPv4+IPv6 firewall. Same on invalid/mismatched
  activation token at startup and on `factory_reset`.
- **Boot:** never start before Java gate; if Developer Mode inactive, stop
  stale `wg0`, ensure IPv4 and IPv6 firewalls have no WG/NAT66 rules.
- **Backup restore until #94:** restore path forces teardown (`AUS` + wipe)
  so restored devices/users never meet stale peers or ULA; exact hook is a
  builder detail (e.g., call from `RestoreFromBackupService`/import
  completion or a started listener).
- **Explicit Reset:** stop, wipe keys/peers/endpoint/mode/ULA/DNS/MTU
  settings, refresh IPv4+IPv6 firewall.

### Backup and restore dependency (#94)

Fork's provider (`WireGuardBackupProvider`, backup version 6) is a good
semantic reference but cannot be copied onto main's version 7. #94 must
decide:

- new backup version (e.g., 8) with provider appended to
  `CURRENT_ENTRY_NAMES` and version-specific crypto labels/attributes
  (`ConfigurationBackupService.java:110-130,192-232`);
- `eblocker-config/wireGuard.json` containing experiment/server enabled
  intent, endpoint, peers (private/preshared encrypted with backup password),
  IPv6 fields from this revision (server ULA `/64`, per-peer `allowedIp6`,
  DNS/MTU settings, IPv6 tunnel enablement), peer ID sequence, server
  identity; never plaintext secrets; missing password → omit WireGuard data
  and leave experiment `AUS` with `NO_PASSWORD_WIREGUARD_NOT_IMPORTED`;
- import lifecycle hooks (fork added `prepareImport`/`finishImport` to
  `BackupProvider`): quiesce runtime to `AUS` before any provider mutates
  state, restore semantic state, re-enable only after all providers succeed;
  failure leaves experiment `AUS`;
- restore server private key (and ULA prefix) via validated owner-`icapd`
  transfer file(s) under `/opt/eblocker-icap/tmp` (fix fork doc's `/tmp`
  wording), validate ULA uniqueness/no LAN overlap, derive public key and
  regenerate `wg0.conf` + IPv4/IPv6 firewall via helper;
- roundtrip test: server public key unchanged, ULA prefix unchanged, peer
  IDs/IPv4/IPv6 addresses/keys usable, routing/LAN policy intact, `wg0`
  peer set + IPv4/IPv6 firewall consistent, DNS push restored, OpenVPN
  unaffected.

Until #94 lands, backup export omits WireGuard and restore/factory reset
forces `AUS` + wipe.

### Packaging, dependencies, systemd and hardening

- Add `wireguard-tools` to `eblocker-icapserver/src/deb/control/control`
  `Depends` (line 8 has `openvpn`, no WG); verify APT repo/pin availability
  (Debian 12) on VM106 — no new image needed if APT install works. Rely on
  the in-kernel `wireguard` module (Debian 12 generic cloud kernel); preflight
  checks `/sys/module/wireguard` (or helper `modprobe -n wireguard`) and fails
  clearly if missing. No `wireguard-go` fallback in this experiment.
- **IPv6/DNS prerequisites for Full (no new package expected, verify live):**
  `ip6tables` with NAT table present (used by existing `apply_firewall_configuration IPv6`),
  `features.enable.ip6 = true` (`configuration.properties:513`), global IPv6
  address on eth0, IPv6 forwarding enabled by `enable_ip6`, `ip6tables-restore`
  support for IPv6 `MASQUERADE`/`DNAT`; CoreDNS `:5300` dual-stack listener;
  `wg-quick` accepting a dual-stack `Address` line and MTU 1280. Preflight
  checks all of these and blocks Full otherwise; no DHCPv6/radv packages.
- Config keys (`configuration.properties` + regenerated
  `docs/configuration-reference.md`): `wireguard.command = /usr/bin/wg`,
  `wireguard.server.command = wireguard-server-control` (fork
  `configuration.properties:498-500`); port fixed in code; optional
  `wireguard.ipv6.mtu = 1280` (or fixed constant first, Q6).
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
  owns all IPv4/IPv6 rules, refreshed after each start/stop. wg0 sysctls
  (`accept_ra=0`, `autoconf=0`, `use_tempaddr=0`) are applied by helper
  (sysctl/systemd-sysctl) after interface creation; `enable_ip6` remains the
  authority for `all/eth0.forwarding`.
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
| Baseline external connections | existing Developer tools (`ping`/`traceroute`/`dns` helpers, `developer_diag`) and current peer/OpenVPN status | WAN IPv4 **and IPv6** reachable and DNS resolving before switch; record status |
| IPv4 state | helper/system read: `ip -4 route`, `ip -4 addr`, no existing `wg0` | no stale `wg0`; default IPv4 route present |
| IPv6 state (Full hard gate) | `featureToggleRouter.isIp6Enabled()`, `ip -6 addr`/`route`, `/proc/sys/net/ipv6/conf/all/forwarding`, `ip6tables -t nat -L`, `modinfo wireguard`/`/sys/module/wireguard` | IPv6 feature on, global IPv6 on eth0, forwarding=1, ip6tables NAT available; otherwise block Full with clear remediation (Lite only warns "IPv4-only, IPv6 may bypass") |
| DNS / resolver | `eblockerDnsServer.isEnabled()`, query resolver from LAN/device (`dig`/`developer_diag dns`), `ss -lunp` on 5300, `dig @<ula>::1` after start | Full: DNS enabled + baseline resolves + CoreDNS reachable; Lite: baseline resolves, warn no DNS pushed |
| IPv6 tunnel prerequisites (Full) | validate/generate ULA (`fd00::/8`, /64, no LAN-prefix overlap), space for `/128` peers, MTU 1280 / `wg` dual-stack `Address` support | all pass; fail closed if ULA invalid or no free peer addresses |
| Return path / endpoint reachability | endpoint host resolves to device WAN IP (or DynDNS hostname available), UDP 51820 not in use (`ss -lunp`), firewall baseline; after start: `wg show wg0` latest-handshake + rx/tx > 0 and ping `10.13.13.1` / `<ula>::1` from real client | endpoint configured, port free, handshake + both-family pings succeed; v6 return path works via NAT66 |
| Throughput baseline | timed download from a LAN host/direct WAN and through tunnel (IPv4 and IPv6: `curl -4` and `curl -6 -o /dev/null -w '%{speed_download}'`; `iperf3` only if present, no new package) | record baseline; after switch compare within tolerance (e.g., ≥50% of direct baseline) for both families and report; regression blocks promotion |
| Prerequisites | kernel module available (`/sys/module/wireguard` or helper check), `/etc/wireguard` absent/clean, `wireguard-tools` installed, disk space in `/opt/eblocker-icap/tmp`, global IPv6 (Full) | all pass; otherwise clear error |

#### Switch, verification and rollback flow

1. `GET /preflight?targetMode=…` — hard checks pass; warnings confirmed.
2. `PUT /mode {mode}` — persist, helper `init` (keys, ULA, conf), sync peers,
   start `wg0`, refresh IPv4+IPv6 firewall.
3. Verify: `wg show wg0` (listening, peers, handshake), `ss -lunp` shows UDP
   51820, `ip route` has `10.13.13.0/24 dev wg0` (and `ip -6 route` has
   `<ula>::/64 dev wg0` in Full), `ip6tables -t nat -S`/`-S` has wg0 DNS
   DNAT, NAT66 masquerade, FORWARD allow/reject, `NetworkStateMachine` state
   consistent; from real clients (IPv4-only, dual-stack, IPv6-only):
   import config, handshake, ping `10.13.13.1` / `<ula>::1`, IPv4 egress,
   IPv6 egress (must show eBlocker WAN IPv6, not native), DNS `A`/`AAAA` via
   pushed resolver, external DNS redirected/blocked, DoT/DoQ blocked,
   LAN access allowed/denied per `allowLanAccess`, return traffic, throughput
   v4/v6; from device: counters/logs without secrets.
4. Rollback: `PUT /mode {previousMode}` (or `AUS`) → helper stop, remove
   runtime `wg0.conf` if AUS, refresh IPv4+IPv6 firewall, verify `wg0` gone,
   UDP 51820 closed, no WG/NAT66 rules in ip6tables, client direct
   connectivity and DNS restored. Full wipe via `POST /reset` or Developer
   Mode deactivation. Record evidence (counters, config without keys,
   command outputs), never keys.

**Verification matrix (Phase 2b acceptance):**

| Scenario | Expected result |
| --- | --- |
| Dual-stack client, Full `FULL_TUNNEL` | Handshake; IPv4 + IPv6 egress via eBlocker WAN; `curl -4`/`curl -6` succeed; DNS A/AAAA via pushed `<ula>::1, 10.13.13.1`; `AllowedIPs` dual-stack; MTU 1280, large packets pass |
| IPv6-only client, Full `FULL_TUNNEL` | IPv6 egress + DNS work via NAT66; no IPv4 dependency |
| IPv6 disabled or no global IPv6 on eBlocker | Full preflight blocks (409) with remediation; Lite can run IPv4-only with explicit IPv6 leak warning |
| Leak probes, Full | With tunnel up: client IPv6 egress IP = eBlocker WAN IPv6 (`test-ipv6`/echo); external DNS redirected; DoT/DoQ 853 rejected; no IPv6 route via eth0. Tunnel down: client-side fallback possible → UI warning; server has no stale rules |
| `LAN_ONLY` (v4 + v6) | Client reaches RFC1918 + `fc00::/7`/`fe80::/10` only when `allowLanAccess=true`; `2000::/3` not via tunnel; no DNS pushed; LAN sees eBlocker source |
| `CUSTOM` mixed v4/v6 | Resolved `AllowedIPs` equals canonical list; invalid IPv6 CIDR → 400; routing change does not restart `wg0`; only listed families routed |
| `allowLanAccess=false` | `-i wg0 -d fc00::/7`/`fe80::/10` rejected; global `2000::/3` allowed; no leak into LAN |
| OpenVPN Mobile / VPN Connect | Mobile on blocks WG (409); VPN Connect profiles warn and coexist (IPv4/IPv6 devices unaffected) |
| AUS / Developer deactivation / reboot inactive / factory reset | No `wg0`, no UDP 51820, no WG/NAT66 rules in ip4+ip6 tables, keys/ULA wiped on forced teardown; no DNS push |
| Throughput / return path | IPv4 + IPv6 handshake counters both directions > 0; throughput within agreed tolerance; `<ula>::1` and `10.13.13.1` ping |

#### Failure handling

- Preflight hard failure: no state change, 409 with failing check ids.
- Helper/runtime failure during apply: stop `wg0`, remove runtime config,
  refresh IPv4+IPv6 firewall, restore previous persisted mode, return error.
  IPv6/DNS partial failure (e.g. ULA added, NAT66 apply failed) also stops
  `wg0` and reverts to the previous mode; never run Full with IPv4 rules only.
- Boot failure: runtime stays down, mode/status shows error, no restart loop
  beyond existing retry policy; next successful start re-applies. If IPv6
  prerequisites disappeared (no global IPv6), Full boots fail-closed (no
  `wg0`/v6 rules) and reports; Lite can still start if selected.
- Peer sync/persist failure: rollback runtime and persisted state as fork
  does; IPv4+IPv6 firewall refreshed even on failure.
- Concurrent requests serialized; idempotent re-apply (`cmp` in helper) avoids
  unnecessary `wg-quick` restarts; LITE↔FULL is the only transition that
  intentionally re-syncs peers to add/remove IPv6 addresses.

#### Security review points

- Default posture unchanged; experiment routes 403 without Developer Mode and
  `AUS` runtime is absent; no static route, IPv4 or IPv6 rule leaks; IPv6
  `wg0` rules only exist while Full is active.
- Secret handling: private/preshared keys encrypted at rest, server key/ULA
  root 0600, helper validates transfer files (regular, owner `icapd`, link
  count 1), no keys in argv/env/URLs, config/QR responses `no-store`, no keys
  in logs/diagnostics/evidence.
- Input validation server-side below controller boundary (mixed IPv4/IPv6
  CUSTOM CIDRs with canonicalization, endpoint host incl. IPv6 literal, ULA
  prefix, names, peer ids, `/128` allocation); no shell interpolation with
  user input; reject IPv6 addresses outside `<ula>::/64`, zone IDs or `%`
  in persisted fields.
- IPv6 forwarding/NAT66 scope: `wg0` FORWARD default-deny except global
  `2000::/3` and (with `allowLanAccess`) `fc00::/7`/`fe80::/10`; no RA/PIO/
  DHCPv6 into `wg0`; no LAN→`wg0` routing; no `wg0` jump into eth0
  `local-redirects`/Squid/Tor chains; DoT/DoQ reject stays ahead of allows;
  UDP 51820 INPUT only while server active (TCP/51820 closed).
- systemd hardening: add only `/etc/wireguard` to writable paths; keep
  `ProtectSystem=strict`, `PrivateTmp=true`; helper runs via `script_wrapper`
  allowlist; `wg-quick@wg0` lifecycle owned by backend and never enabled;
  IPv6 sysctls via systemd-sysctl/helper, not direct host edits.
- Fail-closed lifecycle: Developer deactivation, invalid token, factory
  reset, backup restore and boot without Developer Mode all stop runtime,
  clear IPv4+IPv6 firewall and wipe state (incl. ULA) as specified.
- Privacy/leaks: Full UI accurately names IPv6 NAT66, pushed DNS and the
  missing client kill switch; Lite warns IPv4-only IPv6 leak; preflight
  records IPv6/DNS/throughput; no packet capture; no traffic inspection by
  the experiment itself; ULA random (no MAC/serial derivation); no client
  private keys/IPv6 addresses in logs beyond public status data.
- Never log: WireGuard server/peer private keys, preshared keys, rendered
  client configs/QR payloads, backup passwords, developer activation keys/
  tokens, admin JWTs, key transfer file contents. Public keys and handshake/
  byte counters are acceptable in status API/debug logs.

## Phased implementation plan

Estimates are rough engineering days for one developer, including tests and
VM106 verification; no implementation has started.

| Phase | Scope / tasks | Estimate | Acceptance tests |
| --- | --- | --- | --- |
| 0. Spike (this PR) | Branch inventory, Lite/Full diff, port map, design, IPv6/DNS spike (main + fork), decisions, open questions | done (0.5–1 d + 0.5 d round 2) | Evidence files round 1+2, doc review, links/diff checks |
| 1. Proto Lite (developer-only, IPv4) | Port data model + DataSource persistence; helper script + `wireguard-tools` dependency + `/etc/wireguard` writable path; IPv4 firewall/routing integration; `WireGuardServerService`/PeerService/ClientConfigurationService gated by Developer Mode + mode file; developer API (`status`, `mode`, `preflight`, `endpoint`, `peers`, `lan-access`, `client-config`, `qrcode`, `reset`); Vue 3 Developer tab (mode switch, IPv6 leak warning, endpoint, peers/QR); teardown listener + boot gate + restore/Factory reset wiring; IPv6 preflight facts (read-only); DE/EN i18n; JUnit/Vitest tests; docs | 4–6 d (+0.5 d IPv6 preflight facts) | `AUS→LITE` preflight passes; `wg0` up, UDP/51820 open, IPv4 NAT/LAN rules present; real client handshake + IPv4 full tunnel + return path; `LITE` routing API returns 404; no WG rules in ip6tables; IPv6-active networks show leak warning; Developer deactivation stops `wg0`, removes firewall/keys/peers; reboot without Developer Mode leaves no `wg0`; OpenVPN server active blocks with 409; no keys in logs; suite + VM106 |
| 2a. Full routing (IPv4) | `LAN_ONLY`/`CUSTOM`/`FULL_TUNNEL` validator/resolver (port + `Ipv4Cidr` + IPv6 CIDR value object); `PUT .../peers/{id}/routing` active only in `FULL` (404 otherwise); routing editor in Developer tab (mixed v4/v6 CIDRs); LAN_ONLY warning; dual-stack config rendering; DNS/MTU fields; tests incl. routing API, resolver, validators, migration defaults | 2–3 d | `FULL` exposes routing API; `LITE` 404 and UI hidden; generated `AllowedIPs` match modes (`FULL_TUNNEL` v4 `0.0.0.0/0`; IPv6 parts activate in 2b); invalid mixed CUSTOM → 400; routing change doesn't restart `wg0`; downgrade to LITE behaves as documented |
| 2b. IPv6 tunnel + DNS (Full completion) | ULA `/64` generation/persistence in `wg0.ip6` + `allowedIp6` allocator; dual-stack `wg-quick` config (Address, ::/0, MTU 1280); extend `enableFirewall` signature for WG state/peers both families; `TableGeneratorIp6` wg0 DNS DNAT/NAT66/FORWARD allow+reject, IPv4 wg0 DNS redirect; `TableGeneratorIp4` DNS; UDP 51820 IPv6 INPUT; eblocker-coredns reachability on `<ula>::1:5300`; `DNS =` push for Full FULL_TUNNEL; per-device/filtered peer DNS mapping for `allowedIp`/`allowedIp6`; sysctl `wg0.accept_ra=0`; IPv6 preflight; UI IPv6/DNS panel; tests + VM106 dual-stack matrix; docs | 4–5 d | Full dual-stack verification matrix passes: handshake, IPv4+IPv6 egress and return path, IPv6-only client, DNS A/AAAA via pushed resolver, external DNS redirected/blocked, DoT/DoQ rejected, `allowLanAccess` v6 allow/deny, LAN_ONLY/CUSTOM v6, leak probes, MTU 1280, throughput v4/v6; no global IPv6 → Full blocked with remediation; AUS/deactivation leaves no `wg0`/NAT66/ip6tables WG rules; no keys in logs |
| 3. Hardening / parity (optional) | Device/user authorization (`wireGuardEnabled` on Device/UserModule, selector, UsersBackupProvider/converter), telemetry/diagnostics UI, throughput tuning, peer name limits, `wg syncconf` evaluation; boot guard extension; IPv6 DNS mapping polish | 2–3 d | Denied bound peer absent from `wg0` and IPv4/IPv6 firewall; status telemetry accurate; authorization + DNS mapping tests; no regressions on device/user export/import |
| 4. Remaining (separate issues) | Routed-prefix/NPTv6 option (no NAT66), Squid/proxy interception for tunnel peers, IPv6 for outgoing provider mode (`fwmark`/kill switch), backup provider v8 + import hooks (#94, incl. ULA/allowedIp6), Pi/kernel validation | 3–5 d+ | Routed prefix option or explicit decision; backup roundtrip preserves server key/ULA/peers/policy/IPv6 firewall consistent; OpenVPN unaffected; provider proto if chartered |

**Effort impact of the IPv6 decision:** Full grows from 2–4 d to 6–8 d
(2a + 2b; **+4 d**), and Phase 4 IPv6/DNS work moves into Full (Phase 4 now
only optional extensions + provider + #94). Phase 1 stays 4–6 d (IPv4-only
prototype with IPv6 leak warning); total to first complete Lite+Full
experiment ≈ **12–17 d** (was 8–13 d). If both Lite and Full must be
selectable from day one, Phase 1+2a+2b ≈ 10–14 d.

**First developer-only increment:** Phase 1 (Lite, server-only, IPv4
`FULL_TUNNEL`, no routing API, no Device/User schema, no backup provider, no
IPv6/DNS promise, explicit IPv6 leak warning). Phase 2a+2b completes "Lite
and Full" in the Developer menu; Full is not exposed until the IPv6/DNS
matrix passes.

## Maintainer decisions (2026-12-31)

- **Q2 — Lite first: answered.** Phase 1 Proto Lite (developer-only, IPv4)
  ships first; Phase 2 (2a IPv4 routing API/editor, 2b IPv6 tunnel + DNS)
  follows. Design retains the recommended phasing.
- **Q5 — IPv6: answered "IPv6-Tunnel sofort mitdesignen" (option 3, not
  warning-only).** Replaced the round-1 warning-only recommendation: Full now
  includes an explicit IPv6 ULA tunnel (`::/0` in `FULL_TUNNEL`, IPv6
  LAN_ONLY/CUSTOM routes), ip6tables NAT66 + FORWARD policy, DNS
  push `<ula>::1, 10.13.13.1` with DNAT to CoreDNS `:5300`, leak guardrails
  and a dual-stack verification matrix as designed above. Implementation is
  Phase 2b; Lite remains IPv4-only with an explicit leak warning (no Full
  fallback without IPv6 prerequisites).
- **Q3 — Server-only vs outgoing provider: pending** (digest card pending).
  Left open; provider mode is not part of this experiment or phases 1–3.
- **All other questions (Q1, Q4, Q6–Q13) remain open** with the proposed
  defaults in this doc; Q4/Q6/Q10/Q11 were updated to reflect IPv6/DNS.
- **New Q14 (IPv6 addressing):** ULA + NAT66 is the proposed default for
  first Full (no ISP PD required); confirm NAT66 acceptance vs waiting for a
  routed-prefix/DHCPv6-PD or NPTv6 option.

## Open questions / decisions for the maintainer

1. **Reuse vs rebuild:** port the fork's server backend/helper/firewall/tests
   to `main` (recommended) vs rebase/cherry-pick the 4.1 branches? *(open)*
2. **Lite first vs Lite+Full together:** Phase 1 then Phase 2 (recommended),
   or both modes in the first experiment build? *(answered: Lite first)*
3. **Server-only scope:** confirm no outgoing provider mode here; provider
   mode gets its own design later. *(pending digest card)*
4. **Routing API in single binary:** static route returning 404 unless `FULL`
   (recommended) vs 409; and `FULL → LITE` renders IPv4 `FULL_TUNNEL` while
   keeping stored policy/IPv6 fields inactive (recommended) vs rejecting
   non-full-tunnel peers? *(open)*
5. **IPv6 scope:** warning-only IPv4 `FULL_TUNNEL` first vs blocking Full
   unless IPv6 is disabled; explicit IPv6 tunnel after firewall/NAT design.
   *(answered: IPv6 tunnel designed now; updated in this revision)*
6. **DNS/MTU:** Full now pushes DNS for `FULL_TUNNEL` and proposes MTU 1280
   for dual-stack; confirm no manual DNS/MTU fields in first Full (Q6 revised,
   open) or add optional MTU/DNS overrides.
7. **Authorization:** defer Device/User `wireGuardEnabled` schema and
   `UsersBackupProvider` changes to Phase 3 (recommended) vs parity now?
   *(open; DNS mapping for bound peers still needed in 2b)*
8. **Persistence:** DataSource for peers/endpoint + developer file for mode
   (recommended) vs all state under `/opt/eblocker-icap/developer/wireguard/`?
   *(open; ULA + keys in `/etc/wireguard/wg0.ip6`, `wg0.*`)*
9. **OpenVPN coexistence:** hard-block while eBlocker Mobile (OpenVPN server)
   is on (recommended) vs warn; active VPN Connect profiles block or warn?
   *(open)*
10. **Backup (#94):** defer provider so restore/factory reset forces `AUS` +
    wipe (recommended) vs gate the experiment on #94? *(open; #94 must
    include ULA/`allowedIp6`/DNS/MTU fields)*
11. **Packaging/systemd:** approve `wireguard-tools` dependency,
    `/etc/wireguard` in `ReadWritePaths`, kernel-module-only, no Pi test, and
    IPv6 prerequisites (ip6tables NAT66, global IPv6, forwarding, DNS) —
    no new package expected? *(open, IPv6 scope added)*
12. **API namespace:** `/api/adminconsole/developer/wireguard/*` (recommended)
    vs reusing fork paths `/api/adminconsole/wireguard/*`? *(open)*
13. **Teardown destructiveness:** Developer deactivation wipes peers, server
    keys, ULA and mode file (recommended fail-closed) vs keeps config
    disabled? *(open)*
14. **IPv6 addressing:** ULA `/64` + NAT66 to eBlocker eth0 global IPv6
    (recommended for first Full; no ISP PD needed) vs routed prefix/NPTv6 or
    waiting for DHCPv6-PD? *(new, open)*

Open count: **Q3 pending, 11 open** (Q2/Q5 answered; Q14 added).

## Spike evidence and reproduction

Evidence: `/var/lib/eblocker-vm/evidence/design-issues/wireguard-93/`
(round 1: `REPORT.md`, `branch-meta.txt`, `wg-file-inventory.txt`,
`wg-commit-inventory.txt`, `main-vs-fork-notes.txt`; round 2:
`REPORT-round2.md`, `round2/` logs with IPv6/DNS facts, fork re-check and
checks). No fork files were modified, no remotes/refs were added to the
working repository, no secrets were collected, and temporary clones under
`/tmp/opencode/wg93` and `/tmp/opencode/wg93-r2` were removed after capture.
