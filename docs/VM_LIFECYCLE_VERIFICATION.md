# VM Lifecycle Verification (Backup/Restore, Factory Reset, Password Reset, PBKDF2 Latency)

Date: 2026-12-18. Status: verification completed on a disposable KVM clone;
one blocking product defect was found in factory reset plus several
configuration-backup and robustness findings. No product code or tests were
changed as part of this verification.

> **Update (final integration):** F1 (deleted registration truststore), F2
> (`/etc/resolv.conf` permissions + empty nameserver index) and F7 (serial
> console progress) were fixed in
> [VM_LIFECYCLE_FIXES.md](VM_LIFECYCLE_FIXES.md) and re-verified on a fresh
> clone. F3 (unsigned backup), F5 (backup API error handling) and F6 (unknown
> device IP HTTP 500) were fixed in
> [VM_BACKUP_SECURITY_FIXES.md](VM_BACKUP_SECURITY_FIXES.md) (ADR-0015).
> **Final package `4.1.2.20261218170058`:** v7 backup (AES-256-GCM/random-salt
> KDF and domain separation) fixes SEC-30, F4/SEC-24 is fixed (passwordless
> restore clears the admin password and revokes all tokens by advancing the
> epoch), cloud-free local FAMLFT license is the default and updates run via
> the signed local APT server (ADR-0016/0017). All findings are fixed and
> live-verified on fresh clones (F4/v7 63/63 API + 15/15 UI; local license
> 18/18 EN + 18/18 DE; APT main/clone upgrade); only external points and
> Mobile/DynDNS/Doctor cloud integrations remain (see
> [VM_VERIFICATION.md](VM_VERIFICATION.md) §6). Original observations below
> are preserved.

Scope: end-to-end verification of the destructive device lifecycle paths on a
clone of the persistent KVM verification VM described in
[VM_VERIFICATION.md](VM_VERIFICATION.md), using the real `eblocker-icapserver`,
Squid, CoreDNS, network tools, systemd units and a real reboot cycle. The
password-reset boot-proof mechanism follows
[ADR-0008](adr/0008-security-baseline-and-password-reset-boot-proof.md).

## 1. Lab setup and evidence

The persistent main VM (`eblocker-vm`, ports 22022/23000/23443) and the Docker
container `eblocker-test-device` were not touched. Work was done on a private
qcow2 overlay backed by the frozen baseline
`/var/lib/eblocker-vm/disks/baseline-eblocker-vm.qcow2` (itself backed by the
immutable cloud image).

| Item | Value |
| --- | --- |
| Host CPU | AMD Ryzen 7 7700 8-Core (16 host CPUs), Debian 13, KVM, QEMU `10.0.13` |
| Baseline | `/var/lib/eblocker-vm/disks/baseline-eblocker-vm.qcow2`, read-only backing file |
| Lab directory | `/var/lib/eblocker-vm/labs/lifecycle` (overlay `disk.qcow2`, removed afterwards) |
| Ports / MAC | SSH `127.0.0.1:22122`, HTTP `23100`, HTTPS `23543`, MAC `52:54:00:eb:20:01` |
| Evidence | `/var/lib/eblocker-vm/evidence/lifecycle/` (kept; sanitized test scripts in `scripts/`) |
| Guest baseline | Debian 12, eBlocker `4.1.2.20261218082506`, `eblocker-squid 7.2-2`, `eblocker-coredns 0.9-3`, `eblocker-network-tools 2.4.4` |
| Baseline state | `registrationState=OK_UNREGISTERED`, `FAMLFT` (`WOL,BAS,PRO,FAM`), `setupRequired=false`, admin password disabled, token revocation epoch `2`, SSL enabled, device `VM Test Device` (`device:a1b2c3d4e5f7`, `10.0.2.50`, `sslEnabled=true`) |

Lab start and cleanup:

```sh
LABDIR=/var/lib/eblocker-vm/labs/lifecycle
mkdir -p "$LABDIR" /var/lib/eblocker-vm/evidence/lifecycle
qemu-img create -f qcow2 \
  -b /var/lib/eblocker-vm/disks/baseline-eblocker-vm.qcow2 -F qcow2 \
  "$LABDIR/disk.qcow2"

export EBLOCKER_VM_DIR="$LABDIR" \
       EBLOCKER_VM_DISK="$LABDIR/disk.qcow2" \
       EBLOCKER_VM_SEED_ISO=/var/lib/eblocker-vm/images/seed.iso \
       EBLOCKER_VM_SSH_KEY=/var/lib/eblocker-vm/ssh/eblocker-vm_ed25519 \
       EBLOCKER_VM_SSH_PORT=22122 \
       EBLOCKER_VM_HTTP_PORT=23100 \
       EBLOCKER_VM_HTTPS_PORT=23543 \
       EBLOCKER_VM_MAC=52:54:00:eb:20:01

tools/vm/eblocker-vm.sh start       # add EBLOCKER_VM_CPUS=1 for the weak-CPU run
tools/vm/eblocker-vm.sh ssh '...'
tools/vm/eblocker-vm.sh stop
```

After completion the lab VM was stopped and `LABDIR` (overlay, runtime sockets,
logs, temporary files) and the host work directory with throwaway secrets were
removed. No host network namespaces or iptables rules were created (no UPnP
tests in this track). The evidence directory contains the captured logs,
measurements and sanitized scripts only; all passwords, backup passwords, JWT
tokens and reset tokens were generated as throwaway values for the clone and
are not stored in the repository, documentation or evidence logs.

Evidence files (all under `/var/lib/eblocker-vm/evidence/lifecycle/`):

| Files | Content |
| --- | --- |
| `01-baseline.txt` | Baseline packages, units, network, Redis, files |
| `02`–`06-*` | Backup export without password, B0 baseline export/inspect, B1 export/inspect after password + device change |
| `07-backup-error-cases.txt` | Wrong/absent password, tampered plaintext, garbage/unsupported/truncated files, invalid references |
| `08-restore-b1.txt`, `09-reboot1.txt`, `10-post-reboot1.txt` | Backup restore round-trip, token/password semantics and real reboot persistence |
| `11-restore-edge-cases.txt` | Tampered backup import, restore of a pre-password backup, import without password |
| `12`–`15-*` | Password reset negative cases, real reboot, execute/reset/revocation/events |
| `16`–`22-*` | PBKDF2 bootstrap, 4-vCPU reference, 1-vCPU unthrottled, cgroup 50%/25% and 50% rerun |
| `23`–`33-*` | Factory reset trigger, service-stop monitor, serial log, first-boot failure, manual workaround checks and post-workaround reboot |
| `scripts/` | Sanitized Python/shell helpers used to drive the guest API (read secrets from a temporary path, never contain secret values) |

Token-revocation epoch (`token_revocation_epoch`, baseline `2`) changed as
follows during the run and persisted across reboots as expected:

