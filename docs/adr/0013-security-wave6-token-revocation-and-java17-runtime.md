# ADR-0013: Security wave 6, Java 17 runtime compatibility, and on-device fixes

* **Status:** Accepted — implemented in modernization branch
* **Date:** 2026-12-18
* **Related:** ADR-0008, ADR-0010, ADR-0012; `TokenRevocationService`, `AppContext`, `SecurityProcessor`, `JsonWebTokenHandler`, `SecurityService`, `OpenVpnControllerImpl`, `OpenVpnServerControllerImpl`, `UserControllerImpl`, `TorController`, `eblocker-parent/pom.xml`, Debian control files; `docs/ON_DEVICE_VERIFICATION.md`

## Context

After wave 4, dashboard tokens still exposed some global metadata, legacy
tokens remained valid until expiry even after admin credential changes, and
`AppContext.CONSOLE` accepted any route because it had no pattern list.
On-device verification of the packaged `.deb`s on Debian Bookworm also
exposed integration defects that unit tests could not catch: Java 21
bytecode on Bookworm's OpenJDK 17 runtime, a missing `unzip` package
dependency for the postinst truststore migration, and quoted Tor control
cookie authentication rejected by real Tor.

## Decision

1. **Persistent server-side token revocation:**
   - `TokenRevocationService` lazily loads a global revocation epoch from
     Redis key `token_revocation_epoch` via `DataSource`/`JedisDataSource`.
   - User-session JWTs carry claim `tv` (current epoch at issue); legacy
     tokens without `tv` are treated as epoch 0.
   - `JsonWebTokenHandler.verifyToken`, `SecurityProcessor` and
     `SecurityService.renewToken` reject tokens whose `tv` does not match the
     current epoch with `UnauthorizedException("error.token.invalid")`;
     renewal cannot bypass revocation.
   - `SecurityService.setPassword`, `removePassword`, successful
     `executeReset` (not initiate/cancel) and `GeneralSettingsBackupProvider`
     restore of a console password hash call `revokeAll()`. Password
     rehash-on-login does not revoke because credentials did not change.
   - `AppContext.SYSTEM` and `AppContext.SQUID_ERROR` tokens are exempt and
     receive `tv=0`, preserving diagnostics and Squid blocker/error pages.
   - If Redis persistence fails, the in-memory epoch still rejects old tokens
     immediately until process restart (error logged).
2. **Restricted `CONSOLE` app context:** `AppContext.CONSOLE` now allows only
   `adminconsole.*`, `admindashboard.*` and `dashboard.*` route names instead
   of default-allow. `SYSTEM` remains the only empty-pattern default-allow
   context.
3. **Dashboard metadata narrowing (accepted remaining global metadata is
   documented in `SECURITY_AUDIT.md`):**
   - `/api/dashboard/users` hides `birthday` for `DASHBOARD` tokens.
   - `OpenVpnService`/`OpenVpnControllerImpl` sanitize profile copies for
     non-admin contexts (username/password replaced by password mask,
     description and keep-alive target cleared).
   - `OpenVpnServerControllerImpl` hides `mappedPort`,
     `externalAddressType` and `portForwardingMode` for `DASHBOARD` status.
   - `OpenVpnControllerImpl` filters per-profile VPN devices to the
     requesting device's operating user and clears VPN error log lines for
     dashboard tokens.
4. **Bookworm runtime compatibility:** keep the build/test toolchain on JDK 21
   (`java.version=21`) but compile bytecode with `--release 17`
   (`java.release=17`). `eblocker-icapserver` and
   `eblocker-certificate-validator` depend on `default-jre-headless` instead
   of `default-jdk-headless`; `eblocker-icapserver` adds `unzip` for the
   postinst `migrate-keystore-secrets` truststore extraction.
5. **Tor cookie authentication fix:** `TorController` sends unquoted
   `AUTHENTICATE <hex>` to the Tor control port (quoted hex caused Tor 515
   `Wrong length on authentication cookie`); `TorControllerTest` updated.
6. **UI dependency audit:** pin the dev/test transitive chain via npm
   `overrides` (`editorconfig 4.0.3`, `glob 15.0.8`, `minimatch 11.0.18`) to
   reach 0 `npm audit` findings while keeping 432 Vitest tests green.

## Consequences

* Credential changes invalidate previously issued user-session tokens across
  restarts and worker instances sharing the same Redis epoch; `SYSTEM` and
  `SQUID_ERROR` tokens keep working by design. Redis persistence of
  `token_revocation_epoch` is required for revocation to survive restart if
  Redis itself is restarted without RDB/AOF persistence.
* Dashboard UI continues to work because only metadata not used by its cards
  is hidden/sanitized; remaining global read-only data is an accepted risk
  until a per-device/per-user data model exists.
* Packages run on Debian Bookworm's OpenJDK 17 runtime while preserving the
  JDK 21 build toolchain; JKS migration works on a minimal package install.
* Tor control works against real Tor cookie authentication on packaged
  devices.
* `npm audit` reports 0 vulnerabilities; the overrides must be reviewed when
  upstream `@vue/test-utils`/js-beautify dependencies update.

## Verification / open items

* Backend: 2241 tests, 0 failures, 6 skipped; certificate-validator: 70 tests,
  0 failures; UI: typecheck clean, 432 Vitest tests, `npm audit` 0.
* `clean package -DskipTests` produced all four `.deb`s with class major
  version 61; `generate-config-reference.py --check` passed (421 keys at the
  time; 417 after ADR-0014 removed static keystore password entries).
* Bookworm systemd test device: fresh install and same-version reinstall,
  services active on OpenJDK 17.0.21.1, SPA assets/headers/HSTS, CA/HTTPS
  enablement, JWT key/epoch persistence, password enable/disable revocation
  (401 for old tokens), dashboard narrowing, ARP-created test device
  (`Test Device`), keystore permissions, MapDB stats, established Tor control
  connection. Details in `docs/ON_DEVICE_VERIFICATION.md`.
* Open: GitHub Actions runs, real Squid/CoreDNS/network-tools/router UPnP,
  backup restore/factory reset with password-hash revocation, password reset
  across real reboot, PBKDF2 latency on slow hardware, real-browser E2E and
  old PAT revocation/history decision.
