# eBlocker Architecture

This document describes the architecture of the eBlocker backend and UI in
this repository. It is written against the `modernization/phase-1` target
state (JDK 21 build toolchain emitting Java 17 bytecode for the Bookworm
runtime, Maven Wrapper, Node 24, jdeb 1.15). Statements grounded in
source files are marked **[verified]**; items that depend on external
repositories or on concurrent work not present in this checkout are marked
**[to verify]**.

## 1. System context

eBlocker is a network appliance that sits between local devices and the
Internet. It redirects traffic transparently with firewall rules, filters
HTTP(S) through Squid and ICAP, filters DNS through CoreDNS, and offers
Tor/VPN anonymization and an OpenVPN server for eBlocker Mobile.

```mermaid
flowchart LR
    Client[Client devices<br/>browser / app / DNS] --> FW[iptables / DHCP / ARP<br/>eblocker-network-tools]
    FW --> Squid[Squid proxy<br/>3128 HTTP, 3130 HTTPS bump]
    FW --> CoreDNS[CoreDNS<br/>port 5300]
    Squid -->|ICAP 1344| ICAP[Java backend<br/>eblocker-icapserver]
    Squid -->|TLS validation 7443| CV[certificate-validator]
    Squid -->|external ACL TCP 7777| BlockSvc[Domain blocking service<br/>in icapserver]
    CoreDNS -->|line protocol 7777| BlockSvc
    CoreDNS -->|Redis pub/sub + config| Redis[(Redis 6379)]
    ICAP --> Redis
    ICAP -->|root scripts via script_wrapper| HostScripts[Host scripts / systemd]
    ICAP -->|HTTP 3000 / HTTPS 3443| UI[SPAs: Vue 3 (setup/advice/controlbar/dashboard/settings)]
    ICAP -->|cloud opt-in only| EblockerCloud[my/api.eblocker.org<br/>apt.eblocker.org]
    HostScripts --> Updater[eblocker-updater.service<br/>apt-get dist-upgrade]
    HostScripts --> Tor[Tor instance<br/>9051/9053/12346/12347]
    HostScripts --> OpenVPN[OpenVPN<br/>1194/udp]
    HostScripts --> Squid
    HostScripts --> CoreDNS
```

**[verified]** The main repository contains the Java backend, certificate
validator, Debian base configuration, and UI. The production runtime has no
Docker/OCI containers; components run as host processes managed by systemd
(with distribution packages such as Squid, Redis, Tor, CoreDNS and network
tools installed alongside). Docker is only used in the developer workflow
for Redis.

## 2. Repository modules

| Module | Artifact / package | Role | Evidence |
| --- | --- | --- | --- |
| `eblocker-parent` | `org.eblocker:eblocker-parent:4.7.0` (pom) | Parent POM: JDK 21 build toolchain (`java.version=21`) with Java 17 bytecode (`java.release=17`) for Bookworm's `default-jre-headless`, dependency versions, plugin versions (jdeb 1.15, maven-source-plugin 3.5.0), GitHub Packages repository. Self-contained since the JUnit 5 migration (previously inherited `eblocker-top:2.4.20`; no JUnit 4/Vintage). | `eblocker-parent/pom.xml` |
| `eblocker-icapserver` | `org.eblocker:eblocker-icapserver` | Main backend and Debian package: REST/UI server, ICAP server, domain-blocking service, DNS configuration, network/ARP/DHCP/firewall control, registration, updates, backup, Telnet/UPnP/Tor/OpenVPN control. | `eblocker-icapserver/pom.xml`, `src/main/java` |
| `eblocker-certificate-validator` | `org.eblocker:eblocker-certificate-validator` | Standalone TLS validator for Squid's `sslcrtvalidator_program`: pinning, CRL/OCSP cache, intermediate CA store. | `eblocker-certificate-validator/pom.xml`, `src/main/package/systemd/certvalidator.service` |
| `eblocker-baseconfig` | `org.eblocker:eblocker-baseconfig` | Debian base configuration: `torrc-eblocker`, DHCP hooks, `/etc/issue.eblocker`, Squid error pages, iptables redirect rules (80→3000, 443→3443 on eth0/tun33). | `eblocker-baseconfig/src/main`, `src/deb/control/postinst` |
| `eblocker-ui` | `org.eblocker:eblocker-ui` (pom) / `eblocker-ui` npm | Vue 3 + Vite + TypeScript UI: all five SPAs (`setup`, `advice`, `controlbar`, `dashboard`, `settings`) under `src-vue/`, tested with Vitest (jsdom) and Playwright browser smoke/E2E (`eblocker-ui/e2e/`, 21 tests on the test device); static assets from `src/img`, locales from `src/locale`. Maven runs `npm ci` + Vite build and packages `build/` into `/opt/eblocker-icap/htdocs`. Legacy AngularJS/Gulp/Browserify/Karma removed. | `eblocker-ui/vite.*.config.mts`, `eblocker-ui/pom.xml`, `eblocker-ui/e2e` |

Cross-repository Java dependencies pinned by the POMs **[verified]**:

* `org.eblocker:eblocker-top:2.4.20` (parent of `eblocker-crypto`/`eblocker-registration-api`; `eblocker-parent` is self-contained after consolidating its build settings)
* `org.eblocker:eblocker-crypto:2.9.7`
* `org.eblocker:eblocker-registration-api:2.7.9`
* `org.eblocker:netty-icap:2.1.5`

The HTTP(S) server no longer uses the RestExpress fork; it runs on embedded
Jetty 12.1.16 with the in-house `org.eblocker.server.http.web` layer (ADR-0009).

See [ECOSYSTEM.md](ECOSYSTEM.md) for the other organization repositories and
version drift notes.

## 3. Runtime components, services and ports

All ports below are defaults from
`eblocker-icapserver/src/main/resources/configuration.properties` and the
certificate validator properties unless noted.

| Port | Protocol | Component / process | Purpose / evidence |
| --- | --- | --- | --- |
| 3000 | TCP HTTP | `eblocker-icapserver` (`EblockerHttpsServer`) | REST API and static UI (`httpPort=3000`); baseconfig redirects eth0/tun33 port 80 to 3000. **[verified]** |
| 3443 | TCP HTTPS | `eblocker-icapserver` | REST/UI over TLS (`httpsPort=3443`); available only when SSL service/CA is enabled; baseconfig redirects 443 to 3443. **[verified]** |
| 1344 | TCP ICAP loopback | `eblocker-icapserver` (`EblockerIcapServer`) | ICAP `reqmod_precache` and `respmod_precache` endpoint (`icapPort=1344`, `icapBindAddress=127.0.0.1`); binds `127.0.0.1` only; used by Squid as `icap://127.0.0.1:1344/request` and `/response` and by `eblocker-quic-proxy` as `-icap 127.0.0.1:1344`. The generated firewall rules have no explicit port-1344 allow rule; in non-server mode only the broad RFC1918 `eth0` accept could reach it, which is now unreachable because ICAP listens on loopback. **[verified by JUnit `EblockerIcapServerTest.bindsToLoopbackByDefault` and static config tests]** |
| 3129 | TCP HTTP loopback | `eblocker-tls-forwarder` | Local upstream TLS/HTTP2 forwarder used by `UpstreamTlsForwarderProcessor` inside ICAP REQMOD (`tls.forwarder.url=http://127.0.0.1:3129/`); `systemd` pins `-listen 127.0.0.1:3129`. **[verified by unit/test; on-device smoke to verify]** |
| 3140 | UDP dual-stack | `eblocker-quic-proxy` | Local QUIC/HTTP3 MITM proxy (`quic.proxy.port=3140`) for SSL-enabled devices; firewall NAT redirects UDP/443 to this port, proxy forwards HTTP/3 requests and WebSocket/WebTransport Extended CONNECT tunnels through ICAP `127.0.0.1:1344` (REQMOD/RESPMOD), rejects 0-RTT early data with `425`, supports ECH `retry_configs`, rejects generic CONNECT/MASQUE with `405`. **[verified by unit/E2E tests, 4.6.5 build checks, 4.6.6 live ICAP handshake checks, 4.6.7 live download-gating checks and 4.6.8 Squid ACL live checks]** |
| 3128 | TCP HTTP intercept | Squid | `http_port 3128 intercept` in `squid.static` (transparent interception; not a supported explicit forward-proxy client interface — explicit `curl -x` to 3128 is expected to time out, see `PROXMOX_VM_106_REPORT.md`). **[verified]** |
| 3130 | TCP HTTPS ssl-bump intercept | Squid | `https_port 3130 ssl-bump intercept ...` in `squid.ssl.template` (SSL enabled; IP/mobile fallback). **[verified]** |
| 3132 | TCP HTTPS MAC-bump intercept | Squid | `https_port 3132 ssl-bump intercept ... name=macssl` (`proxyHTTPSMacPort=3132`) for IPv6 MAC-redirected SSL-enabled LAN devices; IPv6 clients fall through to the default `ssl_bump bump` and are filtered (Squid ACL `ipv4clients src ipv4`, not legacy `0.0.0.0/0` which Squid treats as all including IPv6); only direct IPv4 connections on 3132 are spliced via `macsslport ipv4clients`. **[verified by unit/static-config test `SquidStaticConfigTest.macSslPortSplicesOnlyIpv4Clients`]** |
| 8080 | TCP | Squid (exclusive mode config fragments) | `squid.ssl.exclusive` / `squid.no_ssl.exclusive` use `http_port 8080`; mode selection by `SquidConfigController`. **[verified config fragments; runtime selection to verify]** |
| 7443 | TCP | `eblocker-certificate-validator` | Squid `sslcrtvalidator_program ttl=600 nc -q0 127.0.0.1 7443`; validator `server.port=7443`. **[verified]** |
| 53 | TCP/UDP DNS redirect | eBlocker DNS firewall (`iptables`/`nf_tables` NAT) | No listener on port 53: client DNS queries to the eBlocker IP and, when the DNS firewall is enabled, DNS queries from enabled LAN/mobile clients to external servers are DNATed/REDIRECTed to CoreDNS on 5300 for **both UDP and TCP** (IPv4 `TableGeneratorIp4`, IPv6 `TableGeneratorIp6`, `Rule.dns()`/`Rule.dnsTcp()`). Loopback OUTPUT `127.0.0.1:53 → 127.0.0.1:5300` exists for UDP and TCP as well. DoT/DoQ on port 853 stays rejected for clients. **[verified by JUnit firewall rule tests and VM106 live evidence]** |
| 5300 | TCP/UDP DNS | CoreDNS (`eblocker-coredns` package) | `dns.server.port=5300`; firewall redirects client DNS traffic over UDP and TCP (port 53) to this local port; CoreDNS listens on UDP and TCP; dyndns CoreDNS plugin listens on 5300; backend publishes config/update commands via Redis channel `dns_config`. **[verified in config/code, Go tests and VM106 live evidence]** |
| 6379 | TCP | Redis (`redis-server`) | `jedis.port=6379`; persistence and pub/sub backbone. **[verified]** |
| 7777 | TCP + UDP | `eblocker-icapserver` (`DomainBlockingNetworkService`) | Line-based source ACL/domain check protocol in `RequestHandler`; Squid external ACL helper calls TCP 7777; service binds TCP and UDP on `127.0.0.1:7777`. CoreDNS call path is not in this repo. **[verified service; CoreDNS usage to verify]** |
| 3001, 3002 | TCP HTTP | `eblocker-icapserver` (`SslTestListeners`) | Test endpoints for current/renewal eBlocker CA certificate, spliced by Squid (`SSL_test_ports`). **[verified]** |
| 3003, 3004 | TCP HTTP/HTTPS | `eblocker-icapserver` (`AccessDeniedService`) | Parental-control redirect server (`parentalControl.redirect.http.port`/`https.port`, IP `169.254.93.109`). **[verified]** |
| 9051 | TCP | Tor control port | `tor.telnet.control.port=9051`; cookie authentication (`CookieAuthentication 1`, cookie `/run/tor-instances/eblocker/control.authcookie`, group `_tor-eblocker`; `icapd` added to that group). **[verified config; Tor process from baseconfig `tor@eblocker`]** |
| 9053 | UDP | Tor DNSPort | `tor.dns.port=9053`; default Tor resolver target `udp:127.0.0.1:9053`. **[verified]** |
| 12346 | TCP | Tor TransPort | `tor.port=12346`; Squid marks Tor clients with `tcp_outgoing_mark 0x100` and firewall redirects to Tor. **[verified config]** |
| 12347 | TCP (loopback only) | Tor HTTPTunnelPort | `HTTPTunnelPort 127.0.0.1:12347` in `torrc.template`; Tor's documented HTTP CONNECT listener used by `TOR_PROBE` `method:"tor_transport"` (TransPort 12346 resets direct HTTP CONNECT). **[verified with local Tor 0.4.9.15]** |
| 1194 | UDP | OpenVPN server (eBlocker Mobile) | `openvpn.server.port=1194`; `openvpn-server.conf` `port 1194`, `proto udp`, `dev tun33`. **[verified]** |
| 9000 | TCP | LED service (`eblocker-led` package) | `led.service.host=localhost`, `led.service.port=9000`. **[verified config; external service implementation to verify]** |

### systemd units and processes

Units shipped by this repository **[verified]** (under
`eblocker-icapserver/src/main/package/systemd/` and
`eblocker-certificate-validator/src/main/package/systemd/`):

| Unit | User | Purpose |
| --- | --- | --- |
| `icapserver.service` | `icapd` | Runs `/opt/eblocker-icap/bin/eblocker-icapserver.sh` (Java, `ExitOnOutOfMemoryError`, JVM heap sized dynamically from system RAM and the total pattern-list size: `max(512 MB, 400 MB + 80 MB per MB of *.txt lists)`, capped at 60% of RAM with a warning, e.g. 2000 MB for the ~20 MB full public list set on a 4 GB system); target hardening sets `UMask=0027`, `TimeoutStartSec=5min`, `TimeoutStopSec=30s`. |
| `eblocker-tls-forwarder.service` | `icapd` | Runs `/opt/eblocker-icap/bin/eblocker-tls-forwarder -listen 127.0.0.1:3129 -fingerprint chrome` (static Go uTLS/HTTP2 daemon, `Before=squid.service`); memory is capped with `GOMEMLIMIT=128MiB`, `MemoryHigh=192M`, `MemoryMax=256M` to stay compatible with the dynamic JVM heap. Package `postinst` enables/restarts it on configure so upgrades activate it; `prerm`/`postrm` stop/disable it on removal. |
| `eblocker-quic-proxy.service` | `icapd` | Runs `/opt/eblocker-icap/bin/eblocker-quic-proxy -listen :3140 -icap 127.0.0.1:1344 -ca-cert /opt/eblocker-icap/keys/ssl/eblocker.cert -ca-key /opt/eblocker-icap/keys/ssl/eblocker.key` (static Go QUIC/HTTP3 MITM daemon, `After=network-online.target icapserver.service`, `ConditionPathExists` on both CA files); same Go memory/hardening limits as the TLS forwarder. Package `postinst` enables/restarts it on configure; `prerm`/`postrm` stop/disable it on removal. |
| `eblocker-quic-proxy.path` | systemd | Watches both CA files with `PathChanged=` and starts `eblocker-quic-proxy.service` when they appear (`Unit=eblocker-quic-proxy.service`, `WantedBy=multi-user.target`); enabled/activated by `icapserver` `postinst`, stopped/disabled by `prerm`/`postrm`/`factory_reset`, so a fresh image without SSL/CA skips the proxy cleanly and `ssl-enable` starts it automatically. |
| `certvalidator.service` | `certvalidatord` | Runs `/opt/eblocker-network/certificate-validator/bin/certificate-validator.sh` (`-Xmx250m`); target hardening sets `UMask=0027`, `TimeoutStartSec=5min`, `TimeoutStopSec=30s`. |
| `eblocker-reset.service` | root | Oneshot: USB recovery/factory-reset/status logic via `eblocker-reset.sh`. |
| `eblocker-updater.service` | root | Runs Debian update install script (download/install separation, staged service restarts, drain phase); `OnSuccess=eblocker-reboot.service`. |
| `eblocker-reboot.service` | root | Gated reboot script: coalesces `/run/eblocker-updater-reboot-pending` / `/run/reboot-required`, bounded quiet wait, drain, clears flags only after successful reboot. |
| `eblocker-network-config-import.service` | `icapd` | Imports network configuration from USB backup before network target. |
| `eblocker-usb-detect@.service`, `eblocker-usb-mount.service` | root | Triggered by udev rule for vfat/exfat USB partitions. |

