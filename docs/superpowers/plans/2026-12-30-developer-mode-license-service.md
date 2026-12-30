# Developer Mode and License Service Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a self-hosted license service with a rotating developer key and a securely activated Developer Mode on eBlockerOS (root/SSH/SSH keys, web console, debug/live logs, service restart, certificate management, system tools).

**Architecture:** A small Go service (`tools/license-server/`) runs as container `eblocker-license-server` on the APT host and is exposed via ShieldPM under `/license/`. The eBlocker ICAP server activates Developer Mode online, verifies the Ed25519 device-bound token offline with an embedded public key, stores it persistently and exposes admin-console REST/WebSocket endpoints backed by allowlisted root helper scripts (`script_wrapper`). The Vue 3 settings app adds activation to `LicensePage` and a conditional Developer page.

**Tech Stack:** Go 1.27.5 (stdlib + `golang.org/x/crypto/bcrypt`), Java 21 + Jetty 12.1.16 + Guice + Jackson + log4j2, Vue 3 + TypeScript + Vitest + xterm.js, Bash helper scripts, Debian packages, Docker, ShieldPM/nginx.

**Spec:** `docs/superpowers/specs/2026-12-30-developer-mode-license-service-design.md`

## Global Constraints

- Work only in `/var/lib/eblocker-vm/worktrees/developer-mode` (branch `feat/developer-mode`); never modify the main checkout, other worktrees, VM106, Pi, or product images during coding tasks.
- No eBlocker/copyright/license headers in new files; do not remove/weaken existing tests; JUnit 5 and Vue 3/Vitest; no packet captures.
- No secrets (developer keys, root passwords, tokens, signing keys) in logs, evidence, docs, commits; never log user-entered keys/passwords/console input.
- Max 2 subagents/agents at once; pushes only to `shedowe19/eblocker`; no force-push; tests run offline except documented builds.
- Standard local license (`registration.cloud.enabled=false`, `FAMLFT`) stays unchanged; no statistics, device registry, heartbeat, deactivation/lock state; no raw configuration editors; no beta/update channel.
- Default device state stays locked down: `openssh-server` installed but disabled, no listener on port 22, root locked. Every privileged developer action requires an active, verified token (endpoints 403 otherwise).
- New config keys: `developer.license.server.url = https://apt-eblocker.clawsucht.eu/license`, `developer.mode.state.dir = /opt/eblocker-icap/developer`. Production signing public key resource: `eblocker-icapserver/src/main/resources/developer/developer-signing-public.pem`; `kid` = `"1"`.
- Container: `eblocker-license-server`, host bind `10.0.17.83:18091:8080`, state dir `/var/lib/eblocker-license/` (0700), base path `/license`, trusted proxy `10.0.17.138`, rotation 60 s, code alphabet `ABCDEFGHJKLMNPQRSTUVWXYZ23456789`, 8 chars, current + previous step accepted.

## Review Focus

1. License server unreachable/TLS failure/wrong URL at activation: UI shows clear error, no partial token/state, key never logged.
2. Tampered/corrupt/wrong-device token at startup: Developer Mode inactive, full teardown (SSH off, root locked, keys/debug removed), endpoints return 403.
3. Key rotation boundaries: previous-step key accepted only inside grace; older keys and rate-limited/spoofed proxy headers rejected; admin login/session cannot be bypassed.
4. Secret handling: root password receives special characters/quotes/newlines via stdin (never argv/logs); invalid SSH key lines reject the whole update atomically.
5. Privileged helper misuse: service/log/tool arguments with path traversal, shell metacharacters or unknown names fail before executing anything; restarting `icapserver` disconnects cleanly; log/tool output and timeouts are capped.

---

## Phase A — License service (Go, `tools/license-server/`)

### Task 1: Rotation codes, Ed25519 tokens and persistent config

**Files:**
- Create: `tools/license-server/go.mod`
- Create: `tools/license-server/internal/license/config.go`
- Create: `tools/license-server/internal/license/key.go`
- Create: `tools/license-server/internal/license/rotation.go`
- Create: `tools/license-server/internal/license/token.go`
- Test: `tools/license-server/internal/license/rotation_test.go`, `token_test.go`, `config_test.go`

**Interfaces:**
- Consumes: none.
- Produces: `type Config struct { AdminPasswordHash string; RotationSecret string; StandardLicense StandardLicense; RotationSeconds int }` (JSON snake/camel tags as spec), `DefaultConfig() *Config`, `LoadConfig(path string) (*Config, error)`, `SaveConfig(path string, c *Config) error`; `GenerateSigningKey(path string) (ed25519.PublicKey, error)` (refuses existing file), `LoadSigningKey(path string) (ed25519.PrivateKey, error)`, `EncodePublicKeyPEM(pub ed25519.PublicKey) []byte`, `DecodePublicKeyPEM(pemBytes []byte) (ed25519.PublicKey, error)`; `CodeLength = 8`, `CodeAlphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"`, `StepAt(t time.Time, seconds int) int64`, `CodeForStep(secret []byte, step int64) string`, `ValidateCode(secret []byte, code string, now time.Time, seconds int) bool`; `TokenPrefix = "eb1"`, `type TokenClaims struct { V int; Kid string; DeviceID string; Iat int64; Jti string }` with JSON tags `v,kid,deviceId,iat,jti`, `SignToken(priv ed25519.PrivateKey, claims TokenClaims) (string, error)`, `VerifyToken(pub ed25519.PublicKey, token string) (TokenClaims, error)` (returns `ErrTokenFormat`/`ErrTokenSignature`/`ErrTokenVersion`).

- [ ] **Step 1: Write failing tests**

`rotation_test.go`: `TestCodeForStepDeterministic` (same secret/step equal; length 8; only `CodeAlphabet` chars); `TestValidateCodeAcceptsCurrentAndPrevious` (fixed `now`; current and previous true; two steps old false; empty/short/lowercase false); `TestRotationChangesEveryStep` (codes for step N and N+1 differ). `token_test.go`: `TestSignVerifyRoundtrip` (token starts `eb1.`, 3 dot parts, claims equal; base64url no padding); `TestVerifyRejectsTamperedPayloadSignatureWrongKey`; `TestVerifyRejectsBadFormatAndVersion`. `config_test.go`: `TestDefaultConfig` (`RotationSeconds == 60`, `FAMLFT`, features `WOL,BAS,PRO,FAM`), `TestSaveLoadConfigRoundtrip` with 0600 perms.

- [ ] **Step 2: Run tests to verify failure**

Run: `cd tools/license-server && go test ./...`
Expected: FAIL (packages/functions undefined).

- [ ] **Step 3: Implement**

`go.mod`: module `org.eblocker/eblocker-license-server`, `go 1.27.5`, require `golang.org/x/crypto v0.62.0`. Rotation: `CodeForStep` = HMAC-SHA256(secret, big-endian step) → 8 chars by `b % 32` over alphabet; `ValidateCode` upper-trims input, compares current and previous step constant-time (`subtle.ConstantTimeCompare`). Token: payload JSON, sign `eb1.<b64url(payload)>` with `ed25519.Sign`, append `.` + base64url(sig) raw; verify checks prefix/parts, parses claims, checks `V == 1`, verifies signature. Config: JSON file, `SaveConfig` atomic write with `0600`; `GenerateSigningKey` creates 32-byte seed file with `O_EXCL`, returns public key.

- [ ] **Step 4: Run tests to verify pass**

