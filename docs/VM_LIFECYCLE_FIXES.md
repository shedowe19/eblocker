# VM Lifecycle Fixes — Factory Reset Recovery (F1, F2, F7)

Date: 2026-12-18. Scope: product fixes and re-verification for the blocking
factory-reset findings from
[VM_LIFECYCLE_VERIFICATION.md](VM_LIFECYCLE_VERIFICATION.md) §5.2–5.4 and §7.
The verification was repeated on a fresh disposable clone of the frozen
baseline VM; the persistent `eblocker-vm` and Docker container
`eblocker-test-device` were not touched. Final integration note: all fixes
were included in the latest final integrated build
`4.1.2.20261218170058` (also earlier `4.1.2.20261218161713`), installed on
the persistent main VM and verified there (see
[VM_VERIFICATION.md](VM_VERIFICATION.md) §6 and `CHANGELOG.md`); the per-track
lab verification above used the intermediate package
`4.1.2.20261218140826` with the same lifecycle changes.

## 1. Fixed findings

### F1 (critical) — factory reset deleted the per-install registration truststore

**Cause:** `/opt/eblocker-icap/scripts/factory_reset` removed the entire SSL
directory with `rm -f /opt/eblocker-icap/keys/ssl/*`. This also deleted
`/opt/eblocker-icap/keys/ssl/registration-truststore.jks`, which is generated
and rekeyed by the `eblocker-icapserver` postinst (`migrate-keystore-secrets`)
and required by `ConfigurableModule.resolveKeystoreSecrets()` at every
startup. Factory reset does not rerun package postinst scripts, so the next
boot ended in an `icapserver` crash loop (`KeystoreSecretsException`) and
Squid had no signing certificate.

**Fix:**
* Added `eblocker-icapserver/src/main/package/scripts/clear-ssl-keystores`,
  which removes all entries in the SSL key directory except the
  per-install `registration-truststore.jks`.
* `factory_reset` now calls `clear-ssl-keystores` instead of the wildcard
  removal. Regenerable certificates/keystores (`eblocker.cert/key`,
  `eblocker.jks`, `*-renewal.jks`, `icapserver.jks`,
  `parentControlRedirect.jks`, stale entries) are still removed;
  `keystore-secrets.properties` is outside `ssl/` and remains untouched.
* Added regression coverage in
  `eblocker-icapserver/src/test/java/org/eblocker/server/common/ssl/FactoryResetScriptTest.java`
  (temporary SSL directory with a preserved truststore and removed
  certificates/keystores/stale subdirectory, plus wiring assertions).

### F2 (high) — `/etc/resolv.conf` unreadable by `icapd` and unguarded nameserver index

**Cause:** `apply_network_configuration` moved the `icapd`-written files from
`/opt/eblocker-icap/network/` to `/etc/` with `chown root:root` but inherited
the service's restrictive umask (`0640 root:root`), so the unprivileged
`icapd` service could not read `/etc/resolv.conf` on the first boot after a
factory reset. After `eblocker-dns.enabled` was removed, the default DNS
check called `NetworkServicesBase.getAdvisedNameServer()`, which called
`.get(0)` on the empty native nameserver list and threw
`IndexOutOfBoundsException`, aborting `NetworkStateMachine.initialize()` so
`/opt/eblocker-icap/network/squid-eblocker.conf` was never generated.

**Fix (defense in depth):**
* `apply_network_configuration` now explicitly sets `0644 root:root` on both
  `/etc/network/interfaces` and `/etc/resolv.conf` (source and installed
  files).
* `DnsConfiguration.setNameserverAddresses()` explicitly sets `0644` on the
  written `/opt/eblocker-icap/network/resolv.conf` (ignored on non-POSIX
  filesystems).
* `factory_reset` sets `0644` on `/etc/network/interfaces` when rewriting the
  factory template and on the existing `/etc/resolv.conf` before poweroff, so
  installations that still have a `0640` file from earlier versions recover
  cleanly on the next boot.
* `NetworkServicesBase.getAdvisedNameServer()` no longer indexes an empty
  list: when Eblocker DNS is disabled and no native nameserver can be read,
  it falls back to the configured gateway, then to `127.0.0.1`, logging a
  warning instead of failing startup. It reuses the already-read nameserver
  list instead of reading it twice.
* No secrets were made readable: only public network configuration files
  (`resolv.conf`, `interfaces`) are set to `0644`.

**Tests:**
* `NetworkServiceUnixTest` adds unreadable-resolv/empty-nameserver fallback
  tests (gateway and `127.0.0.1`), ensuring initialization does not throw.
* `DnsConfigurationTest` verifies `setNameserverAddresses` changes a `0600`
  file to `0644`.

### F7 (low, optional) — factory reset progress on serial console

**Cause:** `console_log` wrote only to `/dev/tty0`; VM serial console is
`ttyS0` and `factory_reset_start` redirects stdout/stderr to `/dev/null`.

**Fix:** `factory_reset` continues to write to `/dev/tty0` when available and
also writes to `/dev/console` when the active kernel console includes a
serial/headless device (`ttyS*`, `ttyAMA*`, `ttyUSB*`, `ttyO*`, `hvc*`, or no
active console detected). Systems whose active console is only local
`tty0`/`tty1` are unchanged. Serial-console reset markers are now visible in
the VM evidence.

## 2. Tests and package build

* Targeted regression tests (JUnit 5):
  `FactoryResetScriptTest`, `DnsConfigurationTest`, `NetworkServiceUnixTest`
  → 21 tests passed.
* Full backend suite:
  `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -B -ntp -pl eblocker-icapserver -am -DargLine='-Duser.language=en -Duser.country=US' test`
  → **2252 tests, 0 failures, 0 errors, 6 skipped**.
