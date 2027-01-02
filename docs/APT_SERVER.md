# Local Signed APT Server for eBlocker Packages

## Purpose

This document describes the local, signed APT repository used to make the eBlocker
`.deb` packages built in this workspace available to the Debian verification VM and
to eBlocker's `apt-get`-based update tooling without touching public repositories.

The repository is hosted on the QEMU host and served read-only by the dedicated
container `eblocker-apt-server`. The main VM (`eblocker-vm`) is configured as an APT
client via the QEMU user-network host alias `10.0.2.2`.

The setup is intended for local development and integration testing. Do not expose
it to untrusted networks; see [Security and operations](#security-and-operations).

## Architecture

```
/var/lib/eblocker-vm/debs/*.deb
        |
        | tools/apt-server/publish.sh (dpkg-scanpackages, apt-ftparchive, gpg, gpgv)
        v
/var/lib/eblocker-apt/repo/          (bind-mounted read-only into the container)
        |
        | docker container "eblocker-apt-server" (nginx:alpine)
        | 0.0.0.0:18090 -> container:80, restart policy: unless-stopped
        v
http://127.0.0.1:18090/eblocker/     (host)
http://10.0.17.83:18090/eblocker/    (LAN / reverse-proxy backend)
https://apt-eblocker.clawsucht.eu/   (reverse proxy -> 10.0.17.83:18090)
http://10.0.2.2:18090/eblocker/      (QEMU guest via slirp host alias)
        ^
        | /etc/apt/sources.list.d/eblocker-apt.list
        | signed-by=/etc/apt/keyrings/eblocker-apt.gpg
        |
eblocker-vm (Debian 12 apt client)
```

- **Repository directory:** `/var/lib/eblocker-apt/repo`
- **Signing key directory:** `/var/lib/eblocker-apt/keys` (mode `0700`)
- **Default `.deb` source:** `/var/lib/eblocker-vm/debs`
- **Host port:** TCP `18090`; current deployment binds `0.0.0.0` (the script
  default remains `127.0.0.1` for local-only setups; use
  `EBLOCKER_APT_BIND=0.0.0.0 EBLOCKER_APT_PORT=18090` for LAN/VM/reverse-proxy
  access and restrict access by firewall/reverse proxy)
- **Port choice:** Port `18080` is intentionally left free because
  `DefaultHttpUrlConnectionBuilderTest` in `eblocker-certificate-validator` binds
  `127.0.0.1:18080`. `publish.sh` does not listen on a port; `setup-server.sh` and
  `configure-client.sh` default to `18090`.
- **Container:** `eblocker-apt-server`, image `nginx:alpine`
- **Container mounts (both read-only):**
  - `/var/lib/eblocker-apt/repo` -> `/usr/share/nginx/html/eblocker`
  - `tools/apt-server/nginx.conf` -> `/etc/nginx/conf.d/default.conf`
- **Restart policy:** `unless-stopped`
- **Health check:** `wget` request for `/eblocker/dists/stable/InRelease` inside the container
- **Directory browsing:** `http://<host>:18090/` redirects (`302`) to `/eblocker/`
  and shows an HTML index of the signed repository (`dists/`, `pool/`,
  `eblocker-apt.asc`, `eblocker-apt.gpg`); `/eblocker` redirects (`301`) to
  `/eblocker/`. There is no nginx welcome page and nothing outside the mounted
  repository is served.

Binding to `127.0.0.1` works for the QEMU guest: `10.0.2.2` in user-mode networking is
translated to the host loopback interface. For access from the LAN, the reverse proxy
(`https://apt-eblocker.clawsucht.eu/` -> `10.0.17.138` -> `10.0.17.83:18090`) and
non-loopback host address, bind to all interfaces explicitly and restrict access by
firewall:

```bash
sudo EBLOCKER_APT_BIND=0.0.0.0 EBLOCKER_APT_PORT=18090 tools/apt-server/setup-server.sh
```

## Repository Layout and Signing Key

Published layout:

```
/var/lib/eblocker-apt/repo/
├── eblocker-apt.gpg                 # binary public keyring (for APT clients)
├── eblocker-apt.asc                 # ASCII-armored public key
├── pool/main/*.deb                  # original package files, bytes unchanged
└── dists/stable/
    ├── InRelease                    # clearsigned Release (APT's primary file)
    ├── Release.gpg                  # armored detached signature of Release
    ├── Release                      # checksums for Packages and Packages.gz
    ├── main/binary-amd64/
    │   ├── Packages
    │   └── Packages.gz
    └── main/binary-arm64/
        ├── Packages
        └── Packages.gz
```

By default `publish.sh` generates metadata for `amd64` and `arm64`
(`EBLOCKER_APT_ARCH="amd64 arm64"`). For every configured architecture
`main/binary-<arch>/Packages` is generated with `dpkg-scanpackages --arch <arch>`,
which includes both architecture-specific packages and `Architecture: all`
packages. The pool contains every `.deb` exactly once, and `Release` lists
`Architectures: amd64 arm64` (or the configured subset). Setting
`EBLOCKER_APT_ARCH=amd64` (or `arm64`) keeps the previous single-architecture
behavior; whitespace- and comma-separated lists are accepted.

### Signing key

The dedicated repository signing key is kept outside the document root:

| Item | Path | Mode |
| --- | --- | --- |
| Key directory | `/var/lib/eblocker-apt/keys` | `0700` |
| Private key (ASCII-armored secret key) | `/var/lib/eblocker-apt/keys/eblocker-apt-private.asc` | `0600` |
| Public key (ASCII-armored) | `/var/lib/eblocker-apt/keys/eblocker-apt-public.asc` | `0644` |
| Public keyring (binary, used by APT and `gpgv`) | `/var/lib/eblocker-apt/keys/eblocker-apt.gpg` | `0644` |
| Fingerprint | `/var/lib/eblocker-apt/keys/fingerprint` | `0644` |
| Public key served by the repository | `/var/lib/eblocker-apt/repo/eblocker-apt.gpg` | `0644` |

Current public key details:

- **Fingerprint:** `28196AD226A85F18512B06D26C9CD2931A932182`
- **User ID:** `eBlocker Local APT Repository Signing Key <apt-server@eblocker.local>`
- **Public key URL:** `http://10.0.2.2:18090/eblocker/eblocker-apt.gpg`
- **Public keyring SHA-256:** `69eb9810f994928662f01e0742385b40b53228c102f59c93ed4e585749d1fcaa`

The key is passphrase-less so `publish.sh` can sign non-interactively; it is
protected by filesystem permissions (`0700` directory, `0600` private key). Only the
public keyring and armored public key are copied into the repository. The private
key must never be placed in the repository, documentation, logs, or chat output.

### Package set and APT version metadata

**Current published snapshot:** release **`v4.6.14`** (hotfix; state
`tag=v4.6.14`, `requested_release=v4.6.14`, 42 assets, 41 packages, 24
stanzas per architecture, 7 `all` + 17 arch-specific) with **41 packages**:
12 eBlocker packages (app/UI/baseconfig/certificate-validator
`4.6.14.20261231111111`, lists `3.1.0~daily+20261231111233`, CoreDNS
`0.9-13` amd64/arm64 with `cachestats` unchanged from 4.6.13, network-tools
`2.4.5` amd64/arm64, Squid/-common `7.8-1+eblocker4` amd64/arm64/all) plus
29 Debian Bookworm security backports (Unbound `1.26.3-0+deb12u0.eblocker1`,
Tor `0.4.9.18-1+deb12u0.eblocker1`, OpenSSH
`1:10.7p2-1+deb12u0.eblocker1`, 14 amd64/arm64 packages). Release ID
`505269868`, tag object `55d1fb47…` → merge `f033ec54`, workflow
`52953828081` success Attempt 1, 12m06s, 42 assets, 249,449,142 B,
`SHA256SUMS` 4,690 B SHA-256
`cd181d67f5f989b866dc7905da4c41c133e52e544f8b2d5d4f7a76214199ea1b`,
41/41 OK; APT sync `v4.6.14` 505 checks OK, attempt 1 in 19 s; VM106 live
**65/65 PASS, 0 FAIL** (DEFECT-1 fixed live). The source directory
`/var/lib/eblocker-vm/debs` and pool match
`/var/lib/eblocker-vm/final-release-4.6.14/SHA256SUMS` (41/41 OK). Complete
per-package sizes/hashes are in
`/var/lib/eblocker-vm/evidence/4.6.14/release-apt/package-table.md`; the 12
eBlocker packages in the current index are:

| Package | APT version | Architecture | Size (bytes) | SHA-256 (matches `SHA256SUMS`) |
| --- | --- | --- | ---: | --- |
| `eblocker-baseconfig` | `4.6.14.20261231111111` | `all` | 12,814 | `5742c07f368221c600ba789982535d788b29f61fad66c616c98e4a7e9e0d4ac8` |
| `eblocker-certificate-validator` | `4.6.14.20261231111111` | `all` | 37,594,708 | `f168a3c82a5769f319474fc0a86a38f02275d243c0985f65e3e531da678c0dfd` |
| `eblocker-coredns` | `0.9-13` | `amd64` | 7,133,568 | `9150a936ac328df48dea5e4fb270afda4a5a4e41e5810b5adaba5b33fb58b52f` |
| `eblocker-coredns` | `0.9-13` | `arm64` | 6,259,526 | `188afb904c40caa66a9bbd877a3bc6603517b95976fc14aa857f7be6ee8d5b1d` |
| `eblocker-icapserver` | `4.6.14.20261231111111` | `all` | 86,258,402 | `9e46587a342ef3456d3a8914a9f639cc2c574285bc4bc9d82bb4ca8549ddb8c0` |
| `eblocker-lists` | `3.1.0~daily+20261231111233` | `all` | 83,829,504 | `3f9153de7e5249e2cd9b9a396f6bf06a0de3b6e4561109e3be33275ff82aa038` |
| `eblocker-network-tools` | `2.4.5` | `amd64` | 17,088 | `2b8dec14404f7c13ce681c6e21664d2949a381d5bcce01783636742d3fad475e` |
| `eblocker-network-tools` | `2.4.5` | `arm64` | 16,428 | `73eeb2a3211cfd27b983469c9e6dd70b027302c34249249876b3c1c0d846c0dd` |
| `eblocker-squid-common` | `7.8-1+eblocker4` | `all` | 330,000 | `c8613df2d0cd08e5d89f339693d62e462497dd66f5e825c04384ce1089694084` |
| `eblocker-squid` | `7.8-1+eblocker4` | `amd64` | 2,979,680 | `9ba6254a4969aafd17dd9f3063602896ba817fc89a5d9a3524308d43aad80faa` |
| `eblocker-squid` | `7.8-1+eblocker4` | `arm64` | 2,664,896 | `322d15f38bbd88c2490afd38fcfa19533ed819f46051008c1a8c6b7bf186657c` |
| `eblocker-ui` | `4.6.14.20261231111111` | `all` | 3,134,690 | `d137f7dc2b4efe61d9bd358db9ac9601e3dae35b3afa247372258cab08220106` |

The 29 backport packages keep their count (14 OpenSSH packages
`1:10.7p2-1+deb12u0.eblocker1`; Unbound `1.26.3-0+deb12u0.eblocker1`, Tor
`0.4.9.18-1+deb12u0.eblocker1`; all 29 backports versions-equal to 4.6.13;
0 old `10.6p2` packages). CoreDNS `0.9-13` (CoreDNS 1.15.0 / Go 1.27.5 /
go-redis 9.6.3; `localzones` and the new `cachestats` plugin; `configupdater`
writes `cachestats` before `cache`) is unchanged from 4.6.13; Squid
`7.8-1+eblocker4` and network-tools `2.4.5` are byte-identical to 4.6.13.
The 4.6.14 hotfix replaces the four app packages and `eblocker-lists` (5
files); `eblocker-lists` is a fresh mirror build (104 files, HaGeZi
5,613,722 / 2,808,399 B). **Historical snapshot `v4.6.13`** (released
2026-12-31, superseded by 4.6.14; state `tag=v4.6.13`/
`requested_release=v4.6.13`, 42 assets, 41 packages; Release ID `505189937`,
tag object `d7849c74…` → merge `1b4644b5`, workflow `52942846949` success
12m15s, 42 assets, 249,468,388 B, `SHA256SUMS`
`52c01c57aa3313967bfe80699a290d0879e580deb55d9415a6915578727e5678`, APT
sync 505 checks OK attempt 1 in 20 s, VM106 live 61/65 PASS with 4 FAIL =
DEFECT-1 device export fixed in 4.6.14): app/UI/baseconfig/
certificate-validator `4.6.13.20261231095159`, lists
`3.1.0~daily+20261231095310`, **CoreDNS `0.9-13`** (bumped from `0.9-12` by
PR #76 `ad4d12b4`/merge `1b4644b5` with the new `cachestats` plugin),
network-tools `2.4.5`, Squid/-common `7.8-1+eblocker4`, 29 backports.
**Historical snapshot `v4.6.12`** (released 2026-12-31; state `tag=v4.6.12`,
42 assets, 41 packages; Release ID `505019748`, `SHA256SUMS` `6a646b54…835c`;
APT sync 505 checks OK attempt 1 in 19 s, VM106 63/63 PASS): app/UI/
baseconfig/certificate-validator `4.6.12.20261231064930`, lists
`3.1.0~daily+20261231065039`, CoreDNS `0.9-12`, network-tools `2.4.5`,
Squid/-common `7.8-1+eblocker4`, 29 backports; per-package sizes/hashes in
`/var/lib/eblocker-vm/evidence/4.6.12/release-apt/retry/package-table.md`.
Previous snapshots (`v4.6.11`, `v4.6.10`, `v4.6.9`, `v4.6.8`,
`v4.6.7`, `v4.6.6`, `v4.6.5`, `v4.6.4`, `v4.6.3`, `v4.6.2`, `v4.6.1`,
`v4.6.0`, `v4.5.2`) are superseded and documented in the historical
release-sync sections below.

**4.7.0 preparation (current preparation; no package build and no APT sync in prep; published snapshot remains `v4.6.14`):**
project version `4.7.0` on `release/4.7.0` based on `main` `ee5e71ae`
(version bump `4.6.14` → `4.7.0`; Tor strict mode, Personal Firewall
decision transparency, Doctor/device analysis, statistics hub/windowed DNS
cache, WireGuard phases 1–4, updater overhaul, diagnostics privacy, history
archive/USB-verified factory reset, HTTPS exceptions/v7 backup, root-only
updater/DHCP logs, root-safe diagnostics read/publish, Dependabot bumps;
CoreDNS package `0.9-14` with `strictrefuse`/`dns_cache_bins`). **No
package/image build and no APT sync were performed in prep**; the published
snapshot remains `v4.6.14` (state `tag=v4.6.14`, 42 assets, 41 packages, 505
checks OK); after a future release the sync must publish the four app
packages, lists and CoreDNS `0.9-14`. Prep checks: Maven 4682 icapserver
tests (0 failures/errors, 7 skipped) + 86 certificate-validator + baseconfig
0; UI Vitest 105 files / 1382 tests, typecheck + SPA builds; Go
license-server and CoreDNS Go tests (6 packages); CI shell/helper suites
incl. `test-dhcp-log-hardening` 33 PASS; config reference 457 keys; VM106
follow-up live QA PASS with exact released 4.6.14 baseline restored; **no
new 4.7.0 VM/RPi images** (latest VM 4.6.4, latest RPi 4.6.8; Pi off/not on
site). Evidence: `/var/lib/eblocker-vm/evidence/4.7.0/prep/`,
`/var/lib/eblocker-vm/evidence/qa-followups-final-vm106/REPORT.md`.

**4.6.14 preparation (historical preparation; final 4.6.14 hotfix release above; no APT sync in prep):**
project version `4.6.14` on `release/4.6.14` based on `origin/main` `3da3eaf6`
(PR #78 device export hotfix, commit `0878e9ee`, merge `3da3eaf6`; all 4.6.13
contents retained incl. CalimerO76 backlog PRs #65/#67/#69/#70/#72/#74, README
PR #73, CoreDNS `0.9-13` with `cachestats`). Prep commit `e655ffe0` (merge
`f033ec54`; 47 files, +989/−594). **No package build and no APT sync were
performed in prep**; at prep time the published snapshot remained `v4.6.13`;
the final 4.6.14 release and APT sync followed above. Prep checks: Maven 3251
icapserver tests (0 failures/errors, 7 skipped) + 86 certificate-validator +
baseconfig 0; Vitest 760/760 in 60 files; vue-tsc + five SPAs; Go
license-server 129 PASS lines/`go vet`; CoreDNS Go tests 6 packages; CI
release-assets 7/7, developer-scripts 35/35, security-hardening 9/9, CoreDNS
4/4, Squid boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8; shellcheck 0,
config-reference 426 keys, markdown 74 files/313 links/0 missing; no new
4.6.14 VM/RPi images. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.14/prep/REPORT.md`.

**4.6.13 preparation (historical preparation; final 4.6.13 release above; no APT sync in prep):** project version `4.6.13` on
`release/4.6.13` based on `origin/main` `c16376ee` (CalimerO76 backlog
PRs #65/merge `68139679`, #67/merge `5b619518`, #69/merge `c425cc9c`,
#70/merge `d0fa43ab`, #72/merge `4bd0e0ca`, #74/merge `c16376ee`; docs
PR #71, README rewrite PR #73/merge `4401dddc`; all 4.6.12 contents
retained; no new 4.6.13 VM/RPi images). Prep PR #75 `f70bae49`/`cf9a7265`,
merge `6b5f30fa`. **No package build and no APT sync were performed in
prep**; at prep time the published snapshot remained `v4.6.12`; the final
4.6.13 release and APT sync followed above. Prep checks: Maven 3247
icapserver tests (0 failures/errors, 7 skipped) + 86 certificate-validator +
baseconfig 0; Vitest 760/760 in 60 files; Go license-server 129 PASS
lines/`go vet`; CoreDNS Go tests 6 packages; CI release-assets 7/7,
developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid
boot-race 8/8, QUIC 6/6, helpers 8/8 + 8/8; shellcheck 0, config-reference
426 keys, markdown links 0 missing. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913}/REPORT.md`.

**4.6.12 preparation (historical):** the preparation step (`release/4.6.12`,
based on `34b058c0`; boot-time guard PR #62/merge `750bec2c`, commit
`3548c364`; all 4.6.11 contents retained; no new 4.6.12 VM/RPi images) did
not build packages or sync APT; the final 4.6.12 release and APT sync
followed as the historical snapshot above (`v4.6.12`, Release ID `505019748`,
42 assets, canonical 41/41 OK, APT 505 checks OK, VM106 **63/63 PASS**).
Evidence:
`/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-hotfix/hagezi,release-apt,vm106-final,docs-final}/REPORT.md`
and `/var/lib/eblocker-vm/evidence/lists-release-cleanup/REPORT.md`.

**Build-qualified package version (resolved):** Previously the jdeb control files
said `Version: 4.1.2` while filenames carried the build timestamp, and `publish.sh`
had to rewrite `Version` in the `Packages` index. That discrepancy is fixed at the
packaging source: `eblocker-parent` defines `build.timestamp=${maven.build.timestamp}`,
all four control templates use `Version: [[version]].[[build.timestamp]]`, and jdeb
substitutes the same reactor timestamp used in the `.deb` filenames. A clean build now
produces `dpkg-deb -f <deb> Version` == filename version == `<project-version>.<timestamp>`
(final 4.6.14 build `4.6.14.20261231111111`; previous 4.6.13 build
`4.6.13.20261231095159`; previous 4.6.12 build `4.6.12.20261231064930`; previous
4.6.11 build `4.6.11.20261231043649`; previous 4.6.10 build
`4.6.10.20261230164612`) for all four application packages. `publish.sh` no longer
rewrites versions: it validates every staged `.deb` so control
`Package`/`Version` match the filename, and fails on mismatch. The
`eblocker-icapserver` dependency remains `eblocker-certificate-validator (>= 1.10)`,
which is satisfied by `4.6.14.20261231111111` (`4.6.14... > 1.10`). APT, `dpkg` and
filenames now agree, and installed package versions are build-qualified.

### Multiarch and ARM64 packages

The repository tooling supports amd64, arm64 and `Architecture: all` packages in
the same pool and indexes so an arm64 (Raspberry Pi Bookworm) client and an amd64
client can use the same repository. The current published 4.6.14 snapshot
(unchanged by 4.7.0 preparation) has **41 unique
`.deb` files** in the pool and **24 stanzas per architecture index** (7
`Architecture: all` + 17 arch-specific; `eblocker-baseconfig`,
`eblocker-certificate-validator`, `eblocker-icapserver`, `eblocker-ui`,
`eblocker-lists`, `eblocker-squid-common` and `tor-geoipdb` are `all`, while
`eblocker-coredns 0.9-13`, `eblocker-network-tools 2.4.5`,
`eblocker-squid 7.8-1+eblocker4` and the arch-specific backports are published
for both `amd64` and `arm64`). For example,
`eblocker-coredns_0.9-13_amd64.deb` and `eblocker-coredns_0.9-13_arm64.deb`
coexist in `pool/main/`.

`publish.sh` defaults to `EBLOCKER_APT_ARCH="amd64 arm64"` and generates
`dists/stable/main/binary-amd64/Packages` and `binary-arm64/Packages` with
`Release` field `Architectures: amd64 arm64`; every `Architecture: all`
package appears in both indexes. The release workflow builds both native
variants (`eblocker-coredns` cross-built on the host, amd64
`eblocker-network-tools`/`eblocker-squid` natively on `ubuntu-latest`, arm64
natively on `ubuntu-24.04-arm` in a Debian 12 container) and publishes the
complete 41-package set plus `SHA256SUMS` (12 eBlocker packages + 29 Debian
Bookworm security backports; see "Security backports" below and
`docs/GITHUB_ACTIONS.md`).

## Scripts

All scripts are executable Bash scripts under `tools/apt-server/` and pass `bash -n`
and `shellcheck`.

### `setup-server.sh`

Creates the key directory and a new RSA-4096 signing key if no private key exists,
publishes the repository, pulls `nginx:alpine` if needed, and (re)creates the
`eblocker-apt-server` container. It verifies that the nginx configuration
(`EBLOCKER_APT_NGINX_CONF`, default `tools/apt-server/nginx.conf` next to the
script) exists and is readable before replacing the container, and mounts it
read-only at `/etc/nginx/conf.d/default.conf`. Re-running it reuses the existing
signing key; it only replaces the `eblocker-apt-server` container and never
touches other containers.

```bash
sudo tools/apt-server/setup-server.sh
# current deployment (LAN/VM/reverse proxy, port 18090):
sudo EBLOCKER_APT_BIND=0.0.0.0 EBLOCKER_APT_PORT=18090 \
  bash tools/apt-server/setup-server.sh
```

Environment overrides include `EBLOCKER_APT_BIND`, `EBLOCKER_APT_PORT`,
`EBLOCKER_APT_NGINX_CONF`, `EBLOCKER_APT_SOURCE_DIR`, `EBLOCKER_APT_BASE`,
`EBLOCKER_APT_KEYS_DIR`, `EBLOCKER_APT_REPO_DIR`, `EBLOCKER_APT_CONTAINER_NAME`,
`EBLOCKER_APT_IMAGE`, and `EBLOCKER_APT_ARCH` (default `amd64 arm64`; space- or
comma-separated, allowed `amd64` and `arm64`). Run with `--help` for the full list.

### `nginx.conf` (directory listing)

`tools/apt-server/nginx.conf` replaces the default nginx server configuration in the
container. It listens on port 80 with `root /usr/share/nginx/html` (the repository is
mounted at `/usr/share/nginx/html/eblocker`), enables `charset utf-8`,
`autoindex on`, `autoindex_exact_size off` and `autoindex_localtime on`, and sets
`absolute_redirect off` so redirects stay relative behind ports and reverse proxies.
`/` returns `302 /eblocker/`, `/eblocker` returns `301 /eblocker/`, `/eblocker/`
serves files and the directory index, and every other path returns `404` (no nginx
default welcome/50x page, no listing outside the repository). The healthcheck
`/eblocker/dists/stable/InRelease` is unaffected. `publish.sh` and the repository
layout are unchanged; re-running `setup-server.sh` replaces the container with the
same read-only mounts and configuration.

### `publish.sh`

Rebuilds and signs the repository from a source directory. The default source is
`/var/lib/eblocker-vm/debs`; the first positional argument or
`EBLOCKER_APT_SOURCE_DIR` overrides it.

```bash
sudo tools/apt-server/publish.sh
sudo tools/apt-server/publish.sh /path/to/debs
```

Behavior:

- Acquires an exclusive lock on `/var/lib/eblocker-apt/.publish.lock`.
- Stages into a temporary directory under `/var/lib/eblocker-apt`, copies every
  top-level `*.deb` from the source directory into `pool/main/`, and preserves
  original file bytes.
- Default mode (`EBLOCKER_APT_KEEP_OLD=0`) replaces the repository snapshot with
  the current source directory contents. Set `EBLOCKER_APT_KEEP_OLD=1` to retain
  existing pool packages that are not in the source directory (same-named files are
  replaced).
- Reads `EBLOCKER_APT_ARCH` (default `amd64 arm64`), accepts whitespace- or
  comma-separated values, rejects anything other than `amd64`/`arm64`, and
  preserves the configured order in `Release`. A single architecture keeps the
  previous behavior.
- Validates that every staged `.deb` has filename format
  `<package>_<version>_<architecture>.deb` and that `dpkg-deb -f` reports the same
  `Package`, `Version` and `Architecture` (a Debian epoch such as OpenSSH's `1:`
  may be omitted from the filename as usual, while `Version` retains it);
  metadata mismatches and pool package architectures not covered by
  `EBLOCKER_APT_ARCH` abort publication instead of being rewritten.
- Generates `Packages` and deterministic `Packages.gz` for every configured
  architecture (`main/binary-<arch>/Packages` via `dpkg-scanpackages --arch
  <arch>`), including `Architecture: all` packages in each index, and validates
  that each index has no duplicate `Package`/`Version`/`Architecture` entry, that
  every pool `.deb` is present in its matching index(es), and that every
  `Architecture: all` package appears in every index.
- Generates `Release` with `apt-ftparchive release` (SHA-256/SHA-1/MD5 sums),
  `Architectures` set to the configured list, covering all `binary-<arch>` index
  files; signs `InRelease` (clearsign) and `Release.gpg` (armored detached
  signature) with the dedicated key using SHA-256, and verifies both signatures
  with `gpgv` against the public keyring before publishing.
- Copies only `eblocker-apt.gpg` and `eblocker-apt.asc` (public key material) into
  the repository.
- Synchronizes files into the existing `/var/lib/eblocker-apt/repo` directory in
  place and makes them world-readable. The directory inode and the running
  container's read-only mount stay valid; no container restart is needed after a
  republish.
- Idempotent: republishing the same source yields identical `Packages` and
  `Packages.gz` content and no duplicate entries (the Release date/signature changes
  on each republish, as usual for APT repositories).

`publish.sh` prints the signing key fingerprint and a summary per
architecture/index with package name, version, architecture, and SHA-256. It never
prints private key material and refuses to run if the private key mode is not
`0600` or `0400`. `EBLOCKER_APT_KEEP_OLD=1` retains previously published packages
in all configured indexes.

### `configure-client.sh`

Run as root on the Debian client. It downloads the public key from
`<BASE_URL>/eblocker-apt.gpg` (or accepts `--key-file`), downloads
`dists/stable/InRelease`, verifies the signature with `gpgv` before changing APT
configuration, installs the keyring at `/etc/apt/keyrings/eblocker-apt.gpg`, and
writes `/etc/apt/sources.list.d/eblocker-apt.list` with `signed-by=...`.

Default base URL: `http://10.0.2.2:18090/eblocker` (override with `--url`,
`EBLOCKER_APT_URL`, or a positional URL). No secrets are required.

From the host, configure the main VM over SSH:

```bash
tools/vm/eblocker-vm.sh ssh \
  'sudo -n bash -s -- --url http://10.0.2.2:18090/eblocker' \
  < tools/apt-server/configure-client.sh
```

On a client where the script is already present:

```bash
sudo tools/apt-server/configure-client.sh --url http://10.0.2.2:18090/eblocker
sudo apt-get update
```

The script only manages `/etc/apt/keyrings/eblocker-apt.gpg` and
`/etc/apt/sources.list.d/eblocker-apt.list`; it does not install or upgrade packages.

### Security backports (Unbound, Tor, OpenSSH) and Squid 7.8 (4.6.0 integration)

`workflows/backports/` provides Debian 12 (bookworm) backports for amd64/arm64
built and verified in disposable containers (see
`workflows/backports/README.md`): Unbound
`1.26.3-0+deb12u0.eblocker1`, Tor `0.4.9.18-1+deb12u0.eblocker1` and OpenSSH
`1:10.6p2-1+deb12u0.eblocker1` (29 `.deb` packages). For 4.6.0 they are wired
into the release workflow: the `backports` job builds/verifies them and uploads
them as GitHub Actions artifacts (`backports-amd64` / `backports-arm64`; 7-day
retention), and the `publish` job downloads all build artifacts and verifies
the complete **41-package** release set (12 eBlocker packages including
`eblocker-squid`/`-common 7.8-1+eblocker1` for amd64/arm64, plus the 29
backports) and writes one `SHA256SUMS`. The Actions-artifact transfer,
strict 41-package dry-run verification and skipped publication were validated
on 2026-12-24 by run `51511615675` (see `docs/GITHUB_ACTIONS.md` and
`/var/lib/eblocker-vm/evidence/release-actions/REPORT.md`). The former local arm64 Squid 7.8
blocker is resolved (amd64 and arm64 packages built and verified, 122/122
tests each), and a canonical local 4.6.0 package set is assembled under
`/var/lib/eblocker-vm/final-release-4.6.0/` (evidence:
`/var/lib/eblocker-vm/evidence/4.6.0/final-prep/REPORT.md`). At the time of that prep step nothing was
pushed, tagged, released or deployed; 4.6.0 was later released (GitHub
Release ID `495087182`) and synced into the APT repository.

For the 4.6.1 release preparation the local canonical 41-package set under
`/var/lib/eblocker-vm/final-release-4.6.1/` carries app `4.6.1.<timestamp>`,
`eblocker-coredns 0.9-8`, `eblocker-squid`/`eblocker-squid-common
7.8-1+eblocker2`, unchanged `eblocker-network-tools 2.4.5` and the same 29
Unbound/Tor/OpenSSH backports; no sync, APT publication or 4.6.1 tag/release
was performed (evidence: `/var/lib/eblocker-vm/evidence/4.6.1/prep/REPORT.md`).

For the 4.6.2 release preparation the local canonical 41-package set under
`/var/lib/eblocker-vm/final-release-4.6.2/` carries app `4.6.2.<timestamp>`
(Shedowe Edition branding, rewritten About/Legal pages without donation
links and integrated offline help), unchanged verified `eblocker-lists
3.1.0~daily+20261223165157`, `eblocker-coredns 0.9-8`, `eblocker-squid`/
`eblocker-squid-common 7.8-1+eblocker2`, `eblocker-network-tools 2.4.5` and
the same 29 Unbound/Tor/OpenSSH backports; no sync or APT publication was
performed by that prep step (evidence:
`/var/lib/eblocker-vm/evidence/4.6.2/prep/REPORT.md`).

For the 4.6.3 release preparation the application version is bumped to
`4.6.3` (toolbar badge contrast fix to WCAG AA 6.34:1, DE/EN release
notes/splash/message center linking `v4.6.3`, 4.6.2 features and 4.6.1 fixes
retained; Raspberry Pi images built from this branch gain first-boot root
auto-expand with the standard kernel unchanged). No package build, package
set, APT sync, APT publication or 4.6.3 tag/release was performed by this
prep step; the release build ran via GitHub Actions (run `51513654821`)
and was synced into the APT repository (see the historical 4.6.3 section
below). Evidence: `/var/lib/eblocker-vm/evidence/4.6.3/prep/REPORT.md`.

For the 4.6.4 release preparation the project version was bumped to
`4.6.4`, `eblocker-coredns` to `0.9-9` (go-redis 9.6.3; CoreDNS 1.15.0 /
Go 1.27.5) and `eblocker-squid`/`eblocker-squid-common` to
`7.8-1+eblocker3` (fresh-install start guard; 4.6.1 wait-for-certvalidator
retained); the release also includes PR #37 legacy cleanup, PR #38 build
hardening/start races, the dependency updates since 4.6.3 and DE/EN
release notes/splash/message center linking `v4.6.4`, while 4.6.3
contents (badge contrast, RPi auto-expand) and 4.6.2/4.6.1 fixes remain
included. That prep step did not build packages/APT-sync/tag/release or
change VM106/Pi; the final release build, APT sync and verification are
documented in the historical 4.6.4 section below. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.4/prep/REPORT.md`.

For the 4.6.5 release preparation the project version was bumped to `4.6.5`,
`eblocker-squid`/`eblocker-squid-common` to `7.8-1+eblocker4` (first-boot
timeout hardening: `wait-for-certvalidator` default 240 s,
`TimeoutStartSec=300s`), while `eblocker-coredns` remained `0.9-9` (no CoreDNS
change), `eblocker-network-tools` remained `2.4.5` and the 29 Debian Bookworm
security backports remained unchanged. The release includes PR #42 (Squid
first-boot timeout), PR #43 (IPv6 NDP/ICAP session race and certvalidator
CRL/OCSP address fallback), PR #44 (QUIC/HTTP3 WebSocket/WebTransport, 0-RTT,
ECH), PR #45 (deep archive/document inspection and Squid MIME forwarding),
PR #39/#40 (Vite 8.4.5/vue-tsc 3.4.4, maven-source-plugin 3.5.0) and DE/EN
release notes/splash/message center linking `v4.6.5`, while 4.6.4/4.6.3/
4.6.2/4.6.1 contents remained included. The 4.6.5 preparation itself built no
packages, did not sync/publish APT, did not tag/release and changed no
VM106/Pi; the final 4.6.5 release followed (4.6.5 snapshot in the historical
section below and `/var/lib/eblocker-vm/evidence/4.6.5/release-apt/REPORT.md`). Evidence for the
prep step: `/var/lib/eblocker-vm/evidence/4.6.5/prep/REPORT.md`.

For the 4.6.6 release preparation the project version was bumped to `4.6.6`
(POMs root/parent/baseconfig/certificate-validator/icapserver/ui,
`eblocker-ui/package.json`/`package-lock.json`, `eblocker-lists` dependency on
`eblocker-icapserver:4.6.6`), while `eblocker-squid`/`eblocker-squid-common`
stayed `7.8-1+eblocker4`, `eblocker-coredns` stayed `0.9-9` (no CoreDNS
version change), `eblocker-network-tools` stayed `2.4.5` and the 29 Debian
Bookworm security backports were unchanged. The release included PR #46
(`6bb07287`, `73cf2044`): WebSocket/WebTransport handshakes through the real
eBlocker ICAP were fixed in `eblocker-icapserver` and
`eblocker-quic-proxy`. DE/EN release notes/splash/message center link
`v4.6.6` (Full-Changelog `v4.6.5...v4.6.6`) and retain all
4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents. That prep step built no packages,
did not sync/publish APT, did not tag/release and changed no VM106/Pi; the
final 4.6.6 release followed (current 4.6.6 snapshot above and
`/var/lib/eblocker-vm/evidence/4.6.6/release-apt/REPORT.md`). Evidence for
the prep step: `/var/lib/eblocker-vm/evidence/4.6.6/prep/REPORT.md`.

For the 4.6.7 release preparation the project version was bumped to `4.6.7`
(POMs root/parent/baseconfig/certificate-validator/icapserver/ui,
`eblocker-ui/package.json`/`package-lock.json`, `eblocker-lists` dependency on
`eblocker-icapserver:4.6.7`), while `eblocker-squid`/`eblocker-squid-common`
stayed `7.8-1+eblocker4`, `eblocker-coredns` stayed `0.9-9` (no CoreDNS
change), `eblocker-network-tools` stayed `2.4.5` and the 29 Debian Bookworm
security backports were unchanged. The release included PR #47 (`72599a33`,
`01f01956`): download protection gates responses through Squid RESPMOD even
without `Content-Type`, with `text/plain`, `Content-Disposition: attachment`
and dangerous/archive/document URL suffixes (static ACLs
`missing_content_type` — quoted `"^$"` in 4.6.7, fixed to unquoted `^$` in
4.6.8 PR #50 — `content_disposition_attachment`, `download_extension` and
`download_response`; dynamic `adaptation_access ... allow download_response`
only for `STANDARD`/`STRICT`; `OFF` stays HTML-only; `text/plain` and
download content-type aliases in Squid mimetypes; mode changes rewrite
`squid.conf`), and `eblocker-quic-proxy` matches the candidate set over
QUIC/HTTP3 (bounded by `-max-icap-body`, large media streaming, ICAP errors
fail closed, tunnel/CONNECT paths unchanged). EICAR test files including
real `secure.eicar.org/eicar.com`, archives and documents are inspected.
PR #48 added accessible Controlbar Tracker/Ads domain rows expanding to the
exact blocked request URLs (keyboard, long-URL wrapping, dark/light; UI-only,
no backend change). DE/EN release notes/splash/message center linked
`v4.6.7` (Full-Changelog `v4.6.6...v4.6.7`) and retained all
4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents. That prep step performed no
package build, APT sync/publication, tag/release or VM106/Pi change; the
final 4.6.7 release followed (historical 4.6.7 snapshot below and
`/var/lib/eblocker-vm/evidence/4.6.7/release-apt/REPORT.md`). Evidence for
the prep step: `/var/lib/eblocker-vm/evidence/4.6.7/prep/REPORT.md`.

For the 4.6.8 release preparation the project version was bumped to `4.6.8`
(POMs root/parent/baseconfig/certificate-validator/icapserver/ui,
`eblocker-ui/package.json`/`package-lock.json`, `eblocker-lists` dependency on
`eblocker-icapserver:4.6.8`), while `eblocker-squid`/`eblocker-squid-common`
stay `7.8-1+eblocker4`, `eblocker-coredns` stays `0.9-9` (no CoreDNS change),
`eblocker-network-tools` stays `2.4.5` and the 29 Debian Bookworm security
backports are unchanged. The release includes PR #49 (`9f06212c`; commits
`eeaff768`, `f9c39dcb`, `d0cbb250`): the Controlbar formats blocked request
URLs readably/decoded/structured (`blockedUrlFormat.ts`,
`BlockedUrlParams.vue`): origin/path prominent, parameter rows and fragments
separate, URL decoding per component/parameter, nested values such as
`ddforward` up to two levels, values over 120 characters shortened with full
masked title, and sensitive parameter names, JWT-like values, long
hex/Base64 tokens, path tokens, credentials and fragments masked as `••••`
before rendering so raw tokens never reach DOM/title/aria (no new i18n keys;
UI 597 tests in 47 files, typecheck, five SPAs, browser evidence). PR #50
(`631fb156`; `db53299c`) fixes the Squid `missing_content_type` ACL: quoted
`rep_mime_type "^$"` was interpreted by Squid 7.8 as a file path/empty ACL so
no-Content-Type responses bypassed the download gate on the Squid RESPMOD
fallback; unquoted `rep_mime_type ^$` now matches missing/empty Content-Type
while `download_response any-of`/dynamic allow stay unchanged
(`STANDARD`/`STRICT` only, `OFF` HTML-only; JUnit
`SquidStaticConfigTest`/`SquidConfigControllerTest`, Maven 2964 icapserver
tests (7 skipped) + 86 certvalidator, VM106 live before/after 32/32 checks,
`/no-ct/eicar` and `/no-ct/eicar.bin` blocked, harmless downloads/video
unchanged, baseline restored). DE/EN release notes/splash/message center
link `v4.6.8` (Full-Changelog `v4.6.7...v4.6.8`) and retain all
4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents with a short history note
for 4.6.7 (download gate, Controlbar details) and 4.6.6 (WebSocket/
WebTransport handshake fix). That prep step built no packages, synced/
published no APT, tagged/released nothing and changed no VM106/Pi; the final
4.6.8 release and APT sync followed (historical 4.6.8 section below).
Evidence: `/var/lib/eblocker-vm/evidence/4.6.8/prep/REPORT.md`.

For the 4.6.9 release the project version was bumped to `4.6.9`
(POMs root/parent/baseconfig/certificate-validator/icapserver/ui,
`eblocker-ui/package.json`/`package-lock.json`, `eblocker-lists` dependency on
`eblocker-icapserver:4.6.9`), `eblocker-coredns` was bumped to **`0.9-10`**
(CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3; Debian changelog top, RPi
default, `test-coredns-version.sh`/`test-release-assets.sh` fixtures), while
`eblocker-squid`/`eblocker-squid-common` remain `7.8-1+eblocker4`,
`eblocker-network-tools` `2.4.5` and the 29 backports unchanged. The release
includes PR #54 (`301faa92`, `c8a1254a`, `7eb0cd12`, `d605dbe5`, `7ea57cbe`,
`3e8fc920`, `bb20feaa`): per-zone local DNS forwarding through the new
CoreDNS `localzones` plugin and backend validation/API/backup/diagnostics
(`DnsServerConfig.localDnsZones`, admin API `/api/adminconsole/dns/config/
local-zones` GET/PUT, `.../test`, `.../stats`, `.../router`, `LOCAL_ZONE_*`
errors, atomic Corefile rollback, Tor/VPN REFUSED without permission,
per-zone Redis counters without device names) plus the Vue tab
`#!/dns/localzones` (DE/EN, six warnings, diagnostics, inline 13-type test,
confirmed DHCP-router suggestion, dark/mobile/a11y). Dependabot #52 updates
Maven Wrapper/`org.tukaani:xz` 1.13 and #53 `github.com/andybalholm/brotli`
1.2.7. DE/EN release notes link `v4.6.9` (`v4.6.8...v4.6.9`) and retain all
4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents. Verification: Go
109/109, JUnit 3016 icapserver (7 skipped) + 86 certificate-validator, Vitest
608/608 in 48 files, typecheck/five SPAs PASS; final released packages
verified live on VM106 **245/245 PASS** + 15/15 read-only final check (UI
22/22, E2E 8/8, privacy 3/3, backup/reboot/F2/F3 14/14; no Pi verification).
Known platform-wide follow-ups (not fixed in 4.6.9): F2 backup import with
`includeKeys=true` loses the HTTP response through the pre-existing
SSL-context rebind (import completes; `includeKeys=false` HTTP 200) and F3
`UsersBackupProvider`/`importDevices` side effects. **No new 4.6.9 VM/RPi
images** (latest VM image 4.6.4, latest RPi image 4.6.8). The final 4.6.9
release and APT sync followed (historical 4.6.9 section above and sync
section below). Evidence:
`/var/lib/eblocker-vm/evidence/4.6.9/{prep,release-apt,vm106-final,docs-final}/REPORT.md`
and `/var/lib/eblocker-vm/evidence/local-dns-zones/`.

For the 4.6.14 preparation (historical preparation; final 4.6.14 hotfix release and APT sync followed above; `release/4.6.14`, based on `origin/main`
`3da3eaf6` = Merge PR #78 device export fix; commit `0878e9ee`) the project
version is bumped to **`4.6.14`** (POMs root/parent/baseconfig/
certificate-validator/icapserver/ui, `eblocker-ui/package.json`/
`package-lock.json`, `eblocker-lists` dependency on
`eblocker-icapserver:4.6.14`) and prepares the hotfix for the 4.6.13 device
export regression (DEFECT-1): raw export response (`.noSerialization()`),
non-conflicting `type` query parameter (`?type=csv|tsv|xlsx`, default CSV,
unknown 400), strict `Format.fromString`, UI `?type=`, docs and 4.6.13
splash URL text, real HTTP `DeviceExportHttpIntegrationTest`; all 4.6.13
contents remain retained (CalimerO76 backlog, README, CoreDNS `0.9-13` with
`cachestats`). Package baselines unchanged: CoreDNS `0.9-13`, OpenSSH
`1:10.7p2-1+deb12u0.eblocker1` (14 packages), Squid/-common
`7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports. DE/EN release notes
(3 highlights) link `v4.6.14` (`v4.6.13...v4.6.14`) and retain
4.6.13/.../4.6.1 contents. No new 4.6.14 images, no package build and no
APT sync in this preparation; at preparation time the published snapshot
remained `v4.6.13` (Release ID `505189937`, tag `d7849c74…` → merge
`1b4644b5`, workflow `52942846949` success 12m15s, APT 505 checks OK,
VM106 61/65 PASS with DEFECT-1 fixed in 4.6.14); the final 4.6.14 release
followed above. Prep checks: Maven 3251 icapserver tests (0
failures/errors, 7 skipped) + 86 certificate-validator tests + baseconfig 0;
Vitest 760/760 in 60 files; Go license-server 129 PASS lines/`go vet`;
CoreDNS Go tests 6 packages; CI release-assets 7/7, developer-scripts 35/35,
security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC unit 6/6,
helpers 8/8 + 8/8; shellcheck 0, config-reference 426 keys, markdown links 0
missing. Evidence: `/var/lib/eblocker-vm/evidence/4.6.14/prep/REPORT.md`.

For the 4.6.13 preparation (historical preparation; final 4.6.13 release and APT sync followed above; `release/4.6.13`, based on `origin/main`
`c16376ee` = Merge PR #74; CalimerO76 backlog PRs #65/merge `68139679`,
#67/merge `5b619518`, #69/merge `c425cc9c`, #70/merge `d0fa43ab`, #72/merge
`4bd0e0ca`, #74/merge `c16376ee`; docs #71, README #73) the project version
is bumped to **`4.6.13`** (POMs root/parent/baseconfig/certificate-validator/
icapserver/ui, `eblocker-ui/package.json`/`package-lock.json`,
`eblocker-lists` dependency on `eblocker-icapserver:4.6.13`) and prepares
the CalimerO76 backlog content (firewall/DNS/device switch, backend data
quality, backup/restore/reset security incl. reset gating and REST-01/02/03,
UI features, central domain rules, UI/table/navigation/a11y fixes) with all
4.6.12 contents retained. Package baselines: CoreDNS `0.9-13` (bumped from
`0.9-12`; rebuilt with the `cachestats` plugin for eBlockerOS 4.6.13),
OpenSSH `1:10.7p2-1+deb12u0.eblocker1` (14 packages), Squid/-common
`7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports. DE/EN release notes
(4 highlights) link `v4.6.13` (`v4.6.12...v4.6.13`) and retain
4.6.12/.../4.6.1 contents. No new 4.6.13 images, no package build and no
APT sync were performed in this preparation; at preparation time the
published snapshot remained `v4.6.12`; the final 4.6.13 release followed
above. Prep checks: Maven 3247 icapserver tests (0 failures/errors, 7
skipped) + 86 certificate-validator tests + baseconfig 0; Vitest 760/760 in
60 files; Go license-server 129 PASS lines/`go vet`; CoreDNS Go tests 6
packages; CI release-assets 7/7, developer-scripts 35/35, security-hardening
9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC unit 6/6, helpers 8/8 + 8/8;
shellcheck 0, config-reference 426 keys, markdown links 0 missing; no VM106
live/dev-build verification of 4.6.13 in prep. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.13/prep/REPORT.md`.

For the 4.6.12 preparation (historical preparation, final release followed below; `release/4.6.12`, based on `origin/main`
`34b058c0` = Merge PR #63 `docs/4.6.11`; boot-time Developer Mode guard
PR #62 merge `750bec2c`, feature commit `3548c364`) the project version is
bumped to **`4.6.12`** (POMs root/parent/baseconfig/certificate-validator/
icapserver/ui, `eblocker-ui/package.json`/`package-lock.json`,
`eblocker-lists` dependency on `eblocker-icapserver:4.6.12`). Content:
boot-time guard `eblocker-developer-guard.service` (`Type=oneshot`,
`DefaultDependencies=no`, `After=local-fs.target
systemd-remount-fs.service`, `Before=sysinit.target ssh.service
ssh.socket`, `WantedBy=sysinit.target`, root outside the icapserver
sandbox) + `developer_boot_guard`/`developer_shadow_lock`; offline
`activation.json` verification with packaged root-owned
`developer-signing-public.pem` and `deviceId` (raw base64url
`eb1.<payload>.<signature>`, `v=1`, `kid=1`, non-empty `jti`, 64-byte
Ed25519 via `openssl pkeyutl -verify -rawin`), fail-closed on missing/
invalid state/key/device id/tools, lockdown removes the root password hash
from `/etc/shadow` and `/etc/shadow-` (atomic `!`, owner/mode preserved),
removes root/developer SSH keys/drop-in and stops/disables `ssh.service`/
`ssh.socket`, valid token leaves root/SSH unchanged; `developer_root_lock`
now uses `developer_shadow_lock` on deactivation/factory reset; known limit
boot-time + manual unit start. All 4.6.11 contents (Developer Mode and
license service PR #58/merge `2fbe6af4`; license-domain redirect PR
#60/merge `3fd859b0`) retained. Package baselines unchanged: CoreDNS
`0.9-12`, OpenSSH `1:10.7p2-1+deb12u0.eblocker1` (14 packages), Squid/
-common `7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports. DE/EN
release notes (3 highlights) link `v4.6.12` (`v4.6.11...v4.6.12`) and
retain 4.6.11/.../4.6.1 contents. VM106 live verification of the guard with
dev build `4.6.11~dev20261231` passed **33/33 PASS, 0 FAIL**
(install/reboot 11/11, inactive/tamper 6/6, fail-closed 4/4,
active/deactivation 7/7, exact rollback to 4.6.11 5/5). Prep checks: Maven
`3176 icapserver tests (0 failures/errors, 7 skipped) incl.
DeveloperBootGuardPackagingTest (4 tests), 86 certificate-validator tests,
baseconfig 0 tests`, Vitest 695/695 in 52 files, typecheck/five SPAs, Go
license-server 129 PASS lines/`go vet`, CI release-assets 6/6,
developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid
boot-race 8/8, QUIC unit 6/6, helpers 8/8 + 8/8, shellcheck 0 warnings,
config-reference 426 keys, markdown links 0 missing. No new 4.6.12 images,
no package build and no APT sync were performed in this preparation step;
at that time the published snapshot remained `v4.6.11`. **The final 4.6.12
release and APT sync followed as the historical snapshot above** (see
the v4.6.12 release-sync section below): tag `v4.6.12`, Release ID
`505019748`, 42 assets, canonical `/var/lib/eblocker-vm/final-release-4.6.12/`
41/41 OK, APT 505 checks OK, VM106 **63/63 PASS**. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-apt,vm106-final,docs-final}/REPORT.md`
and `/var/lib/eblocker-vm/evidence/lists-release-cleanup/REPORT.md`.

For the 4.6.11 preparation (`release/4.6.11`, based on `origin/main`
`3fd859b0`; PR #58 developer mode merge `2fbe6af4`, PR #60 license-domain
merge `3fd859b0`; historical preparation, final release followed below) the
project version was bumped to **`4.6.11`** (POMs
root/parent/baseconfig/certificate-validator/icapserver/ui,
`eblocker-ui/package.json`/`package-lock.json`, `eblocker-lists` dependency
on `eblocker-icapserver:4.6.11`). Content: Developer Mode and license service
(Go `tools/license-server`, container `eblocker-license-server` on
`10.0.17.83:18091`, state `/var/lib/eblocker-license/`, standard license
`FAMLFT` `WOL,BAS,PRO,FAM`, rotating 8-character developer key HMAC-SHA256
current+previous 60 s step on a bcrypt-protected rate-limited admin page
with `HttpOnly; Secure; SameSite=Strict` session cookie and no external
assets, Ed25519-signed device-bound activation token without expiry,
`POST /license/api/v1/developer/activate`, `GET /license/healthz`,
fail-closed `DOCKER-USER` firewall allowing TCP 18091 only from ShieldPM
`10.0.17.138`; device activation stores `activation.json` `0600` in a `0700`
dir under `/opt/eblocker-icap/developer`, offline verification, full teardown
on deactivate/invalid token/factory reset; Developer page tabs Access/
Logs & Debug/Services/Certificates/Tools incl. DNS/system and fixed 100x30
Jetty WebSocket web console with one-time 30 s ticket) and the
license-domain follow-up (TLS-only ShieldPM `location /license/` on the
`10.0.17.138` and `apt-eblocker.clawsucht.eu` vhosts, canonical external
`https://apt-eblocker.clawsucht.eu/license/`, `GET /license/` -> `302`
`/license/admin`, LAN IP internal test/diagnostic fallback only, temporary
`/etc/hosts` entry `10.0.17.138 apt-eblocker.clawsucht.eu` for internal
tests). Package baselines unchanged: CoreDNS `0.9-12`, OpenSSH
`1:10.7p2-1+deb12u0.eblocker1` (14 packages), Squid/-common
`7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports. DE/EN release notes
(3 highlights) link `v4.6.11` (`v4.6.10...v4.6.11`) and retain
4.6.10/4.6.9/.../4.6.1 contents. Prep checks: Vitest 695/695 in 52 files,
typecheck/five SPAs, Maven `3172 icapserver tests (0 failures/errors, 7 skipped), 86 certificate-validator tests, baseconfig 0 tests`, Go license-server `go test ./...`/
`go vet ./...`, CI release-assets 6/6, developer-scripts 24/24,
security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC unit 6/6,
helpers 8/8 + 8/8. No new 4.6.11 images, no package build and no APT sync
were performed in this preparation step; at that time the published snapshot
remained `v4.6.10`. **The final 4.6.11 release and APT sync followed as the
then-current published snapshot above (now historical; superseded by
v4.6.12)** (see the v4.6.11 release-sync section
below): tag `v4.6.11`, Release ID `504918617`, 42 assets, canonical
`/var/lib/eblocker-vm/final-release-4.6.11/` 41/41 OK, APT 505 checks OK,
VM106 **72/72 PASS**. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.

For the final 4.6.10 release (historical) the project version was bumped to `4.6.10`
(POMs root/parent/baseconfig/certificate-validator/icapserver/ui,
`eblocker-ui/package.json`/`package-lock.json`, `eblocker-lists` dependency
on `eblocker-icapserver:4.6.10`), `eblocker-coredns` is **`0.9-12`**
(CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3; 0.9-11 added the hardened
unit and Unbound drop-in/hide-identity/version, 0.9-12 is a clean rebuild
without code changes), and the OpenSSH Bookworm backport is
**`1:10.7p2-1+deb12u0.eblocker1`** (14 amd64/arm64 packages, pinned
Debian-sid `openssh_10.7p2-1` sources); Squid/-common remain
`7.8-1+eblocker4`, network-tools `2.4.5`, and the 29 backports keep their
count with the OpenSSH version updated. PR #56 (`4335b3b1`, commits
`0098e03d`, `11a81e2d`, `0c0fd626`, merge `c9cf88a1`) contains security
hardening (ICAP loopback `icapBindAddress=127.0.0.1`, systemd profiles with
NNP-neutral `icapserver`/`script_wrapper` exception, `squid_reconfigure`
systemctl reload, Squid/Unbound version hiding, sysctl hardening; first
dev build failed H1/H2/H3 on VM106, fixed by `11a81e2d`, retest 140/140)
and OpenSSH 10.7p2 (VM106 41/41, only client/common, no sshd/port 22,
rollback to 10.6p2 PASS). DNS over TCP/53 for clients is merged from
`feat/dns-tcp-53-4610` (`d471cc9f`, `636c7869`, `aa645d9a`): firewall NAT
mirrors UDP/53 to TCP/53 IPv4+IPv6, TC-bit/client retry and filter over TCP
work again, upstream TCP fallback stays separate, `/stats` covers only
localzones-plugin answers; VM106 dev **74/74 PASS**, rollback 4.6.9 clean
(limits: dynamic IPv6 host rules, `::1:53` boundary, tun33/Tor/VPN views not
live-tested). DE/EN release notes (4 highlights) link `v4.6.10`
(`v4.6.9...v4.6.10`) and retain 4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/
4.6.3/4.6.2/4.6.1 contents. Verification: UI 608/608 in 48 files,
typecheck/five SPAs, Maven 3028 icapserver (7 skipped) + 86
certificate-validator, Go 110 PASS/build/race/vet, CI security-hardening/
OpenSSH/CoreDNS/Squid/QUIC and APT/updater/shell/YAML/link checks. **The
final 4.6.10 release and APT sync followed as the then-current published
snapshot (now historical; superseded by v4.6.11 above)**: `v4.6.10` sync state `tag=v4.6.10`,
`requested_release=v4.6.10`, 42 assets/41 packages, 41/41 byte-identical,
**505 checks OK**, attempt 1 in 22 s (`16:54:45Z–16:55:07Z`), container
already healthy; `SHA256SUMS` `9f7c4ebe…2959a` (4,690 B). Final VM106 live
verification with the released packages: **285/285 PASS, 0 FAIL** + 20/20
read-only final check (8 version upgrades + 1 same-version Squid reinstall
= 9 APT entries, 0 new/removed, 3 reboots 24.2/24.2/24.0 s, 0 failed
units, 10 core services `NRestarts=0`, CoreDNS live binary equal to
release, no sshd/port 22; baseline 16/18/8/19/14/7, Corefile
`0451fb70…fc9f` exact, 0 app/journal ERROR in the final boot). **No new
4.6.10 VM/RPi images** (latest VM image 4.6.4, latest RPi image 4.6.8;
`images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS`
4 lines, context `SHA256SUMS` 4/4 unchanged); Pi off/not on site; Debian
Bookworm OpenSSL (2026-01-26)/sudo/glibc/polkit fixes and RPi kernel
6.12.25 remain separate follow-ups, as do F2/F3, CI timing flake
`tests/ci/test-squid-boot-race.sh` (PR #56 Attempt 1, rerun green, not
weakened), H4 explicit forward proxy 3128 and DNS over TCP/53 limits.
Evidence:
`/var/lib/eblocker-vm/evidence/4.6.10/{prep,release-apt,vm106-final,docs-final}/REPORT.md`,
`/var/lib/eblocker-vm/evidence/security-hardening-4610/` and
`/var/lib/eblocker-vm/evidence/dns-tcp-feedback-4610/vm106-dev/REPORT.md`.

`tools/apt-server/sync-github-releases.sh` ingests all 41 `.deb` assets from a
release and merges them by `(package, architecture)` into
`/var/lib/eblocker-vm/debs`; `publish.sh` then rebuilds the signed multiarch
repository. Debian filenames omit the epoch while the control `Version` keeps
it (for example `openssh-client_10.7p2-1+deb12u0.eblocker1_amd64.deb` with
`Version: 1:10.7p2-1+deb12u0.eblocker1`); release validation, sync state and
`publish.sh` accept that convention while still enforcing package/architecture
consistency. Backport versions sort above Bookworm packages, so APT selects
them as candidates once synced.

The VM image installs from the signed local APT repository and verifies exact
Unbound/Tor/Squid versions; the finalized VM image keeps OpenSSH installed but
disabled (no port-22 listener, no host keys, root locked, units unmasked so
Developer Mode can enable SSH on demand). The RPi image script includes the
exact arm64/all backport packages in its temporary local repository in both
modes, installs them with version pins (OpenSSH installed but disabled by
default; root-SSH mode explicitly enables root password login), and verifies
them in the finalized image. To roll back or stage manually, keep
`tools/apt-server/publish.sh <source-dir>` and `EBLOCKER_APT_KEEP_OLD=1` in
mind, check `apt-cache policy`, and recheck SSH login behavior (Bookworm
sysusers/tmpfiles and wtmp handling differ for the OpenSSH backport).

## Developer Mode license service

The same host runs a small standalone Go service container for Developer Mode
next to `eblocker-apt-server`: `eblocker-license-server` (image
`eblocker-license-server:local`, built from `tools/license-server/`), bound to
`10.0.17.83:18091 -> 8080`, restart policy `unless-stopped`, healthcheck
`GET /license/healthz`. It does not serve packages and the APT container stays
read-only; the license service keeps its own persistent state directory
`/var/lib/eblocker-license/` (`0700`; `config.json`, Ed25519 signing key under
`keys/`, public key PEM), its own password-protected admin page and its own
fail-closed host firewall rule limiting TCP `18091` to ShieldPM
(`10.0.17.138`). `setup-server.sh` installs and applies the `DOCKER-USER` rules
before starting the container, refuses to continue if `iptables` or the
`DOCKER-USER` chain is unavailable, and persists the rules across reboots with
`eblocker-license-firewall.service` (`ExecStart=/usr/local/lib/eblocker-license/firewall.sh`).
Re-run or verify with
`sudo systemctl restart eblocker-license-firewall.service` and
`sudo iptables -S DOCKER-USER`.

```bash
# on the APT host 10.0.17.83 (first setup, or without --init to keep state)
sudo bash tools/license-server/setup-server.sh --init --admin-password-stdin < /path/to/password-file
sudo bash tools/license-server/setup-server.sh

