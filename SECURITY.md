# Security Policy

## Supported versions

The current release line in this repository is **4.7.x** (release preparation
for **4.7.0**, version bump `4.6.14` → `4.7.0`; at preparation time the
published snapshot remains `v4.6.14`, Release ID `505269868`, tag `v4.6.14` →
merge `f033ec54`; hotfix for the 4.6.13 device-export regression (DEFECT-1)
on top of all 4.6.13 contents — CalimerO76 backlog fixes,
backup/restore/factory-reset security, central domain rules, UI features,
CoreDNS `0.9-13` with `cachestats`, and the 4.6.12 boot-time Developer-Mode
guard plus 4.6.11 Developer Mode/license service; JDK 21 build toolchain,
Java 17 runtime bytecode, Node 24 and the modernized Vue 3/Jetty 12
codebase; 4.6.13 released as `v4.6.13`, Release ID `505189937`, tag
`v4.6.13` → merge `1b4644b5`).

| Version | Supported |
| --- | --- |
| 4.7.x (current release line / modernization branch) | Yes — security fixes are prepared here (4.7.0 preparation; published snapshot remains `v4.6.14`) |
| <= 4.6.x | No (provided as-is; upgrade to a current image) |

Appliance images/packages are assembled from multiple repositories
(`eblocker-squid`, `eblocker-coredns`, `eblocker-network-tools`,
`eblocker-lists`, etc.). If you use a vendor or community build, confirm
its support window with the image provider. Do not include secrets or
exploit details in public issues when asking about support status.

## Reporting a vulnerability

Please report security vulnerabilities **privately** using GitHub Security
Advisories on this repository:

<https://github.com/eblocker/eblocker/security/advisories/new>

(Repository **Security** tab → **Report a vulnerability**.)

If private advisories are not enabled or unavailable to you, open a minimal
public issue asking maintainers for a private reporting channel — do not
include vulnerability details, proofs of concept, credentials, or affected
user data in the issue.

Helpful report contents:

* affected version/commit and component (backend/ICAP, certificate
  validator, UI, packaging/scripts, docs);
* environment (appliance image, Debian version, configuration relevant to
  the issue);
* reproduction steps or a minimal proof of concept;
* impact assessment and any known mitigations;
* redacted logs/screenshots (remove tokens, passwords, license keys,
  device names, MAC/IP addresses, diagnostic bundles).

**Do not open public issues or PRs for vulnerabilities**, and do not test
against devices or networks you do not own or have permission to test.

We aim to acknowledge reports via the advisory thread and coordinate
disclosure; please allow time for a fix before publishing details. This
repository does not currently define a bug bounty program or guaranteed
response SLA.

## Known security baseline and open items

See [docs/SECURITY_AUDIT.md](docs/SECURITY_AUDIT.md) for the current
findings summary (fixed, partially fixed, remaining) and
[docs/adr/0008-security-baseline-and-password-reset-boot-proof.md](docs/adr/0008-security-baseline-and-password-reset-boot-proof.md).

Implemented on the modernization branch (verify test/CI/on-device results
before relying on a release):

* **4.7.0 release preparation (in preparation; 2027-01-02; version bump
  `4.6.14` → `4.7.0`; published snapshot remains `v4.6.14` until release; no
  new 4.7.0 VM/RPi images — latest VM 4.6.4, latest RPi 4.6.8, Pi off/not on
  site):** security-relevant changes: per-device fail-closed Tor strict mode
  incl. IPv4/IPv6, QUIC and outage states (CoreDNS `0.9-14` `strictrefuse`)
  with strict probe-helper hardening and honest restore verification;
  root-only updater and DHCP logs (`/var/log/eblocker-updater`,
  `/var/log/eblocker-dhcp`, `0700 root:root`) with TOCTOU-safe helpers
  (`updater-log-run`, `eblocker-dhcp-log`) and race-safe postinst migrations;
  root-safe diagnostics read/publish (C-1 fix: strict argv/output-dir
  validation, `log-read-safe` no-follow reads, `publish-tree` without
  recursive chown, 16/64 MiB log caps); WireGuard Phase 4 device/user
  authorization and peer binding with fail-closed reconciliation plus v7
  backup encryption of all WireGuard private/preshared keys; SSL exception v7
  backup/restore with per-value AES-256-GCM encryption, atomic rollback and
  oversized audit-ID partial import; OpenVPN client configuration encryption
  in v7 backups; backup format detection and dry-run validation before
  mutation; diagnostics anonymization (SHORT/SUPPORT redaction engine,
  SecretGuard, preview/one-time download, independent verification scanner,
  DEFECT-01..05 fixes); history archive and USB-verified factory reset with
  root helpers (no-follow handles, caps, proof pinning); updater restart
  bundling/reboot gate/drain and lock/marker hardening; bounded event
  persistence drain; Dependabot bumps (Maven Wrapper `3.4.1`, enforcer
  `3.8.0`, zxing `3.6.0`, vite `8.4.6`, vue-tsc `3.4.5`). Prep checks:
  Maven 4682 icapserver tests (0 failures/errors, 7 skipped) + 86
  certificate-validator + baseconfig 0; UI Vitest 105 files / 1382 tests,
  typecheck + SPA builds; Go license-server and CoreDNS Go tests (6
  packages); CI shell/helper suites incl. `test-dhcp-log-hardening` 33 PASS;
  VM106 follow-up live QA PASS with exact released 4.6.14 baseline restored;
  config reference 457 keys (no new configuration key in the final hardening
  follow-ups); no tag/GitHub Release/APT sync in preparation. Evidence:
  `/var/lib/eblocker-vm/evidence/4.7.0/prep/`,
  `/var/lib/eblocker-vm/evidence/qa-followups-final-vm106/REPORT.md`.
