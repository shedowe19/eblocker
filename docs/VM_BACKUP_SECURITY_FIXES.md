# Authenticated Backups (v6/v7), F4, Backup API Errors and Session-IP Fixes

Date: 2026-12-18. Status: F3 (unsigned configuration backup), F5 (backup
API error/status handling) and F6 (HTTP 500 for unknown client device IP)
are fixed and verified on a fresh KVM clone and against the persistent main
VM. **Final integration update:** F4/SEC-24 and SEC-30 (provider payload
KDF/AEAD) are now fixed too: exports use **format v7** (random-salt PBKDF2
with domain-separated auth/encryption keys, AES-256-GCM per value, manifest
encryption metadata bound into the HMAC) and passwordless-backup restore
clears the console password and revokes all tokens. v6 archives remain
readable; legacy v1–v5 still require explicit `allowUnsigned=true`. Design
records: [adr/0015-authenticated-configuration-backups.md](adr/0015-authenticated-configuration-backups.md)
(v6) and [adr/0017-backup-v7-aead-and-f4.md](adr/0017-backup-v7-aead-and-f4.md)
(v7/F4). Sections 1–5 preserve the v6-stage verification; §6 records the
final v7/F4 verification and remaining points.

> **Final integration (package `4.1.2.20261218170058`, evidence
> `/var/lib/eblocker-vm/evidence/final-all/clone/`):**
> * **v7:** export manifest shows `eBlocker-Backup-Version: 7`,
>   `Backup-Auth-*` (HmacSHA256, PBKDF2WithHmacSHA256, 120000, 32-byte salt,
>   32-byte MAC, key-check) and `Backup-Encryption-*`
>   (`AES-256-GCM`, `PBKDF2WithHmacSHA256`, 120000, same 32-byte salt);
>   archive/backup password plaintext absent; wrong/missing password -> 400
>   `invalid_password`/`password_required`; tampered entry or manifest ->
>   400 `integrity_failed` with no state change; `includeKeys=false` verify
>   and import succeed with `NO_PASSWORD_*` warnings and byte-identical
>   CA/JKS hashes; valid key restore and UI v7 export/verify/import/tamper
>   checks pass (63/63 API checks, 15/15 Playwright backup-dialog checks).
> * **F4 (fixed):** backup exported with backup password while admin
>   password was disabled; after enabling admin password (epoch 3→4), login
>   token `tv=4` used to import -> 200, password hash removed
>   (`passwordRequired=false`), epoch progressed 4→5, pre-import token
>   returned 401, fresh token `tv=5`, device marker restored, local license
>   remained active. See `adr/0017-backup-v7-aead-and-f4.md`.

## 1. Findings fixed

* **F3 — configuration backups were unsigned:** `ConfigurationBackupService`
  exported a plain JAR whose manifest carried only version/schema metadata;
  plaintext entries (`users.json`, `general.json`, etc.) could be edited and
  verified/imported with HTTP 200. Backup format **v6** now authenticates the
  complete archive with a password-derived HMAC-SHA256.
* **F5 — backup API error/status handling:** export without a password,
  garbage/empty/truncated uploads, unsupported versions, bad passwords, failed
  integrity checks and unsigned legacy backups previously produced generic
  HTTP 500s or were accepted. All client/file errors now map to HTTP 400 with
  specific error codes; real I/O errors remain HTTP 500. The `passwordRequired`
  request flag is enforced and empty/blank passwords are rejected.
* **F6 — HTTP 500 for unknown client device IP:** `AuthenticationControllerImpl`
  called `getSession(request).getIp()` for `enable`/`disable`/`executeReset`;
  `SessionStore.getSession()` throws `EblockerException` for an IP that is not
  a known device/session (for example after a restore cleared device IPs).
  These endpoints now use `ControllerUtils.getRequestIPAddress(request)`, and
  `SecurityService` handles a null/unknown IP safely (rate-limit fallback
  `0.0.0.0`, event details `ipAddress: unknown` when null).

## 2. Authenticated backup format v6

Implementation: `eblocker-icapserver/src/main/java/org/eblocker/server/http/service/ConfigurationBackupService.java`,
`BackupAttributes.java`, `ConfigBackupReference.java`, `RestoreBackupCredentials.java`,
`ConfigurationBackupControllerImpl.java`, `RestoreFromBackupControllerImpl.java`,
`AuthenticationControllerImpl.java`, `SecurityService.java`, and new
exceptions `IntegrityCheckFailedException`, `PasswordRequiredException`,
`UnsignedBackupRejectedException`.

### 2.1 Export

