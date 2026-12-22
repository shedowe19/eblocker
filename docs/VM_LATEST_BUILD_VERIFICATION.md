# eBlocker VM Latest Build Verification (`4.3.2.20261222033311`)

Date: 2026-12-22. This document summarizes the final release `v4.3.2` VM image
build `4.3.2.20261222033311` (main checkout `013685ea`, tag `v4.3.2`), its
artifacts, the 4.3.2 changes since the superseded 4.3.1 VM build
`4.3.1.20261221225203`, and the fresh-overlay verification result (**PASS**,
evidence under `/var/lib/eblocker-vm/evidence/4.3.2/vm-image-final/`).

## Build and artifacts

| Item | Value |
| --- | --- |
| Main/backend/UI packages | `4.3.2.20261222033311` (icapserver, ui, baseconfig, certificate-validator, `all`) |
| Lists package | `eblocker-lists 3.1.0~daily+20261222033336` (`all`) |
| Native/external packages | `eblocker-coredns 0.9-7` (amd64+arm64), `eblocker-network-tools 2.4.5` (amd64+arm64), `eblocker-squid`/`eblocker-squid-common 7.2-2` — 12 release `.deb` assets + `SHA256SUMS` |
| New VM dependencies | `unbound 1.17.1-2+deb12u4`, `unbound-anchor 1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1` |
| Git checkout | `main` at `013685ea`; release tag `v4.3.2` on `013685ea`; this VM-image build/verification task made no repo push/tag/image/lab changes |
| Release build note | GitHub Actions `Verify` run `50965371365` built/tested green including 12/12 C parser tests, but test-report upload failed with `Artifact storage quota has been hit`; `Release packages` run `50965373777` hit the same quota at `Upload native packages` and skipped Publish, so the release assets were built/published locally (as for 4.3.1) |
| APT repository | Signed multiarch repository `https://10.0.17.138/eblocker`: `binary-amd64` and `binary-arm64` with 9 packages each (`Architectures: amd64 arm64`), app version `4.3.2.20261222033311`, CoreDNS `0.9-7`, network-tools `2.4.5`, lists `20261222033336`; `gpgv` OK (RSA key `28196AD226A85F18512B06D26C9CD2931A932182`), 12 local/pool files byte-identical, local-CA and ZeroSSL endpoints (`apt-eblocker.clawsucht.eu`, LAN and public) HTTP 200 `verify=0` |
| VM image (qcow2) | `eblocker-vm-4.3.2.20261222033311-amd64.qcow2`, 1,345,847,296 B (1.25 GiB), SHA-256 `66973b779d62d5db78f79d814a53843ef5c83926ae31433723d86bf046f755ac` |
| VM image (VDI) | `eblocker-vm-4.3.2.20261222033311-amd64.vdi`, 3,144,716,800 B (2.93 GiB), SHA-256 `4ada3774035da7b05357e9ce251d54e91d628249e51869e6d9f73cb612390fd9` |
| VM image (VMDK) | `eblocker-vm-4.3.2.20261222033311-amd64.vmdk`, 1,312,660,992 B (1.22 GiB), SHA-256 `056346699e293615be306416710f8e898a56c1cc190934fd1c32753c220db52b` |
| RPi images | maintained separately (see [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md)); current `eblocker-rpi-4.3.2.20261222033311-arm64.img.xz` 1,063,147,576 B SHA-256 `50b81aa5…6c92`, offline/chroot 204/204, Pi 4 live 62/62, 4.3.1+4.2.0 retained (`rpi/SHA256SUMS` 2 lines); no RPi image was built or modified in this VM-image task (the context folder keeps the RPi 4.3.1 and 4.2.0 copies; the RPi 4.3.2 image is only under `/var/lib/eblocker-vm/images/rpi/`) |

Artifact checks: `sha256sum -c SHA256SUMS` and `qemu-img check` pass for all
three VM formats; 9 GiB virtual disk (`9663676416` bytes), standalone images
with no backing file. Artifacts are in `/var/lib/eblocker-vm/images/`;
`artifacts/README.md` and `artifacts/SHA256SUMS` list the current release
artifacts. The superseded VM build `4.3.1.20261221225203`
(`qcow2`/`vdi`/`vmdk` + chat-context qcow2 copy) was removed after the final
build passed verification; the previous `4.2.0.20261221103325` VM artifacts
(`qcow2`/`vdi`/`vmdk`) and its context qcow2 copy are retained (not deleted;
hashes in `artifacts/README.md` and
`/var/lib/eblocker-vm/evidence/4.3.2/vm-image-final/build/pre-image-hashes.txt`).
The context folder holds the new final 4.3.2 qcow2, the retained 4.2.0 qcow2,
the RPi 4.2.0 image, the retained RPi 4.3.1.20261221225203 image and a
matching 4-line `SHA256SUMS` (`sha256sum -c` OK).