# on the Proxmox host: expose /license/ via ShieldPM LXC 104 TLS vhosts
bash workflows/proxmox/configure-shieldpm-license.sh
```

ShieldPM proxies `location /license/` to `http://10.0.17.83:18091` (no path
rewrite) for both the LAN-IP vhost `10.0.17.138` and the
`apt-eblocker.clawsucht.eu` hostname vhost. External access is canonical,
like APT updates: `https://apt-eblocker.clawsucht.eu/license/` redirects
(`302`) to `https://apt-eblocker.clawsucht.eu/license/admin`, health is
`https://apt-eblocker.clawsucht.eu/license/healthz`, and activation uses
`https://apt-eblocker.clawsucht.eu/license/api/v1/developer/activate`.
The LAN-IP URLs (`https://10.0.17.138/license/admin`,
`https://10.0.17.138/license/healthz`) are internal test/diagnostic
fallbacks only. Where OPNsense does not resolve or hairpin the domain
internally, tests temporarily add `10.0.17.138 apt-eblocker.clawsucht.eu` to
`/etc/hosts` on the test device and restore it afterwards; overriding
`developer.license.server.url` to the LAN IP is only a last-resort isolated
diagnostic. The container is not exposed directly to the internet and direct
LAN HTTP access to port `18091` is not intended. Full service, activation,
key custody, backup and security documentation is in
[`DEVELOPER_MODE.md`](DEVELOPER_MODE.md) and
[`tools/license-server/README.md`](../tools/license-server/README.md).

