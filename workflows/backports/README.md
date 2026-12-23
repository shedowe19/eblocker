# Debian Bookworm security backports (Unbound, Tor, OpenSSH)

This workflow rebuilds selected Debian security updates that are available for
Trixie/Sid but not (or not completely) for Bookworm, for **Debian 12 (bookworm)
amd64 and arm64**:

| Package | Debian source | Backport version | Bookworm packaging adjustments |
| --- | --- | --- | --- |
| `unbound` (plus `unbound-anchor`, `libunbound8`, ...) | `1.26.3-0+deb13u1` (trixie-security) | `1.26.3-0+deb12u0.eblocker1` | Changelog entry only; Build-Depends and `unbound-checkconf` configuration are compatible with Bookworm. |
| `tor` (plus `tor-geoipdb`) | `0.4.9.18-1` (sid; newest stable, newer than 0.4.9.15) | `0.4.9.18-1+deb12u0.eblocker1` | Changelog entry only; Bookworm Build-Depends are sufficient. |
| `openssh` (`openssh-client`, `openssh-server`, `openssh-common`, `openssh-sftp-server`, ...) | `1:10.6p2-1` (sid) | `1:10.6p2-1+deb12u0.eblocker1` | Use Bookworm's `libselinux1-dev` instead of `libselinux-dev`; drop the unavailable `libwtmpdb-dev` and `--with-wtmpdb` (classic wtmp/utmp fallback); install server units under `lib/systemd/system` as expected by Bookworm's `dh_installsystemd` (sid's `usr/lib/systemd/system` layout is handled by newer debhelper). `dh-sequence-installsysusers` is already provided by Bookworm's debhelper 13.11.4, so sysusers/tmpfiles integration remains active. Build with the `noudeb` profile. |

The upstream source packages are fetched from `deb.debian.org` with pinned
SHA-256 checksums by `build-bookworm-backports.sh`; the packaging deltas are
kept as reviewable patches in `patches/`.

## Build

Requirements on the host: `docker` (with `binfmt_misc`/qemu-user for arm64),
`curl`, `dpkg-dev`, `dpkg-deb`, `patch` and `sha256sum`. Builds run in
disposable `debian:bookworm` containers (set `EBLOCKER_BACKPORTS_IMAGE` to
override the image); no host packages are installed.

```bash
# all three packages for amd64 and arm64 (arm64 runs under Docker/qemu-user)
workflows/backports/build-bookworm-backports.sh \
  --arch all --package all \
  --output-dir /tmp/eblocker-backports/packages \
  --work-dir /tmp/eblocker-backports/work

# just download/extract sources and apply the Bookworm patches
workflows/backports/build-bookworm-backports.sh --prepare-only \
  --work-dir /tmp/eblocker-backports/work
```

The script writes the regular binary `.deb` packages (debug-symbol packages are
skipped), `SHA256SUMS` and `backports-manifest.tsv` into the output directory;
build logs stay under `<work-dir>/logs/`. It never pushes, tags, creates a
release or publishes to the APT repository. Arm64 builds use `nocheck` to keep
the qemu-user build time reasonable; amd64 builds run the package test suites
where the Debian packaging invokes them (for example Unbound's test suite).

## Disposable installation and configuration test

`verify-bookworm-backports.sh` starts a fresh Bookworm container per
architecture, installs the local packages with `apt-get`, suppresses service
startup via `policy-rc.d`, and checks the eBlocker configuration files without
modifying the host, Pi or VM:

```bash
workflows/backports/verify-bookworm-backports.sh \
  --arch all \
  --deb-dir /tmp/eblocker-backports/packages \
  --log-dir /tmp/eblocker-backports/verify-logs
```

Checks performed when the packages are present:

- **Unbound:** package versions, `unbound-checkconf` on
  `subprojects/eblocker-coredns/debian/eblocker-dnssec.conf`, and a start test
  of `unbound -d` with that loopback-only DNSSEC configuration.
- **Tor:** `tor --version` is `0.4.9.18` and `tor --verify-config` accepts
  `eblocker-baseconfig/src/main/setup/etc/tor/torrc` (ControlPort 9051,
  cookie authentication, SocksPort 9050).
- **OpenSSH:** `ssh -V` is `OpenSSH_10.6p2`, `_ssh` group and `sshd` user exist,
  `sshd -t`/`sshd -T` accept both the packaged default and the
  eBlocker-Raspberry-Pi root-SSH directives (`PermitRootLogin yes`,
  `PasswordAuthentication yes`, `UsePAM yes`,
  `KbdInteractiveAuthentication no`, `Include`, `Subsystem sftp`), plus a local
  public-key login test against a temporary `sshd` listener. On arm64 the login
  test runs under qemu-user, which cannot apply OpenSSH's preauth seccomp filter
  (`PR_SET_SECCOMP: Invalid argument`); that environment limitation is reported
  in the log and the login path must be checked on real arm64 hardware.

## Rollout to the APT repository (manual, not part of this workflow)

The workflow intentionally does not publish anything. To roll out later:

1. Review `backports-manifest.tsv` / `SHA256SUMS` and the verification logs.
2. Stage the `.deb` files together with all other packages intended for the
   repository snapshot in the local APT source directory (for example
   `/var/lib/eblocker-vm/debs`), update its `SHA256SUMS`, and republish with
   `tools/apt-server/publish.sh <source-dir>`. Because `publish.sh` replaces the
   repository snapshot by default, never pass only the backport directory unless
   the existing packages are intentionally retained with
   `EBLOCKER_APT_KEEP_OLD=1`.
3. Verify on a disposable client (`apt-get update`, `apt-cache policy`) before
   installing/upgrading on VM106 or the Raspberry Pi. The backport versions sort
   above the Bookworm packages, so APT selects them once the repository contains
   them; use holds or staging on images for a controlled rollout. New OpenSSH
   packages require rechecking host keys and the actual SSH login path (the RPi
   root-SSH mode is security-sensitive; key-only login is preferable).