* `CURRENT_VERSION = 6` (`eBlocker-Backup-Version: 6`), schema version from
  Redis, `Password-Required: true`.
* Export requires a non-empty, non-blank password and
  `passwordRequired=true`; the controller returns HTTP 400
  `adminconsole.config_backup.error.password_required` otherwise.
* A random 32-byte salt is generated per export (`SecureRandom`). The
  authentication key is derived with
  `PBKDF2WithHmacSHA256(password, salt, 120000, 256 bits)`.
* The intermediate archive (all provider entries) is read back in archive
  order and the MAC is computed with `HmacSHA256` over:
  * a canonical manifest block: `eBlocker-Backup-Version`, `Schema-Version`,
    `Password-Required`, `Backup-Auth-Algorithm`, `Backup-Auth-KDF`,
    `Backup-Auth-Iterations`, `Backup-Auth-Salt` (canonical order, newline
    separated);
  * every archive entry in order: 4-byte big-endian UTF-8 name length, name,
    4-byte big-endian content length, content.
* Manifest attributes written:
  `Backup-Auth-Algorithm=HmacSHA256`,
  `Backup-Auth-KDF=PBKDF2WithHmacSHA256`,
  `Backup-Auth-Iterations=120000`, `Backup-Auth-Salt=<base64 32 bytes>`,
  `Backup-Auth-MAC=<base64 32 bytes>`, and
  `Backup-Auth-Key-Check=<base64 iv>:<base64 ciphertext>` (provider
  `CryptoService` encryption of `eBlocker-Backup-Auth-Key-Check-v1`, used to
  distinguish a wrong password from tampering). No plaintext password is stored
  in the manifest or archive.
* Export/upload responses include `passwordRequired=true, signed=true` (v6).

### 2.2 Verification and import

* The complete archive is buffered and its manifest/entries are read once;
  for v6 the password is mandatory even when `includeKeys=false`.
* The manifest is validated strictly: required auth attributes, allowed
  algorithm/KDF, iteration bounds `120000..10000000`, salt minimum 16 bytes
  (exported: 32), MAC length 32 bytes; `Password-Required` must be true.
* MAC is verified over the canonical manifest and all entries **before any
  provider `verifyConfiguration`/`importConfiguration` is invoked**. A wrong
  password yields `DecryptionFailedException` -> 400 `invalid_password`;
  tampered entries or manifest attributes yield
  `IntegrityCheckFailedException` -> 400 `integrity_failed`. `MessageDigest.isEqual`
  is used for the MAC comparison.
* `includeKeys` defaults to `true` (also for legacy requests). With
  `includeKeys=false`, the MAC is still verified with the required password,
  and providers receive a `null` `CryptoService`: non-key settings are
  verified/restored, key material (HTTPS CA/server JKS, OpenVPN keys, license
  credentials) is left unchanged and the normal `NO_PASSWORD_*` warnings are
  returned.
* Legacy v1–v5 archives:
  * Without `Backup-Auth-*` attributes and `allowUnsigned` unset/false ->
    `UnsignedBackupRejectedException` -> 400 `unsigned_backup`.
  * With `allowUnsigned=true` -> a WARN is logged and old verification/import
    semantics apply (password only needed when `includeKeys=true`/required by
    the manifest); `includeKeys=false` passes `null` crypto providers.
  * A legacy archive that contains any `Backup-Auth-*` attribute (for example
    a downgraded v6 manifest) is rejected with `integrity_failed`.
  * Upload/`inspectBackup` reports legacy archives as `signed=false` with
    `passwordRequired` from the manifest; v6 uploads report `signed=true`.
* The MAC covers the version in the canonical manifest, so changing v6 to an
  older version while retaining auth attributes fails the integrity check;
  removing auth attributes requires `allowUnsigned=true` (explicit operator
  confirmation in the UI) and is logged.

### 2.3 Error mapping and request flags

`ConfigurationBackupControllerImpl` / `RestoreFromBackupControllerImpl` map
client/file errors to HTTP 400 `BadRequestException` with these keys:

| Condition | HTTP | Error key |
| --- | --- | --- |
| export missing/blank password or `passwordRequired=false` | 400 | `adminconsole.config_backup.error.password_required` |
| v6 verify/import with missing/blank password | 400 | `adminconsole.config_backup.error.password_required` |
| wrong backup password | 400 | `adminconsole.config_backup.error.invalid_password` |
| tampered entries/manifest, legacy with auth attributes | 400 | `adminconsole.config_backup.error.integrity_failed` |
| unsigned legacy archive without `allowUnsigned=true` | 400 | `adminconsole.config_backup.error.unsigned_backup` |
| garbage/empty/truncated archive | 400 | `adminconsole.config_backup.error.corrupted` |
| manifest version outside 1..6 | 400 | `adminconsole.config_backup.error.unsupported_version` |
| real disk/stream I/O failure | 500 | `export_failure`/`upload_failure`/`verification_failure`/`import_failure` |