* Shell checks: `sh -n` on `clear-ssl-keystores`, `bash -n` on `factory_reset`
  and `apply_network_configuration`, and `shellcheck` on all three → clean.
* Package build:
  `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -B -ntp -DskipTests -pl eblocker-icapserver -am package`
  → BUILD SUCCESS,
  `/tmp/opencode/eblocker/eblocker-icapserver/target/eblocker-icapserver_4.1.2.20261218140826_all.deb`
  (version timestamp `20261218140826`).

## 3. End-to-end re-verification on a fresh VM clone

Disposable overlay created from
`/var/lib/eblocker-vm/disks/baseline-eblocker-vm.qcow2` at
`/var/lib/eblocker-vm/labs/lifecycle-fix` with SSH `22422`, HTTP `23400`,
HTTPS `23843`, MAC `52:54:00:eb:20:04`. The new `.deb` was copied into the
guest and installed with `sudo -n dpkg -i` (postinst ran, exit 0). Evidence is
under `/var/lib/eblocker-vm/evidence/lifecycle-fix/`:

| Evidence file | Content / result |
| --- | --- |
| `01-preinstall-baseline.txt` | Baseline: all 10 units active, 0 failed, `setupRequired=false`, registration `OK_UNREGISTERED`/`FAMLFT`, `ssl/status=true`, 6 SSL files including `registration-truststore.jks` (SHA-256 `d70ffc4f…`), `/etc/resolv.conf` `0640 root:root` not readable by `icapd`, `/etc/network/interfaces` `0644` (hash `400d881a…`), unauth factory reset 401. |
| `02-package-install.txt`, `02c-postinstall-state.txt` | New package installed; postinst completed; all units active and pre-reset state (`setupRequired=false`, `FAMLFT`, SSL enabled, truststore hash unchanged) intact; factory reset endpoint still rejects missing token. |
| `03-factoryreset-trigger.txt` | Real admin API trigger with valid `ADMINCONSOLE` token and `X-Forwarded-For: 10.0.2.50` → HTTP 200 in 0.008 s; unit powered off after 19 s. |
| `04-reset-serial.log` | Serial console shows `*** STARTING EBLOCKER FACTORY RESET ***` and `*** RESET DONE. Shutting down... ***` (F7). |
| `05-postreset-firstboot-probe.txt`, `05b-postreset-firstboot-logs.txt` | First boot (`367be1d8…`): all 10 units active, 0 failed, `icapserver`/`squid` `nrestarts=0`, `/setup/` HTTP 200; `setupRequired=true`; registration `NEW`/`NONE`; `ssl/status=false`; `passwordRequired=false`; Redis 1007 keys, no password/epoch/product; `/etc/resolv.conf` `0644 root:root`, readable by `icapd`, `nameserver 127.0.0.1`; `/etc/network/interfaces` `0644`, factory template hash `b0b4f838…`; `registration-truststore.jks` preserved with identical SHA-256 `d70ffc4f…`; `squid-eblocker.conf` generated; `resolv.conf` permission-error count 0, `IndexOutOfBounds` count 0, `KeystoreSecrets` error count 0. |
| `06-stop-first-reboot.txt`, `06-second-reboot-probe.txt`, `06b-second-reboot-logs.txt` | Real second reboot (`bed2d56f…`): all 10 units active, 0 failed, `squid` starts directly without error, `/setup/` HTTP 200, `setupRequired=true`, registration `NEW`, `ssl/status=false`, `passwordRequired=false`, `/etc/resolv.conf` `0644` readable, truststore hash unchanged, `squid-eblocker.conf` present, no resolv/IndexOutOfBounds/KeystoreSecrets errors. |
| `scripts/` | Sanitized probe/trigger/collect helpers used to drive the guest API (no tokens or secrets stored). |

Note: on first boot after reset, Squid briefly fails before the network state
machine has generated `squid.conf` (stale `/etc/squid/squid.conf` still points
at the removed certificates), then `squid_reconfigure` writes the new no-SSL
config and starts Squid ~10 s later; the service ends active with 0 failed
units and `squid-eblocker.conf` present. On the following reboot Squid starts
directly. This transient is the pre-existing order-of-startup behaviour noted
in `VM_LIFECYCLE_VERIFICATION.md` §5.3 and is not a crash loop. With SSL
disabled after factory reset, no CA/server keystore is created until SSL is
configured; the preserved registration truststore allows startup and the
regenerable SSL files are removed as intended.

Cleanup: the lab VM was stopped, its overlay and
`/var/lib/eblocker-vm/labs/lifecycle-fix` were removed, and the evidence
directory was kept. The main `eblocker-vm` and `eblocker-test-device` were not
modified or stopped.

## 4. Findings handled by later integration strands

> **Final status:** the findings below were outside this lifecycle fix track
> at the time; they are now fixed: F3/F5/F6 in `VM_BACKUP_SECURITY_FIXES.md`
> (ADR-0015), F4 and backup v7/AES-GCM in ADR-0017, and cloud-free local
> license/local APT in ADR-0016. The original descriptions are preserved.

The following findings from `VM_LIFECYCLE_VERIFICATION.md` were outside this
fix and remained documented there without code changes in this track:
* **F3:** configuration backups are unsigned; tampered plaintext entries
  verify/import without warning.
* **F4:** restoring a backup exported without an admin password keeps a
  current password and does not advance the token revocation epoch.
* **F5:** backup API error handling/status codes (500s, empty password
  accepted, `passwordRequired` flag).
* **F6:** password reset/enable/disable HTTP 500 for unknown device/session
  IP (restore clears device IPs).
