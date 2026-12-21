# eBlocker VM Latest Build Verification (`4.3.0.20261221161218`)

Date: 2026-12-21. This document summarizes the release `v4.3.0` VM image build
`4.3.0.20261221161218` (main checkout `d505cdc9`), its artifacts, the changes
included since the final 4.2.0 VM build `4.2.0.20261221103325`, and the
fresh-overlay verification result (**PASS**, evidence kept under
`/var/lib/eblocker-vm/evidence/4.3.0/vm-image-fresh/`).

## Build and artifacts

| Item | Value |
| --- | --- |
| Main/backend/UI packages | `4.3.0.20261221161218` (icapserver, ui, baseconfig, certificate-validator, `all`) |
| Lists package | `eblocker-lists 3.1.0~daily+20261221161308` (`all`) |
| Native/external packages | `eblocker-coredns 0.9-5` (amd64+arm64), `eblocker-network-tools 2.4.4` (amd64+arm64), `eblocker-squid`/`eblocker-squid-common 7.2-2` — 12 release `.deb` assets + `SHA256SUMS` |
| New VM dependencies | `unbound 1.17.1-2+deb12u4`, `unbound-anchor 1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1` |
| Git checkout | `main` at `d505cdc9`; no push performed |
| APT repository | Signed multiarch repository `https://10.0.17.138/eblocker`: `binary-amd64` and `binary-arm64` with 9 packages each (`Architectures: amd64 arm64`), app version `4.3.0.20261221161218`, CoreDNS `0.9-5`, lists `20261221161308`; `gpgv` OK, 12 pool files match `/var/lib/eblocker-vm/debs/SHA256SUMS`; local-CA and ZeroSSL endpoints HTTP 200 `verify=0` |
| VM image (qcow2) | `eblocker-vm-4.3.0.20261221161218-amd64.qcow2`, 1,351,286,784 B (1.26 GiB), SHA-256 `5a7bce0cafacf490e489cf44155ab734eab9a9f5e2e97d65dcbc74b211d0f58f` |
| VM image (VDI) | `eblocker-vm-4.3.0.20261221161218-amd64.vdi`, 3,170,931,200 B (2.95 GiB), SHA-256 `7313da621595b8024f8ee7d56d5b164a57abaca176c88fc320df8e0368979b58` |
| VM image (VMDK) | `eblocker-vm-4.3.0.20261221161218-amd64.vmdk`, 1,317,301,248 B (1.23 GiB), SHA-256 `34c979ab249d8d60fd1065a71af1bdf2e6366c920ba6e32fc3ce9371acaa7183` |
| Related RPi image | latest remains `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz`, 1,047,816,224 B, SHA-256 `bc76e37136e9e461ecf025411dc476539e18e9aba4d24a3f7eac6e855e027d67`; no 4.3.0 RPi image was built in this task |

Artifact checks: `sha256sum -c SHA256SUMS` and `qemu-img check` pass for all
three VM formats; 9 GiB virtual disk (`9663676416` bytes), standalone images
with no backing file. Artifacts are in `/var/lib/eblocker-vm/images/`;
`artifacts/README.md` and `artifacts/SHA256SUMS` list the four current release
images (VM qcow2/VDI/VMDK + existing RPi). The previous
`4.2.0.20261221103325` VM artifacts (`qcow2`/`vdi`/`vmdk`) and the context
copy of its qcow2 are retained (not deleted); their hashes are in
`artifacts/README.md` and
`/var/lib/eblocker-vm/evidence/4.3.0/vm-image-fresh/build/old-images-SHA256SUMS.txt`.
The context folder holds the new 4.3.0 qcow2, the retained 4.2.0 qcow2, the
RPi image and a matching 3-line `SHA256SUMS` (`sha256sum -c` OK).

Verification evidence:

- Fresh overlay (PASS, build `4.3.0.20261221161218`):
  `/var/lib/eblocker-vm/evidence/4.3.0/vm-image-fresh/REPORT.md`
- Build logs and serial log:
  `/var/lib/eblocker-vm/evidence/4.3.0/vm-image-fresh/build/vm-build.log`,
  `vm-build-serial.log`
- First attempted build (pre-fix `unbound-resolvconf` failure, kept for
  traceability):
  `/var/lib/eblocker-vm/evidence/4.3.0/vm-image-fresh/build/first-attempt/`
- APT repository/TLS checks:
  `/var/lib/eblocker-vm/evidence/4.3.0/vm-image-fresh/logs/01-apt-repo-check.log`,
  `01-apt-pool-check.log`

## Changes included since final 4.2.0 VM image `4.2.0.20261221103325`

