# Design: Image Integrity and Verified Boot for eBlockerOS (Shedowe Edition)

Date: 2026-12-30
Status: Draft for maintainer review (concept only; no implementation and no new images built)

## 1. Intent and threat model

The maintainer asked for a "breakout-proof" design so that a normal user cannot
grant themselves Developer Mode, and for tamper-proof images while Developer
Mode is not unlocked. The scope explicitly includes Raspberry Pi 4/5 alongside
the x86-64 VM images (qcow2/vdi/vmdk). This document drafts the target
architecture, options, verification concept and open decisions; it does not
implement code or change any image build.

### Threat classes

1. **Normal user or remote attacker without admin password or OS root.**
   Includes LAN clients of the web UI/API, unauthenticated network clients,
   and someone exploiting an exposed service inside eBlockerOS. Goal: they
   cannot obtain OS root/SSH, cannot activate Developer Mode, cannot forge or
   copy an activation token, cannot bypass the inactive-state checks, and
   cannot silently modify the OS, boot chain or verification code.
2. **Physical access to the device, SD card or disk, or root on the VM host.**
   Includes reading/writing the disk, replacing the bootloader, attaching a
   serial console, using `rpiboot`/JTAG on a Pi, or using the hypervisor
   (including QEMU guest agent or VM console) on a VM. Software cannot stop an
   owner with this access: the disk, boot files, persistent state and guest
   memory are ultimately under their control. What can realistically be
   achieved is a **hardware-anchored boot chain** (so modified boot code or
   rootfs does not run), **tamper detection** (dm-verity, measured boot), an
   **irreversible OTP fuse** on Pi where approved, and locked boot media/JTAG.
3. **Malicious package or configuration changes.** Includes a compromised or
   malicious APT repository/package, tampered configuration, or injected
   systemd unit/drop-in. A signed package feed is not sufficient if the feed's
   key is stolen or if a writable `/etc` can add boot-time units; the verified
   root image, an offline release signing key and a small allowlist of
   writable state paths are the boundary.

### Honest limits

- No DRM or anti-owner guarantee: an owner with physical/root/disk access can
  always copy, reflash, debug or replace the device; a VM host root can change
  OVMF variables, inspect guest memory, attach devices or use the guest agent.
  A hardware fuse protects against *unauthorised* boots, not against the owner
  who holds the signing key.
- On Raspberry Pi 4/5 there is no onboard TPM; OTP only stores a public-key
  hash (not a secret) and is one-time programmable. A TPM HAT is an optional
  add-on, not a platform guarantee.
- A VM vTPM (swtpm) is trustworthy only relative to the host; it raises the
  bar for disk cloning and silent guest tampering but is not a physical root
  of trust against a malicious host.

### Trust anchors

- **Developer Mode token:** Ed25519 signing key held only by the license
  service; its public key is embedded in eBlockerOS. Tokens are device-bound
  (`deviceId`) and verified offline; activation requires the online rotating
  key from the license service. The license server's HMAC rotation secret is
  separate.
- **Release/update signing key(s) (new):** offline-custodied key(s) signing
  Pi `boot.img`/`boot.sig`, VM boot artifacts (UKI or GRUB/kernel/initramfs),
  dm-verity root hashes and update bundles. This is separate from the existing
  APT repository GPG key (fingerprint `28196AD226A85F18512B06D26C9CD2931A932182`,
  verified by both image build scripts) and from the developer signing key.
- **x86-64 VM:** UEFI Secure Boot keys (custom PK/KEK/db in OVMF variables),
  optionally vTPM 2.0 (swtpm) with an attestation identity and sealed state.
- **Raspberry Pi 4/5:** Raspberry Pi boot ROM key in silicon, SPI EEPROM
  bootloader, customer RSA-2048 public-key hash in OTP, and the signed
  `boot.img` (kernel, initramfs, device tree and on BCM2711 GPU firmware).
  Optionally an external SPI TPM 2.0 HAT.

## 2. Verified baseline in the repository

- **VM image build** (`tools/vm/build-vm-image.sh`): Debian 12 genericcloud
  amd64, 9 GiB disk, temporary cloud-init build then removal, packages from
  the signed eBlocker APT repository (`https://10.0.17.138/eblocker`, exact
  versions and key fingerprint checked), GRUB with serial console, finalize
  removes per-install keystore secrets, creates the first-boot keystore unit,
  purges `openssh-server`/`openssh-sftp-server`, removes `/etc/ssh`, deletes
  the build user, locks root (`passwd -l root`, `usermod -L root`) and runs
  `factory_reset`. Output is converted from qcow2 to qcow2/VDI/VMDK and
  checksummed. The current verification VM106 (Proxmox) runs SeaBIOS/i440fx
  without a vTPM (`workflows/proxmox/README.md`); `qemu-guest-agent` is
  installed and enabled, which gives the VM host root command execution in
  the guest.
