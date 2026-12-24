# Release image artifacts

The distributable final 4.6.3 VM images — app build `4.6.3.20261224050112`
(lists `3.1.0~daily+20261224050524`, `eblocker-coredns` `0.9-8` rebuilt by
the release workflow with CoreDNS 1.15.0 / Go 1.27.5,
`eblocker-squid`/`-common` `7.8-1+eblocker2`, `eblocker-network-tools`
`2.4.5`, Unbound `1.26.3-0+deb12u0.eblocker1`, Tor
`0.4.9.18-1+deb12u0.eblocker1`, OpenSSH client/common
`1:10.6p2-1+deb12u0.eblocker1`) — are **not committed to git** (binary
images of 1.2–3.0 GiB each). They live in:

* `/var/lib/eblocker-vm/images/`: VM images (`qcow2`, `vdi`, `vmdk`) and
  `SHA256SUMS` (9 lines covering the current 4.6.3 images plus the retained
  previous 4.6.2 and 4.6.0 images; the legacy 4.2.0 VM images are retained
  in the same directory but are not listed in the current product manifest;
  the superseded 4.5.2 VM images were removed after the 4.6.0 build);
* `/var/lib/eblocker-vm/images/rpi/`: Raspberry Pi ARM64 images and
  `SHA256SUMS` (managed/documented separately in
  [docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md); the current
  RPi image is `eblocker-rpi-4.6.3.20261224050112-arm64.img.xz`, with the
  previous `4.6.2.20261223222240`, `4.6.0.20261223171545` and
  `4.5.2.20261223155000` images and the legacy `4.2.0.20261221103325` image
  retained alongside it; `rpi/SHA256SUMS` has five lines covering 4.6.3,
  4.6.2, 4.6.0, 4.5.2 and 4.2.0, `sha256sum -c` 5/5 OK; the base Raspberry
  Pi OS image remains unchanged);
* the chat context folder
  `/root/.config/openchamber/chats/2026-12-18/session-e72c6495-acb8-4b1b-b32c-e0f56216e3bf/`:
  a copy of `eblocker-vm-4.6.3.20261224050112-amd64.qcow2`, the retained
  legacy `eblocker-vm-4.2.0.20261221103325-amd64.qcow2`, a copy of the
  `eblocker-rpi-4.6.3.20261224050112-arm64.img.xz` image, the retained legacy
  `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` image and a matching
  4-line `SHA256SUMS` (`sha256sum -c` 4/4 OK: VM 4.6.3 qcow2, VM 4.2.0 qcow2,
  RPi 4.6.3, RPi 4.2.0); the superseded context copies of the 4.5.2 VM
  qcow2 and the RPi 4.5.2 image were removed (the VM 4.5.2 images were
  already removed from the product directory; the RPi 4.5.2 image remains
  only under `/var/lib/eblocker-vm/images/rpi/`). `Corefile`,
  `eblocker-monorepo/`, `status` and the `trufflehog.*` files in the context
  folder were left untouched. The 4.6.2 and 4.6.0 VM/RPi images and the RPi
  4.5.2 image are retained under `/var/lib/eblocker-vm/images/` /
  `images/rpi/` only (not copied into the chat context folder). The combined
  4-line list for the current release artifacts is `artifacts/SHA256SUMS`
  below (VM qcow2/vdi/vmdk + RPi 4.6.3).

Combined checksums (`artifacts/SHA256SUMS`, 4 lines; RPi image details in
[docs/RASPBERRY_PI_IMAGE.md](../docs/RASPBERRY_PI_IMAGE.md)):

| File | Location | Size | SHA-256 |
| --- | --- | --- | --- |
| `eblocker-vm-4.6.3.20261224050112-amd64.qcow2` | `/var/lib/eblocker-vm/images/` (+ chat context copy) | 1,342,570,496 B (1.25 GiB) | `6e0bcbd7b771b6b9d3ef418174d81bcdf41272d2c66327633dfe29565c2042bb` |
| `eblocker-vm-4.6.3.20261224050112-amd64.vdi` | `/var/lib/eblocker-vm/images/` | 3,145,765,376 B (2.93 GiB) | `166e5882f6ac4e339e360ec1ba6d9f45a08ba090b80a2417ef718b7a21cc201b` |
| `eblocker-vm-4.6.3.20261224050112-amd64.vmdk` | `/var/lib/eblocker-vm/images/` | 1,308,200,448 B (1.22 GiB) | `70a306f9a46a00cd1e65336b8b37bcdf56fc28754599c9c963ff33aeb88b33e6` |
| `eblocker-rpi-4.6.3.20261224050112-arm64.img.xz` | `/var/lib/eblocker-vm/images/rpi/` (+ chat context copy) | 1,068,421,852 B (1,018.9 MiB; raw 7,054,819,328 B / 6,728.0 MiB) | `f337e58bf720012b788faf41bbeb544ba983d7cea80058c3f3d11efdd36d8a3a` |