| Step | Epoch |
| --- | --- |
| Baseline | 2 |
| Enable admin password P1 | 3 |
| Change password P2 | 4 |
| Restore backup B1 (contains encrypted P1 hash) | 5 |
| Import tampered backup B1 | 6 |
| Execute password reset after real reboot | 7 |
| Enable password again for PBKDF2 measurements | 8 |
| 4-vCPU phase (two password changes) | 10 |
| 1-vCPU unthrottled phase (two changes) | 12 |
| 1-vCPU 50% phase (two changes) | 14 |
| 1-vCPU 25% phase (two changes) | 16 |
| 1-vCPU 50% rerun (two changes) | 18 |
| Factory reset (Redis removed) | key absent (reads as 0) |

## 2. Results summary

| Area | Result |
| --- | --- |
| Backup export with password, download, verify, import, device/config restore | **Passed** |
| Restore of backup containing encrypted admin password: password restored, old password rejected, token epoch incremented and old tokens rejected | **Passed** |
| Real reboot after restore: password, epoch, device and SSL state persist | **Passed** |
| Backup integrity/authenticity against tampering of plaintext entries | **Failed** — unsigned JAR, tampered backup verifies and imports with HTTP 200 and is applied |
| Restore of backup exported before an admin password was set | **Finding** — current password is kept, token epoch is not advanced, existing tokens stay valid |
| Backup error handling (corrupt/unsupported/truncated/no-password/empty-password) | **Partly failed** — generic HTTP 500s, API contract mismatch, empty backup password accepted |
| Password reset boot proof: same boot and service restart rejected, wrong/cancel/replay handled | **Passed** |
| Password reset across real reboot: token survives reboot, reset succeeds, password removed, epoch incremented, old tokens revoked | **Passed** |
| Password reset from a client IP without a known device/session | **Finding** — HTTP 500 "Can not retrieve a session for an unknown device" |
| Factory reset trigger, background execution, service stop, Redis/key/config wipe, interface template restore, poweroff | **Passed** |
| Factory reset first boot: services start cleanly, setup/registration page reachable, reset state usable | **Failed (blocking)** — `icapserver` crash loop because `registration-truststore.jks` was deleted; `squid` fails as well |
| Factory reset state after manual workarounds + second reboot | **Passed with caveats** — all units active, `setupRequired=true`, registration `NEW`, SSL off, `/setup/` 200; residual `/etc/resolv.conf` read errors remain in logs |
| PBKDF2 parameter/format verification | **Passed** — PBKDF2-HMAC-SHA256, 600,000 iterations, 32-byte salt/key, versioned format |
| PBKDF2 latency on 1 vCPU at 50% and 25% of a core | **Acceptable** — worst steady login ~0.6 s (UI login timeout 3 s), password change ~0.95 s (API timeout 10 s); caveats below |

## 3. Configuration backup and restore

### 3.1 Real path and backup format

The admin backup path is the same one used by the settings UI:

* `GET /api/adminconsole/authentication/token/ADMINCONSOLE` (initial token)
  then `POST /api/adminconsole/authentication/login/ADMINCONSOLE` when a
  password is set; all requests below send `Authorization: Bearer <JWT>` and,
  because requests are made from guest loopback, `X-Forwarded-For: 10.0.2.50`.
* `POST /api/configbackup/export` with
  `{"passwordRequired":true,"password":"<BACKUP_PASSWORD>"}` → returns a
  temporary file reference; `GET /api/configbackup/download/<reference>`
  (controller also reads header `configBackupFileReference`) returns the
  `.eblcfg` file.
* `PUT /api/configbackup/upload` (`application/octet-stream`) →
  `{fileReference, passwordRequired}`.
* `POST /api/configbackup/verify` and `POST /api/configbackup/import` with
  `{fileReference, password, clientFileName}`.

The `.eblcfg` is a JAR (backup version 5, schema 48) with a manifest and 11
JSON entries:

```text
META-INF/MANIFEST.MF
eblocker-config/{httpsKeys,appModules,users,blockers,tor,openVpnServer,
                 openVpnClients,registration,dns,general,network}.json
```

Manifest of both exported backups:

```text
Manifest-Version: 1.0
eBlocker-Backup-Version: 5
Schema-Version: 48
Password-Required: true
```

Observations from the exported files (`04-backup-b0-inspect.txt`,
`06-backup-b1-inspect.txt`):

* There are **no signature entries** in `META-INF/`; the manifest is not
  signed and entries are not authenticated as a whole.
* `users.json` (devices, users, profiles, dashboard layout), `appModules.json`,
  `blockers.json`, `dns.json`, `network.json`, `general.json` settings and
  `registration.json` metadata are plaintext. `general.json` with an admin
  password set contains `consolePasswordHash` as an encrypted string (248
  chars after encryption with the backup password; plaintext prefix
  `PBKDF2-SHA256$` is not present in the archive).
* `httpsKeys.json` contains the encrypted CA, `openVpnServer.json` encrypted
  keys, and `registration.json` encrypted credentials when the device is in
  registration state `OK`. On this clone (`registrationState=OK_UNREGISTERED`,
  offline fallback `FAMLFT`) `registration.json` is exported as
  `registrationState=NEW` with null fields; `DeviceRegistrationProperties.exportRegistration()`
  only exports state `OK` and logs "Not exporting registration in state
  OK_UNREGISTERED". Import ignores `NEW`; the fallback license (`ProductInfo`)
  is stored in `general.json` and was preserved across restores.
* `network.json` is written but ignored on normal import; network settings are
  only read by the startup `RestoreBackupReader` path for a mounted drive.

### 3.2 Export/verify/restore round-trip (passed)

Sanitized commands used (guest side, through `tools/vm/eblocker-vm.sh ssh`):

```sh
BASE=http://127.0.0.1:3000
INIT=$(curl -s "$BASE/api/adminconsole/authentication/token/ADMINCONSOLE")
# 1) set admin password P1 (password was disabled)
curl -s -X POST "$BASE/api/adminconsole/authentication/enable" \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -H "X-Forwarded-For: 10.0.2.50" \
  -d '{"currentPassword":"","newPassword":"<P1>"}'
# 2) modify a device through the admin API
#    GET /api/adminconsole/devices/device:a1b2c3d4e5f7, change name / sslEnabled /
#    filterAdsEnabled, PUT back (200)
# 3) export with backup password <K1>, download the file, upload and import
```

Measured results (`05-backup-b1-setup-export.txt`, `08-restore-b1.txt`):

* Enabling P1 took 0.361 s, epoch `2 → 3`, old token rejected with
  `401 error.token.invalid`, initial token now has `passwordRequired=true` and
  `aut=false` (rejected on authenticated routes with
  `401 error.credentials.invalid`), login P1 returned `tv=3`.
* Device changed to `Backup Marker Device`, `sslEnabled=false`,
  `filterAdsEnabled=false`; backup B1 exported in 0.207 s (10,410 bytes,
  SHA-256 `ea08221e…f838117b`), warnings `[]`.
* P2 was set (epoch `3 → 4`; old `tv=3` rejected), device renamed to
  `Changed After Backup`; login P2 returned `tv=4`.
