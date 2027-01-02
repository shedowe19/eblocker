# eBlocker ICAP and HTTP(S) server

This is the main eBlocker backend module (`org.eblocker:eblocker-icapserver`,
Maven version `4.6.14` in the modernization branch). It provides:

* an HTTP(S) REST server and static-file server for the UI
  (HTTP 3000, HTTPS 3443),
* an ICAP server used by Squid for request/response filtering (port 1344),
* a domain-blocking service for Squid and eBlocker's CoreDNS-based DNS
  server (TCP/UDP line protocol on port 7777),
* network integration (ARP/DHCP/firewall/DNS configuration, Tor and OpenVPN
  control) driven by Redis pub/sub and root scripts via
  `/opt/eblocker-network/bin/script_wrapper`,
* device registration/license handling, upgrades, diagnostics, configuration
  backup/restore, and eBlocker Mobile support.

## Package layout (Debian package)

The Maven build produces a Debian package (jdeb 1.15 target) with these
runtime paths:

| Path | Content |
| --- | --- |
| `/opt/eblocker-icap/lib/` | `eblocker-icapserver-*.jar` and runtime dependencies. |
| `/opt/eblocker-icap/bin/` | `eblocker-icapserver.sh`, update helpers (`updates-check.sh`, `updates-download.sh`, `install-eblocker-updates.sh`, `recover-eblocker-updates.sh`, `updater-log-run`), diagnostics read helper `log-read-safe`, `eblocker-reset.sh`, `network-config-import.sh`, USB helpers, `squid-helper-connection`, the architecture dispatcher `eblocker-tls-forwarder` with static `eblocker-tls-forwarder-amd64`/`-arm64` Go binaries, and the architecture dispatcher `eblocker-quic-proxy` with static `eblocker-quic-proxy-amd64`/`-arm64` Go binaries. |
| `/opt/eblocker-icap/scripts/` | Privileged helper scripts invoked through `script_wrapper` (network/firewall, Squid reload, Tor/OpenVPN, updates, Redis, reset, diagnostics, recording, etc.). |
| `/opt/eblocker-icap/conf/` | Packaged `configuration.properties` defaults (inside the jar), `icapserver-log4j2.xml`, Squid config templates/fragments, Tor/OpenVPN templates, `ssl-default-domain-whitelist.txt`, `useragents.properties`. Local overrides go in `/opt/eblocker-icap/conf/configuration.properties`. |
| `/opt/eblocker-icap/keys/` | PKI/keys: `systemkey.properties`, `license.key/cert`, `ssl/` (CA/server JKS and PEM), `mobile/` (eBlocker Mobile CA/client certs). Packaged mode **0750** `icapd:proxy` (top-level), `ssl/` **2750** setgid `icapd:proxy` (Squid/certvalidator need group access), `mobile/` and `mobile/clients/` **0700** `icapd:icapd`; direct secret files are normalized to 0600 by postinst. |
| `/opt/eblocker-icap/network/` | Generated network config, Squid ACLs, `resolv.conf`, `interfaces`, `dhcpd.conf`, `firewall*.conf`, OpenVPN profiles. |
| `/opt/eblocker-icap/registration/` | `registration.properties` (device/license registration state). |
| `/opt/eblocker-icap/tmp/` | Temporary files, diagnostics report zip. |
| `/opt/eblocker-icap/mnt/` | Mount point for USB backup/reset drives. |
| `/var/cache/eblocker-icap/` | Domain filter caches and MapDB statistics (`stats.db`). |
| `/var/log/eblocker/` | `eblocker-system.log`, `eblocker-audit.log`, `icapserver-optimize.log` (written by `icapd`). |
| `/var/log/eblocker-updater/` | Root-written updater/reboot/recovery logs (`install-eblocker-updates*.log`, `eblocker-reboot*.log`, `recover-eblocker-updates*.log`); root-only `0700 root:root`, opened with `O_NOFOLLOW`/safe helper checks. |
| `/var/log/eblocker-dhcp/` | Root-written DHCP client last-address log (`lastreceived_dhcp_ip.log`) from the `eblocker-baseconfig` `updateIP` hook via `eblocker-dhcp-log`; root-only `0700 root:root`, read by diagnostics through `log-read-safe`. A locally modified `updateIP` conffile is preserved with a warning and stays on the legacy insecure path until manually merged. |
| `/lib/systemd/system/` | `icapserver.service`, `eblocker-tls-forwarder.service`, `eblocker-quic-proxy.service`, `eblocker-updater.service`, `eblocker-reboot.service`, `eblocker-reset.service`, `eblocker-network-config-import.service`, `eblocker-usb-mount.service`, `eblocker-usb-detect@.service`. |

