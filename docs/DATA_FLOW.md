# Data Flow and Privacy Inventory

This document inventories external network destinations, data sent to them,
and data stored by eBlocker. It is intended for privacy reviews, support,
and security assessments.

**Legend**

* **[verified]** — observed directly in code/configuration/scripts in this
  repository.
* **[inferred]** — implied by code/structure or external component behavior
  but not fully observable in this checkout (e.g. CoreDNS, Squid fork,
  backend server-side behavior, list download URLs).
* **Code references** use paths relative to the repository root; line
  numbers are intentionally omitted to stay stable.

No secret values (passwords, tokens, private keys) are reproduced in this
document.

**Default mode (final integration):** `registration.cloud.enabled=false` is
the default. A fresh or reset device is provisioned locally with `FAMLFT`
(`OK_UNREGISTERED`, `localMode=true`) and does **not** call
`my.eblocker.org`, `api.eblocker.org` or `apt.eblocker.org` for
registration, TOS, product info, availability, license upgrade/upsell/
revocation or license-certificate checks. The cloud entries below remain
reachable only with explicit cloud opt-in (`registration.cloud.enabled=true`)
or for the unrelated cloud features noted separately (eBlocker Mobile,
DynDNS, Doctor/donation links). Package updates in local/test environments
use the self-hosted signed APT repository described in
[APT_SERVER.md](APT_SERVER.md) (no license client certificate).

## 1. Summary of external destinations

| Destination | Trigger | Data / purpose | Evidence |
| --- | --- | --- | --- |
| `https://my.eblocker.org` | **Cloud opt-in only** (`registration.cloud.enabled=true`): activation/registration, TOS fetch, product info refresh, license-server availability check. **Not called in default local mode.** | `/api/register`, `/api/tos`, `/api/register/{deviceId}/product`; account email, device name, license key, device ID, serial number, device/license certificates, TOS version, language, eBlocker OS version, client-cert auth. Local mode returns static local TOS/local `FAMLFT` and never invokes `DeviceRegistrationClient`. | **[verified]** `DeviceRegistrationClient.java`, `LocalLicenseService.java`, `RegistrationService.java`, `configuration.properties` (`registration.cloud.enabled=false`, `baseurl.my`, `registration.*.url.path`) |
| `https://api.eblocker.org` | **Cloud opt-in only** for license upgrade check, upsell info, license state/product. **Always unchanged cloud features** for eBlocker Mobile port/DNS checks and DynDNS IP update. | `/api/device`, `/api/device/{deviceId}/upgrade`, `/api/device/{deviceId}/upsellInfo/{feature}`, `/api/mobile/tests`, `/api/mobile/dns`, `/api/dyndns/ip/{deviceId}`; device ID/cert auth; for mobile checks a protocol/port/secret and result polling; for DynDNS the device's current public IP (as seen by server). Local mode skips upgrade/upsell calls. | **[verified]** `DeviceRegistrationClient.java`, `DeviceRegistrationLicenseStateImpl.java`, `DynDnsService.java`, `MobileConnectionCheckTask.java`, `AutomaticUpdater.java`, `ProductMigrationService.java` |
| `https://apt.eblocker.org` | **Cloud opt-in only** (`apt.eblocker.org` repo + license-certificate state check). Dev/test default uses the self-hosted signed APT server (HTTPS/apt.eblocker.org not contacted in local mode). | Cloud opt-in: client-certificate authenticated package repo (`eblocker`, `eblocker-lists`, base repos configured by `eblocker-bootstrap`); `/check` detects revoked/expired license cert. Local mode skips `/check` and update scripts tolerate missing `license.{cert,key}`. | **[verified]** `eblocker-bootstrap/src/main/setup/etc/apt/*`, `DeviceRegistrationLicenseStateImpl.java`, `install-eblocker-updates.sh`, `updates-check.sh`, `updates-download.sh`, `docs/APT_SERVER.md` |
| `controlbar.eblocker.org` (fallback IP `139.59.206.208`) | Periodic DNS resolution (7 s initial then every 86400 s; retry every 60 s on failure), control-bar asset/endpoint requests, connection test | Backend resolves host to IPv4 and creates a network alias/route; page toolbar injection references `@EBLOCKER_CONTROL_BAR_URL@` (browser loads control-bar icon/overlay assets and API endpoints from this host); dashboard connection test requests `http://controlbar.eblocker.org/api/check/route`. Browser sends normal HTTP request metadata (IP, User-Agent, referrer depending on browser policy/headers). | **[verified]** `ControlBarAliasUpdater.java`, `configuration.properties` (`network.control.bar.*`), `controlbar-inlay.xhtml`, `ConnectionTestService.js`, `squid.static` (ACL `controlbar`) |
| `http://setup.eblocker.org/` | User/browser opens setup site; setup requests `/en/`, `/de/`, `/en/index.html`, `/de/index.html` redirected locally; toolbar injection on setup URL; connection tests | Backend redirects unregistered devices' setup-page requests to local IP `/setup/#!/<lang>`; if registered, redirects to dashboard (`dnsService.isEnabled()` → `http://eblocker.box`, else local dashboard). Connection tests from the browser to `http(s)://setup.eblocker.org/_check_/routing` and `http://setup.eblocker.org/_check_/pattern-blocker` expect HTTP 204. No backend payload. | **[verified]** `RedirectFromSetupPageProcessor.java`, `InsertToolbarProcessor.java`, `BaseURLs.java`, `configuration.properties`, `ConnectionTestService.js` |
| `eblocker.org`, `ipv4.eblocker.org`, `ipv6.eblocker.org`, `dnscheck.eblocker.org`, `ads.domainblockercheck.eblocker.org`, `tracker.domainblockercheck.eblocker.org` | Doctor diagnosis; dashboard connection tests; UI links | Doctor: ICMP ping `ipv4.eblocker.org`/`ipv6.eblocker.org`, DNS resolution of `eblocker.org`, block-status checks for `eblocker.org`. Browser connection tests: `http://ipv6.eblocker.org/_check_/routing`, `http://ads.domainblockercheck.eblocker.org/_check_/domain-blocker`, `http://tracker.domainblockercheck.eblocker.org/_check_/domain-blocker`, `http://dnscheck.eblocker.org/api/check/route`; UI links to `https://eblocker.org/doctor/<tag>`. | **[verified]** `DoctorService.java`, `ConnectionTestService.js`, `diagnosis-table.template.html` |
| `www.google.com`, `www.youtube.com`, `www.facebook.com`, `www.baidu.com`, `en.wikipedia.org`, `www.yahoo.com`, `www.amazon.com`; ping targets `eblocker.org`, `8.8.8.8`, `8.8.4.4`, `www.microsoft.com`, `1.1.1.1`, `1.0.0.1`, `208.67.222.222`, `208.67.220.220` | **Cloud opt-in only** while device is unregistered (`RegistrationState.NEW`) and license server is unreachable/unverified; skipped in default local mode (`RegistrationServiceAvailabilityCheck` no-ops, reports unavailable) | `RegistrationServiceAvailabilityCheck` calls `getTosContainer`; on failure pings configured hosts (3 packets, 3 s) and HTTP-GETs configured URLs to distinguish "no Internet" from "license service gone"; used to allow fallback license. | **[verified]** `RegistrationServiceAvailabilityCheck.java`, `configuration.properties` (`registration.availabilityCheck.*`, `registration.cloud.enabled=false`) |
| Default DNS `1.1.1.1`, `9.9.9.9`; DHCP-learned resolvers; Tor `127.0.0.1:9053`; VPN-pushed resolvers | DNS resolution when eBlocker DNS/custom resolvers active, DHCP mode, Tor devices, VPN clients | Standard DNS queries (domain names, client IPs) to configured resolvers; resolver selection can be per-device (custom/DHCP/Tor/VPN). | **[verified config/code]** `configuration.properties`, `EblockerDnsServer.java`; CoreDNS query behavior **[inferred]** (separate `eblocker-coredns` repo) |
| Tor network | Device or DNS configured for Tor anonymization; local `TOR_PROBE` `tor_transport` | Traffic and DNS queries routed through Tor (`TransPort 12346`, `DNSPort 9053`); exit nodes may be restricted by country. Tor also listens on loopback-only, unauthenticated `HTTPTunnelPort 127.0.0.1:12347` (local Tor HTTP CONNECT proxy; not reachable from LAN/WAN) used only by the local loopback `tor_transport` probe (no external ICAP client, no payload). | **[verified config/scripts]** `torrc.template`, `EblockerDnsServer.java`, `TableGeneratorIp4/6`, `TorTcpEgressProbeService.java`; actual Tor behavior **[inferred]** (Tor project) |
| User-configured OpenVPN provider | Anonymization VPN profile connected for a device | VPN tunnel traffic and DNS via provider; provider endpoints from profile files; keepalive ping to `eblocker.org` (default `vpn.keepalive.ping.target`) or OpenVPN remote per config. | **[verified config/scripts]** `configuration.properties`, `openvpn_up/down`, `OpenVpnClient.java`; external provider behavior **[inferred]** |
| CA OCSP/CRL responders | `certvalidator` validating upstream TLS certificates during HTTPS bump | HTTP GET to CRL distribution points / OCSP URLs named in certificates (with caching); exposes validator's IP and requested certificate serial/issuer to responder. Target hardening restricts URLs to HTTP(S) resolving to public addresses only, disables redirects, and caps response size. | **[verified]** `CrlCache.java`, `OcspCache.java`, `UrlSecurityPolicy.java`, `BoundedStreams.java`; exact external URLs are certificate-dependent |
| `https://www.virustotal.com/api/v3/files/{sha256}` | **Opt-in only** when an API key is configured (preferred: key saved in HTTPS Shield > Download Protection via admin UI and stored in Redis under `https_shield_virustotal_api_key`; fallback in order: system property `eblocker.httpsShield.virustotal.apiKey`, environment `EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_API_KEY`, or key file default `/opt/eblocker-icap/keys/virustotal.key`) and HTTPS download protection scans a buffered non-HTML download candidate that was not already blocked locally | HTTP GET by SHA-256 hash (no file upload, 404 treated as unavailable) with `x-apikey` header; exposes eBlocker's IP, request timing and the hash of the downloaded content to VirusTotal. 4 s timeout, 4 requests/min default, in-memory cache (cleared when the effective key changes); errors/timeouts/rate-limit fail open. UI key changes apply dynamically via the `FeatureService` reload without restarting `icapd`; configuration backups include the UI key encrypted (restore without decryption password skips it with a warning). The admin API returns only `{configured, source}` and never the key. | **[verified]** `HttpsShieldVirusTotalScanner.java`, `HttpsShieldVirusTotalKeyResolver.java`, `HttpsShieldDownloadProtectionResponseProcessor.java` |
| User-defined filter list URLs (external blockers); eblocker-lists source URLs during list package build | User configures a blocker download URL (`UpdateTask`); list package build | HTTP GET of external filter list; appliance exposes IP/User-Agent to URL host. Built-in list URLs are defined in `eblocker-lists`, not in this repo. | **[verified code path]** `UpdateTask.java`, `HttpClient.java`; concrete default list URLs **[inferred]** from `eblocker-lists` resources |
| `eblocker.org/...` documentation/release-notes links; `mailto:appfeedback@eblocker.org`, `support@eblocker.com` | User clicks UI links/help | Browser navigation or email client; no automatic backend request. | **[verified UI strings]** locale files, help templates |
| `https://eblocker.org/docs/the-eblocker-tor-network-feature/`, `https://www.torproject.org/...`, `https://eblocker.org/docs/easylist-format`, `https://eblocker.org/docs/https`, `https://eblocker.org/docs/release-notes-4-1/`, `https://eBlocker.org/en/privacy-check/` (and `/de/`) | User clicks help links / privacy check button | Browser navigation; target sees user's IP (possibly Tor exit). | **[verified UI strings]** locale files |
| Local network only: ARP/DHCP/IPv6 ND, mDNS/Zeroconf, SSDP/UPnP, DHCP server/client, OpenVPN server | Network discovery, device tracking, eBlocker Mobile port mapping, local clients | ARP/DHCP packets, mDNS service `eBlocker Admin Console`, UPnP discovery/port mapping for eBlocker Mobile; OpenVPN UDP 1194 and `tun33` subnet `10.8.0.0/24`. | **[verified]** `BackgroundServices.java`, `UpnpManagementService`, `openvpn-server.conf`, `configuration.properties`; external tools via Redis channels |