- **Raspberry Pi image build** (`tools/rpi/build-rpi-image.sh`): Raspberry Pi
  OS Lite 64-bit Bookworm 2025-05-13, MBR with p1 FAT32 `bootfs` (512 MiB) and
  p2 ext4 `rootfs`, `kernel8.img` and `kernel_2712.img`
  (`6.12.25+rpt-rpi-v8`/`-2712`), `initramfs8`/`initramfs_2712`. Base upgrades
  are disabled by default (`EBLOCKER_RPI_APT_UPGRADE=none`; 210 pending base
  upgrades including 19 kernel/Raspi were recorded), the chroot temporarily
  disables `update-initramfs` (qemu-user cannot run `mkinitramfs` with
  `MODULES=dep`) and restores `update_initramfs=yes` without rebuilding the
  shipped initramfs. First-boot root auto-expand (`tools/rpi/eblocker-expand-root`)
  requires MBR with exactly two partitions, root as last partition p2 and
  ext4, grows p2 online and writes `/var/lib/eblocker/expand-root.done`.
  Factory reset runs in the chroot with a no-op poweroff wrapper. Default
  no-SSH mode locks root and removes SSH when `EBLOCKER_RPI_ROOT_PASSWORD` is
  unset; the latest built 4.6.8 Pi image was built in **Root-SSH mode**
  (`openssh-server` enabled, root password hash active, first-boot host keys).
  Pi 4 was tested last; Pi 5 was not, and the Pi is currently off/not on site.
- **APT repository** (`tools/apt-server/`): `publish.sh` signs the multiarch
  repository with a GPG key whose private file is `0600`; `configure-client.sh`
  verifies `InRelease` with `gpgv`. `eblocker-updater` currently runs
  `apt-get update` and `dist-upgrade` in the running guest.
- **Developer Mode design** (being implemented in parallel): activation is
  online-only with a rotating key (current and previous 60 s step accepted),
  returns an Ed25519 device-bound token stored at
  `/opt/eblocker-icap/developer/activation.json` (`0600`), verified against an
  embedded public key. Inactive defaults: `openssh-server` installed but
  disabled, no listener on port 22, root locked, no host keys in images, dev
  API endpoints 403 until active. Privileged helpers live in
  `/opt/eblocker-icap/scripts/` and are invoked via the setuid-root
  `script_wrapper` (`root:icapd 4750`). Future image builds are planned to
  keep `openssh-server` installed but disabled and strengthen CI assertions;
  on `main` today the VM build still purges it and the built 4.6.8 Pi image
  (Root-SSH mode) has an active SSH listener, so the no-listener/root-locked
  default is a target that must be reconciled in the image scripts.
- **OS-level gate gap:** `script_wrapper` executes any script in
  `/opt/eblocker-icap/scripts/` as root for the unprivileged `icapd` process.
  Developer helpers are in that directory and Developer Mode gating is in the
  Java backend (`isActive()`), so code execution as `icapd` could call
  `script_wrapper developer_root_password ...` / `developer_ssh enable`
  directly without a token. `icapserver.service` keeps `NoNewPrivileges=false`
  for this setuid helper, has a broad `ReadWritePaths` list and a capability
  set without `CAP_SYS_ADMIN` but including `CAP_SETUID`/`CAP_DAC_OVERRIDE`;
  its sandbox is not the Developer Mode boundary (see section 5).

## 3. x86-64 VM images

### Target design (recommended option A)

- **Firmware and boot chain:** switch to UEFI (OVMF) with custom Secure Boot
  keys only (own PK/KEK/db, no Microsoft keys). Sign a Unified Kernel Image
  (kernel + initramfs + command line + dm-verity root hash) or signed
  GRUB + kernel + initramfs with the eBlocker db key. Chain: OVMF -> signed
  boot image -> kernel -> initramfs -> dm-verity root. Two signed boot entries
  (slot A/B) with fallback; a modified kernel, initramfs, command line or
  root hash fails signature verification.
