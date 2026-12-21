# Distributable eBlocker Raspberry Pi Image (ARM64, Bookworm)

The repository contains the reproducible Raspberry Pi image build script
[`tools/rpi/build-rpi-image.sh`](../tools/rpi/build-rpi-image.sh). It builds a
Raspberry Pi Imager compatible eBlocker appliance image from Raspberry Pi OS
Lite 64-bit Bookworm in a `qemu-user` arm64 chroot and writes
`eblocker-rpi-<icapserver-version>-arm64.img.xz` plus `SHA256SUMS`.

Status: the script and this documentation are integrated in the repository and
the Phase-1 mechanics test run in the workspace verified the build flow
(chroot, package installation, factory reset with the safe poweroff wrapper,
filesystem checks, compression). A **final production image is not built or
published by this commit**: the real `eblocker-squid_7.2-2_arm64.deb` package
must be present in the arm64 package directory and the final APT repository
must publish the arm64 native packages (multiarch sync) before the real build
with `EBLOCKER_RPI_VERIFY_FINAL_APT=1` can complete. No production image hash or
version is claimed here.

## 1. Base image

| Property | Value |
| --- | --- |
| Base | Raspberry Pi OS Lite 64-bit Bookworm, release 2025-05-13 (pi-gen stage2, Debian 12.10 arm64) |
| Default file | `/var/lib/eblocker-vm/images/rpi/2025-05-13-raspios-bookworm-arm64-lite.img.xz` (`EBLOCKER_RPI_BASE_IMAGE`) |
| Compressed size / SHA-256 | 443,120,736 bytes / `62d025b9bc7ca0e1facfec74ae56ac13978b6745c58177f081d39fbb8041ed45` |
| Layout | MBR, disk identifier `0xd9c86127`; p1 FAT32 `bootfs` 512 MiB (`PARTUUID d9c86127-01`), p2 ext4 `rootfs` (~2.06 GiB, `PARTUUID d9c86127-02`) |
| Kernel / boot | `kernel8.img` and `kernel_2712.img` (`6.12.25+rpt`), `initramfs8`/`initramfs_2712`, 356 overlays |
| Default network | NetworkManager (no ifupdown, no dhcpcd5), `eth0`/`wlan0` because predictable naming is already disabled |

The base `.img.xz` is **only read** and never modified. The script records its
SHA-256 before the build and checks it again in the cleanup trap. The image is
decompressed into a disposable work directory, grown by 4096 MiB by default
(`EBLOCKER_RPI_ROOT_EXTRA_MB`) and the second partition is extended to the end
of the disk with `sfdisk` while preserving the MBR disk identifier, partition 1
and the root `PARTUUID`.

The base image contains Raspberry Pi OS first-boot hooks
(`init=/usr/lib/raspberrypi-sys-mods/firstboot`, `userconfig.service`,
`sshswitch.service`, `regenerate_ssh_host_keys.service`, the `pi` user with
`NOPASSWD` sudo, no SSH host keys). The build removes/disables them, removes
the `init=` hook from `cmdline.txt`, adds `net.ifnames=0`, and by default
removes SSH and locks the root account. If `EBLOCKER_RPI_ROOT_PASSWORD` is set
(non-empty), root SSH password login is enabled instead and SSH host keys are
generated on each Pi's first boot (see section 5). The image also maps a USB
Ethernet adapter to `eth0` at boot.

## 2. ARM64 package prerequisites

The build needs nine eBlocker packages, split by architecture:

**Architecture: `all`** (from `EBLOCKER_RPI_ALL_DEB_DIR`, default
`/var/lib/eblocker-vm/debs`; a colon-separated list is accepted):

* `eblocker-baseconfig`
* `eblocker-icapserver`
* `eblocker-ui`
* `eblocker-certificate-validator`
* `eblocker-lists` (version pattern `3.1.0~daily+<14 digits>`)
* `eblocker-squid-common` (`7.2-2` by default)

