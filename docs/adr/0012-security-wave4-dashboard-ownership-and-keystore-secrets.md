# ADR-0012: Dashboard ownership checks and per-install keystore secrets

* **Status:** Accepted — implemented in modernization branch; keystore secret fallback and dev setup updated by ADR-0014
* **Date:** 2026-12-18
* **Related:** ADR-0008, ADR-0010; `DashboardAccessService`, `DashboardAuthorizationProcessor`, `KeystoreSecrets`, `migrate-keystore-secrets`, `SslService`

## Context

Two security audit follow-ups remained after wave 3: dashboard routes beyond
`{deviceId}`/`{userId}` still exposed profile and global operations to any
dashboard token, and the JKS keystores were still protected by static
passwords shipped in `configuration.properties` / `certificate-validator.properties`
(SEC-06). In addition, `SecurityProcessor` only attached the verified token
for a legacy renewal route name.

## Decision

1. **Dashboard route ownership:** add `DashboardAccessService` and new
   `DashboardAuthorizationProcessor` flags:
   - `VERIFY_REQUESTING_DEVICE`, `VERIFY_PROFILE_ID`, `VERIFY_PROFILE_UPDATE`,
     `VERIFY_DEVICE_TOR_ENABLED`, `VERIFY_DEVICE_SSL_ENABLED`,
     `ALLOW_PARENT_CHILD_ACCESS`, `DENY_CHILD_ACCESS`.
   - Parental-control profile list/read/update routes are scoped: non-admin
     dashboard tokens see profiles of their operating user, users on
     accessible devices, and (for PARENT) CHILD users; updates require PARENT
     role over a CHILD profile. `DENY_CHILD_ACCESS` is now enforced on
     `dashboard.device.update`.
   - Global/admin operations move to `admindashboard.*` routes:
     `dashboard.vpn.server.status.set`, `.delete`, `dashboard.totalStats.route.delete`.
     `/summary/whitelist/*` moves from `public.*` to `dashboard.domain.whitelist.*`.
     Global read-only metadata (VPN status/profiles, aggregate stats, DNS/network
     status, filter lists, SSL status, users list without PIN hashes) stays
     available to dashboard tokens as required by the dashboard UI.
   - Tor new-identity requires the requesting device to use Tor; SSL whitelist
     update requires SSL enabled; certificate list is filtered by device owner
     for non-admin tokens. Remaining accepted risks are documented in
     `SECURITY_AUDIT.md`.
2. **Per-install keystore secrets (SEC-06):**
   - `KeystoreSecrets` in icapserver and certificate-validator reads
     `keystore.secrets.path` (default
     `/opt/eblocker-icap/keys/keystore-secrets.properties`), accepting only
     regular non-symlink files with mode 0640/0600; otherwise warns and falls
     back to legacy configured passwords.
   - Keys: `ca.keystore.password`, `icapserver.keystore.password`,
     `validator.pin.trustStore.password`, `parentalControl.redirect.keyStore.password`,
     `registration.truststore.password`. `ConfigurableModule` resolves
     passwords before Guice binding; `CertificateValidatorApp` resolves the
     pinned truststore password from the same file.
   - `migrate-keystore-secrets` (invoked from icapserver postinst, never blocks
     install/start) generates 24-byte random hex passwords, rekeys existing JKS
     stores transactionally with `keytool -storepass:env`/`-new:env` (no
     secrets in argv/logs, private temp files, backup/rollback), writes the
     secrets file atomically as 0640 `icapd:proxy`, and preserves idempotency.
     Failed groups leave original JKS untouched and omit the key so legacy
     fallback remains. `registration-truststore.jks` is extracted/rekeyed from
     the packaged truststore when possible (legacy classpath fallback otherwise).
   - CA backup export uses password-independent PEM inside the
     user-password-encrypted backup; import accepts new PEM and legacy raw-JKS
     backups.
   - Legacy password entries remain in config only as dev/backward-compat
     fallback and are documented as such.
3. **Renewal route fix:** `SecurityProcessor` attaches the verified token for
   `adminconsole.authentication.renew.route` and
   `admindashboard.authentication.renew.route` (previously checked a
   non-existent `authentication.renew.route`).

## Consequences

* Dashboard tokens can no longer modify other users' profiles or trigger
  admin/global VPN/statistics operations; profile and Tor/SSL actions are
  checked against ownership/state. Some global metadata remains readable by
  dashboard tokens by UI requirement (accepted risk).
* Fresh installs/upgrades obtain unique keystore passwords; existing installs
  are rekeyed during package postinst (initially with a legacy fallback that
  was later removed by ADR-0014). JKS aliases, certvalidator group access,
  factory reset (F1/F2/F7 fixed in `VM_LIFECYCLE_FIXES.md`) and backup/
  restore were verified on the Bookworm test device/KVM VM; residual F3–F6
  findings remain documented.
* Legacy fallback passwords in packaged configuration and runtime fallback
  were later removed by ADR-0014; migration-only legacy constants remain in
  the root-run postinst script, and custom keystore paths require manual
  rekey.

## Verification / open items

* Backend suite: 2217 tests, 0 failures, 6 skipped; certificate-validator:
  70 tests, 0 failures. Shellcheck/sh -n clean on modified scripts.
* On-device: package upgrade with existing JKS, `icapd:proxy` 0640 secrets
  file, certvalidator restart/read, corrupt-JKS fallback, factory reset,
  backup restore from old/new formats; remaining accepted dashboard global
  read-only metadata and `AppContext.CONSOLE` default-allow.
