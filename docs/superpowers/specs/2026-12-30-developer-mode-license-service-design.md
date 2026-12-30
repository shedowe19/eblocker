# Design: Developer Mode and License Service for eBlockerOS (Shedowe Edition)

Date: 2026-12-30
Status: Draft for approval (brainstormed with the maintainer)

## Intent and why

Regular eBlockerOS devices should support developer work without rebuilding or
modifying images. Today, root access requires changing the image: the VM image
build purges `openssh-server`, removes `/etc/ssh` and locks the root account;
there is no developer mode and no central place for a developer key.

The feature adds:

1. A small **license service** on the self-hosted APT server host (10.0.17.83,
   next to the `eblocker-apt-server` container). It holds the standard license
   for all functions (`FAMLFT`) and shows a **rotating developer key** on a
   protected admin page.
2. **Developer Mode activation** on eBlockerOS: the admin enters the current
   developer key in the eBlocker admin UI; the device checks it **online** at
   the license service; the service returns a signed, device-bound activation
   token; the device stores it and keeps Developer Mode unlocked from then on
   (also offline, across reboots and package updates, while the key continues
   to rotate).
3. **Developer Mode tools** on the device, available only while activated:
   - root access: set/change the root password, enable/disable SSH, manage
     root `authorized_keys`;
   - a browser **web console** with a live login mask (`/bin/login`, root
     password);
   - **debug logging** per supported service and **live logs**;
   - **service restart** for the eBlocker core services;
   - **certificate management** (eBlocker CA details, export, regenerate, clear
     certificate cache);
   - **system tools** (ping, traceroute, DNS query, system status).

The standard license keeps working locally and automatically as today. The
license service only holds it; it does not validate it, does not receive
heartbeats and does not track devices.

## Goals

- Activate Developer Mode online with a rotating key shown on a password-
  protected admin page of the license service.
- Keep Developer Mode active permanently after one successful activation
  (device-bound signed token stored on the device).
- Make root access, SSH, web console, debug/live logs, service restart,
  certificate management and system tools usable from the eBlocker admin UI
  (Vue 3 settings app) without rebuilding images.
- Change the default security posture as little as possible: no SSH listener
  and locked root in normal operation; SSH/root only after Developer Mode
  activation and explicit enabling.
- Keep the standard local license (`registration.cloud.enabled=false`,
  `LocalLicenseService`, `FAMLFT`, features `WOL, BAS, PRO, FAM`) unchanged.
- Run the license service on the APT server host behind the existing reverse
  proxy (ShieldPM, `10.0.17.138`), reachable at `/license/`.

## Non-goals / anti-goals

- **No statistics** about standard or developer license usage and **no device
  registry**, heartbeat, or per-device license deactivation/lock state (the
  maintainer dropped this during brainstorming).
- No raw/manual configuration editors (ICAP server, Squid, Unbound, Corefile,
  filter rules).
- No beta/development update channel; updates stay on the normal release
  channel.
- No offline activation (activation requires the license service to be
  reachable; after activation the stored token works offline).
- No change to the local standard license flow, no cloud registration opt-in.
- No mobile app (`subprojects/eblocker-apps`) or Pi-specific changes.
- No new product images as part of this work (image build scripts are only
  adjusted so future images keep `openssh-server` installed but disabled).
- No arbitrary command execution API: all privileged actions go through
  allowlisted helper scripts with strict argument validation.
- No secrets (developer keys, root passwords, tokens, signing keys) in logs,
  evidence, docs or commits.

## Constraints and existing building blocks

- **Backend:** Java 21 ICAP server (`eblocker-icapserver`, user `icapd`),
  embedded Jetty 12.1.16 API server (`org.eblocker.server.http.web.WebServer`),
  JWT auth (`SecurityProcessor`; route prefix `adminconsole.` = admin console
  context). Controllers are interfaces + `*ControllerImpl`; JSON via Jackson.