Run: `cd tools/license-server && go test ./...`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add tools/license-server/go.mod tools/license-server/internal/license
git commit -m "feat(license-server): add rotation codes, Ed25519 tokens and config"
```

### Task 2: Activation HTTP API, rate limiting and health

**Files:**
- Create: `tools/license-server/internal/license/server.go`
- Test: `tools/license-server/internal/license/server_test.go`

**Interfaces:**
- Consumes: Task 1 `Config`, `ValidateCode`, `SignToken`, `StepAt`.
- Produces: `func NewServer(cfg *Config, priv ed25519.PrivateKey, trustedProxies []string, basePath string) (*Server, error)`, `func (s *Server) Handler() http.Handler`, request JSON `{key, deviceId, deviceName, appVersion}`, response `200 {"token":"eb1..."}`, errors `400 {"error":"invalid_key"|"invalid_request"}`, `429 {"error":"rate_limited"}`, route `POST {basePath}/api/v1/developer/activate`, `GET {basePath}/healthz` → `{"status":"ok"}`.

- [ ] **Step 1: Write failing tests** (`server_test.go`, use `httptest`, fixed clock seam `Server.now func() time.Time`, Ed25519 test keypair):
`TestActivateCurrentKeyReturnsTokenVerifiableWithDeviceID` (200, token verifies, `deviceId` matches, `Kid=="1"`, `V==1`); `TestActivateAcceptsPreviousStepKey`; `TestActivateRejectsOldKeyAndBadDeviceID` (400 `invalid_key` / `invalid_request`); `TestActivateBodyLimitAndMethod` (8 KiB limit → 400, GET → 405); `TestRateLimitTenFailuresPerFiveMinutesPerClientIP` (10×400 then 429; different IP still allowed); `TestRateLimitIgnoresForwardedHeadersFromUntrustedPeer` (spoofed `X-Real-IP` from non-proxy shares socket-IP bucket); `TestRateLimitUsesXRealIPFromTrustedProxy`; `TestHealthz`.

- [ ] **Step 2: Run tests to verify failure**

Run: `cd tools/license-server && go test ./internal/license -run 'TestActivate|TestRateLimit|TestHealthz' -v`
Expected: FAIL (undefined `NewServer`).

- [ ] **Step 3: Implement** `server.go`: `http.ServeMux` under base path, `http.MaxBytesReader` 8 KiB, JSON decode/reject unknown/empty, UUID-format check for `deviceId`, key normalize+`ValidateCode`, claims `V:1,Kid:"1",DeviceID,Iat:now,Jti:random 16-byte hex`, `SignToken`; per-IP failure limiter (10 failures / 5 min fixed window, mutex map, fake clock); `clientIP(r)`: if `RemoteAddr` IP in trusted proxies or loopback → `X-Real-IP` then rightmost `X-Forwarded-For` entry, else socket IP. Never log key/token.

- [ ] **Step 4: Run tests to verify pass**

Run: `cd tools/license-server && go test ./internal/license -v`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add tools/license-server/internal/license/server.go tools/license-server/internal/license/server_test.go
git commit -m "feat(license-server): add activation API, rate limiting and health"
```

### Task 3: Admin page with password login and rotating-key display

**Files:**
- Create: `tools/license-server/internal/license/admin.go`
- Create: `tools/license-server/internal/license/templates/admin.html` (embedded via `//go:embed`)
- Test: `tools/license-server/internal/license/admin_test.go`

**Interfaces:**
- Consumes: Task 1 `Config`, `CodeForStep`, `StepAt`; Task 2 `clientIP`/trusted proxies and limiter pattern.
- Produces: `func NewAdminServer(cfg *Config, trustedProxies []string, basePath string) *AdminServer`, `func (a *AdminServer) Register(mux *http.ServeMux)`; routes `GET {base}/admin` (login form or dashboard), `POST {base}/admin/login` (form `password`), `POST {base}/admin/logout`, `GET {base}/admin/api/current-key` JSON `{key, previousKey, validUntil, rotationSeconds, standardLicense:{productId,productName,features}}`.

- [ ] **Step 1: Write failing tests** (`admin_test.go`):
`TestAdminRequiresLogin` (GET admin without session → login page; current-key → 401); `TestLoginWrongPasswordRejectedAndRateLimited` (401 five times then 429); `TestLoginSetsSecureSessionCookie` (cookie `eblocker_license_session`, `HttpOnly`, `Secure`, `SameSite=Strict`, `Path=/license/admin`); `TestCurrentKeyReturnsCurrentPreviousAndValidUntil` (validUntil = next step boundary, previous key = `CodeForStep(secret, step-1)`, standard license fields); `TestLogoutAndSessionExpiry` (inject clock; 30 min idle → 401); `TestAdminResponsesNoStoreAndSecurityHeaders` (`Cache-Control: no-store`, `X-Frame-Options: DENY`, `Content-Security-Policy: default-src 'self'`).

- [ ] **Step 2: Run tests to verify failure**

Run: `cd tools/license-server && go test ./internal/license -run TestAdmin -v; cd tools/license-server && go test ./internal/license -run 'TestLogin|TestCurrentKey|TestLogout' -v`
Expected: FAIL.

- [ ] **Step 3: Implement** `admin.go` + `templates/admin.html`: bcrypt compare (`golang.org/x/crypto/bcrypt`), in-memory sessions (32 random bytes id, 30 min idle, mutex), login limiter 5 failures/5 min per client IP, `//go:embed templates/admin.html` (inline CSS/JS, no external assets, shows big key + countdown, previous key, standard license, logout; JS fetches `api/current-key` each second and at rollover).

- [ ] **Step 4: Run tests to verify pass**

Run: `cd tools/license-server && go test ./internal/license -v`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add tools/license-server/internal/license/admin.go tools/license-server/internal/license/templates/admin.html tools/license-server/internal/license/admin_test.go
git commit -m "feat(license-server): add protected admin page with rotating key"
```

### Task 4: Entrypoint, container, setup script, production key and proxy script

**Files:**
- Create: `tools/license-server/main.go`
- Create: `tools/license-server/Dockerfile`
- Create: `tools/license-server/setup-server.sh`
- Create: `tools/license-server/README.md`
- Create: `workflows/proxmox/configure-shieldpm-license.sh`
- Create: `eblocker-icapserver/src/main/resources/developer/developer-signing-public.pem` (generated production public key)
- Test: `tools/license-server/main_test.go` (flag parsing/init subcommand behavior with temp dir)

**Interfaces:**
- Consumes: Tasks 1–3.
- Produces: binary flags `--listen` (default `:8080`), `--base-path` (`/license`), `--state-dir` (`/var/lib/eblocker-license`), `--trusted-proxies` (`10.0.17.138`); subcommand `init --state-dir DIR [--admin-password-stdin] [--rotation-seconds 60]` creating `config.json` (bcrypt hash, random 32-byte rotation secret) and `keys/developer-signing.key` (`0600`) + `developer-signing-public.pem` only when absent, printing generated admin password once if not provided; container `eblocker-license-server` on `10.0.17.83:18091:8080` with healthcheck `wget -qO- http://127.0.0.1:8080/license/healthz`; `setup-server.sh` builds image, runs init, starts container (`--restart unless-stopped`, volume `/var/lib/eblocker-license:/var/lib/eblocker-license`), applies idempotent `DOCKER-USER` rule allowing TCP 18091 only from `10.0.17.138` (`iptables -C/-I DOCKER-USER ... -j DROP` for other sources).

- [ ] **Step 1: Write failing test** `main_test.go`: `TestInitCreatesConfigKeyAndRefusesOverwrite` (run init logic function twice; first creates files with 0700 dir/0600 files, second returns error and leaves bytes unchanged; output contains no key material when `--admin-password-stdin` used); `TestRunRequiresExistingKey` (missing key → error mentioning `setup-server.sh --init`).

