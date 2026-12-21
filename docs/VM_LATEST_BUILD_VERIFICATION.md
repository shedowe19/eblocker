# eBlocker VM Latest Build Verification (`4.3.1.20261221225203`)

Date: 2026-12-22. This document summarizes the final release `v4.3.1` VM image
build `4.3.1.20261221225203` (main checkout `99da5539`), its artifacts, the
4.3.1 changes since the superseded 4.3.0 VM build `4.3.0.20261221195124`, and
the fresh-overlay verification result (**PASS**, evidence under
`/var/lib/eblocker-vm/evidence/4.3.1/vm-image-final/`).

## Build and artifacts

| Item | Value |
| --- | --- |
| Main/backend/UI packages | `4.3.1.20261221225203` (icapserver, ui, baseconfig, certificate-validator, `all`) |
| Lists package | `eblocker-lists 3.1.0~daily+20261221173314` (`all`) |
| Native/external packages | `eblocker-coredns 0.9-7` (amd64+arm64), `eblocker-network-tools 2.4.4` (amd64+arm64), `eblocker-squid`/`eblocker-squid-common 7.2-2` — 12 release `.deb` assets + `SHA256SUMS` |
| New VM dependencies | `unbound 1.17.1-2+deb12u4`, `unbound-anchor 1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1` |
| Git checkout | `main` at `99da5539`; no push performed |
| APT repository | Signed multiarch repository `https://10.0.17.138/eblocker`: `binary-amd64` and `binary-arm64` with 9 packages each (`Architectures: amd64 arm64`), app version `4.3.1.20261221225203`, CoreDNS `0.9-7`, lists `20261221173314`; `gpgv` OK (RSA key `28196AD226A85F18512B06D26C9CD2931A932182`), 12 local/pool files byte-identical, local-CA and ZeroSSL endpoints (`apt-eblocker.clawsucht.eu`, LAN and public) HTTP 200 `verify=0` |
| VM image (qcow2) | `eblocker-vm-4.3.1.20261221225203-amd64.qcow2`, 1,309,278,208 B (1.22 GiB), SHA-256 `9974ab0150a6d61b3731d87b3afdabe1f1a275a15635f1607624a25ac57231ec` |
| VM image (VDI) | `eblocker-vm-4.3.1.20261221225203-amd64.vdi`, 3,056,636,416 B (2.85 GiB), SHA-256 `5ca60decfb7ba794029f99ca99836d57f6291f3bdf769f57075b780f5cb503b3` |
| VM image (VMDK) | `eblocker-vm-4.3.1.20261221225203-amd64.vmdk`, 1,275,387,392 B (1.19 GiB), SHA-256 `f5acfbe6f495e301f325ca81f4a5712aa1ef9a4c50ec21348adde955419d3306` |
| RPi images | maintained separately (see [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md)); no RPi image was built or modified in this VM-image task (the lead-managed RPi 4.3.1.20261221225203 copy in the context folder was preserved) |

Artifact checks: `sha256sum -c SHA256SUMS` and `qemu-img check` pass for all
three VM formats; 9 GiB virtual disk (`9663676416` bytes), standalone images
with no backing file. Artifacts are in `/var/lib/eblocker-vm/images/`;
`artifacts/README.md` and `artifacts/SHA256SUMS` list the current release
artifacts. The superseded VM build `4.3.0.20261221195124`
(`qcow2`/`vdi`/`vmdk` + chat-context qcow2 copy) was removed after the final
build passed verification; the previous `4.2.0.20261221103325` VM artifacts
(`qcow2`/`vdi`/`vmdk`) and its context qcow2 copy are retained (not deleted;
hashes in `artifacts/README.md` and
`/var/lib/eblocker-vm/evidence/4.3.1/vm-image-final/build/pre-image-hashes.txt`).
The context folder holds the new final 4.3.1 qcow2, the retained 4.2.0 qcow2,
the RPi 4.2.0 image, the lead-managed RPi 4.3.1.20261221225203 image and a
matching 4-line `SHA256SUMS` (`sha256sum -c` OK).

Verification evidence:

- Fresh overlay (PASS, final build `4.3.1.20261221225203`):
  `/var/lib/eblocker-vm/evidence/4.3.1/vm-image-final/REPORT.md`
