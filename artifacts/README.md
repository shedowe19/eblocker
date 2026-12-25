# Release image artifacts

The distributable final 4.6.4 VM images — app build `4.6.4.20261224160745`
(lists `3.1.0~daily+20261224161043`, `eblocker-coredns` `0.9-9` with CoreDNS
1.15.0 / Go 1.27.5 / go-redis 9.6.3, `eblocker-squid`/`-common`
`7.8-1+eblocker3`, `eblocker-network-tools` `2.4.5`, Unbound
`1.26.3-0+deb12u0.eblocker1`, Tor `0.4.9.18-1+deb12u0.eblocker1`, OpenSSH
client/common `1:10.6p2-1+deb12u0.eblocker1`, 29 backports) — are **not
committed to git** (binary images of 1.3–3.4 GiB each). The 4.6.7 final
release published packages (tag `v4.6.7`, app `4.6.7.20261225003923`, no
4.6.7 VM/RPi images); the 4.6.8 preparation builds no packages or images and
4.6.8 is the first release since 4.6.4 to build new VM/RPi images.
Retention keeps 4.6.8 (new) plus 4.6.4/4.6.3/4.6.2/4.6.0 (and the existing
RPi 4.5.2/4.2.0 images); 4.6.5, 4.6.6 and 4.6.7 had no own images. They live in:

* `/var/lib/eblocker-vm/images/`: VM images (`qcow2`, `vdi`, `vmdk`) and
  `SHA256SUMS` (12 lines covering the current 4.6.4 images plus the retained
  previous 4.6.3, 4.6.2 and 4.6.0 images; the legacy 4.2.0 VM images are
  retained in the same directory but are not listed in the current product
  manifest; the superseded 4.5.2 VM images were removed after the 4.6.0
  build);
* `/var/lib/eblocker-vm/images/rpi/`: Raspberry Pi ARM64 images and
  `SHA256SUMS` (managed/documented separately in
  [docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md); the current
  RPi image is `eblocker-rpi-4.6.4.20261224160745-arm64.img.xz`, with the
  previous `4.6.3.20261224050112`, `4.6.2.20261223222240`,
  `4.6.0.20261223171545` and `4.5.2.20261223155000` images and the legacy
  `4.2.0.20261221103325` image retained alongside it; `rpi/SHA256SUMS` has
  six lines covering 4.6.4, 4.6.3, 4.6.2, 4.6.0, 4.5.2 and 4.2.0,
  `sha256sum -c` 6/6 OK; the base Raspberry Pi OS image remains unchanged);
* the chat context folder
  `/root/.config/openchamber/chats/2026-12-18/session-e72c6495-acb8-4b1b-b32c-e0f56216e3bf/`:
  a copy of `eblocker-vm-4.6.4.20261224160745-amd64.qcow2`, the retained
  legacy `eblocker-vm-4.2.0.20261221103325-amd64.qcow2`, a copy of the
  `eblocker-rpi-4.6.4.20261224160745-arm64.img.xz` image, the retained legacy
  `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` image and a matching
  4-line `SHA256SUMS` (`sha256sum -c` 4/4 OK: VM 4.6.4 qcow2, VM 4.2.0 qcow2,
  RPi 4.6.4, RPi 4.2.0); the superseded context copies of the 4.6.3 VM
  qcow2 and the RPi 4.6.3 image were removed. `Corefile`,
  `eblocker-monorepo/`, `status`, `trufflehog.jsonl` and `trufflehog.log`
  in the context folder were left untouched. The 4.6.3/4.6.2/4.6.0 VM/RPi
  images and the RPi 4.5.2 image are retained under
  `/var/lib/eblocker-vm/images/` / `images/rpi/` only (not copied into the
  chat context folder). The combined 4-line list for the current release
  artifacts is `artifacts/SHA256SUMS` below (VM qcow2/vdi/vmdk + RPi 4.6.4).

Combined checksums (`artifacts/SHA256SUMS`, 4 lines; RPi image details in
[docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md)):

| File | Location | Size | SHA-256 |
| --- | --- | --- | --- |
| `eblocker-vm-4.6.4.20261224160745-amd64.qcow2` | `/var/lib/eblocker-vm/images/` (+ chat context copy) | 1,427,724,800 B (1.33 GiB) | `dcb7f34840c473af71e6c76edaf6790dea7429700f94cd58c4d5df4234a065aa` |
| `eblocker-vm-4.6.4.20261224160745-amd64.vdi` | `/var/lib/eblocker-vm/images/` | 3,405,812,224 B (3.17 GiB) | `d92069b64280f1693f8942557b7defe74163ec4febade622561b2dc2784efc00` |
| `eblocker-vm-4.6.4.20261224160745-amd64.vmdk` | `/var/lib/eblocker-vm/images/` | 1,391,690,240 B (1.30 GiB) | `ec8e9087167c549edba864ca5a07c6ffb0d6c7685e3a31d5b0adfa26dc2e54d1` |
| `eblocker-rpi-4.6.4.20261224160745-arm64.img.xz` | `/var/lib/eblocker-vm/images/rpi/` (+ chat context copy) | 1,067,259,988 B (1,017.8 MiB; raw 7,054,819,328 B / 6,728.0 MiB) | `b025528d9d67560108e76d32526faf6fb6aadcdb1fc435bccedda31e2db06617` |