- **Privileged actions:** `icapd` is unprivileged; root actions run through the
  setuid-root `/opt/eblocker-network/bin/script_wrapper` (`subprojects/eblocker-network-tools/script_wrapper.c`,
  root:icapd 4750) which may only execute scripts in
  `/opt/eblocker-icap/scripts/`. Existing examples: `reboot`,
  `diagnostics-report`, `ping`, `clear_certificate_cache`,
  `squid_reconfigure`. The ICAP server systemd unit
  (`eblocker-icapserver/src/main/package/systemd/icapserver.service`) keeps
  `NoNewPrivileges=false` and `ReadWritePaths` including `/opt/eblocker-icap`,
  `/var/lib`, `/var/log`, `/run`; root helpers inherit a minimal capability set.
- **Config:** `eblocker-icapserver/src/main/resources/configuration.properties`;
  local override `/opt/eblocker-icap/conf/configuration.properties`
  (`localConfiguration.path`); `docs/configuration-reference.md` is generated
  with `tools/generate-config-reference.py --check`.
- **Registration/device identity:** `DeviceRegistrationProperties` stores
  `deviceId` (UUID) and `registrationId` in
  `/opt/eblocker-icap/registration/registration.properties`; local license
  provisioning via `LocalLicenseService` (`FAMLFT`, `OK_UNREGISTERED`).
- **OpenSSH:** `openssh-server` and `openssh-sftp-server` 10.7p2 backport debs
  are already built and published in the eBlocker APT repository (part of the
  4.6.10 release set), but not installed (only `openssh-client`/`openssh-common`).
  `tools/vm/build-vm-image.sh` currently purges them, disables `ssh`, removes
  `/etc/ssh`, and locks root (`passwd -l root`, `usermod -L root`). The VM image
  keeps this locked-down default; the distribution package must ship/install
  the server packages.
- **Logs:** ICAP server log4j2 writes `/var/log/eblocker/eblocker-system.log`
  and `eblocker-audit.log` (rolling 1 MB × 5, root level `warn`); Squid
  `cache_log` is `/dev/null` unless SSL record errors are enabled
  (`SquidConfigController.createLogOptions()`), otherwise
  `/var/log/squid/cache.log`; systemd services `icapserver`, `squid`,
  `eblocker-coredns`, `unbound`, `certvalidator`, `eblocker-tls-forwarder`,
  `eblocker-quic-proxy` log to the journal (`journalctl`, used by
  `diagnostics-report`). `eblocker-tls-forwarder` already has `-verbose`;
  `eblocker-quic-proxy` accepts flags in `main.go`.
- **Certificates:** `SSLController`/`SSLService` already provide eBlocker CA
  download (PEM/Firefox), `getRootCaCertificate`, `createNewRootCA(CaOptions)`,
  renewal certificates and SSL status; `clear_certificate_cache` script exists.
  `SslCertificatePage.vue` already uses these endpoints.
- **Operator tooling on the device:** Debian base includes `/usr/bin/script`
  (bsdutils), `/usr/bin/login` (login), `traceroute`, `/bin/ping`, `ssh`
  client. `eblocker-icapserver/src/main/package/scripts/ping` wraps `/bin/ping`.
- **APT server deployment:** host `10.0.17.83` runs Docker container
  `eblocker-apt-server` (nginx:alpine, `0.0.0.0:18090->80`, repo read-only
  from `/var/lib/eblocker-apt/repo`). Reverse proxy: ShieldPM LXC 104 on
  Proxmox `node01` (`10.0.17.138`) with local CA `CN=eBlocker APT LAN CA
  10.0.17.138`, server cert SAN `IP:10.0.17.138, DNS:apt-eblocker.clawsucht.eu`,
  proxying `/eblocker/` to `http://10.0.17.83:18090` (scripts in
  `workflows/proxmox/`). VM106 uses APT source `https://10.0.17.138/eblocker`;
  the LAN CA is installed in the system CA store
  (`/usr/local/share/ca-certificates/eblocker-apt-lan-ca.crt` +
  `update-ca-certificates`). The public hostname proxy for
  `apt-eblocker.clawsucht.eu` exists in ShieldPM as well.
- **Frontend:** Vue 3 `eblocker-ui` settings app (`src-vue/settings`); states,
  navigation and license requirements in `states.ts` (`StateDef`, `navbarOrder`,
  `requiredLicense` `WOL/BAS/PRO/FAM`, `hide`); pages in
  `components/pages/*.vue`; API services in `services/`; i18n EN/DE parity;
  Vitest in `__tests__`; Playwright E2E exists.
