# eBlocker Operations Runbook

This runbook covers troubleshooting and recovery for an eBlocker appliance
running the packages built from this repository. Commands marked **[root]**
need root (or `sudo`). Paths/ports reflect the target state of the
modernization branch; verify on the specific appliance image where noted.

## 1. Services, units and ports

### Unit overview

Check overall state first:

```sh
systemctl --failed
systemctl status icapserver eblocker-tls-forwarder eblocker-quic-proxy certvalidator squid eblocker-coredns unbound redis-server
```

| Unit / process | Managed by | Notes |
| --- | --- | --- |
| `icapserver.service` | this repo (Debian package) | Java backend, user `icapd`, `Restart=on-failure`, `UMask=0027`; starts after `redis-server`, `arpread`, `arpwrite`. |
| `eblocker-tls-forwarder.service` | this repo (Debian package) | Static Go uTLS/HTTP2 upstream forwarder, user `icapd`, loopback `127.0.0.1:3129`, ordered before `squid.service`; enabled/restarted by package `postinst` on install/upgrade; `GOMEMLIMIT=128MiB`, `MemoryMax=256M`. |
| `eblocker-quic-proxy.service` | this repo (Debian package) | Static Go QUIC/HTTP3 MITM proxy, user `icapd`, dual-stack UDP `:3140`, ICAP backend `127.0.0.1:1344`, ordered after `network-online.target` and `icapserver.service`; filters HTTP/3 requests and WebSocket/WebTransport Extended CONNECT tunnels via ICAP REQMOD/RESPMOD, rejects 0-RTT early data with `425 Too Early`, handles ECH with `retry_configs`, and rejects generic CONNECT/MASQUE with `405`; tunnel handshake RESPMOD treats only an exactly equivalent ICAP 200 (status, body, end-to-end headers) as unchanged, and normal closes/deadlines are not logged as errors; condition-gated on `keys/ssl/eblocker.cert`/`eblocker.key` and started by `eblocker-quic-proxy.path` after `ssl-enable`; `GOMEMLIMIT=128MiB`, `MemoryMax=256M`. |
| `eblocker-quic-proxy.path` | this repo (Debian package) | Watches both CA files with `PathChanged=` and activates `eblocker-quic-proxy.service`; enabled by package `postinst`, stopped/disabled by `prerm`/`postrm`. |
| `certvalidator.service` | this repo | User `certvalidatord`, `UMask=0077`; reads `/opt/eblocker-network/certificate-validator/bin/certificate-validator.properties`; port 7443; `After=`/`Wants=eblocker-coredns.service`; CRL/OCSP address fallback tries all validated addresses IPv4-first while preserving Host/SNI and failing fast on TLS errors. |
| `eblocker-updater.service` | this repo | Root; runs `apt-get update` + `dist-upgrade`, stages/restarts services in a controlled drain phase; `OnSuccess=eblocker-reboot.service`. |
| `eblocker-reboot.service` | this repo | Gated reboot: coalesces pending reboot requests, bounded quiet wait, connection drain, forced recovery path; only reboots when needed. |
| `eblocker-reset.service` | this repo | Oneshot USB reset/recovery/status handler (`eblocker-reset.sh`). |
| `eblocker-network-config-import.service` | this repo | Network config import from USB backup before network starts. |
| `eblocker-usb-detect@.service`, `eblocker-usb-mount.service` | this repo + udev | USB vfat/exfat automount for backups/reset triggers. |
| `squid` | distribution/eBlocker Squid package | Proxy 3128/3130; config `/etc/squid/squid.conf` generated and copied by `squid_reconfigure` (uses `systemctl is-active/reload` + pidfile/service fallback since 4.6.10, no `pidof`/procfs); `NoNewPrivileges=true`/sandbox via source unit and baseconfig drop-in, version-hiding enabled; `wait-for-certvalidator` waits up to 240 s and `TimeoutStartSec=300s` covers slow certvalidator cold starts (package `7.8-1+eblocker4`). |
| `eblocker-coredns` | eblocker-coredns package `0.9-14` | DNS on 5300 including `localzones`, `strictrefuse` (strict Tor outage REFUSED view) and `cachestats`/windowed `dns_cache_bins` for DNS cache hit/miss/restart statistics (see `docs/ARCHITECTURE.md`; 0.9-14 is required for strict Tor and cache bins); hardened unit (`NoNewPrivileges=true`, `ProtectSystem=strict`). |
| `unbound` | Debian package (dependency of `eblocker-coredns` 0.9-14) | Local DNSSEC validator on `127.0.0.1:5354`; reads `/etc/unbound/unbound.conf.d/eblocker-dnssec.conf` (`hide-identity`/`hide-version` yes), hardened drop-in from `eblocker-coredns`, root trust anchor in `/var/lib/unbound/root.key`; restarted by the CoreDNS package `postinst`. |
| `redis-server` | Debian package | Redis on 127.0.0.1:6379; data in `/var/lib/redis`. |
| `tor@eblocker` | Debian Tor + eblocker-baseconfig postinst | Uses `/etc/tor/torrc-eblocker`; control 9051, DNS 9053, TransPort 12346. |
| `openvpn@eblocker` | Debian OpenVPN + eBlocker Mobile | Config `/etc/openvpn/eblocker.conf` (symlink to packaged config), UDP 1194, `tun33`. |
| `wg-quick@wg0.service` | Developer WireGuard Lite/Full experiment (helper `wireguard-server-control`) | Only active while Developer Mode is active and the experiment mode is `LITE` or `FULL`; never enabled at boot, started/stopped by the backend; config/keys/ULA `/etc/wireguard/wg0.*` (0700/0600), UDP 51820, IPv4 `10.13.13.0/24` in Lite and dual-stack IPv6 ULA/MTU 1280 in Full (Phase 2b). |
| `isc-dhcp-server` | Debian package | Enabled only in local DHCP network mode. |
| `arpread`/`arpwrite`/DHCP helpers (`eblocker-network-tools`) | eblocker-network-tools package | Exchange ARP/DHCP/IPv6 messages over Redis pub/sub. |
| `eblocker-led` | external package | LED service on localhost:9000 (verify on image). |

### Ports and quick health checks **[root]**

```sh
ss -lntup
curl -sS http://127.0.0.1:3000/api/adminconsole/systemstatus | head
nc -z 127.0.0.1 1344 && echo "ICAP up"
nc -z 127.0.0.1 3129 && echo "TLS forwarder up"
nc -z 127.0.0.1 7443 && echo "certvalidator up"
redis-cli ping
redis-cli get version
systemctl status squid --no-pager
```

Ports: HTTP 3000, HTTPS 3443, ICAP 1344, TLS forwarder 127.0.0.1:3129, QUIC
proxy UDP 3140, Squid
3128/3130/3132 (`macssl`), cert-validator 7443, CoreDNS 5300, Redis 6379, domain blocking
service 7777, plus optional
internal listeners 3001/3002 (SSL tests), 3003/3004 (parental-control
redirect), 9051/9053/12346 plus loopback 127.0.0.1:12347 (Tor HTTPTunnelPort for TOR_PROBE `tor_transport`), 1194/udp (OpenVPN), 9000 (LED), and
51820/udp only while the developer WireGuard Lite/Full (Phase 2b) experiment is active.
See [ARCHITECTURE.md](ARCHITECTURE.md) for evidence and source paths.

## 2. Logs and rotation

| Path | Content | Rotation / evidence |
| --- | --- | --- |
| `/var/log/eblocker/eblocker-system.log` | Main backend log (log4j2), `STATUS`/application messages. | RollingFile, 1 MB, max 5 (`icapserver-log4j2.xml`). |
| `/var/log/eblocker/eblocker-audit.log` | `FILTER_LOG` audit entries (blocking events). | RollingFile, 1 MB, max 5. |
| `/var/log/eblocker/icapserver-optimize.log` | `OPTIMIZE` logger (processor timing when enabled). | RollingFile, 1 MB, max 5. |
| `/var/log/eblocker-updater/install-eblocker-updates.log` / `.errors.log` | stdout/stderr of updater service (latest run; preserved after service stop). | Root-only `0700 root:root` directory (packaged, ensured by postinst, `LogsDirectory=eblocker-updater` + `LogsDirectoryMode=0700`) so `icapd` cannot plant symlinks/FIFOs; postinst migrates legacy regular single-link root-owned logs from `/var/log/eblocker` without following links. systemd `StandardOutput=append:` / `StandardError=append:` and unit `UMask=0077` keep logs root-only; `install-eblocker-updates.sh` truncates both once at startup via `O_NOFOLLOW`/`fstat` validation (regular, single-link, owned, non-blocking) keeping each log bounded to one run and refusing symlinks, FIFOs, hardlinks, directories and foreign-owned paths fail-safe. |
| `/var/log/eblocker-updater/recover-eblocker-updates.log` / `.errors.log` | Update recovery run. | Root-only directory; `updates-recovery-start` uses `updater-log-run` (`O_NOFOLLOW`, regular/owner/link checks) with append/truncate semantics per recovery run. |
| `/var/log/eblocker-updater/eblocker-reboot.log` / `.errors.log` | Reboot gate output. | Root-only directory; systemd `StandardOutput=append:` / `StandardError=append:` and `UMask=0077`. |
| `/var/log/eblocker-dhcp/lastreceived_dhcp_ip.log` | Last DHCP BOUND event on eth0. | Written by dhclient hook `updateIP` through `/opt/eblocker-baseconfig/bin/eblocker-dhcp-log` (`O_NOFOLLOW`/`fstat`, regular single-link root-owned, no shell redirect) in the packaged root-only `0700 root:root` `/var/log/eblocker-dhcp` directory (jdeb directory entry, `/lib/tmpfiles.d/eblocker-dhcp.conf`, baseconfig postinst ensure; helper safely creates a missing dir). Legacy `/var/log/eblocker/lastreceived_dhcp_ip.log` is migrated race-safely by postinst; the old stock `updateIP` conffile is replaced atomically with a backup at `/etc/dhcp/updateIP.legacy-stock.bak`, while locally modified conffiles are preserved with a warning (hardened stock remains at `/opt/eblocker-baseconfig/share/updateIP` and `updateIP.dpkg-dist` for manual merge). **Locally modified hooks remain on the old insecure shell-redirect path `/var/log/eblocker/lastreceived_dhcp_ip.log` until merged** (tracked residual R-1). |
| `/var/log/certvalidator/certificate-validator.log` | Certificate validator log. | RollingFile, 1 MB, max 5. |
| `/var/log/squid/cache.log` | Squid cache/error log; also source of SSL error detection. | Distribution logrotate (hourly rotation configured by eblocker-baseconfig postinst). |
| `/var/log/openvpn.log`, `/var/log/openvpn-status.log` | OpenVPN server/client log and status. | Configured in `openvpn-server.conf`; packaged logrotate. |
| `/var/log/sysstat/*` | `sysstat` history (enabled by postinst); copied into diagnostics. | Distribution sysstat rotation. |
| `journalctl` | systemd journal for all services. | System journald policy. |
| `/var/log/apt/` | apt history/term logs; copied into diagnostics. | Distribution rotation. |

Useful commands:

```sh
tail -f /var/log/eblocker/eblocker-system.log
journalctl -u icapserver -u certvalidator -u squid -u eblocker-coredns -n 200 --no-pager
journalctl -u tor@eblocker -u openvpn@eblocker -n 200 --no-pager
```

To enable verbose HTTP controller stack traces temporarily, uncomment the
`org.eblocker.server.http.server.ExceptionLogger` logger in
`/opt/eblocker-icap/conf/icapserver-log4j2.xml` and restart `icapserver`.
For Netty memory pool debugging, uncomment `PooledByteBufAllocator` in that
file. Restore the file afterwards.

## 3. Redis data, keys and migrations

* Current schema version key: `redis-cli get version`.
* Migrations live in
  `eblocker-icapserver/src/main/java/org/eblocker/server/common/data/migrations/`
  (`SchemaMigrationVersion1` … `SchemaMigrationVersion48`). They run
  automatically at backend startup when `version` differs from the code's
  target version. Migrations are forward-only and must handle skipped
  releases; never edit `version` by hand to skip a migration.
* Common keys/patterns (see `eblocker-docs/DataModel.md` and
  [ARCHITECTURE.md](ARCHITECTURE.md)):
  * devices: `device:<MAC>` hashes; `gateway`, `networkState`, `dhcpRange`,
    `ssl_enabled`, `clean_shutdown`
  * entities: `<ClassName>:<id>` JSON strings and `<ClassName>:sequence`
    counters (e.g. `UserModule:`, `UserProfileModule:`,
    `AppModuleDetails:`, `FilterStoreConfiguration:`)
  * `ProductInfo:0`, `consolePassword`, `DnsServerConfig`,
    `EblockerDnsServerState`, `DynDnsConfig`, `MessageContainer:<id>`
  * `token_revocation_epoch` (JWT revocation epoch, see
    `TokenRevocationService`; incremented on credential changes)
  * stats: `dns_stats:...`, `pattern_stats:...`, `stats_total:...`
  * events: `events`, `event_last_seen`
* Pub/sub channels (constants in `Channels.java`):
  `arp:in`, `arp:out`, `dhcp:in`, `dhcp_ip:in`, `ip6:in`, `ip6:out`,
  `dns_config`, `features:in`, `vpn_address_update:in`,
  `vpn_profile_status:<id>:in`.
* Inspect safely:

  ```sh
  redis-cli DBSIZE
  redis-cli get version
  redis-cli keys 'FilterStoreConfiguration:*' | head
  redis-cli get DnsServerConfig | head -c 500
  ```

  Avoid `KEYS *` on production appliances (blocks Redis); prefer `SCAN` or
  targeted keys. Do not modify keys manually while `icapserver` is running.

### Redis persistence and automatic backups

* Redis snapshot directory: `/var/lib/redis` (`redis.snapshot.directory`);
  dump file `dump.rdb`.
* Backend `RedisBackupService`: checks Redis at startup (starts it via
  `redis-service start` if needed); if `dump.rdb` is corrupt, restores the
  newest valid `dump.rdb.N` or temporary snapshot and restarts dependent
  services. Every 60 s it copies a changed `dump.rdb` to `dump.rdb.<id>`
  and keeps the newest 5 (`redis.backup.max=5`), validating with
  `redis-check-rdb`/`redis-check-dump`.
* Helper scripts (run via `script_wrapper` as root, or directly as root):
  `redis-service {start|stop|status|restart}`, `redis-backup backup|restore|delete <file>`,
  `redis-check <file>`.

**Restore manually from a backup:**

```sh
# [root] choose a valid backup first
/opt/eblocker-icap/scripts/redis-check dump.rdb.3
# inspect list in /var/lib/redis
systemctl stop icapserver
systemctl stop redis-server
cp -a /var/lib/redis/dump.rdb /var/lib/redis/dump.rdb.before-restore
/opt/eblocker-icap/scripts/redis-backup restore dump.rdb.3
chown redis:redis /var/lib/redis/dump.rdb
systemctl start redis-server
/opt/eblocker-icap/scripts/redis-check dump.rdb
systemctl start icapserver
journalctl -u icapserver -n 100 --no-pager
```

If the database is lost entirely, the backend runs migrations from an empty
database to schema 48 (appliance starts at the activation/first-run flow).
Factory reset clears `/var/lib/redis/*` and registration/keys — see §6.

## 4. Backup and restore

### Configuration backup (`.eblcfg`)

