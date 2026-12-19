# ADR-0017: Backup format v7 (random-salt KDF, AES-256-GCM) and F4 restore semantics

* **Status:** Accepted and implemented on `modernization/phase-1`; verified
  live on a fresh KVM clone with final package `4.1.2.20261218170058`
* **Date:** 2026-12-18
* **Related:** ADR-0015, ADR-0008, `ConfigurationBackupService`,
  `BackupCryptoService`, `GeneralSettingsBackupProvider`,
  `docs/VM_BACKUP_SECURITY_FIXES.md`

## Context

ADR-0015 introduced backup format v6: the archive manifest and entries were
authenticated with HMAC-SHA256 under a PBKDF2-HMAC-SHA256 password-derived
key (120,000 iterations, random 32-byte salt). However, the encrypted
provider payloads (`httpsKeys.json`, OpenVPN keys, registration keystore
password, console-password hash, etc.) still used the legacy
`CryptoService` scheme with its static salt and legacy KDF (SEC-30), and the
same derived key was used for authentication and encryption without domain
separation.

Separately, restoring a backup exported without an admin password kept a
currently configured admin password and did not advance the token revocation
epoch (F4/SEC-24). That meant restoring a passwordless backup while a
password was set left old credentials/tokens valid, which is inconsistent
with the backup's intent.

## Decision

1. **Format v7 is the export format.** `CURRENT_VERSION = 7`.
   `BackupCryptoService` implements authenticated encryption with
   AES-256-GCM per value: a fresh random 12-byte IV per value, 128-bit GCM
   tag appended to ciphertext, 32-byte key.
2. **Random-salt KDF with domain separation.** Export generates a random
   32-byte salt and derives a master key with
   PBKDF2WithHmacSHA256 (120,000 iterations), then separates keys via
   HMAC-SHA256 labels `eBlocker-Backup-v7-Auth-Key` and
   `eBlocker-Backup-v7-Encryption-Key`. Manifest attributes:
   `Backup-Auth-Algorithm=HmacSHA256`, `Backup-Auth-KDF=PBKDF2WithHmacSHA256`,
   `Backup-Auth-Iterations=120000`, `Backup-Auth-Salt`,
   `Backup-Auth-MAC`, `Backup-Auth-Key-Check`, plus
   `Backup-Encryption-Algorithm=AES-256-GCM`,
   `Backup-Encryption-KDF=PBKDF2WithHmacSHA256`,
   `Backup-Encryption-Iterations=120000`, `Backup-Encryption-Salt` (same salt
   and iteration count as auth metadata). The HMAC covers canonical manifest
   attributes including the encryption metadata and all archive entries in
   order. Strict metadata validation rejects unexpected/partial attributes,
   iteration ranges, mismatched salt/iterations, bad MAC or key-check before
   any provider runs.
3. **Version compatibility.** v6 archives remain fully readable:
   verification still derives the v6 auth key with the v6 scheme and
   decrypts provider payloads with the legacy `CryptoService`; HMAC/key-check
   are validated as before. Legacy v1–v5 archives stay rejected unless
   `allowUnsigned=true` and remain unauthenticated by that explicit opt-in.
   Version 7 verification accepts only the v7 manifest attributes and
   AES-GCM payloads; downgrade/tamper attempts fail with HTTP 400
   `integrity_failed`; wrong/missing password yields `invalid_password`/
   `password_required`.
4. **`includeKeys=false`.** Still verifies the MAC with the mandatory backup
   password, then passes `null` `CryptoService` to providers so non-key
   settings restore with `NO_PASSWORD_*` warnings while keys/CA/JKS files
   remain byte-identical.
5. **F4/SEC-24 fix.** `GeneralSettingsBackupProvider.restoreBackup()` now:
   * if the backup contains a console password hash, restores it;
   * if the backup contains no console password hash (passwordless backup),
     deletes the current console password hash (`DataSource.deletePasswordHash()`)
     instead of keeping it;
   * calls `tokenRevocationService.revokeAll()` after either branch, so the
     token epoch always advances on restore and pre-restore tokens are
     invalid.
6. **UI/contract.** The backup UI continues to use the v6/v7 signed DTO
   (`signed=true`, `passwordRequired=true`), requires the backup password for
   signed imports even when `includeKeys=false`, and maps errors
   (`password_required`, `invalid_password`, `integrity_failed`,
   `unsigned_backup`). Export via API/UI now produces v7; v6 fixtures remain
   covered by unit tests.

## Alternatives considered

* **Keep v6 and only strengthen archive authentication:** rejected — leaves
  provider payloads encrypted with legacy static-salt `CryptoService`
  (SEC-30) and fails the random-salt AEAD requirement.
* **Reuse one key for HMAC and AES-GCM:** rejected — domain separation via
  distinct HMAC labels avoids cross-protocol key reuse.
* **Use AES-CBC/HMAC or ChaCha20-Poly1305:** AES-256-GCM is available in the
  JDK 17/21 runtime, standard, authenticated and already well supported by
  the codebase/tests.
* **Make F4 configurable or keep old behavior:** rejected — restoring a
  passwordless backup should not silently preserve a password/tokens that
  the backup does not contain; unconditional token revocation on restore
  closes stale-session paths.
* **Drop v6/legacy read support:** rejected — existing backups must remain
  restorable for migration; v6/legacy paths stay covered by tests.

## Consequences

* New exports are v7 (encrypted values use random IVs and AES-GCM tags;
  backups of the same config differ each time), while v6 files continue to
  verify/import. Legacy unsigned backups still require explicit
  `allowUnsigned=true`.
* Wrong password vs tampered archive remains distinguishable via key-check;
  tampered manifest/entry is rejected before any provider runs, leaving
  device state unchanged.
* F4: restoring a passwordless backup removes the current admin password and
  invalidates all existing tokens by advancing the token epoch; client must
  reload/re-authenticate (token endpoint reports `passwordRequired=false`).
* Contract remains API-compatible; `ConfigBackupReference` response still
  reports `signed`/`passwordRequired`; DTO defaults unchanged.
* Test/verification: backend 2314 tests, certificate-validator 73, UI 462 in
  35 files, audit 0; final clean build `4.1.2.20261218170058`. Fresh KVM clone
  live verification: 63/63 API checks for v7/F4 (manifest/auth/encryption
  fields, tamper `integrity_failed`, wrong/missing password, `includeKeys=false`
  key-hash invariance, valid restore, F4 enable password -> epoch 4 -> import
  -> epoch 5, password cleared, old token 401, fresh token tv=5, device
  restored) and 15/15 Playwright v7 backup-dialog checks. Evidence:
  `/var/lib/eblocker-vm/evidence/final-all/clone/11-api-v7-f4.log`,
  `clone/ui-backup/01-ui-backup-flow.json`.