## 2. Registration, license and TOS (local default; cloud opt-in endpoints)

### Local license mode (default) **[verified]**

With `registration.cloud.enabled=false` (shipped default), `LocalLicenseService`
and `DeviceRegistrationControllerImpl` provision a `NEW` device locally to
`OK_UNREGISTERED` + `ProductInfo` `FAMLFT` (`WOL, BAS, PRO, FAM`), set
`setupRequired=false` and never instantiate/call `DeviceRegistrationClient`
for registration, TOS, product info, upgrade, upsell, availability or license
revocation. `RegistrationService.getTosContainer()` returns a static local
TOS (`version=local`, EN/DE text) and `DeviceRegistrationLicenseStateImpl.checkCertificate()`
returns `OK` without curl. `license.{cert,key}` are not required or created.
The endpoints below are used only when an operator opts into cloud
registration (`registration.cloud.enabled=true`).

### Trigger points (cloud opt-in) **[verified]**

* **Activation** (`POST /api/adminconsole/registration`): user supplies
  email, license key, device name, optional serial number, TOS confirmation
  and TOS version. `DeviceRegistrationProperties.generateRequest(...)`
  packages:
  `emailAddress`, `deviceName`, `licenseKey`, `deviceId` (once known),
  `serialNumber`, `encodedDeviceCertificate`,
  `encodedLicenseCertificate`, `confirmed`, `tosVersion`.
  `DeviceRegistrationClient.post` adds headers `Accept-Language`
  (`SettingsService` locale), `X-eBlockerOS-Version` (`project.version`),
  and `X-SSL-Client-Serial` / `X-eblocker-device-id` when known.
  License-server endpoint: `https://my.eblocker.org/api/register`.
  TLS uses the embedded `prod-ca` truststore; calls authenticated with the
  device certificate/key once registered.
* **TOS**: `GET https://my.eblocker.org/api/tos`.
* **Product info refresh**: `GET https://my.eblocker.org/api/register/{deviceId}/product`.
  Called while registration status is not `NEW` to populate
  `ProductInfo:0`.
* **License upgrade check**: `GET/POST https://api.eblocker.org/api/device/{deviceId}/upgrade`
  via `RegistrationService.checkAndExecuteUpgrade()` (invoked during
  update flow and automatic updater); response may update license/product
  data.
* **Upsell info**: `GET https://api.eblocker.org/api/device/{deviceId}/upsellInfo/{feature}`
  when user opens relevant UI (`ProductMigrationService`).
* **License certificate state**: `curl --cert license.cert --key license.key --cacert eblocker-truststore.pem https://apt.eblocker.org/check`
  (`DeviceRegistrationLicenseStateImpl`, max 3 s); HTTP 403 ⇒
  `RegistrationState.INVALID`, otherwise assumed `OK` (defensive approach).
* **Local license / fallback:** in default local mode the device
  auto-provisions `FAMLFT` (`WOL, BAS, PRO, FAM`) as `OK_UNREGISTERED` with
  `localMode=true` and no license-server provisioning. In explicit cloud
  opt-in mode, choosing fallback while
  `RegistrationServiceAvailabilityCheck.isRegistrationAvailable()` is false
  still stores the same `FAMLFT` locally.

### What is stored/derived **[verified]**

* `/opt/eblocker-icap/registration/registration.properties` stores
  registration state, IDs, device/license credentials (Base64 JKS,
  protected with system key), TOS version, timestamps, email of
  registrant, device name.
* Cloud opt-in only: `/opt/eblocker-icap/keys/license.{key,cert}` and
  `network/eblocker-truststore.pem` are written for cloud apt/curl use; in
  default local mode they are not required or created (update scripts guard
  their chown). `systemkey.properties` stores the per-device master key.
* Redis `ProductInfo:0`, customer info (`CustomerInfo`), reminders.
* Config default truststore resource is `classpath:prod-ca/eblocker-truststore.jks`;
  test tooling uses `default-ca` and `stage-ca` truststores exist in
  resources.

### Inferred data

* The license server (and any intermediate proxy) can observe source IP
  address, request timing, TLS client certificate/headers, and standard
  HTTP metadata. Server-side retention/logging is outside this repository
  **[inferred]**.

## 3. eBlocker Mobile checks and DynDNS (api.eblocker.org)

* **Mobile connection check** (`MobileConnectionCheckTask`,
  `MobileConnectionCheckService`): when setting up eBlocker Mobile, the
  eBlocker asks the license server to probe its mapped public UDP/TCP port.
  It posts `MobileConnectionCheck` with protocol (`UDP`/`TCP`), port,
  random secret, device certificate auth to
  `https://api.eblocker.org/api/mobile/tests`, then polls
  `/api/mobile/tests/{id}` for up to 3 tries × 1 s interval. The server
  observes the eBlocker's public IP/port and returns the probe result
  **[verified code; server-side probe implementation inferred]**.
* **Mobile DNS check** (`MobileDnsCheckService`): posts a hostname to
  `https://api.eblocker.org/api/mobile/dns` to verify the eBlocker's public
  DynDNS name resolves to the expected public IP **[verified code]**.