The service runs as user `icapd` via `/opt/eblocker-icap/bin/eblocker-icapserver.sh`
with `-XX:+ExitOnOutOfMemoryError`, a base heap of 500 MB (scaled above 2 GB
system RAM), and log4j2 config `/opt/eblocker-icap/conf/icapserver-log4j2.xml`.
Since 4.6.10 (PR #56) `icapserver.service` uses the NNP-neutral systemd
hardening profile (`NoNewPrivileges=false`, `ProtectSystem=strict`,
`ProtectHome=true`, `PrivateTmp=true`, `ProtectControlGroups=true`, minimal
capabilities and `ReadWritePaths`); `NoNewPrivileges` must remain off while
the setuid-root `script_wrapper` helpers are invoked, and systemd-252
directives that implicitly set `PR_SET_NO_NEW_PRIVS` are intentionally
omitted. The ICAP listener binds only `127.0.0.1:1344` by default; Squid
sets `httpd_suppress_version_string on`/`reply_header_access Server deny
all` and Unbound hides identity/version. See `../docs/ARCHITECTURE.md` and
`../docs/RUNBOOK.md`.

The `eblocker-icapserver` package is `Architecture: all`; the Maven build
therefore cross-builds static `linux/amd64` and `linux/arm64` binaries of
`eblocker-tls-forwarder` and `eblocker-quic-proxy` (Go >= 1.27.5,
`CGO_ENABLED=0`) and installs both dispatchers plus all four binaries. The
`eblocker-tls-forwarder.service` unit runs as `icapd`, is ordered
`Before=squid.service`, and listens only on `127.0.0.1:3129` with a bounded
Go memory budget (`GOMEMLIMIT=128MiB`, `MemoryHigh=192M`, `MemoryMax=256M`),
leaving headroom alongside the dynamic JVM heap cap (60% of RAM).
`eblocker-quic-proxy.service` also runs as `icapd`, is ordered
`After=network-online.target icapserver.service`, listens dual-stack on UDP
`:3140`, forwards to local ICAP `127.0.0.1:1344`, and reads the CA
certificate/key from `/opt/eblocker-icap/keys/ssl/` with the same memory
budget and hardening. IPv4/IPv6 firewall NAT redirects UDP/443 (HTTP/3) of
SSL-enabled devices to local port `3140` (`quic.proxy.port`); devices without
SSL inspection remain unchanged and no HTTP/3-specific FORWARD reject is
generated. On IPv6, SSL-enabled LAN devices are additionally matched by MAC:
TCP/443 goes to the dedicated Squid HTTPS MAC-bump port `3132`
(`proxyHTTPSMacPort`, `name=macssl`), while the IP/mobile fallback remains on
`3130`. The template's splice ACL uses `acl ipv4clients src ipv4` so only
direct IPv4 connections are spliced on 3132; IPv6 clients fall through to the
default `ssl_bump bump` and are filtered (the legacy `0.0.0.0/0` form is
treated by Squid as `all` including IPv6 and would bypass TLS inspection; fixed
in 4.5.1). The package `postinst` enables and restarts both services on every
configure/upgrade, so existing devices activate them through the normal package
upgrade; `prerm`/`postrm` stop and disable them on removal.

## Source map (`src/main/java/org/eblocker/server`)

| Package | Responsibility |
| --- | --- |
| `app` | `EblockerServerApp` (Guice boot + runtime phases, subsystem lifecycle, startup status), `BackgroundServices` (schedulers/listeners), `DeviceProperties`, `NetworkConfigImportApp`. |
| `common/data` | Redis persistence (`JedisDataSource`, `RedisBackupService`, `JedisConsistencyCheck`), entities (`Device`, `UserModule`, `UserProfileModule`, filters, DNS, OpenVPN, events), `migrations/` (`SchemaMigrationVersion1`…`48`). |
| `common/network` | Network state machine, ARP spoofing/validation, DHCP listeners, DNS configuration (`EblockerDnsServer`), firewall generators (`unix/firewall`), `NetworkInterfaceWrapper`, UPnP. |
| `common/blacklist` | Domain blocking: `DomainBlockingService`, `DomainBlacklistService`, compiled caches, `DomainBlockingNetworkService` + `RequestHandler` on port 7777. |
| `common/blocker` | Blocker models/definitions, domain/pattern blocker services, update tasks for external lists. |
| `common/registration` | `DeviceRegistrationClient`/`Properties`, license state, registration state. |
| `common/update` | `DebianUpdater` (apt-based update scripts), `AutomaticUpdater`, control-bar alias updater. |
| `common/ssl`, `http/ssl` | `SslService`/`EblockerCa` (eBlocker CA, server certs, SSL test listeners), `AppWhitelistModule` (trusted apps), `AutoTrustAppService`, `SSLWhitelistService`. |
| `common/system/unix` | `ScriptRunnerUnix` wrapping root scripts through `script_wrapper`. |
| `common/pubsub` | Redis pub/sub channels (`Channels`: `arp:in/out`, `dhcp:in`, `dhcp_ip:in`, `ip6:in/out`, `dns_config`, `features:in`, VPN status channels). |
| `common/openvpn` | OpenVPN client profiles and eBlocker Mobile OpenVPN server management/CA (`OpenVpnCa`). |
| `http/server` | `EblockerHttpsServer` (embedded Jetty 12 server on 3000/3443), `StaticFileController`, `SSLContextHandler`, preprocessors/postprocessors (`SecurityProcessor`, `DashboardAuthorizationProcessor`, `CacheControlPostProcessor`, `ExceptionLogger`). |
| `http/web` | In-house HTTP abstraction and Jetty adapter (`Request`, `Response`, `Route*`, `WebServer`, JSON serializer, HTTP exceptions) replacing the former RestExpress fork (ADR-0009). |
| `http/security` | `SecurityService`, `JsonWebTokenHandler`, `AppContext`, `PasswordUtil`, `PasswordResetToken`, dashboard authorization. |
| `http/controller` + `http/service` | REST controllers and services for devices, users, parental control, filters, DNS, SSL/trusted apps, network, anonymization/Tor/VPN, mobile, registration/TOS, updates, backup, diagnostics, doctor, factory reset, events, tasks. |
| `http/backup` | Configuration backup JAR v5 providers (`*BackupProvider`), encryption container, `RestoreBackupReader`. |
| `icap` | ICAP server (`icap/server/EblockerIcapServer`), transaction pipeline and request/response processors (`icap/transaction/processor`), pattern filter framework/EasyList parser (`icap/filter`), surrogates/scriptlets/content filter services. |

## Ports and internal endpoints

| Port | Purpose |
| --- | --- |
| 3000 | HTTP: REST API + UI static files (`httpPort`). |
| 3443 | HTTPS: REST + UI (when SSL is enabled; `httpsPort`). |
| 1344 | ICAP `reqmod_precache` / `respmod_precache` used by Squid (`icapPort`, `icapBindAddress=127.0.0.1`, loopback only). |
| 3129 | Local uTLS/HTTP2 upstream TLS forwarder (`127.0.0.1` only; `tls.forwarder.url`). |
| 3132 | Squid HTTPS MAC-bump port (`name=macssl`; `proxyHTTPSMacPort`) for IPv6 MAC-redirected SSL-enabled LAN devices; IPv6 is bumped/filtered via default `ssl_bump bump`, only direct IPv4 connections are spliced via `macsslport ipv4clients` (`acl ipv4clients src ipv4`). |
| 3140 | Local QUIC/HTTP3 MITM proxy (UDP, dual-stack `:3140`; `quic.proxy.port`), firewall NAT target for UDP/443 from SSL-enabled devices (IP and IPv6 MAC); ICAP backend `127.0.0.1:1344`. |
| 7777 | Domain blocking service (TCP+UDP, `127.0.0.1`; line protocol for Squid external ACL/CoreDNS). |
| 3001, 3002 | SSL test endpoints for current/renewal CA cert. |
| 3003, 3004 | Parental-control redirect HTTP/HTTPS server. |

Squid (3128 HTTP / 3130 HTTPS bump / 3132 HTTPS MAC bump), CoreDNS (5300), certificate validator
(7443), Redis (6379), Tor (9051/9053/12346) and OpenVPN (1194/udp) are
separate host services/packages configured by this module. See
[`../docs/ARCHITECTURE.md`](../docs/ARCHITECTURE.md) for flows and sources.

## Build, test and run

From the repository root:

```sh
./mvnw -pl eblocker-icapserver -am test
./mvnw -pl eblocker-icapserver -am package
```

Packaging requires Maven GitHub Packages authentication (see root README,
`settings.xml.example`) plus Go >= 1.27.5 and `make` for the statically
cross-built `eblocker-tls-forwarder` and `eblocker-quic-proxy` binaries
(`make -C eblocker-tls-forwarder test` and `make -C eblocker-quic-proxy test`
run the Go unit tests). The module has JUnit 5 (Jupiter) + Mockito tests (see `src/test/java`); `jedis-mock` and
mock-server are used for tests that need Redis/HTTP stubs.

For local development, follow the root README to create `/opt` directories,
generate local keystore secrets with `sh tools/setup-dev-keystore-secrets.sh`
(packaged configuration contains no static keystore passwords), create a
local `configuration.properties` overlay, a `script_wrapper` stub (or the
[`eblocker-environment-simulator`](https://github.com/eblocker/eblocker-environment-simulator)),
and Redis. Run with:

```sh
./mvnw -pl eblocker-icapserver exec:exec
```

or start `org.eblocker.server.app.EblockerServerApp` from an IDE (a
preconfigured IntelliJ runner is in `.run/`). The UI settings app is served
at <http://localhost:3000/> once built.

## Configuration

Defaults are in
[`src/main/resources/configuration.properties`](../eblocker-icapserver/src/main/resources/configuration.properties)
(423 keys in the current tree, documented in [`docs/configuration-reference.md`](../docs/configuration-reference.md)).
At startup `ConfigurableModule` loads these defaults and overlays the file
at `localConfiguration.path = /opt/eblocker-icap/conf/configuration.properties`
if present. See the reference for ports, paths, timeouts, feature URLs and
registration defaults; regenerate docs after changing keys:

```sh
python3 tools/generate-config-reference.py
```

Keystore/truststore passwords are no longer part of the packaged
configuration; they are read strictly from
`/opt/eblocker-icap/keys/keystore-secrets.properties` (generated/rekeyed by
the package postinst) and startup fails with an actionable error if the file
is missing, invalid or incomplete. Credential-like keys are still redacted in
the generated docs; see [`docs/SECURITY_AUDIT.md`](../docs/SECURITY_AUDIT.md)
for remaining hardening items.

### Optional HTTPS download protection scanners

In addition to the built-in signature checks, `HttpsShieldDownloadProtectionResponseProcessor`
can consult optional external scanners for buffered, non-HTML download
candidates (only after local checks did not already block the response):

* **ClamAV (local):** `eblocker.httpsShield.clamav.command` or
  `EBLOCKER_HTTPS_SHIELD_CLAMAV_COMMAND`; otherwise `clamdscan`/`clamscan` on
  `PATH` is used if present. Timeout 5 s.
* **VirusTotal API v3 (external, opt-in hash lookup):** queries
  `GET https://www.virustotal.com/api/v3/files/{sha256}` using the `x-apikey`
  header and sends only the SHA-256 hash of already buffered candidate content.
  Files are **never uploaded**; an unknown hash (HTTP 404) is treated as
  `UNAVAILABLE`, and authentication, quota, HTTP, timeout or parsing errors all
  fail open (`UNAVAILABLE`) so downloads are not blocked when VirusTotal is
  unavailable. Any `malicious > 0` result blocks with reason `VirusTotal`.

  Configuration:
  * API key precedence: key stored through the admin UI
    (`https_shield_virustotal_api_key` in Redis; set/removed under HTTPS
    Shield > Download Protection or via `GET`/`PUT`/`DELETE
    /api/adminconsole/https-shield/virustotal-key`), then system property
    `eblocker.httpsShield.virustotal.apiKey`, environment variable
    `EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_API_KEY`, and key file from
    `eblocker.httpsShield.virustotal.keyFile` or
    `EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_KEY_FILE` (default
    `/opt/eblocker-icap/keys/virustotal.key`, recommended mode `0600`,
    trimmed; missing or empty disables the lookup). `PUT` accepts a JSON
    object `{"apiKey": "..."}` with 16–128 characters from letters, digits,
    `.`, `_` and `-`; leading/trailing whitespace is ignored. The admin API
    returns only `{configured, source}` and never the key; the key is never
    logged. UI changes are applied dynamically through the existing
    `FeatureService` reload without restarting `icapd`; removing the UI key
    falls back to the remaining chain. If no key is configured, no request is
    made. Configuration backups include the UI key encrypted via the v7
    `CryptoService`/`@JsonEncrypt` convention; restore without the decryption
    password skips it with a warning.
  * Endpoint (tests/proxies): `eblocker.httpsShield.virustotal.endpoint` or
    `EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_ENDPOINT` (default
    `https://www.virustotal.com/api/v3/files/`).
  * Timeout: `eblocker.httpsShield.virustotal.timeoutMs` or
    `EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_TIMEOUT_MS` (default 4000 ms).
  * Request budget: `eblocker.httpsShield.virustotal.maxRequestsPerMinute` or
    `EBLOCKER_HTTPS_SHIELD_VIRUSTOTAL_MAX_REQUESTS_PER_MINUTE` (default 4/min;
    exceeding the budget returns `UNAVAILABLE` without a request).
  * In-memory cache: LRU, max 512 entries; `CLEAN`/`INFECTED` cached for 1 h,
    unknown (404) for 5 min; cleared when the effective API key changes.

  Rendered HTML pages are never sent to VirusTotal; only download candidates
  (`Content-Disposition: attachment`, dangerous/likely download content types,
  suspicious file names) within the 8 MiB scan limit are eligible. See
  [`docs/DATA_FLOW.md`](../docs/DATA_FLOW.md) for the external destination
  inventory.

## Logs and diagnostics

* Runtime log config: `/opt/eblocker-icap/conf/icapserver-log4j2.xml`
  (from `src/main/package/conf/icapserver-log4j2.xml`): rolling files
  `/var/log/eblocker/eblocker-system.log`, `eblocker-audit.log`,
  `icapserver-optimize.log` (1 MB × 5).
* Diagnostics: authenticated admin request triggers `diagnostics-report`
  script and creates `/opt/eblocker-icap/tmp/eblocker-diagnostics-report.zip`
  containing status, network, firewall, devices, DNS, update/registration
  status and logs. See [`docs/RUNBOOK.md`](../docs/RUNBOOK.md) §7 for the
  complete list and privacy notes.

## Related documentation

* [docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md) — ports, flows, data stores.
* [docs/DATA_FLOW.md](../docs/DATA_FLOW.md) — external services and privacy.
* [docs/RUNBOOK.md](../docs/RUNBOOK.md) — operations and troubleshooting.
* [docs/configuration-reference.md](../docs/configuration-reference.md)
  — every configuration key.
* [docs/GLOSSARY.md](../docs/GLOSSARY.md) — EN/DE terms mapped to code.
* [docs/adr/](../docs/adr/) — architecture decisions (Guice, Jetty/ICAP,
  Redis, security baseline, licensing).
