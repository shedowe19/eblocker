# On-Device Verification (Debian Bookworm test device)

Date: 2026-12-18. Scope: packaged `.deb` installation and runtime behaviour
on a Debian Bookworm systemd environment, complementing unit tests and
build checks. This document records the test environment, the issues found
and fixed, the created test device, and the observed results. No secrets or
credentials are reproduced here.

## 1. Test environment

A disposable Docker container was created from `debian:bookworm` with
systemd as PID 1 and the runtime dependencies of the packaged modules:

* `systemd`, `default-jdk-headless` (Debian Bookworm provides OpenJDK 17),
  `redis-server`, `tor`, `tor-geoipdb`, `openvpn`, `isc-dhcp-client`,
  `isc-dhcp-server`, `tshark`, `ipset`, `sysstat`, `netcat-openbsd`, `curl`,
  `traceroute`, `iputils-ping`, `procps`, `ca-certificates`, `unzip`.
* Real external eBlocker components that are not part of this repository
  (`eblocker-network-tools`, `eblocker-squid`, `eblocker-coredns`) were
  replaced by minimal dummy Debian packages satisfying dependency resolution.
* The `eblocker-environment-simulator` (patched Go build) ran as
  `/opt/eblocker-environment-simulator/simulator`; its `script_wrapper` stub
  was installed at `/opt/eblocker-network/bin/script_wrapper` so privileged
  host scripts are simulated and ARP/DHCP messages use Redis pub/sub.
* List data was provisioned under `/opt/eblocker-lists/lists`
  (`appModules.json` and `parentalcontrol-search-engines.json` from
  `eblocker-lists`; empty placeholders for optional malware/parental-control
  lists and daily news) and `/opt/eblocker-lists/news/daily-news.json`.
* The container ran with `--privileged --cgroupns=host`, cgroup/systemd
  mounts, and published HTTP `3000 -> 13000` and HTTPS `3443 -> 13443`.
* The packaged `icapd` system user was pre-created in the container with
  `adduser --system --group --home /opt/eblocker-icap --no-create-home
  --shell /usr/sbin/nologin icapd`; on a real appliance this is done by the
  bootstrap image. Afterwards the four locally built `.deb` packages
  (`eblocker-icapserver`, `eblocker-certificate-validator`, `eblocker-ui`,
  `eblocker-baseconfig`) installed and configured successfully with
  `apt-get install`.

The environment has no real Squid, CoreDNS, license server access, real
router/UPnP device, or DHCP leases. External egress failures (for example
`my.eblocker.org` 404 for the unregistered device, missing
`/var/lib/dhcp/dhclient.eth0.leases`, no IPv6 link-local address) are
expected sandbox limitations, not product regressions.

## 2. Issues found on-device and fixed

1. **Java runtime mismatch:** the first packaged build used Java 21
   bytecode (class version 65), while Debian Bookworm's
   `default-jdk-headless`/`default-jre-headless` runtime is OpenJDK 17
   (class version 61). Services failed with
   `UnsupportedClassVersionError ... class file version 65.0 ... up to 61.0`.
   Fix: keep the build/test toolchain on JDK 21, compile bytecode with
   `--release 17` (`<java.release>17</java.release>` in
   `eblocker-parent/pom.xml`), and depend on `default-jre-headless` in the
   `icapserver` and `certificate-validator` packages. Verified: packaged
   classes have major version `61`, services start on OpenJDK 17.0.21.1.
2. **Missing `unzip` for truststore extraction:** the `eblocker-icapserver`
   postinst extracts the registration truststore from a jar during
   `migrate-keystore-secrets`. `unzip` is now an explicit package
   dependency. The postinst generated
   `/opt/eblocker-icap/keys/keystore-secrets.properties` (0640
   `icapd:proxy`) and rekeyed
   `/opt/eblocker-icap/keys/ssl/registration-truststore.jks` (0640
   `icapd:proxy`).
