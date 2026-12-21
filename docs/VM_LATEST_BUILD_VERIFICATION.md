# eBlocker VM Latest Build Verification (`4.3.0.20261221195124`)

Date: 2026-12-21. This document summarizes the final release `v4.3.0` VM image
build `4.3.0.20261221195124` (main checkout `c40aeeea`), its artifacts, the
fixes included since the superseded 4.3.0 VM build
`4.3.0.20261221173231`, and the fresh-overlay verification result
(**PASS**, evidence under
`/var/lib/eblocker-vm/evidence/4.3.0/vm-image-final/`).

## Build and artifacts

| Item | Value |
| --- | --- |
| Main/backend/UI packages | `4.3.0.20261221195124` (icapserver, ui, baseconfig, certificate-validator, `all`) |
| Lists package | `eblocker-lists 3.1.0~daily+20261221173314` (`all`) |
| Native/external packages | `eblocker-coredns 0.9-6` (amd64+arm64), `eblocker-network-tools 2.4.4` (amd64+arm64), `eblocker-squid`/`eblocker-squid-common 7.2-2` — 12 release `.deb` assets + `SHA256SUMS` |
| New VM dependencies | `unbound 1.17.1-2+deb12u4`, `unbound-anchor 1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1` |
| Git checkout | `main` at `c40aeeea`; no push performed |
| APT repository | Signed multiarch repository `https://10.0.17.138/eblocker`: `binary-amd64` and `binary-arm64` with 9 packages each (`Architectures: amd64 arm64`), app version `4.3.0.20261221195124`, CoreDNS `0.9-6`, lists `20261221173314`; `gpgv` OK (RSA key `28196AD226A85F18512B06D26C9CD2931A932182`), 12 local/pool files byte-identical, local-CA and ZeroSSL endpoints (`apt-eblocker.clawsucht.eu`, LAN and public) HTTP 200 `verify=0` |
| VM image (qcow2) | `eblocker-vm-4.3.0.20261221195124-amd64.qcow2`, 1,349,660,160 B (1.25 GiB), SHA-256 `04400d87e058320c5e979142b4e91fc031a86b5363595bcb2d3e60f1e92a125b` |
| VM image (VDI) | `eblocker-vm-4.3.0.20261221195124-amd64.vdi`, 3,219,165,696 B (3.0 GiB), SHA-256 `2885fa5c84be69379af737573f7ce75d6969662cc87102459e2c9bcbba847927` |
| VM image (VMDK) | `eblocker-vm-4.3.0.20261221195124-amd64.vmdk`, 1,314,848,768 B (1.22 GiB), SHA-256 `0a0500a95b319e8359eac0b2a5562f2c1743eb30836d750b41fff4d7b1c7cb0c` |
| RPi images | maintained separately (see [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md)); no RPi image was built or modified in this VM-image task (the lead-managed RPi 4.3.0.20261221195124 copy in the context folder was preserved) |

Artifact checks: `sha256sum -c SHA256SUMS` and `qemu-img check` pass for all
three VM formats; 9 GiB virtual disk (`9663676416` bytes), standalone images
with no backing file. Artifacts are in `/var/lib/eblocker-vm/images/`;
`artifacts/README.md` and `artifacts/SHA256SUMS` list the current release
artifacts. The superseded VM build `4.3.0.20261221173231`
(`qcow2`/`vdi`/`vmdk` + chat-context qcow2 copy) was removed after the final
build passed verification; the previous `4.2.0.20261221103325` VM artifacts
(`qcow2`/`vdi`/`vmdk`) and its context qcow2 copy are retained (not deleted;
hashes in `artifacts/README.md` and
`/var/lib/eblocker-vm/evidence/4.3.0/vm-image-final/build/pre-image-hashes.txt`).
The context folder holds the new final 4.3.0 qcow2, the retained 4.2.0 qcow2,
the RPi 4.2.0 image, the lead-managed RPi 4.3.0.20261221195124 image and a
matching 4-line `SHA256SUMS` (`sha256sum -c` OK).

Verification evidence:

- Fresh overlay (PASS, final build `4.3.0.20261221195124`):
  `/var/lib/eblocker-vm/evidence/4.3.0/vm-image-final/REPORT.md`
- Build logs and serial log:
  `/var/lib/eblocker-vm/evidence/4.3.0/vm-image-final/build/vm-build.log`,
  `vm-build-serial.log`