- [ ] **Step 2: Run test to verify failure**

Run: `cd tools/license-server && go test ./... -run 'TestInit|TestRun' -v`
Expected: FAIL.

- [ ] **Step 3: Implement** `main.go`, `Dockerfile`, `setup-server.sh`, `README.md`, proxy script. Proxy script (run on Proxmox node01 via `pct exec 104`) adds `location /license/ { proxy_pass http://10.0.17.83:18091; proxy_http_version 1.1; proxy_set_header Host $host; proxy_set_header X-Real-IP $remote_addr; proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for; proxy_set_header X-Forwarded-Proto $scheme; }` to the `10.0.17.138` and `apt-eblocker.clawsucht.eu` vhosts (backup first, `nginx -t`, reload). Document firewall rule, backup of state dir, admin URLs and key handling in `README.md`.

- [ ] **Step 4: Generate production key and deploy locally**

Run: `sudo bash tools/license-server/setup-server.sh --init --admin-password-stdin` (feed generated random password via stdin; do not echo/store it in evidence), copy `/var/lib/eblocker-license/developer-signing-public.pem` to `eblocker-icapserver/src/main/resources/developer/developer-signing-public.pem`, verify `curl -fsS http://10.0.17.83:18091/license/healthz` and that port 18091 is reachable only from ShieldPM/loopback (document check), and never commit the private key/config. Run `cd tools/license-server && go test ./...` → PASS.

- [ ] **Step 5: Commit**

```bash
git add tools/license-server workflows/proxmox/configure-shieldpm-license.sh eblocker-icapserver/src/main/resources/developer/developer-signing-public.pem
git commit -m "feat(license-server): add container, setup script and production public key"
```

## Phase B — eBlockerOS backend

### Task 5: Token verification, activation client, DeveloperModeService

**Files:**
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperTokenClaims.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperTokenException.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperTokenVerifier.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperActivationError.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperActivationException.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperActivationClient.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperModeStatus.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/http/service/DeveloperModeService.java`
- Modify: `eblocker-icapserver/src/main/resources/configuration.properties` (add `developer.license.server.url`, `developer.mode.state.dir`)
- Test: `eblocker-icapserver/src/test/java/org/eblocker/server/common/developer/DeveloperTokenVerifierTest.java`, `DeveloperActivationClientTest.java`, `eblocker-icapserver/src/test/java/org/eblocker/server/http/service/DeveloperModeServiceTest.java`

**Interfaces:**
- Consumes: Tasks 1–4 token/API format; `DeviceRegistrationProperties.getDeviceId()`, `@Named("project.version")`.
- Produces: `DeveloperTokenVerifier(String publicKeyResource)` (classpath default `/developer/developer-signing-public.pem`) + package-visible `DeveloperTokenVerifier(Map<String, PublicKey> keys)`; `DeveloperTokenClaims verify(String token, String expectedDeviceId)`; `DeveloperActivationClient.activate(String baseUrl, String key, String deviceId, String deviceName, String appVersion) throws DeveloperActivationException`; `DeveloperActivationError { INVALID_KEY, RATE_LIMITED, SERVER_UNREACHABLE, SERVER_ERROR, INVALID_RESPONSE }`; `DeveloperModeService`: `boolean isActive()`, `DeveloperModeStatus getStatus()`, `DeveloperModeStatus activate(String key)` throws `DeveloperActivationException` (client/server errors) or `DeveloperTokenException` (returned token invalid/mismatched device), `DeveloperModeStatus deactivate()`; token file `stateDir/activation.json` (`0600`: `{"token":"...","activatedAt":<epochMillis>}`), atomic write; invalid/mismatched token at startup triggers `DeveloperPrivilegedService.teardown()` (Task 6 interface, inject mock in test).

- [ ] **Step 1: Write failing tests**
`DeveloperTokenVerifierTest`: generated Ed25519 keypair + hand-built `eb1.` tokens; valid token, wrong deviceId, tampered payload/signature, wrong kid, bad format/version. `DeveloperActivationClientTest`: JDK `com.sun.net.httpserver.HttpServer` returning 200 `{"token":"eb1.x.y"}` / 400 `{"error":"invalid_key"}` / 429 / 500 / closed port; assert URL `<base>/api/v1/developer/activate`, JSON contains key/deviceId/deviceName/appVersion, error mapping. `DeveloperModeServiceTest`: temp state dir; activate persists & `isActive()`; new service instance loads stored token; invalid stored token at startup calls `teardown()` and is inactive; wrong deviceId token calls teardown; deactivate removes file and calls teardown; file `0600`.

- [ ] **Step 2: Run tests to verify failure**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -B -ntp -pl eblocker-icapserver -am -DargLine='-Duser.language=en -Duser.country=US' -Dtest='DeveloperTokenVerifierTest,DeveloperActivationClientTest,DeveloperModeServiceTest' -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: FAIL (classes missing).

- [ ] **Step 3: Implement** classes; `DeveloperTokenVerifier` parses PEM via `KeyFactory("Ed25519")`/`X509EncodedKeySpec`, base64url decode without padding, `Signature.getInstance("Ed25519")`; `DeveloperActivationClient` uses `java.net.http.HttpClient` (connect timeout 5 s, request 10 s), Jackson `ObjectMapper`, `Content-Type: application/json`; `DeveloperModeService` uses `PosixFilePermissions` `rw-------`, atomic temp+`Files.move`, `@Named("developer.license.server.url")`, `@Named("developer.mode.state.dir")`.

- [ ] **Step 4: Run tests to verify pass**

Run: same command as Step 2.
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add eblocker-icapserver/src/main/java/org/eblocker/server/common/developer eblocker-icapserver/src/main/java/org/eblocker/server/http/service/DeveloperModeService.java eblocker-icapserver/src/test/java/org/eblocker/server/common/developer eblocker-icapserver/src/test/java/org/eblocker/server/http/service/DeveloperModeServiceTest.java eblocker-icapserver/src/main/resources/configuration.properties
git commit -m "feat(developer-mode): add token verification, activation client and service"
```

### Task 6: Privileged helper scripts and Java privileged service

