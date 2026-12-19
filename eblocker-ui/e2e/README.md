# Browser smoke / E2E suite

Playwright-based smoke and security/auth checks for the five Vue SPAs (`/setup/`,
`/advice/`, `/controlbar/`, `/dashboard/`, `/settings/`) and the APIs they use.
The suite uses `playwright-core` with a system Chromium/Chrome, so no browser is
downloaded. All checks are read-only and do not change device data, the admin
password, or the token revocation epoch.

## Commands

One command for the running Docker test device `eblocker-test-device` (enters
the container network namespace so loopback requests trust `X-Forwarded-For:
172.17.0.50`, uses `http://127.0.0.1:3000` / `https://eblocker.box:3443`, and
asserts the issued JWT `tv=2`):

```sh
cd eblocker-ui
npm run test:e2e:test-device
```

The test-device command requires `docker` and `nsenter`. It is equivalent to
`node e2e/run.mjs --netns-container eblocker-test-device --expected-tv 2`.

Against a directly reachable eBlocker (or the published test-device port
mappings when requests are attributed to the test device), the generic command
defaults to `http://localhost:13000` and SNI `https://eblocker.box:13443`
(resolved to `127.0.0.1` in Chromium). Override the targets with
`E2E_BASE_URL` / `E2E_HTTPS_URL` (and `E2E_XFF_DEVICE_IP` if needed):

```sh
cd eblocker-ui
npm run test:e2e
```

Note for the Docker test device: requests from the host to `localhost:13000`
arrive in the container from the Docker gateway IP, which the backend does not
trust for `X-Forwarded-For`, so device-specific pages must use the test-device
command (or another way to run inside the container network namespace).

If entering the network namespace manually instead, keep the same defaults:

```sh
PID=$(docker inspect -f '{{.State.Pid}}' eblocker-test-device)
nsenter -t "$PID" -n env \
  E2E_IN_NETNS=1 E2E_NETNS_CONTAINER=eblocker-test-device \
  E2E_XFF_DEVICE_IP=172.17.0.50 E2E_EXPECTED_TV=2 \
  npm run test:e2e
```

## Configuration

CLI options (`node e2e/run.mjs --help`) mirror these environment variables:

| Variable | Default | Purpose |
| --- | --- | --- |
| `E2E_BASE_URL` | `http://localhost:13000` (`http://127.0.0.1:3000` via test-device script) | HTTP base URL |
| `E2E_HTTPS_URL` | `https://eblocker.box:13443` (`https://eblocker.box:3443` via test-device script) | HTTPS base URL; uses `ignoreHTTPSErrors` and a Chromium host-resolver rule mapping `eblocker.box` to `127.0.0.1` (override IP with `E2E_HTTPS_CONNECT_IP`, or rules with `E2E_HOST_RESOLVER_RULES`) |
| `E2E_CHROMIUM_EXECUTABLE` | auto-detect `chromium`, `chromium-browser`, `google-chrome` or `/root/.local/bin/chrome-no-sandbox` | Chromium/Chrome executable; launch adds `--no-sandbox` |
| `E2E_XFF_DEVICE_IP` | unset (`172.17.0.50` via test-device script) | `X-Forwarded-For` sent by browser contexts and API requests |
| `E2E_EXPECTED_TV` | unset (`2` via test-device script) | Expected JWT revocation epoch claim |
| `E2E_DEVICE_NAME` | `Test Device` | Device name expected in the dashboard and admin devices list |
| `E2E_JWT_SIGNING_KEY_FILE` / `E2E_JWT_SIGNING_KEY` | unset | Optional HS256 signing key (hex) used to forge missing/stale-`tv` tokens. The test-device script reads `/opt/eblocker-icap/keys/jwt-signing.key` from the container via `docker exec` instead. |
| `E2E_NETNS_CONTAINER` | unset (`eblocker-test-device` via test-device script) | Docker container whose network namespace to join |

## Coverage

- All five SPAs over HTTP and HTTPS: HTTP 200, `<title>`/`document.title`,
  referenced JS/CSS assets return 200 with the right content type, meaningful
  rendered text, and no page errors, console errors, failed requests, or
  same-origin HTTP errors.
- Security headers: strict CSP (`script-src 'self'`, no unsafe-eval/unsafe-inline
  scripts, expected `frame-ancestors`), `X-Content-Type-Options: nosniff`,
  `Referrer-Policy: same-origin`, `Permissions-Policy`, `X-Frame-Options:
  SAMEORIGIN` on setup/dashboard/settings only, and HSTS only over HTTPS.
- Auth: `/api/token/DASHBOARD` claims/`tv`, dashboard user/VPN metadata
  narrowing, 401 for missing/invalid/stale-epoch tokens, unauthenticated admin
  API rejection, and token context boundaries for `CONSOLE`, `DASHBOARD` and
  `ADMINCONSOLE`.
- Admin console browser checks (`/settings/#!/home/license`,
  `/settings/#!/devices/list` with `Test Device`, `/settings/#!/filter` when
  `PRO` is licensed, `/settings/#!/system`, `/settings/#!/system/status`, with
  the `/settings/` document security headers checked and no browser errors). A
  one-time release-notes splash is dismissed via its OK button (no backend state
  is changed). These checks are skipped with a printed reason when no
  license/product info is active, the activation wizard is still required, or an
  admin password is enabled; rerun `npm run test:e2e:test-device` after license
  activation.