## Publishing New Builds

After building new application packages and copying them (together with an updated
`SHA256SUMS`) to `/var/lib/eblocker-vm/debs`:

```bash
# 1. Rebuild, sign, verify, and publish in place
sudo tools/apt-server/publish.sh

# 2. Optional: verify the signatures directly on the host
gpgv --keyring /var/lib/eblocker-apt/keys/eblocker-apt.gpg \
  /var/lib/eblocker-apt/repo/dists/stable/InRelease
gpgv --keyring /var/lib/eblocker-apt/keys/eblocker-apt.gpg \
  /var/lib/eblocker-apt/repo/dists/stable/Release.gpg \
  /var/lib/eblocker-apt/repo/dists/stable/Release

# 3. Refresh the VM's package lists (read-only with respect to installed packages)
tools/vm/eblocker-vm.sh ssh 'sudo -n apt-get update'

# 4. Inspect the available version
tools/vm/eblocker-vm.sh ssh 'apt-cache policy eblocker-ui'
```

The running container sees the updated files immediately. If the source directory
still contains older `.deb` files, they remain available as additional versions; if
it contains only the new build, the snapshot mode removes old versions. Use
`EBLOCKER_APT_KEEP_OLD=1` when the source directory holds only the new build but old
versions must remain published.

## Update Flow on the Appliance

