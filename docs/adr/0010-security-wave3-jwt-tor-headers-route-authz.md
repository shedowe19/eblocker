# ADR-0010: Persistent JWT key, Tor cookie auth, security headers and dashboard route authorization

* **Status:** Accepted — implemented in modernization branch
* **Date:** 2026-12-18
* **Related:** ADR-0008, ADR-0009; `JsonWebTokenHandler`, `TorController`, `SecurityHeaders`, `DashboardAuthorizationProcessor`, `EblockerHttpsServer`

## Context

The security audit left four follow-ups: JWT signing used a random
per-process secret (all tokens, including long-lived Squid error tokens,
became invalid on restart); Tor control used a static hashed password
literal in source and torrc; HTTP responses lacked Permissions-Policy,
HSTS and API-level headers, and Vue apps had no CSP; only a subset of
`dashboard.*` routes enforced device/user ownership.

## Decision

1. **Persistent JWT signing key:** `authentication.token.secret.path`
   (default `/opt/eblocker-icap/keys/jwt-signing.key`) stores a hex-encoded
   32-byte SecureRandom key created on first start with POSIX `0600`
   (atomic write). Existing valid keys are loaded, corrupt/short keys are
   rotated with a warning, and unwritable paths fall back to an in-memory
   key without failing startup. Tokens now survive restarts.
2. **Tor cookie authentication:** torrc templates use
   `CookieAuthentication 1`, `CookieAuthFile
   /run/tor-instances/eblocker/control.authcookie` and
   `CookieAuthFileGroupReadable 1`; the static `HashedControlPassword` and
   hardcoded password literal are removed. Baseconfig postinst adds `icapd`
   to Debian's `_tor-eblocker` group (the `tor@eblocker` instance user/group
   created by `tor-instance-create`). `TorController` reads the 32-byte
   cookie on each reconnect and sends `AUTHENTICATE "<hex>"`; missing/invalid
   cookies fail gracefully. Configurable via `tor.control.cookie.path`.
3. **Security headers:** shared `SecurityHeaders` adds
   `X-Content-Type-Options: nosniff`, `Referrer-Policy: same-origin`,
   `Permissions-Policy: geolocation=(), camera=(), microphone=(),
   payment=(), usb=()` to static and API responses, and
   `Strict-Transport-Security: max-age=31536000` only on secure Jetty
   requests. Vue-built `/setup/`, `/advice/` and `/controlbar/` paths receive a strict
   CSP (`default-src/script-src/connect-src 'self'`, self/data images/fonts,
   inline styles for Vue style bindings, `frame-src 'self' https:`,
   `frame-ancestors 'self'` for setup and `*` for embedded advice/controlbar).
   Remaining AngularJS paths (`settings`, `dashboard`) get no enforced CSP
   yet (would require unsafe-eval / inline compatibility work).
4. **Dashboard authorization:** routes with `{deviceId}` / `{userId}`
   placeholders are flagged `VERIFY_DEVICE_ID` / `VERIFY_USER_ID`
   (nine additional routes, with parameters renamed to `deviceId`/`userId`
   where needed). `DashboardAuthorizationProcessor` treats `"me"` as the
   requesting device, supports JSON-body `deviceId`/`userId` (preserving the
   body reader index and rejecting conflicting header/body values), and
   allows the assigned operating user of an already-verified device for
   combined routes. A route-metadata test guards the invariant.

## Consequences

* Sessions survive a service restart; review Squid-error token lifetime and
  rotation now that tokens persist across restarts (still no revocation
  list).
* Tor control depends on Debian's `tor@eblocker` runtime directory and
  `_tor-eblocker` group; verify on a packaged Bookworm device.
* Vue setup/advice run with CSP in production; real browser smoke tests
  should confirm no blocked assets/messages (Vite HTML contains no inline
  scripts).
* AngularJS SPAs still lack CSP and localStorage JWT handling until they are
  migrated.

## Verification / open items

* Backend suite: 2172 tests, 0 failures, 6 skipped (includes new tests for
  JWT persistence, Tor cookie auth, headers/CSP, route metadata).
* On-device: verify `_tor-eblocker` membership, `/run/tor-instances/eblocker/control.authcookie`
  readability and Tor control reconnect; verify `jwt-signing.key` mode/backup
  policy; browser smoke test CSP; review remaining dashboard profile/global
  routes noted in `SECURITY_AUDIT.md`.
