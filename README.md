# eBlocker backend and UI

> **Consolidated eBlocker monorepo (2026-12-19):** This repository now
> contains the main eBlocker project at the root **and all former sibling
> repositories under [`subprojects/`](subprojects/README.md)**
> (`eblocker-lists`, `eblocker-crypto`, `eblocker-top`,
> `eblocker-registration-api`, `eblocker-network-tools`, `eblocker-dyndns`,
> `eblocker-bootstrap`, `eblocker-build`, `eblocker-environment-simulator`,
> `eblocker-apps`, `eblocker-docs`, `help`, `netty-icap`, `RestExpress`).
> Operational workflows live in [`workflows/`](workflows/README.md) and
> [`tools/`](tools/), verification scripts in [`tests/`](tests/README.md),
> evidence in [`evidence/`](evidence/), patches in [`patches/`](patches/README.md).
> See [docs/MONOREPO.md](docs/MONOREPO.md) for layout, build steps, current
> release state and security notes. No remote/push is configured yet.

eBlocker is an open-source privacy and network-filtering appliance for home
networks. It combines ad/tracker blocking (domain and pattern lists),
parental controls, HTTPS inspection, Tor/VPN anonymization, and eBlocker
Mobile (OpenVPN remote access) behind a web-based admin console.

This repository contains the eBlocker backend and UI:

* the Java HTTP(S) REST server and admin console backend,
* the ICAP server used by Squid for request/response filtering,
* the TLS certificate validator used by Squid's `ssl_bump`,
* Debian base configuration (Tor instance, DHCP hooks, Squid error pages),
* five Vue 3 + Vite + TypeScript single-page applications: `setup`, `advice`,
  `controlbar`, `dashboard` and `settings` (admin console).

