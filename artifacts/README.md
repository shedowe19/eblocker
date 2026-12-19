# VM image artifacts

The final distributable VM image `4.1.2.20261219154847` is **not committed
to git** (1.3–3.2 GiB binaries). It lives in:

* `/var/lib/eblocker-vm/images/` (qcow2, VDI, VMDK and `SHA256SUMS`), and
* the chat context folder (qcow2 + `SHA256SUMS`).

Checksums (`SHA256SUMS`):

| File | Size | SHA-256 |
| --- | --- | --- |
| `eblocker-vm-4.1.2.20261219154847-amd64.qcow2` | 1,413,742,592 B (1.32 GiB) | `43ecee67e448f6274b7c5b17dcab7a963ad1960890bf31311e966b1ec8686920` |
| `eblocker-vm-4.1.2.20261219154847-amd64.vdi` | 3,353,383,424 B (3.12 GiB) | `96451470814572922223be04f085fefe3d3c7f1ade7c7c9187197df3caf31058` |
| `eblocker-vm-4.1.2.20261219154847-amd64.vmdk` | 1,382,056,448 B (1.29 GiB) | `1466d45ea62428f7a3ea7a53d7dc76f489da5c813c08d08c338f2dda6559ec57` |

Rebuild with `tools/vm/build-vm-image.sh` (see `docs/VM_IMAGE.md`).
Virtual disk size is 9 GiB; all formats pass `qemu-img check` and
`sha256sum -c SHA256SUMS`.