The four application packages must share one coherent build-qualified version
(`4.1.2.<14-digit timestamp>`). If `EBLOCKER_EXPECTED_VERSION` is empty, the
script selects the newest coherent set and fails if the four versions differ;
set `EBLOCKER_EXPECTED_VERSION` to pin an exact release.

**Architecture: `arm64`** (from `EBLOCKER_RPI_ARM64_DEB_DIR`, default
`/var/lib/eblocker-vm/rpi-build/debs`):

| Package | Default expected version |
| --- | --- |
| `eblocker-coredns` | `0.9-4` |
| `eblocker-network-tools` | `2.4.4` |
| `eblocker-squid` | `7.2-2` |

Expected versions can be overridden with `EBLOCKER_EXPECTED_COREDNS_VERSION`,
`EBLOCKER_EXPECTED_NETWORK_TOOLS_VERSION`, `EBLOCKER_EXPECTED_SQUID_VERSION`
and `EBLOCKER_EXPECTED_SQUID_COMMON_VERSION`.

Only `Architecture: arm64` files are accepted from the arm64 directory; amd64
packages are never substituted. If an arm64-native package is missing, the
script lists every missing package and exits with an error before any image
work starts.

The final APT repository used inside the image must contain
`main/binary-arm64/Packages` (and the `Architecture: all` packages in it). With
`EBLOCKER_RPI_VERIFY_FINAL_APT=1` (default) the build runs `apt-get update`
against the final HTTPS repository inside the image and fails if the arm64
index/verification is not available. `EBLOCKER_RPI_VERIFY_FINAL_APT=0` is only
for intermediate tests and still installs the final source list, keyring and CA
into the image.

## 3. Prerequisites and invocation

Run as `root` on a Debian/Ubuntu build host with:

* `qemu-aarch64-static` and an enabled `binfmt_misc` handler
  (`/proc/sys/fs/binfmt_misc/qemu-aarch64`; the script tries
  `systemctl restart systemd-binfmt` if necessary),
* `xz`, `sha256sum`, `dpkg`, `dpkg-deb`, `sfdisk`, `losetup`, `dmsetup`,
  `e2fsck`, `resize2fs`, `fsck.vfat`, `mkfs.vfat`, `blkid`, `blockdev`,
  `findmnt`, `flock`, `chroot`, `mount`, `umount`, `curl`, `gpg`, `gpgv`,
  `stat`, `truncate`, `sync`,
* the base `.img.xz`, the architecture `all` packages and the three arm64
  packages,
* network access inside the chroot to the Debian and Raspberry Pi OS
  repositories for base dependencies (unless cached/proxied), and access to
  the final LAN APT repository for `EBLOCKER_RPI_VERIFY_FINAL_APT=1`.

The build operates on a disposable copy in the work directory and uses a lock
(`flock` on `<work dir>/.build.lock`) to prevent two concurrent builds in the
same work root. The output directory is written only after verification,
compression and `xz -t` succeed. A failure leaves the previously built image
and `SHA256SUMS` untouched.

Examples (run from the repository root):

```bash
# Validate tools, inputs, CA/keyring and select packages; no image is created
sudo tools/rpi/build-rpi-image.sh --check

# Real build once all arm64 packages and the multiarch APT index are available
sudo EBLOCKER_RPI_EVIDENCE_DIR=/var/lib/eblocker-vm/evidence/hardening-20261221/rpi \
  tools/rpi/build-rpi-image.sh

# Optional intermediate test before the final APT index is published
sudo EBLOCKER_RPI_VERIFY_FINAL_APT=0 tools/rpi/build-rpi-image.sh

# Optional root SSH password login: read the password without echo, pass it
# only through the environment (never on a command line or in a file), then
# unset it again. The build script prints/logs no password.
read -rsp 'Root password for image: ' EBLOCKER_RPI_ROOT_PASSWORD; echo
export EBLOCKER_RPI_ROOT_PASSWORD
sudo -E tools/rpi/build-rpi-image.sh
unset EBLOCKER_RPI_ROOT_PASSWORD
```