* Import of B1 with K1 took 0.764 s, warnings `[]`:
  * epoch `4 → 5`; old `tv=4` token rejected with `401 error.token.invalid`;
  * login with P2 rejected (`401 error.credentials.invalid`), login with P1
    succeeded with `tv=5` (the backup's encrypted password hash was restored);
  * device reverted to `Backup Marker Device`, `sslEnabled=false`,
    `filterAdsEnabled=false`; `ssl/status=true`; `setupRequired=false`;
    registration stayed `OK_UNREGISTERED` with productInfo `FAMLFT`;
  * event `CONFIGURATION_BACKUP_RESTORED` recorded in the events API.
* Real reboot #1 (`tools/vm/eblocker-vm.sh stop` + `start`, boot ID changed
  `6e5883a0…` → `57329c02…`): epoch stayed 5, password hash existed, a `tv=5`
  token issued before the reboot was still valid after it, login P1 succeeded
  (`passwordRequired=true`, `tv=5`), login P2 failed, restored device state and
  SSL stayed intact (`09-reboot1.txt`, `10-post-reboot1.txt`).

Side effect observed: `UsersBackupProvider.importDevices()` resets every
restored device's `ipAddresses` to an empty list. After restore,
`device:a1b2c3d4e5f7` had no IP until the documented ARP Redis message was
published again:

```sh
sudo -n redis-cli PUBLISH arp:in "2/a1b2c3d4e5f7/10.0.2.50/52550a000202/10.0.2.2"
```

This also caused the password-reset `executeReset` API to return HTTP 500
until the device IP was restored (see §4.4).

### 3.3 Password, token and key semantics after restore

| Case | Observations |
| --- | --- |
| Backup B1 contains encrypted P1 hash; current password P2, epoch 4 | Restore sets P1 hash, calls `TokenRevocationService.revokeAll()`, epoch `5`; old tokens invalid, P2 rejected, P1 works; persisted across reboot. SSL CA/server keystore and `httpsEnabledState=true` restored from encrypted `httpsKeys.json`. |
| Tampered B1 (plaintext `users.json` edited: device name → `Tampered Marker Device`), imported with correct K1 | Import returned HTTP 200, warnings `[]`; epoch `5 → 6` (password hash present → revokeAll), old `tv=5` token rejected, new login `tv=6`, device name is `Tampered Marker Device`. The modification was accepted and applied. |
| Backup B0 exported **before** an admin password was set (`consolePasswordHash: null`), restored later with correct K0 while P1 was active | Import returned HTTP 200, warnings `[]`; device restored to `VM Test Device/ssl=true/filter=true`, but password hash stayed set (P1), epoch stayed `6` and the existing `tv=6` token stayed valid (`200`, not revoked). `GeneralSettingsBackupProvider.restoreBackup()` only sets/clears the hash and calls `revokeAll()` when the decrypted `pwHash != null`; otherwise it only logs an internal warning "Backup does not contain a console password hash." |
| Backup B1 imported **without** backup password | HTTP 200 with warnings `NO_PASSWORD_HTTPS_CA_NOT_IMPORTED`, `NO_PASSWORD_OPENVPN_SERVER_NOT_IMPORTED`, `NO_PASSWORD_OPENVPN_CLIENTS_NOT_IMPORTED`, `NO_PASSWORD_REGISTRATION_NOT_IMPORTED`, `NO_PASSWORD_CONSOLE_PASSWORD_NOT_IMPORTED`. Device/profile config was imported; password P1 stayed set; epoch stayed 6 and existing tokens stayed valid; SSL status stayed `true` (existing CA kept). |
| Wrong backup password `verify`/`import` | HTTP 400 `adminconsole.config_backup.error.invalid_password`; state unchanged. |
| Backup without password (`export` with `{"passwordRequired":false}`) | HTTP 500 `adminconsole.config_backup.error.export_failure` (see findings). |
| Empty string backup password | Accepted by the API: HTTP 200, manifest `Password-Required: true`; UI rejects empty passwords client-side, server does not. |

### 3.4 Findings and reproduction (backup/restore)

**B1 — Backup is not authenticated; plaintext tampering is accepted and imported (failed).**
Reproduction (on the clone; see `scripts/backup_error_cases.py` and
`scripts/restore_edge_cases.py`): export a backup, unzip it, replace a device
name in `eblocker-config/users.json`, rezip preserving the same manifest, then
`upload` + `verify` with the correct backup password → HTTP 200, warnings `[]`;
`import` → HTTP 200 and the edited name is present in the device list
(evidence `07-backup-error-cases.txt`, `11-restore-edge-cases.txt`). Suspected
cause: `ConfigurationBackupService` writes a plain `JarOutputStream` with a
manifest; encryption is limited to `@JsonEncrypt` fields and the HTTPS/OpenVPN
key blobs, with no signature/HMAC covering the archive or plaintext entries.

**B2 — Restoring a backup taken without an admin password neither clears a current password nor revokes tokens (finding).**
Reproduction: export B0 while `consolePassword` is unset; set P1 (epoch 3);
later restore B0 with its correct backup password → HTTP 200, warnings `[]`,
password still required (P1), epoch unchanged, pre-restore token still valid.
Suspected cause: `GeneralSettingsBackupProvider.restoreBackup()` only handles
`pwHash != null`; the null case logs a warning but does not delete
`consolePassword` or call `revokeAll()`, and no warning is returned to the
client.

**B3 — Error handling and API contract of backup endpoints (minor/medium).**
Exact observed responses (`02-backup-export-nopass.txt`,
`07-backup-error-cases.txt`):

* `POST /api/configbackup/export` with `{"passwordRequired":false}` and no
  password → HTTP 500 `adminconsole.config_backup.error.export_failure`.
  `ConfigurationBackupService.exportConfiguration()` derives
  `Password-Required` from `password != null`, while
  `HttpsKeysBackupProvider`/`RegistrationBackupProvider` throw
  `EncryptionUnavailableException` without a password; the request's
  `passwordRequired` flag is ignored. The UI export dialog always requires a
  password, so the UI path works, but the request field is ignored by the
  service.
* Garbage upload and a JAR with `eBlocker-Backup-Version: 99` both return HTTP
  500 `adminconsole.config_backup.error.upload_failure`; the upload handler
  calls `requiresPassword()` and maps
  `CorruptedBackupException`/`UnsupportedBackupVersionException` into the
  generic upload failure instead of the 400 codes used by `verify`.
* A truncated JAR uploads (HTTP 200) but `verify` returns HTTP 500
  `verification_failure` and `import` HTTP 500 `import_failure` instead of
  HTTP 400 `corrupted`; `JarInputStream` EOF/Zip exceptions are not
  `CorruptedBackupException`.
* Invalid references return HTTP 400 with plain text strings
  (`Invalid backup file name: passwd`, `Config backup file reference is
  missing from request`) rather than localized error keys; path traversal is
  rejected by basename extraction.

**B4 — Backup of an offline fallback/unregistered device does not contain registration data (observation).**
`registration.json` is `NEW`/null for `OK_UNREGISTERED` (`FAMLFT`). Import
ignores `NEW`, so the device remains `OK_UNREGISTERED` and the license
features are restored from `general.json` (`productInfo`). This is logged as
`Not exporting registration in state OK_UNREGISTERED`; acceptable for the
fallback license but a full backup of an unregistered device does not preserve
a real cloud registration (none exists).