* **4.6.14 hotfix: device export over the real HTTP server (PR #78, commit
  `0878e9ee`, merge `3da3eaf6`; released as `v4.6.14` — Release ID
  `505269868`, tag object `55d1fb47…` → merge `f033ec54`, workflow
  `52953828081` success 12m06s, 42 assets, APT sync 505 checks OK, VM106
  **65/65 PASS** with DEFECT-1 fixed live):** fixes the 4.6.13 DEFECT-1 where
  `/api/adminconsole/devices/export?format=csv|tsv|xlsx` returned HTTP 400
  (`format` is reserved by the HTTP server media-type negotiation) and the
  no-`format` request returned HTTP 500 (route lacked `.noSerialization()`,
  raw `ByteBuf` passed to Jackson). The route now returns a raw response
  (`.noSerialization()`) and takes the non-conflicting `type` query parameter
  (`?type=csv|tsv|xlsx`, default CSV, unknown -> HTTP 400 via strict
  `Format.fromString`), keeping the admin-console authentication (401 without
  valid admin session/wrong context, 405 POST) and existing download headers.
  Real HTTP integration tests (`DeviceExportHttpIntegrationTest`) cover CSV/
  TSV/XLSX, lossless special characters/multi-IP rows, valid OOXML XLSX and
  rejection cases; UI buttons use `?type=`. No new egress, no new 4.6.14
  VM/RPi images (latest VM 4.6.4, RPi 4.6.8; Pi off). Prep checks: Maven 3251
  icapserver tests (7 skipped) + 86 certificate-validator + baseconfig 0;
  Vitest 760/760 in 60 files; Go license-server 129 PASS lines; CoreDNS Go
  tests 6 packages; CI release-assets 7/7, developer-scripts 35/35,
  security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC 6/6,
  helpers 8/8 + 8/8; shellcheck 0, config-reference 426 keys, markdown links
  0 missing. Final release 4.6.14: GitHub Release ID `505269868` (42 assets,
  249,449,142 B, `SHA256SUMS` `cd181d67…ea1b`, `Release packages` run
  `52953828081` success Attempt 1, 12m06s), APT sync `v4.6.14` (41/41
  byte-identical, 505 checks OK, attempt 1 in 19 s), VM106 live **65/65
  PASS, 0 FAIL** (Before/APT/Reboot 14/14 incl. CoreDNS stays `0.9-13`;
  Guard/Posture/License 8/8; DEFECT-1 Export Fix Proof & 4.6.13 Feature
  Sanity 15/15 — CSV/TSV/XLSX/default 200, lossless 16×19 rows, valid OOXML
  workbook, `type=pdf`/`format=csv` 400, no auth 401, POST 405, real UI
  downloads and full 16-device export under search filter; UI 4.6.14 11/11;
  Functional Regression 9/9; Final 8/8, final boot
  `b51eee1f-3275-4db4-bfb5-7b26053d8b4f`, dpkg-list SHA `e9ed2a7f…5542`,
  Corefile unchanged `a4bf2a48…eb0c`, both shadow root fields `!`, 0 failed
  units, 10 core services `NRestarts=0`, 0 App/Journal ERROR). No new
  4.6.14 VM/RPi images (latest VM 4.6.4, latest RPi 4.6.8; Pi off). PR #77
  (CalimerO78 `qa/backup-restore-4612-followup`) is not merged and not part
  of 4.6.13/4.6.14. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md`.
* **4.6.13 security fixes and release (PRs #65/#67/#69/#70/#72/#74;
  released as v4.6.13 — Release ID `505189937`, tag `d7849c74…` → merge
  `1b4644b5`, workflow `52942846949` success 12m15s, 42 assets, APT sync 505
  checks OK, VM106 61/65 PASS with DEFECT-1 device export fixed in 4.6.14;
  historical for 4.6.14):**
  - **Factory-reset gating:** reset is only possible after a current, complete
    export with mandatory password: `POST
    /api/adminconsole/factoryreset/verify` checks full v7 key handling and
    certificate/private-key decryption, exact 11-module completeness, archive
    digest matching the last complete export and an unchanged live
    configuration fingerprint, then issues a short-lived one-time token;
    `POST /api/adminconsole/factoryreset` requires that token and re-checks
    the fingerprint. Missing/stale/mismatched/incomplete exports, wrong
    passwords, changed configuration and missing tokens return HTTP 400.
    License-server hints were removed from the reset page/help; local-license
    mode shows local-only help.
  - **Central domain rules (PR #72, merge `4bd0e0ca`):** rules are previewed
    server-side (normalized IDN/punycode domain, affected devices, conflicts,
    protection requirements) and applied atomically with serialized writes,
    explicit confirmation for opposite/overlapping conflicts and undo
    snapshots. Central rules take precedence over local allow/block lists and
    URL pattern whitelists, while the outer malware and parental-control
    pipeline is unchanged and never bypassed. Central rules are not yet part
    of the configuration backup.
  - **Firewall/DNS/device-switch and backend data quality (PR #65, merge
    `68139679`; PR #67, merge `5b619518`):** stale firewall responses after
    device switch are ignored/scoped to the current device/request, failed
    rule saves no longer leak and opposite rules are replaced atomically after
    confirmation; DNS cache flush reports requested/confirmed state and
    surfaces errors; local DNS record failures no longer leak; transaction
    recorder state/limit handling, DST/midnight usage, idempotent device
    cleanup, resolver/filter statistics and DNS zone cache fixes.
  - **Backup/restore fixes (REST-01/02/03; PR #69, merge `c425cc9c`):**
    network backup restores general network configuration including IPv6
    `routerAdvertisementsEnabled`; registration/local-license export reports
    actual state/flags and clearer warnings; `sessionInvalidated` and
    `/api/adminconsole/restore/status` preserve USB restore completion across
    re-login; absent CA/renewal CA downloads return 404 instead of 500; Squid
    boot guard avoids pre-init reconfigure failures.
  - **CoreDNS package:** `eblocker-coredns` is bumped `0.9-12` -> `0.9-13`
    (Debian changelog, CI fixtures, RPi expected version) and rebuilt with
    the `cachestats` plugin (Redis `dns_cache_stats`), so `apt upgrade` from
    4.6.12 installs the new binary.
  - **UI/API features (PR #70, merge `d0fa43ab`; PR #74, merge `c16376ee`):**
    admin-only device export CSV/TSV/XLSX with XML/CSV escaping, device
    recording view not auto-starting when opened and distinguishing 403,
    events removal disabled while searching, localStorage column selection,
    quick help/table sort/sticky sidebar/accessibility labels.
  - **Retention and images:** all 4.6.12 contents remain (boot-time guard,
    Developer Mode/license service, license-domain redirect). Prep checks:
    Maven 3247 icapserver tests (7 skipped) + 86 certificate-validator +
    baseconfig 0; Vitest 760/760 in 60 files; Go license-server 129 PASS
    lines; CoreDNS Go tests 6 packages; CI release-assets 7/7,
    developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid
    boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8; shellcheck 0, config-reference
    426 keys, markdown links 0 missing. **No new 4.6.13 VM/RPi images**
    (latest VM 4.6.4, latest RPi 4.6.8; Pi off/not on site); no package/image
    build, release workflow, tag, GitHub release or APT sync in prep.
    Final release 4.6.13: GitHub Release ID `505189937` (42 assets,
    249,468,388 B, `SHA256SUMS` `52c01c57…5678`, `Release packages` run
    `52942846949` success Attempt 1, 12m15s; tag `v4.6.13` PR #76
    `ad4d12b4`/merge `1b4644b5`), APT sync `v4.6.13` (41/41 byte-identical,
    505 checks OK, attempt 1 in 20 s), VM106 live **61/65 PASS, 4 FAIL =
    DEFECT-1 device export** (GET `devices/export?format=…` HTTP 400
    because `format` is reserved for media-type negotiation; without
    `format` HTTP 500 because the route lacked `.noSerialization()` and the
    ByteBuf went to Jackson; fixed in 4.6.14; Before/APT/Reboot 14/14
    including CoreDNS `0.9-12 → 0.9-13`, Guard/Posture/License 8/8, New
    4.6.13 Features 11/15, UI 11/11, Functional Regression 9/9, Final 8/8;
    final boot `a1ec2b86…`, Corefile `a4bf2a48…eb0c` with `cachestats`
    before `cache`, both shadow root fields `!`, 0 failed units, 10 core
    services `NRestarts=0`, 0 App/Journal ERROR). Evidence:
    `/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913,release-apt,vm106-final,docs-final}/REPORT.md`.
* **4.6.11 Developer Mode and license service (PR #58/#60, final release `v4.6.11`; historical for 4.6.12/4.6.13/4.6.14):**
  online activation against `tools/license-server` (container
  `eblocker-license-server` on the APT host `10.0.17.83:18091`, state
  `/var/lib/eblocker-license/`, fail-closed `DOCKER-USER` firewall allowing
  TCP 18091 only from ShieldPM `10.0.17.138`, forwarding headers trusted
  only from that proxy, read-only container with dropped capabilities,
  no-new-privileges and non-root UID `10001`) with the standard license
  `FAMLFT` (`WOL,BAS,PRO,FAM`), rotating 8-character developer key
  (HMAC-SHA256 current+previous 60 s step) on a bcrypt-protected,
  rate-limited admin page (`HttpOnly; Secure; SameSite=Strict` session
  cookie, no external assets), and Ed25519-signed device-bound activation
  tokens without expiry (`POST /license/api/v1/developer/activate`,
  `GET /license/healthz`). Tokens are verified offline with the embedded
  public key and device UUID, stored `activation.json` `0600` in a `0700`
  directory under `/opt/eblocker-icap/developer`, survive reboots/updates,
  and deactivation/invalid token/factory reset tear down all privileged
  state (SSH off, root locked, authorized keys/debug drop-ins removed, PTYs
  terminated). No device registry, heartbeat, statistics or server-side
  deactivation. Developer features are gated behind the activation API
  (`403` except `status`/`activate` while inactive); privileged actions use
  strict allowlisted `developer_*` helpers via `script_wrapper`;
  `icapserver.service` keeps `NoNewPrivileges=false` and adds only
  `/etc/ssh`, `/etc/unbound` and `/etc/systemd/system` to `ReadWritePaths`;
  `chpasswd`/`passwd -l root` run in transient `systemd-run` units outside
  the sandbox. Default SSH posture remains unchanged (`openssh-server`
  installed but disabled/stopped, no host keys, root locked; VM image
  removes host keys and cloud-init/developer drop-ins). Web console: admin
  JWT plus one-time 30 s ticket, fixed 100x30 PTY `/bin/login`, one PTY per
  connection, 15 min idle timeout, PTY terminated on close/disconnect,
  xterm.js bundled locally. License admin canonical external URL
  `https://apt-eblocker.clawsucht.eu/license/` (`GET /license/` -> `302`
  `/license/admin`, TLS-only ShieldPM vhosts), LAN IP fallback only,
  temporary `/etc/hosts` entry for internal tests. Private signing key,
  rotation secret and admin password hash stay under
  `/var/lib/eblocker-license/` (never committed/logged); losing the private
  key only prevents new tokens. Guarded by Go license-server tests,
  `tests/ci/test-developer-scripts.sh` (24 checks) and Vitest/Java tests;
  prep checks: Vitest 695/695 in 52 files, Maven `3172 icapserver tests (0 failures/errors, 7 skipped), 86 certificate-validator tests, baseconfig 0 tests`, Go
  license-server `go test ./...`/`go vet ./...`, CI release-assets 6/6,
  developer-scripts 24/24, security-hardening 9/9, CoreDNS 4/4, Squid 8/8,
  QUIC 6/6, helpers 8/8 + 8/8. Final 4.6.11 release (tag `v4.6.11`, object
  `494d79df…` → merge `204299e7`, GitHub Release ID `504918617`, 42 assets,
  `SHA256SUMS` `a51e27d3…6113`, 41/41 OK; Release packages run `52902391039`
  success Attempt 1) was synced to APT (`v4.6.11`, 41/41 byte-identical,
  505 checks OK, attempt 1 in 19 s) and verified live on VM106 with the
  published packages: **72/72 PASS, 0 FAIL** (Upgrade & Baseline 17/17,
  Default Posture & License Domain 8/8, Developer Mode
  Activation/Features/Teardown 16/16, UI 4.6.11 11/11, Functional Regression
  9/9, Final Cleanup & Verification 11/11; token `0600`/`0700` Ed25519
  reboot-persistent, default domain `https://apt-eblocker.clawsucht.eu/license/`
  `/license/` 302 → `/license/admin`, `healthz` 200, admin 200 with system CA
  verify=0, 19/19 protected routes 403 while inactive, openSSH-server
  installed but disabled/stopped/root locked/port 22 closed, full UI
  deactivation teardown; final boot 0 App/Journal ERROR, 0 failed units, 10
  services `NRestarts=0`). **No new 4.6.11 VM/RPi images** (latest VM 4.6.4,
  latest RPi 4.6.8; Pi off/not on site). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.
