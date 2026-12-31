# Local eBlocker License (No Cloud Registration / License Server)

## Overview

eBlocker now starts in a **local license mode** by default. No eBlocker cloud
registration, license server, activation availability probe or cloud license
upgrade check is contacted. Fresh or factory-reset devices automatically receive
a local eBlocker Family Lifetime license.

Default fallback product (existing values in `configuration.properties`):

- Product ID: `FAMLFT`
- Product name: `eBlocker Family Lifetime (Cube)`
- Features: `WOL, BAS, PRO, FAM`
- Registration state: `OK_UNREGISTERED`
- Default device name: `My eBlocker`

## Configuration Switch

In `eblocker-icapserver/src/main/resources/configuration.properties`:

```properties
# Local standard mode: no eBlocker cloud registration, license server or cloud update checks are used.
# Set to true only for explicit cloud registration opt-in.
registration.cloud.enabled = false
```

- `false` (default): local license mode.
- `true`: explicit cloud opt-in; the existing cloud registration/license code
  remains available for that mode.
- Can be overridden like other settings via `localConfiguration.path`.

`docs/configuration-reference.md` was regenerated with
`tools/generate-config-reference.py` (418 keys, `--check` passes).

## Automatic Local Provisioning (Startup / Fresh Device / Factory Reset)

`LocalLicenseService` is initialized as a subsystem service in
`SubSystem.EVENT_LISTENER` after `ProductInfoService` (priority 10). In local
mode it:

1. Checks the persisted registration state.
2. If the state is `NEW`, calls `registrationFallback(null)`, which sets
   `OK_UNREGISTERED`, the default name `My eBlocker`, and persists
   `registration.properties`.
3. Ensures the local `FAMLFT` `ProductInfo` is stored via `ProductInfoService`.

After this, `SetupWizardInfo.setupRequired` is `false`, and
`GET /api/adminconsole/registration` returns `OK_UNREGISTERED`, `localMode=true`
and the local `FAMLFT` product info. Factory reset deletes
`registration.properties` and the license files; the next start therefore
follows the same fresh-device provisioning path without any Internet access.

`DeviceRegistrationControllerImpl` also performs the local provisioning check in
its constructor and in `registrationStatus`/`getProductInfo`/`updateProductInfo`.
In local mode the constructor never calls `updateProductInfo()` or
`DeviceRegistrationClient.getProductInfo()` — even when no `ProductInfo` is
stored yet — so there are no cloud retries or retry log spam.

## Removed / Neutralized Cloud Calls in Local Mode

| Component | Local-mode behavior |
| --- | --- |
| `DeviceRegistrationControllerImpl.register` | Activates the local license for `fallbackRegistration=true` and normal requests, without the availability guard and without calling `DeviceRegistrationClient.register` / `generateRequest`. Returns `OK_UNREGISTERED` + `FAMLFT`. |
| `DeviceRegistrationControllerImpl.getProductInfo` / `updateProductInfo` | Return and store the local `FAMLFT` product; never call `DeviceRegistrationClient.getProductInfo`. |
| `DeviceRegistrationControllerImpl` constructor | Provisions locally if needed; never calls `updateProductInfo()` / cloud client. |
| `DeviceRegistrationControllerImpl.resetRegistration` | Keeps/re-activates the local license instead of clearing it or contacting cloud. |
| `RegistrationService.getTosContainer` | Returns a static local `TosContainer` (version `local`, non-null date and EN/DE text) without `DeviceRegistrationClient.getTosContainer`. |
| `RegistrationService.checkAndExecuteUpgrade` | Returns immediately; no `isUpgradeAvailable()` / `upgrade()` call. |
| `UpdateControllerImpl` / `AutomaticUpdater` | Skip the cloud license upgrade check in local mode. Automatic updates are allowed in local mode even though `FAMLFT` has no `AUP` feature flag. |
| `RegistrationServiceAvailabilityCheck` | `init`, `isRegistrationAvailable` and `check` do nothing in local mode: no TOS probe, no ping, no HTTP probe, no scheduled re-check. `isRegistrationAvailable()` reports `false` without touching client/script/HTTP/executors. |
| `DeviceRegistrationLicenseStateImpl.checkCertificate` | Returns `RegistrationState.OK` immediately; no `curl` to `baseurl.apt`/`/check`. |
| `DeviceRegistrationProperties.acquireRevokationState` / `makeLicenseCredentialsAvailable` | No-op in local mode; no curl/license certificate/truststore dependency. Startup does not create license credential placeholder files in local mode. |
| `ProductMigrationService.getUpsellInfo` | Returns an empty `UpsellInfoWrapper` list; no `DeviceRegistrationClient.getUpsellInfo`. |
| `DebianUpdater.deviceReady` / `invalidLicense` | Accept the local non-expired license (`OK`, `OK_UNREGISTERED`) in local mode without `makeLicenseCredentialsAvailable`, `acquireRevokationState` or `isSubscriptionValid`. `OK_UNREGISTERED` is no longer reported as an invalid license. |
| `TosControllerImpl` / `GET /api/adminconsole/tos` | Uses `RegistrationService.getTosContainer`, so it returns the local static `TosContainer` in local mode. The frontend HTML variant (`getTosHtml`) uses the same endpoint. |
| Update shell scripts (`updates-check.sh`, `updates-download.sh`, `install-eblocker-updates.sh`) | Guard `chown` of `license.cert` / `license.key` with existence checks and `|| true`; missing or invalid license files do not fail update checks/downloads/installations. |