* **DynDNS** (`DynDnsService`, `DynDnsUpdateScheduler`): only when eBlocker
  Mobile uses eBlocker DynDNS and feature is enabled; every 300 s
  (`executor.dynDnsUpdate.fixedRate`) after 25 s initial delay, posts to
  `https://api.eblocker.org/api/dyndns/ip/{deviceId}` with empty body and
  device cert auth. Server returns `DynDnsEntry {hostname, ipAddress}`,
  saved in Redis `DynDnsConfig`; licensing server sees the device's public
  IP and device ID. The `eblocker-dyndns` CoreDNS plugin answers queries
  for that hostname from Redis (`eblocker-dyndns` README, separate repo).

## 4. Package updates: local signed APT server (dev/test default) and `apt.eblocker.org` (cloud opt-in)

* **Local signed APT server (this workspace/dev/test):** `tools/apt-server/`
  publishes all built `.deb`s into `/var/lib/eblocker-apt/repo` (signed
  `InRelease`/`Release.gpg`, RSA-4096 key `28196AD226A85F18512B06D26C9CD2931A932182`)
  served by container `eblocker-apt-server` on host `127.0.0.1:18090`
  (`http://10.0.2.2:18090/eblocker` from QEMU guests). Clients verify
  `InRelease` with `gpgv` via `configure-client.sh` and configure
  `signed-by=/etc/apt/keyrings/eblocker-apt.gpg`; no license client
  certificate is needed. Package metadata control `Version` equals filename
  version (published snapshot: final 4.6.14 hotfix build
  `4.6.14.20261231111111` and APT snapshot `v4.6.14`; 4.7.0 release
  preparation builds no packages in prep and published snapshot remains
  `v4.6.14`; previous 4.6.13 build
  `4.6.13.20261231095159` and APT snapshot `v4.6.13`; historical 4.6.12
  build `4.6.12.20261231064930`; previous 4.6.11 build
  `4.6.11.20261231043649`; previous 4.6.10 build
  `4.6.10.20261230164612`) and
  `publish.sh`
  rejects mismatches. See
  [APT_SERVER.md](APT_SERVER.md). Evidence: `evidence/final-all/`,
  `evidence/apt-server/`.
* **Cloud opt-in (`apt.eblocker.org`):** `eblocker-bootstrap` can configure
  client-cert authenticated repositories (`aptHost=apt.eblocker.org`);
  `Apt::https` uses `license.cert`/`license.key`; this path is not used by
  default local mode.
* `eblocker-bootstrap` configures `/etc/apt/sources.list.d/`:
  `deb https://${aptHost}/eblocker ${aptDistribution} main`,
  `deb https://${aptHost}/eblocker-lists ${aptDistribution} main`,
  and a base-system repo; default `aptHost=apt.eblocker.org`,
  `aptDistribution=bookworm` (stage/test profiles use
  `apt.stage.eblocker.org`/`apt.test.eblocker.org` per bootstrap POM).
  `Apt::https` uses client cert `/opt/eblocker-icap/keys/license.cert` and
  key `/opt/eblocker-icap/keys/license.key` and the eBlocker truststore;
  apt verifies repository signatures via trusted GPG keys
  (`apt/trusted.gpg.d/eblocker.gpg` etc.).
* Update scripts run `apt-get update` and `dist-upgrade`; download-only mode
  exists; `eblocker-lists` may be pinned/unpinned by license feature `PRO`
  (`pin-eblocker-lists` moves `/etc/apt/preferences.d/01-eblocker-lists`
  from tmp). `apt` contacts the configured repo host(s) and exposes the
  appliance's public IP and client certificate identity. **[verified]**
* `https://apt.eblocker.org/check` is contacted by `DeviceRegistrationLicenseStateImpl`
  using `curl` with the license client cert to detect revocation
  (`--max-time 3`) **only in cloud opt-in mode**; local mode returns `OK`
  immediately without curl. **[verified]**

## 5. Control bar host and setup redirect

* **Control bar alias** (`ControlBarAliasUpdater`): resolves
  `controlbar.eblocker.org` (initial delay 7 s, regular period 86400 s). On
  failure it adds a fallback network alias with IP `139.59.206.208` (when
  no alias exists yet) and retries every 60 s. Squid has an ACL `controlbar
  dstdomain controlbar.eblocker.org` that bypasses ICAP processing for this
  destination. The injected control bar HTML references
  `@EBLOCKER_CONTROL_BAR_URL@` for icons/overlay (filled by
  `InsertToolbarProcessor`/`SetBaseUrlProcessor`); browsers then fetch
  assets and API calls from `controlbar.eblocker.org`, and the dashboard
  connection test calls `http://controlbar.eblocker.org/api/check/route`.
  What the host serves/records is outside this repository **[inferred]**.
