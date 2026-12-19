# KVM Verification VM (Debian Bookworm)

Date: 2026-12-18. Status: running and verified; the persistent main VM was
updated to the final integrated package set `4.1.2.20261218170058` (see §6;
local cloud-free FAMLFT license, backup v7/F4, jdeb version alignment and
signed local APT repository).
This document describes the persistent KVM-accelerated Debian 12 VM that
complements the Docker test device in
[ON_DEVICE_VERIFICATION.md](ON_DEVICE_VERIFICATION.md). Unlike the Docker
environment, the VM runs the real `eblocker-squid`, `eblocker-coredns` and
`eblocker-network-tools` binaries built for Bookworm/amd64, with real systemd
services and a real reboot cycle.

Scope: verification of the modernization points using real components (Squid,
CoreDNS, network tools), disposable KVM clones for destructive lifecycle,
router UPnP/UPnP-lab, browser/iframe/first-run flows and PBKDF2 latency. PAT
revocation/history remains outside the scope of this VM. Detailed verification
records and fixes are in
[VM_LIFECYCLE_VERIFICATION.md](VM_LIFECYCLE_VERIFICATION.md) /
[VM_LIFECYCLE_FIXES.md](VM_LIFECYCLE_FIXES.md),
[VM_UPNP_VERIFICATION.md](VM_UPNP_VERIFICATION.md) /
[VM_UPNP_FIXES.md](VM_UPNP_FIXES.md), and
[VM_BROWSER_VERIFICATION.md](VM_BROWSER_VERIFICATION.md) /
[VM_BROWSER_FIXES.md](VM_BROWSER_FIXES.md).

The distributable appliance image build (seedless boot, no SSH/cloud-init,
per-install keystore secrets generated on first boot, factory-reset state,
qcow2/VDI/VMDK artifacts) is described in [VM_IMAGE.md](VM_IMAGE.md) and
built by [`tools/vm/build-vm-image.sh`](../tools/vm/build-vm-image.sh).

## 1. Architecture and host paths

The VM is managed from the host outside the repository; no VM disk, SSH key or
secret is committed.

| Item | Value |
| --- | --- |
| Host | Debian 13 (trixie), `/dev/kvm`, QEMU `10.0.13` (KVM acceleration, `-cpu host`) |
| Base image | Debian 12 `genericcloud` amd64 qcow2 (`cloud.debian.org`), SHA-256 `bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb` |
| VM disk | qcow2 overlay on the base image, 40 GiB virtual size, `cache=writeback` |
| Resources | 4 vCPU, 4096 MiB RAM, virtio disk/NIC/entropy |
| Guest | Debian 12 (bookworm), kernel `6.1.0-59-cloud-amd64`, hostname `eblocker-vm` |
| Host ports (loopback only) | `127.0.0.1:22022 -> 22` (SSH), `127.0.0.1:23000 -> 3000` (HTTP), `127.0.0.1:23443 -> 3443` (HTTPS) |
| Console | serial socket and append-only log (see below), systemd getty on `ttyS0` |

Host file layout:

| Path | Purpose |
| --- | --- |
| `/var/lib/eblocker-vm/images/debian-12-genericcloud-amd64.qcow2` | immutable cloud base image (backing file; keep it) |
| `/var/lib/eblocker-vm/images/seed.iso` | cloud-init NoCloud seed (hostname, `eblocker` user, public SSH key) |
| `/var/lib/eblocker-vm/disks/eblocker-vm.qcow2` | persistent 40 GiB VM overlay disk |
| `/var/lib/eblocker-vm/ssh/` | SSH key pair (`eblocker-vm_ed25519`, mode 0600) and `known_hosts` |
| `/var/lib/eblocker-vm/cloud-init/` | `user-data` and `meta-data` used to build the seed ISO (public key only) |
| `/var/lib/eblocker-vm/run/` | QEMU pidfile, serial socket (`serial.sock`), monitor socket (`monitor.sock`) |
| `/var/lib/eblocker-vm/logs/serial.log` | console log (boot/fallback evidence) |
| `/var/lib/eblocker-vm/logs/build/` | build logs and provenance for the real component packages |
| `/var/lib/eblocker-vm/debs/` | all eight local `.deb` packages (four app + four real ecosystem packages) and `SHA256SUMS` |
| `/var/lib/eblocker-vm/evidence/` | captured verification evidence (`verification.txt`, `e2e-vm.log`, console attach test) |

QEMU is started headless as a daemon with `-enable-kvm -cpu host -smp 4 -m 4096`,
virtio disk/NIC/entropy, user-mode networking with the three loopback-only
`hostfwd` rules, MAC `52:54:00:eb:10:01`, a serial chardev socket with logfile
(`logs/serial.log`), a monitor UNIX socket, and `-pidfile run/qemu.pid`.

