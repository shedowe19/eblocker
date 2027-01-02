# Developer Mode and License Service

Developer Mode lets a maintainer unlock root access, SSH, a browser web
console, debug logging, live logs, service restarts, certificate management
and diagnostic tools on an eBlockerOS device without rebuilding or modifying
the image. It is activated online with a rotating key shown by a small
license service on the APT server host and stays unlocked on the device
afterwards (offline, across reboots and package updates) via a signed,
device-bound activation token.

The standard local license (`FAMLFT`, features `WOL, BAS, PRO, FAM`) is
unchanged and independent of the license service. The service does not track
devices, receive heartbeats or keep device statistics, and there is no
server-side deactivation or lock state.

Developer Mode and the license service were released in eBlockerOS
**4.6.11** (tag `v4.6.11` → merge `204299e7`, GitHub Release ID `504918617`,
42 assets, APT sync 505 checks OK), included unchanged in **4.6.12** (tag
`v4.6.12` object `5f4749ae…` → merge `e475fbdb`, GitHub Release ID
`505019748`, 42 assets, APT sync 505 checks OK), retained unchanged in the
**4.6.13 release** (tag `v4.6.13` object `d7849c74…` → merge `1b4644b5`,
Release ID `505189937`, 42 assets, APT sync 505 checks OK, VM106 61/65 with
DEFECT-1 device export fixed in 4.6.14; CalimerO76 backlog PRs
#65/#67/#69/#70/#72/#74, no new 4.6.13 VM/RPi images) and in the **4.6.14
hotfix release** (tag `v4.6.14` object `55d1fb47…` → merge `f033ec54`,
Release ID `505269868`, 42 assets, APT sync 505 checks OK, PR #78 device
export fix, no new 4.6.14 images; published snapshot). The 4.6.13/4.6.14
releases keep the guard/posture unchanged: both shadow root fields `!`, root
L, SSH off/port 22 closed, developer inactive/default `serverUrl`, 19/19
protected routes 403, UI License card inactive/no Developer nav (VM106
Guard/Posture/License 8/8 in both runs). Final VM106 live
verification with the published 4.6.11 packages passed **72/72 checks**
(historical), and with the released 4.6.12 packages passed **63/63 PASS, 0
FAIL** (Before-Baseline & APT Upgrade/Reboot 13/13: 5 upgrades, 0
new/removed; Default Posture & License Domain 8/8: both shadow root fields
exactly `!`, root L, SSH disabled/stopped/port 22 closed, 19/19 protected
routes 403, default domain URL with system CA `verify=0`, UI License card
inactive/no Developer nav; Tamper Test Inactive 3/3; Fail-Closed Token Cases
4/4; Active Positive Test & Deactivation Hash Removal 7/7: token
byte-identical across reboot, root P/SSH kept, deactivation removes
token/debug/SSH/keys and locks root via hash-removing helper; UI
4.6.12/Message Center/Core Smoke 11/11; Functional Regression 9/9; Final
Cleanup & Verification 8/8: final boot
`60f5994d-3be9-4197-9e06-677876d2e38d`, dpkg-list SHA `b124b18d…624f`,
counts 16/18/8/19/14/7, Corefile `4ed8ecaa…44f8` and `/etc/hosts`
`5c2f3d2b…0616` byte-identical, 0 failed units, 10 core services
`NRestarts=0`, 0 App/Journal ERROR; defects none). The 4.6.12 boot-time
guard (PR #62, merge `750bec2c`, commit `3548c364`) and the HaGeZi mirror
hotfix (PR #66) / lists cleanup (PR #68) are included; prep guard live
verification with dev build `4.6.11~dev20261231` passed **33/33 PASS, 0
FAIL** with exact rollback to 4.6.11. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-apt,vm106-final,docs-final}/REPORT.md`,
`/var/lib/eblocker-vm/evidence/4.6.11/{prep,vm106-final}/REPORT.md` and
`/var/lib/eblocker-vm/evidence/developer-startup-guard/vm106/REPORT.md`.
No new 4.6.12 VM/RPi images (latest VM 4.6.4, latest RPi 4.6.8; Pi
off/not on site).

The **4.7.0 release preparation** (`release/4.7.0`, base main `ee5e71ae`,
version bump `4.6.14` → `4.7.0`, 2027-01-02; published snapshot remains
`v4.6.14` until release) adds the Developer Mode features described in this
document: Tor strict mode toggle and Doctor Tor view/probes, Doctor tool
workspace and temporary device analysis, Developer statistics hub, WireGuard
server/provider/authorization, diagnostics privacy profiles and v7 backup of
SSL exceptions/WireGuard state. **No new 4.7.0 VM/RPi images** (latest VM
4.6.4, latest RPi 4.6.8; Pi off/not on site); no tag, GitHub Release or APT
sync in preparation; configuration reference 457 keys (no new key in the
final hardening follow-ups). Prep checks: Maven 4682 icapserver tests (0
failures/errors, 7 skipped) + 86 certificate-validator + baseconfig 0; UI
Vitest 105 files / 1382 tests; VM106 follow-up live QA PASS with exact
released 4.6.14 baseline restored. Evidence:
`/var/lib/eblocker-vm/evidence/4.7.0/prep/`,
`/var/lib/eblocker-vm/evidence/qa-followups-final-vm106/REPORT.md`.

## Components

| Component | Location | Purpose |
| --- | --- | --- |
| License service | `tools/license-server/` (Go), container `eblocker-license-server` on the APT host `10.0.17.83`, host port `18091` | Holds the standard license, shows the rotating developer key on an admin page, validates activation keys and signs device-bound tokens |
| Reverse proxy | ShieldPM LXC `104` (`10.0.17.138`) | Exposes the service under `/license/` on the existing TLS vhosts |
| Device backend | `eblocker-icapserver` (`DeveloperModeService`, `DeveloperPrivilegedService`, `DeveloperControllerImpl`, `DeveloperConsoleService`) | Activation client, token verification/persistence, privileged helper calls, REST API and WebSocket console |
| Privileged helpers | `eblocker-icapserver/src/main/package/scripts/developer_*` | Allowlisted root helpers invoked through `/opt/eblocker-network/bin/script_wrapper` |
| Boot-time guard | `eblocker-icapserver/src/main/package/scripts/developer_boot_guard`, `developer_shadow_lock`, `eblocker-developer-guard.service` | Runs as root on every boot before SSH, verifies `activation.json` offline and locks root/SSH fail-closed when Developer Mode is not validly activated |
| Settings UI | `eblocker-ui/src-vue/settings` | Developer Mode card on the License page, Developer page tabs and xterm.js web console |
| Public signing key | `eblocker-icapserver/src/main/resources/developer/developer-signing-public.pem`; packaged root-owned copy `/opt/eblocker-icap/scripts/developer-signing-public.pem` (`0644 root:root`) | Verifies activation tokens offline on the device (Java backend and boot guard) |

## License service on the APT server

The service runs next to `eblocker-apt-server` in its own container with its
own state directory. See [`tools/license-server/README.md`](../tools/license-server/README.md)
for the full service reference.

### Container and state

* Container: `eblocker-license-server` (image `eblocker-license-server:local`,
  restart policy `unless-stopped`, `--read-only`, `--cap-drop=ALL`,
  `--security-opt no-new-privileges:true`, tmpfs `/tmp`, non-root UID/GID
  `10001` from the image). Only the bind-mounted state directory is writable.
* Host port: `10.0.17.83:18091` -> container `:8080`; not intended for direct
  LAN access. Only ShieldPM (`10.0.17.138`) and local health checks reach it.
* Trusted proxy: `--trusted-proxies 10.0.17.138` (`X-Real-IP` /
  `X-Forwarded-For` are only honored from trusted peers, otherwise the socket
  address is used for rate limiting).
* Health check: `GET /license/healthz` -> `200 {"status":"ok"}` inside the
  container; external `https://apt-eblocker.clawsucht.eu/license/healthz`,
  from the host `curl -fsS http://10.0.17.83:18091/license/healthz`.
* State directory: `/var/lib/eblocker-license/` (`0700`, owned by container
  UID/GID `10001`, mounted at the same path):
  * `config.json` (`0600`): bcrypt admin password hash, base64 32-byte
    rotation secret, standard license record (`FAMLFT`, name, features
    `WOL,BAS,PRO,FAM`) and `rotationSeconds` (default `60`).
  * `keys/developer-signing.key` (`0600` in `0700` dir): 32-byte Ed25519
    signing key seed. It never leaves the host/backups and must never be
    committed.
  * `developer-signing-public.pem` (`0600`): PKIX SPKI PEM public key used to
    copy the production public key into the repository.

### Initial setup and operation

Run on the APT host (`10.0.17.83`) as root:

```bash
# Recommended: read the admin password from stdin; nothing is printed.
sudo bash tools/license-server/setup-server.sh --init --admin-password-stdin < /path/to/password-file

# Alternative: generate a random admin password and print it exactly once.
sudo bash tools/license-server/setup-server.sh --init
```

`setup-server.sh` builds the image, installs and applies the persistent host
firewall rules fail-closed, creates the state directory and state files when
absent (an existing config or signing key is never overwritten; re-running
with `--init` keeps existing state), and starts/replaces the hardened
container. The script requires `iptables` with the `DOCKER-USER` chain and a
running systemd; it exits non-zero instead of leaving a freshly started
container without the firewall rules. Running it without `--init` refuses to
start when `config.json` or `keys/developer-signing.key` is missing, so a
lost key is never regenerated silently.

### Admin page and key rotation

* External URL (canonical, same domain as APT updates):
  `https://apt-eblocker.clawsucht.eu/license/` redirects (`302`) to
  `https://apt-eblocker.clawsucht.eu/license/admin`
* Health (external): `https://apt-eblocker.clawsucht.eu/license/healthz`
* LAN URL (internal test/diagnostic fallback only):
  `https://10.0.17.138/license/admin`
* Login form: user `admin` and the admin password (bcrypt verified). Sessions
  use an `HttpOnly; Secure; SameSite=Strict` cookie with a random 32-byte
  session id, in-memory idle expiry and login rate limiting (5 failures per
  5 minutes per client IP).
* The page shows the current 8-character developer key large with a countdown
  to the next rotation, the previous key small (grace window) and the stored
  standard license. It loads no external assets. `GET /license/admin/api/current-key`
  behind the session returns `key`, `previousKey`, `validUntil`,
  `rotationSeconds` and `standardLicense`, so the page rolls over without a
  reload. There is no device list, no statistics and no deactivation control.

Developer keys are derived as `HMAC-SHA256(rotationSecret, timeStep)` truncated
to 8 characters from the unambiguous alphabet
`ABCDEFGHJKLMNPQRSTUVWXYZ23456789`, where `timeStep = floor(unixTime /
rotationSeconds)`. The service accepts the current and previous time step
(so a key is valid for at most about two rotation periods, i.e. <= 120 s with
the default 60 s) and compares in constant time. Failed attempts and
activations are rate-limited per client IP (10 failures per 5 minutes). Keys
and tokens are never logged.

### Activation API

`POST /license/api/v1/developer/activate` with JSON:

```json
{"key":"ABCD2345","deviceId":"<device-id>","deviceName":"eblocker-vm","appVersion":"4.7.0.20270102000000"}
```

Success returns `200 {"token":"eb1.<base64url(payload)>.<base64url(sig)>"}`.
Errors:

| HTTP status | JSON `error` | Meaning |
| --- | --- | --- |
| `400` | `invalid_request` | Malformed body, missing key or invalid device id (UUID or 64-character SHA-256 hex device id) |
| `400` | `invalid_key` | Key not valid for the current/previous rotation step |
| `429` | `rate_limited` | Too many failures from the client IP |
| `503` | `internal_error` | Internal signing/random failure |

Token payload: `{v:1, kid:"1", deviceId:<device-id>, iat:<unix>, jti:<random>}`.
The signature is Ed25519 over `"eb1." + base64url(payload)`. Tokens have no
expiry: an activated device stays activated until it is deactivated locally or
factory-reset.

### Reverse proxy and firewall

External routing uses the same path as APT updates: public DNS
`apt-eblocker.clawsucht.eu` (public IP `37.221.92.10`) -> OPNsense/port 443
-> ShieldPM `10.0.17.138` -> `10.0.17.83:18091`. On the Proxmox host, add
`location /license/` to the TLS vhosts for `10.0.17.138` and
`apt-eblocker.clawsucht.eu` (no path rewrite, proxying to
`http://10.0.17.83:18091`):

```bash
bash workflows/proxmox/configure-shieldpm-license.sh
```

The script runs inside ShieldPM (default CT `104`) through `pct exec`, backs
up affected vhost files under `/root/shieldpm-license-backup-*`, inserts the
location block only into TLS (443/ssl) server blocks, keeps existing blocks
idempotently, runs `nginx -t`, restores backups on failure and reloads nginx
only on success. Plain HTTP redirect blocks are skipped; the script fails if
no matching TLS server block exists. Environment overrides: `SHIELDPM_CT`,
`LICENSE_BACKEND`, `LICENSE_LAN_IP`, `LICENSE_HOSTNAME`; see
[`workflows/proxmox/README.md`](../workflows/proxmox/README.md).

Internal test note: where OPNsense does not resolve or hairpin
`apt-eblocker.clawsucht.eu` internally, temporarily add
`10.0.17.138 apt-eblocker.clawsucht.eu` to `/etc/hosts` on the test device,
run the tests against the domain default
(`https://apt-eblocker.clawsucht.eu/license/`), and restore `/etc/hosts`
afterwards.

The license container is never exposed directly to the internet; ShieldPM
serves HTTPS with the existing CA-signed certificate. `setup-server.sh`
installs an idempotent firewall script
`/usr/local/lib/eblocker-license/firewall.sh` and the systemd unit
`eblocker-license-firewall.service` (`Type=oneshot`, `RemainAfterExit=yes`,
`After=/Wants=docker.service`, waits up to 20 s for `DOCKER-USER`, runs the
script). The unit is enabled and applied/verified **before** the container is
started and re-applied automatically after host reboots. The rules match on
original destination port `18091` and allow only `10.0.17.138/32`, then drop
all other sources:

```bash
iptables -I DOCKER-USER 1 -p tcp -m conntrack --ctorigdstport 18091 --ctdir ORIGINAL -s 10.0.17.138/32 -j RETURN
iptables -I DOCKER-USER 2 -p tcp -m conntrack --ctorigdstport 18091 --ctdir ORIGINAL -j DROP
```

The script re-checks the rules in order and replaces them when they are
missing or wrong. If `iptables` or `DOCKER-USER` is unavailable, or applying or
verifying the rules fails, `setup-server.sh` aborts (non-zero) instead of
starting the container. Loopback health checks are unaffected. Manual
re-apply and verification:

```bash
sudo systemctl restart eblocker-license-firewall.service
sudo /usr/local/lib/eblocker-license/firewall.sh
sudo iptables -S DOCKER-USER | grep 18091
systemctl is-enabled eblocker-license-firewall.service
systemctl is-active eblocker-license-firewall.service
```

### Signing key custody and rotation

* The production keypair is generated once on the APT host by
  `setup-server.sh --init`. Only its public key is committed, as
  `eblocker-icapserver/src/main/resources/developer/developer-signing-public.pem`,
  and ships with the eBlockerOS release that verifies tokens.
* The private key stays only under `/var/lib/eblocker-license/keys/` (and in
  encrypted root-only backups). Never commit it, copy it into the repository
  or log it.
* Future signing-key rotation adds a new `kid` and an additional embedded
  public key in a later release; existing `kid`s stay accepted so old device
  tokens remain valid. Because verification is offline, losing the private
  key only prevents issuing new tokens until a new keypair is generated and a
  release with its public key ships; existing device tokens keep working.
* The rotation secret in `config.json` is independent of the signing key and
  only controls the 8-character developer keys.

### Backup and restore

Back up the complete state directory as root, preserving permissions:

```bash
sudo tar -C /var/lib -czf /root/eblocker-license-backup.tar.gz eblocker-license
```

Store the backup encrypted and root-only: it contains the private signing
key, rotation secret and admin password hash. Restore with
`sudo tar -C /var/lib -xzf ...`, then start the container with
`sudo bash tools/license-server/setup-server.sh` (without `--init`; missing
state is never silently regenerated).

## Activation and token persistence on the device

1. Open the eBlocker settings app, License page, and use the **Developer
   Mode** card. Enter the current rotating key from the license service admin
   page (uppercase, trimmed) and press **Activate**.
2. The device POSTs `{key, deviceId, deviceName, appVersion}` to
   `<developer.license.server.url>/api/v1/developer/activate` using the JVM
   default truststore (system CA store, which includes the eBlocker APT LAN CA
   on VM images) with TLS hostname verification. Timeouts are fixed at 5 s
   connect / 10 s request; no key or token is logged.
3. On success the device verifies the Ed25519 signature against its embedded
   public key(s) and checks that the token `deviceId` matches its own
   `DeviceRegistrationProperties.getDeviceId()`, then atomically stores the
   activation in `/opt/eblocker-icap/developer/activation.json` (`0600`,
   directory `0700`; survives package updates).
4. From then on verification is offline: reboots, updates and an unreachable
   license server do not revoke activation, and the rotating key may keep
   changing. Invalid or mismatched stored tokens are ignored and removed with
   the full teardown below.
5. Stable error codes shown by the UI/API: `invalid_key`, `rate_limited`,
   `server_unreachable`, `server_error`, `invalid_response`.
6. **Deactivate** (confirmation required) removes the token and performs the
   full teardown: disables SSH and stops/disables `ssh.service`/`ssh.socket`,
   removes the root password hash and locks root, removes authorized keys,
   turns off all debug switches and reverts debug drop-ins, and terminates
   open web console PTYs.

### Configuration keys

Both keys are in `eblocker-icapserver/src/main/resources/configuration.properties`
and the generated [`configuration-reference.md`](configuration-reference.md):

| Key | Default | Purpose |
| --- | --- | --- |
| `developer.license.server.url` | `https://apt-eblocker.clawsucht.eu/license` | Base URL of the license service (no trailing slash) |
| `developer.mode.state.dir` | `/opt/eblocker-icap/developer` | Directory for `activation.json` and debug state (`debug.json`) |

The domain default is canonical and stays unchanged for production and
normal VM/test setups (same external domain as APT updates). Where OPNsense
does not resolve or hairpin `apt-eblocker.clawsucht.eu` internally, add the
ShieldPM address temporarily to `/etc/hosts` on the test device and restore
it afterwards:

```text
10.0.17.138 apt-eblocker.clawsucht.eu
```

Overriding `developer.license.server.url` in
`/opt/eblocker-icap/conf/configuration.properties` to the LAN IP is only a
last-resort isolated LAN diagnostic, not for normal VM or test setups:

```properties
developer.license.server.url = https://10.0.17.138/license
```

The package ships the empty state directory `/opt/eblocker-icap/developer`
(`0700 icapd:icapd`) and `/lib/tmpfiles.d/eblocker-developer.conf`, so the
directory is also recreated at boot after a factory reset removes it.

## Boot-time guard

The boot-time guard is part of the 4.6.12 release (PR #62, merge
`750bec2c`, commit `3548c364`; prep live VM106 verification **33/33 PASS**
with exact rollback to 4.6.11; final VM106 live verification with released
4.6.12 packages **63/63 PASS**, including default shadow root fields `!`,
tamper lockdown, fail-closed cases, active positive across reboot and
deactivation hash removal; retained unchanged in 4.6.13 and 4.6.14 releases,
VM106 Guard/Posture/License 8/8 in both, no new 4.6.13/4.6.14 images; evidence
`/var/lib/eblocker-vm/evidence/developer-startup-guard/vm106/REPORT.md`,
`/var/lib/eblocker-vm/evidence/4.6.12/prep/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.6.12/vm106-final/REPORT.md`).

`eblocker-developer-guard.service` runs `/opt/eblocker-icap/scripts/developer_boot_guard`
as root on every boot, completely independent of the Java `icapserver` process
and without any network or license-server dependency:

* **Ordering:** the unit is a `Type=oneshot` with `DefaultDependencies=no`,
  `After=local-fs.target systemd-remount-fs.service` (so `/etc`, `/root` and
  `/opt` are writable) and `Before=sysinit.target ssh.service ssh.socket`,
  `WantedBy=sysinit.target`. It therefore completes before `ssh.service` or
  `ssh.socket` can start, even if someone manually enabled SSH while Developer
  Mode was inactive. It runs outside the `icapserver.service` sandbox.
* **Offline verification:** it reads `/opt/eblocker-icap/developer/activation.json`
  (honoring a valid absolute `developer.mode.state.dir` or
  `registration.properties` override in `/opt/eblocker-icap/conf/configuration.properties`),
  requires a JSON object with a non-blank `token` string and integral
  `activatedAt`, and checks the token with the same rules as
  `DeveloperTokenVerifier`: `eb1.<raw-base64url(payload)>.<raw-base64url(signature)>`
  with canonical unpadded URL-safe base64, JSON payload (`v`=1, `kid`=`1`,
  non-empty `jti`, integral `iat` when present), 64-byte Ed25519 signature
  verified with `openssl pkeyutl -verify -rawin` over the ASCII string
  `eb1.<payload>` using the root-owned public key file
  `/opt/eblocker-icap/scripts/developer-signing-public.pem`, and a `deviceId`
  claim exactly equal to the `deviceId` property in
  `/opt/eblocker-icap/registration/registration.properties` (the same file and
  property read by `DeviceRegistrationProperties.getDeviceId()`). Tokens do
  not expire.
* **Failure closed:** a missing, unreadable, malformed or non-regular
  activation file, malformed JSON/claims, missing or invalid `deviceId`,
  unknown `kid`, bad signature, wrong device, missing public key, or missing
  `python3`/`openssl` verification tools all count as inactive and trigger the
  lockdown. Missing state never silently permits access.
* **Lockdown (only when not validly activated):**
  * Root password hash is actually removed: `developer_shadow_lock` rewrites
    the root password field to `!` atomically in `/etc/shadow` and in the
    `/etc/shadow-` backup (if present), preserving owner and mode of both
    files and leaving all other accounts untouched. This is not a `!` prefix
    in front of a retained hash.
  * Root SSH keys `/root/.ssh/authorized_keys` and `authorized_keys2` are
    removed.
  * Developer SSH is removed: `/etc/ssh/sshd_config.d/10-eblocker-developer.conf`,
    `/etc/ssh/eblocker-developer/authorized_keys` (and `authorized_keys2`)
    and the empty developer directory are deleted.
  * SSH units are stopped and disabled with
    `systemctl disable --now ssh.service ssh.socket`; enable symlinks under
    `/etc/systemd/system/*.wants/` for `ssh.service`/`ssh.socket`/`sshd.service`
    and unit links in `/etc/systemd/system/` are removed as a direct fallback.
    Combined with the boot ordering, no `sshd` listener or port 22 comes up.
  * The guard exits `0` after a successful lockdown (or valid-token no-op) and
    non-zero only if enforcement itself failed, so failures are visible as a
    failed unit in `systemctl --failed`/journal.
* **Valid activation:** if the token is valid for this device, the guard
  changes nothing: the configured root password, SSH toggle, drop-in and
  authorized keys remain as set on the Developer page.
* **Packaging:** the unit is shipped in `eblocker-icapserver` under
  `/lib/systemd/system/` and enabled by both `eblocker-icapserver.postinst`
  and `eblocker-baseconfig.postinst` (and disabled by `postrm`). The
  `eblocker-baseconfig.postinst` SSH-disable logic is unchanged and does not
  disable the guard.
* **Scope:** the guard runs at boot (and whenever the unit is started, e.g.
  `systemctl start eblocker-developer-guard.service`). Manually enabling or
  starting SSH as root after boot while Developer Mode is inactive is not
  intercepted until the next boot; there is no runtime file watcher.

The same hash-removing `developer_shadow_lock` is used by
`developer_root_lock` for Java teardown, factory reset and the guard. Inside
the `icapserver.service` sandbox `developer_root_lock` runs it in a transient
`systemd-run --wait` unit outside the sandbox (direct fallback in systemd-less
image-build contexts); the guard calls it directly as root.

## Developer features (only while active)

All `/api/adminconsole/developer/*` routes except `status` and `activate`
return `403` while Developer Mode is inactive, and no privileged state stays
active after deactivation, invalid/mismatched token startup or factory reset.

### P0/P0.5 diagnostic foundation backend (F1/F2/F3, #97)

The shared diagnostic/statistics/device-analysis foundation from the
2026-12-31 design is available under `/api/adminconsole/diagnostic-tools/*`
(admin console JWT). P0 ships the context helper, run lifecycle, registry
descriptors, bounded markers/audit and strict HTTP endpoints; P0.5 adds the
bounded, metadata-only `DeviceEventRecorder` (F2), icapserver hooks and the
ordered events API. Tool execution/UI (hub UI, Tor probes, device-analysis
timeline/exceptions) follows in P1–P4.

* **F1 context helper (`AnalysisWindow` / `AnalysisContext`):** request
  contract `{range:{from,to,preset}, compare, unit, deviceId, marker?}` and
  legacy flat query `preset|from|to|compare|unit|deviceId|markerAt|markerLabel`.
  Presets `15m|1h|6h|24h|7d` or custom ISO `from`/`to`; comparisons
  `none|previous|sameTimeYesterday|sameTimeLastWeek` (default `previous`);
  units `auto|minute|hour|day` with `bucketSeconds >= range/240` for `auto`.
  Ranges clamp to `captureStart`/now and reject empty/clamped-away windows;
  `deviceId` omitted/`all` or one existing device; `marker` is accepted,
  validated (ISO time within capture start..now, label ≤200 chars, no control
  characters) and not used before #99. Echo fields: `from`, `to`,
  `compareFrom`, `compareTo`, `bucketSeconds`, `timezone`, `deviceId`,
  `captureStart`, `bootTime`, `scope`, `sources:[{id,status,reason,captureStart}]`.
  `captureStart = now - analysis.retention.seconds` (default 7 days);
  `bootTime` comes from `/proc/uptime` with JVM start fallback; `timezone`
  comes from the configured server `SettingsService.getTimeZone()`
  (`Europe/Berlin` default; UTC fallback when the configured zone is null or
  invalid). `resolveSinceBoot()` returns a
  `scope=sinceBoot` reference context (`from=bootTime`, no comparison) for
  the separate since-boot blocks. All calculations use an injected `Clock`.
* **F3 registry:** `DiagnosticToolRegistry` exposes 11 descriptors matching
  the design §#98 inventory (P0 descriptors only, no execution wiring yet):
  `DOCTOR_DIAGNOSIS`, `PING`, `TRACEROUTE`, `DNS_QUERY`, `SYSTEM_INFO`,
  `DIAGNOSTICS_REPORT`, `MANUAL_RECORDING`, `PF_DOMAIN_RECORDING`,
  `SSL_ERROR_RECORDING`, `TOR_PROBE` (30 s) and `DEVICE_ANALYSIS` (30 min max,
  10 min default). `DEVICE_ANALYSIS`/`TOR_PROBE`/ping/traceroute/DNS
  query/system info are `DEVELOPER_MODE`-gated; everyone tools are allowed
  for admins. Descriptors expose i18n keys, `deviceRequired`,
  `contextFields`, `gating`, `maxDurationSeconds`, `defaultDurationSeconds`,
  `resultType`, `cancelSupported`. The descriptor i18n keys
  (`adminconsole.diagnostics.tools.*`) are consumed/added in the later UI
  phase.
* **F3 runs:** `PENDING → RUNNING → COMPLETED|FAILED|CANCELLED|EXPIRED|INTERRUPTED`;
  ids `run-` + 24 hex; model fields `deviceId`, `startedAt`, `endsAt`,
  `maxDuration`, `finishedAt`, `progress {events,dropped}`, `context`
  (F1 echo), `origin {view,url}`, `expiresAt`, `error`, `result` (placeholder
  null in P0). Every run is bounded by tool `maxDuration`/`defaultDuration`,
  optional `params.durationSeconds` (1..tool max). At most 2 concurrent
  active runs (`analysis.run.maxConcurrent`), one `DEVICE_ANALYSIS` per
  device and one `MANUAL_RECORDING` at a time; conflicts return HTTP 409
  `{error, activeRunId, reason}` with no queue. `GET /runs?active=true|false&limit=1..100`
  returns `{active,recent}`. `POST /runs` accepts
  `{tool,deviceId?,params?,origin?}`; `params` allows
  `preset|from|to|compare|unit|markerAt|markerLabel|durationSeconds`.
  `GET /runs/{id}`, `POST /runs/{id}/end` (idempotent on `COMPLETED`) and
  `POST /runs/{id}/cancel` (idempotent on `CANCELLED`) operate on persisted
  runs; active runs past `endsAt` are lazily expired at every accessor
  (`GET /runs/{id}`, `GET /runs`, `GET/POST /runs/{id}/markers`,
  `GET /runs/{id}/events`, `end`, `cancel`) as well as by the scheduled sweep every
  `analysis.run.maintenanceIntervalSeconds` (30 s default); runs past their
  `expiresAt` TTL return 404 and are removed on every access path even if
  Redis still holds the key. `end`/`cancel` on a due active run first expire
  it (409 `invalidState`); expired/completed runs keep results until
  `expiresAt`; startup marks active `PENDING`/`RUNNING` runs `INTERRUPTED`.
  P0 initially shipped lifecycle placeholders for tool execution. Since
  P2 (see below, #98) `PING`, `TRACEROUTE`, `DNS_QUERY`, `SYSTEM_INFO`,
  `DOCTOR_DIAGNOSIS`, `DIAGNOSTICS_REPORT`, `MANUAL_RECORDING`,
  `PF_DOMAIN_RECORDING` and `SSL_ERROR_RECORDING` have real execution/state
  backing with results; since P3 (see below, #92) `TOR_PROBE` is real too.
  `DEVICE_ANALYSIS` (#99) is a real tool run in the P4 section below (pre-
  roll capture/preparing included). For `DEVICE_ANALYSIS` the start is
  two-phase when its runner implements `PreparableDiagnosticToolRunner`
  (production `DeviceAnalysisService`): the run is created `PENDING` with
  additive `createdAt`, device capture/pre-roll is armed, and the run becomes
  `RUNNING` only when the runner completes capture preparation via
  `PreparationControl.complete()` (asynchronously on an executor in
  production). `startedAt` is set at the `RUNNING` transition,
  `endsAt = createdAt + requested duration` (preparing counts against the
  requested 5/10/15/30 min duration, total active time ≤30 min; while
  `PENDING`, `startedAt` is null), and the preparing phase is bounded by
  `min(requested duration, analysis.run.preRollSeconds)`; preparation
  failure or timeout marks `FAILED` (`adminconsole.diagnostics.error.runFailed`
  or `...error.timeout`) and releases pre-roll state. `endRun` on a `PENDING`
  run is accepted (`COMPLETED`, honest empty result: `startedAt:null`,
  `eventCount:0`, `preRollEventCount:0`, honest `preRollDropped`), cancels
  the preparing handoff and releases pre-roll so a late preparation callback
  is a no-op (`cancelRun` remains `CANCELLED`). Preparing is the short async
  capture-arming handoff (typically only milliseconds in production;
  deterministic tests/runners can hold it), not a guaranteed 2-minute capture
  before start. Runs without a preparable runner keep the synchronous
  `PENDING → RUNNING` start.
* **Markers and audit:** `POST /runs/{id}/markers` `{at?,label?}` and
  `GET /runs/{id}/markers` return `{run,markers}`; markers are stored in
  Redis `analysis:run:{id}:markers` (≤ `analysis.run.maxMarkers`, default
  20, hard cap 100), expire with the run, and accept retroactive timestamps
  inside the run (plus the configured 2 min pre-roll for `DEVICE_ANALYSIS`
  only; default label null, ≤200 chars, no control characters). Marker labels
  are admin-entered free text stored in run metadata under the run TTL (never
  in audit/logs); operators should not enter sensitive content. The 21st
  marker returns 409 `adminconsole.diagnostics.error.markerLimit`. Audit is
  written both to the `AUDIT` logger and a bounded Redis list
  `analysis:audit` (`analysis.audit.maxEntries` default 200, hard cap 1000;
  `analysis.audit.ttlSeconds` default 24 h, max 7 days) with actions
  `START|END|CANCEL|MARKER|PROBE|FAILED|EXPIRE|INTERRUPT`, timestamp, run
  id, tool, device id and admin actor refs. The admin-console JWT carries no
  user/session claim and device sessions are never used as admin identities,
  so admin-console requests record `adminUser=admin`, `adminSession=adminconsole`.
  `GET /audit?limit=1..500` returns `{entries:[…]}` newest first when
  Developer Mode is active. Audit records never contain params, marker
  labels, origin URLs, domains, content or client IP.
* **Gating matrix:** all routes need admin console JWT (`401` otherwise).
  `GET /tools` is admin-only; `GET /runs`, `GET /runs/{id}`, `GET markers`,
  `GET events`, `POST end/cancel/markers` are admin-only with per-tool enforcement
  (`DEVELOPER_MODE` tool runs return `403 adminconsole.developer.error.inactive`
  when Developer Mode is inactive; everyone-tool runs stay readable/
  controllable; list filters developer-tool runs while inactive).
  `POST /runs` enforces the same per-tool gating before creating a run;
  everyone tools start without Developer Mode. Per-tool gating is re-checked
  under the same service lock as run creation/persistence and Developer Mode
  deactivation cleanup, so a start racing with deactivation cannot leave a
  run or START audit behind; run accessors/list filtering fail closed and
  corrupt unknown-tool runs are only accessible while Developer Mode is
  active. `GET /audit` requires active Developer Mode and re-checks it under
  the service lock. Inactive Developer Mode returns
  `403 adminconsole.developer.error.inactive`; unknown tool/run `404`;
  invalid body/params/context/device/origin `400`; conflicts/limit `409`;
  oversized bodies >64 KiB `413 adminconsole.diagnostics.error.bodyTooLarge`.
  Mutations are POST only; JSON bodies are strict objects with typed fields,
  trailing-token detection, duplicate-key rejection, unknown top-level/origin/
  marker field rejection and stable error keys — malformed, wrong-type,
  trailing-token, duplicate-key or unknown-field bodies never produce a 500
  or raw Jackson text. `origin.url`/`returnTo` must be relative (no scheme,
  host, protocol-relative `//`, backslash, control chars or `..`, ≤2048) and
  origin query keys are allowlisted to view/context parameters (`tab`, `view`,
  `tool`, `subtab`, `returnTo`, `origin`, `preset`, `from`, `to`, `compare`,
  `unit`, `deviceId`, `markerAt`, `markerLabel`) with validated context values.
* **Storage/cleanup:** Redis keys `analysis:run:{id}` (JSON + TTL at
  `expiresAt`), index set `analysis:runs`, marker list
  `analysis:run:{id}:markers`, bounded event list
  `analysis:run:{id}:events` (F2; cleaned with the run) and audit list
  `analysis:audit`. Finished-run TTL is `analysis.run.ttlSeconds` (default
  3600 s, clamped max 24 h); active run metadata expires at
  `endsAt + TTL` and is refreshed at finish/expiry; marker/event sub-key TTLs
  are synced when run metadata is saved. Developer Mode deactivation
  cancels active runs, runs `onCancel` for runners, then deletes all
  `analysis:*` keys (including markers, events and audit) under the same
  service lock used by start/accessors, and never touches unrelated Redis
  keys; factory reset stops Redis and wipes `/var/lib/redis/*` (all keys
  including `analysis:*`). Params, run ids (`^run-[0-9a-f]{24}$`) and markers
  are bounded.

#### P0.5 device event recorder and events API (F2, #97)

`DeviceEventRecorder` (`common.recorder`) records **metadata only** for active
`DEVICE_ANALYSIS` runs. Event schema v1 is immutable and versioned (`v: 1`)
with allowlisted fields only: `v, seq, ts, runId, deviceId, stage, domain,
qtype, cname, resolver:{id,proto}, ipVersion, answers[], port, transport,
latencyMs, decision, rule:{type,ruleId,listId,listName,profileId}, source,
availability` (nulls omitted on the wire). Stages: `DNS_QUERY, DNS_CNAME,
DNS_ANSWER, FILTER_DECISION, CONNECT_TCP, TLS_HANDSHAKE, QUIC, ABORT, TOR,
PLAYBACK_MARKER, EXCEPTION, SYSTEM`. Availability values: `measured,
not_instrumented, no_data, dropped, expired, privacy_disabled`.

* **No-content invariant:** the event type has no field for URL paths/queries,
  headers, cookies, authentication data, bodies, TLS payloads/keys/certificate
  contents, DNS payloads beyond qname/qtype/answers or packet captures. Hooks
  pass metadata scalars only (never raw request/transaction objects) and
  domain normalization strips URL paths/queries/credentials. Recorder failures
  are fail-open (bounded warning with exception class only, no domain/content)
  so proxy/DNS traffic never breaks.
* **Hooks (v1, icapserver):** `RequestHandler` emits `DNS_QUERY`,
  `FILTER_DECISION` (blocked/allowed; `rule.type=list`, `profileId`, `listId`,
  `target` mapped to `ruleId` when present) and `ABORT` for blocked decisions;
  `PatternBlockerUtils` emits `FILTER_DECISION` (blocked/allowed;
  `rule.type=pattern`, `ruleId` = matched filter definition, `listId`/`source`
  id, resolved list name when available, profile id from the device user's
  profile) and `ABORT` for blocked decisions (metadata lookups only when the
  device is actively captured; capture-check exceptions are fail-open). The
  ICAP transaction path (`TransactionHandler`) emits `CONNECT_TCP` for
  allowed/forwarded requests (including HTTPS responses produced by the
  default `eblocker-tls-forwarder`) and `ABORT` when an abort was actually
  applied or explicitly decided: `AbstractTransaction.block()` /
  `redirect()` / `noContent()` mark the applied abort reason (covers
  HTTPS-shield requests/media-adblock/download-protection,
  forward-decision block, EBlocker/policy redirects and connection-check
  no-content), malware/BPJM/policy redirect processors mark `Decision.BLOCK`
  before redirecting, and explicit `BLOCK`/`REDIRECT`/`ASK` decisions plus
  processor exceptions map to `ABORT`. An ignored `NO_CONTENT` decision on an
  allowed request is not an abort (only an applied `noContent()` marks
  `no_content`); the transaction path never fabricates a measured TLS
  outcome. `POST /runs/{id}/markers` appends `PLAYBACK_MARKER` events for
  `DEVICE_ANALYSIS` runs only; active markers are appended while holding the
  run service lock (concurrent end/expiry cannot drop them) and finished-run
  markers are queued after any pending final snapshot so they cannot be
  overwritten. `EXCEPTION` is reserved for P4; `TOR` is emitted by the P3
  TOR_PROBE summary (`recordTorSummary`, content-free decision token +
  latency) when a `DEVICE_ANALYSIS` capture is active for the device. Events
  bind only to the active run of the same device; events for unrelated
  devices are ignored. Hooks are inert when no run exists for the device.
* **TLS/CNAME/QUIC stages (Q7 + P4.2):** `DNS_CNAME` is honestly
  `not_instrumented`: icapserver's resolver path does not observe per-query
  CNAME chains or resolver attribution (the Squid ACL helper receives only a
  hostname, DNS is answered by CoreDNS/unbound outside icapserver, the
  in-process `DnsResolver` is only used for gateway/configuration probes and
  `DnsStatisticsService` reads aggregate resolver events, not per-query
  CNAME data; packet capture is forbidden by design). No CNAME or resolver
  values are fabricated. `TLS_HANDSHAKE` and `QUIC` are conditionally
  instrumented by the P4.2 local sinks in `eblocker-tls-forwarder` and
  `eblocker-quic-proxy` (see P4.2 section below): registration is tracked
  per service/stage (`TLS_HANDSHAKE` requires the tls-forwarder heartbeat,
  `QUIC` requires the quic-proxy heartbeat); `measured` when real events
  exist (including quic-proxy inner TLS events), `no_data` while the
  stage's source heartbeat is fresh and `not_instrumented` when that
  source is not registered (service down or sink not configured). `EXCEPTION` is instrumented by the P4 run API; `TOR` is
  instrumented by P3 (reports `no_data` when no TOR summary event exists and
  `measured` after a TOR_PROBE summary event; see the P3 section below).
* **Storage/caps/queue:** active runs keep a bounded in-memory ring
  (`analysis.run.maxEvents` default 5000, clamped 1..20000;
  `analysis.run.maxEventBytes` default 2097152, clamped 1..64 MiB serialized
  bytes) persisted asynchronously by a single worker to Redis list
  `analysis:run:{id}:events` (`RPUSH`/`LTRIM`/`PEXPIREAT` in one pipelined
  round trip, TTL synced to `run.expiresAt`, ordered oldest→newest). Writes
  are coalesced per run and queued on a bounded queue (default 256, hard cap
  4096); overflow drops the oldest request and increments a bounded visible
  queue-drop counter (no unbounded memory); queue overflow drops coalescible
  active-run requests first, and if a queued final snapshot/marker must be
  dropped its loss is recorded in that run's `dropped` count (exposed in
  progress and the events API, never silent). Final snapshots on run finish
  use one pipelined `DEL`/`RPUSH`/`PEXPIREAT`; `flush()` runs outside the run
  service lock (bounded 5 s wait) and end/cancel and finished-run list-events
  synchronize outside the lock; active runs are served from the in-memory
  ring without forcing a Redis flush on every poll. Overflow of the event ring/byte caps drops the oldest
  events; never silent: `progress {events,dropped}` is updated, the events
  response carries `dropped` and the `SYSTEM` availability marker reports
  `availability: dropped` with `count`. Oversized individual events are
  dropped without being persisted. While a `DEVICE_ANALYSIS` run is
  `PENDING`/preparing, hooks and local sinks feed a bounded in-memory
  per-device pre-roll ring (`analysis.run.preRollSeconds` default 120 s and
  `analysis.run.preRollMaxEvents` default 500 events; oldest evicted, time
  window enforced, `preRollDropped` accounted honestly, oversized events
  dropped, never persisted while preparing). On `PENDING → RUNNING` the
  retained candidates are merged into the run event sequence with fresh
  monotonic `seq` values and preserved timestamps (events before `startedAt`
  inside the pre-roll window are allowed), then the normal run ring/byte caps
  and async persistence apply. Pre-roll state is released on cancel, fail,
  timeout, deactivation, delete and restart (see P4 section below).
* **Events endpoint:** `GET /api/adminconsole/diagnostic-tools/runs/{id}/events`
  (registered before the static catch-all; admin JWT + per-tool gating like
  other run endpoints) accepts only `afterSeq` (digits ≥0, exclusive), `stage`
  (exact enum name), `domain` (exact match, normalized lowercase), `limit`
  (digits 1..500, default 100); any unknown/invalid parameter, duplicate query
  key or signed value (`+1`) returns 400
  `adminconsole.diagnostics.error.invalidRequest`. Response:
  `{runId, context, events[], availability[], nextAfterSeq?, hasMore,
  dropped}` ordered by `seq` ascending, `nextAfterSeq` present when
  `hasMore`; unknown/malformed/past-TTL runs return 404
  `adminconsole.diagnostics.error.notFound`; inactive Developer Mode returns
  403 `adminconsole.developer.error.inactive` for `DEVICE_ANALYSIS` runs.
  `availability[]` lists every expected stage of a `DEVICE_ANALYSIS` run as
  `{stage, availability, count?}`; `DNS_CNAME` is always `not_instrumented`,
  `TLS_HANDSHAKE` and `QUIC` are `measured` when present, `no_data` while
  their stage source heartbeat is fresh (`TLS_HANDSHAKE` tls-forwarder,
  `QUIC` quic-proxy) and `not_instrumented` otherwise (P4.2), `EXCEPTION` is instrumented by the P4 run API, and `TOR` reports
  `no_data` until a P3 TOR_PROBE summary event is recorded (`measured`
  afterwards). Non-`DEVICE_ANALYSIS` runs return an empty
  event page, empty availability, `dropped: 0`, and never create event
  keys/progress for markers. No event content beyond the allowlist is
  returned; marker labels remain in marker metadata/run response only.
* **#97 PF drill-down interface:** `FILTER_DECISION` events carry `decision`
  (`blocked`/`allowed`), `domain`, `rule {type, ruleId, listId, listName,
  profileId}`, `source` and timestamps; run-scoped events remain queryable via
  `GET /runs/{id}/events?stage=FILTER_DECISION&domain=…` (paged via `afterSeq`)
  for the #99 timeline. The always-on, non-run-scoped decision store and
  breakdown API for statistics/device details are described in P1.6 below.
  Existing aggregate counters (`DomainRecordingService`/
  `FilterStatisticsService`) are unchanged.
* **Cleanup/retention:** in-memory rings/finished counters and queued
  persistence are released on run end/cancel/expire/interrupt/removal and
  Developer Mode deactivation; persisted event lists remain readable until run
  TTL removal (404) and are deleted with the run key (or all `analysis:*` keys
  on deactivation); startup recovery purges orphan
  `analysis:run:{id}:*` sub-keys without run metadata. No unrelated Redis keys
  are touched. Schema v1 accepts only `v: 1`, bounds `latencyMs` to
  0..86,400,000 ms and all allowlisted text/token lengths.
* **Reserved for later phases (not implemented in P0/P0.5):**
  `GET /runs/{id}/comparison`, `POST /runs/{id}/exceptions`,
  `DELETE /runs/{id}/exceptions/{exceptionId}`, statistics hub UI/endpoints
  (backend implemented below; Vue hub shell remaining), device-analysis
  timeline/exception UI (#99), #97 UI drill-down (backend P1.6 below; UI in
  PR2/PR3) and #96 DNS comparison.
  The P4.1 preparing phase/pre-roll buffer and P4.2 TLS-forwarder/QUIC-proxy
  event sinks are implemented (see the P4/P4.2 sections below). The P1 statistics hub backend endpoints are implemented as
  described below; P2 Doctor active tools (real execution/state backing for
  the #98 inventory except #92/#99) is implemented in the P2 section; P3
  Tor-Doktor backend (#92: Tor status read model, control client, GeoIP,
  disturbance ring, TOR_PROBE and reserved `POST /doctor/tools/tor-probe`
  alias) is implemented in the P3 section below; `DEVICE_ANALYSIS` (#99)
  is implemented in the P4 section below. The Vue hub shell, Doctor Tor UI
  and #96/#97 extensions follow.

### P1.6 personal-firewall decision breakdown backend (issue #97, PR1)

Additive backend slice for "Personal Firewall · Teilweise blockierte
Verbindungen aufschlüsseln" (no UI in PR1; no new config keys —
`docs/configuration-reference.md` stays at 457 keys). Legacy
`domains`/`topDomains`/`windowDomains` aggregates and the legacy
full-recording `partiallyBlocked` counter are untouched.

* **Decision recorder:** new always-on, bounded, metadata-only
  `FilterDecisionRecorder` (`common.recorder`) stores one
  `FilterDecisionEvent` (schema v1) per enforcement check for devices with
  `domainRecordingEnabled` (gate re-checked at hook sites). Recording is
  asynchronous (bounded queue default 1024, coalesced batches ≤50), fail-open
  and never changes a filter decision. It is independent of Developer Mode
  and diagnostic runs; keys use their own `pf:decisions:*` prefix and are
  never under `analysis:*`.
* **Event schema/allowlist:** `{v,seq,ts,deviceId,target,layer,source,
  decision,rule,ruleScope,kind?}` only: normalized hostname target (lowercase,
  leading/trailing dots stripped, ≤253 chars, no URL path/query), per-device
  monotonic `seq`, ms UTC timestamp,
  `layer` ∈ `DNS|ACL|PATTERN|TLS|QUIC`, `decision` ∈ `allowed|blocked`,
  `rule` = #99 `DeviceEventRule` `{type,ruleId,listId,listName,profileId}`
  (types `list|pattern|central|exception|whitelist|https_exception|none`),
  optional `ruleScope` `DEVICE|USER`, optional `kind` (`connection` only;
  omitted for normal decision rows, so v1 rows stay readable and existing
  JSON shape is unchanged; strict pre-`kind` readers reject new connection
  rows, so downgrades rely on the 24 h retention/cleanup or key rollback).
  Forbidden: paths, queries, headers,
  cookies, bodies, client IPs, DNS answers, TLS payload/keys, packet data.
  Values are sanitized/bounded on construction; invalid or oversized
  mandatory fields are rejected at the schema boundary. Allowed decisions
  without an instrumented allow source store `rule.type="none"` ("Keine
  Sperrregel ausgelöst") — never a fabricated list. `DeviceEventRule` is
  shared with #99; #99 run-scoped events and storage remain unchanged.
* **Provenance hooks:** `RequestHandler` records layers `DNS` (helper proto
  `dns`) and `ACL` (http/HTTPS/SNI helper), list id and `ruleId=null`
  (the redirect/access-denied IP is no longer used as a rule id);
  `PatternBlockerUtils` records blocked pattern rule/list/name and passed
  decisions with allow provenance when known: `TemporaryExceptionProcessor`
  tags `type="exception"` with the active exception id,
  `CustomDomainFilterWhitelistProcessor` tags central ALLOW as `type="central"`
  (exact rule id/domain/scope) and local custom whitelist passes as
  `type="whitelist"` (list id/name where available); genuinely unknown allow
  context stays honest `type="none"`. Page-context domain whitelist
  (`WhiteListConfig` ads/trackers) is not inferred at pass time: it skips
  filters before matching without a per-request category/causal signal, so
  those passes keep `type="none"` rather than guessing.
  HTTPS exact/temporary exceptions are enforced by Squid `ssl_bump splice`
  before ICAP, so they do not produce a pattern allow event and are never
  guessed; pattern passes rooted in them only carry provenance when a
  transaction hook supplies it. `PatternBlockerUtils` isolates #99/#97
  emission failures; #99 run event shapes stay unchanged; `HostnameFilter`
  matched `.domain` values are normalized (leading/trailing dots stripped) at
  the event/recorder boundary (`DeviceEventSanitizer.normalizeDomain`), so
  stored targets never keep the leading dot; `DomainBlockingService.Decision`
  carries typed provenance for temporary exceptions (`type="exception"`,
  exception id) and central rule override/ALLOW (`type="central"`, exact
  central rule id as `ruleId`, matched rule domain as captured `listName`,
  scope `DEVICE|USER`).
* **TLS/QUIC connection context (`kind="connection"`):** P4.2 local sink
  events from `eblocker-tls-forwarder` (`TLS_HANDSHAKE`) and
  `eblocker-quic-proxy` (`QUIC` plus inner `TLS_HANDSHAKE`) feed
  `FilterDecisionRecorder` for every enabled device with
  `domainRecordingEnabled=true`, independent of an active
  `DEVICE_ANALYSIS` run (`DeviceEventSinkServer` still feeds the run-scoped
  #99 recorder for active runs; both coexist without duplicates). Rows are
  metadata-only: layer `TLS` / source `sink-tls` for tls-forwarder and layer
  `QUIC` / source `sink-quic` for quic-proxy, `rule.type="none"`, normalized
  decision `allowed` for `ok|allowed`, `blocked` for
  `blocked|failed|timeout|error|unsupported` (non-allowed connection outcome;
  context only), `kind="connection"`, no port/transport/latency/IP/content/
  TLS material. Events without a hostname (e.g. rejected handshake before
  SNI) cannot be stored without fabricating a target and remain #99-only.
  Connection rows are excluded from `summary.attempts`, allowed/blocked
  counts, targets, `partialTargets` and `stageMixTargets` (avoiding double
  counting QUIC-via-ICAP pattern decisions) and are exposed as context rows
  only when the query filters by exact `target` or `layer` (see API contract).
  Sink ingest re-validates the device (`enabled`, `domainRecordingEnabled`)
  before writing a queued batch, so recording toggled off, disabled or
  deleted devices never persist stale queued rows; `FilterDecisionRecorder`
  adds a generation/existence guard when `DeviceService` is wired so
  post-purge writes cannot recreate `pf:decisions:{deviceId}*` keys. Sink
  sender-reported drops and pre-queue overflow for recording-only devices are
  recorded via `FilterDecisionRecorder.recordDroppedEvents` into per-device
  metadata/`coverage.dropped`/`truncated` without inventing event rows.
  Connection rows share the per-device 5,000-event/~2 MiB caps and the 20,000
  event scan budget with decision rows (no separate quota in this slice):
  very high connection volume can evict oldest retained decisions or consume
  scan budget, always visible via `dropped`/`scanTruncated`.
* **Storage/retention:** per-device Redis list `pf:decisions:{deviceId}`
  (newest first), metadata `pf:decisions:{deviceId}:meta`
  (`epoch,dropped,bytes,count,lastSeq,firstEventAt`), lazy index set
  `pf:decisions:index`. Defaults 5,000 events and ~2 MiB per device
  (tests/ops can inject bounds), retention from existing
  `domainRecorder.binLifetimeInSeconds` (default 24 h), TTL refreshed on
  writes. Storage cap trims oldest first and increments visible `dropped`;
  queue overflow drops the incoming event fail-open and counts it; oversized
  events/failed writes are fail-open and accounted; an in-memory latest ring
  (≤200 events, bounded by count/bytes) is merged with Redis without
  duplicates by `seq`. Pre-ingest drops (sink sender reports/queue overflow) are
  flushed through the same metadata path via `recordDroppedEvents` and
  surface in `dropped`/`truncated` without fabricated rows. A per-device
  epoch plus purge generation guards stale queued writes after cleanup and is
  bootstrapped from persisted metadata on restart (so later writes keep
  persisting after legitimate purge/re-add); when `DeviceService` is wired,
  writes for deleted/disabled/recording-off devices are rejected.
  `FilterDecisionRecorder` is a `@SubSystemService(EVENT_LISTENER,
  initPriority=5, allowUninitializedCalls=true)` initialized after
  `DeviceService` (priority 0) and before `DeviceEventSinkServer` (15); its
  idempotent `@SubSystemInit init()` registers the `DeviceService` listener
  once, and both device deletion and device reset purge that device's keys
  plus index entry (`onDelete`/`onReset`). Developer Mode deactivation
  deletes only `analysis:*` and leaves decisions intact; dashboard view
  reset (#109/#111)
  never touches decisions; factory reset wipes Redis (`/var/lib/redis/*`).
  No backfill: `decisionStart` is earliest retained event / recorder
  ingestion start.
* **Query/classification (`DecisionQueryService`):** window resolved with
  the shared `AnalysisWindow` and clamped to retention and `decisionStart`;
  bounded scan (default 20,000 events per request, `scanTruncated` marker);
  target/layer/decision/device filters, `view=all|partial|blocked|allowed`,
  cursor pagination by `(ts, deviceId, seq)` (default limit 50, max 200,
  stable under new inserts). Classification is window+scope-scoped:
  `partiallyBlocked` = `mixedTime` (same `(device,target,layer)` has both
  decisions) or `mixedDevices` (all-devices view: some devices effectively
  blocked, others allowed); allowed `DNS`/`ACL` plus blocked
  `PATTERN`/`TLS`/`QUIC` is `stageMix` and the target stays `blocked`, not
  partial. Summary counts checks/attempts (layers can exceed browser
  requests), allowed, blocked, targets, partial/stageMix targets, and never
  blends legacy counters. `coverage` includes `decisionStart`,
  `recordingEnabled`, `truncated`, `dropped`, source `pf.decisions`
  (`measured|partial|missing` with `no_data|recording_disabled|
  retention_truncated|scan_truncated|source_unavailable|dropped_events`),
  and per-layer coverage: DNS/ACL/PATTERN `measured` with events else
  `missing`/`no_data`; TLS/QUIC `measured` when connection events exist,
  `missing`/`no_data` while the corresponding sink source heartbeat is fresh
  (tls-forwarder / quic-proxy, 10 s TTL), and `missing`/`not_instrumented`
  only when no events and no fresh sink instrumentation exists. Rule
  resolution is read-time current state via shared
  `RuleReferenceResolver` (extracted from #99 `resolveRule`; injects full
  central/exception/HTTPS exception resolution into #99 too; adds
  `not_verifiable_indexed`); central rules resolve exactly by rule id +
  scope with a scope-aware legacy domain fallback, so a removed device rule
  is not masked by a same-domain user/global rule.
  `ruleState` ∈ `active|list_disabled|list_not_loaded|list_removed|
  rule_removed|not_verifiable|not_verifiable_indexed|no_rule|lookup_failed`.
  `jump` is a descriptor only (`filterList|centralRule|httpsException|
  deviceAnalysis|none`), never a URL; central jumps carry exact rule id in
  `ruleId` and matched domain in `highlight`; there is no write endpoint and
  no direct central-list bypass. For `filterList` jumps, `jump.listId` is the
  Blocker API id exposed by `/api/blockers/`, resolved at read time from the
  current list state (ExternalDefinition-backed lists use the definition id;
  built-in domain/pattern/malware/content lists use the process-local
  `BlockerIdTypeIdCache` pseudo id consistent with `BlockerService.getBlockers()`;
  unknown or unexposed lists omit the jump). The stored `event.rule.listId` and
  API `rule.listId` keep the underlying filter-list reference (`Type.DOMAIN`
  metadata id or `Type.PATTERN` `FilterStoreConfiguration` id).
* **Endpoints (read-only, `Cache-Control: no-store`):**
  * `GET /api/adminconsole/developer/statistics/firewall/decisions`
    (admin-console JWT + active Developer Mode via `requireActive()` → 403
    `adminconsole.developer.error.inactive`; route
    `adminconsole.statistics.firewallDecisions.route`, before static
    catch-all). Query keys: `preset|from|to` (F1 context validation),
    `deviceId` optional/`all`, `view`, `target` (exact normalized),
    `layer`, `decision`, `cursor`, `limit` (1–200, default 50).
  * `GET /api/adminconsole/device-recorder/{deviceId}/decisions`
    (admin-console JWT only, no Developer Mode; route
    `adminconsole.deviceRecorder.decisions.route`). `deviceId` path-only
    (query `deviceId` rejected); missing path id 404, malformed/oversized
    path id 400 `adminconsole.statistics.error.invalidRequest`, unknown valid
    device 404; `preset` default `1h`;
    same filters/pagination; recording off returns honest
    `recordingEnabled:false` with `recording_disabled` source state while
    prior retained events stay readable until TTL.
  * Strict query allowlists reuse `StatisticsQueryValidator` semantics
    (unknown/duplicate/control chars/malformed percent escapes → 400
    `adminconsole.statistics.error.invalidRequest`; >64 KiB → 413
    `adminconsole.statistics.error.requestTooLarge`; F1 context/device
    errors `adminconsole.diagnostics.error.*`). Error messages/logs never
    echo raw domains/queries. Response fields are documented in evidence
    `impl-pf-decisions-sink-97/api-contract.md`.
* **UI (PR2, read-only):** shared `DecisionBreakdownPanel` renders the
  decision response in Statistics → Firewall (inline drill-down opened via
  "Aufschlüsseln"/"Entscheidungen anzeigen", current toolbar range/device
  context, cursor "Mehr laden", filters target classification/decision/
  layer/exact target) and Device details → Personal firewall (admin device
  endpoint without Developer Mode, window selector 15m/1h/6h/24h/custom,
  "Aufschlüsseln" actions from summary/domain rows; no fetch while recording
  is off). Shows summary counts, partial reasons (`mixedTime`/`mixedDevices`)
  with explanation, stage-mix explanation, coverage `decisionStart`,
  retention/dropped/scan-truncated/source-unavailable/recording-off notices,
  honest TLS/QUIC layer coverage from sink events/heartbeats (`measured`,
  `missing`/`no_data`, or `missing`/`not_instrumented` only when
  instrumentation is genuinely unavailable) and rule/list states (`active`,
  removed/disabled/not loaded, `not_verifiable_indexed`, `lookup_failed`,
  `no_rule`). TLS/QUIC connection context rows (`items[].kind="connection"`)
  are rendered distinctly with a "Verbindung"/"Connection" chip and honest
  outcome wording ("Verbindung erlaubt"/"Verbindung blockiert oder
  fehlgeschlagen", covering failed/timed-out/unsupported outcomes) instead
  of rule-block labels; list shows "—", rule shows "Verbindungsergebnis,
  keine Sperrregel", absent `targetClass` shows honest connection-context
  wording (never a partial badge), and no rule-jump/central-list handoff
  actions are offered. A context note (connection rows present or TLS/QUIC
  layer selected) explains connection outcomes are context only and not
  counted in decision/target/partial totals; summary counts and legacy
  aggregate labels stay unchanged. Semantic table with caption/`th scope` on
  desktop, stacked cards at 390 px, DE/EN keys under
  `ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.*` and
  `ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DECISIONS.*`. Legacy
  `domains`/`windowDomains` blocks remain separately labelled; counts are
  never mixed. PR2 rendered the list read-only.
* **UI (PR3, navigation and scope-confirmed handoff):** decision rows map the
  server `jump` descriptor to fixed UI routes: `filterList` →
  `filteroverview?listId=…&highlight=…&q=…` where `listId` is the
  non-negative `/api/blockers/` Blocker API id (pseudo ids start at 0, so
  `listId=0` is valid). The deep link resolves the list by id:
  lists matching a static overview category row (domain ADS/TRACKER/MALWARE,
  pattern ADS/TRACKER/MALWARE/CONTENT) highlight/scroll that row and open
  `filterdetails` with type/category plus search/list prefill; lists without
  a static overview row (e.g. `DOMAIN`/`CUSTOM`, `DOMAIN`/`PARENTAL_CONTROL`)
  show a matched notice and open `filterdetails` directly with a synthesized
  category entry and `type`/`category`/`listId`/`q`/`highlight` query. On a
  direct or hash-refreshed `filterdetails` URL without the in-memory `entry`
  param, the page rebuilds the type/category context from the query, loads
  `GET /api/blockers/?type=…&category=…`, finds/highlights the list by id,
  prefills search and shows matching content entries, an honest
  content-unavailable notice when the API does not expose the list content
  (built-in and URL-backed lists), or a no-content-match/missing-list/
  load-error notice; targets/search terms are echoed as provided.
  `centralRule` → device Rules tab with highlight; `httpsException` → HTTPS
  exceptions page with `host`;
  `deviceAnalysis` → Doctor device-analysis tool view for the device (or run
  view for `runId` descriptors after verifying run availability), with
  disabled label/reason when unavailable. Removed/disabled/not-loaded/
  lookup-failed/unknown jumps stay disabled with a visible reason and
  tooltip. The #99 timeline shares the filter-list jump helper.
  “In zentrale Liste übernehmen” navigates to the existing Rules-tab prefill
  (`deviceId`, `tab=rules`, `domain`, inverse suggested action,
  `includeSubdomains=false`); both actions and explicit DEVICE/USER scope
  selection remain editable, preview displays scope/affected devices/
  conflicts/protection requirements, the confirm button names the concrete
  device/user, and `confirmConflict`/preview gating is unchanged. No write
  endpoint is added from the breakdown. PATTERN rows optionally link to the
  existing HTTPS exception page (`host` highlight).
* **Residuals:** HTTPS-exception pattern allow provenance (Squid splices
  before ICAP, so no transaction hook observes it; events that supply it
  directly are still resolved), page-context domain-whitelist pass
  provenance (no per-request category/causal signal; stays honest `none`),
  exact rule verification for indexed pattern lists
  (`not_verifiable_indexed`), shared connection/decision storage caps and
  scan budget (no separate connection quota; visible via
  `dropped`/`scanTruncated`), strict pre-`kind` reader downgrade, and
  historical rule snapshots (resolution is current-state) remain documented
  residuals. TLS/QUIC P4.2 connection context rows are displayed as context
  only via `kind="connection"` (no rule jump or central-list handoff) and
  never counted in decision/partial totals.

### P2 Doctor active tools backend (issue #98)

The #98 Doctor tool inventory is backed by the same F3 run lifecycle,
registry, gating, concurrency, audit, strict JSON/413 and origin/returnTo
rules as P0; P0 endpoints, fields and error codes stay stable and all new
run/descriptor fields are optional/additive. Tool execution is wired by
`DoctorToolRunnerRegistrar` (explicitly bound for subsystem init) and runs
asynchronously; results are persisted in `analysis:run:{id}` under the run
TTL (never in audit or logs) and are bounded. No new configuration or Redis
keys are added (`docs/configuration-reference.md` stays at 457 keys).

| Tool | P2 behaviour | Gating | Result / links | End / cancel |
| --- | --- | --- | --- | --- |
| `PING` / `TRACEROUTE` | Reuses `DeveloperPrivilegedService` controlled helper (strict host regex, no shell, optional helper timeout arg, 64 KiB output cap + `truncated` flag; helper exit code 124 maps deterministically to `timedOut:true`) | developerMode | `result {kind, host, output, exitCode, success, timedOut, truncated, abortSupported, aborted, abortUnavailable, abortReason?, durationMs}` | Process abort via `destroyProcessTree` (descendant stream closed) on cancel/end/expire; result `aborted=true`, `abortSupported=true`; end-vs-completion race keeps `aborted`/`abortReason`/`success` consistent |
| `DNS_QUERY` | Reuses `DeveloperDnsQueryService` (validated name, type `A/AAAA/CNAME/MX/TXT/NS`, 2 s UDP query bounded by 10 s run max) | developerMode | `result {kind:"dns", name, type, output, success:false when aborted/error, truncated, abortSupported:false, aborted, abortUnavailable, abortReason?, durationMs}` | Cancel/end/expire set `aborted=true`, `success=false`, `abortSupported:false`, `abortUnavailable:true`, `abortMessageKey:"adminconsole.diagnostics.abortUnavailable"` ("Abbruch nicht verfügbar") |
| `SYSTEM_INFO` | Snapshot via existing `DeveloperSystemInfo.collect()` | developerMode | `result {capturedAt, uptimeSeconds, loadAverage, processors, memory*, disk*, interfaces[], routes[]}`; `resultLinks.system=/settings/#!/developer?tab=statistics&view=system` | One-shot, `endSupported:false`, `cancelSupported:false` |
| `DOCTOR_DIAGNOSIS` | Existing `DoctorService.runDiagnosis()` stays unchanged at `/api/adminconsole/doctor/diagnosis`; a run executes the same service for recent-run entries | everyone | `result {diagnoses:[{severity,audience,tag,dynamicInfo,severityOrder}], capturedAt}`; `resultLinks.doctor=/settings/#!/doctor` | One-shot, `endSupported:false`, `cancelSupported:false` |
| `DIAGNOSTICS_REPORT` | Starts existing `DiagnosticsReportService` job (`profile` optional `SHORT|SUPPORT|DETAIL`, default `SHORT`; no client address recorded by tool runs — null client address is passed to the report script as an explicit empty argument so `Runtime.exec` gets no null argv element), polls job status, exposes links; job-scoped cancel added (`cancelIfJob(jobId)`) | everyone | `result {jobId, profile, state, downloadAvailable, reportError?, aborted?, incomplete?}`; `resultLinks {status,preview,download?}` (`download=/api/adminconsole/diagnostics/download?jobId=…` only when FINISHED) | Cancel/expire cancel only the matching job; end switches a running job to CANCELLED/incomplete; report job conflict returns structured 409 `conflictActiveDiagnosticsReport` (`reason:"diagnosticsReport"`) without leaving a run |
| `MANUAL_RECORDING` | Adopts existing `RecordingService` (singleton + synchronized) with `durationSeconds` (default 600, max 1800) and optional `sizeLimit` MB (1..1024, default `recording.default.size`=100); legacy `/api/adminconsole/recording/toggle` stays unchanged and shares the same single-active recording rule. Start and identity binding are atomic (`startRecording(request)` returns the bound `recordingId` snapshot); stops are job-scoped (`stopRecordingIfMatches`), external/legacy stops or a newer recording reconcile a RUNNING run to COMPLETED/`stoppedExternally` without killing the newer recording. `onSync` enforces recording time/size limits itself (`enforceRecordingLimit()`, no legacy `/recording/status` polling needed) and stops/transitions to COMPLETED with `stopReason:"limit"`; startup interrupt recovery detects a detached recording after restart via `recording_status` and stops it (`orphanCleanup:true`) | everyone | initial `result {deviceId, timeLimitSeconds, sizeLimitMb, recordingId, state:"recording", recordingActive:true, startedAt, abortSupported:false}`; terminal `result {..., state:"stopped", recordingActive:false, stopped, stopAttempted?, stopSkipped?, stopSkippedReason?:"already_stopped|ownership_mismatch|ownership_unknown|stop_failed", stoppedExternally?, superseded?, otherRecordingActive?, orphanCleanup?, limitReached?, limitReason?:"time|size", stopReason:"end|cancel|expire|interrupt|external|limit", stoppedAt, aborted?, incomplete?, expired?, interrupted?}`; `resultLinks {status,result}` (existing recording endpoints) | End/cancel/expire/interrupt stop only the run's owned recording via the existing `recording_stop` path; stale runs skip stopping (`stopSkipped:true`, `otherRecordingActive:true`) instead of killing a newer recording; startup recovery stops detached orphan captures; start while another (including legacy) recording is active → structured 409 `conflictActiveManualRecording`; one `MANUAL_RECORDING` run globally |
| `PF_DOMAIN_RECORDING` | Per-device active-state adapter for `Device.domainRecordingEnabled` using existing `DeviceService.updateDevice`; start enables or adopts (`adopted`), end/cancel disable; external toggle-off is detected on read (`stoppedExternally`) | everyone | `result {deviceId, enabled, recordingActive, adopted, unbounded:true, runsUntilDisabled:true, unboundedReason:"until_disabled", adopted, recordingStart?, recordingEnd?, state, stoppedExternally?, stillEnabled?, runExpired?}` | End/cancel stop the recording; one active PF run per device → 409 `conflictActiveDevice`; **expiry does not toggle the unbounded legacy setting off** (`stillEnabled:true`, flagged "läuft bis ausgeschaltet") |
| `SSL_ERROR_RECORDING` | Read-only global state snapshot via `SquidWarningService.isEnabled()`; never mutates the toggle | everyone | `result {enabled, global:true, unbounded:true, runsUntilDisabled:true, unboundedReason:"until_disabled", readAt, toggleEndpoint:"/api/adminconsole/ssl/errors/recording"}`; `resultLinks.toggle` | One-shot snapshot; toggling stays on existing `GET/PUT /api/adminconsole/ssl/errors/recording` |
| `TOR_PROBE` (#92) | P2: deferred placeholder (no runner, no fabricated result). **Superseded in P3 (see below):** real path/strict-abort runner; descriptor `availability:"available"`, `availabilityReason:null`, `abortSupported:true`, `paramFields:["mode","confirm"]` | developerMode | P2 placeholder result null; **P3 real result** `{kind:"tor-probe",…}` with rows/latency/strictAbort/torEvent | Generic F3 lifecycle in P2; P3 path/strict-abort execution, timeout, abort and restore |
| `DEVICE_ANALYSIS` (#99) | Deferred placeholder/not-instrumented for timeline/result/exception: no P2 runner; P0.5 event recorder still captures metadata events; descriptor `availability:"placeholder"`, `availabilityReason:"issue_99_device_analysis_pending"` | developerMode | `result` stays null; events API unchanged | Generic F3 lifecycle only |

* **New/existing params (strict):** besides P0 context keys and
  `durationSeconds`, `params` allows only tool-relevant keys:
  `host` (PING/TRACEROUTE, required, strict `[A-Za-z0-9.-]{1,253}` without
  leading `-`), `name` (+ optional `type`, default `A`, case-insensitive
  allowlist) for DNS_QUERY, optional `profile` for DIAGNOSTICS_REPORT,
  optional `sizeLimit` (integral or digit string, 1..1024) for
  MANUAL_RECORDING. Wrong/missing/irrelevant keys → 400
  `adminconsole.diagnostics.error.invalidParams`; unknown top-level/params/
  origin fields and duplicate/trailing JSON stay rejected; bodies >64 KiB
  remain 413 `adminconsole.diagnostics.error.bodyTooLarge` (including
  `end`, `cancel` and the new `return` action).
* **Timeouts/abort markers:** run duration equals the tool's bounded timeout
  (PING 15 s, TRACEROUTE 60 s, DNS_QUERY 10 s max; effective
  `durationSeconds` passed to the developer helper for ping/traceroute;
  helper exit code 124 / GNU timeout maps deterministically to
  `timedOut:true` even when the script exits just before the Java wait).
  Process timeout → FAILED with stable error
  `adminconsole.diagnostics.error.timeout` and partial result
  (`timedOut:true`). Cancel/end/expire while running aborts ping/traceroute
  processes (`destroyProcessTree`, descendant stream closed) and keeps
  partial output in the terminal run's result (end-vs-completion races keep
  `aborted`/`abortReason`/`success` consistent); DNS_QUERY cannot abort the
  UDP wait and explicitly reports
  `abortSupported:false`, `abortUnavailable:true`,
  `abortMessageKey:"adminconsole.diagnostics.abortUnavailable"` (UI label
  "Abbruch nicht verfügbar"). Descriptor exposes `endSupported`,
  `cancelSupported`, `abortSupported`, `runsUntilDisabled`, `availability`,
  `availabilityReason` and `paramFields` (PING/TRACEROUTE `["host"]`,
  DNS_QUERY `["name","type"]`, DIAGNOSTICS_REPORT `["profile"]`,
  MANUAL_RECORDING `["sizeLimit"]`); runs enrich the same descriptor
  metadata plus `resultAvailable` and `resultLinks`.
* **Async completion/audit:** tool completion/failure by the runner uses the
  system actor (`adminUser=system`, `adminSession=system`) and records
  `END`/`FAILED` content-free audit entries; audit never contains params,
  targets, output, marker labels, origin URLs, domains or client IP.
* **Return/audit:** `POST /api/adminconsole/diagnostic-tools/runs/{id}/return`
  (no body ≤64 KiB, POST only, admin JWT, per-tool gating) returns the run
  with its persisted `origin {view,url}` and records a content-free `RETURN`
  audit entry (Redis audit action `RETURN` + AUDIT log
  `diagnostic_run_return`). Relative `returnTo`/origin URLs keep the P0
  validation; origin survives reload/restart persistence.
* **Deferred items:** Tor status/Tor probe (#92: `TorControlClient`, Tor
  view/probes/leak probes/strict mode) remained deferred at P2 and is
  delivered in the P3 Tor-Doktor section below; the device-analysis
  timeline, exceptions, comparison and bounded-exception UI/API (#99)
  remained deferred at P2 and the backend is delivered in the P4 section
  below (the Vue Device Analysis UI follows separately). No fabricated
  results in P2.

### P4 temporary device analysis backend (issue #99)

The `DEVICE_ANALYSIS` tool is now a real F3 run on the existing lifecycle
(descriptor `availability:"available"`, Developer Mode gating,
`deviceRequired:true`, result type `EVENT_TIMELINE`). Read endpoints are
additive on `/api/adminconsole/diagnostic-tools/runs/{id}`; all new routes
are admin-console JWT protected, registered before the static catch-all,
re-check Developer Mode gating and enforce run TTL (404 after `expiresAt`).

* **Start/params:** durations are restricted to `300|600|900|1800` seconds
  (5/10/15/30 min, default 600, hard maximum 1800 — never more than 30 min);
  invalid values return 400 `invalidParams`. One `DEVICE_ANALYSIS` run per
  device and `analysis.run.maxConcurrent` (default 2) keep returning 409 with
  active run id; other tools stay event-free. Descriptor carries start
  confirmation metadata (`privacyNoteKey`, `notRecordedNoteKey`,
  `visibilityNoteKey`, `retentionNoteKey`, `allowedDurationsSeconds`,
  `preRollSeconds:120`, `preRollMaxEvents:500`, `preRollSupported:true`,
  `preRollReason:null` (omitted/null when supported), `exceptionSupported`,
  `exceptionDurationsSeconds:[60,300,600,900,1800]`,
  `exceptionDefaultDurationSeconds:300`, `exceptionMaxDurationSeconds:1800`,
  `exceptionLayers:["dns","pattern","https","pf"]`,
  `exceptionDeferredLayers:[]`) and run responses expose `resultLinks`
  for timeline/summary/comparison/events/markers/download/exceptions.
* **Capture:** events flow through the existing P0.5 `DeviceEventRecorder`
  hooks for the run's device only; P0.5's `EXCEPTION` stage is now
  instrumented by the run API (exception created/expired/ended events, still
  metadata-only). `TLS_HANDSHAKE` and `QUIC` events are delivered by the
  P4.2 local sinks in `eblocker-tls-forwarder`/`eblocker-quic-proxy`
  (`measured` with events, `no_data` while the stage source heartbeat is
  registered — tls-forwarder for `TLS_HANDSHAKE`, quic-proxy for `QUIC` —
  `not_instrumented` when not registered); `DNS_CNAME` stays honestly
  `not_instrumented` (per-query CNAME/resolver not observable without packet
  capture); `TOR` is `measured` when the P3 Tor-Doktor hook emits `TOR`
  summary events (for example `TOR_PROBE`), otherwise reported missing with
  reason `device_not_routed` when the device is not Tor-routed (per
  `isEnabled() && isUseAnonymizationService() && isRoutedThroughTor()`) and
  `not_instrumented` when routed; `DNS_ANSWER` has no hook and reports
  `no_data`. No content fields, URL paths/queries, headers, cookies, bodies,
  TLS payloads or client IP are recorded; the event schema allowlist is
  unchanged.
* **Preparing phase and pre-roll buffer:** `DEVICE_ANALYSIS` starts in
  `PENDING` with `createdAt = request time` and `startedAt = null`; the
  service arms the device event recorder for pre-roll capture and invokes
  the runner's async `onPrepare` (`DeviceAnalysisService` completes on the
  configured executor after capture readiness is confirmed). The run
  transitions to `RUNNING` only on `PreparationControl.complete()`, setting
  `startedAt = now` and merging pre-roll candidates. Requested duration is
  unchanged (`300|600|900|1800` s) and **preparing counts against it**:
  `endsAt = createdAt + requested duration` (total active time ≤30 min);
  preparing is bounded by `min(requested duration, preRollSeconds)` and
  fails the run with `adminconsole.diagnostics.error.timeout` (state
  `FAILED`) if capture preparation does not complete in time; explicit
  preparation failure marks `FAILED` with the supplied error key.
  While preparing, hooks/local sinks for the device append candidate events
  (including run-API markers added during preparing) into a bounded
  in-memory per-device ring honoring `analysis.run.preRollSeconds` (time
  window, default 120 s, cap 600; values <= 0 use default 120) and
  `analysis.run.preRollMaxEvents` (default 500) plus the event byte cap;
  oldest candidates are evicted and counted in `preRollDropped` (never
  silent), and nothing is persisted until merge. The ring is a bounded
  retention window over events actually captured while PENDING, not a
  guaranteed pre-start capture period (production preparing is normally only
  the async executor handoff, typically milliseconds). On merge, events get
  monotonic `seq` starting at 1 and the run id with original timestamps
  preserved (`ts < startedAt` is allowed inside the pre-roll window), then
  pass through the normal run ring/persistence caps. Retroactive markers can
  reach back up to `preRollSeconds` over whatever captured events exist
  (there is no claim of guaranteed pre-start events).
  `progress {events,dropped}` reports buffered candidates while preparing
  and merged events after; `dropped` includes pre-roll candidate drops.
  Timeline/summary/comparison/export read the merged pre-roll events.
  Descriptor exposes `preRollSupported:true`, `preRollReason:null`,
  `preRollSeconds`/`preRollMaxEvents`; `summary` adds `preRollEventCount`
  and `preRollDropped`; `run.result` (on finish) exposes
  `preRollSupported:true`, `preRollReason:null`, `preRollSeconds`,
  `preRollMaxEvents`, `preRollEventCount`, `preRollDropped` (eventCount 0
  when a run is ended/cancelled/failed/timed out before `RUNNING`). Pre-roll
  state is released on end/cancel/fail/timeout/delete, Developer Mode
  deactivation and restart recovery (`INTERRUPTED`), without persisting
  candidate events for a run that never reached `RUNNING`; `POST
  /runs/{id}/end` on a PENDING run returns `COMPLETED` (empty/truncated
  result) and ignores any late async preparation completion.
* **Markers:** existing `POST /runs/{id}/markers` adds `PLAYBACK_MARKER`
  events (no label in event/audit). New endpoints rename or remove markers
  retroactively while the run is retained
  (`POST …/runs/{id}/markers/{markerId}/rename {label}`,
  `DELETE …/runs/{id}/markers/{markerId}`) and select the reference split
  (`POST …/runs/{id}/markers/{markerId}/reference`); the first marker by
  time is the reference unless changed, and removing the selected reference
  falls back to the first remaining marker. Marker responses now include
  computed `reference` booleans; labels remain only in marker metadata and
  never appear in events or audit. Audit actions `MARKER_RENAME`,
  `MARKER_REMOVE`, `MARKER_REFERENCE` are content-free.
* **Timeline (`GET /runs/{id}/timeline?proximityMs=2000`):** groups events
  into "Vorgänge" by device + domain + time proximity (default 2000 ms,
  allowed 1..10000; strict query validation/duplicates → 400), ordered by
  seq/ts; each group carries `events`, `stageCounts`, `cnameChain` (CNAME
  nests under the queried name), `answers` and `connections` attached by
  domain/time, and standalone non-domain events (markers, system) stay
  timeline entries. Facts only — no cause verdict. List/rule names are
  resolved at read time from `FilterManager` (pattern lists/rules) and
  `DomainBlacklistService` (domain lists); events keep only ids and the
  view's `rule.listName` is always null. Indexed pattern lists (`ADS`,
  `TRACKER_BLOCKER`, `MALWARE`) keep only a compact index + empty meta
  store, so they report `listExists:true, listEnabled:true, listLoaded:true,
  removed:false, ruleExists:null, ruleVerification:"not_verifiable_indexed"`
  instead of fabricating a removed rule; disabled lists report
  `listEnabled:false, removed:false, ruleVerification:"list_disabled"`;
  non-indexed lists verify present/deleted rules
  (`verified_present`/`verified_absent`, `removedKind:"rule"`, label key
  `...ruleRemoved`), and a missing list descriptor reports `listExists:false,
  removed:true, removedKind:"list"` with label key `...listRemoved` and ids
  instead of a name. Lookup failures never claim removal. No list content is
  duplicated into events; resolution is memoized per runtime `type|listId|
  ruleId`.
* **Summary (`GET /runs/{id}/summary`):** per-stage counts, `sources[]`
  (`stage`, `status:"measured|missing"`, `reason:"not_instrumented|
  device_not_routed|no_data|dropped"`, `count`), existing `availability[]`
  (including `TLS_HANDSHAKE`/`QUIC` measured/no_data/not_instrumented and
  always `not_instrumented` `DNS_CNAME`),
  `dropped`, reference marker, `firstErrorAfterMarker` /
  `firstBlockAfterMarker` / `firstIssueAfterMarker` (earliest ABORT/error
  and blocked FILTER_DECISION at/after the reference marker), exception
  banner data, and `noMeasurement:true` /
  `noMeasurementKey:"adminconsole.diagnostics.deviceAnalysis.noMeasurement"`
  when there were no events and none were dropped (distinct from a missing
  stage).
* **Bounded exception:** `POST /runs/{id}/exceptions`
  `{target, eventSeq, durationSeconds?}` creates the single exception for a
  run from a concrete blocked event (same device/target, FILTER_DECISION
  `blocked` or ABORT) with strict JSON/64 KiB 413/400 `invalidException`;
  durations `60|300|600|900|1800` seconds (default 300, hard cap 1800) and
  the end time is clamped to the run's `endsAt` (never beyond). A second
  exception (active → 409 `conflictActiveException`; after expiry/end → 409
  `exceptionLimit`) is rejected; `DELETE
  …/runs/{id}/exceptions/{exceptionId}` ends it (`GET
  …/runs/{id}/exceptions` returns state). Run and exception state include
  banner data `target`, `deviceId`, `endsAt`, `status`, `endReason` and
  resolved `deviceName`.
  The override is evaluated before the normal decision **only** for that
  device and exact normalized target: `DomainBlockingService.isBlocked`
  returns allowed for the DNS/domain-list layer (Squid ACL helper and
  access-denied path) and `TemporaryExceptionProcessor` sets the in-memory
  transaction decision to PASS for the pattern/HTTPS ICAP pipeline (after
  malware/BPJM filters, which are intentionally not overridden). It never
  edits lists, profiles, rules or whitelists and leaves no persistent
  change; only exception metadata lives in run metadata under the run TTL.
  **PF (Personal Firewall) is covered by the same hooks**
  (`exceptionLayers:["dns","pattern","https","pf"]`,
  `exceptionDeferredLayers:[]`): eBlocker's PF domain blocking/recording has
  no kernel per-domain packet-filter rule; it is served by
  `DomainBlockingService.isBlocked` (CoreDNS `domainfilter`, Squid external
  ACL helper, access-denied handler) and `TemporaryExceptionProcessor`
  (pattern, SSL-bumped HTTPS and QUIC-via-ICAP policy decisions), and PF
  recording reflects the allowed decision during the exception. Scope remains
  one exact normalized target on the run's device only (no subdomains,
  CNAME-target expansion or IP allowlist); no firewall rules, ipsets, lists,
  profiles or whitelists are changed. The Squid external ACL helper cache
  (`ttl=10 negative_ttl=10`, `squid.static`) and blocked DNS TTL (10 s,
  `domainfilter`) can add up to ~10 s activation/expiry latency. Malware
  URL/pattern lists, BPJM, parental-control access restrictions, HTTPS Shield
  content/download protection, provider QUIC block, Tor/private routing and
  strict Tor outage rules (#92) are not overridden. P4.2 TLS-forwarder/QUIC
  events are metadata observations only and do not add a new override layer.
  The override expires lazily on the decision
  path, via the scheduler maintenance pass, and immediately on run
  end/cancel/expire/interrupt, icapserver restart (run `INTERRUPTED`,
  exception ended with `endReason:"restart"`), Developer Mode deactivation
  and factory reset/clear (`endReason` `run_end|run_cancel|run_expire|
  restart|manual|expired`; expiry status `EXPIRED`, others `ENDED`).
  Creation/expiry/end emit `EXCEPTION` events and content-free audit actions
  `EXCEPTION`, `EXCEPTION_END`, `EXCEPTION_EXPIRE` (no target/domain in
  audit).
* **Before/after comparison (`GET /runs/{id}/comparison?split=auto|
  exception|marker&beforeSeconds=60`):** strict query validation
  (`beforeSeconds` 1..300); splits at exception activation (preferred) or
  the reference marker; compares before window (default 60 s before) with
  the during window (exception lifetime clamped to run end/now, or 60 s after
  a marker). Windows use the run analysis start
  `startedAt - preRollSeconds` (pre-roll floor) so merged pre-roll events
  before/after a retroactive marker inside the pre-roll window are included;
  windows still never start after they end or extend past run end/now. Metric groups: decisions
  (total/blocked/allowed + deltas), DNS answers, IPv4 and IPv6, TCP
  connections, TLS (`handshakes`) and QUIC (`connections`) outcome counts
  from P4.2 sink events when instrumented or present, otherwise
  `status:"missing", reason:"not_instrumented"`, aborts (total +
  byReason), latency (samples/min/max/avg); each measured metric reports
  `status:"measured|insufficient_data"` with `insufficientData` when either
  side has fewer than 3 samples, missing sources stay `status:"missing"` with
  reason and text key; `descriptiveOnly:true` + caveat key make clear this
  is not causal proof. Without exception/marker the response is 200 with
  `available:false, reason:"no_reference"`, `insufficientData:true`.
* **JSON download (`GET /runs/{id}/download`):** authenticated,
  `Content-Type: application/json; charset=utf-8`,
  `Content-Disposition: attachment`, `Cache-Control: no-store`,
  `X-Content-Type-Options: nosniff`, `X-Export-Truncated`; contains
  format/version, run metadata, summary, markers, exception, sources and
  metadata-only events (no timeline duplication), bounded to the smaller of
  4 MiB and the event byte cap with binary-search truncation and explicit
  `truncated`/`includedEventCount`/`totalEventCount`. No upload exists and
  device-analysis data is never included in diagnostics report ZIPs.
* **Retention/cleanup/privacy:** active runs remain capped by the existing
  30-min tool maximum, 5,000 events / 2 MiB ring and 1 h default / 24 h max
  finished retention; `DELETE /runs/{id}` (204) manually deletes run
  metadata, events, markers, exception override and audits a content-free
  `DELETE`. Startup recovery marks active runs `INTERRUPTED` and ends
  exceptions (`restart`); Developer Mode deactivation cancels runs and
  clears in-memory exceptions before deleting only `analysis:*` keys;
  factory reset wipes Redis and clears in-memory state on restart. Admin
  sessions only; no external lookups, telemetry or client IP in audit.
  Two configuration keys were added for the P4.2 local sink
  (`analysis.eventSink.socketPath`, `analysis.eventSink.statePath`; the full
  configuration reference is **457 keys** after the later additions) and no
  new Redis keys; `analysis.run.preRollSeconds`/
  `preRollMaxEvents` comments describe the active preparing pre-roll buffer
  and marker window (no key count change).
* **Deferred:** Vue Device Analysis UI (follow-up showing pre-roll metadata);
  export opt-in in diagnostics reports
  (explicitly excluded). `DNS_CNAME` remains honestly `not_instrumented` (no
  per-query CNAME/resolver source without packet capture). `TOR` events come
  from the merged P3 Tor-Doktor probe hook; general background Tor routing
  events remain P3/P4 follow-up.

#### P4.2 local TLS-forwarder / QUIC-proxy event sink (#99 instrumentation)

`eblocker-tls-forwarder` and `eblocker-quic-proxy` deliver structured,
metadata-only `TLS_HANDSHAKE` / `QUIC` events to `icapserver` for active
`DEVICE_ANALYSIS` runs and for enabled devices with `domainRecordingEnabled`
(persistent #97 connection context), without new network exposure or secrets:

* **Transport/auth:** an icapserver-owned Unix domain stream socket
  (`analysis.eventSink.socketPath`, default
  `/run/eblocker-icap/device-events.sock`, mode `0600` `icapd:icapd`). Both Go
  services run as `icapd` and connect locally; there is no TCP port, no HTTP
  filter/route, no external ICAP client and no credential/token to leak.
  The default `/run/eblocker-icap` directory is provisioned by systemd via
  `RuntimeDirectory=eblocker-icap` + `RuntimeDirectoryMode=0700` on
  `icapserver.service` (owned `icapd:icapd`); the sink never changes
  permissions of existing/shared parent directories (only a leaf directory
  it creates itself gets 0700, files are always 0600), and a startup failure
  increments a visible startup-failure counter and logs a warning (sources
  stay honestly `not_instrumented`).
  Message format is strict JSON (size cap 64 KiB, max 32 events/message,
  per-source rate cap, connection cap/timeout); the sink re-validates every
  field against its own allowlist (never trusting the sender to sanitize):
  unknown/content-like fields, URL paths/queries/credentials, wrong
  version/source/stage/transport/decision, stale timestamps and invalid IPs
  are rejected without logging payload data.
* **Inert gating/lifecycle:** the sink publishes an atomic `0600`
  registration file (`analysis.eventSink.statePath`, default
  `/run/eblocker-icap/device-analysis-active.json`) containing only device
  ids: the union of active `DEVICE_ANALYSIS` run device ids and enabled
  devices with `domainRecordingEnabled=true`. It is refreshed every 2 s (and
  on device changes), and removed when neither active runs nor recording
  devices remain (run finish/cancel/expire/remove, recording toggled off for
  all devices, Developer Mode deactivation/clear, factory-reset clear and
  icapserver shutdown/stale startup). The Go services poll it (freshness
  15 s), stay completely inert while the list is empty (TLS-forwarder also
  checks the exact device id; quic-proxy client-ip messages are still
  resolved/dropped per device at ingest), and send content-free
  `{v:1,source,type:"heartbeat"}` heartbeats only while the gate is active.
  Heartbeat freshness (10 s TTL) drives conditional availability
  per service/stage: `measured` with real events, `no_data` while the stage
  source is registered with no events (`TLS_HANDSHAKE` requires the
  tls-forwarder heartbeat, `QUIC` requires quic-proxy; quic-proxy-only
  heartbeat does not claim TCP TLS coverage), `not_instrumented` when that
  source is not registered (service down/old binary).
  The receiver validates attribution via `DeviceService` and ingests events
  only for a known, enabled device with an active analysis run and/or
  `domainRecordingEnabled=true` (unknown/disabled/off devices and
  content-like payloads are dropped silently without logging payloads), and
  re-validates the device state again in the ingest worker so batches queued
  while recording is toggled off, the device disabled or deleted are dropped
  instead of persisted.
  Run events still go only to the run-scoped #99 recorder; recording-enabled
  devices independently receive metadata-only `FilterDecisionRecorder`
  connection rows (`kind="connection"`, layer `TLS`/`QUIC`, source
  `sink-tls`/`sink-quic`, `rule.type="none"`) even without a run. When both
  apply the same event feeds both recorders once. Sender-reported drops and
  sink pre-queue overflow for recording-only devices are accounted via
  `FilterDecisionRecorder.recordDroppedEvents` (visible in
  `coverage.dropped`/`truncated`); post-purge writes are blocked by the
  recorder's purge generation/existence guard.
* **Metadata-only payload:** TLS-forwarder emits `TLS_HANDSHAKE` events for
  upstream uTLS handshake attempts (`source:"tls-forwarder"`,
  `domain` host only, `port`, `transport:"tcp"`, `latencyMs`, decisions
  `ok|failed|timeout|blocked`) attributed via the local
  `X-eBlocker-Device-Id` header set by `UpstreamTlsForwarderProcessor` from the
  session device and scrubbed before any upstream request (client-supplied
  values are rejected/removed). QUIC-proxy emits `QUIC` events for HTTP/3
  requests/Extended CONNECT policy outcomes (`source:"quic-proxy"`, SNI host
  only, port 443, `transport:"quic"`, request latency, decisions
  `allowed|blocked|error|unsupported`) and `TLS_HANDSHAKE` events for the
  inner QUIC TLS handshake outcome (`ok` after handshake completion,
  `failed` when the connection closes before completion, `blocked`/`failed`
  for invalid SNI/legacy ECH/certificate rejection; exactly one event per
  handshake — ClientHello rejections are deduplicated from the connection
  close path). ICAP REQMOD prepared/modified responses are classified by
  real outcome (instrumentation only): origin 200 responses delivered by the
  TLS forwarder are `allowed` (as is ICAP 204 fallback), while eBlocker
  block/redirect/no-content substitutes (`307 about:blank`, `303` redirect
  without Content-Type, `204` no-content with `Access-Control-Allow-Origin:
  *`, empty blocked HTML/CSS substitutes, eBlocker one-pixel block SVG) are
  `blocked`; classification inspects response metadata only in memory and
  never copies content into events/logs; client attribution uses
  the client IP only inside the local envelope, is resolved to the device id
  at ingest and is never stored, logged, audited or put into Redis. No URL
  paths/queries, headers, cookies, bodies, payloads, keys/certificates or
  client IP are persisted in events; the #99 event schema v1 is unchanged
  (persistent PF connection rows add only the optional `kind` to the filter
  decision event schema v1).
* **Bounded/fail-open and drops:** both Go services enqueue events on a
  bounded non-blocking channel (256 events; drop-oldest-side counter on
  overflow, failed sends counted, short dial/write timeouts) so proxy
  traffic never blocks on an absent/slow sink; worker batches up to 16
  events per device/client and reports sender dropped counts in the next
  envelope. Icapserver ingests asynchronously through a bounded queue
  (1024) into the run-scoped recorder and/or the persistent decision
  recorder; run queue/ingest drops are accounted in the run's `dropped`
  counter and reflected in progress, summary and the `SYSTEM` dropped
  marker (persistent decision queue/storage drops are reflected in
  `pf:decisions` metadata/coverage). Sequence ordering, final snapshots and
  markers remain recorder-owned.
* **Timeline/summary/comparison:** `TLS_HANDSHAKE`/`QUIC` events group into
  "Vorgänge" by device+domain+proximity, appear in `stageCounts`/`events`
  and in `connections` entries with `stage` and `decision`; summary
  `countsByStage`/`sources[]`/`availability[]` use the conditional semantics
  above; comparison exposes measured `tls {before/during/delta.handshakes}`
  and `quic {before/during/delta.connections}` metrics when instrumented or
  events exist (still `insufficient_data` below 3 samples per side) and
  `missing/not_instrumented` otherwise.
* **CNAME/resolver result:** `DNS_CNAME` remains `not_instrumented` and
  resolver attribution is not added to existing events — per-query CNAME
  chains/resolver answers are not genuinely observable in icapserver's path
  without packet capture (forbidden), and fabricating them is explicitly
  avoided.
* **Config/ops:** two P4.2 keys (`analysis.eventSink.socketPath`,
  `analysis.eventSink.statePath`; configuration reference **457 keys**
  overall), no new Redis keys (persistent connection rows reuse
  `pf:decisions:*`), no new ports; `/run/eblocker-icap` is provisioned by
  systemd `RuntimeDirectory` on `icapserver.service` (packaging test
  asserted) and existing/shared parent directories are never chmodded.
  Startup failures are logged and counted (`startupFailures`). Runbook
  troubleshooting covers socket/state file permissions, `systemctl status`
  of both Go services and heartbeat-driven `not_instrumented`/`no_data`
  explanations.
### P3 Tor-Doktor backend (issue #92)

The P3 (#92) backend adds a Tor read model, a proper control-protocol client
and the real `TOR_PROBE` tool on top of the F3 run lifecycle. The #92
remainder slice A (strict Tor mode enforcement, sections below) adds the
opt-in per-device fail-closed enforcement, health state machine and additive
strict endpoint. Non-strict devices keep their existing Tor routing
behaviour; saved Tor settings are never edited by probes. Configured exit
countries come from `TorController`, per-device resolver state from
`EblockerDnsServer`, device routing flags from `Device`, and device events
from `DeviceEventRecorder`. Tor UI follows separately.

* **`TorControlClient` (`common.tor`):** cookie-authenticated client on the
  existing control port/cookie (cookie read fresh on every reconnect; cookie
  and AUTHENTICATE line never logged) with control-spec framing (`250-`/
  `250+`/`250 `, data replies terminated by `.`, `650` async events skipped
  while awaiting replies), serialised requests on the shared connection,
  socket timeouts and one reconnect retry. Reads lines through a bounded
  byte reader (over-long lines rejected while reading; 4 MiB data-reply cap),
  tightens `getInfoValue` to matching `key=value` lines, and supports a
  non-extendable monotonic deadline (`withDeadlineNanos`) capping
  connect/read/retry budgets for probe runs. Implements `GETINFO
  status/bootstrap-phase`, `status/circuit-established`, `circuit-status`
  (real `BUILD_FLAGS=`/`PURPOSE=`/`TIME_CREATED=` tokens), `stream-status`,
  `traffic/read`, `traffic/written`, `GETCONF ExitNodes StrictNodes`,
  `GETINFO ns/id/<fingerprint>` (real dir-spec v3 router-status `r nick
  identity digest YYYY-MM-DD HH:MM:SS IP ORPort DirPort` parsing with
  validated IPv4 token; digest/date are never treated as an address) plus
  validated `SETCONF`/`RESETCONF`/`SIGNAL`/`CLOSECIRCUIT`. A separate persistent
  `SETEVENTS STATUS_CLIENT NOTICE WARN ERR` connection reconnects with
  bounded backoff, forwards events to the bounded Redis disturbance ring and
  records the last reconnect failure. Secret-free error keys:
  `control_unavailable`, `cookie_unavailable`, `auth_failed`, `timeout`,
  `eof`, `protocol_error`, `setevents_failed`.
* **Disturbance ring (`tor:status:events`):** last 20 sanitized events
  (`{v,at,level,event,message,processStartAt}`, no secrets/commands), TTL
  24 h; entries carry the icapserver process start so the read model labels
  `sinceLabel:"sinceRestart"` when the ring starts with the current process
  and `"retained"` when pre-restart entries are still within TTL.
  `TorDisturbanceMonitor` starts the event subscription at subsystem init.
* **Local GeoIP (`TorGeoIpDatabase`):** reads the `tor-geoipdb` files
  (`tor.geoip.v4.file`/`tor.geoip.v6.file`, defaults
  `/usr/share/tor/geoip`/`geoip6`, CSV ranges) with primitive binary search;
  no external lookup or leak-check service is contacted. Missing/unreadable
  files degrade to “exit country unknown (no local GeoIP)” warnings.
* **Read model (`GET /api/adminconsole/doctor/tor/status?deviceId=…`):**
  admin-console JWT only (read-only status needs no Developer Mode; the
  device must exist). Strict single-`deviceId` query validation (duplicate/
  unknown/malformed/control chars → 400
  `adminconsole.doctor.tor.error.invalidRequest`, >64 KiB → 413
  `adminconsole.doctor.tor.error.requestTooLarge`, unknown/invalid device →
  400 `adminconsole.diagnostics.error.invalidDevice`). Cached in memory per
  device for `tor.status.cache.seconds` (default 3 s, clamped 1..60 s;
  invalidated on TOR_PROBE completion). Fields: honest device state
  (`tor_disabled`/`not_routed`/`device_disabled` never show a misleading
  0 % bootstrap), `bootstrap {tag,percentage,summary,phase}`, `circuitEstablished`,
  `control` state/reconnect failure, `exitNodes` (configured countries vs
  actual exit circuit/relay/country via local GeoIP; `mismatch` and warnings
  `exit_country_mismatch`/`exit_country_unknown`/`no_local_geoip`/`no_circuit`/
  `control_unavailable`), `latency` (last probe ms/timestamp/target or
  "noch nicht gemessen"), `disturbance` (newest event / reconnect failure /
  "keine Störung seit <Start>"), `dnsPath` (per-device resolver chain
  `device → eblocker_dns → resolver → tor_dns_port 9053 → tor_exit` with
  `dns_not_over_tor`/`dns_tor_without_tor_routing` mismatch warnings and
  `strictFlags.strictNodes`; only the effective resolver counts, so an
  explicit non-Tor device override stays non-Tor even when the default
  resolver is `tor`), and `strictMode`/`capabilities`/`notes` with
  honest capability markers. The full field/error contract is in
  `evidence/impl-tor-doctor/api-contract.md`.
* **`TOR_PROBE` (developerMode, 30 s max/default):** real runner replacing
  the P2 placeholder descriptor (`availability:"available"`,
  `abortSupported:true`, `paramFields:["mode","confirm"]`). `mode:"path"`
  (default) probes eBlocker-owned endpoints `ipv4.eblocker.org`/
  `ipv6.eblocker.org` only: `tor_dns` via Tor DNSPort (`scope:"tor_path"`),
  `tor_transport` TCP-over-Tor via Tor's loopback HTTPTunnelPort CONNECT
  (`127.0.0.1:12347` from `torrc.template`, `scope:"tor_path"`, `over_tor`
  only on 2xx CONNECT, `blocked` on refused/501/502/timeout, resets/EOF
  `failed`, no payload; Tor's TransPort 12346 only accepts NAT original-destination
  traffic and resets direct HTTP CONNECT, so the loopback HTTPTunnelPort is
  used; note 12347 is a loopback-only unauthenticated local Tor HTTP CONNECT
  proxy, like other local Tor listeners) and `direct_host` TCP
  connect from the host (`scope:"host"`); rows carry outcome
  `over_tor|direct|blocked|unsupported|failed`, target, timestamp, latency
  and method; IPv6 unavailable is `unsupported`; TLS/QUIC bypass note
  `tlsQuicBypassNoteKey`; result includes `device{id,usesTor,state}` context
  (path probes use global Tor DNSPort even for non-Tor devices, plus
  `device_not_using_tor` note) and the first IPv4 `tor_dns` measurement
  updates the in-memory last-probe latency. `mode:"strict-abort"` requires
  `confirm:true` (boolean; otherwise 400 `invalidParams`), single concurrency
  slot (409 `conflictActiveTorProbe`/`reason:"torProbe"`), interrupts the
  Tor path at runtime via `SETCONF DisableNetwork=1` (never editing saved Tor
  settings/torrc/Redis exit countries), probes with Tor path interrupted
  (any Tor-path DNS answer is an unexpected `direct` answer; errors are
  `blocked`), and **always restores the exact previous runtime value in a
  finally guard** (`RESETCONF`/`SETCONF DisableNetwork=<previous>`, verified
  by `GETCONF` with one retry), always attempted after every SETCONF
  attempt (including OK-then-GETCONF-failure or reply-lost-but-applied) and
  including timeout/cancel/end/expire/exception; `restored`/`restoreVerified`
  are true only after GETCONF confirms, and the Redis guard
  `tor:status:abort-guard` (TTL 24 h, refreshed while retrying) is cleared
  only then. A periodic bounded-backoff recovery loop
  (`TorAbortGuardRecovery`, 2 s..60 s, stops on shutdown/Developer Mode
  deactivation and restarts on reactivation; wired into production
  `BackgroundServices.shutdown()`) retries pending restores and emits a
  content-free AUDIT line (`event=tor_abort_guard_recovered`) on success.
  Guards carry the owning process instance and run id: the recovery loop
  skips guards owned by an active run of the current process (never
  restores/clears/logs them mid-probe) and recovers only stale guards from
  previous instances or inactive runs; malformed guards are retried at most
  3 times then discarded with a best-effort default reset and audit
  (`event=tor_abort_guard_malformed_removed`). Strict abort interrupts Tor
  globally (`DisableNetwork=1`) and reports `strictAbort.interruptScope:"global"`
  plus note `strict_abort_interrupts_tor_globally`. Probe control calls are
  bounded by a hard monotonic probe deadline (remaining-budget per
  connect/auth/read/retry stage) and probe timeouts are clamped to the
  remaining budget; restore uses its own bounded 15 s restore deadline and
  completes before the strict slot is released. `strictModeEnforced` is
  taken from the real `TorStrictModeService` (enabled && enforced && state
  `OUTAGE` during the probe); strict-abort adds device-scope rows
  (`phase:"strict_abort"`, `scope:"device"`,
  `method:"device_dns"|"device_tcp"`) via the root netns/veth helper
  `eblocker-tor-probe` for IPv4+IPv6 DNS (UDP/53 to eBlocker DNS for
  `ipv4.eblocker.org` A / `ipv6.eblocker.org` AAAA) and TCP/443 to the
  endpoint literal IP. Passing requires a verified restore, real strict
  enforcement, no direct answer on any tor-path or device row, device IPv4
  DNS+TCP evidence, and IPv6 evidence or `ipv6Unsupported:true`; host direct
  egress stays informational. When weak or pending it honestly reports
  `strictModeEnforced:false`, `passed:false`,
  `result:"strict_mode_not_enforced"` (or `failed` on direct answer,
  `timeout`, `aborted`, `restore_failed`, `restore_unverified` when strict
  recovery cannot be confirmed within the bounded restore wait,
  `device_probe_unavailable` when helper setup/self-test failed and rows are
  `unsupported (probe_helper_unavailable)`, `unsupported` for control
  unavailable/already disabled). Confirmation-gated
  abort check is bounded by the 30 s run timeout; worker timeout → FAILED
  `adminconsole.diagnostics.error.timeout` with `timedOut:true`/partial
  result; cancel/end/expire keep terminal state and attach partial
  `aborted:true`/`abortReason`/`restored` result. A
  content-free `torEvent {stage:"TOR",decision,latencyMs?}` is stored in the
  run result and emitted via `DeviceEventRecorder.recordTorSummary` when a
  `DEVICE_ANALYSIS` capture is active (TOR availability now `no_data`/`measured`,
  not `not_instrumented`). Audit stays content-free (existing
  `START/PROBE/END/CANCEL/FAILED/EXPIRE` actions).
* **Reserved alias:** `POST /api/adminconsole/doctor/tools/tor-probe`
  (POST only, registered before the static catch-all, route name
  `adminconsole.doctor.tools.torProbe.route`) is equivalent to
  `POST /runs {"tool":"TOR_PROBE",…}`; body strictly
  `{tool?,deviceId,params?,origin?}` (optional `tool` must be `TOR_PROBE`),
  same Developer Mode gating, 64 KiB/413, device/params validation and 409
  handling. Registered alongside the existing `GET /api/adminconsole/doctor/tor/status`
  route (`adminconsole.doctor.tor.status.get`).
* **Strict Tor mode enforcement (#92 remainder, slice A):** per-device
  `Device.torStrictMode` (default false, Redis `torStrictMode`, v7 backup /
  legacy backup / redaction allowlist, generic device PUT preserves it).
  `PUT /api/adminconsole/tor/strict/{deviceId}` (admin JWT, strict JSON
  `{enabled,confirm}`, route `adminconsole.tor.strict.set`, registered before
  the static catch-all) requires `confirm:true` and an enabled Tor-routed
  device on enable (400 `adminconsole.tor.strict.error.confirmationRequired`
  / `notRouted` / `deviceDisabled`; 404 `deviceNotFound`; audit
  `event=tor_strict_set` content-free); disable is immediate. Enabling
  normalises the device resolver to `tor` and reconciles all layers.
  `AnonymousService.disableTor`/`enableVpn`, provider assignment and the
  device Tor/VPN switch clear the flag; device disable keeps it inactive.
  `TorStrictModeService` polls `TorControlClient` every
  `tor.strict.poll.seconds` (default 2, clamp 1..10) plus event triggers
  from `TorDisturbanceMonitor` and explicit `evaluateNow()`: boot starts
  `UNKNOWN` (fail-closed), first failure enters `OUTAGE` immediately,
  recovery needs `tor.strict.recovery.stable-polls` (default 3, clamp 1..10)
  consecutive healthy polls (control OK, bootstrap done/100 %, circuit
  established true, `DisableNetwork != 1`). Apply order: firewall IPv4+IPv6
  (new mangle `TOR-STRICT` chain jumped first in `PREROUTING` before
  `vpn-router`: IPv4 known device addresses get IP-specific ACTIVE UDP/443
  drop + RETURN, OUTAGE/UNKNOWN DNS-to-eBlocker RETURN then DROP; IPv4 MAC
  DROP rules for strict devices fail-close every other/secondary/spoofed
  IPv4 in all states incl. LAN/admin, with DNS kept IP-keyed; the sole
  ACTIVE exception before the MAC DROP is DHCP client traffic (UDP source
  68 to destination 67 from 0.0.0.0 to 255.255.255.255, subnet broadcast,
  eBlocker or gateway; OUTAGE keeps drop-all so no DHCP during outage); IPv6 in every
  state allows DNS to eBlocker only for known device IPv6 addresses, allows
  ICMPv6 ND/RS/NA 133–136 by MAC and known IPv6 only to link-local,
  link-local multicast `ff02::/16` or eBlocker destinations, then DROPs
  known IPs and strict MACs; a not-yet-known IPv6 address cannot use IPv6
  DNS until learned, while IPv4 DNS via the known IPv4 works in ACTIVE) →
  DNS blocked client list (`DnsServerConfig.strictTorBlockedIps`, CoreDNS
  `strictrefuse` view answers REFUSED for external names without forward
  while hosts/local zones still answer) → resolver invariant for every
  strict-effective device (`useTorResolver` if assigned resolver is not
  `tor`, verified before applied) → Squid ACL sync with verified reload
  outcome tracking (unknown/failed last reload forces synchronous
  `reloadNow()`) → Go state file
  `/opt/eblocker-icap/network/tor-strict.state` (atomic, 0644, no secrets)
  → only then `enforced=true`/generation. In `ACTIVE` the resolver invariant
  is normalized and verified before the firewall apply; in `OUTAGE`/`UNKNOWN`
  the fail-closed firewall snapshot, DNS blocked view and Go state file are
  applied even if resolver normalization/verification fails, while enforced
  stays false and the apply is retried (so a stale ACTIVE rule set cannot
  remain when CoreDNS may use a non-Tor resolver). Required layers are never
  silently skipped: a null/unwired firewall, DNS, Squid or state-file layer
  fails the apply; resolver verification failure keeps status
  `enforcement_pending`, other failures set `enforcement_failed`, last safe
  rules stay when a fail-closed layer itself fails, bounded retry 1 s..5 s,
  content-free AUDIT. Boot with no strict devices cleans
  stale persisted blocked DNS list/state file; device IP changes trigger
  reconcile via the device listener; delete/reset and backup restore
  reconcile. `eblocker-quic-proxy` rejects strict client IPs at handshake
  and `eblocker-tls-forwarder` rejects `X-eBlocker-Device-Id` of strict
  devices via the state file (defense-in-depth; firewall primary, ~1 s
  mtime cache, missing/invalid → warn only). Shutdown stops the scheduler
  but never removes fail-closed rules; Developer-Mode deactivation does not
  stop enforcement. Redis `tor:strict:state` is informational only and
  never trusted to skip fail-closed at startup. Status `strictMode` reports
  real `supported/available/enabled/enforced/failClosed/state/reason/
  outageSince/lastTransitionAt/appliedAt/generation/blocks`,
  `plannedBlocks=[]`, `capabilities.strictModeEnforcement=true`, note
  `strict_mode_enforced`; the resolver invariant uses the effective resolver
  (`assigned override ?? default resolver`) in normalization, verification,
  signature and live `isEnforcedFor` (global default resolver `tor` without
  per-device override enforces normally with no pending/reapply loop);
  `ACTIVE` normalization/verification runs before the firewall apply, while
  `OUTAGE`/`UNKNOWN` always applies the fail-closed snapshot and DNS blocked
  view/state file first and still requires normalization + verification
  before `enforced=true` (failed applies are retried even if the old applied
  signature matches).
  Strict-abort precondition: target must be
  strict-enabled, enforced and global state `ACTIVE` before any control
  command/`SETCONF`, otherwise it no-ops with `strict_mode_not_enabled` /
  `strict_enforcement_not_applied`; restore verification requires applied
  ACTIVE + enforcement (not only healthState). Minimal UI/i18n token mappings
  were added so the delivered Doctor Tor card shows enabled/disabled/pending/
  failed honest labels instead of the old deferred fallback.
* **Strict Tor mode probes (#92 remainder, slice B):**
  `TorTcpEgressProbeService` probes Tor's loopback HTTPTunnelPort CONNECT
  interface (`127.0.0.1:12347`, loopback-only, unauthenticated local Tor
  HTTP CONNECT proxy like Tor's other local listeners; Tor's TransPort 12346
  resets direct HTTP CONNECT) for `ipv4.eblocker.org:443` only
  (`method:"tor_transport"`, `scope:"tor_path"` in path and strict-abort; no
  payload, no external ICAP client, local loopback-only probe; 2xx
  `over_tor`, refused/501/502/timeout `blocked`, resets/EOF/malformed
  `failed`, never claims `direct`; capability `torTcpEgressProbe=true` only
  when the probe service is wired/available, not based on `tor.port`).
  `TorDeviceProbeService` invokes the packaged root helper
  `/opt/eblocker-icap/scripts/eblocker-tor-probe` through the existing
  ScriptRunner/`ScriptRunnerUnix` sudo wrapper: lazy idempotent `setup`
  starts a small long-lived holder process with `unshare -n` (falling back
  to `unshare -Un` with non-root uid/gid map `0 65534 1` when CAP_SYS_ADMIN/
  CAP_SETFCAP are absent) plus a veth pair (`ebtorp0`/`ebtorp1`, host side has
  no IP, no packet capture) and configures/runs probes through `nsenter -t
  <pid> [-U] -n`; this avoids `/run/netns` mount propagation/CAP_SYS_ADMIN
  and works under the `icapserver.service` sandbox. Self-test verifies
  holder/netns/link presence and UP; `probe-v4`/`probe-v6` inject packets
  with the device source IP (temporary host /32 or /128 route + permanent
  neighbor to the veth peer, cleaned up on exit; no LAN ARP/ND), strict
  argument validation, bounded timeout, one-line JSON result
  (`connected|refused|timeout|no_route|send_failed|answer|refused_dns|
  servfail|timeout_dns|unexpected_answer|unexpected_response` +
  latency/addresses); `teardown` kills the holder process, removes veth/
  routes/neighbors/state/pid file. Startup (`@SubSystemInit`) and teardown
  reconcile stale holder/veth/route/neighbor artifacts after SIGKILL/crash.
  Endpoint literals are resolved and the icapd allowlist is written before
  `SETCONF DisableNetwork=1`/helper use. The probe ingress veth `ebtorp0` is
  not an interface-wide bypass: firewall generation adds strict-device-source
  NAT rules there (eBlocker DNS UDP/TCP 53 -> CoreDNS local port and IPv4 TCP
  -> Tor DNAT for known strict-device IPs; IPv6 strict DNS redirect) and
  fail-closed filter rules that accept only the redirected CoreDNS/Tor local
  ports for those sources, drop all other `ebtorp0` input and reject all
  `ebtorp0` forwarding in every strict state (including no strict devices).
  Thus `device_dns` reaches the real CoreDNS strict/Normal path (answer,
  REFUSED or timeout, never local `send_failed`), `device_tcp` uses Tor in
  strict ACTIVE and is blocked in OUTAGE, and no direct probe-ingress leak
  path exists. The probe watchdog/parent-death path
  also kills the holder and removes veth/netns/state/pid file (and a failed
  PID-file write stops the just-started holder); its cleanup only runs after
  acquiring the helper command lock `/run/eblocker-tor-probe.lock` (0600)
  non-blockingly and matching the runtime generation in
  `/run/eblocker-tor-probe.owner`, so a stale watchdog from a SIGKILLed probe
  cannot kill/delete a newly started holder/veth/state. Startup/teardown
  reconcile stale artifacts. Dependencies: `iproute2`, `python3` and
  util-linux (`unshare`, `nsenter`, `setsid`).
  `TorDeviceLeakProbeService` builds the four device rows; helper setup is
  triggered lazily inside the developer-gated `TOR_PROBE` (status before
  first successful setup reports the capability false with the honest
  unavailable note; setup failure is retried on the next explicit use, not
  sticky), helper unavailable → capability `deviceBoundLeakProbe=false`,
  note `device_bound_probe_unavailable`, rows `unsupported
  (probe_helper_unavailable)`; helper timeout/crash → rows `failed`, restore
  still runs; teardown on shutdown/abort plus startup stale-artifact cleanup.
  Helper dependencies: Debian 12 `iproute2` (veth/route/neigh) and
  `python3` (probe sockets, DNS validation, allowlist parsing). Local-send /
  no-route helper results (`send_failed`/`no_route`), SERVFAIL and
  non-A/AAAA/unexpected DNS replies (`unexpected_answer`/
  `unexpected_response`) map to `failed` rows, never valid blocked evidence;
  only observed `blocked/timeout` or `blocked/refused` counts. DNS replies
  validate transaction ID, QR bit, connected source address/port and echoed
  question. Endpoint IPv4/IPv6 literals and eBlocker addresses are
  pre-resolved/snapshotted before `SETCONF DisableNetwork=1`; a failed
  lookup fails closed (`failed/endpoint_unresolved`) instead of silently
  setting `ipv6Unsupported` (only missing device/eBlocker IPv6, no global
  IPv6 route, or genuinely absent AAAA record marks IPv6 unsupported). The
  helper enforces caller real-UID `root`/`icapd`, source IP membership in
  the strict state file, destination membership in the icapd-written 0600
  `/opt/eblocker-icap/network/tor-probe-targets.json` allowlist (eBlocker
  DNS IP for UDP/53, resolved endpoint literal for TCP/443), and
  serializes with `flock`. It refuses to clobber a pre-existing host route/
  neighbor for the probe source (`source_route_conflict`/
  `source_neighbor_conflict` fail closed honestly), keeps the temporary host
  `/32`/`/128` route window minimal, and cleans routes/neighbors/state via
  EXIT/INT/TERM/HUP traps plus a watchdog process (`/run/eblocker-tor-probe.state`
  token check, guarded by `/run/eblocker-tor-probe.lock` ownership and the
  `/run/eblocker-tor-probe.owner` generation so stale watchdogs leave newer
  runtimes untouched) so SIGKILL/restart cleans stale state. Status/`TOR_PROBE`
  capabilities flip only from real readiness, and `probes_host_scope_only`
  is omitted once device-bound probes are ready; result adds
  `strictAbort.deviceBoundLeakProbe`, `ipv6Unsupported` and rows with
  `scope:"device"`. No new config keys (reference stays 457); helper path is
  the fixed packaged script. UI labels for these new tokens remain slice C.
* **Control client reliability:** `TorControlClient` consumes the trailing
  same-code final status line (`250 OK`/`650 OK`) after every `+` data block
  in commands and events, validates multiline continuation codes/terminators
  and rejects malformed/truncated replies as `protocol_error`/`eof`; raw
  byte-level Tor control server tests cover `GETINFO circuit-status` data
  block + trailing `250 OK` with sequential commands, multiline/data/error
  forms and malformed/truncated cases (prevents persistent-connection
  desync seen on Tor 0.4.9.18).
* **Known strict-mode identity/reload residuals:** MAC randomization or a
  MAC change plus a new IP makes the client indistinguishable from a new
  device (new device ID without `torStrictMode`), so it is not protected by
  the previous strict setting. CoreDNS strict blocking remains IP-keyed and
  an unlisted client falls through to its global default resolver; the
  firewall MAC/IP DROP is therefore the fail-closed boundary, leaving a
  narrow config-reload window when a newly learned IPv6/IPv4 address is
  allowed through the firewall before the asynchronous CoreDNS reload
  completes. A follow-up may defer the firewall DNS allowance until DNS config is
  applied or add CoreDNS fail-closed handling for strict deployments. ACTIVE-only DHCP exception keeps leases renewing; an expired
  lease in OUTAGE or a DHCP server reachable only by unicast outside
  broadcast/eBlocker/gateway destinations remains blocked (documented
  tradeoff).
* **Config/ops:** four new keys at P3 (total **453** then; P4.2 later adds
  two keys, then strict mode adds two, reference now **457**):
  `tor.status.cache.seconds=3` (1..60),
  `tor.geoip.v4.file=/usr/share/tor/geoip`,
  `tor.geoip.v6.file=/usr/share/tor/geoip6`,
  `tor.probe.timeout.millis=2000` (250..10000),
  `tor.strict.poll.seconds=2` (1..10, 0 → default),
  `tor.strict.recovery.stable-polls=3` (1..10, 0 → default). Redis keys:
  `tor:status:events`, internal `tor:status:abort-guard`, informational
  `tor:strict:state`.
* **Deferred/residuals (honest):** slice C Tor UI landed separately in
  #176; VPN/Tor hub live telemetry; UDP/53-over-TCP variant for device DNS
  probes (UDP evidence used to stay inside the 30 s probe budget); #99
  `DEVICE_ANALYSIS` remains placeholder. Device probes use a brief host
  `/32`/`/128` route + permanent veth neighbor while a probe runs (never
  overwriting an existing route/neighbor; conflict fails closed; watchdog/
  stale cleanup removes crash residue; brief host→probed-IP redirection
  window documented). Helper policy requires strict-state source allowlisting;
  local processes other than root/icapd are rejected by the real-UID check;
  a compromised `icapd` could still call the wrapper (existing root-helper
  trust model). `iproute2`+`python3` are required on the appliance.

### P1 statistics hub backend (issue #95)

The read-only hub API lives under
`/api/adminconsole/developer/statistics/{overview,devices,dns,firewall,https,vpn-tor,system}`
(GET only, admin-console JWT, active Developer Mode via `requireActive()` →
`403 adminconsole.developer.error.inactive`; routes are registered before the
static GET catch-all). Data comes from existing services only; missing data,
missing time resolution and non-window-scoped counters are marked explicitly
instead of fabricated. No mutations, no new Redis keys, no new config keys
(`docs/configuration-reference.md` stays at 457 keys), no content or secrets
in responses/logs, no Tor control-protocol work and no DNS resolver changes.

* **Context query:** flat `preset|from|to|compare|unit|deviceId` (same
  semantics as F1 `AnalysisContextRequest.fromQuery`/`AnalysisWindow`):
  presets `15m|1h|6h|24h|7d`, custom ISO `from`+`to`, compare
  `none|previous|sameTimeYesterday|sameTimeLastWeek` (default `previous`),
  unit `auto|minute|hour|day`, `deviceId` omitted/`all` or one existing
  device. `AnalysisWindow` resolves, clamps to `captureStart`/now, computes
  the comparison window, bucket seconds, timezone and device validation.
  Strict query validation rejects unknown/duplicate keys, malformed percent
  escapes and control characters with `400
  adminconsole.statistics.error.invalidRequest`; queries/bodies >64 KiB
  return `413 adminconsole.statistics.error.requestTooLarge`. F1 errors
  (`adminconsole.diagnostics.error.invalidContext|invalidDevice|rangeUnavailable`)
  are reused; bad input never produces a 500 or raw Jackson text.
* **Envelope:** every response returns `context` (effective F1 echo:
  `from,to,compareFrom,compareTo,bucketSeconds,timezone,deviceId,captureStart,bootTime,scope,sources`),
  a top-level `sources:[{id,status,reason,captureStart}]` array (same entries
  as `context.sources`), `deviceFilter` (including optional
  `unfilteredFields` when a block such as since-boot totals could not be
  device-filtered), `sinceBoot` and endpoint fields. Overview and DNS resolve
  the same `dns.resolver` source status (`measured`/`partial`/`missing`:
  measured plus missing-only resolvers → `partial`/`partial_sources`; a
  partial resolver contributes its own reason, e.g.
  `no_time_resolution`; only-missing → `missing` with the resolver reason;
  only-measured → `measured`). Overview DNS KPI comparisons also propagate
  resolver compare-source failures/limitations (`unavailable/source_unavailable`
  or `unavailable/no_time_resolution`) to match the DNS endpoint instead of
  reporting `insufficientData`; `insufficientData/no_data` is used only when
  the comparison fetch succeeded but a window had no data.
  Null JSON fields are omitted by the server serializer; clients treat an
  absent field as null. Timestamps are ISO-8601 UTC strings.
* **Sources/markers:** source `status` is `measured|partial|missing` with
  stable reasons such as `no_data`, `source_unavailable`,
  `no_time_resolution`, `not_instrumented`, `not_window_scoped`,
  `unsupported_device_filter`, `device_filter_partial`,
  `window_too_short`, `missing_timestamps`, `occurrences_truncated`,
  `no_denominator` and `partial_sources`. Values/series carry their own
  `status`/`reason`/`captureStart`; `snapshotOnly`/`snapshotOnlyFields` mark
  fields without a time axis.
* **Comparison:** each count KPI/row provides `comparison {status, reason,
  compareValue, delta, deltaPercent, compareFrom, compareTo}`. `ok` with
  absolute/percent delta only when both windows have data; otherwise
  `insufficientData` (no delta) or `unavailable` (`no_comparison`,
  `snapshot_only`, `not_window_scoped`, `no_time_series`). `deltaPercent` is
  null when the comparison value is 0; percentages are rounded to two
  decimals. Snapshot states (Tor/update/system) and single-window checks use
  `unavailable` with `snapshot_only`.
* **Since-boot separation:** `sinceBoot` items
  `{id,value,unit,scope:"sinceBoot",reference,referenceKind,status,reason}`
  (reference kinds `boot`, `lastRestart`, `lastFlush`, `lastReset`,
  `recordingStart`) are never mixed into window series, KPI cards or
  comparison deltas. They include `system.uptimeSeconds`,
  `dns.cache.restarts|flushes|lastFlush|lastRestart`,
  `firewall.total.queries|blocked` (filter total counters, reference =
  last reset) and `firewall.recording.*` (reference = recording start, marked
  `partial`/`no_time_resolution` pre-#97).
* **Subtabs:** `overview` aggregates KPI cards (`dns.queries`,
  `dns.timeouts`, `filter.blocked`, `filter.allowed`,
  `firewall.partiallyBlocked`, `https.errors`, `tor.state`,
  `update.state`, `system.state`) with unit, capture start, comparison and
  link hints, plus the since-boot strip. `devices` returns admin-scoped rows
  (device id/name/IPs/enabled/online, window requests/blocked/allowed from
  filter statistics, partially blocked domain count from the recorder,
  lastSeen with `no_data` marker, recording state + start/end, Tor/VPN
  routing flags, device-analysis link hint) bounded to 500 rows. `dns`
  returns per-resolver nameserver summaries and bucketed series
  (valid/invalid/timeout/error, median/average/min/max/rating when the
  aggregate is available; comparison points/summary), cache hits/misses/hit
  rate with unknown denominator → null + `no_denominator`, snapshot vs
  since-boot cache counters, bounded local DNS zone stats, and accepts
  deviceId but marks the filter unsupported (`unsupported_device_filter`)
  because resolver statistics are global. `firewall` returns window totals
  from `FilterStatisticsService` with a minute-resolution series, domain
  totals/top domains (cap 50) and recording range from
  `DomainRequestRecorder` marked `partial`/`no_time_resolution` pre-#97,
  recording state, comparison and since-boot totals. `https` returns SSL
  failure domains in the window (by stored occurrences/last occurrence,
  cap 100) with categories `CERT_ERROR|TLS_RESET|OTHER` from #101 mapping,
  app-module matches (cap 20), recording toggle state, untimed/truncated
  markers, comparison, and link hints to SSL fails/exceptions; device filter
  is partial (`device_filter_partial`) because occurrences are
  connection-level. `vpn-tor` returns best-effort Tor state (enabled/routed
  flag, existing control-connection boolean, exit-node countries), routed
  devices with configuration-derived DNS path (`tor|vpn|default`), VPN
  profiles/status (no credentials/descriptions), active VPN routing, VPN
  server status and explicit `missing`/`not_instrumented` markers for F4
  bootstrap/exit/latency/last-disturbance telemetry (P3). `system` returns a
  bounded snapshot (uptime, load, memory, disk, interfaces/routes, service
  states, update status + last update time, recent event types/timestamps
  without event details), `sinceBoot` uptime, and comparison
  `unavailable`/`no_time_series`; device filter is unsupported.
* **Device filter:** `devices`, `firewall`, `overview` (filter/recorder/HTTPS
  parts) apply the effective device; `https` and `vpn-tor` apply it partially
  (`device_filter_partial`); `dns` and `system` echo `context.deviceId` and
  report `deviceFilter {supported:false, applied:false,
  reason:"unsupported_device_filter"}` plus a `deviceFilter` source marker.
* **Caching/limits:** in-process response cache TTL 10 s, at most 64 entries
  (LRU eviction), keyed by endpoint + canonical context query (including
  deviceId/compare/unit/range), never sharing across endpoints or device
  filters; cache holds read-only admin-scoped responses. Series are capped at
  240 points (effective resolution may be coarser than `context.bucketSeconds`
  via `resolutionSeconds` when explicit units or a longer DST sameTime*
  comparison window would exceed the cap); all series points are end-bounded
  within their window (DNS final buckets crossing the window end are clipped;
  counts are computed exactly from aggregate differences and latency/rating
  are omitted on the clipped tail; firewall minute bins are clipped to the
  requested bounds). If exact DNS clipping is unavailable, the source reports
  `partial`/`no_time_resolution` instead of contaminated counts. Firewall
  domain totals/top domains are aggregated per unique domain (`domains.total
  == totalDomains`, mixed DNS across devices is `partiallyBlocked`), and
  device-filtered since-boot filter totals are computed from the last-reset
  timestamp with device IPs only when the last reset lies within the
  filter-statistics retention (`filter.stats.days`, default 7 days; cutoff =
  start of day minus the raw configured retention, mirroring counter pruning
  without clamping — `0` means start of today, negative values mean a future
  cutoff and always fall back). If the last reset predates that retention
  cutoff, the filtered scan fails, or no device IP exists, the retained scan
  is not reported as measured: global totals remain visible but marked
  `partial`/`device_filter_partial` with `deviceFilter.unfilteredFields` and
  `deviceFilter.partial:true` (same for the overview since-boot strip). A
  null `totalStats.begin` falls back to the boot reference/kind
  (`reference = bootTime`, `referenceKind:"boot"`). VPN profile truncation has its own
  `vpnProfilesTruncated` flag; `routedDevicesTruncated` only describes
  routed devices. List outputs are bounded (500 devices, 50 top domains, 100
  failures, 20 apps, 50 local zones, 4 resolvers/nameservers, 50 VPN
  profiles, 50 services, 20 events, 32 interfaces, 64 routes, 50 packages).
* **Extensions:** P3 (#92) can replace the `missing` Tor telemetry entries
  with measured F4 status. Exact request/response schemas for the follow-up
  Vue hub shell (`DeveloperPage.vue` sixth tab `statistics`, subtabs
  Übersicht/Geräte/DNS-Resolver/Firewall/HTTPS/VPN-Tor/System-Updates,
  shared `AnalysisToolbar.vue`, URL state) are in the implementation
  evidence `api-contract.md`.

### P1.5 statistics hub DNS/firewall/HTTPS aggregates (issue #96)

Additive, backwards-compatible extension of the P1 hub endpoints (all
existing fields, ids, statuses and semantics above stay unchanged; no new
config keys, 457-key config reference unchanged). The DNS cache window
extension adds the additive CoreDNS Redis hash `dns_cache_bins` alongside
the unchanged legacy `dns_cache_stats` hash:

* **DNS timeout breakdown + aligned comparison series:** every resolver and
  nameserver adds `timeouts {count, total, ratePercent, rateStatus,
  rateReason, compareCount, compareTotal, compareRatePercent, comparison,
  rateComparison}`. Counts come from existing `NameServerStats` timeout/
  total counters; `ratePercent` is emitted only with a known denominator
  (otherwise `rateStatus:"missing"`; `rateReason:"no_denominator"` only when
  the source is available with total 0, otherwise the source reason
  `no_data`/`source_unavailable` is used); `comparison` compares timeout counts and `rateComparison` compares rates
  (delta = percentage points) using the same comparison markers as P1 and
  mirroring resolver/nameserver compare failures or bucket-guard limits
  (`unavailable/source_unavailable`, `unavailable/no_time_resolution`).
  Each DNS series point also adds `total` and `timeoutRatePercent`. A new
  top-level `compareSeries[]` provides aligned comparison series per
  nameserver (`id:"dns.compare.<resolver>.<nameServer>"`, a separate
  namespace so it can never collide with `dns.resolver.*` window series ids,
  plus `windowSeriesId`, `resolver`, `nameServer`, `scope:"compare"`,
  `from`/`to` = compare bounds, `status`/`reason`, `resolutionSeconds`,
  `points` mirroring `series.comparePoints`, ≤240 points inside
  `[compareFrom, compareTo]`); nameserver entries expose
  `compareSeriesId`. `compare=none` keeps entries with
  `unavailable`/`no_comparison` and empty points.
* **DNS cache windowed counters and since-boot split:** CoreDNS `cachestats`
  keeps writing the legacy cumulative `dns_cache_stats` hash unchanged
  (`hits`, `misses`, `window_start`, `window_end`, `last_restart`,
  `restarts`, `last_flush`, `flushes`) and additionally accumulates
  unpublished hit/miss deltas per UTC minute bin, flushing them every 5 s
  to the Redis hash `dns_cache_bins` (fields
  `<binStartEpochMillis>:hits`/`<binStartEpochMillis>:misses`; bins kept for
  at least 24 h + one bin, once-per-minute trim, 26 h key TTL refreshed on
  writes). A confirmed cache flush (`ResetDefaultRecorderCounters`) drops
  only unpublished deltas; already published bins stay as history. At most
  5 s of unpublished deltas can be lost on crash/restart/Redis failure; the
  hub exposes `resolutionSeconds:60`, `flushIntervalSeconds:5` and a
  `coverageNote` so this bound is visible. Legacy cache fields
  (`hits/misses/totalLookups/hitRate/hitRateStatus/windowStart/End/
  windowStatus/comparison/sinceBoot`) remain byte-compatible snapshots
  (`partial`/`not_window_scoped`). When `dns_cache_bins` is present the hub
  adds `cache.windowScoped:true` and fills `cache.windowCounters` from bins
  overlapping `[from,to]` and the comparison window: `status/reason`,
  `from/to/captureStart`, `firstBin/lastBin` (earliest/latest bin in the
  store), `coveredFrom/coveredTo`, `binsIncluded`, `boundaryBins`/
  `boundaryPartial` (edge-crossing bins are included and marked partial),
  `coveragePartial` (window starts before first bin or ends after collection
  end), `retentionTruncated` + `retentionSeconds:86400` (requested window
  starts before the 24 h bin retention), `hits/misses/totalLookups`,
  `hitRate` only with `totalLookups > 0` (otherwise `hitRateStatus:"missing"`
  and `hitRateReason:"no_denominator"`, or `no_data`/`source_unavailable`
  when the source is missing), compare counts/rates and four comparison
  objects (`comparison` for total lookups, `hitsComparison`,
  `missesComparison`, `hitRateComparison`, delta in percentage points for
  the rate; `ok`, `insufficientData/no_data`, `unavailable/no_comparison`
  or `unavailable/source_unavailable`). Window status priority:
  `partial/retention_truncated` > `partial/coverage_partial`
  > `partial/boundary_partial` > `measured`; empty overlapping window →
  `missing/no_data` with null counters; Redis read failure →
  `missing/source_unavailable` and `windowScoped:false` +
  `windowScopedReason:"source_unavailable"`. If no bins exist (old CoreDNS
  or source without bins), the legacy fallback is kept:
  `windowScoped:false`, `windowScopedReason:"no_time_dimension"`,
  `windowCounters.status:"missing"`/`reason:"no_time_dimension"` (or the
  cache source reason `no_data`/`source_unavailable`), `binsStatus:"missing"`,
  `binsReason:"no_time_bins"`, comparison
  `insufficientData/not_window_scoped` (or `unavailable/no_comparison`).
  Unknown/malformed bin fields are ignored defensively; no cache counters
  are fabricated. A `dns.cache.window` source entry mirrors
  `windowCounters.status/reason` and its `captureStart` is `firstBin` (or
  the analysis capture start when no bins exist).
* **Firewall bin-windowed domain aggregate:** a new additive
  `windowDomains` block is built from the recorder's timestamped bins
  (`DomainRequestRecorder.getRecordedDomainBins`, persisted + current bins,
  `domainRecorder.binLengthInSeconds` default 3600 s). It aggregates unique
  domains across the selected devices for bins overlapping `[from,to]`,
  with `status:"partial"`, `reason:"bin_resolution"`, `resolutionSeconds`
  (bin length when uniform), `from`/`to`, `coveredFrom`/`coveredTo`,
  `binsIncluded`, `boundaryBins`/`boundaryPartial` (bins crossing window
  edges), `domains` summary, `topDomains` and `totalDomains`; empty bins →
  `missing`/`no_data`, recorder failure → `missing`/`source_unavailable`
  (or `partial` if other devices still contributed). Legacy `domains`/
  `topDomains` stay the full-recording snapshot (`partial`/
  `no_time_resolution`); per-request PF time resolution is provided
  separately by the always-on #97 filter decision recorder/API (P1.6 below),
  while these legacy aggregate blocks remain unchanged. Source id
  `domain.recorder.window`. Legacy `recorded_domains:device:<mac>:*` bins
  (Redis, history archive and in-memory current bin) are purged on device
  delete and device reset by the `DomainRequestRecorder` `DeviceService`
  listener (`@SubSystemService(EVENT_LISTENER, initPriority=6)`, idempotent
  `@SubSystemInit init()`, fail-open; validated canonical `device:<mac>` id,
  other devices/non-device keys untouched), so re-adding the same MAC starts
  with a clean legacy aggregate; per-device purge generations reject in-flight
  and queued pre-purge writes (`DomainRecordingService` captures the generation
  at enqueue), while post-purge requests record normally; purge failures are
  accepted fail-open residual with an explicit warning until TTL. The dashboard
  view reset (#109) remains non-destructive.
* **HTTPS windowed failure series:** the HTTPS response populates the
  envelope `series` with `https.failures` (unit `count`, effective bucket
  grid/`resolutionSeconds` ≤240 points clipped to the window and comparison
  bounds). Points are `{from,to,count,certError,tlsReset,other}` aggregated
  from stored `FailedConnection.occurrences` timestamps (categories from the
  #101 mapping); `comparePoints`/`compareStatus`/`compareReason` mirror the
  HTTPS comparison. Untimed connections stay out of buckets
  (`untimedConnections`, `missing_timestamps`), truncated occurrence lists
  keep `occurrences_truncated`, device filtering keeps
  `device_filter_partial`; those source markers propagate to
  `series.status`/`reason`. Unavailable source → `missing`/
  `source_unavailable` with empty points; empty data still returns a zeroed
  series with `insufficientData`/`no_data` comparison. Legacy `failures`,
  `categories`, `apps`, `comparison`, markers stay unchanged.

### Access

* **Root password**: set/change via the Developer page (minimum 8 characters,
  confirmation; password is passed to the `developer_root_password` helper on
  stdin only and never logged). The helper runs `chpasswd` in a transient root
  systemd unit outside the icapserver sandbox and unlocks the root account.
* **SSH**: toggle enable/disable and show enabled/running/listening/root
  password/key status. Enabling requires a root password or at least one
  authorized key (HTTP `409` otherwise). The `developer_ssh` helper writes
  `/etc/ssh/sshd_config.d/10-eblocker-developer.conf` (`PermitRootLogin yes`,
  `PasswordAuthentication yes`, `PubkeyAuthentication yes`,
  `AuthorizedKeysFile /etc/ssh/eblocker-developer/authorized_keys`), generates
  missing host keys with `ssh-keygen -A` and runs
  `systemctl enable --now ssh.service`; disabling removes the drop-in and runs
  `systemctl disable --now ssh.service ssh.socket`.
* **SSH keys**: table of authorized keys (type, comment, SHA256 fingerprint)
  in `/etc/ssh/eblocker-developer/authorized_keys` (`0600`, directory `0700`),
  validated with `ssh-keygen -l -f` and allowlisted key types
  (`ssh-ed25519`, `ssh-rsa`, `ecdsa-sha2-nistp256/384/521`).
* **Web console**: full-height xterm.js terminal (bundled locally, no CDN)
  opened from the Developer page. `POST .../console/ticket` issues a one-time
  30 s ticket bound to the admin session; the Jetty WebSocket endpoint streams
  a fixed 100x30 PTY running `/usr/bin/login` as root (root password/PAM
  login). One PTY per connection; idle timeout 15 minutes; closing the page or
  disconnecting terminates the PTY. The console works independently of the SSH
  toggle.

### Logs and debug logging

* **Live logs**: allowlisted sources `system`, `squid`, `coredns`, `unbound`,
  `icapserver`, `tls-forwarder`, `quic-proxy`, `certvalidator`, `journal`;
  line count clamped to 50-500; fixed `tail`/`journalctl -u <unit> -n <lines>
  --no-pager -o short-iso` commands, output capped at 64 KB. The UI polls
  every 2 s while the view is open.
* **Debug switches** (warning: debug logs may contain URLs and hostnames):
  * **Squid**: persisted flag (`debug.json` inside the developer state dir)
    makes the Squid configuration emit `cache_log /var/log/squid/cache.log`
    and `debug_options`; the helper calls `squid_reconfigure` to reload.
  * **Unbound**: drop-in
    `/etc/unbound/unbound.conf.d/90-eblocker-developer-debug.conf`
    (`verbosity: 2`) plus service restart.
  * **ICAP server**: log4j2 dynamic level in Java, no helper drop-in.
  * **TLS forwarder**: systemd drop-in
    `/etc/systemd/system/eblocker-tls-forwarder.service.d/90-eblocker-developer-debug.conf`
    with `Environment=EBLOCKER_TLS_FORWARDER_VERBOSE=1` (the binary defaults
    `-verbose` from this env var; `-verbose=false/true` overrides it) and
    restart.
  * **QUIC proxy**: systemd drop-in
    `/etc/systemd/system/eblocker-quic-proxy.service.d/90-eblocker-developer-debug.conf`
    with `Environment=EBLOCKER_QUIC_PROXY_VERBOSE=1` (adds the `-verbose`
    flag/env default; logs request method, validated SNI, path without query
    string and accepted connection SNI; no headers or payloads) and restart.
  * Debug state is persisted in `/opt/eblocker-icap/developer/debug.json` and
    re-applied at boot/activation only when a valid token exists.

### Services

Table of allowlisted core units (`icapserver`, `squid`, `eblocker-coredns`,
`unbound`, `certvalidator`, `eblocker-tls-forwarder`,
`eblocker-quic-proxy`) with state, sub-state and restart count, plus restart
buttons with confirmation. Restarting `icapserver` is allowed; the HTTP
response may be cut off and the UI then polls status.

### Certificates

Shows eBlocker CA subject, SHA-256 fingerprint, serial and validity, links to
the existing CA download endpoints, regenerate CA (confirmation warning that
clients must re-trust the new CA) and clear certificate cache (existing
`clear_certificate_cache` script).

### History archive and protected cleanup (#109)

History is preserved outside Redis under `/var/lib/eblocker-history` with
configurable segment windows (1/6/12/24 h, 1/7/30 d per group), a storage
reserve check and a warning when space is low or the archive is unavailable;
rotation never deletes existing segments. Raw captures and analysis outputs
live under `/var/lib/eblocker-history-capture/current` (root/icapd, private
recording session directories; `recording_start <MAC> <seconds> <MiB>`).
`GET/POST /api/adminconsole/developer/history/settings` reads/saves the
rotation settings and returns local plus imported long-term statistics.
Destructive cleanup is only reachable with admin password and active
Developer Mode through `POST /api/adminconsole/developer/firewall-history/purge`
(device domain history, confirmation fields required) and `POST
/api/adminconsole/developer/history/purge` (`DEVICE`/`TOTALS`/`EVENTS`/
`HTTPS`, confirmed); the legacy adminconsole DELETE routes return HTTP 403.
USB backups use the fixed root helper `scripts/history_usb`
(`prepare`/`check`/`commit`/`reset`/`restore`, password over stdin only,
EBH1/AES-GCM records, transient `eblocker-history-reset.service` for the
destructive phase) and restored archives are indexed read-only under
`/var/lib/eblocker-history-imports` (`HistoryIndex` / `HistoryRecovery`).
`/lib/tmpfiles.d/eblocker-history.conf` provisions the root-owned
`/var/lib/eblocker-restored` (`0700 root:root`) and
`/var/lib/eblocker-history-imports` (`0750 root:icapd`) trust-boundary
directories; root helpers verify ownership/mode/no-follow handles, enforce
bounded restore sizes/entries, clean stale stages, and pin the proof id under
the helper lock through finalize, with early finalize failures touching
`finalized` only when running inside the transient reset unit cgroup so the
holder releases cleanly. Restore selects only regular `.ebh` files within size
bounds (symlinks/oversized entries ignored) and scans at most 200,000 USB
entries; `.cfg` is removed after a verified commit and `.partial` on failure.
Stale `.cfg`/`.partial` files from aborted or retried preparations are removed
during prepare/check/commit cleanup for bounded regular non-symlink files
matching the strict history name pattern (the active proof `.cfg` remains
until the verified commit). If restore validation/projection fails after the
root worker restore, the restored staging under `/var/lib/eblocker-restored`
is discarded with verified no-follow directory handles. `stopped_check`
accepts `inactive` or `failed` because a SIGTERM-stopped service may be
reported failed with exit code 143; both states mean it is no longer active.

### Tools

* History/cleanup actions (Developer Mode → Tools): rotation settings,
  storage/archive status, long-term statistics and admin-confirmed purge for
  firewall history or active events/HTTPS/totals/device stats; archived
  segments are retained.
* Ping (`/bin/ping -c 4 -W 2`), traceroute (`/usr/bin/traceroute -n -w 1 -m 16`)
  and DNS queries (types `A`, `AAAA`, `CNAME`, `MX`, `TXT`, `NS` against the
  device resolver) with strict host/argument validation, 10 s timeout and
  64 KB output cap.
* System status summary: uptime, load, memory, disk and interfaces/routes.

### WireGuard (developer experiment, Phase 2b)

Phase 2b completes the **server Lite and Full** backend: `LITE` stays the
IPv4-only full-tunnel experiment (`wg0` `10.13.13.1/24`, UDP/51820, MTU 1420,
no routing API, no DNS push, IPv6 leak warning); `FULL` runs the dual-stack
tunnel (`wg0` `10.13.13.1/24` + per-install ULA `<ula>::1/64`, per-peer
`<ula>::n/128` with the same host number as `10.13.13.n`, MTU 1280) with
per-peer routing, NAT66/ip6tables policy, pushed DNS and per-device/filtered
peer DNS mapping. The Vue Developer tab consumes this contract (Phase 2b UI:
dual-stack status/DNS/MTU facts, IPv6-only/mixed CUSTOM routing, peer
`allowedIp6`, IPv6 endpoint literals and the new preflight labels). Everything
is gated by active Developer Mode (403 `adminconsole.developer.error.inactive`).

* **Mode and persistence:** experiment mode (`AUS` default, `LITE`, `FULL`)
  is stored atomically in `/opt/eblocker-icap/developer/wireguard-experiment.json`
  (`0600`, directory `0700`, removed by factory reset/teardown). Peers and
  endpoint live in the DataSource; peer private/preshared keys use
  `@JsonEncrypt`. `WireGuardPeer.allowedIp6` persists the Full `/128` peer
  address (backfilled deterministically from the ULA and IPv4 host on Full
  boot/apply and kept inactive in Lite); `WireGuardPeer.tunnelMode` defaults
  to `FULL_TUNNEL` and `customAllowedIps` to `[]`; invalid legacy stored
  routing reads as `FULL_TUNNEL`. Server keys/config and the per-install ULA
  `/64` (canonical `fd00::/8`, generated once from `/dev/urandom`) live
  root-only in `/etc/wireguard/wg0.{key,pub,conf,ip6}`. A DataSource mirror
  (`WireGuardIpv6Prefix`, `WireGuardIpv6State`) feeds firewall/DNS generation
  and status; it is cleared on wipe. Existing Phase 2a state migrates
  safely: Lite peers get `allowedIp6` only when Full is activated.
* **State machine and transitions:** `AUS ⇄ LITE ⇄ FULL`. Every activation
  and upgrade (`AUS → LITE/FULL`, `LITE → FULL`) runs preflight, requires
  `confirmWarnings=true` when warnings exist, and rejects active OpenVPN
  Mobile with `409 openvpn_server_active`; active VPN Connect only warns.
  **FULL preflight has hard IPv6/DNS gates** (no leaky IPv4-only fallback):
  IPv6 feature enabled, global IPv6 address on eth0, IPv6 forwarding,
  ip6tables NAT66 (`nat` table), eBlocker DNS enabled plus reachable local
  listener on 5300, valid non-overlapping persisted ULA (or none, generated
  on activation) and MTU 1280; any FAIL blocks with `409` and check ids.
  `LITE` never hard-gates IPv6 and keeps the confirmable `ipv6_lite_leak`
  warning on IPv6-active networks. `LITE → FULL` ensures/generates the ULA,
  backfills `allowedIp6`, re-syncs the runtime (`wg0` interface
  dual-stack/MTU 1280 with dual peer AllowedIPs, brief helper restart) and
  refreshes IPv4+IPv6 firewall. `FULL → LITE` is the running downgrade fast
  path (no preflight): re-syncs IPv4-only peers/interface, removes IPv6
  state so ip6tables has no WG rules, keeps stored routing/IPv6 policy
  inactive (routing API 404, clients render IPv4 `0.0.0.0/0`). Failed
  switches stop/restore the previous runtime and return 500
  `wireguardModeSwitchFailed`. `AUS` stops `wg0`, removes runtime
  `wg0.conf`, keeps keys/ULA/peers/endpoint/routing and refreshes both
  firewalls. Boot of `FULL` checks IPv6/DNS readiness without wiping keys;
  missing prerequisites fail closed with `lastError =
  ipv6_prerequisites_missing`, no `wg0`/v6 rules and mode `FULL` kept for a
  later start. Start failures use `wireguardEnableFailed` /
  `wireguardDisableFailed` and roll back. Developer Mode deactivation,
  reset and factory reset stop `wg0` and wipe peers/endpoint/keys/ULA/
  prefix/IPv6 state/DNS peer mapping/temp files and refresh both firewalls;
  v7 backup restore quiesces and wipes the runtime first, restores the
  backed-up mode/endpoint/keys/ULA/peers/routing/ID sequence (see
  [WireGuard backup contract](#wireguard-backup-contract-phase-3c)) and
  restarts `wg0` only while Developer Mode is active; firewall apply failures
  propagate through `NetworkStateMachine.updateFirewall()`.
* **API under `/api/adminconsole/developer/wireguard`:** gating and error
  statuses are unchanged (403 inactive; `AUS` returns 409
  `wireguardModeInactive` for endpoint/peers/LAN/client-config/qrcode;
  routing returns 404 unless mode `FULL`).
  * `GET /status` adds `runtime.ula`, `mtu` (`1280` in FULL, `1420` in
    LITE/AUS), `dnsPushed` (`true` only in FULL with DNS enabled and ULA
    present), `dnsServers` (`[<ula>::1, 10.13.13.1]` when pushed, else `[]`),
    `ipv6` (`available`, `featureEnabled`, `globalAddressPresent`,
    `forwardingEnabled`, `natAvailable`, `prefix` ULA `/64`, `dnsPushed`,
    `routingApi: mode==FULL`, `leakWarning` only outside FULL) and
    `capabilities` (`routingApi`, `ipv6Tunnel`, `dnsPush` all `mode==FULL`,
    `phase: 2`).
  * `GET /preflight?targetMode=AUS|LITE|FULL`: checks
    `developer_mode`, `mode_supported`, `openvpn_server`,
    `wireguard_helper`, `wireguard_module`, `wireguard_tools`,
    `ipv4_default_route`, `wireguard_config_dir`,
    `stale_wireguard_interface`, `endpoint`, `dns`, `dns_resolver` (FULL),
    `vpn_connect`, `ipv6_feature`, `ipv6_global_address`,
    `ipv6_forwarding`, `ipv6_nat`, `ipv6_ula`, `ipv6_mtu` (FULL gates) and
    `ipv6_lite_leak` (LITE only; copy describes Lite IPv4-only vs Full
    IPv6 tunnel). `ipv6_ula` is evaluated from the helper-authoritative ULA
    (falling back to the DataSource mirror) and fails closed on invalid or
    LAN/interface-overlapping prefixes. `ipv6_tunnel_deferred` is gone; DE/EN
    labels exist for `IPV6_ULA`, `IPV6_MTU`, `DNS_RESOLVER` and updated
    remediation text for the IPv6/DNS gates.
  * `PUT /mode`, `GET/PUT /endpoint`: endpoint accepts IPv4, IPv6 literal
    (bare or bracketed input, normalized to canonical bare) or DNS name;
    IPv6 endpoints render as `[addr]:51820` and are covered by the UDP/51820
    ip6tables allow in FULL.
  * `GET/POST /peers`, `DELETE /peers/{id}`, `PUT /peers/{id}/lan-access`:
    peer views include `allowedIp6`; Full peer creation ensures the ULA and
    allocates `10.13.13.n/32` + `<ula>::<n>/128`; delete/assign refresh the
    DNS peer mapping.
  * `PUT /peers/{id}/routing`: CUSTOM now accepts IPv4, IPv6-only
    (`::/0` accepted) or mixed canonical CIDRs (same limits: ≤64 entries,
    ≤4096 input chars, stable-order dedup); routing changes persist policy
    only and never restart `wg0`, sync peers or refresh firewall/ULA.
  * `GET /peers/{id}/client-config` and `/qrcode` (`no-store`): LITE renders
    IPv4-only `Address`/`AllowedIPs = 0.0.0.0/0` with no `DNS =`/`MTU`/IPv6.
    FULL renders `Address = 10.13.13.n/32, <ula>::n/128`, `MTU = 1280`,
    dual-stack AllowedIPs (`FULL_TUNNEL` `0.0.0.0/0, ::/0`; `LAN_ONLY`
    private + `fc00::/7, fe80::/10`; `CUSTOM` canonical mixed list) and, for
    `FULL_TUNNEL` only while eBlocker DNS is enabled,
    `DNS = <ula>::1, 10.13.13.1` (IPv6 first). No DNS push for
    `LAN_ONLY`/`CUSTOM`. Peer IP/ULA mismatch fails closed instead of
    rendering a broken config.
* **Firewall/DNS data plane:**
  * Helper `/opt/eblocker-icap/scripts/wireguard-server-control` gains
    `ensure-ula`/`ula` commands and mode-aware `init|start|restart|apply-peers
    <file> ipv4|dual`; dual mode writes `Address = 10.13.13.1/24,
    <ula>::1/64`, `MTU = 1280`, validates peer lines against the persisted
    ULA and matching IPv4 host (canonical hex `/128`), preserves byte-identical
    idempotence, applies `wg0` IPv6 sysctls (`accept_ra=0`, `autoconf=0`,
    `use_tempaddr=0`), keeps `wg0.ip6` `0600`, removes transfer temp files on
    clear and never logs keys. `status-json` reports `ula`.
  * IPv4 firewall (`TableGeneratorIp4`): existing Phase 1/2a rules unchanged
    plus wg0 DNS DNAT to `10.13.13.1:5300` (explicit resolver always; all
    wg0 DNS when DNS firewall enabled; no Squid/Tor redirect for wg0).
  * IPv6 firewall (`TableGeneratorIp6`, only when `WireGuardIpv6State` is
    true, i.e. running FULL): `-i wg0` DNS DNAT to `<ula>::1:5300` (explicit
    always, catch-all with DNS firewall), NAT66
    `-s <ula>::/64 -o eth0 -j MASQUERADE` independent of
    `masqueradeEnabled`, UDP/51820 INPUT accept on eth0 with TCP/51820
    rejected, FORWARD whitelist after DoT/DoQ rejects: per authorized peer
    `-s <peer>/128 -o eth0 -d 2000::/3` accept, per `allowLanAccess` peer
    `-d fc00::/7` and `-d fe80::/10` accept, then reject all remaining wg0
    forwarding. Invalid ULA fails closed with reject-all and no NAT/DNS;
    `wg0` never enters eth0 `local-redirects`/Squid/Tor chains. LITE/AUS
    generate no WG rules in ip6tables.
  * DNS mapping (`EblockerDnsServer`): bound peers register `allowedIp` and
    `allowedIp6` IPs in the per-device resolver-map and filtered sets of
    their device (when the device is filtered); unbound peers join
    `filteredPeersDefaultAllow` so tunnel DNS remains subject to domain
    filtering. Peer create/delete/backfill and wipe refresh the mapping.
    CoreDNS wildcard `:5300` listener answers tunnel DNS after DNAT; DoT/DoQ
    853 stay rejected before WG allows.
* **Packaging:** `wireguard-tools`, `/etc/wireguard` writable, helper via
  `script_wrapper`, no new config keys; `icapserver.service` starts
  `After=eblocker-coredns.service` so the Full boot DNS listener probe does
  not race CoreDNS startup. ULA preflight/activation resolves the
  helper-authoritative prefix through `wireguard-server-control ula`
  (root helper; `/etc/wireguard` stays 0700 root-only and is not read
  directly by icapd), falls back to the DataSource mirror, and validates
  format plus LAN/interface overlap before activation. If IPv6/SLAAC or DNS
  readiness is still unavailable during boot, persisted FULL stays
  fail-closed with `lastError=ipv6_prerequisites_missing` until re-applied.
  Live VM verification of IPv6 egress/NAT66/CoreDNS/MTU is QA scope; hosts
  without a global IPv6 (`2000::/3`) address on eth0 block FULL in preflight
  (Lite remains usable with the leak warning).
* **Developer UI (Phase 2b, `DeveloperWireGuardTab.vue`):** the Vue tab reads
  `capabilities.ipv6Tunnel`/`dnsPush`/`routingApi` and shows the truthful
  per-mode facts: FULL reports MTU 1280, `dnsPushed=true`, `dnsServers`
  (`<ula>::1, 10.13.13.1`), the ULA `/64` prefix, server `<ula>::1`, IPv6
  tunnel/DNS push capabilities and an IPv6/DNS panel note that DNS is pushed
  via the client config only (no RDNSS/DHCPv6/RA); LITE stays IPv4-only
  (MTU 1420, no DNS push/servers, IPv6 tunnel off, IPv6 leak warning) and AUS
  gating is unchanged. Preflight localizes `ipv6_ula`, `ipv6_mtu` and
  `dns_resolver`, blocks FULL on any FAIL without a confirmation dialog,
  keeps the warning-confirmation flow (`confirmWarnings`) and falls back
  gracefully for legacy/unknown check ids (the obsolete
  `ipv6_tunnel_deferred` locale key is removed). The FULL routing editor
  mirrors the Phase 2b validator: IPv4-only, IPv6-only and mixed CUSTOM CIDRs
  (including `::/0`, canonicalization, stable-order dedup, ≤64 entries,
  ≤4096 input chars) are accepted and the resolved AllowedIPs preview shows
  IPv4+IPv6 (`0.0.0.0/0, ::/0`; LAN_ONLY adds `fc00::/7`, `fe80::/10`);
  the LAN_ONLY-without-LAN-access warning is unchanged. Peer views show
  `allowedIp6` (column and routing card in FULL; creation notice includes the
  IPv6 `/128`); the endpoint editor accepts IPv4, bare/bracketed IPv6 and DNS
  names and normalizes via the backend response. `ipv6_prerequisites_missing`
  (boot fail-closed) and `wireguardIpv6PrerequisitesMissing` map to localized
  EN/DE messages; all Phase 2a copy claiming IPv6/DNS deferral is removed.
  Client-config/QR download behavior is unchanged (`no-store`, Blob,
  revoke) and no longer described as IPv4-only in Full. The WireGuard tab
  now has two keyboard-navigable sub-tabs, **Server (incoming)** and
  **Provider (outgoing)**; the Provider sub-tab is described below and keeps
  the server controls unchanged. DE/EN parity, labels, focus and 44 px touch
  targets are covered by Vitest and a mocked-API Playwright check (EN 1280
  px, DE 390 px).
* **Exclusions:** VM106 live IPv6/NAT66/CoreDNS/MTU/kill-switch/switch/
  backup-restore matrix and the live Phase 4 packet matrix are QA scope. The
  outgoing provider backup contract, #94 format hardening and Phase 4
  backend/UI are documented below.

### WireGuard device/user authorization (Phase 4 backend)

Phase 4 adds authorization for server peers bound to eBlocker devices. All
new routes stay under `/api/adminconsole/developer/wireguard/*` and require
active Developer Mode (403 `adminconsole.developer.error.inactive`). The Vue
selectors are implemented in the Server tab (see the Phase 4 authorization
UI subsection below); this is the backend contract.

* **Model and semantics (`wireGuardEnabled`):** `Device.wireGuardEnabled`
  (persisted in Redis as `wireGuardEnabled`, default `false` for old data)
  and `UserModule.wireGuardEnabled` (serialized in Redis/backups, default
  `false`) are independent authorization grants. Effective policy is
  global WireGuard runtime -> (`device.wireGuardEnabled` OR real assigned
  user's `wireGuardEnabled`). The transient `operatingUser` is ignored.
  Built-in system users carry no real-user grant: only the device-specific
  grant applies; a missing/foreign system user fails closed. Generic
  `Device.enabled`/`paused` state is orthogonal to WireGuard authorization.
  Generic device/user update APIs preserve the persisted grant; only the
  dedicated authorization endpoints (or the internal service seam) change it.
* **Peer binding:** `POST /peers` accepts an optional `deviceId`;
  `PUT /peers/{id}/device` with `{"deviceId":"device:..."}` binds a peer
  to exactly one tracked device and `{"deviceId":null}` unbinds it.
  Unknown/invalid/non-string device ids return 400 `wireguardInvalidDevice`;
  a device already bound to another peer returns 409
  `wireguardPeerUpdateFailed` (both create and bind); malformed JSON or
  missing/wrong-typed body fields return 400 stable WireGuard error keys
  (never raw Jackson text). Authorization PUT bodies must be strict JSON
  booleans; non-boolean/malformed bodies return 400
  `wireguardInvalidAuthorization`. Unbound
  legacy/admin peers remain eligible (backward compatibility with existing
  peers and archives). Bound peers whose device/user is not authorized, or
  whose bound device is missing, are denied and absent from `wg0` runtime
  AllowedIPs, IPv4+IPv6 firewall/rules and per-device DNS mapping. Existing
  old archives without the new fields load `false`: unbound peers stay
  eligible, bound peers fail closed until granted.
* **Runtime reconciliation and fail-closed:** authorization/binding changes
  are persisted first, then `wg0` peers (`WireGuardPeerSyncService`),
  IPv4+IPv6 firewall and DNS mapping are reconciled atomically (helper uses
  `wg syncconf` for peer-only changes when the `[Interface]` section is
  unchanged, no interface flap; address/MTU/mode changes always restart
  `wg-quick@wg0`). Server start/restore holds the shared peer monitor across
  peer reconcile, `wg0` start, `serverState=true`, the authorization
  signature re-check, firewall apply, DNS refresh and a post-firewall/DNS
  signature re-check loop, so a revocation racing enable/restore or landing
  during firewall/DNS settle is re-reconciled before the final settle and
  the denied peer cannot stay in `wg0`. Generic device policy mutations
  (`DeviceService.updateDevice`/`delete`/reset listeners: assigned user,
  delete, reset, grant changes) are serialized on the same shared peer
  monitor across persistence and listener reconciliation; a deferred
  fail-closed signal is finalized only after releasing that monitor
  (server -> peer lock order). If authorization **or peer-binding**
  reconciliation fails while enabled, `wg0` is stopped fail-closed, the
  firewall/DNS mapping refreshed, and the server transitions consistently to
  `AUS`/`enabled=false` with `lastError=authorization_reconcile_failed`
  (mode file updated, provider coexistence unblocked, status truthful);
  applying the same mode again restarts with the authorized peer set. Peer
  deletion persists after runtime revocation; device/user delete/reset
  listeners also trigger reconciliation.
* **Authorization API:**
  - `GET /authorization/devices` -> `{globalEnabled, devices:[{deviceId,
    globalEnabled, deviceEnabled, deviceWireGuardEnabled, assignedUserId,
    userPermissionRequired, userEnabled, allowed, reason}]}`
  - `GET /authorization/devices/{deviceId}` (404 if unknown)
  - `PUT /authorization/devices/{deviceId}` body `true|false` -> view
  - `PUT /authorization/users/{userId}` body `true|false` -> boolean
    (400 `wireguardUserNotFound` / `wireguardUserSystemNotAllowed`)
  `reason` is one of `ALLOWED`, `ALLOWED_NO_ASSIGNED_USER`,
  `GLOBAL_DISABLED`, `DEVICE_DISABLED`, `DEVICE_NOT_FOUND`, `USER_NOT_FOUND`,
  `USER_INCONSISTENT`, `USER_DISABLED`. Peer views add `authorized`,
  `authorizationReason` (`UNBOUND`, `ALLOWED*`, `DEVICE_DISABLED`,
  `DEVICE_NOT_FOUND`, `USER_*`), `assignedUserId` alongside `deviceId`;
  `GET /status` adds `authorizedPeerCount` and `deniedPeerCount` while
  runtime `peerTelemetry` remains derived from `wg show`. Preflight adds
  check `authorization` (`PASS` or confirmable `WARN` when denied bound
  peers exist, value `allowed=..,unbound=..,denied=..`); enabling a server
  with denied bound peers therefore requires warning confirmation.
* **Backup/export:** `WireGuardPeer.deviceId` remains in the v7 WireGuard
  block; `Device.wireGuardEnabled` and `UserModule.wireGuardEnabled` ride in
  `eblocker-config/users.json`, preserving them through v7 export/import.
  Device CSV/TSV/XLSX export adds a `WireGuard enabled` column. v7 backup
  validation rejects a device bound to more than one server peer.
* **Boot guard:** on invalid/missing Developer Mode activation,
  `developer_boot_guard` stops/downs live interfaces first (`wg-quick@wg0`/
  `wg-quick@wg1` units, provider helper `down` when `wg1` artifacts exist,
  then force-deletes any remaining `wg0`/`wg1` links) and only then removes
  runtime configs and helper transfer files; provider/unit/link failures are
  logged and make the guard return non-zero instead of claiming success.
  Backend inactive boot teardown then wipes keys/ULA/peers/state. Valid
  activation leaves runtime untouched.
* **IPv6 DNS mapping polish:** `EblockerDnsServer` maps peer IPv4 and (only
  while Full IPv6 runtime state is active and the peer `/128` matches the
  persisted server ULA `/64`) IPv6 addresses to bound-device resolver/filter
  sets; unbound peers use the default filtered set; bound peers with missing
  devices or denied authorization are omitted; bound devices without an
  explicit filter set fall back to the default filtered set. Mappings are
  rebuilt on every refresh and cleared on authorization revoke, delete,
  Lite/Full downgrade, server AUS/disable, teardown and restore.
* **Mode switch ordering:** LITE<->FULL switches reconcile/apply peers
  (target mode) before `controlService.init` writes the new interface config,
  so `apply-peers` detects Address/MTU/ULA changes against the old config and
  restarts `wg-quick@wg0`; `wg syncconf` is only selected for peer-only
  changes with an unchanged `[Interface]` section.
* **Peer name limit:** the existing 64-character/control-character
  validation in `WireGuardPeerService` remains the enforced limit.

#### WireGuard device/user authorization UI (Phase 4, Server tab)

`Developer → WireGuard → Server (incoming)` (`DeveloperWireGuardServerTab.vue`
and `services/developer.ts`) exposes device binding, authorization state and
the device/user grant panel. All state is read from and reconciled with the
backend API; toggles and bindings are never applied optimistically and no
new controls are rendered while Developer Mode is inactive. Each resource
(status, peers, devices, users, authorization overview, endpoint) uses a
request generation/epoch: only the latest request may apply its response, so
an older in-flight GET is ignored and cannot overwrite a newer post-action
snapshot. Every authoritative mutation bumps the matching resource epoch
before applying local state/PUT response, so earlier in-flight requests are
superseded: peer create/delete, peer device binding, LAN access toggle,
routing save, device/user grant actions, mode apply and reset then await a
fresh post-mutation load, while endpoint save bumps the endpoint epoch and
applies the authoritative PUT response directly (no post-save GET)
(`clearGatedState`/`setInactive` also invalidate epochs and reset loading
flags so responses from before AUS/deactivation are dropped). Realtime
controls stay usable during a background refresh because the stale response
simply loses to the fresh epoch; stale errors/loading updates are ignored too
and grouped progress/loading flags belong to the newest request only.

* **Peer create/table/binding:** the create form has an optional device
  selector (tracked devices from `/api/adminconsole/devices`; devices already
  bound to another peer are disabled) and sends `POST /peers {name, deviceId}`
  (unbound create sends `{name}` only). The peers table adds **Bound device**
  (device name + id, or "Not bound (admin peer)") and **Authorization**
  columns: authorized/denied chip with text+symbol, localized
  `authorizationReason` for all reasons (`UNBOUND`, `ALLOWED`,
  `ALLOWED_NO_ASSIGNED_USER`, `GLOBAL_DISABLED`, `DEVICE_DISABLED`,
  `DEVICE_NOT_FOUND`, `USER_NOT_FOUND`, `USER_INCONSISTENT`, `USER_DISABLED`),
  assigned user (`assignedUserId` resolved via the users list, system users
  marked) and a visible explanation on denied rows (`is-denied` row styling,
  `data-authorized="false"`, `data-authorization-reason`). Each row has a
  per-peer binding selector plus **Bind device / Change binding / Unbind**
  action; bind, rebind and unbind require a confirmation dialog (unbind warns
  that an unbound admin peer remains eligible regardless of grants). Actions
  call `PUT /peers/{id}/device` with `{"deviceId":"device:..."}` or
  `{"deviceId":null}`, then reload peers, status counters and binding drafts
  from the API; on errors the draft reverts to the last confirmed server state
  and status, peers and authorization are reconciled (including ambiguous
  offline/timeout failures, so a bind that was committed before the response
  was lost is reflected from the API). Binding/create errors map to localized
  `wireguardInvalidDevice`,
  `wireguardDeviceNotFound`, `wireguardPeerUpdateFailed`,
  `wireguardAuthorizationFailed`, `wireguardPeerCreateFailed` etc. The
  UI's legacy fallback that attributed `wireguardInvalidPeerName` to a
  selected device is no longer needed (create now returns
  `wireguardInvalidDevice`), while remaining harmless. The create/bind
  endpoints return `wireguardInvalidDevice` for invalid/unknown device ids
  and 409 `wireguardPeerUpdateFailed` for already-bound devices; malformed
  JSON/non-boolean bodies return stable 400 keys without raw Jackson text.
* **Status / fail-closed / preflight:** the status grid shows
  `authorizedPeerCount` and `deniedPeerCount` (`—` for legacy responses) with
  a denied-peers warning when denied > 0. `lastError=authorization_reconcile_failed`
  is localized (`STATUS.LAST_ERROR_AUTHORIZATION_RECONCILE_FAILED`) and shown
  as a fail-closed `role="alert"` banner explaining that runtime/firewall/DNS
  are off (AUS) and how to retry: select Lite or Full and apply the mode
  again (normal preflight + confirmation flow). The preflight `authorization`
  check uses the existing `CHECK.AUTHORIZATION` label, formats the
  `allowed=..,unbound=..,denied=..` value into localized details
  (`PREFLIGHT.AUTHORIZATION_DETAILS`), shows a warning detail paragraph when
  the check is `WARN`, and remains confirmable through the normal warning
  count in the mode confirmation dialog.
* **Authorization panel:** available while Developer Mode is active (including
  AUS; authorization endpoints are not mode-gated). Shows the global runtime
  state, the global-runtime prerequisite note and an off warning when
  `globalEnabled=false`. Until the first overview resolves the global state
  shows a loading placeholder (`Loading...`) or `—` (after a load error)
  instead of a misleading `Off`, and the off warning only renders once a
  loaded overview reports `globalEnabled=false`. Device rows from
  `GET /authorization/devices` show
  device name/id, the per-device grant toggle
  (`PUT /authorization/devices/{deviceId}` body `true|false`), assigned user,
  user-grant state/not required, effective Allow/Deny and localized reason;
  user rows from the existing users API show real users with a grant toggle
  (`PUT /authorization/users/{userId}` body `true|false` -> boolean, followed
  by a fresh users + authorization + status + peers reconcile) and built-in
  system users with a disabled toggle, note and `aria-describedby` (a backend
  `wireguardUserSystemNotAllowed` race maps to the localized error).
  Checkboxes revert immediately while an action is in flight and only reflect
  API-confirmed state; device actions apply the PUT response view, reload the
  overview, status and peers, and clear the action error on retry (a retried
  change that was already persisted before a fail-closed error reconciles
  from the API instead of re-sending a no-op request). Loading, empty,
  load-error/offline and action-error states offer localized retry/reload
  controls; `wireguardAuthorizationFailed` also reconciles the fail-closed
  AUS status/banner.
* **i18n/a11y/mobile/tests:** all new labels, reasons, binding dialogs,
  preflight details and fail-closed copy exist in EN and DE (parity and
  placeholder checks in `developer-i18n.spec.ts`). Controls have localized
  labels/aria-labels, focus moves to notices/alerts/retry targets, touch
  targets are ≥44 px, tables scroll horizontally inside the viewport, and
  there is no page overflow at 1280 px or 390 px. Service/component tests are
  in `developer-wireguard-authorization.spec.ts`; a mocked-API Playwright
  check covers EN 1280 (desktop) and DE 390 (mobile) flows.

### WireGuard outgoing provider (developer experiment, Phase 3b, dual-stack)

Phase 3b completes the outgoing provider backend (`wg1`) under the same
Developer Mode gate (403 `adminconsole.developer.error.inactive`) at
`/api/adminconsole/developer/wireguard/provider/*`. `GET /status` reports
`capabilities.phase: "3b"` with `ipv4Tunnel`, `ipv6Tunnel`, `dnsResolver`,
`dnsLeakValidation`, `killSwitchPolicy`, `degradedRetry`, `profileSwitching`,
`deviceAssignment` and `clientConfigExport` all true and `deferred: []`.
The Provider Vue UI (`Developer → WireGuard → Provider (outgoing)`) is
described in [Provider UI (Developer → WireGuard → Provider)](#provider-ui-developer--wireguard--provider)
and consumes exactly this API contract; no optimistic state is kept and
every state change is reconciled from `GET /status` and `GET /profiles`.

* **Profiles and validation:** `WireGuardProviderProfile` (and
  `WireGuardProviderPeer`) persist in the DataSource with `@JsonEncrypt` on
  private/preshared keys; DataSource id sequence like other entities. Fields
  are stored and strictly validated: name 1–64 chars, description ≤256,
  host-prefix addresses `/32`/`/128` (IPv4 and/or IPv6; no
  unspecified/loopback/link-local/multicast/broadcast), 0–4 DNS literals,
  MTU 1280–1500 (effective default 1280 when IPv6 addressing/`::/0` is
  present, else 1420), 1–8 peers, IPv4/IPv6 CIDR limits ≤64 entries/≤4096
  chars with canonical network form, endpoint host (IPv4/IPv6 literal or
  DNS) + port 1–65535, key regex, `AllowedIPs` consistency. JSON bodies are
  limited to 64 KiB with duplicate/unknown keys rejected. `POST /profiles`
  without a private key asks the helper to generate a key pair; updates
  treat `************` or an omitted secret as "keep existing" (new value
  replaces; `clearPresharedKey=true` removes a PSK). A masked secret without
  an existing value is rejected with `masked_secret_without_existing`. GET,
  status views and errors never echo secrets or raw exception text.
* **wg-quick import:** `POST /profiles/import` (`text/plain`, ≤64 KiB,
  ≤500 lines) parses strictly line-based (no shell/eval/includes); only
  `[Interface]` `PrivateKey`/`Address`/`DNS`/`MTU`/`ListenPort` and
  `[Peer]` `PublicKey`/`PresharedKey`/`Endpoint`/`AllowedIPs`/
  `PersistentKeepalive` are accepted. Hooks/setup keys (`PreUp`, `PostUp`,
  `PreDown`, `PostDown`, `Table`, `SaveConfig`, `FwMark`) and unknown keys
  are rejected with line/field errors (`unsupported_key`). `ListenPort` is
  ignored with warning `listen_port_ignored`; absent keepalive imports as 0
  with warning `persistent_keepalive_zero`. AllowedIPs infer the routing mode
  (`0.0.0.0/0` optionally with `::/0` → `FULL_TUNNEL`; exact RFC1918+LL set →
  `LAN_ONLY`; anything else → `CUSTOM`, mixed `0.0.0.0/0` rejected as
  `ambiguous_full_tunnel`). Importing any IPv6 CIDR in `AllowedIPs`
  (including `::/0` or the dual-stack `LAN_ONLY` set `fc00::/7, fe80::/10`)
  requires at least one IPv6 tunnel `Address`; an IPv4-only import with IPv6
  AllowedIPs is rejected with `ipv6_address_required` instead of silently
  dropping IPv6. Preview is secret-free; `?commit=true` persists after key
  derivation.
* **Helper and routing scripts:** `/opt/eblocker-icap/scripts/wireguard-provider-control`
  (root via `script_wrapper`) supports `up <id> <routeId> <mtu>`, `down`,
  `syncconf <id>`, `status-json`, `delete`, `genkey <file>`. It never uses
  `wg-quick` hooks: validates command arguments before constructing any path
  or installing its cleanup trap, validates owner-`icapd` regular
  link-count-1 transfer files, writes `/etc/wireguard/wg1.conf` (0600 root,
  only `[Interface] PrivateKey` + `[Peer]` blocks; Java creates the transfer
  file with 0600 before writing secrets), creates `wg1` with
  `ip link add type wireguard`, `wg setconf`, dual-stack `/32` and `/128`
  addresses, MTU, `accept_ra/autoconf/use_tempaddr=0`, and never prints keys.
  Status JSON reports interface state, public keys, handshake and byte
  counters. `wireguard_provider_routes` accepts mixed IPv4/IPv6 CIDRs and
  uses explicit `ip -4`/`ip -6 route` operations for set/clear/cleanup of the
  numeric shared table ids (`vpn.iproute2.rttables.offset` + route id,
  passed by `RoutingController` as `--offset <n>`, default 100; cleanup
  sweep `offset+1..offset+254`, never touching mapped OpenVPN ids or
  hardcoded tables 253/254/255 (mapped `wireguard<id>` names are flushed by
  their non-reserved numeric id), and set/clear/dns reject route ids whose
  table collides with 253/254/255); `RoutingController` skips such colliding
  ids when allocating shared routes and adds/cleans `wireguard<id>` policy
  rules for both address families.
* **State machine:** `DISABLED`, `STARTING`, `CONNECTED`, `DEGRADED`,
  `SWITCHING`, `ERROR`, transient `STOPPING`. Enabling is serialized, runs
  preflight, rejects active server experiment modes with
  `409 wireguard_server_active`, validates stored profiles and the IPv6
  address/AllowedIPs requirement (`409 profile_invalid` reason
  `ipv6_address_required` when IPv6 AllowedIPs exist without an IPv6 tunnel
  address), allocates a shared fwmark from `RoutingController`
  (`wireguard<id>` table, prio offset+id from
  `vpn.iproute2.rttables.offset`), persists `enabled=true`, sets
  `STARTING` with `provider-guard` hold-down if `killSwitch`, calls helper
  `up`, waits for the first handshake (≤15 s configured by
  `wireguard.provider.start.timeout.seconds`), installs IPv4+IPv6
  `wireguard<id>` routes, refreshes IPv4+IPv6 firewall (marks/NAT/NAT66/
  OUTPUT/guard/IPv6 block), attaches the Squid provider ACL/`tcp_outgoing_mark`
  and (only after `CONNECTED`) the profile DNS resolver, then verifies the
  interface. Failures roll back (`wg1` down, route/table released, Squid ACL
  cleared, resolver/default restored, firewall refreshed, `enabled=false`,
  `lastError` + `409 handshake_failed`). Disabling the active profile is an
  intentional fail-open: helper `down`/delete, marks/table/rules/guard/Squid
  ACL removed, default resolver restored, `enabled=false`. Disabling an
  inactive profile only persists its `enabled=false` and clears that
  profile's own ACL/resolver. Server mode remains a volatile lock-free
  snapshot (server→provider lock order only), and the reservation protocol
  is unchanged: exactly one of server LITE/FULL and provider enable/switch
  wins with `409 wireguard_provider_active` / `409 wireguard_server_active`.
* **Profile switching (A → B):** enabling B while A is active allocates a
  second fwmark, enters `SWITCHING`, guards the union of A/B selected devices
  when either profile has `killSwitch=true`, starts B and waits for its
  handshake, then installs B's routes/marks/firewall/Squid ACL/DNS and
  removes A's runtime, resolver, Squid ACL and route. On B failure it
  restores A (helper up, handshake, routes/firewall/Squid/DNS) and cleans all
  B artifacts (`409 handshake_failed` reason `profile_switch_failed`). If A
  restore also fails the provider enters `ERROR` with guard rules preserved
  for the guarded devices (when either profile has `killSwitch=true`), never
  leaving selected devices silently on WAN.
* **IPv6 dual-stack and fail-closed block:** `TableGeneratorIp6` marks
  selected device IPv6s in `vpn-router`, marks tunnel-address-sourced
  traffic in `OUTPUT`, adds `MASQUERADE -o wg1` + `nat OUTPUT -o wg1 -j
  ACCEPT`, and adds the IPv6 `provider-guard` chain (FORWARD) and marked
  OUTPUT guard. Profiles with IPv6 addresses/`::/0`/dual-stack LAN_ONLY or
  mixed CUSTOM routes are enabled only when preflight IPv6 gates pass
  (`features.enable.ip6`, IPv6 forwarding, ip6tables NAT66, eBlocker DNS);
  missing gates block enable with `409 profile_invalid` (preflight checks
  `ipv6_feature`, `ipv6_forwarding`, `ipv6_nat66`, `ipv6_dns`,
  `ipv6_readiness`). An IPv4-only `FULL_TUNNEL` profile on an IPv6-capable
  network installs a fail-closed block dropping selected devices' public
  IPv6 in IPv6 INPUT/FORWARD **and marked eBlocker-originated (Squid) IPv6
  egress in filter OUTPUT while guard is inactive**, never marks their IPv6
  into `wg1`, and reports `ipv6Blocked=true`.
  Dual-stack `FULL_TUNNEL` keeps on-link LAN/global/ULA prefixes, eBlocker
  addresses, loopback and link-local/multicast local before marking in the
  IPv6 `vpn-router`/`OUTPUT` mangle chains (and before the tunnel-address
  DNS mark), so LAN peers/admin stay local instead of entering the tunnel.
* **DNS modes and leak validation:** `dnsMode=PROFILE` registers
  `wgprovider-<id>` in `EblockerDnsServer` for IPv4 DNS servers and, for
  mixed/dual-stack DNS lists (or IPv6-only lists), `wgprovider-<id>-v6`
  (or the primary resolver) for IPv6 DNS servers; selected device IPv4
  addresses map to `wgprovider-<id>` and IPv6 addresses to
  `wgprovider-<id>-v6` when present so CoreDNS renders/uses both client
  views. CoreDNS does **not** evaluate `bind_host`; tunnel routing is
  enforced by destination-based policy rules installed on the provider
  route (`ip -4 rule to <dns>/32 lookup <numeric wireguard table>` and
  `ip -6 rule to <dns>/128 lookup <numeric table>`, deterministic
  priorities `1000 + id*8 + slot`, 8 slots/route), refreshed on
  enable/profile edits/degraded state and removed for the old profile's
  route on switch cleanup as well as on disable, fail-open DEGRADED/ERROR,
  teardown and wipe (`wireguard_provider_routes dns-set|dns-clear|clear|
  cleanup`). `vpn_policy_reconfigure` only deletes fwmark rules for the table
  prefix, so destination DNS rules survive route reconciliation during
  A→B switch, provider route create/delete and VPN Connect route changes;
  stale cleanup restricts deletion to `lookup wireguard<id>` rules in the
  provider DNS priority range and RoutingController clears explicit stale
  route ids via `dns-clear`. IPv4 DNS servers are emitted only by the IPv4
  generator and IPv6 DNS servers only by the IPv6 generator (no IPv4
  literals in ip6tables; mixed dual-stack DNS lists are valid). No
  `bind_host` option is stored for provider resolvers. Resolver entries are
  removed and the default resolver restored on disable, fail-open
  DEGRADED/ERROR, and teardown. `dnsMode=DEFAULT` keeps the eBlocker default
  resolver over WAN. Preflight reports `dns_leak_risk`: `FULL_TUNNEL` +
  `killSwitch=true` + `DEFAULT` without `acceptDnsLeak=true` is a hard FAIL;
  accepted leaks pass with `dns_leak_accepted`; `killSwitch=false` warns
  (`dns_leak_warning`); `CUSTOM`/`LAN_ONLY` with profile DNS outside tunnel
  CIDRs warns (`dns_server_not_routed`). Status reports `dnsMode` and truthful
  `dnsResolverAttached`. Guard OUTPUT drops unmarked profile DNS destinations
  only on UDP/TCP port 53 (not other eBlocker traffic to the same IP).
  DoT/DoQ (853) rejects remain ahead of provider rules in IPv4 and IPv6.
* **QUIC (HTTP/3) handling:** the local QUIC proxy dials upstream unmarked
  and is not provider-aware. For provider-selected devices in tunnel/guard
  states (`marksActive`/`guardActive`/`ipv6Blocked`, IPv4 and IPv6 including
  selected-device MACs for IPv6 privacy addresses), the NAT HTTP/3 redirect
  to the QUIC proxy is skipped and external UDP/443 is rejected in FORWARD,
  so QUIC cannot bypass the provider tunnel/kill-switch/`ipv6Blocked`;
  local/on-link/LAN/ULA/link-local QUIC destinations stay accepted in both
  IPv4 and IPv6 for selected devices. Clients fall back to TCP/HTTPS via
  Squid (marked/tunneled). Unselected devices keep existing QUIC proxy
  behavior; `killSwitch=false` DEGRADED remains the documented WAN fail-open.
  This is a firewall block/fallback mechanism, not QUIC upstream marking.
* **Health, DEGRADED, retry and kill switch:** the provider polls
  `status-json` every `wireguard.provider.status.interval.seconds` (5 s).
  With any peer keepalive > 0, a handshake older than
  `wireguard.provider.handshake.timeout.seconds` (180 s) or a missing `wg1`
  transitions to `DEGRADED` (keepalive 0 treats handshake age as
  informational; missing interface still degrades). Retry uses exponential
  backoff 5 s → 10 s → 20 s → 40 s → 60 s while `enabled=true`; status
  reports `retryAttempt`/`retryInSeconds`. `killSwitch=true` keeps the
  guard chain, marked Squid/DNS OUTPUT drop and tunnel resolver attached so
  selected devices' tunnel-bound traffic and DNS fail closed while LAN/admin
  and unselected devices stay reachable; a fresh handshake recovers to
  `CONNECTED` and re-adds marks/routes/DNS. `killSwitch=false` removes
  marks/routes/guard, clears the Squid mark/ACL, restores the default
  resolver (WAN fallback) with a prominent `DEGRADED` status/lastError, and
  recovers analogously. Explicit disable always removes all provider
  rules/ACL/resolver/guard and returns to `DISABLED`.
* **Guard semantics:** `provider-guard` in IPv4/IPv6 FORWARD drops selected
  device traffic to policy destinations while allowing localnet/gateway
  (and IPv6 local prefixes/link-local); OUTPUT guard drops marked
  Squid/DNS traffic to policy destinations **and unmarked eBlocker queries to
  the profile's DNS server destination rules** while allowing local/LAN
  destinations and unrelated unmarked eBlocker traffic. Guard is active in
  `STARTING`/`SWITCHING` (when kill switch applies), `DEGRADED`/`ERROR` with
  `killSwitch=true` after a working session; it is removed in `CONNECTED`
  and explicit `DISABLED`. ERROR/switch rollback with `killSwitch=false`
  restores the default resolver, removes the provider resolver config and
  clears provider table/DNS rules (fail-open, no dead tunnel resolver).
  Re-enabling a profile in `ERROR` with a held route reuses/clears that
  route instead of allocating and leaking a new fwmark/table/rule. Runtime-
  owned profile edits in `DEGRADED`/`ERROR` refresh DNS mappings, resolver
  registration/removal, table routes and DNS destination rules (no stale
  resolver/routes).
* **API / preflight:** existing provider endpoints are unchanged:
  `GET /status`, `GET/POST /profiles`, `POST /profiles/import`,
  `GET/PUT/DELETE /profiles/{id}`, `POST /profiles/{id}/keypair?confirm=true`,
  `GET/PUT /profiles/{id}/routing`, `PUT /profiles/{id}/devices`,
  `PUT /profiles/{id}/enabled`, `GET /preflight?profileId=`,
  `POST /reset`, `GET /profiles/{id}/client-config` and
  `GET /profiles/{id}/qrcode` (exports contain secrets, served with
  `Cache-Control: no-store`, never logged). Status fields include `state`
  (`DISABLED|STARTING|CONNECTED|DEGRADED|SWITCHING|ERROR|STOPPING`),
  `guardActive`, `killSwitchActive` (guard currently enforced; equals
  `guardActive`), `killSwitchConfigured` (active profile's killSwitch
  setting; derived from the active profile, so during SWITCHING or a
  double-failure ERROR with activeProfileId=A it is A's flag while guard
  enforcement for the union is reported by `guardActive`/`killSwitchActive`),
  `ipv6Blocked`,
  `dnsMode`, `dnsResolverAttached`, `retryAttempt`, `retryInSeconds`, `lastError`,
  `serverMode`, addresses (v4/v6), endpoint, handshake/byte telemetry,
  helper telemetry and capabilities. `serverMode` reports the server
  experiment mode (`AUS`/`LITE`/`FULL`) or `transitioning` while a server
  mode transition is reserved/in progress (matching the
  `server_mode_exclusion` preflight value). Preflight check ids:
  `developer_mode`, `server_mode_exclusion`, `profile_validation`,
  `endpoint_resolution`, `wireguard_helper`, `wireguard_module`,
  `wireguard_tools`, `ipv4_runtime`, `mtu`, `dns_mode`, `dns_runtime`,
  `dns_leak_risk`, `device_conflicts`, `ipv6_feature`,
  `ipv6_forwarding`, `ipv6_nat66`, `ipv6_dns`, `ipv6_readiness`,
  `openvpn_mobile`, `fwmark_available`, `stale_wg1`. Error codes: 409
  `wireguard_server_active`, `profile_invalid` (preflight reasons, e.g.
  `dns_leak_risk:dns_leak_requires_profile_or_accept`,
  `ipv6_feature:disabled`, `ipv6_address_required`, `fwmark_exhausted`),
  `handshake_failed` (`handshake_timeout`, `helper_up_failed`,
  `firewall_failed`, `route_failed`, `squid_failed`, `dns_failed`,
  `probe_failed`, `profile_restart_failed`, `profile_switch_failed`,
  `sync_failed`), `confirmation_required`, `device_conflict`. The former
  `profile_active`/`profile_switching_deferred` and enable-time
  `ipv6_runtime_deferred` errors are gone; `ipv6_runtime_deferred` in the
  import parser became `ipv6_address_required`.
* **Coexistence and teardown:** server `PUT /mode` returns
  `409 wireguard_provider_active` while any provider profile is enabled or
  active (including `SWITCHING`/`DEGRADED`); OpenVPN Mobile warns only.
  Developer Mode deactivation, factory reset and boot without Developer
  Mode wipe provider profiles/state/runtime/routes/Squid ACLs/resolvers;
  boot with `enabled=true` re-runs the start flow. v7 backup restore
  quiesces/wipes the provider and restores persisted profiles/enabled
  intent (see backup contract below); `includeKeys=false` leaves the
  provider disabled with `NO_PASSWORD_WIREGUARD_PROVIDER_NOT_IMPORTED`.
  Device assignment
  exclusivity with Tor/VPN Connect is unchanged, and generator rules
  defensively exclude conflicting devices.
* **Deferred to follow-up:** VM106 live dual-stack/kill-switch/switch/
  backup-restore E2E (no live VM run), the live Phase 4 authorization packet
  matrix (see the Phase 4 section below) and telemetry/diagnostics UI polish.

### WireGuard backup contract (Phase 3c)

v7 backups carry `eblocker-config/wireGuardState.json` (server + provider
blocks, format marker `shedowe-wireguard-backup-v1`). Server state covers
mode (`AUS`/`LITE`/`FULL`), endpoint, private/public server key, ULA `/64`,
peers (ID/name/keys/allowedIp/allowedIp6/deviceId/allowLanAccess/tunnelMode/
customAllowedIps) and peer ID sequence; provider state covers all profiles
(ID/name/description/keys/addresses/DNS servers/`dnsMode`/MTU/routing mode/
custom CIDRs/killSwitch/`acceptDnsLeak`/deviceIds/peers with public key,
endpoint, port, keepalive and PSK), persisted enabled-profile intent
(`enabledProfileId`) and profile ID sequence; runtime-only `activeProfileId`
and `runtimeState` are not exported. All private/preshared keys use
`@JsonEncrypt` and are encrypted with the backup password (AES-256-GCM);
export without a `CryptoService`
fails closed (`EncryptionUnavailableException`), so plaintext secrets never
reach a v7 archive. Runtime files (`wg0.conf`, `wg1.conf`, ip rules/routes)
are never exported.

Restore hook order: archive format/entry audit and a full dry-run validation
pass run first (no teardown, no mutation); then the restore teardown hook
stops `wg0`/`wg1` and clears helper state, keys, tables/rules, guard marks,
resolvers, Squid ACLs and firewall; then the WireGuard provider validates
server/provider payloads, keys/CIDRs/endpoints, archived device references
(unknown device, Tor or VPN Connect conflict rejected), duplicate profile
assignments and server↔provider exclusivity before restoring persisted state
with original IDs and sequences. The server restarts only when Developer
Mode is active (FULL keeps the boot IPv6-prerequisite fail-closed rule);
the provider starts its enabled profile only when Developer Mode is active
and server mode is `AUS`, rebuilding routes/tables/guard/firewall/Squid/DNS.
Start failures leave the server `AUS` or provider disabled with runtime
absent and no stale rules. A no-password / `includeKeys=false` import skips
both blocks with `NO_PASSWORD_WIREGUARD_NOT_IMPORTED` and
`NO_PASSWORD_WIREGUARD_PROVIDER_NOT_IMPORTED`, leaving the server `AUS` and
provider disabled.

### HTTPS exception backup contract (#101)

v7 backups carry `eblocker-config/sslExceptions.json` after
`eblocker-config/wireGuardState.json` (payload format marker
`shedowe-ssl-exceptions-backup-v1`, schema version 1; missing/zero schema and
null lists default tolerantly; negative schema is corrupt and schema > 1 is
rejected as unsupported). The entry contains exact exceptions, temporary
exceptions (scope `ALL_DEVICES`/`DEVICES`, state `ACTIVE`/`EXPIRED`/`REVOKED`),
suggestion dismissals and the bounded audit log (last 50 entries with their
24 h `expiresAt`, `undone` state and sanitized `before` snapshots so undo
conflict checks keep working after restore). Hosts, labels, device IDs, actor
refs, dismissal keys, audit target IDs/hosts and `before` maps are encrypted
per value with `@JsonEncrypt` (AES-256-GCM via the backup password); export
without a `CryptoService` fails closed (`EncryptionUnavailableException`) and
`includeKeys=false` skips the entry with
`NO_PASSWORD_SSL_EXCEPTIONS_NOT_IMPORTED`. Only allowlisted snapshot metadata is
serialized; Squid ACL/temp artifacts and secrets are never exported. Export reads
one consistent single-lock snapshot and omits stale inactive temp entries beyond
24 h/100 so fresh valid exports validate cleanly.

Restore validates and clamps the payload under the service lock: hosts/IPs via
`SslExceptionHostValidator` (IPs only for exact entries), scope/state enums,
strict field types and bounded exact/dismissal/device-ID arrays and free-text
lengths, timestamp bounds against trusted restore time (`createdAt <= now`,
temporary duration 1–60 min and active lifetime <= 60 min from restore,
`revokedAt <= now`, audit `expiresAt <= createdAt + 24 h`, so crafted future
timestamps cannot extend a TLS bypass or re-enable expired undo), strict
per-key/type validation of undo `before` snapshots including id/target match
and label <= 60, active temp dedupe/caps (20 active, 64 distinct active hosts),
100 inactive temp retention with 24 h pruning, and last-50 audit cap.
Missing-existing device IDs in temp/audit entries are preserved like live stores
(device deletion leaves them; ACLs yield no address), malformed device IDs are
filtered with warning, and a DEVICES temp entry with no valid device is
dropped. Invalid/foreign/over-cap/filtered/pruned entries are reported with
`SSL_EXCEPTIONS_PARTIALLY_IMPORTED`; structural format mismatch fails before
any mutation. All four store saves, exact/temp Squid artifact regeneration and
the reload are inside one rollback block (save or artifact failure restores
coherent previous stores and ACLs). Older v7 archives without the entry are
accepted as no-ops and leave existing HTTPS exceptions untouched.

#94 format hardening: archive format is detected explicitly from manifest
metadata and entries. Classic `VERSION_6_WITH_WIREGUARD` (`wireGuard.json`,
unsigned version 6) is rejected with the localized unsupported-format error
(`adminconsole.config_backup.error.unsupported_format`) as are unknown
version 6/7 formats without authentication metadata, foreign/extra entries
(`wireGuard.json` in Shedowe v6/v7 or `wireGuardState.json` in v5/v6),
duplicate and out-of-order entries — always before teardown or any provider
mutation. Shedowe v1–v5, v6 signed and v7 encrypted archives (including older
v7 archives without the WireGuard entry) remain readable.

### Provider UI (Developer → WireGuard → Provider)

The WireGuard tab has two sub-tabs: **Server (incoming)** (the existing
server experiment controls) and **Provider (outgoing)**. Both are inside the
Developer Mode page; while Developer Mode is inactive the provider sub-tab
shows the gating notice and makes no provider API calls (403
`adminconsole.developer.error.inactive` switches to the gating state and
clears provider data). All labels/errors are localized in EN and DE
(`ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.*`, `SUBTAB.*`,
`CONFLICT.WIREGUARD_PROVIDER_ACTIVE`), no raw backend keys or secret values
are rendered, and state is never toggled optimistically.

* **Status panel:** live from `GET /provider/status` (polled every 5 s
  while visible, manual refresh button). Shows state chip
  (`DISABLED/STARTING/CONNECTED/DEGRADED/SWITCHING/ERROR/STOPPING`, text +
  symbol, never color-only), active profile, `wg1` addresses, endpoint host
  and resolved `IP:port`, handshake age, rx/tx, `guardActive`,
  `killSwitchActive`, `killSwitchConfigured`, `ipv6Blocked`, DNS mode and
  `dnsResolverAttached`, assigned devices (names resolved from the devices
  API), retry attempt/countdown, localized `lastError`, `serverMode`,
  backend capabilities/enabled flags and helper summary. Binary flags show
  `—` when the backend omits them. Warnings are shown for `DEGRADED`
  (with localized `handshake_stale`/`interface_missing` and retry
  countdown), `SWITCHING`, `ERROR`, active retry/backoff, `ipv6Blocked`
  (fail-closed IPv6), `killSwitchConfigured=false` (fail-open WAN/DNS
  fallback), active guard and a non-`AUS` server-mode banner.
* **Profiles:** secret-free cards from `GET /provider/profiles` showing
  id/name/description, public key (`hasPrivateKey`, `hasPresharedKey`),
  canonical addresses, DNS servers + DNS mode, configured/effective MTU,
  provider routing mode, effective AllowedIPs, custom CIDRs, kill-switch,
  `acceptDnsLeak`, assigned devices and peer table (public key, endpoint,
  port, keepalive, PSK presence only). Empty, loading, offline/error and
  retry states are covered. Private/preshared keys, `privateKey` and
  `presharedKey` response fields are never rendered (normalization strips
  them defensively).
* **Create/edit form:** name, description, optional private key (password
  input; empty generates a key pair via the helper on create; on edit empty
  or `************` keeps the stored key), addresses (host `/32` or `/128`,
  canonicalized; ≤8; unsupported hosts rejected), DNS mode
  `PROFILE`/`DEFAULT` with IPv4/IPv6 literal servers (≤4, required for
  `PROFILE`), optional MTU 1280–1500 (auto default 1420 IPv4 / 1280 IPv6
  or `::/0`, with live effective-MTU preview), provider routing
  `FULL_TUNNEL`/`LAN_ONLY`/`CUSTOM` with client-side CIDR mirror (≤64
  entries, ≤4096 chars, `::/0` allowed, `0.0.0.0/0` rejected as ambiguous,
  live resolved AllowedIPs preview), kill switch (default on with
  fail-closed explanation and fail-open warning when off), explicit
  `acceptDnsLeak` confirmation dialog with leak warning, and 1–8 peers
  (public key, endpoint host normalized like the server endpoint editor,
  port, PersistentKeepalive, optional PSK with `************` keep
  semantics and per-peer `clearPresharedKey`). Client validation mirrors
  the backend rules and maps backend field errors (`errors[]`) to localized
  field messages, including per-entry `customAllowedIps[i]` errors rendered
  beside the CIDR field with entry index and `aria-describedby`/`role=alert`
  linkage; `device_conflict` on save is re-confirmed and retried with
  `force=true`. Editing sends the existing `deviceIds` so devices are not
  cleared.
* **Import wg-quick `.conf`:** paste or upload (client-side ≤64 KiB check,
  UTF-8 read) with optional profile name; `POST /profiles/import` returns
  the secret-free preview plus localized field/line errors and warnings
  (`listen_port_ignored`, `persistent_keepalive_zero`); HTTP 400 import
  result envelopes are rendered as previews. Commit is possible only after
  a valid preview of the unchanged text and calls `?commit=true`; the raw
  config text is cleared from component state after commit and never shown
  in the preview.
* **Enable/disable/switch/delete:** enable always runs
  `GET /preflight?profileId=` first; a blocked preflight shows the checks
  and makes no `PUT`. Passing preflight opens an explicit confirmation
  (warning count when warnings/`requiresConfirmation` exist; a switch
  confirmation naming source and target when another profile is
  active/runtime-owned). Only after confirmation is
  `PUT /profiles/{id}/enabled {enabled:true}` sent; `SWITCHING`/rollback
  results come from the returned status plus a profiles/status refresh.
  When a double-failure `ERROR` state keeps the previous profile active and
  enabled (`status.activeProfileId === profile.id`, `profile.enabled=true`),
  that profile card shows **Retry enable** (with a retry confirmation
  explaining the held route reuse) next to Disable so the backend retry via
  `PUT /enabled {enabled:true}` stays reachable; non-active profiles keep the
  normal Enable/Disable actions. Disable stays available as the explicit
  fail-open path that releases the guard. `409 handshake_failed` reasons
  (`profile_switch_failed`, `enable_failed`, `handshake_timeout`,
  `firewall_failed`, `helper_up_failed`, `route_failed`, `squid_failed`,
  `probe_failed`, `dns_failed`, `profile_restart_failed`, `interrupted`),
  `409 profile_invalid` reasons (`ipv6_address_required`,
  `dns_leak_risk:dns_leak_requires_profile_or_accept`, `fwmark_exhausted`,
  `stored_profile_invalid`, `wireguard_server_active` → server-active
  message, `preflight_failed` → preflight-blocked message with the first
  failed check label/value, generic preflight check reasons shown via the
  localized check label/value, generic fallback otherwise) and
  `409 wireguard_server_active` are localized with detail. Switch
  confirmation uses warning-free copy when preflight reported 0 warnings
  and a `{count}` warning sentence only when warnings exist. Disable is
  confirmed with explicit fail-open copy before `PUT {enabled:false}`.
  Delete confirms that an active/enabled profile is stopped/torn down and
  removes assignments/DNS/routes. Server `PUT /mode` 409
  `wireguard_provider_active` is localized in the server sub-tab.
* **Preflight panel:** read-only checks with PASS/WARN/FAIL text + symbol,
  localized `CHECK.*` labels for all 21 backend check ids plus an `UNKNOWN`
  fallback (unknown ids never show the raw key), measured value, summary
  (passed/blocked/warnings) and confirmation note; errors have retry.
* **Devices & routing:** per-profile device panel loads tracked devices from
  `/api/adminconsole/devices`, pre-selects saved ids, saves via
  `PUT /profiles/{id}/devices {deviceIds, force:false}` and handles
  `409 device_conflict` by showing the conflict list (device name +
  localized Tor/VPN Connect/other-profile reason) and requiring an explicit
  second confirmation before retrying with `force:true`. Routing is edited
  in the profile form (or via `PUT /profiles/{id}/routing` in the service
  layer) with client-side canonicalization and validations identical to the
  backend.
* **Export and danger zone:** Download `.conf`
  (`GET /profiles/{id}/client-config`) and Show QR
  (`GET /profiles/{id}/qrcode`, PNG modal with filename from
  `Content-Disposition`, focus on heading, Escape/Close, Object-URL revoke
  and focus return) both require a warning confirmation that the payload
  contains private/preshared keys; the config is passed straight to the
  Blob download and never stored in component state or rendered. Regenerate
  key pair confirms (stronger copy and `?confirm=true` when peers exist) and
  shows only the new public key. Reset provider data confirms the full wipe
  (`POST /provider/reset`) and clears local state. Mutating action buttons
  (enable/retry, disable, edit, delete, form save, devices save/force,
  key-pair regenerate, provider reset) are disabled while busy or during
  `STARTING`/`SWITCHING`/`STOPPING`; read-only/export actions (preflight,
  devices panel toggle, download, QR) stay available. Provider tab buttons
  are ≥44 px; tables scroll inside their container on narrow screens;
  reduced motion is respected. Device panel and import result regions use
  bound `aria-labelledby`/localized `aria-label` accessible names.
* **Request sequencing:** status/profile/device reads carry a request
  generation: a response from an older read is ignored once a newer read is
  requested or an action result has been applied, and a refresh requested
  while a read is in flight (poll, manual refresh or post-action
  reconciliation) is queued and run fresh after the current read settles, so
  stale poll/list responses can never overwrite fresh action results. The
  refresh button also queues behind an in-flight poll instead of being
  ignored.
* **Verification:** Vitest service/component tests cover normalization,
  validators, error/reason/conflict/preflight mapping, import envelope and
  no-call gating; i18n parity tests cover all provider keys/placeholders;
  the mocked-API Playwright check covers EN 1280 px and DE 390 px flows with
  zero console/page errors. No live VM106 provider run was performed for
  this UI change.

### HTTPS suggested exceptions backend (#101 P4–P6)

The backend for the SSL-failure decision rows is enabled without UI changes
(Developer Mode adminconsole API):

- `GET /api/adminconsole/ssl/errors` remains compatible (`domains`/`modules`
  maps and legacy `deviceIds`/`domains`/`errors`/`lastOccurrence`) and adds
  normalized `domain`/`kind` (`HOST`/`IP`), structured `devices`, mapped
  `errors` (`CERT_ERROR`/`TLS_RESET`/`OTHER`) plus `rawErrors`,
  `occurrenceCount`/`occurrences`/`firstOccurrence`/`lastOccurrence`/
  `windowDays` (7), `existingRules` (exact/temp-enabled apps/trusted websites/
  central & local DNS allow rules), `activeTest` and `dismissed`; module
  entries gain devices/errors/count/occurrences/existingRules.
- New adminconsole JWT endpoints under `/api/adminconsole/ssl/`:
  `GET /exceptions` (active temp + exact + recent audit + dismissals),
  `POST /exceptions/temporary` (host, optional deviceIds; duration 1–60 min,
  default 10; max 20 active, active dedupe), `DELETE
  /exceptions/temporary/{id}` (200/404/410; expired returns 410), `POST
  /exceptions/exact` (host or exact IP, optional label ≤60; idempotent),
  `DELETE /exceptions/exact/{id}`, `POST /suggestions/dismiss` (204),
  `DELETE /suggestions/dismiss?key=` (204), `POST /exceptions/undo/{auditId}`
  (24 h/last 50 audit; 409 `UNDO_CONFLICT` if changed), `POST
  /exceptions/preview` (`TEMP`/`EXACT`/`DNS_ALLOW`; DNS delegates to
  `CentralDomainRuleService.preview`).
- Hosts are trimmed/IDN→ASCII lowercased, ≤253 chars, labels validated, no
  scheme/path/query/`@`/`:`/`*`/leading dot/bare TLD; IP literals only for
  exact entries and never CIDR. Device IDs must exist.
- `SslExceptionService` stores `SslExactException`, `SslTempException`,
  `SslSuggestionDismissal` and `SslExceptionAuditEntry` containers in
  DataSource (host/device IDs only, no URLs/secrets). Expiry is server-side
  (startup purge + 10 s low-priority sweep on `Clock`), recording-off revokes
  active temp entries with `RECORDING_DISABLED` audit, and `clearErrors`
  leaves exceptions/audit intact. Every expiry observation path regenerates
  artifacts and reloads Squid synchronously on state change; artifact write
  failures return `500 SSL_EXCEPTION_ARTIFACT_FAILED`, roll back the mutation
  and restore previous ACL files (next 10 s sweep retries); inactive
  EXPIRED/REVOKED entries are pruned persistently at 24 h/100. Suggestion
  JSON carries `occurrenceCount` plus the legacy `totalCount` alias.
- Squid artifacts: source files under `/opt/eblocker-icap/network/`
  (`sslexactexceptions` anchored `^host$` regex lines, `sslexactips` exact IP
  `dst`, `ssl-temp-exceptions/ssl-temp-exceptions.conf` + `ssl-tmp-host-<n>`
  + per-device `ssl-tmp-dev-<n>` address files) are copied to `/etc/squid/`
  by `squid_reconfigure` (pruning stale `ssl-tmp-*`). The template defines
  `acl sslexactexceptions ssl::server_name_regex`, `acl sslexactips dst`, adds
  exact splice pairs after the legacy whitelist pairs before `ssl_bump bump`,
  and includes `/etc/squid/ssl-temp-exceptions.conf` before the default bump
  (parental-control/domain-blacklist overrides preserved). Legacy
  `AppWhitelistModule` data is never modified; factory reset removes the
  artifacts.
- v7 configuration backups include the exception stores and audit in
  `eblocker-config/sslExceptions.json` (hosts/device IDs encrypted per value,
  no ACL artifacts/secrets); restore validates/clamps the stores and
  regenerates artifacts/reloads Squid. See “HTTPS exception backup contract”
  above.
- API details/response examples for the follow-up Vue PR are in the PR
  evidence `api-contract.md`.

### HTTPS suggested exceptions UI (#101 P4–P7)

The Vue settings UI consumes the backend above without further backend
changes:

- **Communication Failures (`#!/https/fails`):** recording switch, both
  tables, bulk edit and "Delete all recordings" stay. Domain rows are
  expandable decision rows (exact host/IP badge, structured devices with
  HTTPS/error-recording flags, mapped reason hint with raw errors toggle,
  frequency/first/last in the 7-day window, relative+absolute last
  occurrence, `existingRules` chips for exact/legacy apps/trusted
  websites/central and local DNS allows, effect summary). App rows keep
  their columns and add the same structured metadata, per-row "App
  vertrauen" with undo, "Details" and hide. Bulk selection stays
  page-limited.
- **Actions:** "Einmal testen" dialog (5/10/15 min default 10, suggestion
  device scope preselected plus explicit "Alle Geräte", live
  `POST /ssl/exceptions/preview` effect/warnings, per-device scope blocked
  when a selected device has no known IP, copy states the admin must retry
  the app), temporary create/stop/undo with visual countdown and
  `aria-live` announcements only for start, one minute left and expiry,
  new-failure hint when `lastOccurrence > createdAt` (the backend
  `activeTest` DTO has no `createdAt`; the UI enriches it from
  `overview.tempExceptions`, so if that overview fetch fails the countdown
  still works from `expiresAt` while the new-failure/keep hints are hidden);
  "Dauerhaft erlauben" with exact-host dialog (optional label, preview
  warnings), existing/new app and trusted website legacy dialogs behind an
  explicit subdomain-coverage warning (Squid leading-dot behavior); the same
  confirmation (listing all selected domains and preview warnings) gates the
  bulk "New trusted app (legacy, includes subdomains)" / "Add to existing
  trusted app (legacy, includes subdomains)" / "Add to trusted websites
  (legacy, includes subdomains)" actions, which are labelled as legacy
  module actions instead of exact HTTPS exceptions; "DNS-Freigabe…"
  deep link; hide/unhide via `POST /ssl/suggestions/dismiss` and
  `DELETE ?key=` with a "Hidden suggestions (N)" section; "Regel öffnen"
  deep links to the owning rule (`sslexceptions` with `?host=`,
  `trustedappsdetails` with highlighted domain, or device Rules tab with
  highlight); undo toast "Saved"/"Undo" (~8 s, `role=status`, no focus
  steal) plus persistent panel undo.
- **HTTPS exceptions tab (`#!/https/exceptions`, state `sslexceptions`):**
  lists active temporary exceptions (scope/devices, expiry, remaining time,
  stop & revoke), permanent exact exceptions (label, scope, delete with
  confirmation) and the last 50 audit entries (24 h undo window, disabled
  for undone/expired/`RECORDING_DISABLED`), with undo, localized
  `UNDO_CONFLICT` message + reload, distinct "Not undoable (recording
  disabled)" state, loading/empty/offline/error+retry.
- **State/reconciliation:** new exception/dismiss/undo mutations await the
  backend and reconcile from fresh `GET /ssl/exceptions` and
  `GET /ssl/errors` reads with request-generation guards so stale in-flight
  responses are ignored. Clearing recordings and toggling recording both bump
  the suggestion epoch before resetting local suggestions, so an in-flight
  `/ssl/errors` response cannot resurrect cleared or post-toggle rows.
  "Delete all recordings" resets suggestions locally (no `/ssl/errors`
  reload), reloads `GET /ssl/exceptions`, and leaves exceptions, dismissals
  and audit intact; recording-off reloads the overview after the backend
  revokes temporary tests. The 204 dismiss/undismiss and DELETE temp/exact
  responses carry no audit id; derived undo is only attached when the
  post-mutation overview refresh succeeded and contains a newly added
  matching audit entry (captured against pre-action audit ids), never from a
  stale overview and never an older same-target entry. Legacy app trust and
  legacy dialogs have no server audit endpoint: legacy dialogs refresh
  suggestions/overview after success without undo; app trust updates the row
  from the successful `PUT /trustedapps/enable` response (not optimistic),
  its inverse-toggle undo is available only while the toast is shown (~8 s)
  and revalidates the current app state before acting, showing the
  `APP_UNDO_CONFLICT` refresh message if another admin changed it. No
  optimistic row state.
- **DNS deep link contract:** `DevicesDetailsPage` accepts
  `initialTab: 'rules'` and `prefill: {domain, action, includeSubdomains,
  deviceId}` in route params and the URL query
  `#!/devices/details?deviceId=…&tab=rules&domain=…&action=ALLOW&includeSubdomains=false`;
  the rule is prefilled but never auto-applied — preview and confirm are
  still required; the prefill note resets after applying the rule or
  switching devices. `router.goToState`/`buildHashForState` forward extra
  query parameters while keeping existing routes unchanged.
- **Wording/help:** persistent callout distinguishes HTTPS exception (ends
  TLS inspection for the exact host only, no subdomain/DNS effect) from
  DNS allow (domain filter only, TLS inspection stays); bulk legacy actions
  are labelled as legacy trusted-app/trusted-website actions (exact HTTPS
  exception remains the recommended per-row action); audit rows show
  "Not undoable (recording disabled)" for `RECORDING_DISABLED`; HTTPS help
  topic and inline help text updated.

## Security model and limits

* **Default posture unchanged and re-enforced every boot:**
  `openssh-server` is installed as a package dependency (`eblocker-baseconfig`
  `Depends`) but `ssh.service`/`ssh.socket` are disabled and stopped, there is
  no listener on port 22, root is locked (password field `!`, no retained hash
  in `/etc/shadow` or `/etc/shadow-`) and no SSH host keys are baked into
  images. `eblocker-baseconfig.postinst` stops/disables SSH after install
  unless an active Developer Mode drop-in is present or a VM image build
  marker (`/run/eblocker-image-build`) is set. On every boot,
  `eblocker-developer-guard.service` runs before SSH, verifies the device-bound
  activation token offline and re-enforces the lockdown (root hash removed,
  root/developer SSH keys and drop-in removed, SSH stopped/disabled) unless
  Developer Mode is validly activated; it changes nothing when activated.
* **Online activation only**: activation requires an authenticated admin
  console session and network reachability to the license service; there is
  no offline key import. After activation the signed token works offline and
  requires no further server contact.
* **No server-side tracking**: no device registry, heartbeats, usage
  statistics, server-side deactivation or lock state. Deactivation is local
  and permanent for that token; re-activation requires a current key.
* **Token**: Ed25519-signed, bound to the device id, stored `0600` in a
  `0700` directory on the device; verification uses the embedded public key
  and, for the boot guard, the packaged root-owned copy
  `/opt/eblocker-icap/scripts/developer-signing-public.pem`. Tokens do not
  expire. Both the Java service and the boot guard verify the same token
  rules including the device id from
  `/opt/eblocker-icap/registration/registration.properties`.
* **Privileged actions**: fixed allowlisted root helper scripts with strict
  input validation (regex/clamps, stdin for secrets, no shell interpolation),
  invoked through the setuid-root `script_wrapper`.
* **script_wrapper is not gated**: `script_wrapper` executes the
  `developer_*` helpers regardless of the Java activation gate; any code
  execution as `icapd` is already equivalent to Developer Mode access, so the
  activation gate is an application-level control rather than a privilege
  boundary against a compromised `icapd` process.
* **Sandbox**: `icapserver.service` keeps `ProtectSystem=strict`,
  `ProtectHome=true`, `PrivateTmp=true`, `NoNewPrivileges=false` (required for
  the setuid `script_wrapper`), the minimal capability set without
  `CAP_SYS_ADMIN`, and explicit `ReadWritePaths`. Developer Mode adds only
  `/etc/ssh`, `/etc/unbound` and `/etc/systemd/system` to `ReadWritePaths`;
  `/etc` and `/etc/shadow` stay read-only. `chpasswd`/`passwd` and the atomic
  shadow rewrite need write access to `/etc` (`/etc/.pwd.lock`, temporary
  `/etc/shadow+` rename and `/etc/shadow-` backup). `developer_root_password`
  and `developer_root_lock` therefore run those operations in transient
  `systemd-run` units outside the sandbox (the password is passed via a
  root-only file on stdin, never argv/logs); `developer_root_lock` removes the
  root hash via `developer_shadow_lock` instead of only prefixing `!` with
  `passwd -l`. The separate `eblocker-developer-guard.service` runs as root
  outside the sandbox before SSH on every boot.
* **OS-level note**: Developer Mode is an application-level access gate plus
  default OS lockdown (disabled SSH, root password hash removed from
  `/etc/shadow` and `/etc/shadow-`, no host keys) re-enforced by the boot
  guard before SSH starts. It is not a protection against someone with
  physical console access, existing root access on the device, or the ability
  to modify the OS/image (including disabling or editing the guard unit); do
  not treat the editable local token check as tamper-proof against local
  root. Manually enabling SSH after boot while inactive is only corrected at
  the next boot.
* **Web console**: admin JWT auth plus short-lived one-time ticket, one PTY
  per connection, login handled by `/bin/login`/PAM.
* **Admin page**: no default password, bcrypt hash, secure session cookie,
  login rate limit, no external assets, no directory listing; container not
  exposed directly, runs read-only with all capabilities dropped and
  no-new-privileges; state/key files `0600`/directory `0700`; host firewall
  allows `18091` only from ShieldPM and is applied fail-closed before container
  start and persisted across reboots via `eblocker-license-firewall.service`.
* **Not provided**: raw configuration editors (ICAP/Squid/Unbound/Corefile/
  filter rules), beta update channel, mobile app/Pi-specific changes,
  arbitrary command execution API, packet capture.
* **Revocation limit**: a device that already has a valid token stays active
  until locally deactivated or factory-reset; rotating the developer key
  only affects new activations. Lost signing keys only affect new tokens.

## Packaging, VM images, factory reset

* `eblocker-baseconfig/src/deb/control/control` adds `openssh-server` to
  `Depends`, so regular APT updates install the already published OpenSSH
  `1:10.7p2-1+deb12u0.eblocker1` packages. The service stays disabled by
  default as described above.
* `tools/vm/build-vm-image.sh` no longer purges `openssh-server`/
  `openssh-sftp-server`. Finalization stops/disables `ssh.service` and
  `ssh.socket`, asserts no listener on port 22, removes `/etc/ssh/ssh_host_*`
  (generated per device on first enable), cloud-init/developer sshd drop-ins,
  `/root/.ssh`, the build user, and locks root (`passwd -l root`,
  `usermod -L root`). Offline disk checks assert the package is installed,
  no SSH enable symlinks/host keys/developer artifacts exist, and root is
  locked. A build-only marker `/run/eblocker-image-build` keeps the build SSH
  connection alive while packages are installed.
* Admin-configured updater quiet settings persist in Redis and are mirrored
  by `QuietUpdateSettingsStore` to `/opt/eblocker-icap/updater/settings.conf`
  (`0644 icapd:icapd`; packaged directory `0750 icapd:icapd`) for the root
  `eblocker-updater.service` script, which parses only whitelisted integer
  lines without sourcing the file. The directory is outside package conffiles
  so upgrades preserve it; factory reset removes `settings.conf`.
* Updater restart bundling/drain helpers are packaged in
  `/opt/eblocker-icap/bin/` (`updater-common.sh`,
  `updater-restart-services.sh`, `eblocker-reboot.sh`, mode 0755 root:root):
  maintainer scripts stage service restarts in
  `/run/eblocker-updater-restart-needed` while the updater runs, updates
  classify reboot need explicitly instead of touching `/run/reboot-required`
  for eBlocker package/UI/list updates, and `eblocker-reboot.service` gates
  reboots on a bounded quiet wait and connection drain with additive
  `UpdatingStatus` fields (`rebootPending`, `rebootScheduledAt`,
  `rebootReason`, `drainState`). The gate lock
  (`/run/eblocker-updater-reboot.lock`) is mode 0600 root-only with
  owner/mode/symlink validation (fail closed), manual preemption of a pending
  reboot uses `/run/eblocker-updater-reboot-now` without starting apt/dpkg,
  stopped frontends are restored on reboot failure/abort, updater-active
  markers carry/validate PIDs with stale cleanup, and recovery is refused
  while a reboot gate is pending/quiet-waiting/draining/rebooting (API 409
  `adminconsole.updates.error.recoveryBlockedByPendingReboot`; shell guard
  before dpkg on pending/flag, active `eblocker-reboot.service`, held gate
  lock or live updater marker). Without a pending gate, recovery repairs
  dpkg, records a manual (`automatic=0`) pending reboot and uses the gated
  `eblocker-reboot.sh` drain/reboot path instead of a direct reboot.
* The settings UI consumes the additive `UpdatingStatus` reboot/drain fields
  without new backend endpoints or configuration keys: `UpdatePage.vue` and
  `UpdatingView.vue` render localized pending-reboot reasons, the scheduled
  deadline/countdown and mapped `drainState`, disable new update starts and
  the automatic-updates toggle while `rebootPending`, and offer a confirmed
  immediate reboot action via the existing
  `POST /api/adminconsole/updates/status {"updating":true}` preemption
  (`RebootNowDialog.vue`). `UpdatingView` polls
  `GET /api/adminconsole/updates/status` every 2 s (and refreshes immediately
  after a reboot request) because `/systemstatus` caches `updatingStatus`
  once the updater stops; `/systemstatus` remains the source for
  `executionState` and the fallback snapshot. Polls are sequence-guarded/stale
  responses ignored, the reboot action is blocked with an explanation during
  checking/downloading/recovering, and an unconfirmed request clears to a
  retryable error after 20 s (`settings/useRebootAction.ts` shared by both
  views). `getUpdatingStatus` normalizes unknown drain states to `idle`, and
  `settings/services/update.ts` holds the reason/countdown/drain mapping
  helpers.
* `eblocker-icapserver/src/main/package/scripts/factory_reset` removes
  `/opt/eblocker-icap/developer/` (token, `debug.json`, state), stops and
  disables `ssh.service`/`ssh.socket`, removes
  `/etc/ssh/sshd_config.d/10-eblocker-developer.conf` and
  `/etc/ssh/eblocker-developer/`, removes the Unbound/TLS-forwarder/QUIC-proxy
  debug drop-ins and empty drop-in directories, and runs
  `systemctl daemon-reload`. Those paths are in the icapserver sandbox's
  `ReadWritePaths`. A UI-triggered factory reset runs inside the
  `icapserver.service` sandbox (`ProtectSystem=strict`, `ProtectHome=true`),
  where shadow rewrites cannot write `/etc` and `/root` is hidden. The reset
  therefore delegates root locking and legacy `/root/.ssh/authorized_keys`
  removal to `developer_root_lock`, which runs `developer_shadow_lock`
  (removes the root hash from `/etc/shadow` and `/etc/shadow-`) and
  `rm -f /root/.ssh/authorized_keys` in transient `systemd-run --wait` root
  units outside the sandbox, with a direct fallback in systemd-less contexts
  such as the VM image finalization/RPi chroot. Failures abort the reset and
  are logged to the console instead of being ignored. Device SSH host keys
  are kept (they are device-specific and regenerated if missing); Squid debug
  state is cleared with the developer state directory and the factory-reset
  placeholder Squid configuration.
* `tools/rpi/build-rpi-image.sh` likewise includes the OpenSSH 10.7p2 backport
  packages in the local build repository in both modes, keeps
  `openssh-server` installed in the default image but disables
  `ssh.service`/`ssh.socket` (unmasked so Developer Mode can enable them),
  removes baked host keys/root authorized keys, locks root and verifies this
  state offline; root-SSH mode (`EBLOCKER_RPI_ROOT_PASSWORD`) remains an
  explicit opt-in that enables root password login and first-boot host keys.

## Verification commands

```bash
python3 tools/generate-config-reference.py --check
bash tests/ci/test-developer-scripts.sh
bash tests/ci/test-security-hardening.sh
(cd tools/license-server && go test ./...)
(cd eblocker-tls-forwarder && go test ./...)
(cd eblocker-quic-proxy && go test ./...)
bash tests/ci/test-release-assets.sh
git diff --check
```

On the device (after activation/tools are implemented and packages installed):

```bash
# default locked-down state / boot guard
systemctl is-enabled eblocker-developer-guard.service
systemctl status eblocker-developer-guard.service --no-pager
journalctl -b -u eblocker-developer-guard.service --no-pager
dpkg-query -W -f='${Status} ${Version}\n' openssh-server
systemctl is-enabled ssh.service ssh.socket || true
systemctl is-active ssh.service ssh.socket || true
ss -ltn | grep -E '[:.]22[[:space:]]' || echo "no ssh listener"
passwd -S root
awk -F: '$1=="root"{print ($2=="!" ? "root-field=!" : "root-field=hash-or-other")}' /etc/shadow /etc/shadow-
test ! -e /etc/ssh/sshd_config.d/10-eblocker-developer.conf && echo "no developer ssh drop-in"
test ! -e /etc/ssh/eblocker-developer/authorized_keys && echo "no developer authorized keys"
test ! -e /root/.ssh/authorized_keys && echo "no root authorized keys"
test ! -e /opt/eblocker-icap/developer/activation.json && echo "not activated"

# license service health / admin (APT host or via ShieldPM)
curl -fsS http://10.0.17.83:18091/license/healthz
docker inspect --format '{{.State.Health.Status}}' eblocker-license-server
systemctl is-enabled eblocker-license-firewall.service
systemctl is-active eblocker-license-firewall.service
sudo iptables -S DOCKER-USER | grep 18091
# manual firewall re-apply:
sudo systemctl restart eblocker-license-firewall.service
```