**Files:**
- Create: `eblocker-icapserver/src/main/package/scripts/developer_root_password`
- Create: `eblocker-icapserver/src/main/package/scripts/developer_root_lock`
- Create: `eblocker-icapserver/src/main/package/scripts/developer_ssh`
- Create: `eblocker-icapserver/src/main/package/scripts/developer_ssh_keys`
- Create: `eblocker-icapserver/src/main/package/scripts/developer_logs`
- Create: `eblocker-icapserver/src/main/package/scripts/developer_services`
- Create: `eblocker-icapserver/src/main/package/scripts/developer_debug`
- Create: `eblocker-icapserver/src/main/package/scripts/developer_console`
- Create: `eblocker-icapserver/src/main/package/scripts/developer_diag`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperPrivilegedService.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperDebugSettings.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperServiceStatus.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperSshKey.java`
- Test: `tests/ci/test-developer-scripts.sh`
- Test: `eblocker-icapserver/src/test/java/org/eblocker/server/common/developer/DeveloperPrivilegedServiceTest.java`

**Interfaces:**
- Consumes: `ScriptRunner.runScript(name, args...)`; `/opt/eblocker-icap/developer/debug.json`; `/opt/eblocker-network/bin/script_wrapper` for console process (separate Task 9).
- Produces scripts (all `0755`, no copyright header, strict arg validation; external tools like `chpasswd`, `ssh-keygen`, `systemctl`, `journalctl`, `tail`, `squid_reconfigure` are resolved via `PATH` so tests can inject fakes):
`developer_root_password` (stdin password ≥ 8 chars, single line, no `:`/newline/control chars → `chpasswd` as `root:<password>`, unlocks root), `developer_root_lock`, `developer_ssh status|enable|disable` (writes/removes `/etc/ssh/sshd_config.d/10-eblocker-developer.conf` with `PermitRootLogin yes`, `PasswordAuthentication yes`, `PubkeyAuthentication yes`; `ssh-keygen -A`; `systemctl enable --now ssh.service` / `disable --now ssh.service ssh.socket`), `developer_ssh_keys list|set` (stdin lines validated with `ssh-keygen -l -f`, writes `/root/.ssh/authorized_keys` 0600 atomically, dir 0700; any invalid line rejects the whole update before writing), `developer_logs <source> <lines>` (allowlist `system|squid|coredns|unbound|icapserver|tls-forwarder|quic-proxy|certvalidator|journal`, lines 50–500 clamped, `tail`/`journalctl -u <unit> -n <lines> --no-pager -o short-iso`), `developer_services status|restart <unit>` (allowlist `icapserver|squid|eblocker-coredns|unbound|certvalidator|eblocker-tls-forwarder|eblocker-quic-proxy`; `systemctl show`/`restart`), `developer_debug <service> <on|off>` (allowlist `squid|unbound|tls-forwarder|quic-proxy`; `squid` only triggers `squid_reconfigure` after Java regenerated the Squid config from the persisted flag; Unbound drop-in `/etc/unbound/unbound.conf.d/90-eblocker-developer-debug.conf` `server:\n  verbosity: 2` + `systemctl restart unbound`; systemd env drop-ins `eblocker-tls-forwarder.service.d` `Environment=EBLOCKER_TLS_FORWARDER_VERBOSE=1`, `eblocker-quic-proxy.service.d` `Environment=EBLOCKER_QUIC_PROXY_VERBOSE=1` + `daemon-reload` + restart), `developer_console` (`export PATH=/usr/sbin:/usr/bin:/sbin:/bin TERM=xterm; exec /usr/bin/script -q -e -c 'stty rows 30 cols 100; exec /usr/bin/login' /dev/null`), `developer_diag <ping|traceroute> <host>` (regex-validated host/IP, ping `-c 4 -W 2`, traceroute `-n -w 1 -m 16`, timeout 10 s).
Java `DeveloperPrivilegedService`: `void setRootPassword(char[] password)` (stdin pipe, clears array, never logs), `void lockRoot()`, `boolean isSshEnabled()`, `boolean isSshRunning()`, `boolean isRootPasswordSet()`, `void enableSsh()`, `void disableSsh()`, `List<DeveloperSshKey> listSshKeys()`, `void setSshKeys(List<String> keys)`, `String getLogs(String source, int lines)`, `List<DeveloperServiceStatus> getServices()`, `void restartService(String unit)`, `void applyDebug(String service, boolean on)`, `String runDiag(String kind, String host)`, `void teardown()` (disable SSH, lock root, remove `/root/.ssh/authorized_keys`, call `developer_debug off` for all services, clear `/opt/eblocker-icap/developer/debug.json` state via `DeveloperDebugSettings`).

- [ ] **Step 1: Write failing tests** `tests/ci/test-developer-scripts.sh`: `bash -n` all scripts; invalid calls must fail non-zero without side effects before touching filesystem: `developer_ssh invalid`, `developer_logs 'system;id' 100`, `developer_logs system 10 extra`, `developer_services restart '../etc'`, `developer_debug squid maybe`, `developer_diag ping 'x; id'`, `developer_ssh_keys set` with an invalid stdin line must fail and leave any existing `authorized_keys` untouched; `developer_root_password` with colon/newline/control char or < 8 chars must fail before calling `chpasswd`; with a fake `chpasswd` first in `PATH` (test runs the script directly; scripts do not require an euid check, the real `chpasswd`/`systemctl` fail without root) and a valid password containing spaces/quotes/`$`/`!`, the script must exit 0 and the fake must receive `root:<password>` on stdin while nothing is logged/in argv. Java `DeveloperPrivilegedServiceTest`: Mockito `ScriptRunner` asserts exact script names/args, password passed via stdin not args; `teardown()` invokes disable/lock/keys/debug off sequence; `restartService("bad")` rejected client-side (IllegalArgumentException) before runner call.

- [ ] **Step 2: Run tests to verify failure**

Run: `bash tests/ci/test-developer-scripts.sh` (FAIL: scripts missing); Java targeted `-Dtest=DeveloperPrivilegedServiceTest` (FAIL).

- [ ] **Step 3: Implement scripts and `DeveloperPrivilegedService`** with allowlist `Set.of(...)`, strict regex `[A-Za-z0-9.-]{1,253}` for hosts, stdin for secrets, output cap 64 KiB, timeouts, no content of stdin in logs. Implement `DeveloperDebugSettings` (`common/developer/DeveloperDebugSettings.java`: `isEnabled(String)`, `setEnabled(String, boolean)`, `clear()`, load/save from `stateDir/debug.json`, thread-safe).

- [ ] **Step 4: Run tests to verify pass**

Run: `bash tests/ci/test-developer-scripts.sh && JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -B -ntp -pl eblocker-icapserver -am -DargLine='-Duser.language=en -Duser.country=US' -Dtest=DeveloperPrivilegedServiceTest -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add eblocker-icapserver/src/main/package/scripts/developer_* eblocker-icapserver/src/main/java/org/eblocker/server/common/developer tests/ci/test-developer-scripts.sh eblocker-icapserver/src/test/java/org/eblocker/server/common/developer/DeveloperPrivilegedServiceTest.java
git commit -m "feat(developer-mode): add privileged helper scripts and service"
```

### Task 7: Admin REST controller part 1 (status, activate, deactivate, root password, SSH, SSH keys) and routes

**Files:**
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/http/controller/DeveloperController.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/http/controller/impl/DeveloperControllerImpl.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperStatus.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperActivationRequest.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperRootPasswordRequest.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperSshState.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperSshKeysRequest.java`
- Modify: `eblocker-icapserver/src/main/java/org/eblocker/server/common/EblockerModule.java` (bind `DeveloperController`)
- Modify: `eblocker-icapserver/src/main/java/org/eblocker/server/http/server/EblockerHttpsServer.java` (constructor params + routes)
- Test: `eblocker-icapserver/src/test/java/org/eblocker/server/http/controller/impl/DeveloperControllerImplTest.java`

**Interfaces:**
- Consumes: Task 5 `DeveloperModeService`, Task 6 `DeveloperPrivilegedService`; `BadRequestException`, `ForbiddenException`, `ConflictException`.
- Produces routes (names): `GET /api/adminconsole/developer/status` `adminconsole.developer.status.route`; `POST .../activate` `adminconsole.developer.activate.route`; `POST .../deactivate` `adminconsole.developer.deactivate.route`; `POST .../root-password` `adminconsole.developer.rootPassword.route`; `GET/PUT .../ssh` `adminconsole.developer.ssh.get.route`/`adminconsole.developer.ssh.set.route`; `GET/PUT .../ssh-keys` `adminconsole.developer.sshKeys.get.route`/`adminconsole.developer.sshKeys.set.route`. `DeveloperStatus` JSON: `{active, activatedAt, deviceId, serverUrl, sshEnabled, sshRunning, rootPasswordSet, sshKeyCount, error?}`. Inactive for everything except `status`/`activate` → `ForbiddenException("adminconsole.developer.error.inactive")`; activation errors → `BadRequestException("adminconsole.developer.error.<invalidKey|rateLimited|serverUnreachable|serverError|invalidToken>")`; root password < 8 chars → `BadRequestException("adminconsole.developer.error.passwordTooShort")`; SSH enable without password set and no keys → `ConflictException("adminconsole.developer.error.credentialsRequired")`.