* **Upstream TLS/HTTP2 forwarder (PR #522):** static Go
  `eblocker-tls-forwarder` dispatcher + amd64/arm64 binaries,
  `UpstreamTlsForwarderProcessor` REQMOD integration, loopback listener
  `127.0.0.1:3129` with Chrome uTLS fingerprint, HTTP/2 with HTTP/1.1
  fallback, `Before=squid.service`, memory limits; enabled/restarted by
  package postinst.
* **CoreDNS 0.9-5 / secure DNS (upstream #8, PR #493):** local Unbound
  DNSSEC validator (`127.0.0.1:5354`, upstream CoreDNS `127.0.0.1:5355`,
  root trust anchor), DoT/DoH upstreams with independent ordered server lists,
  legacy config compatibility, validation, secure-DNS status and server-list
  tabs in the Vue 3 settings UI.
* **Modern filter engine (PRs #517/#518):** modern network EasyList/uBO/
  AdGuard parser, `!#if`/`!#include` expansion, network/query-param indexes,
  `$removeparam`; domain cosmetic index, scriptlets, document-start HTML
  injection and CSP integration.
* **Pi-hole/AdGuard domain rule parity (PR #521):** `AUTO`, `EASYLIST`,
  `REGEX`, `DNSMASQ`, `UNBOUND`, `RPZ` domain rule sets, `!#include`
  expansion with depth/byte limits, DNS/SNI blocking parity and UI format
  selection.
* **UI release/splash 4.3.0 (commit `48bea974`):** Splash/Release-Notes DE/EN
  for eBlockerOS 4.3.0 with link to GitHub release `v4.3.0`.
* **VM image build fix:** finalization sets `RESOLVCONF=false` in
  `/etc/default/unbound`, disables `unbound-resolvconf.service` and verifies
  offline that it is not enabled. Without this, the first boot of the fresh
  4.3.0 image ended `degraded` with failed `unbound-resolvconf.service`
  because its helper calls the systemd-resolved `/sbin/resolvconf`
  compatibility symlink even though eBlocker manages `/etc/resolv.conf` itself
  and the `resolvconf` package is not installed.

## Fresh overlay verification (PASS, build `4.3.0.20261221161218`)

Evidence: `/var/lib/eblocker-vm/evidence/4.3.0/vm-image-fresh/REPORT.md`
(disposable overlay `ui-430-20261221`, 4096 MiB RAM, 2 vCPU, base image
read-only, QEMU user-mode networking; overlay/VM stopped and purged
afterwards; base image hash unchanged; no secrets in evidence; VM 106,
tryout VM, APT container and test device container untouched).

| Area | Result |
| --- | --- |
| First boot / packages / runtime | **21/21** first-boot checks pre-reboot and **20/20** post-reboot; systemd `running`, **0 failed units**; 407 installed packages; app `4.3.0.20261221161218` (4), `eblocker-lists 3.1.0~daily+20261221161308`, CoreDNS `0.9-5`, Unbound `1.17.1-2+deb12u4`, Squid `7.2-2`, network-tools `2.4.4`; first-boot keystore unit `active/exited` pre and `inactive/dead` post; root locked, no sshd/cloud-init/netplan/build user, 0 authorized_keys, eth0 DHCP; `/etc/issue` `eBlocker OS 4.3.0.20261221161218`; APT source `https://10.0.17.138/eblocker`, no lab address leaks; Java `-Xmx2000m`/`FORK`/`ExitOnOutOfMemoryError`; `ipset malware` 22,748; Redis `lists-version=20261221161308`, pub/sub 1/1/1; 0 `failed to load`/missing filter/malware-update/updates-failed/backup/OOM log errors; BPjM 0 warnings/errors |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, eblocker-lists-version active; `unbound-resolvconf` inactive/disabled; listeners 3000/3443, 8080 (Squid), 5300 (CoreDNS), 127.0.0.1:5354 tcp/udp (Unbound), 127.0.0.1:3129 (TLS forwarder), 6379 (Redis); `unbound-checkconf` no errors; root trust anchor present; `NRestarts=0`/`ExecMainStatus=0` for icapserver, CoreDNS, Unbound and TLS forwarder; kernel/icapserver OOM 0 |
| Lists / APT | Redis `lists-version=20261221161308` equals package timestamp; UI update page shows lists version `2026-12-21-16-13-08` and `eBlockerOS Version 4.3.0`; `apt-get update` exit 0 pre/post, all checked packages `Installed == Candidate`, `dist-upgrade` simulation empty, `squid -k parse` exit 0; host APT repo `gpgv` OK, binary-amd64/arm64 9 packages each, local CA + ZeroSSL 200 `verify=0` |
| UI / API smoke | Navigation **41/41** routes pre/post (including new DNS secure list routes); functional UI **6/6** pre/post (update check `No updates available`, license EN/DE, devices list, HTTPS status, network settings, controlbar pause/resume); API smoke pass pre/post/final (`projectVersion=4.3.0`, `listsPacketVersion=20261221161308`, setup/localMode + FAMLFT, 14 filterlists, 19 blockers, 5 devices, system parameters amd64); Splash `eBlockerOS Release 4.3.0` EN/DE, menu label, DNS status with secure mode + DNSSEC summary, DNS server-list tabs pass; no console/HTTP errors |
| DNSSEC / DoT / DoH | **8/8** checks PASS: 7 invalid configs rejected (HTTP 500, config unchanged); plain DNSSEC accepted, Corefile `resolver_secure`/Unbound `127.0.0.1:5354`/`.:5355`, live `example.com` `AD=true` with RRSIG, `dnssec-failed.org` SERVFAIL; DoT accepted, Corefile `resolver_dot`, `127.0.0.1:5360`, `tls://9.9.9.9`, `tls_servername dns.quad9.net`, live `AD=true` + bogus SERVFAIL; DoH accepted, Corefile `resolver_doh`, `127.0.0.1:5380`, `https://9.9.9.9/dns-query`, `tls_servername dns.quad9.net`, live `AD=true` + bogus SERVFAIL; baseline custom DNS restored and Corefile verified without `resolver_doh`/5354; `unbound-checkconf` OK |
| TLS forwarder | service active/enabled, loopback `127.0.0.1:3129` only, dispatcher + static amd64/arm64 binaries, unit `Before=squid`, memory limits, `-fingerprint chrome`; live `X-eBlocker-Forward-URL: https://example.com/` → HTTP 200 with `Example Domain`; invalid URL → HTTP 400 `X-Eblocker-Proxy-Error: 1`; `journalctl -p err` none (pre and post) |
| Filter smoke | **15/15** pre and post: M1 OpenPhish HTTP/HTTPS + Threat-Intel HTTP/HTTPS **4/4** (`EBLKR_BLOCKED_MALWARE`, current OpenPhish list entry `verification-workflow-center.vercel.app`), example.com HTTP/HTTPS + neverssl HTTP original **3/3**, tracker scripts `telemetry.../ads.js` HTTP/HTTPS and `trackersimulator.org/tracker.js` HTTPS **3/3** `307 about:blank`, google-analytics/adsbygoogle surrogates **2/2** 200 JS, #516 HEAD/image-blocked 307 + empty iframe + surrogate script **4/4**; guest loopback alias removed, no host routes |
| Real reboot / persistence | boot ID `ec14f987-e3a4-433f-9fdc-330c1486dd67` → `c6a18241-a27f-48e6-92b8-b28b1b9a2bd9`; QGA ready **20.57 s**, relay restart **24.61 s**, HTTP 200 **50.42 s**, HTTPS 200 **74.93 s**, systemd running/0 failed/core complete 2× **75.30 s**; post-reboot FilterManager cache init 15.2 s; packages, lists, ipset 22,748, Redis/PubSub, services/listeners, SSL key hashes/modes (identical pre/post), Corefile templates, DNS baseline, device flags persisted; 0 failed units/OOM/NRestarts; UI/API/TLS-forwarder/filter smoke pass post-reboot; overlay/VM/serial copied and run dir purged |

Notes/limits for this run:

- Pattern ads/tracker filters apply to subresources (script/image/iframe):
  top-level `http(s)://telemetry.001-studio.com/` returns origin 308/404 and
  `https://trackersimulator.org/` returns origin 200 in this 4.3.0 image, while
  the corresponding script/image subresources are blocked with
  `307 about:blank` / empty iframe; M1 document requests are blocked with
  `EBLKR_BLOCKED_MALWARE`. Filter smoke therefore covers M1, originals and
  subresource filters (plus #516 behavior), not a top-level ads-document block.
- Startup `[ERROR]` log lines for `squid_reconfigure` missing prepared
  `squid-eblocker.conf`/`ssldomainwhitelist` are the known benign first-boot
  messages; filter/cache load errors are 0.
- `unbound` root trust anchor key file is present (`/var/lib/unbound/root.key`,
  initialized by Unbound start; `unbound-anchor` tool/package installed, no
  separate systemd service unit).
- The 4.3.0 VM smoke did not re-run the full 4.2 fresh-overlay matrix (E2E
  21/21, blocked pages 12/12, SafeRichText, Backup v7, PnP/Pause, destructive
  update install, factory reset, LAN/TAP/bridge routing, cloud registration,
  Mobile/VPN/Tor). Those remain covered by earlier 4.2 evidence for the
  previous image and by the unit/integration suites for 4.3.0; the dedicated
  4.3.0 tests/evidence are under `/var/lib/eblocker-vm/evidence/4.3.0/`.
- No 4.3.0 Raspberry Pi image was built or booted; the latest RPi image
  remains `4.2.0.20261221103325`. VM 106 and other running VMs/containers were
  not modified.