1. Build and copy the new `.deb` packages into `/var/lib/eblocker-vm/debs`.
2. Run `sudo tools/apt-server/publish.sh` and confirm the summary and `gpgv` checks.
3. Run `sudo apt-get update` on the VM (or let eBlocker's updater scripts run it).
4. Check `apt-cache policy <package>` for the expected candidate from
   `http://10.0.2.2:18090/eblocker stable/main <arch> Packages` (for example
   `amd64` or `arm64`).
5. Perform the actual install/upgrade only when intended, for example via the
   eBlocker update flow or `sudo apt-get install --reinstall eblocker-ui`.
   For a dry run, use
   `apt-get install --download-only -y eblocker-ui` (or `apt-get download eblocker-ui`
   in a temporary directory) and remove the downloaded files afterwards.

The eBlocker update scripts (`updates-check.sh`, `updates-download.sh`,
`install-eblocker-updates.sh`) call `apt-get update` / `dist-upgrade`. With the local
source configured, APT resolves packages from this repository. In the final
integration the persistent main VM and a fresh clone were upgraded via a normal
`apt-get update` + `apt-get install -y` of the four application packages; APT
reported the build-qualified version and subsequent `apt-get --just-print
dist-upgrade` reported `0 upgraded`. The complete UI-driven check/update/reboot flow
through `eblocker-updater.service` against this repository was additionally verified
on a fresh clone with a newer test build; see the final integration section below.

## Verification

The evidence from setup and testing is stored under
`/var/lib/eblocker-vm/evidence/apt-server/`:

- `00-vm-state-before.txt`, `17-vm-state-after.txt`, `18-vm-state-diff.txt`:
  package versions, unit states, license files, token epoch, fallback product, and
  test device state before/after (unchanged).
- `02-repo-structure.txt`, `03-Release.txt`, `04-InRelease.txt`, `05-Packages.txt`,
  `06-key-info.txt`, `07-gpgv-verify.txt`: repository structure and public metadata
  (no private keys).
- `08-packages-sha256-compare.txt`: all eight package entries and comparison with
  `/var/lib/eblocker-vm/debs/SHA256SUMS`.
- `09-republish.log`, `10-repo-public-only.txt`: idempotent republish and check that
  the repository contains no private key material.
- `11-restart-policy-test.txt`: `unless-stopped` restart policy and automatic restart
  after an in-container nginx exit.
- `12-vm-configure-client.log`, `13-vm-sources-configured.txt`:
  `configure-client.sh` run on the VM and resulting APT files.
- `14-vm-apt-get-update.log`, `15-vm-apt-cache-policy.txt`: VM `apt-get update`
  (`Exit 0`) and `apt-cache policy` (per-track stage candidate
  `4.1.2.20261218161713`; final integrated candidate is
  `4.1.2.20261218170058`, see final integration verification above).
- `16-vm-download-and-sha256.txt`: `apt-get download eblocker-ui`, matching SHA-256
  against `SHA256SUMS`, and cleanup of the temporary download.
- `19-setup-rerun.log`: rerun of `setup-server.sh` reusing the same signing key.
- `20-container-status.txt`, `21-container-logs.txt`, `22-vm-curl.txt`:
  final container state/logs and HTTP checks from inside the VM.
- `23-shell-checks.txt`: `bash -n` and `shellcheck` results for the scripts.
- `24-port-18080-free.txt`, `25-vm-ssh-check.txt`: proof that port `18080` is free
  and bindable while `18090` is served by the APT container, and that VM SSH access
  and the configured VM source use `10.0.2.2:18090`.
- `archive-port-18080/`: superseded evidence from the initial `18080` setup,
  retained for history; all current evidence uses port `18090`.

Useful manual checks:

```bash
# Host side
gpgv --keyring /var/lib/eblocker-apt/keys/eblocker-apt.gpg \
  /var/lib/eblocker-apt/repo/dists/stable/InRelease
docker ps --filter 'name=^/eblocker-apt-server$'
docker inspect eblocker-apt-server \
  --format 'RestartPolicy={{.HostConfig.RestartPolicy.Name}} Health={{.State.Health.Status}}'

# Guest side
tools/vm/eblocker-vm.sh ssh \
  'curl -fsS http://10.0.2.2:18090/eblocker/dists/stable/InRelease | head -5'
tools/vm/eblocker-vm.sh ssh \
  'curl -fsS http://10.0.2.2:18090/eblocker/dists/stable/main/binary-amd64/Packages | grep -c "^Package:"'
```

## Security and Operations

### Container operations

```bash
docker ps --filter 'name=^/eblocker-apt-server$'
docker logs eblocker-apt-server
docker restart eblocker-apt-server
docker inspect eblocker-apt-server
```

- The container uses `--restart unless-stopped`. An unexpected exit (for example an
  nginx crash or a Docker daemon restart) is restarted automatically, provided the
  Docker service is enabled at boot. This was verified by terminating nginx inside
  the container (`RestartCount` increased and the health check returned to healthy).
- An explicit `docker stop eblocker-apt-server` or `docker kill eblocker-apt-server`
  marks the container as manually stopped; Docker does not auto-start it afterwards
  under `unless-stopped`. Start it with `docker start eblocker-apt-server` or
  `sudo tools/apt-server/setup-server.sh`.
- Re-running `setup-server.sh` replaces only `eblocker-apt-server`; it does not touch
  other containers, ports, or the VM.
- The repository is mounted read-only inside the container. The signing key
  directory is not mounted. Nginx only serves static files; no uploads or dynamic
  content exist.

### Re-publishing

Just run `sudo tools/apt-server/publish.sh`. The lock prevents concurrent publishes.
No container restart is needed because `publish.sh` updates the existing repository
directory in place. If a publish fails before the final sync, the previously
published repository remains untouched.

### Key rotation

`setup-server.sh` keeps an existing key. To rotate the signing key:

1. Move the old key directory aside (it contains private key material; keep it
   mode `0700`/`0600` or destroy it securely once clients are migrated):
   ```bash
   sudo mv /var/lib/eblocker-apt/keys \
     "/var/lib/eblocker-apt/keys.old-$(date +%Y%m%d%H%M%S)"
   ```
   The setup script refuses to mix public material with a missing private key, so
   move the whole directory, not just the private key file.
2. Run `sudo tools/apt-server/setup-server.sh`. This generates a new RSA-4096 key,
   republishes `InRelease`/`Release.gpg`/the public key in the repository, and
   recreates the container. The new fingerprint is printed.
3. Re-run `configure-client.sh` on every client so that
   `/etc/apt/keyrings/eblocker-apt.gpg` receives the new public key. Clients using
   the old key will reject `apt-get update` until reconfigured.
4. Run `sudo apt-get update` on each client and verify `gpgv`.
5. Delete the old key directory when it is no longer needed; never copy it into the
   repository or evidence directory.

Back up `/var/lib/eblocker-apt/keys/eblocker-apt-private.asc` only to a protected
location (mode `0600`). Losing it means a key rotation is required.

### Security notes

- **Local HTTP only:** The server uses unauthenticated plain HTTP on port `18090`,
  bound to `127.0.0.1` and reachable from the QEMU guest through the slirp alias
  `10.0.2.2`. This is intended only for the local QEMU development network. Do not
  expose the port to a LAN or the public internet.
- **Production use:** Put the repository behind TLS (HTTPS reverse proxy) and
  appropriate network access controls. Consider a passphrase-protected key in a
  restricted signer or HSM instead of a passphrase-less key on disk. APT metadata is
  signed and package hashes are verified, but HTTP does not protect against traffic
  observation or denial of service.
- **Key handling:** Private key files are mode `0600` in a `0700` directory; the
  repository contains only public keys. Scripts pass `--batch --no-tty
  --pinentry-mode loopback --passphrase ''` to `gpg` so signing fails fast instead of
  prompting if a key unexpectedly requires a passphrase.
- **Evidence/repository hygiene:** No private keys, tokens, or credentials belong in
  the repository, docs, logs, or evidence. Evidence contains only public metadata and
  verification output.

## Final integration verification (2026-12-18)

Final package set: `4.1.2.20261218170058` (all four application `.deb` files have
matching control `Version`, filename version and APT `Packages` version). Evidence:
`/var/lib/eblocker-vm/evidence/final-all/`.

- **Publish/verify:** `tools/apt-server/publish.sh /var/lib/eblocker-vm/debs` exited 0
  (`logs/apt-publish.log`). `InRelease` verifies with `gpgv` against the repository
  keyring (`28196AD226A85F18512B06D26C9CD2931A932182`), `Packages` lists all eight
  packages with final versions and hashes, repository pool files are byte-identical
  to `/var/lib/eblocker-vm/debs` and match `SHA256SUMS`. Container
  `eblocker-apt-server` is running/healthy on `127.0.0.1:18090`; port `18080` remains
  free; `publish.sh` validates control metadata against filenames and no longer
  rewrites versions.
- **Main VM upgrade via APT:** `apt-get update` + `apt-get install -y
  eblocker-baseconfig eblocker-certificate-validator eblocker-icapserver eblocker-ui`
  exited 0 (`main-vm/02-apt-upgrade.log`); installed versions are now
  `4.1.2.20261218170058` and `apt-cache policy` shows installed == candidate ==
  `4.1.2.20261218170058` for all four. A subsequent `apt-get update` and
  `apt-get --just-print dist-upgrade` showed `0 upgraded, 0 newly installed`
  (`main-vm/04-post-upgrade-services-logs.txt`). All units active/0 failed, HTTP/HTTPS
  `/settings/` and `/setup/` 200, local license/FAMLFT/localMode active, epoch 2,
  `VM Test Device` and secrets/JKS/CA/JWT hashes preserved; Playwright E2E 21/21 and
  focused license UI checks 18/18 passed.
- **Fresh clone APT client:** `configure-client.sh --url http://10.0.2.2:18090/eblocker`
  verified `InRelease` with `gpgv`; `apt-cache policy` showed candidate
  `4.1.2.20261218170058`; `apt-get download eblocker-ui` produced SHA-256
  `c1b281b9cab08baf0d3ec122136b7fed1bc813fa4b98a2a96316c39672f07aad` matching
  `SHA256SUMS`; `apt-get install -y` of the four application packages upgraded the
  clone from the frozen baseline `4.1.2` to `4.1.2.20261218170058` exit 0; subsequent
  `apt-get --just-print dist-upgrade` reported `0 upgraded` (`clone/02`–`06`, `13`).
- **Complete UI-driven update flow (test build on fresh clone):** verified with a
  test-only clean build `4.1.2.20261218172423` (same source HEAD `c0ee3e62`,
  Java 17 class major 61, all four control versions == filenames; final release
  remains `4.1.2.20261218170058`). The 4 test app debs plus the 4 unchanged external
  debs were published from `/var/lib/eblocker-vm/update-test/debs` (gpgv OK, 8
  packages, candidates `4.1.2.20261218172423`; old `4.1.2.20261218170058` no longer
  candidate). A fresh KVM clone was brought to installed `4.1.2.20261218170058` with
  candidate `4.1.2.20261218172423`, `setupRequired=false`, `OK_UNREGISTERED`/`FAMLFT`/
  `localMode=true`, password disabled, token epoch 2, `VM Test Device` and captured
  secret/JKS/CA/JWT/truststore hashes. In Settings → `/settings/#!/home/update`
  (Playwright/Chromium over SSH tunnel) the page showed OS `4.1.2`, local license
  state and automatic updates enabled; **Check now** returned `updatesAvailable=true`
  with `updateablePackages` = `eblocker-baseconfig`, `eblocker-certificate-validator`,
  `eblocker-icapserver`, `eblocker-ui` (UI `UPDATE NOW` + `4 updates available`);
  **Update now** opened the confirmation dialog and **Start update** moved the UI to
  standby/updating (`Updates are in progress: 5%`). Remote/host monitors observed
  `eblocker-updater.service` active with `/run/reboot-required` created by the
  icapserver postinst ("Service eblocker-updater is running. Requesting reboot."),
  then `eblocker-reboot.service` activating and a real reboot: boot ID changed
  `2811481d-5a06-415a-9c82-1439ef8e1f7f` → `6a56c962-8097-4a0e-a4d1-0ad1f5588f53`,
  HTTP down 18:27:35.509 / back 200 18:28:01.235 (downtime **25.73 s**).
  `/var/log/eblocker/install-eblocker-updates.log` (3706 bytes) shows `apt-get update`
  from `http://10.0.2.2:18090/eblocker` and `dist-upgrade` upgrading the four packages
  from `4.1.2.20261218170058` to `4.1.2.20261218172423`; errors log **0 bytes**.
  Post-reboot: all four packages `4.1.2.20261218172423`, `apt-get --just-print
  dist-upgrade` **0 upgraded**, `/run/reboot-required` absent, `eblocker-updater` and
  `eblocker-reboot` inactive/dead, all other units active/0 failed, HTTP/HTTPS
  `/settings/` and `/setup/` 200, local license/OK_UNREGISTERED/FAMLFT/localMode and
  `VM Test Device` preserved, passwordRequired=false, epoch 2, all key/JKS/CA/JWT/
  truststore hashes byte-identical, new UI asset hash
  `bfb81822c1abd782d60fe9c2b0f275ccc1544e3730471da938bf40011c7ced10`; icapserver
  journal after reboot had no errors/warnings/license/cloud entries. Post-reboot
  Playwright UI: **Check now** → `No updates available`, API `updatesAvailable=false`,
  empty package list, no page/console/CSP/asset/HTTP errors (16/16 checks); clone
  Playwright E2E passed **21/21**. The repository was then reset to
  `/var/lib/eblocker-vm/debs` (gpgv OK, 8 packages, candidates
  `4.1.2.20261218170058`, pool matches `SHA256SUMS`); main VM `apt-get update` +
  `--just-print dist-upgrade` showed **0 upgraded**, units/state unchanged. Clone,
  overlay, tunnel and `/var/lib/eblocker-vm/update-test` were removed afterwards.
  Evidence: `/var/lib/eblocker-vm/evidence/update-flow/` (`pre-post/`, `ui/`,
  `logs/`, `clone/`, `main-vm/`, `scripts/`).
- **Directory listing / persistent nginx config (fresh verification):**
  `tools/apt-server/nginx.conf` added and mounted read-only at
  `/etc/nginx/conf.d/default.conf`; `EBLOCKER_APT_BIND=0.0.0.0
  EBLOCKER_APT_PORT=18090 bash tools/apt-server/setup-server.sh` ran successfully
  and was repeated (idempotent container replacement, same mounts, ports
  `0.0.0.0:18090->80`, restart `unless-stopped`, healthy).
  Direct checks: `/` → `302 Location: /eblocker/` (relative; also correct behind
  port/reverse proxy), `/eblocker` → `301 Location: /eblocker/`, `/eblocker/` →
  `200 text/html; charset=utf-8` autoindex listing with `dists/`, `pool/`,
  `eblocker-apt.asc`, `eblocker-apt.gpg`; no "Welcome to nginx"; `/index.html`,
  `/50x.html`, `/etc/passwd`, `/eblocker/index.html` and `/eblocker/../...`
  return `404`; `InRelease`, `Packages`, `eblocker-apt.gpg` and pool `.deb` return
  `200`; healthcheck remains 200. Repo content unchanged: `gpgv` OK, 8 packages,
  app candidates `4.1.2.20261218170058`, pool bytes match `SHA256SUMS`.
  Reverse proxy check with temporary `/etc/hosts` entry
  `10.0.17.138 apt-eblocker.clawsucht.eu` (removed afterwards; `/etc/hosts`
  restored byte-identically): `https://apt-eblocker.clawsucht.eu/` →
  `302 /eblocker/`, `-L` listing with all four entries, `/eblocker/` 200,
  `/eblocker/eblocker-apt.gpg` and InRelease 200, no welcome page; `gpgv` of
  fetched InRelease OK. Isolated APT test (temporary state/config, system APT
  sources untouched) against `https://apt-eblocker.clawsucht.eu/eblocker`:
  `apt-get update` exit 0 (InRelease/Packages fetched, signature OK),
  `apt-cache policy eblocker-ui` candidate `4.1.2.20261218170058`,
  `apt-get -s install eblocker-ui` selects `4.1.2.20261218170058`. Host direct
  `http://10.0.17.83:18090/eblocker` and `http://10.0.17.83:18090/` listing
  work (`200` after redirect). Main VM: `curl` and `wget` InRelease 200, `/` →
  `302 /eblocker/`, listing markers present, `apt-get update` OK,
  `apt-cache policy eblocker-ui` installed == candidate `4.1.2.20261218170058`,
  `apt-get --just-print dist-upgrade` 0 upgraded, units active/0 failed.
  Evidence: `/var/lib/eblocker-vm/evidence/apt-server/26`–`34-*.log`/`*.txt`.

## 2026-12-19: eblocker-lists package, LAN-IP APT URL and automatic list refresh

The repository now also carries the **`eblocker-lists`** package
(`3.1.0~daily+<timestamp>_all.deb`, built from the sibling
`../eblocker-lists` checkout) with the current public filter lists:

* EasyList (`easylist.txt`, `easylistgermany.txt`), EasyPrivacy,
  EasyList Cookie / Fanboy Cookie Monster, DuckDuckGo Tracker Radar
  (`ddgtr.txt`) and uBlock Origin filters (`ubofilters.txt`);
* eBlocker CSV rules (`eblocker-filter.txt`, `tracking-redirect.txt`);
* parental-control domain lists compiled to
  `lists/squidblacklist.org/*.filter`/`*.bloom` plus
  `lists/parentalcontrol-filter.json` (misc, gambling, gaming, music,
  porn, social media, video, piracy, fragFINN search-helper whitelist, ads, trackers,
  top-level parental/ads-trackers bloom filters);
* malware URL list (`lists/malware-urls.json`) and malware IP/port sets
  (`lists/malware-ip-ports.json`, `lists/malware-ip6-ports.json`);
* intermediate CA list (`lists/intermediate.pem`), uBlock scriptlets
  (`scriptlets/*.js`), `appModules.json` and
  `parentalcontrol-search-engines.json`.

The former API-key/proprietary integrations (BPjM, MalwarePatrol, URLhaus)
were removed from the active build and package. The lists package now uses
only free public sources: EasyList/EasyPrivacy/EasyList Germany/cookie/DDG/uBO,
AdGuard Base/German/Annoyances, uBlock Origin Badware/Privacy, HaGeZi Multi
PRO and TIF Mini (eBlocker-ready adblock pattern lists), free DNS lists from
HaGeZi (Multi PRO in ads/trackers; NSFW, gambling mini, anti-piracy,
threat-intelligence mini), Phishing Army, BlocklistProject (phishing, scam),
Spam404, Disconnect.me (Advertising in ads; Analytics, Fingerprinting,
Cryptomining and Social in trackers), public PhishTank and free
OpenPhish/Threat-Intel malware URL feeds. Stale justdomains (2022) and legacy
umbrella lists, the redundant pop-up-ads domain list and Peter Lowe's list
were removed. The package contains no BPjM filter files and has 14
builtin domain-list metadata entries (IDs 0, 2-13, 15). See
`workflows/lists/README.md` for sources and licenses.

**Build and publish helper:** `tools/apt-server/refresh-eblocker-lists.sh`
runs `mvn -s settings.xml -B -Pupdate-lists -DskipTests clean package` in
`$EBLOCKER_LISTS_DIR` (default sibling `../eblocker-lists`, with
`JAVA_TOOL_OPTIONS` raising the TLS chain limit and forcing IPv4 and an
HTTP download cache under `/var/cache/eblocker-lists-build`), normalises
the jdeb filename to the Debian version (`~daily+<timestamp>`), replaces
the previous `eblocker-lists` package in `/var/lib/eblocker-vm/debs`,
regenerates `SHA256SUMS`, and calls `publish.sh`. On this host it is
scheduled daily at 01:30 via `/etc/cron.d/eblocker-lists-refresh` (before
the appliance automatic update window 02:30-04:30).

**LAN-IP HTTPS URL:** instead of `https://apt-eblocker.clawsucht.eu/eblocker`
(resolves to the public address `37.221.92.10`, which OPNsense does not
hairpin from the same LAN), the VM APT source now uses
`https://10.0.17.138/eblocker`. ShieldPM (LXC 104) serves a local CA-signed
certificate for `10.0.17.138` (`/data/tls/eblocker-apt-lan/`, SAN
`IP:10.0.17.138,DNS:apt-eblocker.clawsucht.eu`; default dummy cert/key
replaced, originals and old `http.conf` backed up in
`/root/shieldpm-apt-ip-backup-20261219/`) and a custom `http.conf` server
block proxies `/eblocker/` on 443 to `http://10.0.17.83:18090`; the
existing `apt-eblocker.clawsucht.eu` proxy host is unchanged. The CA
(`CN=eBlocker APT LAN CA 10.0.17.138`, SHA-256
`B8:A3:8C:F1:48:7D:90:24:FC:F2:BD:74:50:99:A3:99:8B:F0:A7:B4:AA:9C:92:94:81:8B:FE:17:0A:61:E1:BC`,
`tools/vm/eblocker-apt-lan-ca.crt`) is installed in the VM system trust
store (`/usr/local/share/ca-certificates/eblocker-apt-lan-ca.crt`,
`update-ca-certificates`). Verified: `apt-get update`, `updates-check`
and UI `CHECK NOW` use `https://10.0.17.138/eblocker` directly, TLS
verifies against the local CA, and no OPNsense/DNS resolution is needed.

**Both TLS paths work:** the same repository is also served as
`https://apt-eblocker.clawsucht.eu/eblocker` with the public **ZeroSSL**
wildcard certificate (`CN=*.clawsucht.eu`, issuer ZeroSSL ECC DV SSL CA 2,
valid until 2027-02-21), via public DNS/IPv6, via DNS/hosts mapping to
ShieldPM `10.0.17.138` (SNI selects the ZeroSSL vhost) and from a test VM
using `curl --resolve apt-eblocker.clawsucht.eu:443:10.0.17.138` (HTTP 200,
TLS verification against the system trust store without the local CA). The
IP endpoint with the local CA remains the default VM APT source so no
name resolution/hairpin is required. Verified 2026-12-19 from the host and
from the test VM.

**Appliance update flow verified on Proxmox VM 106:** installing
`eblocker-lists` once (`apt-get install -y eblocker-lists`) populated
`/opt/eblocker-lists` (161 MB) and `/opt/eblocker-icap/conf/easylist`
(6.4 MB), set Redis `lists-version=20261219151433`, built the domain cache
(146 MB) and loaded the filters; HTTP/HTTPS tracker requests
(trackersimulator, Google Analytics/GTM/AdSense) were blocked and counted
in the dashboard, and a temporary parental-control test profile blocked
`pornhub.com`/`thepiratebay.org` via eBlocker DNS (`169.254.93.109`).
After publishing `3.1.0~daily+20261219152326`, an automatic update window
of 16:26-16:28 was configured temporarily: `eblocker-updater` upgraded the
package at 16:26:27 (68.9 MB from `https://10.0.17.138/eblocker`, errors
log 0 bytes), updated `lists-version=20261219152326`, copied the lists to
`conf/easylist`, kept all units active and required no reboot; the default
window 02:30-04:30 was restored afterwards. Evidence:
`/var/lib/eblocker-vm/evidence/proxmox-vm-106/`.

## Open points

1. **Production transport/access:** the backend listens on HTTP `0.0.0.0:18090`
   for the VM, LAN/reverse-proxy backend and current deployment (HTTPS is
   provided at `https://apt-eblocker.clawsucht.eu/`); keep direct port 18090
   restricted by firewall/network to trusted hosts and use TLS, access control
   and a protected signing setup for any shared/production environment.
2. **Key protection:** the test signing key is passphrase-less on the host; use a
   passphrase-protected key or restricted signer/HSM for any shared environment.

## GitHub release sync

### Purpose

`tools/apt-server/sync-github-releases.sh` automatically synchronizes `.deb`
packages from a GitHub release into the local APT source directory and
republishes the signed repository with `publish.sh`. It supports `all`, `amd64`
and `arm64` assets, including same-named packages for both architectures, and
is intended to replace manual copying of downloaded packages and SHA256SUMS into
`/var/lib/eblocker-vm/debs` once the GitHub Actions workflows publish release
assets.

Typical workflow:

1. GitHub Actions builds packages and publishes a release with `.deb` assets
   and a `SHA256SUMS` asset (some releases, such as daily filter-list updates,
   may contain only `eblocker-lists`).
2. `sync-github-releases.sh` fetches the release metadata via the GitHub API,
   downloads and verifies `SHA256SUMS` and all `.deb` assets, builds a merged
   candidate package set, calls `publish.sh` on that candidate to rebuild, sign
   and verify `/var/lib/eblocker-apt/repo`, and finally updates the source
   directory.
3. APT clients (including the VM and appliance updater) receive the new
   packages on their next `apt-get update`.

Because the sync merges by `(package, architecture)`, a daily release containing
only `eblocker-lists` (`all`) replaces only `eblocker-lists` and leaves both
`eblocker-coredns` architectures, `eblocker-squid`, `eblocker-squid-common` and
other local packages untouched.

**Lists release retention:** only the newest daily lists release is kept.
`lists-release.yml` deletes all older `lists-*` releases and their tags after
publishing its new release, and `release.yml` deletes all remaining `lists-*`
releases and tags after publishing/updating a product release (which already
contains a fresh `eblocker-lists` package). Non-`lists-*` (`v*`) releases are
never deleted. The sync's default `latest` lookup and `last-sync.json` state
therefore resolve to the current product release or the newest lists release;
a kept lists-only release still merges only `eblocker-lists` while preserving
all other packages.

**Replacing the local list-refresh cron:** once the GitHub Actions
list-release workflow and this sync are active, the local daily refresh job
`/etc/cron.d/eblocker-lists-refresh` (which runs
`tools/apt-server/refresh-eblocker-lists.sh`) is redundant and can be disabled
or removed. `install-github-sync-cron.sh` does not remove or modify that cron
file automatically; disable it explicitly when switching over.

### Asset format and verification

For the selected release (default `latest`), the script expects:

- **`SHA256SUMS` asset (required, exactly one):** standard `sha256sum` output
  (`<64-hex-sha256>  <filename>`). Entries for non-`.deb` assets such as VM
  images are allowed and ignored, but every downloaded `.deb` must have an
  entry. Missing `SHA256SUMS` or a missing entry fails the sync.
- **One or more `*.deb` assets:** filename schema
  `<package>_<version>_<architecture>.deb`, with architecture `all`, `amd64` or
  `arm64`. The Debian control fields `Package`, `Version` and `Architecture`
  read with `dpkg-deb -f` define the canonical filename and must match the
  asset filename. Same-named packages for different architectures coexist in
  one release (for example `eblocker-coredns_0.9-4_amd64.deb` and
  `eblocker-coredns_0.9-4_arm64.deb`); duplicate `(package, architecture)`
  combinations in one release are rejected. GitHub release uploads replace `~`
  in asset names with `.` (for example
  `eblocker-lists_3.1.0.daily+<timestamp>_all.deb` while the control `Version`
  and the `SHA256SUMS` entry use
  `eblocker-lists_3.1.0~daily+<timestamp>_all.deb`); the sync accepts exactly
  the canonical name or this `~` -> `.` alias, verifies the bytes against the
  canonical `SHA256SUMS` entry, and stores the package under the canonical
  filename required by `publish.sh`.
- **Other assets** (for example `.qcow2` VM images, tarballs, signatures) are
  ignored and not downloaded.
- **Draft releases** are rejected. The release is fetched from
  `GET <api>/repos/<owner>/<repo>/releases/latest` or
  `GET <api>/repos/<owner>/<repo>/releases/tags/<tag>`; an explicit tag must
  match the returned `tag_name`.

Assets are downloaded via the GitHub API asset endpoint
(`GET <api>/repos/<owner>/<repo>/releases/assets/<id>` with
`Accept: application/octet-stream`), which also works for private repositories
with a bearer token and follows the redirect to the signed download URL. Each
`.deb` is downloaded into a private temporary staging directory, its control
metadata is read and its SHA-256 is compared against the canonical
`SHA256SUMS` entry before it is accepted. Any mismatch, malformed checksum
line, unsafe filename, missing asset or metadata mismatch aborts before
`publish.sh` is called. Download and verification logs include UTC timestamps
and never contain the GitHub token.

### Merge behavior and atomic publication

The sync maintains the source directory (default
`/var/lib/eblocker-vm/debs`) with the following merge semantics:

- For every `(package, architecture)` pair present in the release, existing
  `.deb` files of the same package and architecture in the source directory are
  replaced by the release's `.deb` file. For example, a new `eblocker-ui`
  (`all`) replaces an older `eblocker-ui` version instead of keeping both; a
  new `eblocker-coredns` arm64 package replaces only the previous arm64 one
  while an amd64 or older foreign-architecture file of the same package stays
  in place. A release `_all` package replaces only the previous `_all` package.
- Packages/architectures present in the source directory but not in the
  release are kept byte-identically (for example both `eblocker-coredns`
  architectures stay when a lists-only release containing only
  `eblocker-lists_..._all.deb` is synced).
- The merged candidate directory is built under a temporary directory, with a
  fresh `SHA256SUMS` generated for all merged `.deb` files.
- `publish.sh <candidate>` is invoked on the candidate. It rebuilds the
  complete repository snapshot from that candidate, generates
  `Packages`/`Packages.gz`/`Release`, signs `InRelease` and `Release.gpg`,
  verifies both signatures with `gpgv`, and updates
  `/var/lib/eblocker-apt/repo` in place (no container restart required).
- Only after `publish.sh` succeeds is the source directory updated. The update
  prepares a sibling temporary directory in the same parent directory, copies
  the candidate `.deb` files and new `SHA256SUMS` (preserving unrelated
  non-package entries), and swaps it into place with `mv`; the previous
  directory is kept as a backup until the swap succeeds and is restored if the
  second rename fails. If `publish.sh` fails, the source directory is not
  modified and the previously published repository stays as it was; temporary
  staging directories are removed by an `EXIT` trap.
- The merge plan (add/replace/keep per package) and the `publish.sh` summary are
  logged.

State and idempotency:

- Sync state is stored in `$EBLOCKER_APT_SYNC_STATE_DIR/last-sync.json`
  (default `/var/lib/eblocker-apt/sync/last-sync.json`) with
  `schema_version: 2` and records the repository, release tag, requested
  release selector, each processed asset's ID, name, SHA-256 and architecture
  (including `SHA256SUMS`; ignored VM images are not included) as well as the
  canonical package filenames, package/version/architecture and hashes in the
  source directory. Older state files without `schema_version` (schema 1) are
  accepted and validated against the release; the state file never contains
  tokens or private keys.
- On subsequent runs, if the release tag, asset IDs/names, `SHA256SUMS`
  content hash and all expected `.deb` files in the source directory match the
  state, the script logs `already up to date` and exits successfully without
  publishing. If a source package is missing or changed, or the release state
  changed, a full verified sync runs again.
- Concurrent runs are serialized with `flock` on
  `$EBLOCKER_GITHUB_SYNC_LOCK` (default
  `$EBLOCKER_APT_BASE/.github-sync.lock`, usually
  `/var/lib/eblocker-apt/.github-sync.lock`). `publish.sh` additionally takes
  its own `.publish.lock`.

### Configuration (environment and config files)

Settings can be provided in the environment and optionally in KEY=VALUE config
files:

- `EBLOCKER_GITHUB_SYNC_CONFIG` — regular config file, default
  `/etc/eblocker-github-sync.conf`; read if present and readable. Lines are
  `KEY=VALUE`, `#` comments and blank lines are ignored, surrounding quotes
  are stripped, unknown keys are rejected. No secret is ever logged.
- `EBLOCKER_GITHUB_SYNC_ENV` — optional secret env file, default
  `/etc/eblocker-github-sync.env`; read if present and readable. Intended for
  `GITHUB_TOKEN` in private-repository setups. If the file contains
  `GITHUB_TOKEN`, it must have mode `0600` or `0400` (the script refuses
  group/world-accessible token files).
- Precedence: environment variables override the secret env file, which
  overrides the regular config file.

| Variable | Default | Meaning |
| --- | --- | --- |
| `EBLOCKER_GITHUB_REPO` | derived from `git remote get-url origin` | `owner/repo`; if not set and no usable `origin` remote exists, the script fails with a clear message |
| `EBLOCKER_GITHUB_RELEASE` | `latest` | Release tag, or `latest` for `/releases/latest` |
| `EBLOCKER_GITHUB_API_URL` | `https://api.github.com` | GitHub API base URL (override for GitHub Enterprise or local mock tests) |
| `GITHUB_TOKEN` | unset | Optional token for private repositories; sent as `Authorization: Bearer <token>` only when set, never printed or logged |
| `EBLOCKER_APT_SOURCE_DIR` | `/var/lib/eblocker-vm/debs` | Local APT source directory to merge and publish |
| `EBLOCKER_APT_SYNC_STATE_DIR` | `/var/lib/eblocker-apt/sync` | Directory for `last-sync.json` |
| `EBLOCKER_GITHUB_SYNC_LOCK` | `$EBLOCKER_APT_BASE/.github-sync.lock` | Lock file (default base `/var/lib/eblocker-apt`) |
| `EBLOCKER_GITHUB_SYNC_DRY_RUN` | `0` | `1` = download/verify/print merge plan only; write nothing to source, APT repo or state |
| `EBLOCKER_APT_BASE`, `EBLOCKER_APT_KEYS_DIR`, `EBLOCKER_APT_REPO_DIR`, `EBLOCKER_APT_SUITE`, `EBLOCKER_APT_COMPONENT` | as in `publish.sh` | Passed through to `publish.sh` |
| `EBLOCKER_APT_ARCH` | `amd64 arm64` | Architectures passed to `publish.sh` (space- or comma-separated; allowed `amd64`, `arm64`); set explicitly to publish a single architecture |

`GITHUB_TOKEN` is accepted from the environment/env file/secure config; do not
put it in a world-readable config file, and never place tokens or private keys
in logs, the repository, or documentation.

### Cron installation

`tools/apt-server/install-github-sync-cron.sh` installs
`/etc/cron.d/eblocker-github-sync` to run the sync every 15 minutes as `root`,
with output appended to `/var/log/eblocker-github-sync.log`:

```bash
# install/update cron and write a mode 0600 config with repo + architectures
sudo EBLOCKER_GITHUB_REPO=shedowe19/eblocker \
  tools/apt-server/install-github-sync-cron.sh
```

Behavior:

- Writes `/etc/cron.d/eblocker-github-sync` with mode `0644`, containing
  `SHELL=/bin/bash`, a standard `PATH`, explicit
  `EBLOCKER_GITHUB_SYNC_CONFIG`/`EBLOCKER_GITHUB_SYNC_ENV` paths, and
  `*/15 * * * * root <abs-script-path> >> /var/log/eblocker-github-sync.log 2>&1`.
- If `EBLOCKER_GITHUB_REPO` is set, writes a `0600` config file at
  `/etc/eblocker-github-sync.conf` containing comments,
  `EBLOCKER_GITHUB_REPO=...` and `EBLOCKER_APT_ARCH=...` (default
  `amd64 arm64`, override with the `EBLOCKER_APT_ARCH` environment variable;
  space- or comma-separated). It never writes `GITHUB_TOKEN` to the config or
  cron file. If `EBLOCKER_GITHUB_REPO` is unset, an existing config is kept
  untouched (and a note is printed if none exists).
- Idempotent: re-running with the same settings reports `unchanged` and keeps
  modes/content. `--dry-run` prints the planned cron/config contents without
  creating or changing any files. The installer does not execute the sync.
- The cron line uses the absolute path of `tools/apt-server/sync-github-releases.sh`
  in this checkout; re-run the installer after moving the checkout or changing
  the repo/configuration paths.
- Log output is appended to `/var/log/eblocker-github-sync.log`; the log can
  contain package names, versions, hashes and publish summaries, but no tokens.

### Token handling for private repositories

For a private repository, store a fine-grained read-only token (for example
with read access to repository contents/releases) in a root-only env file and
never in the world-readable config, repository, logs or shell history:

```bash
sudo install -m 0600 -o root -g root /dev/null /etc/eblocker-github-sync.env
sudo editor /etc/eblocker-github-sync.env
# content: GITHUB_TOKEN=<read-only-token>
```

The installed cron file already points `EBLOCKER_GITHUB_SYNC_ENV` at
`/etc/eblocker-github-sync.env`. The sync script loads it only if readable and
refuses to load a `GITHUB_TOKEN` from any file whose mode is not `0400`/`0600`.
For interactive or one-off runs, `GITHUB_TOKEN` can also be passed via the
process environment. The token is sent only as an HTTP `Authorization: Bearer`
header on GitHub API/download requests; it is passed to `curl` through a mode
`0600` temporary config file inside the `0700` staging directory (removed on
exit) rather than on the command line, and it is never logged. Without
`GITHUB_TOKEN`, no `Authorization` header is sent (public repositories).

### Dry run

```bash
sudo EBLOCKER_GITHUB_SYNC_DRY_RUN=1 \
  EBLOCKER_GITHUB_REPO=shedowe19/eblocker \
  tools/apt-server/sync-github-releases.sh
```

Dry-run fetches the release metadata, downloads `SHA256SUMS` and all `.deb`
assets into a temporary staging directory, verifies checksums and control
metadata, builds the candidate and prints the merge plan (add/replace/keep).
It does not create the lock file or write to the source directory, the APT
repository, or the state directory; the staging directory is always removed.
If the state and source already match the release, it reports `already up to
date` without publishing.

### Local tests and security

`tests/apt-sync/test-sync.sh` runs a complete isolated end-to-end test using a
local Python mock GitHub API on `127.0.0.1` (no external network access),
temporary copies of real `.deb` files from `/var/lib/eblocker-vm/debs`, and a
temporary `EBLOCKER_APT_BASE` with a temporary copy of the signing keys
(mode `0700`/`0600`, deleted on exit). It covers dry-run, first sync
(replacement/addition/keep semantics, signed `InRelease`, `gpgv`,
`dpkg-scanpackages`/`apt-ftparchive` consistency, package versions), idempotent
second run with token handling, tampered SHA-256 rejection, missing
`SHA256SUMS` rejection, mixed amd64/arm64/`all` releases with same-named
amd64+arm64 packages, lists-only releases preserving arm64 packages and the
`~` -> `.` alias, duplicate `(package, architecture)` rejection, cron installer
idempotency/`--dry-run`, and verifies that production metadata was not touched.
`tests/apt-sync/test-publish-multiarch.sh` additionally tests `publish.sh` in
isolation with a temporary GPG key: default `amd64 arm64` indexes and
`Architectures`, comma/space-separated and single-architecture
`EBLOCKER_APT_ARCH`, `Architecture: all` packages in every index, signature
verification with `gpgv`, invalid/uncovered architectures and
`EBLOCKER_APT_KEEP_OLD=1`. Run:

```bash
./tests/apt-sync/test-sync.sh
./tests/apt-sync/test-publish-multiarch.sh
```

Security properties:

- Drafts, missing/malformed `SHA256SUMS`, checksum mismatches, invalid asset
  names, wrong filename schemas, control metadata mismatches and unsupported
  architectures fail closed before any repository or source modification.
- The signing key is never copied to the repository, state directory, staging
  directory or logs; only `publish.sh` reads `/var/lib/eblocker-apt/keys`.
- The sync holds its own `flock` while `publish.sh` holds `.publish.lock`;
  candidate and source-directory updates use temporary directories and backup
  rename rollback.
- Logs are timestamped in UTC and omit token values; token-bearing temporary
  files are mode `0600` and removed by the exit trap.


## GitHub release sync — build 4.1.2.20261220045224 (2026-12-20)

- GitHub release `v4.1.2` rebuilt from tag `v4.1.2` -> `dd85d5b`; workflow
  `Release packages` `50582826032` green, `Verify` `50582826517` green.
- `sudo EBLOCKER_GITHUB_RELEASE=v4.1.2 tools/apt-server/sync-github-releases.sh`
  verified and merged all nine `.deb` assets plus `SHA256SUMS`, republished and
  re-signed `/var/lib/eblocker-apt/repo`, and updated
  `/var/lib/eblocker-vm/debs` (app packages `4.1.2.20261220045224`, lists
  `3.1.0~daily+20261220045319`).
- Both TLS paths verified after sync: `https://10.0.17.138/eblocker` (local CA)
  and `https://apt-eblocker.clawsucht.eu/eblocker` (ZeroSSL via `--resolve`
  and public) returned HTTP 200 / `verify=0`.
- Fresh overlay guest verification: `apt-get update` OK, installed == candidate
  == new versions, `apt-get --just-print dist-upgrade` empty; evidence
  `/var/lib/eblocker-vm/evidence/new-build-4.1.2.20261220045224/ui/11-apt-guest.txt`.

## GitHub release sync — build 4.1.2.20261221033032 (2026-12-21, historical)

- **Multiarch release `v4.1.2`:** GitHub release `v4.1.2` now carries 12 `.deb`
  assets + `SHA256SUMS`: 6 `Architecture: all` packages (app/UI/baseconfig/
  certificate-validator `4.1.2.20261221033032`, `eblocker-lists`
  `3.1.0~daily+20261221033125`, `eblocker-squid-common` `7.2-2`) and
  `amd64`+`arm64` each for `eblocker-coredns` `0.9-4`,
  `eblocker-network-tools` `2.4.4` and `eblocker-squid` `7.2-2`.
- GitHub Actions `Verify` run `50734446715` is green; the automated release
  workflow (`.github/workflows/release.yml`, multiarch automation commit
  `697f08cf`) builds both architectures.
- **Signed multiarch APT repository:** `/var/lib/eblocker-apt/repo` publishes
  `main/binary-amd64/Packages` and `main/binary-arm64/Packages` with 9 packages
  each (6 `all` + 3 native) and `Architectures: amd64 arm64`; `InRelease` and
  `Release.gpg` verify with `gpgv`. `/var/lib/eblocker-vm/debs` holds the 12
  matching `.deb` files and `SHA256SUMS` (see table above).
- **TLS/verification:** local CA `https://10.0.17.138/eblocker` and ZeroSSL
  `https://apt-eblocker.clawsucht.eu/eblocker` (via `--resolve` and public)
  returned HTTP 200 / `verify=0` before and after reboot on VM 106 (evidence:
  `/var/lib/eblocker-vm/evidence/new-build-4.1.2.20261221033032/vm106/REPORT.md`).
  The final RPi ARM64 image for the same build verified the signed arm64 LAN APT
  index with all 9 eBlocker packages installed == candidate (evidence:
  `/var/lib/eblocker-vm/evidence/hardening-20261221/rpi/final-root-ssh/REPORT.md`).

## Release v4.6.14 final hotfix / GitHub release sync — build 4.6.14.20261231111111 (2026-12-31, current published snapshot)

- **Tag and release:** annotated tag **`v4.6.14`** object
  `55d1fb475b81d7fbcc82dcb53e3d6e6303ce2ff5` → commit
  `f033ec54f43eca989fad1c65bb933e8e43154b48` (`Merge pull request #79`;
  export-fix PR #78 `0878e9ee`/merge `3da3eaf6`, prep PR #79
  `e655ffe0`/merge `f033ec54`; PR Verify `52950937247` success, main Verify
  `52952316092` success Attempt 1; PR #78 PR Verify `52948492753` success
  4m31s, main Verify `52949209945` success 5m09s). `Release packages` run
  `52953828081` (`push` of tag `v4.6.14`, 2026-12-31T11:09:40Z–11:21:46Z,
  **12m06s**, **Attempt 1**, all 7 jobs `completed/success`). GitHub Release
  ID `505269868`, title `eBlocker v4.6.14`, latest, not draft/prerelease,
  created 2026-12-31T11:09:37Z, published 2026-12-31T11:21:41Z; **42 assets**
  = 41 `.deb` + `SHA256SUMS` (total **249,449,142 B**); `SHA256SUMS` 4,690 B
  SHA-256 `cd181d67f5f989b866dc7905da4c41c133e52e544f8b2d5d4f7a76214199ea1b`,
  `sha256sum -c` 41/41 OK; DE/EN release notes 22,545 B (body replaced the
  workflow auto-notes after publish; release ID/assets/timestamps unchanged),
  Full Changelog `v4.6.13...v4.6.14`; canonical package set
  `/var/lib/eblocker-vm/final-release-4.6.14/` (42 assets, 41/41 OK). Lists
  package built fresh from the mirror: 104 files, `hagezi-pro.txt_src`
  5,613,722 B, `hagezi-tif-mini.txt_src` 2,808,399 B. Packages: app/UI/
  baseconfig/certificate-validator **`4.6.14.20261231111111`**;
  `eblocker-lists 3.1.0~daily+20261231111233` (`all`; GitHub asset hosts `.`
  instead of `~`, bytes/SHA identical); `eblocker-coredns 0.9-13`
  amd64/arm64 (unchanged from 4.6.13; `cachestats` verified in both arch
  binaries); `eblocker-network-tools 2.4.5`; `eblocker-squid`/
  `eblocker-squid-common 7.8-1+eblocker4`; 29 Debian Bookworm security
  backports including 14 OpenSSH packages `1:10.7p2-1+deb12u0.eblocker1`,
  all 29 versions-equal to 4.6.13. The 4.6.13 canonical set remained
  unchanged (42/42 files).
- **Lists retention result:** after the product release publish **0
  `lists-*` releases and tags** remain, **25 `v*` releases** exist (24
  prior + `v4.6.14`), `v4.6.14` is latest, `v4.6.13` untouched.
- **APT sync:** `EBLOCKER_GITHUB_RELEASE=v4.6.14 bash
  tools/apt-server/sync-github-releases.sh` from the clean release worktree;
  **attempt 1 succeeded** (`2026-12-31T11:22:39Z–11:22:58Z`, **19 s**, exit
  0). State `/var/lib/eblocker-apt/sync/last-sync.json`: repository
  `shedowe19/eblocker`, schema 2, **`tag=v4.6.14`**,
  **`requested_release=v4.6.14`**, **42 assets with IDs/SHA-256 identical to
  GitHub REST**, **41 package entries**, `SHA256SUMS` hash `cd181d67…ea1b`;
  previous tag `v4.6.13`. Source `/var/lib/eblocker-vm/debs` = 41 `.deb` +
  `SHA256SUMS`; pool = 41 `.deb`; all 41 packages **byte-identical** to
  source, pool and `final-release-4.6.14` (`DEBS=41 MISMATCHES=0`); 0 old
  packages/entries in source, pool and indexes; replaced 4 app packages +
  lists (5 files); CoreDNS `0.9-13`, Squid, network-tools and 29 backports
  unchanged. Source `SHA256SUMS` SHA-256 `ec0fb582…67c5` contains the same
  41 entries as the release asset in a different line order (both 41/41 OK).
- **APT metadata (`apt-checks.txt`: 505 Checks OK, 0 Failures):** `InRelease`
  2,982 B SHA-256
  `af587f25…080f`; `Release` 2,100 B
  `e68de681…84df`; `Release.gpg` 833 B
  `8e0d7b30…03ac`; `Date: Thu, 31 Dec 2026 11:22:57 +0000`. `Packages`
  amd64 25,054 B `55343dc1…24b0`; arm64 25,023 B `438256d1…8425`;
  `Packages.gz` gunzip-consistent; **24 stanzas per architecture** (7 `all` +
  17 arch-specific; union 41 pool `.deb` files); 0 old entries. `gpgv`
  verifies `InRelease` and `Release.gpg`/`Release` (exit 0, key
  `28196AD226A85F18512B06D26C9CD2931A932182`); `eblocker-apt.gpg` SHA-256
  `69eb9810f994928662f01e0742385b40b53228c102f59c93ed4e585749d1fcaa`
  unchanged; 13 production key/APT source files unchanged; 4.6.13 canonical
  set unchanged (42/42).
- **TLS/external/internal endpoints:** LAN (`https://10.0.17.138/eblocker`,
  LAN-CA) and ZeroSSL via local edge return HTTP 200, TLS `verify=0`, bytes
  identical; internal HTTP (`http://10.0.17.83:18090/eblocker/`) HTTP 200.
  External via public IP/SNI `37.221.92.10`:
  `https://apt-eblocker.clawsucht.eu/eblocker/` HTTP 200 `verify=0`;
  external `InRelease` 2,982 B gpgv exit 0; external `Packages` 24 stanzas
  with 4× `Version: 4.6.14.20261231111111`, `eblocker-coredns 0.9-13` and
  lists `3.1.0~daily+20261231111233`; certificates unchanged.
- **Install simulation:** disposable `eblocker-test-base:bookworm`
  container with LAN CA/keyring and source `https://10.0.17.138/eblocker
  stable main`: `apt-get update` exit 0; candidates for all 15 checked
  packages in the expected 4.6.14 versions (`eblocker-coredns 0.9-13`);
  `apt-get -s install --no-install-recommends eblocker-baseconfig
  eblocker-lists openssh-server` exit 0 with `0 upgraded, 234 newly
  installed, 0 to remove and 0 not upgraded`; **24/24** harness checks true,
  0 errors.
- **Verification/images:** final released packages verified live on VM106
  **65/65 PASS, 0 FAIL**
  (`/var/lib/eblocker-vm/evidence/4.6.14/vm106-final/REPORT.md`):
  Before/APT/Reboot 14/14 (exact 4.6.13 baseline before; APT update 4.6.13 →
  4.6.14 via `https://10.0.17.138/eblocker stable` RC 0, **5 upgrades** =
  four app packages `4.6.14.20261231111111` + lists
  `3.1.0~daily+20261231111233`, 0 new/removed; **CoreDNS stays `0.9-13`**
  not in APT history, binary SHA unchanged `a0987488…c976`, Corefile
  unchanged `a4bf2a48…eb0c`, dpkg-list SHA `e9ed2a7f…5542`); Guard/Inactive
  Posture & License Domain 8/8; **DEFECT-1 Export Fix Proof & 4.6.13 Feature
  Sanity 15/15** (CSV/TSV/XLSX/default 200, lossless 16×19 rows, valid OOXML
  `Devices` sheet, `type=pdf`/`format=csv` 400, no auth 401, POST 405, real
  UI downloads, full 16-device export under search filter; DNS cache info +
  central rules sanity); UI 4.6.14 11/11; Functional Regression 9/9; Final
  Cleanup & Verification 8/8 (final boot
  `b51eee1f-3275-4db4-bfb5-7b26053d8b4f`, counts 16/18/8/19/14/7, `/etc/hosts`
  `5c2f3d2b…0616` and Corefile `a4bf2a48…eb0c` byte-identical, both shadow
  root fields `!`, `apt list --upgradable` empty, 0 failed units, 10 core
  services `NRestarts=0`, 0 App/Journal ERROR; defects none, harness notes
  transparent). Pi was not verified (off/not on site). **No new 4.6.14
  VM/RPi images** (user decision): latest VM image remains 4.6.4, latest RPi
  image 4.6.8; `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7,
  `artifacts/SHA256SUMS` 4 lines and context `SHA256SUMS` 4/4 unchanged; no
  4.6.14 image entries. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.14/{device-export-fix,prep,release-apt,vm106-final,docs-final}/REPORT.md`.

## Release v4.6.13 final / GitHub release sync — build 4.6.13.20261231095159 (2026-12-31, historical; superseded by v4.6.14)

- **Tag, prep and CoreDNS bump:** prep PR #75 (`release: prepare eBlockerOS
  4.6.13`, commits `f70bae49`/`cf9a7265`, merge `6b5f30fa`; PR Verify
  `52937937174` success, main Verify `52939496082` success Attempt 1);
  CoreDNS `0.9-13` bump PR #76 (`fix(coredns): bump eblocker-coredns to
  0.9-13 for cachestats rebuild`, commit `ad4d12b4`, merge `1b4644b5`; PR
  Verify `52941302853` success, main Verify `52941985537` success Attempt 1);
  annotated tag **`v4.6.13`** object `d7849c74…` → commit
  `1b4644b5aeb15c7719c2875dc47d19f340a41407` (`Merge pull request #76`).
- **Release workflow and GitHub release:** `Release packages` run
  `52942846949` (`push` of tag `v4.6.13`, **Attempt 1**, all 7 jobs
  `completed/success`, **12m15s**). GitHub Release ID `505189937`, title
  `eBlocker v4.6.13`, latest at the time, not draft/prerelease, published
  2026-12-31; **42 assets** = 41 `.deb` + `SHA256SUMS` (total **249,468,388
  B**); `SHA256SUMS` 4,690 B SHA-256
  `52c01c57aa3313967bfe80699a290d0879e580deb55d9415a6915578727e5678`,
  `sha256sum -c` 41/41 OK; DE/EN release notes 35,388 B, Full Changelog
  `v4.6.12...v4.6.13`; canonical `/var/lib/eblocker-vm/final-release-4.6.13/`
  (42 assets, 41/41 OK). Lists package built fresh from the mirror:
  `hagezi-pro.txt_src` 5,613,722 B, `hagezi-tif-mini.txt_src` 2,808,399 B.
  Packages: app/UI/baseconfig/certificate-validator
  **`4.6.13.20261231095159`**; `eblocker-lists
  3.1.0~daily+20261231095310`; **`eblocker-coredns 0.9-13`** (new
  `cachestats` plugin, `-plugins` lists `cachestats`; bumped from `0.9-12`
  because PR #70 added the plugin while the version was still `0.9-12`;
  `configupdater` writes `cachestats` before `cache`); `eblocker-network-tools
  2.4.5`; `eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker4`; 29
  backports including 14 OpenSSH packages `1:10.7p2-1+deb12u0.eblocker1`.
  The 4.6.12 canonical set remained unchanged.
- **Lists retention result:** after the product release publish **0
  `lists-*` releases and tags** remain, **24 `v*` releases** exist (23 prior
  + `v4.6.13`), `v4.6.13` latest at the time, `v4.6.12` untouched.
- **APT sync:** `EBLOCKER_GITHUB_RELEASE=v4.6.13`; **attempt 1 succeeded**
  in **20 s**, exit 0. State: **`tag=v4.6.13`**,
  **`requested_release=v4.6.13`**, **42 assets**, **41 package entries**,
  `SHA256SUMS` hash `52c01c57…5678`; previous tag `v4.6.12`. Source/pool 41
  `.deb`; **41/41 byte-identical** to `final-release-4.6.13`; 0 old
  packages/entries; replaced 4 app packages + lists + CoreDNS `0.9-12 →
  0.9-13` (6 files); 24 stanzas per architecture; **505 checks OK / 0
  failures**; `gpgv` OK, 13 production key/APT source files unchanged,
  `eblocker-apt.gpg` unchanged, 4.6.12 canonical set unchanged.
- **Endpoints/simulation:** external via public IP/SNI `37.221.92.10`
  `InRelease` HTTP 200 `verify=0` + gpgv exit 0; `Packages` HTTP 200
  `verify=0` with 4× `Version: 4.6.13.20261231095159`, `eblocker-coredns
  0.9-13`, lists `3.1.0~daily+20261231095310`; LAN/internal HTTP 200; APT
  simulation 24/24 (candidate `eblocker-coredns 0.9-13`, apps
  `4.6.13.20261231095159`, lists current).
- **Verification/images:** final released packages verified live on VM106
  **61/65 PASS, 4 FAIL = DEFECT-1 device export**
  (`/var/lib/eblocker-vm/evidence/4.6.13/vm106-final/REPORT.md`):
  Before/APT/Reboot 14/14 (6 upgrades incl. CoreDNS `0.9-12 → 0.9-13`; 0
  new/removed; CoreDNS binary SHA `a0987488…c976`, `-plugins` lists
  `cachestats`; Corefile `cachestats` line 13 before `cache` line 14 →
  `a4bf2a48…eb0c`; dpkg-list SHA `59a0b727…b5f9`); Guard/Posture/License
  8/8; New 4.6.13 Features 11/15 (DNS cache info PASS, central rules PASS,
  device export 4 FAIL: `?format=csv|tsv|xlsx` HTTP 400 reserved `format`,
  without `format` HTTP 500 nesting depth from missing `.noSerialization()`;
  fixed in 4.6.14); UI 4.6.13 11/11 (Splash EN+DE 4 highlights, link
  `v4.6.13`); Functional Regression 9/9; Final 8/8 (VM stays on 4.6.13;
  final boot `a1ec2b86-4076-45e7-a5f5-5f83f9da8c2f`, counts
  16/18/8/19/14/7, `/etc/hosts` `5c2f3d2b…0616`, Corefile `a4bf2a48…eb0c`,
  both shadow root fields `!`, `apt list --upgradable` empty, 0 failed
  units, 10 core services `NRestarts=0`, 0 App/Journal ERROR). **No new
  4.6.13 VM/RPi images** (user decision): latest VM image remains 4.6.4,
  latest RPi image 4.6.8; no 4.6.13 image entries. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.13/{prep,coredns-0913,release-apt,vm106-final,docs-final}/REPORT.md`.

## Release v4.6.12 final / GitHub release sync — build 4.6.12.20261231064930 (2026-12-31, historical; superseded by v4.6.13/v4.6.14)

- **Hotfix history and tag:** the first release attempt (`v4.6.12` tag object
  `979c3bbe…` on `1a0a0d88`, prep PR #64 merge) failed in `Release packages`
  run `52912607028` (12m38s): `Build eblocker-lists package with fresh
  lists` hit HTTP 404 for upstream
  `https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/pro.txt`
  (all five HaGeZi wildcard parental-control URLs also 404); the other five
  build jobs were green, `Publish release assets` was skipped, no release was
  created, no APT sync ran (state stayed `lists-20261231-045434`), and the
  old tag object was deleted before any release existed. PR #66 (`fix(lists):
  switch HaGeZi list URLs to official mirror`, commit `683a3c65`, merge
  `cb3fea07`; PR Verify `52915468979`, main Verify `52916100047` Attempt 2
  after the known flake) switched 7 HaGeZi URLs (2 pattern lists in
  `lists.properties`, 5 wildcard parental-control URLs in
  `parentalcontrol-filter-config.json`) to
  `https://hagezi-mirror.dnsbunker.org/...` (all 7 paths HTTP 200; pro.txt
  5,609,993 B, last modified 31 Dec 2026 03:00 UTC; alternatives GitLab raw
  429, Codeberg unreachable, jsDelivr stale). PR #68 (`ci(release): prune old
  lists-* releases on publish`, commit `c1fb8b43`, merge `e475fbdb`; PR Verify
  `52916979378`, main Verify `52917675694` Attempt 1) prunes older `lists-*`
  releases/tags on lists release and all remaining `lists-*` releases/tags
  after a product release (dry runs skip; `v*`/target untouched);
  `test-release-assets.sh` 7/7. Annotated tag **`v4.6.12`** object
  `5f4749ae316f9326600c32786ff99190888f4367` → commit
  `e475fbdbff95d90805f0a883c170913a6362c693` (`Merge pull request #68`).
- **Release workflow and GitHub release:** `Release packages` run
  `52918479932` (`push` of tag `v4.6.12`, 2026-12-31T06:48:04Z–06:56:22Z,
  **8m18s**, **Attempt 1**, all 7 jobs `completed/success`: app/lists,
  CoreDNS, network-tools/squid amd64/arm64, backports amd64/arm64, publish).
  GitHub Release ID `505019748`, title `eBlocker v4.6.12`, latest, not
  draft/prerelease, created 2026-12-31T06:48:01Z, published
  2026-12-31T06:56:15Z; **42 assets** = 41 `.deb` + `SHA256SUMS` (total
  249,346,108 B); `SHA256SUMS` 4,690 B SHA-256
  `6a646b54c09861fe87060dbc0e9c322aa4054c8091155f0e08f011b93b11835c`,
  `sha256sum -c` 41/41 OK; DE/EN release notes 28,731 B, Full Changelog
  `v4.6.11...v4.6.12`; canonical package set
  `/var/lib/eblocker-vm/final-release-4.6.12/` (42 assets, 41/41 OK).
  Lists package built fresh from the mirror: 110 files,
  `hagezi-pro.txt_src` 5,609,993 B, `hagezi-tif-mini.txt_src` 2,782,999 B.
  Packages: app/UI/baseconfig/certificate-validator
  **`4.6.12.20261231064930`**; `eblocker-lists 3.1.0~daily+20261231065039`
  (`all`; GitHub asset hosts `.` instead of `~`, bytes/SHA identical);
  `eblocker-coredns 0.9-12` amd64/arm64 (same version, rebuilt with new
  hashes); `eblocker-network-tools 2.4.5`, `eblocker-squid`/
  `eblocker-squid-common 7.8-1+eblocker4` byte-identical to 4.6.11; 29
  Debian Bookworm security backports including 14 OpenSSH packages
  `1:10.7p2-1+deb12u0.eblocker1`, all 29 versions-equal to 4.6.11. The
  4.6.11 canonical set remained unchanged (42/42 files).
