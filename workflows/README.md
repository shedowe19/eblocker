# Workflows

Operational workflows and automation for the eBlocker project live directly
inside this monorepo:

| Path | Workflow |
| --- | --- |
| `workflows/proxmox/` | Proxmox VM deployment: `provision-vm.sh`, `configure-static-network.py`, `configure-guest-apt-lan.sh`, `configure-shieldpm-apt-lan.sh`, `qga-exec.py`, README |
| `tools/vm/` | Distributable VM image builder (`build-vm-image.sh`, `eblocker-apt-lan-ca.crt`), verification VM helper `eblocker-vm.sh`, `upnp-lab.sh`, `visual-check.mjs` |
| `tools/apt-server/` | Local signed APT server (`setup-server.sh`, `publish.sh`, `configure-client.sh`, `nginx.conf`), GitHub release sync (`sync-github-releases.sh`, `install-github-sync-cron.sh`), local list refresh (`refresh-eblocker-lists.sh`, `install-lists-cron.sh`) |
| `workflows/eblocker/` | `build-dependencies.sh` (subprojects -> local Maven repo), `build-eblocker-packages.sh` (4 app packages + local APT publish), `build-external-packages.sh` (coredns/network-tools/squid), `build-external-arm64.sh` (arm64 network-tools/squid in a Debian 12 qemu-user chroot) |
| `workflows/backports/` | `build-bookworm-backports.sh` + `verify-bookworm-backports.sh` + `patches/`: Debian Bookworm amd64/arm64 backports of Unbound 1.26.3, Tor 0.4.9.18 and OpenSSH 10.7p2 in disposable containers; integrated into the 4.7.0 release asset set (unchanged from 4.6.14/4.6.13/4.6.12/4.6.11/4.6.10; 4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4 history), APT sync and VM/RPi image package paths (no automatic deploy/publish from this workflow itself) |
| `workflows/lists/` | `build-eblocker-lists-deb.sh` (fresh eblocker-lists package for CI/release) + notes |
| `workflows/ci/` | CI helpers: `summarize-test-reports.py` (Surefire/Failsafe XML -> job summary/local report copy) and `verify-release-assets.sh` (strict `.deb` release asset validation and `SHA256SUMS`); tests under `tests/ci/` |
| `workflows/vm-image/` | VM image workflow notes; scripts are in `tools/vm/` |
| `.github/workflows/` | GitHub Actions: `verify.yml`, `release.yml`, `lists-release.yml`, `codeql.yml`, `dependency-review.yml`, `osv-scanner.yml`; see `docs/GITHUB_ACTIONS.md` |
| `tests/proxmox-vm-106/` | Playwright/API verification scripts for the Proxmox VM and image |
| `evidence/` | Verification evidence and reports from all workflows (logs, JSON, screenshots, build serial logs) |
| `patches/` | Local git patches for the imported subproject changes (`eblocker` `f23b5d36`, `eblocker-crypto` `fe4bb98`) |
| `artifacts/` | `SHA256SUMS` and notes for the VM image binaries (kept outside git) |
| `subprojects/` | All former sibling repositories (`eblocker-lists`, `eblocker-crypto`, `eblocker-top`, ...; see `subprojects/README.md`) |

Quick reference:

```sh
# self-contained dependency + app package build (local APT publish by default)
workflows/eblocker/build-eblocker-packages.sh

# lists package for CI/release (fresh upstream lists)
workflows/lists/build-eblocker-lists-deb.sh /tmp/eblocker-release-assets

# native external packages (Debian 12 for network-tools/squid)
EBLOCKER_EXTERNAL_PACKAGES="coredns network-tools squid" \
  EBLOCKER_DEB_OUTPUT_DIR=/tmp/eblocker-release-assets \
  workflows/eblocker/build-external-packages.sh

# arm64 network-tools/squid (Debian 12 qemu-user chroot; requires root)
sudo env EBLOCKER_DEB_OUTPUT_DIR=/tmp/eblocker-release-arm64 \
  workflows/eblocker/build-external-arm64.sh

# Debian 12 (bookworm) security backports for Unbound, Tor and OpenSSH
# (builds local .deb files + SHA256SUMS; verify in disposable containers)
workflows/backports/build-bookworm-backports.sh --arch all --package all
workflows/backports/verify-bookworm-backports.sh --arch all --deb-dir backports-output

# GitHub release sync -> signed local APT repository (every 15 minutes)
sudo EBLOCKER_GITHUB_REPO=shedowe19/eblocker \
  tools/apt-server/install-github-sync-cron.sh

# distributable VM image (local KVM host)
tools/vm/build-vm-image.sh

# Proxmox deployment
export PROXMOX_HOST=10.0.17.253 PROXMOX_SSH_PORT=25528
export IMAGE=/var/lib/eblocker-vm/images/eblocker-vm-4.1.2.20261219154847-amd64.qcow2
# export SSHPASS=... or use an SSH key
workflows/proxmox/provision-vm.sh
```

See also [../docs/MONOREPO.md](../docs/MONOREPO.md) and
[../docs/GITHUB_ACTIONS.md](../docs/GITHUB_ACTIONS.md).