- APT repository/TLS/artifact checks:
  `/var/lib/eblocker-vm/evidence/4.3.0/vm-image-final/logs/00-pre-build-checks.log`,
  `01-artifacts-check.log`, `43-cleanup-images.log`

## Changes included since the previous 4.3.0 VM build `4.3.0.20261221173231`

* **ICAP/TLS-forwarder event-loop fix (commit `f5c4064d`):** ICAP
  transactions (`TransactionHandler`, including
  `UpstreamTlsForwarderProcessor`) run on a dedicated
  `DefaultEventExecutorGroup` of 32 daemon threads named
  `icap-transaction-N` instead of the Netty NIO event loops; request
  `OPTIONS` handling stays on the event loop. Upstream TLS-forwarder
  response bodies are read with a bounded 12 s body timeout and
  `maxBodyBytes` (default 16 MB), with immediate fallback to Squid for
  streaming content types, `Content-Length > maxBodyBytes`, status 101 and
  `X-eBlocker-Proxy-Error`; stalled/oversized/chunked bodies time out or
  cancel the subscription without throwing. Server shutdown closes active
  child channels and shuts down the executor group gracefully.
* **UI style fixes and new error page (commit `6ca10243`):**
  `eblocker-ui` 4.3.0.20261221195124 fixes spinner sizes
  (`.eb-spinner-small` 20×20, `.eb-spinner-tiny` 14×14), pending/boot
  screens (flush card headers, no first-child double padding, reactive
  scanning state, footer/actions), filter overview/details (56×56 px
  `.settings-filter-status-image` instead of giant SVG, status dots),
  dialog titles/actions/backdrops, overlays/z-indexes and missing class
  styles across settings, dashboard, controlbar and advice.
  `eblocker-baseconfig` 4.3.0.20261221195124 installs the new modern
  self-contained `ERR_ICAP_FAILURE` template (SHA-256
  `bee969c31527f3b226afe57f9bd3e4653470b754f88d65fd661ae05ca73a54b8`,
  7,712 B; orange header, embedded logo, `%c`/`%D`/`%E` placeholders,
  responsive/dark-mode CSS, no scripts/external resources).
* **Blocker mutation timeout (commit `62e3e439`):** `filters.ts` raises
  create/update/delete/reload blocker requests to 180 s
  (`BLOCKER_MUTATION_TIMEOUT_MS = 180000`) so slow list reloads do not show
  false timeout errors or revert checkboxes; cached reads keep the default.
