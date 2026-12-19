# ADR-0008: Security baseline and reboot-gated password reset

* **Status:** Accepted and implemented in the modernization branch
  (`modernization/phase-1`); verified on the Bookworm test device and KVM
  verification VM (real reboot/password-reset, PBKDF2 timing, browser checks);
  GitHub Actions workflow runs and real cloud/ARM hardware remain external
  follow-ups
* **Date:** 2026-12-18
* **Related:** `docs/SECURITY_AUDIT.md`, `http/security/SecurityService.java`,
  `http/security/PasswordResetToken.java`, `http/security/BootIdProvider.java`,
  `http/security/PasswordUtil.java`, `http/security/XForwardedForResolver.java`,
  `http/controller/impl/AuthenticationControllerImpl.java`,
  `http/server/EblockerHttpsServer.java`, `http/server/StaticFileController.java`,
  `icap/transaction/processor/DecompressProcessor.java`,
  `eblocker-certificate-validator/.../http/UrlSecurityPolicy.java`,
  `eblocker-icapserver/pom.xml`

## Context

A security review of the baseline (4.1.2) identified several issues:

1. **Unauthenticated password reset could complete without physical
   access.** `POST /api/adminconsole/authentication/initiateReset` is public
   (`NO_AUTHENTICATION_REQUIRED`), disables auto-updates, calls
   `prepare-shutdown`, stores a `PasswordResetToken` in Redis for 900 s, and
   returns the token to the caller. The UI instructs the user to unplug/reboot
   the device and then confirms reset via `executeReset`; however the baseline
   server only checked token equality/expiry and did not verify that a reboot
   occurred. Anyone able to reach the API could initiate and immediately
   execute reset, deleting the admin password hash.
2. **Missing HTTP security headers** on UI/API responses (baseline static
   files only set `Referrer-Policy: same-origin` and `X-UA-Compatible`; no
   `X-Content-Type-Options`, frame protection, CSP, `Permissions-Policy`, or
   HSTS).
3. **Shared/static keystore and truststore passwords** in
   `configuration.properties` and `certificate-validator.properties`.
4. **Password hashing used PBKDF2WithHmacSHA1 with only 3 iterations**
   (`PasswordUtil`) for admin password and user PIN.
5. **Keys directory packaged mode 0755** (world-readable) for
   `/opt/eblocker-icap/keys` and subdirectories; daemons lacked restrictive
   umask.
6. **Leaked PAT in committed Maven settings** (addressed by ADR-0007).
7. **Client-IP spoofing via untrusted `X-Forwarded-For`** affected login
   penalty keys, dashboard authorization, and recorded client IPs; JWT
   `Authorization` headers were logged at debug level.
8. **ICAP decompression had no output limit** (decompression-bomb memory
   risk); certificate validator OCSP/CRL retrieval had no URL/SSRF/redirect/
   response-size limits and cached only by leaf certificate.
9. **A transaction recorder CSV endpoint was publicly routed**
   (`public.transactionRecorder.getallascsv.route`).
10. **Legacy AngularJS UI and vulnerable JS dependency graph**
    (ADR-0005, `docs/UI_MIGRATION.md`).

## Decision

1. **Reboot-gated password reset ("boot proof") — implemented:**
   * `BootIdProvider` reads the Linux kernel boot ID from
     `/proc/sys/kernel/random/boot_id`; if unreadable/empty it falls back to
     a random UUID generated at process start.
   * `PasswordResetToken` stores the boot ID captured during
     `initiateReset()`. `executeReset()` rejects when the saved token lacks
     a boot ID, the current ID is null, or both are equal, with
     `error.password.reset.reboot.required`, without deleting the password
     hash or token. `cancelReset()` remains allowed without reboot.
   * Existing safeguards stay: auto-update paused while reset is pending and
     restored on cancel/execute, token expiry (900 s), graceful-shutdown
     preparation, event logging.
   * **Caveat:** on a platform where the boot-ID file is unavailable, a
     process restart changes the fallback UUID and would satisfy the check
     without a full reboot; normal Linux appliances have a stable kernel boot
     ID per boot. Verify on target hardware/VM.
2. **Password hashing upgrade — implemented:** `PasswordUtil` now produces
   versioned `PBKDF2-SHA256$<iterations>$<salt>$<hash>` records using
   PBKDF2WithHmacSHA256 with 600,000 iterations, 32-byte salt/key and
   constant-time comparison. Legacy 64-byte PBKDF2-HMAC-SHA1 (3 iterations)
   hashes still verify and are transparently rehashed on successful admin
   login (`SecurityService.verifyPassword` →
   `upgradePasswordHashIfNeeded`) and PIN verification
   (`UserService.verifyPin`). Malformed hashes are rejected.
3. **HTTP security headers — partial implementation:**
   `StaticFileController` sets `X-Content-Type-Options: nosniff` and
   `X-Frame-Options: SAMEORIGIN`, omitting `X-Frame-Options` for framed
   `controlbar/` and `advice/` paths (by design); `Referrer-Policy:
   same-origin` and cache headers are retained. **Still to decide/implement:**
   CSP, `Permissions-Policy`, HSTS on HTTPS, and headers on API/error
   responses generated outside the static controller; validate with browser
   smoke tests (dashboard, settings, setup/controlbar iframe, diagnostics).
4. **Key material and daemon hardening — implemented:**
   `/opt/eblocker-icap/keys` is packaged 0750 `icapd:proxy`, `keys/ssl`
   2750 setgid `icapd:proxy`, `keys/mobile*` 0700 `icapd:icapd`, and direct
   secret files are normalized to 0600 by postinst. `icapserver.service`
   uses `UMask=0027`, `certvalidator.service` `UMask=0077`, both with explicit
   start/stop timeouts. `certvalidatord` is added to `proxy` so it can read
   `/opt/eblocker-icap/keys/ssl/icapserver.jks`; Squid (`proxy`) reads the CA
   cert/key in the 2750 setgid directory. Verify on a packaged install.