External units/packages referenced by this repository **[verified
references; external packaging to verify]**: `squid`, `redis-server`,
`eblocker-coredns`, `tor@eblocker` (created in `eblocker-baseconfig`
postinst), `isc-dhcp-server`, `openvpn`, `eblocker-network-tools`
(`arpread`/`arpwrite`/DHCP helpers), `eblocker-squid`/`eblocker-ui`/
`eblocker-lists`/`eblocker-dyndns`/`eblocker-led`.

### Systemd hardening and kernel sysctl (security hardening)

The four core services `eblocker-coredns`, `certvalidator`, `squid` and
`unbound` run with `ProtectHome=true`, `PrivateTmp=true`,
`ProtectKernelTunables=true`, `ProtectKernelModules=true`,
`ProtectControlGroups=true`, `ProtectClock=true`, `ProtectHostname=true`,
`RestrictNamespaces=true`, `RestrictRealtime=true`, `RestrictSUIDSGID=true`,
`LockPersonality=true`, restricted `RestrictAddressFamilies` and minimal
capability sets. `icapserver` uses the NNP-neutral subset
(`ProtectSystem=strict`, `ProtectHome=true`, `PrivateTmp=true`,
`ProtectControlGroups=true`, minimal capabilities and `ReadWritePaths`)
because systemd 252 implicitly sets `PR_SET_NO_NEW_PRIVS` for the remaining
sandbox directives, which would break the setuid `script_wrapper` helpers:

| Unit | `NoNewPrivileges` | `ProtectSystem` | Capabilities / address families / writable paths |
| --- | --- | --- | --- |
| `eblocker-coredns.service` | `true` | `strict` | empty capability set; `AF_INET AF_INET6 AF_UNIX`; `ReadWritePaths=/run/eblocker-coredns`. |
| `certvalidator.service` | `true` | `strict` | empty capability set; `AF_INET AF_INET6 AF_UNIX`; `ReadWritePaths=/var/log/certvalidator /var/cache/certvalidator`. |
| `icapserver.service` | `false` (documented exception: setuid-root `script_wrapper` helpers; on systemd 252 no NNP-enforcing directives such as `ProtectKernelTunables/Modules`, `RestrictAddressFamilies`, `RestrictNamespaces/Realtime/SUIDSGID`, `LockPersonality`, `ProtectClock/Hostname` are set — only NNP-neutral `ProtectSystem=strict`, `ProtectHome`, `PrivateTmp`, `ProtectControlGroups`, caps and `ReadWritePaths`) | `strict` | minimal helper set (`CAP_CHOWN`, `CAP_DAC_OVERRIDE`, `CAP_DAC_READ_SEARCH`, `CAP_FOWNER`, `CAP_FSETID`, `CAP_KILL`, `CAP_NET_ADMIN`, `CAP_NET_BIND_SERVICE`, `CAP_NET_RAW`, `CAP_SETGID`, `CAP_SETUID`, `CAP_SYS_BOOT`); explicit `ReadWritePaths` for `/etc/{network,dhcp,squid,openvpn,sysctl.d,iproute2,apt/preferences.d,tor,rc*.d}`, `/etc/resolv.conf`, `/etc/timezone`, `/opt/eblocker-icap`, `/var/lib`, `/var/log`, `/var/cache/{eblocker-icap,certvalidator,apt}` and `/run`. |
| `squid.service` | `true` | `full` | `CAP_CHOWN CAP_DAC_OVERRIDE CAP_FOWNER CAP_KILL CAP_NET_ADMIN CAP_NET_BIND_SERVICE CAP_SETGID CAP_SETUID`; `AF_INET AF_INET6 AF_UNIX AF_NETLINK` (netfilter conntrack CONNMARK). |
| `unbound.service` (drop-in shipped by `eblocker-coredns`) | `true` | `strict` | `CAP_SETGID CAP_SETUID` for privilege drop; `AF_INET AF_INET6 AF_UNIX AF_NETLINK`; `ReadWritePaths=/run /var/lib/unbound`. |

The Squid hardening is also shipped as an `eblocker-baseconfig` drop-in
(`/etc/systemd/system/squid.service.d/90-eblocker-hardening.conf`) so it
applies to an existing `eblocker-squid 7.8-1+eblocker4` package. The
`eblocker-baseconfig` package installs
`/etc/sysctl.d/90-eblocker-hardening.conf` (`kernel.kptr_restrict=1`,
`kernel.yama.ptrace_scope=1`, `kernel.kexec_load_disabled=1`,
`net.core.bpf_jit_harden=2`; `net.ipv4.conf.all.rp_filter` stays `0` for the
transparent proxy and is only documented). Its postinst applies the sysctl
file (`sysctl -p`), reloads systemd and restarts an active Squid. Squid hides
its version via `httpd_suppress_version_string on`; Unbound hides identity
and version via `hide-identity: yes` / `hide-version: yes`.

#### Security hardening verification and OpenSSH 10.7p2 (4.6.10, PR #56)

* **ICAP loopback (H1-related):** `icapBindAddress` (default `127.0.0.1`,
  configurable) is injected into `EblockerIcapServer`; blank/null falls back
  to `127.0.0.1`. There are no external ICAP clients: Squid, the QUIC proxy
  and the TLS forwarder consume ICAP locally. On VM106 the listener is only
  `[::ffff:127.0.0.1]:1344`, external connects are refused, and the firewall
  has no port-1344 allow rule (no firewall change was needed).
* **Systemd profiles:** the table above is implemented in
  `eblocker-coredns.service`, `certvalidator.service`,
  `icapserver.service`, the Squid source unit/baseconfig drop-in and the
  Unbound drop-in. `icapserver.service` intentionally keeps
  `NoNewPrivileges=false` and omits the nine NNP-enforcing directives
  (`ProtectKernelTunables`, `ProtectKernelModules`, `ProtectClock`,
  `ProtectHostname`, `RestrictAddressFamilies`, `RestrictNamespaces`,
  `RestrictRealtime`, `RestrictSUIDSGID`, `LockPersonality`) because
  systemd 252 implicitly sets `PR_SET_NO_NEW_PRIVS` for them and the
  setuid-root `script_wrapper` helpers would fail. Compatibility changes in
  `enable_ip6` (systemctl restart of `systemd-sysctl.service` with fallback),
  `ipset-check-support` (best-effort `modprobe`, temporary ipset creation)
  and `updates-recovery-start` (transient `systemd-run` unit for
  `dpkg --configure -a`) keep helpers working inside the sandbox.
* **Squid reload (H2-related):** `squid_reconfigure` no longer uses
  `pidof`/procfs. It checks `systemctl is-active --quiet squid.service` and
  calls `systemctl reload squid.service`; a `/run/squid.pid` + `service squid
  reload` fallback and `service squid start` cover non-systemd/running states.
  Mode switches (download gate STANDARD↔OFF) reload without restarting Squid.
* **Version hiding (H3-related):** Squid sets
  `httpd_suppress_version_string on` and `reply_header_access Server deny
  all` (with `via off` and the existing cache-header denials); Unbound sets
  `hide-identity: yes` and `hide-version: yes`. Live 403 and normal-proxy
  response audits contain no `Server`, `Via` or `squid/7.8` string; CHAOS
  `version.bind`/`id.server` are REFUSED/empty.
* **sysctl:** `/etc/sysctl.d/90-eblocker-hardening.conf` is shipped by
  `eblocker-baseconfig` and applied by `postinst`; `rp_filter` remains 0
  (documented for asymmetric transparent-proxy routing). Live VM106 values:
  `1,1,1,2,0`.
* **Verification and fix round:** the first hardening dev build failed on
  VM106 in H1 (`icapserver` did not start), H2 (Squid reload) and H3
  (Server header). Commit `11a81e2d` fixed all three; the Build2 retest
  passed **140/140 checks** (H1 7/7, H2 4/4, H3 5/5 + header audit 2/2,
  ICAP bind 4/4, units 10/10, sysctl 2/2, consumers 26/26 + 5/5 + 18/18 +
  6/6, DNS/local-zones/UI/DoT regression PASS, rollback to 4.6.9 PASS).
  JUnit `SecurityHardeningPackagingTest` (9 tests) and
  `tests/ci/test-security-hardening.sh` (9 checks, in `verify.yml`) guard
  the configuration; `systemd-analyze verify`, `squid -k parse` and
  `unbound-checkconf`/start/CHAOS tests passed in disposable Bookworm
  containers. Evidence:
  `/var/lib/eblocker-vm/evidence/security-hardening-4610/{REPORT-hardening.md,vm106-hardening-retest/REPORT.md}`.
* **OpenSSH 10.7p2 Bookworm backport:** `workflows/backports` builds
  1:10.7p2-1+deb12u0.eblocker1 from pinned Debian-sid `openssh_10.7p2-1`
  sources (14 amd64/arm64 `.deb`: client/common/server/sftp-server/tests/ssh/
  askpass-gnome). VM106 verification passed **41/41** (only
  `openssh-client`/`openssh-common` installed; no sshd/port 22; `ssh -V` =
  `OpenSSH_10.7p2 Debian-1+deb12u0.eblocker1, OpenSSL 3.0.22`; eBlocker
  smoke 4/4; rollback to 10.6p2 13/13 + final 13/13 PASS). The VM image
  purges OpenSSH; root-SSH RPi images use the updated backport. Evidence:
  `/var/lib/eblocker-vm/evidence/security-hardening-4610/REPORT-openssh107.md`
  and `.../vm106-openssh107/REPORT.md`.
* **CoreDNS 0.9-12:** 0.9-11 added the hardened CoreDNS unit, Unbound
  drop-in and DNSSEC version hiding; 0.9-12 is a clean rebuild for the
  VM106 retest without code changes. The local DNS zone `localzones` plugin
  from 0.9-10/4.6.9 remains present. The final 4.6.10 release `v4.6.10`
  (merge `89321ba0`, Release ID `504233110`, 42 assets, canonical 41/41 OK,
  APT 505 checks) was verified live on VM106 **285/285 PASS** + 20/20
  read-only final check, including Hardening/OpenSSH/Version-Hiding 34/34
  and DNS over TCP/53 + Localzones 22/22 (final baseline 16/18/8/19/14/7,
  Corefile `0451fb70…fc9f` exact, 0 failed units). No new 4.6.10 VM/RPi
  images are built (latest VM 4.6.4, latest RPi 4.6.8); Pi is off/not on
  site (no Pi verification). Follow-ups not part of 4.6.10: Debian Bookworm
  OpenSSL (announced 2026-01-26)/sudo/glibc/polkit fixes, RPi kernel
  6.12.25 separately, long-term `script_wrapper` helper split, CI timing
  flake `tests/ci/test-squid-boot-race.sh` (PR #56 Attempt 1, rerun green,
  test not weakened), H4 explicit forward proxy 3128 pre-existing intercept
  behavior, F2/F3 backup-import follow-ups.

#### Developer Mode and license service (4.6.11, PR #58/#60; historical for 4.6.12/4.6.13/4.6.14)

* **License service on the APT host:** standalone Go module
  `tools/license-server` (container `eblocker-license-server`, host port
  `10.0.17.83:18091`, state `/var/lib/eblocker-license/`, read-only
  container with dropped capabilities, no-new-privileges and non-root UID
  `10001`) holds the standard license `FAMLFT` (`WOL,BAS,PRO,FAM`), shows a
  rotating 8-character developer key (HMAC-SHA256 over the current and
  previous 60 s time step on a bcrypt-protected, rate-limited admin page with
  `HttpOnly; Secure; SameSite=Strict` session cookie and no external assets)
  and issues Ed25519-signed, device-bound activation tokens without expiry
  (`POST /license/api/v1/developer/activate`, `GET /license/healthz`). No
  device registry, heartbeat, statistics or server-side deactivation exists;
  fail-closed `DOCKER-USER` rules allow TCP 18091 only from ShieldPM
  `10.0.17.138` (applied/verified before container start and persisted via
  `eblocker-license-firewall.service`), and forwarding headers are trusted
  only from that proxy.
* **Device activation and privileged features:** `DeveloperModeService`,
  `DeveloperActivationClient`, `DeveloperTokenVerifier`,
  `DeveloperPrivilegedService`, `DeveloperConsoleService` and allowlisted
  `developer_*` helpers via `script_wrapper`; activation from the License
  page Developer Mode card posts key, deviceId, deviceName and appVersion,
  verifies the token offline with the embedded Ed25519 public key and device
  UUID, and stores `activation.json` (`0600` in a `0700` directory) under
  `/opt/eblocker-icap/developer`; it survives reboots/updates, and
  deactivate/invalid token/factory reset tear down all privileged state
  (SSH off, root locked, authorized keys/debug drop-ins removed, PTYs
  terminated). Developer page tabs (Access, Logs & Debug, Services,
  Certificates, Tools incl. DNS/system), debug switches for Squid/Unbound/
  ICAP log4j2/TLS forwarder/QUIC proxy, allowlisted restarts, CA details/
  download/regenerate/cache clear, and browser web console fixed 100x30
  `/bin/login` PTY over a Jetty WebSocket with one-time 30 s ticket and
  15 min idle timeout; default SSH posture unchanged (`openssh-server`
  installed but `ssh.service`/`ssh.socket` disabled/stopped, root locked, no
  host keys). `icapserver.service` keeps `NoNewPrivileges=false` and adds
  only `/etc/ssh`, `/etc/unbound` and `/etc/systemd/system` to
  `ReadWritePaths`; `chpasswd`/`passwd -l root` run in transient
  `systemd-run` units outside the sandbox.