- **Lists retention result:** after the product release publish the workflow
  pruned all `lists-*` releases/tags: **0 `lists-*` releases remain** (was
  `lists-20261231-045434`), **23 `v*` releases** (22 prior v4.1.2…v4.6.11 +
  v4.6.12), `v4.6.12` is latest, `v4.6.11` untouched.
- **APT sync:** `EBLOCKER_GITHUB_RELEASE=v4.6.12 bash
  tools/apt-server/sync-github-releases.sh` from the clean main checkout on
  `e475fbdb`; **attempt 1 succeeded** (`2026-12-31T06:57:07Z–06:57:26Z`,
  **19 s**, exit 0). State `/var/lib/eblocker-apt/sync/last-sync.json`:
  repository `shedowe19/eblocker`, schema 2, **`tag=v4.6.12`**,
  **`requested_release=v4.6.12`**, **42 assets with IDs/SHA-256 identical to
  GitHub REST**, **41 package entries**, `SHA256SUMS` asset ID `976507005`,
  hash `6a646b54…`; previous tag `lists-20261231-045434`. Source
  `/var/lib/eblocker-vm/debs` = 41 `.deb` + `SHA256SUMS`; pool = 41 `.deb`;
  all 41 packages **byte-identical** to source, pool and
  `final-release-4.6.12` (`DEBS=41 MISMATCHES=0`); 0 old packages/entries
  in source, pool and indexes. Source `SHA256SUMS` SHA-256
  `e632dcfe4dbce0f7c31b37da93ec95e11def1feb6e6657b964593d768ecb7dd0`
  contains the same 41 entries as the release asset in a different line
  order (both 41/41 OK).
- **APT metadata (`apt-checks.txt`: 505 Checks OK, 0 Failures):**
  `InRelease` 2,982 B SHA-256
  `639afacfa0cd13bceba1986914eceefad4d484f10644e1e2fbb3ba6c439e598f`;
  `Release` 2,100 B
  `3644dda8d01024effeac346bbd410ba8570f2a59a41a2d39ae64b71d2c402f18`;
  `Release.gpg` 833 B
  `3c14f0ba928fc895bfd804640b8e9f4b5dacb99670f57523287dbae7fc9df1e3`;
  `Date: Thu, 31 Dec 2026 06:57:25 +0000`. `Packages` amd64 25,054 B
  `6cbc31326b31ef68a1dc7b90b9b7461bd9fc6c4f0a2d1e8e6ad03b0a07796fbe`;
  arm64 25,023 B
  `bd0eee795888e1b9e2a4308d71f738ccb1d5b3746155a52861766fdc494749b2`;
  `Packages.gz` gunzip-consistent (amd64 8,011 B, arm64 7,988 B); **24
  stanzas per architecture** (7 `all` + 17 arch-specific; union 41 pool
  `.deb` files); 0 old entries. `gpgv` verifies `InRelease` and
  `Release.gpg`/`Release` (exit 0, key `28196AD226A85F18512B06D26C9CD2931A932182`);
  `eblocker-apt.gpg` SHA-256
  `69eb9810f994928662f01e0742385b40b53228c102f59c93ed4e585749d1fcaa`
  unchanged; 13 production key/APT source files unchanged (vs retry-before
  and pre-hotfix baselines).
- **TLS/external/internal endpoints:** LAN-CA (`https://10.0.17.138/eblocker`)
  and ZeroSSL via local edge (`https://apt-eblocker.clawsucht.eu/eblocker`,
  resolved to `10.0.17.138`) return HTTP 200, TLS `verify=0`, bytes identical
  to the local repo; internal HTTP (`http://10.0.17.83:18090/eblocker/`)
  HTTP 200. External via public IP/SNI `37.221.92.10`:
  `https://apt-eblocker.clawsucht.eu/eblocker/` HTTP 200 `verify=0`;
  external `InRelease` 2,982 B gpgv exit 0; external `Packages` 24 stanzas
  with `Version: 4.6.12.20261231064930` for icapserver/baseconfig/UI/
  cert-validator and lists `3.1.0~daily+20261231065039`; certificates
  unchanged. Optional `r.jina.ai` fetch of `Release` returned HTTP 422
  (`application/octet-stream`, direct endpoint 200) — non-issue.
- **Install simulation:** disposable `debian:bookworm` container with LAN
  CA/keyring and source `https://10.0.17.138/eblocker stable main`:
  `apt-get update` exit 0; candidates for all 15 checked packages in the
  expected 4.6.12 versions; `apt-get -s install --no-install-recommends
  eblocker-baseconfig eblocker-lists openssh-server` exit 0 with `0
  upgraded, 234 newly installed, 0 to remove and 0 not upgraded` and 234
  `Inst` lines; **24/24** harness checks true.
- **Verification/images:** final released packages verified live on VM106
  **63/63 PASS, 0 FAIL**
  (`/var/lib/eblocker-vm/evidence/4.6.12/vm106-final/REPORT.md`):
  Before-Baseline & APT Upgrade/Reboot 13/13 (exact 4.6.11 baseline before;
  APT update 4.6.11 → 4.6.12 via `https://10.0.17.138/eblocker stable` RC 0,
  5 upgrades = four app packages `4.6.12.20261231064930` + lists
  `3.1.0~daily+20261231065039`, 0 new/removed, no manual debs,
  CoreDNS/OpenSSH/Squid/network-tools unchanged, reboot); Default Posture &
  License Domain 8/8 (guard unit enabled/ordered, `activation-missing` →
  `lockdown enforced`, both shadow root fields exactly `!` (4.6.11 locked
  hash len 74 and `/etc/shadow-` hash len 73 → len 1, 0640 0:42), root L,
  SSH disabled/stopped, port 22 closed, no drop-ins/keys; developer
  inactive, default `serverUrl`, 19/19 protected endpoints 403, UI License
  card inactive/no Developer nav 3/3); Tamper Test Inactive 3/3; Fail-Closed
  Token Cases 4/4 (malformed JSON `activation-invalid`, unknown kid
  `token-key`, bad signature `token-signature`); Active Positive Test &
  Deactivation Hash Removal 7/7 (valid token across reboot leaves root
  P/SSH/drop-in/keys unchanged; deactivation removes token/debug/SSH/keys
  and locks both shadow fields to `!`); UI 4.6.12/Message Center/Core Smoke
  11/11 (raw UI default 3/3, Splash EN+DE 4.6.12 3/3 with 3 highlights/link
  `v4.6.12`, Message Center 1/1, core smoke 7/7); Functional Regression 9/9;
  Final Cleanup & Verification 8/8 (final boot ID
  `60f5994d-3be9-4197-9e06-677876d2e38d`, dpkg-list SHA `b124b18d…624f`,
  `apt list --upgradable` empty, counts 16/18/8/19/14/7, Corefile
  `4ed8ecaa…44f8` and `/etc/hosts` `5c2f3d2b…0616` byte-identical, modes
  OFF/false/OFF, both shadow root fields `!`, no token/debug/drop-ins/keys,
  0 failed units, 10 core services `NRestarts=0`, 0 App/Journal ERROR;
  defects none, harness-only expectation corrections documented). Pi was not
  verified (off/not on site). **No new 4.6.12 VM/RPi images** (user
  decision): latest VM image remains 4.6.4, latest RPi image 4.6.8;
  `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS`
  4 lines and context `SHA256SUMS` 4/4 unchanged; no 4.6.12 image entries.
  Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.12/{prep,release-hotfix/hagezi,release-apt,vm106-final,docs-final}/REPORT.md`
  and `/var/lib/eblocker-vm/evidence/lists-release-cleanup/REPORT.md`.

## Release v4.6.11 final / GitHub release sync — build 4.6.11.20261231043649 (2026-12-31, historical; superseded by v4.6.12)

- **GitHub release `v4.6.11`:** annotated tag object
  `494d79dfd3c57eaa84c541013a65789878232f16` (`eBlockerOS 4.6.11`)
  dereferences to merge commit
  `204299e70309e2294184e40b941e6bff2424efd5` (`Merge pull request #61 from
  shedowe19/release/4.6.11`; parents `3fd859b0` + `0d2cdcb8`, PR #61; prep
  commit `0d2cdcb8`; PR Verify run `52899775207` success Attempt 1; main
  Verify run `52901017236` success Attempt 1). GitHub Release ID `504918617`,
  title `eBlocker v4.6.11`, published 2026-12-31T04:45:51Z as *latest*, not
  draft/prerelease; **42 assets** = 41 `.deb` files + `SHA256SUMS` (4,690 B,
  SHA-256 `a51e27d38cb5385039fc262cb07992ef905cbe56795350d83834fe18ffe26113`;
  `sha256sum -c` **41/41 OK**; total 249,332,422 B; DE/EN release notes
  29,099 B, Full Changelog `v4.6.10...v4.6.11`). Built and published by the
  Actions-artifact `Release packages` workflow run `52902391039`
  (`completed/success`, Attempt 1, 2026-12-31T04:35:37Z–04:45:54Z, 10m17s,
  push of tag `v4.6.11`; all seven jobs green including `Publish release
  assets`).
- **Canonical package set:** `/var/lib/eblocker-vm/final-release-4.6.11/`
  (42 assets: 41 `.deb` + `SHA256SUMS`; 41/41 OK). Packages:
  app/UI/baseconfig/certificate-validator **`4.6.11.20261231043649`**
  (`all`); `eblocker-lists 3.1.0~daily+20261231043748` (`all`; GitHub hosts
  the asset filename with `.` instead of `~`, bytes/SHA identical);
  `eblocker-coredns 0.9-12` amd64/arm64 (CoreDNS 1.15.0 / Go 1.27.5 /
  go-redis 9.6.3, static, `localzones`, hardened unit/Unbound drop-in;
  rebuilt same version with new hashes); `eblocker-network-tools 2.4.5`
  amd64/arm64 (bytes identical to 4.6.10); `eblocker-squid`/
  `eblocker-squid-common 7.8-1+eblocker4` amd64/arm64/all (bytes identical
  to 4.6.10); 29 Debian Bookworm security backport packages including 14
  OpenSSH packages `1:10.7p2-1+deb12u0.eblocker1` (0 old `10.6p2` packages;
  all 29 backports versions-equal to 4.6.10). The 4.6.10 canonical set
  remained unchanged (42/42 files before/after).
- **APT sync:** `EBLOCKER_GITHUB_RELEASE=v4.6.11 bash
  tools/apt-server/sync-github-releases.sh` from the clean main checkout on
  `204299e7`; **attempt 1 succeeded** (`2026-12-31T04:47:23Z–04:47:42Z`,
  19 s, Exit 0; `sync needed: release tag changed ('v4.6.10' -> 'v4.6.11')`,
  no CDN/lock failure/retry). State `/var/lib/eblocker-apt/sync/last-sync.json`:
  repository `shedowe19/eblocker`, schema 2, `tag=v4.6.11`,
  `requested_release=v4.6.11`, **42 assets with IDs/SHA-256 identical to
  GitHub REST**, **41 package entries**, `SHA256SUMS` asset ID `975993868`,
  hash `a51e27d3…`; previous tag `v4.6.10`. Source
  `/var/lib/eblocker-vm/debs` = 41 `.deb` + `SHA256SUMS`; pool
  `/var/lib/eblocker-apt/repo/pool/main` = 41 `.deb`; all 41 packages
  **byte-identical** to source, pool and `final-release-4.6.11`
  (`DEBS=41 MISMATCHES=0`). Old 4.6.10 app packages and old lists were
  replaced; 0 old packages/entries in source, pool and indexes. Source
  `SHA256SUMS` (SHA-256
  `1c329852d94a8412c3d68034ab6e8b6dfb18b684897fb6005fa7f609c3b536fc`)
  contains the same 41 entries as the release asset in a different line
  order (sorted identical; both `sha256sum -c` 41/41 OK).
- **APT server container:** `eblocker-apt-server` was already `Up 11 hours
  (healthy)` (`nginx:alpine`, port `0.0.0.0:18090->80/tcp`); no recreate,
  repair or configuration change was needed.
- **APT metadata (`apt-checks.txt`: 505 Checks OK, 0 Failures):**
  `InRelease` 2,982 B SHA-256
  `3b92599946831da9389a73b222f656f78b492e480e0554b76373bf56eef1b995`;
  `Release` 2,100 B
  `25a39c1764126a4c1cb1b78bb17fdf3c53c9248f872535067baae3351a3888bc`;
  `Release.gpg` 833 B
  `cf88eb852d761ea9f9cd33e9c7b64a86e8fe180177463c7a992324c34804f58c`;
  `Date: Thu, 31 Dec 2026 04:47:41 +0000`. `Packages` amd64 25,054 B
  `e2adf611e7e7aea73b1eaabf1e1c0be1dca5a422a2e4d0cbcd5c7a94bfa37b2b`;
  arm64 25,023 B
  `3928c440b6977fcf0e85e2d8f0db377ef9c367d0f8e55f46d956cb4a249dfa86`;
  `Packages.gz` gunzip-consistent (amd64 8,013 B, arm64 7,988 B); **24
  stanzas per architecture** (7 `all` + 17 arch-specific; union 41 pool
  `.deb` files); 0 old entries. `gpgv` verifies `InRelease` and
  `Release.gpg`/`Release` (exit 0, key `28196AD226A85F18512B06D26C9CD2931A932182`);
  `eblocker-apt.gpg` SHA-256
  `69eb9810f994928662f01e0742385b40b53228c102f59c93ed4e585749d1fcaa`
  unchanged; 13 production key/APT source files unchanged.
- **TLS/external/internal endpoints:** LAN-CA (`https://10.0.17.138/eblocker`),
  ZeroSSL via local edge (`https://apt-eblocker.clawsucht.eu/eblocker`,
  resolved to `10.0.17.138`) and internal HTTP
  (`http://10.0.17.83:18090/eblocker/`) return HTTP 200, TLS `verify=0`,
  bytes identical to the local repo for all 5 files (`InRelease`, `Release`,
  `Packages` amd64/arm64, `eblocker-apt.gpg`); per-arch indexes have 24
  stanzas with app `4.6.11.20261231043649` and 0 old entries. External via
  public IP/SNI `37.221.92.10`: `https://apt-eblocker.clawsucht.eu/eblocker/`
  HTTP 200 `verify=0` bytes identical, external `Packages` 24 stanzas with
  app `4.6.11.20261231043649`, external `InRelease` gpgv exit 0; certificates
  unchanged. Optional `r.jina.ai` fetch of `Release` returned HTTP 422
  (`application/octet-stream`; direct endpoint HTTP 200) — non-issue.
- **Install simulation:** Docker `debian:bookworm` with LAN CA/keyring:
  `apt-get update` exit 0 (InRelease 2,982 B, Packages 8,013 B);
  `apt-cache policy` candidates for all 12 checked target packages correct;
  `apt-get -s install --no-install-recommends eblocker-baseconfig
  eblocker-lists openssh-server` exit 0 with `0 upgraded, 234 newly
  installed, 0 to remove and 0 not upgraded`; **24/24** harness checks true.
- **Verification/images:** final released packages verified live on VM106
  **72/72 PASS, 0 FAIL** (`/var/lib/eblocker-vm/evidence/4.6.11/vm106-final/REPORT.md`):
  Upgrade & Baseline 17/17 (5 upgrades: four app packages
  `4.6.11.20261231043649` + lists `3.1.0~daily+20261231043748`; 2 expected
  newly installed `openssh-server`/`openssh-sftp-server`
  `1:10.7p2-1+deb12u0.eblocker1` from baseconfig Depends; 0 removals;
  `openssh-server` installed but SSH disabled/stopped/port 22 closed/root
  locked L); Default Posture & License Domain 8/8; Developer Mode
  Activation/Features/Teardown 16/16; UI 4.6.11 11/11; Functional Regression
  9/9; Final Cleanup & Verification 11/11 (final boot ID
  `1f1c2e60-7f48-4ef8-991d-e4e30c7ff6c0`, dpkg hash `07375489…1f29`, counts
  16/18/8/19/14/7, Corefile `4ed8ecaa…44f8` and `/etc/hosts` `5c2f3d2b…0616`
  byte-identical, 0 failed units, 10 core services `NRestarts=0`, 0
  App/Journal ERROR; 4 transient Squid journal ERROR during regression mode
  toggling, service active, final clean boot 0). Pi was not verified
  (off/not on site). **No new 4.6.11 VM/RPi images** (user decision):
  latest VM image remains 4.6.4, latest RPi image 4.6.8;
  `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS`
  4 lines and context `SHA256SUMS` 4/4 unchanged; product images/context
  unchanged; no 4.6.11 image entries. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.11/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.

## Release v4.6.10 final / GitHub release sync — build 4.6.10.20261230164612 (2026-12-30, historical; superseded by v4.6.11)

- **GitHub release `v4.6.10`:** annotated tag object
  `186880e995b0bedd0ba700d608de80328b3cf588` (`eBlockerOS 4.6.10`)
  dereferences to merge commit
  `89321ba0993afc8ca6914d00a455ad256bb88589` (`Merge branch
  'release/4.6.10' into main`; parents `4335b3b1` + `35f2b235`; `main` =
  `89321ba0`). GitHub Release ID `504233110`, title `eBlocker v4.6.10`,
  published 2026-12-30T16:53:29Z as *latest*, not draft/prerelease;
  **42 assets** = 41 `.deb` files + `SHA256SUMS` (4,690 B, SHA-256
  `9f7c4ebe659896a58ff47211c2f4f179598923fd65afed83d17e0ee42482959a`;
  `sha256sum -c` **41/41 OK**; total 248,829,532 B; notes 5,900 B). Built
  and published by the Actions-artifact `Release packages` workflow run
  `52794273972` (`completed/success`, 2026-12-30T16:42:07Z–16:53:33Z,
  Attempt 1, no rerun); all seven build/publish jobs green.
- **Canonical package set:** `/var/lib/eblocker-vm/final-release-4.6.10/`
  (42 assets: 41 `.deb` + `SHA256SUMS`; 41/41 OK). Packages:
  app/UI/baseconfig/certificate-validator
  **`4.6.10.20261230164612`** (`all`); `eblocker-lists
  3.1.0~daily+20261230164949` (`all`; GitHub hosts the asset filename with
  `.` instead of `~`, bytes/SHA identical); `eblocker-coredns 0.9-12`
  amd64/arm64 (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3, static
  binaries with `localzones` markers, hardened unit/Unbound drop-in);
  `eblocker-network-tools 2.4.5` amd64/arm64; `eblocker-squid`/
  `eblocker-squid-common 7.8-1+eblocker4` amd64/arm64/all; 29 Debian
  Bookworm security backport packages including 14 OpenSSH packages
  `1:10.7p2-1+deb12u0.eblocker1` (0 old `10.6p2` packages; 15 other
  backports versions-equal to 4.6.9).
- **APT sync:** `EBLOCKER_GITHUB_RELEASE=v4.6.10 bash
  tools/apt-server/sync-github-releases.sh` from the clean main checkout on
  `89321ba0`; **attempt 1 succeeded** (`2026-12-30T16:54:45Z–16:55:07Z`,
  22 s, Exit 0; `sync needed: release tag changed ('v4.6.9' -> 'v4.6.10')`,
  no CDN/lock failure). State `/var/lib/eblocker-apt/sync/last-sync.json`:
  repository `shedowe19/eblocker`, schema 2, `tag=v4.6.10`,
  `requested_release=v4.6.10`, **42 assets with IDs/SHA-256 identical to
  GitHub REST**, **41 package entries**, `SHA256SUMS` asset ID `972879990`,
  hash `9f7c4ebe…`; previous tag `v4.6.9`. Source
  `/var/lib/eblocker-vm/debs` = 41 `.deb` + `SHA256SUMS`; pool
  `/var/lib/eblocker-apt/repo/pool/main` = 41 `.deb`; all 41 packages
  **byte-identical** to source, pool and `final-release-4.6.10`
  (`DEBS=41 MISMATCHES=0`). Old 4.6.9 app packages, CoreDNS `0.9-10`,
  OpenSSH `10.6p2` and old lists were replaced; 0 old packages/entries in
  source, pool and indexes. The 4.6.9 canonical set remained unchanged
  (42/42 files before/after). Source `SHA256SUMS` (SHA-256
  `71a40eb30b2fc0c6e6d105a5d438adc19f7adf0d33f97b3237b3d841dc5553d5`)
  contains the same 41 entries as the release asset in a different line
  order (sorted identical; both `sha256sum -c` 41/41 OK).
- **APT server container:** `eblocker-apt-server` was already `Up 9 hours
  (healthy)` (`nginx:alpine`, port `0.0.0.0:18090->80/tcp`); no recreate,
  repair or configuration change was needed.
- **APT metadata (`apt-checks.txt`: 505 Checks OK, 0 Failures):**
  `InRelease` 2,982 B SHA-256
  `f996d1e233dfcbcd5e0e59f748c71cd58eda6387c4b0194f3d2c47aa340f804e`;
  `Release` 2,100 B
  `8ff97109b13771aa5d885edc7609db823c1536d4fa34564f7119246286ba26f8`;
  `Release.gpg` 833 B
  `fc7d231f30d5e17d3f9f6d15b5cc8b0cd9a3b7e7e9782e69e34811cad7f764a8`;
  `Date: Wed, 30 Dec 2026 16:55:06 +0000`. `Packages` amd64 25,038 B
  `3b536ee1a0cd602e7bb6ef3f33ebc1ec9940e881f87462b541c3209084665fe8`;
  arm64 25,007 B
  `099fe555baffdb102f5902d3d98e674b0c20d5244c20e5e68ad2f98beb60ea98`;
  `Packages.gz` gunzip-consistent (amd64 8,001 B, arm64 7,992 B); **24
  stanzas per architecture** (7 `all` + 17 arch-specific; union 41 pool
  `.deb` files); 0 old entries. `gpgv` verifies `InRelease` and
  `Release.gpg`/`Release` (exit 0, key `28196AD226A85F18512B06D26C9CD2931A932182`);
  `eblocker-apt.gpg` SHA-256
  `69eb9810f994928662f01e0742385b40b53228c102f59c93ed4e585749d1fcaa`
  unchanged; 13 production key/source files unchanged.
- **TLS and install simulation:** LAN-CA (`https://10.0.17.138/eblocker`)
  and ZeroSSL (`https://apt-eblocker.clawsucht.eu/eblocker`, resolved to
  local edge) return HTTP 200, TLS `verify=0`, bytes identical to the
  local repo for all 5 files (`InRelease`, `Release`, `Packages`
  amd64/arm64, `eblocker-apt.gpg`); certificates unchanged (metadata
  only). Docker `debian:bookworm` with LAN CA/keyring: `apt-get update`
  exit 0; `apt-cache policy` candidates for all 12 checked target
  packages; install simulation exit 0 with `0 upgraded, 234 newly
  installed, 0 to remove and 0 not upgraded`; **24/24** harness checks
  true.
- **Verification/images:** final released packages verified live on VM106
  **285/285 PASS, 0 FAIL** + 20/20 read-only final check (8 version
  upgrades + 1 same-version Squid reinstall = 9 APT entries, 0
  new/removed, 3 reboots 24.2/24.2/24.0 s, final boot ID
  `792c118c-5e6a-4065-82d9-5e9402175b53`, 0 failed units, 10 core services
  `NRestarts=0`, CoreDNS live binary equal to release, no sshd/port 22;
  Upgrade/Baseline 21/21, Hardening/OpenSSH/Version-Hiding 34/34, DNS over
  TCP/53 + Localzones 22/22, network 57/57, UI 120/120 incl. E2E 22/22,
  cleanup/read-only 31/31; baseline 16/18/8/19/14/7, Corefile
  `0451fb70…fc9f` exact, 0 app/journal ERROR in final boot). Pi was not
  verified (off/not on site). **No new 4.6.10 VM/RPi images** (user
  decision): latest VM image remains 4.6.4, latest RPi image 4.6.8;
  `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7, `artifacts/SHA256SUMS`
  4 lines and context `SHA256SUMS` 4/4 unchanged; product images/context
  read-only checked and byte-identical before/after. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.10/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.

## Release v4.6.9 final / GitHub release sync — build 4.6.9.20261230072516 (2026-12-30, historical; superseded by v4.6.10/v4.6.11)

- **GitHub release `v4.6.9`:** annotated tag object
  `3b0a461b41d2d6dfa26bf3dd583ec2b26420fb06` dereferences to merge commit
  `8faeb36a115d472677273efdb96063d7ca20d82e` (`Merge branch 'release/4.6.9'
  into main`; parents `dd572fe5` + `9147994a`; `main` = `8faeb36a`, Main
  Verify run `52702492857` `completed/success` Attempt 1); GitHub Release
  ID `503581064`, title `eBlocker v4.6.9`, published 2026-12-30T07:36:28Z as
  *latest*, not draft/prerelease; **42 assets** = 41 `.deb` files +
  `SHA256SUMS` (4,686 B, SHA-256
  `a1bde57e8beb74ed4628340603dba520eb023832a8194236d6e39aa9c9d07c70`;
  `sha256sum -c` **41/41 OK**; total 248,211,496 B; notes 4,290 B). Built
  and published by the Actions-artifact `Release packages` workflow run
  `52702502351` (`completed/success`, 2026-12-30T07:23:13Z–07:36:31Z,
  Attempt 1, no rerun); all build/publish jobs green.
- **Canonical package set:** `/var/lib/eblocker-vm/final-release-4.6.9/`
  (42 assets: 41 `.deb` + `SHA256SUMS`; 41/41 OK). Packages:
  app/UI/baseconfig/certificate-validator **`4.6.9.20261230072516`**
  (`all`); `eblocker-lists 3.1.0~daily+20261230072917` (`all`; GitHub
  hosts the asset filename with `.` instead of `~`, bytes/SHA identical);
  `eblocker-coredns 0.9-10` amd64/arm64 (CoreDNS 1.15.0 / Go 1.27.5 /
  go-redis 9.6.3, static binaries with `localzones` markers);
  `eblocker-network-tools 2.4.5` amd64/arm64; `eblocker-squid`/
  `eblocker-squid-common 7.8-1+eblocker4` amd64/arm64/all; 29 Debian
  Bookworm security backport packages versions-equal to 4.6.8.
- **APT sync:** `EBLOCKER_GITHUB_RELEASE=v4.6.9 bash
  tools/apt-server/sync-github-releases.sh` from the clean main checkout on
  `8faeb36a`; **attempt 1 succeeded** (`2026-12-30T07:39:44Z–07:40:03Z`,
  19 s, Exit 0; `sync needed: release tag changed
  ('lists-20261230-045035' -> 'v4.6.9')`, no CDN/lock failure). State
  `/var/lib/eblocker-apt/sync/last-sync.json`: repository
  `shedowe19/eblocker`, schema 2, `tag=v4.6.9`, `requested_release=v4.6.9`,
  **42 assets with IDs/SHA-256 identical to GitHub REST**, **41 package
  entries**, `SHA256SUMS` asset ID `970186092`, hash `a1bde57e…`; previous
  tag `lists-20261230-045035`. Source `/var/lib/eblocker-vm/debs` = 41
  `.deb` + `SHA256SUMS`; pool `/var/lib/eblocker-apt/repo/pool/main` = 41
  `.deb`; all 41 packages **byte-identical** to source, pool and
  `final-release-4.6.9` (`DEBS=41 MISMATCHES=0`). Old 4.6.8 app packages,
  CoreDNS `0.9-9` and old lists were replaced; 0 old packages/entries in
  source, pool and indexes. The 4.6.8 canonical set remained unchanged
  (42/42 files before/after). Source `SHA256SUMS` (SHA-256
  `4c9a859219a145ef3ba62cc02bdef80ba3a0ab870ab0d5c3fbfdf9e50fed3db2`)
  contains the same 41 entries as the release asset in a different line
  order (sorted identical; both `sha256sum -c` 41/41 OK).
- **APT server container:** `eblocker-apt-server` had been stopped since
  2026-12-27 (exit 127) because its temporary read-only bind-mount source
  `/tmp/opencode/eblocker/tools/apt-server/nginx.conf` was gone. It was
  recreated non-destructively with the persistent `nginx.conf` path in the
  main checkout (same `nginx:alpine` image, port `0.0.0.0:18090->80`,
  restart `unless-stopped`, labels/healthcheck, read-only repo mount);
  no `publish.sh`, key, source, metadata or signature change. Container
  is healthy; the stopped legacy container
  `eblocker-apt-server-broken-20261230` was removed on user request on
  2026-12-30.
- **APT metadata (`apt-checks.txt`: 502 Checks OK, 0 Failures):**
  `InRelease` 2,982 B SHA-256
  `9cd0e4c2edd7baf5780f0371696705bea38a949588c4523f68750bed7756c77b`;
  `Release` 2,100 B
  `958a2dcd9bce2c3a73a5586eb4b1093ce5c6fe5c2369a086751eefbceaf576bf`;
  `Release.gpg` 833 B
  `b5ddfa3fc7a9c9d5d3ba95bbfbf8d54bc805ee2c7965d21349458a752040397c`;
  `Date: Wed, 30 Dec 2026 07:40:02 +0000`. `Packages` amd64 25,293 B
  `122495438300f2d50e848828fd084adfb5aab186f89cb41c1248453bf1b82668`;
  arm64 25,262 B
  `03d4e94e2e6601b6ac71dec1f9b9928ba22210312daff3745cd7ab48acb19361`;
  `Packages.gz` gunzip-consistent (amd64 8,055 B, arm64 8,029 B); **24
  stanzas per architecture** (7 `all` + 17 arch-specific; union 41 pool
  `.deb` files); 0 old entries. `gpgv` verifies `InRelease` and
  `Release.gpg`/`Release` (exit 0, key `28196AD226A85F18512B06D26C9CD2931A932182`);
  `eblocker-apt.gpg` SHA-256
  `69eb9810f994928662f01e0742385b40b53228c102f59c93ed4e585749d1fcaa`
  unchanged; 13 production key/source files unchanged.
- **TLS and install simulation:** LAN-CA (`https://10.0.17.138/eblocker`)
  and ZeroSSL (`https://apt-eblocker.clawsucht.eu/eblocker`, resolved to
  local edge) return HTTP 200, TLS `verify=0`, bytes identical to the
  local repo for all 5 files (`InRelease`, `Release`, `Packages`
  amd64/arm64, `eblocker-apt.gpg`); certificates unchanged (metadata
  only). Docker `debian:bookworm` with LAN CA/keyring: `apt-get update`
  exit 0; `apt-cache policy` candidates for all 12 checked target
  packages; install simulation exit 0 with `0 upgraded, 234 newly
  installed, 0 to remove and 0 not upgraded`; **24/24** harness checks
  true.