5. **Secrets in configuration — remaining risk:** no real credentials are
   committed going forward (ADR-0007); existing static keystore/truststore
   passwords in configuration files remain a documented remaining risk
   requiring runtime secret injection/first-boot generation and keystore
   migration. Generated configuration docs redact credential-like keys.
6. **Network/request hardening — implemented:**
   * `XForwardedForResolver` honors `X-Forwarded-For` only when the direct
     peer is within `http.trusted.proxies` (default `127.0.0.0/8, ::1`),
     resolves the rightmost untrusted hop, ignores malformed headers, and
     otherwise uses the socket address; wired into REST and ICAP transaction
     identifiers.
   * `SecurityProcessor` no longer logs the `Authorization` header value.
   * `DecompressProcessor` caps decompressed output at
     `icap.decompression.max.bytes` (default 16 MiB).
   * Certificate validator: `UrlSecurityPolicy` restricts OCSP/CRL fetches
     to HTTP(S) public addresses (rejects loopback/private/link-local/
     unique-local/multicast, with test-only
     `-Dcertificate.validator.ocsp.allowPrivate=true`), disables automatic
     redirects, bounds CRL (16 MiB) and OCSP (1 MiB) responses via
     `BoundedStreams`, and keys the validation cache by the full certificate
     chain.
   * Transaction recorder CSV route moved from `public.*` to
     `adminconsole.*`.
   * Packaging maintainer scripts made `set -e` + idempotent
     (postinst/preinst/prerm, systemd `daemon-reload`, DHCP diversion and
     Tor/logrotate setup guards).
   * CI: Java 21/Node 24 Verify workflow, release workflow with tag check,
     SBOM/checksums/attestation, CodeQL, dependency review, OSV scanner,
     Dependabot.
7. **Dependency and platform baseline:** Java 21/Node 24/Maven Wrapper/
   jdeb 1.15 (ADR-0007, CHANGELOG); UI dependency backlog remains tracked
   in `SECURITY_AUDIT.md` and the UI migration plan.

## Consequences

* Password recovery still works for a user who can physically power-cycle
  the device, matching the UI instructions, while a single-session
  unauthenticated caller can no longer clear the admin password hash.
* Boot proof relies on a stable per-boot identifier; unit tests inject the
  provider; the process-start fallback is a known caveat.
* Legacy passwords/PINs keep working once and are upgraded on successful
  verification; 600k PBKDF2 iterations increase login/PIN verification CPU
  cost (measure on slow hardware).
* New headers are currently minimal; adding CSP may require adjustments to
  AngularJS inline code and iframe embedding; `controlbar/` and `advice/`
  must stay frameable where intended.
* The group-traversable keys model (`icapd:proxy` 0750/2750) must keep
  `certvalidatord` and Squid access working; verify on package upgrade.
* Blocking private-network OCSP/CRL URLs could affect unusual enterprise
  setups; documented and configurable only via a JVM system property
  intended for tests.

## Alternatives considered

* **Remove reset endpoint and require factory reset** — rejected: too
  disruptive for a supported recovery workflow.
* **Require physical button/console confirmation** — stronger, but hardware
  varies and the UI already models a reboot step; boot-ID check achieves the
  property without new hardware support.
* **Accept reset token only from localhost** — rejected: users typically
  access from LAN clients and localhost is not physical-presence proof.
* **Keep legacy hash format for compatibility** — rejected: verification +
  transparent rehash preserves compatibility without leaving new hashes weak.

## Verification / open items

* Implemented and verified: full backend suite 2314 tests (0 failures,
  6 skipped), certificate-validator 73 tests, UI 462 Vitest tests in 35 files
  and Playwright E2E 21/21; password-reset boot proof was exercised across a
  real KVM reboot (same-boot/restart rejection, cancel/replay, execute after
  reboot, old-token revocation) and PBKDF2 latency was measured on 1-vCPU
  throttled clones (`VM_LIFECYCLE_VERIFICATION.md`). Backup/restore security
  F3/F5/F6 is in `VM_BACKUP_SECURITY_FIXES.md`/ADR-0015; backup v7 and F4
  (passwordless restore clears password + revokes tokens) are in ADR-0017;
  local cloud-free FAMLFT license and local APT server are in ADR-0016
  (final package `4.1.2.20261218170058`, live clone 63/63 v7/F4 API checks
  plus license/backup UI checks).
* Security headers/CSP/Permissions-Policy/HSTS and browser/iframe/first-run
  behavior were verified on HTTP/HTTPS in Playwright and the KVM browser lab
  (`VM_BROWSER_FIXES.md`); UI-F6 polish and backup-dialog alignment are in
  `VM_UI_F6_FIXES.md`; `SECURITY_AUDIT.md` carries the updated state
  (F3/F4/F5/F6 and SEC-30 fixed; cloud registration/license dependency removed
  in local default mode).
* `certvalidator` and real Squid key access with the 0750/2750 group model
  were verified on a packaged KVM VM.
* Remaining follow-ups: GitHub Actions workflow runs; real ARM/weak hardware
  timing; old PAT revocation/history decision; Mobile/DynDNS/Doctor cloud
  integrations; production APT transport/key protection. Static SEC-06 config
  defaults were removed (ADR-0014); authenticated backups are ADR-0015/v7
  ADR-0017; local license and self-hosted APT are ADR-0016.