* **4.6.12 boot-time guard and final release (PR #62, merge `750bec2c`, commit
  `3548c364`; released 2026-12-31 as `v4.6.12`; historical for
  4.6.13/4.6.14):**
  adds `eblocker-developer-guard.service` (`Type=oneshot`,
  `DefaultDependencies=no`, `After=local-fs.target
  systemd-remount-fs.service`, `Before=sysinit.target ssh.service
  ssh.socket`, `WantedBy=sysinit.target`, root outside the icapserver
  sandbox) and the `developer_boot_guard`/`developer_shadow_lock` helpers,
  enabled by the `eblocker-icapserver` and `eblocker-baseconfig` postinst.
  On every boot before `ssh.service`/`ssh.socket` (independent of
  Java/network) the guard verifies `activation.json` offline with the
  packaged root-owned `/opt/eblocker-icap/scripts/developer-signing-public.pem`
  and the device id from `registration.properties` (raw base64url
  `eb1.<payload>.<signature>`, `v=1`, `kid=1`, non-empty `jti`, 64-byte
  Ed25519 via `openssl pkeyutl -verify -rawin`, device id match); missing,
  unreadable, malformed or invalid state, missing device id/public key, bad
  signature, unknown kid or missing `python3`/`openssl` fails closed (bash
  wrapper still locks down if tools are unavailable). Lockdown sets the root
  field in `/etc/shadow` and `/etc/shadow-` to `!` via `developer_shadow_lock`
  (root password hash removed entirely, atomic rewrite, owner/mode
  preserved, other users untouched), removes `/root/.ssh/authorized_keys*`,
  the developer SSH drop-in and `/etc/ssh/eblocker-developer/authorized_keys*`,
  and stops/disables `ssh.service`/`ssh.socket` including enable links;
  valid activation for the device is a no-op. `developer_root_lock` now uses
  `developer_shadow_lock` (hash-removing) and
  `DeveloperPrivilegedService.teardown()` uses it on deactivation/factory
  reset. Known limit: boot-time and manual unit start; runtime
  `systemctl start ssh` as root while inactive is corrected only at the next
  boot. Guarded by `DeveloperBootGuardPackagingTest` (4 tests),
  `tests/ci/test-developer-scripts.sh` (35/35, incl. missing
  python3/openssl, tampered/v2/no-jti/wrong-device/unknown-kid cases) and
  Maven 3176 icapserver tests; live VM106 verification of the dev build
  `4.6.11~dev20261231` passed **33/33 PASS, 0 FAIL** (install/reboot 11/11,
  inactive/tamper 6/6, fail-closed 4/4, active/deactivation 7/7, exact
  rollback to 4.6.11 5/5; no product defects). Final 4.6.12 release: tag
  `v4.6.12` object `5f4749ae…` → merge `e475fbdb` (hotfix PR #66 HaGeZi
  mirror, cleanup PR #68 lists retention; first release run `52912607028`
  failed on upstream HTTP 404), GitHub Release ID `505019748` (42 assets,
  `SHA256SUMS` `6a646b54…835c`, 41/41 OK, `Release packages` run
  `52918479932` success Attempt 1), APT sync `v4.6.12` (41/41
  byte-identical, 505 checks OK, attempt 1 in 19 s). Final live verification
  on VM106 with the released packages passed **63/63 PASS, 0 FAIL**
  (Before-Baseline & APT Upgrade/Reboot 13/13, Default Posture & License
  Domain 8/8 including shadow root fields exactly `!`, Tamper Test Inactive
  3/3, Fail-Closed Token Cases 4/4, Active Positive Test & Deactivation
  Hash Removal 7/7, UI 4.6.12 11/11, Functional Regression 9/9, Final
  Cleanup 8/8; final boot `60f5994d-3be9-4197-9e06-677876d2e38d`, 0 failed
  units, 10 core services `NRestarts=0`, 0 App/Journal ERROR; defects none).
  No new 4.6.12 VM/RPi images (latest VM 4.6.4, latest RPi 4.6.8; Pi
  off/not on site; manifests/context unchanged). See `docs/DEVELOPER_MODE.md`,
  `docs/RUNBOOK.md`,
  `/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-apt,vm106-final,docs-final}/REPORT.md`
  and `/var/lib/eblocker-vm/evidence/developer-startup-guard/vm106/REPORT.md`.