Cloud opt-in (`registration.cloud.enabled=true`) keeps the existing
`DeviceRegistrationClient` code paths, `baseurl.apt`/curl revocation check and
cloud availability probes available unchanged.

## Updates and APT

- `OK_UNREGISTERED` is treated as a valid local license for package updates:
  `DebianUpdater.invalidLicense()` is `false` for `OK`, `NEW` and
  `OK_UNREGISTERED` (only `REVOKED`/`INVALID` are invalid), and update readiness
  succeeds in local mode even when `isSubscriptionValid()` is false.
- APT repository sources are configured separately for the local APT server.
  `baseurl.apt` is no longer used for license checks in local mode.
- The update status reports `disabled=false` and automatic updates are allowed
  in local mode.

## UI Behavior

- `DeviceRegistrationInfo` and `SetupWizardInfo` expose `localMode` (additive
  API field). `RegistrationService`/`SetupService` map it for the Vue apps.
- **LicensePage** shows the local `FAMLFT` product, features and local status
  (`Local license active` / `Lokale Lizenz aktiv`). It hides the activation,
  setup-wizard, reset and cloud-upsell actions in local mode. Its context help
  switches to local-license help without any license-server release/transfer
  hint in local mode; the reset page help likewise has no license-server link.
- **Backup/export in local mode** records the actual local registration state
  (`OK_UNREGISTERED`, `localLicense=true`, `registrationBackedUp=false`, no
  device/license credentials) and warns in the export dialogs that only the
  local entitlement is active on the device and that no registration
  credentials are transferred by the backup. `DeviceRegistrationExport.importRegistration`
  ignores this non-OK state, so importing a local-license backup neither
  creates cloud credentials nor transfers a license; local mode provisions
  its local license on the next start. The informational
  `LICENSE_LOCAL_ONLY_NOT_BACKED_UP` export warning does not block factory
  reset; all other export warnings still do.
- **Setup LicenseStatus** shows `Local license` / `Lokale Lizenz` for a local
  `OK_UNREGISTERED` license instead of `Offline activation` /
  `Offline-Aktivierung`.
- **ActivationView** has a purely local path if it is ever reached: no TOS
  fetch (`getTos`/`getTosHtml` are not called), no TOS tab, no license key/email
  input. It submits only `{ deviceName, fallbackRegistration: true }`.
- **UpdatePage** treats local mode as update-enabled and does not show the
  license-disabled/donation fallback; local license type is shown as automatic
  updates.
- **NotLicensedView / UpsellService** do not call `/api/adminconsole/upsellInfo`
  in local mode and show the empty/default state.
- EN/DE locale parity is preserved (new keys in `lang-settings-*.json` and
  `lang-setup-*.json`); the i18n parity tests pass.

## Tests and Evidence

Per-track logs: `/var/lib/eblocker-vm/evidence/local-license/`; final integrated
evidence: `/var/lib/eblocker-vm/evidence/final-all/` (`logs/`, `main-vm/`,
`clone/`; no secrets; test output and command logs only).

- Backend full command:
  `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -B -ntp -pl eblocker-icapserver,eblocker-certificate-validator -am -DargLine='-Duser.language=en -Duser.country=US' test`
  - **eBlocker ICAP-Server (final integrated tree)**: **2314 tests**, 0 failures, 0 errors, 6 skipped (existing skips; includes the 12 backup-v7 tests from SEC-30).
  - **Certificate Validator**: **73 tests**, 0 failures, 0 errors.
  - Reactor `BUILD SUCCESS` — `final-all/logs/backend-cert-tests.log`.
  - The per-track local-license run before the backup-v7 merge had 2302 backend tests, 0 failures/errors, 6 skipped (41 backup/UPnP/registration/update-related classes, 229 tests, all green).
