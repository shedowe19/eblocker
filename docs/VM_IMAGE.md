# Distributable eBlocker VM Image (Debian 12, KVM)

Date: 2026-12-21 (updated). Latest build: **`4.3.0.20261221161218`** (release
`v4.3.0` app build; backend, certificate validator, baseconfig, UI) with
`eblocker-lists 3.1.0~daily+20261221161308`, `eblocker-coredns 0.9-5`,
`unbound`/`unbound-anchor 1.17.1-2+deb12u4`, `dns-root-data 2024071801~deb12u1`,
`eblocker-squid`/`-common 7.2-2` and `eblocker-network-tools 2.4.4`
(amd64/arm64 packages as appropriate) from the signed multiarch APT repository.
The image includes the 4.3.0 secure DNS stack (DNSSEC validation via local
Unbound, DoT/DoH upstreams with ordered server lists), the static Go
`eblocker-tls-forwarder` (uTLS/HTTP2, loopback `127.0.0.1:3129`), the modern
network/cosmetic/scriptlet filter engine (PRs #517/#518), domain rule-set
parity (PR #521: AUTO/EASYLIST/REGEX/DNSMASQ/UNBOUND/RPZ, includes), the
eBlockerOS 4.3.0 Splash/Release-Notes update and the VM build fix that
disables Debian's failing `unbound-resolvconf.service` helper; see
[VM_LATEST_BUILD_VERIFICATION.md](VM_LATEST_BUILD_VERIFICATION.md).
Fresh-overlay verification **PASS** on a 4 GB overlay (21/21 first boot,
20/20 post-reboot, services incl. Unbound/TLS-forwarder, DNSSEC/DoT/DoH live,
TLS-forwarder live smoke, filter smoke 15/15 pre/post, UI/API smoke, real
reboot and persistence; evidence
`/var/lib/eblocker-vm/evidence/4.3.0/vm-image-fresh/REPORT.md`) was performed
for build `4.3.0.20261221161218`. The previous `4.2.0.20261221103325` VM
images are retained in `/var/lib/eblocker-vm/images/` (not deleted); the
latest Raspberry Pi ARM64 image remains
`eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` (no 4.3.0 RPi image was built
in this task). Earlier `4.2.0.20261221091835` and `4.1.2` images
(`20261221033032`, `20261220045224`, `20261220014119`, `20261219185039`,
`20261219154847`, `20261218170058`) are superseded/removed.
This document describes the reproducible build of the distributable eBlocker
appliance VM image from the Debian 12 `genericcloud` base image and the local
signed multiarch APT repository, the resulting first-boot state, and the
verification performed on VM 106, fresh overlays and reference builds (see
[VM_LATEST_BUILD_VERIFICATION.md](VM_LATEST_BUILD_VERIFICATION.md)).

The persistent verification VM in [VM_VERIFICATION.md](VM_VERIFICATION.md)
remains a separate, non-distributable development environment (cloud-init
seed, SSH, 40 GiB overlay). The distributable image has no cloud-init, no SSH
server or host keys and no per-install secrets baked in.

## 1. Artifacts

Built by `tools/vm/build-vm-image.sh` into
`/var/lib/eblocker-vm/images/` (override with
`EBLOCKER_IMAGE_OUTPUT_DIR`). All three formats are standalone (no backing
file) with a 9 GiB virtual disk (`9663676416` bytes):

| File | Format | File size | SHA-256 |
| --- | --- | --- | --- |
| `eblocker-vm-4.3.0.20261221161218-amd64.qcow2` | qcow2, compressed (`-c`) | 1,351,286,784 B (1.26 GiB) | `5a7bce0cafacf490e489cf44155ab734eab9a9f5e2e97d65dcbc74b211d0f58f` |
| `eblocker-vm-4.3.0.20261221161218-amd64.vdi` | VDI (converted from qcow2) | 3,170,931,200 B (2.95 GiB) | `7313da621595b8024f8ee7d56d5b164a57abaca176c88fc320df8e0368979b58` |
| `eblocker-vm-4.3.0.20261221161218-amd64.vmdk` | VMDK `streamOptimized`, compressed | 1,317,301,248 B (1.23 GiB) | `34c979ab249d8d60fd1065a71af1bdf2e6366c920ba6e32fc3ce9371acaa7183` |

`/var/lib/eblocker-vm/images/SHA256SUMS` lists the three files;
`sha256sum -c SHA256SUMS` and `qemu-img check` pass for all formats. The qcow2
file is compressed (`1.26 GiB` file size); VDI/VMDK are converted from the
verified compressed qcow2. The fresh 4 GB overlay verification (**PASS**:
21/21 first boot, 20/20 post-reboot; services icapserver, squid, certvalidator,
eblocker-coredns, unbound, eblocker-tls-forwarder, redis-server; lists
`20261221161308`; DNSSEC/DoT/DoH live; TLS-forwarder live; filter smoke 15/15
pre/post; UI/API smoke 41/41 routes + 6/6 functional pre/post; real reboot and
persistence; evidence
`/var/lib/eblocker-vm/evidence/4.3.0/vm-image-fresh/REPORT.md`) was performed
on the final build `4.3.0.20261221161218`. The previous
`4.2.0.20261221103325` VM artifacts (`qcow2`/`vdi`/`vmdk`) are retained in
`/var/lib/eblocker-vm/images/` and the context folder copy of its qcow2 is
kept (not deleted; hashes in `artifacts/README.md` and
`/var/lib/eblocker-vm/evidence/4.3.0/vm-image-fresh/build/old-images-SHA256SUMS.txt`).
The latest Raspberry Pi ARM64 image remains
`/var/lib/eblocker-vm/images/rpi/eblocker-rpi-4.2.0.20261221103325-arm64.img.xz`
(see [RASPBERRY_PI_IMAGE.md](RASPBERRY_PI_IMAGE.md)); no 4.3.0 RPi image was
built in this task. Earlier `4.2.0.20261221091835` and `4.1.2` images were
removed previously.

## 2. Build inputs and invocation

Run as root on a host with KVM (`/dev/kvm`), `qemu-system-x86_64`, `qemu-img`,
`qemu-nbd`, `cloud-localds`, `ssh`, `ssh-keygen`, `curl`, `ss`, the Debian 12
`genericcloud` base image, the local APT server running
(`eblocker-apt-server`, `127.0.0.1:18090`) with the signed multiarch APT
repository (9 packages per architecture index: 6 `all` + 3 amd64 native; the
shared `/var/lib/eblocker-vm/debs` pool contains 12 `.deb` files including the
arm64 variants; including `eblocker-lists`), and the local APT LAN CA
certificate.

```sh
cd <eblocker-monorepo>
EBLOCKER_EXPECTED_VERSION=4.3.0.20261221161218 \
TMPDIR=/var/lib/eblocker-vm/tmp \
EBLOCKER_BUILD_SERIAL_COPY=/var/lib/eblocker-vm/evidence/vm-image-build-serial.log \
  tools/vm/build-vm-image.sh > /var/lib/eblocker-vm/evidence/vm-image-build.log 2>&1
```

Inputs and environment (see `--help`):

| Input / variable | Default | Purpose |
| --- | --- | --- |
| Base image (`EBLOCKER_BASE_IMAGE`) | `/var/lib/eblocker-vm/images/debian-12-genericcloud-amd64.qcow2` | Debian 12 genericcloud amd64 base (SHA-256 `bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`) |
| Build-time APT URL (`EBLOCKER_BUILD_APT_URL`) | `http://10.0.2.2:18090/eblocker` | Build-time repository inside QEMU slirp (configured with `tools/apt-server/configure-client.sh`); contains the 4 app packages, 4 external packages and `eblocker-lists` |
| Final APT URL (`EBLOCKER_FINAL_APT_URL`) | `https://10.0.17.138/eblocker` | Written to `/etc/apt/sources.list.d/eblocker-apt.list` (direct LAN IP, avoids DNS/hairpin via OPNsense) |
| Local APT CA (`EBLOCKER_APT_LAN_CA`) | `tools/vm/eblocker-apt-lan-ca.crt` | CA certificate (`CN=eBlocker APT LAN CA 10.0.17.138`) trusted in the image for the HTTPS reverse proxy at `10.0.17.138` |
| Expected version (`EBLOCKER_EXPECTED_VERSION`) | empty (accepts any coherent `4.3.0.<timestamp>` install from the configured APT repository; verified build: `4.3.0.20261221161218`) | Build fails on eblocker-icapserver version mismatch or non-`4.3.0.<timestamp>` format |
| Disk size (`EBLOCKER_VM_DISK_SIZE`) | `9G` | Virtual disk size (cloud-init grows the root partition on first build boot) |
| Serial copy (`EBLOCKER_BUILD_SERIAL_COPY`) | none | Optional host path for the build VM serial log |
| Keep lab (`EBLOCKER_KEEP_LAB`) | `0` | `1` keeps the temporary lab/temp directories for debugging |

The script creates a temporary disposable qcow2 overlay, temporary NoCloud
seed and temporary SSH key under a `mktemp` directory. The conversion
temporary directory uses `${TMPDIR:-/tmp}` and needs about 6 GB free (qcow2 +
VDI + VMDK); if `/tmp` is a small tmpfs, point `TMPDIR` to a directory on the
image disk (for example `TMPDIR=/var/lib/eblocker-vm/tmp`). The trap removes
the lab directory, overlay, seed and key on exit; no seed or SSH key exists in
the final image.

## 3. Build flow

1. **Base preparation and early reboot.** The temporary cloud-init seed boots
   the overlay; `growpart`/`resize2fs` grow the root filesystem. The build
   installs `ifupdown`, `ca-certificates`, `curl`, `gnupg`,
   `qemu-guest-agent`, `cron` and `logrotate`, writes GRUB
   `net.ifnames=0 biosdevname=0 console=tty0 console=ttyS0,115200 ...` and
   serial console settings, configures ifupdown DHCP on `eth0`, purges
   `cloud-init`, `cloud-initramfs-growroot` and `netplan.io` (and their
   networkd/resolved remnants), then reboots. The reboot is required so
   `eth0` exists before `eblocker-baseconfig` postinst runs and no cloud-init
   `.link` rule renames it to `ens2`.
2. **Build-time resolver and package install.** A build-only
   `/etc/resolv.conf` (`nameserver 8.8.8.8`) is written inside the disposable
   build VM because the QEMU slirp DNS `10.0.2.3` timed out in this lab
   environment; the final image uses `nameserver 127.0.0.1` (eBlocker CoreDNS).
   The local APT client is configured and the build installs the 9 eBlocker
   packages for amd64 (`eblocker-baseconfig`, `eblocker-icapserver`,
   `eblocker-ui`, `eblocker-certificate-validator`, `eblocker-squid`,
   `eblocker-squid-common`, `eblocker-coredns`, `eblocker-network-tools`,
   `eblocker-lists`; the shared APT pool also serves the arm64 native variants)
   plus `qemu-guest-agent`. The
   `eblocker-lists` postinst copies `lists-source/*.txt_src` to
   `/opt/eblocker-icap/conf/easylist/*.txt` and sets Redis `lists-version`
   (verified as 14-digit timestamp); the build script additionally verifies
   `/opt/eblocker-lists/lists` (appModules, search engines, parental-control
   metadata, malware lists, intermediate CAs, 28 squidblacklist filter/bloom
   files), `scriptlets` and creates the empty
   `/opt/eblocker-lists/news/daily-news.json` placeholder.
3. **Final configuration.** Copies the local APT LAN CA to
   `/usr/local/share/ca-certificates/eblocker-apt-lan-ca.crt`, runs
   `update-ca-certificates`, writes the final HTTPS APT source
   `deb [signed-by=/etc/apt/keyrings/eblocker-apt.gpg] https://10.0.17.138/eblocker stable main`
   with key fingerprint `28196AD226A85F18512B06D26C9CD2931A932182`, sets
   `/etc/hostname` (`eblocker-vm`), `/etc/hosts` (no APT hostname override),
   `/etc/network/interfaces` (lo + eth0 DHCP), GRUB device naming/serial
   console, versioned `/etc/issue` (agetty expands `\4{eth0}` to the DHCP IP),
   and rejects lab addresses (`10.0.2.2`, `10.0.17.83`) in `/etc/apt`,
   `/etc/hosts`, `/etc/network`, `/etc/issue`. It runs `apt-get update`
   against `https://10.0.17.138/eblocker` inside the build VM (TLS verified
   with the local CA), calls `apt-cache policy eblocker-ui`, applies pending
   Debian base/security upgrades (`libexpat1 2.5.0-1+deb12u6`), verifies no
   package remains pending, and purges cloud-init/netplan again.
4. **Finalization, factory reset and poweroff.** A guest script first stops
   `icapserver` and `certvalidator` and waits for both to become inactive
   (prevents a still-starting `icapserver` from recreating `jwt-signing.key`
   after cleanup), then removes `keystore-secrets.properties`,
   `jwt-signing.key`, `ssl/*`, `mobile/*`,
   creates and enables `eblocker-firstboot-keystore.service` (see §4), creates
   and enables `eblocker-lists-version.service` + helper
   `/opt/eblocker-icap/scripts/sync-lists-version` (restores Redis
   `lists-version` from the installed `eblocker-lists` package on every boot),
   disables `isc-dhcp-server`, writes `/etc/default/unbound` with
   `RESOLVCONF=false`, disables the Debian `unbound-resolvconf.service` helper
   (and its `unbound.service.wants` symlink) so it cannot fail on first boot
   against the systemd-resolved `/sbin/resolvconf` compatibility symlink,
   disables/purges `openssh-server`, removes
   `/etc/ssh`, `/root/.ssh` and `/home/eblocker`, deletes the `eblocker` build
   user, locks root, switches to ifupdown + `nameserver 127.0.0.1`, truncates
   `/etc/machine-id`, clears history, `/tmp`, APT caches and logs, then
   executes `/opt/eblocker-icap/scripts/factory_reset`, which finishes with
   poweroff. The serial log must contain the factory-reset start and completion
   markers.
5. **Offline cleanup of residual shutdown state.** After the VM is powered
   off, the script attaches the finalized overlay with `qemu-nbd`, mounts the
   root partition read-write, and removes files recreated by journald/dhclient
   during shutdown (`/var/log/journal/*`, `/root/.gnupg`,
   `/var/lib/dhcp/dhclient.eth0.leases`). It asserts `/var/log` has no files,
   keystore secrets are absent, `/etc/machine-id` is 0 bytes, list data
   (`easylist.txt`, `parentalcontrol-filter.json`, `malware-urls.json`,
   `news/daily-news.json`), the TLS-forwarder binaries/unit, the Unbound
   DNSSEC config/enabled service and `/etc/default/unbound` with
   `RESOLVCONF=false` (and no `unbound-resolvconf.service` enablement) and the
   local APT CA are present.
6. **Conversion and checksums.** Converts the finalized disk to compressed
   qcow2, VDI and `streamOptimized` VMDK, runs `qemu-img info`/`qemu-img check`
   on each (qcow2/VDI/VMDK check exit 0), atomically moves them to the output
   directory and writes `SHA256SUMS`.

## 4. First-boot and runtime state

The shipped image is a fresh, factory-reset appliance with no per-install
secrets:

* **First-boot keystore initialization.** No
  `/opt/eblocker-icap/keys/keystore-secrets.properties`,
  `jwt-signing.key`, `systemkey.properties`, `license.*`,
  `ssl/registration-truststore.jks` or `registration.properties` exist in the
  image. Enabled unit
  `/etc/systemd/system/eblocker-firstboot-keystore.service` has
  `ConditionPathExists=!/opt/eblocker-icap/keys/keystore-secrets.properties`,
  `After=local-fs.target`, `Before=icapserver.service certvalidator.service`
  and `ExecStart=/opt/eblocker-icap/scripts/migrate-keystore-secrets`. On the
  first boot it generates random per-install keystore secrets and the rekeyed
  `registration-truststore.jks` (modes `0640 icapd:proxy`), then icapserver
  generates `jwt-signing.key` (`0600`), `systemkey.properties` and
  `registration.properties`. Subsequent boots skip the unit because the
  secrets file exists; a user factory reset preserves both files
  (`clear-ssl-keystores` keeps `registration-truststore.jks`).
* **Lists and automatic updates.** The image contains `eblocker-lists`
  `3.1.0~daily+20261221161308` with current public lists: EasyList
  (`easylist.txt`, `easylistgermany.txt`), EasyPrivacy, EasyList Cookie,
  DuckDuckGo Tracker Radar (`ddgtr.txt`), uBlock Origin filters
  (`ubofilters.txt`), eBlocker CSV rules (`eblocker-filter.txt`,
  `tracking-redirect.txt`), parental-control domain lists (28
  `.filter`/`.bloom` files + `parentalcontrol-filter.json`, 14 metadata
  entries after removing BPjM), malware URLs + IP lists, intermediate CAs,
  scriptlets, app modules and search engines. The former API-key lists
  (BPjM, MalwarePatrol, URLhaus) are removed; free public pattern lists
  (AdGuard Base/German/Annoyances, uBlock Origin Badware/Privacy, HaGeZi Multi
  PRO and TIF Mini eBlocker-ready adblock lists) and free
  DNS/malware/phishing/scam/adult/gambling/piracy lists (HaGeZi Multi PRO in
  ads/trackers plus NSFW, gambling mini, anti-piracy, TIF Mini; Phishing Army,
  BlocklistProject, Spam404, Disconnect.me, public PhishTank, OpenPhish,
  Threat-Intel) replace them.
  `eblocker-lists-version.service` writes the package timestamp to Redis
  `lists-version` on every boot (needed because factory reset clears Redis;
  on first boot this yields `20261221161308`), so the UI shows e.g.
  `Blocker Lists Version 2026-12-21-16-13-08` and the outdated warning works.
  Automatic updates: `eblocker-updater` runs the appliance `apt-get update &&
  dist-upgrade` in the configured daily window (default 02:30-04:30) and
  installs a newer `eblocker-lists` package from
  `https://10.0.17.138/eblocker`; the helper
  `tools/apt-server/refresh-eblocker-lists.sh` rebuilds and republishes that
  package daily (cron `/etc/cron.d/eblocker-lists-refresh` at 01:30 on the
  APT host). icapserver reloads changed list resources through its periodic
  `FilterManager` (30 min), `MalwareFilterService` (15 min) and watched
  parental-control metadata/content filters.
* **CoreDNS 0.9-5, secure DNS and TLS forwarder.** The image ships
  `eblocker-coredns 0.9-5` with `/etc/unbound/unbound.conf.d/eblocker-dnssec.conf`
  (validator on `127.0.0.1@5354`, upstream CoreDNS loopback `127.0.0.1@5355`,
  `val-permissive-mode: no`), `unbound`/`unbound-anchor`/`dns-root-data`
  installed, `unbound.service` enabled/active and the root trust anchor in
  `/var/lib/unbound/root.key`. Debian's `unbound-resolvconf.service` helper is
  disabled (`RESOLVCONF=false` in `/etc/default/unbound`) because eBlocker
  manages `/etc/resolv.conf` itself. The static Go
  `eblocker-tls-forwarder` dispatcher plus `-amd64`/`-arm64` binaries are
  installed; `eblocker-tls-forwarder.service` runs as `icapd`, ordered
  `Before=squid.service`, listening only on `127.0.0.1:3129` with
  `-fingerprint chrome`, `GOMEMLIMIT=128MiB`, `MemoryHigh=192M`,
  `MemoryMax=256M`. `tls.forwarder.enabled=true` and
  `tls.forwarder.url=http://127.0.0.1:3129/` in
  `/opt/eblocker-icap/conf/configuration.properties`.
* **Machine ID and hostname.** `/etc/machine-id` is empty in the image;
  systemd generates a unique ID on first boot. Hostname is `eblocker-vm`.
* **License and setup state.** Cloud registration is disabled by default;
  the local FAMLFT license reports `setup/info` =
  `{"setupRequired":false,"registrationAvailable":false,"localMode":true}`
  and `/api/adminconsole/registration` =
  `{"registrationState":"OK_UNREGISTERED",...,"productInfo":{"productId":"FAMLFT","productName":"eBlocker Family Lifetime (Cube)",...},"localMode":true}`.
  The Admin Console license page shows `License Type eBlocker Family`,
  `Activation Status Local license active`, product
  `eBlocker Family Lifetime (Cube)`.
* **Web UI and HTTPS.** HTTP port 3000 serves all five SPAs (`/setup/`,
  `/dashboard/`, `/advice/`, `/controlbar/`, `/settings/`) and the admin
  pages. Because the image is factory-reset, `/api/adminconsole/ssl/status`
  is `false` and HTTPS port 3443 is not bound until the user enables SSL in
  the UI/API. Enabling it (`POST /api/adminconsole/ssl/status` with
  `enabled:true` and `caOptions`) generates the CA/server keystores from the
  first-boot secrets; HTTPS then serves `/settings/`, `/setup/` and the other
  SPAs (certificate SANs include current device addresses such as
  `10.0.17.x`/`10.0.2.15`/`169.254.94.109` and `eblocker.box`).
* **Network and console.** `/etc/network/interfaces` uses ifupdown DHCP on
  `eth0` (factory reset adds `eth0:0` `169.254.94.109/16` and `eth0:1`
  `169.254.7.53/16` link-local aliases). `/etc/hosts` has no APT hostname
  override; `/etc/issue` shows `eBlocker OS 4.3.0.20261221161218`, the
  HTTP/HTTPS hints and `Console login is locked; SSH is disabled. Use the Web
  UI.` GRUB uses `net.ifnames=0 biosdevname=0 console=tty0
  console=ttyS0,115200 ...`. `qemu-guest-agent` is installed and active
  (static/device-activated unit).
* **Login/SSH/cloud-init.** `openssh-server` is not installed; `/etc/ssh`,
  `/usr/sbin/sshd`, `/root/.ssh`, `/home/eblocker`, `/etc/cloud`,
  `/var/lib/cloud` and `/etc/netplan` are absent (the empty `/root/.ssh`
  directory created by Debian's `systemd-tmpfiles` at boot contains no keys);
  no `authorized_keys`, SSH host keys or private keys exist; the `eblocker`
  user does not exist; `root` shadow entry is `root:!*` (locked); cloud-init
  is not installed or in the serial boot log.
* **Package versions.** `eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver`, `eblocker-ui` `4.3.0.20261221161218`; `eblocker-lists`
  `3.1.0~daily+20261221161308`; `eblocker-squid` and
  `eblocker-squid-common` `7.2-2`; `eblocker-coredns` `0.9-5` (`amd64` in the
  VM image; `arm64` variant in the multiarch APT pool);
  `eblocker-network-tools` `2.4.4`; `unbound` `1.17.1-2+deb12u4`,
  `unbound-anchor` `1.17.1-2+deb12u4`, `dns-root-data` `2024071801~deb12u1`;
  `qemu-guest-agent` installed (407 packages total). The `eblocker-crypto`
  dependency is **2.9.8** (local fork): `JSONCryptoHandler` raises Jackson's
  `StreamReadConstraints.maxStringLength` for >20 MB encrypted filter caches
  and `PKI.getSubjectDN` caps the subject CN at the RFC 5280 64-character
  limit while SAN keeps the full hostname (long-CN fix, commit `0c852d6f`).
  Only `eblocker-crypto-2.9.8.jar` is packaged (SHA-256
  `be98ee5978e520ed7f215ad7cb354ce553678146add06a328cd02b2c9ec8a59b`,
  verified in the guest); the updater conffile fix
  (`--force-confdef`/`--force-confold`, commit `4a39bf9b`) is present and the
  4.3.0 UI package contains the updated Splash-/Release-Notes strings
  (eBlockerOS 4.3.0, DE/EN, link to GitHub release `v4.3.0`, commit `48bea974`).
* **APT source.** `/etc/apt/sources.list.d/eblocker-apt.list` contains
  `deb [signed-by=/etc/apt/keyrings/eblocker-apt.gpg] https://10.0.17.138/eblocker stable main`.
  The local CA `/usr/local/share/ca-certificates/eblocker-apt-lan-ca.crt`
  (`CN=eBlocker APT LAN CA 10.0.17.138`, SHA-256
  `B8:A3:8C:F1:48:7D:90:24:FC:F2:BD:74:50:99:A3:99:8B:F0:A7:B4:AA:9C:92:94:81:8B:FE:17:0A:61:E1:BC`)
  is in the system trust store; ShieldPM (10.0.17.138) serves a certificate
  with `SAN IP:10.0.17.138,DNS:apt-eblocker.clawsucht.eu`. No public DNS or
  OPNsense hairpin is involved.

## 5. Verification (current build `4.3.0.20261221161218`; historical reference tables below)

The final 4.3.0 image was built with `tools/vm/build-vm-image.sh` and verified
on a fresh disposable 4 GB overlay (`ui-430-20261221`, 2 vCPU, 4096 MiB RAM,
QEMU user-mode networking, base image read-only); the overlay/VM were stopped
and removed, the base image sha256 remained unchanged, and no other VM,
container or test device was modified. Evidence:
`/var/lib/eblocker-vm/evidence/4.3.0/vm-image-fresh/REPORT.md`.

A first build attempt uncovered a fresh-boot failure of Debian's
`unbound-resolvconf.service` (`No DNS servers specified, refusing operation`
via the systemd-resolved `/sbin/resolvconf` compatibility symlink); the build
script finalization now sets `RESOLVCONF=false`, disables the helper and
verifies offline that it is not enabled, and the rebuilt image boots with
**0 failed units** (attempt-1 evidence preserved under
`/var/lib/eblocker-vm/evidence/4.3.0/vm-image-fresh/build/first-attempt/`).

| Area | Result (build `4.3.0.20261221161218`) |
| --- | --- |
| Artifact checks | qcow2/VDI/VMDK standalone 9 GiB virtual disk; `sha256sum -c SHA256SUMS` OK; `qemu-img check` exit 0 for all formats; old 4.2.0 images retained and hashes unchanged |
| First boot | **21/21** first-boot checks pre-reboot, **20/20** post-reboot; systemd `running`, **0 failed units**; 407 packages; app `4.3.0.20261221161218`, lists `3.1.0~daily+20261221161308`, CoreDNS `0.9-5`, Unbound packages `1.17.1-2+deb12u4`, Squid `7.2-2`, network-tools `2.4.4`; first-boot keystore active pre / inactive post |
| Services / listeners | icapserver, squid, certvalidator, redis-server, eblocker-coredns, unbound, eblocker-tls-forwarder, eblocker-lists-version active; `unbound-resolvconf` inactive/disabled; listeners 3000/3443, 8080, 5300, 127.0.0.1:5354 (Unbound tcp/udp), 127.0.0.1:3129 (TLS forwarder), 6379; `unbound-checkconf` OK; root trust anchor present; `NRestarts=0`/`ExecMainStatus=0` for icapserver, CoreDNS, Unbound and TLS forwarder; kernel/icapserver OOM 0; Java `-Xmx2000m`/FORK/ExitOnOutOfMemory; `ipset malware` 22,748; Redis lists version + pub/sub 1/1/1 |
| Lists / APT | Redis `lists-version=20261221161308` = package timestamp; UI shows `Blockers Lists Version 2026-12-21-16-13-08`; `apt-get update` exit 0 pre/post, all checked packages `Installed == Candidate`, `dist-upgrade` simulation empty, `squid -k parse` exit 0; local APT CA and ZeroSSL endpoints HTTP 200 `verify=0` (host repo checks + gpgv OK) |
| UI / API smoke | 41/41 navigation routes pre/post (incl. new `#!/dns/dnssecserver`, `#!/dns/dotserver`, `#!/dns/dohserver`), functional UI **6/6** pre/post (update page `No updates available` + version `4.3.0` + lists version, license EN/DE, devices, HTTPS, network, controlbar pause/resume), API smoke pass pre/post/final (`projectVersion=4.3.0`, `listsPacketVersion=20261221161308`, setup/local license, 14 filterlists, 19 blockers, 5 devices), Splash 4.3.0 EN/DE + new DNS status/list tabs pass, SafeRichText not re-run in this VM smoke (UI EN/DE screens and locale checks pass) |
| DNSSEC / DoT / DoH | 8/8 checks PASS: invalid configs rejected (HTTP 500, unchanged); plain DNSSEC via Unbound 127.0.0.1:5354 (`AD=true`, RRSIG, `dnssec-failed.org` SERVFAIL); DoT via CoreDNS listener `127.0.0.1:5360`/`tls://9.9.9.9`/`tls_servername dns.quad9.net` with `AD=true` + bogus SERVFAIL; DoH via `127.0.0.1:5380`/`https://9.9.9.9/dns-query`/`tls_servername dns.quad9.net` with `AD=true` + bogus SERVFAIL; baseline custom DNS restored after UI check |
| TLS forwarder | service active/enabled, loopback `127.0.0.1:3129` only, dispatcher + static amd64/arm64 binaries, unit `Before=squid`/memory limits/`-fingerprint chrome`; live `X-eBlocker-Forward-URL: https://example.com/` → HTTP 200 with `Example Domain`; invalid URL → HTTP 400 `X-Eblocker-Proxy-Error: 1`; journal err count 0 (pre and post) |
| Filter smoke | **15/15** pre and post: M1 OpenPhish HTTP/HTTPS + Threat-Intel HTTP/HTTPS **4/4** (`EBLKR_BLOCKED_MALWARE`, current OpenPhish list entry), example.com HTTP/HTTPS + neverssl HTTP original **3/3**, tracker scripts `ads.js` HTTP/HTTPS and `trackersimulator.org/tracker.js` **3/3** `307 about:blank`, analytics/adsbygoogle surrogates **2/2** 200 JS, #516 HEAD/image-blocked 307 + empty iframe + surrogate JS **4/4**; loopback alias removed |
| Real reboot / persistence | boot ID `ec14f987...` → `c6a18241...`; QGA ready 20.57 s, relay 24.61 s, HTTP 200 50.42 s, HTTPS 200 74.93 s, systemd running/0 failed/core complete 2× 75.30 s; FilterManager cache init 15.2 s; services/listeners/lists/ipset/pubsub/packages/SSL keys (hashes+modes)/Corefile templates/DNS baseline/device flags persisted; 0 failed units/OOM/NRestarts; UI/API/TLS-forwarder/filter smoke pass post-reboot; overlay/VM purged |

The tables below document the historical reference build
`4.1.2.20261219154847` (with lists `20261219152326`). Older VM 106
verification of `4.1.2.20261221033032` (78/78 checks) remains in
`/var/lib/eblocker-vm/evidence/new-build-4.1.2.20261221033032/vm106/REPORT.md`.

Evidence: `/var/lib/eblocker-vm/evidence/vm-image/verify-lists-*.txt`,
`serial-lists-boot1.log`, `serial-lists-boot2.log`,
`verify-lists-new-image-update.png`, and the build log
`/var/lib/eblocker-vm/evidence/vm-image-lists-build.log`; filtering and
update-flow tests on Proxmox VM 106 are documented in
`/var/lib/eblocker-vm/evidence/proxmox-vm-106/REPORT.md` and
[APT_SERVER.md](APT_SERVER.md).

| Area | Result | Evidence |
| --- | --- | --- |
| Artifact checks | 3 formats present, 9 GiB virtual size, standalone; `sha256sum -c SHA256SUMS` OK; `qemu-img check` OK for qcow2/VDI/VMDK | `verify-lists-artifacts.txt` |
| Seedless first boot | HTTP `/settings/` 200 after 19 s; `eBlocker Core start-up complete` after ~70 s (`FilterManager/init` 60.5 s parsing lists and building caches); 0 failed units; all services active; GRUB/BIOS serial boot with locked login and no cloud-init | `verify-lists-new-image-boot1.txt`, `serial-lists-boot1.log` |
| Image contents | 402 installed packages; app packages `4.1.2.20261219154847`; `eblocker-lists 3.1.0~daily+20261219152326`; `libexpat1 6`; only `eblocker-crypto-2.9.8.jar`; `/opt/eblocker-lists` 161 MB, `/opt/eblocker-icap/conf/easylist` 6.4 MB, domain cache 146 MB, filter caches 6 KB–43 MB; Redis `lists-version=20261219152326`; `sync-lists-version` + `eblocker-lists-version.service` active; APT source `https://10.0.17.138/eblocker`, local CA installed, no `/etc/hosts` override | `verify-lists-new-image-boot1.txt`, `verify-lists-new-image-boot2.txt` |
| APIs/UI | `setup/info` localMode, `registration` `OK_UNREGISTERED`/FAMLFT/localMode, `ssl/status=false`, 15 parental-control filter lists, `updates/status` `listsPacketVersion=20261219152326`, `updatesAvailable=false`; `updates/check` completes with no updates; Playwright settings/update page shows `Blocker Lists Version 2026-12-19-15-23-26`, no console/UI errors | `verify-lists-new-image-boot1.txt`, `verify-lists-new-image-update.png` |
| Second boot (caches) | Real reboot of the same overlay: HTTP 200 after 17 s, core complete after 34 s, `FilterManager/init` 27.6 s loading the >20 MB caches, `failed to load` count **0**, Redis `lists-version=20261219152326`, 0 failed units | `verify-lists-new-image-boot2.txt`, `serial-lists-boot2.log` |
| Security state | `root:!*`, no `sshd`, no `eblocker` user, no authorized_keys; first-boot keystore unit ran and is inactive on second boot | `verify-lists-new-image-boot1/2.txt` |
| Filtering / lists (Proxmox VM 106, same packages) | Real lists active: HTTP/HTTPS requests to `trackersimulator.org`, Google Analytics/GTM/AdSense return eBlocker block placeholders (200 text/svg stubs) and increment dashboard ads/trackers stats; parental-control profile (list 3) blocks `pornhub.com`/`thepiratebay.org` via eBlocker DNS (`169.254.93.109`) while `example.com` resolves; 15 filter lists listed; malware ipset (5 entries) loaded; `failed to update malware filter` gone; filter cache reload after restart has 0 `failed to load` | `/var/lib/eblocker-vm/evidence/proxmox-vm-106/REPORT.md`, `guest/lists-reload.txt`, `guest/filter-cache-crypto-test.txt` |
| Automatic list update (Proxmox VM 106) | Published `eblocker-lists 3.1.0~daily+20261219152326`; temporary auto-update window 16:26–16:28: updater installed 68.9 MB from `https://10.0.17.138/eblocker` at 16:26:27, errors log 0 bytes, `lists-version=20261219152326`, lists copied to `conf/easylist`, no reboot required; default window 02:30–04:30 restored; `lists-version` persisted across reboot | `guest/auto-update-test.txt`, `auto-update-test.txt` |
| Main environment untouched | Local main VM `eblocker-vm`, `eblocker-test-device`, `eblocker-apt-server` continue running; no cloud/PAT/push operations | — |

## 6. Known limitations and notes

* **Memory sizing (hardware + filter lists):**
  `/opt/eblocker-icap/bin/eblocker-icapserver.sh` derives the JVM heap from
  the system RAM (`MemTotal`) and the total size of the pattern lists in
  `/opt/eblocker-icap/conf/easylist/*.txt`:
  `max(512 MB, 400 MB + 80 MB per list MB)`, capped at 60% of RAM with a
  warning when capped. The full public list set (~19 MB incl. HaGeZi Multi
  PRO and TIF Mini) therefore gets 1920 MB heap on a 4 GB VM (instead of
  the former fixed 500 MB / 981 MB). **4 GB RAM is required for the full
  pattern filter list set**; a 2 GiB VM is below the measured requirement
  (Java/kernel OOM during first-boot filter initialization). Memory check
  on a fresh 4 GB overlay: heap -Xmx1920m, 0 Java/kernel OOM, 0 restarts,
  peak RSS ~2.2 GB and >=1.1 GB MemAvailable under UI/SSL/network load.
  With smaller/legacy list sets the formula scales down automatically
  (e.g. ~1.4 GB for 12 MB lists, 512 MB floor).
* **Filter list sources:** proprietary/API-key lists (BPjM, MalwarePatrol,
  URLhaus) were removed from the active build and package; all included lists
  are free public sources. The legacy `BpjmFilterService` code remains dormant
  and logs `Optional BPjM list does not exist` once at startup because no
  BPjM file is shipped. See `workflows/lists/README.md` for the full list of
  sources and licenses.
* **First-boot filter initialization:** on a factory-reset image, icapserver
  parses the full EasyList/EasyPrivacy/DDG/cookie/uBO lists and builds
  encrypted filter caches on the first boot (`FilterManager/init` ~60 s in the
  3 GiB/2 vCPU QEMU test; `eBlocker Core start-up complete` ~70 s while the UI
  HTTP port is already reachable after ~19 s). Subsequent boots load the
  caches in ~28 s (QEMU test) and have no load errors. The earlier transient
  first-boot log noise was fixed in build `4.1.2.20261220014119`:
  `factory_reset` now writes a minimal valid `/etc/squid/squid.conf` so Squid
  starts cleanly on the first boot, `RedisBackupService` skips a missing
  `/var/lib/redis/dump.rdb`, and `updates-failed` suppresses the missing-log
  error (`grep -s`, exit code 2 unchanged). The remaining
  `squid_reconfigure`/`dhclient-exit-hooks updateIP` startup messages were
  observed on the reference build and are harmless.
* **HTTPS disabled until enabled:** the shipped image is factory-reset, so
  port 3443 is unbound (`ssl/status=false`) until the user enables HTTPS.
  Use SSL API/UI, then access via the device IP or `eblocker.box`. In the
  eBlocker UI, enabling global SSL plus per-device SSL/CA gives devices the
  `ADVANCED` pattern-filter mode (EasyList ads/trackers); otherwise devices
  run in `PLUG_AND_PLAY` and use DNS/domain filtering.
* **Environment-specific APT mapping:** the image's APT source points to the
  local LAN IP `https://10.0.17.138/eblocker` and trusts the local CA
  `eBlocker APT LAN CA 10.0.17.138`; the legacy hostname proxy
  `apt-eblocker.clawsucht.eu` remains available for other clients. Change the
  URL/CA for another deployment. The APT server's list refresh cron lives on
  this host (`/etc/cron.d/eblocker-lists-refresh` → `tools/apt-server/refresh-eblocker-lists.sh`).
* **Lab networking:** verification used QEMU user-mode networking (slirp)
  with DHCP `10.0.2.15`; real LAN DHCP/UPnP/router hardware and real camera/
  mobile hardware remain outside this lab. The Proxmox deployment is on
  `intern1` with static `10.0.17.90` and separately verified.
* **No SSH/cloud-init:** the image intentionally has no SSH server, no build
  user, no authorized keys and no cloud-init; console login is locked. Use the
  Web UI (or attach a cloud-init-free console for debugging if you modify the
  image yourself). `qemu-guest-agent` is active for host management.
* **Old images:** the previous `4.2.0.20261221103325` VM artifacts
  (`qcow2`/`vdi`/`vmdk`) are retained in `/var/lib/eblocker-vm/images/` and
  its qcow2 context copy is kept (not deleted); the current release build is
  `eblocker-vm-4.3.0.20261221161218-amd64.{qcow2,vdi,vmdk}` plus
  `SHA256SUMS`. The base image (`debian-12-genericcloud-amd64.qcow2`, plus
  `seed.iso`), the retained 4.2.0 files and the `rpi/` subdirectory
  (Raspberry Pi base image and
  `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` + `SHA256SUMS`) are kept in
  `/var/lib/eblocker-vm/images/`. Earlier `4.2.0.20261221091835` and `4.1.2`
  artifacts remain superseded/removed.

## 7. Rebuilding and re-verifying

1. Ensure `eblocker-apt-server` is running with the signed multiarch repository
   (9 packages per architecture index, `binary-amd64`/`binary-arm64`, gpgv OK)
   and `tools/vm/eblocker-apt-lan-ca.crt` matches the CA installed on ShieldPM
   (`/data/tls/eblocker-apt-lan/ca.crt`). To refresh the list package, run
   `tools/apt-server/refresh-eblocker-lists.sh` (or wait for its daily 01:30
   cron job).
2. Run the build command from §2. It writes the three output files named with
   the built eblocker version and `SHA256SUMS` into
   `/var/lib/eblocker-vm/images/`.
3. Verify artifacts and a seedless boot with a disposable overlay (never boot
   the shipped qcow2 directly if you want to keep its checksum):

```sh
cd /var/lib/eblocker-vm/images
sha256sum -c SHA256SUMS
for f in eblocker-vm-4.3.0.20261221161218-amd64.{qcow2,vdi,vmdk}; do
  qemu-img info "$f" | grep -E 'file format:|virtual size:|disk size:|backing file'
  qemu-img check "$f"
done

qemu-img create -f qcow2 \
  -b /var/lib/eblocker-vm/images/eblocker-vm-4.3.0.20261221161218-amd64.qcow2 \
  -F qcow2 /tmp/eblocker-image-test.qcow2
qemu-system-x86_64 -name eblocker-image-test -enable-kvm -cpu host -smp 2 -m 4096 \
  -drive file=/tmp/eblocker-image-test.qcow2,if=virtio,format=qcow2,cache=writeback \
  -netdev user,id=net0,hostfwd=tcp:127.0.0.1:24420-:3000,hostfwd=tcp:127.0.0.1:24860-:3443 \
  -device virtio-net-pci,netdev=net0,mac=52:54:00:eb:20:11 \
  -object rng-random,filename=/dev/urandom,id=rng0 -device virtio-rng-pci,rng=rng0 \
  -display none -vga none -serial file:/tmp/eblocker-image-serial.log \
  -device virtio-serial-pci \
  -chardev socket,id=qga0,path=/tmp/eblocker-image-qga.sock,server=on,wait=off \
  -device virtserialport,chardev=qga0,name=org.qemu.guest_agent.0 \
  -daemonize -pidfile /tmp/eblocker-image-qemu.pid
```

Wait for `eBlocker Core start-up complete!` in the guest log (not just HTTP
200), check packages/lists/service state through the QGA socket, then power
off and reboot the same overlay to verify cache loading (no `failed to load`
entries). Remove the disposable overlay, pidfile, serial log and QGA socket
afterwards.

The 4.3.0 fresh-overlay verification of `4.3.0.20261221161218` exercised the
release image end-to-end: first boot 21/21 and post-reboot 20/20, UI/API smoke
(41/41 navigation routes and 6/6 functional checks pre/post), DNSSEC/DoT/DoH
live, TLS-forwarder live, filter smoke 15/15 pre/post and a real reboot with
persistence; evidence:
`/var/lib/eblocker-vm/evidence/4.3.0/vm-image-fresh/REPORT.md`. The release
CI/Verify runs, secure-DNS, filter-engine, TLS-forwarder and image evidence
are in `/var/lib/eblocker-vm/evidence/4.3.0/`; historical 4.2.0 verification
details remain in
[VM_LATEST_BUILD_VERIFICATION.md](VM_LATEST_BUILD_VERIFICATION.md).