- **Tooling:** Go 1.27.5 modules (`golang.org/x/crypto` v0.62.0 with
  `bcrypt`/`ssh` and `gorilla/websocket` are in the module cache); Docker on
  the APT host; repo PRs to `shedowe19/eblocker` via `main`, no force-push.
- **Code rules:** no eBlocker copyright/license headers in new files; JUnit 5
  and Vue 3 tests; do not remove or weaken existing tests; no packet captures;
  no secrets in evidence.

## Approaches considered

### License service placement

- **Chosen: standalone small Go service container** (`eblocker-license-server`)
  next to `eblocker-apt-server` on the APT host, host port `18091`, exposed via
  ShieldPM under `/license/`. Own persistent state directory, own signing and
  rotation secrets, own password-protected admin page. Clear separation from
  the read-only APT repository; easy to test and back up.
- Rejected: extending the existing `eblocker-apt-server` nginx container with
  CGI/extra processes. The container mounts the repo read-only and serves only
  static files; auth, state, crypto and admin UI would be awkward and mix
  concerns.

### Activation and persistence

- **Chosen: online activation once, then offline-valid signed token.** The
  device sends the entered key plus its `deviceId` to the license service; the
  service validates the rotating key and returns an Ed25519-signed,
  device-bound token; the device verifies it with an embedded public key and
  stores it persistently. After that no further server contact is needed.
  This matches "activation only online, unlocked once entered" and avoids any
  server-side device registry (which the maintainer rejected together with
  statistics/deactivation).
- Rejected: continuous online validation or server-side device state
  (requires heartbeat, registry and server availability; explicitly dropped).

### Web console transport

- **Chosen: xterm.js in the settings app + Jetty WebSocket endpoint in the
  ICAP server + privileged PTY helper `developer-console`** that runs
  `/bin/login` (root password) via script_wrapper. Single origin/port (no
  extra TLS listener), uses existing admin JWT auth plus a short-lived
  one-time WebSocket ticket; works independently of the SSH toggle.
- Rejected: separate Go webterm daemon with its own TLS port (extra service,
  certificate handling and auth bridging); Java SSH client library to local
  sshd (new Maven dependency, requires sshd running for the console, and still
  needs a PTY/WebSocket path).

## Architecture

### 1. License service (`tools/license-server/`, Go)

- Standalone Go module `org.eblocker/eblocker-license-server`; Dockerfile
  (multi-stage, static binary, non-root user); `setup-server.sh` analogous to
  `tools/apt-server/setup-server.sh`; state dir `/var/lib/eblocker-license/`
  (mounted into the container, `0700`), container name `eblocker-license-server`,
  host port `18091` bound to `10.0.17.83:18091`, restart policy
  `unless-stopped`, healthcheck `GET /license/healthz`.
- **State/config** (`/var/lib/eblocker-license/config.json`, `0600`):
  `adminPasswordHash` (bcrypt), `rotationSecret` (base64, 32 random bytes),
  `standardLicense` record (`FAMLFT`, name, features `WOL,BAS,PRO,FAM`),
  `rotationSeconds` (default 60). Signing key: Ed25519 seed in
  `/var/lib/eblocker-license/keys/developer-signing.key` (`0600`, never leaves
  the host/backup; private key never committed). Setup script accepts the
  admin password via stdin/env (`--admin-password-stdin`) or generates a random
  one and prints it exactly once; nothing is logged.
- **Signing key lifecycle:** the production keypair is generated once on the
  APT host with `setup-server.sh --init` (only if no key exists; an existing
  key is never overwritten). Its public key is copied into the repository as
  `eblocker-icapserver/src/main/resources/developer/developer-signing-public.pem`
  and ships with the eBlockerOS release before/with the service; the private
  key stays only under `/var/lib/eblocker-license/keys/`. `setup-server.sh`
  without `--init` refuses to start if the key is missing (no silent
  regeneration that would invalidate verification of new tokens). Unit tests
  use a dedicated test keypair embedded in test resources; VM106 live
  verification uses the production APT host key whose public key is committed
  in the tested build. Future signing-key rotation adds a new `kid` plus
  public key in a later release; old public keys stay accepted for existing
  tokens.