* **Included from earlier 4.3.0 work:** upstream TLS/HTTP2 forwarder (PR
  #522), CoreDNS 0.9-6 / local Unbound DNSSEC / DoT / DoH / secure-DNS modes
  (PR #493), invalid secure-DNS config HTTP 400 and `unbound-resolvconf`
  mask/`RESOLVCONF=false` fix, modern network filter engine (PR #517),
  cosmetic/scriptlet engine (PR #518), Pi-hole/AdGuard domain rule parity
  (PR #521), 4.3.0 Splash/Release-Notes (commit `48bea974`, naming CoreDNS
  0.9-6), and the VM build finalization fallback disabling/verifying
  `unbound-resolvconf.service`.

## Fresh overlay verification (PASS, final build `4.3.0.20261221195124`)

Evidence: `/var/lib/eblocker-vm/evidence/4.3.0/vm-image-final/REPORT.md`
(disposable overlay `ui-430fin-20261221`, 4096 MiB RAM, 2 vCPU, base image
read-only, QEMU user-mode networking, base port 26200; overlay/VM stopped and
purged afterwards; base image hash unchanged
`bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`; no
secrets in evidence; VM 106, Tryout VM, test-device container and APT
container were not rebooted or updated; all checks shown here ran on the
disposable overlay).

| Area | Result |
| --- | --- |
| First boot / packages / runtime | **21/21** first-boot checks pre-reboot and **20/20** post-reboot; systemd `running`, **0 failed units**; 407 installed packages; app `4.3.0.20261221195124` (4), `eblocker-lists 3.1.0~daily+20261221173314`, CoreDNS `0.9-6`, Unbound/Unbound-Anchor `1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1`, Squid `7.2-2`, network-tools `2.4.4`; `unbound-resolvconf` **masked/inactive** (`Result=success`, `UnitFileState=masked`), `/etc/default/unbound` = `RESOLVCONF=false`; first-boot keystore unit `active/exited` pre and `inactive/dead` post; root locked, no sshd/cloud-init/netplan/build user, 0 authorized_keys, eth0 DHCP; `/etc/issue` `eBlocker OS 4.3.0.20261221195124`; APT source `https://10.0.17.138/eblocker`, no lab address leaks; Java `-Xmx2000m`/`FORK`/`ExitOnOutOfMemoryError`; only `eblocker-crypto-2.9.8.jar` (SHA-256 `be98ee59…8a59b`); `ipset malware` 22,748; Redis `lists-version=20261221173314`, pub/sub 1/1/1; 0 `failed to load`/missing filter/malware-update/updates-failed/backup/OOM log errors; 0 kernel/icapserver OOM; benign startup `squid_reconfigure` messages only (plus expected 400-request logs from the negative Secure-DNS test) |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, eblocker-lists-version active; listeners 3000/3443, 8080 (Squid), 5300 (CoreDNS), 127.0.0.1:5354 tcp/udp (Unbound), 127.0.0.1:3129 (TLS forwarder), 6379 (Redis); `unbound-checkconf` no errors; root trust anchor `/var/lib/unbound/root.key` 1,247 B; `NRestarts=0`/`ExecMainStatus=0` for icapserver, CoreDNS, Unbound and TLS forwarder |
| Lists / APT | Redis `lists-version=20261221173314` equals package timestamp; UI license/update pages show app `4.3.0`, lists version `2026-12-21-17-33-14`, `No updates available`; `apt-get update` exit 0 pre/post, `Installed == Candidate` and expected versions for app/CoreDNS 0.9-6/lists 20261221173314/Unbound/Squid/network-tools, `dist-upgrade` simulation empty (`0 upgraded, 0 newly installed, 0 to remove and 0 not upgraded`), `squid -k parse` exit 0; host APT repo `gpgv` OK, binary-amd64/arm64 9 packages each, local CA + ZeroSSL endpoints HTTP 200 `verify=0` |
| UI / API smoke | Navigation **41/41** routes pre/post; functional UI **6/6** pre/post (update check `No updates available`, license EN/DE, devices list, HTTPS status, network settings, controlbar pause/resume); API smoke pass pre/post/final (`projectVersion=4.3.0`, `listsPacketVersion=20261221173314`, setup/localMode + FAMLFT, 14 filterlists, 19 blockers, 5 devices, system parameters amd64, baseline custom DNS); Splash `eBlockerOS Release 4.3.0` EN/DE **names CoreDNS 0.9-6** (no 0.9-5, 3 strong highlights, GitHub release link `v4.3.0`); no console/HTTP errors |
| UI style fixes | **PASS** pre and post: filter details `.settings-filter-status-image` renders **56×56 px** (not giant, loaded, no overflow); pending/boot screens (`#!/booting`, `#!/updating`, mobile booting) have flush card header, first-child padding `0px`, **20×20 px** spinner, no horizontal overflow, no console/errors; Information dialog title `21.6px`/margin `0px`, backdrop covers viewport, closes on Escape; settings pages produce 0 console/page/HTTP/request errors |
| ERR_ICAP_FAILURE template | Installed `/opt/eblocker-baseconfig/squid-errors/ERR_ICAP_FAILURE` SHA-256 `bee969c31527f3b226afe57f9bd3e4653470b754f88d65fd661ae05ca73a54b8` (7,712 B) = repo source; `%c`/`%D`/`%E`, embedded data-URI logo, `prefers-color-scheme: dark`, new title, no `<script>`/external HTTP; rendered preview desktop/mobile/dark: `.error-card`/`.error-header` present, 0 external requests, 0 errors, no overflow |
| ICAP OPTIONS latency / threads | **100/100** `ICAP/1.0 200 OK` OPTIONS requests (20 sequential + 80 concurrent across `/request` and `/response`) pre: p50 **1.8 ms**, p95 **5.9 ms**, max **15.9 ms**; post: p50 **2.3 ms**, p95 **15.0 ms**, max **22.6 ms**; 32 daemon threads named `icap-transaction-*` in `/proc/<pid>/task/*/comm`, 0 `RejectedExecutionException` in eblocker log; no `jcmd`/`jstack` in the JRE image, so dedicated-executor evidence is via `/proc` comm; filter smoke through Squid/ICAP passed pre/post |
| Secure DNS validation | **7/7 invalid configs → HTTP 400** with message and unchanged configuration: `Encrypted DNS configuration is missing`, `Selected encrypted DNS list is empty`, `Invalid DNSSEC server IP`, `Invalid DoH URL`, `Invalid encrypted DNS server list`, `Unsupported encrypted DNS list strategy`, `Invalid DNSSEC server list` |
| DNSSEC / DoT / DoH live | **8/8** checks PASS pre and post: plain DNSSEC (`resolver_secure`, Unbound `127.0.0.1:5354`, upstream `.:5355`) `example.com` `AD=true` with answers, `dnssec-failed.org` SERVFAIL; DoT (`resolver_dot`, `127.0.0.1:5360`, `tls://9.9.9.9`, `tls_servername dns.quad9.net`) `AD=true` + bogus SERVFAIL; DoH (`resolver_doh`, `127.0.0.1:5380`, `https://9.9.9.9/dns-query`, `tls_servername dns.quad9.net`) `AD=true` + bogus SERVFAIL; `unbound-checkconf` OK; baseline custom DNS `[1.1.1.1, 9.9.9.9]` restored afterwards (Corefile has `resolver_custom`, no `resolver_dot`/`resolver_doh`/5354, cache flush 200) |
| TLS forwarder | service active/enabled, loopback `127.0.0.1:3129` only, dispatcher + static amd64/arm64 binaries, unit `Before=squid`, memory limits (`GOMEMLIMIT=128MiB`, `MemoryHigh=192M`, `MemoryMax=256M`), `-fingerprint chrome`; live `X-eBlocker-Forward-URL: https://example.com/` → HTTP 200 with `Example Domain`; invalid URL → HTTP 400 `X-Eblocker-Proxy-Error: 1`; `journalctl -p err` 0 (pre and post) |
| Filter smoke | **15/15** pre and post: M1 OpenPhish HTTP/HTTPS + Threat-Intel HTTP/HTTPS **4/4** (`303 EBLKR_BLOCKED_MALWARE`, current OpenPhish host `verification-workflow-center.vercel.app`), example.com HTTP/HTTPS + neverssl HTTP original **3/3**, tracker scripts `ads.js` HTTP/HTTPS and `trackersimulator.org/tracker.js` HTTPS **3/3** `307 about:blank` (`no-store`, length 0), google-analytics analytics surrogate **1/1** 200 JS, #516 HEAD/image-blocked 307 + empty iframe + adsbygoogle surrogate script **4/4**; guest loopback alias removed, no host routes |
| Real reboot / persistence | boot ID `f0bc75bb-53b9-41e4-87c2-70948eba9d6e` → `ccc07842-0960-4e9e-a50b-28b5f0c2a9c4`; QGA ready **21.21 s**, relay restart **25.12 s**, HTTP 200 **49.69 s**, HTTPS 200 **83.23 s**, systemd running/0 failed/core complete 2× **86.30 s**; post-reboot FilterManager cache init 24.9 s; packages, lists, ipset 22,748, Redis/PubSub, services/listeners, SSL key hashes/modes (identical pre/post), Corefile templates (HTTPS/SVCB before cache), DNS baseline and device flags persisted; 0 failed units/OOM/NRestarts; UI/API/style/TLS-forwarder/filter smoke/ICAP OPTIONS pass post-reboot; overlay/VM/serial copied and run dir purged |

Notes/limits for this run:

- The first ICAP OPTIONS burst pre-reboot, started immediately after the
  filter-smoke run, saw 7/100 timeouts (p95 590 ms, max 3,490 ms) while host
  load was elevated; immediate identical reruns passed **100/100** (p95 5.9 ms
  and 5.8 ms; later pre run p95 5.93 ms) and the post-reboot run passed
  **100/100** (p95 15.0 ms). No code/config change was made; both attempts are
  kept in evidence. The fresh image has 32 dedicated `icap-transaction-*`
  threads and no `RejectedExecutionException`; JRE-only image has no
  `jcmd`/`jstack`.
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
  this VM-image task; dedicated 4.3.0 tests/evidence are under
  `/var/lib/eblocker-vm/evidence/4.3.0/`.