3. **Tor cookie authentication quoting:** `TorController` sent
   `AUTHENTICATE "<hex>"` with quotes; a real Tor control port rejected it
   with `515 Authentication failed: Wrong length on authentication cookie`.
   Tor expects the hex cookie without quotes. `TorController` and
   `TorControllerTest` were fixed to send `AUTHENTICATE <hex>`. Verified:
   `icapserver` holds an established TCP connection to `127.0.0.1:9051`
   (and Tor's `CookieAuthentication 1` + `_tor-eblocker` group file
   permissions are intact).

The test container was recreated from the updated base image, the rebuilt
packages (timestamp `20261218074518`) were copied to `/root/debs`, and a
fresh install succeeded. A subsequent `apt-get install --reinstall` of the
same packages also succeeded (idempotent postinst; services restarted and
stayed active, keys, CA certificate, Redis device data, and the token
revocation epoch were preserved).

## 3. Created test device

A test client device was created through the simulated ARP input channel
(the same Redis pub/sub message that `eblocker-network-tools` produces on a
real network):

```sh
redis-cli PUBLISH arp:in "2/a1b2c3d4e5f6/172.17.0.50/0242ac110001/172.17.0.1"
```

Result:

* Device ID `device:a1b2c3d4e5f6`, MAC `a1:b2:c3:d4:e5:f6`, IP
  `172.17.0.50`, enabled, automatic filter mode, persisted as Redis hash
  `device:a1b2c3d4e5f6`.
* Renamed to **`Test Device`** through the admin API
  (`PUT /api/adminconsole/devices/device:a1b2c3d4e5f6` with an admin token
  and `X-Forwarded-For: 172.17.0.50`); both the API response and Redis show
  the new name after reinstall.

## 4. Verification results

All checks below were executed against the installed packages in the
test container after the rebuild/reinstall.