## 4. Password reset across a real reboot

### 4.1 Mechanism verified in code and on the device

* Routes `/api/adminconsole/authentication/initiateReset`,
  `executeReset`, `cancelReset` are flagged
  `NO_AUTHENTICATION_REQUIRED`, but `SecurityProcessor` still requires a valid
  `Authorization: Bearer` JWT. Without a header the requests return
  `401 error.token.none`. A token from the public
  `GET /api/adminconsole/authentication/token/ADMINCONSOLE` (claims `aut=false`,
  `passwordRequired=true`, `tv=<epoch>`) is sufficient for those flagged
  routes. This matches the code but is worth noting because "public" in the
  route table only skips the password-authenticated check.
* `initiateReset` pauses automatic updates, rejects if an update is running,
  saves a `PasswordResetToken` (UUID, 900 s validity, shutdown grace period
  300 s, auto-update state, kernel boot ID from
  `/proc/sys/kernel/random/boot_id`) synchronously to Redis, runs
  `prepare-shutdown` (`sync`), and returns it. `executeReset` requires a
  different kernel boot ID than the one saved at initiation; tokens without a
  boot ID are rejected. `cancelReset` works without a reboot.
* `executeReset` resolves the client IP via the controller session
  (`SessionContextController.getSession()` → `SessionStore.getSession()`),
  which requires a known device with that IP; `enable`/`disable` use the same
  session lookup. This mattered after backup restore cleared device IPs (see
  §4.4).

### 4.2 Negative cases (passed)

Commands (inside guest; token values kept in variables, never printed):

```sh
INIT=$(curl -s "$BASE/api/adminconsole/authentication/token/ADMINCONSOLE" | python3 -c 'import sys,json;print(json.load(sys.stdin)["token"])')
# initiate (public token without password)
curl -s -X POST "$BASE/api/adminconsole/authentication/initiateReset" \
  -H "Authorization: Bearer $INIT" -H 'Content-Type: application/json' -d '{}'
# execute/cancel with {"resetToken":"<token>"}
```

Results (`12-password-reset-negative.txt`):

* No Authorization header on `initiateReset` → `401 error.token.none`.
* `initiateReset` with the initial token → HTTP 200 in 0.101 s; returned
  fields exactly `autoUpdateActive`, `bootId`, `resetToken` (36 chars),
  `shutdownGracePeriod=300`, `validTill` (~15 min ahead); `bootId` equals the
  kernel boot ID. Redis key `PasswordResetToken` exists; `autoupdate_active`
  changed `true → false`; password hash remained; epoch stayed 6.
* Immediate `executeReset` in the same boot → `401 error.password.reset.reboot.required`
  (with a known device IP); log
  `WARN ... Password reset requires a reboot before execution`; password hash
  and saved `PasswordResetToken` remained; auto-update stayed disabled.
* Wrong reset token → `401 error.password.reset.invalid.token`;
  wrong `cancelReset` token → `401 error.password.reset.invalid.token`.
* Correct `cancelReset` without reboot → HTTP 200; `PasswordResetToken` key
  removed; `autoupdate_active` restored to `true`; replaying cancel →
  `401 error.password.reset.not.initiated`.
* Second `initiateReset`, then `sudo -n systemctl restart icapserver` only
  (no kernel reboot): boot ID unchanged (`57329c02…`), service active,
  password P1 still valid (`tv=6`); `executeReset` still rejected with
  `401 error.password.reset.reboot.required`. This confirms the check uses the
  kernel boot ID, not the process-start fallback.

### 4.3 Real reboot end-to-end (passed)

`tools/vm/eblocker-vm.sh stop` then `start` at 14:40:22–14:40:27 changed the
boot ID from `57329c02-7987-4d92-87da-c4a5462a4f90` to
`767fc1e2-cce8-41a4-a2fa-504ab666968b`. Results
(`13-reboot2.txt`, `14-password-reset-after-reboot.txt`,
`15-password-reset-log-events.txt`):

* Before executing the reset: epoch 6, password hash present,
  `PasswordResetToken` key present, `autoupdate_active=false`, token issued
  before reboot (`tv=6`) still valid, login with P1 succeeded
  (`passwordRequired=true`, `tv=6`), device `Backup Marker Device` with IP
  `10.0.2.50` persisted.
* `POST /api/adminconsole/authentication/executeReset` with the reset token
  saved before the reboot and initial token → HTTP 200 in 0.010 s.
* After execution: epoch `6 → 7`; `consolePassword` deleted; Redis
  `PasswordResetToken` deleted; `autoupdate_active` restored to `true`.
* Pre-reset token (`tv=6`) rejected with `401 error.token.invalid`; new
  initial token has `passwordRequired=false`, `aut=true`, `tv=7`; devices API
  accessible; `setupRequired=false`; replay of `executeReset` →
  `401 error.password.reset.not.initiated`; login while password disabled
  returns `passwordRequired=false` (expected: `verifyPassword` returns early
  when no hash exists).
* Event log recorded `ADMIN_PASSWORD_RESET` with
  `{ipAddress:"10.0.2.50", deviceName:"Backup Marker Device"}`.

### 4.4 Findings (password reset)

**P1 — `executeReset` (and `enable`/`disable`) returns HTTP 500 when the
request client IP has no device/session (minor/medium).**
Reproduction: after restoring a backup (which clears device IPs, §3.2), call
`POST /api/adminconsole/authentication/executeReset` with a valid initial token
and `X-Forwarded-For: 10.0.2.50` → HTTP 500 plain body
`Can not retrieve a session for an unknown device (IP = 10.0.2.50)`; the
password reset is not attempted and the token remains in Redis. After
republishing the ARP message for `10.0.2.50`, the same call returns the expected
`401 error.password.reset.reboot.required` before reboot and HTTP 200 after
reboot (evidence `12-password-reset-negative.txt`, log
`SessionStore - Could not find a device with IP 10.0.2.50`). Suspected cause:
`AuthenticationControllerImpl.executeReset()` unconditionally calls
`getSession(request).getIp()`, and `SessionStore.getSession()` throws
`EblockerException` when `deviceService.getDeviceByIp(ip)` is null; this is
mapped to HTTP 500 rather than a 4xx client/session error.

**P2 — Token expiry (900 s) was not waited out.** The expiry check is present
in `SecurityService.completeReset()` and the returned `validTill` was verified
to be 900 s ahead; token-replay and wrong-token handling were verified, but an
expired-token wait was not performed on the VM. Boot-proof service-restart and
real-reboot behavior were verified.

## 5. Factory reset

### 5.1 Trigger and execution (passed)

The UI trigger is `GET /api/adminconsole/factoryreset` (admin console token
required). On the clone before reset: password P3 set, epoch 18, SSL enabled,
registration `OK_UNREGISTERED`/`FAMLFT`, `setupRequired=false`, Redis 1029
keys, 7 filter files, 6 SSL files including `registration-truststore.jks`,
`registration.properties`, `systemkey.properties`, license files, DNS flag,
SSL CA and device `Backup Marker Device` at `10.0.2.50`.