* **4.6.10 security hardening (PR #56):** ICAP binds loopback-only
  `127.0.0.1:1344` by default (`icapBindAddress`, configurable; no external
  ICAP clients; Squid/QUIC proxy/TLS forwarder local); systemd hardening for
  `eblocker-coredns`, `certvalidator`, `squid` and `unbound`
  (`NoNewPrivileges=true`, `ProtectSystem`/`ProtectHome`/`PrivateTmp`/
  `ProtectKernel*`/restricted address families/minimal capabilities/
  `ReadWritePaths`) and a documented NNP-neutral `icapserver` profile
  (`NoNewPrivileges=false`, `ProtectSystem=strict`, `ProtectHome`,
  `PrivateTmp`, `ProtectControlGroups`, minimal capabilities/`ReadWritePaths`)
  because systemd 252 implicitly forces `PR_SET_NO_NEW_PRIVS` for stricter
  directives and the setuid-root `script_wrapper` helpers would fail;
  `squid_reconfigure` reloads via systemctl/pidfile instead of `pidof`/procfs;
  Squid hides its version and denies the `Server` header, Unbound hides
  identity/version; `/etc/sysctl.d/90-eblocker-hardening.conf` sets
  `kernel.kptr_restrict=1`, `kernel.yama.ptrace_scope=1`,
  `kernel.kexec_load_disabled=1`, `net.core.bpf_jit_harden=2` (with
  `rp_filter` unchanged/documented). Guarded by JUnit
  `SecurityHardeningPackagingTest` and `tests/ci/test-security-hardening.sh`;
  VM106 dev retest **140/140 PASS** after H1–H3 fix `11a81e2d`.
* **4.6.10 OpenSSH 10.7p2 backport:** Bookworm packages
  `1:10.7p2-1+deb12u0.eblocker1` (14 amd64/arm64 `.deb`, pinned Debian-sid
  `openssh_10.7p2-1` sources); eBlocker installs only `openssh-client`/
  `openssh-common` (no sshd/port 22). VM106 verification **41/41 PASS**,
  rollback to 10.6p2 PASS. DNS over TCP/53 for clients (merged from
  `feat/dns-tcp-53-4610`, commits `d471cc9f`/`636c7869`/`aa645d9a`) mirrors
  every UDP/53 DNS firewall redirect to TCP/53 (IPv4+IPv6), so the DNS
  firewall/filter now also covers TCP/53 instead of allowing a TCP bypass;
  TC-bit/client retries work, `localzones` `/stats` only counts plugin
  answers, and upstream TCP fallback stays separate. VM106 dev **74/74
  PASS**, rollback 4.6.9 clean; limits: dynamic IPv6 host rules, `::1:53`
  boundary, tun33/Tor/VPN views not live-tested (unit/golden/Go tests),
  DoT/DoQ 853 blocked, Tor DNSPort 9053 UDP-only when DNS firewall is off.
  `eblocker-coredns` is rebuilt as `0.9-12`
  (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3). Out of scope/follow-ups:
  Debian Bookworm OpenSSL (announced 2026-01-26), sudo/glibc/polkit fixes,
  RPi kernel 6.12.25 separately, long-term `script_wrapper` helper split, and
  H4 explicit forward proxy 3128 pre-existing intercept behavior. Final
  4.6.10 release (`v4.6.10`, Release ID `504233110`, 42 assets, canonical
  41/41 OK, APT 505 checks) was verified live on VM106 with the published
  packages: **285/285 PASS, 0 FAIL** + 20/20 read-only final check
  (Hardening/OpenSSH/Version-Hiding 34/34, DNS over TCP/53 + Localzones
  22/22, 0 failed units, 10 core services `NRestarts=0`, no sshd/port 22,
  0 app/journal ERROR in final boot). Evidence:
  `/var/lib/eblocker-vm/evidence/security-hardening-4610/`,
  `/var/lib/eblocker-vm/evidence/4.6.10/prep/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/4.6.10/release-apt/REPORT.md` and
  `/var/lib/eblocker-vm/evidence/4.6.10/vm106-final/REPORT.md`.
* committed Maven `settings.xml`/PAT removed and CI switched to
  `GITHUB_TOKEN`/`settings.xml.example` (old PAT must still be revoked);
* reboot-gated password reset (`BootIdProvider` + token boot ID);
* PBKDF2-HMAC-SHA256 (600,000 iterations) password/PIN hashing with
  transparent upgrade of legacy SHA1 hashes;
* trusted-proxy-only `X-Forwarded-For` handling, auth-header log redaction,
  decompression size limit, certificate-validator OCSP/CRL SSRF/size
  hardening, recorder CSV route restricted to admin console;
* keys hardening: `/opt/eblocker-icap/keys` 0750 `icapd:proxy`, `keys/ssl` 2750 setgid `icapd:proxy`, `keys/mobile*` 0700 `icapd:icapd`, secret files 0600; `certvalidatord` added to `proxy` group; `UMask=0027` (icapserver) and `UMask=0077` (certvalidator);
* persistent JWT signing key (`/opt/eblocker-icap/keys/jwt-signing.key`, 0600)
  so sessions survive restarts;
* per-install keystore/truststore secrets
  (`/opt/eblocker-icap/keys/keystore-secrets.properties`, 0640 `icapd:proxy`,
  generated + existing legacy-encrypted JKS rekeyed by postinst
  `migrate-keystore-secrets`; no static password fallback in packaged
  configuration/runtime, startup fails clearly if the file is missing or
  invalid);
* dashboard route ownership wave 4 (`DashboardAccessService`, profile/Tor/SSL
  checks, `admindashboard.*` restrictions for global VPN/stats actions,
  `/summary/whitelist/*` no longer public);
* Tor control switched from a static password literal to cookie
  authentication (`_tor-eblocker` group, `/run/tor-instances/eblocker/control.authcookie`);
* HTTP security headers on static/API responses (`nosniff`, `Referrer-Policy`,
  `Permissions-Policy`, HTTPS-only HSTS) and strict CSP for all five Vue-built
  SPAs (`setup`/`advice`/`controlbar`/`dashboard`/`settings`), which are
  Vue 3 + Vite + TS with in-memory JWTs; dashboard route ownership checks
  extended to all `{deviceId}`/`{userId}` routes plus wave-4 profile/global
  checks and wave-6 metadata narrowing (no birthdays for dashboard tokens,
  sanitized VPN profiles/status, per-user VPN device/error filtering);
  `AppContext.CONSOLE` restricted to admin/dashboard route patterns;
  server-side JWT revocation epoch persisted in Redis (`token_revocation_epoch`,
  token claim `tv`) triggered by password set/remove/reset/restore; legacy
  OpenVPN URL-with-JWT endpoint removed (downloads use Authorization headers);
  Cling replaced by jUPnP 4, MapDB 1 by MapDB 3; AngularJS/Gulp/Karma/
  Browserify stack removed. Packaged-install checks on Debian Bookworm are
  documented in [docs/ON_DEVICE_VERIFICATION.md](docs/ON_DEVICE_VERIFICATION.md);
  KVM verification VM results, lifecycle/UPnP/browser fixes and the final
  main-VM package state are documented in
  [docs/VM_VERIFICATION.md](docs/VM_VERIFICATION.md) §6.

Remaining/deferred work:

* UI dependency triage: AngularJS/Gulp/Karma toolchain removed; `npm audit`
  currently reports 0 findings (npm `overrides` pin editorconfig 4.0.3,
  glob 15.0.8, minimatch 11.0.18 in the dev/test chain); keep tracking with
  Dependabot/Renovate;
* backup/restore, factory reset, password reset across a real reboot,
  router UPnP and browser/iframe/first-run flows were verified on disposable
  KVM clones/labs; factory-reset F1/F2/F7, UPnP delete/listener, UI
  F2/F3/F5, backup authentication/API/unknown-IP session (F3/F5/F6, v6),
  backup v7 AES-256-GCM/random-salt KDF (SEC-30), F4 passwordless-restore
  semantics (SEC-24), UI-F6 (mobile polish/backup dialogs/local-license UI)
  and cloud-free local FAMLFT license/update-without-license-certificate plus
  signed local APT server/jdeb version alignment (SEC-31, ADR-0016/0017) were
  fixed and live-verified (see `docs/VM_*_FIXES.md`,
  `docs/VM_BACKUP_SECURITY_FIXES.md`, `docs/LOCAL_LICENSE.md`,
  `docs/APT_SERVER.md`). Remaining documented risks: legacy
  `allowUnsigned=true` opt-in for unauthenticated v1–v5 backups; explicit
  cloud opt-in (`registration.cloud.enabled=true`) and remaining cloud
  touchpoints Mobile/DynDNS/Doctor; restoring pre-PEM (old raw-JKS) HTTPS-key
  backups still requires setting `ca.keystore.legacy.password` explicitly in
  the local configuration overlay (the old shared default is no longer shipped
  or used as a runtime fallback; custom keystore paths still need manual
  rekey);
* review of long-lived Squid-error/system token lifetime (exempt from global
  token revocation and persistent across restarts); accepted dashboard risks
  (global read-only VPN/status/stats/user metadata, whitelist global side
  effect for SSL-enabled devices);
* fork maintenance (`netty-icap`, Squid fork; RestExpress was replaced by
  Jetty 12 / in-house HTTP layer, see ADR-0009) and diagnostics-bundle handling.

## Secrets policy

* **Never commit credentials**: tokens, PATs, passwords, private keys,
  `settings.xml`, `.env` files, registration properties, or real appliance
  keystores. Use environment variables and
  [`settings.xml.example`](settings.xml.example) for Maven GitHub Packages
  authentication (`GITHUB_ACTOR` / `GITHUB_TOKEN`); `settings.xml` is
  gitignored.
* Do not paste secrets into issues, pull requests, chat, logs, or
  documentation. Redact credential values; generated configuration docs
  redact credential keys by design.
* **If a secret is committed or leaked:** revoke/rotate it immediately
  (PAT, password, certificate/key) and notify maintainers privately via a
  security advisory. Removing the file in a later commit does not remove it
  from git history; maintainers must decide on history rewrite and assume
  the old secret is compromised. Note that the repository previously
  contained a committed Maven PAT (removed in the modernization branch);
  its owner must ensure it is revoked.
* **On-appliance secrets:** `/opt/eblocker-icap/keys/` (0750 `icapd:proxy`, `ssl/` 2750, `mobile/` 0700, direct secret files 0600), `registration.properties`, `/var/lib/redis/dump.rdb*`,
  OpenVPN keys, and `.eblcfg` backups contain sensitive material. Set
  restrictive file permissions, do not copy them off-device unencrypted,
  and share diagnostics `.zip` bundles only through trusted channels (see
  [docs/RUNBOOK.md](docs/RUNBOOK.md) §8–9).
* Debug logs may contain privacy-sensitive data (domains/URLs, client IPs,
  device names). Do not lower logging verbosity on production appliances
  for extended periods, and redact before sharing.

## Dependency triage

We monitor vulnerable dependencies across Maven (Java backend/validator),
npm (UI), Debian packages/scripts, and ecosystem repositories.

* **Triage order:** reachable production/runtime dependencies first (for
  the UI: `npm audit --omit=dev`), then build/dev tooling, then optional
  features. Consider exploitability, exposure (LAN-admin API vs.
  unauthenticated/public surface), and available fixed versions.
* **Fix approach:** update to patched versions, update parent/library
  pins (`eblocker-top`, `eblocker-parent`, UI `package-lock.json`), or
  mitigate (CSP, disabling affected feature). If no fix exists, document
  the risk, affected surface, and mitigation in
  [docs/SECURITY_AUDIT.md](docs/SECURITY_AUDIT.md) or the PR.
* **UI baseline:** all SPAs use Vue 3 + Vite + TypeScript with a small
  dependency set (runtime: `vue`, `moment`; dev/test: Vite/Vitest/TS/vue-tsc).
  `npm audit` currently reports 0 findings (dev/test transitive packages are
  pinned via npm `overrides`); the old AngularJS/Gulp/Karma stack was
  removed. Always commit lockfile changes with `package.json`.
* **New dependencies:** prefer maintained libraries with compatible
  licences (EUPL-1.2 distribution) and few transitive dependencies; call
  out additions in the PR for review.
* **CI:** workflows are being updated to build on Java 21/Node 24 and use
  `GITHUB_TOKEN` with least privilege; report workflow/CI security issues
  privately as well.

## Hardening guidance for operators

* Keep the appliance on the latest supported release and enable automatic
  updates; default local mode uses the local FAMLFT license and updates
  without a license certificate. For explicit cloud opt-in
  (`registration.cloud.enabled=true`), updates are distributed via
  `https://apt.eblocker.org` with client-certificate authentication; in
  development/test, the signed local APT repository is documented in
  `docs/APT_SERVER.md` (localhost/QEMU only; use TLS/access control and a
  protected signing key in production).
* Restrict the admin UI/API (ports 3000/3443) to trusted networks; set an
  admin password. ICAP listens on `127.0.0.1:1344` by default (4.6.10) and
  should not be exposed externally (`icapBindAddress` is intended for local
  configuration only).
* Use a unique admin password and PINs; protect physical/USB access to the
  appliance (USB restore and reset triggers require physical presence).
* On a development machine, bind Redis to `127.0.0.1` (the Docker example
  does) and never expose the dev stack to untrusted networks.