Verification evidence:

- Fresh overlay (PASS, final build `4.3.2.20261222033311`):
  `/var/lib/eblocker-vm/evidence/4.3.2/vm-image-final/REPORT.md`
- Build logs and serial log:
  `/var/lib/eblocker-vm/evidence/4.3.2/vm-image-final/build/vm-build.log`,
  `vm-build-serial.log`
- APT repository/TLS/artifact checks:
  `/var/lib/eblocker-vm/evidence/4.3.2/vm-image-final/logs/00-pre-build-checks.log`,
  `01-artifacts-check.log`, `43-cleanup-images.log`
- APT sync evidence:
  `/var/lib/eblocker-vm/evidence/4.3.2/apt-sync/sync.log`

## Changes included since the superseded 4.3.1 VM build `4.3.1.20261221225203`

* **Automatic device names from DHCP host names (commits `cfe6c863`,
  `ddfdb37d`, `eblocker-network-tools` 2.4.5):** `arp_read` parses DHCP
  option 12 client host names (with option-overload handling and bounds
  checks) and publishes them hex-encoded as a third token on Redis `dhcp:in`.
  The backend decodes and sanitizes the host name (UTF-8 validation, control
  characters removed, whitespace collapsed, max. 64 characters), caches names
  for devices that do not exist yet (`PendingDeviceNames`), and names new
  devices like their router DHCP host name with unique `(2)`, `(3)`, ...
  suffixes for duplicates. Existing devices whose name is still automatically
  generated (`Device (No. N)`, `Gerät (No. N)` or `<vendor> (No. N)`) are
  renamed; manual names and names already assigned from DHCP stay protected.
  `Device.nameSource` (`DEFAULT`, `DHCP`, `MANUAL`) is persisted and handled
  by device creation, controller updates and backup/restore.
* **Release version and UI (commits `b6d19aed`, `013685ea`):** project and
  package version bumped to `4.3.2` and `eblocker-network-tools` to `2.4.5`;
  `eblocker-ui` 4.3.2 Splash/Release-Notes DE/EN and message-center updated
  for automatic device names from DHCP host names, renaming/protecting names
  and network-tools 2.4.5, with links to GitHub release `v4.3.2`.