- [ ] **Step 1: Write failing tests** `DeveloperControllerImplTest` (Mockito): status while inactive returns active=false and needs no privileged calls; activate valid calls `DeveloperModeService.activate` returns active=true; activation exceptions map to BadRequestException with exact message keys; root-password/ssh/ssh-keys while inactive throw ForbiddenException; root password length check; ssh enable precondition; ssh keys set delegates list; deactivate delegates. Also `EblockerModule`/route registration compile check via existing tests? Add `EblockerHttpsServerRouteNamesTest`? If none, rely on full compile.

- [ ] **Step 2: Run tests to verify failure**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -B -ntp -pl eblocker-icapserver -am -DargLine='-Duser.language=en -Duser.country=US' -Dtest=DeveloperControllerImplTest -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: FAIL.

- [ ] **Step 3: Implement** interface + impl with route methods `(Request request, Response response)` returning DTOs; add `@Override`-style wrapper binding in `EblockerModule`:
```java
@Provides @Singleton
public DeveloperController developerController() {
    return ControllerWrapperFactory.wrap(DeveloperController.class);
}
```
add constructor injection param in both `EblockerHttpsServer` constructors and register routes next to license/registration routes; `DeveloperControllerImpl` injects `DeveloperModeService` + `DeveloperPrivilegedService`, checks `isActive()` helper for guarded methods.

- [ ] **Step 4: Run tests to verify pass**

Run: same command as Step 2.
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add eblocker-icapserver/src/main/java/org/eblocker/server/http/controller/DeveloperController.java eblocker-icapserver/src/main/java/org/eblocker/server/http/controller/impl/DeveloperControllerImpl.java eblocker-icapserver/src/main/java/org/eblocker/server/common/developer eblocker-icapserver/src/main/java/org/eblocker/server/common/EblockerModule.java eblocker-icapserver/src/main/java/org/eblocker/server/http/server/EblockerHttpsServer.java eblocker-icapserver/src/test/java/org/eblocker/server/http/controller/impl/DeveloperControllerImplTest.java
git commit -m "feat(developer-mode): add admin console API for activation and access"
```

### Task 8: Controller part 2 (logs, debug, services, certificates, tools, system) + debug integration + DNS tool

**Files:**
- Modify: `eblocker-icapserver/src/main/java/org/eblocker/server/http/controller/DeveloperController.java` + `impl/DeveloperControllerImpl.java`
- Modify: `eblocker-icapserver/src/main/java/org/eblocker/server/http/server/EblockerHttpsServer.java` (routes)
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperLogsResponse.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperDebugRequest.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperCertificateInfo.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperToolRequest.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperSystemInfo.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/common/developer/DeveloperDnsQueryService.java`
- Modify: `eblocker-icapserver/src/main/java/org/eblocker/server/common/squid/SquidConfigController.java` (`createLogOptions` honors `DeveloperDebugSettings.isEnabled("squid")`)
- Modify: `eblocker-icapserver/src/main/resources/configuration.properties`? (no new key needed here)
- Test: `eblocker-icapserver/src/test/java/org/eblocker/server/http/controller/impl/DeveloperControllerToolsTest.java`, `eblocker-icapserver/src/test/java/org/eblocker/server/common/developer/DeveloperDnsQueryServiceTest.java`, `SquidConfigControllerDeveloperDebugTest.java`

**Interfaces:**
- Consumes: Tasks 5–7 services; `SSLService.getCa()`, `SSLService.generateCa(CaOptions)`; `SSLController` download endpoints unchanged; `ScriptRunner` for `clear_certificate_cache`; `DeveloperDebugSettings`; log4j2 `Configurator.setRootLevel`.
- Produces routes: `GET .../logs?source=&lines=` `adminconsole.developer.logs.route`; `GET/PUT .../debug-logging` `adminconsole.developer.debug.get.route`/`adminconsole.developer.debug.set.route` (`{"icapserver":bool,"squid":bool,"unbound":bool,"tlsForwarder":bool,"quicProxy":bool}`); `GET .../services` `adminconsole.developer.services.route`; `POST .../services/{unit}/restart` `adminconsole.developer.serviceRestart.route`; `GET .../certificates` `adminconsole.developer.certificates.route`; `POST .../certificates/ca` `adminconsole.developer.certificates.ca.route`; `POST .../certificates/cache/clear` `adminconsole.developer.certificates.cacheClear.route`; `POST .../tools/ping`, `/tools/traceroute`, `/tools/dns` `adminconsole.developer.tools.*.route`; `GET .../system` `adminconsole.developer.system.route`. `DeveloperDnsQueryService.query(String name, String type)` supports `A,AAAA,CNAME,MX,TXT,NS` to `127.0.0.1:5300` UDP with 2 s timeout. Squid debug on → `createLogOptions()` returns `cache_log /var/log/squid/cache.log` and `debug_options ALL,1 22,3` (if SSL record errors already on keep existing behavior); toggling persists the flag in `DeveloperDebugSettings`, then for Squid calls `squidConfigController.updateSquidConfig()` followed by `applyDebug("squid", on)` (`squid_reconfigure` reload); ICAP debug toggles `Configurator.setRootLevel(Level.DEBUG/INFO)`. On startup/after activation, persisted debug flags are re-applied only when `DeveloperModeService.isActive()`; `system` info includes uptime, load, memory, disk, and network interfaces/routes (Java `NetworkInterface` + `/proc/net/route`).

- [ ] **Step 1: Write failing tests**
`DeveloperControllerToolsTest`: inactive → 403 for logs/debug/services/certs/tools/system; active delegates privileged service; logs source/line clamp validation; debug set calls `DeveloperPrivilegedService.applyDebug` per changed flag and updates settings; certificates maps `sslService.getCa()` fields; ca regenerate invokes `sslService.generateCa` with default options; cache clear invokes script; tools call privileged service/dns service; system returns info. `DeveloperDnsQueryServiceTest`: encode/decode A and AAAA query/response against local fake UDP server on ephemeral port (constructor-inject port for tests); rejects invalid types/names. `SquidConfigControllerDeveloperDebugTest`: with `squid` flag on `createLogOptions()` contains both lines; off does not (existing expectation preserved).

- [ ] **Step 2: Run tests to verify failure**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -B -ntp -pl eblocker-icapserver -am -DargLine='-Duser.language=en -Duser.country=US' -Dtest='DeveloperControllerToolsTest,DeveloperDnsQueryServiceTest,SquidConfigControllerDeveloperDebugTest' -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: FAIL.