VM images: 9 GiB virtual disk (`9,663,676,416` bytes), standalone (no backing
file), all three formats pass `sha256sum -c SHA256SUMS` (12/12 with the
retained 4.6.3, 4.6.2 and 4.6.0 entries) and pass `qemu-img check`
("No errors were found on the image."). The fresh-overlay verification
**PASS** on a disposable qcow2 overlay (`vm464pre2-20261224`, 4096 MiB RAM,
2 vCPU, QEMU user-mode networking, base port 26600, base image read-only,
base image SHA-256
`bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`
unchanged; **765/765 checks PASS, 0 FAIL**, Run 2 canonical) applies to build
**`4.6.4.20261224160745`**: firstboot **21/21** pre and **20/20** post
(`--allow-ssl-enabled`), guest-state baseline **140/140** pre / **143/143**
post / **143/143** final, **408 packages**, kernel
`6.1.0-59-cloud-amd64`, **0 failed units**, 0 OOM; `unbound-resolvconf`
masked/inactive and `RESOLVCONF=false`; services icapserver, squid,
certvalidator, eblocker-coredns, unbound, eblocker-tls-forwarder,
**eblocker-quic-proxy**, **eblocker-quic-proxy.path**, redis-server,
arpread, arpwrite; lists `20261224161043`; Squid 7.8
(`7.8-1+eblocker3`) listeners 3128/3130/3132 with active
`acl ipv4clients src ipv4` (no active `0.0.0.0/0` ACL rule, 0
`0.0.0.0/0` warnings) and QUIC proxy UDP `:3140`; CoreDNS **0.9-9**
(`CoreDNS-1.15.0`, `go1.27.5`, go-redis `v9.6.3`) passes normal resolution
and the NXDOMAIN canaries (`use-application-dns.net`, provider canary
`dns.google`); OpenSSH client/common Backport
`1:10.6p2-1+deb12u0.eblocker1` installed, no `sshd`/`/etc/ssh`; UI 4.6.4
with Shedowe Edition/About/Legal/HelpCenter (4 categories/15 topics),
toolbar badge contrast **6.34:1** in light and dark, Splash/Message-Center
4.6.4, navigation **42/42**, Update UI (`4.6.4`, lists
`2026-12-24-16-10-43`, `No updates available`), HTTPS Shield defaults
`OFF/false/OFF`, VirusTotal `NONE`; hardening **15/15** pre, **17/17**
post/final (pre-SSL QUIC proxy inactive/condition-skipped with no UDP
listener and `missingCa=0`; automatic start via `eblocker-quic-proxy.path`
after `ssl-enable` in 0.32 s; Squid postinst guard/ACL); **system suite
47/47** pre and post (API smoke 23, Shield defaults 4, VirusTotal API 11,
APT 5, CoreDNS 4); UI **61/61** pre and **63/63** post (branding/help 14,
badge 2, Splash 2, Messages 1, navigation 42; post plus Update 2); artifact
checks **15/15** pre/post; real reboot and persistence (boot ID
`5bf51cac-6eef-485e-b54c-4920767e1b8d` → `2920f4ea-d5d7-4552-8db9-554862ac101b`;
HTTP/HTTPS `/settings/` 200 after 30.7 s / 34.0 s; post=final baseline
143/143; Squid/QUIC/CoreDNS/Certvalidator/Unbound/TLS-Forwarder
`NRestarts=0`; SSL key inventory post=final identical, 8 files); cleanup
PASS; evidence `/var/lib/eblocker-vm/evidence/4.6.4/vm-image-final/REPORT.md`.
Run 1 (transparently archived under
`vm-image-final/backup/run1-vm464fin-20261224/`) hit a slow Certvalidator
first initialization: `wait-for-certvalidator` timed out after 60 s and
Squid recovered automatically via `Restart=on-failure` (`NRestarts=1`;
post-reboot `NRestarts=0`); this was not a fresh-install deadlock, and Run 2
was clean with `NRestarts=0` from cold boot. A minor post-build repo-script
limitation was handled without changing the script: `build-vm-image.sh`
rewrote `images/SHA256SUMS` with only the 3 new lines, so the 9 existing
lines were restored from `pre-images-SHA256SUMS.txt` and the 3 new 4.6.4
lines appended (`12` entries, `12/12 OK`). Build script was byte-identical to
the repo (`build/build-vm-image.sh.repo-unchanged`).

