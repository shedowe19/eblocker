# ADR-0015: Password-based HMAC authentication for configuration backups (v6)

* **Status:** Accepted and implemented in the modernization branch
  (`modernization/phase-1`), verified on a fresh KVM clone and the persistent
  main VM with package `4.1.2.20261218161713`. **Extended by
  [ADR-0017](0017-backup-v7-aead-and-f4.md):** new exports are format v7
  (random-salt KDF with domain separation, AES-256-GCM provider payloads) and
  F4/SEC-24 is fixed; v6 archives remain readable with the v6 scheme
  described here.
* **Date:** 2026-12-18
* **Related:** ADR-0008, ADR-0017, `ConfigurationBackupService`,
  `ConfigurationBackupControllerImpl`, `RestoreFromBackupControllerImpl`,
  `ConfigBackupReference`, `RestoreBackupCredentials`,
  `docs/VM_BACKUP_SECURITY_FIXES.md`, `docs/VM_LIFECYCLE_VERIFICATION.md`

## Context

The lifecycle verification found that configuration backups (`.eblcfg`, format
version 5) were only partially encrypted: sensitive fields were encrypted via
`CryptoService`, but the archive itself had a plain JAR manifest and plaintext
entries (`users.json`, `general.json`, `blockers.json`, `dns.json`, etc.).
Editing a plaintext device name produced a backup that still verified and
imported with HTTP 200 (F3). The same verification found that backup API
client errors surfaced as generic HTTP 500s, empty passwords were accepted and
the `passwordRequired` request flag was ignored (F5), and that password
reset/enable/disable endpoints returned HTTP 500 when the request IP had no
known device/session after a restore cleared device IPs (F6).

Requirements: authenticate the entire archive with a portable,
password-based mechanism that works offline on the appliance and across
appliances, requires a password for export and v6 verify/import even when key
restoration is skipped, rejects tampered or downgraded archives before any
provider runs, preserves explicit compatibility for legacy v1–v5 backups, and
maps client errors to 400 while keeping real I/O failures as 500.

## Decision

1. **Backup format v6:** `CURRENT_VERSION=6`. Export requires a non-empty
   password and `passwordRequired=true`; the manifest carries
   `Backup-Auth-Algorithm=HmacSHA256`, `Backup-Auth-KDF=PBKDF2WithHmacSHA256`,
   `Backup-Auth-Iterations=120000`, a random 32-byte `Backup-Auth-Salt`,
   `Backup-Auth-MAC` (HMAC-SHA256 over canonical manifest attributes and all
   archive entries in order with length prefixes) and
   `Backup-Auth-Key-Check` (a provider `CryptoService` encryption of a fixed
   marker used to distinguish wrong password from tampering). Export/upload
   responses include `signed`/`passwordRequired`.
2. **Verify before providers:** `verifyConfiguration`/`importConfiguration`
   buffer the archive, validate the v6 manifest/auth metadata, derive the
   PBKDF2-HMAC-SHA256 key with bounded iterations, verify the MAC with
   constant-time comparison and check the key check before any provider
   `verifyConfiguration`/`importConfiguration` call. Wrong password ->
   `invalid_password`; tampered content/manifest or legacy with auth
   attributes -> `integrity_failed`.
3. **Password mandatory for v6; `includeKeys` optional:** a v6 password is
   always required. `includeKeys=false` still verifies the MAC but passes
   `null` `CryptoService` to providers (no key/secret restoration, normal
   `NO_PASSWORD_*` warnings); `includeKeys` defaults to true.
4. **Legacy opt-in:** v1–v5 archives without `Backup-Auth-*` attributes are
   rejected by default (`unsigned_backup`); `allowUnsigned=true` logs a WARN and
   applies the old semantics. Legacy archives containing auth attributes are
   rejected as `integrity_failed` (downgrade protection). `ConfigBackupReference`
   defaults `allowUnsigned=false`, `includeKeys=true`; `RestoreBackupCredentials`
   has the same defaults.