* **License-domain follow-up (PR #60):** `GET /license/` redirects `302` to
  `/license/admin`; canonical external URL is
  `https://apt-eblocker.clawsucht.eu/license/` (same domain as APT updates,
  TLS-only ShieldPM `location /license/` on the `10.0.17.138` and
  `apt-eblocker.clawsucht.eu` vhosts), LAN IP URLs are internal test/
  diagnostic fallbacks only, and internal tests where OPNsense does not
  resolve/hairpin the domain use a temporary `/etc/hosts` entry
  (`10.0.17.138 apt-eblocker.clawsucht.eu`) restored afterwards.
* **Verification (final release `v4.6.11`, historical; superseded by 4.6.12/4.6.13/4.6.14):** released as `v4.6.11` (tag
  object `494d79df…` → merge `204299e7`, Release ID `504918617`, 42 assets,
  249,332,422 B, notes 29,099 B, `Release packages` run `52902391039`
  success Attempt 1), canonical `final-release-4.6.11` 41/41 OK
  (`SHA256SUMS` `a51e27d3…6113`), APT sync 505 checks OK/41/41
  byte-identical/attempt 1 in 19 s, external via `37.221.92.10` HTTP 200
  `verify=0` bytes identical; final VM106 live verification with released
  packages **72/72 PASS, 0 FAIL** (Upgrade & Baseline 17/17, Default
  Posture & License Domain 8/8, Developer Mode Activation/Features/Teardown
  16/16, UI 4.6.11 11/11, Functional Regression 9/9, Final Cleanup 11/11;
  default posture inactive/19/19 403/default domain URL, `/license/` 302 →
  `/license/admin`/`healthz` 200/admin 200 system CA verify=0, token
  `0600`/`0700` Ed25519 reboot-persistent, full UI deactivation teardown,
  final boot `1f1c2e60-7f48-4ef8-991d-e4e30c7ff6c0`, 0 failed units, 10
  services `NRestarts=0`, 0 App/Journal ERROR; 4 transient Squid journal
  ERROR during regression mode toggling, non-blocking). Prep checks at
  release: Vitest 695/695 in 52 files, typecheck/five SPAs, Maven 3172
  icapserver tests (0 failures/errors, 7 skipped) + 86 certificate-validator
  + baseconfig 0, Go license-server 129 PASS lines/`go vet` PASS, CI
  release-assets 6/6, developer-scripts 24/24, security-hardening 9/9,
  CoreDNS 4/4, Squid 8/8, QUIC 6/6, helpers 8/8 + 8/8. **No new 4.6.11
  VM/RPi images** (latest VM 4.6.4, latest RPi 4.6.8; Pi off/not on site;
  manifests/context unchanged). At 4.6.11 finalization main additionally
  carried the merged 4.6.12 boot-time Developer-Mode guard (PR #62, merge
  `750bec2c`, commit `3548c364`; now part of the 4.6.12 release below). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.

#### 4.7.0 release preparation: Tor strict mode, PF decisions, Doctor/statistics, WireGuard, updater and privacy hardening (base main `ee5e71ae`; unpublished)

* **Scope:** version bump `4.6.14` → **`4.7.0`** on `release/4.7.0` (base main
  `ee5e71ae`; published snapshot remains `v4.6.14`). Major architecture
  additions: per-device fail-closed Tor strict mode (`TOR-STRICT` IPv4/IPv6
  chains, synchronous CoreDNS `strictrefuse` DNS view via `0.9-14`, Squid ACL
  sync, atomic `tor-strict.state` consumed by QUIC proxy/TLS forwarder,
  health state machine, `eblocker-tor-probe` helper with holder netns and
  `ebtorp0` ingress rules, loopback-only `HTTPTunnelPort 127.0.0.1:12347`);
  Personal Firewall decision recorder/metadata schema (`pf:decisions:*`) with
  TLS/QUIC connection context from local forwarder sinks and rule-jump
  handoff; Doctor diagnostic-tool runs and temporary `DEVICE_ANALYSIS`
  (preparing pre-roll ring, timeline, temporary exception, comparison);
  read-only Developer statistics endpoints plus CoreDNS `0.9-14` windowed
  `dns_cache_bins`; WireGuard server (`wg0` Lite/Full IPv4/Full IPv6+DNS
  push), outgoing provider (`wg1`, dual-stack, DNS modes, kill switch,
  profile switching), device/user authorization, and v7 backup/restore of
  server/provider state; updater download/install separation, restart
  bundling, reboot gate/drain; diagnostics SHORT/SUPPORT/DETAIL profiles with
  redaction/anonymization and verification scanner; history archive under
  `/var/lib/eblocker-history` and USB-verified factory reset; HTTPS
  exceptions suggestions and v7 backup; root-only updater/DHCP logs and
  root-safe diagnostics read/publish. Configuration reference 457 keys (no
  new key in final follow-ups #205–#214).
* **Verification:** Maven 4682 icapserver tests (0 failures/errors, 7
  skipped) + 86 certificate-validator + baseconfig 0; UI Vitest 105 files /
  1382 tests, typecheck + five SPAs; Go license-server and CoreDNS Go tests
  (6 packages); CI shell/helper suites incl. `test-dhcp-log-hardening` 33
  PASS; VM106 follow-up live QA PASS with exact released 4.6.14 baseline
  restored; **no new 4.7.0 VM/RPi images** (latest VM 4.6.4, latest RPi
  4.6.8; Pi off/not on site); no tag, GitHub Release or APT sync in
  preparation. Evidence: `/var/lib/eblocker-vm/evidence/4.7.0/prep/`,
  `/var/lib/eblocker-vm/evidence/qa-followups-final-vm106/REPORT.md`.

#### 4.6.14 final hotfix release: device export (PR #78, merge `3da3eaf6`; tag `v4.6.14` → `f033ec54`)

* **Root cause (4.6.13 DEFECT-1):** `Request.parseQueryString()` copied every
  query parameter into request headers, and `WebServer.negotiateResponseMediaType()`
  reserves `format` and rejects non-`json` values with HTTP 400 before the
  controller runs; the `/api/adminconsole/devices/export` route was also
  registered without `.noSerialization()`, so the controller's Netty `ByteBuf`
  was passed to Jackson and failed with HTTP 500 (document nesting depth).
  PR #70 tests had mocked the request/fetch layer.
* **Fix:** `EblockerHttpsServer` registers the export route with
  `.noSerialization()` (raw CSV/TSV/XLSX bytes with existing `Content-Type`,
  `Content-Disposition`, `Pragma`, `Expires` headers); `DeviceControllerImpl`
  reads the non-conflicting `type` query parameter (`?type=csv|tsv|xlsx`,
  absent/blank defaults to CSV, unknown -> `BadRequestException` 400);
  `DeviceExportService.Format.fromString` is strict (`Locale.ROOT`, csv/tsv/xlsx
  only); the Settings device list buttons call `?type=`;
  `docs/DATA_FLOW.md`, `docs/RUNBOOK.md` and the 4.6.13 splash URL text were
  updated. `DeviceExportHttpIntegrationTest` exercises the real
  `EblockerHttpsServer`/Jetty `SecurityProcessor` (CSV/TSV 200 lossless rows
  with multiple IPs/special characters, XLSX 200 valid OOXML verified with
  openpyxl, default CSV 200, `format=csv`/`type=pdf` 400, no auth 401, wrong
  context 401, POST 405, independent of search/columns/page).
* **Verification:** PR #78 commit `0878e9ee`/merge `3da3eaf6`, PR Verify
  `52948492753` success 4m31s, main Verify `52949209945` success 5m09s;
  prep PR #79 `e655ffe0`/merge `f033ec54` (PR Verify `52950937247` success,
  main Verify `52952316092` success Attempt 1); release `v4.6.14` (tag
  object `55d1fb47…` → `f033ec54`, Release ID `505269868`, 42 assets,
  249,449,142 B, `SHA256SUMS` `cd181d67…ea1b`, `Release packages` run
  `52953828081` success Attempt 1, 12m06s, APT sync 505 checks OK attempt 1
  in 19 s). Final VM106 live verification with released packages: **65/65
  PASS, 0 FAIL** — Before/APT/Reboot 14/14 (5 upgrades; CoreDNS stays
  `0.9-13`; Corefile unchanged `a4bf2a48…eb0c`; dpkg-list SHA
  `e9ed2a7f…5542`), Guard/Posture/License 8/8, DEFECT-1 Export Fix Proof &
  4.6.13 Feature Sanity 15/15 (CSV 4,537 B lossless 16×19 rows, TSV 4,533 B
  17×19, XLSX 4,669 B valid OOXML `Devices` sheet, default 200 CSV,
  `type=pdf`/`format=csv` 400, no auth 401, POST 405, real UI downloads and
  full 16-device export under search filter; DNS cache info + central rules
  sanity PASS), UI 4.6.14 11/11 (Splash EN+DE 3 highlights, link `v4.6.14`),
  Functional Regression 9/9, Final 8/8 (final boot
  `b51eee1f-3275-4db4-bfb5-7b26053d8b4f`, both shadow root fields `!`, 0
  failed units, 10 core services `NRestarts=0`, 0 App/Journal ERROR);
  prep Maven 3251 icapserver tests (0 failures/errors, 7 skipped) + 86
  certificate-validator + baseconfig 0, Vitest 760/760 in 60 files, typecheck
  and five SPAs PASS; no new 4.6.14 VM/RPi images (latest VM 4.6.4, latest
  RPi 4.6.8; Pi off). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md`.

#### 4.6.13 final release: CalimerO76 backlog (PRs #65/#67/#69/#70/#72/#74; tag `v4.6.13` → `1b4644b5`; historical for 4.6.14)

* **Firewall, DNS cache and device switch (PR #65, merge `68139679`):** device
  firewall responses are scoped to the current device/request and stale
  responses after device switch are ignored; failed block/passlist saves do
  not leak into later requests and show inline errors; switching a rule
  removes the opposite entry atomically after confirmation. DNS cache flush
  returns `DnsCacheFlushResult` (`requested`/`confirmed`) and only locks the
  UI button while the request is in flight; local DNS record failures no
  longer leak into the next save and duplicate checks trim whitespace;
  `RecordedDomainCounter` keeps the last DNS blocked state for pattern-only
  bins.
* **Backend data quality (PR #67, merge `5b619518`):** `TransactionRecorder`
  keeps the running device/limits on rejected second starts, counts recorded
  bytes and stops persistently at the size limit. `ParentalControlUsageService`
  accounts real elapsed time across DST fall-back and splits intervals across
  midnight. `DeviceService` re-checks activity before delete, is idempotent
  on repeated deletions and no longer deletes the stored eBlocker device while
  listing devices. `DnsStatisticsService` uses the true middle value for odd
  samples, keeps IPv6 resolver addresses complete and computes custom interval
  windows over the requested period; `FilterStatisticsService` handles DST
  boundaries, pre-reset buffered counters and total blocked percentage. The
  local DNS zone cache does not report failed cached delivery as a hit and
  replaces keys in a full cache without evicting another entry.
* **Backup/restore/factory-reset security (PR #69, merge `c425cc9c`):**
  `ConfigurationBackupService` records a SHA-256 archive digest and a
  deterministic configuration fingerprint; `POST
  /api/adminconsole/factoryreset/verify` verifies upload + mandatory password
  (full v7 keys, certificate/private-key decryption, exact 13-module
  completeness, digest and unchanged fingerprint) and issues a 5-minute
  one-time token; `POST /api/adminconsole/factoryreset` requires the token and
  re-checks the fingerprint (HTTP 400 on mismatch/stale/incomplete).
  `NetworkBackupProvider` restores general network configuration incl. IPv6
  `routerAdvertisementsEnabled`; `RegistrationBackupProvider` reports
  `localLicense`/`registrationBackedUp` and warnings;
  `ConfigBackupImportResult.sessionInvalidated` plus
  `/api/adminconsole/restore/status` (`importCompleted`/warnings) preserve USB
  restore completion across re-login; absent CA/renewal CA downloads return
  404; `SquidConfigController` guards pre-init network events and writes the
  first prepared config in `init()`.
* **Central domain rules (PR #72, merge `4bd0e0ca`):** global
  `CentralDomainRulesConfig` (Redis) with preview/apply/undo/remove admin API,
  atomic serialized writes, conflict confirmation, undo snapshots,
  `CentralDomainRuleOverrideFilter` around the ad/tracker/custom-domain branch
  of `DomainBlockingService`, URL pattern whitelist precedence and unchanged
  malware/parental-control outer pipeline (details in the Central domain rules
  section below, part of the released 4.6.13).
* **UI features and fixes (PR #70, merge `d0fa43ab`; PR #74, merge
  `c16376ee`):** `DeviceExportService` (CSV/TSV/XLSX), device list column
  persistence, `DevicePersonalFirewall.vue`/device recording API, partially
  blocked explanation, CoreDNS `cachestats` plugin + `DnsCacheInfo` API, events
  filter/pagination, embedded IPv6 section, 25 quick-help answers,
  `settings/utils/tableSort.ts` numeric IPv6 sorting/full-cell headers, sticky
  sidebar at >=1280 px, action-specific errors and accessibility labels.
* **CoreDNS package `0.9-14`:** `eblocker-coredns` is bumped to `0.9-14`
  (Debian changelog, CI version fixtures, RPi expected version) to ship the
  `strictrefuse` view (strict Tor outage REFUSED without forward, local
  names/zones intact) and windowed `dns_cache_bins` (1-minute bins, 5 s
  flush) used by 4.7.0 strict Tor and cache statistics; `eblocker-coredns`
  0.9-13 does not contain these binaries. Historical 0.9-13 release note:
  `eblocker-coredns` was bumped from `0.9-12` to
  `0.9-13` (Debian changelog, CI version fixtures, RPi expected version; PR
  #76 `ad4d12b4`/merge `1b4644b5`) and rebuilt with the `cachestats` plugin
  (`Redis dns_cache_stats`, Corefile always emits `cachestats` before `cache`),
  so `apt upgrade` from 4.6.12 installs the new binary (verified live:
  `0.9-12 → 0.9-13` in the 6 upgrades, binary SHA `a0987488…c976`, `-plugins`
  lists `cachestats`, Corefile `a4bf2a48…eb0c`).
* **Final release `v4.6.13` (historical for 4.6.14):** annotated tag
  `d7849c74…` → merge `1b4644b5`, Release ID `505189937` (42 assets,
  249,468,388 B, `SHA256SUMS` `52c01c57…5678`, `Release packages` run
  `52942846949` success Attempt 1, 12m15s; prep PR #75
  `f70bae49`/`cf9a7265`/merge `6b5f30fa`, PR Verify `52937937174`, main
  Verify `52939496082` Attempt 1; PR #76 PR Verify `52941302853`, main Verify
  `52941985537` Attempt 1), APT sync `v4.6.13` (41/41 byte-identical, 505
  checks OK, attempt 1 in 20 s). Final VM106 live verification with released
  packages: **61/65 PASS, 4 FAIL = DEFECT-1 device export** (Before/APT/
  Reboot 14/14 with 6 upgrades incl. CoreDNS `0.9-12 → 0.9-13`; Guard/
  Posture/License 8/8; New 4.6.13 Features 11/15 — DNS cache info and
  central rules PASS, `GET /api/adminconsole/devices/export?format=…` HTTP
  400 `Requested representation format not supported` and without `format`
  HTTP 500 `Document nesting depth (1001) exceeds maximum`, UI CSV click
  400 + error, fixed in 4.6.14; UI 4.6.13 11/11; Functional Regression 9/9;
  Final 8/8, final boot `a1ec2b86…`, counts 16/18/8/19/14/7, Corefile
  `a4bf2a48…eb0c`, both shadow root fields `!`, 0 failed units, 10 core
  services `NRestarts=0`, 0 App/Journal ERROR). No new 4.6.13 VM/RPi images.
  Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913,release-apt,vm106-final,docs-final}/REPORT.md`.

#### Developer Mode boot-time guard and final release (4.6.12, PR #62; historical for 4.6.13/4.6.14)

* **Unit and ordering:** `eblocker-developer-guard.service` (`Type=oneshot`,
  `DefaultDependencies=no`, `After=local-fs.target
  systemd-remount-fs.service`, `Before=sysinit.target ssh.service
  ssh.socket`, `WantedBy=sysinit.target`) runs
  `/opt/eblocker-icap/scripts/developer_boot_guard` as root on every boot,
  outside the icapserver sandbox and independent of Java/network; packaged
  in `eblocker-icapserver` (unit, `developer_boot_guard`,
  `developer_shadow_lock`, root-owned `developer-signing-public.pem`
  `0644 root:root`) and enabled by `eblocker-icapserver.postinst` (disabled
  on `postrm`) and `eblocker-baseconfig.postinst`.
* **Offline verification:** reads `/opt/eblocker-icap/developer/activation.json`
  and verifies the token offline with the packaged root-owned
  `/opt/eblocker-icap/scripts/developer-signing-public.pem` and the
  `deviceId` from `/opt/eblocker-icap/registration/registration.properties`
  using the same rules as `DeveloperTokenVerifier` (raw base64url
  `eb1.<payload>.<signature>`, `v=1`, `kid=1`, non-empty `jti`, 64-byte
  Ed25519 via `openssl pkeyutl -verify -rawin`, device id match, no expiry).
  Missing/unreadable/malformed/invalid state, missing key/device id, bad
  signature, unknown kid or missing `python3`/`openssl` fails closed (bash
  wrapper still locks down if tools are missing).
* **Lockdown / active behavior:** when not validly activated, removes the
  root password hash entirely from `/etc/shadow` and `/etc/shadow-` via
  `developer_shadow_lock` (atomic `!`, owner/mode preserved), removes
  `/root/.ssh/authorized_keys*`, the developer SSH drop-in and
  `/etc/ssh/eblocker-developer/authorized_keys*`, stops/disables
  `ssh.service`/`ssh.socket` and removes enable links; a valid token logs
  that activation is valid and leaves root/SSH unchanged. Known limit:
  boot-time and manual unit start (runtime `systemctl start ssh` as root
  while inactive is corrected only at the next boot).
  `developer_root_lock` now uses `developer_shadow_lock` (hash-removing) and
  `DeveloperPrivilegedService.teardown()` uses it on deactivation.
* **Verification (final release `v4.6.12`):** released as `v4.6.12` (tag
  object `5f4749ae…` → merge `e475fbdb`, Release ID `505019748`, 42 assets,
  249,346,108 B, notes 28,731 B, `Release packages` run `52918479932`
  success Attempt 1; first attempt `52912607028` failed on upstream HaGeZi
  HTTP 404, fixed by PR #66 mirror; lists cleanup PR #68 pruned old
  `lists-*` releases -> 0 `lists-*`/23 `v*` releases), canonical
  `final-release-4.6.12` 41/41 OK (`SHA256SUMS` `6a646b54…835c`), APT sync
  505 checks OK/41/41 byte-identical/attempt 1 in 19 s, external via
  `37.221.92.10` HTTP 200 `verify=0`; final VM106 live verification with
  released packages **63/63 PASS, 0 FAIL** (Before-Baseline & APT
  Upgrade/Reboot 13/13 incl. 5 upgrades/0 new, Default Posture & License
  Domain 8/8 incl. both shadow root fields exactly `!`, Tamper Test Inactive
  3/3, Fail-Closed Token Cases 4/4, Active Positive Test & Deactivation Hash
  Removal 7/7, UI 4.6.12/Message Center/Core Smoke 11/11, Functional
  Regression 9/9, Final Cleanup & Verification 8/8: final boot
  `60f5994d-3be9-4197-9e06-677876d2e38d`, dpkg hash `b124b18d…624f`, 0
  failed units, 10 services `NRestarts=0`, 0 App/Journal ERROR; defects
  none). Prep guard dev-build VM106 live build `4.6.11~dev20261231`
  **33/33 PASS, 0 FAIL** (exact rollback to 4.6.11 5/5; no product
  defects); prep Maven 3176 icapserver tests (0 failures/errors, 7 skipped)
  incl. `DeveloperBootGuardPackagingTest` (4 tests) + 86
  certificate-validator + baseconfig 0, `test-developer-scripts.sh` 35/35,
  Vitest 695/695 in 52 files, Go license-server 129 PASS lines, CI
  release-assets 7/7, shellcheck 0, config-reference 426 keys. No new 4.6.12
  VM/RPi images (latest VM 4.6.4, latest RPi 4.6.8; Pi off/not on site;
  manifests/context unchanged). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-hotfix/hagezi,release-apt,vm106-final,docs-final}/REPORT.md`,
  `/var/lib/eblocker-vm/evidence/lists-release-cleanup/REPORT.md` and
  `/var/lib/eblocker-vm/evidence/developer-startup-guard/vm106/REPORT.md`.

### Startup model (Guice + subsystems)

* `EblockerServerApp.main` creates a Guice injector with `EblockerModule`
  (`eblocker/eblocker-icapserver/src/main/java/org/eblocker/server/app/EblockerServerApp.java`) **[verified]**.
* Boot phase initializes Guice and starts the HTTP server with the boot
  controllers so status/errors are visible even without Redis.
* Runtime phase runs in order: system requirements → Redis connection and
  schema migration (`Migrations.run()`) → event listeners → background tasks
  → ICAP server → network state machine → USB backup restore → HTTPS server
  → services → REST controllers → startup complete.
* Services are annotated with `@SubSystemService(SubSystem.X)` and
  `@SubSystemInit`/`@SubSystemShutdown`; `SubSystemServiceIndex` scans Guice
  bindings and orders them by `SubSystem` ordinal and `initPriority`
  (`SubSystem.java`, `SubSystemServiceIndex.java`) **[verified]**.
* Startup status is recorded in `SystemStatusService` and shown by the boot
  screen; failures in optional subsystems become warnings.

## 4. Request flows

### 4.1 HTTP/HTTPS filtering (Squid ↔ ICAP)

```mermaid
sequenceDiagram
    participant C as Client
    participant S as Squid
    participant I as ICAP server (1344)
    participant D as DomainBlockingNetworkService (7777)
    participant V as cert-validator (7443)
    participant U as Upstream

    C->>S: HTTP (3128) or HTTPS (3130 ssl-bump)
    S->>S: ACLs: disabledClients, sslclients, sslwhitelist, domainblacklist
    S->>D: external ACL request (TCP 7777)
    D-->>S: OK blocked metadata / ERR not blocked
    alt HTTPS bump
        S->>V: TLS certificate validation (PIN/CRL/OCSP)
        V-->>S: accept / reject
    end
    S->>U: TLS handshake / HTTP request
    S->>I: ICAP REQMOD icap://127.0.0.1:1344/request
    I->>I: request processors
    I-->>S: modified/blocked/redirected request
    S->>U: forward
    U-->>S: response
    S->>I: ICAP RESPMOD icap://127.0.0.1:1344/response
    I->>I: response processors
    I-->>S: modified/blocked response
    S-->>C: final response
