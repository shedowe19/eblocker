# eBlocker Developer Mode License Service

Standalone Go service that runs next to the APT server on the host
`10.0.17.83` (container `eblocker-license-server`, host port `18091`). It

- stores the standard eBlocker license (`FAMLFT`, features `WOL,BAS,PRO,FAM`),
- shows the rotating developer key on a password-protected admin page,
- validates the rotating key and returns an Ed25519-signed, device-bound
  activation token for Developer Mode (`POST /license/api/v1/developer/activate`).

It does not track devices, receive heartbeats, or change the local standard
license flow.

## Layout

| Path | Purpose |
| --- | --- |
| `main.go` | entrypoint, `init` subcommand, HTTP server wiring |
| `internal/license/` | config, rotation codes, tokens, activation API, admin page |
| `Dockerfile` | multi-stage static build, non-root runtime user (UID `10001`) |
| `setup-server.sh` | build image, initialize state, start container, apply firewall |
| `main_test.go` | CLI/init/run wiring tests (temp dirs) |

## Build and test

```bash
cd tools/license-server
go test ./...
go vet ./...
```

## First deployment (state initialization)

```bash
# Recommended: read the admin password from stdin; nothing is printed.
sudo bash tools/license-server/setup-server.sh --init --admin-password-stdin < /path/to/password-file

# Alternative: generate a random admin password and print it exactly once.
sudo bash tools/license-server/setup-server.sh --init
```

The script builds the image `eblocker-license-server:local` and uses it for
both `init` and the runtime container. `init`:

- creates the state directory `/var/lib/eblocker-license` (`0700`, owned by
  container UID/GID `10001`) if missing,
- generates `config.json` (`0600`) with a bcrypt hash of the admin password,
  a random 32-byte base64 rotation secret, the standard license record and
  `rotationSeconds` (default `60`),
- generates `keys/developer-signing.key` (`0600`, 32-byte Ed25519 seed) in a
  `0700` directory and writes `developer-signing-public.pem` (`0600`),
- refuses to overwrite an existing config, signing key or public key.

`--admin-password-stdin` reads the first stdin line and prints nothing. Without
it, a 24-character random password is printed once to stdout as
`Admin password (shown once): ...`; capture it immediately. File contents,
password hashes, rotation secrets and key material are never logged or printed.

Re-running `setup-server.sh --init` keeps existing state. Re-running without
`--init` starts the container only if `config.json` and
`keys/developer-signing.key` already exist; a missing key is never regenerated
silently (`setup-server.sh --init` is required).

## Container and state

`setup-server.sh` applies and verifies the firewall rules fail-closed before
starting any container, then replaces any existing container of the same name
and starts:

- name: `eblocker-license-server`, image: `eblocker-license-server:local`
- restart policy: `unless-stopped`
- hardening: `--read-only`, `--cap-drop=ALL`,
  `--security-opt no-new-privileges:true`, tmpfs `/tmp`
  (`rw,noexec,nosuid,nodev,size=16m`), non-root image user `10001:10001`
- bind: `10.0.17.83:18091:8080`
- volume: `/var/lib/eblocker-license:/var/lib/eblocker-license` (only writable path)
- healthcheck: `wget -qO- http://127.0.0.1:8080/license/healthz`
- flags: `--listen :8080 --base-path /license --state-dir /var/lib/eblocker-license --trusted-proxies 10.0.17.138`

State directory `/var/lib/eblocker-license` (`0700`):

| File | Content | Mode |
| --- | --- | --- |
| `config.json` | bcrypt admin password hash, base64 rotation secret, standard license, rotation seconds | `0600` |
| `keys/developer-signing.key` | Ed25519 private key seed (32 bytes) | `0600` in `0700` dir |
| `developer-signing-public.pem` | Ed25519 public key (PKIX SPKI PEM) | `0600` |

## Admin URLs and routes

- Admin page (external, canonical, same domain as APT updates):
  `https://apt-eblocker.clawsucht.eu/license/` redirects (`302`) to
  `https://apt-eblocker.clawsucht.eu/license/admin`
- Health (external): `GET https://apt-eblocker.clawsucht.eu/license/healthz`
  → `200 {"status":"ok"}`
- LAN IP (internal test/diagnostic fallback only):
  `https://10.0.17.138/license/admin` and
  `https://10.0.17.138/license/healthz`
- Activation API: `POST /license/api/v1/developer/activate`
- Admin routes: `GET /license/` (redirects to `/license/admin`),
  `GET /license/admin`, `POST /license/admin/login`,
  `POST /license/admin/logout`, `GET /license/admin/api/current-key`

The canonical external URL is the default (`developer.license.server.url =
https://apt-eblocker.clawsucht.eu/license`). For internal tests where
OPNsense does not resolve or hairpin the domain, temporarily add
`10.0.17.138 apt-eblocker.clawsucht.eu` to `/etc/hosts` on the test device
and restore `/etc/hosts` afterwards; overriding the URL to the LAN IP is only
a last-resort isolated LAN diagnostic, not for normal VM or test setups.