Leave `EBLOCKER_RPI_ROOT_PASSWORD` unset or empty for the default secure image
(root locked, SSH removed). If it is non-empty, treat the value as a temporary
provisioning password and change it after the first SSH login.

`--check`/`--dry-run` validates inputs, the APT LAN CA/keyring fingerprint and
the package selection, builds the temporary local package repository in the
disposable work directory and prints the selected packages and planned output
path; it does not create or modify an image and its cleanup trap removes the
temporary build directory. `--help` prints the complete environment variable
reference.

### Environment variables

| Variable | Default | Purpose |
| --- | --- | --- |
| `EBLOCKER_RPI_BASE_IMAGE` | `/var/lib/eblocker-vm/images/rpi/2025-05-13-raspios-bookworm-arm64-lite.img.xz` | Base image (read-only) |
| `EBLOCKER_RPI_WORK_DIR` | `/var/lib/eblocker-vm/rpi-image/work` | Work root for disposable `build.XXXXXX` directories |
| `EBLOCKER_IMAGE_OUTPUT_DIR` | `/var/lib/eblocker-vm/images/rpi` | Output directory for `.img.xz` and `SHA256SUMS` |
| `EBLOCKER_RPI_ARM64_DEB_DIR` | `/var/lib/eblocker-vm/rpi-build/debs` | arm64-native package directory |
| `EBLOCKER_RPI_ALL_DEB_DIR` | `/var/lib/eblocker-vm/debs` | `Architecture: all` package directory or colon-separated list |
| `EBLOCKER_RPI_ROOT_EXTRA_MB` | `4096` | Extra root partition size in MiB (> 0) |
| `EBLOCKER_EXPECTED_VERSION` | empty (auto) | Pin the four application packages to an exact version |
| `EBLOCKER_EXPECTED_COREDNS_VERSION` | `0.9-4` | Expected arm64 CoreDNS version |
| `EBLOCKER_EXPECTED_NETWORK_TOOLS_VERSION` | `2.4.4` | Expected arm64 network-tools version |
| `EBLOCKER_EXPECTED_SQUID_VERSION` | `7.2-2` | Expected arm64 Squid version |
| `EBLOCKER_EXPECTED_SQUID_COMMON_VERSION` | `7.2-2` | Expected `eblocker-squid-common` version |
| `EBLOCKER_FINAL_APT_URL` | `https://10.0.17.138/eblocker` | Final eBlocker APT URL written to the image |
| `EBLOCKER_APT_LAN_CA` | auto: `<script dir>/eblocker-apt-lan-ca.crt` or `<script dir>/../vm/eblocker-apt-lan-ca.crt` (`tools/vm/eblocker-apt-lan-ca.crt` in the repo) | Local APT LAN CA certificate trusted inside the image |
| `EBLOCKER_APT_KEYRING` | empty | Optional local public keyring instead of downloading `<EBLOCKER_FINAL_APT_URL>/eblocker-apt.gpg` |
| `EBLOCKER_RPI_APT_UPGRADE` | `none` | `none`, `upgrade` or `dist-upgrade` for Debian/RPi base packages; eBlocker packages are held during the upgrade |
| `EBLOCKER_RPI_VERIFY_FINAL_APT` | `1` | `1` = final `apt-get update` against the HTTPS repository (requires arm64 index); `0` = skip only that verification |
| `EBLOCKER_RPI_ROOT_PASSWORD` | empty/unset | If non-empty, keep `openssh-server`, enable root SSH password login (`PermitRootLogin yes`, `PasswordAuthentication yes`, `UsePAM yes`, port 22), set the root password via `chpasswd` stdin after factory reset, remove build SSH host keys and generate fresh keys on first boot. Never logged/written; empty keeps root locked and SSH removed |
| `EBLOCKER_RPI_XZ_OPTIONS` | `-T0 -6` | xz options for final compression |
| `EBLOCKER_RPI_EVIDENCE_DIR` | empty | Optional evidence directory for logs, `verification.txt`, `build-summary.txt` |
| `EBLOCKER_KEEP_WORK` | `0` | `1` = keep the disposable work directory for debugging (cleanup still checks mounts/devices) |