`ConfigBackupReference` (request/response DTO) defaults: `allowUnsigned=false`,
`includeKeys=true`, `signed=false` (response only). `RestoreBackupCredentials`
defaults `includeKeys=true`, `allowUnsigned=false`. Upload response is
`{fileReference, passwordRequired, signed}`.

### 2.4 UI alignment

`eblocker-ui` (`ConfigBackupExportDialog`, `ConfigBackupExportToDriveDialog`,
`ConfigBackupImportDialog`, `RestoreFromBackupView`, `settings/services/system.ts`,
EN/DE locales) was updated in parallel:
export always requires a non-empty password and sends `passwordRequired=true`;
signed v6 verify/import always shows/requires the password even when
`includeKeys=false`; `includeKeys` defaults to true and is sent; legacy
uploads show a prominent warning and explicit confirmation checkbox before
`allowUnsigned=true` is sent (Verify disabled until confirmed); restore-from-USB
detects legacy error-driven because the endpoint exposes only a boolean.
New localized messages cover `PASSWORD_REQUIRED`, `UNSIGNED_BACKUP`,
`INTEGRITY_FAILED` and `INVALID_PASSWORD` in EN/DE.

## 3. Tests and final build (v6-stage integration)

* Backend + certificate-validator:
  `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -B -ntp -pl eblocker-icapserver,eblocker-certificate-validator -am -DargLine='-Duser.language=en -Duser.country=US' test`
  -> **Backend 2283 tests, 0 failures, 0 errors, 6 skipped**;
  **certificate-validator 73 tests, 0 failures**.
* UI:
  `npm ci --no-audit --no-fund`, `npm run typecheck:vue`, `npm run test:vue`,
  `npm run build:vue`, `npm audit` -> **35 files, 454 tests passed**,
  typecheck/build ok, **0 vulnerabilities**.
* Final clean build:
  `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -B -ntp -DskipTests clean package`
  -> BUILD SUCCESS, timestamp **`4.1.2.20261218161713`**, Java 17 class major
  `61` for icapserver and certvalidator. Package hashes (also in
  `/var/lib/eblocker-vm/debs/SHA256SUMS`):
  * `eblocker-baseconfig_4.1.2.20261218161713_all.deb`:
    `d1d4285a878971351e7cfa17e95325e46087f7224b7780329beaf15f21c9f1a3`
  * `eblocker-certificate-validator_4.1.2.20261218161713_all.deb`:
    `8f0b0d3cd87e2b65f11133d334ccd29973860e9431af44f6c4ef4456a17a6fd6`
  * `eblocker-icapserver_4.1.2.20261218161713_all.deb`:
    `a5ff4cb55db96f79e0a58c3ef8cb1533a9b62861b8b16bb5b8b02e7a4a1fb92d`
  * `eblocker-ui_4.1.2.20261218161713_all.deb`:
    `6cdbb96001caeb4b18d477c2ab0f0abcfa1239d49528038088bbd7e797479f54`
* Checks: `tools/generate-config-reference.py --check` (417 keys),
  `git diff --check`, shell syntax/shellcheck and `node --check` clean.

## 4. Main VM update and verification (v6-stage integration)

The persistent main VM `eblocker-vm` was upgraded without stopping or
re-provisioning it (`apt-get install --reinstall` from `/tmp/final-debs`,
postinst ran, exit 0). Evidence:
`/var/lib/eblocker-vm/evidence/final-open-points/`.

* Installed jar:
  `/opt/eblocker-icap/lib/eblocker-icapserver_4.1.2.20261218161713_all.jar`
  (SHA-256 `4fcd36ae666f81db01f2b6ba57001747e4b9f31b80daa4d817d1c41ce9bb39ed`).
* All 10 units active, 0 failed; HTTP/HTTPS `/settings/` and `/setup/` 200.
* State preserved: `setupRequired=false`, `OK_UNREGISTERED`/`FAMLFT`,
  `passwordRequired=false`, token epoch 2, `VM Test Device`
  (`device:a1b2c3d4e5f7`, `10.0.2.50`, `sslEnabled=true`), SSL/CA active;
  keystore-secrets/JKS/CA/JWT/systemkey/license hashes unchanged
  (`04d6de7c…`, `e57f8204…`, `998893fb…`, `54f6ab79…`, `a29422da…`,
  `35b08fca…`, `61414410…`, `d70ffc4f…`).