* UI: Settings → System → Backup → export/import ("Einstellungen
  wiederherstellen"). `ConfigurationBackupController` /
  `ConfigurationBackupService` produce a JAR (current export format **v7**;
  v6 archives remain readable) containing:
  HTTPS keys, app modules (trusted apps), users, blockers, Tor config,
  OpenVPN server and client profiles, registration (device/license data),
  DNS settings, general settings (including product info), network config,
  the developer WireGuard experiment server + provider state
  (`eblocker-config/wireGuardState.json`) and the HTTPS suggested-exception
  stores/audit (`eblocker-config/sslExceptions.json`).
* Export requires a non-empty backup password. v7 derives random-salt
  PBKDF2-HmacSHA256 auth/encryption keys (120,000 iterations, 32-byte salt,
  domain separated), authenticates manifest `Backup-Auth-*`/
  `Backup-Encryption-*` metadata and all entries with HMAC-SHA256, and
  encrypts private provider values per value with AES-256-GCM (fresh 12-byte
  IV, 128-bit tag). Verification runs before providers; tampered archives or
  manifest return HTTP 400 `integrity_failed`, wrong/missing passwords return
  `invalid_password`/`password_required`. Legacy v1–v5 archives require
  explicit `allowUnsigned=true` (UI warning + confirmation); legacy archives
  carrying auth metadata are rejected (`integrity_failed`).
* **User-facing scope (Settings → System → Backup page help and inline help
  center, DE/EN):** there is no per-area scope selection in the UI; every
  current v7 export covers the full scope described above, including device
  records with their saved IP addresses, online status and `lastSeen`
  (`users.json`; on import saved IPs are cleared, devices are rediscovered,
  while the exported device status fields are persisted by `updateDevice`).
  The help documents both paths (file download/import and USB write to a
  vfat/FAT32 or exFAT stick, then USB boot restore on a fresh installation
  with `eblocker-config.eblcfg` in the stick root), the backup password as the
  only password for certificates and selected secrets (there is no separate
  certificate password; it is not the admin password, is mandatory for v6/v7
  even with `includeKeys=false`, and cannot be recovered), and the restore
  steps (verify, import, reboot; restoring an admin password hash logs out
  pre-restore sessions, and a passwordless backup removes the current admin
  password; the USB stick must be removed before reboot and the boot restore
  does not unmount it automatically). Format v7 authenticates the whole
  archive with HMAC-SHA256 and encrypts selected secret values with
  AES-256-GCM (HTTPS CA/renewal CA, eBlocker Mobile OpenVPN keys and shared
  secret, VPN client configuration including source configuration, parsed
  options and inline profile contents, VPN client login passwords and
  external profile files, registration keystore password, admin password
  hash, VirusTotal API key, WireGuard server private key, server peer
  private/preshared keys, WireGuard provider profile private keys and peer
  preshared keys, HTTPS exception hosts/labels/device IDs/actor refs/
  dismissal keys/audit snapshots); most other configuration data (users, devices, DNS,
  network and general settings) remains plaintext JSON in the archive
  (known limitation — treat every backup as sensitive). Older archives that
  store the VPN client configuration in plaintext remain readable.
  Explicitly documented as **not** included: central
  domain rules, the local licence entitlement (provisioned on the device),
  and runtime data (events, logs, diagnostics, statistics, recordings,
  DNS/filter caches). Scope per supported version: v7 current; v6 readable
  with password; v1–v5 legacy unsigned with explicit confirmation and
  version-dependent content (v1 apps, v2 + devices, v3 + Tor, v4 + HTTPS
  keys, v5 full). Factory reset requires a current complete v7 export
  verified with its password and an unchanged configuration; cancel/file
  change revokes the verification.
* `includeKeys=false` still requires the password and verifies the archive,
  but skips key providers (`NO_PASSWORD_*` warnings; CA/JKS/truststore files
  stay unchanged). Treat **every** backup as sensitive.
* **Backup format detection (#94):** the archive format is detected
  explicitly from manifest metadata and entries, not from the version
  number alone. Shedowe v1–v5 (legacy unsigned), `VERSION_6_SIGNED`
  (legacy-CA signed v6) and `VERSION_7_ENCRYPTED` archives remain supported.
  The legacy eBlocker fork's `VERSION_6_WITH_WIREGUARD` format — version 6
  with `eblocker-config/wireGuard.json` — is rejected with an explicit
  localized unsupported-format error (`UNSUPPORTED_FORMAT`,
  `adminconsole.config_backup.error.unsupported_format`) on upload/verify/
  import before any teardown or provider runs. Unknown or ambiguous formats
  (e.g. version 6/7 without authentication metadata), foreign/extra entries
  (including `wireGuard.json` in a Shedowe v6/v7 archive or the Shedowe
  `wireGuardState.json` entry in a v6/v5 archive) and out-of-order/duplicate
  entries are rejected the same way; the complete archive is validated with
  a dry-run pass before the restore teardown hook or any provider mutation,
  so a rejected archive can never partially delete or import devices, users,
  profiles or settings. Older v7 archives without `wireGuardState.json`
  remain readable and simply trigger the WireGuard teardown/wipe; older v7
  archives without `sslExceptions.json` remain readable and leave the existing
  HTTPS exception stores untouched.
* **Developer WireGuard experiment (Phase 3c):** v7 backups include
  `eblocker-config/wireGuardState.json` with the server state (experiment
  mode `AUS`/`LITE`/`FULL`, endpoint, server private/public key, ULA `/64`,
  peers with IDs/names/keys/IPv4/IPv6/routing/LAN/device assignment and the
  peer ID sequence) and the provider state (all profiles incl. addresses,
  DNS servers/`dnsMode`/`acceptDnsLeak`, MTU, routing mode/custom CIDRs,
  kill-switch, device IDs, peers with endpoint/keepalive/PSK, persisted
  enabled-profile intent (`enabledProfileId`) and profile ID sequence;
  runtime-only `activeProfileId`/`runtimeState` are not exported). All
  WireGuard private/preshared keys and the server private key are encrypted
  with the backup password (`@JsonEncrypt` + AES-256-GCM); no plaintext key
  appears in a v7 archive.
  Restore first quiesces and wipes the running server/provider (stop `wg0`/
  `wg1`, clear helper config/keys, tables/rules/guard marks, DNS resolvers,
  Squid ACLs, firewall) and validates profiles/CIDRs/keys, device existence,
  Tor/VPN Connect device conflicts and server↔provider exclusivity before
  applying restored persisted state. Restored IDs and the peer/profile ID
  sequences are preserved so revoked/deleted peers stay absent and their IDs
  are not reused; devices/users restored by the same archive retain their
  provider profile assignment and server peer `deviceId` assignment. Runtime
  restarts only when Developer Mode is active (server FULL applies the boot
  IPv6-prerequisite fail-closed rule; provider starts its enabled profile
  over the restored routes/tables/guard/firewall); a start failure leaves
  the server `AUS` or provider disabled with no stale runtime/rules. When
  Developer Mode is inactive the persisted intent is stored but no runtime
  starts. `includeKeys=false`/passwordless import omits both blocks with
  warnings `NO_PASSWORD_WIREGUARD_NOT_IMPORTED` and
  `NO_PASSWORD_WIREGUARD_PROVIDER_NOT_IMPORTED` and leaves the server `AUS`
  and provider disabled (teardown still wipes stale state). Export without a
  CryptoService fails closed with `EncryptionUnavailableException` and never
  writes plaintext keys. Factory reset, Developer Mode deactivation and
  explicit reset still force full WireGuard teardown and wipe.
* **HTTPS suggested exceptions (#101):** v7 backups include
  `eblocker-config/sslExceptions.json` (format marker
  `shedowe-ssl-exceptions-backup-v1`, schema version 1; missing/zero schema and
  null lists default tolerantly, future/negative schema versions are rejected)
  with exact exceptions, temporary exceptions
  (`ALL_DEVICES`/`DEVICES`, `ACTIVE`/`EXPIRED`/`REVOKED`), suggestion
  dismissals and the last 50 audit entries (24 h undo expiry, undone state and
  undo `before` snapshots preserved). Hosts, labels, device IDs, actor refs,
  dismissal keys and audit snapshots are encrypted per value with the backup
  password (`@JsonEncrypt` + AES-256-GCM); only allowlisted metadata is stored
  and Squid ACL artifacts/secrets are never exported. Restore validates host/
  IP/scope/device IDs, timestamps against the restore clock (temp lifetime
  max 60 min, undo window max 24 h, future/missing/overlong timestamps
  clamped/expired), drops invalid/foreign or over-cap entries/fields with
  warning `SSL_EXCEPTIONS_PARTIALLY_IMPORTED` (caps: 20 active temp, 64
  distinct active hosts, 100 inactive temp, 50 audit, 1000 exact, 1000
  dismissals, 256 device IDs per entry, bounded IDs/text; duration clamped
  1–60 min; expired ACTIVE temporaries become `EXPIRED`; inactive entries
  beyond 24 h/100 are pruned with warning on restore but omitted from fresh
  exports). Missing existing device IDs in temp/audit entries are preserved
  (live stores can retain them after device deletion; ACLs simply have no
  address for the missing device); malformed device IDs are filtered with
  warning and a DEVICES temp entry with no valid device is dropped. Restore
  validates undo `before` snapshots strictly per key/type/id match, replaces
  the stores atomically (save/artifact failures roll back all stores and ACLs),
  regenerates exact/temp ACL artifacts and triggers a Squid reload.
  `includeKeys=false` warns `NO_PASSWORD_SSL_EXCEPTIONS_NOT_IMPORTED` and leaves
  existing exceptions untouched. Older v7 archives without the entry leave
  existing exceptions untouched without warning.
* **Completeness and license data:** the 13 modules include general network
  configuration (`network.json`, including `routerAdvertisementsEnabled` and
  `privacyExtensionsEnabled`; legacy archives without the latter preserve the
  target value, and an automatic backup without a gateway preserves the target
  gateway) and it is restored both by normal imports and by the USB
  start-restore path. Registration backup exports distinguish local-license
  mode (`localLicense=true`, state `OK_UNREGISTERED`, no device/license
  credentials) and unregistered cloud devices from an actually backed-up
  registration (`registrationBackedUp=true`); export results warn when only
  local entitlement or no registration credentials are saved. A local
  license is provisioned on the device and is not transferred by a backup.
  Only the informational `LICENSE_LOCAL_ONLY_NOT_BACKED_UP` notice is allowed
  for factory-reset verification; all other export warnings still block.
  Blocker refresh metadata (`lastUpdate`, `updateStatus`) is excluded from the
  live fingerprint, while `enabled`, rules, contents and settings remain
  hashed and block reset when changed.
* Restoring a backup exported without a console password (passwordless
  backup) clears the current admin password and revokes all tokens (token
  epoch advances). Any import that restores the console password hash
  returns `sessionInvalidated=true`; the UI closes the dialog/view, preserves
  the completion state in workflow/session state, logs in again and returns
  to the reboot/completion step instead of asking for the backup password a
  second time. `GET /api/adminconsole/restore/status` reports
  `backupAvailable`, `importCompleted` and import warnings for the USB path;
  see `VM_BACKUP_SECURITY_FIXES.md` §6 and ADR-0017.
* File name on USB/external disk: `eblocker-config.eblcfg` in
  `/opt/eblocker-icap/mnt` (`external.disk.*` config).
* Verify/import via UI: `verify` and `import` API endpoints; the import
  runs provider-by-provider and reports warnings (e.g. missing password for
  encrypted keys).
* To export/restore manually via API, authenticate as admin console and use
  `/api/configbackup/export`, `/download`, `/upload`, `/verify`, `/import`
  (see `ConfigBackupService.js`); prefer the UI to avoid inconsistent state.
  Stop/avoid concurrent updates while importing.

### Restore from USB at boot

1. Place `eblocker-config.eblcfg` in the root of a vfat/exfat USB drive.
2. Attach the drive while the eBlocker boots or before network
   configuration is needed. udev mounts the first vfat/exfat USB partition;
   `eblocker-network-config-import.service` runs `NetworkConfigImportApp`,
   and `RestoreFromBackupService` reads network + locale settings from the
   backup (no Redis needed yet).
3. After boot, open the UI; it prompts for the backup password and imports
   the remaining configuration. `RestoreFromBackupController` exposes
   availability/verify/import/cancel/status endpoints. After a successful
   import the backend marks the import completed, so a re-login shows the
   completion/reboot step (with warnings) without asking for the password
   again; Cancel exits the restore view without a second import.
   `GET /api/adminconsole/restore/status` exposes this state.
4. If network configuration cannot be read from the backup, the backup is
   ignored and the normal network flow continues. `apply_network_configuration`
   validates the staged resolver (zero or more IPv4/IPv6 `nameserver` lines)
   before replacing `/etc/network/interfaces`; under `ProtectSystem=strict`
   the existing `/etc/resolv.conf` is rewritten in place (inode, mode `0644`
   and owner `root:root` restored, write verified and rolled back on failure),
   a missing target is created before interfaces are touched, and invalid
   resolver input leaves all system files unchanged. After USB import the
   public CA certificate endpoints (`/api/ssl/caCertificate.crt` and the
   Firefox variants) serve the CA even while the restored device has not been
   rediscovered yet; SSL is only auto-enabled for a known device.
* HTTPS CA export uses password-independent PEM in current backups. Backups
  created by older versions may contain a raw JKS CA protected with the old
  shared password; to restore such a backup, temporarily set
  `ca.keystore.legacy.password` in
  `/opt/eblocker-icap/conf/configuration.properties` for that restore (the
  old default is no longer shipped) and remove it afterwards.

### Backup of the whole appliance (operator level)

For a full disaster copy outside the UI: back up
`/opt/eblocker-icap/registration/`, `/opt/eblocker-icap/keys/`,
`/var/lib/redis/dump.rdb` (consistent snapshot), and optionally
`/opt/eblocker-icap/conf/configuration.properties` and
`/etc/eblocker-device.properties`. Restore these with the same ownership and
permissions described in §8. Backups contain secrets; store encrypted and
access-controlled.

## 5. Updates and recovery

### Normal update flow

* UI: Settings → System → Update → check/download/install; or automatic
  updates during the configured nightly window (`update.automatic.config`,
  default `{"beginHour":2,"beginMin":30,"endHour":4,"endMin":30}`).
* Backend `DebianUpdater` calls scripts via `script_wrapper`:
  * check: `updates-check` → `/opt/eblocker-icap/bin/updates-check.sh`
    (`apt-get -y update`; `apt-get -y --just-print dist-upgrade`).
  * download: `updates-download-start` →
    `/opt/eblocker-icap/bin/updates-download.sh`
    (`apt-get -y update && apt-get -y --download-only dist-upgrade`).
  * install: manual (UI/API) updates call `updates-start` → clears any
    automatic-update marker → `systemctl start eblocker-updater.service`;
    automatic updates call `updates-start-automatic` → touches
    `/run/eblocker-updater-automatic` → starts the same unit. The unit runs
    `install-eblocker-updates.sh` (`apt-get -y update`, refuses removal of
    `eblocker-icapserver`/`eblocker-ui`, optionally waits for quiet network
    only for automatic runs, then `apt-get -y` with
    `-o Dpkg::Options::=--force-confdef` and
    `-o Dpkg::Options::=--force-confold` for `dist-upgrade`, `apt-get clean`,
    `sync`). The non-interactive conffile options keep existing configuration
    files and prevent dpkg prompts (for example `initramfs.conf` during
    base-OS upgrades); `--just-print` in `updates-check.sh` and
    `--download-only` in `updates-download.sh` do not unpack/configure
    packages and are unaffected. During the run, maintainer scripts stage
    service restarts instead of restarting mid-install (see “Restart
    bundling, reboot gating and drain” below). On success,
    `OnSuccess=eblocker-reboot.service` runs the gated reboot script, which
    only reboots when a pending reboot was recorded (genuine base-OS/kernel/
    libc/systemd package need or `/run/reboot-required` flag), waits for a
    bounded quiet window, drains connections and clears the flags only after
    `systemctl reboot` succeeded.
  * repo: default local mode uses the self-hosted signed APT repository
    (`tools/apt-server/`, `http://10.0.2.2:18090/eblocker` in dev/test;
    `docs/APT_SERVER.md`) without a license client certificate; cloud opt-in
    (`registration.cloud.enabled=true`) uses `https://apt.eblocker.org` with
    apt client cert `/opt/eblocker-icap/keys/license.cert` + `.key` (only if
    present; update scripts guard `chown`).
* Default local license mode (`registration.cloud.enabled=false`) uses local
  `FAMLFT`/`OK_UNREGISTERED`, treats it as valid for updates
  (`invalidLicense=false`, `deviceReady` works without license files), and
  skips cloud license upgrade checks; `license.{cert,key}` are not required.
* License upgrade check (`RegistrationService.checkAndExecuteUpgrade`) is
  invoked only in cloud opt-in mode during updates/automatic updater.
* `eblocker-lists` apt package is pinned for non-PRO licenses
  (`pin-eblocker-lists`/`unpin-eblocker-lists`, file
  `/etc/apt/preferences.d/01-eblocker-lists`, version config
  `eblocker-lists.pinning.version`). Check pin state with
  `apt-cache policy eblocker-lists` and `/etc/apt/preferences.d/`.

### Quiet-network deferral for automatic updates

Automatic (timer-triggered) updates start via `updates-start-automatic`, which
sets `/run/eblocker-updater-automatic` before starting
`eblocker-updater.service`. `install-eblocker-updates.sh` consumes the marker
before `apt-get update`/the plan simulation (so an `apt-get update` failure,
plan-simulation failure or removal refusal never leaves it behind; if
`systemctl start` fails, the start script removes it as well). Download and
installation are separated: after `apt-get update` and the plan simulation
(including the removal guard), package files are downloaded with
`apt-get -y --download-only dist-upgrade` (download traffic is not deferred;
a download failure aborts without installing), and only then, if the simulated
plan installs/removes anything other than list-only packages, does an
automatic run wait for a quiet receive period before installing from the
cached packages with `apt-get -y --no-download ... dist-upgrade`:

* Sampling every **5 s** over the aggregate receive bytes of non-virtual
  interfaces (`/proc/net/dev`, `lo` and `veth*`, `docker*`, `br-*`, `tun*`,
  `tap*`, `wg*`, `tailscale*`, `virbr*`, `cni*`, `flannel*`, `kube*`,
  `podman*`, `dummy*`, `zt*` are excluded to avoid double counting).
* A sample counts as active traffic when the receive rate is **>= 8 KiB/s**
  (64 kbit/s, default `EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB=8`) or the counter
  decreases/rolls over; active traffic resets the quiet timer. After **30 s**
  without active traffic (`EBLOCKER_QUIET_UPDATE_WINDOW`) the installation
  proceeds; it is bounded to **900 s** (`EBLOCKER_QUIET_UPDATE_MAX_WAIT`).
  The 8 KiB/s default intentionally covers typical 128–192 kbit/s audio
  streams (16–24 KiB/s) as well as video without treating normal idle
  appliance traffic as busy.
* **Manual updates** (Settings → System → Update → Update now) use
  `updates-start`, clear the automatic marker and install immediately without
  waiting. If an automatic run is already inside the wait loop, `updates-start`
  additionally touches `/run/eblocker-updater-now`; the loop checks this
  marker before and after each sample (at most one `EBLOCKER_QUIET_UPDATE_INTERVAL`
  later, default 5 s), clears it and proceeds immediately with the log line
  `Update: waiting for quiet network: manual update requested, proceeding ...`.
  `POST /api/adminconsole/updates/status` with `{"updating":true}` while
  `getUpdateStatus()` is `UPDATING` now calls `requestImmediateUpdate()`, which
  invokes `updates-start` so an explicit immediate installation also preempts a
  waiting automatic run at the next sample. The Updating view exposes this as
  an “Install now” / “Jetzt installieren” button while
  `waitingForQuietNetwork` is true (disabled pending state, error alert,
  polling continues; no action is shown for downloading, checking or recovery
  states).
  `EBLOCKER_QUIET_UPDATE=0` disables the wait for automatic updates as well.
* **Log/UI:** the install log (`/var/log/eblocker-updater/install-eblocker-updates.log`)
  contains `Update: waiting for quiet network: active traffic, deferring
  automatic installation for up to ...`, `... network quiet, proceeding ...`,
  `... deferral limit reached ...`, `... manual update requested, proceeding ...`,
  `Update: manual update, skipping quiet-network deferral`,
  `Update: quiet-network deferral disabled` or
  `Update: traffic counters unavailable, proceeding`. `DebianUpdater` captures
  all `Update:` status lines (and install progress lines) into
  `updateProgress`. The Updating view derives the wait state from the ordered
  progress lines: it shows “Waiting for a quiet network moment before installing
  the update.”
  (`Warte auf einen ruhigen Netzwerkmoment...`) plus a localized reason while
  the latest relevant state is waiting, and clears waiting as soon as a
  `network quiet, proceeding`, `deferral limit reached, proceeding`,
  `manual update requested, proceeding`, install-output line (`Get:`,
  `Preparing to unpack`, `Unpacking`, `Setting up`) or non-wait status line
  follows. The generic progress view and percentage then return; runs without
  any wait (no update, list-only, disabled, manual) never show the wait state.
* **Configuration:** `eblocker-updater.service` loads the optional environment
  file `EnvironmentFile=-/etc/default/eblocker-updater` (defaults shipped in
  `/etc/default/eblocker-updater`): `EBLOCKER_QUIET_UPDATE` (`1`/`0`),
  `EBLOCKER_QUIET_UPDATE_MAX_WAIT`, `EBLOCKER_QUIET_UPDATE_WINDOW`,
  `EBLOCKER_QUIET_UPDATE_INTERVAL`, `EBLOCKER_QUIET_UPDATE_THRESHOLD_KIB`
  (integers in `1..86400`; non-numeric, zero, oversized/overflowing values
  fall back to the defaults; leading zeros are accepted). Edit the file and
  start the next update (no unit override needed). The file is shipped as a
  dpkg **conffile** of `eblocker-icapserver`, so local edits (e.g.
  `EBLOCKER_QUIET_UPDATE=0` or a different threshold) are preserved across
  package upgrades instead of being overwritten by the packaged defaults.
  Settings changed through the admin update API
  (`GET /api/adminconsole/updates/status` / `autoupdate`,
  `POST /api/adminconsole/updates/automaticUpdatesConfig`, optional fields
  `quietUpdateEnabled`, `quietUpdateMaxWait`, `quietUpdateWindow`,
  `quietUpdateInterval`, `quietUpdateThresholdKib`) or through the Update page
  under Settings → System → Update (quiet-network section; effective values
  loaded from status, bounded 1–86400, saved together with the unchanged
  update time window; the set-time dialog still posts only the time window)
  are persisted in Redis and written atomically to
  `/opt/eblocker-icap/updater/settings.conf`
  (`0644 icapd:icapd`, directory `0750 icapd:icapd`, outside package-managed
  conffiles). The root updater reads this file at run time with a strict
  whitelist parser (regular file, max 4 KiB, only known keys and integers in
  `1..86400`, never sourced as shell code; symlinks/malformed values are
  ignored). **Precedence:** built-in defaults < `/etc/default/eblocker-updater`
  < admin-console settings file (present only after quiet settings were
  explicitly saved via the API; time-window-only requests preserve existing
  quiet settings). Factory reset removes the managed file. No dpkg conffile is
  modified by the API.
* **Limits/TOCTOU:** the heuristic cannot distinguish a video/audio stream
  from other traffic: foreign/LAN-client downloads also count (conservative,
  more false deferrals, never less safe). Interface exclusion is name-based;
  unknown virtual interfaces may still count. Only list-only or empty plans
  skip the wait; missing/unreadable counters proceed immediately; no packet
  contents, addresses or destinations are stored. The apt plan is simulated
  before downloading and re-checked after the wait (removal of
  `eblocker-icapserver`/UI is refused with the full plan logged); if the plan
  changed while waiting, updated packages are downloaded again and the plan is
  re-checked before installation. A TOCTOU window remains between the final
  re-check and the real `dist-upgrade` (same as before this feature); no apt
  lock is held during the wait (the download-only apt process has exited) and
  `updates-running` still prevents a second updater. Manual preemption takes
  effect at the next wait-loop check (at most one sample interval, default
  5 s), not synchronously. Each bounded quiet wait defaults to at most 900 s
  (`EBLOCKER_QUIET_UPDATE_MAX_WAIT`, max 86400 s): an automatic update can
  wait before installation, again before staged core service restarts (if no
  reboot is pending), and the gated reboot can wait a third time; at defaults
  that can total ~45 minutes, up to ~72 hours plus bounded drain at the
  configured maximum; `EBLOCKER_QUIET_UPDATE=0`, manual updates and
  `/run/eblocker-updater-now` / `/run/eblocker-updater-reboot-now` skip the
  respective waits.

### Restart bundling, reboot gating and connection drain

- **Updater-active markers:** `install-eblocker-updates.sh` creates
  `/run/eblocker-updater-running` (root-owned mode 0600, containing its PID)
  before apt operations and removes it via EXIT/TERM/INT/HUP traps;
  `recover-eblocker-updates.sh` keeps its PID marker during
  `dpkg --configure -a` (override path `EBLOCKER_UPDATE_RUNNING_MARKER` for
  tests); `eblocker-updater.service` sets `EBLOCKER_UPDATER_RUNNING=1` and
  has `ExecStopPost=/bin/rm -f /run/eblocker-updater-running`. The unit opens
  the updater logs with `StandardOutput=append:` / `StandardError=append:` so
  that systemd re-opening them for `ExecStopPost` on service stop does not
  truncate them; `install-eblocker-updates.sh` calls `truncate_updater_logs`
  once before its first log line to preserve per-run logs (bounded to one
  run) and latest-attempt error reporting (`updates-failed`). Stale markers
  from SIGKILL/timeout are additionally ignored/cleaned by PID/cmdline
  validation on the next start or maintainer-script run.
  `updates-start-automatic` writes its PID to
  `/run/eblocker-updater-automatic`. Maintainer scripts in
  `eblocker-icapserver`, `eblocker-baseconfig`,
  `eblocker-certificate-validator` and `eblocker-squid` treat an updater as
  active only when `EBLOCKER_UPDATER_RUNNING=1`, or a marker is a regular
  non-symlink file owned by the caller with mode 600/640/644 whose PID is
  alive and whose `/proc/<pid>/cmdline` matches `updates.sh`
  (`install-eblocker-updates.sh` / `recover-eblocker-updates.sh`) or
  `updates-start-automatic`; stale markers are removed and ignored so manual
  `dpkg`/`apt` keeps immediate restarts. When active, instead of
  `systemctl restart`/`try-restart`, the scripts append canonical unit names
  (`icapserver`, `certvalidator`, `eblocker-tls-forwarder`,
  `eblocker-quic-proxy`, `eblocker-quic-proxy.path`, `squid`) to the
  root-owned mode-0600 file `/run/eblocker-updater-restart-needed` (atomic
  write, deduplicated, allow-listed names only). `daemon-reload`/`enable` and
  dpkg state repair are never skipped. A pre-#184 updater run has no new
  marker/env so the new icapserver postinst performs the immediate
  `icapserver` restart bootstrap instead of staging without a controlled
  phase.
- **Pure eBlocker updates do not request reboot:** the old unconditional
  `touch /run/reboot-required` in the icapserver `postinst` was removed.
  After package installation, `classify_reboot_reasons` records a reboot need
  only when Debian’s package contract flagged `/run/reboot-required` /
  `/run/reboot-required.pkgs`, or the apt plan installs a kernel/base-OS/
  libc/systemd/initramfs/GRUB class package (`linux-image*`, `linux-base`,
  `libc6`, `libc-bin`, `systemd*`, `libsystemd0`, `udev`,
  `initramfs-tools*`, `grub-*`, `shim-*`, `kmod`, `dmsetup`, `busybox`;
  multiarch `:arch` suffixes are stripped before matching). Reasons are
  sanitized package tokens (`package-requested` plus package names), never
  packet/target data.
- **Controlled restart phase:** when no reboot is pending,
  `/opt/eblocker-icap/bin/updater-restart-services.sh` drains and restarts
  only staged units. For core staged units it performs a final automatic
  quiet wait (same bounded heuristic/settings; skipped for manual updates,
  manual preemption and `EBLOCKER_QUIET_UPDATE=0`), records drain state,
  stops Squid gracefully first (`shutdown_lifetime 10 seconds`), then stops
  TLS/QUIC frontends after Squid drained (Go proxies drain 5 s/10 s on
  SIGTERM), restarts staged units once in order `icapserver`, `certvalidator`,
  `eblocker-tls-forwarder`, `eblocker-quic-proxy`,
  `eblocker-quic-proxy.path`, and starts previously active frontends again
  (`squid` last). `icapserver.service` keeps its existing bounded
  `TimeoutStopSec=30s`. `updater-restart-services.sh` stop/start actions are
  bounded with `timeout` or a TERM→KILL fallback watchdog; failures/timeouts
  log and continue without hanging the update. If a reboot is pending, staged
  service restarts are deferred until the reboot (no double restart).
- **Reboot gating/coalescing:** reboot requests are coalesced in
  root-owned `/run/eblocker-updater-reboot-pending`
  (`pending=1`, sanitized `reason`, `requestedAt`, `automatic`,
  `state=pending|waiting|draining|rebooting`, `scheduledAt` epoch seconds)
  and `/run/reboot-required` is kept as the Debian package contract flag.
  `/opt/eblocker-icap/bin/eblocker-reboot.sh` (run by
  `eblocker-reboot.service`, `Type=oneshot`, `UMask=0077`,
  `TimeoutStartSec=90000s`) acquires `/run/eblocker-updater-reboot.lock`
  (root/current-user owned mode 0600; invalid owner/mode/symlink or open
  failure logs and fails closed; valid concurrent holder exits 0 as
  `already running` without clearing flags), coalesces reasons/earliest
  request, logs `Update: reboot pending: reason=...`, writes the latest
  deadline (`now + EBLOCKER_QUIET_UPDATE_MAX_WAIT`), waits for a quiet window
  using the same `/proc/net/dev` heuristic (manual pending or the separate
  `/run/eblocker-updater-reboot-now` preemption marker proceeds immediately;
  the marker is cleared on early/disabled-wait exits so it cannot remain stale),
  drains connections (Squid graceful stop, then QUIC/TLS stop after Squid),
  sets `drainState=rebooting`, calls `sync`, then `systemctl reboot`. Before
  drain and before reboot (and after wait) the gate defers/fails closed if a
  live updater marker or active `eblocker-updater.service` is detected and
  restores previously stopped frontends. On reboot-command failure — or any
  abort/signal exit after drain — previously active Squid/TLS/QUIC frontends
  are restarted in order TLS → QUIC → Squid before exiting non-zero. The
  pending file and `/run/reboot-required[.pkgs]` are cleared only after
  `systemctl reboot` returns success. `updates-start` during pending reboot
  (and no live updater marker) only touches `/run/eblocker-updater-reboot-now`
  and starts `eblocker-reboot.service` non-blocking (`systemctl --no-block`)
  so the HTTP request returns immediately while the oneshot gate continues
  its quiet wait/drain — it never starts apt/dpkg;
  `updates-start-automatic` skips while a reboot is pending. Manual
  preemption of an install wait still uses `/run/eblocker-updater-now`.
  Update recovery is rejected while a reboot gate is pending/quiet-waiting/
  draining/rebooting: `POST /api/adminconsole/updates/status
  {"recovering":true}` returns 409
  `adminconsole.updates.error.recoveryBlockedByPendingReboot`, and
  `recover-eblocker-updates.sh` independently fails closed on pending/flag,
  active `eblocker-reboot.service`, held gate lock or a live updater marker
  before touching dpkg. With no gate pending, recovery marks
  `/run/eblocker-updater-running` during `dpkg --configure -a` (so maintainer
  scripts stage restarts), then records a manual (`automatic=0`) pending
  reboot and invokes `eblocker-reboot.sh` so the safety reboot drains
  Squid → QUIC/TLS in order and preserves pending state/restores frontends on
  failure instead of calling `systemctl reboot` directly.
- **Drain limits:** `EBLOCKER_UPDATE_DRAIN_SECONDS` (new key in
  `/etc/default/eblocker-updater`, default `15`, bounded `1..300`) bounds
  service-stop/timeout actions. Squid closes remaining connections after
  `shutdown_lifetime 10 seconds`; TLS forwarder/QUIC proxy have 5 s/10 s
  graceful shutdown contexts; `icapserver` stops within its 30 s
  `TimeoutStopSec` (in-flight ICAP responses are not held beyond that).
  Missing `systemctl`, counters or failed stops are logged and skipped, so
  update/reboot never hangs indefinitely; reboot wait is always bounded by
  `EBLOCKER_QUIET_UPDATE_MAX_WAIT` (default 900 s, max 86400 s).
- **Additive status API (for frontend):** `GET
  /api/adminconsole/updates/status` and `/autoupdate` now include
  `rebootPending` (boolean), `rebootScheduledAt` (ISO timestamp of latest
  deadline or `""`), `rebootReason` (comma-separated sanitized tokens or
  `""`) and `drainState` (`idle|waiting|draining|restarting|rebooting`).
  Logs: `Update: reboot pending: ...`, `Update: draining connections ...`,
  `Update: restarting staged services: ...`, `Update: staged service restarts
  complete`, `Update: rebooting now: ...`; reboot gate output is appended to
  `/var/log/eblocker-updater/eblocker-reboot.log` and
  `/var/log/eblocker-updater/eblocker-reboot.errors.log` (installer phase lines are
  in `/var/log/eblocker-updater/install-eblocker-updates.log`).
- **UI:** the Update page shows a persistent “Restart pending” /
  “Neustart ausstehend” banner while `rebootPending` is true: localized reason
  classes from `rebootReason` (package contract flag, kernel/libc/systemd/
  initramfs/bootloader/kmod/dmsetup classes; unknown sanitized tokens are
  rendered as `Other system component (<token>)` / `Weitere Systemkomponente
  (<token>)`), the latest restart deadline (`rebootScheduledAt` formatted in
  the browser locale/timezone) with a live countdown, and an explanation that
  the appliance restarts after a bounded quiet-network wait at the latest by
  that time. The Updating view shows the same pending-reboot information and
  both views map `drainState` (`waiting`, `draining`, `restarting`,
  `rebooting`; unknown/transient states return to `idle`) with priority over
  normal update/quiet-wait text. The Updating view polls
  `GET /api/adminconsole/updates/status` every 2 s while mounted (and
  refreshes immediately after a reboot request) so live drain/reboot state
  comes from the runtime endpoint instead of the cached `/systemstatus`
  snapshot, which is used only for execution state/fallback; it keeps polling
  and holds the view while a reboot is pending. The Update page polls status
  every 5 s while pending. Both views ignore stale overlapping poll responses
  and stop timers on unmount. Normal “Update now” and the automatic-updates
  toggle are disabled while a restart is pending with explanatory hints. Both
  views offer “Reboot now” / “Jetzt neu starten” behind a confirmation dialog
  warning that active streams and connections may be interrupted; the action
  reuses `POST /api/adminconsole/updates/status {"updating":true}` (with
  pending reboot and no live updater, `updates-start` only touches
  `/run/eblocker-updater-reboot-now` and starts `eblocker-reboot.service`
  non-blocking via `systemctl --no-block`, never apt/dpkg), with
  pending/disabled state, error + retry and no
  double-trigger. The action is disabled with an explanation while an update
  check, download, recovery or local check preparation is active (backend
  `CHECKING`/`DOWNLOADING`/`RECOVERING` no-op path), and an unconfirmed
  request clears to a retryable error after 20 s instead of hanging on
  “Restart requested…”. The drain wording is deliberately bounded: it does
  not promise that long-running streams stay uninterrupted.

### Diagnose a failed update

```sh
# [root]
systemctl status eblocker-updater --no-pager
cat /var/log/eblocker-updater/install-eblocker-updates.log
cat /var/log/eblocker-updater/install-eblocker-updates.errors.log
cat /var/log/eblocker-updater/eblocker-reboot.log /var/log/eblocker-updater/eblocker-reboot.errors.log 2>/dev/null
cat /run/eblocker-updater-restart-needed /run/eblocker-updater-reboot-pending /run/eblocker-updater-drain-state 2>/dev/null
tail -100 /var/log/dpkg.log /var/log/apt/term.log
dpkg --audit
apt-get -s dist-upgrade | head -50
```

Common causes: network/DNS failure, apt repository/signature problem (or in
cloud opt-in mode, license cert/key permissions or revoked license), dpkg
interrupted state, disk full
(`df -h`), an update that would remove a core package (blocked by the
update script), or a dpkg conffile prompt that aborted an unattended base-OS
upgrade (for example `initramfs.conf`; the updater now runs `dist-upgrade`
with `-o Dpkg::Options::=--force-confdef` and
`-o Dpkg::Options::=--force-confold`, keeping existing config). Check
`/var/log/apt/term.log` and `/var/log/dpkg.log`; if an older device aborted
mid-upgrade, run the recovery (`dpkg --force-confold --force-confdef
--configure -a`) described below. Do not delete `/var/lib/dpkg` state.

### Update recovery

If an update is interrupted or dpkg is left unconfigured:

* UI: System → Update status shows recovery option when
  `SystemUpdater.State.RECOVERING` is applicable; `startUpdateRecovery`
  runs `updates-recovery-start` → `/opt/eblocker-icap/bin/recover-eblocker-updates.sh`
  (`dpkg --force-confold --force-confdef --configure -a`, removes the update
  error log, `sync`, then a manual pending reboot through the gated drain/
  reboot path). While a reboot is pending/quiet-waiting/draining/rebooting,
  `POST /api/adminconsole/updates/status {"recovering":true}` returns 409
  `adminconsole.updates.error.recoveryBlockedByPendingReboot`; the shell
  script also fails closed before dpkg when the gate is pending/active.
* From the console/USB: create `eblocker-update-recovery.txt` on the root of
  a vfat/exfat USB drive and reboot. `eblocker-reset.service` detects it
  before normal startup (only if no backup file is present) and
  `eblocker-reset.sh` runs `dpkg --force-confold --force-confdef --configure -a`,
  logs to `eblocker-update-recovery-log.txt` on the USB drive, then powers
  off. Remove the USB drive before normal boot.
* Manual fallback on a shell: `dpkg --configure -a` (with
  `--force-confold --force-confdef` if prompted), then reboot.

## 6. Factory reset

**Warning:** factory reset erases all configuration, licenses,
registration, keys, logs, Redis data, filter caches and eBlocker Mobile
data. There is no undo.

* **From UI:** Settings → System → Reset/Factory reset. A factory reset is
  only allowed after a current, complete export: create a backup under
  Settings → System → Backup, select that exported `.eblcfg` file on the
  reset page and enter its password. `POST
  /api/adminconsole/factoryreset/verify` uploads/verifies the archive
  server-side (mandatory password, v7 authentication, decryption of all
  stored certificates/private keys, exact 13-module completeness, digest
  matching the last complete export and unchanged configuration
  fingerprint) and returns a short-lived one-time reset token. `POST
  /api/adminconsole/factoryreset` requires this token and re-checks that the
  configuration has not changed since verification; missing, stale,
  mismatched or incomplete exports, aborted uploads, wrong passwords and
  configuration changes reject the reset with HTTP 400 error keys. Cancelling
  the confirmation dialog, changing the selected backup file or leaving the
  page revokes the server-side token via `POST
  /api/adminconsole/factoryreset/cancel`; unused tokens also expire after five
  minutes. The informational local-license notice
  (`LICENSE_LOCAL_ONLY_NOT_BACKED_UP`) does not block reset; all other export
  warnings do. In addition, the reset now requires an active Developer
  Mode, a password-protected administrator account, a connected vfat/exfat
  USB drive with free space, and the backup password entered again plus an
  explicit confirmation. Verification writes the encrypted V7 export to USB
  first (`history_usb prepare`); `POST
  /api/adminconsole/factoryreset` then commits the encrypted history archive
  (`history_usb reset` → transient `eblocker-history-reset.service`), which
  re-checks the archive, stops writers/proxies/Redis in order, commits and
  reads back the USB security copy, and only then runs `factory_reset`. The
  device powers off after reset; the next boot presents the activation
  wizard. `POST /api/adminconsole/factoryreset/history/restore` imports the
  latest USB history archive separately under `/var/lib/eblocker-restored`
  (root-owned `0700`; only regular `.ebh` files within size bounds are eligible
  (symlinks/oversized entries ignored); a corrupt selected archive is not
  retried against older archives); USB directory scans (archive selection and
  stale-file cleanup) are bounded to 200,000 entries. Stale encrypted `.cfg`
  files from aborted/retried preparations and interrupted `.partial` files are
  removed during prepare/check/commit cleanup only when they match the strict
  history file pattern, are bounded regular non-symlink files (active proof
  `.cfg` kept until the verified commit; unsafe symlinks/directories ignored).
  If restore validation fails after the root worker restored the archive (for
  example invalid `/var/lib/eblocker-history-imports` owner/mode), the restored
  staging under `/var/lib/eblocker-restored` is discarded through verified
  no-follow handles before the API returns 409 `history_failed`. Root helpers
  refuse restore/import directories that are missing, symlinked, not owned by
  root, or group/other-writable; the directories are provisioned by
  `/lib/tmpfiles.d/eblocker-history.conf` (`/var/lib/eblocker-history-imports`
  is `0750 root:icapd`). The history helper keeps its lock and pinned proof id
  through finalize; early finalize exits touch `finalized` only inside the
  `eblocker-history-reset.service` cgroup so the reset lock holder releases.
  `stopped_check` accepts systemd `inactive` or `failed`: a Type=simple JVM
  (icapserver) stopped by SIGTERM can be recorded as failed/exit-code 143;
  both states mean the unit is no longer active (and the check is repeated
  after the commit).
* **Via USB:** the legacy `eblocker-factory-reset.txt` marker and other
  direct launches of `factory_reset` are blocked: the script exits 77 unless
  started as the verified transient `eblocker-history-reset.service` with
  the matching `EB_HISTORY_VERIFIED` invocation id. Use the UI/API reset
  flow with the verified USB archive instead.
* **What the reset script removes** (`src/main/package/scripts/factory_reset`):
  rewrites `/etc/network/interfaces` to DHCP eth0 + emergency/alias IPv4
  addresses (`169.254.94.109`, `169.254.7.53`), stops services, removes
  `/var/lib/redis/*`, all files under `/var/log`, Redis-related flags,
  `/opt/eblocker-icap/conf/filter/*`, systemkey, license key/cert, SSL keys,
  network files and OpenVPN profiles, tmp files, registration properties,
  DHCP server config/leases, Squid ACL files, `/etc/squid/openvpn/*`,
  `/var/lib/ssl_db`, certvalidator CRL/OCSP caches, domain filter cache,
  `stats.db*`, customer-created filter lists, and OpenVPN CA/server files
  under `/etc/openvpn/`. It also removes `/opt/eblocker-icap/developer/`,
  disables/stops `ssh.service`/`ssh.socket`, removes the Developer Mode SSH
  drop-in and `/etc/ssh/eblocker-developer/`, removes the Unbound/TLS-
  forwarder/QUIC-proxy developer debug drop-ins, removes the root password
  hash from `/etc/shadow` and `/etc/shadow-` and removes
  `/root/.ssh/authorized_keys` through `developer_root_lock` (transient
  systemd units outside the icapserver sandbox, direct fallback in image
  build chroots).
* After reset, services start in the default automatic (plug-and-play)
  network mode; the device is unregistered and the admin password is gone.
  In local-license mode the local license is provisioned again on the next
  start; no license-server release/approval is involved.
* `squid_reconfigure` only runs after the initial prepared
  `/opt/eblocker-icap/network/squid-eblocker.conf` has been written
  (`SquidConfigController` guards pre-init network events and writes the
  config in `init()` if needed), preventing the transient missing-config
  message on first boot after factory reset.

## 7. Diagnostics bundle

**Trigger:** UI Settings → System → Diagnostics (profile selection, preview
file list, explicit download confirmation); or the admin console API
(`DiagnosticsReportController`, admin console JWT auth):

| Method | Path | Behaviour |
| --- | --- | --- |
| `POST` | `/api/adminconsole/diagnostics/report` | Body `{"profile":"SHORT"}` (or `SUPPORT`/`DETAIL`); no body defaults to `SHORT`; invalid profile → `400`; already running → `409`; `202 {jobId, profile, state}` |
| `GET` | `/api/adminconsole/diagnostics/report` | `{jobId?, profile?, state, error?}`; states `NOT_STARTED`, `RUNNING`, `FINISHED`, `FAILED`, `CANCELLED`, `EXPIRED` |
| `GET` | `/api/adminconsole/diagnostics/preview` | Safe `PreviewResponse` (manifest, sections, snippets ≤20 lines/2 KiB, warnings) only while `FINISHED`; `409` while running/failed/cancelled/expired, `404` when no job/artifact |
| `GET` | `/api/adminconsole/diagnostics/download?jobId=…` | One-time `application/zip` + `Content-Disposition`; missing/wrong/consumed jobId → `404`; non-finished job → `409`; artifact is deleted after download |
| `DELETE` | `/api/adminconsole/diagnostics/report` | `204`; cancels the job and deletes the artifact |

Profiles map scope and anonymization: `SHORT` (default, `MINIMAL`/`AGGREGATE`),
`SUPPORT` (`EXTENDED`/`PSEUDONYMIZE`), `DETAIL` (`FULL`/`NONE`, raw except
SecretGuard). One job slot per device; jobs hold a random `jobId`, expire
after 15 minutes, and artifacts/temp dirs are created with restrictive
permissions under `tmpDir` and deleted on download, cancel, expiry or next
start. No upload, telemetry or unauthenticated/static access exists.

`SecretGuard` runs on every entry in every profile, including `DETAIL`:
PEM/OpenVPN private/static key blocks, `Authorization: Bearer` tokens, JWTs,
`password=`/`passwd=`/`token=`/`api_key=`/`psk=`/`secret=` style fields,
WiFi PSK fields, license/registration secrets and the run's system token
are replaced with `[excluded-secret]`; files named `*.key`, `*.pem`,
`*.p12`, `*-key.txt` and entries containing only key material are withheld
in every profile.

**P2 profile behaviour (redaction/anonymization engine):** every profile
runs `SecretGuard` first (and again as the final verification pass);
`DETAIL` includes all non-secret entries raw (secret-guarded) and marks
unknown entries `UNCLASSIFIED`; unknown entries are withheld in
`SHORT`/`SUPPORT` (`unclassified`), key-material entries are withheld in all
profiles (`key_material`), and `sysstat` plus non-text apt archives are
withheld in `SUPPORT` (`withheld`).

* `SHORT` (default) is aggregate-only: README, manifest, the no-PII entries
  `network-packet-info.log` and `netty-pool.txt`, and generated summary files
  for the known sections (status summary: day-precision date, version,
  uptime presence, timezone, service active/inactive/failed counts and unit
  states, memory/disk totals, network link/IP/routes booleans and counts,
  network-state/DHCP flags, registration state/license type/local-mode flag,
  device-property availability and safe arch/wifi flags, OpenVPN entry count;
  device counts; DNS resolver/record/zone counts; firewall chain/rule counts;
  task counts; event-type counts; custom-list finding counts; log
  line/error/warn counts). Raw logs, identifiers and unknown entries are
  never included.
* `SUPPORT` includes all known entries with redaction: structured JSON
  (`devices.json`, `dns-settings.json`, `dns-state.json`, `tasks-*.json`) and
  the custom-list TSV are sanitized field-by-field (unknown fields are dropped
  and counted as `fields_dropped`); status, iptables, DHCP leases, device
  properties, registration JSON, task strings, events and logs pass the
  ordered free-text engine. Log entries are curated to **at most 500 lines
  per file** (Q3: tail; `eblocker-system.log` and `journal_catalog.log` keep
  the tail plus WARN/ERROR lines up to the same hard cap); lines touched by
  SecretGuard are dropped and counted; non-text/gz apt archives are withheld.
  Curation metadata is recorded per section in `manifest.json`:
  `originalLines`, `includedLines`, `lineLimit`, `curation` (`tail` or
  `tail+severity`). `SUPPORT` withholds `sysstat`, key material and unknown
  entries.
* Consistent pseudonym tokens: one in-memory `RedactionContext` per report
  maps `(class, canonical value)` to `class-N` in first-appearance order
  (deterministic; dropped after the job, never written to the archive,
  manifest, README or logs). The same value gets the same token in every
  entry (`device-1`, `host-1`, `user-1`, `mac-1`, `bssid-1`, `email-1`, `url-1`,
  `ssid-1`, `serial-1`, `devid-1`, `resolver-1`, `list-1`, `file-1`). Admin
  client IP, gateway and DNS server addresses use role tokens `client-1`,
  `gw-1`, `dns-1`. IPv4/IPv6 addresses preserve subnet grouping (Q4):
  `net-N-host-M` (IPv4 `/24`, IPv6 `/64`, host index per subnet); CIDR
  network addresses use `net-N/<prefix>`. Literal values (`0.0.0.0`,
  `127.0.0.1`, `255.255.255.0`, `255.255.255.255`, `::`, `::1`) stay literal.
  IPv6 is matched in compressed/expanded/mixed-case/bracketed/zone/mapped/NAT64
  and CIDR forms; zones are stripped. Device/host names, e-mail, usernames,
  SSIDs (including unquoted `SSID <name>`), identifiers and URLs are matched
  by ordered passes plus exact replacement of values discovered from
  structured sources (devices, DNS, DHCP, custom lists, status/registration,
  last logins; short/generic discovered identities such as `guest`/`admin`
  are included too). Non-identifying generic directory/resolver labels
  (e.g. OpenVPN `/etc/openvpn/client` and `/etc/openvpn/server`, resolver
  `dhcp`/`tor`/`custom`/`secure`/`dot`/`doh`, `default`/`local`/`keys`/
  `certs`/`config`) and built-in transport/protocol/mode/provider labels
  (`plain`, `tcp`, `udp`, `round_robin`, `random`, `doh3`, `dns-over-tls`,
  `dns-over-https`, `cloudflare`, `quad9`) are not registered as identifying
  known values, so they cannot cause substring/raw-copied collisions
  (`nameservers`, `monitor`, `factor`, `torrent`, secureDns transport/modes,
  resolver protocol, device vendor, custom-list `category=CUSTOM`); a real
  identity discovered separately (e.g. a device actually named `client`,
  `custom` or `doh`) still overrides that exclusion and is replaced/verified. The local OS hostname is read from
  `/etc/hostname` with
  `/proc/sys/kernel/hostname` fallback (invalid, empty, IP-literal,
  localhost-like and non-ASCII/IDN values are ignored; underscores are allowed;
  an unresolved hostname adds an explicit SUPPORT warning) and registered as a
  host identity with strict token boundaries so bare syslog/journal prefix
  occurrences are tokenized without rewriting unrelated names such as
  `eblocker-icap.service`. Dotted FQDN hostnames also register their validated
  short label (syslog often prints the short hostname; a dotted FQDN with an
  unresolved 1-char/localhost-like short label adds an explicit SUPPORT
  warning). The OS hostname is registered before other identities and token
  allocation (including `net-N`/`net-N-host-M`) skips raw known values, so
  token-shaped hostnames such as `host-1`/`device-1`/`client-1`/`gw-1`/`net-1`
  do not merge pseudonyms or cause `verification_failed`. Generic short
  hostnames may fail-safe over-redact standalone identifiers (e.g. `/dev/sda`
  with hostname `dev`). Discovered names are replaced even when followed by
  `.`, `:`, `_` or `-` punctuation; FQDN detection covers `.localdomain`, real
  TLDs, numeric/digit last labels and hostnames after `/` while keeping known
  non-TLD file/systemd suffixes. JVM `-D` dotted property names (e.g.
  `-Djdk.lang.Process.launchMechanism=FORK`,
  `-Dio.netty.allocator.numDirectArenas=8`, quoted, or space-separated
  `-D name=value` only when followed by `=`) and dotted tokens whose final label
  is an internal camelCase/PascalCase compound (uppercase after index 0, e.g.
  `launchMechanism`, `numDirectArenas`, `AsyncLoggerContextSelector`,
  `ProcessImpl`) are not treated as hostnames. ALL-CAPS and simple Capitalized
  TLD-style labels (`COM`, `Com`, `Example`, `Local`, `Network`, `Lan`) and
  special-use suffixes such as `LocalDomain`/`localdomain` (case-insensitive)
  remain host-like, so mixed-case real hosts (`Evil.Example.Com`,
  `printer.LocalDomain`, `host=Server.Example.Com`, `-Dhost=Server.Local`),
  values after `=` (`host=server.example.com`, `-Dhost=evil.example.com`),
  hostnames preceded by `-`/`_` (`-pc.lan`), lowercase/ALL-CAPS hosts and
  standalone `-D <host>` are still detected, redacted and verified. Simple
  Capitalized class-like tokens without internal uppercase (e.g. `Preconditions`)
  may be over-redacted fail-safe. The FQDN pattern accepts full 63-character
  labels without matching a dotted prefix of a longer label. Time/date masking
  (numeric labels, `123Z` fragments, RFC3339 timestamps) is unchanged. Non-personal syslog service/process names
  (e.g. `eblocker-coredns`, `systemd`) remain literal by design.
* Fail-closed verification: after redaction/summarization each `SHORT`/
  `SUPPORT` section is re-scanned by an independent scanner (SecretGuard
  residual; separately written PII detectors for URL/e-mail/IPv4/IPv6/MAC/
  FQDN/SSID/keyed identifiers/usernames; token/word-boundary scan of every
  discovered value outside emitted pseudonym tokens, including short/generic
  identities and punctuation contexts `name:`, `name.`, `name_x`,
  `name-suffix`, but never matching inside longer alphanumeric words such as
  `nameservers`, `monitor`, `factor` or `torrent`; strict OS hostname values
  additionally treat `-`/`_` as name characters). A failing section is withheld with reason
  `verification_failed` and contributes no content or counters; unparseable
  or structurally invalid structured JSON/TSV entries (truncated, wrong shape,
  excessive nesting, non-TSV custom lists) are likewise withheld fail-closed
  instead of falling back to free text. Token counters/registry state are
  rolled back atomically for withheld sections. Generated README/manifest/
  snippets are verified too and a failure fails the job. Warnings report
  verification failures and the withheld summary; no raw match is ever placed
  in counters, manifest, README or preview.
* `redactionCounts` and per-section `redactions` use class keys: `url`, `ipv6`,
  `ipv4`, `net`, `mac`, `bssid`, `email`, `host`, `device`, `user`, `ssid`,
  `serial`, `devid`, `client`, `gateway`, `dns`, `resolver`, `list`, `file`,
  `fields_dropped`, `secrets`. `DETAIL` reports only `secrets` (plus zeros).
* Preview snippets are built only from post-redaction content/metadata:
  overview, README, manifest excerpt, section status and either a summary
  excerpt (`SHORT`), a redacted content sample (`SUPPORT`, never raw), or
  none (`DETAIL`); truncated to 20 lines / 2 KiB, max 6 snippets. The Vue
  diagnostics page renders every `redactionCounts`/per-section class
  (`url`, `ipv6`, `ipv4`, `net`, `mac`, `bssid`, `email`, `host`, `device`,
  `user`, `ssid`, `client`, `gateway`, `dns`, `resolver`, `list`, `file`,
  `serial`, `devid`, `fields_dropped`, plus role/token aliases
  `gw`/`ip`/`ip6`/`network`) in a stable order with DE/EN labels and falls
  back to the raw key for unknown classes. It localizes all backend warning
  sentences (DETAIL raw-data warning, SUPPORT token/curated-log warning,
  SUPPORT unresolved-hostname and unresolved-short-label warnings,
  pending-redaction count, verification-failed count, unclassified-in-DETAIL
  count, SecretGuard span count, withheld summary) with singular/plural
  forms; unknown warnings render verbatim as escaped plain text. Withheld
  entries show localized `WITHHELD_REASON.*` labels (including
  `verification_failed`) or the raw reason for unknown values, never withheld
  content; manifest section objects add optional `originalLines`,
  `includedLines`, `lineLimit`, `curation`, withheld entries add
  `sectionId`, and manifest schema version is `2` (UI types accept these
  optional v2 fields).

**Archive layout:** entries under prefix `eblocker-diagnostics-report/`,
including `README.txt` (profile, token scheme, SecretGuard, verification,
curation and residual-risk notes) and `manifest.json` (schema version 2,
reportId, profile/scope/anonymization, generatedAt, per-section
status/size/SHA-256/redactions, optional log curation fields, withheld
entries + reason, `redactionCounts`, `manifestSha256` computed over the
manifest JSON with the `manifestSha256` field set to `""`). Original script
output lives only in an ephemeral dir deleted in `finally`.

**Verification harness (#103):** `DiagnosticsAnonymizationFixture` generates a
synthetic collect-script tree, structured JSON/TSV documents, events, custom
lists and secrets at test runtime using only TEST-NET values and `EBMARK`
markers (no real logs, keys or customer data are committed).
`DiagnosticsAnonymizationProfileTest` drives the real
`DiagnosticsReportService` through `SHORT`/`SUPPORT`/`DETAIL`, scans every
extracted entry and preview dump with the in-JVM `MarkerLeakScanner`, checks
manifest/withheld/CRC integrity, token consistency (`device-1`,
`net-N-host-M`), fail-closed unclassified entries and job lifecycle
(download requires matching `jobId`; artifact deleted after download, cancel
and expiry). `SHORT`/`SUPPORT` archives and every preview dump contain zero
`EBMARK`/class markers and zero secret-pattern hits; `DETAIL` stays raw by
design (PII markers present) but has zero secret hits and no key-material
entries. In `DETAIL` only raw collected content is exempt from PII-marker
enforcement: `README.txt`, `manifest.json`, `netty-pool.txt`,
`network-packet-info.log` and all entry names are always marker-scanned, so
generated metadata is marker-free in every profile; the scanner report
separates enforced marker hits (must be 0) from raw/informational `DETAIL`
occurrences. `tools/diagnostics-anonymization-scan/rules.json` is the single rule
source (also loaded by the JUnit mirror, and asserted to be exercised by the
fixture, including per-literal rule assertions for full/uppercase/compressed
IPv6 forms and all seeded network literals); `tools/diagnostics-anonymization-scan/scan_archive.py` is the
independent stdlib-only scanner (zip-slip/size guards, byte-wise UTF-8 +
Latin-1 scan, manifest schema v2 / SHA-256 / CRC / section-registry checks,
preview-dump scan). Run it locally with:
`mvn -B -ntp -pl eblocker-icapserver -Dtest=DiagnosticsAnonymizationProfileTest -Ddiagnostics.export.dir=target/diagnostics-anonymization test`
then
`python3 tools/diagnostics-anonymization-scan/scan_archive.py --export-dir eblocker-icapserver/target/diagnostics-anonymization --report-dir eblocker-icapserver/target/diagnostics-anonymization/scan`
(or `--profile SHORT --preview preview-SHORT.json SHORT.zip` for a single
archive); scanner self-tests run with
`python3 -m unittest discover -s tools/diagnostics-anonymization-scan -p 'test_*.py'`.
CI runs the same self-tests, fixture export and scanner after Maven and
uploads `scan-report.json`/`scan-report.md`; any marker/secret hit or
manifest/CRC mismatch fails the job.

**Contents produced by the collect script [verified from
`diagnostics-report` script and `DiagnosticsReportService`]**

* `eblocker-status.log` — date/uptime/creator IP; `systemctl status`;
  `/proc/meminfo`; `df -h`; timezone; `networkState`; `ifconfig eth0`,
  `ip a`, IPv4/IPv6 routes; last DHCP event; `gateway`; `/etc/resolv.conf`;
  traceroute to `my.eblocker.org`; network configuration from
  `/api/adminconsole/network` and `/network/ip6`; updates status and
  registration status; TLS enabled + root CA certificate validity; device
  JSON; anonymization settings (WebRTC, referrer, Google captive portal,
  Tor exit countries, Do Not Track); `/etc/eblocker-device.properties`;
  `/etc/openvpn` listing; task stats and task log; Squid, certvalidator and
  `eblocker-coredns` unit status.
* `network-packet-info.log` (`netstat -s`), `devices.json` (API `/devices`),
  `dns-settings.json` (`DnsServerConfig`), `dns-state.json`
  (`EblockerDnsServerState`), `iptables.txt` (`iptables-save`),
  `ip6tables.txt` (`ip6tables-save`), `tasks-stats.json`, `tasks-log.json`.
* `journal_catalog.log` (last 10,000 journal lines), `last.txt` (last 10
  logins), `sysstat/sa??`, `apt/term.log*` + `apt/history.log*`.
* Copied logs: install/recover update logs, `/var/log/openvpn.log`,
  `/var/log/certvalidator/certificate-validator.log`,
  `/var/lib/dhcp/dhcpd.leases`.
* Root diagnostics reads (`lastreceived_dhcp_ip.log` from
  `/var/log/eblocker-dhcp` with validated legacy fallback,
  `/var/log/eblocker/eblocker-system.log*`, updater logs and the other copied
  logs/certificate) go through `/opt/eblocker-icap/bin/log-read-safe`, which
  opens with `O_NOFOLLOW|O_NONBLOCK`, validates regular/single-link/owner via
  `fstat` on the descriptor and reads/copies by fd (system log glob is copied
  to a root-only temp dir and matched with `zgrep`; copies are capped at
  16 MiB per file and 64 MiB total, oversized logs are skipped with a warning);
  section names, DHCP event output and redaction are unchanged.
  `/var/log/eblocker/eblocker-system.log*` is written by `icapd` (log4j2) in
  the icapd-owned `0750` directory, so the directory ownership stays with
  `icapd` and diagnostics enforces the safe read path instead.
* **Root-safe diagnostics output:** `diagnostics-report` requires exactly 3
  argv elements and validates the caller output directory as a canonical,
  real, non-symlink `diag-raw-*` mode-`0700` directory under
  `/opt/eblocker-icap/tmp` owned by root or `icapd` (arbitrary/traversal/
  symlink/foreign paths and extra/control-char args are rejected before any
  write). All collector output is written into a private root-only
  `mktemp -d` staging directory and then published into the validated output
  directory via `/opt/eblocker-icap/bin/log-read-safe publish-tree`
  (dir-fd/`O_NOFOLLOW`/`O_EXCL`, refuses existing/symlink entries, creates
  subdirs only when absent, and chowns only newly created files/dirs); the
  previous `chown --recursive icapd $OUT_DIR/*` was removed.
  `EBLOCKER_DIAG_OUT_BASE` exists only as a test override and is unreachable
  through `script_wrapper` (empty environment).
* Added by the Java service: `eblocker-system.log`, `events.log` (event
  history), `netty-pool.txt` (Netty allocator stats),
  `custom-list-diagnostics.tsv`.

**Privacy warning:** the bundle is not uploaded automatically. `SHORT`
reduces content to aggregates/summaries and withheld entries; `SUPPORT`
emits redacted sections with consistent pseudonyms and capped redacted log
excerpts, but free-text redaction is heuristic (identifiers that match no
rule, e.g. a bare surname, may remain), so review `manifest.json` and the
preview before sharing; `DETAIL` contains raw device names/MAC/IPs, network
topology, firewall rules, DHCP leases, `/etc/eblocker-device.properties`
(device identity/serial), registration/license status, and logs that may
include browsing-related domains or URLs. Keep `DETAIL` local and review
before sharing; share only through trusted support channels. Secrets
(credentials, tokens, private keys) are removed in every profile including
`DETAIL`.

### Diagnostic analysis foundation (P0, issues #92/#95/#98/#99)

The P0 diagnostic-tools backend stores its bounded data under Redis keys
prefixed `analysis:`. These keys are independent of existing recordings,
statistics and filter caches and are never touched by unrelated cleanup.

| Key | Content | TTL / cap | Cleanup |
| --- | --- | --- | --- |
| `analysis:run:{id}` | Run metadata JSON (`id`, `tool`, `state`, `deviceId`, `createdAt`, `startedAt`, `endsAt`, `maxDuration`, `finishedAt`, `progress`, `context`, `origin`, `expiresAt`, `error`, `result`) | `expiresAt` = end + `analysis.run.ttlSeconds` (default 3600 s; finished-run TTL clamped to max 86400 s); active runs bounded by tool max duration | TTL, maintenance, run removal, Developer Mode deactivation |
| `analysis:runs` | Set index of run ids | pruned by maintenance/cleanup | deleted with `analysis:run:*` cleanup |
| `analysis:run:{id}:markers` | JSON list of playback markers (`id`, `at`, `label`, `createdAt`) | ≤ `analysis.run.maxMarkers` (default 20, cap 100); expires with run | deleted with run, Developer Mode deactivation, factory reset |
| `analysis:run:{id}:events` | Ordered metadata-only event list (schema v1: `v, seq, ts, runId, deviceId, stage, domain, qtype, cname, resolver, ipVersion, answers, port, transport, latencyMs, decision, rule, source, availability`; no URL paths/queries, headers, cookies, payloads; `v` must be 1) | capped in-memory ring and Redis list by `analysis.run.maxEvents` (default 5000, cap 20000) and `analysis.run.maxEventBytes` (default 2097152, cap 64 MiB); overflow drops oldest and records `dropped` count; bounded coalesced persistence queue (default 256, cap 4096) with drop counter; in-memory pre-roll ring only while a `DEVICE_ANALYSIS` run is preparing (`analysis.run.preRollSeconds` default 120 s / `analysis.run.preRollMaxEvents` default 500, oldest evicted with separate `preRollDropped` accounting; merged into the run on `RUNNING`, not persisted before merge); expires with run `expiresAt` | deleted with run (TTL/removal/maintenance), Developer Mode deactivation, startup orphan purge, factory reset |
| `analysis:audit` | Bounded JSON audit list (`at`, `action`, `runId`, `tool`, `deviceId`, `adminUser`, `adminSession`; no params/content/URLs/domains/client IP) | ≤ `analysis.audit.maxEntries` (default 200, cap 1000); TTL `analysis.audit.ttlSeconds` (default 86400 s, max 7 days); entries older than TTL filtered on read | trimmed on push, TTL, Developer Mode deactivation, factory reset |

**Operations / cleanup**

* Inspect keys without dumping content: `redis-cli --scan --pattern 'analysis:*'`,
  `redis-cli ttl analysis:run:<id>`, `redis-cli llen analysis:run:<id>:markers`,
  `redis-cli llen analysis:run:<id>:events`, `redis-cli lrange analysis:audit 0 9`.
  Run metadata contains context/origin (query keys allowlisted to
  view/context parameters), device ids and free-text marker labels
  (admin-entered, ≤200 chars, never in audit/logs) for its retention window;
  event lists contain allowlisted metadata only (domains/IPs are still
  personal data, kept only for the run TTL); treat both as admin data and do
  not enter sensitive marker text. `GET /api/adminconsole/diagnostic-tools/runs/{id}/events`
  (paged `afterSeq`, filter `stage`/`domain`, `limit` 1..500; duplicate query
  keys and signed values rejected) returns events plus per-stage
  `availability` (`DNS_CNAME` is always `not_instrumented` — per-query
  CNAME/resolver attribution is not observable in icapserver without packet
  capture; `TLS_HANDSHAKE`/`QUIC` are `measured` with P4.2 sink events,
  `no_data` while their stage source heartbeat is fresh (`TLS_HANDSHAKE`
  requires tls-forwarder, `QUIC` requires quic-proxy; quic-proxy inner TLS
  events still count as measured when present) and `not_instrumented` when
  that source is not registered; `EXCEPTION` is instrumented
  by the P4 run API; `TOR` is `no_data` until a P3 TOR_PROBE summary is
  recorded, then `measured`) and `dropped` counts.
* **Recorder caps/ops (F2/#97):** only active `DEVICE_ANALYSIS` runs capture
  events; non-analysis runs ignore markers and return empty event pages;
  hooks (`RequestHandler`, `PatternBlockerUtils`, `TransactionHandler`) are
  fail-open and inert when no run exists for the device, and never record
  content or a fabricated TLS outcome. `TransactionHandler` records
  `CONNECT_TCP` for allowed/forwarded requests (including default-enabled
  tls-forwarder responses) and `ABORT` when an abort was applied or explicitly
  decided (block/redirect/no-content markers on the transaction or explicit
  `BLOCK`/`REDIRECT`/`ASK` decisions, processor exceptions; ignored
  `NO_CONTENT` on allowed requests is not an abort); `TLS_HANDSHAKE` and
  `QUIC` are delivered by the P4.2 local sinks in `eblocker-tls-forwarder`
  and `eblocker-quic-proxy` over the local 0600 Unix socket
  `/run/eblocker-icap/device-events.sock` (`analysis.eventSink.socketPath`),
  gated by the registration file `/run/eblocker-icap/device-analysis-active.json`
  (`analysis.eventSink.statePath`, device ids only: union of active
  `DEVICE_ANALYSIS` run devices and enabled devices with
  `domainRecordingEnabled`, refreshed every 2 s and on device changes,
  removed when the list is empty) and fresh sink heartbeats (10 s TTL),
  which drive `measured`/`no_data`/`not_instrumented`; the sink is inert
  while the registration list is empty and fail-open in proxy hot paths.
  For recording-enabled devices the same validated sink events also feed the
  persistent personal-firewall decision log (`pf:decisions:*`) as
  metadata-only connection context (`kind:"connection"`, rule type `none`,
  layer `TLS`/`QUIC`, source `sink-tls`/`sink-quic`) independent of an active
  analysis run; run-scoped #99 capture remains unchanged and both coexist
  without duplicates. Sink ingest re-validates device enabled/recording
  state for queued batches, so recording-off/disabled/deleted devices cannot
  persist stale rows or recreate `pf:decisions:*` after purge (recorder
  purge generation/existence guard). Unknown/disabled devices are dropped
  without payload logging; sender-reported/pre-queue drops for
  recording-only devices feed recorder metadata/`dropped`/`truncated`
  without inventing rows. Connection rows share per-device caps and the scan
  budget with decision rows (documented capacity tradeoff, visible via
  `dropped`/`scanTruncated`).
  Active-run markers are recorded under the run
  service lock; finished-run markers are ordered behind pending final
  snapshots.
  Active runs keep an in-memory ring bounded by `analysis.run.maxEvents`
  (5000, cap 20000) and `analysis.run.maxEventBytes` (2097152, cap 64 MiB)
  and persist asynchronously with coalesced per-run batches on one worker via
  pipelined Redis `RPUSH`/`LTRIM`/`PEXPIREAT` to `analysis:run:{id}:events`
  (TTL synced to run `expiresAt`); the persistence queue is bounded (default
  256, cap 4096) with a visible drop counter; active-run requests are dropped
  first on overflow, and dropped final snapshots/markers are counted into that
  run's `dropped` progress/API counters (never silent). Final snapshots use
  pipelined `DEL`/`RPUSH`/`PEXPIREAT`. Overflow drops oldest events and exposes
  explicit `dropped` counts in `progress`/events response and a `SYSTEM`
  availability marker (`availability: dropped`, `count`); oversized individual
  events are not persisted. Service-level `flush()` runs outside the run
  service lock (bounded 5 s); end/cancel and finished-run list-events wait
  outside the lock; active-run event polls read memory without flushing Redis.
  While a `DEVICE_ANALYSIS` run is `PENDING`/preparing, hooks and local
  sinks feed a bounded in-memory per-device pre-roll ring
  (`analysis.run.preRollSeconds` default 120 s, `analysis.run.preRollMaxEvents`
  default 500; oldest/time-window evictions counted in `preRollDropped`,
  oversized events dropped, nothing persisted before merge); on `RUNNING`
  retained candidates merge with monotonic `seq`/runId and preserved
  timestamps (`ts < startedAt` inside the pre-roll window allowed) and enter
  the normal ring/persistence path. Pre-roll state is released on cancel,
  fail, preparing timeout, delete, deactivation and restart recovery.
  End/cancel/expire/interrupt release in-memory
  buffers/queued writes while keeping persisted events readable until run TTL
  removal (404); startup recovery marks active runs `INTERRUPTED` and deletes
  orphan `analysis:run:{id}:*` sub-keys; Developer Mode deactivation clears
  buffers and deletes only `analysis:*` keys (unrelated Redis keys untouched).
* Normal cleanup is automatic: startup marks active `PENDING`/`RUNNING` runs
  `INTERRUPTED`; active runs past `endsAt` expire lazily on every accessor
  (`GET /runs/{id}`, list, markers, end/cancel) and via scheduled maintenance
  (`analysis.run.maintenanceIntervalSeconds`, default 30 s) with stale index
  pruning; runs past `expiresAt` TTL return 404 and are removed on every
  access path even if Redis still holds the key; expired/finished runs keep
  metadata/markers until `expiresAt` (`analysis.run.ttlSeconds` after
  finish/expiry); Redis key TTLs (synced on run save) remove metadata/markers
  when `expiresAt` passes.
* Developer Mode deactivation cancels active runs (invoking runner
  `onCancel` callbacks), then deletes all keys whose name starts with
  `analysis:` (including `analysis:audit`), leaving unrelated Redis keys
  (e.g. `recording:*`, `filter:*`, `pf:decisions:*`) untouched. Start gating is re-checked
  under the same service lock as creation and this cleanup, so a concurrent
  start after deactivation returns 403 and leaves no run/audit. Audit actor
  refs for admin-console requests are `admin`/`adminconsole` (the JWT has no
  user/session claim; device sessions are never recorded).
* Factory reset runs `factory_reset`, which stops `redis-server` and deletes
  `/var/lib/redis/*`; all `analysis:*`, `pf:decisions:*` and any other Redis
  data are removed with the reset. No migration of existing Redis keys is
  required.

### Personal-firewall filter decisions (#97, PR1)

Always-on metadata-only decision store for devices with
`domainRecordingEnabled` (independent of Developer Mode and diagnostic runs;
prefix `pf:decisions:*`, never `analysis:*`). No new configuration keys
(`docs/configuration-reference.md` remains at 457 keys): retention reuses
`domainRecorder.binLifetimeInSeconds` (default 86400 s = 24 h), bounds are
injected defaults (5,000 events / ~2 MiB per device, bounded queue 1024,
latest in-memory ring ≤200 events).

| Key | Content | TTL / cap | Cleanup |
| --- | --- | --- | --- |
| `pf:decisions:{deviceId}` | Redis list newest-first of schema-v1 decision events `{v,seq,ts,deviceId,target,layer,source,decision,rule,ruleScope}` (metadata/hostname only; no URL paths/queries, headers, cookies, bodies, client IPs, DNS answers, TLS payloads or packets; `rule` types `list|pattern|central|exception|whitelist|https_exception|none`; central rows carry exact rule id in `ruleId` + matched domain in `listName` + scope) | ≤5,000 events and ~2 MiB per device; storage cap drops oldest first with visible `dropped` count (queue overflow drops incoming fail-open and counts it); TTL 24 h refreshed on write; persisted epoch/seq restored on restart | TTL; device deletion and device reset (`DeviceService` delete/reset listener wired via `@SubSystemService(EVENT_LISTENER, initPriority=5)` `@SubSystemInit init()`, idempotent) purge `pf:decisions:{deviceId}*` and the index entry; factory reset wipes `/var/lib/redis/*`; NOT touched by Developer Mode deactivation or dashboard "Anzeige leeren" |
| `pf:decisions:{deviceId}:meta` | JSON metadata `{epoch,dropped,bytes,count,lastSeq,firstEventAt}`; `dropped` includes storage-cap drops and pre-ingest sink sender/queue drops for recording-only devices | same expiry as list | same as list |
| `pf:decisions:index` | Set of device ids with decision data (entries are not individually pruned on expiry/TTL) | refreshed with writes; expires after retention | same as list |

* **Rule jumps / target normalization:** `filterList` jumps carry
  `jump.listId` as the non-negative Blocker API id exposed by `/api/blockers/`
  (`0` is valid; built-in pseudo ids start at 0; resolved at
  read time: ExternalDefinition-backed lists use the definition id, built-in
  domain/pattern/malware/content lists use the process-local
  `BlockerIdTypeIdCache` pseudo id; unknown/unexposed lists omit the jump).
  Stored `event.rule.listId` and API `rule.listId` remain the underlying
  filter-list reference (`Type.DOMAIN` metadata id / `Type.PATTERN`
  `FilterStoreConfiguration` id). Hostname targets are normalized (lowercase,
  leading/trailing dots stripped) on write and read; legacy persisted rows
  with a leading-dot target normalize on deserialization until TTL expiry, so
  exact-target queries match them without migration.
* **Auth/API:** decisions are admin-only. Statistics endpoint
  `GET /api/adminconsole/developer/statistics/firewall/decisions` requires
  admin-console JWT + active Developer Mode (403
  `adminconsole.developer.error.inactive` when inactive). Device endpoint
  `GET /api/adminconsole/device-recorder/{deviceId}/decisions` requires
  admin-console JWT only (same scope as `/api/adminconsole/device-recorder/{deviceId}`),
  missing path id 404, malformed/oversized path id 400, unknown valid device 404, recording toggle off returns honest
  `recordingEnabled:false`/`recording_disabled` while prior events remain
  until TTL. Both responses are `Cache-Control: no-store`, read-only, no
  write/handoff endpoint, limit 1–200 (default 50), cursor pagination, bounded
  scan (20,000 events/request, `scanTruncated` marker).
* **Operations:** inspect keys without dumping domain content:
  `redis-cli --scan --pattern 'pf:decisions:*'`,
  `redis-cli ttl pf:decisions:<deviceId>`,
  `redis-cli llen pf:decisions:<deviceId>`,
  `redis-cli get pf:decisions:<deviceId>:meta`. Event rows contain hostnames
  (personal data) for at most 24 h; do not export or log them. Recording is
  fail-open/asynchronous: queue overflow, storage caps and Redis failures
  never alter filtering and are surfaced as `coverage.dropped`/`truncated`
  or source `source_unavailable`. TLS/QUIC layer coverage is honest:
  `measured` when P4.2 sink connection events exist, `missing`/`no_data`
  while the corresponding sink heartbeat is fresh with no events in the
  window, and `missing`/`not_instrumented` only when no events and no fresh
  sink instrumentation exist. Connection events (`kind:"connection"`) are
  excluded from `summary`/partial/stage-mix math and returned as context
  rows when filtering by exact target or layer. Connection rows share the
  per-device 5,000-event/~2 MiB caps and 20,000-event scan budget with
  decision rows (no separate quota; high connection volume can evict oldest
  decisions or consume scan budget, visible via `dropped`/`scanTruncated`).
  Sink ingest re-validates device enabled/recording state for queued
  batches and `FilterDecisionRecorder` rejects post-purge/off-state writes;
  sink sender-reported/pre-queue drops for recording-only devices are
  recorded into `dropped`/`truncated` metadata (no fabricated rows).
  Pre-`kind` strict readers cannot deserialize new connection rows (24 h TTL
  or key rollback on downgrade). API/response contract is in
  evidence `impl-pf-decisions-sink-97/api-contract.md`; query/classification
  semantics are in `docs/DEVELOPER_MODE.md` (P1.6).
* **UI (PR2, read-only):** Statistics → Firewall (Developer Mode) and
  Device details → Personal firewall (admin endpoint, no Developer Mode)
  show a shared decision breakdown (`DecisionBreakdownPanel`): summary,
  filters (target classification/decision/layer/exact target), cursor
  "Mehr laden", coverage/recording/dropped/scan-truncated/source-unavailable
  notices and honest layer/rule states; legacy aggregate blocks stay
  separately labelled and are not mixed with decision counts. TLS/QUIC
  connection context rows (`kind="connection"`) use a distinct
  "Verbindung"/"Connection" chip and honest outcome wording ("Verbindung
  erlaubt"/"Verbindung blockiert oder fehlgeschlagen"), show "—" and
  "Verbindungsergebnis, keine Sperrregel", carry no rule-jump/central-list
  handoff and are explained by a context note as not counted in decision/
  target/partial totals; TLS/QUIC layer coverage is shown honestly as
  `measured`/`no_data`/`not_instrumented`. Device details does not fetch
  decisions while the recording toggle is off. PR3
  adds fixed-route rule jumps (`filteroverview`/`filterdetails` deep links
  resolving `/api/blockers/` list ids with listId/highlight/search, static
  category row highlight and direct custom/other category deep links with
  `type`/`category`/`listId` query that survive hash refresh, device
  Rules-tab highlight, HTTPS exceptions `host` highlight, Doctor
  device-analysis tool/run view with run availability check, disabled states
  with reasons) and the
  “In zentrale Liste übernehmen” handoff into the existing Rules-tab
  prefill/preview with explicit DEVICE/USER scope and the confirm button
  naming the concrete device/user; no direct apply endpoint and no new
  configuration keys.
* Run limits/config defaults (`configuration.properties`,
  `docs/configuration-reference.md`): `analysis.retention.seconds=604800`,
  `analysis.run.ttlSeconds=3600`, `analysis.run.maxConcurrent=2`,
  `analysis.run.maintenanceIntervalSeconds=30`, `analysis.run.maxMarkers=20`,
  `analysis.run.preRollSeconds=120`, `analysis.run.maxEvents=5000`,
  `analysis.run.maxEventBytes=2097152`, `analysis.run.preRollMaxEvents=500`,
  `analysis.audit.maxEntries=200`, `analysis.audit.ttlSeconds=86400`.
* HTTP API/keys are documented in `docs/DEVELOPER_MODE.md` (P0/P0.5
  diagnostic foundation backend) and the implementation evidence
  `api-contract.md`; `/runs/{id}/events` is implemented in P0.5, while
  reserved endpoints (`/comparison`, `/exceptions`) are not registered yet.

### Doctor active tools backend (P2, issue #98)

The #98 Doctor tool runs reuse the P0/P0.5 `/api/adminconsole/diagnostic-tools/*`
API and Redis keys (`analysis:run:{id}` metadata, `analysis:audit`); P2 adds
no Redis keys and no configuration keys (`docs/configuration-reference.md`
remains at 457 keys). Results (command output ≤64 KiB, system snapshot,
diagnosis list, report job ids/links, recording metadata, PF/SSL state) are
stored as `result` inside the existing run metadata under the run TTL and
are admin data for the retention window; audit entries stay content-free
(params, targets, output, origin URLs, domains, client IP never enter
`analysis:audit` or the `AUDIT` log). Command/doctor results can contain
target hostnames/IPs and diagnosis text; treat them as admin data and rely
on `analysis.run.ttlSeconds` (default 1 h) / Developer Mode deactivation
cleanup.

* **Real vs deferred tools:** `PING`, `TRACEROUTE`, `DNS_QUERY`,
  `SYSTEM_INFO`, `DOCTOR_DIAGNOSIS`, `DIAGNOSTICS_REPORT`,
  `MANUAL_RECORDING`, `PF_DOMAIN_RECORDING` and `SSL_ERROR_RECORDING` are
  executed/wrapped by `DoctorToolRunnerRegistrar`; since P3 (see below)
  `TOR_PROBE` (#92) has a real runner (`availability:"available"`);
  `DEVICE_ANALYSIS` (#99, P4 timeline/result) remains a placeholder run with
  descriptor `availability:"placeholder"` and `availabilityReason`
  `issue_99_device_analysis_pending` (`result` stays empty;
  `DEVICE_ANALYSIS` still records P0.5 metadata events). If a descriptor
  shows a placeholder reason, no tool execution or result is expected.
* **Commands/timeouts/abort:** PING/TRACEROUTE run via the existing
  privileged developer helper with strict host validation and the effective
  run duration (max 15 s / 60 s) passed as timeout; DNS_QUERY uses the
  existing resolver query (max 10 s run, 2 s query timeout, bounded output).
  Timeouts fail the run with `adminconsole.diagnostics.error.timeout` and
  keep partial result (`timedOut:true`); helper exit code 124 (GNU timeout)
  is mapped deterministically to the same timeout failure even if the
  script exits just before the Java wait. Cancel/end/expire aborts
  ping/traceroute processes (descendant stream closed) and keeps partial
  output (`abortSupported:true`); end-vs-completion races keep
  `aborted`/`abortReason`/`success` consistent. DNS_QUERY cannot interrupt
  the UDP wait and reports `abortSupported:false`,
  `abortUnavailable:true`, `abortMessageKey:"adminconsole.diagnostics.abortUnavailable"`
  with `aborted:true` + `success:false`. `POST /runs/{id}/return` records a
  content-free `RETURN` audit entry and returns the run with its persisted
  origin/returnTo URL.
* **Manual recording:** runs share the singleton `RecordingService` with the
  legacy `/api/adminconsole/recording/toggle` endpoint; one recording is
  active at a time across both paths (Doctor conflict → structured 409
  `conflictActiveManualRecording`). `durationSeconds` (default 600, max
  1800) and `sizeLimit` MB (1..1024, default `recording.default.size`) map
  to the existing `recording_start` limits. Start and `recordingId` binding
  are atomic (`RecordingService.startRecording` returns the bound snapshot);
  each run stops only that owned recording (`stopRecordingIfMatches`,
  synchronized/atomic). If the recording was stopped externally/legacy and a
  newer legacy recording started, the old run reconciles to
  COMPLETED/`stoppedExternally`/`superseded` on read, and old cancel/expire
  skips stopping (`stopSkipped:true`,
  `stopSkippedReason:"ownership_mismatch"`, `otherRecordingActive:true`) so
  the newer recording is never killed. Doctor run sync enforces recording
  time/size limits itself (`enforceRecordingLimit()`, no legacy
  `/recording/status` polling required) and stops/transitions to COMPLETED
  with `stopReason:"limit"`, `limitReached:true`, `limitReason:"time|size"`.
  Startup interrupt recovery after an icapserver restart detects a detached
  recording process via `recording_status` on the fresh service and stops it
  (`recording_stop`, result `orphanCleanup:true`) so no orphan capture
  survives.
* **Diagnostics report:** Doctor runs start the existing report job
  (`profile` default `SHORT`; no client address recorded — a null client
  address is passed to the report script as an explicit empty argument so
  `Runtime.exec` never receives a null argv element), expose `resultLinks`
  (`status`, `preview`, and `download` only when `FINISHED`), poll status on
  read/maintenance, and cancel only their own job (`cancelIfJob(jobId)`). A
  legacy report job already running returns structured 409
  `conflictActiveDiagnosticsReport` (`reason:"diagnosticsReport"`) without
  leaving a failed run. Legacy report endpoints are unchanged.
* **PF/SSL recording:** PF domain recording uses the existing
  `Device.domainRecordingEnabled` toggle (`DeviceService.updateDevice`); a
  run enables/adopts it and end/cancel turns it off, while **expiry does not
  turn off the unbounded legacy setting** — results carry `unbounded:true`,
  `runsUntilDisabled:true`, `unboundedReason:"until_disabled"`
  ("läuft bis ausgeschaltet"). External toggle-off is reflected on the next
  read (`stoppedExternally`). SSL error recording runs are read-only state
  snapshots (`enabled`, global, unbounded flag, toggle endpoint link);
  toggling stays on `GET/PUT /api/adminconsole/ssl/errors/recording`.
* **Errors/ops:** existing P0 error keys stay stable; P2 adds
  `adminconsole.diagnostics.error.timeout` and
  `adminconsole.diagnostics.error.conflictActiveDiagnosticsReport`.
  Content-type/JSON strictness and 64 KiB 413 keep applying (including the
  new `return` route). Developer Mode deactivation still cancels active
  runs (invoking runner cleanup, e.g. stopping manual/PF recording and
  cancelling report jobs) and deletes only `analysis:*` keys.

### Temporary device analysis backend (P4, issue #99)

Temporary device analysis runs on the existing F3 run lifecycle under
`/api/adminconsole/diagnostic-tools` (admin-console JWT, Developer Mode
required). It captures metadata-only events for one device into the bounded
`analysis:run:{id}:events` ring (5,000 events / 2 MiB) and keeps finished
runs for the configured TTL (1 h default, max 24 h). `DELETE /runs/{id}` is
restricted to `DEVICE_ANALYSIS` runs: other tools (active or finished,
including manual/PF recording, diagnostics report and command runs) return
`400 invalidTool` and are left untouched so their runner/job/recording keeps
being tracked; active device analysis is cancelled cleanly first, then
removed.

* **Start/stop:** `POST /api/adminconsole/diagnostic-tools/runs`
  `{"tool":"DEVICE_ANALYSIS","deviceId":"<id>","params":{"durationSeconds":600}}`
  with durations `300|600|900|1800` seconds (default 600, never >30 min);
  `POST …/runs/{id}/end`, `POST …/runs/{id}/cancel` and
  `DELETE …/runs/{id}` (204, manual "Analyse löschen": removes run metadata,
  events, markers and the in-memory exception; audited as `DELETE`). One
  analysis per device and `analysis.run.maxConcurrent` (default 2) return
  409 with the active run id. Other diagnostic tools never capture events.
* **Events/capture honesty:** hooks in the Squid ACL helper
  (`RequestHandler`), pattern blocker and ICAP transaction handler feed
  `DNS_QUERY`, `FILTER_DECISION`, `ABORT`, `CONNECT_TCP` and run-API
  `PLAYBACK_MARKER`/`EXCEPTION` events. P4.2 local Unix-socket sinks in
  `eblocker-tls-forwarder` (`TLS_HANDSHAKE`: ok/failed/timeout/blocked,
  device attributed via the scrubbed local `X-eBlocker-Device-Id` header)
  and `eblocker-quic-proxy` (`QUIC`: allowed/blocked/error/unsupported —
  prepared ICAP origin responses from the TLS forwarder and ICAP 204 fallback
  are `allowed`, eBlocker block/redirect/no-content substitutes are
  `blocked` — and inner `TLS_HANDSHAKE`: ok/failed/blocked, exactly one event
  per handshake;
  client IP is resolved to the device at ingest and never stored) deliver
  metadata-only events (`source` `tls-forwarder`/`quic-proxy`).
  Availability: `measured` with events, `no_data` while the corresponding
  stage source heartbeat is fresh (tls-forwarder for `TLS_HANDSHAKE`,
  quic-proxy for `QUIC`; quic-proxy inner TLS events report measured when
  present), `not_instrumented` when the stage source is not registered
  (service down/not started; check `systemctl status eblocker-tls-forwarder
  eblocker-quic-proxy`, `/run/eblocker-icap` provisioned by systemd
  `RuntimeDirectory=eblocker-icap` mode 0700 `icapd:icapd` on
  `icapserver.service`, socket `/run/eblocker-icap/device-events.sock` mode
  0600 `icapd:icapd`, and the registration file
  `/run/eblocker-icap/device-analysis-active.json`, which contains device ids
  only (active `DEVICE_ANALYSIS` run devices plus recording-enabled devices),
  is refreshed every 2 s and exists only while that list is non-empty; the
  same sink events feed persistent `pf:decisions:*` connection rows for
  recording-enabled devices and never capture packets or inspect payloads).
  `DNS_CNAME` remains
  honestly `not_instrumented` (no per-query CNAME/resolver source in
  icapserver without packet capture; no fabricated resolver attribution).
  `TOR` is `measured` when the merged P3 Tor-Doktor hook emits
  `TOR` summary events (e.g. `TOR_PROBE`), otherwise reported missing as
  `device_not_routed` when the device is not Tor-routed or
  `not_instrumented` when it is; `DNS_ANSWER` has no hook (`no_data`). Empty runs report
  `noMeasurement:true` ("keine Messung im Zeitraum"), not an error.
* **Preparing phase / pre-roll / timing:** `DEVICE_ANALYSIS` start is
  two-phase: `POST /runs` creates the run `PENDING` with `createdAt` and
  `startedAt:null`, arms per-device pre-roll capture, and runs the short
  async capture-arming handoff; the run becomes `RUNNING` with
  `startedAt = transition time` only when preparation completes. In
  production this handoff is typically only milliseconds (deterministic
  tests/runners can hold it); there is no artificial waiting period. The
  requested duration is unchanged (`300|600|900|1800` s) and preparing counts
  against it (`endsAt = createdAt + requested duration`, total active time
  ≤30 min); preparing is bounded by `min(requested duration, preRollSeconds)`
  and fails the run (`FAILED`, `error.timeout`) if preparation does not
  complete, while explicit preparation failures mark `FAILED`. `POST
  …/runs/{id}/end` on a `PENDING` run returns `COMPLETED` with an honest
  empty/truncated result (`startedAt:null`, `eventCount:0`,
  `preRollEventCount:0`, honest `preRollDropped`), stops pre-roll capture and
  ignores late preparation; `…/cancel` returns `CANCELLED`. Events (including
  markers) actually emitted while `PENDING` enter a bounded in-memory
  per-device pre-roll ring (`analysis.run.preRollSeconds` default 120 s;
  values <= 0 use default 120; `analysis.run.preRollMaxEvents` default 500;
  oldest evicted, drops counted in `preRollDropped` honestly) and are merged
  into the run sequence on `PENDING → RUNNING` with monotonic `seq`, runId
  and preserved timestamps (`ts < startedAt` inside the window allowed);
  timeline/summary/comparison include them. The ring is a bounded retention
  window over captured events, not a guaranteed 2-minute pre-start capture
  period. Retroactive markers are accepted from `startedAt - preRollSeconds`
  to now/finish over whatever captured events exist; outside the window
  returns 400 `invalidMarker`. Descriptor exposes `preRollSupported:true`,
  `preRollReason:null`, `preRollSeconds:120`, `preRollMaxEvents:500`;
  summary/result expose `preRollEventCount` and `preRollDropped` (plus
  seconds/max in summary/result). Comparison windows use the pre-roll floor
  `startedAt - preRollSeconds` so pre-roll events are included. Pre-roll
  state is discarded on end/cancel/fail/timeout/delete/Developer Mode
  deactivation/restart without persisting candidates for a run that never
  reached `RUNNING`.
* **Read APIs:** `GET …/runs/{id}/events` (existing), `GET …/runs/{id}/timeline`
  (grouped "Vorgänge" by device+domain+2 s proximity, facts only, read-time
  list/rule resolution: indexed ADS/TRACKER_BLOCKER/MALWARE lists report
  `ruleExists:null`/`not_verifiable_indexed`/`removed:false`, disabled lists
  `listEnabled:false`/`removed:false`, non-indexed deleted rules
  `verified_absent`/`removedKind:"rule"`, removed descriptors
  `removedKind:"list"` with explicit removed marker), `GET
  …/runs/{id}/summary` (counts, `sources[]`, `dropped`, first
  error/abort/block after reference marker, no-measurement flag), `GET
  …/runs/{id}/comparison` (before/after split at exception or marker,
  descriptive only, `insufficientData` below 3 samples, missing sources
  labelled) and `GET …/runs/{id}/download` (bounded JSON attachment,
  `Cache-Control: no-store`, never part of diagnostics report ZIPs).
  `proximityMs` (1..10000) and `beforeSeconds` (1..300) are strictly
  validated (400 on unknown/duplicate/invalid query keys).
* **Markers:** `POST …/runs/{id}/markers` adds `PLAYBACK_MARKER` at current
  time (or retroactive within 120 s); `POST …/runs/{id}/markers/{markerId}/
  rename {label}`, `DELETE …/runs/{id}/markers/{markerId}` and `POST
  …/runs/{id}/markers/{markerId}/reference` manage retained markers; the
  first marker is the reference split unless changed. Labels never appear
  in events/audit.
* **Bounded exception:** `POST …/runs/{id}/exceptions`
  `{"target":"music.amazon.de","eventSeq":2,"durationSeconds":300}` (target
  must match a concrete blocked event of the run; durations
  `60|300|600|900|1800`, default 300, clamped to run `endsAt`, never beyond
  30 min) and `DELETE …/runs/{id}/exceptions/{exceptionId}` (or `GET
  …/runs/{id}/exceptions`). One exception per run; a second returns 409
  `conflictActiveException`/`exceptionLimit`. The temporary override applies
  only to that device and exact normalized target before the normal
  decision in `DomainBlockingService.isBlocked` (DNS/domain-list layer) and
  `TemporaryExceptionProcessor` (pattern/HTTPS ICAP pipeline, after
  malware/BPJM); it never edits lists/profiles/rules/whitelists, leaves no
  persistent change and is cleared on expiry (lazy decision-path check +
  scheduler), run end/cancel/expire/interrupt (restart →
  `endReason:"restart"`), Developer Mode deactivation and factory reset.
  **PF (Personal Firewall) is covered by the same hooks** (descriptor
  `exceptionLayers:["dns","pattern","https","pf"]`,
  `exceptionDeferredLayers:[]`): there is no kernel per-domain packet-filter
  rule; PF domain blocking/recording is served by
  `DomainBlockingService.isBlocked` (CoreDNS `domainfilter`, Squid external
  ACL helper, access-denied handler) and `TemporaryExceptionProcessor`
  (pattern, SSL-bumped HTTPS, QUIC-via-ICAP), with PF recording showing
  allowed during the exception. Scope is the exact normalized target on the
  run's device only (no subdomains/CNAME expansion/IP allowlist); no firewall
  rules, ipsets, lists, profiles or whitelists change. The Squid external ACL
  helper cache (`ttl=10 negative_ttl=10`) and blocked DNS TTL (10 s) can add
  up to ~10 s activation/expiry latency. Malware URL/pattern, BPJM,
  parental-control access restrictions, HTTPS Shield content/download
  protection, provider QUIC block, Tor/private routing and strict Tor outage
  rules (#92) are not overridden. P4.2 TLS-forwarder/QUIC metadata events do
  not add an override layer (packet payloads remain outside the
  DNS/pattern/HTTPS decision layers). Creation/expiry/end are audited
  content-free (`EXCEPTION`, `EXCEPTION_END`, `EXCEPTION_EXPIRE`).
* **Operations/troubleshooting:** `GET /api/adminconsole/diagnostic-tools/audit?limit=200`
  shows content-free actions (`START, END, CANCEL, MARKER, MARKER_RENAME,
  MARKER_REMOVE, MARKER_REFERENCE, EXCEPTION, EXCEPTION_END, EXCEPTION_EXPIRE,
  FAILED, EXPIRE, INTERRUPT, RETURN, DELETE`). Two P4.2 config keys
  (`analysis.eventSink.socketPath`, `analysis.eventSink.statePath`; full
  configuration reference is **457 keys**) and no new Redis keys; only
  `analysis:*` keys are touched by Developer Mode cleanup and removed by
  deactivation / manual delete / TTL cleanup (persistent `pf:decisions:*`
  connection rows are separate and survive deactivation until TTL). For
  TLS/QUIC source checks use `systemctl status
  eblocker-tls-forwarder eblocker-quic-proxy`, `ls -l
  /run/eblocker-icap/device-events.sock
  /run/eblocker-icap/device-analysis-active.json` (socket `srw-------`
  icapd:icapd; registration file exists while an active analysis run or a
  recording-enabled device is present, device ids only, removed when the
  list is empty after run end/cancel/expire/remove/recording-off/clear/
  Developer Mode deactivation/shutdown) and `journalctl -u icapserver` for
  the rate-limited sink
  availability warning / startup failure counter (`DeviceEventSinkServer`
  never chmods existing/shared parent dirs, only a leaf directory it creates
  itself); never log payloads or enable packet capture.
  After an icapserver restart active runs become `INTERRUPTED`, persisted
  exception metadata is marked `ENDED` with `endReason:"restart"` and the
  in-memory override is gone (verify with `GET …/runs/{id}/exceptions`).
  Because the override is in-memory, restarting icapserver always ends
  active exceptions by design. For "no events captured", confirm Developer
  Mode is active, the device id matches the run, and the run is `RUNNING`
  (`GET …/runs/{id}` shows `progress.events`); unmeasured stages are listed
  honestly in `sources[]` rather than hidden.
### Tor-Doktor backend (P3, issue #92)

The P3 Tor-Doktor backend adds the Tor read model, control-protocol client,
local GeoIP lookup, Redis disturbance ring and the real `TOR_PROBE` tool.
It does **not** change Tor routing behaviour and never edits saved Tor
settings (torrc/Redis exit countries/device routing). Admin UI follows
separately.

* **Endpoints (admin-console JWT, registered before the static catch-all):**
  `GET /api/adminconsole/doctor/tor/status?deviceId=<id>` (read-only status,
  no Developer Mode required; strict single-deviceId query; cached in memory
  for `tor.status.cache.seconds` default 3 s) and
  `POST /api/adminconsole/doctor/tools/tor-probe` (reserved alias equivalent
  to `POST /api/adminconsole/diagnostic-tools/runs {"tool":"TOR_PROBE",…}`,
  Developer Mode required, strict JSON/64 KiB/413). `TOR_PROBE` params:
  optional `mode` `path` (default) or `strict-abort`; `confirm:true`
  required for `strict-abort`. The full contract is in
  `/var/lib/eblocker-vm/evidence/impl-tor-doctor/api-contract.md`.
* **Control port:** `TorControlClient` reuses
  `tor.telnet.control.port` (9051) and `tor.control.cookie.path` (32-byte
  cookie read fresh on reconnect; never logged). It speaks control-spec
  framing (`250-`/`250+`/`250 `, data replies ending in `.`, asynchronous
  `650` events), parses real v3 `ns/id` router-status lines (IPv4 token
  after digest/date/time, validated) and `circuit-status` key=value tokens,
  reads lines through a bounded byte reader (over-long lines rejected while
  reading), serialises requests, enforces socket timeouts, reconnects once
  with the rotated cookie and keeps a persistent
  `SETEVENTS STATUS_CLIENT NOTICE WARN ERR` connection; probe runs cap
  connect/read/retry timeouts to the remaining non-extendable run deadline.
  Check manually:
  `nc -U` is not used; inspect the read model `control` block and
  `journalctl -u icapserver` for `control_unavailable`/`auth_failed`/`timeout`
  (no cookie values are logged). The existing `TorController` new-identity/
  reload path and firewall/Squid Tor rules are unchanged.
* **Disturbance ring:** Redis list `tor:status:events` keeps the last 20
  sanitized Tor events (TTL 24 h, refreshed on push), each with
  `processStartAt` so the read model labels `sinceRestart` when the ring
  starts with the current icapserver process or `retained` when older
  entries within TTL remain. Inspect:
  `redis-cli llen tor:status:events`, `redis-cli ttl tor:status:events`,
  `redis-cli lindex tor:status:events 0`. No cookie/control commands enter
  this key. Manual cleanup: `redis-cli del tor:status:events`.
* **Local GeoIP:** exit country mapping reads only the local `tor-geoipdb`
  files (`tor.geoip.v4.file=/usr/share/tor/geoip`,
  `tor.geoip.v6.file=/usr/share/tor/geoip6`, CSV ranges; ensure the
  `tor-geoipdb` package is installed/updated with Tor). No external lookup
  or leak-check service is contacted. Missing files degrade to
  `exit_country_unknown`/`no_local_geoip` warnings; the exit relay fingerprint
  and address remain visible.
* **Probes and honest limits:** `mode:"path"` probes only eBlocker-owned
  `ipv4.eblocker.org`/`ipv6.eblocker.org`: Tor DNSPort
  (`127.0.0.1:tor.dns.port`, `scope:"tor_path"`), Tor loopback
  HTTPTunnelPort CONNECT (`127.0.0.1:12347`, `method:"tor_transport"`,
  `scope:"tor_path"`; 2xx `over_tor`, refused/501/502/timeout `blocked`,
  resets/EOF `failed`, no payload; Tor's TransPort 12346 does not implement
  HTTP CONNECT and resets direct attempts) and host TCP
  connect port 443 (`scope:"host"`). Rows use
  `over_tor|direct|blocked|unsupported|failed` with timestamps/latency; IPv6
  unavailable is `unsupported`; per-probe timeout
  `tor.probe.timeout.millis` (default 2000 ms, clamped 250..10000).
  `torTcpEgressProbe` is true only when the local loopback-only
  `TorTcpEgressProbeService` is wired/available (loopback HTTPTunnelPort
  CONNECT `127.0.0.1:12347`, unauthenticated local Tor listener, no external
  ICAP client, no payload, honest `blocked`/`failed` limits; not based on
  `tor.port`); `deviceBoundLeakProbe` is true only after the packaged root helper
  `/opt/eblocker-icap/scripts/eblocker-tor-probe` passes lazy `setup` +
  self-test triggered inside the developer-gated `TOR_PROBE` (long-lived
  holder process netns, veth `ebtorp0`/`ebtorp1`, host side without IP, no
  packet capture; teardown on shutdown/abort plus startup stale cleanup;
  check `/run/eblocker-tor-probe.netns` and
  `nsenter -t <pid> [-U] -n ip -o link show ebtorp1`). Before the first successful setup the capability is
  false with the honest note; a failed setup is retried on the next probe.
  Helper dependencies: Debian 12 `iproute2`, `python3` and util-linux
  (`unshare`/`nsenter`/`setsid`). `setup` uses a long-lived `unshare -n`
  holder (fallback `unshare -Un` with non-root uid/gid map `0 65534 1`) and
  runs probes via `nsenter -t <pid> [-U] -n`, so it works under
  `icapserver.service`
  without `/run/netns` mount propagation or `CAP_SYS_ADMIN`; the pid file is
  `/run/eblocker-tor-probe.netns`. Helper invocation is restricted by real
  UID (`root`/`icapd`), source IP from
  `/opt/eblocker-icap/network/tor-strict.state`, destination allowlist
  `/opt/eblocker-icap/network/tor-probe-targets.json` (written by icapd
  before Tor interrupt/helper use; eBlocker DNS IP for UDP/53, resolved
  endpoint literal for TCP/443), and a serialization lock.
  Local send/no-route errors (`send_failed`/`no_route`), SERVFAIL and
  unexpected DNS answers map to `failed` rows, never valid blocked evidence;
  only observed timeout/refused outcomes count. Endpoint literals are
  pre-resolved before `SETCONF DisableNetwork=1`; lookup failure fails
  closed (`endpoint_unresolved`), while genuinely unsupported IPv6 (no
  device/eBlocker IPv6, no global IPv6, or no AAAA record) is flagged
  `ipv6Unsupported:true`. The helper refuses to overwrite an existing host
  route/neighbor for the probe source (`source_route_conflict`/
  `source_neighbor_conflict`) and uses a short-lived host `/32`/`/128` route
  + permanent veth neighbor while a probe runs (no LAN ARP/ND). Firewall
  generation gives the probe ingress veth `ebtorp0` strict-device-scoped NAT
  rules (DNS 53 to eBlocker -> CoreDNS local port; IPv4 TCP -> device Tor
  DNAT) and fail-closed filter rules: only redirected CoreDNS/Tor ports for
  known strict-device source IPs are accepted for input, all other `ebtorp0`
  input is dropped and all `ebtorp0` forwarding rejected (so `device_dns`
  reaches real CoreDNS and `device_tcp` follows Tor in ACTIVE / is blocked in
  OUTAGE; no blanket interface bypass). Traps plus a
  watchdog whose cleanup is gated by the helper's exclusive
  `/run/eblocker-tor-probe.lock` (0600) and runtime generation in
  `/run/eblocker-tor-probe.owner` handle SIGKILL/parent death by removing
  route/neighbor/state AND killing the holder/removing veth/pid file. A
  stale watchdog from a SIGKILLed probe exits without touching a newer
  holder/veth/state if a helper command is running or setup/probe/teardown
  has bumped the generation; dead-probe residue is still cleaned when no
  newer helper owns the runtime. Startup/teardown reconcile stale
  holder/veth artifacts. Inspect `ip route`, `ip neigh`,
  `ip link show ebtorp0`, `/run/eblocker-tor-probe.netns`,
  `/run/eblocker-tor-probe.lock` and `/run/eblocker-tor-probe.owner`, and
  remove `/run/eblocker-tor-probe.state` only after confirming no probe is
  active.
  When unavailable the capability stays false with note
  `device_bound_probe_unavailable` and device rows are `unsupported
  (probe_helper_unavailable)`; helper timeout/crash yields `failed` rows and
  never a pass. TLS/QUIC bypass is reported as a note, not inspected.
* **Strict-mode abort check (operator warning):** `mode:"strict-abort",
  confirm:true` temporarily interrupts Tor at runtime with
  `SETCONF DisableNetwork=1` and restores the exact previous runtime value in
  a finally guard (`RESETCONF`/`SETCONF DisableNetwork=<previous>`, verified
  by `GETCONF` with one retry; on cancel/end/expire/timeout/exception too).
  It never changes torrc, Redis exit countries or device routing. Saved
  settings stay untouched; restore is attempted after every SETCONF attempt
  (including OK-then-verification-failure or lost reply) and only reported
  restored/verified after `GETCONF` confirms. A crash or failed restore
  leaves the Redis guard `tor:status:abort-guard` (TTL 24 h, refreshed while
  retrying) that a periodic bounded-backoff recovery loop
  (`TorAbortGuardRecovery`) retries on startup and while running, skipping
  guards owned by an active current run, stopping on shutdown/Developer Mode
  deactivation and restarting on reactivation (wired into production
  `BackgroundServices.shutdown()`; check
  `redis-cli exists tor:status:abort-guard`; recovered restores emit a
  content-free AUDIT line `event=tor_abort_guard_recovered`, malformed entries
  are discarded after at most 3 attempts with `event=tor_abort_guard_malformed_removed`;
  after a normal verified restore the key is deleted). Strict abort interrupts Tor globally
  and reports `strictAbort.interruptScope:"global"`/note
  `strict_abort_interrupts_tor_globally`. Single concurrency slot only (second start → 409
  `conflictActiveTorProbe`, reason `torProbe`); Developer Mode only.
  Strict mode enforcement is now available as a normal per-device opt-in
  (`PUT /api/adminconsole/tor/strict/{deviceId}` with `{enabled,confirm}` or
  the device settings UI in a later slice; `GET /api/adminconsole/doctor/tor/status`
  reports real `strictMode.state/enforced/failClosed/generation/blocks`).
  `strictModeEnforced` in the abort result comes from the real
  `TorStrictModeService`: only when strict mode is enabled, enforced and
  state `OUTAGE` during the probe do the criteria apply; the run adds
  device-scope rows (`scope:"device"`,
  `method:"device_dns"|"device_tcp"`, `phase:"strict_abort"`) for IPv4+IPv6
  UDP/53 DNS to eBlocker (A `ipv4.eblocker.org`, AAAA `ipv6.eblocker.org`)
  and TCP/443 to the endpoint literal via the netns/veth helper
  `eblocker-tor-probe`. `passed` requires verified restore, real strict
  enforcement, no direct answer on any device/tor-path row, IPv4 device
  DNS+TCP evidence, and IPv6 evidence or `ipv6Unsupported:true`; host direct
  egress is informational. Otherwise the result honestly reports
  `strictModeEnforced:false`/`strict_mode_not_enforced`,
  `device_probe_unavailable` (helper setup/self-test failed, rows
  `unsupported probe_helper_unavailable`), `failed` with `probe_error`/
  `direct_answer_detected`/`probe_incomplete`, or `strict_mode_not_enabled`/
  `strict_enforcement_not_applied` preconditions without touching Tor. The
  helper self-tests on first use and its netns/veth is torn down on
  shutdown/abort; helper timeout/crash never yields a pass and the Tor
  restore still runs. Device endpoint literals are resolved before the
  interrupt; local send/no-route/setup failures and unexpected DNS replies
  are `failed` (never blocked evidence), and failed resolution of a
  dual-stack target fails closed rather than skipping IPv6. If restore
  cannot be verified the result is
  `restore_failed` and the guard key is kept for retry/startup recovery; if
  Tor config restores but strict state cannot be confirmed active within the
  bounded ≤10 s wait inside the 15 s restore budget the result is
  `restore_unverified`; investigate `tor:status:abort-guard` and Tor's
  runtime `DisableNetwork` (`GETCONF DisableNetwork` via control port)
  before restarting Tor. Device-scope rows require the fixed DNS names and
  eBlocker endpoint only; captured traffic is not used.
* **Result/event/audit:** result is stored in the existing
  `analysis:run:{id}` metadata under the run TTL (`kind:"tor-probe"`, rows,
  latency, strictAbort, torEvent), never in audit. Audit uses existing
  content-free actions (`START/PROBE/END/CANCEL/FAILED/EXPIRE`); no targets,
  output or cookies are stored. When a `DEVICE_ANALYSIS` capture is active
  for the device, a content-free `TOR` summary event is appended
  (`recordTorSummary`), making the `TOR` stage `measured`.
* **Strict Tor mode (per-device fail-closed enforcement):** enable only via
  `PUT /api/adminconsole/tor/strict/{deviceId}` with
  `{"enabled":true,"confirm":true}` (admin JWT; disable does not require
  confirmation). Enabling requires the device to be enabled and Tor-routed
  and normalises its DNS resolver to `tor`. State machine: `UNKNOWN` at
  boot is fail-closed; first failed health check → `OUTAGE`; recovery only
  after `tor.strict.recovery.stable-polls` (default 3) consecutive healthy
  polls (`tor.strict.poll.seconds`, default 2 s). While ACTIVE strict
  devices keep the Tor path and block IPv6 (except DNS to eBlocker and
  ICMPv6 ND/RS/NA) and QUIC UDP/443 always; LAN/private IPv4 stays reachable.
  During `OUTAGE`/`UNKNOWN` all IPv4/IPv6 traffic of strict devices is
  dropped except DNS to eBlocker, and DNS answers `REFUSED` for external
  names while local names/local zones still answer (`strictrefuse` CoreDNS
  view). QUIC proxy and TLS forwarder additionally reject strict clients via
  `/opt/eblocker-icap/network/tor-strict.state` (firewall remains primary).
  **Lockout warning (accepted per Q1):** during an outage a strict device
  loses access to eBlocker admin/control bar and all LAN hosts (except DNS
  to eBlocker); there is no admin exception. Recover by using another LAN
  device/console, restoring Tor, or disabling strict/Tor:
  `curl -X PUT` the strict endpoint from another device, or edit the device
  in the admin console; turning Tor/VPN off clears strict. Local console/tty
  and `systemctl restart` of Tor are available; the state file is
  `/opt/eblocker-icap/network/tor-strict.state`, operational state reports in
  `GET /api/adminconsole/doctor/tor/status` (`strictMode.reason`:
  `strict_disabled|device_not_using_tor|device_disabled|enforcement_pending|
  enforcement_failed`) and informational Redis key `tor:strict:state`
  (never trusted for fail-open). After a failed apply the last safe rules
  are kept and retried with 1 s..5 s backoff; firewall rules and the state
  file survive icapserver shutdown/restart (boot re-applies UNKNOWN
  fail-closed before health is proven and cleans stale blocked DNS/state
  file artifacts when no strict device exists). Check rules with
  `iptables -t mangle -S TOR-STRICT` / `ip6tables -t mangle -S TOR-STRICT`.
  **Known IP-change limitation:** strict firewall rules are keyed on the
  device's known IP addresses (same set feeding DNS resolver/REFUSED
  mapping) plus MAC fail-closed rules. A not-yet-known/secondary IPv4 of a
  strict device is dropped by the MAC rule in every state incl. LAN/admin
  (no MAC-based DNS), with one ACTIVE-only exception: DHCP client traffic
  (UDP source port 68 → destination port 67 from source 0.0.0.0 to
  255.255.255.255, subnet broadcast, eBlocker or gateway) passes before the
  MAC DROP so lease obtain/renew works; OUTAGE keeps drop-all (no DHCP
  during outage per Q1). A DHCP server reachable only via a unicast address
  outside those destinations is not covered (use broadcast/DHCP on
  eBlocker/gateway or static lease). A not-yet-known/rotating IPv6 address
  can still use destination-restricted ND/RS/NA but cannot use IPv6 DNS and
  is otherwise dropped. Ensure DHCP/device refresh learns the address; the
  device-change listener reconciles firewall/DNS/state file immediately when
  learned. In ACTIVE, IPv4 DNS via the known IPv4 works; during outage DNS
  to eBlocker answers REFUSED for external names while local names/zones
  continue. **MAC randomization / new identity:** if a device randomizes or
  changes its MAC and takes a new IP it no longer matches the strict MAC/IP
  rules and appears to eBlocker as a new device (new device ID without
  `torStrictMode`), so strict protection must be enabled again for it.
  **CoreDNS reload-lag residual:** CoreDNS strict REFUSED/resolver mapping
  is IP-keyed and unlisted clients fall through to the global default
  resolver; the fail-closed guard is the firewall MAC/IP DROP. On learning a
  new address the firewall is updated before CoreDNS reloads asynchronously,
  leaving a narrow window where a new IP is firewall-allowed but not yet in
  the CoreDNS view (slice-B/follow-up may defer that allowance or make
  CoreDNS fail closed for strict deployments).
  Resolver state is re-asserted and verified using the effective resolver
  (`assigned override ?? default resolver`, so global default `tor` works
  without an override) before `enforced=true`; in ACTIVE
  normalization/validation runs before the firewall apply, and a
  pending/unverified resolver reports `enforcement_pending`. In
  `OUTAGE`/`UNKNOWN` the fail-closed firewall snapshot (drop rules), DNS
  blocked REFUSED view and Go state file are applied even if resolver
  normalization/verification fails (e.g. externally changed resolver + Redis/
  write failure), while status stays `enforced=false`
  (`enforcement_pending`/`enforcement_failed`) and the apply is retried;
  recovery to ACTIVE still requires the verified `tor` resolver before
  `enforced=true`. Squid ACL update/reload is verified (last reload
  unknown/failed forces synchronous reload); a failed reload leaves strict
  `enforcement_failed`/retrying rather than reported enforced. **Apply
  failure degradation:** if a fail-closed layer itself (firewall, DNS blocked
  view, Squid reload or state file) fails during ACTIVE→OUTAGE, the previous
  ACTIVE strict rules remain until retry succeeds (internet IPv4 stays
  fail-closed via the Tor path, IPv6/QUIC block remains, unknown-IPv4 MAC
  drops remain, but known strict IPv4 LAN/admin access stays reachable for
  the retry window). Strict-abort precondition no-ops without touching Tor
  when the device is not strict-enabled/enforced/ACTIVE
  (`strict_mode_not_enabled`/`strict_enforcement_not_applied`); restore
  verification requires applied ACTIVE enforcement, not only health state.
* **Config keys:** four new keys at P3 (total **453** then; P4.2 adds two,
  strict mode adds `tor.strict.poll.seconds=2` (1..10, 0 → default) and
  `tor.strict.recovery.stable-polls=3` (1..10, 0 → default), reference now
  **457**): `tor.status.cache.seconds=3` (1..60), `tor.geoip.v4.file`,
  `tor.geoip.v6.file`, `tor.probe.timeout.millis=2000` (250..10000).
  Device-bound leak probes (`eblocker-tor-probe` unshare/nsenter holder +
  veth helper) and `tor_transport` (HTTPTunnelPort 12347) are active without
  new config keys; slice C UI is in #176. Helper requires `iproute2`,
  `python3` and util-linux (`unshare`/`nsenter`/`setsid`); route/neighbor
  conflicts fail closed and crash residue is cleaned by
  watchdog/startup/reconcile. `eblocker-coredns` 0.9-14 is required for the
  `strictrefuse` view and windowed `dns_cache_bins` counters.

### Developer statistics hub backend (P1, issue #95)

The read-only statistics hub endpoints
`/api/adminconsole/developer/statistics/{overview,devices,dns,firewall,https,vpn-tor,system}`
(present in `docs/DEVELOPER_MODE.md`) add no Redis keys and no configuration
keys (`docs/configuration-reference.md` remains at 457 keys). They reuse
existing services and require admin-console JWT plus active Developer Mode.

* **Caching:** responses are cached in-process for 10 s per endpoint and
  canonical context query (max 64 entries, LRU); a restart or waiting 10 s
  yields fresh data. Cached responses are read-only and admin-scoped; no
  cross-endpoint or cross-device-filter entries are shared. If a panel looks
  stale after changing source data, wait for the TTL or request a different
  context.
* **Source limits / honest markers:** DNS resolver statistics come from
  `DnsStatisticsService` (`dns.server.stats.days`, default 1 day retention)
  and can therefore be missing (`missing`/`no_data`) for ranges older than
  its retention even when the analysis capture start is 7 days; comparison
  windows that would require more than 8000 bucket iterations or explicit
  units exceeding 240 points are marked `partial`/`no_time_resolution` and
  series are capped at 240 points. DNS buckets are end-bounded: when the
  final interval bucket crosses a window/compare end (coarse explicit unit,
  unaligned custom range), the point end is clipped and counts come from
  exact aggregate-difference counts for the tail (latency/rating omitted on
  that point); if the difference cannot be computed the fetch reports
  `partial`/`no_time_resolution` instead of contaminated values. Effective
  bucket seconds consider the longer of current and comparison windows
  (DST sameTime* comparison, including the 25 h sameTimeLastWeek compare
  window across spring-forward), keeping both within 240 points. Overview
  DNS KPI comparisons propagate resolver compare-source failures/limitations
  (`unavailable/source_unavailable` or `unavailable/no_time_resolution`),
  matching the DNS endpoint. Legacy DNS cache counters remain a snapshot of
  the CoreDNS cachestats window (`not_window_scoped`, comparison
  `insufficientData`), while restarts/flushes/last restart/last flush appear
  in the `sinceBoot` strip. Window-filtered cache counters come from the
  additive `dns_cache_bins` hash (1-minute UTC bins) when available; without
  bins the response falls back to `windowScoped:false` with
  `no_time_dimension` and `binsReason:"no_time_bins"`.
* **Firewall/HTTPS markers:** `FilterStatisticsService` provides
  minute-resolution window totals and series (bins clipped to the requested
  window); `DomainRequestRecorder` aggregates per-domain counters over the
  whole recording range without a time axis, so domain totals/top domains
  are `partial`/`no_time_resolution`; per-request decisions are served by the
  #97 `pf.decisions` API (P1.6 in DEVELOPER_MODE.md). Domain totals/top domains
  are deduplicated per unique domain across devices (`domains.total ==
  totalDomains`; mixed DNS blocked/allowed across devices is
  `partiallyBlocked`). With a device filter, since-boot filter totals are
  recomputed for the device IPs from the filter-total reset timestamp only
  when that reset lies within the `filter.stats.days` retention cutoff
  (default 7 days, same start-of-day cutoff as counter pruning, using the
  raw configured value without clamping; `0` puts the cutoff at start of
  today and negative values put it in the future, so they always fall
  back); a reset older than retention cannot be reconstructed because
  per-IP counters are pruned while global totals persist. A missing/null
  total reset timestamp uses the boot reference/kind (`bootTime`, `boot`). If the reset predates the cutoff or the
  scan fails, global totals are still shown but marked
  `partial`/`device_filter_partial` with `deviceFilter.partial:true` and
  `deviceFilter.unfilteredFields` naming `sinceBoot:firewall.total.queries`
  and `sinceBoot:firewall.total.blocked` (overview behaves the same). SSL failures are windowed by stored occurrences (capped at 32
  per connection; `occurrences_truncated` marker) with categories from the
  #101 mapping; untimed connections are counted separately
  (`missing_timestamps`). Device filters on HTTPS/VPN-Tor are partial
  (`device_filter_partial`); DNS/System filters are unsupported and echoed
  as `unsupported_device_filter`.
* **Tor/VPN/System:** Tor telemetry beyond the existing control-connection
  boolean, routed device flags and exit-node country setting is marked
  `missing`/`not_instrumented` until P3 F4; the hub only reads the existing
  `TorController.isControlConnectionAvailable()` value (backed by a
  `volatile` field for cross-thread visibility) and opens no connection.
  VPN profile truncation is reported separately via `vpnProfilesTruncated`
  while `routedDevicesTruncated` only covers the routed-device list. System is a bounded snapshot (`comparison` unavailable,
  `no_time_series`); events expose only type/timestamp (no event details),
  service states come from the existing developer service helper and are
  marked `missing`/`source_unavailable` if the helper fails.
* **Checks:** `GET` endpoints only; strict query validation returns 400
  `adminconsole.statistics.error.invalidRequest` (or F1 context/device/range
  keys); oversized query/body returns 413. Verify with an admin-console JWT
  (never commit tokens) e.g. `curl -fsS -H "Authorization: Bearer <admin-jwt>"
  https://<eblocker>/api/adminconsole/developer/statistics/overview?preset=1h`;
  inactive Developer Mode returns 403. Responses/logs contain no domains in
  logs and no URL/header/content payloads; event details are omitted. No
  shell scripts changed; `bash -n` checks are not required for this change.

### P1.5 statistics hub DNS/firewall/HTTPS aggregates (issue #96)

Additive backend extension of the P1 statistics hub endpoints; no new
config keys (reference now 457). CoreDNS `cachestats` adds the additive
Redis hash `dns_cache_bins` (legacy `dns_cache_stats` semantics unchanged).

* **DNS:** `resolvers[]`/`nameservers[]` now expose `timeouts` (count, total,
  rate/status/reason, compare counts/rate, timeout/rate comparison) and DNS
  series points include `total`/`timeoutRatePercent`; top-level
  `compareSeries[]` mirrors `comparePoints` as aligned comparison series per
  nameserver (`id:"dns.compare.<resolver>.<nameServer>"`,
  `scope:"compare"`, compare bounds, ≤240 points; separate namespace from
  `dns.resolver.*`). Existing
  fields and statuses are unchanged. Rates are omitted when the denominator
  is zero (`no_denominator`) only when the source is available, otherwise the
  source reason (`no_data`/`source_unavailable`) is used; compare
  failures/bucket guard limits propagate
  `unavailable/source_unavailable` or `unavailable/no_time_resolution`.
* **DNS cache windowed counters:** CoreDNS `cachestats` publishes unpublished
  hit/miss deltas per UTC minute bin every 5 s to `dns_cache_bins`
  (`<binStartEpochMillis>:hits`/`:misses`), trims bins older than 24 h + one
  bin once a minute and refreshes a 26 h TTL; cache flushes keep published
  history bins and drop only unpublished deltas (≤5 s can be lost on
  crash/restart/Redis error). `cache.windowCounters` reports hits/misses/
  hitRate and comparison counts/rates/deltas clipped to the analysis and
  compare windows, with `resolutionSeconds:60`, `flushIntervalSeconds:5`,
  `firstBin`/`lastBin`, `coveredFrom`/`coveredTo`, `binsIncluded`,
  `boundaryBins`/`boundaryPartial`, `coveragePartial`,
  `retentionSeconds`/`retentionTruncated` and window status priority
  `partial/retention_truncated` > `partial/coverage_partial` >
  `partial/boundary_partial` > `measured`; empty windows are
  `missing/no_data` with null counters, hit rate is omitted with
  `missing/no_denominator` when the denominator is 0, and Redis read errors
  mark `missing/source_unavailable` with `windowScoped:false`. Legacy
  `cache.hits/misses/hitRate` stay the snapshot (`partial`/
  `not_window_scoped`), restarts/flushes stay in `sinceBoot`. Without bins
  (old CoreDNS) the fallback keeps `windowScoped:false`,
  `windowScopedReason:"no_time_dimension"`,
  `windowCounters.status:"missing"`/`reason:"no_time_dimension"` and adds
  `binsReason:"no_time_bins"`. A `dns.cache.window` source mirrors the
  window status/reason (`captureStart` = `firstBin` when bins exist). No
  series is emitted for cache in this increment (counts + comparison only).
* **Firewall:** `windowDomains` is computed from recorder bins
  (`domainRecorder.binLengthInSeconds`, default 3600 s; bins are detached
  copies; persisted reads happen outside the recorder monitor so Redis I/O
  cannot stall recordRequest): included bins
  overlap the requested window, `boundaryBins`/`boundaryPartial` flag bins
  crossing window edges, `coveredFrom`/`coveredTo` and `resolutionSeconds`
  show actual coverage, and `status` is `partial`/`bin_resolution`
  (`missing`/`no_data` or `source_unavailable` when no/failed bins). Legacy
  `domains`/`topDomains` remain full-recording (`partial`/
  `no_time_resolution`); exact per-request timestamps/rule provenance come from
  the #97 `pf:decisions:*` event store/API, not from changed recorder bins.
* **HTTPS:** `series` gains `https.failures` bucketed from stored failure
  occurrence timestamps (count + certError/tlsReset/other per bucket,
  clipped to window/compare bounds, ≤240 points each) with compare
  points/status. Untimed/truncated/device-filter markers propagate to the
  series status/reason; untimed connections are not bucketed; unavailable
  source yields `missing`/`source_unavailable` and no points. Legacy
  failure/category/app fields are unchanged.

## 8. Troubleshooting

### Tor

* Check `systemctl status tor@eblocker` and `journalctl -u tor@eblocker -n 100`.
* Config: `/etc/tor/torrc-eblocker` (generated from
  `/opt/eblocker-icap/conf/torrc.template` by `TorController`); instance
  `/etc/tor/instances/eblocker/torrc` is a symlink to it.
* Ports: control 9051 (cookie auth enabled; cookie at
  `/run/tor-instances/eblocker/control.authcookie`, group `_tor-eblocker`
  with `icapd` as member), DNSPort 9053, TransPort 12346 (IPv4/IPv6) and
  loopback HTTPTunnelPort 12347 (used by `tor_transport`; Tor's TransPort
  resets direct HTTP CONNECT; loopback-only, unauthenticated local Tor HTTP
  CONNECT proxy like other local Tor listeners). `TorController` writes `torrc` from
  `torrc.template` and sends `signal reload`; check that 12347 is listening
  after config reload. Verify listeners with
  `ss -lntup | grep -E '9051|9053|12346|12347'` and check
  `id icapd` / `namei -l /run/tor-instances/eblocker/control.authcookie` if
  Tor control fails. A healthy backend holds an established connection
  (`ss -ntp | grep 9051`); `TorController` authenticates with unquoted
  `AUTHENTICATE <hex>` (quoted hex is rejected by Tor with `515`).
* Traffic path: Squid marks Tor clients with firewall mark `0x100`
  (`tcp_outgoing_mark`), firewall rules redirect marked traffic to Tor;
  DNS for Tor devices uses `udp:127.0.0.1:9053`.
* If Tor is disconnected: check Internet connectivity, system clock
  (certificates/consensus), `torrc` validity, and whether the device
  actually has Tor enabled in settings. Tor has no bandwidth guarantee
  (see UI help text).
* Redis key `torCurrentExitNodes` and Tor config are included in
  diagnostics.

### OpenVPN / eBlocker Mobile and anonymization VPN clients

* **eBlocker Mobile server**: `systemctl status openvpn@eblocker`,
  `/var/log/openvpn.log`, `/var/log/openvpn-status.log`; config
  `/etc/openvpn/eblocker.conf` → `/opt/eblocker-icap/conf/openvpn-server.conf`
  (`port 1194`, `proto udp`, `dev tun33`, `server 10.8.0.0/255.255.255.0`).
  Keys/CA are in `/opt/eblocker-icap/keys/mobile/` and copied to
  `/etc/openvpn/`; control via `/opt/eblocker-icap/scripts/openvpn-server-control`
  (`start|stop|status|init|purge|update-crl|restore`).
* Check router port forwarding UDP 1194 (or mapped port) to the eBlocker's
  fixed IP, external IP/DynDNS (`my.eblocker.org`/DynDNS service), UPnP
  port mapping, and that the device's configuration has not been revoked.
* `openvpn_learn.sh`, `openvpn_server_up.sh`, `openvpn_server_down.sh`
  publish client address events to `vpn_address_update:in`.
* **Anonymization VPN client**: profiles under
  `/opt/eblocker-icap/network/openvpn`; state in Redis
  (`OpenVpnProfile:<id>`, `OpenVpnClientState:<id>`, `IsOpenVpnClient`,
  `OpenVpnServerEnabled`); start/stop scripts `openvpn_start`,
  `openvpn_killall`, `openvpn_up`, `openvpn_down`,
  `openvpn_setclientroute`/`openvpn_clearclientroute`,
  `vpn_policy_reconfigure`. Check `/var/log/eblocker/eblocker-system.log`
  and `journalctl` for script errors; check routing tables (offset 100) and
  per-profile ACLs in `/opt/eblocker-icap/network/openvpn/`.
* DNS for VPN clients uses pushed resolvers (`vpn_<id>` in
  `DnsServerConfig`); verify with `redis-cli get DnsServerConfig`.

#### WireGuard Lite/Full (Developer Mode experiment, Phase 2b)

* Only relevant while Developer Mode is active and the experiment mode is
  `LITE` or `FULL`; `wg-quick@wg0.service` is never enabled at boot. Inspect
  `GET /api/adminconsole/developer/wireguard/status` and
  `GET /api/adminconsole/developer/wireguard/preflight?targetMode=LITE|FULL`.
* Helper: `/opt/eblocker-icap/scripts/wireguard-server-control status-json`
  (root via `script_wrapper`); keys/config/ULA in `/etc/wireguard/`
  (directory `0700`, files `0600`, `wg0.ip6` holds the persisted ULA `/64`);
  `wg show wg0`; `ss -lunp | grep 51820`; `ip -4 route` shows
  `10.13.13.0/24 dev wg0`. In **LITE** `ip -6 addr show wg0` has no ULA
  address, `ip6tables-save` has **no** `wg0`/51820/ULA rules/NAT66 and
  clients are IPv4-only with an IPv6 leak warning; `mtu=1420`,
  `dnsPushed=false`. In **FULL** `ip -6 addr show wg0` shows `<ula>::1/64`,
  `wg show wg0` reports `mtu 1280`, `ip -6 route` has `<ula>::/64 dev wg0`,
  and `ip6tables-save`/`ip6tables -t nat -S` contain: `-i wg0` UDP/TCP 53
  DNAT to `[<ula>::1]:5300`, `-s <ula>::/64 -o eth0 -j MASQUERADE`, UDP/51820
  INPUT accept (TCP/51820 rejected), and FORWARD per-peer `2000::/3` accepts
  with `allowLanAccess` `fc00::/7`/`fe80::/10` accepts followed by `-i wg0`
  reject. IPv4 keeps `10.13.13.0/24` MASQUERADE, UDP/51820 INPUT and wg0 DNS
  DNAT to `10.13.13.1:5300`. DoT/DoQ 853 stay rejected ahead of WG allows.
  Tunnel DNS is mapped for peer IPs in `DnsServerConfig`
  (`resolverConfigNameByIp`, `filteredPeers`/`filteredPeersDefaultAllow`);
  bound peers use their device resolver/filter sets, unbound peers use the
  default filtered set. CoreDNS wildcard `:5300` must be reachable on the
  eBlocker IPv6/IPv4 addresses.
* `FULL` has hard IPv6/DNS preflight gates: IPv6 feature enabled, a real
  global unicast IPv6 (`2000::/3`; ULA/link-local do not count) on eth0,
  IPv6 forwarding, ip6tables NAT66, eBlocker DNS enabled and local listener
  reachable, and a valid ULA `/64` in network form without LAN/interface
  overlap (generated on first activation; read through the root helper or
  DataSource mirror, never direct file access as icapd). A host without a
  global IPv6 address (e.g. VM106 default) blocks FULL with `409
  preflight_failed` and check ids; invalid/corrupt or overlapping ULA blocks
  with `ipv6_ula` FAIL (invalid/overlap). LITE stays usable with the
  confirmable `ipv6_lite_leak` warning. `icapserver.service` is ordered
  `After=eblocker-coredns.service`; if boot-time IPv6/SLAAC/DNS readiness
  still fails, persisted FULL remains fail-closed
  (`ipv6_prerequisites_missing`) until re-applied. `LITE -> FULL` assigns
  peer `allowedIp6`, re-syncs dual-stack `wg0` (brief restart), enables IPv6
  firewall state and refreshes firewall; `FULL -> LITE` removes IPv6
  runtime/firewall state without preflight and keeps stored IPv6/routing
  fields inactive. Boot of a persisted FULL without IPv6 prerequisites fails
  closed (`lastError=ipv6_prerequisites_missing`, no `wg0`, keys/ULA kept).
* API mode gating: in `AUS` only `status`, `preflight`, `mode` and `reset`
  are served; endpoint, peers, LAN access, client-config and qrcode return
  `409 adminconsole.developer.error.wireguardModeInactive` (routing returns
  404 in `LITE`/`AUS`). Endpoint accepts IPv4/IPv6 literals (rendered
  `[addr]:51820` for IPv6) or DNS names. Peer views include `allowedIp6`;
  `PUT .../peers/{id}/routing` CUSTOM accepts IPv4, IPv6-only or mixed
  canonical CIDRs and never restarts `wg0`. Full `FULL_TUNNEL` client
  configs push `DNS = <ula>::1, 10.13.13.1` and `MTU = 1280`; Lite renders
  IPv4 only without DNS/MTU.
* Teardown: `POST .../wireguard/reset`, Developer Mode deactivation, factory
  reset or backup restore stop `wg0`, remove
  `/etc/wireguard/wg0.{conf,key,pub,ip6}`, peers/endpoint/mode file,
  ULA/prefix mirror, IPv6 firewall state and DNS peer mapping, and refresh
  IPv4+IPv6 firewall. v7 backups include WireGuard server/provider state
  and user/device authorization (see backup contract and Phase 4 section).
  If firewall apply fails during activation or switch,
  the transition rolls back (`wg0` stopped/restored, previous mode/state
  restored); failures return safe locale keys `wireguardEnableFailed` /
  `wireguardDisableFailed` / `wireguardModeSwitchFailed`.

#### WireGuard device/user authorization and Phase 4 hardening

* **Authorization:** Device and User grants are `wireGuardEnabled` (default
  `false`; generic device enabled/paused is orthogonal). Bound peers are
  active only when the bound device has the grant OR its assigned real user
  has the grant; unbound legacy/admin peers stay eligible; missing bound
  devices/users fail closed. Inspect/modify via
  `GET /api/adminconsole/developer/wireguard/authorization/devices`,
  `PUT .../authorization/devices/{deviceId}` and
  `PUT .../authorization/users/{userId}` (boolean body), and bind peers with
  `PUT .../peers/{id}/device` (`{"deviceId":"..."}` or `null`). Peer views
  carry `authorized`/`authorizationReason`/`assignedUserId`; `GET /status`
  carries `authorizedPeerCount`/`deniedPeerCount`; preflight reports the
  `authorization` check. Denied bound peers must not appear in
  `wg show wg0 allowed-ips`, `iptables-save`/`ip6tables-save` wg0 rules, or
  `DnsServerConfig` peer mappings. Reconciliation failure stops `wg0`
  fail-closed (no stale AllowedIPs/rules/mapping).
* **Peer sync:** peer-only changes use `wg syncconf wg0` via
  `wireguard-server-control apply-peers` (no interface flap); address/MTU/mode
  changes still restart `wg-quick@wg0`. Peer names are trimmed, non-empty,
  ≤64 chars, no control characters.
* **IPv6 DNS mapping:** tunnel DNS mapping includes IPv6 peer `/128`
  only while `WireGuardIpv6State` is active and the address matches the
  persisted ULA (`/etc/wireguard/wg0.ip6`); Lite/AUS/revoked/deleted peers
  are absent from `resolverConfigNameByIp`, `filteredPeers` and
  `filteredPeersDefaultAllow`. Device resolver mappings for LAN addresses
  remain intact for the outgoing provider.
* **Boot guard:** on invalid Developer Mode activation at boot,
  `developer_boot_guard` stops/downs interfaces first (`wg-quick@wg0`/
  `wg-quick@wg1`, provider helper `down` when `wg1` runtime artifacts exist,
  then force-deletes leftover `wg0`/`wg1` links), then removes
  `/etc/wireguard/wg0.conf`/`wg1.conf` and helper transfer files; unit/
  provider/link failures are logged and return non-zero. Keys/ULA/state are
  wiped by the inactive backend teardown. Valid activation leaves the
  runtime unchanged.
* **Fail-closed auth/binding reconciliation:** if an authorization or
  peer-binding change fails while `wg0` is active, the backend attempts to
  stop `wg0` and sets server state, mode file, firewall and DNS fail-closed
  to `AUS`/`enabled=false` with `lastError=authorization_reconcile_failed`
  (provider coexistence unblocked), even if the stop helper also fails. If
  the stop helper fails, `wg0` may remain present/unresponsive and must be
  stopped with the helper (`wireguard-server-control stop`) before
  re-applying the desired mode; otherwise re-apply the desired mode to
  restart with the authorized peer set and check `GET /status` and
  `authorization/devices` afterward.
* **Mode switch/start races:** LITE<->FULL reconciles target-mode peers
  before writing the interface config so `wg-quick@wg0` restarts with new
  Address/MTU/ULA; start/restore and switches re-check the authorization peer
  signature after `serverState=true`, after firewall/DNS apply (settling
  loop), under the shared peer lock so a racing revocation—including generic
  device assigned-user/delete/reset mutations serialized by
  `DeviceService`—removes the denied peer from `wg0`, firewall and DNS
  before the final settle.
* **Backup/export:** v7 `users.json` preserves `Device`/`UserModule`
  `wireGuardEnabled`; device CSV/TSV/XLSX export adds `WireGuard enabled`.
  Old archives load the fields as `false`: unbound peers stay active, bound
  peers require explicit grant. Restoring a v7 backup restores authorization
  before WireGuard peers reconcile; duplicate device bindings are rejected.
* **UI (Phase 4):** `Developer → WireGuard → Server (incoming)` shows the
  bound device, assigned user and authorization state per peer (denied peers
  marked with explanation), per-peer **Bind device / Change binding /
  Unbind** actions with confirmation (`PUT .../peers/{id}/device`; unbound
  admin peers stay eligible), and status counters `authorizedPeerCount` /
  `deniedPeerCount` with a denied warning. A peer created or bound to a
  device without a grant is denied and excluded from `wg0`, firewall and DNS
  until the device or its assigned real user is authorized. The
  **Authorization** panel shows the global runtime state/prerequisite, all
  tracked devices (device grant toggle, assigned user, effective
  Allow/Deny + localized reason) and users (real-user grant toggle; built-in
  system users are disabled and use device grants only). Toggles are
  confirmed from the API before updating (no optimistic state); after each
  action the overview, status and peers are reconciled from a fresh
  post-mutation load. Resource loads use per-resource request epochs
  (latest request wins), so an older in-flight GET is ignored and cannot
  revert a newer successful change; only the newest request controls loading
  flags and stale errors are dropped. Every mutation handler bumps the
  matching epoch before applying its local/PUT response: peer create/delete,
  peer binding, LAN toggle, routing save, device/user grants, mode apply and
  reset then await a fresh load, while endpoint save bumps the endpoint epoch
  and applies the authoritative PUT response directly (no post-save GET);
  AUS gating/deactivation also invalidate epochs and reset loading flags.
  Before the first authorization overview resolves the global runtime state
  shows a loading placeholder (`Loading...`) or `—` (after an error), never a
  misleading `Off`. Load errors/offline states and failed actions show
  localized alerts with retry/reload; binding failures (including
  offline/timeout) reconcile status, peers and authorization so a binding
  committed before the response was lost is shown; note device ids are
  URL-encoded in `PUT .../authorization/devices/{deviceId}`.
  If an action persists but runtime reconciliation fails
  (`409 wireguardAuthorizationFailed` / `wireguardPeerUpdateFailed`), the
  panel shows the fail-closed error, the status switches to `AUS` with the
  `authorization_reconcile_failed` warning banner and the persisted grant is
  kept (reasons show `GLOBAL_DISABLED` until the mode is applied again).
  Re-apply Lite/Full after fixing the cause; preflight reports the
  localized `authorization` check (`allowed=..,unbound=..,denied=..`) and a
  confirmable `WARN` when denied bound peers exist. A binding/create `400`
  `wireguardInvalidDevice` means the device is unknown; a `409` when binding
  usually means the device is already bound to another peer (the UI disables
  such devices, and the backend keeps one peer per device). Create/bind
  device failures: unknown/invalid/non-string `deviceId` -> 400
  `wireguardInvalidDevice`; already-bound device -> 409
  `wireguardPeerUpdateFailed`; malformed JSON/non-boolean authorization body
  -> 400 `wireguardInvalidAuthorization` (peer bind -> 400
  `wireguardInvalidDevice`, peer create malformed -> 400 `invalidRequest`);
  `wireguardInvalidPeerName` only for name issues.

#### WireGuard outgoing provider (Developer Mode experiment, Phase 3b)

* Only available while Developer Mode is active. API:
  `GET /api/adminconsole/developer/wireguard/provider/status`,
  `GET /api/adminconsole/developer/wireguard/provider/preflight?profileId=<id>`,
  and profile CRUD under `/api/adminconsole/developer/wireguard/provider/profiles`.
* UI: `Developer → WireGuard` has the sub-tabs **Server (incoming)** and
  **Provider (outgoing)** (`eblocker-ui` `DeveloperWireGuardProviderTab.vue`).
  The provider sub-tab is backend-driven only (no optimistic toggles):
  - **Status** polls `GET /provider/status` every 5 s while visible and
    shows state, active profile, `wg1` addresses, endpoint host/resolved
    IP:port, handshake age, rx/tx, `guardActive`, `killSwitchActive`/
    `killSwitchConfigured`, `ipv6Blocked`, DNS mode/`dnsResolverAttached`,
    assigned devices, retry attempt/countdown, localized `lastError`,
    `serverMode` (`AUS`/`LITE`/`FULL`, or `transitioning` while a server
    mode transition is reserved/in progress), helper/capabilities. Warnings appear for `DEGRADED`
    (`handshake_stale`/`interface_missing`), `SWITCHING`, `ERROR`,
    retry/backoff, `ipv6Blocked=true` (IPv4-only FULL_TUNNEL on an IPv6
    network), `killSwitch=false` (fail-open WAN/DNS fallback) and a
    non-`AUS` server mode. If the server experiment is LITE/FULL, stop it
    first; enabling a provider profile returns `409 wireguard_server_active`
    and the server switch returns `409 wireguard_provider_active`.
  - **Profiles**: create/edit profiles (addresses `/32`/`/128`, DNS
    `PROFILE`/`DEFAULT`, MTU, routing mode/custom CIDRs, kill switch,
    explicit DNS-leak acceptance, peers with `************` secret-keep
    semantics and `clearPresharedKey`), preview/commit wg-quick `.conf`
    imports, run preflight, enable/switch (preflight runs first; blocked
    checks prevent the PUT; warnings/switch require explicit confirmation;
    rollback errors are shown and status/profiles are re-fetched), disable
    (explicit fail-open confirmation; in a double-failure `ERROR` state the
    still-active previous profile shows **Retry enable** calling
    `PUT /enabled {enabled:true}` to reuse its held route, with Disable
    remaining the fail-open option), delete (warns active profile teardown)
    and regenerate key pairs (confirm; `?confirm=true` when peers exist).
    `Download .conf` and `Show QR` require a secret warning and are
    served with `Cache-Control: no-store`; the QR modal revokes its Object
    URL on close. `Reset provider data` confirms the full wipe
    (`POST /provider/reset`).
  - **Devices**: per profile, tracked devices come from
    `/api/adminconsole/devices`; `PUT /profiles/{id}/devices` without force,
    and on `409 device_conflict` the conflict list (Tor/VPN Connect/other
    provider) must be confirmed before the UI retries with `force=true`.
    Stale device ids are filtered by the backend on read.
  - **Troubleshooting UI states:** `DEGRADED` keeps the guard active when
    `killSwitch=true` (see below) and retries 5→10→20→40→60 s; `SWITCHING`
    shows the rollback-protected transition; `ERROR` with
    `lastError=disable_failed`/`profile_restart_failed` means teardown or
    restart failed and the status/profile panels should be refreshed before
    retrying. Preflight check ids (including `dns_leak_risk`, `ipv6_*`,
    `server_mode_exclusion`, `dns_disabled`/`dns_server_unroutable` values)
    are rendered with localized labels and measured values; unknown ids
    fall back to a generic label. The UI has no live-VM106 provider E2E
    run; it was verified against the mocked API contract of backend
    `e0938662`.
* Helper: `/opt/eblocker-icap/scripts/wireguard-provider-control status-json`
  (root via `script_wrapper`); runtime `/etc/wireguard/wg1.conf` (`0600
  root`, removed on disable/teardown; dual-stack `/32` and `/128` addresses
  are applied by the helper via `ip address add`, and `AllowedIPs` accept
  canonical IPv4/IPv6 CIDRs). Provider tables `wireguard<id>` and rules prio
  `offset+id` (`vpn.iproute2.rttables.offset`, default 100, passed to the
  helper as `--offset <n>`) are managed for both families via
  `wireguard_provider_routes` (`ip -4`/`ip -6 route`; set/clear/dns reject
  table ids colliding with 253/254/255, cleanup skips them) and
  `vpn_policy_reconfigure` (never deletes `openvpn<id>` rules). Squid ACLs live in
  `/opt/eblocker-icap/network/openvpn/wireguard-provider-<id>.acl`;
  `squid_reconfigure` copies both `vpn*.acl` and `wireguard-provider-*.acl`
  into `/etc/squid/` where the generated squid.conf references them, and
  disable/reset/teardown/factory reset remove the installed
  `/etc/squid/wireguard-provider-<id>.acl` copy as well. Verify both files
  exist after enable and `squid -k parse` / reload succeeds.
* Dual-stack and DNS: profiles with IPv6 addresses/`::/0`/dual-stack
  `LAN_ONLY` or mixed `CUSTOM` routes require IPv6 feature, IPv6 forwarding,
  ip6tables NAT66 and eBlocker DNS in preflight (`ipv6_feature`,
  `ipv6_forwarding`, `ipv6_nat66`, `ipv6_dns`, `ipv6_readiness`); missing
  gates return 409 `profile_invalid` without touching a running profile. An
  IPv4-only `FULL_TUNNEL` profile on an IPv6-capable network sets status
  `ipv6Blocked=true` and drops selected devices' public IPv6 in ip6tables
  INPUT/FORWARD plus marked eBlocker/Squid IPv6 egress in filter OUTPUT
  while guard is inactive (no WAN leak, no mark into `wg1`). Dual-stack
  `FULL_TUNNEL` mangle returns for LAN prefixes/eBlocker/loopback/link-local
  before marking, keeping on-link LAN IPv6 local. `dnsMode=PROFILE`
  registers `wgprovider-<id>` (and `wgprovider-<id>-v6` for mixed dual-stack
  DNS lists) and maps selected device IPv4/IPv6 addresses to the matching
  CoreDNS view; CoreDNS ignores `bind_host`, so tunnel routing is enforced
  by destination policy rules `ip -4 rule to <dns>/32 lookup <numeric table>`
  / `ip -6 rule to <dns>/128 lookup <numeric table>` (priorities
  `1000+id*8+slot`) installed/refreshed via `wireguard_provider_routes
  dns-set` and removed for the stopped profile's route by `dns-clear`/
  `clear`/`cleanup` (disable, fail-open, switch cleanup, teardown);
  `vpn_policy_reconfigure` deletes only fwmark rules, so target/held
  destination rules survive A→B switch route reconciliation and VPN Connect
  route changes. Only IPv6 DNS servers may appear in ip6tables guard rules
  (IPv4 literals are filtered out; mixed dual-stack DNS lists are valid);
  guard OUTPUT drops profile DNS destinations only for UDP/TCP 53. Stale
  cleanup matches only `lookup wireguard<id>` rules in the priority range.
  The default resolver is restored on disable/fail-open.
  `dnsMode=DEFAULT` in `FULL_TUNNEL` with `killSwitch=true` requires explicit
  `acceptDnsLeak=true` (`dns_leak_risk` hard fail otherwise); CUSTOM/LAN_ONLY
  profile DNS outside tunnel CIDRs warns `dns_server_not_routed`.
  DoT/DoQ (853) rejects remain ahead of all provider rules.
* QUIC/HTTP3: the local QUIC proxy does not mark upstream sockets. For
  provider-selected devices in tunnel/guard/`ipv6Blocked` states (IPv4 and
  IPv6, including selected device MACs for IPv6 privacy addresses), the NAT
  HTTP/3 redirect to the QUIC proxy is skipped and external UDP/443 is
  rejected in FORWARD so clients fall back to TCP/Squid (marked/tunneled);
  local/LAN/ULA/link-local QUIC stays accepted for selected devices in both
  families; unselected devices keep existing QUIC proxy behavior. Verify with
  `iptables -t nat -S | grep 3140` / `ip6tables -t nat -S | grep 3140` and
  `iptables -S FORWARD | grep 'udp dpt:443'`; check `ip -4/-6 rule | grep
  'lookup 10[0-9]'` for DNS destination rules (prefs 1008–3039) and
  `ip -4/-6 rule | grep 'to .*lookup'` (DNS rules survive route add/remove
  and VPN Connect reconciliation; only old/disabled routes' dns-clear removes
  them).
* Kill switch / DEGRADED: health polls `status-json` every 5 s
  (`wireguard.provider.status.interval.seconds`); keepalive > 0 handshake
  older than 180 s (`wireguard.provider.handshake.timeout.seconds`) or a
  missing `wg1` enters `DEGRADED` with retry backoff 5→10→20→40→60 s
  (`retryAttempt`, `retryInSeconds` in status). With `killSwitch=true` the
  `provider-guard` chain (IPv4+IPv6 FORWARD), marked OUTPUT drop (Squid
  HTTP(S) and tunnel-bound DNS) and tunnel resolver stay active so selected
  devices' tunnel-bound traffic and DNS fail closed while LAN/admin and
  unselected devices stay reachable; with `killSwitch=false` marks/routes/
  guard/Squid ACL are removed, the default resolver restored (WAN fallback)
  and status stays `DEGRADED` with `lastError`. Recovery after a fresh
  handshake re-adds marks/routes/DNS; explicit disable/fail-open removes all
  provider rules/ACL/resolver/guard and returns to `DISABLED`.
* Profile switching (A→B): enabling B while A is active runs `SWITCHING`:
  guard for the union of A/B devices when either profile has `killSwitch`,
  start B and verify handshake, install B marks/routes/firewall/Squid/DNS,
  stop A and remove A runtime/route/ACL/resolver. Failure restores A and
  reports `409 handshake_failed` reason `profile_switch_failed`; if restore
  also fails runtime stays `ERROR` with guard preserved. Stale provider
  policy rules/tables/Squid ACLs/resolvers are cleaned on last-route
  delete, boot restore/init and wipe; rules are deleted by explicit priority
  (`vpn_policy_reconfigure --delete-prefs`), tables by numeric id
  (`wireguard_provider_routes cleanup`, skipping mapped OpenVPN ids and
  reserved tables 253/254/255), and `wgprovider-*` resolver entries are
  removed with default resolver restoration. While a failed restart/switch
  leaves `ERROR` with a live guard, device reassignment/edits and
  routing/DNS edits update runtime guard inputs, DNS mappings, resolver
  registration, table routes and DNS destination rules without restarting
  `wg1`; `killSwitch=false` double-failure ERROR restores the default
  resolver and removes the provider resolver/table/DNS rules. Re-enabling an
  `ERROR` profile reuses/clears its existing held route (no fwmark leak).
* Check routing/firewall: `ip rule | grep wireguard`, `ip -4/-6 route show
  table wireguard<id>`, `iptables -t mangle -S vpn-router`, `iptables -t
  nat -S | grep wg1`, `iptables -S provider-guard`, `ip6tables -t mangle -S
  vpn-router`, `ip6tables -t nat -S | grep wg1`, `ip6tables -S
  provider-guard`, `ip -6 addr show dev wg1`, `ip link show wg1`.
  Resolver check: `DnsServerConfig.resolverConfigs.wgprovider-<id>` /
  `wgprovider-<id>-v6`, `resolverConfigNameByIp` maps selected device IPv4
  IPs to `wgprovider-<id>` and IPv6 IPs to `wgprovider-<id>-v6` when present
  while connected (default mapping absent when disabled/fail-open), and
  `ip -4/-6 rule` has destination rules for each profile DNS server while
  active (none after disable/fail-open/switch cleanup).
* Teardown: `POST .../provider/reset`, Developer Mode deactivation, factory
  reset or backup restore stop `wg1`, delete `/etc/wireguard/wg1.conf` and
  transfer files, remove `wireguard<id>` tables/rules, provider Squid ACLs
  (source and `/etc/squid/` copy), `wgprovider-*` resolvers, restore
  default resolvers and refresh IPv4+IPv6 firewall. Disabling an inactive
  provider profile never tears down the active profile's tunnel. Server
  `PUT /mode` is blocked with `409 wireguard_provider_active` while a
  provider profile is enabled/active, and provider enable/switch is blocked
  with `409 wireguard_server_active` while the server experiment is
  Lite/Full or transitioning.
* No live VM106 run is part of the Phase 3b implementation PR; real kernel
  wg1 dual-stack/NAT66/Squid/DNS kill-switch/switch behavior remains VM106
  QA scope.

### DNS / CoreDNS

* `systemctl status eblocker-coredns unbound`; check
  `ss -lntup | grep -E ':(5300|5354)\b'` (CoreDNS on 5300 TCP+UDP, local
  DNSSEC validator on `127.0.0.1:5354` when DNSSEC validation is enabled).
  There is intentionally **no listener on port 53**: client DNS over UDP and
  TCP port 53 is DNATed/REDIRECTed to CoreDNS on 5300. Verify the firewall
  redirect for both transports with
  `iptables -t nat -S | grep -- '--dport 53'` and
  `ip6tables -t nat -S | grep -- '--dport 53'` (expect `-p udp` and `-p tcp`
  DNAT/REDIRECT rules to port 5300; direct queries to the eBlocker IP and,
  with DNS firewall enabled, client queries to external DNS servers).
  Live TCP/53 check: `dig +tcp @<eBlocker-IP> example.org A` and
  `dig +tcp @<IPv6-link-local> example.org A` must return NOERROR; a blocked
  test domain must return `169.254.93.109` over TCP/53 as well (filter/
  domainfilter run over TCP). TC-bit/retry check: force a truncated UDP
  answer with `dig @<eBlocker-IP> <large-zone-name> A +bufsize=512 +ignore
  +notcp` (expect `tc` and partial answers), then run the same query without
  `+ignore`/`+notcp` and verify the automatic TCP retry returns the full
  answer without `connection refused`. Keep client TCP/53 and upstream TCP
  fallback separate: the target resolver counters must show a TCP query for
  `localzones` TC/upstream fallback even when the client used UDP.
  Limits (4.6.10): IPv6 host rules are created dynamically when eBlocker
  learns host IPv6 addresses; `::1:53` has no IPv6 loopback OUTPUT rule
  (existing boundary; `::1:5300` works); `tun33` and Tor/VPN views are covered
  by unit/golden/Go tests but were not live-tested; DoT/DoQ 853 stays blocked
  and Tor DNSPort 9053 stays UDP-only when DNS firewall is disabled. VM106
  dev verification: 74/74 checks PASS, rollback 4.6.9 clean; final VM106
  release verification with the published 4.6.10 packages passed **22/22**
  DNS over TCP/53 + Localzones checks (NAT IPv4 3/3 + IPv6 31/31) and
  **285/285** overall (`/var/lib/eblocker-vm/evidence/4.6.10/vm106-final/REPORT.md`).
  Dev evidence:
  `/var/lib/eblocker-vm/evidence/dns-tcp-feedback-4610/vm106-dev/REPORT.md`
  and `CONTRACT_ADDENDUM.md`.
  Verify the packaged Unbound config with
  `test -f /etc/unbound/unbound.conf.d/eblocker-dnssec.conf` and check
  `journalctl -u unbound` for validator errors.
* Enable flag file: `/opt/eblocker-icap/conf/eblocker/eblocker-dns.enabled`
  (created when DNS server enabled; `/etc/resolv.conf` should point to
  `127.0.0.1` in DNS-server mode, and dhclient hook suppresses
  `/etc/resolv.conf` updates while the flag exists).
* Inspect configuration/state in Redis:
  `redis-cli get DnsServerConfig`, `redis-cli get EblockerDnsServerState`,
  `redis-cli get networkState`, `redis-cli get gateway`.
* Trigger re-read/flush: backend publishes `update`/`flush` on channel
  `dns_config`; restarting `eblocker-coredns` or `icapserver` re-applies
  config. Check logs via `journalctl -u eblocker-coredns`.
* Test resolution locally: `dig @127.0.0.1 -p 5300 eblocker.org` (or
  `nslookup -port=5300 eblocker.org 127.0.0.1`), `dig @127.0.0.1 eblocker.org`
  (loopback port 53 DNAT) and `dig +tcp @127.0.0.1 eblocker.org` (TCP loopback
  DNAT). From a LAN client also check `dig +tcp @<eBlocker-IP>
  testgeraet.fritz.box A` and a large UDP answer with `+bufsize=512` followed
  by the automatic TCP retry: both must reach CoreDNS on 5300. Test blocked
  domain against the domain-blocking service: `printf '192.168.1.50 dns example.com -\n' | nc 127.0.0.1 7777`
  should return `OK ...` if blocked, `ERR` otherwise.
* Check upstream resolvers: custom defaults `1.1.1.1, 9.9.9.9`; DHCP
  nameservers; Tor `127.0.0.1:9053`; VPN pushed resolvers. If the router's
  DNS is broken, automatic mode may have no upstream nameservers; set custom
  resolvers in the UI.

#### Diagnose local DNS zones (4.6.9)

Local DNS zones (`DnsServerConfig.localDnsZones`, CoreDNS 0.9-10 `localzones`
plugin, settings tab `#!/dns/localzones`) forward explicitly configured
zones to an internal target resolver over UDP/TCP; with no active rules the
Corefile is byte-identical to the previous configuration.

1. **Configuration state:** `redis-cli get DnsServerConfig` must contain the
   normalized `localDnsZones` list (zones lowercase with one trailing dot).
   In the UI open DNS firewall → “Lokale DNS-Zonen”; the tab requires DNS
   firewall and BAS license and uses the admin-console token. A wrong app
   context returns HTTP 401 `error.token.invalidContext`; missing/corrupt
   tokens also return 401.
2. **Corefile check:** inspect `/run/eblocker-coredns/Corefile` (working
   directory `/run/eblocker-coredns`):
   `grep -n -A8 -B2 localzones /run/eblocker-coredns/Corefile`. Active rules
   appear as `rule <zone> <target> <port> [iface]` inside `localzones { ... }`
   (per view); Tor/VPN views without permission contain `deny <zone>`.
   `fritz.box.` and real subdomains match, lookalikes such as
   `fritz.box.example.org` do not; `hosts` entries and `domainfilter`/
   `filterstats` run before `localzones`; all rules run before `cache` and
   the global `forward`. An empty/disabled rule set must not add a
   `localzones` block. Check `journalctl -u eblocker-coredns` for atomic
   write/reload/rollback errors; `systemctl restart eblocker-coredns` re-reads
   the persisted config.
3. **Live resolution:** `dig @127.0.0.1 -p 5300 testgeraet.fritz.box A`,
   `dig ... AAAA/TXT/SRV`, and `dig ... +tcp`; also test port 5300 over
   IPv4/IPv6 loopback. Test the client transport explicitly: `dig @<eBlocker>
   testgeraet.fritz.box A` (DNS firewall UDP/53 redirect), `dig +tcp
   @<eBlocker> testgeraet.fritz.box A` (TCP/53 redirect) and a large UDP
   answer with `+bufsize=512` (TC bit, then the client's TCP retry must reach
   the same local zone answers). Upstream TCP fallback is independent from
   client TCP/53: check the target resolver counters show a TCP query when
   its UDP answer was truncated. Local answers have `AD=0`; NXDOMAIN/NODATA
   come from the target; failures return SERVFAIL (bounded retries, no
   fallback to the global resolver). Tor/VPN profiles without
   `allowTor`/`allowVpn` must return `REFUSED` locally without upstream
   traffic.
4. **Diagnostics `/stats`:** in the UI click “Diagnose aktualisieren” or call
   `GET /api/adminconsole/dns/config/local-zones/stats` with an admin-console
   Bearer token. Entries show per-zone `hits`, `errors`, `latencyMsAvg` and
   generic `lastError`/`lastErrorUnix`; Redis hashes are
   `dns_localzone_stats:<zone>` and contain no query names, client addresses
   or device names. Counters reset when the rule list changes. **Scope:**
   hits/errors are only counted for queries that reach CoreDNS and are
   answered by the `localzones` plugin; connections refused or dropped before
   CoreDNS (for example an unreachable DNS port or a TCP connection reset by
   the firewall/kernel) do not appear in `/stats`, so an unchanged error
   counter does not prove that every client transport is reachable — always
   test UDP and TCP port 53 separately (see step 3). A `lastError`
   such as `upstream failure`, `timeout`, `unreachable`, `concurrency limit
   exceeded` or a CNAME/filter/downstream reason is mapped to a localized
   message in the UI.
5. **Test query `/test`:** use the inline test in the tab or `POST
   /api/adminconsole/dns/config/local-zones/test` with an admin-console token
   and JSON `{zone,targetAddress?,port?,interfaceName?,name,type}` (names must
   equal the zone or be a subdomain; types A, AAAA, NS, CNAME, SOA, PTR, MX,
   TXT, SRV, SVCB, HTTPS, ANY, CAA). Without `targetAddress` the stored rule is
   used (disabled rules can still be tested); with `targetAddress` an unsaved
   target can be tested without changing config/cache. The query goes directly
   to the target (UDP with TCP fallback, 2 s timeout) and does not exercise the
   client-profile/blocklist chain.
6. **DHCP router suggestion `/router`:** `GET
   /api/adminconsole/dns/config/local-zones/router` re-reads and re-validates
   the current DHCP router on every call and returns
   `{available,address,port,error}`. The UI never applies it automatically;
   “DHCP-Router übernehmen” asks for confirmation and creates an unsaved rule
   with target/port only (zone still empty). If unavailable, configure a
   manual internal target.
7. **Common validation error codes (`"<CODE>: message"`, HTTP 400):**
   `LOCAL_ZONE_INVALID_ZONE` (root/wildcard/empty label/non-LDH/too long),
   `LOCAL_ZONE_DUPLICATE` (case-insensitive, also across disabled rules),
   `LOCAL_ZONE_INVALID_TARGET` (not a bare IP/IPv4-mapped IPv6),
   `LOCAL_ZONE_TARGET_NOT_ALLOWED` (public/documentation/CGNAT/multicast/
   IPv4 link-local/unspecified), `LOCAL_ZONE_TARGET_OWN_ADDRESS` (eBlocker
   interface address), `LOCAL_ZONE_TARGET_LOOPBACK_SERVICE` (reserved eBlocker
   loopback service port), `LOCAL_ZONE_INTERFACE_REQUIRED` (IPv6 link-local
   without interface), `LOCAL_ZONE_INTERFACE_NOT_ALLOWED` (interface on a
   non-link-local target), `LOCAL_ZONE_INVALID_INTERFACE`,
   `LOCAL_ZONE_INVALID_PORT` (outside 1–65535), `LOCAL_ZONE_INVALID_DESCRIPTION`
   (>200 chars/control characters), `LOCAL_ZONE_INVALID_RULE` (null entry),
   `LOCAL_ZONE_NOT_FOUND` (test without stored rule/target),
   `LOCAL_ZONE_INVALID_QUERY_NAME` (name outside zone),
   `LOCAL_ZONE_INVALID_QUERY_TYPE`, `LOCAL_ZONE_INVALID_REQUEST` (missing/
   unparseable body) and `LOCAL_ZONE_ROUTER_UNAVAILABLE` (no DHCP router).
8. **Backup/restore:** `.eblcfg` DNS backup (`eblocker-config/dns.json`)
   includes `localDnsZones`; verify/import validate with the same validator
   and reject invalid rules. Legacy backups without the field restore an empty
   list. Note the platform-wide follow-ups in 4.6.9: full backup import with
   `includeKeys=true` may drop the HTTP response through the pre-existing
   SSL-context rebind (import still completes; `includeKeys=false` responds
   200), and `UsersBackupProvider`/`importDevices` can duplicate system users
   and clear device IPs. For a DNS-only check use the dedicated DNS backup
   round-trip.

#### Diagnose central domain rules (4.6.10 item 4c)

Central rules created in Settings → Devices → device → **Central rules** are
stored in the Redis key `CentralDomainRulesConfig` (JSON
`{"rules":[...],"nextRuleId":N}`). The admin API is
`/api/adminconsole/centraldomainrules` (list/apply `GET`/`POST`, preview
`POST .../preview`, remove `DELETE .../{id}`, undo/restore
`POST .../{id}/undo`). Check from an authenticated admin console session or
inspect the stored JSON with `redis-cli GET CentralDomainRulesConfig`:

1. **Rule has no effect:** confirm the affected device set in the preview or
   list (device scope vs. user-list scope matches `operatingUser` and
   `assignedUser`), check the device is enabled and not paused, and remember
   that a central allow never bypasses malware or parental-control filters
   (`DomainBlockingService` logs filter reloads on rule changes). HTTPS
   warnings in the preview are informational for URL pattern blocking; DNS/
   domain blocking still applies.
2. **Conflict or confirmation error (`409`):** re-run the preview; opposite or
   same-action overlapping central rules and local counter-rules require
   `confirmConflict=true` (the UI sends it only after the preview). Exact
   duplicate rules are rejected until the existing rule is removed; verify the
   local operating-user lists in the preview (`LOCAL_ALLOW`/`LOCAL_BLOCK`).
3. **Undo/restore:** `POST .../{id}/undo` removes the rule and restores any
   opposite central rules replaced by it; `DELETE .../{id}` removes the rule
   permanently. After a device switch, late preview responses are ignored by
   the UI; a failed write clears the preview and reloads the list.
4. **Backup note:** central rules are stored as a global entity and are not
   part of `UsersBackupProvider`'s per-user custom domain filter backup.

#### Diagnose security hardening and OpenSSH 10.7p2 (4.6.10, PR #56)

1. **ICAP loopback check:** `ss -lntp | grep 1344` must show only
   `127.0.0.1:1344` (often `[::ffff:127.0.0.1]:1344`), not `*:1344` or
   `0.0.0.0:1344`. Locally `nc -z 127.0.0.1 1344` and an ICAP
   `OPTIONS icap://127.0.0.1:1344/` must succeed; a connect to the LAN
   interface address on 1344 must be refused. `icapBindAddress` in
   `configuration.properties` defaults to `127.0.0.1`; there are no external
   ICAP clients (Squid, QUIC proxy, TLS forwarder use loopback). Check
   `journalctl -u icapserver` for `Starting eBlocker Core failed`/`setuid(0)`
   errors and `/var/log/eblocker/eblocker-system.log` for `Core start-up
   complete!` and `ICAP_SERVER=OK`.
2. **Systemd profiles:** `systemctl show -p NoNewPrivileges -p ProtectSystem
   -p ProtectHome -p PrivateTmp -p ProtectKernelTunables
   -p RestrictAddressFamilies -p CapabilityBoundingSet <unit>` for
   `eblocker-coredns`, `certvalidator`, `squid` and `unbound`; expect
   `NoNewPrivileges=yes`. For `icapserver` expect `NoNewPrivileges=no`,
   `ProtectSystem=strict`, `ProtectHome=yes`, `PrivateTmp=yes`,
   `ProtectControlGroups=yes`, empty `AmbientCapabilities` and the 12-capability
   set — **intentional** because setuid-root `script_wrapper` helpers need
   `PR_SET_NO_NEW_PRIVS` not forced by systemd 252. Do not re-add
   `ProtectKernelTunables/Modules`, `ProtectClock`, `ProtectHostname`,
   `RestrictAddressFamilies`, `RestrictNamespaces`, `RestrictRealtime`,
   `RestrictSUIDSGID` or `LockPersonality` to `icapserver.service` while
   `script_wrapper` is used. `/proc/<icapserver-mainpid>/status` must show
   `NoNewPrivs: 0`; `script_wrapper` remains `4750 root icapd`. Check
   `systemctl --failed` and `journalctl -u <unit>` for mount/namespace
   errors; `systemd-analyze verify` on the unit files.
3. **Squid reload under restricted caps:** in mode switches (download
   STANDARD↔OFF) expect `journalctl -u squid` to show `Reloaded squid.service`
   and `Reconfiguring...` while `MainPID`/`ExecMainStartTimestamp` stay
   unchanged (`NRestarts=0`). `squid_reconfigure` must not use `pidof`/procfs:
   it checks `systemctl is-active --quiet squid.service` and reloads via
   `systemctl reload squid.service` with `/run/squid.pid` + `service squid
   reload` fallback; if Squid is down it starts it. A successful reload leaves
   no `Squid was not running` or `squid_reconfigure` error in the app log.
4. **Version hiding:** `grep -E 'httpd_suppress_version_string|reply_header_access
   Server|via off' /etc/squid/squid.conf /opt/eblocker-icap/conf/squid.static`
   and `grep -E 'hide-identity|hide-version' /etc/unbound/unbound.conf.d/eblocker-dnssec.conf`.
   A blocked HTTP request (403) and normal proxy responses must have no
   `Server` or `Via` header and no `squid/7.8` string; `dig @127.0.0.1 -p
   5354 CH TXT version.bind` and `id.server` must return REFUSED/empty.
5. **sysctl:** `sysctl kernel.kptr_restrict kernel.yama.ptrace_scope
   kernel.kexec_load_disabled net.core.bpf_jit_harden
   net.ipv4.conf.all.rp_filter` on VM106 should report `1 1 1 2 0`;
   `/etc/sysctl.d/90-eblocker-hardening.conf` is shipped by
   `eblocker-baseconfig` and applied by `postinst` (boot via
   systemd-sysctl). `rp_filter` remains 0 for asymmetric transparent-proxy
   routing; do not set it in this file. `kexec_load_disabled=1` persists until
   reboot.
6. **OpenSSH 10.7p2 backport:** `dpkg-query -W openssh-client openssh-common`
   should show `1:10.7p2-1+deb12u0.eblocker1`; `ssh -V` reports
   `OpenSSH_10.7p2 Debian-1+deb12u0.eblocker1, OpenSSL 3.0.22 ...`. eBlocker
   installs only client/common, not `openssh-server`/`sshd`; `ss -lntp | grep
   :22` must be empty and no `ssh.service`/`sshd.service` exists. If a
   connection problem appears, check `ldd /usr/bin/ssh`, `ssh -G example.com`
   and `apt-cache policy openssh-client`; rollback to 10.6p2 was verified on
   VM106 (13/13 + final 13/13 PASS).
7. **Evidence and fixes:** the first 4.6.10 hardening dev build failed on
   VM106 H1 (`icapserver` start), H2 (Squid reload) and H3 (Server header);
   `11a81e2d` fixed all three and the Build2 retest passed 140/140. Final
   4.6.10 release verification on VM106 with the published packages passed
   **285/285 PASS, 0 FAIL** + 20/20 read-only final check (Hardening/
   OpenSSH/Version-Hiding 34/34, DNS over TCP/53 + Localzones 22/22, 0
   failed units, 10 core services `NRestarts=0`, no sshd/port 22; report
   `/var/lib/eblocker-vm/evidence/4.6.10/vm106-final/REPORT.md`). Reports:
   `/var/lib/eblocker-vm/evidence/security-hardening-4610/{REPORT-hardening.md,REPORT-openssh107.md,vm106-hardening-retest/REPORT.md,vm106-openssh107/REPORT.md}`.
   Known separate follow-ups: Debian Bookworm OpenSSL (announced
   2026-01-26)/sudo/glibc/polkit fixes, RPi kernel 6.12.25, long-term
   `script_wrapper` helper split, CI timing flake
   `tests/ci/test-squid-boot-race.sh` (PR #56 Attempt 1, rerun green, not
   weakened), H4 explicit forward proxy 3128 pre-existing intercept behavior,
   F2/F3 backup-import follow-ups.

#### Diagnose Developer Mode and license service (4.6.11, PR #58/#60; historical for 4.6.12/4.6.13/4.6.14)

1. **License service on the APT host:** `curl -fsS
   http://10.0.17.83:18091/license/healthz` -> `{"status":"ok"}`; external
   `curl -fsS https://apt-eblocker.clawsucht.eu/license/healthz`;
   `curl -sI https://apt-eblocker.clawsucht.eu/license/` must return `302`
   to `/license/admin`, and
   `https://apt-eblocker.clawsucht.eu/license/admin` loads the admin page
   without external assets after `admin` + password login (bcrypt-verified,
   5 failures/5 min per client IP, `HttpOnly; Secure; SameSite=Strict`
   session cookie). LAN IP `https://10.0.17.138/license/admin` is an internal
   test/diagnostic fallback only; where OPNsense does not resolve/hairpin the
   domain internally, add `10.0.17.138 apt-eblocker.clawsucht.eu` temporarily
   to `/etc/hosts`, test against the domain and restore `/etc/hosts`
   afterwards.
2. **Firewall and container:** `docker ps --filter name=eblocker-license-server`
   (read-only, cap-drop ALL, no-new-privileges, non-root UID 10001, port
   `10.0.17.83:18091`); `sudo iptables -S DOCKER-USER | grep 18091` shows
   `RETURN` for `10.0.17.138/32` then `DROP`;
   `systemctl is-enabled eblocker-license-firewall.service`/`is-active` and
   `sudo /usr/local/lib/eblocker-license/firewall.sh` re-apply if needed. Do
   not expose 18091 directly to LAN/internet; ShieldPM serves HTTPS
   (TLS-only `location /license/`, `nginx -t` with backup rollback via
   `workflows/proxmox/configure-shieldpm-license.sh`).
3. **Key and admin page:** login shows the current 8-character developer key
   with countdown, previous key and standard license `FAMLFT`
   (`WOL,BAS,PRO,FAM`); `GET /license/admin/api/current-key` behind the
   session returns `key`, `previousKey`, `validUntil`, `rotationSeconds`,
   `standardLicense`. Keys/tokens must never appear in logs. State is under
   `/var/lib/eblocker-license/` (`0700`, `config.json`/`keys/` `0600`); a
   missing signing key is never regenerated silently (`setup-server.sh
   --init` keeps existing state; back up state encrypted root-only, never
   commit private key/rotation secret/password hash).
4. **Device activation:** settings app -> License page -> Developer Mode card
   -> enter current key (uppercase, trimmed) -> Activate; device POSTs
   `{key, deviceId, deviceName, appVersion}` to
   `<developer.license.server.url>/api/v1/developer/activate` (default
   `https://apt-eblocker.clawsucht.eu/license`, HTTPS required, 5 s/10 s
   timeouts), verifies the Ed25519 signature and device UUID offline, stores
   `/opt/eblocker-icap/developer/activation.json` (`0600` in `0700` dir,
   survives reboots/updates). Error codes: `invalid_key`, `rate_limited`,
   `server_unreachable`, `server_error`, `invalid_response`; LAN-IP config
   override `developer.license.server.url = https://10.0.17.138/license` is
   last-resort isolated LAN diagnostic only.
5. **Developer page, console and default lockdown:** active Developer Mode
   unlocks tabs Access (root password stdin-only min 8; SSH toggle/status and
   authorized keys `/etc/ssh/eblocker-developer/authorized_keys` `0600`/`0700`),
   Logs & Debug (allowlisted sources system/squid/coredns/unbound/icapserver/
   tls-forwarder/quic-proxy/certvalidator/journal, 50-500 lines, 64 KB cap;
   debug drop-ins under `/etc/unbound/unbound.conf.d/` and
   `/etc/systemd/system/*.service.d/`; debug logs may contain URLs/hostnames;
   QUIC verbose omits headers/payloads/query strings), Services (allowlisted
   restarts), Certificates (CA details/download/regenerate/cache clear) and
   Tools (ping/traceroute/DNS/system status). Web console: one-time 30 s
   ticket from `POST .../console/ticket` bound to admin session, fixed 100x30
   `/bin/login` PTY over Jetty WebSocket, 15 min idle, PTY terminated on
   close/disconnect; works independently of SSH toggle. While inactive all
   `/api/adminconsole/developer/*` routes except `status`/`activate` return
   `403`. Default SSH posture remains installed but disabled/stopped, no
   listener on port 22, root password hash removed (`!` in `/etc/shadow` and
   `/etc/shadow-`), no host keys; SSH requires password or authorized key
   (`409` otherwise). Deactivate (confirmation) removes token, disables/stops
   SSH, removes the root password hash, removes authorized keys and debug
   drop-ins and terminates PTYs; factory reset does the same.
6. **Sandbox and known limits:** `icapserver.service` keeps
   `NoNewPrivileges=false`, `ProtectSystem=strict`, `ProtectHome=true`,
   `PrivateTmp=true` and only adds `/etc/ssh`, `/etc/unbound`,
   `/etc/systemd/system` to `ReadWritePaths`; `chpasswd`, `developer_shadow_lock`
   (root hash removal) and `/root/.ssh` cleanup run in transient
   `systemd-run` units outside the sandbox via `developer_root_lock`. Token
   check is an application-level gate plus OS lockdown, not protection against
   physical console/root/OS modification; `script_wrapper` runs `developer_*`
   helpers regardless of the Java gate; a valid token has no expiry and stays
   active until local deactivation/factory reset; no device
   registry/heartbeat/statistics/server-side deactivation exists. Evidence:
   `/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`
   and `docs/DEVELOPER_MODE.md`. Final release verification with the
   published 4.6.11 packages passed VM106 **72/72 PASS** (Developer Mode
   Activation/Features/Teardown 16/16, Default Posture & License Domain
   8/8, UI 4.6.11 11/11, Functional Regression 9/9, Final Cleanup 11/11;
   default posture inactive/19/19 403/default domain URL, `/license/` 302 →
   `/license/admin`, `healthz` 200, admin 200 system CA verify=0, token
   `0600`/`0700` Ed25519 reboot-persistent, full UI deactivation teardown,
   final boot `1f1c2e60-7f48-4ef8-991d-e4e30c7ff6c0`, 0 failed units, 10 core
   services `NRestarts=0`, 0 App/Journal ERROR; 4 transient Squid journal
   ERROR during regression mode toggling, non-blocking); APT sync 505 checks
   OK, 41/41 byte-identical, attempt 1 in 19 s; no new 4.6.11 images.
7. **Boot-time guard (4.6.12, released; historical for 4.6.13/4.6.14, `eblocker-developer-guard.service`):** runs as
   root on every boot before `ssh.service`/`ssh.socket`, independent of
   `icapserver` and network. It verifies
   `/opt/eblocker-icap/developer/activation.json` offline with
   `/opt/eblocker-icap/scripts/developer-signing-public.pem` and the device id
   from `/opt/eblocker-icap/registration/registration.properties`. If the
   token is valid for this device it changes nothing. If state is
   missing/unreadable/malformed/invalid, device id or public key is
   missing/invalid, the signature is bad, the key id is unknown, or
   `python3`/`openssl` is unavailable, it fails closed: root password field in
   `/etc/shadow` and `/etc/shadow-` set to `!` (hash removed via
   `developer_shadow_lock`), `/root/.ssh/authorized_keys*` and
   `/etc/ssh/eblocker-developer/authorized_keys*` removed,
   `/etc/ssh/sshd_config.d/10-eblocker-developer.conf` removed, and
   `ssh.service`/`ssh.socket` stopped/disabled (`disable --now`) with
   `/etc/systemd/system/*.wants/` enable links removed. Exit `0` means valid
   no-op or successful lockdown; non-zero means enforcement failed.
   Diagnosis (root, read-only checks; never print hashes or tokens):
   ```bash
   systemctl is-enabled eblocker-developer-guard.service
   systemctl status eblocker-developer-guard.service --no-pager
   journalctl -b -u eblocker-developer-guard.service --no-pager
   systemctl is-enabled ssh.service ssh.socket || true
   systemctl is-active ssh.service ssh.socket || true
   ss -ltn | grep -E '[:.]22[[:space:]]' || echo "no ssh listener"
   passwd -S root
   awk -F: '$1=="root"{print ($2=="!" ? "root-field=!" : "root-field=hash-or-other")}' /etc/shadow /etc/shadow-
   test ! -e /etc/ssh/sshd_config.d/10-eblocker-developer.conf && echo "no developer ssh drop-in"
   test ! -e /etc/ssh/eblocker-developer/authorized_keys && echo "no developer authorized keys"
   test ! -e /root/.ssh/authorized_keys && echo "no root authorized keys"
   grep -q '^deviceId=' /opt/eblocker-icap/registration/registration.properties && echo "deviceId present"
   sudo systemctl start eblocker-developer-guard.service   # re-run: no-op if valid, lockdown otherwise
   ```
   Do not print `activation.json`, the token, `/etc/shadow` hashes or the
   private signing key into tickets/logs/evidence. Expected result on an
   inactive device after boot: guard unit exit `0` with
   `lockdown enforced`/reason code in the journal, SSH inactive/disabled, no
   port-22 listener, root field `!` in both shadow files, no developer drop-in
   or authorized keys. On an active device: journal shows
   `leaving root/SSH unchanged` and configured root password/SSH stay intact.
   The guard was released in eBlockerOS **4.6.12** (tag `v4.6.12` object
   `5f4749ae…` → merge `e475fbdb`, Release ID `505019748`, 42 assets,
   249,346,108 B, notes 28,731 B, `Release packages` run `52918479932`
   success Attempt 1; first attempt `52912607028` failed on upstream HaGeZi
   HTTP 404, fixed by PR #66 mirror; lists cleanup PR #68 pruned old
   `lists-*` releases). Prep live VM106 verification of the guard with dev
   build `4.6.11~dev20261231` (PR #62, merge `750bec2c`, commit `3548c364`)
   passed **33/33 PASS, 0 FAIL** (install/reboot 11/11, inactive/tamper
   6/6, fail-closed 4/4, active/deactivation 7/7, exact rollback to 4.6.11
   5/5). Final VM106 live verification with the released 4.6.12 packages
   passed **63/63 PASS, 0 FAIL** (Before-Baseline & APT Upgrade/Reboot
   13/13: 5 upgrades, 0 new/removed; Default Posture & License Domain 8/8:
   both shadow root fields exactly `!`, root L, SSH disabled/stopped/port 22
   closed, developer inactive, default domain URL, 19/19 protected
   endpoints 403, UI License card inactive/no Developer nav 3/3; Tamper Test
   Inactive 3/3; Fail-Closed Token Cases 4/4; Active Positive Test &
   Deactivation Hash Removal 7/7; UI 4.6.12/Message Center/Core Smoke 11/11;
   Functional Regression 9/9; Final Cleanup & Verification 8/8: final boot
   `60f5994d-3be9-4197-9e06-677876d2e38d`, dpkg-list SHA `b124b18d…624f`,
   counts 16/18/8/19/14/7, Corefile `4ed8ecaa…44f8` and `/etc/hosts`
   `5c2f3d2b…0616` byte-identical, modes OFF/false/OFF, 0 failed units, 10
   core services `NRestarts=0`, 0 App/Journal ERROR; defects none). APT sync
   `v4.6.12` 505 checks OK, 41/41 byte-identical, attempt 1 in 19 s; no new
   4.6.12 VM/RPi images (latest VM 4.6.4, latest RPi 4.6.8; Pi off/not on
   site). Evidence:
   `/var/lib/eblocker-vm/evidence/developer-startup-guard/vm106/REPORT.md`,
   `/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-hotfix/hagezi,release-apt,vm106-final,docs-final}/REPORT.md`
   and `/var/lib/eblocker-vm/evidence/lists-release-cleanup/REPORT.md`.

### 4.7.0 release preparation diagnostics (unpublished; published snapshot remains 4.6.14)

The 4.7.0 preparation (`release/4.7.0`, base main `ee5e71ae`, version bump
`4.6.14` → `4.7.0`, 2027-01-02) is a feature and hardening release: Tor
strict mode (fail-closed IPv4/IPv6/QUIC/outage, CoreDNS `0.9-14`
`strictrefuse`), Personal Firewall decision transparency, Doctor/device
analysis, statistics hub and windowed DNS cache (`dns_cache_bins`), WireGuard
phases 1–4, updater overhaul, diagnostics privacy profiles, history
archive/USB-verified factory reset, HTTPS exceptions/v7 backup, root-only
updater/DHCP logs (`/var/log/eblocker-updater`, `/var/log/eblocker-dhcp`,
0700 root) and root-safe diagnostics read/publish (`log-read-safe`,
`publish-tree`). Diagnostic notes in this runbook cover the new paths,
strict-mode state, probe helper, updater drain/reboot gate, WireGuard state
and backup contents. **No new 4.7.0 VM/RPi images** (latest VM 4.6.4, latest
RPi 4.6.8; Pi off/not on site); no tag, GitHub Release or APT sync in
preparation; configuration reference 457 keys. Prep checks: Maven 4682
icapserver tests (0 failures/errors, 7 skipped) + 86 certificate-validator +
baseconfig 0; UI Vitest 105 files / 1382 tests, typecheck + SPA builds; Go
license-server and CoreDNS Go tests (6 packages); CI shell/helper suites
incl. `test-dhcp-log-hardening` 33 PASS; VM106 follow-up live QA PASS with
exact released 4.6.14 baseline restored. Evidence:
`/var/lib/eblocker-vm/evidence/4.7.0/prep/`,
`/var/lib/eblocker-vm/evidence/qa-followups-final-vm106/REPORT.md`.

### 4.6.14 final hotfix diagnostics (published snapshot; 2026-12-31)

The 4.6.14 hotfix (PR #78, commit `0878e9ee`, merge `3da3eaf6`; prep PR #79
`e655ffe0`/merge `f033ec54`; annotated tag `v4.6.14` → `f033ec54`) fixes the
4.6.13 device-export regression (DEFECT-1) and retains all 4.6.13 contents
(CalimerO76 backlog, README, CoreDNS `0.9-13` with `cachestats`, all 4.6.12
and older contents). Released as `v4.6.14` (Release ID `505269868`, 42 assets,
249,449,142 B, `SHA256SUMS` `cd181d67…ea1b`, `Release packages` run
`52953828081` success Attempt 1 12m06s, APT sync `v4.6.14` 505 checks OK
attempt 1 in 19 s). VM106 final live verification **65/65 PASS, 0 FAIL**:
Before/APT/Reboot 14/14 (5 upgrades; CoreDNS stays `0.9-13`; Corefile
unchanged `a4bf2a48…eb0c`; dpkg-list SHA `e9ed2a7f…5542`),
Guard/Posture/License 8/8, DEFECT-1 Export Fix Proof & 4.6.13 Feature Sanity
15/15 (API CSV 4,537 B / TSV 4,533 B 17×19 / XLSX 4,669 B valid OOXML
`Devices` sheet; default 200 CSV; `type=pdf`/`format=csv` 400; no auth 401;
POST 405; search/columns/page leave full 16-device export; real UI CSV/TSV/
XLSX downloads without errors and full export with active search "OpenClaw";
DNS cache info + central rules sanity PASS), UI 4.6.14 11/11 (Splash EN+DE 3
highlights incl. DEFECT-1 hotfix, link `v4.6.14`), Functional Regression 9/9,
Final 8/8 (final boot `b51eee1f-3275-4db4-bfb5-7b26053d8b4f`, counts
16/18/8/19/14/7, `/etc/hosts` `5c2f3d2b…0616`, Corefile `a4bf2a48…eb0c`,
both shadow root fields `!`, `apt list --upgradable` empty, 0 failed units,
10 core services `NRestarts=0`, 0 App/Journal ERROR, temp/PVE/host routes
clean; harness notes transparent: dynamic "Last online" cell, unique-ID
count, first runs preserved).

* **Device list export:** `GET /api/adminconsole/devices/export?type=csv|tsv|xlsx`
  (no `type` / blank defaults to CSV; unknown values return HTTP 400) returns
  the raw file with `Content-Type`, `Content-Disposition`,
  `Pragma`/`Expires` over the real HTTP server (`.noSerialization()`). Do not
  use `format=` — the HTTP server reserves the `format` parameter/header for
  media-type negotiation and rejects non-`json` values with HTTP 400.
  Authentication is the admin console session (401 without token/wrong
  context; POST 405). CSV 200 `text/csv; charset=UTF-8` (873 B in the
  integration fixture), TSV 200, XLSX 200 valid OOXML; the Settings device list
  buttons call `?type=`; real HTTP coverage is
  `DeviceExportHttpIntegrationTest`.
* **4.6.13 context:** released as `v4.6.13` (Release ID `505189937`, tag
  `v4.6.13` object `d7849c74…` → merge `1b4644b5`, workflow `52942846949`
  success 12m15s, 42 assets, SHA256SUMS `52c01c57…5678`, APT sync 505 checks
  OK attempt 1 in 20 s); VM106 live verification of 4.6.13 passed **61/65
  PASS** with this DEFECT-1 (device export HTTP 400/500), fixed in 4.6.14.
  No new 4.6.14 VM/RPi images (latest VM 4.6.4, latest RPi 4.6.8; Pi off).
  Prep checks: Maven 3251 icapserver tests (0 failures/errors, 7 skipped) +
  86 certificate-validator + baseconfig 0; Vitest 760/760 in 60 files; Go
  license-server 129 PASS lines; CoreDNS Go tests 6 packages; CI
  release-assets 7/7, developer-scripts 35/35, security-hardening 9/9,
  CoreDNS 4/4, Squid boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8; shellcheck
  0, config-reference 426 keys, markdown 74 files/313 links/0 missing.
  Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md`.

### 4.6.13 final diagnostics (released as v4.6.13; historical for 4.6.14)

The 4.6.13 release bundles the CalimerO76 backlog (PR #65 firewall/DNS/
device switch, PR #67 backend data quality, PR #69 backup/restore/reset
security, PR #70 UI features, PR #72 central domain rules, PR #74 UI/table/
accessibility fixes) and retains all 4.6.12 contents. New diagnostic entry
points:

* **Factory reset rejected (HTTP 400):** the reset requires a current,
  complete export selected on the reset page and its password. `POST
  /api/adminconsole/factoryreset/verify` checks the archive (v7 keys,
  certificate/private-key decryption, 13 modules, digest matching the last
  complete export, unchanged configuration fingerprint) and returns a
  short-lived one-time token; `POST /api/adminconsole/factoryreset` consumes
  it after re-checking the fingerprint, and `POST
  /api/adminconsole/factoryreset/cancel` revokes an unused token when the UI
  cancels or changes the file. Only `LICENSE_LOCAL_ONLY_NOT_BACKED_UP` is
  allowed as export notice; blocker `lastUpdate`/`updateStatus` changes are
  not configuration changes. Create a fresh backup first if the configuration
  changed, and remove/abort a stale upload to clear the proof.
* **Network backup restore:** normal imports restore general network
  configuration including IPv6 `routerAdvertisementsEnabled` and
  `privacyExtensionsEnabled` (legacy archives preserve the target value);
  automatic backups without gateway preserve the target gateway; the resolver
  is validated (IPv4/IPv6/empty) before `/etc/network/interfaces` is replaced
  and updated in place under `ProtectSystem=strict`; registration/local-license
  exports show `OK_UNREGISTERED`, `localLicense` and `registrationBackedUp`
  flags/warnings; after `sessionInvalidated=true` the UI re-logs in and returns
  to the completion step, `GET /api/adminconsole/restore/status` reports
  `importCompleted`/warnings. Absent CA/renewal CA downloads return 404; the
  public CA is served during pending device rediscovery without enabling SSL
  for unknown clients.
* **Central domain rules:** use the Central rules tab in Settings -> Devices
  -> device (preview shows normalized domain, affected devices, conflicts and
  protection requirements; central rules override local allow/block and
  pattern whitelists while malware/parental-control stay active; undo restores
  replaced rules). Central rules are not yet part of the backup.
* **DNS cache and resolver statistics:** CoreDNS `0.9-13` (bumped from
  `0.9-12`, `cachestats` plugin) provides the cache hit/miss/restart
  counters; `GET /api/adminconsole/dns/cache/info` reports cache
  window/flush/restart markers, resolver statistics and local zone statistics
  separately; DNS cache flush returns requested/confirmed state and surfaces
  errors.
* **Device list export/recording:** `GET
  /api/adminconsole/devices/export?type=csv|tsv|xlsx` exports all devices;
  Settings -> Devices -> device -> Personal firewall shows recording data
  (no auto-start; 403 shown separately). Table sorting uses
  `settings/utils/tableSort.ts` (numeric IPv6 sort, full-cell headers).
* **Verification:** Maven 3247 icapserver tests (7 skipped) + 86
  certificate-validator + baseconfig 0; Vitest 760/760 in 60 files; Go
  license-server 129 PASS lines; CoreDNS Go tests 6 packages; CI
  release-assets 7/7, developer-scripts 35/35, security-hardening 9/9,
  CoreDNS 4/4, Squid boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8; no new
  4.6.13 VM/RPi images (latest VM 4.6.4, latest RPi 4.6.8; Pi off).
  Final VM106 live verification **61/65 PASS, 4 FAIL = DEFECT-1 device
  export** (Before/APT/Reboot 14/14 with 6 upgrades incl. CoreDNS
  `0.9-12 → 0.9-13`, new Corefile `a4bf2a48…eb0c`, dpkg-list SHA
  `59a0b727…b5f9`; Guard/Posture/License 8/8; New 4.6.13 Features 11/15:
  DNS cache info PASS, central rules PASS, device export 4 FAIL; UI 11/11;
  Functional Regression 9/9; Final 8/8, final boot `a1ec2b86…`, both shadow
  root fields `!`, 0 failed units, 10 core services `NRestarts=0`, 0
  App/Journal ERROR). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913,release-apt,vm106-final,docs-final}/REPORT.md`.

### UI features (device list, personal firewall, DNS cache, events, network, help)


* **Device list columns and export:** IPv4 and IPv6 are separate toggleable columns; the
  selection is stored in browser local storage (`eblocker.settings.devices.columns.v1`),
  at least one IP identifier stays visible, and “Restore defaults” resets the selection.
  Export buttons download all devices (independent of search, columns or page) from
  `GET /api/adminconsole/devices/export?type=csv|tsv|xlsx`; the XLSX is a minimal OOXML
  workbook with inline strings and properly escaped XML/CSV/TSV fields.
* **Device details → Personal firewall:** shows the device recording with time range,
  refresh, domain, status, DNS query count and separate pattern-blocked/pattern-allowed
  counters. Recording is never switched on by opening the page; switched off, empty,
  missing rights (HTTP 403) and load errors are shown separately. Refresh keeps the
  search and status filter for the same device. The admin API is
  `GET /api/adminconsole/device-recorder/{deviceId}`. `DELETE` on that route (and
  on the dashboard route `DELETE /api/dashboard/domain/recorder/{deviceId}`) only
  clears the device's dashboard view and keeps recorded history/counters (#109);
  deleting recorded history is not wired to HTTP and is reserved for an
  admin-authorized follow-up. Domain data still comes from
  `DomainRequestRecorder` bins. Device deletion and device reset purge that
  device's legacy `recorded_domains:device:<mac>:*` Redis hour bins (plus its
  archived firewall bins and in-memory current bin) through the
  `DeviceService` delete/reset listener wired by
  `@SubSystemService(EVENT_LISTENER, initPriority=6)` `@SubSystemInit init()`;
  other devices and non-device keys stay untouched, purges are idempotent and
  fail-open, and a deleted/re-added device with the same MAC starts with a
  clean legacy aggregate (device reset purges too, matching `pf:decisions`).
  A per-device purge generation rejects in-flight/queued pre-purge writes
  (queue entries capture the generation at enqueue; post-purge requests still
  record). Purge failures log an explicit "stale legacy keys may remain until
  TTL" warning and do not block delete/reset (accepted fail-open residual).
* **“Partially blocked”:** means the domain is not blocked as a whole. Example: 10 DNS
  queries and 8 pattern decisions (3 blocked, 5 allowed). DNS queries and pattern
  decisions are never added together; the last DNS status is shown separately and
  per-domain causes only when the recording payload contains them. Long domains are
  buttons (`aria-expanded`) that wrap fully on touch devices.
* **DNS cache information:** CoreDNS `cachestats` counts cache hits/misses in the Redis
  hash `dns_cache_stats`; confirmed flushes are recorded after a successful CoreDNS
  reload (`last_flush`, `window_start` reset) and process restarts increment `restarts`.
  `GET /api/adminconsole/dns/cache/info` exposes the window, confirmed flush, restart
  markers, local-zone stats and upstream resolver stats separately. The DNS status page
  shows “No data”/“Keine Daten” when there are no lookups and links to resolver statistics
  and local zones.
* **System → Events:** defaults to 15 rows (10/15/25/50/100 selectable), filters date,
  time and message live across all loaded rows with a hit/range counter, paginates
  locally, hides removal checkboxes and disables removal while a search is active.
* **Network:** IPv6 is shown under the first network section; the old
  `#!/network/networksettingsip6` bookmark still opens the combined page and focuses the
  IPv6 section. Opening the page performs one IPv6 read request.
* **Help:** the offline help center includes 25 German/English quick answers in 11 topics;
  search matches answer bodies (for example “percentage”/“Prozentangabe”) and expands
  the matching answer.

### Keystore secrets

* Startup fails with an actionable error if
  `/opt/eblocker-icap/keys/keystore-secrets.properties` is missing, malformed,
  has insecure permissions (must be 0640 `icapd:proxy` or 0600), or lacks a
  required key. Run `/opt/eblocker-icap/scripts/migrate-keystore-secrets` as
  root; it rekeys legacy-encrypted JKS files idempotently, writes the secrets
  file before replacing JKS files (self-healing on rerun), leaves secrets out
  of argv/logs and exits non-zero if a keystore group cannot be migrated.
* Never copy the secrets file between appliances: it is per-install and
  replacing it breaks access to the existing JKS files. For local development
  generate it with `tools/setup-dev-keystore-secrets.sh` from the source tree.

### Squid and ICAP filtering

* Boot ordering: `squid.service` has `Requires=` and `After=certvalidator.service`,
  runs `/usr/lib/eblocker-squid/wait-for-certvalidator` in `ExecStartPre` (waits
  up to **240 s** for `127.0.0.1:7443`), sets `TimeoutStartSec=300s` and uses
  `Restart=on-failure`/`RestartSec=5s`. This prevents the
  `ssl_crt_validator helpers are crashing too rapidly` boot race, because
  `certvalidator.service` is `Type=simple` and starts listening several seconds
  after systemd reports it active; slow Java cold starts (70–120 s and the
  observed 113 s cold-boot test) now start Squid on the first attempt with
  `NRestarts=0` instead of timing out at the old 60 s helper default/90 s
  systemd default. Package version `eblocker-squid`/`eblocker-squid-common`
  `7.8-1+eblocker4` retains the 4.6.4 fresh-install start guard.
* `systemctl status squid`; inspect `/var/log/squid/cache.log`.
* Generated config: `/opt/eblocker-icap/network/squid-eblocker.conf` copied
  to `/etc/squid/squid.conf` with ACL files from
  `/opt/eblocker-icap/network/` copied to `/etc/squid/` by
  `squid_reconfigure`. If Squid rejects config, run `squid -k parse`
  (after copying/generating as needed) and check file existence.
* ICAP: `/opt/eblocker-icap/conf/icapserver-log4j2.xml` logs; verify port
  1344 (`nc -z 127.0.0.1 1344`, listener only on `127.0.0.1`, see 4.6.10
  diagnostics above); Squid config expects
  `icap://127.0.0.1:1344/request` and `/response`. If ICAP is down, Squid
  may fail closed/open per its error handling; restart `icapserver` and
  look at startup status in `/var/log/eblocker/eblocker-system.log`.
* QUIC/WebSocket/WebTransport handshakes: `eblocker-icapserver` returns
  `204 No Content` for unchanged empty CONNECT/HTTP-200 upgrade responses, and
  `eblocker-quic-proxy` accepts an exactly equivalent ICAP `200` as unchanged
  (status, body and all end-to-end headers must match; any deviation remains a
  fail-closed policy replacement). Normal client/peer tunnel closes and
  deadlines are not errors and are not logged as `failed`; check
  `journalctl -u eblocker-quic-proxy` for genuine tunnel failures.
* Download protection RESPMOD gate (4.6.7; ACL unquoted since 4.6.8): with Download Protection
  `STANDARD`/`STRICT`, `/etc/squid/squid.conf` must contain
  `adaptation_access eblocker_respmod allow download_response` and
  `/etc/squid/mimetypes` must include `text/html`, `text/xhtml`, `text/plain`
  and the download/document types. `/opt/eblocker-icap/conf/squid.static`
  supplies the static `missing_content_type` (`rep_mime_type ^$`, unquoted),
  `content_disposition_attachment`, `download_extension` and combined
  `download_response` ACLs. Mode changes rewrite `/etc/squid/mimetypes` and
  `squid.conf` and reload Squid; `OFF` removes the dynamic `download_response`
  rule and leaves the HTML-only gate. If downloads without `Content-Type`,
  `text/plain`, attachments or dangerous/archive/document URL suffixes are
  not inspected, verify the separately installed `squid.static` (not only the
  copy inside the JAR), run `squid -k parse`, and restart `icapserver`/reload
  Squid. **Important (fixed in 4.6.8, PR #50):** Squid 7.8 treats a quoted
  regex ACL argument such as `rep_mime_type "^$"` as a file path; that logged
  `ERROR: Can not open file ^$ for reading` / `WARNING: empty ACL: acl
  missing_content_type ...` and let no-Content-Type responses bypass the
  gate on the Squid RESPMOD fallback. The ACL must be unquoted
  (`acl missing_content_type rep_mime_type ^$`); if `squid -k parse` or
  `/var/log/squid/cache.log` shows the file-open/empty-ACL error, the
  installed `squid.static` is from 4.6.7 or older — update the package (or
  replace the file), run `squid -k parse` (expect RC 0 and no empty-ACL
  warning) and reload Squid. VM106 live verification (4.6.8): 32/32 checks
  after the fix, with `/no-ct/eicar` and `/no-ct/eicar.bin` blocked and
  harmless downloads/video unchanged; evidence
  `/var/lib/eblocker-vm/evidence/4.6.8/squid-missing-ct/REPORT.md`.
  QUIC/HTTP3 applies the same candidate set via RESPMOD bounded by
  `-max-icap-body`, streams large media, and fails closed with `502` on ICAP
  errors; tunnels/CONNECT are unchanged. Check `journalctl -u
  eblocker-quic-proxy` and test with a harmless download plus the EICAR test
  file.
* Domain ACL helper: `/opt/eblocker-icap/bin/squid-helper-connection`
  (Perl) connects to `127.0.0.1:7777`; if port 7777 is down, Squid domain
  blocking fails (BH responses) — check `DomainBlockingNetworkService`
  startup and logs.
* SSL errors: `/var/log/squid/cache.log` is read by `SquidWarningService`
  to detect failed TLS connections and suggest trusted apps; synthetic test
  line recipe is in the README.
* HTTPS suggested exceptions (#101 backend): exact-host/IP exceptions and
  temporary per-device/all-device test exceptions live in DataSource
  (`SslExactExceptionsEntity`, `SslTempExceptionsEntity`,
  `SslSuggestionDismissalsEntity`, `SslExceptionAuditEntity`; last 50 audit
  entries, 24 h undo window) and are served under
  `/api/adminconsole/ssl/exceptions*` (adminconsole JWT). `SslExceptionService`
  sweeps expiry at startup and every 10 s, revokes active temp exceptions on
  recording-off (`RECORDING_DISABLED` audit), and writes source ACL artifacts
  under `/opt/eblocker-icap/network/` (`sslexactexceptions` anchored regex,
  `sslexactips` exact IP, `ssl-temp-exceptions/ssl-temp-exceptions.conf` plus
  `ssl-tmp-host-<n>`/`ssl-tmp-dev-<n>`). `squid_reconfigure` copies them to
  `/etc/squid/` and prunes stale temp files; the template splices exact/temp
  hosts after the legacy whitelist pairs before `ssl_bump bump` with the
  parental-control/domain-blacklist pairs and includes
  `/etc/squid/ssl-temp-exceptions.conf`. `factory_reset` removes the artifacts.
  Verify with `squid -k parse` and `GET /api/adminconsole/ssl/exceptions`
  after creating/revoking a temp/exact entry; temp entries expire server-side
  without a UI call and are never written once expired/revoked. Any expiry
  observation path (revoke 410, suggestion lookup, overview, scheduler)
  rewrites the artifacts and triggers a Squid reload; artifact write failures
  return `500 SSL_EXCEPTION_ARTIFACT_FAILED` and roll back/restore the previous
  ACL files for retry by the next 10 s sweep (reload itself is asynchronous).
* HTTPS suggested exceptions UI (#101 P4–P7): the HTTPS tabs add
  "HTTPS exceptions" (`#!/https/exceptions`) next to Communication
  Failures. Test-once/stop/undo, permanent exact allow, dismissal,
  undismiss, audit undo and "Open rule" call the backend endpoints above;
  new exception/dismiss/undo mutations reconcile `GET /ssl/errors` +
  `GET /ssl/exceptions` after each action and stale in-flight responses are
  ignored by request generation (clearing recordings and recording toggles
  also invalidate the suggestion epoch before resetting local rows).
  Legacy bulk/per-row app/website dialogs require the subdomain-coverage
  confirmation and refresh suggestions/overview after success; legacy app
  trust updates the row from the successful enable request (no
  `/ssl/errors` reload), its inverse-toggle undo is limited to the ~8 s
  toast and revalidates app state, showing the app-undo conflict message
  instead of disabling a changed app. Derived undo for dismiss/undismiss/
  revoke/delete is only offered when the post-action overview refresh
  succeeded and contains the newly added audit entry. "Delete all
  recordings" clears suggestions locally (and reloads the overview), keeping
  exceptions, dismissals and audit; turning recording off revokes active
  temporary tests (`RECORDING_DISABLED` audit, shown as "Not undoable
  (recording disabled)") and refreshes the overview.
  A failed undo returns `409 UNDO_CONFLICT` (target changed or 24 h
  window expired) and the UI refreshes and shows a localized message;
  `500 SSL_EXCEPTION_ARTIFACT_FAILED` rolls back on the server and stays
  retryable in the dialog/alert. Preview hints for an active test use
  `overview.tempExceptions.createdAt` because the `activeTest` DTO has no
  `createdAt`; if the overview fails the countdown still works from
  `expiresAt` but the new-failure/keep hint is hidden.
  "DNS-Freigabe…" only opens device details → Rules tab prefilled with
  `domain`, `action=ALLOW`, `includeSubdomains=false` and the suggestion
  device (URL query contract:
  `#!/devices/details?deviceId=…&tab=rules&domain=…&action=ALLOW&includeSubdomains=false`)
  and never creates a central rule without preview/confirm.
* Cache/CA mismatch after CA regeneration: `clear_certificate_cache`
  recreates `/var/lib/ssl_db` with `security_file_certgen` and chowns it to
  `proxy`.

### Certificate validator

* `systemctl status certvalidator`; log
  `/var/log/certvalidator/certificate-validator.log`.
* Port 7443 (`nc -z 127.0.0.1 7443`); Squid connects via
  `sslcrtvalidator_program ... nc -q0 127.0.0.1 7443`.
* Startup ordering: `certvalidator.service` has `After=eblocker-coredns.service`
  and `Wants=eblocker-coredns.service` so it resolves CRL/OCSP hosts only after
  the local CoreDNS resolver is started.
* CRL/OCSP address fallback: `DefaultHttpUrlConnectionBuilder` resolves and
  validates all addresses once, prefers IPv4, then falls back across the
  remaining validated addresses (IPv6/IPv4) with the URL rewritten to the IP
  literal while preserving the original `Host` header and HTTPS SNI/endpoint
  identification; certificate/hostname errors (`SSLException`) fail fast. So
  a transient `Network is unreachable` on one address family no longer fails
  the fetch if another validated address works.
* Properties:
  `/opt/eblocker-network/certificate-validator/bin/certificate-validator.properties`.
  It loads system CAs from `/etc/ssl/certs/ca-certificates.crt`, pinned
  truststore `/opt/eblocker-icap/keys/ssl/icapserver.jks`, intermediates
  `/opt/eblocker-lists/lists/intermediate.pem` (refresh 60 s), and
  CRL/OCSP caches in `/var/cache/certvalidator` (writable by
  `certvalidatord`; cleared by factory reset).
* If every HTTPS site fails TLS validation, test temporarily with SSL
  disabled (or splice/trusted domain) to isolate; check system time (OCSP/
  CRL validity), DNS/internet for OCSP/CRL fetches, and validator logs.
  OCSP/CRL fetches are restricted to HTTP(S) URLs resolving exclusively to
  public addresses, follow-redirects are disabled, and response sizes are
  capped (CRL 16 MiB, OCSP 1 MiB). Private-network OCSP/CRL endpoints are
  rejected by design; the JVM system property
  `-Dcertificate.validator.ocsp.allowPrivate=true` exists as a test/override
  escape hatch (default false; do not enable casually).
* **Permissions model:** the package creates `/opt/eblocker-icap/keys`
  with mode 0750 `icapd:proxy`, `keys/ssl` with mode 2750 setgid
  `icapd:proxy`, and `keys/mobile*` with 0700 `icapd:icapd`; direct secret
  files in `keys/` are normalized to 0600 `icapd:icapd`. `icapserver` runs
  with `UMask=0027`, so regenerated files in `keys/ssl` are 0640 with group
  `proxy`. `certvalidator` (user `certvalidatord`) is added to `proxy` by
  its postinst and reads `/opt/eblocker-icap/keys/ssl/icapserver.jks`;
  Squid (`proxy`) reads `keys/ssl/eblocker.key`/`eblocker.cert`. Verify with
  `namei -l` and `sudo -u certvalidatord test -r ...` after upgrade.

### Other useful checks

* **Client IPs behind a reverse proxy:** the backend ignores
  `X-Forwarded-For` unless the direct peer is listed in
  `http.trusted.proxies` (default `127.0.0.0/8, ::1`, comma-separated
  IPs/CIDRs). If login throttling, dashboard authorization, or audit logs
  show the proxy's IP instead of the client's, add the proxy address to
  `http.trusted.proxies` in the local configuration overlay and restart
  `icapserver`; never trust arbitrary proxies.
* **Password reset requires a reboot:** `initiateReset` captures the kernel
  boot ID (`/proc/sys/kernel/random/boot_id`) and `executeReset` returns
  `error.password.reset.reboot.required` until the device has booted again.
  If the UI shows this error, power-cycle the eBlocker (as the wizard
  instructs) and confirm in the same 15-minute token window. `cancelReset`
  still works without a reboot. On systems without a readable boot-ID file
  the fallback is a process-start UUID, so a service restart would count as
  a new boot — verify `/proc/sys/kernel/random/boot_id` exists on the
  appliance.
* **Password/PIN verification latency:** password and PIN hashes use
  PBKDF2-HMAC-SHA256 with 600,000 iterations; legacy hashes upgrade on the
  first successful verification. A brief CPU spike during login/PIN entry is
  expected; measure on slow hardware before release.
* **`/recorder/results/csv`** now requires an admin-console token (route
  moved from public to `adminconsole.*`); public/old clients will get 401.
* `/api/adminconsole/systemstatus` (public bootstrap endpoint) reports
  subsystem states (`HTTP_SERVER`, `DATABASE_CLIENT`, `ICAP_SERVER`,
  `HTTPS_SERVER`, `SERVICES`, etc.); the UI boot screen shows these too.
* `eblocker-system.log` `STATUS` logger reports startup sequence; search
  for `start-up complete` or `Starting eBlocker Core failed`.
* Appliance clock: `timedatectl`; timezone is set via `set_timezone` script.
* Disk full: `df -h`, check `/var/log`, `/var/lib/redis`, `/opt/eblocker-icap/tmp`.
* **License service (APT host `10.0.17.83`, not the appliance):** external
  access is canonical via ShieldPM on the APT domain, like APT updates:
  admin page `https://apt-eblocker.clawsucht.eu/license/` (redirects `302` to
  `/license/admin`), health `https://apt-eblocker.clawsucht.eu/license/healthz`.
  The LAN-IP URLs (`https://10.0.17.138/license/...`) are internal
  test/diagnostic fallbacks only; where OPNsense does not resolve or hairpin
  the domain internally, tests temporarily add
  `10.0.17.138 apt-eblocker.clawsucht.eu` to `/etc/hosts` and restore it
  afterwards.
* **License service firewall (APT host `10.0.17.83`, not the appliance):**
  `tools/license-server/setup-server.sh` enforces the `DOCKER-USER` rule for
  TCP `18091` (allow ShieldPM `10.0.17.138`, drop other sources) fail-closed
  before starting `eblocker-license-server`, and persists it across reboots
  through `eblocker-license-firewall.service` (runs
  `/usr/local/lib/eblocker-license/firewall.sh` after `docker.service`).
  Verify with `systemctl is-enabled eblocker-license-firewall.service`,
  `systemctl is-active eblocker-license-firewall.service`,
  `sudo iptables -S DOCKER-USER | grep 18091`, and
  `docker inspect --format '{{.State.Health.Status}}' eblocker-license-server`.
  Manual re-apply: `sudo systemctl restart eblocker-license-firewall.service`
  (or run `/usr/local/lib/eblocker-license/firewall.sh` as root); re-run
  `sudo bash tools/license-server/setup-server.sh` (without `--init`) to
  reinstall units/container and verify end to end.

## 9. Security-sensitive files and permissions

| Path | Sensitivity | Expected owner/mode |
| --- | --- | --- |
| `/opt/eblocker-icap/keys/` | CA keys, server keys, mobile client keys, system key | Top-level **0750** `icapd:proxy`; `ssl/` **2750** setgid `icapd:proxy` (Squid/certvalidator access); `mobile/` and `mobile/clients/` **0700** `icapd:icapd`; direct secret files **0600** via postinst. |
| `/opt/eblocker-icap/keys/systemkey.properties` | Master key protecting stored credentials | `icapd` only (0600); never include in backups/logs. |
| `/opt/eblocker-icap/keys/jwt-signing.key` | Persistent HMAC key for authentication JWTs (sessions survive restarts) | `icapd:icapd`, 0600; keep persistent across upgrades/reboots, never share/include in logs. |
| `/opt/eblocker-icap/keys/keystore-secrets.properties` | Per-install passwords for JKS keystores/truststore (generated/rekeyed idempotently by postinst `migrate-keystore-secrets`; no static fallback in packaged config) | `icapd:proxy`, 0640 (certvalidator needs read); never log/share; keep across upgrades; if missing/invalid/incomplete, `icapserver`/`certvalidator` refuse to start with an actionable error—rerun `/opt/eblocker-icap/scripts/migrate-keystore-secrets` as root. |
| `/opt/eblocker-icap/keys/ssl/registration-truststore.jks` | Rekeyed copy of the registration truststore using per-install secret | `icapd:proxy` group-readable (generated during postinst when jar extraction works). |
| `/opt/eblocker-icap/keys/license.key`, `license.cert` | Optional cloud opt-in license client key/cert for `apt.eblocker.org` and license state checks; not required/created in default local mode | `icapd`, temporarily chowned `_apt` by update scripts only if present; 0600. |
| `/opt/eblocker-icap/registration/registration.properties` | Device identity, registration state, encrypted device/license credentials (in local mode provisioned locally with `OK_UNREGISTERED`) | `icapd:icapd`, 0600; exported in config backups as `registration.json` (only the registration keystore password is encrypted, other fields are plaintext JSON — treat as sensitive). |
| `/opt/eblocker-icap/conf/configuration.properties` | Local overrides; may contain credential settings | root/`icapd`, 0644 or stricter (readable by service only). |
| `/etc/eblocker-device.properties` | Device identity/serial/memory info | root, 0644 (shown in diagnostics). |
| `/etc/openvpn/` keys (`ca.crt`, `eblocker.key`, `ta.key`, `dhcr*.pem`) | VPN server private key/shared secret | root-owned; `ta.key` 0640 `root:icapd` (script requires `icapd` readability for client configs). |
| `/var/lib/redis/dump.rdb*` | Full configuration DB incl. password hash/PIN hashes, devices, users, VPN profiles, WireGuard peer private/preshared keys (`@JsonEncrypt`) and endpoint | `redis:redis` (0600/0640), directory `/var/lib/redis` restricted; backups `dump.rdb.N` owned by redis group. |
| `/etc/wireguard/` (`wg0.conf`, `wg0.key`, `wg0.pub`, `wg0.ip6`) | Developer WireGuard Lite/Full (Phase 2b) server private/public keys, runtime config and persisted Full mode ULA `/64` | root:root, directory `0700`, files `0600`; `icapserver.service` `ReadWritePaths=/etc/wireguard`; wiped on reset/deactivation/restore/factory reset. |
| `/etc/wireguard/wg1.conf` | Developer WireGuard outgoing provider (Phase 3b) runtime config (`[Interface] PrivateKey` + peer blocks only; no hooks/Address/DNS/MTU) | root:root `0600`, written atomically by `wireguard-provider-control` from an owner-`icapd` transfer file; removed on disable/reset/teardown/restore/factory reset. Provider profile keys live in the Redis DataSource with `@JsonEncrypt`. |
| `/opt/eblocker-icap/developer/wireguard-experiment.json` | Developer WireGuard experiment mode (`AUS`/`LITE`/`FULL`) | `icapd:icapd`, `0600` in `0700` developer dir; removed on deactivation/factory reset/restore wipe. |
| `/opt/eblocker-icap/mnt/eblocker-config.eblcfg` | Configuration backup (format v7, password-required HMAC/auth + AES-256-GCM for certificates, keys, VPN client configuration and selected secrets; remaining settings plain JSON) | Mounted USB; restrict physical access, remove after restore. |
| `/var/cache/eblocker-icap/*`, `/var/cache/certvalidator/*` | Filter caches, stats, CRL/OCSP caches | Service users (`icapd`, `certvalidatord`), not world-writable. |
| `/var/log/eblocker/*`, `/var/log/eblocker-updater/*`, `/var/log/eblocker-dhcp/*`, `/var/log/squid/*`, `/var/log/certvalidator/*` | Logs may contain domains, URLs, IPs, usernames | Restrict to service groups (`icapd` in `proxy` and `redis` groups by postinst); packaging sets `/var/log/eblocker` to 0750 `icapd:icapd`; root-written updater/reboot/recovery logs live in the root-only `0700 root:root` `/var/log/eblocker-updater` directory, and the root-written DHCP log lives in the root-only `0700 root:root` `/var/log/eblocker-dhcp` directory; diagnostics root reads use `/opt/eblocker-icap/bin/log-read-safe` (`O_NOFOLLOW`/`fstat`/fd). |
| `/etc/squid/` ACL files, `/opt/eblocker-icap/network/` | Network layout and per-device restrictions/OpenVPN profile names | root/`icapd`, not world-writable. |
| `/opt/eblocker-icap/tmp/eblocker-diagnostics-report.zip` | Diagnostics bundle (device/network/log data) | `icapd`, remove after download/share. |
| `/opt/eblocker-icap/htdocs/` | UI static files | root/readable; no secrets. |

Notes:

* `eblocker-icapserver` postinst adds `icapd` to groups `proxy` (Squid log
  read) and `redis` (Redis backup read); baseconfig postinst also adds `icapd`
  to `_tor-eblocker` for Tor control cookie access and enables services.
* `certvalidator` package creates system user/group `certvalidatord` and
  owns `/var/log/certvalidator` and `/var/cache/certvalidator` (0750).
  Postinst adds `certvalidatord` to `proxy`; re-verify truststore and Squid CA key access after upgrade (see above).
* The `eblocker-icapserver` postinst assumes the system user `icapd` exists
  (created by the appliance bootstrap image); on a clean non-appliance
  install, create `icapd` before installing the package. The package depends
  on `default-jre-headless` and `unzip` (the latter is used by the postinst
  `migrate-keystore-secrets` truststore extraction).
* Never paste secrets (keys, tokens, passwords, registration properties)
  into issues, chat, or diagnostics uploads.
