# VM image build workflow

The image build scripts live in `tools/vm/`:

* `tools/vm/build-vm-image.sh` — reproducible Debian 12 `genericcloud`
  appliance image build (KVM lab with temporary cloud-init seed, 9 packages
  incl. `eblocker-lists`, local APT LAN CA + `https://10.0.17.138/eblocker`,
  first-boot keystore/list-version units, factory reset, offline cleanup,
  qcow2/VDI/VMDK + `SHA256SUMS`). Requires root/KVM and a running
  `eblocker-apt-server` with the 9 packages. See `docs/VM_IMAGE.md`.
* `tools/vm/eblocker-vm.sh` — persistent KVM verification VM helper (legacy
  test environment; separate from the distributable image).
* `tools/vm/upnp-lab.sh` — bridge/TAP UPnP/router lab.
* `tools/vm/visual-check.mjs` — read-only Playwright visual matrix for the
  five SPAs and admin pages (HTTP/HTTPS desktop/mobile).
* `tools/vm/eblocker-apt-lan-ca.crt` — public CA certificate for the LAN-IP
  APT reverse proxy (`CN=eBlocker APT LAN CA 10.0.17.138`).