- Build logs and serial log:
  `/var/lib/eblocker-vm/evidence/4.3.1/vm-image-final/build/vm-build.log`,
  `vm-build-serial.log`
- APT repository/TLS/artifact checks:
  `/var/lib/eblocker-vm/evidence/4.3.1/vm-image-final/logs/00-pre-build-checks.log`,
  `01-artifacts-check.log`, `43-cleanup-images.log`

## Changes included since the superseded 4.3.0 VM build `4.3.0.20261221195124`

* **CoreDNS 0.9-7 DoH/DoT bypass protection (commit `140eb68a`):**
  client-facing `template ANY ANY` NXDOMAIN blocks for Mozilla's DoH canary
  `use-application-dns.net` and a curated list of 26 dedicated DoH/DoT
  provider hostnames (`cloudflare-dns.com`, `mozilla.cloudflare-dns.com`,
  `chrome.cloudflare-dns.com`, `one.one.one.one`, `dns.google`,
  `dns.google.com`, `dns.quad9.net`, `dns10.quad9.net`, `dns11.quad9.net`,
  `doh.opendns.com`, `dns.nextdns.io`, `doh.dns.sb`, `dot.dns.sb`, `doh.sb`,
  `dot.sb`, `dns.adguard-dns.com`, `dns.adguard.com`,
  `doh.cleanbrowsing.org`, `security-filter-dns.cleanbrowsing.org`,
  `family-filter-dns.cleanbrowsing.org`,
  `adult-filter-dns.cleanbrowsing.org`, `dns.mullvad.net`,
  `doh.mullvad.net`, `doh.dns0.eu`, `dns.dns0.eu`, `dns.comss.one`),
  emitted before the HTTPS/SVCB templates and cache; covers all RR
  types/classes and subdomains. eBlocker's own IP-literal Secure DNS
  upstreams remain unaffected.
* **IPv4/IPv6 port-853 blocking (commit `140eb68a`):** firewall filter table
  `FORWARD` and `INPUT` chains reject client TCP/DoT (853, `REJECT
  --reject-with tcp-reset`) and UDP/DoQ (853, `REJECT`), before the existing
  ACCEPT rules, for both `iptables` and `ip6tables`; `OUTPUT` chains remain
  unfiltered so eBlocker's own Secure DNS DoT/DoH upstreams keep working.
* **Hostname-based DoT/DoH servers (commit `b0288a1e`):** accepted persisted
  formats are DoT `IP|TLS-NAME`, `HOSTNAME|TLS-NAME`, `HOSTNAME` and DoH
  `https://IP/dns-query|TLS-NAME`, `https://HOSTNAME/dns-query|TLS-NAME`,
  `https://HOSTNAME/dns-query` (missing TLS name defaults to the hostname;
  IP without TLS name, wrong path, malformed hosts are rejected with HTTP
  400). CoreDNS emits `tls://HOSTNAME` / `https://HOSTNAME/dns-query` with
  `tls_servername` and adds a bootstrap `resolver` line built from the
  configured plain DNS resolvers.
* **DNS firewall diagnostics / UI (commits `140eb68a`, `bd691171`):**
  `eblocker-ui` 4.3.1 splash/Release-Notes (`eBlockerOS Release 4.3.1`,
  DoH/DoT blocking + DNS diagnostics, CoreDNS 0.9-7, link `v4.3.1`), failed
  dashboard connection-test DNS firewall checks automatically expand three
  causes (cached DNS response, Secure DNS/DoH in browsers, DoT/Private DNS/VPN
  bypass) and the DNS status page shows a bypass hint (UDP/53 redirection,
  port-853 blocking, Firefox canary, Chrome/Edge Secure DNS, eBlocker's own
  upstreams unaffected).