* UI assets updated (20 files, combined SHA-256
  `283ce93e4498bb2c105b79bd25397fafb7458043b4e6143b11341401b3d141a6`)
  containing the backup-dialog/error and UI-F6 fixes.
* Playwright E2E against the updated main VM through the SSH tunnel:
  **21/21 passed** (`evidence/final-open-points/05-e2e.log`); focused
  Playwright `/setup/` + `/settings/#!/home/license` fallback-license check
  passed with no errors (`06-ui-license-check.json`, `ok: true`).

## 5. Live verification on a fresh KVM clone (v6-stage)

A fresh overlay clone of the frozen baseline VM (SSH 22426, HTTP 23410,
HTTPS 23854, MAC `52:54:00:eb:20:06`) was started with the final packages
installed; destructive backup/restore/reset tests ran only there. The clone
was stopped and its overlay/lab directory removed afterwards. Evidence:
`/var/lib/eblocker-vm/evidence/backup-security/` (`02-api-f3-f5-f6.log`,
`03-ui-backup-artifacts.txt`, `04-ui-backup-flow.json`, `ui/*.png`,
`scripts/`).

### 5.1 API checks (`02-api-f3-f5-f6.log`, 65/65 passed)

* Manifest of a valid export: version `6`, schema `48`,
  `Password-Required=true`, `HmacSHA256`, `PBKDF2WithHmacSHA256`,
  iterations `120000`, salt 32 bytes, MAC 32 bytes, key check present; no
  plaintext password in manifest/archive; response
  `{passwordRequired:true, signed:true}`.
* Export rejected with 400 `password_required` for missing, empty, blank
  password and `passwordRequired=false`; valid export HTTP 200.
* Upload: valid v6 -> 200 `{passwordRequired:true, signed:true}`; legacy v5 ->
  200 `signed=false`; garbage, empty, truncated -> 400 `corrupted`;
  unsupported version 99 -> 400 `unsupported_version`; valid v5 with retained
  auth attributes -> verify/import 400 `integrity_failed`.
* Tamper: changed `users.json` -> verify/import 400 `integrity_failed`, device
  state unchanged; changed `Schema-Version` -> 400 `integrity_failed`;
  downgraded v5 without auth attributes -> 400 `unsigned_backup`; wrong
  password -> 400 `invalid_password`; missing/empty password -> 400
  `password_required`.
* Legacy unsigned: rejected 400 `unsigned_backup` without `allowUnsigned`;
  with `allowUnsigned=true` + password verify and import -> 200.
* `includeKeys=false`: verify 200 with
  `NO_PASSWORD_HTTPS_CA_NOT_IMPORTED`/OpenVPN/registration warnings; import
  200 restored the device marker while `eblocker.cert/key`, `eblocker.jks`,
  `icapserver.jks`, `parentControlRedirect.jks` and
  `registration-truststore.jks` hashes were byte-identical before/after.
* Valid v6 verify/import with `includeKeys=true` and password -> 200; device
  marker restored from `Restore Marker Keys` to `VM Test Device`; restore
  cleared device IPs (`ipAddresses: []`), confirming the expected restore
  semantics.
* F6: with device IPs cleared, `POST executeReset` with `X-Forwarded-For:
  10.0.2.50` returned **401 `error.password.reset.reboot.required`** (no 500);
  `enable` and `disable` with unknown IP `10.0.2.99` returned **200** (and
  login/token worked; password disabled again at the end; clone epoch 4).
* Artifact SHA-256 hashes are recorded in the log (valid v6
  `b36b1ada…`, legacy v5 `8dd1d447…`, tamper entry `03543cd8…`, manifest
  schema tamper `713ca330…`, v5-with-auth `a51ca632…`, unsupported version
  `17c7679c…` in that run).

### 5.2 UI checks (`04-ui-backup-flow.json`, 37/37 passed)

Playwright 1.61.1/Chromium against the clone backup page
`/settings/#!/system/backup` with `X-Forwarded-For: 10.0.2.50`:

* Export dialog: empty password rejected locally ("Enter new password");
  valid password creates a downloadable `.eblcfg` v6 backup.
* Import valid v6: includeKeys default true; password field visible and
  `required` both with includeKeys checked and unchecked; v6 verify and import
  succeeded (reached reboot step).
* Tampered v6: English error `The backup file failed its integrity check and
  may have been modified or corrupted.` and German
  `Die Integritätsprüfung der Sicherungsdatei ist fehlgeschlagen. Die Datei
  wurde möglicherweise verändert oder ist beschädigt.` (screenshots
  `tamper-v6-error-en.png`/`-de.png`).