## 2. Access and helper

All commands go through the repository helper (it reads the private key from
the VM directory at runtime and contains no secrets):

```sh
tools/vm/eblocker-vm.sh start      # start headless in the background
tools/vm/eblocker-vm.sh status     # exit 0 running, 3 stopped
tools/vm/eblocker-vm.sh ssh        # interactive SSH as eblocker@127.0.0.1:22022
tools/vm/eblocker-vm.sh ssh 'ip -br link'
tools/vm/eblocker-vm.sh console    # serial console (exit with Ctrl-])
tools/vm/eblocker-vm.sh stop       # graceful SSH/ACPI shutdown with fallbacks
tools/vm/eblocker-vm.sh restart
```

Defaults and every override (`EBLOCKER_VM_DIR`, `EBLOCKER_VM_DISK`,
`EBLOCKER_VM_SEED_ISO`, `EBLOCKER_VM_SSH_KEY`, `EBLOCKER_VM_SSH_USER`,
`EBLOCKER_VM_BIND`, `EBLOCKER_VM_SSH_PORT`, `EBLOCKER_VM_HTTP_PORT`,
`EBLOCKER_VM_HTTPS_PORT`, `EBLOCKER_VM_CPUS`, `EBLOCKER_VM_MEMORY_MB`,
`EBLOCKER_VM_MAC`, run/log paths, `EBLOCKER_VM_STOP_TIMEOUT`) are documented by
`tools/vm/eblocker-vm.sh help`. Host prerequisites are `qemu-system-x86`,
`qemu-utils`, `openssh-client`, `socat` (console) and `python3` (monitor
commands; serial log and QMP monitor are the fallback when SSH is unavailable).

* **SSH:** user `eblocker` (uid/gid 1000) with passwordless `sudo`, locked
  password and only the public key from the seed ISO in `authorized_keys`. The
  default cloud user `debian` was removed; `root` stays locked.
* **Serial console:** `ttyS0` getty is configured for automatic local login as
  `eblocker` (`/etc/systemd/system/serial-getty@ttyS0.service.d/autologin.conf`)
  so the console remains usable when SSH is not. The serial and monitor sockets
  are local UNIX sockets created by QEMU in the host's `/var/lib/eblocker-vm/run`.
* **Endpoints:** `http://127.0.0.1:23000/` and
  `https://eblocker.box:23443/` (map `eblocker.box` to `127.0.0.1`, or use
  `curl --resolve eblocker.box:23443:127.0.0.1`; certificate verify with
  `/opt/eblocker-icap/keys/ssl/eblocker.cert` inside the guest).
* **Boot warm-up:** allow roughly 15-30 s after `start` or reboot before
  checking services. `icapserver` starts first, applies firewall/network rules
  and reconfigures/starts Squid. On the observed boot Squid briefly failed in
  the first seconds because `certvalidator` was not yet listening, then
  `icapserver` started it cleanly; after warm-up all units were `active` and no
  unit was failed. `status` reports only the QEMU process.

## 3. Guest network and provisioning

The cloud image originally named the virtio NIC `ens2` and used cloud-init with
`systemd-networkd`/`systemd-resolved`. For eBlocker the guest was converted to:

* kernel command line `... net.ifnames=0 biosdevname=0 ...` (GRUB updated with
  `update-grub`), so the interface is `eth0`;
* `ifupdown` with `/etc/network/interfaces` (`auto eth0`, `iface eth0 inet dhcp`)
  and `networking.service` enabled; `cloud-init` network configuration disabled
  via `/etc/cloud/cloud.cfg.d/99-disable-network-config.cfg`, netplan configs
  removed, `systemd-networkd` and `systemd-resolved` stopped and disabled;
* QEMU user networking (`10.0.2.15/24`, gateway `10.0.2.2`);
* `/etc/dhcp/dhclient.conf` adds `supersede domain-name-servers 8.8.8.8,
  1.1.1.1;` because the QEMU slirp DNS proxy could not use the host's
  IPv6-only resolver. After eBlocker starts it creates
  `/opt/eblocker-icap/conf/eblocker/eblocker-dns.enabled`, its dhclient hook
  stops DHCP nameserver updates, and eBlocker writes `/etc/resolv.conf` with
  `nameserver 127.0.0.1`. eBlocker's iptables `OUTPUT` rule redirects UDP 53 on
  loopback to CoreDNS on port 5300, so local DNS resolution works
  (`getent hosts example.com`).
* eBlocker's firewall uses `DNAT` for DNS, HTTP/HTTPS and device interception.
  Forwarded host traffic enters `eth0` with slirp source `10.0.2.2` (in
  `10.0.0.0/8`), so SSH and the published HTTP/HTTPS ports remain reachable
  under eBlocker's input rules.

