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
{"key":"ABCD2345","deviceId":"<device-id>","deviceName":"eblocker-vm","appVersion":"4.6.14.20261231000000"}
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
The same applies to the P0 diagnostic foundation routes under
`/api/adminconsole/diagnostic-tools/*` (`GET tools`, `GET/POST runs`,
`GET runs/{id}`, `POST runs/{id}/end`, `POST runs/{id}/cancel`): they require
an authenticated admin session plus active Developer Mode, persist run
metadata in `analysis:run:{id}` with index `analysis:runs` (1 h TTL after
finish, max 24 h, at most two concurrent runs, one `DEVICE_ANALYSIS` per
device, `409` with the active run id on conflict), recover active runs as
`INTERRUPTED` on startup and remove all run data on Developer Mode
deactivation (factory reset wipes Redis). Audit lines log only event, run id,
tool, device id and admin user/session identifiers — never params, origin
URLs, content or client IP. The hub UI, recorder, Tor probes, device-analysis
execution and temporary exceptions follow in later phases.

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

### Tools

* Ping (`/bin/ping -c 4 -W 2`), traceroute (`/usr/bin/traceroute -n -w 1 -m 16`)
  and DNS queries (types `A`, `AAAA`, `CNAME`, `MX`, `TXT`, `NS` against the
  device resolver) with strict host/argument validation, 10 s timeout and
  64 KB output cap.
* System status summary: uptime, load, memory, disk and interfaces/routes.

### WireGuard (developer experiment, Phase 2a)

Phase 2a provides the **server Lite and Full** backend (IPv4 runtime, `wg0`
`10.13.13.1/24`, UDP/51820): developer-gated `AUS` / `LITE` / `FULL` modes.
`LITE` remains the Phase 1 IPv4-only full-tunnel experiment (`AllowedIPs =
0.0.0.0/0`, no routing API). `FULL` enables the per-peer routing policy
(`FULL_TUNNEL` / `LAN_ONLY` / `CUSTOM`, mixed IPv4/IPv6 custom CIDRs
validated/canonicalized) through `PUT /peers/{id}/routing` and renders IPv4
`AllowedIPs` from that policy. **Phase 2a is still IPv4-only on the wire:**
the IPv6 tunnel (ULA, `allowedIp6`, `::/0` in rendered configs), NAT66,
`ip6tables` WG rules, DNS push and per-device DNS mapping are Phase 2b and
stay inert (`capabilities.ipv6Tunnel=false`, `dnsPush=false`); FULL emits an
explicit `ipv6_tunnel_deferred` warning that must be confirmed. The Vue
routing editor/Full mode UI is a separate frontend follow-up; the API
contract below is final for that follow-up. Everything is gated by active
Developer Mode (403 `adminconsole.developer.error.inactive`).

* **Mode and persistence:** experiment mode (`AUS` default, `LITE`, `FULL`)
  is stored atomically in `/opt/eblocker-icap/developer/wireguard-experiment.json`
  (`0600`, directory `0700`, removed by factory reset/teardown). Peers and
  endpoint live in the DataSource; peer private/preshared keys use
  `@JsonEncrypt`. `WireGuardPeer.tunnelMode` defaults to `FULL_TUNNEL` and
  `customAllowedIps` to `[]` for Phase 1 peers (migration default); invalid
  legacy stored routing reads as `FULL_TUNNEL`. Server keys/config live
  root-only in `/etc/wireguard/`.