The local APT LAN CA is the public certificate already used by the VM image
workflow (`tools/vm/eblocker-apt-lan-ca.crt`, SHA-256
`d9d897bfb66aabdeadc8bff255da5997f448ab9344ad945b42b7395cbe8370af`). It is
selected automatically via the relative fallback path; no duplicate copy is
required in `tools/rpi/`. The expected APT signing key fingerprint is
`28196AD226A85F18512B06D26C9CD2931A932182` (checked on download/copy and again
inside the finalized image).

## 4. Build flow

1. **Image preparation.** Decompress the base xz to a disposable raw image,
   validate the two-partition MBR layout, grow the file and partition 2 to the
   end of disk, check the MBR disk identifier and both PARTUUIDs are unchanged,
   run `e2fsck` and `resize2fs` on the root filesystem, and attach both
   partitions with a loop device plus `dmsetup linear` mappings (no partition
   scan, so no host automounter mounts them). Mount root at
   `<build>/chroot-root` and boot at `/boot/firmware`.
2. **Chroot setup.** Bind `/proc`, `/sys`, a tmpfs `/run`, `/dev/console` (to
   `/dev/null`), `/dev/pts` and `/dev/shm`; verify Debian 12 `bookworm` and
   architecture `arm64`; copy `qemu-aarch64-static` into the chroot; install
   `policy-rc.d` (exit 101) and wrappers for `systemctl` (run/start/stop/reload
   are no-ops; enable/disable/mask delegate to the real `systemctl`),
   `sysctl` (no-op, so `ipforward` never touches host sysctls) and
   `poweroff`/`reboot`/`halt`/`shutdown` (log `chroot-noop` instead of acting
   on the host). Install the local APT LAN CA and run
   `update-ca-certificates`.
3. **Base dependencies.** `apt-get update` and install
   `ifupdown`, `default-jre-headless`, `unzip`, `redis-server`, `tor`,
   `tor-geoipdb`, `net-tools`, `iptables-persistent`, `isc-dhcp-client`,
   `isc-dhcp-server`, `tshark`, `openvpn`, `ipset`, `sysstat`,
   `netcat-openbsd`, `traceroute`, `iputils-ping`, `procps`, `logrotate`,
   `libdbi-perl`, `libcap2-bin`, `ca-certificates`, `adduser`, `iproute2` and
   `firmware-realtek` with `--no-install-recommends` and noninteractive
   conffile handling; in root SSH mode also `openssh-server`.
4. **Network, SSH and root setup.** Purge `network-manager`,
   `raspberrypi-net-mods`, `modemmanager` and `userconf-pi` (and in the
   default no-SSH mode also `openssh-server`, `openssh-sftp-server` and `ssh`);
   remove NetworkManager/netplan/cloud files; write the ifupdown
   `/etc/network/interfaces` configuration (`lo`, `eth0` DHCP with
   `allow-hotplug`, `eth0:0` `169.254.94.109/16`, `eth0:1` `169.254.7.53/16`);
   keep `wpa_supplicant` installed but disabled and masked; enable `networking`;
   mask the Raspberry Pi `sshswitch`/`regenerate_ssh_host_keys` hooks; remove
   `firstrun.sh`/`userconf`/`custom.toml` from the boot partition; remove the
   `pi` user/home/sudoers. In the default mode delete `/etc/ssh`, `/root/.ssh`
   and `/var/lib/openssh` and lock root. With `EBLOCKER_RPI_ROOT_PASSWORD`
   non-empty, keep `openssh-server`, write `/etc/ssh/sshd_config` and
   `/etc/ssh/sshd_config.d/10-eblocker-root.conf` with `PermitRootLogin yes`,
   `PasswordAuthentication yes` and `UsePAM yes`, add
   `/etc/tmpfiles.d/eblocker-sshd.conf` for `/run/sshd` (`0755 root root`),
   ensure root home `/root`/shell `/bin/bash`, enable `ssh.service` (disable
   `ssh.socket`; the masked RPi hooks do not interfere), and do not lock root.