```sh
# without token -> 401 error.token.none
# stale token (tv=5, current epoch 18) -> 401 error.token.invalid
curl -s -o /dev/null -w '%{http_code}\n' -H "Authorization: Bearer $TOKEN" \
     "$BASE/api/adminconsole/factoryreset"          # 200 in 0.008 s
```

`FactoryResetControllerImpl` runs `factory_reset_start`, which backgrounds
`/opt/eblocker-icap/scripts/factory_reset` and returns immediately. Monitoring
from the host (`24-factory-reset-monitor.txt`) showed:

```text
14:47:48 units=failed,inactive,deactivating,active,inactive,inactive,inactive resetproc=1290 /bin/bash /opt/eblocker-icap/scripts/factory_reset
14:47:50 units=failed,inactive,inactive,failed,inactive,inactive,inactive resetproc=1290 ...
...
14:47:59 units=failed,inactive,inactive,failed,inactive,inactive,inactive resetproc=1290 ...
14:48:00 Connection to 127.0.0.1 closed by remote host
14:48:02 VM stopped
```

The script stopped `icapserver`, `arpread`, `arpwrite`, `redis-server`,
`eblocker-coredns`, `squid`, `certvalidator` and `isc-dhcp-server`, slept 10 s,
performed the cleanup and powered the VM off itself (QEMU exited cleanly; the
SSH connection was only cut at poweroff, no manual recovery of the trigger was
needed). Serial console log was captured before restart
(`25-factory-reset-serial.log`); it contains the boot/shutdown sequence but no
`*** STARTING EBLOCKER FACTORY RESET ***` line because the script logs to
`/dev/tty0` and `factory_reset_start` redirects stdout/stderr to `/dev/null`
(serial console is `ttyS0`). No host-side serial fallback was required.

Cleanup performed by the reset script (verified after starting the VM from the
stopped state, `27/28-factory-reset-*.txt`):

* **Network:** `/etc/network/interfaces` rewritten to the factory template
  (SHA-256 `b0b4f838…4c7db6`, 343 bytes, mode `0640 root:root`), including
  `eth0:0 169.254.94.109/16` and `eth0:1 169.254.7.53/16`; after boot `eth0`
  had `10.0.2.15/24`, `169.254.94.109/16`, `169.254.7.53/16`, plus IPv6
  link-local/ULA; `networking`, `ssh` active.
* **Redis:** wiped to `dbsize=0` before icapserver starts; no
  `consolePassword`, no `token_revocation_epoch` (reads as 0), no
  `ProductInfo:0`, no `PasswordResetToken`. `/var/lib/redis/` had no dump.
* **Removed/recreated files:** `registration.properties`, `systemkey.properties`,
  `license.cert`, `license.key`, `conf/eblocker/eblocker-dns.enabled`,
  `conf/filter/*`, `conf/customercreated/*`, `network/*`,
  `network/openvpn/*`, all `keys/ssl/*` (including
  `registration-truststore.jks`), Squid ACL files truncated to 0 bytes,
  domain-filter/stats caches removed, OpenVPN data removed. `/var/log` went
  from 24 to 13 fresh files. Kept: `keys/jwt-signing.key`,
  `keys/keystore-secrets.properties`, `keys/mobile/`.
* Filter/network/config files and `systemkey.properties`/`license.*` are
  recreated by `icapserver` once it can start (observed after the workaround).

### 5.2 Blocking failure on first boot after reset (failed)

> **Status:** F1/F2 fixed in
> [VM_LIFECYCLE_FIXES.md](VM_LIFECYCLE_FIXES.md) and re-verified on a fresh
> clone; the final integrated package `4.1.2.20261218170058` contains the same
> fixes. The original failure observation is kept below for traceability.

After `tools/vm/eblocker-vm.sh start` (boot ID `56a40ebd…`, 14:48:09), the
device was **not** in a usable reset state (`27-post-factory-reset.txt`,
`28-factory-reset-failure-state.txt`, `29-factory-reset-workaround-migrate.txt`):

* `icapserver.service`: `Active: activating (auto-restart)`, `NRestarts=22`,
  `ExecMainStatus=1`; every 5 s it exits with:

```text
Exception in thread "main"
org.eblocker.server.common.ssl.KeystoreSecrets$KeystoreSecretsException:
Per-install registration truststore
/opt/eblocker-icap/keys/ssl/registration-truststore.jks does not exist
(or registration.truststore.secret.resource is not configured).
Run /opt/eblocker-icap/scripts/migrate-keystore-secrets as root ...
```

* `squid.service`: `failed`; `ExecStartPre` aborts with
  `FATAL: No valid signing certificate configured for HTTPS_port [::]:3130`
  because `/etc/squid/squid.conf` (left over from before reset) still points at
  `/opt/eblocker-icap/keys/ssl/eblocker.cert`/`.key`, which the reset deleted;
  journal also shows `ERROR: unable to load certificate file ... No such file or directory`.
* Listening sockets after boot: only Redis `6379`, CoreDNS `5300/udp+tcp` and
  certvalidator `127.0.0.1:7443`. No HTTP/HTTPS (`3000`/`3443`), no Squid
  (`3128/8080/3130`).
* `/setup/` and `/api/adminconsole/authentication/token/ADMINCONSOLE`:
  `curl` exit 7 / HTTP `000` (connection refused); the setup/registration page
  and `setupRequired=true` check were therefore **blocked** by the crash loop.
* Other units active: `redis-server`, `eblocker-coredns`, `certvalidator`,
  `arpread`, `arpwrite`, `networking`, `ssh`, `tor@eblocker`; `squid` failed;
  `icapserver` restart loop.

Suspected root cause: `/opt/eblocker-icap/scripts/factory_reset` contains
`rm -f /opt/eblocker-icap/keys/ssl/*`. That wildcard now also deletes
`registration-truststore.jks`, which is a per-install, rekeyed copy created by
the `eblocker-icapserver` postinst (`migrate-keystore-secrets`, ADR-0008) and
required at startup by `ConfigurableModule.resolveKeystoreSecrets()`
(`registration.truststore.secret.resource = /opt/eblocker-icap/keys/ssl/registration-truststore.jks`).
The package postinst is not rerun by a factory reset, so the truststore is
never recreated. Suggested fix (not applied here): exclude
`registration-truststore.jks` from the cleanup or regenerate it via the
migrate script/packaged `prod-ca/eblocker-truststore.jks` before poweroff.

### 5.3 Manual workarounds and verification of the remaining reset state

To separate the failure layers and verify the rest of the reset state, two
manual workarounds were applied on the clone (they are **not** part of the
product flow; the unmodified factory reset result remains failed):

1. `sudo -n /opt/eblocker-icap/scripts/migrate-keystore-secrets` (exit 0)
   recreated `/opt/eblocker-icap/keys/ssl/registration-truststore.jks`
   (`1884` bytes, `0640 icapd:proxy`). `icapserver` then started and reached
   `RUNNING`; `/setup/` returned HTTP 200; token endpoint returned
   `passwordRequired=false`; `setup/info` returned
   `{"setupRequired":true,"registrationAvailable":true}`; `registration`
   returned `registrationState=NEW`, `licenseType=NONE`, no `productInfo`;
   `ssl/status=false`; Redis contained 1000 fresh default keys and no
   password/epoch/product info; registration/systemkey/license files and 7
   filter files were recreated by `icapserver`.