Included changes of this build (commits on `main` @ `5cbb403a`, tag
`v4.6.4`): PR #38 build-script hardening and first-start races
(`9010a32d`/`bb6b0dfe`, merged `01ed8610`: VM/RPi build harness fixes,
QUIC `ConditionPathExists` + `eblocker-quic-proxy.path` `PathChanged`, Squid
`--no-start`/keystore guard/minimal `http_port 3128` placeholder config,
OpenSSH-10.6 `grep -qix` RPi checks), PR #37 legacy cleanup (`b611b1f7`,
`docs/LEGACY.md`, RestExpress/Ruby archived, Guava 33.8.0-jre in
`eblocker-lists`, go-redis 9.7.3 in the environment simulator, unused
Cling/commons-lang entries removed, PRs #29–#31 closed, 27 legacy alerts
dismissed), CoreDNS `0.9-9` and Squid/-common `7.8-1+eblocker3` package
bumps, and dependency updates since 4.6.3 (#15–#23/#25/#27/#28/#34/#35).
All 4.6.3 contents remain included (toolbar badge contrast **6.34:1**,
Raspberry Pi first-boot root auto-expand), all 4.6.2 contents (Shedowe
Edition branding and disclaimer, rewritten About/Legal pages without
donation links, sidebar donation CTA removed, integrated offline help with
4 categories and 15 topics), all 4.6.1 fixes (Squid
`certvalidator` ordering/wait helper `wait-for-certvalidator`, CoreDNS
`0.9-8` history), 4.6.0 contents (PR #492 content lists/element-hiding/picker,
GitHub-CORS dynamic-`import()` fix, Debian 12 security backports Unbound
1.26.3/Tor 0.4.9.18/OpenSSH 10.6p2, Squid 7.8 FTP deny) and the retained
4.5.x/4.4.x/4.3.x protections (status filter, dark mode across all five Vue
SPAs, QUIC/HTTP3-MITM, ZIP scan, VirusTotal key UI, Squid `macssl` ACL fix).

Release `v4.6.4` (annotated tag object
`c1badf71a7c58129cc1c4e9b16db003fd16e8d04` dereferencing to commit
`5cbb403aab61b44d3ce02fd26c7995643e10e49e`, the `release/4.6.4` merge into
`main`; `main` at `5cbb403a`) was published latest on
2026-12-24T16:18:40Z as GitHub Release ID `496343035`, `draft=false`,
`prerelease=false`, with **42 assets** = 41 `.deb` files + `SHA256SUMS`
(4,684 B, SHA-256
`ce57a8f2cb4e7087c08e0aa45e04b3de7439c78bf60d254c4df5a01b51b7811f`;
`sha256sum -c` 41/41 OK; 42 assets total 245,944,280 B). The release was
built and published by the `Release packages` workflow run `51621167443`
(`completed/success`, 2026-12-24T16:06:07Z–16:18:45Z, tag `v4.6.4`), which
transfers each build leg's packages via GitHub Actions artifacts (7-day
retention) and publishes the 41-package bundle. Release notes were set
(`eBlockerOS 4.6.4 – Shedowe Edition`, Full Changelog
`v4.6.3...v4.6.4`, link `v4.6.4`); assets were untouched by the note edit
(Release body 2,558 B equals `release-notes.md`). Packages: app/UI/
baseconfig/certificate-validator `4.6.4.20261224160745`; lists
`3.1.0~daily+20261224161043` (GitHub hosts the filename normalized from `~`
to `.`, canonicalized in `final-release-4.6.4/`); CoreDNS `0.9-9`
amd64/arm64 rebuilt by the workflow (CoreDNS 1.15.0/Go 1.27.5, go-redis
9.6.3); network-tools `2.4.5` amd64/arm64 (byte-identical to 4.6.3 and
4.6.2); Squid/-common `7.8-1+eblocker3` amd64/arm64/all; 29 security
backports (Unbound 1.26.3, Tor 0.4.9.18, OpenSSH 10.6p2; versions equal to
4.6.3 and 4.6.2, 29/29 byte-identical to 4.6.3 and 24/29 byte-identical to
4.6.2). The canonical 41-package set is
`/var/lib/eblocker-vm/final-release-4.6.4/` (41 `.deb` + `SHA256SUMS`,
41/41 OK). The APT sync of `v4.6.4` populated the signed multiarch
repository (`binary-amd64` and `binary-arm64`, 24 stanzas each, 41 unique
pool `.deb` files byte-identical to `final-release-4.6.4`, **553 checks
OK**, 0 old 4.6.3/4.6.2/`0.9-8`/`eblocker2`/old-lists entries, `gpgv` key
`28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA + ZeroSSL HTTP 200
`verify=0`, `apt-get update`/install simulation PASS with 234 newly
installed in the simulation); details in
[docs/APT_SERVER.md](../docs/APT_SERVER.md) and
`/var/lib/eblocker-vm/evidence/4.6.4/release-apt/REPORT.md`.

Local/prep verification recorded **2998** Java tests (2917
`eblocker-icapserver` incl. 7 skipped + 81 `eblocker-certificate-validator`;
0 failures/errors), UI **578** tests in **46** files, typecheck and all five
SPAs built, CI helper tests (release assets 6/6, CoreDNS 4/4/5/5, Squid
6/6, QUIC unit 5/5, summarize 8/8, unittest 8/8), APT tests, Go tests for
CoreDNS/TLS forwarder/QUIC proxy, RPi auto-expand loop test and
`git diff --check`; evidence
`/var/lib/eblocker-vm/evidence/4.6.4/prep/REPORT.md`. Legacy cleanup
evidence: `/var/lib/eblocker-vm/evidence/4.6.4/legacy-deps/REPORT.md`.

Proxmox VM 106 (`10.0.17.90`) was updated via APT from
`4.6.3.20261224050112` to `4.6.4.20261224160745` with exactly 9 upgrades
(eight eBlocker packages: app/UI/baseconfig/certvalidator, lists
`3.1.0~daily+20261224161043`, CoreDNS `0.9-9`, Squid/-common
`7.8-1+eblocker3`; plus Debian-Security `libc-ares2`
`1.18.1-3+deb12u1`), 0 new installs/removals, explicit reboot downtime
25.3 s, 0 failed units, 0 Squid boot-race lines, and passed **43/43 checks
PASS, 0 FAIL**: QUIC Path-Unit/Missing-CA test **18/18**, Squid/CoreDNS
autostart, toolbar badge **6.34:1** light+dark, Shedowe
branding/About/Legal/HelpCenter 14/14, Splash/Message-Center 4.6.4, status
filter 19/19, dark mode 14/14 (min. contrast 4.71:1), GitHub-CORS protocol
20/20 + browser 56/56 (42 top-level + 14 dynamic chunks), PR #492 API 16/16
+ UI 12/12, HTTPS Shield 4/4, 4.4.1 fixes 5/5, ZIP 9/9, Twitch 4/4,
QUIC/HTTP3 14/14, ICAP/TLS 8/8, filter smoke 52/52 + C516 10/10, domain
format 10/10, CoreDNS NXDOMAIN 3/3, port 853 3/3, Secure DNS 8/8, hostname
DoT/DoH 8/8, navigation 42/42, E2E 20 pass/1 skip/0 fail, Backup v7, APT
host+guest, API smoke 22/22; cleanup `OFF/false/OFF`, baseline 15 devices/17
users/8 profiles/19 blockers/14 filterlists/7 patterns; evidence
`/var/lib/eblocker-vm/evidence/4.6.4/vm106-final/REPORT.md`. The Pi 4 was
updated in place via APT from `4.6.3.20261224050112` with exactly 9 upgrades
(the same 8 eBlocker packages plus `libc-ares2`), two planned reboots
(automatic Squid start via `wait-for-certvalidator` status 0, 10 core
services active/running/enabled, `NRestarts=0`, 0 boot-race lines), and
passed **258/258 checks PASS, 0 FAIL** plus E2E **20 pass/1 skip/0 fail**:
badge contrast **6.34:1** light+dark, branding/About/Legal/HelpCenter
14/14, dark mode 14/14, status filter 19/19, Splash/Message-Center 4.6.4,
navigation 42/42, CoreDNS 14/14, Secure DNS 6/6, port 853/ICAP 6/6
(300/300 OPTIONS), filter smoke 17/17, Backup v7 9/9, APT 6/6, PR #492
17/17, GitHub-CORS curl 8/8 + browser 6/6 (42/42 initial + 14/14 dynamic
chunks); QUIC proxy active/running/enabled, triggered by
`eblocker-quic-proxy.path`, UDP `:3140`; baseline **13 devices/15 users/8
profiles/14 filterlists/19 blockers/7 patterns** (the real LAN device
`Shedowe-WLP`/User 169 was added since 4.6.3 and preserved; normalized
baseline hash before==after
`80906abc22daf0028129fd0786c122e887147e640ded366d7e69f4fc29aa5e73`);
kernel **`6.18.70-v8+`** and root partition **235G**
(`/dev/mmcblk0p2` 255,324,061,696 B) unchanged; evidence
`/var/lib/eblocker-vm/evidence/4.6.4/rpi-final/REPORT.md`.

RPi image `eblocker-rpi-4.6.4.20261224160745-arm64.img.xz` is
1,067,259,988 B (1,017.8 MiB compressed; raw 7,054,819,328 B / 6,728.0 MiB,
raw SHA-256
`ff822708b2e370907ad6bd01a5d5335a9aac43a16d4e59dfafab576a13e0790d`) with
SHA-256
`b025528d9d67560108e76d32526faf6fb6aadcdb1fc435bccedda31e2db06617`;
offline/chroot verification **500 OK, 0 FAIL** (`rpi/verify-run.log`,
`verify-summary.txt`, exit 0; all 4.6.3 checks version-adjusted plus new
4.6.4 checks for QUIC CA-gating/Path-Unit, Squid unit/postinst/placeholder
config, 42-asset set and 6-line retention; no hardware boot of the new image
file was performed). Kernel in the image remains
**`6.12.25+rpt-rpi-v8`/`-2712`** (`linux-image-rpi-v8
1:6.12.25-1+rpt1`, `EBLOCKER_RPI_APT_UPGRADE=none`; target `6.12.119` not
included; 210 pending base upgrades in chroot simulation: 19 kernel/Raspi, 0
eBlocker, 1 `ssh` metapackage). Auto-expand is installed and enabled in the
fresh image (script/unit byte-identical to repo, marker absent) and passed
the mounted-image loop test (`tests/rpi/test-expand-root.sh`: p2
12,713,984 → 21,102,592 sectors on the +4 GiB copy, p1/MBR/Disk-ID unchanged,
idempotence runs 2/3, FSCK clean, Exit 0 `ALL CHECKS PASSED`). The image was
built with the **unmodified repository script** `tools/rpi/build-rpi-image.sh`
(SHA-256
`b71c1934aaa5845a921e3b392388f16ea109c86c1a162a082b433d9f1b34a82d`,
including the OpenSSH-10.6 `grep -qix` fix and QUIC path-unit checks/enable);
no temporary script copy or patch was needed. RPi retention is 4.6.4 + 4.6.3
+ 4.6.2 + 4.6.0 + 4.5.2 + 4.2.0 (`rpi/SHA256SUMS` 6 lines, 6/6 OK); no
hardware boot of the 4.6.4 image file. Evidence
`/var/lib/eblocker-vm/evidence/4.6.4/rpi-image-final/REPORT.md`.

The chat context folder holds the 4.6.4 VM qcow2, the retained 4.2.0 VM
qcow2, the 4.6.4 RPi image, the retained 4.2.0 RPi image and a matching
4-line `SHA256SUMS` (`sha256sum -c` 4/4 OK); the superseded context copies of
the 4.6.3 VM qcow2 and RPi 4.6.3 image were removed. `Corefile`,
`eblocker-monorepo/`, `status`, `trufflehog.jsonl` and `trufflehog.log` were
not modified. Product images under `/var/lib/eblocker-vm/images/` were not
modified by this documentation/context task (only read-only verified; the
4.6.4 images were produced by the earlier image tasks).

Retained previous/legacy artifacts (not deleted; not part of the current
`artifacts/SHA256SUMS` and present in `/var/lib/eblocker-vm/images/` or
`/var/lib/eblocker-vm/images/rpi/`; only the 4.2.0 qcow2/RPi files are also
in the context folder):

| File | Size | SHA-256 |
| --- | --- | --- |
| `eblocker-vm-4.6.3.20261224050112-amd64.qcow2` | 1,342,570,496 B | `6e0bcbd7b771b6b9d3ef418174d81bcdf41272d2c66327633dfe29565c2042bb` |
| `eblocker-vm-4.6.3.20261224050112-amd64.vdi` | 3,145,765,376 B | `166e5882f6ac4e339e360ec1ba6d9f45a08ba090b80a2417ef718b7a21cc201b` |
| `eblocker-vm-4.6.3.20261224050112-amd64.vmdk` | 1,308,200,448 B | `70a306f9a46a00cd1e65336b8b37bcdf56fc28754599c9c963ff33aeb88b33e6` |
| `eblocker-vm-4.6.2.20261223222240-amd64.qcow2` | 1,320,026,112 B | `d35440870de34ca86284f6df143b407777a2c3235cded040eee537e308678e53` |
| `eblocker-vm-4.6.2.20261223222240-amd64.vdi` | 3,053,490,688 B | `14078abf508548019b0efc44ac043e9de05ebd0041cc0e6350c1bc88b699092e` |
| `eblocker-vm-4.6.2.20261223222240-amd64.vmdk` | 1,286,705,152 B | `888abdf9f8b1e13fc5f20f1ce656349e27e0a19291e2ec780ca418e5983bc6d5` |
| `eblocker-vm-4.6.0.20261223171545-amd64.qcow2` | 1,280,245,760 B | `c2f150b232023c76855680554ed4dc8cd9e03420b2e5e08f20589bc4ee012990` |
| `eblocker-vm-4.6.0.20261223171545-amd64.vdi` | 2,964,361,728 B | `83ac84b717e4d0cfcd7ec018ae762961cbbd0eb4c1b1f92cd5f5621552e4d647` |
| `eblocker-vm-4.6.0.20261223171545-amd64.vmdk` | 1,246,587,904 B | `fb38ff3e16a84cc1b92a01cae2f5b943678eda4f1e7a8ac81cab97de3f7ef463` |
| `eblocker-vm-4.2.0.20261221103325-amd64.qcow2` | 1,334,312,960 B | `f086640fd227ca3926b43a8323d5c5556f08a0119db42d075d5ec38bfaf1e1b5` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vdi` | 3,128,988,160 B | `7487aa9d891147805b44949196b8752fee809d1226b4eea9d582d3a15529dd1e` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vmdk` | 1,301,050,880 B | `d8c13c84d402e6f8e7fde719e0ec3756055e16c5ef4802b004d38f981cf169f1` |
| `eblocker-rpi-4.6.3.20261224050112-arm64.img.xz` | 1,068,421,852 B | `f337e58bf720012b788faf41bbeb544ba983d7cea80058c3f3d11efdd36d8a3a` |
| `eblocker-rpi-4.6.2.20261223222240-arm64.img.xz` | 1,081,919,736 B | `9e3dd76af64e5b7cc2597fb5102b86c13d98bf31d716fffd5b16e4266c49d493` |
| `eblocker-rpi-4.6.0.20261223171545-arm64.img.xz` | 1,069,751,576 B | `7f60205609756f74e2eaac7e2983edb68f734c1387e0761dcfddba663d878141` |
| `eblocker-rpi-4.5.2.20261223155000-arm64.img.xz` | 1,056,824,680 B | `0b2db212c26fc2a3cfee78670e23fce4cdf06b2a924d40751c200ec1b81ed982` |
| `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` | 1,047,816,224 B | `bc76e37136e9e461ecf025411dc476539e18e9aba4d24a3f7eac6e855e027d67` |

(Reason: retention keeps the previous 4.6.3, 4.6.2 and 4.6.0 images, the
legacy 4.2.0 VM/RPi images and the RPi 4.5.2 image; the superseded 4.5.2 VM
images and RPi 4.5.1 image were removed earlier. The product
`images/SHA256SUMS` 12 lines cover 4.6.4 + 4.6.3 + 4.6.2 + 4.6.0;
`rpi/SHA256SUMS` 6 lines cover 4.6.4 + 4.6.3 + 4.6.2 + 4.6.0 + 4.5.2 +
4.2.0; both pass `sha256sum -c` 12/12 and 6/6.)

Rebuild the VM image with `tools/vm/build-vm-image.sh` using
`TMPDIR=/var/lib/eblocker-vm/tmp` and
`EBLOCKER_EXPECTED_VERSION=4.6.4.20261224160745`; the version guard is
derived from `eblocker-parent/pom.xml` (`^4\.6\.4\.[0-9]{14}$`). The final
4.6.4 VM image was built with the unchanged repository script (no temporary
copy or patch); after the build restore the retained `SHA256SUMS` lines and
append the three new 4.6.4 lines as documented in
[docs/VM_IMAGE.md](../docs/VM_IMAGE.md).

## Post-release state and follow-ups (4.6.4)

After PR #37/#38 and the 4.6.4 release, the current GitHub Dependabot state
(checked via `gh api repos/shedowe19/eblocker/dependabot/alerts`: 1 open, 27
dismissed `not_used`, 5 fixed/auto-closed from the PR #37 fixes) has **one
open low-severity alert** (#71, `github.com/redis/go-redis/v9` in
`subprojects/eblocker-environment-simulator/go.mod`); `main` already pins
`v9.7.3`, and GitHub's dependency-graph rescan/auto-close is still pending.
This alert was not dismissed. Two Dependabot PRs remain open and are not part
of 4.6.4: #39 (npm minor/patch group in `eblocker-ui`) and #40
(`maven-source-plugin` 3.4.0 → 3.5.0). Historical 4.6.3 release/verification
records and the 4.6.4 preparation evidence remain in `CHANGELOG.md`, the
dedicated docs and `/var/lib/eblocker-vm/evidence/{4.6.3,4.6.4}/`.

Open follow-ups: RPi standard-kernel/base-OS `dist-upgrade` remains a manual
follow-up (`6.12.25` standard kernel kept; 210 pending base upgrades: 19
kernel/Raspi, 0 eBlocker, 1 `ssh` metapackage); Squid template expansion
intentionally stays in `icapserver`/`squid_reconfigure`; IPv6 end-to-end
testing remains external; trademark/legal review remains an operator point;
the splash outro still contains a historical upstream donation link
(About/Legal/Sidebar/HelpCenter are donation-free); GitHub rescan of the
remaining low Dependabot alert is pending.

### 4.6.8 preparation (not released; no artifacts built)

The 4.6.8 preparation on `release/4.6.8` (base `origin/main` `631fb156`,
Merge PR #50; contains PR #49) contains PR #49 (`9f06212c`; commits
`eeaff768`, `f9c39dcb`, `d0cbb250`): the Controlbar formats blocked request
URLs readably/decoded/structured (`blockedUrlFormat.ts`, `BlockedUrlParams.vue`,
`FiltersMenu.vue`, `controlbar.css`): origin/path prominent, parameter rows
and fragments separate, decoding per component/parameter, nested values such
as `ddforward` up to two levels, values over 120 characters shortened with
the full masked value in `title`, and sensitive parameter names, JWT-like
values, long hex/Base64 tokens, path tokens, credentials and fragments masked
as `••••` before rendering so raw tokens never reach DOM/title/aria (no new
i18n keys; UI **597 tests in 47 files**, typecheck, five SPAs, browser
evidence Light/EN, Dark/DE, Ads, no token leak, 0 errors). PR #50 (`631fb156`;
`db53299c`) fixes the Squid `missing_content_type` ACL: the quoted
`rep_mime_type "^$"` was interpreted by Squid 7.8 as a file path/empty ACL
and matched never, letting no-Content-Type responses bypass the download gate
on the Squid RESPMOD fallback; the unquoted `rep_mime_type ^$` now matches
missing/empty Content-Type (`download_response any-of`/dynamic allow
unchanged: `STANDARD`/`STRICT` only, `OFF` HTML-only; JUnit
`SquidStaticConfigTest`/`SquidConfigControllerTest`, Maven **2964 icapserver
tests (7 skipped) + 86 certvalidator**, VM106 live before/after **32/32**
checks: `/no-ct/eicar`, `/no-ct/eicar.bin`, `/no-ct/eicar.com`, `text/plain`,
octet-stream, attachment, `.com`, EICAR ZIP and `secure.eicar.org/eicar.com`
blocked, harmless downloads/video unchanged, baseline restored).
Project version is `4.6.8` (POMs/package/lockfile and `eblocker-lists`
dependency `eblocker-icapserver:4.6.8`); `eblocker-squid`/`-common` stay
`7.8-1+eblocker4`, `eblocker-coredns` `0.9-9`, `eblocker-network-tools`
`2.4.5` and the 29 backports unchanged. DE/EN 4.6.8 release
notes/splash/message center link `v4.6.8` (Full-Changelog
`v4.6.7...v4.6.8`) and describe PR #49 and PR #50 plus the history note that
4.6.7 (download gate, Controlbar details) and 4.6.6 (WebSocket/WebTransport
handshake fix) and older contents remain included. No 4.6.8 packages, images
or artifacts were built by the prep step; the existing 4.6.7/4.6.6/4.6.5/
4.6.4 artifacts, images and hashes remain unchanged. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.8/prep/REPORT.md`,
`/var/lib/eblocker-vm/evidence/4.6.8/controlbar-url-display/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.6.8/squid-missing-ct/REPORT.md`.

### 4.6.7 final release (historical; packages released, no 4.6.7 images built)

The 4.6.7 preparation on `release/4.6.7` (base `origin/main` `212e721c`,
Merge PR #48; contains PR #47) contains PR #47 (`72599a33`, `01f01956`) and
PR #48 (`440f9d2d`, test fix `bf1dedcf`): download protection
now reaches ICAP RESPMOD through Squid for responses without `Content-Type`
(e.g. real `secure.eicar.org/eicar.com`), `text/plain`, `Content-Disposition:
attachment` and dangerous/archive/document URL suffixes; `squid.static`
defines `missing_content_type` (quoted `"^$"` in 4.6.7, fixed to unquoted
`^$` in 4.6.8 PR #50), `content_disposition_attachment`,
`download_extension` and `download_response` ACLs, the dynamic
`allow download_response` rule is active only for `STANDARD`/`STRICT`
(`OFF` HTML-only), Squid mimetypes include `text/plain` and download
content-type aliases, and mode changes rewrite `squid.conf`. `eblocker-quic-proxy`
matches the candidate set over QUIC/HTTP3 (bounded by `-max-icap-body`,
large media streaming, ICAP errors fail closed, tunnel/CONNECT paths
unchanged). EICAR test files, archives and documents are inspected again.
PR #48 adds accessible Controlbar Tracker/Ads domain rows that expand to
show the exact blocked request URLs per domain (path/query/fragment,
keyboard Enter/Space, long-URL wrapping, dark/light styling; UI-only, no
backend change), with the HelpCenter close-listener test fix (46 files /
586 UI tests). Project version was `4.6.7` (POMs/package/lockfile and
`eblocker-lists` dependency `eblocker-icapserver:4.6.7`); `eblocker-squid`/
`-common` stayed `7.8-1+eblocker4`, `eblocker-coredns` `0.9-9`,
`eblocker-network-tools` `2.4.5` and the 29 backports unchanged. DE/EN 4.6.7
release notes/splash/message center linked `v4.6.7` (Full-Changelog
`v4.6.6...v4.6.7`). The final 4.6.7 release followed: tag `v4.6.7`
(annotated tag object `64644975…`) on merge `cc1e60f3`, GitHub Release ID
`496773484`, 42 assets, Release packages run `51695314761` `success`;
app/UI/baseconfig/certificate-validator `4.6.7.20261225003923`, lists
`3.1.0~daily+20261225004323`, CoreDNS `0.9-9`, Squid/-common
`7.8-1+eblocker4`, network-tools `2.4.5`, 29 backports; APT sync 502 checks,
41/41 byte-identical, `SHA256SUMS` `9ab47e57…`; VM106 final 42/43 (the
single FAIL was the quoted `missing_content_type` ACL, fixed by PR #50 in
4.6.8), RPi live 289/289. No 4.6.7 VM/RPi image was built and the existing
4.6.6/4.6.5/4.6.4 artifacts, images and hashes remain unchanged; evidence:
`/var/lib/eblocker-vm/evidence/4.6.7/{prep,release-apt,vm106-final,rpi-final,download-gating,controlbar-details}/REPORT.md`.

### 4.6.6 final release (historical; packages released, no 4.6.6 images built)

The 4.6.6 release on `release/4.6.6` (base `origin/main` `3ad9284e`, Merge
PR #46) contained PR #46 (`6bb07287`, `73cf2044`): WebSocket/WebTransport
handshakes through the real eBlocker ICAP fixed in `eblocker-icapserver` and
`eblocker-quic-proxy`. The release followed as tag `v4.6.6` (annotated tag
object `7c60b09a…` on merge `d23a77b7`, GitHub Release `496713417`, 42
assets; app/UI/baseconfig/certificate-validator `4.6.6.20261224231230`,
lists `3.1.0~daily+20261224231603`, Squid/-common `7.8-1+eblocker4`, CoreDNS
`0.9-9`, network-tools `2.4.5`, 29 backports; APT sync 502 checks, 41/41
byte-identical; `SHA256SUMS` `391c960b…`). No 4.6.6 packages, images or
artifacts were built by the prep step; the package release followed and no
4.6.6 images were built. The existing 4.6.5/4.6.4 artifacts, images and
hashes remain unchanged; evidence:
`/var/lib/eblocker-vm/evidence/4.6.6/{prep,release-apt,quic-ws-fix}/REPORT.md`.

### 4.6.5 final release (historical; packages released, no 4.6.5 images built)

After the 4.6.4 release, PR #39 (`f383d8f1`, npm minor/patch group: Vite
8.4.5, vue-tsc 3.4.4) and PR #40 (`32125660`, maven-source-plugin 3.5.0)
merged, followed by PR #42 (`0c60ea5d`, Squid first-boot timeout hardening:
wait-for-certvalidator 240 s, `TimeoutStartSec=300s`, package
`eblocker-squid`/`eblocker-squid-common 7.8-1+eblocker4`), PR #43
(`cd600e67`, IPv6 NDP/ICAP session race fix and certvalidator CRL/OCSP
address fallback IPv4-first plus `eblocker-coredns` ordering), PR #44
(`c2ad5304`, QUIC/HTTP3 WebSocket/WebTransport Extended CONNECT via ICAP,
0-RTT rejection 425, ECH retry_configs, webtransport-go v0.12.0, rebuilt
static amd64/arm64 binaries) and PR #45 (`f89a1b5b`, HttpsShieldArchiveScanner
for ZIP/RAR4-5/7z/TAR/GZIP/BZIP2/XZ, nested depth 3, OOXML/ODF/EPUB,
STANDARD/STRICT limits, Squid MIME forwarding, new Java deps
commons-compress 1.28.0, xz 1.12, junrar 8.1.2), bringing `main` to
`f89a1b5b`. The 4.6.5 release (tag `v4.6.5`/merge `1c568fda`, GitHub Release
`496638353`, 42 assets) bumps the application version to `4.6.5`
(`4.6.5.20261224213254`), keeps `eblocker-coredns 0.9-9` and
`eblocker-network-tools 2.4.5` unchanged (29 backports unchanged) and uses
Squid/-common `7.8-1+eblocker4` plus lists
`3.1.0~daily+20261224213613`, with DE/EN 4.6.5 release
notes/splash/message center (link `v4.6.5`). APT sync/verification
(502 checks) and VM106/Pi live verification followed; the only 4.6.5
VM106 failure (WebSocket tunnel closing after the handshake) is fixed by
PR #46 in 4.6.6. The 4.6.5 prep task built no images or packages; the
4.6.5 package release followed separately, and no 4.6.5 images were built.
The 4.6.4 artifact hashes/records above remain unchanged. Evidence:
`/var/lib/eblocker-vm/evidence/4.6.5/prep/REPORT.md` and
`/var/lib/eblocker-vm/evidence/4.6.5/release-apt/REPORT.md`.