5. **eBlocker packages.** Build a temporary local `file:` APT repository in the
   work directory with the nine selected packages (`pool/` + `Packages` with
   MD5/SHA1/SHA256/SHA512 fields), bind-mount it at
   `/mnt/eblocker-local-repo`, start a temporary Redis inside the chroot for
   the `eblocker-lists` postinst (`--ignore-warnings ARM64-COW-BUG` is needed
   only under qemu-user), install all eBlocker packages with APT, and verify
   the package postinst effects (keystore secrets and registration truststore
   were generated, Tor instance symlink and groups exist, Redis `lists-version`
   matches the package timestamp, list data is present). The temporary local
   source is removed and Redis is stopped after installation.
6. **Appliance configuration.** Install the verified APT public keyring and the
   final `/etc/apt/sources.list.d/eblocker-apt.list` pointing at
   `EBLOCKER_FINAL_APT_URL` (default `https://10.0.17.138/eblocker`), configure
   hostname `eblocker`, `/etc/hosts`, mode-specific `/etc/issue` (using
   `\4{eth0}`; root SSH mode states that SSH root login is enabled, default
   says console locked/SSH disabled), `/etc/network/interfaces`,
   `/etc/resolv.conf` (`nameserver 127.0.0.1`), the first-boot keystore
   service, the lists-version sync service/script,
   `/usr/lib/eblocker/eblocker-usb-ethernet` with its enabled
   `eblocker-usb-ethernet.service`, and in root SSH mode
   `eblocker-firstboot-sshkeys.service`; enable the eBlocker/USB units,
   disable/mask the RPi SSH hooks, user config, Wi-Fi and DHCP-server units; in
   root SSH mode enable `ssh.service` and `eblocker-firstboot-sshkeys.service`
   and disable `ssh.socket`; verify installed package versions and
   architectures (`eblocker-coredns`, `eblocker-network-tools`, `eblocker-squid`
   arm64; application/all packages `all`; no amd64 eBlocker package). When
   `EBLOCKER_RPI_VERIFY_FINAL_APT=1`, run `apt-get update` against the final
   repositories, show `apt-cache policy eblocker-ui`, optionally upgrade base
   packages (`EBLOCKER_RPI_APT_UPGRADE=none` by default; `upgrade` or
   `dist-upgrade` holds eBlocker packages), then run `apt-get check` and
   `dpkg --audit`.
7. **Offline finalization.** Remove per-install keystore secrets, JWT key,
   SSL/Mobile key material and `pi`; reset `/etc/resolv.conf` to `127.0.0.1`;
   clear machine-id, history, logs, APT lists/caches, DHCP leases,
   `/tmp`/`/var/tmp` and build policy/wrappers. In default mode remove SSH
   material, lock root and mask SSH units; in root SSH mode keep
   `openssh-server` and sshd config, remove any `/etc/ssh/ssh_host_*` build
   keys, ensure `ssh.service`/`eblocker-firstboot-sshkeys.service` are enabled
   and `ssh.socket` is disabled. Run the real eBlocker `factory_reset` inside
   the chroot with the safe **no-op poweroff wrapper** (the script verifies the
   start/completion markers and that the poweroff wrapper was invoked; no host
   power action is possible); remove residual files recreated by the reset
   (`apt-get clean` lock files, logs, DHCP leases, `policy-rc.d`, temporary
   sources) and clean again. In root SSH mode, after the reset and post-reset
   cleanup, unlock root, write the password via `chpasswd` stdin (never on a
   command line, in logs or in evidence), clear the variable and check that
   the `/etc/shadow` root hash is active without printing it.
