# eBlocker

eBlocker is an open-source privacy and network-filtering appliance for home
networks. It combines ad and tracker blocking (domain and pattern lists),
parental controls, HTTPS inspection, Tor/VPN anonymization and eBlocker
Mobile (OpenVPN remote access) behind a web-based admin console.

This repository is the consolidated eBlocker monorepo: the main backend and
UI at the root plus the former sibling projects under
[`subprojects/`](subprojects/README.md) (see [docs/MONOREPO.md](docs/MONOREPO.md)).

**Links:** [Releases](https://github.com/shedowe19/eblocker/releases) · [Documentation](docs/README.md) ·
[Changelog](CHANGELOG.md) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md) · [License](LICENSE.md)

Current release: **4.7.0** ([release notes](CHANGELOG.md), [GitHub Release](https://github.com/shedowe19/eblocker/releases/tag/v4.7.0)) — release preparation (2027-01-02); the published snapshot remains `v4.6.14` until release.

## For users

### What eBlocker does

- **Ad, tracker and malware blocking** using domain and pattern filter lists,
  with per-device and per-profile settings.
- **Parental controls** with filter lists, search-engine filtering and per-profile rules.
- **HTTPS inspection** using the eBlocker CA certificate.
- **Anonymization** via Tor or OpenVPN-based VPN profiles. Tor listens on a
  loopback-only, unauthenticated local `HTTPTunnelPort` (`127.0.0.1:12347`,
  like Tor's other local listeners) used only by the local `TOR_PROBE`
  `tor_transport` diagnostics; it is not reachable from the LAN/WAN.
- **eBlocker Mobile** (OpenVPN server) for remote access to the home network.
- **DNS firewall** including local DNS zones with per-zone forwarding.
- **Web admin console and dashboard** for setup, devices, blockers, updates,
  backup/restore and diagnostics.

### Requirements and platforms

- **eBlockerOS** is based on Debian 12 (Bookworm), built for `amd64` and `arm64`.
- **VM image (x86-64):** KVM-compatible `qcow2`, VDI and VMDK images built
  from Debian 12 genericcloud; see [docs/VM_IMAGE.md](docs/VM_IMAGE.md).
- **Raspberry Pi image (ARM64):** built from Raspberry Pi OS Lite 64-bit
  Bookworm for Raspberry Pi Imager; verified on Raspberry Pi 4 (other models,
  including Pi 5, are not yet tested here); see
  [docs/RASPBERRY_PI_IMAGE.md](docs/RASPBERRY_PI_IMAGE.md).
- **Browsers:** the admin console and dashboard are web applications for
  current browsers (Chrome/Chromium, Firefox, Edge, Safari and Opera are
  covered by the help documentation). HTTPS inspection requires importing the
  eBlocker CA certificate into the browser or operating system.
- **Images and packages:** GitHub Releases publish the eBlockerOS package set
  (`.deb` files plus `SHA256SUMS`) for each release. Prebuilt image binaries
  and checksums are kept outside git; see [artifacts/README.md](artifacts/README.md)
  and the image docs for current built versions and hashes.

### Installation and updates

Packages for current Debian 12 appliances are available from the signed APT
repository `https://apt-eblocker.clawsucht.eu/eblocker/` (`stable` suite,
`main` component):

```sh
sudo install -d -m 0755 /etc/apt/keyrings
sudo curl -fsSL https://apt-eblocker.clawsucht.eu/eblocker/eblocker-apt.gpg \
  -o /etc/apt/keyrings/eblocker-apt.gpg
echo "deb [signed-by=/etc/apt/keyrings/eblocker-apt.gpg] https://apt-eblocker.clawsucht.eu/eblocker stable main" \
  | sudo tee /etc/apt/sources.list.d/eblocker-apt.list
sudo apt-get update
```

Install or upgrade the appliance with `sudo apt-get install eblocker-baseconfig`
(pulls in the backend, UI, certificate validator and runtime dependencies).
The repository is signed with the eBlocker APT key; key, fingerprint and the
helper script `tools/apt-server/configure-client.sh` are documented in
[docs/APT_SERVER.md](docs/APT_SERVER.md). Release packages are also on
[GitHub Releases](https://github.com/shedowe19/eblocker/releases).

Updates can be installed from the admin console or with APT on the appliance
(`sudo apt-get update && sudo apt-get dist-upgrade`); the `eblocker-updater`
service uses APT for unattended updates.

On first boot, open `http://<eBlocker-IP>:3000/` and follow the setup wizard.
The admin console is served under `/settings/` and the dashboard under
`/dashboard/`. HTTPS on port `3443` becomes available after SSL/HTTPS is
enabled in the UI (the eBlocker CA and server certificate are generated then).

### Developer Mode (optional)

Developer Mode is an optional mode for maintainers. It unlocks root access,
SSH, a browser web console, debug and live logs, allowlisted service restarts,
certificate management and diagnostic tools from the settings app.

- Get the rotating key from the license service admin page at
  `https://apt-eblocker.clawsucht.eu/license/` (redirects to `/license/admin`),
  then enter it under **Settings → License → Developer Mode** on the device.
  Activation stores a signed, device-bound token that works offline across
  reboots and package updates.
- The default posture stays locked down: root is locked (password hash removed
  from `/etc/shadow` and `/etc/shadow-`) and SSH is disabled. On every boot
  `eblocker-developer-guard.service` verifies the token offline and removes
  root/SSH access again unless Developer Mode is validly activated
  (fail-closed).
- For internal tests where OPNsense does not resolve or hairpin
  `apt-eblocker.clawsucht.eu`, temporarily add
  `10.0.17.138 apt-eblocker.clawsucht.eu` to `/etc/hosts` on the test device
  and restore the file afterwards.

Full setup, security model, tools, key custody, backup and reverse-proxy
docs: [docs/DEVELOPER_MODE.md](docs/DEVELOPER_MODE.md),
[tools/license-server/README.md](tools/license-server/README.md),
[docs/APT_SERVER.md](docs/APT_SERVER.md).

### Help and documentation

- [docs/README.md](docs/README.md) — documentation index (architecture,
  runbook, APT server, Developer Mode, verification records).
- [CHANGELOG.md](CHANGELOG.md), [GitHub Releases](https://github.com/shedowe19/eblocker/releases)
  and [Issues](https://github.com/shedowe19/eblocker/issues) — release notes,
  downloads, bug reports and feature requests.
- [SECURITY.md](SECURITY.md) — private vulnerability reporting (do not open
  public issues for security problems); [CONTRIBUTING.md](CONTRIBUTING.md) —
  contribution workflow and licence header rules.

## For developers

### Repository layout

| Path | Contents |
| --- | --- |
| [`eblocker-icapserver`](eblocker-icapserver/pom.xml) | Main Java backend and Debian package: HTTP(S) REST API/UI server (ports 3000/3443), ICAP server (loopback `127.0.0.1:1344`), domain-blocking service (7777), network/DNS/Tor/OpenVPN control, Redis persistence, registration, updates, backup. See [`eblocker-icapserver/readme.md`](eblocker-icapserver/readme.md). |
| [`eblocker-ui`](eblocker-ui/pom.xml) | Five Vue 3 + Vite + TypeScript SPAs (`setup`, `advice`, `controlbar`, `dashboard`, `settings`) built from `src-vue/`. See [`eblocker-ui/README.md`](eblocker-ui/README.md). |
| [`eblocker-certificate-validator`](eblocker-certificate-validator/pom.xml) | External Squid TLS certificate validator (port 7443) with certificate pinning, OCSP and CRL caches. |
| [`eblocker-baseconfig`](eblocker-baseconfig/pom.xml) | Debian base configuration: eBlocker Tor instance, DHCP hooks, Squid error pages, sysctl/network helpers. |
| [`eblocker-tls-forwarder`](eblocker-tls-forwarder), [`eblocker-quic-proxy`](eblocker-quic-proxy) | Go forwarders (TLS uTLS/HTTP2 and QUIC/HTTP3 MITM) built as static `amd64`/`arm64` binaries into the `eblocker-icapserver` package. |
| [`eblocker-parent`](eblocker-parent/pom.xml) | Parent POM: JDK 21 build toolchain, Java 17 bytecode target (`java.release=17`), jdeb 1.15, dependency and plugin management. |
| [`subprojects/`](subprojects/README.md) | All 25 former sibling repositories (lists, crypto, top, registration-api, network-tools, dyndns, coredns, squid, docs, help, ...). |
| [`tools/`](tools) | Operational tooling: signed APT server (`tools/apt-server`), Developer Mode license service (`tools/license-server`, Go), VM and Raspberry Pi image builders (`tools/vm`, `tools/rpi`), `setup-dev-keystore-secrets.sh`, `generate-config-reference.py`. |
| [`workflows/`](workflows/README.md) | Build, release and deployment workflows: dependencies/packages, backports, lists, Proxmox deployment, CI helpers. |
| [`tests/`](tests/README.md) | Verification scripts (`tests/ci/`, Playwright/API suites, fixtures). |
| [`docs/`](docs/README.md) | Architecture, runbook, monorepo layout, ecosystem, APT server, Developer Mode, CI and verification docs. See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) and [`docs/ECOSYSTEM.md`](docs/ECOSYSTEM.md). |
| [`evidence/`](evidence), [`artifacts/`](artifacts/README.md), [`patches/`](patches/README.md) | Verification evidence, image checksums/notes (binaries outside git), and local subproject patches. |

See [docs/MONOREPO.md](docs/MONOREPO.md) for the consolidation details and
which subprojects are built versus archived legacy snapshots.

### Tech stack and prerequisites

- **JDK 21** for building and testing; bytecode is compiled with
  `--release 17` (`java.release=17`) for the Debian 12 runtime
  (`default-jre-headless`, Java 17). Use the Maven Wrapper `./mvnw` (downloads
  Maven 3.10.3 on first use); a system Maven 3.9+ (`mvn`) is needed for
  `workflows/eblocker/build-dependencies.sh`.
- **Node.js 24** and npm for UI development; the Maven UI build downloads
  Node `v24.24.0` via `frontend-maven-plugin` and runs `npm ci`.
- **Go 1.27.5** and `make`: required to package `eblocker-icapserver`
  (static `eblocker-tls-forwarder` and `eblocker-quic-proxy` binaries) and
  for `tools/license-server` and `subprojects/eblocker-coredns`.
- **Redis** on `localhost:6379`, **IPv6 enabled**, and **Debian 12** for
  runtime package testing.
- **Maven authentication:** the monorepo build is self-contained.
  `workflows/eblocker/build-dependencies.sh` builds `eblocker-top`,
  `netty-icap`, `eblocker-crypto` and `eblocker-registration-api` from
  `subprojects/` into the local Maven repository, so no GitHub Packages
  credentials are required. `settings.xml.example` remains for publishing to
  GitHub Packages (`GITHUB_ACTOR`/`GITHUB_TOKEN`); never commit `settings.xml`
  or tokens.

### Build and test

Run commands from the repository root unless stated otherwise.

```sh
# One-time: build eBlocker Maven dependencies from subprojects/ into ~/.m2
workflows/eblocker/build-dependencies.sh

./mvnw clean test                                 # full reactor (incl. UI tests)
./mvnw -pl eblocker-icapserver -am test
./mvnw -pl eblocker-certificate-validator -am test
./mvnw clean package                              # JARs and .deb packages (needs Go + make)
```

UI directly with Node 24 in `eblocker-ui/`:

```sh
cd eblocker-ui
npm ci
npm test                        # Vitest (vitest run --config vitest.config.mts)
npm run typecheck:vue           # vue-tsc typecheck
npm run build:vue               # Vite builds -> build/{setup,advice,controlbar,dashboard,settings}
npm run dev:vue:settings        # dev server for one SPA: also :setup, :advice, :controlbar, :dashboard
npm run test:e2e                # Playwright smoke/E2E; see eblocker-ui/e2e/README.md
```

The Maven UI build (`./mvnw -pl eblocker-ui -am test`) downloads Node 24.24.0
and runs `npm ci` and the Vite builds; the backend serves the SPAs from
`documentRoot` (default `/opt/eblocker-icap/htdocs`).

Go/C modules and CI guard scripts:

```sh
(cd tools/license-server && go test ./... && go vet ./...)
make -C eblocker-tls-forwarder test
make -C eblocker-quic-proxy test
(cd subprojects/eblocker-coredns && go test ./...)
make -C subprojects/eblocker-network-tools test
for t in tests/ci/test-*.sh; do bash "$t"; done
python3 tests/ci/test_summarize_test_reports.py
```
See [tests/README.md](tests/README.md) for the suites and their scope.

### Local development setup

The backend uses packaged `/opt` paths; `SRC` below is a source parent
directory (`export SRC=$HOME/src`). Packaged installs run as `icapd` (see
[docs/RUNBOOK.md](docs/RUNBOOK.md) for production ownership/permissions).

1. **Create writable runtime directories**:

   ```sh
   sudo mkdir -p /opt/eblocker-icap/conf/{eblocker,filter} /opt/eblocker-icap/keys \
     /opt/eblocker-icap/{network,registration,tmp} /opt/eblocker-network/bin \
     /opt/eblocker-lists/lists /var/cache/eblocker-icap/domainblacklist/{lists,profiles}
   sudo chown -R "$USER" /opt/eblocker-icap /opt/eblocker-network \
     /opt/eblocker-lists /var/cache/eblocker-icap
   chmod 750 /opt/eblocker-icap/keys
   ```

2. **Generate keystore secrets** (per-checkout random secrets, rekeyed
   registration truststore; idempotent, never commit):

   ```sh
   sh tools/setup-dev-keystore-secrets.sh
   ```

3. **Create the local configuration overlay**
   `/opt/eblocker-icap/conf/configuration.properties` (overrides the packaged
   `eblocker-icapserver/src/main/resources/configuration.properties`):

   ```properties
   documentRoot=/home/user/src/eblocker/eblocker-ui/build
   redis.snapshot.directory=/home/user/src/redis
   # only if your network interface is not eth0:
   network.interface.name=ethXYZ
   ```

   Point `documentRoot` at your built UI (`eblocker-ui/build`); for another
   key directory set `EBLOCKER_ICAP_KEYDIR` for the secrets script and
   `keystore.secrets.path` here. For network simulation the `script_wrapper`
   can call `subprojects/eblocker-environment-simulator`.

4. **Create a `script_wrapper` stub** (privileged host scripts go through
   `/opt/eblocker-network/bin/script_wrapper`):

   ```sh
   printf '#!/bin/sh\nexit 0\n' > /opt/eblocker-network/bin/script_wrapper
   chmod +x /opt/eblocker-network/bin/script_wrapper
   ```

5. **Start Redis and set the gateway** (Docker shown; local `redis-server` works too):

   ```sh
   mkdir -p "$SRC/redis"
   docker run --name redisEblocker -v "$SRC/redis:/data" -d -p 127.0.0.1:6379:6379 \
     redis:latest --save 60 1
   redis-cli set gateway 192.168.1.1
   ```

6. **Start the backend** from an IDE (`org.eblocker.server.app.EblockerServerApp`,
   runner in `.run/`) or via `./mvnw -pl eblocker-icapserver exec:exec`, then
   open `http://localhost:3000/` (HTTPS `3443` works once the eBlocker CA and
   server certificate are generated/enabled).

Optional: build lists from `subprojects/eblocker-lists` (`mvn package
-Pupdate-lists -Dmaven.test.skip=true`) and copy
`target/package/eblocker-lists/lists` to `/opt/eblocker-lists/`. Development
recipes (Redis `arp:in`, SSL error simulation, local reset, logs,
backup/restore) are in [docs/RUNBOOK.md](docs/RUNBOOK.md). Common local issues:

- **Maven 401/403:** only when resolving from GitHub Packages; run `workflows/eblocker/build-dependencies.sh` first.
- **Backend exits at startup:** check Java 17+ runtime, IPv6 enabled, Redis reachable (`redis-cli ping` → `PONG`) and `gateway` set.
- **UI not served / stale:** rebuild the UI and verify `documentRoot` points to `eblocker-ui/build`.
- **Port already in use:** free 3000, 3443 and 1344 (loopback ICAP) before starting a second backend.

### Releases, CI and operations

- **Current release:** 4.7.0 (release preparation, 2027-01-02; feature and
  hardening release — Tor strict mode, Personal Firewall decision
  transparency, Doctor/device analysis, statistics hub/windowed DNS cache,
  WireGuard server/provider, updater overhaul, diagnostics privacy, history
  archive/USB-verified reset, HTTPS exceptions/v7 backup; version bump
  `4.6.14` → `4.7.0`; published snapshot remains `v4.6.14` until release;
  **no new 4.7.0 VM/RPi images** — latest VM 4.6.4, latest RPi 4.6.8) — see
  [CHANGELOG.md](CHANGELOG.md) and
  [GitHub Releases](https://github.com/shedowe19/eblocker/releases/tag/v4.7.0);
  history and verification records: [docs/](docs/README.md), [evidence/](evidence).
- **Previous release:** 4.6.14 (hotfix for the 4.6.13 device-export regression;
  released 2026-12-31, Release ID `505269868`, 42 assets, no new images) —
  [GitHub Release](https://github.com/shedowe19/eblocker/releases/tag/v4.6.14).
- **CI:** `.github/workflows/verify.yml` runs Go/C/UI/backend tests, CI helper
  scripts and `mvn -B -ntp verify` on pull requests and `main`; release,
  lists, CodeQL, dependency-review and OSV workflows are in
  [docs/GITHUB_ACTIONS.md](docs/GITHUB_ACTIONS.md). See also
  [CONTRIBUTING.md](CONTRIBUTING.md) and [tests/README.md](tests/README.md).
- **Packaging and deployment:** [workflows/README.md](workflows/README.md),
  [tools/apt-server](tools/apt-server), [docs/APT_SERVER.md](docs/APT_SERVER.md),
  [docs/DEVELOPER_MODE.md](docs/DEVELOPER_MODE.md),
  [docs/RUNBOOK.md](docs/RUNBOOK.md).
- **Images:** [docs/VM_IMAGE.md](docs/VM_IMAGE.md),
  [docs/RASPBERRY_PI_IMAGE.md](docs/RASPBERRY_PI_IMAGE.md),
  [artifacts/README.md](artifacts/README.md).
- **Verification and security:** [docs/ON_DEVICE_VERIFICATION.md](docs/ON_DEVICE_VERIFICATION.md),
  [docs/SECURITY_AUDIT.md](docs/SECURITY_AUDIT.md), [SECURITY.md](SECURITY.md).

## License

The eBlocker backend and UI are licensed under the **European Union Public
Licence v. 1.2 (EUPL-1.2)**; see [LICENSE.md](LICENSE.md). The Squid proxy is
maintained separately under its upstream GPL license; see
[docs/adr/0001-license-eupl-and-squid-boundary.md](docs/adr/0001-license-eupl-and-squid-boundary.md).