- **Rootfs and partitions:** GPT layout with ESP (FAT, boot artifacts),
  `root-A` and `root-B` (read-only ext4 each protected by dm-verity with a
  signed root hash; hash tree stored alongside the slot), and a writable
  persistent partition holding state. Persistent data may optionally be LUKS
  with a vTPM-sealed key (phase 2; needs a recovery key and re-seal handling
  after updates because PCR values change).
- **Writable persistence:** mount only an explicit allowlist from the
  persistent partition, matching today's writable paths, for example
  `/opt/eblocker-icap/{conf,keys,developer,registration}`, `/var/lib`,
  `/var/log`, `/etc/network`, `/etc/resolv.conf`, `/etc/squid`,
  `/etc/openvpn`, `/etc/dhcp`, `/etc/unbound/unbound.conf.d` (developer debug
  drop-in), account state (`/etc/shadow`) and the SSH/developer configuration.
  Do **not** use a writable full `/etc` overlay: that would let a
  configuration change add boot-time systemd units and defeat the verified
  root. Keep `/usr` and systemd unit files immutable; statically enabled units
  stay in the signed image; adapt developer helpers to write only allowlisted
  persistent paths (for example an sshd `Include` from a persistent directory
  instead of writing `/etc/ssh/sshd_config.d`).
- **First boot, factory reset and recovery:** first-boot provisioning
  (keystore secrets, machine-id/device identity, registration) writes to the
  persistent partition; the root slots stay pristine. Factory reset wipes the
  persistent partition and resets/selects the pristine slot (removing the
  Developer Mode token/root password/SSH keys). Recovery uses the previous
  slot or re-import of a signed image; root/disk attackers can always
  re-import an image, so this is not a security boundary.
- **Updates:** in-place `apt-get dist-upgrade` cannot modify a dm-verity root.
  Use signed image/update bundles verified with the release key, written to
  the inactive root slot, followed by reboot with automatic fallback. Signed
  APT remains the build/legacy path; package-level updates could later
  generate a new signed slot. Storage overhead is roughly one extra root
  image.
- **vTPM (optional, phase 2):** Proxmox/QEMU can add a vTPM via `swtpm`.
  Measured boot records firmware/boot stages into PCRs for local policy or
  remote attestation; a secret (for example the persistent LUKS key) can be
  sealed to expected PCR values. This requires OVMF+vTPM in the VM
  configuration; it is absent on VM106 today and does not protect against a
  malicious VM host.
- **Formats and build impact:** `build-vm-image.sh` must create the ESP,
  slots and persistent partition, run `veritysetup`, sign boot artifacts and
  update conversion/verification; signing keys never live in the repository
  or image. qcow2/VDI/VMDK remain disk containers, but OVMF variables with
  custom keys and the vTPM are hypervisor-side, not inside a VDI/VMDK file.
  Validated support is expected to be Proxmox/KVM first (VirtualBox/VMware
  custom-key Secure Boot is a separate question); no images built until
  approved.

### VM options and trade-offs

| Option | What it gives | Limits / cost |
| --- | --- | --- |
| **A. Custom UEFI keys + signed UKI/GRUB + dm-verity + A/B (+ vTPM)** | Strongest chain: unsigned boot files/rootfs do not boot; offline release key; atomic updates; optional vTPM sealing. | High effort (partition/A-B/update rework, key custody, OVMF vars per VM); legacy BIOS and simple VDI/VMDK consumers need a compatibility decision. **Recommended target for Proxmox/KVM.** |
| **B. Stock shim + Debian-signed GRUB/kernel under Microsoft keys + dm-verity** | Works with standard UEFI Secure Boot firmware and stock OVMF vars; lower deployment friction. | Trusts third-party CA; shim/GRUB does not normally verify the initramfs/command line, so the verity root hash/initramfs needs a signed UKI or custom db key anyway; medium effort. Compatibility profile, not the strongest guarantee. |
| **C. Lighter signed kernel + dm-verity on existing SeaBIOS/GRUB** | Low effort; detects rootfs modification at boot; useful lab/interim step. | Bootloader, kernel and command line remain replaceable by anyone with disk access; not breakout-proof, only tamper-evident against casual/non-root changes. |

## 4. Raspberry Pi 4 and 5

### Platform facts and constraints