- **Verification/images:** final released packages verified live on VM106
  **245/245 PASS** + 15/15 read-only final check (6 upgrades, 2 reboots
  25.8/24.2 s, 0 failed units, core services `NRestarts=0`, CoreDNS live
  binary = release `626a69ee…8929` with `localzones`, QUIC UDP 3140, no
  sshd; regression 191/191, local DNS zones 54/54; baseline
  16/18/8/19/14/7). Pi was not verified (off/not on site). **No new 4.6.9
  VM/RPi images** (user decision): latest VM image remains 4.6.4, latest
  RPi image 4.6.8; `images/SHA256SUMS` 12/12, `rpi/SHA256SUMS` 7/7,
  `artifacts/SHA256SUMS` 4 lines and context `SHA256SUMS` 4/4 unchanged.
  Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.9/{prep,release-apt,vm106-final,docs-final}/REPORT.md`.

## Release v4.6.8 final / GitHub release sync — build 4.6.8.20261225021754 (2026-12-25, historical; superseded by v4.6.9)

- **GitHub release `v4.6.8`:** annotated tag object
  `038d8a593943d21390bcff25b053cde9c670aceb` dereferences to merge commit
  `6fa2bc9f2ce6449804311a856a87987f3e57c856` (`Merge branch 'release/4.6.8'
  into main`); GitHub Release ID `496842622`, title `eBlocker v4.6.8`,
  published 2026-12-25T02:26:13Z as *latest*, not a draft/prerelease;
  42 assets = 41 `.deb` files + `SHA256SUMS` (4,684 B, SHA-256
  `9a77a219c8e3a6b96320faf65503f7308e4177fb22c3069ec1726df645d4b6c9`;
  `sha256sum -c` **41/41 OK**; 42 assets total 247,549,044 B). Built and
  published by the Actions-artifact `Release packages` workflow run
  `51707922564` (`completed/success`, 2026-12-25T02:15:54Z–02:26:18Z,
  Attempt 1); release notes were set on the existing release
  (`eBlockerOS 4.6.8 – Shedowe Edition`, Full Changelog
  `v4.6.7...v4.6.8`, link `v4.6.8`, 3,618 B) without changing asset count,
  IDs, sizes or digests. Details: [docs/GITHUB_ACTIONS.md](GITHUB_ACTIONS.md)
  and `/var/lib/eblocker-vm/evidence/4.6.8/release-apt/REPORT.md`.
- **Canonical package set:** `/var/lib/eblocker-vm/final-release-4.6.8/`
  (42 assets: 41 `.deb` + `SHA256SUMS`; 41/41 OK). Packages: app/UI/
  baseconfig/certificate-validator **`4.6.8.20261225021754`** (`all`);
  `eblocker-lists 3.1.0~daily+20261225022134` (`all`; GitHub hosts the
  asset filename with `.` instead of `~`, bytes/SHA identical);
  `eblocker-coredns 0.9-9` amd64/arm64 rebuilt by the workflow (CoreDNS
  1.15.0 / Go 1.27.5 / go-redis 9.6.3); `eblocker-network-tools 2.4.5`
  amd64/arm64; `eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker4`
  amd64/arm64/all; 29 Debian Bookworm security backport packages
  versions-equal to 4.6.7/4.6.6 and byte-identical to 4.6.4.
- **APT sync:** `EBLOCKER_GITHUB_RELEASE=v4.6.8 bash
  tools/apt-server/sync-github-releases.sh` from the clean main checkout on
  `6fa2bc9f`. Attempt 1 (02:27:50–02:30:25 UTC) hit a GitHub CDN trickle
  timeout on `libunbound8` arm64 before writing (4.6.7 state intact); the
  periodic `*/15` cron sync completed `v4.6.8` at 02:31:51Z with default
  `release=latest`, and attempt 2 confirmed `already up to date`. For the
  explicit `tag/requested=v4.6.8` state, attempt 3 (02:32:15–02:32:46 UTC,
  Exit 0) ran a fresh full publish with `EBLOCKER_GITHUB_RELEASE=v4.6.8`
  and wrote `tag=v4.6.8`, `requested_release=v4.6.8`. State
  `/var/lib/eblocker-apt/sync/last-sync.json`: repository
  `shedowe19/eblocker`, schema 2, **42 assets with IDs/SHA-256 identical to
  GitHub REST**, **41 package entries**, `SHA256SUMS` asset ID `938030352`,
  hash `9a77a2…`; previous tag `v4.6.7`. Source
  `/var/lib/eblocker-vm/debs` = 41 `.deb` + `SHA256SUMS`; pool
  `/var/lib/eblocker-apt/repo/pool/main` = 41 `.deb`; all 41 packages
  **byte-identical** to source, pool and `final-release-4.6.8`
  (`DEBS=41 MISMATCHES=0`). Old 4.6.7 app packages and lists
  `20261225004323` were replaced; 0 old 4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/
  4.6.2/`0.9-8`/`0.9-7`/`eblocker3`/old-lists entries in source, pool and
  indexes. Source `SHA256SUMS` (SHA-256
  `a1e4a1ce99ff77ca732cb9ee1dafe59689469d2d04ed590c785aba33468a4319`)
  contains the same 41 entries as the release asset in a different line
  order; sorted identical, both `sha256sum -c` 41/41 OK; `final-release-4.6.7`
  unchanged (42/42 files).
- **APT metadata (`apt-checks.txt`: 502 Checks OK, 0 Failures):**
  `InRelease` 2,982 B SHA-256
  `16ddd1ed2d184e237c684ebab97fa9d4f59d72f455f70973e48983b478373321`;
  `Release` 2,100 B
  `e02fcad6b03b6d282aee20ccd6c8bbfef897c921f529956d105526770d4af09b`;
  `Release.gpg` 833 B
  `0c9de94c0bf204ff725cfe63985c3202e3922be117237aec448b3ed79d97a0a3`;
  `Date: Fri, 25 Dec 2026 02:32:45 +0000`. `Packages` amd64 25,291 B
  `7aca4d56552b02ba946390a34d5b50ef098d3256c24ca8ae5ac282c86aef0164`;
  arm64 25,260 B
  `275c3b74dfe1919d33c9b1b2124537eecc6522ac813cf0d0e61ea1f139b3afd1`;
  `Packages.gz` gunzip-consistent (amd64 8,050 B `734e4cd6…`, arm64 8,031 B
  `6e42f678…`); MD5/SHA1/SHA256/SHA512 and sizes verified in
  `InRelease`/`Release`. **24 stanzas per architecture** (7 `all` + 17
  arch-specific; 41 unique pool `.deb` files in the union); every pool
  `SHA256`/`Size` matches `Packages` and the manifest; expected versions
  complete (app `4.6.8.20261225021754`, CoreDNS `0.9-9`, Squid/-common
  `7.8-1+eblocker4`, lists `3.1.0~daily+20261225022134`, network-tools
  `2.4.5`, Unbound/Tor/OpenSSH backports with OpenSSH epoch); 0 old entries.
  `gpgv` verifies `InRelease` and `Release.gpg`/`Release` (exit 0, key
  `28196AD226A85F18512B06D26C9CD2931A932182`); `eblocker-apt.gpg` SHA-256
  `69eb9810f994928662f01e0742385b40b53228c102f59c93ed4e585749d1fcaa`
  unchanged; production keys/sources (13 files) unchanged.
- **TLS and install simulation:** `https://10.0.17.138/eblocker` (LAN CA)
  and `https://apt-eblocker.clawsucht.eu/eblocker` (ZeroSSL, SNI/Host
  resolved to local edge `10.0.17.138`) return HTTP 200, TLS `verify=0` and
  bytes identical to the local repository for `InRelease`, `Release`,
  `Packages` amd64/arm64 and `eblocker-apt.gpg`; certificates unchanged
  (LAN `CN=10.0.17.138`, ZeroSSL `CN=*.clawsucht.eu`). In a disposable
  `debian:bookworm` (12.15) container with LAN CA/keyring (emptied dpkg
  status), `apt-get update` exits 0 and `apt-get -s install
  --no-install-recommends eblocker-baseconfig eblocker-lists openssh-server`
  exits 0 with `0 upgraded, 234 newly installed, 0 to remove and 0 not
  upgraded`; selected app `4.6.8.20261225021754`, CoreDNS `0.9-9`,
  Squid/-common `7.8-1+eblocker4`, lists `3.1.0~daily+20261225022134`,
  network-tools `2.4.5`, Unbound `1.26.3-0+deb12u0.eblocker1`, Tor
  `0.4.9.18-1+deb12u0.eblocker1`, openssh-server
  `1:10.6p2-1+deb12u0.eblocker1`; `apt-cache policy` confirmed candidates
  for all 12 checked target packages.
- **Deviations/notes:** (1) attempt 1 CDN timeout/cron handover/explicit
  attempt 3 as above, all 41 `.deb` byte-identical; (2) source/release
  `SHA256SUMS` line order differs (same entries, both 41/41 OK); (3) GitHub
  `~`→`.` lists filename normalization with canonical `~` in APT/source/
  manifest; (4) CoreDNS/Squid versions unchanged (CoreDNS 0.9-9 rebuilt
  binary; Squid 7.8-1+eblocker4 unchanged); (5) no secrets/tokens in
  evidence/logs (`SECRET_MATCHES=0`). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.8/release-apt/REPORT.md`.
  Live verification 4.6.8: VM106 42/42, Pi 304/304, RPi image 556/0;
  **no 4.6.8 VM image built** (user deferred; VM image remains 4.6.4).

## Release v4.6.7 final / GitHub release sync — build 4.6.7.20261225003923 (2026-12-25, historical)

- **GitHub release `v4.6.7`:** annotated tag object
  `646449750b1a80c45810b2a658519f54e32e78b8` dereferences to merge commit
  `cc1e60f3c3260fa8bfd08d4a9cf35c043b4239ad` (`Merge branch 'release/4.6.7'
  into main`); GitHub Release ID `496773484`, title `eBlocker v4.6.7`,
  published 2026-12-25T00:48:18Z as *latest*, not a draft/prerelease;
  42 assets = 41 `.deb` files + `SHA256SUMS` (4,684 B, SHA-256
  `9ab47e57d0daa817dcf4bf530b1397a8e7773a47f98bb7523648c4b13f847bd5`;
  `sha256sum -c` **41/41 OK**; 42 assets total 247,540,482 B). The release
  was built/published by the Actions-artifact `Release packages` workflow
  run `51695314761` (`completed/success`, 2026-12-25T00:37:49Z–00:48:22Z);
  release notes were set on the existing release (`eBlockerOS 4.6.7 –
  Shedowe Edition`, Full Changelog `v4.6.6...v4.6.7`, link `v4.6.7`)
  without changing asset count, IDs, sizes or digests. Details:
  [docs/GITHUB_ACTIONS.md](GITHUB_ACTIONS.md) and
  `/var/lib/eblocker-vm/evidence/4.6.7/release-apt/REPORT.md`.
- **Canonical package set:** `/var/lib/eblocker-vm/final-release-4.6.7/`
  (42 assets: 41 `.deb` + `SHA256SUMS`; 41/41 OK). Packages: app/UI/
  baseconfig/certificate-validator **`4.6.7.20261225003923`** (`all`);
  `eblocker-lists 3.1.0~daily+20261225004323` (`all`; GitHub hosts the
  asset filename with `.` instead of `~`, bytes/SHA identical);
  `eblocker-coredns 0.9-9` amd64/arm64 rebuilt by the workflow (CoreDNS
  1.15.0 / Go 1.27.5 / go-redis 9.6.3); `eblocker-network-tools 2.4.5`
  amd64/arm64; `eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker4`
  amd64/arm64/all; 29 Debian Bookworm security backport packages
  versions-equal to 4.6.6 and 4.6.5.
- **APT sync:** `EBLOCKER_GITHUB_RELEASE=v4.6.7 bash
  tools/apt-server/sync-github-releases.sh` completed on attempt 1 (sync
  state `tag=v4.6.7`, 42 assets, 41 package entries, 0 old 4.6.6 entries);
  source/pool/API 41/41 byte-identical to `final-release-4.6.7`; **502 APT
  checks OK, 0 failures**, 24 stanzas per architecture; `gpgv` and LAN-CA/
  ZeroSSL TLS endpoints PASS; production keys/sources unchanged. VM106
  final passed 42/43 (the single FAIL was the quoted `missing_content_type`
  ACL, fixed by PR #50 in 4.6.8; mandatory EICAR cases and QUIC 12/12
  passed), RPi 4 live passed 289/289 + E2E 20/1/0; no 4.6.7 VM or RPi image
  was built. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.7/{prep,release-apt,vm106-final,rpi-final,download-gating,controlbar-details}/REPORT.md`.

## Release v4.6.6 final / GitHub release sync — build 4.6.6.20261224231230 (2026-12-25, historical; superseded by v4.6.7)

- **GitHub release `v4.6.6`:** annotated tag object
  `7c60b09aa65bc493c5da241c2e7576794a621406` dereferences to merge commit
  `d23a77b721b39b45499a2e71215e90e8dc720573` (`Merge branch 'release/4.6.6'
  into main`); GitHub Release ID `496713417`, title `eBlocker v4.6.6`,
  published 2026-12-24T23:22:35Z as *latest*, not a draft/prerelease;
  42 assets = 41 `.deb` files + `SHA256SUMS` (4,684 B, SHA-256
  `391c960b39a52604eac25685f4db859328c2ad0ad856d774eb502b10f464fc44`;
  `sha256sum -c` **41/41 OK**; 42 assets total 247,528,428 B). The release
  was built/published by the Actions-artifact `Release packages` workflow
  run `51684008394` (`completed/success`, 2026-12-24T23:10:29Z–23:22:40Z);
  release notes were set on the existing release
  (`eBlockerOS 4.6.6 – Shedowe Edition`, Full Changelog
  `v4.6.5...v4.6.6`, link `v4.6.6`) without changing asset count, IDs,
  sizes or digests. Details:
  [docs/GITHUB_ACTIONS.md](GITHUB_ACTIONS.md) and
  `/var/lib/eblocker-vm/evidence/4.6.6/release-apt/REPORT.md`.
- **Canonical package set:** `/var/lib/eblocker-vm/final-release-4.6.6/`
  (42 assets: 41 `.deb` + `SHA256SUMS`; 41/41 OK). Packages: app/UI/
  baseconfig/certificate-validator **`4.6.6.20261224231230`** (`all`);
  `eblocker-lists 3.1.0~daily+20261224231603` (`all`; GitHub hosts the
  asset filename with `.` instead of `~`, bytes/SHA identical);
  `eblocker-coredns 0.9-9` amd64/arm64 rebuilt by the workflow (CoreDNS
  1.15.0 / Go 1.27.5 / go-redis 9.6.3); `eblocker-network-tools 2.4.5`
  amd64/arm64; `eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker4`
  amd64/arm64/all; 29 Debian Bookworm security backport packages
  versions-equal to 4.6.5 and 4.6.4.
- **APT sync:** `EBLOCKER_GITHUB_RELEASE=v4.6.6 bash
  tools/apt-server/sync-github-releases.sh` completed (attempts 1 and 2 hit
  GitHub-CDN trickle timeouts that left the 4.6.5 state intact; the active
  periodic cron sync of the same script completed v4.6.6 and attempt 3
  confirmed `already up to date`); sync state `tag=v4.6.6`, 42 assets, 41
  package entries; source/pool/API 41/41 byte-identical to
  `final-release-4.6.6`; **502 APT checks OK, 0 failures**, 24 stanzas per
  architecture, 0 old 4.6.5 entries; `gpgv` and LAN-CA/ZeroSSL TLS
  endpoints PASS; production keys/sources unchanged. The 4.6.6 release
  contains PR #46 (WebSocket/WebTransport handshake through real eBlocker
  ICAP fixed in `eblocker-icapserver` + `eblocker-quic-proxy`), verified by
  JUnit 5/Go tests and a temporary VM106 live swap with baseline restored;
  no 4.6.6 VM or RPi image was built. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.6/{prep,release-apt,quic-ws-fix}/REPORT.md`.

## Release v4.6.5 final / GitHub release sync — build 4.6.5.20261224213254 (2026-12-24, historical; superseded by v4.6.6)

- **GitHub release `v4.6.5`:** annotated tag object
  `82b8e23b614f7fba176935f19e9efa11bceb8d21` dereferences to merge commit
  `1c568fda9584b6efa29029be4783542ee7a458be` (`Merge branch 'release/4.6.5'
  into main`); GitHub Release ID `496638353`, title `eBlocker v4.6.5`,
  published 2026-12-24T21:43:09Z as *latest*, not a draft/prerelease;
  42 assets = 41 `.deb` files + `SHA256SUMS` (4,684 B, SHA-256
  `29d56cf2b48c12774f9bd23e880c2c1337b67c80617e7cbdddb4fba2e121215f`;
  `sha256sum -c` **41/41 OK**; 42 assets total 247,544,880 B). The release
  was built/published by the Actions-artifact `Release packages` workflow
  run `51670489970` (`completed/success`, 2026-12-24T21:31:06Z–21:43:12Z);
  release notes were set on the existing release
  (`eBlockerOS 4.6.5 – Shedowe Edition`, Full Changelog
  `v4.6.4...v4.6.5`, link `v4.6.5`) without changing asset count, IDs,
  sizes or digests. Details:
  [docs/GITHUB_ACTIONS.md](GITHUB_ACTIONS.md) and
  `/var/lib/eblocker-vm/evidence/4.6.5/release-apt/REPORT.md`.
- **Canonical package set:** `/var/lib/eblocker-vm/final-release-4.6.5/`
  (42 assets: 41 `.deb` + `SHA256SUMS`; 41/41 OK). Packages: app/UI/
  baseconfig/certificate-validator **`4.6.5.20261224213254`** (`all`);
  `eblocker-lists 3.1.0~daily+20261224213613` (`all`; GitHub hosts the
  asset filename with `.` instead of `~`, bytes/SHA identical);
  `eblocker-coredns 0.9-9` amd64/arm64 rebuilt by the workflow (CoreDNS
  1.15.0 / Go 1.27.5 / go-redis 9.6.3); `eblocker-network-tools 2.4.5`
  amd64/arm64; `eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker4`
  amd64/arm64/all; 29 Debian Bookworm security backport packages
  versions-equal to 4.6.4 and 4.6.3.
- **APT sync:** `EBLOCKER_GITHUB_RELEASE=v4.6.5 bash
  tools/apt-server/sync-github-releases.sh` completed (attempt 3 after two
  GitHub-CDN stall aborts that left the 4.6.4 state intact); sync state
  `tag=v4.6.5`, 42 assets, 41 package entries; source/pool/API 41/41
  byte-identical to `final-release-4.6.5`; **502 APT checks OK, 0
  failures**, 24 stanzas per architecture, 0 old 4.6.4 entries; `gpgv` and
  LAN-CA/ZeroSSL TLS endpoints PASS; production keys/sources unchanged.
  Evidence: `/var/lib/eblocker-vm/evidence/4.6.5/release-apt/REPORT.md`.
- **Live verification:** VM106 updated from 4.6.4 to 4.6.5 (7 upgrades;
  app `4.6.5.20261224213254`, lists `20261224213613`, Squid/-common
  `7.8-1+eblocker4`), **46/47 checks PASS** — the one FAIL was the live
  WebSocket tunnel closing after the accepted handshake, fixed by PR #46 in
  4.6.6; Pi 4 live update **267/267 PASS** + E2E 20/1/0. No 4.6.5 VM or
  RPi images were built. Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.5/{vm106-final,rpi-final}/REPORT.md`.

## Release v4.6.4 final / GitHub release sync — build 4.6.4.20261224160745 (2026-12-24, historical; superseded by v4.6.5)

- **GitHub release `v4.6.4`:** annotated tag object
  `c1badf71a7c58129cc1c4e9b16db003fd16e8d04` dereferences to commit
  `5cbb403aab61b44d3ce02fd26c7995643e10e49e` (`Merge branch 'release/4.6.4'
  into main`; `main` at `5cbb403a`); GitHub Release ID `496343035`, title
  `eBlocker v4.6.4`, published 2026-12-24T16:18:40Z as *latest*, not a
  draft/prerelease; 42 assets = 41 `.deb` files + `SHA256SUMS` (4,684 B,
  SHA-256
  `ce57a8f2cb4e7087c08e0aa45e04b3de7439c78bf60d254c4df5a01b51b7811f`;
  `sha256sum -c` **41/41 OK**; 42 assets total 245,944,280 B). The release
  was built/published by the Actions-artifact `Release packages` workflow
  run `51621167443` (`completed/success`, 2026-12-24T16:06:07Z–16:18:45Z);
  release notes were set on the existing release
  (`eBlockerOS 4.6.4 – Shedowe Edition`, Full Changelog
  `v4.6.3...v4.6.4`, link `v4.6.4`, body 2,558 B) without changing asset
  count, IDs, sizes or digests. Details:
  [docs/GITHUB_ACTIONS.md](GITHUB_ACTIONS.md) and
  `/var/lib/eblocker-vm/evidence/4.6.4/release-apt/REPORT.md`.
- **Canonical package set:** `/var/lib/eblocker-vm/final-release-4.6.4/`
  (42 assets: 41 `.deb` + `SHA256SUMS`; 41/41 OK). Packages: app/UI/
  baseconfig/certificate-validator **`4.6.4.20261224160745`** (`all`);
  `eblocker-lists 3.1.0~daily+20261224161043` (`all`; GitHub hosts the
  asset filename as `eblocker-lists_3.1.0.daily+20261224161043_all.deb`
  because of `~` normalization, bytes/SHA identical); `eblocker-coredns`
  **`0.9-9`** amd64/arm64 rebuilt by the workflow (CoreDNS 1.15.0 / Go
  1.27.5 / go-redis 9.6.3); `eblocker-network-tools 2.4.5` amd64/arm64
  (byte-identical to 4.6.3 and 4.6.2); `eblocker-squid`/
  `eblocker-squid-common 7.8-1+eblocker3` amd64/arm64/all; 29 Debian
  Bookworm security backport packages: Unbound
  `1.26.3-0+deb12u0.eblocker1` (6 pairs), Tor
  `0.4.9.18-1+deb12u0.eblocker1` (`tor` amd64/arm64, `tor-geoipdb` all) and
  OpenSSH `1:10.6p2-1+deb12u0.eblocker1` (epoch in control `Version`,
  omitted in Debian filenames). `41/41` package metadata
  `Package`/`Version`/`Architecture` match expectations (`package-metadata.tsv`,
  `package-inspection.log`). All 29 backport versions equal 4.6.3 and 4.6.2;
  29/29 are byte-identical to 4.6.3 and 24/29 byte-identical to 4.6.2;
  CoreDNS `0.9-9` and Squid `7.8-1+eblocker3` are newly built; network-tools
  `2.4.5` is byte-identical to 4.6.3/4.6.2.
- **APT sync:** `EBLOCKER_GITHUB_RELEASE=v4.6.4 bash
  tools/apt-server/sync-github-releases.sh` from the clean main checkout on
  `5cbb403a` (`repo-clean-before-sync.txt`). Attempt 1
  (16:19:43–16:20:08 UTC) exited 0 with no retries/CDN stalls
  (`sync complete: release v4.6.4 processed`). Sync state
  `/var/lib/eblocker-apt/sync/last-sync.json`: `repository=shedowe19/eblocker`,
  `tag=v4.6.4`, `requested_release=v4.6.4`, schema 2, **42 assets with
  IDs/SHA-256 identical to GitHub REST**, **41 package entries**,
  `SHA256SUMS` asset ID `935491928`, hash `ce57a8…`; previous tag `v4.6.3`.
  Source `/var/lib/eblocker-vm/debs` = 41 `.deb` + `SHA256SUMS`; pool
  `/var/lib/eblocker-apt/repo/pool/main` = 41 `.deb`; all 41 packages
  **byte-identical** to source, pool and `final-release-4.6.4`
  (`DEBS=41 MISMATCHES=0`). Old 4.6.3 app packages, lists
  `20261224050524`, CoreDNS `0.9-8` and Squid/-common `7.8-1+eblocker2`
  were replaced/removed (0 old 4.6.3/4.6.2/`0.9-8`/`0.9-7`/`eblocker2`/
  old-lists entries in source, pool and indexes; pool 41 unique files).
  Source `SHA256SUMS` (SHA-256
  `2c3d2a706d8f31a9a7af84e18a146800801fa90d26298d464a411d7e921301e7`)
  contains the same 41 entries as the release asset in a different line
  order (`LC_ALL=C` vs runner locale); sorted both are identical and both
  pass `sha256sum -c` 41/41 OK.
- **APT metadata (`apt-checks.txt`: 553 Checks OK, 0 Failures):**
  `InRelease` 2,982 B SHA-256
  `0944bcb94061daf1ac3c0d005a61c5962ad3b782a9a5475c189df2a7bc38e295`;
  `Release` 2,100 B
  `ec16ca3237928de15bd930ce35c9124683a2de6d6ed8668781ea30c82b014fa1`;
  `Release.gpg` 833 B
  `b77664507279435924bbafcb67eff811119f5cc936b8c9018fe762abbd5dc11c`;
  `Date: Thu, 24 Dec 2026 16:20:08 +0000`. `Packages` amd64 25,291 B
  `c6fa152fa48c96d0e63e9439de075638b8ec0adff4597d711d727d7ab768e34c`;
  arm64 25,260 B
  `ed0d57bd3b96bda87783d4ec2f109dce4886226874b2d4c60e6ad329655d90d5`;
  `Packages.gz` gunzip-consistent (amd64 8,055 B `eaebe4b7…`, arm64 8,029 B
  `21a6812b…`); MD5/SHA1/SHA256/SHA512 and sizes verified in
  `InRelease`/`Release`. **24 stanzas per architecture** (7 `all` + 17
  arch-specific; 41 unique pool `.deb` files in the union); every pool
  `SHA256`/`Size` matches `Packages` and the manifest; expected versions
  complete (app `4.6.4.20261224160745`, CoreDNS `0.9-9`, Squid/-common
  `7.8-1+eblocker3`, lists `3.1.0~daily+20261224161043`, network-tools
  `2.4.5`, Unbound/Tor/OpenSSH backports with OpenSSH epoch); 0 old 4.6.3/
  4.6.2 entries. `gpgv` verifies `InRelease` and `Release.gpg`/`Release`
  (exit 0, key `28196AD226A85F18512B06D26C9CD2931A932182`); `eblocker-apt.gpg`
  SHA-256
  `69eb9810f994928662f01e0742385b40b53228c102f59c93ed4e585749d1fcaa`
  unchanged.
- **TLS and install simulation:** `https://10.0.17.138/eblocker` (LAN CA)
  and `https://apt-eblocker.clawsucht.eu/eblocker` (ZeroSSL, SNI/Host
  resolved to local edge `10.0.17.138`) return HTTP 200, TLS `verify=0` and
  bytes identical to the local repository for `InRelease`, `Release`,
  `Packages` amd64/arm64 and `eblocker-apt.gpg`; certificates unchanged
  (LAN `CN=10.0.17.138`, ZeroSSL `CN=*.clawsucht.eu`). In a disposable
  `debian:bookworm` (12.15) container with LAN CA/keyring, `apt-get update`
  exits 0 and `apt-get -s install --no-install-recommends eblocker-baseconfig
  eblocker-lists openssh-server` exits 0 with `0 upgraded, 234 newly
  installed, 0 to remove and 0 not upgraded` (empty dpkg status; selected
  app `4.6.4.20261224160745`, CoreDNS `0.9-9`, Squid/-common
  `7.8-1+eblocker3`, lists `3.1.0~daily+20261224161043`, network-tools
  `2.4.5`, Unbound `1.26.3-0+deb12u0.eblocker1`, Tor
  `0.4.9.18-1+deb12u0.eblocker1`, openssh-server
  `1:10.6p2-1+deb12u0.eblocker1`); `apt-cache policy` confirmed the eBlocker
  repo candidate for all 12 checked target packages.
- **Deviations/notes:** (1) source/release `SHA256SUMS` line order differs
  (same entries, both 41/41 OK); (2) GitHub `~`→`.` lists filename
  normalization with canonical `~` in APT/source/manifest; (3) 29/29
  backports byte-identical to 4.6.3 (24/29 to 4.6.2), CoreDNS/Squid new
  builds; (4) no secrets/tokens in evidence/logs (`SECRET_MATCHES=0`).
  Evidence: `/var/lib/eblocker-vm/evidence/4.6.4/release-apt/REPORT.md`.

## Release v4.6.3 final / GitHub release sync — build 4.6.3.20261224050112 (2026-12-24, historical)

- **GitHub release `v4.6.3`:** annotated tag object
  `52c7404f86a3115a9bf8ba8935381ab445b5c740` dereferences to commit
  `1631feed02668114c978ae0c7b1d4a39ec864368` (`Merge branch 'release/4.6.3'
  into main`; `main` at `1631feed`); GitHub Release ID `495652027`, title
  `eBlocker v4.6.3`, published 2026-12-24T05:10:46Z as *latest*, not a
  draft/prerelease; 42 assets = 41 `.deb` files + `SHA256SUMS` (4,684 B,
  SHA-256
  `72e35abccce1a7a082269f872460d8a2249ca33feaeaf6601a1888e5ebfb8efa`;
  `sha256sum -c` **41/41 OK**; 42 assets total 245,848,876 B). The release
  was built/published by the Actions-artifact `Release packages` workflow
  run `51513654821` (`completed/success`); release notes were set on the
  existing release (`gh release edit v4.6.3 --notes-file release-notes.md`)
  without changing asset count, IDs, sizes or digests. Details:
  [docs/GITHUB_ACTIONS.md](GITHUB_ACTIONS.md) and
  `/var/lib/eblocker-vm/evidence/4.6.3/release-apt/REPORT.md`.
