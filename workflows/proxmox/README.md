# Proxmox deployment workflow (eBlocker VM 106 / 10.0.17.90)

Verified deployment on Proxmox `node01` (`10.0.17.253`, SSH port `25528`):
VM `106` `eblocker-vm`, bridge `intern1`, MAC `BC:24:11:EB:4C:01`,
2 vCPU, 4 GiB RAM, 9 GiB disk, static `10.0.17.90/24`, gateway `10.0.17.254`.
The VM itself is the integration-tested new image (app packages
`4.1.2.20261219154847`, `eblocker-lists 3.1.0~daily+20261219152326`,
`eblocker-crypto 2.9.8`, APT `https://10.0.17.138/eblocker`, HTTPS enabled).

## Why APT uses a LAN IP

`apt-eblocker.clawsucht.eu` resolves publicly to `37.221.92.10` (plus an
internal IPv6); OPNsense does not hairpin that from the same LAN/from the VM.
The VM therefore uses `https://10.0.17.138/eblocker` directly. ShieldPM
(Proxmox LXC 104, `10.0.17.138`) serves a local-CA-signed certificate with
`SAN IP:10.0.17.138,DNS:apt-eblocker.clawsucht.eu` and proxies `/eblocker/`
to `http://10.0.17.83:18090` (the local `eblocker-apt-server` container).
The CA public cert is `tools/vm/eblocker-apt-lan-ca.crt`
(`CN=eBlocker APT LAN CA 10.0.17.138`, SHA-256
`B8:A3:8C:F1:48:7D:90:24:FC:F2:BD:74:50:99:A3:99:8B:F0:A7:B4:AA:9C:92:94:81:8B:FE:17:0A:61:E1:BC`).
The previous hostname proxy remains untouched for other clients.

## Scripts

* `provision-vm.sh` — upload `eblocker-vm-*.qcow2` to Proxmox, verify its
  SHA-256, create VMID 106, import the disk, attach `intern1`, start it.
  Credentials are read from `SSHPASS`/SSH key, never stored in the repo.
* `configure-static-network.py` — sets static IP/mask/gateway through the
  eBlocker `/api/adminconsole/network` API (the appliance writes
  `/etc/network/interfaces` and requests a reboot). For VM 106:
  `10.0.17.90/24`, `255.255.255.0`, `10.0.17.254`.
  In this deployment the device was first booted via DHCP/our isolated test
  bridge and then switched to static `10.0.17.90` (`automatic:false`,
  `dhcp:false`, `dnsServer:true`, `expertMode:false`).
* `configure-guest-apt-lan.sh` — run inside the guest: install the local CA
  (`/usr/local/share/ca-certificates/eblocker-apt-lan-ca.crt`), update
  `update-ca-certificates`, rewrite
  `/etc/apt/sources.list.d/eblocker-apt.list` to
  `https://10.0.17.138/eblocker`, run `apt-get update` and check no pending
  eBlocker updates. It keeps a backup of the old list as
  `eblocker-apt.list.before-lan-ip`.
* `configure-shieldpm-apt-lan.sh` — run on the Proxmox host: creates the
  local CA + server cert in ShieldPM LXC 104, replaces the dummy default
  cert/key (backups in `/root/shieldpm-apt-ip-backup-*`), adds the custom
  `http.conf` vhost for `10.0.17.138` and reloads nginx after `nginx -t`.
* `configure-shieldpm-license.sh` — run on the Proxmox host (`pct` required):
  makes ShieldPM (LXC 104) proxy `location /license/` to the Developer Mode
  license service on the APT host (`http://10.0.17.83:18091`, no path
  rewrite) for the TLS vhosts of `10.0.17.138` and
  `apt-eblocker.clawsucht.eu`. It backs up the affected nginx vhost configs
  under `/root/shieldpm-license-backup-*`, only edits TLS (`443`/`ssl`) server
  blocks (skips plain HTTP redirect blocks and fails if no TLS vhost exists),
  keeps an existing `location /license/` block idempotently, runs `nginx -t`
  and reloads nginx, restoring the backups if the test fails. Environment
  overrides: `SHIELDPM_CT` (`104`), `LICENSE_BACKEND`
  (`10.0.17.83:18091`), `LICENSE_LAN_IP` (`10.0.17.138`), `LICENSE_HOSTNAME`
  (`apt-eblocker.clawsucht.eu`). External access is canonical:
  `https://apt-eblocker.clawsucht.eu/license/` redirects to
  `https://apt-eblocker.clawsucht.eu/license/admin` and
  `https://apt-eblocker.clawsucht.eu/license/healthz` returns
  `{"status":"ok"}`. The LAN-IP URLs (`https://10.0.17.138/license/...`) are
  internal test/diagnostic fallbacks only; where OPNsense does not resolve
  or hairpin the domain internally, tests temporarily add
  `10.0.17.138 apt-eblocker.clawsucht.eu` to `/etc/hosts` and restore it
  afterwards. See [`docs/DEVELOPER_MODE.md`](../../docs/DEVELOPER_MODE.md)
  and [`docs/APT_SERVER.md`](../../docs/APT_SERVER.md).
* `qga-exec.py` — run guest commands through the QEMU guest-agent Unix
  socket (works with the local QEMU image verification as well as QGA on
  Proxmox when using `qm guest exec`).

## Typical commands used during deployment

On Proxmox host (`ssh -p 25528 root@10.0.17.253`):

```sh
# import image and create VM 106 (the image was first run through the test bridge,
# then attached to intern1 and configured with static 10.0.17.90 via the API)
qm set 106 --net0 virtio=BC:24:11:EB:4C:01,bridge=intern1
qm config 106 | grep -E '^(name|net0|scsi0|memory|cores|onboot):'

# guest operations without SSH (guest agent)
qm guest exec 106 --timeout 30 -- /bin/sh -c 'systemctl is-system-running; systemctl --failed --no-legend'
qm guest exec 106 --timeout 30 -- /bin/sh -c 'dpkg-query -W -f="${Package} ${Version}\n" eblocker-icapserver eblocker-lists'
```

Firmware/console: SeaBIOS/i440fx, `virtio-scsi-single` disk, `virtio` NIC,
`serial0 socket`, `vga std`, `agent 1`, `onboot 0`.

## Reboot/update checks

* `qm reboot 106` → observed HTTPS UI downtime ~19–22 s, boot ID changes,
  static IP/SSL/lists/APT/keystore hashes persist.
* eBlocker automatic updates default window `02:30–04:30`; tested with a
  temporary window: `eblocker-updater` installed `eblocker-lists` from
  `https://10.0.17.138/eblocker`, no reboot needed, errors log 0 bytes.
* Snapshot `pre-test-clean` on VM 106 holds the state before the first full
  test pass (old packages); it is not the current release.

## Test evidence

See `evidence/proxmox-vm-106/REPORT.md` (full report + addendum for lists),
`evidence/proxmox-vm-106/scripts/` (Playwright/API scripts),
`evidence/proxmox-vm-106/guest/` (QGA logs) and `tests/proxmox-vm-106/`.