8. **Verification and image output.** Verify the finalized tree (OS/version,
   package versions/architectures, APT keyring fingerprint and LAN CA in the
   trust bundle, ifupdown/network/eth0/PARTUUID/`cmdline.txt`/firmware files,
   `firmware-realtek` and USB Ethernet kernel modules without blacklists,
   USB Ethernet helper/unit, mode-specific SSH state, enabled/masked units,
   cloud-init/`pi` absent, no secrets/SSL/Mobile/registration/filter/network/
   Redis state, no logs/leases/APT caches/tmp). Default mode verifies no SSH
   server / locked root / masked SSH units; root SSH mode verifies
   `openssh-server` installed, `ssh.service` and
   `eblocker-firstboot-sshkeys.service` enabled, `sshd_config`/drop-in and
   `sshd -t`/`sshd -T` effective `PermitRootLogin yes`/
   `PasswordAuthentication yes`/`UsePAM yes`, an active root shadow hash and
   no baked-in host keys (temporary test keys generated for `sshd -t` are
   removed again); reports only `root SSH enabled (password set)` without any
   secret. Unmount, run offline `e2fsck -f -n` on ext4 and `fsck.vfat -vn` on
   FAT32, detach dm/loop devices, compress with `xz` (`-T0 -6` by default), test
   with `xz -t`, atomically move to
   `eblocker-rpi-<eblocker-icapserver-version>-arm64.img.xz` and write
   `SHA256SUMS`. Teardown/cleanup traps always unmount tracked mounts, check
   `findmnt` before deleting directories, release dm/loop devices, remove the
   work directory unless `EBLOCKER_KEEP_WORK=1`, and re-check the base image
   SHA-256.

The output file name uses the installed `eblocker-icapserver` version, for
example `eblocker-rpi-<version>-arm64.img.xz`; `SHA256SUMS` contains one line
with the SHA-256 and file name.

## 5. Network, APT and first-boot behavior

* **Network:** the image uses `ifupdown` + `eth0` DHCP with the eBlocker
  link-local aliases (`169.254.94.109`, `169.254.7.53`) and
  `/etc/resolv.conf -> nameserver 127.0.0.1`. NetworkManager, ModemManager and
  Raspberry Pi network mods are purged; Wi-Fi supplicant is masked; `eth0` is
  guaranteed by the existing `99-default.link`/`73-usb-net-by-mac.link`
  symlinks plus `net.ifnames=0` in `cmdline.txt` and the boot-time USB
  Ethernet mapping below.
* **USB Ethernet:** `firmware-realtek` and `iproute2` are installed and the
  kernel USB Ethernet modules (`r8152`, `cdc_ether`, `cdc_ncm`,
  `ax88179_178a`, `asix`, `rndis_host`, ...) remain available without
  blacklists. The enabled `eblocker-usb-ethernet.service` runs
  `/usr/lib/eblocker/eblocker-usb-ethernet` as a oneshot after
  `local-fs.target`/`systemd-udevd.service` and before `networking.service` and
  the eBlocker services. It waits for udev (`udevadm settle --timeout=5`) and at
  most 5 seconds, then inspects `/sys/class/net/*`: an Ethernet interface (type
  1) whose `device/subsystem` is USB is a candidate, except onboard Raspberry
  Pi USB LAN controllers (`smsc95xx` for Pi 1-3/Zero, `lan78xx` for Pi 3B+/
  Compute Module; platform controllers such as `bcmgenet` are not USB). If the
  USB adapter is already `eth0` or no USB adapter exists, nothing changes. If
  `eth0` is missing, the first USB adapter is renamed to `eth0`. If `eth0` is
  an onboard interface, `eth0` is first moved to a free temporary name
  (`ebtmp0`, ...), the USB adapter is renamed to `eth0`, and the onboard
  interface takes the USB adapter's old name (for example `eth1`) and stays
  down so it cannot create a second default route. `networking.service` then
  brings up `eth0` via DHCP (`auto eth0` + `allow-hotplug eth0`). Errors are
  logged and partial swaps are rolled back; there is no unbounded loop.