Provisioning steps (all host-side artifacts are outside the repository):

1. Install host packages (`qemu-system-x86`, `qemu-utils`, `cloud-image-utils`,
   `socat`), download and verify the Debian 12 genericcloud image, create the
   40 GiB overlay, generate the SSH key pair and cloud-init seed (`users:
   eblocker`, `sudo: ALL=(ALL) NOPASSWD:ALL`, `lock_passwd: true`, public key,
   `hostname: eblocker-vm`).
2. Boot, verify SSH, convert networking as described above, install `ifupdown`,
   add the serial getty autologin drop-in, reboot and confirm `eth0` + SSH.
3. Install Bookworm runtime packages (`default-jre-headless`, `redis-server`,
   `unzip`, `isc-dhcp-client`, `isc-dhcp-server`, `tshark`, `openvpn`, `ipset`,
   `sysstat`, `netcat-openbsd`, `curl`, `traceroute`, `iputils-ping`, `procps`,
   `tor`, `tor-geoipdb`, `net-tools`, `iptables-persistent`, `iptables`,
   `iproute2`, `ca-certificates`, `sudo`, `kmod`, `logrotate`, plus `cron` which
   the cloud image lacks).
4. Provision list data like the Docker test device under
   `/opt/eblocker-lists/`: `appModules.json` and
   `parentalcontrol-search-engines.json` from `eblocker-lists`, empty
   `intermediate.pem`, `[]` placeholders for the malware/parental-control JSON
   lists, and `/opt/eblocker-lists/news/daily-news.json` containing `[]`.
5. Install the eight local `.deb` packages from `/home/eblocker/staging/debs`
   with non-interactive `apt-get install` (debconf preseed for `tshark` and
   `iptables-persistent`). The first `eblocker-baseconfig` configure failed in
   its logrotate diversion step (`dpkg-divert ... /etc/cron.hourly/logrotate:
   No such file or directory`) because the cloud image lacked
   `cron`/`/etc/cron.hourly`; after installing `cron`, `dpkg --configure -a`
   completed cleanly. The package's `isc-dhcp-server` start failed harmlessly
   before eBlocker's DHCP defaults were active; it was then disabled via
   `/opt/eblocker-icap/scripts/dhcpd-disable` (DHCP server disabled by default)
   and its failed state cleared.
6. Activate the built-in offline fallback license as in
   [ON_DEVICE_VERIFICATION.md](ON_DEVICE_VERIFICATION.md) §7: back up
   `/etc/hosts`, temporarily map `my.eblocker.org` to `127.0.0.1`, restart
   `icapserver`, confirm `setup/info` reports `registrationAvailable:false`,
   POST `{"fallbackRegistration":true,"deviceName":"eBlocker VM"}` to
   `/api/adminconsole/registration`, then restore `/etc/hosts` and restart
   `icapserver`. No `my.eblocker.org` override remains.
7. Enable HTTPS through the admin API: read defaults from
   `GET /api/adminconsole/ssl/rootca/options` (CN `eBlocker VM`, 36 months) and
   POST `/api/adminconsole/ssl/status` with `enabled:true` and those
   `caOptions`. `icapserver` binds `*:3443`, creates the CA/server keystores
   under `/opt/eblocker-icap/keys/ssl/` and certvalidator validates origin
   certificates.
8. Install a test client device through the real ARP Redis channel (as in the
   Docker test device): publish `arp:in` message
   `2/a1b2c3d4e5f7/10.0.2.50/52550a000202/10.0.2.2`, then rename the resulting
   device via the admin API to `VM Test Device` and enable its `sslEnabled`
   flag (this writes `10.0.2.50` into `/etc/squid/sslclients`).
9. To exercise token-revocation checks, a temporary random admin password was
   enabled and immediately disabled again via
   `/api/adminconsole/authentication/{enable,disable,login/ADMINCONSOLE}` with
   `X-Forwarded-For: 10.0.2.50` (allowed because the request comes from
   loopback). The password is not stored; `consolePassword` is unset and the
   admin API still reports `passwordRequired:false`. The revocation epoch is 2.

## 4. Real components versus deviations

All three external eBlocker components were built inside a disposable
`debian:bookworm` builder container (GCC 12.2, Bookworm libraries) and installed
as native `amd64` packages. No dummy package is installed. After copying build
logs and packages, the builder container and its base image were removed.