```

**[verified]** Squid static/template configuration:
`eblocker-icapserver/src/main/package/conf/squid.static`,
`squid.ssl.template`, `squid.ssl.exclusive`, `squid.no_ssl.exclusive`.

* **Squid** intercepts HTTP on 3128 and (when SSL is enabled) HTTPS on 3130
  with `ssl_bump ... peek step1` and splice/bump rules. Certificate
  generation for bumped connections uses `security_file_certgen`; validation
  uses the external validator on 7443.
* **ICAP pipeline**: request processors (ordered list in
  `TransactionProcessorsModule`) include `SuccessfulSSLDetector`,
  `SessionProcessor`, `IgnoreEBlockerProcessor`, `BpjmFilterProcessor`,
  `CustomDomainFilterWhitelistProcessor`, `PageContextProcessor`,
  `SetBaseUrlProcessor`, `RedirectFromSetupPageProcessor`,
  `MalwareFilterProcessor`, `MalwarePatternFilterProcessor`,
  `ForwardDecisionProcessor`, `UserAgentSpoofProcessor`,
  `PatternFilterStatisticsProcessor`, `EBlockerFilterProcessor`,
  `CaptivePortalCheckProcessor`, `AdBlockerProcessor`,
  `TrackingBlockerProcessor`, `ReferrerRemoveProcessor`,
  `RemoveTrackingParametersProcessor`, `SetDntHeaderProcessor`,
  `FinalizeProcessor`.
* Response processors include `DomainWhiteListProcessor`,
  `ResponseShortCutProcessor`, `ContentSecurityPoliciesProcessor`,
  `DecompressProcessor`, `WebRTCBlocker`, `SetInjectionsProcessor`,
  `InsertToolbarProcessor`, `InsertClientSslCheckProcessor`,
  `ContentFilterProcessor`, `HtmlInjectionProcessor`,
  `CspControlBarProcessor`, `CompressProcessor`, `FinalizeProcessor`.
* **Blocking**: blocked requests/responses are answered by ICAP (transparent
  1px SVG/PNG, surrogate script from `src/main/resources/surrogates`, or
  redirect to dashboard blocked page, e.g.
  `/dashboard/#!/blocked/EBLKR_BLOCKED_ADS_TRACKERS`). Surrogate and content
  filter assets are local resources.
* **Certificate validator**: `CertificateValidatorApp` reads
  `certificate-validator.properties`; `PinnedCertificateValidator`,
  `IntermediateProvidingValidator`, `OcspCache`, `CrlCache`,
  `PinnedCertificatesStore`. It refreshes intermediate CAs from
  `/opt/eblocker-lists/lists/intermediate.pem`. **[verified]**
* **Domain blocking service**: `DomainBlockingNetworkService` (Netty TCP+UDP
  on 7777) uses `RequestHandler`: input line
  `<clientIp> <proto> <host> <sni>`; `proto` is `http`, `https`, or `dns`;
  response is `OK message=...` for blocked or `ERR` for allowed/unknown
  device, `BH` on internal error. Blocked decisions are logged to
  `BlockedDomainLog` and filter statistics. **[verified]**

#### HTTPS Shield download and archive inspection

`HttpsShieldDownloadProtectionResponseProcessor` runs in the response
pipeline (after `DecompressProcessor`, before `CompressProcessor`) when the
download protection mode is `STANDARD` or `STRICT`. It scans buffered
response content up to 8 MiB (`DEFAULT_MAX_SCAN_BYTES`) and never modifies
binary payloads. `HttpsShieldArchiveScanner` inspects archive and document
containers entirely in memory (no extraction to disk):

* **Formats:** ZIP, RAR4/RAR5 (junrar 8.1.2), 7z (Apache Commons Compress
  1.28.0 `SevenZFile`), TAR (plain, GNU/PAX long names, and gzip/bzip2/xz
  compressed TAR), GZIP (concatenated members and original `FNAME`),
  bzip2 and xz streams. Nested archives (for example ZIP-in-RAR,
  ZIP-in-7z or TAR-in-gzip) are followed recursively up to depth 3 using
  format magic. XZ uses `org.tukaani:xz` 1.12; junrar's UnRAR license
  restriction only concerns building a RAR-compatible archiver (this code
  is read-only inspection).
* **Document containers:** OOXML (`docx/docm/xlsx/xlsm/pptx/pptm` and
  templates), ODF (`odt/ods/odp/odg/odb/odf`) and EPUB remain classified as
  documents rather than archives. Binary parts (for example
  `vbaProject.bin`, `embeddings/*`, media, ODF embedded objects), ODF/EPUB
  content parts, ODF Basic macro XML, nested archives, path traversal,
  duplicate/overlap and resource limits are inspected. OOXML XML text parts
  (`*.xml`, `*.rels`) keep the document-text exemption (EICAR/PowerShell/
  ClamAV markers in document text do not block a normal Office download).
  OLE compound embedded objects are scanned as opaque binary parts, not
  parsed into OLE streams.
