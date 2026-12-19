# VM image artifacts

The final distributable VM image `4.1.2.20261219185039` is **not committed
to git** (1.3–3.2 GiB binaries). It lives in:

* `/var/lib/eblocker-vm/images/` (qcow2, VDI, VMDK and `SHA256SUMS`), and
* the chat context folder (qcow2 + `SHA256SUMS`).

Checksums (`SHA256SUMS`):

| File | Size | SHA-256 |
| --- | --- | --- |
| `eblocker-vm-4.1.2.20261219185039-amd64.qcow2` | 1,347,682,304 B (1.26 GiB) | `ac523db35aa1a2086d6c9dee7516ea1b00ff311cd515aaeb9aea5058d9458d72` |
| `eblocker-vm-4.1.2.20261219185039-amd64.vdi` | 3,024,130,560 B (2.82 GiB) | `5bfe815083498bfeb19ee60d8797505c4a8ea1ec793ac992eb4febf8caf432fc` |
| `eblocker-vm-4.1.2.20261219185039-amd64.vmdk` | 1,316,190,720 B (1.23 GiB) | `605137f95e21b24fa730285ad2807913f7c27240ff38391df4de680c82efcb97` |

Rebuild with `tools/vm/build-vm-image.sh` (see `docs/VM_IMAGE.md`).
Virtual disk size is 9 GiB; all formats pass `qemu-img check` and
`sha256sum -c SHA256SUMS`.