| Package | Source | Build notes | Result |
| --- | --- | --- | --- |
| `eblocker-network-tools 2.4.4` | `eblocker/eblocker-network-tools`, branch `develop`, commit `820a200` | `dpkg-buildpackage -us -uc -b`; no source changes. The clean builder needed a system group `icapd` (`groupadd --system icapd`) for `dh_fixperms` (`script_wrapper` setuid `root:icapd`). | Real ELF binaries `arp_read`, `arp_write`, `dhcp_discover`, `script_wrapper`; `arpread`/`arpwrite` units active on `eth0`. |
| `eblocker-coredns 0.9-3` | `eblocker/eblocker-coredns`, branch `develop`, commit `5d5fc03` | `ARCH=amd64 make package`; `go.mod` requires Go 1.22.5, so Go 1.22.5 was installed in the Bookworm builder (`CGO_ENABLED=0`). | Real CoreDNS 1.11.3 static binary; `eblocker-coredns.service` active, listening on TCP/UDP 5300. |
| `eblocker-squid 7.2-2` and `eblocker-squid-common 7.2-2` | `eblocker/eblocker-squid`, branch `eblocker/develop`, commit `4e6eed5` | Bookworm build dependencies installed with `mk-build-deps`; `dpkg-buildpackage -us -uc -b -j16`. Source contains the eBlocker fork changes (`src/ssl/eblocker.cc`, `src/ssl/eblocker.h`, `Requires=certvalidator.service`). No Debian stock Squid fallback was needed. | Real Squid 7.2 (OpenSSL 3.0.22); `squid.service` active, listening on 3128 (intercept), 3130 (HTTPS intercept/ssl_bump) and 8080. |
| `eblocker-icapserver`, `eblocker-certificate-validator`, `eblocker-baseconfig`, `eblocker-ui` | local `target/*.deb` from this repository (`4.1.2`, filename timestamp `20261218082506`) | Installed unchanged; Java 17 runtime OpenJDK `17.0.21.1`. | `icapserver`, `certvalidator`, `redis-server`, `tor@eblocker`, `arpread`, `arpwrite` active. |

The source trees were not modified for any component. Build logs and exact
package checksums are in `/var/lib/eblocker-vm/logs/build/` and
`/var/lib/eblocker-vm/debs/SHA256SUMS`.

Known limitations/deviations:

* **UPnP / router on the main VM:** QEMU user networking (slirp) has no UPnP
  IGD, so the persistent main VM still has no UPnP router peer. Router UPnP was
  verified separately on a TAP/bridge clone with an emulated IGD and real LAN
  client via `tools/vm/upnp-lab.sh` (see
  [VM_UPNP_VERIFICATION.md](VM_UPNP_VERIFICATION.md) and
  [VM_UPNP_FIXES.md](VM_UPNP_FIXES.md)); real hardware routers/MiniUPnPd remain
  outside this lab.
* **Real LAN clients:** the VM's only NIC is QEMU slirp. `arpread`/`arpwrite`
  are active on `eth0`, and the test client (`VM Test Device`, `10.0.2.50`) was
  added through the documented `arp:in` Redis channel rather than physical LAN
  ARP. Squid/ICAP/ssl_bump were exercised using a temporary `10.0.2.50` loopback
  alias as client source (removed afterwards).
* **List data:** as on the Docker test device, only `appModules.json` and
  `parentalcontrol-search-engines.json` are populated. The optional easylist
  files are absent (10 "missing filter resource" errors at startup) and the `[]`
  malware placeholders trigger 2 "failed to update malware filter" warnings.
  These are list-data gaps, not service failures.
* **DHCP server:** disabled by default via eBlocker's `dhcpd-disable`; the
  package's initial failed start in the empty cloud environment is cleared.

## 5. Verification results (2026-12-18)

Captured evidence is host-local under `/var/lib/eblocker-vm/evidence/`
(`verification.txt`, `e2e-vm.log`). Summary of verified results:

| Area | Result |
| --- | --- |
| KVM boot | `systemd-detect-virt` = `kvm`, AMD-V/KVM hypervisor, Debian 12, kernel `6.1.0-59-cloud-amd64`, hostname `eblocker-vm`. |
| SSH / console | helper SSH login as `eblocker@eblocker-vm`; serial console attaches and shows the autologin shell; console log at `/var/lib/eblocker-vm/logs/serial.log`. |
| Interface / network | `ip -br link`: `lo` and `eth0` only; cmdline contains `net.ifnames=0 biosdevname=0`; `/etc/network/interfaces` uses `eth0 inet dhcp`; `networking`/`ssh` active; `systemd-networkd`/`systemd-resolved` inactive. |
| Packages | `eblocker-*` app 4.1.2, `eblocker-coredns` 0.9-3, `eblocker-network-tools` 2.4.4, `eblocker-squid`/`common` 7.2-2, OpenJDK 17.0.21.1, Redis 7.0.15, Tor 0.4.9.11. |
| Real binaries | `squid -v` = 7.2; `eblocker-coredns -version` = CoreDNS 1.11.3/Go 1.22.5; `/opt/eblocker-network/bin/*` are real ELF binaries, `script_wrapper` is setuid `root:icapd`. |
| Units | `squid`, `eblocker-coredns`, `certvalidator`, `icapserver`, `redis-server`, `tor@eblocker`, `arpread`, `arpwrite`, `networking`, `ssh` all `active` and `enabled`; `systemctl --failed` empty. |
| Ports | Java 3000/3443; Squid 3128/3130/8080; CoreDNS 5300 TCP+UDP; certvalidator 127.0.0.1:7443; Tor control 127.0.0.1:9051; Redis 127.0.0.1:6379; sshd 22. |
| Web/UI over host forwards | HTTP `127.0.0.1:23000` and HTTPS `eblocker.box:23443` return 200 for `/setup/`, `/advice/`, `/controlbar/`, `/dashboard/`, `/settings/`. |
| License / auth state | `registrationState=OK_UNREGISTERED`, `FAMLFT` (`WOL,BAS,PRO,FAM`), `setupRequired=false`, `registrationAvailable=true`; SSL enabled and certs ready; admin password disabled (`passwordRequired=false`, no `consolePassword` key); token epoch 2; no `/etc/hosts` override. |
| CoreDNS | DNS queries to `127.0.0.1:5300` resolve `example.com` (`rcode=0`, 2 answers) and local `eblocker.box` (`rcode=0`, 1 answer); `getent hosts example.com` works via `127.0.0.1` redirect. |
| Squid + ICAP + certvalidator | From client source `10.0.2.50`: HTTP through Squid `:8080` returned 200 (8468 bytes); HTTPS through Squid ssl_bump returned 200 verified against the eBlocker CA, TLS issuer `CN=eBlocker - eBlocker VM - 2026/12/18`; certvalidator log records validator connections from `127.0.0.1`. |
| Reboot persistence | helper `stop` then `start` performed a real shutdown/boot (~6 s shutdown); after warm-up: `eth0`, SSH, HTTP/HTTPS, all units active, no failed units, license/SSL keys/device (`VM Test Device`, `ssl=true`), token epoch 2 and CoreDNS resolution preserved. |
| Playwright E2E | `npm run test:e2e` against the VM through an SSH tunnel (`E2E_BASE_URL=http://127.0.0.1:33000`, `E2E_HTTPS_URL=https://eblocker.box:33443`, `E2E_XFF_DEVICE_IP=10.0.2.50`, `E2E_DEVICE_NAME='VM Test Device'`, `E2E_EXPECTED_TV=2`, temporary `E2E_JWT_SIGNING_KEY_FILE` removed afterwards): **21/21 tests passed** (all five SPAs over HTTP/HTTPS, headers/CSP/HSTS, auth/token contexts/stale `tv`, dashboard narrowing, authenticated admin pages including the device list). |
| Log check | No unexpected service failures. Remaining log entries are the known list-data gaps above and one handled boot line `squid_reconfigure: Squid was not running...starting it`; certvalidator log has 0 warnings/errors; Tor bootstrapped 100%. |

The E2E suite was run from the host over an SSH tunnel instead of QEMU
`hostfwd` directly because `X-Forwarded-For` is only trusted from loopback by
default (a `hostfwd` connection arrives in the guest from the slirp gateway
`10.0.2.2`). The application code, data and browser behavior are identical; the
suite was not weakened or modified. Before the token-epoch check was exercised,
the suite passed 20/21 with the `tv=0` test skipped by design; after the
temporary password enable/disable made the epoch 2, all 21 passed.

## 6. Verification status and how to use the VM

The verification points originally prepared for the VM have now been exercised
on disposable overlays or the dedicated UPnP/browser labs; the persistent main
VM was never reset and only received package upgrades. Evidence directories
remain under `/var/lib/eblocker-vm/evidence/`.

### 6.1 Completed verification and fixes

* **Backup/restore, factory reset, password reset across real reboot, PBKDF2
  latency:** verified on disposable clones of
  `baseline-eblocker-vm.qcow2` (`evidence/lifecycle/`). Factory-reset findings
  F1 (deleted per-install `registration-truststore.jks`), F2
  (`/etc/resolv.conf` unreadable by `icapd` + empty-nameserver index error) and
  F7 (serial-console progress markers) were fixed and re-verified on a fresh
  clone (`evidence/lifecycle-fix/`; see
  [VM_LIFECYCLE_FIXES.md](VM_LIFECYCLE_FIXES.md)). `F4` browser/network state
  after reset was also confirmed on the new backend package
  (`evidence/ui-fix/`). PBKDF2 timing was measured with 4 vCPUs and with 1 vCPU
  at 50%/25% throttling (worst login ~0.6 s, password change ~0.95 s). Real
  weak appliance hardware (e.g. Raspberry Pi) is still a hardware follow-up.