VM images: 9 GiB virtual disk (`9,663,676,416` bytes), standalone (no backing file), all
three formats pass `sha256sum -c SHA256SUMS` (9/9 with the retained 4.6.2 and
4.6.0 entries) and `qemu-img check` ("No errors were found on the image").
The fresh-overlay verification **PASS** on a disposable qcow2 overlay
(`vm463fin-20261224`, 4096 MiB RAM, 2 vCPU, base image read-only, base image
SHA-256 `bb108e06add4bcab69b0a4d2129d5cdb9024c51a996d9b8c0ff83993e07db3cb`
unchanged; **694/694 checks PASS, 0 FAIL**) applies to build
**`4.6.3.20261224050112`**: firstboot **21/21** pre and **20/20** post,
guest-state baseline **132/132** pre / **138/138** post / **138/138** final,
**408 packages**, kernel `6.1.0-59-cloud-amd64`, **0 failed units**, 0 OOM;
`unbound-resolvconf` masked/inactive and `RESOLVCONF=false`; services
icapserver, squid, certvalidator, eblocker-coredns, unbound,
eblocker-tls-forwarder, **eblocker-quic-proxy**, redis-server, arpread,
arpwrite; lists `20261224050524`; Squid 7.8 (`7.8-1+eblocker2`) listeners
3128/3130/3132 with active `acl ipv4clients src ipv4` (no active
`0.0.0.0/0` ACL rule, 0 `0.0.0.0/0` warnings) and QUIC proxy UDP `:3140`;
CoreDNS **0.9-8** (`CoreDNS-1.15.0`, `go1.27.5`) with NXDOMAIN canary
(`use-application-dns.net`) and provider canary (`dns.google`); OpenSSH
client/common Backport `1:10.6p2-1+deb12u0.eblocker1` installed, no
`sshd`/`/etc/ssh`; UI 4.6.3 with Shedowe Edition/About/Legal/HelpCenter
(4 categories/15 topics), toolbar badge contrast **6.34:1** in light and
dark, Splash/Message-Center 4.6.3, navigation **42/42**, Update UI
(`4.6.3`, lists `2026-12-24-05-05-24`, `No updates available`), HTTPS Shield
defaults `OFF/false/OFF`, VirusTotal `NONE`; **HTTPS-Shield system suite
46/46**, UI branding/help **14/14**, badge contrast **2/2**, UI navigation
42/42, API smoke **23/23**, real reboot and persistence (boot ID
`d0687b8b-9531-4b8a-9ecb-00b3154ef5db`, post=final baseline 138/138,
Squid/QUIC `NRestarts=0`), cleanup PASS; evidence
`/var/lib/eblocker-vm/evidence/4.6.3/vm-image-final/REPORT.md`.

