# Debian Bookworm security backports (Unbound, Tor, OpenSSH)

This workflow rebuilds selected Debian security updates that are available for
Trixie/Sid but not (or not completely) for Bookworm, for **Debian 12 (bookworm)
amd64 and arm64**:

| Package | Debian source | Backport version | Bookworm packaging adjustments |
| --- | --- | --- | --- |
| `unbound` (plus `unbound-anchor`, `libunbound8`, ...) | `1.26.3-0+deb13u1` (trixie-security) | `1.26.3-0+deb12u0.eblocker1` | Changelog entry only; Build-Depends and `unbound-checkconf` configuration are compatible with Bookworm. |
| `tor` (plus `tor-geoipdb`) | `0.4.9.18-1` (sid; newest stable, newer than 0.4.9.15) | `0.4.9.18-1+deb12u0.eblocker1` | Changelog entry only; Bookworm Build-Depends are sufficient. |
| `openssh` (`openssh-client`, `openssh-server`, `openssh-common`, `openssh-sftp-server`, ...) | `1:10.7p2-1` (sid) | `1:10.7p2-1+deb12u0.eblocker1` | Use Bookworm's `libselinux1-dev` instead of `libselinux-dev`; drop the unavailable `libwtmpdb-dev` and `--with-wtmpdb` (classic wtmp/utmp fallback); install server units under `lib/systemd/system` as expected by Bookworm's `dh_installsystemd` (sid's `usr/lib/systemd/system` layout is handled by newer debhelper). `dh-sequence-installsysusers` is already provided by Bookworm's debhelper 13.11.4, so sysusers/tmpfiles integration remains active. Build with the `noudeb` profile. |

The upstream source packages are fetched from `deb.debian.org` with pinned
SHA-256 checksums by `build-bookworm-backports.sh`; the packaging deltas are
kept as reviewable patches in `patches/`.

**Current 4.7.0 backport set:** OpenSSH is updated to Debian-sid
`openssh_10.7p2-1` (pinned `openssh_10.7p2-1.dsc`, `openssh_10.7p2.orig.tar.xz`,
`openssh_10.7p2-1.debian.tar.xz`; Bookworm patch updated; verification
expects `OpenSSH_10.7p2`), producing 14 `.deb` packages (7 amd64 + 7 arm64)
at version `1:10.7p2-1+deb12u0.eblocker1`. Unbound stays
`1.26.3-0+deb12u0.eblocker1`, Tor `0.4.9.18-1+deb12u0.eblocker1`; the
release set remains 29 backport packages. VM106 verification passed 41/41
(only `openssh-client`/`openssh-common`, no sshd/port 22, `ssh -V`
`OpenSSH_10.7p2 Debian-1+deb12u0.eblocker1, OpenSSL 3.0.22`; rollback to
10.6p2 13/13 + final 13/13 PASS). Evidence:
`/var/lib/eblocker-vm/evidence/security-hardening-4610/REPORT-openssh107.md`
and `.../vm106-openssh107/REPORT.md`; prep report
`/var/lib/eblocker-vm/evidence/4.6.10/prep/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.6.11/prep/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.6.12/prep/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.6.13/prep/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.6.14/prep/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.7.0/prep/REPORT.md`.

## Build

Requirements on the host: `docker`, `curl`, `dpkg-dev`, `dpkg-deb`, `patch`
and `sha256sum`. Builds run in disposable `debian:bookworm` containers (set
`EBLOCKER_BACKPORTS_IMAGE` to override the image). Arm64 builds run natively on
an arm64 host (as in CI); on an amd64-only host, `binfmt_misc`/qemu-user can
be used as a local fallback.

```bash
# all three packages for amd64 and arm64 (arm64 natively on arm64; local qemu-user fallback possible)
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
the build time reasonable (especially under local qemu-user emulation); amd64
builds run the package test suites where the Debian packaging invokes them
(for example Unbound's test suite).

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
- **OpenSSH:** `ssh -V` is `OpenSSH_10.7p2`, `_ssh` group and `sshd` user exist,
  `sshd -t`/`sshd -T` accept both the packaged default and the
  eBlocker-Raspberry-Pi root-SSH directives (`PermitRootLogin yes`,
  `PasswordAuthentication yes`, `UsePAM yes`,
  `KbdInteractiveAuthentication no`, `Include`, `Subsystem sftp`), plus a local
  public-key login test against a temporary `sshd` listener. In CI this runs
  natively on both architectures. Only local arm64 qemu-user emulation cannot
  apply OpenSSH's preauth seccomp filter (`PR_SET_SECCOMP: Invalid argument`);
  that environment limitation is reported in the log and the login path must be
  checked on real arm64 hardware.

## Release, APT and image integration (prepared for 4.6.0)

The scripts above still never push, tag, create a release or publish to the APT
repository themselves. The 4.6.0 integration wires them into the release
workflow and image builds without performing a publication:

* **Release assets:** `.github/workflows/release.yml` has a `backports` matrix
  job (`fail-fast: false`): `amd64` on `ubuntu-latest` and `arm64` natively on
  `ubuntu-24.04-arm` (no QEMU). Each leg runs
  `build-bookworm-backports.sh --arch <arch> --package all` and
  `verify-bookworm-backports.sh --arch <arch>`, producing 15 `.deb` files per
  architecture (14 arch-specific plus `tor-geoipdb` as `Architecture: all`).
  The `amd64` leg uploads all 15; the `arm64` leg uploads only its 14
  arch-specific packages so the shared `tor-geoipdb` asset is not duplicated.
  Together they contribute the 29 backport `.deb` files as the GitHub Actions
  artifacts `backports-amd64` and `backports-arm64` (7-day retention). The
  `publish` job downloads all build artifacts, verifies the complete
  **41-package** asset set (12 eBlocker packages including
  `eblocker-squid 7.8-1+eblocker4` for amd64/arm64 plus the 29 backport
  packages) with `workflows/ci/verify-release-assets.sh`, creates one
  `SHA256SUMS`, and publishes/updates the target release only when a tag is
  supplied (empty `release_tag` on manual dispatch = dry run without a
  release or tag). The APT sync and release validation strip the Debian epoch from
  filenames (`openssh-*` carry `1:` in control metadata only).
* **APT repository:** `tools/apt-server/sync-github-releases.sh` downloads all
  41 `.deb` assets from the release and merges them by `(package,
  architecture)` into `/var/lib/eblocker-vm/debs`; `publish.sh` rebuilds the
  signed multiarch repository. Backport versions sort above the Bookworm
  packages, so APT selects them as candidates once the repository is synced.
  No sync/publish/deployment is performed by the current 4.6.0 integration
  branch.
* **VM image:** `tools/vm/build-vm-image.sh` installs from the signed local APT
  repository and verifies exact versions of `unbound`/`unbound-anchor`/
  `libunbound8` (`1.26.3-0+deb12u0.eblocker1`), `tor`/`tor-geoipdb`
  (`0.4.9.18-1+deb12u0.eblocker1`) and `eblocker-squid`/`-common`
  (`7.8-1+eblocker4`). OpenSSH is purged from the finalized VM image and is not
  installed there; the backport remains available in the repository for other
  clients.
* **Raspberry Pi image:** `tools/rpi/build-rpi-image.sh` searches
  `EBLOCKER_RPI_BACKPORTS_DEB_DIR` (default
  `$ARM64_DEB_DIR:$ALL_DEB_DIRS`) for the exact arm64/all backport versions,
  copies them into the temporary local build repository, installs them with
  exact version pins, and verifies them in the chroot and finalized image.
  OpenSSH backport packages are included only in root-SSH mode. Squid 7.8
  defaults are `eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker4`
  (unchanged in the 4.7.0, 4.6.14, 4.6.13, 4.6.12, 4.6.11, 4.6.10, 4.6.9, 4.6.8, 4.6.7 and 4.6.6 fix releases; 4.6.5 package bump for
  the first-boot timeout hardening; 4.6.4 used `7.8-1+eblocker3` for the
  fresh-install start guard, 4.6.1 `7.8-1+eblocker2`, the 4.6.0 verified
  build `7.8-1+eblocker1`).

### Manual rollout still possible (not executed)

1. Review `backports-manifest.tsv` / `SHA256SUMS` and the verification logs.
2. Stage the `.deb` files together with all other packages intended for the
   repository snapshot in the local APT source directory (for example
   `/var/lib/eblocker-vm/debs`), update its `SHA256SUMS`, and republish with
   `tools/apt-server/publish.sh <source-dir>`. Because `publish.sh` replaces the
   repository snapshot by default, never pass only the backport directory unless
   the existing packages are intentionally retained with
   `EBLOCKER_APT_KEEP_OLD=1`.
3. Verify on a disposable client (`apt-get update`, `apt-cache policy`) before
   installing/upgrading on VM106 or the Raspberry Pi. New OpenSSH packages
   require rechecking host keys and the actual SSH login path (the RPi
   root-SSH mode is security-sensitive; key-only login is preferable).

### Former arm64 Squid blocker resolved (4.6.0 preparation)

The former local arm64 build gap for `eblocker-squid 7.8-1+eblocker1` is
resolved: the arm64 package was built and verified (`squid -k parse` RC 0,
FTP-deny smoke 403 `ERR_ACCESS_DENIED`, Squid test suite 122/122 PASS, same as
amd64). The release workflow's `native` arm64 matrix leg (`ubuntu-24.04-arm`,
Debian 12 container) remains configured for CI builds. The project version is
4.6.0 and a canonical local 41-package pre-release set is assembled under
`/var/lib/eblocker-vm/final-release-4.6.0/` (evidence:
`/var/lib/eblocker-vm/evidence/4.6.0/final-prep/REPORT.md`); no 4.6.0
push/tag/release, APT publication or image build was performed.