2. However `squid` was still `failed` and `/var/log/eblocker/eblocker-system.log`
   showed repeated:
   * `NetworkServicesUnix - Cannot get native nameserver addresses`
     `FileNotFoundException: /etc/resolv.conf (Permission denied)` (icapd cannot
     read `/etc/resolv.conf`, mode `0640 root:root`);
   * `NETWORK_STATE_MACHINE/NetworkStateMachine/initialize failed:
     IndexOutOfBoundsException` in `NetworkServicesBase.getAdvisedNameServer()`
     (no nameserver addresses could be read; this happens because the reset
     removed `/opt/eblocker-icap/conf/eblocker/eblocker-dns.enabled`, so
     `DnsEnableByDefaultChecker` runs on first boot);
   * `BACKGROUND_TASKS/MessageCenterService/init failed` and
     `ProblematicRouterDetection` exceptions with the same permission cause;
   * `squid_reconfigure: Could not find prepared squid config file here:
     /opt/eblocker-icap/network/squid-eblocker.conf does not exist` — because
     network state machine initialization failed before generating it.

   After `sudo -n chmod 644 /etc/resolv.conf` and
   `sudo -n systemctl restart icapserver` (`31-factory-reset-workaround2.txt`),
   `icapserver` generated `/opt/eblocker-icap/network/squid-eblocker.conf` and
   started Squid; `squid` became `active`, all units active, no failed units,
   DNS resolved `example.com`, `/etc/resolv.conf` contained
   `nameserver 127.0.0.1`, `setupRequired=true`, registration `NEW`,
   `ssl/status=false`, `/setup/` HTTP 200.

After those workarounds, a further real reboot (`tools/vm/eblocker-vm.sh stop`
+ `start`, boot ID `7a0001f1…`, `32/33-*`) showed all units active (`icapserver`,
`redis-server`, `squid`, `eblocker-coredns`, `certvalidator`, `arpread`,
`arpwrite`, `networking`, `ssh`, `tor@eblocker`), no failed units,
`setupRequired=true`, registration `NEW`, `ssl/status=false`,
`passwordRequired=false`, `/setup/` HTTP 200, DNS working, interfaces hash
unchanged, Redis 1006 keys, no password/epoch/product info. Residual issues in
logs after that reboot (not blocking setup): 16 `Cannot get native nameserver
addresses` / `FileNotFoundException: /etc/resolv.conf (Permission denied)`
lines (the file remained `0640 root:root`), transient `squid_reconfigure`
"config not found" followed by "Squid was not running...starting it" recovery,
offline license-server 404/NXDOMAIN for `my.eblocker.org`, known list-data
gaps, a `dhclient-exit-hooks.d/updateIP` non-zero exit warning and a
`cloud-init.service` ordering-cycle warning in the journal. `/etc/network/interfaces`
mode `0640 root:root` (created by the root/icapserver script with `UMask=0027`)
was not readable by the `eblocker` SSH user without `sudo`, though `networking`
applied it correctly.

### 5.4 Factory reset checklist

| Check | Result |
| --- | --- |
| Trigger via real admin API route, auth required (no/stale token 401) | **Passed** |
| Background reset stops services, wipes state, restores interfaces, powers off | **Passed** |
| Redis/keys/config reset (no password/epoch/product/license/registration, filter/network/SSL data wiped, Squid ACLs empty) | **Passed mechanically**; deleting `registration-truststore.jks` is the defect |
| `/etc/network/interfaces` factory template restored and applied | **Passed** (template SHA-256 `b0b4f838…4c7db6`) |
| Services start cleanly after real reboot | **Failed** — `icapserver` crash loop; `squid` failed |
| `setupRequired=true`, registration `NEW`, password disabled, SSL off | **Blocked** by failure; **Passed** only after manual workarounds |
| Setup/registration page reachable | **Failed** (HTTP 000/connection refused); **Passed** (HTTP 200) only after manual workarounds |
| Device in clean reset state after another real reboot | **Failed** on unmodified path; **Passed with residual log errors** after workarounds |
| Logs free of unexpected errors | **Failed** — crash loop, Squid cert error, resolv.conf permission exceptions, missing squid config; residual errors remain after workarounds |

## 6. PBKDF2 latency on weak hardware

### 6.1 Parameters from the code

`eblocker-icapserver/.../http/security/PasswordUtil.java`:

| Parameter | Value |
| --- | --- |
| Algorithm | `PBKDF2WithHmacSHA256` |
| Iterations | `DEFAULT_ITERATIONS = 600_000` (`1..10_000_000` accepted for stored hashes) |
| Derived key | 32 bytes (`KEY_LENGTH = 32`), encoded 256 bits |
| Salt | 32 random bytes from `SecureRandom` per new hash (`SALT_LENGTH = 32`, minimum accepted 16 bytes) |
| Stored format | ASCII `PBKDF2-SHA256$<iterations>$<base64 salt>$<base64 hash>` |
| Legacy format | 32-byte salt + 32-byte `PBKDF2WithHmacSHA1` (3 iterations), still verified and transparently rehashed on successful admin login (`upgradePasswordHashIfNeeded`) and PIN verification |
| Verification | Constant-time `MessageDigest.isEqual`; malformed/unknown hashes rejected |

`SecurityService.setPassword()` calls `verifyPassword(currentPassword)`
(one PBKDF2 verification if a hash already exists; skipped when no password is
set) followed by `PasswordUtil.hashPassword(newPassword)` (one PBKDF2 hash).
Login does one PBKDF2 verification; a wrong password also does one PBKDF2
verification and then records the per-IP penalty (default 1 s increment, max
10 s in `configuration.properties`). A new-format hash with 600k iterations is
not rehashed on login.

### 6.2 Measurement method

* 4-vCPU reference: VM started with default `EBLOCKER_VM_CPUS=4` (guest
  `nproc=4`), host AMD Ryzen 7 7700 (16 host CPUs), QEMU/KVM `-cpu host`.
* Weak hardware: VM restarted with `EBLOCKER_VM_CPUS=1` (guest `nproc=1`,
  `-smp 1`), then the QEMU process (pid from `$LABDIR/run/qemu.pid`) was moved
  into a dedicated cgroup v2 and throttled with `cpu.max`:

```sh
CG=/sys/fs/cgroup/eblocker-lifecycle
mkdir -p "$CG"
echo "$(cat "$LABDIR/run/qemu.pid")" > "$CG/cgroup.procs"
echo "50000 100000" > "$CG/cpu.max"    # 50% of one CPU core (period 100 ms)
# verify: cat /proc/<pid>/cgroup -> 0::/eblocker-lifecycle ; cat "$CG/cpu.max"
echo "25000 100000" > "$CG/cpu.max"    # 25% of one CPU core
```