* **Squid forwarding:** while download protection is `STANDARD` or `STRICT`,
  `SquidConfigController` adds `text/plain`, the download/content-type aliases
  (`binary/octet-stream`, `application/x-download`, `application/force-download`,
  `application/download`) and the download/document MIME types
  (`application/octet-stream`, PDF, ZIP/RAR/7z/TAR/gzip/bzip2/xz, OOXML/ODF/
  EPUB, legacy Office and dangerous executable/installer types) to
  `/etc/squid/mimetypes`, which backs the `rep_mime_type` ACL for ICAP
  RESPMOD. `squid.static` additionally defines `missing_content_type`
  (missing/empty `Content-Type` via the unquoted `rep_mime_type ^$`; Squid
  7.8 treats a quoted regex such as `"^$"` as a file path and would leave
  the ACL empty, fixed in 4.6.8 PR #50),
  `content_disposition_attachment` (`rep_header Content-Disposition`),
  `download_extension` (`urlpath_regex` for dangerous/archive/document URL
  suffixes such as `.com`, `.exe`, `.zip`) and the combined
  `download_response` `any-of` ACL. Only while download protection is active
  does the dynamic config section append
  `adaptation_access eblocker_respmod allow download_response`; enabling or
  disabling the mode rewrites `/etc/squid/mimetypes` and `squid.conf` and
  triggers a Squid reload. With mode `OFF` the MIME file remains at the default
  `text/html`/`text/xhtml` and the extra rule is absent, so normal browsing is
  unchanged and media streams are not routed through RESPMOD. JUnit 5 tests
  (`SquidStaticConfigTest`, `SquidConfigControllerTest`) and VM106 live checks
  (4.6.7 24/24 including real `secure.eicar.org/eicar.com`, harmless
  downloads and `OFF` gate removal; 4.6.8 PR #50 before/after 32/32 checks
  with `/no-ct/eicar` and `/no-ct/eicar.bin` blocked, harmless downloads/video
  unchanged and `OFF` still HTML-only) verify the gate; see
  `/var/lib/eblocker-vm/evidence/4.6.8/squid-missing-ct/REPORT.md` and
  `/var/lib/eblocker-vm/evidence/4.6.7/download-gating/REPORT.md`.
* **Entry checks:** path traversal/absolute paths, duplicate or overlapping
  entries (including ZIP central-directory/local-header overlap), dangerous
  double/hidden extensions (blocked in STANDARD and STRICT) and dangerous
  entry extensions in STRICT; entry contents are checked for EICAR,
  executable magic (PE/ELF/Mach-O), PowerShell encoded commands (download
  candidates), optional ClamAV (raw archive plus at most 32 entry scans) and
  nested archives.
* **Resource limits:** 512 entries per archive, nesting depth 3, 8 MiB total
  and per-entry decompressed bytes (streaming, never trusting header sizes),
  100:1 compression ratio (minimum 64 KiB), compressed-stream cap of
  `8 MiB + 4 MiB` overhead, 5 s wall-clock budget per scan, RAR dictionary
  limit 64 MiB, 7z/LZMA and xz memory limit 64 MiB. GZIP/compressed TAR
  decompression is streamed through the same limits; non-zero trailing data
  after TAR end markers (for example a second concatenated GZIP member) is
  scanned as well.
* **Mode semantics:** clearly malicious content (EICAR, executable magic,
  PowerShell encoded command, ClamAV positive, dangerous double extension)
  blocks in both `STANDARD` and `STRICT`. Structural anomalies — encrypted
  headers/content (not decrypted), corrupt/unsupported archives or codecs,
  path traversal, duplicate/overlapping entries and exceeded limits/time —
  are reported and fail open in `STANDARD` (debug log) and block in
  `STRICT`. Normal documents and harmless archives of all listed formats
  pass both modes. Optional VirusTotal hash lookup remains unchanged and
  only runs after local archive inspection did not block.
* **Known limits:** encrypted archives are detected, not decrypted; RAR
  multi-volume sets and unsupported RAR/7z codecs are reported as
  corrupt/unsupported anomalies; OLE compound streams are not parsed;
  RAR headers with invalid paths are rejected by junrar as corrupt
  (anomaly) rather than reported as traversal; only the first 32 entry
  contents per archive are passed to ClamAV (built-in signatures remain
  active for every entry within the byte/entry limits).

#### QUIC/HTTP3 MITM and tunnel filtering (`eblocker-quic-proxy`)

The static Go `eblocker-quic-proxy` daemon listens dual-stack on UDP `:3140`
(firewall NAT redirects client UDP/443; condition-gated on the eBlocker CA
files `keys/ssl/eblocker.cert`/`eblocker.key` and activated by
`eblocker-quic-proxy.path` after `ssl-enable`). It terminates QUIC/TLS 1.3
with per-SNI ECDSA leaf certificates from the eBlocker CA and enforces
Host/SNI/port-443 consistency (`421`/`400` on mismatch). Requests are
forwarded as ICAP REQMOD (`icap://127.0.0.1:1344/request`); if ICAP returns
`204 No Modification` (streaming/large responses or upstream forwarding
handled locally), the proxy fetches the response over upstream
HTTPS/HTTP2/1.1 and streams it to the client, while bufferable HTML,
download/document candidates (missing/empty Content-Type, `text/plain`,
download/archive/document/dangerous MIME types, `Content-Disposition:
attachment`, dangerous/archive/document URL suffixes), tunnel handshake
responses pass through ICAP RESPMOD (`/response`). Large known responses
above `-max-icap-body` and non-download media streams bypass buffering; unknown
length candidates are read up to the limit and the buffered prefix is
preserved when falling back to streaming. ICAP errors fail closed with `502`;
logs contain no URLs, queries, headers, cookies, tokens or bodies. The 4.6.7
preparation live-verified QUIC downloads 12/12, smoke 6/6 and regression 14/14
on VM106 with baseline restored (Pi unchanged); evidence
`/var/lib/eblocker-vm/evidence/4.6.7/download-gating/REPORT.md`.

* **WebSocket (RFC 9220/8441):** `CONNECT` with `:protocol websocket` is
  filtered via ICAP REQMOD, then bridged upstream via a TLS/HTTP1.1 upgrade
  (fresh `Sec-WebSocket-Key`, validated `101`/`Upgrade`/`Connection`/
  `Sec-WebSocket-Accept`). The handshake response (mapped to HTTP/3 `200`)
  passes through ICAP RESPMOD; unchanged empty CONNECT/HTTP-200 upgrade
  handshakes return ICAP `204 No Content`, an ICAP `200` is treated as
  unchanged only when status, body and all end-to-end headers exactly match
  the submitted handshake (any deviation remains a fail-closed policy
  replacement with no tunnel start), errors return `502`, and the allowed
  tunnel is streamed bidirectionally with idle deadlines (normal closes and
  deadlines are not logged as errors).
* **WebTransport (RFC 9221/9297):** `:protocol webtransport-h3` (and legacy
  `webtransport`) is filtered via ICAP REQMOD; the upstream session uses
  `github.com/quic-go/webtransport-go v0.12.0` (matching quic-go v0.61.0)
  with datagrams and bidi/uni streams bridged in both directions. Limits:
  `-max-tunnel-streams` (default 64), `-max-tunnel-datagram-size` (1200),
  `-tunnel-idle-timeout` (2m), plus WebTransport flow-control/session and
  QUIC stream limits; the session response passes through ICAP RESPMOD.
* **Generic CONNECT / MASQUE:** plain `CONNECT` and unknown Extended
  CONNECT protocols (`connect-udp`, `connect-ip`, ...) are rejected with
  `405 Method Not Allowed` before ICAP/upstream — no unfiltered TCP/MASQUE
  tunnel is offered.
* **0-RTT:** the listener enables `Allow0RTT=true`; requests arriving
  before handshake completion (`!r.TLS.HandshakeComplete`) are rejected
  with `425 Too Early` without ICAP/upstream contact, and the connection
  works normally after the handshake.
* **ECH / SNI-less ClientHello:** Go 1.27.5 server-side ECH keys (cached
  per outer SNI, LRU 256/TTL 1 h) produce an RFC 9849 ECH rejection with
  `retry_configs` for unknown origin configurations; following the retry
  decrypts the inner ClientHello and terminates with the inner SNI.
  Legacy ECH (`0xff50`) and SNI-less/invalid ClientHello stay rejected
  with rate-limited category-only logging (no fail-open).
* **TLS forwarder interaction:** `UpstreamTlsForwarderProcessor` skips
  `CONNECT` (including Extended CONNECT) because the bounded HTTP/TLS
  forwarder must not process tunnels (avoids self-dialing); the remaining
  ICAP request processors (URL/header/block/redirect) stay active.

### 4.2 DNS filtering (CoreDNS)

```mermaid
flowchart LR
    C[Client DNS query] --> FW[iptables DNS redirect]
    FW --> CD[CoreDNS :5300]
    CD -->|line protocol :7777| BS[DomainBlockingNetworkService]
    BS --> DB[(Redis: devices, DnsServerConfig, stats)]
    CD -->|reads config / state| Redis[(Redis :6379)]
    ICAP[Java backend] -->|PUBLISH dns_config flush/update| Redis
    ICAP -->|writes DnsServerConfig / EblockerDnsServerState| Redis
    CD -->|allowed query| Up[Upstream resolver:<br/>custom, DHCP, Tor :9053, VPN]
```

**[verified in this repo]**

* `EblockerDnsServer` keeps DNS configuration and state in Redis
  (`DnsServerConfig`, `EblockerDnsServerState`) and notifies CoreDNS by
  publishing `flush` or `update` on Redis channel `dns_config`
  (`Channels.DNS_CONFIG`).
* Supported resolver configs: `custom` (defaults `1.1.1.1, 9.9.9.9`),
  `dhcp` (from DHCP lease / router advertisements), `tor`
  (`udp:127.0.0.1:9053`), and per-VPN resolver entries
  `vpn_<id>`; per-device resolver mapping is stored in
  `EblockerDnsServerState.resolverByDeviceId` and mapped to IPs in
  `DnsServerConfig.resolverConfigNameByIp`.
* Built-in local names: `eblocker.box`, `www.eblocker.box`,
  `dnscheck.eblocker.com`, `dnscheck.eblocker.org`; gateway names
  `easy.box`, `fritz.box`, `router.box`, `speedport.ip`, `kabel.box`,
  `o2.box` are detected by `DnsGatewayNames`.
* Filtered peers and local DNS records are pushed in `DnsServerConfig`.
* DNS blocking also uses the shared domain-blocking service on port 7777;
  the exact general CoreDNS plugin behavior beyond local zones (blocked
  answer form, caching) is **[to verify]**; `eblocker-coredns` is now in
  `subprojects/eblocker-coredns` and the local-zones chain below is verified
  by Go unit/integration tests and VM106 live evidence.

#### Client DNS transport (UDP/TCP 53) and upstream TCP fallback (4.6.10)

* **Client → eBlocker (LAN, port 53):** eBlocker does not run a DNS listener on
  port 53. `TableGeneratorIp4` and `TableGeneratorIp6` install NAT
  redirect rules for **UDP and TCP port 53**:
  - DNS queries directed at the eBlocker IP are always answered (redirected to
    `ownIpAddress:5300` / local port 5300), even when the DNS firewall is
    disabled; on IPv4 loopback, OUTPUT traffic `127.0.0.1:53` is redirected for
    UDP and TCP as well.
  - When the DNS firewall (`dnsEnabled`) is on, all UDP/53 and TCP/53 from
    enabled clients on `eth0` (and the mobile VPN interface) is redirected to
    local CoreDNS `:5300` — including queries to external DNS servers
    (IPv4 `DNAT --to-destination <eBlocker>:5300`, IPv6 `DNAT`/`REDIRECT
    --to-ports 5300`; MAC-based IPv6 rules cover rotating privacy addresses).
    Disabled devices are not intercepted for external DNS; direct queries to
    the eBlocker IP are still answered.
  - Tor devices with DNS firewall disabled keep UDP/53 on Tor's DNSPort
    (`9053`, UDP-only); TCP/53 continues to use the Tor TransPort redirect.
    DoT/DoQ on TCP/UDP port 853 is rejected for clients in INPUT/FORWARD;
    eBlocker's own OUTPUT DNS upstream traffic is unaffected.
* **CoreDNS `:5300` (UDP + TCP):** every `.:5300` server block listens on UDP
  and TCP (default CoreDNS behaviour, no `bind` restriction); views,
  `hosts`, `filterstats`, `domainfilter`, `template`, `localzones`, `cache`,
  `resolverstats` and `forward` handle both client transports. A large answer
  that CoreDNS cannot fit into the client's UDP EDNS payload size is returned
  truncated with TC; the client's subsequent TCP/53 query reaches the same
  CoreDNS chain instead of being refused.
* **Upstream direction (eBlocker → resolver):** `localzones` forwards over the
  client's transport (TCP client → TCP upstream) and retries over TCP when a
  UDP upstream answer has TC set; the configured `forward` plugins use
  CoreDNS's standard UDP-with-TCP-fallback behaviour. Client TCP/53 support and
  upstream TCP fallback are separate directions: before 4.6.10 only the
  upstream fallback existed, while direct client TCP/53 to the eBlocker was
  refused because DNAT matched UDP only.
* **Diagnostics scope:** `localzones` counters (`/stats`, Redis
  `dns_localzone_stats:<zone>`) are incremented only inside the `localzones`
  plugin, i.e. for queries that reach CoreDNS and match an active local zone.
  Connections refused or dropped before CoreDNS (unreachable port, firewall
  reject, TCP reset) are not counted as hits or errors.
* **Limits and evidence (4.6.10):** IPv6 host rules are added dynamically by
  eBlocker when host IPv6 addresses appear (VM106 dev ended at 31/31 UDP/TCP
  mirrored rules after IPv6 tests; IPv4 remained 3/3); `::1:53` still has no
  IPv6 loopback OUTPUT rule (existing UDP-only boundary; `::1:5300` works over
  TCP and UDP); the mobile-VPN `tun33` path is covered by unit/golden tests
  only because the VM106 Mobile-VPN server was inactive; Tor/VPN client views
  over TCP/53 are covered by the Go integration test and were not separately
  live-tested; DoT/DoQ port 853 blocking and Tor DNSPort 9053 (UDP-only when
  the DNS firewall is disabled) are unchanged; live VM106 coverage used direct
  eBlocker IP and generic `eth0` (IPv4 + IPv6 MAC/IP redirect). VM106 dev
  build verification passed **74/74 checks** with clean rollback to 4.6.9
  (0 TCP/53 rules, TCP/53 refused again, baseline exact); the final release
  verification on VM106 with the published 4.6.10 packages passed the DNS
  over TCP/53 + Localzones category **22/22** (NAT IPv4 3/3 + IPv6 31/31,
  UDP/TCP/DNSSEC, TC/client retry/upstream TCP, `/stats` scope, domain filter
  over TCP, generic `eth0`). Evidence:
  `/var/lib/eblocker-vm/evidence/dns-tcp-feedback-4610/vm106-dev/REPORT.md`,
  `ACCEPTANCE_TESTS.md`, `CONTRACT_ADDENDUM.md`,
  `live/live_results.json` and
  `/var/lib/eblocker-vm/evidence/4.6.10/vm106-final/REPORT.md`.

#### Local DNS zones (4.6.9, PR #54)

* **Configuration:** `DnsServerConfig.localDnsZones` is an optional list
  (default empty; old configs and backups without the field remain valid).
  Each rule has `enabled`, `zone`, `targetAddress` (IPv4/IPv6), `port`
  (default 53), optional `description`, `interfaceName` for IPv6 link-local
  targets and `allowTor`/`allowVpn` (default false). Zones are normalized to
  lowercase with one trailing dot; ports are 1–65535; descriptions are
  limited to 200 characters without control characters.
* **Validation (Java `LocalDnsZoneValidator`, mirrored in Go
  `localzones/validate.go`):** LDH zones without root/wildcards, labels 1–63,
  total length <=253, case-insensitive duplicate rejection (including
  disabled rules). Targets are restricted to RFC1918 IPv4, IPv6 ULA
  (`fc00::/7`), IPv6 link-local (`fe80::/10`, required interface
  `[A-Za-z0-9_.-]{1,15}`) and loopback (`127/8`, `::1`) excluding reserved
  eBlocker service ports (53, 80, 443, 1194, 1344, 3000–3004, 3128, 3130,
  3132, 3140, 3443, 5300, 5354, 5355, 5360–5415, 6379, 7443, 7777, 9000,
  9051, 9053, 12346, 12347). Public, documentation/CGNAT/multicast/broadcast/
  unspecified, own eBlocker addresses, invalid ports/interfaces and control
  characters are rejected with `LOCAL_ZONE_*` error codes. Descriptions
  never enter the Corefile; the plugin validates tokens again.
* **CoreDNS plugin chain:** `hosts → filterstats → domainfilter → template →
  localzones → cache → resolverstats → forward`. `localzones` (new plugin in
  `eblocker-coredns 0.9-10`) selects the longest matching zone for the apex
  and real subdomains (`dns.IsSubDomain`, no lookalike match). Exact `hosts`
  records keep precedence; blocklists, parental control and access rules run
  before local zones. All query/record types are forwarded over UDP/TCP and
  IPv4/IPv6; client queries may arrive over UDP or TCP port 53 (see client DNS
  transport above; 4.6.10), TCP clients are forwarded upstream via TCP, and
  truncated UDP answers retry over TCP (TC fallback). NXDOMAIN/
  NODATA are preserved. Timeouts/errors use bounded retries and end in
  SERVFAIL without fallthrough to the global forwarder (no leak), including
  after negative cache or timeout. The AD bit is cleared on every local
  answer (positive, negative, cache, merged CNAME); external CNAME targets
  are re-checked by the profile filter and resolved through the regular
  downstream chain. Answers use a per-rule/profile TTL cache (positive:
  smallest record TTL; negative: SOA TTL per RFC 2308; exact router TTL,
  no 30 s cap); config/target/enable changes invalidate it through the
  synchronous Corefile reload. Tor/VPN views get local `REFUSED` without
  any upstream contact unless `allowTor`/`allowVpn` is enabled. Limits:
  128 concurrent requests per rule, CNAME depth 4 and loop detection; direct
  loops to own addresses/listeners are rejected by validation.
* **Atomic apply/rollback:** the Go config updater validates and writes
  `hosts` and Corefile via temp file+fsync+rename, restarts the Caddy
  instance synchronously and restores previous files on failure; with no
  active rules the Corefile is byte-identical to the previous output.
* **Admin API and backup:** admin-console-only endpoints under
  `/api/adminconsole/dns/config/local-zones`: `GET` (list), `PUT` (replace
  full list), `POST .../test` (direct target query, UDP with TCP fallback,
  2 s timeout, validated, no secrets), `GET .../stats` (per-zone Redis
  counters `dns_localzone_stats:<zone>` with hits/errors/latency/last error
  for queries answered by the localzones plugin; no QName/client IP/device
  names; cleared on rule changes; refused connections that never reach
  CoreDNS are not counted) and `GET
  .../router` (DHCP router suggestion, re-read and re-validated per call).
  Wrong app context is rejected platform-consistently with HTTP 401
  `error.token.invalidContext` (existing admin routes behave identically).
  `DnsBackup` includes `localDnsZones`; verify/import use the shared
  validator and old backups restore an empty list. `DnsBackupProvider` calls
  `dnsService.setStatus()` only on an actual enabled-state change, avoiding
  the network re-apply that previously closed the HTTP import connection;
  DNS config/records/zones are always restored and applied.
* **UI:** Vue 3 tab “Lokale DNS-Zonen” / “Local DNS zones” under DNS firewall
  (`#!/dns/localzones`, state `dnslocalzones`, admin-console auth, visible
  with DNS firewall and BAS license). Rule editor with enabled/zone/target/
  port/description/IPv6 link-local interface/allowTor/allowVpn, local
  validation mirroring backend error codes, six warning notices, diagnostics
  refresh, inline test function for 13 record types (A, AAAA, SOA, SRV, TXT,
  CNAME, MX, NS, PTR, CAA, SVCB, HTTPS, ANY), DHCP-router takeover only after
  explicit confirmation (creates an unsaved rule with target/port only,
  empty zone), DE/EN localization including generic `lastError` reasons,
  dark mode, mobile single-column layout (<760 px) and accessible labels/
  ARIA (`aria-expanded`/`aria-controls`, `role=alert`/`status`/`region`,
  Enter/Space). Zones are displayed without the trailing dot while the
  backend normal form is sent.
* **Verification (4.6.9):** Go 109/109, JUnit 3016 icapserver tests (7
  skipped) + 86 certificate-validator, Vitest 608/608 in 48 files,
  typecheck/five SPAs PASS; dev-build live backend/API/DNS 11/12 (only the
  403→401 contract alignment fixed to platform-consistent 401), UI live
  21/21, E2E via UI rule 8/8, reboot/update persistence PASS, rollback to
  4.6.8 10/10. Final release `v4.6.9` (tag object `3b0a461b…`, merge
  `8faeb36a…`, Release ID `503581064`, 42 assets, canonical set 41/41 OK,
  APT sync 502 checks) verified live on VM106 **245/245 PASS** + 15/15
  read-only final check: 6 upgrades, 0 new/removed, 2 reboots 25.8/24.2 s,
  0 failed units, 10 core services `NRestarts=0`, CoreDNS live binary =
  release `626a69ee…8929` with `localzones` markers, QUIC UDP 3140, no sshd;
  regression 191/191 (UI 118/118 incl. E2E 22/22, network 52/52), local DNS
  zones 54/54 (UI 22/22, E2E 8/8, privacy 3/3, backup/reboot/F2/F3 14/14);
  baseline 16/18/8/19/14/7, Corefile `0451fb70…fc9f` exact, only new
  optional `localDnsZones=[]`. No Pi verification (off/not on site); no new
  4.6.9 images. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.9/{prep,release-apt,vm106-final,docs-final}/REPORT.md`
  and `/var/lib/eblocker-vm/evidence/local-dns-zones/`.
* **Known platform-wide follow-ups (not 4.6.9 fixes):** full backup import
  with `includeKeys=true` loses the HTTP response through the pre-existing
  `HttpsKeysBackupProvider`/SSL-context rebind (import completes;
  `includeKeys=false` returns HTTP 200); `UsersBackupProvider`/`importDevices`
  side effects (duplicate unused system users, cleared device IPs). The
  dedicated DNS backup round-trip is unaffected.

#### Central domain rules (4.6.10 item 4c)

Administrators can allow or block a domain centrally from Settings → Devices →
device details → **Central rules**. Rules are stored as one global entity
`CentralDomainRulesConfig` (Redis key `CentralDomainRulesConfig`, JSON list of
`rules` plus `nextRuleId`) and edited through:

* `GET /api/adminconsole/centraldomainrules` – own central rules with resolved
  affected devices, current local counter-rule conflicts and `canUndo`.
* `POST /api/adminconsole/centraldomainrules/preview` – dry-run preview
  (`domain`, normalized, `action`, `includeSubdomains`, `scope`,
  `affectedDevices`, `conflicts`, `protectionRequirements`,
  `requiresConfirmation`, `blocked`).
* `POST /api/adminconsole/centraldomainrules` – atomic apply; duplicates are
  rejected (`409`), opposite/overlapping central rules and local counter-rules
  require `confirmConflict=true`; opposite central rules are removed and saved
  as `replacedRules` snapshots in the new rule.
* `POST /api/adminconsole/centraldomainrules/{id}/undo` – removes the rule and
  restores any `replacedRules` atomically.
* `DELETE /api/adminconsole/centraldomainrules/{id}` – permanently removes an
  own rule.

**Scope and user lists.** `scope=DEVICE` targets only `deviceId`; `scope=USER`
targets `userId` and fans out to every device where that user is
`operatingUser` or `assignedUser` (user list), which can affect multiple
devices. The preview always resolves the exact affected device set; a rule for
a user without devices is rejected.

**Validation and normalization.** Domains are trimmed, URLs (with scheme)
reduced to their host, converted with `IDN.toASCII` (punycode), lowercased,
trailing dots removed and validated as labels (max 253/63 chars, no wildcards,
IPs, paths, ports or whitespace); invalid input returns `400`.

**Precedence.** Central rules are evaluated in
`CentralDomainRuleOverrideFilter` around the ad/tracker/custom-domain branch
of `DomainBlockingService` (built even without the PRO feature and independent
of the device's filter mode; devices with applicable central rules are added
to the filtered peers). Within matching central rules the most specific domain
wins (longest match, exact over subdomain, block tie-break), and the winning
central rule overrides local custom allow/block lists of the operating user
(`CustomDomainFilterConfigService`) and local URL pattern whitelists
(`CustomDomainFilterWhitelistProcessor`: central ALLOW passes, central BLOCK
suppresses local pass). The outer `or(malware, parental-control, ads/tracker)`
pipeline is unchanged, so a central allow never bypasses malware or
parental-control blocking. Central rule changes invalidate both
`DomainBlockingService` filter caches and refresh filtered peers.

**Conflicts, protection and undo.** Conflict detection covers duplicate rules,
opposite/overlapping central rules on intersecting affected devices and local
counter-rules (`LOCAL_ALLOW`/`LOCAL_BLOCK`) of every affected device's
operating user (including every device of a user list). The preview also
reports protection requirements (`CENTRAL_OVERRIDES_LOCAL`,
`MALWARE_PARENTAL_UNCHANGED`, and per-device `DEVICE_DISABLED`,
`DEVICE_PAUSED`, `HTTPS_NOT_ENABLED`). Writes are serialized, built on a copy
of the config and published only after `DataSource.save` succeeds, then all
listeners are notified; undo restores the snapshots taken at replacement time.

**UI.** `DevicesDetailsPage.vue` adds a **Central rules** tab backed by
`settings/services/centralDomainRules.ts`: form (domain, action, subdomains,
device or user-list scope with user selector), preview/confirmation panel
showing exact domain, action, subdomains, affected devices with match reasons,
conflicts with counter-rules and protection requirements, own rules list with
anchored current conflicts, undo/restore, remove and retry. Request/device
tokens ignore late preview/list responses after a device switch; failed
preview/apply/undo/remove clear stale preview/success state, show localized
errors (`400`/`404`/`409`/generic) and reload the rule list. Dependency: the
device-switch and local-rule conflict handling in item 1 (PR #65) is the
baseline for the dashboard custom-filter UI; this feature does not modify
`CardDeviceFirewall.vue` or `CustomDomainFilterService.ts`.

### 4.3 REST API, JWT authentication and UI

```mermaid
sequenceDiagram
    participant UI as Vue 3 SPA
    participant S as EblockerHttpsServer (3000/3443)
    participant SP as SecurityProcessor
    participant DP as DashboardAuthorizationProcessor
    participant C as Controller/Service
    participant R as Redis

    UI->>S: GET /api/adminconsole/authentication/token/adminconsole
    S->>C: AuthenticationController.generateConsoleToken
    C-->>UI: JWT (aut=false when password required)
    UI->>S: POST /api/adminconsole/authentication/login/adminconsole {currentPassword} + appContext
    S->>C: SecurityService.generateToken -> verifyPassword
    C->>R: consolePassword hash (PBKDF2-SHA256; legacy hashes rehashed on success)
    C-->>UI: JWT (aut=true, acx=adminconsole, exp)
    UI->>S: API request Authorization: Bearer <jwt>
    S->>SP: verify signature/claims + route AppContext
    SP->>DP: check VERIFY_DEVICE_ID / VERIFY_USER_ID flags
    DP->>C: allow/deny
    C-->>UI: JSON / static UI
```

**[verified]**

* `EblockerHttpsServer` is an embedded Jetty 12 server (in-house HTTP layer `org.eblocker.server.http.web`) with preprocessors in order:
  the server itself (boot/update state gating), `SecurityProcessor`,
  `DashboardAuthorizationProcessor`; postprocessor
  `CacheControlPostProcessor`; finally `ExceptionLogger`.
* **Static UI** (`StaticFileController`) serves files from `documentRoot`,
  supports gzip precompressed `.gz` siblings, guards `..` in paths, and
  redirects `/` to `/settings/`, `console` to dashboard, `https` to the
  HTTPS guide. All UI bundles are Vue 3 SPAs (`setup`, `advice`, `controlbar`,
  `dashboard`, `settings`). Target headers: adds
  `X-Content-Type-Options: nosniff`, `X-Frame-Options: SAMEORIGIN` for all
  paths except framed `controlbar/` and `advice/`, and retains
  `Referrer-Policy: same-origin`, `Permissions-Policy`, `X-Content-Type-Options:
  nosniff`, `Strict-Transport-Security` on HTTPS, and strict CSP for the
  Vue-built `/setup/`, `/advice/`, `/controlbar/` and `/dashboard/` paths
  (`frame-ancestors 'self'` for setup/dashboard, `*` for embedded
  advice/controlbar; dashboard allows same-origin APIs, HTTPS/helper HTTP
  endpoints and iframes for blocker/search pages; `settings` uses the same
  strict policy with `frame-ancestors 'self'`). All five SPAs have CSP.
* **Controlbar blocked-request details (PR #48, UI-only):** the local
  `/api/filter/blockedTrackings/{contextId}` and
  `/api/filter/blockedAds/{contextId}` endpoints already return the full
  request URLs recorded by `PageContext.incrementBlockedTrackings/Ads(
  transaction.getUrl())` as JSON string arrays (no backend change).
  `FilterService.processUrls()` in the Vue Controlbar groups them by domain
  into `{ url, countBlocked, urls: string[] }` (`countBlocked = urls.length`;
  the complete URL including path, query and fragment is preserved, and
  malformed/empty entries are skipped). `FiltersMenu.vue` renders each
  Tracker and Ads domain row as a native `<button>` with `aria-expanded`,
  `aria-controls`, a chevron and click plus keyboard `Enter`/`Space`
  handling; expanding it shows a region with the blocked request
  parameters/fragments (long values wrap, dark/light CSS variables, DE/EN
  labels `BLOCKED_REQUESTS`/`SHOW_BLOCKED_REQUESTS`, and the
  `PLUG_AND_PLAY_NO_SSL` branch unchanged). Verified by 46 UI test files /
  586 tests and the browser evidence in
  `/var/lib/eblocker-vm/evidence/4.6.7/controlbar-details/REPORT.md`.
* **Controlbar blocked-URL formatting and masking (PR #49, UI-only):**
  `src-vue/controlbar/utils/blockedUrlFormat.ts` parses absolute, relative,
  scheme-less, protocol-relative and malformed URLs, splits scheme/host/port/
  origin, path, query and fragment before decoding, decodes URL encoding per
  component and parameter (invalid sequences keep the raw value), and
  recursively decodes nested URL-encoded values such as `ddforward` up to two
  levels while preserving encoded separators inside values. The recursive
  `BlockedUrlParams.vue` component plus `FiltersMenu.vue`/`controlbar.css`
  render origin/path prominently, parameter rows and fragments separately;
  values over 120 characters are shortened with `…` for display while
  `fullValue`/`fullPath`/`fullText` keep the complete masked value in the
  `title`. Before rendering, sensitive parameter names (case-insensitive,
  `_`/`-` normalized: `api-key`, `dd-api-key`, `token`, `access_token`,
  `auth`, `session_id`, `sid`, `secret`, `password`, `pwd`, `signature`,
  `sig`, `jwt`, `bearer`, `code`, `client_secret`, etc.), JWT-like values,
  `Bearer …` values, long opaque hex/Base64/Base64URL tokens (≥40 chars),
  token-like path segments, origin credentials and fragment values/parameters
  are replaced with `••••`; non-sensitive values stay readable. The raw URL
  and tokens never reach the DOM, `title`, `aria` or screenshots. No new i18n
  keys; verified by 47 UI test files / 597 tests, typecheck, five built SPAs
  and browser evidence (Light/EN, Dark/DE, Ads, no token leak, 0 errors) in
  `/var/lib/eblocker-vm/evidence/4.6.8/controlbar-url-display/REPORT.md`.
* **Client IP resolution**: `XForwardedForResolver` only honors
  `X-Forwarded-For` when the direct peer is in `http.trusted.proxies`
  (default loopback `127.0.0.0/8, ::1`); otherwise the socket address is
  used. Both REST and ICAP `HttpTransactionIdentifier` use it.
* **JWT**: `JsonWebTokenHandler` signs with HMAC-SHA256 via
  `com.auth0:java-jwt`; the 32-byte hex key is persisted at
  `authentication.token.secret.path`
  (`/opt/eblocker-icap/keys/jwt-signing.key`, POSIX 0600, generated on first
  start; corrupt files rotate; unwritable paths fall back to an ephemeral
  key). Claims `iss`, `aud` (HTTPS base URL), `exp`, `iat`, `acx`
  (`AppContext`), `aut` (password verified), `tv` (token revocation epoch).
  Token validity defaults: user 3600 s, dashboard 3600 s, system 300 s,
  Squid error 157680000 s. Tokens survive restarts while the key persists.
  `TokenRevocationService` stores a global epoch in Redis
  (`token_revocation_epoch`); password set/remove, successful reset and
  password-hash restore increment it. Verified tokens must match the current
  epoch (`error.token.invalid`, 401); legacy tokens without `tv` count as
  epoch 0. `SYSTEM` and `SQUID_ERROR` tokens are exempt so diagnostics and
  Squid blocker/error pages survive credential changes. If Redis persistence
  fails, the in-memory epoch still rejects tokens until the next restart
  (error logged). Verified on-device: old dashboard tokens got 401 after
  password enable/disable and the epoch survived service restart/reinstall.
* **App contexts**: `PUBLIC`, `CONSOLE`, `ADMINCONSOLE`, `ADVICE`,
  `CONTROLBAR`, `SQUID_ERROR`, `DASHBOARD`, `ADMINDASHBOARD`, `SYSTEM`.
  Route names are matched against per-context regex patterns in
  `AppContext`; `PUBLIC` routes need no token; `NO_AUTHENTICATION_REQUIRED`
  routes are reachable with an unauthenticated token for the allowed context.
  `CONSOLE` is restricted to `adminconsole.*`, `admindashboard.*` and
  `dashboard.*` routes (no legacy default-allow); only `SYSTEM` keeps the
  empty-pattern default-allow.
* **Password login**: `SecurityService.verifyPassword` checks the stored
  hash in Redis (`consolePassword`): target format is versioned
  PBKDF2-HMAC-SHA256 with 600,000 iterations and a 32-byte salt; legacy
  PBKDF2-HMAC-SHA1 (3 iterations) hashes still verify and are transparently
  upgraded after successful verification. A per-resolved-client-IP penalty
  applies on failures (1 s increment up to 10 s by default), then a token
  with `aut=true` is returned. PINs use `UserService.verifyPin` with the same
  hashing/rehash logic.
* **Password reset**: public `initiateReset` stores a 15-minute token in
  Redis, pauses auto-updates and calls `prepare-shutdown`; `executeReset`
  requires the kernel boot ID captured at initiation to differ from the
  current boot ID (`BootIdProvider`, `/proc/sys/kernel/random/boot_id`,
  process-start UUID fallback) so physical/reboot proof is needed. See
  [SECURITY_AUDIT.md](SECURITY_AUDIT.md) and ADR-0008.
* **Additional request hardening**: `SecurityProcessor` no longer logs
  `Authorization` headers and attaches the verified token for
  `adminconsole.authentication.renew.route` / `admindashboard...`;
  `DecompressProcessor` caps inflated response size
  (`icap.decompression.max.bytes`, default 32 MiB); `/recorder/results/csv`
  is an admin-console route; `/summary/whitelist/*` moved from public to
  `dashboard.domain.whitelist.*`.
* **Dashboard authorization**: `DashboardAuthorizationProcessor` enforces
  `VERIFY_DEVICE_ID` / `VERIFY_USER_ID` route flags for
  `ADMINDASHBOARD`/dashboard contexts: admin can access all; a device can
  access itself and devices of its operating user. `"me"` resolves to the
  requesting device; JSON-body `deviceId`/`userId` are supported and must
  agree with header/query values; all `dashboard.*` routes with
  `{deviceId}`/`{userId}` placeholders are flagged and guarded by a
  route-metadata test. `DashboardAccessService` adds profile ownership
  (`VERIFY_PROFILE_ID`/`VERIFY_PROFILE_UPDATE`), requesting-device, Tor/SSL
  enabled, parent/child and `DENY_CHILD_ACCESS` checks; global VPN
  status set/delete and total-stats delete moved to `admindashboard.*`.
  Dashboard metadata is narrowed for non-admin contexts: `/api/dashboard/users`
  hides `birthday`; VPN profiles are sanitized (masked credentials,
  description/keep-alive target cleared); `DASHBOARD` VPN status hides
  mapped port/external address/port-forwarding mode; per-profile VPN
  devices/errors are filtered to the requesting device's operating user.
  Accepted remaining risks (global VPN host/names/flags, users list metadata,
  aggregate stats, SSL-whitelist side effect) are listed in
  `SECURITY_AUDIT.md`.
* **HTTPS**: `SSLContextHandler` loads the server keystore
  (`icapserver.jks`) and CA; `SslService` generates/manages the eBlocker CA
  and server certs, and installs aliases for the SSL test endpoints. HTTPS
  on port 3443 is bound once the CA exists and SSL is enabled (verified
  on-device after CA creation/SSL enable via admin API; HSTS present).
* **Keystore secrets**: runtime keystore/truststore passwords come only from
  `/opt/eblocker-icap/keys/keystore-secrets.properties` (0640
  `icapd:proxy`), generated/rekeyed by the package postinst
  `migrate-keystore-secrets`; `KeystoreSecrets` in both Java modules,
  `ConfigurableModule` and `CertificateValidatorApp` require a complete
  secure secrets file and fail with an actionable error instead of using a
  static fallback (ADR-0014). Legacy static values exist only as
  migration-only constants inside the root-run postinst script; local dev
  uses `tools/setup-dev-keystore-secrets.sh`. Fresh install, legacy-JKS
  upgrade and reinstall were verified on disposable Bookworm containers.
* **Tor control**: `TorController` reads the Debian cookie
  (`/run/tor-instances/eblocker/control.authcookie`, group `_tor-eblocker`)
  and authenticates with unquoted `AUTHENTICATE <hex>` on control port 9051;
  verified on the Bookworm test device with an established socket.

### 4.4 Updates and backup/restore

```mermaid
sequenceDiagram
    participant UI as UI
    participant IC as icapserver
    participant SR as ScriptRunnerUnix
    participant SW as script_wrapper (root)
    participant SH as update scripts / apt
    participant SD as eblocker-updater.service

    UI->>IC: POST /api/adminconsole/updates/status (check/download/install)
    IC->>IC: DebianUpdater (pins/unpins eblocker-lists by license)
    IC->>SR: runScript(updates-start / updates-check / updates-download-start)
    SR->>SW: script_wrapper <command> args...
    SW->>SH: /opt/eblocker-icap/scripts/<command>
    SH->>SH: updates-check.sh: apt-get update; apt-get --just-print dist-upgrade
    SH->>SD: updates-start triggers systemd unit
    SD->>SD: install-eblocker-updates.sh: apt-get update + dist-upgrade
    SD-->>UI: status polled via updates-running-info / updates-running
    SD->>SD: OnSuccess: eblocker-reboot.service (if reboot pending/required)
    SD->>SD: quiet wait + drain + systemctl reboot
    Note over SD: Failure: recovery via dpkg --configure -a and reboot
```

**[verified]**

* **Update orchestration**: `DebianUpdater` invokes scripts through
  `ScriptRunnerUnix` → `/opt/eblocker-network/bin/script_wrapper`:
  `updates-start`, `updates-running`, `updates-download-start`,
  `updates-download-running`, `updates-check`, `updates-running-info`,
  `updates-failed`, `updates-recovery-start`, `updates-recovery-running`,
  `pin-eblocker-lists`, `unpin-eblocker-lists`. The wrapper command names are
  in `configuration.properties`.
* **apt install**: `install-eblocker-updates.sh` uses
  `apt-get -y update`, pre-downloads packages, refuses updates that would
  remove `eblocker-icapserver` or `eblocker-ui`, and (only if present) chowns
  `/opt/eblocker-icap/keys/license.{cert,key}` to `_apt` for cloud opt-in
  `https://apt.eblocker.org`. Default local mode needs no license files;
  dev/test updates use the self-hosted signed APT repository
  (`tools/apt-server/`, `http://10.0.2.2:18090/eblocker`). During installation
  maintainer scripts stage restarts; afterwards `install-eblocker-updates.sh`
  classifies reboot need, drains/restarts staged services once or records a
  coalesced pending reboot, followed by `sync` and the gated
  `eblocker-reboot.service` trigger.
* **Automatic updates**: `AutomaticUpdater` checks a configured time window
  (`update.automatic.config` default 02:30–04:30) and triggers update checks;
  in local license mode it allows automatic updates without the `AUP` feature
  and skips `RegistrationService.checkAndExecuteUpgrade` (cloud upgrade).
* **Configuration backup**: `ConfigurationBackupService` (singleton)
  exports a v7 JAR (`eblocker-config.eblcfg`) with manifest
  `BackupAttributes` (version 7, schema version, signed/password-required)
  and `Backup-Auth-*`/`Backup-Encryption-*` metadata; providers in
  `http/backup/*BackupProvider` cover HTTPS keys, app modules, users,
  blockers, Tor config, OpenVPN server/client, registration, DNS, general
  settings and network (including IPv6 `routerAdvertisementsEnabled`).
  Archive authentication is HMAC-SHA256 with PBKDF2-HmacSHA256/random salt and
  domain-separated keys; private provider values are encrypted per value with
  AES-256-GCM (`BackupCryptoService`). v6 archives remain readable; legacy
  v1–v5 need `allowUnsigned=true`. Normal imports restore network settings
  through `NetworkStateMachine.updateConfiguration` (not skipped).
  `RegistrationBackupProvider` records `localLicense`/
  `registrationBackedUp` and warns when only a local entitlement or no
  registration credentials are exported; `GeneralSettingsBackupProvider`
  marks imports that revoke all tokens (`sessionInvalidated=true`). See
  [DATA_FLOW.md](DATA_FLOW.md), [VM_BACKUP_SECURITY_FIXES.md](VM_BACKUP_SECURITY_FIXES.md)
  and ADR-0015/0017.
* **USB restore at boot**: `eblocker-usb-detect@` + `eblocker-usb-mount`
  mount a vfat/exfat partition at `/opt/eblocker-icap/mnt`;
  `eblocker-network-config-import.service` and
  `RestoreFromBackupService` read network + locale settings before Redis is
  needed (`RestoreBackupReader`), then the UI prompts for the backup password
  to import the rest. The backend tracks `importCompleted`/warnings in
  `RestoreFromBackupService` and exposes them via
  `/api/adminconsole/restore/status`; after session invalidation the UI
  re-logs in and returns to the completion step. The Firefox CA/renewal
  certificate download endpoints return 404 instead of 500 when the
  respective CA is absent. `eblocker-reset.sh` handles
  `eblocker-factory-reset.txt`, `eblocker-update-recovery.txt`, and writes
  `eblocker-status.html`.
* **Factory reset**: `factory_reset_start` launches `factory_reset` in the
  background; it resets network interfaces, clears Redis, `/var/log`, keys,
  registration, filters, Squid ACLs/ssl_db, cert caches, eBlocker Mobile
  data, and powers off. The REST reset is gated server-side: a complete
  export records a SHA-256 archive digest and a deterministic configuration
  fingerprint (volatile device fields `lastSeen`/`isOnline`/`isCurrentDevice`
  excluded); `/api/adminconsole/factoryreset/verify` requires the uploaded
  export plus mandatory password, checks completeness/decryption/digest/
  fingerprint and issues a 5-minute one-time token, and
  `/api/adminconsole/factoryreset` consumes the token after re-checking the
  fingerprint. `SquidConfigController` suppresses Squid reload triggers until
  the first prepared config is written.

### 4.5 Registration and license flow

**Default local license mode (`registration.cloud.enabled=false`):**
`LocalLicenseService` (priority 10 after `ProductInfoService`) and
`DeviceRegistrationControllerImpl` provision a `NEW` device locally to
`OK_UNREGISTERED` + `ProductInfo` `FAMLFT` (`WOL, BAS, PRO, FAM`),
`setupRequired=false`, default name `My eBlocker`; no
`DeviceRegistrationClient`/cloud/TOS/license-server call is made and
`license.{cert,key}` are not required or created. The cloud sequence below is
used only with explicit `registration.cloud.enabled=true` (ADR-0016).

```mermaid
sequenceDiagram
    participant UI as Activation UI
    participant DR as DeviceRegistrationController
    participant DP as DeviceRegistrationProperties
    participant CL as DeviceRegistrationClient
    participant B as my/api.eblocker.org
    participant R as Redis

    UI->>DR: POST /api/adminconsole/registration (email, license key, device name, TOS version)
    DR->>DP: generateRequest(...) with device CSR/key
    DP->>CL: register(request)
    CL->>B: HTTPS POST my.eblocker.org/api/register (client cert once registered)
    B-->>CL: registration response / needsConfirmation / confirmation message keys
    CL-->>DR: DeviceRegistrationResponse
    DR->>DP: processResponse (store registration.properties, license cert/key)
    DR->>R: save ProductInfo:0, customer info
    DR-->>UI: DeviceRegistrationInfo (features, license state, promo)
    Note over DR,B: TOS via my.eblocker.org/api/tos;<br/>product/upgrade/upsell/mobile/DynDNS via api.eblocker.org
```

**[verified]**

* **Activation (cloud opt-in)**: In local mode
  `DeviceRegistrationControllerImpl.register` directly activates the local
  `FAMLFT` license without availability guard/cloud. In cloud opt-in mode it
  accepts email, device name, license key, serial number, confirmation and TOS
  version; waits for `RegistrationServiceAvailabilityCheck` if the license
  server is reachable; supports a fallback license
  (`registration.fallback.product.* = FAMLFT / eBlocker Family Lifetime (Cube)`)
  only when the registration service is determined to be unreachable. In
  local mode `LocalLicenseService` auto-provisions fresh/reset devices.
* **PKI**: `DeviceRegistrationProperties` creates its own device key and
  CSR, stores registration state and credentials in
  `/opt/eblocker-icap/registration/registration.properties`, the license
  key/cert under `/opt/eblocker-icap/keys/`, and uses the embedded JKS
  truststore (`registration.truststore.resource`, default `prod-ca`) for
  license-server TLS; device-authenticated calls use the device certificate
  and key from the registration properties.
* **Client endpoints** (`DeviceRegistrationClient`):
  * `baseurl.my = https://my.eblocker.org`: `/api/register`,
    `/api/tos`, `/api/register/{deviceId}/product`
  * `baseurl.api = https://api.eblocker.org`: `/api/device`,
    `/api/device/{deviceId}/upgrade`,
    `/api/device/{deviceId}/upsellInfo/{feature}`,
    `/api/mobile/tests`, `/api/mobile/dns`,
    `/api/dyndns/ip/{deviceId}`
  * `baseurl.apt = https://apt.eblocker.org`: `/check` for license
    certificate state via `curl` with client cert/key.
* **Availability check**: only while `RegistrationState.NEW`; calls
  `getTosContainer`; on failure pings configured targets and HTTP-fetches
  configured targets (see [DATA_FLOW.md](DATA_FLOW.md)) before assuming
  the license service has ceased operation. Scheduled rechecks back off up
  to 2^10 minutes.
* **Features/licensing**: `ProductInfoService` stores `ProductInfo:0` in
  Redis; `@RequireFeature` on transaction processors gates features such as
  `FAM`, `PRO`, `BAS`; `ProductMigrationService` downgrades features on
  license reset; `eBlockerListHandling` pins/unpins the `eblocker-lists`
  apt package depending on the `PRO` feature.

## 5. Data stores

| Store | Location / key | Contents | Evidence |
| --- | --- | --- | --- |
| Redis | `localhost:6379`; `dump.rdb` under `redis.snapshot.directory` (`/var/lib/redis`) | Devices (`device:<MAC>` hash), users (`UserModule:<id>`), profiles (`UserProfileModule:<id>`), app modules (`AppModuleDetails:<id>`), filter configs, `consolePassword`, `version` schema key, `ProductInfo:0`, `DnsServerConfig`, `EblockerDnsServerState`, DNS/filter stats, events, message containers, OpenVPN profiles/state, Tor config, DynDNS config, sessions/pages, etc. | `JedisDataSource.java`, `JedisDnsDataSource.java`, `JedisEventDataSource.java`, `JedisFilterStatisticsDataSource.java`, `JedisDomainRecordingDataSource.java`, `docs` in `eblocker-docs/DataModel.md` |
| Redis backups | `dump.rdb.<n>` in snapshot dir; `redis.backup.period=60`, `redis.backup.max=5` | Rotated copies of `dump.rdb`, validated with `redis-check-rdb`; restored automatically if dump is corrupt. | `RedisBackupService.java`, scripts `redis-backup`, `redis-check` |
| MapDB 3.1.0 filter stats | `/var/cache/eblocker-icap/stats.db` | Domain-based filter statistics (`filter.stats.domains.*`). MapDB 1 files are not migrated; first start recreates an empty DB (statistics reset once). | `configuration.properties`, `BlockedDomainStatisticsDatabaseLoader` |
| Pattern filter caches | `/opt/eblocker-icap/conf/filter/*.json.enc` | Encrypted/cached filter stores for pattern blocker. | `configuration.properties`, `FilterManager` |
| Domain blacklist cache | `/var/cache/eblocker-icap/domainblacklist/{index.json,lists/,profiles/}` | Compiled filter files and metadata indexed by `DomainBlacklistService`. | `configuration.properties`, `DomainBlacklistService` |
| Lists package | `/opt/eblocker-lists/lists/` | `appModules.json`, `parentalcontrol-filter.json`, `parentalcontrol-search-engines.json`, `malware-urls.json`, `malware-ip-ports.json`, `malware-ip6-ports.json`, `intermediate.pem`, compiled domain filters; scriptlets in `/opt/eblocker-lists/scriptlets`. | `configuration.properties`, `eblocker-lists/README.md` |
| Configuration | Packaged `configuration.properties` in the JAR, overlaid by `localConfiguration.path` (`/opt/eblocker-icap/conf/configuration.properties`); `/etc/eblocker-device.properties` | Runtime defaults/overrides; device info (CPU/memory/serial). | `ConfigurableModule.java`, `configuration.properties` |
| Registration & keys | `/opt/eblocker-icap/registration/registration.properties`; `/opt/eblocker-icap/keys/{systemkey.properties,jwt-signing.key,keystore-secrets.properties,license.key,license.cert,ssl/,mobile/}` | Device identity, license, eBlocker CA/server certs, mobile OpenVPN CA/client certs, local system key. | `configuration.properties`, `DeviceRegistrationProperties`, `common/openvpn/server/OpenVpnCa.java` |
| Network state | `/opt/eblocker-icap/network/*`; `/etc/squid/*` ACL files; `/etc/openvpn/*` | Generated `squid-eblocker.conf`, ACL files (`disabledclients`, `sslclients`, `torclients`, `ssldomainwhitelist`, `xforward.*`), `interfaces`, `resolv.conf`, `dhcpd.conf`, `firewall*.conf`, OpenVPN profiles/keys. | `configuration.properties`, `SquidConfigController` |
| Configuration backup | `/opt/eblocker-icap/mnt/eblocker-config.eblcfg` on USB or downloaded JAR v5 | Network/general settings, users, blockers, app modules, Tor, OpenVPN client/server, registration, DNS, HTTPS keys (password-protected). | `ConfigurationBackupService.java`, `RestoreFromBackupService.java` |
| Logs / runtime | `/var/log/eblocker/*`, `/var/log/eblocker-updater/*` (root-only `0700` updater/reboot/recovery logs), `/var/log/squid/cache.log`, `/var/log/certvalidator/*`, `/var/log/openvpn.log`, `/var/log/sysstat`, journal; `/opt/eblocker-icap/tmp` | Diagnostics, audit and application logs, recordings, diagnostics zip. | `log4j2` configs, `diagnostics-report`, `RUNBOOK.md` |

Schema migrations: `org.eblocker.server.common.data.migrations` currently
registers migrations `SchemaMigrationVersion1` through
`SchemaMigrationVersion48` (sequential chain from empty DB to version 48);
migrations run at startup in `openDatabaseConnection()` before services are
started, and JSON/Hash entities are converted from older shapes on the way.

## 6. External root scripts (`script_wrapper`)

The backend runs as user `icapd` and never runs privileged commands directly.
`ScriptRunnerUnix` wraps every command as:

```text
/opt/eblocker-network/bin/script_wrapper <command-name> [args...]
```

The wrapper is an external root-owned setuid/sudo helper (implementation
lives in the ecosystem/packaging, not in this repo) that dispatches to
scripts in `/opt/eblocker-icap/scripts/`. In development a stub or the
`eblocker-environment-simulator` replaces it.

**[verified]** command names mapped in `configuration.properties` and
scripts in `eblocker-icapserver/src/main/package/scripts/` include:

* **Network/firewall**: `apply_network_configuration`,
  `apply_firewall_configuration`, `enable_ip6`, `ipset-check-support`,
  `ipset-restore`, `dhcp_discovery`, `dhcpd-enable`, `dhcpd-disable`,
  `dhcpd-apply-config`, `network_alias_add`, `network_alias_remove`,
  `ip-monitor`, `get_gateway`, `dump_iptables_rules`,
  `iproute2_rttables_reconfigure`, `vpn_policy_reconfigure`.
* **Squid/certificates**: `squid_reconfigure`, `clear_certificate_cache`.
* **Tor/VPN/OpenVPN**: `openvpn_start`, `openvpn_killall`,
  `openvpn_setclientroute`, `openvpn_setclientroute_ip6`,
  `openvpn_clearclientroute`, `openvpn-server-control`,
  `openvpn_up`, `openvpn_down`, `openvpn_shutdown`, `openvpn_learn.sh`,
  `openvpn_server_up.sh`, `openvpn_server_down.sh`.
* **Updates/backup/reset**: `updates-*`, `pin-eblocker-lists`,
  `unpin-eblocker-lists`, `redis-service`, `redis-backup`, `redis-check`,
  `redis-dependent-services-restart`, `mountpoint_wait`,
  `mountpoint_unmount`, `list-block-devices`, `factory_reset_start`,
  `write_startup_status_file`, `prepare-shutdown`, `shutdown`, `reboot`.
* **Time/LED/recording/diagnostics**: `set_timezone`, `led_controller`,
  `recording_start`, `recording_status`, `recording_stop`,
  `processing-script.sh`, `diagnostics-report`, `ping`, `kill-process`.

`ScriptRunnerUnix.stopScript` kills a running script via
`script_wrapper kill-process <pid>`. Argument construction is in
`ScriptRunnerUnix.java`; the wrapper's validation/allowed-command policy is
**[to verify]** outside this repo.

## 7. External services and egress

The backend and UI contact external services for registration, license
checks, updates, diagnoses, connection tests, and optional user features
(Tor/OpenVPN, user-defined filter lists, DNS resolvers). Full inventory,
including data sent and code references: [DATA_FLOW.md](DATA_FLOW.md).

Summary of always/potentially contacted endpoints **[verified in code]**:

* `https://my.eblocker.org` (`/api/register`, `/api/tos`, product info)
* `https://api.eblocker.org` (`/api/device`, upgrade, upsell, mobile
  checks, DynDNS IP update)
* `https://apt.eblocker.org` (apt packages and license cert check)
* `controlbar.eblocker.org` (DNS alias/control bar host; fallback IP
  `139.59.206.208`)
* `setup.eblocker.org` (redirected locally for setup; connection tests)
* `eblocker.org`, `ipv4.eblocker.org`, `ipv6.eblocker.org`,
  `dnscheck.eblocker.org`, `ads.domainblockercheck.eblocker.org`,
  `tracker.domainblockercheck.eblocker.org` (doctor probes and connection
  tests)
* `www.google.com`, `www.youtube.com`, `www.facebook.com`,
  `www.baidu.com`, `en.wikipedia.org`, `www.yahoo.com`, `www.amazon.com`
  and ping targets `8.8.8.8`, `8.8.4.4`, `www.microsoft.com`, `1.1.1.1`,
  `1.0.0.1`, `208.67.222.222`, `208.67.220.220` (availability check while
  unregistered)
* Default upstream DNS `1.1.1.1`, `9.9.9.9` (custom resolver default);
  DHCP/Tor/VPN resolvers as configured
* Tor network (when enabled) and user-configured OpenVPN providers
* CA OCSP/CRL responders contacted by `certificate-validator`
* User-defined blocker/filter list URLs (via `UpdateTask`) and list
  downloads during `eblocker-lists` package builds (outside appliance
  runtime)

## 8. Verified vs. to-verify summary

**Verified from this checkout**

* Maven modules, parent POM (JDK 21 toolchain, Java 17 bytecode target,
  `java.release=17`), jdeb 1.15, Node 24.24.0 frontend build target, Maven
  Wrapper files, `settings.xml.example`, and updated CI workflows (Verify
  path, release/attestation, CodeQL, dependency review, OSV, Dependabot).
* Local runs (4.7.0 release preparation, 2027-01-02; base main `ee5e71ae`;
  version bump `4.6.14` → `4.7.0`; published snapshot remains `v4.6.14`; no
  new 4.7.0 VM/RPi images, latest VM 4.6.4, latest RPi 4.6.8): backend
  **4682 icapserver tests** (0 failures/errors, 7 skipped) + 86
  certificate-validator + baseconfig 0, UI **105 files / 1382 tests**,
  typecheck + five SPAs, Go license-server and CoreDNS Go tests (6 packages),
  CI shell/helper suites incl. `test-dhcp-log-hardening` 33 PASS, config
  reference 457 keys, VM106 follow-up live QA PASS with exact released 4.6.14
  baseline restored. Evidence:
  `/var/lib/eblocker-vm/evidence/4.7.0/prep/`,
  `/var/lib/eblocker-vm/evidence/qa-followups-final-vm106/REPORT.md`.
* Local runs (4.6.14 final hotfix release, published snapshot; tag `v4.6.14`
  object `55d1fb47…` → merge `f033ec54`, Release ID `505269868`, 42 assets,
  249,449,142 B, `SHA256SUMS` `cd181d67…ea1b`, `Release packages` run
  `52953828081` success Attempt 1 12m06s, APT sync 505 checks OK attempt 1 in
  19 s, VM106 **65/65 PASS, 0 FAIL** incl. DEFECT-1 fix proof and 4.6.13
  feature sanity; final boot `b51eee1f-3275-4db4-bfb5-7b26053d8b4f`, Corefile
  unchanged `a4bf2a48…eb0c`, dpkg-list SHA `e9ed2a7f…5542`, both shadow root
  fields `!`, 0 failed units, 0 App/Journal ERROR; prep PR #79
  `e655ffe0`/merge `f033ec54`, PR Verify `52950937247` success, main Verify
  `52952316092` Attempt 1; PR #78 PR Verify `52948492753` success 4m31s,
  main Verify `52949209945` success 5m09s): backend **3251
  icapserver tests** (0 failures/errors, 7 skipped; +4 from
  `DeviceExportHttpIntegrationTest`, including CSV/TSV/XLSX over the real
  HTTP server), 86 certificate-validator tests, baseconfig 0 tests, UI **760
  Vitest tests in 60 files**, typecheck/five SPAs PASS, Go license-server 129
  PASS lines/`go vet`, CoreDNS Go tests 6 packages, CI release-assets 7/7,
  developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid
  boot-race 8/8, QUIC unit 6/6, helper tests 8/8 + 8/8, shellcheck 0,
  config-reference 426 keys, markdown 74 files/313 links/0 missing; no new
  4.6.14 VM/RPi images (latest VM 4.6.4, latest RPi 4.6.8; Pi off). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md`.
* Local runs (4.6.13 final release, historical for 4.6.14; tag `v4.6.13`
  object `d7849c74…` → merge `1b4644b5`, Release ID `505189937`, 42 assets,
  249,468,388 B, `SHA256SUMS` `52c01c57…5678`, `Release packages` run
  `52942846949` success Attempt 1 12m15s, APT sync 505 checks OK attempt 1 in
  20 s, VM106 **61/65 PASS** with 4 FAIL = DEFECT-1 device export fixed in
  4.6.14; prep PR #75 `f70bae49`/`cf9a7265`/merge `6b5f30fa`, PR Verify
  `52937937174`, main Verify `52939496082` Attempt 1; PR #76 `ad4d12b4`/merge
  `1b4644b5`, PR Verify `52941302853`, main Verify `52941985537` Attempt 1):
  backend **3247 icapserver tests** (0 failures/errors, 7 skipped) + 86
  certificate-validator tests + baseconfig 0 tests, UI **760 Vitest tests in
  60 files**, typecheck/five SPAs PASS, Go license-server `go test ./...`/`go
  vet ./...` PASS (129 PASS lines), CoreDNS Go tests 6 packages PASS, CI
  release-assets 7/7, developer-scripts 35/35, security-hardening 9/9,
  CoreDNS 4/4, Squid boot-race 8/8, QUIC unit 6/6, helper tests 8/8 + 8/8,
  shellcheck 0 warnings, config-reference 426 keys, markdown 313 links/0
  missing; no new 4.6.13 VM/RPi images (latest VM 4.6.4, latest RPi 4.6.8;
  Pi off/not on site). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913,release-apt,vm106-final,docs-final}/REPORT.md`.
* Local runs (4.6.12 final release, historical; superseded by 4.6.13/4.6.14): backend **3176 icapserver tests** (0
  failures/errors, 7 skipped; incl. `DeveloperBootGuardPackagingTest` 4
  tests), 86 certificate-validator tests, baseconfig 0 tests, UI **695
  Vitest tests in 52 files**, typecheck/five SPAs PASS, Go license-server
  `go test ./...`/`go vet ./...` PASS (129 PASS lines), CI release-assets
  7/7, developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid
  boot-race 8/8, QUIC unit 6/6, helper tests 8/8 + 8/8, shellcheck 0
  warnings, config-reference 426 keys, markdown links 0 missing; final
  VM106 live verification with released 4.6.12 packages **63/63 PASS**
  (Before-Baseline & APT Upgrade/Reboot 13/13, Default Posture & License
  Domain 8/8, Tamper Test Inactive 3/3, Fail-Closed Token Cases 4/4, Active
  Positive Test & Deactivation Hash Removal 7/7, UI 4.6.12 11/11, Functional
  Regression 9/9, Final Cleanup & Verification 8/8; final boot
  `60f5994d-3be9-4197-9e06-677876d2e38d`, 0 failed units, 10 core services
  `NRestarts=0`, 0 App/Journal ERROR; defects none; prep guard dev-build
  VM106 live 33/33 with exact rollback to 4.6.11); release `v4.6.12` (tag
  object `5f4749ae…` → merge `e475fbdb`, Release ID `505019748`, 42 assets,
  canonical 41/41 OK), APT sync 505 checks OK, 41/41 byte-identical, attempt
  1 in 19 s; HaGeZi mirror hotfix PR #66 and lists cleanup PR #68 included;
  **no new 4.6.12 VM/RPi images** (latest VM 4.6.4, latest RPi 4.6.8; Pi
  off/not on site). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-hotfix/hagezi,release-apt,vm106-final,docs-final}/REPORT.md`
  and `/var/lib/eblocker-vm/evidence/lists-release-cleanup/REPORT.md`.
* Local runs (4.6.11 final, historical; superseded by 4.6.12/4.6.13/4.6.14): backend 3172 icapserver tests (0
  failures/errors, 7 skipped; +144 vs 4.6.10 from 13 Developer-Mode test
  classes), 86 certificate-validator tests, baseconfig 0 tests, UI **695
  Vitest tests in 52 files**, typecheck/five SPAs PASS, Go license-server
  `go test ./...`/`go vet ./...` PASS (129 PASS lines = 44 top-level + 85
  subtests), CI release-assets 6/6, developer-scripts 24/24,
  security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC unit 6/6,
  helper tests 8/8 + 8/8; final VM106 live verification with released 4.6.11
  packages **72/72 PASS** (Upgrade & Baseline 17/17, Default Posture &
  License Domain 8/8, Developer Mode 16/16, UI 4.6.11 11/11, Functional
  Regression 9/9, Final Cleanup 11/11; final boot
  `1f1c2e60-7f48-4ef8-991d-e4e30c7ff6c0`, 0 failed units, 10 core services
  `NRestarts=0`, 0 App/Journal ERROR; 4 transient Squid journal ERROR during
  regression mode toggling, non-blocking); APT sync **505 checks OK**, 41/41
  byte-identical, attempt 1 in 19 s; release `v4.6.11` (tag object
  `494d79df…` → merge `204299e7`, Release ID `504918617`, 42 assets,
  canonical 41/41 OK); **no new 4.6.11 VM/RPi images** (latest VM 4.6.4,
  latest RPi 4.6.8; Pi off/not on site); 4.6.12 boot-time guard merged on
  main (PR #62, merge `750bec2c`, commit `3548c364`;
  `DeveloperBootGuardPackagingTest` 4 tests, 3176 icapserver tests, now part
  of the 4.6.12 release above with VM106 final 63/63).
* Local runs (4.6.10 final, historical): backend **3028 icapserver tests**
  (0 failures/errors, 7 skipped) + **86 certificate-validator**, UI **608
  Vitest tests in 48 files**, typecheck/five SPAs PASS, Go PASS/build/race/
  vet (CoreDNS 5 packages incl. Unbound hiding test, TLS-forwarder, QUIC
  proxy), including new `SecurityHardeningPackagingTest`,
  `tests/ci/test-security-hardening.sh`, TCP/53 firewall JUnit/golden tests
  and the Go TCP filtered-view integration test; VM106 dev evidence: hardening
  retest **140/140** (after H1–H3 fix `11a81e2d`) and OpenSSH 10.7p2
  **41/41**, rollback to 4.6.9/10.6p2 PASS; final VM106 live verification
  with released 4.6.10 packages **285/285 PASS** + 20/20 read-only final
  check (8 version upgrades + 1 same-version Squid reinstall, 3 reboots, 0
  failed units, 10 core services `NRestarts=0`, no sshd, baseline
  16/18/8/19/14/7, 0 app/journal ERROR in the final boot); APT sync
  **505 checks OK**, 41/41 byte-identical. 4.6.9 final (historical;
  VM106 final 245/245 PASS + 15/15 check): backend
  3016 icapserver tests (0 failures/errors, 7 skipped) + 86
  certificate-validator, UI 608 Vitest tests in 48 files,
  `npm audit` 0 findings,
  Playwright smoke/E2E 21/21 tests against the test device and final main VM,
  v6-stage live backup-security clone 65/65 API + 37/37 UI checks and final
  cloud-free local-license/v7/F4/APT clone checks (v7/F4 63/63 API + 15/15
  v7 UI, local-license UI 18/18 EN + 18/18 DE, APT client upgrade/hash,
  E2E 21/21 + focused main-VM UI 18/18), final four `.deb`s built
  (`4.1.2.20261218170058`, class major 61, control Version == filename
  version), installed/upgraded/reinstalled on Debian Bookworm (fresh install,
  simulated legacy-JKS upgrade, reinstall, main-VM and clone APT upgrade),
  including an ARP-created test device, local/fallback license with
  authenticated admin pages, HTTPS enablement, token revocation and Tor
  control connection (see `docs/ON_DEVICE_VERIFICATION.md`,
  `docs/LOCAL_LICENSE.md`, `docs/APT_SERVER.md`, ADR-0016).
* Ports from `configuration.properties`, certificate-validator properties,
  Squid config templates, systemd units and scripts listed above.
* Startup order, Guice module wiring, JWT/AppContext/route flow, Redis data
  access and migration chain, backup providers, update orchestration
  scripts, registration endpoints and data fields, diagnostics bundle
  contents, egress URLs listed in `DATA_FLOW.md`.
* `keys` 0750 `icapd:proxy`, `keys/ssl` 2750 setgid, `keys/mobile*` 0700,
  secrets 0600; `UMask=0027` (icapserver) / `0077` (certvalidator); boot-gated
  password reset (`BootIdProvider`, `PasswordResetToken.bootId`);
  PBKDF2-SHA256 password hashing with legacy rehash; trusted XFF resolver
  (`http.trusted.proxies`); auth-header log redaction; decompression size
  limit (`icap.decompression.max.bytes`); validator SSRF/redirect/response
  size/cache-key hardening; static `nosniff`/`X-Frame-Options` headers.
  Corresponding unit tests exist in the tree; full backend/UI suites pass
  (see `SECURITY_AUDIT.md`).
* KVM verification VM and disposable labs: real `eblocker-squid` 7.2-2,
  `eblocker-coredns` 0.9-3 and `eblocker-network-tools` 2.4.4; real Squid
  reading CA key/cert via the 2750 setgid directory and ssl_bump;
  backup/restore, factory reset, password reset across real reboot, PBKDF2 on
  throttled 1-vCPU clones (F1/F2/F7 fixed); TAP/bridge router UPnP lab with
  emulated IGD and real ARP client (delete/listener fixes); visual/iframe/
  first-run browser lab (UI F2/F3/F5 fixed) — see
  [VM_VERIFICATION.md](VM_VERIFICATION.md) §6 and the `VM_*` documents.

**To verify (external or concurrent work)**

* General CoreDNS plugin internals beyond local zones and DNS block response
  details (`subprojects/eblocker-coredns` is in-tree; local-zones plugin
  chain verified by unit/integration tests and VM106 live evidence).
* `eblocker-squid` fork patch set and Debian packaging details (separate
  repository; real binary/interception verified on the VM).
* `script_wrapper` implementation and allowed-command policy (ecosystem
  tooling).
* `eblocker-led` port 9000 protocol; `eblocker-network-tools` process
  details.
* GitHub Actions workflow runs, real cloud registration/licensing, real
  hardware router/MiniUPnPd (emulated IGD lab only), real low-end/ARM
  appliance performance, production filter lists, and the residual lifecycle/
  backup findings F3–F6 plus UI mobile polish F6 — see
  [SECURITY_AUDIT.md](SECURITY_AUDIT.md) for status markers.