The admin page shows the current rotating key (large, with countdown), the
previous grace key, and the stored standard license. Sessions use an
`HttpOnly; Secure; SameSite=Strict` cookie; logins and activations are
rate-limited per client IP, and `X-Real-IP`/`X-Forwarded-For` are honored only
when the socket peer is loopback or a configured trusted proxy. No external
assets are loaded.

Direct LAN access to `10.0.17.83:18091` is not intended; only ShieldPM
(`10.0.17.138`) and local health checks reach the service.

## Signing key handling

- The production keypair is generated once on the APT host by
  `setup-server.sh --init`; the private key stays only under
  `/var/lib/eblocker-license/keys/` and must never be committed, copied into
  the repository or logged.
- The public key `developer-signing-public.pem` is copied (without the private
  key or config) into the eBlockerOS repository as
  `eblocker-icapserver/src/main/resources/developer/developer-signing-public.pem`
  and embedded in the ICAP server release that verifies activation tokens.
- Existing device tokens stay valid across server changes because devices
  verify them offline with the embedded public key. If the signing key is
  lost, new tokens can only be issued after generating a new keypair and
  shipping its public key in a new release; the setup script never silently
  regenerates a missing key.
- The rotation secret in `config.json` is independent of the signing key and
  rotates the 8-character developer key every `rotationSeconds` (current and
  previous key are accepted).

## Backup and restore

Back up the whole state directory as root, preserving permissions:

```bash
sudo tar -C /var/lib -czf /root/eblocker-license-backup.tar.gz eblocker-license
```

Store the backup encrypted/root-only; it contains the private signing key,
rotation secret and admin password hash. Restore with
`sudo tar -C /var/lib -xzf ...` and restart via `setup-server.sh` (without
`--init`). Never commit state files, keys or backups.

## Reverse proxy (ShieldPM LXC 104)

Run on the Proxmox host (`pct` required):

```bash
bash workflows/proxmox/configure-shieldpm-license.sh
```

The script executes inside LXC `104` via `pct exec`, backs up the affected
nginx vhost configs under `/root/shieldpm-license-backup-*`, adds

```nginx
location /license/ {
    proxy_pass http://10.0.17.83:18091;
    proxy_http_version 1.1;
    proxy_set_header Host $host;
    proxy_set_header X-Real-IP $remote_addr;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
}
```

to the TLS (`listen ...443`/`ssl`) server blocks of the `10.0.17.138` vhost
and the `apt-eblocker.clawsucht.eu` vhost (idempotent: existing
`location /license/` blocks are kept). Plain HTTP/port-80 redirect server
blocks with the same `server_name` are skipped so `/license/` is never proxied
over HTTP; if no matching TLS server block exists the script fails clearly
instead of falling back to HTTP. It runs `nginx -t` and reloads nginx; on a
failed `nginx -t` the backups are restored and nginx is not reloaded.
Environment overrides: `SHIELDPM_CT` (default `104`), `LICENSE_BACKEND`
(default `10.0.17.83:18091`), `LICENSE_LAN_IP` (default `10.0.17.138`),
`LICENSE_HOSTNAME` (default `apt-eblocker.clawsucht.eu`).

## Host firewall

`setup-server.sh` installs and applies idempotent `DOCKER-USER` rules matched
on the original destination port so only ShieldPM (`10.0.17.138`) reaches TCP
`18091`:

```bash
iptables -I DOCKER-USER 1 -p tcp -m conntrack --ctorigdstport 18091 --ctdir ORIGINAL -s 10.0.17.138/32 -j RETURN
iptables -I DOCKER-USER 2 -p tcp -m conntrack --ctorigdstport 18091 --ctdir ORIGINAL -j DROP
```

The rules are installed and verified **before** the container is started and
fail closed: if `iptables` is missing, the `DOCKER-USER` chain is unavailable,
or applying/verifying the rules fails, the script exits non-zero instead of
leaving a newly started container reachable without the rules. `BIND_ADDR` and
`SHIELDPM_IP` are strictly validated as IPv4 addresses.

Persistence across host reboots is handled by the generated script
`/usr/local/lib/eblocker-license/firewall.sh` and systemd unit
`eblocker-license-firewall.service` (`Type=oneshot`, `RemainAfterExit=yes`,
`After=/Wants=docker.service`, waits up to 20 s for `DOCKER-USER`). The setup
script runs `systemctl daemon-reload`, `systemctl enable --now
eblocker-license-firewall.service` and restarts the unit to apply/verify the
rules. The firewall script detects rules already present in the correct order
and replaces them if missing, duplicated or wrong.

Manual re-apply and verification on the APT host:

```bash
sudo systemctl restart eblocker-license-firewall.service
sudo /usr/local/lib/eblocker-license/firewall.sh
systemctl is-enabled eblocker-license-firewall.service
systemctl is-active eblocker-license-firewall.service
sudo iptables -S DOCKER-USER | grep 18091
```

Loopback health checks are not affected.

## Useful checks

```bash
curl -fsS http://10.0.17.83:18091/license/healthz
docker inspect --format '{{.State.Health.Status}}' eblocker-license-server
docker logs eblocker-license-server
sudo iptables -S DOCKER-USER | grep 18091
```