| Area | Result |
| --- | --- |
| Packaging/runtime | `eblocker-icapserver`, `eblocker-certificate-validator`, `eblocker-ui`, `eblocker-baseconfig` 4.1.2 installed; `icapserver` depends on `default-jre-headless, unzip`; runtime `openjdk version "17.0.21.1"`. |
| Services | `redis-server`, `tor@eblocker`, `certvalidator`, `icapserver` all `active`. |
| Ports | Java listening on HTTP `*:3000`, HTTPS `*:3443`; cert-validator `127.0.0.1:7443`; Tor control `127.0.0.1:9051`; Redis `127.0.0.1:6379`. |
| UI/SPA delivery | `/setup/`, `/advice/`, `/controlbar/`, `/dashboard/`, `/settings/` return 200 with their referenced `./assets/*.js` and `./assets/*.css` files (10/10 assets, 200). |
| Security headers | All five SPAs on HTTP and HTTPS return strict `Content-Security-Policy`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: same-origin`, `Permissions-Policy`; HTTPS adds `Strict-Transport-Security: max-age=31536000`; `X-Frame-Options: SAMEORIGIN` on setup/settings/dashboard, intentionally absent for framed advice/controlbar. |
| HTTPS/CA | After creating the CA and enabling SSL through the admin API (default CA options, 36 months), `icapserver` bound `*:3443` and served `/settings/` with HSTS and CSP. Certificate SAN contains the container IP `172.17.0.6` and `eblocker.box`; SNI must match one of those names. |
| TLS cert-validator | `certvalidator` active on `127.0.0.1:7443`; generated `icapserver.jks`, `eblocker.jks`, `eblocker.key`, `eblocker.cert`, `parentControlRedirect.jks` are 0640 `icapd:proxy` under `keys/ssl` (2750 setgid). |
| Tor control | Established socket `java <-> 127.0.0.1:9051` after cookie authentication with fixed unquoted command; cookie 0640 group `_tor-eblocker`, `icapd` member. |
| JWT key & restart persistence | `/opt/eblocker-icap/keys/jwt-signing.key` 0600 `icapd:icapd`; a dashboard token issued before `systemctl restart icapserver` still returned 200 afterwards; same key hash across restart/reinstall. |
| Token revocation | Token claims carry `tv`; enabling an admin password incremented Redis `token_revocation_epoch` from empty to 1 and immediately made old dashboard tokens return 401, while newly logged-in admin tokens and fresh dashboard tokens worked. Disabling the password incremented the epoch to 2 and invalidated the admin token; epoch persisted across service restart and reinstall. |
| Dashboard narrowing | Dashboard token `/api/dashboard/users` response has no `birthday` field; `/api/dashboard/openvpn/status` returns only `isRunning`/`isFirstStart` (no mapped port/external address/port-forwarding fields). |
| Keystore secrets | `keystore-secrets.properties` 0640 `icapd:proxy` (values redacted in logs); `keys/` 0750 `icapd:proxy`; `icapd` groups include `proxy`, `redis`, `_tor-eblocker`; `certvalidatord` in group `proxy`. |
| MapDB stats | `/var/cache/eblocker-icap/stats.db` (1 MiB) and `stats.db.wal.0` created, 0640 `icapd:icapd`. |
| Application logs | No product startup exceptions after the fixes; remaining warnings/errors are environment-related (external license server 404, no DHCP client lease, no IPv6 link-local address, external malware-list fetch failure). |
| Packaging idempotency | Same-version `apt-get install --reinstall` of all four `.deb`s exited 0, postinst scripts completed, `icapserver` restarted, HTTPS/HTTP served again, device data/keys/epoch preserved. |

## 5. Remaining verification limits

The Docker test-device environment still has dummy ecosystem packages and no
real router/UPnP or license server. The KVM verification VM and dedicated labs
cover those areas with real `eblocker-squid`, `eblocker-coredns`,
`eblocker-network-tools`, emulated UPnP IGD and real systemd/reboot behavior:

* **Real components and router UPnP:** verified on the KVM VM and UPnP lab
  (`evidence/verification.txt`, `evidence/upnp*/`) with real Squid/CoreDNS/
  network-tools and an emulated IGD; see
  [VM_VERIFICATION.md](VM_VERIFICATION.md),
  [VM_UPNP_VERIFICATION.md](VM_UPNP_VERIFICATION.md) and
  [VM_UPNP_FIXES.md](VM_UPNP_FIXES.md). Still external/real-hardware:
  physical router/MiniUPnPd, real LAN hardware and production filter lists.
* **Browser, visual and iframe flows:** automated Playwright smoke/E2E (21
  tests) passes on `eblocker-test-device` (see §7) and was rerun 21/21 against
  the finalized main VM (`evidence/final-open-points/` and final integration
  `evidence/final-all/main-vm/06-e2e.log`); visual/iframe/first-run checks and
  fixes are recorded in [VM_BROWSER_VERIFICATION.md](VM_BROWSER_VERIFICATION.md)
  and [VM_BROWSER_FIXES.md](VM_BROWSER_FIXES.md). UI-F6 mobile polish and
  backup-dialog alignment were fixed and verified in
  [VM_UI_F6_FIXES.md](VM_UI_F6_FIXES.md) (mobile CLS 0, clipped titles 0,
  small targets 0; 48/48 visual targets; 37/37 v6 backup-flow checks). Focused
  local-license UI checks passed 18/18 EN + 18/18 DE on a fresh clone and
  18/18 on the main VM; v7 backup-dialog checks passed 15/15
  (`evidence/final-all/`).
* **Destructive lifecycle and slow-CPU timing:** backup/restore, factory reset
  and password reset across a real reboot were exercised on disposable KVM
  clones, including PBKDF2 timing on 1 vCPU at 50%/25% throttling
  (`evidence/lifecycle*/`; see
  [VM_LIFECYCLE_VERIFICATION.md](VM_LIFECYCLE_VERIFICATION.md) and
  [VM_LIFECYCLE_FIXES.md](VM_LIFECYCLE_FIXES.md)). F3/F5/F6 backup/session
  fixes were live-verified on a fresh clone with the v6 stage (65/65 API +
  37/37 UI checks; [VM_BACKUP_SECURITY_FIXES.md](VM_BACKUP_SECURITY_FIXES.md));
  final package `4.1.2.20261218170058` fixes backup v7/SEC-30 and F4/SEC-24
  (63/63 API checks) and adds cloud-free local FAMLFT license/APT upgrade
  (no cloud journal entries with cloud domains mapped to 127.0.0.1; APT
  client upgrade/hash/idempotency). Real ARM/weak appliance hardware timing
  remains open.
* The built-in local FAMLFT license (`localMode=true`, `OK_UNREGISTERED`) is
  active on both devices/VM; real external cloud opt-in, GitHub Actions
  workflow runs and old PAT revocation/history cleanup still require external
  network/CI/operational access outside this sandbox. Mobile/DynDNS/Doctor
  remain the only cloud-dependent features.

## 6. Legacy keystore password fallback removal verification (ADR-0014)

Additional disposable Debian Bookworm systemd containers were created from
the same `eblocker-test-base:bookworm` image (separate from
`eblocker-test-device`, which was left untouched) with the rebuilt
`20261218081433` packages (OpenJDK 17.0.21.1, dummy ecosystem packages,
environment simulator, lists snapshot, pre-created `icapd` user):

| Scenario | Result |
| --- | --- |
| Fresh install | `apt-get install /root/new-debs/*.deb` exited 0. `keystore-secrets.properties` (`0640 icapd:proxy`) contains all five keys with fresh 48-hex random values (no legacy values); `registration-truststore.jks` (`0640 icapd:proxy`) was extracted and rekeyed, readable with the new secret and rejected with the legacy truststore password. `redis-server`, `tor@eblocker`, `certvalidator`, `icapserver` all active; no startup errors; `certvalidator` started once after `icapserver` postinst. |
| Legacy upgrade state | Old `4.1.2` packages were installed, then stopped; secrets file and migrated truststore removed; `eblocker.jks`, `eblocker-renewal.jks` (alias `root`), `icapserver.jks`, `icapserver-renewal.jks` (alias `https`) and `parentControlRedirect.jks` (alias `parentalControlRedirectService`) recreated with the legacy static password. Reinstalling the rebuilt packages exited 0; postinst rekeyed all five JKS files plus `registration-truststore.jks` to random secrets; every JKS reads with its new secret and rejects the legacy password; permissions `0640 icapd:proxy`; all four services active; no migration temp/backup files left. |
| Idempotent reinstall | Reinstalling the rebuilt packages again exited 0; SHA-256 of `keystore-secrets.properties` and all six JKS files unchanged; all services active. |
| No runtime fallback | With the secrets file moved away, `icapserver` and `certvalidator` both refused to start and logged the actionable `Keystore secrets file ... does not exist. Run /opt/eblocker-icap/scripts/migrate-keystore-secrets ...` error (systemd retried); restoring the file and restarting brought both back active. |
| Local dev helper | `EBLOCKER_ICAP_KEYDIR=/tmp/... sh tools/setup-dev-keystore-secrets.sh` generated random secrets and a rekeyed local truststore (`0640`), was idempotent on rerun, and produced a truststore readable with the generated secret. |

Both temporary verification containers were removed afterwards. No source
change was made to the existing `eblocker-test-device` container or its data.

## 7. License activation, admin UI checks and Playwright smoke/E2E

* **Offline fallback license:** to make the authenticated admin-console pages
  accessible without cloud access, `my.eblocker.org` was temporarily mapped to
  `127.0.0.1` inside the test container (with a backup/restore of
  `/etc/hosts`), `icapserver` was restarted until
  `GET /api/adminconsole/setup/info` reported `registrationAvailable:false`,
  and `POST /api/adminconsole/registration` with
  `{"fallbackRegistration":true,"deviceName":"Test Device"}` was sent using an
  `ADMINCONSOLE` token (`X-Forwarded-For: 172.17.0.50`). The original
  `/etc/hosts` was restored and `icapserver` restarted afterwards; no
  persistent network/config override remains.
* **Resulting test-device state:** `registrationState=OK_UNREGISTERED`;
  Redis `ProductInfo:0` is `FAMLFT` / `eBlocker Family Lifetime (Cube)` with
  features `WOL,BAS,PRO,FAM`; `setupRequired=false`; admin password remains
  disabled; token revocation epoch `2`; `Test Device`
  (`device:a1b2c3d4e5f6`, `172.17.0.50`) preserved; SSL/CA/JWT key hashes and
  modes unchanged; `redis-server`, `tor@eblocker`, `certvalidator` and
  `icapserver` active; HTTP/HTTPS working.
* **UI fallback defect fixed:** the activation wizard sent `fallback:true`
  while the backend DTO maps `@JsonProperty("fallbackRegistration")`.
  `ActivationView.vue` now sends `fallbackRegistration:true` (typed
  `RegistrationUserData`); 2 new Vitest tests in
  `src-vue/__tests__/settings-activation.spec.ts` cover the offline fallback
  payload and unchanged normal registration (current UI suite: 462 Vitest
  tests / 35 files, including browser-fix, backup-dialog and local-license
  regressions).
* **Admin pages verified in German (Playwright):**
  `/settings/#!/home/license`, `/settings/#!/devices/list` (shows `Test
  Device` and `172.17.0.50`), `/settings/#!/filter`,
  `/settings/#!/system` and `/settings/#!/system/status` — no console errors,
  page errors or failed HTTP requests.
* **Playwright smoke/E2E suite:** `eblocker-ui/e2e/` (Node test runner +
  `playwright-core`, system Chromium, no browser download) with
  `npm run test:e2e` and `npm run test:e2e:test-device`. The test-device
  script enters the container network namespace and sets
  `X-Forwarded-For: 172.17.0.50` so loopback requests are trusted and
  attributed to the test device; for missing/stale-`tv` token checks it reads
  the JWT signing key in memory via `docker exec` (not logged or stored).
  Result: **21/21 tests passed** — all five SPAs over HTTP and HTTPS (titles,
  rendered content, referenced assets 200, strict CSP/security headers/HSTS,
  `X-Frame-Options` rules, no console/page errors), dashboard token `tv=2`
  and API access, missing/invalid/stale tokens rejected with 401, token
  context boundaries (`CONSOLE`/`DASHBOARD`/`ADMINCONSOLE`), dashboard
  metadata narrowing, and authenticated admin pages. The generic
  `npm run test:e2e` defaults to host-published ports and documents the
  Docker gateway/`X-Forwarded-For` caveat.
* **Final package upgrade on the existing test device:** rebuilt final
  packages (`20261218082506`) were installed with
  `apt-get install --reinstall` on `eblocker-test-device`. The postinst
  reused the existing per-install secrets (SHA-256 of
  `keystore-secrets.properties`, the JKS files, `eblocker.cert` and
  `jwt-signing.key` unchanged), all four services stayed active, license
  state (`FAMLFT`, `setupRequired=false`), `Test Device` and token epoch `2`
  were preserved, the installed server jar contains no static keystore
  password keys, the installed settings bundle contains
  `fallbackRegistration`, and the Playwright suite passed **21/21** again.

## 8. KVM verification VM

The Docker test device and simulator checks above remain useful for fast,
repeatable packaging/UI checks. For verification points that need real
ecosystem components and real boot cycles (Squid, CoreDNS, network tools,
router UPnP, browser/iframe/first-run flows, backup/restore, factory reset,
password reset across reboot, PBKDF2 latency on throttled vCPUs), a persistent
KVM Debian Bookworm VM plus disposable clones/labs were used. The finished
results, fixes, residual findings and the final package state of the main VM
are in [VM_VERIFICATION.md](VM_VERIFICATION.md) §6, with detailed records in
[VM_LIFECYCLE_VERIFICATION.md](VM_LIFECYCLE_VERIFICATION.md),
[VM_LIFECYCLE_FIXES.md](VM_LIFECYCLE_FIXES.md),
[VM_UPNP_VERIFICATION.md](VM_UPNP_VERIFICATION.md),
[VM_UPNP_FIXES.md](VM_UPNP_FIXES.md),
[VM_BROWSER_VERIFICATION.md](VM_BROWSER_VERIFICATION.md),
[VM_BROWSER_FIXES.md](VM_BROWSER_FIXES.md),
[VM_UI_F6_FIXES.md](VM_UI_F6_FIXES.md),
[VM_BACKUP_SECURITY_FIXES.md](VM_BACKUP_SECURITY_FIXES.md),
[LOCAL_LICENSE.md](LOCAL_LICENSE.md) and [APT_SERVER.md](APT_SERVER.md).
Final package on main VM/clone: `4.1.2.20261218170058` (local license,
backup v7/F4, signed local APT repository).