* **Router UPnP and real LAN clients:** verified with the TAP/bridge router lab
  (`tools/vm/upnp-lab.sh`, `evidence/upnp/`). The rejected
  `DeletePortMapping` bug (`==` identity check, INFO-level failure log) and
  the concurrent `UserService` listener `ArrayList` race were fixed and
  re-verified (`evidence/upnp-fix/`; see [VM_UPNP_FIXES.md](VM_UPNP_FIXES.md)).
  The lab uses an emulated UPnP IGD and network-namespace client, not a
  physical WiFi/Ethernet router.
* **Browser, iframe, visual and first-run verification:** completed on a
  fresh clone with the real Chromium/Playwright harness
  (`tools/vm/visual-check.mjs`, `evidence/ui/` and `evidence/ui-fix/`). UI
  findings F2 (cross-site iframe Pause handoff), F3 (offline fallback license
  display), F5 (blocked-page search gap) and the lifecycle-backed F4 first-run
  network state were fixed and verified; 48/48 visual targets, 80/80
  interactive/iframe checks, 10/10 license checks and 12/12 blocked-page
  checks passed (see [VM_BROWSER_FIXES.md](VM_BROWSER_FIXES.md)). UI-F6
  mobile polishing (heading wrap, settings header wrapping, 44 px touch
  targets, CLS) and backup-dialog contract alignment were fixed and verified
  in [VM_UI_F6_FIXES.md](VM_UI_F6_FIXES.md) (mobile CLS 0.1146→0, clipped
  titles 4→0, small targets 71→0, 48/48 visual targets).
* **Authenticated backups v6, backup API errors and session-IP fix
  (F3/F5/F6):** fixed and verified live on a fresh KVM clone with the final
  packages; see [VM_BACKUP_SECURITY_FIXES.md](VM_BACKUP_SECURITY_FIXES.md) and
  [adr/0015-authenticated-configuration-backups.md](adr/0015-authenticated-configuration-backups.md).
  Live clone checks: **65/65 API** (v6 manifest/MAC/key-check, tamper/downgrade
  rejection, wrong/missing password, upload 400 `corrupted`/
  `unsupported_version`, legacy opt-in, `includeKeys=false` key-hash
  invariance, restore effect, F6 `executeReset` 401 reboot-required and
  enable/disable 200 with unknown IP) and **37/37 Playwright UI** (export
  password required; v6 password visible+required even with `includeKeys=false`;
  valid v6 verify/import; tampered v6 EN/DE integrity message; legacy warning,
  confirmation checkbox and verify; no page/CSP/asset/unexpected console
  errors). Evidence: `evidence/backup-security/` (`02-api-f3-f5-f6.log`,
  `03-ui-backup-artifacts.txt`, `04-ui-backup-flow.json`, `ui/*.png`).
  The disposable clone overlay was stopped and removed afterwards.
* **Backup format v7 and F4 fix (SEC-30/SEC-24):** exports now use format v7
  (PBKDF2-HmacSHA256 120,000 iterations, random 32-byte salt, domain-separated
  auth/encryption keys, AES-256-GCM per value with 12-byte IV/128-bit tag and
  `Backup-Encryption-*` manifest metadata bound into the HMAC); v6 archives
  remain readable via the v6 scheme and legacy v1–v5 still need explicit
  `allowUnsigned=true`. Passwordless-backup restore deletes the current admin
  password and always revokes all tokens (epoch advances). Fresh-clone live
  verification: **63/63 API checks** (v7 manifest/auth/encryption fields,
  tamper `integrity_failed` no state change, wrong/missing password,
  `includeKeys=false` key-hash invariance, valid restore; F4 enable password
  epoch 3→4 then import -> 200, password cleared, epoch 4→5, pre-import token
  401, fresh token tv=5, data restored) and **15/15 Playwright v7
  backup-dialog checks** (export password, tamper integrity error, verify +
  import, password mandatory with `includeKeys` off, no unexpected errors);
  evidence `evidence/final-all/clone/` (`11-api-v7-f4.log`,
  `ui-backup/01-ui-backup-flow.json`, `screenshots/`). Design:
  [adr/0017-backup-v7-aead-and-f4.md](adr/0017-backup-v7-aead-and-f4.md).
* **Cloud-free local FAMLFT license (SEC-31):** default
  `registration.cloud.enabled=false`; `LocalLicenseService`/controller
  auto-provision fresh/reset devices to `OK_UNREGISTERED` + `FAMLFT`
  (`WOL,BAS,PRO,FAM`), `setupRequired=false`, with no cloud registration/TOS/
  product/availability/upgrade/upsell/revocation/license-certificate calls;
  updates accept the local license and tolerate missing `license.{cert,key}`;
  UI shows local license (activation/reset/upsell hidden, update page enabled).
  Fresh clone with `my.eblocker.org`, `api.eblocker.org`, `apt.eblocker.org`
  mapped to `127.0.0.1` and registration/ProductInfo/license files removed
  auto-provisioned local `FAMLFT` with no cloud/license-server journal
  entries; focused Playwright UI passed **18/18 EN and 18/18 DE** (`setup`,
  license, update; no console/CSP/asset/HTTP errors; screenshots/JSON under
  `evidence/final-all/clone/ui-en`, `ui-de`). Design:
  [adr/0016-local-license-and-self-hosted-apt.md](adr/0016-local-license-and-self-hosted-apt.md)
  and [LOCAL_LICENSE.md](LOCAL_LICENSE.md).