- Pi 4 (BCM2711) and Pi 5 (BCM2712) use the SPI EEPROM bootloader (no
  `bootcode.bin`; Pi 5 has no `elf` firmware and is self-contained in the
  EEPROM). Secure boot uses a customer RSA-2048 key pair: the hash of the
  customer public key is written to SoC OTP (`program_pubkey=1`), and
  `SIGNED_BOOT=1` makes the bootloader load `boot.img` and verify `boot.sig`.
  On BCM2712 (Pi 5) the customer key also signs the EEPROM bootloader; on
  BCM2711 (Pi 4) the EEPROM bootloader is signed by Raspberry Pi and the
  customer key authenticates the boot image (EEPROM configuration updates
  must also be signed with the customer key). The verified `boot.img`
  typically contains kernel, initramfs, device tree and, on BCM2711, GPU
  firmware; command line and initramfs are therefore covered by the signed
  boot image.
- **OTP is irreversible:** once `program_pubkey` is set, the key hash cannot
  be changed, downgrade to a bootloader without secure boot is not possible,
  and the private key becomes a lifetime dependency for boot images and
  updates (per Raspberry Pi `usbboot` secure-boot documentation). Recovery
  needs a matching signed bootloader/boot image; losing the key means no
  future boot/update changes for fused boards. OTP can also revoke the
  development key, optionally lock VideoCore JTAG (`program_jtag_lock=1`) and
  (with newer recovery firmware) write optional bootloader anti-rollback
  versions (`program_arb=1`, up to eight revocations).
- **No onboard TPM:** Pi 4/5 do not have a TPM. An external SPI TPM 2.0 HAT
  is possible but adds unit cost, device-tree/kernel integration and can be
  physically removed; it gives measured boot/sealing, not prevention of
  tampered boot by itself.
- **Boot media and FAT:** SD, USB, NVMe and network boot all exist. With OTP
  secure boot, any media can only boot a validly signed `boot.img`, so boot
  order changes and a writable FAT boot partition cannot inject unsigned
  code; they can cause denial of service or roll back to an older signed
  image unless anti-rollback is used. Without OTP fuse, EEPROM secure-boot
  settings themselves are not protected against a physical attacker with
  `rpiboot`.
- **Model differences:** the current image ships both `kernel8.img` (Pi 4)
  and `kernel_2712.img` (Pi 5) with `initramfs8`/`initramfs_2712`. Signing
  must produce a valid signed boot image for both models (or model-specific
  signed images); this needs real Pi 4 and Pi 5 validation.
- **Interaction with the existing Pi build:** the pinned 6.12.25 kernel,
  shipped initramfs, DT and GPU firmware must be frozen and reproducible
  inputs for signing; the `dist-upgrade` blocker must be resolved separately,
  and the chroot initramfs workaround cannot be used for a production signed
  image whose initramfs must contain the verity tools. The MBR/two-partition
  assumption of `eblocker-expand-root` is incompatible with A/B slots plus a
  persistent partition; auto-expand must be redesigned to grow the last
  persistent partition (or a dedicated data partition) while root slots stay
  fixed, with the marker on persistent state. Factory reset must reset the
  active slot and wipe persistent state rather than only cleaning a single
  rootfs. Root-SSH build mode conflicts with the default no-SSH Developer
  Mode posture for verified images.

### Pi options and trade-offs

| Option | What it gives | Limits / cost |
| --- | --- | --- |
| **A. Full OTP-fused secure boot + dm-verity + A/B (`tryboot`) + persistent** | Hardware-anchored boot chain; only signed `boot.img` boots from any media; unsigned kernels/initramfs/cmdline/rootfs rejected; atomic updates with fallback. | Irreversible OTP programming; lifetime RSA key custody/backup; per-batch provisioning and sacrificial test units; key loss/board corruption has no software recovery; high effort. **Recommended target after staging.** |
| **B. External TPM 2.0 HAT + U-Boot/measured boot + sealed secret + dm-verity (no OTP fuse)** | No irreversible fuse; measured boot/attestation and sealed secrets; key rotation possible. | Extra HAT on every unit; U-Boot/TPM integration on Pi 4/5; HAT can be removed; measured boot withholds secrets but does not prevent tampered boot; high cost/effort, optional niche. |
| **C. Lighter signed boot without OTP fuse + dm-verity/tamper-evident** | No irreversible provisioning; raises the bar for remote/non-root tampering and detects rootfs corruption; smooth staging path. | Physical attacker can replace EEPROM secure-boot config/public key with `rpiboot`; older Pis without secure boot get verity/tamper evidence only. **Lab/staging step and fallback for unfused/older devices.** |