5. **Error mapping:** `ConfigurationBackupControllerImpl` and
   `RestoreFromBackupControllerImpl` return HTTP 400 for all known client/file
   errors (`password_required`, `invalid_password`, `integrity_failed`,
   `unsigned_backup`, `corrupted`, `unsupported_version`, export validation);
   real I/O failures remain 500. UI export dialogs always require a password,
   v6 import requires the password regardless of `includeKeys`, and legacy
   uploads require a warning + explicit confirmation before `allowUnsigned` is
   sent.
6. **F6 request IP:** `AuthenticationControllerImpl` uses
   `ControllerUtils.getRequestIPAddress(request)` instead of
   `getSession(request).getIp()` for enable/disable/executeReset;
   `SecurityService` is null-safe for rate limiting and event details.
7. **F4 unchanged:** restoring a backup exported without an admin password
   keeps the current password and does not advance the token epoch (existing
   `cannotRestoreConsolePasswordWithoutBackupPassword` semantics).

## Alternatives considered

* **Encrypt all manifest/entries with a portable secret in the archive or a
  shipped static key:** rejected — a key stored beside the data provides no
  authenticity, and another shipped static secret would repeat the SEC-06
  problem.
* **Device-specific key (systemkey/keystore secrets) for backup MAC:**
  rejected for portability — backups must be restorable on a replacement
  appliance after reflashing, where the old `systemkey`/per-device secrets are
  not available.
* **Signature only for key fields/plaintext checksum:** rejected — does not
  protect plaintext settings from tampering.
* **Always reject legacy backups:** rejected — existing installations need a
  migration path; explicit `allowUnsigned=true` with a logged warning and UI
  confirmation contains the risk while making it visible.
* **Keep allowing `includeKeys=false` without a password:** rejected — the
  archive MAC must still be verified; the password is required even when key
  restoration is skipped.
* **Server-side HMAC key stored on device:** rejected for portability; a
  password-derived key also binds backup confidentiality/encryption to the
  user-supplied backup password.

## Consequences

* Tampering with plaintext entries or manifest attributes is detected before
  providers run; downgrade without auth metadata requires explicit
  `allowUnsigned=true`.
* Backups created by older versions still verify/import only with explicit
  legacy opt-in (and the UI warns); backups created by v6 are not readable by
  older eBlocker versions (expected format bump).
* Backward-compatible with existing provider encryption: at the v6 stage
  provider payloads used the legacy `CryptoService` KDF/static salt. That
  follow-up (SEC-30) is implemented in ADR-0017 (v7 AES-256-GCM/random-salt
  KDF with domain separation); v6 read support is preserved.
* The password is still unrecoverable if lost; UI warning remains.
* F4 behavior was intentionally unchanged in the v6 stage; it is fixed by
  ADR-0017 (passwordless restore clears the console password and revokes all
  tokens). F3/F5/F6 remain fixed and covered by unit and live clone tests.

## Verification / open items

* At the v6 stage: backend 2283 tests / certificate-validator 73 tests, UI 454
  tests in 35 files, `npm audit` 0; package `4.1.2.20261218161713` installed
  on the persistent main VM (state/hashes preserved, E2E 21/21, license check
  ok). Live KVM clone: 65/65 API checks and 37/37 Playwright UI checks.
  Evidence: `/var/lib/eblocker-vm/evidence/backup-security/` and
  `/var/lib/eblocker-vm/evidence/final-open-points/`.
* **Final integration (ADR-0017):** backend 2314 tests, certificate-validator
  73, UI 462 in 35 files, final package `4.1.2.20261218170058`; 63/63 API
  checks for v7/F4 and 15/15 Playwright v7 backup-dialog checks on a fresh
  clone (`/var/lib/eblocker-vm/evidence/final-all/clone/`). Legacy unsigned
  backups still require explicit `allowUnsigned=true` by design; remaining
  points are external CI/PAT/real-hardware items plus Mobile/DynDNS/Doctor
  cloud features in `VM_VERIFICATION.md` §6.2.