* **Signed local APT repository and jdeb version alignment:** final packages
  (`4.1.2.20261218170058`, all four app `.deb` control versions == filename
  versions == APT version; `dpkg-deb -f` verified) were published with
  `tools/apt-server/publish.sh` to `eblocker-apt-server` on
  `127.0.0.1:18090` (port 18080 free). `InRelease` verifies with gpgv,
  `Packages` lists all eight packages, pool files match `SHA256SUMS`, and the
  publisher validates metadata instead of rewriting versions. Fresh clone
  configured the client (`configure-client.sh`), showed candidate
  `4.1.2.20261218170058`, downloaded `eblocker-ui` with matching SHA-256,
  upgraded all four packages via `apt-get install -y`, and reported
  `0 upgraded` on the next `--just-print dist-upgrade`. Evidence:
  `evidence/final-all/logs/apt-publish.log`, `clone/02`–`06`, `clone/13`,
  [APT_SERVER.md](APT_SERVER.md).
* **Final integration build and persistent main VM:** the final clean build
  `4.1.2.20261218170058` (all four app packages, Java 17 class major 61)
  combines local license, backup v7/F4, UI/local-license UI and jdeb fixes.
  It was published via the local APT repository and the main VM was upgraded
  with normal APT (`apt-get update && apt-get install -y eblocker-baseconfig
  eblocker-certificate-validator eblocker-icapserver eblocker-ui`, exit 0;
  not stopped or re-provisioned). Post-install state
  (`evidence/final-all/main-vm/01`–`04`): installed packages all
  `4.1.2.20261218170058`; all 10 units active and 0 failed; HTTP/HTTPS
  `/settings/` and `/setup/` 200; `setupRequired=false`; registration
  `OK_UNREGISTERED` with `FAMLFT` and `localMode=true`; update status
  `automaticUpdatesAllowed=true`, `disabled=false`; admin password disabled
  (`passwordRequired=false`); token epoch 2; `VM Test Device`
  (`device:a1b2c3d4e5f7`, `10.0.2.50`, `sslEnabled=true`) preserved;
  keystore-secrets/JWT/systemkey/ssl/license hashes byte-identical
  (pre/post diff empty); installed jar
  `eblocker-icapserver_4.1.2.20261218170058_all.jar` SHA-256
  `8230e08ba01353726bc915ddc119ea34f0582a24403ba1c2b6a1fd930f757cfb`;
  new UI assets installed (20 files, combined SHA-256
  `47ed99cbdfff4dac376425675f87888c53d3266dd9057c3b8d7d43325e000360`).
  `apt-get update` + `apt-get --just-print dist-upgrade` showed
  `0 upgraded, 0 newly installed`; journal since upgrade had no
  error/warning entries and no license-server/cloud calls. Playwright E2E:
  **21/21 passed** (`06-e2e.log`); focused Playwright checks on `/setup/`,
  `/settings/#!/home/license` and `/settings/#!/home/update` passed
  **18/18** with local license/product/features, no activate/reset/upsell
  actions, update switch/button enabled and no page/console/CSP/asset/HTTP
  errors (`07-ui-license-check.json`, `screenshots/`). Test summary:
  backend **2314** tests (0 failures/errors, 6 skipped), certificate-validator
  **73**, UI **462** tests in **35** files, `npm audit` 0. Final package
  hashes are in `/var/lib/eblocker-vm/debs/SHA256SUMS` and
  `evidence/final-all/logs/apt-publish.log`.