**Recommendation:** implement signed `boot.img`, dm-verity rootfs, persistent
partition and A/B layout in `tools/rpi/build-rpi-image.sh` first; validate on
Pi 4 and Pi 5 with secure boot enabled but OTP unfused; only after explicit
approval provision production units with OTP fused and keep the unfused
tamper-evident profile for older or non-fused devices. TPM HAT is out of
scope unless the maintainer requires it.

## 5. Developer Mode boundary and how the pieces fit

Layers of protection:

1. **Verified boot and read-only root:** Secure Boot/OTP-signed boot plus
   dm-verity plus signed updates prevent silent changes to the OS, developer
   binaries, helper scripts and boot chain. Rootfs is read-only; only
   allowlisted persistent paths are writable.
2. **Locked defaults:** no SSH listener, `ssh.service` disabled, root account
   locked, console/serial login locked, no host keys baked in, Developer API
   endpoints return 403 before activation, no developer debug config applied.
3. **OS-level Developer Mode gate (new, required):** move developer helper
   execution behind a root-owned gate that verifies the Ed25519 token and
   device binding (and active state) at the OS level, and make generic
   `script_wrapper` refuse `developer_*` scripts (or move developer scripts
   out of its directory and invoke them only through the gate). Java
   `isActive()` stays as the API/UI check. Without this, compromise of
   `icapd` bypasses the developer boundary through the setuid wrapper; the
   systemd sandbox of `icapserver` (`NoNewPrivileges=false`, broad writable
   paths) is not a substitute.
4. **Activation:** online-only rotating key; admin session plus current key
   required; rate-limited; license service private key never leaves the APT
   host; returned token is device-bound, stored `0600` on persistent state.
   A token copied from another device fails the `deviceId` check (unless the
   attacker also has disk/root access to change `deviceId`, which is threat
   class 2).
5. **SSH, root password and console:** `developer_root_password`,
   `developer_ssh` and `developer_console` only run when active; SSH remains
   disabled until explicitly enabled after activation and a root password or
   key exists. Root password unlock applies to local/serial/web consoles as
   well; keep serial getty disabled or gated, and note VM serial console is
   currently enabled (`serial-getty@ttyS0`). With a read-only rootfs, sshd
   drop-in/unit changes must use persistent configuration paths or runtime
   start under the gate.

**What an attacker without the license key or admin password cannot do:**
activate Developer Mode (offline activation fails; an admin session alone is
not enough), forge a token (Ed25519 key is only on the license server), reuse
another device's token, set a root password, enable SSH/open port 22, use the
web console, invoke developer helpers (OS gate), modify system binaries/root
files (verity), or silently replace the kernel/bootloader/initramfs (Secure
Boot/OTP). All of this assumes the device boots the genuine verified image.

**What still requires physical/root access (and cannot be prevented by
software):** replacing the disk or boot media, editing persistent state,
copying a valid token together with a matching `deviceId` from an owned
device, using VM host/QGA or the hypervisor console, attaching a debugger or
reading guest memory, reconfiguring OVMF/vTPM, reflashing unfused devices.
On an OTP-fused Pi the owner additionally needs the customer private key to
boot a different image. Measured boot can make some of these detectable via
attestation but not preventable.

## 6. Staged rollout proposal

- **Stage 0 (no image rebuild):** add the OS-level developer helper gate and
  remove developer scripts from generic `script_wrapper` reach; enforce
  default no-SSH/root-locked posture and stop relying on Root-SSH mode as the
  default Pi build; extend `tests/ci/test-security-hardening.sh`; reconcile
  the developer-mode packaging change (keep `openssh-server` installed but
  disabled). No product image build.
- **Stage 1 (prototype, approval required):** VM verified-boot prototype
  (OVMF custom keys + signed UKI or GRUB + dm-verity + persistent + A/B) tested
  in VM106 lab after adding OVMF/vTPM; Pi build-pipeline prototype (signed
  `boot.img` + dm-verity + new partition layout + auto-expand replacement)
  validated offline/chroot; document key custody and provisioning procedure.
- **Stage 2 (hardware lab):** Pi 4 and Pi 5 hardware validation with unfused
  secure-boot EEPROM; VM A/B update and optional vTPM sealing; decide
  VDI/VMDK compatibility profile.
- **Stage 3 (production, explicit approval):** OTP fuse provisioning for a
  production batch with key custody/backup, signed update channel, factory
  reset/recovery documentation, then release new images.