- **Routes** (all under configurable base path `/license`):
  - `POST /license/api/v1/developer/activate` with JSON
    `{key, deviceId, deviceName, appVersion}`. Validates `key` against the
    current and previous 60 s time step (HMAC-SHA256(rotationSecret, step),
    truncated to 8 characters from the unambiguous alphabet
    `ABCDEFGHJKLMNPQRSTUVWXYZ23456789`; comparison in constant time). On
    success returns `200 {"token":"eb1.<base64url(payload)>.<base64url(sig)>"}`;
    errors: `400 {"error":"invalid_key"}`, `429 {"error":"rate_limited"}`
    (in-memory rate limit per client IP, e.g. 10 failures per 5 minutes),
    `503` on internal errors. The key and token are never logged.
  - Token payload JSON: `{v:1, kid:"1", deviceId:<uuid>, iat:<unix>, jti:<random>}`;
    signature = Ed25519 over `"eb1." + base64url(payload)`. No expiry:
    activated stays activated until the device deactivates or factory-resets.
  - `GET /license/healthz` → `200 {"status":"ok"}`.
  - **Admin page** `/license/admin` (server-rendered HTML + small JS, no
    external assets): login form (`admin` + password, bcrypt verify, session
    cookie `HttpOnly; Secure; SameSite=Strict`, random 32-byte session id,
    in-memory with idle expiry; login rate limit), then shows the current
    rotating developer key large with countdown to next rotation and the
    previous key small, the stored standard license (product/features) and a
    logout button. A JSON endpoint behind the session returns the current key
    and `validUntil` so the page can roll over without reload. No device list,
    no statistics, no deactivation controls.
- **Reverse proxy (ShieldPM LXC 104):** add `location /license/` (and health)
  proxying to `http://10.0.17.83:18091` (no path rewrite) to the `10.0.17.138`
  vhost and the `apt-eblocker.clawsucht.eu` hostname vhost. Add/update a
  script in `workflows/proxmox/` and document it in `docs/APT_SERVER.md` (or a
  new `docs/DEVELOPER_MODE.md`). The license container is not exposed directly
  to the internet; only ShieldPM serves HTTPS with the existing CA-signed cert.
  Host firewall allows TCP `18091` only from ShieldPM (`10.0.17.138`);
  `setup-server.sh` applies/prints the nftables/iptables rule. The service gets
  `--trusted-proxies=10.0.17.138`; `X-Real-IP`/`X-Forwarded-For` are only
  honored when the socket peer is a trusted proxy, otherwise the socket
  address is used for rate limiting. Direct LAN HTTP access to `18091` is not
  intended (only the proxy and local healthcheck reach it).
- **Deployment/backup:** `setup-server.sh` builds/starts the container,
  creates state/keys if missing, prints the admin password once; admin page
  reachable at `https://10.0.17.138/license/admin` (LAN) and
  `https://apt-eblocker.clawsucht.eu/license/admin`. Document backing up
  `/var/lib/eblocker-license/` (config + signing key) and that losing the
  signing key invalidates offline verification only for new tokens; existing
  device tokens remain valid (verified with the embedded public key).

### 2. eBlockerOS backend (`eblocker-icapserver`)

- **Config keys** (`configuration.properties`, regenerated
  `configuration-reference.md`):
  - `developer.license.server.url = https://apt-eblocker.clawsucht.eu/license`
    (base URL, no trailing slash; VM106/local override to
    `https://10.0.17.138/license` via local configuration).
  - No other mandatory config; timeouts/limits fixed in code
    (connect/read timeout 5 s/10 s).