Included changes of this build (commits on `main` @ `1631feed`, tag
`v4.6.3`): toolbar edition badge contrast fix (`05964f2d`, merged in
`a9f9a392`: `var(--eb-accent-hover,#a83c00)`, **6.34:1** instead of 3.80:1,
WCAG AA, regression test `settings-badge-contrast.spec.ts`), and Raspberry Pi
first-boot root auto-expand (`41110cb3`, merged in `30799162`, RPi images
only: p2/ext4 grown to the full SD card, MBR/Disk-ID/p1 unchanged, idempotence
marker, retry without blocking boot, standard Linux kernel unchanged, no
`dist-upgrade`; the VM image does not contain it). All 4.6.2 contents remain
included (Shedowe Edition branding and disclaimer, rewritten About/Legal
pages without donation links, sidebar donation CTA removed, integrated
offline help with 4 categories and 15 topics), all 4.6.1 fixes (Squid
`certvalidator` ordering/wait helper `wait-for-certvalidator`, CoreDNS
`0.9-8`), 4.6.0 contents (PR #492 content lists/element-hiding/picker,
GitHub-CORS dynamic-`import()` fix, Debian 12 security backports Unbound
1.26.3/Tor 0.4.9.18/OpenSSH 10.6p2, Squid 7.8 FTP deny) and the retained
4.5.x/4.4.x/4.3.x protections (status filter, dark mode across all five Vue
SPAs, QUIC/HTTP3-MITM, ZIP scan, VirusTotal key UI, Squid `macssl` ACL fix).
The fresh-overlay verification **PASS** applies to build
**`4.6.3.20261224050112`**; build note: attempts 1 and 2 failed in the test
harness (transient SSH keepalive drop, host `/tmp` full during VDI
conversion); attempt 3 succeeded with the temporary external copy of
`tools/vm/build-vm-image.sh` (repo unchanged, patch
`/var/lib/eblocker-vm/evidence/4.6.3/vm-image-final/build/vm-build-script-4.6.3-temp.patch`)
and `TMPDIR=/var/lib/eblocker-vm/tmp/vm463-build-tmp`. Fresh-image notes:
`eblocker-quic-proxy` restarted 62 times / 63 Missing-CA journal lines
before SSL/CA creation (0 failed units, no listener), then after
`ssl-enable` + clean restart `active/running`, `NRestarts=0`, UDP `:3140`;
real reboot clean (`squid_boot_race=0`, `missingCa=0`).

Release `v4.6.3` (annotated tag object
`52c7404f86a3115a9bf8ba8935381ab445b5c740` dereferencing to commit
`1631feed02668114c978ae0c7b1d4a39ec864368`, the `release/4.6.3` merge into
`main`) was published latest on 2026-12-24T05:10:46Z as GitHub Release ID
`495652027`, `draft=false`, `prerelease=false`, with **42 assets** = 41
`.deb` files + `SHA256SUMS` (4,684 B, SHA-256
`72e35abccce1a7a082269f872460d8a2249ca33feaeaf6601a1888e5ebfb8efa`;
`sha256sum -c` 41/41 OK; 42 assets total 245,848,876 B). The release was
built and published by the `Release packages` workflow run `51513654821`
(`completed/success` through all jobs including Publish release assets),
which transfers each build leg's packages via GitHub Actions artifacts
(7-day retention) and publishes the 41-package bundle. Release notes were
set (`eBlockerOS 4.6.3 – Shedowe Edition`, Full Changelog
`v4.6.2...v4.6.3`, link `v4.6.3`); assets were untouched by the note edit.
Packages: app/UI/baseconfig/certificate-validator
`4.6.3.20261224050112`; lists `3.1.0~daily+20261224050524` (GitHub hosts
the filename normalized from `~` to `.`, canonicalized in
`final-release-4.6.3/`); CoreDNS `0.9-8` amd64/arm64 rebuilt by the
workflow (CoreDNS 1.15.0/go1.27.5); network-tools `2.4.5` amd64/arm64
(byte-identical to 4.6.2); Squid/-common `7.8-1+eblocker2` amd64/arm64/all
(rebuilt at same version); 29 security backports (Unbound 1.26.3, Tor
0.4.9.18, OpenSSH 10.6p2; 24/29 byte-identical to 4.6.2, 5/29 rebuilt at
same version: tor amd64/arm64, tor-geoipdb, openssh-tests amd64/arm64).
The canonical 41-package set is
`/var/lib/eblocker-vm/final-release-4.6.3/` (41 `.deb` + `SHA256SUMS`,
41/41 OK). The manual APT sync of `v4.6.3` populated the signed multiarch
repository (`binary-amd64` and `binary-arm64`, 24 stanzas each, 41 unique
pool `.deb` files byte-identical to `final-release-4.6.3`, 41/41 byte
comparisons OK, **614 checks OK**, 0 old 4.6.2 entries, `gpgv` key
`28196AD226A85F18512B06D26C9CD2931A932182`, LAN-CA + ZeroSSL HTTP 200
`verify=0`, `apt-get update`/install simulation PASS); details in
[docs/APT_SERVER.md](../docs/APT_SERVER.md) and
`/var/lib/eblocker-vm/evidence/4.6.3/release-apt/REPORT.md`.