* Legacy v5: warning banner + confirmation checkbox shown; Verify disabled
  until confirmation; after confirmation verify succeeded.
* No page errors, CSP errors, asset errors or unexpected console errors;
  the only console entries are the expected 400 verification log entries for
  the two intentional tamper checks. Screenshots:
  `export-v6-ready.png`, `import-v6-verified.png`, `import-v6-imported.png`,
  `import-legacy-warning-confirmed.png`, `import-legacy-verified.png`,
  `tamper-v6-error-en.png`, `tamper-v6-error-de.png`.

Artifact hashes from the UI run: valid v6 `1fbca44a…`, tampered v6
`f806c0f3…`, legacy v5 `bca69925…` (`03-ui-backup-artifacts.txt`).

## 6. Final status, v7/F4 verification and remaining points

### 6.1 v7/F4 live verification (fresh clone, final package)

Evidence: `/var/lib/eblocker-vm/evidence/final-all/clone/`
(`11-api-v7-f4.log`, `ui-backup/01-ui-backup-flow.json`,
`ui-backup/screenshots/`, `scripts/final_clone_api.py`,
`scripts/make_ui_v7_backups.py`, `scripts/ui-backup-v7.cjs`).

* **v7 manifest/auth/encryption:** version `7`, schema `48`,
  `Password-Required=true`, auth HmacSHA256/PBKDF2WithHmacSHA256/120000,
  auth salt 32 bytes, MAC 32 bytes, key-check present; encryption
  `AES-256-GCM`/PBKDF2WithHmacSHA256/120000 with 32-byte salt equal to auth
  salt; exact expected auth/encryption attribute sets; no plaintext backup
  password in manifest/archive.
* **Error handling:** wrong password verify/import -> 400
  `invalid_password`; missing/empty -> 400 `password_required`; tampered
  `users.json` entry verify/import -> 400 `integrity_failed` with device
  state unchanged; tampered `Schema-Version` -> 400 `integrity_failed`.
* **Restore semantics:** `includeKeys=false` verify 200 with
  `NO_PASSWORD_HTTPS_CA_NOT_IMPORTED`, `NO_PASSWORD_OPENVPN_SERVER_NOT_IMPORTED`,
  `NO_PASSWORD_OPENVPN_CLIENTS_NOT_IMPORTED`,
  `NO_PASSWORD_REGISTRATION_NOT_IMPORTED`; import 200 restored the device
  marker while CA/JKS/truststore hashes stayed identical. `includeKeys=true`
  verify/import 200 restored the marker from a mutated name.
* **v6 compatibility:** covered by `ConfigurationBackupServiceV7Test` (v6
  signed archive verified/decrypted with the legacy v6/CryptoService path)
  and existing `ConfigurationBackupServiceTest` suites within the 2314-test
  backend run; export now produces v7.
* **F4/SEC-24:** see the update block above; API checks confirmed password
  hash cleared, epoch 4→5 on import, pre-import token invalidated (401),
  fresh token `tv=5`, device restored, local license still active.
* **UI:** 15/15 Playwright v7 checks passed: export dialog empty-password
  validation and downloadable `.eblcfg`; tampered v7 integrity error
  `The backup file failed its integrity check and may have been modified or
  corrupted.`; valid v7 password mandatory with `includeKeys` checked and
  unchecked; verify -> import -> reboot step; only expected HTTP 400/console
  entries for the intentional tamper check; no page/CSP/asset errors.
  Screenshots: `export-v7-ready.png`, `tamper-v7-error.png`,
  `import-v7-verified.png`, `import-v7-imported.png`.
* Artifact SHA-256 (API run): valid v7 `35b961cd…`, tampered entry
  `80b6b651…`, tampered schema `3372ded3…`, F4 backup `3515ef90…`.

### 6.2 Remaining points

* **F4/SEC-24 and SEC-30 are fixed** (see above and ADR-0017); v6 remains
  readable, export is v7. No backup-semantics residual remains.
* `allowUnsigned=true` is an explicit legacy compatibility opt-in: legacy
  v1–v5 archives remain unauthenticated by design; the UI requires a warning
  and confirmation, and the backend logs a WARN.
* External/operational points from [VM_VERIFICATION.md](VM_VERIFICATION.md)
  §6.2 (GitHub Actions runs, old PAT revocation, real hardware router/ARM
  timing, production filter lists, manual review on additional physical
  mobile devices) remain unchanged; cloud registration/license defaults are
  removed (local license, ADR-0016), with Mobile/DynDNS/Doctor integrations
  as the remaining cloud touchpoints.
