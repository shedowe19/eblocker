# VM image artifacts

The final distributable VM image `4.1.2.20261220045224` is **not committed
to git** (1.1–2.8 GiB binaries). It lives in:

* `/var/lib/eblocker-vm/images/` (qcow2, VDI, VMDK and `SHA256SUMS`), and
* the chat context folder (qcow2 + `SHA256SUMS`).

Checksums (`SHA256SUMS`):

| File | Size | SHA-256 |
| --- | --- | --- |
| `eblocker-vm-4.1.2.20261220045224-amd64.qcow2` | 1,253,441,536 B (1.17 GiB) | `4a4b91a36da58f61ec69d8b4065c7c15d5b2618bd9379c6a50be9a54db9f9f6e` |
| `eblocker-vm-4.1.2.20261220045224-amd64.vdi` | 2,938,147,328 B (2.74 GiB) | `619f126018c37555927028b3f8377b2932fe1145ae6cbce1ebbaf812470aaafa` |
| `eblocker-vm-4.1.2.20261220045224-amd64.vmdk` | 1,221,143,552 B (1.14 GiB) | `95d5d2101673958ceb575fb4e7145290dd3239b6b3b5a8d774a6857bb5781500` |

Rebuild with `tools/vm/build-vm-image.sh` (see `docs/VM_IMAGE.md`); use
`TMPDIR=/var/lib/eblocker-vm/tmp` if `/tmp` is a small tmpfs.
Virtual disk size is 9 GiB; all formats pass `qemu-img check` and
`sha256sum -c SHA256SUMS`. Packages: `4.1.2.20261220045224`, lists
`3.1.0~daily+20261220045319`.