After measurements `cpu.max` was set to `max 100000`, the VM stopped, the
cgroup removed (`/sys/fs/cgroup/eblocker-lifecycle` no longer exists; no
lifecycle process remains). `cpu.stat` after the 50% and 25% runs recorded
`nr_throttled=56, throttled_usec=3071503` and
`nr_throttled=177, throttled_usec=13531988` respectively (evidence `20/21-*`).
No host CPU limit was applied to other host workloads; other lab VMs were
running concurrently on the 16-CPU host, which explains occasional outliers
noted below.

Measurements per configuration:

* Direct PBKDF2-HMAC-SHA256 with 600,000 iterations and 32-byte output on the
  guest: Python `hashlib.pbkdf2_hmac` (5 runs, test password/salt, fixed
  16-byte test salt; salt length 16 vs 32 is one HMAC block and does not
  change iteration cost) and OpenSSL 3 `openssl kdf -keylen 32 -kdfopt
  digest:SHA256 -kdfopt pass:test-password -kdfopt salt:0123456789abcdef
  -kdfopt iter:600000 PBKDF2` (5 runs, includes process start).
* Real API path inside the guest, timed with Python `time.monotonic()`
  against `http://127.0.0.1:3000`: `POST /api/adminconsole/authentication/login/ADMINCONSOLE`
  with a known password (`{"currentPassword":"..."}`, header
  `appContext: ADMINCONSOLE`), wrong password from a fresh X-Forwarded-For IP,
  and `POST /api/adminconsole/authentication/enable` changing the password
  between two known throwaway passwords (`{"currentPassword":"...","newPassword":"..."}`,
  `X-Forwarded-For: 10.0.2.50`), with a new login after each change. Two
  password changes per configuration (ending on the starting password).
* Concurrent API responsiveness: during each password change a background
  thread polled public `GET /api/adminconsole/settings` every 50 ms and
  recorded response latency and HTTP status. The server thread pool is
  `2 * Runtime.getRuntime().availableProcessors()` (`WebServer` /
  `EblockerHttpsServer.setExecutorThreadCount`), i.e. 8 threads at 4 vCPU and
  2 threads at 1 vCPU; PBKDF2 runs on these `eblocker-http` threads.

### 6.3 Measurements

All values are real response times in milliseconds from
`17-pbkdf2-4vcpu-reference.txt` and `19`–`22-*` (4-vCPU reference, 1 vCPU
unthrottled, 1 vCPU at 50% and 25% of one core, and a 50% rerun).

| Configuration | Direct PBKDF2 Python (5 runs) | Direct PBKDF2 OpenSSL (5 runs, incl. start) | API login (correct, incl. first after boot) | API login (wrong) | API password change (verify + hash) | Concurrent GET during change |
| --- | --- | --- | --- | --- | --- | --- |
| 4 vCPU (reference) | 99.9–102.1 ms (median 100.5) | 104.8–110.7 ms (median 108.6) | 100.5–130.2 ms (median 109.3) | 100.8 ms (401) | 625.7 ms outlier / 192.4 ms | max 3.3 ms normally; 289.8 ms one outlier |
| 1 vCPU, unthrottled | 99.2–100.0 ms (median 99.6) | 101.5–108.0 ms (median 102.5) | 95.3–142.0 ms steady; 439.6 ms first request after boot | 110.5 ms (401) | 228.3 / 213.6 ms | max 15.5 / 4.3 ms |
| 1 vCPU, `cpu.max=50000 100000` (50%) | 202.8–255.5 ms (median 205.5) | 208.2–289.1 ms (median 208.4) | 176.1–214.1 ms | 256.0 ms (401) | 371.2 ms / 1124.2 ms outlier | max 4.1 ms / 499.0 ms one outlier |
| 1 vCPU, 50% rerun | 199.8–260.9 ms (median 205.6) | 205.4–262.8 ms (median 210.4) | 156.5–203.3 ms | 199.0 ms (401) | 353.3 / 345.4 ms | max 3.3 ms / 62.9 ms one outlier |
| 1 vCPU, `cpu.max=25000 100000` (25%) | 410.8–492.4 ms (median 484.0) | 415.5–601.6 ms (median 509.3) | 354.6–599.4 ms | 405.9 ms (401) | 834.7 / 950.5 ms | max 3.8 / 5.4 ms |

Setting a password from the disabled state (`bootstrap_p3.py`, hash only, no
verify) took 124 ms at 4 vCPU. All login/password-change calls returned the
expected HTTP status (200; wrong password 401 with
`error.credentials.invalid`); no request was rejected by a timeout or caused
a service error. Some one-off latency spikes (e.g. 625 ms password change and
290 ms poll at 4 vCPU; 1124 ms change and 499 ms poll in the first 50% run)
did not reproduce in the 50% rerun or 25% run and coincided with host load
from other lab VMs; the rerun at 50% was stable (156–203 ms login, 345–353 ms
change, max poll 62.9 ms).

### 6.4 UI/API timeout assessment

Relevant client timeouts in the repository:

* `eblocker-ui/src-vue/settings/services/SecurityService.ts`:
  `TOKEN_TIMEOUT_MS = 3000` ms for initial token, login, renew and wait
  (`requestInitToken`, `login`, `renewToken`, `isLoginAvailable`).
* `eblocker-ui/src-vue/settings/services/AdminApi.ts`:
  `DEFAULT_TIMEOUT_MS = 10000` ms for normal admin API calls including
  `POST /api/adminconsole/authentication/enable` (`PasswordService.enable`).
* `ConfigBackupService` uses a longer `BACKUP_TIMEOUT` (5 minutes) for
  backup/restore operations; not relevant to PBKDF2.

Assessment under the tested conditions: **acceptable**, not critical.

* Worst steady login latency at 25% of one core was ~0.6 s (first request
  after a boot ~0.6 s; 0.355–0.507 s for subsequent logins), about 5× under
  the 3 s UI login timeout.
* Worst password change (verify + hash) at 25% was ~0.95 s, about 10× under
  the 10 s API timeout.
* Even the 50% runs were ~0.16–0.21 s per login and ~0.35 s per change.
  On the tested host/CPU the 600k-iteration PBKDF2 has ample margin.
* Caveats to carry forward: the UI login timeout of 3 s is a fixed client
  timeout with no retry for PBKDF2 work; on hardware roughly 5× slower than
  this Ryzen 7 7700 host (or under more aggressive throttling than 25% of a
  core) a login could exceed 3 s. With 1 vCPU only 2 `eblocker-http` worker
  threads exist, so multiple concurrent password operations would queue and
  lengthen responses (the poll probe was single-threaded and only briefly
  exceeded 60 ms; a multi-login load test was not part of this run). If
  target hardware is far weaker, consider raising the login timeout and/or
  isolating PBKDF2 work; no change was made here.

## 7. Consolidated findings