* **State machine and transitions:** `AUS ⇄ LITE ⇄ FULL` (`FULL` uses the
  same IPv4 `wg0` runtime as `LITE`). `AUS → LITE/FULL` and `LITE → FULL`
  run preflight, require `confirmWarnings=true` when warnings exist
  (including the FULL deferred-IPv6 warning), and reject active OpenVPN
  Mobile with `409 openvpn_server_active`; active VPN Connect only warns.
  `FULL → LITE` is a running-mode switch: no preflight, no `wg0` restart,
  firewall refreshed; stored per-peer routing/CIDRs stay persisted but are
  inactive (LITE renders `AllowedIPs = 0.0.0.0/0`; routing API 404). Failed
  running-mode switches restore the previous mode/file and return 500
  `adminconsole.developer.error.wireguardModeSwitchFailed`. AUS stops `wg0`,
  keeps peers/endpoint/keys/routing, refreshes IPv4+IPv6 firewall; failures
  return safe keys `wireguardEnableFailed` / `...DisableFailed` and roll
  back. FULL is restored at boot like LITE and wiped on Developer Mode
  deactivation, factory reset, backup restore (until #94) and reset.
* **Gating and teardown:** every route below requires admin-console auth and
  active Developer Mode (`403 adminconsole.developer.error.inactive`
  otherwise). Developer Mode active state is re-checked inside the service
  lock before any transition/reset. In mode `AUS`, endpoint (GET/PUT), peers
  (GET/POST/DELETE), LAN access, client-config and qrcode return
  `409 adminconsole.developer.error.wireguardModeInactive` and never call
  the helper, generate keys/files or mutate persisted state; `status`,
  `preflight`, `mode`, `reset` remain available, and routing is `404` unless
  mode is `FULL`. Boot without an active token, Developer Mode deactivation,
  factory reset and backup restore (until #94) stop `wg0` and wipe mode
  file, peers, endpoint and `/etc/wireguard/wg0.{conf,key,pub,ip6}`; backup
  restore does this after password verification and before providers run.
  Firewall apply results propagate from `FirewallConfigurationBase` /
  `NetworkServicesUnix` through `NetworkStateMachine.updateFirewall()`; a
  failed apply aborts/rolls back a transition (AUS rolls back only to a
  previously running state).
* **API under `/api/adminconsole/developer/wireguard`:**
  * `GET /status` → `mode`, `enabled`, `runtime` (`iface`, `service`, `wg`,
    `peers`, `error`, `moduleAvailable`, `toolsAvailable`, secret-free
    `peerTelemetry`), `serverPublicKey`, `peerCount`, `lastError`, `mtu`
    (`1420` in Phase 2a), `dnsPushed` (`false` in Phase 2a), `dnsServers`
    (`[]` in Phase 2a), `ipv6` (`available`, `featureEnabled`,
    `globalAddressPresent`, `forwardingEnabled`, `natAvailable`, `prefix:
    null`, `dnsPushed:false`, `routingApi: mode==FULL`, `leakWarning`) and
    `capabilities` (`routingApi: mode==FULL`, `ipv6Tunnel:false`,
    `dnsPush:false`, `phase:2`).
  * `GET /preflight?targetMode=AUS|LITE|FULL` → `WireGuardPreflightReport`
    (`targetMode`, `currentMode`, `passed`, `blocked`, `warnings`,
    `requiresConfirmation`, `checks[]` with `id`, `status`
    `PASS|WARN|FAIL`, `messageKey`, `value`). For FULL the report adds
    `ipv6_tunnel_deferred` (`WARN`, value `ipv4RoutingOnly`) and keeps the
    IPv6 facts/leak warning; IPv6 prerequisites become hard gates only in
    Phase 2b with the IPv6 tunnel.
  * `PUT /mode` `{mode:"AUS"|"LITE"|"FULL", confirmWarnings?:boolean}` →
    status view on success; `409` body is the preflight report with `error`
    (`openvpn_server_active`, `warnings_require_confirmation`,
    `preflight_failed`, `endpoint_invalid`).
  * `GET/PUT /endpoint` (`{type,host}`: `FIXED_IP`, `DYN_DNS`,
    `EBLOCKER_DYN_DNS`; IPv4 literal or bare DNS name; port fixed 51820;
    IPv6 endpoint transport is Phase 2b; endpoint save failure returns 500
    `adminconsole.developer.error.wireguardEndpointSaveFailed`). Requires
    `LITE`/`FULL`, otherwise `409 wireguardModeInactive`.
  * `GET /peers`, `POST /peers` `{name}` (201), `DELETE /peers/{id}`,
    `PUT /peers/{id}/lan-access` (boolean body) → secret-free peer views
    (`id`, `name`, `publicKey`, `allowedIp`, `deviceId`, `allowLanAccess`,
    `tunnelMode`, `customAllowedIps` canonical stored policy,
    `resolvedAllowedIps` active client AllowedIPs); all require `LITE`/`FULL`,
    otherwise `409 wireguardModeInactive` with no key/file generation.
  * `PUT /peers/{id}/routing` `{tunnelMode:"FULL_TUNNEL"|"LAN_ONLY"|"CUSTOM",
    customAllowedIps?:[...]}` → updated peer view; **available only in
    FULL** (`404 adminconsole.developer.error.wireguardRoutingUnavailable` in
    LITE/AUS). `customAllowedIps` must be empty for non-CUSTOM, non-empty for
    CUSTOM, mixed canonical IPv4/IPv6 CIDRs (including `::/0`), ≤64 entries,
    ≤4096 input characters, deduplicated in stable order; in Phase 2a at
    least one IPv4 CIDR is required because IPv6 routes are inert until
    Phase 2b. Invalid tunnel mode → 400 `wireguardInvalidTunnelMode`;
    invalid routes → 400 `wireguardInvalidCustomRoutes`; unknown peer → 404
    `wireguardPeerNotFound`; persistence failure → 409
    `wireguardPeerUpdateFailed`. Routing only persists client policy: it
    does **not** restart `wg0`, sync server peers or refresh the firewall.
    `LAN_ONLY` is the static set `192.168.0.0/16`, `172.16.0.0/12`,
    `10.0.0.0/8`, `169.254.0.0/16` (IPv6 `fc00::/7`, `fe80::/10` seam for
    2b); `FULL_TUNNEL` renders `0.0.0.0/0` (`::/0` activates in 2b);
    `CUSTOM` renders canonical IPv4 entries. `resolvedAllowedIps` in the
    peer view shows the active client list; `allowLanAccess` is orthogonal
    server firewall policy (UI warning when `LAN_ONLY` with LAN access off).
  * `GET /peers/{id}/client-config` and `/qrcode` (PNG) contain the peer
    private key; both require `LITE`/`FULL` (409 `wireguardModeInactive` in
    `AUS`) and set `Cache-Control: no-store` (and `Pragma: no-cache`). In
    Phase 2a they contain no `DNS =`, no IPv6 address/AllowedIPs and no MTU
    line (effective MTU 1420); LITE always renders `0.0.0.0/0`.
  * `POST /reset` wipes mode/peers/endpoint/keys/conf and refreshes firewall.
  * New error keys: `wireguardInvalidTunnelMode`,
    `wireguardInvalidCustomRoutes`, `wireguardModeSwitchFailed`;
    check label `IPV6_TUNNEL_DEFERRED` (DE/EN parity).
* **Preflight checks / IPv6 facts:** `developer_mode`, `mode_supported`,
  `openvpn_server`, `wireguard_helper`, `wireguard_module`,
  `wireguard_tools`, `ipv4_default_route`, `wireguard_config_dir`,
  `stale_wireguard_interface`, `endpoint`, `dns`, `vpn_connect`,
  `ipv6_feature`, `ipv6_global_address`, `ipv6_forwarding`, `ipv6_nat`,
  `ipv6_lite_leak`, plus `ipv6_tunnel_deferred` for target FULL. IPv6 checks
  are read-only facts/warnings in Phase 2a (no hard IPv6 gate; no leaky
  IPv6 claim); on IPv6-active networks `ipv6_lite_leak` is `WARN`.
* **Helper/packaging/firewall:** root helper
  `/opt/eblocker-icap/scripts/wireguard-server-control` (`init|start|stop|
  restart|apply-peers|export-private-key|import-private-key|
  clear-private-key|public-key|status-json`) runs via `script_wrapper`; it
  validates owner-`icapd` regular transfer files (link count 1, size cap,
  line whitelist for peers), writes `/etc/wireguard/wg0.*` 0700/0600, never
  logs keys and fails `start` if `wg0`/`wg-quick@wg0.service` does not come
  up. `wireguard-tools` is a package dependency; `icapserver.service` adds
  `/etc/wireguard` to `ReadWritePaths` and postinst creates it `0700`.
  IPv4 firewall (unchanged from Phase 1, routing is client-side only) adds
  UDP/51820 INPUT allow, NAT44 for `10.13.13.0/24` independent of global
  masquerade, per-peer RFC1918/link-local allow rules only for valid
  canonical `10.13.13.2-254/32` peers with `allowLanAccess`, and reject
  otherwise; `wg0`/UDP 51820 have **no** IPv6 rules/NAT66 in Phase 2a.
* **Developer tab UI (Phase 2a):** the Vue Developer tab
  (`DeveloperWireGuardTab.vue`) supports `AUS`/`LITE`/`FULL` with the
  existing preflight/confirmation flow (FULL always warns via
  `ipv6_tunnel_deferred` and requires `confirmWarnings`), shows FULL
  distinctly with Phase 2a facts (API phase 2, MTU 1420, DNS not pushed,
  IPv6 tunnel/DNS push deferred to Phase 2b, `capabilities.routingApi`) and
  a FULL-only per-peer routing editor (`FULL_TUNNEL`/`LAN_ONLY`/`CUSTOM`,
  multiline IPv4/IPv6 CIDR textarea with local UX validation mirroring the
  backend limits, effective `resolvedAllowedIps`, LAN_ONLY warning when
  `allowLanAccess` is off, no-`wg0`-restart hint, backend error/retry
  handling without optimistic state). The routing editor is hidden when
  the mode is not FULL or `capabilities.routingApi` is false; routing
  changes never claim to restart `wg0`. Routing saves in flight lock the
  mode controls and ignore late results/errors if the mode changes before
  they resolve. The FULL→LITE no-preflight fast path and the "keeps wg0
  running" dialog copy apply only when `status.enabled` is true; a persisted
  FULL mode that is not running (e.g. `boot_start_failed`) shows a
  "Full mode is selected, but not running" note instead of "Full mode
  active" and takes the normal LITE preflight/confirmation flow with
  `confirmWarnings=true`. The preflight target note follows the displayed
  report's `targetMode` until the next preflight run. AUS gating is
  unchanged (no endpoint/peer/routing calls in AUS), and
  `wireguardModeSwitchFailed` / invalid mode errors reconcile status
  instead of showing a false state. DE/EN strings have parity; no Phase
  2b/3 controls (no DNS push toggle, MTU 1280 setting or provider
  sub-tab).
* **Phase 2a exclusions / seams:** IPv6 tunnel (ULA, `allowedIp6`,
  dual-stack client config, MTU 1280), NAT66/ip6tables WG rules, DNS push,
  per-device DNS mapping (Phase 2b); outgoing provider (Phase 3); #94
  backup provider (save seam only); Device/User authorization schema
  (Phase 4); dashboard card. Live handshake/tunnel verification is a
  separate VM106 QA step.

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