* **Included from 4.3.1 (unchanged):** CoreDNS 0.9-7 NXDOMAIN for
  `use-application-dns.net` and 26 curated DoH/DoT provider domains, IPv4/IPv6
  client port-853 firewall blocking in FORWARD/INPUT with output untouched,
  hostname-based DoT/DoH servers with CoreDNS bootstrap `resolver`,
  dashboard DNS firewall diagnosis and DNS status bypass hint, Splash/Release
  Notes 4.3.1 naming CoreDNS 0.9-7, ICAP/TLS-forwarder event-loop isolation
  (32 `icap-transaction-*` threads, 12 s body timeout/`maxBodyBytes`,
  streaming fallback; commit `f5c4064d`), UI style/pending/dialog/filter fixes
  with the self-contained `ERR_ICAP_FAILURE` template (SHA-256
  `bee969c31527f3b226afe57f9bd3e4653470b754f88d65fd661ae05ca73a54b8`,
  7,712 B; commit `6ca10243`), blocker mutation timeout 180 s (commit
  `62e3e439`), CoreDNS 0.9-6 `unbound-resolvconf` mask/`RESOLVCONF=false`,
  invalid Secure-DNS HTTP 400, DNSSEC/Unbound/DoT/DoH live, upstream
  TLS/HTTP2 forwarder (PR #522), filter engine (PRs #517/#518) and domain rule
  parity (PR #521).

## Fresh overlay verification (PASS, final build `4.3.2.20261222033311`)

Evidence: `/var/lib/eblocker-vm/evidence/4.3.2/vm-image-final/REPORT.md`
(disposable overlay `vm432fin-20261222`, 4096 MiB RAM, 2 vCPU, base image
read-only, QEMU user-mode networking, base port 26400, MAC
`52:54:00:eb:d9:01`; overlay/VM stopped and purged afterwards; base image hash
unchanged `bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`;
VM 106, Tryout VM, test-device container and APT container were not changed by
this VM-image task; all checks shown here ran on the disposable overlay).

| Area | Result |
| --- | --- |
| First boot / packages / runtime | **21/21** first-boot checks pre-reboot and **20/20** post-reboot; systemd `running`, **0 failed units**; 407 installed packages; app `4.3.2.20261222033311` (4), `eblocker-lists 3.1.0~daily+20261222033336`, CoreDNS `0.9-7`, Unbound/Unbound-Anchor `1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1`, Squid `7.2-2`, network-tools `2.4.5`; `unbound-resolvconf` **masked/inactive** (`Result=success`, `UnitFileState=masked`), `/etc/default/unbound` = `RESOLVCONF=false`; first-boot keystore unit `active/exited` pre and `inactive/dead` post; root locked, no sshd/cloud-init/netplan/build user, 0 authorized_keys, eth0 DHCP; `/etc/issue` `eBlocker OS 4.3.2.20261222033311`; APT source `https://10.0.17.138/eblocker`, 0 lab address leaks; Java `-Xmx2000m`/`FORK`/`ExitOnOutOfMemoryError`; only `eblocker-crypto-2.9.8.jar` (SHA-256 `9bb9867f…9ef6`, matching the 4.3.2 package); `ipset malware` 22,748; Redis `lists-version=20261222033336`, pub/sub `arp:in`/`ip6:in`/`features:in`/`dhcp:in` 1/1/1/1; 0 `failed to load`/missing filter/malware-update/updates-failed/backup/OOM log errors; 0 kernel/icapserver OOM; 5 benign startup `squid_reconfigure` messages plus expected negative-test logs |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, eblocker-lists-version, qemu-guest-agent, networking, arpread, arpwrite, tor@eblocker active; listeners 3000/3443 (Java), 8080 (Squid), 5300 tcp/udp (CoreDNS), 127.0.0.1:5354 tcp/udp (Unbound), 127.0.0.1:3129 (TLS forwarder), 6379 (Redis); `NRestarts=0`/`ExecMainStatus=0` for icapserver, CoreDNS, Unbound and TLS forwarder; `/opt/eblocker-network/bin/arp_read` 18,792 B SHA-256 `eb3054323800aeee94cfb7e8e5c0eb8458bf5ac7f6ecb661f875b75a4d306866` with `1/%02x%02x%02x%02x%02x%02x/%s` and `dhcp:in`, `arpread.service` active/enabled; `ERR_ICAP_FAILURE` template SHA-256 `bee969c3…54b8` (7,712 B) = repo source; root trust anchor and `unbound-checkconf` OK |
| Lists / APT | Redis `lists-version=20261222033336` equals package timestamp; UI shows app `4.3.2`, lists version `2026-12-22-03-33-36`, `No updates available`; `apt-get update` exit 0 pre/post, `Installed == Candidate` and expected versions for app/CoreDNS 0.9-7/lists 20261222033336/Unbound/Squid/network-tools, `dist-upgrade` simulation empty (`0 upgraded, 0 newly installed, 0 to remove and 0 not upgraded`), `squid -k parse` exit 0; host APT repo `gpgv` OK, binary-amd64/arm64 9 packages each, 12 local/pool files byte-identical, local CA + ZeroSSL endpoints HTTP 200 `verify=0` |
| DHCP device names (4.3.2) | **PASS** pre/post: service-path test verified manual `VM Test Device` (`nameSource=MANUAL`) unchanged by DHCP host name; new Device A got DHCP name `OpenCode-DHCP-Test`/`DHCP` and a second host name did not overwrite it; DHCP host name arriving before ARP for Device B was held in the pending cache and produced `OpenCode-DHCP-Test (2)`/`DHCP`; after QGA reboot all three names/sources persisted and new post-reboot DHCP broadcasts changed neither DHCP nor manual names. Real `arp_read` DHCP option 12 broadcast captured via temporary veth pre/post with payload `1/52550a0002ee/417270526561642d4f7074696f6e31322d54657374` (veth/test process removed) |
| CoreDNS 0.9-7 NXDOMAIN canary/providers | **PASS** pre/post: Corefile `template ANY ANY use-application-dns.net` and 26-provider `template ANY ANY` block ordered before HTTPS/SVCB templates and `cache 30`; canary NXDOMAIN for A/AAAA/HTTPS/SVCB/TXT/ANY in IN/CH and ANY-class; canary + provider subdomains NXDOMAIN; all 26 curated provider domains NXDOMAIN (empty answers); normal `example.com` A resolves (3 answers, AD=true) and HTTPS/SVCB return NOERROR (not NXDOMAIN) |
| Port-853 firewall rules | **PASS** pre/post: IPv4 `iptables-save -t filter` and IPv6 `ip6tables-save -t filter` contain in `FORWARD` and `INPUT` TCP `--dport 853 -j REJECT --reject-with tcp-reset` and UDP `--dport 853 -j REJECT --reject-with icmp[6]-port-unreachable`, ordered before ACCEPT rules; `OUTPUT` contains no port-853 rules (live DoT/DoH upstream tests pass) |
| UI / API smoke | Navigation **41/41** routes pre/post; functional UI **6/6** pre/post (update check `No updates available`, license EN/DE, devices list, HTTPS status, network settings, controlbar pause/resume); license/update EN/DE show 4.3.2 and lists `2026-12-22-03-33-36`; API smoke pass pre/post/final (`projectVersion=4.3.2`, `listsPacketVersion=20261222033336`, setup/localMode + FAMLFT, 14 filterlists, 19 blockers, 5 devices initially/7 after DHCP test devices, amd64/2 cores); Splash/Message-Center `eBlockerOS Release 4.3.2` EN/DE with automatic device names/network-tools 2.4.5 and link `v4.3.2` (no old 4.3.1 texts); DNS status bypass hint; dashboard DNS diagnosis auto-expands 3 causes; Secure-DNS UI; style checks (56×56 px filter icon, 20×20 px spinner, flush pending/boot cards, dialog 21.6 px/0 px/full backdrop/Escape); ERR_ICAP_FAILURE rendered desktop/mobile/dark; E2E **20 passed, 1 skipped, 0 failed** (expected legacy token epoch skip); no console/HTTP errors |
| Secure DNS validation + live | **PASS** pre/post: **14/14** checks (12/12 invalid configs -> HTTP 400 with message and unchanged config; plain DNSSEC, DoT IP and DoH IP live `AD=true` + bogus SERVFAIL; DoT/DoH hostname configs with Corefile `tls_servername` and non-loopback bootstrap `resolver`; `unbound-checkconf` OK); baseline custom DNS `[1.1.1.1, 9.9.9.9]` restored after each run (`resolver_custom`, cache flush 200) |
| TLS forwarder / Filter smoke / Backup v7 | TLS forwarder active/enabled, loopback `127.0.0.1:3129` only, dispatcher + static amd64/arm64 binaries, unit `Before=squid`, memory limits, `-fingerprint chrome`; live `X-eBlocker-Forward-URL: https://example.com/` -> HTTP 200 `Example Domain`, invalid URL -> 400 `X-Eblocker-Proxy-Error: 1`, journal err 0. Filter smoke **15/15** pre/post (M1 4/4, originals 3/3, tracker subresources 3/3, surrogate 1/1, #516 4/4; loopback alias removed). Backup v7 pre/post PASS: export/download/upload 200, verify correct 200 `warnings=[]`, wrong password 400 `invalid_password`, no import, `eBlocker-Backup-Version: 7`, `Schema-Version: 48`, 12 entries, temp backup deleted |
| ICAP OPTIONS stability / threads | **300/300** `ICAP/1.0 200 OK` pre and **300/300** post (3 passes × [20 sequential + 80 concurrent] alternating `/request`/`/response`); pre p95 per pass 41.1/22.4/17.3 ms (max ≤46.8 ms), post p95 10.2/8.0/10.0 ms (max ≤35.1 ms); SIGQUIT thread dump: 32 dedicated `icap-transaction-*` threads, 0 event-loop threads with TLS-forwarder stack, 0 `RejectedExecutionException`; filter smoke through Squid/ICAP passed pre/post |
| Real reboot / persistence | boot ID `7299baa2-1ff2-42b5-bb45-6bcc009b6a50` -> `a98ae011-d6ae-4739-9f28-1dbb7bd9f4b7`; QGA ready **26.05 s**, relay restart **33.82 s**, HTTP 200 **81.61 s**, HTTPS 200 **155.44 s**, systemd running/0 failed/core complete 2× **155.78 s**; post-reboot firstboot **20/20**, 0 failed units, `unbound-resolvconf` masked/inactive, 0 OOM/NRestarts, packages/lists/services/listeners unchanged, SSL key hashes/modes identical pre/post, DNS baseline/Corefile templates/DHCP test devices persisted; UI/API/style/diagnostics/CoreDNS/port-853/secure-DNS/hostname/TLS-forwarder/filter smoke/ICAP OPTIONS/Backup v7 pass post-reboot; temp alias/veth/tests removed, overlay/VM/serial copied and run dir purged |

Notes/limits for this run:

- The first pre-run DHCP test subscriber buffer missed the already-buffered
  `dhcp:in` message, so the rename/pending/manual-protection test used the
  explicitly allowed `dhcp:in` service path (`redis-publish-fallback`); after
  fixing the buffer, post-reboot packets showed `source=arp_read-raw`, and the
  installed `arp_read` binary was additionally verified pre/post with a real
  DHCP option 12 broadcast over a temporary veth pair.
- DoH Corefiles use CoreDNS's `forward . https://<host>` spelling; the check
  matched that and documented the full URL in `resolverstats doh
  https://<host>/dns-query|<tls-name>`. `dhcpNameServers` varied between
  `10.0.2.3`/`fec0::3` in the lab, always yielding non-loopback bootstrap
  resolvers; custom DNS baseline stayed `[1.1.1.1, 9.9.9.9]`.
- Reboot timings were somewhat slower than 4.3.1 (QGA 26.05 s, relay 33.82 s,
  HTTP 81.61 s, HTTPS 155.44 s, systemReady 155.78 s), with 0 failed Units, 0
  OOM, 0 Restarts and all persistence/service checks PASS.
- Expected log messages: 5 harmless `squid_reconfigure` startup lines,
  404s for intentionally not-yet-existing DHCP test devices, 400/invalid
  password logs from intentional backup/Secure-DNS negative tests; 0
  `failed to load`/filter/cache/malware/backup/OOM/`RejectedExecutionException`
  errors. Crypto JAR remains only `eblocker-crypto-2.9.8.jar` (71,539 B,
  SHA-256 `9bb9867f…9ef6`, matching the 4.3.2 app package; 4.3.1 was
  `be98ee59…a59b`).
- Pattern ads/tracker filters apply to subresources, not top-level documents;
  M1 blocks documents. UI/filter/DHCP/backup tests changed only overlay state
  (7 devices incl. test device + 2 DHCP test devices, 14 filterlists, 19
  blockers; locale/baseline restored); temp backup/veth/alias removed. No
  secrets in evidence (keystore/JWT/SSL only hashes/modes; backups deleted).
- Scope not re-run: full 4.2 fresh matrix (E2E 21/21, blocked pages 12/12,
  SafeRichText, PnP/Pause), destructive update install, backup restore,
  password/factory reset, real LAN/TAP/bridge client routing, UPnP/router,
  VPN/Tor/Mobile/cloud registration, ARM64/RPi execution (RPi separately).
  VM 106/Tryout/test-device/APT containers were not changed by this VM-image
  task; Docker inspect read-only confirmed the lab containers running.

## Historical 4.3.1 verification

The previous release `v4.3.1` VM image build `4.3.1.20261221225203` (main
checkout `99da5539`) passed fresh-overlay verification (21/21 first boot,
20/20 post-reboot, 0 failed units; CoreDNS 0.9-7 canary/provider NXDOMAIN,
port-853 rules, hostname DoT/DoH live, 12/12 invalid Secure-DNS configs HTTP
400, ICAP OPTIONS 300/300 pre/post, TLS forwarder 200/400, filter smoke 15/15,
reboot persistence, 0 OOM). Its artifacts were
`eblocker-vm-4.3.1.20261221225203-amd64.{qcow2,vdi,vmdk}` (qcow2
1,309,278,208 B SHA-256 `9974ab0150a6d61b3731d87b3afdabe1f1a275a15635f1607624a25ac57231ec`;
VDI 3,056,636,416 B `5ca60decfb7ba794029f99ca99836d57f6291f3bdf769f57075b780f5cb503b3`;
VMDK 1,275,387,392 B `f5acfbe6f495e301f325ca81f4a5712aa1ef9a4c50ec21348adde955419d3306`)
and were removed after the 4.3.2 build passed verification; the 4.2.0
artifacts were retained. Evidence:
`/var/lib/eblocker-vm/evidence/4.3.1/vm-image-final/REPORT.md`; earlier 4.3.0
evidence remains under `/var/lib/eblocker-vm/evidence/4.3.0/`.
