# Proxmox VM 106 (`eblocker-vm`) – Acceptance Test Report

Date: 2026-12-19
Host: Proxmox `node01` (10.0.17.253)
VM: 106 `eblocker-vm`, `intern1`, MAC `BC:24:11:EB:4C:01`, 2 vCPU, 4 GB RAM, 9 GB disk
Static network: `10.0.17.90/24`, gateway `10.0.17.254`
Snapshot: `pre-test-clean` (created before the tests; rollback via `qm rollback 106 pre-test-clean` reverts all test changes including SSL and APT/ShieldPM changes)

## Result summary

| Area | Result |
| --- | --- |
| Boot / platform | Debian 12 (kernel 6.1.0-59-cloud-amd64), KVM, Debian genericcloud image, QGA active, 0 failed units |
| Packages | 401 installed; eblocker-icapserver/ui/baseconfig/certvalidator `4.1.2.20261218170058`; squid 7.2-2; coredns 0.9-3; libexpat1 upgraded to `2.5.0-1+deb12u6` during test |
| License / setup | Local FAMLFT license, `registrationState=OK_UNREGISTERED`, `localMode=true`, `setupRequired=false`; no cloud/SSH/root login |
| Web UI | 5 SPAs + admin pages HTTP & HTTPS, desktop & mobile: 24/24 targets each without console/page errors; 38/38 routes loaded (VPN details route redirects to valid `/anonymization/vpn` list page); update, license, devices, HTTPS, network pages verified interactively |
| Controlbar | Pause confirmation dialog -> dashboard pause popup -> paused for 300 s (`paused=true, enabled=false`) -> STOP PAUSE -> resumed (`paused=false, enabled=true`), verified in admin API; 0 errors |
| Updates | CHECK NOW found Debian security update `libexpat1`; **UPDATE NOW** ran `eblocker-updater` (apt-get dist-upgrade) successfully, installed `libexpat1 2.5.0-1+deb12u6`, no reboot required (no `/run/reboot-required`), error log 0 bytes; subsequent CHECK NOW shows `No updates available` |
| HTTPS / SSL | Enabled via admin API (`POST /api/adminconsole/ssl/status`) with CA options (CN `My eBlocker`, 36 months); HTTPS 3443 serves all 5 SPAs (200); TLS cert SAN includes `IP:10.0.17.90`, `DNS:eblocker.box`, `DNS:controlbar.eblocker.org`; CA cert downloadable (1200 bytes, SHA-256 `B6:57:18:...:6C:A9`), identical via HTTP/HTTPS and for different LAN clients; HTTPS verifies with downloaded CA; dashboard SSL self-test port 3001 active (200) |
| APT repository | Changed to `https://10.0.17.138/eblocker` (see below); apt update / policy / updates-check succeed and connect to `10.0.17.138`, no OPNsense/DNS hairpin; 0 pending upgrades |
| DNS / traffic | CoreDNS on 127.0.0.1 resolves domains; transparent HTTP through eBlocker (temporary host route via gateway 10.0.17.90) returned 200, HTTPS returned 200; temporary route removed; explicit proxy port 3128 is not an intended client interface (requests to 127.0.0.1 unknown device; timed out) |
| Backup | Export `.eblcfg` with password: 11,639 bytes, SHA-256 `90f04fa7...a36d9`, 12 JAR entries, manifest **v7** schema 48, signed/authenticated (`HmacSHA256`, PBKDF2 120000) + AES-256-GCM; upload + verify with correct password 200 `warnings=[]`; wrong password 400 `adminconsole.config_backup.error.invalid_password`; import/restore not re-run here (round-trip verified previously in docs/VM_LIFECYCLE_VERIFICATION.md; known side effect resets device IPs) |
| Security/API | No token 401 `error.token.none`, corrupt token 401 `error.token.corrupt`, dashboard/controlbar tokens rejected on admin routes 401 `error.token.invalidContext`; admin routes 200 with admin token; root locked, no sshd, no cloud-init, no SSH host keys/authorized_keys |
| Reboot persistence | Real reboot: boot ID `99bbd404...` -> `2d97d3b2...`; ~19 s HTTP downtime; after boot static IP, SSL=true (same cert/CA), local license, devices, APT IP URL, local CA, libexpat1, keystore/JWT hashes unchanged; 0 failed units |
| Known image limitations | EasyList/malware filter data missing -> expected log warnings (`missing filter resource`, `failed to update malware filter`, `Could not check whether filters ... need to be updated`); no paid/full filter list data; Tor service active but Tor egress not verified; Mobile/VPN/UPnP not configured/tested here |

## APT URL / CA change (2026-12-19)

User requested eBlocker APT URL on LAN IP `10.0.17.138` because OPNsense does not handle same-network access via the public name/DNS hairpin.

### VM guest (`10.0.17.90`)

* `/etc/apt/sources.list.d/eblocker-apt.list`:
  `deb [signed-by=/etc/apt/keyrings/eblocker-apt.gpg] https://10.0.17.138/eblocker stable main`
  (backup of previous file: `/root/eblocker-apt.list.before-10.0.17.138`)
* New local CA installed in system trust store:
  `/usr/local/share/ca-certificates/eblocker-apt-lan-ca.crt` -> installed as
  `/etc/ssl/certs/eblocker-apt-lan-ca.pem` (`update-ca-certificates` run);
  subject `CN=eBlocker APT LAN CA 10.0.17.138`,
  SHA-256 `B8:A3:8C:F1:48:7D:90:24:FC:F2:BD:74:50:99:A3:99:8B:F0:A7:B4:AA:9C:92:94:81:8B:FE:17:0A:61:E1:BC`,
  valid until 2036-12-16.