- **Canonical package set:** `/var/lib/eblocker-vm/final-release-4.6.3/`
  (42 assets: 41 `.deb` + `SHA256SUMS`; 41/41 OK). Packages: app/UI/
  baseconfig/certificate-validator **`4.6.3.20261224050112`** (`all`);
  `eblocker-lists 3.1.0~daily+20261224050524` (`all`; GitHub hosts the
  asset filename as `eblocker-lists_3.1.0.daily+20261224050524_all.deb`
  because of `~` normalization, bytes/SHA identical); `eblocker-coredns`
  **`0.9-8`** amd64/arm64 rebuilt by the workflow (CoreDNS 1.15.0 / Go
  1.27.5); `eblocker-network-tools 2.4.5` amd64/arm64; `eblocker-squid`/
  `eblocker-squid-common 7.8-1+eblocker2` amd64/arm64/all; 29 Debian
  Bookworm security backport packages: Unbound
  `1.26.3-0+deb12u0.eblocker1` (6 pairs), Tor
  `0.4.9.18-1+deb12u0.eblocker1` (`tor` amd64/arm64, `tor-geoipdb` all) and
  OpenSSH `1:10.6p2-1+deb12u0.eblocker1` (epoch in control `Version`,
  omitted in Debian filenames). `41/41` package metadata
  `Package`/`Version`/`Architecture` match expectations (`package-metadata.tsv`,
  `package-inspection.log`). 24/29 backports are byte-identical to 4.6.2;
  5/29 were rebuilt by the workflow at the same version with new hashes
  (`tor` amd64/arm64, `tor-geoipdb`, `openssh-tests` amd64/arm64). CoreDNS
  `0.9-8` (amd64 7,091,642 B vs 4.6.2 6,503,020 B) and Squid
  `7.8-1+eblocker2` (amd64 2,981,472 B vs 2,978,760 B) were rebuilt at the
  same version; `eblocker-network-tools 2.4.5` is byte-identical to 4.6.2.
- **APT sync:** manual sync with
  `EBLOCKER_GITHUB_RELEASE=v4.6.3 bash tools/apt-server/sync-github-releases.sh`
  from the main checkout on `1631feed` (worktree clean before/after). The
  05:15 UTC cron run and manual attempts 1 and 2 aborted on GitHub-CDN stalls
  (`curl (28) Operation too slow`, <1024 B/s for 20 s) before any write;
  attempt 3 (05:24:53–05:25:14 UTC) exited 0 (`sync complete: release v4.6.3
  processed`). Sync state `/var/lib/eblocker-apt/sync/last-sync.json`:
  `repository=shedowe19/eblocker`, `tag=v4.6.3`, `requested_release=v4.6.3`,
  schema 2, **42 assets with IDs/SHA-256 identical to GitHub REST**, **41
  package entries**, `SHA256SUMS` asset ID `932482346`, hash `72e35a…`;
  previous tag `lists-20261224-044652` (the daily lists release with lists
  `20261224044516` was replaced by the complete 4.6.3 set including lists
  `20261224050524`). Source `/var/lib/eblocker-vm/debs` = 41 `.deb` +
  `SHA256SUMS`; pool `/var/lib/eblocker-apt/repo/pool/main` = 41 `.deb`;
  all 41 packages **byte-identical** to source, pool and
  `final-release-4.6.3` (`DEBS=41 MISMATCHES=0`, direct byte comparisons).
  Old 4.6.2 app packages and lists `20261224044516` were replaced/removed
  (5 package names replaced, 0 old 4.6.2/old-lists entries; pool 41 unique
  files). Source `SHA256SUMS` (SHA-256
  `7105759f6f3a8aa2191ab4249bdb41f6e209a963988953f92ec0618371479838`)
  contains the same 41 entries as the release asset in a different line
  order (`LC_ALL=C` vs runner locale); sorted both are identical and both
  pass `sha256sum -c` 41/41 OK.
- **APT metadata (`apt-checks.txt`: 614 Checks OK, 0 Failures):**
  `InRelease` 2,982 B SHA-256
  `d601e05ffe8c35ed497dcba086d9b2378139136f602dc16ad2d76bd96140e4a1`;
  `Release` 2,100 B
  `8805007ef74edb652e3d1aa44242ae4e1c2df3af06b239c64c6c2ceb9adcb1af`;
  `Release.gpg` 833 B
  `63c2c0720e6108cc7e1d52dceea7dec423f2c53a3ec64886ffb2c83afd5509b8`;
  `Date: Thu, 24 Dec 2026 05:25:14 +0000` (newly signed). `Packages`
  amd64 25,291 B
  `dc0cf1516938c16bccb58c5dd2904b108039bcee19199b1f5bd37c69cf7d13e4`;
  arm64 25,260 B
  `a3d9d70bb22309fd63046b7183770c3b16e6bd61b96f4526d6ddeaed6236c927`;
  `Packages.gz` gunzip-consistent (amd64 8,046 B `75da6d2a…`, arm64 8,030 B
  `9857ded4…`); MD5/SHA1/SHA256/SHA512 and sizes verified in
  `InRelease`/`Release`. **24 stanzas per architecture** (7 `all` + 17
  arch-specific; 41 unique pool `.deb` files in the union); every pool
  `SHA256`/`Size` matches `Packages` and the manifest; expected versions
  complete (app `4.6.3.20261224050112`, CoreDNS `0.9-8`, Squid/-common
  `7.8-1+eblocker2`, lists `3.1.0~daily+20261224050524`, network-tools
  `2.4.5`, Unbound/Tor/OpenSSH backports with OpenSSH epoch); 0 old
  4.6.2/4.6.1/`daily+20261224044516`/`0.9-7` entries. `gpgv` verifies
  `InRelease` and `Release.gpg`/`Release` (exit 0, key
  `28196AD226A85F18512B06D26C9CD2931A932182`); `eblocker-apt.gpg` SHA-256
  `69eb9810f994928662f01e0742385b40b53228c102f59c93ed4e585749d1fcaa`
  unchanged.
- **TLS and install simulation:** `https://10.0.17.138/eblocker` (LAN CA)
  and `https://apt-eblocker.clawsucht.eu/eblocker` (ZeroSSL, SNI/Host
  resolved to local edge `10.0.17.138`) return HTTP 200, TLS `verify=0` and
  bytes identical to the local repository for `InRelease`, `Release`,
  `Packages` amd64/arm64 and `eblocker-apt.gpg`; certificates unchanged
  (LAN `CN=10.0.17.138`, ZeroSSL `CN=*.clawsucht.eu`). In a disposable
  `debian:bookworm` (12.15, apt 2.6.2) container, `apt-get update` exits 0
  and `apt-get -s install --no-install-recommends eblocker-baseconfig
  eblocker-lists openssh-server` exits 0 with `0 upgraded, 234 newly
  installed, 0 to remove and 0 not upgraded` (empty dpkg status; selected
  app `4.6.3.20261224050112`, CoreDNS `0.9-8`, Squid/-common
  `7.8-1+eblocker2`, lists `3.1.0~daily+20261224050524`, network-tools
  `2.4.5`, Unbound `1.26.3-0+deb12u0.eblocker1`, Tor
  `0.4.9.18-1+deb12u0.eblocker1`, openssh-common/-sftp-server/-server
  `1:10.6p2-1+deb12u0.eblocker1`); `apt-cache policy` confirmed the
  eBlocker repo candidate for all 12 checked target packages.
- **Deviations/notes:** (1) source/release `SHA256SUMS` line order differs
  (same entries, both 41/41 OK); (2) GitHub `~`→`.` lists filename
  normalization with canonical `~` in APT/source/manifest; (3) CDN stalls
  required three download attempts (all aborts before writes); (4) 5/29
  backports, CoreDNS and Squid rebuilt at the same version (new
  hashes/sizes), network-tools byte-identical; (5) no secrets/tokens in
  evidence/logs (`SECRET_MATCHES=0`). Evidence:
  `/var/lib/eblocker-vm/evidence/4.6.3/release-apt/REPORT.md`.

## Release v4.5.2 final / GitHub release sync — build 4.5.2.20261223155000 (2026-12-23, historical)

> Historical record: the staging-draft transfer and cleanup described in this
> section were replaced on 2026-12-24 by GitHub Actions artifact transfer
> (`actions/upload-artifact@v7` / `actions/download-artifact@v8`); see
> `.github/workflows/release.yml` and `docs/GITHUB_ACTIONS.md`.

- **GitHub release `v4.5.2`:** annotated tag object
  `9ffd94a154107c152362dd3e32c1e24af9c60c34` dereferences to commit
  `3c3b23214cb3f09c322ad7d4e018f106ee1b6ae9` (`main` at `3c3b2321`);
  published 2026-12-23T15:55:30Z as *latest*, not a draft/prerelease
  (evidence `/var/lib/eblocker-vm/evidence/4.5.2/apt-sync/release-v4.5.2.json`).
  Built and published by the artifact-free `Release packages` workflow via a
  temporary staging draft release: run `51367523210` **attempt 3** is
  `completed/success` through all 7 jobs (Prepare staging release, Build
  eblocker-coredns, Build app and lists packages, Build amd64 and arm64
  network-tools and squid, Publish release assets, Clean up staging release);
  Verify run `51367523103` on `main` is `completed/success` (all steps
  including Go tests and icapserver package content check). Both runs have
  **0 Actions artifacts** (`total_count=0`); staging draft/tag
  `staging-51367523210-3` is absent after cleanup. The release carries
  **13 assets** = 12 `.deb` files + `SHA256SUMS` (1,283 bytes, SHA-256
  `1fc3029585f70219288f5be017ba6a6e077aade57101db72de05967c54aacbc3`,
  identical to `/var/lib/eblocker-vm/final-release-4.5.2/SHA256SUMS`,
  `sha256sum -c` 12/12 OK; 12 debs total 225,777,236 bytes):
  `4.5.2.20261223155000` app packages (baseconfig 11,408 B
  `c4c1be6aadee5265f40b0eff18f22b564d4e49830cad09f990ee82e5c901f0a1`,
  certificate-validator 37,589,892 B
  `8a2a741b6c9fa1765ea0130943c99bd0cde9ba876d56ddf019b9d28c1ea4fc6f`,
  icapserver 83,399,654 B
  `115216fe69be53c7cf60f97d1c57a9ff6c13b3fe0bf1b05166e0fbadcf88d5f8`,
  ui 2,843,936 B
  `65381507a765efffdb7e7d62e613e73069b23b3879efee56d42b10a94ef7a8e5`);
  lists `3.1.0~daily+20261223155209` (83,436,122 B
  `cd2733c09dcaa40295fd1182f2bd2ae648da49b6c73b870ba4dc4aeeeee73aae`;
  GitHub hosted filename normalizes `~` to `.`, canonicalized in
  `final-release-4.5.2`); network-tools `2.4.5` amd64 17,088 B
  `2b8dec14404f7c13ce681c6e21664d2949a381d5bcce01783636742d3fad475e` /
  arm64 16,428 B
  `73eeb2a3211cfd27b983469c9e6dd70b027302c34249249876b3c1c0d846c0dd`;
  CoreDNS `0.9-7` rebuilt by the workflow amd64 6,660,444 B
  `f5e44978f805f4bafc5e54808bd6584e251a0cc7e7f61df57b4a866a618dd044` /
  arm64 5,852,452 B
  `7f239ccca199949b28f6425f374f46592c3cbe22d2a832affd73d6619e589a17`;
  Squid `7.2-2` amd64 2,969,004 B
  `ec2fb20215cdbbaabcb6e993e137366d4f841881c2cc11801eaf3284a54be463` /
  arm64 2,654,120 B
  `5467af63c6ae283f88c2807107114f4e56671d37009039bd1da8c21978642d35`;
  Squid-common `7.2-2` all 326,688 B
  `c664211e0e270a7f434149be4e394de29c3c931711ee7589c21494f3752ee1c7`.
  Package content checks (`package-inspection.log`): icapserver JAR
  `Implementation-Version: 4.5.2`, JDK 21, `HttpsShieldSupport`/
  `HttpsShieldRequestProcessor`, TLS-forwarder and QUIC-proxy binaries/units,
  Squid template active `acl ipv4clients src ipv4`; UI carries
  `eBlockerOS 4.5.2`/`releases/tag/v4.5.2`, `theme-init.js` and GitHub
  asset markers with 0 old 4.5.1 title markers. The local prep prebuild
  (`4.5.2.20261223150925` / lists `20261223151748`, `SHA256SUMS`
  `db797f4b…`) was superseded by the workflow release and moved to
  `/var/lib/eblocker-vm/final-release-4.5.2-local-prebuild/`.
- **Release workflow retries:** attempt 1 failed in `Build app and lists
  packages` with a data-dependent `java.nio.BufferOverflowException` in
  `SingleFileFilter.initStorageFileFromStreamWriteDomains` (fixed 1024-byte
  domain buffer; transient upstream list data; no code change). Attempt 2
  (`gh run rerun --failed`) rebuilt successfully but failed upload because
  GitHub reused the already-deleted attempt-1 staging tag; attempt 3 (full
  rerun) succeeded. Helper/package verification from the prep run records
  **2966** Java tests (2885 icapserver incl. 7 skipped + 81
  certificate-validator; 0 failures/errors), `HttpsShield*Test` 129 tests/
  1 skipped, UI **555** tests in **42** files, typecheck, all five SPAs and
  CI helper 8+5+8 (evidence
  `/var/lib/eblocker-vm/evidence/4.5.2/prep/REPORT.md`).
- **Multiarch sync:** manual sync with
  `EBLOCKER_GITHUB_RELEASE=v4.5.2 tools/apt-server/sync-github-releases.sh`
  ran from `2026-12-23T15:57:15Z` to `15:57:26Z` (evidence
  `/var/lib/eblocker-vm/evidence/4.5.2/apt-sync/sync.log` and
  `last-sync.json`). State: repository `shedowe19/eblocker`, requested/tag
  `v4.5.2`, 13 assets matching GitHub asset IDs/sizes/digests; all old 4.5.1
  app/lists files replaced and absent from `/var/lib/eblocker-vm/debs` and
  the pool. `publish.sh` rebuilt and signed the multiarch repository
  (`amd64 arm64`), with **9 packages per architecture**: app four
  `4.5.2.20261223155000`, lists `3.1.0~daily+20261223155209`, squid-common
  `7.2-2`, plus native coredns `0.9-7`, network-tools `2.4.5`, squid `7.2-2`;
  `InRelease` date `Wed, 23 Dec 2026 15:57:25 +0000`. `Packages`/
  `Packages.gz` are byte-consistent after gunzip (amd64 6,278 B SHA-256
  `956397fe3002fda684f57113d0b2c7a93aedff3c66672ef51bb75bbda9eb455a`;
  arm64 6,280 B SHA-256
  `38e99492a2f65d19c9046398037bc9ee8c3da2f7e5df836cca27a7341e4314f2`),
  all 9 stanzas per architecture match pool SHA256/size, and the pool has
  **12 `.deb` files**. `/var/lib/eblocker-vm/debs` holds 12 `.deb` +
  `SHA256SUMS`; every `.deb` is byte-identical to
  `/var/lib/eblocker-vm/final-release-4.5.2` and
  `/var/lib/eblocker-apt/repo/pool/main`. Note: the sync-regenerated
  `SOURCE_DIR/SHA256SUMS` has the same 12 names/hashes as the release
  manifest with different line order for `eblocker-squid-common` vs
  `eblocker-squid_*`; `sha256sum -c` is 12/12 OK in both directories.
  `gpgv` verifies `InRelease` and `Release.gpg`/`Release` with fingerprint
  `28196AD226A85F18512B06D26C9CD2931A932182`, exit 0.

- **TLS/verification:** `https://10.0.17.138/eblocker` (local LAN CA) and
  `https://apt-eblocker.clawsucht.eu/eblocker` (system/ZeroSSL trust, fetched
  with SNI/Host against local edge `10.0.17.138` via `curl --resolve`) both
  return HTTP 200 / TLS `verify=0` and identical bytes to
  `/var/lib/eblocker-apt/repo`: `InRelease` 2,982 B SHA-256
  `61f337ac63a9996f0480ae56561f3291efa927f9644844c669b182256ca09612`,
  `Release` 2,100 B `323968cf953436010258f56b2799f00967270e30bd993d6c672c1eca0fa9f62e`,
  `Packages` amd64/arm64 as above and `eblocker-apt.gpg` 1,192 B
  `69eb9810f994928662f01e0742385b40b53228c102f59c93ed4e585749d1fcaa`.
  Both indexes contain 9 packages per architecture, all four app packages at
  `4.5.2.20261223155000`, lists `3.1.0~daily+20261223155209`, unchanged
  native versions and no old 4.5.1 entries. The certificates are unchanged
  (LAN subject `CN=10.0.17.138`; ZeroSSL `*.clawsucht.eu`).
- **Deviations/notes:** (1) attempt-1 lists failure / attempt-2 rerun hazard
  / attempt-3 success as above; (2) hosted `~`→`.` asset name normalization
  with canonical names restored in `final-release-4.5.2/`; (3)
  `SOURCE_DIR/SHA256SUMS` line order differs from the release manifest for
  squid-common vs squid, all hashes identical and `sha256sum -c` 12/12 OK;
  (4) CoreDNS `0.9-7` was rebuilt by the workflow at the same version (new
  hashes), while network-tools/squid/squid-common bytes are identical to
  4.5.1; (5) cleanup job succeeded with the known HTTP 422/`release not
  found` warning on the already-deleted staging tag, post-run API shows no
  staging draft/tag; (6) no open blocking issues and no secrets/tokens/PATs
  in evidence or logs; docs were not changed by the sync task (this commit
  updates them). Evidence:
  `/var/lib/eblocker-vm/evidence/4.5.2/apt-sync/REPORT.md`.

## Release v4.5.1 final / GitHub release sync — build 4.5.1.20261223032248 (2026-12-23)

- **GitHub release `v4.5.1`:** annotated tag object
  `adb971c9f0cb56834ef8ac792d9c55f9bc2c5518` dereferences to commit
  `913b6ddea00c937d27e84cbf295a32079e0ae5a7` (`main` at `913b6dde`);
  published 2026-12-23T03:38:51Z as *latest*, not a draft/prerelease
  (evidence `/var/lib/eblocker-vm/evidence/4.5.1/apt-sync/release-v4.5.1.json`).
  Built and published by the artifact-free `Release packages` workflow via a
  temporary staging draft release: run `51236568317` is
  `completed/success` through all 7 jobs (Prepare staging release, Build
  amd64 network-tools and squid (Debian 12), Build arm64 network-tools and
  squid (Debian 12), Build app and lists packages, Build eblocker-coredns
  (amd64 + arm64), Publish release assets, Clean up staging release); Verify
  run `51236565812` on `main` is `completed/success` (Build and verify, all
  steps including Go tests and icapserver package content check). Both runs
  have **0 Actions artifacts** (`total_count=0`); staging draft
  `staging-51236568317-1` and its tag are absent after cleanup (cleanup step
  logged the expected already-deleted-draft retry warning, with
  `PUBLISH_RESULT=success`). The release carries **13 assets** (12 `.deb` +
  `SHA256SUMS`): 6 `Architecture: all` packages (baseconfig,
  certificate-validator, icapserver, ui `4.5.1.20261223032248`;
  `eblocker-lists 3.1.0~daily+20261223032737`; `eblocker-squid-common
  7.2-2`) plus `amd64`+`arm64` each for `eblocker-coredns 0.9-7` (rebuilt by
  the workflow), `eblocker-network-tools 2.4.5` and `eblocker-squid 7.2-2`.
  This release adds VirusTotal key configuration in the admin UI (status-only
  API, Redis storage/precedence, dynamic reload without `icapd` restart,
  encrypted backup), the Squid IPv6 HTTPS filtering fix on `macssl` port 3132
  (`acl ipv4clients src ipv4`) and 4.5.1 Splash/Release-Notes; the 4.5.0
  QUIC/MAC/ZIP/VirusTotal/Twitch features and 4.4.1/4.4.0/4.3.x protections
  remain included. Local verification (commit `913b6dde`): 2960 Java tests
  (2879 icapserver incl. 7 pre-existing skipped tests + 81
  certificate-validator; 0 failures/errors), `SquidStaticConfigTest` 3/3,
  UI 520 tests in 39 files, typecheck, settings build, CI helper 8+5+8.
- **Release assets and canonical staging:** the synced release
  `SHA256SUMS` asset is 1,283 bytes, SHA-256
  `ea82ba0b38cddbaa4b4698d3c54545cc5ec0e3c2a754c4c16973bd8a435fdbd4`,
  identical to `/var/lib/eblocker-vm/final-release-4.5.1/SHA256SUMS`
  (12/12 OK). GitHub normalized `~` to `.` in the hosted
  `eblocker-lists` asset filename
  (`eblocker-lists_3.1.0.daily+20261223032737_all.deb`);
  `/var/lib/eblocker-vm/final-release-4.5.1/` restores the canonical
  `eblocker-lists_3.1.0~daily+20261223032737_all.deb` name and holds the 12
  canonical `.deb` files + `SHA256SUMS` (13 files). All 12 package
  sizes/hashes match the package table above (baseconfig
  `9b774a43ab73733c287ba4e7235e966b6723c89ef23847e886f68cbff54c7d67`,
  icapserver
  `2b35bbcf6b99e93baef2a601f7b65518d99e0cedd409acb14b91d43a500319fc`,
  ui `7dc0f5df15240a28d8de1b174e95d0f1feaf8932d5bad9c20adb5793275c161a`,
  lists `d96b37e80c60d3f0de50756f1444017a0d474c8b874cca41fc5e74c0f5d85eb5`,
  CoreDNS amd64 `631ad6b127fb72623409e5edd84688c96d91ec77f73c1ef51cb0b492fb4161ec`
  / arm64 `3aaf97996c7a65a6bb414b1cfe8750b080624f356af8f21ea8b903c8c627aa6a`,
  network-tools amd64
  `2b8dec14404f7c13ce681c6e21664d2949a381d5bcce01783636742d3fad475e` /
  arm64 `73eeb2a3211cfd27b983469c9e6dd70b027302c34249249876b3c1c0d846c0dd`,
  Squid amd64 `ec2fb20215cdbbaabcb6e993e137366d4f841881c2cc11801eaf3284a54be463`
  / arm64 `5467af63c6ae283f88c2807107114f4e56671d37009039bd1da8c21978642d35`,
  Squid-common
  `c664211e0e270a7f434149be4e394de29c3c931711ee7589c21494f3752ee1c7`).
  Package content spot checks (`package-inspection.log`): icapserver
  includes the TLS-forwarder and QUIC-proxy dispatchers/static binaries/
  units and Netty QUIC codec jars; `squid.ssl.template` (2,431 bytes,
  SHA-256 `636ce4bd527d58b7ce30824faf89253b976cafba85c2d81d98fd8e7dc747d860`)
  has active line 21 `acl ipv4clients src ipv4` (1 active occurrence, 0 active
  `acl ipv4clients src 0.0.0.0/0` rules; legacy form only in comment) and
  active line 40 `ssl_bump splice macsslport ipv4clients`; main jar
  `eblocker-icapserver_4.5.1.20261223032248_all.jar` (2,864,659 bytes,
  SHA-256 `93790adb6af60849971c1309b9b5ddccb2ed5a479c3e3c9c78ec63de40603ef3`)
  has `Implementation-Version: 4.5.1` and
  `HttpsShieldVirusTotalKeyResolver`/`HttpsShieldVirusTotalScanner`; UI
  htdocs 446 files (8,492,173 bytes) carry 4.5.1 splash/release/VT-key/
  IPv6-fix markers with 0 old 4.5.0/4.4.1 markers; lists package has 110
  entries / 16 list-source files. The local pre-release build under
  `/tmp/opencode/release-451-build/packages/`
  (`4.5.1.20261223031703` / lists `3.1.0~daily+20261223031728`) was not
  copied/published; `/var/lib/eblocker-vm/final-release-4.5.0/` was not
  modified.
- **Multiarch sync:** manual sync with
  `EBLOCKER_GITHUB_RELEASE=v4.5.1 tools/apt-server/sync-github-releases.sh`
  ran from `2026-12-23T03:39:48Z` to `03:39:57Z` (evidence
  `/var/lib/eblocker-vm/evidence/4.5.1/apt-sync/sync.log` and
  `last-sync.json`). State: 13 assets match GitHub asset IDs/sizes/digests;
  all old 4.5.0 app/lists package files were replaced and are absent from
  `/var/lib/eblocker-vm/debs` and the pool. `publish.sh` rebuilt and signed
  the multiarch repository (`amd64 arm64`), with **9 packages per architecture**
  (6 `all` + 3 native): app four `4.5.1.20261223032248`, lists
  `3.1.0~daily+20261223032737`, squid-common `7.2-2`, plus native
  coredns `0.9-7`, network-tools `2.4.5`, squid `7.2-2`; `InRelease` date
  `Wed, 23 Dec 2026 03:39:56 +0000`. `Packages`/`Packages.gz` are
  byte-consistent after gunzip (amd64 SHA-256
  `25b6f4024facbdb98c7f7f69a372d556b6f9d0b2a6382f4f8ff76619da656485`
  / 6,278 B; arm64
  `85ed5948c0caa73248aaa75d7024b4833f7b1e8f3453bc1a29facf7a4b97df25`
  / 6,280 B), all 9 stanzas per architecture match pool SHA256/size, and
  the pool contains **12 `.deb` files**. `/var/lib/eblocker-vm/debs` holds
  12 `.deb` + `SHA256SUMS`; every `.deb` is byte-identical to
  `/var/lib/eblocker-vm/final-release-4.5.1` and to
  `/var/lib/eblocker-apt/repo/pool/main` (`pool-source-check.txt`). Note:
  the sync-regenerated `/var/lib/eblocker-vm/debs/SHA256SUMS` has the same
  12 names/hashes as the release `SHA256SUMS`, with different line order for
  `eblocker-squid-common` vs. `eblocker-squid_*`; `sha256sum -c` is 12/12 OK
  in both directories, and `final-release-4.5.1/SHA256SUMS` is the exact
  release asset. `gpgv` verifies `InRelease` and `Release.gpg`/`Release`
  with fingerprint
  `28196AD226A85F18512B06D26C9CD2931A932182` (key ID
  `6C9CD2931A932182`), exit 0.
- **TLS/verification:** `https://10.0.17.138/eblocker` (local LAN CA) and
  `https://apt-eblocker.clawsucht.eu/eblocker` (system/ZeroSSL trust,
  fetched with SNI/Host against local edge `10.0.17.138` via `curl
  --resolve`) both return HTTP 200 / TLS `verify=0` and serve identical bytes
  to the local `/var/lib/eblocker-apt/repo` for `InRelease` (2,982 bytes,
  SHA-256 `74797a6cd486be1b5b92061a4651094536c5b6a587df7c6a1d1b90e6921a54e9`),
  `Release` (2,100 bytes,
  `f8b5c717a20ba7c76703bd5213f24c87121c3c08bc24bcb7d5e5adbe7e9f857b`),
  `Packages` (amd64 6,278 B, arm64 6,280 B) and `eblocker-apt.gpg` (1,192
  bytes, SHA-256
  `69eb9810f994928662f01e0742385b40b53228c102f59c93ed4e585749d1fcaa`);
  the fetched indexes contain the 4.5.1 app/lists versions. VM 106 and Pi 4
  verified the updated APT state during their final runs
  (`installed == candidate`, `apt-get update` exit 0; evidence
  `/var/lib/eblocker-vm/evidence/4.5.1/vm106-final/REPORT.md` and
  `rpi-final/REPORT.md`), and the final VM/RPi images verify the signed
  multiarch indexes offline/chroot (evidence paths in
  `docs/VM_IMAGE.md` and `docs/RASPBERRY_PI_IMAGE.md`). No secrets/tokens
  were written to evidence or logs.
- **Deviations/notes:** (1) cleanup job is green and staging draft/tag are
  absent, while the cleanup step log contains the expected
  already-deleted-draft retry warning (`release not found`/HTTP 422) with
  `PUBLISH_RESULT=success`, no manual cleanup needed; (2) hosted `~`→`.`
  asset name normalization with canonical names restored in
  `final-release-4.5.1/`; (3) `SOURCE_DIR/SHA256SUMS` line order differs from
  the release manifest for squid-common vs squid, all hashes identical and
  `sha256sum -c` 12/12 OK; (4) CoreDNS 0.9-7 was rebuilt by the workflow at
  the same version (new hashes), while network-tools/squid/squid-common
  bytes are identical to 4.5.0; (5) local prebuild not used as above; (6)
  manual sync used `EBLOCKER_GITHUB_RELEASE=v4.5.1` (state
  `requested_release: v4.5.1`), the 15-minute cron uses `latest` which
  resolves to the same release and reports `already up to date` without
  republishing; (7) ZeroSSL endpoint fetched with SNI/Host against local
  edge `10.0.17.138` via `curl --resolve` for byte comparison, TLS
  verification via system trust returned 0; (8) no open blocking issues, no
  secrets/tokens/PATs in evidence or logs. Evidence:
  `/var/lib/eblocker-vm/evidence/4.5.1/apt-sync/REPORT.md`.

## Release v4.5.0 final / GitHub release sync — build 4.5.0.20261222192856 (2026-12-22)

- **GitHub release `v4.5.0`:** annotated tag `v4.5.0` dereferences to commit
  `4ada91457a7b2a6b026cb571a531d82cf6c50ceb` (`main` at `4ada9145`);
  published 2026-12-22T19:43:43Z as *latest*, not a draft/prerelease
  (evidence `/var/lib/eblocker-vm/evidence/4.5.0/apt-sync/release-v4.5.0.json`).
  Built and published by the artifact-free `Release packages` workflow via a
  temporary staging draft release: run `51148696374` is
  `completed/success` through all jobs (Prepare staging release, Build arm64
  network-tools and squid (Debian 12), Build app and lists packages, Build
  amd64 network-tools and squid (Debian 12), Build eblocker-coredns
  (amd64 + arm64), Publish release assets, Clean up staging release); Verify
  run `51148694216` on `main` is `completed/success` (Build and verify, steps
  1–14 including Go QUIC proxy test and icapserver package content check).
  Both runs have **0 Actions artifacts** (`total_count=0`); staging draft
  `staging-51148696374-1` and its tag are absent after cleanup. The release
  carries **13 assets** (12 `.deb` + `SHA256SUMS`): 6 `Architecture: all`
  packages (baseconfig, certificate-validator, icapserver, ui
  `4.5.0.20261222192856`; `eblocker-lists
  3.1.0~daily+20261222193309`; `eblocker-squid-common 7.2-2`) plus
  `amd64`+`arm64` each for `eblocker-coredns 0.9-7` (rebuilt by the
  workflow), `eblocker-network-tools 2.4.5` and `eblocker-squid 7.2-2`.
  This release adds the QUIC/HTTP3-MITM proxy (`eblocker-quic-proxy`,
  UDP/443→3140, dynamic CA leaves, ICAP filtering/media-adblock/content
  blocker), MAC-based IPv6 firewall rules and Squid `macssl` port `3132`,
  recursive ZIP archive inspection, optional VirusTotal SHA-256 lookup,
  the Twitch native/legacy stream crash fix and Splash/Release-Notes 4.5.0;
  the 4.4.1/4.4.0/4.3.x protections remain included. Release-build
  verification: 2940 Java tests (2859 icapserver incl. 1 opt-in skipped live
  VirusTotal test + 81 certificate-validator; 0 failures/errors, 7 skipped
  total), Go QUIC proxy 47 test functions / 100 test+subtest events (static
  amd64/arm64 binaries), UI 513 tests in 39 files, typecheck, C 12/12 and CI
  helper 8+5 (+8 summarize-test checks); test reports are job
  summaries/logs without Actions artifacts.