- **`DeveloperModeService`** (new service, JUnit 5 tested):
  - Loads/verifies a stored activation token from
    `/opt/eblocker-icap/developer/activation.json` (`0600`, directory `0700`,
    created by the service; survives package updates; removed by factory
    reset and by the "deactivate" action). Verification: parse `eb1` format,
    check `kid` against embedded public key(s), verify Ed25519 signature,
    require `deviceId` equal to `DeviceRegistrationProperties.getDeviceId()`.
    Invalid/mismatched tokens are ignored and removed. Exposes
    `isActive()`, `getStatus()` (active, activatedAt, deviceId, no secrets).
  - `activate(String key)`: validates input format, POSTs to
    `<developer.license.server.url>/api/v1/developer/activate` with Jackson
    JSON via `java.net.http.HttpClient` using the JVM default truststore
    (system CA store, which includes the installed eBlocker APT LAN CA) and
    hostname verification; maps errors to stable error codes
    (`invalid_key`, `rate_limited`, `server_unreachable`, `server_error`,
    `invalid_token`); on success verifies and persists the token atomically.
    Never logs the key or token.
  - `deactivate()` and any inactive transition (invalid/mismatched token found
    at startup, token removed, factory reset) perform the same full teardown:
    remove the activation token, disable SSH and stop/disable `ssh.service`/
    `ssh.socket`, lock the root password, remove
    `/root/.ssh/authorized_keys`, turn off all debug switches (reset
    `debug.json`; Squid debug/cache-log setting off and Squid reconfigured,
    remove Unbound debug drop-in
    `/etc/unbound/unbound.conf.d/90-eblocker-developer-debug.conf`, remove the
    TLS-forwarder/QUIC-proxy debug overrides/drop-ins), and terminate open web
    console PTYs. Boot-time debug re-application only runs when a valid token
    exists; endpoints return `403` and no privileged state stays active when
    inactive.
  - No background heartbeats or network calls after activation.
  - Embedded public key resource:
    `eblocker-icapserver/src/main/resources/developer/developer-signing-public.pem`
    (Ed25519 SPKI/PEM; `kid` mapping in code; a list supports future key
    rotation in a later release).
- **Privileged helper scripts** (new, root-owned `0755` in
  `eblocker-icapserver/src/main/package/scripts/`, invoked via
  `ScriptRunner`/`script_wrapper`; each validates arguments strictly, no
  user-controlled shell expansion, no secrets in argv/logs, no copyright
  header):
  - `developer_root_password` — reads the new password from stdin, validates
    length (≥ 8), sets the root password via `chpasswd` (unlocks the root
    account), prints nothing sensitive.
  - `developer_root_lock` — locks the root password (used by deactivate /
    factory reset).
  - `developer_ssh` `status|enable|disable` — writes/removes
    `/etc/ssh/sshd_config.d/10-eblocker-developer.conf`
    (`PermitRootLogin yes`, `PasswordAuthentication yes`,
    `PubkeyAuthentication yes`), generates host keys if missing
    (`ssh-keygen -A`), and `systemctl enable --now ssh.service` /
    `systemctl disable --now ssh.service ssh.socket`. `status` returns active
    state and listener state.
  - `developer_ssh_keys` `list|set` — `set` reads OpenSSH public key lines from
    stdin, validates each with `ssh-keygen -l -f` (allowlist key types), writes
    `/root/.ssh/authorized_keys` atomically (`0600`, dir `0700`).
  - `developer_logs <source> <lines>` — allowlisted sources (`system`, `squid`,
    `coredns`, `unbound`, `icapserver`, `tls-forwarder`, `quic-proxy`,
    `certvalidator`, `journal`), fixed `tail`/`journalctl -u <unit> -n <lines>
    --no-pager -o short-iso` commands; `lines` clamped to 50–500; output
    capped. Used for live logs (UI polls every 2 s while the view is open).
  - `developer_services` `status` and `developer_service_restart <unit>` —
    fixed allowlist of units (`icapserver`, `squid`, `eblocker-coredns`,
    `unbound`, `certvalidator`, `eblocker-tls-forwarder`,
    `eblocker-quic-proxy`); status uses `systemctl show` properties
    (ActiveState/SubState/NRestarts); restart uses `systemctl restart <unit>`.
    Restarting `icapserver` is allowed; the API response may be cut off and
    the UI then polls status (documented behavior).
  - `developer_debug <service> <on|off>` — manages debug switches for Squid
    (persisted flag consumed by `SquidConfigController.createLogOptions()` to
    emit `cache_log /var/log/squid/cache.log` and `debug_options` at debug
    level, then `squid_reconfigure`), Unbound (drop-in
    `/etc/unbound/unbound.conf.d/90-eblocker-developer-debug.conf` with
    `verbosity: 2` + service reload), TLS forwarder (persisted flag adds
    `-verbose` to its systemd invocation/restart), QUIC proxy (persisted debug
    flag/log level + restart; small Go change to add verbose logging); ICAP
    server debug is applied in Java via log4j2 dynamic level (no helper).
    State persisted under `/opt/eblocker-icap/developer/debug.json` and
    re-applied on boot/activation.
  - `developer_console` — allocates a fixed 100×30 PTY with `/usr/bin/script`
    (`stty rows 30 cols 100`) and runs `/usr/bin/login` as root; streams the
    login mask/shell over stdin/stdout.
  - `developer_diag <ping|traceroute|dns> ...` — strict argument validation
    (hostname/IP/label regex, fixed counts/timeouts; DNS query types A/AAAA/
    CNAME/MX/TXT/NS against the device resolver), no shell, 10 s timeout,
    64 KB output cap. Alternatively `ping` reuses the existing `ping` script;
    `traceroute` uses `/usr/bin/traceroute -n -w 1 -m 16`.