* **Included from 4.3.0 (unchanged):** CoreDNS 0.9-6 `unbound-resolvconf`
  mask/`RESOLVCONF=false`, invalid Secure-DNS HTTP 400, DNSSEC/Unbound/DoT/DoH
  live; ICAP/TLS-forwarder event-loop isolation (32 `icap-transaction-*`
  threads, 12 s body timeout/`maxBodyBytes`, streaming fallback; commit
  `f5c4064d`), UI style/pending/dialog/filter fixes with the self-contained
  `ERR_ICAP_FAILURE` template (SHA-256
  `bee969c31527f3b226afe57f9bd3e4653470b754f88d65fd661ae05ca73a54b8`,
  7,712 B; commit `6ca10243`), blocker mutation timeout 180 s (commit
  `62e3e439`), upstream TLS/HTTP2 forwarder (PR #522), filter engine
  (PRs #517/#518) and domain rule parity (PR #521).

## Fresh overlay verification (PASS, final build `4.3.1.20261221225203`)

Evidence: `/var/lib/eblocker-vm/evidence/4.3.1/vm-image-final/REPORT.md`
(disposable overlay `ui-431fin-20261221`, 4096 MiB RAM, 2 vCPU, base image
read-only, QEMU user-mode networking, base port 26300; overlay/VM stopped and
purged afterwards; base image hash unchanged
`bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`; no
secrets in evidence; VM 106, Tryout VM, test-device container and APT
container were not rebooted or updated; all checks shown here ran on the
disposable overlay).

| Area | Result |
| --- | --- |
| First boot / packages / runtime | **21/21** first-boot checks pre-reboot and **20/20** post-reboot; systemd `running`, **0 failed units**; 407 installed packages; app `4.3.1.20261221225203` (4), `eblocker-lists 3.1.0~daily+20261221173314`, CoreDNS `0.9-7`, Unbound/Unbound-Anchor `1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1`, Squid `7.2-2`, network-tools `2.4.4`; `unbound-resolvconf` **masked/inactive** (`Result=success`, `UnitFileState=masked`), `/etc/default/unbound` = `RESOLVCONF=false`; first-boot keystore unit `active/exited` pre and `inactive/dead` post; root locked, no sshd/cloud-init/netplan/build user, 0 authorized_keys, eth0 DHCP; `/etc/issue` `eBlocker OS 4.3.1.20261221225203`; APT source `https://10.0.17.138/eblocker`, no lab address leaks; Java `-Xmx2000m`/`FORK`/`ExitOnOutOfMemoryError`; only `eblocker-crypto-2.9.8.jar` (SHA-256 `be98ee59…8a59b`); `ipset malware` 22,748; Redis `lists-version=20261221173314`, pub/sub 1/1/1; 0 `failed to load`/missing filter/malware-update/updates-failed/backup/OOM log errors; 0 kernel/icapserver OOM; benign startup `squid_reconfigure` messages only (plus expected 400-request logs from negative Secure-DNS tests) |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, eblocker-lists-version active; listeners 3000/3443, 8080 (Squid), 5300 (CoreDNS), 127.0.0.1:5354 tcp/udp (Unbound), 127.0.0.1:3129 (TLS forwarder), 6379 (Redis); `unbound-checkconf` no errors; root trust anchor `/var/lib/unbound/root.key` 1,247 B; `NRestarts=0`/`ExecMainStatus=0` for icapserver, CoreDNS, Unbound and TLS forwarder |
| Lists / APT | Redis `lists-version=20261221173314` equals package timestamp; UI license/update pages show app `4.3.1`, lists version `2026-12-21-17-33-14`, `No updates available`; `apt-get update` exit 0 pre/post, `Installed == Candidate` and expected versions for app/CoreDNS 0.9-7/lists 20261221173314/Unbound/Squid/network-tools, `dist-upgrade` simulation empty (`0 upgraded, 0 newly installed, 0 to remove and 0 not upgraded`), `squid -k parse` exit 0; host APT repo `gpgv` OK, binary-amd64/arm64 9 packages each, local CA + ZeroSSL endpoints HTTP 200 `verify=0` |
| CoreDNS 0.9-7 NXDOMAIN canary/providers | **PASS** pre/post: Corefile `template ANY ANY use-application-dns.net` and 26-provider `template ANY ANY` block ordered before HTTPS/SVCB templates and `cache 30`; canary NXDOMAIN for A/AAAA/HTTPS/SVCB/TXT/ANY in IN/CH and ANY-class; canary + provider subdomains NXDOMAIN; all 26 curated provider domains NXDOMAIN (empty answers); normal `example.com` A resolves (3 answers, AD=true) and HTTPS/SVCB return NOERROR (not NXDOMAIN) |
| Port-853 firewall rules | **PASS** pre/post: IPv4 `iptables-save -t filter` and IPv6 `ip6tables-save -t filter` contain in `FORWARD` and `INPUT` `-p tcp -m tcp --dport 853 -j REJECT --reject-with tcp-reset` and `-p udp -m udp --dport 853 -j REJECT --reject-with icmp[6]-port-unreachable`, ordered before ACCEPT rules; `OUTPUT` chains contain no port-853 rules (live DoT/DoH upstream tests pass, proving eBlocker's own output is unaffected) |
| UI / API smoke | Navigation **41/41** routes pre/post; functional UI **6/6** pre/post (update check `No updates available`, license EN/DE, devices list, HTTPS status, network settings, controlbar pause/resume); API smoke pass pre/post/final (`projectVersion=4.3.1`, `listsPacketVersion=20261221173314`, setup/localMode + FAMLFT, 14 filterlists, 19 blockers, 5 devices, system parameters amd64, baseline custom DNS); Splash `eBlockerOS Release 4.3.1` EN/DE **names CoreDNS 0.9-7** (no 0.9-6, canary/26 providers/port 853, 3 strong highlights, link `v4.3.1`); no console/HTTP errors |
| UI diagnostics + style | **PASS** pre/post: dashboard function test with failed DNS firewall check (301) automatically expands 3 causes (cached DNS response + clear cache, Secure DNS/DoH in Edge/Chrome/Firefox, DoT/Private DNS/VPN); DNS status page shows bypass hint (`use-application-dns.net`, port 853, Firefox, Secure DNS, upstreams unaffected); filter icon 56×56 px; pending/boot card flush header, padding `0px`, 20×20 px spinner, no overflow; dialog title `21.6px`/margin `0px`/full backdrop/Escape; settings pages 0 errors |
| ERR_ICAP_FAILURE template | Installed `/opt/eblocker-baseconfig/squid-errors/ERR_ICAP_FAILURE` SHA-256 `bee969c31527f3b226afe57f9bd3e4653470b754f88d65fd661ae05ca73a54b8` (7,712 B) = repo source; `%c`/`%D`/`%E`, embedded data-URI logo, `prefers-color-scheme: dark`, new title, no `<script>`/external HTTP; rendered preview desktop/mobile/dark: `.error-card`/`.error-header` present, 0 external requests/errors, no overflow |
| ICAP OPTIONS stability / threads | **300/300** `ICAP/1.0 200 OK` pre and **300/300** post (3 passes × [20 sequential + 80 concurrent across `/request`/`/response` per pass); per-pass pre p95 22.0/9.3/5.2 ms, max ≤ 42.7 ms; post p95 15.8/7.5/4.8 ms, max ≤ 30.9 ms; fastest/min ~0.4 ms); SIGQUIT thread dump: 32 `icap-transaction-*` daemon threads, 0 event-loop threads in TLS-forwarder stack, 0 `RejectedExecutionException`; filter smoke through Squid/ICAP passed pre/post |
| Secure DNS validation + live | **PASS** pre/post: **12/12 invalid configs → HTTP 400** with message and unchanged config (`Encrypted DNS configuration is missing`, `Selected encrypted DNS list is empty`, `Invalid DNSSEC server IP`, `Invalid DoT server IP`, `Invalid DoH URL`, `Invalid DoT server`, `Invalid TLS server name`, `Invalid encrypted DNS server list`, `Unsupported encrypted DNS list strategy`, `Invalid DNSSEC server list`, etc.); plain DNSSEC (`resolver_secure`/Unbound 5354/upstream 5355) `AD=true` + bogus SERVFAIL; DoT IP (`tls://9.9.9.9`, `tls_servername dns.quad9.net`, port 5360) and DoH IP (`https://9.9.9.9/dns-query`, port 5380) `AD=true` + bogus SERVFAIL; `unbound-checkconf` OK; baseline custom DNS `[1.1.1.1, 9.9.9.9]` restored afterwards (Corefile has `resolver_custom`, no `resolver_dot`/`resolver_doh`/5354, cache flush 200) |
| DoT/DoH hostname + bootstrap | **PASS** pre/post: DoT `dns.quad9.net|dns.quad9.net` and `dns.quad9.net`, DoH `https://dns.quad9.net/dns-query` and `https://dns.quad9.net/dns-query|dns.quad9.net` accepted (HTTP 200); Corefile uses `tls://dns.quad9.net` / `https://dns.quad9.net/dns-query`, `tls_servername dns.quad9.net`, and bootstrap `resolver 1.1.1.1 9.9.9.9 10.0.2.3` (plain configured resolvers, no loopback/unspecified); live DNS via bootstrap+Unbound/DoT and bootstrap+Unbound/DoH resolves `example.com` with `AD=true` and returns SERVFAIL for `dnssec-failed.org` |
| TLS forwarder | service active/enabled, loopback `127.0.0.1:3129` only, dispatcher + static amd64/arm64 binaries, unit `Before=squid`, memory limits (`GOMEMLIMIT=128MiB`, `MemoryHigh=192M`, `MemoryMax=256M`), `-fingerprint chrome`; live `X-eBlocker-Forward-URL: https://example.com/` → HTTP 200 with `Example Domain`; invalid URL → HTTP 400 `X-Eblocker-Proxy-Error: 1`; `journalctl -p err` 0 (pre and post) |
| Filter smoke | **15/15** pre and post: M1 OpenPhish HTTP/HTTPS + Threat-Intel HTTP/HTTPS **4/4** (`303 EBLKR_BLOCKED_MALWARE`, OpenPhish host `verification-workflow-center.vercel.app`), example.com HTTP/HTTPS + neverssl HTTP original **3/3**, tracker scripts `ads.js` HTTP/HTTPS and `trackersimulator.org/tracker.js` HTTPS **3/3** `307 about:blank` (`no-store`, length 0), google-analytics analytics surrogate **1/1** 200 JS, #516 HEAD/image-blocked 307 + empty iframe + adsbygoogle surrogate script **4/4**; guest loopback alias removed, no host routes |
| Real reboot / persistence | boot ID `2e87550d-287c-49a8-9de2-0b00ed204df9` → `8bdb2349-102d-4b99-ab16-745257e9df2b`; QGA ready **23.32 s**, relay restart **28.81 s**, HTTP 200 **59.32 s**, HTTPS 200 **105.08 s**, systemd running/0 failed/core complete 2× **105.67 s**; post-reboot FilterManager cache init 22.4 s; packages, lists, ipset 22,748, Redis/PubSub, services/listeners, SSL key hashes/modes (identical pre/post), Corefile templates/canary-provider order (HTTPS/SVCB before cache), DNS baseline and device flags persisted; 0 failed units/OOM/NRestarts; UI/API/style/diagnostics/port853/CoreDNS/secure-DNS/TLS-forwarder/filter smoke/ICAP OPTIONS pass post-reboot; overlay/VM/serial copied and run dir purged |

Notes/limits for this run:

- The first port-853 pre-check flagged the UDP rules as missing because the
  script expected `-j REJECT` without the explicit `--reject-with
  icmp-port-unreachable`/`icmp6-port-unreachable` expansion that
  `iptables-save` prints; the rules themselves were present and correct, the
  check was fixed, both attempts are kept in evidence (`12-port853-pre*`).
- Pattern ads/tracker filters apply to subresources (script/image/iframe):
  top-level `http(s)://telemetry.001-studio.com/` is not blocked as a
  document, while script/image subresources are `307 about:blank`; M1 blocks
  documents with `EBLKR_BLOCKED_MALWARE`.
- Startup `[ERROR]` log lines for `squid_reconfigure` missing prepared
  `squid-eblocker.conf`/`ssldomainwhitelist` are known benign first-boot
  messages; filter/cache/OOM errors are 0.
- Scope not re-run from 4.2: full 4.2 fresh matrix (E2E 21/21, blocked pages
  12/12, SafeRichText, Backup v7, PnP/Pause), destructive update install,
  backup restore, password/factory reset, real LAN/TAP/bridge routing,
  cloud registration, Mobile/VPN/Tor. No RPi image was built or modified in
  this VM-image task; 4.3.1 feature evidence is under
  `/var/lib/eblocker-vm/evidence/4.3.1/` and 4.3.0 evidence remains under
  `/var/lib/eblocker-vm/evidence/4.3.0/`.
