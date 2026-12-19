# ADR-0016: Cloud-free local FAMLFT license by default and self-hosted signed APT repository

* **Status:** Accepted and implemented on `modernization/phase-1`; verified on
  a fresh KVM clone without cloud reachability and on the persistent main VM
  with final package `4.1.2.20261218170058`
* **Date:** 2026-12-18
* **Related:** ADR-0008, ADR-0014, `LocalLicenseService`,
  `DeviceRegistrationControllerImpl`, `RegistrationService`,
  `RegistrationServiceAvailabilityCheck`, `DebianUpdater`,
  `tools/apt-server/`, `docs/LOCAL_LICENSE.md`, `docs/APT_SERVER.md`

## Context

eBlocker previously treated cloud registration and the license server as the
normal path: a fresh or factory-reset device stayed in `NEW` until
`my.eblocker.org` was reachable, product information came from the cloud,
TOS was fetched from the cloud, license upgrades/upsell/revocation used
`api.eblocker.org`/`apt.eblocker.org`, and the offline fallback license only
worked after an availability probe failed and explicit operator action.
Updates also depended on the license certificate files for `apt.eblocker.org`
and treated `OK_UNREGISTERED` as an invalid license. For a self-hosted,
offline appliance (and lab verification), normal operation must not depend on
cloud services at all.

The build also had a packaging inconsistency: jdeb wrote `Version: 4.1.2` in
the control file while the `.deb` filename carried the build timestamp
(`4.1.2.<timestamp>`), forcing `publish.sh` to rewrite versions in the APT
`Packages` index. That can make `dpkg` and APT disagree about the installed
build. Updating the appliance through a local signed APT repository requires
control metadata, filenames, APT versions and installed versions to agree.

## Decision

1. **Local license mode is the default.** New configuration key
   `registration.cloud.enabled = false` puts the device in local mode.
   `LocalLicenseService` runs as a subsystem service after
   `ProductInfoService`; in local mode it provisions a `NEW` device to
   `OK_UNREGISTERED` + `ProductInfo` `FAMLFT` (`WOL, BAS, PRO, FAM`), sets the
   default device name `My eBlocker` when empty, and sets
   `setupRequired=false`. `DeviceRegistrationControllerImpl` also provisions
   locally on startup/status/getProductInfo, and local registration/reset
   requests keep the local license active.
2. **No cloud calls in local mode.** Registration/TOS/product-info/upgrade/
   upsell/revocation/availability-check paths return local results without
   calling `DeviceRegistrationClient` or spawning curl/HTTP probes.
   `DeviceRegistrationLicenseStateImpl.checkCertificate()` returns
   `RegistrationState.OK`. `DebianUpdater` accepts `OK_UNREGISTERED` as a
   valid local license, `deviceReady()` runs without license certificate
   files, and `AutomaticUpdater` allows automatic updates in local mode
   without the `AUP` feature. Update shell scripts guard `chown` of
   `license.{cert,key}` so missing files do not fail update actions.
3. **Cloud opt-in preserved.** Setting `registration.cloud.enabled=true`
   restores the existing cloud registration/license code path, including
   truststore/license certificate requirements and `baseurl.apt` checks.
4. **UI reflects local license mode.** `DeviceRegistrationInfo` and
   `SetupWizardInfo` expose additive `localMode`. LicensePage shows the local
   `FAMLFT` product/features and `Local license active`/`Lokale Lizenz aktiv`
   without activation, setup-wizard, reset or cloud-upsell actions; Setup
   LicenseStatus shows `Local license`/`Lokale Lizenz`; ActivationView has a
   local path with no TOS/license key/email fields; UpdatePage treats local
   mode as update-enabled and hides the license-disabled/donation fallback;
   NotLicensedView skips upsell.
5. **Signed local APT repository.** `tools/apt-server/` provides
   `setup-server.sh` (RSA-4096 signing key outside the repo, repository
   publish, nginx:alpine container `eblocker-apt-server` bound to
   `127.0.0.1:18090`, `restart unless-stopped`, read-only repo mount),
   `publish.sh` (dpkg-scanpackages, apt-ftparchive, clearsigned
   `InRelease`/`Release.gpg`, gpgv self-verification) and
   `configure-client.sh` (downloads and verifies the public key and
   `InRelease` before writing the signed-by source). Port `18080` remains
   free for `DefaultHttpUrlConnectionBuilderTest`.
6. **jdeb version alignment.** `eblocker-parent` defines
   `build.timestamp=${maven.build.timestamp}`; all four control templates
   use `Version: [[version]].[[build.timestamp]]`. A clean build yields
   `dpkg-deb -f <deb> Version` == filename version == `4.1.2.<timestamp>`.
   `publish.sh` validates this invariant for every staged `.deb` and fails on
   mismatch instead of rewriting metadata. Package dependencies (for example
   `eblocker-certificate-validator (>= 1.10)`) remain satisfied.
7. **Verification and evidence.** Backend `2314` tests + certificate-validator
   `73` tests, UI `462` tests in `35` files, `npm audit` 0; final clean build
   `4.1.2.20261218170058` (Java 17 class major 61). Main VM was upgraded via
   APT (not re-provisioned): localMode true, `OK_UNREGISTERED`/`FAMLFT`,
   `setupRequired=false`, update status enabled, epoch 2, `VM Test Device`
   and secrets/JKS/CA/JWT hashes preserved; E2E 21/21 and focused UI checks
   18/18. Fresh clone with `my/api/apt.eblocker.org` mapped to `127.0.0.1`
   and registration/product/license files removed auto-provisioned local
   `FAMLFT`, showed no cloud calls in the journal, and passed EN/DE license
   UI checks 18/18 each. Evidence:
   `/var/lib/eblocker-vm/evidence/final-all/`.

## Alternatives considered

* **Keep cloud required and only fix fallback:** rejected — fresh/offline
  devices would remain blocked on unreachable cloud services.
* **Delete cloud code entirely:** rejected — explicit opt-in and existing
  installations may still use cloud registration/licensing.
* **Store a static license key/secret in the image:** rejected — repeats the
  SEC-06 static-secret problem; local FAMLFT is a built-in product default,
  not an external credential.
* **Rewrite APT `Packages` versions in the publisher:** rejected — leaves
  `dpkg` and APT disagreeing and can cause repeated reinstalls; fix belongs
  in jdeb packaging.
* **Use a public/remote APT repository:** rejected for offline/test use; the
  local signed repository is self-contained, signed and verified with gpgv.

## Consequences

* Standard operation no longer needs `my/api.eblocker.org` or
  `apt.eblocker.org`; local license files `license.cert/key` are not needed
  or created in local mode.
* Cloud paths remain behind explicit `registration.cloud.enabled=true` and
  are not exercised by default; cloud opt-in still requires cloud
  infrastructure.
* Other cloud-dependent features are unchanged and clearly documented as the
  remaining touchpoints: eBlocker Mobile connection/DNS checks, DynDNS IP
  updates via `api.eblocker.org`, and Doctor/donation links (`eblocker.org`).
* APT/dpkg/filename versions now agree; APT upgrades install build-qualified
  versions and are idempotent. The test signing key is passphrase-less and
  protected only by filesystem permissions; production needs TLS/access
  control and a protected signer.
* The local APT server is development/test infrastructure on host loopback +
  QEMU slirp; it is not exposed beyond `127.0.0.1` by default.