* **Complete UI-driven update flow (fresh clone, test build):** verified on a
  fresh KVM clone starting at installed `4.1.2.20261218170058` with a newer
  test-only clean build `4.1.2.20261218172423` (same source HEAD `c0ee3e62`,
  class major 61, control versions == filenames) published temporarily from
  `/var/lib/eblocker-vm/update-test/debs`. UI `/settings/#!/home/update` showed
  OS 4.1.2, local license and automatic updates enabled; **Check now** returned
  4 updateable app packages (`eblocker-baseconfig`, `-certificate-validator`,
  `-icapserver`, `-ui`) and UI showed `UPDATE NOW` + `4 updates available`;
  **Update now** → confirmation dialog → **Start update** moved UI to
  standby/updating (5%). `eblocker-updater.service` ran
  `install-eblocker-updates.sh`, installed the four test packages from
  `http://10.0.2.2:18090/eblocker` (log 3706 bytes, errors log 0 bytes),
  postinst created `/run/reboot-required`, and `eblocker-reboot.service`
  rebooted the VM: boot ID changed
  `2811481d-5a06-415a-9c82-1439ef8e1f7f` → `6a56c962-8097-4a0e-a4d1-0ad1f5588f53`,
  HTTP down 18:27:35.509 / back 200 18:28:01.235 (**25.73 s downtime**).
  Post-reboot: all four packages `4.1.2.20261218172423`; `apt-get --just-print
  dist-upgrade` 0 upgraded; `/run/reboot-required` absent; `eblocker-updater`/
  `eblocker-reboot` inactive/dead; all other units active/0 failed; HTTP/HTTPS
  200; `setupRequired=false`, `OK_UNREGISTERED`/`FAMLFT`/`localMode=true`,
  passwordRequired=false, epoch 2, `VM Test Device` preserved; all
  secret/JKS/CA/JWT/truststore hashes byte-identical; icapserver journal after
  reboot without errors/warnings/license/cloud calls; post-reboot UI Check now
  showed **No updates available** (16/16 checks, no errors) and clone Playwright
  E2E passed **21/21**. Repository was reset to final debs (`4.1.2.20261218170058`,
  gpgv OK, 8 packages, pool matches `SHA256SUMS`); main VM apt update +
  `--just-print dist-upgrade` = 0 upgraded and state unchanged. Evidence:
  `/var/lib/eblocker-vm/evidence/update-flow/`. The test build was not kept as a
  release; final remains `4.1.2.20261218170058`.

### 6.2 Remaining open points

* **Legacy/compatibility notes (explicit opt-in, not defects):** legacy v1–v5
  backups without `Backup-Auth-*` metadata remain unauthenticated by design
  and require `allowUnsigned=true` (backend WARN + UI warning/confirmation);
  legacy archives carrying auth attributes are rejected (`integrity_failed`).
  Cloud registration/licensing remains available only via explicit
  `registration.cloud.enabled=true`.
* **Remaining cloud touchpoints:** eBlocker Mobile connection/DNS checks,
  DynDNS IP updates via `api.eblocker.org`, and Doctor/donation links
  (`eblocker.org` domains) are unchanged; real cloud opt-in registration and
  license-server egress remain external.
* **External/operational:** GitHub Actions workflow runs, old PAT
  revocation/history cleanup, real hardware router/MiniUPnPd, real LAN
  appliance hardware/PBKDF2 on ARM, production filter lists (easylist/malware
  data), manual visual review on additional physical mobile devices,
  production APT transport/access control/key protection. The full
  UI-driven updater-service check/update/reboot flow against the local
  repository is verified (see §6.1 and `evidence/update-flow/`).
* Existing limitations of the main VM (slirp networking, no physical UPnP
  router, minimal list data) remain those of §4.

### 6.3 How to use the VM

* Access via `tools/vm/eblocker-vm.sh ssh` / `status` / `console`; the admin
  console has no password enabled and uses the local `FAMLFT` license
  (`OK_UNREGISTERED`, `localMode=true`).
  Requests through QEMU `hostfwd` arrive from slirp gateway `10.0.2.2`, which
  eBlocker lists as `Device (No. 1)` for dashboard/device pages; to inspect
  `VM Test Device` (`10.0.2.50`) or run Playwright E2E, use a loopback SSH
  tunnel with `X-Forwarded-For: 10.0.2.50` (ports 33000/33443 as in §5).
* Destructive tests (backup/restore, factory reset, password reset) must use a
  disposable qcow2 overlay backed by
  `disks/baseline-eblocker-vm.qcow2` or a stopped-disk snapshot, never the
  persistent main VM. The main VM remains running with the final package state.

PAT revocation/history is intentionally not covered by this VM.

## 7. Reproducing the component builds

The disposable builder used `debian:bookworm`, `build-essential`, `devscripts`,
`debhelper`, `fakeroot`, `dpkg-dev`, `ca-certificates`, `curl`, `git`,
`pkgconf`, `libnet1-dev`, `libpcap-dev`, `libhiredis-dev`, `equivs` and
`mk-build-deps` for Squid's declared build dependencies. Go 1.22.5 was
downloaded from `go.dev` for CoreDNS. The resulting `.deb` files and checksums
are in `/var/lib/eblocker-vm/debs/`; build logs and commit provenance are in
`/var/lib/eblocker-vm/logs/build/`. The temporary builder container, base image
and intermediate source/build directories were removed; the VM disk, base
image, SSH key, seed ISO, logs, evidence and packages remain.