> **Status (final integration):** F1, F2 and F7 are fixed in
> [VM_LIFECYCLE_FIXES.md](VM_LIFECYCLE_FIXES.md); F3, F5 and F6 are fixed in
> [VM_BACKUP_SECURITY_FIXES.md](VM_BACKUP_SECURITY_FIXES.md)/ADR-0015; F4
> (SEC-24) and SEC-30 are fixed by v7/F4 in ADR-0017 and live-verified on a
> fresh clone. Cloud-free local FAMLFT license and signed local APT server are
> in ADR-0016; final package `4.1.2.20261218170058` is installed on the main
> VM and was verified on a fresh clone (v7/F4 63/63 API, 15/15 v7 UI, 18/18
> EN + 18/18 DE local-license UI, APT upgrade). Only external/operational
> points and Mobile/DynDNS/Doctor integrations remain; see
> [VM_VERIFICATION.md](VM_VERIFICATION.md) §6.2 and the table below.

| ID | Severity | Finding | Evidence | Suspected cause / affected code | Status (final) |
| --- | --- | --- | --- | --- | --- |
| F1 | **Critical** | Factory reset deletes the per-install `registration-truststore.jks`; after reboot `icapserver` crash-loops and HTTP/HTTPS/setup UI are unreachable; Squid is failed | `24`, `27`, `28`, `29` | `factory_reset` line `rm -f /opt/eblocker-icap/keys/ssl/*`; `ConfigurableModule.resolveKeystoreSecrets` requires `/opt/eblocker-icap/keys/ssl/registration-truststore.jks` created by postinst `migrate-keystore-secrets` (ADR-0008); postinst not rerun | **Fixed** — `VM_LIFECYCLE_FIXES.md` |
| F2 | **High** | Factory reset first boot fails network state machine initialization and leaves Squid failed because `/etc/resolv.conf` is not readable by `icapd` and the DNS flag was removed | `28`, `30`, `31` | `factory_reset` deletes `eblocker-dns.enabled`; `DnsEnableByDefaultChecker` → `NetworkServicesBase` reads `/etc/resolv.conf`; file is `0640 root:root` → `FileNotFoundException`/`IndexOutOfBoundsException`; `squid-eblocker.conf` not generated and `/etc/squid/squid.conf` still references deleted certs | **Fixed** — `VM_LIFECYCLE_FIXES.md` |
| F3 | **High** | Backup archive is unsigned; tampering with plaintext entries (e.g. device/user config) verifies with HTTP 200 and imports/applies without warning | `04`, `06`, `07`, `11` | `ConfigurationBackupService` plain JAR manifest, no signature/MAC over archive; only selected fields encrypted | **Fixed** — v6 HMAC/PBKDF2/key-check, extended by v7 AES-256-GCM/random-salt KDF (`VM_BACKUP_SECURITY_FIXES.md`, ADR-0015/0017); live clone 65/65 API + 37/37 UI (v6), 63/63 API + 15/15 UI (v7) |
| F4 | **Medium** | Restoring a backup taken with no admin password leaves a currently set password in place and does not advance the token epoch/revoke tokens; only internal warn log | `11` | `GeneralSettingsBackupProvider.restoreBackup()` handles only `pwHash != null`; null hash path neither deletes `consolePassword` nor calls `revokeAll()` | **Fixed** — SEC-24: null hash calls `deletePasswordHash()` and `revokeAll()` unconditionally; live clone password cleared, epoch 3→4→5, old token 401 (`evidence/final-all/clone/11-api-v7-f4.log`, ADR-0017) |
| F5 | **Low/Medium** | Backup API error handling: export without password → 500; garbage/unsupported upload → 500 `upload_failure`; truncated JAR verify/import → 500; empty backup password accepted; `passwordRequired` request flag ignored | `02`, `07` | `ConfigurationBackupService` derives Password-Required from `password != null`; upload/verify catch block only maps `CorruptedBackupException`/`UnsupportedBackupVersionException` in `verify`, not in `upload`/`requiresPassword`; no empty-password validation server-side | **Fixed** — 400 error mapping/validation, `VM_BACKUP_SECURITY_FIXES.md` §2.3 |
| F6 | **Low/Medium** | Password reset/execute and password enable/disable return HTTP 500 when the request client IP has no known device/session; restore clears device IPs so this occurs after restore | `11`, `12`, `28` | `AuthenticationControllerImpl.executeReset()`/`enable()`/`disable()` call `getSession()`; `SessionStore.getSession()` throws `EblockerException` for unknown device IP; `UsersBackupProvider.importDevices()` clears `ipAddresses` | **Fixed** — request IP + null-safe `SecurityService`, `VM_BACKUP_SECURITY_FIXES.md` §1 |
| F7 | **Low** | Factory reset progress is not observable on the serial console; script logs to `/dev/tty0` and stdout/stderr go to `/dev/null` while VM has serial `ttyS0` only | `23`–`25` | `factory_reset` `console_log`/`LOGGING_CONSOLE=/dev/tty0`, `factory_reset_start` redirection | **Fixed** — `VM_LIFECYCLE_FIXES.md` |
| F8 | Info/Observation | Backup of fallback `OK_UNREGISTERED` device exports `registration.json` as `NEW`/null and import ignores it; fallback license in `general.json` restores; restore clears device IPs; NO_PASSWORD imports return warnings and preserve existing secrets | `04`, `06`, `08`, `11` | `DeviceRegistrationProperties.exportRegistration()` only exports `RegistrationState.OK`; `UsersBackupProvider.importDevices()` clears IPs; intentional password-optional import warnings | Information — v6/v7 verified; `includeKeys=false` preserves CA/JKS hashes byte-identically; local license is default (`localMode=true`) and unaffected by restore |
| F9 | Info/Acceptable | PBKDF2 600k on 1 vCPU / 25% is 0.35–0.6 s login and 0.83–0.95 s password change; within UI 3 s / API 10 s budgets on this host; 3 s UI timeout margin could shrink on much slower hardware; 2 HTTP worker threads at 1 vCPU | `17`, `19`–`22` | `PasswordUtil` 600k PBKDF2; client timeouts in `SecurityService.ts`/`AdminApi.ts`; `availableProcessors()*2` HTTP executor | Information/Acceptable — real ARM hardware timing remains external |

Reproduction commands for F1/F2 are the factory-reset sequence in §5.1–5.2
(export `/api/adminconsole/factoryreset` with a valid ADMINCONSOLE token, wait
for poweroff, start the clone, inspect `journalctl -u icapserver -b`,
`journalctl -u squid -b`, `/opt/eblocker-icap/keys/ssl/`,
`/etc/network/interfaces` and `curl http://127.0.0.1:3000/setup/`). For F3–F6
use the API snippets in §3 and §4; sanitized executable helpers are in
`/var/lib/eblocker-vm/evidence/lifecycle/scripts/`.

## 8. Cleanup and reproducibility notes

The lab VM was stopped with the helper, its overlay and entire
`/var/lib/eblocker-vm/labs/lifecycle` directory were deleted, the host work
directory containing throwaway passwords/backup files was removed, and the
cgroup v2 throttle was unmounted/removed. The main VM
`/var/lib/eblocker-vm/disks/eblocker-vm.qcow2` and the Docker container
`eblocker-test-device` were never modified or stopped. Evidence and sanitized
scripts remain under `/var/lib/eblocker-vm/evidence/lifecycle/`. To reproduce,
create a fresh overlay from `baseline-eblocker-vm.qcow2` as shown in §1 and
run the commands from §3–§5; all destructive checks stayed on the clone.