The wider ecosystem (Squid fork, CoreDNS integration, network tools, list
packages, build/bootstrap tooling) lives in the
[eblocker GitHub organization](https://github.com/eblocker); see
[docs/ECOSYSTEM.md](docs/ECOSYSTEM.md).

> **Modernization branch target state:** this branch builds/tests with JDK 21
> and emits Java 17 bytecode for the Debian Bookworm runtime
> (`default-jre-headless`), uses Node 24, Maven Wrapper (`./mvnw`), jdeb 1.15,
> and keeps no committed Maven credentials. Packaged-install checks on a
> Debian Bookworm test device are recorded in
> [docs/ON_DEVICE_VERIFICATION.md](docs/ON_DEVICE_VERIFICATION.md). Items that
> depend on external services or cannot be verified in this checkout are
> marked in the documentation. See
> [docs/SECURITY_AUDIT.md](docs/SECURITY_AUDIT.md) and
> [CHANGELOG.md](CHANGELOG.md).

## Repository modules

| Module | Purpose |
| --- | --- |
| [`eblocker-parent`](eblocker-parent/pom.xml) | Parent POM and dependency/plugin management (JDK 21 build toolchain, Java 17 bytecode target, jdeb 1.15, repositories). |
| [`eblocker-icapserver`](eblocker-icapserver/pom.xml) | Main backend: HTTP(S) UI/API on ports 3000/3443, ICAP server on loopback `127.0.0.1:1344` (`icapBindAddress`, default `127.0.0.1`), domain-blocking service on 7777, network integration, Redis persistence, registration/updates/backup. See [`eblocker-icapserver/readme.md`](eblocker-icapserver/readme.md). |
| [`eblocker-certificate-validator`](eblocker-certificate-validator/pom.xml) | External Squid TLS certificate validator (port 7443) with certificate pinning, OCSP and CRL caches. |
| [`eblocker-baseconfig`](eblocker-baseconfig/pom.xml) | Debian base configuration package: eBlocker Tor instance, DHCP hooks, Squid error pages, sysctl/network helpers. |
| [`tools/license-server`](tools/license-server/README.md) | Standalone Go license service for Developer Mode (4.6.11, PR #58/#60; 4.6.12 adds the boot-time Developer Mode guard PR #62/merge `750bec2c`, VM106 final 63/63): container `eblocker-license-server` on the APT host `10.0.17.83:18091`, standard license `FAMLFT`, rotating 8-character developer key on bcrypt-protected admin page, Ed25519 device-bound activation tokens without expiry; canonical external `https://apt-eblocker.clawsucht.eu/license/` (`GET /license/` -> `302 /license/admin`), LAN IP fallback only, temporary `/etc/hosts` for internal tests. |
| [`eblocker-ui`](eblocker-ui/pom.xml) | Vue 3 + Vite + TypeScript SPAs (`setup`, `advice`, `controlbar`, `dashboard`, `settings`, built from `src-vue/`). The Controlbar Tracker/Ads menus expand each domain to show blocked request URLs (accessible buttons, keyboard, dark/light; PR #48, UI-only), rendered readable/decoded/structured with nested `ddforward` values up to two levels, truncation over 120 characters with full masked title, and masking of sensitive parameter names, JWT-like/long hex/Base64 tokens, path tokens, credentials and fragments as `••••` before rendering (raw tokens never reach DOM/title/aria; PR #49, no new i18n keys). PR #54 adds the DNS firewall tab “Lokale DNS-Zonen” / “Local DNS zones” (`#!/dns/localzones`) with per-zone forwarding rules, validation, six warnings, diagnostics, inline 13-type test and confirmed DHCP-router suggestion (UI 695 tests in 52 files for 4.6.12; 4.6.11: 695/52; 4.6.10: 608/48). See [`eblocker-ui/README.md`](eblocker-ui/README.md) and [docs/UI_MIGRATION.md](docs/UI_MIGRATION.md). |

The Squid download-protection ACL `missing_content_type` in
`eblocker-icapserver/src/main/package/conf/squid.static` uses the unquoted
regex `rep_mime_type ^$` (4.6.8, PR #50): Squid 7.8 interprets a quoted regex
argument such as `"^$"` as a file path, which previously left the ACL empty
and let responses without `Content-Type` bypass the download gate on the
Squid RESPMOD fallback path. `download_response any-of` and the dynamic
`STANDARD`/`STRICT` gate remain unchanged (`OFF` stays HTML-only).

4.6.12 (final release 2026-12-31, published snapshot; tag `v4.6.12` object
`5f4749ae316f9326600c32786ff99190888f4367` → commit
`e475fbdbff95d90805f0a883c170913a6362c693` = merge PR #68, parents
`cb3fea07` + `c1fb8b43`; prep PR #64 `1b0c7950`/merge `1a0a0d88`, PR Verify
`52910086215` Attempt 2 success after known flake, main Verify `52911237769`
Attempt 1; hotfix PR #66 `683a3c65`/merge `cb3fea07`; cleanup PR #68
`c1fb8b43`/merge `e475fbdb`) adds the **boot-time Developer Mode guard**
(PR #62, merge `750bec2c`, commit `3548c364`): new
`eblocker-developer-guard.service` (`Type=oneshot`, `DefaultDependencies=no`,
`After=local-fs.target systemd-remount-fs.service`, `Before=sysinit.target
ssh.service ssh.socket`, `WantedBy=sysinit.target`) runs
`/opt/eblocker-icap/scripts/developer_boot_guard` as root on every boot
outside the icapserver sandbox before SSH, verifies
`/opt/eblocker-icap/developer/activation.json` offline with the packaged
root-owned `/opt/eblocker-icap/scripts/developer-signing-public.pem` and the
`deviceId` from `/opt/eblocker-icap/registration/registration.properties`
(raw base64url `eb1.<payload>.<signature>`, `v=1`, `kid=1`, non-empty `jti`,
64-byte Ed25519 via `openssl pkeyutl -verify -rawin`, device id match), fails
closed on missing/unreadable/malformed/invalid state, missing key/device id,
bad signature, unknown kid or missing `python3`/`openssl`, and when inactive
removes the root password hash from `/etc/shadow` and `/etc/shadow-` via the
new `developer_shadow_lock` (atomic `!`, owner/mode preserved), removes
`/root/.ssh/authorized_keys*`, developer drop-in/keys and stops/disables
`ssh.service`/`ssh.socket`; a valid token leaves root/SSH unchanged;
`developer_root_lock` now uses `developer_shadow_lock` on
deactivation/factory reset. Known limit: boot-time + manual unit start
(runtime root `systemctl start ssh` while inactive corrected only at the next
boot). All 4.6.11 contents remain included (Developer Mode and license
service PR #58/merge `2fbe6af4`; license-domain follow-up PR #60/merge
`3fd859b0`), plus the HaGeZi mirror hotfix (PR #66: 7 list URLs switched to
`https://hagezi-mirror.dnsbunker.org/...` after the first release attempt
`52912607028` failed on upstream HTTP 404; old tag `979c3bbe` deleted before
any release existed) and the lists release retention cleanup (PR #68: old
`lists-*` releases/tags pruned on lists/product publish; 0 `lists-*` releases
remain, 23 `v*` releases); `eblocker-lists` depends on
`eblocker-icapserver:4.6.12`, DE/EN release notes/splash/message center link
`v4.6.12` (`v4.6.11...v4.6.12`) with 3 highlights and 4.6.11 history.
GitHub Release ID `505019748` (`eBlocker v4.6.12`, latest, 42 assets = 41
`.deb` + `SHA256SUMS`, 249,346,108 B, `SHA256SUMS` 4,690 B SHA-256
`6a646b54c09861fe87060dbc0e9c322aa4054c8091155f0e08f011b93b11835c`, 41/41
OK, notes 28,731 B, published 2026-12-31T06:56:15Z) built by `Release
packages` run `52918479932` (`completed/success` Attempt 1, 8m18s, all 7
jobs green). Canonical package set `/var/lib/eblocker-vm/final-release-4.6.12/`:
app/UI/baseconfig/certificate-validator `4.6.12.20261231064930`, lists
`3.1.0~daily+20261231065039`, CoreDNS `0.9-12`, OpenSSH
`1:10.7p2-1+deb12u0.eblocker1` (14 packages), Squid/-common
`7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports versions-equal to
4.6.11. APT sync `v4.6.12` (42 assets/41 packages, 41/41 byte-identical, 0
old entries, 24 stanzas/arch, **505 checks OK**, attempt 1 in 19 s, gpgv/13
keys-sources/`eblocker-apt.gpg`/4.6.11 canonical set unchanged, external via
`37.221.92.10` HTTP 200 `verify=0` 24 stanzas, simulation 24/24 with 234
newly installed). Final live verification on VM106 with released packages:
**63/63 PASS, 0 FAIL**
(`/var/lib/eblocker-vm/evidence/4.6.12/vm106-final/REPORT.md`):
Before-Baseline & APT Upgrade/Reboot 13/13 (5 upgrades, 0 new/removed),
Default Posture & License Domain 8/8 (both shadow root fields exactly `!`,
SSH disabled/port 22 closed, 19/19 protected endpoints 403, default domain
URL, UI card inactive/no Developer nav), Tamper Test Inactive 3/3,
Fail-Closed Token Cases 4/4, Active Positive Test & Deactivation Hash
Removal 7/7, UI 4.6.12/Message Center/Core Smoke 11/11 (Splash EN+DE 4.6.12
3 highlights link `v4.6.12`, core smoke 7/7), Functional Regression 9/9,
Final Cleanup & Verification 8/8 (final boot
`60f5994d-3be9-4197-9e06-677876d2e38d`, dpkg-list SHA `b124b18d…624f`,
counts 16/18/8/19/14/7, Corefile `4ed8ecaa…44f8` and `/etc/hosts`
`5c2f3d2b…0616` byte-identical, modes OFF/false/OFF, both shadow root
fields `!`, 0 failed units, 10 core services `NRestarts=0`, 0 App/Journal
ERROR). Prep checks at release: Maven 3176 icapserver tests (0
failures/errors, 7 skipped) incl. `DeveloperBootGuardPackagingTest` (4
tests) + 86 certificate-validator + baseconfig 0, Vitest 695/695 in 52
files, typecheck/five SPAs, Go license-server 129 PASS lines/`go vet`, CI
release-assets 7/7, developer-scripts 35/35, security-hardening 9/9,
CoreDNS 4/4, Squid boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8, shellcheck 0
warnings, config-reference 426 keys, markdown links 0 missing. **No new
4.6.12 VM/RPi images** (latest VM 4.6.4, latest RPi 4.6.8; Pi off/not on
site; manifests/context unchanged). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-hotfix/hagezi,release-apt,vm106-final,docs-final}/REPORT.md`
and `/var/lib/eblocker-vm/evidence/lists-release-cleanup/REPORT.md`.

4.6.11 (final release 2026-12-31, historical; superseded by 4.6.12, tag
`v4.6.11` object `494d79df…` → merge
`204299e7`, GitHub Release ID `504918617`, 42 assets = 41 `.deb` +
`SHA256SUMS`, 249,332,422 B, `Release packages` run `52902391039` success
Attempt 1) adds **Developer Mode and the license service** (PR #58, merge
`2fbe6af4`) and the **license-domain follow-up** (PR #60, merge `3fd859b0`):
Go license service `tools/license-server` (container
`eblocker-license-server` on APT host `10.0.17.83:18091`, state
`/var/lib/eblocker-license/`, standard license `FAMLFT` `WOL,BAS,PRO,FAM`,
rotating 8-character developer key HMAC-SHA256 current+previous 60 s step on a
bcrypt-protected rate-limited admin page with `HttpOnly; Secure;
SameSite=Strict` cookie and no external assets, Ed25519-signed device-bound
activation token without expiry, `POST /license/api/v1/developer/activate`,
`GET /license/healthz`, fail-closed `DOCKER-USER` firewall allowing TCP 18091
only from ShieldPM `10.0.17.138`); device activation (`DeveloperModeService`/
`DeveloperActivationClient`/`DeveloperTokenVerifier`, offline verification
against embedded Ed25519 key and device UUID, `activation.json` `0600` in
`0700` dir under `/opt/eblocker-icap/developer`, survives reboots/updates,
deactivate/invalid token/factory reset tear down SSH/root/debug/PTY state);
Developer settings page tabs (Access, Logs & Debug, Services, Certificates,
Tools incl. DNS/system; root password stdin-only, SSH keys `0600`/`0700`,
live logs 50-500 lines, debug switches for Squid/Unbound/ICAP log4j2/TLS
forwarder/QUIC proxy, allowlisted service restarts, CA regenerate/cache
clear) and browser web console (fixed 100x30 `/bin/login` PTY over Jetty
WebSocket with one-time 30 s ticket, 15 min idle, xterm.js bundled locally);
privileged actions via allowlisted `developer_*` helpers through
`script_wrapper`, `icapserver.service` keeps `NoNewPrivileges=false` and
extends only `/etc/ssh`, `/etc/unbound`, `/etc/systemd/system`, `chpasswd`/
`passwd -l root` in transient `systemd-run` units outside the sandbox; default
SSH posture unchanged (installed but disabled/stopped, root locked, no host
keys; VM image removes host keys/drop-ins, RPi includes pinned OpenSSH
backport). `GET /license/` redirects `302` to `/license/admin`; canonical
external URL is `https://apt-eblocker.clawsucht.eu/license/` (same domain as
APT updates; TLS-only ShieldPM `location /license/` on the `10.0.17.138` and
`apt-eblocker.clawsucht.eu` vhosts), LAN IP URLs are internal test/diagnostic
fallbacks only, and internal tests where OPNsense does not resolve/hairpin
use a temporary `/etc/hosts` entry (`10.0.17.138 apt-eblocker.clawsucht.eu`)
restored afterwards. `eblocker-lists` depends on `eblocker-icapserver:4.6.11`;
package baselines stay CoreDNS `0.9-12`, OpenSSH
`1:10.7p2-1+deb12u0.eblocker1` (14 packages), Squid `7.8-1+eblocker4`,
network-tools `2.4.5`, 29 backports versions-equal to 4.6.10. DE/EN release
notes/splash/message center link `v4.6.11` (`v4.6.10...v4.6.11`) with 3
highlights and retain all 4.6.10 and older contents; release notes 29,099 B,
Full Changelog `v4.6.10...v4.6.11`. Canonical package set
`/var/lib/eblocker-vm/final-release-4.6.11/` 41/41 OK (`SHA256SUMS` 4,690 B,
SHA-256 `a51e27d38cb5385039fc262cb07992ef905cbe56795350d83834fe18ffe26113`):
app/UI/baseconfig/certificate-validator `4.6.11.20261231043649`, lists
`3.1.0~daily+20261231043748`, CoreDNS `0.9-12`, OpenSSH
`1:10.7p2-1+deb12u0.eblocker1`, Squid/-common `7.8-1+eblocker4`,
network-tools `2.4.5`, 29 backports. APT sync `v4.6.11` (state
`tag=v4.6.11`/`requested=v4.6.11`, 42 assets/41 packages, 41/41
byte-identical, 0 old entries, 24 stanzas/arch, **505 checks OK**, attempt 1
in 19 s, gpgv/13 keys-sources unchanged, LAN/External HTTP 200 `verify=0`,
external public IP/SNI `37.221.92.10` Packages 24 stanzas, simulation 24/24
with 234 newly installed). Final live verification on VM106 with released
packages: **72/72 PASS, 0 FAIL**
(`/var/lib/eblocker-vm/evidence/4.6.11/vm106-final/REPORT.md`): Upgrade &
Baseline 17/17 (5 upgrades + 2 expected new
`openssh-server`/`openssh-sftp-server`, 0 removals, `openssh-server`
installed but SSH disabled/stopped/port 22 closed/root locked L), Default
Posture & License Domain 8/8 (inactive, default domain URL, 19/19 protected
endpoints 403, domain `/license/` 302 → `/license/admin`, `healthz` 200,
admin 200 with system CA verify=0, `/etc/hosts` unchanged `5c2f3d2b…0616`),
Developer Mode Activation/Features/Teardown 16/16 (token `0600` in `0700`,
Ed25519 valid/device-bound, reboot persistent, SSH key/drop-in lifecycle,
console ticket, debug on/off, full UI deactivation teardown), UI 4.6.11
11/11 (Splash EN+DE 4.6.11 3 highlights link `v4.6.11`, Message Center
4.6.11, core smoke 7/7), Functional Regression 9/9 (DNS UDP/TCP/5300,
localzones+cleanup, HTTP/HTTPS, QUIC/HTTP3, TLSF/Cert/ICAP, EICAR/download
gate, modes OFF/false/OFF; 4 transient Squid journal ERROR during mode
toggles, final boot 0), Final Cleanup & Verification 11/11 (boot ID
`1f1c2e60-7f48-4ef8-991d-e4e30c7ff6c0`, dpkg hash `07375489…1f29`, `apt
list --upgradable` empty, counts 16/18/8/19/14/7, Corefile `4ed8ecaa…44f8`
exact, developer dir empty, 0 failed units, 10 core services
`NRestarts=0`, 0 App/Journal ERROR). Prep checks (at release): Vitest
**695/695 in 52 files**, typecheck/five SPAs, Maven `3172 icapserver tests
(0 failures/errors, 7 skipped), 86 certificate-validator tests, baseconfig 0
tests`, Go license-server `go test ./...`/`go vet ./...`, CI release-assets
6/6, developer-scripts 24/24, security-hardening 9/9, CoreDNS 4/4, Squid
8/8, QUIC 6/6, helpers 8/8 + 8/8. **No new 4.6.11 VM/RPi images** (latest VM
image 4.6.4, latest RPi image 4.6.8; Pi off/not on site); manifests/context
unchanged. At 4.6.11 finalization main additionally carried the merged
4.6.12 boot-time Developer-Mode guard (PR #62, merge `750bec2c`, commit
`3548c364`; now part of the 4.6.12 release above with VM106 final 63/63).
Evidence:
`/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.

4.6.10 (final release 2026-12-30, historical/published snapshot, tag `v4.6.10` → merge `89321ba0`, GitHub
Release ID `504233110`, 42 assets = 41 `.deb` + `SHA256SUMS`, 248,829,532 B,
`Release packages` run `52794273972` success Attempt 1) adds **security
hardening, OpenSSH 10.7p2 and DNS over TCP/53** (PR #56, merge `4335b3b1`,
commits `0098e03d`, `11a81e2d`, `0c0fd626`): ICAP binds
`127.0.0.1:1344` by default via `icapBindAddress` (configurable; Squid, QUIC
proxy and TLS forwarder are local consumers); systemd hardening for
`eblocker-coredns`, `certvalidator`, `squid` (Baseconfig drop-in) and
`unbound` (drop-in in the eblocker-coredns package) with
`NoNewPrivileges=true`, `ProtectSystem`/`ProtectHome`/`PrivateTmp`/
`ProtectKernel*`/restricted address families/minimal capabilities/
`ReadWritePaths`, and an NNP-neutral profile for `icapserver`
(`NoNewPrivileges=false`, `ProtectSystem=strict`, `ProtectHome`, `PrivateTmp`,
`ProtectControlGroups`, capabilities/`ReadWritePaths`) because systemd 252
implicitly sets `PR_SET_NO_NEW_PRIVS` and the setuid-root `script_wrapper`
helpers would fail; `squid_reconfigure` uses
`systemctl is-active/reload` plus `/run/squid.pid`/service fallback instead
of `pidof`/procfs; Squid enables `httpd_suppress_version_string on` and
`reply_header_access Server deny all` (`via off` remains), Unbound enables
`hide-identity`/`hide-version`; `/etc/sysctl.d/90-eblocker-hardening.conf`
sets `kernel.kptr_restrict=1`, `kernel.yama.ptrace_scope=1`,
`kernel.kexec_load_disabled=1`, `net.core.bpf_jit_harden=2` while
`rp_filter` stays 0 (documented). The OpenSSH Bookworm backport is updated to
10.7p2 (`1:10.7p2-1+deb12u0.eblocker1`, 14 amd64/arm64 packages, pinned
Debian-sid sources), CoreDNS is rebuilt as `0.9-12` (hardened unit/Unbound
drop-in from 0.9-11, clean rebuild 0.9-12; localzones retained), and
`eblocker-lists` depends on `eblocker-icapserver:4.6.10`. Verification: first
hardening dev build failed VM106 H1/H2/H3, fixed by `11a81e2d`, retest
**140/140**; OpenSSH 10.7p2 **41/41** (only client/common, no sshd/port 22;
rollback 10.6p2 PASS); DNS over TCP/53 merged from `feat/dns-tcp-53-4610`
(commits `d471cc9f`, `636c7869`, `aa645d9a`): firewall NAT mirrors UDP/53
to TCP/53 IPv4+IPv6, direct client TCP/53 and TC-bit retries work again,
filter/domainfilter/localzones/cache run over TCP, upstream TCP fallback is
separate and `/stats` covers only localzones-plugin answers; VM106 dev
**74/74 PASS**, rollback 4.6.9 clean (limits: dynamic IPv6 host rules,
`::1:53` boundary, `tun33`/Tor/VPN views covered by unit/golden/Go tests
but not live-tested). Final release assets: canonical
`/var/lib/eblocker-vm/final-release-4.6.10/` 41/41 OK (`SHA256SUMS`
4,690 B, SHA-256
`9f7c4ebe659896a58ff47211c2f4f179598923fd65afed83d17e0ee42482959a`);
app/UI/baseconfig/certificate-validator `4.6.10.20261230164612`, lists
`3.1.0~daily+20261230164949`, CoreDNS `0.9-12`, OpenSSH
`1:10.7p2-1+deb12u0.eblocker1`, Squid `7.8-1+eblocker4`, network-tools
`2.4.5`, 29 backports. APT sync `v4.6.10` (state `tag=v4.6.10`,
`requested=v4.6.10`, 42 assets/41 packages, 41/41 byte-identical, 0 old
entries, 24 stanzas/arch, **505 checks OK**, attempt 1 in 22 s, container
healthy, gpgv/TLS/simulation green). Final live verification on VM106 with
released packages: **285/285 PASS, 0 FAIL** + 20/20 read-only final check
(8 version upgrades + 1 same-version Squid reinstall = 9 APT entries, 0
new/removed, 3 reboots, 0 failed units, 10 core services `NRestarts=0`,
CoreDNS live binary equal to release, no sshd/port 22; Upgrade/Baseline
21/21, Hardening/OpenSSH/Version-Hiding 34/34, DNS over TCP/53 + Localzones
22/22, network 57/57, UI 120/120 incl. E2E 22/22, cleanup/read-only 31/31;
baseline 16/18/8/19/14/7, Corefile `0451fb70…fc9f` exact, 0 app/journal
ERROR in the final boot). **No new 4.6.10 VM/RPi images** (latest VM
image 4.6.4, latest RPi image 4.6.8; Pi off/not on site; manifests and
context unchanged with no 4.6.10 entries). Evidence under
`/var/lib/eblocker-vm/evidence/4.6.10/{prep,release-apt,vm106-final,docs-final}/REPORT.md`,
`/var/lib/eblocker-vm/evidence/security-hardening-4610/` and
`/var/lib/eblocker-vm/evidence/dns-tcp-feedback-4610/vm106-dev/REPORT.md`.
Debian Bookworm OpenSSL/sudo/glibc/polkit fixes, RPi kernel 6.12.25,
a long-term `script_wrapper` helper split, the known CI timing flake
`tests/ci/test-squid-boot-race.sh` (PR #56 Attempt 1, rerun green, test not
weakened), H4 explicit forward proxy 3128 (pre-existing intercept
behavior), F2/F3 backup-import follow-ups and DNS over TCP/53 limits remain
separate follow-ups. See
[CHANGELOG.md](CHANGELOG.md), [SECURITY.md](SECURITY.md),
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), [docs/RUNBOOK.md](docs/RUNBOOK.md),
[docs/VM_IMAGE.md](docs/VM_IMAGE.md) and
[docs/RASPBERRY_PI_IMAGE.md](docs/RASPBERRY_PI_IMAGE.md).

4.6.9 added **local DNS zones with per-zone forwarding** (PR #54):
`DnsServerConfig.localDnsZones` (empty by default, old configs/backups
compatible), internal-target validation with `LOCAL_ZONE_*` codes, the
CoreDNS **0.9-10** `localzones` plugin (longest zone, hosts precedence,
blocklists/parental/access rules remain effective, all RR types over
UDP/TCP with TC→TCP fallback, NXDOMAIN/NODATA preserved, bounded retries to
SERVFAIL without leaks, AD bit cleared, per-rule/profile TTL cache with
invalidation, Tor/VPN without permission locally REFUSED, atomic Corefile
reload/rollback, byte-identical Corefile without rules), admin API
`GET/PUT /api/adminconsole/dns/config/local-zones`, `POST .../test`,
`GET .../stats` (Redis counters without device names) and `GET .../router`
(DHCP router suggestion, re-validated), plus the Vue settings tab “Lokale
DNS-Zonen” (`#!/dns/localzones`). Dependabot PR #52 updates the Maven
Wrapper/`org.tukaani:xz` to 1.13 and #53 `github.com/andybalholm/brotli` to
1.2.7. Release `v4.6.9` was published on 2026-12-30 (tag object
`3b0a461b…` → merge `8faeb36a…`, GitHub Release ID `503581064`, 42 assets =
41 `.deb` + `SHA256SUMS`, canonical set 41/41 OK, APT sync 502 checks OK) and
verified live on VM106 **245/245 PASS** + 15/15 final check; Pi was not
verified (off/not on site). No new 4.6.9 VM/RPi images were built (latest VM
image 4.6.4, latest RPi image 4.6.8); see
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md),
[docs/RUNBOOK.md](docs/RUNBOOK.md), [docs/VM_IMAGE.md](docs/VM_IMAGE.md),
[docs/RASPBERRY_PI_IMAGE.md](docs/RASPBERRY_PI_IMAGE.md) and the evidence
under `/var/lib/eblocker-vm/evidence/4.6.9/` and
`/var/lib/eblocker-vm/evidence/local-dns-zones/`.

## Developer Mode and license service

Developer Mode unlocks root access, SSH, a browser web console, debug/live
logs, service restarts, certificate management and network/system tools from
the admin UI after an online activation with a rotating developer key. The
key is shown by the small Go license service in
[`tools/license-server/`](tools/license-server/README.md) (container
`eblocker-license-server`, host port `10.0.17.83:18091`, proxied by ShieldPM
under `/license/` on the external domain like APT updates; admin page at
`https://apt-eblocker.clawsucht.eu/license/admin` (`/license/` redirects
there), health at `https://apt-eblocker.clawsucht.eu/license/healthz`). The
LAN IP `https://10.0.17.138/license/admin` is only an internal
test/diagnostic fallback; where OPNsense does not resolve the domain
internally, tests temporarily add `10.0.17.138 apt-eblocker.clawsucht.eu` to
`/etc/hosts` and restore it afterwards. The standard local
`FAMLFT` license remains unchanged and independent; the service keeps no
device registry, statistics or heartbeat/deactivation state.

The default security posture stays locked down: `openssh-server` is installed
through the `eblocker-baseconfig` dependency but `ssh.service`/`ssh.socket`
are disabled with no listener on port 22, root is locked with its password
hash removed from `/etc/shadow` and `/etc/shadow-`, and VM images ship
without SSH host keys. On every boot `eblocker-developer-guard.service` runs
before SSH, verifies the device-bound token offline, and when Developer Mode
is not validly activated removes the root hash, root/developer SSH keys and
the SSH drop-in and stops/disables `ssh.service`/`ssh.socket` (fail-closed,
independent of `icapserver`); with a valid token it changes nothing.
Activation stores an Ed25519-signed, device-bound token
(`/opt/eblocker-icap/developer/activation.json`, `0600`); after activation it
works offline across reboots and package updates. Deactivation and factory
reset remove the token, disable SSH, remove the root password hash and clear
authorized keys and remove all debug drop-ins.

Configuration keys `developer.license.server.url` and
`developer.mode.state.dir` are documented in
[`docs/configuration-reference.md`](docs/configuration-reference.md); full
setup, admin page, activation, tools, security model, backup/key custody,
reverse proxy, firewall, verification and factory-reset documentation is in
[`docs/DEVELOPER_MODE.md`](docs/DEVELOPER_MODE.md). See also
[`docs/APT_SERVER.md`](docs/APT_SERVER.md) and
[`workflows/proxmox/README.md`](workflows/proxmox/README.md) for the server
and ShieldPM deployment.

## Documentation

* [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — components, ports, request flows, data stores.
* [docs/DATA_FLOW.md](docs/DATA_FLOW.md) — external services, privacy/egress inventory, stored data.
* [docs/RUNBOOK.md](docs/RUNBOOK.md) — services, logs, backup/restore, updates, troubleshooting.
* [docs/configuration-reference.md](docs/configuration-reference.md) — all 426 keys from `configuration.properties` (credential-like values redacted; static keystore passwords removed).
* [docs/ECOSYSTEM.md](docs/ECOSYSTEM.md) — overview of the 26 repositories in the eblocker organization.
* [docs/GLOSSARY.md](docs/GLOSSARY.md) — English/German domain glossary with code identifiers.
* [docs/SECURITY_AUDIT.md](docs/SECURITY_AUDIT.md) — fixed and remaining security risk items.
* [docs/ON_DEVICE_VERIFICATION.md](docs/ON_DEVICE_VERIFICATION.md) — packaged `.deb` install and runtime checks on a Debian Bookworm systemd test device, including the created test device.
* [docs/VM_VERIFICATION.md](docs/VM_VERIFICATION.md) — persistent KVM Debian Bookworm verification VM with real Squid/CoreDNS/network-tools, final package state, verification summary and helper usage (`tools/vm/eblocker-vm.sh`, `tools/vm/upnp-lab.sh`, `tools/vm/visual-check.mjs`).
* [docs/VM_IMAGE.md](docs/VM_IMAGE.md) — reproducible distributable eBlocker KVM image build (`tools/vm/build-vm-image.sh`): Debian 12 base, final local APT packages, first-boot keystore secrets, factory reset, qcow2/VDI/VMDK artifacts and seedless boot verification.
* [docs/RASPBERRY_PI_IMAGE.md](docs/RASPBERRY_PI_IMAGE.md) — reproducible eBlocker Raspberry Pi ARM64 image build (`tools/rpi/build-rpi-image.sh`): Raspberry Pi OS Lite 64-bit Bookworm base, arm64/all packages and multiarch APT prerequisites, qemu-user chroot, ifupdown/eth0, APT LAN CA/source, first-boot keystore, offline factory reset, `.img.xz` + `SHA256SUMS` for Raspberry Pi Imager.
* [docs/VM_LIFECYCLE_VERIFICATION.md](docs/VM_LIFECYCLE_VERIFICATION.md) / [docs/VM_LIFECYCLE_FIXES.md](docs/VM_LIFECYCLE_FIXES.md) — backup/restore, factory reset, password reset and PBKDF2 verification on KVM clones, fixed F1/F2/F7; F3/F4/F5/F6 fixed in [docs/VM_BACKUP_SECURITY_FIXES.md](docs/VM_BACKUP_SECURITY_FIXES.md) and ADR-0017.
* [docs/VM_BACKUP_SECURITY_FIXES.md](docs/VM_BACKUP_SECURITY_FIXES.md) — authenticated configuration backups v6/v7 (PBKDF2/HMAC/key-check/AES-256-GCM, ADR-0015/0017), F4 restore semantics, backup API error mapping (F5) and session-IP fix (F6), with live clone and final main-VM verification.
* [docs/LOCAL_LICENSE.md](docs/LOCAL_LICENSE.md) — cloud-free local FAMLFT license default, cloud opt-in, local UI behavior and verification (ADR-0016).
* [docs/APT_SERVER.md](docs/APT_SERVER.md) — self-hosted signed APT repository (port 18090, gpgv, container), jdeb build-qualified package versions, client configuration and APT upgrade verification.
* [docs/VM_UPNP_VERIFICATION.md](docs/VM_UPNP_VERIFICATION.md) / [docs/VM_UPNP_FIXES.md](docs/VM_UPNP_FIXES.md) — router UPnP/real LAN-client lab verification and fixed delete-failure/listener-race defects.
* [docs/VM_BROWSER_VERIFICATION.md](docs/VM_BROWSER_VERIFICATION.md) / [docs/VM_BROWSER_FIXES.md](docs/VM_BROWSER_FIXES.md) / [docs/VM_UI_F6_FIXES.md](docs/VM_UI_F6_FIXES.md) — visual browser, iframe/Pause and first-run wizard verification and fixes, plus UI-F6 mobile polish, local-license UI and backup-dialog alignment.
* [eblocker-ui/e2e/README.md](eblocker-ui/e2e/README.md) — Playwright smoke/E2E suite for all five SPAs (22 tests in the 4.6.10 suite, 22 pass/0 fail/0 skip on final VM106 for 4.6.10; `playwright-core`, no browser download).
* [docs/UI_MIGRATION.md](docs/UI_MIGRATION.md) — completed UI migration record (all five SPAs on Vue 3/Vite/TypeScript; AngularJS/Gulp/Karma removed).
* [docs/adr/](docs/adr/) — architecture decision records.
* [CONTRIBUTING.md](CONTRIBUTING.md), [SECURITY.md](SECURITY.md), [CHANGELOG.md](CHANGELOG.md).

Developer documentation from the ecosystem is maintained in the
[`eblocker-docs`](https://github.com/eblocker/eblocker-docs) repository
(published at [developer.eblocker.org](https://developer.eblocker.org/)).

## Prerequisites

The production appliances run on Debian (Bookworm for current VM images and
Raspberry Pi OS Lite 64-bit Bookworm for the ARM64 Raspberry Pi image; see
[docs/RASPBERRY_PI_IMAGE.md](docs/RASPBERRY_PI_IMAGE.md)).
For local development you need:

* **JDK 21** for building/testing (`java -version` should report 21; the
  compiler target is Java 17 via `--release 17`). On Debian Bookworm install
  OpenJDK 21 from your distribution/backports or a vendor build. The
  packaged services run on Java 17+, which Bookworm's
  `default-jre-headless` provides.
* **Maven Wrapper** — use `./mvnw` from the repository root (downloads
  Apache Maven 3.9.9 on first use). A system Maven 3.9+ works as fallback.
* **Node.js 24** (`node -v`) for direct UI development. The Maven UI build
  downloads Node `v24.24.0` through `frontend-maven-plugin` and runs
  `npm ci` (target state).
* **Go >= 1.27.5** and `make` for packaging `eblocker-icapserver`: Maven
  cross-builds the static `eblocker-tls-forwarder` and `eblocker-quic-proxy`
  binaries for `amd64` and `arm64` into the Debian package
  (`make -C eblocker-tls-forwarder test` and
  `make -C eblocker-quic-proxy test` run the Go unit tests; CI pins Go
  1.27.5 and uses the modules' `go.mod`/`go.sum` files).
* **Redis** server and `redis-cli` on `localhost:6379` (local package or
  the Docker command below).
* **IPv6 enabled** on the loopback/network interfaces for full local
  functionality; the backend throws startup exceptions without it.

### Debian Bookworm notes

* **Java 21 (build) vs Java 17 (runtime):** Bookworm's default repositories
  may not provide JDK 21; install it from backports or a vendor distribution
  and make sure `JAVA_HOME`/`PATH` select it before running `./mvnw`.
  `eblocker-parent/pom.xml` sets `java.release=17`, so the `.deb` packages
  (which depend on `default-jre-headless`) run on Bookworm's OpenJDK 17.
  The `eblocker-icapserver` package also depends on `unzip` for the
  postinst registration-truststore migration.
* **Redis:** `sudo apt-get install redis-server redis-tools` works for
  local development; start it as a user process or via systemd as described
  below.

### Maven authentication (GitHub Packages)

Several `org.eblocker` artifacts (`eblocker-top`, `netty-icap`, and the
`eblocker` publishing target) are hosted on GitHub Packages. No credentials
or `settings.xml` are committed to this repository.

1. Copy the example:

   ```sh
   cp settings.xml.example ~/.m2/settings.xml
   ```

2. Export a GitHub username and a token that can read packages from the
   `eblocker` organization. A classic PAT with `read:packages` (or a
   fine-grained token with package read access) is sufficient for building:

   ```sh
   export GITHUB_ACTOR=<your-github-username>
   export GITHUB_TOKEN=<token-with-read-packages>
   ```

   The example file uses `${env.GITHUB_ACTOR}` / `${env.GITHUB_TOKEN}` for
   the server IDs `eblocker-top`, `netty-icap`, and `eblocker`.
3. Never commit `settings.xml` or real tokens. `settings.xml` is ignored by
   `.gitignore`. If a token was ever committed or shared, revoke it
   immediately (see [SECURITY.md](SECURITY.md)).

## Build and test

Run commands from the repository root unless stated otherwise.

### Backend and all modules

```sh
./mvnw clean test                 # all modules (includes UI tests)
./mvnw -pl eblocker-icapserver -am test
./mvnw -pl eblocker-certificate-validator -am test
./mvnw clean package              # builds JARs and Debian packages
```

Packaging uses jdeb 1.15 in the target state and produces `.deb` files in
the module `target` directories (see each `pom.xml`). Current verified test
counts on this branch (4.6.12 final release, see
`/var/lib/eblocker-vm/evidence/4.6.12/{prep,vm106-final}/REPORT.md`; 4.6.11 final
historical `/var/lib/eblocker-vm/evidence/4.6.11/prep/REPORT.md` and
`.../vm106-final/REPORT.md`; 4.6.10 final historical
`/var/lib/eblocker-vm/evidence/4.6.10/prep/REPORT.md` and
`.../vm106-final/REPORT.md`; 4.6.9 final historical
`/var/lib/eblocker-vm/evidence/4.6.9/prep/REPORT.md` and
`.../vm106-final/REPORT.md`): **3176 icapserver tests at 4.6.12 release
(0 failures/errors, 7 skipped incl. `DeveloperBootGuardPackagingTest` 4
tests; 4.6.11 release: 3172), 86 certificate-validator tests, baseconfig 0
tests**, **695 UI Vitest tests in 52 files** (4.6.11/4.6.12: 695/52; 4.6.10:
608/48), **22 Playwright smoke/E2E tests** (22 pass/0 fail/0 skip on VM106
for 4.6.10 and 4.6.9; 4.6.11 VM106 UI 11/11 incl. Splash/Message Center;
4.6.12 final VM106 63/63 incl. UI 11/11), Go license-server
`go test ./...`/`go vet ./...` PASS, Go **110 PASS** (4.6.10 CoreDNS 5
packages incl. TCP filtered-view and Unbound hiding tests; TLS-forwarder,
QUIC proxy incl. race/vet; 4.6.9 final: 109/109);
npm reports 5 moderate dev-chain advisories (`npm audit --omit=dev`: 0). CI
(`.github/workflows/verify.yml`) runs `./mvnw -B -ntp verify` on JDK 21 and
Node 24 with `settings.xml.example` and workflow-token authentication;
release/security workflows (CodeQL, dependency review, OSV scanner,
Dependabot) are under `.github/` and summarized in
[docs/SECURITY_AUDIT.md](docs/SECURITY_AUDIT.md).

### UI

With Maven (downloads Node 24.24.0, runs `npm ci` and the Vite builds):

```sh
./mvnw -pl eblocker-ui -am test
```

Directly with Node 24 in `eblocker-ui/`:

```sh
cd eblocker-ui
npm ci
npm test                          # Vitest (jsdom, 462 tests in 35 files)
npm run typecheck:vue             # vue-tsc typecheck
npm run build:vue                 # Vite build -> build/{setup,advice,controlbar,dashboard,settings}
npm run dev:vue:settings          # Vite dev server for one SPA (also :setup/:advice/:controlbar/:dashboard)
npm run test:e2e:test-device      # Playwright smoke/E2E against a running eblocker-test-device (see eblocker-ui/e2e/README.md)
```

The Playwright smoke/E2E suite (`eblocker-ui/e2e/`) checks all five SPAs,
security headers/CSP/HSTS, auth/token behavior and authenticated admin pages.
Generic runs use `npm run test:e2e` with configurable URLs/Chromium; the
`test-device` script enters the Docker container's network namespace so
`X-Forwarded-For` attribution and HTTPS SNI work.

For a fast, unobfuscated debugging package:

```sh
./mvnw -am -pl eblocker-ui -P quickrun clean package
```

The UI build produces SPAs under `eblocker-ui/build/`. The backend serves
them from `documentRoot` (default `/opt/eblocker-icap/htdocs`).

## Local development setup

### 1. Create runtime directories

The backend expects `/opt` paths from the packaged configuration. In the
following examples `SRC` is a source directory, e.g.:

```sh
export SRC=$HOME/src
```

Create the directories and make them writable for your user:

```sh
sudo mkdir -p /opt/eblocker-icap/conf/eblocker \
  /opt/eblocker-icap/conf/filter \
  /opt/eblocker-icap/keys \
  /opt/eblocker-icap/network \
  /opt/eblocker-icap/registration \
  /opt/eblocker-icap/tmp \
  /opt/eblocker-network/bin \
  /opt/eblocker-lists/lists \
  /var/cache/eblocker-icap/domainblacklist/lists \
  /var/cache/eblocker-icap/domainblacklist/profiles

sudo chown -R "$USER" /opt/eblocker-icap /opt/eblocker-network \
  /opt/eblocker-lists /var/cache/eblocker-icap
chmod 750 /opt/eblocker-icap/keys  # local dev; packaged installs use 0750/2750 with proxy group access
```

The packaged service runs as `icapd`; for local development the files must
be readable/writable by your user. See
[docs/RUNBOOK.md](docs/RUNBOOK.md) for production ownership/permissions.

### 2. Generate local keystore secrets

Packaged configuration no longer contains static keystore/truststore
passwords. The backend and certificate validator require
`/opt/eblocker-icap/keys/keystore-secrets.properties` (mode 0640/0600) plus
a rekeyed copy of the registration truststore. For local development,
generate random per-checkout secrets from the source tree (this also rekeys
any local JKS files created with the old development password, and is
idempotent):

```sh
sh tools/setup-dev-keystore-secrets.sh
```

Never copy a generated secrets file to another machine or commit it. If you
use a different key directory, set `EBLOCKER_ICAP_KEYDIR` for the script and
`keystore.secrets.path` in the local configuration overlay (and in the
certificate-validator local properties if you run it separately).

### 3. Create local configuration

Create `/opt/eblocker-icap/conf/configuration.properties` (this path is
loaded as an overlay on top of the packaged
`eblocker-icapserver/src/main/resources/configuration.properties`):

```properties
documentRoot=/home/user/src/eblocker/eblocker-ui/build
redis.snapshot.directory=/home/user/src/redis

# only if your network interface is not eth0:
network.interface.name=ethXYZ

# only necessary on macOS and Linux:
system.path.cpu.info=/home/user/src/eblocker/eblocker-icapserver/src/test/resources/test-data/cpuinfo.txt
```

Make sure `documentRoot` points to your built UI (`eblocker-ui/build`).
For local simulation of the network, you can instead point the
`script_wrapper` at the
[`eblocker-environment-simulator`](https://github.com/eblocker/eblocker-environment-simulator).

### 4. Create the `script_wrapper` stub

The backend invokes privileged host scripts through
`/opt/eblocker-network/bin/script_wrapper`. For a minimal local stub:

```sh
cat > /opt/eblocker-network/bin/script_wrapper <<'EOF'
#!/bin/sh
exit 0
EOF
chmod +x /opt/eblocker-network/bin/script_wrapper
```

### 5. Start Redis

With Docker:

```sh
mkdir -p "$SRC/redis"
docker run --name redisEblocker -v "$SRC/redis:/data" -d -p 127.0.0.1:6379:6379 \
  redis:latest --save 60 1
```

Without Docker:

```sh
mkdir -p "$SRC/redis"
cd "$SRC/redis"
redis-server
```

In both cases set the `gateway` key to your router's IP address:

```sh
redis-cli set gateway 192.168.1.1
```

### 6. Start the backend

From an IDE, start
`org.eblocker.server.app.EblockerServerApp` in `eblocker-icapserver` (a
preconfigured IntelliJ runner exists in `.run/`). Or with Maven:

```sh
./mvnw -pl eblocker-icapserver exec:exec
```

You should then be able to open the settings app at
<http://localhost:3000/> (HTTPS on port 3443 becomes available after the
eBlocker CA and server certificate are generated/enabled).

### Optional: build and install lists locally

The backend reads list metadata and filter data from `/opt/eblocker-lists`.
Clone [`eblocker-lists`](https://github.com/eblocker/eblocker-lists), build
the package, and copy the lists into place:

```sh
git clone https://github.com/eblocker/eblocker-lists.git "$SRC/eblocker-lists"
cd "$SRC/eblocker-lists"
mvn package -Pupdate-lists -Dmaven.test.skip=true
rm -rf /opt/eblocker-lists/lists
cp -r target/package/eblocker-lists/lists /opt/eblocker-lists/
```

## Development recipes

### Create a new device

Publish a new `ARP_IN` event (requires a running Redis):

```sh
redis-cli PUBLISH arp:in "2/a483e7511cef/172.20.10.8/a483e7511c88/172.20.10.5"
```

The first IP is from your local subnet (the second IP does not matter). For
more devices, change the MAC and the first IP. On a real device this event
is produced by `eblocker-network-tools` (`arpread`/`arpwrite`).

### Simulate SSL errors

Append a synthetic Squid certificate error to `/var/log/squid/cache.log`:

```sh
NOW=$(date +"%Y/%m/%d %T")
if [ -z "$1" ]; then
  STAMP=$(date +%Y-%m-%d-%H-%M-%S)
  DOMAIN="$STAMP-autogen.com"
else
  DOMAIN=$1
fi
echo "$NOW kid1| eblkr: 20:X509_V_ERR_UNABLE_TO_GET_ISSUER_CERT_LOCALLY log_addr: 172.20.10.6:57608 host: 169.50.46.74 sni: $DOMAIN cert: FOO" >> /var/log/squid/cache.log
```

Pass a domain name as the first argument or let the script generate one
from the current timestamp.

### Reset the local development environment

To reset back to the point where the activation wizard appears:

1. Stop the ICAP server and Redis.
2. Remove the Redis dump, e.g. `$SRC/redis/dump.rdb` (or
   `redis.snapshot.directory/dump.rdb`).
3. Remove `/opt/eblocker-icap/registration/registration.properties`.
4. Optionally remove generated keys under `/opt/eblocker-icap/keys/ssl/`
   and `/opt/eblocker-icap/keys/systemkey.properties` to regenerate the
   local PKI.

## Troubleshooting

* **Maven 401/403 against GitHub Packages:** verify `~/.m2/settings.xml`
  exists, `GITHUB_ACTOR`/`GITHUB_TOKEN` are exported in the current shell,
  and the token can read packages (`read:packages`). Do not add fallback
  credentials to the repository.
* **Backend exits during startup (system requirements):** check
  `java -version` satisfies the runtime (build with JDK 21 / bytecode 17;
  packaged runtime needs Java 17+, e.g. `default-jre-headless`), IPv6 is
  enabled, and Redis is reachable at `localhost:6379` (`redis-cli ping`
  should return `PONG`). Startup status is written to the console and shown
  by the boot screen.
* **Redis connection refused:** start Redis (Docker or `redis-server`),
  confirm the port with `redis-cli -h 127.0.0.1 ping`, and verify the
  `gateway` key is set.
* **UI not served / stale UI:** rebuild the UI (`npm run build:vue` or the
  Maven UI build) and confirm `documentRoot` in
  `/opt/eblocker-icap/conf/configuration.properties` points to
  `eblocker-ui/build`.
* **Port already in use:** ports 3000 and 3443 (HTTP/HTTPS) and 1344 (ICAP)
  must be free for the local backend. Do not run a second instance.
* **Redis data corrupt after a crash:** the backend can restore
  `dump.rdb.N` backups from `redis.snapshot.directory`; see
  [docs/RUNBOOK.md](docs/RUNBOOK.md).

## License

The eBlocker backend and UI are licensed under the **European Union Public
Licence v. 1.2 (EUPL-1.2)**; see [LICENSE.md](LICENSE.md). The Squid proxy
is maintained separately under its upstream GPL license; see
[docs/adr/0001-license-eupl-and-squid-boundary.md](docs/adr/0001-license-eupl-and-squid-boundary.md).
