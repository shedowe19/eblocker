# Patches

These local patches are applied on top of the local checkouts:

* `eblocker-f23b5d36.patch` — `eblocker` `modernization/phase-1`
  (base `e904db77` → `f23b5d36`): integrates `eblocker-lists` into
  `tools/vm/build-vm-image.sh` (9 packages incl. lists, local APT LAN CA,
  `https://10.0.17.138/eblocker`, `lists-version` boot sync service, list
  checks), adds `tools/apt-server/refresh-eblocker-lists.sh`, public CA
  `tools/vm/eblocker-apt-lan-ca.crt`, bumps `eblocker-crypto` to 2.9.8,
  updates `docs/VM_IMAGE.md`, `docs/APT_SERVER.md`, `CHANGELOG.md`.
* `eblocker-crypto-fe4bb98.patch` — `eblocker-crypto` `develop`
  (base `3b09dfa` → `fe4bb98`, version 2.9.8): raises Jackson
  `StreamReadConstraints.maxStringLength` in `JSONCryptoHandler` for encrypted
  filter caches >20 MB and adds a >20 MB regression test.

The monorepo import already contains both changes (main project at the root,
crypto under `subprojects/eblocker-crypto`); the patches document the exact
deltas relative to `eblocker` `e904db77` and `eblocker-crypto` `3b09dfa`.
Neither patch was pushed. The local eblocker-crypto artifact 2.9.8 is
installed into `~/.m2` by `workflows/eblocker/build-eblocker-packages.sh`.
Upstream eBlocker base commits: `eblocker` release/4.1 baseline with
modernization commits up to `e904db77`; eblocker-crypto 2.9.7 release commit
`3b09dfa`.