- **Out of scope now:** Pi 1-3/Zero and models without this secure-boot chain,
  TPM HAT unless chosen, non-KVM hypervisor verification, encryption for
  confidentiality, and in-place conversion of deployed devices (verified boot
  needs new images/reflash; the APT path remains as-is until then).

## 7. Verification concept

- **VM106 lab:** currently SeaBIOS/i440fx without vTPM, so verification needs
  OVMF firmware and a vTPM (swtpm) added to the test VM. Prove secure boot is
  enabled with the intended keys (`bootctl status`/`mokutil --sb-state` as
  applicable), signed boot image chain, dm-verity active on the rootfs, a
  one-byte rootfs modification makes boot fail, unsigned kernel/initramfs/
  command line/root hash is rejected, signed A/B update switches slots and
  falls back on failure, persistent state survives updates, factory reset
  wipes state/token/root password/SSH keys, and optional vTPM sealing only
  releases the secret with matching measurements. Developer Mode checks:
  inactive endpoints 403, no port 22, root locked, no SSH helper effects;
  direct invocation of developer helpers as `icapd`/`script_wrapper` is
  refused by the OS gate without a token; online activation works with the
  current key, offline activation fails, rotated-out keys are rejected, a
  token copied from another device is rejected, old token still works
  offline after activation, and no key/token/password appears in logs or
  evidence. Also verify the `qemu-guest-agent` decision for verified images.
- **Pi 4/5 lab:** the Pi is currently off/unavailable, and there is no Pi
  access without approval. Tests require designated Pi 4 and Pi 5 units,
  plus sacrificial units for OTP programming because fusing is irreversible:
  signed `boot.img` boots, unsigned/tampered `boot.img` is rejected, after
  OTP fuse the key hash cannot be changed, `vcgencmd otp_dump` and
  `/proc/device-tree/chosen/bootloader/signed` confirm the state (no secrets
  in evidence), dm-verity corruption fails boot, `tryboot` A/B fallback
  works, new partition layout with auto-expand on a larger SD card works,
  factory reset restores slot/persistent state, default has no SSH listener
  and root locked, and Pi 4 (`kernel8.img`) vs Pi 5 (`kernel_2712.img`)
  differences are covered. The pinned 6.12.25 kernel and shipped initramfs
  need explicit signing checks.
- **CI/static checks:** extend `tests/ci/test-security-hardening.sh` for
  developer-helper allowlisting/OS gate, verity/signature inputs and secret
  scanning without weakening existing tests. No new images are built until
  the maintainer approves.

## 8. Open questions for the maintainer (ranked)

1. **Pi OTP fuse and key custody:** approve irreversible OTP
   `program_pubkey` on production Pi 4/5 images? The key hash can never be
   changed; who generates/backs up the RSA-2048 signing key, how are units
   provisioned, and which sacrificial Pi 4/5 may be fused for verification?
   Alternatively ship unfused signed images (option C) until these are
   settled.
2. **VM Secure Boot trust model and hypervisors:** custom UEFI keys (strong;
   requires OVMF variables/Secure Boot setup per VM, effectively a
   Proxmox/KVM verified profile with limited VDI/VMDK compatibility) versus
   stock Microsoft/Debian shim keys (easier deployment, weaker initramfs/
   command-line coverage, third-party CA in trust chain) versus both profiles?
   Is vTPM (swtpm) mandatory or optional?
3. **Update mechanism:** approve image-based signed A/B updates for verified
   images (replacing in-place APT `dist-upgrade` in the updater, with
   partitioning/storage and UI update-flow changes), or keep signed APT
   updates only and accept that dm-verity/verified root cannot be maintained
   that way?
4. **Writable state and recovery:** accept an allowlisted persistent
   partition (optionally LUKS with vTPM sealing) with factory reset wiping
   it, and recovery only via previous slot/signed image reflash? What must
   happen if a vTPM or signing key is lost, and is there any in-place
   migration expectation for existing devices (recommendation: no; reflash)?
5. **Pi Root-SSH mode and existing images:** drop the
   `EBLOCKER_RPI_ROOT_PASSWORD` Root-SSH build mode for verified Pi images
   (default no SSH/root locked, Developer Mode activation only) and confirm
   that existing 4.6.8 Pi installations are not migrated in place?
6. **Scope and staging approval:** is Stage 0 (OS-level developer gate +
   default hardening) approved independently of image work, and when may Pi
   hardware access be scheduled for Stage 2? No new images should be built
   before these decisions.