Local/prep verification recorded **2997** Java tests (2916
`eblocker-icapserver` incl. 7 skipped + 81 `eblocker-certificate-validator`;
0 failures/errors), UI **578** tests in **46** files, typecheck and all five
SPAs built, CI helper tests 6/6+4/4(5/5)+5/5+8/8+8/8, APT tests, RPi
auto-expand loop test and `git diff --check`; evidence
`/var/lib/eblocker-vm/evidence/4.6.3/prep/REPORT.md`.

Proxmox VM 106 (`10.0.17.90`) was updated via APT from
`4.6.2.20261223222240` to `4.6.3.20261224050112` with exactly 5 upgrades (4
app packages + lists `3.1.0~daily+20261224050524`), explicit reboot 26.2 s,
0 failed units, 0 boot-race lines, and passed **41/41 checks PASS, 0 FAIL**:
Squid/CoreDNS autostart, toolbar badge 6.34:1 light+dark, Shedowe
branding/About/Legal/HelpCenter **14/14**, Splash/Message-Center 4.6.3,
status filter **19/19**, dark mode **14/14** (min. contrast 4.71:1),
GitHub-CORS protocol **20/20** + browser **56/56** (42 top-level + 14 dynamic
chunks, 0 CORS errors), PR #492 API **16/16** + UI **12/12**, HTTPS Shield
**4/4** (89 requests), 4.4.1 fixes **5/5** (36), ZIP **9/9**, Twitch **4/4**,
QUIC **14/14**, ICAP/TLS **8/8**, filter smoke **52/52** + C516 **10/10**,
CoreDNS NXDOMAIN **3/3**, port 853 **3/3**, Secure DNS **8/8**, hostname
DoT/DoH **8/8**, navigation **42/42**, E2E **20 pass/1 skip/0 fail**, Backup
v7, APT and API smoke **22/22**, cleanup `OFF/false/OFF`, baseline 15
devices/17 users/8 profiles/19 blockers/14 filterlists/7 patterns; evidence
`/var/lib/eblocker-vm/evidence/4.6.3/vm106-final/REPORT.md`. The Pi 4 was
updated in place via APT with exactly 5 upgrades, two planned reboots with
automatic Squid start (`wait-for-certvalidator` status 0, 10 core services,
`NRestarts=0`), and passed **250/250 checks PASS, 0 FAIL** plus E2E **20
pass/1 skip/0 fail**: badge contrast **6.34:1** light+dark, branding/help
**14/14**, dark mode **14/14**, status filter **19/19**, Splash/Message-Center
4.6.3, navigation **42/42**, CoreDNS **14/14**, Secure DNS **6/6**, port
853/ICAP **6/6** (300/300 OPTIONS), filter smoke **17/17**, Backup v7
**9/9**, APT **6/6**, PR #492 **17/17**, GitHub-CORS curl **8/8** + browser
**6/6** (42/42 initial + 14/14 dynamic chunks, 0 CORS errors); baseline
12 devices/14 users/8 profiles/14 filterlists/19 blockers/7 patterns,
`STANDARD/true/STANDARD`, S26 `sslEnabled=false`, Ugreen sole
`sslEnabled=true`, kernel `6.18.70-v8+` and root partition 235G unchanged;
evidence `/var/lib/eblocker-vm/evidence/4.6.3/rpi-final/REPORT.md`.