- **Admin console REST API** (new controller interface + impl; all routes
  prefixed `adminconsole.developer.*` so existing JWT auth/admin session
  applies; every route except `status`/`activate` returns `403` unless
  `DeveloperModeService.isActive()`):
  - `GET  /api/adminconsole/developer/status` → `{active, activatedAt,
    deviceId, sshEnabled, sshRunning, rootPasswordSet, sshKeyCount,
    serverUrl}` (no secrets). Available always.
  - `POST /api/adminconsole/developer/activate` `{key}` → status; available
    always; error codes mapped to i18n messages.
  - `POST /api/adminconsole/developer/deactivate` → status (clears token,
    disables SSH, locks root, removes authorized keys; admin confirmation in
    UI).
  - `POST /api/adminconsole/developer/root-password` `{password}` → 204;
    password passed to helper via stdin; min length 8; never logged.
  - `GET/PUT /api/adminconsole/developer/ssh` → `{enabled}`; enabling requires
    a root password set or at least one authorized key (409 otherwise).
  - `GET/PUT /api/adminconsole/developer/ssh-keys` → list/set of keys
    (type, comment, SHA256 fingerprint, key line).
  - `GET /api/adminconsole/developer/logs?source=&lines=` → text.
  - `GET/PUT /api/adminconsole/developer/debug-logging` → per-service flags.
  - `GET /api/adminconsole/developer/services` → list; `POST
    /api/adminconsole/developer/services/{unit}/restart`.
  - `GET /api/adminconsole/developer/certificates` → eBlocker CA subject,
    SHA-256 fingerprint, serial, validity, download links (reuse existing SSL
    endpoints); `POST .../certificates/ca` (regenerate via
    `SSLService.generateCa` with default `CaOptions`, confirmation in UI);
    `POST .../certificates/cache/clear` (calls existing script).
  - `POST /api/adminconsole/developer/tools/ping|traceroute|dns` → plain-text
    result; `GET /api/adminconsole/developer/system` → uptime, load, memory,
    disk, interfaces/routes summary (via allowlisted read-only helper or
    Java/OS calls).
  - Web console: `POST /api/adminconsole/developer/console/ticket` → one-time
    ticket (30 s TTL, bound to admin session/app context); `WS
    /api/adminconsole/developer/console?ticket=...` upgraded by Jetty
    WebSocket; streams PTY bytes as binary frames (fixed 100×30 PTY for v1, no
    resize protocol); closes and kills the PTY on disconnect/idle timeout
    (15 min); only when Developer Mode is active.