- New/updated backend tests:
  - `LocalLicenseServiceTest`: fresh `NEW` -> `OK_UNREGISTERED` + `My eBlocker` + saved `FAMLFT` `ProductInfo`; cloud opt-in does not provision locally; local TOS non-null.
  - `RegistrationServiceTest`: local TOS/no upgrade check with `verifyNoInteractions(client, properties, ...)`; cloud opt-in path still calls client.
  - `RegistrationServiceAvailabilityCheckTest`: local mode `verifyNoInteractions` for client, executors, HTTP and script runner; reports `false`.
  - `DeviceRegistrationControllerImplTest`: local constructor provisioning without cloud, `registrationStatus` `OK_UNREGISTERED` + `FAMLFT`, local fallback and normal registration without availability guard/cloud, `getProductInfo`/`updateProductInfo` local.
  - `ProductMigrationServiceTest`: local upsell empty + `verifyNoInteractions(deviceRegistrationClient)`.
  - `DebianUpdaterTest`: local update/download/check without subscription/license-cert calls; `OK_UNREGISTERED` valid.
  - `DeviceRegistrationPropertiesTest` / `DeviceRegistrationLicenseStateImplTest`: local revocation/credential paths no curl/license state/file dependency; cloud opt-in tests explicit.
  - `SetupWizardControllerImplTest`: local mode does not require setup or availability checks.
  - `AutomaticUpdaterTest`: local mode skips cloud upgrade check and allows automatic updates.
- UI:
  - `npm ci --no-audit --no-fund` — OK (`ui-npm-ci.log`).
  - `npm run typecheck:vue` — OK (`ui-typecheck.log`).
  - `npm run test:vue` — 35 files, **462 tests passed**, 0 failed (`ui-test.log`).
  - `npm run build:vue` — OK, all five Vue apps built (`ui-build.log`).
  - `npm audit` — **0 vulnerabilities** (`ui-audit.log`).
  - New/updated Vitest coverage: local LicensePage EN/DE, setup local license label EN/DE, ActivationView local path (no TOS/license key/email), update page local enabled, NotLicensedView upsell skip, registration/setup service `localMode` mapping.
- Config reference: `python3 tools/generate-config-reference.py --check` — `docs/configuration-reference.md is up to date (418 keys)` (`final-all/logs/`).

### Final integration verification (2026-12-18, package `4.1.2.20261218170058`)

- **Final clean build:** `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -B -ntp -DskipTests clean package` produced all four app `.deb`s with build-qualified control file versions equal to filenames (`4.1.2.20261218170058`, Java 17 class major `61`). The backend jar contains `LocalLicenseService` and `configuration.properties` has `registration.cloud.enabled = false`; the UI bundle contains the local-license strings.
- **Main VM APT upgrade:** `eblocker-vm` upgraded through the local signed APT repository (`apt-get install -y eblocker-baseconfig eblocker-certificate-validator eblocker-icapserver eblocker-ui`, exit 0). `dpkg-query` shows `4.1.2.20261218170058`; `setup/info` returns `{localMode:true, registrationAvailable:false, setupRequired:false}`; `registration` returns `OK_UNREGISTERED`, `localMode:true`, `FAMLFT` with `WOL/BAS/PRO/FAM`; update status returns `automaticUpdatesAllowed:true, disabled:false`; token epoch 2, admin password disabled, `VM Test Device` (`10.0.2.50`) and all key/JKS/CA/JWT hashes preserved (`final-all/main-vm/01`–`04`). Playwright E2E passed 21/21; focused UI checks on `/setup/`, `/settings/#!/home/license` and `/settings/#!/home/update` passed 18/18 (`06-e2e.log`, `07-ui-license-check.json`, `screenshots/`). `apt-get --just-print dist-upgrade` reports `0 upgraded`.
- **Fresh KVM clone without cloud access:** `/etc/hosts` mapped `my.eblocker.org`, `api.eblocker.org` and `apt.eblocker.org` to `127.0.0.1`; `registration.properties`, `ProductInfo:0` and `license.{cert,key}` were removed and `icapserver` restarted. Without any cloud connectivity the device auto-provisioned `OK_UNREGISTERED` + `FAMLFT` + `localMode=true`, `setupRequired=false`, `deviceName=My eBlocker`; `license.cert/key` were not recreated; journal contains no license-server/cloud call entries (`clone/08`–`13`). Playwright UI checks passed in English and German (18/18 each): `/setup/` shows `(Local license)`/`(Lokale Lizenz)`, License page shows `Local license active`/`Lokale Lizenz aktiv` with product/features and no activation/reset/upsell actions, Update page has automatic updates enabled, no page/console/CSP/asset errors (`clone/ui-en`, `clone/ui-de`).
- **Update scripts:** `updates-check.sh`, `updates-download.sh`, `install-eblocker-updates.sh` guard missing/absent license files, and pass `bash -n`/`sh -n` plus `shellcheck`.

## Remaining Points / Out of Scope

- Other cloud services remain deliberately unchanged: eBlocker Mobile connection/DNS checks, DynDNS IP updates via `DeviceRegistrationClient`, Doctor/donation links (`eblocker.org` domains), and other unrelated cloud integrations not touched by this change. These are the only remaining cloud-service touchpoints.
- Cloud registration remains available only behind explicit opt-in (`registration.cloud.enabled=true`); that path still expects the cloud registration truststore/keys, cloud license server and cloud APT/license infrastructure.
- `baseurl.apt` property is retained for cloud opt-in compatibility; local APT source configuration is handled by the local APT server (`docs/APT_SERVER.md`).
- The local APT server is development/test infrastructure on localhost/QEMU slirp; production transport/access requires TLS, access control and protected signing.