- [ ] **Step 3: Implement**; add `DeveloperDebugSettings` injection into `SquidConfigController` constructor (update existing tests' constructor calls minimally where required); `DeveloperDnsQueryService` build/decode DNS messages (copy encode/decode patterns from `LocalDnsZoneTestService`); system info from `Runtime`/`OperatingSystemMXBean`/`Files.getFileStore` + `developer_services status` (or helper script for ip/route if needed — keep Java-only: uptime `/proc/uptime`, load `OperatingSystemMXBean`, memory `/proc/meminfo`, disk `FileStore`).

- [ ] **Step 4: Run tests to verify pass**

Run: same command as Step 2.
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add eblocker-icapserver/src/main/java/org/eblocker/server/http/controller/DeveloperController.java eblocker-icapserver/src/main/java/org/eblocker/server/http/controller/impl/DeveloperControllerImpl.java eblocker-icapserver/src/main/java/org/eblocker/server/common/developer eblocker-icapserver/src/main/java/org/eblocker/server/common/squid/SquidConfigController.java eblocker-icapserver/src/main/java/org/eblocker/server/http/server/EblockerHttpsServer.java eblocker-icapserver/src/test/java/org/eblocker/server/http/controller/impl/DeveloperControllerToolsTest.java eblocker-icapserver/src/test/java/org/eblocker/server/common/developer/DeveloperDnsQueryServiceTest.java eblocker-icapserver/src/test/java/org/eblocker/server/common/squid/SquidConfigControllerDeveloperDebugTest.java
git commit -m "feat(developer-mode): add logs, debug, services, certificates and tools API"
```

### Task 9: Web console backend (one-time ticket, Jetty WebSocket endpoint, console process)

**Files:**
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/http/service/DeveloperConsoleService.java`
- Create: `eblocker-icapserver/src/main/java/org/eblocker/server/http/controller/DeveloperConsoleController.java` + `impl/DeveloperConsoleControllerImpl.java`
- Modify: `eblocker-icapserver/src/main/java/org/eblocker/server/http/web/WebServer.java` (register WebSocket handler on `/api/adminconsole/developer/console`)
- Modify: `eblocker-icapserver/src/main/java/org/eblocker/server/http/server/EblockerHttpsServer.java` + `EblockerModule.java` (ticket route + binding)
- Modify: `eblocker-parent/pom.xml` + `eblocker-icapserver/pom.xml` (Jetty 12.1.16 WebSocket server module needed for embedded Jetty WebSocket endpoints; use the official Jetty 12 artifact matching `${version.jetty}`; verify with `dependency:tree`)
- Test: `eblocker-icapserver/src/test/java/org/eblocker/server/http/service/DeveloperConsoleServiceTest.java`, `eblocker-icapserver/src/test/java/org/eblocker/server/http/controller/impl/DeveloperConsoleControllerImplTest.java`

**Interfaces:**
- Consumes: `DeveloperModeService.isActive()`, `SecurityProcessor` admin JWT context, `WebServer` Jetty handler; `script_wrapper` path `/opt/eblocker-network/bin/script_wrapper`; helper `developer-console`.
- Produces: `POST /api/adminconsole/developer/console/ticket` `adminconsole.developer.console.ticket.route` → `{"ticket":"...","expiresInSeconds":30}` (only when active; ticket = 32 random bytes hex, one-time, 30 s TTL, bound to admin app context); WebSocket upgrade at `/api/adminconsole/developer/console?ticket=<ticket>` (reject non-upgrade/invalid/expired/reused ticket before spawning); binary frames = raw PTY bytes both directions; on close/idle 15 min destroy process forcibly; `DeveloperConsoleService` starts `new ProcessBuilder("/opt/eblocker-network/bin/script_wrapper", "developer-console")` (no logging of stdin/stdout bytes), relays streams; `DeveloperConsoleServiceTest` with a fake command path constructor arg; `DeveloperConsoleControllerImplTest` ticket issuance/one-time/TTL/inactive 403.

- [ ] **Step 1: Write failing tests** `DeveloperConsoleServiceTest`: ticket service one-time/expired; process relay echoes bytes and terminates on close (use `ProcessBuilder` with `/bin/cat` in test via injectable command); `DeveloperConsoleControllerImplTest`: inactive → ForbiddenException; active issues ticket; second use fails. Add WebSocket handshake test if Jetty WebSocket test client available; otherwise integration check in Task 14.

- [ ] **Step 2: Run tests to verify failure**

Run: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -B -ntp -pl eblocker-icapserver -am -DargLine='-Duser.language=en -Duser.country=US' -Dtest='DeveloperConsoleServiceTest,DeveloperConsoleControllerImplTest' -Dsurefire.failIfNoSpecifiedTests=false test`
Expected: FAIL.

- [ ] **Step 3: Implement** ticket store (ConcurrentHashMap, cleanup), WebSocket handler wiring in `WebServer` (Jetty 12 WebSocket endpoint class), process relay threads, cleanup on close, ensure `developer-console` helper already exists (Task 6) and is executable.

- [ ] **Step 4: Run tests to verify pass**

Run: same command as Step 2; plus `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -B -ntp -pl eblocker-icapserver -am -DskipTests compile` (WebSocket deps resolve).
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add eblocker-icapserver/src/main/java/org/eblocker/server/http/service/DeveloperConsoleService.java eblocker-icapserver/src/main/java/org/eblocker/server/http/controller/DeveloperConsoleController.java eblocker-icapserver/src/main/java/org/eblocker/server/http/controller/impl/DeveloperConsoleControllerImpl.java eblocker-icapserver/src/main/java/org/eblocker/server/http/web/WebServer.java eblocker-icapserver/src/main/java/org/eblocker/server/http/server/EblockerHttpsServer.java eblocker-icapserver/src/main/java/org/eblocker/server/common/EblockerModule.java eblocker-parent/pom.xml eblocker-icapserver/pom.xml eblocker-icapserver/src/test/java/org/eblocker/server/http/service/DeveloperConsoleServiceTest.java eblocker-icapserver/src/test/java/org/eblocker/server/http/controller/impl/DeveloperConsoleControllerImplTest.java
git commit -m "feat(developer-mode): add web console ticket and WebSocket backend"
```

## Phase C — Frontend (Vue 3 settings app)

### Task 10: Developer API service, status in bootstrap, License page activation card and conditional nav entry

**Files:**
- Create: `eblocker-ui/src-vue/settings/services/developer.ts` (`DeveloperService` with `status()`, `activate(key)`, `deactivate()`, reactive state `developerModeActive`, error code mapping)
- Modify: `eblocker-ui/src-vue/settings/context.ts` (expose `developer` service), `services/AdminApi.ts` or app bootstrap to create it
- Modify: `eblocker-ui/src-vue/settings/components/pages/LicensePage.vue` (activation card + active status + deactivate confirm)
- Modify: `eblocker-ui/src-vue/settings/states.ts` (add `STATES.DEVELOPER = 'developer'`, state `developer` with `showInNavbar` false default and dynamic visibility when active; helper/flag used by nav)
- Modify: `eblocker-ui/src-vue/settings/App.vue` + `components/MainView.vue` (page registration, nav visibility, bootstrap status)
- Modify: `eblocker-ui/src/locale/lang-settings-en.json`, `lang-settings-de.json`
- Test: `eblocker-ui/src-vue/__tests__/developer-mode.spec.ts`, `developer-i18n.spec.ts`

**Interfaces:**
- Consumes: REST endpoints Task 7 (`/api/adminconsole/developer/status`, `/activate`, `/deactivate`), existing `AdminApiClient`, dialog/notification patterns.
- Produces: `DeveloperService` methods `getStatus(): Promise<ApiResponse<DeveloperStatus>>`, `activate(key: string)`, `deactivate()`; state `active`, `activatedAt`, `statusError`; i18n keys `ADMINCONSOLE.DEVELOPER.*` (DE/EN parity); Developer page visible in navbar only when active.

- [ ] **Step 1: Write failing tests** `developer-mode.spec.ts`: mounts `LicensePage` with mocked context: inactive shows key input + activate button; entering key calls `developer.activate` trimmed/uppercased; invalid key, rate-limited and unreachable/server errors each show the matching translated message; active shows activated status + link/button to Developer page and deactivate calls confirm; `developer-i18n.spec.ts`: EN/DE keys parity for all `ADMINCONSOLE.DEVELOPER` keys.

- [ ] **Step 2: Run tests to verify failure**

Run: `cd eblocker-ui && npx vitest run --config vitest.config.mts src-vue/__tests__/developer-mode.spec.ts src-vue/__tests__/developer-i18n.spec.ts`
Expected: FAIL.

- [ ] **Step 3: Implement** service, context wiring, LicensePage card, state/nav gating, translations. Follow existing `AdminApiClient` and reactive service patterns; no external assets.

- [ ] **Step 4: Run tests to verify pass**

Run: same command as Step 2; plus `npm run typecheck:vue`.
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add eblocker-ui/src-vue/settings/services/developer.ts eblocker-ui/src-vue/settings/context.ts eblocker-ui/src-vue/settings/components/pages/LicensePage.vue eblocker-ui/src-vue/settings/states.ts eblocker-ui/src-vue/settings/App.vue eblocker-ui/src-vue/settings/components/MainView.vue eblocker-ui/src/locale/lang-settings-en.json eblocker-ui/src/locale/lang-settings-de.json eblocker-ui/src-vue/__tests__/developer-mode.spec.ts eblocker-ui/src-vue/__tests__/developer-i18n.spec.ts
git commit -m "feat(developer-mode): add activation UI and conditional developer navigation"
```

### Task 11: Developer page tabs (Access, Logs & Debug, Services, Certificates, Tools)

**Files:**
- Create: `eblocker-ui/src-vue/settings/components/pages/DeveloperPage.vue`
- Create components: `eblocker-ui/src-vue/settings/components/developer/DeveloperAccessTab.vue`, `DeveloperLogsTab.vue`, `DeveloperServicesTab.vue`, `DeveloperCertificatesTab.vue`, `DeveloperToolsTab.vue`
- Modify: `eblocker-ui/src-vue/settings/App.vue` (register `developer` component), `types.ts`/`developer.ts` (DTO types + API methods for logs/debug/services/certs/tools/system)
- Modify: `eblocker-ui/src/locale/lang-settings-en.json`, `lang-settings-de.json`
- Test: `eblocker-ui/src-vue/__tests__/developer-page.spec.ts`

**Interfaces:**
- Consumes: Task 8 REST endpoints; existing `ctx.ssl`/download patterns, notifications, dialog confirm.
- Produces: Developer page with tabs and actions: Access (password + confirm → POST root-password, SSH toggle → PUT ssh, keys table add/remove → PUT ssh-keys, console button emits `openDeveloperConsole`), Logs & Debug (source select, lines select 50/100/200/500, refresh interval 2 s toggle, log pane, copy/download; debug switches per service with warning), Services (table + restart confirm, handles icapserver restart via reconnect/poll), Certificates (details/fingerprint/validity, download links to existing CA endpoints, regenerate CA confirm, clear cache), Tools (ping/traceroute/dns forms + output, system status).

- [ ] **Step 1: Write failing tests** `developer-page.spec.ts`: tab rendering; root password mismatch/too short blocked client-side and valid submit calls API without logging password; SSH toggle disabled without credentials hint; key add/remove sends PUT; live logs polls while enabled and stops on unmount; debug toggle PUT; restart confirmation and post-restart polling; certificate regenerate confirmation; tool forms validate input and render output; error notifications.

- [ ] **Step 2: Run tests to verify failure**

Run: `cd eblocker-ui && npx vitest run --config vitest.config.mts src-vue/__tests__/developer-page.spec.ts`
Expected: FAIL.

- [ ] **Step 3: Implement** page + tab components + API methods + i18n; dark-mode-compatible styles; accessibility labels; no CDN.

- [ ] **Step 4: Run tests to verify pass**

Run: same command + `npm run typecheck:vue`.
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add eblocker-ui/src-vue/settings/components/pages/DeveloperPage.vue eblocker-ui/src-vue/settings/components/developer eblocker-ui/src-vue/settings/App.vue eblocker-ui/src-vue/settings/services/developer.ts eblocker-ui/src-vue/settings/types.ts eblocker-ui/src/locale/lang-settings-en.json eblocker-ui/src/locale/lang-settings-de.json eblocker-ui/src-vue/__tests__/developer-page.spec.ts
git commit -m "feat(developer-mode): add developer settings page with access, logs, services, certificates and tools"
```

### Task 12: Web console view with xterm.js

**Files:**
- Create: `eblocker-ui/src-vue/settings/components/developer/DeveloperConsole.vue` (or page route/overlay)
- Modify: `eblocker-ui/src-vue/settings/App.vue`, `states.ts`, `services/developer.ts`
- Modify: `eblocker-ui/package.json` + `package-lock.json` (add `@xterm/xterm` and `@xterm/addon-fit`, local bundling)
- Modify: locale JSONs
- Test: `eblocker-ui/src-vue/__tests__/developer-console.spec.ts`

**Interfaces:**
- Consumes: `POST /api/adminconsole/developer/console/ticket`, WebSocket `${ws(s)}://${location.host}/api/adminconsole/developer/console?ticket=...`; xterm.js terminal; binary frames.
- Produces: `DeveloperConsole.vue` opens ticket, connects, renders terminal, sends binary `onData`, displays connection/closed state, closes socket and terminal on unmount/close button; warns session ends on leaving; banner with login hint.

- [ ] **Step 1: Write failing tests** `developer-console.spec.ts` (mock WebSocket + xterm module): requests ticket, connects with ticket URL, forwards data, closes and cleans up on unmount, shows error on ticket failure; verifies no console logging of terminal data.

- [ ] **Step 2: Run tests to verify failure**

Run: `cd eblocker-ui && npx vitest run --config vitest.config.mts src-vue/__tests__/developer-console.spec.ts`
Expected: FAIL.

- [ ] **Step 3: Implement** component, install deps with `npm install --no-audit --no-fund` (update lockfile deterministically), import xterm CSS locally, register in Developer page; bundle locally.

- [ ] **Step 4: Run tests to verify pass**

Run: same command + `npm run typecheck:vue` + `npm run build:vue`.
Expected: PASS; build succeeds.

- [ ] **Step 5: Commit**

```bash
git add eblocker-ui/src-vue/settings/components/developer/DeveloperConsole.vue eblocker-ui/src-vue/settings/App.vue eblocker-ui/src-vue/settings/states.ts eblocker-ui/src-vue/settings/services/developer.ts eblocker-ui/package.json eblocker-ui/package-lock.json eblocker-ui/src/locale/lang-settings-en.json eblocker-ui/src/locale/lang-settings-de.json eblocker-ui/src-vue/__tests__/developer-console.spec.ts
git commit -m "feat(developer-mode): add browser web console with xterm.js"
```

## Phase D — Packaging, docs, verification, integration

### Task 13: Packaging, config reference, factory reset, image build script, CI and docs

**Files:**
- Modify: `eblocker-baseconfig/src/deb/control/control` (add `openssh-server` to `Depends`)
- Modify: `tools/vm/build-vm-image.sh` (do not purge `openssh-server`/`openssh-sftp-server`; keep/ensure `ssh.service` & `ssh.socket` disabled/masked; remove `/etc/ssh/ssh_host_*` host keys so devices generate their own; keep root locked)
- Modify: `eblocker-icapserver/src/main/package/scripts/factory_reset` (remove `/opt/eblocker-icap/developer/`, lock root, disable/stop ssh, remove `/root/.ssh/authorized_keys`, remove debug drop-ins `/etc/unbound/unbound.conf.d/90-eblocker-developer-debug.conf`, `/etc/systemd/system/eblocker-tls-forwarder.service.d/90-eblocker-developer-debug.conf`, `/etc/systemd/system/eblocker-quic-proxy.service.d/90-eblocker-developer-debug.conf`, reset squid debug state)
- Modify: `eblocker-icapserver/src/main/resources/configuration.properties` (keys from Task 5) + regenerate `docs/configuration-reference.md` with `python3 tools/generate-config-reference.py` and `--check`
- Modify: `eblocker-tls-forwarder/main.go` (default verbose from `EBLOCKER_TLS_FORWARDER_VERBOSE=1` env), `eblocker-tls-forwarder/main_test.go` if exists; `eblocker-quic-proxy/main.go` (add verbose logging flag/env `EBLOCKER_QUIC_PROXY_VERBOSE=1`, minimal request logs); add unit tests for env/flag where testable
- Modify: `workflows/proxmox/README.md`, `docs/APT_SERVER.md`, create `docs/DEVELOPER_MODE.md`, update `README.md` and `CHANGELOG.md`
- Modify: `.github/workflows/verify.yml` (add `go test ./...` for `tools/license-server` and `bash tests/ci/test-developer-scripts.sh`), update any release/security test expectations for installed-but-disabled `openssh-server`
- Test: `tests/ci/test-developer-scripts.sh` extended for factory_reset/ssh service disabled checks where feasible; existing config/link/secret checks.

**Interfaces:**
- Consumes: all previous tasks; existing `tools/generate-config-reference.py`, `tests/ci/*`, docs link checks.
- Produces: `openssh-server` installed on update, disabled by default, per-device host keys; `factory_reset` clears all developer artifacts; documented config keys; CI runs new tests; docs describe license server setup/admin page/activation/tools/limits/backup.

- [ ] **Step 1: Write failing checks/tests** run existing config reference generator `python3 tools/generate-config-reference.py --check` after adding keys? (will fail until regenerated), check `grep -q openssh-server eblocker-baseconfig/src/deb/control/control`, check verify.yml has license-server go test step and scripts test; add tests for env verbose flags.
- [ ] **Step 2: Implement** packaging, build-vm-image.sh, factory_reset, env flag code, docs, CI. Do not weaken existing tests.
- [ ] **Step 3: Run checks**
Run: `python3 tools/generate-config-reference.py --check`; `bash tests/ci/test-developer-scripts.sh`; `cd tools/license-server && go test ./...`; `cd eblocker-tls-forwarder && go test ./...`; `cd eblocker-quic-proxy && go test ./...`; existing link/secret checks; `git diff --check`.
Expected: PASS.
- [ ] **Step 4: Commit**
```bash
git add eblocker-baseconfig/src/deb/control/control tools/vm/build-vm-image.sh eblocker-icapserver/src/main/package/scripts/factory_reset eblocker-icapserver/src/main/resources/configuration.properties docs/configuration-reference.md eblocker-tls-forwarder eblocker-quic-proxy workflows/proxmox/README.md docs/APT_SERVER.md docs/DEVELOPER_MODE.md README.md CHANGELOG.md .github/workflows/verify.yml
git commit -m "feat(developer-mode): packaging, factory reset, configuration and docs"
```

### Task 14: Full test suite, dev build, VM106 live verification and license-service deployment

**Files:**
- Evidence: `/var/lib/eblocker-vm/evidence/developer-mode/` (REPORT.md, logs, JSON, screenshots; no secrets/keys/passwords)
- No repo changes unless fixes required (commit fixes on branch).

**Interfaces:**
- Consumes: all previous tasks; existing build scripts (`workflows/eblocker/build-eblocker-packages.sh`, `tools/apt-server/publish.sh`), VM106 access via existing QGA/test harness patterns, ShieldPM access path from `workflows/proxmox/`.
- Produces: verified behavior list from spec's Verification section; evidence report; VM106 restored to 4.6.10 release baseline after verification unless user says otherwise.

- [ ] **Step 1: Run full automated suites:** Go license server tests; Java full `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -B -ntp -pl eblocker-icapserver,eblocker-certificate-validator -am -DargLine='-Duser.language=en -Duser.country=US' test`; UI `npm run typecheck:vue`, `npm run test:vue`, `npm run build:vue`; `tests/ci/*` incl. `test-developer-scripts.sh`; shellcheck/bash/yaml/link/secret checks. Record PASS counts.
- [ ] **Step 2: Deploy license service proxy:** run `workflows/proxmox/configure-shieldpm-license.sh` on Proxmox node01 (ShieldPM LXC 104) per repo runbook; verify `https://10.0.17.138/license/healthz` and admin page login via HTTPS; verify 18091 direct from LAN is blocked except ShieldPM; record checks.
- [ ] **Step 3: Build dev packages** (new dev version from branch, e.g. next 4.7.0 dev timestamp per existing build scripts; do not overwrite released 4.6.10 release assets; publish only to local dev APT flow used for VM106) and update VM106 via APT.
- [ ] **Step 4: Run VM106 live checks** per spec Verification: openssh-server installed but ssh disabled/no listener port 22/root locked; admin page login + rotating key; activate with current key; offline after activation; reboot + package reinstall persist token; old key rejected after rotation, current works; unreachable-server error message; root password set, SSH key add, SSH enable + real root SSH login from LAN, disable closes port; web console login/shell/cleanup; debug toggles + live logs; service restarts incl. icapserver reconnect; certificate info/download/regenerate/cache clear; ping/traceroute/DNS/system tools; deactivate full teardown; factory reset cleanup; standard local license/offline behavior unchanged; regression checks (UI, DNS/TCP-53, QUIC, Squid gate, backup); secret scan of logs/evidence clean.
- [ ] **Step 5: Rollback VM106** to 4.6.10 release baseline (packages, Corefile, baseline counts 16/18/8/19/14/7, 0 failed units, 0 ERROR) and write `/var/lib/eblocker-vm/evidence/developer-mode/REPORT.md`; commit any fixes.
- [ ] **Step 6: Commit fixes/evidence pointers** (do not commit secrets; evidence lives outside repo). Commit if repo changed; otherwise no commit.

### Task 15: PR ready, merge to main, Verify, cleanup, board

**Files:**
- Modify: `docs/superpowers/specs/...`/`plans/...` only if decisions changed; evidence report `/var/lib/eblocker-vm/evidence/developer-mode/REPORT.md`.

**Interfaces:**
- Consumes: Task 14 evidence; PR #58 draft.
- Produces: merged PR to `main`, green Verify run, main checkout fast-forwarded, worktree removed, board item Done.

- [ ] **Step 1:** Push branch; mark PR #58 ready (or keep design+implementation in same PR per repo convention); ensure PR description links spec/plan/evidence summary and board item `PVTI_lAHOBJaMCc4BxleOzhWnLj4`.
- [ ] **Step 2:** Wait for CI on PR; fix/rerun failures without weakening tests; get review approval (if required).
- [ ] **Step 3:** Merge PR (merge commit, no force); watch Verify run on `main` to `success`.
- [ ] **Step 4:** Update main checkout ff-only, remove worktree `git worktree remove /var/lib/eblocker-vm/worktrees/developer-mode` (not `--force`), clean temp; update board item to `Done` with PR link and verification summary.
- [ ] **Step 5:** Report final status to the user with PR/merge/verify IDs, test counts, live verification result, evidence path, remaining limits/follow-ups.