RPi image `eblocker-rpi-4.6.3.20261224050112-arm64.img.xz` is
1,068,421,852 B (1,018.9 MiB compressed; raw 7,054,819,328 B / 6,728.0 MiB,
raw SHA-256 `5f9b1feaa23ea5e15b12ccf428e2b74425d06f6f08ebcb8c718a66cfbcca1d12`)
with SHA-256
`f337e58bf720012b788faf41bbeb544ba983d7cea80058c3f3d11efdd36d8a3a`;
offline/chroot verification **465 OK, 0 FAIL** (`rpi/verify-run.log`,
`verify-summary.txt`, exit 0; all 4.6.2 checks version-adjusted plus 4.6.3
UI/badge/Splash/Message-Center/About/Legal/Help and auto-expand
installation/unit/enable/marker/syntax/build-integration checks; no hardware
boot of the new image file was performed). Kernel in the image remains
**`6.12.25+rpt-rpi-v8`/`-2712`** (`linux-image-rpi-v8
1:6.12.25-1+rpt1`, `EBLOCKER_RPI_APT_UPGRADE=none`; target `6.12.119` not
included; 210 pending base upgrades in chroot simulation: 19 kernel/Raspi, 0
eBlocker, 1 `ssh` metapackage). Auto-expand is installed and enabled in the
fresh image (script/unit byte-identical to repo, marker absent) and passed
the mounted-image loop test (`tests/rpi/test-expand-root.sh`: p2
12,713,984 → 21,102,592 sectors on the +4 GiB copy, p1/MBR/Disk-ID unchanged,
idempotence runs 2/3, FSCK clean, Exit 0 `ALL CHECKS PASSED`). Build-script
note: the unchanged repo script's `sshd -T` check compares lowercase while
OpenSSH 10.6p2 emits Mixed Case; the final build used a temporary external
copy with only four `grep -qx`→`grep -qix` lines changed (repo clean; patch
`/var/lib/eblocker-vm/evidence/4.6.3/rpi-image-final/logs/build-script-openssh-10.6-case.patch`).
RPi retention is 4.6.3 + 4.6.2 + 4.6.0 + 4.5.2 + 4.2.0 (`rpi/SHA256SUMS` 5
lines, 5/5 OK); no hardware boot of the 4.6.3 image file.

The chat context folder holds the 4.6.3 VM qcow2, the retained 4.2.0 VM
qcow2, the 4.6.3 RPi image, the retained 4.2.0 RPi image and a matching
4-line `SHA256SUMS` (`sha256sum -c` 4/4 OK); the superseded context copies of
the 4.5.2 VM qcow2 and RPi 4.5.2 image were removed. `Corefile`,
`eblocker-monorepo/`, `status`, `trufflehog.jsonl` and `trufflehog.log` were
not modified. Product images under `/var/lib/eblocker-vm/images/` were not
modified by this documentation/context task (only read-only verified; the
4.6.3 images were produced by the earlier image tasks).

Retained previous/legacy artifacts (not deleted; not part of the current
`artifacts/SHA256SUMS` and present in `/var/lib/eblocker-vm/images/` or
`/var/lib/eblocker-vm/images/rpi/`; only the 4.2.0 qcow2/RPi files are also
in the context folder):

