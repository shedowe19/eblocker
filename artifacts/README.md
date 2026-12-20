# VM image artifacts

The final distributable VM image `4.1.2.20261220014119` is **not committed
to git** (1.3–3.2 GiB binaries). It lives in:

* `/var/lib/eblocker-vm/images/` (qcow2, VDI, VMDK and `SHA256SUMS`), and
* the chat context folder (qcow2 + `SHA256SUMS`).

Checksums (`SHA256SUMS`):

| File | Size | SHA-256 |
| --- | --- | --- |
| `eblocker-vm-4.1.2.20261220014119-amd64.qcow2` | 1,538,967,552 B (1.43 GiB) | `47d5c95a0c018a53a8a74906ff893a8c86d6b01c6bd7c0867484d7bc44470638` |
| `eblocker-vm-4.1.2.20261220014119-amd64.vdi` | 3,419,443,712 B (3.18 GiB) | `aac080ec24bea222d9c61eb671c22520043b5c56e8f8905cdb9d86da577a823a` |
| `eblocker-vm-4.1.2.20261220014119-amd64.vmdk` | 1,507,139,584 B (1.40 GiB) | `744176632e095352d92e0b10dd645395bdbfbe73c83b45bec669939c83070b79` |

Rebuild with `tools/vm/build-vm-image.sh` (see `docs/VM_IMAGE.md`).
Virtual disk size is 9 GiB; all formats pass `qemu-img check` and
`sha256sum -c SHA256SUMS`.