- **Release assets and canonical staging:** the synced release
  `SHA256SUMS` asset is 1,283 bytes, SHA-256
  `8995355603e1c4fcc4c4448df7e5319ad6f5c13ca8787f6307542cc55fafc4c5`,
  identical to `/var/lib/eblocker-vm/final-release-4.5.0/SHA256SUMS`
  (12/12 OK). GitHub normalized `~` to `.` in the hosted
  `eblocker-lists` asset filename
  (`eblocker-lists_3.1.0.daily+20261222193309_all.deb`);
  `/var/lib/eblocker-vm/final-release-4.5.0/` restores the canonical
  `eblocker-lists_3.1.0~daily+20261222193309_all.deb` name and holds the 12
  canonical `.deb` files + `SHA256SUMS` (13 files). The earlier local
  prebuild (`4.5.0.20261222192001` / lists `20261222192024`) was moved to
  `/var/lib/eblocker-vm/final-release-4.5.0-local-prebuild/` and is not part
  of the published release. All 12 package sizes/hashes match the package
  table above (baseconfig
  `6bb0fabfdb4ee944e24d484f46a3573af24b5d75ab42df911560bb44f4aa2c7a`,
  icapserver
  `959999c93342824906884baae16d4e8d1c6aac0fe0972b52cedc85275dbd09d4`,
  ui `cedc9ce6b9015478540694edc3c8b62995b61a8701281c9db2ab0723ef31838e`,
  lists `f5475fc79e976489bca35ce4f8ba4679e5e2a3c77a12694c3ebeb19c03db75e2`,
  CoreDNS amd64 `253a63c771c6254bd27ee06f91d9f980f4283349d4776edb84e76e61f5ff3c40`
  / arm64 `f8e1fb87dc67df1aa02a5bd562731c057b3837d4a92ca249c2e22bed236871cd`,
  network-tools amd64
  `2b8dec14404f7c13ce681c6e21664d2949a381d5bcce01783636742d3fad475e` /
  arm64 `73eeb2a3211cfd27b983469c9e6dd70b027302c34249249876b3c1c0d846c0dd`,
  Squid amd64 `ec2fb20215cdbbaabcb6e993e137366d4f841881c2cc11801eaf3284a54be463`
  / arm64 `5467af63c6ae283f88c2807107114f4e56671d37009039bd1da8c21978642d35`,
  Squid-common
  `c664211e0e270a7f434149be4e394de29c3c931711ee7589c21494f3752ee1c7`).
  Package content spot checks (`package-inspection.log`): icapserver includes
  the QUIC proxy dispatcher/static binaries/unit, TLS forwarder and Netty
  QUIC codec jars; `squid.ssl.template` has `https_port 3132 … name=macssl`
  and matching ACLs/splices; UI carries `eBlockerOS 4.5.0` splash texts and
  `v4.5.0` release URL with no 4.4.1 splash; lists package contains fresh
  sources.
- **Multiarch sync:** manual sync with
  `EBLOCKER_GITHUB_RELEASE=v4.5.0 tools/apt-server/sync-github-releases.sh`
  ran from `2026-12-22T19:44:55Z` to `19:45:06Z` (evidence
  `/var/lib/eblocker-vm/evidence/4.5.0/apt-sync/sync.log` and
  `last-sync.json`). State: 13 assets match GitHub asset IDs/sizes/digests;
  all old 4.4.1 app/lists package files were replaced and are absent from
  `/var/lib/eblocker-vm/debs` and the pool. `publish.sh` rebuilt and signed
  the multiarch repository (`amd64 arm64`), with **9 packages per architecture**
  (6 `all` + 3 native): app four `4.5.0.20261222192856`, lists
  `3.1.0~daily+20261222193309`, squid-common `7.2-2`, plus native
  coredns `0.9-7`, network-tools `2.4.5`, squid `7.2-2`; `InRelease` date
  `Tue, 22 Dec 2026 19:45:06 +0000`. `Packages`/`Packages.gz` are
  byte-consistent after gunzip (amd64 SHA-256
  `7ffee76375ea0067e7bed68b45880d8d4d0dbf725745ba3e2d33a475ffa69b95`
  / 6,278 B; arm64
  `d8c68843bef2538ddab4486d9466d9b3865cd648814cfdd9c0f9fd8129ad4bdb`
  / 6,280 B), all 9 stanzas per architecture match pool SHA256/size, and
  the pool contains **12 `.deb` files**. `/var/lib/eblocker-vm/debs` holds
  12 `.deb` + `SHA256SUMS`; every `.deb` is byte-identical to
  `/var/lib/eblocker-vm/final-release-4.5.0` and to
  `/var/lib/eblocker-apt/repo/pool/main` (`pool-source-check.txt`). Note:
  the sync-regenerated `/var/lib/eblocker-vm/debs/SHA256SUMS` has the same
  12 names/hashes as the release `SHA256SUMS`, with different line order for
  `eblocker-squid-common` vs. `eblocker-squid_*`; `sha256sum -c` is 12/12 OK
  in both directories, and `final-release-4.5.0/SHA256SUMS` is the exact
  release asset. `gpgv` verifies `InRelease` and `Release.gpg`/`Release`
  with fingerprint
  `28196AD226A85F18512B06D26C9CD2931A932182` (key ID
  `6C9CD2931A932182`), exit 0.
- **TLS/verification:** `https://10.0.17.138/eblocker` (local LAN CA) and
  `https://apt-eblocker.clawsucht.eu/eblocker` (system/ZeroSSL trust,
  resolved to `10.0.17.138`) both return HTTP 200 / TLS `verify=0` and serve
  identical bytes to the local `/var/lib/eblocker-apt/repo` for `InRelease`
  (SHA-256 `cfa506b7f74d8e97299f162caa74d3ab7c5ac239dc4028bf3cc59798622e428d`),
  `Release` (`40f8935ca2eca4a360d047135bfbfa33091bd4cb29579c9338a96e735f38f12b`),
  `Packages` amd64/arm64 and `eblocker-apt.gpg` (SHA-256
  `69eb9810f994928662f01e0742385b40b53228c102f59c93ed4e585749d1fcaa`);
  the fetched indexes contain the 4.5.0 app/lists versions. VM 106 and Pi 4
  verified the updated APT state during their final runs
  (`installed == candidate`, `apt-get update` exit 0; evidence
  `/var/lib/eblocker-vm/evidence/4.5.0/vm106-final/REPORT.md` and
  `rpi-final/REPORT.md`), and the final VM/RPi images verify the signed
  multiarch indexes offline/chroot (evidence paths in
  `docs/VM_IMAGE.md` and `docs/RASPBERRY_PI_IMAGE.md`). No secrets/tokens
  were written to evidence or logs.
- **Deviations/notes:** (1) prebuild replaced as above, original local
  prebuild retained under `final-release-4.5.0-local-prebuild/`; (2) hosted
  `~`→`.` asset name normalization with canonical names restored in
  `final-release-4.5.0/`; (3) `SOURCE_DIR/SHA256SUMS` line order differs from
  the release manifest for squid-common vs squid, all hashes identical and
  `sha256sum -c` 12/12 OK; (4) cleanup job is green and staging
  draft/tag are absent, while the cleanup step log contains the expected
  already-deleted-draft retry warning (`release not found`/HTTP 422) with
  `PUBLISH_RESULT=success`, no manual cleanup needed; (5) CoreDNS 0.9-7 was
  rebuilt by the workflow at the same version (new hashes), while
  network-tools/squid/squid-common bytes are identical to 4.4.1; (6) the
  manual sync used `EBLOCKER_GITHUB_RELEASE=v4.5.0` (state
  `requested_release: v4.5.0`), the 15-minute cron uses `latest` which
  resolves to the same release and reports `already up to date` without
  republishing. Evidence:
  `/var/lib/eblocker-vm/evidence/4.5.0/apt-sync/REPORT.md`.

## Release v4.4.1 final / GitHub release sync — build 4.4.1.20261222173649 (2026-12-22)

- **GitHub release `v4.4.1`:** annotated tag `v4.4.1` dereferences to commit
  `3082f6fdb751d2aea37920bfc7a1710e2d5f4a5a` (`main` at `3082f6fd`);
  published 2026-12-22T17:50:57Z as *latest*, not a draft/prerelease
  (evidence `/var/lib/eblocker-vm/evidence/4.4.1/apt-sync/release-v4.4.1.json`).
  Built and published by the artifact-free `Release packages` workflow via a
  temporary staging draft release: run `51124538413` is
  `completed/success` through all jobs (Prepare staging release, Build app
  and lists packages, Build eblocker-coredns amd64+arm64, Build amd64 native
  network-tools/squid, Build arm64 native network-tools/squid, Publish
  release assets, Clean up staging release); Verify run `51124528360` on
  `main` is `completed/success`. Both runs have **0 Actions artifacts**
  (`total_count=0`); staging draft `staging-51124538413-1` and its tag are
  absent after cleanup. The release carries **13 assets** (12 `.deb` +
  `SHA256SUMS`): 6 `Architecture: all` packages (baseconfig,
  certificate-validator, icapserver, ui
  `4.4.1.20261222173649`; `eblocker-lists`
  `3.1.0~daily+20261222174054`; `eblocker-squid-common 7.2-2`) plus
  `amd64`+`arm64` each for `eblocker-coredns 0.9-7` (rebuilt by the
  workflow), `eblocker-network-tools 2.4.5` and `eblocker-squid 7.2-2`.
  This release adds the Twitch-auth KPSDK content-blocker exemption, repeated
  TLS-reset evidence in AutoTrustApp, the tracking-link/EICAR/ForwardDecision
  PASS fixes and Splash/Release-Notes 4.4.1; the 4.4.0 HTTPS Shield features
  and 4.3.x protections remain included. Release-build verification: 2889
  Java tests (2808 icapserver + 81 certificate-validator), UI 513 tests in 39
  files, typecheck, C 12/12 and CI helper 8+5; test reports are job
  summaries/logs without Actions artifacts.
- **Release assets and canonical staging:** the synced release
  `SHA256SUMS` asset is 1,283 bytes, SHA-256
  `5310a20afcb5a7932825119a1012be392733f51b634f6e3e45b4f221e81ce559`,
  identical to `/var/lib/eblocker-vm/final-release-4.4.1/SHA256SUMS`
  (12/12 OK). GitHub normalized `~` to `.` in the hosted
  `eblocker-lists` asset filename; `/var/lib/eblocker-vm/final-release-4.4.1/`
  restores the canonical `eblocker-lists_3.1.0~daily+20261222174054_all.deb`
  name and holds the 12 canonical `.deb` files + `SHA256SUMS` (13 files).
  The earlier local prebuild (`4.4.1.20261222172843` / lists
  `20261222172910`) was moved to
  `/var/lib/eblocker-vm/final-release-4.4.1-local-prebuild/` and is not part
  of the published release. All 12 package sizes/hashes match the table
  above (baseconfig
  `44ddaba9b22c1e524ec6d7ee54a431be7e9d9a4176f781784f465cab774c4b66`,
  icapserver
  `10064e2bb64047bc9aec8eac22f380e0d31fdacd96ad347719a94a50f000d41c`,
  ui `2ea3ef452c3e5529f66067df43c999f3d990e7f11aa8290f1ab273bae85019aa`,
  lists `91891adbd58b411b49ffd7256505bddc78b6afd312fc5ffbbd55fdcb91ebc02e`,
  CoreDNS amd64 `0653e53b298a9763553e766bc024d261446525eabea74820cf6440e6551d5173`
  / arm64 `985f9a31f365fd6f05985c63db3b9d1e87d3bedf9c2d6ba97ec209866e85d7a1`,
  network-tools amd64
  `2b8dec14404f7c13ce681c6e21664d2949a381d5bcce01783636742d3fad475e` /
  arm64 `73eeb2a3211cfd27b983469c9e6dd70b027302c34249249876b3c1c0d846c0dd`,
  Squid amd64 `ec2fb20215cdbbaabcb6e993e137366d4f841881c2cc11801eaf3284a54be463`
  / arm64 `5467af63c6ae283f88c2807107114f4e56671d37009039bd1da8c21978642d35`,
  Squid-common
  `c664211e0e270a7f434149be4e394de29c3c931711ee7589c21494f3752ee1c7`).
- **Multiarch sync:** the 15-minute cron
  `/etc/cron.d/eblocker-github-sync` picked up the published release at
  `2026-12-22T18:00:01Z` (`requested=latest` resolved to `v4.4.1`; evidence
  `/var/lib/eblocker-vm/evidence/4.4.1/apt-sync/sync.log` and
  `last-sync.json`). State: 13 assets match GitHub asset IDs/sizes/digests;
  all old 4.4.0 app/lists package files were replaced and are absent from
  `/var/lib/eblocker-vm/debs` and the pool. `publish.sh` rebuilt and signed
  the multiarch repository (`amd64 arm64`), with **9 packages per architecture**
  (6 `all` + 3 native): app four `4.4.1.20261222173649`, lists
  `3.1.0~daily+20261222174054`, squid-common `7.2-2`, plus native
  coredns `0.9-7`, network-tools `2.4.5`, squid `7.2-2`; `InRelease` date
  `Tue, 22 Dec 2026 18:00:19 +0000`. `Packages`/`Packages.gz` are
  byte-consistent after gunzip (amd64 SHA-256
  `b61949ac2f3a5dd02762115f2ce896bfc3097c6694eeb1d0e4a93a5cd5285d29`
  / 6,277 B; arm64
  `f21983d86c2764f15e2cd8d5bcd6a7d02cdae1bd3f377859e97be509dbfa6b30`
  / 6,279 B), all 9 stanzas match pool SHA256/size, and the pool contains
  **12 `.deb` files**. `/var/lib/eblocker-vm/debs` holds 12 `.deb` +
  `SHA256SUMS`; every `.deb` is byte-identical to
  `/var/lib/eblocker-vm/final-release-4.4.1` and to
  `/var/lib/eblocker-apt/repo/pool/main` (`pool-source-check.txt`). Note:
  the sync-regenerated `/var/lib/eblocker-vm/debs/SHA256SUMS` has the same
  12 names/hashes as the release `SHA256SUMS`, with different line order for
  `eblocker-squid-common` vs. `eblocker-squid_*`; `sha256sum -c` is 12/12 OK
  in both directories, and `final-release-4.4.1/SHA256SUMS` is the exact
  release asset. `gpgv` verifies `InRelease` and `Release.gpg`/`Release`
  with fingerprint
  `28196AD226A85F18512B06D26C9CD2931A932182` (key ID
  `6C9CD2931A932182`), exit 0.
- **TLS/verification:** `https://10.0.17.138/eblocker` (local LAN CA) and
  `https://apt-eblocker.clawsucht.eu/eblocker` (system/ZeroSSL trust,
  resolved to `10.0.17.138`) both return HTTP 200 / TLS `verify=0` and serve
  identical bytes to the local `/var/lib/eblocker-apt/repo` for `InRelease`
  (SHA-256 `a2df178b84437f2e95c27d8edd7cb9aeabc7da5a701d8015ed4f41a695bf4465`),
  `Release`, `Packages` amd64/arm64 and `eblocker-apt.gpg` (SHA-256
  `69eb9810f994928662f01e0742385b40b53228c102f59c93ed4e585749d1fcaa`);
  the fetched indexes contain the 4.4.1 app/lists versions. VM 106 and Pi 4
  verified the updated APT state during their final runs
  (`installed == candidate`, `apt-get update` exit 0; evidence
  `/var/lib/eblocker-vm/evidence/4.4.1/vm106-final/REPORT.md` and
  `rpi-final/REPORT.md`), and the final VM/RPi images verify the signed
  multiarch indexes offline/chroot (evidence paths in
  `docs/VM_IMAGE.md` and `docs/RASPBERRY_PI_IMAGE.md`). No secrets/tokens
  were written to evidence or logs.

## Release v4.4.0 final / GitHub release sync — build 4.4.0.20261222054000 (2026-12-22)

- **GitHub release `v4.4.0`:** tag `v4.4.0` on commit `312f40e8` (`main` at
  `312f40e8`); built and published by the artifact-free `Release packages`
  workflow via a temporary staging draft release, run `50982553719` fully
  green including Publish and Cleanup, with no Actions artifacts. The release
  carries 12 `.deb` assets + `SHA256SUMS`: 6 `Architecture: all` packages
  (baseconfig, certificate-validator, icapserver, ui
  `4.4.0.20261222054000`; `eblocker-lists`
  `3.1.0~daily+20261222054534`; `eblocker-squid-common` `7.2-2`) plus
  `amd64`+`arm64` each for `eblocker-coredns` `0.9-7`,
  `eblocker-network-tools` `2.4.5` and `eblocker-squid` `7.2-2`.
  This release adds the network-wide HTTPS content/header blocker,
  experimental YouTube/Twitch and same-domain media ad blocking, HTTPS
  download/content protection, the `#!/https/shield` settings page and
  Splash/Release-Notes 4.4.0; the 4.3.2 DHCP device naming and the
  4.3.1/4.3.0 DNS/filter protections remain included. Verify runs
  `50977625373` (CI workflow conversion), `50979680382` (features) and
  `50982550750` (release 4.4.0) were green (2871 Java tests, UI 513/39
  files, typecheck, C 12/12, CI helper 8+5); test reports are published as
  job summaries/logs without Actions artifacts.
- **Multiarch sync:** `tools/apt-server/sync-github-releases.sh` processed
  release `v4.4.0` (evidence
  `/var/lib/eblocker-vm/evidence/4.4.0/apt-sync/sync.log`), verified all 12
  assets against `SHA256SUMS`, replaced the package set in
  `/var/lib/eblocker-vm/debs` (12 `.deb` + `SHA256SUMS`) and republished
  `/var/lib/eblocker-apt/repo`; pool files are byte-identical to
  `/var/lib/eblocker-vm/debs` and all 12 package sizes/hashes match the
  table above (e.g. baseconfig
  `6551a33dd770364d2cf74ed82bc5f38835cdafb662d21e654e6c319eccee0b25`,
  icapserver
  `5ba1f3ffda100a96ddf80dae0433c3c01eaf404bed23401ddac895cf7ebe6823`,
  network-tools amd64
  `2b8dec14404f7c13ce681c6e21664d2949a381d5bcce01783636742d3fad475e` /
  arm64 `73eeb2a3211cfd27b983469c9e6dd70b027302c34249249876b3c1c0d846c0dd`,
  lists `e97132b86b59fccb11a202ce5155a8989ebe3183dfb5993ff8236a3994f502bb`,
  ui `a67c028b4cb3d398590f3914d51fd5c43b4fbc59b3586c4d5027556825db17bc`).
  `gpgv` verifies `InRelease` with fingerprint
  `28196AD226A85F18512B06D26C9CD2931A932182`; `binary-amd64` and
  `binary-arm64` indexes contain 9 packages each (6 `all` + 3 native; app
  version `4.4.0.20261222054000`, CoreDNS `0.9-7`, network-tools `2.4.5`,
  lists `20261222054534`) and `Release` declares `Architectures: amd64 arm64`.
- **TLS/verification:** local CA (`https://10.0.17.138/eblocker`), ZeroSSL
  via LAN resolve (`https://apt-eblocker.clawsucht.eu/eblocker --resolve
  apt-eblocker.clawsucht.eu:443:10.0.17.138`) and the public ZeroSSL endpoint
  all returned HTTP 200 / `verify=0`; VM 106 and Pi 4 verified the updated
  APT state (`installed == candidate`, `apt-get update` exit 0 before/after
  reboot), and the VM/RPi image checks verified the signed multiarch indexes
  (`amd64` in the VM image/chroot, `arm64` in the Pi/RPi image).

## Release v4.3.2 final / GitHub release sync — build 4.3.2.20261222033311 (2026-12-22)

- **GitHub release `v4.3.2`:** tag `v4.3.2` on commit `013685ea`; 12 `.deb`
  assets + `SHA256SUMS`: 6 `Architecture: all` packages (baseconfig,
  certificate-validator, icapserver, ui `4.3.2.20261222033311`;
  `eblocker-lists` `3.1.0~daily+20261222033336`; `eblocker-squid-common`
  `7.2-2`) plus `amd64`+`arm64` each for `eblocker-coredns` `0.9-7`,
  `eblocker-network-tools` `2.4.5` and `eblocker-squid` `7.2-2`.
  This release adds automatic device names from DHCP host names (DHCP option
  12 in `arp_read`, pending/duplicate/manual protection, persisted
  `nameSource`) and network-tools `2.4.5`; the 4.3.1 DNS protections and
  previous fixes remain included. Verify run `50965371365` for `013685ea`
  built and tested green including the new C parser tests (12/12); only its
  test-report artifact upload failed with `Artifact storage quota has been
  hit`. Release-packages run `50965373777` built the packages, but `Upload
  native packages` failed with the same quota and Publish was skipped, so the
  release packages were built locally and published from committed
  `013685ea` (as for 4.3.1): app packages via
  `workflows/eblocker/build-eblocker-packages.sh`, lists via
  `workflows/lists/build-eblocker-lists-deb.sh`, network-tools `2.4.5`
  arm64 in the established Debian 12 arm64 QEMU chroot and amd64 in a
  disposable `debian:bookworm` container; unchanged CoreDNS/Squid packages
  were copied from the previous release and verified against its
  `SHA256SUMS`.
- **Multiarch sync:** `tools/apt-server/sync-github-releases.sh` processed
  release `v4.3.2` (evidence
  `/var/lib/eblocker-vm/evidence/4.3.2/apt-sync/sync.log`), verified all 12
  assets against `SHA256SUMS`, replaced the package set in
  `/var/lib/eblocker-vm/debs` (12 `.deb` + `SHA256SUMS`) and republished
  `/var/lib/eblocker-apt/repo`; pool files are byte-identical to
  `/var/lib/eblocker-vm/debs` and all 12 package hashes match the table
  above (e.g. baseconfig
  `7b3e7679517b4085beb2369bd162e5358eef57c292f997bdeebb612f6c6d3183`,
  icapserver
  `33331ad7fcbed50f3a91704a78dd3fd963473bd528d4c891b8f80de0a0bb086d`,
  network-tools amd64
  `2b8dec14404f7c13ce681c6e21664d2949a381d5bcce01783636742d3fad475e` /
  arm64 `cf9a241a7198cade45a29846ad776f006e7e280e291e4718896ca2655e319af4`,
  lists `b7ca428127484593f2b04fda57eef0333e09634be8c2ef7b9fce0682e013acd9`).
  `gpgv` verifies `InRelease` with fingerprint
  `28196AD226A85F18512B06D26C9CD2931A932182`; `binary-amd64` and
  `binary-arm64` indexes contain 9 packages each (6 `all` + 3 native; app
  version `4.3.2.20261222033311`, CoreDNS `0.9-7`, network-tools `2.4.5`,
  lists `20261222033336`) and `Release` declares `Architectures: amd64 arm64`.
- **TLS/verification:** local CA (`https://10.0.17.138/eblocker`), ZeroSSL
  via LAN resolve (`https://apt-eblocker.clawsucht.eu/eblocker --resolve
  apt-eblocker.clawsucht.eu:443:10.0.17.138`) and the public ZeroSSL endpoint
  all returned HTTP 200 / `verify=0`; VM 106 and Pi 4 verified the updated
  APT state (`installed == candidate`, `apt-get update` exit 0 before/after
  reboot), and the VM/RPi image checks verified the signed multiarch indexes
  (`amd64` in the VM image/chroot, `arm64` in the Pi/RPi image).

## Release v4.3.1 final / GitHub release sync — build 4.3.1.20261221225203 (2026-12-22)

- **GitHub release `v4.3.1`:** 12 `.deb` assets + `SHA256SUMS`: 6
  `Architecture: all` packages (baseconfig, certificate-validator,
  icapserver, ui `4.3.1.20261221225203`; `eblocker-lists`
  `3.1.0~daily+20261221173314`; `eblocker-squid-common` `7.2-2`) plus
  `amd64`+`arm64` each for `eblocker-coredns` `0.9-7`,
  `eblocker-network-tools` `2.4.4` and `eblocker-squid` `7.2-2`.
  This release adds the DoH/DoT blocking (Firefox canary + 26 provider
  domains, client port 853 block), improved DNS diagnostics and
  hostname-based DoT/DoH servers with CoreDNS bootstrap resolvers. The
  assets were built locally (`workflows/eblocker/build-eblocker-packages.sh`
  plus CoreDNS `0.9-7` built via `build-external-packages.sh`; lists and
  native packages from the current 4.3.0 build) because GitHub Actions
  artifact uploads were still reporting the stale storage quota.
- **Multiarch sync:** `/var/lib/eblocker-vm/debs` holds the 12 matching `.deb`
  files and `SHA256SUMS`; `/var/lib/eblocker-apt/repo` pool files match those
  hashes. `gpgv` verifies `InRelease` with fingerprint
  `28196AD226A85F18512B06D26C9CD2931A932182`; `binary-amd64` and
  `binary-arm64` indexes contain 9 packages each (app version
  `4.3.1.20261221225203`, CoreDNS `0.9-7`, lists `20261221173314`) and
  `Release` declares `Architectures: amd64 arm64`.
- **TLS/verification:** local CA (`https://10.0.17.138/eblocker`) and ZeroSSL
  (`https://apt-eblocker.clawsucht.eu/eblocker`) serve the updated signed
  index.

## Release v4.3.0 final / GitHub release sync — build 4.3.0.20261221195124 (2026-12-21)

- **GitHub release `v4.3.0`:** 12 `.deb` assets + `SHA256SUMS`: 6
  `Architecture: all` packages (baseconfig, certificate-validator,
  icapserver, ui `4.3.0.20261221195124`; `eblocker-lists`
  `3.1.0~daily+20261221173314`; `eblocker-squid-common` `7.2-2`) plus
  `amd64`+`arm64` each for `eblocker-coredns` `0.9-6`,
  `eblocker-network-tools` `2.4.4` and `eblocker-squid` `7.2-2`.
  This final build contains the UI style/error-page/blocker-timeout fixes and
  the ICAP/TLS-forwarder event-loop hang fix; the assets were built locally
  (`workflows/eblocker/build-eblocker-packages.sh` plus existing CoreDNS
  `0.9-6` and native packages) because GitHub Actions artifact storage was
  exhausted by unrelated caches in another private repository.
- **Multiarch sync:** `/var/lib/eblocker-vm/debs` holds the 12 matching `.deb`
  files and `SHA256SUMS`; `/var/lib/eblocker-apt/repo` pool files match those
  hashes. `gpgv` verifies `InRelease` with fingerprint
  `28196AD226A85F18512B06D26C9CD2931A932182`; `binary-amd64` and
  `binary-arm64` indexes contain 9 packages each (app version
  `4.3.0.20261221195124`, CoreDNS `0.9-6`, lists `20261221173314`) and
  `Release` declares `Architectures: amd64 arm64`.
- **TLS/verification:** local CA (`https://10.0.17.138/eblocker`) and ZeroSSL
  (`https://apt-eblocker.clawsucht.eu/eblocker`) serve the updated signed index.

## Release v4.3.0 interim / GitHub release sync — build 4.3.0.20261221161218 (2026-12-21)

- **GitHub release `v4.3.0`:** 12 `.deb` assets + `SHA256SUMS`: 6
  `Architecture: all` packages (baseconfig, certificate-validator,
  icapserver, ui `4.3.0.20261221161218`; `eblocker-lists`
  `3.1.0~daily+20261221161308`; `eblocker-squid-common` `7.2-2`) plus
  `amd64`+`arm64` each for `eblocker-coredns` `0.9-5`,
  `eblocker-network-tools` `2.4.4` and `eblocker-squid` `7.2-2`.
- **Multiarch sync:** `/var/lib/eblocker-vm/debs` holds the 12 matching
  `.deb` files and `SHA256SUMS`; `/var/lib/eblocker-apt/repo` pool files match
  those hashes. `gpgv` verifies `InRelease` with fingerprint
  `28196AD226A85F18512B06D26C9CD2931A932182`; `binary-amd64` and
  `binary-arm64` indexes contain 9 packages each (app version
  `4.3.0.20261221161218`, CoreDNS `0.9-5`, lists `20261221161308`) and
  `Release` declares `Architectures: amd64 arm64`.
- **TLS/verification:** local CA (`https://10.0.17.138/eblocker`) and ZeroSSL
  (`apt-eblocker.clawsucht.eu` via `--resolve` and public) returned HTTP 200 /
  `verify=0` with certificate `CN=*.clawsucht.eu` / ZeroSSL ECC DV SSL CA 2
  (evidence:
  `/var/lib/eblocker-vm/evidence/4.3.0/vm-image-fresh/logs/01-apt-repo-check.log`
  and `01-apt-pool-check.log`).

## Release v4.2.0 / GitHub release sync — build 4.2.0.20261221103325 (2026-12-21)

- **GitHub release `v4.2.0` (latest):** tag `v4.2.0` resolves to source commit
  `0c852d6f`; the release assets were replaced with 12 `.deb` files for the
  final app build `4.2.0.20261221103325` (Splash-/Release-Notes update
  `b1508685`) + `SHA256SUMS`: 6 `Architecture: all` packages (app/UI/
  baseconfig/certificate-validator `4.2.0.20261221103325`, `eblocker-lists`
  `3.1.0~daily+20261221033125`, `eblocker-squid-common` `7.2-2`; plus
  `amd64`+`arm64` each for `eblocker-coredns` `0.9-4`,
  `eblocker-network-tools` `2.4.4` and `eblocker-squid` `7.2-2`).
- **Multiarch sync:** `tools/apt-server/sync-github-releases.sh` and
  `publish.sh` updated `/var/lib/eblocker-vm/debs` (12 `.deb` files +
  `SHA256SUMS`, hashes match release assets) and `/var/lib/eblocker-apt/repo`;
  `binary-amd64` and `binary-arm64` indexes contain 9 packages each (6 `all` +
  3 native, app version `4.2.0.20261221103325`), `Release` declares
  `Architectures: amd64 arm64`, and `InRelease`/`Release.gpg` verify with
  `gpgv`.
- **TLS/verification:** local CA (`https://10.0.17.138/eblocker`) and ZeroSSL
  (`https://apt-eblocker.clawsucht.eu` via `--resolve` and public) returned
  HTTP 200 / `verify=0` (fresh-overlay evidence for build `091835`:
  `/var/lib/eblocker-vm/evidence/new-build-4.2.0.20261221091835/fresh-overlay/REPORT.md`).
  The Pi 4 UI updater installed the four app packages from the HTTPS APT
  repository with an empty errors log (evidence:
  `/var/lib/eblocker-vm/evidence/pi4-4.2.0.20261221103325/REPORT.md`).
- **CI:** GitHub Actions `Verify` runs `50755170994` (`4a39bf9b`),
  `50768383300` (`0c852d6f`), `50773706677` (`b27e250b`) and `50781302841`
  (`b1508685`) are green.