- **Packaging:**
  - Add `openssh-server` to the package dependencies (`eblocker-baseconfig`
    control `Depends`, or `eblocker-icapserver` jdeb control) so normal APT
    updates install it from the existing eBlocker repo (10.7p2). Keep
    `ssh.service`/`ssh.socket` disabled after install, root locked, no host
    keys baked into images (remove `/etc/ssh/ssh_host_*` in
    `tools/vm/build-vm-image.sh`; do not purge `openssh-server` there; keep
    `ssh` disabled). Update CI/release/verification assertions from "no sshd
    installed/port 22" to "openssh-server installed, service disabled/masked,
    no listener on 22, root locked" (strengthened, not weakened).
  - Update `factory_reset` script to remove
    `/opt/eblocker-icap/developer/`, lock root, disable/stop SSH, remove
    `/root/.ssh/authorized_keys` and remove all debug artifacts (Unbound
    drop-in, TLS-forwarder/QUIC-proxy debug overrides, Squid debug setting)
    in addition to existing cleanup.
  - Update `docs/configuration-reference.md`, `docs/APT_SERVER.md`, add
    `docs/DEVELOPER_MODE.md` (license service setup, admin page, activation,
    tools, security notes, backup, limits), README/CHANGELOG pointers.

### 3. Frontend (Vue 3 settings app, `eblocker-ui/src-vue/settings`)

- **License page** (`LicensePage.vue`): new "Developer Mode" card in the
  local-license area. When inactive: explanation (online activation, key
  rotates, stays unlocked afterwards), key input (uppercase, trimmed) and
  "Activate" button with busy/error states (`invalid_key`, `rate_limited`,
  `server_unreachable`). When active: "Developer Mode active since …" and a
  link/button to the Developer page; "Deactivate" action with confirmation
  dialog.
- **Developer page**: new state `developer` in `states.ts` (parent `MAIN`,
  `url: 'developer'`, navbar entry shown only when `developerModeActive`,
  translation key `ADMINCONSOLE.DEVELOPER.LABEL`, component `developer`),
  page with tabs (or sections):
  1. **Access**: set/change root password (password + confirmation, never
     echoed/logged); SSH toggle + status; SSH keys table + add/remove; button
     "Open web console".
  2. **Logs & Debug**: source selector + lines + live-refresh toggle/polling
     (2 s) with monospace log pane, copy/download; debug logging switches per
     supported service with warning that debug logs may contain URLs and
     hostnames.
  3. **Services**: table of core services (state, sub-state, restarts) with
     restart buttons and confirmation; handles icapserver restart
     disconnect/reconnect.
  4. **Certificates**: eBlocker CA details/fingerprint/validity, download
     buttons (reuse SSL endpoints), regenerate CA with confirmation warning
     that clients must re-trust, clear certificate cache.
  5. **Tools**: ping, traceroute, DNS lookup form + output; system status
     summary.
- **Web console view**: full-height terminal (xterm.js bundled locally, no
  CDN) using the ticket + WebSocket endpoint; login mask is `/bin/login`; shows
  connection state, reconnect and close buttons; warns that the session ends
  on leaving the page.
- **State/API**: new service module in `settings/services/` wrapping the
  developer endpoints; store/state for `developerModeActive` derived from
  `GET /api/adminconsole/developer/status` during app bootstrap; localized
  strings in DE/EN (`lang-settings-*.json`, parity tests); styling uses
  existing settings styles and dark mode; no changes to other SPAs unless a
  shared i18n/navigation type requires it.
- If the user meant that the feature should also appear in the other eBlocker
  UI apps (dashboard/controlbar), a minimal "Developer Mode active" indicator
  can be added there later; the core UI lives in the settings app.

## Security and privacy

- Default state unchanged: `openssh-server` installed but disabled, no listener
  on port 22, root locked, no developer API effects without an active token.
- Activation requires an authenticated admin console session and online
  reachability; the license service key rotates every 60 s (current + previous
  accepted → effectively valid ≤ 120 s), failed attempts are rate-limited per
  IP; no key/token/password ever written to logs (Java, Go, scripts, admin
  page, evidence).
- Token is Ed25519-signed, device-bound (`deviceId`), stored `0600` on the
  device; verification is offline; deactivation/factory reset removes it,
  disables SSH, locks root and clears authorized keys.
- All privileged actions are fixed allowlisted scripts with strict input
  validation (regex/clamps, stdin for secrets, no shell interpolation).
- Developer endpoints only in admin console JWT context and only while active;
  web console uses a short-lived one-time ticket, idle timeout, one PTY per
  connection; login handled by `/bin/login`/PAM.
- License service admin page: no default password, bcrypt hash, HttpOnly/
  Secure/SameSite=Strict session cookie, login rate limit, no external assets,
  no directory listing; container not exposed directly; state/signing key files
  `0600`/directory `0700`.