* **USB Ethernet hotplug limits:** attach the USB adapter **before boot** for
  automatic `eth0` selection (including swapping an onboard `eth0`). On
  Pi Zero/Pi 1-3 without onboard Ethernet, a USB adapter plugged in later
  appears as `eth0` and is handled by `allow-hotplug eth0` + ifupdown DHCP. On
  models with an onboard `eth0`, hot-plugging a USB adapter after boot does
  **not** swap the live `eth0` (there is no udev-triggered live rename, to
  avoid disrupting an active network); reboot with the adapter attached. The
  rename/swap logic can be tested on the host with fake sysfs/mock `ip` using
  `EBLOCKER_SYSFS_ROOT`, `EBLOCKER_IP_CMD`, `EBLOCKER_UDEVADM_CMD` and
  `EBLOCKER_USB_ETH_WAIT_SECONDS`.
* **Root SSH login (optional):** by default the image has no SSH server, root
  is locked and `/etc/issue` says SSH is disabled. If
  `EBLOCKER_RPI_ROOT_PASSWORD` is non-empty at build time, `openssh-server`
  stays installed, `PermitRootLogin yes`, `PasswordAuthentication yes` and
  `UsePAM yes` are set in both `/etc/ssh/sshd_config` and
  `/etc/ssh/sshd_config.d/10-eblocker-root.conf`, `ssh.service` is enabled on
  port 22 (`ssh.socket` is disabled), and the root password is written via
  `chpasswd` stdin after factory reset. No build host SSH keys are shipped:
  `/etc/ssh/ssh_host_*` are removed during finalization and the enabled
  `eblocker-firstboot-sshkeys.service` runs `/usr/bin/ssh-keygen -A` on first
  boot when `/etc/ssh/ssh_host_ed25519_key` is missing (before
  `ssh.service`/`ssh.socket`), so every Pi gets its own keys. The password is
  never printed, logged, written to evidence or passed in argv; provide it via
  the environment (for example `read -rsp` + `sudo -E` + `unset` as in section
  3) and treat it as temporary: change it after first login with `passwd`. No
  additional `pi`/regular user is created; `userconf`/cloud-init remain
  removed.
* **APT LAN CA/source:** the public LAN CA from `tools/vm/eblocker-apt-lan-ca.crt`
  is installed at `/usr/local/share/ca-certificates/eblocker-apt-lan-ca.crt`
  and included in the system trust bundle. The APT keyring is placed at
  `/etc/apt/keyrings/eblocker-apt.gpg` and checked against fingerprint
  `28196AD226A85F18512B06D26C9CD2931A932182`; the final source is
  `deb [signed-by=/etc/apt/keyrings/eblocker-apt.gpg] <EBLOCKER_FINAL_APT_URL>
  stable main`. `EBLOCKER_FINAL_APT_URL` and `EBLOCKER_APT_LAN_CA` can be
  changed for another LAN APT endpoint/CA; `EBLOCKER_APT_KEYRING` allows a
  local public keyring instead of a download.
