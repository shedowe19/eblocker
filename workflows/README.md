# Workflows

Operational workflows and automation for the eBlocker project live directly
inside this monorepo:

| Path | Workflow |
| --- | --- |
| `workflows/proxmox/` | Proxmox VM deployment: `provision-vm.sh`, `configure-static-network.py`, `configure-guest-apt-lan.sh`, `configure-shieldpm-apt-lan.sh`, `qga-exec.py`, README |
| `tools/vm/` | Distributable VM image builder (`build-vm-image.sh`, `eblocker-apt-lan-ca.crt`), verification VM helper `eblocker-vm.sh`, `upnp-lab.sh`, `visual-check.mjs` |
| `tools/apt-server/` | Local signed APT server (`setup-server.sh`, `publish.sh`, `configure-client.sh`, `nginx.conf`), `refresh-eblocker-lists.sh` (daily list refresh/rebuild), `install-lists-cron.sh` |
| `workflows/eblocker/` | `build-eblocker-packages.sh` (crypto 2.9.8 + 4 app packages + publish) |
| `workflows/lists/` | eblocker-lists build/list notes (`subprojects/eblocker-lists` is the source) |
| `workflows/vm-image/` | VM image workflow notes; scripts are in `tools/vm/` |
| `.github/workflows/` | GitHub Actions workflows from the main project (`verify.yml`, `deployPackage.yml`, `codeql.yml`, `dependency-review.yml`, `osv-scanner.yml`); subproject workflows remain in `subprojects/*/.github/workflows/` |
| `tests/proxmox-vm-106/` | Playwright/API verification scripts for the Proxmox VM and image |
| `evidence/` | Verification evidence and reports from all workflows (logs, JSON, screenshots, build serial logs) |
| `patches/` | Local git patches for the imported subproject changes (`eblocker` `f23b5d36`, `eblocker-crypto` `fe4bb98`) |
| `artifacts/` | `SHA256SUMS` and notes for the VM image binaries (kept outside git) |
| `subprojects/` | All former sibling repositories (`eblocker-lists`, `eblocker-crypto`, `eblocker-top`, ...; see `subprojects/README.md`) |

Quick reference:

```sh
# list package refresh + daily cron
tools/apt-server/refresh-eblocker-lists.sh
tools/apt-server/install-lists-cron.sh

# app packages incl. eblocker-crypto 2.9.8
workflows/eblocker/build-eblocker-packages.sh

# distributable VM image
tools/vm/build-vm-image.sh

# Proxmox deployment
export PROXMOX_HOST=10.0.17.253 PROXMOX_SSH_PORT=25528
export IMAGE=/var/lib/eblocker-vm/images/eblocker-vm-4.1.2.20261219154847-amd64.qcow2
# export SSHPASS=... or use an SSH key
workflows/proxmox/provision-vm.sh
```

See also [../docs/MONOREPO.md](../docs/MONOREPO.md).