- Debug logging warnings in UI; live logs only from allowlisted sources with
  line caps; no packet capture features.
- Standard license behavior untouched and independent of the license service
  (offline local FAMLFT remains).

## Verification

- **Unit tests:** Go tests for license service (key derivation/rotation window
  current+previous, expiry/boundary, rate limiting, token sign/verify,
  device binding, admin auth/session, health, state persistence, setup script
  non-secret output); JUnit 5 tests for `DeveloperModeService`
  (activation HTTP client with local test server, token verification,
  deviceId mismatch, persistence, deactivate, error mapping), controller
  gating (403 before activation), script argument validation, Squid debug
  option generation; Vitest tests for settings pages/services/i18n parity
  (EN/DE), existing UI tests updated only where necessary.
- **Static/CI checks:** full Java Maven suite, Go tests for license server and
  existing Go components, UI typecheck/Vitest/build for all SPAs, shellcheck/
  bash checks for new scripts, YAML/link/secret checks, configuration
  reference `--check`, no copyright headers in new files.
- **Live verification on VM106** (dev build via local APT): package update
  installs `openssh-server` (10.7p2) with service disabled/no listener/root
  locked; start license service container on APT host, verify admin page login
  and rotating key; activate Developer Mode with current key; verify token
  persists across reboot and package reinstall; verify old key is rejected
  after rotation (outside grace), new key works; verify offline activation
  failure message; set root password, add SSH key, enable SSH, log in via SSH
  as root from LAN (password and key), disable SSH closes port; web console
  login mask and root shell work, closes on page leave; debug toggles for
  supported services take effect and persist; live logs show current entries;
  service restart works (including icapserver reconnect); certificate details/
  download/regenerate/cache clear work; ping/traceroute/DNS/system tools work;
  deactivate removes token, disables SSH, locks root, clears keys; factory
  reset clears developer state; standard local license/offline behavior and
  all 4.6.x regressions (UI, DNS, QUIC, Squid gate, backup) stay green; secret
  scan of logs/evidence clean; no new images built (unless separately
  requested).
- **Deployment check:** build/start license container via setup script on APT
  host, verify ShieldPM `/license/` proxy for both vhosts with valid TLS,
  admin page only reachable via HTTPS, state survives container restart,
  health check green.

## Decisions made during builder check (calls by the author)

1. **Signing key:** production keypair generated once on the APT host
   (`setup-server.sh --init`), public key committed in eBlockerOS, setup script
   refuses to silently regenerate a missing key; tests use a test keypair;
   live verification uses the production key.
2. **Teardown:** deactivation, invalid/mismatched token at startup and factory
   reset remove all privileged/debug artifacts (token, SSH, root lock,
   authorized keys, Squid/Unbound/TLS-forwarder/QUIC-proxy debug settings,
   console PTYs); boot-time debug re-application only with a valid token.
3. **Network exposure:** container port `10.0.17.83:18091` restricted by host
   firewall to ShieldPM `10.0.17.138`; service trusts forwarding headers only
   from `--trusted-proxies=10.0.17.138`, otherwise uses the socket address for
   rate limiting.

## Open points left to the builder

- Exact class/file/package names, DTO field names and route registration
  details; incremental implementation order (suggested: license service →
  developer backend core + scripts → SSH/root/keys → UI access/license page →
  logs/debug/services/certs/tools → web console → packaging/docs).
- Concrete debug option values per service (Squid `debug_options` sections/
  levels, Unbound verbosity, QUIC proxy verbose implementation) and final
  allowlist of log sources/services.
- Details of the `/usr/bin/script` PTY wrapper (fixed 100×30 size, cleanup,
  quoting) and Jetty WebSocket wiring; use xterm.js version compatible with
  the existing bundle.
- Exact UI layout/copy and how the navigation entry is conditionally shown
  with the existing `states.ts` mechanism (e.g., dynamic `showInNavbar`).
- Deployment execution on ShieldPM LXC 104 / Proxmox access and the release
  vehicle/version number; updating future image build scripts and CI
  assertions for `openssh-server` installed-but-disabled.
- Whether a minimal Developer Mode indicator is wanted in the dashboard app.