* `/etc/hosts` mapping `10.0.17.138 apt-eblocker.clawsucht.eu` remains harmlessly as fallback but is no longer used by APT.
* Server certificate: `CN=10.0.17.138`, issuer `CN=eBlocker APT LAN CA 10.0.17.138`,
  SAN `IP Address:10.0.17.138, DNS:apt-eblocker.clawsucht.eu`, valid until 2031-12-18.

### ShieldPM (`10.0.17.138`, Proxmox LXC 104)

* Generated internal CA + server cert/key under `/data/tls/eblocker-apt-lan/`
  (`ca.crt`, `ca.key`, `server.crt`, `server.key`, `ext.cnf`; keys 0600).
* Replaced default self-signed `dummycert.pem`/`dummykey.pem` with the new server cert/key
  (required because clients connecting to an IP literal send no SNI and get the default-server cert);
  originals backed up in LXC at `/root/shieldpm-apt-ip-backup-20261219/`.
* Added server block to `/data/custom_nginx/http.conf` for `server_name 10.0.17.138`
  listening on 443 (HTTP 80 still 308 -> HTTPS), proxying `/eblocker/` to `http://10.0.17.83:18090`;
  old `http.conf` backed up in the same backup directory.
* `nginx -t` OK, `nginx -s reload` done; existing `apt-eblocker.clawsucht.eu` proxy host unchanged and still works.
* Verified: `https://10.0.17.138/eblocker/dists/stable/InRelease` -> 200, cert verifies against local CA; apt update, `updates-check`, UI CHECK NOW all use `10.0.17.138`.

## Evidence files

* `guest/` baseline, update pre/post, reboot pre/post, net-tests, final-state
* `api/` ssl-enable, https-verification, token-security, final-state
* `backup/` exported backup, export/verify results
* `ui/` logs and JSON for visual matrices, navigation, functional pages, controlbar pause, update install/check
* `screenshots/` desktop/mobile screenshots (baseline HTTP, after SSL HTTP, HTTPS)
* `scripts/` Playwright/API test scripts used
* `json/` visual matrix results (`baseline-visual.json`, `after-ssl-visual.json`, `https-visual.json`)

## Addendum 2026-12-19: filter lists integrated, automatic updates, crypto cache fix

* `eblocker-lists 3.1.0~daily+20261219152326` (built from `../eblocker-lists`)
  was published to the local signed APT repository and installed on VM 106:
  `/opt/eblocker-lists` 161 MB (`lists`, `lists-source`, 28
  `squidblacklist.org` filter/bloom files, `scriptlets` 56 files),
  `/opt/eblocker-icap/conf/easylist` 6.4 MB (8 EasyList/uBO/CSV files),
  `/var/cache/eblocker-icap/domainblacklist` 146 MB, Redis
  `lists-version=20261219152326`, 15 filter-list metadata entries via
  `/api/adminconsole/filterlists`.
* Filtering verified (device 10.0.17.83, HTTP/HTTPS via temporary host route
  through 10.0.17.90, route removed afterwards):
  `trackersimulator.org`, `pagead2.googlesyndication.com`,
  `google-analytics.com`, `googletagmanager.com` returned eBlocker block
  placeholders (HTTP and HTTPS with eBlocker CA; dashboard stats show
  TRACKERS/ADS blocked) while `example.com` passed. Default Plug&Play DNS
  mode (device SSL disabled) blocked `doubleclick.net`,
  `google-analytics.com`, `googletagmanager.com` to `169.254.93.109` while
  `example.com` resolved normally.
* Parental control verified: temporary child user `PC Test Child` (profile 3,
  lists 0/2/5/11) assigned to the device; eBlocker DNS returned
  `169.254.93.109` for `pornhub.com`/`thepiratebay.org`; after reverting the
  device to user 107 and deleting the test user they resolved normally again.
* Automatic list update verified end-to-end: published
  `3.1.0~daily+20261219152326`, set automatic update window 16:26-16:28,
  updater installed 68.9 MB from `https://10.0.17.138/eblocker` at 16:26:27
  (errors log 0 bytes, no reboot), `lists-version=20261219152326`, lists copied
  to `conf/easylist`; default window 02:30-04:30 restored. Daily server-side
  refresh: `tools/apt-server/refresh-eblocker-lists.sh` + cron
  `/etc/cron.d/eblocker-lists-refresh` (01:30).
* Bug found and fixed: >20 MB encrypted filter caches failed to load with
  Jackson `StreamConstraintsException` (`failed to load 3/4`, full list
  re-parse ~134 s on boot) because `eblocker-crypto 2.9.7` used Jackson's
  default 20 MB string limit. `eblocker-crypto 2.9.8` (local commit `fe4bb98`)
  raises `StreamReadConstraints.maxStringLength` in `JSONCryptoHandler`;
  eblocker packages rebuilt as `4.1.2.20261219154847` (only
  `eblocker-crypto-2.9.8.jar` packaged). On VM 106 cache reload after restart:
  `FilterManager/init` 1.7 s, 0 `failed to load`, HTTP/HTTPS blocking still
  active. New distributable image
  `eblocker-vm-4.1.2.20261219154847-amd64.{qcow2,vdi,vmdk}` built and verified
  (first boot HTTP 19 s, core 70 s, lists-version 20261219152326, 0 failed
  units; second boot HTTP 17 s, core 34 s, 0 `failed to load`; UI shows
  `Blocker Lists Version 2026-12-19-15-23-26`, update check no updates).
  Evidence: `/var/lib/eblocker-vm/evidence/vm-image/verify-lists-*.txt`,
  `guest/lists-reload.txt`, `guest/filter-cache-crypto-test.txt`,
  `guest/auto-update-test.txt`, and `docs/VM_IMAGE.md` / `docs/APT_SERVER.md`.
