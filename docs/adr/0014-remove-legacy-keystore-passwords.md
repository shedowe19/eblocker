# ADR-0014: Remove legacy static keystore/truststore passwords from runtime configuration

* **Status:** Accepted — implemented in modernization branch
* **Date:** 2026-12-18
* **Related:** ADR-0012; `KeystoreSecrets`, `ConfigurableModule`, `CertificateValidatorApp`, `SslService`, `migrate-keystore-secrets`, `tools/setup-dev-keystore-secrets.sh`

## Context

ADR-0012 introduced per-install keystore/truststore secrets in
`/opt/eblocker-icap/keys/keystore-secrets.properties` (0640 `icapd:proxy`)
and a package postinst migration, but the static shared passwords remained in
`configuration.properties` and `certificate-validator.properties` as a
runtime fallback when the secrets file was missing, malformed or incomplete.
That kept a known shared secret usable at runtime on every appliance and left
those values in the shipped configuration/documentation. Existing
installations still have JKS files encrypted with the old shared passwords and
must be upgraded without losing the eBlocker CA/server keys. Local
development also needs a path that does not depend on shipped static
passwords.

## Decision

1. **No static passwords in runtime configuration or runtime fallback:**
   remove `ca.keystore.password`, `icapserver.keystore.password`,
   `parentalControl.redirect.keyStore.password`,
   `registration.truststore.password` from `configuration.properties` and
   `validator.pin.trustStore.password` from
   `certificate-validator.properties`. `KeystoreSecrets` in both modules
   requires a regular, non-symlink, securely permissioned secrets file and
   raises an actionable `KeystoreSecretsException` (path, expected mode,
   recovery command) for a missing, unreadable, malformed or insecure file.
   `ConfigurableModule` requires all four icapserver keys (and the migrated
   `registration.truststore.secret.resource` when the configured resource is
   `classpath:...`); `CertificateValidatorApp` requires
   `validator.pin.trustStore.password` (or the `icapserver.keystore.password`
   alias) and exits non-zero on failure. Secret values are never logged.
2. **Migration-only legacy values:** the root-run postinst script
   `/opt/eblocker-icap/scripts/migrate-keystore-secrets` keeps the two
   historical defaults solely to open and rekey pre-existing JKS files. The
   values are not referenced by runtime code or packaged configuration. The
   script is idempotent, verifies every JKS in a group before changing any,
   persists new secrets atomically *before* replacing JKS files (so a crash
   between the two steps is self-healing on rerun instead of losing a key),
   writes secrets/JKS files with private temp files and `keytool` env
   passwords (never argv/logs), rolls back the JKS group and secrets file on
   failure, and exits non-zero if any group could not be migrated. The
   postinst keeps package configuration successful, logs a warning, and the
   service then fails clearly at startup until fixed.
3. **Local development:** `tools/setup-dev-keystore-secrets.sh` runs the
   migration script against the source tree's packaged registration
   truststore, generating random per-checkout secrets and a rekeyed local
   truststore; documented in `README.md`. No static production defaults are
   committed.
4. **Old raw-JKS backup restore:** `SslService` keeps optional import support
   for old backups when the operator explicitly sets
   `ca.keystore.legacy.password` in the local configuration overlay for that
   restore. The old shared default is no longer derived from shipped config.

## Consequences

* A missing/invalid secrets file fails startup clearly instead of silently
  falling back to a shared password; fresh installs, upgrades from pre-secrets
  installations, and reinstalls are covered by unit tests and Bookworm
  container verification (fresh install, legacy-JKS upgrade state, idempotent
  rerun).
* The legacy shared values still exist as migration-only constants inside the
  postinst script (root-run, not runtime) because old packaged JKS files and
  the shipped classpath registration truststore are encrypted with them and no
  reliable old config exists after the package replaces the JAR. This is a
  contained backward-compatibility trade-off; a future release can drop the
  constants once no supported upgrade path needs them.
* Restoring very old raw-JKS HTTPS-key backups now requires an explicit
  operator-supplied legacy password; custom keystore paths still require
  manual rekey. Backup/factory-reset flows remain a verification item.
* Generated configuration reference loses the four static password rows (417
  keys); runtime config is cleaner and no secrets appear in documented config.

## Alternatives considered

* **Keep legacy config values but ignore them at runtime** — still ships
  shared secrets in the package/config and risks accidental reuse; rejected.
* **Read legacy passwords from old installed config during postinst** — the
  old defaults lived in the packaged JAR, not in the admin's local overlay, so
  the old values are unavailable after package unpack; migration-only
  constants are simpler and explicit.
* **Fail package configuration when migration fails** — would leave dpkg in a
  broken/unconfigured state; logging a clear warning and letting services fail
  with actionable startup errors keeps upgrades recoverable while never
  falling back to shared passwords.
* **Store legacy CA password in secrets file for old backup restore** — would
  keep a shared historical secret available to runtime; rejected in favor of
  explicit operator opt-in (`ca.keystore.legacy.password`).

## Verification / open items

* Unit tests cover strict `KeystoreSecrets` behavior (missing, malformed,
  insecure permissions, symlinks, missing keys, aliases), config resolution
  and no shipped static password keys, and migration script behavior
  (legacy JKS + registration truststore rekey, idempotent rerun, corrupt group
  skip, group rollback, persisted-secret recovery, no secrets in output).
* Executed: backend suite 2247 tests (0 failures, 6 skipped);
  certificate-validator 73 tests (70 baseline + 3 new strict-secrets tests,
  0 failures); `sh -n`/`shellcheck` clean; config reference check (417 keys);
  `clean package -DskipTests` produced all four `.deb`s.
* Bookworm container verification: fresh package install, simulated legacy
  JKS upgrade (no secrets file), and idempotent reinstall; services active on
  OpenJDK 17; missing-secrets startup fails with the actionable error; both
  temporary containers removed without touching `eblocker-test-device`.
* Open: end-to-end configuration backup restore/factory reset on a device;
  custom keystore paths require manual rekey.