| File | Size | SHA-256 |
| --- | --- | --- |
| `eblocker-vm-4.6.2.20261223222240-amd64.qcow2` | 1,320,026,112 B | `d35440870de34ca86284f6df143b407777a2c3235cded040eee537e308678e53` |
| `eblocker-vm-4.6.2.20261223222240-amd64.vdi` | 3,053,490,688 B | `14078abf508548019b0efc44ac043e9de05ebd0041cc0e6350c1bc88b699092e` |
| `eblocker-vm-4.6.2.20261223222240-amd64.vmdk` | 1,286,705,152 B | `888abdf9f8b1e13fc5f20f1ce656349e27e0a19291e2ec780ca418e5983bc6d5` |
| `eblocker-vm-4.6.0.20261223171545-amd64.qcow2` | 1,280,245,760 B | `c2f150b232023c76855680554ed4dc8cd9e03420b2e5e08f20589bc4ee012990` |
| `eblocker-vm-4.6.0.20261223171545-amd64.vdi` | 2,964,361,728 B | `83ac84b717e4d0cfcd7ec018ae762961cbbd0eb4c1b1f92cd5f5621552e4d647` |
| `eblocker-vm-4.6.0.20261223171545-amd64.vmdk` | 1,246,587,904 B | `fb38ff3e16a84cc1b92a01cae2f5b943678eda4f1e7a8ac81cab97de3f7ef463` |
| `eblocker-vm-4.2.0.20261221103325-amd64.qcow2` | 1,334,312,960 B | `f086640fd227ca3926b43a8323d5c5556f08a0119db42d075d5ec38bfaf1e1b5` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vdi` | 3,128,988,160 B | `7487aa9d891147805b44949196b8752fee809d1226b4eea9d582d3a15529dd1e` |
| `eblocker-vm-4.2.0.20261221103325-amd64.vmdk` | 1,301,050,880 B | `d8c13c84d402e6f8e7fde719e0ec3756055e16c5ef4802b004d38f981cf169f1` |
| `eblocker-rpi-4.6.2.20261223222240-arm64.img.xz` | 1,081,919,736 B | `9e3dd76af64e5b7cc2597fb5102b86c13d98bf31d716fffd5b16e4266c49d493` |
| `eblocker-rpi-4.6.0.20261223171545-arm64.img.xz` | 1,069,751,576 B | `7f60205609756f74e2eaac7e2983edb68f734c1387e0761dcfddba663d878141` |
| `eblocker-rpi-4.5.2.20261223155000-arm64.img.xz` | 1,056,824,680 B | `0b2db212c26fc2a3cfee78670e23fce4cdf06b2a924d40751c200ec1b81ed982` |
| `eblocker-rpi-4.2.0.20261221103325-arm64.img.xz` | 1,047,816,224 B | `bc76e37136e9e461ecf025411dc476539e18e9aba4d24a3f7eac6e855e027d67` |

(Reason: retention keeps the previous 4.6.2 and 4.6.0 images, the legacy
4.2.0 VM/RPi images and the RPi 4.5.2 image; the superseded 4.5.2 VM
images and RPi 4.5.1 image were removed earlier. The product
`images/SHA256SUMS` 9 lines cover 4.6.3 + 4.6.2 + 4.6.0; `rpi/SHA256SUMS`
5 lines cover 4.6.3 + 4.6.2 + 4.6.0 + 4.5.2 + 4.2.0; both pass
`sha256sum -c` 9/9 and 5/5.)

Rebuild the VM image with `tools/vm/build-vm-image.sh` using
`TMPDIR=/var/lib/eblocker-vm/tmp` and
`EBLOCKER_EXPECTED_VERSION=4.6.3.20261224050112`; the version guard is
derived from `eblocker-parent/pom.xml` (`^4\.6\.3\.[0-9]{14}$`). See
[docs/VM_IMAGE.md](../docs/VM_IMAGE.md) for the temporary-copy workaround
used for the final 4.6.3 image build and the recommended follow-up fixes.

## Post-release dependency updates on `main` (not part of 4.6.3)

After the 4.6.3 release, Dependabot/dependency PRs were triaged and merged
into `main` (final `main` `5d2ff80d77afe3c7f7a6ae8616fefc8ae4d26db5`); these
merges are **not** part of release `v4.6.3` (commit `1631feed`): PRs #15–#23,
#25, #27, #28, #34 and #35 were merged (#34: `klauspost/compress` 1.21.0 in
`eblocker-tls-forwarder`, `go-redis` 9.6.3 in `subprojects/eblocker-coredns`;
#35: Netty alignment to 4.1.137.Final in `subprojects/netty-icap`); #24,
#26, #32 and #33 were closed as superseded; #29–#31 (RestExpress legacy)
remain open. Verify run `51523964155` on final `main` succeeded on Attempt 2
(Attempt 1 failed on an unrelated `AccessDeniedServiceTest.testCaChange`
port-rebind flake). Follow-up for the next release: bump the
`eblocker-coredns` package version from `0.9-8` to `0.9-9`. See
`/var/lib/eblocker-vm/evidence/pr-triage/REPORT.md` and
[docs/MONOREPO.md](../docs/MONOREPO.md).

### 4.6.4 preparation (not released; no artifacts built)

After that, PR #37 (`b611b1f7`, legacy cleanup incl. closing #29–#31 and
dismissing 27 legacy alerts) and PR #38 (`01ed8610`, build hardening and
QUIC/Squid first-start races) were merged, bringing `main` to `01ed8610`.
The 4.6.4 preparation on `release/4.6.4` includes them and the dependency
updates since 4.6.3, bumps the application version to `4.6.4`,
`eblocker-coredns` to `0.9-9` (go-redis 9.6.3; CoreDNS 1.15.0 / Go 1.27.5)
and `eblocker-squid`/`eblocker-squid-common` to `7.8-1+eblocker3`
(fresh-install start guard; 4.6.1 wait-for-certvalidator retained), and
updates DE/EN release notes/splash/message center (link `v4.6.4`). No
4.6.4 packages, images or artifacts were built by the prep step and the
4.6.3 artifact hashes/records above remain unchanged; evidence:
`/var/lib/eblocker-vm/evidence/4.6.4/prep/REPORT.md`.