* **Controlbar blocked-request details (local, PR #48; no backend change):**
  the Controlbar fetches `/api/filter/blockedTrackings/{contextId}` and
  `/api/filter/blockedAds/{contextId}`. `PageContext` records the full
  request URL (`transaction.getUrl()`) for blocked trackers/ads in memory,
  and `FilterControllerImpl` returns those URLs as JSON string arrays.
  `FilterService.processUrls()` groups them by domain into
  `{ url, countBlocked, urls: string[] }` (`countBlocked = urls.length`,
  full path/query/fragment kept; empty/malformed entries skipped), and the
  Tracker/Ads menu rows expand to show the exact URLs with accessible
  buttons/keyboard support and dark/light styling. PR #49 (UI-only) formats
  these URLs in `blockedUrlFormat.ts`/`BlockedUrlParams.vue`: origin/path
  prominent, parameter rows and fragments separate, URL decoding per
  component/parameter, nested URL-encoded values such as `ddforward` decoded
  up to two levels, values over 120 characters shortened with the full masked
  value in `title`, and sensitive parameter names, JWT-like values, long
  hex/Base64 tokens, path tokens, credentials and fragments masked as `••••`
  before rendering. Raw URLs/tokens are not placed in the DOM, `title` or
  `aria`; no new i18n keys. This is UI-only: no backend/API change, no
  additional egress and no new persistence.
* **Setup redirect** (`RedirectFromSetupPageProcessor`): requests whose URL
  starts with `http://setup.eblocker.org/` and path `/en/`, `/de/`,
  `/en/index.html`, `/de/index.html` are redirected by ICAP:
  * unregistered (`RegistrationState.NEW`): to
    `http://<eBlocker-IP>/setup/#!/<lang>`;
  * registered with DNS server enabled: to `http://eblocker.box`;
  * registered otherwise: to `http://<eBlocker-IP>/dashboard`.
  The `setup.eblocker.org` domain is also used for browser connection-test
  endpoints `_check_/routing` and `_check_/pattern-blocker`; those requests
  reach the local ICAP server (`RedirectFromSetupPageProcessor` responds
  204 to `/_check_/routing`) and do not need upstream eBlockers servers.
  **[verified]** Requests to other paths on `setup.eblocker.org` may be
  allowed upstream unless blocked by lists; the site is external.

## 6. Doctor and connection tests (eblocker.org domains)

**Doctor** (`DoctorService.runDiagnosis`) runs when the user opens Doctor:

* ICMP ping (`ping -c 1`, 5 s timeout) to `ipv4.eblocker.org`; for IPv6,
  when a global IPv6 address exists, `ping6 ipv6.eblocker.org`.
* DNS lookup (`InetAddress.getByName`) of `eblocker.org`.
* Domain-blocking check for `eblocker.org` locally.
* No HTTP calls to eblocker.org from the backend; the UI links to
  `https://eblocker.org/doctor/<tag>` for "more info" (browser click only).
  **[verified]**

**Dashboard connection test** (`ConnectionTestService.js`, user-triggered;
uses browser directly with 10 s timeout, no auth header):

| Test | URL | Expected |
| --- | --- | --- |
| pattern blocker | `http://setup.eblocker.org/_check_/pattern-blocker` | 204 (blocked locally by ICAP/rule) |
| HTTP routing | `http://setup.eblocker.org/_check_/routing` | 204 (local ICAP response) |
| HTTPS routing | `https://setup.eblocker.org/_check_/routing` | 204 (SNI/TLS handled locally) |
| ads domain blocker | `http://ads.domainblockercheck.eblocker.org/_check_/domain-blocker` | 200 (blocked by DNS/domain blocker to eBlocker's block response) |
| tracker domain blocker | `http://tracker.domainblockercheck.eblocker.org/_check_/domain-blocker` | 200 |
| routing | `http://controlbar.eblocker.org/api/check/route` | 204 |
| DNS firewall | `http://dnscheck.eblocker.org/api/check/route` | 204 |
| IPv6 routing | `http://ipv6.eblocker.org/_check_/routing` | 204 |

Because tests are made from the browser, the target hosts (or local
blocking responders) see the client's source IP and normal HTTP metadata;
successful local blocking tests may never leave the eBlocker. **[verified
test URLs; network path/response source inferred]**

## 7. Captive portal check endpoints (intercepted locally)

If the feature "Google Captive Portal Redirector"
(`google_CPC_responder_enabled`, default `true`) is enabled,
`CaptivePortalCheckProcessor` answers these URLs locally inside ICAP
instead of forwarding:

* `http://clients3.google.com/generate_204`
* `http://connectivitycheck.gstatic.com/generate_204`
* `http://play.googleapis.com/generate_204`
* `http://captive.apple.com/hotspot-detect.html`
* `http://www.apple.com/library/test/success.html`
* `http://www.msftconnecttest.com/connecttest.txt`
* `http://ipv6.msftconnecttest.com/connecttest.txt`
* `http://www.msftncsi.com/ncsi.txt`
* `http://detectportal.firefox.com/canonical.html` (meta refresh to
  `https://support.mozilla.org/kb/captive-portal`, not fetched by backend)
* `http://detectportal.firefox.com/success.txt?ipv4`,
  `?ipv6`
* `http://connectivity-check.ubuntu.com/`

If the feature is disabled, these requests are passed through normally to
the upstream hosts (the OS/browser then contacts them directly). Responses
are not processed/injected. **[verified]**

## 8. Certificate validator egress

`certificate-validator` validates upstream TLS certificates for Squid when
HTTPS bumping. On the IPv6 MAC-redirect port 3132, `squid.ssl.template` uses
`acl ipv4clients src ipv4` (only direct IPv4 connections are spliced), so IPv6
clients reach the default `ssl_bump bump`, pass ICAP and are validated here
(legacy `0.0.0.0/0` was treated by Squid as all incl. IPv6 and bypassed TLS
inspection; fixed in 4.5.1). `CrlCache.downloadCrl` and `OcspCache` perform HTTP(S)
requests (`HttpURLConnection`) to CRL distribution points and OCSP
responders referenced by the certificates being validated. Target hardening
(`UrlSecurityPolicy`, `DefaultHttpUrlConnectionBuilder`): only `http(s)` URLs
whose host resolves exclusively to public addresses are fetched (private/
loopback/link-local/unique-local/multicast rejected; automatic redirects
disabled). Since 4.6.5 all validated addresses are tried with **IPv4 first**
(no fallback to unvalidated addresses), each attempt rewrites the URL to the
validated IP literal while preserving the original `Host` header and HTTPS
SNI/endpoint identification, and TLS/hostname errors fail fast; this lets a
transient `Network is unreachable` on one address family succeed via another
validated address. `certvalidator.service` starts `After=`/`Wants=`
`eblocker-coredns.service` so local DNS is available at boot. CRL responses
are capped at 16 MiB and OCSP at 1 MiB (`BoundedStreams`). A JVM system
property
`certificate.validator.ocsp.allowPrivate=true` (default `false`) allows
private addresses for tests/exceptional setups. Successful results are
cached (`crl.cache`, `ocsp.cache` under `/var/cache/certvalidator`; max ages
360 min CRL, 86400 s OCSP success, 60 s error), keyed by the full validated
certificate chain. Intermediate CAs are read locally from
`/opt/eblocker-lists/lists/intermediate.pem` (refresh 60 s) — no network
fetch observed in this repo for that file. **[verified code; concrete
responder domains depend on visited websites; private OCSP/CRL endpoints are
blocked by default]**

### QUIC/HTTP3 MITM and tunnel egress (`eblocker-quic-proxy`, UDP 3140) **[verified by unit/E2E tests]**

SSL-enabled devices' QUIC traffic to UDP/443 is NAT-redirected to the local
`eblocker-quic-proxy` (UDP `:3140`), which terminates HTTP/3 and honors the
same device/session mapping through ICAP REQMOD/RESPMOD against
`127.0.0.1:1344`. Upstream connections (TCP/443 TLS for normal HTTP/2 or
HTTP/1.1 requests and WebSocket/HTTP1.1 upgrade bridges; **UDP/443 QUIC with
`webtransport-go`** for WebTransport sessions) go directly from the appliance
to the visited origin, exposing the appliance's public IP and the original
request metadata exactly like Squid-bumped HTTPS.

* **WebSocket/WebTransport Extended CONNECT:** request URL/host/headers pass
  through ICAP REQMOD and the handshake response through ICAP RESPMOD; allowed
  tunnels (WebSocket TLS/HTTP1.1 bridge, WebTransport bidi/uni streams and
  datagrams, bounded by `-max-tunnel-streams` 64, `-max-tunnel-datagram-size`
  1200 and `-tunnel-idle-timeout` 2m) then carry payload end-to-end without
  content inspection. Unchanged empty CONNECT/HTTP-200 upgrade handshakes
  return `204 No Content` from `eblocker-icapserver`; an ICAP `200` RESPMOD
  response is accepted as unchanged only when status, body and all
  end-to-end headers exactly match the submitted handshake (ignoring the
  normalized `Content-Length`), while any deviation remains a fail-closed
  policy replacement. Normal client/peer tunnel closes and deadlines are not
  logged as errors. Generic `CONNECT`/MASQUE is rejected with `405` before
  ICAP/upstream.
* **0-RTT:** `Allow0RTT=true`; requests arriving before handshake completion
  are rejected with `425 Too Early` without contacting ICAP or the upstream.
* **ECH:** server-side ECH keys are generated/cached locally per outer SNI
  (LRU 256, TTL 1 h; never logged); unknown origin ECH configs receive a
  `retry_configs` rejection and the inner SNI is terminated after retry.
  Legacy ECH and SNI-less ClientHello are rejected with rate-limited
  category-only logging; no request data is logged.
* **Fail-closed:** ICAP errors return `502`, host/SNI mismatches
  `421`/`400`; `UpstreamTlsForwarderProcessor` skips `CONNECT` so the local
  TLS forwarder never dials tunnels.

## 9. External filter lists and Tor/VPN

* **Provided lists**: compiled/loaded from `/opt/eblocker-lists/lists/`
  (package updated via `apt.eblocker.org`); the list sources are built and
  downloaded in the `eblocker-lists` repository (`mvn -Pupdate-lists`).
  The appliance itself does not fetch those source URLs during normal
  runtime except through apt updates. Concrete upstream list providers are
  defined in `eblocker-lists` resources (e.g. EasyList/EasyPrivacy,
  squidblacklist.org, DuckDuckGo Tracker Radar); not enumerated here
  because that repository is the source of truth. **[verified local load
  paths; upstream list URLs inferred from eblocker-lists README]**
* **User-defined blockers** (`UpdateTask`, `ExternalDefinition`): if a
  user adds a blocker with a download URL, the backend's `HttpClient`
  performs a plain HTTP(S) GET (no custom User-Agent set, default Apache
  HttpClient behavior) on creation and on scheduled updates
  (`BlockerUpdateScheduler`), saving the content under the blocker's file
  path. The target host sees the appliance IP and request metadata.
  **[verified]**
* **Tor**: when enabled for device/DNS, traffic goes through Tor guard/
  middle/exit relays; eBlocker configures exit-node countries via control
  port 9051. No direct backend Telemetry. Tor's loopback-only, unauthenticated
  `HTTPTunnelPort 127.0.0.1:12347` (`torrc.template`) is a local Tor HTTP
  CONNECT listener used only by the local loopback `TOR_PROBE`
  `tor_transport` probe (`ipv4.eblocker.org:443` CONNECT, no payload, no
  external ICAP client); it adds no LAN/WAN listener or external destination
  beyond Tor. **[verified config; Tor protocol behavior inferred]**
* **OpenVPN client (anonymization)**: connection to user-provided VPN
  provider profile endpoints; all traffic of assigned devices routed via
  tunnel (policy routing tables offset 100). Keepalive ping target defaults
  to `eblocker.org` via `vpn.keepalive.ping.target` (`openvpn_up`/status).
  Providers see the appliance's public IP and VPN credentials. **[verified
  config/scripts; provider behavior inferred]**
* **eBlocker Mobile (OpenVPN server)**: listens UDP 1194 on the public
  interface via router port forwarding; clients connect from outside;
  optional port forwarding via UPnP on the local router; optional eBlocker
  DynDNS. Does not call out to eBlocker services except the DynDNS/mobile
  checks in §3. **[verified]**

## 10. Data stored by eBlocker

### Redis (local)

Stored entities include **[verified via data sources/migrations]**:

* **Devices**: MAC, IP address(es), name, vendor, online/last-seen,
  enabled/paused, filter/SSL/recording settings, assigned/operating user,
  anonymization/Tor/VPN profile choice, mobile settings, static IPs.
* **Users/profiles**: display name, role (`PARENT`, `CHILD`, `OTHER`),
  birthday, hashed PIN, associated parental-control profile, white/black
  list exceptions, dashboard layout; `consolePassword` (salted PBKDF2 hash);
  password-reset token (short-lived).
* **Parental control**: profiles (time restrictions, usage limits,
  content categories), filter metadata.
* **Filters/blockers**: app modules (trusted apps/domains), filter store
  configurations, external blocker definitions, custom lists, filter and
  DNS statistics, recorded domains (`recorded_domains:<deviceId>:<ts>`),
  blocked-domain log, failed TLS connection entries.
* **Network**: `gateway`, `networkState`, DHCP range/lease settings,
  `DnsServerConfig` (including `localDnsZones`), `EblockerDnsServerState`,
  DNS stats, local names, aggregated local-zone counters
  (`dns_localzone_stats:<zone>` with hits/errors/latency/last error only;
  no query names, client addresses or device names), firewall/network state.
* **License/registration**: `ProductInfo:0`, customer info, reminder
  settings, DynDNS config, OpenVPN server settings and client profiles/
  states.
* **System**: events (`events`, `event_last_seen`), message-center
  containers and per-device display settings, splash/reminder flags,
  anonymous/feature settings.
* **Session/transaction caches**: page context, sessions, transaction
  recorder data (transient in-memory/Redis depending on component).

Redis persistence is `dump.rdb`, with rotated `dump.rdb.N` backups under
`/var/lib/redis` (5 kept). Snapshot directory is configurable
(`redis.snapshot.directory`). All of this data remains on the appliance
unless exported via backup/diagnostics.

### Files

* `/opt/eblocker-icap/registration/registration.properties` — device
  identity, license credentials (protected with system key), registrant
  email/name.
* `/opt/eblocker-icap/keys/` — system key, license cert/key, eBlocker SSL
  CA/server keys and certs, eBlocker Mobile CA and client keys/certs
  (top-level directory 0750 `icapd:proxy`, `ssl/` 2750 setgid, `mobile/` 0700, secret files 0600).
* `/opt/eblocker-icap/conf/filter/*.json.enc` — cached pattern filter
  stores (encrypted naming); `/opt/eblocker-icap/conf/customercreated/` —
  custom parental-control lists; `/opt/eblocker-icap/conf/easylist/` —
  content filter list.
* `/var/cache/eblocker-icap/domainblacklist/` — compiled domain filter
  caches; `/var/cache/eblocker-icap/stats.db` — MapDB stats.
* `/opt/eblocker-icap/network/` — generated network config/ACL files,
  OpenVPN profiles (may contain VPN credentials), `resolv.conf`,
  `interfaces`, firewall config, Squid config/ACLs (copied to `/etc/squid`).
* `/opt/eblocker-icap/tmp/` — temp files, recordings
  (`/tmp/recording.pcap`, SSL handshake/data analysis), diagnostics zip
  `eblocker-diagnostics-report.zip`.
* Logs under `/var/log/eblocker`, `/var/log/eblocker-updater` (root-only
  `0700` updater/reboot/recovery logs), `/var/log/squid`,
  `/var/log/certvalidator`, `/var/log/openvpn.log`, `/var/log/sysstat`,
  system journal — can contain
  visited domains/URLs, client IPs/MACs, usernames in event details, error
  stack traces.
* HTTPS Shield archive/document-container inspection
  (`HttpsShieldArchiveScanner`) runs in memory on the buffered response and
  writes no extracted archive files to disk. It inspects ZIP, RAR4/RAR5
  (`junrar` 8.1.2), 7z (`commons-compress` 1.28.0), TAR (plain/gzip/bzip2/
  xz), GZIP (multi-member/FNAME), BZIP2 and XZ (`xz` 1.12), nested archives
  up to depth 3, and OOXML/ODF/EPUB document containers, within limits of 512
  entries, 8 MiB decompressed per entry/total, 100:1 ratio (minimum 64 KiB)
  and a 5 s scan budget. Clearly malicious content blocks in `STANDARD` and
  `STRICT`; structural anomalies (encrypted, corrupt/unsupported, traversal,
  duplicate/overlap, exceeded limits/time) fail open in `STANDARD` and block
  in `STRICT`. Squid forwards the download/document MIME types (including
  `text/plain` and download-content-type aliases) through `/etc/squid/mimetypes`
  when download protection is active and dynamically allows the
  `download_response` ACL (missing Content-Type, `Content-Disposition:
  attachment`, dangerous/archive/document URL suffix) for RESPMOD; QUIC/HTTP3
  applies the same candidate set and `-max-icap-body` limit. Optional ClamAV
  entry scans (at most 32 per archive) still use the existing short-lived
  temp file per scanned entry. Mode changes rewrite `/etc/squid/mimetypes`
  and `squid.conf` (and reload Squid); `OFF` keeps the default
  `text/html`/`text/xhtml` files and the HTML-only gate, while `squid.static`
  provides the static `missing_content_type` (`rep_mime_type ^$`, unquoted;
  Squid 7.8 treats a quoted regex as a file path/empty ACL, fixed in 4.6.8
  PR #50), `content_disposition_attachment`, `download_extension` and
  `download_response` ACLs. The 4.6.7 preparation live-verified Squid 24/24
  and QUIC downloads 12/12 on VM106 with baseline restored; the 4.6.8 fix
  live-verified before/after on VM106 (32/32 checks, `/no-ct/eicar` and
  `/no-ct/eicar.bin` blocked after the fix, harmless downloads/video
  unchanged, `OFF` HTML-only, baseline restored); evidence
  `/var/lib/eblocker-vm/evidence/4.6.8/squid-missing-ct/REPORT.md` and
  `/var/lib/eblocker-vm/evidence/4.6.7/download-gating/REPORT.md`.
  No additional external egress is introduced
  (VirusTotal remains opt-in as listed above).

### Local DNS zones (4.6.9) **[verified]**

* Queries for explicitly configured local zones (`DnsServerConfig.
  localDnsZones`, `eblocker-coredns` `localzones` plugin) are forwarded
  directly to the configured internal target resolver (IPv4/IPv6, default
  port 53) over **plaintext UDP/TCP in the local network** — not through
  Unbound/DoT/DoH or the global resolver. Targets are restricted to RFC1918,
  IPv6 ULA, IPv6 link-local (with interface) or loopback without reserved
  eBlocker service ports; public/own addresses are rejected. Qualifying
  traffic is operational DNS traffic to an operator-configured LAN resolver;
  no cloud or vendor service is contacted and no egress is added for other
  names. If the target fails, retries are bounded and the answer is SERVFAIL
  (no fallthrough to the global forwarder); Tor/VPN profiles without explicit
  permission get local `REFUSED`. Local answers clear the DNSSEC AD bit;
  `hosts` entries, blocklists, parental controls and access rules keep
  precedence. `POST .../local-zones/test` sends one validated admin test
  query directly to the target (2 s timeout, UDP/TCP) and returns the result
  to the admin UI.
* **Client transport and upstream fallback (4.6.10):** client DNS queries are
  redirected to CoreDNS `:5300` over UDP **and TCP port 53** (IPv4 and IPv6;
  direct queries to the eBlocker IP as well as, with DNS firewall enabled,
  queries from enabled clients to external servers). CoreDNS listens on
  UDP+TCP 5300; views, `domainfilter`/`filterstats`, `hosts`, `localzones`,
  cache and forward apply equally to both transports. Large UDP answers carry
  TC; the client's TCP/53 retry now reaches the same CoreDNS chain. Upstream
  TCP fallback is independent: `localzones` uses TCP for TCP clients and
  retries truncated UDP answers over TCP, while `forward` uses standard
  UDP-with-TCP-fallback. Before 4.6.10 only UDP/53 was DNATed, so direct
  client TCP/53 connections were refused. Limits (4.6.10): IPv6 host rules
  are added dynamically when IPv6 addresses appear; `::1:53` has no IPv6
  loopback OUTPUT rule (existing boundary; `::1:5300` works); `tun33` and
  Tor/VPN views are covered by unit/golden/Go tests but were not live-tested;
  `tun33` is inactive on VM106, and live tests used direct eBlocker IP and
  generic `eth0`. VM106 dev build passed 74/74 checks with clean rollback to
  4.6.9; final VM106 release verification passed the DNS over TCP/53 +
  Localzones category **22/22** (NAT IPv4 3/3 + IPv6 31/31). Evidence:
  `/var/lib/eblocker-vm/evidence/dns-tcp-feedback-4610/vm106-dev/REPORT.md`
  and `/var/lib/eblocker-vm/evidence/4.6.10/vm106-final/REPORT.md`.
* **Stored metadata:** rules live in `DnsServerConfig.localDnsZones` in
  Redis and are included in `.eblcfg` backups (validated on verify/import;
  backups without the field restore an empty list). Aggregated per-zone
  counters (`hits`, `errors`, `latency`, generic `last_error`) are stored in
  Redis hash `dns_localzone_stats:<zone>` and cleared on rule changes; no
  query names, client addresses or device names are stored in these stats.
  Counters only cover queries answered by the `localzones` plugin; connections
  refused or dropped before CoreDNS (for example an unreachable port or TCP
  reset) are not counted.
  The DHCP router suggestion endpoint returns only the freshly re-validated
  DHCP router address/port to the admin UI after explicit request
  (`GET .../local-zones/router`); it is never applied automatically.
* UI: the settings tab (`#!/dns/localzones`) displays the rules, six
  warnings, diagnostics and inline test results; layout supports dark mode,
  mobile and accessible keyboard/ARIA behavior. Evidence:
  `/var/lib/eblocker-vm/evidence/local-dns-zones/`.

### Developer Mode and license service (4.6.11, historical for 4.6.12/4.6.13/4.6.14) **[verified]**

* **Activation request (only new outbound call):** the admin console posts
  `{key, deviceId, deviceName, appVersion}` to
  `https://apt-eblocker.clawsucht.eu/license/api/v1/developer/activate`
  (configurable via `developer.license.server.url`, HTTPS enforced in
  production, default JVM truststore, 5 s connect/10 s request timeout);
  keys and tokens are never logged. On success the device verifies the
  Ed25519 signature against the embedded public key, checks the device UUID,
  and stores `activation.json` (`0600` in a `0700` directory) under
  `/opt/eblocker-icap/developer`; verification afterwards is offline, so
  reboots, updates and an unreachable license service do not revoke it.
* **No tracking:** the license service holds only the standard license
  (`FAMLFT`, `WOL,BAS,PRO,FAM`), bcrypt admin password hash, rotation secret
  and Ed25519 signing key in `/var/lib/eblocker-license/` (`0700`, files
  `0600`, container read-only/non-root/cap-drop/no-new-privileges); there is
  no device registry, heartbeat, statistics, server-side deactivation or
  external asset load; admin sessions use an `HttpOnly; Secure;
  SameSite=Strict` cookie and login/activation are rate-limited. Host port
  `10.0.17.83:18091` is reachable only from ShieldPM `10.0.17.138`
  (`DOCKER-USER` firewall applied fail-closed before start); forwarding
  headers are trusted only from that proxy.
* **Canonical external URL and internal tests:** ShieldPM exposes `/license/`
  on the existing TLS vhosts for `10.0.17.138` and
  `apt-eblocker.clawsucht.eu`; `GET /license/` redirects `302` to
  `/license/admin`, canonical external access is
  `https://apt-eblocker.clawsucht.eu/license/` (same domain as APT updates),
  LAN IP URLs are internal test/diagnostic fallbacks only, and internal tests
  where OPNsense does not resolve/hairpin the domain use a temporary
  `/etc/hosts` entry (`10.0.17.138 apt-eblocker.clawsucht.eu`) restored
  afterwards.
* **Device-local privileged features:** only while Developer Mode is active
  (`/api/adminconsole/developer/*` routes except `status`/`activate` return
  `403` otherwise): root password (stdin only, min 8), SSH toggle/status/
  authorized keys (default posture remains installed but disabled, root
  locked, no host keys), live logs from allowlisted sources (50-500 lines,
  64 KB cap), debug switches (Squid/Unbound/ICAP log4j2/TLS forwarder/QUIC
  proxy; debug logs may contain URLs/hostnames; QUIC verbose omits headers/
  payloads/query strings), allowlisted service restarts, CA details/download/
  regenerate/cache clear, ping/traceroute/DNS/system status and web console
  (fixed 100x30 `/bin/login` PTY over Jetty WebSocket with one-time 30 s
  ticket, 15 min idle, terminated on close/disconnect); no raw config editors,
  arbitrary command execution API or packet capture. Deactivate/invalid
  token/factory reset remove all privileged state.
* **Final release verification and limits (historical; superseded by 4.6.12/4.6.13/4.6.14):** released as `v4.6.11` (tag
  object `494d79df…` → merge `204299e7`, Release ID `504918617`, 42 assets,
  249,332,422 B, notes 29,099 B, `Release packages` run `52902391039`
  success Attempt 1), APT sync 505 checks OK/41/41 byte-identical/attempt 1
  in 19 s, external via `37.221.92.10` HTTP 200 `verify=0` bytes identical;
  final VM106 live verification with released packages **72/72 PASS, 0 FAIL**
  (Upgrade & Baseline 17/17, Default Posture & License Domain 8/8: inactive,
  default domain URL, 19/19 protected endpoints 403, `/license/` 302 →
  `/license/admin`, `healthz` 200, admin 200 system CA verify=0, `/etc/hosts`
  unchanged `5c2f3d2b…0616`; Developer Mode Activation/Features/Teardown
  16/16: token `0600`/`0700` Ed25519/device-bound reboot-persistent, root
  password/SSH key+drop-in/console ticket/debug on-off, UI deactivation
  teardown; UI 4.6.11 11/11; Functional Regression 9/9; Final Cleanup 11/11:
  final boot `1f1c2e60-7f48-4ef8-991d-e4e30c7ff6c0`, dpkg hash
  `07375489…1f29`, counts 16/18/8/19/14/7, Corefile `4ed8ecaa…44f8` and
  `/etc/hosts` `5c2f3d2b…0616` byte-identical, 0 failed units, 10 core
  services `NRestarts=0`, 0 App/Journal ERROR; 4 transient Squid journal
  ERROR during regression mode toggling, non-blocking; no rollback). Prep
  checks at release: Vitest 695/695 in 52 files, Maven 3172 icapserver tests
  (0 failures/errors, 7 skipped) + 86 certificate-validator + baseconfig 0,
  Go license-server 129 PASS lines/`go vet` PASS, CI
  release-assets/developer-scripts/security-hardening/CoreDNS/Squid/QUIC/
  helper checks PASS. **No new 4.6.11 VM/RPi images** (latest VM 4.6.4,
  latest RPi 4.6.8; Pi off/not on site; manifests/context unchanged). Token/
  activation is an application-level gate plus OS lockdown, not protection
  against physical console/root/OS modification; `script_wrapper` executes
  `developer_*` helpers regardless of the Java gate (any `icapd` code
  execution is already equivalent to Developer Mode); a valid token stays
  active until local deactivation/factory reset; lost signing key only
  affects new tokens. At 4.6.11 finalization main additionally carried the
  merged 4.6.12 boot-time Developer-Mode guard (PR #62, merge `750bec2c`,
  commit `3548c364`; `DeveloperBootGuardPackagingTest` 4 tests, 3176
  icapserver tests; now part of the 4.6.12 release below with VM106 final
  63/63). Operator
  follow-ups: key/state backup encrypted root-only under
  `/var/lib/eblocker-license/`. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.

### 4.7.0 release preparation: local-only sinks, diagnostics privacy and WireGuard/backup encryption **[verified in code, prep]**

* **No new external egress:** the 4.7.0 features add only local data flows.
  Tor strict mode and Tor-Doktor read the local Tor control port/cookie and
  local Tor GeoIP files (`/usr/share/tor/geoip*`), use the loopback-only Tor
  `HTTPTunnelPort 127.0.0.1:12347` for the `tor_transport` probe, and probe
  only eBlocker-owned endpoints or allowlisted targets through the
  device-bound root helper. Device-analysis/TLS/QUIC event sinks use a local
  `icapd:icapd` 0600 Unix socket (`/run/eblocker-icap/device-events.sock`)
  and a 0600 registration file, with metadata-only events (no URL paths,
  headers, cookies, bodies, TLS contents or stored client IPs). Personal
  Firewall decisions are metadata-only in local Redis (`pf:decisions:*`).
* **Data minimisation and privacy:** diagnostics reports now support
  `SHORT` (aggregate only), `SUPPORT` (pseudonymized tokens, curated logs)
  and `DETAIL` (raw, SecretGuard-protected) profiles with preview-before-
  download, one-time job-gated download and post-redaction verification;
  WireGuard server/provider private/preshared keys and SSL exception values
  are encrypted in v7 backups (AES-256-GCM); OpenVPN client configuration is
  encrypted in v7 backups; device history is archived locally under
  `/var/lib/eblocker-history` with USB-verified reset
  (`/var/lib/eblocker-restored` for imported history) and no automatic
  deletion; root-only logs live under `/var/log/eblocker-updater` and
  `/var/log/eblocker-dhcp`.
* **Preparation status:** version bump `4.6.14` → `4.7.0` (base main
  `ee5e71ae`), CoreDNS `0.9-14`, config reference 457 keys; **no new 4.7.0
  VM/RPi images** (latest VM 4.6.4, latest RPi 4.6.8; Pi off/not on site);
  no package/image build, tag, GitHub Release or APT sync in prep; published
  snapshot remains `v4.6.14`. Prep checks: Maven 4682 icapserver tests (0
  failures/errors, 7 skipped) + 86 certificate-validator + baseconfig 0; UI
  Vitest 105 files / 1382 tests; CoreDNS Go tests 6 packages; VM106
  follow-up live QA PASS with exact released 4.6.14 baseline restored.
  Evidence: `/var/lib/eblocker-vm/evidence/4.7.0/prep/`,
  `/var/lib/eblocker-vm/evidence/qa-followups-final-vm106/REPORT.md`.

### 4.6.14 final hotfix release: device export over real HTTP (PR #78, merge `3da3eaf6`; tag `v4.6.14` → `f033ec54`) **[verified in code and live]**

* **No new egress:** `GET /api/adminconsole/devices/export?type=csv|tsv|xlsx`
  (default CSV, unknown -> HTTP 400) exports device data locally from the
  authenticated admin console; the route now returns the raw CSV/TSV/XLSX
  response (`.noSerialization()`) instead of passing a Netty `ByteBuf` through
  Jackson, and uses the non-conflicting `type` parameter because the HTTP
  server reserves `format` for media-type negotiation. Authentication remains
  the admin-console session (401 anonymous/wrong context, 405 POST); no
  external service or new data flow. `DeviceExportHttpIntegrationTest` proves
  the endpoint over the real Jetty/`EblockerHttpsServer` route table.
* **Verification:** Maven 3251 icapserver tests (0 failures/errors, 7 skipped)
  + 86 certificate-validator + baseconfig 0, Vitest 760/760 in 60 files,
  typecheck/five SPAs, Go license-server 129 PASS lines, CoreDNS Go tests 6
  packages, CI release-assets 7/7, developer-scripts 35/35, security-hardening
  9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8.
  Released as `v4.6.14` (tag object `55d1fb47…` → merge `f033ec54`, Release
  ID `505269868`, 42 assets, 249,449,142 B, `SHA256SUMS` `cd181d67…ea1b`,
  `Release packages` run `52953828081` success Attempt 1 12m06s, APT sync
  `v4.6.14` 505 checks OK attempt 1 in 19 s). Final VM106 live verification
  with released packages: **65/65 PASS, 0 FAIL**, DEFECT-1 fixed live —
  API `?type=csv` 200 `devices.csv` 4,537 B (19-column header, 16×19 rows
  lossless vs devices API), `?type=tsv` 200 `devices.tsv` 4,533 B 17×19,
  `?type=xlsx` 200 valid OOXML `devices.xlsx` 4,669 B (openpyxl sheet
  `Devices`, 17×19), default 200 CSV, `type=pdf`/`format=csv` 400, no auth
  401, POST 405, search/columns/page leave the full 16-device export; UI
  CSV/TSV/XLSX buttons downloaded the real files without errors and
  exported all 16 devices with active search "OpenClaw"; DNS cache info and
  central rules sanity PASS. No new 4.6.14 images (latest VM 4.6.4, latest
  RPi 4.6.8; Pi off). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md`.

### 4.6.13 final release: backlog fixes, central rules and cache statistics (tag `v4.6.13` → `1b4644b5`; historical for 4.6.14) **[verified in code and live]**

* **No new egress:** the 4.6.13 fixes keep all data local to the appliance or
  the existing admin/license/APT paths. Central domain rules are stored in the
  Redis key `CentralDomainRulesConfig` and evaluated inside
  `DomainBlockingService`/`CentralDomainRuleOverrideFilter`; preview and
  conflict resolution use existing Redis-backed device/user/custom-filter
  data. The CoreDNS `cachestats` plugin (package `0.9-13`, bumped from
  `0.9-12` so upgrades install the rebuilt binary) writes only to the local
  Redis hash `dns_cache_stats` and serves `GET /api/adminconsole/dns/cache/info`.
* **Backup/restore/factory reset:** reset verification runs entirely locally
  on the uploaded `.eblcfg` (password, full v7 key and certificate/private-key
  decryption, 13-module completeness, archive digest, configuration
  fingerprint) and issues a short-lived one-time token; no license-server call
  and no license-server hint on the reset page. Backups now include network
  configuration with IPv6 `routerAdvertisementsEnabled`; registration exports
  report local-license state (`OK_UNREGISTERED`, `localLicense`,
  `registrationBackedUp`) without adding cloud calls.
* **Device export and UI features:** `GET
  /api/adminconsole/devices/export?type=csv|tsv|xlsx` exports device data
  from the authenticated admin console locally (no external service); device
  firewall/transaction recording and DNS cache/resolver/local-zone info read
  local data; events filter/pagination and quick help are client-side.
* **Verification:** prep checks Maven 3247 icapserver tests (7 skipped) + 86
  certificate-validator + baseconfig 0, Vitest 760/760 in 60 files, Go
  license-server 129 PASS lines, CoreDNS Go tests 6 packages, CI scripts
  release-assets 7/7, developer-scripts 35/35, security-hardening 9/9,
  CoreDNS 4/4, Squid boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8; released as
  `v4.6.13` (tag object `d7849c74…` → merge `1b4644b5`, Release ID
  `505189937`, 42 assets, 249,468,388 B, `SHA256SUMS` `52c01c57…5678`,
  `Release packages` run `52942846949` success Attempt 1 12m15s, APT sync
  `v4.6.13` 505 checks OK attempt 1 in 20 s). Final VM106 live verification
  with released packages: **61/65 PASS, 4 FAIL = DEFECT-1 device export**
  (DNS cache info and central rules PASS; `GET
  /api/adminconsole/devices/export?format=…` HTTP 400 reserved `format`,
  without `format` HTTP 500 nesting depth because the route lacked
  `.noSerialization()`; fixed in 4.6.14); no new 4.6.13 images (latest VM
  4.6.4, latest RPi 4.6.8; Pi off). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913,release-apt,vm106-final,docs-final}/REPORT.md`.

### Developer Mode boot-time guard (4.6.12, released; historical for 4.6.13/4.6.14) **[verified]**


* **No new egress:** `eblocker-developer-guard.service` runs
  `/opt/eblocker-icap/scripts/developer_boot_guard` as root on every boot
  before sysinit/SSH, outside the icapserver sandbox and independent of
  Java and network. It reads only local files:
  `/opt/eblocker-icap/developer/activation.json`,
  `/opt/eblocker-icap/registration/registration.properties` (`deviceId`) and
  the packaged root-owned
  `/opt/eblocker-icap/scripts/developer-signing-public.pem`; it honors
  validated absolute `developer.mode.state.dir` / `registration.properties`
  overrides. No network, license-service or telemetry call is made.
* **Verification and fail-closed behavior:** token `eb1.<payload>.<signature>`
  (raw base64url, `v=1`, `kid=1`, non-empty `jti`, 64-byte Ed25519 via
  `openssl pkeyutl -verify -rawin`, device id claim equals
  `registration.properties`, no expiry); missing/unreadable/malformed/
  invalid state, missing device id/public key, wrong device, bad signature,
  unknown kid or missing `python3`/`openssl` results in lockdown (bash
  wrapper still locks down if tools are missing). Lockdown sets the root
  field in `/etc/shadow` and `/etc/shadow-` to `!` (hash removed, atomic,
  owner/mode preserved), removes `/root/.ssh/authorized_keys*`, developer
  SSH drop-in and `/etc/ssh/eblocker-developer/authorized_keys*`, and
  stops/disables `ssh.service`/`ssh.socket` including enable links; a valid
  device token changes nothing. Logs contain reason codes only (never token,
  hashes or keys). Known limit: boot-time/manual unit start; runtime
  `systemctl start ssh` as root while inactive is corrected at the next boot.
* **Verification:** live VM106 dev-build check **33/33 PASS, 0 FAIL**
  (install/reboot 11/11, inactive/tamper 6/6, fail-closed 4/4,
  active/deactivation 7/7, exact rollback to 4.6.11 5/5). The guard was
  released in eBlockerOS **4.6.12** (tag `v4.6.12` object `5f4749ae…` →
  merge `e475fbdb`, Release ID `505019748`, 42 assets, 249,346,108 B,
  `Release packages` run `52918479932` success Attempt 1; first attempt
  `52912607028` failed on upstream HaGeZi HTTP 404, fixed by PR #66 mirror;
  lists cleanup PR #68; APT sync `v4.6.12` 505 checks OK/41/41
  byte-identical/attempt 1 in 19 s). Final VM106 live verification with the
  released packages: **63/63 PASS, 0 FAIL** (Before-Baseline & APT
  Upgrade/Reboot 13/13, Default Posture & License Domain 8/8 incl. both
  shadow root fields exactly `!`, Tamper Test Inactive 3/3, Fail-Closed
  Token Cases 4/4, Active Positive Test & Deactivation Hash Removal 7/7, UI
  4.6.12 11/11, Functional Regression 9/9, Final Cleanup 8/8; final boot
  `60f5994d-3be9-4197-9e06-677876d2e38d`, 0 failed units, 10 core services
  `NRestarts=0`, 0 App/Journal ERROR; defects none; no new 4.6.12 VM/RPi
  images, latest VM 4.6.4, latest RPi 4.6.8, Pi off/not on site). No new
  egress; the only outbound Developer Mode call remains the activation
  request above. Evidence:
  `/var/lib/eblocker-vm/evidence/developer-startup-guard/{REPORT.md,vm106/REPORT.md}`
  and
  `/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-hotfix/hagezi,release-apt,vm106-final,docs-final}/REPORT.md`.

### Security hardening and package updates (4.6.10, historical) **[verified]**

* **ICAP loopback:** `icapBindAddress` defaults to `127.0.0.1` and
  `EblockerIcapServer` binds `127.0.0.1:1344` only; Squid, the QUIC proxy and
  the TLS forwarder are local consumers. There is no external ICAP client
  and no new network listener/egress; port 1344 is unreachable from `eth0`
  (firewall rules unchanged, no port-1344 allow rule). `configuration.properties`
  remains locally overridable, but changing the bind address is an explicit
  operator action.
* **Systemd/kernel hardening:** `NoNewPrivileges=true`/`Protect*` profiles
  for `eblocker-coredns`, `certvalidator`, `squid` and `unbound`, an
  NNP-neutral profile for `icapserver` (setuid `script_wrapper` helpers
  remain root-capable inside its sandbox), and
  `/etc/sysctl.d/90-eblocker-hardening.conf` (`kptr_restrict=1`,
  `ptrace_scope=1`, `kexec_load_disabled=1`, `bpf_jit_harden=2`;
  `rp_filter` remains 0). These change local process isolation/kernel
  exposure only, not data destinations. `squid_reconfigure` uses systemd
  reload/pidfile fallback instead of procfs matching.
* **Version hiding:** Squid suppresses the version string and denies the
  `Server` response header; Unbound hides identity/version. No new outbound
  requests are introduced.
* **Package updates:** OpenSSH backport moves to
  `1:10.7p2-1+deb12u0.eblocker1` (14 amd64/arm64 packages built from pinned
  Debian-sid sources); VM106 installed only `openssh-client`/`openssh-common`
  and introduced no `sshd`/port 22. `eblocker-coredns` `0.9-12` is a clean
  rebuild (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3) with the hardened
  unit and Unbound drop-in. The final 4.6.10 release (`v4.6.10`, merge
  `89321ba0`, Release ID `504233110`, 42 assets, canonical 41/41 OK, APT
  505 checks) was verified live on VM106 **285/285 PASS** + 20/20 read-only
  final check (Hardening/OpenSSH/Version-Hiding 34/34, DNS over TCP/53 +
  Localzones 22/22, 0 failed units, 10 core services `NRestarts=0`, no
  sshd/port 22, baseline 16/18/8/19/14/7). **No new 4.6.10 VM/RPi images**
  (latest VM 4.6.4, latest RPi 4.6.8); Pi is off/not on site (no Pi
  verification). Debian Bookworm fixes (OpenSSL announced 2026-01-26,
  sudo/glibc/polkit) and RPi kernel 6.12.25 remain separate follow-ups; H4
  explicit forward proxy 3128 is pre-existing intercept behavior; F2/F3
  backup-import follow-ups remain documented. Evidence:
  `/var/lib/eblocker-vm/evidence/security-hardening-4610/`,
  `/var/lib/eblocker-vm/evidence/4.6.10/prep/REPORT.md` and
  `/var/lib/eblocker-vm/evidence/4.6.10/vm106-final/REPORT.md`.

### Configuration backup (`.eblcfg`)

`ConfigurationBackupService` exports format **v7** JARs (v6 archives remain
readable; legacy v1–v5 require explicit `allowUnsigned=true`) with
**[verified provider list]**: network config, general settings (locale,
timezone, product info, etc.), users (incl. profile data), blockers/external
definitions, app modules, Tor config, OpenVPN client profiles, OpenVPN server
config/keys, registration data, DNS config, HTTPS keys. A non-empty backup
password is required for export; v7 derives domain-separated auth/encryption
keys with PBKDF2-HmacSHA256 (120,000 iterations, random 32-byte salt), binds
canonical manifest plus `Backup-Auth-*`/`Backup-Encryption-*` metadata and
all entries into HMAC-SHA256, and encrypts private provider values per value
with AES-256-GCM (12-byte IV, 128-bit tag). DNS
backups include `DnsServerConfig.localDnsZones`, verified/imported with the
shared validator (legacy backups restore an empty list). Known platform-wide
follow-ups observed in 4.6.9 live testing (not fixed in 4.6.9): a full import
with `includeKeys=true` loses the HTTP response through the pre-existing
`HttpsKeysBackupProvider`/SSL-context rebind (the import completes; with
`includeKeys=false` HTTP 200 is returned), and `UsersBackupProvider`/
`importDevices` can duplicate unused system users and clear device IPs.
Without keys (`includeKeys=false`)
key providers skip keys and add warnings while the archive MAC is still
verified. Passwordless-backup restore clears the console password and revokes
all tokens (epoch advances). Treat all backups as confidential. Stored on USB
under `/opt/eblocker-icap/mnt` or downloaded by admin. See
[VM_BACKUP_SECURITY_FIXES.md](VM_BACKUP_SECURITY_FIXES.md) and ADR-0015/0017.

### Diagnostics bundle

See [RUNBOOK.md §7](RUNBOOK.md#7-diagnostics-bundle) for the full file list
and API. Reports are generated locally on admin request into a
profile-selected archive (`SHORT` default, `SUPPORT`, `DETAIL`), previewed
server-side before an explicit one-time download, and never uploaded from
this repository. `SHORT` contains only safe aggregate summaries and the
no-PII entries; `SUPPORT` contains redacted structured sections, consistent
pseudonym tokens (IPv4/IPv6 subnet-grouped as `net-N-host-M`, roles
`client-1`/`gw-1`/`dns-1`), curated redacted log excerpts (at most 500 lines
per file) and withholds unclassified/sysstat/key-material entries; unknown or
unverified sections fail closed (`unclassified`, `verification_failed`).
`DETAIL` contains raw device/network inventory, firewall rules, logs, event
history, registration status, Tor/anonymization settings and
`/etc/eblocker-device.properties`. `SecretGuard` removes credentials,
tokens, private keys and the system token from every profile including
`DETAIL`, and key-material entries are withheld in all profiles. The
in-memory token registry is dropped after the job and never written to the
archive, manifest, README or logs. The #103 verification harness
(`DiagnosticsAnonymizationProfileTest` + `tools/diagnostics-anonymization-scan/`)
generates synthetic `EBMARK` fixtures, runs the real service per profile and
scans extracted archives/preview dumps with an independent stdlib-only Python
scanner and an in-JVM mirror sharing `rules.json`; CI runs it after Maven and
uploads the JSON/Markdown scan report. `SHORT`/`SUPPORT` and previews must
contain zero markers/secrets; `DETAIL` is raw by design but must contain zero
secrets/key-material entries, and its generated metadata (`README.txt`,
`manifest.json`, no-PII entries) and entry names are still marker-scanned
(details in RUNBOOK §7).

## 11. Not present (verified absence in this repo)

* No analytics, crash-reporting, or telemetry SDKs in `eblocker-icapserver`
  or `eblocker-ui` `package.json`.
* No automatic upload of logs or diagnostics; `DiagnosticsReportService`
  only writes the profile-selected ZIP to a short-lived job directory under
  `tmpDir` for authenticated preview/download (deleted after download,
  cancel, 15-minute expiry or next start).
* No third-party ad/tracking scripts in the UI; external requests are
  limited to links clicked by the user and the connection tests/control
  bar assets described above.
* When cloud opt-in is enabled, the license-server client sends only the
  registration fields listed in §2 plus headers; no browsing history, device
  lists, or filter statistics are sent in those calls **[verified from request
  construction]**. In the default local mode the registration/license client
  is not called; only the separate Mobile/DynDNS/Doctor features still contact
  `api.eblocker.org`/`eblocker.org` when used.
* The eBlocker cloud cannot see browsing traffic except through Tor/VPN
  exit/provider behavior or requests users make to eblocker.org endpoints.

## 12. Code-verified vs inferred checklist

| Item | Status |
| --- | --- |
| Registration/TOS/product/upgrade/upsell/mobile/DynDNS URLs and payload fields | **verified** (registration/license cloud paths opt-in; Mobile/DynDNS unchanged; local mode makes no registration/TOS/product/upgrade/upsell calls — verified live with cloud domains mapped to 127.0.0.1) |
| apt repository config and client-cert usage; local signed APT server | **verified** (bootstrap config for cloud opt-in; local server/`configure-client.sh`/`publish.sh` verified live on main VM and clone) |
| Control bar DNS alias/fallback IP, injected asset host | **verified** |
| Setup redirect paths and status handling | **verified** |
| Doctor ping/DNS targets | **verified** |
| Connection test URLs | **verified** |
| Captive portal responder URL list | **verified** |
| OCSP/CRL HTTP downloads in certvalidator | **verified** |
| User-defined blocker download path | **verified** |
| Upstream list provider URLs | **inferred** (`eblocker-lists` repo) |
| License server-side data retention/logging | **inferred** |
| CoreDNS query routing/block response details and its use of port 7777 | **inferred / to verify** |
| Squid fork behavior beyond config templates | **inferred / to verify** |
| Tor/OpenVPN/Tor network behavior | **inferred** (external projects) |
| Control bar host response content/logging | **inferred** |