* **First boot / keystore:** no per-install secrets are baked into the image.
  `/opt/eblocker-icap/keys/keystore-secrets.properties`,
  `jwt-signing.key`, `keys/ssl/*`, `keys/mobile/*` and registration data are
  removed during finalization. The enabled
  `eblocker-firstboot-keystore.service` (condition: keystore file missing,
  ordered before `icapserver`/`certvalidator`) runs
  `/opt/eblocker-icap/scripts/migrate-keystore-secrets` on first boot.
  `eblocker-lists-version.service` restores Redis `lists-version` from the
  installed `eblocker-lists` package on every boot; `/opt/eblocker-lists/news/daily-news.json`
  is created as an empty `[]` placeholder. In root SSH mode, the enabled
  `eblocker-firstboot-sshkeys.service` additionally generates fresh SSH host
  keys before `ssh.service`/`ssh.socket`.
* **Factory reset offline:** `factory_reset` is executed inside the chroot
  during the build (not on first boot), with the poweroff wrapper intercepting
  its final shutdown. The resulting filesystem is already factory-reset and
  contains no build user `pi`, no registration/license data and no build
  logs/state. In default mode it contains no SSH and root is locked; in root
  SSH mode `openssh-server` and the sshd config remain, the root password is
  set only after the reset/cleanup, and SSH host keys are generated on first
  boot.
* **Raspberry Pi Imager:** flash the generated `.img.xz` as a custom OS image
  (verify the accompanying `SHA256SUMS` first). Do **not** enable Raspberry Pi
  Imager "OS Customisation" features that rely on `userconf`/`firstboot`/SSH:
  they are intentionally removed/disabled. Boot the Pi on the wired `eth0`
  network (or a USB Ethernet adapter attached before boot), wait for DHCP, then
  open the settings URL printed in `/etc/issue` (`http://<pi-ip>:3000/` or
  `https://<pi-ip>:3443/`). In default mode SSH and serial/console login are
  disabled by design; in root SSH mode SSH is active on port 22 with root
  password login—change the temporary root password after the first login.

## 6. Verification, evidence and limits

The build performs comprehensive in-chroot and offline verification before
publishing the output; with `EBLOCKER_RPI_EVIDENCE_DIR` set it writes
`verification.txt`, `build-summary.txt`, filesystem check logs and interceptor/
factory-reset logs (no secrets). Basic post-build checks on the host:

```bash
cd /var/lib/eblocker-vm/images/rpi
sha256sum -c SHA256SUMS
xz -t eblocker-rpi-<version>-arm64.img.xz
```

**Limits / open items:**

* The Phase-1 mechanics test run (with real `all`/arm64 CoreDNS/network-tools
  packages and a test-labeled Squid package) validated the chroot, package
  installation, factory reset, filesystems, xz compression and checksums; the
  test image was not a deliverable and was deleted. A final production image
  still awaits the real `eblocker-squid_7.2-2_arm64.deb` and the final arm64
  APT index; no final image is published by this repository state.
* Full Raspberry Pi hardware boot (serial console, DHCP/UI, first-boot
  keystore/registration, factory reset after first boot) is not performed by
  this build script; qemu-user chroot/image inspection verifies the filesystem
  and configuration, not ARM hardware/firmware boot. A real Pi boot test is
  recommended before release.
* The root SSH mode and USB Ethernet boot mapping are verified by build-time
  configuration checks/`sshd -t`/`sshd -T` and host-side fake-sysfs/mock-`ip`
  tests of `tools/rpi/eblocker-usb-ethernet`; no real Raspberry Pi hardware
  boot, SSH login or physical USB Ethernet adapter/hotplug test is performed
  in this repository state. Real hardware should confirm first-boot SSH host
  key generation, root password login, USB adapter rename/onboard swap and the
  documented hotplug limits.
* `EBLOCKER_RPI_APT_UPGRADE=none` is the default for a deterministic build;
  `upgrade`/`dist-upgrade` (including kernel/initramfs postinsts under qemu)
  should be tested separately before selecting them for a release.
* The build host needs `qemu-aarch64-static`/binfmt support and root; no
  secrets or private signing keys are copied into the output image or logs.
